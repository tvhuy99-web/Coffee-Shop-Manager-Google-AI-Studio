package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.engine.BatchMatchOutcome
import com.fma11y.football.engine.BatchMatchRequest
import com.fma11y.football.engine.RustBatchSimulator
import com.fma11y.football.model.LeagueFixture
import com.fma11y.football.model.LeaguePlayerStat
import com.fma11y.football.model.LeagueRulesSummary
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.LeagueStandingRow
import com.fma11y.football.model.LeagueTableMode
import com.fma11y.football.model.PlayerSeasonStatRow
import com.fma11y.football.model.SavedMatchReport
import org.json.JSONObject
import java.util.Locale
import kotlin.math.exp
import kotlin.math.max
import kotlin.random.Random

class LeagueEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_league_$safeId", Context.MODE_PRIVATE)
    private val strengthCache = HashMap<String, Double>()
    private var localStrengthCacheEpoch = strengthCacheEpoch

    companion object {
        @Volatile
        private var strengthCacheEpoch: Long = 0L

        fun invalidateStrengthCache() {
            strengthCacheEpoch++
        }
    }

    private fun prefKey(divisionId: String, seasonYear: Int, squadTier: String = CareerWorldDb.TIER_FIRST): String {
        return if (squadTier == CareerWorldDb.TIER_FIRST) "div_${divisionId}_$seasonYear"
        else "div_${divisionId}_${squadTier}_$seasonYear"
    }

    fun loadOrCreateDivision(
        divisionId: String,
        seasonYear: Int,
        squadTier: String = CareerWorldDb.TIER_FIRST
    ): LeagueSeasonState {
        val cleanTier = when (squadTier) {
            CareerWorldDb.TIER_U21 -> CareerWorldDb.TIER_U21
            CareerWorldDb.TIER_U18 -> CareerWorldDb.TIER_U18
            else -> CareerWorldDb.TIER_FIRST
        }
        val raw = prefs.getString(prefKey(divisionId, seasonYear, cleanTier), null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { LeagueSeasonState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null && parsed.fixtures.isNotEmpty()) return parsed
        }
        val created = generateDivisionSeason(divisionId, seasonYear, cleanTier)
        saveDivision(created)
        return created
    }

    fun saveDivision(state: LeagueSeasonState) {
        prefs.edit().putString(prefKey(state.divisionId, state.seasonYear, state.squadTier), state.toJson().toString()).apply()
    }

    private fun generateDivisionSeason(divisionId: String, seasonYear: Int, squadTier: String): LeagueSeasonState {
        WorldCatalog.ensureLoaded(context)
        val div = WorldCatalog.divisionById(divisionId)
        val baseDivName = div?.nameVi ?: "Giải Vô địch Quốc gia"
        val divName = when (squadTier) {
            CareerWorldDb.TIER_U21 -> "$baseDivName (U21)"
            CareerWorldDb.TIER_U18 -> "$baseDivName (U18)"
            else -> baseDivName
        }
        val clubs = WorldCatalog.clubsForDivision(divisionId)
        val clubPairs = clubs.mapNotNull { c ->
            val id = c.id.removePrefix("c_").toIntOrNull()
            if (id != null && id > 0) id to c.name else null
        }

        val rules = CalendarDataRepository.getLeagueRules(
            context,
            divisionId,
            divName,
            div?.tier ?: 1,
            clubPairs.size
        )
        val legs = rules.legs.coerceIn(1, 4)

        val rng = Random(divisionId.hashCode().toLong() * 1009L + squadTier.hashCode().toLong() * 53L + seasonYear.toLong() * 31L)
        val shuffled = clubPairs.shuffled(rng).toMutableList()
        val hasBye = shuffled.size % 2 != 0
        if (hasBye) shuffled.add(-1 to "BYE")

        val n = shuffled.size
        val halfRounds = (n - 1).coerceAtLeast(1)
        val totalRounds = halfRounds * legs
        val dayOffset = when (squadTier) { CareerWorldDb.TIER_U21 -> -1; CareerWorldDb.TIER_U18 -> 1; else -> 0 }
        val roundDates = CalendarDataRepository.getRoundEpochDays(context, baseDivName, seasonYear, totalRounds).map { it + dayOffset }

        val fixtures = mutableListOf<LeagueFixture>()
        val rotating = shuffled.toMutableList()
        val firstLegRounds = mutableListOf<List<Pair<Pair<Int, String>, Pair<Int, String>>>>()

        for (r in 0 until halfRounds) {
            val roundMatches = mutableListOf<Pair<Pair<Int, String>, Pair<Int, String>>>()
            for (i in 0 until n / 2) {
                val t1 = rotating[i]
                val t2 = rotating[n - 1 - i]
                if (t1.first <= 0 || t2.first <= 0) continue
                val flip = if (i == 0) (r % 2 == 1) else ((r + i) % 2 == 0)
                if (flip) roundMatches.add(t2 to t1) else roundMatches.add(t1 to t2)
            }
            firstLegRounds.add(roundMatches)
            if (n > 2) {
                val last = rotating.removeAt(n - 1)
                rotating.add(1, last)
            }
        }

        var seq = 1
        for (legIdx in 0 until legs) {
            val swapHomeAway = legIdx % 2 == 1
            for (r in 0 until halfRounds) {
                val roundNum = legIdx * halfRounds + r + 1
                val epoch = roundDates.getOrElse(roundNum - 1) {
                    NewsStore.toEpochDay(seasonYear, 8, 15) + (roundNum - 1) * 7
                }
                val label = CalendarDataRepository.epochDayToDateLabelVi(epoch)
                firstLegRounds[r].forEach { (h, a) ->
                    val home = if (swapHomeAway) a else h
                    val away = if (swapHomeAway) h else a
                    fixtures.add(
                        LeagueFixture(
                            id = "${divisionId}_${seasonYear}_${seq++}",
                            divisionId = divisionId,
                            round = roundNum,
                            epochDay = epoch,
                            dateLabelVi = label,
                            homeClubId = home.first,
                            awayClubId = away.first,
                            homeName = home.second,
                            awayName = away.second,
                            matchSeed = rng.nextLong() and 0x7FFF_FFFF_FFFF_FFFFL
                        )
                    )
                }
            }
        }

        val realClubIds = clubPairs.map { it.first }
        AppLogger.event(
            "LEAGUE",
            "generated_season",
            "div" to divName,
            "year" to seasonYear,
            "clubs" to realClubIds.size,
            "legs" to legs,
            "fixtures" to fixtures.size
        )
        return LeagueSeasonState(
            divisionId = divisionId,
            divisionName = divName,
            seasonYear = seasonYear,
            totalRounds = totalRounds,
            clubIds = realClubIds,
            fixtures = fixtures,
            squadTier = squadTier
        )
    }

    fun getNextFixtureForClub(state: LeagueSeasonState, clubId: Int): LeagueFixture? {
        return state.fixtures
            .filter { !it.played && (it.homeClubId == clubId || it.awayClubId == clubId) }
            .minByOrNull { it.epochDay }
    }

    fun getMatchdayFixture(state: LeagueSeasonState, clubId: Int, currentEpochDay: Int): LeagueFixture? {
        return state.fixtures
            .filter { !it.played && it.epochDay <= currentEpochDay && (it.homeClubId == clubId || it.awayClubId == clubId) }
            .minByOrNull { it.epochDay }
    }

    fun recordUserMatchAndSimulateRound(
        state: LeagueSeasonState,
        userClubId: Int,
        report: SavedMatchReport
    ): Boolean {
        if (report.matchId.isBlank()) return false
        if (report.isInternational || report.squadTier != CareerWorldDb.TIER_FIRST) return false
        if (state.fixtures.any { it.matchId == report.matchId }) return false

        val target = (if (report.fixtureId.isNotBlank()) {
            state.fixtures.firstOrNull { !it.played && it.id == report.fixtureId }
        } else null) ?: state.fixtures.firstOrNull {
            !it.played && it.homeClubId == report.homeClubId && it.awayClubId == report.awayClubId
        } ?: return false

        target.played = true
        target.homeGoals = report.homeGoals
        target.awayGoals = report.awayGoals
        target.homeXg = if (report.homeXg >= 0.0) report.homeXg else estimateXgFromGoals(report.homeGoals, Random(report.playedAtMillis))
        target.awayXg = if (report.awayXg >= 0.0) report.awayXg else estimateXgFromGoals(report.awayGoals, Random(report.playedAtMillis xor 0x33L))
        target.matchId = report.matchId

        if (report.scorersHome.isNotEmpty() || report.scorersAway.isNotEmpty()) {
            target.scorersHome.clear()
            target.scorersHome.addAll(report.scorersHome)
            target.scorersAway.clear()
            target.scorersAway.addAll(report.scorersAway)
        } else {
            creditMatchStats(state, target, Random(report.playedAtMillis))
        }

        val sameRoundOthers = state.fixtures.filter { !it.played && it.round == target.round }
        simulateFixturesBatch(state, sameRoundOthers)
        saveDivision(state)
        AppLogger.event("LEAGUE", "round_recorded", "round" to target.round, "score" to "${target.homeGoals}-${target.awayGoals}", "simOthers" to sameRoundOthers.size)
        return true
    }

    fun simulatePastFixtures(
        state: LeagueSeasonState,
        excludeClubId: Int,
        upToEpochDay: Int,
        excludeFixtureIds: Set<String> = emptySet()
    ): Int {
        val pending = state.fixtures.filter { fx ->
            !fx.played &&
                fx.epochDay <= upToEpochDay &&
                fx.homeClubId != excludeClubId &&
                fx.awayClubId != excludeClubId &&
                fx.id !in excludeFixtureIds
        }
        if (pending.isEmpty()) return 0
        simulateFixturesBatch(state, pending)
        saveDivision(state)
        return pending.size
    }

    fun recordSpectatorMatchResult(
        state: LeagueSeasonState,
        fixtureId: String,
        homeGoals: Int,
        awayGoals: Int,
        homeXg: Double,
        awayXg: Double,
        scorersHome: List<String>,
        scorersAway: List<String>,
        matchSeed: Long
    ): Boolean {
        val fx = state.fixtures.firstOrNull { it.id == fixtureId } ?: return false
        if (fx.played) return false
        fx.played = true
        fx.homeGoals = homeGoals
        fx.awayGoals = awayGoals
        fx.homeXg = homeXg
        fx.awayXg = awayXg
        if (matchSeed > 0L) fx.matchSeed = matchSeed
        fx.scorersHome.clear()
        fx.scorersHome.addAll(scorersHome)
        fx.scorersAway.clear()
        fx.scorersAway.addAll(scorersAway)
        saveDivision(state)
        return true
    }

    fun finishRemainingFixtures(state: LeagueSeasonState): Int {
        val pending = state.fixtures.filter { !it.played }
        if (pending.isEmpty()) return 0
        simulateFixturesBatch(state, pending)
        saveDivision(state)
        return pending.size
    }

    private fun simulateFixturesBatch(state: LeagueSeasonState, pending: List<LeagueFixture>) {
        if (pending.isEmpty()) return
        val reqs = pending.map { fx ->
            if (fx.matchSeed == 0L) {
                fx.matchSeed = (fx.id.hashCode().toLong() * 7919L + fx.epochDay.toLong()) and 0x7FFF_FFFF_FFFF_FFFFL
            }
            BatchMatchRequest(
                id = fx.id,
                homeClubId = fx.homeClubId,
                homeName = fx.homeName,
                awayClubId = fx.awayClubId,
                awayName = fx.awayName,
                squadTier = state.squadTier,
                knockoutRules = false,
                seed = fx.matchSeed
            )
        }
        val outcomes = RustBatchSimulator.simulateBatch(context, reqs)
        for (fx in pending) {
            val out = outcomes[fx.id]
            if (out != null) {
                applyRustOutcomeToFixture(state, fx, out)
            } else {
                simulateFixture(state, fx)
            }
        }
    }

    private fun applyRustOutcomeToFixture(state: LeagueSeasonState, fx: LeagueFixture, out: BatchMatchOutcome) {
        fx.played = true
        fx.homeGoals = out.homeGoals
        fx.awayGoals = out.awayGoals
        fx.homeXg = out.homeXg
        fx.awayXg = out.awayXg
        fx.scorersHome.clear()
        fx.scorersHome.addAll(out.scorersHome)
        fx.scorersAway.clear()
        fx.scorersAway.addAll(out.scorersAway)

        if (out.players.isEmpty()) {
            creditMatchStats(state, fx, Random(fx.matchSeed))
            return
        }
        val motmId = out.players.maxByOrNull { it.rating }?.dbPlayerId ?: -1
        val dbRows = ArrayList<PlayerSeasonStatRow>(out.players.size)
        for (po in out.players) {
            val cId = if (po.isHome) fx.homeClubId else fx.awayClubId
            val cName = if (po.isHome) fx.homeName else fx.awayName
            val st = state.playerStats.getOrPut(po.dbPlayerId) {
                LeaguePlayerStat(po.dbPlayerId, po.displayName, cId, cName)
            }
            st.appearances++
            st.goals += po.goals
            st.assists += po.assists
            st.yellowCards += po.yellowCards
            st.redCards += po.redCards
            st.ratingSum += po.rating
            val keptCleanSheet = if (po.isHome) out.awayGoals == 0 else out.homeGoals == 0
            val cs = if (po.isGk && keptCleanSheet) 1 else 0
            if (cs > 0) {
                st.cleanSheets++
            }
            if (state.squadTier == CareerWorldDb.TIER_FIRST && careerId.isNotBlank() && po.dbPlayerId > 0) {
                dbRows.add(
                    PlayerSeasonStatRow(
                        personId = po.dbPlayerId,
                        seasonYear = state.seasonYear,
                        clubId = cId,
                        clubName = cName,
                        apps = 1,
                        goals = po.goals,
                        assists = po.assists,
                        yellowCards = po.yellowCards,
                        redCards = po.redCards,
                        cleanSheets = cs,
                        motm = if (po.dbPlayerId == motmId) 1 else 0,
                        ratingSum = po.rating
                    )
                )
            }
        }
        if (dbRows.isNotEmpty() && careerId.isNotBlank()) {
            CareerWorldDb.recordPlayerMatchStatsBatch(context, careerId, dbRows)
        }
        if (careerId.isNotBlank() && out.players.isNotEmpty()) {
            val medEntries = ArrayList<Triple<Int, Int, Int>>(out.players.size)
            val devEntries = ArrayList<Triple<Int, Int, Double>>(out.players.size)
            for (po in out.players) {
                if (po.dbPlayerId <= 0) continue
                val cId = if (po.isHome) fx.homeClubId else fx.awayClubId
                medEntries.add(Triple(po.dbPlayerId, cId, 82))
                devEntries.add(Triple(po.dbPlayerId, 82, po.rating))
            }
            if (medEntries.isNotEmpty()) {
                MedicalEngine(context, careerId).applyPostMatchLoadBatch(medEntries, fx.epochDay)
                TrainingDevelopmentEngine(context, careerId).recordMatchParticipationBatch(devEntries)
            }
            if (state.squadTier == CareerWorldDb.TIER_FIRST) {
                val pState = PlayerStateStore(context, careerId)
                val playedIds = out.players.mapNotNull { it.dbPlayerId.takeIf { id -> id > 0 } }.toHashSet()
                val suspendedIds = pState.getAllSuspendedPlayerIds()
                if (suspendedIds.isNotEmpty()) {
                    for (cid in listOf(fx.homeClubId, fx.awayClubId)) {
                        val squad = PlayerDatabase.getSquadForClubByTier(context, cid, CareerWorldDb.TIER_FIRST)
                        for (sp in squad) {
                            if (sp.id in suspendedIds && sp.id !in playedIds) {
                                pState.decrementSuspensionMatch(sp.id)
                            }
                        }
                    }
                }
                for (po in out.players) {
                    if (po.dbPlayerId > 0 && po.redCards > 0) {
                        pState.addSuspensionMatches(po.dbPlayerId, 1)
                    }
                }
            }
        }
    }

    private fun simulateFixture(state: LeagueSeasonState, fx: LeagueFixture) {
        val rng = Random(fx.id.hashCode().toLong() * 7919L + fx.epochDay.toLong())
        val hStr = clubStrength(fx.homeClubId, state.squadTier)
        val aStr = clubStrength(fx.awayClubId, state.squadTier)
        val diff = (hStr - aStr) / 35.0
        val lambdaH = (1.42 + diff * 0.55).coerceIn(0.45, 3.1)
        val lambdaA = (1.08 - diff * 0.45).coerceIn(0.35, 2.7)

        val hGoals = samplePoisson(lambdaH, rng).coerceIn(0, 7)
        val aGoals = samplePoisson(lambdaA, rng).coerceIn(0, 7)
        val hXg = ((lambdaH * 0.65 + hGoals * 0.35 + (rng.nextDouble() - 0.5) * 0.35)).coerceIn(0.15, 4.5)
        val aXg = ((lambdaA * 0.65 + aGoals * 0.35 + (rng.nextDouble() - 0.5) * 0.35)).coerceIn(0.15, 4.5)

        fx.played = true
        fx.homeGoals = hGoals
        fx.awayGoals = aGoals
        fx.homeXg = Math.round(hXg * 100.0) / 100.0
        fx.awayXg = Math.round(aXg * 100.0) / 100.0
        creditMatchStats(state, fx, rng)
    }

    private fun creditMatchStats(state: LeagueSeasonState, fx: LeagueFixture, rng: Random) {
        creditSideStats(state, fx.homeClubId, fx.homeName, fx.homeGoals, fx.awayGoals == 0, fx.scorersHome, rng)
        creditSideStats(state, fx.awayClubId, fx.awayName, fx.awayGoals, fx.homeGoals == 0, fx.scorersAway, rng)
    }

    private fun creditSideStats(
        state: LeagueSeasonState,
        clubId: Int,
        clubName: String,
        goals: Int,
        cleanSheet: Boolean,
        scorersOut: MutableList<String>,
        rng: Random
    ) {
        val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, state.squadTier)
        if (squad.isEmpty()) return
        val lineup = squad.take(11)
        lineup.forEach { p ->
            val st = state.playerStats.getOrPut(p.id) {
                LeaguePlayerStat(p.id, p.displayName, clubId, clubName)
            }
            st.appearances++
            val baseRate = 6.3 + (p.ca / 200.0) * 0.8 + (rng.nextDouble() - 0.45) * 1.1
            st.ratingSum += baseRate.coerceIn(5.2, 9.4)
            if (rng.nextInt(100) < 12) st.yellowCards++
            else if (rng.nextInt(100) < 1) st.redCards++
        }

        if (cleanSheet) {
            val gk = lineup.firstOrNull { it.positionLabelVi.contains("Thủ môn", ignoreCase = true) } ?: lineup.first()
            state.playerStats[gk.id]?.let { it.cleanSheets++ }
        }

        val attackers = lineup.filter {
            !it.positionLabelVi.contains("Thủ môn", ignoreCase = true)
        }.ifEmpty { lineup }

        scorersOut.clear()
        for (g in 0 until goals) {
            val scorer = pickWeightedAttacker(attackers, rng)
            val minute = rng.nextInt(2, 91)
            scorersOut.add("${scorer.displayName} ($minute')")
            state.playerStats[scorer.id]?.let {
                it.goals++
                it.ratingSum += 0.65
            }
            if (attackers.size > 1 && rng.nextInt(100) < 75) {
                val assister = attackers.filter { it.id != scorer.id }.let { it[rng.nextInt(it.size)] }
                state.playerStats[assister.id]?.let {
                    it.assists++
                    it.ratingSum += 0.35
                }
            }
        }
    }

    private fun pickWeightedAttacker(pool: List<com.fma11y.football.model.PlayerSummary>, rng: Random): com.fma11y.football.model.PlayerSummary {
        var totalW = 0
        val weights = pool.map { p ->
            val pos = p.positionLabelVi
            val w = when {
                pos.contains("Tiền đạo", ignoreCase = true) -> 42
                pos.contains("tấn công", ignoreCase = true) || pos.contains("cánh", ignoreCase = true) -> 24
                pos.contains("Tiền vệ", ignoreCase = true) -> 14
                else -> 5
            }
            totalW += w
            w
        }
        var roll = rng.nextInt(max(1, totalW))
        for (i in pool.indices) {
            roll -= weights[i]
            if (roll < 0) return pool[i]
        }
        return pool.first()
    }

    private fun clubStrength(clubId: Int, squadTier: String): Double {
        val key = "${clubId}_$squadTier"
        if (localStrengthCacheEpoch != strengthCacheEpoch) {
            strengthCache.clear()
            localStrengthCacheEpoch = strengthCacheEpoch
        }
        strengthCache[key]?.let { return it }
        val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, squadTier)
        val avg = if (squad.isNotEmpty()) {
            squad.take(14).map { it.ca }.average()
        } else {
            105.0
        }
        strengthCache[key] = avg
        return avg
    }

    private fun samplePoisson(lambda: Double, rng: Random): Int {
        val l = exp(-lambda)
        var k = 0
        var p = 1.0
        do {
            k++
            p *= rng.nextDouble()
        } while (p > l && k < 10)
        return k - 1
    }

    private fun estimateXgFromGoals(goals: Int, rng: Random): Double {
        val raw = (goals * 0.72 + 0.45 + (rng.nextDouble() - 0.4) * 0.55).coerceIn(0.15, 4.8)
        return Math.round(raw * 100.0) / 100.0
    }

    private data class MutableRow(
        val clubId: Int,
        val clubName: String,
        var p: Int = 0,
        var w: Int = 0,
        var d: Int = 0,
        var l: Int = 0,
        var gf: Int = 0,
        var ga: Int = 0,
        var xgF: Double = 0.0,
        var xgA: Double = 0.0,
        var xPts: Double = 0.0,
        val form: MutableList<String> = mutableListOf(),
        var hp: Int = 0,
        var hw: Int = 0,
        var hd: Int = 0,
        var hl: Int = 0,
        var hgf: Int = 0,
        var hga: Int = 0,
        var ap: Int = 0,
        var aw: Int = 0,
        var ad: Int = 0,
        var al: Int = 0,
        var agf: Int = 0,
        var aga: Int = 0
    ) {
        val pts: Int get() = w * 3 + d
        val gd: Int get() = gf - ga
    }

    fun computeStandings(
        state: LeagueSeasonState,
        rules: LeagueRulesSummary,
        mode: LeagueTableMode = LeagueTableMode.OVERALL,
        liveOverride: Triple<Int, Int, Pair<Int, Int>>? = null
    ): List<LeagueStandingRow> {
        WorldCatalog.ensureLoaded(context)
        val map = LinkedHashMap<Int, MutableRow>()
        state.clubIds.forEach { cid ->
            map[cid] = MutableRow(cid, WorldCatalog.clubNameByIntId(cid))
        }

        val playedFixtures = state.fixtures.filter { it.played }.sortedBy { it.epochDay }.toMutableList()
        if (liveOverride != null) {
            val (hId, aId, score) = liveOverride
            playedFixtures.add(
                LeagueFixture(
                    id = "live_virtual",
                    divisionId = state.divisionId,
                    round = 999,
                    epochDay = Int.MAX_VALUE,
                    dateLabelVi = "Trực tiếp",
                    homeClubId = hId,
                    awayClubId = aId,
                    homeName = WorldCatalog.clubNameByIntId(hId),
                    awayName = WorldCatalog.clubNameByIntId(aId),
                    played = true,
                    homeGoals = score.first,
                    awayGoals = score.second,
                    homeXg = score.first.toDouble(),
                    awayXg = score.second.toDouble()
                )
            )
        }

        val h2hPts = HashMap<Pair<Int, Int>, Int>()
        val h2hGd = HashMap<Pair<Int, Int>, Int>()

        val perClubRecent = HashMap<Int, MutableList<LeagueFixture>>()
        playedFixtures.forEach { fx ->
            perClubRecent.getOrPut(fx.homeClubId) { mutableListOf() }.add(fx)
            perClubRecent.getOrPut(fx.awayClubId) { mutableListOf() }.add(fx)
        }

        playedFixtures.forEach { fx ->
            val hr = map.getOrPut(fx.homeClubId) { MutableRow(fx.homeClubId, fx.homeName) }
            val ar = map.getOrPut(fx.awayClubId) { MutableRow(fx.awayClubId, fx.awayName) }

            hr.p++; hr.hp++; hr.gf += fx.homeGoals; hr.ga += fx.awayGoals; hr.hgf += fx.homeGoals; hr.hga += fx.awayGoals
            ar.p++; ar.ap++; ar.gf += fx.awayGoals; ar.ga += fx.homeGoals; ar.agf += fx.awayGoals; ar.aga += fx.homeGoals
            hr.xgF += fx.homeXg; hr.xgA += fx.awayXg
            ar.xgF += fx.awayXg; ar.xgA += fx.homeXg

            val xgDiff = fx.homeXg - fx.awayXg
            val pHomeWin = 1.0 / (1.0 + exp(-xgDiff * 1.45))
            val pDraw = 0.26 * exp(-(xgDiff * xgDiff) * 0.9)
            val pHome = (pHomeWin * (1.0 - pDraw)).coerceIn(0.05, 0.92)
            val pAway = (1.0 - pHome - pDraw).coerceIn(0.05, 0.92)
            hr.xPts += pHome * 3.0 + pDraw
            ar.xPts += pAway * 3.0 + pDraw

            when {
                fx.homeGoals > fx.awayGoals -> {
                    hr.w++; hr.hw++; hr.form.add("T")
                    ar.l++; ar.al++; ar.form.add("B")
                    h2hPts[fx.homeClubId to fx.awayClubId] = (h2hPts[fx.homeClubId to fx.awayClubId] ?: 0) + 3
                }
                fx.homeGoals < fx.awayGoals -> {
                    ar.w++; ar.aw++; ar.form.add("T")
                    hr.l++; hr.hl++; hr.form.add("B")
                    h2hPts[fx.awayClubId to fx.homeClubId] = (h2hPts[fx.awayClubId to fx.homeClubId] ?: 0) + 3
                }
                else -> {
                    hr.d++; hr.hd++; hr.form.add("H")
                    ar.d++; ar.ad++; ar.form.add("H")
                    h2hPts[fx.homeClubId to fx.awayClubId] = (h2hPts[fx.homeClubId to fx.awayClubId] ?: 0) + 1
                    h2hPts[fx.awayClubId to fx.homeClubId] = (h2hPts[fx.awayClubId to fx.homeClubId] ?: 0) + 1
                }
            }
            h2hGd[fx.homeClubId to fx.awayClubId] = (h2hGd[fx.homeClubId to fx.awayClubId] ?: 0) + (fx.homeGoals - fx.awayGoals)
            h2hGd[fx.awayClubId to fx.homeClubId] = (h2hGd[fx.awayClubId to fx.homeClubId] ?: 0) + (fx.awayGoals - fx.homeGoals)
        }

        val rows = map.values.toMutableList()
        if (mode == LeagueTableMode.FORM_5) {
            rows.forEach { r ->
                val last5 = perClubRecent[r.clubId]?.takeLast(5).orEmpty()
                r.p = 0; r.w = 0; r.d = 0; r.l = 0; r.gf = 0; r.ga = 0
                last5.forEach { fx ->
                    val isH = fx.homeClubId == r.clubId
                    val gFor = if (isH) fx.homeGoals else fx.awayGoals
                    val gAg = if (isH) fx.awayGoals else fx.homeGoals
                    r.p++; r.gf += gFor; r.ga += gAg
                    when {
                        gFor > gAg -> r.w++
                        gFor < gAg -> r.l++
                        else -> r.d++
                    }
                }
            }
        }

        val comparator = Comparator<MutableRow> { a, b ->
            when (mode) {
                LeagueTableMode.HOME -> {
                    val pDiff = (b.hw * 3 + b.hd) - (a.hw * 3 + a.hd)
                    if (pDiff != 0) return@Comparator pDiff
                    val gdDiff = (b.hgf - b.hga) - (a.hgf - a.hga)
                    if (gdDiff != 0) return@Comparator gdDiff
                    b.hgf - a.hgf
                }
                LeagueTableMode.AWAY -> {
                    val pDiff = (b.aw * 3 + b.ad) - (a.aw * 3 + a.ad)
                    if (pDiff != 0) return@Comparator pDiff
                    val gdDiff = (b.agf - b.aga) - (a.agf - a.aga)
                    if (gdDiff != 0) return@Comparator gdDiff
                    b.agf - a.agf
                }
                LeagueTableMode.XG_TABLE -> {
                    val xDiff = b.xPts.compareTo(a.xPts)
                    if (xDiff != 0) return@Comparator xDiff
                    (b.xgF - b.xgA).compareTo(a.xgF - a.xgA)
                }
                else -> {
                    val pDiff = b.pts - a.pts
                    if (pDiff != 0) return@Comparator pDiff
                    if (mode == LeagueTableMode.OVERALL) {
                        for (code in rules.tieBreakerCodes) {
                            val diff = when (code.lowercase(Locale.US)) {
                                "h2h" -> {
                                    val ha = h2hPts[a.clubId to b.clubId] ?: 0
                                    val hb = h2hPts[b.clubId to a.clubId] ?: 0
                                    if (hb != ha) hb - ha else {
                                        val ga = h2hGd[a.clubId to b.clubId] ?: 0
                                        val gb = h2hGd[b.clubId to a.clubId] ?: 0
                                        gb - ga
                                    }
                                }
                                "gd" -> b.gd - a.gd
                                "gf" -> b.gf - a.gf
                                "wins" -> b.w - a.w
                                "away_goals" -> b.agf - a.agf
                                else -> 0
                            }
                            if (diff != 0) return@Comparator diff
                        }
                    }
                    val gdDiff = b.gd - a.gd
                    if (gdDiff != 0) return@Comparator gdDiff
                    val gfDiff = b.gf - a.gf
                    if (gfDiff != 0) return@Comparator gfDiff
                    a.clubName.compareTo(b.clubName, ignoreCase = true)
                }
            }
        }
        rows.sortWith(comparator)

        val total = rows.size
        return rows.mapIndexed { idx, r ->
            val pos = idx + 1
            val zone = resolveZoneTag(pos, total, rules)
            LeagueStandingRow(
                position = pos,
                clubId = r.clubId,
                clubName = r.clubName,
                played = r.p,
                won = r.w,
                drawn = r.d,
                lost = r.l,
                gf = r.gf,
                ga = r.ga,
                pts = r.pts,
                xgFor = Math.round(r.xgF * 10.0) / 10.0,
                xgAgainst = Math.round(r.xgA * 10.0) / 10.0,
                xPts = Math.round(r.xPts * 10.0) / 10.0,
                form = r.form.takeLast(5),
                zoneTag = zone,
                homePlayed = r.hp,
                homeWon = r.hw,
                homeDrawn = r.hd,
                homeLost = r.hl,
                homeGf = r.hgf,
                homeGa = r.hga,
                awayPlayed = r.ap,
                awayWon = r.aw,
                awayDrawn = r.ad,
                awayLost = r.al,
                awayGf = r.agf,
                awayGa = r.aga
            )
        }
    }

    private fun resolveZoneTag(pos: Int, total: Int, rules: LeagueRulesSummary): String {
        if (rules.relegationSpots > 0 && pos > total - rules.relegationSpots) return "Xuống hạng"
        if (rules.relegPlayoffSpots > 0 && pos > total - rules.relegationSpots - rules.relegPlayoffSpots) {
            return "Play-off trụ hạng"
        }
        if (rules.tier == 1) {
            if (pos <= rules.clSpots) return "Cúp C1"
            if (pos <= rules.clSpots + rules.elSpots) return "Cúp C2"
        } else {
            if (pos <= rules.promoSpots) return "Thăng hạng"
            if (pos <= rules.promoSpots + rules.playoffSpots) return "Play-off"
        }
        return ""
    }
}
