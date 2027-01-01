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

    @Volatile
    private var worldRulesRoot: JSONObject? = null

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

    private fun loadWorldRules(context: Context): JSONObject {
        worldRulesRoot?.let { return it }
        synchronized(this) {
            worldRulesRoot?.let { return it }
            val obj = readGzipJson(context, "data/2026/world_rules_2026.json.bin")
            worldRulesRoot = obj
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

    private fun jsonArrayToStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }

    private fun jsonArrayToInt4(arr: JSONArray?, fallback: IntArray): IntArray {
        if (arr == null || arr.length() < 4) return fallback
        return intArrayOf(
            arr.optInt(0, fallback[0]),
            arr.optInt(1, fallback[1]),
            arr.optInt(2, fallback[2]),
            arr.optInt(3, fallback[3])
        )
    }

    private fun translateTieCodes(codes: List<String>): List<String> {
        val out = mutableListOf("Điểm số")
        codes.forEach { raw ->
            val label = when (raw.lowercase(Locale.US)) {
                "gd" -> "Hiệu số bàn thắng bại (HS)"
                "gf" -> "Số bàn thắng (BT)"
                "h2h" -> "Thành tích đối đầu trực tiếp (H2H)"
                "wins" -> "Số trận thắng"
                "away_goals" -> "Bàn thắng sân khách"
                "fair_play" -> "Chỉ số Fair-Play"
                else -> null
            }
            if (label != null && label !in out) out.add(label)
        }
        if (out.size == 1) {
            out.add("Hiệu số bàn thắng bại (HS)")
            out.add("Số bàn thắng (BT)")
        }
        return out
    }

    private fun buildRegistrationText(maxSquad: Int, maxForeignSquad: Int, maxForeignMatch: Int): String {
        val parts = mutableListOf<String>()
        if (maxSquad > 0) parts.add("Tối đa $maxSquad cầu thủ đăng ký")
        else parts.add("Không giới hạn danh sách đăng ký")
        if (maxForeignSquad > 0) parts.add("Tối đa $maxForeignSquad ngoại binh/đội hình")
        if (maxForeignMatch > 0) parts.add("Tối đa $maxForeignMatch ngoại binh/trận")
        if (maxForeignSquad <= 0 && maxForeignMatch <= 0) parts.add("Không giới hạn ngoại binh")
        return parts.joinToString(" • ")
    }

    private fun buildCupSummaryText(cupTeams: Int, hasSuperCup: Boolean, isDefault: Boolean): String {
        val cupPart = when {
            cupTeams > 0 -> "Cúp Quốc gia ($cupTeams đội, thể thức loại trực tiếp)"
            isDefault -> "Cúp Quốc gia & Cúp Liên đoàn (thể thức loại trực tiếp chuẩn Anh)"
            else -> "Cúp Quốc gia (thể thức loại trực tiếp)"
        }
        val superPart = if (hasSuperCup) " • Có Siêu Cúp Quốc gia đầu mùa" else ""
        return cupPart + superPart
    }

    fun getLeagueRules(
        context: Context,
        divisionId: String,
        divisionName: String,
        tier: Int,
        clubCount: Int
    ): LeagueRulesSummary {
        WorldCatalog.ensureLoaded(context)
        val wr = loadWorldRules(context)
        val defaultObj = wr.optJSONObject("defaultRule")
        val nationsObj = wr.optJSONObject("nations")
        val divisionsObj = wr.optJSONObject("divisions")

        val overrideLr = loadOverrideCalendar(context).optJSONObject("league_rules")
        val dateTable = overrideLr?.optJSONObject("date_table")
        val mappedName = dateTable?.optString(divisionName, "")?.ifBlank { divisionName } ?: divisionName

        val divRule = divisionsObj?.optJSONObject(divisionName)
            ?: divisionsObj?.optJSONObject(mappedName)
        val nationCode = WorldCatalog.divisionById(divisionId)?.nationCode?.uppercase(Locale.US).orEmpty()
        val nationRule = if (nationCode.isNotEmpty()) nationsObj?.optJSONObject(nationCode) else null

        val defTie = jsonArrayToStringList(defaultObj?.optJSONArray("tie")).ifEmpty {
            listOf("gd", "gf", "h2h", "wins")
        }
        val defBe = if (tier == 1) {
            jsonArrayToInt4(defaultObj?.optJSONArray("beTop"), intArrayOf(0, 0, 0, 3))
        } else {
            jsonArrayToInt4(defaultObj?.optJSONArray("beLower"), intArrayOf(2, 4, 0, 3))
        }
        val defTw = jsonArrayToStringList(defaultObj?.optJSONArray("tw")).ifEmpty {
            listOf("14/06–31/08", "01/01–31/01")
        }
        val defMaxSquad = defaultObj?.optInt("maxSquad", 25) ?: 25
        val defMaxForeignSquad = defaultObj?.optInt("maxForeignSquad", 0) ?: 0
        val defMaxForeignMatch = defaultObj?.optInt("maxForeignMatch", 0) ?: 0
        val defRedBan = defaultObj?.optInt("redBan", 1) ?: 1

        var legs = defaultObj?.optInt("legs", 2) ?: 2
        var tieCodes = defTie
        var be = defBe
        var prizeUnitGbp = 0
        var seasonWindow = ""
        var transferWindows = defTw
        var maxSquad = defMaxSquad
        var maxForeignSquad = defMaxForeignSquad
        var maxForeignMatch = defMaxForeignMatch
        var redBan = defRedBan
        var cupTeams = 0
        var hasSuperCup = true

        val hasCustomRule = divRule != null || nationRule != null
        val sourceLabel = if (hasCustomRule) "Quy tắc riêng của giải đấu" else "Chuẩn Ngoại hạng Anh (mặc định)"

        if (nationRule != null) {
            seasonWindow = nationRule.optString("season", "")
            val nTw = jsonArrayToStringList(nationRule.optJSONArray("tw"))
            if (nTw.isNotEmpty()) transferWindows = nTw
            maxSquad = nationRule.optInt("maxSquad", defMaxSquad)
            maxForeignSquad = nationRule.optInt("maxForeignSquad", defMaxForeignSquad)
            maxForeignMatch = nationRule.optInt("maxForeignMatch", defMaxForeignMatch)
            redBan = nationRule.optInt("redBan", defRedBan).coerceAtLeast(1)
            cupTeams = nationRule.optInt("cupTeams", 0)
            hasSuperCup = nationRule.optBoolean("hasSuperCup", false)

            val tiersArr = nationRule.optJSONArray("tiers")
            var matchedTier: JSONObject? = null
            if (tiersArr != null && tiersArr.length() > 0) {
                for (i in 0 until tiersArr.length()) {
                    val tObj = tiersArr.optJSONObject(i) ?: continue
                    if (tObj.optInt("tier", -1) == tier) {
                        matchedTier = tObj
                        break
                    }
                }
                if (matchedTier == null) matchedTier = tiersArr.optJSONObject(0)
            }
            if (matchedTier != null) {
                legs = matchedTier.optInt("legs", 2).coerceIn(1, 4)
                tieCodes = jsonArrayToStringList(matchedTier.optJSONArray("tie")).ifEmpty { defTie }
                be = jsonArrayToInt4(matchedTier.optJSONArray("be"), defBe)
            }
        }

        if (divRule != null) {
            legs = divRule.optInt("legs", legs).coerceIn(1, 4)
            tieCodes = jsonArrayToStringList(divRule.optJSONArray("tie")).ifEmpty { tieCodes }
            be = jsonArrayToInt4(divRule.optJSONArray("be"), be)
            prizeUnitGbp = divRule.optInt("unit", 0)
        } else if (!hasCustomRule) {
            val baseCal = loadBaseCalendar(context)
            val tbComp = baseCal.optJSONObject("league_tie_breaks")?.optJSONObject("competitions")
            val legacyCodes = jsonArrayToStringList(tbComp?.optJSONArray(divisionName))
            if (legacyCodes.isNotEmpty()) tieCodes = legacyCodes
        }

        val effectiveCount = clubCount.coerceAtLeast(2)
        val halfRounds = if (effectiveCount % 2 == 0) effectiveCount - 1 else effectiveCount
        val totalRounds = halfRounds * legs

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

        val maxRelegTotal = (effectiveCount / 3).coerceAtLeast(if (effectiveCount >= 6) 1 else 0)
        val rawReleg = be[3].coerceIn(0, maxRelegTotal)
        val rawRelegPlayoff = be[2].coerceIn(0, (maxRelegTotal - rawReleg).coerceAtLeast(0))

        val maxPromoTotal = if (tier > 1) (effectiveCount / 2).coerceAtLeast(1) else 0
        val rawPromo = if (tier > 1) be[0].coerceIn(0, maxPromoTotal) else 0
        val rawPromoPlayoff = if (tier > 1) be[1].coerceIn(0, (maxPromoTotal - rawPromo).coerceAtLeast(0)) else 0

        val usesH2h = tieCodes.firstOrNull()?.equals("h2h", ignoreCase = true) == true
        val tiebreakersVi = translateTieCodes(tieCodes)
        val twFormatted = transferWindows.mapIndexed { idx, w -> "Kỳ ${idx + 1}: $w" }
        val seasonLabel = seasonWindow.ifBlank { "Tháng 8 – Tháng 5 (Chuẩn châu Âu)" }
        val regText = buildRegistrationText(maxSquad, maxForeignSquad, maxForeignMatch)
        val discText = "Thẻ đỏ trực tiếp: treo giò $redBan trận • Đủ 5 thẻ vàng: treo giò 1 trận"
        val cupText = buildCupSummaryText(cupTeams, hasSuperCup, !hasCustomRule)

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
            promoSpots = rawPromo,
            playoffSpots = rawPromoPlayoff,
            relegationSpots = rawReleg,
            legs = legs,
            tieBreakerCodes = tieCodes,
            relegPlayoffSpots = rawRelegPlayoff,
            seasonWindowVi = seasonLabel,
            transferWindowsVi = twFormatted,
            registrationRuleVi = regText,
            disciplineRuleVi = discText,
            cupSummaryVi = cupText,
            prizeUnitGbp = prizeUnitGbp,
            ruleSourceLabel = sourceLabel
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
