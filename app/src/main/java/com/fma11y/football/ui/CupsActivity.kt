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
import com.fma11y.football.data.AttendedFixtureRecord
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.CupEngine
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.ContinentalCompRule
import com.fma11y.football.model.CupCompetitionState
import com.fma11y.football.model.CupMatch
import java.util.Locale

class CupsActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
        const val EXTRA_NATION_CODE = "extra_nation_code"
        const val EXTRA_SEASON_YEAR = "extra_season_year"
        const val EXTRA_CURRENT_EPOCH_DAY = "extra_current_epoch_day"
    }

    private lateinit var cupEngine: CupEngine
    private var careerId: String = ""
    private var userClubId: Int = -1
    private var nationCode: String = "ENG"
    private var seasonYear: Int = 2026
    private var currentEpochDay: Int = 0

    private var isContinentalMode: Boolean = false
    private var activeSquadTier: String = CareerWorldDb.TIER_FIRST
    private var activeContinentalRuleId: String = "uefa_ucl"
    private var continentalRules: List<ContinentalCompRule> = emptyList()
    private lateinit var cupState: CupCompetitionState

    private lateinit var headingView: TextView
    private lateinit var domModeBtn: Button
    private lateinit var contModeBtn: Button
    private lateinit var tierFirstBtn: Button
    private lateinit var tierU21Btn: Button
    private lateinit var tierU18Btn: Button
    private lateinit var compPickerBtn: Button
    private lateinit var contentContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(this, careerId)
        }
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        nationCode = (intent.getStringExtra(EXTRA_NATION_CODE) ?: "ENG").uppercase(Locale.US)
        seasonYear = intent.getIntExtra(EXTRA_SEASON_YEAR, 2026)
        currentEpochDay = intent.getIntExtra(EXTRA_CURRENT_EPOCH_DAY, 0)

        cupEngine = CupEngine(this, careerId)
        continentalRules = CupEngine.loadContinentalRules(this)
        val userNation = WorldCatalog.nationByCode(nationCode)
        val defaultConfed = CupEngine.confedForNationRegion(userNation.regionVi)
        activeContinentalRuleId = continentalRules.firstOrNull {
            it.confed.equals(defaultConfed, ignoreCase = true) && it.tier == 1
        }?.id ?: continentalRules.firstOrNull()?.id ?: "uefa_ucl"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@CupsActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        headingView = TalkBackHelpers.makeHeading(this, "Cúp Quốc gia & Cúp Châu lục")
        root.addView(headingView)

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    TalkBackHelpers.dp(this@CupsActivity, 8),
                    0,
                    TalkBackHelpers.dp(this@CupsActivity, 8),
                    TalkBackHelpers.dp(this@CupsActivity, 2)
                )
            }
        }
        domModeBtn = TalkBackHelpers.makeActionButton(this, "Cúp Quốc gia", R.color.bg_surface) {
            if (isContinentalMode) {
                isContinentalMode = false
                reloadAndRender("Đã chuyển sang Cúp Quốc gia")
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        contModeBtn = TalkBackHelpers.makeActionButton(this, "Cúp Châu lục", R.color.bg_surface) {
            if (!isContinentalMode) {
                isContinentalMode = true
                reloadAndRender("Đã chuyển sang Cúp Châu lục")
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        modeRow.addView(domModeBtn)
        modeRow.addView(contModeBtn)
        root.addView(modeRow)

        val tierRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    TalkBackHelpers.dp(this@CupsActivity, 8),
                    0,
                    TalkBackHelpers.dp(this@CupsActivity, 8),
                    TalkBackHelpers.dp(this@CupsActivity, 4)
                )
            }
        }
        tierFirstBtn = TalkBackHelpers.makeActionButton(this, "Đội chính", R.color.bg_surface) {
            if (activeSquadTier != CareerWorldDb.TIER_FIRST) {
                activeSquadTier = CareerWorldDb.TIER_FIRST
                reloadAndRender("Đã chuyển sang cấp Đội chính")
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        tierU21Btn = TalkBackHelpers.makeActionButton(this, "Đội U21", R.color.bg_surface) {
            if (activeSquadTier != CareerWorldDb.TIER_U21) {
                activeSquadTier = CareerWorldDb.TIER_U21
                reloadAndRender("Đã chuyển sang cấp Đội U21")
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        tierU18Btn = TalkBackHelpers.makeActionButton(this, "Đội U18", R.color.bg_surface) {
            if (activeSquadTier != CareerWorldDb.TIER_U18) {
                activeSquadTier = CareerWorldDb.TIER_U18
                reloadAndRender("Đã chuyển sang cấp Đội U18")
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        tierRow.addView(tierFirstBtn)
        tierRow.addView(tierU21Btn)
        tierRow.addView(tierU18Btn)
        root.addView(tierRow)

        compPickerBtn = TalkBackHelpers.makeValueRow(this, "Giải Cúp đang xem", "") {
            showCompetitionPickerDialog()
        }
        root.addView(compPickerBtn)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                finish()
            }
        )

        setContentView(root)
        reloadAndRender(null)
    }

    private fun showCompetitionPickerDialog() {
        if (isContinentalMode) {
            if (continentalRules.isEmpty()) return
            val labels = continentalRules.map { "${it.nameVi} (${it.confed})" }.toTypedArray()
            val idx = continentalRules.indexOfFirst { it.id == activeContinentalRuleId }.coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("Chọn Cúp Châu lục")
                .setSingleChoiceItems(labels, idx) { d, which ->
                    activeContinentalRuleId = continentalRules[which].id
                    d.dismiss()
                    reloadAndRender("Đang xem ${continentalRules[which].nameVi}")
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        } else {
            val nations = WorldCatalog.nations.filter { WorldCatalog.divisionsForNation(it.code, includeExtra = true).isNotEmpty() }
            val labels = nations.map { "Cúp Quốc gia ${it.nameVi}" }.toTypedArray()
            val idx = nations.indexOfFirst { it.code.equals(nationCode, ignoreCase = true) }.coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("Chọn Cúp Quốc gia")
                .setSingleChoiceItems(labels, idx) { d, which ->
                    nationCode = nations[which].code.uppercase(Locale.US)
                    d.dismiss()
                    reloadAndRender("Đang xem Cúp Quốc gia ${nations[which].nameVi}")
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
    }

    private fun refreshSwitcherColors() {
        val active = ContextCompat.getColor(this, R.color.bg_button_primary)
        val idle = ContextCompat.getColor(this, R.color.bg_surface)
        domModeBtn.setBackgroundColor(if (!isContinentalMode) active else idle)
        contModeBtn.setBackgroundColor(if (isContinentalMode) active else idle)
        tierFirstBtn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_FIRST) active else idle)
        tierU21Btn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_U21) active else idle)
        tierU18Btn.setBackgroundColor(if (activeSquadTier == CareerWorldDb.TIER_U18) active else idle)
    }

    private fun reloadAndRender(announceMsg: String?) {
        cupState = if (isContinentalMode) {
            cupEngine.loadOrCreateContinentalCup(activeContinentalRuleId, seasonYear, activeSquadTier)
        } else {
            cupEngine.loadOrCreateDomesticCup(nationCode, seasonYear, activeSquadTier)
        }
        if (currentEpochDay > 0) {
            cupEngine.simulatePastCupMatches(cupState, currentEpochDay, CareerWorldDb.getAttendedFixtureIdsForDay(this, careerId, currentEpochDay))
        }
        refreshSwitcherColors()
        TalkBackHelpers.updateValueRow(compPickerBtn, "Giải Cúp đang xem", cupState.nameVi)
        renderContent()
        if (!announceMsg.isNullOrBlank()) {
            TalkBackHelpers.announce(headingView, "$announceMsg. ${cupState.nameVi}.")
        }
    }

    private fun renderContent() {
        contentContainer.removeAllViews()

        val prizeStr = String.format(Locale.US, "%,d", cupState.prizeChampionGbp)
        val champLine = if (cupState.championName.isNotBlank()) {
            "\nNhà vô địch mùa $seasonYear/${seasonYear + 1}: ${cupState.championName}"
        } else {
            val latestRound = cupState.matches.maxByOrNull { it.roundIndex }?.roundNameVi ?: "Chưa khởi tranh"
            "\nVòng hiện tại: $latestRound"
        }
        val myInCup = cupState.participantIds.contains(userClubId)
        val myLine = if (myInCup) "\nĐội của bạn có tham dự giải Cúp này." else ""
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                cupState.nameVi,
                "${cupState.formatSummaryVi}\nTiền thưởng vô địch: £$prizeStr$champLine$myLine"
            )
        )

        if (cupState.championName.isBlank()) {
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, "Mô phỏng nhanh vòng Cúp hiện tại", R.color.bg_button_primary) {
                    val simCount = cupEngine.simulateNextRound(cupState)
                    renderContent()
                    TalkBackHelpers.announce(headingView, "Đã mô phỏng $simCount trận đấu vòng Cúp.")
                }
            )
        }

        val grouped = cupState.matches.groupBy { it.roundIndex }.toSortedMap(compareByDescending { it })
        if (grouped.isEmpty()) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(this, "Chưa có lịch thi đấu", "Không đủ đội bóng trong khu vực để bốc thăm giải Cúp này.")
            )
            return
        }

        grouped.forEach { (_, matches) ->
            val roundName = matches.firstOrNull()?.roundNameVi ?: "Vòng đấu"
            val dateLabel = matches.firstOrNull()?.dateLabelVi ?: ""
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(this, "$roundName ($dateLabel)", "${matches.size} cặp đấu")
            )
            matches.forEach { m ->
                val isMine = m.homeClubId == userClubId || m.awayClubId == userClubId
                val scorePart = formatCupScore(m)
                val text = "${m.homeName} $scorePart ${m.awayName}"
                val bg = if (isMine) R.color.bg_button_primary else R.color.bg_surface
                val btn = TalkBackHelpers.makeActionButton(this, text, bg) {
                    showCupMatchDetailDialog(m)
                }
                btn.contentDescription = "$roundName, ${m.dateLabelVi}. ${m.homeName} $scorePart ${m.awayName}."
                contentContainer.addView(btn)
            }
        }
    }

    private fun formatCupScore(m: CupMatch): String {
        if (!m.played) return "vs (Chưa đấu)"
        return if (m.decidedOnPenalties) {
            "${m.homeGoals} - ${m.awayGoals} (Pen ${m.penHome}-${m.penAway})"
        } else {
            "${m.homeGoals} - ${m.awayGoals}"
        }
    }

    private fun showCupMatchDetailDialog(m: CupMatch) {
        val sb = StringBuilder()
        sb.append("${cupState.nameVi}\n")
        sb.append("${m.roundNameVi} • ${m.dateLabelVi}\n")
        sb.append("${m.homeName} ${formatCupScore(m)} ${m.awayName}\n")
        if (m.played) {
            val winnerName = if (m.winnerClubId == m.homeClubId) m.homeName else m.awayName
            sb.append("Đội đi tiếp: $winnerName\n")
            if (m.scorersHome.isNotEmpty()) sb.append("\nGhi bàn (${m.homeName}): ${m.scorersHome.joinToString(", ")}")
            if (m.scorersAway.isNotEmpty()) sb.append("\nGhi bàn (${m.awayName}): ${m.scorersAway.joinToString(", ")}")
            sb.append("\n\nMã hạt giống mô phỏng (Replay Seed): ${m.matchSeed}")
        } else {
            sb.append("\nTrận đấu chưa diễn ra.")
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Chi tiết trận Cúp")
            .setMessage(sb.toString())
            .setNegativeButton(getString(R.string.ng_close), null)
        if (m.played) {
            dlg.setPositiveButton("Xem lại trận đấu (Replay TTS)") { _, _ ->
                val seed = if (m.matchSeed != 0L) m.matchSeed else ((m.id.hashCode().toLong() * 7919L + m.epochDay.toLong()) and 0x7FFF_FFFF_FFFF_FFFFL)
                val intent = Intent(this, LiveMatchActivity::class.java).apply {
                    putExtra(LiveMatchActivity.EXTRA_CAREER_ID, careerId)
                    putExtra(LiveMatchActivity.EXTRA_FIXTURE_ID, m.id)
                    putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_ID, m.homeClubId)
                    putExtra(LiveMatchActivity.EXTRA_HOME_CLUB_NAME, m.homeName)
                    putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_ID, m.awayClubId)
                    putExtra(LiveMatchActivity.EXTRA_AWAY_CLUB_NAME, m.awayName)
                    putExtra(LiveMatchActivity.EXTRA_SQUAD_TIER, activeSquadTier)
                    putExtra(LiveMatchActivity.EXTRA_FIXED_SEED, seed)
                    putExtra(LiveMatchActivity.EXTRA_KNOCKOUT, true)
                    putExtra(LiveMatchActivity.EXTRA_REPLAY_MODE, true)
                }
                startActivity(intent)
            }
        } else if (careerId.isNotBlank()) {
            val alreadyAttended = CareerWorldDb.isFixtureAttended(this, careerId, m.id)
            val attendLabel = if (alreadyAttended) "Hủy đăng ký dự khán" else "Dự khán trực tiếp trận này"
            val compType = if (isContinentalMode) "CONTINENTAL_CUP" else "DOMESTIC_CUP"
            val compId = if (isContinentalMode) activeContinentalRuleId else nationCode
            dlg.setPositiveButton(attendLabel) { _, _ ->
                if (alreadyAttended) {
                    CareerWorldDb.removeAttendedFixture(this, careerId, m.id)
                    TalkBackHelpers.announce(headingView, "Đã hủy dự khán trận ${m.homeName} gặp ${m.awayName}.")
                } else {
                    val seed = if (m.matchSeed != 0L) m.matchSeed else ((m.id.hashCode().toLong() * 7919L + m.epochDay.toLong()) and 0x7FFF_FFFF_FFFF_FFFFL)
                    CareerWorldDb.setAttendedFixture(
                        this,
                        careerId,
                        AttendedFixtureRecord(
                            fixtureId = m.id,
                            competitionType = compType,
                            competitionId = compId,
                            squadTier = activeSquadTier,
                            epochDay = m.epochDay,
                            homeClubId = m.homeClubId,
                            awayClubId = m.awayClubId,
                            homeName = m.homeName,
                            awayName = m.awayName,
                            competitionLabel = "${cupState.nameVi} - ${m.roundNameVi}",
                            knockout = true,
                            matchSeed = seed
                        )
                    )
                    TalkBackHelpers.announce(headingView, "Đã đăng ký dự khán trực tiếp trận ${m.homeName} gặp ${m.awayName} vào ${m.dateLabelVi}.")
                }
            }
        }
        dlg.show()
    }
}
