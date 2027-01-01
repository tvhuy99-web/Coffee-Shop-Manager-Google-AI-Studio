package com.fma11y.football.ui

import android.content.Intent
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.DatabaseSize
import com.fma11y.football.model.LeagueLoadMode
import com.fma11y.football.model.NewGameDraftHolder

class NewGameSeasonActivity : BaseScreenActivity() {
    private lateinit var seasonButton: Button
    private lateinit var dbSizeButton: Button
    private lateinit var extraLeaguesButton: Button

    override fun screenTitle(): String = getString(R.string.ng_step2_title)
    override fun showBackButton(): Boolean = false

    override fun buildContent(container: LinearLayout) {
        val draft = NewGameDraftHolder.draft

        seasonButton = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.ng_season),
            draft.season
        ) {
            val seasons = WorldCatalog.seasons.toTypedArray()
            val currentIdx = seasons.indexOf(draft.season).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.ng_season))
                .setSingleChoiceItems(seasons, currentIdx) { dialog, which ->
                    draft.season = seasons[which]
                    TalkBackHelpers.updateValueRow(seasonButton, getString(R.string.ng_season), draft.season)
                    dialog.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
        container.addView(seasonButton)

        container.addView(
            TalkBackHelpers.makeSwitchRow(
                this,
                getString(R.string.ng_use_real_players),
                draft.useRealPlayers
            ) { draft.useRealPlayers = it }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(
                this,
                getString(R.string.ng_attribute_masking),
                draft.attributeMasking
            ) { draft.attributeMasking = it }
        )

        dbSizeButton = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.ng_db_size),
            draft.databaseSize.labelVi
        ) {
            val sizes = DatabaseSize.entries
            val labels = sizes.map { it.labelVi }.toTypedArray()
            val currentIdx = sizes.indexOf(draft.databaseSize).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.ng_db_size))
                .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                    draft.databaseSize = sizes[which]
                    TalkBackHelpers.updateValueRow(dbSizeButton, getString(R.string.ng_db_size), draft.databaseSize.labelVi)
                    dialog.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
        container.addView(dbSizeButton)

        extraLeaguesButton = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.ng_extra_leagues),
            buildLeaguesSummary()
        ) {
            startActivity(Intent(this, ExtraLeaguesActivity::class.java))
        }
        container.addView(extraLeaguesButton)

        container.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                getString(R.string.back),
                R.color.bg_button,
                { finish() },
                getString(R.string.ng_next),
                R.color.bg_button_primary,
                { startActivity(Intent(this, NewGameTeamActivity::class.java)) }
            )
        )
    }

    override fun onResume() {
        super.onResume()
        if (::extraLeaguesButton.isInitialized) {
            TalkBackHelpers.updateValueRow(
                extraLeaguesButton,
                getString(R.string.ng_extra_leagues),
                buildLeaguesSummary()
            )
        }
    }

    private fun buildLeaguesSummary(): String {
        val active = NewGameDraftHolder.draft.loadedLeagues.values.filter { it.mode != LeagueLoadMode.NOT_LOADED }
        if (active.isEmpty()) return "Chưa chọn giải nào"
        val mainCount = active.count { it.mode == LeagueLoadMode.SELECTED }
        val bgCount = active.count { it.mode == LeagueLoadMode.BACKGROUND }
        val parts = mutableListOf<String>()
        if (mainCount > 0) parts.add("$mainCount chạy chính")
        if (bgCount > 0) parts.add("$bgCount chạy nền")
        return parts.joinToString(", ")
    }
}
