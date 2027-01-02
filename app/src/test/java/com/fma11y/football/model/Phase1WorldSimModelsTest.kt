package com.fma11y.football.model

import com.fma11y.football.data.AppLogger
import com.fma11y.football.data.AttendedFixtureRecord
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.MatchSnapshotRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1WorldSimModelsTest {

    @Test
    fun savedCareerSummary_activeLeagueChoicesAndNations_filtersNotLoaded() {
        val summary = SavedCareerSummary(
            id = "career_test_1",
            saveName = "Test",
            managerFullName = "HLV Test",
            managerNationality = "VIE",
            season = "2026/27",
            roleSummary = "CLB",
            leaguesSummary = "ENG, ESP",
            attributeMasking = true,
            createdAtMillis = 1L,
            clubId = 6049,
            loadedLeagues = listOf(
                LoadedLeagueChoice("ENG", LeagueLoadMode.SELECTED, includeExtraDivision = true),
                LoadedLeagueChoice("ESP", LeagueLoadMode.BACKGROUND, includeExtraDivision = false),
                LoadedLeagueChoice("ITA", LeagueLoadMode.NOT_LOADED, includeExtraDivision = false)
            )
        )

        val activeChoices = summary.activeLeagueChoices()
        assertEquals(2, activeChoices.size)
        assertTrue(activeChoices.any { it.nationCode == "ENG" && it.includeExtraDivision })
        assertTrue(activeChoices.any { it.nationCode == "ESP" && it.mode == LeagueLoadMode.BACKGROUND })

        val nations = summary.activeNationCodes()
        assertEquals(setOf("ENG", "ESP"), nations)
        assertFalse("ITA" in nations)
    }

    @Test
    fun matchSnapshotAndAttendedFixture_preserveExactDeterministicMetadata() {
        val snap = MatchSnapshotRecord(
            fixtureId = "fx_eng_r1_1",
            matchSeed = 987654321L,
            homeClubId = 6049,
            awayClubId = 6050,
            homeName = "Arsenal",
            awayName = "Chelsea",
            squadTier = CareerWorldDb.TIER_FIRST,
            knockout = false,
            homePlayerIds = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11),
            awayPlayerIds = listOf(21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31),
            homePreset = "433_gegenpress",
            awayPreset = "4231_control",
            homeFlags = 141969L,
            awayFlags = 142000L,
            competitionLabel = "Vòng 1"
        )
        assertEquals(11, snap.homePlayerIds.size)
        assertEquals("433_gegenpress", snap.homePreset)
        assertEquals(987654321L, snap.matchSeed)

        val attended = AttendedFixtureRecord(
            fixtureId = "cup_fa_r3_2",
            competitionType = "DOMESTIC_CUP",
            competitionId = "ENG",
            squadTier = CareerWorldDb.TIER_U21,
            epochDay = 20700,
            homeClubId = 6051,
            awayClubId = 6052,
            homeName = "Liverpool U21",
            awayName = "Man City U21",
            competitionLabel = "FA Cup U21 - Vòng 3",
            knockout = true,
            matchSeed = 11223344L
        )
        assertTrue(attended.knockout)
        assertEquals("DOMESTIC_CUP", attended.competitionType)
        assertEquals(CareerWorldDb.TIER_U21, attended.squadTier)
    }

    @Test
    fun appLogger_trimToMaxChars_keepsRecentCompleteLinesUnderLimit() {
        val sb = StringBuilder()
        for (i in 1..200) {
            sb.append("line-$i-payload-0123456789\n")
        }
        val trimmed = AppLogger.trimToMaxChars(sb.toString(), maxChars = 500)
        assertTrue(trimmed.length <= 500)
        assertTrue(trimmed.contains("line-200-payload-0123456789"))
        assertFalse(trimmed.contains("line-1-payload-0123456789"))
    }
}
