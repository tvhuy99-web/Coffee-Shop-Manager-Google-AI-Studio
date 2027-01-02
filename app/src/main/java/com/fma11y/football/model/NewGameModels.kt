package com.fma11y.football.model

import com.fma11y.football.data.WorldCatalog

enum class LeagueLoadMode(val key: String, val labelVi: String) {
    NOT_LOADED("none", "Không nạp"),
    SELECTED("selected", "Chạy chính"),
    BACKGROUND("background", "Chạy nền");

    companion object {
        fun fromKey(key: String?): LeagueLoadMode = entries.firstOrNull { it.key == key } ?: NOT_LOADED
    }
}

enum class StartRoleMode(val key: String, val labelVi: String) {
    CLUB("club", "Dẫn dắt câu lạc bộ"),
    NATIONAL_TEAM("national", "Dẫn dắt đội tuyển quốc gia"),
    UNEMPLOYED("unemployed", "Bắt đầu thất nghiệp");

    companion object {
        fun fromKey(key: String?): StartRoleMode = entries.firstOrNull { it.key == key } ?: CLUB
    }
}

data class NationInfo(
    val code: String,
    val nameVi: String,
    val regionVi: String,
    val isMajor: Boolean,
    val playable: Boolean,
    val extraDivisionName: String?,
    val nationalExpectation: String
)

data class DivisionInfo(
    val id: String,
    val nationCode: String,
    val nameVi: String,
    val tier: Int,
    val isExtraDivision: Boolean = false
)

data class ClubInfo(
    val id: String,
    val divisionId: String,
    val name: String,
    val transferBudgetGbpMillions: Double,
    val mediaPrediction: String,
    val boardExpectation: String
)

data class LoadedLeagueChoice(
    val nationCode: String,
    val mode: LeagueLoadMode,
    val includeExtraDivision: Boolean = false
)

data class SavedCareerSummary(
    val id: String,
    val saveName: String,
    val managerFullName: String,
    val managerNationality: String,
    val season: String,
    val roleSummary: String,
    val leaguesSummary: String,
    val attributeMasking: Boolean,
    val createdAtMillis: Long,
    val clubId: Int = -1,
    val nationalTeamCode: String = "",
    val loadedLeagues: List<LoadedLeagueChoice> = emptyList()
) {
    fun activeLeagueChoices(): List<LoadedLeagueChoice> =
        loadedLeagues.filter { it.mode != LeagueLoadMode.NOT_LOADED }

    fun activeNationCodes(fallbackDivisionId: String = ""): Set<String> {
        val out = linkedSetOf<String>()
        activeLeagueChoices().forEach { if (it.nationCode.isNotBlank()) out.add(it.nationCode) }
        if (fallbackDivisionId.isNotBlank()) {
            WorldCatalog.divisionById(fallbackDivisionId)?.nationCode?.let { if (it.isNotBlank()) out.add(it) }
        }
        return out
    }

    fun activeDivisions(fallbackDivisionId: String = ""): List<DivisionInfo> {
        val out = LinkedHashMap<String, DivisionInfo>()
        for (choice in activeLeagueChoices()) {
            WorldCatalog.divisionsForNation(choice.nationCode, includeExtra = choice.includeExtraDivision)
                .forEach { d -> out[d.id] = d }
        }
        if (fallbackDivisionId.isNotBlank() && !out.containsKey(fallbackDivisionId)) {
            WorldCatalog.divisionById(fallbackDivisionId)?.let { out[it.id] = it }
        }
        return out.values.toList()
    }
}

data class NewGameDraft(
    var firstName: String = "",
    var lastName: String = "",
    var nationalityCode: String = "VIE",
    var season: String = "2026/27",
    var attributeMasking: Boolean = true,
    val loadedLeagues: MutableMap<String, LoadedLeagueChoice> = linkedMapOf(),
    var startRoleMode: StartRoleMode = StartRoleMode.CLUB,
    var selectedNationCode: String = "ENG",
    var selectedDivisionId: String = "",
    var selectedClubId: String = "",
    var selectedNationalTeamCode: String = "VIE",
    var saveName: String = "",
    var lastAutoSaveName: String = ""
)

object NewGameDraftHolder {
    var draft: NewGameDraft = NewGameDraft()

    fun reset(dataSettings: DataSettings, gameplaySettings: GameplaySettings) {
        val defaultNation = if (WorldCatalog.playableNations.any { it.code == "ENG" }) {
            "ENG"
        } else {
            WorldCatalog.playableNations.firstOrNull()?.code ?: "VIE"
        }
        val firstDiv = WorldCatalog.divisionsForNation(defaultNation, false).firstOrNull()
        val firstClub = firstDiv?.let { WorldCatalog.clubsForDivision(it.id).firstOrNull() }
        val defaultNat = if (WorldCatalog.nations.any { it.code == "VIE" }) "VIE" else (WorldCatalog.nations.firstOrNull()?.code ?: "ENG")

        draft = NewGameDraft(
            nationalityCode = defaultNat,
            season = dataSettings.defaultSeason.ifBlank { "2026/27" },
            attributeMasking = gameplaySettings.attributeMasking,
            loadedLeagues = linkedMapOf(
                defaultNation to LoadedLeagueChoice(defaultNation, LeagueLoadMode.SELECTED, false)
            ),
            selectedNationCode = defaultNation,
            selectedDivisionId = firstDiv?.id ?: "",
            selectedClubId = firstClub?.id ?: "",
            selectedNationalTeamCode = defaultNat
        )
    }

    fun ensurePrimarySelected(nationCode: String) {
        val current = draft.loadedLeagues[nationCode]
        if (current == null || current.mode != LeagueLoadMode.SELECTED) {
            draft.loadedLeagues[nationCode] = LoadedLeagueChoice(
                nationCode = nationCode,
                mode = LeagueLoadMode.SELECTED,
                includeExtraDivision = current?.includeExtraDivision ?: false
            )
        }
    }
}
