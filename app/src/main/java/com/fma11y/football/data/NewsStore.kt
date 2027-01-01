package com.fma11y.football.data

import android.content.Context
import com.fma11y.football.model.CareerInboxState
import com.fma11y.football.model.CareerNewsItem
import com.fma11y.football.model.TimeSlice
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

class NewsStore(context: Context, careerId: String) {
    private val safeId = careerId.ifBlank { "default" }
    private val prefs = context.getSharedPreferences("fm_a11y_news_$safeId", Context.MODE_PRIVATE)

    companion object {
        private const val MAX_ITEMS = 120
        private val WEEKDAYS_VI = arrayOf(
            "Chủ Nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy"
        )

        fun formatDateVi(year: Int, month: Int, day: Int, slice: TimeSlice): String {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
                set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 31))
            }
            val dow = WEEKDAYS_VI[cal.get(Calendar.DAY_OF_WEEK).coerceIn(1, 7) - 1]
            return String.format(Locale.US, "%s, %02d/%02d/%04d (%s)", dow, day, month, year, slice.labelVi)
        }

        fun toEpochDay(year: Int, month: Int, day: Int): Int {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
                set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 31))
                set(Calendar.HOUR_OF_DAY, 12)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return (cal.timeInMillis / 86_400_000L).toInt()
        }

        fun advanceOneDay(state: CareerInboxState) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, state.currentYear)
                set(Calendar.MONTH, (state.currentMonth - 1).coerceIn(0, 11))
                set(Calendar.DAY_OF_MONTH, state.currentDay.coerceIn(1, 31))
                add(Calendar.DAY_OF_MONTH, 1)
            }
            state.currentYear = cal.get(Calendar.YEAR)
            state.currentMonth = cal.get(Calendar.MONTH) + 1
            state.currentDay = cal.get(Calendar.DAY_OF_MONTH)
            state.currentSlice = TimeSlice.MORNING
        }
    }

    fun load(defaultStartYear: Int = 2026): CareerInboxState {
        val raw = prefs.getString("inbox_state_json", null)
        if (raw.isNullOrBlank()) {
            return CareerInboxState(currentYear = defaultStartYear, currentMonth = 7, currentDay = 1)
        }
        return runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val list = mutableListOf<CareerNewsItem>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(CareerNewsItem.fromJson(it)) }
            }
            CareerInboxState(
                currentYear = obj.optInt("currentYear", defaultStartYear),
                currentMonth = obj.optInt("currentMonth", 7),
                currentDay = obj.optInt("currentDay", 1),
                currentSlice = TimeSlice.fromCode(obj.optInt("currentSlice", 0)),
                nextNewsId = obj.optInt("nextNewsId", (list.maxOfOrNull { it.id } ?: 0) + 1),
                boardConfidence = obj.optInt("boardConfidence", 65).coerceIn(10, 100),
                fanConfidence = obj.optInt("fanConfidence", 65).coerceIn(10, 100),
                lockerMorale = obj.optInt("lockerMorale", 68).coerceIn(10, 100),
                hideRoutineIntlNews = obj.optBoolean("hideRoutineIntlNews", false),
                worldNewsEnabled = obj.optBoolean("worldNewsEnabled", true),
                lastMatchReportedId = obj.optString("lastMatchReportedId", ""),
                items = list
            )
        }.getOrElse {
            AppLogger.e("NEWS", "Failed to parse inbox_state_json", it)
            CareerInboxState(currentYear = defaultStartYear, currentMonth = 7, currentDay = 1)
        }
    }

    fun save(state: CareerInboxState) {
        while (state.items.size > MAX_ITEMS) {
            val idxToDrop = state.items.indexOfLast { !it.isMustRespondPending() }
            if (idxToDrop >= 0) {
                state.items.removeAt(idxToDrop)
            } else {
                state.items.removeAt(state.items.lastIndex)
            }
        }
        val obj = JSONObject().apply {
            put("currentYear", state.currentYear)
            put("currentMonth", state.currentMonth)
            put("currentDay", state.currentDay)
            put("currentSlice", state.currentSlice.code)
            put("nextNewsId", state.nextNewsId)
            put("boardConfidence", state.boardConfidence)
            put("fanConfidence", state.fanConfidence)
            put("lockerMorale", state.lockerMorale)
            put("hideRoutineIntlNews", state.hideRoutineIntlNews)
            put("worldNewsEnabled", state.worldNewsEnabled)
            put("lastMatchReportedId", state.lastMatchReportedId)
            val arr = JSONArray()
            state.items.forEach { arr.put(it.toJson()) }
            put("items", arr)
        }
        prefs.edit().putString("inbox_state_json", obj.toString()).apply()
    }

    fun applyEffect(state: CareerInboxState, effectCode: String) {
        if (effectCode.isBlank()) return
        effectCode.split(";").forEach { token ->
            val parts = token.trim().split(":")
            if (parts.size == 2) {
                val delta = parts[1].toIntOrNull() ?: 0
                when (parts[0].lowercase(Locale.US)) {
                    "board" -> state.boardConfidence = (state.boardConfidence + delta).coerceIn(10, 100)
                    "fan" -> state.fanConfidence = (state.fanConfidence + delta).coerceIn(10, 100)
                    "morale" -> state.lockerMorale = (state.lockerMorale + delta).coerceIn(10, 100)
                }
            }
        }
    }
}
