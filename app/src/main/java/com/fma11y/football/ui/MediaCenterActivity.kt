package com.fma11y.football.ui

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
import com.fma11y.football.data.InternationalTournamentEngine
import com.fma11y.football.data.MediaEngine
import com.fma11y.football.data.NewsStore
import com.fma11y.football.model.PressSession

class MediaCenterActivity : BaseScreenActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_CLUB_ID = "extra_club_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private var careerId: String = ""
    private var clubId: Int = -1
    private var currentYear: Int = 2026
    private var currentMonth: Int = 8
    private var currentDay: Int = 1
    private var activeTab: Int = 0

    private lateinit var mediaEngine: MediaEngine
    private lateinit var contentArea: LinearLayout
    private val tabButtons = mutableListOf<Button>()

    override fun screenTitle(): String = "Truyền thông, Họp báo & Tâm lý chiến"

    override fun onCreate(savedInstanceState: Bundle?) {
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        clubId = intent.getIntExtra(EXTRA_CLUB_ID, -1)
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 8)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        activeTab = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, 2)
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(this, careerId)
        }
        mediaEngine = MediaEngine(this, careerId)
        super.onCreate(savedInstanceState)
    }

    private fun currentEpochDay(): Int = InternationalTournamentEngine.toEpochDay(currentYear, currentMonth, currentDay)

    private fun currentDateLabel(): String = NewsStore.formatDateVi(currentYear, currentMonth, currentDay, com.fma11y.football.model.TimeSlice.MORNING)

    override fun buildContent(container: LinearLayout) {
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = TalkBackHelpers.dp(this@MediaCenterActivity, 10) }
        }
        val labels = listOf("Họp báo", "Tâm lý chiến", "Điểm báo & Phong cách")
        tabButtons.clear()
        labels.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = TalkBackHelpers.dp(this@MediaCenterActivity, 50)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = TalkBackHelpers.dp(this@MediaCenterActivity, 4)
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
                    "Hãy nhận dẫn dắt một CLB để tham dự họp báo và tương tác với truyền thông."
                )
            )
            return
        }

        when (activeTab) {
            0 -> renderPressTab()
            1 -> renderMindGamesTab()
            else -> renderHeadlinesAndStyleTab()
        }

        if (announce) {
            val title = when (activeTab) {
                0 -> "Đang mở mục Họp báo"
                1 -> "Đang mở mục Tâm lý chiến"
                else -> "Đang mở mục Điểm báo và Phong cách"
            }
            TalkBackHelpers.announce(contentArea, title)
        }
    }

    private fun renderPressTab() {
        val st = mediaEngine.loadState()
        val pending = st.pendingSession
        val asst = mediaEngine.findAssistantManager(clubId)

        if (pending != null) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Đang chờ: ${pending.titleVi}",
                    "Ngày: ${pending.dateLabelVi} • Số câu hỏi: ${pending.questions.size}\nBạn có thể trực tiếp trả lời từng câu hỏi với 4 sắc thái, hoặc giao cho Trợ lý HLV trả lời thay."
                )
            )
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "Trực tiếp trả lời họp báo (${pending.questions.size} câu hỏi)",
                    R.color.bg_button_primary
                ) {
                    startPressDialogFlow(pending, 0, mutableListOf())
                }
            )
            val asstLabel = if (asst != null) {
                "Giao cho Trợ lý ${asst.displayName} (Quản lý ${asst.attrs.manManagement}, Khích lệ ${asst.attrs.motivating})"
            } else {
                "Giao cho Phòng Truyền thông CLB (Chưa có Trợ lý HLV)"
            }
            contentArea.addView(
                TalkBackHelpers.makeActionButton(this, asstLabel, R.color.bg_surface) {
                    val result = mediaEngine.delegatePressToAssistant(
                        clubId = clubId,
                        dateLabelVi = currentDateLabel(),
                        currentEpochDay = currentEpochDay()
                    )
                    showMessageDialog("Kết quả họp báo ủy quyền", result) {
                        renderActiveTab(announce = true)
                    }
                }
            )
        } else {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Không có buổi họp báo bắt buộc hôm nay",
                    "Họp báo trước trận sẽ tự động mở trước ngày thi đấu. Bạn cũng có thể chủ động mở buổi họp báo giao lưu với báo chí."
                )
            )
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "Chủ động mở Họp báo trước trận",
                    R.color.bg_button_primary
                ) {
                    val rivals = mediaEngine.findRivalClubs(clubId)
                    val firstRival = rivals.firstOrNull()
                    mediaEngine.createPressSession(
                        typeCode = "PRE_MATCH",
                        opponentName = firstRival?.second ?: "đối thủ sắp tới",
                        opponentClubId = firstRival?.first ?: -1,
                        currentEpochDay = currentEpochDay(),
                        dateLabelVi = currentDateLabel()
                    )
                    renderActiveTab(announce = true)
                }
            )
        }

        if (st.recentSessions.isNotEmpty()) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Lịch sử họp báo gần đây (${st.recentSessions.size})",
                    "Các buổi họp báo gần nhất đã hoàn thành:"
                )
            )
            st.recentSessions.take(6).forEach { s ->
                val modeVi = if (s.status == "DELEGATED") "Ủy quyền Trợ lý" else "Trực tiếp trả lời"
                contentArea.addView(
                    TalkBackHelpers.makeInfoCard(
                        this,
                        "${s.dateLabelVi} • ${s.titleVi} ($modeVi)",
                        s.summaryVi
                    )
                )
            }
        }
    }

    private fun startPressDialogFlow(
        session: PressSession,
        questionIndex: Int,
        chosenIndices: MutableList<Int>
    ) {
        if (questionIndex >= session.questions.size) {
            val result = mediaEngine.completePressConference(
                chosenOptionIndices = chosenIndices,
                dateLabelVi = currentDateLabel(),
                currentEpochDay = currentEpochDay()
            )
            showMessageDialog("Tổng kết họp báo", result) {
                renderActiveTab(announce = true)
            }
            return
        }
        val q = session.questions[questionIndex]
        val items = q.options.map { opt ->
            "[${opt.toneLabelVi}] ${opt.textVi}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Câu ${questionIndex + 1}/${session.questions.size}: ${q.promptVi}")
            .setItems(items) { _, which ->
                chosenIndices.add(which)
                startPressDialogFlow(session, questionIndex + 1, chosenIndices)
            }
            .setNegativeButton("Hủy họp báo", null)
            .show()
    }

    private fun renderMindGamesTab() {
        val st = mediaEngine.loadState()
        val rivals = mediaEngine.findRivalClubs(clubId)
        val cooldown = mediaEngine.mindGameCooldownDays()
        val today = currentEpochDay()

        contentArea.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Tâm lý chiến với HLV cùng giải đấu",
                "Chọn một CLB đối thủ để khen ngợi HLV, gây áp lực tâm lý hoặc khen ngợi ngôi sao chủ lực của họ. Thời gian chờ giữa 2 lần phát ngôn với cùng một HLV là $cooldown ngày."
            )
        )

        if (rivals.isEmpty()) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Không tìm thấy CLB cùng giải",
                    "Chưa tải được danh sách các CLB cùng hạng đấu."
                )
            )
            return
        }

        rivals.forEach { (rClubId, rClubName) ->
            val mgr = mediaEngine.findOpponentManager(rClubId)
            val mgrName = mgr?.displayName ?: "HLV trưởng $rClubName"
            val rel = mediaEngine.getRelationshipForClub(st, rClubId)
            val relText = rel?.relationLabelVi() ?: "Bình thường (0)"
            val cdLeft = if (rel != null) (cooldown - (today - rel.lastMindGameEpochDay)).coerceAtLeast(0) else 0
            val cdText = if (cdLeft > 0) " • Chờ $cdLeft ngày" else ""
            val label = "$rClubName — HLV: $mgrName\nQuan hệ: $relText$cdText"
            contentArea.addView(
                TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                    showMindGameActionDialog(rClubId, rClubName, mgrName)
                }
            )
        }
    }

    private fun showMindGameActionDialog(targetClubId: Int, clubName: String, managerName: String) {
        val actions = arrayOf(
            "Khen ngợi HLV $managerName (Tăng thiện cảm, phong cách điềm tĩnh)",
            "Gây áp lực tâm lý lên HLV $managerName (Khẩu chiến, tăng sĩ khí)",
            "Khen ngợi ngôi sao số 1 của $clubName (Gây xao nhãng đối thủ)"
        )
        val codes = listOf(
            MediaEngine.MIND_PRAISE_MANAGER,
            MediaEngine.MIND_PRESSURE_MANAGER,
            MediaEngine.MIND_PRAISE_STAR
        )
        AlertDialog.Builder(this)
            .setTitle("Phát biểu truyền thông về $clubName")
            .setItems(actions) { _, which ->
                val result = mediaEngine.sendMindGame(
                    targetClubId = targetClubId,
                    actionCode = codes[which],
                    currentEpochDay = currentEpochDay(),
                    dateLabelVi = currentDateLabel()
                )
                showMessageDialog("Phản ứng từ truyền thông", result) {
                    renderActiveTab(announce = true)
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun renderHeadlinesAndStyleTab() {
        val st = mediaEngine.loadState()
        val inbox = NewsStore(this, careerId).load()
        val styleVi = mediaEngine.computeMediaStyleVi(st)

        contentArea.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Phong cách truyền thông của bạn",
                "Phong cách: $styleVi\n" +
                    "Trực tiếp họp báo: ${st.attendedCount} • Giao Trợ lý: ${st.delegatedCount}\n" +
                    "Sắc thái: Điềm tĩnh (${st.calmCount}), Nhiệt huyết (${st.passionateCount}), Tâm lý chiến (${st.mindGameCount})\n" +
                    "Niềm tin CĐV: ${inbox.fanConfidence}% • Ban lãnh đạo: ${inbox.boardConfidence}% • Phòng thay đồ: ${inbox.lockerMorale}%"
            )
        )

        if (st.headlines.isEmpty()) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có bài điểm báo nổi bật",
                    "Các tiêu đề báo chí sau những buổi họp báo và màn tâm lý chiến của bạn sẽ xuất hiện tại đây."
                )
            )
        } else {
            st.headlines.take(15).forEach { h ->
                contentArea.addView(
                    TalkBackHelpers.makeInfoCard(
                        this,
                        "${h.dateLabelVi} • ${h.sourceVi}",
                        h.headlineVi
                    )
                )
            }
        }
    }

    private fun showMessageDialog(title: String, message: String, onDismiss: (() -> Unit)? = null) {
        TalkBackHelpers.announce(contentArea, message)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Đồng ý") { _, _ -> onDismiss?.invoke() }
            .setOnCancelListener { onDismiss?.invoke() }
            .show()
    }
}
