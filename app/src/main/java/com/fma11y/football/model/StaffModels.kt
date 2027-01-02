package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

enum class StaffRoleCategory(
    val dbJobCode: String,
    val labelVi: String,
    val shortVi: String
) {
    ASSISTANT("assistant_manager", "Trợ lý Huấn luyện viên", "Trợ lý HLV"),
    COACH("coach", "Huấn luyện viên chuyên môn", "HLV"),
    SCOUT("scout", "Tuyển trạch viên", "Tuyển trạch"),
    PHYSIO("physio", "Bác sĩ / Vật lý trị liệu", "Bác sĩ"),
    DOF("director_of_football", "Giám đốc Bóng đá", "GĐBĐ");

    companion object {
        fun fromJobCode(job: String?): StaffRoleCategory {
            val j = (job ?: "").lowercase()
            return when {
                j.contains("assistant") -> ASSISTANT
                j.contains("scout") -> SCOUT
                j.contains("physio") -> PHYSIO
                j.contains("director") || j.contains("general_manager") -> DOF
                else -> COACH
            }
        }
    }
}

data class StaffAttributes12(
    val attacking: Int,
    val defending: Int,
    val technical: Int,
    val tactical: Int,
    val goalkeeping: Int,
    val fitness: Int,
    val youngsters: Int,
    val jpa: Int,
    val jpp: Int,
    val physio: Int,
    val manManagement: Int,
    val motivating: Int
)

data class StaffProfile(
    val id: Int,
    val displayName: String,
    val birthYear: Int,
    val nationId: Int,
    val clubId: Int,
    val clubName: String,
    val jobCode: String,
    val jobVi: String,
    val roleCategory: StaffRoleCategory,
    val ca: Int,
    val pa: Int,
    val rep: Int,
    val wage: Int,
    val contractEnd: String,
    val attrs: StaffAttributes12
)

data class ClubStaffLimits(
    val tierLabel: String,
    val maxAssistant: Int,
    val maxDof: Int,
    val maxCoach: Int,
    val maxScout: Int,
    val maxPhysio: Int
) {
    fun limitFor(role: StaffRoleCategory): Int = when (role) {
        StaffRoleCategory.ASSISTANT -> maxAssistant
        StaffRoleCategory.DOF -> maxDof
        StaffRoleCategory.COACH -> maxCoach
        StaffRoleCategory.SCOUT -> maxScout
        StaffRoleCategory.PHYSIO -> maxPhysio
    }
}

data class CoachingCategoryRating(
    val areaNameVi: String,
    val stars: Double,
    val workloadLabelVi: String,
    val leadCoachName: String,
    val leadScore: Int
)

data class StaffResponsibilities(
    var assistantHandlesFirstTeamTraining: Boolean = false,
    var assistantHandlesYouthTraining: Boolean = true,
    var dofHandlesYouthRenewals: Boolean = false,
    var chiefScoutAutoAssigns: Boolean = true,
    var assistantHandlesFriendlies: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("assistantHandlesFirstTeamTraining", assistantHandlesFirstTeamTraining)
        put("assistantHandlesYouthTraining", assistantHandlesYouthTraining)
        put("dofHandlesYouthRenewals", dofHandlesYouthRenewals)
        put("chiefScoutAutoAssigns", chiefScoutAutoAssigns)
        put("assistantHandlesFriendlies", assistantHandlesFriendlies)
    }

    companion object {
        fun fromJson(obj: JSONObject?): StaffResponsibilities {
            if (obj == null) return StaffResponsibilities()
            return StaffResponsibilities(
                assistantHandlesFirstTeamTraining = obj.optBoolean("assistantHandlesFirstTeamTraining", false),
                assistantHandlesYouthTraining = obj.optBoolean("assistantHandlesYouthTraining", true),
                dofHandlesYouthRenewals = obj.optBoolean("dofHandlesYouthRenewals", false),
                chiefScoutAutoAssigns = obj.optBoolean("chiefScoutAutoAssigns", true),
                assistantHandlesFriendlies = obj.optBoolean("assistantHandlesFriendlies", true)
            )
        }
    }
}

data class StaffJobAdvert(
    val id: String,
    val roleCode: String,
    val roleLabelVi: String,
    val postedEpochDay: Int,
    val resolveEpochDay: Int,
    var status: String,
    val applicantIds: MutableList<Int> = mutableListOf()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("roleCode", roleCode)
        put("roleLabelVi", roleLabelVi)
        put("postedEpochDay", postedEpochDay)
        put("resolveEpochDay", resolveEpochDay)
        put("status", status)
        put("applicantIds", JSONArray(applicantIds))
    }

    companion object {
        fun fromJson(obj: JSONObject): StaffJobAdvert {
            val apps = mutableListOf<Int>()
            obj.optJSONArray("applicantIds")?.let { a -> for (i in 0 until a.length()) apps.add(a.optInt(i)) }
            return StaffJobAdvert(
                id = obj.optString("id"),
                roleCode = obj.optString("roleCode", "coach"),
                roleLabelVi = obj.optString("roleLabelVi", "HLV"),
                postedEpochDay = obj.optInt("postedEpochDay", 0),
                resolveEpochDay = obj.optInt("resolveEpochDay", 0),
                status = obj.optString("status", "OPEN"),
                applicantIds = apps
            )
        }
    }
}

data class StaffManagementState(
    val responsibilities: StaffResponsibilities = StaffResponsibilities(),
    val adverts: MutableList<StaffJobAdvert> = mutableListOf(),
    var lastAiStaffSyncEpochDay: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("responsibilities", responsibilities.toJson())
        val arr = JSONArray()
        for (ad in adverts) arr.put(ad.toJson())
        put("adverts", arr)
        put("lastAiStaffSyncEpochDay", lastAiStaffSyncEpochDay)
    }

    companion object {
        fun fromJson(obj: JSONObject): StaffManagementState {
            val ads = mutableListOf<StaffJobAdvert>()
            obj.optJSONArray("adverts")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { ads.add(StaffJobAdvert.fromJson(it)) }
            }
            return StaffManagementState(
                responsibilities = StaffResponsibilities.fromJson(obj.optJSONObject("responsibilities")),
                adverts = ads,
                lastAiStaffSyncEpochDay = obj.optInt("lastAiStaffSyncEpochDay", 0)
            )
        }
    }
}

data class StaffNegotiationResult(
    val accepted: Boolean,
    val messageVi: String,
    val compensationFeeGbp: Long = 0L
)

data class StaffTickOutcome(
    val advertsResolved: Int = 0,
    val aiSignings: Int = 0,
    val youthRenewed: Int = 0,
    val summaryVi: String = ""
)
