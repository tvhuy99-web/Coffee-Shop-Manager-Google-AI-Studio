package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.CurrencyUnit
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.LeagueStandingRow
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.SeasonHistoryRecord
import com.fma11y.football.model.SeasonRolloverOutcome
import com.fma11y.football.model.TimeSlice
import java.util.Locale
import kotlin.math.roundToLong
import kotlin.random.Random

class SeasonRolloverEngine(private val context: Context, private val careerId: String) {

    fun runDailyRolloverCheck(
        userClubId: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState,
        leagueEngine: LeagueEngine,
        financeEngine: FinanceEngine,
        loadedNationCodes: Set<String> = emptySet(),
        loadedDivisionIds: List<String> = emptyList()
    ): SeasonRolloverOutcome {
        if (careerId.isBlank() || userClubId <= 0) {
            return SeasonRolloverOutcome(false, currentYear - 1, "")
        }
        CareerWorldDb.setActiveCareer(context, careerId)
        WorldCatalog.ensureLoaded(context)

        if ((currentMonth == 5 && currentDay >= 31) || (currentMonth == 6 && currentDay < 30)) {
            checkMay31ContractWarning(userClubId, currentYear, currentEpochDay, inboxState)
        }

        var ranRollover = false
        var summaryVi = ""
        val completedSeasonYear = currentYear - 1

        if (currentMonth == 6 && currentDay >= 15) {
            val doneKey = "rollover_done_$completedSeasonYear"
            if (CareerWorldDb.getMeta(context, careerId, doneKey) != "1") {
                summaryVi = executeJune15Rollover(
                    userClubId = userClubId,
                    completedSeasonYear = completedSeasonYear,
                    currentYear = currentYear,
                    currentMonth = currentMonth,
                    currentDay = currentDay,
                    currentEpochDay = currentEpochDay,
                    inboxState = inboxState,
                    leagueEngine = leagueEngine,
                    financeEngine = financeEngine,
                    loadedNationCodes = loadedNationCodes
                )
                val db = CareerWorldDb.getWritableDb(context, careerId)
                CareerWorldDb.setMeta(db, doneKey, "1")
                ranRollover = true
            }
        }

        if ((currentMonth == 6 && currentDay >= 30) || (currentMonth == 7 && currentDay <= 15)) {
            val doneKey = "june30_done_$currentYear"
            if (CareerWorldDb.getMeta(context, careerId, doneKey) != "1") {
                executeJune30ContractsAndRetirements(
                    userClubId = userClubId,
                    currentYear = currentYear,
                    currentEpochDay = currentEpochDay,
                    inboxState = inboxState,
                    loadedDivisionIds = loadedDivisionIds
                )
                val db = CareerWorldDb.getWritableDb(context, careerId)
                CareerWorldDb.setMeta(db, doneKey, "1")
            }
        }

        return SeasonRolloverOutcome(ranRollover, completedSeasonYear, summaryVi)
    }

    private fun checkMay31ContractWarning(
        userClubId: Int,
        currentYear: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ) {
        val warnKey = "may31_warn_$currentYear"
        if (CareerWorldDb.getMeta(context, careerId, warnKey) == "1") return
        val db = CareerWorldDb.getWritableDb(context, careerId)
        CareerWorldDb.setMeta(db, warnKey, "1")

        val transferEngine = TransferAiEngine(context, careerId)
        val playerState = PlayerStateStore(context, careerId)
        val squad = (
            PlayerDatabase.getSquadForClubByTier(context, userClubId, CareerWorldDb.TIER_FIRST) +
                PlayerDatabase.getSquadForClubByTier(context, userClubId, CareerWorldDb.TIER_U21) +
                PlayerDatabase.getSquadForClubByTier(context, userClubId, CareerWorldDb.TIER_U18)
            ).distinctBy { it.id }.filterNot { playerState.isReleased(it.id) }

        val expiring = squad.filter { p ->
            val v = transferEngine.computeFairValuation(p, currentYear, 5)
            v.contractEnd.startsWith("$currentYear-") || v.contractMonthsLeft <= 1
        }
        if (expiring.isEmpty()) return

        val names = expiring.take(12).joinToString("\n") { p ->
            "• ${p.displayName} (${p.positionLabelVi}, ${currentYear - p.birthYear} tuổi)"
        }
        val extra = if (expiring.size > 12) "\n... và ${expiring.size - 12} cầu thủ khác." else ""
        val item = CareerNewsItem(
            id = inboxState.nextNewsId++,
            typeCode = "CONTRACT_EXPIRY_WARNING",
            category = NewsCategory.TRANSFERS,
            sender = "Giám đốc Thể thao CLB",
            title = "Cảnh báo: ${expiring.size} cầu thủ sắp hết hạn hợp đồng vào 30/06/$currentYear",
            body = "Còn đúng 30 ngày nữa các cầu thủ sau sẽ hết hạn hợp đồng và trở thành cầu thủ tự do nếu không được gia hạn:\n\n$names$extra\n\nHãy vào mục Đội hình để đàm phán gia hạn hoặc chuẩn bị phương án thay thế.",
            dateEpochDay = currentEpochDay,
            dateLabelVi = NewsStore.formatDateVi(currentYear, 5, 31, TimeSlice.MORNING),
            slice = TimeSlice.MORNING,
            importance = 2,
            responseLevel = ResponseLevel.INFO,
            relatedClubId = userClubId
        )
        inboxState.items.add(0, item)
    }

    private fun executeJune15Rollover(
        userClubId: Int,
        completedSeasonYear: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState,
        leagueEngine: LeagueEngine,
        financeEngine: FinanceEngine,
        loadedNationCodes: Set<String> = emptySet()
    ): String {
        val userClub = WorldCatalog.clubById("c_$userClubId")
        val userDivId = userClub?.divisionId ?: ""
        val userDiv = WorldCatalog.divisionById(userDivId)
        val nationCode = userDiv?.nationCode ?: "ENG"
        val allRolloverNations = (loadedNationCodes + nationCode).filter { it.isNotBlank() }.distinct()

        val divStates = LinkedHashMap<String, LeagueSeasonState>()
        val divStandings = LinkedHashMap<String, List<LeagueStandingRow>>()
        val divRules = LinkedHashMap<String, com.fma11y.football.model.LeagueRulesSummary>()
        val overrides = HashMap<Int, String>()
        val promotedToUserDiv = mutableListOf<String>()
        val relegatedFromUserDiv = mutableListOf<String>()
        var userPromoted = false
        var userRelegated = false
        var userNewDivId = userDivId

        for (nc in allRolloverNations) {
            val nationDivisions = WorldCatalog.divisionsForNation(nc, includeExtra = true).sortedBy { it.tier }
            for (div in nationDivisions) {
                val st = leagueEngine.loadOrCreateDivision(div.id, completedSeasonYear, CareerWorldDb.TIER_FIRST)
                leagueEngine.finishRemainingFixtures(st)
                val rules = CalendarDataRepository.getLeagueRules(context, div.id, div.nameVi, div.tier, st.clubIds.size)
                val table = leagueEngine.computeStandings(st, rules)
                divStates[div.id] = st
                divStandings[div.id] = table
                divRules[div.id] = rules
            }

            for (i in 0 until nationDivisions.size - 1) {
                val upper = nationDivisions[i]
                val lower = nationDivisions[i + 1]
            if (lower.tier != upper.tier + 1) continue
            val upperTable = divStandings[upper.id].orEmpty()
            val lowerTable = divStandings[lower.id].orEmpty()
            val upperRules = divRules[upper.id] ?: continue
            val lowerRules = divRules[lower.id] ?: continue
            if (upperTable.size < 4 || lowerTable.size < 4) continue

            val relCount = upperRules.relegationSpots.coerceAtLeast(0)
            val promoDirect = lowerRules.promoSpots.coerceAtLeast(0)
            val promoPlayoffWinner = if (lowerRules.playoffSpots > 0) 1 else 0
            val swapCount = minOf(
                relCount.coerceAtLeast(1),
                (promoDirect + promoPlayoffWinner).coerceAtLeast(1),
                upperTable.size / 3,
                lowerTable.size / 3
            )
            if (swapCount <= 0) continue

            val relegated = upperTable.takeLast(swapCount)
            val directPromoted = lowerTable.take(minOf(promoDirect, swapCount))
            val remainingPromoSlots = (swapCount - directPromoted.size).coerceAtLeast(0)
            val playoffPool = lowerTable.drop(directPromoted.size).take(lowerRules.playoffSpots.coerceAtLeast(remainingPromoSlots))
            val rng = Random(completedSeasonYear.toLong() * 97L + lower.id.hashCode().toLong())
            val playoffWinners = if (remainingPromoSlots > 0 && playoffPool.isNotEmpty()) {
                playoffPool.shuffled(rng).take(remainingPromoSlots)
            } else {
                emptyList()
            }
            val promoted = (directPromoted + playoffWinners).take(swapCount)

            for (r in relegated) {
                overrides[r.clubId] = lower.id
                if (upper.id == userDivId) relegatedFromUserDiv.add(r.clubName)
                if (r.clubId == userClubId) {
                    userRelegated = true
                    userNewDivId = lower.id
                }
            }
            for (p in promoted) {
                overrides[p.clubId] = upper.id
                if (upper.id == userDivId || lower.id == userDivId) promotedToUserDiv.add(p.clubName)
                if (p.clubId == userClubId) {
                    userPromoted = true
                    userNewDivId = upper.id
                }
            }
            }
        }

        if (overrides.isNotEmpty()) {
            CareerWorldDb.saveClubDivisionOverrides(context, careerId, overrides)
            WorldCatalog.applyCareerOverlay(context, careerId)
        }
        LeagueEngine.invalidateStrengthCache()
        CupEngine.invalidateStrengthCache()

        val userTable = divStandings[userDivId].orEmpty()
        val userState = divStates[userDivId]
        val champion = userTable.firstOrNull()
        val userRow = userTable.firstOrNull { it.clubId == userClubId }
        val userRank = userRow?.position ?: 1
        val userPts = userRow?.pts ?: 0
        val totalTeams = userTable.size.coerceAtLeast(1)
        val completedTier = userDiv?.tier ?: 1

        val prizeGbp = computePrizeMoneyGbp(completedTier, userRank, totalTeams)
        val fin = financeEngine.loadState(userClubId)
        fin.balanceGbp += prizeGbp
        fin.currentMonthPrizeGbp += prizeGbp

        val newDivTier = WorldCatalog.divisionById(userNewDivId)?.tier ?: completedTier
        val wages = financeEngine.computeWageBreakdown(userClubId)
        val newTransferBudget = computeNextSeasonTransferBudget(newDivTier, fin.balanceGbp, userPromoted, userRelegated)
        val newWageWeekly = computeNextSeasonWageBudget(wages.totalClubWeeklyGbp, newDivTier, userPromoted, userRelegated)
        fin.wageBudgetWeeklyGbp = newWageWeekly
        financeEngine.saveState(fin, userClubId)

        val transferEngine = TransferAiEngine(context, careerId)
        val trState = transferEngine.loadState(userClubId)
        trState.userBudgetGbp = newTransferBudget
        transferEngine.saveState(trState)

        val divClubIds = userState?.clubIds?.toSet().orEmpty()
        val dbStats = CareerWorldDb.getSeasonStatsForClubs(completedSeasonYear, divClubIds)

        val topScorerPair = pickTopScorer(dbStats, userState)
        val potyName = pickPoty(dbStats, userState)
        val ypotyName = pickYpoty(dbStats, userState, currentYear)

        val confDelta = when {
            userRank == 1 -> 12 to 15
            userPromoted -> 10 to 12
            userRank <= 4 -> 6 to 8
            userRelegated -> -15 to -12
            userRank <= totalTeams / 2 -> 2 to 2
            else -> -3 to -2
        }
        inboxState.boardConfidence = (inboxState.boardConfidence + confDelta.first).coerceIn(10, 100)
        inboxState.fanConfidence = (inboxState.fanConfidence + confDelta.second).coerceIn(10, 100)

        val divName = userDiv?.nameVi ?: "Giải VĐQG"
        val rec = SeasonHistoryRecord(
            seasonYear = completedSeasonYear,
            divisionId = userDivId,
            divisionName = divName,
            championClubId = champion?.clubId ?: -1,
            championName = champion?.clubName ?: "Chưa xác định",
            userClubId = userClubId,
            userRank = userRank,
            userPts = userPts,
            topScorerName = topScorerPair.first,
            topScorerGoals = topScorerPair.second,
            potyName = potyName,
            ypotyName = ypotyName,
            promotedNames = promotedToUserDiv.distinct(),
            relegatedNames = relegatedFromUserDiv.distinct(),
            prizeMoneyGbp = prizeGbp
        )
        CareerWorldDb.saveSeasonHistory(context, careerId, rec)

        val cur = SettingsStore(context).loadGameplay().currency
        val seasonLabel = rec.seasonLabel()
        val moveNote = when {
            userPromoted -> "CHÚC MỪNG THĂNG HẠNG! Mùa tới CLB sẽ thi đấu tại ${WorldCatalog.divisionById(userNewDivId)?.nameVi ?: "hạng cao hơn"}."
            userRelegated -> "CLB ĐÃ XUỐNG HẠNG. Mùa tới CLB sẽ thi đấu tại ${WorldCatalog.divisionById(userNewDivId)?.nameVi ?: "hạng dưới"}."
            userRank == 1 -> "CHỨC VÔ ĐỊCH LỊCH SỬ! CLB đã đăng quang ngôi vô địch $divName."
            else -> "CLB trụ hạng thành công tại $divName."
        }
        val promLine = if (rec.promotedNames.isNotEmpty()) "\n• Các đội thăng hạng: ${rec.promotedNames.joinToString(", ")}" else ""
        val relLine = if (rec.relegatedNames.isNotEmpty()) "\n• Các đội xuống hạng: ${rec.relegatedNames.joinToString(", ")}" else ""

        val body = buildString {
            append("Tổng kết mùa giải $seasonLabel — $divName:\n\n")
            append("$moveNote\n\n")
            append("• Nhà vô địch: ${rec.championName}\n")
            append("• Thứ hạng của bạn: Hạng $userRank / $totalTeams ($userPts điểm)\n")
            append("• Vua phá lưới: ${rec.topScorerName} (${rec.topScorerGoals} bàn)\n")
            append("• Cầu thủ xuất sắc nhất mùa: ${rec.potyName}\n")
            append("• Cầu thủ trẻ xuất sắc nhất (≤21 tuổi): ${rec.ypotyName}")
            append(promLine)
            append(relLine)
            append("\n\nTài chính & Ngân sách mùa mới:\n")
            append("• Tiền thưởng thứ hạng đã cộng vào két: ${FinanceEngine.formatMoneyLong(prizeGbp, cur)}\n")
            append("• Ngân sách chuyển nhượng mùa mới: ${FinanceEngine.formatMoneyLong(newTransferBudget, cur)}\n")
            append("• Quỹ lương tuần mùa mới: ${FinanceEngine.formatMoneyLong(newWageWeekly, cur)}/tuần\n")
            append("• Niềm tin Ban lãnh đạo: ${inboxState.boardConfidence}% • Người hâm mộ: ${inboxState.fanConfidence}%\n")
            append("\nBạn có thể xem lại toàn bộ Sổ vàng lịch sử trong mục Thêm -> Lịch sử & Giải thưởng các mùa.")
        }

        val news = CareerNewsItem(
            id = inboxState.nextNewsId++,
            typeCode = "SEASON_ROLLOVER_SUMMARY",
            category = NewsCategory.COMPETITIONS,
            sender = "Ban Tổ Chức Giải Đấu & Ban Lãnh Đạo",
            title = "Tổng kết Mùa giải $seasonLabel: ${rec.championName} vô địch, CLB xếp hạng $userRank",
            body = body,
            dateEpochDay = currentEpochDay,
            dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
            slice = TimeSlice.MORNING,
            importance = 2,
            responseLevel = ResponseLevel.INFO,
            relatedClubId = userClubId
        )
        inboxState.items.add(0, news)
        AppLogger.event("ROLLOVER", "june15_complete", "season" to seasonLabel, "rank" to userRank, "prize" to prizeGbp, "swaps" to overrides.size)
        return "Đã tổng kết mùa giải $seasonLabel. CLB xếp hạng $userRank và nhận ${FinanceEngine.formatMoneyLong(prizeGbp, cur)} tiền thưởng."
    }

    private fun executeJune30ContractsAndRetirements(
        userClubId: Int,
        currentYear: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState,
        loadedDivisionIds: List<String> = emptyList()
    ) {
        val transferEngine = TransferAiEngine(context, careerId)
        val playerState = PlayerStateStore(context, careerId)
        val rng = Random(currentYear.toLong() * 31337L + userClubId.toLong())

        // Return all expired loans (AI & User) back to their parent clubs symmetrically
        val expiredLoans = CareerWorldDb.getExpiredLoans(context, careerId, currentYear, 6)
        var returnedLoansCount = 0
        for (loan in expiredLoans) {
            val p = PlayerDatabase.getPlayersByIds(context, listOf(loan.personId)).firstOrNull()
            if (p != null && p.clubId == loan.loanClubId) {
                val existingEnd = PlayerDatabase.getPlayerContractEnd(context, p.id).ifBlank { "${currentYear + 2}-06-30" }
                CareerWorldDb.applyPlayerTransfer(
                    context = context,
                    careerId = careerId,
                    personId = p.id,
                    newClubId = loan.parentClubId,
                    newCa = p.ca,
                    newPa = p.pa,
                    newWage = p.wage,
                    newValue = p.value,
                    newContractEnd = existingEnd,
                    squadTier = CareerWorldDb.TIER_FIRST
                )
                returnedLoansCount++
            }
            CareerWorldDb.removeActiveLoan(context, careerId, loan.personId)
        }

        val userClub = WorldCatalog.clubById("c_$userClubId")
        val userDiv = userClub?.let { WorldCatalog.divisionById(it.divisionId) }
        val targetClubIds = LinkedHashSet<Int>()
        if (userClubId > 0) targetClubIds.add(userClubId)
        val effectiveDivIds = if (loadedDivisionIds.isNotEmpty()) {
            loadedDivisionIds
        } else {
            val nationDivs = userDiv?.let { WorldCatalog.divisionsForNation(it.nationCode, includeExtra = false) }.orEmpty()
            (listOfNotNull(userDiv?.id) + nationDivs.map { it.id }).distinct()
        }
        for (divId in effectiveDivIds) {
            WorldCatalog.clubsForDivision(divId)
                .mapNotNull { it.id.removePrefix("c_").toIntOrNull() }
                .filter { it > 0 }
                .forEach { targetClubIds.add(it) }
        }

        var expiredCount = 0
        var retiredCount = 0
        var graduatedCount = 0
        val userRetiredNames = mutableListOf<String>()
        val userExpiredNames = mutableListOf<String>()
        val userGraduatedNames = mutableListOf<String>()

        for (cid in targetClubIds) {
            val isUser = cid == userClubId
            val first = PlayerDatabase.getSquadForClubByTier(context, cid, CareerWorldDb.TIER_FIRST)
            val u21 = PlayerDatabase.getSquadForClubByTier(context, cid, CareerWorldDb.TIER_U21)
            val u18 = PlayerDatabase.getSquadForClubByTier(context, cid, CareerWorldDb.TIER_U18)
            val all = (first + u21 + u18).distinctBy { it.id }.filterNot { playerState.isReleased(it.id) }
            var remainingSquadCount = all.size

            for (p in all) {
                val age = (currentYear - p.birthYear).coerceIn(15, 50)
                if (age >= 35) {
                    val detail = PlayerDatabase.getPlayerDetail(context, p.id)
                    val stamina = detail?.let { PlayerFormatters.attrValue(it.attributes, 33) } ?: 10
                    val baseChance = when {
                        age >= 39 -> 88
                        age == 38 -> 70
                        age == 37 -> 50
                        age == 36 -> 32
                        else -> 18
                    }
                    val fitnessPenalty = if (stamina < 10) 15 else if (stamina >= 15) -8 else 0
                    val retireChance = (baseChance + fitnessPenalty).coerceIn(5, 95)
                    if (rng.nextInt(100) < retireChance) {
                        CareerWorldDb.markPlayerRetiredOrFree(
                            context, careerId, p.id, p.ca, p.pa, p.wage, p.value, retired = true
                        )
                        retiredCount++
                        remainingSquadCount--
                        if (isUser) userRetiredNames.add("${p.displayName} ($age tuổi)")
                        continue
                    }
                }

                val valInfo = transferEngine.computeFairValuation(p, currentYear, 6)
                val isExpiring = valInfo.contractEnd.startsWith("$currentYear-") || valInfo.contractMonthsLeft <= 0
                if (isExpiring && remainingSquadCount > 16) {
                    CareerWorldDb.markPlayerRetiredOrFree(
                        context, careerId, p.id, p.ca, p.pa, p.wage, p.value, retired = false
                    )
                    expiredCount++
                    remainingSquadCount--
                    if (isUser) userExpiredNames.add(p.displayName)
                }
            }

            for (p in u18) {
                val age = (currentYear - p.birthYear).coerceIn(15, 50)
                if (age >= 19 && !playerState.isReleased(p.id)) {
                    CareerWorldDb.setPlayerSquadTier(context, careerId, p.id, CareerWorldDb.TIER_U21)
                    if (isUser) {
                        graduatedCount++
                        userGraduatedNames.add("${p.displayName} ($age tuổi)")
                    }
                }
            }
        }

        val history = CareerWorldDb.loadSeasonHistoryList()
        val latest = history.firstOrNull { it.seasonYear == currentYear - 1 }
        if (latest != null) {
            CareerWorldDb.saveSeasonHistory(
                context,
                careerId,
                latest.copy(retiredCount = retiredCount, expiredCount = expiredCount)
            )
        }

        if (userRetiredNames.isNotEmpty() || userExpiredNames.isNotEmpty() || userGraduatedNames.isNotEmpty()) {
            val body = buildString {
                append("Báo cáo chốt nhân sự ngày 30/06/$currentYear:\n\n")
                if (userRetiredNames.isNotEmpty()) {
                    append("• Tri ân cầu thủ giải nghệ (${userRetiredNames.size}): ${userRetiredNames.joinToString(", ")}. Cảm ơn những cống hiến cho câu lạc bộ!\n")
                }
                if (userExpiredNames.isNotEmpty()) {
                    append("• Hết hạn hợp đồng ra đi tự do (${userExpiredNames.size}): ${userExpiredNames.joinToString(", ")}.\n")
                }
                if (userGraduatedNames.isNotEmpty()) {
                    append("• Đôn cầu thủ trẻ U18 lên đội U21 (${userGraduatedNames.size}): ${userGraduatedNames.joinToString(", ")}.\n")
                }
                append("\nToàn thế giới ghi nhận $retiredCount cầu thủ giải nghệ, $expiredCount cầu thủ hết hợp đồng tự do và $returnedLoansCount cầu thủ cho mượn trở về CLB chủ quản.")
            }
            val item = CareerNewsItem(
                id = inboxState.nextNewsId++,
                typeCode = "JUNE30_SQUAD_TURNOVER",
                category = NewsCategory.STAFF_CLUB,
                sender = "Giám đốc Thể thao CLB",
                title = "Chốt nhân sự 30/06/$currentYear: ${userRetiredNames.size} giải nghệ, ${userExpiredNames.size} hết hợp đồng, $graduatedCount đôn lên U21",
                body = body,
                dateEpochDay = currentEpochDay,
                dateLabelVi = NewsStore.formatDateVi(currentYear, 6, 30, TimeSlice.MORNING),
                slice = TimeSlice.MORNING,
                importance = if (userRetiredNames.isNotEmpty() || userExpiredNames.isNotEmpty()) 2 else 1,
                responseLevel = ResponseLevel.INFO,
                relatedClubId = userClubId
            )
            inboxState.items.add(0, item)
        }
    }

    private fun computePrizeMoneyGbp(tier: Int, rank: Int, totalTeams: Int): Long {
        val ratio = (1.0 - ((rank - 1).toDouble() / totalTeams.coerceAtLeast(2).toDouble())).coerceIn(0.05, 1.0)
        val maxPrize = when (tier) {
            1 -> 35_000_000L
            2 -> 8_000_000L
            3 -> 2_500_000L
            else -> 1_200_000L
        }
        val minPrize = when (tier) {
            1 -> 5_000_000L
            2 -> 1_400_000L
            3 -> 350_000L
            else -> 180_000L
        }
        return (minPrize + (maxPrize - minPrize) * ratio).roundToLong()
    }

    private fun computeNextSeasonTransferBudget(
        newTier: Int,
        balanceGbp: Long,
        promoted: Boolean,
        relegated: Boolean
    ): Long {
        val baseFromBalance = (balanceGbp.coerceAtLeast(0L) * 0.32).roundToLong()
        val floor = when (newTier) {
            1 -> 8_000_000L
            2 -> 2_000_000L
            3 -> 600_000L
            else -> 250_000L
        }
        val mod = when {
            promoted -> 1.25
            relegated -> 0.70
            else -> 1.0
        }
        return (maxOf(baseFromBalance, floor) * mod).roundToLong().coerceAtLeast(150_000L)
    }

    private fun computeNextSeasonWageBudget(
        currentWeeklyWageGbp: Long,
        newTier: Int,
        promoted: Boolean,
        relegated: Boolean
    ): Long {
        val mod = when {
            promoted -> 1.22
            relegated -> 0.85
            else -> 1.08
        }
        val floor = when (newTier) {
            1 -> 120_000L
            2 -> 35_000L
            3 -> 15_000L
            else -> 8_000L
        }
        return maxOf((currentWeeklyWageGbp * mod).roundToLong(), floor)
    }

    private fun pickTopScorer(
        dbStats: List<com.fma11y.football.model.PlayerSeasonStatRow>,
        state: LeagueSeasonState?
    ): Pair<String, Int> {
        val bestDb = dbStats.maxByOrNull { it.goals }
        if (bestDb != null && bestDb.goals > 0) {
            val name = PlayerDatabase.getPlayerDetail(context, bestDb.personId)?.summary?.displayName ?: "Cầu thủ #${bestDb.personId}"
            return "$name (${bestDb.clubName})" to bestDb.goals
        }
        val bestSt = state?.playerStats?.values?.maxByOrNull { it.goals }
        if (bestSt != null && bestSt.goals > 0) {
            return "${bestSt.playerName} (${bestSt.clubName})" to bestSt.goals
        }
        return "Chưa có dữ liệu" to 0
    }

    private fun pickPoty(
        dbStats: List<com.fma11y.football.model.PlayerSeasonStatRow>,
        state: LeagueSeasonState?
    ): String {
        val qualified = dbStats.filter { it.apps >= 10 }.ifEmpty { dbStats.filter { it.apps >= 1 } }
        val bestDb = qualified.maxByOrNull { it.avgRating }
        if (bestDb != null) {
            val name = PlayerDatabase.getPlayerDetail(context, bestDb.personId)?.summary?.displayName ?: "Cầu thủ #${bestDb.personId}"
            return String.format(Locale.US, "%s (%s, %.2f điểm)", name, bestDb.clubName, bestDb.avgRating)
        }
        val stPool = state?.playerStats?.values?.filter { it.appearances >= 5 }.orEmpty()
        val bestSt = stPool.maxByOrNull { it.avgRating }
        if (bestSt != null) {
            return String.format(Locale.US, "%s (%s, %.2f điểm)", bestSt.playerName, bestSt.clubName, bestSt.avgRating)
        }
        return "Chưa có dữ liệu"
    }

    private fun pickYpoty(
        dbStats: List<com.fma11y.football.model.PlayerSeasonStatRow>,
        state: LeagueSeasonState?,
        currentYear: Int
    ): String {
        val dbCandidates = dbStats.filter { it.apps >= 3 }
        if (dbCandidates.isNotEmpty()) {
            val playersById = PlayerDatabase.getPlayersByIds(context, dbCandidates.map { it.personId })
                .associateBy { it.id }
            val bestDb = dbCandidates
                .filter { row ->
                    val p = playersById[row.personId] ?: return@filter false
                    (currentYear - p.birthYear) <= 21
                }
                .maxByOrNull { it.avgRating }
            if (bestDb != null) {
                val name = playersById[bestDb.personId]?.displayName ?: "Cầu thủ #${bestDb.personId}"
                return String.format(Locale.US, "%s (%s, %.2f điểm)", name, bestDb.clubName, bestDb.avgRating)
            }
        }
        val stPool = state?.playerStats?.values?.filter { it.appearances >= 3 }.orEmpty()
        if (stPool.isNotEmpty()) {
            val stPlayersById = PlayerDatabase.getPlayersByIds(context, stPool.map { it.playerId })
                .associateBy { it.id }
            val bestSt = stPool
                .filter { st ->
                    val p = stPlayersById[st.playerId] ?: return@filter false
                    (currentYear - p.birthYear) <= 21
                }
                .maxByOrNull { it.avgRating }
            if (bestSt != null) {
                return String.format(Locale.US, "%s (%s, %.2f điểm)", bestSt.playerName, bestSt.clubName, bestSt.avgRating)
            }
        }
        return "Chưa có dữ liệu"
    }
}
