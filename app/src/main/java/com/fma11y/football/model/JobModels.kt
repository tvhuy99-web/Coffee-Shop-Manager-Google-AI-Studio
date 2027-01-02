package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

data class JobVacancy(
    val clubId: Int,
    val clubName: String,
    val divisionId: String,
    val divisionName: String,
    val clubReputation: Int,
    val reasonVi: String,
    val openedEpoch: Int,
    val expiresEpoch: Int,
    val appliedByUser: Boolean = false,
    val userRejected: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("clubId", clubId)
        put("clubName", clubName)
        put("divisionId", divisionId)
        put("divisionName", divisionName)
        put("clubReputation", clubReputation)
        put("reasonVi", reasonVi)
        put("openedEpoch", openedEpoch)
        put("expiresEpoch", expiresEpoch)
        put("appliedByUser", appliedByUser)
        put("userRejected", userRejected)
    }

    companion object {
        fun fromJson(o: JSONObject): JobVacancy = JobVacancy(
            clubId = o.optInt("clubId", -1),
            clubName = o.optString("clubName", ""),
            divisionId = o.optString("divisionId", ""),
            divisionName = o.optString("divisionName", ""),
            clubReputation = o.optInt("clubReputation", 2000),
            reasonVi = o.optString("reasonVi", ""),
            openedEpoch = o.optInt("openedEpoch", 0),
            expiresEpoch = o.optInt("expiresEpoch", 0),
            appliedByUser = o.optBoolean("appliedByUser", false),
            userRejected = o.optBoolean("userRejected", false)
        )
    }
}

data class ManagerSpellRecord(
    val clubId: Int,
    val clubName: String,
    val divisionName: String,
    val startDateVi: String,
    val endDateVi: String,
    val exitReasonVi: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("clubId", clubId)
        put("clubName", clubName)
        put("divisionName", divisionName)
        put("startDateVi", startDateVi)
        put("endDateVi", endDateVi)
        put("exitReasonVi", exitReasonVi)
    }

    companion object {
        fun fromJson(o: JSONObject): ManagerSpellRecord = ManagerSpellRecord(
            clubId = o.optInt("clubId", -1),
            clubName = o.optString("clubName", ""),
            divisionName = o.optString("divisionName", ""),
            startDateVi = o.optString("startDateVi", ""),
            endDateVi = o.optString("endDateVi", ""),
            exitReasonVi = o.optString("exitReasonVi", "")
        )
    }
}

data class JobCareerState(
    var managerReputation: Int = 3200,
    var currentSpellStartVi: String = "01/07/2026",
    var ultimatumActive: Boolean = false,
    var ultimatumIssuedEpoch: Int = 0,
    var lastAiEvalEpoch: Int = 0,
    val vacancies: MutableList<JobVacancy> = mutableListOf(),
    val spells: MutableList<ManagerSpellRecord> = mutableListOf()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("managerReputation", managerReputation)
        put("currentSpellStartVi", currentSpellStartVi)
        put("ultimatumActive", ultimatumActive)
        put("ultimatumIssuedEpoch", ultimatumIssuedEpoch)
        put("lastAiEvalEpoch", lastAiEvalEpoch)
        put("vacancies", JSONArray().apply { vacancies.forEach { put(it.toJson()) } })
        put("spells", JSONArray().apply { spells.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject): JobCareerState {
            val st = JobCareerState(
                managerReputation = o.optInt("managerReputation", 3200),
                currentSpellStartVi = o.optString("currentSpellStartVi", "01/07/2026"),
                ultimatumActive = o.optBoolean("ultimatumActive", false),
                ultimatumIssuedEpoch = o.optInt("ultimatumIssuedEpoch", 0),
                lastAiEvalEpoch = o.optInt("lastAiEvalEpoch", 0)
            )
            val va = o.optJSONArray("vacancies") ?: JSONArray()
            for (i in 0 until va.length()) {
                va.optJSONObject(i)?.let { st.vacancies.add(JobVacancy.fromJson(it)) }
            }
            val sp = o.optJSONArray("spells") ?: JSONArray()
            for (i in 0 until sp.length()) {
                sp.optJSONObject(i)?.let { st.spells.add(ManagerSpellRecord.fromJson(it)) }
            }
            return st
        }
    }
}

data class JobTickOutcome(
    val userSacked: Boolean = false,
    val ultimatumIssued: Boolean = false,
    val newVacancyOpened: Boolean = false,
    val summaryVi: String = ""
)

data class HolidaySummary(
    val daysAdvanced: Int,
    val matchesPlayed: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val stopReasonVi: String
)
