package com.fma11y.football.model

enum class ScoutingScope(val code: String, val labelVi: String, val monthlyCostGbp: Long) {
    DOMESTIC("DOMESTIC", "Trong giải & Nội địa", 0L),
    CONTINENTAL("CONTINENTAL", "Châu lục", 18_000L),
    WORLD("WORLD", "Toàn cầu", 55_000L);

    companion object {
        fun fromCode(code: String): ScoutingScope =
            values().firstOrNull { it.code.equals(code, ignoreCase = true) } ?: DOMESTIC
    }
}

enum class ScoutingFocusType(val code: String, val labelVi: String) {
    WONDERKIDS("WONDERKIDS", "Săn thần đồng (15–21 tuổi, PA cao)"),
    FIRST_TEAM("FIRST_TEAM", "Sẵn sàng đá đội 1 (CA cao)"),
    BOSMAN_EXPIRING("BOSMAN_EXPIRING", "Hàng miễn phí / Luật Bosman (HĐ ≤ 6 tháng)"),
    POSITION_NEED("POSITION_NEED", "Tìm theo vị trí còn thiếu");

    companion object {
        fun fromCode(code: String): ScoutingFocusType =
            values().firstOrNull { it.code.equals(code, ignoreCase = true) } ?: FIRST_TEAM
    }
}

data class ScoutReportRecord(
    val personId: Int,
    val knowledgePct: Int = 0,
    val grade: String = "C",
    val caStars: Double = 2.5,
    val paStars: Double = 3.0,
    val estimatedFeeGbp: Long = 0L,
    val pros: List<String> = emptyList(),
    val cons: List<String> = emptyList(),
    val summaryVi: String = "",
    val scoutName: String = "Đội ngũ Tuyển trạch",
    val updatedEpoch: Int = 0,
    val activeTracking: Boolean = false
) {
    fun gradeRank(): Int = when (grade) {
        "A+" -> 6
        "A" -> 5
        "B" -> 4
        "C" -> 3
        "D" -> 2
        else -> 1
    }

    fun knowledgeLabelVi(): String = when {
        knowledgePct >= 100 -> "Đầy đủ (100%)"
        knowledgePct >= 70 -> "Chi tiết ($knowledgePct%)"
        knowledgePct >= 35 -> "Sơ bộ ($knowledgePct%)"
        knowledgePct > 0 -> "Đang thu thập ($knowledgePct%)"
        else -> "Chưa trinh sát (0%)"
    }
}

data class ScoutingAssignment(
    val id: Int,
    val nameVi: String,
    val scoutName: String,
    val positionFilter: String,
    val minAge: Int,
    val maxAge: Int,
    val maxFeeGbp: Long,
    val scope: ScoutingScope,
    val focusType: ScoutingFocusType,
    val active: Boolean = true,
    val lastRunEpoch: Int = 0,
    val foundCount: Int = 0
)

data class NextOppositionReport(
    val opponentClubId: Int,
    val opponentName: String,
    val matchDateLabelVi: String,
    val round: Int,
    val isHome: Boolean,
    val formationVi: String,
    val styleVi: String,
    val managerName: String,
    val rankLabelVi: String,
    val formVi: String,
    val keyPlayers: List<String>,
    val weaknesses: List<String>,
    val tacticalAdviceVi: String
)
