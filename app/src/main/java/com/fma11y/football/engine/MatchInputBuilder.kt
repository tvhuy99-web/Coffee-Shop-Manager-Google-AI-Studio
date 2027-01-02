package com.fma11y.football.engine

import android.content.Context
import android.os.SystemClock
import com.fma11y.football.ai.AiBrainEngine
import com.fma11y.football.ai.AiMatchDirectives
import com.fma11y.football.data.AppLogger
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.MedicalEngine
import com.fma11y.football.data.DynamicsEngine
import com.fma11y.football.data.NewsStore
import com.fma11y.football.data.SquadRegistrationEngine
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.model.PlayerMedicalState
import com.fma11y.football.data.TacticsRepository
import com.fma11y.football.data.TacticsStore
import com.fma11y.football.data.WorldExtraRepository
import com.fma11y.football.model.CmSlotPlayerInstruction
import com.fma11y.football.model.CmSlotSpec
import com.fma11y.football.model.CmTacticPreset
import com.fma11y.football.model.CmMentality
import com.fma11y.football.model.CmPassingStyle
import com.fma11y.football.model.CmTeamInstructions
import com.fma11y.football.model.LivePlayerState
import com.fma11y.football.model.MatchEventMetadata
import com.fma11y.football.model.MatchEventPayload
import com.fma11y.football.model.PlayerDetail
import com.fma11y.football.model.PlayerSummary
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

data class PreparedMatchBundle(
    val matchId: String,
    val seed: Long,
    val homeClubId: Int,
    val awayClubId: Int,
    val homeClubName: String,
    val awayClubName: String,
    val refereeName: String,
    val stadiumName: String,
    val attendance: Int,
    val weatherCode: String,
    val weatherVi: String,
    val homePreset: CmTacticPreset,
    val awayPreset: CmTacticPreset,
    val homeInstructions: CmTeamInstructions,
    val awayInstructions: CmTeamInstructions,
    val homePlayers: MutableList<LivePlayerState>,
    val awayPlayers: MutableList<LivePlayerState>,
    val matchInputJson: String
)

object MatchInputBuilder {
    private val convertedAttrCache = ConcurrentHashMap<String, Triple<String, String, Int>>()

    fun clearConvertedAttrCache() {
        convertedAttrCache.clear()
    }
    private val attrKeys = arrayOf(
        "acceleration", "aggression", "agility", "anticipation", "balance", "bravery",
        "consistency", "corners", "crossing", "decisions", "dirtiness", "dribbling",
        "finishing", "flair", "free_kicks", "handling", "heading", "important_matches",
        "injury_proneness", "jumping", "influence", "left_foot", "long_shots", "marking",
        "off_the_ball", "natural_fitness", "one_on_ones", "pace", "passing", "penalties",
        "positioning", "reflexes", "right_foot", "stamina", "strength", "tackling",
        "teamwork", "technique", "throw_ins", "versatility", "creativity", "work_rate"
    )

    private val persKeys = arrayOf(
        "adaptability", "ambition", "determination", "loyalty",
        "pressure", "professionalism", "sportsmanship", "temperament"
    )

    fun prepareMatch(
        context: Context,
        careerId: String,
        homeClubId: Int,
        homeClubName: String,
        awayClubId: Int,
        awayClubName: String,
        homePresetOverride: String? = null,
        awayPresetOverride: String? = null,
        homeInstructionsOverride: CmTeamInstructions? = null,
        awayInstructionsOverride: CmTeamInstructions? = null,
        knockoutRules: Boolean = false,
        fixedSeed: Long? = null,
        fastBatchMode: Boolean = false,
        squadTier: String = CareerWorldDb.TIER_FIRST,
        aiHomeManager: Boolean = false,
        aiAwayManager: Boolean = true,
        customHomePlayerIds: List<Int>? = null,
        customAwayPlayerIds: List<Int>? = null,
        competitionContextLabel: String? = null
    ): PreparedMatchBundle {
        val prepStart = SystemClock.elapsedRealtime()
        val seed = fixedSeed ?: System.currentTimeMillis()
        val rng = Random(seed)
        val matchId = "m_${homeClubId}_${awayClubId}_${(seed and 0x7FFFFFFFL) % 1000000L}"

        val savedUserTactic = if ((!aiHomeManager || !aiAwayManager) && squadTier == CareerWorldDb.TIER_FIRST && careerId.isNotBlank()) {
            TacticsStore(context, careerId).load()
        } else {
            null
        }
        val savedHomeTactic = if (!aiHomeManager && homePresetOverride == null) savedUserTactic else null
        val savedAwayTactic = if (!aiAwayManager && awayPresetOverride == null) savedUserTactic else null
        val aiBrain = AiBrainEngine(context, careerId)
        val homeDirectives = aiBrain.buildFastMatchDirectives(homeClubId, knockoutRules)
        val awayDirectives = aiBrain.buildFastMatchDirectives(awayClubId, knockoutRules)
        val allPresets = TacticsRepository.loadAll(context)

        val homePreset = when {
            homePresetOverride != null -> TacticsRepository.findByName(context, homePresetOverride)
            !aiHomeManager && savedHomeTactic != null -> TacticsRepository.findByName(context, savedHomeTactic.presetName)
            else -> pickPresetForFormation(context, allPresets, homeDirectives.formation)
        }
        val baseHomeInstructions = homeInstructionsOverride ?: savedHomeTactic?.instructions ?: homePreset.instructions

        val awayPreset = when {
            awayPresetOverride != null -> TacticsRepository.findByName(context, awayPresetOverride)
            !aiAwayManager && savedAwayTactic != null -> TacticsRepository.findByName(context, savedAwayTactic.presetName)
            else -> pickPresetForFormation(context, allPresets, awayDirectives.formation)
        }
        val baseAwayInstructions = awayInstructionsOverride ?: savedAwayTactic?.instructions ?: awayPreset.instructions

        val homeInstructions = if (aiHomeManager && homeInstructionsOverride == null) {
            applyPreMatchCounterTactics(baseHomeInstructions, baseAwayInstructions, homeDirectives)
        } else {
            baseHomeInstructions
        }
        val awayInstructions = if (aiAwayManager && awayInstructionsOverride == null) {
            applyPreMatchCounterTactics(baseAwayInstructions, baseHomeInstructions, awayDirectives)
        } else {
            baseAwayInstructions
        }

        val currentYear = if (careerId.isNotBlank()) {
            runCatching { NewsStore(context, careerId).load().currentYear }.getOrDefault(2026)
        } else {
            2026
        }
        val rawHomeSquad = if (!customHomePlayerIds.isNullOrEmpty()) {
            PlayerDatabase.getPlayersByIds(context, customHomePlayerIds)
        } else {
            PlayerDatabase.getSquadForClubByTier(context, homeClubId, squadTier)
        }
        val rawAwaySquad = if (!customAwayPlayerIds.isNullOrEmpty()) {
            PlayerDatabase.getPlayersByIds(context, customAwayPlayerIds)
        } else {
            PlayerDatabase.getSquadForClubByTier(context, awayClubId, squadTier)
        }
        fun filterRegisteredSquad(raw: List<PlayerSummary>, isUserSide: Boolean, hasCustomIds: Boolean): List<PlayerSummary> {
            if (careerId.isBlank() || !isUserSide || squadTier != CareerWorldDb.TIER_FIRST || hasCustomIds) return raw
            val reg = runCatching { SquadRegistrationEngine(context, careerId).loadState(currentYear) }.getOrNull()
            if (reg != null && reg.registeredPlayerIds.size >= 11) {
                val eligible = raw.filter { p ->
                    p.id in reg.registeredPlayerIds || (currentYear - p.birthYear) <= 21
                }
                if (eligible.size >= 11) return eligible
            }
            return raw
        }
        val homeSquad = filterRegisteredSquad(rawHomeSquad, !aiHomeManager, !customHomePlayerIds.isNullOrEmpty())
        val awaySquad = filterRegisteredSquad(rawAwaySquad, !aiAwayManager, !customAwayPlayerIds.isNullOrEmpty())
        val userDynamics = if (careerId.isNotBlank() && (!aiHomeManager || !aiAwayManager)) {
            runCatching { DynamicsEngine(context, careerId) }.getOrNull()
        } else {
            null
        }
        val homeDynamics = if (!aiHomeManager) userDynamics else null
        val awayDynamics = if (!aiAwayManager) userDynamics else null
        val userCaptainId = userDynamics?.loadState()?.captainPlayerId?.takeIf { it > 0 } ?: -1

        val medicalMap = if (careerId.isNotBlank()) {
            runCatching { CareerWorldDb.getMedicalStatesMap() }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        val homeIdsPair = if (aiHomeManager || homePresetOverride != null || squadTier != CareerWorldDb.TIER_FIRST || !customHomePlayerIds.isNullOrEmpty()) {
            pickSmartAiLineup(
                preset = homePreset,
                squad = homeSquad,
                medicalMap = medicalMap,
                currentYear = currentYear,
                knockoutRules = knockoutRules,
                youthTrust = homeDirectives.youthTrust,
                maxSubs = 7
            )
        } else {
            resolveLineupIds(homePreset, homeSquad, savedHomeTactic?.starterPlayerIds, savedHomeTactic?.subPlayerIds)
        }
        val awayIdsPair = if (aiAwayManager || awayPresetOverride != null || squadTier != CareerWorldDb.TIER_FIRST || !customAwayPlayerIds.isNullOrEmpty()) {
            pickSmartAiLineup(
                preset = awayPreset,
                squad = awaySquad,
                medicalMap = medicalMap,
                currentYear = currentYear,
                knockoutRules = knockoutRules,
                youthTrust = awayDirectives.youthTrust,
                maxSubs = 7
            )
        } else {
            resolveLineupIds(awayPreset, awaySquad, savedAwayTactic?.starterPlayerIds, savedAwayTactic?.subPlayerIds)
        }

        val usedIds = HashSet<String>()
        val homeBuilt = buildTeamSnapshot(
            context = context,
            careerId = careerId,
            sidePrefix = "h",
            teamId = "c_$homeClubId",
            teamName = homeClubName,
            preset = homePreset,
            instructions = homeInstructions,
            squad = homeSquad,
            starterIds = homeIdsPair.first,
            subIds = homeIdsPair.second,
            captainId = if (!aiHomeManager) (userCaptainId.takeIf { it > 0 } ?: (savedHomeTactic?.captainPlayerId ?: -1)) else -1,
            playmakerId = savedHomeTactic?.playmakerPlayerId ?: -1,
            penaltyId = savedHomeTactic?.penaltyTakerId ?: -1,
            freeKickId = savedHomeTactic?.freeKickTakerId ?: -1,
            cornerId = savedHomeTactic?.cornerTakerId ?: -1,
            customSlotInstructions = savedHomeTactic?.slotInstructions ?: emptyMap(),
            usedEngineIds = usedIds,
            aiDirectives = homeDirectives,
            currentYear = currentYear,
            dynamicsEngine = homeDynamics,
            clubId = homeClubId,
            enforceForeignMatchLimit = squadTier == CareerWorldDb.TIER_FIRST && customHomePlayerIds.isNullOrEmpty()
        )

        val awayBuilt = buildTeamSnapshot(
            context = context,
            careerId = careerId,
            sidePrefix = "a",
            teamId = "c_$awayClubId",
            teamName = awayClubName,
            preset = awayPreset,
            instructions = awayInstructions,
            squad = awaySquad,
            starterIds = awayIdsPair.first,
            subIds = awayIdsPair.second,
            captainId = if (!aiAwayManager) (userCaptainId.takeIf { it > 0 } ?: (savedAwayTactic?.captainPlayerId ?: -1)) else -1,
            playmakerId = savedAwayTactic?.playmakerPlayerId ?: -1,
            penaltyId = savedAwayTactic?.penaltyTakerId ?: -1,
            freeKickId = savedAwayTactic?.freeKickTakerId ?: -1,
            cornerId = savedAwayTactic?.cornerTakerId ?: -1,
            customSlotInstructions = savedAwayTactic?.slotInstructions ?: emptyMap(),
            usedEngineIds = usedIds,
            aiDirectives = awayDirectives,
            currentYear = currentYear,
            dynamicsEngine = awayDynamics,
            clubId = awayClubId,
            enforceForeignMatchLimit = squadTier == CareerWorldDb.TIER_FIRST && customAwayPlayerIds.isNullOrEmpty()
        )

        val officials = WorldExtraRepository.loadOfficials(context)
        val refereeName = if (officials.isNotEmpty()) {
            officials[rng.nextInt(officials.size)].name
        } else {
            "Trọng tài chính"
        }

        val stadiums = WorldExtraRepository.loadStadiums(context)
        val stadium = stadiums[homeClubId] ?: stadiums.values.firstOrNull()
        val stadiumName = stadium?.name ?: "Sân vận động $homeClubName"
        val maxCap = (stadium?.capacity ?: 28000).coerceIn(3000, 95000)
        val attendance = (maxCap * (65 + rng.nextInt(33)) / 100).coerceAtLeast(1200)

        val weatherPool = listOf(
            "CLEAR" to "Trời quang, nắng nhẹ",
            "LIGHT_RAIN" to "Mưa nhẹ, mặt sân hơi ướt",
            "HEAVY_RAIN" to "Mưa to, mặt sân trơn trượt",
            "WINDY" to "Gió khá mạnh",
            "HOT" to "Trời nắng nóng"
        )
        val (weatherCode, weatherVi) = weatherPool[rng.nextInt(weatherPool.size)]
        val pitchQuality = when (weatherCode) {
            "HEAVY_RAIN" -> "HEAVY"
            "CLEAR" -> if (rng.nextInt(100) < 45) "EXCELLENT" else "GOOD"
            else -> "GOOD"
        }
        val crowdIntensity = ((attendance * 100) / maxCap.coerceAtLeast(1)).coerceIn(35, 95)
        val matchImportance = when {
            !competitionContextLabel.isNullOrBlank() && (
                competitionContextLabel.contains("Chung kết", ignoreCase = true) ||
                competitionContextLabel.contains("World Cup", ignoreCase = true) ||
                competitionContextLabel.contains("ASEAN", ignoreCase = true) ||
                competitionContextLabel.contains("Cup", ignoreCase = true)
            ) -> 85
            knockoutRules -> 78
            else -> 58
        }

        val protocolVersion = NativeMatchBridge.safeProtocolVersion().let { if (it > 0) it else 4 }
        val inputObj = JSONObject().apply {
            put("protocolVersion", protocolVersion)
            put("matchId", matchId)
            put("seed", seed)
            val isNeutralGround = !competitionContextLabel.isNullOrBlank() && (
                competitionContextLabel.contains("World Cup", ignoreCase = true) ||
                competitionContextLabel.contains("Euro", ignoreCase = true) ||
                competitionContextLabel.contains("Asian Cup", ignoreCase = true) ||
                competitionContextLabel.contains("Copa", ignoreCase = true) ||
                competitionContextLabel.contains("AFCON", ignoreCase = true) ||
                competitionContextLabel.contains("Gold Cup", ignoreCase = true) ||
                competitionContextLabel.contains("SEA Games", ignoreCase = true) ||
                competitionContextLabel.contains("Chung kết", ignoreCase = true)
            )
            put("neutralGround", isNeutralGround)
            val defaultSeasonComp = String.format(Locale.US, "Giải vô địch quốc gia %d/%02d", currentYear, (currentYear + 1) % 100)
            put("competitionContext", competitionContextLabel?.takeIf { it.isNotBlank() } ?: defaultSeasonComp)
            put("rulesMode", if (knockoutRules) "KNOCKOUT" else "STANDARD")
            put("simulationMode", if (fastBatchMode) "FAST_BATCH" else "FULL_EVENT")
            put("aiHomeManager", aiHomeManager)
            put("aiAwayManager", aiAwayManager)
            put("matchEnvironment", JSONObject().apply {
                put("weather", weatherCode)
                put("pitchQuality", pitchQuality)
                put("windStrength", when (weatherCode) {
                    "WINDY" -> 58
                    "HEAVY_RAIN" -> 38
                    else -> 16
                })
                put("homeCrowdIntensity", crowdIntensity)
                put("matchImportance", matchImportance)
            })
            put("refereeProfile", JSONObject().apply {
                put("strictness", 45 + rng.nextInt(25))
                put("cardThreshold", 45 + rng.nextInt(20))
                put("advantageTendency", 50 + rng.nextInt(20))
            })
            put("homeTeam", homeBuilt.first)
            put("awayTeam", awayBuilt.first)
        }

        val jsonStr = inputObj.toString()
        val prepElapsed = SystemClock.elapsedRealtime() - prepStart
        AppLogger.metric("ENGINE", "build_input", "${prepElapsed}ms matchId=$matchId homeSquad=${homeSquad.size} awaySquad=${awaySquad.size} jsonBytes=${jsonStr.length} fastBatch=$fastBatchMode")
        return PreparedMatchBundle(
            matchId = matchId,
            seed = seed,
            homeClubId = homeClubId,
            awayClubId = awayClubId,
            homeClubName = homeClubName,
            awayClubName = awayClubName,
            refereeName = refereeName,
            stadiumName = stadiumName,
            attendance = attendance,
            weatherCode = weatherCode,
            weatherVi = weatherVi,
            homePreset = homePreset,
            awayPreset = awayPreset,
            homeInstructions = homeInstructions,
            awayInstructions = awayInstructions,
            homePlayers = homeBuilt.second,
            awayPlayers = awayBuilt.second,
            matchInputJson = jsonStr
        )
    }


    private fun pickPresetForFormation(
        context: Context,
        allPresets: List<CmTacticPreset>,
        formation: String
    ): CmTacticPreset {
        val exact = allPresets.firstOrNull { it.name == formation }
        if (exact != null) return exact
        val compact = formation.replace("-", "")
        val matched = allPresets.firstOrNull { it.name.contains(compact, ignoreCase = true) }
            ?: allPresets.firstOrNull { it.name == "442_default" || it.name == "433_default" }
        return matched ?: TacticsRepository.findByName(context, "442_default")
    }

    private fun resolveLineupIds(
        preset: CmTacticPreset,
        squad: List<PlayerSummary>,
        savedStarters: List<Int>?,
        savedSubs: List<Int>?
    ): Pair<List<Int>, List<Int>> {
        val squadIds = squad.map { it.id }.toSet()
        val validStarters = savedStarters.orEmpty().filter { it in squadIds }.distinct()
        if (validStarters.size == 11) {
            val validSubs = savedSubs.orEmpty().filter { it in squadIds && it !in validStarters }.distinct().take(7)
            return validStarters to validSubs
        }
        return TacticsRepository.autoPickLineup(preset, squad, 7)
    }

    private fun buildTeamSnapshot(
        context: Context,
        careerId: String,
        sidePrefix: String,
        teamId: String,
        teamName: String,
        preset: CmTacticPreset,
        instructions: CmTeamInstructions,
        squad: List<PlayerSummary>,
        starterIds: List<Int>,
        subIds: List<Int>,
        captainId: Int,
        playmakerId: Int = -1,
        penaltyId: Int,
        freeKickId: Int,
        cornerId: Int,
        customSlotInstructions: Map<Int, CmSlotPlayerInstruction> = emptyMap(),
        usedEngineIds: MutableSet<String>,
        aiDirectives: AiMatchDirectives? = null,
        currentYear: Int = 2026,
        dynamicsEngine: DynamicsEngine? = null,
        clubId: Int = -1,
        enforceForeignMatchLimit: Boolean = false
    ): Pair<JSONObject, MutableList<LivePlayerState>> {
        val activeCareerId = careerId.ifBlank { CareerWorldDb.getActiveCareerId() }
        val medicalEngine = if (activeCareerId.isNotBlank()) MedicalEngine(context, activeCareerId) else null
        val stateStore = if (activeCareerId.isNotBlank()) PlayerStateStore(context, activeCareerId) else null
        fun isUnavailable(pid: Int): Boolean {
            if (pid <= 0) return false
            if (medicalEngine?.isUnavailableForMatch(pid) == true) return true
            if (stateStore != null && stateStore.getSuspendedMatches(pid) > 0) return true
            return false
        }
        val availableSquad = run {
            val fit = squad.filterNot { isUnavailable(it.id) }.toMutableList()
            if (fit.size < 11 && clubId > 0) {
                val existingIds = fit.map { it.id }.toMutableSet()
                for (youthTier in listOf(CareerWorldDb.TIER_U21, CareerWorldDb.TIER_U18)) {
                    if (fit.size >= 11) break
                    val youths = runCatching {
                        PlayerDatabase.getSquadForClubByTier(context, clubId, youthTier)
                    }.getOrDefault(emptyList())
                    for (yp in youths) {
                        if (fit.size >= 18) break
                        if (!isUnavailable(yp.id) && existingIds.add(yp.id)) {
                            fit.add(yp)
                        }
                    }
                }
            }
            fit
        }
        val byId = availableSquad.associateBy { it.id }
        val chosenStarters = mutableListOf<PlayerSummary>()
        starterIds.forEach { id ->
            val p = byId[id]
            if (p != null && !isUnavailable(p.id)) {
                chosenStarters.add(p)
            }
        }
        val starterSet = chosenStarters.map { it.id }.toMutableSet()

        if (chosenStarters.size < 11) {
            for (p in availableSquad) {
                if (chosenStarters.size >= 11) break
                if (starterSet.add(p.id)) chosenStarters.add(p)
            }
        }
        if (enforceForeignMatchLimit && clubId > 0 && activeCareerId.isNotBlank()) {
            val rule = runCatching { SquadRegistrationEngine(context, activeCareerId).getRuleForClub(clubId) }.getOrNull()
            if (rule != null && rule.maxForeignMatch > 0 && rule.nationId > 0) {
                var foreignCount = chosenStarters.count { it.nationId > 0 && it.nationId != rule.nationId }
                if (foreignCount > rule.maxForeignMatch) {
                    val domesticPool = availableSquad
                        .filter { it.id !in starterSet && (it.nationId <= 0 || it.nationId == rule.nationId) }
                        .sortedByDescending { it.ca }
                        .toMutableList()
                    if (domesticPool.size < foreignCount - rule.maxForeignMatch) {
                        val seenIds = (starterSet + domesticPool.map { it.id }).toMutableSet()
                        for (youthTier in listOf(CareerWorldDb.TIER_U21, CareerWorldDb.TIER_U18)) {
                            val youths = runCatching {
                                PlayerDatabase.getSquadForClubByTier(context, clubId, youthTier)
                            }.getOrDefault(emptyList())
                            for (yp in youths) {
                                if (!isUnavailable(yp.id) && (yp.nationId <= 0 || yp.nationId == rule.nationId) && seenIds.add(yp.id)) {
                                    domesticPool.add(yp)
                                }
                            }
                        }
                    }
                    for (i in chosenStarters.indices.reversed()) {
                        if (foreignCount <= rule.maxForeignMatch || domesticPool.isEmpty()) break
                        val cur = chosenStarters[i]
                        if (cur.nationId > 0 && cur.nationId != rule.nationId) {
                            val replacement = domesticPool.removeAt(0)
                            starterSet.remove(cur.id)
                            starterSet.add(replacement.id)
                            chosenStarters[i] = replacement
                            foreignCount--
                        }
                    }
                }
            }
        }
        var synthIdx = 1
        while (chosenStarters.size < 11) {
            val fakeId = -(sidePrefix.hashCode() and 0x7FFF) - synthIdx
            chosenStarters.add(
                PlayerSummary(
                    id = fakeId,
                    displayName = "Cầu thủ trẻ $synthIdx ($teamName)",
                    birthYear = 2006,
                    nationId = 0,
                    clubId = 0,
                    squadNumber = 40 + synthIdx,
                    ca = 85,
                    pa = 110,
                    wage = 500,
                    value = 50000,
                    positionLabelVi = if (chosenStarters.isEmpty()) "TM" else "TV"
                )
            )
            synthIdx++
        }

        val chosenSubs = mutableListOf<PlayerSummary>()
        val subSet = HashSet<Int>(starterSet)
        subIds.forEach { id ->
            val p = byId[id]
            if (p != null && !isUnavailable(p.id) && subSet.add(p.id)) chosenSubs.add(p)
        }
        if (chosenSubs.size < 7) {
            for (p in availableSquad) {
                if (chosenSubs.size >= 7) break
                if (subSet.add(p.id)) chosenSubs.add(p)
            }
        }

        val livePlayers = mutableListOf<LivePlayerState>()
        val lineupJson = JSONArray()
        val benchJson = JSONArray()
        val assignmentsJson = JSONArray()
        val tacticalSlotsJson = JSONArray()
        val slotInstructionsJson = JSONArray()

        val slotIdByPlayerId = mutableMapOf<Int, String>()
        val usedSlotIds = HashSet<String>(16)
        val slotIdsByIdx = ArrayList<String>(11)
        var gkEngineId = ""

        val cachedDynState = dynamicsEngine?.loadState()
        val batchDetails = PlayerDatabase.getPlayerDetailsByIds(
            context,
            (chosenStarters.map { it.id } + chosenSubs.map { it.id }).filter { it > 0 }
        )
        for (idx in 0 until 11) {
            val player = chosenStarters[idx]
            val slotSpec = preset.slots.getOrNull(idx) ?: CmSlotSpec(idx, if (idx == 0) 1 else 16, 16, 0L, 0L, 2)
            val slotId = uniqueSlotId(resolveCanonicalSlotRole(slotSpec, idx), usedSlotIds)
            slotIdsByIdx.add(slotId)
            val engId = uniqueEngineId(sidePrefix, player.id, usedEngineIds)
            if (idx == 0) gkEngineId = engId
            slotIdByPlayerId[player.id] = slotId

            val detail = if (player.id > 0) batchDetails[player.id] else null
            val medState = if (player.id > 0 && medicalEngine != null) medicalEngine.getOrInitState(player.id) else null
            val moraleVal = cachedDynState?.let { it.playerMoraleById[player.id] ?: it.atmosphere }
            lineupJson.put(buildPlayerSnapshotJson(activeCareerId, engId, player, detail, slotSpec, medState, currentYear, moraleVal, isStarter = true))
            assignmentsJson.put(JSONObject().apply {
                put("playerId", engId)
                put("slotId", slotId)
            })
            tacticalSlotsJson.put(buildTacticalSlotJson(slotId, slotSpec, idx))
            val customInstr = customSlotInstructions[idx]
            val isPlaymaker = playmakerId > 0 && player.id == playmakerId
            slotInstructionsJson.put(buildSlotInstructionJson(slotId, slotSpec, customInstr, isPlaymaker))

            livePlayers.add(
                LivePlayerState(
                    playerId = player.id,
                    enginePlayerId = engId,
                    displayName = player.displayName,
                    positionVi = slotSpec.roleLabelVi(),
                    slotIndex = idx,
                    ca = player.ca,
                    fitnessPct = medState?.condition ?: (96 + (player.id.and(3))),
                    rating = 6.5,
                    onPitch = true,
                    enteredMinute = 0,
                    exitedMinute = -1
                )
            )
        }

        chosenSubs.forEach { player ->
            val engId = uniqueEngineId(sidePrefix, player.id, usedEngineIds)
            val detail = if (player.id > 0) batchDetails[player.id] else null
            val medState = if (player.id > 0 && medicalEngine != null) medicalEngine.getOrInitState(player.id) else null
            val moraleVal = cachedDynState?.let { it.playerMoraleById[player.id] ?: it.atmosphere }
            benchJson.put(buildPlayerSnapshotJson(activeCareerId, engId, player, detail, null, medState, currentYear, moraleVal, isStarter = false))
            livePlayers.add(
                LivePlayerState(
                    playerId = player.id,
                    enginePlayerId = engId,
                    displayName = player.displayName,
                    positionVi = player.positionLabelVi,
                    slotIndex = -1,
                    ca = player.ca,
                    fitnessPct = medState?.condition ?: 98,
                    rating = 6.5,
                    onPitch = false,
                    enteredMinute = -1,
                    exitedMinute = -1
                )
            )
        }

        val teamInstructionsJson = convertTeamInstructionsToV4Json(preset, instructions)
        fun slotAt(index: Int): String = slotIdsByIdx.getOrElse(index) { slotIdsByIdx.lastOrNull() ?: "CM" }
        val setPiecePlan = JSONObject().apply {
            val penSlot = slotIdByPlayerId[penaltyId] ?: slotAt(10)
            val fkSlot = slotIdByPlayerId[freeKickId] ?: slotAt(7)
            val corSlot = slotIdByPlayerId[cornerId] ?: slotAt(6)
            val capSlot = slotIdByPlayerId[captainId] ?: slotAt(4)
            put("penaltyTakerSlotIds", JSONArray(listOf(penSlot, slotAt(9), slotAt(8)).distinct()))
            put("cornerTakerSlotIds", JSONArray(listOf(corSlot, slotAt(7)).distinct()))
            put("closeFreeKickTakerSlotIds", JSONArray(listOf(fkSlot, slotAt(9)).distinct()))
            put("farFreeKickTakerSlotIds", JSONArray(listOf(fkSlot, slotAt(6)).distinct()))
            put("captainSlotIds", JSONArray(listOf(capSlot, slotAt(0)).distinct()))
            val boxTargets = listOf(slotAt(2), slotAt(3), slotAt(9), slotAt(10)).distinct()
            put("cornerBoxSlotIds", JSONArray(boxTargets))
            put("closeFreeKickBoxSlotIds", JSONArray(boxTargets))
            put("farFreeKickBoxSlotIds", JSONArray(boxTargets))
        }

        val teamJson = JSONObject().apply {
            put("teamId", teamId)
            put("displayName", teamName)
            put("shapeId", preset.name)
            put("designatedGoalkeeperId", gkEngineId)
            put("lineup", lineupJson)
            put("bench", benchJson)
            put("assignments", assignmentsJson)
            put("tacticalSlots", tacticalSlotsJson)
            put("teamInstructions", teamInstructionsJson)
            put("slotInstructions", slotInstructionsJson)
            put("setPiecePlan", setPiecePlan)
            val cohesionVal = (cachedDynState?.cohesion ?: 65).coerceIn(20, 100)
            val confidenceVal = (cachedDynState?.atmosphere ?: 65).coerceIn(20, 100)
            val aiSavedFam = if (dynamicsEngine == null && clubId > 0 && activeCareerId.isNotBlank()) {
                runCatching { CareerWorldDb.getClubAiState(context, activeCareerId, clubId)?.tacticalFamiliarity }.getOrNull()
            } else {
                null
            }
            val familiarityVal = (aiSavedFam ?: (68 + (cohesionVal - 50) / 3)).coerceIn(30, 98)
            put("collectiveState", JSONObject().apply {
                put("cohesion", cohesionVal)
                put("systemFamiliarity", familiarityVal)
                put("confidence", confidenceVal)
            })
            if (aiDirectives != null) {
                put("aiCoachProfile", JSONObject().apply {
                    put("attackingBias", aiDirectives.attackingBias)
                    put("possessionVsDirect", aiDirectives.possessionVsDirect)
                    put("pressingIntensity", aiDirectives.pressingIntensity)
                    put("tacticalFlexibility", aiDirectives.tacticalFlexibility)
                    put("youthTrust", aiDirectives.youthTrust)
                    put("subFitnessThreshold", aiDirectives.subFitnessThreshold)
                    put("youthSubMinute", aiDirectives.youthSubMinute)
                    put("chaseGoalMinute", aiDirectives.chaseGoalMinute)
                    put("protectLeadMinute", aiDirectives.protectLeadMinute)
                })
            }
        }
        return teamJson to livePlayers
    }

    private fun uniqueEngineId(prefix: String, playerId: Int, used: MutableSet<String>): String {
        var candidate = "${prefix}_p_$playerId"
        var n = 1
        while (!used.add(candidate)) {
            candidate = "${prefix}_p_${playerId}_$n"
            n++
        }
        return candidate
    }

    private fun buildPlayerSnapshotJson(
        careerId: String,
        enginePlayerId: String,
        summary: PlayerSummary,
        detail: PlayerDetail?,
        slotSpec: CmSlotSpec?,
        medicalState: PlayerMedicalState? = null,
        currentYear: Int = 2026,
        moraleOverride: Int? = null,
        isStarter: Boolean = false
    ): JSONObject {
        val attrBlob = detail?.attributes ?: ByteArray(0)
        val persBlob = detail?.personality ?: ByteArray(0)
        val (attrsJson, prefFoot, weakFoot) = convertPlayerAttributes(careerId, summary.id, attrBlob, persBlob, summary.ca)
        val age = (currentYear - summary.birthYear).coerceIn(16, 44)
        val (primaryPos, secondaryPos) = resolvePlayerCanonicalPositions(summary, detail?.positions)
        return JSONObject().apply {
            put("playerId", enginePlayerId)
            put("displayName", summary.displayName)
            put("attributes", attrsJson)
            val rawCond = (medicalState?.condition ?: 96).coerceIn(20, 100)
            val effectiveCond = if (medicalState?.injectedForNextMatch == true) (rawCond - 12).coerceIn(35, 74) else rawCond
            put("condition", effectiveCond)
            val jumpVal = if (19 < attrBlob.size) (attrBlob[19].toInt() and 0xFF).coerceIn(1, 20) else 11
            val heightBase = when (primaryPos) {
                "GK" -> 185 + (jumpVal / 3) + (summary.id.and(3))
                "CB", "LB", "RB" -> 179 + (jumpVal / 2) + (summary.id.and(3))
                else -> 171 + (jumpVal / 2) + (summary.id.and(5))
            }.coerceIn(166, 201)
            put("morale", (moraleOverride ?: 70).coerceIn(15, 100))
            put("form", (medicalState?.sharpness ?: 75).coerceIn(20, 100))
            put("age", age)
            val rustInjured = if (isStarter || medicalState?.injectedForNextMatch == true) false else (medicalState?.isInjured ?: false)
            val rustEligible = if (isStarter) true else !(medicalState?.isUnavailableForMatch ?: false)
            put("injured", rustInjured)
            put("eligible", rustEligible)
            put("primaryPosition", primaryPos)
            put("secondaryPosition", secondaryPos)
            put("preferredFoot", prefFoot)
            put("weakFoot", weakFoot.coerceIn(1, 5))
            put("heightCm", heightBase)
        }
    }

    private fun convertPlayerAttributes(
        careerId: String,
        playerId: Int,
        attrBlob: ByteArray,
        persBlob: ByteArray,
        ca: Int
    ): Triple<JSONObject, String, Int> {
        val cacheKey = if (playerId > 0 && attrBlob.isNotEmpty()) {
            "${careerId.ifBlank { "default" }}:$playerId:$ca:${attrBlob.contentHashCode()}:${persBlob.contentHashCode()}"
        } else {
            ""
        }
        if (cacheKey.isNotEmpty()) {
            convertedAttrCache[cacheKey]?.let { cached ->
                return Triple(JSONObject(cached.first), cached.second, cached.third)
            }
        }

        val defaultVal = ((ca.coerceIn(40, 190) - 20) / 10).coerceIn(6, 16)
        fun a(i: Int): Int {
            val v = if (i < attrBlob.size) (attrBlob[i].toInt() and 0xFF) else 0
            return if (v == 0) defaultVal else v.coerceIn(1, 20)
        }
        fun p(i: Int): Int {
            val v = if (i < persBlob.size) (persBlob[i].toInt() and 0xFF) else 0
            return if (v == 0) 11 else v.coerceIn(1, 20)
        }

        if (NativeMatchBridge.isAvailable()) {
            val cmJson = JSONObject()
            for (i in attrKeys.indices) cmJson.put(attrKeys[i], a(i))
            for (i in persKeys.indices) cmJson.put(persKeys[i], p(i))
            val converted = runCatching { NativeMatchBridge.nativeConvertCm0102AttributesJson(cmJson.toString()) }.getOrNull()
            if (converted != null) {
                val obj = runCatching { JSONObject(converted) }.getOrNull()
                if (obj?.optBoolean("ok", false) == true) {
                    val attrs = obj.optJSONObject("attributes")
                    if (attrs != null) {
                        val rawFoot = obj.optString("preferred_foot", "RIGHT").uppercase(Locale.US)
                        val foot = if (rawFoot == "BOTH") "EITHER" else rawFoot
                        val rawWf = obj.optInt("weak_foot", 3)
                        val wf = if (rawWf > 5) ((rawWf + 3) / 4).coerceIn(1, 5) else rawWf.coerceIn(1, 5)
                        if (cacheKey.isNotEmpty()) {
                            if (convertedAttrCache.size > 4096) convertedAttrCache.clear()
                            convertedAttrCache[cacheKey] = Triple(attrs.toString(), foot, wf)
                        }
                        return Triple(attrs, foot, wf)
                    }
                }
            }
        }

        val left = a(21)
        val right = a(32)
        val prefFoot = when {
            left >= 15 && right >= 15 -> "EITHER"
            left > right -> "LEFT"
            else -> "RIGHT"
        }
        val weaker = minOf(left, right)
        val weakFoot = ((weaker + 3) / 4).coerceIn(1, 5)
        val fallbackAttrs = JSONObject().apply {
            put("technical", JSONObject().apply {
                put("finishing", a(12))
                put("passing", a(28))
                put("dribbling", a(11))
                put("technique", a(37))
                put("first_touch", ((a(37) + a(28)) / 2).coerceIn(1, 20))
                put("crossing", a(8))
                put("heading", a(16))
                put("long_shots", a(22))
                put("tackling", a(35))
                put("marking", a(23))
                put("free_kicks", a(14))
                put("penalties", a(29))
                put("corners", a(7))
            })
            put("mental", JSONObject().apply {
                put("decisions", a(9))
                put("vision", a(40))
                put("composure", ((a(9) + p(4)) / 2).coerceIn(1, 20))
                put("anticipation", a(3))
                put("off_the_ball", a(24))
                put("positioning", a(30))
                put("concentration", ((a(6) + a(9)) / 2).coerceIn(1, 20))
                put("teamwork", a(36))
                put("work_rate", a(41))
                put("determination", p(2))
                put("aggression", a(1))
                put("bravery", a(5))
                put("flair", a(13))
                put("leadership", a(20))
            })
            put("physical", JSONObject().apply {
                put("pace", a(27))
                put("acceleration", a(0))
                put("stamina", a(33))
                put("strength", a(34))
                put("agility", a(2))
                put("balance", a(4))
                put("jumping_reach", a(19))
                put("natural_fitness", a(25))
            })
            put("goalkeeping", JSONObject().apply {
                put("reflexes", a(31))
                put("handling", a(15))
                put("one_on_ones", a(26))
                put("command_of_area", ((a(15) + a(20)) / 2).coerceIn(1, 20))
                put("aerial_reach", ((a(19) + a(15)) / 2).coerceIn(1, 20))
                put("communication", a(20))
                put("kicking", ((a(28) + a(34)) / 2).coerceIn(1, 20))
                put("throwing", ((a(38) + a(15)) / 2).coerceIn(1, 20))
                put("rushing_out", ((a(0) + a(5)) / 2).coerceIn(1, 20))
                put("punching_tendency", ((a(5) + a(1)) / 2).coerceIn(1, 20))
                put("eccentricity", a(13))
            })
            put("hidden", JSONObject().apply {
                put("consistency", a(6))
                put("important_matches", a(17))
                put("injury_proneness", a(18))
                put("adaptability", p(0))
                put("ambition", p(1))
                put("loyalty", p(3))
                put("pressure", p(4))
                put("professionalism", p(5))
                put("sportsmanship", p(6))
                put("temperament", p(7))
            })
        }
        return Triple(fallbackAttrs, prefFoot, weakFoot)
    }

    fun convertTeamInstructionsToV4Json(
        preset: CmTacticPreset,
        instructions: CmTeamInstructions
    ): JSONObject {
        if (NativeMatchBridge.isAvailable()) {
            val raw = runCatching {
                NativeMatchBridge.nativeConvertCm0102TacticsJson(preset.toRustJsonString(instructions))
            }.getOrNull()
            if (raw != null) {
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                if (obj?.optBoolean("ok", false) == true) {
                    val v4 = obj.optJSONObject("team_instructions_v4")
                    if (v4 != null) return v4
                }
            }
        }
        val (baseLine, baseRisk, baseTempo, baseTw) = when (instructions.mentality.key) {
            "defensive" -> listOf(34, 32, 42, 35)
            "attacking" -> listOf(72, 72, 66, 5)
            else -> listOf(52, 50, 52, 15)
        }
        val (passTempo, passWidth, passBuild) = when (instructions.passing.key) {
            "short" -> listOf(-8, 44, 40)
            "direct" -> listOf(12, 60, 64)
            "long_ball" -> listOf(16, 66, 74)
            else -> listOf(0, 54, 52)
        }
        val aggression = when (instructions.tackling.key) {
            "easy" -> 30
            "hard" -> 78
            else -> 52
        }
        val pressing = if (instructions.pressing) 78 else 42
        val lineHeight = (baseLine + (if (instructions.offsideTrap) 14 else 0) - (if (instructions.menBehindBall) 10 else 0)).coerceIn(20, 90)
        val tempo = (baseTempo + passTempo + (if (instructions.counterAttack) 10 else 0)).coerceIn(20, 95)
        val transRisk = (baseRisk + (if (instructions.counterAttack) 16 else 0)).coerceIn(15, 95)
        val buildRisk = ((baseRisk + passBuild) / 2).coerceIn(15, 95)
        val conc = if (instructions.menBehindBall || instructions.mentality.key == "defensive") 68 else 54

        return JSONObject().apply {
            put("pressingIntensity", pressing)
            put("tempo", tempo)
            put("lineHeight", lineHeight)
            put("width", passWidth.coerceIn(25, 85))
            put("timeWasting", baseTw.coerceIn(0, 90))
            put("offsideTrap", instructions.offsideTrap)
            put("aggression", aggression)
            put("transitionRisk", transRisk)
            put("buildUpRisk", buildRisk)
            put("concentration", conc)
        }
    }

    private fun uniqueSlotId(baseRole: String, used: MutableSet<String>): String {
        if (used.add(baseRole)) return baseRole
        var suffix = 2
        while (true) {
            val candidate = "${baseRole}_$suffix"
            if (used.add(candidate)) return candidate
            suffix++
        }
    }

    private fun resolveCanonicalSlotRole(spec: CmSlotSpec, idx: Int): String {
        val role = spec.posCode and 127
        val wideLeft = (spec.posCode and 2048) != 0
        val wideRight = (spec.posCode and 128) != 0
        val innerLeft = (spec.posCode and 256) != 0
        val innerRight = (spec.posCode and 1024) != 0
        return when (role) {
            1 -> "GK"
            2 -> "SW"
            4 -> when {
                wideLeft -> "LB"
                wideRight -> "RB"
                innerLeft -> "LCB"
                innerRight -> "RCB"
                else -> "CB"
            }
            8 -> when {
                wideLeft || innerLeft -> "LDM"
                wideRight || innerRight -> "RDM"
                else -> "DM"
            }
            16 -> when {
                wideLeft -> "LW"
                wideRight -> "RW"
                innerLeft -> "LCM"
                innerRight -> "RCM"
                else -> "CM"
            }
            32 -> when {
                wideLeft -> "LW"
                wideRight -> "RW"
                innerLeft -> "LAM"
                innerRight -> "RAM"
                else -> "AM"
            }
            64 -> when {
                wideLeft || innerLeft -> "LS"
                wideRight || innerRight -> "RS"
                else -> "CF"
            }
            else -> if (idx == 0) "GK" else "CM"
        }
    }

    private fun resolvePlayerCanonicalPositions(
        summary: PlayerSummary,
        posBlob: ByteArray?
    ): Pair<String, String> {
        if (posBlob != null && posBlob.size >= 11) {
            fun v(i: Int): Int = posBlob[i].toInt() and 0xFF
            if (v(0) >= 15) return "GK" to ""
            val left = v(9)
            val right = v(8)
            val center = v(10)
            val scored = ArrayList<Pair<String, Int>>(8)
            fun addIf(role: String, score: Int) {
                if (score >= 10) scored.add(role to score)
            }
            val d = maxOf(v(2), v(1))
            val wb = v(7)
            val dm = v(3)
            val m = v(4)
            val am = v(5)
            val st = v(6)
            if (d >= 10 || wb >= 10) {
                val fbScore = maxOf(d, wb)
                if (left >= 15) addIf("LB", fbScore + left)
                if (right >= 15) addIf("RB", fbScore + right)
                if (center >= 15 || (left < 15 && right < 15)) addIf("CB", d + maxOf(center, 12))
            }
            if (dm >= 10) addIf("DM", dm + maxOf(center, 12))
            if (m >= 10) {
                if (left >= 15) addIf("LW", m + left)
                if (right >= 15) addIf("RW", m + right)
                if (center >= 15 || (left < 15 && right < 15)) addIf("CM", m + maxOf(center, 12))
            }
            if (am >= 10) {
                if (left >= 15) addIf("LW", am + left)
                if (right >= 15) addIf("RW", am + right)
                if (center >= 15 || (left < 15 && right < 15)) addIf("AM", am + maxOf(center, 12))
            }
            if (st >= 10) addIf("CF", st + maxOf(center, 14))
            val ordered = scored.sortedByDescending { it.second }.map { it.first }.distinct()
            if (ordered.isNotEmpty()) {
                return ordered[0] to ordered.getOrElse(1) { "" }
            }
        }
        val label = summary.positionLabelVi.uppercase(Locale.US)
        val parenSides = Regex("\(([^)]+)\)").find(label)?.groupValues?.getOrNull(1).orEmpty()
        val sideTokens = parenSides.split('/', ',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        val hasLeft = "T" in sideTokens || "L" in sideTokens
        val hasRight = "P" in sideTokens || "R" in sideTokens
        val primary = when {
            label.startsWith("TM") -> "GK"
            label.startsWith("SW") -> "CB"
            label.startsWith("HV") -> when {
                hasLeft && !hasRight -> "LB"
                hasRight && !hasLeft -> "RB"
                else -> "CB"
            }
            label.startsWith("TV PN") -> "DM"
            label.startsWith("TV TC") -> when {
                hasLeft && !hasRight -> "LW"
                hasRight && !hasLeft -> "RW"
                else -> "AM"
            }
            label.startsWith("TĐ") -> "CF"
            else -> when {
                hasLeft && !hasRight -> "LW"
                hasRight && !hasLeft -> "RW"
                else -> "CM"
            }
        }
        return primary to ""
    }

    private fun buildTacticalSlotJson(slotId: String, spec: CmSlotSpec, idx: Int): JSONObject {
        val role = spec.posCode and 127
        val baseDepthY = when (role) {
            1 -> 6
            2 -> 18
            4 -> 26
            8 -> 38
            16 -> 52
            32 -> 68
            64 -> 82
            else -> 50
        }
        val baseWidthX = when {
            role == 1 -> 50
            (spec.posCode and 2048) != 0 -> 18
            (spec.posCode and 128) != 0 -> 82
            (spec.posCode and 256) != 0 -> 36
            (spec.posCode and 1024) != 0 -> 64
            else -> (24 + ((idx * 17) % 52))
        }
        val outWidthX = baseWidthX.coerceIn(10, 90)
        val outDepthY = baseDepthY.coerceIn(5, 95)
        val inDepthY = (baseDepthY + if (role == 1) 2 else if (spec.isForwardRuns()) 10 else 4).coerceIn(5, 95)
        return JSONObject().apply {
            put("slotId", slotId)
            put("outX", outWidthX)
            put("outY", outDepthY)
            put("inX", outWidthX)
            put("inY", inDepthY)
        }
    }

    private fun buildSlotInstructionJson(
        slotId: String,
        spec: CmSlotSpec,
        custom: CmSlotPlayerInstruction? = null,
        isPlaymaker: Boolean = false
    ): JSONObject {
        val fwdMove = when {
            custom?.forwardRuns == true -> 78
            spec.isForwardRuns() -> 75
            else -> 45
        }
        var passRisk = 50
        if (custom?.throughBalls == true) passRisk += 22
        if (isPlaymaker) passRisk += 18
        when (custom?.passingMode) {
            "Ngắn" -> passRisk -= 12
            "Trực tiếp" -> passRisk += 10
            "Bóng dài" -> passRisk += 15
        }
        val crossing = when {
            custom?.crossBall == true -> 78
            (spec.posCode and 2176) != 0 -> 70
            else -> 35
        }
        var dribbling = when {
            custom?.runWithBall == true -> 76
            custom?.freeRole == true || spec.isFreeRole() -> 72
            else -> 48
        }
        if (isPlaymaker) dribbling += 6
        var defAggr = when (custom?.pressingMode) {
            "Có", "Áp sát", "Gắt" -> 76
            "Không", "Thấp" -> 32
            else -> if (spec.isPressing()) 72 else 48
        }
        when (custom?.tacklingMode) {
            "Quyết liệt", "Rắn" -> defAggr += 10
            "Nhẹ nhàng", "An toàn" -> defAggr -= 10
        }
        val supportDist = when {
            custom?.holdUpBall == true -> 38
            isPlaymaker -> 40
            else -> 50
        }
        val roaming = when {
            custom?.freeRole == true -> 82
            isPlaymaker -> 74
            spec.isFreeRole() -> 78
            else -> 40
        }
        val shooting = if ((spec.posCode and 96) != 0) 68 else 42
        return JSONObject().apply {
            put("slotId", slotId)
            put("forwardMovement", fwdMove.coerceIn(10, 95))
            put("passingRisk", passRisk.coerceIn(10, 95))
            put("crossingTendency", crossing.coerceIn(10, 95))
            put("dribblingTendency", dribbling.coerceIn(10, 95))
            put("defensiveAggression", defAggr.coerceIn(10, 95))
            put("supportDistance", supportDist.coerceIn(20, 80))
            put("roaming", roaming.coerceIn(10, 95))
            put("shootingTendency", shooting.coerceIn(10, 95))
        }
    }

    fun buildFallbackEventsForMinute(
        minute: Int,
        period: Int,
        seqStart: Int,
        homePlayers: List<LivePlayerState>,
        awayPlayers: List<LivePlayerState>,
        rng: Random
    ): List<MatchEventPayload> {
        val list = mutableListOf<MatchEventPayload>()
        var seq = seqStart
        val sec = minute * 60
        val pElapsed = if (period == 1) sec else (minute - 45).coerceAtLeast(1) * 60
        val homeActive = homePlayers.filter { it.onPitch && !it.sentOff }
        val awayActive = awayPlayers.filter { it.onPitch && !it.sentOff }
        val isHome = rng.nextBoolean()
        val side = if (isHome) "HOME" else "AWAY"
        val atkTeam = if (isHome) homeActive else awayActive
        val defTeam = if (isHome) awayActive else homeActive
        val actor = atkTeam.drop(1).randomOrNull(rng)?.displayName ?: atkTeam.firstOrNull()?.displayName ?: "Tiền đạo"
        val target = atkTeam.drop(1).randomOrNull(rng)?.displayName ?: "Đồng đội"
        val gk = defTeam.firstOrNull()?.displayName ?: "Thủ môn"

        val roll = rng.nextInt(100)
        when {
            roll < 4 -> {
                list.add(
                    MatchEventPayload(
                        sequence = seq++,
                        gameSecond = sec,
                        period = period,
                        periodElapsedSecond = pElapsed,
                        kind = "GOAL",
                        highlightTier = "KEY",
                        side = side,
                        actor = actor,
                        target = target,
                        metadata = MatchEventMetadata(inBox = true, goalkeeper = gk)
                    )
                )
            }
            roll < 13 -> {
                list.add(
                    MatchEventPayload(
                        sequence = seq++,
                        gameSecond = sec,
                        period = period,
                        periodElapsedSecond = pElapsed,
                        kind = "SAVE",
                        highlightTier = "KEY",
                        side = if (isHome) "AWAY" else "HOME",
                        actor = gk,
                        target = actor,
                        metadata = MatchEventMetadata(goalkeeper = gk, oneVsOne = roll < 7)
                    )
                )
            }
            roll < 22 -> {
                list.add(
                    MatchEventPayload(
                        sequence = seq++,
                        gameSecond = sec,
                        period = period,
                        periodElapsedSecond = pElapsed,
                        kind = "SHOT_OFF_TARGET",
                        highlightTier = "EXTENDED",
                        side = side,
                        actor = actor,
                        target = "",
                        metadata = MatchEventMetadata(outcome = if (roll == 15) "POST" else "CLOSE")
                    )
                )
            }
            roll < 28 -> {
                list.add(
                    MatchEventPayload(
                        sequence = seq++,
                        gameSecond = sec,
                        period = period,
                        periodElapsedSecond = pElapsed,
                        kind = "CORNER",
                        highlightTier = "EXTENDED",
                        side = side,
                        actor = actor,
                        target = target,
                        metadata = MatchEventMetadata()
                    )
                )
            }
            roll < 35 -> {
                list.add(
                    MatchEventPayload(
                        sequence = seq++,
                        gameSecond = sec,
                        period = period,
                        periodElapsedSecond = pElapsed,
                        kind = "FOUL",
                        highlightTier = "NONE",
                        side = side,
                        actor = actor,
                        target = target,
                        metadata = MatchEventMetadata()
                    )
                )
                if (roll == 30) {
                    list.add(
                        MatchEventPayload(
                            sequence = seq++,
                            gameSecond = sec + 5,
                            period = period,
                            periodElapsedSecond = pElapsed + 5,
                            kind = "YELLOW_CARD",
                            highlightTier = "KEY",
                            side = side,
                            actor = actor,
                            target = "",
                            metadata = MatchEventMetadata()
                        )
                    )
                }
            }
            roll == 36 -> {
                list.add(
                    MatchEventPayload(
                        sequence = seq++,
                        gameSecond = sec,
                        period = period,
                        periodElapsedSecond = pElapsed,
                        kind = "INJURY",
                        highlightTier = "KEY",
                        side = side,
                        actor = actor,
                        target = "",
                        metadata = MatchEventMetadata(injuryKind = "MUSCLE", cause = "MINOR")
                    )
                )
            }
            roll < 62 -> {
                list.add(
                    MatchEventPayload(
                        sequence = seq++,
                        gameSecond = sec,
                        period = period,
                        periodElapsedSecond = pElapsed,
                        kind = "PASS_COMPLETED",
                        highlightTier = "NONE",
                        side = side,
                        actor = actor,
                        target = target,
                        metadata = MatchEventMetadata()
                    )
                )
            }
        }
        return list
    }

    /**
     * Phase 4: Pre-match opponent-aware Counter-Tactics for AI managers with tacticalFlexibility >= 50.
     */
    fun applyPreMatchCounterTactics(
        base: CmTeamInstructions,
        opponent: CmTeamInstructions,
        directives: AiMatchDirectives
    ): CmTeamInstructions {
        if (directives.tacticalFlexibility < 50) return base
        var out = base

        // Against high-risk aggressive press: exploit space in behind on the break
        if (opponent.mentality == CmMentality.ATTACKING && opponent.pressing) {
            if (directives.attackingBias <= 62) {
                val nextPassing = when {
                    out.passing == CmPassingStyle.SHORT -> CmPassingStyle.DIRECT
                    out.passing == CmPassingStyle.MIXED && directives.tacticalFlexibility >= 68 -> CmPassingStyle.DIRECT
                    else -> out.passing
                }
                out = out.copy(counterAttack = true, passing = nextPassing)
            }
        }

        // Against ultra-defensive low block: step up press and commit more forward
        if (opponent.mentality == CmMentality.DEFENSIVE && opponent.menBehindBall) {
            if (directives.attackingBias >= 52) {
                val nextMentality = if (out.mentality == CmMentality.NORMAL && directives.tacticalFlexibility >= 65) {
                    CmMentality.ATTACKING
                } else {
                    out.mentality
                }
                out = out.copy(mentality = nextMentality, pressing = true, menBehindBall = false)
            }
        }

        // Against offside trap: direct vertical runs in behind
        if (opponent.offsideTrap && directives.tacticalFlexibility >= 60) {
            val nextPassing = if (out.passing == CmPassingStyle.LONG_BALL) CmPassingStyle.DIRECT else out.passing
            out = out.copy(counterAttack = true, passing = nextPassing)
        }
        return out
    }

    /**
     * Phase 4: Fatigue/injury-aware & youth-rotation AI matchday lineup selection.
     * - Filters out injured players when >= 11 healthy players exist.
     * - Penalizes low condition / high fatigue / low sharpness so AI rotates naturally across fixture congestion.
     * - Boosts high-PA young players (<= 21, PA >= CA + 15) in non-knockout matches for high-youthTrust managers.
     */
    fun pickSmartAiLineup(
        preset: CmTacticPreset,
        squad: List<PlayerSummary>,
        medicalMap: Map<Int, PlayerMedicalState>,
        currentYear: Int,
        knockoutRules: Boolean,
        youthTrust: Int,
        maxSubs: Int = 7
    ): Pair<List<Int>, List<Int>> {
        val healthy = squad.filter { p ->
            val med = medicalMap[p.id]
            med == null || med.injuryDaysLeft <= 0
        }
        val pool = (if (healthy.size >= 11) healthy else squad).toMutableList()

        fun matchdayScore(p: PlayerSummary): Double {
            var score = p.ca.toDouble()
            val med = medicalMap[p.id]
            if (med != null) {
                if (med.injuryDaysLeft > 0) score -= 60.0
                if (med.condition < 85) score -= (85 - med.condition) * 0.75
                if (med.fatigue > 35) score -= (med.fatigue - 35) * 0.45
                if (med.sharpness < 70) score -= (70 - med.sharpness) * 0.15
            }
            val age = (currentYear - p.birthYear).coerceAtLeast(15)
            if (!knockoutRules && age <= 21 && p.pa >= p.ca + 15) {
                score += (youthTrust - 45).coerceAtLeast(0) * 0.18
            }
            return score
        }

        val starters = MutableList(11) { -1 }
        preset.slots.take(11).forEachIndexed { idx, slot ->
            val needGk = (slot.posCode and 127) == 1
            val pick = if (needGk) {
                pool.filter { it.positionLabelVi.startsWith("TM") }.maxByOrNull { matchdayScore(it) }
                    ?: pool.maxByOrNull { matchdayScore(it) }
            } else {
                val roleKey = when (slot.posCode and 127) {
                    2, 4 -> "HV"
                    8, 16, 32 -> "TV"
                    64 -> "TĐ"
                    else -> ""
                }
                pool.filter { !it.positionLabelVi.startsWith("TM") && (roleKey.isEmpty() || it.positionLabelVi.startsWith(roleKey)) }
                    .maxByOrNull { matchdayScore(it) }
                    ?: pool.filterNot { it.positionLabelVi.startsWith("TM") }.maxByOrNull { matchdayScore(it) }
                    ?: pool.maxByOrNull { matchdayScore(it) }
            }
            if (pick != null) {
                starters[idx] = pick.id
                pool.remove(pick)
            }
        }
        val subs = pool.sortedByDescending { matchdayScore(it) }.take(maxSubs).map { it.id }
        return starters to subs
    }
}
