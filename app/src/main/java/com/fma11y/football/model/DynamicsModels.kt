package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

enum class HierarchyTier(val labelVi: String, val rippleWeight: Double) {
    TEAM_LEADER("Thủ lĩnh đội bóng", 3.0),
    HIGHLY_INFLUENTIAL("Ảnh hưởng lớn", 1.8),
    INFLUENTIAL("Có ảnh hưởng", 1.2),
    OTHER("Nhóm còn lại", 0.7)
}

enum class PromiseType(val labelVi: String, val defaultDays: Int) {
    PLAYING_TIME("Hứa cho đá chính nhiều hơn", 60),
    NEW_CONTRACT("Hứa đề nghị hợp đồng mới", 45),
    REDUCE_TRAINING("Hứa giảm tải cường độ tập luyện", 30),
    LEAGUE_FINISH("Hứa cải thiện thứ hạng đội bóng", 90);

    companion object {
        fun fromName(name: String?): PromiseType = entries.firstOrNull { it.name == name } ?: PLAYING_TIME
    }
}

data class PlayerHierarchyEntry(
    val playerId: Int,
    val displayName: String,
    val positionVi: String,
    val age: Int,
    val ca: Int,
    val leadership: Int,
    val tier: HierarchyTier,
    val isCaptain: Boolean,
    val isViceCaptain: Boolean,
    val morale: Int,
    val concernCode: String,
    val concernLabelVi: String
)

data class PlayerPromise(
    val id: String,
    val playerId: Int,
    val playerName: String,
    val type: PromiseType,
    val descriptionVi: String,
    val createdEpochDay: Int,
    val deadlineEpochDay: Int,
    var baselineValue: Int,
    var status: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("playerId", playerId)
        put("playerName", playerName)
        put("type", type.name)
        put("descriptionVi", descriptionVi)
        put("createdEpochDay", createdEpochDay)
        put("deadlineEpochDay", deadlineEpochDay)
        put("baselineValue", baselineValue)
        put("status", status)
    }

    companion object {
        fun fromJson(obj: JSONObject): PlayerPromise = PlayerPromise(
            id = obj.optString("id"),
            playerId = obj.optInt("playerId", -1),
            playerName = obj.optString("playerName"),
            type = PromiseType.fromName(obj.optString("type")),
            descriptionVi = obj.optString("descriptionVi"),
            createdEpochDay = obj.optInt("createdEpochDay", 0),
            deadlineEpochDay = obj.optInt("deadlineEpochDay", 0),
            baselineValue = obj.optInt("baselineValue", 0),
            status = obj.optString("status", "ACTIVE")
        )
    }
}

data class CodeOfConductConfig(
    var straightRedPenalty: String = "FINE_1W",
    var secondYellowPenalty: String = "WARN",
    var poorMatchPenalty: String = "WARN"
) {
    fun labelFor(code: String): String = when (code) {
        "FINE_2W" -> "Phạt 2 tuần lương"
        "FINE_1W" -> "Phạt 1 tuần lương"
        else -> "Cảnh cáo chính thức"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("straightRedPenalty", straightRedPenalty)
        put("secondYellowPenalty", secondYellowPenalty)
        put("poorMatchPenalty", poorMatchPenalty)
    }

    companion object {
        fun fromJson(obj: JSONObject?): CodeOfConductConfig {
            if (obj == null) return CodeOfConductConfig()
            return CodeOfConductConfig(
                straightRedPenalty = obj.optString("straightRedPenalty", "FINE_1W"),
                secondYellowPenalty = obj.optString("secondYellowPenalty", "WARN"),
                poorMatchPenalty = obj.optString("poorMatchPenalty", "WARN")
            )
        }
    }
}

data class ClubDynamicsState(
    var cohesion: Int = 62,
    var atmosphere: Int = 68,
    var managerialSupport: Int = 65,
    var captainPlayerId: Int = -1,
    var viceCaptainPlayerId: Int = -1,
    var lastTeamMeetingEpochDay: Int = -100,
    val playerMoraleById: MutableMap<Int, Int> = linkedMapOf(),
    val playerConcernsById: MutableMap<Int, String> = linkedMapOf(),
    val promises: MutableList<PlayerPromise> = mutableListOf(),
    val codeOfConduct: CodeOfConductConfig = CodeOfConductConfig(),
    var lastEvalEpochDay: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("cohesion", cohesion)
        put("atmosphere", atmosphere)
        put("managerialSupport", managerialSupport)
        put("captainPlayerId", captainPlayerId)
        put("viceCaptainPlayerId", viceCaptainPlayerId)
        put("lastTeamMeetingEpochDay", lastTeamMeetingEpochDay)
        val mObj = JSONObject()
        for ((k, v) in playerMoraleById) mObj.put(k.toString(), v)
        put("playerMoraleById", mObj)
        val cObj = JSONObject()
        for ((k, v) in playerConcernsById) cObj.put(k.toString(), v)
        put("playerConcernsById", cObj)
        val pArr = JSONArray()
        for (p in promises) pArr.put(p.toJson())
        put("promises", pArr)
        put("codeOfConduct", codeOfConduct.toJson())
        put("lastEvalEpochDay", lastEvalEpochDay)
    }

    companion object {
        fun fromJson(obj: JSONObject): ClubDynamicsState {
            val mMap = linkedMapOf<Int, Int>()
            obj.optJSONObject("playerMoraleById")?.let { mo ->
                val keys = mo.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    k.toIntOrNull()?.let { pid -> mMap[pid] = mo.optInt(k, 65) }
                }
            }
            val cMap = linkedMapOf<Int, String>()
            obj.optJSONObject("playerConcernsById")?.let { co ->
                val keys = co.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    k.toIntOrNull()?.let { pid -> cMap[pid] = co.optString(k, "") }
                }
            }
            val pList = mutableListOf<PlayerPromise>()
            obj.optJSONArray("promises")?.let { pa ->
                for (i in 0 until pa.length()) pa.optJSONObject(i)?.let { pList.add(PlayerPromise.fromJson(it)) }
            }
            return ClubDynamicsState(
                cohesion = obj.optInt("cohesion", 62).coerceIn(10, 100),
                atmosphere = obj.optInt("atmosphere", 68).coerceIn(10, 100),
                managerialSupport = obj.optInt("managerialSupport", 65).coerceIn(10, 100),
                captainPlayerId = obj.optInt("captainPlayerId", -1),
                viceCaptainPlayerId = obj.optInt("viceCaptainPlayerId", -1),
                lastTeamMeetingEpochDay = obj.optInt("lastTeamMeetingEpochDay", -100),
                playerMoraleById = mMap,
                playerConcernsById = cMap,
                promises = pList,
                codeOfConduct = CodeOfConductConfig.fromJson(obj.optJSONObject("codeOfConduct")),
                lastEvalEpochDay = obj.optInt("lastEvalEpochDay", 0)
            )
        }
    }
}

data class DynamicsInteractionResult(
    val positive: Boolean,
    val moraleDelta: Int,
    val supportDelta: Int,
    val atmosphereDelta: Int,
    val replyVi: String
)

data class DynamicsTickOutcome(
    val newConcerns: Int = 0,
    val promisesKept: Int = 0,
    val promisesBroken: Int = 0,
    val summaryVi: String = ""
)
