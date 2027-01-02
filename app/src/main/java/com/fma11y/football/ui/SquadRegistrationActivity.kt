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
import com.fma11y.football.data.SquadRegistrationEngine
import com.fma11y.football.model.RegisteredPlayerRow

class SquadRegistrationActivity : BaseScreenActivity() {
    companion object {
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_CLUB_ID = "extra_club_id"
        const val EXTRA_YEAR = "extra_year"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }

    private var careerId: String = ""
    private var clubId: Int = -1
    private var currentYear: Int = 2026
    private var activeTab: Int = 0

    private lateinit var regEngine: SquadRegistrationEngine
    private lateinit var contentArea: LinearLayout
    private val tabButtons = mutableListOf<Button>()
    private val draftRegisteredIds = LinkedHashSet<Int>()
    private var draftInitialized = false

    override fun screenTitle(): String = "Đăng ký Đội hình & Số áo"

    override fun onCreate(savedInstanceState: Bundle?) {
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        clubId = intent.getIntExtra(EXTRA_CLUB_ID, -1)
        currentYear = intent.getIntExtra(EXTRA_YEAR, 2026)
        activeTab = intent.getIntExtra(EXTRA_INITIAL_TAB, 0).coerceIn(0, 2)
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(this, careerId)
        }
        regEngine = SquadRegistrationEngine(this, careerId)
        super.onCreate(savedInstanceState)
    }

    override fun buildContent(container: LinearLayout) {
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = TalkBackHelpers.dp(this@SquadRegistrationActivity, 10) }
        }
        val labels = listOf("Đăng ký giải", "Số áo (1-99)", "Luật & Ngoại binh")
        tabButtons.clear()
        labels.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = TalkBackHelpers.dp(this@SquadRegistrationActivity, 50)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = TalkBackHelpers.dp(this@SquadRegistrationActivity, 4)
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

    private fun ensureDraftLoaded() {
        if (draftInitialized || clubId <= 0) return
        draftInitialized = true
        val st = regEngine.loadState(currentYear)
        if (st.registeredPlayerIds.isNotEmpty()) {
            draftRegisteredIds.addAll(st.registeredPlayerIds)
        } else {
            draftRegisteredIds.addAll(regEngine.autoSelectValidRegistration(clubId, currentYear))
        }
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
                    "Hãy nhận dẫn dắt một CLB để đăng ký danh sách thi đấu và cấp số áo."
                )
            )
            return
        }

        ensureDraftLoaded()
        when (activeTab) {
            0 -> renderRegistrationTab()
            1 -> renderNumbersTab()
            else -> renderRulesAndForeignTab()
        }

        if (announce) {
            val names = listOf("Đăng ký giải VĐQG", "Cấp số áo 1 đến 99", "Quy tắc giải và Ngoại binh")
            TalkBackHelpers.announce(contentArea, "Đã chuyển sang mục ${names[activeTab]}")
        }
    }

    private fun renderRegistrationTab() {
        val rule = regEngine.getRuleForClub(clubId)
        val st = regEngine.loadState(currentYear)
        val check = regEngine.validateRegistration(clubId, currentYear, draftRegisteredIds)
        val rows = regEngine.buildRegistrationRows(clubId, currentYear)

        val maxSquadStr = if (rule.maxSquad > 0) "${check.registeredCount}/${rule.maxSquad}" else "${check.registeredCount} (Không giới hạn)"
        val foreignStr = if (rule.maxForeignSquad > 0) "${check.foreignCount}/${rule.maxForeignSquad}" else "${check.foreignCount} (Không giới hạn)"
        val hgStr = if (rule.minHomeGrown > 0) "${check.homeGrownCount}/${rule.minHomeGrown}" else "${check.homeGrownCount}"
        val statusText = if (st.submitted) "ĐÃ CHỐT DANH SÁCH" else "CHƯA CHỐT"
        val validText = if (check.valid) "Hợp lệ" else "Chưa hợp lệ:\n${check.errorsVi.joinToString("\n") { "• $it" }}"

        val summary = buildString {
            append("Giải đấu: ${rule.nationNameVi} (${rule.confed}) | Trạng thái: $statusText\n")
            append("• Cầu thủ đăng ký: $maxSquadStr | U21 miễn đăng ký: ${check.u21ExemptCount}\n")
            append("• Ngoại binh đăng ký: $foreignStr | Thủ môn đủ điều kiện: ${check.gkCount}\n")
            append("• Cầu thủ nội địa / Home-Grown: $hgStr\n")
            append("• Kiểm tra quy tắc: $validText")
        }
        contentArea.addView(TalkBackHelpers.makeInfoCard(this, "Tổng quan Đăng ký Thi đấu", summary))

        contentArea.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                "Tự động chọn hợp lệ",
                R.color.bg_button,
                {
                    draftRegisteredIds.clear()
                    draftRegisteredIds.addAll(regEngine.autoSelectValidRegistration(clubId, currentYear))
                    renderActiveTab(announce = true)
                },
                "Chốt danh sách đăng ký",
                R.color.bg_button_primary,
                {
                    val (ok, msg) = regEngine.submitRegistration(clubId, currentYear, draftRegisteredIds)
                    showDialog(if (ok) "Chốt danh sách thành công" else "Chưa thể chốt danh sách", msg)
                    renderActiveTab(announce = false)
                }
            )
        )

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Danh sách cầu thủ (${rows.size} người — chạm để bật/tắt)"))
        for (r in rows) {
            val tag = when {
                r.isU21Exempt -> "[U21 MIỄN ĐK]"
                r.playerId in draftRegisteredIds -> "[ĐÃ ĐĂNG KÝ]"
                else -> "[CHƯA ĐK]"
            }
            val origin = if (r.isForeign) "Ngoại binh" else "Nội địa/HG"
            val numStr = if (r.squadNumber > 0) "#${r.squadNumber} " else ""
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "$tag $numStr${r.displayName} | ${r.positionVi} | ${r.age}t | CA ${r.ca} | $origin",
                    if (r.isU21Exempt || r.playerId in draftRegisteredIds) R.color.bg_surface else R.color.bg_button
                ) {
                    if (r.isU21Exempt) {
                        TalkBackHelpers.announce(contentArea, "${r.displayName} dưới 21 tuổi nên tự động được miễn đăng ký, không tốn suất.")
                    } else {
                        if (r.playerId in draftRegisteredIds) {
                            draftRegisteredIds.remove(r.playerId)
                        } else {
                            draftRegisteredIds.add(r.playerId)
                        }
                        renderActiveTab(announce = true)
                    }
                }
            )
        }
    }

    private fun renderNumbersTab() {
        val rows = regEngine.buildRegistrationRows(clubId, currentYear)
            .sortedWith(compareBy<RegisteredPlayerRow> { if (it.squadNumber > 0) it.squadNumber else 999 }.thenByDescending { it.ca })

        contentArea.addView(
            TalkBackHelpers.makeActionButton(this, "Tự động cấp số áo chuẩn vị trí (1-99)", R.color.bg_button_primary) {
                val msg = regEngine.autoAssignSquadNumbers(clubId, currentYear)
                showDialog("Cấp số áo tự động", msg)
                renderActiveTab(announce = false)
            }
        )

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Danh sách số áo cầu thủ (${rows.size} người)"))
        for (r in rows) {
            val numLabel = if (r.squadNumber > 0) "Số #${r.squadNumber}" else "Chưa có số"
            contentArea.addView(
                TalkBackHelpers.makeActionButton(
                    this,
                    "$numLabel | ${r.displayName} | ${r.positionVi} | ${r.age} tuổi | CA ${r.ca}",
                    R.color.bg_surface
                ) {
                    showNumberPickerDialog(r, rows)
                }
            )
        }
    }

    private fun showNumberPickerDialog(target: RegisteredPlayerRow, allRows: List<RegisteredPlayerRow>) {
        val ownerByNum = allRows.filter { it.squadNumber in 1..99 }.associate { it.squadNumber to it.displayName }
        val labels = (1..99).map { n ->
            val owner = ownerByNum[n]
            if (owner == null) "Số #$n (Trống)" else "Số #$n (Đang thuộc về $owner — sẽ hoán đổi)"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn số áo cho ${target.displayName}")
            .setItems(labels) { _, which ->
                val msg = regEngine.assignSquadNumber(clubId, target.playerId, which + 1, currentYear)
                showDialog("Cập nhật số áo", msg)
                renderActiveTab(announce = false)
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun renderRulesAndForeignTab() {
        val rule = regEngine.getRuleForClub(clubId)
        val rows = regEngine.buildRegistrationRows(clubId, currentYear)
        val foreigns = rows.filter { it.isForeign }

        val ruleBody = buildString {
            append("Quốc gia giải đấu: ${rule.nationNameVi} (${rule.nationCode} — ${rule.confed})\n")
            append("• Giới hạn danh sách đăng ký: ${if (rule.maxSquad > 0) "${rule.maxSquad} cầu thủ" else "Không giới hạn"}\n")
            append("• Giới hạn ngoại binh đăng ký: ${if (rule.maxForeignSquad > 0) "${rule.maxForeignSquad} ngoại binh" else "Không giới hạn"}\n")
            append("• Giới hạn ngoại binh ra sân cùng lúc: ${if (rule.maxForeignMatch > 0) "${rule.maxForeignMatch} ngoại binh" else "Không giới hạn"}\n")
            append("• Yêu cầu nội địa / Home-Grown: ${if (rule.minHomeGrown > 0) "Tối thiểu ${rule.minHomeGrown} cầu thủ" else "Không bắt buộc"}\n")
            append("• Quy tắc cầu thủ trẻ U21: ${if (rule.u21Exempt) "Cầu thủ từ 21 tuổi trở xuống được miễn đăng ký" else "Tính chung vào danh sách"}\n")
            append("• Cửa sổ chuyển nhượng & đăng ký: ${rule.transferWindows.joinToString("; ").ifBlank { "Theo lịch mùa giải" }}")
        }
        contentArea.addView(TalkBackHelpers.makeInfoCard(this, "Quy tắc Giải đấu (từ world_rules_2026)", ruleBody))

        contentArea.addView(TalkBackHelpers.makeHeading(this, "Danh sách Ngoại binh của CLB (${foreigns.size} cầu thủ)"))
        if (foreigns.isEmpty()) {
            contentArea.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Không có ngoại binh",
                    "Toàn bộ cầu thủ đội 1 và U21 hiện mang quốc tịch bản địa (${rule.nationNameVi})."
                )
            )
        } else {
            for (f in foreigns) {
                val status = when {
                    f.isU21Exempt -> "U21 miễn ĐK"
                    f.playerId in draftRegisteredIds -> "Đã đăng ký"
                    else -> "Chưa đăng ký"
                }
                contentArea.addView(
                    TalkBackHelpers.makeInfoCard(
                        this,
                        "${f.displayName} (${f.positionVi}, ${f.age} tuổi, CA ${f.ca})",
                        "Trạng thái: $status | Số áo: ${if (f.squadNumber > 0) "#${f.squadNumber}" else "Chưa cấp"}"
                    )
                )
            }
        }
    }

    private fun showDialog(title: String, msg: String) {
        TalkBackHelpers.announce(contentArea, msg)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton(getString(R.string.confirm), null)
            .show()
    }
}
