package com.fma11y.football.ui

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fma11y.football.R
import com.fma11y.football.a11y.TalkBackHelpers
import com.fma11y.football.data.WorldCatalog
import com.fma11y.football.model.LeagueLoadMode
import com.fma11y.football.model.LoadedLeagueChoice
import com.fma11y.football.model.NationInfo
import com.fma11y.football.model.NewGameDraftHolder

class ExtraLeaguesActivity : AppCompatActivity() {
    private lateinit var playableNations: List<NationInfo>
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: LeagueAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorldCatalog.ensureLoaded(this)
        playableNations = WorldCatalog.playableNations

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@ExtraLeaguesActivity, R.color.bg_primary))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.addView(TalkBackHelpers.makeHeading(this, getString(R.string.ng_extra_leagues_title)))

        root.addView(
            TalkBackHelpers.makeRowButtons(
                this,
                getString(R.string.ng_select_all),
                R.color.bg_button_primary,
                {
                    playableNations.forEach { n ->
                        val prev = NewGameDraftHolder.draft.loadedLeagues[n.code]
                        NewGameDraftHolder.draft.loadedLeagues[n.code] = LoadedLeagueChoice(
                            n.code,
                            LeagueLoadMode.SELECTED,
                            prev?.includeExtraDivision ?: false
                        )
                    }
                    adapter.notifyItemRangeChanged(0, playableNations.size)
                    TalkBackHelpers.announce(recyclerView, "Đã chọn tất cả ${playableNations.size} quốc gia ở chế độ chạy chính")
                },
                getString(R.string.ng_deselect_all),
                R.color.bg_button,
                {
                    NewGameDraftHolder.draft.loadedLeagues.clear()
                    adapter.notifyItemRangeChanged(0, playableNations.size)
                    TalkBackHelpers.announce(recyclerView, "Đã bỏ chọn tất cả giải đấu")
                }
            )
        )

        adapter = LeagueAdapter()
        recyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ExtraLeaguesActivity)
            this.adapter = this@ExtraLeaguesActivity.adapter
            itemAnimator = null
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(recyclerView)

        root.addView(
            TalkBackHelpers.makeActionButton(this, getString(R.string.back), R.color.bg_button) {
                finish()
            }
        )

        setContentView(root)
    }

    private fun openLeagueConfigDialog(nation: NationInfo, position: Int) {
        val draft = NewGameDraftHolder.draft
        val current = draft.loadedLeagues[nation.code] ?: LoadedLeagueChoice(nation.code, LeagueLoadMode.NOT_LOADED, false)
        val options = mutableListOf(
            "Không nạp",
            "Chạy chính (quản lý được)",
            "Chạy nền (chỉ mô phỏng kết quả)"
        )
        val extraLabel = nation.extraDivisionName
        if (extraLabel != null) {
            val state = if (current.includeExtraDivision) "Đang bật" else "Đang tắt"
            options.add("Hạng dưới mở rộng ($extraLabel): $state")
        }

        AlertDialog.Builder(this)
            .setTitle(nation.nameVi)
            .setItems(options.toTypedArray()) { _, which ->
                when (which) {
                    0 -> {
                        draft.loadedLeagues.remove(nation.code)
                        adapter.notifyItemChanged(position)
                        TalkBackHelpers.announce(recyclerView, "${nation.nameVi}: Không nạp")
                    }
                    1 -> {
                        draft.loadedLeagues[nation.code] = LoadedLeagueChoice(nation.code, LeagueLoadMode.SELECTED, current.includeExtraDivision)
                        adapter.notifyItemChanged(position)
                        TalkBackHelpers.announce(recyclerView, "${nation.nameVi}: Chạy chính")
                    }
                    2 -> {
                        draft.loadedLeagues[nation.code] = LoadedLeagueChoice(nation.code, LeagueLoadMode.BACKGROUND, false)
                        adapter.notifyItemChanged(position)
                        TalkBackHelpers.announce(recyclerView, "${nation.nameVi}: Chạy nền")
                    }
                    3 -> {
                        val toggled = !current.includeExtraDivision
                        val nextMode = if (toggled && current.mode == LeagueLoadMode.NOT_LOADED) LeagueLoadMode.SELECTED else current.mode
                        draft.loadedLeagues[nation.code] = LoadedLeagueChoice(nation.code, nextMode, toggled)
                        adapter.notifyItemChanged(position)
                        val stateWord = if (toggled) "đã bật" else "đã tắt"
                        TalkBackHelpers.announce(recyclerView, "${nation.nameVi}, hạng dưới mở rộng $stateWord")
                    }
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private inner class LeagueViewHolder(val button: Button) : RecyclerView.ViewHolder(button)

    private inner class LeagueAdapter : RecyclerView.Adapter<LeagueViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LeagueViewHolder {
            val btn = Button(parent.context).apply {
                isAllCaps = false
                textSize = 16f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(ContextCompat.getColor(parent.context, R.color.text_primary))
                setBackgroundColor(ContextCompat.getColor(parent.context, R.color.bg_surface))
                setPadding(
                    TalkBackHelpers.dp(parent.context, 16),
                    TalkBackHelpers.dp(parent.context, 14),
                    TalkBackHelpers.dp(parent.context, 16),
                    TalkBackHelpers.dp(parent.context, 14)
                )
                minHeight = TalkBackHelpers.dp(parent.context, 56)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(
                        TalkBackHelpers.dp(parent.context, 12),
                        TalkBackHelpers.dp(parent.context, 5),
                        TalkBackHelpers.dp(parent.context, 12),
                        TalkBackHelpers.dp(parent.context, 5)
                    )
                }
            }
            return LeagueViewHolder(btn)
        }

        override fun getItemCount(): Int = playableNations.size

        override fun onBindViewHolder(holder: LeagueViewHolder, position: Int) {
            val nation = playableNations[position]
            val choice = NewGameDraftHolder.draft.loadedLeagues[nation.code]
            val modeLabel = choice?.mode?.labelVi ?: LeagueLoadMode.NOT_LOADED.labelVi
            val extraSuffix = if (choice?.includeExtraDivision == true && nation.extraDivisionName != null) {
                ", gồm ${nation.extraDivisionName}"
            } else {
                ""
            }
            val rowText = "${nation.nameVi}: $modeLabel$extraSuffix"
            holder.button.text = rowText
            holder.button.contentDescription = rowText
            holder.button.setOnClickListener {
                openLeagueConfigDialog(nation, position)
            }
        }
    }
}
