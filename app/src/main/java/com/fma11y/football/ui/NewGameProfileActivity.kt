package com.fma11y.football.ui

import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.NationInfo
import com.fma11y.football.model.NewGameDraftHolder

class NewGameProfileActivity : BaseScreenActivity() {
    private lateinit var firstNameInput: EditText
    private lateinit var lastNameInput: EditText
    private lateinit var nationButton: Button

    override fun screenTitle(): String = getString(R.string.ng_step1_title)
    override fun showBackButton(): Boolean = false

    override fun buildContent(container: LinearLayout) {
        val draft = NewGameDraftHolder.draft

        val firstBinding = TalkBackHelpers.makeInputField(
            this,
            getString(R.string.ng_first_name),
            getString(R.string.ng_first_name_hint),
            draft.firstName
        ) { draft.firstName = it }
        firstNameInput = firstBinding.editText
        container.addView(firstBinding.container)

        val lastBinding = TalkBackHelpers.makeInputField(
            this,
            getString(R.string.ng_last_name),
            getString(R.string.ng_last_name_hint),
            draft.lastName
        ) { draft.lastName = it }
        lastNameInput = lastBinding.editText
        container.addView(lastBinding.container)

        val currentNation = WorldCatalog.nationByCode(draft.nationalityCode)
        nationButton = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.ng_nationality),
            currentNation.nameVi
        ) {
            showNationPickerDialog()
        }
        container.addView(nationButton)

        container.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                getString(R.string.back),
                R.color.bg_button,
                { finish() },
                getString(R.string.ng_next),
                R.color.bg_button_primary,
                { proceedNext() }
            )
        )
    }

    private fun proceedNext() {
        val draft = NewGameDraftHolder.draft
        val first = draft.firstName.trim()
        val last = draft.lastName.trim()
        if (first.isEmpty()) {
            val msg = getString(R.string.ng_error_first_blank)
            firstNameInput.error = msg
            firstNameInput.requestFocus()
            TalkBackHelpers.announce(firstNameInput, msg)
            return
        }
        if (last.isEmpty()) {
            val msg = getString(R.string.ng_error_last_blank)
            lastNameInput.error = msg
            lastNameInput.requestFocus()
            TalkBackHelpers.announce(lastNameInput, msg)
            return
        }
        draft.firstName = first
        draft.lastName = last
        startActivity(Intent(this, NewGameSeasonActivity::class.java))
    }

    private fun showNationPickerDialog() {
        var onlyMajor = true
        var query = ""
        val filtered = mutableListOf<NationInfo>()
        val displayItems = mutableListOf<String>()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, displayItems)

        fun refreshList() {
            filtered.clear()
            displayItems.clear()
            val q = query.trim().lowercase()
            WorldCatalog.nations.forEach { n ->
                val matchesFilter = !onlyMajor || n.isMajor
                val matchesQuery = q.isEmpty() || n.nameVi.lowercase().contains(q)
                if (matchesFilter && matchesQuery) {
                    filtered.add(n)
                    displayItems.add("${n.nameVi} (${n.regionVi})")
                }
            }
            adapter.notifyDataSetChanged()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(TalkBackHelpers.dp(this@NewGameProfileActivity, 12), TalkBackHelpers.dp(this@NewGameProfileActivity, 8), TalkBackHelpers.dp(this@NewGameProfileActivity, 12), TalkBackHelpers.dp(this@NewGameProfileActivity, 8))
        }

        lateinit var filterBtn: Button
        filterBtn = TalkBackHelpers.makeValueRow(
            this,
            "Bộ lọc",
            getString(R.string.ng_filter_major)
        ) {
            onlyMajor = !onlyMajor
            val label = if (onlyMajor) getString(R.string.ng_filter_major) else getString(R.string.ng_filter_all)
            TalkBackHelpers.updateValueRow(filterBtn, "Bộ lọc", label)
            refreshList()
            TalkBackHelpers.announce(filterBtn, "Đã chuyển bộ lọc sang $label, có ${filtered.size} quốc gia")
        }
        root.addView(filterBtn)

        val searchBox = EditText(this).apply {
            hint = getString(R.string.ng_search_nation_hint)
            textSize = 16f
            minHeight = TalkBackHelpers.dp(this@NewGameProfileActivity, 48)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    query = s?.toString() ?: ""
                    refreshList()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        root.addView(searchBox)

        val listView = ListView(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                TalkBackHelpers.dp(this@NewGameProfileActivity, 320)
            )
        }
        root.addView(listView)

        refreshList()

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.ng_nationality))
            .setView(root)
            .setNegativeButton(getString(R.string.cancel), null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val picked = filtered[position]
            NewGameDraftHolder.draft.nationalityCode = picked.code
            TalkBackHelpers.updateValueRow(nationButton, getString(R.string.ng_nationality), picked.nameVi)
            TalkBackHelpers.announce(nationButton, "Đã chọn quốc tịch ${picked.nameVi}")
            dialog.dismiss()
        }

        dialog.show()
    }
}
