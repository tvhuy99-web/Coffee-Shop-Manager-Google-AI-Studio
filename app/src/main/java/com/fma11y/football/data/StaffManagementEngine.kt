package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.ClubStaffLimits
import com.fma11y.football.model.CoachingCategoryRating
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.StaffJobAdvert
import com.fma11y.football.model.StaffManagementState
import com.fma11y.football.model.StaffNegotiationResult
import com.fma11y.football.model.StaffProfile
import com.fma11y.football.model.StaffResponsibilities
import com.fma11y.football.model.StaffRoleCategory
import com.fma11y.football.model.StaffTickOutcome
import com.fma11y.football.model.TimeSlice
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.random.Random

class StaffManagementEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_staff_$safeId", Context.MODE_PRIVATE)

    private data class StaffRuleConfig(
        val limits: List<Pair<Int, ClubStaffLimits>>,
        val compensationWeeks: Int,
        val severanceWeeks: Int,
        val advertResolveDays: Int,
        val workloadLight: Double,
        val workloadHeavy: Double
    )

    companion object {
        @Volatile
        private var cachedCfg: StaffRuleConfig? = null

        private fun loadConfig(context: Context): StaffRuleConfig {
            cachedCfg?.let { return it }
            synchronized(this) {
                cachedCfg?.let { return it }
                val limits = mutableListOf<Pair<Int, ClubStaffLimits>>()
                var compW = 26
                var sevW = 16
                var advD = 6
                var wLight = 7.0
                var wHeavy = 12.0
                runCatching {
                    val raw = context.assets.open("data/staff_rules.json").bufferedReader().use { it.readText() }
                    val root = JSONObject(raw)
                    compW = root.optInt("compensationWeeks", 26)
                    sevW = root.optInt("severanceWeeks", 16)
                    advD = root.optInt("advertResolveDays", 6)
                    wLight = root.optDouble("workloadLightPlayersPerCoach", 7.0)
                    wHeavy = root.optDouble("workloadHeavyPlayersPerCoach", 12.0)
                    val arr = root.optJSONArray("limitsByReputation")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val minRep = o.optInt("minReputation", 0)
                            limits.add(
                                minRep to ClubStaffLimits(
                                    tierLabel = o.optString("tier", "MID"),
                                    maxAssistant = o.optInt("maxAssistant", 1),
                                    maxDof = o.optInt("maxDof", 1),
                                    maxCoach = o.optInt("maxCoach", 4),
                                    maxScout = o.optInt("maxScout", 4),
                                    maxPhysio = o.optInt("maxPhysio", 2)
                                )
                            )
                        }
                    }
                }.onFailure { AppLogger.e("STAFF", "loadConfig failed", it) }
                if (limits.isEmpty()) {
                    limits.add(0 to ClubStaffLimits("MID", 1, 1, 4, 4, 2))
                }
                val cfg = StaffRuleConfig(
                    limits = limits.sortedByDescending { it.first },
                    compensationWeeks = compW,
                    severanceWeeks = sevW,
                    advertResolveDays = advD,
                    workloadLight = wLight,
                    workloadHeavy = wHeavy
                )
                cachedCfg = cfg
                return cfg
            }
        }
    }

    fun loadState(): StaffManagementState {
        val raw = prefs.getString("staff_mgmt_state", null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { StaffManagementState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null) return parsed
        }
        val fresh = StaffManagementState()
        saveState(fresh)
        return fresh
    }

    fun saveState(state: StaffManagementState) {
        prefs.edit().putString("staff_mgmt_state", state.toJson().toString()).apply()
    }

    fun saveResponsibilities(resp: StaffResponsibilities) {
        val st = loadState()
        st.responsibilities.assistantHandlesFirstTeamTraining = resp.assistantHandlesFirstTeamTraining
        st.responsibilities.assistantHandlesYouthTraining = resp.assistantHandlesYouthTraining
        st.responsibilities.dofHandlesYouthRenewals = resp.dofHandlesYouthRenewals
        st.responsibilities.chiefScoutAutoAssigns = resp.chiefScoutAutoAssigns
        st.responsibilities.assistantHandlesFriendlies = resp.assistantHandlesFriendlies
        saveState(st)
    }

    fun getBoardStaffLimits(clubId: Int): ClubStaffLimits {
        val cfg = loadConfig(context)
        val (rep, _) = if (clubId > 0) PlayerDatabase.getClubMeta(context, clubId) else (4500 to 10)
        return cfg.limits.firstOrNull { rep >= it.first }?.second ?: cfg.limits.last().second
    }

    fun countClubStaffByRole(clubId: Int): Map<StaffRoleCategory, Int> {
        val staff = PlayerDatabase.getClubStaffProfiles(context, clubId)
        val counts = HashMap<StaffRoleCategory, Int>()
        for (r in StaffRoleCategory.entries) counts[r] = 0
        for (s in staff) {
            if (s.jobCode.equals("manager", ignoreCase = true) || s.jobCode.equals("chairman", ignoreCase = true)) continue
            counts[s.roleCategory] = (counts[s.roleCategory] ?: 0) + 1
        }
        return counts
    }

    fun computeCoachingCategories(clubId: Int): List<CoachingCategoryRating> {
        val cfg = loadConfig(context)
        val staff = PlayerDatabase.getClubStaffProfiles(context, clubId)
            .filter { it.roleCategory == StaffRoleCategory.COACH || it.roleCategory == StaffRoleCategory.ASSISTANT }
        val squadSize = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST).size.coerceAtLeast(18)
        val coachCount = staff.size.coerceAtLeast(1)
        val ratio = squadSize.toDouble() / coachCount.toDouble()
        val workload = when {
            ratio <= cfg.workloadLight -> "Nhẹ"
            ratio >= cfg.workloadHeavy -> "Quá tải"
            else -> "Trung bình"
        }

        fun ratingFor(areaName: String, extractor: (StaffProfile) -> Int): CoachingCategoryRating {
            val best = staff.maxByOrNull { extractor(it) }
            val score = best?.let(extractor) ?: 8
            val workloadPenalty = if (workload == "Quá tải") -0.5 else if (workload == "Nhẹ") 0.25 else 0.0
            val rawStars = (score / 4.0) + workloadPenalty
            val rounded = ((rawStars * 2.0).roundToInt() / 2.0).coerceIn(1.0, 5.0)
            return CoachingCategoryRating(
                areaNameVi = areaName,
                stars = rounded,
                workloadLabelVi = workload,
                leadCoachName = best?.displayName ?: "Chưa có HLV phụ trách",
                leadScore = score
            )
        }

        return listOf(
            ratingFor("Tấn công") { it.attrs.attacking },
            ratingFor("Phòng ngự") { it.attrs.defending },
            ratingFor("Kỹ thuật & Kiểm soát") { it.attrs.technical },
            ratingFor("Chiến thuật") { it.attrs.tactical },
            ratingFor("Thủ môn") { it.attrs.goalkeeping },
            ratingFor("Thể lực") { it.attrs.fitness }
        )
    }

    fun estimateExpectedWeeklyWage(staff: StaffProfile): Int {
        if (staff.wage >= 500) return (staff.wage * 1.12).roundToInt()
        val base = when {
            staff.ca >= 170 -> 18000
            staff.ca >= 150 -> 10000
            staff.ca >= 130 -> 5500
            staff.ca >= 110 -> 3000
            staff.ca >= 90 -> 1500
            else -> 750
        }
        val roleMult = when (staff.roleCategory) {
            StaffRoleCategory.ASSISTANT -> 1.25
            StaffRoleCategory.DOF -> 1.35
            StaffRoleCategory.COACH -> 1.0
            StaffRoleCategory.SCOUT -> 0.85
            StaffRoleCategory.PHYSIO -> 0.85
        }
        return (base * roleMult).roundToInt().coerceAtLeast(400)
    }

    fun calculateCompensationFee(staff: StaffProfile): Long {
        if (staff.clubId <= 0) return 0L
        val cfg = loadConfig(context)
        val weekly = if (staff.wage > 0) staff.wage else estimateExpectedWeeklyWage(staff)
        return weekly.toLong() * cfg.compensationWeeks.toLong()
    }

    fun calculateSeveranceFee(staff: StaffProfile): Long {
        val cfg = loadConfig(context)
        val weekly = if (staff.wage > 0) staff.wage else estimateExpectedWeeklyWage(staff)
        return weekly.toLong() * cfg.severanceWeeks.toLong()
    }

    fun negotiateAndHireStaff(
        clubId: Int,
        staffId: Int,
        targetRole: StaffRoleCategory,
        offeredWeeklyWage: Int,
        contractYears: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        financeEngine: FinanceEngine,
        inboxState: CareerInboxState
    ): StaffNegotiationResult {
        if (clubId <= 0) return StaffNegotiationResult(false, "Bạn hiện chưa dẫn dắt câu lạc bộ nào.")
        val staff = PlayerDatabase.getStaffProfileById(context, staffId)
            ?: return StaffNegotiationResult(false, "Không tìm thấy hồ sơ nhân sự.")
        if (staff.clubId == clubId) {
            return StaffNegotiationResult(false, "${staff.displayName} hiện đã làm việc tại CLB của bạn.")
        }

        val limits = getBoardStaffLimits(clubId)
        val counts = countClubStaffByRole(clubId)
        val curCount = counts[targetRole] ?: 0
        val maxAllowed = limits.limitFor(targetRole)
        if (curCount >= maxAllowed) {
            return StaffNegotiationResult(
                false,
                "Ban lãnh đạo từ chối vì đã đủ hạn mức ${targetRole.labelVi} ($curCount/$maxAllowed). Hãy sa thải bớt hoặc chờ nâng tầm CLB."
            )
        }

        val (clubRep, _) = PlayerDatabase.getClubMeta(context, clubId)
        val expectedWage = estimateExpectedWeeklyWage(staff)
        val staffPrestigeRep = (staff.ca * 48).coerceIn(1800, 9600)
        if (staffPrestigeRep - clubRep > 2400 && offeredWeeklyWage < (expectedWage * 1.45).roundToInt()) {
            return StaffNegotiationResult(
                false,
                "${staff.displayName} từ chối đàm phán vì cho rằng danh tiếng CLB hiện chưa tương xứng với tầm cỡ của ông."
            )
        }
        if (offeredWeeklyWage < (expectedWage * 0.85).roundToInt()) {
            return StaffNegotiationResult(
                false,
                "${staff.displayName} từ chối mức lương đề nghị. Ông yêu cầu tối thiểu khoảng £${expectedWage}/tuần."
            )
        }

        val compFee = calculateCompensationFee(staff)
        if (compFee > 0L) {
            financeEngine.recordStaffExpense(clubId, compFee)
        }
        val contractEnd = "${currentYear + contractYears.coerceIn(1, 5)}-06-30"
        CareerWorldDb.reassignStaffClub(
            context = context,
            careerId = careerId,
            staffId = staff.id,
            newClubId = clubId,
            ca = staff.ca,
            wage = offeredWeeklyWage,
            job = targetRole.dbJobCode,
            contractEnd = contractEnd
        )

        val compNote = if (compFee > 0L) " Phí đền bù trả cho ${staff.clubName}: £${compFee}." else " (Chiêu mộ tự do, miễn phí đền bù)."
        postNews(
            inboxState = inboxState,
            sender = "Phòng Nhân sự CLB",
            title = "Chiêu mộ thành công ${staff.displayName} (${targetRole.shortVi})",
            body = "${staff.displayName} đã chính thức gia nhập Ban huấn luyện với vai trò ${targetRole.labelVi}, lương £${offeredWeeklyWage}/tuần đến $contractEnd.$compNote",
            year = currentYear,
            month = currentMonth,
            day = currentDay
        )
        return StaffNegotiationResult(
            accepted = true,
            messageVi = "Đã ký hợp đồng thành công với ${staff.displayName} (${targetRole.labelVi}, £${offeredWeeklyWage}/tuần đến $contractEnd).$compNote",
            compensationFeeGbp = compFee
        )
    }

    fun renewStaffContract(
        clubId: Int,
        staffId: Int,
        offeredWeeklyWage: Int,
        contractYears: Int,
        currentYear: Int
    ): StaffNegotiationResult {
        val staff = PlayerDatabase.getStaffProfileById(context, staffId)
            ?: return StaffNegotiationResult(false, "Không tìm thấy hồ sơ nhân sự.")
        if (staff.clubId != clubId) return StaffNegotiationResult(false, "Nhân sự này không thuộc CLB của bạn.")
        val expected = estimateExpectedWeeklyWage(staff)
        if (offeredWeeklyWage < (expected * 0.88).roundToInt()) {
            return StaffNegotiationResult(false, "${staff.displayName} không đồng ý gia hạn với mức lương thấp hơn £${expected}/tuần.")
        }
        val contractEnd = "${currentYear + contractYears.coerceIn(1, 5)}-06-30"
        CareerWorldDb.reassignStaffClub(
            context = context,
            careerId = careerId,
            staffId = staff.id,
            newClubId = clubId,
            ca = staff.ca,
            wage = offeredWeeklyWage,
            job = staff.jobCode,
            contractEnd = contractEnd
        )
        return StaffNegotiationResult(true, "Đã gia hạn hợp đồng với ${staff.displayName} đến $contractEnd (£${offeredWeeklyWage}/tuần).")
    }

    fun terminateStaffContract(
        clubId: Int,
        staffId: Int,
        financeEngine: FinanceEngine
    ): StaffNegotiationResult {
        val staff = PlayerDatabase.getStaffProfileById(context, staffId)
            ?: return StaffNegotiationResult(false, "Không tìm thấy hồ sơ nhân sự.")
        if (staff.clubId != clubId) return StaffNegotiationResult(false, "Nhân sự này không thuộc CLB của bạn.")
        val sev = calculateSeveranceFee(staff)
        if (sev > 0L) {
            financeEngine.recordStaffExpense(clubId, sev)
        }
        CareerWorldDb.reassignStaffClub(
            context = context,
            careerId = careerId,
            staffId = staff.id,
            newClubId = -1,
            ca = staff.ca,
            wage = 0,
            job = staff.jobCode,
            contractEnd = ""
        )
        return StaffNegotiationResult(
            accepted = true,
            messageVi = "Đã chấm dứt hợp đồng với ${staff.displayName}. Chi phí đền bù giải phóng: £${sev}.",
            compensationFeeGbp = sev
        )
    }

    fun postJobAdvert(clubId: Int, role: StaffRoleCategory, currentEpochDay: Int): String {
        if (clubId <= 0) return "Bạn chưa dẫn dắt CLB nào để đăng tin tuyển dụng."
        val st = loadState()
        if (st.adverts.any { it.roleCode == role.dbJobCode && it.status == "OPEN" }) {
            return "CLB hiện đã có tin tuyển dụng đang mở cho vị trí ${role.labelVi}."
        }
        val cfg = loadConfig(context)
        val ad = StaffJobAdvert(
            id = "adv_${role.dbJobCode}_$currentEpochDay",
            roleCode = role.dbJobCode,
            roleLabelVi = role.labelVi,
            postedEpochDay = currentEpochDay,
            resolveEpochDay = currentEpochDay + cfg.advertResolveDays,
            status = "OPEN"
        )
        st.adverts.add(0, ad)
        if (st.adverts.size > 12) st.adverts.subList(12, st.adverts.size).clear()
        saveState(st)
        return "Đã đăng tin tuyển dụng vị trí ${role.labelVi}. Danh sách ứng viên quan tâm sẽ được gửi về sau ${cfg.advertResolveDays} ngày."
    }

    fun runDailyStaffTick(
        userClubId: Int,
        seasonState: LeagueSeasonState?,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState,
        loadedClubIds: List<Int> = emptyList()
    ): StaffTickOutcome {
        if (careerId.isBlank()) return StaffTickOutcome()
        CareerWorldDb.setActiveCareer(context, careerId)
        val st = loadState()
        var advertsResolved = 0
        var aiSignings = 0
        var youthRenewed = 0

        if (userClubId > 0) {
            val (clubRep, _) = PlayerDatabase.getClubMeta(context, userClubId)
            val maxRealisticCa = ((clubRep + 2200) / 48).coerceIn(85, 195)
            for (ad in st.adverts) {
                if (ad.status == "OPEN" && currentEpochDay >= ad.resolveEpochDay) {
                    val role = StaffRoleCategory.fromJobCode(ad.roleCode)
                    val candidates = PlayerDatabase.searchStaffMarket(
                        context = context,
                        roleCategory = role,
                        freeAgentOnly = true,
                        excludeClubId = userClubId,
                        maxCa = maxRealisticCa,
                        limit = 20
                    ).shuffled(Random(currentEpochDay.toLong() xor ad.id.hashCode().toLong())).take(6)
                    ad.applicantIds.clear()
                    ad.applicantIds.addAll(candidates.map { it.id })
                    ad.status = "APPLICANTS_READY"
                    advertsResolved++
                    val names = candidates.joinToString(", ") { "${it.displayName} (CA ${it.ca})" }
                    postNews(
                        inboxState = inboxState,
                        sender = "Phòng Nhân sự CLB",
                        title = "Có ${candidates.size} ứng viên nộp hồ sơ vị trí ${ad.roleLabelVi}",
                        body = "Tin tuyển dụng ${ad.roleLabelVi} đã nhận được ${candidates.size} hồ sơ phù hợp với tầm vóc CLB: $names. Hãy vào mục Ban huấn luyện & Phân công -> Tìm & Tuyển dụng để xem hồ sơ và đàm phán.",
                        year = currentYear,
                        month = currentMonth,
                        day = currentDay
                    )
                }
            }

            if (st.responsibilities.dofHandlesYouthRenewals && currentDay == 10 && currentMonth in listOf(4, 5)) {
                val hasDof = PlayerDatabase.getClubStaffProfiles(context, userClubId)
                    .any { it.roleCategory == StaffRoleCategory.DOF }
                if (hasDof) {
                    val youth = PlayerDatabase.getSquadForClubByTier(context, userClubId, CareerWorldDb.TIER_U21) +
                        PlayerDatabase.getSquadForClubByTier(context, userClubId, CareerWorldDb.TIER_U18)
                    val renewedNames = mutableListOf<String>()
                    for (p in youth.distinctBy { it.id }) {
                        if (p.pa < 115) continue
                        val curEnd = PlayerDatabase.getPlayerContractEnd(context, p.id)
                        if (curEnd.isNotBlank() && curEnd <= "$currentYear-06-30") {
                            val newEnd = "${currentYear + 3}-06-30"
                            val newWage = (p.wage * 1.15).roundToInt().coerceAtLeast(350)
                            CareerWorldDb.applyPlayerTransfer(
                                context = context,
                                careerId = careerId,
                                personId = p.id,
                                newClubId = userClubId,
                                newCa = p.ca,
                                newPa = p.pa,
                                newWage = newWage,
                                newValue = p.value,
                                newContractEnd = newEnd,
                                newTier = CareerWorldDb.TIER_U21
                            )
                            youthRenewed++
                            renewedNames.add(p.displayName)
                            if (youthRenewed >= 4) break
                        }
                    }
                    if (renewedNames.isNotEmpty()) {
                        postNews(
                            inboxState = inboxState,
                            sender = "Giám đốc Bóng đá",
                            title = "Đã tự động gia hạn ${renewedNames.size} tài năng trẻ",
                            body = "Theo phân công trách nhiệm, Giám đốc Bóng đá đã gia hạn thêm 3 năm cho các cầu thủ trẻ triển vọng: ${renewedNames.joinToString(", ")}.",
                            year = currentYear,
                            month = currentMonth,
                            day = currentDay
                        )
                    }
                }
            }
        }

        val aiPool = if (loadedClubIds.isNotEmpty()) {
            loadedClubIds.filter { it != userClubId && it > 0 }
        } else {
            seasonState?.clubIds?.filter { it != userClubId && it > 0 }.orEmpty()
        }
        val aiClubsDue = aiPool.filter { (it + currentEpochDay) % 14 == 0 }.take(8)
        if (aiClubsDue.isNotEmpty()) {
            st.lastAiStaffSyncEpochDay = currentEpochDay
            for (cid in aiClubsDue) {
                val counts = countClubStaffByRole(cid)
                val missingRole = when {
                    (counts[StaffRoleCategory.ASSISTANT] ?: 0) == 0 -> StaffRoleCategory.ASSISTANT
                    (counts[StaffRoleCategory.COACH] ?: 0) < 2 -> StaffRoleCategory.COACH
                    (counts[StaffRoleCategory.PHYSIO] ?: 0) == 0 -> StaffRoleCategory.PHYSIO
                    (counts[StaffRoleCategory.SCOUT] ?: 0) == 0 -> StaffRoleCategory.SCOUT
                    else -> null
                } ?: continue
                val (cRep, _) = PlayerDatabase.getClubMeta(context, cid)
                val maxCa = ((cRep + 1800) / 48).coerceIn(80, 185)
                val freePool = PlayerDatabase.searchStaffMarket(context, missingRole, true, cid, maxCa, 8)
                val pick = freePool.firstOrNull() ?: continue
                val wage = estimateExpectedWeeklyWage(pick)
                CareerWorldDb.reassignStaffClub(
                    context = context,
                    careerId = careerId,
                    staffId = pick.id,
                    newClubId = cid,
                    ca = pick.ca,
                    wage = wage,
                    job = missingRole.dbJobCode,
                    contractEnd = "${currentYear + 2}-06-30"
                )
                aiSignings++
            }
        }

        saveState(st)
        val summary = buildString {
            if (advertsResolved > 0) append("Có $advertsResolved tin tuyển dụng đã nhận hồ sơ. ")
            if (youthRenewed > 0) append("GĐBĐ đã gia hạn $youthRenewed cầu thủ trẻ. ")
            if (aiSignings > 0) append("Các CLB AI đã ký $aiSignings nhân sự BHL tự do.")
        }.trim()
        return StaffTickOutcome(advertsResolved, aiSignings, youthRenewed, summary)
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
                typeCode = "STAFF_MANAGEMENT",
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
