package com.fma11y.football.engine

import android.content.Context
import com.fma11y.football.data.AppLogger
import com.fma11y.football.model.LivePlayerState
import com.fma11y.football.model.LiveTeamStats
import com.fma11y.football.model.LiveTimelineEvent
import com.fma11y.football.model.RenderedCommentary
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class LiveMatchUiSnapshot(
    val matchId: String,
    val phaseName: String,
    val isPaused: Boolean,
    val homeGoals: Int,
    val awayGoals: Int,
    val wentToShootout: Boolean,
    val shootoutHomeGoals: Int,
    val shootoutAwayGoals: Int,
    val currentNativePeriod: Int,
    val currentGameMinute: Int,
    val currentMinuteLabel: String,
    val fallbackMinute: Int,
    val fallbackSeq: Int,
    val subsUsed: Int,
    val subWindowsUsed: Int,
    val activeTabIndex: Int,
    val ratingTeamIsHome: Boolean,
    val reportSaved: Boolean,
    val instructionsFlags: Long,
    val usingNativeEngine: Boolean,
    val nativeCheckpointFile: String,
    val homeStats: LiveTeamStats,
    val awayStats: LiveTeamStats,
    val homePlayers: List<LivePlayerState>,
    val awayPlayers: List<LivePlayerState>,
    val timelineEvents: List<LiveTimelineEvent>,
    val commentaryFeed: List<RenderedCommentary>,
    val inMatchInjuryKinds: Map<Int, String>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("matchId", matchId)
        put("phaseName", phaseName)
        put("isPaused", isPaused)
        put("homeGoals", homeGoals)
        put("awayGoals", awayGoals)
        put("wentToShootout", wentToShootout)
        put("shootoutHomeGoals", shootoutHomeGoals)
        put("shootoutAwayGoals", shootoutAwayGoals)
        put("currentNativePeriod", currentNativePeriod)
        put("currentGameMinute", currentGameMinute)
        put("currentMinuteLabel", currentMinuteLabel)
        put("fallbackMinute", fallbackMinute)
        put("fallbackSeq", fallbackSeq)
        put("subsUsed", subsUsed)
        put("subWindowsUsed", subWindowsUsed)
        put("activeTabIndex", activeTabIndex)
        put("ratingTeamIsHome", ratingTeamIsHome)
        put("reportSaved", reportSaved)
        put("instructionsFlags", instructionsFlags)
        put("usingNativeEngine", usingNativeEngine)
        put("nativeCheckpointFile", nativeCheckpointFile)
        put("homeStats", statsToJson(homeStats))
        put("awayStats", statsToJson(awayStats))
        put("homePlayers", JSONArray().apply { homePlayers.forEach { put(playerToJson(it)) } })
        put("awayPlayers", JSONArray().apply { awayPlayers.forEach { put(playerToJson(it)) } })
        put("timelineEvents", JSONArray().apply {
            timelineEvents.forEach { ev ->
                put(JSONObject().apply {
                    put("minuteLabel", ev.minuteLabel)
                    put("side", ev.side)
                    put("kind", ev.kind)
                    put("summaryVi", ev.summaryVi)
                })
            }
        })
        put("commentaryFeed", JSONArray().apply {
            commentaryFeed.takeLast(250).forEach { c ->
                put(JSONObject().apply {
                    put("sequence", c.sequence)
                    put("minuteLabel", c.minuteLabel)
                    put("text", c.text)
                    put("priority", c.priority)
                    put("soundGroup", c.soundGroup)
                    put("waitOnSound", c.waitOnSound)
                    put("isMajorEvent", c.isMajorEvent)
                    put("isMinorInjury", c.isMinorInjury)
                    put("isStoppage", c.isStoppage)
                })
            }
        })
        put("inMatchInjuryKinds", JSONObject().apply {
            inMatchInjuryKinds.forEach { (k, v) -> put(k.toString(), v) }
        })
    }

    companion object {
        private fun statsToJson(s: LiveTeamStats): JSONObject = JSONObject().apply {
            put("shots", s.shots)
            put("shotsOnTarget", s.shotsOnTarget)
            put("shotsOffTarget", s.shotsOffTarget)
            put("shotsBlocked", s.shotsBlocked)
            put("saves", s.saves)
            put("corners", s.corners)
            put("fouls", s.fouls)
            put("offsides", s.offsides)
            put("yellowCards", s.yellowCards)
            put("redCards", s.redCards)
            put("passesAttempted", s.passesAttempted)
            put("passesCompleted", s.passesCompleted)
            put("possessionTicks", s.possessionTicks)
            if (s.possessionPctOverride != null) put("possessionPctOverride", s.possessionPctOverride)
            put("xg", s.xg)
            put("zoneDefTicks", s.zoneDefTicks)
            put("zoneMidTicks", s.zoneMidTicks)
            put("zoneAttTicks", s.zoneAttTicks)
        }

        private fun statsFromJson(o: JSONObject?): LiveTeamStats {
            if (o == null) return LiveTeamStats()
            return LiveTeamStats(
                shots = o.optInt("shots", 0),
                shotsOnTarget = o.optInt("shotsOnTarget", 0),
                shotsOffTarget = o.optInt("shotsOffTarget", 0),
                shotsBlocked = o.optInt("shotsBlocked", 0),
                saves = o.optInt("saves", 0),
                corners = o.optInt("corners", 0),
                fouls = o.optInt("fouls", 0),
                offsides = o.optInt("offsides", 0),
                yellowCards = o.optInt("yellowCards", 0),
                redCards = o.optInt("redCards", 0),
                passesAttempted = o.optInt("passesAttempted", 0),
                passesCompleted = o.optInt("passesCompleted", 0),
                possessionTicks = o.optInt("possessionTicks", 1),
                possessionPctOverride = if (o.has("possessionPctOverride") && !o.isNull("possessionPctOverride")) {
                    o.optDouble("possessionPctOverride")
                } else null,
                xg = o.optDouble("xg", 0.0),
                zoneDefTicks = o.optInt("zoneDefTicks", 1),
                zoneMidTicks = o.optInt("zoneMidTicks", 2),
                zoneAttTicks = o.optInt("zoneAttTicks", 1)
            )
        }

        private fun playerToJson(p: LivePlayerState): JSONObject = JSONObject().apply {
            put("playerId", p.playerId)
            put("enginePlayerId", p.enginePlayerId)
            put("displayName", p.displayName)
            put("positionVi", p.positionVi)
            put("slotIndex", p.slotIndex)
            put("ca", p.ca)
            put("fitnessPct", p.fitnessPct)
            put("rating", p.rating)
            put("goals", p.goals)
            put("assists", p.assists)
            put("yellowCards", p.yellowCards)
            put("sentOff", p.sentOff)
            put("injured", p.injured)
            put("onPitch", p.onPitch)
            put("subbedOff", p.subbedOff)
            put("distanceM", p.distanceM)
            put("moraleDelta", p.moraleDelta)
            put("hasNativeMoraleDelta", p.hasNativeMoraleDelta)
            put("suspendedNextMatch", p.suspendedNextMatch)
            put("enteredMinute", p.enteredMinute)
            put("exitedMinute", p.exitedMinute)
        }

        private fun playersFromJson(arr: JSONArray?): List<LivePlayerState> {
            val out = mutableListOf<LivePlayerState>()
            if (arr == null) return out
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    LivePlayerState(
                        playerId = o.optInt("playerId", 0),
                        enginePlayerId = o.optString("enginePlayerId", ""),
                        displayName = o.optString("displayName", ""),
                        positionVi = o.optString("positionVi", ""),
                        slotIndex = o.optInt("slotIndex", -1),
                        ca = o.optInt("ca", 80),
                        fitnessPct = o.optInt("fitnessPct", 100),
                        rating = o.optDouble("rating", 6.5),
                        goals = o.optInt("goals", 0),
                        assists = o.optInt("assists", 0),
                        yellowCards = o.optInt("yellowCards", 0),
                        sentOff = o.optBoolean("sentOff", false),
                        injured = o.optBoolean("injured", false),
                        onPitch = o.optBoolean("onPitch", true),
                        subbedOff = o.optBoolean("subbedOff", false),
                        distanceM = o.optDouble("distanceM", 0.0),
                        moraleDelta = o.optInt("moraleDelta", 0),
                        hasNativeMoraleDelta = o.optBoolean("hasNativeMoraleDelta", false),
                        suspendedNextMatch = o.optBoolean("suspendedNextMatch", false),
                        enteredMinute = o.optInt("enteredMinute", 0),
                        exitedMinute = o.optInt("exitedMinute", -1)
                    )
                )
            }
            return out
        }

        fun fromJson(o: JSONObject): LiveMatchUiSnapshot {
            val events = mutableListOf<LiveTimelineEvent>()
            o.optJSONArray("timelineEvents")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val eo = arr.optJSONObject(i) ?: continue
                    events.add(
                        LiveTimelineEvent(
                            minuteLabel = eo.optString("minuteLabel", "0'"),
                            side = eo.optString("side", "HOME"),
                            kind = eo.optString("kind", ""),
                            summaryVi = eo.optString("summaryVi", "")
                        )
                    )
                }
            }
            val comm = mutableListOf<RenderedCommentary>()
            o.optJSONArray("commentaryFeed")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val co = arr.optJSONObject(i) ?: continue
                    comm.add(
                        RenderedCommentary(
                            sequence = co.optInt("sequence", 0),
                            minuteLabel = co.optString("minuteLabel", "0'"),
                            text = co.optString("text", ""),
                            priority = co.optInt("priority", 0),
                            soundGroup = co.optString("soundGroup", ""),
                            waitOnSound = co.optBoolean("waitOnSound", false),
                            isMajorEvent = co.optBoolean("isMajorEvent", false),
                            isMinorInjury = co.optBoolean("isMinorInjury", false),
                            isStoppage = co.optBoolean("isStoppage", false)
                        )
                    )
                }
            }
            val injuries = mutableMapOf<Int, String>()
            o.optJSONObject("inMatchInjuryKinds")?.let { injObj ->
                val keys = injObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val pid = k.toIntOrNull() ?: continue
                    injuries[pid] = injObj.optString(k, "")
                }
            }
            return LiveMatchUiSnapshot(
                matchId = o.optString("matchId", ""),
                phaseName = o.optString("phaseName", "PRE_MATCH"),
                isPaused = o.optBoolean("isPaused", true),
                homeGoals = o.optInt("homeGoals", 0),
                awayGoals = o.optInt("awayGoals", 0),
                wentToShootout = o.optBoolean("wentToShootout", false),
                shootoutHomeGoals = o.optInt("shootoutHomeGoals", 0),
                shootoutAwayGoals = o.optInt("shootoutAwayGoals", 0),
                currentNativePeriod = o.optInt("currentNativePeriod", 1),
                currentGameMinute = o.optInt("currentGameMinute", 0),
                currentMinuteLabel = o.optString("currentMinuteLabel", "0'"),
                fallbackMinute = o.optInt("fallbackMinute", 0),
                fallbackSeq = o.optInt("fallbackSeq", 1),
                subsUsed = o.optInt("subsUsed", 0),
                subWindowsUsed = o.optInt("subWindowsUsed", 0),
                activeTabIndex = o.optInt("activeTabIndex", 0),
                ratingTeamIsHome = o.optBoolean("ratingTeamIsHome", true),
                reportSaved = o.optBoolean("reportSaved", false),
                instructionsFlags = o.optLong("instructionsFlags", 0L),
                usingNativeEngine = o.optBoolean("usingNativeEngine", false),
                nativeCheckpointFile = o.optString("nativeCheckpointFile", ""),
                homeStats = statsFromJson(o.optJSONObject("homeStats")),
                awayStats = statsFromJson(o.optJSONObject("awayStats")),
                homePlayers = playersFromJson(o.optJSONArray("homePlayers")),
                awayPlayers = playersFromJson(o.optJSONArray("awayPlayers")),
                timelineEvents = events,
                commentaryFeed = comm,
                inMatchInjuryKinds = injuries
            )
        }
    }
}

/**
 * Persists and restores live match state (both Rust DES checkpoint JSON and Kotlin UI snapshot)
 * into app cache storage so configuration changes and process death never reset an active match.
 */
object LiveMatchCheckpointStore {
    private const val DIR_NAME = "live_match_checkpoints"

    private fun checkpointDir(context: Context): File {
        val dir = File(context.cacheDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun save(
        context: Context,
        matchId: String,
        nativeCheckpointJson: String?,
        snapshot: LiveMatchUiSnapshot
    ): String? = runCatching {
        val safeKey = matchId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "active_match" }
        val dir = checkpointDir(context)
        var rustPath = ""
        if (!nativeCheckpointJson.isNullOrBlank()) {
            val rustFile = File(dir, "${safeKey}_rust.json")
            rustFile.writeText(nativeCheckpointJson, Charsets.UTF_8)
            rustPath = rustFile.absolutePath
        }
        val uiFile = File(dir, "${safeKey}_ui.json")
        val finalSnap = snapshot.copy(nativeCheckpointFile = rustPath)
        uiFile.writeText(finalSnap.toJson().toString(), Charsets.UTF_8)
        uiFile.absolutePath
    }.onFailure {
        AppLogger.e("LIVE_MATCH", "Failed to save match checkpoint", it)
    }.getOrNull()

    fun load(uiFilePath: String): Pair<LiveMatchUiSnapshot, String?>? = runCatching {
        val uiFile = File(uiFilePath)
        if (!uiFile.exists()) return null
        val snap = LiveMatchUiSnapshot.fromJson(JSONObject(uiFile.readText(Charsets.UTF_8)))
        val rustJson = if (snap.nativeCheckpointFile.isNotBlank()) {
            val rf = File(snap.nativeCheckpointFile)
            if (rf.exists()) rf.readText(Charsets.UTF_8) else null
        } else null
        snap to rustJson
    }.onFailure {
        AppLogger.e("LIVE_MATCH", "Failed to load match checkpoint from $uiFilePath", it)
    }.getOrNull()

    fun delete(uiFilePath: String?) {
        if (uiFilePath.isNullOrBlank()) return
        runCatching {
            val uiFile = File(uiFilePath)
            if (uiFile.exists()) {
                val rustPath = runCatching {
                    JSONObject(uiFile.readText(Charsets.UTF_8)).optString("nativeCheckpointFile", "")
                }.getOrDefault("")
                if (rustPath.isNotBlank()) File(rustPath).delete()
                uiFile.delete()
            }
        }
    }
}
