package com.fma11y.football.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.AppLogger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LogActivity : BaseScreenActivity() {
    private lateinit var statusCard: TextView
    private lateinit var previewCard: TextView

    private val exportLogLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        exportLogToUri(uri)
    }

    override fun screenTitle(): String = getString(R.string.menu_logs)

    override fun buildContent(container: LinearLayout) {
        statusCard = TalkBackHelpers.makeInfoCard(this, getString(R.string.log_status_title), "")
        container.addView(statusCard)

        val toggleRow = TalkBackHelpers.makeSwitchRow(
            this,
            getString(R.string.log_toggle_label),
            AppLogger.isEnabled()
        ) { checked ->
            AppLogger.setEnabled(this, checked)
            refreshLogUi()
            val msg = if (checked) {
                getString(R.string.log_turned_on)
            } else {
                getString(R.string.log_turned_off)
            }
            TalkBackHelpers.announce(statusCard, msg)
        }
        container.addView(toggleRow)

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.log_copy_clipboard), R.color.bg_button_primary) {
                copyLogsToClipboard()
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.log_export_file), R.color.bg_button) {
                launchExportLog()
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.log_clear), R.color.bg_surface) {
                confirmClearLogs()
            }
        )

        container.addView(TalkBackHelpers.makeHeading(this, getString(R.string.log_preview_heading), 18f))
        previewCard = TalkBackHelpers.makeInfoCard(this, getString(R.string.log_preview_title), "")
        container.addView(previewCard)

        refreshLogUi()
    }

    override fun onResume() {
        super.onResume()
        if (::statusCard.isInitialized) {
            refreshLogUi()
        }
    }

    private fun refreshLogUi() {
        val st = AppLogger.stats(this)
        val stateLabel = if (st.enabled) "Đang bật" else "Đang tắt (dừng ghi hoàn toàn)"
        val sizeKb = String.format(Locale.US, "%.1f KB", st.sizeBytes / 1024.0)
        val statusBody = "Trạng thái: $stateLabel\nSố dòng đã lưu: ${st.lineCount}\nDung lượng: $sizeKb"
        statusCard.text = "${getString(R.string.log_status_title)}\n$statusBody"
        statusCard.contentDescription = "${getString(R.string.log_status_title)}. $statusBody"

        val tail = AppLogger.readTailLines(this, 35)
        val previewBody = if (tail.isBlank()) getString(R.string.log_empty) else tail
        previewCard.text = previewBody
        previewCard.contentDescription = previewBody
    }

    private fun copyLogsToClipboard() {
        val text = AppLogger.readAll(this)
        if (text.isBlank()) {
            TalkBackHelpers.announce(statusCard, getString(R.string.log_empty))
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_logs))
                .setMessage(getString(R.string.log_empty))
                .setPositiveButton(getString(R.string.ng_close), null)
                .show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("fm_a11y_log", text))
        TalkBackHelpers.announce(statusCard, getString(R.string.log_copied_notice))
    }

    private fun launchExportLog() {
        val text = AppLogger.readAll(this)
        if (text.isBlank()) {
            TalkBackHelpers.announce(statusCard, getString(R.string.log_empty))
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_logs))
                .setMessage(getString(R.string.log_empty))
                .setPositiveButton(getString(R.string.ng_close), null)
                .show()
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        exportLogLauncher.launch("fm_a11y_log_$stamp.txt")
    }

    private fun exportLogToUri(uri: Uri) {
        val text = AppLogger.readAll(this)
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("Không mở được luồng ghi tệp")
            true
        }.getOrDefault(false)
        val msg = if (ok) getString(R.string.log_exported_notice) else getString(R.string.log_export_error)
        TalkBackHelpers.announce(statusCard, msg)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.menu_logs))
            .setMessage(msg)
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun confirmClearLogs() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.log_clear))
            .setMessage(getString(R.string.log_clear_confirm))
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                AppLogger.clear(this)
                refreshLogUi()
                TalkBackHelpers.announce(statusCard, getString(R.string.log_cleared_notice))
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
}
