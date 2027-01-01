package com.fma11y.football.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.CareerWorldDb
import com.fma11y.football.data.PlayerDatabase
import com.fma11y.football.data.PlayerStateStore
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.PlayerFormatters
import com.fma11y.football.model.PlayerSummary

class SquadListActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_CAREER_ID = "extra_career_id"
        const val EXTRA_CLUB_ID = "extra_club_id"
        const val EXTRA_CLUB_NAME = "extra_club_name"
        const val EXTRA_SIMILAR_TO_ID = "extra_similar_to_id"
        const val MODE_FIRST_TEAM = "first_team"
        const val MODE_RESERVES = "reserves"
        const val MODE_U21 = "u21"
        const val MODE_U18 = "u18"
        const val MODE_SEARCH = "search"
        const val MODE_SHORTLIST = "shortlist"
        const val MODE_SIMILAR = "similar"
    }

    private lateinit var settingsStore: SettingsStore
    private lateinit var playerState: PlayerStateStore
    private lateinit var headingView: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var summaryText: TextView
    private lateinit var sortButton: Button
    private lateinit var filterButton: Button
    private lateinit var adapter: PlayerListAdapter

    private var tierFirstBtn: Button? = null
    private var tierU21Btn: Button? = null
    private var tierU18Btn: Button? = null

    private var mode: String = MODE_FIRST_TEAM
    private var careerId: String = ""
    private var userClubId: Int = -1
    private var clubName: String = ""
    private var similarToId: Int = -1
    private var searchQuery: String = ""
    private var activePosFilter: String = "Tất cả"
    private var activeSort: String = "Vị trí"

    private val allLoaded = mutableListOf<PlayerSummary>()
    private val visibleList = mutableListOf<PlayerSummary>()
    private var u21MatchFitIds: Set<Int> = emptySet()

    private val posFilters = arrayOf("Tất cả", "Thủ môn", "Hậu vệ", "Tiền vệ", "Tiền đạo")
    private val sortOptions = arrayOf("Vị trí", "Năng lực", "Tên", "Tuổi", "Giá trị", "Lương")

    private fun isClubSquadMode(): Boolean {
        return mode == MODE_FIRST_TEAM || mode == MODE_RESERVES || mode == MODE_U21 || mode == MODE_U18
    }

    private fun buildTitle(): String = when (mode) {
        MODE_FIRST_TEAM -> "Đội chính - $clubName"
        MODE_RESERVES, MODE_U21 -> "Đội U21 - $clubName"
        MODE_U18 -> "Đội U18 - $clubName"
        MODE_SEARCH -> getString(R.string.game_search_people)
        MODE_SHORTLIST -> getString(R.string.game_shortlist)
        MODE_SIMILAR -> getString(R.string.player_similar_title)
        else -> getString(R.string.game_squad_first)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        settingsStore = SettingsStore(this)
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_FIRST_TEAM
        if (mode == MODE_RESERVES) mode = MODE_U21
        careerId = intent.getStringExtra(EXTRA_CAREER_ID) ?: ""
        if (careerId.isNotBlank()) {
            CareerWorldDb.setActiveCareer(this, careerId)
        }
        userClubId = intent.getIntExtra(EXTRA_CLUB_ID, -1)
        similarToId = intent.getIntExtra(EXTRA_SIMILAR_TO_ID, -1)
        clubName = intent.getStringExtra(EXTRA_CLUB_NAME) ?: WorldCatalog.clubNameByIntId(userClubId)
        playerState = PlayerStateStore(this, careerId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@SquadListActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        headingView = TalkBackHelpers.makeHeading(this, buildTitle())
        root.addView(headingView)

        if (isClubSquadMode() && userClubId > 0) {
            val tierRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(
                        TalkBackHelpers.dp(this@SquadListActivity, 8),
                        0,
                        TalkBackHelpers.dp(this@SquadListActivity, 8),
                        TalkBackHelpers.dp(this@SquadListActivity, 4)
                    )
                }
            }
            tierFirstBtn = TalkBackHelpers.makeActionButton(this, "Đội chính", R.color.bg_surface) {
                switchTierMode(MODE_FIRST_TEAM, "Đội chính")
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(4, 4, 4, 4)
                }
            }
            tierU21Btn = TalkBackHelpers.makeActionButton(this, "Đội U21", R.color.bg_surface) {
                switchTierMode(MODE_U21, "Đội U21")
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(4, 4, 4, 4)
                }
            }
            tierU18Btn = TalkBackHelpers.makeActionButton(this, "Đội U18", R.color.bg_surface) {
                switchTierMode(MODE_U18, "Đội U18")
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(4, 4, 4, 4)
                }
            }
            tierRow.addView(tierFirstBtn)
            tierRow.addView(tierU21Btn)
            tierRow.addView(tierU18Btn)
            root.addView(tierRow)
            refreshTierSwitcherColors()
        }

        if (mode == MODE_SEARCH) {
            val searchInput = EditText(this).apply {
                hint = getString(R.string.squad_search_hint)
                setTextColor(ContextCompat.getColor(this@SquadListActivity, R.color.text_primary))
                setHintTextColor(ContextCompat.getColor(this@SquadListActivity, R.color.text_secondary))
                setBackgroundColor(ContextCompat.getColor(this@SquadListActivity, R.color.bg_surface))
                textSize = 16f
                minHeight = TalkBackHelpers.dp(this@SquadListActivity, 48)
                val p = TalkBackHelpers.dp(this@SquadListActivity, 12)
                setPadding(p, p, p, p)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(
                        TalkBackHelpers.dp(this@SquadListActivity, 12),
                        TalkBackHelpers.dp(this@SquadListActivity, 4),
                        TalkBackHelpers.dp(this@SquadListActivity, 12),
                        TalkBackHelpers.dp(this@SquadListActivity, 6)
                    )
                }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        searchQuery = s?.toString()?.trim() ?: ""
                        reloadData()
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
            }
            root.addView(searchInput)
        }

        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    TalkBackHelpers.dp(this@SquadListActivity, 8),
                    0,
                    TalkBackHelpers.dp(this@SquadListActivity, 8),
                    TalkBackHelpers.dp(this@SquadListActivity, 4)
                )
            }
        }
        filterButton = TalkBackHelpers.makeActionButton(this, "Vị trí: $activePosFilter", R.color.bg_surface) {
            showPosFilterDialog()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        sortButton = TalkBackHelpers.makeActionButton(this, "Sắp xếp: $activeSort", R.color.bg_surface) {
            showSortDialog()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 4)
            }
        }
        controlsRow.addView(filterButton)
        controlsRow.addView(sortButton)
        root.addView(controlsRow)

        if (isClubSquadMode() && careerId.isNotBlank() && userClubId > 0) {
            root.addView(
                TalkBackHelpers.makeActionButton(this, "Chuyển cấp đội / Đá U21 lấy thể lực", R.color.bg_button) {
                    showPickPlayerForTierActionDialog()
                }
            )
        }

        summaryText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@SquadListActivity, R.color.text_secondary))
            textSize = 14f
            setPadding(
                TalkBackHelpers.dp(this@SquadListActivity, 16),
                TalkBackHelpers.dp(this@SquadListActivity, 4),
                TalkBackHelpers.dp(this@SquadListActivity, 16),
                TalkBackHelpers.dp(this@SquadListActivity, 6)
            )
        }
        root.addView(summaryText)

        adapter = PlayerListAdapter()
        recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@SquadListActivity)
            itemAnimator = null
            adapter = this@SquadListActivity.adapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(recycler)

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                finish()
            }
        )

        setContentView(root)
        reloadData()
    }

    override fun onResume() {
        super.onResume()
        reloadData()
    }

    private fun switchTierMode(newMode: String, labelVi: String) {
        if (mode == newMode) return
        mode = newMode
        headingView.text = buildTitle()
        refreshTierSwitcherColors()
        reloadData()
        TalkBackHelpers.announce(recycler, "Đã chuyển sang $labelVi, ${visibleList.size} cầu thủ")
    }

    private fun refreshTierSwitcherColors() {
        val activeColor = ContextCompat.getColor(this, R.color.bg_button_primary)
        val idleColor = ContextCompat.getColor(this, R.color.bg_surface)
        tierFirstBtn?.setBackgroundColor(if (mode == MODE_FIRST_TEAM) activeColor else idleColor)
        tierU21Btn?.setBackgroundColor(if (mode == MODE_U21 || mode == MODE_RESERVES) activeColor else idleColor)
        tierU18Btn?.setBackgroundColor(if (mode == MODE_U18) activeColor else idleColor)
    }

    private fun showPickPlayerForTierActionDialog() {
        if (visibleList.isEmpty()) {
            TalkBackHelpers.announce(recycler, "Danh sách hiện đang trống.")
            return
        }
        val names = visibleList.map { p ->
            val age = PlayerFormatters.ageFromBirthYear(p.birthYear)
            "${p.displayName} (${p.positionLabelVi}, $age tuổi)"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn cầu thủ cần điều chuyển")
            .setItems(names) { dialog, which ->
                dialog.dismiss()
                showPlayerTierActionDialog(visibleList[which])
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showPlayerTierActionDialog(player: PlayerSummary) {
        val isMatchFitU21 = CareerWorldDb.isPlayerAvailableForU21(player.id)
        val u21ToggleLabel = if (isMatchFitU21) {
            "Tắt: Cho đá Đội U21 lấy thể lực"
        } else {
            "Bật: Cho đá Đội U21 lấy thể lực (giữ ở Đội chính)"
        }
        val actions = arrayOf(
            "Chuyển lên Đội chính",
            "Chuyển sang Đội U21",
            "Chuyển xuống Đội U18",
            u21ToggleLabel
        )
        AlertDialog.Builder(this)
            .setTitle("Điều chuyển: ${player.displayName}")
            .setItems(actions) { dialog, which ->
                dialog.dismiss()
                val msg = when (which) {
                    0 -> {
                        CareerWorldDb.setPlayerSquadTier(this, careerId, player.id, CareerWorldDb.TIER_FIRST)
                        "Đã chuyển ${player.displayName} lên Đội chính."
                    }
                    1 -> {
                        CareerWorldDb.setPlayerSquadTier(this, careerId, player.id, CareerWorldDb.TIER_U21)
                        "Đã chuyển ${player.displayName} sang Đội U21."
                    }
                    2 -> {
                        CareerWorldDb.setPlayerSquadTier(this, careerId, player.id, CareerWorldDb.TIER_U18)
                        "Đã chuyển ${player.displayName} xuống Đội U18."
                    }
                    else -> {
                        val next = !isMatchFitU21
                        CareerWorldDb.setPlayerAvailableForU21(this, careerId, player.id, next)
                        if (next) {
                            "Đã bật cho ${player.displayName} đá Đội U21 lấy thể lực."
                        } else {
                            "Đã tắt chế độ đá Đội U21 cho ${player.displayName}."
                        }
                    }
                }
                reloadData()
                TalkBackHelpers.announce(recycler, msg)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun reloadData() {
        allLoaded.clear()
        val overrides = CareerWorldDb.loadSquadTierOverrides()
        u21MatchFitIds = overrides.filterValues { it.first == CareerWorldDb.TIER_FIRST && it.second }.keys

        when (mode) {
            MODE_FIRST_TEAM -> {
                if (userClubId > 0) {
                    allLoaded.addAll(
                        PlayerDatabase.getSquadForClubByTier(this, userClubId, CareerWorldDb.TIER_FIRST)
                            .filterNot { playerState.isReleased(it.id) }
                    )
                }
            }
            MODE_RESERVES, MODE_U21 -> {
                if (userClubId > 0) {
                    allLoaded.addAll(
                        PlayerDatabase.getSquadForClubByTier(this, userClubId, CareerWorldDb.TIER_U21)
                            .filterNot { playerState.isReleased(it.id) }
                    )
                }
            }
            MODE_U18 -> {
                if (userClubId > 0) {
                    allLoaded.addAll(
                        PlayerDatabase.getSquadForClubByTier(this, userClubId, CareerWorldDb.TIER_U18)
                            .filterNot { playerState.isReleased(it.id) }
                    )
                }
            }
            MODE_SEARCH -> {
                if (searchQuery.length >= 2) {
                    allLoaded.addAll(PlayerDatabase.searchPlayers(this, searchQuery, 60))
                }
            }
            MODE_SHORTLIST -> {
                val ids = playerState.getShortlistIds()
                allLoaded.addAll(PlayerDatabase.getPlayersByIds(this, ids))
            }
            MODE_SIMILAR -> {
                if (similarToId > 0) {
                    val ref = PlayerDatabase.getPlayerDetail(this, similarToId)
                    if (ref != null) {
                        allLoaded.addAll(PlayerDatabase.findSimilarPlayers(this, ref, 35))
                    }
                }
            }
        }
        applyFilterAndSort()
    }

    private fun applyFilterAndSort() {
        val filtered = allLoaded.filter { p ->
            when (activePosFilter) {
                "Thủ môn" -> p.positionLabelVi.startsWith("TM")
                "Hậu vệ" -> p.positionLabelVi.startsWith("HV") || p.positionLabelVi.startsWith("SW")
                "Tiền vệ" -> p.positionLabelVi.startsWith("TV")
                "Tiền đạo" -> p.positionLabelVi.startsWith("TĐ")
                else -> true
            }
        }

        val sorted = when (activeSort) {
            "Năng lực" -> filtered.sortedByDescending { it.ca }
            "Tên" -> filtered.sortedBy { it.displayName.lowercase() }
            "Tuổi" -> filtered.sortedByDescending { it.birthYear }
            "Giá trị" -> filtered.sortedByDescending { it.value }
            "Lương" -> filtered.sortedByDescending { it.wage }
            else -> filtered.sortedWith(compareBy<PlayerSummary> { positionRank(it.positionLabelVi) }.thenByDescending { it.ca })
        }

        visibleList.clear()
        visibleList.addAll(sorted)
        adapter.notifyDataSetChanged()

        summaryText.text = when {
            mode == MODE_SEARCH && searchQuery.length < 2 -> getString(R.string.squad_search_prompt)
            visibleList.isEmpty() -> getString(R.string.squad_empty)
            else -> "Hiển thị ${visibleList.size} cầu thủ"
        }
    }

    private fun positionRank(pos: String): Int = when {
        pos.startsWith("TM") -> 0
        pos.startsWith("SW") -> 1
        pos.startsWith("HV") -> 2
        pos.startsWith("TV PN") -> 3
        pos.startsWith("TV TC") -> 5
        pos.startsWith("TV") -> 4
        pos.startsWith("TĐ") -> 6
        else -> 7
    }

    private fun showPosFilterDialog() {
        val currentIdx = posFilters.indexOf(activePosFilter).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Lọc theo vị trí")
            .setSingleChoiceItems(posFilters, currentIdx) { dialog, which ->
                activePosFilter = posFilters[which]
                filterButton.text = "Vị trí: $activePosFilter"
                applyFilterAndSort()
                TalkBackHelpers.announce(recycler, "Đã lọc $activePosFilter, ${visibleList.size} cầu thủ")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showSortDialog() {
        val currentIdx = sortOptions.indexOf(activeSort).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Sắp xếp danh sách")
            .setSingleChoiceItems(sortOptions, currentIdx) { dialog, which ->
                activeSort = sortOptions[which]
                sortButton.text = "Sắp xếp: $activeSort"
                applyFilterAndSort()
                TalkBackHelpers.announce(recycler, "Đã sắp xếp theo $activeSort")
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun openPlayerProfile(player: PlayerSummary) {
        val intent = Intent(this, PlayerProfileActivity::class.java).apply {
            putExtra(PlayerProfileActivity.EXTRA_PLAYER_ID, player.id)
            putExtra(PlayerProfileActivity.EXTRA_CAREER_ID, careerId)
            putExtra(PlayerProfileActivity.EXTRA_USER_CLUB_ID, userClubId)
        }
        startActivity(intent)
    }

    inner class PlayerRowHolder(val button: Button) : RecyclerView.ViewHolder(button)

    inner class PlayerListAdapter : RecyclerView.Adapter<PlayerRowHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PlayerRowHolder {
            val btn = Button(this@SquadListActivity).apply {
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(ContextCompat.getColor(this@SquadListActivity, R.color.text_primary))
                setBackgroundColor(ContextCompat.getColor(this@SquadListActivity, R.color.bg_surface))
                textSize = 15f
                minHeight = TalkBackHelpers.dp(this@SquadListActivity, 54)
                val px = TalkBackHelpers.dp(this@SquadListActivity, 16)
                val py = TalkBackHelpers.dp(this@SquadListActivity, 10)
                setPadding(px, py, px, py)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(
                        TalkBackHelpers.dp(this@SquadListActivity, 12),
                        TalkBackHelpers.dp(this@SquadListActivity, 4),
                        TalkBackHelpers.dp(this@SquadListActivity, 12),
                        TalkBackHelpers.dp(this@SquadListActivity, 4)
                    )
                }
            }
            return PlayerRowHolder(btn)
        }

        override fun getItemCount(): Int = visibleList.size

        override fun onBindViewHolder(holder: PlayerRowHolder, position: Int) {
            val p = visibleList[position]
            val gp = settingsStore.loadGameplay()
            val nick = playerState.getNickname(p.id)
            val displayName = if (nick.isNotBlank()) "$nick (${p.displayName})" else p.displayName
            val numPrefix = if (p.squadNumber > 0) "#${p.squadNumber} " else ""
            val age = PlayerFormatters.ageFromBirthYear(p.birthYear)
            val valueStr = PlayerFormatters.formatMoney(p.value, gp.currency)
            val clubStr = if (mode == MODE_SEARCH || mode == MODE_SHORTLIST || mode == MODE_SIMILAR) {
                " • ${WorldCatalog.clubNameByIntId(p.clubId)}"
            } else {
                ""
            }
            val tags = mutableListOf<String>()
            if ((mode == MODE_U21 || mode == MODE_RESERVES) && u21MatchFitIds.contains(p.id)) {
                tags.add("Đội chính -> U21")
            } else if (mode == MODE_FIRST_TEAM && u21MatchFitIds.contains(p.id)) {
                tags.add("Sẵn sàng đá U21")
            }
            if (playerState.isShortlisted(p.id)) tags.add("Theo dõi")
            val trf = playerState.getTransferStatus(p.id)
            if (trf != "Không rao bán") tags.add(trf)
            if (playerState.isOnLeave(p.id)) tags.add("Nghỉ phép")
            val tagStr = if (tags.isNotEmpty()) "\n[${tags.joinToString(", ")}]" else ""

            val text = "$numPrefix$displayName • ${p.positionLabelVi}\n$age tuổi • $valueStr$clubStr$tagStr"
            holder.button.text = text
            holder.button.contentDescription = text
            holder.button.setOnClickListener { openPlayerProfile(p) }
        }
    }
}
