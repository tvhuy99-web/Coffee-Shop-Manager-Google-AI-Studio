package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

data class PressOption(
    val toneCode: String,
    val toneLabelVi: String,
    val textVi: String,
    val fanDelta: Int,
    val boardDelta: Int,
    val moraleDelta: Int,
    val styleTag: String,
    val headlineVi: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("toneCode", toneCode)
        put("toneLabelVi", toneLabelVi)
        put("textVi", textVi)
        put("fanDelta", fanDelta)
        put("boardDelta", boardDelta)
        put("moraleDelta", moraleDelta)
        put("styleTag", styleTag)
        put("headlineVi", headlineVi)
    }

    companion object {
        fun fromJson(o: JSONObject): PressOption = PressOption(
            toneCode = o.optString("toneCode", "CALM"),
            toneLabelVi = o.optString("toneLabelVi"),
            textVi = o.optString("textVi"),
            fanDelta = o.optInt("fanDelta", 0),
            boardDelta = o.optInt("boardDelta", 0),
            moraleDelta = o.optInt("moraleDelta", 0),
            styleTag = o.optString("styleTag", "CALM"),
            headlineVi = o.optString("headlineVi")
        )
    }
}

data class PressQuestion(
    val promptVi: String,
    val options: List<PressOption>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("promptVi", promptVi)
        val arr = JSONArray()
        for (op in options) arr.put(op.toJson())
        put("options", arr)
    }

    companion object {
        fun fromJson(o: JSONObject): PressQuestion {
            val ops = mutableListOf<PressOption>()
            o.optJSONArray("options")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { ops.add(PressOption.fromJson(it)) }
            }
            return PressQuestion(o.optString("promptVi"), ops)
        }
    }
}

data class PressSession(
    val id: String,
    val typeCode: String,
    val titleVi: String,
    val opponentName: String,
    val opponentClubId: Int,
    val createdEpochDay: Int,
    val dateLabelVi: String,
    var status: String,
    val questions: List<PressQuestion>,
    var summaryVi: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("typeCode", typeCode)
        put("titleVi", titleVi)
        put("opponentName", opponentName)
        put("opponentClubId", opponentClubId)
        put("createdEpochDay", createdEpochDay)
        put("dateLabelVi", dateLabelVi)
        put("status", status)
        val qArr = JSONArray()
        for (q in questions) qArr.put(q.toJson())
        put("questions", qArr)
        put("summaryVi", summaryVi)
    }

    companion object {
        fun fromJson(o: JSONObject): PressSession {
            val qs = mutableListOf<PressQuestion>()
            o.optJSONArray("questions")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { qs.add(PressQuestion.fromJson(it)) }
            }
            return PressSession(
                id = o.optString("id"),
                typeCode = o.optString("typeCode", "PRE_MATCH"),
                titleVi = o.optString("titleVi"),
                opponentName = o.optString("opponentName"),
                opponentClubId = o.optInt("opponentClubId", -1),
                createdEpochDay = o.optInt("createdEpochDay", 0),
                dateLabelVi = o.optString("dateLabelVi"),
                status = o.optString("status", "PENDING"),
                questions = qs,
                summaryVi = o.optString("summaryVi")
            )
        }
    }
}

data class ManagerRelationship(
    val managerId: Int,
    val managerName: String,
    val clubId: Int,
    val clubName: String,
    var score: Int = 0,
    var lastMindGameEpochDay: Int = -100
) {
    fun relationLabelVi(): String = when {
        score >= 35 -> "Thân thiện (+$score)"
        score >= 12 -> "Tôn trọng (+$score)"
        score <= -35 -> "Kình địch ($score)"
        score <= -12 -> "Căng thẳng ($score)"
        else -> "Bình thường ($score)"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("managerId", managerId)
        put("managerName", managerName)
        put("clubId", clubId)
        put("clubName", clubName)
        put("score", score)
        put("lastMindGameEpochDay", lastMindGameEpochDay)
    }

    companion object {
        fun fromJson(o: JSONObject): ManagerRelationship = ManagerRelationship(
            managerId = o.optInt("managerId", -1),
            managerName = o.optString("managerName"),
            clubId = o.optInt("clubId", -1),
            clubName = o.optString("clubName"),
            score = o.optInt("score", 0),
            lastMindGameEpochDay = o.optInt("lastMindGameEpochDay", -100)
        )
    }
}

data class MediaHeadline(
    val dateLabelVi: String,
    val headlineVi: String,
    val sourceVi: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("dateLabelVi", dateLabelVi)
        put("headlineVi", headlineVi)
        put("sourceVi", sourceVi)
    }

    companion object {
        fun fromJson(o: JSONObject): MediaHeadline = MediaHeadline(
            dateLabelVi = o.optString("dateLabelVi"),
            headlineVi = o.optString("headlineVi"),
            sourceVi = o.optString("sourceVi", "Thể thao 24h")
        )
    }
}

data class MediaWorldState(
    var pendingSession: PressSession? = null,
    val recentSessions: MutableList<PressSession> = mutableListOf(),
    val relationships: MutableList<ManagerRelationship> = mutableListOf(),
    val headlines: MutableList<MediaHeadline> = mutableListOf(),
    var attendedCount: Int = 0,
    var delegatedCount: Int = 0,
    var calmCount: Int = 0,
    var passionateCount: Int = 0,
    var mindGameCount: Int = 0,
    var lastAutoPressEpochDay: Int = -100
) {
    fun toJson(): JSONObject = JSONObject().apply {
        pendingSession?.let { put("pendingSession", it.toJson()) }
        val rArr = JSONArray()
        for (s in recentSessions) rArr.put(s.toJson())
        put("recentSessions", rArr)
        val relArr = JSONArray()
        for (r in relationships) relArr.put(r.toJson())
        put("relationships", relArr)
        val hArr = JSONArray()
        for (h in headlines) hArr.put(h.toJson())
        put("headlines", hArr)
        put("attendedCount", attendedCount)
        put("delegatedCount", delegatedCount)
        put("calmCount", calmCount)
        put("passionateCount", passionateCount)
        put("mindGameCount", mindGameCount)
        put("lastAutoPressEpochDay", lastAutoPressEpochDay)
    }

    companion object {
        fun fromJson(o: JSONObject): MediaWorldState {
            val pending = o.optJSONObject("pendingSession")?.let { PressSession.fromJson(it) }
            val rec = mutableListOf<PressSession>()
            o.optJSONArray("recentSessions")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { rec.add(PressSession.fromJson(it)) }
            }
            val rels = mutableListOf<ManagerRelationship>()
            o.optJSONArray("relationships")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { rels.add(ManagerRelationship.fromJson(it)) }
            }
            val hls = mutableListOf<MediaHeadline>()
            o.optJSONArray("headlines")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { hls.add(MediaHeadline.fromJson(it)) }
            }
            return MediaWorldState(
                pendingSession = pending,
                recentSessions = rec,
                relationships = rels,
                headlines = hls,
                attendedCount = o.optInt("attendedCount", 0),
                delegatedCount = o.optInt("delegatedCount", 0),
                calmCount = o.optInt("calmCount", 0),
                passionateCount = o.optInt("passionateCount", 0),
                mindGameCount = o.optInt("mindGameCount", 0),
                lastAutoPressEpochDay = o.optInt("lastAutoPressEpochDay", -100)
            )
        }
    }
}
