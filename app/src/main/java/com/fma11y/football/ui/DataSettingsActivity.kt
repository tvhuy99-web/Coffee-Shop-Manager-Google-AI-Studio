package com.fma11y.football.ui

import android.content.Intent
import android.net.Uri
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.documentfile.provider.DocumentFile
import com.fma11y.football.R
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.model.AutoSaveInterval
import com.fma11y.football.model.DataSettings
import com.fma11y.football.model.DatabaseSize
import com.fma11y.football.model.SoundCatalog

class DataSettingsActivity : BaseScreenActivity() {
    private var data = DataSettings()
    private lateinit var baseDirBtn: Button
    private lateinit var seasonBtn: Button
    private lateinit var dbSizeBtn: Button
    private lateinit var autoSaveBtn: Button

    private val pickBaseDirLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            data = data.copy(baseDataUri = uri.toString())
            store.saveData(data)
            TalkBackHelpers.updateValueRow(baseDirBtn, getString(R.string.data_base_folder), formatDirLabel(uri))
        }
    }

    private val exportSaveLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            val ok = store.exportSavesArchive(uri)
            TalkBackHelpers.announce(contentLayout, getString(if (ok) R.string.data_save_exported else R.string.audio_error))
        }
    }

    private val importSaveLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val ok = store.importSavesArchive(uri)
            TalkBackHelpers.announce(contentLayout, getString(if (ok) R.string.data_save_imported else R.string.audio_error))
        }
    }

    override fun screenTitle(): String = getString(R.string.settings_data)

    override fun buildContent(container: LinearLayout) {
        data = store.loadData()

        val dirLabel = if (data.baseDataUri.isBlank()) {
            getString(R.string.data_not_selected)
        } else {
            formatDirLabel(Uri.parse(data.baseDataUri))
        }
        baseDirBtn = TalkBackHelpers.makeValueRow(this, getString(R.string.data_base_folder), dirLabel) {
            pickBaseDirLauncher.launch(null)
        }
        container.addView(baseDirBtn)

        seasonBtn = TalkBackHelpers.makeValueRow(this, getString(R.string.data_season), data.defaultSeason) {
            pickSeason()
        }
        container.addView(seasonBtn)

        dbSizeBtn = TalkBackHelpers.makeValueRow(this, getString(R.string.data_db_size), data.databaseSize.labelVi) {
            pickDbSize()
        }
        container.addView(dbSizeBtn)

        autoSaveBtn = TalkBackHelpers.makeValueRow(this, getString(R.string.data_autosave), data.autoSave.labelVi) {
            pickAutoSave()
        }
        container.addView(autoSaveBtn)

        container.addView(
            TalkBackHelpers.makeSwitchRow(this, getString(R.string.data_backups), data.keepThreeBackups) { checked ->
                data = data.copy(keepThreeBackups = checked)
                store.saveData(data)
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.data_export_save), R.color.bg_surface) {
                exportSaveLauncher.launch("fm-a11y-saves.zip")
            }
        )

        container.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.data_import_save), R.color.bg_surface) {
                importSaveLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
            }
        )
    }

    private fun pickSeason() {
        val seasons = SoundCatalog.availableSeasons
        val current = seasons.indexOf(data.defaultSeason).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.data_season))
            .setSingleChoiceItems(seasons.toTypedArray(), current) { dialog, which ->
                data = data.copy(defaultSeason = seasons[which])
                store.saveData(data)
                TalkBackHelpers.updateValueRow(seasonBtn, getString(R.string.data_season), data.defaultSeason)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickDbSize() {
        val values = DatabaseSize.entries
        val labels = values.map { it.labelVi }.toTypedArray()
        val current = values.indexOf(data.databaseSize).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.data_db_size))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                data = data.copy(databaseSize = values[which])
                store.saveData(data)
                TalkBackHelpers.updateValueRow(dbSizeBtn, getString(R.string.data_db_size), data.databaseSize.labelVi)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun pickAutoSave() {
        val values = AutoSaveInterval.entries
        val labels = values.map { it.labelVi }.toTypedArray()
        val current = values.indexOf(data.autoSave).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.data_autosave))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                data = data.copy(autoSave = values[which])
                store.saveData(data)
                TalkBackHelpers.updateValueRow(autoSaveBtn, getString(R.string.data_autosave), data.autoSave.labelVi)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun formatDirLabel(uri: Uri): String {
        val doc = DocumentFile.fromTreeUri(this, uri)
        return doc?.name ?: uri.lastPathSegment ?: getString(R.string.data_not_selected)
    }
}
