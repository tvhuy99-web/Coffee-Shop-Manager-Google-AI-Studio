package com.fma11y.football.ui

import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.model.CurrencyUnit
import com.fma11y.football.model.GameplaySettings
import com.fma11y.football.model.ProfileReadMode
import com.fma11y.football.model.WagePeriod

class GameplaySettingsActivity : BaseScreenActivity() {
    private var gp = GameplaySettings()
    private lateinit var currencyBtn: Button
    private lateinit var wageBtn: Button
    private lateinit var profileBtn: Button

    override fun screenTitle(): String = getString(R.string.settings_gameplay)

    override fun buildContent(container: LinearLayout) {
        gp = store.loadGameplay()

        currencyBtn = TalkBackHelpers.makeValueRow(this, getString(R.string.gameplay_currency), gp.currency.labelVi) {
            pickCurrency()
        }
        container.addView(currencyBtn)

        wageBtn = TalkBackHelpers.makeValueRow(this, getString(R.string.gameplay_wage_period), gp.wagePeriod.labelVi) {
            pickWagePeriod()
        }
        container.addView(wageBtn)

        profileBtn = TalkBackHelpers.makeValueRow(this, getString(R.string.gameplay_profile_mode), gp.profileReadMode.labelVi) {
            pickProfileMode()
        }
        container.addView(profileBtn)

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.gameplay_attribute_masking), gp.attributeMasking) { checked ->
                gp = gp.copy(attributeMasking = checked)
                store.saveGameplay(gp)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.gameplay_changing_rules), gp.changingRules) { checked ->
                gp = gp.copy(changingRules = checked)
                store.saveGameplay(gp)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.gameplay_hide_intl_news), gp.hideInternationalNews) { checked ->
                gp = gp.copy(hideInternationalNews = checked)
                store.saveGameplay(gp)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.gameplay_hide_linked_news), gp.hideLinkedTransferNews) { checked ->
                gp = gp.copy(hideLinkedTransferNews = checked)
                store.saveGameplay(gp)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.gameplay_rating_decimals), gp.ratingDecimals) { checked ->
                gp = gp.copy(ratingDecimals = checked)
                store.saveGameplay(gp)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.gameplay_clean_sheets), gp.showCleanSheets) { checked ->
                gp = gp.copy(showCleanSheets = checked)
                store.saveGameplay(gp)
            }
        )

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.gameplay_scout_rating), gp.showScoutRating) { checked ->
                gp = gp.copy(showScoutRating = checked)
                store.saveGameplay(gp)
            }
        )
    }

    private fun pickCurrency() {
        val values = CurrencyUnit.entries
        val labels = values.map { it.labelVi }.toTypedArray()
        val current = values.indexOf(gp.currency).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.gameplay_currency))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                gp = gp.copy(currency = values[which])
                store.saveGameplay(gp)
                TalkBackHelpers.updateValueRow(currencyBtn, getString(R.string.gameplay_currency), gp.currency.labelVi)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickWagePeriod() {
        val values = WagePeriod.entries
        val labels = values.map { it.labelVi }.toTypedArray()
        val current = values.indexOf(gp.wagePeriod).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.gameplay_wage_period))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                gp = gp.copy(wagePeriod = values[which])
                store.saveGameplay(gp)
                TalkBackHelpers.updateValueRow(wageBtn, getString(R.string.gameplay_wage_period), gp.wagePeriod.labelVi)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickProfileMode() {
        val values = ProfileReadMode.entries
        val labels = values.map { it.labelVi }.toTypedArray()
        val current = values.indexOf(gp.profileReadMode).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.gameplay_profile_mode))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                gp = gp.copy(profileReadMode = values[which])
                store.saveGameplay(gp)
                TalkBackHelpers.updateValueRow(profileBtn, getString(R.string.gameplay_profile_mode), gp.profileReadMode.labelVi)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
}
