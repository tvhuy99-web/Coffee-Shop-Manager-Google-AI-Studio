package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.ClubArchetype
import com.fma11y.football.model.CompletedTransferRecord
import com.fma11y.football.model.FairValuation
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.TimeSlice
import com.fma11y.football.model.PlayerDetail
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.PositionGap
import com.fma11y.football.model.SellOnClause
import com.fma11y.football.model.SquadGapReport
import com.fma11y.football.model.TransferInstallmentPlan
import com.fma11y.football.model.TransferMarketState
import com.fma11y.football.model.TransferOffer
import com.fma11y.football.model.TransferOfferStatus
import org.json.JSONObject
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

class TransferAiEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_transfer_$safeId", Context.MODE_PRIVATE)
    private val playerState = PlayerStateStore(context, careerId)

    fun loadState(userClubId: Int): TransferMarketState {
        val raw = prefs.getString("market_state", null)
        val st = if (!raw.isNullOrBlank()) {
            runCatching { TransferMarketState.fromJson(JSONObject(raw)) }.getOrNull() ?: TransferMarketState()
        } else {
            TransferMarketState()
        }
        if (st.userBudgetGbp < 0L && userClubId > 0) {
            WorldCatalog.ensureLoaded(context)
            val club = WorldCatalog.clubById("c_$userClubId")
            val mil = club?.transferBudgetGbpMillions ?: 2.0
            st.userBudgetGbp = (mil * 1_000_000.0).roundToInt().toLong().coerceAtLeast(250_000L)
            saveState(st)
        }
        return st
    }

    fun saveState(state: TransferMarketState) {
        prefs.edit().putString("market_state", state.toJson().toString()).apply()
    }

    fun resetForClubSwitch(newClubId: Int) {
        val st = loadState(0)
        st.offers.clear()
        st.userBudgetGbp = -1L
        saveState(st)
        if (newClubId > 0) loadState(newClubId)
    }

    fun getAiClubBudgetGbp(state: TransferMarketState, clubId: Int): Long {
        if (clubId <= 0) return 0L
        return state.aiClubBudgetsGbp.getOrPut(clubId) {
            WorldCatalog.ensureLoaded(context)
            val mil = WorldCatalog.clubById("c_$clubId")?.transferBudgetGbpMillions ?: 2.5
            (mil * 1_000_000.0).roundToInt().toLong().coerceAtLeast(250_000L)
        }
    }

    private fun adjustAiClubBudgetGbp(state: TransferMarketState, clubId: Int, deltaGbp: Long) {
        if (clubId <= 0 || deltaGbp == 0L) return
        val cur = getAiClubBudgetGbp(state, clubId)
        state.aiClubBudgetsGbp[clubId] = (cur + deltaGbp).coerceAtLeast(0L)
    }

    fun settleMonthlyInstallments(userClubId: Int): Pair<Long, Long> {
        val state = loadState(userClubId)
        if (state.installments.isEmpty()) return 0L to 0L
        var outgoingUser = 0L
        var incomingUser = 0L
        val it = state.installments.iterator()
        while (it.hasNext()) {
            val plan = it.next()
            if (plan.remainingAmountGbp <= 0L || plan.remainingMonths <= 0) {
                it.remove()
                continue
            }
            val due = if (plan.remainingMonths <= 1) {
                plan.remainingAmountGbp
            } else {
                plan.monthlyAmountGbp.coerceAtMost(plan.remainingAmountGbp)
            }
            plan.remainingAmountGbp = (plan.remainingAmountGbp - due).coerceAtLeast(0L)
            plan.remainingMonths = (plan.remainingMonths - 1).coerceAtLeast(0)

            if (plan.payerClubId == userClubId) {
                outgoingUser += due
            } else if (plan.payerClubId > 0) {
                adjustAiClubBudgetGbp(state, plan.payerClubId, -due)
            }
            if (plan.payeeClubId == userClubId) {
                incomingUser += due
            } else if (plan.payeeClubId > 0) {
                adjustAiClubBudgetGbp(state, plan.payeeClubId, due)
            }
            if (plan.remainingAmountGbp <= 0L || plan.remainingMonths <= 0) {
                it.remove()
            }
        }
        saveState(state)
        return outgoingUser to incomingUser
    }

    fun isTransferWindowOpen(month: Int, day: Int): Boolean {
        if (month == 1) return true
        if (month == 6 && day >= 14) return true
        if (month == 7 || month == 8) return true
        return false
    }

    fun isDeadlineDay(month: Int, day: Int): Boolean {
        return (month == 8 && day >= 29) || (month == 1 && day >= 29)
    }

    fun windowStatusLabelVi(month: Int, day: Int): String = when {
        isDeadlineDay(month, day) -> "NGÀY CUỐI CHUYỂN NHƯỢNG (Deadline Day)"
        month == 1 -> "Kỳ chuyển nhượng Mùa Đông (Đang mở)"
        (month == 6 && day >= 14) || month == 7 || month == 8 -> "Kỳ chuyển nhượng Mùa Hè (Đang mở)"
        else -> "Ngoài kỳ chuyển nhượng (Vẫn ký được Tự do & Luật Bosman)"
    }

    fun classifyClubArchetype(clubId: Int): ClubArchetype {
        WorldCatalog.ensureLoaded(context)
        val (rep, training) = PlayerDatabase.getClubMeta(context, clubId)
        val budgetM = WorldCatalog.clubById("c_$clubId")?.transferBudgetGbpMillions ?: 1.0
        return when {
            rep >= 6800 || budgetM >= 45.0 -> ClubArchetype.ELITE
            training >= 13 && rep in 3500..6799 -> ClubArchetype.DEVELOPER
            budgetM >= 15.0 && rep < 5500 -> ClubArchetype.PROMOTED_RICH
            else -> ClubArchetype.SURVIVAL
        }
    }

    private fun posBucket(posLabelVi: String): Int = when {
        posLabelVi.startsWith("TM") -> 0
        posLabelVi.startsWith("HV") || posLabelVi.startsWith("SW") -> 1
        posLabelVi.startsWith("TĐ") -> 3
        else -> 2
    }

    private fun bucketNameVi(bucket: Int): String = when (bucket) {
        0 -> "Thủ môn"
        1 -> "Hậu vệ"
        2 -> "Tiền vệ"
        else -> "Tiền đạo"
    }

    fun analyzeSquadGaps(clubId: Int, currentYear: Int): SquadGapReport {
        return analyzeSquadGapsForBlueprint(clubId, currentYear, 2, 6, 6, 4, 55)
    }

    fun analyzeSquadGapsForBlueprint(
        clubId: Int,
        currentYear: Int,
        gkTarget: Int,
        defTarget: Int,
        midTarget: Int,
        fwdTarget: Int,
        youthTrust: Int
    ): SquadGapReport {
        val archetype = classifyClubArchetype(clubId)
        val firstTeam = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
            .filterNot { playerState.isReleased(it.id) }
        val youthPool = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_U21) +
            PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_U18)

        val avgFirstCa = if (firstTeam.isNotEmpty()) firstTeam.take(16).map { it.ca }.average() else 95.0
        val targets = intArrayOf(gkTarget, defTarget, midTarget, fwdTarget)
        val gaps = mutableListOf<PositionGap>()

        for (b in 0..3) {
            val inBucket = firstTeam.filter { posBucket(it.positionLabelVi) == b }
            val avgBucketCa = if (inBucket.isNotEmpty()) inBucket.take(3).map { it.ca }.average() else avgFirstCa - 25.0
            val agingCount = inBucket.take(3).count { (currentYear - it.birthYear) >= 30 }
            val youthBestPa = youthPool
                .filter { posBucket(it.positionLabelVi) == b }
                .maxOfOrNull { it.pa } ?: 0
            val youthReady = youthBestPa >= (avgFirstCa + 5.0).roundToInt()

            var urgency = 0
            if (inBucket.size < targets[b]) urgency += (targets[b] - inBucket.size) * 24
            if (avgBucketCa < avgFirstCa - 6.0) urgency += ((avgFirstCa - avgBucketCa) * 2.2).roundToInt()
            if (agingCount >= 2) urgency += 18
            if (youthReady) urgency = (urgency - (12 + youthTrust / 6)).coerceAtLeast(0)

            gaps.add(
                PositionGap(
                    bucket = b,
                    labelVi = bucketNameVi(b),
                    currentCount = inBucket.size,
                    targetCount = targets[b],
                    avgCa = avgBucketCa,
                    agingStarterCount = agingCount,
                    youthSuccessorReady = youthReady,
                    urgencyScore = urgency
                )
            )
        }

        val sorted = gaps.sortedByDescending { it.urgencyScore }
        val top = sorted.first()
        val summary = if (top.urgencyScore >= 25) {
            val youthNote = if (top.youthSuccessorReady) " (có tài năng trẻ U21/U18 kế cận)" else ""
            "Ưu tiên bổ sung: ${top.labelVi} (hiện có ${top.currentCount}/${top.targetCount} cầu thủ, CA TB ${top.avgCa.roundToInt()})$youthNote."
        } else {
            "Đội hình tương đối cân bằng ở cả 4 tuyến; ưu tiên săn tài năng trẻ tiềm năng cao hoặc hàng miễn phí Bosman."
        }
        return SquadGapReport(clubId, archetype, avgFirstCa, sorted, summary)
    }

    fun computeContractMonthsLeft(playerId: Int, currentYear: Int, currentMonth: Int): Pair<String, Int> {
        val rawEnd = PlayerDatabase.getPlayerContractEnd(context, playerId)
        val endYear = rawEnd.substringBefore("-").toIntOrNull() ?: (currentYear + 2)
        val endMonth = rawEnd.substringAfter("-", "06").substringBefore("-").toIntOrNull() ?: 6
        val months = ((endYear - currentYear) * 12 + (endMonth - currentMonth)).coerceIn(0, 72)
        val label = if (rawEnd.isNotBlank()) rawEnd else "$endYear-06-30"
        return label to months
    }

    fun computeOfferNpv(upfront: Int, installment: Int, sellOnPct: Int, playerAge: Int, baseValue: Int): Int {
        val instVal = (installment * 0.85).roundToInt()
        val futureResaleFactor = when {
            playerAge <= 20 -> 1.55
            playerAge <= 23 -> 1.25
            playerAge <= 26 -> 0.70
            playerAge <= 29 -> 0.25
            else -> 0.0
        }
        val sellOnVal = ((sellOnPct.coerceIn(0, 50) / 100.0) * baseValue * futureResaleFactor * 0.45).roundToInt()
        return (upfront + instVal + sellOnVal).coerceAtLeast(0)
    }

    fun computeFairValuation(
        player: PlayerSummary,
        currentYear: Int,
        currentMonth: Int,
        rivalBidderCount: Int = 0
    ): FairValuation {
        val age = (currentYear - player.birthYear).coerceIn(15, 45)
        val isFree = player.clubId <= 0 || playerState.isReleased(player.id)
        val (contractEnd, monthsLeft) = if (isFree) ("Tự do" to 0) else computeContractMonthsLeft(player.id, currentYear, currentMonth)
        val isBosman = isFree || monthsLeft <= 6

        val baseFromDb = player.value.coerceAtLeast(25_000)
        val potentialBonus = if (age <= 23 && player.pa > player.ca + 15) {
            1.0 + ((player.pa - player.ca).coerceAtMost(50) / 100.0) * 0.85
        } else {
            1.0
        }
        val ageCurve = when {
            age <= 21 -> 1.22
            age <= 26 -> 1.10
            age <= 29 -> 0.95
            age <= 32 -> 0.62
            else -> 0.30
        }
        val baseValue = (baseFromDb * potentialBonus * ageCurve).roundToInt().coerceAtLeast(30_000)

        if (isFree) {
            return FairValuation(
                playerId = player.id,
                baseValueGbp = baseValue,
                fairFeeGbp = 0,
                askingPriceGbp = 0,
                minAcceptableGbp = 0,
                contractEnd = "Cầu thủ tự do",
                contractMonthsLeft = 0,
                isBosmanEligible = true,
                sellerReluctanceVi = "Cầu thủ tự do — Không mất phí chuyển nhượng",
                explanationVi = "Có thể đàm phán trực tiếp mức lương và ký miễn phí ngay lập tức."
            )
        }

        val contractMult = when {
            monthsLeft <= 6 -> 0.38
            monthsLeft <= 12 -> 0.65
            monthsLeft <= 24 -> 0.92
            monthsLeft <= 36 -> 1.10
            else -> 1.25
        }

        val sellerSquad = PlayerDatabase.getSquadForClubByTier(context, player.clubId, CareerWorldDb.TIER_FIRST)
        val rankInSquad = sellerSquad.indexOfFirst { it.id == player.id }
        val isKeyStarter = rankInSquad in 0..4
        val sellerArchetype = classifyClubArchetype(player.clubId)
        val trfStatus = playerState.getTransferStatus(player.id)

        val statusMult = when {
            trfStatus.contains("rao bán", ignoreCase = true) && !trfStatus.contains("Không", ignoreCase = true) -> 0.76
            isKeyStarter && sellerArchetype == ClubArchetype.ELITE -> 1.50
            isKeyStarter -> 1.32
            sellerArchetype == ClubArchetype.DEVELOPER -> 1.05
            else -> 1.0
        }
        val rivalMult = 1.0 + rivalBidderCount.coerceIn(0, 5) * 0.10

        val fairFee = (baseValue * contractMult * statusMult * rivalMult).roundToInt().coerceAtLeast(20_000)
        val asking = (fairFee * 1.18).roundToInt()
        val minAccept = (fairFee * 0.88).roundToInt()

        val reluctance = when {
            monthsLeft <= 6 -> "Hợp đồng còn $monthsLeft tháng — Đủ điều kiện ký miễn phí theo Luật Bosman!"
            statusMult <= 0.8 -> "CLB đang muốn bán, sẵn sàng giảm giá"
            isKeyStarter -> "Trụ cột quan trọng — CLB chủ quản giữ giá khá cứng"
            else -> "CLB sẵn sàng lắng nghe đề nghị hợp lý"
        }
        val explain = "Hợp đồng đến $contractEnd ($monthsLeft tháng). Giá thị trường công bằng phản ánh CA ${player.ca}, tuổi $age và vị thế trong đội."

        return FairValuation(
            playerId = player.id,
            baseValueGbp = baseValue,
            fairFeeGbp = fairFee,
            askingPriceGbp = asking,
            minAcceptableGbp = minAccept,
            contractEnd = contractEnd,
            contractMonthsLeft = monthsLeft,
            isBosmanEligible = isBosman,
            sellerReluctanceVi = reluctance,
            explanationVi = explain
        )
    }

    fun evaluateClubBid(
        offer: TransferOffer,
        player: PlayerSummary,
        currentYear: Int,
        currentMonth: Int
    ): Pair<TransferOfferStatus, String> {
        val valInfo = computeFairValuation(player, currentYear, currentMonth)
        if (offer.isBosman || offer.fromClubId <= 0) {
            offer.status = TransferOfferStatus.ACCEPTED_BY_CLUB
            val msg = "Không cần phí chuyển nhượng (${if (offer.fromClubId <= 0) "Cầu thủ tự do" else "Luật Bosman ≤ 6 tháng"}). Bạn có thể đàm phán thẳng hợp đồng với cầu thủ."
            offer.lastResponseVi = msg
            return TransferOfferStatus.ACCEPTED_BY_CLUB to msg
        }

        if (offer.isLoan) {
            val sellerSquad = PlayerDatabase.getSquadForClubByTier(context, offer.fromClubId, CareerWorldDb.TIER_FIRST)
            val rank = sellerSquad.indexOfFirst { it.id == player.id }
            if (rank in 0..8 && offer.age >= 22) {
                offer.status = TransferOfferStatus.REJECTED_BY_CLUB
                val msg = "${offer.fromClubName} từ chối cho mượn vì ${player.displayName} đang nằm trong kế hoạch đội hình chính."
                offer.lastResponseVi = msg
                return TransferOfferStatus.REJECTED_BY_CLUB to msg
            }
            if (offer.loanWagePct >= 50) {
                offer.status = TransferOfferStatus.ACCEPTED_BY_CLUB
                val msg = "${offer.fromClubName} đồng ý cho mượn ${player.displayName} (bạn trả ${offer.loanWagePct}% lương)."
                offer.lastResponseVi = msg
                return TransferOfferStatus.ACCEPTED_BY_CLUB to msg
            }
            offer.loanWagePct = 60
            offer.patienceLeft = (offer.patienceLeft - 1).coerceAtLeast(0)
            offer.status = TransferOfferStatus.COUNTERED
            val msg = "${offer.fromClubName} phản đề nghị: yêu cầu bạn trả ít nhất 60% tiền lương khi mượn."
            offer.lastResponseVi = msg
            return TransferOfferStatus.COUNTERED to msg
        }

        val npv = computeOfferNpv(offer.upfrontFeeGbp, offer.installmentFeeGbp, offer.sellOnPct, offer.age, valInfo.baseValueGbp)
        offer.npvFeeGbp = npv

        return when {
            npv >= valInfo.minAcceptableGbp -> {
                offer.status = TransferOfferStatus.ACCEPTED_BY_CLUB
                val msg = "${offer.fromClubName} đã chấp nhận gói đề nghị quy đổi ${formatGbp(npv)} cho ${player.displayName}. Mời bước sang đàm phán lương với cầu thủ."
                offer.lastResponseVi = msg
                TransferOfferStatus.ACCEPTED_BY_CLUB to msg
            }
            npv >= (valInfo.minAcceptableGbp * 0.68).roundToInt() && offer.patienceLeft > 1 -> {
                offer.patienceLeft--
                val counterFee = ((valInfo.askingPriceGbp + npv) / 2).coerceAtLeast(valInfo.minAcceptableGbp)
                offer.upfrontFeeGbp = counterFee
                offer.installmentFeeGbp = 0
                offer.status = TransferOfferStatus.COUNTERED
                val msg = "${offer.fromClubName} thấy đề nghị hơi thấp và phản đề nghị mức ${formatGbp(counterFee)} trả ngay (còn ${offer.patienceLeft} lượt đàm phán)."
                offer.lastResponseVi = msg
                TransferOfferStatus.COUNTERED to msg
            }
            else -> {
                offer.patienceLeft = 0
                offer.status = TransferOfferStatus.REJECTED_BY_CLUB
                val msg = "${offer.fromClubName} đã chấm dứt đàm phán vì mức giá ${formatGbp(npv)} thấp hơn nhiều so với định giá tối thiểu ${formatGbp(valInfo.minAcceptableGbp)}."
                offer.lastResponseVi = msg
                TransferOfferStatus.REJECTED_BY_CLUB to msg
            }
        }
    }

    fun expectedWeeklyWage(player: PlayerSummary, targetClubId: Int): Int {
        val (rep, _) = PlayerDatabase.getClubMeta(context, targetClubId)
        val repMult = (0.75 + rep / 9000.0).coerceIn(0.65, 1.65)
        val base = max(player.wage, (player.ca * player.ca * 0.55).roundToInt())
        return (base * repMult).roundToInt().coerceAtLeast(350)
    }

    fun evaluatePlayerContract(
        detail: PlayerDetail,
        targetClubId: Int,
        offeredWage: Int,
        contractYears: Int,
        promisedRoleVi: String
    ): Pair<Boolean, String> {
        val s = detail.summary
        val (toRep, _) = PlayerDatabase.getClubMeta(context, targetClubId)
        val (fromRep, _) = if (s.clubId > 0) PlayerDatabase.getClubMeta(context, s.clubId) else (1500 to 10)
        val ambition = if (detail.personality.size > 1) (detail.personality[1].toInt() and 0xFF) else 12
        val loyalty = if (detail.personality.size > 3) (detail.personality[3].toInt() and 0xFF) else 10

        val expWage = expectedWeeklyWage(s, targetClubId)
        val wageRatio = offeredWage.toDouble() / max(1, expWage).toDouble()

        val repDeltaScore = ((toRep - fromRep) / 140.0).coerceIn(-28.0, 26.0)
        val roleScore = when (promisedRoleVi) {
            "Ngôi sao chủ lực" -> 16.0
            "Đá chính" -> 10.0
            "Xoay tua" -> 2.0
            else -> -8.0
        }
        val wageScore = ((wageRatio - 1.0) * 65.0).coerceIn(-40.0, 35.0)
        val persPenalty = if (s.clubId > 0 && toRep < fromRep - 1200) (ambition * 1.1 + loyalty * 0.6) else (loyalty * 0.3)
        val totalScore = 52.0 + repDeltaScore + roleScore + wageScore - persPenalty

        if (totalScore >= 48.0 && wageRatio >= 0.85) {
            return true to "${s.displayName} hài lòng với dự án, vai trò $promisedRoleVi và mức lương ${formatGbp(offeredWage)}/tuần ($contractYears năm)."
        }
        val reason = when {
            toRep < fromRep - 1800 -> "${s.displayName} cho rằng danh tiếng CLB chưa đủ sức hút so với đội bóng hiện tại."
            wageRatio < 0.85 -> "${s.displayName} yêu cầu mức lương tối thiểu khoảng ${formatGbp(expWage)}/tuần (bạn đang đề nghị ${formatGbp(offeredWage)}/tuần)."
            else -> "${s.displayName} muốn được đảm bảo vai trò cao hơn hoặc mức lương khoảng ${formatGbp((expWage * 1.12).roundToInt())}/tuần."
        }
        return false to reason
    }

    fun completeTransfer(
        state: TransferMarketState,
        offer: TransferOffer,
        userClubId: Int,
        currentYear: Int,
        currentEpochDay: Int,
        dateLabelVi: String
    ) {
        val targetTier = when {
            offer.promisedRoleVi.contains("U18", ignoreCase = true) -> CareerWorldDb.TIER_U18
            offer.promisedRoleVi.contains("U21", ignoreCase = true) -> CareerWorldDb.TIER_U21
            else -> CareerWorldDb.TIER_FIRST
        }
        val newContractEnd = "${currentYear + offer.proposedContractYears.coerceIn(1, 5)}-06-30"
        val effectiveFee = if (offer.isBosman || offer.isLoan) 0 else (offer.upfrontFeeGbp + offer.installmentFeeGbp)
        val newValue = if (effectiveFee > 0) effectiveFee else max(50_000, offer.ca * 4000)

        CareerWorldDb.applyPlayerTransfer(
            context = context,
            careerId = careerId,
            personId = offer.playerId,
            newClubId = offer.toClubId,
            newCa = offer.ca,
            newPa = offer.pa,
            newWage = offer.proposedWageWeekly.coerceAtLeast(300),
            newValue = newValue,
            newContractEnd = newContractEnd,
            newTier = targetTier
        )
        playerState.setActiveOfferLabel(offer.playerId, "")
        playerState.setTransferStatus(offer.playerId, "Không rao bán")

        if (!offer.isBosman && !offer.isLoan) {
            val upfront = offer.upfrontFeeGbp.toLong().coerceAtLeast(0L)
            val installmentTotal = offer.installmentFeeGbp.toLong().coerceAtLeast(0L)
            val totalCommitment = upfront + installmentTotal
            val finEngine = FinanceEngine(context, careerId)

            // Trigger any existing sell-on clause owned by a previous club
            var sellOnDeduction = 0L
            if (effectiveFee > 0 && offer.fromClubId > 0) {
                val matchedClause = state.sellOnClauses.firstOrNull {
                    it.playerId == offer.playerId && it.currentOwnerClubId == offer.fromClubId && it.sellOnPct > 0
                }
                if (matchedClause != null) {
                    sellOnDeduction = ((effectiveFee.toLong() * matchedClause.sellOnPct.coerceIn(1, 50)) / 100L)
                        .coerceAtMost(upfront)
                    if (sellOnDeduction > 0L) {
                        if (matchedClause.beneficiaryClubId == userClubId) {
                            val retPct = finEngine.loadState(userClubId).transferRevenueRetainedPct.coerceIn(10, 100)
                            finEngine.recordTransferSale(userClubId, sellOnDeduction)
                            state.userBudgetGbp += (sellOnDeduction * retPct) / 100L
                        } else if (matchedClause.beneficiaryClubId > 0) {
                            adjustAiClubBudgetGbp(state, matchedClause.beneficiaryClubId, sellOnDeduction)
                        }
                    }
                    state.sellOnClauses.remove(matchedClause)
                }
            }

            // Buyer accounting
            if (offer.toClubId == userClubId) {
                state.userBudgetGbp = (state.userBudgetGbp - totalCommitment).coerceAtLeast(0L)
                if (upfront > 0L) finEngine.recordTransferSpend(userClubId, upfront)
            } else if (offer.toClubId > 0 && totalCommitment > 0L) {
                adjustAiClubBudgetGbp(state, offer.toClubId, -totalCommitment)
            }

            // Seller accounting
            val netUpfrontSeller = (upfront - sellOnDeduction).coerceAtLeast(0L)
            if (offer.fromClubId == userClubId) {
                val retainedPct = finEngine.loadState(userClubId).transferRevenueRetainedPct.coerceIn(10, 100)
                if (netUpfrontSeller > 0L) {
                    finEngine.recordTransferSale(userClubId, netUpfrontSeller)
                    state.userBudgetGbp += (netUpfrontSeller * retainedPct) / 100L
                }
            } else if (offer.fromClubId > 0 && netUpfrontSeller > 0L) {
                adjustAiClubBudgetGbp(state, offer.fromClubId, (netUpfrontSeller * 70L) / 100L)
            }

            // Persist installment schedule (12 monthly installments)
            if (installmentTotal > 0L && offer.toClubId > 0) {
                val months = 12
                val monthly = (installmentTotal / months.toLong()).coerceAtLeast(1L)
                state.installments.add(
                    TransferInstallmentPlan(
                        id = UUID.randomUUID().toString(),
                        playerId = offer.playerId,
                        playerName = offer.playerName,
                        payerClubId = offer.toClubId,
                        payeeClubId = offer.fromClubId,
                        remainingAmountGbp = installmentTotal,
                        remainingMonths = months,
                        monthlyAmountGbp = monthly
                    )
                )
            }

            // Persist new sell-on clause
            if (offer.sellOnPct > 0 && offer.fromClubId > 0 && offer.toClubId > 0) {
                state.sellOnClauses.removeAll { it.playerId == offer.playerId }
                state.sellOnClauses.add(
                    SellOnClause(
                        playerId = offer.playerId,
                        beneficiaryClubId = offer.fromClubId,
                        currentOwnerClubId = offer.toClubId,
                        sellOnPct = offer.sellOnPct.coerceIn(1, 50)
                    )
                )
            }
        }
        LeagueEngine.invalidateStrengthCache()
        CupEngine.invalidateStrengthCache()

        offer.status = TransferOfferStatus.COMPLETED
        state.history.add(
            0,
            CompletedTransferRecord(
                id = UUID.randomUUID().toString(),
                playerId = offer.playerId,
                playerName = offer.playerName,
                positionVi = offer.positionVi,
                age = offer.age,
                fromClubId = offer.fromClubId,
                fromClubName = offer.fromClubName,
                toClubId = offer.toClubId,
                toClubName = offer.toClubName,
                feeGbp = effectiveFee,
                isLoan = offer.isLoan,
                isBosman = offer.isBosman,
                dateLabelVi = dateLabelVi,
                epochDay = currentEpochDay
            )
        )
        if (state.history.size > 120) {
            state.history.subList(120, state.history.size).clear()
        }
        saveState(state)
    }

    fun offerPlayerToAiClubs(
        player: PlayerSummary,
        userClubId: Int,
        askingFeeGbp: Int,
        isLoan: Boolean,
        currentYear: Int,
        currentMonth: Int,
        currentEpochDay: Int
    ): List<TransferOffer> {
        val state = loadState(userClubId)
        val valInfo = computeFairValuation(player, currentYear, currentMonth)
        val bucket = posBucket(player.positionLabelVi)
        val userClub = WorldCatalog.clubById("c_$userClubId")
        val sameDivClubs = if (userClub != null) WorldCatalog.clubsForDivision(userClub.divisionId) else emptyList()
        val otherTopClubs = WorldCatalog.divisions.filter { it.tier == 1 }.take(8).flatMap { WorldCatalog.clubsForDivision(it.id) }
        val pool = (sameDivClubs + otherTopClubs)
            .mapNotNull { c -> c.id.removePrefix("c_").toIntOrNull()?.let { it to c.name } }
            .filter { it.first != userClubId && it.first > 0 }
            .distinctBy { it.first }
            .shuffled(Random(player.id.toLong() * 31L + currentEpochDay.toLong()))

        val created = mutableListOf<TransferOffer>()
        val targetPrice = if (askingFeeGbp > 0) askingFeeGbp else valInfo.fairFeeGbp
        for ((cid, cname) in pool) {
            if (created.size >= 3) break
            val gap = analyzeSquadGaps(cid, currentYear)
            val needsPos = gap.gaps.firstOrNull { it.bucket == bucket }?.urgencyScore ?: 0
            if (needsPos < 10 && targetPrice > valInfo.fairFeeGbp * 1.1) continue
            val clubBudget = ((WorldCatalog.clubById("c_$cid")?.transferBudgetGbpMillions ?: 2.0) * 1_000_000.0).roundToInt()
            if (!isLoan && clubBudget < targetPrice * 0.75) continue

            val offeredFee = if (isLoan) 0 else ((targetPrice * (0.88 + Random(cid + currentEpochDay).nextDouble() * 0.16)).roundToInt()).coerceAtMost(clubBudget)
            val offer = TransferOffer(
                id = UUID.randomUUID().toString(),
                playerId = player.id,
                playerName = player.displayName,
                positionVi = player.positionLabelVi,
                age = currentYear - player.birthYear,
                ca = player.ca,
                pa = player.pa,
                fromClubId = userClubId,
                fromClubName = WorldCatalog.clubNameByIntId(userClubId),
                toClubId = cid,
                toClubName = cname,
                isLoan = isLoan,
                isBosman = false,
                upfrontFeeGbp = offeredFee,
                installmentFeeGbp = 0,
                sellOnPct = 0,
                npvFeeGbp = offeredFee,
                loanWagePct = if (isLoan) 70 else 0,
                proposedWageWeekly = expectedWeeklyWage(player, cid),
                proposedContractYears = 3,
                promisedRoleVi = "Đá chính",
                status = TransferOfferStatus.PENDING_CLUB,
                patienceLeft = 3,
                lastResponseVi = "$cname gửi lời đề nghị ${if (isLoan) "mượn (trả 70% lương)" else "mua với giá ${formatGbp(offeredFee)}"} cho ${player.displayName}.",
                createdEpochDay = currentEpochDay,
                isIncomingToUser = true
            )
            state.offers.add(0, offer)
            created.add(offer)
        }
        if (created.isNotEmpty()) saveState(state)
        return created
    }

    fun recommendTargetsForClub(
        clubId: Int,
        currentYear: Int,
        currentMonth: Int,
        limit: Int = 20
    ): List<Pair<PlayerSummary, FairValuation>> {
        val state = loadState(clubId)
        val budget = state.userBudgetGbp.coerceAtLeast(500_000L)
        val gapReport = analyzeSquadGaps(clubId, currentYear)
        val topBuckets = gapReport.gaps.take(2).map { it.bucket }.toSet()

        val candidates = mutableListOf<PlayerSummary>()
        candidates.addAll(PlayerDatabase.getFreeAndExpiringPlayers(context, currentYear + 1, 25))
        candidates.addAll(PlayerDatabase.getWorldWonderkids(context, clubId, currentYear - 21, 20))
        candidates.addAll(PlayerDatabase.getTopWorldStars(context, clubId, 20))

        return candidates
            .distinctBy { it.id }
            .filter { it.clubId != clubId && !playerState.isReleased(it.id) }
            .map { p -> p to computeFairValuation(p, currentYear, currentMonth) }
            .filter { (_, v) -> v.isBosmanEligible || v.fairFeeGbp <= budget * 1.15 }
            .sortedByDescending { (p, v) ->
                var score = p.ca + (p.pa - p.ca).coerceAtLeast(0) / 2
                if (posBucket(p.positionLabelVi) in topBuckets) score += 35
                if (v.isBosmanEligible) score += 20
                score
            }
            .take(limit)
    }

    fun runDailyAiMarketTick(
        userClubId: Int,
        userDivisionId: String,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): Int {
        if (!isTransferWindowOpen(currentMonth, currentDay)) return 0
        WorldCatalog.ensureLoaded(context)
        val state = loadState(userClubId)
        val divClubs = WorldCatalog.clubsForDivision(userDivisionId)
            .mapNotNull { c -> c.id.removePrefix("c_").toIntOrNull()?.let { it to c.name } }
            .filter { it.first > 0 && it.first != userClubId }
        if (divClubs.isEmpty()) return 0

        val rng = Random(careerId.hashCode().toLong() * 131L + currentEpochDay.toLong())
        val activeToday = if (isDeadlineDay(currentMonth, currentDay)) {
            divClubs.shuffled(rng).take(6)
        } else {
            divClubs.filter { (it.first + currentEpochDay) % 7 == 0 }.take(2)
        }

        val dateLabel = CalendarDataRepository.epochDayToDateLabelVi(currentEpochDay)
        val userShortlist = playerState.getShortlistIds()
        val sellerSquadSizeCache = mutableMapOf<Int, Int>()
        var completedCount = 0

        for ((buyerId, buyerName) in activeToday) {
            val gap = analyzeSquadGaps(buyerId, currentYear)
            val topGap = gap.gaps.firstOrNull() ?: continue
            if (topGap.urgencyScore < 18 && !isDeadlineDay(currentMonth, currentDay)) continue

            val buyerBudget = getAiClubBudgetGbp(state, buyerId).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val candidatePool = (
                PlayerDatabase.getFreeAndExpiringPlayers(context, currentYear + 1, 18) +
                    PlayerDatabase.getWorldWonderkids(context, buyerId, currentYear - 22, 14) +
                    PlayerDatabase.getTopWorldStars(context, buyerId, 14)
                ).distinctBy { it.id }
                .filter { p ->
                    if (p.clubId == buyerId || playerState.isReleased(p.id)) return@filter false
                    if (posBucket(p.positionLabelVi) != topGap.bucket) return@filter false
                    if (p.ca < (gap.avgFirstTeamCa - 14).roundToInt()) return@filter false
                    if (p.clubId > 0 && p.clubId != userClubId) {
                        val squadSize = sellerSquadSizeCache.getOrPut(p.clubId) {
                            PlayerDatabase.getSquadForClubByTier(context, p.clubId, CareerWorldDb.TIER_FIRST)
                                .count { !playerState.isReleased(it.id) }
                        }
                        if (squadSize <= 18) return@filter false
                    }
                    true
                }
            if (candidatePool.isEmpty()) continue
            val target = candidatePool[rng.nextInt(candidatePool.size)]
            val valInfo = computeFairValuation(target, currentYear, currentMonth)

            if (!valInfo.isBosmanEligible && valInfo.fairFeeGbp > buyerBudget) continue

            if (target.clubId == userClubId) {
                val alreadyPending = state.offers.any { it.playerId == target.id && it.toClubId == buyerId && it.status == TransferOfferStatus.PENDING_CLUB }
                if (!alreadyPending) {
                    val offerFee = if (valInfo.isBosmanEligible) 0 else (valInfo.fairFeeGbp * (0.92 + rng.nextDouble() * 0.18)).roundToInt().coerceAtMost(buyerBudget)
                    val incoming = TransferOffer(
                        id = UUID.randomUUID().toString(),
                        playerId = target.id,
                        playerName = target.displayName,
                        positionVi = target.positionLabelVi,
                        age = currentYear - target.birthYear,
                        ca = target.ca,
                        pa = target.pa,
                        fromClubId = userClubId,
                        fromClubName = WorldCatalog.clubNameByIntId(userClubId),
                        toClubId = buyerId,
                        toClubName = buyerName,
                        isLoan = false,
                        isBosman = valInfo.isBosmanEligible,
                        upfrontFeeGbp = offerFee,
                        installmentFeeGbp = 0,
                        sellOnPct = 0,
                        npvFeeGbp = offerFee,
                        proposedWageWeekly = expectedWeeklyWage(target, buyerId),
                        proposedContractYears = 3,
                        promisedRoleVi = "Đá chính",
                        status = TransferOfferStatus.PENDING_CLUB,
                        patienceLeft = 3,
                        lastResponseVi = "$buyerName đề nghị ${if (valInfo.isBosmanEligible) "ký tự do Bosman" else formatGbp(offerFee)} cho ${target.displayName}.",
                        createdEpochDay = currentEpochDay,
                        isIncomingToUser = true
                    )
                    state.offers.add(0, incoming)
                    inboxState.items.add(
                        0,
                        CareerNewsItem(
                            id = inboxState.nextNewsId++,
                            typeCode = "transfer_incoming_bid",
                            category = NewsCategory.TRANSFERS,
                            sender = "Giám đốc Thể thao",
                            title = "$buyerName hỏi mua ${target.displayName} (${formatGbp(offerFee)})",
                            body = "$buyerName đang cần bổ sung vị trí ${topGap.labelVi} và vừa gửi lời đề nghị chính thức trị giá ${formatGbp(offerFee)} cho ${target.displayName}. Hãy mở Trung tâm chuyển nhượng để Chấp nhận, Đòi tăng giá hoặc Từ chối.",
                            dateEpochDay = currentEpochDay,
                            dateLabelVi = dateLabel,
                            slice = TimeSlice.AFTERNOON,
                            importance = 2,
                            responseLevel = ResponseLevel.INFO,
                            relatedPlayerId = target.id,
                            relatedPlayerName = target.displayName,
                            relatedClubId = buyerId,
                            isRead = false
                        )
                    )
                }
                continue
            }

            if (target.id in userShortlist) {
                inboxState.items.add(
                    0,
                    CareerNewsItem(
                        id = inboxState.nextNewsId++,
                        typeCode = "transfer_shortlist_rival",
                        category = NewsCategory.TRANSFERS,
                        sender = "Trưởng bộ phận Tuyển trạch",
                        title = "Cảnh báo tranh mua: $buyerName nhắm tới ${target.displayName}",
                        body = "Cầu thủ trong danh sách Theo dõi của bạn là ${target.displayName} (${WorldCatalog.clubNameByIntId(target.clubId)}) vừa nhận được lời đề nghị từ $buyerName với giá khoảng ${formatGbp(valInfo.fairFeeGbp)}. Bạn nên mở hồ sơ cầu thủ ngay nếu muốn tranh mua!",
                        dateEpochDay = currentEpochDay,
                        dateLabelVi = dateLabel,
                        slice = TimeSlice.MORNING,
                        importance = 2,
                        responseLevel = ResponseLevel.INFO,
                        relatedPlayerId = target.id,
                        relatedPlayerName = target.displayName,
                        relatedClubId = buyerId,
                        isRead = false
                    )
                )
            }

            val fee = if (valInfo.isBosmanEligible) 0 else valInfo.fairFeeGbp
            val aiOffer = TransferOffer(
                id = UUID.randomUUID().toString(),
                playerId = target.id,
                playerName = target.displayName,
                positionVi = target.positionLabelVi,
                age = currentYear - target.birthYear,
                ca = target.ca,
                pa = target.pa,
                fromClubId = target.clubId,
                fromClubName = if (target.clubId > 0) WorldCatalog.clubNameByIntId(target.clubId) else "Cầu thủ tự do",
                toClubId = buyerId,
                toClubName = buyerName,
                isLoan = false,
                isBosman = valInfo.isBosmanEligible,
                upfrontFeeGbp = fee,
                installmentFeeGbp = 0,
                sellOnPct = 0,
                npvFeeGbp = fee,
                proposedWageWeekly = expectedWeeklyWage(target, buyerId),
                proposedContractYears = 3,
                promisedRoleVi = "Đá chính",
                status = TransferOfferStatus.COMPLETED,
                createdEpochDay = currentEpochDay,
                isIncomingToUser = false
            )
            completeTransfer(state, aiOffer, userClubId, currentYear, currentEpochDay, dateLabel)
            if (target.clubId > 0 && sellerSquadSizeCache.containsKey(target.clubId)) {
                sellerSquadSizeCache[target.clubId] = (sellerSquadSizeCache[target.clubId]!! - 1).coerceAtLeast(0)
            }
            completedCount++
        }

        saveState(state)
        return completedCount
    }

    private fun formatGbp(amount: Int): String {
        val gp = SettingsStore(context).loadGameplay()
        return PlayerFormatters.formatMoney(amount, gp.currency)
    }
}
