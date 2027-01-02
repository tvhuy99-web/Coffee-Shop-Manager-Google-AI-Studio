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
import com.fma11y.football.data.CalendarDataRepository
import com.fma11y.football.data.AttendedFixtureRecord
import com.fma11y.football.data.CareerStore
import com.fma11y.football.data.WorldSimulationCoordinator
import com.fma11y.football.data.CupEngine
import com.fma11y.football.data.LeagueEngine
import com.fma11y.football.data.MatchHistoryStore
import com.fma11y.football.data.MedicalEngine
import com.fma11y.football.data.FinanceEngine
import com.fma11y.football.data.InternationalTournamentEngine
import com.fma11y.football.data.JobMarketEngine
import com.fma11y.football.data.ScoutingEngine
import com.fma11y.football.data.DynamicsEngine
import com.fma11y.football.data.SquadRegistrationEngine
import com.fma11y.football.data.MediaEngine
import com.fma11y.football.data.StaffManagementEngine
import com.fma11y.football.data.SeasonRolloverEngine
import com.fma11y.football.data.TrainingDevelopmentEngine
import com.fma11y.football.data.NewsGenerator
import com.fma11y.football.data.NewsStore
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.ai.AiBrainEngine
import com.fma11y.football.data.TransferAiEngine
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.data.WorldGenerator
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.LeagueFixture
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.LeagueTableMode
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.SavedCareerSummary

class GameMainActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
    }

    private lateinit var careerStore: CareerStore
    private lateinit var newsStore: NewsStore
    private lateinit var leagueEngine: LeagueEngine
    private lateinit var cupEngine: CupEngine
    private lateinit var inboxState: CareerInboxState
    private var career: SavedCareerSummary? = null
    private var userSeasonState: LeagueSeasonState? = null

    private lateinit var screenHeading: TextView
    private lateinit var statusCard: TextView
    private lateinit var continueActionButton: Button
    private lateinit var newsFilterButton: Button
    private lateinit var inboxOptionsButton: Button
    private lateinit var newsListContainer: LinearLayout

    private val tabContainers = mutableListOf<LinearLayout>()
    private val tabButtons = mutableListOf<Button>()
    private var activeTabIndex = 0
    private var activeNewsFilter: NewsCategory = NewsCategory.ALL
    private var autoSkipEmptyDepth = 0

    private fun runScheduledAutoSaveIfDue(epochDay: Int) {
        val c = career ?: return
        val dataCfg = SettingsStore(this).loadData()
        val due = when (dataCfg.autoSave) {
            com.fma11y.football.model.AutoSaveInterval.OFF -> false
            com.fma11y.football.model.AutoSaveInterval.WEEKLY -> epochDay % 7 == 0
            com.fma11y.football.model.AutoSaveInterval.BIWEEKLY -> epochDay % 14 == 0
            com.fma11y.football.model.AutoSaveInterval.MONTHLY -> inboxState.currentDay == 1
        }
        if (!due) return
        newsStore.save(inboxState)
        userSeasonState?.let { leagueEngine.saveDivision(it) }
        careerStore.saveCareer(c.copy(createdAtMillis = System.currentTimeMillis()))
        CareerWorldDb.checkpointActiveCareer()
        if (dataCfg.keepThreeBackups) {
            val safeId = c.id.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "default" }
            val backupsDir = java.io.File(filesDir, "autosaves").apply { mkdirs() }
            val stamp = "${inboxState.currentYear}_${inboxState.currentMonth}_${inboxState.currentDay}_$epochDay"
            runCatching {
                java.io.File(backupsDir, "autosave_${safeId}_$stamp.json").writeText(
                    org.json.JSONObject().apply {
                        put("careerId", c.id)
                        put("saveName", c.saveName)
                        put("epochDay", epochDay)
                        put("date", "${inboxState.currentYear}-${inboxState.currentMonth}-${inboxState.currentDay}")
                    }.toString()
                )
                val existing = backupsDir.listFiles { f -> f.isFile && f.name.startsWith("autosave_${safeId}_") }
                    .orEmpty()
                    .sortedByDescending { it.lastModified() }
                existing.drop(3).forEach { it.delete() }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerStore = CareerStore(this)
        val requestedId = intent.getStringExtra(EXTRA_CAREER_ID)
        val allSaves = careerStore.loadAll()
        career = allSaves.firstOrNull { it.id == requestedId } ?: allSaves.firstOrNull()

        val startYear = career?.season?.substringBefore("/")?.toIntOrNull() ?: 2026
        val activeCareerId = career?.id ?: ""
        if (activeCareerId.isNotBlank()) {
            com.fma11y.football.data.CareerWorldDb.setActiveCareer(this, activeCareerId)
            WorldCatalog.applyCareerOverlay(this, activeCareerId)
        }
        newsStore = NewsStore(this, activeCareerId)
        leagueEngine = LeagueEngine(this, career?.id ?: "")
        cupEngine = CupEngine(this, career?.id ?: "")
        inboxState = newsStore.load(startYear)
        ensureUserLeagueSeason()

        if (inboxState.items.isEmpty()) {
            career?.let {
                NewsGenerator.generateInitialCareerNews(this, it, resolveUserClubId(), inboxState)
                newsStore.save(inboxState)
            }
        }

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

    override fun onResume() {
        super.onResume()
        career?.id?.let { cid ->
            careerStore.loadAll().firstOrNull { it.id == cid }?.let { career = it }
        }
        if (::newsStore.isInitialized) {
            inboxState = newsStore.load()
        }
        ensureUserLeagueSeason()
        val c = career ?: return
        val clubId = resolveUserClubId()
        val latest = MatchHistoryStore(this, c.id).getLatest()
        var dirty = false
        if (latest != null) {
            userSeasonState?.let { st ->
                if (leagueEngine.recordUserMatchAndSimulateRound(st, clubId, latest)) {
                    dirty = true
                }
            }
            val added = NewsGenerator.generatePostMatchNews(this, c, clubId, inboxState, latest)
            if (added.isNotEmpty()) {
                newsStore.save(inboxState)
                dirty = true
            }
        }
        if (dirty) {
            refreshInboxState()
        }
    }

    private fun resolveUserDivisionId(): String {
        val clubId = resolveUserClubId()
        return WorldCatalog.clubById("c_$clubId")?.divisionId
            ?: WorldCatalog.divisions.firstOrNull()?.id.orEmpty()
    }

    private fun currentSeasonStartYear(): Int {
        return if (inboxState.currentMonth >= 7) inboxState.currentYear else (inboxState.currentYear - 1).coerceAtLeast(2026)
    }

    private fun ensureUserLeagueSeason() {
        val divId = resolveUserDivisionId()
        if (divId.isBlank()) return
        userSeasonState = leagueEngine.loadOrCreateDivision(divId, currentSeasonStartYear())
    }

    private fun currentEpochDay(): Int {
        return NewsStore.toEpochDay(inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay)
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
            activeNewsFilter.labelVi
        ) {
            showNewsFilterDialog()
        }
        layout.addView(newsFilterButton)

        inboxOptionsButton = TalkBackHelpers.makeActionButton(
            this,
            "Tùy chọn hộp thư",
            R.color.bg_button
        ) {
            showInboxOptionsDialog()
        }
        layout.addView(inboxOptionsButton)

        newsListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(newsListContainer)

        return layout
    }

    private fun resolveUserClubId(): Int {
        return career?.clubId?.takeIf { it > 0 } ?: -1
    }

    private fun openSquadMode(mode: String) {
        val c = career
        val clubId = resolveUserClubId()
        if ((mode == SquadListActivity.MODE_FIRST_TEAM || mode == SquadListActivity.MODE_RESERVES || mode == SquadListActivity.MODE_U21 || mode == SquadListActivity.MODE_U18) && clubId <= 0) {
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

    private fun openCups() {
        val divId = resolveUserDivisionId()
        val nationCode = WorldCatalog.divisionById(divId)?.nationCode ?: "ENG"
        val intent = Intent(this, CupsActivity::class.java).apply {
            putExtra(CupsActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(CupsActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(CupsActivity.EXTRA_NATION_CODE, nationCode)
            putExtra(CupsActivity.EXTRA_SEASON_YEAR, currentSeasonStartYear())
            putExtra(CupsActivity.EXTRA_CURRENT_EPOCH_DAY, currentEpochDay())
        }
        startActivity(intent)
    }

    private fun openLeagueTable() {
        val intent = Intent(this, LeagueTableActivity::class.java).apply {
            putExtra(LeagueTableActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(LeagueTableActivity.EXTRA_DIVISION_ID, resolveUserDivisionId())
            putExtra(LeagueTableActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(LeagueTableActivity.EXTRA_SEASON_YEAR, currentSeasonStartYear())
            putExtra(LeagueTableActivity.EXTRA_CURRENT_EPOCH_DAY, currentEpochDay())
        }
        startActivity(intent)
    }

    private fun openFixtures() {
        val clubId = resolveUserClubId()
        if (clubId <= 0) {
            TalkBackHelpers.announce(screenHeading, "Bạn chưa dẫn dắt câu lạc bộ nào.")
            return
        }
        val intent = Intent(this, FixturesActivity::class.java).apply {
            putExtra(FixturesActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(FixturesActivity.EXTRA_DIVISION_ID, resolveUserDivisionId())
            putExtra(FixturesActivity.EXTRA_CLUB_ID, clubId)
            putExtra(FixturesActivity.EXTRA_SEASON_YEAR, currentSeasonStartYear())
            putExtra(FixturesActivity.EXTRA_CURRENT_EPOCH_DAY, currentEpochDay())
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
            TalkBackHelpers.makeActionButton(this, "Đội U21 (Dự bị)", R.color.bg_surface) {
                openSquadMode(SquadListActivity.MODE_U21)
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Đội U18 (Học viện)", R.color.bg_surface) {
                openSquadMode(SquadListActivity.MODE_U18)
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Học viện trẻ — Tuyển lứa U18 mới", R.color.bg_button_primary) {
                openYouthIntakeDialog()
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
            TalkBackHelpers.makeActionButton(this, "Cố vấn & Trợ lý AI (AiCore)", R.color.bg_button_primary) {
                openAiAssistant(0)
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_training), R.color.bg_surface) {
                openTrainingCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Trung tâm Y tế & Thể lực", R.color.bg_surface) {
                openMedicalCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Ban huấn luyện & Phân công", R.color.bg_surface) {
                openStaffCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Phòng thay đồ & Tương tác", R.color.bg_surface) {
                openDynamicsCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Truyền thông, Họp báo & Tâm lý chiến", R.color.bg_surface) {
                openMediaCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Đăng ký Đội hình & Số áo", R.color.bg_surface) {
                openSquadRegistration()
            }
        )
        return layout
    }


    private fun openYouthIntakeDialog() {
        val c = career ?: return
        val clubId = resolveUserClubId()
        if (clubId <= 0) {
            TalkBackHelpers.announce(screenHeading, "Bạn chưa dẫn dắt câu lạc bộ nào.")
            return
        }
        val seasonYear = currentSeasonStartYear()
        if (CareerWorldDb.getMeta(this, c.id, "youth_intake_done_$seasonYear") == "1") {
            AlertDialog.Builder(this)
                .setTitle("Học viện trẻ mùa $seasonYear/${seasonYear + 1}")
                .setMessage("Bạn đã hoàn tất đợt tuyển sinh học viện mùa này. Hãy mở mục Đội U18 (Học viện) để xem và huấn luyện các tài năng trẻ mới ký.")
                .setPositiveButton("Mở Đội U18") { _, _ ->
                    openSquadMode(SquadListActivity.MODE_U18)
                }
                .setNegativeButton(getString(R.string.ng_close), null)
                .show()
            return
        }
        val batch = WorldGenerator.generateYouthIntakeBatch(this, c.id, clubId, seasonYear)
        val labels = batch.prospects.map { p ->
            val age = seasonYear - p.birthYear
            "${p.displayName} • ${p.positionLabelVi} • $age tuổi • ${p.potentialGrade} • ${p.personalityVi}"
        }.toTypedArray()
        val checked = BooleanArray(batch.prospects.size) { true }

        AlertDialog.Builder(this)
            .setTitle("Đợt tuyển sinh U18 ($seasonYear/${seasonYear + 1})")
            .setMessage(batch.previewSummaryVi)
            .setPositiveButton("Chọn cầu thủ để ký") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Đánh dấu cầu thủ ký vào Đội U18")
                    .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                        checked[which] = isChecked
                    }
                    .setPositiveButton("Ký đã chọn vào U18") { _, _ ->
                        val picked = batch.prospects.filterIndexed { idx, _ -> checked[idx] }
                        if (picked.isEmpty()) {
                            TalkBackHelpers.announce(screenHeading, "Chưa chọn cầu thủ nào để ký.")
                            return@setPositiveButton
                        }
                        val signed = WorldGenerator.signYouthProspectsToU18(this, c.id, clubId, seasonYear, picked)
                        val msg = "Đã ký $signed tài năng trẻ vào Đội U18."
                        TalkBackHelpers.announce(screenHeading, msg)
                        AlertDialog.Builder(this)
                            .setTitle("Hoàn tất tuyển sinh U18")
                            .setMessage("$msg Bạn có thể mở Đội U18 để theo dõi hoặc đôn lên U21, Đội chính.")
                            .setPositiveButton("Mở Đội U18") { _, _ ->
                                openSquadMode(SquadListActivity.MODE_U18)
                            }
                            .setNegativeButton(getString(R.string.ng_close), null)
                            .show()
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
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

    private fun launchFixtureMatch(fx: LeagueFixture) {
        val intent = Intent(this, LiveMatchActivity::class.java).apply {
            putExtra(LiveMatchActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(LiveMatchActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(LiveMatchActivity.EXTRA_FIXTURE_ID, fx.id)
            putExtra(LiveMatchActivity.EXTRA_FIXED_SEED, fx.matchSeed)
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, fx.homeClubId)
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, fx.homeName)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, fx.awayClubId)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, fx.awayName)
        }
        startActivity(intent)
    }

    private fun launchAttendedMatch(att: AttendedFixtureRecord) {
        val intent = Intent(this, LiveMatchActivity::class.java).apply {
            putExtra(LiveMatchActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(LiveMatchActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(LiveMatchActivity.EXTRA_FIXTURE_ID, att.fixtureId)
            putExtra(LiveMatchActivity.EXTRA_FIXED_SEED, att.matchSeed)
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, att.homeClubId)
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, att.homeName)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, att.awayClubId)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, att.awayName)
            putExtra(LiveMatchActivity.EXTRA_SQUAD_TIER, att.squadTier)
            putExtra(LiveMatchActivity.EXTRA_KNOCKOUT, att.knockout)
            putExtra(LiveMatchActivity.EXTRA_COMPETITION_LABEL, att.competitionLabel)
            putExtra(LiveMatchActivity.EXTRA_SPECTATOR_MODE, true)
            putExtra(LiveMatchActivity.EXTRA_COMPETITION_TYPE, att.competitionType)
            putExtra(LiveMatchActivity.EXTRA_COMPETITION_ID, att.competitionId)
            if (att.competitionType == "INTERNATIONAL") {
                putExtra(LiveMatchActivity.EXTRA_INTL_FIXTURE_ID, att.fixtureId)
            }
        }
        startActivity(intent)
    }

    private fun openNextMatch() {
        val clubId = resolveUserClubId()
        if (clubId <= 0) {
            TalkBackHelpers.announce(screenHeading, "Bạn chưa dẫn dắt câu lạc bộ nào.")
            return
        }
        val scheduled = userSeasonState?.let { leagueEngine.getNextFixtureForClub(it, clubId) }
        if (scheduled != null) {
            launchFixtureMatch(scheduled)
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
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_fixtures), R.color.bg_surface) {
                openFixtures()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_leagues_table), R.color.bg_surface) {
                openLeagueTable()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Cúp Quốc gia & Cúp Châu lục (3 cấp đội)", R.color.bg_surface) {
                openCups()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Đội tuyển Quốc gia & Giải Quốc tế", R.color.bg_surface) {
                openInternationalCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Ban huấn luyện & Phân công", R.color.bg_surface) {
                openStaffCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Phòng thay đồ & Tương tác", R.color.bg_surface) {
                openDynamicsCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_last_match), R.color.bg_surface) {
                openLastMatchReport()
            }
        )
        return layout
    }

    private fun buildTransferTab(): LinearLayout {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_transfer_center), R.color.bg_button_primary) {
                openTransferCenter()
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
                openScoutingCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_compare_players), R.color.bg_surface) {
                openCompareDialog()
            }
        )
        return layout
    }

    private fun openFinanceCenter(initialTab: Int = 0) {
        val intent = Intent(this, FinanceCenterActivity::class.java).apply {
            putExtra(FinanceCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(FinanceCenterActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(FinanceCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(FinanceCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(FinanceCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(FinanceCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(FinanceCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openSeasonSummary() {
        val intent = Intent(this, SeasonSummaryActivity::class.java).apply {
            putExtra(SeasonSummaryActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(SeasonSummaryActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
        }
        startActivity(intent)
    }

    private fun openScoutingCenter(initialTab: Int = 0) {
        val intent = Intent(this, ScoutingCenterActivity::class.java).apply {
            putExtra(ScoutingCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(ScoutingCenterActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(ScoutingCenterActivity.EXTRA_USER_DIVISION_ID, userSeasonState?.divisionId ?: resolveUserDivisionId())
            putExtra(ScoutingCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(ScoutingCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(ScoutingCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(ScoutingCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(ScoutingCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openSquadRegistration(initialTab: Int = 0) {
        val intent = Intent(this, SquadRegistrationActivity::class.java).apply {
            putExtra(SquadRegistrationActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(SquadRegistrationActivity.EXTRA_CLUB_ID, resolveUserClubId())
            putExtra(SquadRegistrationActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(SquadRegistrationActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openMediaCenter(initialTab: Int = 0) {
        val intent = Intent(this, MediaCenterActivity::class.java).apply {
            putExtra(MediaCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(MediaCenterActivity.EXTRA_CLUB_ID, resolveUserClubId())
            putExtra(MediaCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(MediaCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(MediaCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(MediaCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openDynamicsCenter(initialTab: Int = 0) {
        val intent = Intent(this, DynamicsCenterActivity::class.java).apply {
            putExtra(DynamicsCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(DynamicsCenterActivity.EXTRA_CLUB_ID, resolveUserClubId())
            putExtra(DynamicsCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(DynamicsCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(DynamicsCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(DynamicsCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(DynamicsCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openStaffCenter(initialTab: Int = 0) {
        val intent = Intent(this, StaffCenterActivity::class.java).apply {
            putExtra(StaffCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(StaffCenterActivity.EXTRA_CLUB_ID, resolveUserClubId())
            putExtra(StaffCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(StaffCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(StaffCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(StaffCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(StaffCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openInternationalCenter(initialTab: Int = 0) {
        val intent = Intent(this, InternationalCenterActivity::class.java).apply {
            putExtra(InternationalCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(InternationalCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(InternationalCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(InternationalCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(InternationalCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(InternationalCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openJobCenter(initialTab: Int = 0) {
        val intent = Intent(this, JobCenterActivity::class.java).apply {
            putExtra(JobCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(JobCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(JobCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(JobCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(JobCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(JobCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun showHolidayDialog() {
        val opts = arrayOf(
            "Đi nghỉ 1 tuần (7 ngày)",
            "Đi nghỉ 2 tuần (14 ngày)",
            "Đi nghỉ 1 tháng (30 ngày)",
            "Nghỉ đến trận đấu kế tiếp của CLB",
            "Nghỉ cho đến khi có CLB mở ghế HLV (tối đa 90 ngày)"
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_holiday))
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> runHoliday(maxDays = 7, stopOnMatch = false, stopOnVacancy = false)
                    1 -> runHoliday(maxDays = 14, stopOnMatch = false, stopOnVacancy = false)
                    2 -> runHoliday(maxDays = 30, stopOnMatch = false, stopOnVacancy = false)
                    3 -> runHoliday(maxDays = 60, stopOnMatch = true, stopOnVacancy = false)
                    else -> runHoliday(maxDays = 90, stopOnMatch = false, stopOnVacancy = true)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun runHoliday(maxDays: Int, stopOnMatch: Boolean, stopOnVacancy: Boolean) {
        var daysDone = 0
        var matchesDone = 0
        var wins = 0
        var draws = 0
        var losses = 0
        var stopReason = "Hoàn thành kỳ nghỉ theo đúng lịch."

        val cid = career?.id ?: ""
        val finEngine = FinanceEngine(this, cid)
        val scoutEngine = ScoutingEngine(this, cid)
        val jobEngine = JobMarketEngine(this, cid)
        val intlEngine = InternationalTournamentEngine(this, cid)
        val staffEngine = StaffManagementEngine(this, cid)
        val dynamicsEngine = DynamicsEngine(this, cid)
        val rolloverEngine = SeasonRolloverEngine(this, cid)

        for (step in 1..maxDays) {
            NewsStore.advanceOneDay(inboxState)
            daysDone++
            val clubId = resolveUserClubId()
            ensureUserLeagueSeason()
            val epoch = currentEpochDay()

            if (stopOnMatch && clubId > 0) {
                val md = userSeasonState?.let { leagueEngine.getMatchdayFixture(it, clubId, epoch) }
                if (md != null) {
                    stopReason = "Đã dừng vì hôm nay là ngày thi đấu Vòng ${md.round}: ${md.homeName} gặp ${md.awayName}."
                    break
                }
            }

            userSeasonState?.let { st ->
                val beforeIds = if (clubId > 0) {
                    st.fixtures.filter { !it.played && (it.homeClubId == clubId || it.awayClubId == clubId) && it.epochDay <= epoch }.map { it.id }.toSet()
                } else emptySet()
                leagueEngine.simulatePastFixtures(st, -1, epoch)
                if (beforeIds.isNotEmpty()) {
                    for (fx in st.fixtures.filter { it.id in beforeIds && it.played }) {
                        matchesDone++
                        val isH = fx.homeClubId == clubId
                        val gf = if (isH) fx.homeGoals else fx.awayGoals
                        val ga = if (isH) fx.awayGoals else fx.homeGoals
                        when {
                            gf > ga -> {
                                wins++
                                inboxState.boardConfidence = (inboxState.boardConfidence + 2).coerceIn(10, 100)
                                inboxState.fanConfidence = (inboxState.fanConfidence + 2).coerceIn(10, 100)
                            }
                            gf < ga -> {
                                losses++
                                inboxState.boardConfidence = (inboxState.boardConfidence - 3).coerceIn(10, 100)
                                inboxState.fanConfidence = (inboxState.fanConfidence - 2).coerceIn(10, 100)
                            }
                            else -> draws++
                        }
                    }
                }
            }

            val hDivId = userSeasonState?.divisionId ?: resolveUserDivisionId()
            val hYr = currentSeasonStartYear()
            WorldSimulationCoordinator(this, cid).simulateAllLoadedCompetitionsForDay(
                career = career,
                userClubId = clubId,
                userDivisionId = hDivId,
                userSeasonState = userSeasonState,
                seasonStartYear = hYr,
                epochDay = epoch,
                leagueEngine = leagueEngine,
                cupEngine = cupEngine
            )
            val hLoadedDivIds = career?.activeDivisions(hDivId)?.map { it.id }.orEmpty().ifEmpty { listOf(hDivId) }
            val hLoadedNations = career?.activeNationCodes(hDivId).orEmpty()
            val hLoadedClubIds = hLoadedDivIds
                .flatMap { WorldCatalog.clubsForDivision(it) }
                .mapNotNull { it.id.removePrefix("c_").toIntOrNull() }
                .distinct()
                .filter { it > 0 }
            val hAiBrain = AiBrainEngine(this, cid)
            val hTrainingCode = hAiBrain.getAppliedTrainingCode()
            val hTransferEngine = TransferAiEngine(this, cid)
            hTransferEngine.runDailyAiMarketTick(clubId, hDivId, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState, hLoadedDivIds)
            hTransferEngine.runDailyAiContractRenewals(hLoadedDivIds, clubId, inboxState.currentYear, inboxState.currentMonth, epoch)
            hAiBrain.runDailyAiClubGovernanceTick(clubId, hDivId, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, hLoadedDivIds)
            val hMedEngine = MedicalEngine(this, cid)
            hMedEngine.runDailyMedicalTick(clubId, hTrainingCode, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState)
            hMedEngine.runAiClubsWeeklyMedicalTick(hLoadedClubIds, clubId, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch)
            val hDevEngine = TrainingDevelopmentEngine(this, cid)
            hDevEngine.runDailyDevelopmentTick(clubId, hTrainingCode, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState)
            hDevEngine.runAiClubsWeeklyDevelopmentTick(hLoadedClubIds, clubId, inboxState.currentYear, epoch)
            SquadRegistrationEngine(this, cid).runDailyRegistrationTick(clubId, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState)
            MediaEngine(this, cid).runDailyMediaTick(clubId, userSeasonState, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState)
            finEngine.runDailyWorldFinanceTick(hLoadedClubIds, clubId, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState)
            val roll = rolloverEngine.runDailyRolloverCheck(clubId, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState, leagueEngine, finEngine, hLoadedNations, hLoadedDivIds)
            if (roll.ranRollover && cid.isNotBlank()) {
                WorldCatalog.applyCareerOverlay(this, cid)
                ensureUserLeagueSeason()
            }
            scoutEngine.runDailyScoutingTick(clubId, userSeasonState, leagueEngine, finEngine, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState)
            intlEngine.runDailyInternationalTick(career, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState, autoSimUserMatch = true)
            staffEngine.runDailyStaffTick(clubId, userSeasonState, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState, hLoadedClubIds)
            dynamicsEngine.runDailyDynamicsTick(clubId, userSeasonState, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState)
            val jobOut = jobEngine.runDailyJobTick(career, clubId, userSeasonState, leagueEngine, inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, epoch, inboxState, hLoadedDivIds)
            if (jobOut.userSacked) {
                careerStore.loadAll().firstOrNull { it.id == cid }?.let { career = it }
                stopReason = jobOut.summaryVi
                break
            }
            if (jobOut.ultimatumIssued) {
                stopReason = jobOut.summaryVi
                break
            }
            if (stopOnVacancy && jobOut.newVacancyOpened) {
                stopReason = jobOut.summaryVi
                break
            }
        }

        newsStore.save(inboxState)
        refreshInboxState()

        val dateText = NewsStore.formatDateVi(inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, inboxState.currentSlice)
        val matchLine = if (matchesDone > 0) "\nTrợ lý HLV đã cầm quân $matchesDone trận: $wins Thắng • $draws Hòa • $losses Thua." else ""
        val msg = "Ngày hiện tại: $dateText\nSố ngày đã qua: $daysDone ngày$matchLine\nLý do dừng: $stopReason"
        AlertDialog.Builder(this)
            .setTitle("Tổng kết kỳ nghỉ")
            .setMessage(msg)
            .setPositiveButton(getString(R.string.confirm), null)
            .show()
        TalkBackHelpers.announce(screenHeading, "Đã kết thúc kỳ nghỉ sau $daysDone ngày. $stopReason")
    }

    private fun openTrainingCenter(initialTab: Int = 0) {
        val intent = Intent(this, TrainingCenterActivity::class.java).apply {
            putExtra(TrainingCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(TrainingCenterActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(TrainingCenterActivity.EXTRA_DIVISION_ID, userSeasonState?.divisionId ?: resolveUserDivisionId())
            putExtra(TrainingCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(TrainingCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(TrainingCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(TrainingCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(TrainingCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openMedicalCenter(initialTab: Int = 0) {
        val intent = Intent(this, MedicalCenterActivity::class.java).apply {
            putExtra(MedicalCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(MedicalCenterActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(MedicalCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(MedicalCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(MedicalCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(MedicalCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(MedicalCenterActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openAiAssistant(initialTab: Int) {
        val intent = Intent(this, AiAssistantActivity::class.java).apply {
            putExtra(AiAssistantActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(AiAssistantActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(AiAssistantActivity.EXTRA_DIVISION_ID, userSeasonState?.divisionId ?: resolveUserDivisionId())
            putExtra(AiAssistantActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(AiAssistantActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(AiAssistantActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(AiAssistantActivity.EXTRA_EPOCH_DAY, currentEpochDay())
            putExtra(AiAssistantActivity.EXTRA_BOARD_CONFIDENCE, inboxState.boardConfidence)
            putExtra(AiAssistantActivity.EXTRA_INITIAL_TAB, initialTab)
        }
        startActivity(intent)
    }

    private fun openTransferCenter() {
        val intent = Intent(this, TransferCenterActivity::class.java).apply {
            putExtra(TransferCenterActivity.EXTRA_CAREER_ID, career?.id ?: "")
            putExtra(TransferCenterActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
            putExtra(TransferCenterActivity.EXTRA_YEAR, inboxState.currentYear)
            putExtra(TransferCenterActivity.EXTRA_MONTH, inboxState.currentMonth)
            putExtra(TransferCenterActivity.EXTRA_DAY, inboxState.currentDay)
            putExtra(TransferCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay())
        }
        startActivity(intent)
    }

    private fun showBoardConfidenceDialog() {
        val clubName = career?.roleSummary ?: "Câu lạc bộ"
        val boardGrade = confidenceGrade(inboxState.boardConfidence)
        val fanGrade = confidenceGrade(inboxState.fanConfidence)
        val moraleGrade = confidenceGrade(inboxState.lockerMorale)
        val msg = "Đội bóng: $clubName\n" +
            "Ngày hiện tại: ${NewsStore.formatDateVi(inboxState.currentYear, inboxState.currentMonth, inboxState.currentDay, inboxState.currentSlice)}\n\n" +
            "• Niềm tin Ban lãnh đạo: ${inboxState.boardConfidence}% ($boardGrade)\n" +
            "• Sự ủng hộ của người hâm mộ: ${inboxState.fanConfidence}% ($fanGrade)\n" +
            "• Tinh thần phòng thay đồ: ${inboxState.lockerMorale}% ($moraleGrade)\n\n" +
            "Các quyết định trả lời báo chí, lời hứa cầu thủ và kết quả thi đấu sẽ cập nhật trực tiếp ba chỉ số này."
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_board_confidence))
            .setMessage(msg)
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun confidenceGrade(value: Int): String = when {
        value >= 85 -> "Rất vững chắc (A)"
        value >= 70 -> "Tốt (B)"
        value >= 55 -> "Ổn định (C+)"
        value >= 40 -> "Bắt đầu lung lay (C-)"
        else -> "Nguy cơ sa thải (D)"
    }

    private fun buildMoreTab(): LinearLayout {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_leagues_table), R.color.bg_surface) {
                openLeagueTable()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Cúp Quốc gia & Cúp Châu lục (3 cấp đội)", R.color.bg_surface) {
                openCups()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Đội tuyển Quốc gia & Giải Quốc tế", R.color.bg_surface) {
                openInternationalCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Ban huấn luyện & Phân công", R.color.bg_surface) {
                openStaffCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Phòng thay đồ & Tương tác", R.color.bg_surface) {
                openDynamicsCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_club_finance), R.color.bg_surface) {
                openFinanceCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, "Lịch sử & Giải thưởng các mùa", R.color.bg_surface) {
                openSeasonSummary()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_board_confidence), R.color.bg_surface) {
                showBoardConfidenceDialog()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_job_info), R.color.bg_surface) {
                openJobCenter()
            }
        )
        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_holiday), R.color.bg_surface) {
                showHolidayDialog()
            }
        )

        layout.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.game_save), R.color.bg_button_primary) {
                newsStore.save(inboxState)
                userSeasonState?.let { leagueEngine.saveDivision(it) }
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
        val clubId = resolveUserClubId()
        val dateText = NewsStore.formatDateVi(
            inboxState.currentYear,
            inboxState.currentMonth,
            inboxState.currentDay,
            inboxState.currentSlice
        )
        val role = c?.roleSummary ?: "Chưa chọn đội"
        val pendingCount = inboxState.pendingMustRespondCount()
        val unreadCount = inboxState.unreadCount()
        val importantUnread = inboxState.items.count { it.isImportantUnread() }

        val st = userSeasonState
        val matchdayFx = if (st != null && clubId > 0) leagueEngine.getMatchdayFixture(st, clubId, currentEpochDay()) else null
        val nextFx = if (st != null && clubId > 0) leagueEngine.getNextFixtureForClub(st, clubId) else null

        val rankLine = if (st != null && clubId > 0) {
            val divInfo = WorldCatalog.divisionById(st.divisionId)
            val rules = CalendarDataRepository.getLeagueRules(this, st.divisionId, st.divisionName, divInfo?.tier ?: 1, st.clubIds.size)
            val rows = leagueEngine.computeStandings(st, rules, LeagueTableMode.OVERALL)
            val myRow = rows.firstOrNull { it.clubId == clubId }
            if (myRow != null) "Hạng ${myRow.position}/${rows.size} (${myRow.pts} đ)" else "Chưa xếp hạng"
        } else {
            "Chưa xếp hạng"
        }

        val nextLine = if (nextFx != null) {
            val isH = nextFx.homeClubId == clubId
            val opp = if (isH) nextFx.awayName else nextFx.homeName
            "Vòng ${nextFx.round}: vs $opp (${if (isH) "Nhà" else "Khách"}, ${nextFx.dateLabelVi})"
        } else {
            "Đã xong lịch mùa giải"
        }

        val summary = "$dateText\nĐội: $role • $rankLine\nTrận tới: $nextLine\n" +
            "BLĐ: ${inboxState.boardConfidence}% • CĐV: ${inboxState.fanConfidence}% • Phòng thay đồ: ${inboxState.lockerMorale}%\n" +
            "Cần trả lời: $pendingCount • Chưa đọc: $unreadCount"
        statusCard.text = "Trạng thái sự nghiệp\n$summary"
        statusCard.contentDescription = "Trạng thái sự nghiệp. $dateText. Đội $role. $rankLine. Trận kế tiếp $nextLine. Niềm tin ban lãnh đạo ${inboxState.boardConfidence} phần trăm, cổ động viên ${inboxState.fanConfidence} phần trăm. Cần trả lời $pendingCount tin, chưa đọc $unreadCount tin."

        when {
            pendingCount > 0 -> {
                val label = "Cần trả lời ngay ($pendingCount tin)"
                continueActionButton.text = label
                continueActionButton.contentDescription = "$label. Phải xử lý trước khi qua ngày."
                continueActionButton.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_button_danger))
            }
            matchdayFx != null -> {
                val label = "Vào trận Vòng ${matchdayFx.round}: ${matchdayFx.homeName} gặp ${matchdayFx.awayName}"
                continueActionButton.text = label
                continueActionButton.contentDescription = "Hôm nay là ngày thi đấu. $label."
                continueActionButton.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_button_danger))
            }
            importantUnread > 0 -> {
                val label = "Đọc tin quan trọng tiếp theo ($importantUnread)"
                continueActionButton.text = label
                continueActionButton.contentDescription = label
                continueActionButton.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_button_primary))
            }
            else -> {
                val label = getString(R.string.game_continue)
                continueActionButton.text = label
                continueActionButton.contentDescription = label
                continueActionButton.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_button_primary))
            }
        }

        val filtered = inboxState.items.filter { it.matchesFilter(activeNewsFilter) }
        val filterValue = "${activeNewsFilter.labelVi} (${filtered.size} tin)"
        TalkBackHelpers.updateValueRow(newsFilterButton, getString(R.string.game_news_filter), filterValue)

        newsListContainer.removeAllViews()
        if (filtered.isEmpty()) {
            val emptyCard = TalkBackHelpers.makeInfoCard(
                this,
                "Hộp thư trống",
                "Không có tin tức nào trong mục ${activeNewsFilter.labelVi}."
            )
            newsListContainer.addView(emptyCard)
            return
        }

        filtered.forEach { item ->
            val badge = when {
                item.isMustRespondPending() -> "[CẦN TRẢ LỜI]"
                !item.isRead && item.importance >= 1 -> "[Quan trọng]"
                !item.isRead -> "[Chưa đọc]"
                else -> "[Đã đọc]"
            }
            val answeredTag = if (item.chosenOptionId != null) " • Đã xử lý" else ""
            val rowText = "$badge ${item.title}\n${item.sender} • ${item.category.labelVi} • ${item.dateLabelVi}$answeredTag"
            val bgColor = if (item.isMustRespondPending()) R.color.bg_button else R.color.bg_surface
            val btn = TalkBackHelpers.makeActionButton(this, rowText, bgColor) {
                openNewsDialog(item)
            }
            val spokenState = when {
                item.isMustRespondPending() -> "Cần trả lời ngay"
                !item.isRead && item.importance >= 1 -> "Tin quan trọng chưa đọc"
                !item.isRead -> "Chưa đọc"
                else -> "Đã đọc"
            }
            btn.contentDescription = "$spokenState. ${item.title}. Người gửi ${item.sender}. Mục ${item.category.labelVi}. ${item.dateLabelVi}.$answeredTag"
            newsListContainer.addView(btn)
        }
    }

    private fun handleContinueOrReadNext() {
        val nextMustRespond = inboxState.items.firstOrNull { it.isMustRespondPending() }
        if (nextMustRespond != null) {
            openNewsDialog(nextMustRespond)
            return
        }
        val clubId = resolveUserClubId()
        val matchdayFx = userSeasonState?.let { leagueEngine.getMatchdayFixture(it, clubId, currentEpochDay()) }
        if (matchdayFx != null) {
            launchFixtureMatch(matchdayFx)
            return
        }
        val cId = career?.id.orEmpty()
        if (cId.isNotBlank()) {
            val attendedToday = CareerWorldDb.getAttendedFixturesForDay(this, cId, currentEpochDay()).firstOrNull()
            if (attendedToday != null) {
                launchAttendedMatch(attendedToday)
                return
            }
        }
        val nextImportantUnread = inboxState.items.firstOrNull { it.isImportantUnread() }
        if (nextImportantUnread != null) {
            openNewsDialog(nextImportantUnread)
            return
        }

        NewsStore.advanceOneDay(inboxState)
        ensureUserLeagueSeason()
        val epoch = currentEpochDay()
        val userDivIdForSim = userSeasonState?.divisionId ?: resolveUserDivisionId()
        WorldSimulationCoordinator(this, cId).simulateAllLoadedCompetitionsForDay(
            career = career,
            userClubId = clubId,
            userDivisionId = userDivIdForSim,
            userSeasonState = userSeasonState,
            seasonStartYear = currentSeasonStartYear(),
            epochDay = epoch,
            leagueEngine = leagueEngine,
            cupEngine = cupEngine
        )

        val userDivId = userSeasonState?.divisionId ?: resolveUserDivisionId()
        val loadedDivIds = career?.activeDivisions(userDivId)?.map { it.id }.orEmpty().ifEmpty { listOf(userDivId) }
        val loadedClubIds = loadedDivIds
            .flatMap { WorldCatalog.clubsForDivision(it) }
            .mapNotNull { it.id.removePrefix("c_").toIntOrNull() }
            .distinct()
            .filter { it > 0 }
        val transferEngine = TransferAiEngine(this, career?.id ?: "")
        transferEngine.runDailyAiMarketTick(
            userClubId = clubId,
            userDivisionId = userDivId,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState,
            loadedDivisionIds = loadedDivIds
        )
        transferEngine.runDailyAiContractRenewals(
            loadedDivisionIds = loadedDivIds,
            userClubId = clubId,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentEpochDay = epoch
        )
        val aiBrain = AiBrainEngine(this, career?.id ?: "")
        aiBrain.runDailyAiClubGovernanceTick(
            userClubId = clubId,
            userDivisionId = userDivId,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            loadedDivisionIds = loadedDivIds
        )
        val activeTrainingCode = aiBrain.getAppliedTrainingCode()
        val medEngine = MedicalEngine(this, career?.id ?: "")
        medEngine.runDailyMedicalTick(
            userClubId = clubId,
            trainingTemplateCode = activeTrainingCode,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState
        )
        medEngine.runAiClubsWeeklyMedicalTick(
            loadedClubIds = loadedClubIds,
            userClubId = clubId,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch
        )
        val devEngine = TrainingDevelopmentEngine(this, career?.id ?: "")
        devEngine.runDailyDevelopmentTick(
            userClubId = clubId,
            trainingTemplateCode = activeTrainingCode,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState
        )
        devEngine.runAiClubsWeeklyDevelopmentTick(
            loadedClubIds = loadedClubIds,
            userClubId = clubId,
            currentYear = inboxState.currentYear,
            currentEpochDay = epoch
        )
        val finEngine = FinanceEngine(this, career?.id ?: "")
        finEngine.runDailyWorldFinanceTick(
            loadedClubIds = loadedClubIds,
            userClubId = clubId,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState
        )
        val loadedNations = career?.activeNationCodes(userDivId).orEmpty()
        val rolloverOutcome = SeasonRolloverEngine(this, career?.id ?: "").runDailyRolloverCheck(
            userClubId = clubId,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState,
            leagueEngine = leagueEngine,
            financeEngine = finEngine,
            loadedNationCodes = loadedNations,
            loadedDivisionIds = loadedDivIds
        )
        if (rolloverOutcome.ranRollover) {
            career?.id?.let { WorldCatalog.applyCareerOverlay(this, it) }
            ensureUserLeagueSeason()
        }
        ScoutingEngine(this, career?.id ?: "").runDailyScoutingTick(
            userClubId = clubId,
            seasonState = userSeasonState,
            leagueEngine = leagueEngine,
            financeEngine = finEngine,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState
        )
        val intlOutcome = InternationalTournamentEngine(this, career?.id ?: "").runDailyInternationalTick(
            career = career,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState,
            autoSimUserMatch = false
        )
        StaffManagementEngine(this, career?.id ?: "").runDailyStaffTick(
            userClubId = clubId,
            seasonState = userSeasonState,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState,
            loadedClubIds = loadedClubIds
        )
        DynamicsEngine(this, career?.id ?: "").runDailyDynamicsTick(
            clubId = clubId,
            seasonState = userSeasonState,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState
        )
        SquadRegistrationEngine(this, career?.id ?: "").runDailyRegistrationTick(
            clubId = clubId,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState
        )
        MediaEngine(this, career?.id ?: "").runDailyMediaTick(
            clubId = clubId,
            seasonState = userSeasonState,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState
        )
        val jobOutcome = JobMarketEngine(this, career?.id ?: "").runDailyJobTick(
            career = career,
            userClubId = clubId,
            seasonState = userSeasonState,
            leagueEngine = leagueEngine,
            currentYear = inboxState.currentYear,
            currentMonth = inboxState.currentMonth,
            currentDay = inboxState.currentDay,
            currentEpochDay = epoch,
            inboxState = inboxState,
            loadedDivisionIds = loadedDivIds
        )
        if (jobOutcome.userSacked) {
            career?.id?.let { cid ->
                careerStore.loadAll().firstOrNull { it.id == cid }?.let { career = it }
            }
            ensureUserLeagueSeason()
        }

        val added = career?.let {
            NewsGenerator.generateDailyNews(this, it, clubId, inboxState)
        } ?: emptyList()
        newsStore.save(inboxState)
        runScheduledAutoSaveIfDue(epoch)

        val newMatchday = userSeasonState?.let { leagueEngine.getMatchdayFixture(it, clubId, epoch) }
        val pending = inboxState.pendingMustRespondCount()
        val fasterEmptyDays = SettingsStore(this).loadMatch().fasterEmptyDays
        if (
            fasterEmptyDays &&
            added.isEmpty() &&
            newMatchday == null &&
            intlOutcome.userMatchToday == null &&
            pending == 0 &&
            autoSkipEmptyDepth < 3
        ) {
            autoSkipEmptyDepth++
            try {
                handleContinueOrReadNext()
            } finally {
                autoSkipEmptyDepth = 0
            }
            return
        }
        autoSkipEmptyDepth = 0
        refreshInboxState()

        val dateText = NewsStore.formatDateVi(
            inboxState.currentYear,
            inboxState.currentMonth,
            inboxState.currentDay,
            inboxState.currentSlice
        )
        val announcement = when {
            newMatchday != null -> "Đã sang $dateText. Hôm nay là ngày thi đấu Vòng ${newMatchday.round}: ${newMatchday.homeName} gặp ${newMatchday.awayName}."
            intlOutcome.userMatchToday != null -> "Đã sang $dateText. Hôm nay Đội tuyển của bạn đá ${intlOutcome.userMatchToday.competitionNameVi}: ${intlOutcome.userMatchToday.homeNationName} gặp ${intlOutcome.userMatchToday.awayNationName}."
            pending > 0 -> "Đã sang $dateText. Có ${added.size} tin mới, trong đó $pending tin cần trả lời ngay."
            else -> "Đã sang $dateText. Có ${added.size} tin mới."
        }
        TalkBackHelpers.announce(continueActionButton, announcement)
    }

    private fun openNewsDialog(item: CareerNewsItem) {
        if (!item.isRead) {
            item.isRead = true
            newsStore.save(inboxState)
            refreshInboxState()
        }

        val sb = StringBuilder()
        sb.append("Người gửi: ").append(item.sender).append("\n")
        sb.append("Chuyên mục: ").append(item.category.labelVi).append("\n")
        sb.append("Thời gian: ").append(item.dateLabelVi).append(" (").append(item.slice.labelVi).append(")")
        if (item.isMustRespondPending()) {
            sb.append("\nTrạng thái: Bắt buộc trả lời trước khi tiếp tục")
        }
        sb.append("\n\n").append(item.body)
        if (item.fanReaction.isNotBlank()) {
            sb.append("\n\nPhản ứng người hâm mộ:\n").append(item.fanReaction)
        }
        if (item.chosenOptionId != null && item.chosenNoticeVi.isNotBlank()) {
            sb.append("\n\nQuyết định đã chọn:\n").append(item.chosenNoticeVi)
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(item.title)
            .setMessage(sb.toString())
            .setNegativeButton(getString(R.string.ng_close), null)

        if (item.options.isNotEmpty() && item.chosenOptionId == null) {
            builder.setPositiveButton("Trả lời / Xử lý") { _, _ ->
                showNewsResponseDialog(item)
            }
        }

        if (item.relatedPlayerId > 0) {
            val playerLabel = if (item.relatedPlayerName.isNotBlank()) {
                "Hồ sơ ${item.relatedPlayerName}"
            } else {
                "Xem hồ sơ cầu thủ"
            }
            builder.setNeutralButton(playerLabel) { _, _ ->
                val intent = Intent(this, PlayerProfileActivity::class.java).apply {
                    putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, item.relatedPlayerId)
                    putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, career?.id ?: "")
                    putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, resolveUserClubId())
                }
                startActivity(intent)
            }
        }

        builder.show()
    }

    private fun showNewsResponseDialog(item: CareerNewsItem) {
        val labels = item.options.map { it.labelVi }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn phương án: ${item.title}")
            .setItems(labels) { _, which ->
                val opt = item.options[which]
                item.chosenOptionId = opt.id
                item.chosenNoticeVi = opt.resultNoticeVi.ifBlank { "Đã chọn: ${opt.labelVi}" }
                item.isRead = true
                newsStore.applyEffect(inboxState, opt.effectCode)
                newsStore.save(inboxState)
                refreshInboxState()
                TalkBackHelpers.announce(screenHeading, item.chosenNoticeVi)
                AlertDialog.Builder(this)
                    .setTitle("Đã xử lý")
                    .setMessage(item.chosenNoticeVi)
                    .setPositiveButton(getString(R.string.ng_close), null)
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showNewsFilterDialog() {
        val categories = NewsCategory.entries
        val displayLabels = categories.map { cat ->
            val matching = inboxState.items.filter { it.matchesFilter(cat) }
            when (cat) {
                NewsCategory.ACTION_REQUIRED -> "${cat.labelVi} (${matching.size} cần xử lý)"
                else -> {
                    val unread = matching.count { !it.isRead }
                    if (unread > 0) {
                        "${cat.labelVi} (${matching.size} tin, $unread chưa đọc)"
                    } else {
                        "${cat.labelVi} (${matching.size} tin)"
                    }
                }
            }
        }.toTypedArray()
        val idx = categories.indexOf(activeNewsFilter).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_news_filter))
            .setSingleChoiceItems(displayLabels, idx) { dialog, which ->
                activeNewsFilter = categories[which]
                refreshInboxState()
                TalkBackHelpers.announce(newsFilterButton, "Đang lọc tin tức: ${activeNewsFilter.labelVi}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showInboxOptionsDialog() {
        val intlState = if (inboxState.hideRoutineIntlNews) "Đang ẩn" else "Đang hiện"
        val worldState = if (inboxState.worldNewsEnabled) "Đang bật" else "Đang tắt"
        val options = arrayOf(
            "Đánh dấu tất cả tin đã đọc (giữ tin cần trả lời)",
            "Tin gọi ĐTQG thường lệ: $intlState",
            "Tin Bóng đá thế giới: $worldState",
            "Dọn bớt tin cũ đã đọc"
        )
        AlertDialog.Builder(this)
            .setTitle("Tùy chọn hộp thư")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        var marked = 0
                        inboxState.items.forEach {
                            if (!it.isRead && !it.isMustRespondPending()) {
                                it.isRead = true
                                marked++
                            }
                        }
                        newsStore.save(inboxState)
                        refreshInboxState()
                        TalkBackHelpers.announce(inboxOptionsButton, "Đã đánh dấu đọc $marked tin tức.")
                    }
                    1 -> {
                        inboxState.hideRoutineIntlNews = !inboxState.hideRoutineIntlNews
                        newsStore.save(inboxState)
                        val stStore = SettingsStore(this)
                        val gpCfg = stStore.loadGameplay()
                        stStore.saveGameplay(gpCfg.copy(hideInternationalNews = inboxState.hideRoutineIntlNews))
                        val msg = if (inboxState.hideRoutineIntlNews) {
                            "Đã bật ẩn tin gọi đội tuyển quốc gia thường lệ."
                        } else {
                            "Đã hiện lại tin gọi đội tuyển quốc gia thường lệ."
                        }
                        TalkBackHelpers.announce(inboxOptionsButton, msg)
                    }
                    2 -> {
                        inboxState.worldNewsEnabled = !inboxState.worldNewsEnabled
                        newsStore.save(inboxState)
                        val msg = if (inboxState.worldNewsEnabled) {
                            "Đã bật tin tức Bóng đá thế giới."
                        } else {
                            "Đã tắt tin tức Bóng đá thế giới."
                        }
                        TalkBackHelpers.announce(inboxOptionsButton, msg)
                    }
                    3 -> {
                        val before = inboxState.items.size
                        var keptRead = 0
                        val kept = mutableListOf<CareerNewsItem>()
                        inboxState.items.forEach { item ->
                            if (!item.isRead || item.isMustRespondPending()) {
                                kept.add(item)
                            } else if (keptRead < 20) {
                                kept.add(item)
                                keptRead++
                            }
                        }
                        inboxState.items.clear()
                        inboxState.items.addAll(kept)
                        newsStore.save(inboxState)
                        refreshInboxState()
                        val removed = before - inboxState.items.size
                        TalkBackHelpers.announce(inboxOptionsButton, "Đã dọn $removed tin cũ đã đọc.")
                    }
                }
            }
            .setNegativeButton(getString(R.string.ng_close), null)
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
