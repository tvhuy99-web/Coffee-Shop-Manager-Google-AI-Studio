package com.fma11y.football.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FinanceAndTransferModelsTest {

    @Test
    fun clubFinanceState_jsonRoundTrip_preservesStaffCompAndBalances() {
        val original = ClubFinanceState(
            initialized = true,
            balanceGbp = 12_500_000L,
            wageBudgetWeeklyGbp = 350_000L,
            transferRevenueRetainedPct = 75,
            currentMonthGateGbp = 1_200_000L,
            currentMonthSalesGbp = 4_000_000L,
            currentMonthSpendGbp = 2_500_000L,
            currentMonthPrizeGbp = 10_000_000L,
            currentMonthStaffCompGbp = 450_000L,
            lastMonthlyReportEpoch = 20500,
            lastBoardRequestEpoch = 20480
        )
        original.ledger.add(
            MonthlyLedgerEntry(
                year = 2026,
                month = 9,
                gateReceiptsGbp = 1_200_000L,
                tvRightsGbp = 3_000_000L,
                sponsorshipGbp = 800_000L,
                transferSalesGbp = 4_000_000L,
                prizeMoneyGbp = 10_000_000L,
                playerWagesGbp = 1_500_000L,
                staffWagesGbp = 650_000L,
                maintenanceGbp = 200_000L,
                transferSpendGbp = 2_500_000L
            )
        )

        val restored = ClubFinanceState.fromJson(original.toJson())
        assertEquals(original.balanceGbp, restored.balanceGbp)
        assertEquals(original.currentMonthStaffCompGbp, restored.currentMonthStaffCompGbp)
        assertEquals(original.currentMonthPrizeGbp, restored.currentMonthPrizeGbp)
        assertEquals(1, restored.ledger.size)
        assertEquals(19_000_000L, restored.ledger[0].totalIncomeGbp)
        assertEquals(4_850_000L, restored.ledger[0].totalExpenseGbp)
        assertEquals(14_150_000L, restored.ledger[0].netCashflowGbp)
    }

    @Test
    fun transferMarketState_jsonRoundTrip_preservesInstallmentsSellOnAndAiBudgets() {
        val state = TransferMarketState(userBudgetGbp = 15_000_000L)
        state.installments.add(
            TransferInstallmentPlan(
                id = "inst-1",
                playerId = 12345,
                playerName = "Nguyen Van A",
                payerClubId = 6049,
                payeeClubId = 6050,
                remainingAmountGbp = 6_000_000L,
                remainingMonths = 12,
                monthlyAmountGbp = 500_000L
            )
        )
        state.sellOnClauses.add(
            SellOnClause(
                playerId = 12345,
                beneficiaryClubId = 6050,
                currentOwnerClubId = 6049,
                sellOnPct = 20
            )
        )
        state.aiClubBudgetsGbp[6050] = 8_750_000L

        val restored = TransferMarketState.fromJson(state.toJson())
        assertEquals(15_000_000L, restored.userBudgetGbp)
        assertEquals(1, restored.installments.size)
        assertEquals(500_000L, restored.installments[0].monthlyAmountGbp)
        assertEquals(1, restored.sellOnClauses.size)
        assertEquals(20, restored.sellOnClauses[0].sellOnPct)
        assertTrue(restored.aiClubBudgetsGbp.containsKey(6050))
        assertEquals(8_750_000L, restored.aiClubBudgetsGbp[6050])
    }
}
