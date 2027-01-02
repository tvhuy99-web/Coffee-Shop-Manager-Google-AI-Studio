package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

data class LeagueRegistrationRule(
    val nationCode: String,
    val nationNameVi: String,
    val nationId: Int,
    val confed: String,
    val maxSquad: Int,
    val maxForeignSquad: Int,
    val maxForeignMatch: Int,
    val minHomeGrown: Int,
    val u21Exempt: Boolean,
    val transferWindows: List<String>
)

data class RegisteredPlayerRow(
    val playerId: Int,
    val displayName: String,
    val positionVi: String,
    val age: Int,
    val ca: Int,
    val isGk: Boolean,
    val isForeign: Boolean,
    val isHomeGrown: Boolean,
    val isU21Exempt: Boolean,
    val isRegistered: Boolean,
    val squadNumber: Int
)

data class RegistrationValidationResult(
    val valid: Boolean,
    val registeredCount: Int,
    val maxSquad: Int,
    val foreignCount: Int,
    val maxForeignSquad: Int,
    val homeGrownCount: Int,
    val minHomeGrown: Int,
    val u21ExemptCount: Int,
    val gkCount: Int,
    val errorsVi: List<String>
)

data class ClubRegistrationState(
    var seasonYear: Int = 2026,
    var submitted: Boolean = false,
    val registeredPlayerIds: MutableList<Int> = mutableListOf(),
    val squadNumbersByPlayerId: MutableMap<Int, Int> = linkedMapOf(),
    var lastReminderEpochDay: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("seasonYear", seasonYear)
        put("submitted", submitted)
        put("registeredPlayerIds", JSONArray(registeredPlayerIds))
        val nObj = JSONObject()
        for ((k, v) in squadNumbersByPlayerId) nObj.put(k.toString(), v)
        put("squadNumbersByPlayerId", nObj)
        put("lastReminderEpochDay", lastReminderEpochDay)
    }

    companion object {
        fun fromJson(obj: JSONObject): ClubRegistrationState {
            val reg = mutableListOf<Int>()
            obj.optJSONArray("registeredPlayerIds")?.let { a -> for (i in 0 until a.length()) reg.add(a.optInt(i)) }
            val nums = linkedMapOf<Int, Int>()
            obj.optJSONObject("squadNumbersByPlayerId")?.let { no ->
                val keys = no.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    k.toIntOrNull()?.let { pid -> nums[pid] = no.optInt(k, 0) }
                }
            }
            return ClubRegistrationState(
                seasonYear = obj.optInt("seasonYear", 2026),
                submitted = obj.optBoolean("submitted", false),
                registeredPlayerIds = reg,
                squadNumbersByPlayerId = nums,
                lastReminderEpochDay = obj.optInt("lastReminderEpochDay", 0)
            )
        }
    }
}
