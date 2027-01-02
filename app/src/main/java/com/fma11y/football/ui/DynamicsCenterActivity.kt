package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.DynamicsEngine
import com.fma11y.football.data.InternationalTournamentEngine
import com.fma11y.football.data.NewsStore
import com.fma11y.football.model.HierarchyTier
import com.fma11y.football.model.PlayerHierarchyEntry
import com.fma11y.football.model.PromiseType

class DynamicsCenterActivity : BaseScreenActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_CLUB_ID = "extra_club_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private var careerId: String = ""
    private var clubId: Int = -1
    private var currentYear: Int = 2026
    private var currentMonth: Int = 7
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 182
    private var activeTab: Int = 0

    private lateinit var dynamicsEngine: DynamicsEngine
    private lateinit var contentArea: LinearLayout
    private val tabButtons = mutableListOf<Button>()

    override fun screenTitle(): String = "Phòng thay đồ & Tương tác"

    override fun onCreate(savedInstanceState: Bundle?) {
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        clubId = intent.getIntExtra(EXTRA_CLUB_ID, -1)
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 7)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, InternationalTournamentEngine.toEpochDay(currentYear, currentMonth, currentDay))
        activeTab = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, 3)
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(this, careerId)
        }
        dynamicsEngine = DynamicsEngine(this, careerId)
        super.onCreate(savedInstanceState)
    }

    override fun buildContent(container: LinearLayout) {
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = TalkBackHelpers.dp(this@DynamicsCenterActivity, 10) }
        }
        val labels = listOf("Tổng quan", "Thứ bậc", "Lời hứa", "Kỷ luật")
        tabButtons.clear()
        labels.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = TalkBackHelpers.dp(this@DynamicsCenterActivity, 50)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = TalkBackHelpers.dp(this@DynamicsCenterActivity, 4)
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

        if (clubId <= 0) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa dẫn dắt câu lạc bộ",
                    "Bạn hiện chưa làm việc tại CLB nào. Hãy nhận việc để quản lý phòng thay đồ, đội trưởng và lời hứa với cầu thủ."
                )
            )
            return
        }

        val hierarchy = dynamicsEngine.buildTeamHierarchy(clubId, currentYear)
        when (activeTab) {
            0 -> renderOverviewTab(hierarchy)
            1 -> renderHierarchyTab(hierarchy)
            2 -> renderPromisesTab(hierarchy)
            else -> renderDisciplineTab(hierarchy)
        }

        if (announce) {
            val names = listOf("Tổng quan và Họp đội", "Thứ bậc phòng thay đồ", "Hệ thống Lời hứa", "Quy tắc Kỷ luật")
            TalkBackHelpers.announce(contentArea, "Đã chuyển sang mục ${names[activeTab]}")
        }
    }

    private fun renderOverviewTab(hierarchy: List<PlayerHierarchyEntry>) {
        val st = dynamicsEngine.loadState()
        val cap = hierarchy.firstOrNull { it.isCaptain }
        val vice = hierarchy.firstOrNull { it.isViceCaptain }
        val activePromises = st.promises.count { it.status == "ACTIVE" }
        val concerns = hierarchy.filter { it.concernCode.isNotBlank() }

        val summary = buildString {
            append("• Gắn kết đội bóng (Cohesion): ${st.cohesion}%\n")
            append("• Bầu không khí phòng thay đồ: ${st.atmosphere}% (${DynamicsEngine.moraleLabelVi(st.atmosphere)})\n")
            append("• Sự ủng hộ HLV: ${st.managerialSupport}%\n")
            append("• Đội trưởng: ${cap?.displayName ?: "Chưa chọn"} (Lãnh đạo ${cap?.leadership ?: 0}/20)\n")
            append("• Đội phó: ${vice?.displayName ?: "Chưa chọn"} (Lãnh đạo ${vice?.leadership ?: 0}/20)\n")
            append("• Lời hứa đang chạy: $activePromises | Khiếu nại cần xử lý: ${concerns.size}")
        }
        contentArea.addView(TalkBackHelpers.makeInfoCard(this, "Ba trụ cột Động lực CLB", summary))

        contentArea.addView(
            TalkBackHelpers.makeActionButton(this, "Tổ chức Họp toàn đội (Team Meeting)", R.color.bg_button_primary) {
                showTeamMeetingDialog()
            }
        )

        contentArea.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                "Đổi Đội trưởng",
                R.color.bg_button,
                { showPickCaptainDialog(hierarchy, isVice = false) },
                "Đổi Đội phó",
                R.color.bg_button,
                { showPickCaptainDialog(hierarchy, isVice = true) }
            )
        )

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Cầu thủ đang có khiếu nại (${concerns.size})"))
        if (concerns.isEmpty()) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Phòng thay đồ yên ổn",
                    "Hiện không có cầu thủ nào khiếu nại về thời gian thi đấu, hợp đồng hay khối lượng tập luyện."
                )
            )
        } else {
            for (e in concerns) {
                contentArea.addView(
                    TalkBackHelpers.makeActionButton(
                        this,
                        "${e.displayName} (${e.tier.labelVi})\nKhiếu nại: ${e.concernLabelVi} • Tinh thần: ${DynamicsEngine.moraleLabelVi(e.morale)}",
                        R.color.bg_surface
                    ) {
                        showPlayerInteractionDialog(e)
                    }
                )
            }
        }
    }

    private fun renderHierarchyTab(hierarchy: List<PlayerHierarchyEntry>) {
        for (tier in HierarchyTier.entries) {
            val members = hierarchy.filter { it.tier == tier }
            if (members.isEmpty()) continue
            contentArea.addView(TalkBackHelpers.makeHeading(this, "${tier.labelVi} (${members.size} cầu thủ)"))
            for (e in members) {
                val badge = when {
                    e.isCaptain -> " [ĐỘI TRƯỞNG]"
                    e.isViceCaptain -> " [ĐỘI PHÓ]"
                    else -> ""
                }
                val concernTxt = if (e.concernLabelVi.isNotBlank()) " • Lo ngại: ${e.concernLabelVi}" else ""
                contentArea.addView(
                    TalkBackHelpers.makeActionButton(
                        this,
                        "${e.displayName}$badge | ${e.positionVi} | Lãnh đạo ${e.leadership}/20 | ${DynamicsEngine.moraleLabelVi(e.morale)}$concernTxt",
                        R.color.bg_surface
                    ) {
                        showPlayerInteractionDialog(e)
                    }
                )
            }
        }
    }

    private fun renderPromisesTab(hierarchy: List<PlayerHierarchyEntry>) {
        val st = dynamicsEngine.loadState()
        val active = st.promises.filter { it.status == "ACTIVE" }
        val past = st.promises.filter { it.status != "ACTIVE" }

        contentArea.addView(
            TalkBackHelpers.makeActionButton(this, "Tạo lời hứa mới với một cầu thủ", R.color.bg_button_primary) {
                showPickPlayerForPromiseDialog(hierarchy)
            }
        )

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Lời hứa đang hiệu lực (${active.size})"))
        if (active.isEmpty()) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có lời hứa đang chạy",
                    "Khi bạn hứa cho cầu thủ đá chính, gia hạn hợp đồng hay giảm tải tập luyện, tiến độ sẽ được theo dõi tự động tại đây."
                )
            )
        } else {
            for (p in active) {
                val rem = (p.deadlineEpochDay - currentEpochDay).coerceAtLeast(0)
                contentArea.addView(
                    TalkBackHelpers.makeInfoCard(
                        this,
                        "${p.playerName} — ${p.type.labelVi}",
                        "${p.descriptionVi}\nThời hạn còn lại: $rem ngày."
                    )
                )
            }
        }

        if (past.isNotEmpty()) {
            contentArea.addView(TalkBackHelpers.makeHeading(this, "Lịch sử lời hứa (${past.size})"))
            for (p in past.take(15)) {
                val stVi = if (p.status == "KEPT") "ĐÃ GIỮ LỜI HỨA" else "THẤT HỨA"
                contentArea.addView(
                    TalkBackHelpers.makeInfoCard(
                        this,
                        "[$stVi] ${p.playerName} — ${p.type.labelVi}",
                        p.descriptionVi
                    )
                )
            }
        }
    }

    private fun renderDisciplineTab(hierarchy: List<PlayerHierarchyEntry>) {
        val st = dynamicsEngine.loadState()
        val cfg = st.codeOfConduct

        contentArea.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Bộ quy tắc Kỷ luật CLB (Code of Conduct)",
                "Thiết lập mức xử phạt tiêu chuẩn của phòng thay đồ. Chạm vào từng mục để thay đổi."
            )
        )

        fun cyclePenalty(cur: String): String = when (cur) {
            "WARN" -> "FINE_1W"
            "FINE_1W" -> "FINE_2W"
            else -> "WARN"
        }

        contentArea.addView(
            TalkBackHelpers.makeActionButton(
                this,
                "Thẻ đỏ trực tiếp: ${cfg.labelFor(cfg.straightRedPenalty)}",
                R.color.bg_surface
            ) {
                cfg.straightRedPenalty = cyclePenalty(cfg.straightRedPenalty)
                dynamicsEngine.saveCodeOfConduct(cfg)
                renderActiveTab(announce = true)
            }
        )
        contentArea.addView(
            TalkBackHelpers.makeActionButton(
                this,
                "Hai thẻ vàng (Thẻ đỏ gián tiếp): ${cfg.labelFor(cfg.secondYellowPenalty)}",
                R.color.bg_surface
            ) {
                cfg.secondYellowPenalty = cyclePenalty(cfg.secondYellowPenalty)
                dynamicsEngine.saveCodeOfConduct(cfg)
                renderActiveTab(announce = true)
            }
        )
        contentArea.addView(
            TalkBackHelpers.makeActionButton(
                this,
                "Thi đấu cực tệ (Điểm dưới 5.8): ${cfg.labelFor(cfg.poorMatchPenalty)}",
                R.color.bg_surface
            ) {
                cfg.poorMatchPenalty = cyclePenalty(cfg.poorMatchPenalty)
                dynamicsEngine.saveCodeOfConduct(cfg)
                renderActiveTab(announce = true)
            }
        )

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Khen ngợi / Kỷ luật nhanh cầu thủ"))
        for (e in hierarchy.take(20)) {
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "${e.displayName} | ${e.tier.labelVi} | ${DynamicsEngine.moraleLabelVi(e.morale)}",
                    R.color.bg_surface
                ) {
                    showPlayerInteractionDialog(e)
                }
            )
        }
    }

    private fun showTeamMeetingDialog() {
        val options = arrayOf(
            "Động viên toàn đội vượt qua giai đoạn khó khăn",
            "Khen ngợi phong độ tốt và nhắc giữ sự tập trung",
            "Khích lệ tinh thần hướng tới mục tiêu mùa giải",
            "Kêu gọi đoàn kết trước trận cầu lớn"
        )
        val codes = arrayOf(
            DynamicsEngine.MEETING_ENCOURAGE_SLUMP,
            DynamicsEngine.MEETING_PRAISE_FORM,
            DynamicsEngine.MEETING_PUSH_TARGET,
            DynamicsEngine.MEETING_UNITE_BIG_MATCH
        )
        AlertDialog.Builder(this)
            .setTitle("Chọn chủ đề Họp toàn đội")
            .setItems(options) { _, which ->
                val nStore = NewsStore(this, careerId)
                val inbox = nStore.load()
                val msg = dynamicsEngine.holdTeamMeeting(clubId, codes[which], currentEpochDay, currentYear, inbox)
                nStore.save(inbox)
                showMessageDialog("Kết quả Họp đội", msg)
                renderActiveTab(announce = false)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showPickCaptainDialog(hierarchy: List<PlayerHierarchyEntry>, isVice: Boolean) {
        val candidates = hierarchy.sortedByDescending { it.leadership * 2 + it.age }.take(15)
        val labels = candidates.map { "${it.displayName} (Lãnh đạo ${it.leadership}/20, ${it.age} tuổi, CA ${it.ca})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (isVice) "Chọn Đội phó mới" else "Chọn Đội trưởng mới")
            .setItems(labels) { _, which ->
                val msg = dynamicsEngine.assignCaptain(clubId, candidates[which].playerId, isVice, currentYear)
                showMessageDialog("Bổ nhiệm Ban cán sự", msg)
                renderActiveTab(announce = false)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showPickPlayerForPromiseDialog(hierarchy: List<PlayerHierarchyEntry>) {
        val labels = hierarchy.map { "${it.displayName} (${it.tier.labelVi}, ${DynamicsEngine.moraleLabelVi(it.morale)})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn cầu thủ để cam kết lời hứa")
            .setItems(labels) { _, which ->
                showCreatePromiseDialog(hierarchy[which])
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showCreatePromiseDialog(entry: PlayerHierarchyEntry) {
        val types = PromiseType.entries.toTypedArray()
        val labels = types.map { "${it.labelVi} (${it.defaultDays} ngày)" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Tạo lời hứa với ${entry.displayName}")
            .setItems(labels) { _, which ->
                val msg = dynamicsEngine.createPromise(clubId, entry.playerId, types[which], currentEpochDay, currentYear)
                showMessageDialog("Cam kết Lời hứa", msg)
                renderActiveTab(announce = false)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showPlayerInteractionDialog(entry: PlayerHierarchyEntry) {
        val actions = arrayOf(
            "Khen ngợi phong độ thi đấu",
            "Khen ngợi thái độ tập luyện",
            "Trò chuyện trấn an nỗi lo / khiếu nại",
            "Đưa ra Lời hứa giải quyết (Promises)",
            "Phê bình phong độ kém",
            "Nhắc nhở thái độ tập luyện",
            "Kỷ luật: Cảnh cáo chính thức",
            "Kỷ luật: Phạt 1 tuần lương",
            "Kỷ luật: Phạt 2 tuần lương",
            "Mở Hồ sơ cầu thủ"
        )
        AlertDialog.Builder(this)
            .setTitle("${entry.displayName} (${entry.tier.labelVi})")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> runTalk(entry, DynamicsEngine.ACTION_PRAISE_FORM)
                    1 -> runTalk(entry, DynamicsEngine.ACTION_PRAISE_TRAINING)
                    2 -> runTalk(entry, DynamicsEngine.ACTION_REASSURE)
                    3 -> showCreatePromiseDialog(entry)
                    4 -> runTalk(entry, DynamicsEngine.ACTION_CRITICIZE_FORM)
                    5 -> runTalk(entry, DynamicsEngine.ACTION_CRITICIZE_TRAINING)
                    6 -> runTalk(entry, DynamicsEngine.ACTION_DISCIPLINE_WARN)
                    7 -> runTalk(entry, DynamicsEngine.ACTION_DISCIPLINE_FINE_1W)
                    8 -> runTalk(entry, DynamicsEngine.ACTION_DISCIPLINE_FINE_2W)
                    9 -> {
                        val i = Intent(this, PlayerProfileActivity::class.java).apply {
                            putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, entry.playerId)
                            putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
                            putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, clubId)
                            putExtra(PlayerProfileActivity.EXTRA_CURRENT_YEAR, currentYear)
                            putExtra(PlayerProfileActivity.EXTRA_CURRENT_MONTH, currentMonth)
                            putExtra(PlayerProfileActivity.EXTRA_EPOCH_DAY, currentEpochDay)
                        }
                        startActivity(i)
                    }
                }
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun runTalk(entry: PlayerHierarchyEntry, actionCode: String) {
        val res = dynamicsEngine.talkToPlayer(clubId, entry.playerId, actionCode, currentYear)
        val nStore = NewsStore(this, careerId)
        val inbox = nStore.load()
        inbox.lockerMorale = dynamicsEngine.loadState().atmosphere
        nStore.save(inbox)
        showMessageDialog("Phản hồi từ ${entry.displayName}", res.replyVi)
        renderActiveTab(announce = false)
    }

    private fun showMessageDialog(title: String, message: String) {
        TalkBackHelpers.announce(contentArea, message)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(getString(R.string.confirm), null)
            .show()
    }
}
