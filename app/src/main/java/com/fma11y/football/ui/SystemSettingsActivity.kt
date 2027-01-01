package com.fma11y.football.ui

import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.MatchCommentaryRepository
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.TacticsRepository
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.engine.NativeMatchBridge
import java.util.concurrent.Executors

class SystemSettingsActivity : BaseScreenActivity() {
    private val dbExecutor = Executors.newSingleThreadExecutor()
    private lateinit var statusView: TextView

    override fun screenTitle(): String = getString(R.string.settings_system)

    override fun buildContent(container: LinearLayout) {
        val data = store.loadData()
        val dataStatus = if (data.baseDataUri.isBlank()) "Dữ liệu tích hợp sẵn 2026/27" else "Thư mục ngoài đã chọn"
        val coreStatus = if (NativeMatchBridge.isAvailable()) {
            "Lõi mô phỏng Rust CM 01/02: Sẵn sàng (giao thức v${NativeMatchBridge.safeProtocolVersion()})"
        } else {
            "Lõi mô phỏng Rust CM 01/02: Chưa nạp thư viện native"
        }
        val initialText = "${WorldCatalog.summaryText()}.\nĐang kiểm tra cơ sở dữ liệu cầu thủ 2026/27...\nNguồn dữ liệu: $dataStatus.\n$coreStatus.\nPhiên bản ứng dụng: 0.6."

        statusView = TalkBackHelpers.makeInfoCard(this, "Trạng thái hệ thống", initialText)
        container.addView(statusView)

        dbExecutor.execute {
            val stats = runCatching { PlayerDatabase.getStats(this) }.getOrNull()
            runOnUiThread {
                val playerLine = if (stats != null) {
                    "Nhân sự 2026/27: ${stats.totalPeople} người (${stats.totalPlayers} cầu thủ, ${stats.totalStaff} ban huấn luyện)."
                } else {
                    "Nhân sự 2026/27: Lỗi mở cơ sở dữ liệu."
                }
                val fullText = "${WorldCatalog.summaryText()}.\n$playerLine\nNguồn dữ liệu: $dataStatus.\n$coreStatus.\nPhiên bản ứng dụng: 0.6."
                statusView.text = "Trạng thái hệ thống\n$fullText"
                statusView.contentDescription = "Trạng thái hệ thống. $fullText"
            }
        }

        container.addView(
            TalkBackHelpers.makeActionButton(
                this,
                getString(R.string.system_reset_all),
                R.color.bg_button_danger
            ) {
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.system_reset_all))
                    .setMessage(getString(R.string.system_reset_confirm))
                    .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                        store.resetAll()
                        TalkBackHelpers.announce(statusView, getString(R.string.system_reset_done))
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        )
    }

    override fun onDestroy() {
        dbExecutor.shutdownNow()
        super.onDestroy()
    }
}
