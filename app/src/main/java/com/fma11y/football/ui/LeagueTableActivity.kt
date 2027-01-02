package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CalendarDataRepository
import com.fma11y.football.data.AttendedFixtureRecord
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.LeagueEngine
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.LeagueRulesSummary
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.LeagueStandingRow
import com.fma11y.football.model.LeagueTableMode
import java.util.Locale

class LeagueTableActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_DIVISION_ID = "extra_division_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_SEASON_YEAR = "extra_season_year"
        const val EXTRA_CURRENT_EPOCH_DAY = "extra_current_epoch_day"
    }

    private lateinit var leagueEngine: LeagueEngine
    private var careerId: String = ""
    private var userClubId: Int = -1
    private var activeDivisionId: String = ""
    private var activeSquadTier: String = CareerWorldDb.TIER_FIRST
    private var seasonYear: Int = 2026
    private var currentEpochDay: Int = 0

    private lateinit var seasonState: LeagueSeasonState
    private lateinit var rulesSummary: LeagueRulesSummary

    private lateinit var headingView: TextView
    private lateinit var divisionPickerButton: Button
    private lateinit var tierFirstBtn: Button
    private lateinit var tierU21Btn: Button
    private lateinit var tierU18Btn: Button
    private lateinit var contentContainer: LinearLayout
    private val tabButtons = mutableListOf<Button>()

    private var activeTab = 0
    private var activeTableMode = LeagueTableMode.OVERALL
    private var activeStatCategory = 0
    private var activeRound = 1

    private val tabTitles = listOf("Bảng xếp hạng", "Thống kê", "Kết quả vòng", "Luật & Lịch sử")
    private val statCategories = arrayOf(
        "Vua phá lưới",
        "Vua kiến tạo",
        "Điểm trung bình cao nhất",
        "Thủ môn giữ sạch lưới",
        "Thẻ phạt nhiều nhất"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        seasonYear = intent.getIntExtra(EXTRA_SEASON_YEAR, 2026)
        currentEpochDay = intent.getIntExtra(EXTRA_CURRENT_EPOCH_DAY, 0)
        val reqDiv = intent.getStringExtra(EXTRA_DIVISION_ID).orEmpty()
        activeDivisionId = reqDiv.ifBlank {
            WorldCatalog.clubById("c_$userClubId")?.divisionId
                ?: WorldCatalog.divisions.firstOrNull()?.id.orEmpty()
        }

        leagueEngine = LeagueEngine(this, careerId)
        loadDivisionData(activeDivisionId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@LeagueTableActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        headingView = TalkBackHelpers.makeHeading(this, "Bảng xếp hạng giải đấu")
        root.addView(headingView)

        divisionPickerButton = TalkBackHelpers.makeValueRow(this, "Giải đấu đang xem", seasonState.divisionName) {
            showNationPickerDialog()
        }
        root.addView(divisionPickerButton)

        val tierRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    TalkBackHelpers.dp(this@LeagueTableActivity, 8),
                    0,
                    TalkBackHelpers.dp(this@LeagueTableActivity, 8),
                    TalkBackHelpers.dp(this@LeagueTableActivity, 4)
                )
            }
        }
        tierFirstBtn = TalkBackHelpers.makeActionButton(this, "Đội chính", R.color.bg_surface) {
            switchLeagueTier(CareerWorldDb.TIER_FIRST, "Đội chính")
        }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(4, 4, 4, 4) } }
        tierU21Btn = TalkBackHelpers.makeActionButton(this, "Đội U21", R.color.bg_surface) {
            switchLeagueTier(CareerWorldDb.TIER_U21, "Đội U21")
        }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(4, 4, 4, 4) } }
        tierU18Btn = TalkBackHelpers.makeActionButton(this, "Đội U18", R.color.bg_surface) {
            switchLeagueTier(CareerWorldDb.TIER_U18, "Đội U18")
        }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(4, 4, 4, 4) } }
        tierRow.addView(tierFirstBtn)
        tierRow.addView(tierU21Btn)
        tierRow.addView(tierU18Btn)
        root.addView(tierRow)
        refreshTierButtons()

        root.addView(buildTopTabBar())

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                finish()
            }
        )

        setContentView(root)
        selectTab(0, announce = false)
    }

    private fun switchLeagueTier(tier: String, labelVi: String) {
        if (activeSquadTier == tier) return
        activeSquadTier = tier
        loadDivisionData(activeDivisionId)
        refreshTierButtons()
        renderActiveTab()
        TalkBackHelpers.announce(headingView, "Đã chuyển sang bảng xếp hạng $labelVi: ${seasonState.divisionName}")
    }

    private fun refreshTierButtons() {
        val active = ContextCompat.getColor(this, R.color.bg_button_primary)
        val idle = ContextCompat.getColor(this, R.color.bg_surface)
        tierFirstBtn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_FIRST) active else idle)
        tierU21Btn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_U21) active else idle)
        tierU18Btn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_U18) active else idle)
    }

    private fun loadDivisionData(divisionId: String) {
        activeDivisionId = divisionId
        seasonState = leagueEngine.loadOrCreateDivision(divisionId, seasonYear, activeSquadTier)
        val userDiv = WorldCatalog.clubById("c_$userClubId")?.divisionId
        if (currentEpochDay > 0 && (divisionId != userDiv || activeSquadTier != CareerWorldDb.TIER_FIRST)) {
            leagueEngine.simulatePastFixtures(seasonState, -1, currentEpochDay, CareerWorldDb.getAttendedFixtureIdsForDay(this, careerId, currentEpochDay))
        }
        val divInfo = WorldCatalog.divisionById(divisionId)
        rulesSummary = CalendarDataRepository.getLeagueRules(
            this,
            divisionId,
            seasonState.divisionName,
            divInfo?.tier ?: 1,
            seasonState.clubIds.size
        )
        val lastPlayedRound = seasonState.fixtures.filter { it.played }.maxOfOrNull { it.round } ?: 1
        activeRound = lastPlayedRound.coerceIn(1, seasonState.totalRounds.coerceAtLeast(1))
    }

    private fun buildTopTabBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(this@LeagueTableActivity, R.color.bg_surface))
        }
        tabTitles.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 12.5f
                gravity = Gravity.CENTER
                minHeight = TalkBackHelpers.dp(this@LeagueTableActivity, 52)
                setPadding(
                    TalkBackHelpers.dp(this@LeagueTableActivity, 4),
                    TalkBackHelpers.dp(this@LeagueTableActivity, 6),
                    TalkBackHelpers.dp(this@LeagueTableActivity, 4),
                    TalkBackHelpers.dp(this@LeagueTableActivity, 6)
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { selectTab(idx, announce = true) }
            }
            tabButtons.add(btn)
            bar.addView(btn)
        }
        return bar
    }

    private fun selectTab(index: Int, announce: Boolean) {
        activeTab = index
        tabButtons.forEachIndexed { i, btn ->
            val sel = i == index
            btn.isSelected = sel
            btn.setBackgroundColor(ContextCompat.getColor(this, if (sel) R.color.bg_button_primary else R.color.bg_surface))
            btn.setTextColor(ContextCompat.getColor(this, if (sel) R.color.text_primary else R.color.text_secondary))
            btn.contentDescription = "${tabTitles[i]}, Tab ${i + 1} trên ${tabTitles.size}"
            ViewCompat.setStateDescription(btn, if (sel) "Đang chọn" else "Chưa chọn")
        }
        renderActiveTab()
        if (announce) {
            TalkBackHelpers.announce(headingView, "Đã chuyển sang ${tabTitles[index]}")
        }
    }

    private fun renderActiveTab() {
        TalkBackHelpers.updateValueRow(divisionPickerButton, "Giải đấu đang xem", seasonState.divisionName)
        contentContainer.removeAllViews()
        when (activeTab) {
            0 -> renderStandingsTab()
            1 -> renderPlayerStatsTab()
            2 -> renderRoundResultsTab()
            3 -> renderRulesAndHistoryTab()
        }
    }

    private fun renderStandingsTab() {
        val modeBtn = TalkBackHelpers.makeValueRow(this, "Chế độ bảng xếp hạng", activeTableMode.labelVi) {
            showTableModeDialog()
        }
        contentContainer.addView(modeBtn)

        val rows = leagueEngine.computeStandings(seasonState, rulesSummary, activeTableMode)
        if (rows.isEmpty()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Chưa có dữ liệu", "Giải đấu này chưa có câu lạc bộ."))
            return
        }

        val myRow = rows.firstOrNull { it.clubId == userClubId }
        if (myRow != null) {
            val formStr = if (myRow.form.isEmpty()) "Chưa đấu" else myRow.form.joinToString("-")
            val summary = "CLB của bạn: Hạng ${myRow.position}/${rows.size} • ${myRow.pts} điểm (${myRow.played} trận, ${myRow.won}T ${myRow.drawn}H ${myRow.lost}B, HS ${formatSigned(myRow.gd)}). Phong độ: $formStr."
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Vị trí hiện tại của bạn", summary))
        }

        rows.forEach { row ->
            val isMine = row.clubId == userClubId
            val zonePrefix = if (row.zoneTag.isNotBlank()) "[${row.zoneTag}] " else ""
            val mineSuffix = if (isMine) " (Đội bạn)" else ""
            val text = formatStandingRowText(row, zonePrefix, mineSuffix)
            val bg = if (isMine) R.color.bg_button_primary else R.color.bg_surface
            val btn = TalkBackHelpers.makeActionButton(this, text, bg) {
                showClubDetailDialog(row)
            }
            btn.contentDescription = formatStandingRowSpoken(row, mineSuffix)
            contentContainer.addView(btn)
        }
    }

    private fun formatStandingRowText(row: LeagueStandingRow, zonePrefix: String, mineSuffix: String): String {
        val formStr = if (row.form.isEmpty()) "-" else row.form.joinToString("-")
        return when (activeTableMode) {
            LeagueTableMode.HOME ->
                "${row.position}. $zonePrefix${row.clubName}$mineSuffix — ${row.homePts} đ (${row.homePlayed} tr sân nhà: ${row.homeWon}T ${row.homeDrawn}H ${row.homeLost}B, ${row.homeGf}-${row.homeGa})"
            LeagueTableMode.AWAY ->
                "${row.position}. $zonePrefix${row.clubName}$mineSuffix — ${row.awayPts} đ (${row.awayPlayed} tr sân khách: ${row.awayWon}T ${row.awayDrawn}H ${row.awayLost}B, ${row.awayGf}-${row.awayGa})"
            LeagueTableMode.FORM_5 ->
                "${row.position}. ${row.clubName}$mineSuffix — ${row.pts} đ / 5 trận (${row.won}T ${row.drawn}H ${row.lost}B, HS ${formatSigned(row.gd)}) • $formStr"
            LeagueTableMode.XG_TABLE -> {
                val delta = row.pts - row.xPts
                String.format(
                    Locale.US,
                    "%d. %s%s — xPts %.1f (Thực: %d đ, Chênh %+.1f) • xG %.1f - xGA %.1f",
                    row.position, row.clubName, mineSuffix, row.xPts, row.pts, delta, row.xgFor, row.xgAgainst
                )
            }
            LeagueTableMode.OVERALL ->
                "${row.position}. $zonePrefix${row.clubName}$mineSuffix — ${row.pts} đ (${row.played} tr, ${row.won}T ${row.drawn}H ${row.lost}B, ${row.gf}-${row.ga}, HS ${formatSigned(row.gd)}) • $formStr"
        }
    }

    private fun formatStandingRowSpoken(row: LeagueStandingRow, mineSuffix: String): String {
        val zoneSpoken = if (row.zoneTag.isNotBlank()) "Nhóm ${row.zoneTag}. " else ""
        return when (activeTableMode) {
            LeagueTableMode.XG_TABLE -> String.format(
                Locale.US,
                "Hạng %d. %s%s. Điểm kỳ vọng %.1f, điểm thực tế %d, bàn thắng kỳ vọng %.1f, bàn thua kỳ vọng %.1f.",
                row.position, row.clubName, mineSuffix, row.xPts, row.pts, row.xgFor, row.xgAgainst
            )
            else -> "Hạng ${row.position}. $zoneSpoken${row.clubName}$mineSuffix. ${row.pts} điểm sau ${row.played} trận, thắng ${row.won}, hòa ${row.drawn}, thua ${row.lost}, hiệu số ${formatSigned(row.gd)}."
        }
    }

    private fun showClubDetailDialog(row: LeagueStandingRow) {
        val nextFx = leagueEngine.getNextFixtureForClub(seasonState, row.clubId)
        val nextLine = if (nextFx != null) {
            val isH = nextFx.homeClubId == row.clubId
            val opp = if (isH) nextFx.awayName else nextFx.homeName
            val venue = if (isH) "Sân nhà" else "Sân khách"
            "Vòng ${nextFx.round} (${nextFx.dateLabelVi}): gặp $opp ($venue)"
        } else {
            "Đã hoàn tất lịch đấu mùa giải"
        }
        val clubMeta = WorldCatalog.clubById("c_${row.clubId}")
        val pred = clubMeta?.mediaPrediction ?: "Chưa rõ"
        val formStr = if (row.form.isEmpty()) "Chưa thi đấu" else row.form.joinToString(" - ")
        val msg = "Vị trí hiện tại: Hạng ${row.position} ${if (row.zoneTag.isNotBlank()) "(${row.zoneTag})" else ""}\n" +
            "Dự đoán đầu mùa: $pred\n" +
            "Tổng thành tích: ${row.pts} điểm (${row.played} trận, ${row.won}T ${row.drawn}H ${row.lost}B, ${row.gf}-${row.ga}, HS ${formatSigned(row.gd)})\n" +
            "Sân nhà: ${row.homePts} điểm (${row.homeWon}T ${row.homeDrawn}H ${row.homeLost}B, ${row.homeGf}-${row.homeGa})\n" +
            "Sân khách: ${row.awayPts} điểm (${row.awayWon}T ${row.awayDrawn}H ${row.awayLost}B, ${row.awayGf}-${row.awayGa})\n" +
            String.format(Locale.US, "Bàn thắng kỳ vọng: xG %.1f • xGA %.1f • xPts %.1f\n", row.xgFor, row.xgAgainst, row.xPts) +
            "Phong độ 5 trận: $formStr\n" +
            "Trận kế tiếp: $nextLine"

        AlertDialog.Builder(this)
            .setTitle(row.clubName)
            .setMessage(msg)
            .setPositiveButton("Xem đội hình CLB") { _, _ ->
                val intent = Intent(this, SquadListActivity::class.java).apply {
                    val squadMode = when (activeSquadTier) {
                        CareerWorldDb.TIER_U21 -> SquadListActivity.MODE_U21
                        CareerWorldDb.TIER_U18 -> SquadListActivity.MODE_U18
                        else -> SquadListActivity.MODE_FIRST_TEAM
                    }
                    putExtra(SquadListActivity.EXTRA_MODE, squadMode)
                    putExtra(SquadListActivity.EXTRA_CAREER_ID, careerId)
                    putExtra(SquadListActivity.EXTRA_CLUB_ID, row.clubId)
                    putExtra(SquadListActivity.EXTRA_CLUB_NAME, row.clubName)
                }
                startActivity(intent)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun renderPlayerStatsTab() {
        val catBtn = TalkBackHelpers.makeValueRow(this, "Bảng xếp hạng cá nhân", statCategories[activeStatCategory]) {
            AlertDialog.Builder(this)
                .setTitle("Chọn hạng mục thống kê")
                .setSingleChoiceItems(statCategories, activeStatCategory) { d, which ->
                    activeStatCategory = which
                    renderActiveTab()
                    d.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
        contentContainer.addView(catBtn)

        val stats = seasonState.playerStats.values.filter { it.appearances > 0 }
        if (stats.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có thống kê cầu thủ",
                    "Thống kê Vua phá lưới, Kiến tạo và Điểm trung bình sẽ tự động cập nhật sau khi vòng đấu đầu tiên diễn ra."
                )
            )
            return
        }

        val sorted = when (activeStatCategory) {
            0 -> stats.filter { it.goals > 0 }.sortedWith(compareByDescending<com.fma11y.football.model.LeaguePlayerStat> { it.goals }.thenBy { it.appearances })
            1 -> stats.filter { it.assists > 0 }.sortedWith(compareByDescending<com.fma11y.football.model.LeaguePlayerStat> { it.assists }.thenBy { it.appearances })
            2 -> stats.sortedByDescending { it.avgRating }
            3 -> stats.filter { it.cleanSheets > 0 }.sortedByDescending { it.cleanSheets }
            else -> stats.filter { it.yellowCards + it.redCards > 0 }.sortedByDescending { it.redCards * 3 + it.yellowCards }
        }.take(25)

        if (sorted.isEmpty()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, statCategories[activeStatCategory], "Chưa có cầu thủ nào ghi nhận chỉ số này."))
            return
        }

        sorted.forEachIndexed { idx, st ->
            val metric = when (activeStatCategory) {
                0 -> "${st.goals} bàn (${st.appearances} trận)"
                1 -> "${st.assists} kiến tạo (${st.appearances} trận)"
                2 -> String.format(Locale.US, "Điểm TB %.2f (%d trận)", st.avgRating, st.appearances)
                3 -> "${st.cleanSheets} trận giữ sạch lưới (${st.appearances} trận)"
                else -> "${st.yellowCards} thẻ vàng, ${st.redCards} thẻ đỏ (${st.appearances} trận)"
            }
            val rowText = "${idx + 1}. ${st.playerName} (${st.clubName}) — $metric"
            val btn = TalkBackHelpers.makeActionButton(this, rowText, R.color.bg_surface) {
                val intent = Intent(this, PlayerProfileActivity::class.java).apply {
                    putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, st.playerId)
                    putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
                    putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, userClubId)
                }
                startActivity(intent)
            }
            btn.contentDescription = "Hạng ${idx + 1}. ${st.playerName}, câu lạc bộ ${st.clubName}, $metric."
            contentContainer.addView(btn)
        }
    }

    private fun renderRoundResultsTab() {
        val roundBtn = TalkBackHelpers.makeValueRow(this, "Chọn vòng đấu", "Vòng $activeRound / ${seasonState.totalRounds}") {
            val labels = (1..seasonState.totalRounds).map { r ->
                val sample = seasonState.fixtures.firstOrNull { it.round == r }
                val playedCnt = seasonState.fixtures.count { it.round == r && it.played }
                val datePart = sample?.dateLabelVi ?: ""
                "Vòng $r ($datePart) — Đã đấu: $playedCnt trận"
            }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Chọn vòng đấu")
                .setSingleChoiceItems(labels, (activeRound - 1).coerceIn(0, labels.lastIndex)) { d, which ->
                    activeRound = which + 1
                    renderActiveTab()
                    d.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
        contentContainer.addView(roundBtn)

        val roundFx = seasonState.fixtures.filter { it.round == activeRound }
        if (roundFx.isEmpty()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Vòng $activeRound", "Không có trận đấu nào."))
            return
        }

        roundFx.forEach { fx ->
            val isMine = fx.homeClubId == userClubId || fx.awayClubId == userClubId
            val scorePart = if (fx.played) "${fx.homeGoals} - ${fx.awayGoals}" else "vs (Chưa đấu)"
            val text = "${fx.homeName} $scorePart ${fx.awayName}\n${fx.dateLabelVi}"
            val bg = if (isMine) R.color.bg_button_primary else R.color.bg_surface
            val btn = TalkBackHelpers.makeActionButton(this, text, bg) {
                val sb = StringBuilder()
                sb.append("Vòng ${fx.round} • ${fx.dateLabelVi}\n")
                sb.append("${fx.homeName} $scorePart ${fx.awayName}\n")
                if (fx.played) {
                    sb.append(String.format(Locale.US, "Bàn thắng kỳ vọng: xG %.2f - %.2f\n", fx.homeXg, fx.awayXg))
                    if (fx.scorersHome.isNotEmpty()) sb.append("\nGhi bàn (${fx.homeName}): ${fx.scorersHome.joinToString(", ")}")
                    if (fx.scorersAway.isNotEmpty()) sb.append("\nGhi bàn (${fx.awayName}): ${fx.scorersAway.joinToString(", ")}")
                } else {
                    sb.append("\nTrận đấu chưa diễn ra.")
                }
                val dlg = AlertDialog.Builder(this)
                    .setTitle("Chi tiết trận đấu")
                    .setMessage(sb.toString())
                    .setNegativeButton(getString(R.string.ng_close), null)
                if (fx.played) {
                    dlg.setPositiveButton("Xem lại trận đấu (Replay TTS)") { _, _ ->
                        val seed = if (fx.matchSeed != 0L) fx.matchSeed else ((fx.id.hashCode().toLong() * 7919L + fx.epochDay.toLong()) and 0x7FFF_FFFF_FFFF_FFFFL)
                        val intent = Intent(this, LiveMatchActivity::class.java).apply {
                            putExtra(LiveMatchActivity.EXTRA_CAREER_ID, careerId)
                            putExtra(LiveMatchActivity.EXTRA_FIXTURE_ID, fx.id)
                            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, fx.homeClubId)
                            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, fx.homeName)
                            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, fx.awayClubId)
                            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, fx.awayName)
                            putExtra(LiveMatchActivity.EXTRA_SQUAD_TIER, activeSquadTier)
                            putExtra(LiveMatchActivity.EXTRA_FIXED_SEED, seed)
                            putExtra(LiveMatchActivity.EXTRA_KNOCKOUT, false)
                            putExtra(LiveMatchActivity.EXTRA_REPLAY_MODE, true)
                        }
                        startActivity(intent)
                    }
                } else if (careerId.isNotBlank() && (!isMine || activeSquadTier != CareerWorldDb.TIER_FIRST)) {
                    val alreadyAttended = CareerWorldDb.isFixtureAttended(this, careerId, fx.id)
                    val attendLabel = if (alreadyAttended) "Hủy đăng ký dự khán" else "Dự khán trực tiếp trận này"
                    dlg.setPositiveButton(attendLabel) { _, _ ->
                        if (alreadyAttended) {
                            CareerWorldDb.removeAttendedFixture(this, careerId, fx.id)
                            TalkBackHelpers.announce(contentContainer, "Đã hủy dự khán trận ${fx.homeName} gặp ${fx.awayName}.")
                        } else {
                            val seed = if (fx.matchSeed != 0L) fx.matchSeed else ((fx.id.hashCode().toLong() * 7919L + fx.epochDay.toLong()) and 0x7FFF_FFFF_FFFF_FFFFL)
                            CareerWorldDb.setAttendedFixture(
                                this,
                                careerId,
                                AttendedFixtureRecord(
                                    fixtureId = fx.id,
                                    competitionType = "LEAGUE",
                                    competitionId = fx.divisionId,
                                    squadTier = activeSquadTier,
                                    epochDay = fx.epochDay,
                                    homeClubId = fx.homeClubId,
                                    awayClubId = fx.awayClubId,
                                    homeName = fx.homeName,
                                    awayName = fx.awayName,
                                    competitionLabel = "Vòng ${fx.round}",
                                    knockout = false,
                                    matchSeed = seed
                                )
                            )
                            TalkBackHelpers.announce(contentContainer, "Đã đăng ký dự khán trực tiếp trận ${fx.homeName} gặp ${fx.awayName} vào ${fx.dateLabelVi}.")
                        }
                    }
                }
                dlg.show()
            }
            contentContainer.addView(btn)
        }
    }

    private fun renderRulesAndHistoryTab() {
        val legsText = when (rulesSummary.legs) {
            1 -> "vòng tròn 1 lượt"
            2 -> "vòng tròn 2 lượt (lượt đi – lượt về)"
            else -> "vòng tròn ${rulesSummary.legs} lượt"
        }

        val structureSb = StringBuilder()
        structureSb.append("Bộ quy tắc áp dụng: ${rulesSummary.ruleSourceLabel}\n")
        structureSb.append("Số đội tham dự: ${rulesSummary.clubCount} CLB • $legsText • Tổng ${rulesSummary.totalRounds} vòng\n")
        if (rulesSummary.seasonWindowVi.isNotBlank()) {
            structureSb.append("Khung mùa giải: ${rulesSummary.seasonWindowVi}\n")
        }
        if (rulesSummary.prizeUnitGbp > 0) {
            val formattedPrize = String.format(Locale.US, "%,d", rulesSummary.prizeUnitGbp)
            structureSb.append("Mức thưởng phân hạng: £$formattedPrize / bậc xếp hạng\n")
        }
        structureSb.append("Lịch thi đấu: Dùng ngày thi đấu thật 1993–2050 và tự động kế thừa quy tắc năm 2050 cho các mùa giải dài hạn về sau.")
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(this, "1. Cấu trúc giải đấu — ${rulesSummary.divisionName}", structureSb.toString())
        )

        val promoSb = StringBuilder()
        promoSb.append("Thứ tự phân hạng khi bằng điểm:\n")
        rulesSummary.tiebreakersVi.forEachIndexed { idx, tb ->
            promoSb.append("  ${idx + 1}. $tb\n")
        }
        promoSb.append("\nVùng phân hạng & Thăng xuống hạng:\n")
        if (rulesSummary.tier == 1) {
            if (rulesSummary.clSpots > 0) promoSb.append("• Hạng 1–${rulesSummary.clSpots}: Dự Cúp C1 châu lục\n")
            if (rulesSummary.elSpots > 0) promoSb.append("• Hạng ${rulesSummary.clSpots + 1}–${rulesSummary.clSpots + rulesSummary.elSpots}: Dự Cúp C2 châu lục\n")
        } else {
            if (rulesSummary.promoSpots > 0) promoSb.append("• Hạng 1–${rulesSummary.promoSpots}: Thăng hạng trực tiếp\n")
            if (rulesSummary.playoffSpots > 0) promoSb.append("• Hạng ${rulesSummary.promoSpots + 1}–${rulesSummary.promoSpots + rulesSummary.playoffSpots}: Đá Play-off thăng hạng\n")
        }
        if (rulesSummary.relegPlayoffSpots > 0) {
            promoSb.append("• ${rulesSummary.relegPlayoffSpots} đội áp chót vùng nguy hiểm: Đá Play-off trụ hạng\n")
        }
        if (rulesSummary.relegationSpots > 0) {
            promoSb.append("• ${rulesSummary.relegationSpots} đội cuối bảng: Xuống hạng trực tiếp")
        } else if (rulesSummary.relegPlayoffSpots == 0) {
            promoSb.append("• Không có suất xuống hạng trực tiếp ở giải này")
        }
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(this, "2. Luật phân hạng & Thăng xuống hạng", promoSb.toString().trim())
        )

        val twText = if (rulesSummary.transferWindowsVi.isNotEmpty()) {
            rulesSummary.transferWindowsVi.joinToString("\n• ", prefix = "• ")
        } else {
            "• Theo lịch chuyển nhượng chuẩn FIFA (Hè & Đông)"
        }
        val regSb = StringBuilder()
        regSb.append("Kỳ chuyển nhượng:\n$twText\n\n")
        if (rulesSummary.registrationRuleVi.isNotBlank()) {
            regSb.append("Quy định đăng ký & Ngoại binh:\n• ${rulesSummary.registrationRuleVi}\n\n")
        }
        if (rulesSummary.disciplineRuleVi.isNotBlank()) {
            regSb.append("Kỷ luật thẻ phạt:\n• ${rulesSummary.disciplineRuleVi}")
        }
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(this, "3. Chuyển nhượng, Đăng ký & Kỷ luật", regSb.toString().trim())
        )

        if (rulesSummary.cupSummaryVi.isNotBlank()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(this, "4. Thể thức Cúp Quốc gia", rulesSummary.cupSummaryVi)
            )
        }

        val champions = CalendarDataRepository.getPastChampionsForDivision(this, activeDivisionId, 15)
        if (champions.isNotEmpty()) {
            val histText = champions.joinToString("\n") { (yr, name) -> "• Năm $yr: $name" }
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Lịch sử các nhà vô địch gần đây", histText))
        }
    }

    private fun showTableModeDialog() {
        val modes = LeagueTableMode.entries
        val labels = modes.map { it.labelVi }.toTypedArray()
        val idx = modes.indexOf(activeTableMode).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Chế độ xem Bảng xếp hạng")
            .setSingleChoiceItems(labels, idx) { d, which ->
                activeTableMode = modes[which]
                renderActiveTab()
                TalkBackHelpers.announce(headingView, "Đang xem bảng xếp hạng chế độ ${activeTableMode.labelVi}")
                d.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showNationPickerDialog() {
        val nations = WorldCatalog.playableNations.sortedBy { it.nameVi }
        val labels = nations.map { it.nameVi }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn quốc gia")
            .setItems(labels) { _, which ->
                val nation = nations[which]
                val divs = WorldCatalog.divisionsForNation(nation.code, includeExtra = true)
                if (divs.isEmpty()) return@setItems
                val divLabels = divs.map { "${it.nameVi} (Hạng ${it.tier})" }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Chọn giải đấu — ${nation.nameVi}")
                    .setItems(divLabels) { _, dIdx ->
                        loadDivisionData(divs[dIdx].id)
                        renderActiveTab()
                        TalkBackHelpers.announce(headingView, "Đang xem giải ${seasonState.divisionName}")
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun formatSigned(v: Int): String = if (v > 0) "+$v" else "$v"
}
