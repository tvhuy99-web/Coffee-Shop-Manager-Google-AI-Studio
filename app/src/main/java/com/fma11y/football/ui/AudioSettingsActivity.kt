package com.fma11y.football.ui

import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.audio.SoundPreviewPlayer
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.model.AudioSettings
import com.fma11y.football.model.SoundCatalog
import com.fma11y.football.model.SoundEntry
import java.io.File

class AudioSettingsActivity : AppCompatActivity() {
    data class SoundVariantRow(
        val entry: SoundEntry,
        val customFile: File?,
        val variantIndex: Int,
        val variantTotal: Int
    ) {
        val uniqueKey: String
            get() = "${entry.id}:${customFile?.name ?: "default"}"
    }

    private lateinit var store: SettingsStore
    private lateinit var player: SoundPreviewPlayer
    private lateinit var audio: AudioSettings
    private lateinit var listHeading: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var adapter: SoundVariantAdapter

    private val variantRows = mutableListOf<SoundVariantRow>()

    private var pendingReplaceRow: SoundVariantRow? = null
    private var addDialogSelectedGroupIdx: Int = 0
    private var addDialogPickedUri: Uri? = null
    private var addDialogFileRow: Button? = null
    private var addDialogRef: AlertDialog? = null

    private val exportPackLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            val ok = store.exportSoundPack(uri)
            TalkBackHelpers.announce(recycler, getString(if (ok) R.string.audio_exported else R.string.audio_error))
        }
    }

    private val importPackLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val count = store.importSoundPack(uri)
            if (count > 0) {
                audio = store.loadAudio()
                rebuildVariantList()
                TalkBackHelpers.announce(recycler, getString(R.string.audio_imported_count, count))
            } else {
                TalkBackHelpers.announce(recycler, getString(R.string.audio_error))
            }
        }
    }

    private val pickReplaceSoundLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val row = pendingReplaceRow
        pendingReplaceRow = null
        if (uri != null && row != null) {
            val ok = store.replaceCustomSoundVariant(row.entry.id, row.customFile, uri)
            if (ok) rebuildVariantList()
            TalkBackHelpers.announce(recycler, getString(if (ok) R.string.audio_imported else R.string.audio_error))
        }
    }

    private val pickNewVariantFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            addDialogPickedUri = uri
            val fileName = store.resolveDisplayName(uri)
            addDialogFileRow?.let { btn ->
                TalkBackHelpers.updateValueRow(btn, getString(R.string.audio_add_pick_file), fileName)
                TalkBackHelpers.announce(btn, "Đã chọn tệp $fileName")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SettingsStore(this)
        player = SoundPreviewPlayer(this, store)
        audio = store.loadAudio()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@AudioSettingsActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.addView(TalkBackHelpers.makeHeading(this, getString(R.string.settings_audio)))

        val transferRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    TalkBackHelpers.dp(this@AudioSettingsActivity, 8),
                    0,
                    TalkBackHelpers.dp(this@AudioSettingsActivity, 8),
                    0
                )
            }
        }
        val exportBtn = TalkBackHelpers.makeActionButton(this, getString(R.string.audio_export), R.color.bg_surface) {
            exportPackLauncher.launch("fm-a11y-sounds.zip")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        val importBtn = TalkBackHelpers.makeActionButton(this, getString(R.string.audio_import), R.color.bg_surface) {
            importPackLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        transferRow.addView(exportBtn)
        transferRow.addView(importBtn)
        root.addView(transferRow)

        root.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.audio_master_enabled), audio.enabled) { checked ->
                audio = audio.copy(enabled = checked)
                store.saveAudio(audio)
            }
        )

        root.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.audio_ui_earcons), audio.uiEarconsEnabled) { checked ->
                audio = audio.copy(uiEarconsEnabled = checked)
                store.saveAudio(audio)
            }
        )

        root.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.audio_mute_background), audio.muteInBackground) { checked ->
                audio = audio.copy(muteInBackground = checked)
                store.saveAudio(audio)
            }
        )

        val volumeSlider = TalkBackHelpers.makeSliderRow(
            context = this,
            title = getString(R.string.audio_volume),
            max = 100,
            initialProgress = audio.effectsVolumePercent,
            formatValue = { v ->
                val maxInMatch = (store.loadTts().volumePercent.coerceIn(0, 100) - 20).coerceAtLeast(0)
                val eff = v.coerceAtMost(maxInMatch)
                if (v > eff) "$v% (trần trong trận: $eff%)" else "$v%"
            }
        ) { value ->
            audio = audio.copy(effectsVolumePercent = value)
            store.saveAudio(audio)
        }
        root.addView(volumeSlider.container)

        listHeading = TalkBackHelpers.makeHeading(this, getString(R.string.audio_list_heading), 18f)
        root.addView(listHeading)

        adapter = SoundVariantAdapter(variantRows)
        recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@AudioSettingsActivity)
            itemAnimator = null
            adapter = this@AudioSettingsActivity.adapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(recycler)

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.audio_reset_all), R.color.bg_button_danger) {
                confirmResetAllSounds()
            }
        )

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                finish()
            }
        )

        setContentView(root)
        rebuildVariantList()
    }

    private fun rebuildVariantList() {
        variantRows.clear()
        SoundCatalog.entries.forEach { entry ->
            val files = store.customSoundFiles(entry.id)
            if (files.isEmpty()) {
                variantRows.add(SoundVariantRow(entry, null, 1, 1))
            } else {
                files.forEachIndexed { idx, file ->
                    variantRows.add(SoundVariantRow(entry, file, idx + 1, files.size))
                }
            }
        }
        listHeading.text = getString(R.string.audio_list_heading_count, variantRows.size)
        adapter.notifyDataSetChanged()
    }

    private fun confirmResetAllSounds() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.audio_reset_all))
            .setMessage(getString(R.string.audio_reset_all_confirm))
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                player.stop()
                store.resetAllCustomSounds()
                audio = store.loadAudio()
                rebuildVariantList()
                TalkBackHelpers.announce(recycler, getString(R.string.audio_reset_all))
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showVariantOptions(row: SoundVariantRow) {
        val isMuted = row.entry.id in audio.mutedSoundIds
        val toggleLabel = getString(if (isMuted) R.string.audio_action_enable else R.string.audio_action_disable)
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions.add(getString(R.string.audio_action_add_new) to { openAddNewVariantDialog(row.entry) })
        actions.add(getString(R.string.audio_action_replace) to { startReplaceVariant(row) })
        actions.add(toggleLabel to { toggleMuteGroup(row.entry) })
        if (row.customFile != null) {
            actions.add(getString(R.string.audio_action_delete_variant) to { deleteSingleVariant(row) })
        }
        actions.add(getString(R.string.audio_action_restore) to { restoreGroupToDefault(row.entry) })

        val labels = actions.map { it.first }.toTypedArray()
        val title = if (row.customFile != null) {
            "${row.entry.titleVi} (${row.customFile.name})"
        } else {
            row.entry.titleVi
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(labels) { _, which ->
                actions.getOrNull(which)?.second?.invoke()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun openAddNewVariantDialog(initialEntry: SoundEntry) {
        addDialogSelectedGroupIdx = SoundCatalog.entries.indexOfFirst { it.id == initialEntry.id }.coerceAtLeast(0)
        addDialogPickedUri = null

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = TalkBackHelpers.dp(this@AudioSettingsActivity, 12)
            setPadding(pad, pad, pad, pad)
        }

        val groupRow = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.audio_add_select_group),
            SoundCatalog.entries[addDialogSelectedGroupIdx].titleVi
        ) {
            val groupLabels = SoundCatalog.entries.map { it.titleVi }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.audio_add_select_group))
                .setSingleChoiceItems(groupLabels, addDialogSelectedGroupIdx) { d, which ->
                    addDialogSelectedGroupIdx = which
                    val chosen = SoundCatalog.entries[which].titleVi
                    (box.getChildAt(0) as? Button)?.let { btn ->
                        TalkBackHelpers.updateValueRow(btn, getString(R.string.audio_add_select_group), chosen)
                        TalkBackHelpers.announce(btn, "Đã chọn biến thể $chosen")
                    }
                    d.dismiss()
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
        box.addView(groupRow)

        val fileRow = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.audio_add_pick_file),
            getString(R.string.audio_add_no_file_yet)
        ) {
            pickNewVariantFileLauncher.launch(arrayOf("audio/*"))
        }
        addDialogFileRow = fileRow
        box.addView(fileRow)

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.audio_add_dialog_title))
            .setView(box)
            .setNegativeButton(getString(R.string.cancel)) { d, _ ->
                addDialogPickedUri = null
                addDialogFileRow = null
                addDialogRef = null
                d.dismiss()
            }
            .setPositiveButton(getString(R.string.save), null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val uri = addDialogPickedUri
                if (uri == null) {
                    TalkBackHelpers.announce(fileRow, getString(R.string.audio_add_need_file))
                    return@setOnClickListener
                }
                val targetEntry = SoundCatalog.entries[addDialogSelectedGroupIdx]
                val savedFile = store.addCustomSoundVariant(targetEntry.id, uri)
                addDialogPickedUri = null
                addDialogFileRow = null
                addDialogRef = null
                dialog.dismiss()
                if (savedFile != null) {
                    rebuildVariantList()
                    TalkBackHelpers.announce(recycler, "${getString(R.string.audio_add_saved)} (${targetEntry.titleVi})")
                } else {
                    TalkBackHelpers.announce(recycler, getString(R.string.audio_error))
                }
            }
        }
        dialog.setOnDismissListener {
            addDialogFileRow = null
            addDialogRef = null
        }
        addDialogRef = dialog
        dialog.show()
    }

    private fun startReplaceVariant(row: SoundVariantRow) {
        pendingReplaceRow = row
        pickReplaceSoundLauncher.launch(arrayOf("audio/*"))
    }

    private fun deleteSingleVariant(row: SoundVariantRow) {
        val file = row.customFile ?: return
        player.stop()
        val ok = store.deleteCustomSoundVariant(row.entry.id, file)
        rebuildVariantList()
        TalkBackHelpers.announce(recycler, getString(if (ok) R.string.audio_variant_deleted else R.string.audio_error))
    }

    private fun toggleMuteGroup(entry: SoundEntry) {
        val updated = audio.mutedSoundIds.toMutableSet()
        if (entry.id in updated) updated.remove(entry.id) else updated.add(entry.id)
        audio = audio.copy(mutedSoundIds = updated)
        store.saveAudio(audio)
        rebuildVariantList()
    }

    private fun restoreGroupToDefault(entry: SoundEntry) {
        player.stop()
        store.removeCustomSound(entry.id)
        val updated = audio.mutedSoundIds - entry.id
        audio = audio.copy(mutedSoundIds = updated)
        store.saveAudio(audio)
        rebuildVariantList()
    }

    private fun rowStatusLabel(row: SoundVariantRow): String {
        return when {
            row.entry.id in audio.mutedSoundIds -> getString(R.string.audio_status_muted)
            row.customFile != null -> getString(R.string.audio_status_custom)
            else -> getString(R.string.audio_status_default)
        }
    }

    inner class VariantViewHolder(val button: Button) : RecyclerView.ViewHolder(button) {
        var addActionId: Int = View.NO_ID
        var replaceActionId: Int = View.NO_ID
        var toggleActionId: Int = View.NO_ID
        var deleteActionId: Int = View.NO_ID
        var restoreActionId: Int = View.NO_ID
    }

    inner class SoundVariantAdapter(
        private val items: List<SoundVariantRow>
    ) : RecyclerView.Adapter<VariantViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VariantViewHolder {
            val btn = Button(parent.context).apply {
                isAllCaps = false
                textSize = 16f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
                setPadding(
                    TalkBackHelpers.dp(context, 16),
                    TalkBackHelpers.dp(context, 12),
                    TalkBackHelpers.dp(context, 16),
                    TalkBackHelpers.dp(context, 12)
                )
                minHeight = TalkBackHelpers.dp(context, 52)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(
                        TalkBackHelpers.dp(context, 12),
                        TalkBackHelpers.dp(context, 4),
                        TalkBackHelpers.dp(context, 12),
                        TalkBackHelpers.dp(context, 4)
                    )
                }
            }
            return VariantViewHolder(btn)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VariantViewHolder, position: Int) {
            val row = items[position]
            val status = rowStatusLabel(row)
            val labelText = if (row.customFile != null) {
                "${row.entry.titleVi} — Biến thể ${row.variantIndex}/${row.variantTotal} (${row.customFile.name}) — $status"
            } else {
                "${row.entry.titleVi} — Mặc định (${row.entry.fileName}) — $status"
            }
            holder.button.text = labelText
            holder.button.contentDescription = labelText

            holder.button.setOnClickListener {
                val ttsVol = store.loadTts().volumePercent.coerceIn(0, 100)
                val maxInMatchSfx = (ttsVol - 20).coerceAtLeast(0)
                val effectiveVol = audio.effectsVolumePercent.coerceAtMost(maxInMatchSfx)
                val played = player.togglePreviewVariant(
                    row.uniqueKey,
                    row.entry,
                    row.customFile,
                    effectiveVol
                )
                if (!played) {
                    TalkBackHelpers.announce(holder.button, getString(R.string.audio_no_file))
                } else if (audio.effectsVolumePercent > effectiveVol) {
                    TalkBackHelpers.announce(
                        holder.button,
                        getString(R.string.audio_preview_capped_notice, effectiveVol, ttsVol)
                    )
                }
            }
            holder.button.setOnLongClickListener {
                showVariantOptions(row)
                true
            }

            if (holder.addActionId != View.NO_ID) {
                ViewCompat.removeAccessibilityAction(holder.button, holder.addActionId)
            }
            if (holder.replaceActionId != View.NO_ID) {
                ViewCompat.removeAccessibilityAction(holder.button, holder.replaceActionId)
            }
            if (holder.toggleActionId != View.NO_ID) {
                ViewCompat.removeAccessibilityAction(holder.button, holder.toggleActionId)
            }
            if (holder.deleteActionId != View.NO_ID) {
                ViewCompat.removeAccessibilityAction(holder.button, holder.deleteActionId)
                holder.deleteActionId = View.NO_ID
            }
            if (holder.restoreActionId != View.NO_ID) {
                ViewCompat.removeAccessibilityAction(holder.button, holder.restoreActionId)
            }

            holder.addActionId = ViewCompat.addAccessibilityAction(
                holder.button,
                getString(R.string.audio_action_add_new)
            ) { _, _ ->
                openAddNewVariantDialog(row.entry)
                true
            }

            holder.replaceActionId = ViewCompat.addAccessibilityAction(
                holder.button,
                getString(R.string.audio_action_replace)
            ) { _, _ ->
                startReplaceVariant(row)
                true
            }

            val toggleText = getString(
                if (row.entry.id in audio.mutedSoundIds) R.string.audio_action_enable else R.string.audio_action_disable
            )
            holder.toggleActionId = ViewCompat.addAccessibilityAction(holder.button, toggleText) { _, _ ->
                toggleMuteGroup(row.entry)
                true
            }

            if (row.customFile != null) {
                holder.deleteActionId = ViewCompat.addAccessibilityAction(
                    holder.button,
                    getString(R.string.audio_action_delete_variant)
                ) { _, _ ->
                    deleteSingleVariant(row)
                    true
                }
            }

            holder.restoreActionId = ViewCompat.addAccessibilityAction(
                holder.button,
                getString(R.string.audio_action_restore)
            ) { _, _ ->
                restoreGroupToDefault(row.entry)
                true
            }

            ViewCompat.replaceAccessibilityAction(
                holder.button,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                getString(R.string.audio_action_variant_options)
            ) { _, _ ->
                showVariantOptions(row)
                true
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (audio.muteInBackground) player.stop()
    }

    override fun onDestroy() {
        addDialogRef?.dismiss()
        player.release()
        super.onDestroy()
    }
}
