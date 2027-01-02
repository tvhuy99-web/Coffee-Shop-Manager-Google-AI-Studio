package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.FinanceEngine
import com.fma11y.football.data.LeagueEngine
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.ScoutingEngine
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.ScoutReportRecord
import com.fma11y.football.model.ScoutingAssignment
import com.fma11y.football.model.ScoutingFocusType
import com.fma11y.football.model.ScoutingScope

class ScoutingCenterActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_USER_DIVISION_ID = "extra_user_division_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private lateinit var scoutingEngine: ScoutingEngine
    private lateinit var leagueEngine: LeagueEngine
    private lateinit var settingsStore: SettingsStore
    private lateinit var playerState: PlayerStateStore
    private lateinit var headingView: TextView
    private lateinit var contentContainer: LinearLayout

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Đề xuất & Báo cáo", "Chiến dịch tìm kiếm", "Đối thủ trận tới", "Đội ngũ & Phạm vi")
    private var activeTabIndex = 0

    private var careerId: String = ""
    private var userClubId: Int = -1
    private var userDivisionId: String = ""
    private var currentYear: Int = 2026
    private var currentMonth: Int = 8
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        userDivisionId = intent.getStringExtra(EXTRA_USER_DIVISION_ID) ?: ""
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 8)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, 0)
        activeTabIndex = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, tabTitles.lastIndex)

        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        scoutingEngine = ScoutingEngine(this, careerId)
        leagueEngine = LeagueEngine(this, careerId)
        settingsStore = SettingsStore(this)
        playerState = PlayerStateStore(this, careerId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@ScoutingCenterActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val clubName = if (userClubId > 0) WorldCatalog.clubNameByIntId(userClubId) else "Câu lạc bộ"
        headingView = TalkBackHelpers.makeHeading(this, "Trung tâm Tuyển trạch & Báo cáo — $clubName")
        root.addView(headingView)
        root.addView(buildTabBar())

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                finish()
            }
        )

        setContentView(root)
        selectTab(activeTabIndex, announceSwitch = false)
    }

    override fun onResume() {
        super.onResume()
        if (::contentContainer.isInitialized) renderCurrentTab()
    }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@ScoutingCenterActivity, R.color.bg_surface))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
        }
        tabButtons.clear()
        tabTitles.forEachIndexed { idx, title ->
            val btn = Button(this).apply {
                text = title
                setAllCaps(false)
                setTextColor(ContextCompat.getColor(this@ScoutingCenterActivity, R.color.text_primary))
                setOnClickListener { selectTab(idx, announceSwitch = true) }
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                lp.setMargins(6, 0, 6, 0)
                layoutParams = lp
            }
            tabButtons.add(btn)
            row.addView(btn)
        }
        hsv.addView(row)
        return hsv
    }

    private fun selectTab(idx: Int, announceSwitch: Boolean) {
        activeTabIndex = idx.coerceIn(0, tabTitles.lastIndex)
        tabButtons.forEachIndexed { i, btn ->
            val selected = i == activeTabIndex
            val bg = if (selected) R.color.bg_button_primary else R.color.bg_button
            btn.setBackgroundColor(ContextCompat.getColor(this, bg))
            btn.isSelected = selected
            ViewCompat.setStateDescription(btn, if (selected) "Đang chọn" else "Chưa chọn")
        }
        renderCurrentTab()
        if (announceSwitch) {
            TalkBackHelpers.announce(headingView, "Đang xem mục ${tabTitles[activeTabIndex]}")
        }
    }

    private fun renderCurrentTab() {
        contentContainer.removeAllViews()
        when (activeTabIndex) {
            0 -> renderReportsTab()
            1 -> renderAssignmentsTab()
            2 -> renderNextOppositionTab()
            else -> renderTeamAndScopeTab()
        }
    }

    private fun renderReportsTab() {
        val reports = CareerWorldDb.loadAllScoutReports()
            .sortedWith(compareByDescending<ScoutReportRecord> { it.gradeRank() }.thenByDescending { it.knowledgePct })

        if (reports.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có báo cáo tuyển trạch",
                    "Hãy tạo Chiến dịch tìm kiếm ở tab bên cạnh, hoặc mở Hồ sơ bất kỳ cầu thủ nào và chọn Cử tuyển trạch viên theo dõi để nhận báo cáo Ưu/Nhược điểm."
                )
            )
            return
        }

        val cur = settingsStore.loadGameplay().currency
        val topCount = reports.count { it.grade == "A+" || it.grade == "A" }
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Tổng quan báo cáo (${reports.size} cầu thủ)",
                "Có $topCount mục tiêu đạt hạng A / A+. Chạm vào từng cầu thủ bên dưới để đọc đầy đủ Ưu & Nhược điểm."
            )
        )

        for (rec in reports.take(40)) {
            val p = PlayerDatabase.getPlayerDetail(this, rec.personId)?.summary ?: continue
            val age = (currentYear - p.birthYear).coerceIn(15, 45)
            val clubName = WorldCatalog.clubNameByIntId(p.clubId)
            val feeStr = if (rec.estimatedFeeGbp <= 0L) "Miễn phí" else FinanceEngine.formatMoneyLong(rec.estimatedFeeGbp, cur)
            val label = "[Hạng ${rec.grade}] ${p.displayName} (${p.positionLabelVi}, ${age}t)\n$clubName • ${ScoutingEngine.formatStars(rec.caStars)} / Tiềm năng ${ScoutingEngine.formatStars(rec.paStars)} • Hiểu biết ${rec.knowledgePct}% • Giá dự kiến: $feeStr"
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                    showScoutReportDialog(p.displayName, rec)
                }
            )
        }
    }

    private fun showScoutReportDialog(playerName: String, rec: ScoutReportRecord) {
        val cur = settingsStore.loadGameplay().currency
        val feeStr = if (rec.estimatedFeeGbp <= 0L) "Miễn phí" else FinanceEngine.formatMoneyLong(rec.estimatedFeeGbp, cur)
        val body = buildString {
            append("Người lập báo cáo: ${rec.scoutName}\n")
            append("Độ hiểu biết: ${rec.knowledgeLabelVi()}\n")
            append("Xếp hạng khuyến nghị: ${rec.grade}\n")
            append("Đánh giá: Hiện tại ${ScoutingEngine.formatStars(rec.caStars)} • Tiềm năng ${ScoutingEngine.formatStars(rec.paStars)}\n")
            append("Giá dự kiến: $feeStr\n\n")
            append("${rec.summaryVi}\n\n")
            append("Ưu điểm:\n")
            rec.pros.forEach { append("• $it\n") }
            append("\nNhược điểm:\n")
            rec.cons.forEach { append("• $it\n") }
        }
        val shortlisted = playerState.isShortlisted(rec.personId)
        AlertDialog.Builder(this)
            .setTitle("Báo cáo: $playerName")
            .setMessage(body)
            .setPositiveButton("Mở Hồ sơ cầu thủ") { _, _ ->
                val intent = Intent(this, PlayerProfileActivity::class.java).apply {
                    putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, rec.personId)
                    putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
                    putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, userClubId)
                    putExtra(PlayerProfileActivity.EXTRA_YEAR, currentYear)
                    putExtra(PlayerProfileActivity.EXTRA_MONTH, currentMonth)
                    putExtra(PlayerProfileActivity.EXTRA_DAY, currentDay)
                    putExtra(PlayerProfileActivity.EXTRA_EPOCH_DAY, currentEpochDay)
                }
                startActivity(intent)
            }
            .setNeutralButton(if (shortlisted) "Bỏ theo dõi" else "Thêm Theo dõi") { _, _ ->
                playerState.setShortlisted(rec.personId, !shortlisted)
                TalkBackHelpers.announce(
                    headingView,
                    if (shortlisted) "Đã bỏ theo dõi $playerName." else "Đã thêm $playerName vào Danh sách theo dõi."
                )
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun renderAssignmentsTab() {
        val list = CareerWorldDb.loadScoutingAssignments()
        val maxActive = scoutingEngine.getMaxActiveAssignments(userClubId)
        val activeCount = list.count { it.active }
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Chiến dịch tìm kiếm ($activeCount / $maxActive đang chạy)",
                "Tuyển trạch viên sẽ tự động quét thị trường mỗi tuần và gửi bản tin Hộp thư khi phát hiện cầu thủ đạt hạng A hoặc A+."
            )
        )
        contentContainer.addView(
            TalkBackHelpers.makeActionButton(this, "+ Tạo chiến dịch tìm kiếm mới", R.color.bg_button_primary) {
                showCreateAssignmentDialog()
            }
        )
        if (list.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có chiến dịch nào",
                    "Bấm nút Tạo chiến dịch tìm kiếm mới phía trên để bắt đầu săn thần đồng, hàng Bosman miễn phí hoặc bổ sung vị trí còn thiếu."
                )
            )
            return
        }
        for (a in list) {
            val statusStr = if (a.active) "Đang chạy" else "Tạm dừng"
            val label = "${a.nameVi}\nPhụ trách: ${a.scoutName} • Phạm vi: ${a.scope.labelVi} • Đã tìm: ${a.foundCount} báo cáo • Trạng thái: $statusStr"
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                    showManageAssignmentDialog(a)
                }
            )
        }
    }

    private fun showCreateAssignmentDialog() {
        val focusTypes = ScoutingFocusType.values()
        val labels = focusTypes.map { it.labelVi }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Bước 1/2: Chọn mục tiêu chiến dịch")
            .setItems(labels) { _, which ->
                val chosenFocus = focusTypes[which]
                showPickPositionDialog(chosenFocus)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showPickPositionDialog(focusType: ScoutingFocusType) {
        val positions = arrayOf("ALL" to "Mọi vị trí", "TM" to "Thủ môn (TM)", "HV" to "Hậu vệ (HV)", "TV" to "Tiền vệ (TV)", "TĐ" to "Tiền đạo (TĐ)")
        AlertDialog.Builder(this)
            .setTitle("Bước 2/2: Chọn nhóm vị trí")
            .setItems(positions.map { it.second }.toTypedArray()) { _, which ->
                val (_, msg) = scoutingEngine.createPresetAssignment(userClubId, focusType, positions[which].first, currentEpochDay)
                renderCurrentTab()
                TalkBackHelpers.announce(headingView, msg)
                AlertDialog.Builder(this)
                    .setTitle("Chiến dịch tuyển trạch")
                    .setMessage(msg)
                    .setPositiveButton(getString(R.string.confirm), null)
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showManageAssignmentDialog(a: ScoutingAssignment) {
        val toggleLabel = if (a.active) "Tạm dừng chiến dịch" else "Tiếp tục chạy chiến dịch"
        AlertDialog.Builder(this)
            .setTitle(a.nameVi)
            .setMessage("Phụ trách: ${a.scoutName}\nĐộ tuổi: ${a.minAge}–${a.maxAge} • Vị trí: ${if (a.positionFilter == "ALL") "Mọi vị trí" else a.positionFilter}\nPhạm vi: ${a.scope.labelVi}\nSố báo cáo đã gửi về: ${a.foundCount}")
            .setPositiveButton(toggleLabel) { _, _ ->
                CareerWorldDb.updateScoutingAssignment(this, careerId, a.copy(active = !a.active))
                renderCurrentTab()
                TalkBackHelpers.announce(headingView, "Đã cập nhật trạng thái chiến dịch.")
            }
            .setNeutralButton("Xóa chiến dịch") { _, _ ->
                CareerWorldDb.deleteScoutingAssignment(this, careerId, a.id)
                renderCurrentTab()
                TalkBackHelpers.announce(headingView, "Đã xóa chiến dịch tìm kiếm.")
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun renderNextOppositionTab() {
        val seasonYear = if (currentMonth >= 7) currentYear else (currentYear - 1).coerceAtLeast(2026)
        val state = if (userDivisionId.isNotBlank()) leagueEngine.loadOrCreateDivision(userDivisionId, seasonYear) else null
        val rep = scoutingEngine.buildNextOppositionReport(userClubId, state, leagueEngine, currentYear, currentMonth, currentEpochDay)
        if (rep == null) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có lịch thi đấu kế tiếp",
                    "Hiện tại giải đấu chưa có trận kế tiếp cho câu lạc bộ của bạn."
                )
            )
            return
        }
        val venue = if (rep.isHome) "Sân nhà" else "Sân khách"
        val overview = "Đối thủ: ${rep.opponentName}\nVòng ${rep.round} • ${rep.matchDateLabelVi} • $venue\nVị trí BXH: ${rep.rankLabelVi}\nPhong độ 5 trận gần nhất: ${rep.formVi}\nHLV trưởng: ${rep.managerName}\nPhong cách: ${rep.styleVi}\nSơ đồ dự kiến: ${rep.formationVi}"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tổng quan đối thủ trận tới", overview))

        val dangerBody = if (rep.keyPlayers.isEmpty()) "Chưa có dữ liệu nổi bật." else rep.keyPlayers.joinToString("\n") { "• $it" }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Cầu thủ nguy hiểm cần kèm chặt", dangerBody))

        val weakBody = rep.weaknesses.joinToString("\n") { "• $it" }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Điểm yếu khai thác & Khắc chế", "$weakBody\n\n${rep.tacticalAdviceVi}"))
    }

    private fun renderTeamAndScopeTab() {
        val cur = settingsStore.loadGameplay().currency
        val currentScope = CareerWorldDb.getScoutingScope(this, careerId)
        val scouts = scoutingEngine.getClubScouts(userClubId)
        val avgCa = scoutingEngine.getAverageScoutCa(userClubId)
        val dailyGain = scoutingEngine.getDailyProgressGain(userClubId)
        val estDays = (100 + dailyGain - 1) / dailyGain

        val scopeCost = if (currentScope.monthlyCostGbp <= 0L) "Miễn phí" else "${FinanceEngine.formatMoneyLong(currentScope.monthlyCostGbp, cur)}/tháng"
        val teamBody = buildString {
            append("Số tuyển trạch viên trong CLB: ${scouts.size}\n")
            append("Năng lực đánh giá trung bình: CA $avgCa/200\n")
            append("Tốc độ hoàn tất báo cáo 100%: khoảng $estDays ngày/cầu thủ\n")
            append("Số chiến dịch tối đa chạy song song: ${scoutingEngine.getMaxActiveAssignments(userClubId)}\n")
            append("Gói phạm vi hiện tại: ${currentScope.labelVi} ($scopeCost)")
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Năng lực bộ phận Tuyển trạch", teamBody))

        contentContainer.addView(
            TalkBackHelpers.makeActionButton(this, "Đổi gói Phạm vi trinh sát (Nội địa / Châu lục / Toàn cầu)", R.color.bg_button_primary) {
                showScopeDialog()
            }
        )

        if (scouts.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Danh sách Tuyển trạch viên",
                    "CLB hiện chưa có tuyển trạch viên chuyên trách; Trợ lý HLV đang tạm kiêm nhiệm công tác trinh sát cơ bản."
                )
            )
        } else {
            val listText = scouts.joinToString("\n") { st ->
                "• ${st.displayName} (${st.jobVi}, CA ${st.ca}, lương ${FinanceEngine.formatMoneyLong(st.wage.toLong(), cur)}/tuần)"
            }
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Đội ngũ Tuyển trạch viên (${scouts.size})", listText))
        }
    }

    private fun showScopeDialog() {
        val cur = settingsStore.loadGameplay().currency
        val scopes = ScoutingScope.values()
        val labels = scopes.map { sc ->
            val cost = if (sc.monthlyCostGbp <= 0L) "Miễn phí" else "${FinanceEngine.formatMoneyLong(sc.monthlyCostGbp, cur)}/tháng"
            "${sc.labelVi} ($cost)"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn gói Phạm vi trinh sát")
            .setItems(labels) { _, which ->
                val msg = scoutingEngine.setScoutingScope(userClubId, scopes[which])
                renderCurrentTab()
                TalkBackHelpers.announce(headingView, msg)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
}
