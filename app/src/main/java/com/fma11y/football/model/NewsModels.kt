package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

enum class NewsCategory(val code: String, val labelVi: String) {
    ALL("all", "Tất cả"),
    ACTION_REQUIRED("action", "Cần xử lý ngay"),
    COMPETITIONS("competitions", "Giải đấu"),
    TRANSFERS("transfers", "Chuyển nhượng"),
    CONTRACTS_MEDIA("contracts_media", "Hợp đồng & Truyền thông"),
    INJURIES_BANS("injuries_bans", "Chấn thương & Treo giò"),
    STAFF_CLUB("staff_club", "Ban huấn luyện & CLB"),
    RECORDS("records", "Kỷ lục"),
    JOBS("jobs", "Công việc"),
    WORLD_FOOTBALL("world", "Bóng đá thế giới");

    companion object {
        fun fromCode(code: String): NewsCategory {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: STAFF_CLUB
        }
    }
}

enum class TimeSlice(val code: Int, val labelVi: String) {
    MORNING(0, "Sáng"),
    AFTERNOON(1, "Chiều"),
    EVENING(2, "Tối");

    companion object {
        fun fromCode(code: Int): TimeSlice = entries.firstOrNull { it.code == code } ?: MORNING
    }
}

enum class ResponseLevel(val code: Int) {
    INFO(0),
    OPTIONAL_ACTION(1),
    MUST_RESPOND(2);

    companion object {
        fun fromCode(code: Int): ResponseLevel = entries.firstOrNull { it.code == code } ?: INFO
    }
}

data class NewsActionOption(
    val id: String,
    val labelVi: String,
    val resultNoticeVi: String,
    val effectCode: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("labelVi", labelVi)
        put("resultNoticeVi", resultNoticeVi)
        put("effectCode", effectCode)
    }

    companion object {
        fun fromJson(obj: JSONObject): NewsActionOption = NewsActionOption(
            id = obj.optString("id", "ok"),
            labelVi = obj.optString("labelVi", "Xác nhận"),
            resultNoticeVi = obj.optString("resultNoticeVi", ""),
            effectCode = obj.optString("effectCode", "")
        )
    }
}

data class CareerNewsItem(
    val id: Int,
    val typeCode: String,
    val category: NewsCategory,
    val sender: String,
    val title: String,
    val body: String,
    val dateEpochDay: Int,
    val dateLabelVi: String,
    val slice: TimeSlice,
    val importance: Int,
    val responseLevel: ResponseLevel,
    val options: List<NewsActionOption> = emptyList(),
    var chosenOptionId: String? = null,
    var chosenNoticeVi: String = "",
    val relatedPlayerId: Int = -1,
    val relatedPlayerName: String = "",
    val relatedClubId: Int = -1,
    val fanReaction: String = "",
    var isRead: Boolean = false
) {
    fun isMustRespondPending(): Boolean {
        return responseLevel == ResponseLevel.MUST_RESPOND && chosenOptionId == null && options.isNotEmpty()
    }

    fun isImportantUnread(): Boolean {
        return !isRead && importance >= 1
    }

    fun matchesFilter(filter: NewsCategory): Boolean {
        return when (filter) {
            NewsCategory.ALL -> true
            NewsCategory.ACTION_REQUIRED -> isMustRespondPending()
            else -> category == filter
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("typeCode", typeCode)
        put("category", category.code)
        put("sender", sender)
        put("title", title)
        put("body", body)
        put("dateEpochDay", dateEpochDay)
        put("dateLabelVi", dateLabelVi)
        put("slice", slice.code)
        put("importance", importance)
        put("responseLevel", responseLevel.code)
        val optArr = JSONArray()
        options.forEach { optArr.put(it.toJson()) }
        put("options", optArr)
        if (chosenOptionId != null) put("chosenOptionId", chosenOptionId)
        put("chosenNoticeVi", chosenNoticeVi)
        put("relatedPlayerId", relatedPlayerId)
        put("relatedPlayerName", relatedPlayerName)
        put("relatedClubId", relatedClubId)
        put("fanReaction", fanReaction)
        put("isRead", isRead)
    }

    companion object {
        fun fromJson(obj: JSONObject): CareerNewsItem {
            val optArr = obj.optJSONArray("options") ?: JSONArray()
            val opts = mutableListOf<NewsActionOption>()
            for (i in 0 until optArr.length()) {
                optArr.optJSONObject(i)?.let { opts.add(NewsActionOption.fromJson(it)) }
            }
            val chosen = if (obj.has("chosenOptionId") && !obj.isNull("chosenOptionId")) {
                obj.optString("chosenOptionId", "").ifBlank { null }
            } else {
                null
            }
            return CareerNewsItem(
                id = obj.optInt("id", 0),
                typeCode = obj.optString("typeCode", "GENERIC"),
                category = NewsCategory.fromCode(obj.optString("category", "staff_club")),
                sender = obj.optString("sender", "Câu lạc bộ"),
                title = obj.optString("title", "Thông báo"),
                body = obj.optString("body", ""),
                dateEpochDay = obj.optInt("dateEpochDay", 0),
                dateLabelVi = obj.optString("dateLabelVi", ""),
                slice = TimeSlice.fromCode(obj.optInt("slice", 0)),
                importance = obj.optInt("importance", 0),
                responseLevel = ResponseLevel.fromCode(obj.optInt("responseLevel", 0)),
                options = opts,
                chosenOptionId = chosen,
                chosenNoticeVi = obj.optString("chosenNoticeVi", ""),
                relatedPlayerId = obj.optInt("relatedPlayerId", -1),
                relatedPlayerName = obj.optString("relatedPlayerName", ""),
                relatedClubId = obj.optInt("relatedClubId", -1),
                fanReaction = obj.optString("fanReaction", ""),
                isRead = obj.optBoolean("isRead", false)
            )
        }
    }
}

data class CareerInboxState(
    var currentYear: Int = 2026,
    var currentMonth: Int = 7,
    var currentDay: Int = 1,
    var currentSlice: TimeSlice = TimeSlice.MORNING,
    var nextNewsId: Int = 1,
    var boardConfidence: Int = 65,
    var fanConfidence: Int = 65,
    var lockerMorale: Int = 68,
    var hideRoutineIntlNews: Boolean = false,
    var worldNewsEnabled: Boolean = true,
    var lastMatchReportedId: String = "",
    val items: MutableList<CareerNewsItem> = mutableListOf()
) {
    fun pendingMustRespondCount(): Int = items.count { it.isMustRespondPending() }

    fun unreadCount(): Int = items.count { !it.isRead }

    fun shouldStopForNews(): Boolean = items.any { it.isMustRespondPending() || it.isImportantUnread() }
}
