package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.ai.AiBrainEngine
import com.fma11y.football.ai.ClubBlackboard
import com.fma11y.football.ai.MatchImportance
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.LeagueEngine
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.PlayerFormatters

class AiAssistantActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_DIVISION_ID = "extra_division_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_BOARD_CONFIDENCE = "extra_board_confidence"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private lateinit var aiBrain: AiBrainEngine
    private lateinit var settingsStore: SettingsStore
    private lateinit var contentContainer: LinearLayout
    private val tabButtons = mutableListOf<Button>()

    private var careerId: String = ""
    private var userClubId: Int = -1
    private var divisionId: String = ""
    private var currentYear: Int = 2026
    private var currentMonth: Int = 8
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 0
    private var boardConfidence: Int = 72
    private var activeTabIndex: Int = 0
    private var selectedImportance: MatchImportance = MatchImportance.STANDARD
    private var blackboard: ClubBlackboard? = null

    private val tabLabels = listOf("Tổng quan CLB", "Đội hình tối ưu", "Tập luyện & Giao hữu", "Điều phối 3 cấp")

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
        boardConfidence = intent.getIntExtra(EXTRA_BOARD_CONFIDENCE, 72)
        activeTabIndex = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, tabLabels.lastIndex)

        aiBrain = AiBrainEngine(this, careerId)
        settingsStore = SettingsStore(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@AiAssistantActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.addView(TalkBackHelpers.makeHeading(this, "Cố vấn & Trợ lý AI (AiCore)"))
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
        rebuildBlackboard()
        selectTab(activeTabIndex, announceSwitch = false)
    }

    private fun rebuildBlackboard() {
        if (userClubId <= 0) {
            blackboard = null
            return
        }
        val seasonYear = if (currentMonth >= 6) currentYear else currentYear - 1
        val seasonState = if (divisionId.isNotBlank()) {
            runCatching { LeagueEngine(this, careerId).loadOrCreateDivision(divisionId, seasonYear, CareerWorldDb.TIER_FIRST) }.getOrNull()
        } else {
            null
        }
        val bb = aiBrain.buildClubBlackboard(
            clubId = userClubId,
            currentYear = currentYear,
            currentMonth = currentMonth,
            currentDay = currentDay,
            currentEpochDay = currentEpochDay,
            seasonState = seasonState,
            boardConfidence = boardConfidence
        )
        blackboard = bb
        selectedImportance = bb.schedule.nextMatchImportance
    }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@AiAssistantActivity, R.color.bg_surface))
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
        tabLabels.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                gravity = Gravity.CENTER
                textSize = 14f
                minHeight = TalkBackHelpers.dp(this@AiAssistantActivity, 48)
                val px = TalkBackHelpers.dp(this@AiAssistantActivity, 14)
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
        activeTabIndex = index.coerceIn(0, tabLabels.lastIndex)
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
            btn.contentDescription = "Tab ${tabLabels[idx]}"
        }
        renderCurrentTab()
        if (announceSwitch) {
            TalkBackHelpers.announce(contentContainer, "Đang xem mục ${tabLabels[activeTabIndex]}")
        }
    }

    private fun renderCurrentTab() {
        contentContainer.removeAllViews()
        val bb = blackboard
        if (bb == null) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(this, "Chưa dẫn dắt CLB", "Bạn cần dẫn dắt một câu lạc bộ để sử dụng Cố vấn & Trợ lý AI.")
            )
            return
        }
        when (activeTabIndex) {
            0 -> renderOverviewTab(bb)
            1 -> renderSquadProposalTab(bb)
            2 -> renderTrainingAndFriendliesTab(bb)
            3 -> renderThreeTierTab(bb)
        }
    }

    private fun renderOverviewTab(bb: ClubBlackboard) {
        val gp = settingsStore.loadGameplay()
        val budgetStr = PlayerFormatters.formatMoney(bb.budgetGbp.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), gp.currency)

        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Khuyến nghị hàng đầu từ Trợ lý AI",
                "${bb.headlineAdviceVi}\n\nTầm nhìn 14 ngày tới: ${bb.schedule.summaryVi}\nThể lực TB đội chính: ${bb.avgFitness}% (Có ${bb.fatiguedCount} cầu thủ cần giữ sức)\nNgân sách chuyển nhượng: $budgetStr • Niềm tin BLĐ: ${bb.boardConfidence}%"
            )
        )

        val dna = bb.managerDna
        val dnaBody = "Phong cách: ${dna.styleLabelVi}\n" +
            "Sơ đồ chính: ${bb.blueprint.primaryFormation} (${bb.blueprint.labelVi})\n" +
            "Sơ đồ phụ: ${bb.blueprint.secondaryFormation}\n" +
            "Tư duy: ${bb.blueprint.mentalityVi} • ${bb.blueprint.pressingVi}\n\n" +
            "• Tấn công: ${dna.attackingBias}/100 • Kiểm soát bóng: ${dna.possessionVsDirect}/100\n" +
            "• Pressing: ${dna.pressingIntensity}/100 • Linh hoạt sơ đồ: ${dna.tacticalFlexibility}/100\n" +
            "• Tin dùng cầu thủ trẻ: ${dna.youthTrust}/100 • Kỷ luật xoay tua: ${dna.rotationDiscipline}/100\n" +
            "• Cường độ tập luyện: ${dna.trainingIntensity}/100 • Độ mạo hiểm: ${dna.riskAppetite}/100"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "DNA Chiến thuật & Nhân sự CLB", dnaBody))

        val staffBody = "• Giám đốc Thể thao: ${bb.dofDna.staffName} (Đánh giá tiềm năng ${bb.dofDna.judgingPotential}/100, Đàm phán ${bb.dofDna.negotiationToughness}/100)\n" +
            "• Trưởng Đào tạo trẻ: ${bb.hoydDna.staffName} (Đào tạo ${bb.hoydDna.youthDevelopmentRating}/100, Đôn trẻ ${bb.hoydDna.promotionAggressiveness}/100)\n" +
            "• Lỗ hổng đội hình theo sơ đồ ${bb.blueprint.primaryFormation}: ${bb.squadGapReport.summaryVi}"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Hội đồng chuyên môn & Chiều sâu 3 cấp", staffBody))

        val dir = aiBrain.buildMatchDirectives(bb, bb.schedule.nextMatchImportance)
        val dirBody = "Ngưỡng thể lực tự động thay người: dưới ${dir.subFitnessThreshold}%\n" +
            "Mốc tung sao trẻ vào sân khi dẫn an toàn: phút ${dir.youthSubMinute}\n" +
            "Mốc dâng cao tìm bàn gỡ khi bị dẫn: phút ${dir.chaseGoalMinute}\n" +
            "Mốc siết chặt phòng ngự bảo toàn tỷ số: phút ${dir.protectLeadMinute}"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Chỉ thị AI trong trận (Sẵn sàng cho Rust Engine)", dirBody))
    }

    private fun renderSquadProposalTab(bb: ClubBlackboard) {
        contentContainer.addView(
            TalkBackHelpers.makeActionButton(
                this,
                "Đổi mức độ trận đấu: ${selectedImportance.labelVi}",
                R.color.bg_button_primary
            ) {
                val modes = MatchImportance.entries.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Chọn tính chất trận đấu")
                    .setItems(modes.map { it.labelVi }.toTypedArray()) { _, which ->
                        selectedImportance = modes[which]
                        renderCurrentTab()
                        TalkBackHelpers.announce(contentContainer, "Đã chuyển sang ${selectedImportance.labelVi}")
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )

        val proposal = aiBrain.proposeMatchSquad(bb, selectedImportance, currentYear, currentEpochDay)
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Lập luận chọn đội hình (${proposal.formation})",
                proposal.reasoningVi
            )
        )

        val xiText = proposal.startingEleven.mapIndexed { idx, s ->
            "${idx + 1}. ${s.player.displayName} (${s.player.positionLabelVi}) • Điểm AI ${s.score} • Thể lực ${s.fitness}% • ${s.noteVi}"
        }.joinToString("\n")
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Đội hình xuất phát đề xuất (11 cầu thủ)", xiText))

        val benchText = proposal.bench.mapIndexed { idx, s ->
            "${idx + 1}. ${s.player.displayName} (${s.player.positionLabelVi}) • Điểm AI ${s.score} • Thể lực ${s.fitness}% • ${s.noteVi}"
        }.joinToString("\n")
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Danh sách dự bị đề xuất (${proposal.bench.size} cầu thủ)", benchText))
    }

    private fun renderTrainingAndFriendliesTab(bb: ClubBlackboard) {
        val plan = aiBrain.proposeWeeklyTraining(bb, currentEpochDay)
        val appliedTitle = aiBrain.getAppliedTrainingTitle()
        val appliedLine = if (appliedTitle.isNotBlank()) "\nGiáo án đang áp dụng: $appliedTitle" else ""

        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Giáo án tập luyện tuần đề xuất",
                "${plan.titleVi}\nCường độ: ${plan.intensityVi}\nTrọng tâm: ${plan.focusVi}\n\nLý do Trợ lý AI chọn: ${plan.reasoningVi}$appliedLine"
            )
        )
        contentContainer.addView(
            TalkBackHelpers.makeActionButton(this, "Áp dụng giáo án tuần này", R.color.bg_button_primary) {
                aiBrain.saveAppliedTrainingPlan(plan)
                renderCurrentTab()
                TalkBackHelpers.announce(contentContainer, "Đã áp dụng giáo án: ${plan.titleVi}")
            }
        )

        val kickoffEpoch = currentEpochDay + 26
        val friendlies = aiBrain.proposePreSeasonFriendlies(bb, currentEpochDay, kickoffEpoch)
        val confirmed = aiBrain.getConfirmedFriendliesCount()
        val confLine = if (confirmed > 0) "\nTrạng thái: Đã xác nhận lịch $confirmed trận giao hữu." else ""
        val friendlyBody = friendlies.mapIndexed { idx, f ->
            "${idx + 1}. ${f.dateLabelVi} • Gặp ${f.opponentName}\n   Cấp độ: ${f.difficultyVi}\n   Mục tiêu: ${f.purposeVi}"
        }.joinToString("\n\n") + confLine

        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(this, "Kế hoạch giao hữu tiền mùa giải (${friendlies.size} trận)", friendlyBody)
        )
        contentContainer.addView(
            TalkBackHelpers.makeActionButton(this, "Xác nhận lịch giao hữu theo Trợ lý AI", R.color.bg_surface) {
                aiBrain.saveConfirmedFriendliesCount(friendlies.size)
                renderCurrentTab()
                TalkBackHelpers.announce(contentContainer, "Đã xác nhận kế hoạch ${friendlies.size} trận giao hữu tiền mùa giải.")
            }
        )
    }

    private fun renderThreeTierTab(bb: ClubBlackboard) {
        val actions = aiBrain.evaluateThreeTierMovement(bb, currentYear, currentEpochDay)
        if (actions.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Cơ cấu 3 cấp đội đang cân bằng",
                    "Trợ lý AI và Trưởng đào tạo trẻ nhận thấy phân bổ nhân sự giữa Đội chính, U21 và U18 hiện tại đã hợp lý."
                )
            )
            return
        }

        contentContainer.addView(
            TalkBackHelpers.makeActionButton(
                this,
                "Áp dụng tất cả ${actions.size} đề xuất luân chuyển 3 cấp",
                R.color.bg_button_primary
            ) {
                actions.forEach { aiBrain.applyYouthMovementAction(it) }
                rebuildBlackboard()
                renderCurrentTab()
                TalkBackHelpers.announce(contentContainer, "Đã áp dụng toàn bộ ${actions.size} đề xuất điều phối giữa Đội chính, U21 và U18.")
            }
        )

        for (act in actions) {
            val fromLabel = tierLabelVi(act.fromTier)
            val toLabel = tierLabelVi(act.toTier)
            val text = "${act.playerName} (${act.positionVi}, ${act.age}t • CA ${act.ca}/PA ${act.pa})\n$fromLabel → $toLabel\n${act.reasonVi}"
            val btn = TalkBackHelpers.makeActionButton(this, text, R.color.bg_surface) {
                AlertDialog.Builder(this)
                    .setTitle("${act.playerName}: $fromLabel → $toLabel")
                    .setMessage(act.reasonVi)
                    .setPositiveButton("Áp dụng ngay") { _, _ ->
                        aiBrain.applyYouthMovementAction(act)
                        rebuildBlackboard()
                        renderCurrentTab()
                        TalkBackHelpers.announce(contentContainer, "Đã chuyển ${act.playerName} sang $toLabel.")
                    }
                    .setNeutralButton("Xem hồ sơ") { _, _ ->
                        val intent = Intent(this, PlayerProfileActivity::class.java).apply {
                            putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, act.playerId)
                            putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
                            putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, userClubId)
                            putExtra(PlayerProfileActivity.EXTRA_CURRENT_YEAR, currentYear)
                            putExtra(PlayerProfileActivity.EXTRA_CURRENT_MONTH, currentMonth)
                            putExtra(PlayerProfileActivity.EXTRA_EPOCH_DAY, currentEpochDay)
                        }
                        startActivity(intent)
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
            contentContainer.addView(btn)
        }
    }

    private fun tierLabelVi(tier: String): String = when (tier) {
        CareerWorldDb.TIER_U18 -> "Đội U18"
        CareerWorldDb.TIER_U21 -> "Đội U21"
        else -> "Đội chính"
    }
}
