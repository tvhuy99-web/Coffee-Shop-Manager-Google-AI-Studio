package com.fma11y.football.model

enum class TrainingIntensity(
    val code: String,
    val labelVi: String,
    val devSpeedMult: Double,
    val injuryRiskMult: Double,
    val condRecDelta: Int,
    val fatDecayDelta: Int
) {
    LIGHT("LIGHT", "Tập nhẹ (Giữ sức)", 0.65, 0.55, 4, 3),
    NORMAL("NORMAL", "Tiêu chuẩn (Cân bằng)", 1.00, 1.00, 0, 0),
    DOUBLE("DOUBLE", "Tập gấp đôi (+30% tiến độ)", 1.30, 1.45, -3, -3);

    companion object {
        fun fromCode(code: String): TrainingIntensity {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: NORMAL
        }
    }
}

data class IndividualFocusSpec(
    val code: String,
    val nameVi: String,
    val isGoalkeeper: Boolean,
    val targetAttrs: List<Int>,
    val descriptionVi: String
)

data class PlayerDevelopmentState(
    val personId: Int,
    val attrBlobOverride: ByteArray? = null,
    val persBlobOverride: ByteArray? = null,
    val attrProgressJson: String = "{}",
    val lastDeltaJson: String = "{}",
    val individualFocus: String = "BALANCED",
    val intensity: TrainingIntensity = TrainingIntensity.NORMAL,
    val mentorId: Int = -1,
    val monthlyMinutes: Int = 0,
    val monthlyMatches: Int = 0,
    val monthlyRatingSum: Double = 0.0,
    val lastDevEpochDay: Int = 0
)

data class ClubCoachingRating(
    val stars: Double,
    val trainingFacility: Int,
    val coachCount: Int,
    val summaryVi: String
)

data class MonthlyDevHighlight(
    val playerId: Int,
    val displayName: String,
    val positionVi: String,
    val age: Int,
    val ca: Int,
    val pa: Int,
    val tierLabelVi: String,
    val netChange: Int,
    val changedAttrsVi: List<String>,
    val monthlyMinutes: Int,
    val noteVi: String
)

data class TrainingTickResult(
    val evaluatedPlayers: Int,
    val improvedPlayers: Int,
    val declinedPlayers: Int,
    val mentorShifts: Int,
    val reportPosted: Boolean
)
