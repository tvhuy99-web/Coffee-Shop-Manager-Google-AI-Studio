package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

data class LivePlayerState(
    val playerId: Int,
    val enginePlayerId: String,
    val displayName: String,
    var positionVi: String,
    var slotIndex: Int,
    val ca: Int,
    var fitnessPct: Int = 100,
    var rating: Double = 6.5,
    var goals: Int = 0,
    var assists: Int = 0,
    var yellowCards: Int = 0,
    var sentOff: Boolean = false,
    var injured: Boolean = false,
    var onPitch: Boolean = true,
    var subbedOff: Boolean = false,
    var distanceM: Double = 0.0,
    var moraleDelta: Int = 0,
    var hasNativeMoraleDelta: Boolean = false,
    var suspendedNextMatch: Boolean = false,
    var enteredMinute: Int = 0,
    var exitedMinute: Int = -1
)

data class LiveTeamStats(
    var shots: Int = 0,
    var shotsOnTarget: Int = 0,
    var shotsOffTarget: Int = 0,
    var shotsBlocked: Int = 0,
    var saves: Int = 0,
    var corners: Int = 0,
    var fouls: Int = 0,
    var offsides: Int = 0,
    var yellowCards: Int = 0,
    var redCards: Int = 0,
    var passesAttempted: Int = 0,
    var passesCompleted: Int = 0,
    var possessionTicks: Int = 1,
    var possessionPctOverride: Double? = null,
    var xg: Double = 0.0,
    var zoneDefTicks: Int = 1,
    var zoneMidTicks: Int = 2,
    var zoneAttTicks: Int = 1
) {
    fun zonePercentages(): Triple<Int, Int, Int> {
        val total = (zoneDefTicks + zoneMidTicks + zoneAttTicks).coerceAtLeast(1)
        val def = (zoneDefTicks * 100) / total
        val att = (zoneAttTicks * 100) / total
        val mid = (100 - def - att).coerceAtLeast(0)
        return Triple(def, mid, att)
    }
}

data class LiveTimelineEvent(
    val minuteLabel: String,
    val side: String,
    val kind: String,
    val summaryVi: String
)

data class SavedMatchReport(
    val matchId: String,
    val homeClubId: Int,
    val awayClubId: Int,
    val homeName: String,
    val awayName: String,
    val homeGoals: Int,
    val awayGoals: Int,
    val refereeName: String,
    val stadiumName: String,
    val attendance: Int,
    val weatherVi: String,
    val timelineSummary: String,
    val statsSummary: String,
    val playedAtMillis: Long,
    val isInternational: Boolean = false,
    val squadTier: String = "FIRST",
    val fixtureId: String = "",
    val homeXg: Double = -1.0,
    val awayXg: Double = -1.0,
    val scorersHome: List<String> = emptyList(),
    val scorersAway: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("matchId", matchId)
        put("homeClubId", homeClubId)
        put("awayClubId", awayClubId)
        put("homeName", homeName)
        put("awayName", awayName)
        put("homeGoals", homeGoals)
        put("awayGoals", awayGoals)
        put("refereeName", refereeName)
        put("stadiumName", stadiumName)
        put("attendance", attendance)
        put("weatherVi", weatherVi)
        put("timelineSummary", timelineSummary)
        put("statsSummary", statsSummary)
        put("playedAtMillis", playedAtMillis)
        put("isInternational", isInternational)
        put("squadTier", squadTier)
        put("fixtureId", fixtureId)
        put("homeXg", homeXg)
        put("awayXg", awayXg)
        put("scorersHome", JSONArray(scorersHome))
        put("scorersAway", JSONArray(scorersAway))
    }

    companion object {
        fun fromJson(obj: JSONObject?): SavedMatchReport? {
            if (obj == null) return null
            val id = obj.optString("matchId", "")
            if (id.isBlank()) return null
            val sh = mutableListOf<String>()
            obj.optJSONArray("scorersHome")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "")
                    if (v.isNotBlank()) sh.add(v)
                }
            }
            val sa = mutableListOf<String>()
            obj.optJSONArray("scorersAway")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "")
                    if (v.isNotBlank()) sa.add(v)
                }
            }
            return SavedMatchReport(
                matchId = id,
                homeClubId = obj.optInt("homeClubId", -1),
                awayClubId = obj.optInt("awayClubId", -1),
                homeName = obj.optString("homeName", "Đội chủ nhà"),
                awayName = obj.optString("awayName", "Đội khách"),
                homeGoals = obj.optInt("homeGoals", 0),
                awayGoals = obj.optInt("awayGoals", 0),
                refereeName = obj.optString("refereeName", "Trọng tài chính"),
                stadiumName = obj.optString("stadiumName", "Sân vận động chính"),
                attendance = obj.optInt("attendance", 15000),
                weatherVi = obj.optString("weatherVi", "Trời quang"),
                timelineSummary = obj.optString("timelineSummary", ""),
                statsSummary = obj.optString("statsSummary", ""),
                playedAtMillis = obj.optLong("playedAtMillis", 0L),
                isInternational = obj.optBoolean("isInternational", false),
                squadTier = obj.optString("squadTier", "FIRST"),
                fixtureId = obj.optString("fixtureId", ""),
                homeXg = obj.optDouble("homeXg", -1.0),
                awayXg = obj.optDouble("awayXg", -1.0),
                scorersHome = sh,
                scorersAway = sa
            )
        }
    }
}
