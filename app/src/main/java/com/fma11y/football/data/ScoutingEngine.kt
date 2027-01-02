package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.ai.AiBrainEngine
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.NextOppositionReport
import com.fma11y.football.model.PlayerDetail
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.ScoutReportRecord
import com.fma11y.football.model.ScoutingAssignment
import com.fma11y.football.model.ScoutingFocusType
import com.fma11y.football.model.ScoutingScope
import com.fma11y.football.model.StaffSummary
import com.fma11y.football.model.TimeSlice
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

class ScoutingEngine(private val context: Context, private val careerId: String) {
    private val transferEngine = TransferAiEngine(context, careerId)
    private val medicalEngine = MedicalEngine(context, careerId)
    private val playerState = PlayerStateStore(context, careerId)

    companion object {
        @Volatile
        private var cachedRules: JSONObject? = null

        fun loadRules(context: Context): JSONObject {
            cachedRules?.let { return it }
            val loaded = runCatching {
                val raw = context.assets.open("data/scouting_rules.json").bufferedReader().use { it.readText() }
                JSONObject(raw)
            }.getOrElse { JSONObject() }
            cachedRules = loaded
            return loaded
        }

        fun formatStars(stars: Double): String {
            val rounded = (stars * 2.0).roundToInt() / 2.0
            val clamped = rounded.coerceIn(0.5, 5.0)
            return if (clamped % 1.0 == 0.0) "${clamped.toInt()} sao" else String.format(Locale.US, "%.1f sao", clamped)
        }

        fun formatMaskedAttribute(actualValue: Int, knowledgePct: Int, personId: Int, attrIndex: Int): String {
            if (knowledgePct >= 100) return "$actualValue/20"
            if (knowledgePct < 35) return "?/20"
            val spread = if (knowledgePct >= 70) 2 else 4
            val seed = (personId * 131 + attrIndex * 17).toLong()
            val offset = Random(seed).nextInt(-spread / 2, spread / 2 + 1)
            val low = (actualValue - spread / 2 + offset).coerceIn(1, actualValue)
            val high = (actualValue + spread / 2 + offset).coerceIn(actualValue, 20)
            return if (low == high) "$low/20" else "$low–$high/20"
        }
    }

    fun getClubScouts(clubId: Int): List<StaffSummary> {
        if (clubId <= 0) return emptyList()
        return PlayerDatabase.getStaffForClub(context, clubId)
            .filter { it.jobVi.contains("Tuyển trạch", ignoreCase = true) }
            .sortedByDescending { it.ca }
    }

    fun getAverageScoutCa(clubId: Int): Int {
        val scouts = getClubScouts(clubId)
        if (scouts.isEmpty()) return 95
        return scouts.map { it.ca }.average().roundToInt().coerceIn(60, 195)
    }

    fun getChiefScoutName(clubId: Int): String {
        return getClubScouts(clubId).firstOrNull()?.displayName ?: "Trưởng bộ phận Tuyển trạch"
    }

    fun getMaxActiveAssignments(clubId: Int): Int {
        val count = getClubScouts(clubId).size
        return when {
            count >= 4 -> 5
            count == 3 -> 4
            count == 2 -> 3
            count == 1 -> 2
            else -> 1
        }
    }

    fun getDailyProgressGain(clubId: Int): Int {
        val avgCa = getAverageScoutCa(clubId)
        val rules = loadRules(context).optJSONObject("dailyProgress")
        val base = rules?.optInt("basePerDay", 12) ?: 12
        val bonusPer10 = rules?.optInt("scoutCaBonusPer10", 2) ?: 2
        val minGain = rules?.optInt("minPerDay", 10) ?: 10
        val maxGain = rules?.optInt("maxPerDay", 34) ?: 34
        val gain = base + ((avgCa - 80) / 10) * bonusPer10
        return gain.coerceIn(minGain, maxGain)
    }

    fun getClubBaselineCa(clubId: Int): Double {
        if (clubId <= 0) return 120.0
        val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
        if (squad.isEmpty()) return 120.0
        return squad.sortedByDescending { it.ca }.take(15).map { it.ca }.average().coerceIn(65.0, 175.0)
    }

    fun computeRelativeStars(valueCaOrPa: Int, clubBaselineCa: Double): Double {
        val diff = valueCaOrPa - clubBaselineCa
        val raw = 3.0 + (diff / 18.0)
        return ((raw * 2.0).roundToInt() / 2.0).coerceIn(0.5, 5.0)
    }

    fun evaluatePlayerReport(
        detail: PlayerDetail,
        userClubId: Int,
        currentYear: Int,
        currentMonth: Int,
        currentEpochDay: Int,
        knowledgePct: Int,
        activeTracking: Boolean,
        isOwnPlayer: Boolean = false
    ): ScoutReportRecord {
        val s = detail.summary
        val baselineCa = getClubBaselineCa(userClubId)
        val avgScoutCa = getAverageScoutCa(userClubId)
        val noiseMax = ((160 - avgScoutCa) / 15).coerceIn(0, 8)
        val noiseSeed = s.id.toLong() * 41L + userClubId.toLong()
        val noise = if (isOwnPlayer || knowledgePct >= 100 || noiseMax == 0) 0 else Random(noiseSeed).nextInt(-noiseMax, noiseMax + 1)

        val estCa = (s.ca + noise).coerceIn(1, 200)
        val estPa = (s.pa + noise).coerceIn(estCa, 200)
        val caStars = computeRelativeStars(estCa, baselineCa)
        val paStars = computeRelativeStars(estPa, baselineCa).coerceAtLeast(caStars)

        val valInfo = transferEngine.computeFairValuation(s, currentYear, currentMonth)
        val age = (currentYear - s.birthYear).coerceIn(15, 45)
        val seasonYear = if (currentMonth >= 7) currentYear else (currentYear - 1).coerceAtLeast(2026)
        val statRow = CareerWorldDb.getPlayerSeasonStat(s.id, seasonYear)
        val medSt = medicalEngine.getOrInitState(s.id, currentMonth in 6..7, currentEpochDay)

        val pros = mutableListOf<String>()
        val cons = mutableListOf<String>()

        if (caStars >= 4.0) pros.add("Đẳng cấp vượt trội, đủ sức đá chính ngay cho đội 1 (${formatStars(caStars)}).")
        else if (caStars >= 3.0) pros.add("Trình độ hiện tại phù hợp với mặt bằng đội 1 (${formatStars(caStars)}).")

        if (age <= 22 && paStars >= caStars + 1.0) {
            pros.add("Tiềm năng phát triển rất lớn (${formatStars(paStars)}), là khoản đầu tư dài hạn sáng giá.")
        }

        val pace = PlayerFormatters.attrValue(detail.attributes, 30)
        val accel = PlayerFormatters.attrValue(detail.attributes, 24)
        val stamina = PlayerFormatters.attrValue(detail.attributes, 33)
        val finishing = PlayerFormatters.attrValue(detail.attributes, 8)
        val passing = PlayerFormatters.attrValue(detail.attributes, 13)
        val tackling = PlayerFormatters.attrValue(detail.attributes, 16)
        val prof = PlayerFormatters.attrValue(detail.personality, 5)
        val det = PlayerFormatters.attrValue(detail.personality, 2)
        val pressure = PlayerFormatters.attrValue(detail.personality, 4)
        val temp = PlayerFormatters.attrValue(detail.personality, 7)

        if (pace >= 15 && accel >= 15) pros.add("Tốc độ và khả năng bứt phá rất ấn tượng.")
        if (finishing >= 15) pros.add("Khả năng dứt điểm sắc bén trước khung thành.")
        if (passing >= 15) pros.add("Nhãn quan và kỹ năng chuyền bóng ở mức xuất sắc.")
        if (tackling >= 15) pros.add("Tranh chấp và xoạc bóng cực kỳ chắc chắn.")
        if (prof >= 15 && det >= 14) pros.add("Tính chuyên nghiệp và quyết tâm cao, tập luyện tiến bộ nhanh.")
        if (pressure >= 15) pros.add("Bản lĩnh vững vàng, tỏa sáng tốt trong các trận cầu lớn.")
        if (valInfo.isBosmanEligible && !isOwnPlayer) pros.add("Sắp hết hạn hợp đồng, có thể tiếp cận ký miễn phí theo Luật Bosman.")
        if (statRow != null && statRow.apps >= 5 && statRow.avgRating >= 7.2) {
            pros.add(String.format(Locale.US, "Phong độ mùa này rất cao (%.2f điểm sau %d trận).", statRow.avgRating, statRow.apps))
        }

        if (caStars <= 2.0 && paStars <= 2.5) cons.add("Trình độ và trần tiềm năng còn thấp so với yêu cầu của đội 1.")
        if (stamina <= 9) cons.add("Thể lực nền tảng yếu, dễ xuống sức khi thi đấu mật độ dày.")
        if (medSt.recurrenceCount >= 2 || medSt.isInjured) cons.add("Có dấu hiệu mẫn cảm chấn thương hoặc đang trong giai đoạn hồi phục.")
        if (prof <= 8) cons.add("Tính chuyên nghiệp chưa cao, có thể chậm phát triển hơn tiềm năng.")
        if (temp <= 8) cons.add("Dễ mất bình tĩnh, tiềm ẩn nguy cơ nhận thẻ phạt không đáng có.")
        if (age >= 32) cons.add("Đã bước sang sườn dốc sự nghiệp ($age tuổi), giá trị bán lại thấp.")
        if (!isOwnPlayer && valInfo.askingPriceGbp > transferEngine.loadState(userClubId).userBudgetGbp && !valInfo.isBosmanEligible) {
            cons.add("CLB chủ quản yêu cầu mức phí cao hơn ngân sách chuyển nhượng hiện tại.")
        }

        if (pros.isEmpty()) pros.add("Lối chơi cân bằng, không có điểm yếu quá lộ liễu về kỹ chiến thuật.")
        if (cons.isEmpty()) cons.add("Chưa ghi nhận rủi ro lớn nào về chuyên môn hay tính cách.")

        val score = computeRecommendationScore(caStars, paStars, age, valInfo.isBosmanEligible, prof, statRow?.avgRating ?: 6.8, medSt.recurrenceCount)
        val grade = when {
            score >= 88 -> "A+"
            score >= 76 -> "A"
            score >= 62 -> "B"
            score >= 48 -> "C"
            score >= 34 -> "D"
            else -> "E"
        }

        val roleAuthor = if (isOwnPlayer) "Trợ lý HLV" else getChiefScoutName(userClubId)
        val summaryVi = buildString {
            append(if (isOwnPlayer) "Đánh giá nội bộ: " else "Khuyến nghị tuyển trạch hạng $grade: ")
            append("Hiện tại ${formatStars(caStars)}, tiềm năng ${formatStars(paStars)}. ")
            append(
                when (grade) {
                    "A+" -> "Mục tiêu ưu tiên hàng đầu, nên chốt ngay khi có cơ hội."
                    "A" -> "Bản hợp đồng rất chất lượng, phù hợp nâng cấp đội hình."
                    "B" -> "Lựa chọn tốt để xoay tua hoặc bổ sung chiều sâu."
                    "C" -> "Phương án dự phòng chấp nhận được nếu giá hợp lý."
                    "D" -> "Chưa thực sự nổi bật so với nhân sự hiện có."
                    else -> "Không khuyến nghị chiêu mộ."
                }
            )
        }

        return ScoutReportRecord(
            personId = s.id,
            knowledgePct = knowledgePct.coerceIn(0, 100),
            grade = grade,
            caStars = caStars,
            paStars = paStars,
            estimatedFeeGbp = if (isOwnPlayer) s.value.toLong() else valInfo.askingPriceGbp.toLong(),
            pros = pros.take(5),
            cons = cons.take(4),
            summaryVi = summaryVi,
            scoutName = roleAuthor,
            updatedEpoch = currentEpochDay,
            activeTracking = activeTracking && knowledgePct < 100
        )
    }

    private fun computeRecommendationScore(
        caStars: Double,
        paStars: Double,
        age: Int,
        isBosman: Boolean,
        prof: Int,
        avgRating: Double,
        injuryRecurrence: Int
    ): Int {
        var score = (caStars * 13.0 + paStars * 9.0).roundToInt()
        if (age <= 22 && paStars >= 3.5) score += 8
        if (age >= 32) score -= 10
        if (isBosman) score += 7
        if (prof >= 15) score += 4
        if (avgRating >= 7.2) score += 5
        if (injuryRecurrence >= 2) score -= 8
        return score.coerceIn(10, 100)
    }

    fun startIndividualScouting(
        personId: Int,
        userClubId: Int,
        currentYear: Int,
        currentMonth: Int,
        currentEpochDay: Int
    ): ScoutReportRecord? {
        if (careerId.isBlank() || personId <= 0) return null
        CareerWorldDb.setActiveCareer(context, careerId)
        val detail = PlayerDatabase.getPlayerDetail(context, personId) ?: return null
        val existing = CareerWorldDb.getScoutReport(personId)
        val nextKnowledge = ((existing?.knowledgePct ?: 0) + getDailyProgressGain(userClubId)).coerceIn(20, 100)
        val rec = evaluatePlayerReport(
            detail = detail,
            userClubId = userClubId,
            currentYear = currentYear,
            currentMonth = currentMonth,
            currentEpochDay = currentEpochDay,
            knowledgePct = nextKnowledge,
            activeTracking = nextKnowledge < 100
        )
        CareerWorldDb.upsertScoutReport(context, careerId, rec)
        if (nextKnowledge >= 100) {
            playerState.markScouted(personId)
        }
        return rec
    }

    fun createPresetAssignment(
        userClubId: Int,
        focusType: ScoutingFocusType,
        positionFilter: String,
        currentEpochDay: Int
    ): Pair<Boolean, String> {
        if (careerId.isBlank() || userClubId <= 0) return false to "Chưa có sự nghiệp đang hoạt động."
        CareerWorldDb.setActiveCareer(context, careerId)
        val active = CareerWorldDb.loadScoutingAssignments().count { it.active }
        val maxActive = getMaxActiveAssignments(userClubId)
        if (active >= maxActive) {
            return false to "Đội ngũ tuyển trạch hiện chỉ đảm nhận tối đa $maxActive chiến dịch song song. Hãy tạm dừng hoặc xóa bớt chiến dịch cũ."
        }
        val scope = CareerWorldDb.getScoutingScope(context, careerId)
        val budget = transferEngine.loadState(userClubId).userBudgetGbp.coerceAtLeast(1_000_000L)
        val (minAge, maxAge, maxFee) = when (focusType) {
            ScoutingFocusType.WONDERKIDS -> Triple(15, 21, budget * 2L)
            ScoutingFocusType.FIRST_TEAM -> Triple(20, 30, budget * 2L)
            ScoutingFocusType.BOSMAN_EXPIRING -> Triple(18, 33, 500_000L)
            ScoutingFocusType.POSITION_NEED -> Triple(17, 30, budget * 2L)
        }
        val posLabel = if (positionFilter == "ALL") "Mọi vị trí" else positionFilter
        val nameVi = "${focusType.labelVi} ($posLabel)"
        val scouts = getClubScouts(userClubId)
        val assignedScout = if (scouts.isNotEmpty()) scouts[active % scouts.size].displayName else "Trưởng bộ phận Tuyển trạch"

        val assignment = ScoutingAssignment(
            id = 0,
            nameVi = nameVi,
            scoutName = assignedScout,
            positionFilter = positionFilter,
            minAge = minAge,
            maxAge = maxAge,
            maxFeeGbp = maxFee,
            scope = scope,
            focusType = focusType,
            active = true,
            lastRunEpoch = currentEpochDay - 7,
            foundCount = 0
        )
        CareerWorldDb.insertScoutingAssignment(context, careerId, assignment)
        return true to "Đã giao chiến dịch \"$nameVi\" cho $assignedScout."
    }

    fun setScoutingScope(userClubId: Int, scope: ScoutingScope): String {
        if (careerId.isBlank()) return "Chưa có sự nghiệp."
        CareerWorldDb.setScoutingScope(context, careerId, scope)
        val cur = SettingsStore(context).loadGameplay().currency
        val costStr = if (scope.monthlyCostGbp <= 0L) "Miễn phí" else "${FinanceEngine.formatMoneyLong(scope.monthlyCostGbp, cur)}/tháng"
        return "Đã đổi phạm vi trinh sát sang ${scope.labelVi} ($costStr)."
    }

    fun buildNextOppositionReport(
        userClubId: Int,
        seasonState: LeagueSeasonState?,
        leagueEngine: LeagueEngine,
        currentYear: Int,
        currentMonth: Int,
        currentEpochDay: Int
    ): NextOppositionReport? {
        if (userClubId <= 0 || seasonState == null) return null
        val fx = leagueEngine.getNextFixtureForClub(seasonState, userClubId) ?: return null
        val isHome = fx.homeClubId == userClubId
        val oppId = if (isHome) fx.awayClubId else fx.homeClubId
        val oppName = if (isHome) fx.awayName else fx.homeName

        val aiBrain = AiBrainEngine(context, careerId)
        val dna = aiBrain.buildManagerDna(oppId)

        val div = WorldCatalog.divisionById(seasonState.divisionId)
        val rules = CalendarDataRepository.getLeagueRules(
            context,
            seasonState.divisionId,
            seasonState.divisionName,
            div?.tier ?: 1,
            seasonState.clubIds.size
        )
        val table = leagueEngine.computeStandings(seasonState, rules)
        val oppRow = table.firstOrNull { it.clubId == oppId }
        val rankLabel = if (oppRow != null) {
            "Hạng ${oppRow.position}/${table.size} (${oppRow.pts} điểm, hiệu số ${oppRow.gf - oppRow.ga})"
        } else {
            "Chưa xếp hạng"
        }
        val formVi = oppRow?.form?.takeLast(5)?.joinToString(" - ")?.ifBlank { "Chưa đá" } ?: "Chưa đá"

        val oppSquad = PlayerDatabase.getSquadForClubByTier(context, oppId, CareerWorldDb.TIER_FIRST)
        val seasonYear = if (currentMonth >= 7) currentYear else (currentYear - 1).coerceAtLeast(2026)
        val oppStats = CareerWorldDb.getSeasonStatsForClubs(seasonYear, setOf(oppId)).associateBy { it.personId }

        val keyPlayers = oppSquad.sortedByDescending { p ->
            p.ca + (oppStats[p.id]?.goals ?: 0) * 6
        }.take(3).map { p ->
            val st = oppStats[p.id]
            val goalTag = if (st != null && st.goals > 0) ", ${st.goals} bàn mùa này" else ""
            "${p.displayName} (${p.positionLabelVi}, CA ${p.ca}$goalTag)"
        }

        val weaknesses = mutableListOf<String>()
        val gks = oppSquad.filter { it.positionLabelVi.contains("TM", ignoreCase = true) || it.positionLabelVi.contains("Thủ môn", ignoreCase = true) }
        val avgCa = oppSquad.take(14).map { it.ca }.average().takeIf { !it.isNaN() } ?: 110.0
        val bestGkCa = gks.maxOfOrNull { it.ca } ?: 0
        if (bestGkCa > 0 && bestGkCa < avgCa - 8) {
            weaknesses.add("Vị trí thủ môn là mắt xích yếu hơn mặt bằng chung, nên khuyến khích sút xa.")
        }
        val injuredCount = oppSquad.take(16).count { medicalEngine.getOrInitState(it.id, currentMonth in 6..7, currentEpochDay).isInjured }
        val tiredCount = oppSquad.take(14).count { medicalEngine.getOrInitState(it.id, currentMonth in 6..7, currentEpochDay).condition < 78 }
        if (injuredCount >= 2) weaknesses.add("Đối thủ đang có $injuredCount trụ cột gặp chấn thương.")
        if (tiredCount >= 3) weaknesses.add("Nhiều cầu thủ đối phương có dấu hiệu quá tải thể lực, dễ hụt hơi hiệp 2.")
        if (dna.pressingIntensity >= 15) weaknesses.add("Đối thủ pressing rất cao, thường để lộ khoảng trống sau lưng hàng thủ nếu phất bóng phản công nhanh.")
        if (dna.attackingBias <= 8) weaknesses.add("Đối thủ chơi phòng ngự lùi sâu, cần kiên nhẫn luân chuyển bóng và tận dụng bóng bổng/cố định.")
        if (weaknesses.isEmpty()) weaknesses.add("Đội hình đối thủ tương đối đồng đều, cần kiểm soát tốt tuyến giữa.")

        val advice = buildString {
            append("Gợi ý khắc chế: ")
            when {
                dna.pressingIntensity >= 15 -> append("Giữ cự ly đội hình hợp lý, ưu tiên chuyền trực diện ra sau lưng hậu vệ biên và tăng tốc độ phản công.")
                dna.possessionVsDirect >= 15 -> append("Áp sát quyết liệt ở khu vực giữa sân để cắt nguồn cung bóng, chờ cơ hội chuyển trạng thái nhanh.")
                dna.attackingBias >= 15 -> append("Chơi cân bằng hoặc phòng ngự phản công trong 20 phút đầu để giảm nhịp hưng phấn của đối thủ.")
                else -> append("Chủ động áp đặt nhịp độ, dâng cao biên và khai thác khoảng trống hành lang trong.")
            }
        }

        return NextOppositionReport(
            opponentClubId = oppId,
            opponentName = oppName,
            matchDateLabelVi = fx.dateLabelVi,
            round = fx.round,
            isHome = isHome,
            formationVi = "${dna.preferredFormation} (phương án 2: ${dna.secondaryFormation})",
            styleVi = dna.styleLabelVi,
            managerName = dna.staffName.ifBlank { "HLV trưởng" },
            rankLabelVi = rankLabel,
            formVi = formVi,
            keyPlayers = keyPlayers,
            weaknesses = weaknesses,
            tacticalAdviceVi = advice
        )
    }

    fun runDailyScoutingTick(
        userClubId: Int,
        seasonState: LeagueSeasonState?,
        leagueEngine: LeagueEngine,
        financeEngine: FinanceEngine,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ) {
        if (careerId.isBlank() || userClubId <= 0) return
        CareerWorldDb.setActiveCareer(context, careerId)
        WorldCatalog.ensureLoaded(context)

        if (currentDay == 1) {
            val scope = CareerWorldDb.getScoutingScope(context, careerId)
            if (scope.monthlyCostGbp > 0L) {
                val feeKey = "scout_fee_${currentYear}_$currentMonth"
                if (CareerWorldDb.getMeta(context, careerId, feeKey) != "1") {
                    val fin = financeEngine.loadState(userClubId)
                    fin.balanceGbp -= scope.monthlyCostGbp
                    financeEngine.saveState(fin, userClubId)
                    val db = CareerWorldDb.getWritableDb(context, careerId)
                    CareerWorldDb.setMeta(db, feeKey, "1")
                }
            }
        }

        val gain = getDailyProgressGain(userClubId)
        val tracked = CareerWorldDb.loadActiveTrackedScoutReports()
        val completedNames = mutableListOf<String>()
        for (rec in tracked) {
            val nextPct = (rec.knowledgePct + gain).coerceAtMost(100)
            val detail = PlayerDatabase.getPlayerDetail(context, rec.personId) ?: continue
            val updated = evaluatePlayerReport(
                detail = detail,
                userClubId = userClubId,
                currentYear = currentYear,
                currentMonth = currentMonth,
                currentEpochDay = currentEpochDay,
                knowledgePct = nextPct,
                activeTracking = nextPct < 100
            )
            CareerWorldDb.upsertScoutReport(context, careerId, updated)
            if (nextPct >= 100) {
                playerState.markScouted(rec.personId)
                completedNames.add("${detail.summary.displayName} (Hạng ${updated.grade}, ${formatStars(updated.caStars)} / ${formatStars(updated.paStars)})")
            }
        }
        if (completedNames.isNotEmpty()) {
            val item = CareerNewsItem(
                id = inboxState.nextNewsId++,
                typeCode = "SCOUT_INDIVIDUAL_COMPLETE",
                category = NewsCategory.TRANSFERS,
                sender = getChiefScoutName(userClubId),
                title = "Hoàn tất báo cáo tuyển trạch: ${completedNames.size} cầu thủ",
                body = "Đội ngũ tuyển trạch đã mở khóa đầy đủ 100% thông tin và chỉ số cho các cầu thủ sau:\n\n${completedNames.joinToString("\n") { "• $it" }}\n\nBạn có thể vào Trung tâm Tuyển trạch hoặc Hồ sơ cầu thủ để xem chi tiết Ưu & Nhược điểm.",
                dateEpochDay = currentEpochDay,
                dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                slice = TimeSlice.MORNING,
                importance = 1,
                responseLevel = ResponseLevel.INFO,
                relatedClubId = userClubId
            )
            inboxState.items.add(0, item)
        }

        val assignments = CareerWorldDb.loadScoutingAssignments().filter { it.active }
        val topFinds = mutableListOf<String>()
        for (a in assignments) {
            if (currentEpochDay - a.lastRunEpoch < 7) continue
            val candidates = fetchCandidatesForAssignment(a, userClubId, currentYear)
            var foundThisRun = 0
            for (cand in candidates.take(4)) {
                val detail = PlayerDatabase.getPlayerDetail(context, cand.id) ?: continue
                val existing = CareerWorldDb.getScoutReport(cand.id)
                val newPct = maxOf(existing?.knowledgePct ?: 0, 75)
                val rec = evaluatePlayerReport(
                    detail = detail,
                    userClubId = userClubId,
                    currentYear = currentYear,
                    currentMonth = currentMonth,
                    currentEpochDay = currentEpochDay,
                    knowledgePct = newPct,
                    activeTracking = false
                )
                CareerWorldDb.upsertScoutReport(context, careerId, rec)
                foundThisRun++
                if (rec.grade == "A+" || rec.grade == "A") {
                    topFinds.add("${cand.displayName} (${cand.positionLabelVi}, ${currentYear - cand.birthYear}t, Hạng ${rec.grade}, ${formatStars(rec.caStars)}/${formatStars(rec.paStars)})")
                }
            }
            CareerWorldDb.updateScoutingAssignment(
                context,
                careerId,
                a.copy(lastRunEpoch = currentEpochDay, foundCount = a.foundCount + foundThisRun)
            )
        }
        if (topFinds.isNotEmpty()) {
            val item = CareerNewsItem(
                id = inboxState.nextNewsId++,
                typeCode = "SCOUT_ASSIGNMENT_UPDATE",
                category = NewsCategory.TRANSFERS,
                sender = getChiefScoutName(userClubId),
                title = "Báo cáo Tuyển trạch: Phát hiện ${topFinds.size} mục tiêu hạng A / A+",
                body = "Các chiến dịch tìm kiếm đang chạy vừa gửi về những đề xuất sáng giá nhất:\n\n${topFinds.distinct().take(8).joinToString("\n") { "• $it" }}\n\nMở mục Chuyển nhượng -> Tuyển trạch để xem đầy đủ Ưu/Nhược điểm và thêm vào Danh sách theo dõi.",
                dateEpochDay = currentEpochDay,
                dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                slice = TimeSlice.MORNING,
                importance = 1,
                responseLevel = ResponseLevel.INFO,
                relatedClubId = userClubId
            )
            inboxState.items.add(0, item)
        }

        if (seasonState != null) {
            val nextFx = leagueEngine.getNextFixtureForClub(seasonState, userClubId)
            if (nextFx != null) {
                val daysUntil = nextFx.epochDay - currentEpochDay
                if (daysUntil in 1..2) {
                    val sentKey = "opp_report_${nextFx.id}"
                    if (CareerWorldDb.getMeta(context, careerId, sentKey) != "1") {
                        val rep = buildNextOppositionReport(userClubId, seasonState, leagueEngine, currentYear, currentMonth, currentEpochDay)
                        if (rep != null) {
                            val body = buildString {
                                append("Báo cáo trinh sát đối thủ trận tới — Vòng ${rep.round} (${rep.matchDateLabelVi}):\n")
                                append("• Đối thủ: ${rep.opponentName} (${if (rep.isHome) "Sân nhà" else "Sân khách"})\n")
                                append("• HLV & Lối chơi: ${rep.managerName} • ${rep.styleVi}\n")
                                append("• Sơ đồ dự kiến: ${rep.formationVi}\n")
                                append("• Vị trí & Phong độ: ${rep.rankLabelVi} • 5 trận gần nhất: ${rep.formVi}\n\n")
                                append("Cầu thủ nguy hiểm cần kèm chặt:\n")
                                rep.keyPlayers.forEach { append("• $it\n") }
                                append("\nĐiểm yếu có thể khai thác:\n")
                                rep.weaknesses.forEach { append("• $it\n") }
                                append("\n${rep.tacticalAdviceVi}")
                            }
                            val item = CareerNewsItem(
                                id = inboxState.nextNewsId++,
                                typeCode = "NEXT_OPPOSITION_SCOUT_REPORT",
                                category = NewsCategory.COMPETITIONS,
                                sender = getChiefScoutName(userClubId),
                                title = "Báo cáo đối thủ trận tới: ${rep.opponentName} (Vòng ${rep.round})",
                                body = body,
                                dateEpochDay = currentEpochDay,
                                dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                                slice = TimeSlice.MORNING,
                                importance = 1,
                                responseLevel = ResponseLevel.INFO,
                                relatedClubId = rep.opponentClubId
                            )
                            inboxState.items.add(0, item)
                            val db = CareerWorldDb.getWritableDb(context, careerId)
                            CareerWorldDb.setMeta(db, sentKey, "1")
                        }
                    }
                }
            }
        }
    }

    private fun fetchCandidatesForAssignment(
        a: ScoutingAssignment,
        userClubId: Int,
        currentYear: Int
    ): List<PlayerSummary> {
        val rawPool = when (a.focusType) {
            ScoutingFocusType.WONDERKIDS -> PlayerDatabase.getWorldWonderkids(context, userClubId, currentYear - 21, 35)
            ScoutingFocusType.BOSMAN_EXPIRING -> PlayerDatabase.getFreeAndExpiringPlayers(context, currentYear + 1, 40)
            ScoutingFocusType.FIRST_TEAM, ScoutingFocusType.POSITION_NEED -> {
                if (a.scope == ScoutingScope.DOMESTIC) {
                    val userClub = WorldCatalog.clubById("c_$userClubId")
                    val divClubs = userClub?.let { WorldCatalog.clubsForDivision(it.divisionId) }.orEmpty()
                    val pool = mutableListOf<PlayerSummary>()
                    for (c in divClubs.shuffled(Random(a.id.toLong() + currentYear)).take(6)) {
                        val cid = c.id.removePrefix("c_").toIntOrNull() ?: continue
                        if (cid == userClubId) continue
                        pool.addAll(PlayerDatabase.getSquadForClubByTier(context, cid, CareerWorldDb.TIER_FIRST).take(8))
                    }
                    pool
                } else {
                    PlayerDatabase.getTopWorldStars(context, userClubId, 40)
                }
            }
        }
        return rawPool.filter { p ->
            if (p.clubId == userClubId) return@filter false
            val age = currentYear - p.birthYear
            if (age < a.minAge || age > a.maxAge) return@filter false
            if (a.positionFilter != "ALL" && !matchesPositionFilter(p.positionLabelVi, a.positionFilter)) return@filter false
            if (a.focusType != ScoutingFocusType.BOSMAN_EXPIRING && p.value.toLong() > a.maxFeeGbp) return@filter false
            true
        }.shuffled(Random(a.lastRunEpoch.toLong() * 31L + a.id.toLong()))
    }

    private fun matchesPositionFilter(posVi: String, filter: String): Boolean {
        return when (filter) {
            "TM" -> posVi.contains("TM", ignoreCase = true) || posVi.contains("Thủ môn", ignoreCase = true)
            "HV" -> posVi.contains("HV", ignoreCase = true) || posVi.contains("SW", ignoreCase = true)
            "TV" -> posVi.contains("TV", ignoreCase = true)
            "TĐ" -> posVi.contains("TĐ", ignoreCase = true) || posVi.contains("Tiền đạo", ignoreCase = true)
            else -> true
        }
    }
}
