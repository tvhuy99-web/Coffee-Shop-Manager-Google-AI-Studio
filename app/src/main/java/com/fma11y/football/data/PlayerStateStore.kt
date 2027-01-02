package com.fma11y.football.data

import android.content.Context

class PlayerStateStore(context: Context, careerId: String) {
    private val safeCareer = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_pstate_$safeCareer", Context.MODE_PRIVATE)

    fun isShortlisted(playerId: Int): Boolean = playerId.toString() in getSet("shortlist")

    fun setShortlisted(playerId: Int, shortlisted: Boolean) {
        val s = getSet("shortlist").toMutableSet()
        if (shortlisted) s.add(playerId.toString()) else s.remove(playerId.toString())
        prefs.edit().putStringSet("shortlist", s).apply()
    }

    fun getShortlistIds(): Set<Int> = getSet("shortlist").mapNotNull { it.toIntOrNull() }.toSet()

    fun isScouted(playerId: Int): Boolean = playerId.toString() in getSet("scouted")

    fun markScouted(playerId: Int) {
        val s = getSet("scouted").toMutableSet()
        s.add(playerId.toString())
        prefs.edit().putStringSet("scouted", s).apply()
    }

    fun isInReserves(playerId: Int): Boolean = playerId.toString() in getSet("reserves")

    fun setInReserves(playerId: Int, inReserves: Boolean) {
        val s = getSet("reserves").toMutableSet()
        if (inReserves) s.add(playerId.toString()) else s.remove(playerId.toString())
        prefs.edit().putStringSet("reserves", s).apply()
    }

    fun isReleased(playerId: Int): Boolean = playerId.toString() in getSet("released")

    fun markReleased(playerId: Int) {
        val s = getSet("released").toMutableSet()
        s.add(playerId.toString())
        prefs.edit().putStringSet("released", s).apply()
    }

    fun isOnLeave(playerId: Int): Boolean = playerId.toString() in getSet("on_leave")

    fun setOnLeave(playerId: Int, onLeave: Boolean) {
        val s = getSet("on_leave").toMutableSet()
        if (onLeave) s.add(playerId.toString()) else s.remove(playerId.toString())
        prefs.edit().putStringSet("on_leave", s).apply()
    }

    fun getNickname(playerId: Int): String = prefs.getString("nick_$playerId", "") ?: ""

    fun setNickname(playerId: Int, nickname: String) {
        prefs.edit().putString("nick_$playerId", nickname.trim()).apply()
    }

    fun getNote(playerId: Int): String = prefs.getString("note_$playerId", "") ?: ""

    fun setNote(playerId: Int, note: String) {
        prefs.edit().putString("note_$playerId", note.trim()).apply()
    }

    fun getTransferStatus(playerId: Int): String =
        prefs.getString("trf_status_$playerId", "Không rao bán") ?: "Không rao bán"

    fun setTransferStatus(playerId: Int, status: String) {
        prefs.edit().putString("trf_status_$playerId", status).apply()
    }

    fun getAskingPriceGbp(playerId: Int): Int = prefs.getInt("ask_price_$playerId", -1)

    fun setAskingPriceGbp(playerId: Int, priceGbp: Int) {
        prefs.edit().putInt("ask_price_$playerId", priceGbp).apply()
    }

    fun getSquadStatus(playerId: Int): String =
        prefs.getString("squad_status_$playerId", "Đội một quan trọng") ?: "Đội một quan trọng"

    fun setSquadStatus(playerId: Int, status: String) {
        prefs.edit().putString("squad_status_$playerId", status).apply()
    }

    fun getActiveOfferLabel(playerId: Int): String =
        prefs.getString("offer_$playerId", "") ?: ""

    fun setActiveOfferLabel(playerId: Int, label: String) {
        prefs.edit().putString("offer_$playerId", label.trim()).apply()
    }

    fun getDisciplineLog(playerId: Int): String =
        prefs.getString("disc_$playerId", "") ?: ""

    fun setDisciplineLog(playerId: Int, log: String) {
        prefs.edit().putString("disc_$playerId", log.trim()).apply()
    }

    fun getCompareSlot1(): Int = prefs.getInt("compare_1", -1)

    fun setCompareSlot1(playerId: Int) {
        prefs.edit().putInt("compare_1", playerId).apply()
    }

    fun getCompareSlot2(): Int = prefs.getInt("compare_2", -1)

    fun setCompareSlot2(playerId: Int) {
        prefs.edit().putInt("compare_2", playerId).apply()
    }

    fun getSuspendedMatches(playerId: Int): Int = prefs.getInt("susp_matches_$playerId", 0).coerceAtLeast(0)

    fun addSuspensionMatches(playerId: Int, matches: Int) {
        if (playerId <= 0 || matches <= 0) return
        val next = (getSuspendedMatches(playerId) + matches).coerceAtMost(6)
        val s = getSet("suspended_ids").toMutableSet()
        s.add(playerId.toString())
        prefs.edit()
            .putInt("susp_matches_$playerId", next)
            .putStringSet("suspended_ids", s)
            .apply()
    }

    fun decrementSuspensionMatch(playerId: Int) {
        if (playerId <= 0) return
        val cur = getSuspendedMatches(playerId)
        if (cur <= 0) return
        val next = (cur - 1).coerceAtLeast(0)
        val editor = prefs.edit().putInt("susp_matches_$playerId", next)
        if (next == 0) {
            val s = getSet("suspended_ids").toMutableSet()
            s.remove(playerId.toString())
            editor.putStringSet("suspended_ids", s)
        }
        editor.apply()
    }

    fun getAllSuspendedPlayerIds(): Set<Int> {
        return getSet("suspended_ids")
            .mapNotNull { it.toIntOrNull() }
            .filter { getSuspendedMatches(it) > 0 }
            .toSet()
    }

    private fun getSet(key: String): Set<String> {
        return prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()
    }
}
