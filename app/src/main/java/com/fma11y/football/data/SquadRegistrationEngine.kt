package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.ClubRegistrationState
import com.fma11y.football.model.LeagueRegistrationRule
import com.fma11y.football.model.NewsCategory
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.RegisteredPlayerRow
import com.fma11y.football.model.RegistrationValidationResult
import com.fma11y.football.model.ResponseLevel
import com.fma11y.football.model.TimeSlice
import org.json.JSONObject
import java.util.zip.GZIPInputStream

class SquadRegistrationEngine(private val context: Context, private val careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_reg_$safeId", Context.MODE_PRIVATE)

    companion object {
        @Volatile
        private var cachedWorldRules: JSONObject? = null

        private fun loadWorldRulesRoot(context: Context): JSONObject? {
            cachedWorldRules?.let { return it }
            synchronized(this) {
                cachedWorldRules?.let { return it }
                val parsed = runCatching {
                    context.assets.open("data/2026/world_rules_2026.json.bin").use { raw ->
                        GZIPInputStream(raw).bufferedReader().use { r -> JSONObject(r.readText()) }
                    }
                }.onFailure { AppLogger.e("REG", "loadWorldRulesRoot failed", it) }.getOrNull()
                cachedWorldRules = parsed
                return parsed
            }
        }
    }

    fun loadState(currentYear: Int = 2026): ClubRegistrationState {
        val raw = prefs.getString("club_reg_state", null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { ClubRegistrationState.fromJson(JSONObject(raw)) }.getOrNull()
            if (parsed != null) return parsed
        }
        val fresh = ClubRegistrationState(seasonYear = currentYear)
        saveState(fresh)
        return fresh
    }

    fun saveState(state: ClubRegistrationState) {
        prefs.edit().putString("club_reg_state", state.toJson().toString()).apply()
    }

    fun getRuleForClub(clubId: Int): LeagueRegistrationRule {
        WorldCatalog.ensureLoaded(context)
        val club = WorldCatalog.clubById("c_$clubId")
        val div = club?.let { WorldCatalog.divisionById(it.divisionId) }
        val nationCode = div?.nationCode ?: "ENG"
        val nationInfo = WorldCatalog.nationByCode(nationCode)
        val nationMeta = PlayerDatabase.getNationMetaByCode(context, nationCode)
        val nationId = nationMeta?.id ?: -1

        val root = loadWorldRulesRoot(context)
        val defaultObj = root?.optJSONObject("defaultRule")
        val nationObj = root?.optJSONObject("nations")?.optJSONObject(nationCode)

        val confed = nationObj?.optString("confed", "")?.ifBlank { "UEFA" } ?: "UEFA"
        val maxSquad = nationObj?.optInt("maxSquad", defaultObj?.optInt("maxSquad", 25) ?: 25) ?: 25
        val maxForeignSquad = nationObj?.optInt("maxForeignSquad", defaultObj?.optInt("maxForeignSquad", 0) ?: 0) ?: 0
        val maxForeignMatch = nationObj?.optInt("maxForeignMatch", defaultObj?.optInt("maxForeignMatch", 0) ?: 0) ?: 0
        val twList = mutableListOf<String>()
        val twArr = nationObj?.optJSONArray("tw") ?: defaultObj?.optJSONArray("tw")
        if (twArr != null) {
            for (i in 0 until twArr.length()) twList.add(twArr.optString(i))
        }
        val minHg = if (confed.equals("UEFA", ignoreCase = true) && maxSquad in 20..25 && maxForeignSquad == 0) 8 else 0
        val u21Exempt = maxSquad > 0

        return LeagueRegistrationRule(
            nationCode = nationCode,
            nationNameVi = nationInfo.nameVi,
            nationId = nationId,
            confed = confed,
            maxSquad = maxSquad,
            maxForeignSquad = maxForeignSquad,
            maxForeignMatch = maxForeignMatch,
            minHomeGrown = minHg,
            u21Exempt = u21Exempt,
            transferWindows = twList
        )
    }

    fun buildRegistrationRows(clubId: Int, currentYear: Int): List<RegisteredPlayerRow> {
        if (clubId <= 0) return emptyList()
        val rule = getRuleForClub(clubId)
        val st = loadState(currentYear)
        val firstTeam = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
        val u21Team = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_U21)
        val combined = (firstTeam + u21Team).distinctBy { it.id }

        val regSet = st.registeredPlayerIds.toSet()
        return combined.map { p ->
            val age = (currentYear - p.birthYear).coerceIn(15, 45)
            val isGk = p.positionLabelVi.startsWith("TM") || p.positionLabelVi.contains("Thủ môn", ignoreCase = true)
            val isForeign = rule.nationId > 0 && p.nationId > 0 && p.nationId != rule.nationId
            val isHg = !isForeign
            val isExempt = rule.u21Exempt && age <= 21
            val num = st.squadNumbersByPlayerId[p.id] ?: p.squadNumber.coerceIn(0, 99)
            RegisteredPlayerRow(
                playerId = p.id,
                displayName = p.displayName,
                positionVi = p.positionLabelVi,
                age = age,
                ca = p.ca,
                isGk = isGk,
                isForeign = isForeign,
                isHomeGrown = isHg,
                isU21Exempt = isExempt,
                isRegistered = if (regSet.isEmpty()) !isExempt else (p.id in regSet),
                squadNumber = num
            )
        }.sortedWith(compareByDescending<RegisteredPlayerRow> { it.isRegistered || it.isU21Exempt }.thenByDescending { it.ca })
    }

    fun validateRegistration(clubId: Int, currentYear: Int, selectedIds: Set<Int>): RegistrationValidationResult {
        val rule = getRuleForClub(clubId)
        val rows = buildRegistrationRows(clubId, currentYear)
        val regRows = rows.filter { it.playerId in selectedIds && !it.isU21Exempt }
        val exemptRows = rows.filter { it.isU21Exempt }
        val eligibleAll = regRows + exemptRows

        val regCount = regRows.size
        val foreignCount = regRows.count { it.isForeign }
        val hgCount = regRows.count { it.isHomeGrown }
        val gkCount = eligibleAll.count { it.isGk }

        val errors = mutableListOf<String>()
        if (rule.maxSquad > 0 && regCount > rule.maxSquad) {
            errors.add("Vượt quá số cầu thủ tối đa ($regCount/${rule.maxSquad}).")
        }
        if (rule.maxForeignSquad > 0 && foreignCount > rule.maxForeignSquad) {
            errors.add("Vượt quá giới hạn ngoại binh đăng ký ($foreignCount/${rule.maxForeignSquad}).")
        }
        if (rule.minHomeGrown > 0 && regCount >= rule.maxSquad && hgCount < rule.minHomeGrown) {
            errors.add("Cần tối thiểu ${rule.minHomeGrown} cầu thủ nội địa / cây nhà lá vườn (hiện có $hgCount).")
        }
        if (gkCount < 2 && rows.count { it.isGk } >= 2) {
            errors.add("Cần đăng ký tối thiểu 2 thủ môn (hiện có $gkCount).")
        }

        return RegistrationValidationResult(
            valid = errors.isEmpty(),
            registeredCount = regCount,
            maxSquad = rule.maxSquad,
            foreignCount = foreignCount,
            maxForeignSquad = rule.maxForeignSquad,
            homeGrownCount = hgCount,
            minHomeGrown = rule.minHomeGrown,
            u21ExemptCount = exemptRows.size,
            gkCount = gkCount,
            errorsVi = errors
        )
    }

    fun autoSelectValidRegistration(clubId: Int, currentYear: Int): Set<Int> {
        val rule = getRuleForClub(clubId)
        val rows = buildRegistrationRows(clubId, currentYear).filterNot { it.isU21Exempt }
        val maxSlots = if (rule.maxSquad > 0) rule.maxSquad else rows.size
        val maxForeign = if (rule.maxForeignSquad > 0) rule.maxForeignSquad else Int.MAX_VALUE
        val picked = LinkedHashSet<Int>()
        var foreignUsed = 0

        fun tryAdd(r: RegisteredPlayerRow): Boolean {
            if (picked.size >= maxSlots) return false
            if (r.playerId in picked) return false
            if (r.isForeign && foreignUsed >= maxForeign) return false
            picked.add(r.playerId)
            if (r.isForeign) foreignUsed++
            return true
        }

        rows.filter { it.isGk }.sortedByDescending { it.ca }.take(2).forEach { tryAdd(it) }
        if (rule.minHomeGrown > 0) {
            rows.filter { it.isHomeGrown }.sortedByDescending { it.ca }.take(rule.minHomeGrown).forEach { tryAdd(it) }
        }
        for (r in rows.sortedByDescending { it.ca }) {
            if (picked.size >= maxSlots) break
            tryAdd(r)
        }
        return picked
    }

    fun submitRegistration(clubId: Int, currentYear: Int, selectedIds: Set<Int>): Pair<Boolean, String> {
        val check = validateRegistration(clubId, currentYear, selectedIds)
        if (!check.valid) {
            return false to "Danh sách đăng ký chưa hợp lệ:\n${check.errorsVi.joinToString("\n") { "• $it" }}"
        }
        val st = loadState(currentYear)
        st.seasonYear = currentYear
        st.submitted = true
        st.registeredPlayerIds.clear()
        st.registeredPlayerIds.addAll(selectedIds)
        saveState(st)

        val firstTeam = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
        val top16 = firstTeam.sortedByDescending { it.ca }.take(16)
        val dynEngine = DynamicsEngine(context, careerId)
        val dynState = dynEngine.loadState()
        val omittedStars = mutableListOf<String>()
        for (p in top16) {
            val age = (currentYear - p.birthYear).coerceIn(15, 45)
            if (age <= 21) continue
            if (p.id !in selectedIds) {
                dynState.playerMoraleById[p.id] = ((dynState.playerMoraleById[p.id] ?: dynState.atmosphere) - 14).coerceIn(10, 100)
                dynState.playerConcernsById[p.id] = "PLAYING_TIME"
                omittedStars.add(p.displayName)
            }
        }
        if (omittedStars.isNotEmpty()) {
            dynEngine.saveState(dynState)
        }
        val warn = if (omittedStars.isNotEmpty()) {
            "\nLưu ý: ${omittedStars.joinToString(", ")} bị loại khỏi danh sách đăng ký nên tinh thần bị giảm mạnh."
        } else {
            ""
        }
        return true to "Đã chốt danh sách đăng ký thi đấu (${check.registeredCount} cầu thủ đăng ký + ${check.u21ExemptCount} cầu thủ U21 miễn đăng ký).$warn"
    }

    fun autoAssignSquadNumbers(clubId: Int, currentYear: Int): String {
        val st = loadState(currentYear)
        val firstTeam = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_FIRST)
        val u21Team = PlayerDatabase.getSquadForClubByTier(context, clubId, CareerWorldDb.TIER_U21)
        val all = (firstTeam + u21Team).distinctBy { it.id }.sortedByDescending { it.ca }
        val used = HashSet<Int>()

        for (p in all) {
            val existing = st.squadNumbersByPlayerId[p.id] ?: p.squadNumber
            if (existing in 1..99 && existing !in used) {
                st.squadNumbersByPlayerId[p.id] = existing
                used.add(existing)
            }
        }

        val gkPool = listOf(1, 13, 23, 30, 31, 33)
        val defPool = listOf(2, 3, 4, 5, 12, 14, 15, 16, 24, 25, 26, 27, 28, 29)
        val midPool = listOf(6, 8, 10, 17, 18, 20, 21, 22, 32, 34, 35, 36, 37)
        val fwdPool = listOf(9, 7, 11, 19, 27, 38, 39, 40, 41, 42)

        fun pickFree(preferred: List<Int>): Int {
            preferred.firstOrNull { it !in used }?.let { return it }
            for (n in 1..99) {
                if (n !in used) return n
            }
            return 99
        }

        for (p in all) {
            if (st.squadNumbersByPlayerId[p.id] != null && st.squadNumbersByPlayerId[p.id] in 1..99) continue
            val pos = p.positionLabelVi
            val num = when {
                pos.startsWith("TM") || pos.contains("Thủ môn", ignoreCase = true) -> pickFree(gkPool)
                pos.contains("Hậu vệ") || pos.contains("Trung vệ") || pos.contains("HV") -> pickFree(defPool)
                pos.contains("Tiền vệ") || pos.contains("TV") -> pickFree(midPool)
                else -> pickFree(fwdPool)
            }
            st.squadNumbersByPlayerId[p.id] = num
            used.add(num)
        }
        saveState(st)
        return "Đã tự động cấp số áo chuẩn (1-99) cho toàn bộ ${all.size} cầu thủ CLB."
    }

    fun assignSquadNumber(clubId: Int, playerId: Int, newNumber: Int, currentYear: Int): String {
        val cleanNum = newNumber.coerceIn(1, 99)
        val st = loadState(currentYear)
        val oldNum = st.squadNumbersByPlayerId[playerId] ?: 0
        val existingOwner = st.squadNumbersByPlayerId.entries.firstOrNull { it.value == cleanNum && it.key != playerId }?.key
        st.squadNumbersByPlayerId[playerId] = cleanNum
        val swappedMsg = if (existingOwner != null) {
            if (oldNum in 1..99) {
                st.squadNumbersByPlayerId[existingOwner] = oldNum
                " Đã hoán đổi số áo #$oldNum cho đồng đội cũ."
            } else {
                st.squadNumbersByPlayerId.remove(existingOwner)
                " Đồng đội đang mặc áo #$cleanNum đã được gỡ số cũ."
            }
        } else {
            ""
        }
        saveState(st)
        return "Đã cấp số áo #$cleanNum thành công.$swappedMsg"
    }

    fun checkMatchdayForeignLimit(clubId: Int, starterPlayers: List<PlayerSummary>): String {
        val rule = getRuleForClub(clubId)
        if (rule.maxForeignMatch <= 0 || rule.nationId <= 0) return ""
        val foreignCount = starterPlayers.count { it.nationId > 0 && it.nationId != rule.nationId }
        return if (foreignCount > rule.maxForeignMatch) {
            "Cảnh báo luật ${rule.nationNameVi}: Đội hình xuất phát đang có $foreignCount ngoại binh (tối đa ${rule.maxForeignMatch} ngoại binh ra sân)."
        } else {
            ""
        }
    }

    fun runDailyRegistrationTick(
        clubId: Int,
        currentYear: Int,
        currentMonth: Int,
        currentDay: Int,
        currentEpochDay: Int,
        inboxState: CareerInboxState
    ) {
        if (careerId.isBlank() || clubId <= 0) return
        val st = loadState(currentYear)
        if (st.seasonYear != currentYear && currentMonth == 7 && currentDay >= 15) {
            st.seasonYear = currentYear
            st.submitted = false
            saveState(st)
        }
        if (!st.submitted && currentMonth in listOf(7, 8, 1) && currentEpochDay - st.lastReminderEpochDay >= 14) {
            st.lastReminderEpochDay = currentEpochDay
            saveState(st)
            val rule = getRuleForClub(clubId)
            val maxStr = if (rule.maxSquad > 0) "tối đa ${rule.maxSquad} cầu thủ" else "không giới hạn quân số"
            val fStr = if (rule.maxForeignSquad > 0) ", tối đa ${rule.maxForeignSquad} ngoại binh đăng ký" else ""
            val title = "Nhắc nhở chốt Danh sách Đăng ký Thi đấu (${rule.nationNameVi})"
            if (inboxState.items.none { it.title == title && it.dateEpochDay == currentEpochDay }) {
                inboxState.items.add(
                    0,
                    CareerNewsItem(
                        id = inboxState.nextNewsId++,
                        typeCode = "SQUAD_REGISTRATION",
                        category = NewsCategory.COMPETITIONS,
                        sender = "Ban Tổ chức Giải đấu",
                        title = title,
                        body = "CLB của bạn chưa chốt danh sách đăng ký mùa giải mới ($maxStr$fStr). Hãy vào tab Đội hình -> Đăng ký Đội hình & Số áo để xác nhận danh sách và cấp số áo 1-99.",
                        dateEpochDay = currentEpochDay,
                        dateLabelVi = String.format("%02d/%02d/%04d", currentDay, currentMonth, currentYear),
                        slice = TimeSlice.MORNING,
                        importance = 2,
                        responseLevel = ResponseLevel.INFO_ONLY,
                        isRead = false
                    )
                )
            }
        }
    }
}
