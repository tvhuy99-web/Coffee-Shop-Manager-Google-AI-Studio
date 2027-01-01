package com.fma11y.football.ui

import android.content.Intent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.LeagueLoadMode
import com.fma11y.football.model.NewGameDraftHolder
import com.fma11y.football.model.SavedCareerSummary
import com.fma11y.football.model.StartRoleMode
import java.util.UUID

class NewGameConfirmActivity : BaseScreenActivity() {
    private lateinit var saveNameInput: EditText

    override fun screenTitle(): String = getString(R.string.ng_step4_title)
    override fun showBackButton(): Boolean = false

    override fun buildContent(container: LinearLayout) {
        val draft = NewGameDraftHolder.draft
        val managerNation = WorldCatalog.nationByCode(draft.nationalityCode)
        val fullName = "${draft.lastName} ${draft.firstName}".trim()

        container.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Huấn luyện viên",
                "Họ tên: $fullName. Quốc tịch: ${managerNation.nameVi}."
            )
        )

        val leaguesText = buildLeaguesText()
        val realPlayersText = if (draft.useRealPlayers) "Bật" else "Tắt"
        val maskingText = if (draft.attributeMasking) "Bật" else "Tắt"
        container.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Thế giới game",
                "Mùa giải: ${draft.season}. Cỡ dữ liệu: ${draft.databaseSize.labelVi}. Cầu thủ thật: $realPlayersText. Ẩn chỉ số: $maskingText. Giải đấu nạp: $leaguesText."
            )
        )

        val roleCardTitle: String
        val roleCardBody: String
        val defaultSaveName: String
        val roleSummary: String

        when (draft.startRoleMode) {
            StartRoleMode.CLUB -> {
                val club = WorldCatalog.clubById(draft.selectedClubId)!!
                val division = WorldCatalog.divisionById(draft.selectedDivisionId)
                val nation = WorldCatalog.nationByCode(draft.selectedNationCode)
                val budget = WorldCatalog.formatBudget(club.transferBudgetGbpMillions, store.loadGameplay().currency)
                roleCardTitle = "Câu lạc bộ dẫn dắt"
                roleCardBody = "${club.name} (${division?.nameVi ?: ""}, ${nation.nameVi}). Ngân sách dự kiến: $budget. Dự đoán truyền thông: ${club.mediaPrediction}. Kỳ vọng ban lãnh đạo: ${club.boardExpectation}."
                defaultSaveName = "${club.name} - ${draft.season}"
                roleSummary = club.name
            }
            StartRoleMode.NATIONAL_TEAM -> {
                val team = WorldCatalog.nationByCode(draft.selectedNationalTeamCode)
                roleCardTitle = "Đội tuyển quốc gia dẫn dắt"
                roleCardBody = "Đội tuyển ${team.nameVi} (${team.regionVi}). Kỳ vọng liên đoàn: ${team.nationalExpectation}."
                defaultSaveName = "ĐT ${team.nameVi} - ${draft.season}"
                roleSummary = "ĐT ${team.nameVi}"
            }
            StartRoleMode.UNEMPLOYED -> {
                val nation = WorldCatalog.nationByCode(draft.selectedNationCode)
                roleCardTitle = "Bắt đầu thất nghiệp"
                roleCardBody = "Chưa dẫn dắt đội bóng nào. Khu vực tìm việc chính: ${nation.nameVi}."
                defaultSaveName = "Thất nghiệp - ${draft.season}"
                roleSummary = "Thất nghiệp (${nation.nameVi})"
            }
        }

        container.addView(TalkBackHelpers.makeInfoCard(this, roleCardTitle, roleCardBody))

        if (draft.saveName.isBlank()) {
            draft.saveName = defaultSaveName
        }

        val saveBinding = TalkBackHelpers.makeInputField(
            this,
            getString(R.string.ng_save_name),
            getString(R.string.ng_save_name_hint),
            draft.saveName
        ) { draft.saveName = it }
        saveNameInput = saveBinding.editText
        container.addView(saveBinding.container)

        container.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                getString(R.string.back),
                R.color.bg_button,
                { finish() },
                getString(R.string.ng_take_control),
                R.color.bg_button_primary,
                { finalizeCareer(fullName, managerNation.nameVi, roleSummary, leaguesText) }
            )
        )
    }

    private fun buildLeaguesText(): String {
        val active = NewGameDraftHolder.draft.loadedLeagues.values.filter { it.mode != LeagueLoadMode.NOT_LOADED }
        if (active.isEmpty()) return "Không có"
        return active.joinToString("; ") { choice ->
            val n = WorldCatalog.nationByCode(choice.nationCode)
            val extra = if (choice.includeExtraDivision && n.extraDivisionName != null) " + ${n.extraDivisionName}" else ""
            "${n.nameVi} (${choice.mode.labelVi}$extra)"
        }
    }

    private fun finalizeCareer(
        managerFullName: String,
        managerNationality: String,
        roleSummary: String,
        leaguesSummary: String
    ) {
        val draft = NewGameDraftHolder.draft
        val cleanSaveName = draft.saveName.trim()
        if (cleanSaveName.isEmpty()) {
            val msg = getString(R.string.ng_error_save_blank)
            saveNameInput.error = msg
            saveNameInput.requestFocus()
            TalkBackHelpers.announce(saveNameInput, msg)
            return
        }

        val career = SavedCareerSummary(
            id = UUID.randomUUID().toString(),
            saveName = cleanSaveName,
            managerFullName = managerFullName,
            managerNationality = managerNationality,
            season = draft.season,
            roleSummary = roleSummary,
            leaguesSummary = leaguesSummary,
            databaseSizeLabel = draft.databaseSize.labelVi,
            useRealPlayers = draft.useRealPlayers,
            attributeMasking = draft.attributeMasking,
            createdAtMillis = System.currentTimeMillis(),
            clubId = if (draft.startRoleMode == StartRoleMode.CLUB) draft.selectedClubId.removePrefix("c_").toIntOrNull() ?: -1 else -1
        )
        CareerStore(this).saveCareer(career)
        Toast.makeText(this, getString(R.string.ng_created_toast), Toast.LENGTH_SHORT).show()

        val mainIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val gameIntent = Intent(this, GameMainActivity::class.java).apply {
            putExtra(GameMainActivity.EXTRA_CAREER_ID, career.id)
        }
        startActivities(arrayOf(mainIntent, gameIntent))
        finish()
    }
}
