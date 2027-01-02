package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

enum class BoardRequestType(val code: String, val labelVi: String, val descriptionVi: String) {
    INCREASE_TRANSFER_BUDGET(
        "INCREASE_TRANSFER_BUDGET",
        "Xin tăng Ngân sách chuyển nhượng",
        "Đề nghị Ban lãnh đạo cấp thêm 20% ngân sách chuyển nhượng từ số dư tiền mặt."
    ),
    INCREASE_WAGE_BUDGET(
        "INCREASE_WAGE_BUDGET",
        "Xin tăng Quỹ lương tuần",
        "Đề nghị nới thêm 15% hạn mức quỹ lương tuần để gia hạn và chiêu mộ trụ cột."
    ),
    INCREASE_RETAINED_PCT(
        "INCREASE_RETAINED_PCT",
        "Xin tăng % tiền bán cầu thủ giữ lại",
        "Đề nghị tăng thêm 15% tỷ lệ doanh thu bán cầu thủ được cộng vào ngân sách mua sắm."
    ),
    UPGRADE_FACILITIES(
        "UPGRADE_FACILITIES",
        "Xin nâng cấp Cơ sở vật chất tập luyện (+1)",
        "Đầu tư nâng cấp sân tập & y tế (+1 điểm, tối đa 20/20) giúp cầu thủ lên trình và hồi phục nhanh hơn."
    )
}

data class MonthlyLedgerEntry(
    val year: Int,
    val month: Int,
    val gateReceiptsGbp: Long = 0L,
    val tvRightsGbp: Long = 0L,
    val sponsorshipGbp: Long = 0L,
    val transferSalesGbp: Long = 0L,
    val prizeMoneyGbp: Long = 0L,
    val playerWagesGbp: Long = 0L,
    val staffWagesGbp: Long = 0L,
    val maintenanceGbp: Long = 0L,
    val transferSpendGbp: Long = 0L
) {
    val totalIncomeGbp: Long
        get() = gateReceiptsGbp + tvRightsGbp + sponsorshipGbp + transferSalesGbp + prizeMoneyGbp

    val totalExpenseGbp: Long
        get() = playerWagesGbp + staffWagesGbp + maintenanceGbp + transferSpendGbp

    val netCashflowGbp: Long
        get() = totalIncomeGbp - totalExpenseGbp

    fun toJson(): JSONObject = JSONObject().apply {
        put("year", year)
        put("month", month)
        put("gateReceiptsGbp", gateReceiptsGbp)
        put("tvRightsGbp", tvRightsGbp)
        put("sponsorshipGbp", sponsorshipGbp)
        put("transferSalesGbp", transferSalesGbp)
        put("prizeMoneyGbp", prizeMoneyGbp)
        put("playerWagesGbp", playerWagesGbp)
        put("staffWagesGbp", staffWagesGbp)
        put("maintenanceGbp", maintenanceGbp)
        put("transferSpendGbp", transferSpendGbp)
    }

    companion object {
        fun fromJson(o: JSONObject): MonthlyLedgerEntry = MonthlyLedgerEntry(
            year = o.optInt("year", 2026),
            month = o.optInt("month", 7),
            gateReceiptsGbp = o.optLong("gateReceiptsGbp", 0L),
            tvRightsGbp = o.optLong("tvRightsGbp", 0L),
            sponsorshipGbp = o.optLong("sponsorshipGbp", 0L),
            transferSalesGbp = o.optLong("transferSalesGbp", 0L),
            prizeMoneyGbp = o.optLong("prizeMoneyGbp", 0L),
            playerWagesGbp = o.optLong("playerWagesGbp", 0L),
            staffWagesGbp = o.optLong("staffWagesGbp", 0L),
            maintenanceGbp = o.optLong("maintenanceGbp", 0L),
            transferSpendGbp = o.optLong("transferSpendGbp", 0L)
        )
    }
}

data class ClubFinanceState(
    var initialized: Boolean = false,
    var balanceGbp: Long = 0L,
    var wageBudgetWeeklyGbp: Long = 0L,
    var transferRevenueRetainedPct: Int = 70,
    var currentMonthGateGbp: Long = 0L,
    var currentMonthSalesGbp: Long = 0L,
    var currentMonthSpendGbp: Long = 0L,
    var currentMonthPrizeGbp: Long = 0L,
    var currentMonthStaffCompGbp: Long = 0L,
    var lastMonthlyReportEpoch: Int = 0,
    var lastBoardRequestEpoch: Int = -100,
    val ledger: MutableList<MonthlyLedgerEntry> = mutableListOf()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("initialized", initialized)
        put("balanceGbp", balanceGbp)
        put("wageBudgetWeeklyGbp", wageBudgetWeeklyGbp)
        put("transferRevenueRetainedPct", transferRevenueRetainedPct)
        put("currentMonthGateGbp", currentMonthGateGbp)
        put("currentMonthSalesGbp", currentMonthSalesGbp)
        put("currentMonthSpendGbp", currentMonthSpendGbp)
        put("currentMonthPrizeGbp", currentMonthPrizeGbp)
        put("currentMonthStaffCompGbp", currentMonthStaffCompGbp)
        put("lastMonthlyReportEpoch", lastMonthlyReportEpoch)
        put("lastBoardRequestEpoch", lastBoardRequestEpoch)
        val arr = JSONArray()
        ledger.take(12).forEach { arr.put(it.toJson()) }
        put("ledger", arr)
    }

    companion object {
        fun fromJson(o: JSONObject): ClubFinanceState {
            val st = ClubFinanceState(
                initialized = o.optBoolean("initialized", false),
                balanceGbp = o.optLong("balanceGbp", 0L),
                wageBudgetWeeklyGbp = o.optLong("wageBudgetWeeklyGbp", 0L),
                transferRevenueRetainedPct = o.optInt("transferRevenueRetainedPct", 70).coerceIn(25, 100),
                currentMonthGateGbp = o.optLong("currentMonthGateGbp", 0L),
                currentMonthSalesGbp = o.optLong("currentMonthSalesGbp", 0L),
                currentMonthSpendGbp = o.optLong("currentMonthSpendGbp", 0L),
                currentMonthPrizeGbp = o.optLong("currentMonthPrizeGbp", 0L),
                currentMonthStaffCompGbp = o.optLong("currentMonthStaffCompGbp", 0L),
                lastMonthlyReportEpoch = o.optInt("lastMonthlyReportEpoch", 0),
                lastBoardRequestEpoch = o.optInt("lastBoardRequestEpoch", -100)
            )
            val arr = o.optJSONArray("ledger") ?: JSONArray()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { st.ledger.add(MonthlyLedgerEntry.fromJson(it)) }
            }
            return st
        }
    }
}

data class WageBreakdown(
    val firstTeamWeeklyGbp: Long,
    val u21WeeklyGbp: Long,
    val u18WeeklyGbp: Long,
    val staffWeeklyGbp: Long,
    val topEarners: List<PlayerSummary>
) {
    val totalPlayerWeeklyGbp: Long
        get() = firstTeamWeeklyGbp + u21WeeklyGbp + u18WeeklyGbp

    val totalClubWeeklyGbp: Long
        get() = totalPlayerWeeklyGbp + staffWeeklyGbp
}

data class FfpStatus(
    val compliant: Boolean,
    val overWageBudget: Boolean,
    val projectedEndSeasonBalanceGbp: Long,
    val statusLabelVi: String,
    val detailVi: String
)

data class BoardRequestOutcome(
    val approved: Boolean,
    val titleVi: String,
    val messageVi: String
)
