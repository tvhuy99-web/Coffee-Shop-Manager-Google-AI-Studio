package com.fma11y.football.ui

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.FinanceEngine
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.SeasonHistoryRecord

class SeasonSummaryActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
    }

    private lateinit var headingView: TextView
    private lateinit var contentContainer: LinearLayout
    private lateinit var settingsStore: SettingsStore

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Tổng kết mùa gần nhất", "Sổ vàng lịch sử")
    private var activeTabIndex = 0

    private var careerId: String = ""
    private var userClubId: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(this, careerId)
        }
        settingsStore = SettingsStore(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@SeasonSummaryActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val clubName = if (userClubId > 0) WorldCatalog.clubNameByIntId(userClubId) else "Câu lạc bộ"
        headingView = TalkBackHelpers.makeHeading(this, "Lịch sử & Giải thưởng các mùa — $clubName")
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
        selectTab(0, announceSwitch = false)
    }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@SeasonSummaryActivity, R.color.bg_surface))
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
                setTextColor(ContextCompat.getColor(this@SeasonSummaryActivity, R.color.text_primary))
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
        val history = CareerWorldDb.loadSeasonHistoryList()
        if (history.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chưa có mùa giải hoàn tất",
                    "Mùa giải hiện tại đang diễn ra. Vào ngày 15/06 hàng năm, hệ thống sẽ tự động tổng kết chức vô địch, Vua phá lưới, Cầu thủ xuất sắc nhất, thăng/xuống hạng và tiền thưởng tại đây."
                )
            )
            return
        }
        when (activeTabIndex) {
            0 -> renderLatestSeason(history.first())
            else -> renderAllSeasons(history)
        }
    }

    private fun renderLatestSeason(rec: SeasonHistoryRecord) {
        val cur = settingsStore.loadGameplay().currency
        val overview = buildString {
            append("Giải đấu: ${rec.divisionName}\n")
            append("Nhà vô địch: ${rec.championName}\n")
            append("Thành tích CLB của bạn: Hạng ${rec.userRank} (${rec.userPts} điểm)\n")
            append("Tiền thưởng thứ hạng: ${FinanceEngine.formatMoneyLong(rec.prizeMoneyGbp, cur)}")
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tổng quan mùa ${rec.seasonLabel()}", overview))

        val awards = buildString {
            append("• Vua phá lưới: ${rec.topScorerName} (${rec.topScorerGoals} bàn)\n")
            append("• Cầu thủ xuất sắc nhất mùa: ${rec.potyName}\n")
            append("• Cầu thủ trẻ xuất sắc nhất (≤21 tuổi): ${rec.ypotyName}")
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Giải thưởng cá nhân", awards))

        val movement = buildString {
            val prom = if (rec.promotedNames.isEmpty()) "Không có" else rec.promotedNames.joinToString(", ")
            val rel = if (rec.relegatedNames.isEmpty()) "Không có" else rec.relegatedNames.joinToString(", ")
            append("• Đội thăng hạng: $prom\n")
            append("• Đội xuống hạng: $rel\n")
            append("• Nhân sự chốt ngày 30/06: ${rec.retiredCount} cầu thủ giải nghệ • ${rec.expiredCount} cầu thủ hết hạn hợp đồng")
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Thăng hạng, Xuống hạng & Chốt nhân sự", movement))
    }

    private fun renderAllSeasons(history: List<SeasonHistoryRecord>) {
        val cur = settingsStore.loadGameplay().currency
        val titlesWon = history.count { it.championClubId == userClubId && userClubId > 0 }
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Thống kê sự nghiệp HLV",
                "Tổng số mùa đã hoàn tất: ${history.size}\nSố chức vô địch giải VĐQG cùng CLB: $titlesWon"
            )
        )
        for (rec in history) {
            val body = buildString {
                append("Giải đấu: ${rec.divisionName}\n")
                append("Vô địch: ${rec.championName}\n")
                append("Thứ hạng của bạn: Hạng ${rec.userRank} (${rec.userPts} điểm)\n")
                append("Vua phá lưới: ${rec.topScorerName} (${rec.topScorerGoals} bàn)\n")
                append("Cầu thủ xuất sắc nhất: ${rec.potyName}\n")
                append("Tiền thưởng: ${FinanceEngine.formatMoneyLong(rec.prizeMoneyGbp, cur)}")
            }
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Mùa giải ${rec.seasonLabel()}", body))
        }
    }
}
