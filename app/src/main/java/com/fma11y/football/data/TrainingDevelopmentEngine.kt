package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.ClubCoachingRating
import com.fma11y.football.model.IndividualFocusSpec
import com.fma11y.football.model.MonthlyDevHighlight
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerDevelopmentState
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.TimeSlice
import com.fma11y.football.model.TrainingIntensity
import com.fma11y.football.model.TrainingTickResult
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

class TrainingDevelopmentEngine(private val context: Context, private val careerId: String) {
    companion object {
        @Volatile
        private var cachedRules: JSONObject? = null

        @Volatile
        private var cachedFocuses: List<IndividualFocusSpec>? = null

        private val ATTR_NAME_MAP: Map<Int, String> by lazy {
            val map = HashMap<Int, String>()
            (PlayerFormatters.technicalIndices +
                PlayerFormatters.mentalIndices +
                PlayerFormatters.physicalIndices +
                PlayerFormatters.goalkeepingIndices).forEach { (idx, label) ->
                map.putIfAbsent(idx, label)
            }
            map
        }

        private val PHYSICAL_AGING_INDICES = listOf(0, 27, 2, 4, 33, 34, 19)
        private val MENTAL_PRIME_INDICES = listOf(3, 9, 30, 36, 20, 6, 24)
        private val TECHNICAL_GROWTH_INDICES = listOf(11, 12, 28, 37, 8, 16, 22, 35, 23)
        private val GK_GROWTH_INDICES = listOf(15, 31, 26, 30, 19, 2)

        fun attrNameVi(index: Int): String = ATTR_NAME_MAP[index] ?: "Chỉ số #$index"

        fun loadRules(context: Context): JSONObject {
            cachedRules?.let { return it }
            val loaded = runCatching {
                val raw = context.assets.open("data/training_rules.json").bufferedReader().use { it.readText() }
                JSONObject(raw)
            }.getOrElse { JSONObject() }
            cachedRules = loaded
            return loaded
        }

        fun loadIndividualFocuses(context: Context): List<IndividualFocusSpec> {
            cachedFocuses?.let { return it }
            val arr = loadRules(context).optJSONArray("individualFocuses") ?: JSONArray()
            val list = ArrayList<IndividualFocusSpec>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val tArr = o.optJSONArray("targetAttrs") ?: JSONArray()
                val targets = ArrayList<Int>(tArr.length())
                for (j in 0 until tArr.length()) {
                    targets.add(tArr.optInt(j, 9))
                }
                list.add(
                    IndividualFocusSpec(
                        code = o.optString("code", "BALANCED"),
                        nameVi = o.optString("nameVi", "Cân bằng"),
                        isGoalkeeper = o.optBoolean("isGoalkeeper", false),
                        targetAttrs = targets,
                        descriptionVi = o.optString("descriptionVi", "")
                    )
                )
            }
            cachedFocuses = list
            return list
        }
    }

    private fun ensureDbActive() {
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(context, careerId)
        }
    }

    fun getFocusSpec(code: String): IndividualFocusSpec {
        val all = loadIndividualFocuses(context)
        return all.firstOrNull { it.code.equals(code, ignoreCase = true) }
            ?: all.firstOrNull()
            ?: IndividualFocusSpec("BALANCED", "Cân bằng toàn diện", false, listOf(9, 28, 33, 37), "")
    }

    fun getOrInitState(personId: Int): PlayerDevelopmentState {
        ensureDbActive()
        CareerWorldDb.getDevelopmentState(personId)?.let { return it }
        return PlayerDevelopmentState(personId = personId)
    }

    fun getLastDeltaMap(personId: Int): Map<Int, Int> {
        val st = getOrInitState(personId)
        return parseIntMap(st.lastDeltaJson)
    }

    fun setIndividualFocus(personId: Int, focusCode: String): PlayerDevelopmentState {
        val cur = getOrInitState(personId)
        val updated = cur.copy(individualFocus = focusCode.ifBlank { "BALANCED" })
        if (careerId.isNotBlank()) {
            CareerWorldDb.upsertDevelopmentState(context, careerId, updated)
        }
        return updated
    }

    fun setTrainingIntensity(personId: Int, intensity: TrainingIntensity): PlayerDevelopmentState {
        val cur = getOrInitState(personId)
        val updated = cur.copy(intensity = intensity)
        if (careerId.isNotBlank()) {
            CareerWorldDb.upsertDevelopmentState(context, careerId, updated)
        }
        return updated
    }

    fun setMentor(menteeId: Int, mentorId: Int): PlayerDevelopmentState {
        val cur = getOrInitState(menteeId)
        val updated = cur.copy(mentorId = mentorId)
        if (careerId.isNotBlank()) {
            CareerWorldDb.upsertDevelopmentState(context, careerId, updated)
        }
        return updated
    }

    fun recordMatchParticipation(personId: Int, minutesPlayed: Int, rating: Double) {
        if (personId <= 0 || careerId.isBlank()) return
        val cur = getOrInitState(personId)
        val updated = cur.copy(
            monthlyMinutes = cur.monthlyMinutes + minutesPlayed.coerceIn(1, 120),
            monthlyMatches = cur.monthlyMatches + 1,
            monthlyRatingSum = cur.monthlyRatingSum + rating.coerceIn(4.0, 10.0)
        )
        CareerWorldDb.upsertDevelopmentState(context, careerId, updated)
    }

    fun computeCoachingRating(clubId: Int): ClubCoachingRating {
        if (clubId <= 0) {
            return ClubCoachingRating(2.5, 10, 0, "Đánh giá huấn luyện: 2.5/5.0 sao (Cơ sở vật chất 10/20)")
        }
        val staff = PlayerDatabase.getStaffForClub(context, clubId)
        val coaches = staff.filter { s ->
            val j = s.jobVi.lowercase()
            j.contains("hlv") || j.contains("huấn luyện") || j.contains("coach") || j.contains("trợ lý") || j.contains("manager")
        }
        val (_, facility) = PlayerDatabase.getClubMeta(context, clubId)
        val avgCoachCa = if (coaches.isNotEmpty()) coaches.map { it.ca }.average() else 90.0
        val areaCats = StaffManagementEngine(context, careerId).computeCoachingCategories(clubId)
        val areaStars = if (areaCats.isNotEmpty()) areaCats.map { it.stars }.average() else 2.0
        val coachPart = (((avgCoachCa - 60.0) / 36.0).coerceIn(0.6, 3.0) * 0.55 + (areaStars * 0.6).coerceIn(0.6, 3.0) * 0.45)
        val facPart = (facility / 10.0).coerceIn(0.4, 2.0)
        val stars = ((coachPart + facPart) * 2.0).roundToInt() / 2.0
        val clamped = stars.coerceIn(1.0, 5.0)
        val summary = String.format(
            Locale.US,
            "Chất lượng đào tạo: %.1f/5.0 sao • Cơ sở vật chất: %d/20 • %d HLV chuyên môn",
            clamped,
            facility.coerceIn(1, 20),
            coaches.size
        )
        return ClubCoachingRating(clamped, facility.coerceIn(1, 20), coaches.size, summary)
    }

    fun recommendedFocusForPlayer(player: PlayerSummary, attrs: ByteArray): String {
        val pos = player.positionLabelVi
        if (pos.startsWith("TM")) {
            val ref = PlayerFormatters.attrValue(attrs, 31)
            val posVal = PlayerFormatters.attrValue(attrs, 30)
            return if (ref <= posVal) "GK_SHOT_STOPPING" else "GK_COMMAND_DIST"
        }
        if (pos.startsWith("HV") || pos.startsWith("SW")) {
            val mark = PlayerFormatters.attrValue(attrs, 23)
            val str = PlayerFormatters.attrValue(attrs, 34)
            val pace = PlayerFormatters.attrValue(attrs, 27)
            return when {
                mark <= 12 -> "DEFENSIVE_POS"
                pace <= 11 -> "QUICKNESS"
                str <= 12 -> "STRENGTH_AERIAL"
                else -> "DEFENSIVE_POS"
            }
        }
        if (pos.startsWith("TĐ")) {
            val fin = PlayerFormatters.attrValue(attrs, 12)
            val otb = PlayerFormatters.attrValue(attrs, 24)
            val pace = PlayerFormatters.attrValue(attrs, 27)
            return when {
                fin <= 13 -> "SHOOTING"
                otb <= 12 -> "ATTACKING_MOVE"
                pace <= 12 -> "QUICKNESS"
                else -> "SHOOTING"
            }
        }
        val pass = PlayerFormatters.attrValue(attrs, 28)
        val stam = PlayerFormatters.attrValue(attrs, 33)
        val drib = PlayerFormatters.attrValue(attrs, 11)
        return when {
            pass <= 12 -> "PASSING_VISION"
            stam <= 12 -> "ENDURANCE"
            drib <= 12 -> "BALL_CONTROL"
            else -> "PASSING_VISION"
        }
    }

    fun autoAssignFocusesForSquad(clubId: Int): Int {
        if (clubId <= 0 || careerId.isBlank()) return 0
        ensureDbActive()
        val playerStateStore = PlayerStateStore(context, careerId)
        val devMap = CareerWorldDb.getDevelopmentStatesMap()
        val toSave = ArrayList<PlayerDevelopmentState>()
        val seen = HashSet<Int>()
        for (tier in listOf(CareerWorldDb.TIER_FIRST, CareerWorldDb.TIER_U21, CareerWorldDb.TIER_U18)) {
            val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, tier)
                .filterNot { playerStateStore.isReleased(it.id) }
            for (p in squad) {
                if (!seen.add(p.id)) continue
                val detail = PlayerDatabase.getPlayerDetail(context, p.id) ?: continue
                val cur = devMap[p.id] ?: PlayerDevelopmentState(personId = p.id)
                val rec = recommendedFocusForPlayer(p, detail.attributes)
                val age = PlayerFormatters.ageFromBirthYear(p.birthYear)
                val recInt = when {
                    age <= 20 && p.pa >= p.ca + 25 -> TrainingIntensity.DOUBLE
                    age >= 31 -> TrainingIntensity.LIGHT
                    else -> TrainingIntensity.NORMAL
                }
                toSave.add(cur.copy(individualFocus = rec, intensity = recInt))
            }
        }
        if (toSave.isNotEmpty()) {
            CareerWorldDb.upsertDevelopmentStatesBatch(context, careerId, toSave)
        }
        return toSave.size
    }

    fun runDailyDevelopmentTick(
        userClubId: Int,
        trainingTemplateCode: String,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): TrainingTickResult {
        if (userClubId <= 0 || careerId.isBlank()) {
            return TrainingTickResult(0, 0, 0, 0, false)
        }
        val isWeeklyTick = (currentEpochDay % 7 == 0)
        val isMonthlyReportDay = (currentDay == 1)
        if (!isWeeklyTick && !isMonthlyReportDay) {
            return TrainingTickResult(0, 0, 0, 0, false)
        }

        ensureDbActive()
        val coaching = computeCoachingRating(userClubId)
        val coachingMult = (0.65 + coaching.stars * 0.14).coerceIn(0.75, 1.38)
        val rules = loadRules(context)
        val tplObj = rules.optJSONObject("weeklyTemplateBonuses")?.optJSONObject(trainingTemplateCode)
        val tplSpeedMult = tplObj?.optDouble("speedMult", 1.0) ?: 1.0
        val tplBonusAttrs = HashSet<Int>()
        tplObj?.optJSONArray("bonusAttrs")?.let { arr ->
            for (i in 0 until arr.length()) tplBonusAttrs.add(arr.optInt(i))
        }

        val playerStateStore = PlayerStateStore(context, careerId)
        val devMap = CareerWorldDb.getDevelopmentStatesMap()
        val medMap = CareerWorldDb.getMedicalStatesMap()
        val tiers = listOf(
            CareerWorldDb.TIER_FIRST to "Đội chính",
            CareerWorldDb.TIER_U21 to "Đội U21",
            CareerWorldDb.TIER_U18 to "Đội U18"
        )

        val toSave = ArrayList<PlayerDevelopmentState>()
        val seen = HashSet<Int>()
        var evaluated = 0
        var improved = 0
        var declined = 0
        var mentorShifts = 0
        val improvedNames = mutableListOf<String>()
        val declinedNames = mutableListOf<String>()

        for ((tierCode, tierLabel) in tiers) {
            val squad = PlayerDatabase.getSquadForClubByTier(context, userClubId, tierCode)
                .filterNot { playerStateStore.isReleased(it.id) }
            for (p in squad) {
                if (!seen.add(p.id)) continue
                val cur = devMap[p.id] ?: PlayerDevelopmentState(personId = p.id)
                if (cur.lastDevEpochDay >= currentEpochDay && !isMonthlyReportDay) continue

                val detail = PlayerDatabase.getPlayerDetail(context, p.id) ?: continue
                evaluated++
                val attrs = (cur.attrBlobOverride ?: detail.attributes).copyOf(42)
                val pers = (cur.persBlobOverride ?: detail.personality).copyOf(8)
                val progressMap = parseDoubleMap(cur.attrProgressJson).toMutableMap()
                val deltaMap = if (isMonthlyReportDay) mutableMapOf() else parseIntMap(cur.lastDeltaJson).toMutableMap()

                val age = (currentYear - p.birthYear).coerceIn(15, 45)
                val prof = PlayerFormatters.attrValue(pers, 5)
                val amb = PlayerFormatters.attrValue(pers, 1)
                val det = PlayerFormatters.attrValue(pers, 2)
                val natFit = PlayerFormatters.attrValue(attrs, 25)
                val isGk = p.positionLabelVi.startsWith("TM")
                val medState = medMap[p.id]
                val isLongInjured = medState != null && medState.isInjured && medState.injuryDaysLeft >= 14

                var netAttrDelta = 0
                val rng = Random(p.id.toLong() * 4099L + currentEpochDay.toLong() * 29L)

                if (isWeeklyTick) {
                    val profFactor = (0.40 + prof * 0.055).coerceIn(0.45, 1.50)
                    val ambDetGate = when {
                        det < 6 && amb < 6 -> 0.45
                        det >= 10 && amb >= 10 -> 1.18
                        else -> 0.85
                    }
                    val effectiveMinutes = when {
                        tierCode == CareerWorldDb.TIER_U18 -> cur.monthlyMinutes.coerceAtLeast(180)
                        tierCode == CareerWorldDb.TIER_U21 -> cur.monthlyMinutes.coerceAtLeast(140)
                        else -> cur.monthlyMinutes
                    }
                    val matchBandMult = when {
                        effectiveMinutes >= 270 -> 1.25
                        effectiveMinutes >= 150 -> 1.05
                        effectiveMinutes >= 60 -> 0.82
                        else -> 0.55
                    }
                    val avgRating = if (cur.monthlyMatches > 0) cur.monthlyRatingSum / cur.monthlyMatches else 6.6
                    val formMult = (0.85 + (avgRating - 6.0) * 0.18).coerceIn(0.75, 1.30)

                    val focusSpec = getFocusSpec(cur.individualFocus)
                    val focusSet = focusSpec.targetAttrs.toSet()
                    val headroom = (p.pa - p.ca).coerceAtLeast(0)

                    if (isLongInjured) {
                        val targetIdx = PHYSICAL_AGING_INDICES[rng.nextInt(PHYSICAL_AGING_INDICES.size)]
                        val curP = progressMap[targetIdx] ?: 0.0
                        val nextP = curP - 0.18
                        if (nextP <= -1.0) {
                            val oldV = PlayerFormatters.attrValue(attrs, targetIdx)
                            if (oldV > 4) {
                                attrs[targetIdx] = (oldV - 1).toByte()
                                deltaMap[targetIdx] = (deltaMap[targetIdx] ?: 0) - 1
                                netAttrDelta--
                            }
                            progressMap[targetIdx] = nextP + 1.0
                        } else {
                            progressMap[targetIdx] = nextP
                        }
                    } else if (age <= 29 && headroom > 0) {
                        val ageTrainingWeight: Double
                        val ageMatchWeight: Double
                        val ageSpeedBase: Double
                        when {
                            age <= 18 -> {
                                ageTrainingWeight = 0.75
                                ageMatchWeight = 0.25
                                ageSpeedBase = 0.26
                            }
                            age <= 22 -> {
                                ageTrainingWeight = 0.45
                                ageMatchWeight = 0.55
                                ageSpeedBase = 0.22
                            }
                            age <= 25 -> {
                                ageTrainingWeight = 0.35
                                ageMatchWeight = 0.65
                                ageSpeedBase = 0.14
                            }
                            else -> {
                                ageTrainingWeight = 0.30
                                ageMatchWeight = 0.70
                                ageSpeedBase = 0.07
                            }
                        }

                        val trainingComponent = coachingMult * tplSpeedMult * cur.intensity.devSpeedMult
                        val matchComponent = matchBandMult * formMult
                        val combinedRate = ageSpeedBase * (trainingComponent * ageTrainingWeight + matchComponent * ageMatchWeight) * profFactor * ambDetGate

                        val pool = when {
                            isGk -> GK_GROWTH_INDICES
                            age <= 19 -> PHYSICAL_AGING_INDICES + TECHNICAL_GROWTH_INDICES
                            age <= 24 -> TECHNICAL_GROWTH_INDICES + MENTAL_PRIME_INDICES
                            else -> MENTAL_PRIME_INDICES
                        }
                        val chosenIndices = (focusSet + pool.shuffled(rng).take(3)).distinct().take(5)
                        for (idx in chosenIndices) {
                            val curVal = PlayerFormatters.attrValue(attrs, idx)
                            if (curVal >= 20) continue
                            var gain = combinedRate
                            if (idx in focusSet) gain *= 1.65
                            if (idx in tplBonusAttrs) gain *= 1.20
                            if (curVal >= 17) gain *= 0.45
                            val nextP = (progressMap[idx] ?: 0.0) + gain
                            if (nextP >= 1.0 && netAttrDelta < 2) {
                                attrs[idx] = (curVal + 1).coerceAtMost(20).toByte()
                                deltaMap[idx] = (deltaMap[idx] ?: 0) + 1
                                progressMap[idx] = nextP - 1.0
                                netAttrDelta++
                            } else {
                                progressMap[idx] = nextP.coerceAtMost(0.99)
                            }
                        }
                    } else if (age >= 30) {
                        val longevityShield = ((natFit - 8).coerceAtLeast(0)) * 0.045
                        val ageFactor = ((age - 29) * 0.065)
                        val decayRate = (ageFactor - longevityShield).coerceIn(0.01, 0.30)
                        val gkShield = if (isGk) 0.45 else 1.0
                        val targetIdx = PHYSICAL_AGING_INDICES[rng.nextInt(PHYSICAL_AGING_INDICES.size)]
                        val curVal = PlayerFormatters.attrValue(attrs, targetIdx)
                        if (curVal > 5) {
                            val nextP = (progressMap[targetIdx] ?: 0.0) - (decayRate * gkShield)
                            if (nextP <= -1.0) {
                                attrs[targetIdx] = (curVal - 1).coerceAtLeast(4).toByte()
                                deltaMap[targetIdx] = (deltaMap[targetIdx] ?: 0) - 1
                                progressMap[targetIdx] = nextP + 1.0
                                netAttrDelta--
                            } else {
                                progressMap[targetIdx] = nextP
                            }
                        }
                    }
                }

                if (isMonthlyReportDay && cur.mentorId > 0 && age <= 22) {
                    val mentorDetail = PlayerDatabase.getPlayerDetail(context, cur.mentorId)
                    if (mentorDetail != null && mentorDetail.summary.clubId == userClubId) {
                        val mPers = mentorDetail.personality
                        val adaptable = PlayerFormatters.attrValue(pers, 0)
                        val shiftChance = (0.28 + adaptable * 0.025).coerceIn(0.30, 0.78)
                        if (rng.nextDouble() < shiftChance) {
                            val traitIndices = listOf(5, 2, 1, 4)
                            val tIdx = traitIndices[rng.nextInt(traitIndices.size)]
                            val myV = PlayerFormatters.attrValue(pers, tIdx)
                            val mentorV = PlayerFormatters.attrValue(mPers, tIdx)
                            if (abs(mentorV - myV) >= 2) {
                                val step = if (mentorV > myV) 1 else -1
                                pers[tIdx] = (myV + step).coerceIn(1, 20).toByte()
                                mentorShifts++
                            }
                        }
                    }
                }

                if (netAttrDelta != 0) {
                    val caStep = if (netAttrDelta > 0) (netAttrDelta * 2).coerceAtMost((p.pa - p.ca).coerceAtLeast(0)) else (netAttrDelta * 2)
                    val newCa = (p.ca + caStep).coerceIn(20, p.pa.coerceIn(20, 200))
                    if (newCa != p.ca) {
                        val valRatio = if (newCa > p.ca) 1.04 else 0.96
                        val newValue = (p.value * valRatio).roundToInt().coerceAtLeast(1000)
                        val contractEnd = PlayerDatabase.getPlayerContractEnd(context, p.id)
                        CareerWorldDb.updatePlayerCaAndValue(
                            context = context,
                            careerId = careerId,
                            personId = p.id,
                            clubId = userClubId,
                            newCa = newCa,
                            pa = p.pa,
                            wage = p.wage,
                            newValue = newValue,
                            contractEnd = contractEnd
                        )
                    }
                    if (netAttrDelta > 0) {
                        improved++
                        if (improvedNames.size < 6) improvedNames.add("${p.displayName} ($tierLabel, +$netAttrDelta chỉ số)")
                    } else {
                        declined++
                        if (declinedNames.size < 4) declinedNames.add("${p.displayName} ($tierLabel, $netAttrDelta chỉ số)")
                    }
                }

                val updated = cur.copy(
                    attrBlobOverride = attrs,
                    persBlobOverride = pers,
                    attrProgressJson = encodeDoubleMap(progressMap),
                    lastDeltaJson = encodeIntMap(deltaMap),
                    monthlyMinutes = if (isMonthlyReportDay) 0 else cur.monthlyMinutes,
                    monthlyMatches = if (isMonthlyReportDay) 0 else cur.monthlyMatches,
                    monthlyRatingSum = if (isMonthlyReportDay) 0.0 else cur.monthlyRatingSum,
                    lastDevEpochDay = currentEpochDay
                )
                toSave.add(updated)
            }
        }

        if (isMonthlyReportDay && toSave.isNotEmpty()) {
            val resetMap = HashMap<Int, Int>()
            for (saved in toSave) {
                val prev = devMap[saved.personId]?.monthlyMatches ?: 0
                if (prev > 0) resetMap[saved.personId] = prev
            }
            if (resetMap.isNotEmpty()) {
                DynamicsEngine(context, careerId).onMonthlyMatchesReset(resetMap)
            }
        }
        if (toSave.isNotEmpty()) {
            CareerWorldDb.upsertDevelopmentStatesBatch(context, careerId, toSave)
            if (improved > 0 || declined > 0) {
                com.fma11y.football.engine.MatchInputBuilder.clearConvertedAttrCache()
                LeagueEngine.invalidateStrengthCache()
                CupEngine.invalidateStrengthCache()
            }
        }

        var reportPosted = false
        if (isMonthlyReportDay && evaluated > 0) {
            val body = buildString {
                append("Báo cáo tổng kết phát triển cầu thủ tháng $currentMonth/$currentYear (${coaching.summaryVi}):\n\n")
                if (improvedNames.isNotEmpty()) {
                    append("Cầu thủ tiến bộ nổi bật:\n")
                    improvedNames.forEach { append("• $it\n") }
                } else {
                    append("• Các cầu thủ vẫn đang tích lũy đều điểm tập luyện trong tháng qua.\n")
                }
                if (declinedNames.isNotEmpty()) {
                    append("\nCầu thủ có dấu hiệu suy giảm thể chất / chấn thương:\n")
                    declinedNames.forEach { append("• $it\n") }
                }
                if (mentorShifts > 0) {
                    append("\nNhóm cố vấn đàn anh: ghi nhận $mentorShifts cầu thủ trẻ cải thiện rõ rệt chỉ số tính cách.\n")
                }
                append("\nMở Trung tâm Tập luyện & Phát triển trong tab Đội hình để điều chỉnh giáo án cá nhân hoặc ghép nhóm cố vấn.")
            }
            val item = CareerNewsItem(
                id = inboxState.nextNewsId++,
                typeCode = "MONTHLY_DEVELOPMENT_REPORT",
                category = NewsCategory.STAFF_CLUB,
                sender = "Trợ lý HLV & Bộ phận Đào tạo",
                title = "Báo cáo Phát triển Cầu thủ tháng $currentMonth/$currentYear",
                body = body,
                dateEpochDay = currentEpochDay,
                dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                slice = TimeSlice.MORNING,
                importance = 1,
                responseLevel = ResponseLevel.INFO,
                relatedClubId = userClubId
            )
            inboxState.items.add(0, item)
            reportPosted = true
        }

        return TrainingTickResult(
            evaluatedPlayers = evaluated,
            improvedPlayers = improved,
            declinedPlayers = declined,
            mentorShifts = mentorShifts,
            reportPosted = reportPosted
        )
    }

    fun buildMonthlyHighlights(clubId: Int, currentYear: Int): List<MonthlyDevHighlight> {
        if (clubId <= 0) return emptyList()
        ensureDbActive()
        val playerStateStore = PlayerStateStore(context, careerId)
        val devMap = CareerWorldDb.getDevelopmentStatesMap()
        val out = mutableListOf<MonthlyDevHighlight>()
        val seen = HashSet<Int>()
        val tiers = listOf(
            CareerWorldDb.TIER_FIRST to "Đội chính",
            CareerWorldDb.TIER_U21 to "Đội U21",
            CareerWorldDb.TIER_U18 to "Đội U18"
        )
        for ((code, label) in tiers) {
            val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, code)
                .filterNot { playerStateStore.isReleased(it.id) }
            for (p in squad) {
                if (!seen.add(p.id)) continue
                val st = devMap[p.id] ?: continue
                val deltaMap = parseIntMap(st.lastDeltaJson)
                val net = deltaMap.values.sum()
                val age = (currentYear - p.birthYear).coerceIn(15, 45)
                val changedLabels = deltaMap.entries
                    .sortedByDescending { abs(it.value) }
                    .map { (idx, d) ->
                        val sign = if (d > 0) "▲ +$d" else "▼ $d"
                        "${attrNameVi(idx)} ($sign)"
                    }
                val note = when {
                    net > 0 -> "Tiến bộ tốt với giáo án ${getFocusSpec(st.individualFocus).nameVi}"
                    net < 0 && age >= 30 -> "Bắt đầu suy giảm thể chất theo tuổi tác"
                    net < 0 -> "Ảnh hưởng bởi chấn thương dài ngày"
                    age in 19..23 && p.pa >= p.ca + 15 && st.monthlyMinutes < 90 -> "Chững lại do ít phút thi đấu ($age tuổi, cần đá U21 hoặc cho mượn)"
                    else -> "Đang tích lũy ổn định"
                }
                if (net != 0 || (age in 19..23 && p.pa >= p.ca + 15 && st.monthlyMinutes < 90)) {
                    out.add(
                        MonthlyDevHighlight(
                            playerId = p.id,
                            displayName = p.displayName,
                            positionVi = p.positionLabelVi,
                            age = age,
                            ca = p.ca,
                            pa = p.pa,
                            tierLabelVi = label,
                            netChange = net,
                            changedAttrsVi = changedLabels,
                            monthlyMinutes = st.monthlyMinutes,
                            noteVi = note
                        )
                    )
                }
            }
        }
        return out.sortedWith(compareByDescending<MonthlyDevHighlight> { it.netChange }.thenByDescending { it.pa - it.ca })
    }

    private fun parseDoubleMap(raw: String): Map<Int, Double> {
        val out = HashMap<Int, Double>()
        runCatching {
            val obj = JSONObject(raw.ifBlank { "{}" })
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                k.toIntOrNull()?.let { out[it] = obj.optDouble(k, 0.0) }
            }
        }
        return out
    }

    private fun encodeDoubleMap(map: Map<Int, Double>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            if (abs(v) >= 0.005) {
                obj.put(k.toString(), (v * 1000.0).roundToInt() / 1000.0)
            }
        }
        return obj.toString()
    }

    private fun parseIntMap(raw: String): Map<Int, Int> {
        val out = HashMap<Int, Int>()
        runCatching {
            val obj = JSONObject(raw.ifBlank { "{}" })
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optInt(k, 0)
                if (v != 0) k.toIntOrNull()?.let { out[it] = v }
            }
        }
        return out
    }

    private fun encodeIntMap(map: Map<Int, Int>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            if (v != 0) obj.put(k.toString(), v)
        }
        return obj.toString()
    }

    fun recordMatchParticipationBatch(entries: List<Triple<Int, Int, Double>>) {
        if (careerId.isBlank() || entries.isEmpty()) return
        ensureDbActive()
        val existingMap = CareerWorldDb.getDevelopmentStatesMap()
        val toSave = ArrayList<PlayerDevelopmentState>(entries.size)
        for ((personId, minutesPlayed, rating) in entries) {
            if (personId <= 0 || minutesPlayed <= 0) continue
            val cur = existingMap[personId] ?: PlayerDevelopmentState(personId = personId)
            toSave.add(
                cur.copy(
                    recentMatchMinutes = (cur.recentMatchMinutes + minutesPlayed).coerceAtMost(900),
                    recentMatchRatingSum = cur.recentMatchRatingSum + rating,
                    recentMatchCount = cur.recentMatchCount + 1
                )
            )
        }
        if (toSave.isNotEmpty()) {
            CareerWorldDb.upsertDevelopmentStatesBatch(context, careerId, toSave)
        }
    }

    fun runAiClubsWeeklyDevelopmentTick(
        loadedClubIds: List<Int>,
        userClubId: Int,
        currentYear: Int,
        currentEpochDay: Int
    ): Int {
        if (careerId.isBlank() || loadedClubIds.isEmpty()) return 0
        val activeClubs = loadedClubIds
            .filter { it > 0 && it != userClubId && (it + currentEpochDay) % 7 == 0 }
            .take(16)
        if (activeClubs.isEmpty()) return 0

        ensureDbActive()
        val existingDev = CareerWorldDb.getDevelopmentStatesMap()
        val existingMed = CareerWorldDb.getMedicalStatesMap()
        val playerStateStore = PlayerStateStore(context, careerId)
        val toSave = ArrayList<PlayerDevelopmentState>()
        val tiers = listOf(CareerWorldDb.TIER_FIRST, CareerWorldDb.TIER_U21, CareerWorldDb.TIER_U18)
        var caChanges = 0

        for (cid in activeClubs) {
            val coaching = computeCoachingRating(cid)
            val (_, facility) = PlayerDatabase.getClubMeta(context, cid)
            val envMult = (0.70 + coaching.stars * 0.11 + (facility.coerceIn(1, 20) * 0.015)).coerceIn(0.75, 1.45)
            val seenIds = HashSet<Int>()

            for (tier in tiers) {
                val squad = PlayerDatabase.getSquadForClubByTier(context, cid, tier)
                for (p in squad) {
                    if (!seenIds.add(p.id) || playerStateStore.isReleased(p.id)) continue
                    val med = existingMed[p.id]
                    if (med?.isInjured == true) continue

                    val cur = existingDev[p.id] ?: PlayerDevelopmentState(personId = p.id)
                    val age = (currentYear - p.birthYear).coerceIn(15, 45)
                    val headroom = (p.pa - p.ca).coerceAtLeast(0)
                    val matchBonus = when {
                        cur.recentMatchMinutes >= 150 -> 1.35
                        cur.recentMatchMinutes >= 60 -> 1.15
                        tier != CareerWorldDb.TIER_FIRST && age <= 20 -> 1.05
                        else -> 0.72
                    }
                    val avgRating = if (cur.recentMatchCount > 0) cur.recentMatchRatingSum / cur.recentMatchCount else 6.7
                    val formMult = when {
                        avgRating >= 7.3 -> 1.20
                        avgRating >= 6.9 -> 1.08
                        avgRating < 6.2 -> 0.85
                        else -> 1.0
                    }

                    val progressMap = parseDoubleMap(cur.attrProgressJson).toMutableMap()
                    val deltaAcc = progressMap[0] ?: 0.0
                    var newCa = p.ca
                    var nextProgress = deltaAcc

                    if (age <= 24 && headroom > 0) {
                        val ageFactor = when {
                            age <= 18 -> 0.28
                            age <= 21 -> 0.22
                            else -> 0.14
                        }
                        nextProgress += ageFactor * envMult * matchBonus * formMult
                        if (nextProgress >= 1.0) {
                            val gain = nextProgress.toInt().coerceAtMost(headroom)
                            if (gain > 0) {
                                newCa = (p.ca + gain).coerceAtMost(p.pa)
                                nextProgress -= gain.toDouble()
                                caChanges++
                            }
                        }
                    } else if (age >= 32) {
                        val declineStep = when {
                            age >= 36 -> 0.22
                            age >= 34 -> 0.14
                            else -> 0.08
                        }
                        nextProgress -= declineStep
                        if (nextProgress <= -1.0) {
                            val drop = (-nextProgress).toInt().coerceAtMost(2)
                            if (drop > 0) {
                                newCa = (p.ca - drop).coerceAtLeast(35)
                                nextProgress += drop.toDouble()
                                caChanges++
                            }
                        }
                    }

                    if (newCa != p.ca) {
                        val newVal = (p.valueGbp.toDouble() * (newCa.toDouble() / p.ca.coerceAtLeast(1).toDouble()))
                            .roundToInt()
                            .coerceAtLeast(25_000)
                        val existingContractEnd = CareerWorldDb.getPersonOverride(p.id)?.contractEnd?.takeIf { it.isNotBlank() }
                            ?: CareerWorldDb.getGeneratedContractEnd(p.id)
                        CareerWorldDb.updatePlayerCaAndValue(
                            context = context,
                            careerId = careerId,
                            personId = p.id,
                            clubId = cid,
                            newCa = newCa,
                            pa = p.pa,
                            wage = p.wage,
                            newValue = newVal,
                            contractEnd = existingContractEnd
                        )
                    }

                    progressMap[0] = (nextProgress * 1000.0).roundToInt() / 1000.0
                    toSave.add(
                        cur.copy(
                            attrProgressJson = encodeDoubleMap(progressMap),
                            recentMatchMinutes = (cur.recentMatchMinutes * 0.65).roundToInt(),
                            recentMatchRatingSum = 0.0,
                            recentMatchCount = 0,
                            lastUpdatedEpochDay = currentEpochDay
                        )
                    )
                }
            }
        }

        if (toSave.isNotEmpty()) {
            CareerWorldDb.upsertDevelopmentStatesBatch(context, careerId, toSave)
        }
        return caChanges
    }
}
