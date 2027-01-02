package com.fma11y.football.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3AiTrainingMedicalStaffTest {

    @Test
    fun playerMedicalState_conditionAndInjuryBoundsAreConsistent() {
        val injured = PlayerMedicalState(
            personId = 501,
            condition = 62,
            sharpness = 70,
            fatigue = 48,
            injuryId = "hamstring_strain",
            injuryNameVi = "Căng cơ đùi sau",
            injuryBodyPartVi = "Đùi sau",
            injurySeverity = 2,
            injuryDaysLeft = 14,
            injuryTotalDays = 14,
            lastUpdatedEpochDay = 20700
        )
        assertTrue(injured.isInjured)
        assertEquals(14, injured.injuryDaysLeft)
    }

    @Test
    fun playerDevelopmentState_tracksMatchMinutesAndRatingsForAiGrowth() {
        val dev = PlayerDevelopmentState(
            personId = 502,
            recentMatchMinutes = 246,
            recentMatchRatingSum = 22.2,
            recentMatchCount = 3,
            lastUpdatedEpochDay = 20707
        )
        val avg = dev.recentMatchRatingSum / dev.recentMatchCount
        assertEquals(7.4, avg, 0.001)
        assertEquals(246, dev.recentMatchMinutes)
    }
}
