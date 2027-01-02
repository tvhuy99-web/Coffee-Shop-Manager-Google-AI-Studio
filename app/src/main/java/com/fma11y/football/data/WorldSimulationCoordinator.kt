package com.fma11y.football.data

import android.content.Context
import android.os.SystemClock
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.SavedCareerSummary

data class WorldDailySimStats(
    val divisionsSimulated: Int,
    val nationsSimulated: Int,
    val leagueMatchesSimulated: Int,
    val cupMatchesSimulated: Int,
    val elapsedMs: Long
)

class WorldSimulationCoordinator(
    private val context: Context,
    private val careerId: String
) {
    fun simulateAllLoadedCompetitionsForDay(
        career: SavedCareerSummary?,
        userClubId: Int,
        userDivisionId: String,
        userSeasonState: LeagueSeasonState?,
        seasonStartYear: Int,
        epochDay: Int,
        leagueEngine: LeagueEngine,
        cupEngine: CupEngine
    ): WorldDailySimStats {
        val perfEnabled = AppLogger.isEnabled()
        val t0 = if (perfEnabled) SystemClock.elapsedRealtime() else 0L
        WorldCatalog.ensureLoaded(context)

        val attendedTodayIds = if (careerId.isNotBlank()) {
            CareerWorldDb.getAttendedFixtureIdsForDay(context, careerId, epochDay)
        } else {
            emptySet()
        }

        val activeDivisions = career?.activeDivisions(userDivisionId).orEmpty().ifEmpty {
            listOfNotNull(WorldCatalog.divisionById(userDivisionId))
        }

        var leagueMatches = 0
        for (div in activeDivisions) {
            val isUserDiv = div.id == userDivisionId
            val firstState = if (isUserDiv && userSeasonState != null) {
                userSeasonState
            } else {
                leagueEngine.loadOrCreateDivision(div.id, seasonStartYear, CareerWorldDb.TIER_FIRST)
            }
            val excludeClub = if (isUserDiv && userClubId > 0) userClubId else -1
            leagueMatches += leagueEngine.simulatePastFixtures(
                state = firstState,
                excludeClubId = excludeClub,
                upToEpochDay = epochDay,
                excludeFixtureIds = attendedTodayIds
            )

            val u21State = leagueEngine.loadOrCreateDivision(div.id, seasonStartYear, CareerWorldDb.TIER_U21)
            leagueMatches += leagueEngine.simulatePastFixtures(
                state = u21State,
                excludeClubId = -1,
                upToEpochDay = epochDay,
                excludeFixtureIds = attendedTodayIds
            )

            val u18State = leagueEngine.loadOrCreateDivision(div.id, seasonStartYear, CareerWorldDb.TIER_U18)
            leagueMatches += leagueEngine.simulatePastFixtures(
                state = u18State,
                excludeClubId = -1,
                upToEpochDay = epochDay,
                excludeFixtureIds = attendedTodayIds
            )
        }

        val activeNations = career?.activeNationCodes(userDivisionId).orEmpty().ifEmpty {
            val fallbackNat = WorldCatalog.divisionById(userDivisionId)?.nationCode ?: "ENG"
            setOf(fallbackNat)
        }

        val contRules = CupEngine.loadContinentalRules(context)
        val simulatedContCups = HashSet<String>()
        var cupMatches = 0

        for (natCode in activeNations) {
            for (tier in listOf(CareerWorldDb.TIER_FIRST, CareerWorldDb.TIER_U21, CareerWorldDb.TIER_U18)) {
                val domCup = cupEngine.loadOrCreateDomesticCup(natCode, seasonStartYear, tier)
                cupMatches += cupEngine.simulatePastCupMatches(
                    state = domCup,
                    upToEpochDay = epochDay,
                    excludeFixtureIds = attendedTodayIds
                )
            }

            val confed = CupEngine.confedForNationRegion(WorldCatalog.nationByCode(natCode).regionVi)
            val topContId = contRules
                .firstOrNull { it.confed.equals(confed, ignoreCase = true) && it.tier == 1 }?.id
                ?: "uefa_ucl"
            if (simulatedContCups.add(topContId)) {
                for (tier in listOf(CareerWorldDb.TIER_FIRST, CareerWorldDb.TIER_U21, CareerWorldDb.TIER_U18)) {
                    val contCup = cupEngine.loadOrCreateContinentalCup(topContId, seasonStartYear, tier)
                    cupMatches += cupEngine.simulatePastCupMatches(
                        state = contCup,
                        upToEpochDay = epochDay,
                        excludeFixtureIds = attendedTodayIds
                    )
                }
            }
        }

        val elapsed = if (perfEnabled) {
            val dt = SystemClock.elapsedRealtime() - t0
            AppLogger.metric(
                "PERF",
                "world_daily_sim",
                "divs=${activeDivisions.size} nations=${activeNations.size} leagueMatches=$leagueMatches cupMatches=$cupMatches elapsed=${dt}ms"
            )
            dt
        } else {
            0L
        }
        return WorldDailySimStats(
            divisionsSimulated = activeDivisions.size,
            nationsSimulated = activeNations.size,
            leagueMatchesSimulated = leagueMatches,
            cupMatchesSimulated = cupMatches,
            elapsedMs = elapsed
        )
    }
}
