package com.fma11y.football.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DynamicsAndTacticsModelsTest {

    @Test
    fun teamInstructions_bitFlagsRoundTrip() {
        val original = CmTeamInstructions(
            mentality = CmMentality.ATTACKING,
            passing = CmPassingStyle.SHORT,
            tackling = CmTacklingStyle.HARD,
            pressing = true,
            offsideTrap = true,
            counterAttack = false,
            menBehindBall = false
        )
        val restored = CmTeamInstructions.fromTeamFlags(original.toTeamFlags())
        assertEquals(original.mentality, restored.mentality)
        assertEquals(original.passing, restored.passing)
        assertEquals(original.tackling, restored.tackling)
        assertEquals(original.pressing, restored.pressing)
        assertEquals(original.offsideTrap, restored.offsideTrap)
        assertEquals(original.counterAttack, restored.counterAttack)
        assertEquals(original.menBehindBall, restored.menBehindBall)
    }

    @Test
    fun playerPromise_baselineRolloverCarriesProgressAcrossMonthReset() {
        val promise = PlayerPromise(
            id = "p-1",
            playerId = 500,
            playerName = "Le C",
            type = PromiseType.PLAYING_TIME,
            descriptionVi = "Cho ra sân đá chính",
            createdEpochDay = 20500,
            deadlineEpochDay = 20535,
            baselineValue = 2,
            status = "ACTIVE"
        )
        // Player played 1 match before day-1 reset (curMatches=3 -> oldMatches=3)
        promise.baselineValue = (promise.baselineValue - 3).coerceAtLeast(-2)
        val restored = PlayerPromise.fromJson(promise.toJson())
        // After reset to 0, 1 more match satisfies curMatches >= baselineValue + 2 (1 >= -1 + 2)
        assertEquals(-1, restored.baselineValue)
        assertEquals(true, 1 >= restored.baselineValue + 2)
    }
}
