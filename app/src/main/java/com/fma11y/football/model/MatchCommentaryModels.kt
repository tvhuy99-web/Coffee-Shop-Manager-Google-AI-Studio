package com.fma11y.football.model

import org.json.JSONObject

data class MatchContext(
    val homeTeamName: String,
    val awayTeamName: String,
    val homeScore: Int = 0,
    val awayScore: Int = 0,
    val homeGkName: String = "thủ môn đội chủ nhà",
    val awayGkName: String = "thủ môn đội khách"
)

data class MatchEventMetadata(
    val escapedPressure: Boolean = false,
    val overload: Boolean = false,
    val sustainedPressure: Boolean = false,
    val timeWasting: Boolean = false,
    val tenMen: Boolean = false,
    val freeKickExecuted: Boolean = false,
    val finesse: Boolean = false,
    val shotType: String = "",
    val reboundShot: Boolean = false,
    val passType: String = "",
    val inBox: Boolean = false,
    val distanceM: Float? = null,
    val oneVsOne: Boolean = false,
    val scored: Boolean? = null,
    val outcome: String = "",
    val cause: String = "",
    val goalkeeper: String = "",
    val injuryKind: String = "",
    val addedMinutes: Int? = null,
    val xg: Double? = null
) {
    companion object {
        fun fromJson(obj: JSONObject?): MatchEventMetadata {
            if (obj == null) return MatchEventMetadata()
            val extra = obj.optJSONObject("extra")
            val added = extra?.optString("addedMinutes", "")?.toIntOrNull()
                ?: extra?.optString("added_minutes", "")?.toIntOrNull()
                ?: extra?.optString("addedSeconds", "")?.toIntOrNull()?.let { ((it + 30) / 60).coerceAtLeast(1) }
                ?: extra?.optString("addedMs", "")?.toIntOrNull()?.let { ((it + 30000) / 60000).coerceAtLeast(1) }
            return MatchEventMetadata(
                escapedPressure = obj.optBoolean("escapedPressure", false),
                overload = obj.optBoolean("overload", false),
                sustainedPressure = obj.optBoolean("sustainedPressure", false),
                timeWasting = obj.optBoolean("timeWasting", false),
                tenMen = obj.optBoolean("tenMen", false),
                freeKickExecuted = obj.optBoolean("freeKickExecuted", false),
                finesse = obj.optBoolean("finesse", false),
                shotType = obj.optString("shotType", ""),
                reboundShot = obj.optBoolean("reboundShot", false),
                passType = obj.optString("passType", ""),
                inBox = obj.optBoolean("inBox", false),
                distanceM = if (obj.has("distance") && !obj.isNull("distance")) obj.optDouble("distance").toFloat() else null,
                oneVsOne = obj.optBoolean("oneVsOne", false),
                scored = if (obj.has("scored") && !obj.isNull("scored")) obj.optBoolean("scored") else null,
                outcome = obj.optString("outcome", ""),
                cause = obj.optString("cause", ""),
                goalkeeper = obj.optString("goalkeeper", ""),
                injuryKind = obj.optString("injuryKind", ""),
                addedMinutes = added,
                xg = if (obj.has("xg") && !obj.isNull("xg")) obj.optDouble("xg") else null
            )
        }
    }
}

data class MatchEventPayload(
    val sequence: Int,
    val gameSecond: Int,
    val period: Int,
    val periodElapsedSecond: Int,
    val kind: String,
    val highlightTier: String,
    val side: String,
    val actor: String,
    val target: String,
    val metadata: MatchEventMetadata
) {
    fun formatMinuteLabel(): String {
        val totalMin = (gameSecond / 60).coerceAtLeast(1)
        val elapsedMin = periodElapsedSecond / 60
        return when (period) {
            1 -> if (elapsedMin > 45) "45+${elapsedMin - 45}" else totalMin.coerceAtMost(45).toString()
            2 -> if (elapsedMin > 45) "90+${elapsedMin - 45}" else (45 + elapsedMin).coerceIn(46, 90).toString()
            3 -> if (elapsedMin > 15) "105+${elapsedMin - 15}" else (90 + elapsedMin).coerceIn(91, 105).toString()
            4 -> if (elapsedMin > 15) "120+${elapsedMin - 15}" else (105 + elapsedMin).coerceIn(106, 120).toString()
            5 -> "Luân lưu"
            else -> totalMin.toString()
        }
    }

    companion object {
        fun fromJson(obj: JSONObject): MatchEventPayload {
            return MatchEventPayload(
                sequence = obj.optInt("sequence", 0),
                gameSecond = obj.optInt("gameSecond", 0),
                period = obj.optInt("period", 1),
                periodElapsedSecond = obj.optInt("periodElapsedSecond", 0),
                kind = obj.optString("kind", ""),
                highlightTier = obj.optString("highlightTier", "NONE"),
                side = obj.optString("side", ""),
                actor = obj.optString("actor", ""),
                target = obj.optString("target", ""),
                metadata = MatchEventMetadata.fromJson(obj.optJSONObject("metadata"))
            )
        }
    }
}

data class RenderedCommentary(
    val sequence: Int,
    val minuteLabel: String,
    val text: String,
    val priority: Int,
    val soundGroup: String,
    val waitOnSound: Boolean,
    val isMajorEvent: Boolean,
    val isMinorInjury: Boolean,
    val isStoppage: Boolean
)
