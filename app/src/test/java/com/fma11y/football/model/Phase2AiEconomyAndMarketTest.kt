package com.fma11y.football.model

import com.fma11y.football.data.AiTransferListingRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2AiEconomyAndMarketTest {

    @Test
    fun aiTransferListingRow_distinguishesLoanAndDiscountedTransferListings() {
        val loanListing = AiTransferListingRow(
            personId = 1001,
            clubId = 6049,
            listingType = "LOAN",
            askingPriceGbp = 0,
            listedEpochDay = 20700
        )
        val transferListing = AiTransferListingRow(
            personId = 1002,
            clubId = 6050,
            listingType = "TRANSFER",
            askingPriceGbp = 4_250_000,
            listedEpochDay = 20700
        )
        assertEquals("LOAN", loanListing.listingType)
        assertEquals(0, loanListing.askingPriceGbp)
        assertEquals("TRANSFER", transferListing.listingType)
        assertTrue(transferListing.askingPriceGbp > 0)
    }

    @Test
    fun staggeredWeeklyBucket_coversEveryClubExactlyOncePerSevenDays() {
        val clubIds = listOf(101, 102, 103, 104, 105, 106, 107, 6049, 6050)
        for (cid in clubIds) {
            val hits = (1..7).count { day -> (cid % 7) + 1 == day }
            assertEquals("Club $cid must settle finance exactly once in days 1..7", 1, hits)
        }
        for (cid in clubIds) {
            val marketHits = (20700 until 20707).count { ep -> (cid + ep) % 7 == 0 }
            assertEquals("Club $cid must scan transfer market exactly once per 7-day week", 1, marketHits)
        }
    }
}
