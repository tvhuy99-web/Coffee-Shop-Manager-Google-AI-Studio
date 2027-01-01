package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerStore
import com.fma11y.football.data.MatchHistoryStore
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.SavedCareerSummary

class GameMainActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
    }

    private data class NewsItem(
        val id: Int,
        val category: String,
        val title: String,
        val body: String,
        var isRead: Boolean = false
    )

    private lateinit var careerStore: CareerStore
    private var career: SavedCareerSummary? = null

    private lateinit var screenHeading: TextView
    private lateinit var statusCard: TextView
    private lateinit var continueActionButton: Button
    private lateinit var newsFilterButton: Button
    private lateinit var newsListContainer: LinearLayout

    private val tabContainers = mutableListOf<LinearLayout>()
    private val tabButtons = mutableListOf<Button>()
    private var activeTabIndex = 0
    private var currentDay = 1
    private var activeNewsFilter = "Tất cả"

    private val newsCategories = arrayOf(
        "Tất cả",
        "Tin nhắn",
        "Giải đấu",
        "Chấn thương và treo giò",
        "Hợp đồng và truyền thông",
        "Chuyển nhượng",
        "Việc làm",
        "Kỷ lục"
    )

    private val newsItems = mutableListOf<NewsItem>()
    private val newsRowButtons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerStore = CareerStore(this)
        val requestedId = intent.getStringExtra(EXTRA_CAREER_ID)
        val allSaves = careerStore.loadAll()
        career = allSaves.firstOrNull { it.id == requestedId } ?: allSaves.firstOrNull()

        initWelcomeNews()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@GameMainActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        screenHeading = TalkBackHelpers.makeHeading(this, getString(R.string.tab_inbox))
        root.addView(screenHeading)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val tabsHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        tabContainers.add(buildInboxTab())
        tabContainers.add(buildSquadTab())
        tabContainers.add(buildMatchTab())
        tabContainers.add(buildTransferTab())
        tabContainers.add(buildMoreTab())
        tabContainers.forEach { tabsHost.addView(it) }

        scroll.addView(tabsHost)
        root.addView(scroll)

        val divider = View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@GameMainActivity, R.color.divider))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                TalkBackHelpers.dp(this@GameMainActivity, 1)
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(divider)

        root.addView(buildBottomTabBar())

        setContentView(root)
        selectTab(0, announceSwitch = false)
        refreshInboxState()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                confirmExitToMenu()
            }
        })
    }

    private fun initWelcomeNews() {
        val c = career
        val role = c?.roleSummary ?: "Câu lạc bộ"
        val manager = c?.managerFullName ?: "Huấn luyện viên"
        val season = c?.season ?: "2026/27"
        newsItems.clear()
        newsItems.add(
            NewsItem(
                id = 1,
                category = "Tin nhắn",
                title = "Bổ nhiệm huấn luyện viên mới",
                body = "$role chính thức bổ nhiệm $manager dẫn dắt đội bóng trong mùa giải $season."
            )
        )
        newsItems.add(
            NewsItem(
                id = 2,
                category = "Hợp đồng và truyền thông",
                title = "Lịch làm việc đầu mùa",
                body = "Ban lãnh đạo đã gửi thông báo kế hoạch chuẩn bị trước mùa giải $season. Các chức năng chi tiết sẽ được kết nối cùng lõi mô phỏng ở bước tiếp theo."
            )
        )
    }

    private fun buildInboxTab(): LinearLayout {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        statusCard = TalkBackHelpers.makeInfoCard(this, "Trạng thái sự nghiệp", "")
        layout.addView(statusCard)

        continueActionButton = TalkBackHelpers.makeActionButton(
            this,
            getString(R.string.game_continue),
            R.color.bg_button_primary
        ) {
            handleContinueOrReadNext()
        }
        layout.addView(continueActionButton)

        newsFilterButton = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.game_news_filter),
            activeNewsFilter
        ) {
            showNewsFilterDialog()
        }
        layout.addView(newsFilterButton)

        newsListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        newsItems.forEach { item ->
            val btn = TalkBackHelpers.makeActionButton(this, "", R.color.bg_surface) {
                openNewsDialog(item)
            }
            newsRowButtons.add(btn)
            newsListContainer.addView(btn)
        }
        layout.addView(newsListContainer)

        return layout
    }

    private fun resolveUserClubId(): Int {
        val c = career ?: return -1
        if (c.clubId > 0) return c.clubId
        return WorldCatalog.findClubIntIdByRoleSummary(c.roleSummary)
    }

    private fun openSquadMode(mode: String) {
        val c = career
        val clubId = resolveUserClubId()
        if ((mode == SquadListActivity.MODE_FIRST_TEAM || mode == SquadListActivity.MODE_RESERVES) && clubId <= 0) {
            TalkBackHelpers.announce(screenHeading, "Bạn chưa dẫn dắt câu lạc bộ nào.")
            return
        }
        val intent = Intent(this, SquadListActivity::class.java).apply {
            putExtra(SquadListActivity.EXTRA_MODE, mode)
            putExtra(SquadListActivity.EXTRA_CAREER_ID, c?.id ?: "")
            putExtra(SquadListActivity.EXTRA_CLUB_ID, clubId)
            putExtra(SquadListActivity.EXTRA_CLUB_NAME, WorldCatalog.clubNameByIntId(clubId))
        }
        startActivity(intent)
    }

    private fun openCompareDialog() {
        val state = PlayerStateStore(this, career?.id ?: "")
        val id1 = state.getCompareSlot1()
        val id2 = state.getCompareSlot2()
        val p1 = if (id1 > 0) PlayerDatabase.getPlayerDetail(this, id1) else null
        val p2 = if (id2 > 0) PlayerDatabase.getPlayerDetail(this, id2) else null
        if (p1 == null || p2 == null) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.game_compare_players))
                .setMessage("Chưa chọn đủ 2 cầu thủ. Hãy mở hồ sơ cầu thủ bất kỳ và chọn Đặt làm cầu thủ so sánh 1 và 2 trong nút Tùy chọn khác.")
                .setPositiveButton(getString(R.string.ng_close), null)
                .show()
            return
        }
        val gp = SettingsStore(this).loadGameplay()
        val text = PlayerFormatters.formatComparisonText(p1, p2, gp.currency, gp.wagePeriod)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_compare_players))
            .setMessage(text)
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun buildSquadTab(): LinearLayout {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_squad_first), R.color.bg_surface) {
                openSquadMode(SquadListActivity.MODE_FIRST_TEAM)
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_squad_reserves), R.color.bg_surface) {
                openSquadMode(SquadListActivity.MODE_RESERVES)
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_tactics), R.color.bg_surface) {
                val clubId = resolveUserClubId()
                if (clubId <= 0) {
                    TalkBackHelpers.announce(screenHeading, "Bạn chưa dẫn dắt câu lạc bộ nào.")
                } else {
                    val intent = Intent(this, TacticsActivity::class.java).apply {
                        putExtra(TacticsActivity.EXTRA_CAREER_ID, career?.id ?: "")
                        putExtra(TacticsActivity.EXTRA_CLUB_ID, clubId)
                        putExtra(TacticsActivity.EXTRA_CLUB_NAME, WorldCatalog.clubNameByIntId(clubId))
                    }
                    startActivity(intent)
                }
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_training), R.color.bg_surface) {
                showPendingFeatureDialog(getString(R.string.game_training))
            }
        )
        return layout
    }

    private fun pickOpponentClub(userClubId: Int): Pair<Int, String> {
        val userClub = WorldCatalog.clubById("c_$userClubId")
        val sameDiv = if (userClub != null) {
            WorldCatalog.clubsForDivision(userClub.divisionId).filter { it.id != userClub.id }
        } else {
            emptyList()
        }
        val pool = if (sameDiv.isNotEmpty()) sameDiv else WorldCatalog.clubs.filter { it.id != "c_$userClubId" }
        val playedCount = MatchHistoryStore(this, career?.id ?: "").count()
        val chosen = if (pool.isNotEmpty()) pool[playedCount % pool.size] else null
        val oppId = chosen?.id?.removePrefix("c_")?.toIntOrNull() ?: (userClubId + 1)
        val oppName = chosen?.name ?: "Đội đối thủ"
        return oppId to oppName
    }

    private fun openNextMatch() {
        val clubId = resolveUserClubId()
        if (clubId <= 0) {
            TalkBackHelpers.announce(screenHeading, "Bạn chưa dẫn dắt câu lạc bộ nào.")
            return
        }
        val (oppId, oppName) = pickOpponentClub(clubId)
        val intent = Intent(this, LiveMatchActivity::class.java).apply {
            putExtra(LiveMatchActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, clubId)
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, WorldCatalog.clubNameByIntId(clubId))
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, oppId)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, oppName)
        }
        startActivity(intent)
    }

    private fun openLastMatchReport() {
        val report = MatchHistoryStore(this, career?.id ?: "").getLatest()
        if (report == null) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.game_last_match))
                .setMessage("Bạn chưa thi đấu trận nào trong sự nghiệp này. Hãy chọn Trận đấu tiếp theo để bắt đầu.")
                .setPositiveButton(getString(R.string.ng_close), null)
                .show()
            return
        }
        val msg = "${report.homeName} ${report.homeGoals} - ${report.awayGoals} ${report.awayName}\n" +
            "Sân vận động: ${report.stadiumName} (Khán giả: ${report.attendance})\n" +
            "Trọng tài: ${report.refereeName} • Thời tiết: ${report.weatherVi}\n\n" +
            "Thống kê:\n${report.statsSummary}\n\n" +
            "Diễn biến chính:\n${report.timelineSummary}"
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_last_match))
            .setMessage(msg)
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun buildMatchTab(): LinearLayout {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_next_match), R.color.bg_button_primary) {
                openNextMatch()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_last_match), R.color.bg_surface) {
                openLastMatchReport()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_fixtures), R.color.bg_surface) {
                showPendingFeatureDialog(getString(R.string.game_fixtures))
            }
        )
        return layout
    }

    private fun buildTransferTab(): LinearLayout {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_transfer_center), R.color.bg_surface) {
                showPendingFeatureDialog(getString(R.string.game_transfer_center))
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_search_people), R.color.bg_surface) {
                openSquadMode(SquadListActivity.MODE_SEARCH)
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_shortlist), R.color.bg_surface) {
                openSquadMode(SquadListActivity.MODE_SHORTLIST)
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_scouting), R.color.bg_surface) {
                showPendingFeatureDialog(getString(R.string.game_scouting))
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_compare_players), R.color.bg_surface) {
                openCompareDialog()
            }
        )
        return layout
    }

    private fun buildMoreTab(): LinearLayout {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pendingItems = listOf(
            getString(R.string.game_leagues_table),
            getString(R.string.game_club_finance),
            getString(R.string.game_board_confidence),
            getString(R.string.game_job_info),
            getString(R.string.game_holiday)
        )
        pendingItems.forEach { label ->
            layout.addView(
                TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                    showPendingFeatureDialog(label)
                }
            )
        }

        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_save), R.color.bg_button_primary) {
                career?.let { careerStore.saveCareer(it.copy(createdAtMillis = System.currentTimeMillis())) }
                TalkBackHelpers.announce(screenHeading, getString(R.string.game_saved_notice))
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.game_save))
                    .setMessage(getString(R.string.game_saved_notice))
                    .setPositiveButton(getString(R.string.confirm), null)
                    .show()
            }
        )

        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.menu_settings), R.color.bg_button) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        )

        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_exit_menu), R.color.bg_button_danger) {
                confirmExitToMenu()
            }
        )
        return layout
    }

    private fun buildBottomTabBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(this@GameMainActivity, R.color.bg_surface))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val labels = listOf(
            getString(R.string.tab_inbox),
            getString(R.string.tab_squad),
            getString(R.string.tab_match),
            getString(R.string.tab_transfer),
            getString(R.string.tab_more)
        )
        labels.forEachIndexed { index, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = TalkBackHelpers.dp(this@GameMainActivity, 56)
                setPadding(
                    TalkBackHelpers.dp(this@GameMainActivity, 4),
                    TalkBackHelpers.dp(this@GameMainActivity, 8),
                    TalkBackHelpers.dp(this@GameMainActivity, 4),
                    TalkBackHelpers.dp(this@GameMainActivity, 8)
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { selectTab(index, announceSwitch = true) }
            }
            tabButtons.add(btn)
            bar.addView(btn)
        }
        return bar
    }

    private fun selectTab(index: Int, announceSwitch: Boolean) {
        activeTabIndex = index
        val titles = listOf(
            getString(R.string.tab_inbox),
            getString(R.string.tab_squad),
            getString(R.string.tab_match),
            getString(R.string.tab_transfer),
            getString(R.string.tab_more)
        )
        screenHeading.text = titles[index]

        tabContainers.forEachIndexed { i, container ->
            container.visibility = if (i == index) View.VISIBLE else View.GONE
        }
        tabButtons.forEachIndexed { i, btn ->
            val selected = i == index
            btn.isSelected = selected
            btn.setBackgroundColor(
                ContextCompat.getColor(
                    this,
                    if (selected) R.color.bg_button_primary else R.color.bg_surface
                )
            )
            btn.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (selected) R.color.text_primary else R.color.text_secondary
                )
            )
            btn.contentDescription = "${titles[i]}, Tab ${i + 1} trên ${titles.size}"
            ViewCompat.setStateDescription(btn, if (selected) "Đang chọn" else "Chưa chọn")
        }

        if (announceSwitch) {
            TalkBackHelpers.announce(screenHeading, "Đã chuyển sang ${titles[index]}")
        }
    }

    private fun refreshInboxState() {
        val c = career
        val seasonYear = c?.season?.substringBefore("/") ?: "2026"
        val dateText = "Ngày %02d/07/%s (Sáng)".format(currentDay, seasonYear)
        val role = c?.roleSummary ?: "Chưa chọn đội"
        val unreadCount = newsItems.count { !it.isRead }

        val summary = "$dateText. Đội: $role. Hạng: Chưa thi đấu. Trận kế tiếp: Chờ lịch thi đấu. Tin chưa đọc: $unreadCount."
        statusCard.text = "Trạng thái sự nghiệp\n$summary"
        statusCard.contentDescription = "Trạng thái sự nghiệp. $summary"

        if (unreadCount > 0) {
            val label = getString(R.string.game_read_unread, unreadCount)
            continueActionButton.text = label
            continueActionButton.contentDescription = label
        } else {
            val label = getString(R.string.game_continue)
            continueActionButton.text = label
            continueActionButton.contentDescription = label
        }

        newsItems.forEachIndexed { idx, item ->
            val btn = newsRowButtons[idx]
            val matches = activeNewsFilter == "Tất cả" || item.category == activeNewsFilter
            btn.visibility = if (matches) View.VISIBLE else View.GONE
            val readState = if (item.isRead) "Đã đọc" else "Chưa đọc"
            val rowText = "[$readState] ${item.title} — ${item.category}"
            btn.text = rowText
            btn.contentDescription = "${item.title}, ${item.category}, $readState"
        }
    }

    private fun handleContinueOrReadNext() {
        val nextUnread = newsItems.firstOrNull { !it.isRead }
        if (nextUnread != null) {
            openNewsDialog(nextUnread)
        } else {
            currentDay = if (currentDay < 31) currentDay + 1 else 1
            refreshInboxState()
            TalkBackHelpers.announce(continueActionButton, getString(R.string.game_day_advanced))
        }
    }

    private fun openNewsDialog(item: NewsItem) {
        item.isRead = true
        refreshInboxState()
        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setMessage("${item.category}\n\n${item.body}")
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showNewsFilterDialog() {
        val idx = newsCategories.indexOf(activeNewsFilter).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_news_filter))
            .setSingleChoiceItems(newsCategories, idx) { dialog, which ->
                activeNewsFilter = newsCategories[which]
                TalkBackHelpers.updateValueRow(newsFilterButton, getString(R.string.game_news_filter), activeNewsFilter)
                refreshInboxState()
                TalkBackHelpers.announce(newsFilterButton, "Đang lọc tin tức: $activeNewsFilter")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showPendingFeatureDialog(featureName: String) {
        AlertDialog.Builder(this)
            .setTitle(featureName)
            .setMessage(getString(R.string.game_feature_pending, featureName))
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun confirmExitToMenu() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_exit_menu))
            .setMessage(getString(R.string.game_exit_confirm))
            .setPositiveButton(getString(R.string.confirm)) { _, _ -> finish() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
}
