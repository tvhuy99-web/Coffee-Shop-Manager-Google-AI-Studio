package com.fma11y.football.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import com.fma11y.football.model.NationMeta
import com.fma11y.football.model.PlayerDbStats
import com.fma11y.football.model.PlayerDetail
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.PositionFormatter
import com.fma11y.football.model.StaffAttributes12
import com.fma11y.football.model.StaffProfile
import com.fma11y.football.model.StaffRoleCategory
import com.fma11y.football.model.StaffSummary
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

object PlayerDatabase {
    private const val DB_FILE_NAME = "fm2026.db"
    private const val ASSET_GZ_PATH = "data/2026/fm2026.db.bin"
    private const val DB_SCHEMA_VERSION = 2

    @Volatile
    private var db: SQLiteDatabase? = null

    fun ensureReady(context: Context): SQLiteDatabase {
        db?.let { if (it.isOpen) return it }
        synchronized(this) {
            db?.let { if (it.isOpen) return it }
            val appCtx = context.applicationContext
            val targetFile = appCtx.getDatabasePath(DB_FILE_NAME)
            val prefs = appCtx.getSharedPreferences("fm_a11y_db_meta", Context.MODE_PRIVATE)
            val installedVer = prefs.getInt("fm2026_ver", 0)

            if (!targetFile.exists() || targetFile.length() == 0L || installedVer != DB_SCHEMA_VERSION) {
                val extractStart = SystemClock.elapsedRealtime()
                targetFile.parentFile?.mkdirs()
                val tmpFile = File(targetFile.parentFile, "$DB_FILE_NAME.tmp")
                appCtx.assets.open(ASSET_GZ_PATH).use { raw ->
                    GZIPInputStream(raw).use { gz ->
                        FileOutputStream(tmpFile).use { out ->
                            gz.copyTo(out, 32768)
                        }
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                prefs.edit().putInt("fm2026_ver", DB_SCHEMA_VERSION).apply()
                val extractMs = SystemClock.elapsedRealtime() - extractStart
                AppLogger.metric("DB", "extract_fm2026_ms", "${extractMs}ms (${targetFile.length()} bytes)")
            }

            val openStart = SystemClock.elapsedRealtime()
            val opened = SQLiteDatabase.openDatabase(
                targetFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
            val openMs = SystemClock.elapsedRealtime() - openStart
            AppLogger.metric("DB", "open_fm2026_ms", "${openMs}ms")
            db = opened
            return opened
        }
    }

    fun getStats(context: Context): PlayerDbStats {
        val database = ensureReady(context)
        val total = querySingleInt(database, "SELECT COUNT(*) FROM people")
        val players = querySingleInt(database, "SELECT COUNT(*) FROM people WHERE is_player = 1")
        val staff = querySingleInt(database, "SELECT COUNT(*) FROM people WHERE is_staff = 1")
        return PlayerDbStats(total, players, staff)
    }

    fun getSquadForClub(context: Context, clubId: Int): List<PlayerSummary> {
        return getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
    }

    fun getSquadForClubByTier(context: Context, clubId: Int, tier: String): List<PlayerSummary> {
        val cleanTier = when (tier) {
            CareerWorldDb.TIER_U21 -> CareerWorldDb.TIER_U21
            CareerWorldDb.TIER_U18 -> CareerWorldDb.TIER_U18
            else -> CareerWorldDb.TIER_FIRST
        }
        val database = ensureReady(context)
        val overrides = CareerWorldDb.loadSquadTierOverrides()
        val personOverrides = CareerWorldDb.loadPersonOverridesMap()
        val byId = LinkedHashMap<Int, PlayerSummary>()

        database.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM people WHERE club_id = ? AND is_player = 1 ORDER BY ca DESC, second_name ASC",
            arrayOf(clubId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                val pov = personOverrides[id]
                if (pov != null && (pov.retired || pov.clubId != clubId)) continue
                val ov = overrides[id]
                val effectiveTier = ov?.first ?: CareerWorldDb.TIER_FIRST
                val matchFitU21 = ov?.second == true
                val include = effectiveTier == cleanTier ||
                    (cleanTier == CareerWorldDb.TIER_U21 && effectiveTier == CareerWorldDb.TIER_FIRST && matchFitU21)
                if (!include) continue
                val common = c.getString(3)
                val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                val posBlob = c.getBlob(12)
                byId[id] = PlayerSummary(
                    id = id,
                    displayName = full,
                    birthYear = c.getInt(4),
                    nationId = c.getInt(5),
                    clubId = pov?.clubId ?: c.getInt(6),
                    squadNumber = c.getInt(7),
                    ca = pov?.ca ?: c.getInt(8),
                    pa = pov?.pa ?: c.getInt(9),
                    wage = pov?.wage ?: c.getInt(10),
                    value = pov?.value ?: c.getInt(11),
                    positionLabelVi = PositionFormatter.formatPosition(posBlob)
                )
            }
        }

        val incomingIds = personOverrides.values
            .filter { !it.retired && it.isPlayer && it.clubId == clubId && !byId.containsKey(it.personId) }
            .map { it.personId }
        if (incomingIds.isNotEmpty()) {
            val ph = incomingIds.joinToString(",") { "?" }
            val args = incomingIds.map { it.toString() }.toTypedArray()
            database.rawQuery(
                "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM people WHERE id IN ($ph)",
                args
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getInt(0)
                    val pov = personOverrides[id] ?: continue
                    val ov = overrides[id]
                    val effectiveTier = ov?.first ?: CareerWorldDb.TIER_FIRST
                    val matchFitU21 = ov?.second == true
                    val include = effectiveTier == cleanTier ||
                        (cleanTier == CareerWorldDb.TIER_U21 && effectiveTier == CareerWorldDb.TIER_FIRST && matchFitU21)
                    if (!include) continue
                    val common = c.getString(3)
                    val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                    val posBlob = c.getBlob(12)
                    byId[id] = PlayerSummary(
                        id = id,
                        displayName = full,
                        birthYear = c.getInt(4),
                        nationId = c.getInt(5),
                        clubId = pov.clubId,
                        squadNumber = c.getInt(7),
                        ca = pov.ca,
                        pa = pov.pa,
                        wage = pov.wage,
                        value = pov.value,
                        positionLabelVi = PositionFormatter.formatPosition(posBlob)
                    )
                }
            }
        }

        val genTier = CareerWorldDb.getGeneratedSquadForClub(clubId, cleanTier)
        for (p in genTier) {
            byId[p.id] = p
        }
        if (cleanTier == CareerWorldDb.TIER_U21) {
            val genFirst = CareerWorldDb.getGeneratedSquadForClub(clubId, CareerWorldDb.TIER_FIRST)
            for (p in genFirst) {
                if (overrides[p.id]?.second == true) {
                    byId[p.id] = p
                }
            }
        }

        val list = byId.values.sortedWith(
            compareByDescending<PlayerSummary> { it.ca }.thenBy { it.displayName }
        )
        AppLogger.metric("DB", "squad_club_${clubId}_$cleanTier", "${list.size} players")
        return list
    }

    fun getStaffForClub(context: Context, clubId: Int): List<StaffSummary> {
        val database = ensureReady(context)
        val overrides = CareerWorldDb.getStaffClubOverrides()
        val list = mutableListOf<StaffSummary>()
        val seenIds = HashSet<Int>()
        database.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, wage FROM people WHERE club_id = ? AND is_staff = 1 ORDER BY ca DESC, second_name ASC",
            arrayOf(clubId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                val ovClub = overrides[id]
                if (ovClub != null && ovClub != clubId) continue
                val common = c.getString(3)
                val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                seenIds.add(id)
                list.add(
                    StaffSummary(
                        id = id,
                        displayName = full,
                        birthYear = c.getInt(4),
                        nationId = c.getInt(5),
                        clubId = clubId,
                        jobVi = PositionFormatter.formatJobVi(c.getString(7)),
                        ca = c.getInt(8),
                        wage = c.getInt(9)
                    )
                )
            }
        }
        val incomingIds = overrides.filterValues { it == clubId }.keys.filter { it !in seenIds }
        if (incomingIds.isNotEmpty()) {
            val placeholders = incomingIds.joinToString(",") { "?" }
            database.rawQuery(
                "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, wage FROM people WHERE id IN ($placeholders)",
                incomingIds.map { it.toString() }.toTypedArray()
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getInt(0)
                    val common = c.getString(3)
                    val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                    list.add(
                        StaffSummary(
                            id = id,
                            displayName = full,
                            birthYear = c.getInt(4),
                            nationId = c.getInt(5),
                            clubId = clubId,
                            jobVi = PositionFormatter.formatJobVi(c.getString(7)),
                            ca = c.getInt(8),
                            wage = c.getInt(9)
                        )
                    )
                }
            }
        }
        val gen = CareerWorldDb.getGeneratedStaffForClub(clubId)
        if (gen.isNotEmpty()) {
            list.addAll(gen)
        }
        list.sortWith(compareByDescending<StaffSummary> { it.ca }.thenBy { it.displayName })
        return list
    }

    fun getFreeAgentManagers(context: Context, limit: Int = 40): List<StaffSummary> {
        val database = ensureReady(context)
        val overrides = CareerWorldDb.getStaffClubOverrides()
        val list = mutableListOf<StaffSummary>()
        val seen = HashSet<Int>()
        database.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, wage FROM people WHERE is_staff = 1 AND lower(job) = 'manager' AND club_id <= 0 ORDER BY ca DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                val ovClub = overrides[id]
                if (ovClub != null && ovClub > 0) continue
                val common = c.getString(3)
                val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                seen.add(id)
                list.add(
                    StaffSummary(
                        id = id,
                        displayName = full,
                        birthYear = c.getInt(4),
                        nationId = c.getInt(5),
                        clubId = -1,
                        jobVi = PositionFormatter.formatJobVi(c.getString(7)),
                        ca = c.getInt(8),
                        wage = c.getInt(9)
                    )
                )
            }
        }
        val sackedIds = overrides.filterValues { it <= 0 }.keys.filter { it !in seen }.take(20)
        if (sackedIds.isNotEmpty()) {
            val ph = sackedIds.joinToString(",") { "?" }
            database.rawQuery(
                "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, wage FROM people WHERE id IN ($ph)",
                sackedIds.map { it.toString() }.toTypedArray()
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getInt(0)
                    val common = c.getString(3)
                    val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                    list.add(
                        StaffSummary(
                            id = id,
                            displayName = full,
                            birthYear = c.getInt(4),
                            nationId = c.getInt(5),
                            clubId = -1,
                            jobVi = PositionFormatter.formatJobVi(c.getString(7)),
                            ca = c.getInt(8),
                            wage = c.getInt(9)
                        )
                    )
                }
            }
        }
        return list.sortedByDescending { it.ca }.take(limit)
    }

    fun getPlayerDetail(context: Context, personId: Int): PlayerDetail? {
        if (personId >= 1_000_000) {
            val baseGen = CareerWorldDb.getGeneratedPlayerDetail(personId) ?: return null
            val devOv = CareerWorldDb.getDevelopmentState(personId)
            return if (devOv != null && (devOv.attrBlobOverride != null || devOv.persBlobOverride != null)) {
                baseGen.copy(
                    attributes = devOv.attrBlobOverride ?: baseGen.attributes,
                    personality = devOv.persBlobOverride ?: baseGen.personality
                )
            } else {
                baseGen
            }
        }
        val database = ensureReady(context)
        database.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob, attr_blob, pers_blob FROM people WHERE id = ? LIMIT 1",
            arrayOf(personId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            val common = c.getString(3)
            val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
            val pos = c.getBlob(12) ?: ByteArray(0)
            val attr = c.getBlob(13) ?: ByteArray(0)
            val pers = c.getBlob(14) ?: ByteArray(0)
            val pid = c.getInt(0)
            val pov = CareerWorldDb.getPersonOverride(pid)
            val summary = PlayerSummary(
                id = pid,
                displayName = full,
                birthYear = c.getInt(4),
                nationId = c.getInt(5),
                clubId = pov?.clubId ?: c.getInt(6),
                squadNumber = c.getInt(7),
                ca = pov?.ca ?: c.getInt(8),
                pa = pov?.pa ?: c.getInt(9),
                wage = pov?.wage ?: c.getInt(10),
                value = pov?.value ?: c.getInt(11),
                positionLabelVi = PositionFormatter.formatPosition(pos)
            )
            val devOv = CareerWorldDb.getDevelopmentState(pid)
            val effAttr = devOv?.attrBlobOverride ?: attr
            val effPers = devOv?.persBlobOverride ?: pers
            return PlayerDetail(summary, pos, effAttr, effPers)
        }
    }

    fun getPlayerDetailsByIds(context: Context, personIds: Collection<Int>): Map<Int, PlayerDetail> {
        val unique = personIds.filter { it > 0 }.distinct()
        if (unique.isEmpty()) return emptyMap()
        val result = HashMap<Int, PlayerDetail>(unique.size)
        val regenIds = unique.filter { it >= 1_000_000 }
        val baseIds = unique.filter { it < 1_000_000 }
        val devMap = CareerWorldDb.getDevelopmentStatesMap()

        for (rid in regenIds) {
            val baseGen = CareerWorldDb.getGeneratedPlayerDetail(rid) ?: continue
            val devOv = devMap[rid]
            result[rid] = if (devOv != null && (devOv.attrBlobOverride != null || devOv.persBlobOverride != null)) {
                baseGen.copy(
                    attributes = devOv.attrBlobOverride ?: baseGen.attributes,
                    personality = devOv.persBlobOverride ?: baseGen.personality
                )
            } else {
                baseGen
            }
        }

        if (baseIds.isNotEmpty()) {
            val database = ensureReady(context)
            val povMap = CareerWorldDb.loadPersonOverridesMap()
            for (chunk in baseIds.chunked(500)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val args = chunk.map { it.toString() }.toTypedArray()
                database.rawQuery(
                    "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob, attr_blob, pers_blob FROM people WHERE id IN ($placeholders)",
                    args
                ).use { c ->
                    while (c.moveToNext()) {
                        val pid = c.getInt(0)
                        val common = c.getString(3)
                        val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                        val pos = c.getBlob(12) ?: ByteArray(0)
                        val attr = c.getBlob(13) ?: ByteArray(0)
                        val pers = c.getBlob(14) ?: ByteArray(0)
                        val pov = povMap[pid]
                        val summary = PlayerSummary(
                            id = pid,
                            displayName = full,
                            birthYear = c.getInt(4),
                            nationId = c.getInt(5),
                            clubId = pov?.clubId ?: c.getInt(6),
                            squadNumber = c.getInt(7),
                            ca = pov?.ca ?: c.getInt(8),
                            pa = pov?.pa ?: c.getInt(9),
                            wage = pov?.wage ?: c.getInt(10),
                            value = pov?.value ?: c.getInt(11),
                            positionLabelVi = PositionFormatter.formatPosition(pos)
                        )
                        val devOv = devMap[pid]
                        result[pid] = PlayerDetail(
                            summary = summary,
                            positions = pos,
                            attributes = devOv?.attrBlobOverride ?: attr,
                            personality = devOv?.persBlobOverride ?: pers
                        )
                    }
                }
            }
        }
        return result
    }

    fun searchPlayers(context: Context, query: String, limit: Int = 50): List<PlayerSummary> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()
        val database = ensureReady(context)
        val povMap = CareerWorldDb.loadPersonOverridesMap()
        val like = "%$clean%"
        val list = mutableListOf<PlayerSummary>()
        database.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM people WHERE is_player = 1 AND (first_name LIKE ? OR second_name LIKE ? OR common_name LIKE ?) ORDER BY ca DESC LIMIT ?",
            arrayOf(like, like, like, (limit * 2).coerceAtLeast(limit).toString())
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                val pov = povMap[id]
                if (pov != null && (pov.retired || !pov.isPlayer)) continue
                val common = c.getString(3)
                val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                val posBlob = c.getBlob(12)
                list.add(
                    PlayerSummary(
                        id = id,
                        displayName = full,
                        birthYear = c.getInt(4),
                        nationId = c.getInt(5),
                        clubId = pov?.clubId ?: c.getInt(6),
                        squadNumber = c.getInt(7),
                        ca = pov?.ca ?: c.getInt(8),
                        pa = pov?.pa ?: c.getInt(9),
                        wage = pov?.wage ?: c.getInt(10),
                        value = pov?.value ?: c.getInt(11),
                        positionLabelVi = PositionFormatter.formatPosition(posBlob)
                    )
                )
            }
        }
        val gen = CareerWorldDb.searchGeneratedPlayers(clean, limit)
        if (gen.isNotEmpty()) {
            list.addAll(gen)
        }
        list.sortByDescending { it.ca }
        return if (list.size > limit) list.take(limit) else list
    }

    fun findSimilarPlayers(context: Context, ref: PlayerDetail, limit: Int = 30): List<PlayerSummary> {
        val database = ensureReady(context)
        val povMap = CareerWorldDb.loadPersonOverridesMap()
        val minCa = (ref.summary.ca - 18).coerceAtLeast(1)
        val maxCa = (ref.summary.ca + 18).coerceAtMost(200)
        val refPos = ref.summary.positionLabelVi.substringBefore(" ")
        val list = mutableListOf<PlayerSummary>()
        database.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM people WHERE is_player = 1 AND id != ? AND ca BETWEEN ? AND ? ORDER BY ABS(ca - ?) ASC LIMIT 240",
            arrayOf(ref.summary.id.toString(), minCa.toString(), maxCa.toString(), ref.summary.ca.toString())
        ).use { c ->
            while (c.moveToNext() && list.size < limit) {
                val id = c.getInt(0)
                val pov = povMap[id]
                if (pov != null && (pov.retired || !pov.isPlayer)) continue
                val posBlob = c.getBlob(12)
                val posLabel = PositionFormatter.formatPosition(posBlob)
                if (!posLabel.startsWith(refPos)) continue
                val common = c.getString(3)
                val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                list.add(
                    PlayerSummary(
                        id = id,
                        displayName = full,
                        birthYear = c.getInt(4),
                        nationId = c.getInt(5),
                        clubId = pov?.clubId ?: c.getInt(6),
                        squadNumber = c.getInt(7),
                        ca = pov?.ca ?: c.getInt(8),
                        pa = pov?.pa ?: c.getInt(9),
                        wage = pov?.wage ?: c.getInt(10),
                        value = pov?.value ?: c.getInt(11),
                        positionLabelVi = posLabel
                    )
                )
            }
        }
        return list
    }

    fun getPlayersByIds(context: Context, ids: Collection<Int>): List<PlayerSummary> {
        if (ids.isEmpty()) return emptyList()
        return getPlayersByIds(context, ids.toList()).sortedByDescending { it.ca }
    }

    fun getTopWorldStars(context: Context, excludeClubId: Int, limit: Int = 40): List<PlayerSummary> {
        return queryPlayersWhere(
            context,
            "is_player = 1 AND club_id > 0 AND club_id != ? AND ca >= 155",
            arrayOf(excludeClubId.toString()),
            "ca DESC, value DESC",
            limit
        )
    }

    fun getWorldWonderkids(context: Context, excludeClubId: Int, minBirthYear: Int = 2007, limit: Int = 30): List<PlayerSummary> {
        return queryPlayersWhere(
            context,
            "is_player = 1 AND club_id > 0 AND club_id != ? AND birth_year >= ? AND pa >= 145",
            arrayOf(excludeClubId.toString(), minBirthYear.toString()),
            "pa DESC, ca DESC",
            limit
        )
    }

    fun getWorldVeterans(context: Context, excludeClubId: Int, maxBirthYear: Int = 1991, limit: Int = 30): List<PlayerSummary> {
        return queryPlayersWhere(
            context,
            "is_player = 1 AND club_id > 0 AND club_id != ? AND birth_year > 1960 AND birth_year <= ? AND ca >= 135",
            arrayOf(excludeClubId.toString(), maxBirthYear.toString()),
            "ca DESC, birth_year ASC",
            limit
        )
    }

    private fun queryPlayersWhere(
        context: Context,
        whereClause: String,
        args: Array<String>,
        orderBy: String,
        limit: Int
    ): List<PlayerSummary> {
        val database = ensureReady(context)
        val povMap = CareerWorldDb.loadPersonOverridesMap()
        val fetchLimit = (limit * 2).coerceAtLeast(limit)
        val list = mutableListOf<PlayerSummary>()
        runCatching {
            database.rawQuery(
                "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM people WHERE $whereClause ORDER BY $orderBy LIMIT $fetchLimit",
                args
            ).use { c ->
                while (c.moveToNext() && list.size < limit) {
                    val id = c.getInt(0)
                    val pov = povMap[id]
                    if (pov != null && (pov.retired || !pov.isPlayer)) continue
                    val common = c.getString(3)
                    val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                    val posBlob = c.getBlob(12)
                    list.add(
                        PlayerSummary(
                            id = id,
                            displayName = full,
                            birthYear = c.getInt(4),
                            nationId = c.getInt(5),
                            clubId = pov?.clubId ?: c.getInt(6),
                            squadNumber = c.getInt(7),
                            ca = pov?.ca ?: c.getInt(8),
                            pa = pov?.pa ?: c.getInt(9),
                            wage = pov?.wage ?: c.getInt(10),
                            value = pov?.value ?: c.getInt(11),
                            positionLabelVi = PositionFormatter.formatPosition(posBlob)
                        )
                    )
                }
            }
        }.onFailure { AppLogger.e("DB", "queryPlayersWhere failed: $whereClause", it) }
        return list
    }

    private fun querySingleInt(database: SQLiteDatabase, sql: String): Int {
        database.rawQuery(sql, null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getPlayerContractEnd(context: Context, personId: Int): String {
        if (personId >= 1_000_000) {
            return CareerWorldDb.getGeneratedContractEnd(personId)
        }
        CareerWorldDb.getPersonOverride(personId)?.contractEnd?.takeIf { it.isNotBlank() }?.let { return it }
        val database = ensureReady(context)
        return runCatching {
            database.rawQuery("SELECT contract_end FROM people WHERE id = ? LIMIT 1", arrayOf(personId.toString())).use { c ->
                if (c.moveToFirst()) (c.getString(0) ?: "") else ""
            }
        }.getOrDefault("")
    }

    fun getFreeAndExpiringPlayers(context: Context, maxContractYear: Int, limit: Int = 50): List<PlayerSummary> {
        val database = ensureReady(context)
        val povMap = CareerWorldDb.loadPersonOverridesMap()
        val list = mutableListOf<PlayerSummary>()
        runCatching {
            database.rawQuery(
                "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob, contract_end FROM people WHERE is_player = 1 AND (club_id <= 0 OR (contract_end != '' AND contract_end <= ?)) ORDER BY ca DESC LIMIT ?",
                arrayOf("$maxContractYear-06-30", (limit * 2).toString())
            ).use { c ->
                while (c.moveToNext() && list.size < limit) {
                    val id = c.getInt(0)
                    val pov = povMap[id]
                    if (pov != null && pov.retired) continue
                    val effClub = pov?.clubId ?: c.getInt(6)
                    val effEnd = pov?.contractEnd?.takeIf { it.isNotBlank() } ?: (c.getString(13) ?: "")
                    if (effClub > 0 && effEnd.isNotBlank() && effEnd > "$maxContractYear-06-30") continue
                    val common = c.getString(3)
                    val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                    val posBlob = c.getBlob(12)
                    list.add(
                        PlayerSummary(
                            id = id,
                            displayName = full,
                            birthYear = c.getInt(4),
                            nationId = c.getInt(5),
                            clubId = effClub,
                            squadNumber = c.getInt(7),
                            ca = pov?.ca ?: c.getInt(8),
                            pa = pov?.pa ?: c.getInt(9),
                            wage = pov?.wage ?: c.getInt(10),
                            value = pov?.value ?: c.getInt(11),
                            positionLabelVi = PositionFormatter.formatPosition(posBlob)
                        )
                    )
                }
            }
        }
        return list
    }

    fun getClubMeta(context: Context, clubId: Int): Pair<Int, Int> {
        val database = ensureReady(context)
        val bonus = CareerWorldDb.getFacilityUpgradeBonus(clubId)
        return runCatching {
            database.rawQuery("SELECT reputation, training FROM clubs_detail WHERE id = ? LIMIT 1", arrayOf(clubId.toString())).use { c ->
                if (c.moveToFirst()) {
                    c.getInt(0) to (c.getInt(1) + bonus).coerceIn(1, 20)
                } else {
                    2500 to (10 + bonus).coerceIn(1, 20)
                }
            }
        }.getOrDefault(2500 to (10 + bonus).coerceIn(1, 20))
    }

    fun getAllNationsMeta(context: Context): List<NationMeta> {
        val database = ensureReady(context)
        WorldCatalog.ensureLoaded(context)
        val list = mutableListOf<NationMeta>()
        runCatching {
            database.rawQuery(
                "SELECT id, code, name, continent, reputation, stadium_id, fifa_points FROM nations_meta ORDER BY fifa_points DESC, reputation DESC",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val code = c.getString(1) ?: continue
                    val rawName = c.getString(2) ?: code
                    val continentId = c.getInt(3)
                    val catalogNation = WorldCatalog.nations.firstOrNull { it.code.equals(code, ignoreCase = true) }
                    val nameVi = catalogNation?.nameVi ?: rawName
                    list.add(
                        NationMeta(
                            id = c.getInt(0),
                            code = code,
                            name = rawName,
                            nameVi = nameVi,
                            continentId = continentId,
                            continentLabelVi = continentLabelForId(continentId),
                            reputation = c.getInt(4),
                            stadiumId = c.getInt(5),
                            fifaPoints = c.getDouble(6)
                        )
                    )
                }
            }
        }.onFailure { AppLogger.e("DB", "getAllNationsMeta failed", it) }
        return list
    }

    fun getNationMetaByCode(context: Context, code: String): NationMeta? {
        return getAllNationsMeta(context).firstOrNull { it.code.equals(code, ignoreCase = true) }
    }

    fun continentLabelForId(continentId: Int): String = when (continentId) {
        0 -> "Châu Phi (CAF)"
        1 -> "Châu Á (AFC)"
        2 -> "Châu Âu (UEFA)"
        3 -> "Bắc Trung Mỹ & Caribe (CONCACAF)"
        4 -> "Châu Đại Dương (OFC)"
        5 -> "Nam Mỹ (CONMEBOL)"
        else -> "Quốc tế"
    }

    fun getEligiblePlayersForNation(
        context: Context,
        nationId: Int,
        maxAge: Int = 0,
        currentYear: Int = 2026,
        limit: Int = 80
    ): List<PlayerSummary> {
        val database = ensureReady(context)
        val povMap = CareerWorldDb.loadPersonOverridesMap()
        val list = mutableListOf<PlayerSummary>()
        val minBirthYear = if (maxAge > 0) currentYear - maxAge else 0
        val sql = if (maxAge > 0) {
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM people WHERE is_player = 1 AND nation_id = ? AND birth_year >= ? ORDER BY ca DESC, pa DESC LIMIT ?"
        } else {
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM people WHERE is_player = 1 AND nation_id = ? ORDER BY ca DESC, pa DESC LIMIT ?"
        }
        val args = if (maxAge > 0) {
            arrayOf(nationId.toString(), minBirthYear.toString(), (limit * 2).toString())
        } else {
            arrayOf(nationId.toString(), (limit * 2).toString())
        }
        runCatching {
            database.rawQuery(sql, args).use { c ->
                while (c.moveToNext() && list.size < limit) {
                    val id = c.getInt(0)
                    val pov = povMap[id]
                    if (pov != null && pov.retired) continue
                    val common = c.getString(3)
                    val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                    val posBlob = c.getBlob(12)
                    list.add(
                        PlayerSummary(
                            id = id,
                            displayName = full,
                            birthYear = c.getInt(4),
                            nationId = c.getInt(5),
                            clubId = pov?.clubId ?: c.getInt(6),
                            squadNumber = c.getInt(7),
                            ca = pov?.ca ?: c.getInt(8),
                            pa = pov?.pa ?: c.getInt(9),
                            wage = pov?.wage ?: c.getInt(10),
                            value = pov?.value ?: c.getInt(11),
                            positionLabelVi = PositionFormatter.formatPosition(posBlob)
                        )
                    )
                }
            }
        }.onFailure { AppLogger.e("DB", "getEligiblePlayersForNation failed nationId=$nationId", it) }
        return list.sortedWith(compareByDescending<PlayerSummary> { it.ca }.thenBy { it.displayName })
    }

    fun getPlayersByIds(context: Context, playerIds: List<Int>): List<PlayerSummary> {
        if (playerIds.isEmpty()) return emptyList()
        val database = ensureReady(context)
        val povMap = CareerWorldDb.loadPersonOverridesMap()
        val byId = LinkedHashMap<Int, PlayerSummary>()
        val dbIds = playerIds.filter { it in 1 until 1_000_000 }.distinct()
        dbIds.chunked(500).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            runCatching {
                database.rawQuery(
                    "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM people WHERE id IN ($ph)",
                    args
                ).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getInt(0)
                        val pov = povMap[id]
                        if (pov != null && (pov.retired || !pov.isPlayer)) continue
                        val common = c.getString(3)
                        val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                        val posBlob = c.getBlob(12)
                        byId[id] = PlayerSummary(
                            id = id,
                            displayName = full,
                            birthYear = c.getInt(4),
                            nationId = c.getInt(5),
                            clubId = pov?.clubId ?: c.getInt(6),
                            squadNumber = c.getInt(7),
                            ca = pov?.ca ?: c.getInt(8),
                            pa = pov?.pa ?: c.getInt(9),
                            wage = pov?.wage ?: c.getInt(10),
                            value = pov?.value ?: c.getInt(11),
                            positionLabelVi = PositionFormatter.formatPosition(posBlob)
                        )
                    }
                }
            }.onFailure { AppLogger.e("DB", "getPlayersByIds failed", it) }
        }
        val genIds = playerIds.filter { it >= 1_000_000 }.distinct()
        if (genIds.isNotEmpty()) {
            byId.putAll(CareerWorldDb.getGeneratedPlayersByIds(genIds))
        }
        return playerIds.mapNotNull { byId[it] }
    }

    fun computeStaffAttributes12(staffId: Int, jobCode: String, ca: Int, pa: Int, rep: Int): StaffAttributes12 {
        val base = ((ca.coerceIn(40, 200) - 30) / 8.5).toInt().coerceIn(4, 18)
        val rng = kotlin.random.Random(staffId.toLong() * 31337L xor jobCode.hashCode().toLong())
        fun roll(bonus: Int): Int = (base + bonus + rng.nextInt(-2, 3)).coerceIn(1, 20)
        val j = jobCode.lowercase()
        val isGk = j.contains("coach") && (staffId % 6 == 0)
        val isFit = j.contains("coach") && (staffId % 6 == 1)
        val isScout = j.contains("scout")
        val isPhysio = j.contains("physio")
        val isAsst = j.contains("assistant")
        val isDof = j.contains("director") || j.contains("general_manager")
        return StaffAttributes12(
            attacking = roll(if (j.contains("coach") || isAsst) 2 else -3),
            defending = roll(if (j.contains("coach") || isAsst) 2 else -3),
            technical = roll(if (j.contains("coach")) 2 else -2),
            tactical = roll(if (isAsst || j.contains("coach") || j.contains("manager")) 2 else -2),
            goalkeeping = roll(if (isGk) 4 else -5),
            fitness = roll(if (isFit || isPhysio) 3 else -3),
            youngsters = roll(if (j.contains("coach") || isDof) 2 else -1),
            jpa = roll(if (isScout || isDof || isAsst) 3 else -2),
            jpp = roll(if (isScout || isDof) 3 else -2),
            physio = roll(if (isPhysio) 5 else -6),
            manManagement = roll(if (isAsst || isDof || j.contains("manager")) 3 else -1),
            motivating = roll(if (isAsst || j.contains("coach") || j.contains("manager")) 2 else -2)
        )
    }

    fun getClubStaffProfiles(context: Context, clubId: Int): List<StaffProfile> {
        val database = ensureReady(context)
        val povMap = CareerWorldDb.loadPersonOverridesMap()
        val list = mutableListOf<StaffProfile>()
        val seen = HashSet<Int>()
        WorldCatalog.ensureLoaded(context)

        fun buildProfile(
            id: Int,
            firstName: String,
            secondName: String,
            commonName: String,
            birthYear: Int,
            nationId: Int,
            effClubId: Int,
            effJob: String,
            ca: Int,
            pa: Int,
            rep: Int,
            effWage: Int,
            effContractEnd: String
        ): StaffProfile {
            val full = if (commonName.isNotBlank()) commonName else "$firstName $secondName".trim()
            val cName = if (effClubId > 0) WorldCatalog.clubNameByIntId(effClubId) else "Tự do"
            return StaffProfile(
                id = id,
                displayName = full,
                birthYear = birthYear,
                nationId = nationId,
                clubId = effClubId,
                clubName = cName,
                jobCode = effJob,
                jobVi = PositionFormatter.formatJobVi(effJob),
                roleCategory = StaffRoleCategory.fromJobCode(effJob),
                ca = ca,
                pa = pa,
                rep = rep,
                wage = effWage,
                contractEnd = effContractEnd,
                attrs = computeStaffAttributes12(id, effJob, ca, pa, rep)
            )
        }

        runCatching {
            database.rawQuery(
                "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, pa, rep, wage, contract_end FROM people WHERE club_id = ? AND is_staff = 1 ORDER BY ca DESC",
                arrayOf(clubId.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getInt(0)
                    val pov = povMap[id]
                    if (pov != null && (pov.retired || pov.clubId != clubId)) continue
                    val effJob = pov?.job?.takeIf { it.isNotBlank() } ?: (c.getString(7) ?: "coach")
                    val effWage = if (pov != null && pov.wage > 0) pov.wage else c.getInt(11)
                    val effEnd = pov?.contractEnd?.takeIf { it.isNotBlank() } ?: (c.getString(12) ?: "")
                    seen.add(id)
                    list.add(
                        buildProfile(
                            id, c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                            c.getInt(4), c.getInt(5), clubId, effJob,
                            pov?.ca ?: c.getInt(8), pov?.pa ?: c.getInt(9), c.getInt(10), effWage, effEnd
                        )
                    )
                }
            }
        }

        val incomingIds = povMap.values
            .filter { !it.retired && it.isStaff && it.clubId == clubId && it.personId !in seen }
            .map { it.personId }
        if (incomingIds.isNotEmpty()) {
            val ph = incomingIds.joinToString(",") { "?" }
            runCatching {
                database.rawQuery(
                    "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, pa, rep, wage, contract_end FROM people WHERE id IN ($ph)",
                    incomingIds.map { it.toString() }.toTypedArray()
                ).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getInt(0)
                        val pov = povMap[id] ?: continue
                        val effJob = pov.job.takeIf { it.isNotBlank() } ?: (c.getString(7) ?: "coach")
                        val effWage = if (pov.wage > 0) pov.wage else c.getInt(11)
                        val effEnd = pov.contractEnd.takeIf { it.isNotBlank() } ?: (c.getString(12) ?: "")
                        list.add(
                            buildProfile(
                                id, c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "",
                                c.getInt(4), c.getInt(5), clubId, effJob,
                                pov.ca, pov.pa, c.getInt(10), effWage, effEnd
                            )
                        )
                    }
                }
            }
        }
        return list.sortedWith(compareByDescending<StaffProfile> { it.ca }.thenBy { it.displayName })
    }

    fun getStaffProfileById(context: Context, staffId: Int): StaffProfile? {
        val database = ensureReady(context)
        val pov = CareerWorldDb.getPersonOverride(staffId)
        WorldCatalog.ensureLoaded(context)
        return runCatching {
            database.rawQuery(
                "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, pa, rep, wage, contract_end FROM people WHERE id = ? LIMIT 1",
                arrayOf(staffId.toString())
            ).use { c ->
                if (!c.moveToFirst()) return@use null
                val effClub = pov?.clubId ?: c.getInt(6)
                val effJob = pov?.job?.takeIf { it.isNotBlank() } ?: (c.getString(7) ?: "coach")
                val effWage = if (pov != null && pov.wage > 0) pov.wage else c.getInt(11)
                val effEnd = pov?.contractEnd?.takeIf { it.isNotBlank() } ?: (c.getString(12) ?: "")
                val common = c.getString(3) ?: ""
                val full = if (common.isNotBlank()) common else "${c.getString(1) ?: ""} ${c.getString(2) ?: ""}".trim()
                val cName = if (effClub > 0) WorldCatalog.clubNameByIntId(effClub) else "Tự do"
                StaffProfile(
                    id = staffId,
                    displayName = full,
                    birthYear = c.getInt(4),
                    nationId = c.getInt(5),
                    clubId = effClub,
                    clubName = cName,
                    jobCode = effJob,
                    jobVi = PositionFormatter.formatJobVi(effJob),
                    roleCategory = StaffRoleCategory.fromJobCode(effJob),
                    ca = pov?.ca ?: c.getInt(8),
                    pa = pov?.pa ?: c.getInt(9),
                    rep = c.getInt(10),
                    wage = effWage,
                    contractEnd = effEnd,
                    attrs = computeStaffAttributes12(staffId, effJob, pov?.ca ?: c.getInt(8), pov?.pa ?: c.getInt(9), c.getInt(10))
                )
            }
        }.getOrNull()
    }

    fun searchStaffMarket(
        context: Context,
        roleCategory: StaffRoleCategory?,
        freeAgentOnly: Boolean,
        excludeClubId: Int = -1,
        maxCa: Int = 200,
        limit: Int = 50
    ): List<StaffProfile> {
        val database = ensureReady(context)
        val povMap = CareerWorldDb.loadPersonOverridesMap()
        WorldCatalog.ensureLoaded(context)
        val list = mutableListOf<StaffProfile>()
        val jobFilterSql = when (roleCategory) {
            StaffRoleCategory.ASSISTANT -> "AND lower(job) = 'assistant_manager'"
            StaffRoleCategory.COACH -> "AND lower(job) IN ('coach', 'player_coach')"
            StaffRoleCategory.SCOUT -> "AND lower(job) = 'scout'"
            StaffRoleCategory.PHYSIO -> "AND lower(job) = 'physio'"
            StaffRoleCategory.DOF -> "AND lower(job) IN ('director_of_football', 'general_manager')"
            null -> "AND lower(job) IN ('assistant_manager', 'coach', 'scout', 'physio', 'director_of_football')"
        }
        val clubFilterSql = if (freeAgentOnly) "AND club_id <= 0" else ""
        val sql = "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, pa, rep, wage, contract_end FROM people WHERE is_staff = 1 AND ca <= ? $jobFilterSql $clubFilterSql ORDER BY ca DESC, rep DESC LIMIT ?"
        runCatching {
            database.rawQuery(sql, arrayOf(maxCa.toString(), (limit * 2).toString())).use { c ->
                while (c.moveToNext() && list.size < limit) {
                    val id = c.getInt(0)
                    val pov = povMap[id]
                    if (pov != null && pov.retired) continue
                    val effClub = pov?.clubId ?: c.getInt(6)
                    if (effClub == excludeClubId && excludeClubId > 0) continue
                    if (freeAgentOnly && effClub > 0) continue
                    val effJob = pov?.job?.takeIf { it.isNotBlank() } ?: (c.getString(7) ?: "coach")
                    val effWage = if (pov != null && pov.wage > 0) pov.wage else c.getInt(11)
                    val effEnd = pov?.contractEnd?.takeIf { it.isNotBlank() } ?: (c.getString(12) ?: "")
                    val common = c.getString(3) ?: ""
                    val full = if (common.isNotBlank()) common else "${c.getString(1) ?: ""} ${c.getString(2) ?: ""}".trim()
                    val cName = if (effClub > 0) WorldCatalog.clubNameByIntId(effClub) else "Tự do"
                    list.add(
                        StaffProfile(
                            id = id,
                            displayName = full,
                            birthYear = c.getInt(4),
                            nationId = c.getInt(5),
                            clubId = effClub,
                            clubName = cName,
                            jobCode = effJob,
                            jobVi = PositionFormatter.formatJobVi(effJob),
                            roleCategory = StaffRoleCategory.fromJobCode(effJob),
                            ca = pov?.ca ?: c.getInt(8),
                            pa = pov?.pa ?: c.getInt(9),
                            rep = c.getInt(10),
                            wage = effWage,
                            contractEnd = effEnd,
                            attrs = computeStaffAttributes12(id, effJob, pov?.ca ?: c.getInt(8), pov?.pa ?: c.getInt(9), c.getInt(10))
                        )
                    )
                }
            }
        }.onFailure { AppLogger.e("DB", "searchStaffMarket failed", it) }
        return list
    }
}
