package com.fma11y.football.ui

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
import com.fma11y.football.data.CareerStore
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.JobMarketEngine
import com.fma11y.football.data.NewsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.JobVacancy
import com.fma11y.football.model.SavedCareerSummary

class JobCenterActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private lateinit var careerStore: CareerStore
    private lateinit var jobEngine: JobMarketEngine
    private lateinit var newsStore: NewsStore
    private lateinit var headingView: TextView
    private lateinit var contentContainer: LinearLayout

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Công việc hiện tại", "Thị trường việc làm", "Lịch sử cầm quân")
    private var activeTabIndex = 0

    private var careerId: String = ""
    private var currentYear: Int = 2026
    private var currentMonth: Int = 8
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 8)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, 0)
        activeTabIndex = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, tabTitles.lastIndex)

        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        careerStore = CareerStore(this)
        jobEngine = JobMarketEngine(this, careerId)
        newsStore = NewsStore(this, careerId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@JobCenterActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        headingView = TalkBackHelpers.makeHeading(this, "Thông tin Công việc & Thị trường HLV")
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
            layoutParams = LinearLayout.LayoutParams(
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

    private fun currentCareer(): SavedCareerSummary? = careerStore.loadAll().firstOrNull { it.id == careerId }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@JobCenterActivity, R.color.bg_surface))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
        }
        tabButtons.clear()
        tabTitles.forEachIndexed { idx, title ->
            val btn = Button(this).apply {
                text = title
                setAllCaps(false)
                setTextColor(ContextCompat.getColor(this@JobCenterActivity, R.color.text_primary))
                setOnClickListener { selectTab(idx, announceSwitch = true) }
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                lp.setMargins(6, 0, 6, 0)
                layoutParams = lp
            }
            tabButtons.add(btn)
            row.addView(btn)
        }
        hsv.addView(row)
        return hsv
    }

    private fun selectTab(idx: Int, announceSwitch: Boolean) {
        activeTabIndex = idx.coerceIn(0, tabTitles.lastIndex)
        tabButtons.forEachIndexed { i, btn ->
            val selected = i == activeTabIndex
            val bg = if (selected) R.color.bg_button_primary else R.color.bg_button
            btn.setBackgroundColor(ContextCompat.getColor(this, bg))
            btn.isSelected = selected
            ViewCompat.setStateDescription(btn, if (selected) "Đang chọn" else "Chưa chọn")
        }
        renderCurrentTab()
        if (announceSwitch) {
            TalkBackHelpers.announce(headingView, "Đang xem mục ${tabTitles[activeTabIndex]}")
        }
    }

    private fun renderCurrentTab() {
        contentContainer.removeAllViews()
        when (activeTabIndex) {
            0 -> renderCurrentJobTab()
            1 -> renderJobMarketTab()
            else -> renderHistoryTab()
        }
    }

    private fun renderCurrentJobTab() {
        val c = currentCareer()
        val clubId = c?.clubId ?: -1
        val st = jobEngine.loadState(clubId)
        val inbox = newsStore.load()

        if (clubId <= 0) {
            val body = "Trạng thái hiện tại: HLV Tự do (Đang tìm việc)\nUy tín HLV: ${jobEngine.reputationLabelVi(st.managerReputation)}\nSố ghế trống hiện có trên thị trường: ${st.vacancies.size}\n\nBạn có thể sang tab Thị trường việc làm để ứng tuyển nếu có CLB đang trống ghế, hoặc dùng chế độ Đi nghỉ phép (dừng khi có việc mới) để chờ biến động HLV tự nhiên."
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Hồ sơ nghề nghiệp HLV", body))
            return
        }

        val clubName = WorldCatalog.clubNameByIntId(clubId)
        val divName = WorldCatalog.clubById("c_$clubId")?.let { WorldCatalog.divisionById(it.divisionId)?.nameVi } ?: "Giải đấu"
        val security = jobEngine.jobSecurityLabelVi(inbox.boardConfidence, st.ultimatumActive)
        val ultLine = if (st.ultimatumActive) "\nCẢNH BÁO: Bạn đang trong thời hạn Tối hậu thư của Ban lãnh đạo!" else ""
        val body = "Câu lạc bộ: $clubName ($divName)\nNgày bắt đầu dẫn dắt: ${st.currentSpellStartVi}\nAn toàn ghế nóng: $security\nNiềm tin BLĐ: ${inbox.boardConfidence}% • Người hâm mộ: ${inbox.fanConfidence}%\nUy tín HLV: ${jobEngine.reputationLabelVi(st.managerReputation)}$ultLine"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Công việc hiện tại", body))

        contentContainer.addView(
            TalkBackHelpers.makeActionButton(this, "Từ chức HLV trưởng $clubName", R.color.bg_button_danger) {
                confirmResign(c ?: return@makeActionButton, clubName)
            }
        )
    }

    private fun confirmResign(c: SavedCareerSummary, clubName: String) {
        AlertDialog.Builder(this)
            .setTitle("Xác nhận từ chức")
            .setMessage("Bạn có chắc chắn muốn từ chức HLV trưởng $clubName không? Bạn sẽ trở thành HLV Tự do và phải chờ các CLB thực sự mở ghế trống mới có thể xin việc.")
            .setPositiveButton("Xác nhận từ chức") { _, _ ->
                val inbox = newsStore.load()
                jobEngine.resignCurrentClub(c, currentYear, currentMonth, currentDay, currentEpochDay, inbox)
                newsStore.save(inbox)
                renderCurrentTab()
                TalkBackHelpers.announce(headingView, "Bạn đã từ chức khỏi $clubName và trở thành HLV Tự do.")
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun renderJobMarketTab() {
        val c = currentCareer()
        val st = jobEngine.loadState(c?.clubId ?: -1)
        val openList = st.vacancies.filter { it.clubId != (c?.clubId ?: -1) }

        if (openList.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có CLB nào trống ghế HLV",
                    "Hiện tại không có câu lạc bộ nào vừa sa thải hoặc thay đổi HLV trưởng. Hệ thống tuân thủ quy luật tự nhiên, không tự tạo ghế trống giả. Hãy tiếp tục qua ngày hoặc dùng tính năng Đi nghỉ phép (dừng khi có CLB mở ghế mới) để chờ cơ hội."
                )
            )
            return
        }

        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Danh sách ghế HLV đang trống (${openList.size})",
                "Các CLB dưới đây vừa thực sự chia tay HLV trưởng. Chạm vào CLB bạn muốn để xem chi tiết và nộp đơn phỏng vấn."
            )
        )

        for (vac in openList) {
            val daysLeft = (vac.expiresEpoch - currentEpochDay).coerceAtLeast(1)
            val statusTag = if (vac.userRejected) " • Đã từ chối hồ sơ" else " • Còn khoảng $daysLeft ngày mở tuyển"
            val label = "${vac.clubName} (${vac.divisionName})\nDanh tiếng CLB: ${vac.clubReputation}$statusTag\nLý do trống ghế: ${vac.reasonVi}"
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                    showVacancyDetailDialog(vac)
                }
            )
        }
    }

    private fun showVacancyDetailDialog(vac: JobVacancy) {
        val c = currentCareer() ?: return
        val club = WorldCatalog.clubById("c_${vac.clubId}")
        val expect = club?.boardExpectation ?: "Hoàn thành mục tiêu giải đấu"
        val body = "Câu lạc bộ: ${vac.clubName}\nGiải đấu: ${vac.divisionName}\nDanh tiếng CLB: ${vac.clubReputation}\nKỳ vọng BLĐ: $expect\nLý do trống ghế: ${vac.reasonVi}"
        AlertDialog.Builder(this)
            .setTitle("Ứng tuyển: ${vac.clubName}")
            .setMessage(body)
            .setPositiveButton("Nộp đơn xin việc") { _, _ ->
                val (eligible, msg) = jobEngine.checkInterviewEligibility(vac)
                if (!eligible) {
                    AlertDialog.Builder(this)
                        .setTitle("Hồ sơ bị từ chối")
                        .setMessage(msg)
                        .setPositiveButton(getString(R.string.confirm), null)
                        .show()
                    TalkBackHelpers.announce(headingView, msg)
                } else {
                    startInterviewQuestion1(vac, c)
                }
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun startInterviewQuestion1(vac: JobVacancy, c: SavedCareerSummary) {
        val opts = arrayOf(
            "Xây dựng lối chơi kỷ luật, kiểm soát thế trận và phát triển bền vững (+2 điểm)",
            "Ưu tiên bóng đá tấn công cống hiến, làm hài lòng khán giả (+2 điểm)",
            "Tôi chỉ muốn đá cầm chừng, không đặt nặng thành tích (+0 điểm)"
        )
        AlertDialog.Builder(this)
            .setTitle("Phỏng vấn 1/3 — Triết lý bóng đá (${vac.clubName})")
            .setItems(opts) { _, which ->
                val pts = if (which <= 1) 2 else 0
                startInterviewQuestion2(vac, c, pts)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun startInterviewQuestion2(vac: JobVacancy, c: SavedCareerSummary, scoreSoFar: Int) {
        val opts = arrayOf(
            "Cam kết đạt hoặc vượt kỳ vọng của Ban lãnh đạo mùa này (+2 điểm)",
            "Cần 1 mùa tái thiết đội hình, cam kết giữ vững phòng thay đồ (+1 điểm)",
            "Tôi yêu cầu ngân sách khổng lồ mới đảm bảo mục tiêu (+0 điểm)"
        )
        AlertDialog.Builder(this)
            .setTitle("Phỏng vấn 2/3 — Cam kết mục tiêu")
            .setItems(opts) { _, which ->
                val pts = when (which) {
                    0 -> 2
                    1 -> 1
                    else -> 0
                }
                startInterviewQuestion3(vac, c, scoreSoFar + pts)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun startInterviewQuestion3(vac: JobVacancy, c: SavedCareerSummary, scoreSoFar: Int) {
        val opts = arrayOf(
            "Kết hợp hài hòa giữa đôn cầu thủ trẻ học viện và mua sắm thông minh (+2 điểm)",
            "Tuân thủ chặt chẽ quỹ lương và Luật Công bằng Tài chính FFP (+2 điểm)",
            "Chi tiêu tối đa để mua ngôi sao lớn bất chấp quỹ lương (+0 điểm)"
        )
        AlertDialog.Builder(this)
            .setTitle("Phỏng vấn 3/3 — Chính sách nhân sự & Tài chính")
            .setItems(opts) { _, which ->
                val pts = if (which <= 1) 2 else 0
                val inbox = newsStore.load()
                val (hired, msg) = jobEngine.evaluateInterviewAndHire(
                    vac = vac,
                    interviewScore = scoreSoFar + pts,
                    career = c,
                    currentYear = currentYear,
                    currentMonth = currentMonth,
                    currentDay = currentDay,
                    currentEpochDay = currentEpochDay,
                    inboxState = inbox
                )
                newsStore.save(inbox)
                AlertDialog.Builder(this)
                    .setTitle(if (hired) "Trúng tuyển HLV trưởng!" else "Kết quả phỏng vấn")
                    .setMessage(msg)
                    .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                        if (hired) finish() else renderCurrentTab()
                    }
                    .show()
                TalkBackHelpers.announce(headingView, msg)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun renderHistoryTab() {
        val st = jobEngine.loadState()
        if (st.spells.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có lịch sử chuyển CLB",
                    "Các chặng đường dẫn dắt trước đây (khi bạn từ chức, chuyển CLB mới hoặc bị sa thải) sẽ được lưu lại đầy đủ tại đây."
                )
            )
            return
        }
        for (sp in st.spells) {
            val body = "Giải đấu: ${sp.divisionName}\nThời gian: ${sp.startDateVi} – ${sp.endDateVi}\nLý do kết thúc: ${sp.exitReasonVi}"
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, sp.clubName, body))
        }
    }
}
