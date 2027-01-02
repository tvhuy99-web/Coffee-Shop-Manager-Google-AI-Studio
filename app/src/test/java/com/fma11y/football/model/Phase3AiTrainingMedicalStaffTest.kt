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
            bodyPartVi = "Đùi sau",
            severity = "MODERATE",
            injuryDaysLeft = 14,
            totalInjuryDays = 14,
            lastUpdatedEpochDay = 20700
        )
        assertTrue(injured.isInjured)
        assertEquals(14, injured.injuryDaysLeft)
    }

    @Test
    fun playerDevelopmentState_tracksMatchMinutesAndRatingsForAiGrowth() {
        val dev = PlayerDevelopmentState(
            personId = 502,
            monthlyMinutes = 246,
            monthlyRatingSum = 22.2,
            monthlyMatches = 3,
            lastDevEpochDay = 20707
        )
        val avg = dev.monthlyRatingSum / dev.monthlyMatches
        assertEquals(7.4, avg, 0.001)
        assertEquals(246, dev.monthlyMinutes)
    }
}
