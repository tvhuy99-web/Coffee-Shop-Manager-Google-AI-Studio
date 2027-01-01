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
import com.fma11y.football.data.MedicalEngine
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.InjuryRiskLevel
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerMedicalState
import com.fma11y.football.model.PlayerSummary

class MedicalCenterActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private data class SquadMedicalRow(
        val player: PlayerSummary,
        val tierLabelVi: String,
        val tierCode: String,
        val state: PlayerMedicalState,
        val risk: InjuryRiskLevel,
        val injuryProneness: Int
    )

    private lateinit var medicalEngine: MedicalEngine
    private lateinit var playerState: PlayerStateStore
    private lateinit var headingView: TextView
    private lateinit var contentContainer: LinearLayout

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Đang chấn thương", "Nguy cơ quá tải", "Thể trạng toàn đội")
    private var activeTabIndex = 0
    private var selectedTierFilter = CareerWorldDb.TIER_FIRST

    private var careerId: String = ""
    private var userClubId: Int = -1
    private var currentYear: Int = 2026
    private var currentMonth: Int = 8
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 8)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, 0)
        activeTabIndex = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, tabTitles.lastIndex)

        medicalEngine = MedicalEngine(this, careerId)
        playerState = PlayerStateStore(this, careerId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@MedicalCenterActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val clubName = if (userClubId > 0) WorldCatalog.clubNameByIntId(userClubId) else "Câu lạc bộ"
        headingView = TalkBackHelpers.makeHeading(this, "Trung tâm Y tế & Thể lực — $clubName")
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
            layoutParams = ViewGroup.LayoutParams(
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
        if (::contentContainer.isInitialized) {
            renderCurrentTab()
        }
    }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@MedicalCenterActivity, R.color.bg_surface))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        tabButtons.clear()
        tabTitles.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                gravity = Gravity.CENTER
                textSize = 14f
                minHeight = TalkBackHelpers.dp(this@MedicalCenterActivity, 48)
                val px = TalkBackHelpers.dp(this@MedicalCenterActivity, 14)
                setPadding(px, 8, px, 8)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(4, 4, 4, 4) }
                setOnClickListener { selectTab(idx, announceSwitch = true) }
            }
            tabButtons.add(btn)
            row.addView(btn)
        }
        hsv.addView(row)
        return hsv
    }

    private fun selectTab(index: Int, announceSwitch: Boolean) {
        activeTabIndex = index.coerceIn(0, tabTitles.lastIndex)
        tabButtons.forEachIndexed { idx, btn ->
            val selected = idx == activeTabIndex
            btn.isSelected = selected
            btn.setBackgroundColor(
                ContextCompat.getColor(
                    this,
                    if (selected) R.color.bg_button_primary else R.color.bg_button
                )
            )
            btn.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            ViewCompat.setStateDescription(btn, if (selected) "Đang chọn" else "Chưa chọn")
            btn.contentDescription = "Tab ${tabTitles[idx]}"
        }
        renderCurrentTab()
        if (announceSwitch) {
            TalkBackHelpers.announce(contentContainer, "Đang xem ${tabTitles[activeTabIndex]}")
        }
    }

    private fun isPreSeason(): Boolean {
        return (currentMonth == 6) || (currentMonth == 7) || (currentMonth == 8 && currentDay < 12)
    }

    private fun loadAllTierRows(): List<SquadMedicalRow> {
        if (userClubId <= 0) return emptyList()
        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        val statesMap = CareerWorldDb.getMedicalStatesMap()
        val preSeason = isPreSeason()
        val tiers = listOf(
            CareerWorldDb.TIER_FIRST to "Đội chính",
            CareerWorldDb.TIER_U21 to "Đội U21",
            CareerWorldDb.TIER_U18 to "Đội U18"
        )
        val out = mutableListOf<SquadMedicalRow>()
        val seen = HashSet<Int>()
        for ((code, label) in tiers) {
            val list = PlayerDatabase.getSquadForClubByTier(this, userClubId, code)
                .filterNot { playerState.isReleased(it.id) }
            for (p in list) {
                if (!seen.add(p.id)) continue
                val st = statesMap[p.id] ?: PlayerMedicalState(
                    personId = p.id,
                    condition = 96,
                    sharpness = if (preSeason) 68 else 85,
                    fatigue = 12,
                    lastUpdatedEpochDay = currentEpochDay
                )
                val detail = PlayerDatabase.getPlayerDetail(this, p.id)
                val prone = PlayerFormatters.attrValue(detail?.attributes ?: ByteArray(0), 18)
                val risk = medicalEngine.computeInjuryRisk(st, prone)
                out.add(SquadMedicalRow(p, label, code, st, risk, prone))
            }
        }
        return out
    }

    private fun renderCurrentTab() {
        contentContainer.removeAllViews()
        if (userClubId <= 0) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(this, "Chưa chọn câu lạc bộ", "Bạn cần dẫn dắt một câu lạc bộ để xem Trung tâm Y tế.")
            )
            return
        }
        val overview = medicalEngine.buildClubOverview(userClubId, isPreSeason(), currentEpochDay)
        val overviewBody = "Đội ngũ y tế & cơ sở vật chất: rút ngắn ${overview.medicalBonusPct}% thời gian chấn thương.\n" +
            "Đội chính — Thể lực TB: ${overview.avgCondition}% • Cảm giác bóng TB: ${overview.avgSharpness}% • Độ mỏi TB: ${overview.avgFatigue}%\n" +
            "Đang chấn thương: ${overview.injuredCount} • Vùng Đỏ: ${overview.redZoneCount} • Vùng Vàng: ${overview.yellowZoneCount}"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tổng quan Y tế & Thể lực CLB", overviewBody))

        val rows = loadAllTierRows()
        when (activeTabIndex) {
            0 -> renderInjuredTab(rows)
            1 -> renderOverloadTab(rows)
            2 -> renderSquadConditionTab(rows)
        }
    }

    private fun renderInjuredTab(rows: List<SquadMedicalRow>) {
        val injured = rows.filter { it.state.isInjured }.sortedByDescending { it.state.injuryDaysLeft }
        if (injured.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Phòng y tế trống",
                    "Không có cầu thủ nào thuộc Đội chính, U21 hay U18 đang chấn thương. Toàn bộ lực lượng đều sẵn sàng tập luyện."
                )
            )
            return
        }
        injured.forEach { row ->
            val st = row.state
            val injectTag = when {
                st.injectedForNextMatch -> " • [ĐÃ TIÊM GIẢM ĐAU]"
                st.canInject -> " • [Có thể tiêm giảm đau]"
                else -> ""
            }
            val label = "${row.player.displayName} (${row.player.positionLabelVi}, ${row.tierLabelVi})\n" +
                "${st.injuryNameVi} (${st.bodyPartVi}, ${st.severityLabelVi()}) • Còn ${st.injuryDaysLeft} ngày$injectTag"
            val btn = TalkBackHelpers.makeActionButton(this, label, R.color.bg_button_danger) {
                showInjuredPlayerDialog(row)
            }
            btn.contentDescription = "${row.player.displayName}, ${row.tierLabelVi}, đang chấn thương ${st.injuryNameVi}, còn ${st.injuryDaysLeft} ngày. Nhấn để xem tùy chọn điều trị."
            contentContainer.addView(btn)
        }
    }

    private fun renderOverloadTab(rows: List<SquadMedicalRow>) {
        val atRisk = rows
            .filter { !it.state.isInjured && (it.risk == InjuryRiskLevel.CRITICAL || it.risk == InjuryRiskLevel.HIGH || it.state.sharpness < 70) }
            .sortedWith(
                compareByDescending<SquadMedicalRow> { it.risk == InjuryRiskLevel.CRITICAL }
                    .thenByDescending { it.risk == InjuryRiskLevel.HIGH }
                    .thenBy { it.state.condition }
            )
        if (atRisk.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Không có cầu thủ quá tải",
                    "Hiện không có cầu thủ nào rơi vào Vùng Đỏ, Vùng Vàng hay thiếu cảm giác bóng nghiêm trọng (<70%)."
                )
            )
            return
        }
        atRisk.forEach { row ->
            val st = row.state
            val restTag = if (st.restDaysLeft > 0) " • Đang nghỉ tập ${st.restDaysLeft} ngày" else ""
            val sharpTag = if (st.sharpness < 70) " • Cần đá U21 lấy cảm giác bóng" else ""
            val label = "[${row.risk.labelVi}] ${row.player.displayName} (${row.player.positionLabelVi}, ${row.tierLabelVi})\n" +
                "Thể lực ${st.condition}% • Cảm giác bóng ${st.sharpness}% • Độ mỏi ${st.fatigue}%$restTag$sharpTag"
            val bg = if (row.risk == InjuryRiskLevel.CRITICAL) R.color.bg_button_danger else R.color.bg_button
            val btn = TalkBackHelpers.makeActionButton(this, label, bg) {
                showOverloadActionDialog(row)
            }
            btn.contentDescription = "${row.risk.labelVi}. ${row.player.displayName}, thể lực ${st.condition} phần trăm, cảm giác bóng ${st.sharpness} phần trăm, độ mỏi ${st.fatigue} phần trăm. Nhấn để cho nghỉ tập hoặc điều chỉnh."
            contentContainer.addView(btn)
        }
    }

    private fun renderSquadConditionTab(rows: List<SquadMedicalRow>) {
        val tierOptions = listOf(
            CareerWorldDb.TIER_FIRST to "Đội chính",
            CareerWorldDb.TIER_U21 to "Đội U21",
            CareerWorldDb.TIER_U18 to "Đội U18"
        )
        val currentLabel = tierOptions.firstOrNull { it.first == selectedTierFilter }?.second ?: "Đội chính"
        contentContainer.addView(
            TalkBackHelpers.makeValueRow(this, "Lọc cấp đội hình", currentLabel) {
                val labels = tierOptions.map { it.second }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Chọn cấp đội hình")
                    .setItems(labels) { _, which ->
                        selectedTierFilter = tierOptions[which].first
                        renderCurrentTab()
                        TalkBackHelpers.announce(contentContainer, "Đang xem thể trạng ${tierOptions[which].second}")
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )

        val filtered = rows
            .filter { it.tierCode == selectedTierFilter }
            .sortedWith(compareBy<SquadMedicalRow> { it.state.condition }.thenByDescending { it.state.fatigue })
        if (filtered.isEmpty()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Không có dữ liệu", "Không có cầu thủ nào trong $currentLabel."))
            return
        }
        filtered.forEach { row ->
            val st = row.state
            val statusStr = when {
                st.isInjured -> "Chấn thương: ${st.injuryNameVi} (${st.injuryDaysLeft} ngày)"
                st.restDaysLeft > 0 -> "Đang nghỉ tập (${st.restDaysLeft} ngày)"
                else -> "Nguy cơ: ${row.risk.labelVi}"
            }
            val label = "${row.player.displayName} (${row.player.positionLabelVi}) • CA ${row.player.ca}\n" +
                "Thể lực ${st.condition}% • Cảm giác bóng ${st.sharpness}% • Độ mỏi ${st.fatigue}% • $statusStr"
            val btn = TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                showOverloadActionDialog(row)
            }
            contentContainer.addView(btn)
        }
    }

    private fun showInjuredPlayerDialog(row: SquadMedicalRow) {
        val st = row.state
        val detail = PlayerDatabase.getPlayerDetail(this, row.player.id)
        val report = if (detail != null) {
            medicalEngine.describeDoctorReport(detail, st)
        } else {
            "${row.player.displayName} đang chấn thương ${st.injuryNameVi}, còn ${st.injuryDaysLeft} ngày."
        }
        val builder = AlertDialog.Builder(this)
            .setTitle("Hồ sơ chấn thương: ${row.player.displayName}")
            .setMessage(report)
            .setNegativeButton(getString(R.string.ng_close), null)
            .setNeutralButton("Mở hồ sơ cầu thủ") { _, _ -> openPlayerProfile(row.player.id) }

        if (st.canInject) {
            val actionLabel = if (st.injectedForNextMatch) {
                "Hủy tiêm giảm đau"
            } else {
                "Duyệt tiêm giảm đau (đá 1 trận)"
            }
            builder.setPositiveButton(actionLabel) { _, _ ->
                val newFlag = !st.injectedForNextMatch
                val ok = medicalEngine.setInjectionForNextMatch(row.player.id, newFlag, currentEpochDay)
                if (ok) {
                    val msg = if (newFlag) {
                        "Đã duyệt tiêm giảm đau cho ${row.player.displayName} để ra sân trận tới (cảnh báo: thời gian nghỉ sẽ tăng mạnh sau trận)."
                    } else {
                        "Đã hủy mũi tiêm giảm đau cho ${row.player.displayName}. Cầu thủ sẽ tiếp tục dưỡng thương an toàn."
                    }
                    TalkBackHelpers.announce(contentContainer, msg)
                    renderCurrentTab()
                }
            }
        }
        builder.show()
    }

    private fun showOverloadActionDialog(row: SquadMedicalRow) {
        val st = row.state
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions.add("Cho nghỉ tập 1 ngày" to {
            medicalEngine.setRestDays(row.player.id, 1, currentEpochDay)
            TalkBackHelpers.announce(contentContainer, "Đã cho ${row.player.displayName} nghỉ tập 1 ngày.")
            renderCurrentTab()
        })
        actions.add("Cho nghỉ tập 2 ngày" to {
            medicalEngine.setRestDays(row.player.id, 2, currentEpochDay)
            TalkBackHelpers.announce(contentContainer, "Đã cho ${row.player.displayName} nghỉ tập 2 ngày.")
            renderCurrentTab()
        })
        actions.add("Cho nghỉ tập 3 ngày" to {
            medicalEngine.setRestDays(row.player.id, 3, currentEpochDay)
            TalkBackHelpers.announce(contentContainer, "Đã cho ${row.player.displayName} nghỉ tập 3 ngày để xả tải.")
            renderCurrentTab()
        })
        if (st.restDaysLeft > 0) {
            actions.add("Hủy lịch nghỉ tập (tập lại ngay)" to {
                medicalEngine.setRestDays(row.player.id, 0, currentEpochDay)
                TalkBackHelpers.announce(contentContainer, "Đã gọi ${row.player.displayName} trở lại tập luyện bình thường.")
                renderCurrentTab()
            })
        }
        if (row.tierCode == CareerWorldDb.TIER_FIRST) {
            val u21Fit = CareerWorldDb.isPlayerAvailableForU21(row.player.id)
            val u21Label = if (u21Fit) {
                "Hủy đăng ký đá U21 lấy cảm giác bóng"
            } else {
                "Cho đá Đội U21 lấy lại cảm giác bóng"
            }
            actions.add(u21Label to {
                CareerWorldDb.setPlayerAvailableForU21(this, careerId, row.player.id, !u21Fit)
                val msg = if (!u21Fit) {
                    "Đã cho phép ${row.player.displayName} đá cùng Đội U21 để hồi phục cảm giác bóng."
                } else {
                    "Đã hủy chế độ đá U21 cho ${row.player.displayName}."
                }
                TalkBackHelpers.announce(contentContainer, msg)
                renderCurrentTab()
            })
        }
        actions.add("Mở hồ sơ cầu thủ" to { openPlayerProfile(row.player.id) })

        val labels = actions.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("${row.player.displayName} • Thể lực ${st.condition}% / Mỏi ${st.fatigue}%")
            .setItems(labels) { _, which -> actions[which].second.invoke() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun openPlayerProfile(playerId: Int) {
        val intent = Intent(this, PlayerProfileActivity::class.java).apply {
            putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, playerId)
            putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
            putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, userClubId)
            putExtra(PlayerProfileActivity.EXTRA_CURRENT_YEAR, currentYear)
            putExtra(PlayerProfileActivity.EXTRA_CURRENT_MONTH, currentMonth)
            putExtra(PlayerProfileActivity.EXTRA_EPOCH_DAY, currentEpochDay)
        }
        startActivity(intent)
    }
}
