package com.fma11y.football.ai

import android.content.Context
import com.fma11y.football.data.CalendarDataRepository
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.ClubAiStateRow
import com.fma11y.football.data.MedicalEngine
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.TacticsRepository
import com.fma11y.football.data.TransferAiEngine
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.CmMentality
import com.fma11y.football.model.CmPassingStyle
import com.fma11y.football.model.CmTacticPreset
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.PlayerSummary
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

class AiBrainEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_ai_core_$safeId", Context.MODE_PRIVATE)
    private val playerState = PlayerStateStore(context, careerId)
    private val medicalEngine = MedicalEngine(context, careerId)

    companion object {
        @Volatile
        private var cachedRulesJson: JSONObject? = null

        private fun loadRules(context: Context): JSONObject {
            cachedRulesJson?.let { return it }
            val loaded = runCatching {
                context.assets.open("data/ai_brain_rules.json").bufferedReader().use { JSONObject(it.readText()) }
            }.getOrElse { JSONObject() }
            cachedRulesJson = loaded
            return loaded
        }

        fun clearTrainingPlanCache(context: Context? = null, careerId: String = "") {
            if (context != null) {
                val safe = careerId.ifBlank { "default" }
                context.getSharedPreferences("fm_a11y_ai_core_$safe", Context.MODE_PRIVATE)
                    .edit()
                    .remove("applied_training_title")
                    .remove("applied_training_code")
                    .remove("confirmed_friendlies_count")
                    .apply()
            }
        }
    }

    fun clearTrainingPlanCache() {
        clearTrainingPlanCache(context, careerId)
    }

    private fun posBucket(posLabelVi: String): Int = when {
        posLabelVi.startsWith("TM") -> 0
        posLabelVi.startsWith("HV") || posLabelVi.startsWith("SW") -> 1
        posLabelVi.startsWith("TĐ") -> 3
        else -> 2
    }

    fun buildManagerDna(clubId: Int): ManagerDna {
        val staff = PlayerDatabase.getStaffForClub(context, clubId)
        val manager = staff.firstOrNull {
            it.jobVi.contains("HLV trưởng", ignoreCase = true) ||
                it.jobVi.contains("Quản lý", ignoreCase = true) ||
                it.jobVi.contains("Manager", ignoreCase = true)
        } ?: staff.firstOrNull()

        val (rep, trainingFac) = PlayerDatabase.getClubMeta(context, clubId)
        val seed = (manager?.id?.toLong() ?: (clubId.toLong() * 97L + 13L))
        val rng = Random(seed)

        val repFactor = ((rep - 3000) / 80).coerceIn(-18, 22)
        val attacking = (48 + repFactor + rng.nextInt(-18, 22)).coerceIn(18, 95)
        val possession = (46 + repFactor / 2 + rng.nextInt(-20, 24)).coerceIn(18, 95)
        val pressing = (50 + rng.nextInt(-20, 26)).coerceIn(22, 95)
        val youthTrust = (45 + (trainingFac - 10) * 3 + rng.nextInt(-18, 22)).coerceIn(20, 96)
        val rotation = (58 + rng.nextInt(-16, 22)).coerceIn(30, 95)
        val flexibility = (52 + rng.nextInt(-18, 24)).coerceIn(25, 95)
        val trainInt = (56 + (trainingFac - 10) * 2 + rng.nextInt(-16, 20)).coerceIn(30, 92)
        val risk = (48 + rng.nextInt(-20, 24)).coerceIn(20, 92)

        val blueprint = selectFormationBlueprint(attacking, possession, pressing, seed)
        val secondary = blueprint.secondaryFormation
        val styleLabel = when {
            attacking >= 68 && pressing >= 66 -> "Gegenpressing tấn công tổng lực"
            possession >= 68 && attacking >= 58 -> "Kiểm soát bóng áp đặt thế trận"
            attacking <= 42 && pressing <= 48 -> "Phòng ngự kỷ luật & phản công nhanh"
            youthTrust >= 70 -> "Phát triển tài năng trẻ & bóng đá hiện đại"
            else -> "Cân bằng linh hoạt theo đối thủ"
        }

        return ManagerDna(
            staffId = manager?.id ?: -clubId,
            staffName = manager?.displayName ?: "HLV trưởng ${WorldCatalog.clubNameByIntId(clubId)}",
            staffCa = manager?.ca ?: (95 + (rep / 120)).coerceIn(80, 175),
            attackingBias = attacking,
            possessionVsDirect = possession,
            pressingIntensity = pressing,
            youthTrust = youthTrust,
            rotationDiscipline = rotation,
            tacticalFlexibility = flexibility,
            trainingIntensity = trainInt,
            riskAppetite = risk,
            preferredFormation = blueprint.primaryFormation,
            secondaryFormation = secondary,
            styleLabelVi = styleLabel
        )
    }

    fun buildDoFDna(clubId: Int): DoFDna {
        val staff = PlayerDatabase.getStaffForClub(context, clubId)
        val dof = staff.firstOrNull {
            it.jobVi.contains("Giám đốc", ignoreCase = true) || it.jobVi.contains("Tuyển trạch", ignoreCase = true)
        }
        val (rep, _) = PlayerDatabase.getClubMeta(context, clubId)
        val rng = Random(clubId.toLong() * 131L + 7L)
        return DoFDna(
            staffName = dof?.displayName ?: "Giám đốc Thể thao CLB",
            judgingPotential = (55 + (rep / 200) + rng.nextInt(-12, 16)).coerceIn(30, 96),
            negotiationToughness = (50 + rng.nextInt(-15, 25)).coerceIn(25, 95),
            financialDiscipline = (58 + rng.nextInt(-15, 22)).coerceIn(25, 95)
        )
    }

    fun buildHoYDDna(clubId: Int): HoYDDna {
        val staff = PlayerDatabase.getStaffForClub(context, clubId)
        val hoyd = staff.firstOrNull {
            it.jobVi.contains("đào tạo trẻ", ignoreCase = true) || it.jobVi.contains("U18", ignoreCase = true) || it.jobVi.contains("U21", ignoreCase = true)
        }
        val (_, trainingFac) = PlayerDatabase.getClubMeta(context, clubId)
        val rng = Random(clubId.toLong() * 173L + 19L)
        return HoYDDna(
            staffName = hoyd?.displayName ?: "Trưởng bộ phận Đào tạo trẻ",
            youthDevelopmentRating = (45 + trainingFac * 2 + rng.nextInt(-10, 15)).coerceIn(30, 98),
            promotionAggressiveness = (52 + rng.nextInt(-15, 22)).coerceIn(25, 95)
        )
    }

    private fun countPresetShape(preset: CmTacticPreset): Triple<Int, Int, Int> {
        var defs = 0
        var mids = 0
        var fwds = 0
        for (slot in preset.slots.take(11)) {
            when (slot.posCode and 127) {
                1 -> Unit
                2, 4 -> defs++
                8, 16, 32 -> mids++
                64 -> fwds++
                else -> mids++
            }
        }
        val safeDef = defs.coerceIn(3, 5)
        val safeFwd = fwds.coerceIn(1, 4)
        val safeMid = (10 - safeDef - safeFwd).coerceIn(2, 6)
        return Triple(safeDef, safeMid, safeFwd)
    }

    private fun presetScoreForDna(preset: CmTacticPreset, attacking: Int, possession: Int, pressing: Int): Double {
        val rules = loadRules(context).optJSONObject("tacticMatching")
        val wAtt = rules?.optDouble("attackWeight", 0.45) ?: 0.45
        val wPos = rules?.optDouble("possessionWeight", 0.30) ?: 0.30
        val wPre = rules?.optDouble("pressingWeight", 0.25) ?: 0.25

        val (defs, mids, fwds) = countPresetShape(preset)
        val ins = preset.instructions
        val nameLower = preset.name.lowercase()

        var presetAttack = 50.0 + (fwds - 2) * 14.0 - (defs - 4) * 12.0
        presetAttack += when (ins.mentality) {
            CmMentality.ATTACKING -> 20.0
            CmMentality.DEFENSIVE -> -22.0
            CmMentality.NORMAL -> 0.0
        }
        if (nameLower.contains("attack") || nameLower.contains("push") || nameLower.contains("424")) presetAttack += 12.0
        if (nameLower.contains("defensive") || nameLower.contains("counter") || nameLower.contains("sweeper")) presetAttack -= 12.0
        val attFit = 100.0 - abs(attacking - presetAttack.coerceIn(15.0, 95.0))

        var presetPoss = 50.0 + (mids - 4) * 10.0
        presetPoss += when (ins.passing) {
            CmPassingStyle.SHORT -> 22.0
            CmPassingStyle.MIXED -> 4.0
            CmPassingStyle.DIRECT -> -16.0
            CmPassingStyle.LONG_BALL -> -26.0
        }
        if (nameLower.contains("diamond") || nameLower.contains("4312") || nameLower.contains("41212")) presetPoss += 8.0
        val posFit = 100.0 - abs(possession - presetPoss.coerceIn(15.0, 95.0))

        var presetPress = if (ins.pressing) 74.0 else 36.0
        if (ins.offsideTrap) presetPress += 8.0
        if (ins.menBehindBall) presetPress -= 14.0
        val preFit = 100.0 - abs(pressing - presetPress.coerceIn(15.0, 95.0))

        return attFit * wAtt + posFit * wPos + preFit * wPre
    }

    private fun selectFormationBlueprint(
        attacking: Int,
        possession: Int,
        pressing: Int,
        seed: Long = 0L
    ): TacticalBlueprint {
        val allPresets = TacticsRepository.loadAll(context)
        val ranked = if (allPresets.isNotEmpty()) {
            allPresets
                .map { it to presetScoreForDna(it, attacking, possession, pressing) }
                .sortedByDescending { it.second }
        } else {
            emptyList()
        }

        val span = loadRules(context).optJSONObject("tacticMatching")?.optInt("varietyBucketSpan", 12) ?: 12
        val topPool = ranked.take(span.coerceIn(1, 16))
        val chosenIdx = if (topPool.isNotEmpty()) abs((seed xor (attacking * 31L)).toInt()) % topPool.size else 0
        val primaryPreset = topPool.getOrNull(chosenIdx)?.first

        val primaryCode = primaryPreset?.name ?: "442_default"
        val primaryFamily = primaryCode.substringBefore("_")
        val secondaryPreset = ranked.firstOrNull {
            val fam = it.first.name.substringBefore("_")
            it.first.name != primaryCode && fam != primaryFamily
        }?.first ?: ranked.firstOrNull { it.first.name != primaryCode }?.first

        val (startDef, startMid, startFwd) = if (primaryPreset != null) {
            countPresetShape(primaryPreset)
        } else {
            Triple(4, 4, 2)
        }

        val mentalityVi = when {
            attacking >= 70 -> "Tấn công chủ động"
            attacking >= 52 -> "Cân bằng tích cực"
            attacking >= 38 -> "Thận trọng phản công"
            else -> "Phòng ngự chặt chẽ"
        }
        val pressingVi = when {
            pressing >= 70 -> "Pressing tầm cao liên tục"
            pressing >= 50 -> "Pressing khối trung bình"
            else -> "Giữ cự ly thấp bảo toàn thể lực"
        }
        val labelVi = primaryPreset?.displayNameVi?.ifBlank { primaryCode } ?: primaryCode
        return TacticalBlueprint(
            primaryFormation = primaryCode,
            secondaryFormation = secondaryPreset?.name ?: "442_default",
            labelVi = "$labelVi (${startDef}-${startMid}-${startFwd})",
            gkTarget = 2,
            defTarget = (startDef + 2).coerceIn(5, 8),
            midTarget = (startMid + 2).coerceIn(5, 8),
            fwdTarget = (startFwd + 2).coerceIn(3, 6),
            startDef = startDef,
            startMid = startMid,
            startFwd = startFwd,
            mentalityVi = mentalityVi,
            pressingVi = pressingVi
        )
    }

    fun analyzeScheduleHorizon(
        clubId: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        seasonState: LeagueSeasonState?
    ): ScheduleHorizon {
        val isPreSeason = (currentMonth == 6) || (currentMonth == 7) || (currentMonth == 8 && currentDay < 12)
        if (seasonState == null) {
            return ScheduleHorizon(
                matchesInNext14Days = 0,
                daysToNextMatch = 7,
                nextOpponentName = "Chưa có lịch chính thức",
                nextMatchImportance = if (isPreSeason) MatchImportance.FRIENDLY else MatchImportance.STANDARD,
                isPreSeason = isPreSeason,
                summaryVi = if (isPreSeason) {
                    "Đang trong giai đoạn tiền mùa giải — thời điểm vàng để đá giao hữu nâng Match Sharpness và thử nghiệm cầu thủ trẻ."
                } else {
                    "Lịch thi đấu 14 ngày tới thông thoáng, phù hợp đẩy giáo án phát triển kỹ chiến thuật."
                }
            )
        }
        val upcoming = seasonState.fixtures
            .filter { !it.played && (it.homeClubId == clubId || it.awayClubId == clubId) && it.epochDay >= currentEpochDay }
            .sortedBy { it.epochDay }
        val in14 = upcoming.count { it.epochDay <= currentEpochDay + 14 }
        val nextFx = upcoming.firstOrNull()
        val daysToNext = if (nextFx != null) (nextFx.epochDay - currentEpochDay).coerceAtLeast(0) else 10
        val oppId = when {
            nextFx == null -> -1
            nextFx.homeClubId == clubId -> nextFx.awayClubId
            else -> nextFx.homeClubId
        }
        val oppName = when {
            nextFx == null -> "Chưa có đối thủ"
            nextFx.homeClubId == clubId -> nextFx.awayName
            else -> nextFx.homeName
        }

        val (myRep, _) = PlayerDatabase.getClubMeta(context, clubId)
        val (oppRep, _) = if (oppId > 0) PlayerDatabase.getClubMeta(context, oppId) else (myRep to 10)
        val importance = when {
            isPreSeason && daysToNext > 7 -> MatchImportance.FRIENDLY
            oppRep >= myRep + 500 || oppRep >= 7000 -> MatchImportance.HIGH_STAKES
            oppRep <= myRep - 900 -> MatchImportance.LIGHT
            else -> MatchImportance.STANDARD
        }

        val summary = when {
            isPreSeason && daysToNext > 5 -> "Còn $daysToNext ngày tới vòng mở màn (gặp $oppName). Nên duy trì nhịp giao hữu và hồi phục 4 ngày trước trận."
            in14 >= 4 -> "Lịch cực dày ($in14 trận trong 14 ngày tới, trận kế gặp $oppName sau $daysToNext ngày). Cần xoay tua và giảm tải tập luyện."
            importance == MatchImportance.HIGH_STAKES -> "Trận cầu đinh gặp $oppName sau $daysToNext ngày. Ưu tiên giữ thể lực cho đội hình mạnh nhất và tập chiến thuật."
            else -> "Có $in14 trận trong 14 ngày tới; trận kế gặp $oppName sau $daysToNext ngày (${importance.labelVi})."
        }

        return ScheduleHorizon(
            matchesInNext14Days = in14,
            daysToNextMatch = daysToNext,
            nextOpponentName = oppName,
            nextMatchImportance = importance,
            isPreSeason = isPreSeason,
            summaryVi = summary
        )
    }

    fun estimatePlayerFitness(playerId: Int, currentEpochDay: Int, matchesIn14Days: Int): Int {
        val st = medicalEngine.getOrInitState(playerId, false, currentEpochDay)
        if (st.isUnavailableForMatch) return 0
        val congestionPenalty = if (st.lastUpdatedEpochDay == 0) (matchesIn14Days * 2).coerceAtMost(10) else 0
        return (st.condition - congestionPenalty).coerceIn(20, 100)
    }

    fun estimatePlayerSharpness(playerId: Int, isPreSeason: Boolean, currentEpochDay: Int): Int {
        return medicalEngine.getOrInitState(playerId, isPreSeason, currentEpochDay).sharpness.coerceIn(20, 100)
    }

    fun buildClubBlackboard(
        clubId: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        seasonState: LeagueSeasonState? = null,
        boardConfidence: Int = 72
    ): ClubBlackboard {
        WorldCatalog.ensureLoaded(context)
        val managerDna = buildManagerDna(clubId)
        val dofDna = buildDoFDna(clubId)
        val hoydDna = buildHoYDDna(clubId)
        val blueprint = selectFormationBlueprint(
            managerDna.attackingBias,
            managerDna.possessionVsDirect,
            managerDna.pressingIntensity,
            managerDna.staffId.toLong()
        )
        val transferEngine = TransferAiEngine(context, careerId)
        val gapReport = transferEngine.analyzeSquadGapsForBlueprint(
            clubId = clubId,
            currentYear = currentYear,
            gkTarget = blueprint.gkTarget,
            defTarget = blueprint.defTarget,
            midTarget = blueprint.midTarget,
            fwdTarget = blueprint.fwdTarget,
            youthTrust = managerDna.youthTrust,
            currentMonth = currentMonth
        )
        val schedule = analyzeScheduleHorizon(clubId, currentMonth, currentDay, currentEpochDay, seasonState)
        val firstTeam = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
            .filterNot { playerState.isReleased(it.id) }
        val fitnessList = firstTeam.take(18).map { estimatePlayerFitness(it.id, currentEpochDay, schedule.matchesInNext14Days) }
        val avgFit = if (fitnessList.isNotEmpty()) fitnessList.average().roundToInt() else 92
        val fatigued = fitnessList.count { it < 74 }
        val budget = transferEngine.loadState(clubId).userBudgetGbp

        val topGap = gapReport.gaps.firstOrNull()
        val advice = when {
            fatigued >= 4 -> "Cảnh báo thể lực: có $fatigued trụ cột dưới 74% thể lực. Nên xoay tua và chuyển giáo án phục hồi."
            schedule.isPreSeason -> "Tiền mùa giải: nên đá 4–6 trận giao hữu tăng dần độ khó để đưa cảm giác bóng lên trên 85%."
            topGap != null && topGap.urgencyScore >= 28 -> "Ưu tiên nhân sự cho sơ đồ ${blueprint.primaryFormation}: ${gapReport.summaryVi}"
            else -> "Đội hình vận hành ổn định theo sơ đồ ${blueprint.primaryFormation} (${managerDna.styleLabelVi}). Sẵn sàng thi đấu."
        }

        return ClubBlackboard(
            clubId = clubId,
            clubName = WorldCatalog.clubNameByIntId(clubId),
            archetype = gapReport.archetype,
            managerDna = managerDna,
            dofDna = dofDna,
            hoydDna = hoydDna,
            blueprint = blueprint,
            squadGapReport = gapReport,
            avgFirstTeamCa = gapReport.avgFirstTeamCa,
            avgFitness = avgFit,
            fatiguedCount = fatigued,
            schedule = schedule,
            budgetGbp = budget,
            boardConfidence = boardConfidence,
            headlineAdviceVi = advice
        )
    }

    fun proposeMatchSquad(
        blackboard: ClubBlackboard,
        importance: MatchImportance,
        currentYear: Int,
        currentEpochDay: Int
    ): SquadSelectionProposal {
        val rules = loadRules(context)
        val weightObj = rules.optJSONObject("selectionWeights")?.optJSONObject(importance.code)
        val wCa = weightObj?.optDouble("wCa", 0.50) ?: 0.50
        val wFit = weightObj?.optDouble("wFitness", 0.28) ?: 0.28
        val wSharp = weightObj?.optDouble("wSharpness", 0.14) ?: 0.14
        val wYouth = weightObj?.optDouble("wYouthPa", 0.08) ?: 0.08
        val fatThresh = weightObj?.optInt("fatiguePenaltyThreshold", 74) ?: 74
        val fatPenalty = weightObj?.optInt("fatiguePenaltyPoints", 26) ?: 26

        val youthTrustBonus = (blackboard.managerDna.youthTrust - 50) * 0.18
        val rotationBoost = (blackboard.managerDna.rotationDiscipline - 50) * 0.15

        val firstPool = PlayerDatabase.getSquadForClubByTier(context, blackboard.clubId, CareerWorldDb.TIER_FIRST)
            .filterNot {
                playerState.isReleased(it.id) ||
                    playerState.isOnLeave(it.id) ||
                    playerState.getSuspendedMatches(it.id) > 0 ||
                    medicalEngine.isUnavailableForMatch(it.id)
            }
        val u21Pool = PlayerDatabase.getSquadForClubByTier(context, blackboard.clubId, CareerWorldDb.TIER_U21)
            .filterNot {
                playerState.isReleased(it.id) ||
                    playerState.isOnLeave(it.id) ||
                    playerState.getSuspendedMatches(it.id) > 0 ||
                    medicalEngine.isUnavailableForMatch(it.id)
            }
            .sortedByDescending { it.pa }
            .take(if (importance == MatchImportance.LIGHT || importance == MatchImportance.FRIENDLY) 8 else 4)

        val combined = (firstPool + u21Pool).distinctBy { it.id }

        val scored = combined.map { p ->
            val age = (currentYear - p.birthYear).coerceIn(15, 45)
            val fit = estimatePlayerFitness(p.id, currentEpochDay, blackboard.schedule.matchesInNext14Days)
            val sharp = estimatePlayerSharpness(p.id, blackboard.schedule.isPreSeason, currentEpochDay)
            val isYouth = age <= 21 && p.pa >= (blackboard.avgFirstTeamCa + 5).roundToInt()
            val caNorm = (p.ca / 2.0).coerceIn(20.0, 100.0)
            val paNorm = (p.pa / 2.0).coerceIn(20.0, 100.0)

            var total = caNorm * wCa + fit * wFit + sharp * wSharp + (if (isYouth) paNorm * wYouth + youthTrustBonus else 0.0)
            val note = when {
                fit < fatThresh -> {
                    total -= (fatPenalty + rotationBoost)
                    "Mệt ($fit%) — ưu tiên giữ sức"
                }
                isYouth -> "Tài năng trẻ (PA ${p.pa}) — giàu tiềm năng"
                sharp < 72 -> "Cần phút thi đấu lấy cảm giác bóng ($sharp%)"
                else -> "Thể lực tốt ($fit%), sẵn sàng đá chính"
            }
            PlayerSelectionScore(
                player = p,
                score = total.roundToInt().coerceIn(1, 100),
                fitness = fit,
                sharpness = sharp,
                isYouthProspect = isYouth,
                noteVi = note
            )
        }

        val bp = blackboard.blueprint
        val needByBucket = intArrayOf(1, bp.startDef, bp.startMid, bp.startFwd)
        val pickedIds = mutableSetOf<Int>()
        val starting = mutableListOf<PlayerSelectionScore>()

        for (b in 0..3) {
            val bestInBucket = scored
                .filter { posBucket(it.player.positionLabelVi) == b && it.player.id !in pickedIds }
                .sortedByDescending { it.score }
                .take(needByBucket[b])
            starting.addAll(bestInBucket)
            bestInBucket.forEach { pickedIds.add(it.player.id) }
        }
        if (starting.size < 11) {
            val fillers = scored
                .filter { it.player.id !in pickedIds }
                .sortedByDescending { it.score }
                .take(11 - starting.size)
            starting.addAll(fillers)
            fillers.forEach { pickedIds.add(it.player.id) }
        }

        val remaining = scored.filter { it.player.id !in pickedIds }.sortedByDescending { it.score }
        val bench = mutableListOf<PlayerSelectionScore>()
        remaining.firstOrNull { posBucket(it.player.positionLabelVi) == 0 }?.let {
            bench.add(it)
            pickedIds.add(it.player.id)
        }
        val youthBench = remaining.filter { it.player.id !in pickedIds && it.isYouthProspect }.take(2)
        bench.addAll(youthBench)
        youthBench.forEach { pickedIds.add(it.player.id) }
        val restBench = remaining.filter { it.player.id !in pickedIds }.take((7 - bench.size).coerceAtLeast(0))
        bench.addAll(restBench)

        val topCaIds = firstPool.sortedByDescending { it.ca }.take(11).map { it.id }.toSet()
        val rotatedCount = starting.count { it.player.id !in topCaIds }
        val youthCount = (starting + bench).count { it.isYouthProspect }

        val reason = "Sơ đồ ${bp.primaryFormation} (${importance.labelVi}): xoay tua $rotatedCount vị trí so với đội hình CA cao nhất, đưa $youthCount cầu thủ trẻ U21 giàu tiềm năng vào danh sách đăng ký để tránh quá tải thể lực."

        return SquadSelectionProposal(
            formation = bp.primaryFormation,
            importance = importance,
            startingEleven = starting,
            bench = bench,
            rotatedCount = rotatedCount,
            youthIncludedCount = youthCount,
            reasoningVi = reason
        )
    }

    fun proposeWeeklyTraining(blackboard: ClubBlackboard, currentEpochDay: Int): WeeklyTrainingPlan {
        val rules = loadRules(context)
        val templates = rules.optJSONArray("trainingTemplates") ?: JSONArray()
        val code = when {
            blackboard.schedule.isPreSeason -> "PRE_SEASON_SHARPNESS"
            blackboard.schedule.matchesInNext14Days >= 4 || blackboard.fatiguedCount >= 4 -> "CONGESTED_RECOVERY"
            blackboard.schedule.nextMatchImportance == MatchImportance.HIGH_STAKES -> "TACTICAL_PREP"
            blackboard.managerDna.trainingIntensity >= 75 && blackboard.avgFitness >= 86 -> "PHYSICAL_INTENSE"
            else -> "BALANCED_DEVELOPMENT"
        }
        var tpl: JSONObject? = null
        for (i in 0 until templates.length()) {
            val o = templates.optJSONObject(i) ?: continue
            if (o.optString("code") == code) {
                tpl = o
                break
            }
        }
        val reason = when (code) {
            "PRE_SEASON_SHARPNESS" -> "Đang trong giai đoạn tiền mùa giải — cần đẩy nhanh Match Sharpness và độ ăn ý sơ đồ ${blackboard.blueprint.primaryFormation}."
            "CONGESTED_RECOVERY" -> "Lịch thi đấu dày (${blackboard.schedule.matchesInNext14Days} trận/14 ngày) và có ${blackboard.fatiguedCount} cầu thủ mỏi cơ — ưu tiên hồi phục để tránh chấn thương."
            "TACTICAL_PREP" -> "Sắp đá trận cầu đinh gặp ${blackboard.schedule.nextOpponentName} sau ${blackboard.schedule.daysToNextMatch} ngày — tập trung rèn chiến thuật và bóng chết."
            "PHYSICAL_INTENSE" -> "HLV ${blackboard.managerDna.staffName} chuộng cường độ cao (${blackboard.managerDna.trainingIntensity}/100) và toàn đội đang sung mãn (${blackboard.avgFitness}%)."
            else -> "Lịch thi đấu vừa phải, thích hợp phát triển kỹ chiến thuật đồng đều cho cả Đội chính, U21 và U18."
        }
        return WeeklyTrainingPlan(
            templateCode = code,
            titleVi = tpl?.optString("titleVi", "Giáo án cân bằng tuần này") ?: "Giáo án cân bằng tuần này",
            intensityVi = tpl?.optString("intensityVi", "Trung bình (70%)") ?: "Trung bình (70%)",
            focusVi = tpl?.optString("focusVi", "Cân bằng thể lực, chiến thuật và phát triển cầu thủ trẻ.") ?: "",
            reasoningVi = reason,
            weekEpochDay = currentEpochDay
        )
    }

    fun saveAppliedTrainingPlan(plan: WeeklyTrainingPlan) {
        prefs.edit()
            .putString("applied_training_code", plan.templateCode)
            .putString("applied_training_title", plan.titleVi)
            .putInt("applied_training_epoch", plan.weekEpochDay)
            .apply()
    }

    fun getAppliedTrainingTitle(): String {
        return prefs.getString("applied_training_title", "") ?: ""
    }

    fun getAppliedTrainingCode(): String {
        return prefs.getString("applied_training_code", "BALANCED_DEVELOPMENT") ?: "BALANCED_DEVELOPMENT"
    }

    fun proposePreSeasonFriendlies(
        blackboard: ClubBlackboard,
        currentEpochDay: Int,
        seasonKickoffEpochDay: Int
    ): List<FriendlyPlanItem> {
        WorldCatalog.ensureLoaded(context)
        val rules = loadRules(context).optJSONObject("friendlyRules")
        val minRest = rules?.optInt("minRestDaysBeforeKickoff", 4) ?: 4
        val curve = rules?.optJSONArray("curve") ?: JSONArray()

        val userClub = WorldCatalog.clubById("c_${blackboard.clubId}")
        val allOther = WorldCatalog.clubs
            .filter { it.id != "c_${blackboard.clubId}" && it.divisionId != userClub?.divisionId }
            .ifEmpty { WorldCatalog.clubs.filter { it.id != "c_${blackboard.clubId}" } }
        val rng = Random(blackboard.clubId.toLong() * 53L + currentEpochDay.toLong())
        val pickedClubs = allOther.shuffled(rng).take(5)

        val latestDay = (seasonKickoffEpochDay - minRest).coerceAtLeast(currentEpochDay + 14)
        val span = (latestDay - currentEpochDay).coerceAtLeast(16)
        val count = pickedClubs.size.coerceIn(1, 5)
        val step = (span / (count + 1)).coerceAtLeast(3)

        val result = mutableListOf<FriendlyPlanItem>()
        for (i in 0 until count) {
            val club = pickedClubs[i]
            val oppId = club.id.removePrefix("c_").toIntOrNull() ?: (1000 + i)
            val matchEpoch = (currentEpochDay + step * (i + 1)).coerceAtMost(latestDay)
            val curveObj = if (i < curve.length()) curve.optJSONObject(i) else null
            result.add(
                FriendlyPlanItem(
                    opponentClubId = oppId,
                    opponentName = club.name,
                    epochDay = matchEpoch,
                    dateLabelVi = CalendarDataRepository.epochDayToDateLabelVi(matchEpoch),
                    difficultyVi = curveObj?.optString("difficultyVi", "Giao hữu chuẩn bị") ?: "Giao hữu chuẩn bị",
                    purposeVi = curveObj?.optString("purposeVi", "Kiểm tra đội hình và nâng cảm giác bóng.") ?: ""
                )
            )
        }
        return result
    }

    fun saveConfirmedFriendliesCount(count: Int) {
        prefs.edit().putInt("confirmed_friendlies_count", count).apply()
    }

    fun getConfirmedFriendliesCount(): Int = prefs.getInt("confirmed_friendlies_count", 0)

    fun evaluateThreeTierMovement(blackboard: ClubBlackboard, currentYear: Int, currentEpochDay: Int): List<YouthPromotionAction> {
        val rules = loadRules(context).optJSONObject("youthPromotionThresholds")
        val u18MinPa = rules?.optInt("u18ToU21MinPa", 118) ?: 118
        val u18MinAge = rules?.optInt("u18ToU21MinAge", 17) ?: 17
        val maxCaGap = rules?.optInt("u21ToFirstMaxCaGap", 14) ?: 14
        val minPaBonus = rules?.optInt("u21ToFirstMinPaBonus", 15) ?: 15
        val rehabThresh = rules?.optInt("rehabFitnessThreshold", 72) ?: 72

        val actions = mutableListOf<YouthPromotionAction>()

        val u18 = PlayerDatabase.getSquadForClubByTier(context, blackboard.clubId, CareerWorldDb.TIER_U18)
            .filterNot { playerState.isReleased(it.id) }
        for (p in u18.sortedByDescending { it.pa }) {
            val age = currentYear - p.birthYear
            if (age >= u18MinAge && p.pa >= u18MinPa) {
                actions.add(
                    YouthPromotionAction(
                        playerId = p.id,
                        playerName = p.displayName,
                        positionVi = p.positionLabelVi,
                        age = age,
                        ca = p.ca,
                        pa = p.pa,
                        fromTier = CareerWorldDb.TIER_U18,
                        toTier = CareerWorldDb.TIER_U21,
                        reasonVi = "Tài năng nổi bật ở U18 (PA ${p.pa}, $age tuổi) — đủ tầm lên U21 cọ xát."
                    )
                )
                if (actions.size >= 3) break
            }
        }

        val u21 = PlayerDatabase.getSquadForClubByTier(context, blackboard.clubId, CareerWorldDb.TIER_U21)
            .filterNot { playerState.isReleased(it.id) }
        val avgFirst = blackboard.avgFirstTeamCa
        var u21Promoted = 0
        for (p in u21.sortedByDescending { it.ca + (it.pa - it.ca) / 2 }) {
            val age = currentYear - p.birthYear
            if (p.ca >= (avgFirst - maxCaGap).roundToInt() && p.pa >= (avgFirst + minPaBonus).roundToInt()) {
                actions.add(
                    YouthPromotionAction(
                        playerId = p.id,
                        playerName = p.displayName,
                        positionVi = p.positionLabelVi,
                        age = age,
                        ca = p.ca,
                        pa = p.pa,
                        fromTier = CareerWorldDb.TIER_U21,
                        toTier = CareerWorldDb.TIER_FIRST,
                        reasonVi = "Đủ trình độ tiệm cận Đội chính (CA ${p.ca}/PA ${p.pa}) — đôn lên xoay tua theo DNA tin dùng cầu thủ trẻ."
                    )
                )
                u21Promoted++
                if (u21Promoted >= 2) break
            }
        }

        val first = PlayerDatabase.getSquadForClubByTier(context, blackboard.clubId, CareerWorldDb.TIER_FIRST)
            .filterNot { playerState.isReleased(it.id) }
        if (first.size > 23) {
            val surplus = first.sortedBy { it.ca }.take(2)
            for (p in surplus) {
                val age = currentYear - p.birthYear
                val sharp = estimatePlayerSharpness(p.id, blackboard.schedule.isPreSeason, currentEpochDay)
                if (age <= 22 || sharp < rehabThresh) {
                    actions.add(
                        YouthPromotionAction(
                            playerId = p.id,
                            playerName = p.displayName,
                            positionVi = p.positionLabelVi,
                            age = age,
                            ca = p.ca,
                            pa = p.pa,
                            fromTier = CareerWorldDb.TIER_FIRST,
                            toTier = CareerWorldDb.TIER_U21,
                            reasonVi = "Đội chính dư quân (${first.size} cầu thủ) — chuyển xuống U21 duy trì cảm giác bóng ($sharp%)."
                        )
                    )
                }
            }
        }

        return actions
    }

    fun applyYouthMovementAction(action: YouthPromotionAction) {
        CareerWorldDb.setPlayerSquadTier(
            context = context,
            careerId = careerId,
            personId = action.playerId,
            tier = action.toTier
        )
    }

    private fun buildDirectivesFromDna(
        clubId: Int,
        primaryFormation: String,
        secondaryFormation: String,
        dna: ManagerDna,
        importance: MatchImportance
    ): AiMatchDirectives {
        val subFitThreshold = (62 + (dna.rotationDiscipline - 50) / 5).coerceIn(58, 72)
        val youthSubMin = (76 - (dna.youthTrust - 50) / 4).coerceIn(64, 82)
        val chaseMin = (64 - (dna.riskAppetite - 50) / 5).coerceIn(54, 72)
        val protectMin = (82 - (50 - dna.attackingBias) / 5).coerceIn(72, 86)
        return AiMatchDirectives(
            clubId = clubId,
            formation = primaryFormation,
            secondaryFormation = secondaryFormation,
            importanceCode = importance.code,
            attackingBias = dna.attackingBias,
            possessionVsDirect = dna.possessionVsDirect,
            pressingIntensity = dna.pressingIntensity,
            tacticalFlexibility = dna.tacticalFlexibility,
            youthTrust = dna.youthTrust,
            subFitnessThreshold = subFitThreshold,
            youthSubMinute = youthSubMin,
            chaseGoalMinute = chaseMin,
            protectLeadMinute = protectMin
        )
    }

    fun buildFastMatchDirectives(clubId: Int, knockoutRules: Boolean): AiMatchDirectives {
        val dna = buildManagerDna(clubId)
        val persisted = if (careerId.isNotBlank()) CareerWorldDb.getClubAiState(context, careerId, clubId) else null
        val effectiveFormation = persisted?.primaryFormation?.takeIf { it.isNotBlank() } ?: dna.preferredFormation
        val importance = if (knockoutRules) MatchImportance.HIGH_STAKES else MatchImportance.STANDARD
        return buildDirectivesFromDna(clubId, effectiveFormation, dna.secondaryFormation, dna, importance)
    }

    fun buildMatchDirectives(blackboard: ClubBlackboard, importance: MatchImportance): AiMatchDirectives {
        return buildDirectivesFromDna(
            blackboard.clubId,
            blackboard.blueprint.primaryFormation,
            blackboard.blueprint.secondaryFormation,
            blackboard.managerDna,
            importance
        )
    }

    fun runDailyAiClubGovernanceTick(
        userClubId: Int,
        userDivisionId: String,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        loadedDivisionIds: List<String> = emptyList()
    ): Int {
        WorldCatalog.ensureLoaded(context)
        val effectiveDivs = if (loadedDivisionIds.isNotEmpty()) loadedDivisionIds else listOf(userDivisionId)
        val allLoadedClubs = effectiveDivs
            .flatMap { WorldCatalog.clubsForDivision(it) }
            .mapNotNull { it.id.removePrefix("c_").toIntOrNull() }
            .distinct()
            .filter { it > 0 && it != userClubId }
        val activeToday = allLoadedClubs
            .filter { (it + currentEpochDay) % 7 == 0 }
            .take(12)
        var actionsApplied = 0
        for (cid in activeToday) {
            val bb = buildClubBlackboard(cid, currentYear, currentMonth, currentDay, currentEpochDay)
            val existingAiState = CareerWorldDb.getClubAiState(context, careerId, cid)
            if (existingAiState == null) {
                CareerWorldDb.upsertClubAiState(
                    context = context,
                    careerId = careerId,
                    row = ClubAiStateRow(
                        clubId = cid,
                        managerId = bb.managerDna.staffId,
                        primaryFormation = bb.blueprint.primaryFormation,
                        tacticalFamiliarity = 72,
                        lastUpdatedEpoch = currentEpochDay
                    )
                )
            } else if (existingAiState.managerId != bb.managerDna.staffId) {
                CareerWorldDb.upsertClubAiState(
                    context = context,
                    careerId = careerId,
                    row = ClubAiStateRow(
                        clubId = cid,
                        managerId = bb.managerDna.staffId,
                        primaryFormation = bb.blueprint.primaryFormation,
                        tacticalFamiliarity = 42,
                        lastUpdatedEpoch = currentEpochDay
                    )
                )
            } else {
                CareerWorldDb.bumpClubTacticalFamiliarity(
                    context = context,
                    careerId = careerId,
                    clubId = cid,
                    delta = 2,
                    currentEpochDay = currentEpochDay,
                    maxFamiliarity = 96
                )
            }
            val moves = evaluateThreeTierMovement(bb, currentYear, currentEpochDay)
            moves.take(1).forEach {
                applyYouthMovementAction(it)
                actionsApplied++
            }
        }
        return actionsApplied
    }
}
