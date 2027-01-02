package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.ClubDynamicsState
import com.fma11y.football.model.CodeOfConductConfig
import com.fma11y.football.model.DynamicsInteractionResult
import com.fma11y.football.model.DynamicsTickOutcome
import com.fma11y.football.model.HierarchyTier
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerHierarchyEntry
import com.fma11y.football.model.PlayerPromise
import com.fma11y.football.model.PromiseType
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.TimeSlice
import org.json.JSONObject
import kotlin.math.roundToInt

class DynamicsEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_dynamics_$safeId", Context.MODE_PRIVATE)

    companion object {
        const val ACTION_PRAISE_FORM = "PRAISE_FORM"
        const val ACTION_CRITICIZE_FORM = "CRITICIZE_FORM"
        const val ACTION_PRAISE_TRAINING = "PRAISE_TRAINING"
        const val ACTION_CRITICIZE_TRAINING = "CRITICIZE_TRAINING"
        const val ACTION_DISCIPLINE_WARN = "DISCIPLINE_WARN"
        const val ACTION_DISCIPLINE_FINE_1W = "DISCIPLINE_FINE_1W"
        const val ACTION_DISCIPLINE_FINE_2W = "DISCIPLINE_FINE_2W"
        const val ACTION_REASSURE = "REASSURE"

        const val MEETING_ENCOURAGE_SLUMP = "ENCOURAGE_SLUMP"
        const val MEETING_PRAISE_FORM = "PRAISE_FORM"
        const val MEETING_PUSH_TARGET = "PUSH_TARGET"
        const val MEETING_UNITE_BIG_MATCH = "UNITE_BIG_MATCH"

        fun moraleLabelVi(morale: Int): String = when {
            morale >= 85 -> "Tuyệt vời ($morale%)"
            morale >= 72 -> "Rất tốt ($morale%)"
            morale >= 58 -> "Tốt ($morale%)"
            morale >= 44 -> "Bình thường ($morale%)"
            morale >= 30 -> "Sa sút ($morale%)"
            else -> "Rất bất mãn ($morale%)"
        }

        fun concernLabelForCode(code: String): String = when (code) {
            "PLAYING_TIME" -> "Bất mãn vì ít được đá chính"
            "NEW_CONTRACT" -> "Muốn được gia hạn / tăng lương hợp đồng mới"
            "REDUCE_TRAINING" -> "Phàn nàn khối lượng tập luyện quá nặng"
            else -> ""
        }
    }

    fun loadState(): ClubDynamicsState {
        val raw = prefs.getString("club_dynamics_state", null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { ClubDynamicsState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null) return parsed
        }
        val fresh = ClubDynamicsState()
        saveState(fresh)
        return fresh
    }

    fun saveState(state: ClubDynamicsState) {
        prefs.edit().putString("club_dynamics_state", state.toJson().toString()).apply()
    }

    fun onMonthlyMatchesReset(resetMatchesByPlayerId: Map<Int, Int>) {
        if (resetMatchesByPlayerId.isEmpty()) return
        val st = loadState()
        var changed = false
        for (pr in st.promises) {
            if (pr.status == "ACTIVE" && pr.type == PromiseType.PLAYING_TIME) {
                val oldMatches = resetMatchesByPlayerId[pr.playerId] ?: 0
                if (oldMatches > 0) {
                    // Carry earned progress across the day-1 monthlyMatches reset so curMatches >= baselineValue + 2 stays fair
                    pr.baselineValue = (pr.baselineValue - oldMatches).coerceAtLeast(-2)
                    changed = true
                }
            }
        }
        if (changed) saveState(st)
    }

    fun saveCodeOfConduct(cfg: CodeOfConductConfig) {
        val st = loadState()
        st.codeOfConduct.straightRedPenalty = cfg.straightRedPenalty
        st.codeOfConduct.secondYellowPenalty = cfg.secondYellowPenalty
        st.codeOfConduct.poorMatchPenalty = cfg.poorMatchPenalty
        saveState(st)
    }

    fun getPlayerMorale(playerId: Int): Int {
        val st = loadState()
        return st.playerMoraleById[playerId] ?: st.atmosphere
    }

    fun buildTeamHierarchy(clubId: Int, currentYear: Int): List<PlayerHierarchyEntry> {
        if (clubId <= 0) return emptyList()
        val st = loadState()
        val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
        if (squad.isEmpty()) return emptyList()

        val scored = squad.map { p ->
            val detail = PlayerDatabase.getPlayerDetail(context, p.id)
            val leadership = if (detail != null) PlayerFormatters.attrValue(detail.attributes, 20) else 10
            val age = (currentYear - p.birthYear).coerceIn(16, 45)
            val influenceScore = leadership * 3.5 + age * 1.4 + p.ca * 0.35 +
                (if (p.id == st.captainPlayerId) 35.0 else 0.0) +
                (if (p.id == st.viceCaptainPlayerId) 22.0 else 0.0)
            Triple(p, leadership, influenceScore)
        }.sortedByDescending { it.third }

        var dirty = false
        if (st.captainPlayerId <= 0 || squad.none { it.id == st.captainPlayerId }) {
            st.captainPlayerId = scored.first().first.id
            dirty = true
        }
        if (st.viceCaptainPlayerId <= 0 || st.viceCaptainPlayerId == st.captainPlayerId || squad.none { it.id == st.viceCaptainPlayerId }) {
            st.viceCaptainPlayerId = scored.firstOrNull { it.first.id != st.captainPlayerId }?.first?.id ?: -1
            dirty = true
        }
        if (dirty) saveState(st)

        return scored.mapIndexed { idx, (p, leadership, _) ->
            val isCap = p.id == st.captainPlayerId
            val isVice = p.id == st.viceCaptainPlayerId
            val tier = when {
                isCap || isVice || idx < 3 -> HierarchyTier.TEAM_LEADER
                idx < 8 -> HierarchyTier.HIGHLY_INFLUENTIAL
                idx < 16 -> HierarchyTier.INFLUENTIAL
                else -> HierarchyTier.OTHER
            }
            val morale = st.playerMoraleById[p.id] ?: st.atmosphere
            val cCode = st.playerConcernsById[p.id] ?: ""
            val age = (currentYear - p.birthYear).coerceIn(16, 45)
            PlayerHierarchyEntry(
                playerId = p.id,
                displayName = p.displayName,
                positionVi = p.positionLabelVi,
                age = age,
                ca = p.ca,
                leadership = leadership,
                tier = tier,
                isCaptain = isCap,
                isViceCaptain = isVice,
                morale = morale,
                concernCode = cCode,
                concernLabelVi = concernLabelForCode(cCode)
            )
        }
    }

    fun assignCaptain(clubId: Int, newCaptainId: Int, isVice: Boolean, currentYear: Int): String {
        val st = loadState()
        val oldId = if (isVice) st.viceCaptainPlayerId else st.captainPlayerId
        if (oldId == newCaptainId) return "Cầu thủ này hiện đã giữ vai trò đó."
        if (isVice) {
            if (st.captainPlayerId == newCaptainId) st.captainPlayerId = oldId
            st.viceCaptainPlayerId = newCaptainId
        } else {
            if (st.viceCaptainPlayerId == newCaptainId) st.viceCaptainPlayerId = oldId
            st.captainPlayerId = newCaptainId
        }
        st.playerMoraleById[newCaptainId] = ((st.playerMoraleById[newCaptainId] ?: st.atmosphere) + 8).coerceIn(10, 100)
        if (oldId > 0) {
            st.playerMoraleById[oldId] = ((st.playerMoraleById[oldId] ?: st.atmosphere) - 6).coerceIn(10, 100)
            st.atmosphere = (st.atmosphere - 2).coerceIn(10, 100)
        }
        saveState(st)
        val newName = PlayerDatabase.getPlayerDetail(context, newCaptainId)?.summary?.displayName ?: "Cầu thủ"
        val roleVi = if (isVice) "Đội phó" else "Đội trưởng"
        return "Đã bổ nhiệm $newName làm $roleVi mới của CLB. Tinh thần cá nhân của anh ấy tăng mạnh."
    }

    fun talkToPlayer(
        clubId: Int,
        playerId: Int,
        actionCode: String,
        currentYear: Int
    ): DynamicsInteractionResult {
        val st = loadState()
        val detail = PlayerDatabase.getPlayerDetail(context, playerId)
            ?: return DynamicsInteractionResult(false, 0, 0, 0, "Không tìm thấy hồ sơ cầu thủ.")
        val hierarchy = buildTeamHierarchy(clubId, currentYear)
        val entry = hierarchy.firstOrNull { it.playerId == playerId }
        val tier = entry?.tier ?: HierarchyTier.OTHER
        val ripple = tier.rippleWeight

        val prof = PlayerFormatters.attrValue(detail.personality, 5)
        val temp = PlayerFormatters.attrValue(detail.personality, 7)
        val det = PlayerFormatters.attrValue(detail.personality, 2)
        val curMorale = st.playerMoraleById[playerId] ?: st.atmosphere
        val name = detail.summary.displayName

        var mDelta = 0
        var sDelta = 0
        var aDelta = 0
        val reply: String

        when (actionCode) {
            ACTION_PRAISE_FORM -> {
                mDelta = 7
                sDelta = (1.5 * ripple).roundToInt().coerceIn(1, 4)
                aDelta = (1.0 * ripple).roundToInt().coerceIn(1, 3)
                reply = "$name rất phấn khởi trước lời khen phong độ của bạn và hứa sẽ tiếp tục duy trì màn trình diễn đỉnh cao."
            }
            ACTION_PRAISE_TRAINING -> {
                mDelta = 6
                sDelta = (1.0 * ripple).roundToInt().coerceIn(1, 3)
                aDelta = 1
                reply = "$name cảm ơn bạn đã ghi nhận nỗ lực trên sân tập và tinh thần tập luyện càng hưng phấn hơn."
            }
            ACTION_CRITICIZE_FORM -> {
                if (prof >= 12 || det >= 13) {
                    mDelta = 2
                    sDelta = 1
                    reply = "$name (tính cách chuyên nghiệp) thừa nhận bản thân chơi chưa đạt yêu cầu và cam kết sẽ cố gắng lấy lại phong độ."
                } else {
                    mDelta = -8
                    sDelta = -(1.5 * ripple).roundToInt().coerceIn(1, 5)
                    aDelta = -(1.2 * ripple).roundToInt().coerceIn(1, 4)
                    reply = "$name tỏ ra bực bội và cho rằng bạn đang chỉ trích quá khắt khe. ${if (tier == HierarchyTier.TEAM_LEADER) "Vì là Thủ lĩnh đội bóng, phản ứng này gây ảnh hưởng xấu tới phòng thay đồ." else ""}"
                }
            }
            ACTION_CRITICIZE_TRAINING -> {
                if (prof >= 11) {
                    mDelta = 1
                    sDelta = 1
                    reply = "$name tiếp thu góp ý và hứa sẽ nâng cao cường độ tập luyện trong tuần tới."
                } else {
                    mDelta = -6
                    sDelta = -(1.0 * ripple).roundToInt().coerceIn(1, 3)
                    aDelta = -1
                    reply = "$name không hài lòng khi bị nhắc nhở về thái độ tập luyện."
                }
            }
            ACTION_DISCIPLINE_WARN -> {
                if (prof >= 10 || temp >= 10) {
                    mDelta = -1
                    sDelta = 1
                    reply = "$name chấp nhận lời cảnh cáo nội bộ và hứa sẽ thi đấu kỷ luật hơn."
                } else {
                    mDelta = -6
                    sDelta = -(1.2 * ripple).roundToInt().coerceIn(1, 4)
                    aDelta = -1
                    reply = "$name cho rằng lời cảnh cáo là không công bằng và tỏ thái độ khó chịu."
                }
            }
            ACTION_DISCIPLINE_FINE_1W -> {
                if (prof >= 13 && temp >= 11) {
                    mDelta = -2
                    sDelta = 2
                    reply = "$name chấp nhận án phạt 1 tuần lương một cách chuyên nghiệp và xin lỗi toàn đội."
                } else {
                    mDelta = -11
                    sDelta = -(2.0 * ripple).roundToInt().coerceIn(2, 6)
                    aDelta = -(1.5 * ripple).roundToInt().coerceIn(1, 5)
                    reply = "$name phản ứng dữ dội trước án phạt 1 tuần lương! ${if (tier == HierarchyTier.TEAM_LEADER) "Nhóm trụ cột trong phòng thay đồ cũng bắt đầu xì xào." else ""}"
                }
            }
            ACTION_DISCIPLINE_FINE_2W -> {
                if (prof >= 16 && temp >= 14) {
                    mDelta = -4
                    sDelta = 2
                    reply = "$name chấp nhận nộp phạt 2 tuần lương dù rất nặng nề, coi đây là bài học kỷ luật."
                } else {
                    mDelta = -16
                    sDelta = -(2.5 * ripple).roundToInt().coerceIn(3, 8)
                    aDelta = -(2.0 * ripple).roundToInt().coerceIn(2, 6)
                    reply = "$name nổi giận vì án phạt 2 tuần lương quá nặng và mối quan hệ với bạn rạn nứt nghiêm trọng!"
                }
            }
            else -> {
                mDelta = 5
                sDelta = 1
                aDelta = 1
                st.playerConcernsById.remove(playerId)
                reply = "Bạn đã trò chuyện trấn an $name. Anh ấy tạm thời yên tâm và tập trung thi đấu cho đội."
            }
        }

        st.playerMoraleById[playerId] = (curMorale + mDelta).coerceIn(10, 100)
        st.managerialSupport = (st.managerialSupport + sDelta).coerceIn(10, 100)
        st.atmosphere = (st.atmosphere + aDelta).coerceIn(10, 100)
        saveState(st)
        return DynamicsInteractionResult(mDelta >= 0, mDelta, sDelta, aDelta, reply.trim())
    }

    fun createPromise(
        clubId: Int,
        playerId: Int,
        type: PromiseType,
        currentEpochDay: Int,
        currentYear: Int
    ): String {
        val st = loadState()
        if (st.promises.any { it.playerId == playerId && it.type == type && it.status == "ACTIVE" }) {
            return "Bạn hiện đã có lời hứa tương tự đang hiệu lực với cầu thủ này."
        }
        val detail = PlayerDatabase.getPlayerDetail(context, playerId) ?: return "Không tìm thấy cầu thủ."
        val name = detail.summary.displayName
        val baseline = when (type) {
            PromiseType.PLAYING_TIME -> CareerWorldDb.getDevelopmentState(playerId)?.monthlyMatches ?: 0
            PromiseType.NEW_CONTRACT -> PlayerDatabase.getPlayerContractEnd(context, playerId).take(4).toIntOrNull() ?: currentYear
            PromiseType.REDUCE_TRAINING -> 60
            PromiseType.LEAGUE_FINISH -> 10
        }
        val desc = when (type) {
            PromiseType.PLAYING_TIME -> "Cho $name ra sân đá chính thường xuyên hơn trong ${type.defaultDays} ngày tới."
            PromiseType.NEW_CONTRACT -> "Đề nghị gia hạn hợp đồng mới cho $name trong vòng ${type.defaultDays} ngày."
            PromiseType.REDUCE_TRAINING -> "Giảm tải khối lượng tập luyện để $name hồi phục thể lực trong ${type.defaultDays} ngày."
            PromiseType.LEAGUE_FINISH -> "Đưa CLB vào nửa trên bảng xếp hạng trong ${type.defaultDays} ngày tới."
        }
        st.promises.add(
            0,
            PlayerPromise(
                id = "pr_${playerId}_${type.name}_$currentEpochDay",
                playerId = playerId,
                playerName = name,
                type = type,
                descriptionVi = desc,
                createdEpochDay = currentEpochDay,
                deadlineEpochDay = currentEpochDay + type.defaultDays,
                baselineValue = baseline,
                status = "ACTIVE"
            )
        )
        st.playerConcernsById.remove(playerId)
        st.playerMoraleById[playerId] = ((st.playerMoraleById[playerId] ?: st.atmosphere) + 10).coerceIn(10, 100)
        st.atmosphere = (st.atmosphere + 2).coerceIn(10, 100)
        saveState(st)
        return "Đã tạo lời hứa với $name: $desc Anh ấy rất hài lòng và sẽ theo dõi tiến độ thực hiện."
    }

    fun holdTeamMeeting(
        clubId: Int,
        meetingType: String,
        currentEpochDay: Int,
        currentYear: Int,
        inboxState: CareerInboxState?
    ): String {
        val st = loadState()
        val daysSince = currentEpochDay - st.lastTeamMeetingEpochDay
        if (daysSince < 21) {
            return "Bạn vừa tổ chức họp đội cách đây $daysSince ngày. Cần chờ thêm ${21 - daysSince} ngày nữa để tránh cầu thủ bị nhàm chán."
        }
        st.lastTeamMeetingEpochDay = currentEpochDay
        val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
        val (cohD, atmD, supD, moraleD, msg) = when (meetingType) {
            MEETING_ENCOURAGE_SLUMP -> {
                Quintuple(3, 7, 4, 7, "Buổi họp đội động viên diễn ra rất tích cực! Các cầu thủ đồng lòng gác lại kết quả chưa tốt và quyết tâm trở lại mạnh mẽ.")
            }
            MEETING_PRAISE_FORM -> {
                Quintuple(4, 6, 5, 6, "Cả phòng thay đồ hưởng ứng nồng nhiệt lời khen của bạn và cam kết giữ vững sự tập trung.")
            }
            MEETING_PUSH_TARGET -> {
                Quintuple(3, 5, 4, 5, "Đội trưởng thay mặt toàn đội khẳng định mọi người hoàn toàn tin tưởng vào mục tiêu mà bạn đặt ra.")
            }
            else -> {
                Quintuple(5, 6, 3, 6, "Không khí phòng thay đồ lên rất cao trước trận cầu lớn, sự gắn kết đội bóng tăng rõ rệt.")
            }
        }
        st.cohesion = (st.cohesion + cohD).coerceIn(10, 100)
        st.atmosphere = (st.atmosphere + atmD).coerceIn(10, 100)
        st.managerialSupport = (st.managerialSupport + supD).coerceIn(10, 100)
        for (p in squad) {
            val cur = st.playerMoraleById[p.id] ?: st.atmosphere
            st.playerMoraleById[p.id] = (cur + moraleD).coerceIn(10, 100)
        }
        if (inboxState != null) {
            inboxState.lockerMorale = st.atmosphere
        }
        saveState(st)
        return msg
    }

    private data class Quintuple<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    fun runDailyDynamicsTick(
        clubId: Int,
        seasonState: LeagueSeasonState?,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): DynamicsTickOutcome {
        if (careerId.isBlank() || clubId <= 0) return DynamicsTickOutcome()
        CareerWorldDb.setActiveCareer(context, careerId)
        val st = loadState()
        val hierarchy = buildTeamHierarchy(clubId, currentYear)
        val tierById = hierarchy.associate { it.playerId to it.tier }

        var keptCount = 0
        var brokenCount = 0
        var newConcerns = 0

        for (pr in st.promises) {
            if (pr.status != "ACTIVE") continue
            val fulfilled = when (pr.type) {
                PromiseType.PLAYING_TIME -> {
                    val dev = CareerWorldDb.getDevelopmentState(pr.playerId)
                    val curMatches = dev?.monthlyMatches ?: 0
                    val curMinutes = dev?.monthlyMinutes ?: 0
                    currentEpochDay >= pr.createdEpochDay + 5 && (curMatches >= pr.baselineValue + 2 || (curMinutes >= 210 && currentEpochDay >= pr.createdEpochDay + 14))
                }
                PromiseType.NEW_CONTRACT -> {
                    val endStr = PlayerDatabase.getPlayerContractEnd(context, pr.playerId)
                    endStr.isNotBlank() && endStr > "${pr.baselineValue}-06-30"
                }
                PromiseType.REDUCE_TRAINING -> {
                    val med = CareerWorldDb.getMedicalState(pr.playerId)
                    (med?.fatigue ?: 40) <= 55
                }
                PromiseType.LEAGUE_FINISH -> {
                    val rows = if (seasonState != null) {
                        val rules = CalendarDataRepository.getLeagueRules(
                            context,
                            seasonState.divisionId,
                            seasonState.divisionName,
                            1,
                            seasonState.clubIds.size
                        )
                        LeagueEngine(context, careerId).computeStandings(seasonState, rules)
                    } else {
                        emptyList()
                    }
                    val idx = rows.indexOfFirst { it.clubId == clubId }
                    idx in 0 until ((rows.size / 2).coerceAtLeast(1))
                }
            }
            val ripple = tierById[pr.playerId]?.rippleWeight ?: 1.0
            if (fulfilled) {
                pr.status = "KEPT"
                keptCount++
                st.playerMoraleById[pr.playerId] = ((st.playerMoraleById[pr.playerId] ?: st.atmosphere) + 12).coerceIn(10, 100)
                st.managerialSupport = (st.managerialSupport + (3.0 * ripple).roundToInt().coerceIn(2, 8)).coerceIn(10, 100)
                st.atmosphere = (st.atmosphere + (2.0 * ripple).roundToInt().coerceIn(1, 6)).coerceIn(10, 100)
                postNews(
                    inboxState = inboxState,
                    sender = "Phòng thay đồ CLB",
                    title = "${pr.playerName} hài lòng vì bạn đã giữ đúng lời hứa",
                    body = "Lời hứa \"${pr.descriptionVi}\" đã được hoàn thành. ${pr.playerName} đánh giá rất cao uy tín của bạn, giúp tăng sự ủng hộ trong phòng thay đồ.",
                    year = currentYear,
                    month = currentMonth,
                    day = currentDay
                )
            } else if (currentEpochDay >= pr.deadlineEpochDay) {
                pr.status = "BROKEN"
                brokenCount++
                st.playerMoraleById[pr.playerId] = ((st.playerMoraleById[pr.playerId] ?: st.atmosphere) - 18).coerceIn(10, 100)
                st.managerialSupport = (st.managerialSupport - (4.0 * ripple).roundToInt().coerceIn(3, 12)).coerceIn(10, 100)
                st.atmosphere = (st.atmosphere - (3.0 * ripple).roundToInt().coerceIn(2, 9)).coerceIn(10, 100)
                postNews(
                    inboxState = inboxState,
                    sender = "Phòng thay đồ CLB",
                    title = "${pr.playerName} tức giận vì bạn thất hứa",
                    body = "Thời hạn cho lời hứa \"${pr.descriptionVi}\" đã hết nhưng chưa được thực hiện. ${pr.playerName} mất niềm tin vào bạn, gây ảnh hưởng tiêu cực tới bầu không khí toàn đội.",
                    year = currentYear,
                    month = currentMonth,
                    day = currentDay
                )
            }
        }

        if (currentEpochDay - st.lastEvalEpochDay >= 7) {
            st.lastEvalEpochDay = currentEpochDay
            val squad = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
            val top14 = squad.sortedByDescending { it.ca }.take(14)
            for (p in top14) {
                if (st.playerConcernsById.containsKey(p.id)) continue
                if (st.promises.any { it.playerId == p.id && it.status == "ACTIVE" }) continue
                val dev = CareerWorldDb.getDevelopmentState(p.id)
                val med = CareerWorldDb.getMedicalState(p.id)
                val endStr = PlayerDatabase.getPlayerContractEnd(context, p.id)

                val concern = when {
                    med != null && med.fatigue >= 74 -> "REDUCE_TRAINING"
                    endStr.isNotBlank() && endStr <= "$currentYear-06-30" && currentMonth in 1..5 -> "NEW_CONTRACT"
                    dev != null && dev.monthlyMatches == 0 && currentDay >= 14 && currentMonth !in listOf(6, 7) -> "PLAYING_TIME"
                    else -> ""
                }
                if (concern.isNotBlank()) {
                    st.playerConcernsById[p.id] = concern
                    st.playerMoraleById[p.id] = ((st.playerMoraleById[p.id] ?: st.atmosphere) - 7).coerceIn(10, 100)
                    newConcerns++
                    postNews(
                        inboxState = inboxState,
                        sender = p.displayName,
                        title = "${p.displayName} muốn gặp riêng HLV: ${concernLabelForCode(concern)}",
                        body = "${p.displayName} bày tỏ nỗi lo: ${concernLabelForCode(concern)}. Hãy vào mục Phòng thay đồ & Tương tác để trò chuyện trấn an hoặc đưa ra lời hứa giải quyết.",
                        year = currentYear,
                        month = currentMonth,
                        day = currentDay
                    )
                    if (newConcerns >= 2) break
                }
            }
            if (st.playerMoraleById.isNotEmpty()) {
                val avgM = st.playerMoraleById.values.average().roundToInt()
                st.atmosphere = ((st.atmosphere * 2 + avgM) / 3).coerceIn(10, 100)
            }
            inboxState.lockerMorale = st.atmosphere
        }

        saveState(st)
        val summary = buildString {
            if (keptCount > 0) append("Hoàn thành $keptCount lời hứa. ")
            if (brokenCount > 0) append("Thất hứa $brokenCount cam kết. ")
            if (newConcerns > 0) append("Có $newConcerns cầu thủ bày tỏ bất mãn mới.")
        }.trim()
        return DynamicsTickOutcome(newConcerns, keptCount, brokenCount, summary)
    }

    private fun postNews(
        inboxState: CareerInboxState,
        sender: String,
        title: String,
        body: String,
        year: Int,
        month: Int,
        day: Int
    ) {
        val epoch = InternationalTournamentEngine.toEpochDay(year, month, day)
        if (inboxState.items.any { it.title == title && it.dateEpochDay == epoch }) return
        inboxState.items.add(
            0,
            CareerNewsItem(
                id = inboxState.nextNewsId++,
                typeCode = "CLUB_DYNAMICS",
                category = NewsCategory.STAFF_CLUB,
                sender = sender,
                title = title,
                body = body,
                dateEpochDay = epoch,
                dateLabelVi = String.format("%02d/%02d/%04d", day, month, year),
                slice = TimeSlice.MORNING,
                importance = 2,
                responseLevel = ResponseLevel.INFO,
                isRead = false
            )
        )
    }
}
