package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.ai.AiBrainEngine
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.JobCareerState
import com.fma11y.football.model.JobTickOutcome
import com.fma11y.football.model.JobVacancy
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.ManagerSpellRecord
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.SavedCareerSummary
import com.fma11y.football.model.TimeSlice
import org.json.JSONObject
import kotlin.math.abs
import kotlin.random.Random

class JobMarketEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_jobs_$safeId", Context.MODE_PRIVATE)

    fun loadState(initialClubId: Int = -1): JobCareerState {
        val raw = prefs.getString("job_state", null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { JobCareerState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null) return parsed
        }
        val baseRep = if (initialClubId > 0) {
            val (clubRep, _) = PlayerDatabase.getClubMeta(context, initialClubId)
            (clubRep - 400).coerceIn(1500, 7500)
        } else {
            2500
        }
        val fresh = JobCareerState(managerReputation = baseRep)
        saveState(fresh)
        return fresh
    }

    fun saveState(state: JobCareerState) {
        prefs.edit().putString("job_state", state.toJson().toString()).apply()
    }

    fun reputationLabelVi(rep: Int): String = when {
        rep >= 8500 -> "Đẳng cấp Thế giới ($rep)"
        rep >= 7000 -> "Tầm cỡ Châu lục ($rep)"
        rep >= 5000 -> "Uy tín Quốc gia ($rep)"
        rep >= 3000 -> "HLV Khu vực ($rep)"
        else -> "HLV Mới nổi ($rep)"
    }

    fun jobSecurityLabelVi(boardConfidence: Int, ultimatumActive: Boolean): String = when {
        ultimatumActive || boardConfidence <= 25 -> "Rất nguy hiểm (Nguy cơ sa thải ngay)"
        boardConfidence <= 40 -> "Lung lay (Chịu áp lực lớn)"
        boardConfidence <= 58 -> "Bình thường"
        boardConfidence <= 78 -> "Ổn định"
        else -> "Rất vững chắc"
    }

    fun runDailyJobTick(
        career: SavedCareerSummary?,
        userClubId: Int,
        seasonState: LeagueSeasonState?,
        leagueEngine: LeagueEngine,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState,
        loadedDivisionIds: List<String> = emptyList()
    ): JobTickOutcome {
        if (careerId.isBlank()) return JobTickOutcome()
        CareerWorldDb.setActiveCareer(context, careerId)
        WorldCatalog.ensureLoaded(context)
        val st = loadState(userClubId)

        var userSacked = false
        var ultimatumIssued = false
        var newVacancyOpened = false
        var summaryVi = ""

        if (userClubId > 0) {
            val conf = inboxState.boardConfidence
            if (conf <= 18 || (st.ultimatumActive && currentEpochDay - st.ultimatumIssuedEpoch >= 21 && conf < 42)) {
                val clubName = WorldCatalog.clubNameByIntId(userClubId)
                val divName = WorldCatalog.clubById("c_$userClubId")?.let { WorldCatalog.divisionById(it.divisionId)?.nameVi } ?: "Giải đấu"
                val endDate = String.format("%02d/%02d/%04d", currentDay, currentMonth, currentYear)
                st.spells.add(0, ManagerSpellRecord(userClubId, clubName, divName, st.currentSpellStartVi, endDate, "Bị Ban lãnh đạo sa thải"))
                st.ultimatumActive = false
                st.ultimatumIssuedEpoch = 0
                st.managerReputation = (st.managerReputation - 350).coerceAtLeast(1000)

                val clubDivId = WorldCatalog.clubById("c_$userClubId")?.divisionId ?: ""
                val (clubRep, _) = PlayerDatabase.getClubMeta(context, userClubId)
                if (st.vacancies.none { it.clubId == userClubId }) {
                    st.vacancies.add(
                        0,
                        JobVacancy(
                            clubId = userClubId,
                            clubName = clubName,
                            divisionId = clubDivId,
                            divisionName = divName,
                            clubReputation = clubRep,
                            reasonVi = "Sa thải HLV trưởng do thành tích không đạt kỳ vọng",
                            openedEpoch = currentEpochDay,
                            expiresEpoch = currentEpochDay + 10,
                            appliedByUser = false,
                            userRejected = true
                        )
                    )
                }

                career?.let {
                    CareerStore(context).saveCareer(it.copy(clubId = -1, roleSummary = "HLV Tự do (Đang tìm việc)"))
                }
                inboxState.boardConfidence = 50
                inboxState.fanConfidence = 50
                inboxState.items.add(
                    0,
                    CareerNewsItem(
                        id = inboxState.nextNewsId++,
                        typeCode = "USER_SACKED",
                        category = NewsCategory.JOBS,
                        sender = "Chủ tịch $clubName",
                        title = "THÔNG BÁO SA THẢI: Bạn đã chấm dứt hợp đồng với $clubName",
                        body = "Sau chuỗi kết quả đáng thất vọng và niềm tin xuống mức báo động, Ban lãnh đạo $clubName quyết định chấm dứt hợp đồng HLV trưởng với bạn ngay lập tức.\n\nBạn hiện là HLV Tự do. Hãy vào mục Thêm -> Thông tin công việc để theo dõi các CLB thực sự mở ghế trống hoặc đi nghỉ phép chờ cơ hội mới.",
                        dateEpochDay = currentEpochDay,
                        dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                        slice = TimeSlice.MORNING,
                        importance = 2,
                        responseLevel = ResponseLevel.INFO,
                        relatedClubId = userClubId
                    )
                )
                userSacked = true
                summaryVi = "Bạn đã bị $clubName sa thải và trở thành HLV Tự do."
            } else if (conf <= 35 && !st.ultimatumActive) {
                st.ultimatumActive = true
                st.ultimatumIssuedEpoch = currentEpochDay
                val clubName = WorldCatalog.clubNameByIntId(userClubId)
                inboxState.items.add(
                    0,
                    CareerNewsItem(
                        id = inboxState.nextNewsId++,
                        typeCode = "BOARD_ULTIMATUM",
                        category = NewsCategory.JOBS,
                        sender = "Ban Lãnh Đạo $clubName",
                        title = "TỐI HẬU THƯ: Ghế nóng của bạn tại $clubName đang lung lay dữ dội",
                        body = "Niềm tin của Ban lãnh đạo đã rơi xuống $conf%. Bạn có 3 tuần để cải thiện thành tích và đưa niềm tin trở lại trên 42%, nếu không hợp đồng HLV trưởng sẽ bị chấm dứt.",
                        dateEpochDay = currentEpochDay,
                        dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                        slice = TimeSlice.MORNING,
                        importance = 2,
                        responseLevel = ResponseLevel.INFO,
                        relatedClubId = userClubId
                    )
                )
                ultimatumIssued = true
                summaryVi = "Ban lãnh đạo $clubName vừa gửi Tối hậu thư!"
            } else if (st.ultimatumActive && conf >= 45) {
                st.ultimatumActive = false
            }
        }

        val filledVacancies = st.vacancies.filter { currentEpochDay >= it.expiresEpoch }
        for (vac in filledVacancies) {
            hireOrganicAiManagerForClub(vac, currentYear, currentMonth, currentDay, currentEpochDay, inboxState)
        }
        st.vacancies.removeAll { currentEpochDay >= it.expiresEpoch }

        if (currentEpochDay - st.lastAiEvalEpoch >= 7) {
            st.lastAiEvalEpoch = currentEpochDay
            val opened = evaluateOrganicAiClubSackings(
                userClubId = userClubId,
                seasonState = seasonState,
                leagueEngine = leagueEngine,
                st = st,
                currentYear = currentYear,
                currentMonth = currentMonth,
                currentDay = currentDay,
                currentEpochDay = currentEpochDay,
                inboxState = inboxState,
                loadedDivisionIds = loadedDivisionIds
            )
            if (opened > 0) {
                newVacancyOpened = true
                if (summaryVi.isBlank()) {
                    summaryVi = "Thị trường HLV vừa có $opened CLB sa thải HLV trưởng và mở ghế trống."
                }
            }
        }

        saveState(st)
        return JobTickOutcome(userSacked, ultimatumIssued, newVacancyOpened, summaryVi)
    }

    private fun evaluateOrganicAiClubSackings(
        userClubId: Int,
        seasonState: LeagueSeasonState?,
        leagueEngine: LeagueEngine,
        st: JobCareerState,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState,
        loadedDivisionIds: List<String> = emptyList()
    ): Int {
        if (seasonState == null) return 0
        val div = WorldCatalog.divisionById(seasonState.divisionId) ?: return 0
        val evalDivs = if (loadedDivisionIds.isNotEmpty()) {
            loadedDivisionIds.mapNotNull { WorldCatalog.divisionById(it) }.distinctBy { it.id }
        } else {
            val nationDivs = WorldCatalog.divisionsForNation(div.nationCode, includeExtra = false).take(3)
            val otherTopDivs = WorldCatalog.divisions.filter { it.tier == 1 && it.nationCode != div.nationCode }
            val rotatedExtra = if (otherTopDivs.isNotEmpty()) {
                val weekIdx = (currentEpochDay / 7).coerceAtLeast(0)
                listOf(otherTopDivs[weekIdx % otherTopDivs.size])
            } else {
                emptyList()
            }
            (nationDivs + rotatedExtra).distinctBy { it.id }
        }
        var newlyOpened = 0

        for (d in evalDivs) {
            val divState = if (d.id == seasonState.divisionId) {
                seasonState
            } else {
                leagueEngine.loadOrCreateDivision(d.id, seasonState.seasonYear)
            }
            val rules = CalendarDataRepository.getLeagueRules(context, d.id, d.nameVi, d.tier, divState.clubIds.size)
            val table = leagueEngine.computeStandings(divState, rules)
            if (table.isEmpty()) continue
            val avgPlayed = table.map { it.played }.average()
            if (avgPlayed < 8.0) continue

            val rng = Random(currentEpochDay.toLong() * 131L + d.id.hashCode().toLong())
            for (row in table) {
                if (row.clubId == userClubId) continue
                if (st.vacancies.any { it.clubId == row.clubId }) continue

                val club = WorldCatalog.clubById("c_${row.clubId}") ?: continue
                val expectedRank = club.mediaPrediction.filter { it.isDigit() }.toIntOrNull() ?: (table.size / 2)
                val underperf = row.position - expectedRank
                val recentLosses = row.form.takeLast(5).count { it == "B" }
                val inRelegation = row.zoneTag.contains("Xuống hạng", ignoreCase = true)

                val sackChance = when {
                    underperf >= 8 && recentLosses >= 3 -> 45
                    underperf >= 6 && recentLosses >= 3 -> 28
                    inRelegation && expectedRank <= table.size / 2 && recentLosses >= 3 -> 35
                    recentLosses == 5 -> 30
                    else -> 0
                }
                if (sackChance <= 0 || rng.nextInt(100) >= sackChance) continue

                val staff = PlayerDatabase.getStaffForClub(context, row.clubId)
                val mgr = staff.firstOrNull { it.jobVi.contains("HLV trưởng", ignoreCase = true) }
                if (mgr != null) {
                    CareerWorldDb.reassignStaffClub(context, careerId, mgr.id, -1, mgr.ca, mgr.wage, "manager")
                }
                val (clubRep, _) = PlayerDatabase.getClubMeta(context, row.clubId)
                val mgrName = mgr?.displayName ?: "HLV trưởng"
                val reason = "Sa thải $mgrName sau chuỗi phong độ tệ (Hạng ${row.position}/${table.size}, dự đoán hạng $expectedRank)"

                st.vacancies.add(
                    0,
                    JobVacancy(
                        clubId = row.clubId,
                        clubName = row.clubName,
                        divisionId = d.id,
                        divisionName = d.nameVi,
                        clubReputation = clubRep,
                        reasonVi = reason,
                        openedEpoch = currentEpochDay,
                        expiresEpoch = currentEpochDay + rng.nextInt(7, 13)
                    )
                )
                inboxState.items.add(
                    0,
                    CareerNewsItem(
                        id = inboxState.nextNewsId++,
                        typeCode = "AI_MANAGER_SACKED",
                        category = NewsCategory.JOBS,
                        sender = "Tin tức Chuyển nhượng & HLV",
                        title = "${row.clubName} chính thức sa thải $mgrName",
                        body = "Ban lãnh đạo ${row.clubName} (${d.nameVi}) vừa chấm dứt hợp đồng với $mgrName khi đội bóng rơi xuống hạng ${row.position}/${table.size} (kỳ vọng hạng $expectedRank).\n\nChiếc ghế HLV trưởng tại ${row.clubName} hiện đang bỏ trống trên Thị trường việc làm.",
                        dateEpochDay = currentEpochDay,
                        dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                        slice = TimeSlice.MORNING,
                        importance = if (userClubId <= 0) 2 else 0,
                        responseLevel = ResponseLevel.INFO,
                        relatedClubId = row.clubId
                    )
                )
                newlyOpened++
                if (newlyOpened >= 2) break
            }
            if (newlyOpened >= 2) break
        }
        return newlyOpened
    }

    private fun hireOrganicAiManagerForClub(
        vac: JobVacancy,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ) {
        val targetCa = (vac.clubReputation / 55).coerceIn(75, 175)
        val freeManagers = PlayerDatabase.getFreeAgentManagers(context, 40)
        val picked = freeManagers.minByOrNull { abs(it.ca - targetCa) }
        if (picked != null) {
            CareerWorldDb.reassignStaffClub(context, careerId, picked.id, vac.clubId, picked.ca, picked.wage.coerceAtLeast(1500), "manager")
            val newDna = runCatching { AiBrainEngine(context, careerId).buildManagerDna(vac.clubId) }.getOrNull()
            CareerWorldDb.upsertClubAiState(
                context = context,
                careerId = careerId,
                row = ClubAiStateRow(
                    clubId = vac.clubId,
                    managerId = picked.id,
                    primaryFormation = newDna?.preferredFormation ?: "",
                    tacticalFamiliarity = 42,
                    lastUpdatedEpoch = currentEpochDay
                )
            )
            inboxState.items.add(
                0,
                CareerNewsItem(
                    id = inboxState.nextNewsId++,
                    typeCode = "AI_MANAGER_HIRED",
                    category = NewsCategory.JOBS,
                    sender = "Tin tức Chuyển nhượng & HLV",
                    title = "${vac.clubName} bổ nhiệm tân HLV trưởng ${picked.displayName}",
                    body = "${vac.clubName} (${vac.divisionName}) đã chốt phương án thay thế bằng việc ký hợp đồng với HLV ${picked.displayName} (năng lực CA ${picked.ca}). Phong cách chiến thuật của đội bóng này sẽ thay đổi theo triết lý của tân HLV trưởng.",
                    dateEpochDay = currentEpochDay,
                    dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                    slice = TimeSlice.MORNING,
                    importance = 0,
                    responseLevel = ResponseLevel.INFO,
                    relatedClubId = vac.clubId
                )
            )
        }
    }

    fun resignCurrentClub(
        career: SavedCareerSummary,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): SavedCareerSummary {
        val oldClubId = career.clubId
        val st = loadState(oldClubId)
        if (oldClubId > 0) {
            val clubName = WorldCatalog.clubNameByIntId(oldClubId)
            val club = WorldCatalog.clubById("c_$oldClubId")
            val divId = club?.divisionId ?: ""
            val divName = club?.let { WorldCatalog.divisionById(it.divisionId)?.nameVi } ?: "Giải đấu"
            val endDate = String.format("%02d/%02d/%04d", currentDay, currentMonth, currentYear)
            st.spells.add(0, ManagerSpellRecord(oldClubId, clubName, divName, st.currentSpellStartVi, endDate, "Chủ động từ chức"))
            st.ultimatumActive = false
            val (clubRep, _) = PlayerDatabase.getClubMeta(context, oldClubId)
            if (st.vacancies.none { it.clubId == oldClubId }) {
                st.vacancies.add(
                    0,
                    JobVacancy(
                        clubId = oldClubId,
                        clubName = clubName,
                        divisionId = divId,
                        divisionName = divName,
                        clubReputation = clubRep,
                        reasonVi = "HLV trưởng vừa chủ động từ chức",
                        openedEpoch = currentEpochDay,
                        expiresEpoch = currentEpochDay + 9,
                        appliedByUser = false,
                        userRejected = true
                    )
                )
            }
            saveState(st)
            inboxState.items.add(
                0,
                CareerNewsItem(
                    id = inboxState.nextNewsId++,
                    typeCode = "USER_RESIGNED",
                    category = NewsCategory.JOBS,
                    sender = "Ban Lãnh Đạo $clubName",
                    title = "Bạn đã từ chức HLV trưởng $clubName",
                    body = "Ban lãnh đạo $clubName chấp thuận đơn từ chức của bạn. Bạn hiện là HLV Tự do và có thể ứng tuyển vào bất kỳ CLB nào thực sự đang trống ghế HLV.",
                    dateEpochDay = currentEpochDay,
                    dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                    slice = TimeSlice.MORNING,
                    importance = 1,
                    responseLevel = ResponseLevel.INFO,
                    relatedClubId = oldClubId
                )
            )
        }
        val updated = career.copy(clubId = -1, roleSummary = "HLV Tự do (Đang tìm việc)")
        CareerStore(context).saveCareer(updated)
        return updated
    }

    fun checkInterviewEligibility(vac: JobVacancy): Pair<Boolean, String> {
        val st = loadState()
        if (vac.userRejected) {
            return false to "Ban lãnh đạo ${vac.clubName} hiện không xem xét hồ sơ của bạn cho vị trí này."
        }
        val gap = vac.clubReputation - st.managerReputation
        if (gap > 2200) {
            return false to "Uy tín HLV của bạn (${st.managerReputation}) hiện còn chênh lệch quá lớn so với danh tiếng của ${vac.clubName} (${vac.clubReputation}). CLB đã lịch sự từ chối đơn ứng tuyển."
        }
        return true to "Ban lãnh đạo ${vac.clubName} đánh giá cao hồ sơ của bạn và mời bạn tham gia buổi phỏng vấn trực tiếp 3 câu hỏi."
    }

    fun evaluateInterviewAndHire(
        vac: JobVacancy,
        interviewScore: Int,
        career: SavedCareerSummary,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ): Pair<Boolean, String> {
        val st = loadState(career.clubId)
        val repDelta = (st.managerReputation - vac.clubReputation) / 500
        val total = interviewScore + repDelta
        val idx = st.vacancies.indexOfFirst { it.clubId == vac.clubId }

        if (total < 4) {
            if (idx >= 0) st.vacancies[idx] = st.vacancies[idx].copy(appliedByUser = true, userRejected = true)
            saveState(st)
            return false to "Buổi phỏng vấn chưa thuyết phục được Ban lãnh đạo ${vac.clubName}. Họ quyết định tiếp tục cân nhắc các ứng viên khác."
        }

        if (career.clubId > 0 && career.clubId != vac.clubId) {
            val oldName = WorldCatalog.clubNameByIntId(career.clubId)
            val oldDiv = WorldCatalog.clubById("c_${career.clubId}")?.let { WorldCatalog.divisionById(it.divisionId)?.nameVi } ?: "Giải đấu"
            val endDate = String.format("%02d/%02d/%04d", currentDay, currentMonth, currentYear)
            st.spells.add(0, ManagerSpellRecord(career.clubId, oldName, oldDiv, st.currentSpellStartVi, endDate, "Chuyển sang dẫn dắt ${vac.clubName}"))
            val (oldRep, _) = PlayerDatabase.getClubMeta(context, career.clubId)
            val oldDivId = WorldCatalog.clubById("c_${career.clubId}")?.divisionId ?: ""
            if (st.vacancies.none { it.clubId == career.clubId }) {
                st.vacancies.add(
                    0,
                    JobVacancy(
                        clubId = career.clubId,
                        clubName = oldName,
                        divisionId = oldDivId,
                        divisionName = oldDiv,
                        clubReputation = oldRep,
                        reasonVi = "HLV trưởng vừa rời đi để nhận lời dẫn dắt CLB khác",
                        openedEpoch = currentEpochDay,
                        expiresEpoch = currentEpochDay + 9,
                        userRejected = true
                    )
                )
            }
        }

        val existingMgr = PlayerDatabase.getStaffForClub(context, vac.clubId)
            .firstOrNull { it.jobVi.contains("HLV trưởng", ignoreCase = true) }
        if (existingMgr != null) {
            CareerWorldDb.reassignStaffClub(context, careerId, existingMgr.id, -1, existingMgr.ca, existingMgr.wage, "manager")
        }

        st.vacancies.removeAll { it.clubId == vac.clubId }
        st.ultimatumActive = false
        st.currentSpellStartVi = String.format("%02d/%02d/%04d", currentDay, currentMonth, currentYear)
        st.managerReputation = (st.managerReputation + 150).coerceAtMost(10000)
        saveState(st)

        val updatedCareer = career.copy(
            clubId = vac.clubId,
            roleSummary = "HLV trưởng ${vac.clubName}"
        )
        CareerStore(context).saveCareer(updatedCareer)
        TacticsStore(context, careerId).clear()
        DynamicsEngine(context, careerId).saveState(com.fma11y.football.model.ClubDynamicsState())
        SquadRegistrationEngine(context, careerId).saveState(com.fma11y.football.model.ClubRegistrationState(seasonYear = currentYear))
        TransferAiEngine(context, careerId).resetForClubSwitch(vac.clubId)
        com.fma11y.football.ai.AiBrainEngine.clearTrainingPlanCache(context, careerId)
        com.fma11y.football.engine.MatchInputBuilder.clearConvertedAttrCache()

        inboxState.boardConfidence = 68
        inboxState.fanConfidence = 65
        inboxState.lockerMorale = 68
        inboxState.items.add(
            0,
            CareerNewsItem(
                id = inboxState.nextNewsId++,
                typeCode = "USER_HIRED_NEW_CLUB",
                category = NewsCategory.JOBS,
                sender = "Chủ tịch ${vac.clubName}",
                title = "CHÍNH THỨC: Chào mừng bạn đến với ${vac.clubName}!",
                body = "Bạn đã vượt qua buổi phỏng vấn và chính thức ký hợp đồng trở thành HLV trưởng mới của ${vac.clubName} (${vac.divisionName}). Chúc bạn gặt hái nhiều thành công cùng đội bóng mới!",
                dateEpochDay = currentEpochDay,
                dateLabelVi = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, TimeSlice.MORNING),
                slice = TimeSlice.MORNING,
                importance = 2,
                responseLevel = ResponseLevel.INFO,
                relatedClubId = vac.clubId
            )
        )
        return true to "Chúc mừng! Bạn đã chính thức trở thành tân HLV trưởng của ${vac.clubName}."
    }
}
