package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

data class ContinentalCompRule(
    val id: String,
    val confed: String,
    val nameVi: String,
    val tier: Int,
    val format: String,
    val teams: Int,
    val prizeChampionGbp: Long
)

data class CupMatch(
    val id: String,
    val roundIndex: Int,
    val roundNameVi: String,
    val epochDay: Int,
    val dateLabelVi: String,
    val homeClubId: Int,
    val awayClubId: Int,
    val homeName: String,
    val awayName: String,
    var played: Boolean = false,
    var homeGoals: Int = 0,
    var awayGoals: Int = 0,
    var decidedOnPenalties: Boolean = false,
    var penHome: Int = 0,
    var penAway: Int = 0,
    var winnerClubId: Int = -1,
    val scorersHome: MutableList<String> = mutableListOf(),
    val scorersAway: MutableList<String> = mutableListOf(),
    var matchSeed: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("roundIndex", roundIndex)
        put("roundNameVi", roundNameVi)
        put("epochDay", epochDay)
        put("dateLabelVi", dateLabelVi)
        put("homeClubId", homeClubId)
        put("awayClubId", awayClubId)
        put("homeName", homeName)
        put("awayName", awayName)
        put("played", played)
        put("homeGoals", homeGoals)
        put("awayGoals", awayGoals)
        put("decidedOnPenalties", decidedOnPenalties)
        put("penHome", penHome)
        put("penAway", penAway)
        put("winnerClubId", winnerClubId)
        put("scorersHome", JSONArray(scorersHome))
        put("scorersAway", JSONArray(scorersAway))
        put("matchSeed", matchSeed)
    }

    companion object {
        fun fromJson(o: JSONObject): CupMatch {
            val sh = mutableListOf<String>()
            val sa = mutableListOf<String>()
            o.optJSONArray("scorersHome")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i, "").takeIf { it.isNotBlank() }?.let { sh.add(it) }
            }
            o.optJSONArray("scorersAway")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i, "").takeIf { it.isNotBlank() }?.let { sa.add(it) }
            }
            return CupMatch(
                id = o.optString("id", ""),
                roundIndex = o.optInt("roundIndex", 0),
                roundNameVi = o.optString("roundNameVi", ""),
                epochDay = o.optInt("epochDay", 0),
                dateLabelVi = o.optString("dateLabelVi", ""),
                homeClubId = o.optInt("homeClubId", -1),
                awayClubId = o.optInt("awayClubId", -1),
                homeName = o.optString("homeName", ""),
                awayName = o.optString("awayName", ""),
                played = o.optBoolean("played", false),
                homeGoals = o.optInt("homeGoals", 0),
                awayGoals = o.optInt("awayGoals", 0),
                decidedOnPenalties = o.optBoolean("decidedOnPenalties", false),
                penHome = o.optInt("penHome", 0),
                penAway = o.optInt("penAway", 0),
                winnerClubId = o.optInt("winnerClubId", -1),
                scorersHome = sh,
                scorersAway = sa,
                matchSeed = o.optLong("matchSeed", 0L)
            )
        }
    }
}

data class CupCompetitionState(
    val compId: String,
    val nameVi: String,
    val isContinental: Boolean,
    val squadTier: String,
    val seasonYear: Int,
    val formatSummaryVi: String,
    val prizeChampionGbp: Long,
    val participantIds: List<Int>,
    val matches: MutableList<CupMatch> = mutableListOf(),
    var championClubId: Int = -1,
    var championName: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("compId", compId)
        put("nameVi", nameVi)
        put("isContinental", isContinental)
        put("squadTier", squadTier)
        put("seasonYear", seasonYear)
        put("formatSummaryVi", formatSummaryVi)
        put("prizeChampionGbp", prizeChampionGbp)
        put("participantIds", JSONArray(participantIds))
        val mArr = JSONArray()
        matches.forEach { mArr.put(it.toJson()) }
        put("matches", mArr)
        put("championClubId", championClubId)
        put("championName", championName)
    }

    companion object {
        fun fromJson(o: JSONObject): CupCompetitionState {
            val pIds = mutableListOf<Int>()
            o.optJSONArray("participantIds")?.let { arr ->
                for (i in 0 until arr.length()) pIds.add(arr.optInt(i, -1))
            }
            val ms = mutableListOf<CupMatch>()
            o.optJSONArray("matches")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { ms.add(CupMatch.fromJson(it)) }
            }
            return CupCompetitionState(
                compId = o.optString("compId", ""),
                nameVi = o.optString("nameVi", ""),
                isContinental = o.optBoolean("isContinental", false),
                squadTier = o.optString("squadTier", "FIRST"),
                seasonYear = o.optInt("seasonYear", 2026),
                formatSummaryVi = o.optString("formatSummaryVi", ""),
                prizeChampionGbp = o.optLong("prizeChampionGbp", 0L),
                participantIds = pIds,
                matches = ms,
                championClubId = o.optInt("championClubId", -1),
                championName = o.optString("championName", "")
            )
        }
    }
}
