package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.LeagueRulesSummary
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.zip.GZIPInputStream

object CalendarDataRepository {
    @Volatile
    private var fixtureDatesRoot: JSONObject? = null

    @Volatile
    private var baseCalendarRoot: JSONObject? = null

    @Volatile
    private var overrideCalendarRoot: JSONObject? = null

    @Volatile
    private var historyRoot: JSONObject? = null

    private fun readGzipJson(context: Context, assetPath: String): JSONObject {
        return runCatching {
            val raw = context.assets.open(assetPath).use { ins ->
                GZIPInputStream(ins).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
            JSONObject(raw)
        }.getOrElse {
            AppLogger.e("CAL", "Failed to load $assetPath", it)
            JSONObject()
        }
    }

    private fun loadFixtureDates(context: Context): JSONObject {
        fixtureDatesRoot?.let { return it }
        synchronized(this) {
            fixtureDatesRoot?.let { return it }
            val obj = readGzipJson(context, "data/2026/fixture_dates.json.bin")
            fixtureDatesRoot = obj
            return obj
        }
    }

    private fun loadBaseCalendar(context: Context): JSONObject {
        baseCalendarRoot?.let { return it }
        synchronized(this) {
            baseCalendarRoot?.let { return it }
            val obj = readGzipJson(context, "data/2026/base_calendar.json.bin")
            baseCalendarRoot = obj
            return obj
        }
    }

    private fun loadOverrideCalendar(context: Context): JSONObject {
        overrideCalendarRoot?.let { return it }
        synchronized(this) {
            overrideCalendarRoot?.let { return it }
            val obj = WorldExtraRepository.loadCalendarRaw(context)
            overrideCalendarRoot = obj
            return obj
        }
    }

    private fun loadHistoryRoot(context: Context): JSONObject {
        historyRoot?.let { return it }
        synchronized(this) {
            historyRoot?.let { return it }
            val obj = readGzipJson(context, "data/2026/history.json.bin")
            historyRoot = obj
            return obj
        }
    }

    fun epochDayToDateLabelVi(epochDay: Int): String {
        val cal = Calendar.getInstance().apply {
            timeInMillis = epochDay.toLong() * 86_400_000L + 43_200_000L
        }
        val weekdays = arrayOf("CN", "T2", "T3", "T4", "T5", "T6", "T7")
        val dow = weekdays[cal.get(Calendar.DAY_OF_WEEK).coerceIn(1, 7) - 1]
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val m = cal.get(Calendar.MONTH) + 1
        val y = cal.get(Calendar.YEAR)
        return String.format(Locale.US, "%s %02d/%02d/%04d", dow, d, m, y)
    }

    fun getRoundEpochDays(
        context: Context,
        divisionName: String,
        seasonYear: Int,
        neededRounds: Int
    ): List<Int> {
        val fd = loadFixtureDates(context)
        val firstYear = fd.optInt("first_year", 1993)
        val lastYear = fd.optInt("last_year", 2050)
        val clampedLookupYear = seasonYear.coerceIn(firstYear, lastYear)

        val overrideLr = loadOverrideCalendar(context).optJSONObject("league_rules")
        val dateTable = overrideLr?.optJSONObject("date_table")
        val mappedName = dateTable?.optString(divisionName, "")?.ifBlank { divisionName } ?: divisionName

        val leaguesObj = fd.optJSONObject("leagues")
        val leagueEntry = leaguesObj?.optJSONObject(mappedName)
            ?: leaguesObj?.optJSONObject(divisionName)

        val jan1Epoch = NewsStore.toEpochDay(seasonYear, 1, 1)
        val extracted = mutableListOf<Int>()

        if (leagueEntry != null) {
            val yearsObj = leagueEntry.optJSONObject("years")
            val yearArr = yearsObj?.optJSONArray(clampedLookupYear.toString())
                ?: yearsObj?.optJSONArray(lastYear.toString())
                ?: yearsObj?.optJSONArray("2026")
            if (yearArr != null && yearArr.length() > 0) {
                for (i in 0 until yearArr.length()) {
                    val row = yearArr.optJSONArray(i) ?: continue
                    val dayOffset = row.optInt(0, -1)
                    if (dayOffset >= 0) {
                        extracted.add(jan1Epoch + dayOffset)
                    }
                }
            }
        }

        if (extracted.size >= neededRounds) {
            return extracted.sorted().take(neededRounds)
        }

        val fallback = mutableListOf<Int>()
        if (extracted.isNotEmpty()) {
            fallback.addAll(extracted.sorted())
        }
        var cursor = if (fallback.isNotEmpty()) {
            fallback.last() + 7
        } else {
            NewsStore.toEpochDay(seasonYear, 8, 15)
        }
        while (fallback.size < neededRounds) {
            val cal = Calendar.getInstance().apply {
                timeInMillis = cursor.toLong() * 86_400_000L + 43_200_000L
            }
            val m = cal.get(Calendar.MONTH) + 1
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val isFifaBreak = (m in setOf(9, 10, 11, 3) && d in 8..16)
            if (!isFifaBreak) {
                fallback.add(cursor)
            }
            cursor += 7
        }
        return fallback
    }

    fun getLeagueRules(
        context: Context,
        divisionId: String,
        divisionName: String,
        tier: Int,
        clubCount: Int
    ): LeagueRulesSummary {
        val baseCal = loadBaseCalendar(context)
        val tbComp = baseCal.optJSONObject("league_tie_breaks")?.optJSONObject("competitions")
        val tbArr = tbComp?.optJSONArray(divisionName)
        val codes = mutableListOf<String>()
        if (tbArr != null) {
            for (i in 0 until tbArr.length()) {
                val c = tbArr.optString(i, "")
                if (c.isNotBlank()) codes.add(c)
            }
        }
        val usesH2h = codes.any { it.equals("h2h", ignoreCase = true) } ||
            divisionName.contains("Spanish", ignoreCase = true) ||
            divisionName.contains("Italian", ignoreCase = true)

        val tiebreakersVi = if (usesH2h) {
            listOf("Điểm số", "Thành tích đối đầu trực tiếp (H2H)", "Hiệu số bàn thắng bại (HS)", "Số bàn thắng (BT)")
        } else {
            listOf("Điểm số", "Hiệu số bàn thắng bại (HS)", "Số bàn thắng (BT)", "Thành tích đối đầu trực tiếp (H2H)")
        }

        val effectiveCount = clubCount.coerceAtLeast(2)
        val totalRounds = if (effectiveCount % 2 == 0) (effectiveCount - 1) * 2 else effectiveCount * 2

        val clSpots = when {
            tier == 1 && effectiveCount >= 18 -> 4
            tier == 1 && effectiveCount >= 12 -> 2
            tier == 1 -> 1
            else -> 0
        }
        val elSpots = when {
            tier == 1 && effectiveCount >= 18 -> 2
            tier == 1 && effectiveCount >= 12 -> 2
            tier == 1 -> 1
            else -> 0
        }
        val promoSpots = if (tier > 1 && effectiveCount >= 10) 2 else if (tier > 1) 1 else 0
        val playoffSpots = if (tier > 1 && effectiveCount >= 16) 4 else if (tier > 1 && effectiveCount >= 10) 2 else 0
        val relegationSpots = when {
            effectiveCount >= 18 -> 3
            effectiveCount >= 12 -> 2
            effectiveCount >= 6 -> 1
            else -> 0
        }

        return LeagueRulesSummary(
            divisionId = divisionId,
            divisionName = divisionName,
            tier = tier,
            clubCount = effectiveCount,
            totalRounds = totalRounds,
            usesHeadToHead = usesH2h,
            tiebreakersVi = tiebreakersVi,
            clSpots = clSpots,
            elSpots = elSpots,
            promoSpots = promoSpots,
            playoffSpots = playoffSpots,
            relegationSpots = relegationSpots
        )
    }

    fun getPastChampionsForDivision(context: Context, divisionId: String, limit: Int = 15): List<Pair<Int, String>> {
        val compIntId = divisionId.substringAfterLast("_").toIntOrNull() ?: return emptyList()
        val root = loadHistoryRoot(context)
        val arr = root.optJSONArray("competitions") ?: return emptyList()
        WorldCatalog.ensureLoaded(context)
        val hits = mutableListOf<Pair<Int, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("competition", -1) != compIntId) continue
            val year = o.optInt("year", 0)
            val winnerId = o.optInt("winner", -1)
            if (year > 0 && winnerId > 0) {
                hits.add(year to WorldCatalog.clubNameByIntId(winnerId))
            }
        }
        return hits.sortedByDescending { it.first }.take(limit)
    }
}
