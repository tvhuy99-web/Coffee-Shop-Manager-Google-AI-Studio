package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.ClubMedicalOverview
import com.fma11y.football.model.InjuryCatalogEntry
import com.fma11y.football.model.InjuryRiskLevel
import com.fma11y.football.model.MedicalDailyTickResult
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerDetail
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerMedicalState
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.TimeSlice
import com.fma11y.football.model.TrainingIntensity
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.random.Random

class MedicalEngine(private val context: Context, private val careerId: String) {
    companion object {
        @Volatile
        private var cachedCatalog: List<InjuryCatalogEntry>? = null

        fun loadCatalog(context: Context): List<InjuryCatalogEntry> {
            cachedCatalog?.let { return it }
            val loaded = runCatching {
                val raw = context.assets.open("data/injuries_catalog_vi.json").bufferedReader().use { it.readText() }
                val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else (JSONObject(raw).optJSONArray("injuries") ?: JSONArray())
                val list = ArrayList<InjuryCatalogEntry>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add(
                        InjuryCatalogEntry(
                            id = o.optString("id", "injury_$i"),
                            nameVi = o.optString("nameVi", "Chấn thương nhẹ"),
                            bodyPartVi = o.optString("bodyPartVi", "Chân"),
                            minDays = o.optInt("minDays", 3).coerceAtLeast(1),
                            maxDays = o.optInt("maxDays", 10).coerceAtLeast(2),
                            severity = o.optString("severity", "minor"),
                            recurrenceRisk = o.optDouble("recurrenceRisk", 0.12),
                            matchWeight = o.optInt("matchWeight", 10).coerceAtLeast(1),
                            trainingWeight = o.optInt("trainingWeight", 10).coerceAtLeast(1),
                            canPlayWithInjection = o.optBoolean("canPlayWithInjection", false)
                        )
                    )
                }
                list
            }.getOrElse { emptyList() }
            cachedCatalog = loaded
            return loaded
        }
    }

    private fun ensureDbActive() {
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(context, careerId)
        }
    }

    fun getOrInitState(
        personId: Int,
        isPreSeason: Boolean = false,
        currentEpochDay: Int = 0
    ): PlayerMedicalState {
        ensureDbActive()
        CareerWorldDb.getMedicalState(personId)?.let { return it }
        return PlayerMedicalState(
            personId = personId,
            condition = 96,
            sharpness = if (isPreSeason) 68 else 85,
            fatigue = 12,
            lastUpdatedEpochDay = currentEpochDay
        )
    }

    fun getClubMedicalBonusPct(clubId: Int): Int {
        if (clubId <= 0) return 10
        val staff = PlayerDatabase.getStaffForClub(context, clubId)
        val medicalStaff = staff.filter { s ->
            val job = s.jobVi.lowercase()
            job.contains("bác sĩ") || job.contains("y tế") || job.contains("vật lý") ||
                job.contains("physio") || job.contains("doctor") || job.contains("thể lực")
        }
        val (_, trainingFac) = PlayerDatabase.getClubMeta(context, clubId)
        val staffScore = if (medicalStaff.isNotEmpty()) {
            (medicalStaff.maxOf { it.ca } / 14).coerceIn(3, 12) + (medicalStaff.size.coerceAtMost(3) * 2)
        } else {
            4
        }
        val facScore = (trainingFac / 3).coerceIn(2, 7)
        return (6 + staffScore + facScore).coerceIn(10, 25)
    }

    fun computeInjuryRisk(state: PlayerMedicalState, injuryProneness: Int): InjuryRiskLevel {
        if (state.isInjured) return InjuryRiskLevel.CRITICAL
        val prone = injuryProneness.coerceIn(1, 20)
        val score = (100 - state.condition) * 0.65 + state.fatigue * 0.75 + (prone - 10) * 2.4 + state.recurrenceCount * 6.0
        return when {
            score >= 72.0 || state.condition < 68 || state.fatigue >= 70 -> InjuryRiskLevel.CRITICAL
            score >= 50.0 || state.condition < 78 || state.fatigue >= 52 -> InjuryRiskLevel.HIGH
            score >= 30.0 -> InjuryRiskLevel.MODERATE
            else -> InjuryRiskLevel.LOW
        }
    }

    fun isUnavailableForMatch(personId: Int): Boolean {
        ensureDbActive()
        val st = CareerWorldDb.getMedicalState(personId) ?: return false
        return st.isUnavailableForMatch
    }

    fun setRestDays(personId: Int, days: Int, currentEpochDay: Int): PlayerMedicalState {
        val current = getOrInitState(personId, false, currentEpochDay)
        val updated = current.copy(
            restDaysLeft = days.coerceIn(0, 7),
            lastUpdatedEpochDay = currentEpochDay
        )
        if (careerId.isNotBlank()) {
            CareerWorldDb.upsertMedicalState(context, careerId, updated)
        }
        return updated
    }

    fun setInjectionForNextMatch(personId: Int, approve: Boolean, currentEpochDay: Int): Boolean {
        val current = getOrInitState(personId, false, currentEpochDay)
        if (!current.isInjured || !current.canInject) return false
        val updated = current.copy(
            injectedForNextMatch = approve,
            lastUpdatedEpochDay = currentEpochDay
        )
        if (careerId.isNotBlank()) {
            CareerWorldDb.upsertMedicalState(context, careerId, updated)
        }
        return true
    }

    private fun pickInjuryForKindOrWeighted(kind: String?, forMatch: Boolean, rng: Random): InjuryCatalogEntry? {
        if (!kind.isNullOrBlank()) {
            val k = kind.trim().uppercase()
            val catalog = loadCatalog(context)
            val keywords = when {
                k.contains("HAMSTRING") -> listOf("hamstring", "gân kheo", "đùi sau")
                k.contains("ANKLE") -> listOf("ankle", "cổ chân", "lật sơ mi")
                k.contains("KNEE") || k.contains("ACL") || k.contains("LIGAMENT") -> listOf("knee", "gối", "dây chằng")
                k.contains("GROIN") || k.contains("HIP") -> listOf("groin", "háng")
                k.contains("CALF") -> listOf("calf", "bắp chân")
                k.contains("CONCUSSION") || k.contains("HEAD") -> listOf("head", "đầu", "chấn động")
                k.contains("SHOULDER") || k.contains("ARM") -> listOf("shoulder", "vai")
                k.contains("MUSCLE") || k.contains("STRAIN") -> listOf("căng cơ", "cơ", "đùi")
                else -> emptyList()
            }
            if (keywords.isNotEmpty()) {
                val matched = catalog.filter { entry ->
                    val hay = "${entry.id} ${entry.nameVi} ${entry.bodyPartVi}".lowercase()
                    keywords.any { kw -> hay.contains(kw) }
                }
                if (matched.isNotEmpty()) {
                    return matched[rng.nextInt(matched.size)]
                }
            }
        }
        return pickWeightedInjury(forMatch, rng)
    }

    private fun pickWeightedInjury(forMatch: Boolean, rng: Random): InjuryCatalogEntry? {
        val catalog = loadCatalog(context)
        if (catalog.isEmpty()) return null
        val total = catalog.sumOf { if (forMatch) it.matchWeight else it.trainingWeight }
        if (total <= 0) return catalog.first()
        var roll = rng.nextInt(total)
        for (entry in catalog) {
            roll -= if (forMatch) entry.matchWeight else entry.trainingWeight
            if (roll < 0) return entry
        }
        return catalog.last()
    }

    fun applyPostMatchLoad(
        personId: Int,
        minutesPlayed: Int,
        highIntensity: Boolean,
        currentEpochDay: Int,
        clubId: Int,
        isUserClub: Boolean = false,
        inboxState: CareerInboxState? = null,
        currentYear: Int = 2026,
        currentMonth: Int = 8,
        currentDay: Int = 1,
        forcedInMatchInjuryKind: String? = null
    ): PlayerMedicalState {
        val min = minutesPlayed.coerceIn(1, 120)
        val current = getOrInitState(personId, false, currentEpochDay)
        val detail = PlayerDatabase.getPlayerDetail(context, personId)
        val attrs = detail?.attributes ?: ByteArray(0)
        val stamina = PlayerFormatters.attrValue(attrs, 33).coerceIn(1, 20)
        val injuryProneness = PlayerFormatters.attrValue(attrs, 18).coerceIn(1, 20)

        val intensityMult = if (highIntensity) 1.25 else 1.0
        val condDrain = ((min / 90.0) * 18.0 * intensityMult * (1.24 - stamina * 0.018)).roundToInt().coerceIn(3, 34)
        val sharpGain = ((min / 9.0) * (if (min >= 60) 1.1 else 0.85)).roundToInt().coerceIn(2, 12)
        val fatGain = ((min / 12.0) * intensityMult * (1.15 - stamina * 0.012)).roundToInt().coerceIn(2, 16)

        var newCond = (current.condition - condDrain).coerceIn(22, 100)
        val newSharp = (current.sharpness + sharpGain).coerceIn(20, 100)
        val newFat = (current.fatigue + fatGain).coerceIn(0, 100)

        var updated = current.copy(
            condition = newCond,
            sharpness = newSharp,
            fatigue = newFat,
            lastUpdatedEpochDay = currentEpochDay
        )

        if (current.injectedForNextMatch && current.isInjured) {
            val injRng = Random(personId.toLong() * 6151L + currentEpochDay.toLong() * 97L + min.toLong())
            val relapseProb = (0.30 + (injuryProneness - 8).coerceAtLeast(0) * 0.025 + (min / 90.0) * 0.15 + current.recurrenceCount * 0.08)
                .coerceIn(0.25, 0.85)
            if (injRng.nextDouble() < relapseProb) {
                val extraDays = ((current.injuryDaysLeft * 0.40).roundToInt()).coerceAtLeast(5)
                val newDays = current.injuryDaysLeft + extraDays
                updated = updated.copy(
                    injuryDaysLeft = newDays,
                    totalInjuryDays = current.totalInjuryDays + extraDays,
                    injectedForNextMatch = false,
                    canInject = false,
                    recurrenceCount = current.recurrenceCount + 1
                )
                if (isUserClub && inboxState != null && detail != null) {
                    postMedicalNews(
                        inboxState = inboxState,
                        currentYear = currentYear,
                        currentMonth = currentMonth,
                        currentDay = currentDay,
                        epochDay = currentEpochDay,
                        clubId = clubId,
                        playerId = personId,
                        playerName = detail.summary.displayName,
                        title = "Báo cáo Y tế: ${detail.summary.displayName} tái phát sau mũi tiêm giảm đau",
                        body = "Sau khi tiêm giảm đau để ra sân, chấn thương ${updated.injuryNameVi} (${updated.bodyPartVi}) của ${detail.summary.displayName} đã nặng thêm. Dự kiến phải nghỉ tổng cộng $newDays ngày và không thể tiếp tục tiêm giảm đau.",
                        importance = 1
                    )
                }
            } else {
                updated = updated.copy(
                    injectedForNextMatch = false,
                    canInject = false
                )
            }
        } else if (!current.isInjured && min >= 15) {
            val rng = Random(personId.toLong() * 7919L + currentEpochDay.toLong() * 101L + min.toLong())
            val lowCondFactor = ((85 - newCond).coerceAtLeast(0)) * 0.0014
            val fatFactor = ((newFat - 45).coerceAtLeast(0)) * 0.0012
            val proneFactor = (injuryProneness - 8).coerceAtLeast(0) * 0.0016
            val relapseFactor = current.recurrenceCount * 0.006
            val prob = (0.012 + lowCondFactor + fatFactor + proneFactor + relapseFactor).coerceIn(0.008, 0.18)

            if (!forcedInMatchInjuryKind.isNullOrBlank() || rng.nextDouble() < prob) {
                val entry = pickInjuryForKindOrWeighted(forcedInMatchInjuryKind, forMatch = true, rng = rng)
                if (entry != null) {
                    val bonusPct = getClubMedicalBonusPct(clubId)
                    val rawDays = rng.nextInt(entry.minDays, entry.maxDays + 1)
                    val adjDays = (rawDays * (1.0 - bonusPct / 100.0)).roundToInt().coerceAtLeast(2)
                    newCond = (newCond - 12).coerceIn(25, 80)
                    updated = updated.copy(
                        condition = newCond,
                        injuryId = entry.id,
                        injuryNameVi = entry.nameVi,
                        bodyPartVi = entry.bodyPartVi,
                        severity = entry.severity,
                        injuryDaysLeft = adjDays,
                        totalInjuryDays = adjDays,
                        canInject = entry.canPlayWithInjection,
                        injectedForNextMatch = false
                    )
                    if (isUserClub && inboxState != null && detail != null) {
                        val injectHint = if (entry.canPlayWithInjection) {
                            "\nBác sĩ cho biết có thể tiêm giảm đau để đá 1 trận quan trọng, nhưng sẽ tăng nguy cơ tái phát."
                        } else {
                            ""
                        }
                        postMedicalNews(
                            inboxState = inboxState,
                            currentYear = currentYear,
                            currentMonth = currentMonth,
                            currentDay = currentDay,
                            epochDay = currentEpochDay,
                            clubId = clubId,
                            playerId = personId,
                            playerName = detail.summary.displayName,
                            title = "Chấn thương trận đấu: ${detail.summary.displayName} (${entry.nameVi})",
                            body = "${detail.summary.displayName} dính chấn thương ${entry.nameVi} tại vùng ${entry.bodyPartVi} (mức độ: ${updated.severityLabelVi()}). Nhờ đội ngũ y tế CLB (rút ngắn $bonusPct% thời gian), dự kiến cầu thủ này sẽ nghỉ khoảng $adjDays ngày.$injectHint",
                            importance = 1
                        )
                    }
                }
            }
        }

        if (careerId.isNotBlank()) {
            CareerWorldDb.upsertMedicalState(context, careerId, updated)
        }
        return updated
    }

    fun runDailyMedicalTick(
        userClubId: Int,
        trainingTemplateCode: String,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): MedicalDailyTickResult {
        if (userClubId <= 0 || careerId.isBlank()) {
            return MedicalDailyTickResult(0, 0, 0, 0)
        }
        ensureDbActive()
        val isPreSeason = (currentMonth == 6) || (currentMonth == 7) || (currentMonth == 8 && currentDay < 12)
        val bonusPct = getClubMedicalBonusPct(userClubId)
        val existingMap = CareerWorldDb.getMedicalStatesMap()
        val devMap = CareerWorldDb.getDevelopmentStatesMap()
        val playerStateStore = PlayerStateStore(context, careerId)

        val condRecMod: Int
        val fatDecayMod: Int
        val trainInjMult: Double
        val preSeasonSharpBonus: Int
        when (trainingTemplateCode) {
            "CONGESTED_RECOVERY" -> {
                condRecMod = 6
                fatDecayMod = 5
                trainInjMult = 0.45
                preSeasonSharpBonus = 0
            }
            "PHYSICAL_INTENSE" -> {
                condRecMod = -4
                fatDecayMod = -2
                trainInjMult = 1.65
                preSeasonSharpBonus = 1
            }
            "PRE_SEASON_SHARPNESS" -> {
                condRecMod = -1
                fatDecayMod = 0
                trainInjMult = 1.15
                preSeasonSharpBonus = 2
            }
            "TACTICAL_PREP" -> {
                condRecMod = 1
                fatDecayMod = 1
                trainInjMult = 0.85
                preSeasonSharpBonus = 0
            }
            else -> {
                condRecMod = 2
                fatDecayMod = 2
                trainInjMult = 1.0
                preSeasonSharpBonus = 0
            }
        }

        val tiers = listOf(CareerWorldDb.TIER_FIRST, CareerWorldDb.TIER_U21, CareerWorldDb.TIER_U18)
        val toSave = ArrayList<PlayerMedicalState>()
        var newInjuries = 0
        var recovered = 0
        var redZone = 0
        var newsAdded = 0
        val seenIds = HashSet<Int>()

        for (tier in tiers) {
            val squad = PlayerDatabase.getSquadForClubByTier(context, userClubId, tier)
                .filterNot { playerStateStore.isReleased(it.id) }
            for (p in squad) {
                if (!seenIds.add(p.id)) continue
                val cur = existingMap[p.id] ?: PlayerMedicalState(
                    personId = p.id,
                    condition = 96,
                    sharpness = if (isPreSeason) 68 else 85,
                    fatigue = 12,
                    lastUpdatedEpochDay = currentEpochDay - 1
                )
                if (cur.lastUpdatedEpochDay >= currentEpochDay) {
                    val existingDetail = PlayerDatabase.getPlayerDetail(context, p.id)
                    val existingProne = PlayerFormatters.attrValue(existingDetail?.attributes ?: ByteArray(0), 18).coerceIn(1, 20)
                    if (computeInjuryRisk(cur, existingProne) == InjuryRiskLevel.CRITICAL) redZone++
                    continue
                }

                val detail = PlayerDatabase.getPlayerDetail(context, p.id)
                val attrs = detail?.attributes ?: ByteArray(0)
                val natFit = PlayerFormatters.attrValue(attrs, 25).coerceIn(1, 20)
                val injProne = PlayerFormatters.attrValue(attrs, 18).coerceIn(1, 20)
                val age = (currentYear - p.birthYear).coerceIn(15, 45)
                val agePenalty = ((age - 30).coerceAtLeast(0)) / 2

                if (cur.isInjured) {
                    val extraHeal = if (bonusPct >= 20 && (currentEpochDay + p.id) % 4 == 0) 1 else 0
                    val nextDays = (cur.injuryDaysLeft - 1 - extraHeal).coerceAtLeast(0)
                    val nextSharp = if ((currentEpochDay + p.id) % 2 == 0) (cur.sharpness - 1).coerceAtLeast(35) else cur.sharpness
                    val nextFat = (cur.fatigue - 5).coerceAtLeast(0)

                    val updated = if (nextDays == 0) {
                        recovered++
                        if (tier == CareerWorldDb.TIER_FIRST || p.ca >= 105) {
                            postMedicalNews(
                                inboxState = inboxState,
                                currentYear = currentYear,
                                currentMonth = currentMonth,
                                currentDay = currentDay,
                                epochDay = currentEpochDay,
                                clubId = userClubId,
                                playerId = p.id,
                                playerName = p.displayName,
                                title = "Bình phục chấn thương: ${p.displayName}",
                                body = "Đội ngũ y tế xác nhận ${p.displayName} đã hoàn toàn bình phục chấn thương ${cur.injuryNameVi} và có thể trở lại tập luyện cùng toàn đội. Cảm giác bóng hiện tại là $nextSharp%, bạn có thể cho đá đội U21 để sớm lấy lại phong độ.",
                                importance = if (tier == CareerWorldDb.TIER_FIRST) 1 else 0
                            )
                            newsAdded++
                        }
                        cur.copy(
                            condition = (cur.condition + 8).coerceIn(82, 96),
                            sharpness = nextSharp,
                            fatigue = nextFat,
                            injuryId = "",
                            injuryNameVi = "",
                            bodyPartVi = "",
                            severity = "",
                            injuryDaysLeft = 0,
                            totalInjuryDays = 0,
                            canInject = false,
                            injectedForNextMatch = false,
                            restDaysLeft = 0,
                            lastUpdatedEpochDay = currentEpochDay
                        )
                    } else {
                        cur.copy(
                            condition = (cur.condition + 2).coerceAtMost(84),
                            sharpness = nextSharp,
                            fatigue = nextFat,
                            injuryDaysLeft = nextDays,
                            restDaysLeft = (cur.restDaysLeft - 1).coerceAtLeast(0),
                            lastUpdatedEpochDay = currentEpochDay
                        )
                    }
                    toSave.add(updated)
                    continue
                }

                val devState = devMap[p.id]
                val pIntensity = devState?.intensity ?: TrainingIntensity.NORMAL
                val isResting = cur.restDaysLeft > 0 || playerStateStore.isOnLeave(p.id)
                val condGain = if (isResting) {
                    (14 + natFit / 3).coerceIn(10, 22)
                } else {
                    (6 + natFit / 3 - agePenalty + condRecMod + pIntensity.condRecDelta).coerceIn(1, 18)
                }
                val fatDrop = if (isResting) {
                    (10 + natFit / 4).coerceIn(8, 18)
                } else {
                    (4 + natFit / 5 + fatDecayMod + pIntensity.fatDecayDelta).coerceIn(0, 16)
                }

                var nextCond = (cur.condition + condGain).coerceIn(30, 100)
                val nextFat = (cur.fatigue - fatDrop).coerceIn(0, 100)
                val sharpDelta = when {
                    isResting -> if ((currentEpochDay + p.id) % 3 == 0) -1 else 0
                    isPreSeason -> preSeasonSharpBonus
                    (currentEpochDay + p.id) % 5 == 0 -> -1
                    else -> 0
                }
                val nextSharp = (cur.sharpness + sharpDelta).coerceIn(40, 100)
                val nextRest = (cur.restDaysLeft - 1).coerceAtLeast(0)

                var updated = cur.copy(
                    condition = nextCond,
                    sharpness = nextSharp,
                    fatigue = nextFat,
                    restDaysLeft = nextRest,
                    lastUpdatedEpochDay = currentEpochDay
                )

                if (!isResting && newInjuries < 1) {
                    val rng = Random(p.id.toLong() * 3571L + currentEpochDay.toLong() * 53L)
                    val fatRisk = ((nextFat - 40).coerceAtLeast(0)) * 0.00018
                    val proneRisk = (injProne - 10).coerceAtLeast(0) * 0.00025
                    val relapseRisk = cur.recurrenceCount * 0.0012
                    val prob = ((0.0016 + fatRisk + proneRisk + relapseRisk) * trainInjMult * pIntensity.injuryRiskMult).coerceIn(0.0004, 0.032)

                    if (rng.nextDouble() < prob) {
                        val entry = pickWeightedInjury(forMatch = false, rng = rng)
                        if (entry != null) {
                            val rawDays = rng.nextInt(entry.minDays, entry.maxDays + 1)
                            val adjDays = (rawDays * (1.0 - bonusPct / 100.0)).roundToInt().coerceAtLeast(2)
                            nextCond = (nextCond - 15).coerceIn(30, 80)
                            updated = updated.copy(
                                condition = nextCond,
                                injuryId = entry.id,
                                injuryNameVi = entry.nameVi,
                                bodyPartVi = entry.bodyPartVi,
                                severity = entry.severity,
                                injuryDaysLeft = adjDays,
                                totalInjuryDays = adjDays,
                                canInject = entry.canPlayWithInjection,
                                injectedForNextMatch = false
                            )
                            newInjuries++
                            val tierLabel = when (tier) {
                                CareerWorldDb.TIER_U21 -> "Đội U21"
                                CareerWorldDb.TIER_U18 -> "Đội U18"
                                else -> "Đội chính"
                            }
                            postMedicalNews(
                                inboxState = inboxState,
                                currentYear = currentYear,
                                currentMonth = currentMonth,
                                currentDay = currentDay,
                                epochDay = currentEpochDay,
                                clubId = userClubId,
                                playerId = p.id,
                                playerName = p.displayName,
                                title = "Chấn thương sân tập: ${p.displayName} ($tierLabel)",
                                body = "${p.displayName} ($tierLabel) dính chấn thương ${entry.nameVi} ở vùng ${entry.bodyPartVi} (mức độ: ${updated.severityLabelVi()}) trong buổi tập hôm nay. Dự kiến nghỉ $adjDays ngày (đội ngũ y tế CLB rút ngắn $bonusPct% thời gian hồi phục).",
                                importance = if (tier == CareerWorldDb.TIER_FIRST) 1 else 0
                            )
                            newsAdded++
                        }
                    }
                }

                if (computeInjuryRisk(updated, injProne) == InjuryRiskLevel.CRITICAL) {
                    redZone++
                    if (devState != null && devState.intensity == TrainingIntensity.DOUBLE) {
                        CareerWorldDb.upsertDevelopmentState(context, careerId, devState.copy(intensity = TrainingIntensity.LIGHT))
                    }
                }
                toSave.add(updated)
            }
        }

        if (toSave.isNotEmpty()) {
            CareerWorldDb.upsertMedicalStatesBatch(context, careerId, toSave)
        }
        return MedicalDailyTickResult(
            newInjuriesCount = newInjuries,
            recoveredCount = recovered,
            redZoneCount = redZone,
            newsItemsAdded = newsAdded
        )
    }

    fun buildClubOverview(clubId: Int, isPreSeason: Boolean, currentEpochDay: Int): ClubMedicalOverview {
        ensureDbActive()
        val playerStateStore = PlayerStateStore(context, careerId)
        val firstTeam = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
            .filterNot { playerStateStore.isReleased(it.id) }
        val map = CareerWorldDb.getMedicalStatesMap()
        if (firstTeam.isEmpty()) {
            return ClubMedicalOverview(96, 85, 12, 0, 0, 0, getClubMedicalBonusPct(clubId))
        }
        var sumCond = 0
        var sumSharp = 0
        var sumFat = 0
        var injured = 0
        var red = 0
        var yellow = 0
        for (p in firstTeam) {
            val st = map[p.id] ?: PlayerMedicalState(
                personId = p.id,
                condition = 96,
                sharpness = if (isPreSeason) 68 else 85,
                fatigue = 12,
                lastUpdatedEpochDay = currentEpochDay
            )
            sumCond += st.condition
            sumSharp += st.sharpness
            sumFat += st.fatigue
            if (st.isInjured) {
                injured++
            } else {
                val detail = PlayerDatabase.getPlayerDetail(context, p.id)
                val prone = PlayerFormatters.attrValue(detail?.attributes ?: ByteArray(0), 18)
                when (computeInjuryRisk(st, prone)) {
                    InjuryRiskLevel.CRITICAL -> red++
                    InjuryRiskLevel.HIGH -> yellow++
                    else -> Unit
                }
            }
        }
        val n = firstTeam.size
        return ClubMedicalOverview(
            avgCondition = (sumCond.toDouble() / n).roundToInt(),
            avgSharpness = (sumSharp.toDouble() / n).roundToInt(),
            avgFatigue = (sumFat.toDouble() / n).roundToInt(),
            injuredCount = injured,
            redZoneCount = red,
            yellowZoneCount = yellow,
            medicalBonusPct = getClubMedicalBonusPct(clubId)
        )
    }

    fun describeDoctorReport(detail: PlayerDetail, state: PlayerMedicalState): String {
        val name = detail.summary.displayName
        val prone = PlayerFormatters.attrValue(detail.attributes, 18)
        val natFit = PlayerFormatters.attrValue(detail.attributes, 25)
        val risk = computeInjuryRisk(state, prone)
        return buildString {
            append("Báo cáo bác sĩ cho $name:\n")
            append("• Thể lực thi đấu (Condition): ${state.condition}%\n")
            append("• Cảm giác bóng (Match Sharpness): ${state.sharpness}%\n")
            append("• Độ mỏi tích lũy (Fatigue): ${state.fatigue}%\n")
            append("• Thể trạng bẩm sinh: $natFit/20 • Dễ chấn thương: $prone/20\n")
            append("• Nguy cơ chấn thương: ${risk.labelVi} — ${risk.adviceVi}\n")
            if (state.restDaysLeft > 0) {
                append("• Đang trong chế độ nghỉ tập hồi phục: còn ${state.restDaysLeft} ngày.\n")
            }
            if (state.isInjured) {
                append("• Đang chấn thương: ${state.injuryNameVi} (${state.bodyPartVi}, mức ${state.severityLabelVi()}), còn ${state.injuryDaysLeft} ngày.")
                if (state.injectedForNextMatch) {
                    append("\n• Đã duyệt tiêm giảm đau để đá trận tới (cảnh báo nguy cơ tái phát cao).")
                } else if (state.canInject) {
                    append("\n• Có thể cân nhắc tiêm giảm đau nếu cần đá gấp 1 trận.")
                }
            } else {
                append("• Hiện không có chấn thương.")
            }
        }
    }

    private fun postMedicalNews(
        inboxState: CareerInboxState,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        epochDay: Int,
        clubId: Int,
        playerId: Int,
        playerName: String,
        title: String,
        body: String,
        importance: Int
    ) {
        val item = CareerNewsItem(
            id = inboxState.nextNewsId++,
            typeCode = "MEDICAL_REPORT",
            category = NewsCategory.INJURIES_BANS,
            sender = "Trưởng bộ phận Y tế CLB",
            title = title,
            body = body,
            dateEpochDay = epochDay,
            dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
            slice = TimeSlice.MORNING,
            importance = importance,
            responseLevel = ResponseLevel.INFO,
            relatedPlayerId = playerId,
            relatedPlayerName = playerName,
            relatedClubId = clubId
        )
        inboxState.items.add(0, item)
    }

    fun applyPostMatchLoadBatch(
        entries: List<Triple<Int, Int, Int>>,
        currentEpochDay: Int
    ): Int {
        if (careerId.isBlank() || entries.isEmpty()) return 0
        ensureDbActive()
        val existingMap = CareerWorldDb.getMedicalStatesMap()
        val catalog = loadCatalog(context)
        val bonusCache = HashMap<Int, Int>()
        val toSave = ArrayList<PlayerMedicalState>(entries.size)
        var newInjuries = 0

        for ((personId, clubId, rawMin) in entries) {
            if (personId <= 0 || rawMin <= 0) continue
            val min = rawMin.coerceIn(1, 120)
            val current = existingMap[personId] ?: PlayerMedicalState(
                personId = personId,
                condition = 96,
                sharpness = 85,
                fatigue = 12,
                lastUpdatedEpochDay = currentEpochDay
            )
            val condDrain = ((min / 90.0) * 16.0).roundToInt().coerceIn(3, 28)
            val sharpGain = ((min / 9.0) * (if (min >= 60) 1.05 else 0.8)).roundToInt().coerceIn(2, 10)
            val fatGain = ((min / 13.0) * 1.05).roundToInt().coerceIn(2, 14)

            var updated = current.copy(
                condition = (current.condition - condDrain).coerceIn(24, 100),
                sharpness = (current.sharpness + sharpGain).coerceIn(20, 100),
                fatigue = (current.fatigue + fatGain).coerceIn(0, 100),
                lastUpdatedEpochDay = currentEpochDay
            )

            if (!updated.isInjured && catalog.isNotEmpty()) {
                val rng = Random(personId.toLong() * 313L + currentEpochDay.toLong() * 19L + min.toLong())
                val fatRisk = when {
                    updated.fatigue >= 75 -> 0.022
                    updated.fatigue >= 55 -> 0.012
                    else -> 0.0055
                }
                if (rng.nextDouble() < fatRisk) {
                    val picked = pickWeightedInjury(forMatch = true, rng = rng)
                    if (picked != null) {
                        val bonusPct = bonusCache.getOrPut(clubId) { getClubMedicalBonusPct(clubId) }
                        val rawDays = rng.nextInt(picked.minDays, picked.maxDays + 1)
                        val adjDays = ((rawDays * (100 - bonusPct)) / 100.0).roundToInt().coerceAtLeast(3)
                        updated = updated.copy(
                            injuryId = picked.id,
                            injuryNameVi = picked.nameVi,
                            injuryBodyPartVi = picked.bodyPartVi,
                            injurySeverity = picked.severity,
                            injuryDaysLeft = adjDays,
                            injuryTotalDays = adjDays,
                            condition = (updated.condition - 12).coerceIn(20, 100)
                        )
                        newInjuries++
                    }
                }
            }
            toSave.add(updated)
        }

        if (toSave.isNotEmpty()) {
            CareerWorldDb.upsertMedicalStatesBatch(context, careerId, toSave)
        }
        return newInjuries
    }

    fun runAiClubsWeeklyMedicalTick(
        loadedClubIds: List<Int>,
        userClubId: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int
    ): Int {
        if (careerId.isBlank() || loadedClubIds.isEmpty()) return 0
        val activeClubs = loadedClubIds
            .filter { it > 0 && it != userClubId && (it + currentEpochDay) % 7 == 0 }
            .take(16)
        if (activeClubs.isEmpty()) return 0

        ensureDbActive()
        val isPreSeason = (currentMonth == 6) || (currentMonth == 7) || (currentMonth == 8 && currentDay < 12)
        val existingMap = CareerWorldDb.getMedicalStatesMap()
        val playerStateStore = PlayerStateStore(context, careerId)
        val toSave = ArrayList<PlayerMedicalState>()
        val tiers = listOf(CareerWorldDb.TIER_FIRST, CareerWorldDb.TIER_U21, CareerWorldDb.TIER_U18)
        var updatedCount = 0

        for (cid in activeClubs) {
            val bonusPct = getClubMedicalBonusPct(cid)
            val seenIds = HashSet<Int>()
            for (tier in tiers) {
                val squad = PlayerDatabase.getSquadForClubByTier(context, cid, tier)
                for (p in squad) {
                    if (!seenIds.add(p.id) || playerStateStore.isReleased(p.id)) continue
                    val cur = existingMap[p.id] ?: PlayerMedicalState(
                        personId = p.id,
                        condition = if (isPreSeason) 84 else 95,
                        sharpness = if (isPreSeason) 68 else 84,
                        fatigue = 12,
                        lastUpdatedEpochDay = currentEpochDay - 7
                    )
                    val rng = Random(p.id.toLong() * 991L + currentEpochDay.toLong() * 37L)
                    var updated = cur.copy(lastUpdatedEpochDay = currentEpochDay)

                    if (updated.isInjured) {
                        val healStep = if (bonusPct >= 15) 8 else 7
                        val rem = (updated.injuryDaysLeft - healStep).coerceAtLeast(0)
                        updated = if (rem == 0) {
                            updated.copy(
                                injuryId = "",
                                injuryNameVi = "",
                                injuryBodyPartVi = "",
                                injurySeverity = 0,
                                injuryDaysLeft = 0,
                                injuryTotalDays = 0,
                                condition = updated.condition.coerceAtLeast(74),
                                sharpness = (updated.sharpness - 8).coerceIn(30, 82)
                            )
                        } else {
                            updated.copy(
                                injuryDaysLeft = rem,
                                condition = (updated.condition + 6).coerceIn(30, 86),
                                fatigue = (updated.fatigue - 10).coerceIn(0, 100),
                                sharpness = (updated.sharpness - 4).coerceIn(22, 100)
                            )
                        }
                    } else {
                        val condRec = 24 + (bonusPct / 4)
                        val fatDecay = 18 + (bonusPct / 5)
                        val sharpDelta = if (isPreSeason) 7 else -2
                        updated = updated.copy(
                            condition = (updated.condition + condRec).coerceIn(35, 100),
                            fatigue = (updated.fatigue - fatDecay).coerceIn(0, 100),
                            sharpness = (updated.sharpness + sharpDelta).coerceIn(35, 100)
                        )
                        // Weekly training injury risk (~0.45% per player/week, higher if fatigued)
                        val trainRisk = if (updated.fatigue >= 60) 0.009 else 0.004
                        if (rng.nextDouble() < trainRisk) {
                            val entry = pickWeightedInjury(forMatch = false, rng = rng)
                            if (entry != null) {
                                val rawDays = rng.nextInt(entry.minDays, entry.maxDays + 1)
                                val adjDays = ((rawDays * (100 - bonusPct)) / 100.0).roundToInt().coerceAtLeast(3)
                                updated = updated.copy(
                                    injuryId = entry.id,
                                    injuryNameVi = entry.nameVi,
                                    injuryBodyPartVi = entry.bodyPartVi,
                                    injurySeverity = entry.severity,
                                    injuryDaysLeft = adjDays,
                                    injuryTotalDays = adjDays,
                                    condition = (updated.condition - 14).coerceIn(25, 100)
                                )
                            }
                        }
                    }
                    toSave.add(updated)
                    updatedCount++
                }
            }
        }

        if (toSave.isNotEmpty()) {
            CareerWorldDb.upsertMedicalStatesBatch(context, careerId, toSave)
        }
        return updatedCount
    }
}
