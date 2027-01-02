package com.fma11y.football.ui

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.FinanceEngine
import com.fma11y.football.data.InternationalTournamentEngine
import com.fma11y.football.data.NewsStore
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.StaffManagementEngine
import com.fma11y.football.model.StaffProfile
import com.fma11y.football.model.StaffRoleCategory
import java.util.Locale
import kotlin.math.roundToInt

class StaffCenterActivity : BaseScreenActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_CLUB_ID = "extra_club_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private var careerId: String = ""
    private var clubId: Int = -1
    private var currentYear: Int = 2026
    private var currentMonth: Int = 7
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 182
    private var activeTab: Int = 0
    private var selectedSearchRoleIdx: Int = 0
    private var searchFreeAgentOnly: Boolean = true

    private lateinit var staffEngine: StaffManagementEngine
    private lateinit var financeEngine: FinanceEngine
    private lateinit var contentArea: LinearLayout
    private val tabButtons = mutableListOf<Button>()

    override fun screenTitle(): String = "Ban huấn luyện & Phân công"

    override fun onCreate(savedInstanceState: Bundle?) {
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        clubId = intent.getIntExtra(EXTRA_CLUB_ID, -1)
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 7)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, InternationalTournamentEngine.toEpochDay(currentYear, currentMonth, currentDay))
        activeTab = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, 3)
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(this, careerId)
        }
        staffEngine = StaffManagementEngine(this, careerId)
        financeEngine = FinanceEngine(this, careerId)
        super.onCreate(savedInstanceState)
    }

    override fun buildContent(container: LinearLayout) {
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = TalkBackHelpers.dp(this@StaffCenterActivity, 10) }
        }
        val labels = listOf("Đội ngũ", "Tuyển dụng", "Sao HL", "Phân công")
        tabButtons.clear()
        labels.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = TalkBackHelpers.dp(this@StaffCenterActivity, 50)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = TalkBackHelpers.dp(this@StaffCenterActivity, 4)
                }
                setOnClickListener {
                    activeTab = idx
                    renderActiveTab(announce = true)
                }
            }
            tabButtons.add(btn)
            tabBar.addView(btn)
        }
        container.addView(tabBar)

        contentArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        container.addView(contentArea)
        renderActiveTab(announce = false)
    }

    private fun renderActiveTab(announce: Boolean) {
        tabButtons.forEachIndexed { idx, btn ->
            val selected = idx == activeTab
            btn.setBackgroundColor(
                ContextCompat.getColor(this, if (selected) R.color.bg_button_primary else R.color.bg_surface)
            )
            btn.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            btn.contentDescription = "${btn.text}${if (selected) ", đang chọn" else ""}"
        }
        contentArea.removeAllViews()

        if (clubId <= 0) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa dẫn dắt câu lạc bộ",
                    "Bạn hiện chưa làm việc tại câu lạc bộ nào. Hãy xin việc hoặc nhận CLB mới để quản lý Ban huấn luyện và phân công trách nhiệm."
                )
            )
            return
        }

        when (activeTab) {
            0 -> renderCurrentStaffTab()
            1 -> renderRecruitmentTab()
            2 -> renderCoachingStarsTab()
            else -> renderResponsibilitiesTab()
        }

        if (announce) {
            val names = listOf("Đội ngũ hiện tại", "Tìm kiếm và Tuyển dụng", "Chất lượng Sao Huấn luyện", "Phân công Trách nhiệm")
            TalkBackHelpers.announce(contentArea, "Đã chuyển sang mục ${names[activeTab]}")
        }
    }

    private fun renderCurrentStaffTab() {
        val limits = staffEngine.getBoardStaffLimits(clubId)
        val counts = staffEngine.countClubStaffByRole(clubId)
        val staff = PlayerDatabase.getClubStaffProfiles(this, clubId)
        val totalWage = staff.sumOf { it.wage }

        val limitsBody = buildString {
            append("Hạn mức Ban lãnh đạo (Cấp ${limits.tierLabel}):\n")
            append("• Trợ lý HLV: ${counts[StaffRoleCategory.ASSISTANT] ?: 0}/${limits.maxAssistant}\n")
            append("• Giám đốc Bóng đá: ${counts[StaffRoleCategory.DOF] ?: 0}/${limits.maxDof}\n")
            append("• HLV chuyên môn: ${counts[StaffRoleCategory.COACH] ?: 0}/${limits.maxCoach}\n")
            append("• Tuyển trạch viên: ${counts[StaffRoleCategory.SCOUT] ?: 0}/${limits.maxScout}\n")
            append("• Bác sĩ / Vật lý trị liệu: ${counts[StaffRoleCategory.PHYSIO] ?: 0}/${limits.maxPhysio}\n")
            append("Tổng quỹ lương BHL: £${totalWage}/tuần.")
        }
        contentArea.addView(TalkBackHelpers.makeInfoCard(this, "Tổng quan Ban huấn luyện (${staff.size} người)", limitsBody))

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Danh sách nhân sự CLB"))
        if (staff.isEmpty()) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có nhân sự",
                    "Hãy sang tab Tuyển dụng để chiêu mộ Trợ lý, HLV, Tuyển trạch viên và Bác sĩ."
                )
            )
            return
        }

        for (s in staff) {
            val age = (currentYear - s.birthYear).coerceIn(24, 75)
            val endText = s.contractEnd.ifBlank { "Không rõ" }
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "${s.displayName} | ${s.jobVi} | $age tuổi | CA ${s.ca} | £${s.wage}/tuần (HĐ: $endText)",
                    R.color.bg_surface
                ) {
                    showClubStaffDetailDialog(s)
                }
            )
        }
    }

    private fun renderRecruitmentTab() {
        val state = staffEngine.loadState()
        val roleLabels = arrayOf(
            "Tất cả vai trò",
            StaffRoleCategory.ASSISTANT.labelVi,
            StaffRoleCategory.COACH.labelVi,
            StaffRoleCategory.SCOUT.labelVi,
            StaffRoleCategory.PHYSIO.labelVi,
            StaffRoleCategory.DOF.labelVi
        )
        val selectedRole: StaffRoleCategory? = when (selectedSearchRoleIdx) {
            1 -> StaffRoleCategory.ASSISTANT
            2 -> StaffRoleCategory.COACH
            3 -> StaffRoleCategory.SCOUT
            4 -> StaffRoleCategory.PHYSIO
            5 -> StaffRoleCategory.DOF
            else -> null
        }

        contentArea.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                "Vai trò: ${roleLabels[selectedSearchRoleIdx]}",
                R.color.bg_button,
                {
                    AlertDialog.Builder(this)
                        .setTitle("Lọc vai trò Ban huấn luyện")
                        .setItems(roleLabels) { _, which ->
                            selectedSearchRoleIdx = which
                            renderActiveTab(announce = true)
                        }
                        .setNegativeButton(getString(R.string.ng_close), null)
                        .show()
                },
                if (searchFreeAgentOnly) "Nguồn: Tự do (Miễn phí)" else "Nguồn: Tất cả CLB",
                R.color.bg_button,
                {
                    searchFreeAgentOnly = !searchFreeAgentOnly
                    renderActiveTab(announce = true)
                }
            )
        )

        contentArea.addView(
            TalkBackHelpers.makeActionButton(this, "Đăng tin tuyển dụng (Job Advert)", R.color.bg_button_primary) {
                showPostAdvertDialog()
            }
        )

        if (state.adverts.isNotEmpty()) {
            contentArea.addView(TalkBackHelpers.makeHeading(this, "Tin tuyển dụng & Hồ sơ ứng viên (${state.adverts.size})"))
            for (ad in state.adverts.take(5)) {
                val statusVi = when (ad.status) {
                    "OPEN" -> "Đang chờ hồ sơ (Còn ${(ad.resolveEpochDay - currentEpochDay).coerceAtLeast(1)} ngày)"
                    "APPLICANTS_READY" -> "Đã có ${ad.applicantIds.size} ứng viên nộp hồ sơ"
                    else -> ad.status
                }
                contentArea.addView(
                    TalkBackHelpers.makeActionButton(
                        this,
                        "Tin tìm ${ad.roleLabelVi} — $statusVi",
                        R.color.bg_surface
                    ) {
                        if (ad.applicantIds.isEmpty()) {
                            TalkBackHelpers.announce(contentArea, "Tin tuyển dụng này đang chờ ứng viên gửi hồ sơ.")
                        } else {
                            showAdvertApplicantsDialog(ad.roleLabelVi, StaffRoleCategory.fromJobCode(ad.roleCode), ad.applicantIds)
                        }
                    }
                )
            }
        }

        val candidates = PlayerDatabase.searchStaffMarket(
            context = this,
            roleCategory = selectedRole,
            freeAgentOnly = searchFreeAgentOnly,
            excludeClubId = clubId,
            maxCa = 200,
            limit = 40
        )
        contentArea.addView(TalkBackHelpers.makeHeading(this, "Ứng viên trên thị trường (${candidates.size} người)"))
        for (c in candidates) {
            val age = (currentYear - c.birthYear).coerceIn(24, 75)
            val comp = staffEngine.calculateCompensationFee(c)
            val compStr = if (comp > 0L) "Phí đền bù £$comp" else "Tự do"
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "${c.displayName} | ${c.jobVi} | $age tuổi | CA ${c.ca} | ${c.clubName} ($compStr)",
                    R.color.bg_surface
                ) {
                    showCandidateDetailDialog(c)
                }
            )
        }
    }

    private fun renderCoachingStarsTab() {
        val categories = staffEngine.computeCoachingCategories(clubId)
        val avgStars = if (categories.isNotEmpty()) categories.map { it.stars }.average() else 2.0
        val staff = PlayerDatabase.getClubStaffProfiles(this, clubId)
        val bestPhysio = staff.filter { it.roleCategory == StaffRoleCategory.PHYSIO }.maxByOrNull { it.attrs.physio }
        val bestScout = staff.filter { it.roleCategory == StaffRoleCategory.SCOUT }.maxByOrNull { (it.attrs.jpa + it.attrs.jpp) / 2 }

        contentArea.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Tổng quan Chất lượng Huấn luyện",
                String.format(
                    Locale.US,
                    "Trung bình 6 mảng tập luyện: %.1f/5.0 sao.\nTrưởng bộ phận Y tế: %s (Vật lý trị liệu %d/20).\nTrưởng bộ phận Tuyển trạch: %s (JPA %d / JPP %d).",
                    avgStars,
                    bestPhysio?.displayName ?: "Chưa có bác sĩ",
                    bestPhysio?.attrs?.physio ?: 0,
                    bestScout?.displayName ?: "Chưa có tuyển trạch viên",
                    bestScout?.attrs?.jpa ?: 0,
                    bestScout?.attrs?.jpp ?: 0
                )
            )
        )

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Chi tiết 6 mảng huấn luyện"))
        for (cat in categories) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "${cat.areaNameVi}: ${String.format(Locale.US, "%.1f", cat.stars)}/5.0 sao",
                    "Khối lượng công việc: ${cat.workloadLabelVi}\nHLV dẫn dắt: ${cat.leadCoachName} (Chỉ số ${cat.leadScore}/20)"
                )
            )
        }
    }

    private fun renderResponsibilitiesTab() {
        val st = staffEngine.loadState()
        val r = st.responsibilities

        contentArea.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Phân công Trách nhiệm Ban huấn luyện",
                "Chạm vào từng mục để chuyển quyền giữa Bạn (HLV trưởng) và Ban huấn luyện. Các thiết lập này tự động có hiệu lực trong vòng lặp ngày."
            )
        )

        fun addToggle(title: String, delegated: Boolean, delegateLabel: String, onToggle: () -> Unit) {
            val owner = if (delegated) delegateLabel else "Bạn (HLV trưởng)"
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "$title\nĐang phụ trách: $owner",
                    if (delegated) R.color.bg_button else R.color.bg_surface
                ) {
                    onToggle()
                    staffEngine.saveResponsibilities(r)
                    renderActiveTab(announce = true)
                }
            )
        }

        addToggle("1. Lịch tập luyện Đội 1", r.assistantHandlesFirstTeamTraining, "Trợ lý HLV") {
            r.assistantHandlesFirstTeamTraining = !r.assistantHandlesFirstTeamTraining
        }
        addToggle("2. Lịch tập luyện Đội trẻ (U21 / U18)", r.assistantHandlesYouthTraining, "Trợ lý / HLV trẻ") {
            r.assistantHandlesYouthTraining = !r.assistantHandlesYouthTraining
        }
        addToggle("3. Tự động gia hạn tài năng trẻ U21/U18 sắp hết HĐ", r.dofHandlesYouthRenewals, "Giám đốc Bóng đá") {
            r.dofHandlesYouthRenewals = !r.dofHandlesYouthRenewals
        }
        addToggle("4. Phân công Tuyển trạch viên hàng tuần", r.chiefScoutAutoAssigns, "Trưởng Tuyển trạch") {
            r.chiefScoutAutoAssigns = !r.chiefScoutAutoAssigns
        }
        addToggle("5. Sắp xếp & Đá giao hữu tiền mùa giải", r.assistantHandlesFriendlies, "Trợ lý HLV") {
            r.assistantHandlesFriendlies = !r.assistantHandlesFriendlies
        }
    }

    private fun formatStaffAttributesText(s: StaffProfile): String {
        val a = s.attrs
        val age = (currentYear - s.birthYear).coerceIn(24, 75)
        val endStr = s.contractEnd.ifBlank { "Chưa có" }
        return buildString {
            append("Vai trò: ${s.jobVi} | CLB: ${s.clubName}\n")
            append("Tuổi: $age | CA: ${s.ca} | PA: ${s.pa} | Lương: £${s.wage}/tuần | HĐ đến: $endStr\n\n")
            append("CHỈ SỐ CHUYÊN MÔN (1-20):\n")
            append("• Huấn luyện: Tấn công ${a.attacking}, Phòng ngự ${a.defending}, Kỹ thuật ${a.technical}, Chiến thuật ${a.tactical}, Thủ môn ${a.goalkeeping}, Thể lực ${a.fitness}, Đào tạo trẻ ${a.youngsters}\n")
            append("• Tuyển trạch & Y tế: Đánh giá hiện tại (JPA) ${a.jpa}, Tiềm năng (JPP) ${a.jpp}, Vật lý trị liệu ${a.physio}\n")
            append("• Quản lý: Quản lý con người ${a.manManagement}, Động viên ${a.motivating}")
        }
    }

    private fun showClubStaffDetailDialog(s: StaffProfile) {
        val expected = staffEngine.estimateExpectedWeeklyWage(s)
        val sev = staffEngine.calculateSeveranceFee(s)
        AlertDialog.Builder(this)
            .setTitle(s.displayName)
            .setMessage(formatStaffAttributesText(s))
            .setPositiveButton("Gia hạn 3 năm (£${expected}/tuần)") { _, _ ->
                val res = staffEngine.renewStaffContract(clubId, s.id, expected, 3, currentYear)
                showResultDialog("Gia hạn hợp đồng", res.messageVi)
                renderActiveTab(announce = false)
            }
            .setNegativeButton("Sa thải (Đền bù £$sev)") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Xác nhận sa thải ${s.displayName}")
                    .setMessage("Bạn có chắc chắn muốn chấm dứt hợp đồng với ${s.displayName}? CLB sẽ phải chi trả £$sev tiền đền bù.")
                    .setPositiveButton("Xác nhận sa thải") { _, _ ->
                        val res = staffEngine.terminateStaffContract(clubId, s.id, financeEngine)
                        showResultDialog("Chấm dứt hợp đồng", res.messageVi)
                        renderActiveTab(announce = false)
                    }
                    .setNegativeButton(getString(R.string.ng_close), null)
                    .show()
            }
            .setNeutralButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showCandidateDetailDialog(c: StaffProfile, forcedRole: StaffRoleCategory? = null) {
        val targetRole = forcedRole ?: c.roleCategory
        val expected = staffEngine.estimateExpectedWeeklyWage(c)
        val comp = staffEngine.calculateCompensationFee(c)
        val compLine = if (comp > 0L) "\nPhí đền bù cho ${c.clubName}: £$comp." else "\nNhân sự tự do (miễn phí đền bù)."
        AlertDialog.Builder(this)
            .setTitle("Hồ sơ: ${c.displayName}")
            .setMessage(formatStaffAttributesText(c) + "\n\nLương dự kiến: £$expected/tuần.$compLine")
            .setPositiveButton("Đề nghị lương chuẩn (£$expected/tuần, 3 năm)") { _, _ ->
                executeHire(c, targetRole, expected, 3)
            }
            .setNeutralButton("Đề nghị lương cao (+20%, £${(expected * 1.2).roundToInt()}/tuần)") { _, _ ->
                executeHire(c, targetRole, (expected * 1.2).roundToInt(), 4)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun executeHire(c: StaffProfile, role: StaffRoleCategory, wage: Int, years: Int) {
        val nStore = NewsStore(this, careerId)
        val inbox = nStore.load()
        val res = staffEngine.negotiateAndHireStaff(
            clubId = clubId,
            staffId = c.id,
            targetRole = role,
            offeredWeeklyWage = wage,
            contractYears = years,
            currentYear = currentYear,
            currentMonth = currentMonth,
            currentDay = currentDay,
            financeEngine = financeEngine,
            inboxState = inbox
        )
        if (res.accepted) {
            nStore.save(inbox)
        }
        showResultDialog(if (res.accepted) "Ký hợp đồng thành công" else "Đàm phán thất bại", res.messageVi)
        renderActiveTab(announce = false)
    }

    private fun showPostAdvertDialog() {
        val roles = StaffRoleCategory.entries.toTypedArray()
        val labels = roles.map { it.labelVi }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn vị trí đăng tin tuyển dụng")
            .setItems(labels) { _, which ->
                val msg = staffEngine.postJobAdvert(clubId, roles[which], currentEpochDay)
                showResultDialog("Đăng tin tuyển dụng", msg)
                renderActiveTab(announce = false)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showAdvertApplicantsDialog(roleLabel: String, role: StaffRoleCategory, applicantIds: List<Int>) {
        val profiles = applicantIds.mapNotNull { PlayerDatabase.getStaffProfileById(this, it) }
        if (profiles.isEmpty()) {
            showResultDialog("Hồ sơ ứng viên", "Các ứng viên đã ký hợp đồng với CLB khác.")
            return
        }
        val labels = profiles.map { "${it.displayName} | CA ${it.ca} | Lương dự kiến £${staffEngine.estimateExpectedWeeklyWage(it)}/tuần" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Ứng viên vị trí $roleLabel")
            .setItems(labels) { _, which ->
                showCandidateDetailDialog(profiles[which], forcedRole = role)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showResultDialog(title: String, message: String) {
        TalkBackHelpers.announce(contentArea, message)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(getString(R.string.confirm), null)
            .show()
    }
}
