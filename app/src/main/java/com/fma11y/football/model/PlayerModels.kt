package com.fma11y.football.model

data class PlayerSummary(
    val id: Int,
    val displayName: String,
    val birthYear: Int,
    val nationId: Int,
    val clubId: Int,
    val squadNumber: Int,
    val ca: Int,
    val pa: Int,
    val wage: Int,
    val value: Int,
    val positionLabelVi: String
)

data class StaffSummary(
    val id: Int,
    val displayName: String,
    val birthYear: Int,
    val nationId: Int,
    val clubId: Int,
    val jobVi: String,
    val ca: Int,
    val wage: Int
)

data class PlayerDetail(
    val summary: PlayerSummary,
    val positions: ByteArray,
    val attributes: ByteArray,
    val personality: ByteArray
)

data class PlayerDbStats(
    val totalPeople: Int,
    val totalPlayers: Int,
    val totalStaff: Int
)

object PositionFormatter {
    fun formatPosition(pos: ByteArray?): String {
        if (pos == null || pos.size < 12) return "Chưa rõ"
        fun v(i: Int): Int = pos[i].toInt() and 0xFF
        if (v(0) >= 15) return "TM"

        val roles = mutableListOf<String>()
        if (v(1) >= 15) roles.add("SW")
        if (v(2) >= 15) roles.add("HV")
        if (v(3) >= 15) roles.add("TV PN")
        if (v(4) >= 15) roles.add("TV")
        if (v(5) >= 15) roles.add("TV TC")
        if (v(6) >= 15) roles.add("TĐ")
        if (v(7) >= 15 && roles.isEmpty()) roles.add("HV biên")

        if (roles.isEmpty()) {
            val bestIdx = (0..7).maxByOrNull { v(it) } ?: 4
            roles.add(
                when (bestIdx) {
                    0 -> "TM"
                    1 -> "SW"
                    2 -> "HV"
                    3 -> "TV PN"
                    4 -> "TV"
                    5 -> "TV TC"
                    6 -> "TĐ"
                    else -> "HV biên"
                }
            )
        }

        val sides = buildString {
            if (v(9) >= 15) append("T")
            if (v(8) >= 15) append("P")
            if (v(10) >= 15) append("G")
        }
        val base = roles.take(2).joinToString("/")
        return if (sides.isNotEmpty() && base != "TM") "$base ($sides)" else base
    }

    fun formatJobVi(job: String): String {
        return when (job) {
            "manager" -> "Huấn luyện viên trưởng"
            "assistant_manager" -> "Trợ lý huấn luyện viên"
            "coach" -> "Huấn luyện viên"
            "scout" -> "Tuyển trạch viên"
            "physio" -> "Bác sĩ vật lý trị liệu"
            "chairman" -> "Chủ tịch"
            "director_of_football" -> "Giám đốc bóng đá"
            "reserve_team_manager" -> "HLV đội dự bị"
            "player_manager" -> "Cầu thủ kiêm HLV"
            "player_coach" -> "Cầu thủ kiêm trợ lý"
            "player" -> "Cầu thủ"
            else -> "Nhân sự"
        }
    }
}
