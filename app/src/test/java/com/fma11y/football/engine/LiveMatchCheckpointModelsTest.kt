package com.fma11y.football.engine

import com.fma11y.football.model.LivePlayerState
import com.fma11y.football.model.LiveTeamStats
import com.fma11y.football.model.LiveTimelineEvent
import com.fma11y.football.model.RenderedCommentary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMatchCheckpointModelsTest {

    @Test
    fun liveMatchUiSnapshot_jsonRoundTrip_preservesAllMatchState() {
        val snap = LiveMatchUiSnapshot(
            matchId = "m_6049_6050_123",
            phaseName = "SECOND_HALF",
            isPaused = true,
            homeGoals = 2,
            awayGoals = 1,
            wentToShootout = false,
            shootoutHomeGoals = 0,
            shootoutAwayGoals = 0,
            currentNativePeriod = 2,
            currentGameMinute = 67,
            currentMinuteLabel = "67'",
            fallbackMinute = 67,
            fallbackSeq = 42,
            subsUsed = 2,
            subWindowsUsed = 1,
            activeTabIndex = 4,
            ratingTeamIsHome = true,
            reportSaved = false,
            instructionsFlags = 13L,
            usingNativeEngine = true,
            nativeCheckpointFile = "/tmp/test_rust.json",
            homeStats = LiveTeamStats(shots = 12, shotsOnTarget = 5, xg = 1.85),
            awayStats = LiveTeamStats(shots = 7, shotsOnTarget = 3, xg = 0.92),
            homePlayers = listOf(
                LivePlayerState(
                    playerId = 101,
                    enginePlayerId = "h_p_101",
                    displayName = "Tran B",
                    positionVi = "TĐ (G)",
                    slotIndex = 10,
                    ca = 135,
                    fitnessPct = 78,
                    rating = 8.1,
                    goals = 2,
                    onPitch = true
                )
            ),
            awayPlayers = emptyList(),
            timelineEvents = listOf(
                LiveTimelineEvent("34'", "HOME", "GOAL", "34' — Bàn thắng: Tran B")
            ),
            commentaryFeed = listOf(
                RenderedCommentary(1, "34'", "Vào! Tran B dứt điểm chính xác.", 2, "goal", true, true, false, false)
            ),
            inMatchInjuryKinds = mapOf(101 to "hamstring")
        )

        val restored = LiveMatchUiSnapshot.fromJson(snap.toJson())
        assertEquals("m_6049_6050_123", restored.matchId)
        assertEquals("SECOND_HALF", restored.phaseName)
        assertEquals(2, restored.homeGoals)
        assertEquals(1, restored.awayGoals)
        assertEquals(67, restored.currentGameMinute)
        assertEquals(2, restored.subsUsed)
        assertEquals(1.85, restored.homeStats.xg, 0.001)
        assertEquals(1, restored.homePlayers.size)
        assertEquals(8.1, restored.homePlayers[0].rating, 0.001)
        assertEquals(1, restored.timelineEvents.size)
        assertEquals(1, restored.commentaryFeed.size)
        assertTrue(restored.inMatchInjuryKinds[101] == "hamstring")
    }
}
