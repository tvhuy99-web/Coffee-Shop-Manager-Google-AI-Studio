package com.fma11y.football.ui

import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.WorldCatalog

abstract class BaseScreenActivity : AppCompatActivity() {
    protected lateinit var store: SettingsStore
    protected lateinit var contentLayout: LinearLayout

    protected abstract fun screenTitle(): String
    protected abstract fun buildContent(container: LinearLayout)
    protected open fun showBackButton(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SettingsStore(this)
        WorldCatalog.ensureLoaded(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@BaseScreenActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val heading = TalkBackHelpers.makeHeading(this, screenTitle())
        root.addView(heading)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        buildContent(contentLayout)
        scroll.addView(contentLayout)
        root.addView(scroll)

        if (showBackButton()) {
            root.addView(
                TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                    finish()
                }
            )
        }

        setContentView(root)
        TalkBackHelpers.applyEdgeToEdgeInsets(root)
    }
}
