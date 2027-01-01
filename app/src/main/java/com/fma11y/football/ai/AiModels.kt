package com.fma11y.football.ai

import com.fma11y.football.model.ClubArchetype
import com.fma11y.football.model.PlayerSummary
import com.fma11y.football.model.SquadGapReport
import org.json.JSONObject

data class ManagerDna(
    val staffId: Int,
    val staffName: String,
    val staffCa: Int,
    val attackingBias: Int,
    val possessionVsDirect: Int,
    val pressingIntensity: Int,
    val youthTrust: Int,
    val rotationDiscipline: Int,
    val tacticalFlexibility: Int,
    val trainingIntensity: Int,
    val riskAppetite: Int,
    val preferredFormation: String,
    val secondaryFormation: String,
    val styleLabelVi: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("staffId", staffId)
        put("staffName", staffName)
        put("staffCa", staffCa)
        put("attackingBias", attackingBias)
        put("possessionVsDirect", possessionVsDirect)
        put("pressingIntensity", pressingIntensity)
        put("youthTrust", youthTrust)
        put("rotationDiscipline", rotationDiscipline)
        put("tacticalFlexibility", tacticalFlexibility)
        put("trainingIntensity", trainingIntensity)
        put("riskAppetite", riskAppetite)
        put("preferredFormation", preferredFormation)
        put("secondaryFormation", secondaryFormation)
        put("styleLabelVi", styleLabelVi)
    }
}

data class DoFDna(
    val staffName: String,
    val judgingPotential: Int,
    val negotiationToughness: Int,
    val financialDiscipline: Int
)

data class HoYDDna(
    val staffName: String,
    val youthDevelopmentRating: Int,
    val promotionAggressiveness: Int
)

enum class MatchImportance(val code: String, val labelVi: String) {
    FRIENDLY("FRIENDLY", "Giao hữu thử nghiệm"),
    LIGHT("LIGHT", "Trận nhẹ (Nên xoay tua)"),
    STANDARD("STANDARD", "Giải VĐQG chuẩn"),
    HIGH_STAKES("HIGH_STAKES", "Trận cầu đinh / Sinh tử")
}

data class TacticalBlueprint(
    val primaryFormation: String,
    val secondaryFormation: String,
    val labelVi: String,
    val gkTarget: Int,
    val defTarget: Int,
    val midTarget: Int,
    val fwdTarget: Int,
    val startDef: Int,
    val startMid: Int,
    val startFwd: Int,
    val mentalityVi: String,
    val pressingVi: String
)

data class ScheduleHorizon(
    val matchesInNext14Days: Int,
    val daysToNextMatch: Int,
    val nextOpponentName: String,
    val nextMatchImportance: MatchImportance,
    val isPreSeason: Boolean,
    val summaryVi: String
)

data class ClubBlackboard(
    val clubId: Int,
    val clubName: String,
    val archetype: ClubArchetype,
    val managerDna: ManagerDna,
    val dofDna: DoFDna,
    val hoydDna: HoYDDna,
    val blueprint: TacticalBlueprint,
    val squadGapReport: SquadGapReport,
    val avgFirstTeamCa: Double,
    val avgFitness: Int,
    val fatiguedCount: Int,
    val schedule: ScheduleHorizon,
    val budgetGbp: Long,
    val boardConfidence: Int,
    val headlineAdviceVi: String
)

data class PlayerSelectionScore(
    val player: PlayerSummary,
    val score: Int,
    val fitness: Int,
    val sharpness: Int,
    val isYouthProspect: Boolean,
    val noteVi: String
)

data class SquadSelectionProposal(
    val formation: String,
    val importance: MatchImportance,
    val startingEleven: List<PlayerSelectionScore>,
    val bench: List<PlayerSelectionScore>,
    val rotatedCount: Int,
    val youthIncludedCount: Int,
    val reasoningVi: String
)

data class WeeklyTrainingPlan(
    val templateCode: String,
    val titleVi: String,
    val intensityVi: String,
    val focusVi: String,
    val reasoningVi: String,
    val weekEpochDay: Int
)

data class FriendlyPlanItem(
    val opponentClubId: Int,
    val opponentName: String,
    val epochDay: Int,
    val dateLabelVi: String,
    val difficultyVi: String,
    val purposeVi: String
)

data class YouthPromotionAction(
    val playerId: Int,
    val playerName: String,
    val positionVi: String,
    val age: Int,
    val ca: Int,
    val pa: Int,
    val fromTier: String,
    val toTier: String,
    val reasonVi: String
)

data class AiMatchDirectives(
    val clubId: Int,
    val formation: String,
    val secondaryFormation: String,
    val importanceCode: String,
    val attackingBias: Int,
    val possessionVsDirect: Int,
    val pressingIntensity: Int,
    val tacticalFlexibility: Int,
    val youthTrust: Int,
    val subFitnessThreshold: Int,
    val youthSubMinute: Int,
    val chaseGoalMinute: Int,
    val protectLeadMinute: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("clubId", clubId)
        put("formation", formation)
        put("secondaryFormation", secondaryFormation)
        put("importanceCode", importanceCode)
        put("attackingBias", attackingBias)
        put("possessionVsDirect", possessionVsDirect)
        put("pressingIntensity", pressingIntensity)
        put("tacticalFlexibility", tacticalFlexibility)
        put("youthTrust", youthTrust)
        put("subFitnessThreshold", subFitnessThreshold)
        put("youthSubMinute", youthSubMinute)
        put("chaseGoalMinute", chaseGoalMinute)
        put("protectLeadMinute", protectLeadMinute)
    }
}
