package com.fma11y.football.data

import android.content.Context
import android.os.SystemClock
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.CurrencyUnit
import com.fma11y.football.model.NewsActionOption
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.SavedCareerSummary
import com.fma11y.football.model.SavedMatchReport
import com.fma11y.football.model.TimeSlice
import org.json.JSONArray
import kotlin.random.Random

object NewsGenerator {
    private data class NewsTemplate(
        val typeCode: String,
        val category: NewsCategory,
        val sender: String,
        val importance: Int,
        val responseLevel: ResponseLevel,
        val titles: List<String>,
        val bodies: List<String>,
        val options: List<NewsActionOption>,
        val fanReactions: List<String>
    )

    @Volatile
    private var templateMap: Map<String, NewsTemplate>? = null

    private val newspapers = listOf(
        "Thể Thao 24h", "Nhật Báo Bóng Đá", "Bóng Đá Thế Giới",
        "The Football Chronicle", "L'Équipe Quốc Tế", "Gazzetta Châu Âu", "Kicker Quốc Tế"
    )

    private val injuriesVi = listOf(
        "căng cơ đùi sau" to "2 tuần",
        "bong gân cổ chân" to "3 tuần",
        "chấn thương bắp chân" to "10 ngày",
        "giãn dây chằng đầu gối" to "5 tuần",
        "đau cơ háng" to "2 tuần",
        "chấn thương bàn chân" to "3 tuần",
        "cảm cúm nặng" to "4 ngày",
        "va chạm vùng ống đồng" to "1 tuần",
        "rách cơ đùi" to "4 tuần",
        "viêm gân Achilles" to "6 tuần"
    )

    private val positionsVi = listOf(
        "Tiền vệ cánh trái", "Tiền vệ trung tâm", "Hậu vệ phải",
        "Tiền vệ tấn công", "Trung vệ", "Tiền đạo cắm"
    )

    private val routineIntlCodes = setOf("COMP_INTL_CALLUP", "COMP_INTL_U21_CALLUP", "COMP_INTL_REPORT")

    private fun ensureTemplates(context: Context): Map<String, NewsTemplate> {
        templateMap?.let { return it }
        synchronized(this) {
            templateMap?.let { return it }
            val start = SystemClock.elapsedRealtime()
            val map = LinkedHashMap<String, NewsTemplate>()
            val res = runCatching {
                val raw = context.assets.open("data/news_templates_vi.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val code = o.optString("typeCode", "")
                    if (code.isBlank()) continue
                    val titles = jsonStringList(o.optJSONArray("titles"))
                    val bodies = jsonStringList(o.optJSONArray("bodies"))
                    val fans = jsonStringList(o.optJSONArray("fanReactions"))
                    val opts = mutableListOf<NewsActionOption>()
                    val optArr = o.optJSONArray("options")
                    if (optArr != null) {
                        for (j in 0 until optArr.length()) {
                            optArr.optJSONObject(j)?.let { opts.add(NewsActionOption.fromJson(it)) }
                        }
                    }
                    if (titles.isNotEmpty() && bodies.isNotEmpty()) {
                        map[code] = NewsTemplate(
                            typeCode = code,
                            category = NewsCategory.fromCode(o.optString("category", "staff_club")),
                            sender = o.optString("sender", "Câu lạc bộ"),
                            importance = o.optInt("importance", 0),
                            responseLevel = ResponseLevel.fromCode(o.optInt("responseLevel", 0)),
                            titles = titles,
                            bodies = bodies,
                            options = opts,
                            fanReactions = fans
                        )
                    }
                }
            }
            if (res.isFailure) {
                AppLogger.e("NEWS", "Failed to load news_templates_vi.json", res.exceptionOrNull())
            }
            AppLogger.metric("NEWS", "load_templates", "${SystemClock.elapsedRealtime() - start}ms types=${map.size}")
            templateMap = map
            return map
        }
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "")
            if (s.isNotBlank()) out.add(s)
        }
        return out
    }

    fun templateCount(context: Context): Int = ensureTemplates(context).size

    fun generateInitialCareerNews(
        context: Context,
        career: SavedCareerSummary,
        clubId: Int,
        state: CareerInboxState
    ) {
        if (state.items.isNotEmpty()) return
        val rng = Random(career.createdAtMillis xor 0x51A7L)
        val initialCodes = listOf(
            "CLUB_APPOINTMENT" to TimeSlice.MORNING,
            "CLUB_FM_VISION" to TimeSlice.MORNING,
            "COMP_FIXTURES_DRAWN" to TimeSlice.MORNING,
            "CLUB_FM_BACKROOM_ADVICE" to TimeSlice.AFTERNOON,
            "COMP_FRIENDLY_INVITE" to TimeSlice.AFTERNOON,
            "CM_FM_PRESS_PRE_MATCH" to TimeSlice.EVENING
        )
        for ((code, slice) in initialCodes) {
            buildItem(context, career, clubId, state, code, slice, rng)?.let { state.items.add(0, it) }
        }
        if (state.worldNewsEnabled) {
            val worldCodes = listOf("WORLD_BLOCKBUSTER_TRANSFER", "WORLD_WONDERKID_SPOTLIGHT")
            for (code in worldCodes) {
                buildItem(context, career, clubId, state, code, TimeSlice.EVENING, rng)?.let { state.items.add(0, it) }
            }
        }
        state.items.sortByDescending { it.id }
        AppLogger.event("NEWS", "init_career_news", "count" to state.items.size, "clubId" to clubId)
    }

    fun generateDailyNews(
        context: Context,
        career: SavedCareerSummary,
        clubId: Int,
        state: CareerInboxState
    ): List<CareerNewsItem> {
        val epochDay = NewsStore.toEpochDay(state.currentYear, state.currentMonth, state.currentDay)
        val rng = Random(epochDay.toLong() * 31_337L + clubId.toLong() * 97L + state.nextNewsId.toLong())
        val created = mutableListOf<CareerNewsItem>()
        val recentCodes = state.items.take(18).map { it.typeCode }.toSet()

        val month = state.currentMonth
        val day = state.currentDay

        if (day == 1 && month == 7) {
            addIfEligible(context, career, clubId, state, "COMP_SEASON_RULES_CHANGE", TimeSlice.MORNING, rng, recentCodes, created)
        }
        if (day == 1) {
            addIfEligible(context, career, clubId, state, "CLUB_FM_DUAL_CONFIDENCE", TimeSlice.MORNING, rng, recentCodes, created)
            addIfEligible(context, career, clubId, state, "CLUB_FINANCE_MONTHLY", TimeSlice.MORNING, rng, recentCodes, created)
        }
        if (day == 15 && month == 12) {
            addIfEligible(context, career, clubId, state, "CLUB_FM_YOUTH_PREVIEW", TimeSlice.MORNING, rng, recentCodes, created)
        }
        if (day == 15 && month == 3) {
            addIfEligible(context, career, clubId, state, "CLUB_FM_YOUTH_INTAKE_DAY", TimeSlice.MORNING, rng, recentCodes, created)
        }
        if ((month == 8 && day == 31) || (month == 1 && day == 31)) {
            addIfEligible(context, career, clubId, state, "TRANS_DEADLINE_DAY", TimeSlice.MORNING, rng, recentCodes, created)
        }
        if (day % 7 == 0) {
            addIfEligible(context, career, clubId, state, "CLUB_FM_TRAINING_DIGEST", TimeSlice.MORNING, rng, recentCodes, created)
        }

        val clubPool = buildSeasonalClubPool(month, state)
        val desiredClubCount = if (created.isEmpty()) rng.nextInt(2, 4) else rng.nextInt(1, 3)
        var guard = 0
        while (created.size < desiredClubCount && guard < 20) {
            guard++
            val pick = clubPool[rng.nextInt(clubPool.size)]
            val slice = TimeSlice.fromCode(rng.nextInt(3))
            addIfEligible(context, career, clubId, state, pick, slice, rng, recentCodes, created)
        }

        if (state.worldNewsEnabled) {
            val worldPool = listOf(
                "WORLD_BLOCKBUSTER_TRANSFER",
                "WORLD_BOSMAN_COUP",
                "WORLD_TRANSFER_RECORD_BROKEN",
                "WORLD_TOP_LEAGUES_ROUNDUP",
                "WORLD_GIANT_UPSET",
                "WORLD_UCL_SPOTLIGHT",
                "WORLD_HISTORY_MILESTONE",
                "WORLD_BALLON_DOR",
                "WORLD_GOLDEN_SHOE",
                "WORLD_GOLDEN_BOY",
                "WORLD_WONDERKID_SPOTLIGHT",
                "WORLD_LEGEND_RETIRING",
                "WORLD_BIG_CLUB_MANAGER_CHANGE",
                "WORLD_SUPERSTAR_INJURY"
            )
            val worldCount = if (rng.nextInt(100) < 75) 1 else 2
            var wGuard = 0
            var wAdded = 0
            while (wAdded < worldCount && wGuard < 12) {
                wGuard++
                val code = worldPool[rng.nextInt(worldPool.size)]
                if (addIfEligible(context, career, clubId, state, code, TimeSlice.EVENING, rng, recentCodes, created)) {
                    wAdded++
                }
            }
        }

        if (created.isNotEmpty()) {
            created.forEach { state.items.add(0, it) }
            state.items.sortByDescending { it.id }
            AppLogger.event("NEWS", "daily_generated", "date" to "${state.currentDay}/${state.currentMonth}/${state.currentYear}", "added" to created.size, "mustRespond" to state.pendingMustRespondCount())
        }
        return created
    }

    fun generatePostMatchNews(
        context: Context,
        career: SavedCareerSummary,
        clubId: Int,
        state: CareerInboxState,
        report: SavedMatchReport
    ): List<CareerNewsItem> {
        if (report.matchId.isBlank() || state.lastMatchReportedId == report.matchId) return emptyList()
        state.lastMatchReportedId = report.matchId
        val rng = Random(report.playedAtMillis)
        val isHome = report.homeClubId == clubId
        val oppName = if (isHome) report.awayName else report.homeName
        val scoreText = "${report.homeGoals}-${report.awayGoals}"
        val overrides = mapOf(
            "{opponent}" to oppName,
            "{score}" to scoreText,
            "{stadium}" to report.stadiumName
        )
        val added = mutableListOf<CareerNewsItem>()
        buildItem(context, career, clubId, state, "COMP_POST_MATCH_REPORT", TimeSlice.EVENING, rng, overrides)?.let {
            state.items.add(0, it)
            added.add(it)
        }
        buildItem(context, career, clubId, state, "CM_FM_TUNNEL_INTERVIEW", TimeSlice.EVENING, rng, overrides)?.let {
            state.items.add(0, it)
            added.add(it)
        }
        val myGoals = if (isHome) report.homeGoals else report.awayGoals
        val oppGoals = if (isHome) report.awayGoals else report.homeGoals
        when {
            myGoals > oppGoals -> {
                state.boardConfidence = (state.boardConfidence + 2).coerceAtMost(100)
                state.fanConfidence = (state.fanConfidence + 3).coerceAtMost(100)
                state.lockerMorale = (state.lockerMorale + 3).coerceAtMost(100)
            }
            myGoals < oppGoals -> {
                state.boardConfidence = (state.boardConfidence - 2).coerceAtLeast(10)
                state.fanConfidence = (state.fanConfidence - 3).coerceAtLeast(10)
                state.lockerMorale = (state.lockerMorale - 3).coerceAtLeast(10)
            }
        }
        state.items.sortByDescending { it.id }
        AppLogger.event("NEWS", "post_match_news", "matchId" to report.matchId, "score" to scoreText, "added" to added.size)
        return added
    }

    private fun buildSeasonalClubPool(month: Int, state: CareerInboxState): List<String> {
        val transferWindow = month in setOf(7, 8, 1)
        val list = mutableListOf(
            "CLUB_FM_OPPOSITION_REPORT",
            "CLUB_FM_SCOUT_REPORT",
            "CLUB_FM_BACKROOM_ADVICE",
            "CLUB_FM_LOAN_REPORT",
            "CM_MEDIA_PRAISE_PLAYER",
            "CM_FM_PLAYING_TIME_UNHAPPY",
            "CM_FM_PRESS_PRE_MATCH",
            "CM_LEARNED_NEW_POSITION",
            "CM_CONTRACT_EXPIRING",
            "CM_PLAYER_DEMANDS_NEW_DEAL",
            "INJ_TRAINING_INJURY",
            "INJ_RECOVERED",
            "INJ_FM_FATIGUE_WARNING",
            "INJ_BAN_YELLOWS",
            "COMP_UPCOMING_RUN",
            "COMP_TEAM_OF_WEEK",
            "COMP_PLAYER_OF_MONTH",
            "COMP_CUP_DRAW",
            "REC_ATTENDANCE_RECORD",
            "REC_UNBEATEN_RUN",
            "JOB_MANAGER_SACKED",
            "JOB_MANAGER_APPOINTED"
        )
        if (transferWindow) {
            list.addAll(
                listOf(
                    "TRANS_BID_RECEIVED",
                    "TRANS_LOAN_OFFER_IN",
                    "TRANS_ENQUIRY_REPLY",
                    "TRANS_FM_AGENT_AVAILABILITY",
                    "TRANS_FM_INTERMEDIARY_OFFLOAD",
                    "TRANS_FM_TRANSFERROOM_PITCH",
                    "TRANS_RIVAL_HIJACK",
                    "TRANS_RUMOUR_LEAK",
                    "COMP_FRIENDLY_INVITE",
                    "COMP_EURO_REGISTRATION"
                )
            )
        } else {
            list.addAll(
                listOf(
                    "CM_FM_TEAM_LEADERS_CONCERN",
                    "CM_MANAGER_MIND_GAMES",
                    "CM_DISCIPLINE_FINE",
                    "INJ_BAN_APPEAL",
                    "COMP_EURO_DRAW",
                    "COMP_GOAL_OF_MONTH",
                    "COMP_PROMOTION_RACE",
                    "JOB_CLUB_OFFER",
                    "JOB_SHORTLIST_CANDIDATES"
                )
            )
        }
        if (!state.hideRoutineIntlNews && month in setOf(9, 10, 11, 3, 6)) {
            list.addAll(routineIntlCodes)
        }
        if (state.boardConfidence <= 45) {
            list.add("JOB_BOARD_ULTIMATUM")
            list.add("JOB_SEAT_PRESSURE")
        }
        return list
    }

    private fun addIfEligible(
        context: Context,
        career: SavedCareerSummary,
        clubId: Int,
        state: CareerInboxState,
        typeCode: String,
        slice: TimeSlice,
        rng: Random,
        recentCodes: Set<String>,
        out: MutableList<CareerNewsItem>
    ): Boolean {
        if (state.hideRoutineIntlNews && typeCode in routineIntlCodes) return false
        if (typeCode in recentCodes || out.any { it.typeCode == typeCode }) return false
        val item = buildItem(context, career, clubId, state, typeCode, slice, rng) ?: return false
        out.add(item)
        return true
    }

    private fun buildItem(
        context: Context,
        career: SavedCareerSummary,
        clubId: Int,
        state: CareerInboxState,
        typeCode: String,
        slice: TimeSlice,
        rng: Random,
        overrides: Map<String, String> = emptyMap()
    ): CareerNewsItem? {
        val tpl = ensureTemplates(context)[typeCode] ?: return null
        WorldCatalog.ensureLoaded(context)
        val userClub = WorldCatalog.clubById("c_$clubId")
        val clubName = userClub?.name ?: WorldCatalog.clubNameByIntId(clubId)
        val leagueName = userClub?.let { WorldCatalog.divisionById(it.divisionId)?.nameVi } ?: "Giải Vô địch Quốc gia"
        val stadiumName = resolveStadiumName(context, clubId)

        val sameDivClubs = if (userClub != null) {
            WorldCatalog.clubsForDivision(userClub.divisionId).filter { it.id != userClub.id }
        } else {
            emptyList()
        }
        val allOtherClubs = WorldCatalog.clubs.filter { it.id != "c_$clubId" }
        val oppClub = (if (sameDivClubs.isNotEmpty()) sameDivClubs else allOtherClubs).let {
            if (it.isNotEmpty()) it[rng.nextInt(it.size)] else null
        }
        val otherClub = allOtherClubs.let {
            if (it.isNotEmpty()) it[rng.nextInt(it.size)] else oppClub
        }

        val isWorld = tpl.category == NewsCategory.WORLD_FOOTBALL
        val chosenPlayer: PlayerSummary? = when {
            typeCode == "WORLD_WONDERKID_SPOTLIGHT" || typeCode == "WORLD_GOLDEN_BOY" -> {
                val wk = PlayerDatabase.getWorldWonderkids(context, clubId, 2007, 30)
                if (wk.isNotEmpty()) wk[rng.nextInt(wk.size)] else null
            }
            typeCode == "WORLD_LEGEND_RETIRING" -> {
                val vets = PlayerDatabase.getWorldVeterans(context, clubId, 1991, 30)
                if (vets.isNotEmpty()) vets[rng.nextInt(vets.size)] else null
            }
            isWorld || typeCode == "CLUB_FM_SCOUT_REPORT" || typeCode == "TRANS_ENQUIRY_REPLY" || typeCode == "TRANS_FM_AGENT_AVAILABILITY" -> {
                val stars = PlayerDatabase.getTopWorldStars(context, clubId, 40)
                if (stars.isNotEmpty()) stars[rng.nextInt(stars.size)] else null
            }
            else -> {
                val squad = if (clubId > 0) PlayerDatabase.getSquadForClub(context, clubId) else emptyList()
                if (squad.isNotEmpty()) squad[rng.nextInt(squad.size.coerceAtMost(18))] else null
            }
        }

        val oppClubIntId = oppClub?.id?.removePrefix("c_")?.toIntOrNull() ?: -1
        val oppSquad = if (oppClubIntId > 0) PlayerDatabase.getSquadForClub(context, oppClubIntId) else emptyList()
        val player2Name = oppSquad.firstOrNull()?.displayName ?: "ngôi sao tấn công đối phương"

        val resolvedOtherClubName = if (chosenPlayer != null && chosenPlayer.clubId > 0 && chosenPlayer.clubId != clubId) {
            WorldCatalog.clubNameByIntId(chosenPlayer.clubId)
        } else {
            otherClub?.name ?: "CLB châu Âu"
        }

        val currency = SettingsStore(context).loadGameplay().currency
        val rawMillions = ((chosenPlayer?.value ?: 12_000_000).coerceAtLeast(1_500_000) / 1_000_000.0) * (0.9 + rng.nextDouble() * 0.45)
        val amountLabel = WorldCatalog.formatBudget(rawMillions, currency)
        val wageVal = (chosenPlayer?.wage ?: 45_000).coerceAtLeast(5_000)
        val wageLabel = formatWageShort(wageVal, currency)
        val (injName, injDur) = injuriesVi[rng.nextInt(injuriesVi.size)]
        val age = (state.currentYear - (chosenPlayer?.birthYear ?: 2001)).coerceIn(16, 42)
        val histSample = if (typeCode == "WORLD_HISTORY_MILESTONE") WorldExtraRepository.sampleCompetitionHistory(context, rng) else null

        val tokens = mutableMapOf(
            "{manager}" to career.managerFullName.ifBlank { "HLV" },
            "{club}" to clubName,
            "{opponent}" to (oppClub?.name ?: "Đội đối thủ"),
            "{otherClub}" to (histSample?.first ?: resolvedOtherClubName),
            "{league}" to (histSample?.second ?: leagueName),
            "{stadium}" to stadiumName,
            "{player}" to (chosenPlayer?.displayName ?: "Trụ cột đội một"),
            "{player2}" to player2Name,
            "{amount}" to amountLabel,
            "{wage}" to wageLabel,
            "{injury}" to injName,
            "{duration}" to injDur,
            "{season}" to career.season.ifBlank { "${state.currentYear}/${(state.currentYear + 1) % 100}" },
            "{year}" to (histSample?.third?.toString() ?: state.currentYear.toString()),
            "{paper}" to newspapers[rng.nextInt(newspapers.size)],
            "{nation}" to career.managerNationality.ifBlank { "Việt Nam" },
            "{score}" to "2-1",
            "{recordVal}" to (rng.nextInt(12, 48).toString()),
            "{position}" to (chosenPlayer?.positionLabelVi?.ifBlank { null } ?: positionsVi[rng.nextInt(positionsVi.size)]),
            "{age}" to age.toString(),
            "{ca}" to (chosenPlayer?.ca ?: 155).toString()
        )
        overrides.forEach { (k, v) -> tokens[k] = v }

        val title = applyTokens(tpl.titles[rng.nextInt(tpl.titles.size)], tokens)
        val body = applyTokens(tpl.bodies[rng.nextInt(tpl.bodies.size)], tokens)
        val fan = if (tpl.fanReactions.isNotEmpty()) applyTokens(tpl.fanReactions[rng.nextInt(tpl.fanReactions.size)], tokens) else ""
        val options = tpl.options.map {
            it.copy(
                labelVi = applyTokens(it.labelVi, tokens),
                resultNoticeVi = applyTokens(it.resultNoticeVi, tokens)
            )
        }

        val id = state.nextNewsId++
        val epochDay = NewsStore.toEpochDay(state.currentYear, state.currentMonth, state.currentDay)
        val dateLabel = NewsStore.formatDateVi(state.currentYear, state.currentMonth, state.currentDay, slice)

        return CareerNewsItem(
            id = id,
            typeCode = tpl.typeCode,
            category = tpl.category,
            sender = tpl.sender,
            title = title,
            body = body,
            dateEpochDay = epochDay,
            dateLabelVi = dateLabel,
            slice = slice,
            importance = tpl.importance,
            responseLevel = tpl.responseLevel,
            options = options,
            relatedPlayerId = chosenPlayer?.id ?: -1,
            relatedPlayerName = chosenPlayer?.displayName ?: "",
            relatedClubId = chosenPlayer?.clubId ?: oppClubIntId,
            fanReaction = fan,
            isRead = false
        )
    }

    private fun resolveStadiumName(context: Context, clubId: Int): String {
        val stadiums = WorldExtraRepository.loadStadiums(context)
        return stadiums[clubId]?.name ?: "Sân vận động chính"
    }

    private fun formatWageShort(gbpWeekly: Int, currency: CurrencyUnit): String {
        val (rate, symbol) = when (currency) {
            CurrencyUnit.GBP -> 1.0 to "£"
            CurrencyUnit.EUR -> 1.17 to "€"
            CurrencyUnit.USD -> 1.27 to "$"
            CurrencyUnit.VND -> 32000.0 to "₫"
        }
        val converted = (gbpWeekly * rate).toLong()
        return if (converted >= 1_000_000L) {
            String.format(java.util.Locale.US, "%.1f triệu %s/tuần", converted / 1_000_000.0, symbol)
        } else {
            String.format(java.util.Locale.US, "%,d %s/tuần", converted, symbol)
        }
    }

    private fun applyTokens(template: String, tokens: Map<String, String>): String {
        var out = template
        tokens.forEach { (k, v) ->
            if (out.contains(k)) out = out.replace(k, v)
        }
        return out
    }
}
