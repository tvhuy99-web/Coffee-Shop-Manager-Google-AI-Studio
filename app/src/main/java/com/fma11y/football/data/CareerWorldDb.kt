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
import com.fma11y.football.model.PlayerSeasonStatRow
import com.fma11y.football.model.ScoutReportRecord
import com.fma11y.football.model.ScoutingAssignment
import com.fma11y.football.model.ScoutingFocusType
import com.fma11y.football.model.ScoutingScope
import com.fma11y.football.model.SeasonHistoryRecord
import com.fma11y.football.model.TrainingIntensity
import org.json.JSONArray
import org.json.JSONObject
import com.fma11y.football.model.StaffSummary

class CareerWorldOpenHelper(context: Context, dbName: String) : SQLiteOpenHelper(context, dbName, null, 10) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        runCatching { db.enableWriteAheadLogging() }
    }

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
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS player_season_stats (
                person_id INTEGER NOT NULL,
                season_year INTEGER NOT NULL,
                club_id INTEGER NOT NULL,
                club_name TEXT NOT NULL DEFAULT '',
                apps INTEGER NOT NULL DEFAULT 0,
                goals INTEGER NOT NULL DEFAULT 0,
                assists INTEGER NOT NULL DEFAULT 0,
                yellow_cards INTEGER NOT NULL DEFAULT 0,
                red_cards INTEGER NOT NULL DEFAULT 0,
                clean_sheets INTEGER NOT NULL DEFAULT 0,
                motm INTEGER NOT NULL DEFAULT 0,
                rating_sum REAL NOT NULL DEFAULT 0.0,
                PRIMARY KEY (person_id, season_year)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_pss_season ON player_season_stats(season_year, club_id)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS season_history (
                season_year INTEGER NOT NULL,
                division_id TEXT NOT NULL,
                division_name TEXT NOT NULL DEFAULT '',
                champion_club_id INTEGER NOT NULL DEFAULT -1,
                champion_name TEXT NOT NULL DEFAULT '',
                user_club_id INTEGER NOT NULL DEFAULT -1,
                user_rank INTEGER NOT NULL DEFAULT 0,
                user_pts INTEGER NOT NULL DEFAULT 0,
                top_scorer_name TEXT NOT NULL DEFAULT '',
                top_scorer_goals INTEGER NOT NULL DEFAULT 0,
                poty_name TEXT NOT NULL DEFAULT '',
                ypoty_name TEXT NOT NULL DEFAULT '',
                promoted_json TEXT NOT NULL DEFAULT '[]',
                relegated_json TEXT NOT NULL DEFAULT '[]',
                prize_money_gbp INTEGER NOT NULL DEFAULT 0,
                retired_count INTEGER NOT NULL DEFAULT 0,
                expired_count INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (season_year, division_id)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS scout_reports (
                person_id INTEGER PRIMARY KEY,
                knowledge_pct INTEGER NOT NULL DEFAULT 0,
                grade TEXT NOT NULL DEFAULT 'C',
                ca_stars REAL NOT NULL DEFAULT 2.5,
                pa_stars REAL NOT NULL DEFAULT 3.0,
                estimated_fee_gbp INTEGER NOT NULL DEFAULT 0,
                pros_json TEXT NOT NULL DEFAULT '[]',
                cons_json TEXT NOT NULL DEFAULT '[]',
                summary_vi TEXT NOT NULL DEFAULT '',
                scout_name TEXT NOT NULL DEFAULT '',
                updated_epoch INTEGER NOT NULL DEFAULT 0,
                active_tracking INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS scouting_assignments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name_vi TEXT NOT NULL,
                scout_name TEXT NOT NULL DEFAULT '',
                position_filter TEXT NOT NULL DEFAULT 'ALL',
                min_age INTEGER NOT NULL DEFAULT 15,
                max_age INTEGER NOT NULL DEFAULT 36,
                max_fee_gbp INTEGER NOT NULL DEFAULT 50000000,
                scope_code TEXT NOT NULL DEFAULT 'DOMESTIC',
                focus_type TEXT NOT NULL DEFAULT 'FIRST_TEAM',
                active INTEGER NOT NULL DEFAULT 1,
                last_run_epoch INTEGER NOT NULL DEFAULT 0,
                found_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS match_snapshots (
                fixture_id TEXT PRIMARY KEY,
                match_seed INTEGER NOT NULL,
                home_club_id INTEGER NOT NULL,
                away_club_id INTEGER NOT NULL,
                home_name TEXT NOT NULL,
                away_name TEXT NOT NULL,
                squad_tier TEXT NOT NULL DEFAULT 'FIRST',
                knockout INTEGER NOT NULL DEFAULT 0,
                home_player_ids_json TEXT NOT NULL,
                away_player_ids_json TEXT NOT NULL,
                home_preset TEXT NOT NULL,
                away_preset TEXT NOT NULL,
                home_flags INTEGER NOT NULL DEFAULT -1,
                away_flags INTEGER NOT NULL DEFAULT -1,
                competition_label TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS attended_fixtures (
                fixture_id TEXT PRIMARY KEY,
                competition_type TEXT NOT NULL,
                competition_id TEXT NOT NULL,
                squad_tier TEXT NOT NULL DEFAULT 'FIRST',
                epoch_day INTEGER NOT NULL,
                home_club_id INTEGER NOT NULL,
                away_club_id INTEGER NOT NULL,
                home_name TEXT NOT NULL,
                away_name TEXT NOT NULL,
                competition_label TEXT NOT NULL DEFAULT '',
                knockout INTEGER NOT NULL DEFAULT 0,
                match_seed INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_attended_epoch ON attended_fixtures(epoch_day)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS club_finances (
                club_id INTEGER PRIMARY KEY,
                state_json TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ai_transfer_listings (
                person_id INTEGER PRIMARY KEY,
                club_id INTEGER NOT NULL,
                listing_type TEXT NOT NULL,
                asking_price_gbp INTEGER NOT NULL DEFAULT 0,
                listed_epoch_day INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ai_listings_type ON ai_transfer_listings(listing_type, club_id)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS club_ai_state (
                club_id INTEGER PRIMARY KEY,
                manager_id INTEGER NOT NULL DEFAULT 0,
                primary_formation TEXT NOT NULL DEFAULT '',
                tactical_familiarity INTEGER NOT NULL DEFAULT 72,
                last_updated_epoch INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS active_loans (
                person_id INTEGER PRIMARY KEY,
                parent_club_id INTEGER NOT NULL,
                loan_club_id INTEGER NOT NULL,
                loan_wage_pct INTEGER NOT NULL DEFAULT 70,
                end_year INTEGER NOT NULL,
                end_month INTEGER NOT NULL DEFAULT 6
            )
            """.trimIndent()
        )



    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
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

data class MatchSnapshotRecord(
    val fixtureId: String,
    val matchSeed: Long,
    val homeClubId: Int,
    val awayClubId: Int,
    val homeName: String,
    val awayName: String,
    val squadTier: String = CareerWorldDb.TIER_FIRST,
    val knockout: Boolean = false,
    val homePlayerIds: List<Int> = emptyList(),
    val awayPlayerIds: List<Int> = emptyList(),
    val homePreset: String = "",
    val awayPreset: String = "",
    val homeFlags: Long = -1L,
    val awayFlags: Long = -1L,
    val competitionLabel: String = ""
)

data class AttendedFixtureRecord(
    val fixtureId: String,
    val competitionType: String,
    val competitionId: String,
    val squadTier: String = CareerWorldDb.TIER_FIRST,
    val epochDay: Int,
    val homeClubId: Int,
    val awayClubId: Int,
    val homeName: String,
    val awayName: String,
    val competitionLabel: String = "",
    val knockout: Boolean = false,
    val matchSeed: Long = 0L
)

data class AiTransferListingRow(
    val personId: Int,
    val clubId: Int,
    val listingType: String,
    val askingPriceGbp: Int,
    val listedEpochDay: Int
)

data class ClubAiStateRow(
    val clubId: Int,
    val managerId: Int,
    val primaryFormation: String,
    val tacticalFamiliarity: Int,
    val lastUpdatedEpoch: Int
)

data class ActiveLoanRow(
    val personId: Int,
    val parentClubId: Int,
    val loanClubId: Int,
    val loanWagePct: Int,
    val endYear: Int,
    val endMonth: Int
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

    fun closeActiveCareer() {
        synchronized(this) {
            runCatching { helper?.close() }
            helper = null
            activeCareerId = ""
        }
    }

    fun checkpointActiveCareer() {
        synchronized(this) {
            val h = helper ?: return
            runCatching {
                h.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { c ->
                    c.moveToFirst()
                }
            }
        }
    }

    fun deleteCareerDatabase(context: Context, careerId: String) {
        val clean = careerId.trim()
        if (clean.isEmpty()) return
        synchronized(this) {
            if (activeCareerId == clean) {
                runCatching { helper?.close() }
                helper = null
                activeCareerId = ""
            }
            val dbName = dbNameFor(clean)
            runCatching { context.applicationContext.deleteDatabase(dbName) }
            val dbFile = context.applicationContext.getDatabasePath(dbName)
            listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
                val f = java.io.File(dbFile.path + suffix)
                if (f.exists()) runCatching { f.delete() }
            }
        }
    }

    fun getActiveCareerId(): String = activeCareerId

    fun getWritableDb(context: Context, careerId: String): SQLiteDatabase {
        val clean = careerId.trim()
        synchronized(this) {
            if (clean.isNotEmpty() && (activeCareerId != clean || helper == null)) {
                runCatching { helper?.close() }
                activeCareerId = clean
                helper = CareerWorldOpenHelper(context.applicationContext, dbNameFor(clean))
            }
            val currentHelper = helper
                ?: throw IllegalStateException("CareerWorldDb has no active career initialized (careerId='$careerId')")
            return currentHelper.writableDatabase
        }
    }

    fun getReadableDbIfActive(): SQLiteDatabase? {
        synchronized(this) {
            if (activeCareerId.isBlank()) return null
            val currentHelper = helper ?: return null
            return runCatching { currentHelper.readableDatabase }.getOrNull()
        }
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
        val existingTier = db.rawQuery(
            "SELECT squad_tier FROM squad_tier_overrides WHERE person_id = ? LIMIT 1",
            arrayOf(personId.toString())
        ).use { c -> if (c.moveToFirst()) (c.getString(0) ?: TIER_FIRST) else TIER_FIRST }
        db.execSQL(
            "INSERT OR REPLACE INTO squad_tier_overrides(person_id, squad_tier, u21_match_fit) VALUES(?, ?, ?)",
            arrayOf(personId, existingTier, if (available) 1 else 0)
        )
    }

    fun loadGeneratedClubs(context: Context, careerId: String): List<ClubInfo> {
        setActiveCareer(context, careerId)
        val db = getReadableDbIfActive() ?: return emptyList()
        data class RawGenClub(val id: Int, val divisionId: String, val name: String, val budgetM: Double, val rep: Int)
        val raw = mutableListOf<RawGenClub>()
        db.rawQuery(
            "SELECT id, division_id, name, budget_m, reputation FROM gen_clubs ORDER BY reputation DESC, name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                raw.add(RawGenClub(c.getInt(0), c.getString(1), c.getString(2), c.getDouble(3), c.getInt(4)))
            }
        }
        val byDiv = raw.groupBy { it.divisionId }
        val rankInDiv = HashMap<Int, Pair<Int, Int>>()
        byDiv.values.forEach { divClubs ->
            val sorted = divClubs.sortedByDescending { it.rep }
            val n = sorted.size.coerceAtLeast(1)
            sorted.forEachIndexed { idx, cl -> rankInDiv[cl.id] = (idx + 1) to n }
        }
        return raw.map { cl ->
            val (rank, total) = rankInDiv[cl.id] ?: (1 to 1)
            val pct = rank.toDouble() / total.toDouble()
            val (pred, exp) = when {
                pct <= 0.15 -> "Ứng viên vô địch" to "Cạnh tranh chức vô địch"
                pct <= 0.35 -> "Top đầu BXH" to "Kết thúc trong nhóm dẫn đầu"
                pct <= 0.65 -> "Giữa bảng xếp hạng" to "Giữ vững vị trí giữa BXH"
                else -> "Nửa dưới BXH" to "Nỗ lực trụ hạng thành công"
            }
            ClubInfo(
                id = "c_${cl.id}",
                divisionId = cl.divisionId,
                name = cl.name,
                transferBudgetGbpMillions = cl.budgetM,
                mediaPrediction = pred,
                boardExpectation = exp
            )
        }
    }

    fun getGeneratedPlayersByIds(ids: Collection<Int>): Map<Int, PlayerSummary> {
        val db = getReadableDbIfActive() ?: return emptyMap()
        val cleanIds = ids.filter { it >= 1_000_000 }.distinct()
        if (cleanIds.isEmpty()) return emptyMap()
        val out = LinkedHashMap<Int, PlayerSummary>()
        cleanIds.chunked(500).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            db.rawQuery(
                "SELECT id, first_name, second_name, common_name, birth_year, nation_id, club_id, squad_number, ca, pa, wage, value, pos_blob FROM gen_people WHERE id IN ($ph) AND is_player = 1",
                args
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getInt(0)
                    val common = c.getString(3) ?: ""
                    val full = if (common.isNotBlank()) common else "${c.getString(1)} ${c.getString(2)}".trim()
                    val posBlob = c.getBlob(12)
                    out[id] = PlayerSummary(
                        id = id,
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
                }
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
        db.beginTransaction()
        try {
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
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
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

    fun recordPlayerMatchStatsBatch(context: Context, careerId: String, rows: List<PlayerSeasonStatRow>) {
        if (rows.isEmpty() || careerId.isBlank()) return
        val validRows = rows.filter { it.personId > 0 }
        if (validRows.isEmpty()) return
        val db = getWritableDb(context, careerId)
        db.beginTransaction()
        try {
            // Batch-prefetch existing rows per seasonYear to avoid N+1 SELECTs while keeping minSdk 24 SQLite compatibility.
            val existing = HashMap<Pair<Int, Int>, PlayerSeasonStatRow>()
            validRows.groupBy { it.seasonYear }.forEach { (seasonYear, seasonRows) ->
                seasonRows.map { it.personId }.distinct().chunked(500).forEach { chunk ->
                    val ph = chunk.joinToString(",") { "?" }
                    val args = Array(chunk.size + 1) { idx ->
                        if (idx == 0) seasonYear.toString() else chunk[idx - 1].toString()
                    }
                    db.rawQuery(
                        "SELECT person_id, season_year, club_id, club_name, apps, goals, assists, yellow_cards, red_cards, clean_sheets, motm, rating_sum FROM player_season_stats WHERE season_year = ? AND person_id IN ($ph)",
                        args
                    ).use { c ->
                        while (c.moveToNext()) {
                            val pid = c.getInt(0)
                            val sy = c.getInt(1)
                            existing[pid to sy] = PlayerSeasonStatRow(
                                personId = pid,
                                seasonYear = sy,
                                clubId = c.getInt(2),
                                clubName = c.getString(3) ?: "",
                                apps = c.getInt(4),
                                goals = c.getInt(5),
                                assists = c.getInt(6),
                                yellowCards = c.getInt(7),
                                redCards = c.getInt(8),
                                cleanSheets = c.getInt(9),
                                motm = c.getInt(10),
                                ratingSum = c.getDouble(11)
                            )
                        }
                    }
                }
            }
            for (r in validRows) {
                val key = r.personId to r.seasonYear
                val cur = existing[key]
                val merged = PlayerSeasonStatRow(
                    personId = r.personId,
                    seasonYear = r.seasonYear,
                    clubId = r.clubId,
                    clubName = r.clubName,
                    apps = (cur?.apps ?: 0) + r.apps,
                    goals = (cur?.goals ?: 0) + r.goals,
                    assists = (cur?.assists ?: 0) + r.assists,
                    yellowCards = (cur?.yellowCards ?: 0) + r.yellowCards,
                    redCards = (cur?.redCards ?: 0) + r.redCards,
                    cleanSheets = (cur?.cleanSheets ?: 0) + r.cleanSheets,
                    motm = (cur?.motm ?: 0) + r.motm,
                    ratingSum = (cur?.ratingSum ?: 0.0) + r.ratingSum
                )
                existing[key] = merged
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO player_season_stats (
                        person_id, season_year, club_id, club_name, apps, goals, assists,
                        yellow_cards, red_cards, clean_sheets, motm, rating_sum
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                    arrayOf(
                        merged.personId,
                        merged.seasonYear,
                        merged.clubId,
                        merged.clubName,
                        merged.apps,
                        merged.goals,
                        merged.assists,
                        merged.yellowCards,
                        merged.redCards,
                        merged.cleanSheets,
                        merged.motm,
                        merged.ratingSum
                    )
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getPlayerSeasonStat(personId: Int, seasonYear: Int): PlayerSeasonStatRow? {
        val db = getReadableDbIfActive() ?: return null
        db.rawQuery(
            """
            SELECT person_id, season_year, club_id, club_name, apps, goals, assists,
                   yellow_cards, red_cards, clean_sheets, motm, rating_sum
            FROM player_season_stats WHERE person_id = ? AND season_year = ? LIMIT 1
            """.trimIndent(),
            arrayOf(personId.toString(), seasonYear.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return PlayerSeasonStatRow(
                personId = c.getInt(0),
                seasonYear = c.getInt(1),
                clubId = c.getInt(2),
                clubName = c.getString(3) ?: "",
                apps = c.getInt(4),
                goals = c.getInt(5),
                assists = c.getInt(6),
                yellowCards = c.getInt(7),
                redCards = c.getInt(8),
                cleanSheets = c.getInt(9),
                motm = c.getInt(10),
                ratingSum = c.getDouble(11)
            )
        }
    }

    fun getPlayerCareerHistory(personId: Int): List<PlayerSeasonStatRow> {
        val db = getReadableDbIfActive() ?: return emptyList()
        val out = mutableListOf<PlayerSeasonStatRow>()
        db.rawQuery(
            """
            SELECT person_id, season_year, club_id, club_name, apps, goals, assists,
                   yellow_cards, red_cards, clean_sheets, motm, rating_sum
            FROM player_season_stats WHERE person_id = ? ORDER BY season_year DESC
            """.trimIndent(),
            arrayOf(personId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    PlayerSeasonStatRow(
                        personId = c.getInt(0),
                        seasonYear = c.getInt(1),
                        clubId = c.getInt(2),
                        clubName = c.getString(3) ?: "",
                        apps = c.getInt(4),
                        goals = c.getInt(5),
                        assists = c.getInt(6),
                        yellowCards = c.getInt(7),
                        redCards = c.getInt(8),
                        cleanSheets = c.getInt(9),
                        motm = c.getInt(10),
                        ratingSum = c.getDouble(11)
                    )
                )
            }
        }
        return out
    }

    fun getSeasonStatsForClubs(seasonYear: Int, clubIds: Set<Int>): List<PlayerSeasonStatRow> {
        val db = getReadableDbIfActive() ?: return emptyList()
        if (clubIds.isEmpty()) return emptyList()
        val out = mutableListOf<PlayerSeasonStatRow>()
        clubIds.toList().chunked(500).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            val args = Array(chunk.size + 1) { idx ->
                if (idx == 0) seasonYear.toString() else chunk[idx - 1].toString()
            }
            db.rawQuery(
                """
                SELECT person_id, season_year, club_id, club_name, apps, goals, assists,
                       yellow_cards, red_cards, clean_sheets, motm, rating_sum
                FROM player_season_stats WHERE season_year = ? AND club_id IN ($ph)
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        PlayerSeasonStatRow(
                            personId = c.getInt(0),
                            seasonYear = c.getInt(1),
                            clubId = c.getInt(2),
                            clubName = c.getString(3) ?: "",
                            apps = c.getInt(4),
                            goals = c.getInt(5),
                            assists = c.getInt(6),
                            yellowCards = c.getInt(7),
                            redCards = c.getInt(8),
                            cleanSheets = c.getInt(9),
                            motm = c.getInt(10),
                            ratingSum = c.getDouble(11)
                        )
                    )
                }
            }
        }
        return out
    }

    fun saveSeasonHistory(context: Context, careerId: String, rec: SeasonHistoryRecord) {
        val db = getWritableDb(context, careerId)
        val promArr = JSONArray().apply { rec.promotedNames.forEach { put(it) } }
        val relArr = JSONArray().apply { rec.relegatedNames.forEach { put(it) } }
        db.execSQL(
            """
            INSERT OR REPLACE INTO season_history (
                season_year, division_id, division_name, champion_club_id, champion_name,
                user_club_id, user_rank, user_pts, top_scorer_name, top_scorer_goals,
                poty_name, ypoty_name, promoted_json, relegated_json, prize_money_gbp,
                retired_count, expired_count
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                rec.seasonYear,
                rec.divisionId,
                rec.divisionName,
                rec.championClubId,
                rec.championName,
                rec.userClubId,
                rec.userRank,
                rec.userPts,
                rec.topScorerName,
                rec.topScorerGoals,
                rec.potyName,
                rec.ypotyName,
                promArr.toString(),
                relArr.toString(),
                rec.prizeMoneyGbp,
                rec.retiredCount,
                rec.expiredCount
            )
        )
    }

    fun loadSeasonHistoryList(): List<SeasonHistoryRecord> {
        val db = getReadableDbIfActive() ?: return emptyList()
        val out = mutableListOf<SeasonHistoryRecord>()
        db.rawQuery(
            """
            SELECT season_year, division_id, division_name, champion_club_id, champion_name,
                   user_club_id, user_rank, user_pts, top_scorer_name, top_scorer_goals,
                   poty_name, ypoty_name, promoted_json, relegated_json, prize_money_gbp,
                   retired_count, expired_count
            FROM season_history ORDER BY season_year DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val promList = mutableListOf<String>()
                runCatching {
                    val a = JSONArray(c.getString(12) ?: "[]")
                    for (i in 0 until a.length()) promList.add(a.optString(i))
                }
                val relList = mutableListOf<String>()
                runCatching {
                    val a = JSONArray(c.getString(13) ?: "[]")
                    for (i in 0 until a.length()) relList.add(a.optString(i))
                }
                out.add(
                    SeasonHistoryRecord(
                        seasonYear = c.getInt(0),
                        divisionId = c.getString(1) ?: "",
                        divisionName = c.getString(2) ?: "",
                        championClubId = c.getInt(3),
                        championName = c.getString(4) ?: "",
                        userClubId = c.getInt(5),
                        userRank = c.getInt(6),
                        userPts = c.getInt(7),
                        topScorerName = c.getString(8) ?: "",
                        topScorerGoals = c.getInt(9),
                        potyName = c.getString(10) ?: "",
                        ypotyName = c.getString(11) ?: "",
                        promotedNames = promList,
                        relegatedNames = relList,
                        prizeMoneyGbp = c.getLong(14),
                        retiredCount = c.getInt(15),
                        expiredCount = c.getInt(16)
                    )
                )
            }
        }
        return out
    }

    fun loadClubDivisionOverrides(): Map<Int, String> {
        val db = getReadableDbIfActive() ?: return emptyMap()
        val raw = runCatching {
            db.rawQuery("SELECT v FROM meta WHERE k = 'club_division_overrides' LIMIT 1", null).use { c ->
                if (c.moveToFirst()) (c.getString(0) ?: "") else ""
            }
        }.getOrDefault("")
        if (raw.isBlank()) return emptyMap()
        val out = HashMap<Int, String>()
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "")
                val id = k.toIntOrNull()
                if (id != null && v.isNotBlank()) out[id] = v
            }
        }
        return out
    }

    fun saveClubDivisionOverrides(context: Context, careerId: String, overrides: Map<Int, String>) {
        val db = getWritableDb(context, careerId)
        val merged = loadClubDivisionOverrides().toMutableMap()
        merged.putAll(overrides)
        val obj = JSONObject()
        merged.forEach { (k, v) -> obj.put(k.toString(), v) }
        setMeta(db, "club_division_overrides", obj.toString())
    }

    fun markPlayerRetiredOrFree(
        context: Context,
        careerId: String,
        personId: Int,
        ca: Int,
        pa: Int,
        wage: Int,
        value: Int,
        retired: Boolean
    ) {
        val db = getWritableDb(context, careerId)
        if (personId >= 1_000_000) {
            if (retired) {
                db.execSQL(
                    "UPDATE gen_people SET club_id = -1, wage = 0, value = 0, contract_end = '', is_player = 0 WHERE id = ?",
                    arrayOf(personId)
                )
            } else {
                db.execSQL(
                    "UPDATE gen_people SET club_id = -1, wage = 0, contract_end = '' WHERE id = ?",
                    arrayOf(personId)
                )
            }
            return
        }
        db.execSQL(
            """
            INSERT OR REPLACE INTO people_overrides (
                person_id, club_id, ca, pa, wage, value, contract_end, retired, job, is_player, is_staff
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                personId,
                -1,
                ca,
                pa,
                if (retired) 0 else wage,
                if (retired) 0 else value,
                "",
                if (retired) 1 else 0,
                "player",
                if (retired) 0 else 1,
                0
            )
        )
    }

    fun upsertScoutReport(context: Context, careerId: String, rec: ScoutReportRecord) {
        val db = getWritableDb(context, careerId)
        val prosArr = JSONArray().apply { rec.pros.forEach { put(it) } }
        val consArr = JSONArray().apply { rec.cons.forEach { put(it) } }
        db.execSQL(
            """
            INSERT OR REPLACE INTO scout_reports (
                person_id, knowledge_pct, grade, ca_stars, pa_stars, estimated_fee_gbp,
                pros_json, cons_json, summary_vi, scout_name, updated_epoch, active_tracking
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                rec.personId,
                rec.knowledgePct.coerceIn(0, 100),
                rec.grade,
                rec.caStars,
                rec.paStars,
                rec.estimatedFeeGbp.coerceAtLeast(0L),
                prosArr.toString(),
                consArr.toString(),
                rec.summaryVi,
                rec.scoutName,
                rec.updatedEpoch,
                if (rec.activeTracking) 1 else 0
            )
        )
    }

    private fun readScoutReportCursor(c: android.database.Cursor): ScoutReportRecord {
        val pros = mutableListOf<String>()
        runCatching {
            val a = JSONArray(c.getString(6) ?: "[]")
            for (i in 0 until a.length()) pros.add(a.optString(i))
        }
        val cons = mutableListOf<String>()
        runCatching {
            val a = JSONArray(c.getString(7) ?: "[]")
            for (i in 0 until a.length()) cons.add(a.optString(i))
        }
        return ScoutReportRecord(
            personId = c.getInt(0),
            knowledgePct = c.getInt(1),
            grade = c.getString(2) ?: "C",
            caStars = c.getDouble(3),
            paStars = c.getDouble(4),
            estimatedFeeGbp = c.getLong(5),
            pros = pros,
            cons = cons,
            summaryVi = c.getString(8) ?: "",
            scoutName = c.getString(9) ?: "Đội ngũ Tuyển trạch",
            updatedEpoch = c.getInt(10),
            activeTracking = c.getInt(11) == 1
        )
    }

    fun getScoutReport(personId: Int): ScoutReportRecord? {
        val db = getReadableDbIfActive() ?: return null
        db.rawQuery(
            """
            SELECT person_id, knowledge_pct, grade, ca_stars, pa_stars, estimated_fee_gbp,
                   pros_json, cons_json, summary_vi, scout_name, updated_epoch, active_tracking
            FROM scout_reports WHERE person_id = ? LIMIT 1
            """.trimIndent(),
            arrayOf(personId.toString())
        ).use { c ->
            return if (c.moveToFirst()) readScoutReportCursor(c) else null
        }
    }

    fun loadAllScoutReports(): List<ScoutReportRecord> {
        val db = getReadableDbIfActive() ?: return emptyList()
        val out = mutableListOf<ScoutReportRecord>()
        db.rawQuery(
            """
            SELECT person_id, knowledge_pct, grade, ca_stars, pa_stars, estimated_fee_gbp,
                   pros_json, cons_json, summary_vi, scout_name, updated_epoch, active_tracking
            FROM scout_reports ORDER BY updated_epoch DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) out.add(readScoutReportCursor(c))
        }
        return out
    }

    fun loadActiveTrackedScoutReports(): List<ScoutReportRecord> {
        val db = getReadableDbIfActive() ?: return emptyList()
        val out = mutableListOf<ScoutReportRecord>()
        db.rawQuery(
            """
            SELECT person_id, knowledge_pct, grade, ca_stars, pa_stars, estimated_fee_gbp,
                   pros_json, cons_json, summary_vi, scout_name, updated_epoch, active_tracking
            FROM scout_reports WHERE active_tracking = 1 AND knowledge_pct < 100
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) out.add(readScoutReportCursor(c))
        }
        return out
    }

    fun insertScoutingAssignment(context: Context, careerId: String, a: ScoutingAssignment): Int {
        val db = getWritableDb(context, careerId)
        db.execSQL(
            """
            INSERT INTO scouting_assignments (
                name_vi, scout_name, position_filter, min_age, max_age, max_fee_gbp,
                scope_code, focus_type, active, last_run_epoch, found_count
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                a.nameVi,
                a.scoutName,
                a.positionFilter,
                a.minAge,
                a.maxAge,
                a.maxFeeGbp,
                a.scope.code,
                a.focusType.code,
                if (a.active) 1 else 0,
                a.lastRunEpoch,
                a.foundCount
            )
        )
        db.rawQuery("SELECT last_insert_rowid()", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun updateScoutingAssignment(context: Context, careerId: String, a: ScoutingAssignment) {
        val db = getWritableDb(context, careerId)
        db.execSQL(
            """
            UPDATE scouting_assignments
            SET name_vi = ?, scout_name = ?, position_filter = ?, min_age = ?, max_age = ?,
                max_fee_gbp = ?, scope_code = ?, focus_type = ?, active = ?, last_run_epoch = ?, found_count = ?
            WHERE id = ?
            """.trimIndent(),
            arrayOf(
                a.nameVi,
                a.scoutName,
                a.positionFilter,
                a.minAge,
                a.maxAge,
                a.maxFeeGbp,
                a.scope.code,
                a.focusType.code,
                if (a.active) 1 else 0,
                a.lastRunEpoch,
                a.foundCount,
                a.id
            )
        )
    }

    fun deleteScoutingAssignment(context: Context, careerId: String, assignmentId: Int) {
        val db = getWritableDb(context, careerId)
        db.execSQL("DELETE FROM scouting_assignments WHERE id = ?", arrayOf(assignmentId))
    }

    fun loadScoutingAssignments(): List<ScoutingAssignment> {
        val db = getReadableDbIfActive() ?: return emptyList()
        val out = mutableListOf<ScoutingAssignment>()
        db.rawQuery(
            """
            SELECT id, name_vi, scout_name, position_filter, min_age, max_age, max_fee_gbp,
                   scope_code, focus_type, active, last_run_epoch, found_count
            FROM scouting_assignments ORDER BY active DESC, id DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ScoutingAssignment(
                        id = c.getInt(0),
                        nameVi = c.getString(1) ?: "",
                        scoutName = c.getString(2) ?: "Đội ngũ Tuyển trạch",
                        positionFilter = c.getString(3) ?: "ALL",
                        minAge = c.getInt(4),
                        maxAge = c.getInt(5),
                        maxFeeGbp = c.getLong(6),
                        scope = ScoutingScope.fromCode(c.getString(7) ?: "DOMESTIC"),
                        focusType = ScoutingFocusType.fromCode(c.getString(8) ?: "FIRST_TEAM"),
                        active = c.getInt(9) == 1,
                        lastRunEpoch = c.getInt(10),
                        foundCount = c.getInt(11)
                    )
                )
            }
        }
        return out
    }

    fun getScoutingScope(context: Context, careerId: String): ScoutingScope {
        if (careerId.isBlank()) return ScoutingScope.DOMESTIC
        val code = getMeta(context, careerId, "scouting_scope")
        return ScoutingScope.fromCode(code.ifBlank { "DOMESTIC" })
    }

    fun setScoutingScope(context: Context, careerId: String, scope: ScoutingScope) {
        if (careerId.isBlank()) return
        val db = getWritableDb(context, careerId)
        setMeta(db, "scouting_scope", scope.code)
    }


    fun reassignStaffClub(
        context: Context,
        careerId: String,
        staffId: Int,
        newClubId: Int,
        ca: Int,
        wage: Int,
        job: String = "manager",
        contractEnd: String = ""
    ) {
        if (careerId.isBlank() || staffId <= 0) return
        val db = getWritableDb(context, careerId)
        if (staffId >= 1_000_000) {
            db.execSQL(
                "UPDATE gen_people SET club_id = ?, wage = ? WHERE id = ?",
                arrayOf(newClubId, wage.coerceAtLeast(0), staffId)
            )
            return
        }
        db.execSQL(
            """
            INSERT OR REPLACE INTO people_overrides (
                person_id, club_id, ca, pa, wage, value, contract_end, retired, job, is_player, is_staff
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(staffId, newClubId, ca, ca, wage.coerceAtLeast(0), 0, contractEnd, 0, job, 0, 1)
        )
    }

    fun getStaffClubOverrides(): Map<Int, Int> {
        val db = getReadableDbIfActive() ?: return emptyMap()
        val out = HashMap<Int, Int>()
        db.rawQuery("SELECT person_id, club_id FROM people_overrides WHERE is_staff = 1", null).use { c ->
            while (c.moveToNext()) out[c.getInt(0)] = c.getInt(1)
        }
        return out
    }


    private fun intListToJson(ids: List<Int>): String {
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        return arr.toString()
    }

    private fun jsonToIntList(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<Int>(arr.length())
            for (i in 0 until arr.length()) out.add(arr.getInt(i))
            out
        }.getOrDefault(emptyList())
    }

    fun saveMatchSnapshot(context: Context, careerId: String, snap: MatchSnapshotRecord) {
        if (careerId.isBlank() || snap.fixtureId.isBlank()) return
        saveMatchSnapshotsBatch(context, careerId, listOf(snap))
    }

    fun saveMatchSnapshotsBatch(context: Context, careerId: String, snaps: List<MatchSnapshotRecord>) {
        if (careerId.isBlank() || snaps.isEmpty()) return
        val db = getWritableDb(context, careerId)
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(
                """
                INSERT OR REPLACE INTO match_snapshots (
                    fixture_id, match_seed, home_club_id, away_club_id, home_name, away_name,
                    squad_tier, knockout, home_player_ids_json, away_player_ids_json,
                    home_preset, away_preset, home_flags, away_flags, competition_label
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent()
            )
            for (snap in snaps) {
                if (snap.fixtureId.isBlank()) continue
                stmt.clearBindings()
                stmt.bindString(1, snap.fixtureId)
                stmt.bindLong(2, snap.matchSeed)
                stmt.bindLong(3, snap.homeClubId.toLong())
                stmt.bindLong(4, snap.awayClubId.toLong())
                stmt.bindString(5, snap.homeName)
                stmt.bindString(6, snap.awayName)
                stmt.bindString(7, snap.squadTier)
                stmt.bindLong(8, if (snap.knockout) 1L else 0L)
                stmt.bindString(9, intListToJson(snap.homePlayerIds))
                stmt.bindString(10, intListToJson(snap.awayPlayerIds))
                stmt.bindString(11, snap.homePreset)
                stmt.bindString(12, snap.awayPreset)
                stmt.bindLong(13, snap.homeFlags)
                stmt.bindLong(14, snap.awayFlags)
                stmt.bindString(15, snap.competitionLabel)
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getMatchSnapshot(context: Context, careerId: String, fixtureId: String): MatchSnapshotRecord? {
        if (careerId.isBlank() || fixtureId.isBlank()) return null
        val db = getWritableDb(context, careerId)
        db.rawQuery(
            """
            SELECT fixture_id, match_seed, home_club_id, away_club_id, home_name, away_name,
                   squad_tier, knockout, home_player_ids_json, away_player_ids_json,
                   home_preset, away_preset, home_flags, away_flags, competition_label
            FROM match_snapshots WHERE fixture_id = ? LIMIT 1
            """.trimIndent(),
            arrayOf(fixtureId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return MatchSnapshotRecord(
                fixtureId = c.getString(0),
                matchSeed = c.getLong(1),
                homeClubId = c.getInt(2),
                awayClubId = c.getInt(3),
                homeName = c.getString(4),
                awayName = c.getString(5),
                squadTier = c.getString(6),
                knockout = c.getInt(7) != 0,
                homePlayerIds = jsonToIntList(c.getString(8)),
                awayPlayerIds = jsonToIntList(c.getString(9)),
                homePreset = c.getString(10),
                awayPreset = c.getString(11),
                homeFlags = c.getLong(12),
                awayFlags = c.getLong(13),
                competitionLabel = c.getString(14)
            )
        }
    }

    fun setAttendedFixture(context: Context, careerId: String, record: AttendedFixtureRecord) {
        if (careerId.isBlank() || record.fixtureId.isBlank()) return
        val db = getWritableDb(context, careerId)
        db.execSQL(
            """
            INSERT OR REPLACE INTO attended_fixtures (
                fixture_id, competition_type, competition_id, squad_tier, epoch_day,
                home_club_id, away_club_id, home_name, away_name, competition_label, knockout, match_seed
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                record.fixtureId,
                record.competitionType,
                record.competitionId,
                record.squadTier,
                record.epochDay,
                record.homeClubId,
                record.awayClubId,
                record.homeName,
                record.awayName,
                record.competitionLabel,
                if (record.knockout) 1 else 0,
                record.matchSeed
            )
        )
    }

    fun removeAttendedFixture(context: Context, careerId: String, fixtureId: String) {
        if (careerId.isBlank() || fixtureId.isBlank()) return
        val db = getWritableDb(context, careerId)
        db.execSQL("DELETE FROM attended_fixtures WHERE fixture_id = ?", arrayOf(fixtureId))
    }

    fun isFixtureAttended(context: Context, careerId: String, fixtureId: String): Boolean {
        if (careerId.isBlank() || fixtureId.isBlank()) return false
        val db = getWritableDb(context, careerId)
        db.rawQuery("SELECT 1 FROM attended_fixtures WHERE fixture_id = ? LIMIT 1", arrayOf(fixtureId)).use { c ->
            return c.moveToFirst()
        }
    }

    fun getAttendedFixtureIdsForDay(context: Context, careerId: String, epochDay: Int): Set<String> {
        if (careerId.isBlank()) return emptySet()
        val db = getWritableDb(context, careerId)
        val out = HashSet<String>()
        db.rawQuery("SELECT fixture_id FROM attended_fixtures WHERE epoch_day = ?", arrayOf(epochDay.toString())).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun getAttendedFixturesForDay(context: Context, careerId: String, epochDay: Int): List<AttendedFixtureRecord> {
        if (careerId.isBlank()) return emptyList()
        val db = getWritableDb(context, careerId)
        val out = mutableListOf<AttendedFixtureRecord>()
        db.rawQuery(
            """
            SELECT fixture_id, competition_type, competition_id, squad_tier, epoch_day,
                   home_club_id, away_club_id, home_name, away_name, competition_label, knockout, match_seed
            FROM attended_fixtures WHERE epoch_day <= ? ORDER BY epoch_day ASC, fixture_id ASC
            """.trimIndent(),
            arrayOf(epochDay.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    AttendedFixtureRecord(
                        fixtureId = c.getString(0),
                        competitionType = c.getString(1),
                        competitionId = c.getString(2),
                        squadTier = c.getString(3),
                        epochDay = c.getInt(4),
                        homeClubId = c.getInt(5),
                        awayClubId = c.getInt(6),
                        homeName = c.getString(7),
                        awayName = c.getString(8),
                        competitionLabel = c.getString(9),
                        knockout = c.getInt(10) != 0,
                        matchSeed = c.getLong(11)
                    )
                )
            }
        }
        return out
    }

    fun saveClubFinanceJson(context: Context, careerId: String, clubId: Int, stateJson: String) {
        if (careerId.isBlank() || clubId <= 0) return
        val db = getWritableDb(context, careerId)
        db.execSQL(
            "INSERT OR REPLACE INTO club_finances (club_id, state_json) VALUES (?, ?)",
            arrayOf(clubId, stateJson)
        )
    }

    fun getClubFinanceJson(context: Context, careerId: String, clubId: Int): String? {
        if (careerId.isBlank() || clubId <= 0) return null
        val db = getWritableDb(context, careerId)
        db.rawQuery("SELECT state_json FROM club_finances WHERE club_id = ? LIMIT 1", arrayOf(clubId.toString())).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun upsertAiTransferListing(
        context: Context,
        careerId: String,
        personId: Int,
        clubId: Int,
        listingType: String,
        askingPriceGbp: Int,
        listedEpochDay: Int
    ) {
        if (careerId.isBlank() || personId <= 0 || clubId <= 0) return
        val db = getWritableDb(context, careerId)
        db.execSQL(
            """
            INSERT OR REPLACE INTO ai_transfer_listings (
                person_id, club_id, listing_type, asking_price_gbp, listed_epoch_day
            ) VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(personId, clubId, listingType, askingPriceGbp.coerceAtLeast(0), listedEpochDay)
        )
    }

    fun removeAiTransferListing(context: Context, careerId: String, personId: Int) {
        if (careerId.isBlank() || personId <= 0) return
        val db = getWritableDb(context, careerId)
        db.execSQL("DELETE FROM ai_transfer_listings WHERE person_id = ?", arrayOf(personId))
    }

    fun getAiTransferListings(
        context: Context,
        careerId: String,
        listingType: String? = null,
        limit: Int = 80
    ): List<AiTransferListingRow> {
        if (careerId.isBlank()) return emptyList()
        val db = getWritableDb(context, careerId)
        val out = mutableListOf<AiTransferListingRow>()
        val sql = if (listingType.isNullOrBlank()) {
            "SELECT person_id, club_id, listing_type, asking_price_gbp, listed_epoch_day FROM ai_transfer_listings ORDER BY listed_epoch_day DESC LIMIT ?"
        } else {
            "SELECT person_id, club_id, listing_type, asking_price_gbp, listed_epoch_day FROM ai_transfer_listings WHERE listing_type = ? ORDER BY listed_epoch_day DESC LIMIT ?"
        }
        val args = if (listingType.isNullOrBlank()) arrayOf(limit.toString()) else arrayOf(listingType, limit.toString())
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    AiTransferListingRow(
                        personId = c.getInt(0),
                        clubId = c.getInt(1),
                        listingType = c.getString(2),
                        askingPriceGbp = c.getInt(3),
                        listedEpochDay = c.getInt(4)
                    )
                )
            }
        }
        return out
    }

    fun getClubAiState(context: Context, careerId: String, clubId: Int): ClubAiStateRow? {
        if (careerId.isBlank() || clubId <= 0) return null
        val db = getWritableDb(context, careerId)
        db.rawQuery(
            "SELECT club_id, manager_id, primary_formation, tactical_familiarity, last_updated_epoch FROM club_ai_state WHERE club_id = ? LIMIT 1",
            arrayOf(clubId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return ClubAiStateRow(
                clubId = c.getInt(0),
                managerId = c.getInt(1),
                primaryFormation = c.getString(2) ?: "",
                tacticalFamiliarity = c.getInt(3),
                lastUpdatedEpoch = c.getInt(4)
            )
        }
    }

    fun upsertClubAiState(context: Context, careerId: String, row: ClubAiStateRow) {
        if (careerId.isBlank() || row.clubId <= 0) return
        val db = getWritableDb(context, careerId)
        db.execSQL(
            """
            INSERT OR REPLACE INTO club_ai_state (
                club_id, manager_id, primary_formation, tactical_familiarity, last_updated_epoch
            ) VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                row.clubId,
                row.managerId,
                row.primaryFormation,
                row.tacticalFamiliarity.coerceIn(20, 100),
                row.lastUpdatedEpoch
            )
        )
    }

    fun bumpClubTacticalFamiliarity(
        context: Context,
        careerId: String,
        clubId: Int,
        delta: Int,
        currentEpochDay: Int,
        maxFamiliarity: Int = 96
    ): Int {
        val existing = getClubAiState(context, careerId, clubId) ?: return 0
        val updated = (existing.tacticalFamiliarity + delta).coerceIn(20, maxFamiliarity)
        upsertClubAiState(
            context,
            careerId,
            existing.copy(tacticalFamiliarity = updated, lastUpdatedEpoch = currentEpochDay)
        )
        return updated
    }

    fun upsertActiveLoan(context: Context, careerId: String, row: ActiveLoanRow) {
        if (careerId.isBlank() || row.personId <= 0 || row.parentClubId <= 0 || row.loanClubId <= 0) return
        val db = getWritableDb(context, careerId)
        db.execSQL(
            """
            INSERT OR REPLACE INTO active_loans (
                person_id, parent_club_id, loan_club_id, loan_wage_pct, end_year, end_month
            ) VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(row.personId, row.parentClubId, row.loanClubId, row.loanWagePct, row.endYear, row.endMonth)
        )
    }

    fun removeActiveLoan(context: Context, careerId: String, personId: Int) {
        if (careerId.isBlank() || personId <= 0) return
        val db = getWritableDb(context, careerId)
        db.execSQL("DELETE FROM active_loans WHERE person_id = ?", arrayOf(personId))
    }

    fun getExpiredLoans(context: Context, careerId: String, currentYear: Int, currentMonth: Int): List<ActiveLoanRow> {
        if (careerId.isBlank()) return emptyList()
        val db = getWritableDb(context, careerId)
        val out = mutableListOf<ActiveLoanRow>()
        db.rawQuery(
            """
            SELECT person_id, parent_club_id, loan_club_id, loan_wage_pct, end_year, end_month
            FROM active_loans
            WHERE end_year < ? OR (end_year = ? AND end_month <= ?)
            """.trimIndent(),
            arrayOf(currentYear.toString(), currentYear.toString(), currentMonth.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ActiveLoanRow(
                        personId = c.getInt(0),
                        parentClubId = c.getInt(1),
                        loanClubId = c.getInt(2),
                        loanWagePct = c.getInt(3),
                        endYear = c.getInt(4),
                        endMonth = c.getInt(5)
                    )
                )
            }
        }
        return out
    }
}
