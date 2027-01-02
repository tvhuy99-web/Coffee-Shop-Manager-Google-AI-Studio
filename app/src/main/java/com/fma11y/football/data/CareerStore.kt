package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.LeagueLoadMode
import com.fma11y.football.model.LoadedLeagueChoice
import com.fma11y.football.model.SavedCareerSummary
import org.json.JSONArray
import org.json.JSONObject

class CareerStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("fm_a11y_careers", Context.MODE_PRIVATE)
    private val settingsStore = SettingsStore(appContext)

    fun loadAll(): List<SavedCareerSummary> {
        val raw = prefs.getString("careers_json", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val list = mutableListOf<SavedCareerSummary>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                SavedCareerSummary(
                    id = obj.optString("id"),
                    saveName = obj.optString("saveName"),
                    managerFullName = obj.optString("managerFullName"),
                    managerNationality = obj.optString("managerNationality"),
                    season = obj.optString("season"),
                    roleSummary = obj.optString("roleSummary"),
                    leaguesSummary = obj.optString("leaguesSummary"),
                    attributeMasking = obj.optBoolean("attributeMasking", true),
                    createdAtMillis = obj.optLong("createdAtMillis", 0L),
                    clubId = obj.optInt("clubId", -1),
                    nationalTeamCode = obj.optString("nationalTeamCode", ""),
                    loadedLeagues = parseLoadedLeagues(obj.optJSONArray("loadedLeagues"))
                )
            )
        }
        return list.sortedByDescending { it.createdAtMillis }
    }

    fun saveCareer(item: SavedCareerSummary) {
        val current = loadAll().filterNot { it.id == item.id }.toMutableList()
        current.add(0, item)
        writeAll(current)
        val data = settingsStore.loadData()
        settingsStore.saveData(data.copy(lastSaveLabel = "${item.saveName} (${item.season})"))
        AppLogger.event("CAREER", "save", "id" to item.id, "name" to item.saveName, "clubId" to item.clubId, "total" to current.size)
    }

    fun deleteCareer(id: String) {
        val remaining = loadAll().filterNot { it.id == id }
        writeAll(remaining)
        CareerWorldDb.deleteCareerDatabase(appContext, id)
        val safeId = id.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "default" }
        val dataDir = appContext.applicationInfo.dataDir?.let { java.io.File(it) } ?: appContext.filesDir.parentFile
        val prefsDir = dataDir?.let { java.io.File(it, "shared_prefs") }
        prefsDir?.listFiles().orEmpty().forEach { f ->
            if (f.isFile && f.name.startsWith("fm_a11y_") && f.name.endsWith("_$safeId.xml")) {
                val prefName = f.name.removeSuffix(".xml")
                runCatching { appContext.getSharedPreferences(prefName, Context.MODE_PRIVATE).edit().clear().commit() }
                runCatching { f.delete() }
            }
        }
        val data = settingsStore.loadData()
        val nextLabel = remaining.firstOrNull()?.let { "${it.saveName} (${it.season})" } ?: ""
        settingsStore.saveData(data.copy(lastSaveLabel = nextLabel))
        AppLogger.event("CAREER", "delete", "id" to id, "remaining" to remaining.size)
    }

    private fun writeAll(items: List<SavedCareerSummary>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("saveName", item.saveName)
                    put("managerFullName", item.managerFullName)
                    put("managerNationality", item.managerNationality)
                    put("season", item.season)
                    put("roleSummary", item.roleSummary)
                    put("leaguesSummary", item.leaguesSummary)
                    put("attributeMasking", item.attributeMasking)
                    put("createdAtMillis", item.createdAtMillis)
                    put("clubId", item.clubId)
                    put("nationalTeamCode", item.nationalTeamCode)
                    val leaguesArr = JSONArray()
                    item.loadedLeagues.forEach { lc ->
                        leaguesArr.put(
                            JSONObject().apply {
                                put("nationCode", lc.nationCode)
                                put("mode", lc.mode.key)
                                put("includeExtraDivision", lc.includeExtraDivision)
                            }
                        )
                    }
                    put("loadedLeagues", leaguesArr)
                }
            )
        }
        prefs.edit().putString("careers_json", arr.toString()).apply()
    }

    private fun parseLoadedLeagues(arr: JSONArray?): List<LoadedLeagueChoice> {
        if (arr == null) return emptyList()
        val out = mutableListOf<LoadedLeagueChoice>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val code = o.optString("nationCode", "").trim()
            if (code.isBlank()) continue
            val mode = LeagueLoadMode.fromKey(o.optString("mode", LeagueLoadMode.SELECTED.key))
            if (mode == LeagueLoadMode.NOT_LOADED) continue
            out.add(
                LoadedLeagueChoice(
                    nationCode = code,
                    mode = mode,
                    includeExtraDivision = o.optBoolean("includeExtraDivision", false)
                )
            )
        }
        return out
    }
}
