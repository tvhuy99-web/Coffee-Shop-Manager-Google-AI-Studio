package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.SavedMatchReport
import org.json.JSONArray

class MatchHistoryStore(context: Context, careerId: String) {
    private val safeCareer = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_matches_$safeCareer", Context.MODE_PRIVATE)

    fun loadAll(): List<SavedMatchReport> {
        val raw = prefs.getString("reports", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<SavedMatchReport>()
            for (i in 0 until arr.length()) {
                SavedMatchReport.fromJson(arr.optJSONObject(i))?.let { list.add(it) }
            }
            list
        }.getOrDefault(emptyList())
    }

    fun getLatest(): SavedMatchReport? = loadAll().firstOrNull()

    fun count(): Int = loadAll().size

    fun isMatchProcessed(matchId: String): Boolean {
        if (matchId.isBlank()) return false
        val set = prefs.getStringSet("processed_match_ids", emptySet()) ?: emptySet()
        return matchId in set
    }

    fun markMatchProcessed(matchId: String) {
        if (matchId.isBlank()) return
        val set = (prefs.getStringSet("processed_match_ids", emptySet()) ?: emptySet()).toMutableSet()
        set.add(matchId)
        prefs.edit().putStringSet("processed_match_ids", set).apply()
    }

    fun saveReport(report: SavedMatchReport) {
        AppLogger.event("HISTORY", "save_report", "matchId" to report.matchId, "score" to "${report.homeGoals}-${report.awayGoals}", "home" to report.homeName, "away" to report.awayName)
        val updated = mutableListOf(report)
        updated.addAll(loadAll().filterNot { it.matchId == report.matchId }.take(49))
        val arr = JSONArray()
        updated.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("reports", arr.toString()).apply()
    }
}
