package com.fma11y.football.ui

import android.content.Intent
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerStore
import com.fma11y.football.model.NewGameDraftHolder
import com.fma11y.football.model.SavedCareerSummary

class MainActivity : BaseScreenActivity() {
    private lateinit var continueButton: Button
    private lateinit var careerStore: CareerStore

    override fun screenTitle(): String = getString(R.string.app_name)
    override fun showBackButton(): Boolean = false

    override fun buildContent(container: LinearLayout) {
        careerStore = CareerStore(this)

        continueButton = TalkBackHelpers.makeActionButton(
            this,
            getString(R.string.menu_continue),
            R.color.bg_button_primary
        ) {
            openContinueDialog()
        }
        container.addView(continueButton)

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.menu_new_game)) {
                NewGameDraftHolder.reset(store.loadData(), store.loadGameplay())
                startActivity(Intent(this, NewGameProfileActivity::class.java))
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.menu_quick_test)) {
                startActivity(Intent(this, QuickTestActivity::class.java))
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.menu_settings)) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.menu_logs)) {
                startActivity(Intent(this, LogActivity::class.java))
            }
        )
    }

    override fun onResume() {
        super.onResume()
        refreshContinueLabel()
    }

    private fun refreshContinueLabel() {
        val lastSave = store.loadData().lastSaveLabel
        val status = if (lastSave.isBlank()) getString(R.string.no_saved_career) else lastSave
        continueButton.text = "${getString(R.string.menu_continue)} ($status)"
        continueButton.contentDescription = "${getString(R.string.menu_continue)}, $status"
    }

    private fun openContinueDialog() {
        val saves = careerStore.loadAll()
        if (saves.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_continue))
                .setMessage(getString(R.string.not_ready_career))
                .setPositiveButton(getString(R.string.confirm), null)
                .show()
            return
        }
        val labels = saves.map { "${it.saveName} — ${it.roleSummary} (${it.season})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ng_saved_careers_title))
            .setItems(labels) { _, which ->
                showCareerDetailDialog(saves[which])
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun showCareerDetailDialog(career: SavedCareerSummary) {
        val realText = if (career.useRealPlayers) "Bật" else "Tắt"
        val maskText = if (career.attributeMasking) "Bật" else "Tắt"
        val details = buildString {
            append("Huấn luyện viên: ${career.managerFullName} (${career.managerNationality})\n")
            append("Vai trò: ${career.roleSummary}\n")
            append("Mùa giải: ${career.season}\n")
            append("Giải đấu nạp: ${career.leaguesSummary}\n")
            append("Cỡ dữ liệu: ${career.databaseSizeLabel}, Cầu thủ thật: $realText, Ẩn chỉ số: $maskText")
        }
        AlertDialog.Builder(this)
            .setTitle(career.saveName)
            .setMessage(details)
            .setPositiveButton(getString(R.string.game_open_career)) { _, _ ->
                val intent = Intent(this, GameMainActivity::class.java).apply {
                    putExtra(GameMainActivity.EXTRA_CAREER_ID, career.id)
                }
                startActivity(intent)
            }
            .setNeutralButton(getString(R.string.ng_delete_save)) { _, _ ->
                careerStore.deleteCareer(career.id)
                refreshContinueLabel()
                TalkBackHelpers.announce(continueButton, "Đã xóa bản lưu ${career.saveName}")
            }
            .setNegativeButton(getString(R.string.ng_close), null)
            .show()
    }
}
