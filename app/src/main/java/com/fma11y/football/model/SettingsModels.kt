package com.fma11y.football.model

enum class CommentaryLevel(val key: String, val labelVi: String) {
    FULL("full", "Đầy đủ"),
    KEY_EVENTS("key", "Chỉ tình huống chính"),
    QUICK_RESULT("quick", "Kết quả nhanh");

    companion object {
        fun fromKey(key: String?): CommentaryLevel = entries.firstOrNull { it.key == key } ?: KEY_EVENTS
    }
}

enum class DatabaseSize(val key: String, val labelVi: String) {
    MINIMUM("minimum", "Tối thiểu"),
    NORMAL("normal", "Bình thường"),
    MAXIMUM("maximum", "Tối đa");

    companion object {
        fun fromKey(key: String?): DatabaseSize = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

enum class AutoSaveInterval(val key: String, val labelVi: String) {
    OFF("off", "Tắt"),
    WEEKLY("weekly", "Mỗi tuần"),
    BIWEEKLY("biweekly", "Mỗi 2 tuần"),
    MONTHLY("monthly", "Mỗi tháng");

    companion object {
        fun fromKey(key: String?): AutoSaveInterval = entries.firstOrNull { it.key == key } ?: MONTHLY
    }
}

enum class CurrencyUnit(val key: String, val labelVi: String) {
    GBP("gbp", "Bảng Anh (£)"),
    EUR("eur", "Euro (€)"),
    USD("usd", "Đô la ($)"),
    VND("vnd", "Việt Nam Đồng (₫)");

    companion object {
        fun fromKey(key: String?): CurrencyUnit = entries.firstOrNull { it.key == key } ?: EUR
    }
}

enum class WagePeriod(val key: String, val labelVi: String) {
    WEEKLY("weekly", "Theo tuần"),
    MONTHLY("monthly", "Theo tháng"),
    YEARLY("yearly", "Theo năm");

    companion object {
        fun fromKey(key: String?): WagePeriod = entries.firstOrNull { it.key == key } ?: WEEKLY
    }
}

enum class ProfileReadMode(val key: String, val labelVi: String) {
    COMPACT("compact", "Gọn"),
    FULL("full", "Đầy đủ");

    companion object {
        fun fromKey(key: String?): ProfileReadMode = entries.firstOrNull { it.key == key } ?: COMPACT
    }
}

data class TtsSettings(
    val enginePackage: String = "",
    val languageTag: String = "vi-VN",
    val voiceName: String = "",
    val volumePercent: Int = 100,
    val rateFloat: Float = 1.0f,
    val pitchFloat: Float = 1.0f
)

data class AudioSettings(
    val enabled: Boolean = true,
    val uiEarconsEnabled: Boolean = true,
    val muteInBackground: Boolean = true,
    val effectsVolumePercent: Int = 80,
    val mutedSoundIds: Set<String> = emptySet()
)

data class DataSettings(
    val baseDataUri: String = "",
    val defaultSeason: String = "2026/27",
    val databaseSize: DatabaseSize = DatabaseSize.NORMAL,
    val autoSave: AutoSaveInterval = AutoSaveInterval.MONTHLY,
    val keepThreeBackups: Boolean = true,
    val lastSaveLabel: String = ""
)

data class MatchSettings(
    val commentaryLevel: CommentaryLevel = CommentaryLevel.KEY_EVENTS,
    val waitOnSound: Boolean = true,
    val pauseMinorInjury: Boolean = true,
    val keepScreenOn: Boolean = true,
    val fasterEmptyDays: Boolean = true
)

data class GameplaySettings(
    val currency: CurrencyUnit = CurrencyUnit.EUR,
    val wagePeriod: WagePeriod = WagePeriod.WEEKLY,
    val profileReadMode: ProfileReadMode = ProfileReadMode.COMPACT,
    val attributeMasking: Boolean = true,
    val changingRules: Boolean = true,
    val hideInternationalNews: Boolean = false,
    val hideLinkedTransferNews: Boolean = false,
    val ratingDecimals: Boolean = true,
    val showCleanSheets: Boolean = true,
    val showScoutRating: Boolean = true
)
