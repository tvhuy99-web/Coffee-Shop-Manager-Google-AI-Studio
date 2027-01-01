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
import com.fma11y.football.data.FinanceEngine
import com.fma11y.football.data.NewsStore
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.BoardRequestType
import com.fma11y.football.model.PlayerFormatters

class FinanceCenterActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private lateinit var financeEngine: FinanceEngine
    private lateinit var settingsStore: SettingsStore
    private lateinit var newsStore: NewsStore
    private lateinit var headingView: TextView
    private lateinit var contentContainer: LinearLayout

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Tổng quan", "Thu - Chi", "Quỹ lương & FFP", "Ban lãnh đạo")
    private var activeTabIndex = 0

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

        financeEngine = FinanceEngine(this, careerId)
        settingsStore = SettingsStore(this)
        newsStore = NewsStore(this, careerId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@FinanceCenterActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val clubName = if (userClubId > 0) WorldCatalog.clubNameByIntId(userClubId) else "Câu lạc bộ"
        headingView = TalkBackHelpers.makeHeading(this, "Tài chính CLB & Ban lãnh đạo — $clubName")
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
            setBackgroundColor(ContextCompat.getColor(this@FinanceCenterActivity, R.color.bg_surface))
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
                minHeight = TalkBackHelpers.dp(this@FinanceCenterActivity, 48)
                val px = TalkBackHelpers.dp(this@FinanceCenterActivity, 14)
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

    private fun renderCurrentTab() {
        contentContainer.removeAllViews()
        if (userClubId <= 0) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(this, "Chưa chọn câu lạc bộ", "Bạn cần dẫn dắt một câu lạc bộ để xem tài chính.")
            )
            return
        }
        when (activeTabIndex) {
            0 -> renderOverviewTab()
            1 -> renderLedgerTab()
            2 -> renderWagesAndFfpTab()
            3 -> renderBoardRoomTab()
        }
    }

    private fun renderOverviewTab() {
        val gp = settingsStore.loadGameplay()
        val cur = gp.currency
        val fin = financeEngine.loadState(userClubId)
        val transferBudget = financeEngine.getTransferBudgetGbp(userClubId)
        val wages = financeEngine.computeWageBreakdown(userClubId)
        val wageRem = fin.wageBudgetWeeklyGbp - wages.totalClubWeeklyGbp
        val ffp = financeEngine.computeFfpStatus(userClubId, currentMonth)

        val summary = buildString {
            append("Số dư tiền mặt CLB: ${FinanceEngine.formatMoneyLong(fin.balanceGbp, cur)}\n")
            append("Ngân sách chuyển nhượng: ${FinanceEngine.formatMoneyLong(transferBudget, cur)}\n")
            append("Quỹ lương tuần (Hạn mức): ${FinanceEngine.formatMoneyLong(fin.wageBudgetWeeklyGbp, cur)}/tuần\n")
            append("Lương thực chi toàn CLB: ${FinanceEngine.formatMoneyLong(wages.totalClubWeeklyGbp, cur)}/tuần\n")
            append("Quỹ lương còn dư: ${FinanceEngine.formatMoneyLong(wageRem, cur)}/tuần\n")
            append("Tỷ lệ giữ lại tiền bán cầu thủ: ${fin.transferRevenueRetainedPct}%\n")
            append("Dự báo số dư cuối mùa: ${FinanceEngine.formatMoneyLong(ffp.projectedEndSeasonBalanceGbp, cur)}\n")
            append("Trạng thái FFP: ${ffp.statusLabelVi}")
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tổng quan Tài chính CLB", summary))

        contentContainer.addView(
            TalkBackHelpers.makeActionButton(
                this,
                "Điều chỉnh Ngân sách Chuyển nhượng ↔ Quỹ lương",
                R.color.bg_button_primary
            ) {
                showBudgetReallocationDialog()
            }
        )
    }

    private fun showBudgetReallocationDialog() {
        val cur = settingsStore.loadGameplay().currency
        val steps = listOf(
            -500_000L to "Chuyển ${FinanceEngine.formatMoneyLong(500_000L, cur)} từ Chuyển nhượng → Quỹ lương",
            -2_000_000L to "Chuyển ${FinanceEngine.formatMoneyLong(2_000_000L, cur)} từ Chuyển nhượng → Quỹ lương",
            -5_000_000L to "Chuyển ${FinanceEngine.formatMoneyLong(5_000_000L, cur)} từ Chuyển nhượng → Quỹ lương",
            500_000L to "Chuyển ${FinanceEngine.formatMoneyLong(500_000L, cur)} từ Quỹ lương → Chuyển nhượng",
            2_000_000L to "Chuyển ${FinanceEngine.formatMoneyLong(2_000_000L, cur)} từ Quỹ lương → Chuyển nhượng",
            5_000_000L to "Chuyển ${FinanceEngine.formatMoneyLong(5_000_000L, cur)} từ Quỹ lương → Chuyển nhượng"
        )
        val labels = steps.map { it.second }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Điều chỉnh Ngân sách (1 năm lương = 52 tuần)")
            .setItems(labels) { _, which ->
                val (delta, _) = steps[which]
                val (ok, msg) = financeEngine.reallocateBudget(userClubId, delta)
                TalkBackHelpers.announce(contentContainer, msg)
                if (ok) renderCurrentTab()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun renderLedgerTab() {
        val cur = settingsStore.loadGameplay().currency
        val fin = financeEngine.loadState(userClubId)
        val (estTv, estSponsor) = financeEngine.estimateMonthlyTvAndSponsor(userClubId, currentMonth)
        val curMonthBody = buildString {
            append("Tiền vé sân nhà đã thu tháng này: ${FinanceEngine.formatMoneyLong(fin.currentMonthGateGbp, cur)}\n")
            append("Tiền bán cầu thủ tháng này: ${FinanceEngine.formatMoneyLong(fin.currentMonthSalesGbp, cur)}\n")
            append("Tiền mua cầu thủ tháng này: ${FinanceEngine.formatMoneyLong(fin.currentMonthSpendGbp, cur)}\n")
            append("Bản quyền truyền hình dự kiến cuối tháng: ${FinanceEngine.formatMoneyLong(estTv, cur)}\n")
            append("Tài trợ & thương mại dự kiến cuối tháng: ${FinanceEngine.formatMoneyLong(estSponsor, cur)}")
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Dòng tiền tháng hiện tại ($currentMonth/$currentYear)", curMonthBody))

        if (fin.ledger.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có sổ cái tháng trước",
                    "Sổ cái Thu – Chi sẽ tự động chốt vào ngày mùng 1 mỗi tháng và gửi báo cáo vào Hộp thư."
                )
            )
            return
        }

        fin.ledger.forEach { e ->
            val body = "Tổng thu: ${FinanceEngine.formatMoneyLong(e.totalIncomeGbp, cur)} (Vé sân ${FinanceEngine.formatMoneyLong(e.gateReceiptsGbp, cur)}, TV ${FinanceEngine.formatMoneyLong(e.tvRightsGbp, cur)}, Tài trợ ${FinanceEngine.formatMoneyLong(e.sponsorshipGbp, cur)})\n" +
                "Tổng chi: ${FinanceEngine.formatMoneyLong(e.totalExpenseGbp, cur)} (Lương CT ${FinanceEngine.formatMoneyLong(e.playerWagesGbp, cur)}, Lương BHL ${FinanceEngine.formatMoneyLong(e.staffWagesGbp, cur)}, Sân & Học viện ${FinanceEngine.formatMoneyLong(e.maintenanceGbp, cur)})\n" +
                "Lãi / Lỗ ròng: ${FinanceEngine.formatMoneyLong(e.netCashflowGbp, cur)}"
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Sổ cái tháng ${e.month}/${e.year}", body))
        }
    }

    private fun renderWagesAndFfpTab() {
        val gp = settingsStore.loadGameplay()
        val cur = gp.currency
        val fin = financeEngine.loadState(userClubId)
        val wages = financeEngine.computeWageBreakdown(userClubId)
        val ffp = financeEngine.computeFfpStatus(userClubId, currentMonth)

        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(this, "Kiểm soát FFP / PSR: ${ffp.statusLabelVi}", ffp.detailVi)
        )

        val splitBody = buildString {
            append("Hạn mức quỹ lương tuần: ${FinanceEngine.formatMoneyLong(fin.wageBudgetWeeklyGbp, cur)}/tuần\n")
            append("• Đội chính: ${FinanceEngine.formatMoneyLong(wages.firstTeamWeeklyGbp, cur)}/tuần\n")
            append("• Đội U21: ${FinanceEngine.formatMoneyLong(wages.u21WeeklyGbp, cur)}/tuần\n")
            append("• Đội U18: ${FinanceEngine.formatMoneyLong(wages.u18WeeklyGbp, cur)}/tuần\n")
            append("• Ban huấn luyện & Y tế: ${FinanceEngine.formatMoneyLong(wages.staffWeeklyGbp, cur)}/tuần\n")
            append("Tổng thực chi: ${FinanceEngine.formatMoneyLong(wages.totalClubWeeklyGbp, cur)}/tuần")
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Phân bổ Quỹ lương theo cấp đội", splitBody))

        contentContainer.addView(TalkBackHelpers.makeHeading(this, "Top cầu thủ hưởng lương cao nhất"))
        wages.topEarners.forEachIndexed { idx, p ->
            val wageStr = PlayerFormatters.formatWage(p.wage, cur, gp.wagePeriod)
            val label = "#${idx + 1}. ${p.displayName} (${p.positionLabelVi}) • CA ${p.ca}\nLương: $wageStr"
            val btn = TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                openPlayerProfile(p.id)
            }
            contentContainer.addView(btn)
        }
    }

    private fun renderBoardRoomTab() {
        val cur = settingsStore.loadGameplay().currency
        val inbox = newsStore.load()
        val (_, facility) = PlayerDatabase.getClubMeta(this, userClubId)
        val upgradeCost = financeEngine.facilityUpgradeCostGbp(userClubId)
        val fin = financeEngine.loadState(userClubId)

        val boardBody = buildString {
            append("Niềm tin Ban lãnh đạo: ${inbox.boardConfidence}%\n")
            append("Sự ủng hộ người hâm mộ: ${inbox.fanConfidence}%\n")
            append("Tinh thần phòng thay đồ: ${inbox.lockerMorale}%\n")
            append("Cơ sở vật chất tập luyện hiện tại: $facility/20 (Chi phí nâng cấp: ${FinanceEngine.formatMoneyLong(upgradeCost, cur)})\n")
            append("Số dư tiền mặt CLB: ${FinanceEngine.formatMoneyLong(fin.balanceGbp, cur)}")
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Phòng họp Ban lãnh đạo", boardBody))

        BoardRequestType.entries.forEach { reqType ->
            val label = "${reqType.labelVi}\n${reqType.descriptionVi}"
            val btn = TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                val outcome = financeEngine.submitBoardRequest(userClubId, reqType, currentEpochDay, inbox)
                AlertDialog.Builder(this)
                    .setTitle(outcome.titleVi)
                    .setMessage(outcome.messageVi)
                    .setPositiveButton(getString(R.string.confirm), null)
                    .show()
                TalkBackHelpers.announce(contentContainer, "${outcome.titleVi}. ${outcome.messageVi}")
                if (outcome.approved) {
                    renderCurrentTab()
                }
            }
            contentContainer.addView(btn)
        }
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
