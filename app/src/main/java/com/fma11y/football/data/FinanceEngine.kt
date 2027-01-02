package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.BoardRequestOutcome
import com.fma11y.football.model.BoardRequestType
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.ClubFinanceState
import com.fma11y.football.model.CurrencyUnit
import com.fma11y.football.model.FfpStatus
import com.fma11y.football.model.MonthlyLedgerEntry
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.TimeSlice
import com.fma11y.football.model.WageBreakdown
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToLong

class FinanceEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_finance_$safeId", Context.MODE_PRIVATE)
    private val transferEngine = TransferAiEngine(context, careerId)
    private val playerState = PlayerStateStore(context, careerId)

    companion object {
        @Volatile
        private var cachedRules: JSONObject? = null

        fun loadRules(context: Context): JSONObject {
            cachedRules?.let { return it }
            val loaded = runCatching {
                val raw = context.assets.open("data/finance_rules.json").bufferedReader().use { it.readText() }
                JSONObject(raw)
            }.getOrElse { JSONObject() }
            cachedRules = loaded
            return loaded
        }

        fun formatMoneyLong(amountGbp: Long, currency: CurrencyUnit): String {
            val neg = amountGbp < 0L
            val absVal = abs(amountGbp)
            val safeInt = absVal.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val formatted = if (absVal == 0L) "0" else PlayerFormatters.formatMoney(safeInt, currency)
            return if (neg) "-$formatted" else formatted
        }
    }

    private fun stateKey(clubId: Int): String = "finance_state_$clubId"

    fun loadState(clubId: Int): ClubFinanceState {
        val raw = if (clubId > 0) {
            if (careerId.isNotBlank()) {
                CareerWorldDb.getClubFinanceJson(context, careerId, clubId)
            } else {
                prefs.getString(stateKey(clubId), null)
            }
        } else {
            null
        }
        val st = if (!raw.isNullOrBlank()) {
            runCatching { ClubFinanceState.fromJson(JSONObject(raw)) }.getOrNull() ?: ClubFinanceState()
        } else {
            ClubFinanceState()
        }
        if (!st.initialized && clubId > 0) {
            WorldCatalog.ensureLoaded(context)
            val clubBudgetM = WorldCatalog.clubById("c_$clubId")?.transferBudgetGbpMillions ?: 2.0
            val baseTransfer = (clubBudgetM * 1_000_000.0).roundToLong().coerceAtLeast(250_000L)
            val wages = computeWageBreakdown(clubId)
            val (rep, _) = PlayerDatabase.getClubMeta(context, clubId)
            st.balanceGbp = (baseTransfer * 2L + rep.toLong() * 1_800L).coerceAtLeast(600_000L)
            st.wageBudgetWeeklyGbp = (wages.totalClubWeeklyGbp * 1.12).roundToLong().coerceAtLeast(15_000L)
            st.transferRevenueRetainedPct = when {
                st.balanceGbp >= 40_000_000L -> 85
                st.balanceGbp >= 10_000_000L -> 70
                else -> 55
            }
            st.initialized = true
            saveState(st, clubId)
        }
        return st
    }

    fun saveState(state: ClubFinanceState, clubId: Int) {
        if (clubId <= 0) return
        val json = state.toJson().toString()
        if (careerId.isNotBlank()) {
            CareerWorldDb.saveClubFinanceJson(context, careerId, clubId, json)
        } else {
            prefs.edit().putString(stateKey(clubId), json).apply()
        }
    }

    fun getTransferBudgetGbp(clubId: Int): Long {
        return transferEngine.loadState(clubId).userBudgetGbp.coerceAtLeast(0L)
    }

    fun computeWageBreakdown(clubId: Int): WageBreakdown {
        if (clubId <= 0) return WageBreakdown(0L, 0L, 0L, 0L, emptyList())
        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(context, careerId)
        val first = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
            .filterNot { playerState.isReleased(it.id) }
        val u21 = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_U21)
            .filterNot { playerState.isReleased(it.id) }
        val u18 = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_U18)
            .filterNot { playerState.isReleased(it.id) }
        val staff = PlayerDatabase.getStaffForClub(context, clubId)

        val firstIds = first.map { it.id }.toSet()
        val cleanU21 = u21.filterNot { it.id in firstIds }
        val seen = (first + cleanU21).map { it.id }.toSet()
        val cleanU18 = u18.filterNot { it.id in seen }

        val wFirst = first.sumOf { it.wage.toLong().coerceAtLeast(0L) }
        val wU21 = cleanU21.sumOf { it.wage.toLong().coerceAtLeast(0L) }
        val wU18 = cleanU18.sumOf { it.wage.toLong().coerceAtLeast(0L) }
        val wStaff = staff.sumOf { it.wage.toLong().coerceAtLeast(0L) }
        val topEarners = (first + cleanU21 + cleanU18).sortedByDescending { it.wage }.take(10)

        return WageBreakdown(wFirst, wU21, wU18, wStaff, topEarners)
    }

    fun reallocateBudget(clubId: Int, deltaTransferGbp: Long): Pair<Boolean, String> {
        if (clubId <= 0 || deltaTransferGbp == 0L) return false to "Số tiền điều chỉnh không hợp lệ."
        val fin = loadState(clubId)
        val tr = transferEngine.loadState(clubId)
        val weeklyDelta = (-deltaTransferGbp / 52L)

        val newTransfer = tr.userBudgetGbp + deltaTransferGbp
        val newWageWeekly = fin.wageBudgetWeeklyGbp + weeklyDelta
        if (newTransfer < 0L) {
            return false to "Ngân sách chuyển nhượng không đủ để chuyển sang quỹ lương."
        }
        if (newWageWeekly < 5_000L) {
            return false to "Quỹ lương tuần không thể giảm xuống dưới mức tối thiểu."
        }

        tr.userBudgetGbp = newTransfer
        fin.wageBudgetWeeklyGbp = newWageWeekly
        transferEngine.saveState(tr)
        saveState(fin, clubId)
        return true to "Đã điều chỉnh ngân sách thành công."
    }

    fun recordMatchdayGateReceipts(clubId: Int, attendance: Int): Long {
        if (clubId <= 0 || attendance <= 0) return 0L
        val fin = loadState(clubId)
        val (rep, _) = PlayerDatabase.getClubMeta(context, clubId)
        val rules = loadRules(context)
        val tiers = rules.optJSONArray("ticketPriceGbpByRep") ?: JSONArray()
        var ticketPrice = 22
        for (i in 0 until tiers.length()) {
            val o = tiers.optJSONObject(i) ?: continue
            if (rep >= o.optInt("minRep", 0)) {
                ticketPrice = o.optInt("price", 22)
                break
            }
        }
        val revenue = attendance.toLong() * ticketPrice.toLong()
        fin.balanceGbp += revenue
        fin.currentMonthGateGbp += revenue
        saveState(fin, clubId)
        return revenue
    }

    fun recordTransferSpend(clubId: Int, feeGbp: Long) {
        if (clubId <= 0 || feeGbp <= 0L) return
        val fin = loadState(clubId)
        fin.balanceGbp -= feeGbp
        fin.currentMonthSpendGbp += feeGbp
        saveState(fin, clubId)
    }

    fun recordTransferSale(clubId: Int, feeGbp: Long) {
        if (clubId <= 0 || feeGbp <= 0L) return
        val fin = loadState(clubId)
        fin.balanceGbp += feeGbp
        fin.currentMonthSalesGbp += feeGbp
        saveState(fin, clubId)
    }

    fun recordPrizeIncome(clubId: Int, amountGbp: Long) {
        if (clubId <= 0 || amountGbp <= 0L) return
        val fin = loadState(clubId)
        fin.balanceGbp += amountGbp
        fin.currentMonthPrizeGbp += amountGbp
        saveState(fin, clubId)
    }

    fun recordStaffExpense(clubId: Int, amountGbp: Long) {
        if (clubId <= 0 || amountGbp <= 0L) return
        val fin = loadState(clubId)
        fin.balanceGbp -= amountGbp
        fin.currentMonthStaffCompGbp += amountGbp
        saveState(fin, clubId)
    }

    fun estimateMonthlyTvAndSponsor(clubId: Int, month: Int): Pair<Long, Long> {
        WorldCatalog.ensureLoaded(context)
        val club = WorldCatalog.clubById("c_$clubId")
        val divTier = club?.let { WorldCatalog.divisionById(it.divisionId)?.tier } ?: 1
        val (rep, _) = PlayerDatabase.getClubMeta(context, clubId)
        val rules = loadRules(context)
        val tvObj = rules.optJSONObject("tvRightsMonthlyByTier")
        val baseTv = tvObj?.optLong(divTier.coerceIn(1, 4).toString(), 400_000L) ?: 400_000L
        val repScale = (0.45 + rep / 6500.0).coerceIn(0.45, 1.85)
        val inSeason = month in 8..12 || month in 1..5
        val tv = if (inSeason) (baseTv * repScale).roundToLong() else 0L
        val sponsorPerRep = rules.optLong("monthlySponsorshipBasePerRep", 180L)
        val sponsor = (rep.toLong() * sponsorPerRep * (if (divTier == 1) 1.35 else 0.85)).roundToLong().coerceAtLeast(35_000L)
        return tv to sponsor
    }

    fun computeFfpStatus(clubId: Int, currentMonth: Int): FfpStatus {
        val fin = loadState(clubId)
        val wages = computeWageBreakdown(clubId)
        val overWage = wages.totalClubWeeklyGbp > fin.wageBudgetWeeklyGbp
        val monthsLeft = when {
            currentMonth >= 7 -> (12 - currentMonth) + 6
            else -> (6 - currentMonth).coerceAtLeast(1)
        }
        val (tv, sp) = estimateMonthlyTvAndSponsor(clubId, currentMonth)
        val (_, facility) = PlayerDatabase.getClubMeta(context, clubId)
        val maint = facility.toLong() * (loadRules(context).optLong("monthlyMaintenancePerFacilityLevel", 24_000L))
        val estMonthlyWages = (wages.totalClubWeeklyGbp * 4.33).roundToLong()
        val avgGate = if (fin.ledger.isNotEmpty()) {
            fin.ledger.take(3).map { it.gateReceiptsGbp }.average().roundToLong()
        } else {
            (sp * 0.45).roundToLong()
        }
        val estMonthlyNet = (tv + sp + avgGate) - (estMonthlyWages + maint)
        val projectedEnd = fin.balanceGbp + estMonthlyNet * monthsLeft

        val seasonIncome = fin.ledger.sumOf { it.totalIncomeGbp }.coerceAtLeast((tv + sp) * 4L)
        val maxAllowedLoss = (seasonIncome * 0.35).roundToLong().coerceAtLeast(2_000_000L)
        val ffpBreachRisk = projectedEnd < -maxAllowedLoss

        val compliant = !overWage && !ffpBreachRisk
        val label = when {
            ffpBreachRisk -> "NGUY CƠ VI PHẠM FFP / PSR"
            overWage -> "CẢNH BÁO: VƯỢT QUỸ LƯƠNG TUẦN"
            projectedEnd < 0L -> "Cần thắt chặt chi tiêu"
            else -> "An toàn & Tuân thủ FFP"
        }
        val detail = buildString {
            if (overWage) {
                val diff = wages.totalClubWeeklyGbp - fin.wageBudgetWeeklyGbp
                append("Lương thực chi đang vượt hạn mức quỹ lương ${formatMoneyLong(diff, CurrencyUnit.GBP)}/tuần. Hãy điều chỉnh ngân sách hoặc bán bớt cầu thủ hưởng lương cao.\n")
            } else {
                append("Quỹ lương tuần đang trong tầm kiểm soát.\n")
            }
            if (ffpBreachRisk) {
                append("Dự báo cuối mùa âm vượt ngưỡng FFP. Ban lãnh đạo có thể giảm % tiền bán cầu thủ giữ lại và trừ điểm niềm tin.")
            } else {
                append("Dự báo dòng tiền cuối mùa nằm trong ngưỡng an toàn của Luật Công bằng Tài chính.")
            }
        }
        return FfpStatus(compliant, overWage, projectedEnd, label, detail)
    }

    fun facilityUpgradeCostGbp(clubId: Int): Long {
        val (_, facility) = PlayerDatabase.getClubMeta(context, clubId)
        val base = loadRules(context).optLong("facilityUpgradeBaseCostGbp", 1_500_000L)
        return (base * (0.6 + facility * 0.22)).roundToLong()
    }

    fun submitBoardRequest(
        clubId: Int,
        type: BoardRequestType,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): BoardRequestOutcome {
        val fin = loadState(clubId)
        val cooldown = loadRules(context).optInt("boardRequestCooldownDays", 30)
        val daysSince = currentEpochDay - fin.lastBoardRequestEpoch
        if (daysSince in 0 until cooldown) {
            val left = cooldown - daysSince
            return BoardRequestOutcome(
                approved = false,
                titleVi = "Ban lãnh đạo tạm từ chối",
                messageVi = "Bạn vừa gửi yêu cầu gần đây. Vui lòng chờ thêm $left ngày nữa để tiếp tục trao đổi với Ban lãnh đạo."
            )
        }

        val conf = inboxState.boardConfidence
        val tr = transferEngine.loadState(clubId)
        val (_, facility) = PlayerDatabase.getClubMeta(context, clubId)

        return when (type) {
            BoardRequestType.INCREASE_TRANSFER_BUDGET -> {
                if (conf >= 58 && fin.balanceGbp >= 2_500_000L) {
                    val boost = (fin.balanceGbp * 0.18).roundToLong().coerceIn(500_000L, 25_000_000L)
                    tr.userBudgetGbp += boost
                    transferEngine.saveState(tr)
                    fin.lastBoardRequestEpoch = currentEpochDay
                    saveState(fin, clubId)
                    BoardRequestOutcome(
                        approved = true,
                        titleVi = "Ban lãnh đạo đồng ý tăng Ngân sách chuyển nhượng",
                        messageVi = "Dựa trên niềm tin hiện tại ($conf%), Ban lãnh đạo đã cấp thêm ${formatMoneyLong(boost, CurrencyUnit.GBP)} vào ngân sách mua sắm."
                    )
                } else {
                    BoardRequestOutcome(
                        approved = false,
                        titleVi = "Yêu cầu bị từ chối",
                        messageVi = "Ban lãnh đạo cho rằng số dư tiền mặt hoặc niềm tin ($conf%) hiện chưa đủ để mở rộng ngân sách chuyển nhượng."
                    )
                }
            }
            BoardRequestType.INCREASE_WAGE_BUDGET -> {
                if (conf >= 55 && fin.balanceGbp >= 1_500_000L) {
                    val boost = (fin.wageBudgetWeeklyGbp * 0.15).roundToLong().coerceAtLeast(10_000L)
                    fin.wageBudgetWeeklyGbp += boost
                    fin.lastBoardRequestEpoch = currentEpochDay
                    saveState(fin, clubId)
                    BoardRequestOutcome(
                        approved = true,
                        titleVi = "Ban lãnh đạo đồng ý nới Quỹ lương",
                        messageVi = "Quỹ lương tuần của CLB đã được tăng thêm ${formatMoneyLong(boost, CurrencyUnit.GBP)}/tuần."
                    )
                } else {
                    BoardRequestOutcome(
                        approved = false,
                        titleVi = "Yêu cầu bị từ chối",
                        messageVi = "Ban lãnh đạo yêu cầu bạn kiểm soát tốt quỹ lương hiện có trước khi xin tăng hạn mức."
                    )
                }
            }
            BoardRequestType.INCREASE_RETAINED_PCT -> {
                if (fin.transferRevenueRetainedPct >= 100) {
                    BoardRequestOutcome(false, "Đã đạt mức tối đa", "Bạn hiện đã được giữ lại 100% doanh thu bán cầu thủ.")
                } else if (conf >= 60 && fin.balanceGbp >= 3_000_000L) {
                    fin.transferRevenueRetainedPct = (fin.transferRevenueRetainedPct + 15).coerceAtMost(100)
                    fin.lastBoardRequestEpoch = currentEpochDay
                    saveState(fin, clubId)
                    BoardRequestOutcome(
                        approved = true,
                        titleVi = "Đã tăng % doanh thu chuyển nhượng giữ lại",
                        messageVi = "Ban lãnh đạo đồng ý nâng tỷ lệ giữ lại tiền bán cầu thủ lên ${fin.transferRevenueRetainedPct}%."
                    )
                } else {
                    BoardRequestOutcome(
                        approved = false,
                        titleVi = "Yêu cầu bị từ chối",
                        messageVi = "CLB cần giữ lại phần doanh thu bán cầu thủ để ổn định số dư tài chính."
                    )
                }
            }
            BoardRequestType.UPGRADE_FACILITIES -> {
                if (facility >= 20) {
                    BoardRequestOutcome(false, "Đã đạt đỉnh 20/20", "Cơ sở vật chất tập luyện của CLB hiện đã đạt chuẩn đẳng cấp thế giới (20/20).")
                } else {
                    val cost = facilityUpgradeCostGbp(clubId)
                    if (conf >= 55 && fin.balanceGbp >= cost + 500_000L) {
                        fin.balanceGbp -= cost
                        fin.lastBoardRequestEpoch = currentEpochDay
                        saveState(fin, clubId)
                        CareerWorldDb.incrementFacilityUpgrade(context, careerId, clubId)
                        BoardRequestOutcome(
                            approved = true,
                            titleVi = "Nâng cấp Cơ sở vật chất thành công!",
                            messageVi = "CLB đã chi ${formatMoneyLong(cost, CurrencyUnit.GBP)} nâng cấp cơ sở vật chất lên ${(facility + 1).coerceAtMost(20)}/20. Tốc độ phát triển cầu thủ và hồi phục chấn thương đã tăng ngay lập tức."
                        )
                    } else {
                        BoardRequestOutcome(
                            approved = false,
                            titleVi = "Chưa đủ kinh phí nâng cấp",
                            messageVi = "Chi phí nâng cấp lên ${facility + 1}/20 cần ${formatMoneyLong(cost, CurrencyUnit.GBP)} trong két tiền mặt (cùng niềm tin BLĐ ≥ 55%)."
                        )
                    }
                }
            }
        }
    }

    fun runDailyFinanceTick(
        userClubId: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): Boolean {
        if (userClubId <= 0 || currentDay != 1) return false
        val fin = loadState(userClubId)
        if (fin.lastMonthlyReportEpoch >= currentEpochDay) return false

        val wages = computeWageBreakdown(userClubId)
        val (tv, sponsor) = estimateMonthlyTvAndSponsor(userClubId, currentMonth)
        val (_, facility) = PlayerDatabase.getClubMeta(context, userClubId)
        val maint = facility.toLong() * loadRules(context).optLong("monthlyMaintenancePerFacilityLevel", 24_000L)
        val playerWagesMonth = (wages.totalPlayerWeeklyGbp * 4.33).roundToLong()
        val staffWagesMonth = (wages.staffWeeklyGbp * 4.33).roundToLong()

        val (installmentOutGbp, installmentInGbp) = transferEngine.settleMonthlyInstallments(userClubId)
        if (installmentOutGbp > 0L) {
            fin.balanceGbp -= installmentOutGbp
            fin.currentMonthSpendGbp += installmentOutGbp
        }
        if (installmentInGbp > 0L) {
            fin.balanceGbp += installmentInGbp
            fin.currentMonthSalesGbp += installmentInGbp
        }

        val totalStaffMonth = staffWagesMonth + fin.currentMonthStaffCompGbp
        val entry = MonthlyLedgerEntry(
            year = currentYear,
            month = currentMonth,
            gateReceiptsGbp = fin.currentMonthGateGbp,
            tvRightsGbp = tv,
            sponsorshipGbp = sponsor,
            transferSalesGbp = fin.currentMonthSalesGbp,
            prizeMoneyGbp = fin.currentMonthPrizeGbp,
            playerWagesGbp = playerWagesMonth,
            staffWagesGbp = totalStaffMonth,
            maintenanceGbp = maint,
            transferSpendGbp = fin.currentMonthSpendGbp
        )

        // Prize money, gate receipts, transfer sales/spend, and staff compensation are already
        // reflected in balanceGbp at the time they occur; avoid double-counting prizeMoney here.
        fin.balanceGbp += (tv + sponsor) - (playerWagesMonth + staffWagesMonth + maint)
        fin.currentMonthGateGbp = 0L
        fin.currentMonthSalesGbp = 0L
        fin.currentMonthSpendGbp = 0L
        fin.currentMonthPrizeGbp = 0L
        fin.currentMonthStaffCompGbp = 0L
        fin.lastMonthlyReportEpoch = currentEpochDay
        fin.ledger.add(0, entry)
        while (fin.ledger.size > 12) fin.ledger.removeAt(fin.ledger.lastIndex)

        val overWage = wages.totalClubWeeklyGbp > fin.wageBudgetWeeklyGbp
        if (overWage) {
            inboxState.boardConfidence = (inboxState.boardConfidence - 3).coerceIn(10, 100)
            if (fin.transferRevenueRetainedPct > 40) {
                fin.transferRevenueRetainedPct = (fin.transferRevenueRetainedPct - 5).coerceAtLeast(40)
            }
        } else if (entry.netCashflowGbp > 0L) {
            inboxState.boardConfidence = (inboxState.boardConfidence + 1).coerceIn(10, 100)
        }
        saveState(fin, userClubId)

        val gp = SettingsStore(context).loadGameplay()
        val cur = gp.currency
        val ffp = computeFfpStatus(userClubId, currentMonth)
        val body = buildString {
            append("Báo cáo tài chính CLB tháng $currentMonth/$currentYear:\n")
            append("• Số dư tiền mặt hiện tại: ${formatMoneyLong(fin.balanceGbp, cur)}\n")
            append("• Tổng thu tháng qua: ${formatMoneyLong(entry.totalIncomeGbp, cur)} (Vé sân: ${formatMoneyLong(entry.gateReceiptsGbp, cur)}, Truyền hình: ${formatMoneyLong(entry.tvRightsGbp, cur)}, Tài trợ: ${formatMoneyLong(entry.sponsorshipGbp, cur)})\n")
            append("• Tổng chi tháng qua: ${formatMoneyLong(entry.totalExpenseGbp, cur)} (Lương cầu thủ: ${formatMoneyLong(entry.playerWagesGbp, cur)}, Lương BHL: ${formatMoneyLong(entry.staffWagesGbp, cur)}, Sân bãi & Học viện: ${formatMoneyLong(entry.maintenanceGbp, cur)})\n")
            append("• Lãi / Lỗ ròng tháng: ${formatMoneyLong(entry.netCashflowGbp, cur)}\n")
            append("• Trạng thái FFP: ${ffp.statusLabelVi}\n")
            if (overWage) {
                append("\nCảnh báo: Quỹ lương đang vượt hạn mức, niềm tin Ban lãnh đạo đã bị trừ 3 điểm.")
            }
        }

        val item = CareerNewsItem(
            id = inboxState.nextNewsId++,
            typeCode = "MONTHLY_FINANCE_REPORT",
            category = NewsCategory.STAFF_CLUB,
            sender = "Giám đốc Tài chính CLB",
            title = "Báo cáo Tài chính tháng $currentMonth/$currentYear (${formatMoneyLong(fin.balanceGbp, cur)})",
            body = body,
            dateEpochDay = currentEpochDay,
            dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
            slice = TimeSlice.MORNING,
            importance = if (overWage || !ffp.compliant) 1 else 0,
            responseLevel = ResponseLevel.INFO,
            relatedClubId = userClubId
        )
        inboxState.items.add(0, item)
        return true
    }

    fun runDailyWorldFinanceTick(
        loadedClubIds: List<Int>,
        userClubId: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): Int {
        var settled = 0
        if (runDailyFinanceTick(userClubId, currentYear, currentMonth, currentDay, currentEpochDay, inboxState)) {
            settled++
        }
        if (currentDay !in 1..7 || loadedClubIds.isEmpty()) return settled

        val rules = loadRules(context)
        val maintPerLvl = rules.optLong("monthlyMaintenancePerFacilityLevel", 24_000L)
        val trState = transferEngine.loadState(userClubId)
        var trDirty = false

        for (cid in loadedClubIds) {
            if (cid <= 0 || cid == userClubId) continue
            if ((cid % 7) + 1 != currentDay) continue
            val fin = loadState(cid)
            if (fin.lastMonthlyReportEpoch >= currentEpochDay - 20) continue

            val wages = computeWageBreakdown(cid)
            val (tv, sponsor) = estimateMonthlyTvAndSponsor(cid, currentMonth)
            val (_, facility) = PlayerDatabase.getClubMeta(context, cid)
            val maint = facility.toLong() * maintPerLvl
            val playerWagesMonth = (wages.totalPlayerWeeklyGbp * 4.33).roundToLong()
            val staffWagesMonth = (wages.staffWeeklyGbp * 4.33).roundToLong()

            val entry = MonthlyLedgerEntry(
                year = currentYear,
                month = currentMonth,
                gateReceiptsGbp = fin.currentMonthGateGbp,
                tvRightsGbp = tv,
                sponsorshipGbp = sponsor,
                transferSalesGbp = fin.currentMonthSalesGbp,
                prizeMoneyGbp = fin.currentMonthPrizeGbp,
                playerWagesGbp = playerWagesMonth,
                staffWagesGbp = staffWagesMonth + fin.currentMonthStaffCompGbp,
                maintenanceGbp = maint,
                transferSpendGbp = fin.currentMonthSpendGbp
            )
            fin.balanceGbp += (tv + sponsor) - (playerWagesMonth + staffWagesMonth + maint)
            fin.currentMonthGateGbp = 0L
            fin.currentMonthSalesGbp = 0L
            fin.currentMonthSpendGbp = 0L
            fin.currentMonthPrizeGbp = 0L
            fin.currentMonthStaffCompGbp = 0L
            fin.lastMonthlyReportEpoch = currentEpochDay
            fin.ledger.add(0, entry)
            while (fin.ledger.size > 12) fin.ledger.removeAt(fin.ledger.lastIndex)

            if (fin.balanceGbp < 0L) {
                fin.transferRevenueRetainedPct = (fin.transferRevenueRetainedPct - 5).coerceAtLeast(35)
                val tightened = (fin.balanceGbp.coerceAtLeast(0L) / 4L).coerceAtLeast(150_000L)
                trState.aiClubBudgetsGbp[cid] = minOf(transferEngine.getAiClubBudgetGbp(trState, cid), tightened)
                trDirty = true
            } else if (fin.balanceGbp > 10_000_000L) {
                val capBudget = (fin.balanceGbp * 35L) / 100L
                val curBudget = transferEngine.getAiClubBudgetGbp(trState, cid)
                if (curBudget < capBudget / 2L) {
                    trState.aiClubBudgetsGbp[cid] = (curBudget + (capBudget - curBudget) / 4L)
                    trDirty = true
                }
            }
            saveState(fin, cid)
            settled++
        }
        if (trDirty) transferEngine.saveState(trState)
        return settled
    }
}
