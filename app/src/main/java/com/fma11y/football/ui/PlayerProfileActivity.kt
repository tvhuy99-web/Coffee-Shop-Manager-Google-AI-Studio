package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.PlayerDetail
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.ProfileReadMode

class PlayerProfileActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_PLAYER_ID = "extra_player_id"
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_USER_CLUB_ID = "extra_user_club_id"
    }

    private lateinit var settingsStore: SettingsStore
    private lateinit var playerState: PlayerStateStore
    private lateinit var headingView: TextView
    private lateinit var moreOptionsButton: Button
    private lateinit var contentContainer: LinearLayout

    private val tabButtons = mutableListOf<Button>()
    private val tabTitles = listOf("Thông số", "Phong độ", "Cá nhân", "Hợp đồng", "Lịch sử")
    private var activeTabIndex = 0
    private var forceFullAttributes = false

    private var playerId: Int = -1
    private var careerId: String = ""
    private var userClubId: Int = -1
    private var detail: PlayerDetail? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        settingsStore = SettingsStore(this)
        playerId = intent.getIntExtra(EXTRA_PLAYER_ID, -1)
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        userClubId = intent.getIntExtra(EXTRA_USER_CLUB_ID, -1)
        playerState = PlayerStateStore(this, careerId)
        detail = PlayerDatabase.getPlayerDetail(this, playerId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@PlayerProfileActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        headingView = TalkBackHelpers.makeHeading(this, resolveHeaderTitle())
        root.addView(headingView)

        moreOptionsButton = TalkBackHelpers.makeActionButton(
            this,
            getString(R.string.player_more_options),
            R.color.bg_button_primary
        ) {
            showMoreOptionsMenu()
        }
        root.addView(moreOptionsButton)

        root.addView(buildTabBar())

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                finish()
            }
        )

        setContentView(root)
        selectTab(0, announceSwitch = false)
    }

    private fun isOwnPlayer(): Boolean {
        val d = detail ?: return false
        return userClubId > 0 && d.summary.clubId == userClubId && !playerState.isReleased(d.summary.id)
    }

    private fun resolveHeaderTitle(): String {
        val d = detail ?: return "Hồ sơ cầu thủ"
        val nick = playerState.getNickname(d.summary.id)
        val name = if (nick.isNotBlank()) "$nick (${d.summary.displayName})" else d.summary.displayName
        return "$name • ${d.summary.positionLabelVi}"
    }

    private fun buildTabBar(): HorizontalScrollView {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@PlayerProfileActivity, R.color.bg_surface))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        tabButtons.clear()
        tabTitles.forEachIndexed { idx, label ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                gravity = Gravity.CENTER
                textSize = 14f
                minHeight = TalkBackHelpers.dp(this@PlayerProfileActivity, 48)
                val px = TalkBackHelpers.dp(this@PlayerProfileActivity, 14)
                setPadding(px, 8, px, 8)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(4, 4, 4, 4) }
                setOnClickListener { selectTab(idx, announceSwitch = true) }
            }
            tabButtons.add(btn)
            row.addView(btn)
        }
        hsv.addView(row)
        return hsv
    }

    private fun selectTab(index: Int, announceSwitch: Boolean) {
        activeTabIndex = index.coerceIn(0, tabTitles.lastIndex)
        tabButtons.forEachIndexed { idx, btn ->
            val selected = idx == activeTabIndex
            btn.isSelected = selected
            btn.setBackgroundColor(
                ContextCompat.getColor(
                    this,
                    if (selected) R.color.bg_button_primary else R.color.bg_button
                )
            )
            btn.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            ViewCompat.setStateDescription(btn, if (selected) "Đang chọn" else "Chưa chọn")
            btn.contentDescription = "Tab ${tabTitles[idx]}"
        }
        renderCurrentTab()
        if (announceSwitch) {
            TalkBackHelpers.announce(contentContainer, "Đang xem tab ${tabTitles[activeTabIndex]}")
        }
    }

    private fun renderCurrentTab() {
        headingView.text = resolveHeaderTitle()
        contentContainer.removeAllViews()
        val d = detail
        if (d == null) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Không tìm thấy", "Không tải được dữ liệu cầu thủ."))
            return
        }
        when (activeTabIndex) {
            0 -> renderAttributesTab(d)
            1 -> renderFormAndPositionsTab(d)
            2 -> renderPersonalTab(d)
            3 -> renderContractAndTransferTab(d)
            4 -> renderHistoryTab(d)
        }
    }

    private fun renderAttributesTab(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val age = PlayerFormatters.ageFromBirthYear(s.birthYear)
        val clubLabel = if (playerState.isReleased(s.id)) "Cầu thủ tự do" else WorldCatalog.clubNameByIntId(s.clubId)
        val squadNum = if (s.squadNumber > 0) "Số áo: ${s.squadNumber}\n" else ""
        val valueStr = PlayerFormatters.formatMoney(s.value, gp.currency)
        val wageStr = PlayerFormatters.formatWage(s.wage, gp.currency, gp.wagePeriod)
        val footStr = PlayerFormatters.formatFoot(d.attributes)
        val scoutLine = if (gp.showScoutRating) "\nĐánh giá tuyển trạch: ${PlayerFormatters.formatScoutRating(s.ca, s.pa)}" else ""

        val overviewBody = buildString {
            append("Câu lạc bộ: $clubLabel\n")
            append("Vị trí: ${s.positionLabelVi} • Tuổi: $age\n")
            append(squadNum)
            append("Chân thuận: $footStr\n")
            append("Thể lực: 98% • Tinh thần: Tốt\n")
            append("Giá trị: $valueStr • Lương: $wageStr")
            append(scoutLine)
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Thông tin tổng quan", overviewBody))

        val masked = gp.attributeMasking && !isOwnPlayer() && !playerState.isScouted(s.id)
        if (masked) {
            contentContainer.addView(
                TalkBackHelpers.makeInfoCard(
                    this,
                    "Chỉ số đang ẩn",
                    "Cầu thủ này chưa được tuyển trạch. Hãy chọn Cử tuyển trạch viên theo dõi trong Tùy chọn khác để mở toàn bộ 42 chỉ số."
                )
            )
            return
        }

        val showFull = forceFullAttributes || gp.profileReadMode == ProfileReadMode.FULL
        val isGk = s.positionLabelVi == "TM"

        if (!showFull) {
            val pool = if (isGk) {
                PlayerFormatters.goalkeepingIndices + PlayerFormatters.physicalIndices
            } else {
                PlayerFormatters.technicalIndices + PlayerFormatters.mentalIndices + PlayerFormatters.physicalIndices
            }
            val topAttrs = pool.distinctBy { it.first }
                .sortedByDescending { PlayerFormatters.attrValue(d.attributes, it.first) }
                .take(8)
                .joinToString("\n") { (idx, label) -> "$label: ${PlayerFormatters.attrValue(d.attributes, idx)}/20" }
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Chỉ số nổi bật (Chế độ gọn)", topAttrs))
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, "Xem đầy đủ 42 chỉ số", R.color.bg_surface) {
                    forceFullAttributes = true
                    renderCurrentTab()
                    TalkBackHelpers.announce(contentContainer, "Đã mở đầy đủ 42 chỉ số")
                }
            )
            return
        }

        if (isGk) {
            contentContainer.addView(buildAttrGroupCard("Chỉ số Thủ môn", PlayerFormatters.goalkeepingIndices, d.attributes))
        }
        contentContainer.addView(buildAttrGroupCard("Kỹ thuật", PlayerFormatters.technicalIndices, d.attributes))
        contentContainer.addView(buildAttrGroupCard("Tinh thần", PlayerFormatters.mentalIndices, d.attributes))
        contentContainer.addView(buildAttrGroupCard("Thể chất", PlayerFormatters.physicalIndices, d.attributes))
        if (!isGk) {
            contentContainer.addView(buildAttrGroupCard("Thủ môn", PlayerFormatters.goalkeepingIndices, d.attributes))
        }
        if (gp.profileReadMode == ProfileReadMode.COMPACT) {
            contentContainer.addView(
                TalkBackHelpers.makeActionButton(this, "Thu gọn chỉ số", R.color.bg_surface) {
                    forceFullAttributes = false
                    renderCurrentTab()
                    TalkBackHelpers.announce(contentContainer, "Đã thu gọn về chế độ đọc gọn")
                }
            )
        }
    }

    private fun buildAttrGroupCard(title: String, items: List<Pair<Int, String>>, blob: ByteArray): View {
        val body = items.joinToString("\n") { (idx, label) ->
            "$label: ${PlayerFormatters.attrValue(blob, idx)}/20"
        }
        return TalkBackHelpers.makeInfoCard(this, title, body)
    }

    private fun renderFormAndPositionsTab(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        val ratingStr = if (gp.ratingDecimals) "0.0" else "0"
        val gkExtra = if (d.summary.positionLabelVi == "TM" && gp.showCleanSheets) "\nSố trận giữ sạch lưới: 0" else ""
        val statsBody = "Số trận đã đấu: 0\nBàn thắng: 0 • Kiến tạo: 0\nĐiểm trung bình mùa này: $ratingStr\nThẻ vàng: 0 • Thẻ đỏ: 0 • Cầu thủ xuất sắc nhất trận: 0$gkExtra"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Thống kê mùa giải 2026/27", statsBody))
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Mức độ thành thạo các vị trí",
                PlayerFormatters.formatPositionsBreakdown(d.positions)
            )
        )
    }

    private fun renderPersonalTab(d: PlayerDetail) {
        val leaveStatus = if (playerState.isOnLeave(d.summary.id)) {
            "Đang nghỉ phép 2 tuần theo quyết định của huấn luyện viên."
        } else {
            "Không có chấn thương hay án treo giò nào."
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Chấn thương và treo giò", leaveStatus))

        val persSummary = PlayerFormatters.describePersonalitySummary(d.personality)
        val persDetails = PlayerFormatters.personalityIndices.joinToString("\n") { (idx, label) ->
            "$label: ${PlayerFormatters.attrValue(d.personality, idx)}/20"
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tính cách cầu thủ", "$persSummary\n\n$persDetails"))

        val disc = playerState.getDisciplineLog(d.summary.id)
        if (disc.isNotBlank()) {
            contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Lịch sử kỷ luật", disc))
        }

        val note = playerState.getNote(d.summary.id)
        contentContainer.addView(
            TalkBackHelpers.makeInfoCard(
                this,
                "Ghi chú huấn luyện viên",
                note.ifBlank { "Chưa có ghi chú. Bạn có thể thêm trong mục Tùy chọn khác." }
            )
        )
    }

    private fun renderContractAndTransferTab(d: PlayerDetail) {
        val gp = settingsStore.loadGameplay()
        val s = d.summary
        val isFree = playerState.isReleased(s.id) || s.clubId <= 0
        val contractBody = if (isFree) {
            "Đang là cầu thủ tự do, chưa ký hợp đồng với câu lạc bộ nào."
        } else {
            val squadTeam = if (isOwnPlayer() && playerState.isInReserves(s.id)) "Đội dự bị" else "Đội hình chính"
            val wageStr = PlayerFormatters.formatWage(s.wage, gp.currency, gp.wagePeriod)
            val role = playerState.getSquadStatus(s.id)
            "Câu lạc bộ: ${WorldCatalog.clubNameByIntId(s.clubId)}\nĐội trực thuộc: $squadTeam\nMức lương: $wageStr\nVai trò trong đội: $role\nThời hạn: Đến hết mùa 2027/28 (Hợp đồng bảo vệ)"
        }
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Chi tiết hợp đồng", contractBody))

        val valueStr = PlayerFormatters.formatMoney(s.value, gp.currency)
        val trfStatus = playerState.getTransferStatus(s.id)
        val askPrice = playerState.getAskingPriceGbp(s.id)
        val askStr = if (askPrice > 0) PlayerFormatters.formatMoney(askPrice, gp.currency) else "Tự động theo định giá"
        val activeOffer = playerState.getActiveOfferLabel(s.id)
        val offerLine = if (activeOffer.isNotBlank()) "\nĐề nghị hiện tại: $activeOffer" else ""

        val transferBody = "Giá trị hiện tại: $valueStr\nTrạng thái chuyển nhượng: $trfStatus\nGiá yêu cầu: $askStr$offerLine"
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Tình trạng chuyển nhượng", transferBody))
    }

    private fun renderHistoryTab(d: PlayerDetail) {
        val s = d.summary
        val clubName = if (playerState.isReleased(s.id)) "Tự do" else WorldCatalog.clubNameByIntId(s.clubId)
        val body = "Mùa 2026/27 • $clubName • 0 trận • 0 bàn • Điểm TB: 0.0\n\nLịch sử thi đấu các mùa tiếp theo và danh hiệu sẽ tự động ghi nhận khi bạn tiến hành sự nghiệp."
        contentContainer.addView(TalkBackHelpers.makeInfoCard(this, "Lịch sử sự nghiệp", body))
    }

    private fun showMoreOptionsMenu() {
        val d = detail ?: return
        val s = d.summary
        val own = isOwnPlayer()
        val isFree = playerState.isReleased(s.id) || s.clubId <= 0
        val actions = mutableListOf<Pair<String, () -> Unit>>()

        if (own) {
            val inRes = playerState.isInReserves(s.id)
            actions.add(
                (if (inRes) "Đẩy lên đội chính" else "Đưa xuống đội dự bị") to {
                    playerState.setInReserves(s.id, !inRes)
                    renderCurrentTab()
                    announceAction(if (inRes) "Đã đẩy ${s.displayName} lên đội chính." else "Đã đưa ${s.displayName} xuống đội dự bị.")
                }
            )
            actions.add("Đặt trạng thái chuyển nhượng / cho mượn" to { showTransferStatusDialog(d) })
            actions.add("Đặt vai trò trong đội" to { showSquadStatusDialog(d) })
            actions.add("Đề nghị hợp đồng mới" to {
                playerState.setActiveOfferLabel(s.id, "Đang đàm phán gia hạn hợp đồng mới")
                renderCurrentTab()
                announceAction("Đã gửi đề nghị gia hạn hợp đồng mới cho ${s.displayName}.")
            })
            actions.add("Chào bán / chào mượn cho CLB khác" to { showOfferToClubsDialog(d) })
            actions.add("Nói chuyện với cầu thủ" to { showTalkToPlayerDialog(d) })
            actions.add("Kỷ luật cầu thủ" to { showDisciplineDialog(d) })
            val onLeave = playerState.isOnLeave(s.id)
            actions.add(
                (if (onLeave) "Gọi trở lại từ kỳ nghỉ phép" else "Cho nghỉ phép 2 tuần") to {
                    playerState.setOnLeave(s.id, !onLeave)
                    renderCurrentTab()
                    announceAction(if (onLeave) "Đã gọi ${s.displayName} trở lại tập luyện." else "Đã cho ${s.displayName} nghỉ phép 2 tuần.")
                }
            )
            actions.add("Yêu cầu báo cáo y tế / Phục hồi" to {
                announceAction("Bác sĩ báo cáo: ${s.displayName} hiện có thể lực tốt, không có dấu hiệu chấn thương.")
            })
            actions.add("Yêu cầu báo cáo trợ lý HLV" to {
                announceAction("Trợ lý HLV đánh giá ${s.displayName}: ${PlayerFormatters.formatScoutRating(s.ca, s.pa)}.")
            })
            actions.add("Thỏa thuận chấm dứt hợp đồng / Thanh lý tự do" to { confirmReleasePlayer(d) })
            actions.add("Đặt / sửa biệt danh" to { showTextInputDialog("Biệt danh cầu thủ", playerState.getNickname(s.id)) {
                playerState.setNickname(s.id, it)
                renderCurrentTab()
                announceAction("Đã cập nhật biệt danh cho ${s.displayName}.")
            } })
        } else {
            if (isFree) {
                actions.add("Đề nghị ký hợp đồng tự do" to {
                    playerState.setActiveOfferLabel(s.id, "Đã gửi đề nghị ký hợp đồng tự do")
                    renderCurrentTab()
                    announceAction("Đã gửi đề nghị ký hợp đồng tự do tới ${s.displayName}.")
                })
                actions.add("Mời thử việc (1 đến 4 tuần)" to { showTrialDialog(d) })
            } else {
                actions.add("Đề nghị mua" to { showTransferBidDialog(d, isLoan = false) })
                actions.add("Đề nghị mượn" to { showTransferBidDialog(d, isLoan = true) })
                actions.add("Hỏi giá chuyển nhượng" to {
                    val gp = settingsStore.loadGameplay()
                    val est = PlayerFormatters.formatMoney((s.value * 1.25).toInt().coerceAtLeast(10000), gp.currency)
                    playerState.setActiveOfferLabel(s.id, "Đã gửi thư hỏi giá (ước tính $est)")
                    renderCurrentTab()
                    announceAction("Đã gửi thư hỏi giá ${s.displayName}. Mức giá tham khảo khoảng $est.")
                })
            }
            if (playerState.getActiveOfferLabel(s.id).isNotBlank()) {
                actions.add("Rút đề nghị đang gửi" to {
                    playerState.setActiveOfferLabel(s.id, "")
                    renderCurrentTab()
                    announceAction("Đã rút đề nghị chuyển nhượng dành cho ${s.displayName}.")
                })
            }
            if (!playerState.isScouted(s.id)) {
                actions.add("Cử tuyển trạch viên theo dõi" to {
                    playerState.markScouted(s.id)
                    renderCurrentTab()
                    announceAction("Tuyển trạch viên đã hoàn tất báo cáo cho ${s.displayName}. Toàn bộ chỉ số đã được mở.")
                })
            }
            val shortlisted = playerState.isShortlisted(s.id)
            actions.add(
                (if (shortlisted) "Xóa khỏi danh sách theo dõi" else "Thêm vào danh sách theo dõi") to {
                    playerState.setShortlisted(s.id, !shortlisted)
                    announceAction(if (shortlisted) "Đã xóa ${s.displayName} khỏi danh sách theo dõi." else "Đã thêm ${s.displayName} vào danh sách theo dõi.")
                }
            )
        }

        actions.add("Tạo / sửa ghi chú HLV" to { showTextInputDialog("Ghi chú huấn luyện viên", playerState.getNote(s.id)) {
            playerState.setNote(s.id, it)
            renderCurrentTab()
            announceAction("Đã lưu ghi chú cho ${s.displayName}.")
        } })
        actions.add("Đặt làm cầu thủ so sánh 1" to {
            playerState.setCompareSlot1(s.id)
            announceAction("Đã chọn ${s.displayName} làm cầu thủ so sánh số 1.")
        })
        actions.add("Đặt làm cầu thủ so sánh 2" to {
            playerState.setCompareSlot2(s.id)
            announceAction("Đã chọn ${s.displayName} làm cầu thủ so sánh số 2.")
        })
        if (playerState.getCompareSlot1() > 0 && playerState.getCompareSlot2() > 0) {
            actions.add("So sánh hai cầu thủ đã chọn" to { showComparisonDialog() })
        }
        actions.add("Tìm cầu thủ tương tự" to {
            val intent = Intent(this, SquadListActivity::class.java).apply {
                putExtra(SquadListActivity.EXTRA_MODE, SquadListActivity.MODE_SIMILAR)
                putExtra(SquadListActivity.EXTRA_CAREER_ID, careerId)
                putExtra(SquadListActivity.EXTRA_CLUB_ID, userClubId)
                putExtra(SquadListActivity.EXTRA_SIMILAR_TO_ID, s.id)
            }
            startActivity(intent)
        })

        val labels = actions.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.player_more_options))
            .setItems(labels) { _, which -> actions[which].second.invoke() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTransferStatusDialog(d: PlayerDetail) {
        val options = arrayOf("Không rao bán", "Đang rao bán", "Cho mượn", "Yêu cầu chuyển nhượng")
        val current = options.indexOf(playerState.getTransferStatus(d.summary.id)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Trạng thái chuyển nhượng")
            .setSingleChoiceItems(options, current) { dialog, which ->
                playerState.setTransferStatus(d.summary.id, options[which])
                renderCurrentTab()
                announceAction("Đã đổi trạng thái chuyển nhượng thành ${options[which]}.")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showSquadStatusDialog(d: PlayerDetail) {
        val options = arrayOf(
            "Trụ cột không thể thay thế",
            "Đội một quan trọng",
            "Xoay tua đội hình",
            "Dự bị cho đội một",
            "Tài năng trẻ cần phát triển",
            "Không còn trong kế hoạch"
        )
        val current = options.indexOf(playerState.getSquadStatus(d.summary.id)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Vai trò trong đội")
            .setSingleChoiceItems(options, current) { dialog, which ->
                playerState.setSquadStatus(d.summary.id, options[which])
                renderCurrentTab()
                announceAction("Đã đặt vai trò của ${d.summary.displayName}: ${options[which]}.")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showOfferToClubsDialog(d: PlayerDetail) {
        val options = arrayOf("Chào bán cho các CLB khác", "Chào cho mượn tới các CLB khác")
        AlertDialog.Builder(this)
            .setTitle("Chào cầu thủ cho CLB khác")
            .setItems(options) { _, which ->
                val status = if (which == 0) "Đang rao bán" else "Cho mượn"
                playerState.setTransferStatus(d.summary.id, status)
                playerState.setActiveOfferLabel(d.summary.id, options[which])
                renderCurrentTab()
                announceAction("Đã ${options[which].lowercase()} cho ${d.summary.displayName}.")
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTalkToPlayerDialog(d: PlayerDetail) {
        val topics = arrayOf(
            "Khen ngợi phong độ tập luyện",
            "Động viên tinh thần thi đấu",
            "Yêu cầu cải thiện phong độ gần đây"
        )
        AlertDialog.Builder(this)
            .setTitle("Nói chuyện với ${d.summary.displayName}")
            .setItems(topics) { _, which ->
                val reply = when (which) {
                    0 -> "${d.summary.displayName} rất vui khi được khen ngợi và hứa tiếp tục cố gắng."
                    1 -> "${d.summary.displayName} cảm thấy tự tin hơn trước trận đấu sắp tới."
                    else -> "${d.summary.displayName} ghi nhận góp ý và cam kết tập luyện chăm chỉ hơn."
                }
                announceAction(reply)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showDisciplineDialog(d: PlayerDetail) {
        val punishments = arrayOf("Cảnh cáo chính thức", "Phạt 1 tuần lương", "Phạt 2 tuần lương")
        val reasons = arrayOf("Hành vi thiếu chuyên nghiệp", "Nhận thẻ đỏ trận trước", "Hành vi bạo lực", "Phong độ kém")
        AlertDialog.Builder(this)
            .setTitle("Chọn hình thức kỷ luật")
            .setItems(punishments) { _, pIdx ->
                AlertDialog.Builder(this)
                    .setTitle("Chọn lý do kỷ luật")
                    .setItems(reasons) { _, rIdx ->
                        val record = "${punishments[pIdx]} — Lý do: ${reasons[rIdx]}"
                        playerState.setDisciplineLog(d.summary.id, record)
                        renderCurrentTab()
                        announceAction("Đã áp dụng kỷ luật với ${d.summary.displayName}: $record.")
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun confirmReleasePlayer(d: PlayerDetail) {
        AlertDialog.Builder(this)
            .setTitle("Thanh lý hợp đồng")
            .setMessage("Bạn có chắc muốn chấm dứt hợp đồng và để ${d.summary.displayName} rời đội theo dạng tự do không?")
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                playerState.markReleased(d.summary.id)
                renderCurrentTab()
                announceAction("${d.summary.displayName} đã chấm dứt hợp đồng và trở thành cầu thủ tự do.")
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTransferBidDialog(d: PlayerDetail, isLoan: Boolean) {
        val gp = settingsStore.loadGameplay()
        if (isLoan) {
            val terms = arrayOf("Mượn 3 tháng", "Mượn nửa mùa giải", "Mượn hết mùa giải")
            AlertDialog.Builder(this)
                .setTitle("Đề nghị mượn ${d.summary.displayName}")
                .setItems(terms) { _, which ->
                    playerState.setActiveOfferLabel(d.summary.id, "Đề nghị ${terms[which]}")
                    renderCurrentTab()
                    announceAction("Đã gửi đề nghị ${terms[which].lowercase()} cho ${d.summary.displayName}.")
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
            return
        }
        val base = d.summary.value.coerceAtLeast(50000)
        val offers = listOf(base, (base * 1.2).toInt(), (base * 1.5).toInt())
        val labels = offers.map { "Trả giá ${PlayerFormatters.formatMoney(it, gp.currency)}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Đề nghị mua ${d.summary.displayName}")
            .setItems(labels) { _, which ->
                playerState.setActiveOfferLabel(d.summary.id, labels[which])
                renderCurrentTab()
                announceAction("Đã gửi đề nghị mua ${d.summary.displayName}: ${labels[which]}.")
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTrialDialog(d: PlayerDetail) {
        val options = arrayOf("Thử việc 1 tuần", "Thử việc 2 tuần", "Thử việc 4 tuần")
        AlertDialog.Builder(this)
            .setTitle("Mời thử việc")
            .setItems(options) { _, which ->
                playerState.setActiveOfferLabel(d.summary.id, "Lời mời ${options[which].lowercase()}")
                renderCurrentTab()
                announceAction("Đã gửi lời mời ${options[which].lowercase()} tới ${d.summary.displayName}.")
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showTextInputDialog(title: String, initial: String, onSave: (String) -> Unit) {
        val edit = EditText(this).apply {
            setText(initial)
            setSelection(initial.length)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(edit)
            .setPositiveButton(getString(R.string.save)) { _, _ -> onSave(edit.text.toString()) }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showComparisonDialog() {
        val id1 = playerState.getCompareSlot1()
        val id2 = playerState.getCompareSlot2()
        val p1 = PlayerDatabase.getPlayerDetail(this, id1)
        val p2 = PlayerDatabase.getPlayerDetail(this, id2)
        if (p1 == null || p2 == null) {
            announceAction("Cần chọn đủ 2 cầu thủ để so sánh.")
            return
        }
        val gp = settingsStore.loadGameplay()
        val text = PlayerFormatters.formatComparisonText(p1, p2, gp.currency, gp.wagePeriod)
        AlertDialog.Builder(this)
            .setTitle("So sánh cầu thủ")
            .setMessage(text)
            .setPositiveButton(getString(R.string.ng_close), null)
            .show()
    }

    private fun announceAction(message: String) {
        TalkBackHelpers.announce(contentContainer, message)
    }
}
