package com.fma11y.football.ui

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.model.TtsSettings
import java.util.Locale

class TtsSettingsActivity : BaseScreenActivity() {
    private var draft = TtsSettings()
    private var tts: TextToSpeech? = null
    private var engines: List<TextToSpeech.EngineInfo> = emptyList()
    private var languages: List<Locale> = emptyList()
    private var voices: List<Voice> = emptyList()

    private lateinit var engineBtn: Button
    private lateinit var languageBtn: Button
    private lateinit var voiceBtn: Button
    private lateinit var rateBtn: Button

    override fun screenTitle(): String = getString(R.string.settings_tts)
    override fun showBackButton(): Boolean = false

    override fun buildContent(container: LinearLayout) {
        draft = store.loadTts()

        engineBtn = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.tts_engine),
            draft.enginePackage.ifBlank { getString(R.string.tts_default_option) }
        ) { pickEngine() }
        container.addView(engineBtn)

        languageBtn = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.tts_language),
            displayLanguage(draft.languageTag)
        ) { pickLanguage() }
        container.addView(languageBtn)

        voiceBtn = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.tts_voice),
            draft.voiceName.ifBlank { getString(R.string.tts_default_option) }
        ) { pickVoice() }
        container.addView(voiceBtn)

        val volumeSlider = TalkBackHelpers.makeSliderRow(
            context = this,
            title = getString(R.string.tts_volume),
            max = 100,
            initialProgress = draft.volumePercent,
            formatValue = { "$it%" }
        ) { draft = draft.copy(volumePercent = it) }
        container.addView(volumeSlider.container)

        rateBtn = TalkBackHelpers.makeValueRow(
            this,
            getString(R.string.tts_rate),
            "${(draft.rateFloat * 100f).toInt()}%"
        ) { pickSpeechRate() }
        container.addView(rateBtn)

        val pitchInitial = ((draft.pitchFloat - 0.5f) / 0.1f).toInt().coerceIn(0, 15)
        val pitchSlider = TalkBackHelpers.makeSliderRow(
            context = this,
            title = getString(R.string.tts_pitch),
            max = 15,
            initialProgress = pitchInitial,
            formatValue = { String.format(Locale.US, "%.1fx", 0.5f + it * 0.1f) }
        ) { draft = draft.copy(pitchFloat = 0.5f + it * 0.1f) }
        container.addView(pitchSlider.container)

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    TalkBackHelpers.dp(this@TtsSettingsActivity, 8),
                    TalkBackHelpers.dp(this@TtsSettingsActivity, 14),
                    TalkBackHelpers.dp(this@TtsSettingsActivity, 8),
                    TalkBackHelpers.dp(this@TtsSettingsActivity, 12)
                )
            }
        }

        val testBtn = TalkBackHelpers.makeActionButton(this, getString(R.string.tts_test), R.color.bg_button) {
            speakSample()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 0, 4, 0)
            }
        }

        val cancelBtn = TalkBackHelpers.makeActionButton(this, getString(R.string.cancel), R.color.bg_button) {
            finish()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 0, 4, 0)
            }
        }

        val saveBtn = TalkBackHelpers.makeActionButton(this, getString(R.string.save), R.color.bg_button_primary) {
            store.saveTts(draft)
            TalkBackHelpers.announce(container, getString(R.string.tts_saved))
            finish()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 0, 4, 0)
            }
        }

        actionsRow.addView(testBtn)
        actionsRow.addView(cancelBtn)
        actionsRow.addView(saveBtn)
        container.addView(actionsRow)

        initTts(draft.enginePackage)
    }

    private fun initTts(enginePkg: String) {
        tts?.shutdown()
        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                if (isFinishing || isDestroyed) return@OnInitListener
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    refreshTtsMetadata()
                }
            }
        }
        tts = if (enginePkg.isBlank()) {
            TextToSpeech(this, listener)
        } else {
            TextToSpeech(this, listener, enginePkg)
        }
    }

    private fun refreshTtsMetadata() {
        if (isFinishing || isDestroyed) return
        val instance = tts ?: return
        engines = instance.engines.orEmpty()
        val engineLabel = engines.firstOrNull { it.name == draft.enginePackage }?.label
            ?: draft.enginePackage.ifBlank { getString(R.string.tts_default_option) }
        TalkBackHelpers.updateValueRow(engineBtn, getString(R.string.tts_engine), engineLabel)

        val allVoices = instance.voices.orEmpty().toList()
        languages = allVoices.map { it.locale }.distinctBy { it.toLanguageTag() }.sortedWith(
            compareByDescending<Locale> { it.language == "vi" }.thenBy { it.getDisplayName(Locale("vi", "VN")) }
        )
        updateVoicesForLanguage()
    }

    private fun updateVoicesForLanguage() {
        if (isFinishing || isDestroyed) return
        val instance = tts ?: return
        val selectedLocale = Locale.forLanguageTag(draft.languageTag)
        voices = instance.voices.orEmpty()
            .filter { it.locale.language == selectedLocale.language }
            .sortedBy { it.name }
        TalkBackHelpers.updateValueRow(languageBtn, getString(R.string.tts_language), displayLanguage(draft.languageTag))
        val voiceLabel = draft.voiceName.ifBlank { getString(R.string.tts_default_option) }
        TalkBackHelpers.updateValueRow(voiceBtn, getString(R.string.tts_voice), voiceLabel)
    }

    private fun pickEngine() {
        val labels = listOf(getString(R.string.tts_default_option)) + engines.map { it.label }
        val pkgs = listOf("") + engines.map { it.name }
        val current = pkgs.indexOf(draft.enginePackage).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.tts_engine))
            .setSingleChoiceItems(labels.toTypedArray(), current) { dialog, which ->
                draft = draft.copy(enginePackage = pkgs[which], voiceName = "")
                initTts(draft.enginePackage)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickLanguage() {
        if (languages.isEmpty()) return
        val labels = languages.map { it.getDisplayName(Locale("vi", "VN")) }
        val tags = languages.map { it.toLanguageTag() }
        val current = tags.indexOfFirst { it.equals(draft.languageTag, ignoreCase = true) }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.tts_language))
            .setSingleChoiceItems(labels.toTypedArray(), current) { dialog, which ->
                draft = draft.copy(languageTag = tags[which], voiceName = "")
                updateVoicesForLanguage()
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickVoice() {
        val labels = listOf(getString(R.string.tts_default_option)) + voices.map { it.name }
        val names = listOf("") + voices.map { it.name }
        val current = names.indexOf(draft.voiceName).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.tts_voice))
            .setSingleChoiceItems(labels.toTypedArray(), current) { dialog, which ->
                draft = draft.copy(voiceName = names[which])
                updateVoicesForLanguage()
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickSpeechRate() {
        val steps = (50..300 step 10).toList()
        val labels = steps.map { "$it%" }.toTypedArray()
        val currentPct = ((draft.rateFloat * 100f).toInt() / 10) * 10
        val currentIdx = steps.indexOf(currentPct.coerceIn(50, 300)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.tts_rate))
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val pct = steps[which]
                draft = draft.copy(rateFloat = pct / 100f)
                TalkBackHelpers.updateValueRow(rateBtn, getString(R.string.tts_rate), "$pct%")
                TalkBackHelpers.announce(rateBtn, "Đã chọn tốc độ $pct%")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun speakSample() {
        val instance = tts ?: return
        instance.language = Locale.forLanguageTag(draft.languageTag)
        if (draft.voiceName.isNotBlank()) {
            voices.firstOrNull { it.name == draft.voiceName }?.let { instance.voice = it }
        }
        instance.setSpeechRate(draft.rateFloat)
        instance.setPitch(draft.pitchFloat)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, draft.volumePercent / 100f)
        }
        instance.speak(getString(R.string.tts_sample_text), TextToSpeech.QUEUE_FLUSH, params, "tts_sample")
    }

    private fun displayLanguage(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        val name = locale.getDisplayName(Locale("vi", "VN"))
        return name.ifBlank { tag }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
