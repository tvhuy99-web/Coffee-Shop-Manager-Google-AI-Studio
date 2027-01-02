package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.engine.BatchMatchOutcome
import com.fma11y.football.engine.BatchMatchRequest
import com.fma11y.football.engine.RustBatchSimulator
import com.fma11y.football.model.ContinentalCompRule
import com.fma11y.football.model.CupCompetitionState
import com.fma11y.football.model.CupMatch
import org.json.JSONObject
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.exp
import kotlin.math.max
import kotlin.random.Random

class CupEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_cups_$safeId", Context.MODE_PRIVATE)
    private val strengthCache = HashMap<String, Double>()
    private var localStrengthCacheEpoch = strengthCacheEpoch

    companion object {
        @Volatile
        private var strengthCacheEpoch: Long = 0L

        fun invalidateStrengthCache() {
            strengthCacheEpoch++
        }

        @Volatile
        private var cachedContinentalRules: List<ContinentalCompRule>? = null

        fun loadContinentalRules(context: Context): List<ContinentalCompRule> {
            cachedContinentalRules?.let { return it }
            val list = mutableListOf<ContinentalCompRule>()
            runCatching {
                val txt = context.assets.open("data/2026/continental_rules_2026.json.bin").use { ins ->
                    GZIPInputStream(ins).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val root = JSONObject(txt)
                val arr = root.optJSONArray("clubCompetitions")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        list.add(
                            ContinentalCompRule(
                                id = o.optString("id", ""),
                                confed = o.optString("confed", "UEFA"),
                                nameVi = o.optString("nameVi", "Cúp Châu lục"),
                                tier = o.optInt("tier", 1),
                                format = o.optString("format", "groups_knockout"),
                                teams = o.optInt("teams", 32),
                                prizeChampionGbp = o.optLong("prizeChampionGbp", 10_000_000L)
                            )
                        )
                    }
                }
            }
            cachedContinentalRules = list
            return list
        }

        fun tierSuffixVi(squadTier: String): String = when (squadTier) {
            CareerWorldDb.TIER_U21 -> " U21"
            CareerWorldDb.TIER_U18 -> " U18"
            else -> ""
        }

        const val MIN_CLUBS_FOR_CONTINENTAL_TIER = 2

        fun confedForNationRegion(regionVi: String): String {
            val r = regionVi.trim().lowercase(Locale.US)
            return when {
                r.contains("châu phi") || r.contains("north africa") || r.contains("south africa") || r.contains("africa") -> "CAF"
                r.contains("nam mỹ") || r.contains("brazil") -> "CONMEBOL"
                r.contains("bắc") || r.contains("trung mỹ") || r.contains("caribe") -> "CONCACAF"
                r.contains("châu á") || r.contains("đông nam á") || r.contains("japan") || r.contains("trung đông") -> "AFC"
                r.contains("châu đại dương") -> "OFC"
                r.contains("châu âu") || r.contains("balkan") || r.contains("britain") ||
                    r.contains("france") || r.contains("germany") || r.contains("holland") ||
                    r.contains("italy") || r.contains("nam âu") || r.contains("spain") || r.contains("đông âu") -> "UEFA"
                else -> "UEFA"
            }
        }

        /**
         * Returns all continental club competitions (Tier 1, 2, 3...) available in data for a confederation.
         * Runs every confederation normally (UEFA, AFC, CAF, CONMEBOL, CONCACAF, OFC) as long as
         * there are at least 2 clubs in data to form a bracket.
         */
        fun eligibleContinentalRulesForConfed(
            context: Context,
            confed: String
        ): List<ContinentalCompRule> {
            WorldCatalog.ensureLoaded(context)
            val confedNations = WorldCatalog.nations.filter {
                confedForNationRegion(it.regionVi).equals(confed, ignoreCase = true)
            }
            val topTierDivs = confedNations.flatMap { n ->
                WorldCatalog.divisionsForNation(n.code, includeExtra = false).filter { it.tier == 1 }
            }
            val totalEligibleClubs = topTierDivs
                .flatMap { d -> WorldCatalog.clubsForDivision(d.id).take(4) }
                .distinctBy { it.id }
                .size
            if (totalEligibleClubs < MIN_CLUBS_FOR_CONTINENTAL_TIER) return emptyList()

            return loadContinentalRules(context)
                .filter { it.confed.equals(confed, ignoreCase = true) }
                .sortedBy { it.tier }
                .filter { rule ->
                    val offsetStart = when (rule.tier) {
                        1 -> 0
                        2 -> 16
                        else -> 28
                    }
                    rule.tier == 1 || (totalEligibleClubs - offsetStart) >= MIN_CLUBS_FOR_CONTINENTAL_TIER
                }
        }
    }

    private fun prefKey(compId: String, squadTier: String, seasonYear: Int): String {
        return "cup_${compId}_${squadTier}_$seasonYear"
    }

    fun loadOrCreateDomesticCup(nationCode: String, seasonYear: Int, squadTier: String = CareerWorldDb.TIER_FIRST): CupCompetitionState {
        val cleanCode = nationCode.uppercase(Locale.US).ifBlank { "ENG" }
        val compId = "dom_cup_$cleanCode"
        val raw = prefs.getString(prefKey(compId, squadTier, seasonYear), null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { CupCompetitionState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null && parsed.matches.isNotEmpty()) return parsed
        }
        val created = generateDomesticCup(cleanCode, seasonYear, squadTier)
        saveCup(created)
        return created
    }

    fun loadOrCreateContinentalCup(ruleId: String, seasonYear: Int, squadTier: String = CareerWorldDb.TIER_FIRST): CupCompetitionState {
        val raw = prefs.getString(prefKey(ruleId, squadTier, seasonYear), null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { CupCompetitionState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null && parsed.matches.isNotEmpty()) return parsed
        }
        val created = generateContinentalCup(ruleId, seasonYear, squadTier)
        saveCup(created)
        return created
    }

    fun saveCup(state: CupCompetitionState) {
        prefs.edit().putString(prefKey(state.compId, state.squadTier, state.seasonYear), state.toJson().toString()).apply()
    }

    private fun generateDomesticCup(nationCode: String, seasonYear: Int, squadTier: String): CupCompetitionState {
        WorldCatalog.ensureLoaded(context)
        val nation = WorldCatalog.nationByCode(nationCode)
        val divs = WorldCatalog.divisionsForNation(nationCode, includeExtra = true)
        val clubs = divs.flatMap { WorldCatalog.clubsForDivision(it.id) }
            .mapNotNull { c ->
                val id = c.id.removePrefix("c_").toIntOrNull()
                if (id != null && id > 0) id to c.name else null
            }
            .distinctBy { it.first }

        val targetSize = nearestPowerOfTwo(clubs.size.coerceAtMost(64))
        val rng = Random(nationCode.hashCode().toLong() * 313L + squadTier.hashCode().toLong() * 17L + seasonYear.toLong())
        val selected = clubs.take(targetSize).shuffled(rng)

        val dayOffset = when (squadTier) {
            CareerWorldDb.TIER_U21 -> -1
            CareerWorldDb.TIER_U18 -> 1
            else -> 0
        }
        val startEpoch = NewsStore.toEpochDay(seasonYear, 10, 21) + dayOffset
        val matches = buildInitialKnockoutRound(
            compPrefix = "dom_${nationCode}_$squadTier",
            seasonYear = seasonYear,
            participants = selected,
            roundIndex = 0,
            epochDay = startEpoch,
            rng = rng
        )
        val suffix = tierSuffixVi(squadTier)
        val cupName = "Cúp Quốc gia ${nation.nameVi}$suffix"
        val formatVi = "Loại trực tiếp ${selected.size} đội • Cùng bộ quy tắc Cúp Quốc gia (${nation.nameVi}) • Hòa 90 phút đá luân lưu"
        return CupCompetitionState(
            compId = "dom_cup_$nationCode",
            nameVi = cupName,
            isContinental = false,
            squadTier = squadTier,
            seasonYear = seasonYear,
            formatSummaryVi = formatVi,
            prizeChampionGbp = if (squadTier == CareerWorldDb.TIER_FIRST) 2_000_000L else 150_000L,
            participantIds = selected.map { it.first },
            matches = matches
        )
    }

    private fun generateContinentalCup(ruleId: String, seasonYear: Int, squadTier: String): CupCompetitionState {
        WorldCatalog.ensureLoaded(context)
        val allRules = loadContinentalRules(context)
        val rule = allRules.firstOrNull { it.id == ruleId }
            ?: allRules.firstOrNull()
            ?: ContinentalCompRule("uefa_ucl", "UEFA", "UEFA Champions League", 1, "swiss_league", 32, 85_000_000L)

        val confedNations = WorldCatalog.nations.filter {
            confedForNationRegion(it.regionVi).equals(rule.confed, ignoreCase = true)
        }
        val topTierDivs = confedNations.flatMap { n ->
            WorldCatalog.divisionsForNation(n.code, includeExtra = false).filter { it.tier == 1 }
        }
        val allClubs = topTierDivs.flatMap { d ->
            WorldCatalog.clubsForDivision(d.id).take(if (rule.tier == 1) 4 else 3)
        }.mapNotNull { c ->
            val id = c.id.removePrefix("c_").toIntOrNull()
            if (id != null && id > 0) Triple(id, c.name, c.transferBudgetGbpMillions) else null
        }.distinctBy { it.first }
            .sortedByDescending { it.third }

        val offsetStart = when (rule.tier) {
            1 -> 0
            2 -> 16
            else -> 28
        }
        val slice = if (allClubs.size > offsetStart + 8) allClubs.drop(offsetStart) else allClubs
        val targetSize = nearestPowerOfTwo(slice.size.coerceAtMost(32))
        val rng = Random(rule.id.hashCode().toLong() * 521L + squadTier.hashCode().toLong() * 29L + seasonYear.toLong())
        val selected = slice.take(targetSize).map { it.first to it.second }.shuffled(rng)

        val dayOffset = when (squadTier) {
            CareerWorldDb.TIER_U21 -> -1
            CareerWorldDb.TIER_U18 -> 1
            else -> 0
        }
        val startEpoch = NewsStore.toEpochDay(seasonYear, 9, 16) + dayOffset
        val matches = buildInitialKnockoutRound(
            compPrefix = "${rule.id}_$squadTier",
            seasonYear = seasonYear,
            participants = selected,
            roundIndex = 0,
            epochDay = startEpoch,
            rng = rng
        )
        val suffix = tierSuffixVi(squadTier)
        val formatName = "Loại trực tiếp ${selected.size} đội đại diện ${rule.confed}"
        val prize = if (squadTier == CareerWorldDb.TIER_FIRST) rule.prizeChampionGbp else (rule.prizeChampionGbp / 25L).coerceAtLeast(100_000L)
        return CupCompetitionState(
            compId = rule.id,
            nameVi = "${rule.nameVi}$suffix",
            isContinental = true,
            squadTier = squadTier,
            seasonYear = seasonYear,
            formatSummaryVi = "$formatName • Vòng knock-out trực tiếp • Hòa 90 phút đá luân lưu",
            prizeChampionGbp = prize,
            participantIds = selected.map { it.first },
            matches = matches
        )
    }

    private fun buildInitialKnockoutRound(
        compPrefix: String,
        seasonYear: Int,
        participants: List<Pair<Int, String>>,
        roundIndex: Int,
        epochDay: Int,
        rng: Random
    ): MutableList<CupMatch> {
        val out = mutableListOf<CupMatch>()
        if (participants.size < 2) return out
        val roundName = knockoutRoundNameVi(participants.size)
        val dateLabel = CalendarDataRepository.epochDayToDateLabelVi(epochDay)
        var i = 0
        var seq = 1
        while (i + 1 < participants.size) {
            val h = participants[i]
            val a = participants[i + 1]
            val id = "${compPrefix}_${seasonYear}_r${roundIndex}_${seq++}"
            out.add(
                CupMatch(
                    id = id,
                    roundIndex = roundIndex,
                    roundNameVi = roundName,
                    epochDay = epochDay,
                    dateLabelVi = dateLabel,
                    homeClubId = h.first,
                    awayClubId = a.first,
                    homeName = h.second,
                    awayName = a.second,
                    matchSeed = rng.nextLong() and 0x7FFF_FFFF_FFFF_FFFFL
                )
            )
            i += 2
        }
        return out
    }

    fun simulatePastCupMatches(
        state: CupCompetitionState,
        upToEpochDay: Int,
        excludeFixtureIds: Set<String> = emptySet()
    ): Int {
        var totalSim = 0
        var keepGoing = true
        while (keepGoing) {
            keepGoing = false
            val maxRound = state.matches.maxOfOrNull { it.roundIndex } ?: break
            val currentRoundMatches = state.matches.filter { it.roundIndex == maxRound }
            val pending = currentRoundMatches.filter { !it.played && it.epochDay <= upToEpochDay && it.id !in excludeFixtureIds }
            val roundSim = pending.size
            if (pending.isNotEmpty()) {
                simulateCupMatchesBatch(state, pending)
                totalSim += roundSim
            }
            if (currentRoundMatches.isNotEmpty() && currentRoundMatches.all { it.played }) {
                if (advanceToNextRoundIfReady(state, maxRound)) {
                    keepGoing = true
                }
            } else if (roundSim == 0) {
                break
            }
        }
        if (totalSim > 0) saveCup(state)
        return totalSim
    }

    fun recordSpectatorCupResult(
        state: CupCompetitionState,
        matchId: String,
        homeGoals: Int,
        awayGoals: Int,
        wentToShootout: Boolean,
        penHome: Int,
        penAway: Int,
        scorersHome: List<String>,
        scorersAway: List<String>,
        matchSeed: Long
    ): Boolean {
        val m = state.matches.firstOrNull { it.id == matchId } ?: return false
        if (m.played) return false
        m.played = true
        m.homeGoals = homeGoals
        m.awayGoals = awayGoals
        if (matchSeed > 0L) m.matchSeed = matchSeed
        m.scorersHome.clear()
        m.scorersHome.addAll(scorersHome)
        m.scorersAway.clear()
        m.scorersAway.addAll(scorersAway)
        when {
            homeGoals > awayGoals -> {
                m.decidedOnPenalties = false
                m.winnerClubId = m.homeClubId
            }
            awayGoals > homeGoals -> {
                m.decidedOnPenalties = false
                m.winnerClubId = m.awayClubId
            }
            wentToShootout && penHome != penAway -> {
                m.decidedOnPenalties = true
                m.penHome = penHome
                m.penAway = penAway
                m.winnerClubId = if (penHome > penAway) m.homeClubId else m.awayClubId
            }
            else -> {
                m.decidedOnPenalties = true
                m.penHome = 5
                m.penAway = 4
                m.winnerClubId = m.homeClubId
            }
        }
        val roundMatches = state.matches.filter { it.roundIndex == m.roundIndex }
        if (roundMatches.isNotEmpty() && roundMatches.all { it.played }) {
            advanceToNextRoundIfReady(state, m.roundIndex)
        }
        saveCup(state)
        return true
    }

    fun simulateNextRound(state: CupCompetitionState): Int {
        val maxRound = state.matches.maxOfOrNull { it.roundIndex } ?: return 0
        val currentRoundMatches = state.matches.filter { it.roundIndex == maxRound }
        val pending = currentRoundMatches.filter { !it.played }
        val sim = pending.size
        if (pending.isNotEmpty()) {
            simulateCupMatchesBatch(state, pending)
        }
        if (currentRoundMatches.all { it.played }) {
            advanceToNextRoundIfReady(state, maxRound)
        }
        saveCup(state)
        return sim
    }

    private fun advanceToNextRoundIfReady(state: CupCompetitionState, completedRound: Int): Boolean {
        val roundMatches = state.matches.filter { it.roundIndex == completedRound }
        if (roundMatches.isEmpty() || !roundMatches.all { it.played }) return false
        if (roundMatches.size == 1) {
            val finalMatch = roundMatches.first()
            val alreadyCrowned = state.championClubId > 0
            state.championClubId = finalMatch.winnerClubId
            state.championName = if (finalMatch.winnerClubId == finalMatch.homeClubId) finalMatch.homeName else finalMatch.awayName
            if (!alreadyCrowned && state.prizeChampionGbp > 0L && careerId.isNotBlank()) {
                val finEngine = FinanceEngine(context, careerId)
                if (state.championClubId > 0) {
                    finEngine.recordPrizeIncome(state.championClubId, state.prizeChampionGbp)
                }
                val runnerUpId = if (state.championClubId == finalMatch.homeClubId) finalMatch.awayClubId else finalMatch.homeClubId
                val runnerUpPrize = (state.prizeChampionGbp * 40L) / 100L
                if (runnerUpId > 0 && runnerUpPrize > 0L) {
                    finEngine.recordPrizeIncome(runnerUpId, runnerUpPrize)
                }
            }
            return false
        }
        val nextRound = completedRound + 1
        if (state.matches.any { it.roundIndex == nextRound }) return false
        val winners = roundMatches.map { m ->
            val wId = m.winnerClubId
            val wName = if (wId == m.homeClubId) m.homeName else m.awayName
            wId to wName
        }
        val lastEpoch = roundMatches.maxOf { it.epochDay }
        val nextEpoch = lastEpoch + 28
        val rng = Random(state.compId.hashCode().toLong() * 997L + nextRound * 37L + state.seasonYear.toLong())
        val nextMatches = buildInitialKnockoutRound(
            compPrefix = "${state.compId}_${state.squadTier}",
            seasonYear = state.seasonYear,
            participants = winners,
            roundIndex = nextRound,
            epochDay = nextEpoch,
            rng = rng
        )
        state.matches.addAll(nextMatches)
        return true
    }

    private fun simulateCupMatchesBatch(state: CupCompetitionState, pending: List<CupMatch>) {
        if (pending.isEmpty()) return
        val reqs = pending.map { m ->
            if (m.matchSeed == 0L) {
                m.matchSeed = (m.id.hashCode().toLong() * 7919L + m.epochDay.toLong()) and 0x7FFF_FFFF_FFFF_FFFFL
            }
            BatchMatchRequest(
                id = m.id,
                homeClubId = m.homeClubId,
                homeName = m.homeName,
                awayClubId = m.awayClubId,
                awayName = m.awayName,
                squadTier = state.squadTier,
                knockoutRules = true,
                seed = m.matchSeed
            )
        }
        val outcomes = RustBatchSimulator.simulateBatch(context, reqs)
        for (m in pending) {
            val out = outcomes[m.id]
            if (out != null) {
                applyRustOutcomeToCupMatch(m, out)
            } else {
                simulateCupMatch(state, m)
            }
        }
    }

    private fun applyRustOutcomeToCupMatch(m: CupMatch, out: BatchMatchOutcome) {
        m.played = true
        m.homeGoals = out.homeGoals
        m.awayGoals = out.awayGoals
        m.scorersHome.clear()
        m.scorersHome.addAll(out.scorersHome)
        m.scorersAway.clear()
        m.scorersAway.addAll(out.scorersAway)
        when {
            out.homeGoals > out.awayGoals -> {
                m.decidedOnPenalties = false
                m.winnerClubId = m.homeClubId
            }
            out.awayGoals > out.homeGoals -> {
                m.decidedOnPenalties = false
                m.winnerClubId = m.awayClubId
            }
            out.wentToShootout && out.shootoutHomeGoals != out.shootoutAwayGoals -> {
                m.decidedOnPenalties = true
                m.penHome = out.shootoutHomeGoals
                m.penAway = out.shootoutAwayGoals
                m.winnerClubId = if (out.shootoutHomeGoals > out.shootoutAwayGoals) m.homeClubId else m.awayClubId
            }
            else -> {
                val rng = Random(m.matchSeed xor 0x9999L)
                m.decidedOnPenalties = true
                var ph = 3 + rng.nextInt(3)
                var pa = 3 + rng.nextInt(3)
                if (ph == pa) {
                    if (rng.nextBoolean()) ph++ else pa++
                }
                m.penHome = ph
                m.penAway = pa
                m.winnerClubId = if (ph > pa) m.homeClubId else m.awayClubId
            }
        }
        if (careerId.isNotBlank() && out.players.isNotEmpty()) {
            val medEntries = ArrayList<Triple<Int, Int, Int>>(out.players.size)
            val devEntries = ArrayList<Triple<Int, Int, Double>>(out.players.size)
            val pState = PlayerStateStore(context, careerId)
            val playedIds = HashSet<Int>(out.players.size)
            for (po in out.players) {
                if (po.dbPlayerId <= 0) continue
                playedIds.add(po.dbPlayerId)
                val cId = if (po.isHome) m.homeClubId else m.awayClubId
                medEntries.add(Triple(po.dbPlayerId, cId, 84))
                devEntries.add(Triple(po.dbPlayerId, 84, po.rating))
            }
            if (medEntries.isNotEmpty()) {
                MedicalEngine(context, careerId).applyPostMatchLoadBatch(medEntries, m.epochDay)
                TrainingDevelopmentEngine(context, careerId).recordMatchParticipationBatch(devEntries)
            }
            val suspendedIds = pState.getAllSuspendedPlayerIds()
            if (suspendedIds.isNotEmpty()) {
                val matchClubIds = setOf(m.homeClubId, m.awayClubId)
                for (cid in matchClubIds) {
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

    private fun simulateCupMatch(state: CupCompetitionState, m: CupMatch) {
        val seed = if (m.matchSeed != 0L) m.matchSeed else (m.id.hashCode().toLong() * 7919L + m.epochDay.toLong())
        m.matchSeed = seed
        val rng = Random(seed)
        val hStr = clubStrength(m.homeClubId, state.squadTier)
        val aStr = clubStrength(m.awayClubId, state.squadTier)
        val diff = (hStr - aStr) / 34.0
        val lambdaH = (1.38 + diff * 0.55).coerceIn(0.4, 3.2)
        val lambdaA = (1.10 - diff * 0.45).coerceIn(0.35, 2.8)

        val hg = samplePoisson(lambdaH, rng).coerceIn(0, 7)
        val ag = samplePoisson(lambdaA, rng).coerceIn(0, 7)
        m.homeGoals = hg
        m.awayGoals = ag
        m.played = true

        pickScorers(m.homeClubId, state.squadTier, hg, m.scorersHome, rng)
        pickScorers(m.awayClubId, state.squadTier, ag, m.scorersAway, rng)

        when {
            hg > ag -> m.winnerClubId = m.homeClubId
            ag > hg -> m.winnerClubId = m.awayClubId
            else -> {
                m.decidedOnPenalties = true
                var ph = 3 + rng.nextInt(3)
                var pa = 3 + rng.nextInt(3)
                if (ph == pa) {
                    if (rng.nextBoolean()) ph++ else pa++
                }
                m.penHome = ph
                m.penAway = pa
                m.winnerClubId = if (ph > pa) m.homeClubId else m.awayClubId
            }
        }
    }

    private fun pickScorers(clubId: Int, squadTier: String, goals: Int, out: MutableList<String>, rng: Random) {
        out.clear()
        if (goals <= 0) return
        val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, squadTier)
        val pool = squad.filter { !it.positionLabelVi.startsWith("TM") }.ifEmpty { squad }
        if (pool.isEmpty()) return
        for (i in 0 until goals) {
            val p = pool[rng.nextInt(pool.size.coerceAtMost(11))]
            val min = rng.nextInt(3, 91)
            out.add("${p.displayName} ($min')")
        }
    }

    private fun clubStrength(clubId: Int, squadTier: String): Double {
        val key = "${clubId}_$squadTier"
        if (localStrengthCacheEpoch != strengthCacheEpoch) {
            strengthCache.clear()
            localStrengthCacheEpoch = strengthCacheEpoch
        }
        strengthCache[key]?.let { return it }
        val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, squadTier)
        val fallback = when (squadTier) {
            CareerWorldDb.TIER_U18 -> 65.0
            CareerWorldDb.TIER_U21 -> 82.0
            else -> 105.0
        }
        val avg = if (squad.isNotEmpty()) squad.take(14).map { it.ca }.average() else fallback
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
        return max(0, k - 1)
    }

    private fun nearestPowerOfTwo(count: Int): Int {
        if (count >= 64) return 64
        if (count >= 32) return 32
        if (count >= 16) return 16
        if (count >= 8) return 8
        if (count >= 4) return 4
        return 2
    }

    private fun knockoutRoundNameVi(teamsInRound: Int): String = when {
        teamsInRound <= 2 -> "Chung kết"
        teamsInRound <= 4 -> "Bán kết"
        teamsInRound <= 8 -> "Tứ kết"
        teamsInRound <= 16 -> "Vòng 1/8"
        teamsInRound <= 32 -> "Vòng 1/16"
        else -> "Vòng 1/32"
    }
}
