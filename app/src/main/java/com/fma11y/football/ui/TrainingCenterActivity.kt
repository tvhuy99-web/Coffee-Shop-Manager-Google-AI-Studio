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
import com.fma11y.football.ai.AiBrainEngine
import com.fma11y.football.ai.WeeklyTrainingPlan
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.LeagueEngine
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.TrainingDevelopmentEngine
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.TrainingIntensity

class TrainingCenterActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_DIVISION_ID = "extra_division_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private lateinit var devEngine: TrainingDevelopmentEngine
    private lateinit var aiBrain: AiBrainEngine
    private lateinit var playerState: PlayerStateStore
    private lateinit var headingView: TextView
    private lateinit var contentContainer: LinearLayout

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Giáo án tuần", "Tập cá nhân", "Nhóm cố vấn", "Báo cáo tháng")
    private var activeTabIndex = 0
    private var selectedTierFilter = CareerWorldDb.TIER_FIRST

    private var careerId: String = ""
    private var userClubId: Int = -1
    private var divisionId: String = ""
    private var currentYear: Int = 2026
    private var currentMonth: Int = 8
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        divisionId = intent.getStringExtra(EXTRA_DIVISION_ID) ?: ""
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 8)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, 0)
        activeTabIndex = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, tabTitles.lastIndex)

        devEngine = TrainingDevelopmentEngine(this, careerId)
        aiBrain = AiBrainEngine(this, careerId)
        playerState = PlayerStateStore(this, careerId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@TrainingCenterActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val clubName = if (userClubId > 0) WorldCatalog.clubNameByIntId(userClubId) else "Câu lạc bộ"
        headingView = TalkBackHelpers.makeHeading(this, "Trung tâm Tập luyện & Phát triển — $clubName")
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
            setBackgroundColor(ContextCompat.getColor(this@TrainingCenterActivity, R.color.bg_surface))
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
                minHeight = TalkBackHelpers.dp(this@TrainingCenterActivity, 48)
                val px = TalkBackHelpers.dp(this@TrainingCenterActivity, 14)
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
                TalkBackHelpers.makeInfoCard(this, "Chưa chọn câu lạc bộ", "Bạn cần dẫn dắt một câu lạc bộ để quản lý tập luyện.")
            )
            return
        }
        val coaching = devEngine.computeCoachingRating(userClubId)
        val appliedTitle = aiBrain.getAppliedTrainingTitle().ifBlank { "Giáo án cân bằng toàn diện (Mặc định)" }
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Tổng quan Đào tạo CLB",
                "${coaching.summaryVi}\nGiáo án tuần đang áp dụng: $appliedTitle"
            )
        )

        when (activeTabIndex) {
            0 -> renderWeeklyPlanTab()
            1 -> renderIndividualTab()
            2 -> renderMentoringTab()
            3 -> renderMonthlyReportTab()
        }
    }

    private fun renderWeeklyPlanTab() {
        val seasonYear = if (currentMonth >= 7) currentYear else (currentYear - 1).coerceAtLeast(2026)
        val seasonState = if (divisionId.isNotBlank()) {
            runCatching { LeagueEngine(this, careerId).loadOrCreateDivision(divisionId, seasonYear) }.getOrNull()
        } else {
            null
        }
        val bb = aiBrain.buildClubBlackboard(userClubId, currentYear, currentMonth, currentDay, currentEpochDay, seasonState)
        val proposed = aiBrain.proposeWeeklyTraining(bb, currentEpochDay)

        val propBody = "Đề xuất: ${proposed.titleVi}\nCường độ: ${proposed.intensityVi}\nTrọng tâm: ${proposed.focusVi}\nLý do: ${proposed.reasoningVi}"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Đề xuất của Trợ lý HLV (AiCore)", propBody))
        contentContainer.addView(
            TalkBackHelpers.makeActionButton(this, "Áp dụng ngay giáo án Trợ lý AI đề xuất", R.color.bg_button_primary) {
                aiBrain.saveAppliedTrainingPlan(proposed)
                TalkBackHelpers.announce(contentContainer, "Đã áp dụng giáo án tuần: ${proposed.titleVi}")
                renderCurrentTab()
            }
        )

        val allTemplates = listOf(
            Triple("BALANCED_DEVELOPMENT", "Giáo án cân bằng toàn diện", "Cân bằng kỹ thuật, quyết định và thể lực (tốc độ phát triển 105%, rủi ro chấn thương chuẩn)."),
            Triple("PRE_SEASON_SHARPNESS", "Tiền mùa giải — Cảm giác bóng & Thể lực", "Nâng nhanh Match Sharpness, Tăng tốc, Tốc độ và Thể lực (tốc độ 105%)."),
            Triple("CONGESTED_RECOVERY", "Hồi phục & Giảm tải lịch dày", "Ưu tiên hồi thể lực, giảm 55% nguy cơ chấn thương sân tập; tập nhẹ chiến thuật (tốc độ 65%)."),
            Triple("TACTICAL_PREP", "Chuẩn bị chiến thuật & Trận cầu đinh", "Tăng Phán đoán, Quyết định, Chọn vị trí, Đồng đội và Chạy chỗ (tốc độ 95%)."),
            Triple("PHYSICAL_INTENSE", "Rèn thể chất cường độ cao", "Tăng mạnh Tăng tốc, Tốc độ, Sức mạnh, Thể lực (tốc độ 120%, tăng rủi ro mỏi cơ và chấn thương).")
        )
        val activeCode = aiBrain.getAppliedTrainingCode()
        allTemplates.forEach { (code, title, desc) ->
            val selected = code == activeCode
            val prefix = if (selected) "[ĐANG ÁP DỤNG] " else ""
            val btn = TalkBackHelpers.makeActionButton(
                this,
                "$prefix$title\n$desc",
                if (selected) R.color.bg_button_primary else R.color.bg_surface
            ) {
                aiBrain.saveAppliedTrainingPlan(
                    WeeklyTrainingPlan(
                        templateCode = code,
                        titleVi = title,
                        intensityVi = "",
                        focusVi = desc,
                        reasoningVi = "HLV tự chọn",
                        weekEpochDay = currentEpochDay
                    )
                )
                TalkBackHelpers.announce(contentContainer, "Đã chuyển sang $title")
                renderCurrentTab()
            }
            contentContainer.addView(btn)
        }
    }

    private fun renderIndividualTab() {
        contentContainer.addView(
            TalkBackHelpers.makeActionButton(this, "Trợ lý AI tự gán giáo án cá nhân tối ưu cho cả 3 đội", R.color.bg_button_primary) {
                val count = devEngine.autoAssignFocusesForSquad(userClubId)
                TalkBackHelpers.announce(contentContainer, "Trợ lý AI đã tự động thiết lập giáo án cá nhân và cường độ tập cho $count cầu thủ.")
                renderCurrentTab()
            }
        )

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
                        TalkBackHelpers.announce(contentContainer, "Đang xem tập cá nhân của ${tierOptions[which].second}")
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )

        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        val devMap = CareerWorldDb.getDevelopmentStatesMap()
        val squad = PlayerDatabase.getSquadForClubByTier(this, userClubId, selectedTierFilter)
            .filterNot { playerState.isReleased(it.id) }
            .sortedByDescending { it.pa - it.ca }

        if (squad.isEmpty()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Không có cầu thủ", "Không có cầu thủ nào trong $currentLabel."))
            return
        }

        squad.forEach { p ->
            val st = devMap[p.id]
            val focusSpec = devEngine.getFocusSpec(st?.individualFocus ?: "BALANCED")
            val intensity = st?.intensity ?: TrainingIntensity.NORMAL
            val age = (currentYear - p.birthYear).coerceIn(15, 45)
            val deltaMap = devEngine.getLastDeltaMap(p.id)
            val deltaTag = if (deltaMap.isNotEmpty()) {
                val sum = deltaMap.values.sum()
                if (sum >= 0) " • Tiến bộ: ▲ +$sum" else " • Biến động: ▼ $sum"
            } else {
                ""
            }
            val label = "${p.displayName} (${p.positionLabelVi}, $age tuổi) • CA ${p.ca} / PA ${p.pa}$deltaTag\n" +
                "Giáo án: ${focusSpec.nameVi} • Cường độ: ${intensity.labelVi}"
            val btn = TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                showPlayerTrainingDialog(p)
            }
            contentContainer.addView(btn)
        }
    }

    private fun showPlayerTrainingDialog(p: PlayerSummary) {
        val actions = arrayOf(
            "Chọn giáo án tập cá nhân",
            "Đổi cường độ tập (Nhẹ / Tiêu chuẩn / Gấp đôi)",
            "Mở hồ sơ cầu thủ"
        )
        AlertDialog.Builder(this)
            .setTitle("${p.displayName} (${p.positionLabelVi}) • CA ${p.ca}/${p.pa}")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> showFocusPickerDialog(p)
                    1 -> showIntensityPickerDialog(p)
                    2 -> openPlayerProfile(p.id)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showFocusPickerDialog(p: PlayerSummary) {
        val isGk = p.positionLabelVi.startsWith("TM")
        val focuses = TrainingDevelopmentEngine.loadIndividualFocuses(this)
            .filter { it.code == "BALANCED" || it.isGoalkeeper == isGk }
        val labels = focuses.map { "${it.nameVi}\n${it.descriptionVi}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn giáo án cá nhân cho ${p.displayName}")
            .setItems(labels) { _, which ->
                val chosen = focuses[which]
                devEngine.setIndividualFocus(p.id, chosen.code)
                TalkBackHelpers.announce(contentContainer, "Đã giao giáo án ${chosen.nameVi} cho ${p.displayName}.")
                renderCurrentTab()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showIntensityPickerDialog(p: PlayerSummary) {
        val items = TrainingIntensity.entries
        val labels = items.map { it.labelVi }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Cường độ tập luyện của ${p.displayName}")
            .setItems(labels) { _, which ->
                val chosen = items[which]
                devEngine.setTrainingIntensity(p.id, chosen)
                TalkBackHelpers.announce(contentContainer, "Đã đặt cường độ ${chosen.labelVi} cho ${p.displayName}.")
                renderCurrentTab()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun renderMentoringTab() {
        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        val devMap = CareerWorldDb.getDevelopmentStatesMap()
        val firstTeam = PlayerDatabase.getSquadForClubByTier(this, userClubId, CareerWorldDb.TIER_FIRST)
            .filterNot { playerState.isReleased(it.id) }
        val u21Team = PlayerDatabase.getSquadForClubByTier(this, userClubId, CareerWorldDb.TIER_U21)
            .filterNot { playerState.isReleased(it.id) }
        val u18Team = PlayerDatabase.getSquadForClubByTier(this, userClubId, CareerWorldDb.TIER_U18)
            .filterNot { playerState.isReleased(it.id) }

        val mentors = firstTeam.filter { (currentYear - it.birthYear) >= 25 }.sortedByDescending { it.ca }
        val mentees = (firstTeam + u21Team + u18Team)
            .distinctBy { it.id }
            .filter { (currentYear - it.birthYear) <= 22 }
            .sortedByDescending { it.pa }

        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Quy tắc Cố vấn đàn anh (Mentoring)",
                "Ghép 1 cầu thủ kỳ cựu Đội chính (≥ 25 tuổi) kèm cầu thủ trẻ (≤ 22 tuổi) để truyền Tính chuyên nghiệp, Quyết tâm và Tham vọng mỗi tháng. Lưu ý: tránh chọn đàn anh có Tính chuyên nghiệp dưới 10."
            )
        )

        if (mentees.isEmpty()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Không có cầu thủ trẻ", "CLB hiện chưa có cầu thủ dưới 22 tuổi để ghép cố vấn."))
            return
        }

        val mentorById = mentors.associateBy { it.id }
        mentees.take(24).forEach { youth ->
            val st = devMap[youth.id]
            val currentMentor = st?.mentorId?.let { mentorById[it] }
            val age = (currentYear - youth.birthYear).coerceIn(15, 22)
            val mentorLabel = if (currentMentor != null) {
                "Đàn anh kèm: ${currentMentor.displayName}"
            } else {
                "Chưa có đàn anh kèm"
            }
            val label = "${youth.displayName} (${youth.positionLabelVi}, $age tuổi, PA ${youth.pa})\n$mentorLabel"
            val btn = TalkBackHelpers.makeActionButton(
                this,
                label,
                if (currentMentor != null) R.color.bg_button else R.color.bg_surface
            ) {
                showMentorPickerDialog(youth, mentors)
            }
            contentContainer.addView(btn)
        }
    }

    private fun showMentorPickerDialog(youth: PlayerSummary, mentors: List<PlayerSummary>) {
        if (mentors.isEmpty()) {
            TalkBackHelpers.announce(contentContainer, "Đội chính chưa có cầu thủ kỳ cựu từ 25 tuổi trở lên để làm cố vấn.")
            return
        }
        val options = mutableListOf<Pair<String, Int>>()
        options.add("Gỡ bỏ cố vấn (Không kèm)" to -1)
        mentors.forEach { m ->
            val detail = PlayerDatabase.getPlayerDetail(this, m.id)
            val prof = PlayerFormatters.attrValue(detail?.personality ?: ByteArray(0), 5)
            val det = PlayerFormatters.attrValue(detail?.personality ?: ByteArray(0), 2)
            val warn = if (prof < 10) " [CẢNH BÁO: Chuyên nghiệp thấp]" else ""
            options.add("${m.displayName} (${m.positionLabelVi}) • Chuyên nghiệp $prof, Quyết tâm $det$warn" to m.id)
        }
        val labels = options.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn đàn anh kèm ${youth.displayName}")
            .setItems(labels) { _, which ->
                val chosenId = options[which].second
                if (chosenId <= 0) {
                    devEngine.setMentor(youth.id, -1)
                    TalkBackHelpers.announce(contentContainer, "Đã gỡ cố vấn cho ${youth.displayName}.")
                    renderCurrentTab()
                } else {
                    val mDetail = PlayerDatabase.getPlayerDetail(this, chosenId)
                    val prof = PlayerFormatters.attrValue(mDetail?.personality ?: ByteArray(0), 5)
                    val mName = mDetail?.summary?.displayName ?: "Cầu thủ kỳ cựu"
                    if (prof < 10) {
                        AlertDialog.Builder(this)
                            .setTitle("Cảnh báo tính cách đàn anh")
                            .setMessage("$mName có chỉ số Tính chuyên nghiệp thấp ($prof/20). Ghép kèm có thể làm giảm tốc độ phát triển của ${youth.displayName}. Bạn vẫn muốn xác nhận?")
                            .setPositiveButton("Vẫn ghép") { _, _ ->
                                devEngine.setMentor(youth.id, chosenId)
                                TalkBackHelpers.announce(contentContainer, "Đã ghép $mName kèm ${youth.displayName}.")
                                renderCurrentTab()
                            }
                            .setNegativeButton(getString(R.string.cancel), null)
                            .show()
                    } else {
                        devEngine.setMentor(youth.id, chosenId)
                        TalkBackHelpers.announce(contentContainer, "Đã ghép $mName làm cố vấn cho ${youth.displayName}.")
                        renderCurrentTab()
                    }
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun renderMonthlyReportTab() {
        val highlights = devEngine.buildMonthlyHighlights(userClubId, currentYear)
        if (highlights.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có biến động chỉ số mới",
                    "Các cầu thủ đang tích lũy điểm tập luyện hằng tuần. Khi bạn tiếp tục sự nghiệp qua các tuần và sang đầu tháng mới, báo cáo tăng/giảm chỉ số sẽ hiển thị chi tiết tại đây."
                )
            )
            return
        }
        highlights.forEach { h ->
            val attrsLine = if (h.changedAttrsVi.isNotEmpty()) {
                "\nBiến động: ${h.changedAttrsVi.joinToString(", ")}"
            } else {
                ""
            }
            val label = "${h.displayName} (${h.positionVi}, ${h.age} tuổi, ${h.tierLabelVi}) • CA ${h.ca}/${h.pa}\n" +
                "${h.noteVi}$attrsLine"
            val bg = when {
                h.netChange > 0 -> R.color.bg_button_primary
                h.netChange < 0 -> R.color.bg_button_danger
                else -> R.color.bg_surface
            }
            val btn = TalkBackHelpers.makeActionButton(this, label, bg) {
                openPlayerProfile(h.playerId)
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
