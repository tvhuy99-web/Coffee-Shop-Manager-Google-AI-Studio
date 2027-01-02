package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.audio.MatchCommentaryDirector
import com.fma11y.football.data.AppLogger
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.CupEngine
import com.fma11y.football.data.LeagueEngine
import com.fma11y.football.data.MatchSnapshotRecord
import com.fma11y.football.data.MatchCommentaryRepository
import com.fma11y.football.data.MatchHistoryStore
import com.fma11y.football.data.MedicalEngine
import com.fma11y.football.data.DynamicsEngine
import com.fma11y.football.data.NewsStore
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.FinanceEngine
import com.fma11y.football.data.InternationalTournamentEngine
import com.fma11y.football.data.TrainingDevelopmentEngine
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.engine.LiveMatchCheckpointStore
import com.fma11y.football.engine.LiveMatchUiSnapshot
import com.fma11y.football.engine.MatchInputBuilder
import com.fma11y.football.engine.NativeMatchBridge
import com.fma11y.football.engine.NativeMatchSession
import com.fma11y.football.engine.PreparedMatchBundle
import com.fma11y.football.engine.RustBatchSimulator
import com.fma11y.football.model.CmMentality
import com.fma11y.football.model.CmPassingStyle
import com.fma11y.football.model.CmTacklingStyle
import com.fma11y.football.model.CmTeamInstructions
import com.fma11y.football.model.CommentaryLevel
import com.fma11y.football.model.LivePlayerState
import com.fma11y.football.model.LiveTeamStats
import com.fma11y.football.model.LiveTimelineEvent
import com.fma11y.football.model.MatchContext
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.MatchEventPayload
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.TimeSlice
import com.fma11y.football.model.RenderedCommentary
import com.fma11y.football.model.PlayerSeasonStatRow
import com.fma11y.football.model.SavedMatchReport
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.random.Random

class LiveMatchActivity : AppCompatActivity(), MatchCommentaryDirector.Listener {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_HOME_CLUB_ID = "extra_home_club_id"
        const val EXTRA_HOME_CLUB_NAME = "extra_home_club_name"
        const val EXTRA_AWAY_CLUB_ID = "extra_away_club_id"
        const val EXTRA_AWAY_CLUB_NAME = "extra_away_club_name"
        const val EXTRA_HOME_PRESET = "extra_home_preset"
        const val EXTRA_AWAY_PRESET = "extra_away_preset"
        const val EXTRA_HOME_FLAGS = "extra_home_flags"
        const val EXTRA_AWAY_FLAGS = "extra_away_flags"
        const val EXTRA_KNOCKOUT = "extra_knockout"
        const val EXTRA_FIXED_SEED = "extra_fixed_seed"
        const val EXTRA_SQUAD_TIER = "extra_squad_tier"
        const val EXTRA_REPLAY_MODE = "extra_replay_mode"
        const val EXTRA_HOME_PLAYER_IDS = "extra_home_player_ids"
        const val EXTRA_AWAY_PLAYER_IDS = "extra_away_player_ids"
        const val EXTRA_COMPETITION_LABEL = "extra_competition_label"
        const val EXTRA_INTL_FIXTURE_ID = "extra_intl_fixture_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_FIXTURE_ID = "extra_fixture_id"
        const val EXTRA_SPECTATOR_MODE = "extra_spectator_mode"
        const val EXTRA_COMPETITION_TYPE = "extra_competition_type"
        const val EXTRA_COMPETITION_ID = "extra_competition_id"
        private const val STATE_CHECKPOINT_UI_PATH = "state_checkpoint_ui_path"
        private const val STATE_MATCH_SEED = "state_match_seed"
        private const val MAX_SUBS = 5
    }

    private enum class MatchPhase {
        PRE_MATCH,
        FIRST_HALF,
        HALF_TIME,
        SECOND_HALF,
        EXTRA_TIME_BREAK,
        EXTRA_TIME_FIRST,
        EXTRA_TIME_SECOND,
        PENALTY_SHOOTOUT,
        FULL_TIME
    }

    private data class PickedSubPlayer(
        val player: LivePlayerState,
        val fromBench: Boolean
    )

    private lateinit var settingsStore: SettingsStore
    private lateinit var commentaryRepo: MatchCommentaryRepository
    private lateinit var director: MatchCommentaryDirector
    private lateinit var bundle: PreparedMatchBundle
    private var careerId: String = ""
    private var squadTier: String = CareerWorldDb.TIER_FIRST
    private var replayMode: Boolean = false
    private var spectatorMode: Boolean = false
    private var competitionType: String = ""
    private var competitionId: String = ""
    private val isObserverMode: Boolean get() = replayMode || spectatorMode
    private var intlFixtureId: String = ""
    private var fixtureId: String = ""
    private var userClubId: Int = -1
    private var userIsHome: Boolean = true
    private var currentGameMinute: Int = 0

    private fun userSideStr(): String = if (userIsHome) "HOME" else "AWAY"
    private fun userPlayers(): MutableList<LivePlayerState> = if (userIsHome) bundle.homePlayers else bundle.awayPlayers
    private fun oppPlayers(): MutableList<LivePlayerState> = if (userIsHome) bundle.awayPlayers else bundle.homePlayers
    private fun userClubName(): String = if (userIsHome) bundle.homeClubName else bundle.awayClubName
    private fun oppClubName(): String = if (userIsHome) bundle.awayClubName else bundle.homeClubName
    private fun userPreset() = if (userIsHome) bundle.homePreset else bundle.awayPreset
    private fun userClubIdResolved(): Int = if (userIsHome) bundle.homeClubId else bundle.awayClubId
    private fun oppClubIdResolved(): Int = if (userIsHome) bundle.awayClubId else bundle.homeClubId

    private var nativeSession: NativeMatchSession? = null
    private var usingNativeEngine: Boolean = false
    private var activeCheckpointUiPath: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var simLoopRunnable: Runnable? = null

    private var phase: MatchPhase = MatchPhase.PRE_MATCH
    private var isPaused: Boolean = true
    private var homeGoals: Int = 0
    private var awayGoals: Int = 0
    private var wentToShootout: Boolean = false
    private var shootoutHomeGoals: Int = 0
    private var shootoutAwayGoals: Int = 0
    private var currentNativePeriod: Int = 1
    private val inMatchInjuryKinds = mutableMapOf<Int, String>()
    private var currentMinuteLabel: String = "0'"
    private var fallbackMinute: Int = 0
    private var fallbackSeq: Int = 1
    private var fallbackRng: Random = Random(1L)
    private var currentInstructions: CmTeamInstructions = CmTeamInstructions()
    private var subsUsed: Int = 0
    private var subWindowsUsed: Int = 0
    private var nativeStepCount: Int = 0
    private var nativeStepTotalMs: Long = 0L
    private var nativeStepMaxMs: Long = 0L
    private var reportSaved: Boolean = false
    private var playerNameByEngineId: Map<String, String> = emptyMap()
    private val unresolvedPlayerIdsLogged = mutableSetOf<String>()
    private var lastLoggedHeartbeatBucket: Int = 0
    private var totalResolvedEvents: Int = 0

    private val homeStats = LiveTeamStats()
    private val awayStats = LiveTeamStats()
    private val timelineEvents = mutableListOf<LiveTimelineEvent>()
    private val commentaryFeed = mutableListOf<RenderedCommentary>()

    private var activeTabIndex = 0
    private var ratingTeamIsHome = true
    private var pickedPlayer: PickedSubPlayer? = null

    private lateinit var scoreboardCard: TextView
    private lateinit var primaryControlBtn: Button
    private lateinit var moreOptionsBtn: Button
    private lateinit var commentaryRecycler: RecyclerView
    private lateinit var commentaryAdapter: CommentaryAdapter
    private lateinit var overviewMetaCard: TextView
    private lateinit var overviewEventsContainer: LinearLayout
    private lateinit var statsContainer: LinearLayout
    private lateinit var ratingsTeamToggleBtn: Button
    private lateinit var ratingsContainer: LinearLayout
    private lateinit var subPickingBanner: Button
    private lateinit var subStatusCard: TextView
    private lateinit var subBenchContainer: LinearLayout
    private lateinit var subPitchContainer: LinearLayout

    private val tabContainers = mutableListOf<View>()
    private val tabButtons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsStore = SettingsStore(this)
        val matchCfg = settingsStore.loadMatch()
        if (matchCfg.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        squadTier = intent.getStringExtra(EXTRA_SQUAD_TIER) ?: CareerWorldDb.TIER_FIRST
        replayMode = intent.getBooleanExtra(EXTRA_REPLAY_MODE, false)
        spectatorMode = intent.getBooleanExtra(EXTRA_SPECTATOR_MODE, false)
        competitionType = intent.getStringExtra(EXTRA_COMPETITION_TYPE) ?: ""
        competitionId = intent.getStringExtra(EXTRA_COMPETITION_ID) ?: ""
        intlFixtureId = intent.getStringExtra(EXTRA_INTL_FIXTURE_ID) ?: ""
        fixtureId = intent.getStringExtra(EXTRA_FIXTURE_ID) ?: ""

        val replaySnap = if (replayMode && careerId.isNotBlank() && fixtureId.isNotBlank()) {
            runCatching { CareerWorldDb.getMatchSnapshot(this, careerId, fixtureId) }.getOrNull()
        } else {
            null
        }
        if (replaySnap != null && replaySnap.squadTier.isNotBlank()) {
            squadTier = replaySnap.squadTier
        }
        val homeId = replaySnap?.homeClubId ?: intent.getIntExtra(EXTRA_HOME_CLUB_ID, 6049)
        val homeName = replaySnap?.homeName?.takeIf { it.isNotBlank() } ?: intent.getStringExtra(EXTRA_HOME_CLUB_NAME) ?: "Đội của bạn"
        val awayId = replaySnap?.awayClubId ?: intent.getIntExtra(EXTRA_AWAY_CLUB_ID, 6050)
        val awayName = replaySnap?.awayName?.takeIf { it.isNotBlank() } ?: intent.getStringExtra(EXTRA_AWAY_CLUB_NAME) ?: "Đội khách"
        val passedUserClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        userClubId = if (passedUserClubId > 0) passedUserClubId else homeId
        userIsHome = when {
            isObserverMode -> true
            passedUserClubId > 0 && passedUserClubId == awayId && passedUserClubId != homeId -> false
            else -> true
        }

        commentaryRepo = MatchCommentaryRepository(this)
        director = MatchCommentaryDirector(this, settingsStore, this)
        val homePresetExtra = replaySnap?.homePreset?.takeIf { it.isNotBlank() } ?: intent.getStringExtra(EXTRA_HOME_PRESET)
        val awayPresetExtra = replaySnap?.awayPreset?.takeIf { it.isNotBlank() } ?: intent.getStringExtra(EXTRA_AWAY_PRESET)
        val homeFlagsExtra = replaySnap?.homeFlags?.takeIf { it >= 0L } ?: intent.getLongExtra(EXTRA_HOME_FLAGS, -1L)
        val awayFlagsExtra = replaySnap?.awayFlags?.takeIf { it >= 0L } ?: intent.getLongExtra(EXTRA_AWAY_FLAGS, -1L)
        val knockoutExtra = replaySnap?.knockout ?: intent.getBooleanExtra(EXTRA_KNOCKOUT, false)
        val savedSeed = savedInstanceState?.getLong(STATE_MATCH_SEED, -1L)?.takeIf { it > 0L }
        val fixedSeedExtra = replaySnap?.matchSeed?.takeIf { it > 0L }
            ?: intent.getLongExtra(EXTRA_FIXED_SEED, -1L).let { if (it > 0L) it else null }
            ?: savedSeed
        val homePlayerIdsExtra = replaySnap?.homePlayerIds?.takeIf { it.isNotEmpty() }
            ?: intent.getIntArrayExtra(EXTRA_HOME_PLAYER_IDS)?.toList()?.takeIf { it.isNotEmpty() }
        val awayPlayerIdsExtra = replaySnap?.awayPlayerIds?.takeIf { it.isNotEmpty() }
            ?: intent.getIntArrayExtra(EXTRA_AWAY_PLAYER_IDS)?.toList()?.takeIf { it.isNotEmpty() }
        val competitionLabelExtra = replaySnap?.competitionLabel?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra(EXTRA_COMPETITION_LABEL)
        val prepStartMs = android.os.SystemClock.elapsedRealtime()
        try {
            bundle = MatchInputBuilder.prepareMatch(
                context = this,
                careerId = careerId,
                homeClubId = homeId,
                homeClubName = homeName,
                awayClubId = awayId,
                awayClubName = awayName,
                homePresetOverride = homePresetExtra,
                awayPresetOverride = awayPresetExtra,
                homeInstructionsOverride = if (homeFlagsExtra >= 0L) CmTeamInstructions.fromTeamFlags(homeFlagsExtra) else null,
                awayInstructionsOverride = if (awayFlagsExtra >= 0L) CmTeamInstructions.fromTeamFlags(awayFlagsExtra) else null,
                knockoutRules = knockoutExtra,
                fixedSeed = fixedSeedExtra,
                squadTier = squadTier,
                aiHomeManager = isObserverMode || !userIsHome,
                aiAwayManager = isObserverMode || userIsHome,
                customHomePlayerIds = homePlayerIdsExtra,
                customAwayPlayerIds = awayPlayerIdsExtra,
                competitionContextLabel = competitionLabelExtra
            )
        } catch (t: Throwable) {
            AppLogger.e("LIVE_MATCH", "prepareMatch failed for $homeName($homeId) vs $awayName($awayId)", t)
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.live_match_title))
                .setMessage("Không thể khởi tạo trận đấu: ${t.javaClass.simpleName}: ${t.message ?: "Lỗi không xác định"}")
                .setPositiveButton(getString(R.string.ng_close)) { _, _ -> finish() }
                .setCancelable(false)
                .show()
            return
        }
        val prepMs = android.os.SystemClock.elapsedRealtime() - prepStartMs
        AppLogger.metric("LIVE_MATCH", "prepare_match", "${prepMs}ms matchId=${bundle.matchId} seed=${bundle.seed} home=${bundle.homeClubName} away=${bundle.awayClubName}")
        playerNameByEngineId = (bundle.homePlayers + bundle.awayPlayers)
            .associate { it.enginePlayerId to it.displayName }
        currentInstructions = if (userIsHome) bundle.homeInstructions else bundle.awayInstructions
        ratingTeamIsHome = userIsHome
        fallbackRng = Random(bundle.seed)

        var restoredFromCheckpoint = false
        val savedCheckpointPath = savedInstanceState?.getString(STATE_CHECKPOINT_UI_PATH)
        if (!savedCheckpointPath.isNullOrBlank()) {
            val loaded = LiveMatchCheckpointStore.load(savedCheckpointPath)
            if (loaded != null) {
                val (snap, rustCkptJson) = loaded
                activeCheckpointUiPath = savedCheckpointPath
                restoreUiSnapshot(snap)
                if (!rustCkptJson.isNullOrBlank() && NativeMatchBridge.isAvailable()) {
                    val importRes = runCatching { NativeMatchSession.fromCheckpoint(rustCkptJson) }
                    nativeSession = importRes.getOrNull()
                    usingNativeEngine = nativeSession?.isOpen == true
                    if (usingNativeEngine) {
                        AppLogger.i("LIVE_MATCH", "Restored native session from checkpoint handle=${nativeSession?.handle ?: 0L} min=$currentMinuteLabel score=$homeGoals-$awayGoals")
                    } else {
                        AppLogger.w("LIVE_MATCH", "Native checkpoint import failed; continuing with fallback engine")
                    }
                } else {
                    usingNativeEngine = false
                }
                restoredFromCheckpoint = true
            }
        }

        if (!restoredFromCheckpoint) {
            if (NativeMatchBridge.isAvailable()) {
                val createRes = runCatching { NativeMatchSession.create(bundle.matchInputJson) }
                nativeSession = createRes.getOrNull()
                usingNativeEngine = nativeSession?.isOpen == true
                if (createRes.isFailure) {
                    AppLogger.e("LIVE_MATCH", "nativeCreateSession threw exception", createRes.exceptionOrNull())
                } else {
                    AppLogger.i("LIVE_MATCH", "nativeCreateSession handle=${nativeSession?.handle ?: 0L} usingNative=$usingNativeEngine")
                }
            } else {
                AppLogger.w("LIVE_MATCH", "NativeMatchBridge unavailable; using Kotlin fallback")
            }
        }

        buildUi()
        if (restoredFromCheckpoint) {
            updateControlButtonLabel()
            commentaryAdapter.notifyDataSetChanged()
        }
        refreshScoreboard()
        refreshOverviewTab()
        refreshStatsTab()
        refreshRatingsTab()
        refreshSubstitutionTab()
        selectTab(activeTabIndex.coerceIn(0, tabContainers.lastIndex.coerceAtLeast(0)), announce = false)
        if (restoredFromCheckpoint) {
            TalkBackHelpers.announce(
                scoreboardCard,
                getString(R.string.live_match_restored, currentMinuteLabel, homeGoals, awayGoals)
            )
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                confirmLeaveMatch()
            }
        })
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@LiveMatchActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        scoreboardCard = TalkBackHelpers.makeInfoCard(this, getString(R.string.live_match_title), "")
        TalkBackHelpers.setPoliteLiveRegion(scoreboardCard)
        root.addView(scoreboardCard)

        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    TalkBackHelpers.dp(this@LiveMatchActivity, 8),
                    TalkBackHelpers.dp(this@LiveMatchActivity, 4),
                    TalkBackHelpers.dp(this@LiveMatchActivity, 8),
                    TalkBackHelpers.dp(this@LiveMatchActivity, 4)
                )
            }
        }

        primaryControlBtn = TalkBackHelpers.makeActionButton(
            this,
            getString(R.string.live_btn_kickoff),
            R.color.bg_button_primary
        ) {
            handlePrimaryControlClick()
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                setMargins(TalkBackHelpers.dp(this@LiveMatchActivity, 4), 0, TalkBackHelpers.dp(this@LiveMatchActivity, 4), 0)
            }
        }

        moreOptionsBtn = TalkBackHelpers.makeActionButton(
            this,
            getString(R.string.player_more_options),
            R.color.bg_button
        ) {
            openMoreOptionsDialog()
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(TalkBackHelpers.dp(this@LiveMatchActivity, 4), 0, TalkBackHelpers.dp(this@LiveMatchActivity, 4), 0)
            }
        }

        controlsRow.addView(primaryControlBtn)
        controlsRow.addView(moreOptionsBtn)
        root.addView(controlsRow)

        val contentHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val commTab = buildCommentaryTab()
        val overTab = buildOverviewTab()
        val statsTab = buildStatsTab()
        val ratingsTab = buildRatingsTab()
        val subTab = buildSubstitutionTab()

        tabContainers.addAll(listOf(commTab, overTab, statsTab, ratingsTab, subTab))
        tabContainers.forEach { contentHost.addView(it) }
        root.addView(contentHost)

        val divider = View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@LiveMatchActivity, R.color.divider))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                TalkBackHelpers.dp(this@LiveMatchActivity, 1)
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(divider)
        root.addView(buildBottomTabBar())

        setContentView(root)
    }

    private fun buildCommentaryTab(): View {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        wrapper.addView(TalkBackHelpers.makeHeading(this, getString(R.string.live_tab_commentary), 18f))
        commentaryAdapter = CommentaryAdapter(commentaryFeed)
        commentaryRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@LiveMatchActivity)
            adapter = commentaryAdapter
            itemAnimator = null
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        wrapper.addView(commentaryRecycler)
        return wrapper
    }

    private fun buildOverviewTab(): View {
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TalkBackHelpers.makeHeading(this, getString(R.string.live_tab_overview), 18f))
        overviewMetaCard = TalkBackHelpers.makeInfoCard(this, "Thông tin trận đấu", "")
        box.addView(overviewMetaCard)
        box.addView(TalkBackHelpers.makeHeading(this, "Diễn biến chính", 17f))
        overviewEventsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(overviewEventsContainer)
        scroll.addView(box)
        return scroll
    }

    private fun buildStatsTab(): View {
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TalkBackHelpers.makeHeading(this, getString(R.string.live_tab_stats), 18f))
        statsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(statsContainer)
        scroll.addView(box)
        return scroll
    }

    private fun buildRatingsTab(): View {
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TalkBackHelpers.makeHeading(this, getString(R.string.live_tab_ratings), 18f))
        ratingsTeamToggleBtn = TalkBackHelpers.makeActionButton(
            this,
            "Đang xem: ${bundle.homeClubName} (Nhấn để đổi đội)",
            R.color.bg_button
        ) {
            ratingTeamIsHome = !ratingTeamIsHome
            refreshRatingsTab()
            val teamName = if (ratingTeamIsHome) bundle.homeClubName else bundle.awayClubName
            TalkBackHelpers.announce(ratingsTeamToggleBtn, "Đang xem điểm và thể lực của $teamName")
        }
        box.addView(ratingsTeamToggleBtn)
        ratingsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(ratingsContainer)
        scroll.addView(box)
        return scroll
    }

    private fun buildSubstitutionTab(): View {
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TalkBackHelpers.makeHeading(this, getString(R.string.live_tab_subs), 18f))

        subPickingBanner = TalkBackHelpers.makeActionButton(
            this,
            "",
            R.color.bg_button_primary
        ) {
            pickedPlayer = null
            refreshSubstitutionTab()
            TalkBackHelpers.announce(subStatusCard, getString(R.string.tactics_pick_cancelled))
        }.apply {
            visibility = View.GONE
        }
        box.addView(subPickingBanner)

        subStatusCard = TalkBackHelpers.makeInfoCard(this, getString(R.string.live_sub_status_title), "")
        TalkBackHelpers.setPoliteLiveRegion(subStatusCard)
        box.addView(subStatusCard)

        box.addView(
            TalkBackHelpers.makeActionButton(
                this,
                getString(R.string.live_tactics_button),
                R.color.bg_button
            ) {
                openLiveTacticsDialog()
            }
        )

        box.addView(TalkBackHelpers.makeHeading(this, "Cầu thủ dự bị (Nhấn để chọn thay vào)", 17f))
        subBenchContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(subBenchContainer)

        box.addView(TalkBackHelpers.makeHeading(this, "Đội hình đang thi đấu (Nhấn vào vị trí để thay hoặc đổi chỗ)", 17f))
        subPitchContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(subPitchContainer)

        scroll.addView(box)
        return scroll
    }

    private fun buildBottomTabBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(this@LiveMatchActivity, R.color.bg_surface))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val labels = listOf(
            getString(R.string.live_tab_commentary),
            getString(R.string.live_tab_overview),
            getString(R.string.live_tab_stats),
            getString(R.string.live_tab_ratings),
            getString(R.string.live_tab_subs)
        )
        labels.forEachIndexed { index, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 12f
                gravity = Gravity.CENTER
                minHeight = TalkBackHelpers.dp(this@LiveMatchActivity, 54)
                setPadding(
                    TalkBackHelpers.dp(this@LiveMatchActivity, 3),
                    TalkBackHelpers.dp(this@LiveMatchActivity, 6),
                    TalkBackHelpers.dp(this@LiveMatchActivity, 3),
                    TalkBackHelpers.dp(this@LiveMatchActivity, 6)
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { selectTab(index, announce = true) }
            }
            if (isObserverMode && index == 4) {
                btn.visibility = View.GONE
            }
            tabButtons.add(btn)
            bar.addView(btn)
        }
        return bar
    }

    private fun selectTab(index: Int, announce: Boolean) {
        activeTabIndex = index
        val labels = listOf(
            getString(R.string.live_tab_commentary),
            getString(R.string.live_tab_overview),
            getString(R.string.live_tab_stats),
            getString(R.string.live_tab_ratings),
            getString(R.string.live_tab_subs)
        )
        tabContainers.forEachIndexed { i, v ->
            v.visibility = if (i == index) View.VISIBLE else View.GONE
        }
        tabButtons.forEachIndexed { i, btn ->
            val selected = i == index
            btn.isSelected = selected
            btn.setBackgroundColor(
                ContextCompat.getColor(this, if (selected) R.color.bg_button_primary else R.color.bg_surface)
            )
            btn.setTextColor(
                ContextCompat.getColor(this, if (selected) R.color.text_primary else R.color.text_secondary)
            )
            btn.contentDescription = "${labels[i]}, Tab ${i + 1} trên ${labels.size}"
            ViewCompat.setStateDescription(btn, if (selected) "Đang chọn" else "Chưa chọn")
        }
        when (index) {
            1 -> refreshOverviewTab()
            2 -> refreshStatsTab()
            3 -> refreshRatingsTab()
            4 -> refreshSubstitutionTab()
        }
        if (announce) {
            TalkBackHelpers.announce(scoreboardCard, "Đã chuyển sang ${labels[index]}")
        }
    }

    private fun handlePrimaryControlClick() {
        when (phase) {
            MatchPhase.PRE_MATCH -> {
                phase = MatchPhase.FIRST_HALF
                isPaused = false
                director.setMatchActive(true)
                director.resume()
                AppLogger.event(
                    "LIVE_MATCH",
                    "kickoff",
                    "home" to bundle.homeClubName,
                    "away" to bundle.awayClubName,
                    "native" to usingNativeEngine,
                    "level" to settingsStore.loadMatch().commentaryLevel.name,
                    "players" to playerNameByEngineId.size
                )
                appendManualCommentary("0'", "Trọng tài ${bundle.refereeName} thổi còi bắt đầu hiệp 1 trận đấu giữa ${bundle.homeClubName} và ${bundle.awayClubName}!", "whistle", true)
                updateControlButtonLabel()
                scheduleNextSimulationStep(250L)
            }
            MatchPhase.HALF_TIME -> {
                if (usingNativeEngine) {
                    nativeSession?.startNextPeriod()
                }
                phase = MatchPhase.SECOND_HALF
                isPaused = false
                director.setMatchActive(true)
                director.resume()
                AppLogger.event("LIVE_MATCH", "second_half", "score" to "$homeGoals-$awayGoals")
                appendManualCommentary("46'", "Hiệp 2 bắt đầu! Tỷ số hiện tại là ${bundle.homeClubName} $homeGoals - $awayGoals ${bundle.awayClubName}.", "whistle", true)
                updateControlButtonLabel()
                scheduleNextSimulationStep(250L)
            }
            MatchPhase.EXTRA_TIME_BREAK -> {
                if (usingNativeEngine) {
                    nativeSession?.startNextPeriod()
                }
                phase = when {
                    currentNativePeriod <= 2 -> MatchPhase.EXTRA_TIME_FIRST
                    currentNativePeriod == 3 -> MatchPhase.EXTRA_TIME_SECOND
                    else -> MatchPhase.PENALTY_SHOOTOUT
                }
                isPaused = false
                director.setMatchActive(true)
                director.resume()
                val resumeMsg = when (phase) {
                    MatchPhase.EXTRA_TIME_FIRST -> "Hiệp phụ thứ nhất bắt đầu! Tỷ số đang là ${bundle.homeClubName} $homeGoals - $awayGoals ${bundle.awayClubName}."
                    MatchPhase.EXTRA_TIME_SECOND -> "Hiệp phụ thứ hai bắt đầu! Tỷ số đang là ${bundle.homeClubName} $homeGoals - $awayGoals ${bundle.awayClubName}."
                    else -> "Loạt sút luân lưu cân não chuẩn bị bắt đầu!"
                }
                val minLbl = when (phase) {
                    MatchPhase.EXTRA_TIME_FIRST -> "91'"
                    MatchPhase.EXTRA_TIME_SECOND -> "106'"
                    else -> "PEN"
                }
                appendManualCommentary(minLbl, resumeMsg, "whistle", true)
                updateControlButtonLabel()
                scheduleNextSimulationStep(250L)
            }
            MatchPhase.FULL_TIME -> {
                saveReportIfNeeded()
                finish()
            }
            MatchPhase.FIRST_HALF, MatchPhase.SECOND_HALF, MatchPhase.EXTRA_TIME_FIRST, MatchPhase.EXTRA_TIME_SECOND, MatchPhase.PENALTY_SHOOTOUT -> {
                if (isPaused) {
                    isPaused = false
                    director.resume()
                    AppLogger.event("LIVE_MATCH", "resume", "min" to currentMinuteLabel, "score" to "$homeGoals-$awayGoals")
                    TalkBackHelpers.announce(primaryControlBtn, "Đã tiếp tục trận đấu")
                    scheduleNextSimulationStep(200L)
                } else {
                    isPaused = true
                    cancelSimulationStep()
                    director.pause()
                    AppLogger.event("LIVE_MATCH", "pause", "min" to currentMinuteLabel, "score" to "$homeGoals-$awayGoals")
                    TalkBackHelpers.announce(primaryControlBtn, "Đã tạm dừng trận đấu")
                }
                updateControlButtonLabel()
            }
        }
    }

    private fun updateControlButtonLabel() {
        val label = when (phase) {
            MatchPhase.PRE_MATCH -> getString(R.string.live_btn_kickoff)
            MatchPhase.HALF_TIME -> getString(R.string.live_btn_second_half)
            MatchPhase.EXTRA_TIME_BREAK -> when {
                currentNativePeriod <= 2 -> "Bắt đầu Hiệp phụ 1"
                currentNativePeriod == 3 -> "Bắt đầu Hiệp phụ 2"
                else -> "Bắt đầu Luân lưu"
            }
            MatchPhase.FULL_TIME -> getString(R.string.live_btn_finish)
            MatchPhase.FIRST_HALF, MatchPhase.SECOND_HALF, MatchPhase.EXTRA_TIME_FIRST, MatchPhase.EXTRA_TIME_SECOND, MatchPhase.PENALTY_SHOOTOUT -> {
                if (isPaused) getString(R.string.live_btn_resume) else getString(R.string.live_btn_pause)
            }
        }
        primaryControlBtn.text = label
        primaryControlBtn.contentDescription = label
    }

    private fun scheduleNextSimulationStep(delayMs: Long) {
        cancelSimulationStep()
        if (isPaused || phase == MatchPhase.PRE_MATCH || phase == MatchPhase.HALF_TIME || phase == MatchPhase.FULL_TIME) {
            return
        }
        val r = Runnable { runSimulationStep() }
        simLoopRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun cancelSimulationStep() {
        simLoopRunnable?.let { mainHandler.removeCallbacks(it) }
        simLoopRunnable = null
    }

    private fun runSimulationStep() {
        if (isPaused || phase == MatchPhase.FULL_TIME || phase == MatchPhase.HALF_TIME) return
        if (director.pendingCount() >= 3) {
            scheduleNextSimulationStep(450L)
            return
        }

        if (usingNativeEngine && nativeSession?.isOpen == true) {
            val stepStart = android.os.SystemClock.elapsedRealtime()
            val raw = runCatching { nativeSession?.advance(18) }.onFailure { AppLogger.e("LIVE_MATCH", "nativeAdvanceSession failed", it) }.getOrNull()
            val stepDt = android.os.SystemClock.elapsedRealtime() - stepStart
            nativeStepCount++
            nativeStepTotalMs += stepDt
            if (stepDt > nativeStepMaxMs) nativeStepMaxMs = stepDt
            if (raw != null) {
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                if (obj?.optBoolean("ok", false) == true) {
                    handleNativeStepResult(obj)
                    return
                }
            }
            usingNativeEngine = false
        }

        runFallbackStep()
    }

    private fun handleNativeStepResult(obj: JSONObject) {
        val finalHomeGoals = obj.optInt("homeGoals", homeGoals)
        val finalAwayGoals = obj.optInt("awayGoals", awayGoals)
        val period = obj.optInt("period", currentNativePeriod)
        currentNativePeriod = period
        val gameSec = obj.optInt("gameSecond", 0)
        val pElapsed = obj.optInt("periodElapsedSecond", 0)
        if (gameSec > 0) currentGameMinute = (gameSec / 60).coerceAtLeast(1)
        currentMinuteLabel = if (period == 5) "Luân lưu" else formatMinute(period, gameSec, pElapsed)

        val newEventsArr = obj.optJSONArray("newEvents") ?: JSONArray()
        val renderedBatch = mutableListOf<RenderedCommentary>()
        val level = settingsStore.loadMatch().commentaryLevel

        for (i in 0 until newEventsArr.length()) {
            val evObj = newEventsArr.optJSONObject(i) ?: continue
            val rawPayload = MatchEventPayload.fromJson(evObj)
            val payload = resolveEventNames(rawPayload)
            totalResolvedEvents++
            if (payload.kind == "GOAL") {
                if (payload.side.equals("HOME", true)) homeGoals++ else awayGoals++
            } else if (payload.kind == "OWN_GOAL") {
                if (payload.side.equals("HOME", true)) awayGoals++ else homeGoals++
            }
            applyEventToStatsAndPlayers(payload, rawPayload.actor, rawPayload.target)
            logNotableEvent(payload)
            if (commentaryRepo.shouldInclude(payload, level)) {
                commentaryRepo.render(payload, buildMatchContext())?.let { renderedBatch.add(it) }
            }
        }
        homeGoals = finalHomeGoals
        awayGoals = finalAwayGoals
        syncRostersFromNativeStep(obj)
        logHeartbeatIfDue(gameSec)

        if (renderedBatch.isNotEmpty()) {
            director.enqueue(renderedBatch)
        }

        decayFitnessStep()
        refreshScoreboard()
        if (activeTabIndex == 1) refreshOverviewTab()
        if (activeTabIndex == 2) refreshStatsTab()
        if (activeTabIndex == 3) refreshRatingsTab()
        if (activeTabIndex == 4) refreshSubstitutionTab()

        val stage = obj.optString("stage", "IN_HALF")
        val isFullTime = obj.optBoolean("isFullTime", false)
        when {
            isFullTime || stage == "FULL_TIME" -> enterFullTime()
            stage == "HALF_TIME_BREAK" -> enterHalfTime()
            stage == "EXTRA_TIME_BREAK" -> enterExtraTimeBreak()
            else -> scheduleNextSimulationStep(if (renderedBatch.isEmpty()) 260L else 520L)
        }
    }

    private fun syncRostersFromNativeStep(obj: JSONObject) {
        val userKey = if (userIsHome) "homeRoster" else "awayRoster"
        val oppKey = if (userIsHome) "awayRoster" else "homeRoster"
        obj.optJSONObject(userKey)?.let { ur ->
            subsUsed = ur.optInt("substitutionsUsed", subsUsed)
            subWindowsUsed = ur.optInt("substitutionWindowsUsed", subWindowsUsed)
            reconcileTeamRoster(ur, userPlayers(), userClubName(), userSideStr(), logTimeline = false)
        }
        obj.optJSONObject(oppKey)?.let { or ->
            val oppSide = if (userIsHome) "AWAY" else "HOME"
            reconcileTeamRoster(or, oppPlayers(), oppClubName(), oppSide, logTimeline = true)
        }
    }

    private fun reconcileTeamRoster(
        rosterObj: JSONObject,
        players: MutableList<LivePlayerState>,
        clubName: String,
        sideCode: String,
        logTimeline: Boolean
    ) {
        val onPitchArr = rosterObj.optJSONArray("onPitchPlayerIds") ?: return
        if (onPitchArr.length() == 0) return
        val onPitchIds = HashSet<String>(onPitchArr.length())
        for (i in 0 until onPitchArr.length()) {
            val id = onPitchArr.optString(i, "").trim()
            if (id.isNotEmpty()) onPitchIds.add(id)
        }
        if (onPitchIds.isEmpty()) return
        val minuteNow = currentGameMinute.coerceAtLeast(1)
        val subbedOut = mutableListOf<LivePlayerState>()
        for (p in players) {
            if (p.onPitch && !p.sentOff && p.enginePlayerId !in onPitchIds) {
                p.onPitch = false
                p.subbedOff = true
                if (p.exitedMinute < 0) p.exitedMinute = minuteNow
                subbedOut.add(p)
            }
        }
        var outIdx = 0
        for (p in players) {
            if (!p.onPitch && !p.subbedOff && p.enginePlayerId in onPitchIds) {
                val replaced = subbedOut.getOrNull(outIdx++)
                p.onPitch = true
                if (p.enteredMinute < 0) p.enteredMinute = minuteNow
                if (replaced != null && replaced.slotIndex >= 0) {
                    p.slotIndex = replaced.slotIndex
                    replaced.slotIndex = -2
                }
                if (logTimeline) {
                    val outPart = if (replaced != null) " thay cho ${replaced.displayName}" else ""
                    val summary = "$currentMinuteLabel — Thay người ($clubName): ${p.displayName} vào sân$outPart"
                    timelineEvents.add(LiveTimelineEvent(currentMinuteLabel, sideCode, "SUBSTITUTION", summary))
                }
            }
        }
    }

    private fun enterExtraTimeBreak() {
        phase = MatchPhase.EXTRA_TIME_BREAK
        isPaused = true
        cancelSimulationStep()
        director.setMatchActive(false)
        updateControlButtonLabel()
        refreshScoreboard()
        val msg = when {
            currentNativePeriod <= 2 -> "Hết 90 phút chính thức! Tỷ số hòa $homeGoals - $awayGoals. Hai đội sẽ bước vào hiệp phụ. Nhấn Bắt đầu Hiệp phụ 1 khi sẵn sàng."
            currentNativePeriod == 3 -> "Hết hiệp phụ thứ nhất! Tỷ số hiện tại: ${bundle.homeClubName} $homeGoals - $awayGoals ${bundle.awayClubName}. Nhấn Bắt đầu Hiệp phụ 2."
            else -> "Hết 120 phút! Hai đội hòa $homeGoals - $awayGoals và sẽ phân định thắng thua trên chấm luân lưu 11m. Nhấn Bắt đầu Luân lưu."
        }
        appendManualCommentary("ET", msg, "whistle", true)
        TalkBackHelpers.announce(scoreboardCard, msg)
    }

    private fun runFallbackStep() {
        fallbackMinute++
        val period = if (phase == MatchPhase.FIRST_HALF) 1 else 2
        currentMinuteLabel = "${fallbackMinute}'"

        val events = MatchInputBuilder.buildFallbackEventsForMinute(
            minute = fallbackMinute,
            period = period,
            seqStart = fallbackSeq,
            homePlayers = bundle.homePlayers,
            awayPlayers = bundle.awayPlayers,
            rng = fallbackRng
        )
        fallbackSeq += events.size + 1

        val renderedBatch = mutableListOf<RenderedCommentary>()
        val level = settingsStore.loadMatch().commentaryLevel
        for (ev in events) {
            if (ev.kind == "GOAL") {
                if (ev.side.equals("HOME", true)) homeGoals++ else awayGoals++
            }
            applyEventToStatsAndPlayers(ev)
            if (commentaryRepo.shouldInclude(ev, level)) {
                commentaryRepo.render(ev, buildMatchContext())?.let { renderedBatch.add(it) }
            }
        }
        if (renderedBatch.isNotEmpty()) {
            director.enqueue(renderedBatch)
        }

        decayFitnessStep()
        refreshScoreboard()
        if (activeTabIndex == 1) refreshOverviewTab()
        if (activeTabIndex == 2) refreshStatsTab()
        if (activeTabIndex == 3) refreshRatingsTab()
        if (activeTabIndex == 4) refreshSubstitutionTab()

        currentGameMinute = fallbackMinute
        if (phase == MatchPhase.FIRST_HALF && fallbackMinute >= 45) {
            enterHalfTime()
        } else if (phase == MatchPhase.SECOND_HALF && fallbackMinute >= 90) {
            enterFullTime()
        } else if (phase == MatchPhase.EXTRA_TIME_FIRST && fallbackMinute >= 105) {
            enterExtraTimeBreak()
        } else if (phase == MatchPhase.EXTRA_TIME_SECOND && fallbackMinute >= 120) {
            enterFullTime()
        } else {
            scheduleNextSimulationStep(if (renderedBatch.isEmpty()) 280L else 550L)
        }
    }

    private fun enterHalfTime() {
        phase = MatchPhase.HALF_TIME
        isPaused = true
        cancelSimulationStep()
        director.setMatchActive(false)
        val avgStep = if (nativeStepCount > 0) nativeStepTotalMs / nativeStepCount else 0L
        AppLogger.event(
            "LIVE_MATCH",
            "half_time",
            "score" to "$homeGoals-$awayGoals",
            "shots" to "${homeStats.shots}-${awayStats.shots}",
            "steps" to nativeStepCount,
            "avgStepMs" to avgStep,
            "audio" to director.telemetrySummary()
        )
        updateControlButtonLabel()
        refreshScoreboard()
        val msg = "Hết hiệp 1! Tỷ số: ${bundle.homeClubName} $homeGoals - $awayGoals ${bundle.awayClubName}. Bạn có thể vào tab Thay người để điều chỉnh hoặc nhấn Bắt đầu hiệp 2."
        appendManualCommentary("HT", msg, "whistle", true)
        TalkBackHelpers.announce(scoreboardCard, msg)
    }

    private fun enterFullTime() {
        phase = MatchPhase.FULL_TIME
        director.setMatchActive(false)
        AppLogger.metric(
            "LIVE_MATCH",
            "full_time",
            "${bundle.homeClubName} $homeGoals-$awayGoals ${bundle.awayClubName} | native=$usingNativeEngine | steps=$nativeStepCount avgStepMs=${if (nativeStepCount > 0) nativeStepTotalMs / nativeStepCount else 0} maxStepMs=$nativeStepMaxMs | shots=${homeStats.shots}-${awayStats.shots} | onTarget=${homeStats.shotsOnTarget}-${awayStats.shotsOnTarget} | poss=${homeStats.possessionPctOverride?.toInt() ?: (homeStats.possessionTicks * 100 / (homeStats.possessionTicks + awayStats.possessionTicks).coerceAtLeast(1))}% | events=${timelineEvents.size} | rawEvents=$totalResolvedEvents | feed=${commentaryFeed.size} | ${director.telemetrySummary()}"
        )
        isPaused = true
        cancelSimulationStep()
        if (usingNativeEngine && nativeSession?.isOpen == true) {
            val finRaw = nativeSession?.finish()
            if (finRaw != null) {
                applyFinalNativeSummary(finRaw)
            }
        }
        updateControlButtonLabel()
        refreshScoreboard()
        refreshOverviewTab()
        refreshStatsTab()
        refreshRatingsTab()
        saveReportIfNeeded()
        val penSuffix = if (wentToShootout) " (Luân lưu: $shootoutHomeGoals - $shootoutAwayGoals)" else ""
        val msg = "Hết giờ! Kết quả chung cuộc: ${bundle.homeClubName} $homeGoals - $awayGoals ${bundle.awayClubName}$penSuffix."
        appendManualCommentary("FT", msg, "whistle", true)
        TalkBackHelpers.announce(scoreboardCard, msg)
    }

    private fun applyFinalNativeSummary(rawJson: String) {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val summary = root.optJSONObject("summary") ?: return
        summary.optJSONObject("home")?.let { h ->
            homeGoals = h.optInt("goals", homeGoals)
            homeStats.shots = h.optInt("shots", homeStats.shots)
            homeStats.shotsOnTarget = h.optInt("shotsOnTarget", homeStats.shotsOnTarget)
            homeStats.shotsOffTarget = h.optInt("shotsOffTarget", homeStats.shotsOffTarget)
            homeStats.shotsBlocked = h.optInt("shotsBlocked", homeStats.shotsBlocked)
            homeStats.saves = h.optInt("saves", homeStats.saves)
            homeStats.corners = h.optInt("corners", homeStats.corners)
            homeStats.fouls = h.optInt("fouls", homeStats.fouls)
            homeStats.offsides = h.optInt("offsides", homeStats.offsides)
            homeStats.yellowCards = h.optInt("yellowCards", homeStats.yellowCards)
            homeStats.redCards = h.optInt("redCards", homeStats.redCards)
            homeStats.passesAttempted = h.optInt("passesAttempted", homeStats.passesAttempted)
            homeStats.passesCompleted = h.optInt("passesCompleted", homeStats.passesCompleted)
            homeStats.possessionPctOverride = h.optDouble("possessionPct", 50.0)
            homeStats.xg = h.optDouble("xg", homeStats.xg)
        }
        summary.optJSONObject("away")?.let { a ->
            awayGoals = a.optInt("goals", awayGoals)
            awayStats.shots = a.optInt("shots", awayStats.shots)
            awayStats.shotsOnTarget = a.optInt("shotsOnTarget", awayStats.shotsOnTarget)
            awayStats.shotsOffTarget = a.optInt("shotsOffTarget", awayStats.shotsOffTarget)
            awayStats.shotsBlocked = a.optInt("shotsBlocked", awayStats.shotsBlocked)
            awayStats.saves = a.optInt("saves", awayStats.saves)
            awayStats.corners = a.optInt("corners", awayStats.corners)
            awayStats.fouls = a.optInt("fouls", awayStats.fouls)
            awayStats.offsides = a.optInt("offsides", awayStats.offsides)
            awayStats.yellowCards = a.optInt("yellowCards", awayStats.yellowCards)
            awayStats.redCards = a.optInt("redCards", awayStats.redCards)
            awayStats.passesAttempted = a.optInt("passesAttempted", awayStats.passesAttempted)
            awayStats.passesCompleted = a.optInt("passesCompleted", awayStats.passesCompleted)
            awayStats.possessionPctOverride = a.optDouble("possessionPct", 50.0)
            awayStats.xg = a.optDouble("xg", awayStats.xg)
        }
        if (summary.optBoolean("wentToShootout", false)) {
            wentToShootout = true
            if (summary.has("shootoutHomeGoals") && !summary.isNull("shootoutHomeGoals")) {
                shootoutHomeGoals = summary.optInt("shootoutHomeGoals", shootoutHomeGoals)
            }
            if (summary.has("shootoutAwayGoals") && !summary.isNull("shootoutAwayGoals")) {
                shootoutAwayGoals = summary.optInt("shootoutAwayGoals", shootoutAwayGoals)
            }
        }
        val playersArr = summary.optJSONArray("players") ?: return
        val byEng = (bundle.homePlayers + bundle.awayPlayers).associateBy { it.enginePlayerId }
        for (i in 0 until playersArr.length()) {
            val pObj = playersArr.optJSONObject(i) ?: continue
            val st = byEng[pObj.optString("playerId", "")] ?: continue
            st.rating = pObj.optDouble("rating", st.rating).coerceIn(1.0, 10.0)
            st.fitnessPct = pObj.optInt("postMatchCondition", st.fitnessPct).coerceIn(1, 100)
            st.goals = pObj.optInt("goals", st.goals)
            st.assists = pObj.optInt("assists", st.assists)
            st.yellowCards = pObj.optInt("yellowCards", st.yellowCards)
            st.sentOff = pObj.optBoolean("sentOff", st.sentOff)
            st.distanceM = pObj.optDouble("distanceM", st.distanceM).coerceAtLeast(0.0)
            if (pObj.has("moraleDelta") && !pObj.isNull("moraleDelta")) {
                st.moraleDelta = pObj.optInt("moraleDelta", 0)
                st.hasNativeMoraleDelta = true
            }
            st.suspendedNextMatch = pObj.optBoolean("suspendedNextMatch", st.suspendedNextMatch)
            val injRaw = if (pObj.isNull("injury")) "" else pObj.optString("injury", "").trim()
            if (injRaw.isNotEmpty()) {
                st.injured = true
                if (st.playerId > 0) {
                    inMatchInjuryKinds[st.playerId] = injRaw
                }
            }
        }
    }

    private fun resolvePlayerId(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        playerNameByEngineId[trimmed]?.let { return it }
        if ((trimmed.startsWith("h_p_") || trimmed.startsWith("a_p_")) && unresolvedPlayerIdsLogged.add(trimmed)) {
            AppLogger.w("LIVE_MATCH", "Unresolved enginePlayerId=$trimmed mapSize=${playerNameByEngineId.size}")
        }
        return trimmed
    }

    private fun resolveEventNames(raw: MatchEventPayload): MatchEventPayload {
        val resolvedActor = resolvePlayerId(raw.actor)
        val resolvedTarget = resolvePlayerId(raw.target)
        val resolvedGk = resolvePlayerId(raw.metadata.goalkeeper)
        if (resolvedActor == raw.actor && resolvedTarget == raw.target && resolvedGk == raw.metadata.goalkeeper) {
            return raw
        }
        return raw.copy(
            actor = resolvedActor,
            target = resolvedTarget,
            metadata = raw.metadata.copy(goalkeeper = resolvedGk)
        )
    }

    private fun logNotableEvent(ev: MatchEventPayload) {
        val isPost = ev.kind == "SHOT_OFF_TARGET" &&
            (ev.metadata.outcome.contains("POST", ignoreCase = true) || ev.metadata.outcome.contains("BAR", ignoreCase = true))
        val notable = isPost || ev.kind in setOf(
            "GOAL", "OWN_GOAL", "SAVE", "YELLOW_CARD", "RED_CARD",
            "INJURY", "OFFSIDE", "PENALTY_SHOOTOUT_KICK", "SUBSTITUTION"
        )
        if (!notable) return
        AppLogger.event(
            "LIVE_MATCH",
            "event",
            "min" to ev.formatMinuteLabel(),
            "kind" to ev.kind,
            "side" to ev.side,
            "actor" to ev.actor,
            "target" to ev.target,
            "score" to "$homeGoals-$awayGoals"
        )
    }

    private fun logHeartbeatIfDue(gameSec: Int) {
        val minute = gameSec / 60
        val bucket = (minute / 15) * 15
        if (bucket >= 15 && bucket > lastLoggedHeartbeatBucket) {
            lastLoggedHeartbeatBucket = bucket
            val avgStep = if (nativeStepCount > 0) nativeStepTotalMs / nativeStepCount else 0L
            AppLogger.metric(
                "LIVE_MATCH",
                "heartbeat_${bucket}m",
                "score=$homeGoals-$awayGoals shots=${homeStats.shots}-${awayStats.shots} fouls=${homeStats.fouls}-${awayStats.fouls} steps=$nativeStepCount avgStepMs=$avgStep maxStepMs=$nativeStepMaxMs rawEvents=$totalResolvedEvents feed=${commentaryFeed.size} ${director.telemetrySummary()}"
            )
        }
    }

    private fun applyEventToStatsAndPlayers(ev: MatchEventPayload, rawActorId: String = "", rawTargetId: String = "") {
        val isHome = ev.side.equals("HOME", ignoreCase = true)
        val teamStats = if (isHome) homeStats else awayStats
        val oppStats = if (isHome) awayStats else homeStats
        val teamPlayers = if (isHome) bundle.homePlayers else bundle.awayPlayers
        val actorState = (if (rawActorId.isNotBlank()) teamPlayers.firstOrNull { it.enginePlayerId == rawActorId } else null)
            ?: teamPlayers.firstOrNull { it.enginePlayerId == ev.actor || it.displayName.equals(ev.actor, ignoreCase = true) }

        teamStats.possessionTicks++
        val minuteLabel = ev.formatMinuteLabel()
        val teamName = if (isHome) bundle.homeClubName else bundle.awayClubName

        when (ev.kind) {
            "GOAL" -> {
                if (!usingNativeEngine) {
                    teamStats.shots++
                    teamStats.shotsOnTarget++
                    teamStats.xg += ev.metadata.xg ?: 0.38
                }
                teamStats.zoneAttTicks += 2
                oppStats.zoneDefTicks += 2
                actorState?.let {
                    it.goals++
                    it.rating = (it.rating + 1.1).coerceAtMost(10.0)
                }
                timelineEvents.add(
                    LiveTimelineEvent(minuteLabel, ev.side, "GOAL", "$minuteLabel' — BÀN THẮNG: ${ev.actor.ifBlank { "Cầu thủ" }} ($teamName)")
                )
            }
            "OWN_GOAL" -> {
                oppStats.zoneAttTicks += 1
                timelineEvents.add(
                    LiveTimelineEvent(minuteLabel, ev.side, "OWN_GOAL", "$minuteLabel' — Phản lưới nhà: ${ev.actor.ifBlank { "Cầu thủ" }} ($teamName)")
                )
            }
            "SHOT" -> {
                teamStats.shots++
                teamStats.xg += ev.metadata.xg ?: 0.10
                teamStats.zoneAttTicks++
                actorState?.let { it.rating = (it.rating + 0.08).coerceAtMost(10.0) }
            }
            "SHOT_ON_TARGET" -> {
                teamStats.shotsOnTarget++
                teamStats.zoneAttTicks++
            }
            "SHOT_OFF_TARGET", "HEADER" -> {
                if (!usingNativeEngine) {
                    teamStats.shots++
                    teamStats.xg += ev.metadata.xg ?: 0.08
                }
                teamStats.shotsOffTarget++
                teamStats.zoneAttTicks++
            }
            "BLOCK", "SHOT_BLOCKED" -> {
                oppStats.shotsBlocked++
                teamStats.zoneDefTicks++
                oppStats.zoneAttTicks++
            }
            "SAVE" -> {
                teamStats.saves++
                if (!usingNativeEngine) oppStats.shotsOnTarget++
                teamStats.zoneDefTicks++
                actorState?.let { it.rating = (it.rating + 0.35).coerceAtMost(10.0) }
            }
            "CORNER" -> {
                teamStats.corners++
                teamStats.zoneAttTicks++
            }
            "FOUL" -> {
                teamStats.fouls++
                teamStats.zoneMidTicks++
                actorState?.let { it.rating = (it.rating - 0.1).coerceAtLeast(3.0) }
            }
            "OFFSIDE" -> {
                teamStats.offsides++
                teamStats.zoneAttTicks++
            }
            "YELLOW_CARD" -> {
                teamStats.yellowCards++
                actorState?.let {
                    it.yellowCards++
                    it.rating = (it.rating - 0.3).coerceAtLeast(3.0)
                }
                timelineEvents.add(
                    LiveTimelineEvent(minuteLabel, ev.side, "YELLOW_CARD", "$minuteLabel' — Thẻ vàng: ${ev.actor.ifBlank { "Cầu thủ" }} ($teamName)")
                )
            }
            "RED_CARD" -> {
                teamStats.redCards++
                actorState?.let {
                    it.sentOff = true
                    it.onPitch = false
                    if (it.exitedMinute < 0) it.exitedMinute = currentGameMinute.coerceAtLeast(1)
                    it.rating = (it.rating - 1.2).coerceAtLeast(2.0)
                }
                timelineEvents.add(
                    LiveTimelineEvent(minuteLabel, ev.side, "RED_CARD", "$minuteLabel' — THẺ ĐỎ: ${ev.actor.ifBlank { "Cầu thủ" }} ($teamName)")
                )
            }
            "INJURY" -> {
                actorState?.let {
                    it.injured = true
                    it.fitnessPct = (it.fitnessPct - 18).coerceAtLeast(20)
                    if (it.playerId > 0) {
                        inMatchInjuryKinds[it.playerId] = ev.metadata.injuryKind.ifBlank { "IMPACT" }
                    }
                }
                timelineEvents.add(
                    LiveTimelineEvent(minuteLabel, ev.side, "INJURY", "$minuteLabel' — Chấn thương: ${ev.actor.ifBlank { "Cầu thủ" }} ($teamName)")
                )
            }
            "PENALTY_SHOOTOUT_KICK" -> {
                wentToShootout = true
                val scored = ev.metadata.scored == true
                if (scored) {
                    if (isHome) shootoutHomeGoals++ else shootoutAwayGoals++
                }
                val resVi = if (scored) "VÀO" else "HỎNG"
                timelineEvents.add(
                    LiveTimelineEvent("Luân lưu", ev.side, "PENALTY_SHOOTOUT_KICK", "Luân lưu — ${ev.actor.ifBlank { "Cầu thủ" }} ($teamName): $resVi ($shootoutHomeGoals-$shootoutAwayGoals)")
                )
            }
            "PASS_COMPLETED", "THROUGH_BALL" -> {
                teamStats.passesAttempted++
                teamStats.passesCompleted++
                teamStats.zoneMidTicks++
                actorState?.let { it.rating = (it.rating + 0.03).coerceAtMost(9.5) }
            }
            "PASS_FAILED", "INTERCEPTION", "PASS_INTERCEPTED", "PASS_OUT" -> {
                teamStats.passesAttempted++
                teamStats.zoneMidTicks++
            }
            "SUBSTITUTION" -> {
                val outP = actorState
                val inP = (if (rawTargetId.isNotBlank()) teamPlayers.firstOrNull { it.enginePlayerId == rawTargetId } else null)
                    ?: teamPlayers.firstOrNull { it.enginePlayerId == ev.target || it.displayName.equals(ev.target, ignoreCase = true) }
                if (outP != null && inP != null && outP.enginePlayerId != inP.enginePlayerId && outP.onPitch && !inP.onPitch) {
                    val mNow = currentGameMinute.coerceAtLeast(1)
                    val slot = outP.slotIndex
                    outP.onPitch = false
                    outP.subbedOff = true
                    outP.slotIndex = -2
                    if (outP.exitedMinute < 0) outP.exitedMinute = mNow
                    inP.onPitch = true
                    inP.slotIndex = slot
                    if (inP.enteredMinute < 0) inP.enteredMinute = mNow
                    val summary = "$minuteLabel — Thay người ($teamName): ${inP.displayName} vào thay ${outP.displayName}"
                    timelineEvents.add(LiveTimelineEvent(minuteLabel, ev.side, "SUBSTITUTION", summary))
                }
            }
        }
    }

    private fun decayFitnessStep() {
        val drain = if (currentInstructions.pressing) 1 else 0
        bundle.homePlayers.filter { it.onPitch && !it.sentOff }.forEach {
            if (fallbackRng.nextInt(3) == 0) {
                it.fitnessPct = (it.fitnessPct - (1 + drain)).coerceAtLeast(35)
            }
        }
        bundle.awayPlayers.filter { it.onPitch && !it.sentOff }.forEach {
            if (fallbackRng.nextInt(3) == 0) {
                it.fitnessPct = (it.fitnessPct - 1).coerceAtLeast(35)
            }
        }
    }

    private fun buildMatchContext(): MatchContext {
        val homeGk = bundle.homePlayers.firstOrNull { it.onPitch && it.slotIndex == 0 }?.displayName ?: "thủ môn đội chủ nhà"
        val awayGk = bundle.awayPlayers.firstOrNull { it.onPitch && it.slotIndex == 0 }?.displayName ?: "thủ môn đội khách"
        return MatchContext(
            homeTeamName = bundle.homeClubName,
            awayTeamName = bundle.awayClubName,
            homeScore = homeGoals,
            awayScore = awayGoals,
            homeGkName = homeGk,
            awayGkName = awayGk
        )
    }

    private fun appendManualCommentary(minute: String, text: String, soundGroup: String, waitOnSound: Boolean) {
        val item = RenderedCommentary(
            sequence = fallbackSeq++,
            minuteLabel = minute,
            text = text,
            priority = 2,
            soundGroup = soundGroup,
            waitOnSound = waitOnSound,
            isMajorEvent = true,
            isMinorInjury = false,
            isStoppage = false
        )
        director.enqueueSingle(item)
    }

    override fun onItemStarted(item: RenderedCommentary) {
        commentaryFeed.add(0, item)
        commentaryAdapter.notifyItemInserted(0)
        if (activeTabIndex == 0) {
            commentaryRecycler.scrollToPosition(0)
        }
    }

    override fun onMinorInjuryPause(item: RenderedCommentary) {
        isPaused = true
        cancelSimulationStep()
        updateControlButtonLabel()
        AlertDialog.Builder(this)
            .setTitle("Cầu thủ bị chấn thương nhẹ")
            .setMessage("${item.text}\n\nTrận đấu đã tự động tạm dừng theo cài đặt của bạn.")
            .setPositiveButton("Mở tab Thay người") { _, _ ->
                selectTab(4, announce = true)
            }
            .setNegativeButton("Tiếp tục thi đấu") { _, _ ->
                isPaused = false
                director.resume()
                updateControlButtonLabel()
                scheduleNextSimulationStep(250L)
            }
            .show()
    }

    override fun onQueueIdle() {
        val activePlay = phase == MatchPhase.FIRST_HALF ||
            phase == MatchPhase.SECOND_HALF ||
            phase == MatchPhase.EXTRA_TIME_FIRST ||
            phase == MatchPhase.EXTRA_TIME_SECOND ||
            phase == MatchPhase.PENALTY_SHOOTOUT
        if (!isPaused && activePlay) {
            scheduleNextSimulationStep(180L)
        }
    }

    private fun refreshScoreboard() {
        val phaseVi = when (phase) {
            MatchPhase.PRE_MATCH -> "Trước trận"
            MatchPhase.FIRST_HALF -> if (isPaused) "Hiệp 1 (Tạm dừng)" else "Hiệp 1"
            MatchPhase.HALF_TIME -> "Nghỉ giữa hiệp"
            MatchPhase.SECOND_HALF -> if (isPaused) "Hiệp 2 (Tạm dừng)" else "Hiệp 2"
            MatchPhase.EXTRA_TIME_BREAK -> "Nghỉ chuyển hiệp phụ"
            MatchPhase.EXTRA_TIME_FIRST -> if (isPaused) "Hiệp phụ 1 (Tạm dừng)" else "Hiệp phụ 1"
            MatchPhase.EXTRA_TIME_SECOND -> if (isPaused) "Hiệp phụ 2 (Tạm dừng)" else "Hiệp phụ 2"
            MatchPhase.PENALTY_SHOOTOUT -> "Loạt sút luân lưu"
            MatchPhase.FULL_TIME -> "Hết giờ"
        }
        val tierLabel = when (squadTier) {
            CareerWorldDb.TIER_U21 -> " U21"
            CareerWorldDb.TIER_U18 -> " U18"
            else -> ""
        }
        val replayPrefix = when {
            replayMode -> "[XEM LẠI$tierLabel] "
            spectatorMode -> "[DỰ KHÁN$tierLabel] "
            tierLabel.isNotBlank() -> "[$tierLabel] "
            else -> ""
        }
        val penLabel = if (wentToShootout) " (Pen $shootoutHomeGoals-$shootoutAwayGoals)" else ""
        val title = "$replayPrefix${bundle.homeClubName} $homeGoals - $awayGoals ${bundle.awayClubName}$penLabel"
        val detail = "Phút $currentMinuteLabel • $phaseVi • Đã thay $subsUsed/$MAX_SUBS (Đợt $subWindowsUsed/3)"
        scoreboardCard.text = "$title\n$detail"
        scoreboardCard.contentDescription = "$title, $detail"
    }

    private fun refreshOverviewTab() {
        val engineLabel = if (usingNativeEngine) "Lõi mô phỏng trực tiếp V4" else "Chế độ mô phỏng dự phòng"
        val meta = "Sân vận động: ${bundle.stadiumName}. Khán giả: ${bundle.attendance}. Trọng tài: ${bundle.refereeName}. Thời tiết: ${bundle.weatherVi}. Chế độ: $engineLabel."
        overviewMetaCard.text = "Thông tin trận đấu\n$meta"
        overviewMetaCard.contentDescription = "Thông tin trận đấu. $meta"

        overviewEventsContainer.removeAllViews()
        if (timelineEvents.isEmpty()) {
            overviewEventsContainer.addView(
                TalkBackHelpers.makeInfoCard(this, "Chưa có diễn biến lớn", "Bàn thắng, thẻ phạt, chấn thương và thay người sẽ hiện tại đây.")
            )
        } else {
            timelineEvents.reversed().forEach { ev ->
                overviewEventsContainer.addView(
                    TalkBackHelpers.makeInfoCard(this, ev.minuteLabel, ev.summaryVi)
                )
            }
        }
    }

    private fun refreshStatsTab() {
        statsContainer.removeAllViews()
        val totalPoss = (homeStats.possessionTicks + awayStats.possessionTicks).coerceAtLeast(1)
        val homePoss = homeStats.possessionPctOverride?.toInt() ?: ((homeStats.possessionTicks * 100) / totalPoss)
        val awayPoss = (100 - homePoss).coerceIn(0, 100)

        val rows = listOf(
            "Kiểm soát bóng" to "$homePoss% — $awayPoss%",
            "Tổng số cú sút" to "${homeStats.shots} — ${awayStats.shots}",
            "Sút trúng đích" to "${homeStats.shotsOnTarget} — ${awayStats.shotsOnTarget}",
            "Sút ra ngoài" to "${homeStats.shotsOffTarget} — ${awayStats.shotsOffTarget}",
            "Thủ môn cứu thua" to "${homeStats.saves} — ${awayStats.saves}",
            "Bàn thắng kỳ vọng (xG)" to String.format(Locale.US, "%.2f — %.2f", homeStats.xg, awayStats.xg),
            "Phạt góc" to "${homeStats.corners} — ${awayStats.corners}",
            "Phạm lỗi" to "${homeStats.fouls} — ${awayStats.fouls}",
            "Thẻ vàng" to "${homeStats.yellowCards} — ${awayStats.yellowCards}",
            "Thẻ đỏ" to "${homeStats.redCards} — ${awayStats.redCards}",
            "Việt vị" to "${homeStats.offsides} — ${awayStats.offsides}"
        )
        val header = "${bundle.homeClubName} đối đầu ${bundle.awayClubName}"
        val body = rows.joinToString("\n") { "${it.first}: ${it.second}" }
        statsContainer.addView(TalkBackHelpers.makeInfoCard(this, header, body))

        val (hDef, hMid, hAtt) = homeStats.zonePercentages()
        val (aDef, aMid, aAtt) = awayStats.zonePercentages()
        val zonesBody = "${bundle.homeClubName}: Phòng ngự $hDef%, Giữa sân $hMid%, Tấn công $hAtt%.\n${bundle.awayClubName}: Phòng ngự $aDef%, Giữa sân $aMid%, Tấn công $aAtt%."
        statsContainer.addView(TalkBackHelpers.makeInfoCard(this, "Khu vực hoạt động", zonesBody))
    }

    private fun refreshRatingsTab() {
        val showDecimals = settingsStore.loadGameplay().ratingDecimals
        val teamName = if (ratingTeamIsHome) bundle.homeClubName else bundle.awayClubName
        val players = if (ratingTeamIsHome) bundle.homePlayers else bundle.awayPlayers
        ratingsTeamToggleBtn.text = "Đang xem: $teamName (Nhấn để đổi đội)"
        ratingsTeamToggleBtn.contentDescription = "Đang xem điểm và thể lực của $teamName. Nhấn để đổi sang đội còn lại."

        ratingsContainer.removeAllViews()
        val ordered = players.sortedWith(compareByDescending<LivePlayerState> { it.onPitch }.thenBy { it.slotIndex })
        ordered.forEach { p ->
            val ratingText = if (showDecimals) String.format(Locale.US, "%.1f", p.rating) else p.rating.toInt().toString()
            val statusParts = mutableListOf<String>()
            statusParts.add(if (p.onPitch) "Đang đá" else if (p.subbedOff) "Đã ra sân" else "Dự bị")
            statusParts.add("Thể lực ${p.fitnessPct}%")
            statusParts.add("Điểm $ratingText")
            if (p.goals > 0) statusParts.add("${p.goals} bàn")
            if (p.yellowCards > 0) statusParts.add("${p.yellowCards} thẻ vàng")
            if (p.sentOff) statusParts.add("Thẻ đỏ")
            if (p.injured) statusParts.add("Chấn thương")
            if (p.distanceM > 0.0) statusParts.add("Chạy ${String.format(Locale.US, "%.1f", p.distanceM / 1000.0)} km")
            if (p.suspendedNextMatch) statusParts.add("Treo giò trận sau")

            val label = "${p.positionVi} — ${p.displayName}\n${statusParts.joinToString(", ")}"
            val btn = TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                if (p.playerId > 0) {
                    val intent = Intent(this, PlayerProfileActivity::class.java).apply {
                        putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, p.playerId)
                        putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
                        putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, userClubIdResolved())
                    }
                    startActivity(intent)
                }
            }
            btn.contentDescription = "${p.displayName}, vị trí ${p.positionVi}, ${statusParts.joinToString(", ")}"
            ratingsContainer.addView(btn)
        }
    }

    private fun refreshSubstitutionTab() {
        val currentPick = pickedPlayer
        if (currentPick != null) {
            subPickingBanner.visibility = View.VISIBLE
            val roleHint = if (currentPick.fromBench) "Dự bị — nhấn vào vị trí cầu thủ trên sân để thay vào" else "Đang thi đấu — nhấn vào vị trí khác trên sân để đổi chỗ"
            val bannerText = "Đang chọn: ${currentPick.player.displayName} ($roleHint). Nhấn đây để hủy."
            subPickingBanner.text = bannerText
            subPickingBanner.contentDescription = bannerText
        } else {
            subPickingBanner.visibility = View.GONE
        }

        val statusBody = "Đã thay: $subsUsed / $MAX_SUBS cầu thủ (Đợt thay: $subWindowsUsed / 3). Chiến thuật hiện tại: ${currentInstructions.mentality.labelVi}, ${currentInstructions.passing.labelVi}, tranh chấp ${currentInstructions.tackling.labelVi}."
        subStatusCard.text = "Trạng thái thay người\n$statusBody"
        subStatusCard.contentDescription = "Trạng thái thay người. $statusBody"

        subBenchContainer.removeAllViews()
        val benchPlayers = userPlayers().filter { !it.onPitch && !it.subbedOff }
        if (benchPlayers.isEmpty()) {
            subBenchContainer.addView(TalkBackHelpers.makeInfoCard(this, "Dự bị", "Không còn cầu thủ dự bị khả dụng."))
        } else {
            benchPlayers.forEach { sub ->
                val isSelected = currentPick?.player?.enginePlayerId == sub.enginePlayerId
                val bg = if (isSelected) R.color.bg_button_primary else R.color.bg_surface
                val prefix = if (isSelected) "[Đang chọn] " else ""
                val text = "$prefix${sub.displayName} (${sub.positionVi}) — Thể lực ${sub.fitnessPct}%"
                val btn = TalkBackHelpers.makeActionButton(this, text, bg) {
                    if (phase == MatchPhase.FULL_TIME) {
                        TalkBackHelpers.announce(subStatusCard, "Trận đấu đã kết thúc, không thể thay người.")
                        return@makeActionButton
                    }
                    if (subsUsed >= MAX_SUBS) {
                        TalkBackHelpers.announce(subStatusCard, "Bạn đã dùng hết $MAX_SUBS quyền thay người.")
                        return@makeActionButton
                    }
                    val isIntervalBreak = phase == MatchPhase.PRE_MATCH || phase == MatchPhase.HALF_TIME || phase == MatchPhase.EXTRA_TIME_BREAK
                    if (usingNativeEngine && subWindowsUsed >= 3 && !isIntervalBreak) {
                        TalkBackHelpers.announce(subStatusCard, "Bạn đã dùng hết 3 đợt thay người trong trận. Chỉ có thể thay thêm trong giờ nghỉ giữa hiệp.")
                        return@makeActionButton
                    }
                    pickedPlayer = if (isSelected) null else PickedSubPlayer(sub, fromBench = true)
                    refreshSubstitutionTab()
                    if (!isSelected) {
                        TalkBackHelpers.announce(subStatusCard, "Đã chọn dự bị ${sub.displayName}. Hãy nhấn vào vị trí cầu thủ trên sân để thay vào.")
                    } else {
                        TalkBackHelpers.announce(subStatusCard, getString(R.string.tactics_pick_cancelled))
                    }
                }
                attachProfileCustomAction(btn, sub)
                subBenchContainer.addView(btn)
            }
        }

        subPitchContainer.removeAllViews()
        val onPitch = userPlayers().filter { it.onPitch }.sortedBy { it.slotIndex }
        val showDecimals = settingsStore.loadGameplay().ratingDecimals
        onPitch.forEach { starter ->
            val isSelected = currentPick?.player?.enginePlayerId == starter.enginePlayerId
            val bg = if (isSelected) R.color.bg_button_primary else R.color.bg_surface
            val ratingText = if (showDecimals) String.format(Locale.US, "%.1f", starter.rating) else starter.rating.toInt().toString()
            val tags = mutableListOf<String>()
            if (isSelected) tags.add("Đang chọn")
            if (starter.injured) tags.add("Chấn thương")
            if (starter.sentOff) tags.add("Thẻ đỏ")
            if (starter.yellowCards > 0) tags.add("Thẻ vàng")
            val tagText = if (tags.isNotEmpty()) " [${tags.joinToString(", ")}]" else ""
            val slotRole = userPreset().slots.getOrNull(starter.slotIndex)?.roleLabelVi() ?: starter.positionVi
            val label = "${starter.slotIndex + 1}. $slotRole — ${starter.displayName}$tagText\nThể lực ${starter.fitnessPct}% • Điểm $ratingText"

            val btn = TalkBackHelpers.makeActionButton(this, label, bg) {
                handleOnPitchSlotTap(starter, slotRole)
            }
            attachProfileCustomAction(btn, starter)
            subPitchContainer.addView(btn)
        }
    }

    private fun attachProfileCustomAction(view: View, player: LivePlayerState) {
        if (player.playerId <= 0) return
        ViewCompat.addAccessibilityAction(view, "Xem hồ sơ cầu thủ") { _, _ ->
            val intent = Intent(this, PlayerProfileActivity::class.java).apply {
                putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, player.playerId)
                putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
                putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, userClubIdResolved())
            }
            startActivity(intent)
            true
        }
    }

    private fun handleOnPitchSlotTap(targetStarter: LivePlayerState, slotRole: String) {
        if (phase == MatchPhase.FULL_TIME) {
            TalkBackHelpers.announce(subStatusCard, "Trận đấu đã kết thúc.")
            return
        }
        val currentPick = pickedPlayer
        if (currentPick == null) {
            if (targetStarter.sentOff) {
                TalkBackHelpers.announce(subStatusCard, "${targetStarter.displayName} đã nhận thẻ đỏ, không thể đổi vị trí.")
                return
            }
            pickedPlayer = PickedSubPlayer(targetStarter, fromBench = false)
            refreshSubstitutionTab()
            TalkBackHelpers.announce(
                subStatusCard,
                "Đã chọn ${targetStarter.displayName} ở vị trí $slotRole. Nhấn vào vị trí cầu thủ khác trên sân để đổi chỗ."
            )
            return
        }

        if (currentPick.player.enginePlayerId == targetStarter.enginePlayerId) {
            pickedPlayer = null
            refreshSubstitutionTab()
            TalkBackHelpers.announce(subStatusCard, getString(R.string.tactics_pick_cancelled))
            return
        }

        if (currentPick.fromBench) {
            if (subsUsed >= MAX_SUBS) {
                pickedPlayer = null
                refreshSubstitutionTab()
                TalkBackHelpers.announce(subStatusCard, "Bạn đã sử dụng hết $MAX_SUBS quyền thay người.")
                return
            }
            if (targetStarter.sentOff) {
                TalkBackHelpers.announce(subStatusCard, "Không thể thay cầu thủ đã bị thẻ đỏ.")
                return
            }
            executeSubstitution(playerIn = currentPick.player, playerOut = targetStarter, slotRole = slotRole)
        } else {
            executePositionSwap(first = currentPick.player, second = targetStarter)
        }
    }

    private fun executeSubstitution(playerIn: LivePlayerState, playerOut: LivePlayerState, slotRole: String) {
        val side = userSideStr()
        if (usingNativeEngine && nativeSession?.isOpen == true) {
            val cmd = JSONObject().apply {
                put("type", "SUBSTITUTE")
                put("side", side)
                put("playerOutId", playerOut.enginePlayerId)
                put("playerInId", playerIn.enginePlayerId)
            }
            val rawRes = nativeSession?.submitCommandJson(cmd.toString())
            val parsedRes = rawRes?.let { runCatching { JSONObject(it) }.getOrNull() }
            val accepted = parsedRes?.optBoolean("ok", false) == true
            AppLogger.event("LIVE_MATCH", "cmd_sub", "ok" to accepted, "side" to side, "in" to playerIn.enginePlayerId, "out" to playerOut.enginePlayerId)
            if (!accepted) {
                val errMsg = parsedRes?.optString("error", "").orEmpty()
                pickedPlayer = null
                refreshSubstitutionTab()
                TalkBackHelpers.announce(
                    subStatusCard,
                    if (errMsg.isNotBlank()) "Không thể thay người: $errMsg" else "Lệnh thay người không được chấp nhận (có thể đã hết lượt hoặc hết 3 đợt thay)."
                )
                return
            }
        }

        val minuteNow = currentGameMinute.coerceAtLeast(1)
        val targetSlot = playerOut.slotIndex
        playerOut.onPitch = false
        playerOut.subbedOff = true
        playerOut.slotIndex = -2
        if (playerOut.exitedMinute < 0) playerOut.exitedMinute = minuteNow

        playerIn.onPitch = true
        playerIn.slotIndex = targetSlot
        playerIn.positionVi = slotRole
        playerIn.enteredMinute = minuteNow
        subsUsed++
        pickedPlayer = null

        val clubName = userClubName()
        val summary = "$currentMinuteLabel — Thay người ($clubName): ${playerIn.displayName} vào thay ${playerOut.displayName} ($slotRole)"
        timelineEvents.add(LiveTimelineEvent(currentMinuteLabel, side, "SUBSTITUTION", summary))
        appendManualCommentary(currentMinuteLabel, "Thay người cho $clubName: ${playerIn.displayName} vào sân thay cho ${playerOut.displayName} ở vị trí $slotRole.", "whistle", false)

        refreshScoreboard()
        refreshOverviewTab()
        refreshRatingsTab()
        refreshSubstitutionTab()
        TalkBackHelpers.announce(subStatusCard, "Đã thay ${playerIn.displayName} vào thay cho ${playerOut.displayName} ở vị trí $slotRole. Còn lại ${MAX_SUBS - subsUsed} lượt thay người.")
    }

    private fun executePositionSwap(first: LivePlayerState, second: LivePlayerState) {
        val side = userSideStr()
        if (usingNativeEngine && nativeSession?.isOpen == true) {
            val cmd = JSONObject().apply {
                put("type", "SWAP_POSITIONS")
                put("side", side)
                put("playerAId", first.enginePlayerId)
                put("playerBId", second.enginePlayerId)
            }
            val rawRes = nativeSession?.submitCommandJson(cmd.toString())
            val parsedRes = rawRes?.let { runCatching { JSONObject(it) }.getOrNull() }
            val accepted = parsedRes?.optBoolean("ok", false) == true
            AppLogger.event(
                "LIVE_MATCH",
                "cmd_swap_positions",
                "ok" to accepted,
                "side" to side,
                "a" to first.enginePlayerId,
                "b" to second.enginePlayerId
            )
            if (!accepted) {
                val errMsg = parsedRes?.optString("error", "").orEmpty()
                pickedPlayer = null
                refreshSubstitutionTab()
                TalkBackHelpers.announce(
                    subStatusCard,
                    if (errMsg.isNotBlank()) getString(R.string.live_swap_rejected_reason, errMsg) else getString(R.string.live_swap_rejected_default)
                )
                return
            }
        }

        val tmpSlot = first.slotIndex
        first.slotIndex = second.slotIndex
        second.slotIndex = tmpSlot

        first.positionVi = userPreset().slots.getOrNull(first.slotIndex)?.roleLabelVi() ?: first.positionVi
        second.positionVi = userPreset().slots.getOrNull(second.slotIndex)?.roleLabelVi() ?: second.positionVi
        pickedPlayer = null

        refreshSubstitutionTab()
        refreshRatingsTab()
        TalkBackHelpers.announce(
            subStatusCard,
            getString(R.string.live_swap_success, first.displayName, first.positionVi, second.displayName, second.positionVi)
        )
    }

    private fun openLiveTacticsDialog() {
        val items = arrayOf(
            "Tâm lý thi đấu: ${currentInstructions.mentality.labelVi}",
            "Kiểu chuyền bóng: ${currentInstructions.passing.labelVi}",
            "Mức độ tranh chấp: ${currentInstructions.tackling.labelVi}",
            "Áp sát (Pressing): ${if (currentInstructions.pressing) "Đang bật" else "Đang tắt"}",
            "Bẫy việt vị: ${if (currentInstructions.offsideTrap) "Đang bật" else "Đang tắt"}",
            "Phản công nhanh: ${if (currentInstructions.counterAttack) "Đang bật" else "Đang tắt"}",
            "Đổ bê tông: ${if (currentInstructions.menBehindBall) "Đang bật" else "Đang tắt"}"
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.live_tactics_button))
            .setItems(items) { _, which ->
                currentInstructions = when (which) {
                    0 -> {
                        val next = CmMentality.entries[(currentInstructions.mentality.ordinal + 1) % CmMentality.entries.size]
                        currentInstructions.copy(mentality = next)
                    }
                    1 -> {
                        val next = CmPassingStyle.entries[(currentInstructions.passing.ordinal + 1) % CmPassingStyle.entries.size]
                        currentInstructions.copy(passing = next)
                    }
                    2 -> {
                        val next = CmTacklingStyle.entries[(currentInstructions.tackling.ordinal + 1) % CmTacklingStyle.entries.size]
                        currentInstructions.copy(tackling = next)
                    }
                    3 -> currentInstructions.copy(pressing = !currentInstructions.pressing)
                    4 -> currentInstructions.copy(offsideTrap = !currentInstructions.offsideTrap)
                    5 -> currentInstructions.copy(counterAttack = !currentInstructions.counterAttack)
                    else -> currentInstructions.copy(menBehindBall = !currentInstructions.menBehindBall)
                }
                pushLiveTacticsToEngine()
                refreshSubstitutionTab()
                TalkBackHelpers.announce(subStatusCard, "Đã cập nhật chỉ đạo chiến thuật trực tiếp.")
                openLiveTacticsDialog()
            }
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun pushLiveTacticsToEngine() {
        if (!usingNativeEngine || nativeSession?.isOpen != true) return
        val side = userSideStr()
        val v4Instr = MatchInputBuilder.convertTeamInstructionsToV4Json(userPreset(), currentInstructions)
        val cmd = JSONObject().apply {
            put("type", "UPDATE_TACTICS")
            put("side", side)
            put("instructions", v4Instr)
        }
        val rawRes = nativeSession?.submitCommandJson(cmd.toString())
        val accepted = rawRes?.let { runCatching { JSONObject(it).optBoolean("ok", false) }.getOrDefault(false) } == true
        AppLogger.event("LIVE_MATCH", "cmd_tactics", "ok" to accepted, "side" to side, "mentality" to currentInstructions.mentality.name)
    }

    private fun openMoreOptionsDialog() {
        val currentLevel = settingsStore.loadMatch().commentaryLevel
        val options = arrayOf(
            "Đọc nhanh tỷ số và phút",
            "Đổi mức độ bình luận (Hiện tại: ${currentLevel.labelVi})",
            "Bỏ qua câu bình luận đang đọc",
            "Tua nhanh đến hết trận",
            "Thoát trận đấu"
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.player_more_options))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> TalkBackHelpers.announce(
                        scoreboardCard,
                        "Phút $currentMinuteLabel. ${bundle.homeClubName} $homeGoals, ${bundle.awayClubName} $awayGoals."
                    )
                    1 -> showCommentaryLevelPicker()
                    2 -> {
                        director.skipCurrent()
                        TalkBackHelpers.announce(scoreboardCard, "Đã bỏ qua câu đang đọc.")
                    }
                    3 -> fastForwardToFullTime()
                    4 -> confirmLeaveMatch()
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showCommentaryLevelPicker() {
        val levels = CommentaryLevel.entries.toTypedArray()
        val labels = levels.map { it.labelVi }.toTypedArray()
        val currentIdx = levels.indexOf(settingsStore.loadMatch().commentaryLevel).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.match_commentary_level))
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val cur = settingsStore.loadMatch()
                settingsStore.saveMatch(cur.copy(commentaryLevel = levels[which]))
                TalkBackHelpers.announce(scoreboardCard, "Đã đổi mức độ bình luận sang ${levels[which].labelVi}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun fastForwardToFullTime() {
        if (phase == MatchPhase.FULL_TIME) return
        AppLogger.event("LIVE_MATCH", "fast_forward", "fromMin" to currentMinuteLabel, "score" to "$homeGoals-$awayGoals")
        cancelSimulationStep()
        director.setMatchActive(false)
        director.clearQueue()
        isPaused = true

        if (usingNativeEngine && nativeSession?.isOpen == true) {
            var guard = 0
            while (guard < 500 && phase != MatchPhase.FULL_TIME) {
                guard++
                val raw = nativeSession?.advance(60) ?: break
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: break
                if (!obj.optBoolean("ok", false)) break
                homeGoals = obj.optInt("homeGoals", homeGoals)
                awayGoals = obj.optInt("awayGoals", awayGoals)
                val period = obj.optInt("period", currentNativePeriod)
                currentNativePeriod = period
                val gSec = obj.optInt("gameSecond", 0)
                if (gSec > 0) currentGameMinute = (gSec / 60).coerceAtLeast(1)
                val evs = obj.optJSONArray("newEvents") ?: JSONArray()
                for (i in 0 until evs.length()) {
                    evs.optJSONObject(i)?.let { evObj ->
                        val rawP = MatchEventPayload.fromJson(evObj)
                        applyEventToStatsAndPlayers(resolveEventNames(rawP), rawP.actor, rawP.target)
                    }
                }
                syncRostersFromNativeStep(obj)
                val stage = obj.optString("stage", "IN_HALF")
                if (obj.optBoolean("isFullTime", false) || stage == "FULL_TIME") {
                    currentGameMinute = if (currentNativePeriod >= 3) 120 else 90
                    currentMinuteLabel = "${currentGameMinute}'"
                    enterFullTime()
                    return
                }
                if (stage == "HALF_TIME_BREAK" || stage == "EXTRA_TIME_BREAK") {
                    nativeSession?.startNextPeriod()
                }
            }
            TalkBackHelpers.announce(scoreboardCard, "Không thể tua nhanh hết trận từ lõi mô phỏng, đã dừng lại tại phút $currentMinuteLabel.")
            updateControlButtonLabel()
            refreshScoreboard()
            return
        }

        if (phase == MatchPhase.PRE_MATCH) phase = MatchPhase.FIRST_HALF
        while (fallbackMinute < 90) {
            fallbackMinute++
            val period = if (fallbackMinute <= 45) 1 else 2
            val evs = MatchInputBuilder.buildFallbackEventsForMinute(
                fallbackMinute, period, fallbackSeq, bundle.homePlayers, bundle.awayPlayers, fallbackRng
            )
            fallbackSeq += evs.size + 1
            evs.forEach { ev ->
                if (ev.kind == "GOAL") {
                    if (ev.side.equals("HOME", true)) homeGoals++ else awayGoals++
                }
                applyEventToStatsAndPlayers(ev)
            }
        }
        currentMinuteLabel = "90'"
        enterFullTime()
    }

    private fun commitSpectatorMatchResult() {
        if (careerId.isBlank() || fixtureId.isBlank()) return
        val nStore = NewsStore(this, careerId)
        val inbox = nStore.load()
        val epoch = NewsStore.toEpochDay(inbox.currentYear, inbox.currentMonth, inbox.currentDay)
        val seasonStartYear = if (inbox.currentMonth >= 7) inbox.currentYear else inbox.currentYear - 1
        val scorersHomeList = bundle.homePlayers.filter { it.goals > 0 }.map { "${it.displayName} (${it.goals})" }
        val scorersAwayList = bundle.awayPlayers.filter { it.goals > 0 }.map { "${it.displayName} (${it.goals})" }
        val hxg = Math.round(homeStats.xg * 100.0) / 100.0
        val axg = Math.round(awayStats.xg * 100.0) / 100.0
        when (competitionType) {
            "LEAGUE" -> {
                if (competitionId.isNotBlank()) {
                    val le = LeagueEngine(this, careerId)
                    val st = le.loadOrCreateDivision(competitionId, seasonStartYear, squadTier)
                    le.recordSpectatorMatchResult(
                        state = st,
                        fixtureId = fixtureId,
                        homeGoals = homeGoals,
                        awayGoals = awayGoals,
                        homeXg = hxg,
                        awayXg = axg,
                        scorersHome = scorersHomeList,
                        scorersAway = scorersAwayList,
                        matchSeed = bundle.seed
                    )
                }
            }
            "DOMESTIC_CUP" -> {
                if (competitionId.isNotBlank()) {
                    val ce = CupEngine(this, careerId)
                    val st = ce.loadOrCreateDomesticCup(competitionId, seasonStartYear, squadTier)
                    ce.recordSpectatorCupResult(
                        state = st,
                        matchId = fixtureId,
                        homeGoals = homeGoals,
                        awayGoals = awayGoals,
                        wentToShootout = wentToShootout,
                        penHome = shootoutHomeGoals,
                        penAway = shootoutAwayGoals,
                        scorersHome = scorersHomeList,
                        scorersAway = scorersAwayList,
                        matchSeed = bundle.seed
                    )
                }
            }
            "CONTINENTAL_CUP" -> {
                if (competitionId.isNotBlank()) {
                    val ce = CupEngine(this, careerId)
                    val st = ce.loadOrCreateContinentalCup(competitionId, seasonStartYear, squadTier)
                    ce.recordSpectatorCupResult(
                        state = st,
                        matchId = fixtureId,
                        homeGoals = homeGoals,
                        awayGoals = awayGoals,
                        wentToShootout = wentToShootout,
                        penHome = shootoutHomeGoals,
                        penAway = shootoutAwayGoals,
                        scorersHome = scorersHomeList,
                        scorersAway = scorersAwayList,
                        matchSeed = bundle.seed
                    )
                }
            }
            "INTERNATIONAL" -> {
                InternationalTournamentEngine(this, careerId).recordUserMatchResult(
                    fixtureId = fixtureId,
                    homeGoals = homeGoals,
                    awayGoals = awayGoals,
                    wentToShootout = wentToShootout,
                    shootoutHomeGoals = shootoutHomeGoals,
                    shootoutAwayGoals = shootoutAwayGoals,
                    scorersHome = scorersHomeList,
                    scorersAway = scorersAwayList,
                    matchSeed = bundle.seed,
                    currentYear = inbox.currentYear,
                    currentMonth = inbox.currentMonth,
                    currentDay = inbox.currentDay,
                    currentEpochDay = epoch,
                    inboxState = inbox
                )
                nStore.save(inbox)
            }
        }
        CareerWorldDb.removeAttendedFixture(this, careerId, fixtureId)
    }

    private fun saveReportIfNeeded() {
        if (reportSaved || replayMode) return
        if (careerId.isNotBlank() && fixtureId.isNotBlank()) {
            runCatching {
                CareerWorldDb.saveMatchSnapshot(
                    this,
                    careerId,
                    MatchSnapshotRecord(
                        fixtureId = fixtureId,
                        matchSeed = bundle.seed,
                        homeClubId = bundle.homeClubId,
                        awayClubId = bundle.awayClubId,
                        homeName = bundle.homeClubName,
                        awayName = bundle.awayClubName,
                        squadTier = squadTier,
                        knockout = intent.getBooleanExtra(EXTRA_KNOCKOUT, false),
                        homePlayerIds = bundle.homePlayers.map { it.playerId }.filter { it > 0 },
                        awayPlayerIds = bundle.awayPlayers.map { it.playerId }.filter { it > 0 },
                        homePreset = bundle.homePreset.name,
                        awayPreset = bundle.awayPreset.name,
                        homeFlags = bundle.homeInstructions.toTeamFlags(),
                        awayFlags = bundle.awayInstructions.toTeamFlags(),
                        competitionLabel = intent.getStringExtra(EXTRA_COMPETITION_LABEL).orEmpty()
                    )
                )
            }
        }
        if (spectatorMode) {
            reportSaved = true
            commitSpectatorMatchResult()
            return
        }
        val historyStore = MatchHistoryStore(this, careerId)
        if (historyStore.isMatchProcessed(bundle.matchId)) {
            reportSaved = true
            return
        }
        reportSaved = true
        val timelineStr = if (timelineEvents.isEmpty()) {
            "Không có sự kiện đáng chú ý."
        } else {
            timelineEvents.joinToString("\n") { it.summaryVi }
        }
        val statsStr = "Sút bóng: ${homeStats.shots} - ${awayStats.shots}. Sút trúng đích: ${homeStats.shotsOnTarget} - ${awayStats.shotsOnTarget}. Phạt góc: ${homeStats.corners} - ${awayStats.corners}. Phạm lỗi: ${homeStats.fouls} - ${awayStats.fouls}."
        val scorersHomeList = bundle.homePlayers.filter { it.goals > 0 }.map { "${it.displayName} (${it.goals})" }
        val scorersAwayList = bundle.awayPlayers.filter { it.goals > 0 }.map { "${it.displayName} (${it.goals})" }
        val report = SavedMatchReport(
            matchId = bundle.matchId,
            homeClubId = bundle.homeClubId,
            awayClubId = bundle.awayClubId,
            homeName = bundle.homeClubName,
            awayName = bundle.awayClubName,
            homeGoals = homeGoals,
            awayGoals = awayGoals,
            refereeName = bundle.refereeName,
            stadiumName = bundle.stadiumName,
            attendance = bundle.attendance,
            weatherVi = bundle.weatherVi,
            timelineSummary = timelineStr,
            statsSummary = statsStr,
            playedAtMillis = System.currentTimeMillis(),
            isInternational = intlFixtureId.isNotBlank(),
            squadTier = squadTier,
            fixtureId = fixtureId,
            homeXg = Math.round(homeStats.xg * 100.0) / 100.0,
            awayXg = Math.round(awayStats.xg * 100.0) / 100.0,
            scorersHome = scorersHomeList,
            scorersAway = scorersAwayList
        )
        historyStore.saveReport(report)
        if (careerId.isNotBlank()) {
            val medEngine = MedicalEngine(this, careerId)
            val devEngine = TrainingDevelopmentEngine(this, careerId)
            val nStore = NewsStore(this, careerId)
            val inbox = nStore.load()
            var inboxDirty = false
            val epoch = NewsStore.toEpochDay(inbox.currentYear, inbox.currentMonth, inbox.currentDay)
            if (intlFixtureId.isNotBlank()) {
                InternationalTournamentEngine(this, careerId).recordUserMatchResult(
                    fixtureId = intlFixtureId,
                    homeGoals = homeGoals,
                    awayGoals = awayGoals,
                    wentToShootout = wentToShootout,
                    shootoutHomeGoals = shootoutHomeGoals,
                    shootoutAwayGoals = shootoutAwayGoals,
                    scorersHome = scorersHomeList,
                    scorersAway = scorersAwayList,
                    matchSeed = bundle.seed,
                    currentYear = inbox.currentYear,
                    currentMonth = inbox.currentMonth,
                    currentDay = inbox.currentDay,
                    currentEpochDay = epoch,
                    inboxState = inbox
                )
                inboxDirty = true
            } else if (userIsHome) {
                FinanceEngine(this, careerId).recordMatchdayGateReceipts(bundle.homeClubId, bundle.attendance)
            }

            val finalMatchMin = if (currentNativePeriod >= 3 || currentGameMinute > 95) 120 else 90
            fun minutesPlayedFor(lp: LivePlayerState): Int {
                val participated = lp.onPitch || lp.subbedOff || lp.sentOff || lp.enteredMinute >= 0
                if (!participated) return 0
                val startM = lp.enteredMinute.coerceAtLeast(0)
                val endM = if (lp.exitedMinute > 0) lp.exitedMinute.coerceAtMost(finalMatchMin) else finalMatchMin
                return (endM - startM).coerceIn(1, finalMatchMin)
            }

            val highIntensity = currentInstructions.pressing || currentInstructions.mentality == CmMentality.ATTACKING
            val prevCount = inbox.items.size
            for (lp in bundle.homePlayers) {
                val mins = minutesPlayedFor(lp)
                if (lp.playerId > 0 && mins > 0) {
                    medEngine.applyPostMatchLoad(
                        personId = lp.playerId,
                        minutesPlayed = mins,
                        highIntensity = if (userIsHome) highIntensity else false,
                        currentEpochDay = epoch,
                        clubId = bundle.homeClubId,
                        isUserClub = userIsHome,
                        inboxState = if (userIsHome) inbox else null,
                        currentYear = inbox.currentYear,
                        currentMonth = inbox.currentMonth,
                        currentDay = inbox.currentDay,
                        forcedInMatchInjuryKind = inMatchInjuryKinds[lp.playerId]
                    )
                    if (userIsHome) devEngine.recordMatchParticipation(lp.playerId, mins, lp.rating)
                }
            }
            for (lp in bundle.awayPlayers) {
                val mins = minutesPlayedFor(lp)
                if (lp.playerId > 0 && mins > 0) {
                    medEngine.applyPostMatchLoad(
                        personId = lp.playerId,
                        minutesPlayed = mins,
                        highIntensity = if (!userIsHome) highIntensity else false,
                        currentEpochDay = epoch,
                        clubId = bundle.awayClubId,
                        isUserClub = !userIsHome,
                        inboxState = if (!userIsHome) inbox else null,
                        currentYear = inbox.currentYear,
                        currentMonth = inbox.currentMonth,
                        currentDay = inbox.currentDay,
                        forcedInMatchInjuryKind = inMatchInjuryKinds[lp.playerId]
                    )
                    if (!userIsHome) devEngine.recordMatchParticipation(lp.playerId, mins, lp.rating)
                }
            }
            val seasonYr = if (inbox.currentMonth >= 7) inbox.currentYear else (inbox.currentYear - 1).coerceAtLeast(2026)
            val playedAll = (bundle.homePlayers + bundle.awayPlayers).filter { it.playerId > 0 && minutesPlayedFor(it) > 0 }
            val motmPid = playedAll.maxByOrNull { it.rating }?.playerId ?: -1
            val statRows = ArrayList<PlayerSeasonStatRow>(playedAll.size)
            for (lp in bundle.homePlayers) {
                if (lp.playerId > 0 && minutesPlayedFor(lp) > 0) {
                    val isGk = lp.positionVi.contains("TM", ignoreCase = true) || lp.positionVi.contains("Thủ môn", ignoreCase = true)
                    statRows.add(
                        PlayerSeasonStatRow(
                            personId = lp.playerId,
                            seasonYear = seasonYr,
                            clubId = bundle.homeClubId,
                            clubName = bundle.homeClubName,
                            apps = 1,
                            goals = lp.goals,
                            assists = lp.assists,
                            yellowCards = lp.yellowCards,
                            redCards = if (lp.sentOff) 1 else 0,
                            cleanSheets = if (isGk && awayGoals == 0) 1 else 0,
                            motm = if (lp.playerId == motmPid) 1 else 0,
                            ratingSum = lp.rating
                        )
                    )
                }
            }
            for (lp in bundle.awayPlayers) {
                if (lp.playerId > 0 && minutesPlayedFor(lp) > 0) {
                    val isGk = lp.positionVi.contains("TM", ignoreCase = true) || lp.positionVi.contains("Thủ môn", ignoreCase = true)
                    statRows.add(
                        PlayerSeasonStatRow(
                            personId = lp.playerId,
                            seasonYear = seasonYr,
                            clubId = bundle.awayClubId,
                            clubName = bundle.awayClubName,
                            apps = 1,
                            goals = lp.goals,
                            assists = lp.assists,
                            yellowCards = lp.yellowCards,
                            redCards = if (lp.sentOff) 1 else 0,
                            cleanSheets = if (isGk && homeGoals == 0) 1 else 0,
                            motm = if (lp.playerId == motmPid) 1 else 0,
                            ratingSum = lp.rating
                        )
                    )
                }
            }
            if (statRows.isNotEmpty()) {
                CareerWorldDb.recordPlayerMatchStatsBatch(this, careerId, statRows)
            }
            if (intlFixtureId.isBlank() && squadTier == CareerWorldDb.TIER_FIRST) {
                val uPlayers = userPlayers()
                val uClubId = userClubIdResolved()
                val uGoals = if (userIsHome) homeGoals else awayGoals
                val oGoals = if (userIsHome) awayGoals else homeGoals
                val dynEngine = DynamicsEngine(this, careerId)
                val dynSt = dynEngine.loadState()
                val resDelta = when {
                    uGoals > oGoals -> 3
                    uGoals < oGoals -> -3
                    else -> 0
                }
                dynSt.atmosphere = (dynSt.atmosphere + resDelta).coerceIn(10, 100)
                dynSt.cohesion = (dynSt.cohesion + if (uGoals >= oGoals) 1 else -1).coerceIn(15, 100)
                for (lp in uPlayers) {
                    if (lp.playerId > 0 && minutesPlayedFor(lp) > 0) {
                        val cur = dynSt.playerMoraleById[lp.playerId] ?: dynSt.atmosphere
                        val pDelta = if (usingNativeEngine && lp.hasNativeMoraleDelta) {
                            lp.moraleDelta
                        } else {
                            resDelta + when {
                                lp.rating >= 7.5 -> 4
                                lp.rating <= 5.8 -> -4
                                else -> 0
                            }
                        }
                        dynSt.playerMoraleById[lp.playerId] = (cur + pDelta).coerceIn(10, 100)
                    }
                }
                dynEngine.saveState(dynSt)
                if (inbox.lockerMorale != dynSt.atmosphere) {
                    inbox.lockerMorale = dynSt.atmosphere
                    inboxDirty = true
                }

                val pStateStore = PlayerStateStore(this, careerId)
                val playedUserIds = uPlayers
                    .filter { it.playerId > 0 && minutesPlayedFor(it) > 0 }
                    .map { it.playerId }
                    .toSet()
                val clubSquadIds = PlayerDatabase
                    .getSquadForClubByTier(this, uClubId, CareerWorldDb.TIER_FIRST)
                    .map { it.id }
                    .toSet()
                for (sid in pStateStore.getAllSuspendedPlayerIds()) {
                    if (sid in clubSquadIds && sid !in playedUserIds) {
                        pStateStore.decrementSuspensionMatch(sid)
                    }
                }
                val newlySuspendedNames = mutableListOf<String>()
                for (lp in uPlayers) {
                    if (lp.playerId > 0 && (lp.suspendedNextMatch || lp.sentOff)) {
                        pStateStore.addSuspensionMatches(lp.playerId, 1)
                        newlySuspendedNames.add(lp.displayName)
                    }
                }
                if (newlySuspendedNames.isNotEmpty()) {
                    val dateLbl = "${inbox.currentDay}/${inbox.currentMonth}/${inbox.currentYear}"
                    inbox.items.add(
                        0,
                        CareerNewsItem(
                            id = inbox.nextNewsId++,
                            typeCode = "MATCH_SUSPENSION",
                            category = NewsCategory.INJURIES_BANS,
                            sender = "Ban Kỷ luật Giải đấu",
                            title = "Án treo giò sau trận gặp ${oppClubName()}",
                            body = "Các cầu thủ sau sẽ bị treo giò ở trận đấu kế tiếp do thẻ phạt: ${newlySuspendedNames.joinToString(", ")}.",
                            dateEpochDay = epoch,
                            dateLabelVi = dateLbl,
                            slice = TimeSlice.EVENING,
                            importance = 2,
                            responseLevel = ResponseLevel.INFO,
                            relatedClubId = uClubId,
                            isRead = false
                        )
                    )
                    inboxDirty = true
                }
            }
            if (inboxDirty || inbox.items.size != prevCount) {
                nStore.save(inbox)
            }
        }
        historyStore.markMatchProcessed(bundle.matchId)
    }

    private fun confirmLeaveMatch() {
        if (phase == MatchPhase.FULL_TIME) {
            saveReportIfNeeded()
            finish()
            return
        }
        isPaused = true
        cancelSimulationStep()
        director.pause()
        updateControlButtonLabel()
        AlertDialog.Builder(this)
            .setTitle("Rời khỏi trận đấu")
            .setMessage("Trận đấu đang diễn ra. Bạn có muốn thoát ra màn hình chính không?")
            .setPositiveButton("Thoát") { _, _ -> finish() }
            .setNegativeButton("Ở lại", null)
            .show()
    }

    private fun formatMinute(period: Int, gameSec: Int, pElapsed: Int): String {
        val totalMin = (gameSec / 60).coerceAtLeast(1)
        val elMin = pElapsed / 60
        return when (period) {
            1 -> if (elMin > 45) "45+${elMin - 45}'" else "${totalMin.coerceAtMost(45)}'"
            2 -> if (elMin > 45) "90+${elMin - 45}'" else "${(45 + elMin).coerceIn(46, 90)}'"
            3 -> if (elMin > 15) "105+${elMin - 15}'" else "${(90 + elMin).coerceIn(91, 105)}'"
            4 -> if (elMin > 15) "120+${elMin - 15}'" else "${(105 + elMin).coerceIn(106, 120)}'"
            else -> "${totalMin}'"
        }
    }

    override fun onPause() {
        super.onPause()
        val activePlay = phase == MatchPhase.FIRST_HALF ||
            phase == MatchPhase.SECOND_HALF ||
            phase == MatchPhase.EXTRA_TIME_FIRST ||
            phase == MatchPhase.EXTRA_TIME_SECOND ||
            phase == MatchPhase.PENALTY_SHOOTOUT
        if (activePlay && !isPaused) {
            isPaused = true
            updateControlButtonLabel()
            refreshScoreboard()
        }
        cancelSimulationStep()
        if (::director.isInitialized) {
            director.pause()
            director.onAppBackgrounded()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::director.isInitialized) director.onAppForegrounded()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::bundle.isInitialized) return
        outState.putLong(STATE_MATCH_SEED, bundle.seed)
        if (phase != MatchPhase.PRE_MATCH && phase != MatchPhase.FULL_TIME) {
            val rustCkpt = nativeSession?.exportCheckpoint()
            val snap = captureUiSnapshot()
            val savedPath = LiveMatchCheckpointStore.save(this, bundle.matchId, rustCkpt, snap)
            if (!savedPath.isNullOrBlank()) {
                activeCheckpointUiPath = savedPath
                outState.putString(STATE_CHECKPOINT_UI_PATH, savedPath)
            }
        }
    }

    private fun captureUiSnapshot(): LiveMatchUiSnapshot = LiveMatchUiSnapshot(
        matchId = bundle.matchId,
        phaseName = phase.name,
        isPaused = true,
        homeGoals = homeGoals,
        awayGoals = awayGoals,
        wentToShootout = wentToShootout,
        shootoutHomeGoals = shootoutHomeGoals,
        shootoutAwayGoals = shootoutAwayGoals,
        currentNativePeriod = currentNativePeriod,
        currentGameMinute = currentGameMinute,
        currentMinuteLabel = currentMinuteLabel,
        fallbackMinute = fallbackMinute,
        fallbackSeq = fallbackSeq,
        subsUsed = subsUsed,
        subWindowsUsed = subWindowsUsed,
        activeTabIndex = activeTabIndex,
        ratingTeamIsHome = ratingTeamIsHome,
        reportSaved = reportSaved,
        instructionsFlags = currentInstructions.toTeamFlags(),
        usingNativeEngine = usingNativeEngine,
        nativeCheckpointFile = "",
        homeStats = homeStats.copy(),
        awayStats = awayStats.copy(),
        homePlayers = bundle.homePlayers.map { it.copy() },
        awayPlayers = bundle.awayPlayers.map { it.copy() },
        timelineEvents = timelineEvents.toList(),
        commentaryFeed = commentaryFeed.toList(),
        inMatchInjuryKinds = inMatchInjuryKinds.toMap()
    )

    private fun restoreUiSnapshot(snap: LiveMatchUiSnapshot) {
        phase = runCatching { MatchPhase.valueOf(snap.phaseName) }.getOrDefault(MatchPhase.PRE_MATCH)
        isPaused = true
        homeGoals = snap.homeGoals
        awayGoals = snap.awayGoals
        wentToShootout = snap.wentToShootout
        shootoutHomeGoals = snap.shootoutHomeGoals
        shootoutAwayGoals = snap.shootoutAwayGoals
        currentNativePeriod = snap.currentNativePeriod
        currentGameMinute = snap.currentGameMinute
        currentMinuteLabel = snap.currentMinuteLabel
        fallbackMinute = snap.fallbackMinute
        fallbackSeq = snap.fallbackSeq
        subsUsed = snap.subsUsed
        subWindowsUsed = snap.subWindowsUsed
        activeTabIndex = snap.activeTabIndex
        ratingTeamIsHome = snap.ratingTeamIsHome
        reportSaved = snap.reportSaved
        currentInstructions = CmTeamInstructions.fromTeamFlags(snap.instructionsFlags)

        copyStats(snap.homeStats, homeStats)
        copyStats(snap.awayStats, awayStats)

        if (snap.homePlayers.isNotEmpty()) {
            bundle.homePlayers.clear()
            bundle.homePlayers.addAll(snap.homePlayers)
        }
        if (snap.awayPlayers.isNotEmpty()) {
            bundle.awayPlayers.clear()
            bundle.awayPlayers.addAll(snap.awayPlayers)
        }
        playerNameByEngineId = (bundle.homePlayers + bundle.awayPlayers)
            .associate { it.enginePlayerId to it.displayName }

        timelineEvents.clear()
        timelineEvents.addAll(snap.timelineEvents)
        commentaryFeed.clear()
        commentaryFeed.addAll(snap.commentaryFeed)
        inMatchInjuryKinds.clear()
        inMatchInjuryKinds.putAll(snap.inMatchInjuryKinds)
    }

    private fun copyStats(src: LiveTeamStats, dst: LiveTeamStats) {
        dst.shots = src.shots
        dst.shotsOnTarget = src.shotsOnTarget
        dst.shotsOffTarget = src.shotsOffTarget
        dst.shotsBlocked = src.shotsBlocked
        dst.saves = src.saves
        dst.corners = src.corners
        dst.fouls = src.fouls
        dst.offsides = src.offsides
        dst.yellowCards = src.yellowCards
        dst.redCards = src.redCards
        dst.passesAttempted = src.passesAttempted
        dst.passesCompleted = src.passesCompleted
        dst.possessionTicks = src.possessionTicks
        dst.possessionPctOverride = src.possessionPctOverride
        dst.xg = src.xg
        dst.zoneDefTicks = src.zoneDefTicks
        dst.zoneMidTicks = src.zoneMidTicks
        dst.zoneAttTicks = src.zoneAttTicks
    }

    override fun onDestroy() {
        cancelSimulationStep()
        if (::bundle.isInitialized && ::director.isInitialized && !isChangingConfigurations && phase != MatchPhase.FULL_TIME && phase != MatchPhase.PRE_MATCH) {
            val avgStep = if (nativeStepCount > 0) nativeStepTotalMs / nativeStepCount else 0L
            AppLogger.metric(
                "LIVE_MATCH",
                "exit_early",
                "phase=$phase min=$currentMinuteLabel score=$homeGoals-$awayGoals shots=${homeStats.shots}-${awayStats.shots} steps=$nativeStepCount avgStepMs=$avgStep maxStepMs=$nativeStepMaxMs rawEvents=$totalResolvedEvents feed=${commentaryFeed.size} ${director.telemetrySummary()}"
            )
        }
        if (isFinishing && !isChangingConfigurations) {
            LiveMatchCheckpointStore.delete(activeCheckpointUiPath)
            activeCheckpointUiPath = null
        }
        if (::director.isInitialized) director.release()
        nativeSession?.close()
        nativeSession = null
        super.onDestroy()
    }

    private inner class CommentaryAdapter(
        private val items: List<RenderedCommentary>
    ) : RecyclerView.Adapter<CommentaryAdapter.VH>() {

        inner class VH(val textView: TextView) : RecyclerView.ViewHolder(textView)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context).apply {
                textSize = 16f
                setTextColor(ContextCompat.getColor(parent.context, R.color.text_primary))
                setBackgroundColor(ContextCompat.getColor(parent.context, R.color.bg_surface))
                setPadding(
                    TalkBackHelpers.dp(parent.context, 14),
                    TalkBackHelpers.dp(parent.context, 12),
                    TalkBackHelpers.dp(parent.context, 14),
                    TalkBackHelpers.dp(parent.context, 12)
                )
                isFocusable = true
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(
                        TalkBackHelpers.dp(parent.context, 12),
                        TalkBackHelpers.dp(parent.context, 4),
                        TalkBackHelpers.dp(parent.context, 12),
                        TalkBackHelpers.dp(parent.context, 4)
                    )
                }
            }
            return VH(tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val line = "[${item.minuteLabel}] ${item.text}"
            holder.textView.text = line
            holder.textView.contentDescription = "Phút ${item.minuteLabel}, ${item.text}"
            holder.textView.setBackgroundColor(
                ContextCompat.getColor(
                    holder.textView.context,
                    if (item.isMajorEvent) R.color.bg_button_primary else R.color.bg_surface
                )
            )
        }

        override fun getItemCount(): Int = items.size
    }
}
