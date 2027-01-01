package com.fma11y.football.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

data class BootstrapSummary(
    val addedClubs: Int,
    val addedPlayers: Int,
    val addedStaff: Int,
    val elapsedMs: Long
)

object WorldGenerator {
    private class NamePool(
        val firstNames: List<String>,
        val secondNames: List<String>,
        val firstByNation: Map<Int, List<String>>,
        val secondByNation: Map<Int, List<String>>
    ) {
        fun pick(nationId: Int, rng: Random): Pair<String, String> {
            val fPool = firstByNation[nationId]?.takeIf { it.isNotEmpty() } ?: firstNames
            val sPool = secondByNation[nationId]?.takeIf { it.isNotEmpty() } ?: secondNames
            val fn = if (fPool.isNotEmpty()) fPool[rng.nextInt(fPool.size)] else "Alex"
            val sn = if (sPool.isNotEmpty()) sPool[rng.nextInt(sPool.size)] else "Silva"
            return fn to sn
        }
    }

    private data class NationMeta(
        val id: Int,
        val code: String,
        val development: Int,
        val leagueStandard: Int,
        val reputation: Int
    )

    private fun readAssetText(context: Context, path: String): String {
        return context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun readGzipText(context: Context, path: String): String {
        return context.assets.open(path).use { ins ->
            GZIPInputStream(ins).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    }

    private fun loadNamePool(context: Context): NamePool {
        val root = JSONObject(readGzipText(context, "data/2026/names.json.bin"))
        val firstObj = root.getJSONObject("first")
        val secondObj = root.getJSONObject("second")

        val fNamesArr = firstObj.getJSONArray("names")
        val fNationsArr = firstObj.getJSONArray("nations")
        val allFirst = ArrayList<String>(256)
        val firstByNat = HashMap<Int, MutableList<String>>()
        for (i in 1 until fNamesArr.length()) {
            val nm = fNamesArr.optString(i, "").trim()
            if (nm.isEmpty()) continue
            if (allFirst.size < 400) allFirst.add(nm)
            val natId = fNationsArr.optInt(i, -1)
            if (natId >= 0) {
                val list = firstByNat.getOrPut(natId) { mutableListOf() }
                if (list.size < 160) list.add(nm)
            }
        }

        val sNamesArr = secondObj.getJSONArray("names")
        val sNationsArr = secondObj.getJSONArray("nations")
        val allSecond = ArrayList<String>(256)
        val secondByNat = HashMap<Int, MutableList<String>>()
        for (i in 1 until sNamesArr.length()) {
            val nm = sNamesArr.optString(i, "").trim()
            if (nm.isEmpty()) continue
            if (allSecond.size < 400) allSecond.add(nm)
            val natId = sNationsArr.optInt(i, -1)
            if (natId >= 0) {
                val list = secondByNat.getOrPut(natId) { mutableListOf() }
                if (list.size < 160) list.add(nm)
            }
        }
        return NamePool(allFirst, allSecond, firstByNat, secondByNat)
    }

    private fun loadCitiesByNation(context: Context): Map<Int, List<String>> {
        val arr = JSONArray(readGzipText(context, "data/2026/cities.json.bin"))
        val map = HashMap<Int, MutableList<String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val nat = o.optInt("nation", -1)
            val name = o.optString("name", "").trim()
            if (nat >= 0 && name.isNotEmpty()) {
                val list = map.getOrPut(nat) { mutableListOf() }
                if (list.size < 80) list.add(name)
            }
        }
        return map
    }

    fun bootstrapWorldIfNeeded(
        context: Context,
        careerId: String,
        seasonYear: Int,
        onProgress: ((String) -> Unit)? = null
    ): BootstrapSummary {
        val startMs = SystemClock.elapsedRealtime()
        if (CareerWorldDb.isBootstrapped(context, careerId)) {
            WorldCatalog.applyCareerOverlay(context, careerId)
            return BootstrapSummary(
                addedClubs = CareerWorldDb.getMeta(context, careerId, "gen_clubs").toIntOrNull() ?: 0,
                addedPlayers = CareerWorldDb.getMeta(context, careerId, "gen_players").toIntOrNull() ?: 0,
                addedStaff = CareerWorldDb.getMeta(context, careerId, "gen_staff").toIntOrNull() ?: 0,
                elapsedMs = SystemClock.elapsedRealtime() - startMs
            )
        }

        onProgress?.invoke("Đang nạp cấu hình và dữ liệu thế giới bóng đá...")
        WorldCatalog.ensureLoaded(context)
        val baseDb = PlayerDatabase.ensureReady(context)
        val careerDb = CareerWorldDb.getWritableDb(context, careerId)
        val rulesJson = JSONObject(readAssetText(context, "data/generation_rules.json"))
        val bootCfg = rulesJson.getJSONObject("bootstrap")
        val minDivClubs = bootCfg.optInt("minDivisionClubs", 10)
        val minSquadSize = bootCfg.optInt("minSquadSize", 22)
        val quotaObj = bootCfg.optJSONObject("positionMinQuotas")
        val minGk = quotaObj?.optInt("gk", 2) ?: 2
        val minDef = quotaObj?.optInt("def", 6) ?: 6
        val minMid = quotaObj?.optInt("mid", 6) ?: 6
        val minFwd = quotaObj?.optInt("fwd", 4) ?: 4
        val ageMin = bootCfg.optInt("ageMin", 18)
        val ageMax = bootCfg.optInt("ageMax", 32)
        val caSpread = bootCfg.optInt("caSpread", 12)
        val paBonusMax = bootCfg.optInt("paBonusMax", 18)
        val cMinY = bootCfg.optInt("contractYearsMin", 1)
        val cMaxY = bootCfg.optInt("contractYearsMax", 4)
        var nextClubId = bootCfg.optInt("genClubIdStart", 100000)
        var nextPersonId = bootCfg.optInt("genPersonIdStart", 1000000)

        val suffixesArr = rulesJson.optJSONArray("clubSuffixes")
        val suffixes = mutableListOf<String>()
        if (suffixesArr != null) {
            for (i in 0 until suffixesArr.length()) {
                suffixesArr.optString(i, "").takeIf { it.isNotBlank() }?.let { suffixes.add(it) }
            }
        }
        if (suffixes.isEmpty()) suffixes.addAll(listOf("FC", "United", "SC", "Athletic"))

        val wrJson = JSONObject(readGzipText(context, "data/2026/world_rules_2026.json.bin"))
        val wrDivs = wrJson.optJSONObject("divisions")
        val wrNations = wrJson.optJSONObject("nations")

        val nationsByCode = HashMap<String, NationMeta>()
        val nationsById = HashMap<Int, NationMeta>()
        baseDb.rawQuery("SELECT id, code, development, league_standard, reputation FROM nations_meta", null).use { c ->
            while (c.moveToNext()) {
                val nm = NationMeta(c.getInt(0), c.getString(1).uppercase(Locale.US), c.getInt(2), c.getInt(3), c.getInt(4))
                nationsByCode[nm.code] = nm
                nationsById[nm.id] = nm
            }
        }

        val rng = Random(careerId.hashCode().toLong() * 31337L + seasonYear.toLong())
        val namePool = loadNamePool(context)
        val citiesByNat = loadCitiesByNation(context)

        val existingClubIds = HashSet<Int>()
        val clubToNationId = HashMap<Int, Int>()
        val clubToRep = HashMap<Int, Int>()
        WorldCatalog.clubs.forEach { c ->
            val cid = c.id.removePrefix("c_").toIntOrNull() ?: return@forEach
            existingClubIds.add(cid)
            val div = WorldCatalog.divisionById(c.divisionId)
            val nat = nationsByCode[div?.nationCode?.uppercase(Locale.US).orEmpty()]
            if (nat != null) clubToNationId[cid] = nat.id
        }

        val unusedRealClubsByNat = HashMap<Int, MutableList<Triple<Int, String, Int>>>()
        baseDb.rawQuery("SELECT id, name, nation_id, reputation FROM clubs_detail ORDER BY reputation DESC", null).use { c ->
            while (c.moveToNext()) {
                val cid = c.getInt(0)
                val name = c.getString(1)
                val natId = c.getInt(2)
                val rep = c.getInt(3)
                clubToRep[cid] = rep
                if (cid !in existingClubIds && natId >= 0 && name.isNotBlank()) {
                    val bucket = unusedRealClubsByNat.getOrPut(natId) { mutableListOf() }
                    if (bucket.size < 40) bucket.add(Triple(cid, name, rep))
                }
            }
        }

        val playerPosCounts = HashMap<Int, IntArray>()
        val staffCounts = HashMap<Int, Int>()
        baseDb.rawQuery("SELECT club_id, is_player, is_staff, pos_blob FROM people WHERE club_id > 0", null).use { c ->
            while (c.moveToNext()) {
                val cid = c.getInt(0)
                if (c.getInt(1) == 1) {
                    val arr = playerPosCounts.getOrPut(cid) { IntArray(5) }
                    arr[4]++
                    val blob = c.getBlob(3)
                    val bucket = classifyPosBucket(blob)
                    arr[bucket]++
                }
                if (c.getInt(2) == 1) {
                    staffCounts[cid] = (staffCounts[cid] ?: 0) + 1
                }
            }
        }

        var addedClubs = 0
        var addedPlayers = 0
        var addedStaff = 0
        val allTargetClubIds = ArrayList<Int>(WorldCatalog.clubs.size + 128)
        WorldCatalog.clubs.forEach { c ->
            c.id.removePrefix("c_").toIntOrNull()?.let { allTargetClubIds.add(it) }
        }

        careerDb.beginTransaction()
        try {
            onProgress?.invoke("Bước 1/3: Bổ sung câu lạc bộ cho các giải đấu còn thiếu...")
            val insertClubStmt = careerDb.compileStatement(
                "INSERT OR REPLACE INTO gen_clubs(id, division_id, nation_code, name, budget_m, reputation, stadium_name, training) VALUES(?,?,?,?,?,?,?,?)"
            )

            for (div in WorldCatalog.divisions) {
                val currentClubs = WorldCatalog.clubsForDivision(div.id)
                val nc = div.nationCode.uppercase(Locale.US)
                val targetFromRules = resolveTargetTeams(div.nameVi, nc, div.tier, wrDivs, wrNations)
                val targetCount = max(targetFromRules ?: minDivClubs, currentClubs.size)
                val missing = (targetCount - currentClubs.size).coerceAtMost(14)
                if (missing <= 0) continue

                val nat = nationsByCode[nc]
                val natId = nat?.id ?: 61
                val avgRep = currentClubs.mapNotNull { c ->
                    c.id.removePrefix("c_").toIntOrNull()?.let { clubToRep[it] }
                }.takeIf { it.isNotEmpty() }?.average()?.roundToInt() ?: (nat?.reputation ?: 2000)

                val realPool = unusedRealClubsByNat[natId]
                val cityPool = citiesByNat[natId].orEmpty()

                for (m in 0 until missing) {
                    val clubId: Int
                    val clubName: String
                    val rep: Int
                    if (realPool != null && realPool.isNotEmpty()) {
                        val picked = realPool.removeAt(0)
                        clubId = picked.first
                        clubName = picked.second
                        rep = picked.third.coerceAtLeast(800)
                    } else {
                        clubId = nextClubId++
                        val city = if (cityPool.isNotEmpty()) cityPool[rng.nextInt(cityPool.size)] else div.nationCode
                        val suffix = suffixes[rng.nextInt(suffixes.size)]
                        clubName = "$city $suffix"
                        rep = (avgRep * 0.85).roundToInt().coerceIn(500, 6500)
                    }
                    val budgetM = ((rep / 1500.0) * (if (div.tier == 1) 1.2 else 0.45)).coerceIn(0.1, 15.0)
                    val stadiumName = "Sân $clubName"
                    val training = (rep / 450).coerceIn(4, 16)

                    insertClubStmt.clearBindings()
                    insertClubStmt.bindLong(1, clubId.toLong())
                    insertClubStmt.bindString(2, div.id)
                    insertClubStmt.bindString(3, nc)
                    insertClubStmt.bindString(4, clubName)
                    insertClubStmt.bindDouble(5, Math.round(budgetM * 10.0) / 10.0)
                    insertClubStmt.bindLong(6, rep.toLong())
                    insertClubStmt.bindString(7, stadiumName)
                    insertClubStmt.bindLong(8, training.toLong())
                    insertClubStmt.executeInsert()

                    clubToNationId[clubId] = natId
                    clubToRep[clubId] = rep
                    allTargetClubIds.add(clubId)
                    addedClubs++
                }
            }

            onProgress?.invoke("Bước 2/3: Bổ sung cầu thủ cho các câu lạc bộ thiếu đội hình...")
            val insertPersonStmt = careerDb.compileStatement(
                "INSERT OR REPLACE INTO gen_people(id, first_name, second_name, common_name, birth_year, nation_id, club_id, job, is_player, is_staff, wage, value, squad_number, ca, pa, rep, pos_blob, attr_blob, pers_blob, contract_end) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
            )

            for (cid in allTargetClubIds) {
                val counts = playerPosCounts[cid] ?: IntArray(5)
                val existingTotal = counts[4]
                val needTotal = (minSquadSize - existingTotal).coerceAtLeast(0)
                if (needTotal == 0) continue

                val natId = clubToNationId[cid] ?: 61
                val nat = nationsById[natId]
                val rep = clubToRep[cid] ?: 2000
                val baseCa = reputationToCa(rep, nat?.leagueStandard ?: 10)
                val needBuckets = buildNeededPositionBuckets(counts, needTotal, minGk, minDef, minMid, minFwd, rng)

                var shirtNum = existingTotal + 1
                for (bucket in needBuckets) {
                    val (fn, sn) = namePool.pick(natId, rng)
                    val age = ageMin + rng.nextInt((ageMax - ageMin + 1).coerceAtLeast(1))
                    val birthYear = seasonYear - age
                    val ca = (baseCa + rng.nextInt(-caSpread, caSpread + 1)).coerceIn(35, 165)
                    val paBonus = if (age <= 22) rng.nextInt(4, paBonusMax + 1) else rng.nextInt(0, 6)
                    val pa = (ca + paBonus).coerceIn(ca, 185)
                    val wage = estimateWage(ca, nat?.leagueStandard ?: 10)
                    val marketValue = estimateValue(ca, age, nat?.leagueStandard ?: 10)
                    val contractEndYear = seasonYear + cMinY + rng.nextInt((cMaxY - cMinY + 1).coerceAtLeast(1))
                    val contractEnd = "$contractEndYear-06-30"
                    val posBlob = generatePosBlob(bucket, rng)
                    val attrBlob = generateAttrBlob(bucket, ca, rng)
                    val persBlob = generatePersBlob(rng)

                    bindPersonInsert(
                        stmt = insertPersonStmt,
                        id = nextPersonId++,
                        firstName = fn,
                        secondName = sn,
                        birthYear = birthYear,
                        nationId = natId,
                        clubId = cid,
                        job = "player",
                        isPlayer = 1,
                        isStaff = 0,
                        wage = wage,
                        value = marketValue,
                        squadNumber = shirtNum.coerceIn(1, 99),
                        ca = ca,
                        pa = pa,
                        rep = (ca * 0.9).roundToInt().coerceIn(20, 180),
                        posBlob = posBlob,
                        attrBlob = attrBlob,
                        persBlob = persBlob,
                        contractEnd = contractEnd
                    )
                    insertPersonStmt.executeInsert()
                    shirtNum++
                    addedPlayers++
                }
            }

            onProgress?.invoke("Bước 3/3: Bổ sung ban huấn luyện cốt lõi cho các câu lạc bộ...")
            val coreRoles = listOf("manager", "assistant", "physio", "scout")
            for (cid in allTargetClubIds) {
                val existingStaff = staffCounts[cid] ?: 0
                if (existingStaff >= coreRoles.size) continue
                val natId = clubToNationId[cid] ?: 61
                val nat = nationsById[natId]
                val rep = clubToRep[cid] ?: 2000
                val baseCa = reputationToCa(rep, nat?.leagueStandard ?: 10)
                val rolesToAdd = coreRoles.drop(existingStaff)

                for (role in rolesToAdd) {
                    val (fn, sn) = namePool.pick(natId, rng)
                    val age = 34 + rng.nextInt(25)
                    val birthYear = seasonYear - age
                    val ca = (baseCa + rng.nextInt(-10, 11)).coerceIn(45, 165)
                    val wage = (estimateWage(ca, nat?.leagueStandard ?: 10) * 0.65).roundToInt().coerceAtLeast(150)
                    val contractEnd = "${seasonYear + 2 + rng.nextInt(3)}-06-30"

                    bindPersonInsert(
                        stmt = insertPersonStmt,
                        id = nextPersonId++,
                        firstName = fn,
                        secondName = sn,
                        birthYear = birthYear,
                        nationId = natId,
                        clubId = cid,
                        job = role,
                        isPlayer = 0,
                        isStaff = 1,
                        wage = wage,
                        value = 0,
                        squadNumber = 0,
                        ca = ca,
                        pa = (ca + 8).coerceAtMost(180),
                        rep = (ca * 0.85).roundToInt().coerceIn(20, 180),
                        posBlob = ByteArray(12),
                        attrBlob = ByteArray(42),
                        persBlob = generatePersBlob(rng),
                        contractEnd = contractEnd
                    )
                    insertPersonStmt.executeInsert()
                    addedStaff++
                }
            }

            CareerWorldDb.setMeta(careerDb, "bootstrapped", "1")
            CareerWorldDb.setMeta(careerDb, "season_year", seasonYear.toString())
            CareerWorldDb.setMeta(careerDb, "gen_clubs", addedClubs.toString())
            CareerWorldDb.setMeta(careerDb, "gen_players", addedPlayers.toString())
            CareerWorldDb.setMeta(careerDb, "gen_staff", addedStaff.toString())
            careerDb.setTransactionSuccessful()
        } finally {
            careerDb.endTransaction()
        }

        WorldCatalog.applyCareerOverlay(context, careerId)
        val elapsed = SystemClock.elapsedRealtime() - startMs
        AppLogger.event(
            "WORLD_GEN",
            "bootstrap_complete",
            "clubs" to addedClubs,
            "players" to addedPlayers,
            "staff" to addedStaff,
            "ms" to elapsed
        )
        return BootstrapSummary(addedClubs, addedPlayers, addedStaff, elapsed)
    }

    fun runAnnualSeasonRollover(
        context: Context,
        careerId: String,
        completedSeasonYear: Int
    ): Triple<Int, Int, Int> {
        val nextYear = completedSeasonYear + 1
        val careerDb = CareerWorldDb.getWritableDb(context, careerId)
        val lastRollover = CareerWorldDb.getMeta(context, careerId, "last_rollover_year").toIntOrNull() ?: 0
        if (lastRollover >= nextYear) return Triple(0, 0, 0)

        val rulesJson = JSONObject(readAssetText(context, "data/generation_rules.json"))
        val rollCfg = rulesJson.getJSONObject("annualRollover")
        val growthMaxAge = rollCfg.optInt("caGrowthMaxAge", 24)
        val primeMaxAge = rollCfg.optInt("caPrimeMaxAge", 30)
        val retireMinOut = rollCfg.optInt("retirementMinAgeOutfield", 33)
        val retireMaxOut = rollCfg.optInt("retirementMaxAgeOutfield", 40)
        val retireMinGk = rollCfg.optInt("retirementMinAgeGk", 35)
        val retireMaxGk = rollCfg.optInt("retirementMaxAgeGk", 42)
        val toStaffChance = rollCfg.optDouble("exPlayerToStaffChance", 0.18)
        val toStaffMinRep = rollCfg.optInt("exPlayerToStaffMinRep", 110)

        val rng = Random(careerId.hashCode().toLong() * 97L + nextYear.toLong() * 7919L)
        var retiredCount = 0
        var becameStaffCount = 0
        var expiredContracts = 0

        careerDb.beginTransaction()
        try {
            val updates = ArrayList<Array<Any>>()
            careerDb.rawQuery(
                "SELECT id, birth_year, club_id, ca, pa, rep, pos_blob, contract_end FROM gen_people WHERE is_player = 1",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getInt(0)
                    val birthYear = c.getInt(1)
                    var clubId = c.getInt(2)
                    var ca = c.getInt(3)
                    val pa = c.getInt(4)
                    val rep = c.getInt(5)
                    val isGk = classifyPosBucket(c.getBlob(6)) == 0
                    val contractEnd = c.getString(7) ?: ""
                    val age = nextYear - birthYear

                    val minRet = if (isGk) retireMinGk else retireMinOut
                    val maxRet = if (isGk) retireMaxGk else retireMaxOut
                    val retireProb = when {
                        age >= maxRet -> 1.0
                        age >= minRet -> (age - minRet + 1).toDouble() / (maxRet - minRet + 2).toDouble()
                        else -> 0.0
                    }

                    if (retireProb > 0.0 && rng.nextDouble() < retireProb) {
                        retiredCount++
                        if (rep >= toStaffMinRep && rng.nextDouble() < toStaffChance) {
                            becameStaffCount++
                            val newRole = listOf("manager", "assistant", "scout")[rng.nextInt(3)]
                            updates.add(arrayOf(clubId, ca, newRole, 0, 1, id))
                        } else {
                            updates.add(arrayOf(-1, ca, "retired", 0, 0, id))
                        }
                        continue
                    }

                    if (age <= growthMaxAge && ca < pa) {
                        ca = (ca + rng.nextInt(1, 5)).coerceAtMost(pa)
                    } else if (age > primeMaxAge) {
                        ca = (ca - rng.nextInt(1, 4)).coerceAtLeast(30)
                    }

                    val endYr = contractEnd.take(4).toIntOrNull() ?: (nextYear + 1)
                    if (clubId > 0 && endYr <= completedSeasonYear) {
                        clubId = -1
                        expiredContracts++
                    }
                    updates.add(arrayOf(clubId, ca, "player", 1, 0, id))
                }
            }

            val stmt = careerDb.compileStatement(
                "UPDATE gen_people SET club_id = ?, ca = ?, job = ?, is_player = ?, is_staff = ? WHERE id = ?"
            )
            for (u in updates) {
                stmt.clearBindings()
                stmt.bindLong(1, (u[0] as Int).toLong())
                stmt.bindLong(2, (u[1] as Int).toLong())
                stmt.bindString(3, u[2] as String)
                stmt.bindLong(4, (u[3] as Int).toLong())
                stmt.bindLong(5, (u[4] as Int).toLong())
                stmt.bindLong(6, (u[5] as Int).toLong())
                stmt.executeUpdateDelete()
            }

            CareerWorldDb.setMeta(careerDb, "last_rollover_year", nextYear.toString())
            CareerWorldDb.setMeta(careerDb, "season_year", nextYear.toString())
            careerDb.setTransactionSuccessful()
        } finally {
            careerDb.endTransaction()
        }

        AppLogger.event(
            "WORLD_GEN",
            "season_rollover",
            "nextYear" to nextYear,
            "retired" to retiredCount,
            "toStaff" to becameStaffCount,
            "expiredContracts" to expiredContracts
        )
        return Triple(retiredCount, becameStaffCount, expiredContracts)
    }

    private fun resolveTargetTeams(
        divName: String,
        nationCode: String,
        tier: Int,
        wrDivs: JSONObject?,
        wrNations: JSONObject?
    ): Int? {
        wrDivs?.optJSONObject(divName)?.optInt("teams", 0)?.takeIf { it > 0 }?.let { return it }
        val natObj = wrNations?.optJSONObject(nationCode) ?: return null
        val tiers = natObj.optJSONArray("tiers") ?: return null
        for (i in 0 until tiers.length()) {
            val t = tiers.optJSONObject(i) ?: continue
            if (t.optInt("tier", -1) == tier) {
                val n = t.optInt("teams", 0)
                if (n > 0) return n
            }
        }
        return null
    }

    private fun classifyPosBucket(pos: ByteArray?): Int {
        if (pos == null || pos.size < 12) return 2
        fun v(i: Int) = pos[i].toInt() and 0xFF
        if (v(0) >= 15) return 0
        if (v(1) >= 15 || v(2) >= 15 || v(7) >= 15) return 1
        if (v(6) >= 15) return 3
        return 2
    }

    private fun buildNeededPositionBuckets(
        existing: IntArray,
        needTotal: Int,
        minGk: Int,
        minDef: Int,
        minMid: Int,
        minFwd: Int,
        rng: Random
    ): List<Int> {
        val out = ArrayList<Int>(needTotal)
        repeat((minGk - existing[0]).coerceAtLeast(0)) { if (out.size < needTotal) out.add(0) }
        repeat((minDef - existing[1]).coerceAtLeast(0)) { if (out.size < needTotal) out.add(1) }
        repeat((minMid - existing[2]).coerceAtLeast(0)) { if (out.size < needTotal) out.add(2) }
        repeat((minFwd - existing[3]).coerceAtLeast(0)) { if (out.size < needTotal) out.add(3) }
        val extraPool = intArrayOf(1, 1, 2, 2, 2, 3, 3, 0)
        while (out.size < needTotal) {
            out.add(extraPool[rng.nextInt(extraPool.size)])
        }
        return out
    }

    private fun reputationToCa(rep: Int, leagueStandard: Int): Int {
        val repScore = (rep / 72.0)
        val stdBonus = (leagueStandard - 10) * 1.4
        return (50.0 + repScore + stdBonus).roundToInt().coerceIn(45, 152)
    }

    private fun estimateWage(ca: Int, leagueStandard: Int): Int {
        val base = when {
            ca >= 145 -> 35000
            ca >= 125 -> 12000
            ca >= 105 -> 4000
            ca >= 85 -> 1400
            else -> 450
        }
        val mult = (0.65 + leagueStandard / 25.0).coerceIn(0.45, 1.8)
        return (base * mult).roundToInt().coerceAtLeast(150)
    }

    private fun estimateValue(ca: Int, age: Int, leagueStandard: Int): Int {
        val base = when {
            ca >= 145 -> 12_000_000
            ca >= 125 -> 3_500_000
            ca >= 105 -> 900_000
            ca >= 85 -> 250_000
            else -> 60_000
        }
        val ageFactor = when {
            age <= 22 -> 1.25
            age <= 27 -> 1.0
            age <= 30 -> 0.72
            else -> 0.35
        }
        val stdFactor = (0.5 + leagueStandard / 22.0).coerceIn(0.35, 1.6)
        return (base * ageFactor * stdFactor).roundToInt().coerceAtLeast(10_000)
    }

    private fun generatePosBlob(bucket: Int, rng: Random): ByteArray {
        val b = ByteArray(12)
        when (bucket) {
            0 -> b[0] = 20
            1 -> {
                b[2] = 20
                val side = rng.nextInt(4)
                when (side) {
                    0 -> b[8] = 20
                    1 -> b[9] = 20
                    else -> b[10] = 20
                }
            }
            2 -> {
                val role = rng.nextInt(3)
                when (role) {
                    0 -> b[3] = 20
                    1 -> b[4] = 20
                    else -> b[5] = 20
                }
                val side = rng.nextInt(4)
                when (side) {
                    0 -> b[8] = 20
                    1 -> b[9] = 20
                    else -> b[10] = 20
                }
            }
            else -> {
                b[6] = 20
                b[10] = 20
            }
        }
        return b
    }

    private fun generateAttrBlob(bucket: Int, ca: Int, rng: Random): ByteArray {
        val b = ByteArray(42)
        val center = (ca / 10.5).roundToInt().coerceIn(5, 17)
        for (i in 0 until 42) {
            val v = (center + rng.nextInt(-3, 4)).coerceIn(2, 20)
            b[i] = v.toByte()
        }
        if (bucket == 0) {
            b[16] = (center + 2).coerceIn(6, 20).toByte()
            b[25] = (center + 2).coerceIn(6, 20).toByte()
        }
        return b
    }

    private fun generatePersBlob(rng: Random): ByteArray {
        val b = ByteArray(8)
        for (i in 0 until 8) {
            b[i] = (7 + rng.nextInt(10)).toByte()
        }
        return b
    }

    private fun bindPersonInsert(
        stmt: SQLiteStatement,
        id: Int,
        firstName: String,
        secondName: String,
        birthYear: Int,
        nationId: Int,
        clubId: Int,
        job: String,
        isPlayer: Int,
        isStaff: Int,
        wage: Int,
        value: Int,
        squadNumber: Int,
        ca: Int,
        pa: Int,
        rep: Int,
        posBlob: ByteArray,
        attrBlob: ByteArray,
        persBlob: ByteArray,
        contractEnd: String
    ) {
        stmt.clearBindings()
        stmt.bindLong(1, id.toLong())
        stmt.bindString(2, firstName)
        stmt.bindString(3, secondName)
        stmt.bindString(4, "")
        stmt.bindLong(5, birthYear.toLong())
        stmt.bindLong(6, nationId.toLong())
        stmt.bindLong(7, clubId.toLong())
        stmt.bindString(8, job)
        stmt.bindLong(9, isPlayer.toLong())
        stmt.bindLong(10, isStaff.toLong())
        stmt.bindLong(11, wage.toLong())
        stmt.bindLong(12, value.toLong())
        stmt.bindLong(13, squadNumber.toLong())
        stmt.bindLong(14, ca.toLong())
        stmt.bindLong(15, pa.toLong())
        stmt.bindLong(16, rep.toLong())
        stmt.bindBlob(17, posBlob)
        stmt.bindBlob(18, attrBlob)
        stmt.bindBlob(19, persBlob)
        stmt.bindString(20, contractEnd)
    }
}
