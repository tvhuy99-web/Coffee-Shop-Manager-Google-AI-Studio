package com.fma11y.football.data

import android.content.Context
import android.os.SystemClock
import com.fma11y.football.model.CmSlotSpec
import com.fma11y.football.model.CmTacticPreset
import com.fma11y.football.model.CmTeamInstructions
import com.fma11y.football.model.PlayerSummary
import org.json.JSONArray

object TacticsRepository {
    @Volatile
    private var cached: List<CmTacticPreset>? = null

    fun loadAll(context: Context): List<CmTacticPreset> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val startMs = SystemClock.elapsedRealtime()
            val result = mutableListOf<CmTacticPreset>()
            val loadRes = runCatching {
                val raw = context.assets.open("data/tactics_cm0102.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val flags = obj.optLong("team_flags", 141969L)
                    val slotsArr = obj.optJSONArray("slots") ?: JSONArray()
                    val slots = mutableListOf<CmSlotSpec>()
                    for (j in 0 until slotsArr.length()) {
                        val s = slotsArr.optJSONObject(j) ?: continue
                        slots.add(
                            CmSlotSpec(
                                slot = s.optInt("slot", j),
                                posCode = s.optInt("pos_code", 16),
                                ballCode = s.optInt("ball_code", s.optInt("pos_code", 16)),
                                instrLo = s.optLong("instr_lo", 357900833L),
                                instrHi = s.optLong("instr_hi", 10L),
                                marking = s.optInt("marking", 18)
                            )
                        )
                    }
                    result.add(
                        CmTacticPreset(
                            name = obj.optString("name", "442_default"),
                            displayNameVi = obj.optString("displayNameVi", "4-4-2"),
                            teamFlags = flags,
                            instructions = CmTeamInstructions.fromTeamFlags(flags),
                            slots = slots
                        )
                    )
                }
            }
            if (loadRes.isFailure) AppLogger.e("TACTICS", "Failed to load tactics_cm0102.json", loadRes.exceptionOrNull())
            val elapsed = SystemClock.elapsedRealtime() - startMs
            AppLogger.metric("TACTICS", "load_presets", "${elapsed}ms count=${result.size}")
            cached = result
            return result
        }
    }

    fun count(context: Context): Int = loadAll(context).size

    fun findByName(context: Context, name: String): CmTacticPreset {
        val all = loadAll(context)
        return all.firstOrNull { it.name == name }
            ?: all.firstOrNull { it.name == "442_default" }
            ?: all.first()
    }

    fun autoPickLineup(
        preset: CmTacticPreset,
        squad: List<PlayerSummary>,
        maxSubs: Int = 7
    ): Pair<List<Int>, List<Int>> {
        val available = squad.toMutableList()
        val starters = MutableList(11) { -1 }
        preset.slots.take(11).forEachIndexed { idx, slot ->
            val needGk = (slot.posCode and 127) == 1
            val pick = if (needGk) {
                available.filter { it.positionLabelVi.startsWith("TM") }.maxByOrNull { it.ca }
                    ?: available.maxByOrNull { it.ca }
            } else {
                val roleKey = when (slot.posCode and 127) {
                    2, 4 -> "HV"
                    8, 16, 32 -> "TV"
                    64 -> "TĐ"
                    else -> ""
                }
                available.filter { !it.positionLabelVi.startsWith("TM") && (roleKey.isEmpty() || it.positionLabelVi.startsWith(roleKey)) }
                    .maxByOrNull { it.ca }
                    ?: available.filterNot { it.positionLabelVi.startsWith("TM") }.maxByOrNull { it.ca }
                    ?: available.maxByOrNull { it.ca }
            }
            if (pick != null) {
                starters[idx] = pick.id
                available.remove(pick)
            }
        }
        val subs = available.sortedByDescending { it.ca }.take(maxSubs).map { it.id }
        return starters to subs
    }
}
