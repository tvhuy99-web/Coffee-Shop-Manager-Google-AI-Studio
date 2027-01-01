package com.fma11y.football.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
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

class AudioSettingsActivity : AppCompatActivity() {
    private lateinit var store: SettingsStore
    private lateinit var player: SoundPreviewPlayer
    private lateinit var audio: AudioSettings
    private lateinit var recycler: RecyclerView
    private lateinit var adapter: SoundAdapter
    private var pendingReplaceSoundId: String? = null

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
                adapter.notifyItemRangeChanged(0, SoundCatalog.entries.size)
                TalkBackHelpers.announce(recycler, getString(R.string.audio_imported_count, count))
            } else {
                TalkBackHelpers.announce(recycler, getString(R.string.audio_error))
            }
        }
    }

    private val pickSingleSoundLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val id = pendingReplaceSoundId
        pendingReplaceSoundId = null
        if (uri != null && id != null) {
            val ok = store.replaceCustomSound(id, uri)
            val idx = SoundCatalog.entries.indexOfFirst { it.id == id }
            if (ok && idx >= 0) adapter.notifyItemChanged(idx)
            TalkBackHelpers.announce(recycler, getString(if (ok) R.string.audio_imported else R.string.audio_error))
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
            formatValue = { "$it%" }
        ) { value ->
            audio = audio.copy(effectsVolumePercent = value)
            store.saveAudio(audio)
        }
        root.addView(volumeSlider.container)

        root.addView(TalkBackHelpers.makeHeading(this, getString(R.string.audio_list_heading), 18f))

        adapter = SoundAdapter(SoundCatalog.entries)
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
    }

    private fun confirmResetAllSounds() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.audio_reset_all))
            .setMessage(getString(R.string.audio_reset_all_confirm))
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                player.stop()
                store.resetAllCustomSounds()
                audio = store.loadAudio()
                adapter.notifyItemRangeChanged(0, SoundCatalog.entries.size)
                TalkBackHelpers.announce(recycler, getString(R.string.audio_reset_all))
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showSoundOptions(entry: SoundEntry, position: Int) {
        val isMuted = entry.id in audio.mutedSoundIds
        val toggleLabel = getString(if (isMuted) R.string.audio_action_enable else R.string.audio_action_disable)
        val options = arrayOf(
            getString(R.string.audio_action_replace),
            toggleLabel,
            getString(R.string.audio_action_restore)
        )
        AlertDialog.Builder(this)
            .setTitle(entry.titleVi)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> startReplaceSound(entry)
                    1 -> toggleMuteSound(entry, position)
                    2 -> restoreSingleSound(entry, position)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun startReplaceSound(entry: SoundEntry) {
        pendingReplaceSoundId = entry.id
        pickSingleSoundLauncher.launch(arrayOf("audio/*"))
    }

    private fun toggleMuteSound(entry: SoundEntry, position: Int) {
        val updated = audio.mutedSoundIds.toMutableSet()
        if (entry.id in updated) updated.remove(entry.id) else updated.add(entry.id)
        audio = audio.copy(mutedSoundIds = updated)
        store.saveAudio(audio)
        adapter.notifyItemChanged(position)
    }

    private fun restoreSingleSound(entry: SoundEntry, position: Int) {
        player.stop()
        store.removeCustomSound(entry.id)
        val updated = audio.mutedSoundIds - entry.id
        audio = audio.copy(mutedSoundIds = updated)
        store.saveAudio(audio)
        adapter.notifyItemChanged(position)
    }

    private fun statusLabel(entry: SoundEntry): String {
        val customCount = store.customSoundCount(entry.id)
        return when {
            entry.id in audio.mutedSoundIds -> getString(R.string.audio_status_muted)
            customCount > 1 -> getString(R.string.audio_status_custom_multi, customCount)
            customCount == 1 -> getString(R.string.audio_status_custom)
            else -> getString(R.string.audio_status_default)
        }
    }

    inner class SoundViewHolder(val button: Button) : RecyclerView.ViewHolder(button) {
        var replaceActionId: Int = View.NO_ID
        var toggleActionId: Int = View.NO_ID
        var restoreActionId: Int = View.NO_ID
    }

    inner class SoundAdapter(private val items: List<SoundEntry>) : RecyclerView.Adapter<SoundViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SoundViewHolder {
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
            return SoundViewHolder(btn)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: SoundViewHolder, position: Int) {
            val entry = items[position]
            val status = statusLabel(entry)
            holder.button.text = "${entry.titleVi} — $status"
            holder.button.contentDescription = "${entry.titleVi}, $status"
            holder.button.setOnClickListener {
                val played = player.togglePreview(entry, audio.effectsVolumePercent)
                if (!played) {
                    TalkBackHelpers.announce(holder.button, getString(R.string.audio_no_file))
                }
            }
            holder.button.setOnLongClickListener {
                showSoundOptions(entry, holder.bindingAdapterPosition)
                true
            }

            if (holder.replaceActionId != View.NO_ID) {
                ViewCompat.removeAccessibilityAction(holder.button, holder.replaceActionId)
            }
            if (holder.toggleActionId != View.NO_ID) {
                ViewCompat.removeAccessibilityAction(holder.button, holder.toggleActionId)
            }
            if (holder.restoreActionId != View.NO_ID) {
                ViewCompat.removeAccessibilityAction(holder.button, holder.restoreActionId)
            }

            holder.replaceActionId = ViewCompat.addAccessibilityAction(
                holder.button,
                getString(R.string.audio_action_replace)
            ) { _, _ ->
                startReplaceSound(entry)
                true
            }

            val toggleText = getString(
                if (entry.id in audio.mutedSoundIds) R.string.audio_action_enable else R.string.audio_action_disable
            )
            holder.toggleActionId = ViewCompat.addAccessibilityAction(holder.button, toggleText) { _, _ ->
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) toggleMuteSound(entry, pos)
                true
            }

            holder.restoreActionId = ViewCompat.addAccessibilityAction(
                holder.button,
                getString(R.string.audio_action_restore)
            ) { _, _ ->
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) restoreSingleSound(entry, pos)
                true
            }

            ViewCompat.replaceAccessibilityAction(
                holder.button,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                getString(R.string.settings_audio)
            ) { _, _ ->
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) showSoundOptions(entry, pos)
                true
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (audio.muteInBackground) player.stop()
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }
}
