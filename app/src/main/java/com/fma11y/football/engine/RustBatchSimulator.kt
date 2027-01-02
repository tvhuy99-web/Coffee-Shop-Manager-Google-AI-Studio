package com.fma11y.football.engine

import android.content.Context
import android.os.SystemClock
import com.fma11y.football.data.AppLogger
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.MatchSnapshotRecord
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.random.Random

data class BatchMatchRequest(
    val id: String,
    val homeClubId: Int,
    val homeName: String,
    val awayClubId: Int,
    val awayName: String,
    val squadTier: String = CareerWorldDb.TIER_FIRST,
    val knockoutRules: Boolean = false,
    val seed: Long,
    val customHomePlayerIds: List<Int>? = null,
    val customAwayPlayerIds: List<Int>? = null,
    val competitionContextLabel: String? = null
)

data class BatchPlayerOutcome(
    val dbPlayerId: Int,
    val displayName: String,
    val isHome: Boolean,
    val isGk: Boolean,
    val goals: Int,
    val assists: Int,
    val yellowCards: Int,
    val redCards: Int,
    val rating: Double
)

data class BatchMatchOutcome(
    val id: String,
    val seed: Long,
    val homeGoals: Int,
    val awayGoals: Int,
    val homeXg: Double,
    val awayXg: Double,
    val wentToShootout: Boolean,
    val shootoutHomeGoals: Int,
    val shootoutAwayGoals: Int,
    val scorersHome: List<String>,
    val scorersAway: List<String>,
    val players: List<BatchPlayerOutcome>
)

object RustBatchSimulator {
    const val DEFAULT_AI_PRESET = "442_default"
    private const val CHUNK_SIZE = 24

    fun simulateBatch(context: Context, requests: List<BatchMatchRequest>): Map<String, BatchMatchOutcome> {
        if (requests.isEmpty() || !NativeMatchBridge.isAvailable()) return emptyMap()
        val perfEnabled = AppLogger.isEnabled()
        val startMs = if (perfEnabled) SystemClock.elapsedRealtime() else 0L
        val activeCareerId = CareerWorldDb.getActiveCareerId().orEmpty()
        val out = HashMap<String, BatchMatchOutcome>(requests.size)
        val snapshotsToSave = ArrayList<MatchSnapshotRecord>(requests.size)
        var totalPrepMs = 0L
        var totalRustMs = 0L

        var offset = 0
        while (offset < requests.size) {
            val end = (offset + CHUNK_SIZE).coerceAtMost(requests.size)
            val chunk = requests.subList(offset, end)
            offset = end

            val prepT0 = if (perfEnabled) SystemClock.elapsedRealtime() else 0L
            val prepared = ArrayList<Pair<BatchMatchRequest, PreparedMatchBundle>>(chunk.size)
            val inputsArr = JSONArray()
            for (req in chunk) {
                val bundle = runCatching {
                    MatchInputBuilder.prepareMatch(
                        context = context,
                        careerId = activeCareerId,
                        homeClubId = req.homeClubId,
                        homeClubName = req.homeName,
                        awayClubId = req.awayClubId,
                        awayClubName = req.awayName,
                        homePresetOverride = null,
                        awayPresetOverride = null,
                        knockoutRules = req.knockoutRules,
                        fixedSeed = req.seed,
                        fastBatchMode = true,
                        squadTier = req.squadTier,
                        aiHomeManager = true,
                        customHomePlayerIds = req.customHomePlayerIds,
                        customAwayPlayerIds = req.customAwayPlayerIds,
                        competitionContextLabel = req.competitionContextLabel
                    )
                }.getOrNull() ?: continue
                prepared.add(req to bundle)
                inputsArr.put(JSONObject(bundle.matchInputJson))
            }
            if (perfEnabled) totalPrepMs += (SystemClock.elapsedRealtime() - prepT0)
            if (prepared.isEmpty()) continue

            val rustT0 = if (perfEnabled) SystemClock.elapsedRealtime() else 0L
            val raw = runCatching { NativeMatchBridge.nativeSimulateBatchJson(inputsArr.toString()) }.getOrNull()
                ?: continue
            if (perfEnabled) totalRustMs += (SystemClock.elapsedRealtime() - rustT0)
            val parsed = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            val results = parsed.optJSONArray("results") ?: continue

            val byMatchId = prepared.associateBy { it.second.matchId }
            val count = minOf(results.length(), prepared.size)
            for (i in 0 until count) {
                val res = results.optJSONObject(i) ?: continue
                if (!res.optBoolean("ok", true)) continue
                val sum = res.optJSONObject("summary") ?: continue
                val h = sum.optJSONObject("home") ?: continue
                val a = sum.optJSONObject("away") ?: continue
                val resMatchId = sum.optString("matchId", res.optString("matchId", ""))
                val pair = if (resMatchId.isNotBlank()) {
                    byMatchId[resMatchId]
                } else {
                    prepared[i]
                }
                if (pair == null) {
                    AppLogger.w("RUST_BATCH", "Unmatched batch result matchId=$resMatchId at index=$i; skipping")
                    continue
                }
                val req = pair.first
                val bundle = pair.second

                val hg = h.optInt("goals", 0)
                val ag = a.optInt("goals", 0)
                val hxg = Math.round(h.optDouble("xg", hg.toDouble()) * 100.0) / 100.0
                val axg = Math.round(a.optDouble("xg", ag.toDouble()) * 100.0) / 100.0
                val wentPen = sum.optBoolean("wentToShootout", false)
                val penH = if (sum.has("shootoutHomeGoals") && !sum.isNull("shootoutHomeGoals")) sum.optInt("shootoutHomeGoals", 0) else 0
                val penA = if (sum.has("shootoutAwayGoals") && !sum.isNull("shootoutAwayGoals")) sum.optInt("shootoutAwayGoals", 0) else 0

                val homeById = bundle.homePlayers.associateBy { it.enginePlayerId }
                val awayById = bundle.awayPlayers.associateBy { it.enginePlayerId }
                val playersOut = mutableListOf<BatchPlayerOutcome>()
                val scorersHome = mutableListOf<Pair<Int, String>>()
                val scorersAway = mutableListOf<Pair<Int, String>>()
                val minuteRng = Random(req.seed xor 0x5151L)

                // Extract real goal minutes from Rust match events when present
                val eventsArr = res.optJSONArray("events") ?: sum.optJSONArray("events")
                if (eventsArr != null) {
                    for (ei in 0 until eventsArr.length()) {
                        val ev = eventsArr.optJSONObject(ei) ?: continue
                        val evType = ev.optString("eventType", ev.optString("type", "")).uppercase()
                        if (evType != "GOAL") continue
                        val actorId = ev.optString("actorPlayerId", ev.optString("playerId", ""))
                        val lp = homeById[actorId] ?: awayById[actorId] ?: continue
                        val sideStr = ev.optString("side", "")
                        val isHomeGoal = if (sideStr.isNotBlank()) sideStr.equals("HOME", ignoreCase = true) else homeById.containsKey(actorId)
                        val min = ev.optInt("minute", (ev.optInt("gameSecond", 0) / 60).coerceAtLeast(1)).coerceIn(1, 125)
                        val label = "${lp.displayName} ($min')"
                        if (isHomeGoal) scorersHome.add(min to label) else scorersAway.add(min to label)
                    }
                }
                val hasRealGoalEvents = scorersHome.size == hg && scorersAway.size == ag
                if (!hasRealGoalEvents) {
                    scorersHome.clear()
                    scorersAway.clear()
                }

                val pArr = sum.optJSONArray("players")
                if (pArr != null) {
                    for (pi in 0 until pArr.length()) {
                        val po = pArr.optJSONObject(pi) ?: continue
                        val pid = po.optString("playerId", "")
                        val sideStr = po.optString("side", "")
                        val lp = homeById[pid] ?: awayById[pid] ?: continue
                        val isHome = if (sideStr.isNotBlank()) sideStr.equals("HOME", ignoreCase = true) else homeById.containsKey(pid)
                        val goals = po.optInt("goals", 0)
                        val assists = po.optInt("assists", 0)
                        val yc = po.optInt("yellowCards", 0)
                        val rc = if (po.optBoolean("sentOff", false)) 1 else 0
                        val rating = po.optDouble("rating", 6.5).coerceIn(4.0, 10.0)
                        val isGk = lp.positionVi.startsWith("TM") || lp.positionVi.contains("Thủ môn", ignoreCase = true)

                        playersOut.add(
                            BatchPlayerOutcome(
                                dbPlayerId = lp.playerId,
                                displayName = lp.displayName,
                                isHome = isHome,
                                isGk = isGk,
                                goals = goals,
                                assists = assists,
                                yellowCards = yc,
                                redCards = rc,
                                rating = (rating * 100.0).roundToInt() / 100.0
                            )
                        )
                        if (!hasRealGoalEvents) {
                            for (g in 0 until goals) {
                                val min = minuteRng.nextInt(2, 91)
                                val label = "${lp.displayName} ($min')"
                                if (isHome) scorersHome.add(min to label) else scorersAway.add(min to label)
                            }
                        }
                    }
                }

                out[req.id] = BatchMatchOutcome(
                    id = req.id,
                    seed = req.seed,
                    homeGoals = hg,
                    awayGoals = ag,
                    homeXg = hxg,
                    awayXg = axg,
                    wentToShootout = wentPen,
                    shootoutHomeGoals = penH,
                    shootoutAwayGoals = penA,
                    scorersHome = scorersHome.sortedBy { it.first }.map { it.second },
                    scorersAway = scorersAway.sortedBy { it.first }.map { it.second },
                    players = playersOut
                )
                if (activeCareerId.isNotBlank()) {
                    snapshotsToSave.add(
                        MatchSnapshotRecord(
                            fixtureId = req.id,
                            matchSeed = req.seed,
                            homeClubId = req.homeClubId,
                            awayClubId = req.awayClubId,
                            homeName = req.homeName,
                            awayName = req.awayName,
                            squadTier = req.squadTier,
                            knockout = req.knockoutRules,
                            homePlayerIds = bundle.homePlayers.map { it.playerId }.filter { it > 0 },
                            awayPlayerIds = bundle.awayPlayers.map { it.playerId }.filter { it > 0 },
                            homePreset = bundle.homePreset.name,
                            awayPreset = bundle.awayPreset.name,
                            homeFlags = bundle.homeInstructions.toTeamFlags(),
                            awayFlags = bundle.awayInstructions.toTeamFlags(),
                            competitionLabel = req.competitionContextLabel.orEmpty()
                        )
                    )
                }
            }
        }

        if (activeCareerId.isNotBlank() && snapshotsToSave.isNotEmpty()) {
            runCatching { CareerWorldDb.saveMatchSnapshotsBatch(context, activeCareerId, snapshotsToSave) }
                .onFailure { AppLogger.e("RUST_BATCH", "Failed to save match snapshots", it) }
        }
        if (perfEnabled) {
            val elapsed = SystemClock.elapsedRealtime() - startMs
            AppLogger.metric(
                "PERF",
                "rust_batch",
                "req=${requests.size} ok=${out.size} prep=${totalPrepMs}ms rust=${totalRustMs}ms total=${elapsed}ms"
            )
        }
        return out
    }
}
