package com.fma11y.football.ui

import android.content.Intent
import android.widget.LinearLayout
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers

class SettingsActivity : BaseScreenActivity() {
    override fun screenTitle(): String = getString(R.string.settings_title)

    override fun buildContent(container: LinearLayout) {
        val items = listOf(
            R.string.settings_tts to TtsSettingsActivity::class.java,
            R.string.settings_audio to AudioSettingsActivity::class.java,
            R.string.settings_data to DataSettingsActivity::class.java,
            R.string.settings_match to MatchSettingsActivity::class.java,
            R.string.settings_gameplay to GameplaySettingsActivity::class.java,
            R.string.settings_system to SystemSettingsActivity::class.java
        )
        items.forEach { (titleRes, activityClass) ->
            container.addView(
                TalkBackHelpers.makeActionButton(this, getString(titleRes), R.color.bg_surface) {
                    startActivity(Intent(this, activityClass))
                }
            )
        }
    }
}
