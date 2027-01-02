package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerStore
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.InternationalTournamentEngine
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.model.InternationalFixture
import com.fma11y.football.model.InternationalTournamentInstance
import com.fma11y.football.model.InternationalWorldState
import com.fma11y.football.model.NationMeta
import java.util.Locale

class InternationalCenterActivity : BaseScreenActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private var careerId: String = ""
    private var currentYear: Int = 2026
    private var currentMonth: Int = 7
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 182
    private var activeTab: Int = 0
    private var selectedInstanceId: String = ""
    private var selectedFifaFilter: Int = 0

    private lateinit var intlEngine: InternationalTournamentEngine
    private lateinit var contentArea: LinearLayout
    private val tabButtons = mutableListOf<Button>()

    override fun screenTitle(): String = "Đội tuyển Quốc gia & Giải Quốc tế"

    override fun onCreate(savedInstanceState: Bundle?) {
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 7)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, InternationalTournamentEngine.toEpochDay(currentYear, currentMonth, currentDay))
        activeTab = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, 3)
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(this, careerId)
        }
        intlEngine = InternationalTournamentEngine(this, careerId)
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        if (::contentArea.isInitialized) {
            renderActiveTab(announce = false)
        }
    }

    override fun buildContent(container: LinearLayout) {
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = TalkBackHelpers.dp(this@InternationalCenterActivity, 10) }
        }
        val labels = listOf("Giải đấu", "Đội tuyển", "BXH FIFA", "Quy tắc")
        tabButtons.clear()
        labels.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = TalkBackHelpers.dp(this@InternationalCenterActivity, 50)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = TalkBackHelpers.dp(this@InternationalCenterActivity, 4)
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
        val career = CareerStore(this).loadAll().firstOrNull { it.id == careerId }
        val state = intlEngine.loadState(career)

        when (activeTab) {
            0 -> renderTournamentsTab(state)
            1 -> renderSquadTab(state)
            2 -> renderFifaRankingTab(state)
            else -> renderRulesAndHonorsTab(state)
        }

        if (announce) {
            val tabNames = listOf("Giải đấu và Lịch thi đấu", "Đội tuyển và Triệu tập", "Bảng xếp hạng FIFA", "Quy tắc giải và Sổ vàng")
            TalkBackHelpers.announce(contentArea, "Đã chuyển sang mục ${tabNames[activeTab]}")
        }
    }

    private fun renderTournamentsTab(state: InternationalWorldState) {
        val todayMatch = intlEngine.getTodayUserMatch(currentEpochDay)
        if (todayMatch != null) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Trận đấu Đội tuyển của bạn hôm nay",
                    "${todayMatch.competitionNameVi} ${todayMatch.editionYear} - ${todayMatch.stageNameVi}\n${todayMatch.homeNationName} gặp ${todayMatch.awayNationName} (${todayMatch.dateLabelVi})"
                )
            )
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "ĐÁ TRỰC TIẾP: ${todayMatch.homeNationName} vs ${todayMatch.awayNationName}",
                    R.color.bg_button_primary
                ) {
                    launchInternationalMatch(todayMatch, replay = false)
                }
            )
        }

        if (state.tournaments.isEmpty()) {
            val rules = InternationalTournamentEngine.loadRules(this)
            val upcoming = rules.take(6).joinToString("\n") { r ->
                "- ${r.nameVi}: Khởi tranh tháng ${r.startMonth} (chu kỳ ${r.cycleYears} năm, từ ${r.anchorYear})"
            }
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có giải đấu quốc tế nào khởi tranh",
                    "Các giải đấu quốc tế sẽ tự động khởi tranh đúng lịch khi bạn tiếp tục ngày thi đấu (ví dụ AFF Cup 2026 khởi tranh ngày 24/07/2026, FIFA Days tháng 9/10/11, Asian Cup 2027 tháng 1, SEA Games U23 tháng 12/2027).\n\nLịch dự kiến:\n$upcoming"
                )
            )
            return
        }

        val current = state.tournaments.firstOrNull { it.instanceId == selectedInstanceId } ?: state.tournaments.first()
        selectedInstanceId = current.instanceId

        contentArea.addView(
            TalkBackHelpers.makeActionButton(
                this,
                "Chọn giải đấu (${state.tournaments.size} giải): ${current.competitionNameVi} ${current.editionYear}",
                R.color.bg_button
            ) {
                val labels = state.tournaments.map { t ->
                    val statusVi = statusLabelVi(t.status)
                    "${t.competitionNameVi} ${t.editionYear} ($statusVi)"
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Chọn giải đấu quốc tế")
                    .setItems(labels) { _, which ->
                        selectedInstanceId = state.tournaments[which].instanceId
                        renderActiveTab(announce = true)
                    }
                    .setNegativeButton(getString(R.string.ng_close), null)
                    .show()
            }
        )

        val playedCount = current.fixtures.count { it.played }
        val statusSummary = buildString {
            append("Trạng thái: ").append(statusLabelVi(current.status))
            append(". Số đội tham dự: ").append(current.participatingCodes.size)
            append(". Tiến độ: ").append(playedCount).append("/").append(current.fixtures.size).append(" trận đã đá.")
            if (current.championName.isNotBlank()) {
                append("\nVô địch: ").append(current.championName).append(" | Á quân: ").append(current.runnerUpName)
            }
        }
        contentArea.addView(TalkBackHelpers.makeInfoCard(this, "${current.competitionNameVi} ${current.editionYear}", statusSummary))

        val rules = InternationalTournamentEngine.loadRules(this)
        val rule = rules.firstOrNull { it.id == current.competitionId }
        val nationsByCode = PlayerDatabase.getAllNationsMeta(this).associateBy { it.code }

        if (current.groups.isNotEmpty()) {
            contentArea.addView(TalkBackHelpers.makeHeading(this, "Bảng xếp hạng vòng bảng"))
            val tiebreakers = rule?.tiebreakers ?: listOf("points", "gd", "gf")
            for (gName in current.groups.keys) {
                val rows = intlEngine.computeGroupStandings(current, gName, tiebreakers, nationsByCode)
                val body = rows.mapIndexed { idx, r ->
                    "${idx + 1}. ${r.nationName} | Trận ${r.played} | T${r.won}-H${r.drawn}-B${r.lost} | HS ${if (r.gd >= 0) "+${r.gd}" else "${r.gd}"} | ${r.points} điểm"
                }.joinToString("\n")
                contentArea.addView(TalkBackHelpers.makeInfoCard(this, gName, body))
            }
        }

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Lịch thi đấu & Xem lại trận đấu (${current.fixtures.size} trận)"))
        val sortedFixtures = current.fixtures.sortedWith(compareBy<InternationalFixture> { it.epochDay }.thenBy { it.id })
        for (fx in sortedFixtures) {
            val scoreText = if (fx.played) fx.scoreLabel() else "Chưa đá (${fx.dateLabelVi})"
            val scorersText = if (fx.played && (fx.scorersHome.isNotEmpty() || fx.scorersAway.isNotEmpty())) {
                "\nGhi bàn: ${fx.scorersHome.joinToString(", ").ifBlank { "-" }} | ${fx.scorersAway.joinToString(", ").ifBlank { "-" }}"
            } else {
                ""
            }
            val label = "${fx.stageNameVi} (${fx.dateLabelVi})\n${fx.homeNationName} $scoreText ${fx.awayNationName}$scorersText"
            if (fx.played) {
                contentArea.addView(
                    TalkBackHelpers.makeActionButton(
                        this,
                        "[XEM LẠI] $label",
                        R.color.bg_surface
                    ) {
                        launchInternationalMatch(fx, replay = true)
                    }
                )
            } else {
                val isUserMatch = state.userNationalTeamCode.isNotBlank() &&
                    (fx.homeNationCode == state.userNationalTeamCode || fx.awayNationCode == state.userNationalTeamCode) &&
                    fx.epochDay <= currentEpochDay
                if (isUserMatch) {
                    contentArea.addView(
                        TalkBackHelpers.makeActionButton(
                            this,
                            "[ĐÁ TRỰC TIẾP] $label",
                            R.color.bg_button_primary
                        ) {
                            launchInternationalMatch(fx, replay = false)
                        }
                    )
                } else {
                    contentArea.addView(TalkBackHelpers.makeInfoCard(this, fx.stageNameVi, "${fx.homeNationName} vs ${fx.awayNationName} (${fx.dateLabelVi})"))
                }
            }
        }
    }

    private fun renderSquadTab(state: InternationalWorldState) {
        val allNations = PlayerDatabase.getAllNationsMeta(this)
        val userCode = state.userNationalTeamCode
        val userNation = allNations.firstOrNull { it.code == userCode }

        if (userNation == null) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa dẫn dắt Đội tuyển Quốc gia",
                    "Bạn hiện chưa nắm quyền đội tuyển quốc gia nào. Bạn có thể chọn một đội tuyển (ví dụ Việt Nam, Thái Lan, Nhật Bản, Anh...) để kiêm nhiệm triệu tập đội hình 26 cầu thủ và cầm quân trực tiếp ở các giải quốc tế."
                )
            )
            contentArea.addView(
                TalkBackHelpers.makeActionButton(this, "Chọn Đội tuyển Quốc gia để dẫn dắt", R.color.bg_button_primary) {
                    showPickNationalTeamDialog(allNations)
                }
            )
            return
        }

        val pts = state.fifaPointsByCode[userNation.code] ?: userNation.fifaPoints
        val rank = intlEngine.getFifaRankings(state).indexOfFirst { it.first.code == userNation.code } + 1
        contentArea.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Đội tuyển ${userNation.nameVi} (${userNation.code})",
                "Khu vực: ${userNation.continentLabelVi}. Hạng FIFA hiện tại: #$rank (${String.format(Locale.US, "%.1f", pts)} điểm)."
            )
        )

        val squadIds = intlEngine.resolveSquadIdsForNation(state, userNation.code, 0, 26, currentYear)
        intlEngine.saveState(state)
        val squadPlayers = PlayerDatabase.getPlayersByIds(this, squadIds)

        contentArea.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                "Tự động triệu tập 26 cầu thủ",
                R.color.bg_button_primary,
                {
                    val pool = PlayerDatabase.getEligiblePlayersForNation(this, userNation.id, 0, currentYear, 90)
                    val autoIds = intlEngine.autoPickBalancedSquad(pool, 26)
                    intlEngine.saveUserSquadSelection(userNation.code, autoIds, currentEpochDay)
                    renderActiveTab(announce = true)
                },
                "Đổi / Từ chức ĐTQG",
                R.color.bg_button,
                { showNationalTeamManageDialog(allNations) }
            )
        )

        contentArea.addView(
            TalkBackHelpers.makeActionButton(this, "Triệu tập bổ sung từ nguồn cầu thủ ${userNation.nameVi}", R.color.bg_surface) {
                showCallUpPoolDialog(userNation, squadIds)
            }
        )

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Danh sách triệu tập hiện tại (${squadPlayers.size}/26 cầu thủ)"))
        for (p in squadPlayers) {
            val age = (currentYear - p.birthYear).coerceIn(15, 45)
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "${p.displayName} | ${p.positionLabelVi} | $age tuổi | CA ${p.ca}",
                    R.color.bg_surface
                ) {
                    AlertDialog.Builder(this)
                        .setTitle(p.displayName)
                        .setMessage("Vị trí: ${p.positionLabelVi}\nTuổi: $age | CA: ${p.ca} | PA: ${p.pa}")
                        .setPositiveButton("Xem hồ sơ") { _, _ ->
                            val i = Intent(this, PlayerProfileActivity::class.java).apply {
                                putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, p.id)
                                putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
                            }
                            startActivity(i)
                        }
                        .setNegativeButton("Loại khỏi đợt tập trung") { _, _ ->
                            val updated = squadIds.filterNot { it == p.id }
                            intlEngine.saveUserSquadSelection(userNation.code, updated, currentEpochDay)
                            renderActiveTab(announce = true)
                        }
                        .setNeutralButton(getString(R.string.ng_close), null)
                        .show()
                }
            )
        }
    }

    private fun showCallUpPoolDialog(nation: NationMeta, currentSquadIds: List<Int>) {
        val pool = PlayerDatabase.getEligiblePlayersForNation(this, nation.id, 0, currentYear, 80)
            .filterNot { it.id in currentSquadIds }
        if (pool.isEmpty()) {
            TalkBackHelpers.announce(contentArea, "Không còn cầu thủ đủ điều kiện để triệu tập thêm.")
            return
        }
        val labels = pool.take(40).map { p ->
            val age = (currentYear - p.birthYear).coerceIn(15, 45)
            "${p.displayName} (${p.positionLabelVi}, $age tuổi, CA ${p.ca})"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Triệu tập bổ sung vào ĐT ${nation.nameVi}")
            .setItems(labels) { _, which ->
                val picked = pool[which]
                val updated = currentSquadIds.toMutableList()
                if (updated.size >= 26) updated.removeAt(updated.lastIndex)
                updated.add(picked.id)
                intlEngine.saveUserSquadSelection(nation.code, updated, currentEpochDay)
                renderActiveTab(announce = true)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showNationalTeamManageDialog(allNations: List<NationMeta>) {
        val options = arrayOf("Chuyển sang dẫn dắt Đội tuyển khác", "Từ chức HLV Đội tuyển Quốc gia")
        AlertDialog.Builder(this)
            .setTitle("Quản lý công việc Đội tuyển")
            .setItems(options) { _, which ->
                if (which == 0) {
                    showPickNationalTeamDialog(allNations)
                } else {
                    intlEngine.setUserNationalTeam("")
                    renderActiveTab(announce = true)
                }
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showPickNationalTeamDialog(allNations: List<NationMeta>) {
        val prioritized = allNations.sortedWith(
            compareByDescending<NationMeta> { it.code == "VIE" }
                .thenByDescending { it.code in InternationalTournamentEngine.ASEAN_CODES }
                .thenByDescending { it.fifaPoints }
        ).take(60)
        val labels = prioritized.map { "${it.nameVi} (${it.code}) - ${it.continentLabelVi}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn Đội tuyển Quốc gia")
            .setItems(labels) { _, which ->
                intlEngine.setUserNationalTeam(prioritized[which].code)
                renderActiveTab(announce = true)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun renderFifaRankingTab(state: InternationalWorldState) {
        val filterLabels = arrayOf(
            "Thế giới (Top 50)",
            "Đông Nam Á (AFF)",
            "Châu Á (AFC)",
            "Châu Âu (UEFA)",
            "Nam Mỹ (CONMEBOL)",
            "Châu Phi (CAF)",
            "Bắc Trung Mỹ & Caribe (CONCACAF)",
            "Châu Đại Dương (OFC)"
        )
        contentArea.addView(
            TalkBackHelpers.makeActionButton(
                this,
                "Bộ lọc khu vực: ${filterLabels[selectedFifaFilter]}",
                R.color.bg_button
            ) {
                AlertDialog.Builder(this)
                    .setTitle("Lọc bảng xếp hạng FIFA")
                    .setItems(filterLabels) { _, which ->
                        selectedFifaFilter = which
                        renderActiveTab(announce = true)
                    }
                    .setNegativeButton(getString(R.string.ng_close), null)
                    .show()
            }
        )

        val rows = when (selectedFifaFilter) {
            1 -> intlEngine.getFifaRankings(state, aseanOnly = true)
            2 -> intlEngine.getFifaRankings(state, continentFilter = 1)
            3 -> intlEngine.getFifaRankings(state, continentFilter = 2)
            4 -> intlEngine.getFifaRankings(state, continentFilter = 5)
            5 -> intlEngine.getFifaRankings(state, continentFilter = 0)
            6 -> intlEngine.getFifaRankings(state, continentFilter = 3)
            7 -> intlEngine.getFifaRankings(state, continentFilter = 4)
            else -> intlEngine.getFifaRankings(state).take(50)
        }

        val worldRankMap = intlEngine.getFifaRankings(state)
            .mapIndexed { idx, pair -> pair.first.code to (idx + 1) }
            .toMap()

        val sb = StringBuilder()
        rows.forEachIndexed { idx, (nation, pts) ->
            val worldRank = worldRankMap[nation.code] ?: (idx + 1)
            val marker = if (nation.code == state.userNationalTeamCode) " [ĐỘI CỦA BẠN]" else ""
            sb.append("${idx + 1}. ${nation.nameVi} (${nation.code})$marker - ${String.format(Locale.US, "%.1f", pts)} điểm (Hạng TG #$worldRank)\n")
        }
        contentArea.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Bảng xếp hạng FIFA - ${filterLabels[selectedFifaFilter]}",
                sb.toString().trim().ifBlank { "Chưa có dữ liệu bảng xếp hạng." }
            )
        )
    }

    private fun renderRulesAndHonorsTab(state: InternationalWorldState) {
        contentArea.addView(TalkBackHelpers.makeHeading(this, "Sổ vàng vô địch các giải quốc tế"))
        if (state.honors.isEmpty()) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có đội tuyển đăng quang",
                    "Sổ vàng sẽ tự động ghi nhận nhà vô địch và á quân ngay khi các giải đấu quốc tế kết thúc."
                )
            )
        } else {
            for (h in state.honors.take(25)) {
                contentArea.addView(
                    TalkBackHelpers.makeInfoCard(
                        this,
                        "${h.competitionNameVi} ${h.editionYear}",
                        "Vô địch: ${h.championName}\nÁ quân: ${h.runnerUpName}\nChung kết: ${h.finalScoreLabel}"
                    )
                )
            }
        }

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Quy tắc đầy đủ các giải đấu quốc tế & khu vực"))
        val rules = InternationalTournamentEngine.loadRules(this)
        for (r in rules) {
            val ageText = if (r.maxAge > 0) "Giới hạn U${r.maxAge}" else "Đội tuyển Quốc gia"
            val legText = if (r.knockoutLegs >= 2) "Loại trực tiếp 2 lượt (không bàn thắng sân khách)" else "Loại trực tiếp 1 lượt"
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "${r.nameVi} | Chu kỳ ${r.cycleYears} năm | $ageText",
                    R.color.bg_surface
                ) {
                    val detail = buildString {
                        append("Tên giải: ${r.nameVi}\n")
                        append("Chu kỳ: ${r.cycleYears} năm (mốc ${r.anchorYear}, khởi tranh tháng ${r.startMonth})\n")
                        append("Độ tuổi: $ageText | Danh sách đăng ký: ${r.squadSize} cầu thủ\n")
                        append("Thể thức loại trực tiếp: $legText\n")
                        append("Hệ số điểm FIFA: ${r.fifaWeight}\n\n")
                        append("Quy tắc chi tiết:\n${r.rulesSummaryVi}")
                    }
                    AlertDialog.Builder(this)
                        .setTitle(r.shortNameVi)
                        .setMessage(detail)
                        .setPositiveButton(getString(R.string.ng_close), null)
                        .show()
                }
            )
        }
    }

    private fun launchInternationalMatch(fx: InternationalFixture, replay: Boolean) {
        val state = intlEngine.loadState()
        val squadSize = InternationalTournamentEngine.loadRules(this).firstOrNull { it.id == fx.competitionId }?.squadSize ?: 26
        val homeIds = if (fx.homeSquadPlayerIds.isNotEmpty()) {
            fx.homeSquadPlayerIds.toIntArray()
        } else {
            intlEngine.resolveSquadIdsForNation(state, fx.homeNationCode, fx.maxAge, squadSize, fx.editionYear).toIntArray()
        }
        val awayIds = if (fx.awaySquadPlayerIds.isNotEmpty()) {
            fx.awaySquadPlayerIds.toIntArray()
        } else {
            intlEngine.resolveSquadIdsForNation(state, fx.awayNationCode, fx.maxAge, squadSize, fx.editionYear).toIntArray()
        }

        val userManagedId = when {
            state.userNationalTeamCode.equals(fx.homeNationCode, ignoreCase = true) -> 900000 + fx.homeNationId
            state.userNationalTeamCode.equals(fx.awayNationCode, ignoreCase = true) -> 900000 + fx.awayNationId
            else -> -1
        }
        val intent = Intent(this, LiveMatchActivity::class.java).apply {
            putExtra(LiveMatchActivity.EXTRA_CAREER_ID, careerId)
            putExtra(LiveMatchActivity.EXTRA_USER_CLUB_ID, userManagedId)
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, 900000 + fx.homeNationId)
            putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, fx.homeNationName)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, 900000 + fx.awayNationId)
            putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, fx.awayNationName)
            putExtra(LiveMatchActivity.EXTRA_KNOCKOUT, fx.knockoutRules)
            putExtra(LiveMatchActivity.EXTRA_FIXED_SEED, fx.matchSeed)
            putExtra(LiveMatchActivity.EXTRA_FIXTURE_ID, fx.id)
            putExtra(LiveMatchActivity.EXTRA_REPLAY_MODE, replay)
            if (!replay && userManagedId <= 0) {
                putExtra(LiveMatchActivity.EXTRA_SPECTATOR_MODE, true)
                putExtra(LiveMatchActivity.EXTRA_COMPETITION_TYPE, "INTERNATIONAL")
                putExtra(LiveMatchActivity.EXTRA_COMPETITION_ID, fx.competitionId)
            }
            putExtra(LiveMatchActivity.EXTRA_HOME_PLAYER_IDS, homeIds)
            putExtra(LiveMatchActivity.EXTRA_AWAY_PLAYER_IDS, awayIds)
            putExtra(LiveMatchActivity.EXTRA_COMPETITION_LABEL, "${fx.competitionNameVi} ${fx.editionYear} - ${fx.stageNameVi}")
            putExtra(LiveMatchActivity.EXTRA_INTL_FIXTURE_ID, fx.id)
        }
        startActivity(intent)
    }

    private fun statusLabelVi(status: String): String = when (status) {
        "PLAYOFF" -> "Đang đá Play-off"
        "GROUP_STAGE" -> "Đang đá Vòng bảng"
        "KNOCKOUT" -> "Đang đá Vòng loại trực tiếp"
        "FRIENDLY" -> "Đang diễn ra Giao hữu"
        "COMPLETED" -> "Đã kết thúc"
        else -> status
    }
}
