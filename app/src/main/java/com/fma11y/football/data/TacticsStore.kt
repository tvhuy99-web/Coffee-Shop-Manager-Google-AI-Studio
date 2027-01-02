package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CmSlotPlayerInstruction
import com.fma11y.football.model.CmTeamInstructions
import com.fma11y.football.model.SavedClubTactic
import org.json.JSONArray
import org.json.JSONObject

class TacticsStore(context: Context, careerId: String) {
    private val safeCareer = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_tactics_$safeCareer", Context.MODE_PRIVATE)

    fun clear() {
        prefs.edit().remove("active_tactic").apply()
    }

    fun save(tactic: SavedClubTactic) {
        val slotObj = JSONObject()
        tactic.slotInstructions.forEach { (slotIdx, instr) ->
            slotObj.put(slotIdx.toString(), instr.toJson())
        }
        val obj = JSONObject().apply {
            put("presetName", tactic.presetName)
            put("teamFlags", tactic.instructions.toTeamFlags())
            put("starters", JSONArray(tactic.starterPlayerIds))
            put("subs", JSONArray(tactic.subPlayerIds))
            put("captain", tactic.captainPlayerId)
            put("playmaker", tactic.playmakerPlayerId)
            put("penalty", tactic.penaltyTakerId)
            put("freeKick", tactic.freeKickTakerId)
            put("corner", tactic.cornerTakerId)
            put("slotInstructions", slotObj)
        }
        prefs.edit().putString("active_tactic", obj.toString()).apply()
    }

    fun load(): SavedClubTactic? {
        val raw = prefs.getString("active_tactic", null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val startersArr = obj.optJSONArray("starters") ?: JSONArray()
            val subsArr = obj.optJSONArray("subs") ?: JSONArray()
            val starters = (0 until startersArr.length()).map { startersArr.optInt(it, -1) }
            val subs = (0 until subsArr.length()).map { subsArr.optInt(it, -1) }
            val slotMap = mutableMapOf<Int, CmSlotPlayerInstruction>()
            val slotObj = obj.optJSONObject("slotInstructions")
            if (slotObj != null) {
                val keys = slotObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val idx = k.toIntOrNull() ?: continue
                    slotMap[idx] = CmSlotPlayerInstruction.fromJson(slotObj.optJSONObject(k))
                }
            }
            SavedClubTactic(
                presetName = obj.optString("presetName", "442_default"),
                instructions = CmTeamInstructions.fromTeamFlags(obj.optLong("teamFlags", 141969L)),
                starterPlayerIds = starters,
                subPlayerIds = subs,
                captainPlayerId = obj.optInt("captain", -1),
                playmakerPlayerId = obj.optInt("playmaker", -1),
                penaltyTakerId = obj.optInt("penalty", -1),
                freeKickTakerId = obj.optInt("freeKick", -1),
                cornerTakerId = obj.optInt("corner", -1),
                slotInstructions = slotMap
            )
        }.getOrNull()
    }
}
