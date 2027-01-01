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
import com.fma11y.football.data.CalendarDataRepository
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.TransferAiEngine
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.TransferMarketState
import com.fma11y.football.model.TransferOffer
import com.fma11y.football.model.TransferOfferStatus
import kotlin.math.roundToInt

class TransferCenterActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_MONTH = "extra_month"
        const val EXTRA_DAY = "extra_day"
        const val EXTRA_EPOCH_DAY = "extra_epoch_day"
    }

    private lateinit var engine: TransferAiEngine
    private lateinit var settingsStore: SettingsStore
    private lateinit var summaryCardContainer: LinearLayout
    private lateinit var contentContainer: LinearLayout
    private val tabButtons = mutableListOf<Button>()

    private var careerId: String = ""
    private var userClubId: Int = -1
    private var currentYear: Int = 2026
    private var currentMonth: Int = 8
    private var currentDay: Int = 1
    private var currentEpochDay: Int = 0
    private var activeTabIndex: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        currentMonth = intent.getIntExtra(EXTRA_MONTH, 8)
        currentDay = intent.getIntExtra(EXTRA_DAY, 1)
        currentEpochDay = intent.getIntExtra(EXTRA_EPOCH_DAY, 0)

        engine = TransferAiEngine(this, careerId)
        settingsStore = SettingsStore(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@TransferCenterActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.addView(TalkBackHelpers.makeHeading(this, getString(R.string.game_transfer_center)))

        summaryCardContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(summaryCardContainer)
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

    override fun onResume() {
        super.onResume()
        renderAll()
    }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@TransferCenterActivity, R.color.bg_surface))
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
        val labels = listOf("Đề nghị đến", "Đang đàm phán", "Gợi ý AI & Bosman", "Lịch sử")
        tabButtons.clear()
        labels.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                gravity = Gravity.CENTER
                textSize = 14f
                minHeight = TalkBackHelpers.dp(this@TransferCenterActivity, 48)
                val px = TalkBackHelpers.dp(this@TransferCenterActivity, 14)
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
        activeTabIndex = index.coerceIn(0, 3)
        renderAll()
        if (announceSwitch) {
            val label = tabButtons.getOrNull(activeTabIndex)?.text?.toString() ?: ""
            TalkBackHelpers.announce(contentContainer, "Đang xem mục $label")
        }
    }

    private fun renderAll() {
        val state = engine.loadState(userClubId)
        val gp = settingsStore.loadGameplay()
        val incomingCount = state.offers.count {
            it.isIncomingToUser && (it.status == TransferOfferStatus.PENDING_CLUB || it.status == TransferOfferStatus.COUNTERED)
        }
        val outgoingCount = state.offers.count {
            !it.isIncomingToUser && it.status in setOf(
                TransferOfferStatus.PENDING_CLUB,
                TransferOfferStatus.COUNTERED,
                TransferOfferStatus.ACCEPTED_BY_CLUB
            )
        }

        val dynamicLabels = listOf(
            "Đề nghị đến ($incomingCount)",
            "Đang đàm phán ($outgoingCount)",
            "Gợi ý AI & Bosman",
            "Lịch sử (${state.history.size})"
        )
        tabButtons.forEachIndexed { idx, btn ->
            val selected = idx == activeTabIndex
            btn.text = dynamicLabels[idx]
            btn.isSelected = selected
            btn.setBackgroundColor(
                ContextCompat.getColor(
                    this,
                    if (selected) R.color.bg_button_primary else R.color.bg_button
                )
            )
            btn.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            ViewCompat.setStateDescription(btn, if (selected) "Đang chọn" else "Chưa chọn")
            btn.contentDescription = "Tab ${dynamicLabels[idx]}"
        }

        summaryCardContainer.removeAllViews()
        val budgetStr = PlayerFormatters.formatMoney(
            state.userBudgetGbp.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            gp.currency
        )
        val windowStr = engine.windowStatusLabelVi(currentMonth, currentDay)
        val gapReport = if (userClubId > 0) engine.analyzeSquadGaps(userClubId, currentYear) else null
        val summaryBody = buildString {
            append("Trạng thái thị trường: $windowStr\n")
            append("Ngân sách chuyển nhượng còn lại: $budgetStr")
            if (gapReport != null) {
                append("\nHồ sơ CLB: ${gapReport.archetype.labelVi}")
                append("\nPhân tích lỗ hổng đội hình: ${gapReport.summaryVi}")
            }
        }
        summaryCardContainer.addView(
            TalkBackHelpers.makeInfoCard(this, "Tổng quan thị trường & Đội hình", summaryBody)
        )

        contentContainer.removeAllViews()
        when (activeTabIndex) {
            0 -> renderIncomingTab(state)
            1 -> renderOutgoingTab(state)
            2 -> renderRecommendationsTab()
            3 -> renderHistoryTab(state)
        }
    }

    private fun renderIncomingTab(state: TransferMarketState) {
        val gp = settingsStore.loadGameplay()
        val list = state.offers.filter {
            it.isIncomingToUser && (it.status == TransferOfferStatus.PENDING_CLUB || it.status == TransferOfferStatus.COUNTERED)
        }
        if (list.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có đề nghị mua cầu thủ",
                    "Hiện chưa có câu lạc bộ nào gửi lời đề nghị mới cho cầu thủ của bạn. Khi sang ngày trong kỳ chuyển nhượng hoặc khi bạn chào bán cầu thủ, các đề nghị sẽ xuất hiện tại đây."
                )
            )
            return
        }
        for (offer in list) {
            val dealLabel = when {
                offer.isLoan -> "Hỏi mượn (trả ${offer.loanWagePct}% lương)"
                offer.isBosman -> "Đề nghị tự do Bosman (0)"
                else -> "Trả giá ${PlayerFormatters.formatMoney(offer.upfrontFeeGbp, gp.currency)}"
            }
            val title = "${offer.toClubName} → ${offer.playerName} (${offer.positionVi}, ${offer.age}t) • $dealLabel"
            val btn = TalkBackHelpers.makeActionButton(this, title, R.color.bg_surface) {
                showIncomingOfferDialog(state, offer)
            }
            btn.contentDescription = "$title. ${offer.lastResponseVi}"
            contentContainer.addView(btn)
        }
    }

    private fun showIncomingOfferDialog(state: TransferMarketState, offer: TransferOffer) {
        val gp = settingsStore.loadGameplay()
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions.add(
            (if (offer.isLoan) "Chấp nhận cho mượn" else "Chấp nhận bán cầu thủ") to {
                val dateLabel = CalendarDataRepository.epochDayToDateLabelVi(currentEpochDay)
                engine.completeTransfer(state, offer, userClubId, currentYear, currentEpochDay, dateLabel)
                renderAll()
                TalkBackHelpers.announce(
                    contentContainer,
                    "Đã hoàn tất thương vụ ${offer.playerName} chuyển tới ${offer.toClubName}."
                )
            }
        )
        if (!offer.isLoan && !offer.isBosman && offer.patienceLeft > 0) {
            val raisedFee = (offer.upfrontFeeGbp * 1.20).roundToInt().coerceAtLeast(offer.upfrontFeeGbp + 50_000)
            val raisedStr = PlayerFormatters.formatMoney(raisedFee, gp.currency)
            actions.add("Đòi tăng giá lên $raisedStr (+20%)" to {
                val detail = PlayerDatabase.getPlayerDetail(this, offer.playerId)
                val valInfo = detail?.let { engine.computeFairValuation(it.summary, currentYear, currentMonth) }
                offer.patienceLeft = (offer.patienceLeft - 1).coerceAtLeast(0)
                val maxWilling = valInfo?.let { (it.askingPriceGbp * 1.15).roundToInt() } ?: (offer.upfrontFeeGbp * 1.25).roundToInt()
                if (raisedFee <= maxWilling) {
                    offer.upfrontFeeGbp = raisedFee
                    offer.npvFeeGbp = raisedFee
                    offer.lastResponseVi = "${offer.toClubName} đồng ý nâng giá lên $raisedStr cho ${offer.playerName}."
                    engine.saveState(state)
                    renderAll()
                    TalkBackHelpers.announce(contentContainer, offer.lastResponseVi)
                } else {
                    offer.status = TransferOfferStatus.WITHDRAWN
                    offer.lastResponseVi = "${offer.toClubName} thấy mức $raisedStr quá cao và đã rút lui khỏi thương vụ."
                    engine.saveState(state)
                    renderAll()
                    TalkBackHelpers.announce(contentContainer, offer.lastResponseVi)
                }
            })
        }
        actions.add("Từ chối đề nghị" to {
            offer.status = TransferOfferStatus.REJECTED_BY_CLUB
            offer.lastResponseVi = "Bạn đã từ chối đề nghị từ ${offer.toClubName}."
            engine.saveState(state)
            renderAll()
            TalkBackHelpers.announce(contentContainer, "Đã từ chối đề nghị mua ${offer.playerName} từ ${offer.toClubName}.")
        })
        actions.add("Xem hồ sơ cầu thủ" to { openPlayerProfile(offer.playerId) })

        AlertDialog.Builder(this)
            .setTitle("${offer.toClubName} hỏi ${offer.playerName}")
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second.invoke() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun renderOutgoingTab(state: TransferMarketState) {
        val gp = settingsStore.loadGameplay()
        val list = state.offers.filter {
            !it.isIncomingToUser && it.status in setOf(
                TransferOfferStatus.PENDING_CLUB,
                TransferOfferStatus.COUNTERED,
                TransferOfferStatus.ACCEPTED_BY_CLUB
            )
        }
        if (list.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Không có thương vụ đang đàm phán",
                    "Bạn có thể mở tab Gợi ý AI & Bosman hoặc tìm kiếm cầu thủ để bắt đầu đàm phán mua, mượn hoặc ký miễn phí."
                )
            )
            return
        }
        for (offer in list) {
            val feeText = when {
                offer.isBosman -> "Miễn phí Bosman"
                offer.isLoan -> "Mượn (${offer.loanWagePct}% lương)"
                else -> PlayerFormatters.formatMoney(offer.upfrontFeeGbp + offer.installmentFeeGbp, gp.currency)
            }
            val title = "${offer.playerName} (${offer.fromClubName}) • $feeText\nTrạng thái: ${offer.status.labelVi}"
            val btn = TalkBackHelpers.makeActionButton(this, title, R.color.bg_surface) {
                showOutgoingOfferDialog(state, offer)
            }
            btn.contentDescription = "$title. ${offer.lastResponseVi}"
            contentContainer.addView(btn)
        }
    }

    private fun showOutgoingOfferDialog(state: TransferMarketState, offer: TransferOffer) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        when (offer.status) {
            TransferOfferStatus.ACCEPTED_BY_CLUB -> {
                actions.add("Bước 2: Đàm phán lương & hợp đồng với cầu thủ" to {
                    showContractNegotiationDialog(state, offer)
                })
            }
            TransferOfferStatus.COUNTERED -> {
                actions.add("Chấp nhận phản đề nghị của CLB & đàm phán cầu thủ" to {
                    offer.status = TransferOfferStatus.ACCEPTED_BY_CLUB
                    offer.lastResponseVi = "Hai CLB đã thống nhất mức phí. Tiến hành đàm phán với cầu thủ."
                    engine.saveState(state)
                    showContractNegotiationDialog(state, offer)
                })
            }
            else -> Unit
        }
        actions.add("Xem hồ sơ cầu thủ" to { openPlayerProfile(offer.playerId) })
        actions.add("Rút đề nghị" to {
            offer.status = TransferOfferStatus.WITHDRAWN
            offer.lastResponseVi = "Bạn đã rút khỏi thương vụ ${offer.playerName}."
            engine.saveState(state)
            renderAll()
            TalkBackHelpers.announce(contentContainer, "Đã rút đề nghị dành cho ${offer.playerName}.")
        })

        AlertDialog.Builder(this)
            .setTitle("${offer.playerName} — ${offer.status.labelVi}")
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second.invoke() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showContractNegotiationDialog(state: TransferMarketState, offer: TransferOffer) {
        val detail = PlayerDatabase.getPlayerDetail(this, offer.playerId)
        if (detail == null) {
            TalkBackHelpers.announce(contentContainer, "Không tải được dữ liệu cầu thủ.")
            return
        }
        val gp = settingsStore.loadGameplay()
        val expWage = engine.expectedWeeklyWage(detail.summary, userClubId)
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
            .setTitle("Bước 2: Chọn mức lương cho ${offer.playerName}")
            .setItems(wageLabels) { _, wIdx ->
                val chosenWage = wageChoices[wIdx]
                val roles = arrayOf("Ngôi sao chủ lực", "Đá chính", "Xoay tua", "Dự bị U21")
                AlertDialog.Builder(this)
                    .setTitle("Chọn vai trò cam kết cho ${offer.playerName}")
                    .setItems(roles) { _, rIdx ->
                        val chosenRole = roles[rIdx]
                        val yearsOptions = arrayOf("2 năm", "3 năm", "4 năm", "5 năm")
                        AlertDialog.Builder(this)
                            .setTitle("Chọn thời hạn hợp đồng")
                            .setItems(yearsOptions) { _, yIdx ->
                                val years = yIdx + 2
                                val (accepted, msg) = engine.evaluatePlayerContract(
                                    detail = detail,
                                    targetClubId = userClubId,
                                    offeredWage = chosenWage,
                                    contractYears = years,
                                    promisedRoleVi = chosenRole
                                )
                                offer.proposedWageWeekly = chosenWage
                                offer.proposedContractYears = years
                                offer.promisedRoleVi = chosenRole
                                offer.lastResponseVi = msg
                                if (accepted) {
                                    val dateLabel = CalendarDataRepository.epochDayToDateLabelVi(currentEpochDay)
                                    engine.completeTransfer(state, offer, userClubId, currentYear, currentEpochDay, dateLabel)
                                    renderAll()
                                    AlertDialog.Builder(this)
                                        .setTitle("Ký hợp đồng thành công!")
                                        .setMessage("$msg\n\n${offer.playerName} đã chính thức gia nhập đội hình của bạn.")
                                        .setPositiveButton(getString(R.string.confirm), null)
                                        .show()
                                    TalkBackHelpers.announce(contentContainer, "Ký hợp đồng thành công với ${offer.playerName}.")
                                } else {
                                    offer.status = TransferOfferStatus.FAILED_PLAYER
                                    engine.saveState(state)
                                    renderAll()
                                    AlertDialog.Builder(this)
                                        .setTitle("Cầu thủ từ chối hợp đồng")
                                        .setMessage(msg)
                                        .setPositiveButton(getString(R.string.confirm), null)
                                        .show()
                                    TalkBackHelpers.announce(contentContainer, msg)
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

    private fun renderRecommendationsTab() {
        val gp = settingsStore.loadGameplay()
        if (userClubId <= 0) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(this, "Chưa dẫn dắt CLB", "Bạn cần dẫn dắt một câu lạc bộ để nhận gợi ý tuyển trạch.")
            )
            return
        }
        val targets = engine.recommendTargetsForClub(userClubId, currentYear, currentMonth, 25)
        if (targets.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có gợi ý phù hợp",
                    "Không tìm thấy mục tiêu phù hợp với ngân sách hiện tại. Hãy thử tìm kiếm thủ công trong mục Tìm cầu thủ."
                )
            )
            return
        }
        for ((p, v) in targets) {
            val age = (currentYear - p.birthYear).coerceIn(15, 45)
            val clubName = if (p.clubId > 0) WorldCatalog.clubNameByIntId(p.clubId) else "Cầu thủ tự do"
            val priceTag = if (v.isBosmanEligible) {
                "[BOSMAN MIỄN PHÍ]"
            } else {
                "Giá ước tính: ${PlayerFormatters.formatMoney(v.fairFeeGbp, gp.currency)}"
            }
            val scoutText = if (gp.showScoutRating) " • CA ${p.ca}/PA ${p.pa}" else ""
            val label = "${p.displayName} (${p.positionLabelVi}, ${age}t$scoutText)\n$clubName • $priceTag • HĐ: ${v.contractEnd}"
            val btn = TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                openPlayerProfile(p.id)
            }
            btn.contentDescription = "$label. ${v.sellerReluctanceVi}"
            contentContainer.addView(btn)
        }
    }

    private fun renderHistoryTab(state: TransferMarketState) {
        val gp = settingsStore.loadGameplay()
        if (state.history.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có thương vụ hoàn tất",
                    "Các thương vụ chuyển nhượng của bạn và các câu lạc bộ AI trên thị trường sẽ được ghi nhận tại đây."
                )
            )
            return
        }
        for (rec in state.history.take(50)) {
            val feeTag = when {
                rec.isLoan -> "Cho mượn"
                rec.isBosman || rec.feeGbp <= 0 -> "Miễn phí (Tự do / Bosman)"
                else -> PlayerFormatters.formatMoney(rec.feeGbp, gp.currency)
            }
            val label = "${rec.dateLabelVi} • ${rec.playerName} (${rec.positionVi}, ${rec.age}t)\n${rec.fromClubName} → ${rec.toClubName} • $feeTag"
            val btn = TalkBackHelpers.makeActionButton(this, label, R.color.bg_surface) {
                openPlayerProfile(rec.playerId)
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
