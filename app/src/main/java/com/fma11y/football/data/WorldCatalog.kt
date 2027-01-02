package com.fma11y.football.data

import android.content.Context
import android.os.SystemClock
import com.fma11y.football.model.ClubInfo
import com.fma11y.football.model.CurrencyUnit
import com.fma11y.football.model.DivisionInfo
import com.fma11y.football.model.NationInfo
import org.json.JSONObject
import java.util.Locale

object WorldCatalog {
    val seasons: List<String> = listOf("2026/27")

    @Volatile
    private var loaded: Boolean = false

    private var _nations: List<NationInfo> = emptyList()
    private var _playableNations: List<NationInfo> = emptyList()
    private var _divisions: List<DivisionInfo> = emptyList()
    private var baseClubs: List<ClubInfo> = emptyList()
    private var _clubs: List<ClubInfo> = emptyList()

    private var nationMap: Map<String, NationInfo> = emptyMap()
    private var divisionMap: Map<String, DivisionInfo> = emptyMap()
    private var divisionsByNation: Map<String, List<DivisionInfo>> = emptyMap()
    private var clubMap: Map<String, ClubInfo> = emptyMap()
    private var clubsByDivision: Map<String, List<ClubInfo>> = emptyMap()

    val nations: List<NationInfo> get() = _nations
    val playableNations: List<NationInfo> get() = _playableNations
    val divisions: List<DivisionInfo> get() = _divisions
    val clubs: List<ClubInfo> get() = _clubs

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val startMs = SystemClock.elapsedRealtime()
            val jsonText = context.assets.open("data/2026/world_2026.json").bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            val root = JSONObject(jsonText)

            val nationArr = root.getJSONArray("nations")
            val parsedNations = ArrayList<NationInfo>(nationArr.length())
            for (i in 0 until nationArr.length()) {
                val o = nationArr.getJSONObject(i)
                val rep = o.optInt("rep", 1000)
                val ex = o.optString("ex", "").ifBlank { null }
                parsedNations.add(
                    NationInfo(
                        code = o.getString("c"),
                        nameVi = o.getString("n"),
                        regionVi = o.optString("r", "Khác"),
                        isMajor = o.optInt("m", 0) == 1,
                        playable = o.optInt("p", 0) == 1,
                        extraDivisionName = ex,
                        nationalExpectation = buildNationalExpectation(rep)
                    )
                )
            }

            val divArr = root.getJSONArray("divisions")
            val parsedDivs = ArrayList<DivisionInfo>(divArr.length())
            for (i in 0 until divArr.length()) {
                val o = divArr.getJSONObject(i)
                parsedDivs.add(
                    DivisionInfo(
                        id = o.getString("id"),
                        nationCode = o.getString("nc"),
                        nameVi = o.getString("n"),
                        tier = o.optInt("t", 1),
                        isExtraDivision = o.optInt("ex", 0) == 1
                    )
                )
            }

            val clubArr = root.getJSONArray("clubs")
            val parsedClubs = ArrayList<ClubInfo>(clubArr.length())
            for (i in 0 until clubArr.length()) {
                val o = clubArr.getJSONObject(i)
                val predRank = o.optInt("p", 10)
                val totalInDiv = o.optInt("tot", 20).coerceAtLeast(1)
                parsedClubs.add(
                    ClubInfo(
                        id = o.getString("id"),
                        divisionId = o.getString("d"),
                        name = o.getString("n"),
                        transferBudgetGbpMillions = o.optDouble("b", 0.5),
                        mediaPrediction = "Hạng $predRank",
                        boardExpectation = buildBoardExpectation(predRank, totalInDiv)
                    )
                )
            }

            _nations = parsedNations
            _playableNations = parsedNations.filter { it.playable }
            _divisions = parsedDivs
            baseClubs = parsedClubs
            _clubs = parsedClubs

            nationMap = parsedNations.associateBy { it.code }
            divisionMap = parsedDivs.associateBy { it.id }
            divisionsByNation = parsedDivs.groupBy { it.nationCode }.mapValues { (_, list) ->
                list.sortedBy { it.tier }
            }
            clubMap = parsedClubs.associateBy { it.id }
            clubsByDivision = parsedClubs.groupBy { it.divisionId }
            loaded = true
            val elapsed = SystemClock.elapsedRealtime() - startMs
            AppLogger.metric("WORLD", "load_world_2026", "${elapsed}ms nations=${_nations.size} divs=${_divisions.size} clubs=${_clubs.size}")
        }
    }

    fun applyCareerOverlay(context: Context, careerId: String) {
        ensureLoaded(context)
        if (careerId.isBlank()) return
        val extra = CareerWorldDb.loadGeneratedClubs(context, careerId)
        val divOverrides = CareerWorldDb.loadClubDivisionOverrides()
        synchronized(this) {
            val merged = LinkedHashMap<String, ClubInfo>(baseClubs.size + extra.size)
            baseClubs.forEach { merged[it.id] = it }
            extra.forEach { merged[it.id] = it }
            divOverrides.forEach { (clubIntId, newDivId) ->
                val key = "c_$clubIntId"
                merged[key]?.let { c ->
                    merged[key] = c.copy(divisionId = newDivId)
                }
            }
            val list = merged.values.toList()
            _clubs = list
            clubMap = merged
            clubsByDivision = list.groupBy { it.divisionId }
        }
    }

    private fun buildNationalExpectation(reputation: Int): String {
        return when {
            reputation >= 8500 -> "Cạnh tranh chức vô địch giải đấu lớn"
            reputation >= 6500 -> "Vào vòng loại trực tiếp giải đấu lớn"
            reputation >= 4500 -> "Vượt qua vòng loại các giải đấu khu vực và châu lục"
            else -> "Cải thiện thứ hạng và thi đấu tốt ở giải khu vực"
        }
    }

    private fun buildBoardExpectation(rank: Int, total: Int): String {
        val ratio = rank.toDouble() / total.toDouble()
        return when {
            rank == 1 -> "Cạnh tranh chức vô địch giải đấu"
            ratio <= 0.22 -> "Giành suất dự cúp châu lục hoặc nhóm dẫn đầu"
            ratio <= 0.50 -> "Kết thúc ở nửa trên bảng xếp hạng"
            ratio <= 0.78 -> "Trụ hạng an toàn"
            else -> "Nỗ lực trụ hạng thành công"
        }
    }

    fun nationByCode(code: String): NationInfo {
        return nationMap[code] ?: _nations.first()
    }

    fun divisionsForNation(nationCode: String, includeExtra: Boolean = false): List<DivisionInfo> {
        val list = divisionsByNation[nationCode].orEmpty()
        val filtered = if (includeExtra) list else list.filterNot { it.isExtraDivision }
        return if (filtered.isNotEmpty()) filtered else list
    }

    fun divisionById(id: String): DivisionInfo? = divisionMap[id]

    fun clubsForDivision(divisionId: String): List<ClubInfo> {
        return clubsByDivision[divisionId].orEmpty()
    }

    fun clubById(id: String): ClubInfo? = clubMap[id]

    fun summaryText(): String {
        return "Mùa 2026/27: ${_nations.size} quốc gia (${_playableNations.size} có giải đấu), ${_divisions.size} hạng đấu, ${_clubs.size} câu lạc bộ"
    }

    fun formatBudget(gbpMillions: Double, currency: CurrencyUnit): String {
        return when (currency) {
            CurrencyUnit.GBP -> String.format(Locale.US, "%.1f triệu £", gbpMillions)
            CurrencyUnit.EUR -> String.format(Locale.US, "%.1f triệu €", gbpMillions * 1.18)
            CurrencyUnit.USD -> String.format(Locale.US, "%.1f triệu $", gbpMillions * 1.28)
            CurrencyUnit.VND -> String.format(Locale.US, "%.1f tỷ ₫", gbpMillions * 32.0)
        }
    }

    fun clubNameByIntId(clubId: Int): String {
        if (clubId <= 0) return "Cầu thủ tự do"
        return clubMap["c_$clubId"]?.name ?: "Câu lạc bộ #$clubId"
    }

    fun findClubIntIdByRoleSummary(roleSummary: String): Int {
        val exact = _clubs.firstOrNull { roleSummary.contains(it.name, ignoreCase = true) }
        return exact?.id?.removePrefix("c_")?.toIntOrNull() ?: -1
    }
}
