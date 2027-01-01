package com.fma11y.football.model

data class PlayerSeasonStatRow(
    val personId: Int,
    val seasonYear: Int,
    val clubId: Int,
    val clubName: String,
    val apps: Int = 0,
    val goals: Int = 0,
    val assists: Int = 0,
    val yellowCards: Int = 0,
    val redCards: Int = 0,
    val cleanSheets: Int = 0,
    val motm: Int = 0,
    val ratingSum: Double = 0.0
) {
    val avgRating: Double
        get() = if (apps > 0) ratingSum / apps else 0.0

    fun seasonLabel(): String = "$seasonYear/${(seasonYear + 1) % 100}"
}

data class SeasonHistoryRecord(
    val seasonYear: Int,
    val divisionId: String,
    val divisionName: String,
    val championClubId: Int,
    val championName: String,
    val userClubId: Int,
    val userRank: Int,
    val userPts: Int,
    val topScorerName: String,
    val topScorerGoals: Int,
    val potyName: String,
    val ypotyName: String,
    val promotedNames: List<String>,
    val relegatedNames: List<String>,
    val prizeMoneyGbp: Long,
    val retiredCount: Int = 0,
    val expiredCount: Int = 0
) {
    fun seasonLabel(): String = "$seasonYear/${(seasonYear + 1) % 100}"
}

data class SeasonRolloverOutcome(
    val ranRollover: Boolean,
    val completedSeasonYear: Int,
    val summaryVi: String
)
