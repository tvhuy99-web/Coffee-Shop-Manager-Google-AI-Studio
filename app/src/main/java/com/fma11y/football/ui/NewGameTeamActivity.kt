package com.fma11y.football.ui

import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.ClubInfo
import com.fma11y.football.model.NationInfo
import com.fma11y.football.model.NewGameDraftHolder
import com.fma11y.football.model.StartRoleMode

class NewGameTeamActivity : BaseScreenActivity() {
    private lateinit var roleModeButton: Button
    private lateinit var clubSection: LinearLayout
    private lateinit var nationalSection: LinearLayout
    private lateinit var unemployedSection: LinearLayout

    private lateinit var countryButton: Button
    private lateinit var divisionButton: Button
    private lateinit var clubButton: Button
    private lateinit var clubPreviewCard: TextView

    private lateinit var nationalTeamButton: Button
    private lateinit var nationalPreviewCard: TextView

    private lateinit var unemployedNationButton: Button

    override fun screenTitle(): String = getString(R.string.ng_step3_title)
    override fun showBackButton(): Boolean = false

    override fun buildContent(container: LinearLayout) {
        val draft = NewGameDraftHolder.draft

        roleModeButton = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.ng_start_mode),
            draft.startRoleMode.labelVi
        ) {
            val modes = StartRoleMode.entries
            val labels = modes.map { it.labelVi }.toTypedArray()
            val idx = modes.indexOf(draft.startRoleMode).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.ng_start_mode))
                .setSingleChoiceItems(labels, idx) { dialog, which ->
                    draft.startRoleMode = modes[which]
                    TalkBackHelpers.updateValueRow(roleModeButton, getString(R.string.ng_start_mode), draft.startRoleMode.labelVi)
                    updateVisibleSection()
                    TalkBackHelpers.announce(roleModeButton, "Đã chuyển sang ${draft.startRoleMode.labelVi}")
                    dialog.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
        container.addView(roleModeButton)

        clubSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        countryButton = TalkBackHelpers.makeValueRow(this, getString(R.string.ng_select_country), "") {
            showPlayableNationDialog(isUnemployed = false)
        }
        divisionButton = TalkBackHelpers.makeValueRow(this, getString(R.string.ng_select_division), "") {
            showDivisionDialog()
        }
        clubButton = TalkBackHelpers.makeValueRow(this, getString(R.string.ng_select_club), "") {
            showClubDialog()
        }
        clubPreviewCard = TalkBackHelpers.makeInfoCard(this, "Thông tin nhanh câu lạc bộ", "")
        clubSection.addView(countryButton)
        clubSection.addView(divisionButton)
        clubSection.addView(clubButton)
        clubSection.addView(clubPreviewCard)
        container.addView(clubSection)

        nationalSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nationalTeamButton = TalkBackHelpers.makeValueRow(this, getString(R.string.ng_select_national_team), "") {
            showNationalTeamDialog()
        }
        nationalPreviewCard = TalkBackHelpers.makeInfoCard(this, "Thông tin đội tuyển", "")
        nationalSection.addView(nationalTeamButton)
        nationalSection.addView(nationalPreviewCard)
        container.addView(nationalSection)

        unemployedSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        unemployedNationButton = TalkBackHelpers.makeValueRow(this, getString(R.string.ng_primary_nation), "") {
            showPlayableNationDialog(isUnemployed = true)
        }
        unemployedSection.addView(unemployedNationButton)
        unemployedSection.addView(
            TalkBackHelpers.makeInfoCard(this, "Chế độ thất nghiệp", getString(R.string.ng_unemployed_desc))
        )
        container.addView(unemployedSection)

        container.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                getString(R.string.back),
                R.color.bg_button,
                { finish() },
                getString(R.string.ng_review_confirm),
                R.color.bg_button_primary,
                { proceedToConfirm() }
            )
        )

        syncClubSelections()
        syncNationalSelection()
        updateVisibleSection()
    }

    private fun updateVisibleSection() {
        val mode = NewGameDraftHolder.draft.startRoleMode
        clubSection.visibility = if (mode == StartRoleMode.CLUB) View.VISIBLE else View.GONE
        nationalSection.visibility = if (mode == StartRoleMode.NATIONAL_TEAM) View.VISIBLE else View.GONE
        unemployedSection.visibility = if (mode == StartRoleMode.UNEMPLOYED) View.VISIBLE else View.GONE
    }

    private fun syncClubSelections() {
        val draft = NewGameDraftHolder.draft
        val nation = WorldCatalog.playableNations.firstOrNull { it.code == draft.selectedNationCode }
            ?: WorldCatalog.playableNations.first()
        draft.selectedNationCode = nation.code
        NewGameDraftHolder.ensurePrimarySelected(nation.code)

        val includeExtra = draft.loadedLeagues[nation.code]?.includeExtraDivision ?: false
        val divisions = WorldCatalog.divisionsForNation(nation.code, includeExtra)
        val division = divisions.firstOrNull { it.id == draft.selectedDivisionId } ?: divisions.first()
        draft.selectedDivisionId = division.id

        val clubs = WorldCatalog.clubsForDivision(division.id)
        val club = clubs.firstOrNull { it.id == draft.selectedClubId } ?: clubs.firstOrNull()
        draft.selectedClubId = club?.id ?: ""

        TalkBackHelpers.updateValueRow(countryButton, getString(R.string.ng_select_country), nation.nameVi)
        TalkBackHelpers.updateValueRow(divisionButton, getString(R.string.ng_select_division), division.nameVi)
        TalkBackHelpers.updateValueRow(clubButton, getString(R.string.ng_select_club), club?.name ?: "Chưa có dữ liệu")
        TalkBackHelpers.updateValueRow(unemployedNationButton, getString(R.string.ng_primary_nation), nation.nameVi)

        val currency = store.loadGameplay().currency
        val preview = if (club != null) {
            val budget = WorldCatalog.formatBudget(club.transferBudgetGbpMillions, currency)
            "Ngân sách dự kiến: $budget. Dự đoán truyền thông: ${club.mediaPrediction}. Kỳ vọng: ${club.boardExpectation}."
        } else {
            "Chưa có câu lạc bộ nào trong hạng đấu này."
        }
        clubPreviewCard.text = "Thông tin nhanh câu lạc bộ\n$preview"
        clubPreviewCard.contentDescription = "Thông tin nhanh câu lạc bộ. $preview"
    }

    private fun syncNationalSelection() {
        val draft = NewGameDraftHolder.draft
        val team = WorldCatalog.nationByCode(draft.selectedNationalTeamCode)
        draft.selectedNationalTeamCode = team.code
        TalkBackHelpers.updateValueRow(nationalTeamButton, getString(R.string.ng_select_national_team), team.nameVi)
        val body = "Khu vực: ${team.regionVi}. Kỳ vọng liên đoàn: ${team.nationalExpectation}."
        nationalPreviewCard.text = "Thông tin đội tuyển\n$body"
        nationalPreviewCard.contentDescription = "Thông tin đội tuyển. $body"
    }

    private fun showPlayableNationDialog(isUnemployed: Boolean) {
        val nations = WorldCatalog.playableNations
        val labels = nations.map { it.nameVi }.toTypedArray()
        val idx = nations.indexOfFirst { it.code == NewGameDraftHolder.draft.selectedNationCode }.coerceAtLeast(0)
        val title = if (isUnemployed) getString(R.string.ng_primary_nation) else getString(R.string.ng_select_country)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels, idx) { dialog, which ->
                NewGameDraftHolder.draft.selectedNationCode = nations[which].code
                syncClubSelections()
                TalkBackHelpers.announce(countryButton, "Đã chọn quốc gia ${nations[which].nameVi}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showDivisionDialog() {
        val draft = NewGameDraftHolder.draft
        val includeExtra = draft.loadedLeagues[draft.selectedNationCode]?.includeExtraDivision ?: false
        val divisions = WorldCatalog.divisionsForNation(draft.selectedNationCode, includeExtra)
        val labels = divisions.map { it.nameVi }.toTypedArray()
        val idx = divisions.indexOfFirst { it.id == draft.selectedDivisionId }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ng_select_division))
            .setSingleChoiceItems(labels, idx) { dialog, which ->
                draft.selectedDivisionId = divisions[which].id
                syncClubSelections()
                TalkBackHelpers.announce(divisionButton, "Đã chọn hạng đấu ${divisions[which].nameVi}")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showClubDialog() {
        val allClubs = WorldCatalog.clubsForDivision(NewGameDraftHolder.draft.selectedDivisionId)
        val filtered = mutableListOf<ClubInfo>()
        val display = mutableListOf<String>()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, display)
        var query = ""

        fun refresh() {
            filtered.clear()
            display.clear()
            val q = query.trim().lowercase()
            allClubs.forEach { c ->
                if (q.isEmpty() || c.name.lowercase().contains(q)) {
                    filtered.add(c)
                    display.add("${c.name} — Dự đoán ${c.mediaPrediction}")
                }
            }
            adapter.notifyDataSetChanged()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(TalkBackHelpers.dp(this@NewGameTeamActivity, 12), TalkBackHelpers.dp(this@NewGameTeamActivity, 8), TalkBackHelpers.dp(this@NewGameTeamActivity, 12), TalkBackHelpers.dp(this@NewGameTeamActivity, 8))
        }
        val searchBox = EditText(this).apply {
            hint = getString(R.string.ng_search_club_hint)
            textSize = 16f
            minHeight = TalkBackHelpers.dp(this@NewGameTeamActivity, 48)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    query = s?.toString() ?: ""
                    refresh()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        root.addView(searchBox)

        val listView = ListView(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                TalkBackHelpers.dp(this@NewGameTeamActivity, 300)
            )
        }
        root.addView(listView)
        refresh()

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.ng_select_club))
            .setView(root)
            .setNegativeButton(getString(R.string.cancel), null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val picked = filtered[position]
            NewGameDraftHolder.draft.selectedClubId = picked.id
            syncClubSelections()
            TalkBackHelpers.announce(clubButton, "Đã chọn câu lạc bộ ${picked.name}")
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun showNationalTeamDialog() {
        var onlyMajor = true
        var query = ""
        val filtered = mutableListOf<NationInfo>()
        val display = mutableListOf<String>()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, display)

        fun refresh() {
            filtered.clear()
            display.clear()
            val q = query.trim().lowercase()
            WorldCatalog.nations.forEach { n ->
                if ((!onlyMajor || n.isMajor) && (q.isEmpty() || n.nameVi.lowercase().contains(q))) {
                    filtered.add(n)
                    display.add("${n.nameVi} (${n.regionVi})")
                }
            }
            adapter.notifyDataSetChanged()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(TalkBackHelpers.dp(this@NewGameTeamActivity, 12), TalkBackHelpers.dp(this@NewGameTeamActivity, 8), TalkBackHelpers.dp(this@NewGameTeamActivity, 12), TalkBackHelpers.dp(this@NewGameTeamActivity, 8))
        }
        lateinit var filterBtn: Button
        filterBtn = TalkBackHelpers.makeValueRow(this, "Bộ lọc", getString(R.string.ng_filter_major)) {
            onlyMajor = !onlyMajor
            val label = if (onlyMajor) getString(R.string.ng_filter_major) else getString(R.string.ng_filter_all)
            TalkBackHelpers.updateValueRow(filterBtn, "Bộ lọc", label)
            refresh()
        }
        root.addView(filterBtn)

        val searchBox = EditText(this).apply {
            hint = getString(R.string.ng_search_nation_hint)
            textSize = 16f
            minHeight = TalkBackHelpers.dp(this@NewGameTeamActivity, 48)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    query = s?.toString() ?: ""
                    refresh()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        root.addView(searchBox)

        val listView = ListView(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                TalkBackHelpers.dp(this@NewGameTeamActivity, 300)
            )
        }
        root.addView(listView)
        refresh()

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.ng_select_national_team))
            .setView(root)
            .setNegativeButton(getString(R.string.cancel), null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val picked = filtered[position]
            NewGameDraftHolder.draft.selectedNationalTeamCode = picked.code
            syncNationalSelection()
            TalkBackHelpers.announce(nationalTeamButton, "Đã chọn đội tuyển ${picked.nameVi}")
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun proceedToConfirm() {
        val draft = NewGameDraftHolder.draft
        if (draft.startRoleMode == StartRoleMode.CLUB && WorldCatalog.clubById(draft.selectedClubId) == null) {
            TalkBackHelpers.announce(clubButton, getString(R.string.ng_error_no_club))
            return
        }
        NewGameDraftHolder.ensurePrimarySelected(draft.selectedNationCode)
        startActivity(Intent(this, NewGameConfirmActivity::class.java))
    }
}
