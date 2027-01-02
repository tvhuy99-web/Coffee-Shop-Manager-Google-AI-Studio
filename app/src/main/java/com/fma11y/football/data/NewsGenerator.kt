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
import java.util.Locale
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
        "The Football Chronicle", "L'Équipe Quốc Tế", "Gazzetta Châu Âu",
        "Kicker Quốc Tế", "Marca Quốc Tế", "Tạp chí Chiến Thuật 90'",
        "Thời Báo Sân Cỏ", "Bản Tin Bóng Đá Châu Âu", "Diễn Đàn Túc Cầu",
        "World Soccer Review", "Bóng Đá Toàn Cảnh", "Tin Nhanh Chuyển Nhượng",
        "Tạp chí Khán Đài"
    )

    private val agentNames = listOf(
        "Jorge Mendes-Silva", "Marco Bernardi", "David Whitaker", "Lukas Hoffmann",
        "Pierre Laurent", "Carlos Mendoza", "Henrik Lindqvist", "Paolo Moretti",
        "Tomás Delgado", "Sébastien Girard", "Martin O'Connor", "Bram van Dijk",
        "Đặng Minh Khôi", "Trần Quốc Bảo", "Rafael Oliveira", "Stefan Novak"
    )

    private val chairmanNames = listOf(
        "Hội đồng Quản trị", "Chủ tịch Richard Sterling", "Chủ tịch Roberto Conti",
        "Chủ tịch Jean-Luc Moreau", "Chủ tịch Andreas Weber", "Chủ tịch Miguel Torres",
        "Chủ tịch Nguyễn Hoàng Nam", "Chủ tịch Arthur Pendelton", "Tập đoàn Đầu tư Thể thao",
        "Chủ tịch Kenji Takahashi", "Chủ tịch Anders Holm", "Chủ tịch Carlos Herrera"
    )

    private val scoutNames = listOf(
        "Trưởng tuyển trạch Liam Gallagher", "Tuyển trạch viên Matteo Rossi",
        "Tuyển trạch viên Hans Müller", "Tuyển trạch viên Olivier Blanc",
        "Tuyển trạch viên Diego Navarro", "Tuyển trạch viên Lê Văn Hải",
        "Tuyển trạch viên Jan de Vries", "Tuyển trạch viên Viktor Petrov",
        "Tuyển trạch viên Callum Reid", "Tuyển trạch viên Thiago Costa",
        "Tuyển trạch viên Mikkel Sørensen", "Tuyển trạch viên Phạm Đức Anh"
    )

    private val coachNames = listOf(
        "Trợ lý Steve Harrison", "HLV chuyên môn Luca Ferretti",
        "Trợ lý Markus Brandt", "Trợ lý Julien Lefèvre",
        "HLV chuyên môn Sergio Molina", "Trợ lý Nguyễn Thành Công",
        "HLV thể lực Kevin Doyle", "Trợ lý Henrik Olsen",
        "HLV tấn công Bruno Teixeira", "HLV phòng ngự Franco Baresi-Jr",
        "Trợ lý Vũ Minh Tuấn", "HLV thủ môn Petr Horák"
    )

    private val physioNames = listOf(
        "Bác sĩ trưởng Dr. Claire Evans", "Bác sĩ Dr. Lorenzo Bellini",
        "Chuyên gia vật lý trị liệu Dr. Klaus Becker", "Bác sĩ Dr. Sophie Martin",
        "Bác sĩ Dr. Javier Ruiz", "Bác sĩ trưởng Trần Minh Đức",
        "Bác sĩ Dr. Hannah Lind", "Chuyên gia phục hồi Dr. Paul Davies",
        "Bác sĩ Dr. Elena Costa", "Bác sĩ Nguyễn Thị Lan Anh"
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
        "viêm gân Achilles" to "6 tuần",
        "căng cơ lưng dưới" to "12 ngày",
        "chấn thương cổ tay" to "10 ngày",
        "đau gân kheo nhẹ" to "9 ngày",
        "tụ máu bắp đùi" to "6 ngày"
    )

    private val positionsVi = listOf(
        "Tiền vệ cánh trái", "Tiền vệ trung tâm", "Hậu vệ phải",
        "Tiền vệ tấn công", "Trung vệ", "Tiền đạo cắm",
        "Tiền vệ phòng ngự", "Hậu vệ trái", "Tiền vệ cánh phải", "Thủ môn"
    )

    private val tacticStylesVi = listOf(
        "pressing tầm cao", "phòng ngự phản công sắc bén", "kiểm soát bóng chủ động",
        "tấn công biên tốc độ", "chuyển trạng thái nhanh", "sơ đồ 3 trung vệ linh hoạt",
        "phối hợp ngắn trung lộ", "bóng dài trực diện", "khối phòng ngự tầm trung chặt chẽ",
        "gegenpressing giàu năng lượng"
    )

    private val trainingFocusVi = listOf(
        "dứt điểm cận thành", "tình huống cố định", "pressing đồng bộ",
        "chuyền bóng một chạm", "thể lực cường độ cao", "bọc lót hàng thủ",
        "phản công tốc độ", "tạt bóng và không chiến", "thoát pressing từ sân nhà",
        "phối hợp tam giác biên"
    )

    private val weatherVi = listOf(
        "mưa lớn kéo dài khiến mặt sân ngập nước",
        "bão gió mạnh và mưa xối xả",
        "sương mù dày đặc hạn chế tầm nhìn",
        "mặt sân đóng băng cục bộ do rét đậm",
        "giông sét nguy hiểm gần khu vực sân vận động"
    )

    private val roundNamesVi = listOf(
        "Vòng 3", "Vòng 4", "Vòng 1/8", "Tứ kết", "Bán kết", "Vòng Play-off"
    )

    private val sampleScores = listOf(
        "1-0", "2-0", "2-1", "3-1", "3-2", "1-1", "2-2", "0-0", "4-1", "4-2", "3-0", "0-1", "1-2"
    )

    private val contractYearsPool = listOf("2 năm", "3 năm", "4 năm", "5 năm")
    private val percentPool = listOf("10%", "15%", "20%", "25%", "30%")

    private val routineIntlCodes = setOf(
        "COMP_INTL_CALLUP", "COMP_INTL_U21_CALLUP", "COMP_INTL_REPORT", "COMP_INTL_STAR_DISPLAY"
    )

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
            "CM_CAPTAIN_APPOINTMENT" to TimeSlice.AFTERNOON,
            "CLUB_FM_BACKROOM_ADVICE" to TimeSlice.AFTERNOON,
            "COMP_FRIENDLY_INVITE" to TimeSlice.AFTERNOON,
            "CM_FM_PRESS_PRE_MATCH" to TimeSlice.EVENING
        )
        val usedPlayers = mutableSetOf<Int>()
        for ((code, slice) in initialCodes) {
            buildItem(context, career, clubId, state, code, slice, rng, usedPlayerIds = usedPlayers)?.let {
                state.items.add(0, it)
                if (it.relatedPlayerId > 0) usedPlayers.add(it.relatedPlayerId)
            }
        }
        if (state.worldNewsEnabled) {
            val worldCodes = listOf("WORLD_BLOCKBUSTER_TRANSFER", "WORLD_WONDERKID_SPOTLIGHT", "WORLD_HOST_BIDS")
            for (code in worldCodes) {
                buildItem(context, career, clubId, state, code, TimeSlice.EVENING, rng, usedPlayerIds = usedPlayers)?.let {
                    state.items.add(0, it)
                }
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
        val recentCodes = state.items.take(40).map { it.typeCode }.toSet()
        val usedPlayerIds = mutableSetOf<Int>()

        val month = state.currentMonth
        val day = state.currentDay

        if (day == 1 && month == 7) {
            addIfEligible(context, career, clubId, state, "COMP_SEASON_RULES_CHANGE", TimeSlice.MORNING, rng, recentCodes, usedPlayerIds, created)
            addIfEligible(context, career, clubId, state, "CLUB_SEASON_TICKET_SALES", TimeSlice.AFTERNOON, rng, recentCodes, usedPlayerIds, created)
        }
        if (day == 1) {
            addIfEligible(context, career, clubId, state, "CLUB_FM_DUAL_CONFIDENCE", TimeSlice.MORNING, rng, recentCodes, usedPlayerIds, created)
            addIfEligible(context, career, clubId, state, "CLUB_FINANCE_MONTHLY", TimeSlice.MORNING, rng, recentCodes, usedPlayerIds, created)
        }
        if (day == 15 && month == 12) {
            addIfEligible(context, career, clubId, state, "CLUB_FM_YOUTH_PREVIEW", TimeSlice.MORNING, rng, recentCodes, usedPlayerIds, created)
        }
        if (day == 15 && month == 3) {
            addIfEligible(context, career, clubId, state, "CLUB_FM_YOUTH_INTAKE_DAY", TimeSlice.MORNING, rng, recentCodes, usedPlayerIds, created)
        }
        if ((month == 8 && day == 31) || (month == 1 && day == 31)) {
            addIfEligible(context, career, clubId, state, "TRANS_DEADLINE_DAY", TimeSlice.MORNING, rng, recentCodes, usedPlayerIds, created)
        }
        if (day % 7 == 0) {
            addIfEligible(context, career, clubId, state, "CLUB_FM_TRAINING_DIGEST", TimeSlice.MORNING, rng, recentCodes, usedPlayerIds, created)
        }

        val clubPool = buildSeasonalClubPool(context, month, state)
        val desiredClubCount = if (created.isEmpty()) rng.nextInt(2, 4) else rng.nextInt(1, 3)
        var guard = 0
        while (created.size < desiredClubCount && guard < 30 && clubPool.isNotEmpty()) {
            guard++
            val pick = clubPool[rng.nextInt(clubPool.size)]
            val slice = TimeSlice.fromCode(rng.nextInt(3))
            addIfEligible(context, career, clubId, state, pick, slice, rng, recentCodes, usedPlayerIds, created)
        }

        if (state.worldNewsEnabled) {
            val worldPool = ensureTemplates(context).values
                .filter { it.category == NewsCategory.WORLD_FOOTBALL }
                .map { it.typeCode }
            val worldCount = if (rng.nextInt(100) < 70) 1 else 2
            var wGuard = 0
            var wAdded = 0
            while (wAdded < worldCount && wGuard < 16 && worldPool.isNotEmpty()) {
                wGuard++
                val code = worldPool[rng.nextInt(worldPool.size)]
                if (addIfEligible(context, career, clubId, state, code, TimeSlice.EVENING, rng, recentCodes, usedPlayerIds, created)) {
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
            "{stadium}" to report.stadiumName,
            "{referee}" to report.refereeName,
            "{attendance}" to String.format(Locale.US, "%,d", report.attendance)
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

    private fun buildSeasonalClubPool(context: Context, month: Int, state: CareerInboxState): List<String> {
        val transferWindow = month in setOf(7, 8, 1)
        val intlMonth = month in setOf(9, 10, 11, 3, 6)
        val endSeasonMonth = month in setOf(4, 5)
        val excludedStatic = setOf(
            "CLUB_APPOINTMENT", "CLUB_FM_VISION", "COMP_SEASON_RULES_CHANGE",
            "CLUB_FM_YOUTH_PREVIEW", "CLUB_FM_YOUTH_INTAKE_DAY", "TRANS_DEADLINE_DAY",
            "COMP_POST_MATCH_REPORT", "CM_FM_TUNNEL_INTERVIEW"
        )
        val allClubCodes = ensureTemplates(context).values
            .filter { it.category != NewsCategory.WORLD_FOOTBALL && it.typeCode !in excludedStatic }
            .map { it.typeCode }

        val list = mutableListOf<String>()
        val gpSettings = SettingsStore(context).loadGameplay()
        val hideIntl = state.hideRoutineIntlNews || gpSettings.hideInternationalNews
        val hideLinkedRumours = gpSettings.hideLinkedTransferNews
        for (code in allClubCodes) {
            if (hideIntl && code in routineIntlCodes) continue
            if (hideLinkedRumours && code == "TRANS_RUMOUR_LEAK") continue
            if (!intlMonth && code in routineIntlCodes) continue
            if (!endSeasonMonth && (code == "COMP_CHAMPION_CROWNED" || code == "COMP_RELEGATION_BATTLE")) continue
            if (state.boardConfidence > 50 && (code == "JOB_BOARD_ULTIMATUM" || code == "JOB_SEAT_PRESSURE")) continue
            if (state.boardConfidence < 72 && code == "JOB_BOARD_CONTRACT_OFFER") continue
            if (!transferWindow && code.startsWith("TRANS_") && code !in setOf("TRANS_RUMOUR_LEAK", "TRANS_BOSMAN_PRECONTRACT_IN", "TRANS_BOSMAN_APPROACH_OUT", "TRANS_PLAYER_REQUESTS_LIST", "TRANS_SELL_ON_CLAUSE_WINDFALL")) {
                continue
            }
            list.add(code)
            if (transferWindow && code.startsWith("TRANS_")) {
                list.add(code)
            }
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
        usedPlayerIds: MutableSet<Int>,
        out: MutableList<CareerNewsItem>
    ): Boolean {
        val gpSettings = SettingsStore(context).loadGameplay()
        if ((state.hideRoutineIntlNews || gpSettings.hideInternationalNews) && typeCode in routineIntlCodes) return false
        if (gpSettings.hideLinkedTransferNews && typeCode == "TRANS_RUMOUR_LEAK") return false
        if (typeCode in recentCodes || out.any { it.typeCode == typeCode }) return false
        val item = buildItem(context, career, clubId, state, typeCode, slice, rng, usedPlayerIds = usedPlayerIds) ?: return false
        if (item.relatedPlayerId > 0) usedPlayerIds.add(item.relatedPlayerId)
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
        overrides: Map<String, String> = emptyMap(),
        usedPlayerIds: Set<Int> = emptySet()
    ): CareerNewsItem? {
        val tpl = ensureTemplates(context)[typeCode] ?: return null
        WorldCatalog.ensureLoaded(context)
        val userClub = WorldCatalog.clubById("c_$clubId")
        val clubName = userClub?.name ?: WorldCatalog.clubNameByIntId(clubId)
        val leagueName = userClub?.let { WorldCatalog.divisionById(it.divisionId)?.nameVi } ?: "Giải Vô địch Quốc gia"

        val stadiums = WorldExtraRepository.loadStadiums(context)
        val clubStadium = stadiums[clubId]
        val stadiumName = clubStadium?.name ?: "Sân vận động chính"
        val baseCapacity = (clubStadium?.capacity ?: 28000).coerceAtLeast(5000)
        val newCapacity = ((baseCapacity * (115 + rng.nextInt(30))) / 100 / 500) * 500
        val attendanceVal = (baseCapacity * (72 + rng.nextInt(27))) / 100

        val officials = WorldExtraRepository.loadOfficials(context)
        val refereeName = if (officials.isNotEmpty()) officials[rng.nextInt(officials.size)].name else "Trọng tài chính FIFA"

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

        val otherDivisions = WorldCatalog.divisions.filter { it.id != userClub?.divisionId && it.tier == 1 }
        val otherLeagueName = if (otherDivisions.isNotEmpty()) {
            otherDivisions[rng.nextInt(otherDivisions.size)].nameVi
        } else {
            "Giải Vô địch Châu Âu"
        }

        val majorNations = WorldCatalog.nations.filter { it.isMajor }
        val nationPool = if (majorNations.size >= 4) majorNations else WorldCatalog.nations
        val otherNationName = if (nationPool.isNotEmpty()) nationPool[rng.nextInt(nationPool.size)].nameVi else "Anh"
        val hostNation1 = if (nationPool.isNotEmpty()) nationPool[rng.nextInt(nationPool.size)].nameVi else "Tây Ban Nha"
        val hostNation2 = if (nationPool.size > 1) {
            val idx = rng.nextInt(nationPool.size)
            val pick = nationPool[idx].nameVi
            if (pick == hostNation1) nationPool[(idx + 1) % nationPool.size].nameVi else pick
        } else {
            "Ý"
        }

        val squad = if (clubId > 0) PlayerDatabase.getSquadForClub(context, clubId) else emptyList()
        val captainPlayer = squad.maxByOrNull { (state.currentYear - it.birthYear).coerceAtLeast(18) * 2 + it.ca }
        val youthSquadPlayer = squad.minByOrNull { state.currentYear - it.birthYear }

        val isWorld = tpl.category == NewsCategory.WORLD_FOOTBALL
        val needsExternalPlayer = isWorld || typeCode in setOf(
            "CLUB_FM_SCOUT_REPORT", "STAFF_SCOUT_ASSIGNMENT_DONE", "TRANS_ENQUIRY_REPLY",
            "TRANS_FM_AGENT_AVAILABILITY", "TRANS_WORK_PERMIT_GRANTED", "TRANS_WORK_PERMIT_REJECTED",
            "TRANS_MEDICAL_PASSED", "TRANS_MEDICAL_FAILED", "TRANS_BOSMAN_PRECONTRACT_IN"
        )
        val chosenPlayer: PlayerSummary? = when {
            typeCode == "WORLD_WONDERKID_SPOTLIGHT" || typeCode == "WORLD_GOLDEN_BOY" -> {
                pickUnused(PlayerDatabase.getWorldWonderkids(context, clubId, 2007, 45), usedPlayerIds, rng)
            }
            typeCode == "WORLD_LEGEND_RETIRING" -> {
                pickUnused(PlayerDatabase.getWorldVeterans(context, clubId, 1991, 45), usedPlayerIds, rng)
            }
            needsExternalPlayer -> {
                pickUnused(PlayerDatabase.getTopWorldStars(context, clubId, 60), usedPlayerIds, rng)
            }
            else -> {
                pickUnused(squad.take(22), usedPlayerIds, rng)
            }
        }

        val player3 = squad.filter { it.id != chosenPlayer?.id && it.id != captainPlayer?.id }.let {
            if (it.isNotEmpty()) it[rng.nextInt(it.size)] else null
        }

        val oppClubIntId = oppClub?.id?.removePrefix("c_")?.toIntOrNull() ?: -1
        val oppSquad = if (oppClubIntId > 0) PlayerDatabase.getSquadForClub(context, oppClubIntId) else emptyList()
        val player2Name = if (oppSquad.isNotEmpty()) {
            oppSquad[rng.nextInt(oppSquad.size.coerceAtMost(11))].displayName
        } else {
            "ngôi sao tấn công đối phương"
        }

        val resolvedOtherClubName = if (chosenPlayer != null && chosenPlayer.clubId > 0 && chosenPlayer.clubId != clubId) {
            WorldCatalog.clubNameByIntId(chosenPlayer.clubId)
        } else {
            otherClub?.name ?: "CLB châu Âu"
        }

        val currency = SettingsStore(context).loadGameplay().currency
        val rawMillions = ((chosenPlayer?.value ?: 12_000_000).coerceAtLeast(1_500_000) / 1_000_000.0) * (0.85 + rng.nextDouble() * 0.55)
        val amountLabel = WorldCatalog.formatBudget(rawMillions, currency)
        val fineMillions = (0.05 + rng.nextDouble() * 0.45)
        val fineLabel = WorldCatalog.formatBudget(fineMillions, currency)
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
            "{otherLeague}" to otherLeagueName,
            "{stadium}" to stadiumName,
            "{capacity}" to String.format(Locale.US, "%,d", baseCapacity),
            "{newCapacity}" to String.format(Locale.US, "%,d", newCapacity),
            "{attendance}" to String.format(Locale.US, "%,d", attendanceVal),
            "{player}" to (chosenPlayer?.displayName ?: "Trụ cột đội một"),
            "{player2}" to player2Name,
            "{player3}" to (player3?.displayName ?: "cầu thủ dự bị"),
            "{captain}" to (captainPlayer?.displayName ?: "Đội trưởng"),
            "{youthPlayer}" to (youthSquadPlayer?.displayName ?: "tài năng trẻ học viện"),
            "{referee}" to refereeName,
            "{agent}" to agentNames[rng.nextInt(agentNames.size)],
            "{chairman}" to chairmanNames[rng.nextInt(chairmanNames.size)],
            "{scoutName}" to scoutNames[rng.nextInt(scoutNames.size)],
            "{coachName}" to coachNames[rng.nextInt(coachNames.size)],
            "{physioName}" to physioNames[rng.nextInt(physioNames.size)],
            "{amount}" to amountLabel,
            "{fineAmount}" to fineLabel,
            "{wage}" to wageLabel,
            "{injury}" to injName,
            "{duration}" to injDur,
            "{season}" to career.season.ifBlank { "${state.currentYear}/${(state.currentYear + 1) % 100}" },
            "{year}" to (histSample?.third?.toString() ?: (state.currentYear + rng.nextInt(1, 5)).toString()),
            "{paper}" to newspapers[rng.nextInt(newspapers.size)],
            "{nation}" to career.managerNationality.ifBlank { "Việt Nam" },
            "{otherNation}" to otherNationName,
            "{hostNation1}" to hostNation1,
            "{hostNation2}" to hostNation2,
            "{score}" to sampleScores[rng.nextInt(sampleScores.size)],
            "{recordVal}" to (rng.nextInt(12, 48).toString()),
            "{position}" to (chosenPlayer?.positionLabelVi?.ifBlank { null } ?: positionsVi[rng.nextInt(positionsVi.size)]),
            "{age}" to age.toString(),
            "{ca}" to (chosenPlayer?.ca ?: 155).toString(),
            "{contractYears}" to contractYearsPool[rng.nextInt(contractYearsPool.size)],
            "{percent}" to percentPool[rng.nextInt(percentPool.size)],
            "{banGames}" to rng.nextInt(2, 5).toString(),
            "{weather}" to weatherVi[rng.nextInt(weatherVi.size)],
            "{roundName}" to roundNamesVi[rng.nextInt(roundNamesVi.size)],
            "{tacticStyle}" to tacticStylesVi[rng.nextInt(tacticStylesVi.size)],
            "{trainingFocus}" to trainingFocusVi[rng.nextInt(trainingFocusVi.size)]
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

    private fun pickUnused(list: List<PlayerSummary>, usedIds: Set<Int>, rng: Random): PlayerSummary? {
        if (list.isEmpty()) return null
        val fresh = list.filter { it.id !in usedIds }
        val pool = if (fresh.isNotEmpty()) fresh else list
        return pool[rng.nextInt(pool.size)]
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
            String.format(Locale.US, "%.1f triệu %s/tuần", converted / 1_000_000.0, symbol)
        } else {
            String.format(Locale.US, "%,d %s/tuần", converted, symbol)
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
