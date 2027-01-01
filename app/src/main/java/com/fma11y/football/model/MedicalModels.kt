package com.fma11y.football.model

enum class InjuryRiskLevel(val code: String, val labelVi: String, val adviceVi: String) {
    LOW("LOW", "Thấp", "An toàn thi đấu"),
    MODERATE("MODERATE", "Trung bình", "Theo dõi tải vận động"),
    HIGH("HIGH", "Cao (Vùng Vàng)", "Nên giảm tải hoặc xoay tua"),
    CRITICAL("CRITICAL", "Rất cao (Vùng Đỏ)", "Nguy cơ chấn thương cao — cần nghỉ ngơi")
}

data class InjuryCatalogEntry(
    val id: String,
    val nameVi: String,
    val bodyPartVi: String,
    val minDays: Int,
    val maxDays: Int,
    val severity: String,
    val recurrenceRisk: Double,
    val matchWeight: Int,
    val trainingWeight: Int,
    val canPlayWithInjection: Boolean
)

data class PlayerMedicalState(
    val personId: Int,
    val condition: Int = 96,
    val sharpness: Int = 85,
    val fatigue: Int = 12,
    val injuryId: String = "",
    val injuryNameVi: String = "",
    val bodyPartVi: String = "",
    val severity: String = "",
    val injuryDaysLeft: Int = 0,
    val totalInjuryDays: Int = 0,
    val canInject: Boolean = false,
    val injectedForNextMatch: Boolean = false,
    val restDaysLeft: Int = 0,
    val recurrenceCount: Int = 0,
    val lastUpdatedEpochDay: Int = 0
) {
    val isInjured: Boolean
        get() = injuryDaysLeft > 0

    val isUnavailableForMatch: Boolean
        get() = injuryDaysLeft > 0 && !injectedForNextMatch

    fun severityLabelVi(): String = when (severity.lowercase()) {
        "severe" -> "Nặng"
        "moderate" -> "Trung bình"
        "minor" -> "Nhẹ"
        else -> "Không"
    }
}

data class MedicalDailyTickResult(
    val newInjuriesCount: Int,
    val recoveredCount: Int,
    val redZoneCount: Int,
    val newsItemsAdded: Int
)

data class ClubMedicalOverview(
    val avgCondition: Int,
    val avgSharpness: Int,
    val avgFatigue: Int,
    val injuredCount: Int,
    val redZoneCount: Int,
    val yellowZoneCount: Int,
    val medicalBonusPct: Int
)
