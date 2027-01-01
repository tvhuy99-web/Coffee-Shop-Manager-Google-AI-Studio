package com.fma11y.football.ui

import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.model.CommentaryLevel
import com.fma11y.football.model.MatchSettings

class MatchSettingsActivity : BaseScreenActivity() {
    private var match = MatchSettings()
    private lateinit var commentaryLevelBtn: Button

    override fun screenTitle(): String = getString(R.string.settings_match)

    override fun buildContent(container: LinearLayout) {
        match = store.loadMatch()

        commentaryLevelBtn = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.match_commentary_level),
            match.commentaryLevel.labelVi
        ) { pickCommentaryLevel() }
        container.addView(commentaryLevelBtn)

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.match_wait_sound), match.waitOnSound) { checked ->
                match = match.copy(waitOnSound = checked)
                store.saveMatch(match)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.match_pause_minor_injury), match.pauseMinorInjury) { checked ->
                match = match.copy(pauseMinorInjury = checked)
                store.saveMatch(match)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.match_keep_screen_on), match.keepScreenOn) { checked ->
                match = match.copy(keepScreenOn = checked)
                store.saveMatch(match)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.match_faster_days), match.fasterEmptyDays) { checked ->
                match = match.copy(fasterEmptyDays = checked)
                store.saveMatch(match)
            }
        )
    }

    private fun pickCommentaryLevel() {
        val values = CommentaryLevel.entries
        val labels = values.map { it.labelVi }.toTypedArray()
        val current = values.indexOf(match.commentaryLevel).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.match_commentary_level))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                match = match.copy(commentaryLevel = values[which])
                store.saveMatch(match)
                TalkBackHelpers.updateValueRow(
                    commentaryLevelBtn,
                    getString(R.string.match_commentary_level),
                    match.commentaryLevel.labelVi
                )
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
}
