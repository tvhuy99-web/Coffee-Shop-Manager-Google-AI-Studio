package com.fma11y.football.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.fma11y.football.model.*
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class SettingsStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("fm_a11y_settings", Context.MODE_PRIVATE)

    private val allowedAudioExts = setOf("mp3", "wav", "ogg", "m4a", "flac")

    fun customSoundsDir(): File {
        return File(context.filesDir, "custom_sounds").apply { mkdirs() }
    }

    fun customSoundGroupDir(soundId: String): File {
        return File(customSoundsDir(), soundId)
    }

    fun savesDir(): File {
        return File(context.filesDir, "saves").apply { mkdirs() }
    }

    fun customSoundFiles(soundId: String): List<File> {
        val result = mutableListOf<File>()
        val groupDir = customSoundGroupDir(soundId)
        if (groupDir.isDirectory) {
            groupDir.listFiles().orEmpty()
                .filter { it.isFile && it.length() > 0L }
                .sortedBy { it.name.lowercase() }
                .forEach { result.add(it) }
        }
        customSoundsDir().listFiles().orEmpty()
            .filter { it.isFile && it.nameWithoutExtension.equals(soundId, ignoreCase = true) && it.length() > 0L }
            .forEach { result.add(it) }
        return result
    }

    fun customSoundFile(soundId: String): File? {
        return customSoundFiles(soundId).firstOrNull()
    }

    fun customSoundCount(soundId: String): Int {
        return customSoundFiles(soundId).size
    }

    fun totalCustomSoundCount(): Int {
        return SoundCatalog.entries.sumOf { customSoundCount(it.id) }
    }

    fun replaceCustomSound(soundId: String, sourceUri: Uri): Boolean {
        return try {
            removeCustomSound(soundId)
            val ext = resolveExtension(sourceUri)
            val groupDir = customSoundGroupDir(soundId).apply { mkdirs() }
            val target = File(groupDir, "$soundId.$ext")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return false
            target.length() > 0L
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "replaceCustomSound failed for $soundId", t)
            false
        }
    }

    fun resolveDisplayName(uri: Uri): String {
        val fromCursor = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        val raw = fromCursor?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "sound.wav"
        return raw.trim()
    }

    fun addCustomSoundVariant(soundId: String, sourceUri: Uri): File? {
        return try {
            val groupDir = customSoundGroupDir(soundId).apply { mkdirs() }
            val displayName = resolveDisplayName(sourceUri)
            val ext = displayName.substringAfterLast('.', "").lowercase().takeIf { it in allowedAudioExts }
                ?: resolveExtension(sourceUri)
            val baseRaw = displayName.substringBeforeLast('.').lowercase().replace(Regex("[^a-z0-9._-]"), "_").ifBlank { soundId }
            var candidate = File(groupDir, "$baseRaw.$ext")
            var suffix = 2
            while (candidate.exists()) {
                candidate = File(groupDir, "${baseRaw}_$suffix.$ext")
                suffix++
            }
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                candidate.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            if (candidate.length() <= 0L) {
                candidate.delete()
                return null
            }
            AppLogger.event("AUDIO", "add_variant", "group" to soundId, "file" to candidate.name, "bytes" to candidate.length())
            candidate
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "addCustomSoundVariant failed for $soundId", t)
            null
        }
    }

    fun replaceCustomSoundVariant(soundId: String, targetFile: File?, sourceUri: Uri): Boolean {
        if (targetFile == null) {
            return addCustomSoundVariant(soundId, sourceUri) != null
        }
        return try {
            val groupDir = customSoundGroupDir(soundId).apply { mkdirs() }
            val displayName = resolveDisplayName(sourceUri)
            val ext = displayName.substringAfterLast('.', "").lowercase().takeIf { it in allowedAudioExts }
                ?: resolveExtension(sourceUri)
            val baseRaw = displayName.substringBeforeLast('.').lowercase().replace(Regex("[^a-z0-9._-]"), "_").ifBlank { soundId }
            val temp = File(groupDir, ".tmp_${System.currentTimeMillis()}.$ext")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: return false
            if (temp.length() <= 0L) {
                temp.delete()
                return false
            }
            if (targetFile.exists()) targetFile.delete()
            var finalFile = File(groupDir, "$baseRaw.$ext")
            var suffix = 2
            while (finalFile.exists()) {
                finalFile = File(groupDir, "${baseRaw}_$suffix.$ext")
                suffix++
            }
            if (!temp.renameTo(finalFile)) {
                temp.copyTo(finalFile, overwrite = true)
                temp.delete()
            }
            AppLogger.event("AUDIO", "replace_variant", "group" to soundId, "old" to targetFile.name, "new" to finalFile.name)
            true
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "replaceCustomSoundVariant failed for $soundId", t)
            false
        }
    }

    fun deleteCustomSoundVariant(soundId: String, targetFile: File): Boolean {
        val ok = runCatching { targetFile.delete() }.getOrDefault(false)
        val groupDir = customSoundGroupDir(soundId)
        if (groupDir.isDirectory && groupDir.listFiles().isNullOrEmpty()) {
            groupDir.delete()
        }
        AppLogger.event("AUDIO", "delete_variant", "group" to soundId, "file" to targetFile.name, "ok" to ok)
        return ok
    }

    fun removeCustomSound(soundId: String) {
        val groupDir = customSoundGroupDir(soundId)
        if (groupDir.isDirectory) {
            groupDir.listFiles()?.forEach { it.delete() }
            groupDir.delete()
        }
        customSoundsDir().listFiles()?.forEach { file ->
            if (file.isFile && file.nameWithoutExtension.equals(soundId, ignoreCase = true)) {
                file.delete()
            }
        }
    }

    fun resetAllCustomSounds() {
        customSoundsDir().listFiles()?.forEach { file ->
            if (file.isDirectory) {
                file.listFiles()?.forEach { it.delete() }
            }
            file.delete()
        }
        val current = loadAudio()
        saveAudio(current.copy(mutedSoundIds = emptySet(), effectsVolumePercent = 80, enabled = true))
    }

    fun exportSoundPack(destinationUri: Uri): Boolean {
        return try {
            context.contentResolver.openOutputStream(destinationUri)?.use { os ->
                ZipOutputStream(os).use { zos ->
                    SoundCatalog.entries.forEach { entry ->
                        customSoundFiles(entry.id).forEach { file ->
                            zos.putNextEntry(ZipEntry("sounds/${entry.id}/${file.name}"))
                            file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                    val audio = loadAudio()
                    val manifest = buildString {
                        append("volume=").append(audio.effectsVolumePercent).append('\n')
                        append("muted=").append(audio.mutedSoundIds.joinToString(",")).append('\n')
                    }
                    zos.putNextEntry(ZipEntry("sound_pack.ini"))
                    zos.write(manifest.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            } ?: return false
            true
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "exportSoundPack failed", t)
            false
        }
    }

    fun importSoundPack(sourceUri: Uri): Int {
        return try {
            val validIds = SoundCatalog.entries.map { it.id }.toSet()
            var importedCount = 0
            val clearedGroups = mutableSetOf<String>()
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val rawName = File(entry.name).name
                            if (rawName.equals("sound_pack.ini", ignoreCase = true)) {
                                val text = zis.readBytes().toString(Charsets.UTF_8)
                                applySoundManifest(text, validIds)
                            } else {
                                val ext = rawName.substringAfterLast('.', "").lowercase()
                                if (ext in allowedAudioExts) {
                                    val parentFolder = File(entry.name).parentFile?.name?.lowercase()
                                    val groupId = when {
                                        parentFolder != null && parentFolder in validIds -> parentFolder
                                        else -> SoundCatalog.resolveGroupId(rawName)
                                    }
                                    if (groupId != null && groupId in validIds) {
                                        if (groupId !in clearedGroups) {
                                            removeCustomSound(groupId)
                                            clearedGroups.add(groupId)
                                        }
                                        val groupDir = customSoundGroupDir(groupId).apply { mkdirs() }
                                        val safeFileName = rawName.lowercase().replace(Regex("[^a-z0-9._-]"), "_")
                                        val out = File(groupDir, safeFileName)
                                        out.outputStream().use { zis.copyTo(it) }
                                        if (out.length() > 0L) importedCount++
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: return 0
            importedCount
        } catch (e: Exception) {
            AppLogger.e("SETTINGS", "importSoundPack failed", e)
            0
        }
    }

    private fun applySoundManifest(text: String, validIds: Set<String>) {
        var audio = loadAudio()
        text.lines().forEach { line ->
            val parts = line.split("=", limit = 2)
            if (parts.size == 2) {
                when (parts[0].trim()) {
                    "volume" -> parts[1].trim().toIntOrNull()?.let { v ->
                        audio = audio.copy(effectsVolumePercent = v.coerceIn(0, 100))
                    }
                    "muted" -> {
                        val muted = parts[1].split(",").map { it.trim() }.filter { it in validIds }.toSet()
                        audio = audio.copy(mutedSoundIds = muted)
                    }
                }
            }
        }
        saveAudio(audio)
    }

    private fun isCareerDbFileName(name: String): Boolean {
        return name.startsWith("fm_a11y_world_") || name.startsWith("fm_career_")
    }

    fun exportSavesArchive(destinationUri: Uri): Boolean {
        return try {
            // Flush WAL journals into main DB files before reading so snapshots are self-consistent.
            CareerWorldDb.checkpointActiveCareer()
            var archivedCount = 0
            val dataDir = context.applicationInfo.dataDir?.let { File(it) } ?: context.filesDir.parentFile
            val prefsDir = dataDir?.let { File(it, "shared_prefs") }
            val dbDir = dataDir?.let { File(it, "databases") }
            context.contentResolver.openOutputStream(destinationUri)?.use { os ->
                ZipOutputStream(os).use { zos ->
                    savesDir().listFiles().orEmpty().forEach { file ->
                        if (file.isFile) {
                            zos.putNextEntry(ZipEntry("saves/${file.name}"))
                            file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                            archivedCount++
                        }
                    }
                    prefsDir?.listFiles().orEmpty().forEach { file ->
                        if (file.isFile && file.name.startsWith("fm_a11y_") && file.name.endsWith(".xml")) {
                            zos.putNextEntry(ZipEntry("shared_prefs/${file.name}"))
                            file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                            archivedCount++
                        }
                    }
                    dbDir?.listFiles().orEmpty().forEach { file ->
                        if (file.isFile && isCareerDbFileName(file.name)) {
                            zos.putNextEntry(ZipEntry("databases/${file.name}"))
                            file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                            archivedCount++
                        }
                    }
                }
            } ?: return false
            archivedCount > 0
        } catch (e: Exception) {
            AppLogger.e("SETTINGS", "exportSavesArchive failed", e)
            false
        }
    }

    fun importSavesArchive(sourceUri: Uri): Boolean {
        val maxTotalBytes = 256L * 1024L * 1024L
        val maxEntries = 2000
        return try {
            // Close any live SQLite connection before overwriting database files on disk.
            CareerWorldDb.closeActiveCareer()
            var count = 0
            var totalBytes = 0L
            val restoredDbFiles = mutableSetOf<String>()
            val restoredSidecars = mutableSetOf<String>()
            val dataDir = context.applicationInfo.dataDir?.let { File(it) } ?: context.filesDir.parentFile
            val prefsDir = dataDir?.let { File(it, "shared_prefs").apply { mkdirs() } }
            val dbDir = dataDir?.let { File(it, "databases").apply { mkdirs() } }
            val savesRoot = savesDir().apply { mkdirs() }
            val buffer = ByteArray(16 * 1024)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (count >= maxEntries) {
                            throw IllegalStateException("ZIP archive exceeds maximum entry limit ($maxEntries)")
                        }
                        if (!entry.isDirectory) {
                            val rawName = entry.name.replace('\\', '/')
                            if (!rawName.contains("..") && !rawName.startsWith("/")) {
                                val safeName = File(rawName).name
                                if (safeName.isNotBlank() && !safeName.contains("..")) {
                                    val targetDir = when {
                                        rawName.startsWith("shared_prefs/") && safeName.startsWith("fm_a11y_") && safeName.endsWith(".xml") && prefsDir != null -> prefsDir
                                        rawName.startsWith("databases/") && isCareerDbFileName(safeName) && dbDir != null -> dbDir
                                        rawName.startsWith("saves/") -> savesRoot
                                        else -> null
                                    }
                                    if (targetDir != null) {
                                        val out = File(targetDir, safeName)
                                        val targetCanonical = targetDir.canonicalPath + File.separator
                                        if (!out.canonicalPath.startsWith(targetCanonical)) {
                                            throw SecurityException("Blocked ZIP path traversal entry: $rawName")
                                        }
                                        out.outputStream().use { os ->
                                            while (true) {
                                                val read = zis.read(buffer)
                                                if (read <= 0) break
                                                totalBytes += read
                                                if (totalBytes > maxTotalBytes) {
                                                    throw IllegalStateException("ZIP archive exceeds maximum uncompressed size")
                                                }
                                                os.write(buffer, 0, read)
                                            }
                                        }
                                        if (targetDir == dbDir) {
                                            if (safeName.endsWith(".db")) {
                                                restoredDbFiles.add(safeName)
                                            } else if (safeName.endsWith("-wal") || safeName.endsWith("-shm")) {
                                                restoredSidecars.add(safeName)
                                            }
                                        }
                                        count++
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: return false
            if (count > 0 && dbDir != null) {
                restoredDbFiles.forEach { dbName ->
                    val wal = "$dbName-wal"
                    val shm = "$dbName-shm"
                    if (wal !in restoredSidecars) File(dbDir, wal).delete()
                    if (shm !in restoredSidecars) File(dbDir, shm).delete()
                }
            }
            count > 0
        } catch (e: Exception) {
            AppLogger.e("SETTINGS", "importSavesArchive failed", e)
            false
        }
    }

    private fun resolveExtension(uri: Uri): String {
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        return when {
            mime.contains("wav") -> "wav"
            mime.contains("ogg") -> "ogg"
            mime.contains("mp4") || mime.contains("m4a") -> "m4a"
            mime.contains("flac") -> "flac"
            else -> "mp3"
        }
    }

    fun loadTts(): TtsSettings = TtsSettings(
        enginePackage = prefs.getString("tts_engine", "") ?: "",
        languageTag = prefs.getString("tts_lang", "vi-VN") ?: "vi-VN",
        voiceName = prefs.getString("tts_voice", "") ?: "",
        volumePercent = prefs.getInt("tts_volume", 100),
        rateFloat = prefs.getFloat("tts_rate", 1.0f),
        pitchFloat = prefs.getFloat("tts_pitch", 1.0f)
    )

    fun saveTts(value: TtsSettings) {
        AppLogger.event("SETTINGS", "save_tts", "lang" to value.languageTag, "rate" to value.rateFloat, "pitch" to value.pitchFloat, "vol" to value.volumePercent)
        prefs.edit()
            .putString("tts_engine", value.enginePackage)
            .putString("tts_lang", value.languageTag)
            .putString("tts_voice", value.voiceName)
            .putInt("tts_volume", value.volumePercent.coerceIn(0, 100))
            .putFloat("tts_rate", value.rateFloat.coerceIn(0.5f, 3.0f))
            .putFloat("tts_pitch", value.pitchFloat.coerceIn(0.5f, 2.0f))
            .apply()
    }

    fun loadAudio(): AudioSettings = AudioSettings(
        enabled = prefs.getBoolean("audio_enabled", true),
        uiEarconsEnabled = prefs.getBoolean("audio_earcons", true),
        muteInBackground = prefs.getBoolean("audio_mute_bg", true),
        effectsVolumePercent = prefs.getInt("audio_volume", 80),
        mutedSoundIds = prefs.getStringSet("audio_muted_ids", emptySet())?.toSet() ?: emptySet()
    )

    fun saveAudio(value: AudioSettings) {
        AppLogger.event("SETTINGS", "save_audio", "enabled" to value.enabled, "vol" to value.effectsVolumePercent, "muteBg" to value.muteInBackground, "muted" to value.mutedSoundIds.size)
        prefs.edit()
            .putBoolean("audio_enabled", value.enabled)
            .putBoolean("audio_earcons", value.uiEarconsEnabled)
            .putBoolean("audio_mute_bg", value.muteInBackground)
            .putInt("audio_volume", value.effectsVolumePercent.coerceIn(0, 100))
            .putStringSet("audio_muted_ids", value.mutedSoundIds)
            .apply()
    }

    fun loadData(): DataSettings = DataSettings(
        baseDataUri = prefs.getString("data_base_uri", "") ?: "",
        defaultSeason = prefs.getString("data_season", "2026/27") ?: "2026/27",
        databaseSize = DatabaseSize.fromKey(prefs.getString("data_db_size", null)),
        autoSave = AutoSaveInterval.fromKey(prefs.getString("data_autosave", null)),
        keepThreeBackups = prefs.getBoolean("data_backups", true),
        lastSaveLabel = prefs.getString("data_last_save", "") ?: ""
    )

    fun saveData(value: DataSettings) {
        AppLogger.event("SETTINGS", "save_data", "season" to value.defaultSeason, "dbSize" to value.databaseSize.key, "autoSave" to value.autoSave.key)
        prefs.edit()
            .putString("data_base_uri", value.baseDataUri)
            .putString("data_season", value.defaultSeason)
            .putString("data_db_size", value.databaseSize.key)
            .putString("data_autosave", value.autoSave.key)
            .putBoolean("data_backups", value.keepThreeBackups)
            .putString("data_last_save", value.lastSaveLabel)
            .apply()
    }

    fun loadMatch(): MatchSettings = MatchSettings(
        commentaryLevel = CommentaryLevel.fromKey(prefs.getString("match_comm_level", null)),
        waitOnSound = prefs.getBoolean("match_wait_sound", true),
        pauseMinorInjury = prefs.getBoolean("match_pause_minor_injury", true),
        keepScreenOn = prefs.getBoolean("match_keep_screen_on", true),
        fasterEmptyDays = prefs.getBoolean("match_faster_days", true)
    )

    fun saveMatch(value: MatchSettings) {
        AppLogger.event("SETTINGS", "save_match", "level" to value.commentaryLevel.key, "waitSound" to value.waitOnSound, "pauseMinor" to value.pauseMinorInjury)
        prefs.edit()
            .putString("match_comm_level", value.commentaryLevel.key)
            .putBoolean("match_wait_sound", value.waitOnSound)
            .putBoolean("match_pause_minor_injury", value.pauseMinorInjury)
            .putBoolean("match_keep_screen_on", value.keepScreenOn)
            .putBoolean("match_faster_days", value.fasterEmptyDays)
            .apply()
    }

    fun loadGameplay(): GameplaySettings = GameplaySettings(
        currency = CurrencyUnit.fromKey(prefs.getString("gp_currency", null)),
        wagePeriod = WagePeriod.fromKey(prefs.getString("gp_wage_period", null)),
        profileReadMode = ProfileReadMode.fromKey(prefs.getString("gp_profile_mode", null)),
        attributeMasking = prefs.getBoolean("gp_attr_masking", true),
        changingRules = prefs.getBoolean("gp_changing_rules", true),
        hideInternationalNews = prefs.getBoolean("gp_hide_intl_news", false),
        hideLinkedTransferNews = prefs.getBoolean("gp_hide_linked_news", false),
        ratingDecimals = prefs.getBoolean("gp_rating_decimals", true),
        showCleanSheets = prefs.getBoolean("gp_clean_sheets", true),
        showScoutRating = prefs.getBoolean("gp_scout_rating", true)
    )

    fun saveGameplay(value: GameplaySettings) {
        AppLogger.event("SETTINGS", "save_gameplay", "currency" to value.currency.key, "mask" to value.attributeMasking, "profile" to value.profileReadMode.key)
        prefs.edit()
            .putString("gp_currency", value.currency.key)
            .putString("gp_wage_period", value.wagePeriod.key)
            .putString("gp_profile_mode", value.profileReadMode.key)
            .putBoolean("gp_attr_masking", value.attributeMasking)
            .putBoolean("gp_changing_rules", value.changingRules)
            .putBoolean("gp_hide_intl_news", value.hideInternationalNews)
            .putBoolean("gp_hide_linked_news", value.hideLinkedTransferNews)
            .putBoolean("gp_rating_decimals", value.ratingDecimals)
            .putBoolean("gp_clean_sheets", value.showCleanSheets)
            .putBoolean("gp_scout_rating", value.showScoutRating)
            .apply()
    }

    fun resetAll() {
        prefs.edit().clear().apply()
        resetAllCustomSounds()
    }
}
