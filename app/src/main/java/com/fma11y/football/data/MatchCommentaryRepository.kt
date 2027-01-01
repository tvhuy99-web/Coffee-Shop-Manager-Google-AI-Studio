package com.fma11y.football.data

import android.content.Context
import android.os.SystemClock
import com.fma11y.football.model.CommentaryLevel
import com.fma11y.football.model.MatchContext
import com.fma11y.football.model.MatchEventPayload
import com.fma11y.football.model.RenderedCommentary
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.random.Random

class MatchCommentaryRepository(private val context: Context) {
    private data class TemplateEntry(
        val priority: Int,
        val soundGroup: String,
        val waitOnSound: Boolean,
        val variants: List<String>
    )

    private var entries: Map<String, TemplateEntry>? = null
    private val lastVariantIdx = mutableMapOf<String, Int>()
    private val missingKeysLogged = mutableSetOf<String>()

    private fun ensureLoaded(): Map<String, TemplateEntry> {
        entries?.let { return it }
        val startMs = SystemClock.elapsedRealtime()
        val loaded = mutableMapOf<String, TemplateEntry>()
        val loadRes = runCatching {
            val raw = context.assets.open("data/commentary_vi.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val arr = obj.optJSONArray("variants") ?: continue
                val variants = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "")
                    if (s.isNotBlank()) variants.add(s)
                }
                if (variants.isNotEmpty()) {
                    loaded[key] = TemplateEntry(
                        priority = obj.optInt("priority", 0),
                        soundGroup = obj.optString("soundGroup", ""),
                        waitOnSound = obj.optBoolean("waitOnSound", false),
                        variants = variants
                    )
                }
            }
        }
        if (loadRes.isFailure) AppLogger.e("COMMENTARY", "Failed to load commentary_vi.json", loadRes.exceptionOrNull())
        val elapsed = SystemClock.elapsedRealtime() - startMs
        AppLogger.metric("COMMENTARY", "load_vi", "${elapsed}ms keys=${loaded.size} variants=${loaded.values.sumOf { it.variants.size }}")
        entries = loaded
        return loaded
    }

    fun templateCount(): Int {
        return ensureLoaded().values.sumOf { it.variants.size }
    }

    fun eventKeyCount(): Int {
        return ensureLoaded().size
    }

    fun shouldInclude(event: MatchEventPayload, level: CommentaryLevel): Boolean {
        val map = ensureLoaded()
        val key = resolveTemplateKey(event, map)
        val entry = map[key] ?: map[event.kind] ?: return false
        return when (level) {
            CommentaryLevel.FULL -> true
            CommentaryLevel.KEY_EVENTS -> entry.priority >= 1 || event.highlightTier != "NONE"
            CommentaryLevel.QUICK_RESULT -> entry.priority >= 2
        }
    }

    fun render(event: MatchEventPayload, ctx: MatchContext): RenderedCommentary? {
        val map = ensureLoaded()
        val key = resolveTemplateKey(event, map)
        val entry = map[key] ?: map[event.kind] ?: run {
            if (missingKeysLogged.add(event.kind)) AppLogger.w("COMMENTARY", "Unmapped event kind=${event.kind} resolvedKey=$key")
            return null
        }
        val idx = pickVariantIndex(key, entry.variants.size)
        val template = entry.variants[idx]

        val isHome = event.side.equals("HOME", ignoreCase = true)
        val isAway = event.side.equals("AWAY", ignoreCase = true)
        val teamName = when {
            isHome -> ctx.homeTeamName
            isAway -> ctx.awayTeamName
            else -> ctx.homeTeamName
        }
        val opponentName = when {
            isHome -> ctx.awayTeamName
            isAway -> ctx.homeTeamName
            else -> ctx.awayTeamName
        }
        val gkName = event.metadata.goalkeeper.ifBlank {
            when {
                event.kind == "SAVE" || event.kind.startsWith("GOALKEEPER") -> if (isHome) ctx.homeGkName else ctx.awayGkName
                else -> if (isHome) ctx.awayGkName else ctx.homeGkName
            }
        }
        val actorName = event.actor.ifBlank { "cầu thủ của $teamName" }
        val targetName = event.target.ifBlank { "đồng đội" }
        val minuteLabel = event.formatMinuteLabel()
        val scoreLabel = "${ctx.homeScore}-${ctx.awayScore}"
        val distLabel = event.metadata.distanceM?.let { "${it.roundToInt()} mét" } ?: "ngoài vòng cấm"
        val addedLabel = (event.metadata.addedMinutes ?: 3).toString()

        val rendered = template
            .replace("{actor}", actorName)
            .replace("{target}", targetName)
            .replace("{team}", teamName)
            .replace("{opponent}", opponentName)
            .replace("{home}", ctx.homeTeamName)
            .replace("{away}", ctx.awayTeamName)
            .replace("{minute}", minuteLabel)
            .replace("{score}", scoreLabel)
            .replace("{gk}", gkName)
            .replace("{distance}", distLabel)
            .replace("{added}", addedLabel)
            .replace(Regex("\\s+"), " ")
            .trim()

        val isMajor = entry.priority >= 2
        val isMinorInjury = event.kind == "INJURY" && !event.metadata.cause.equals("SEVERE", ignoreCase = true)
        val isStoppage = event.kind in setOf("HALF_TIME", "EXTRA_TIME_HALF_TIME", "FULL_TIME", "PENALTY_SHOOTOUT_ENDED")

        return RenderedCommentary(
            sequence = event.sequence,
            minuteLabel = minuteLabel,
            text = rendered,
            priority = entry.priority,
            soundGroup = entry.soundGroup,
            waitOnSound = entry.waitOnSound,
            isMajorEvent = isMajor,
            isMinorInjury = isMinorInjury,
            isStoppage = isStoppage
        )
    }

    private fun resolveTemplateKey(event: MatchEventPayload, map: Map<String, TemplateEntry>): String {
        val m = event.metadata
        val candidate = when (event.kind) {
            "GOAL" -> when {
                m.shotType.equals("PENALTY", ignoreCase = true) -> "GOAL_PENALTY"
                m.freeKickExecuted -> "GOAL_FREE_KICK"
                m.shotType.equals("HEADER", ignoreCase = true) -> "GOAL_HEADER"
                m.oneVsOne -> "GOAL_ONE_VS_ONE"
                m.reboundShot -> "GOAL_REBOUND"
                m.finesse -> "GOAL_FINESSE"
                (m.distanceM ?: 0f) >= 22f -> "GOAL_LONG_RANGE"
                m.inBox -> "GOAL_IN_BOX"
                else -> "GOAL"
            }
            "SHOT" -> when {
                m.freeKickExecuted -> "SHOT_FREE_KICK"
                m.oneVsOne -> "SHOT_ONE_VS_ONE"
                m.reboundShot -> "SHOT_REBOUND"
                m.finesse -> "SHOT_FINESSE"
                (m.distanceM ?: 0f) >= 22f -> "SHOT_LONG_RANGE"
                else -> "SHOT"
            }
            "SHOT_OFF_TARGET" -> when {
                m.outcome.contains("POST", ignoreCase = true) || m.outcome.contains("BAR", ignoreCase = true) -> "SHOT_OFF_TARGET_POST"
                m.outcome.contains("CLOSE", ignoreCase = true) -> "SHOT_OFF_TARGET_CLOSE"
                else -> "SHOT_OFF_TARGET"
            }
            "SAVE" -> when {
                m.shotType.equals("PENALTY", ignoreCase = true) -> "SAVE_PENALTY"
                m.oneVsOne -> "SAVE_ONE_VS_ONE"
                (m.distanceM ?: 0f) >= 22f -> "SAVE_LONG_RANGE"
                else -> "SAVE"
            }
            "PASS_COMPLETED" -> when {
                m.escapedPressure -> "PASS_COMPLETED_ESCAPE_PRESSURE"
                m.overload -> "PASS_COMPLETED_OVERLOAD"
                m.passType.contains("LONG", ignoreCase = true) || (m.distanceM ?: 0f) >= 28f -> "PASS_COMPLETED_LONG"
                else -> "PASS_COMPLETED"
            }
            "FOUL" -> when {
                m.inBox -> "FOUL_IN_BOX"
                m.cause.contains("DANGEROUS", ignoreCase = true) || m.cause.contains("SERIOUS", ignoreCase = true) -> "FOUL_DANGEROUS"
                m.cause.contains("TACTICAL", ignoreCase = true) -> "FOUL_TACTICAL"
                else -> "FOUL"
            }
            "INJURY" -> when {
                m.injuryKind.contains("IMPACT", ignoreCase = true) -> "INJURY_IMPACT"
                m.injuryKind.contains("MUSCLE", ignoreCase = true) -> "INJURY_MUSCLE"
                else -> "INJURY"
            }
            "RED_CARD" -> if (m.tenMen) "RED_CARD_TEN_MEN" else "RED_CARD"
            "PENALTY_SHOOTOUT_KICK" -> when (m.scored) {
                true -> "PENALTY_SHOOTOUT_SCORED"
                false -> "PENALTY_SHOOTOUT_MISSED"
                null -> "PENALTY_SHOOTOUT_KICK"
            }
            "CARRY" -> if (m.timeWasting) "CARRY_TIME_WASTING" else "CARRY"
            "TRANSITION_STARTED" -> if (m.sustainedPressure || m.overload) "TRANSITION_COUNTER" else "TRANSITION_STARTED"
            else -> event.kind
        }
        return if (map.containsKey(candidate)) candidate else event.kind
    }

    private fun pickVariantIndex(key: String, size: Int): Int {
        if (size <= 1) return 0
        val last = lastVariantIdx[key] ?: -1
        var pick = Random.nextInt(size)
        if (pick == last) pick = (pick + 1) % size
        lastVariantIdx[key] = pick
        return pick
    }
}
