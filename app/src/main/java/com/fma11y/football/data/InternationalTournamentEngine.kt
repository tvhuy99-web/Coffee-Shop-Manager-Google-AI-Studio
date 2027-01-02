package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.engine.BatchMatchRequest
import com.fma11y.football.engine.RustBatchSimulator
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.InternationalCompetitionRule
import com.fma11y.football.model.InternationalFixture
import com.fma11y.football.model.InternationalHonorRecord
import com.fma11y.football.model.InternationalStandingRow
import com.fma11y.football.model.InternationalTickOutcome
import com.fma11y.football.model.InternationalTournamentInstance
import com.fma11y.football.model.InternationalWorldState
import com.fma11y.football.model.NationMeta
import com.fma11y.football.model.NationalSquadSelection
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.SavedCareerSummary
import com.fma11y.football.model.TimeSlice
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

class InternationalTournamentEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_intl_$safeId", Context.MODE_PRIVATE)

    companion object {
        val ASEAN_CODES = listOf("VIE", "THA", "IDN", "MAS", "SIN", "PHI", "MYA", "CAM", "LAO", "TLS", "BRU")

        @Volatile
        private var cachedRules: List<InternationalCompetitionRule>? = null

        fun loadRules(context: Context): List<InternationalCompetitionRule> {
            cachedRules?.let { return it }
            synchronized(this) {
                cachedRules?.let { return it }
                val list = mutableListOf<InternationalCompetitionRule>()
                runCatching {
                    val raw = context.assets.open("data/international_rules_2026.json").bufferedReader().use { it.readText() }
                    val root = JSONObject(raw)
                    val arr = root.optJSONArray("competitions")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val tb = mutableListOf<String>()
                            o.optJSONArray("tiebreakers")?.let { a -> for (j in 0 until a.length()) tb.add(a.optString(j)) }
                            val mc = mutableListOf<String>()
                            o.optJSONArray("memberCodes")?.let { a -> for (j in 0 until a.length()) mc.add(a.optString(j)) }
                            list.add(
                                InternationalCompetitionRule(
                                    id = o.optString("id"),
                                    nameVi = o.optString("nameVi"),
                                    shortNameVi = o.optString("shortNameVi"),
                                    scope = o.optString("scope", "REGIONAL"),
                                    continentId = o.optInt("continentId", -1),
                                    cycleYears = o.optInt("cycleYears", 2),
                                    anchorYear = o.optInt("anchorYear", 2026),
                                    startMonth = o.optInt("startMonth", 7),
                                    startDay = o.optInt("startDay", 1),
                                    teamCount = o.optInt("teamCount", 8),
                                    groupCount = o.optInt("groupCount", 2),
                                    groupSize = o.optInt("groupSize", 4),
                                    advancePerGroup = o.optInt("advancePerGroup", 2),
                                    hasPlayoff = o.optBoolean("hasPlayoff", false),
                                    playoffLegs = o.optInt("playoffLegs", 1),
                                    knockoutLegs = o.optInt("knockoutLegs", 1),
                                    awayGoalsRule = o.optBoolean("awayGoalsRule", false),
                                    hasThirdPlace = o.optBoolean("hasThirdPlace", false),
                                    maxAge = o.optInt("maxAge", 0),
                                    squadSize = o.optInt("squadSize", 26),
                                    fifaWeight = o.optInt("fifaWeight", 15),
                                    tiebreakers = tb,
                                    memberCodes = mc,
                                    rulesSummaryVi = o.optString("rulesSummaryVi")
                                )
                            )
                        }
                    }
                }.onFailure { AppLogger.e("INTL", "loadRules failed", it) }
                cachedRules = list
                return list
            }
        }

        fun toEpochDay(year: Int, month: Int, day: Int): Int {
            val y = year - 2026
            val daysBeforeMonth = intArrayOf(0, 0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
            val m = month.coerceIn(1, 12)
            return y * 365 + daysBeforeMonth[m] + day
        }

        fun formatEpochDayVi(epochDay: Int): String {
            val total = epochDay.coerceAtLeast(1)
            val yOffset = (total - 1) / 365
            val year = 2026 + yOffset
            var rem = (total - 1) % 365 + 1
            val monthDays = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
            var month = 1
            for (i in monthDays.indices) {
                if (rem <= monthDays[i]) {
                    month = i + 1
                    break
                }
                rem -= monthDays[i]
            }
            return String.format("%02d/%02d/%04d", rem, month, year)
        }
    }

    fun loadState(career: SavedCareerSummary? = null): InternationalWorldState {
        val raw = prefs.getString("intl_world_state", null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { InternationalWorldState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null) {
                if (parsed.fifaPointsByCode.isEmpty()) {
                    seedInitialFifaPoints(parsed)
                    saveState(parsed)
                }
                return parsed
            }
        }
        val fresh = InternationalWorldState()
        seedInitialFifaPoints(fresh)
        if (career != null) {
            if (career.nationalTeamCode.isNotBlank()) {
                fresh.userNationalTeamCode = career.nationalTeamCode.uppercase()
            } else if (career.roleSummary.startsWith("ĐT ")) {
                val targetName = career.roleSummary.removePrefix("ĐT ").trim()
                val nations = PlayerDatabase.getAllNationsMeta(context)
                val matched = nations.firstOrNull {
                    it.nameVi.equals(targetName, ignoreCase = true) || it.name.equals(targetName, ignoreCase = true)
                }
                if (matched != null) {
                    fresh.userNationalTeamCode = matched.code
                }
            }
        }
        saveState(fresh)
        return fresh
    }

    fun saveState(state: InternationalWorldState) {
        prefs.edit().putString("intl_world_state", state.toJson().toString()).apply()
    }

    private fun seedInitialFifaPoints(state: InternationalWorldState) {
        val all = PlayerDatabase.getAllNationsMeta(context)
        for (n in all) {
            state.fifaPointsByCode[n.code] = if (n.fifaPoints > 0.0) n.fifaPoints else (500.0 + n.reputation / 10.0)
        }
    }

    fun setUserNationalTeam(nationCode: String): InternationalWorldState {
        val st = loadState()
        st.userNationalTeamCode = nationCode.uppercase()
        saveState(st)
        return st
    }

    fun getFifaRankings(state: InternationalWorldState, continentFilter: Int? = null, aseanOnly: Boolean = false): List<Pair<NationMeta, Double>> {
        val all = PlayerDatabase.getAllNationsMeta(context)
        val filtered = all.filter { n ->
            when {
                aseanOnly -> n.code in ASEAN_CODES
                continentFilter != null -> n.continentId == continentFilter
                else -> true
            }
        }
        return filtered.map { n ->
            val pts = state.fifaPointsByCode[n.code] ?: n.fifaPoints
            n to pts
        }.sortedByDescending { it.second }
    }

    fun resolveSquadIdsForNation(
        state: InternationalWorldState,
        nationCode: String,
        maxAge: Int,
        squadSize: Int,
        currentYear: Int
    ): List<Int> {
        if (maxAge == 0) {
            val saved = state.squadsByCode[nationCode]
            if (saved != null && saved.playerIds.size >= 18) {
                return saved.playerIds.take(squadSize)
            }
        }
        val meta = PlayerDatabase.getNationMetaByCode(context, nationCode) ?: return emptyList()
        var pool = PlayerDatabase.getEligiblePlayersForNation(context, meta.id, maxAge, currentYear, 90)
        if (pool.size < 18 && maxAge > 0) {
            pool = PlayerDatabase.getEligiblePlayersForNation(context, meta.id, 0, currentYear, 90)
        }
        val picked = autoPickBalancedSquad(pool, squadSize)
        if (maxAge == 0 && picked.size >= 18) {
            state.squadsByCode[nationCode] = NationalSquadSelection(
                nationCode = nationCode,
                playerIds = picked.toMutableList(),
                customByUser = false,
                updatedEpochDay = state.lastProcessedEpochDay
            )
        }
        return picked
    }

    fun autoPickBalancedSquad(pool: List<PlayerSummary>, squadSize: Int): List<Int> {
        if (pool.isEmpty()) return emptyList()
        val gks = pool.filter { it.positionLabelVi.startsWith("TM") || it.positionLabelVi.contains("Thủ môn", ignoreCase = true) }
        val defs = pool.filter { !gks.contains(it) && (it.positionLabelVi.contains("Hậu vệ") || it.positionLabelVi.contains("Trung vệ") || it.positionLabelVi.contains("HV")) }
        val mids = pool.filter { !gks.contains(it) && !defs.contains(it) && (it.positionLabelVi.contains("Tiền vệ") || it.positionLabelVi.contains("TV")) }
        val fwds = pool.filter { !gks.contains(it) && !defs.contains(it) && !mids.contains(it) }

        val targetGk = if (squadSize >= 23) 3 else 2
        val targetDef = (squadSize * 0.31).roundToInt().coerceAtLeast(6)
        val targetMid = (squadSize * 0.31).roundToInt().coerceAtLeast(6)
        val targetFwd = (squadSize - targetGk - targetDef - targetMid).coerceAtLeast(4)

        val picked = LinkedHashSet<Int>()
        gks.take(targetGk).forEach { picked.add(it.id) }
        defs.take(targetDef).forEach { picked.add(it.id) }
        mids.take(targetMid).forEach { picked.add(it.id) }
        fwds.take(targetFwd).forEach { picked.add(it.id) }
        for (p in pool) {
            if (picked.size >= squadSize) break
            picked.add(p.id)
        }
        return picked.toList()
    }

    fun saveUserSquadSelection(nationCode: String, playerIds: List<Int>, epochDay: Int) {
        val st = loadState()
        st.squadsByCode[nationCode] = NationalSquadSelection(
            nationCode = nationCode,
            playerIds = playerIds.distinct().toMutableList(),
            customByUser = true,
            updatedEpochDay = epochDay
        )
        saveState(st)
    }

    fun runDailyInternationalTick(
        career: SavedCareerSummary?,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState,
        autoSimUserMatch: Boolean = false
    ): InternationalTickOutcome {
        if (careerId.isBlank()) return InternationalTickOutcome()
        CareerWorldDb.setActiveCareer(context, careerId)
        val state = loadState(career)
        val rules = loadRules(context)
        val nationsByCode = PlayerDatabase.getAllNationsMeta(context).associateBy { it.code }

        var startedCount = 0
        val startMsgs = mutableListOf<String>()

        for (rule in rules) {
            if (rule.id == "fifa_days_friendly") {
                val friendlyWindows = listOf(3 to 20, 9 to 3, 10 to 8, 11 to 12)
                for ((wm, wd) in friendlyWindows) {
                    val windowEpoch = toEpochDay(currentYear, wm, wd)
                    val instId = "fifa_days_${currentYear}_$wm"
                    if (currentEpochDay in windowEpoch..(windowEpoch + 3) && state.tournaments.none { it.instanceId == instId }) {
                        val inst = createFifaDaysInstance(instId, rule, currentYear, windowEpoch, state, nationsByCode)
                        if (inst != null) {
                            state.tournaments.add(0, inst)
                            startedCount++
                        }
                    }
                }
                continue
            }

            val cycleMatch = currentYear >= rule.anchorYear && (currentYear - rule.anchorYear) % rule.cycleYears == 0
            if (!cycleMatch) continue
            val instId = "${rule.id}_$currentYear"
            if (state.tournaments.any { it.instanceId == instId }) continue
            val startEpoch = toEpochDay(currentYear, rule.startMonth, rule.startDay)
            if (currentEpochDay in (startEpoch - 7)..(startEpoch + 25)) {
                val actualStart = maxOf(startEpoch, currentEpochDay + 1)
                val inst = createTournamentInstance(instId, rule, currentYear, actualStart, state, nationsByCode)
                if (inst != null) {
                    state.tournaments.add(0, inst)
                    startedCount++
                    startMsgs.add("${rule.shortNameVi} $currentYear")
                    postNews(
                        inboxState = inboxState,
                        category = NewsCategory.COMPETITIONS,
                        sender = "Liên đoàn Bóng đá Quốc tế",
                        title = "Khởi tranh ${rule.nameVi} $currentYear",
                        body = "${rule.nameVi} $currentYear chính thức khởi tranh với ${inst.participatingCodes.size} đội tuyển tham dự. ${rule.rulesSummaryVi}",
                        year = currentYear,
                        month = currentMonth,
                        day = currentDay
                    )
                }
            }
        }

        val dueFixtures = mutableListOf<Pair<InternationalTournamentInstance, InternationalFixture>>()
        var userMatchToday: InternationalFixture? = null
        val userNat = state.userNationalTeamCode

        for (t in state.tournaments) {
            if (t.status == "COMPLETED") continue
            for (fx in t.fixtures) {
                if (fx.played || fx.epochDay > currentEpochDay) continue
                val isUserMatch = userNat.isNotBlank() && (fx.homeNationCode == userNat || fx.awayNationCode == userNat)
                if (isUserMatch && !autoSimUserMatch && fx.epochDay == currentEpochDay) {
                    if (userMatchToday == null) {
                        ensureFixtureSquads(state, fx, currentYear, rules)
                        userMatchToday = fx
                    }
                    continue
                }
                dueFixtures.add(t to fx)
            }
        }

        var simulatedCount = 0
        if (dueFixtures.isNotEmpty()) {
            val requests = mutableListOf<BatchMatchRequest>()
            val fxById = HashMap<String, Pair<InternationalTournamentInstance, InternationalFixture>>()
            for ((t, fx) in dueFixtures) {
                ensureFixtureSquads(state, fx, currentYear, rules)
                val seed = if (fx.matchSeed > 0L) fx.matchSeed else computeDeterministicSeed(fx.id, fx.epochDay)
                fx.matchSeed = seed
                fxById[fx.id] = t to fx
                requests.add(
                    BatchMatchRequest(
                        id = fx.id,
                        homeClubId = 900000 + fx.homeNationId,
                        homeName = fx.homeNationName,
                        awayClubId = 900000 + fx.awayNationId,
                        awayName = fx.awayNationName,
                        squadTier = CareerWorldDb.TIER_FIRST,
                        knockoutRules = fx.knockoutRules,
                        seed = seed,
                        customHomePlayerIds = fx.homeSquadPlayerIds,
                        customAwayPlayerIds = fx.awaySquadPlayerIds,
                        competitionContextLabel = "${fx.competitionNameVi} ${fx.editionYear} - ${fx.stageNameVi}"
                    )
                )
            }

            val outcomes = RustBatchSimulator.simulateBatch(context, requests)
            for (req in requests) {
                val pair = fxById[req.id] ?: continue
                val fx = pair.second
                val outcome = outcomes[req.id]
                if (outcome != null) {
                    fx.played = true
                    fx.homeGoals = outcome.homeGoals
                    fx.awayGoals = outcome.awayGoals
                    fx.wentToShootout = outcome.wentToShootout
                    fx.shootoutHomeGoals = outcome.shootoutHomeGoals
                    fx.shootoutAwayGoals = outcome.shootoutAwayGoals
                    fx.scorersHome.clear()
                    fx.scorersHome.addAll(outcome.scorersHome)
                    fx.scorersAway.clear()
                    fx.scorersAway.addAll(outcome.scorersAway)
                } else {
                    simulateFallbackFixture(state, fx)
                }
                applyFifaRankingUpdate(state, fx)
                simulatedCount++
            }
        }

        val rulesById = rules.associateBy { it.id }
        for (t in state.tournaments) {
            if (t.status == "COMPLETED") continue
            val rule = rulesById[t.competitionId] ?: continue
            advanceTournamentStageIfReady(t, rule, state, nationsByCode, currentEpochDay, currentYear, currentMonth, currentDay, inboxState)
        }

        state.lastProcessedEpochDay = currentEpochDay
        saveState(state)

        val summary = buildString {
            if (startedCount > 0) append("Khởi tranh: ${startMsgs.joinToString(", ")}. ")
            if (simulatedCount > 0) append("Đã mô phỏng $simulatedCount trận đấu quốc tế qua Rust Engine. ")
            if (userMatchToday != null) append("Hôm nay ĐT của bạn gặp ${if (userMatchToday.homeNationCode == userNat) userMatchToday.awayNationName else userMatchToday.homeNationName}.")
        }.trim()

        return InternationalTickOutcome(
            matchesSimulated = simulatedCount,
            userMatchToday = userMatchToday,
            newTournamentsStarted = startedCount,
            summaryVi = summary
        )
    }

    fun recordUserMatchResult(
        fixtureId: String,
        homeGoals: Int,
        awayGoals: Int,
        wentToShootout: Boolean,
        shootoutHomeGoals: Int,
        shootoutAwayGoals: Int,
        scorersHome: List<String>,
        scorersAway: List<String>,
        matchSeed: Long,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState?
    ): Boolean {
        val state = loadState()
        val rulesById = loadRules(context).associateBy { it.id }
        val nationsByCode = PlayerDatabase.getAllNationsMeta(context).associateBy { it.code }
        for (t in state.tournaments) {
            val fx = t.fixtures.firstOrNull { it.id == fixtureId } ?: continue
            if (fx.played) return false
            fx.played = true
            fx.homeGoals = homeGoals
            fx.awayGoals = awayGoals
            fx.wentToShootout = wentToShootout
            fx.shootoutHomeGoals = shootoutHomeGoals
            fx.shootoutAwayGoals = shootoutAwayGoals
            fx.scorersHome.clear()
            fx.scorersHome.addAll(scorersHome)
            fx.scorersAway.clear()
            fx.scorersAway.addAll(scorersAway)
            if (matchSeed > 0L) fx.matchSeed = matchSeed
            applyFifaRankingUpdate(state, fx)
            val rule = rulesById[t.competitionId]
            if (rule != null && inboxState != null) {
                advanceTournamentStageIfReady(t, rule, state, nationsByCode, currentEpochDay, currentYear, currentMonth, currentDay, inboxState)
            }
            saveState(state)
            return true
        }
        return false
    }

    fun getTodayUserMatch(currentEpochDay: Int): InternationalFixture? {
        val state = loadState()
        val userNat = state.userNationalTeamCode
        if (userNat.isBlank()) return null
        val rules = loadRules(context)
        for (t in state.tournaments) {
            if (t.status == "COMPLETED") continue
            val fx = t.fixtures.firstOrNull {
                !it.played && it.epochDay <= currentEpochDay &&
                    (it.homeNationCode == userNat || it.awayNationCode == userNat)
            }
            if (fx != null) {
                ensureFixtureSquads(state, fx, fx.editionYear, rules)
                if (fx.matchSeed <= 0L) fx.matchSeed = computeDeterministicSeed(fx.id, fx.epochDay)
                saveState(state)
                return fx
            }
        }
        return null
    }

    private fun ensureFixtureSquads(
        state: InternationalWorldState,
        fx: InternationalFixture,
        currentYear: Int,
        rules: List<InternationalCompetitionRule>
    ) {
        val squadSize = rules.firstOrNull { it.id == fx.competitionId }?.squadSize ?: 26
        if (fx.homeSquadPlayerIds.isEmpty()) {
            fx.homeSquadPlayerIds.addAll(resolveSquadIdsForNation(state, fx.homeNationCode, fx.maxAge, squadSize, currentYear))
        }
        if (fx.awaySquadPlayerIds.isEmpty()) {
            fx.awaySquadPlayerIds.addAll(resolveSquadIdsForNation(state, fx.awayNationCode, fx.maxAge, squadSize, currentYear))
        }
    }

    private fun computeDeterministicSeed(fixtureId: String, epochDay: Int): Long {
        val hash = fixtureId.hashCode().toLong() and 0xFFFFFFFFL
        return ((hash shl 16) xor (epochDay.toLong() * 2654435761L)) and 0x7FFFFFFFL
    }

    private fun simulateFallbackFixture(state: InternationalWorldState, fx: InternationalFixture) {
        val rng = Random(if (fx.matchSeed > 0L) fx.matchSeed else computeDeterministicSeed(fx.id, fx.epochDay))
        val hPts = state.fifaPointsByCode[fx.homeNationCode] ?: 1100.0
        val aPts = state.fifaPointsByCode[fx.awayNationCode] ?: 1100.0
        val diff = ((hPts - aPts) / 250.0).coerceIn(-2.0, 2.0)
        val hExp = (1.35 + diff * 0.45).coerceIn(0.3, 3.2)
        val aExp = (1.05 - diff * 0.40).coerceIn(0.2, 2.9)
        var hg = sampleGoals(rng, hExp)
        var ag = sampleGoals(rng, aExp)
        var pen = false
        var ph = 0
        var pa = 0
        if (fx.knockoutRules && hg == ag) {
            pen = true
            ph = 4 + rng.nextInt(3)
            pa = 4 + rng.nextInt(3)
            if (ph == pa) {
                if (rng.nextBoolean()) ph++ else pa++
            }
        }
        fx.played = true
        fx.homeGoals = hg
        fx.awayGoals = ag
        fx.wentToShootout = pen
        fx.shootoutHomeGoals = ph
        fx.shootoutAwayGoals = pa
    }

    private fun sampleGoals(rng: Random, lambda: Double): Int {
        var g = 0
        var p = 1.0
        val l = kotlin.math.exp(-lambda)
        while (g < 7) {
            p *= rng.nextDouble()
            if (p <= l) break
            g++
        }
        return g
    }

    private fun applyFifaRankingUpdate(state: InternationalWorldState, fx: InternationalFixture) {
        val hPts = state.fifaPointsByCode[fx.homeNationCode] ?: 1100.0
        val aPts = state.fifaPointsByCode[fx.awayNationCode] ?: 1100.0
        val dr = hPts - aPts
        val expectedHome = 1.0 / (1.0 + 10.0.pow(-dr / 600.0))
        val actualHome = when {
            fx.homeGoals > fx.awayGoals -> 1.0
            fx.homeGoals < fx.awayGoals -> 0.0
            fx.wentToShootout && fx.shootoutHomeGoals > fx.shootoutAwayGoals -> 0.75
            fx.wentToShootout && fx.shootoutAwayGoals > fx.shootoutHomeGoals -> 0.5
            else -> 0.5
        }
        val actualAway = when {
            fx.awayGoals > fx.homeGoals -> 1.0
            fx.awayGoals < fx.homeGoals -> 0.0
            fx.wentToShootout && fx.shootoutAwayGoals > fx.shootoutHomeGoals -> 0.75
            fx.wentToShootout && fx.shootoutHomeGoals > fx.shootoutAwayGoals -> 0.5
            else -> 0.5
        }
        val deltaHome = fx.fifaWeight * (actualHome - expectedHome)
        val deltaAway = fx.fifaWeight * (actualAway - (1.0 - expectedHome))
        state.fifaPointsByCode[fx.homeNationCode] = ((hPts + deltaHome) * 10.0).roundToInt() / 10.0
        state.fifaPointsByCode[fx.awayNationCode] = ((aPts + deltaAway) * 10.0).roundToInt() / 10.0
    }

    private fun createFifaDaysInstance(
        instanceId: String,
        rule: InternationalCompetitionRule,
        year: Int,
        startEpoch: Int,
        state: InternationalWorldState,
        nationsByCode: Map<String, NationMeta>
    ): InternationalTournamentInstance? {
        val ranked = getFifaRankings(state).map { it.first }
        val pool = LinkedHashSet<String>()
        if (state.userNationalTeamCode.isNotBlank() && nationsByCode.containsKey(state.userNationalTeamCode)) {
            pool.add(state.userNationalTeamCode)
        }
        ASEAN_CODES.filter { nationsByCode.containsKey(it) }.take(8).forEach { pool.add(it) }
        for (n in ranked) {
            if (pool.size >= 24) break
            pool.add(n.code)
        }
        val list = pool.toList().shuffled(Random(year * 131 + startEpoch))
        if (list.size < 4) return null

        val inst = InternationalTournamentInstance(
            instanceId = instanceId,
            competitionId = rule.id,
            competitionNameVi = rule.nameVi,
            editionYear = year,
            status = "FRIENDLY",
            participatingCodes = list.toMutableList()
        )
        var idx = 0
        while (idx + 1 < list.size) {
            val h = nationsByCode[list[idx]] ?: break
            val a = nationsByCode[list[idx + 1]] ?: break
            val fxId = "${instanceId}_m${idx / 2 + 1}"
            inst.fixtures.add(
                InternationalFixture(
                    id = fxId,
                    competitionId = rule.id,
                    competitionNameVi = rule.nameVi,
                    editionYear = year,
                    stageCode = "FRIENDLY",
                    stageNameVi = "Giao hữu Quốc tế FIFA Days",
                    groupName = "",
                    roundNumber = 1,
                    legNumber = 1,
                    pairId = fxId,
                    epochDay = startEpoch,
                    dateLabelVi = formatEpochDayVi(startEpoch),
                    homeNationId = h.id,
                    homeNationCode = h.code,
                    homeNationName = h.nameVi,
                    awayNationId = a.id,
                    awayNationCode = a.code,
                    awayNationName = a.nameVi,
                    knockoutRules = false,
                    maxAge = 0,
                    fifaWeight = rule.fifaWeight,
                    matchSeed = computeDeterministicSeed(fxId, startEpoch)
                )
            )
            idx += 2
        }
        return inst
    }

    private fun createTournamentInstance(
        instanceId: String,
        rule: InternationalCompetitionRule,
        year: Int,
        startEpoch: Int,
        state: InternationalWorldState,
        nationsByCode: Map<String, NationMeta>
    ): InternationalTournamentInstance? {
        val rankedAll = getFifaRankings(state).map { it.first }
        val candidates: List<NationMeta> = when {
            rule.memberCodes.isNotEmpty() -> {
                rule.memberCodes.mapNotNull { nationsByCode[it] }
                    .sortedByDescending { state.fifaPointsByCode[it.code] ?: it.fifaPoints }
            }
            rule.id == "copa_america" -> {
                val conmebol = rankedAll.filter { it.continentId == 5 }.take(10)
                val concacaf = rankedAll.filter { it.continentId == 3 }.take(6)
                (conmebol + concacaf).sortedByDescending { state.fifaPointsByCode[it.code] ?: it.fifaPoints }
            }
            rule.id == "fifa_world_cup" -> {
                val uefa = rankedAll.filter { it.continentId == 2 }.take(12)
                val conmebol = rankedAll.filter { it.continentId == 5 }.take(5)
                val afc = rankedAll.filter { it.continentId == 1 }.take(5)
                val caf = rankedAll.filter { it.continentId == 0 }.take(5)
                val concacaf = rankedAll.filter { it.continentId == 3 }.take(4)
                val ofc = rankedAll.filter { it.continentId == 4 }.take(1)
                val combined = (uefa + conmebol + afc + caf + concacaf + ofc).distinctBy { it.code }.toMutableList()
                if (state.userNationalTeamCode.isNotBlank() && combined.none { it.code == state.userNationalTeamCode }) {
                    nationsByCode[state.userNationalTeamCode]?.let { combined[combined.lastIndex] = it }
                }
                combined.sortedByDescending { state.fifaPointsByCode[it.code] ?: it.fifaPoints }
            }
            rule.continentId >= 0 -> {
                rankedAll.filter { it.continentId == rule.continentId }.take(rule.teamCount)
            }
            else -> rankedAll.take(rule.teamCount)
        }

        if (candidates.size < 4) return null

        val inst = InternationalTournamentInstance(
            instanceId = instanceId,
            competitionId = rule.id,
            competitionNameVi = rule.nameVi,
            editionYear = year,
            status = if (rule.hasPlayoff && candidates.size > rule.teamCount) "PLAYOFF" else "GROUP_STAGE",
            participatingCodes = candidates.map { it.code }.toMutableList()
        )

        if (inst.status == "PLAYOFF") {
            val playoffTeams = candidates.takeLast(2)
            val t1 = playoffTeams[0]
            val t2 = playoffTeams[1]
            val pairId = "${instanceId}_po"
            val leg1Id = "${pairId}_l1"
            inst.fixtures.add(
                InternationalFixture(
                    id = leg1Id,
                    competitionId = rule.id,
                    competitionNameVi = rule.nameVi,
                    editionYear = year,
                    stageCode = "PLAYOFF",
                    stageNameVi = "Vòng Play-off (Lượt đi)",
                    groupName = "",
                    roundNumber = 1,
                    legNumber = 1,
                    pairId = pairId,
                    epochDay = startEpoch,
                    dateLabelVi = formatEpochDayVi(startEpoch),
                    homeNationId = t2.id,
                    homeNationCode = t2.code,
                    homeNationName = t2.nameVi,
                    awayNationId = t1.id,
                    awayNationCode = t1.code,
                    awayNationName = t1.nameVi,
                    knockoutRules = false,
                    maxAge = rule.maxAge,
                    fifaWeight = rule.fifaWeight,
                    matchSeed = computeDeterministicSeed(leg1Id, startEpoch)
                )
            )
            if (rule.playoffLegs >= 2) {
                val leg2Epoch = startEpoch + 4
                val leg2Id = "${pairId}_l2"
                inst.fixtures.add(
                    InternationalFixture(
                        id = leg2Id,
                        competitionId = rule.id,
                        competitionNameVi = rule.nameVi,
                        editionYear = year,
                        stageCode = "PLAYOFF",
                        stageNameVi = "Vòng Play-off (Lượt về)",
                        groupName = "",
                        roundNumber = 2,
                        legNumber = 2,
                        pairId = pairId,
                        epochDay = leg2Epoch,
                        dateLabelVi = formatEpochDayVi(leg2Epoch),
                        homeNationId = t1.id,
                        homeNationCode = t1.code,
                        homeNationName = t1.nameVi,
                        awayNationId = t2.id,
                        awayNationCode = t2.code,
                        awayNationName = t2.nameVi,
                        knockoutRules = false,
                        maxAge = rule.maxAge,
                        fifaWeight = rule.fifaWeight,
                        matchSeed = computeDeterministicSeed(leg2Id, leg2Epoch)
                    )
                )
            }
        } else {
            val selected = candidates.take(rule.teamCount)
            inst.participatingCodes.clear()
            inst.participatingCodes.addAll(selected.map { it.code })
            buildGroupStageFixtures(inst, rule, selected, startEpoch, nationsByCode)
        }
        return inst
    }

    private fun buildGroupStageFixtures(
        inst: InternationalTournamentInstance,
        rule: InternationalCompetitionRule,
        seededTeams: List<NationMeta>,
        startEpoch: Int,
        nationsByCode: Map<String, NationMeta>
    ) {
        val gCount = rule.groupCount.coerceAtLeast(1)
        val groupLabels = (0 until gCount).map { "Bảng ${('A'.code + it).toChar()}" }
        val buckets = groupLabels.associateWith { mutableListOf<String>() }.toMutableMap()

        val rng = Random(inst.instanceId.hashCode().toLong())
        var idx = 0
        while (idx < seededTeams.size) {
            val pot = seededTeams.subList(idx, minOf(idx + gCount, seededTeams.size)).shuffled(rng)
            pot.forEachIndexed { gi, team ->
                buckets[groupLabels[gi % gCount]]?.add(team.code)
            }
            idx += gCount
        }
        inst.groups.clear()
        inst.groups.putAll(buckets)

        for ((gName, teamCodes) in inst.groups) {
            val n = teamCodes.size
            if (n < 2) continue
            val rotation = teamCodes.toMutableList()
            val hasBye = n % 2 == 1
            if (hasBye) rotation.add("BYE")
            val totalSlots = rotation.size
            val rounds = totalSlots - 1
            val matchesPerRound = totalSlots / 2

            for (r in 0 until rounds) {
                val epoch = startEpoch + r * 3
                for (m in 0 until matchesPerRound) {
                    val c1 = rotation[m]
                    val c2 = rotation[totalSlots - 1 - m]
                    if (c1 == "BYE" || c2 == "BYE") continue
                    val flip = (r + m) % 2 == 1
                    val homeCode = if (flip) c2 else c1
                    val awayCode = if (flip) c1 else c2
                    val h = nationsByCode[homeCode] ?: continue
                    val a = nationsByCode[awayCode] ?: continue
                    val fxId = "${inst.instanceId}_${gName.replace(" ", "")}_r${r + 1}_${homeCode}_${awayCode}"
                    inst.fixtures.add(
                        InternationalFixture(
                            id = fxId,
                            competitionId = rule.id,
                            competitionNameVi = rule.nameVi,
                            editionYear = inst.editionYear,
                            stageCode = "GROUP",
                            stageNameVi = "Vòng bảng - $gName (Lượt ${r + 1})",
                            groupName = gName,
                            roundNumber = r + 1,
                            legNumber = 1,
                            pairId = fxId,
                            epochDay = epoch,
                            dateLabelVi = formatEpochDayVi(epoch),
                            homeNationId = h.id,
                            homeNationCode = h.code,
                            homeNationName = h.nameVi,
                            awayNationId = a.id,
                            awayNationCode = a.code,
                            awayNationName = a.nameVi,
                            knockoutRules = false,
                            maxAge = rule.maxAge,
                            fifaWeight = rule.fifaWeight,
                            matchSeed = computeDeterministicSeed(fxId, epoch)
                        )
                    )
                }
                val last = rotation.removeAt(rotation.lastIndex)
                rotation.add(1, last)
            }
        }
    }

    fun computeGroupStandings(
        inst: InternationalTournamentInstance,
        groupName: String,
        tiebreakers: List<String>,
        nationsByCode: Map<String, NationMeta>
    ): List<InternationalStandingRow> {
        val codes = inst.groups[groupName] ?: return emptyList()
        val groupFixtures = inst.fixtures.filter { it.stageCode == "GROUP" && it.groupName == groupName && it.played }

        fun buildRows(subsetCodes: Set<String>, subsetFixtures: List<InternationalFixture>): Map<String, InternationalStandingRow> {
            val map = LinkedHashMap<String, InternationalStandingRow>()
            for (c in subsetCodes) {
                val nm = nationsByCode[c]
                map[c] = InternationalStandingRow(nm?.id ?: 0, c, nm?.nameVi ?: c, groupName, 0, 0, 0, 0, 0, 0, 0)
            }
            for (fx in subsetFixtures) {
                if (fx.homeNationCode !in subsetCodes || fx.awayNationCode !in subsetCodes) continue
                val h = map[fx.homeNationCode] ?: continue
                val a = map[fx.awayNationCode] ?: continue
                val hw = if (fx.homeGoals > fx.awayGoals) 1 else 0
                val hd = if (fx.homeGoals == fx.awayGoals) 1 else 0
                val hl = if (fx.homeGoals < fx.awayGoals) 1 else 0
                map[fx.homeNationCode] = h.copy(
                    played = h.played + 1,
                    won = h.won + hw,
                    drawn = h.drawn + hd,
                    lost = h.lost + hl,
                    gf = h.gf + fx.homeGoals,
                    ga = h.ga + fx.awayGoals,
                    points = h.points + hw * 3 + hd
                )
                map[fx.awayNationCode] = a.copy(
                    played = a.played + 1,
                    won = a.won + hl,
                    drawn = a.drawn + hd,
                    lost = a.lost + hw,
                    gf = a.gf + fx.awayGoals,
                    ga = a.ga + fx.homeGoals,
                    points = a.points + hl * 3 + hd
                )
            }
            return map
        }

        val overall = buildRows(codes.toSet(), groupFixtures).values.toList()
        val useH2hFirst = tiebreakers.indexOf("h2h_points").let { it in 1..2 }

        val groupedByPts = overall.groupBy { it.points }.toSortedMap(compareByDescending { it })
        val result = mutableListOf<InternationalStandingRow>()
        for ((_, tied) in groupedByPts) {
            if (tied.size == 1) {
                result.add(tied.first())
                continue
            }
            if (useH2hFirst) {
                val tiedSet = tied.map { it.nationCode }.toSet()
                val h2hMap = buildRows(tiedSet, groupFixtures)
                val sortedTied = tied.sortedWith(
                    compareByDescending<InternationalStandingRow> { h2hMap[it.nationCode]?.points ?: 0 }
                        .thenByDescending { h2hMap[it.nationCode]?.gd ?: 0 }
                        .thenByDescending { h2hMap[it.nationCode]?.gf ?: 0 }
                        .thenByDescending { it.gd }
                        .thenByDescending { it.gf }
                        .thenBy { it.nationName }
                )
                result.addAll(sortedTied)
            } else {
                val sortedTied = tied.sortedWith(
                    compareByDescending<InternationalStandingRow> { it.gd }
                        .thenByDescending { it.gf }
                        .thenBy { it.nationName }
                )
                result.addAll(sortedTied)
            }
        }
        return result
    }

    private fun resolveTwoLegWinner(leg1: InternationalFixture, leg2: InternationalFixture, awayGoalsRule: Boolean): Pair<String, String> {
        val teamA = leg1.homeNationCode
        val teamB = leg1.awayNationCode
        val goalsA = leg1.homeGoals + leg2.awayGoals
        val goalsB = leg1.awayGoals + leg2.homeGoals
        if (goalsA > goalsB) return teamA to teamB
        if (goalsB > goalsA) return teamB to teamA
        if (awayGoalsRule) {
            if (leg2.awayGoals > leg1.awayGoals) return teamA to teamB
            if (leg1.awayGoals > leg2.awayGoals) return teamB to teamA
        }
        if (leg2.wentToShootout) {
            return if (leg2.shootoutHomeGoals > leg2.shootoutAwayGoals) {
                leg2.homeNationCode to leg2.awayNationCode
            } else {
                leg2.awayNationCode to leg2.homeNationCode
            }
        }
        val rng = Random(leg2.matchSeed xor 0x9E37L)
        val penHome = 4 + rng.nextInt(3)
        var penAway = 4 + rng.nextInt(3)
        if (penHome == penAway) penAway++
        leg2.wentToShootout = true
        leg2.shootoutHomeGoals = penHome
        leg2.shootoutAwayGoals = penAway
        return if (penHome > penAway) leg2.homeNationCode to leg2.awayNationCode else leg2.awayNationCode to leg2.homeNationCode
    }

    private fun resolveSingleLegWinner(fx: InternationalFixture): Pair<String, String> {
        if (fx.homeGoals > fx.awayGoals) return fx.homeNationCode to fx.awayNationCode
        if (fx.awayGoals > fx.homeGoals) return fx.awayNationCode to fx.homeNationCode
        if (fx.wentToShootout) {
            return if (fx.shootoutHomeGoals > fx.shootoutAwayGoals) {
                fx.homeNationCode to fx.awayNationCode
            } else {
                fx.awayNationCode to fx.homeNationCode
            }
        }
        val rng = Random(fx.matchSeed xor 0x7711L)
        val ph = 4 + rng.nextInt(3)
        var pa = 4 + rng.nextInt(3)
        if (ph == pa) pa++
        fx.wentToShootout = true
        fx.shootoutHomeGoals = ph
        fx.shootoutAwayGoals = pa
        return if (ph > pa) fx.homeNationCode to fx.awayNationCode else fx.awayNationCode to fx.homeNationCode
    }

    private fun advanceTournamentStageIfReady(
        inst: InternationalTournamentInstance,
        rule: InternationalCompetitionRule,
        state: InternationalWorldState,
        nationsByCode: Map<String, NationMeta>,
        currentEpochDay: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        inboxState: CareerInboxState
    ) {
        if (inst.status == "FRIENDLY") {
            if (inst.fixtures.isNotEmpty() && inst.fixtures.all { it.played }) {
                inst.status = "COMPLETED"
            }
            return
        }

        if (inst.status == "PLAYOFF") {
            val poFixtures = inst.fixtures.filter { it.stageCode == "PLAYOFF" }
            if (poFixtures.isNotEmpty() && poFixtures.all { it.played }) {
                val winnerCode = if (poFixtures.size >= 2) {
                    resolveTwoLegWinner(poFixtures[0], poFixtures[1], rule.awayGoalsRule).first
                } else {
                    resolveSingleLegWinner(poFixtures[0]).first
                }
                val loserCode = poFixtures[0].let { if (it.homeNationCode == winnerCode) it.awayNationCode else it.homeNationCode }
                val qualifiedCodes = inst.participatingCodes.filterNot { it == loserCode }.take(rule.teamCount)
                val seeded = qualifiedCodes.mapNotNull { nationsByCode[it] }
                    .sortedByDescending { state.fifaPointsByCode[it.code] ?: it.fifaPoints }
                inst.status = "GROUP_STAGE"
                buildGroupStageFixtures(inst, rule, seeded, currentEpochDay + 3, nationsByCode)
            }
            return
        }

        if (inst.status == "GROUP_STAGE") {
            val groupFx = inst.fixtures.filter { it.stageCode == "GROUP" }
            if (groupFx.isEmpty() || !groupFx.all { it.played }) return

            val groupNames = inst.groups.keys.toList()
            val standingsByGroup = groupNames.associateWith { g ->
                computeGroupStandings(inst, g, rule.tiebreakers, nationsByCode)
            }

            if (rule.advancePerGroup <= 0) {
                val table = standingsByGroup.values.firstOrNull().orEmpty()
                if (table.size >= 2) {
                    completeTournament(inst, table[0].nationCode, table[1].nationCode, "Nhất bảng (${table[0].points} điểm)", state, nationsByCode, currentYear, currentMonth, currentDay, inboxState)
                } else {
                    inst.status = "COMPLETED"
                }
                return
            }

            val pairs = mutableListOf<Pair<String, String>>()
            if (rule.advancePerGroup == 1 && groupNames.size == 2) {
                val gA = standingsByGroup[groupNames[0]].orEmpty()
                val gB = standingsByGroup[groupNames[1]].orEmpty()
                if (gA.isNotEmpty() && gB.isNotEmpty()) {
                    scheduleKnockoutRound(inst, rule, "FINAL", "Chung kết", listOf(gA[0].nationCode to gB[0].nationCode), currentEpochDay + 3, nationsByCode)
                    if (rule.hasThirdPlace && gA.size >= 2 && gB.size >= 2) {
                        scheduleSingleMatch(inst, rule, "THIRD", "Tranh hạng Ba", gA[1].nationCode, gB[1].nationCode, currentEpochDay + 2, nationsByCode)
                    }
                    inst.status = "KNOCKOUT"
                }
                return
            }

            var gi = 0
            while (gi + 1 < groupNames.size) {
                val g1 = standingsByGroup[groupNames[gi]].orEmpty()
                val g2 = standingsByGroup[groupNames[gi + 1]].orEmpty()
                if (g1.size >= 2 && g2.size >= 2) {
                    pairs.add(g1[0].nationCode to g2[1].nationCode)
                    pairs.add(g2[0].nationCode to g1[1].nationCode)
                }
                gi += 2
            }
            if (pairs.isEmpty()) {
                inst.status = "COMPLETED"
                return
            }
            val stageCode = when (pairs.size) {
                8 -> "R16"
                4 -> "QF"
                2 -> "SF"
                else -> "FINAL"
            }
            val stageVi = stageNameViForCode(stageCode)
            scheduleKnockoutRound(inst, rule, stageCode, stageVi, pairs, currentEpochDay + 3, nationsByCode)
            inst.status = "KNOCKOUT"
            return
        }

        if (inst.status == "KNOCKOUT") {
            val stageOrder = listOf("R16", "QF", "SF", "FINAL")
            val activeStage = stageOrder.lastOrNull { sc -> inst.fixtures.any { it.stageCode == sc } } ?: return
            val stageFx = inst.fixtures.filter { it.stageCode == activeStage }
            if (stageFx.isEmpty() || !stageFx.all { it.played }) return

            val byPair = stageFx.groupBy { it.pairId }
            val winners = mutableListOf<String>()
            val losers = mutableListOf<String>()
            var finalScoreLabel = ""
            for ((_, list) in byPair) {
                val sorted = list.sortedBy { it.legNumber }
                val (w, l) = if (sorted.size >= 2) {
                    val agg1 = sorted[0].homeGoals + sorted[1].awayGoals
                    val agg2 = sorted[0].awayGoals + sorted[1].homeGoals
                    finalScoreLabel = "Tổng tỷ số $agg1-$agg2 (Lượt đi ${sorted[0].scoreLabel()}, Lượt về ${sorted[1].scoreLabel()})"
                    resolveTwoLegWinner(sorted[0], sorted[1], rule.awayGoalsRule)
                } else {
                    finalScoreLabel = sorted[0].scoreLabel()
                    resolveSingleLegWinner(sorted[0])
                }
                winners.add(w)
                losers.add(l)
            }

            if (activeStage == "FINAL") {
                val thirdFx = inst.fixtures.filter { it.stageCode == "THIRD" }
                if (thirdFx.isNotEmpty() && !thirdFx.all { it.played }) return
                if (winners.isNotEmpty() && losers.isNotEmpty()) {
                    completeTournament(inst, winners[0], losers[0], finalScoreLabel, state, nationsByCode, currentYear, currentMonth, currentDay, inboxState)
                } else {
                    inst.status = "COMPLETED"
                }
                return
            }

            if (activeStage == "SF" && rule.hasThirdPlace && losers.size >= 2 && inst.fixtures.none { it.stageCode == "THIRD" }) {
                scheduleSingleMatch(inst, rule, "THIRD", "Tranh hạng Ba", losers[0], losers[1], currentEpochDay + 2, nationsByCode)
            }

            val nextPairs = mutableListOf<Pair<String, String>>()
            var idx = 0
            while (idx + 1 < winners.size) {
                nextPairs.add(winners[idx] to winners[idx + 1])
                idx += 2
            }
            if (nextPairs.isEmpty()) {
                inst.status = "COMPLETED"
                return
            }
            val nextStage = when (activeStage) {
                "R16" -> "QF"
                "QF" -> "SF"
                else -> "FINAL"
            }
            scheduleKnockoutRound(inst, rule, nextStage, stageNameViForCode(nextStage), nextPairs, currentEpochDay + 3, nationsByCode)
        }
    }

    private fun stageNameViForCode(code: String): String = when (code) {
        "R16" -> "Vòng 1/8"
        "QF" -> "Tứ kết"
        "SF" -> "Bán kết"
        "THIRD" -> "Tranh hạng Ba"
        "FINAL" -> "Chung kết"
        else -> code
    }

    private fun scheduleKnockoutRound(
        inst: InternationalTournamentInstance,
        rule: InternationalCompetitionRule,
        stageCode: String,
        stageNameVi: String,
        pairs: List<Pair<String, String>>,
        startEpoch: Int,
        nationsByCode: Map<String, NationMeta>
    ) {
        pairs.forEachIndexed { idx, (team1Code, team2Code) ->
            val t1 = nationsByCode[team1Code] ?: return@forEachIndexed
            val t2 = nationsByCode[team2Code] ?: return@forEachIndexed
            val pairId = "${inst.instanceId}_${stageCode}_p${idx + 1}"
            if (rule.knockoutLegs >= 2) {
                val leg1Epoch = startEpoch + idx
                val leg1Id = "${pairId}_l1"
                inst.fixtures.add(
                    InternationalFixture(
                        id = leg1Id,
                        competitionId = rule.id,
                        competitionNameVi = rule.nameVi,
                        editionYear = inst.editionYear,
                        stageCode = stageCode,
                        stageNameVi = "$stageNameVi (Lượt đi)",
                        groupName = "",
                        roundNumber = idx + 1,
                        legNumber = 1,
                        pairId = pairId,
                        epochDay = leg1Epoch,
                        dateLabelVi = formatEpochDayVi(leg1Epoch),
                        homeNationId = t2.id,
                        homeNationCode = t2.code,
                        homeNationName = t2.nameVi,
                        awayNationId = t1.id,
                        awayNationCode = t1.code,
                        awayNationName = t1.nameVi,
                        knockoutRules = false,
                        maxAge = rule.maxAge,
                        fifaWeight = rule.fifaWeight,
                        matchSeed = computeDeterministicSeed(leg1Id, leg1Epoch)
                    )
                )
                val leg2Epoch = leg1Epoch + 4
                val leg2Id = "${pairId}_l2"
                inst.fixtures.add(
                    InternationalFixture(
                        id = leg2Id,
                        competitionId = rule.id,
                        competitionNameVi = rule.nameVi,
                        editionYear = inst.editionYear,
                        stageCode = stageCode,
                        stageNameVi = "$stageNameVi (Lượt về)",
                        groupName = "",
                        roundNumber = idx + 1,
                        legNumber = 2,
                        pairId = pairId,
                        epochDay = leg2Epoch,
                        dateLabelVi = formatEpochDayVi(leg2Epoch),
                        homeNationId = t1.id,
                        homeNationCode = t1.code,
                        homeNationName = t1.nameVi,
                        awayNationId = t2.id,
                        awayNationCode = t2.code,
                        awayNationName = t2.nameVi,
                        knockoutRules = false,
                        maxAge = rule.maxAge,
                        fifaWeight = rule.fifaWeight,
                        matchSeed = computeDeterministicSeed(leg2Id, leg2Epoch)
                    )
                )
            } else {
                val epoch = startEpoch + (idx / 2)
                val fxId = "${pairId}_l1"
                inst.fixtures.add(
                    InternationalFixture(
                        id = fxId,
                        competitionId = rule.id,
                        competitionNameVi = rule.nameVi,
                        editionYear = inst.editionYear,
                        stageCode = stageCode,
                        stageNameVi = stageNameVi,
                        groupName = "",
                        roundNumber = idx + 1,
                        legNumber = 1,
                        pairId = pairId,
                        epochDay = epoch,
                        dateLabelVi = formatEpochDayVi(epoch),
                        homeNationId = t1.id,
                        homeNationCode = t1.code,
                        homeNationName = t1.nameVi,
                        awayNationId = t2.id,
                        awayNationCode = t2.code,
                        awayNationName = t2.nameVi,
                        knockoutRules = true,
                        maxAge = rule.maxAge,
                        fifaWeight = rule.fifaWeight,
                        matchSeed = computeDeterministicSeed(fxId, epoch)
                    )
                )
            }
        }
    }

    private fun scheduleSingleMatch(
        inst: InternationalTournamentInstance,
        rule: InternationalCompetitionRule,
        stageCode: String,
        stageNameVi: String,
        team1Code: String,
        team2Code: String,
        epoch: Int,
        nationsByCode: Map<String, NationMeta>
    ) {
        val t1 = nationsByCode[team1Code] ?: return
        val t2 = nationsByCode[team2Code] ?: return
        val fxId = "${inst.instanceId}_${stageCode}_m1"
        inst.fixtures.add(
            InternationalFixture(
                id = fxId,
                competitionId = rule.id,
                competitionNameVi = rule.nameVi,
                editionYear = inst.editionYear,
                stageCode = stageCode,
                stageNameVi = stageNameVi,
                groupName = "",
                roundNumber = 1,
                legNumber = 1,
                pairId = fxId,
                epochDay = epoch,
                dateLabelVi = formatEpochDayVi(epoch),
                homeNationId = t1.id,
                homeNationCode = t1.code,
                homeNationName = t1.nameVi,
                awayNationId = t2.id,
                awayNationCode = t2.code,
                awayNationName = t2.nameVi,
                knockoutRules = true,
                maxAge = rule.maxAge,
                fifaWeight = rule.fifaWeight,
                matchSeed = computeDeterministicSeed(fxId, epoch)
            )
        )
    }

    private fun completeTournament(
        inst: InternationalTournamentInstance,
        championCode: String,
        runnerUpCode: String,
        finalScoreLabel: String,
        state: InternationalWorldState,
        nationsByCode: Map<String, NationMeta>,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        inboxState: CareerInboxState
    ) {
        val champName = nationsByCode[championCode]?.nameVi ?: championCode
        val runnerName = nationsByCode[runnerUpCode]?.nameVi ?: runnerUpCode
        inst.status = "COMPLETED"
        inst.championCode = championCode
        inst.championName = champName
        inst.runnerUpCode = runnerUpCode
        inst.runnerUpName = runnerName

        state.honors.add(
            0,
            InternationalHonorRecord(
                competitionId = inst.competitionId,
                competitionNameVi = inst.competitionNameVi,
                editionYear = inst.editionYear,
                championCode = championCode,
                championName = champName,
                runnerUpName = runnerName,
                finalScoreLabel = finalScoreLabel
            )
        )
        postNews(
            inboxState = inboxState,
            category = NewsCategory.WORLD_FOOTBALL,
            sender = "Bóng đá Quốc tế",
            title = "$champName vô địch ${inst.competitionNameVi} ${inst.editionYear}",
            body = "Đội tuyển $champName đã đăng quang ${inst.competitionNameVi} ${inst.editionYear} sau khi vượt qua $runnerName ($finalScoreLabel). Bạn có thể vào mục Đội tuyển Quốc gia & Giải Quốc tế để xem lại toàn bộ các trận đấu của giải.",
            year = currentYear,
            month = currentMonth,
            day = currentDay
        )
    }

    private fun postNews(
        inboxState: CareerInboxState,
        category: NewsCategory,
        sender: String,
        title: String,
        body: String,
        year: Int,
        month: Int,
        day: Int
    ) {
        val epoch = toEpochDay(year, month, day)
        if (inboxState.items.any { it.title == title && it.dateEpochDay == epoch }) return
        val newsId = inboxState.nextNewsId++
        inboxState.items.add(
            0,
            CareerNewsItem(
                id = newsId,
                typeCode = "INTERNATIONAL_EVENT",
                category = category,
                sender = sender,
                title = title,
                body = body,
                dateEpochDay = epoch,
                dateLabelVi = String.format("%02d/%02d/%04d", day, month, year),
                slice = TimeSlice.MORNING,
                importance = 2,
                responseLevel = ResponseLevel.INFO,
                isRead = false
            )
        )
    }
}
