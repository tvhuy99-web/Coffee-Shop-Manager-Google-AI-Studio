package com.fma11y.football.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.GZIPInputStream

data class StadiumInfo(
    val id: Int,
    val name: String,
    val capacity: Int
)

data class OfficialInfo(
    val id: Int,
    val name: String,
    val nationId: Int
)

object WorldExtraRepository {
    @Volatile
    private var stadiumsMap: Map<Int, StadiumInfo>? = null

    @Volatile
    private var officialsList: List<OfficialInfo>? = null

    fun loadStadiums(context: Context): Map<Int, StadiumInfo> {
        stadiumsMap?.let { return it }
        synchronized(this) {
            stadiumsMap?.let { return it }
            val map = HashMap<Int, StadiumInfo>()
            runCatching {
                val raw = context.assets.open("data/2026/stadiums.json.bin").use { ins ->
                    GZIPInputStream(ins).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optInt("id", -1)
                    if (id >= 0) {
                        map[id] = StadiumInfo(
                            id = id,
                            name = o.optString("name", "Sân vận động #$id"),
                            capacity = o.optInt("capacity", 15000)
                        )
                    }
                }
            }
            stadiumsMap = map
            return map
        }
    }

    fun loadOfficials(context: Context): List<OfficialInfo> {
        officialsList?.let { return it }
        synchronized(this) {
            officialsList?.let { return it }
            val list = ArrayList<OfficialInfo>()
            runCatching {
                val raw = context.assets.open("data/2026/officials.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optInt("id", -1)
                    val first = o.optString("first_name", "")
                    val second = o.optString("second_name", "")
                    val name = "$first $second".trim().ifBlank { o.optString("name", "Trọng tài #$id") }
                    if (id >= 0) {
                        list.add(OfficialInfo(id, name, o.optInt("nation", -1)))
                    }
                }
            }
            officialsList = list
            return list
        }
    }

    @Volatile
    private var historyChampions: List<Triple<Int, Int, Int>>? = null

    fun sampleCompetitionHistory(context: Context, rng: kotlin.random.Random): Triple<String, String, Int>? {
        val list = loadHistoryChampions(context)
        if (list.isEmpty()) return null
        WorldCatalog.ensureLoaded(context)
        for (attempt in 0 until 25) {
            val (winnerClubId, compId, year) = list[rng.nextInt(list.size)]
            val club = WorldCatalog.clubById("c_$winnerClubId") ?: continue
            val leagueName = WorldCatalog.divisionById(club.divisionId)?.nameVi ?: "Giải đấu #$compId"
            return Triple(club.name, leagueName, year)
        }
        return null
    }

    private fun loadHistoryChampions(context: Context): List<Triple<Int, Int, Int>> {
        historyChampions?.let { return it }
        synchronized(this) {
            historyChampions?.let { return it }
            val out = ArrayList<Triple<Int, Int, Int>>()
            runCatching {
                val raw = context.assets.open("data/2026/history.json.bin").use { ins ->
                    GZIPInputStream(ins).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val root = JSONObject(raw)
                val arr = root.optJSONArray("competitions") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val winner = o.optInt("winner", -1)
                    val comp = o.optInt("competition", -1)
                    val year = o.optInt("year", 0)
                    if (winner > 0 && year >= 1950) {
                        out.add(Triple(winner, comp, year))
                    }
                }
            }
            historyChampions = out
            return out
        }
    }

    fun loadCalendarRaw(context: Context): JSONObject {
        return runCatching {
            val raw = context.assets.open("data/2026/calendar.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(raw)
        }.getOrDefault(JSONObject())
    }
}
