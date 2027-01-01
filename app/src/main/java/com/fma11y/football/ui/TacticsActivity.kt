package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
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
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.TacticsRepository
import com.fma11y.football.data.TacticsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.CmMarkingStyle
import com.fma11y.football.model.CmMentality
import com.fma11y.football.model.CmPassingStyle
import com.fma11y.football.model.CmSlotPlayerInstruction
import com.fma11y.football.model.CmTacklingStyle
import com.fma11y.football.model.CmTacticPreset
import com.fma11y.football.model.CmTeamInstructions
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.SavedClubTactic

class TacticsActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_CLUB_ID = "extra_club_id"
        const val EXTRA_CLUB_NAME = "extra_club_name"
        private const val SUB_SLOTS_COUNT = 7
    }

    private lateinit var tacticsStore: TacticsStore
    private lateinit var playerState: PlayerStateStore
    private lateinit var headingView: TextView
    private lateinit var moreOptionsButton: Button
    private lateinit var selectionBanner: Button
    private lateinit var contentContainer: LinearLayout

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Đội hình chính", "Dự bị", "Chỉ đạo đội", "Cá nhân", "Cố định")
    private var activeTabIndex = 0

    private var careerId: String = ""
    private var clubId: Int = -1
    private var clubName: String = ""

    private var squad: List<PlayerSummary> = emptyList()
    private var squadById: Map<Int, PlayerSummary> = emptyMap()
    private lateinit var preset: CmTacticPreset
    private lateinit var savedTactic: SavedClubTactic

    private var pickedPlayerId: Int? = null
    private var selectedSlotForPersonal: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        clubId = intent.getIntExtra(EXTRA_CLUB_ID, -1)
        clubName = intent.getStringExtra(EXTRA_CLUB_NAME) ?: WorldCatalog.clubNameByIntId(clubId)

        tacticsStore = TacticsStore(this, careerId)
        playerState = PlayerStateStore(this, careerId)

        squad = if (clubId > 0) {
            PlayerDatabase.getSquadForClub(this, clubId)
                .filterNot { playerState.isReleased(it.id) }
        } else {
            emptyList()
        }
        squadById = squad.associateBy { it.id }

        val existing = tacticsStore.load()
        if (existing != null) {
            preset = TacticsRepository.findByName(this, existing.presetName)
            val normalizedStarters = MutableList(11) { idx -> existing.starterPlayerIds.getOrElse(idx) { -1 } }
            val normalizedSubs = MutableList(SUB_SLOTS_COUNT) { idx -> existing.subPlayerIds.getOrElse(idx) { -1 } }
            savedTactic = existing.copy(starterPlayerIds = normalizedStarters, subPlayerIds = normalizedSubs)
        } else {
            preset = TacticsRepository.findByName(this, "442_default")
            val (starters, subsRaw) = TacticsRepository.autoPickLineup(preset, squad, SUB_SLOTS_COUNT)
            val subs = MutableList(SUB_SLOTS_COUNT) { idx -> subsRaw.getOrElse(idx) { -1 } }
            val cap = starters.firstOrNull { it > 0 } ?: -1
            savedTactic = SavedClubTactic(
                presetName = preset.name,
                instructions = preset.instructions,
                starterPlayerIds = starters,
                subPlayerIds = subs,
                captainPlayerId = cap,
                playmakerPlayerId = starters.getOrElse(7) { cap },
                penaltyTakerId = starters.lastOrNull { it > 0 } ?: cap,
                freeKickTakerId = starters.getOrElse(6) { cap },
                cornerTakerId = starters.getOrElse(5) { cap }
            )
            tacticsStore.save(savedTactic)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@TacticsActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        headingView = TalkBackHelpers.makeHeading(this, buildHeadingText())
        root.addView(headingView)

        moreOptionsButton = TalkBackHelpers.makeActionButton(
            this,
            getString(R.string.player_more_options),
            R.color.bg_button_primary
        ) {
            showMoreOptionsMenu()
        }
        root.addView(moreOptionsButton)

        selectionBanner = TalkBackHelpers.makeActionButton(
            this,
            "",
            R.color.bg_button_danger
        ) {
            cancelPickedPlayer()
        }.apply {
            visibility = View.GONE
        }
        root.addView(selectionBanner)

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
        selectTab(0, announceSwitch = false)
    }

    private fun buildHeadingText(): String {
        return "${getString(R.string.game_tactics)} • ${preset.displayNameVi} ($clubName)"
    }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@TacticsActivity, R.color.bg_surface))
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
                minHeight = TalkBackHelpers.dp(this@TacticsActivity, 48)
                val px = TalkBackHelpers.dp(this@TacticsActivity, 14)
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
            TalkBackHelpers.announce(contentContainer, "Đang xem tab ${tabTitles[activeTabIndex]}")
        }
    }

    private fun updateSelectionBanner() {
        val pid = pickedPlayerId
        if (pid == null) {
            selectionBanner.visibility = View.GONE
        } else {
            val name = squadById[pid]?.displayName ?: "Cầu thủ #$pid"
            selectionBanner.text = getString(R.string.tactics_picking_banner, name)
            selectionBanner.contentDescription = selectionBanner.text
            selectionBanner.visibility = View.VISIBLE
        }
    }

    private fun pickPlayerForPlacement(playerId: Int) {
        val p = squadById[playerId] ?: return
        pickedPlayerId = playerId
        updateSelectionBanner()
        renderCurrentTab()
        TalkBackHelpers.announce(
            contentContainer,
            getString(R.string.tactics_picked_announce, p.displayName)
        )
    }

    private fun cancelPickedPlayer() {
        pickedPlayerId = null
        updateSelectionBanner()
        renderCurrentTab()
        TalkBackHelpers.announce(contentContainer, getString(R.string.tactics_pick_cancelled))
    }

    private fun placePickedPlayerIntoStarterSlot(slotIndex: Int) {
        val pid = pickedPlayerId ?: return
        val picked = squadById[pid] ?: return
        val starters = savedTactic.starterPlayerIds.toMutableList()
        val subs = savedTactic.subPlayerIds.toMutableList()
        val targetOldId = starters.getOrElse(slotIndex) { -1 }

        if (targetOldId == pid) {
            cancelPickedPlayer()
            return
        }

        val prevStarterIdx = starters.indexOf(pid)
        val prevSubIdx = subs.indexOf(pid)

        starters[slotIndex] = pid
        if (prevStarterIdx >= 0) {
            starters[prevStarterIdx] = targetOldId
        } else if (prevSubIdx >= 0) {
            subs[prevSubIdx] = targetOldId
        }

        savedTactic = savedTactic.copy(starterPlayerIds = starters, subPlayerIds = subs)
        tacticsStore.save(savedTactic)
        pickedPlayerId = null
        updateSelectionBanner()
        renderCurrentTab()

        val slotLabel = preset.slots.getOrNull(slotIndex)?.roleLabelVi() ?: "Vị trí ${slotIndex + 1}"
        val msg = if (targetOldId > 0 && (prevStarterIdx >= 0 || prevSubIdx >= 0)) {
            val oldName = squadById[targetOldId]?.displayName ?: ""
            "Đã hoán đổi ${picked.displayName} vào $slotLabel và chuyển $oldName sang vị trí cũ."
        } else {
            "Đã xếp ${picked.displayName} vào vị trí $slotLabel."
        }
        TalkBackHelpers.announce(contentContainer, msg)
    }

    private fun placePickedPlayerIntoSubSlot(subIndex: Int) {
        val pid = pickedPlayerId ?: return
        val picked = squadById[pid] ?: return
        val starters = savedTactic.starterPlayerIds.toMutableList()
        val subs = savedTactic.subPlayerIds.toMutableList()
        val targetOldId = subs.getOrElse(subIndex) { -1 }

        if (targetOldId == pid) {
            cancelPickedPlayer()
            return
        }

        val prevStarterIdx = starters.indexOf(pid)
        val prevSubIdx = subs.indexOf(pid)

        subs[subIndex] = pid
        if (prevStarterIdx >= 0) {
            starters[prevStarterIdx] = targetOldId
        } else if (prevSubIdx >= 0) {
            subs[prevSubIdx] = targetOldId
        }

        savedTactic = savedTactic.copy(starterPlayerIds = starters, subPlayerIds = subs)
        tacticsStore.save(savedTactic)
        pickedPlayerId = null
        updateSelectionBanner()
        renderCurrentTab()

        TalkBackHelpers.announce(contentContainer, "Đã xếp ${picked.displayName} vào ghế dự bị ${subIndex + 1}.")
    }

    private fun openPlayerProfile(playerId: Int) {
        val intent = Intent(this, PlayerProfileActivity::class.java).apply {
            putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, playerId)
            putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
            putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, clubId)
        }
        startActivity(intent)
    }

    private fun renderCurrentTab() {
        headingView.text = buildHeadingText()
        updateSelectionBanner()
        contentContainer.removeAllViews()
        when (activeTabIndex) {
            0 -> renderStartersTab()
            1 -> renderSubsAndBenchTab()
            2 -> renderTeamInstructionsTab()
            3 -> renderPersonalInstructionsTab()
            4 -> renderSetPiecesTab()
        }
    }

    private fun renderStartersTab() {
        val filledCount = savedTactic.starterPlayerIds.count { it > 0 && squadById.containsKey(it) }
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Sơ đồ ${preset.displayNameVi} (${preset.formationSummary()})",
                "Đội hình chính: $filledCount/11 cầu thủ. Nhấn vào cầu thủ để mở hồ sơ, nhấn giữ để chọn rồi nhấn vào vị trí muốn xếp."
            )
        )

        preset.slots.take(11).forEachIndexed { idx, slot ->
            val pid = savedTactic.starterPlayerIds.getOrElse(idx) { -1 }
            val player = squadById[pid]
            val roleLabel = slot.roleLabelVi()
            val isPicked = pickedPlayerId != null && pickedPlayerId == pid
            val bgColor = if (isPicked) R.color.bg_button_primary else R.color.bg_surface

            val rowText = if (player != null) {
                val capTag = if (savedTactic.captainPlayerId == player.id) " [Đội trưởng]" else ""
                val pickTag = if (isPicked) " [Đang chọn]" else ""
                val num = if (player.squadNumber > 0) "#${player.squadNumber} " else ""
                "${idx + 1}. $roleLabel: $num${player.displayName} (${player.positionLabelVi})$capTag$pickTag"
            } else {
                "${idx + 1}. $roleLabel: Trống"
            }

            val btn = TalkBackHelpers.makeActionButton(this, rowText, bgColor) {
                if (pickedPlayerId != null) {
                    placePickedPlayerIntoStarterSlot(idx)
                } else if (player != null) {
                    openPlayerProfile(player.id)
                } else {
                    TalkBackHelpers.announce(contentContainer, "Vị trí $roleLabel đang trống. Hãy nhấn giữ một cầu thủ rồi nhấn lại vào đây.")
                }
            }
            if (player != null) {
                btn.setOnLongClickListener {
                    pickPlayerForPlacement(player.id)
                    true
                }
                ViewCompat.addAccessibilityAction(btn, getString(R.string.tactics_action_pick)) { _, _ ->
                    pickPlayerForPlacement(player.id)
                    true
                }
            }
            contentContainer.addView(btn)
        }
    }

    private fun renderSubsAndBenchTab() {
        contentContainer.addView(TalkBackHelpers.makeHeading(this, "Ghế dự bị (7 vị trí)", 18f))

        for (subIdx in 0 until SUB_SLOTS_COUNT) {
            val pid = savedTactic.subPlayerIds.getOrElse(subIdx) { -1 }
            val player = squadById[pid]
            val isPicked = pickedPlayerId != null && pickedPlayerId == pid
            val bgColor = if (isPicked) R.color.bg_button_primary else R.color.bg_surface

            val rowText = if (player != null) {
                val pickTag = if (isPicked) " [Đang chọn]" else ""
                val num = if (player.squadNumber > 0) "#${player.squadNumber} " else ""
                "Dự bị ${subIdx + 1}: $num${player.displayName} (${player.positionLabelVi})$pickTag"
            } else {
                "Dự bị ${subIdx + 1}: Trống"
            }

            val btn = TalkBackHelpers.makeActionButton(this, rowText, bgColor) {
                if (pickedPlayerId != null) {
                    placePickedPlayerIntoSubSlot(subIdx)
                } else if (player != null) {
                    openPlayerProfile(player.id)
                } else {
                    TalkBackHelpers.announce(contentContainer, "Ghế dự bị ${subIdx + 1} đang trống. Hãy nhấn giữ một cầu thủ rồi nhấn lại vào đây.")
                }
            }
            if (player != null) {
                btn.setOnLongClickListener {
                    pickPlayerForPlacement(player.id)
                    true
                }
                ViewCompat.addAccessibilityAction(btn, getString(R.string.tactics_action_pick)) { _, _ ->
                    pickPlayerForPlacement(player.id)
                    true
                }
            }
            contentContainer.addView(btn)
        }

        val usedIds = (savedTactic.starterPlayerIds + savedTactic.subPlayerIds).filter { it > 0 }.toSet()
        val unassigned = squad.filterNot { it.id in usedIds }
        contentContainer.addView(TalkBackHelpers.makeHeading(this, "Cầu thủ ngoài danh sách thi đấu (${unassigned.size})", 18f))

        if (unassigned.isEmpty()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Đầy đủ", "Tất cả cầu thủ trong đội đã được xếp vào danh sách thi đấu."))
        } else {
            unassigned.forEach { p ->
                val isPicked = pickedPlayerId != null && pickedPlayerId == p.id
                val bgColor = if (isPicked) R.color.bg_button_primary else R.color.bg_surface
                val age = PlayerFormatters.ageFromBirthYear(p.birthYear)
                val pickTag = if (isPicked) " [Đang chọn]" else ""
                val text = "${p.displayName} • ${p.positionLabelVi} • $age tuổi$pickTag"
                val btn = TalkBackHelpers.makeActionButton(this, text, bgColor) {
                    if (pickedPlayerId != null && pickedPlayerId == p.id) {
                        cancelPickedPlayer()
                    } else {
                        openPlayerProfile(p.id)
                    }
                }
                btn.setOnLongClickListener {
                    pickPlayerForPlacement(p.id)
                    true
                }
                ViewCompat.addAccessibilityAction(btn, getString(R.string.tactics_action_pick)) { _, _ ->
                    pickPlayerForPlacement(p.id)
                    true
                }
                contentContainer.addView(btn)
            }
        }
    }

    private fun renderTeamInstructionsTab() {
        val instr = savedTactic.instructions
        contentContainer.addView(
            TalkBackHelpers.makeValueRow(this, "Tâm lý thi đấu", instr.mentality.labelVi) {
                val opts = CmMentality.entries
                AlertDialog.Builder(this)
                    .setTitle("Tâm lý thi đấu")
                    .setSingleChoiceItems(opts.map { it.labelVi }.toTypedArray(), opts.indexOf(instr.mentality)) { d, w ->
                        updateTeamInstructions(instr.copy(mentality = opts[w]))
                        d.dismiss()
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )
        contentContainer.addView(
            TalkBackHelpers.makeValueRow(this, "Kiểu chuyền bóng", instr.passing.labelVi) {
                val opts = CmPassingStyle.entries
                AlertDialog.Builder(this)
                    .setTitle("Kiểu chuyền bóng")
                    .setSingleChoiceItems(opts.map { it.labelVi }.toTypedArray(), opts.indexOf(instr.passing)) { d, w ->
                        updateTeamInstructions(instr.copy(passing = opts[w]))
                        d.dismiss()
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )
        contentContainer.addView(
            TalkBackHelpers.makeValueRow(this, "Lối tắc bóng", instr.tackling.labelVi) {
                val opts = CmTacklingStyle.entries
                AlertDialog.Builder(this)
                    .setTitle("Lối tắc bóng")
                    .setSingleChoiceItems(opts.map { it.labelVi }.toTypedArray(), opts.indexOf(instr.tackling)) { d, w ->
                        updateTeamInstructions(instr.copy(tackling = opts[w]))
                        d.dismiss()
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )
        contentContainer.addView(
            TalkBackHelpers.makeSwitchRow(this, "Áp sát tầm cao (Pressing)", instr.pressing) { checked ->
                updateTeamInstructions(instr.copy(pressing = checked))
            }
        )
        contentContainer.addView(
            TalkBackHelpers.makeSwitchRow(this, "Bẫy việt vị", instr.offsideTrap) { checked ->
                updateTeamInstructions(instr.copy(offsideTrap = checked))
            }
        )
        contentContainer.addView(
            TalkBackHelpers.makeSwitchRow(this, "Phản công nhanh", instr.counterAttack) { checked ->
                updateTeamInstructions(instr.copy(counterAttack = checked))
            }
        )
        contentContainer.addView(
            TalkBackHelpers.makeSwitchRow(this, "Lùi sâu phòng ngự (Đổ bê tông)", instr.menBehindBall) { checked ->
                updateTeamInstructions(instr.copy(menBehindBall = checked))
            }
        )
    }

    private fun updateTeamInstructions(updated: CmTeamInstructions) {
        savedTactic = savedTactic.copy(instructions = updated)
        tacticsStore.save(savedTactic)
        renderCurrentTab()
        TalkBackHelpers.announce(contentContainer, "Đã cập nhật chỉ đạo toàn đội")
    }

    private fun renderPersonalInstructionsTab() {
        val slot = preset.slots.getOrNull(selectedSlotForPersonal) ?: return
        val pid = savedTactic.starterPlayerIds.getOrElse(selectedSlotForPersonal) { -1 }
        val playerName = squadById[pid]?.displayName ?: "Trống"
        val slotLabel = "${selectedSlotForPersonal + 1}. ${slot.roleLabelVi()} ($playerName)"

        contentContainer.addView(
            TalkBackHelpers.makeValueRow(this, "Đang chỉnh vị trí", slotLabel) {
                val labels = preset.slots.take(11).mapIndexed { i, s ->
                    val name = squadById[savedTactic.starterPlayerIds.getOrElse(i) { -1 }]?.displayName ?: "Trống"
                    "${i + 1}. ${s.roleLabelVi()} ($name)"
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Chọn vị trí để chỉnh chỉ đạo cá nhân")
                    .setSingleChoiceItems(labels, selectedSlotForPersonal) { d, w ->
                        selectedSlotForPersonal = w
                        renderCurrentTab()
                        d.dismiss()
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )

        val current = savedTactic.slotInstructions[selectedSlotForPersonal]
            ?: CmSlotPlayerInstruction.fromSlotSpec(slot)

        addChoiceRow("Chuyền bóng", current.passingMode, arrayOf("Theo đội", "Chuyền ngắn", "Hỗn hợp", "Trực diện", "Bóng dài")) {
            updateSlotInstruction(current.copy(passingMode = it))
        }
        addChoiceRow("Tắc bóng", current.tacklingMode, arrayOf("Theo đội", "Nhẹ nhàng", "Bình thường", "Quyết liệt")) {
            updateSlotInstruction(current.copy(tacklingMode = it))
        }
        addChoiceRow("Pressing", current.pressingMode, arrayOf("Theo đội", "Có", "Không")) {
            updateSlotInstruction(current.copy(pressingMode = it))
        }
        addChoiceRow("Hướng chuyền ưu tiên", current.passDirection, arrayOf("Mọi hướng", "Cánh trái", "Trung lộ", "Cánh phải")) {
            updateSlotInstruction(current.copy(passDirection = it))
        }
        addChoiceRow("Kèm người", current.marking.labelVi, CmMarkingStyle.entries.map { it.labelVi }.toTypedArray()) { picked ->
            val m = CmMarkingStyle.entries.firstOrNull { it.labelVi == picked } ?: CmMarkingStyle.ZONAL
            updateSlotInstruction(current.copy(marking = m))
        }
        addChoiceRow("Đá phạt góc / cố định (Tấn công)", current.setPieceAttack, arrayOf("Bình thường", "Lùi về", "Dâng lên")) {
            updateSlotInstruction(current.copy(setPieceAttack = it))
        }
        addChoiceRow("Đá phạt góc / cố định (Phòng ngự)", current.setPieceDefend, arrayOf("Bình thường", "Lùi về", "Dâng lên")) {
            updateSlotInstruction(current.copy(setPieceDefend = it))
        }

        contentContainer.addView(TalkBackHelpers.makeSwitchRow(this, "Dâng cao tấn công (Forward Runs)", current.forwardRuns) {
            updateSlotInstruction(current.copy(forwardRuns = it))
        })
        contentContainer.addView(TalkBackHelpers.makeSwitchRow(this, "Rê bóng đột phá (Run With Ball)", current.runWithBall) {
            updateSlotInstruction(current.copy(runWithBall = it))
        })
        contentContainer.addView(TalkBackHelpers.makeSwitchRow(this, "Giữ bóng làm tường (Hold Up Ball)", current.holdUpBall) {
            updateSlotInstruction(current.copy(holdUpBall = it))
        })
        contentContainer.addView(TalkBackHelpers.makeSwitchRow(this, "Chọc khe (Try Through Balls)", current.throughBalls) {
            updateSlotInstruction(current.copy(throughBalls = it))
        })
        contentContainer.addView(TalkBackHelpers.makeSwitchRow(this, "Tạt bóng sớm (Cross Ball)", current.crossBall) {
            updateSlotInstruction(current.copy(crossBall = it))
        })
        contentContainer.addView(TalkBackHelpers.makeSwitchRow(this, "Tự do di chuyển (Free Role)", current.freeRole) {
            updateSlotInstruction(current.copy(freeRole = it))
        })
    }

    private fun addChoiceRow(title: String, currentValue: String, options: Array<String>, onSelect: (String) -> Unit) {
        contentContainer.addView(
            TalkBackHelpers.makeValueRow(this, title, currentValue) {
                val idx = options.indexOf(currentValue).coerceAtLeast(0)
                AlertDialog.Builder(this)
                    .setTitle(title)
                    .setSingleChoiceItems(options, idx) { d, w ->
                        onSelect(options[w])
                        d.dismiss()
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )
    }

    private fun updateSlotInstruction(updated: CmSlotPlayerInstruction) {
        val map = savedTactic.slotInstructions.toMutableMap()
        map[selectedSlotForPersonal] = updated
        savedTactic = savedTactic.copy(slotInstructions = map)
        tacticsStore.save(savedTactic)
        renderCurrentTab()
        TalkBackHelpers.announce(contentContainer, "Đã lưu chỉ đạo cá nhân")
    }

    private fun renderSetPiecesTab() {
        val starters = savedTactic.starterPlayerIds.mapNotNull { squadById[it] }
        fun nameOf(id: Int): String = squadById[id]?.displayName ?: "Chưa chọn"

        addTakerRow("Đội trưởng", nameOf(savedTactic.captainPlayerId), starters) { id ->
            savedTactic = savedTactic.copy(captainPlayerId = id)
            tacticsStore.save(savedTactic)
            renderCurrentTab()
            TalkBackHelpers.announce(contentContainer, "Đã chọn đội trưởng: ${nameOf(id)}")
        }
        addTakerRow("Nhạc trưởng (Playmaker)", nameOf(savedTactic.playmakerPlayerId), starters) { id ->
            savedTactic = savedTactic.copy(playmakerPlayerId = id)
            tacticsStore.save(savedTactic)
            renderCurrentTab()
            TalkBackHelpers.announce(contentContainer, "Đã chọn nhạc trưởng: ${nameOf(id)}")
        }
        addTakerRow("Người đá phạt đền", nameOf(savedTactic.penaltyTakerId), starters) { id ->
            savedTactic = savedTactic.copy(penaltyTakerId = id)
            tacticsStore.save(savedTactic)
            renderCurrentTab()
            TalkBackHelpers.announce(contentContainer, "Đã chọn người đá phạt đền: ${nameOf(id)}")
        }
        addTakerRow("Người đá phạt trực tiếp", nameOf(savedTactic.freeKickTakerId), starters) { id ->
            savedTactic = savedTactic.copy(freeKickTakerId = id)
            tacticsStore.save(savedTactic)
            renderCurrentTab()
            TalkBackHelpers.announce(contentContainer, "Đã chọn người đá phạt: ${nameOf(id)}")
        }
        addTakerRow("Người đá phạt góc", nameOf(savedTactic.cornerTakerId), starters) { id ->
            savedTactic = savedTactic.copy(cornerTakerId = id)
            tacticsStore.save(savedTactic)
            renderCurrentTab()
            TalkBackHelpers.announce(contentContainer, "Đã chọn người đá phạt góc: ${nameOf(id)}")
        }
    }

    private fun addTakerRow(title: String, currentLabel: String, candidates: List<PlayerSummary>, onPick: (Int) -> Unit) {
        contentContainer.addView(
            TalkBackHelpers.makeValueRow(this, title, currentLabel) {
                if (candidates.isEmpty()) {
                    TalkBackHelpers.announce(contentContainer, "Chưa có cầu thủ nào trong đội hình chính.")
                    return@makeValueRow
                }
                val labels = candidates.map { "${it.displayName} (${it.positionLabelVi})" }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Chọn $title")
                    .setItems(labels) { _, which -> onPick(candidates[which].id) }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )
    }

    private fun showMoreOptionsMenu() {
        val actions = listOf(
            "Đổi sơ đồ chiến thuật (40 mẫu gốc CM 01/02)" to { showFormationPickerDialog() },
            "Chọn tự động: Đội hình mạnh nhất" to { applyAutoPick("best") },
            "Chọn tự động: Đội hình xoay tua" to { applyAutoPick("rotation") },
            "Chọn tự động: Đội hình U21" to { applyAutoPick("u21") },
            "Xóa toàn bộ đội hình đang chọn" to { clearLineup() },
            "Khôi phục chỉ đạo mặc định của sơ đồ" to { resetPresetDefaults() }
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.player_more_options))
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second.invoke() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showFormationPickerDialog() {
        val all = TacticsRepository.loadAll(this)
        val labels = all.map { "${it.displayNameVi} (${it.formationSummary()})" }.toTypedArray()
        val currentIdx = all.indexOfFirst { it.name == preset.name }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Chọn sơ đồ chiến thuật")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val chosen = all[which]
                preset = chosen
                savedTactic = savedTactic.copy(
                    presetName = chosen.name,
                    instructions = chosen.instructions,
                    slotInstructions = emptyMap()
                )
                tacticsStore.save(savedTactic)
                renderCurrentTab()
                TalkBackHelpers.announce(contentContainer, "Đã chuyển sang sơ đồ ${chosen.displayNameVi}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun applyAutoPick(mode: String) {
        val pool = when (mode) {
            "rotation" -> squad.sortedBy { it.ca }.reversed().drop(4) + squad.take(4)
            "u21" -> squad.sortedWith(compareBy<PlayerSummary> { PlayerFormatters.ageFromBirthYear(it.birthYear) > 21 }.thenByDescending { it.ca })
            else -> squad
        }
        val (starters, subsRaw) = TacticsRepository.autoPickLineup(preset, pool, SUB_SLOTS_COUNT)
        val subs = MutableList(SUB_SLOTS_COUNT) { idx -> subsRaw.getOrElse(idx) { -1 } }
        val cap = starters.firstOrNull { it > 0 } ?: -1
        savedTactic = savedTactic.copy(
            starterPlayerIds = starters,
            subPlayerIds = subs,
            captainPlayerId = if (savedTactic.captainPlayerId in starters) savedTactic.captainPlayerId else cap
        )
        tacticsStore.save(savedTactic)
        pickedPlayerId = null
        renderCurrentTab()
        TalkBackHelpers.announce(contentContainer, "Đã chọn đội hình tự động xong.")
    }

    private fun clearLineup() {
        savedTactic = savedTactic.copy(
            starterPlayerIds = List(11) { -1 },
            subPlayerIds = List(SUB_SLOTS_COUNT) { -1 }
        )
        tacticsStore.save(savedTactic)
        pickedPlayerId = null
        renderCurrentTab()
        TalkBackHelpers.announce(contentContainer, "Đã xóa toàn bộ vị trí đang chọn.")
    }

    private fun resetPresetDefaults() {
        savedTactic = savedTactic.copy(
            instructions = preset.instructions,
            slotInstructions = emptyMap()
        )
        tacticsStore.save(savedTactic)
        renderCurrentTab()
        TalkBackHelpers.announce(contentContainer, "Đã khôi phục chỉ đạo mặc định cho sơ đồ ${preset.displayNameVi}.")
    }
}
