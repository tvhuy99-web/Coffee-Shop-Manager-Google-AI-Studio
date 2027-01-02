package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.ManagerRelationship
import com.fma11y.football.model.MediaHeadline
import com.fma11y.football.model.MediaWorldState
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PressOption
import com.fma11y.football.model.PressQuestion
import com.fma11y.football.model.PressSession
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.StaffProfile
import com.fma11y.football.model.StaffRoleCategory
import com.fma11y.football.model.TimeSlice
import org.json.JSONObject

class MediaEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_media_$safeId", Context.MODE_PRIVATE)

    companion object {
        const val MIND_PRAISE_MANAGER = "PRAISE_MANAGER"
        const val MIND_PRESSURE_MANAGER = "PRESSURE_MANAGER"
        const val MIND_PRAISE_STAR = "PRAISE_STAR_PLAYER"
    }

    private fun loadRulesJson(): JSONObject {
        return runCatching {
            val raw = context.assets.open("data/media_press_rules_vi.json").bufferedReader().use { it.readText() }
            JSONObject(raw)
        }.getOrElse { JSONObject() }
    }

    fun mindGameCooldownDays(): Int = loadRulesJson().optInt("mindGameCooldownDays", 7).coerceIn(3, 14)

    private fun preMatchIntervalDays(): Int = loadRulesJson().optInt("preMatchIntervalDays", 6).coerceIn(3, 14)

    fun loadState(): MediaWorldState {
        val raw = prefs.getString("media_world_state", null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { MediaWorldState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null) return parsed
        }
        val fresh = MediaWorldState()
        saveState(fresh)
        return fresh
    }

    fun saveState(state: MediaWorldState) {
        prefs.edit().putString("media_world_state", state.toJson().toString()).apply()
    }

    fun computeMediaStyleVi(state: MediaWorldState): String = when {
        state.delegatedCount > state.attendedCount && state.delegatedCount >= 2 ->
            "Kín tiếng (Thường giao Trợ lý HLV trả lời báo chí)"
        state.mindGameCount >= 3 && state.mindGameCount >= state.calmCount ->
            "Bậc thầy Tâm lý chiến (Sắc sảo, giỏi gây áp lực)"
        state.passionateCount > state.calmCount ->
            "Nhiệt huyết & Gần gũi (Truyền lửa mạnh mẽ)"
        state.calmCount > 0 ->
            "Điềm tĩnh & Chuyên nghiệp (Kiểm soát truyền thông tốt)"
        else ->
            "Cân bằng (Chưa định hình phong cách rõ rệt)"
    }

    fun findAssistantManager(clubId: Int): StaffProfile? {
        if (clubId <= 0) return null
        val staff = PlayerDatabase.getClubStaffProfiles(context, clubId)
        return staff.firstOrNull {
            it.roleCategory == StaffRoleCategory.ASSISTANT || it.jobCode.contains("assistant", ignoreCase = true)
        }
    }

    fun findOpponentManager(clubId: Int): StaffProfile? {
        if (clubId <= 0) return null
        val staff = PlayerDatabase.getClubStaffProfiles(context, clubId)
        return staff.firstOrNull {
            it.jobCode.equals("manager", ignoreCase = true) || it.jobCode.contains("head_coach", ignoreCase = true)
        } ?: staff.firstOrNull { it.roleCategory == StaffRoleCategory.ASSISTANT }
    }

    fun findRivalClubs(userClubId: Int): List<Pair<Int, String>> {
        if (userClubId <= 0) return emptyList()
        WorldCatalog.ensureLoaded(context)
        val userClub = WorldCatalog.clubById(userClubId.toString()) ?: return emptyList()
        return WorldCatalog.clubsForDivision(userClub.divisionId)
            .mapNotNull { c ->
                val id = c.id.toIntOrNull() ?: return@mapNotNull null
                if (id == userClubId) null else Pair(id, c.name)
            }
            .sortedBy { it.second }
    }

    fun createPressSession(
        typeCode: String,
        opponentName: String,
        opponentClubId: Int,
        currentEpochDay: Int,
        dateLabelVi: String
    ): PressSession {
        val st = loadState()
        val rules = loadRulesJson()
        val templatesObj = rules.optJSONObject("templates")
        val qArr = templatesObj?.optJSONArray(typeCode) ?: templatesObj?.optJSONArray("PRE_MATCH")
        val oppLabel = opponentName.ifBlank { "đối thủ sắp tới" }
        val questions = mutableListOf<PressQuestion>()
        if (qArr != null) {
            for (i in 0 until qArr.length()) {
                val qObj = qArr.optJSONObject(i) ?: continue
                val prompt = qObj.optString("promptVi").replace("{opponent}", oppLabel)
                val ops = mutableListOf<PressOption>()
                val opArr = qObj.optJSONArray("options")
                if (opArr != null) {
                    for (j in 0 until opArr.length()) {
                        val o = opArr.optJSONObject(j) ?: continue
                        ops.add(
                            PressOption(
                                toneCode = o.optString("toneCode", "CALM"),
                                toneLabelVi = o.optString("toneLabelVi"),
                                textVi = o.optString("textVi").replace("{opponent}", oppLabel),
                                fanDelta = o.optInt("fanDelta", 0),
                                boardDelta = o.optInt("boardDelta", 0),
                                moraleDelta = o.optInt("moraleDelta", 0),
                                styleTag = o.optString("styleTag", "CALM"),
                                headlineVi = o.optString("headlineVi").replace("{opponent}", oppLabel)
                            )
                        )
                    }
                }
                if (prompt.isNotBlank() && ops.isNotEmpty()) {
                    questions.add(PressQuestion(prompt, ops))
                }
            }
        }
        val title = when (typeCode) {
            "CRISIS" -> "Họp báo khẩn cấp về phong độ và tương lai"
            else -> "Họp báo trước trận gặp $oppLabel"
        }
        val session = PressSession(
            id = "press_${currentEpochDay}_${typeCode}",
            typeCode = typeCode,
            titleVi = title,
            opponentName = oppLabel,
            opponentClubId = opponentClubId,
            createdEpochDay = currentEpochDay,
            dateLabelVi = dateLabelVi,
            status = "PENDING",
            questions = questions
        )
        st.pendingSession = session
        saveState(st)
        return session
    }

    private fun applyConfidenceAndMorale(
        fanDelta: Int,
        boardDelta: Int,
        moraleDelta: Int,
        inboxStateOverride: CareerInboxState?
    ): CareerInboxState {
        val newsStore = NewsStore(context, careerId)
        val inbox = inboxStateOverride ?: newsStore.load()
        inbox.fanConfidence = (inbox.fanConfidence + fanDelta).coerceIn(10, 100)
        inbox.boardConfidence = (inbox.boardConfidence + boardDelta).coerceIn(10, 100)
        inbox.lockerMorale = (inbox.lockerMorale + moraleDelta).coerceIn(10, 100)
        if (inboxStateOverride == null) {
            newsStore.save(inbox)
        }
        val dynEngine = DynamicsEngine(context, careerId)
        val dyn = dynEngine.loadState()
        dyn.atmosphere = (dyn.atmosphere + moraleDelta).coerceIn(10, 100)
        dyn.managerialSupport = (dyn.managerialSupport + (moraleDelta / 2)).coerceIn(10, 100)
        dynEngine.saveState(dyn)
        return inbox
    }

    private fun pushHeadline(state: MediaWorldState, dateLabelVi: String, headlineVi: String, sourceVi: String) {
        if (headlineVi.isBlank()) return
        state.headlines.add(0, MediaHeadline(dateLabelVi, headlineVi, sourceVi))
        while (state.headlines.size > 25) {
            state.headlines.removeAt(state.headlines.lastIndex)
        }
    }

    private fun postMediaNews(
        inboxStateOverride: CareerInboxState?,
        typeCode: String,
        sender: String,
        title: String,
        body: String,
        currentEpochDay: Int,
        dateLabelVi: String,
        responseLevel: ResponseLevel = ResponseLevel.INFO
    ) {
        val newsStore = NewsStore(context, careerId)
        val inbox = inboxStateOverride ?: newsStore.load()
        inbox.items.add(
            0,
            CareerNewsItem(
                id = inbox.nextNewsId++,
                typeCode = typeCode,
                category = NewsCategory.CONTRACTS_MEDIA,
                sender = sender,
                title = title,
                body = body,
                dateEpochDay = currentEpochDay,
                dateLabelVi = dateLabelVi,
                slice = TimeSlice.AFTERNOON,
                importance = if (responseLevel == ResponseLevel.OPTIONAL_ACTION) 4 else 3,
                responseLevel = responseLevel,
                isRead = false
            )
        )
        if (inboxStateOverride == null) {
            newsStore.save(inbox)
        }
    }

    fun completePressConference(
        chosenOptionIndices: List<Int>,
        dateLabelVi: String,
        currentEpochDay: Int,
        inboxStateOverride: CareerInboxState? = null
    ): String {
        val st = loadState()
        val session = st.pendingSession ?: return "Hiện không có buổi họp báo nào đang chờ trả lời."

        var totalFan = 0
        var totalBoard = 0
        var totalMorale = 0
        var bestHeadline = ""

        session.questions.forEachIndexed { idx, q ->
            val optIdx = chosenOptionIndices.getOrElse(idx) { 0 }.coerceIn(0, (q.options.size - 1).coerceAtLeast(0))
            val opt = q.options.getOrNull(optIdx) ?: return@forEachIndexed
            totalFan += opt.fanDelta
            totalBoard += opt.boardDelta
            totalMorale += opt.moraleDelta
            when (opt.styleTag.uppercase()) {
                "PASSIONATE" -> st.passionateCount++
                "MINDGAME" -> st.mindGameCount++
                else -> st.calmCount++
            }
            if (bestHeadline.isBlank() || kotlin.math.abs(opt.fanDelta + opt.moraleDelta) >= 4) {
                bestHeadline = opt.headlineVi
            }
        }

        val cappedFan = totalFan.coerceIn(-8, 8)
        val cappedBoard = totalBoard.coerceIn(-6, 6)
        val cappedMorale = totalMorale.coerceIn(-6, 8)

        applyConfidenceAndMorale(cappedFan, cappedBoard, cappedMorale, inboxStateOverride)

        val summary = "Hoàn thành ${session.titleVi}. Tác động: CĐV ${formatSigned(cappedFan)}, Ban lãnh đạo ${formatSigned(cappedBoard)}, Tinh thần phòng thay đồ ${formatSigned(cappedMorale)}."
        session.status = "ATTENDED"
        session.summaryVi = summary
        st.attendedCount++
        st.recentSessions.add(0, session)
        while (st.recentSessions.size > 12) st.recentSessions.removeAt(st.recentSessions.lastIndex)
        st.pendingSession = null

        val headline = bestHeadline.ifBlank { session.titleVi }
        pushHeadline(st, dateLabelVi, headline, "Báo Thể thao 24h")
        saveState(st)

        postMediaNews(
            inboxStateOverride = inboxStateOverride,
            typeCode = "PRESS_SUMMARY",
            sender = "Phóng viên Thể thao 24h",
            title = "Điểm báo: $headline",
            body = "$summary\nPhong cách ứng xử hiện tại: ${computeMediaStyleVi(st)}.",
            currentEpochDay = currentEpochDay,
            dateLabelVi = dateLabelVi
        )
        return summary
    }

    fun delegatePressToAssistant(
        clubId: Int,
        dateLabelVi: String,
        currentEpochDay: Int,
        inboxStateOverride: CareerInboxState? = null
    ): String {
        val st = loadState()
        val session = st.pendingSession ?: return "Hiện không có buổi họp báo nào đang chờ trả lời."
        val asst = findAssistantManager(clubId)

        val fanDelta: Int
        val boardDelta: Int
        val moraleDelta: Int
        val detailLine: String
        val headline: String

        if (asst != null) {
            val score = (asst.attrs.manManagement + asst.attrs.motivating) / 2
            when {
                score >= 15 -> {
                    fanDelta = 3
                    boardDelta = 2
                    moraleDelta = 3
                    detailLine = "Trợ lý ${asst.displayName} (Quản lý ${asst.attrs.manManagement}, Khích lệ ${asst.attrs.motivating}) trả lời báo chí cực kỳ khéo léo và truyền cảm hứng tốt."
                    headline = "Trợ lý ${asst.displayName} ghi điểm mạnh trong buổi họp báo thay HLV trưởng"
                }
                score >= 11 -> {
                    fanDelta = 1
                    boardDelta = 1
                    moraleDelta = 2
                    detailLine = "Trợ lý ${asst.displayName} (Quản lý ${asst.attrs.manManagement}, Khích lệ ${asst.attrs.motivating}) hoàn thành tròn vai buổi họp báo."
                    headline = "Trợ lý ${asst.displayName} giữ thông điệp an toàn trước trận gặp ${session.opponentName}"
                }
                else -> {
                    fanDelta = -1
                    boardDelta = 0
                    moraleDelta = 0
                    detailLine = "Trợ lý ${asst.displayName} (Quản lý ${asst.attrs.manManagement}, Khích lệ ${asst.attrs.motivating}) trả lời khá rập khuôn khiến phóng viên chưa thực sự hài lòng."
                    headline = "Trợ lý ${asst.displayName} có buổi họp báo nhạt nhòa thay HLV trưởng"
                }
            }
        } else {
            fanDelta = -2
            boardDelta = -1
            moraleDelta = -1
            detailLine = "CLB hiện chưa có Trợ lý HLV chính thức nên đại diện truyền thông phải trả lời thay, gây ấn tượng thiếu chuyên nghiệp."
            headline = "HLV trưởng vắng mặt, CLB bỏ trống ghế trả lời họp báo trước trận"
        }

        applyConfidenceAndMorale(fanDelta, boardDelta, moraleDelta, inboxStateOverride)

        val summary = "$detailLine Tác động: CĐV ${formatSigned(fanDelta)}, Ban lãnh đạo ${formatSigned(boardDelta)}, Phòng thay đồ ${formatSigned(moraleDelta)}."
        session.status = "DELEGATED"
        session.summaryVi = summary
        st.delegatedCount++
        st.recentSessions.add(0, session)
        while (st.recentSessions.size > 12) st.recentSessions.removeAt(st.recentSessions.lastIndex)
        st.pendingSession = null

        pushHeadline(st, dateLabelVi, headline, "Bản tin CLB")
        saveState(st)

        postMediaNews(
            inboxStateOverride = inboxStateOverride,
            typeCode = "PRESS_DELEGATED",
            sender = asst?.displayName ?: "Phòng Truyền thông CLB",
            title = "Báo cáo họp báo ủy quyền: ${session.titleVi}",
            body = summary,
            currentEpochDay = currentEpochDay,
            dateLabelVi = dateLabelVi
        )
        return summary
    }

    fun getRelationshipForClub(state: MediaWorldState, targetClubId: Int): ManagerRelationship? {
        return state.relationships.firstOrNull { it.clubId == targetClubId }
    }

    fun sendMindGame(
        targetClubId: Int,
        actionCode: String,
        currentEpochDay: Int,
        dateLabelVi: String,
        inboxStateOverride: CareerInboxState? = null
    ): String {
        if (targetClubId <= 0) return "Không xác định được CLB đối thủ."
        val st = loadState()
        val cooldown = mindGameCooldownDays()
        WorldCatalog.ensureLoaded(context)
        val clubName = WorldCatalog.clubNameByIntId(targetClubId).ifBlank { "CLB #$targetClubId" }
        val rivalMgr = findOpponentManager(targetClubId)
        val mgrId = rivalMgr?.id ?: (-targetClubId)
        val mgrName = rivalMgr?.displayName ?: "HLV trưởng $clubName"

        val existing = st.relationships.firstOrNull { it.clubId == targetClubId }
        if (existing != null && currentEpochDay - existing.lastMindGameEpochDay < cooldown) {
            val left = cooldown - (currentEpochDay - existing.lastMindGameEpochDay)
            return "Bạn vừa phát biểu về $mgrName ($clubName). Cần chờ thêm $left ngày trước khi tiếp tục phát ngôn."
        }

        val rel = existing ?: ManagerRelationship(
            managerId = mgrId,
            managerName = mgrName,
            clubId = targetClubId,
            clubName = clubName,
            score = 0,
            lastMindGameEpochDay = -100
        ).also { st.relationships.add(0, it) }

        val topStar = PlayerDatabase.getSquadForClubByTier(context, targetClubId, CareerWorldDb.TIER_FIRST)
            .maxByOrNull { it.ca }
        val starName = topStar?.displayName ?: "ngôi sao chủ lực của $clubName"

        val relDelta: Int
        val fanDelta: Int
        val moraleDelta: Int
        val headline: String
        val rivalReply: String

        when (actionCode) {
            MIND_PRAISE_MANAGER -> {
                relDelta = 10
                fanDelta = 1
                moraleDelta = 1
                st.calmCount++
                headline = "HLV dành lời khen ngợi đẳng cấp cho đồng nghiệp $mgrName ($clubName)"
                rivalReply = "$mgrName ($clubName) cảm kích đáp lại trên báo chí: \"Tôi rất trân trọng sự tôn trọng từ người đồng nghiệp. Hy vọng hai đội sẽ cống hiến một trận đấu đẹp.\""
            }
            MIND_PRESSURE_MANAGER -> {
                relDelta = -12
                fanDelta = 2
                moraleDelta = 2
                st.mindGameCount++
                headline = "Khẩu chiến bùng nổ: HLV công khai gây áp lực lên $mgrName của $clubName"
                rivalReply = "$mgrName ($clubName) lập tức phản pháo gay gắt: \"Hãy lo cho đội bóng của ông trước đi! Những chiêu trò tâm lý này không thể làm lung lay $clubName.\""
            }
            else -> {
                relDelta = -4
                fanDelta = 1
                moraleDelta = 1
                st.mindGameCount++
                headline = "HLV bất ngờ khen ngợi $starName của $clubName trên mặt báo"
                rivalReply = "$mgrName ($clubName) tỏ ra cảnh giác: \"$starName đang hạnh phúc tại $clubName. Tôi không thích việc HLV đội khác liên tục nhắc tên học trò của mình.\""
            }
        }

        rel.score = (rel.score + relDelta).coerceIn(-100, 100)
        rel.lastMindGameEpochDay = currentEpochDay

        applyConfidenceAndMorale(fanDelta, 0, moraleDelta, inboxStateOverride)
        pushHeadline(st, dateLabelVi, headline, "Bóng đá Toàn cảnh")
        saveState(st)

        postMediaNews(
            inboxStateOverride = inboxStateOverride,
            typeCode = "MIND_GAME_REPLY",
            sender = "Bóng đá Toàn cảnh",
            title = "Phản hồi từ $mgrName ($clubName)",
            body = "$rivalReply\nQuan hệ hiện tại với $mgrName: ${rel.relationLabelVi()}.",
            currentEpochDay = currentEpochDay,
            dateLabelVi = dateLabelVi
        )

        return "$rivalReply\nQuan hệ với $mgrName: ${rel.relationLabelVi()}."
    }

    fun runDailyMediaTick(
        clubId: Int,
        seasonState: LeagueSeasonState?,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ) {
        if (clubId <= 0) return
        val st = loadState()
        if (st.pendingSession != null) return

        val dateLabel = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING)

        if (inboxState.boardConfidence <= 42 && currentEpochDay - st.lastAutoPressEpochDay >= 10) {
            val session = createPressSession("CRISIS", "", -1, currentEpochDay, dateLabel)
            val updated = loadState()
            updated.lastAutoPressEpochDay = currentEpochDay
            saveState(updated)
            postMediaNews(
                inboxStateOverride = inboxState,
                typeCode = "PRESS_INVITE_CRISIS",
                sender = "Phòng Truyền thông CLB",
                title = "Mời họp báo khẩn cấp: ${session.titleVi}",
                body = "Niềm tin của Ban lãnh đạo đang ở mức báo động (${inboxState.boardConfidence}%). Báo chí đang yêu cầu một buổi họp báo giải trình. Hãy vào mục Truyền thông, Họp báo & Tâm lý chiến để trực tiếp trả lời hoặc giao cho Trợ lý HLV.",
                currentEpochDay = currentEpochDay,
                dateLabelVi = dateLabel,
                responseLevel = ResponseLevel.OPTIONAL_ACTION
            )
            return
        }

        if (currentEpochDay - st.lastAutoPressEpochDay < preMatchIntervalDays()) return
        val nextFix = seasonState?.fixtures?.firstOrNull {
            !it.played &&
                (it.homeClubId == clubId || it.awayClubId == clubId) &&
                it.epochDay == currentEpochDay + 1
        } ?: return

        val oppId = if (nextFix.homeClubId == clubId) nextFix.awayClubId else nextFix.homeClubId
        val oppName = if (nextFix.homeClubId == clubId) nextFix.awayName else nextFix.homeName
        val session = createPressSession("PRE_MATCH", oppName, oppId, currentEpochDay, dateLabel)
        val updated = loadState()
        updated.lastAutoPressEpochDay = currentEpochDay
        saveState(updated)

        postMediaNews(
            inboxStateOverride = inboxState,
            typeCode = "PRESS_INVITE_PREMATCH",
            sender = "Phòng Truyền thông CLB",
            title = "Lịch họp báo trước trận gặp $oppName",
            body = "Ngày mai đội bóng sẽ đối đầu $oppName (${nextFix.dateLabelVi}). Buổi họp báo trước trận (${session.questions.size} câu hỏi) đã sẵn sàng. Hãy vào mục Truyền thông, Họp báo & Tâm lý chiến để trực tiếp phát biểu hoặc ủy quyền cho Trợ lý HLV.",
            currentEpochDay = currentEpochDay,
            dateLabelVi = dateLabel,
            responseLevel = ResponseLevel.OPTIONAL_ACTION
        )
    }

    private fun formatSigned(value: Int): String = if (value > 0) "+$value" else "$value"
}
