package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

enum class CmMentality(val key: String, val labelVi: String) {
    DEFENSIVE("defensive", "Phòng ngự"),
    NORMAL("normal", "Cân bằng"),
    ATTACKING("attacking", "Tấn công");

    companion object {
        fun fromKey(k: String?): CmMentality = entries.firstOrNull { it.key == k } ?: NORMAL
    }
}

enum class CmPassingStyle(val key: String, val labelVi: String) {
    SHORT("short", "Chuyền ngắn"),
    MIXED("mixed", "Hỗn hợp"),
    DIRECT("direct", "Trực diện"),
    LONG_BALL("long_ball", "Bóng dài");

    companion object {
        fun fromKey(k: String?): CmPassingStyle = entries.firstOrNull { it.key == k } ?: MIXED
    }
}

enum class CmTacklingStyle(val key: String, val labelVi: String) {
    EASY("easy", "Nhẹ nhàng"),
    NORMAL("normal", "Bình thường"),
    HARD("hard", "Quyết liệt");

    companion object {
        fun fromKey(k: String?): CmTacklingStyle = entries.firstOrNull { it.key == k } ?: NORMAL
    }
}

enum class CmMarkingStyle(val key: String, val labelVi: String) {
    NONE("none", "Không kèm"),
    ZONAL("zonal", "Kèm khu vực"),
    MAN("man", "1 kèm 1");

    companion object {
        fun fromKey(k: String?): CmMarkingStyle = entries.firstOrNull { it.key == k } ?: ZONAL
    }
}

data class CmTeamInstructions(
    val mentality: CmMentality = CmMentality.NORMAL,
    val passing: CmPassingStyle = CmPassingStyle.MIXED,
    val tackling: CmTacklingStyle = CmTacklingStyle.NORMAL,
    val pressing: Boolean = false,
    val offsideTrap: Boolean = false,
    val counterAttack: Boolean = false,
    val menBehindBall: Boolean = false
) {
    fun toTeamFlags(): Long {
        var flags = 0L
        flags = flags or when (passing) {
            CmPassingStyle.MIXED -> 1L
            CmPassingStyle.SHORT -> 2L
            CmPassingStyle.DIRECT -> 4L
            CmPassingStyle.LONG_BALL -> 8L
        }
        flags = flags or when (tackling) {
            CmTacklingStyle.NORMAL -> 16L
            CmTacklingStyle.HARD -> 32L
            CmTacklingStyle.EASY -> 64L
        }
        if (pressing) flags = flags or 256L
        if (offsideTrap) flags = flags or 1024L
        if (counterAttack) flags = flags or 2048L
        flags = flags or when (mentality) {
            CmMentality.DEFENSIVE -> 4096L
            CmMentality.NORMAL -> 8192L
            CmMentality.ATTACKING -> 16384L
        }
        if (menBehindBall) flags = flags or 131072L
        return flags
    }

    fun toRustJson(): JSONObject = JSONObject().apply {
        put("mentality", mentality.key)
        put("passing", passing.key)
        put("tackling", tackling.key)
        put("pressing", pressing)
        put("offside_trap", offsideTrap)
        put("counter_attack", counterAttack)
        put("men_behind_ball", menBehindBall)
    }

    companion object {
        fun fromTeamFlags(flags: Long): CmTeamInstructions {
            val passing = when ((flags and 15L).toInt()) {
                2 -> CmPassingStyle.SHORT
                4 -> CmPassingStyle.DIRECT
                8 -> CmPassingStyle.LONG_BALL
                else -> CmPassingStyle.MIXED
            }
            val tackling = when ((flags and 112L).toInt()) {
                32 -> CmTacklingStyle.HARD
                64 -> CmTacklingStyle.EASY
                else -> CmTacklingStyle.NORMAL
            }
            val mentality = when {
                (flags and 16384L) != 0L -> CmMentality.ATTACKING
                (flags and 4096L) != 0L -> CmMentality.DEFENSIVE
                else -> CmMentality.NORMAL
            }
            return CmTeamInstructions(
                mentality = mentality,
                passing = passing,
                tackling = tackling,
                pressing = (flags and 256L) != 0L,
                offsideTrap = (flags and 1024L) != 0L,
                counterAttack = (flags and 2048L) != 0L,
                menBehindBall = (flags and 131072L) != 0L
            )
        }
    }
}

data class CmSlotPlayerInstruction(
    val passingMode: String = "Theo đội",
    val tacklingMode: String = "Theo đội",
    val pressingMode: String = "Theo đội",
    val passDirection: String = "Mọi hướng",
    val marking: CmMarkingStyle = CmMarkingStyle.ZONAL,
    val forwardRuns: Boolean = false,
    val runWithBall: Boolean = false,
    val holdUpBall: Boolean = false,
    val throughBalls: Boolean = false,
    val crossBall: Boolean = false,
    val freeRole: Boolean = false,
    val setPieceAttack: String = "Bình thường",
    val setPieceDefend: String = "Bình thường"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("passingMode", passingMode)
        put("tacklingMode", tacklingMode)
        put("pressingMode", pressingMode)
        put("passDirection", passDirection)
        put("marking", marking.key)
        put("forwardRuns", forwardRuns)
        put("runWithBall", runWithBall)
        put("holdUpBall", holdUpBall)
        put("throughBalls", throughBalls)
        put("crossBall", crossBall)
        put("freeRole", freeRole)
        put("setPieceAttack", setPieceAttack)
        put("setPieceDefend", setPieceDefend)
    }

    companion object {
        fun fromJson(obj: JSONObject?): CmSlotPlayerInstruction {
            if (obj == null) return CmSlotPlayerInstruction()
            return CmSlotPlayerInstruction(
                passingMode = obj.optString("passingMode", "Theo đội"),
                tacklingMode = obj.optString("tacklingMode", "Theo đội"),
                pressingMode = obj.optString("pressingMode", "Theo đội"),
                passDirection = obj.optString("passDirection", "Mọi hướng"),
                marking = CmMarkingStyle.fromKey(obj.optString("marking", "zonal")),
                forwardRuns = obj.optBoolean("forwardRuns", false),
                runWithBall = obj.optBoolean("runWithBall", false),
                holdUpBall = obj.optBoolean("holdUpBall", false),
                throughBalls = obj.optBoolean("throughBalls", false),
                crossBall = obj.optBoolean("crossBall", false),
                freeRole = obj.optBoolean("freeRole", false),
                setPieceAttack = obj.optString("setPieceAttack", "Bình thường"),
                setPieceDefend = obj.optString("setPieceDefend", "Bình thường")
            )
        }

        fun fromSlotSpec(spec: CmSlotSpec): CmSlotPlayerInstruction {
            return CmSlotPlayerInstruction(
                pressingMode = if (spec.isPressing()) "Có" else "Theo đội",
                marking = spec.markingStyle(),
                forwardRuns = spec.isForwardRuns(),
                freeRole = spec.isFreeRole()
            )
        }
    }
}

data class CmSlotSpec(
    val slot: Int,
    val posCode: Int,
    val ballCode: Int,
    val instrLo: Long,
    val instrHi: Long,
    val marking: Int
) {
    fun roleLabelVi(): String = CmTacticFormatter.formatPosCodeVi(posCode)

    fun isPressing(): Boolean = (instrLo and 32768L) != 0L

    fun isFreeRole(): Boolean = (instrLo and 2097152L) != 0L

    fun isForwardRuns(): Boolean = (instrLo and 8388608L) != 0L

    fun markingStyle(): CmMarkingStyle = when {
        (marking and 4) != 0 -> CmMarkingStyle.MAN
        (marking and 2) != 0 -> CmMarkingStyle.ZONAL
        else -> CmMarkingStyle.NONE
    }

    fun toRustJson(): JSONObject = JSONObject().apply {
        put("slot", slot)
        put("pos_code", posCode)
        put("ball_code", ballCode)
        put("instr_lo", instrLo)
        put("instr_hi", instrHi)
        put("marking", marking)
    }
}

data class CmTacticPreset(
    val name: String,
    val displayNameVi: String,
    val teamFlags: Long,
    val instructions: CmTeamInstructions,
    val slots: List<CmSlotSpec>
) {
    fun formationSummary(): String {
        var def = 0
        var dm = 0
        var mid = 0
        var am = 0
        var fwd = 0
        slots.forEach { s ->
            when (s.posCode and 127) {
                2, 4 -> def++
                8 -> dm++
                16 -> mid++
                32 -> am++
                64 -> fwd++
            }
        }
        val parts = listOf(def, dm, mid, am, fwd).filter { it > 0 }
        return if (parts.isEmpty()) "4-4-2" else parts.joinToString("-")
    }

    fun toRustJsonString(overrideInstructions: CmTeamInstructions = instructions): String {
        val arr = JSONArray()
        slots.forEach { arr.put(it.toRustJson()) }
        return JSONObject().apply {
            put("name", name)
            put("team_flags", overrideInstructions.toTeamFlags())
            put("instructions", overrideInstructions.toRustJson())
            put("slots", arr)
        }.toString()
    }
}

data class SavedClubTactic(
    val presetName: String,
    val instructions: CmTeamInstructions,
    val starterPlayerIds: List<Int>,
    val subPlayerIds: List<Int>,
    val captainPlayerId: Int = -1,
    val playmakerPlayerId: Int = -1,
    val penaltyTakerId: Int = -1,
    val freeKickTakerId: Int = -1,
    val cornerTakerId: Int = -1,
    val slotInstructions: Map<Int, CmSlotPlayerInstruction> = emptyMap()
)

object CmTacticFormatter {
    fun formatPosCodeVi(posCode: Int): String {
        val role = when (posCode and 127) {
            1 -> "Thủ môn"
            2 -> "Hậu vệ quét"
            4 -> "Hậu vệ"
            8 -> "Tiền vệ phòng ngự"
            16 -> "Tiền vệ"
            32 -> "Tiền vệ tấn công"
            64 -> "Tiền đạo"
            else -> "Cầu thủ"
        }
        if ((posCode and 127) == 1) return role
        val side = when {
            (posCode and 2048) != 0 -> "trái"
            (posCode and 128) != 0 -> "phải"
            (posCode and 1792) != 0 -> "trung tâm"
            else -> ""
        }
        return if (side.isNotEmpty()) "$role $side" else role
    }
}
