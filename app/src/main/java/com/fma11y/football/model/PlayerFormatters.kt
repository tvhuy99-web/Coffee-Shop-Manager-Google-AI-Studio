package com.fma11y.football.model

import java.util.Locale

object PlayerFormatters {
    private const val SEASON_YEAR = 2026

    fun ageFromBirthYear(birthYear: Int): Int {
        if (birthYear <= 1950 || birthYear > SEASON_YEAR) return 22
        return (SEASON_YEAR - birthYear).coerceIn(15, 50)
    }

    fun formatMoney(amountGbp: Int, currency: CurrencyUnit): String {
        if (amountGbp <= 0) return "Miễn phí"
        val converted = when (currency) {
            CurrencyUnit.GBP -> amountGbp.toDouble()
            CurrencyUnit.EUR -> amountGbp * 1.18
            CurrencyUnit.USD -> amountGbp * 1.28
            CurrencyUnit.VND -> amountGbp * 32000.0
        }
        val symbol = when (currency) {
            CurrencyUnit.GBP -> "£"
            CurrencyUnit.EUR -> "€"
            CurrencyUnit.USD -> "$"
            CurrencyUnit.VND -> "₫"
        }
        return when {
            currency == CurrencyUnit.VND && converted >= 1_000_000_000.0 ->
                String.format(Locale.US, "%.1f tỷ %s", converted / 1_000_000_000.0, symbol)
            currency == CurrencyUnit.VND && converted >= 1_000_000.0 ->
                String.format(Locale.US, "%.0f triệu %s", converted / 1_000_000.0, symbol)
            converted >= 1_000_000.0 ->
                String.format(Locale.US, "%.2f triệu %s", converted / 1_000_000.0, symbol)
            converted >= 1_000.0 ->
                String.format(Locale.US, "%.0f nghìn %s", converted / 1_000.0, symbol)
            else ->
                String.format(Locale.US, "%.0f %s", converted, symbol)
        }
    }

    fun formatWage(weeklyWageGbp: Int, currency: CurrencyUnit, period: WagePeriod): String {
        if (weeklyWageGbp <= 0) return "Chưa có lương"
        val scaled = when (period) {
            WagePeriod.WEEKLY -> weeklyWageGbp
            WagePeriod.MONTHLY -> weeklyWageGbp * 4
            WagePeriod.YEARLY -> weeklyWageGbp * 52
        }
        val suffix = when (period) {
            WagePeriod.WEEKLY -> "/tuần"
            WagePeriod.MONTHLY -> "/tháng"
            WagePeriod.YEARLY -> "/năm"
        }
        return "${formatMoney(scaled, currency)}$suffix"
    }

    fun attrValue(blob: ByteArray, index: Int): Int {
        if (index < 0 || index >= blob.size) return 10
        val v = blob[index].toInt() and 0xFF
        return if (v == 0) 10 else v.coerceIn(1, 20)
    }

    fun formatFoot(attr: ByteArray): String {
        val left = attrValue(attr, 21)
        val right = attrValue(attr, 32)
        return when {
            left >= 16 && right >= 16 -> "Thuận cả hai chân (Trái $left, Phải $right)"
            left > right + 3 -> "Chân trái (Trái $left, Phải $right)"
            right > left + 3 -> "Chân phải (Phải $right, Trái $left)"
            left >= right -> "Ưu tiên chân trái (Trái $left, Phải $right)"
            else -> "Ưu tiên chân phải (Phải $right, Trái $left)"
        }
    }

    val technicalIndices: List<Pair<Int, String>> = listOf(
        11 to "Rê bóng",
        12 to "Dứt điểm",
        28 to "Chuyền bóng",
        37 to "Kỹ thuật",
        8 to "Tạt bóng",
        16 to "Đánh đầu",
        22 to "Sút xa",
        35 to "Tắc bóng",
        23 to "Kèm người",
        14 to "Đá phạt",
        7 to "Phạt góc",
        29 to "Phạt đền",
        38 to "Ném biên"
    )

    val mentalIndices: List<Pair<Int, String>> = listOf(
        3 to "Phán đoán",
        9 to "Quyết định",
        40 to "Sáng tạo",
        24 to "Chạy chỗ không bóng",
        30 to "Chọn vị trí",
        36 to "Đồng đội",
        41 to "Cần cù",
        13 to "Ngẫu hứng",
        5 to "Dũng cảm",
        1 to "Quyết liệt",
        20 to "Tầm ảnh hưởng",
        6 to "Ổn định",
        17 to "Trận cầu lớn",
        39 to "Đa năng"
    )

    val physicalIndices: List<Pair<Int, String>> = listOf(
        0 to "Tăng tốc",
        27 to "Tốc độ",
        2 to "Nhanh nhẹn",
        4 to "Thăng bằng",
        19 to "Bật nhảy",
        33 to "Thể lực",
        34 to "Sức mạnh",
        25 to "Thể chất tự nhiên"
    )

    val goalkeepingIndices: List<Pair<Int, String>> = listOf(
        15 to "Bắt bóng",
        31 to "Phản xạ",
        26 to "Đối mặt 1 vs 1",
        30 to "Chọn vị trí",
        19 to "Bật nhảy",
        2 to "Nhanh nhẹn"
    )

    val personalityIndices: List<Pair<Int, String>> = listOf(
        0 to "Khả năng thích nghi",
        1 to "Tham vọng",
        2 to "Quyết tâm",
        3 to "Trung thành",
        4 to "Chịu áp lực",
        5 to "Tính chuyên nghiệp",
        6 to "Tinh thần thể thao",
        7 to "Kiềm chế nóng nảy"
    )

    fun describePersonalitySummary(pers: ByteArray): String {
        val prof = attrValue(pers, 5)
        val det = attrValue(pers, 2)
        val amb = attrValue(pers, 1)
        val loy = attrValue(pers, 3)
        val temp = attrValue(pers, 7)
        return when {
            prof >= 16 && det >= 16 -> "Mẫu cầu thủ gương mẫu, chuyên nghiệp và quyết tâm cao"
            amb >= 16 && det >= 15 -> "Rất tham vọng và khát khao chiến thắng"
            loy >= 16 -> "Rất trung thành với câu lạc bộ"
            temp <= 7 -> "Dễ nóng nảy khi chịu áp lực trên sân"
            prof >= 14 -> "Chuyên nghiệp và ổn định"
            else -> "Tính cách cân bằng"
        }
    }

    fun formatPositionsBreakdown(pos: ByteArray): String {
        if (pos.size < 12) return "Chưa có dữ liệu vị trí chi tiết."
        val labels = listOf(
            0 to "Thủ môn (TM)",
            1 to "Hậu vệ quét (SW)",
            2 to "Hậu vệ (HV)",
            3 to "Tiền vệ phòng ngự (TV PN)",
            4 to "Tiền vệ trung tâm (TV)",
            5 to "Tiền vệ tấn công (TV TC)",
            6 to "Tiền đạo (TĐ)",
            7 to "Hậu vệ biên công (HV biên)",
            8 to "Cánh phải (P)",
            9 to "Cánh trái (T)",
            10 to "Trung lộ (G)"
        )
        val lines = mutableListOf<String>()
        labels.forEach { (idx, name) ->
            val v = pos[idx].toInt() and 0xFF
            if (v >= 8) {
                val tier = when {
                    v >= 18 -> "Tự nhiên"
                    v >= 15 -> "Thành thạo"
                    v >= 12 -> "Khá"
                    else -> "Có thể đá"
                }
                lines.add("$name: $tier ($v/20)")
            }
        }
        return if (lines.isEmpty()) "Chưa có vị trí nổi bật." else lines.joinToString("\n")
    }

    fun formatScoutRating(ca: Int, pa: Int): String {
        val stars = when {
            ca >= 165 -> "5 sao (Đẳng cấp thế giới)"
            ca >= 145 -> "4.5 sao (Ngôi sao hàng đầu)"
            ca >= 125 -> "4 sao (Trụ cột giải VĐQG)"
            ca >= 105 -> "3.5 sao (Đội hình chính chất lượng)"
            ca >= 85 -> "3 sao (Khá tốt)"
            ca >= 65 -> "2.5 sao (Trung bình)"
            else -> "2 sao (Dự bị / Phát triển)"
        }
        val pot = if (pa > ca + 15) " • Tiềm năng phát triển cao" else ""
        return "$stars$pot"
    }

    fun formatComparisonText(
        p1: PlayerDetail,
        p2: PlayerDetail,
        currency: CurrencyUnit,
        wagePeriod: WagePeriod
    ): String {
        val s1 = p1.summary
        val s2 = p2.summary
        val sb = StringBuilder()
        sb.append("Cầu thủ 1: ${s1.displayName} (${s1.positionLabelVi}, ${ageFromBirthYear(s1.birthYear)} tuổi)\n")
        sb.append("Cầu thủ 2: ${s2.displayName} (${s2.positionLabelVi}, ${ageFromBirthYear(s2.birthYear)} tuổi)\n\n")
        sb.append("Giá trị: ${formatMoney(s1.value, currency)} so với ${formatMoney(s2.value, currency)}\n")
        sb.append("Lương: ${formatWage(s1.wage, currency, wagePeriod)} so với ${formatWage(s2.wage, currency, wagePeriod)}\n\n")
        val compareList = if (s1.positionLabelVi == "TM" && s2.positionLabelVi == "TM") {
            goalkeepingIndices
        } else {
            listOf(
                12 to "Dứt điểm",
                28 to "Chuyền bóng",
                11 to "Rê bóng",
                37 to "Kỹ thuật",
                35 to "Tắc bóng",
                23 to "Kèm người",
                9 to "Quyết định",
                27 to "Tốc độ",
                33 to "Thể lực",
                34 to "Sức mạnh"
            )
        }
        compareList.forEach { (idx, label) ->
            val v1 = attrValue(p1.attributes, idx)
            val v2 = attrValue(p2.attributes, idx)
            val lead = when {
                v1 > v2 -> "(${s1.displayName} hơn +${v1 - v2})"
                v2 > v1 -> "(${s2.displayName} hơn +${v2 - v1})"
                else -> "(Ngang nhau)"
            }
            sb.append("$label: $v1 - $v2 $lead\n")
        }
        return sb.toString().trim()
    }
}
