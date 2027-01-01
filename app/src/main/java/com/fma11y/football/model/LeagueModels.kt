package com.fma11y.football.model

import com.fma11y.football.data.CareerWorldDb
import org.json.JSONArray
import org.json.JSONObject

enum class LeagueTableMode(val code: String, val labelVi: String) {
    OVERALL("overall", "Tổng quan"),
    HOME("home", "Sân nhà"),
    AWAY("away", "Sân khách"),
    FORM_5("form5", "Phong độ 5 trận"),
    XG_TABLE("xg", "Bảng xG (Điểm kỳ vọng)")
}

data class LeagueFixture(
    val id: String,
    val divisionId: String,
    val round: Int,
    val epochDay: Int,
    val dateLabelVi: String,
    val homeClubId: Int,
    val awayClubId: Int,
    val homeName: String,
    val awayName: String,
    var played: Boolean = false,
    var homeGoals: Int = 0,
    var awayGoals: Int = 0,
    var homeXg: Double = 0.0,
    var awayXg: Double = 0.0,
    val scorersHome: MutableList<String> = mutableListOf(),
    val scorersAway: MutableList<String> = mutableListOf(),
    var matchId: String = "",
    var matchSeed: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("divisionId", divisionId)
        put("round", round)
        put("epochDay", epochDay)
        put("dateLabelVi", dateLabelVi)
        put("homeClubId", homeClubId)
        put("awayClubId", awayClubId)
        put("homeName", homeName)
        put("awayName", awayName)
        put("played", played)
        put("homeGoals", homeGoals)
        put("awayGoals", awayGoals)
        put("homeXg", homeXg)
        put("awayXg", awayXg)
        put("scorersHome", JSONArray(scorersHome))
        put("scorersAway", JSONArray(scorersAway))
        put("matchId", matchId)
        put("matchSeed", matchSeed)
    }

    companion object {
        fun fromJson(o: JSONObject): LeagueFixture {
            val sh = mutableListOf<String>()
            val sa = mutableListOf<String>()
            o.optJSONArray("scorersHome")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i, "").takeIf { it.isNotBlank() }?.let { sh.add(it) }
            }
            o.optJSONArray("scorersAway")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i, "").takeIf { it.isNotBlank() }?.let { sa.add(it) }
            }
            return LeagueFixture(
                id = o.optString("id", ""),
                divisionId = o.optString("divisionId", ""),
                round = o.optInt("round", 1),
                epochDay = o.optInt("epochDay", 0),
                dateLabelVi = o.optString("dateLabelVi", ""),
                homeClubId = o.optInt("homeClubId", -1),
                awayClubId = o.optInt("awayClubId", -1),
                homeName = o.optString("homeName", ""),
                awayName = o.optString("awayName", ""),
                played = o.optBoolean("played", false),
                homeGoals = o.optInt("homeGoals", 0),
                awayGoals = o.optInt("awayGoals", 0),
                homeXg = o.optDouble("homeXg", 0.0),
                awayXg = o.optDouble("awayXg", 0.0),
                scorersHome = sh,
                scorersAway = sa,
                matchId = o.optString("matchId", ""),
                matchSeed = o.optLong("matchSeed", 0L)
            )
        }
    }
}

data class LeaguePlayerStat(
    val playerId: Int,
    val playerName: String,
    val clubId: Int,
    val clubName: String,
    var appearances: Int = 0,
    var goals: Int = 0,
    var assists: Int = 0,
    var cleanSheets: Int = 0,
    var yellowCards: Int = 0,
    var redCards: Int = 0,
    var ratingSum: Double = 0.0
) {
    val avgRating: Double get() = if (appearances > 0) ratingSum / appearances else 0.0

    fun toJson(): JSONObject = JSONObject().apply {
        put("playerId", playerId)
        put("playerName", playerName)
        put("clubId", clubId)
        put("clubName", clubName)
        put("appearances", appearances)
        put("goals", goals)
        put("assists", assists)
        put("cleanSheets", cleanSheets)
        put("yellowCards", yellowCards)
        put("redCards", redCards)
        put("ratingSum", ratingSum)
    }

    companion object {
        fun fromJson(o: JSONObject): LeaguePlayerStat = LeaguePlayerStat(
            playerId = o.optInt("playerId", -1),
            playerName = o.optString("playerName", ""),
            clubId = o.optInt("clubId", -1),
            clubName = o.optString("clubName", ""),
            appearances = o.optInt("appearances", 0),
            goals = o.optInt("goals", 0),
            assists = o.optInt("assists", 0),
            cleanSheets = o.optInt("cleanSheets", 0),
            yellowCards = o.optInt("yellowCards", 0),
            redCards = o.optInt("redCards", 0),
            ratingSum = o.optDouble("ratingSum", 0.0)
        )
    }
}

data class LeagueStandingRow(
    val position: Int,
    val clubId: Int,
    val clubName: String,
    val played: Int,
    val won: Int,
    val drawn: Int,
    val lost: Int,
    val gf: Int,
    val ga: Int,
    val pts: Int,
    val xgFor: Double,
    val xgAgainst: Double,
    val xPts: Double,
    val form: List<String>,
    val zoneTag: String,
    val homePlayed: Int,
    val homeWon: Int,
    val homeDrawn: Int,
    val homeLost: Int,
    val homeGf: Int,
    val homeGa: Int,
    val awayPlayed: Int,
    val awayWon: Int,
    val awayDrawn: Int,
    val awayLost: Int,
    val awayGf: Int,
    val awayGa: Int
) {
    val gd: Int get() = gf - ga
    val homePts: Int get() = homeWon * 3 + homeDrawn
    val awayPts: Int get() = awayWon * 3 + awayDrawn
}

data class LeagueRulesSummary(
    val divisionId: String,
    val divisionName: String,
    val tier: Int,
    val clubCount: Int,
    val totalRounds: Int,
    val usesHeadToHead: Boolean,
    val tiebreakersVi: List<String>,
    val clSpots: Int,
    val elSpots: Int,
    val promoSpots: Int,
    val playoffSpots: Int,
    val relegationSpots: Int,
    val legs: Int = 2,
    val tieBreakerCodes: List<String> = listOf("gd", "gf", "h2h", "wins"),
    val relegPlayoffSpots: Int = 0,
    val seasonWindowVi: String = "",
    val transferWindowsVi: List<String> = emptyList(),
    val registrationRuleVi: String = "",
    val disciplineRuleVi: String = "",
    val cupSummaryVi: String = "",
    val prizeUnitGbp: Int = 0,
    val ruleSourceLabel: String = "Chuẩn Ngoại hạng Anh"
)

data class LeagueSeasonState(
    val divisionId: String,
    val divisionName: String,
    val seasonYear: Int,
    val totalRounds: Int,
    val clubIds: List<Int>,
    val fixtures: MutableList<LeagueFixture> = mutableListOf(),
    val playerStats: MutableMap<Int, LeaguePlayerStat> = mutableMapOf(),
    val squadTier: String = CareerWorldDb.TIER_FIRST
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("divisionId", divisionId)
        put("divisionName", divisionName)
        put("seasonYear", seasonYear)
        put("totalRounds", totalRounds)
        put("squadTier", squadTier)
        put("clubIds", JSONArray(clubIds))
        val fArr = JSONArray()
        fixtures.forEach { fArr.put(it.toJson()) }
        put("fixtures", fArr)
        val pArr = JSONArray()
        playerStats.values.forEach { pArr.put(it.toJson()) }
        put("playerStats", pArr)
    }

    companion object {
        fun fromJson(o: JSONObject): LeagueSeasonState {
            val cIds = mutableListOf<Int>()
            o.optJSONArray("clubIds")?.let { arr ->
                for (i in 0 until arr.length()) cIds.add(arr.optInt(i, -1))
            }
            val fx = mutableListOf<LeagueFixture>()
            o.optJSONArray("fixtures")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { fx.add(LeagueFixture.fromJson(it)) }
            }
            val ps = mutableMapOf<Int, LeaguePlayerStat>()
            o.optJSONArray("playerStats")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let {
                        val st = LeaguePlayerStat.fromJson(it)
                        if (st.playerId > 0) ps[st.playerId] = st
                    }
                }
            }
            return LeagueSeasonState(
                divisionId = o.optString("divisionId", ""),
                divisionName = o.optString("divisionName", ""),
                seasonYear = o.optInt("seasonYear", 2026),
                totalRounds = o.optInt("totalRounds", 38),
                clubIds = cIds,
                fixtures = fx,
                playerStats = ps,
                squadTier = o.optString("squadTier", CareerWorldDb.TIER_FIRST)
            )
        }
    }
}
