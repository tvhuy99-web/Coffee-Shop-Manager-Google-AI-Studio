package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

data class NationMeta(
    val id: Int,
    val code: String,
    val name: String,
    val nameVi: String,
    val continentId: Int,
    val continentLabelVi: String,
    val reputation: Int,
    val stadiumId: Int,
    val fifaPoints: Double
)

data class InternationalCompetitionRule(
    val id: String,
    val nameVi: String,
    val shortNameVi: String,
    val scope: String,
    val continentId: Int,
    val cycleYears: Int,
    val anchorYear: Int,
    val startMonth: Int,
    val startDay: Int,
    val teamCount: Int,
    val groupCount: Int,
    val groupSize: Int,
    val advancePerGroup: Int,
    val hasPlayoff: Boolean,
    val playoffLegs: Int,
    val knockoutLegs: Int,
    val awayGoalsRule: Boolean,
    val hasThirdPlace: Boolean,
    val maxAge: Int,
    val squadSize: Int,
    val fifaWeight: Int,
    val tiebreakers: List<String>,
    val memberCodes: List<String>,
    val rulesSummaryVi: String
)

data class InternationalStandingRow(
    val nationId: Int,
    val nationCode: String,
    val nationName: String,
    val groupName: String,
    val played: Int,
    val won: Int,
    val drawn: Int,
    val lost: Int,
    val gf: Int,
    val ga: Int,
    val points: Int
) {
    val gd: Int get() = gf - ga
}

data class InternationalFixture(
    val id: String,
    val competitionId: String,
    val competitionNameVi: String,
    val editionYear: Int,
    val stageCode: String,
    val stageNameVi: String,
    val groupName: String,
    val roundNumber: Int,
    val legNumber: Int,
    val pairId: String,
    val epochDay: Int,
    val dateLabelVi: String,
    val homeNationId: Int,
    val homeNationCode: String,
    val homeNationName: String,
    val awayNationId: Int,
    val awayNationCode: String,
    val awayNationName: String,
    val knockoutRules: Boolean,
    val maxAge: Int,
    val fifaWeight: Int,
    var played: Boolean = false,
    var homeGoals: Int = 0,
    var awayGoals: Int = 0,
    var wentToShootout: Boolean = false,
    var shootoutHomeGoals: Int = 0,
    var shootoutAwayGoals: Int = 0,
    val scorersHome: MutableList<String> = mutableListOf(),
    val scorersAway: MutableList<String> = mutableListOf(),
    var matchSeed: Long = 0L,
    val homeSquadPlayerIds: MutableList<Int> = mutableListOf(),
    val awaySquadPlayerIds: MutableList<Int> = mutableListOf()
) {
    fun scoreLabel(): String {
        if (!played) return "Chưa đá"
        val base = "$homeGoals - $awayGoals"
        return if (wentToShootout) "$base (Pen $shootoutHomeGoals-$shootoutAwayGoals)" else base
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("competitionId", competitionId)
        put("competitionNameVi", competitionNameVi)
        put("editionYear", editionYear)
        put("stageCode", stageCode)
        put("stageNameVi", stageNameVi)
        put("groupName", groupName)
        put("roundNumber", roundNumber)
        put("legNumber", legNumber)
        put("pairId", pairId)
        put("epochDay", epochDay)
        put("dateLabelVi", dateLabelVi)
        put("homeNationId", homeNationId)
        put("homeNationCode", homeNationCode)
        put("homeNationName", homeNationName)
        put("awayNationId", awayNationId)
        put("awayNationCode", awayNationCode)
        put("awayNationName", awayNationName)
        put("knockoutRules", knockoutRules)
        put("maxAge", maxAge)
        put("fifaWeight", fifaWeight)
        put("played", played)
        put("homeGoals", homeGoals)
        put("awayGoals", awayGoals)
        put("wentToShootout", wentToShootout)
        put("shootoutHomeGoals", shootoutHomeGoals)
        put("shootoutAwayGoals", shootoutAwayGoals)
        put("scorersHome", JSONArray(scorersHome))
        put("scorersAway", JSONArray(scorersAway))
        put("matchSeed", matchSeed)
        put("homeSquadPlayerIds", JSONArray(homeSquadPlayerIds))
        put("awaySquadPlayerIds", JSONArray(awaySquadPlayerIds))
    }

    companion object {
        fun fromJson(obj: JSONObject): InternationalFixture {
            val sh = mutableListOf<String>()
            obj.optJSONArray("scorersHome")?.let { a -> for (i in 0 until a.length()) sh.add(a.optString(i)) }
            val sa = mutableListOf<String>()
            obj.optJSONArray("scorersAway")?.let { a -> for (i in 0 until a.length()) sa.add(a.optString(i)) }
            val hp = mutableListOf<Int>()
            obj.optJSONArray("homeSquadPlayerIds")?.let { a -> for (i in 0 until a.length()) hp.add(a.optInt(i)) }
            val ap = mutableListOf<Int>()
            obj.optJSONArray("awaySquadPlayerIds")?.let { a -> for (i in 0 until a.length()) ap.add(a.optInt(i)) }
            return InternationalFixture(
                id = obj.optString("id"),
                competitionId = obj.optString("competitionId"),
                competitionNameVi = obj.optString("competitionNameVi"),
                editionYear = obj.optInt("editionYear", 2026),
                stageCode = obj.optString("stageCode"),
                stageNameVi = obj.optString("stageNameVi"),
                groupName = obj.optString("groupName"),
                roundNumber = obj.optInt("roundNumber", 1),
                legNumber = obj.optInt("legNumber", 1),
                pairId = obj.optString("pairId"),
                epochDay = obj.optInt("epochDay", 0),
                dateLabelVi = obj.optString("dateLabelVi"),
                homeNationId = obj.optInt("homeNationId", 0),
                homeNationCode = obj.optString("homeNationCode"),
                homeNationName = obj.optString("homeNationName"),
                awayNationId = obj.optInt("awayNationId", 0),
                awayNationCode = obj.optString("awayNationCode"),
                awayNationName = obj.optString("awayNationName"),
                knockoutRules = obj.optBoolean("knockoutRules", false),
                maxAge = obj.optInt("maxAge", 0),
                fifaWeight = obj.optInt("fifaWeight", 15),
                played = obj.optBoolean("played", false),
                homeGoals = obj.optInt("homeGoals", 0),
                awayGoals = obj.optInt("awayGoals", 0),
                wentToShootout = obj.optBoolean("wentToShootout", false),
                shootoutHomeGoals = obj.optInt("shootoutHomeGoals", 0),
                shootoutAwayGoals = obj.optInt("shootoutAwayGoals", 0),
                scorersHome = sh,
                scorersAway = sa,
                matchSeed = obj.optLong("matchSeed", 0L),
                homeSquadPlayerIds = hp,
                awaySquadPlayerIds = ap
            )
        }
    }
}

data class InternationalTournamentInstance(
    val instanceId: String,
    val competitionId: String,
    val competitionNameVi: String,
    val editionYear: Int,
    var status: String,
    val participatingCodes: MutableList<String> = mutableListOf(),
    val groups: MutableMap<String, MutableList<String>> = linkedMapOf(),
    val fixtures: MutableList<InternationalFixture> = mutableListOf(),
    var championCode: String = "",
    var championName: String = "",
    var runnerUpCode: String = "",
    var runnerUpName: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("instanceId", instanceId)
        put("competitionId", competitionId)
        put("competitionNameVi", competitionNameVi)
        put("editionYear", editionYear)
        put("status", status)
        put("participatingCodes", JSONArray(participatingCodes))
        val gObj = JSONObject()
        for ((k, v) in groups) gObj.put(k, JSONArray(v))
        put("groups", gObj)
        val fArr = JSONArray()
        for (fx in fixtures) fArr.put(fx.toJson())
        put("fixtures", fArr)
        put("championCode", championCode)
        put("championName", championName)
        put("runnerUpCode", runnerUpCode)
        put("runnerUpName", runnerUpName)
    }

    companion object {
        fun fromJson(obj: JSONObject): InternationalTournamentInstance {
            val codes = mutableListOf<String>()
            obj.optJSONArray("participatingCodes")?.let { a -> for (i in 0 until a.length()) codes.add(a.optString(i)) }
            val groups = linkedMapOf<String, MutableList<String>>()
            obj.optJSONObject("groups")?.let { gObj ->
                val keys = gObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val list = mutableListOf<String>()
                    gObj.optJSONArray(k)?.let { a -> for (i in 0 until a.length()) list.add(a.optString(i)) }
                    groups[k] = list
                }
            }
            val fixtures = mutableListOf<InternationalFixture>()
            obj.optJSONArray("fixtures")?.let { a ->
                for (i in 0 until a.length()) {
                    a.optJSONObject(i)?.let { fixtures.add(InternationalFixture.fromJson(it)) }
                }
            }
            return InternationalTournamentInstance(
                instanceId = obj.optString("instanceId"),
                competitionId = obj.optString("competitionId"),
                competitionNameVi = obj.optString("competitionNameVi"),
                editionYear = obj.optInt("editionYear", 2026),
                status = obj.optString("status", "GROUP_STAGE"),
                participatingCodes = codes,
                groups = groups,
                fixtures = fixtures,
                championCode = obj.optString("championCode"),
                championName = obj.optString("championName"),
                runnerUpCode = obj.optString("runnerUpCode"),
                runnerUpName = obj.optString("runnerUpName")
            )
        }
    }
}

data class InternationalHonorRecord(
    val competitionId: String,
    val competitionNameVi: String,
    val editionYear: Int,
    val championCode: String,
    val championName: String,
    val runnerUpName: String,
    val finalScoreLabel: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("competitionId", competitionId)
        put("competitionNameVi", competitionNameVi)
        put("editionYear", editionYear)
        put("championCode", championCode)
        put("championName", championName)
        put("runnerUpName", runnerUpName)
        put("finalScoreLabel", finalScoreLabel)
    }

    companion object {
        fun fromJson(obj: JSONObject): InternationalHonorRecord = InternationalHonorRecord(
            competitionId = obj.optString("competitionId"),
            competitionNameVi = obj.optString("competitionNameVi"),
            editionYear = obj.optInt("editionYear", 2026),
            championCode = obj.optString("championCode"),
            championName = obj.optString("championName"),
            runnerUpName = obj.optString("runnerUpName"),
            finalScoreLabel = obj.optString("finalScoreLabel")
        )
    }
}

data class NationalSquadSelection(
    val nationCode: String,
    val playerIds: MutableList<Int> = mutableListOf(),
    var customByUser: Boolean = false,
    var updatedEpochDay: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("nationCode", nationCode)
        put("playerIds", JSONArray(playerIds))
        put("customByUser", customByUser)
        put("updatedEpochDay", updatedEpochDay)
    }

    companion object {
        fun fromJson(obj: JSONObject): NationalSquadSelection {
            val ids = mutableListOf<Int>()
            obj.optJSONArray("playerIds")?.let { a -> for (i in 0 until a.length()) ids.add(a.optInt(i)) }
            return NationalSquadSelection(
                nationCode = obj.optString("nationCode"),
                playerIds = ids,
                customByUser = obj.optBoolean("customByUser", false),
                updatedEpochDay = obj.optInt("updatedEpochDay", 0)
            )
        }
    }
}

data class InternationalWorldState(
    var userNationalTeamCode: String = "",
    val fifaPointsByCode: MutableMap<String, Double> = linkedMapOf(),
    val tournaments: MutableList<InternationalTournamentInstance> = mutableListOf(),
    val squadsByCode: MutableMap<String, NationalSquadSelection> = linkedMapOf(),
    val honors: MutableList<InternationalHonorRecord> = mutableListOf(),
    var lastProcessedEpochDay: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("userNationalTeamCode", userNationalTeamCode)
        val fpObj = JSONObject()
        for ((k, v) in fifaPointsByCode) fpObj.put(k, v)
        put("fifaPointsByCode", fpObj)
        val tArr = JSONArray()
        for (t in tournaments) tArr.put(t.toJson())
        put("tournaments", tArr)
        val sObj = JSONObject()
        for ((k, v) in squadsByCode) sObj.put(k, v.toJson())
        put("squadsByCode", sObj)
        val hArr = JSONArray()
        for (h in honors) hArr.put(h.toJson())
        put("honors", hArr)
        put("lastProcessedEpochDay", lastProcessedEpochDay)
    }

    companion object {
        fun fromJson(obj: JSONObject): InternationalWorldState {
            val fp = linkedMapOf<String, Double>()
            obj.optJSONObject("fifaPointsByCode")?.let { fObj ->
                val keys = fObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    fp[k] = fObj.optDouble(k, 1000.0)
                }
            }
            val tList = mutableListOf<InternationalTournamentInstance>()
            obj.optJSONArray("tournaments")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { tList.add(InternationalTournamentInstance.fromJson(it)) }
            }
            val sqMap = linkedMapOf<String, NationalSquadSelection>()
            obj.optJSONObject("squadsByCode")?.let { sObj ->
                val keys = sObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    sObj.optJSONObject(k)?.let { sqMap[k] = NationalSquadSelection.fromJson(it) }
                }
            }
            val hList = mutableListOf<InternationalHonorRecord>()
            obj.optJSONArray("honors")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { hList.add(InternationalHonorRecord.fromJson(it)) }
            }
            return InternationalWorldState(
                userNationalTeamCode = obj.optString("userNationalTeamCode", ""),
                fifaPointsByCode = fp,
                tournaments = tList,
                squadsByCode = sqMap,
                honors = hList,
                lastProcessedEpochDay = obj.optInt("lastProcessedEpochDay", 0)
            )
        }
    }
}

data class InternationalTickOutcome(
    val matchesSimulated: Int = 0,
    val userMatchToday: InternationalFixture? = null,
    val newTournamentsStarted: Int = 0,
    val summaryVi: String = ""
)
