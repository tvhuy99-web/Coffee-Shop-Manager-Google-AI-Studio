package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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
import com.fma11y.football.data.CalendarDataRepository
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.MedicalEngine
import com.fma11y.football.data.ScoutingEngine
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.TrainingDevelopmentEngine
import com.fma11y.football.data.TransferAiEngine
import com.fma11y.football.model.TrainingIntensity
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.PlayerDetail
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.ProfileReadMode
import com.fma11y.football.model.TransferOffer
import com.fma11y.football.model.TransferOfferStatus
import java.util.UUID
import kotlin.math.roundToInt

class PlayerProfileActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_PLAYER_ID = "extra_player_id"
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_CURRENT_YEAR = "extra_current_year"
        const val EXTRA_CURRENT_MONTH = "extra_current_month"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
    }

    private lateinit var settingsStore: SettingsStore
    private lateinit var playerState: PlayerStateStore
    private lateinit var transferEngine: TransferAiEngine
    private lateinit var medicalEngine: MedicalEngine
    private lateinit var scoutingEngine: ScoutingEngine
    private lateinit var devEngine: TrainingDevelopmentEngine
    private lateinit var headingView: TextView
    private lateinit var moreOptionsButton: Button
    private lateinit var contentContainer: LinearLayout

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Thông số", "Phong độ", "Cá nhân", "Hợp đồng", "Lịch sử")
    private var activeTabIndex = 0
    private var forceFullAttributes = false

    private var playerId: Int = -1
    private var careerId: String = ""
    private var userClubId: Int = -1
    private var currentYear: Int = 2026
    private var currentMonth: Int = 8
    private var currentEpochDay: Int = 0
    private var detail: PlayerDetail? = null
    private var careerAttributeMasking: Boolean? = null

    private fun isAttributeMaskingActive(): Boolean {
        return careerAttributeMasking ?: settingsStore.loadGameplay().attributeMasking
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        settingsStore = SettingsStore(this)
        playerId = intent.getIntExtra(EXTRA_PLAYER_ID, -1)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        currentYear = intent.getIntExtra(EXTRA_CURRENT_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_CURRENT_MONTH, 8)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, 0)
        playerState = PlayerStateStore(this, careerId)
        transferEngine = TransferAiEngine(this, careerId)
        medicalEngine = MedicalEngine(this, careerId)
        scoutingEngine = ScoutingEngine(this, careerId)
        devEngine = TrainingDevelopmentEngine(this, careerId)
        if (careerId.isNotBlank()) {
            careerAttributeMasking = com.fma11y.football.data.CareerStore(this).loadAll()
                .firstOrNull { it.id == careerId }?.attributeMasking
        }
        detail = PlayerDatabase.getPlayerDetail(this, playerId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@PlayerProfileActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        headingView = TalkBackHelpers.makeHeading(this, resolveHeaderTitle())
        root.addView(headingView)

        moreOptionsButton = TalkBackHelpers.makeActionButton(
            this,
            getString(R.string.player_more_options),
            R.color.bg_button_primary
        ) {
            showMoreOptionsMenu()
        }
        root.addView(moreOptionsButton)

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

    private fun isOwnPlayer(): Boolean {
        val d = detail ?: return false
        return userClubId > 0 && d.summary.clubId == userClubId && !playerState.isReleased(d.summary.id)
    }

    private fun resolveHeaderTitle(): String {
        val d = detail ?: return "Hồ sơ cầu thủ"
        val nick = playerState.getNickname(d.summary.id)
        val name = if (nick.isNotBlank()) "$nick (${d.summary.displayName})" else d.summary.displayName
        return "$name • ${d.summary.positionLabelVi}"
    }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@PlayerProfileActivity, R.color.bg_surface))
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
                minHeight = TalkBackHelpers.dp(this@PlayerProfileActivity, 48)
                val px = TalkBackHelpers.dp(this@PlayerProfileActivity, 14)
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

    private fun renderCurrentTab() {
        headingView.text = resolveHeaderTitle()
        contentContainer.removeAllViews()
        val d = detail
        if (d == null) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Không tìm thấy", "Không tải được dữ liệu cầu thủ."))
            return
        }
        when (activeTabIndex) {
            0 -> renderAttributesTab(d)
            1 -> renderFormAndPositionsTab(d)
            2 -> renderPersonalTab(d)
            3 -> renderContractAndTransferTab(d)
            4 -> renderHistoryTab(d)
        }
    }

    private fun renderAttributesTab(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val age = PlayerFormatters.ageFromBirthYear(s.birthYear)
        val clubLabel = if (playerState.isReleased(s.id) || s.clubId <= 0) "Cầu thủ tự do" else WorldCatalog.clubNameByIntId(s.clubId)
        val squadNum = if (s.squadNumber > 0) "Số áo: ${s.squadNumber}\n" else ""
        val valueStr = PlayerFormatters.formatMoney(s.value, gp.currency)
        val wageStr = PlayerFormatters.formatWage(s.wage, gp.currency, gp.wagePeriod)
        val footStr = PlayerFormatters.formatFoot(d.attributes)
        val scoutLine = if (gp.showScoutRating) "\nĐánh giá tuyển trạch: ${PlayerFormatters.formatScoutRating(s.ca, s.pa)}" else ""

        val overviewBody = buildString {
            append("Câu lạc bộ: $clubLabel\n")
            append("Vị trí: ${s.positionLabelVi} • Tuổi: $age\n")
            append(squadNum)
            append("Chân thuận: $footStr\n")
            val medSt = medicalEngine.getOrInitState(s.id, currentMonth in 6..7, currentEpochDay)
            val injTag = if (medSt.isInjured) " • CHẤN THƯƠNG: ${medSt.injuryNameVi} (${medSt.injuryDaysLeft} ngày)" else ""
            append("Thể lực: ${medSt.condition}% • Cảm giác bóng: ${medSt.sharpness}% • Độ mỏi: ${medSt.fatigue}%$injTag\n")
            append("Giá trị: $valueStr • Lương: $wageStr")
            append(scoutLine)
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Thông tin tổng quan", overviewBody))

        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        val savedReport = CareerWorldDb.getScoutReport(s.id)
        val knowledgePct = when {
            isOwnPlayer() || !isAttributeMaskingActive() || playerState.isScouted(s.id) -> 100
            else -> savedReport?.knowledgePct ?: 0
        }
        val activeReport = if (isOwnPlayer()) {
            scoutingEngine.evaluatePlayerReport(d, userClubId, currentYear, currentMonth, currentEpochDay, 100, false, isOwnPlayer = true)
        } else {
            savedReport
        }
        if (activeReport != null && (isOwnPlayer() || activeReport.knowledgePct >= 35)) {
            val reportTitle = if (isOwnPlayer()) "Báo cáo Trợ lý HLV" else "Báo cáo Tuyển trạch viên (Hạng ${activeReport.grade})"
            val reportBody = buildString {
                append("Đánh giá: Hiện tại ${ScoutingEngine.formatStars(activeReport.caStars)} • Tiềm năng ${ScoutingEngine.formatStars(activeReport.paStars)}")
                if (!isOwnPlayer()) append("\nĐộ hiểu biết: ${activeReport.knowledgeLabelVi()} • Phụ trách: ${activeReport.scoutName}")
                append("\n${activeReport.summaryVi}\n")
                if (activeReport.pros.isNotEmpty()) {
                    append("\nƯu điểm:\n")
                    activeReport.pros.forEach { append("• $it\n") }
                }
                if (activeReport.cons.isNotEmpty()) {
                    append("\nNhược điểm:\n")
                    activeReport.cons.forEach { append("• $it\n") }
                }
            }.trimEnd()
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, reportTitle, reportBody))
        }

        if (isAttributeMaskingActive() && !isOwnPlayer() && knowledgePct < 35) {
            val statusMsg = if (savedReport?.activeTracking == true) {
                "Tuyển trạch viên đang theo dõi cầu thủ này (độ hiểu biết hiện tại: $knowledgePct%). Hãy tiếp tục qua ngày để mở dần các chỉ số."
            } else {
                "Cầu thủ này chưa được tuyển trạch (0%). Hãy chọn Cử tuyển trạch viên theo dõi trong Tùy chọn khác để mở dần toàn bộ 42 chỉ số."
            }
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Chỉ số đang ẩn", statusMsg))
            return
        }
        if (isAttributeMaskingActive() && !isOwnPlayer() && knowledgePct < 100) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Hiểu biết một phần ($knowledgePct%)",
                    "Các chỉ số đang hiển thị theo khoảng ước lượng. Tuyển trạch viên sẽ tiếp tục thu hẹp sai số cho đến khi đạt 100%."
                )
            )
        }

        val showFull = forceFullAttributes || gp.profileReadMode == ProfileReadMode.FULL
        val isGk = s.positionLabelVi == "TM"

        if (!showFull) {
            val pool = if (isGk) {
                PlayerFormatters.goalkeepingIndices + PlayerFormatters.physicalIndices
            } else {
                PlayerFormatters.technicalIndices + PlayerFormatters.mentalIndices + PlayerFormatters.physicalIndices
            }
            val topAttrs = pool.distinctBy { it.first }
                .sortedByDescending { PlayerFormatters.attrValue(d.attributes, it.first) }
                .take(8)
                .joinToString("\n") { (idx, label) ->
                    val delta = devEngine.getLastDeltaMap(s.id)[idx] ?: 0
                    val dTag = when {
                        delta > 0 -> " (▲ +$delta)"
                        delta < 0 -> " (▼ $delta)"
                        else -> ""
                    }
                    val rawVal = PlayerFormatters.attrValue(d.attributes, idx)
                    val valStr = if (knowledgePct < 100) ScoutingEngine.formatMaskedAttribute(rawVal, knowledgePct, s.id, idx) else "$rawVal/20$dTag"
                    "$label: $valStr"
                }
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Chỉ số nổi bật (Chế độ gọn)", topAttrs))
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, "Xem đầy đủ 42 chỉ số", R.color.bg_surface) {
                    forceFullAttributes = true
                    renderCurrentTab()
                    TalkBackHelpers.announce(contentContainer, "Đã mở đầy đủ 42 chỉ số")
                }
            )
            return
        }

        if (isGk) {
            contentContainer.addView(buildAttrGroupCard("Chỉ số Thủ môn", PlayerFormatters.goalkeepingIndices, d.attributes))
        }
        contentContainer.addView(buildAttrGroupCard("Kỹ thuật", PlayerFormatters.technicalIndices, d.attributes))
        contentContainer.addView(buildAttrGroupCard("Tinh thần", PlayerFormatters.mentalIndices, d.attributes))
        contentContainer.addView(buildAttrGroupCard("Thể chất", PlayerFormatters.physicalIndices, d.attributes))
        if (!isGk) {
            contentContainer.addView(buildAttrGroupCard("Thủ môn", PlayerFormatters.goalkeepingIndices, d.attributes))
        }
        if (gp.profileReadMode == ProfileReadMode.COMPACT) {
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, "Thu gọn chỉ số", R.color.bg_surface) {
                    forceFullAttributes = false
                    renderCurrentTab()
                    TalkBackHelpers.announce(contentContainer, "Đã thu gọn về chế độ đọc gọn")
                }
            )
        }
    }

    private fun buildAttrGroupCard(title: String, items: List<Pair<Int, String>>, blob: ByteArray): View {
        val gp = settingsStore.loadGameplay()
        val savedRep = CareerWorldDb.getScoutReport(playerId)
        val kPct = when {
            isOwnPlayer() || !isAttributeMaskingActive() || playerState.isScouted(playerId) -> 100
            else -> savedRep?.knowledgePct ?: 0
        }
        val deltaMap = devEngine.getLastDeltaMap(playerId)
        val body = items.joinToString("\n") { (idx, label) ->
            val rawVal = PlayerFormatters.attrValue(blob, idx)
            if (kPct < 100) {
                "$label: ${ScoutingEngine.formatMaskedAttribute(rawVal, kPct, playerId, idx)}"
            } else {
                val delta = deltaMap[idx] ?: 0
                val dTag = when {
                    delta > 0 -> " (▲ +$delta)"
                    delta < 0 -> " (▼ $delta)"
                    else -> ""
                }
                "$label: $rawVal/20$dTag"
            }
        }
        return TalkBackHelpers.makeInfoCard(this, title, body)
    }

    private fun renderFormAndPositionsTab(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        val seasonYear = if (currentMonth >= 7) currentYear else (currentYear - 1).coerceAtLeast(2026)
        val seasonLabel = "$seasonYear/${(seasonYear + 1) % 100}"
        val st = CareerWorldDb.getPlayerSeasonStat(d.summary.id, seasonYear)
        val apps = st?.apps ?: 0
        val goals = st?.goals ?: 0
        val assists = st?.assists ?: 0
        val yc = st?.yellowCards ?: 0
        val rc = st?.redCards ?: 0
        val motm = st?.motm ?: 0
        val cs = st?.cleanSheets ?: 0
        val avgR = st?.avgRating ?: 0.0
        val ratingStr = if (gp.ratingDecimals) String.format(java.util.Locale.US, "%.2f", avgR) else String.format(java.util.Locale.US, "%.0f", avgR)
        val gkExtra = if (d.summary.positionLabelVi == "TM" && gp.showCleanSheets) "\nSố trận giữ sạch lưới: $cs" else ""
        val statsBody = "Số trận đã đấu: $apps\nBàn thắng: $goals • Kiến tạo: $assists\nĐiểm trung bình mùa này: $ratingStr\nThẻ vàng: $yc • Thẻ đỏ: $rc • Cầu thủ xuất sắc nhất trận: $motm$gkExtra"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Thống kê mùa giải $seasonLabel", statsBody))
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Mức độ thành thạo các vị trí",
                PlayerFormatters.formatPositionsBreakdown(d.positions)
            )
        )
    }

    private fun renderPersonalTab(d: PlayerDetail) {
        val medSt = medicalEngine.getOrInitState(d.summary.id, currentMonth in 6..7, currentEpochDay)
        val medReport = buildString {
            append(medicalEngine.describeDoctorReport(d, medSt))
            if (playerState.isOnLeave(d.summary.id)) {
                append("\n• Trạng thái nghỉ phép: Đang nghỉ phép 2 tuần theo quyết định của HLV.")
            }
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Thể trạng, chấn thương và y tế", medReport))
        if (isOwnPlayer()) {
            if (medSt.isInjured && medSt.canInject) {
                val injBtnLabel = if (medSt.injectedForNextMatch) {
                    "Hủy mũi tiêm giảm đau (dưỡng thương an toàn)"
                } else {
                    "Duyệt tiêm giảm đau để đá 1 trận (nguy cơ tái phát)"
                }
                contentContainer.addView(
                    TalkBackHelpers.makeActionButton(this, injBtnLabel, R.color.bg_button_danger) {
                        val nextFlag = !medSt.injectedForNextMatch
                        medicalEngine.setInjectionForNextMatch(d.summary.id, nextFlag, currentEpochDay)
                        renderCurrentTab()
                        announceAction(
                            if (nextFlag) "Đã duyệt tiêm giảm đau cho ${d.summary.displayName} đá trận kế tiếp."
                            else "Đã hủy tiêm giảm đau cho ${d.summary.displayName}."
                        )
                    }
                )
            } else if (!medSt.isInjured) {
                val restBtnLabel = if (medSt.restDaysLeft > 0) {
                    "Hủy nghỉ tập (còn ${medSt.restDaysLeft} ngày)"
                } else {
                    "Cho nghỉ tập 2 ngày để xả tải thể lực"
                }
                contentContainer.addView(
                    TalkBackHelpers.makeActionButton(this, restBtnLabel, R.color.bg_surface) {
                        val nextDays = if (medSt.restDaysLeft > 0) 0 else 2
                        medicalEngine.setRestDays(d.summary.id, nextDays, currentEpochDay)
                        renderCurrentTab()
                        announceAction(
                            if (nextDays > 0) "Đã cho ${d.summary.displayName} nghỉ tập 2 ngày để hồi phục."
                            else "Đã gọi ${d.summary.displayName} trở lại tập luyện."
                        )
                    }
                )
            }
        }

        if (isOwnPlayer()) {
            val devSt = devEngine.getOrInitState(d.summary.id)
            val focusSpec = devEngine.getFocusSpec(devSt.individualFocus)
            val devSummary = "Giáo án cá nhân: ${focusSpec.nameVi}\nCường độ tập: ${devSt.intensity.labelVi}\nPhút thi đấu tháng này: ${devSt.monthlyMinutes} phút (${devSt.monthlyMatches} trận)"
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tập luyện & Phát triển cá nhân", devSummary))
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, "Đổi giáo án tập cá nhân / Cường độ", R.color.bg_surface) {
                    showQuickTrainingDialog(d)
                }
            )
        }
        val persSummary = PlayerFormatters.describePersonalitySummary(d.personality)
        val persDetails = PlayerFormatters.personalityIndices.joinToString("\n") { (idx, label) ->
            "$label: ${PlayerFormatters.attrValue(d.personality, idx)}/20"
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tính cách cầu thủ", "$persSummary\n\n$persDetails"))

        val disc = playerState.getDisciplineLog(d.summary.id)
        if (disc.isNotBlank()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Lịch sử kỷ luật", disc))
        }

        val note = playerState.getNote(d.summary.id)
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Ghi chú huấn luyện viên",
                note.ifBlank { "Chưa có ghi chú. Bạn có thể thêm trong mục Tùy chọn khác." }
            )
        )
    }

    private fun renderContractAndTransferTab(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val isFree = playerState.isReleased(s.id) || s.clubId <= 0
        val valInfo = transferEngine.computeFairValuation(s, currentYear, currentMonth)
        val contractBody = if (isFree) {
            "Đang là cầu thủ tự do, chưa ký hợp đồng với câu lạc bộ nào."
        } else {
            val squadTeam = if (isOwnPlayer() && playerState.isInReserves(s.id)) "Đội dự bị" else "Đội hình chính"
            val wageStr = PlayerFormatters.formatWage(s.wage, gp.currency, gp.wagePeriod)
            val role = playerState.getSquadStatus(s.id)
            val bosmanNote = if (valInfo.isBosmanEligible) " (Đủ điều kiện ký miễn phí Luật Bosman)" else ""
            "Câu lạc bộ: ${WorldCatalog.clubNameByIntId(s.clubId)}\nĐội trực thuộc: $squadTeam\nMức lương: $wageStr\nVai trò trong đội: $role\nThời hạn: ${valInfo.contractEnd} (còn ${valInfo.contractMonthsLeft} tháng)$bosmanNote"
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Chi tiết hợp đồng", contractBody))

        val valueStr = PlayerFormatters.formatMoney(s.value, gp.currency)
        val fairStr = if (valInfo.fairFeeGbp > 0) PlayerFormatters.formatMoney(valInfo.fairFeeGbp, gp.currency) else "Miễn phí"
        val trfStatus = playerState.getTransferStatus(s.id)
        val askPrice = playerState.getAskingPriceGbp(s.id)
        val askStr = if (askPrice > 0) PlayerFormatters.formatMoney(askPrice, gp.currency) else PlayerFormatters.formatMoney(valInfo.askingPriceGbp, gp.currency)
        val activeOffer = playerState.getActiveOfferLabel(s.id)
        val offerLine = if (activeOffer.isNotBlank()) "\nĐề nghị hiện tại: $activeOffer" else ""

        val transferBody = "Giá trị cơ bản: $valueStr\nĐịnh giá thị trường công bằng: $fairStr\nTrạng thái chuyển nhượng: $trfStatus\nGiá yêu cầu dự kiến: $askStr\nNhận định CLB chủ quản: ${valInfo.sellerReluctanceVi}$offerLine"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tình trạng chuyển nhượng", transferBody))
    }

    private fun renderHistoryTab(d: PlayerDetail) {
        val s = d.summary
        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        val rows = CareerWorldDb.getPlayerCareerHistory(s.id)
        if (rows.isEmpty()) {
            val clubName = if (playerState.isReleased(s.id) || s.clubId <= 0) "Tự do" else WorldCatalog.clubNameByIntId(s.clubId)
            val seasonYear = if (currentMonth >= 7) currentYear else (currentYear - 1).coerceAtLeast(2026)
            val body = "Mùa $seasonYear/${(seasonYear + 1) % 100} • $clubName • 0 trận • 0 bàn • Điểm TB: 0.00\n\nThống kê từng mùa giải sẽ tự động lưu lại sau mỗi trận đấu."
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Lịch sử sự nghiệp", body))
            return
        }
        val totalApps = rows.sumOf { it.apps }
        val totalGoals = rows.sumOf { it.goals }
        val totalAssists = rows.sumOf { it.assists }
        val totalRating = rows.sumOf { it.ratingSum }
        val careerAvg = if (totalApps > 0) totalRating / totalApps else 0.0
        val lines = rows.joinToString("\n") { r ->
            String.format(
                java.util.Locale.US,
                "Mùa %s • %s • %d trận • %d bàn • %d kiến tạo • Điểm TB: %.2f",
                r.seasonLabel(),
                r.clubName.ifBlank { "CLB" },
                r.apps,
                r.goals,
                r.assists,
                r.avgRating
            )
        }
        val summary = String.format(
            java.util.Locale.US,
            "Tổng sự nghiệp: %d trận • %d bàn • %d kiến tạo • Điểm TB: %.2f\n\n%s",
            totalApps,
            totalGoals,
            totalAssists,
            careerAvg,
            lines
        )
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Lịch sử sự nghiệp", summary))
    }

    private fun showMoreOptionsMenu() {
        val d = detail ?: return
        val s = d.summary
        val own = isOwnPlayer()
        val isFree = playerState.isReleased(s.id) || s.clubId <= 0
        val valInfo = transferEngine.computeFairValuation(s, currentYear, currentMonth)
        val actions = mutableListOf<Pair<String, () -> Unit>>()

        if (own) {
            val inRes = playerState.isInReserves(s.id)
            actions.add(
                (if (inRes) "Đẩy lên đội chính" else "Đưa xuống đội dự bị") to {
                    playerState.setInReserves(s.id, !inRes)
                    renderCurrentTab()
                    announceAction(if (inRes) "Đã đẩy ${s.displayName} lên đội chính." else "Đã đưa ${s.displayName} xuống đội dự bị.")
                }
            )
            actions.add("Đặt trạng thái chuyển nhượng / cho mượn" to { showTransferStatusDialog(d) })
            actions.add("Đặt vai trò trong đội" to { showSquadStatusDialog(d) })
            actions.add("Đề nghị hợp đồng mới" to { showContractRenewalDialog(d) })
            actions.add("Chào bán / chào mượn cho CLB khác" to { showOfferToClubsDialog(d) })
            actions.add("Nói chuyện với cầu thủ" to { showTalkToPlayerDialog(d) })
            actions.add("Kỷ luật cầu thủ" to { showDisciplineDialog(d) })
            actions.add("Phòng thay đồ, Thứ bậc & Lời hứa" to {
                val i = Intent(this, DynamicsCenterActivity::class.java).apply {
                    putExtra(DynamicsCenterActivity.EXTRA_CAREER_ID, careerId)
                    putExtra(DynamicsCenterActivity.EXTRA_CLUB_ID, userClubId)
                    putExtra(DynamicsCenterActivity.EXTRA_YEAR, currentYear)
                    putExtra(DynamicsCenterActivity.EXTRA_MONTH, currentMonth)
                    putExtra(DynamicsCenterActivity.EXTRA_EPOCH_DAY, currentEpochDay)
                }
                startActivity(i)
            })
            val onLeave = playerState.isOnLeave(s.id)
            actions.add(
                (if (onLeave) "Gọi trở lại từ kỳ nghỉ phép" else "Cho nghỉ phép 2 tuần") to {
                    playerState.setOnLeave(s.id, !onLeave)
                    renderCurrentTab()
                    announceAction(if (onLeave) "Đã gọi ${s.displayName} trở lại tập luyện." else "Đã cho ${s.displayName} nghỉ phép 2 tuần.")
                }
            )
            actions.add("Yêu cầu báo cáo y tế / Phục hồi" to {
                val st = medicalEngine.getOrInitState(s.id, currentMonth in 6..7, currentEpochDay)
                val rep = medicalEngine.describeDoctorReport(d, st)
                AlertDialog.Builder(this)
                    .setTitle("Báo cáo Y tế: ${s.displayName}")
                    .setMessage(rep)
                    .setPositiveButton(getString(R.string.ng_close), null)
                    .show()
                TalkBackHelpers.announce(headingView, rep)
            })
            actions.add("Yêu cầu báo cáo trợ lý HLV" to {
                val rep = scoutingEngine.evaluatePlayerReport(d, userClubId, currentYear, currentMonth, currentEpochDay, 100, false, isOwnPlayer = true)
                val msg = "${rep.summaryVi}\n\nƯu điểm:\n${rep.pros.joinToString("\n") { "• $it" }}\n\nNhược điểm:\n${rep.cons.joinToString("\n") { "• $it" }}"
                AlertDialog.Builder(this)
                    .setTitle("Báo cáo Trợ lý HLV: ${s.displayName}")
                    .setMessage(msg)
                    .setPositiveButton(getString(R.string.ng_close), null)
                    .show()
                announceAction("Trợ lý HLV đánh giá ${s.displayName}: ${rep.summaryVi}")
            })
            actions.add("Thỏa thuận chấm dứt hợp đồng / Thanh lý tự do" to { confirmReleasePlayer(d) })
            actions.add("Đặt / sửa biệt danh" to { showTextInputDialog("Biệt danh cầu thủ", playerState.getNickname(s.id)) {
                playerState.setNickname(s.id, it)
                renderCurrentTab()
                announceAction("Đã cập nhật biệt danh cho ${s.displayName}.")
            } })
        } else {
            if (isFree) {
                actions.add("Đề nghị ký hợp đồng tự do (Miễn phí)" to { showFreeOrBosmanNegotiation(d, isFree = true) })
                actions.add("Mời thử việc (1 đến 4 tuần)" to { showTrialDialog(d) })
            } else {
                if (valInfo.isBosmanEligible) {
                    actions.add("Ký miễn phí theo Luật Bosman (HĐ ≤ 6 tháng)" to { showFreeOrBosmanNegotiation(d, isFree = false) })
                }
                actions.add("Đề nghị mua" to { showTransferBidDialog(d, isLoan = false) })
                actions.add("Đề nghị mượn" to { showTransferBidDialog(d, isLoan = true) })
                actions.add("Hỏi giá chuyển nhượng" to { showEnquiryDialog(d) })
            }
            if (playerState.getActiveOfferLabel(s.id).isNotBlank()) {
                actions.add("Rút đề nghị đang gửi" to {
                    playerState.setActiveOfferLabel(s.id, "")
                    renderCurrentTab()
                    announceAction("Đã rút đề nghị chuyển nhượng dành cho ${s.displayName}.")
                })
            }
            val curRep = CareerWorldDb.getScoutReport(s.id)
            if (!playerState.isScouted(s.id) && (curRep?.knowledgePct ?: 0) < 100) {
                val btnText = if (curRep?.activeTracking == true) {
                    "Thúc đẩy báo cáo tuyển trạch (hiện ${curRep.knowledgePct}%)"
                } else {
                    "Cử tuyển trạch viên theo dõi"
                }
                actions.add(btnText to {
                    val rec = scoutingEngine.startIndividualScouting(s.id, userClubId, currentYear, currentMonth, currentEpochDay)
                    renderCurrentTab()
                    val pct = rec?.knowledgePct ?: 0
                    val notice = if (pct >= 100) {
                        "Tuyển trạch viên đã hoàn tất 100% báo cáo cho ${s.displayName} (Hạng ${rec?.grade}). Toàn bộ chỉ số đã được mở."
                    } else {
                        "Đã cử tuyển trạch viên theo dõi ${s.displayName}. Độ hiểu biết ban đầu đạt $pct% và sẽ tự động tăng mỗi ngày cho đến khi đạt 100%."
                    }
                    announceAction(notice)
                })
            }
            val shortlisted = playerState.isShortlisted(s.id)
            actions.add(
                (if (shortlisted) "Xóa khỏi danh sách theo dõi" else "Thêm vào danh sách theo dõi") to {
                    playerState.setShortlisted(s.id, !shortlisted)
                    announceAction(if (shortlisted) "Đã xóa ${s.displayName} khỏi danh sách theo dõi." else "Đã thêm ${s.displayName} vào danh sách theo dõi.")
                }
            )
        }

        actions.add("Tạo / sửa ghi chú HLV" to { showTextInputDialog("Ghi chú huấn luyện viên", playerState.getNote(s.id)) {
            playerState.setNote(s.id, it)
            renderCurrentTab()
            announceAction("Đã lưu ghi chú cho ${s.displayName}.")
        } })
        actions.add("Đặt làm cầu thủ so sánh 1" to {
            playerState.setCompareSlot1(s.id)
            announceAction("Đã chọn ${s.displayName} làm cầu thủ so sánh số 1.")
        })
        actions.add("Đặt làm cầu thủ so sánh 2" to {
            playerState.setCompareSlot2(s.id)
            announceAction("Đã chọn ${s.displayName} làm cầu thủ so sánh số 2.")
        })
        if (playerState.getCompareSlot1() > 0 && playerState.getCompareSlot2() > 0) {
            actions.add("So sánh hai cầu thủ đã chọn" to { showComparisonDialog() })
        }
        actions.add("Tìm cầu thủ tương tự" to {
            val intent = Intent(this, SquadListActivity::class.java).apply {
                putExtra(SquadListActivity.EXTRA_MODE, SquadListActivity.MODE_SIMILAR)
                putExtra(SquadListActivity.EXTRA_CAREER_ID, careerId)
                putExtra(SquadListActivity.EXTRA_CLUB_ID, userClubId)
                putExtra(SquadListActivity.EXTRA_SIMILAR_TO_ID, s.id)
            }
            startActivity(intent)
        })

        val labels = actions.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.player_more_options))
            .setItems(labels) { _, which -> actions[which].second.invoke() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showEnquiryDialog(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val valInfo = transferEngine.computeFairValuation(s, currentYear, currentMonth)
        val clubName = WorldCatalog.clubNameByIntId(s.clubId)
        val fairStr = PlayerFormatters.formatMoney(valInfo.fairFeeGbp, gp.currency)
        val askStr = PlayerFormatters.formatMoney(valInfo.askingPriceGbp, gp.currency)
        val msg = "$clubName phản hồi thư hỏi giá cho ${s.displayName}:\n\n" +
            "• Giá yêu cầu mong muốn: $askStr\n" +
            "• Định giá thị trường công bằng: $fairStr\n" +
            "• Hợp đồng hiện tại: đến ${valInfo.contractEnd} (còn ${valInfo.contractMonthsLeft} tháng)\n" +
            "• Thái độ CLB: ${valInfo.sellerReluctanceVi}\n\n" +
            valInfo.explanationVi
        playerState.setActiveOfferLabel(s.id, "Đã hỏi giá (CLB đòi $askStr)")
        renderCurrentTab()
        AlertDialog.Builder(this)
            .setTitle("Kết quả hỏi giá chuyển nhượng")
            .setMessage(msg)
            .setPositiveButton("Đề nghị mua ngay") { _, _ -> showTransferBidDialog(d, isLoan = false) }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
        announceAction("$clubName yêu cầu mức giá khoảng $askStr cho ${s.displayName}.")
    }

    private fun showContractRenewalDialog(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val expWage = transferEngine.expectedWeeklyWage(s, userClubId)
        val wageChoices = listOf(
            expWage,
            (expWage * 1.12).roundToInt(),
            (expWage * 1.25).roundToInt()
        )
        val wageLabels = wageChoices.mapIndexed { idx, w ->
            val tag = when (idx) {
                0 -> "Đúng kỳ vọng"
                1 -> "Tăng nhẹ (+12%)"
                else -> "Hậu hĩnh (+25%)"
            }
            "$tag: ${PlayerFormatters.formatWage(w, gp.currency, gp.wagePeriod)}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Gia hạn hợp đồng với ${s.displayName}")
            .setItems(wageLabels) { _, wIdx ->
                val chosenWage = wageChoices[wIdx]
                val yearsArr = arrayOf("2 năm", "3 năm", "4 năm", "5 năm")
                AlertDialog.Builder(this)
                    .setTitle("Chọn thời hạn gia hạn")
                    .setItems(yearsArr) { _, yIdx ->
                        val years = yIdx + 2
                        val role = playerState.getSquadStatus(s.id)
                        val (accepted, msg) = transferEngine.evaluatePlayerContract(
                            detail = d,
                            targetClubId = userClubId,
                            offeredWage = chosenWage,
                            contractYears = years,
                            promisedRoleVi = if (role.contains("Trụ cột")) "Ngôi sao chủ lực" else "Đá chính"
                        )
                        if (accepted) {
                            val newEnd = "${currentYear + years}-06-30"
                            val currentTier = CareerWorldDb.loadSquadTierOverrides()[s.id]?.first ?: CareerWorldDb.TIER_FIRST
                            CareerWorldDb.applyPlayerTransfer(
                                context = this,
                                careerId = careerId,
                                personId = s.id,
                                newClubId = userClubId,
                                newCa = s.ca,
                                newPa = s.pa,
                                newWage = chosenWage,
                                newValue = s.value,
                                newContractEnd = newEnd,
                                newTier = currentTier
                            )
                            detail = PlayerDatabase.getPlayerDetail(this, playerId)
                            playerState.setActiveOfferLabel(s.id, "")
                            renderCurrentTab()
                            AlertDialog.Builder(this)
                                .setTitle("Gia hạn thành công!")
                                .setMessage("${s.displayName} đã ký gia hạn đến $newEnd với mức lương ${PlayerFormatters.formatWage(chosenWage, gp.currency, gp.wagePeriod)}.")
                                .setPositiveButton(getString(R.string.confirm), null)
                                .show()
                            announceAction("Đã gia hạn hợp đồng thành công cho ${s.displayName} đến $newEnd.")
                        } else {
                            AlertDialog.Builder(this)
                                .setTitle("Cầu thủ chưa đồng ý gia hạn")
                                .setMessage(msg)
                                .setPositiveButton(getString(R.string.confirm), null)
                                .show()
                            announceAction(msg)
                        }
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTransferStatusDialog(d: PlayerDetail) {
        val options = arrayOf("Không rao bán", "Đang rao bán", "Cho mượn", "Yêu cầu chuyển nhượng")
        val current = options.indexOf(playerState.getTransferStatus(d.summary.id)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Trạng thái chuyển nhượng")
            .setSingleChoiceItems(options, current) { dialog, which ->
                playerState.setTransferStatus(d.summary.id, options[which])
                renderCurrentTab()
                announceAction("Đã đổi trạng thái chuyển nhượng thành ${options[which]}.")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showSquadStatusDialog(d: PlayerDetail) {
        val options = arrayOf(
            "Trụ cột không thể thay thế",
            "Đội một quan trọng",
            "Xoay tua đội hình",
            "Dự bị cho đội một",
            "Tài năng trẻ cần phát triển",
            "Không còn trong kế hoạch"
        )
        val current = options.indexOf(playerState.getSquadStatus(d.summary.id)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Vai trò trong đội")
            .setSingleChoiceItems(options, current) { dialog, which ->
                playerState.setSquadStatus(d.summary.id, options[which])
                renderCurrentTab()
                announceAction("Đã đặt vai trò của ${d.summary.displayName}: ${options[which]}.")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showOfferToClubsDialog(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val valInfo = transferEngine.computeFairValuation(s, currentYear, currentMonth)
        val fairFee = valInfo.fairFeeGbp
        val discountFee = (fairFee * 0.85).roundToInt().coerceAtLeast(25_000)
        val options = arrayOf(
            "Chào bán giá thị trường (${PlayerFormatters.formatMoney(fairFee, gp.currency)})",
            "Chào bán nhanh giảm 15% (${PlayerFormatters.formatMoney(discountFee, gp.currency)})",
            "Chào cho mượn tới các CLB khác"
        )
        AlertDialog.Builder(this)
            .setTitle("Chào ${s.displayName} cho các CLB khác")
            .setItems(options) { _, which ->
                val isLoan = which == 2
                val askFee = when (which) {
                    0 -> fairFee
                    1 -> discountFee
                    else -> 0
                }
                playerState.setTransferStatus(s.id, if (isLoan) "Cho mượn" else "Đang rao bán")
                val offers = transferEngine.offerPlayerToAiClubs(
                    player = s,
                    userClubId = userClubId,
                    askingFeeGbp = askFee,
                    isLoan = isLoan,
                    currentYear = currentYear,
                    currentMonth = currentMonth,
                    currentEpochDay = currentEpochDay
                )
                val summary = if (offers.isEmpty()) {
                    "Chưa có CLB AI nào gửi đề nghị ngay lúc này cho ${s.displayName}. Cầu thủ đã được đưa lên danh sách chuyển nhượng."
                } else {
                    val listText = offers.joinToString("\n") { o ->
                        val deal = if (o.isLoan) "Mượn (trả ${o.loanWagePct}% lương)" else PlayerFormatters.formatMoney(o.upfrontFeeGbp, gp.currency)
                        "• ${o.toClubName}: $deal"
                    }
                    "Có ${offers.size} CLB đã gửi đề nghị chính thức cho ${s.displayName}:\n\n$listText\n\nHãy mở Trung tâm chuyển nhượng → Đề nghị đến để Chấp nhận, Đòi tăng giá hoặc Từ chối."
                }
                playerState.setActiveOfferLabel(s.id, if (offers.isEmpty()) "Đang rao bán" else "Có ${offers.size} CLB hỏi mua/mượn")
                renderCurrentTab()
                AlertDialog.Builder(this)
                    .setTitle("Kết quả chào bán")
                    .setMessage(summary)
                    .setPositiveButton(getString(R.string.confirm), null)
                    .show()
                announceAction(if (offers.isEmpty()) "Chưa có CLB nào gửi đề nghị ngay lúc này." else "Có ${offers.size} câu lạc bộ đã gửi đề nghị cho ${s.displayName}.")
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTalkToPlayerDialog(d: PlayerDetail) {
        val topics = arrayOf(
            "Khen ngợi phong độ tập luyện",
            "Động viên tinh thần thi đấu",
            "Yêu cầu cải thiện phong độ gần đây"
        )
        AlertDialog.Builder(this)
            .setTitle("Nói chuyện với ${d.summary.displayName}")
            .setItems(topics) { _, which ->
                val reply = when (which) {
                    0 -> "${d.summary.displayName} rất vui khi được khen ngợi và hứa tiếp tục cố gắng."
                    1 -> "${d.summary.displayName} cảm thấy tự tin hơn trước trận đấu sắp tới."
                    else -> "${d.summary.displayName} ghi nhận góp ý và cam kết tập luyện chăm chỉ hơn."
                }
                announceAction(reply)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showDisciplineDialog(d: PlayerDetail) {
        val punishments = arrayOf("Cảnh cáo chính thức", "Phạt 1 tuần lương", "Phạt 2 tuần lương")
        val reasons = arrayOf("Hành vi thiếu chuyên nghiệp", "Nhận thẻ đỏ trận trước", "Hành vi bạo lực", "Phong độ kém")
        AlertDialog.Builder(this)
            .setTitle("Chọn hình thức kỷ luật")
            .setItems(punishments) { _, pIdx ->
                AlertDialog.Builder(this)
                    .setTitle("Chọn lý do kỷ luật")
                    .setItems(reasons) { _, rIdx ->
                        val record = "${punishments[pIdx]} — Lý do: ${reasons[rIdx]}"
                        playerState.setDisciplineLog(d.summary.id, record)
                        renderCurrentTab()
                        announceAction("Đã áp dụng kỷ luật với ${d.summary.displayName}: $record.")
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun confirmReleasePlayer(d: PlayerDetail) {
        AlertDialog.Builder(this)
            .setTitle("Thanh lý hợp đồng")
            .setMessage("Bạn có chắc muốn chấm dứt hợp đồng và để ${d.summary.displayName} rời đội theo dạng tự do không?")
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                playerState.markReleased(d.summary.id)
                renderCurrentTab()
                announceAction("${d.summary.displayName} đã chấm dứt hợp đồng và trở thành cầu thủ tự do.")
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showFreeOrBosmanNegotiation(d: PlayerDetail, isFree: Boolean) {
        if (userClubId <= 0) {
            announceAction("Bạn cần dẫn dắt một câu lạc bộ để ký hợp đồng với cầu thủ.")
            return
        }
        val s = d.summary
        val state = transferEngine.loadState(userClubId)
        val offer = TransferOffer(
            id = UUID.randomUUID().toString(),
            playerId = s.id,
            playerName = s.displayName,
            positionVi = s.positionLabelVi,
            age = (currentYear - s.birthYear).coerceIn(15, 45),
            ca = s.ca,
            pa = s.pa,
            fromClubId = if (isFree) -1 else s.clubId,
            fromClubName = if (isFree) "Cầu thủ tự do" else WorldCatalog.clubNameByIntId(s.clubId),
            toClubId = userClubId,
            toClubName = WorldCatalog.clubNameByIntId(userClubId),
            isLoan = false,
            isBosman = true,
            upfrontFeeGbp = 0,
            installmentFeeGbp = 0,
            sellOnPct = 0,
            npvFeeGbp = 0,
            status = TransferOfferStatus.ACCEPTED_BY_CLUB,
            createdEpochDay = currentEpochDay,
            isIncomingToUser = false
        )
        state.offers.add(0, offer)
        transferEngine.saveState(state)
        showPlayerContractStep(d, offer)
    }

    private fun showTransferBidDialog(d: PlayerDetail, isLoan: Boolean) {
        if (userClubId <= 0) {
            announceAction("Bạn cần dẫn dắt một câu lạc bộ để gửi đề nghị chuyển nhượng.")
            return
        }
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val state = transferEngine.loadState(userClubId)
        val valInfo = transferEngine.computeFairValuation(s, currentYear, currentMonth)

        if (isLoan) {
            val wagePcts = listOf(40, 60, 80, 100)
            val labels = wagePcts.map { "Mượn hết mùa (bạn trả $it% lương)" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Đề nghị mượn ${s.displayName}")
                .setItems(labels) { _, which ->
                    val offer = TransferOffer(
                        id = UUID.randomUUID().toString(),
                        playerId = s.id,
                        playerName = s.displayName,
                        positionVi = s.positionLabelVi,
                        age = (currentYear - s.birthYear).coerceIn(15, 45),
                        ca = s.ca,
                        pa = s.pa,
                        fromClubId = s.clubId,
                        fromClubName = WorldCatalog.clubNameByIntId(s.clubId),
                        toClubId = userClubId,
                        toClubName = WorldCatalog.clubNameByIntId(userClubId),
                        isLoan = true,
                        isBosman = false,
                        upfrontFeeGbp = 0,
                        installmentFeeGbp = 0,
                        sellOnPct = 0,
                        npvFeeGbp = 0,
                        loanWagePct = wagePcts[which],
                        createdEpochDay = currentEpochDay,
                        isIncomingToUser = false
                    )
                    handleClubBidEvaluation(d, state, offer)
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
            return
        }

        val fair = valInfo.fairFeeGbp.coerceAtLeast(30_000)
        val low = (fair * 0.85).roundToInt()
        val high = valInfo.askingPriceGbp
        val splitUpfront = (fair * 0.65).roundToInt()
        val splitInst = (fair * 0.40).roundToInt()

        data class BidPkg(val label: String, val upfront: Int, val inst: Int, val sellOn: Int)
        val packages = listOf(
            BidPkg("Trả thấp thăm dò: ${PlayerFormatters.formatMoney(low, gp.currency)} trả ngay", low, 0, 0),
            BidPkg("Đúng giá thị trường: ${PlayerFormatters.formatMoney(fair, gp.currency)} trả ngay", fair, 0, 0),
            BidPkg("Trả góp linh hoạt: ${PlayerFormatters.formatMoney(splitUpfront, gp.currency)} ngay + ${PlayerFormatters.formatMoney(splitInst, gp.currency)} trả góp + 15% bán lại", splitUpfront, splitInst, 15),
            BidPkg("Đáp ứng giá yêu cầu: ${PlayerFormatters.formatMoney(high, gp.currency)} trả ngay", high, 0, 0)
        )
        val budgetStr = PlayerFormatters.formatMoney(state.userBudgetGbp.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), gp.currency)

        AlertDialog.Builder(this)
            .setTitle("Bước 1: Đề nghị mua ${s.displayName} (Ngân sách: $budgetStr)")
            .setItems(packages.map { it.label }.toTypedArray()) { _, which ->
                val pkg = packages[which]
                if (pkg.upfront.toLong() > state.userBudgetGbp) {
                    announceAction("Ngân sách chuyển nhượng hiện tại ($budgetStr) không đủ để trả trước ${PlayerFormatters.formatMoney(pkg.upfront, gp.currency)}.")
                    return@setItems
                }
                val offer = TransferOffer(
                    id = UUID.randomUUID().toString(),
                    playerId = s.id,
                    playerName = s.displayName,
                    positionVi = s.positionLabelVi,
                    age = (currentYear - s.birthYear).coerceIn(15, 45),
                    ca = s.ca,
                    pa = s.pa,
                    fromClubId = s.clubId,
                    fromClubName = WorldCatalog.clubNameByIntId(s.clubId),
                    toClubId = userClubId,
                    toClubName = WorldCatalog.clubNameByIntId(userClubId),
                    isLoan = false,
                    isBosman = false,
                    upfrontFeeGbp = pkg.upfront,
                    installmentFeeGbp = pkg.inst,
                    sellOnPct = pkg.sellOn,
                    npvFeeGbp = 0,
                    createdEpochDay = currentEpochDay,
                    isIncomingToUser = false
                )
                handleClubBidEvaluation(d, state, offer)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun handleClubBidEvaluation(d: PlayerDetail, state: com.fma11y.football.model.TransferMarketState, offer: TransferOffer) {
        val (status, responseVi) = transferEngine.evaluateClubBid(offer, d.summary, currentYear, currentMonth)
        state.offers.add(0, offer)
        transferEngine.saveState(state)
        playerState.setActiveOfferLabel(d.summary.id, status.labelVi)
        renderCurrentTab()

        when (status) {
            TransferOfferStatus.ACCEPTED_BY_CLUB -> {
                AlertDialog.Builder(this)
                    .setTitle("CLB chủ quản đã đồng ý!")
                    .setMessage(responseVi)
                    .setPositiveButton("Bước 2: Đàm phán hợp đồng cầu thủ") { _, _ ->
                        showPlayerContractStep(d, offer)
                    }
                    .setNegativeButton("Để sau", null)
                    .show()
                announceAction(responseVi)
            }
            TransferOfferStatus.COUNTERED -> {
                AlertDialog.Builder(this)
                    .setTitle("CLB chủ quản phản đề nghị")
                    .setMessage(responseVi)
                    .setPositiveButton("Chấp nhận & đàm phán cầu thủ") { _, _ ->
                        if (!offer.isLoan && offer.upfrontFeeGbp.toLong() > state.userBudgetGbp) {
                            announceAction("Ngân sách chuyển nhượng không đủ để đáp ứng mức phản đề nghị này.")
                            return@setPositiveButton
                        }
                        offer.status = TransferOfferStatus.ACCEPTED_BY_CLUB
                        transferEngine.saveState(state)
                        showPlayerContractStep(d, offer)
                    }
                    .setNegativeButton("Để sau", null)
                    .show()
                announceAction(responseVi)
            }
            else -> {
                AlertDialog.Builder(this)
                    .setTitle("Đề nghị bị từ chối")
                    .setMessage(responseVi)
                    .setPositiveButton(getString(R.string.confirm), null)
                    .show()
                announceAction(responseVi)
            }
        }
    }

    private fun showPlayerContractStep(d: PlayerDetail, offer: TransferOffer) {
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val expWage = transferEngine.expectedWeeklyWage(s, userClubId)
        val wageChoices = listOf(
            (expWage * 0.90).roundToInt(),
            expWage,
            (expWage * 1.15).roundToInt(),
            (expWage * 1.30).roundToInt()
        )
        val wageLabels = wageChoices.mapIndexed { idx, w ->
            val tag = when (idx) {
                0 -> "Tiết kiệm (-10%)"
                1 -> "Đúng kỳ vọng"
                2 -> "Hấp dẫn (+15%)"
                else -> "Hậu hĩnh (+30%)"
            }
            "$tag: ${PlayerFormatters.formatWage(w, gp.currency, gp.wagePeriod)}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Bước 2: Chọn mức lương cho ${s.displayName}")
            .setItems(wageLabels) { _, wIdx ->
                val chosenWage = wageChoices[wIdx]
                val roles = arrayOf("Ngôi sao chủ lực", "Đá chính", "Xoay tua", "Dự bị U21")
                AlertDialog.Builder(this)
                    .setTitle("Chọn vai trò cam kết trong đội")
                    .setItems(roles) { _, rIdx ->
                        val chosenRole = roles[rIdx]
                        val yearsArr = arrayOf("2 năm", "3 năm", "4 năm", "5 năm")
                        AlertDialog.Builder(this)
                            .setTitle("Chọn thời hạn hợp đồng")
                            .setItems(yearsArr) { _, yIdx ->
                                val years = yIdx + 2
                                val (accepted, msg) = transferEngine.evaluatePlayerContract(
                                    detail = d,
                                    targetClubId = userClubId,
                                    offeredWage = chosenWage,
                                    contractYears = years,
                                    promisedRoleVi = chosenRole
                                )
                                val state = transferEngine.loadState(userClubId)
                                val stored = state.offers.firstOrNull { it.id == offer.id } ?: offer
                                stored.proposedWageWeekly = chosenWage
                                stored.proposedContractYears = years
                                stored.promisedRoleVi = chosenRole
                                stored.lastResponseVi = msg
                                if (accepted) {
                                    val dateLabel = CalendarDataRepository.epochDayToDateLabelVi(currentEpochDay)
                                    transferEngine.completeTransfer(state, stored, userClubId, currentYear, currentEpochDay, dateLabel)
                                    detail = PlayerDatabase.getPlayerDetail(this, playerId)
                                    renderCurrentTab()
                                    AlertDialog.Builder(this)
                                        .setTitle("Hoàn tất chuyển nhượng!")
                                        .setMessage("$msg\n\n${s.displayName} đã chính thức gia nhập ${WorldCatalog.clubNameByIntId(userClubId)}.")
                                        .setPositiveButton(getString(R.string.confirm), null)
                                        .show()
                                    announceAction("Hoàn tất chuyển nhượng! ${s.displayName} đã gia nhập đội bóng của bạn.")
                                } else {
                                    stored.status = TransferOfferStatus.FAILED_PLAYER
                                    transferEngine.saveState(state)
                                    playerState.setActiveOfferLabel(s.id, "Cầu thủ từ chối hợp đồng")
                                    renderCurrentTab()
                                    AlertDialog.Builder(this)
                                        .setTitle("Cầu thủ từ chối hợp đồng")
                                        .setMessage(msg)
                                        .setPositiveButton(getString(R.string.confirm), null)
                                        .show()
                                    announceAction(msg)
                                }
                            }
                            .setNegativeButton(getString(R.string.cancel), null)
                            .show()
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTrialDialog(d: PlayerDetail) {
        val options = arrayOf("Thử việc 1 tuần", "Thử việc 2 tuần", "Thử việc 4 tuần")
        AlertDialog.Builder(this)
            .setTitle("Mời thử việc")
            .setItems(options) { _, which ->
                playerState.setActiveOfferLabel(d.summary.id, "Lời mời ${options[which].lowercase()}")
                renderCurrentTab()
                announceAction("Đã gửi lời mời ${options[which].lowercase()} tới ${d.summary.displayName}.")
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTextInputDialog(title: String, initial: String, onSave: (String) -> Unit) {
        val edit = EditText(this).apply {
            setText(initial)
            setSelection(initial.length)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(edit)
            .setPositiveButton(getString(R.string.save)) { _, _ -> onSave(edit.text.toString()) }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showComparisonDialog() {
        val id1 = playerState.getCompareSlot1()
        val id2 = playerState.getCompareSlot2()
        val p1 = PlayerDatabase.getPlayerDetail(this, id1)
        val p2 = PlayerDatabase.getPlayerDetail(this, id2)
        if (p1 == null || p2 == null) {
            announceAction("Cần chọn đủ 2 cầu thủ để so sánh.")
            return
        }
        val gp = settingsStore.loadGameplay()
        val text = PlayerFormatters.formatComparisonText(p1, p2, gp.currency, gp.wagePeriod)
        AlertDialog.Builder(this)
            .setTitle("So sánh cầu thủ")
            .setMessage(text)
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun announceAction(message: String) {
        TalkBackHelpers.announce(contentContainer, message)
    }

    private fun showQuickTrainingDialog(d: PlayerDetail) {
        val isGk = d.summary.positionLabelVi.startsWith("TM")
        val focuses = TrainingDevelopmentEngine.loadIndividualFocuses(this)
            .filter { it.code == "BALANCED" || it.isGoalkeeper == isGk }
        val options = arrayOf("Chọn giáo án cá nhân", "Đổi cường độ tập (Nhẹ / Tiêu chuẩn / Gấp đôi)")
        AlertDialog.Builder(this)
            .setTitle("Tập luyện: ${d.summary.displayName}")
            .setItems(options) { _, which ->
                if (which == 0) {
                    val labels = focuses.map { it.nameVi }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Giáo án cá nhân")
                        .setItems(labels) { _, fIdx ->
                            val chosen = focuses[fIdx]
                            devEngine.setIndividualFocus(d.summary.id, chosen.code)
                            renderCurrentTab()
                            announceAction("Đã đặt giáo án ${chosen.nameVi} cho ${d.summary.displayName}.")
                        }
                        .setNegativeButton(getString(R.string.cancel), null)
                        .show()
                } else {
                    val items = TrainingIntensity.entries
                    val labels = items.map { it.labelVi }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Cường độ tập luyện")
                        .setItems(labels) { _, iIdx ->
                            val chosen = items[iIdx]
                            devEngine.setTrainingIntensity(d.summary.id, chosen)
                            renderCurrentTab()
                            announceAction("Đã đặt cường độ ${chosen.labelVi} cho ${d.summary.displayName}.")
                        }
                        .setNegativeButton(getString(R.string.cancel), null)
                        .show()
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
}
