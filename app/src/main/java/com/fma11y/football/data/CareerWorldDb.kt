package com.fma11y.football.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.fma11y.football.model.ClubInfo
import com.fma11y.football.model.PlayerDetail
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.PositionFormatter
import com.fma11y.football.model.PlayerDevelopmentState
import com.fma11y.football.model.PlayerMedicalState
import com.fma11y.football.model.TrainingIntensity
import com.fma11y.football.model.StaffSummary

class CareerWorldOpenHelper(context: Context, dbName: String) : SQLiteOpenHelper(context, dbName, null, 4) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS gen_clubs (
                id INTEGER PRIMARY KEY,
                division_id TEXT NOT NULL,
                nation_code TEXT NOT NULL,
                name TEXT NOT NULL,
                budget_m REAL DEFAULT 0.5,
                reputation INTEGER DEFAULT 1500,
                stadium_name TEXT DEFAULT '',
                training INTEGER DEFAULT 10
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_gen_clubs_div ON gen_clubs(division_id)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS gen_people (
                id INTEGER PRIMARY KEY,
                first_name TEXT NOT NULL,
                second_name TEXT NOT NULL,
                common_name TEXT DEFAULT '',
                birth_year INTEGER NOT NULL,
                nation_id INTEGER DEFAULT -1,
                club_id INTEGER DEFAULT -1,
                job TEXT DEFAULT 'player',
                is_player INTEGER DEFAULT 1,
                is_staff INTEGER DEFAULT 0,
                wage INTEGER DEFAULT 500,
                value INTEGER DEFAULT 10000,
                squad_number INTEGER DEFAULT 0,
                ca INTEGER DEFAULT 80,
                pa INTEGER DEFAULT 90,
                rep INTEGER DEFAULT 60,
                pos_blob BLOB,
                attr_blob BLOB,
                pers_blob BLOB,
                contract_end TEXT DEFAULT '',
                squad_tier TEXT DEFAULT 'FIRST'
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_gen_people_club ON gen_people(club_id, is_player, is_staff)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_gen_people_tier ON gen_people(club_id, squad_tier, is_player)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS people_overrides (
                person_id INTEGER PRIMARY KEY,
                club_id INTEGER NOT NULL,
                ca INTEGER NOT NULL,
                pa INTEGER NOT NULL,
                wage INTEGER NOT NULL,
                value INTEGER NOT NULL,
                contract_end TEXT DEFAULT '',
                retired INTEGER DEFAULT 0,
                job TEXT DEFAULT 'player',
                is_player INTEGER DEFAULT 1,
                is_staff INTEGER DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_po_club ON people_overrides(club_id)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS squad_tier_overrides (
                person_id INTEGER PRIMARY KEY,
                squad_tier TEXT NOT NULL DEFAULT 'FIRST',
                u21_match_fit INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS meta (
                k TEXT PRIMARY KEY,
                v TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS player_medical_state (
                person_id INTEGER PRIMARY KEY,
                condition INTEGER NOT NULL DEFAULT 96,
                sharpness INTEGER NOT NULL DEFAULT 85,
                fatigue INTEGER NOT NULL DEFAULT 12,
                injury_id TEXT NOT NULL DEFAULT '',
                injury_name_vi TEXT NOT NULL DEFAULT '',
                body_part_vi TEXT NOT NULL DEFAULT '',
                severity TEXT NOT NULL DEFAULT '',
                injury_days_left INTEGER NOT NULL DEFAULT 0,
                total_injury_days INTEGER NOT NULL DEFAULT 0,
                can_inject INTEGER NOT NULL DEFAULT 0,
                injected_next INTEGER NOT NULL DEFAULT 0,
                rest_days_left INTEGER NOT NULL DEFAULT 0,
                recurrence_count INTEGER NOT NULL DEFAULT 0,
                last_updated_epoch INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS player_development_state (
                person_id INTEGER PRIMARY KEY,
                attr_blob_override BLOB,
                pers_blob_override BLOB,
                attr_progress_json TEXT NOT NULL DEFAULT '{}',
                last_delta_json TEXT NOT NULL DEFAULT '{}',
                individual_focus TEXT NOT NULL DEFAULT 'BALANCED',
                intensity TEXT NOT NULL DEFAULT 'NORMAL',
                mentor_id INTEGER NOT NULL DEFAULT -1,
                monthly_minutes INTEGER NOT NULL DEFAULT 0,
                monthly_matches INTEGER NOT NULL DEFAULT 0,
                monthly_rating_sum REAL NOT NULL DEFAULT 0.0,
                last_dev_epoch INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )


    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching {
                db.execSQL("ALTER TABLE gen_people ADD COLUMN squad_tier TEXT DEFAULT 'FIRST'")
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_gen_people_tier ON gen_people(club_id, squad_tier, is_player)")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS squad_tier_overrides (
                    person_id INTEGER PRIMARY KEY,
                    squad_tier TEXT NOT NULL DEFAULT 'FIRST',
                    u21_match_fit INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 3) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS player_medical_state (
                    person_id INTEGER PRIMARY KEY,
                    condition INTEGER NOT NULL DEFAULT 96,
                    sharpness INTEGER NOT NULL DEFAULT 85,
                    fatigue INTEGER NOT NULL DEFAULT 12,
                    injury_id TEXT NOT NULL DEFAULT '',
                    injury_name_vi TEXT NOT NULL DEFAULT '',
                    body_part_vi TEXT NOT NULL DEFAULT '',
                    severity TEXT NOT NULL DEFAULT '',
                    injury_days_left INTEGER NOT NULL DEFAULT 0,
                    total_injury_days INTEGER NOT NULL DEFAULT 0,
                    can_inject INTEGER NOT NULL DEFAULT 0,
                    injected_next INTEGER NOT NULL DEFAULT 0,
                    rest_days_left INTEGER NOT NULL DEFAULT 0,
                    recurrence_count INTEGER NOT NULL DEFAULT 0,
                    last_updated_epoch INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 4) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS player_development_state (
                    person_id INTEGER PRIMARY KEY,
                    attr_blob_override BLOB,
                    pers_blob_override BLOB,
                    attr_progress_json TEXT NOT NULL DEFAULT '{}',
                    last_delta_json TEXT NOT NULL DEFAULT '{}',
                    individual_focus TEXT NOT NULL DEFAULT 'BALANCED',
                    intensity TEXT NOT NULL DEFAULT 'NORMAL',
                    mentor_id INTEGER NOT NULL DEFAULT -1,
                    monthly_minutes INTEGER NOT NULL DEFAULT 0,
                    monthly_matches INTEGER NOT NULL DEFAULT 0,
                    monthly_rating_sum REAL NOT NULL DEFAULT 0.0,
                    last_dev_epoch INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
        }
    }
}

data class PersonOverrideRow(
    val personId: Int,
    val clubId: Int,
    val ca: Int,
    val pa: Int,
    val wage: Int,
    val value: Int,
    val contractEnd: String,
    val retired: Boolean,
    val job: String,
    val isPlayer: Boolean,
    val isStaff: Boolean
)

object CareerWorldDb {
    const val TIER_FIRST = "FIRST"
    const val TIER_U21 = "U21"
    const val TIER_U18 = "U18"

    @Volatile
    private var activeCareerId: String = ""

    @Volatile
    private var helper: CareerWorldOpenHelper? = null

    private fun dbNameFor(careerId: String): String {
        val safe = careerId.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "default" }
        return "fm_a11y_world_$safe.db"
    }

    fun setActiveCareer(context: Context, careerId: String) {
        val clean = careerId.trim()
        if (clean.isEmpty()) return
        synchronized(this) {
            if (activeCareerId == clean && helper != null) return
            runCatching { helper?.close() }
            activeCareerId = clean
            helper = CareerWorldOpenHelper(context.applicationContext, dbNameFor(clean))
        }
    }

    fun getActiveCareerId(): String = activeCareerId

    fun getWritableDb(context: Context, careerId: String): SQLiteDatabase {
        setActiveCareer(context, careerId)
        return helper!!.writableDatabase
    }

    fun getReadableDbIfActive(): SQLiteDatabase? {
        if (activeCareerId.isBlank()) return null
        return runCatching { helper?.readableDatabase }.getOrNull()
    }

    fun isBootstrapped(context: Context, careerId: String): Boolean {
        val db = getWritableDb(context, careerId)
        db.rawQuery("SELECT v FROM meta WHERE k = 'bootstrapped' LIMIT 1", null).use { c ->
            return c.moveToFirst() && c.getString(0) == "1"
        }
    }

    fun getMeta(context: Context, careerId: String, key: String): String {
        val db = getWritableDb(context, careerId)
        db.rawQuery("SELECT v FROM meta WHERE k = ? LIMIT 1", arrayOf(key)).use { c ->
            return if (c.moveToFirst()) c.getString(0) else ""
        }
    }

    fun setMeta(db: SQLiteDatabase, key: String, value: String) {
        db.execSQL("INSERT OR REPLACE INTO meta(k, v) VALUES(?, ?)", arrayOf(key, value))
    }

    fun getNextGeneratedPersonId(db: SQLiteDatabase): Int {
        db.rawQuery("SELECT MAX(id) FROM gen_people", null).use { c ->
            val maxId = if (c.moveToFirst() && !c.isNull(0)) c.getInt(0) else 999999
            return (maxId + 1).coerceAtLeast(1_000_000)
        }
    }

    fun loadSquadTierOverrides(): Map<Int, Pair<String, Boolean>> {
        val db = getReadableDbIfActive() ?: return emptyMap()
        val out = HashMap<Int, Pair<String, Boolean>>()
        db.rawQuery("SELECT person_id, squad_tier, u21_match_fit FROM squad_tier_overrides", null).use { c ->
            while (c.moveToNext()) {
                out[c.getInt(0)] = (c.getString(1) ?: TIER_FIRST) to (c.getInt(2) == 1)
            }
        }
        return out
    }

    fun setPlayerSquadTier(context: Context, careerId: String, personId: Int, tier: String) {
        val db = getWritableDb(context, careerId)
        val cleanTier = when (tier) {
            TIER_U21 -> TIER_U21
            TIER_U18 -> TIER_U18
            else -> TIER_FIRST
        }
        val currentFit = isPlayerAvailableForU21(personId)
        val keepFit = if (cleanTier == TIER_FIRST && currentFit) 1 else 0
        db.execSQL(
            "INSERT OR REPLACE INTO squad_tier_overrides(person_id, squad_tier, u21_match_fit) VALUES(?, ?, ?)",
            arrayOf(personId, cleanTier, keepFit)
        )
        if (personId >= 1_000_000) {
            db.execSQL("UPDATE gen_people SET squad_tier = ? WHERE id = ?", arrayOf(cleanTier, personId))
        }
    }

    fun isPlayerAvailableForU21(personId: Int): Boolean {
        val db = getReadableDbIfActive() ?: return false
        db.rawQuery("SELECT u21_match_fit FROM squad_tier_overrides WHERE person_id = ? LIMIT 1", arrayOf(personId.toString())).use { c ->
            return c.moveToFirst() && c.getInt(0) == 1
        }
    }

    fun setPlayerAvailableForU21(context: Context, careerId: String, personId: Int, available: Boolean) {
        val db = getWritableDb(context, careerId)
        val existingTier = loadSquadTierOverrides()[personId]?.first ?: TIER_FIRST
        db.execSQL(
            "INSERT OR REPLACE INTO squad_tier_overrides(person_id, squad_tier, u21_match_fit) VALUES(?, ?, ?)",
            arrayOf(personId, existingTier, if (available) 1 else 0)
        )
    }

    fun loadGeneratedClubs(context: Context, careerId: String): List<ClubInfo> {
        setActiveCareer(context, careerId)
        val db = getReadableDbIfActive() ?: return emptyList()
        val out = mutableListOf<ClubInfo>()
        db.rawQuery(
            "SELECT id, division_id, name, budget_m, reputation FROM gen_clubs ORDER BY reputation DESC, name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                out.add(
                    ClubInfo(
                        id = "c_$id",
                        divisionId = c.getString(1),
                        name = c.getString(2),
                        transferBudgetGbpMillions = c.getDouble(3),
                        mediaPrediction = "Nửa dưới BXH",
                        boardExpectation = "Nỗ lực trụ hạng thành công"
                    )
                )
            }
        }
        return out
    }

    fun getGeneratedSquadForClub(clubId: Int, tierFilter: String? = null): List<PlayerSummary> {
        val db = getReadableDbIfActive() ?: return emptyList()
        val out = mutableListOf<PlayerSummary>()
        val sql = if (tierFilter != null) {
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM gen_people WHERE club_id = ? AND is_player = 1 AND squad_tier = ? ORDER BY ca DESC, second_name ASC"
        } else {
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM gen_people WHERE club_id = ? AND is_player = 1 ORDER BY ca DESC, second_name ASC"
        }
        val args = if (tierFilter != null) arrayOf(clubId.toString(), tierFilter) else arrayOf(clubId.toString())
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val common = c.getString(3) ?: ""
                val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                val posBlob = c.getBlob(12)
                out.add(
                    PlayerSummary(
                        id = c.getInt(0),
                        displayName = full,
                        birthYear = c.getInt(4),
                        nationId = c.getInt(5),
                        clubId = c.getInt(6),
                        squadNumber = c.getInt(7),
                        ca = c.getInt(8),
                        pa = c.getInt(9),
                        wage = c.getInt(10),
                        value = c.getInt(11),
                        positionLabelVi = PositionFormatter.formatPosition(posBlob)
                    )
                )
            }
        }
        return out
    }

    fun getGeneratedStaffForClub(clubId: Int): List<StaffSummary> {
        val db = getReadableDbIfActive() ?: return emptyList()
        val out = mutableListOf<StaffSummary>()
        db.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, ca, wage FROM gen_people WHERE club_id = ? AND is_staff = 1 ORDER BY ca DESC, second_name ASC",
            arrayOf(clubId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val common = c.getString(3) ?: ""
                val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                out.add(
                    StaffSummary(
                        id = c.getInt(0),
                        displayName = full,
                        birthYear = c.getInt(4),
                        nationId = c.getInt(5),
                        clubId = c.getInt(6),
                        jobVi = PositionFormatter.formatJobVi(c.getString(7) ?: "coach"),
                        ca = c.getInt(8),
                        wage = c.getInt(9)
                    )
                )
            }
        }
        return out
    }

    fun getGeneratedPlayerDetail(personId: Int): PlayerDetail? {
        val db = getReadableDbIfActive() ?: return null
        db.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob, attr_blob, pers_blob FROM gen_people WHERE id = ? LIMIT 1",
            arrayOf(personId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            val common = c.getString(3) ?: ""
            val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
            val pos = c.getBlob(12) ?: ByteArray(12)
            val attr = c.getBlob(13) ?: ByteArray(42)
            val pers = c.getBlob(14) ?: ByteArray(8)
            val summary = PlayerSummary(
                id = c.getInt(0),
                displayName = full,
                birthYear = c.getInt(4),
                nationId = c.getInt(5),
                clubId = c.getInt(6),
                squadNumber = c.getInt(7),
                ca = c.getInt(8),
                pa = c.getInt(9),
                wage = c.getInt(10),
                value = c.getInt(11),
                positionLabelVi = PositionFormatter.formatPosition(pos)
            )
            return PlayerDetail(summary, pos, attr, pers)
        }
    }

    fun searchGeneratedPlayers(query: String, limit: Int): List<PlayerSummary> {
        val db = getReadableDbIfActive() ?: return emptyList()
        val like = "%${query.trim()}%"
        val out = mutableListOf<PlayerSummary>()
        db.rawQuery(
            "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM gen_people WHERE is_player = 1 AND (first_name LIKE ? OR second_name LIKE ? OR common_name LIKE ?) ORDER BY ca DESC LIMIT ?",
            arrayOf(like, like, like, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val common = c.getString(3) ?: ""
                val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                val posBlob = c.getBlob(12)
                out.add(
                    PlayerSummary(
                        id = c.getInt(0),
                        displayName = full,
                        birthYear = c.getInt(4),
                        nationId = c.getInt(5),
                        clubId = c.getInt(6),
                        squadNumber = c.getInt(7),
                        ca = c.getInt(8),
                        pa = c.getInt(9),
                        wage = c.getInt(10),
                        value = c.getInt(11),
                        positionLabelVi = PositionFormatter.formatPosition(posBlob)
                    )
                )
            }
        }
        return out
    }

    fun applyPlayerTransfer(
        context: Context,
        careerId: String,
        personId: Int,
        newClubId: Int,
        newCa: Int,
        newPa: Int,
        newWage: Int,
        newValue: Int,
        newContractEnd: String,
        newTier: String = TIER_FIRST
    ) {
        val db = getWritableDb(context, careerId)
        val cleanTier = when (newTier) {
            TIER_U21 -> TIER_U21
            TIER_U18 -> TIER_U18
            else -> TIER_FIRST
        }
        if (personId >= 1_000_000) {
            db.execSQL(
                "UPDATE gen_people SET club_id = ?, wage = ?, value = ?, contract_end = ?, squad_tier = ? WHERE id = ?",
                arrayOf(newClubId, newWage, newValue, newContractEnd, cleanTier, personId)
            )
        } else {
            db.execSQL(
                "INSERT OR REPLACE INTO people_overrides(person_id, club_id, ca, pa, wage, value, contract_end, retired, job, is_player, is_staff) VALUES(?, ?, ?, ?, ?, ?, ?, 0, 'player', 1, 0)",
                arrayOf(personId, newClubId, newCa, newPa, newWage, newValue, newContractEnd)
            )
        }
        db.execSQL(
            "INSERT OR REPLACE INTO squad_tier_overrides(person_id, squad_tier, u21_match_fit) VALUES(?, ?, 0)",
            arrayOf(personId, cleanTier)
        )
    }

    fun loadPersonOverridesMap(): Map<Int, PersonOverrideRow> {
        val db = getReadableDbIfActive() ?: return emptyMap()
        val out = HashMap<Int, PersonOverrideRow>()
        db.rawQuery(
            "SELECT person_id, club_id, ca, pa, wage, value, contract_end, retired, job, is_player, is_staff FROM people_overrides",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                out[id] = PersonOverrideRow(
                    personId = id,
                    clubId = c.getInt(1),
                    ca = c.getInt(2),
                    pa = c.getInt(3),
                    wage = c.getInt(4),
                    value = c.getInt(5),
                    contractEnd = c.getString(6) ?: "",
                    retired = c.getInt(7) == 1,
                    job = c.getString(8) ?: "player",
                    isPlayer = c.getInt(9) == 1,
                    isStaff = c.getInt(10) == 1
                )
            }
        }
        return out
    }

    fun getPersonOverride(personId: Int): PersonOverrideRow? {
        val db = getReadableDbIfActive() ?: return null
        db.rawQuery(
            "SELECT person_id, club_id, ca, pa, wage, value, contract_end, retired, job, is_player, is_staff FROM people_overrides WHERE person_id = ? LIMIT 1",
            arrayOf(personId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return PersonOverrideRow(
                personId = c.getInt(0),
                clubId = c.getInt(1),
                ca = c.getInt(2),
                pa = c.getInt(3),
                wage = c.getInt(4),
                value = c.getInt(5),
                contractEnd = c.getString(6) ?: "",
                retired = c.getInt(7) == 1,
                job = c.getString(8) ?: "player",
                isPlayer = c.getInt(9) == 1,
                isStaff = c.getInt(10) == 1
            )
        }
    }

    fun getGeneratedContractEnd(personId: Int): String {
        val db = getReadableDbIfActive() ?: return ""
        db.rawQuery("SELECT contract_end FROM gen_people WHERE id = ? LIMIT 1", arrayOf(personId.toString())).use { c ->
            return if (c.moveToFirst()) (c.getString(0) ?: "") else ""
        }
    }

    fun getMedicalState(personId: Int): PlayerMedicalState? {
        val db = getReadableDbIfActive() ?: return null
        db.rawQuery(
            """
            SELECT person_id, condition, sharpness, fatigue, injury_id, injury_name_vi,
                   body_part_vi, severity, injury_days_left, total_injury_days,
                   can_inject, injected_next, rest_days_left, recurrence_count, last_updated_epoch
            FROM player_medical_state WHERE person_id = ? LIMIT 1
            """.trimIndent(),
            arrayOf(personId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return PlayerMedicalState(
                personId = c.getInt(0),
                condition = c.getInt(1),
                sharpness = c.getInt(2),
                fatigue = c.getInt(3),
                injuryId = c.getString(4) ?: "",
                injuryNameVi = c.getString(5) ?: "",
                bodyPartVi = c.getString(6) ?: "",
                severity = c.getString(7) ?: "",
                injuryDaysLeft = c.getInt(8),
                totalInjuryDays = c.getInt(9),
                canInject = c.getInt(10) == 1,
                injectedForNextMatch = c.getInt(11) == 1,
                restDaysLeft = c.getInt(12),
                recurrenceCount = c.getInt(13),
                lastUpdatedEpochDay = c.getInt(14)
            )
        }
    }

    fun getMedicalStatesMap(): Map<Int, PlayerMedicalState> {
        val db = getReadableDbIfActive() ?: return emptyMap()
        val out = HashMap<Int, PlayerMedicalState>()
        db.rawQuery(
            """
            SELECT person_id, condition, sharpness, fatigue, injury_id, injury_name_vi,
                   body_part_vi, severity, injury_days_left, total_injury_days,
                   can_inject, injected_next, rest_days_left, recurrence_count, last_updated_epoch
            FROM player_medical_state
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                out[id] = PlayerMedicalState(
                    personId = id,
                    condition = c.getInt(1),
                    sharpness = c.getInt(2),
                    fatigue = c.getInt(3),
                    injuryId = c.getString(4) ?: "",
                    injuryNameVi = c.getString(5) ?: "",
                    bodyPartVi = c.getString(6) ?: "",
                    severity = c.getString(7) ?: "",
                    injuryDaysLeft = c.getInt(8),
                    totalInjuryDays = c.getInt(9),
                    canInject = c.getInt(10) == 1,
                    injectedForNextMatch = c.getInt(11) == 1,
                    restDaysLeft = c.getInt(12),
                    recurrenceCount = c.getInt(13),
                    lastUpdatedEpochDay = c.getInt(14)
                )
            }
        }
        return out
    }

    fun upsertMedicalState(context: Context, careerId: String, state: PlayerMedicalState) {
        val db = getWritableDb(context, careerId)
        db.execSQL(
            """
            INSERT OR REPLACE INTO player_medical_state (
                person_id, condition, sharpness, fatigue, injury_id, injury_name_vi,
                body_part_vi, severity, injury_days_left, total_injury_days,
                can_inject, injected_next, rest_days_left, recurrence_count, last_updated_epoch
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                state.personId,
                state.condition.coerceIn(0, 100),
                state.sharpness.coerceIn(0, 100),
                state.fatigue.coerceIn(0, 100),
                state.injuryId,
                state.injuryNameVi,
                state.bodyPartVi,
                state.severity,
                state.injuryDaysLeft.coerceAtLeast(0),
                state.totalInjuryDays.coerceAtLeast(0),
                if (state.canInject) 1 else 0,
                if (state.injectedForNextMatch) 1 else 0,
                state.restDaysLeft.coerceAtLeast(0),
                state.recurrenceCount.coerceAtLeast(0),
                state.lastUpdatedEpochDay
            )
        )
    }

    fun upsertMedicalStatesBatch(context: Context, careerId: String, states: List<PlayerMedicalState>) {
        if (states.isEmpty()) return
        val db = getWritableDb(context, careerId)
        db.beginTransaction()
        try {
            val sql = """
                INSERT OR REPLACE INTO player_medical_state (
                    person_id, condition, sharpness, fatigue, injury_id, injury_name_vi,
                    body_part_vi, severity, injury_days_left, total_injury_days,
                    can_inject, injected_next, rest_days_left, recurrence_count, last_updated_epoch
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
            for (s in states) {
                db.execSQL(
                    sql,
                    arrayOf(
                        s.personId,
                        s.condition.coerceIn(0, 100),
                        s.sharpness.coerceIn(0, 100),
                        s.fatigue.coerceIn(0, 100),
                        s.injuryId,
                        s.injuryNameVi,
                        s.bodyPartVi,
                        s.severity,
                        s.injuryDaysLeft.coerceAtLeast(0),
                        s.totalInjuryDays.coerceAtLeast(0),
                        if (s.canInject) 1 else 0,
                        if (s.injectedForNextMatch) 1 else 0,
                        s.restDaysLeft.coerceAtLeast(0),
                        s.recurrenceCount.coerceAtLeast(0),
                        s.lastUpdatedEpochDay
                    )
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getDevelopmentState(personId: Int): PlayerDevelopmentState? {
        val db = getReadableDbIfActive() ?: return null
        db.rawQuery(
            """
            SELECT person_id, attr_blob_override, pers_blob_override, attr_progress_json,
                   last_delta_json, individual_focus, intensity, mentor_id,
                   monthly_minutes, monthly_matches, monthly_rating_sum, last_dev_epoch
            FROM player_development_state WHERE person_id = ? LIMIT 1
            """.trimIndent(),
            arrayOf(personId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return PlayerDevelopmentState(
                personId = c.getInt(0),
                attrBlobOverride = c.getBlob(1),
                persBlobOverride = c.getBlob(2),
                attrProgressJson = c.getString(3) ?: "{}",
                lastDeltaJson = c.getString(4) ?: "{}",
                individualFocus = c.getString(5) ?: "BALANCED",
                intensity = TrainingIntensity.fromCode(c.getString(6) ?: "NORMAL"),
                mentorId = c.getInt(7),
                monthlyMinutes = c.getInt(8),
                monthlyMatches = c.getInt(9),
                monthlyRatingSum = c.getDouble(10),
                lastDevEpochDay = c.getInt(11)
            )
        }
    }

    fun getDevelopmentStatesMap(): Map<Int, PlayerDevelopmentState> {
        val db = getReadableDbIfActive() ?: return emptyMap()
        val out = HashMap<Int, PlayerDevelopmentState>()
        db.rawQuery(
            """
            SELECT person_id, attr_blob_override, pers_blob_override, attr_progress_json,
                   last_delta_json, individual_focus, intensity, mentor_id,
                   monthly_minutes, monthly_matches, monthly_rating_sum, last_dev_epoch
            FROM player_development_state
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                out[id] = PlayerDevelopmentState(
                    personId = id,
                    attrBlobOverride = c.getBlob(1),
                    persBlobOverride = c.getBlob(2),
                    attrProgressJson = c.getString(3) ?: "{}",
                    lastDeltaJson = c.getString(4) ?: "{}",
                    individualFocus = c.getString(5) ?: "BALANCED",
                    intensity = TrainingIntensity.fromCode(c.getString(6) ?: "NORMAL"),
                    mentorId = c.getInt(7),
                    monthlyMinutes = c.getInt(8),
                    monthlyMatches = c.getInt(9),
                    monthlyRatingSum = c.getDouble(10),
                    lastDevEpochDay = c.getInt(11)
                )
            }
        }
        return out
    }

    fun upsertDevelopmentState(context: Context, careerId: String, state: PlayerDevelopmentState) {
        val db = getWritableDb(context, careerId)
        db.execSQL(
            """
            INSERT OR REPLACE INTO player_development_state (
                person_id, attr_blob_override, pers_blob_override, attr_progress_json,
                last_delta_json, individual_focus, intensity, mentor_id,
                monthly_minutes, monthly_matches, monthly_rating_sum, last_dev_epoch
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                state.personId,
                state.attrBlobOverride,
                state.persBlobOverride,
                state.attrProgressJson,
                state.lastDeltaJson,
                state.individualFocus,
                state.intensity.code,
                state.mentorId,
                state.monthlyMinutes.coerceAtLeast(0),
                state.monthlyMatches.coerceAtLeast(0),
                state.monthlyRatingSum.coerceAtLeast(0.0),
                state.lastDevEpochDay
            )
        )
    }

    fun upsertDevelopmentStatesBatch(context: Context, careerId: String, states: List<PlayerDevelopmentState>) {
        if (states.isEmpty()) return
        val db = getWritableDb(context, careerId)
        db.beginTransaction()
        try {
            val sql = """
                INSERT OR REPLACE INTO player_development_state (
                    person_id, attr_blob_override, pers_blob_override, attr_progress_json,
                    last_delta_json, individual_focus, intensity, mentor_id,
                    monthly_minutes, monthly_matches, monthly_rating_sum, last_dev_epoch
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
            for (s in states) {
                db.execSQL(
                    sql,
                    arrayOf(
                        s.personId,
                        s.attrBlobOverride,
                        s.persBlobOverride,
                        s.attrProgressJson,
                        s.lastDeltaJson,
                        s.individualFocus,
                        s.intensity.code,
                        s.mentorId,
                        s.monthlyMinutes.coerceAtLeast(0),
                        s.monthlyMatches.coerceAtLeast(0),
                        s.monthlyRatingSum.coerceAtLeast(0.0),
                        s.lastDevEpochDay
                    )
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun updatePlayerCaAndValue(
        context: Context,
        careerId: String,
        personId: Int,
        clubId: Int,
        newCa: Int,
        pa: Int,
        wage: Int,
        newValue: Int,
        contractEnd: String
    ) {
        val db = getWritableDb(context, careerId)
        val clampedCa = newCa.coerceIn(1, pa.coerceIn(1, 200))
        if (personId >= 1_000_000) {
            db.execSQL(
                "UPDATE gen_people SET ca = ?, value = ? WHERE id = ?",
                arrayOf(clampedCa, newValue.coerceAtLeast(0), personId)
            )
            return
        }
        val existing = getPersonOverride(personId)
        db.execSQL(
            """
            INSERT OR REPLACE INTO people_overrides (
                person_id, club_id, ca, pa, wage, value, contract_end, retired, job, is_player, is_staff
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                personId,
                existing?.clubId ?: clubId,
                clampedCa,
                existing?.pa ?: pa,
                existing?.wage ?: wage,
                newValue.coerceAtLeast(0),
                existing?.contractEnd?.ifBlank { contractEnd } ?: contractEnd,
                if (existing?.retired == true) 1 else 0,
                existing?.job ?: "player",
                if (existing?.isPlayer != false) 1 else 0,
                if (existing?.isStaff == true) 1 else 0
            )
        )
    }

    fun getFacilityUpgradeBonus(clubId: Int): Int {
        val db = getReadableDbIfActive() ?: return 0
        return runCatching {
            db.rawQuery("SELECT v FROM meta WHERE k = ? LIMIT 1", arrayOf("fac_bonus_$clubId")).use { c ->
                if (c.moveToFirst()) (c.getString(0)?.toIntOrNull() ?: 0) else 0
            }
        }.getOrDefault(0)
    }

    fun incrementFacilityUpgrade(context: Context, careerId: String, clubId: Int): Int {
        val db = getWritableDb(context, careerId)
        val next = (getFacilityUpgradeBonus(clubId) + 1).coerceAtMost(15)
        setMeta(db, "fac_bonus_$clubId", next.toString())
        return next
    }
}
