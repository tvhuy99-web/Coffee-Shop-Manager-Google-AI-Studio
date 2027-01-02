package com.fma11y.football.ui

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.AppLogger
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.TacticsRepository
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.engine.MatchInputBuilder
import com.fma11y.football.engine.NativeMatchBridge
import com.fma11y.football.model.ClubInfo
import com.fma11y.football.model.CmMentality
import com.fma11y.football.model.CmPassingStyle
import com.fma11y.football.model.CmTacklingStyle
import com.fma11y.football.model.CmTacticPreset
import com.fma11y.football.model.CmTeamInstructions
import com.fma11y.football.model.CommentaryLevel
import com.fma11y.football.model.DivisionInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.random.Random

class QuickTestActivity : BaseScreenActivity() {
    private data class QuickStyle(
        val labelVi: String,
        val instructions: CmTeamInstructions
    )

    private val quickStyles = listOf(
        QuickStyle(
            "Cân bằng",
            CmTeamInstructions(CmMentality.NORMAL, CmPassingStyle.MIXED, CmTacklingStyle.NORMAL, pressing = false, offsideTrap = false, counterAttack = false, menBehindBall = false)
        ),
        QuickStyle(
            "Tấn công áp sát",
            CmTeamInstructions(CmMentality.ATTACKING, CmPassingStyle.DIRECT, CmTacklingStyle.HARD, pressing = true, offsideTrap = true, counterAttack = false, menBehindBall = false)
        ),
        QuickStyle(
            "Kiểm soát bóng",
            CmTeamInstructions(CmMentality.ATTACKING, CmPassingStyle.SHORT, CmTacklingStyle.NORMAL, pressing = true, offsideTrap = false, counterAttack = false, menBehindBall = false)
        ),
        QuickStyle(
            "Phòng ngự phản công",
            CmTeamInstructions(CmMentality.DEFENSIVE, CmPassingStyle.DIRECT, CmTacklingStyle.NORMAL, pressing = false, offsideTrap = false, counterAttack = true, menBehindBall = false)
        ),
        QuickStyle(
            "Đổ bê tông",
            CmTeamInstructions(CmMentality.DEFENSIVE, CmPassingStyle.LONG_BALL, CmTacklingStyle.HARD, pressing = false, offsideTrap = false, counterAttack = true, menBehindBall = true)
        )
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var divisions: List<DivisionInfo> = emptyList()
    private var selectedDivIndex: Int = 0
    private var currentClubs: List<ClubInfo> = emptyList()
    private var homeClubIndex: Int = 0
    private var awayClubIndex: Int = 1

    private var presets: List<CmTacticPreset> = emptyList()
    private var homePresetIndex: Int = 0
    private var awayPresetIndex: Int = 0
    private var homeStyleIndex: Int = 0
    private var awayStyleIndex: Int = 0

    private var knockoutRules: Boolean = false
    private var useFixedSeed: Boolean = false
    private var isBatchRunning: Boolean = false

    private lateinit var engineStatusCard: TextView
    private lateinit var leagueRow: Button
    private lateinit var homeClubRow: Button
    private lateinit var homePresetRow: Button
    private lateinit var homeStyleRow: Button
    private lateinit var awayClubRow: Button
    private lateinit var awayPresetRow: Button
    private lateinit var awayStyleRow: Button
    private lateinit var commentaryRow: Button
    private lateinit var rulesRow: Button
    private lateinit var seedRow: Button
    private lateinit var batchButton: Button

    override fun screenTitle(): String = getString(R.string.qt_title)

    override fun buildContent(container: LinearLayout) {
        WorldCatalog.ensureLoaded(this)
        presets = TacticsRepository.loadAll(this)
        val defaultPresetIdx = presets.indexOfFirst { it.name == "442_default" }.coerceAtLeast(0)
        homePresetIndex = defaultPresetIdx
        awayPresetIndex = defaultPresetIdx

        val engDivs = WorldCatalog.divisionsForNation("ENG", includeExtra = true)
        val otherMajor = WorldCatalog.divisions.filter { it.nationCode != "ENG" && it.tier == 1 }.take(15)
        divisions = (engDivs + otherMajor).distinctBy { it.id }
        selectedDivIndex = divisions.indexOfFirst { it.id == "d_61_7" }.coerceAtLeast(0)
        loadClubsForSelectedDivision()

        val proto = NativeMatchBridge.safeProtocolVersion()
        val engineText = if (NativeMatchBridge.isAvailable()) {
            "Lõi Rust V4 sẵn sàng (Giao thức v$proto). Mặc định mở sẵn giải Ngoại hạng Anh để thử nghiệm nhanh."
        } else {
            "Chế độ mô phỏng dự phòng Kotlin (chưa nạp tệp .so). Mặc định mở sẵn giải Ngoại hạng Anh."
        }
        engineStatusCard = TalkBackHelpers.makeInfoCard(this, "Trạng thái phòng thử nghiệm", engineText)
        container.addView(engineStatusCard)

        leagueRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_league), "") {
            pickDivision()
        }
        container.addView(leagueRow)

        container.addView(TalkBackHelpers.makeHeading(this, "Đội chủ nhà", 18f))
        homeClubRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_home_club), "") {
            pickClub(isHome = true)
        }
        container.addView(homeClubRow)

        homePresetRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_home_formation), "") {
            pickPreset(isHome = true)
        }
        container.addView(homePresetRow)

        homeStyleRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_home_style), "") {
            pickStyle(isHome = true)
        }
        container.addView(homeStyleRow)

        container.addView(TalkBackHelpers.makeHeading(this, "Đội khách", 18f))
        awayClubRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_away_club), "") {
            pickClub(isHome = false)
        }
        container.addView(awayClubRow)

        awayPresetRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_away_formation), "") {
            pickPreset(isHome = false)
        }
        container.addView(awayPresetRow)

        awayStyleRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_away_style), "") {
            pickStyle(isHome = false)
        }
        container.addView(awayStyleRow)

        container.addView(TalkBackHelpers.makeHeading(this, "Tùy chọn trận đấu", 18f))
        commentaryRow = TalkBackHelpers.makeValueRow(this, getString(R.string.match_commentary_level), "") {
            pickCommentaryLevel()
        }
        container.addView(commentaryRow)

        rulesRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_rules), "") {
            pickRulesMode()
        }
        container.addView(rulesRow)

        seedRow = TalkBackHelpers.makeValueRow(this, getString(R.string.qt_seed), "") {
            pickSeedMode()
        }
        container.addView(seedRow)

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.qt_start_match), R.color.bg_button_primary) {
                launchQuickMatch()
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.qt_random_pair), R.color.bg_button) {
                randomizeClubPair()
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.qt_preview_lineup), R.color.bg_surface) {
                previewOptimalLineups()
            }
        )

        batchButton = TalkBackHelpers.makeActionButton(this, getString(R.string.qt_batch_20), R.color.bg_surface) {
            runBatch20Calibration()
        }
        container.addView(batchButton)

        refreshAllRows()
    }

    private fun loadClubsForSelectedDivision() {
        val div = divisions.getOrNull(selectedDivIndex)
        currentClubs = if (div != null) {
            WorldCatalog.clubsForDivision(div.id).sortedBy { it.name }
        } else {
            emptyList()
        }
        homeClubIndex = 0
        awayClubIndex = if (currentClubs.size > 1) 1 else 0
    }

    private fun refreshAllRows() {
        val div = divisions.getOrNull(selectedDivIndex)
        val divLabel = if (div != null) "${div.nameVi} (${div.nationCode})" else "Chưa có dữ liệu"
        TalkBackHelpers.updateValueRow(leagueRow, getString(R.string.qt_league), divLabel)

        val homeName = currentClubs.getOrNull(homeClubIndex)?.name ?: "Chưa chọn"
        val awayName = currentClubs.getOrNull(awayClubIndex)?.name ?: "Chưa chọn"
        TalkBackHelpers.updateValueRow(homeClubRow, getString(R.string.qt_home_club), homeName)
        TalkBackHelpers.updateValueRow(awayClubRow, getString(R.string.qt_away_club), awayName)

        val hp = presets.getOrNull(homePresetIndex)
        val ap = presets.getOrNull(awayPresetIndex)
        TalkBackHelpers.updateValueRow(homePresetRow, getString(R.string.qt_home_formation), hp?.displayNameVi ?: "4-4-2")
        TalkBackHelpers.updateValueRow(awayPresetRow, getString(R.string.qt_away_formation), ap?.displayNameVi ?: "4-4-2")

        TalkBackHelpers.updateValueRow(homeStyleRow, getString(R.string.qt_home_style), quickStyles[homeStyleIndex].labelVi)
        TalkBackHelpers.updateValueRow(awayStyleRow, getString(R.string.qt_away_style), quickStyles[awayStyleIndex].labelVi)

        val commLevel = store.loadMatch().commentaryLevel
        TalkBackHelpers.updateValueRow(commentaryRow, getString(R.string.match_commentary_level), commLevel.labelVi)

        val rulesLabel = if (knockoutRules) "Loại trực tiếp (Hiệp phụ + Luân lưu)" else "Giải VĐQG (90 phút)"
        TalkBackHelpers.updateValueRow(rulesRow, getString(R.string.qt_rules), rulesLabel)

        val seedLabel = if (useFixedSeed) "Seed cố định (123456789)" else "Ngẫu nhiên mỗi trận"
        TalkBackHelpers.updateValueRow(seedRow, getString(R.string.qt_seed), seedLabel)
    }

    private fun pickDivision() {
        val labels = divisions.map { "${it.nameVi} (${it.nationCode})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.qt_league))
            .setSingleChoiceItems(labels, selectedDivIndex) { dialog, which ->
                selectedDivIndex = which
                loadClubsForSelectedDivision()
                refreshAllRows()
                TalkBackHelpers.announce(leagueRow, "Đã chọn giải ${labels[which]}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickClub(isHome: Boolean) {
        if (currentClubs.isEmpty()) return
        val labels = currentClubs.map { it.name }.toTypedArray()
        val cur = if (isHome) homeClubIndex else awayClubIndex
        AlertDialog.Builder(this)
            .setTitle(if (isHome) getString(R.string.qt_home_club) else getString(R.string.qt_away_club))
            .setSingleChoiceItems(labels, cur.coerceIn(0, labels.lastIndex)) { dialog, which ->
                if (isHome) homeClubIndex = which else awayClubIndex = which
                refreshAllRows()
                TalkBackHelpers.announce(if (isHome) homeClubRow else awayClubRow, "Đã chọn ${labels[which]}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickPreset(isHome: Boolean) {
        if (presets.isEmpty()) return
        val labels = presets.map { "${it.displayNameVi} (${it.formationSummary()})" }.toTypedArray()
        val cur = if (isHome) homePresetIndex else awayPresetIndex
        AlertDialog.Builder(this)
            .setTitle(if (isHome) getString(R.string.qt_home_formation) else getString(R.string.qt_away_formation))
            .setSingleChoiceItems(labels, cur.coerceIn(0, labels.lastIndex)) { dialog, which ->
                if (isHome) homePresetIndex = which else awayPresetIndex = which
                refreshAllRows()
                TalkBackHelpers.announce(if (isHome) homePresetRow else awayPresetRow, "Đã chọn sơ đồ ${labels[which]}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickStyle(isHome: Boolean) {
        val labels = quickStyles.map { it.labelVi }.toTypedArray()
        val cur = if (isHome) homeStyleIndex else awayStyleIndex
        AlertDialog.Builder(this)
            .setTitle(if (isHome) getString(R.string.qt_home_style) else getString(R.string.qt_away_style))
            .setSingleChoiceItems(labels, cur) { dialog, which ->
                if (isHome) homeStyleIndex = which else awayStyleIndex = which
                refreshAllRows()
                TalkBackHelpers.announce(if (isHome) homeStyleRow else awayStyleRow, "Đã chọn chiến thuật ${labels[which]}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickCommentaryLevel() {
        val levels = CommentaryLevel.entries.toTypedArray()
        val labels = levels.map { it.labelVi }.toTypedArray()
        val cur = levels.indexOf(store.loadMatch().commentaryLevel).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.match_commentary_level))
            .setSingleChoiceItems(labels, cur) { dialog, which ->
                val cfg = store.loadMatch()
                store.saveMatch(cfg.copy(commentaryLevel = levels[which]))
                refreshAllRows()
                TalkBackHelpers.announce(commentaryRow, "Đã chọn mức bình luận ${labels[which]}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickRulesMode() {
        val labels = arrayOf("Giải VĐQG (90 phút)", "Loại trực tiếp (Hiệp phụ + Luân lưu)")
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.qt_rules))
            .setSingleChoiceItems(labels, if (knockoutRules) 1 else 0) { dialog, which ->
                knockoutRules = which == 1
                refreshAllRows()
                TalkBackHelpers.announce(rulesRow, "Đã chọn ${labels[which]}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickSeedMode() {
        val labels = arrayOf("Ngẫu nhiên mỗi trận", "Seed cố định (123456789)")
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.qt_seed))
            .setSingleChoiceItems(labels, if (useFixedSeed) 1 else 0) { dialog, which ->
                useFixedSeed = which == 1
                refreshAllRows()
                TalkBackHelpers.announce(seedRow, "Đã chọn ${labels[which]}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun randomizeClubPair() {
        if (currentClubs.size < 2) return
        val rng = Random(System.currentTimeMillis())
        val first = rng.nextInt(currentClubs.size)
        var second = rng.nextInt(currentClubs.size)
        if (second == first) second = (first + 1) % currentClubs.size
        homeClubIndex = first
        awayClubIndex = second
        refreshAllRows()
        TalkBackHelpers.announce(
            engineStatusCard,
            "Đã chọn ngẫu nhiên: ${currentClubs[homeClubIndex].name} gặp ${currentClubs[awayClubIndex].name}"
        )
    }

    private fun selectedClubPair(): Pair<ClubInfo, ClubInfo>? {
        val home = currentClubs.getOrNull(homeClubIndex)
        val away = currentClubs.getOrNull(awayClubIndex)
        if (home == null || away == null) return null
        if (home.id == away.id) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.qt_title))
                .setMessage("Vui lòng chọn hai câu lạc bộ khác nhau.")
                .setPositiveButton(getString(R.string.ng_close), null)
                .show()
            return null
        }
        return home to away
    }

    private fun previewOptimalLineups() {
        val pair = selectedClubPair() ?: return
        val (home, away) = pair
        val homeId = home.id.removePrefix("c_").toIntOrNull() ?: return
        val awayId = away.id.removePrefix("c_").toIntOrNull() ?: return
        val homePreset = presets.getOrNull(homePresetIndex) ?: return
        val awayPreset = presets.getOrNull(awayPresetIndex) ?: return

        try {
            AppLogger.i("QUICK_TEST", "Preview lineup: home=${home.name}($homeId) away=${away.name}($awayId)")
            val homeSquad = PlayerDatabase.getSquadForClub(this, homeId)
            val awaySquad = PlayerDatabase.getSquadForClub(this, awayId)
            val homePick = TacticsRepository.autoPickLineup(homePreset, homeSquad, 7)
            val awayPick = TacticsRepository.autoPickLineup(awayPreset, awaySquad, 7)
            val homeMap = homeSquad.associateBy { it.id }
            val awayMap = awaySquad.associateBy { it.id }

            val text = buildString {
                append("${home.name} (${homePreset.displayNameVi} — ${quickStyles[homeStyleIndex].labelVi}):\n")
                homePick.first.forEachIndexed { idx, pid ->
                    val p = homeMap[pid]
                    val role = homePreset.slots.getOrNull(idx)?.roleLabelVi() ?: "Vị trí ${idx + 1}"
                    if (p != null) append("  ${idx + 1}. $role: ${p.displayName} (CA ${p.ca})\n")
                }
                append("\n${away.name} (${awayPreset.displayNameVi} — ${quickStyles[awayStyleIndex].labelVi}):\n")
                awayPick.first.forEachIndexed { idx, pid ->
                    val p = awayMap[pid]
                    val role = awayPreset.slots.getOrNull(idx)?.roleLabelVi() ?: "Vị trí ${idx + 1}"
                    if (p != null) append("  ${idx + 1}. $role: ${p.displayName} (CA ${p.ca})\n")
                }
            }
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.qt_preview_lineup))
                .setMessage(text)
                .setPositiveButton(getString(R.string.ng_close), null)
                .show()
        } catch (t: Throwable) {
            AppLogger.e("QUICK_TEST", "Failed to preview optimal lineups", t)
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.qt_preview_lineup))
                .setMessage("Không thể nạp đội hình: ${t.javaClass.simpleName}: ${t.message ?: "Lỗi không xác định"}")
                .setPositiveButton(getString(R.string.ng_close), null)
                .show()
        }
    }

    private fun launchQuickMatch() {
        val pair = selectedClubPair() ?: return
        val (home, away) = pair
        val homeId = home.id.removePrefix("c_").toIntOrNull() ?: return
        val awayId = away.id.removePrefix("c_").toIntOrNull() ?: return
        val homePreset = presets.getOrNull(homePresetIndex)?.name ?: "442_default"
        val awayPreset = presets.getOrNull(awayPresetIndex)?.name ?: "442_default"
        val homeFlags = quickStyles[homeStyleIndex].instructions.toTeamFlags()
        val awayFlags = quickStyles[awayStyleIndex].instructions.toTeamFlags()

        val intent = Intent(this, LiveMatchActivity::class.java).apply {
            putExtra(LiveMatchActivity.EXTRA_CAREER_ID, "quick_test")
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, homeId)
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, home.name)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, awayId)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, away.name)
            putExtra(LiveMatchActivity.EXTRA_HOME_PRESET, homePreset)
            putExtra(LiveMatchActivity.EXTRA_AWAY_PRESET, awayPreset)
            putExtra(LiveMatchActivity.EXTRA_HOME_FLAGS, homeFlags)
            putExtra(LiveMatchActivity.EXTRA_AWAY_FLAGS, awayFlags)
            putExtra(LiveMatchActivity.EXTRA_KNOCKOUT, knockoutRules)
            if (useFixedSeed) {
                putExtra(LiveMatchActivity.EXTRA_FIXED_SEED, 123456789L)
            }
        }
        AppLogger.i("QUICK_TEST", "Launch match: ${home.name}($homeId) [$homePreset] vs ${away.name}($awayId) [$awayPreset], knockout=$knockoutRules, fixedSeed=$useFixedSeed")
        startActivity(intent)
    }

    private fun runBatch20Calibration() {
        if (isBatchRunning) return
        val pair = selectedClubPair() ?: return
        val (home, away) = pair
        val homeId = home.id.removePrefix("c_").toIntOrNull() ?: return
        val awayId = away.id.removePrefix("c_").toIntOrNull() ?: return
        val homePreset = presets.getOrNull(homePresetIndex)?.name ?: "442_default"
        val awayPreset = presets.getOrNull(awayPresetIndex)?.name ?: "442_default"
        val homeInstr = quickStyles[homeStyleIndex].instructions
        val awayInstr = quickStyles[awayStyleIndex].instructions
        val baseSeed = if (useFixedSeed) 123456789L else System.currentTimeMillis()

        isBatchRunning = true
        batchButton.isEnabled = false
        batchButton.text = "Đang chạy kiểm chuẩn 20 trận..."
        TalkBackHelpers.announce(batchButton, "Đang chạy nhanh 20 trận kiểm chuẩn giữa ${home.name} và ${away.name}")

        executor.execute {
            val startMs = SystemClock.elapsedRealtime()
            val matchCount = 20
            var homeWins = 0
            var draws = 0
            var awayWins = 0
            var totalHomeGoals = 0
            var totalAwayGoals = 0
            var totalHomeShots = 0
            var totalAwayShots = 0
            var completedCount = 0
            var engineLabel = "Lõi Rust V4 FastBatch"

            if (NativeMatchBridge.isAvailable()) {
                val arr = JSONArray()
                for (i in 0 until matchCount) {
                    val b = MatchInputBuilder.prepareMatch(
                        context = this,
                        careerId = "",
                        homeClubId = homeId,
                        homeClubName = home.name,
                        awayClubId = awayId,
                        awayClubName = away.name,
                        homePresetOverride = homePreset,
                        awayPresetOverride = awayPreset,
                        homeInstructionsOverride = homeInstr,
                        awayInstructionsOverride = awayInstr,
                        knockoutRules = knockoutRules,
                        fixedSeed = baseSeed + i,
                        fastBatchMode = true,
                        aiHomeManager = true
                    )
                    arr.put(JSONObject(b.matchInputJson))
                }
                val raw = runCatching { NativeMatchBridge.nativeSimulateBatchJson(arr.toString()) }.getOrNull()
                val parsed = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
                val results = parsed?.optJSONArray("results")
                if (results != null && results.length() > 0) {
                    for (i in 0 until results.length()) {
                        val res = results.optJSONObject(i) ?: continue
                        if (!res.optBoolean("ok", true)) continue
                        val sum = res.optJSONObject("summary") ?: continue
                        val h = sum.optJSONObject("home") ?: continue
                        val a = sum.optJSONObject("away") ?: continue
                        val hg = h.optInt("goals", 0)
                        val ag = a.optInt("goals", 0)
                        totalHomeGoals += hg
                        totalAwayGoals += ag
                        totalHomeShots += h.optInt("shots", 0)
                        totalAwayShots += a.optInt("shots", 0)
                        completedCount++
                        when {
                            hg > ag -> homeWins++
                            hg < ag -> awayWins++
                            else -> draws++
                        }
                    }
                } else {
                    engineLabel = "Chế độ dự phòng (lỗi batch)"
                }
            } else {
                engineLabel = "Chế độ mô phỏng dự phòng Kotlin"
                val rng = Random(baseSeed)
                val baseBundle = MatchInputBuilder.prepareMatch(
                    context = this,
                    careerId = "",
                    homeClubId = homeId,
                    homeClubName = home.name,
                    awayClubId = awayId,
                    awayClubName = away.name,
                    homePresetOverride = homePreset,
                    awayPresetOverride = awayPreset,
                    homeInstructionsOverride = homeInstr,
                    awayInstructionsOverride = awayInstr,
                    knockoutRules = knockoutRules,
                    fixedSeed = baseSeed,
                    fastBatchMode = true,
                    aiHomeManager = true
                )
                val hCa = baseBundle.homePlayers.filter { it.onPitch }.map { it.ca }.average()
                val aCa = baseBundle.awayPlayers.filter { it.onPitch }.map { it.ca }.average()
                val bias = ((hCa - aCa) / 40.0).coerceIn(-0.4, 0.4)
                for (i in 0 until matchCount) {
                    val hg = (rng.nextInt(4) + if (rng.nextDouble() < (0.35 + bias)) 1 else 0).coerceAtLeast(0)
                    val ag = (rng.nextInt(4) + if (rng.nextDouble() < (0.35 - bias)) 1 else 0).coerceAtLeast(0)
                    totalHomeGoals += hg
                    totalAwayGoals += ag
                    totalHomeShots += 8 + rng.nextInt(10)
                    totalAwayShots += 7 + rng.nextInt(10)
                    completedCount++
                    when {
                        hg > ag -> homeWins++
                        hg < ag -> awayWins++
                        else -> draws++
                    }
                }
            }

            val elapsed = SystemClock.elapsedRealtime() - startMs
            val divisor = completedCount.coerceAtLeast(1)
            AppLogger.metric("QUICK_TEST", "batch_20", "engine=$engineLabel completed=$completedCount/$matchCount elapsed=${elapsed}ms W=$homeWins D=$draws L=$awayWins goals=$totalHomeGoals-$totalAwayGoals shots=$totalHomeShots-$totalAwayShots")
            val avgHg = totalHomeGoals.toDouble() / divisor
            val avgAg = totalAwayGoals.toDouble() / divisor
            val avgHs = totalHomeShots.toDouble() / divisor
            val avgAs = totalAwayShots.toDouble() / divisor

            val report = buildString {
                append("${home.name} đối đầu ${away.name} ($completedCount/$matchCount trận hợp lệ)\n")
                append("Chế độ lõi: $engineLabel\n")
                append("Thời gian chạy: ${elapsed} ms\n\n")
                append("${home.name} thắng: $homeWins trận\n")
                append("Hòa: $draws trận\n")
                append("${away.name} thắng: $awayWins trận\n\n")
                append(String.format(Locale.US, "Bàn thắng trung bình: %.2f — %.2f\n", avgHg, avgAg))
                append(String.format(Locale.US, "Cú sút trung bình: %.1f — %.1f", avgHs, avgAs))
            }

            mainHandler.post {
                isBatchRunning = false
                batchButton.isEnabled = true
                batchButton.text = getString(R.string.qt_batch_20)
                if (!isFinishing) {
                    AlertDialog.Builder(this)
                        .setTitle("Kết quả kiểm chuẩn 20 trận")
                        .setMessage(report)
                        .setPositiveButton(getString(R.string.ng_close), null)
                        .show()
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
