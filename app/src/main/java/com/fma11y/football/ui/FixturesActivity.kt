package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CalendarDataRepository
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.LeagueEngine
import com.fma11y.football.data.MatchHistoryStore
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.LeagueFixture
import com.fma11y.football.model.LeagueRulesSummary
import com.fma11y.football.model.LeagueSeasonState
import com.fma11y.football.model.LeagueTableMode
import java.util.Locale

class FixturesActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_DIVISION_ID = "extra_division_id"
        const val EXTRA_CLUB_ID = "extra_club_id"
        const val EXTRA_SEASON_YEAR = "extra_season_year"
        const val EXTRA_CURRENT_EPOCH_DAY = "extra_current_epoch_day"
    }

    private lateinit var leagueEngine: LeagueEngine
    private var careerId: String = ""
    private var clubId: Int = -1
    private var divisionId: String = ""
    private var activeSquadTier: String = CareerWorldDb.TIER_FIRST
    private var seasonYear: Int = 2026
    private var currentEpochDay: Int = 0

    private lateinit var seasonState: LeagueSeasonState
    private lateinit var rulesSummary: LeagueRulesSummary

    private lateinit var headingView: TextView
    private lateinit var snapshotCard: TextView
    private lateinit var filterButton: Button
    private lateinit var tierFirstBtn: Button
    private lateinit var tierU21Btn: Button
    private lateinit var tierU18Btn: Button
    private lateinit var listContainer: LinearLayout

    private var activeFilter = 0
    private val filterLabels = arrayOf(
        "Tất cả mùa giải",
        "Trận sắp tới",
        "Kết quả đã đấu",
        "Chỉ sân nhà",
        "Chỉ sân khách"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        if (careerId.isNotBlank()) CareerWorldDb.setActiveCareer(this, careerId)
        clubId = intent.getIntExtra(EXTRA_CLUB_ID, -1)
        seasonYear = intent.getIntExtra(EXTRA_SEASON_YEAR, 2026)
        currentEpochDay = intent.getIntExtra(EXTRA_CURRENT_EPOCH_DAY, 0)
        val reqDiv = intent.getStringExtra(EXTRA_DIVISION_ID).orEmpty()
        divisionId = reqDiv.ifBlank {
            WorldCatalog.clubById("c_$clubId")?.divisionId
                ?: WorldCatalog.divisions.firstOrNull()?.id.orEmpty()
        }

        leagueEngine = LeagueEngine(this, careerId)
        reloadData()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@FixturesActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        headingView = TalkBackHelpers.makeHeading(this, "Lịch thi đấu — ${WorldCatalog.clubNameByIntId(clubId)}")
        root.addView(headingView)

        val tierRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    TalkBackHelpers.dp(this@FixturesActivity, 8),
                    0,
                    TalkBackHelpers.dp(this@FixturesActivity, 8),
                    TalkBackHelpers.dp(this@FixturesActivity, 4)
                )
            }
        }
        tierFirstBtn = TalkBackHelpers.makeActionButton(this, "Đội chính", R.color.bg_surface) {
            switchFixturesTier(CareerWorldDb.TIER_FIRST, "Đội chính")
        }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(4, 4, 4, 4) } }
        tierU21Btn = TalkBackHelpers.makeActionButton(this, "Đội U21", R.color.bg_surface) {
            switchFixturesTier(CareerWorldDb.TIER_U21, "Đội U21")
        }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(4, 4, 4, 4) } }
        tierU18Btn = TalkBackHelpers.makeActionButton(this, "Đội U18", R.color.bg_surface) {
            switchFixturesTier(CareerWorldDb.TIER_U18, "Đội U18")
        }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(4, 4, 4, 4) } }
        tierRow.addView(tierFirstBtn)
        tierRow.addView(tierU21Btn)
        tierRow.addView(tierU18Btn)
        root.addView(tierRow)
        refreshTierButtons()

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        snapshotCard = TalkBackHelpers.makeInfoCard(this, "Lịch 14 ngày tới", "")
        body.addView(snapshotCard)

        filterButton = TalkBackHelpers.makeValueRow(this, "Bộ lọc lịch thi đấu", filterLabels[activeFilter]) {
            AlertDialog.Builder(this)
                .setTitle("Chọn bộ lọc lịch thi đấu")
                .setSingleChoiceItems(filterLabels, activeFilter) { d, which ->
                    activeFilter = which
                    renderList()
                    TalkBackHelpers.announce(filterButton, "Đang lọc: ${filterLabels[activeFilter]}")
                    d.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
        body.addView(filterButton)

        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listContainer)

        scroll.addView(body)
        root.addView(scroll)

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                finish()
            }
        )

        setContentView(root)
        renderList()
    }

    override fun onResume() {
        super.onResume()
        reloadData()
        renderList()
    }

    private fun switchFixturesTier(tier: String, labelVi: String) {
        if (activeSquadTier == tier) return
        activeSquadTier = tier
        reloadData()
        refreshTierButtons()
        renderList()
        TalkBackHelpers.announce(headingView, "Đã chuyển sang lịch thi đấu $labelVi")
    }

    private fun refreshTierButtons() {
        val active = ContextCompat.getColor(this, R.color.bg_button_primary)
        val idle = ContextCompat.getColor(this, R.color.bg_surface)
        tierFirstBtn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_FIRST) active else idle)
        tierU21Btn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_U21) active else idle)
        tierU18Btn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_U18) active else idle)
    }

    private fun reloadData() {
        seasonState = leagueEngine.loadOrCreateDivision(divisionId, seasonYear, activeSquadTier)
        if (currentEpochDay > 0 && activeSquadTier != CareerWorldDb.TIER_FIRST) {
            leagueEngine.simulatePastFixtures(seasonState, -1, currentEpochDay)
        }
        val divInfo = WorldCatalog.divisionById(divisionId)
        rulesSummary = CalendarDataRepository.getLeagueRules(
            this,
            divisionId,
            seasonState.divisionName,
            divInfo?.tier ?: 1,
            seasonState.clubIds.size
        )
    }

    private fun renderList() {
        val myFixtures = seasonState.fixtures
            .filter { it.homeClubId == clubId || it.awayClubId == clubId }
            .sortedBy { it.epochDay }

        val upcoming = myFixtures.filter { !it.played }
        val baseDay = if (currentEpochDay > 0) currentEpochDay else (upcoming.firstOrNull()?.epochDay ?: 0)
        val next14 = upcoming.filter { it.epochDay <= baseDay + 14 }.take(4)

        val snapText = if (next14.isEmpty()) {
            val next = upcoming.firstOrNull()
            if (next != null) {
                val daysAway = (next.epochDay - baseDay).coerceAtLeast(0)
                val isH = next.homeClubId == clubId
                val opp = if (isH) next.awayName else next.homeName
                "Không có trận trong 14 ngày tới. Trận gần nhất sau $daysAway ngày: Vòng ${next.round} gặp $opp (${if (isH) "Sân nhà" else "Sân khách"}, ${next.dateLabelVi})."
            } else {
                "Bạn đã hoàn thành toàn bộ ${myFixtures.size} trận của mùa giải."
            }
        } else {
            val lines = mutableListOf<String>()
            var prevDay = baseDay
            next14.forEachIndexed { idx, fx ->
                val isH = fx.homeClubId == clubId
                val opp = if (isH) fx.awayName else fx.homeName
                val venue = if (isH) "Sân nhà" else "Sân khách"
                val gap = (fx.epochDay - prevDay).coerceAtLeast(0)
                val gapText = if (idx == 0) "còn $gap ngày" else "nghỉ $gap ngày"
                lines.add("• Vòng ${fx.round} (${fx.dateLabelVi}, $gapText): gặp $opp ($venue)")
                prevDay = fx.epochDay
            }
            lines.joinToString("\n")
        }
        snapshotCard.text = "Lịch 14 ngày tới\n$snapText"
        snapshotCard.contentDescription = "Lịch 14 ngày tới. $snapText"

        val filtered = when (activeFilter) {
            1 -> myFixtures.filter { !it.played }
            2 -> myFixtures.filter { it.played }.reversed()
            3 -> myFixtures.filter { it.homeClubId == clubId }
            4 -> myFixtures.filter { it.awayClubId == clubId }
            else -> myFixtures
        }

        TalkBackHelpers.updateValueRow(filterButton, "Bộ lọc lịch thi đấu", "${filterLabels[activeFilter]} (${filtered.size} trận)")
        listContainer.removeAllViews()

        if (filtered.isEmpty()) {
            listContainer.addView(TalkBackHelpers.makeInfoCard(this, "Không có trận đấu", "Không có trận nào phù hợp với bộ lọc này."))
            return
        }

        val nextId = upcoming.firstOrNull()?.id
        filtered.forEach { fx ->
            val isH = fx.homeClubId == clubId
            val opp = if (isH) fx.awayName else fx.homeName
            val venue = if (isH) "Sân nhà" else "Sân khách"
            val resultStr = if (fx.played) {
                val myG = if (isH) fx.homeGoals else fx.awayGoals
                val opG = if (isH) fx.awayGoals else fx.homeGoals
                val tag = when {
                    myG > opG -> "Thắng"
                    myG < opG -> "Thua"
                    else -> "Hòa"
                }
                "$tag ${fx.homeGoals}-${fx.awayGoals}"
            } else if (fx.id == nextId) {
                "TRẬN KẾ TIẾP"
            } else {
                "Chưa đấu"
            }
            val rowText = "Vòng ${fx.round} • ${fx.dateLabelVi}\n$venue vs $opp — $resultStr"
            val bg = if (fx.id == nextId) R.color.bg_button_primary else R.color.bg_surface
            val btn = TalkBackHelpers.makeActionButton(this, rowText, bg) {
                openFixtureDetailDialog(fx, fx.id == nextId)
            }
            btn.contentDescription = "Vòng ${fx.round}, ${fx.dateLabelVi}. $venue gặp $opp. Trạng thái $resultStr."
            listContainer.addView(btn)
        }
    }

    private fun openFixtureDetailDialog(fx: LeagueFixture, isNextMatch: Boolean) {
        if (fx.played) {
            val saved = MatchHistoryStore(this, careerId).loadAll().firstOrNull { it.matchId == fx.matchId }
            val msg = if (saved != null) {
                "${saved.homeName} ${saved.homeGoals} - ${saved.awayGoals} ${saved.awayName}\n" +
                    "Sân: ${saved.stadiumName} (Khán giả: ${saved.attendance})\n" +
                    "Trọng tài: ${saved.refereeName} • Thời tiết: ${saved.weatherVi}\n\n" +
                    "${saved.statsSummary}\n\n${saved.timelineSummary}"
            } else {
                val sb = StringBuilder()
                sb.append("Vòng ${fx.round} • ${fx.dateLabelVi}\n")
                sb.append("${fx.homeName} ${fx.homeGoals} - ${fx.awayGoals} ${fx.awayName}\n")
                sb.append(String.format(Locale.US, "xG: %.2f - %.2f\n", fx.homeXg, fx.awayXg))
                if (fx.scorersHome.isNotEmpty()) sb.append("\nGhi bàn (${fx.homeName}): ${fx.scorersHome.joinToString(", ")}")
                if (fx.scorersAway.isNotEmpty()) sb.append("\nGhi bàn (${fx.awayName}): ${fx.scorersAway.joinToString(", ")}")
                sb.toString()
            }
            AlertDialog.Builder(this)
                .setTitle("Biên bản Vòng ${fx.round}")
                .setMessage(msg)
                .setPositiveButton("Xem lại trận đấu (Replay TTS)") { _, _ ->
                    val seed = if (fx.matchSeed != 0L) fx.matchSeed else ((fx.id.hashCode().toLong() * 7919L + fx.epochDay.toLong()) and 0x7FFF_FFFF_FFFF_FFFFL)
                    val intent = Intent(this, LiveMatchActivity::class.java).apply {
                        putExtra(LiveMatchActivity.EXTRA_CAREER_ID, careerId)
                        putExtra(LiveMatchActivity.EXTRA_FIXTURE_ID, fx.id)
                        putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, fx.homeClubId)
                        putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, fx.homeName)
                        putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, fx.awayClubId)
                        putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, fx.awayName)
                        putExtra(LiveMatchActivity.EXTRA_SQUAD_TIER, activeSquadTier)
                        putExtra(LiveMatchActivity.EXTRA_FIXED_SEED, seed)
                        putExtra(LiveMatchActivity.EXTRA_KNOCKOUT, false)
                        putExtra(LiveMatchActivity.EXTRA_REPLAY_MODE, true)
                    }
                    startActivity(intent)
                }
                .setNegativeButton(getString(R.string.ng_close), null)
                .show()
            return
        }

        val standings = leagueEngine.computeStandings(seasonState, rulesSummary, LeagueTableMode.OVERALL)
        val myRow = standings.firstOrNull { it.clubId == clubId }
        val oppId = if (fx.homeClubId == clubId) fx.awayClubId else fx.homeClubId
        val oppName = if (fx.homeClubId == clubId) fx.awayName else fx.homeName
        val oppRow = standings.firstOrNull { it.clubId == oppId }
        val oppStar = PlayerDatabase.getSquadForClubByTier(this, oppId, activeSquadTier).maxByOrNull { it.ca }

        val myForm = myRow?.form?.joinToString("-")?.ifBlank { "Chưa đấu" } ?: "Chưa đấu"
        val oppForm = oppRow?.form?.joinToString("-")?.ifBlank { "Chưa đấu" } ?: "Chưa đấu"
        val msg = "Vòng ${fx.round} • ${fx.dateLabelVi}\n" +
            "${fx.homeName} (Sân nhà) vs ${fx.awayName} (Sân khách)\n\n" +
            "Vị trí hiện tại:\n" +
            "• Đội bạn: Hạng ${myRow?.position ?: "-"} (${myRow?.pts ?: 0} điểm, Phong độ: $myForm)\n" +
            "• $oppName: Hạng ${oppRow?.position ?: "-"} (${oppRow?.pts ?: 0} điểm, Phong độ: $oppForm)\n\n" +
            "Ngôi sao nguy hiểm nhất của $oppName: ${oppStar?.displayName ?: "Đang cập nhật"} (${oppStar?.positionLabelVi ?: ""})"

        val builder = AlertDialog.Builder(this)
            .setTitle("Nhận định trước trận — Vòng ${fx.round}")
            .setMessage(msg)
            .setNegativeButton(getString(R.string.ng_close), null)

        if (isNextMatch) {
            builder.setPositiveButton("Vào trận đấu ngay") { _, _ ->
                val intent = Intent(this, LiveMatchActivity::class.java).apply {
                    putExtra(LiveMatchActivity.EXTRA_CAREER_ID, careerId)
                    putExtra(LiveMatchActivity.EXTRA_USER_CLUB_ID, clubId)
                    putExtra(LiveMatchActivity.EXTRA_FIXTURE_ID, fx.id)
                    putExtra(LiveMatchActivity.EXTRA_FIXED_SEED, fx.matchSeed)
                    putExtra(LiveMatchActivity.EXTRA_SQUAD_TIER, activeSquadTier)
                    putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, fx.homeClubId)
                    putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, fx.homeName)
                    putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, fx.awayClubId)
                    putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, fx.awayName)
                }
                startActivity(intent)
            }
        }
        builder.show()
    }
}
