package com.fma11y.football.model

import org.json.JSONArray
import org.json.JSONObject

enum class ClubArchetype(val code: String, val labelVi: String) {
    ELITE("ELITE", "Ông lớn cạnh tranh danh hiệu"),
    DEVELOPER("DEVELOPER", "CLB đào tạo & bán lời"),
    SURVIVAL("SURVIVAL", "CLB tầm trung / Trụ hạng"),
    PROMOTED_RICH("PROMOTED_RICH", "CLB mới lên hạng / Bạo chi")
}

data class PositionGap(
    val bucket: Int,
    val labelVi: String,
    val currentCount: Int,
    val targetCount: Int,
    val avgCa: Double,
    val agingStarterCount: Int,
    val youthSuccessorReady: Boolean,
    val urgencyScore: Int
)

data class SquadGapReport(
    val clubId: Int,
    val archetype: ClubArchetype,
    val avgFirstTeamCa: Double,
    val gaps: List<PositionGap>,
    val summaryVi: String
)

data class FairValuation(
    val playerId: Int,
    val baseValueGbp: Int,
    val fairFeeGbp: Int,
    val askingPriceGbp: Int,
    val minAcceptableGbp: Int,
    val contractEnd: String,
    val contractMonthsLeft: Int,
    val isBosmanEligible: Boolean,
    val sellerReluctanceVi: String,
    val explanationVi: String
)

enum class TransferOfferStatus(val labelVi: String) {
    PENDING_CLUB("Chờ CLB phản hồi"),
    COUNTERED("CLB đưa ra phản đề nghị"),
    ACCEPTED_BY_CLUB("CLB đã đồng ý — Chờ đàm phán cầu thủ"),
    REJECTED_BY_CLUB("CLB đã từ chối"),
    COMPLETED("Hoàn tất chuyển nhượng"),
    FAILED_PLAYER("Cầu thủ từ chối hợp đồng"),
    WITHDRAWN("Đã rút đề nghị")
}

data class TransferOffer(
    val id: String,
    val playerId: Int,
    val playerName: String,
    val positionVi: String,
    val age: Int,
    val ca: Int,
    val pa: Int,
    val fromClubId: Int,
    val fromClubName: String,
    val toClubId: Int,
    val toClubName: String,
    val isLoan: Boolean,
    val isBosman: Boolean,
    var upfrontFeeGbp: Int,
    var installmentFeeGbp: Int,
    var sellOnPct: Int,
    var npvFeeGbp: Int,
    var loanWagePct: Int = 50,
    var proposedWageWeekly: Int = 0,
    var proposedContractYears: Int = 3,
    var promisedRoleVi: String = "Đá chính",
    var status: TransferOfferStatus = TransferOfferStatus.PENDING_CLUB,
    var patienceLeft: Int = 3,
    var lastResponseVi: String = "",
    val createdEpochDay: Int = 0,
    val isIncomingToUser: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("playerId", playerId)
        put("playerName", playerName)
        put("positionVi", positionVi)
        put("age", age)
        put("ca", ca)
        put("pa", pa)
        put("fromClubId", fromClubId)
        put("fromClubName", fromClubName)
        put("toClubId", toClubId)
        put("toClubName", toClubName)
        put("isLoan", isLoan)
        put("isBosman", isBosman)
        put("upfrontFeeGbp", upfrontFeeGbp)
        put("installmentFeeGbp", installmentFeeGbp)
        put("sellOnPct", sellOnPct)
        put("npvFeeGbp", npvFeeGbp)
        put("loanWagePct", loanWagePct)
        put("proposedWageWeekly", proposedWageWeekly)
        put("proposedContractYears", proposedContractYears)
        put("promisedRoleVi", promisedRoleVi)
        put("status", status.name)
        put("patienceLeft", patienceLeft)
        put("lastResponseVi", lastResponseVi)
        put("createdEpochDay", createdEpochDay)
        put("isIncomingToUser", isIncomingToUser)
    }

    companion object {
        fun fromJson(o: JSONObject): TransferOffer = TransferOffer(
            id = o.optString("id", ""),
            playerId = o.optInt("playerId", -1),
            playerName = o.optString("playerName", ""),
            positionVi = o.optString("positionVi", ""),
            age = o.optInt("age", 22),
            ca = o.optInt("ca", 80),
            pa = o.optInt("pa", 90),
            fromClubId = o.optInt("fromClubId", -1),
            fromClubName = o.optString("fromClubName", ""),
            toClubId = o.optInt("toClubId", -1),
            toClubName = o.optString("toClubName", ""),
            isLoan = o.optBoolean("isLoan", false),
            isBosman = o.optBoolean("isBosman", false),
            upfrontFeeGbp = o.optInt("upfrontFeeGbp", 0),
            installmentFeeGbp = o.optInt("installmentFeeGbp", 0),
            sellOnPct = o.optInt("sellOnPct", 0),
            npvFeeGbp = o.optInt("npvFeeGbp", 0),
            loanWagePct = o.optInt("loanWagePct", 50),
            proposedWageWeekly = o.optInt("proposedWageWeekly", 0),
            proposedContractYears = o.optInt("proposedContractYears", 3),
            promisedRoleVi = o.optString("promisedRoleVi", "Đá chính"),
            status = runCatching { TransferOfferStatus.valueOf(o.optString("status", "PENDING_CLUB")) }
                .getOrDefault(TransferOfferStatus.PENDING_CLUB),
            patienceLeft = o.optInt("patienceLeft", 3),
            lastResponseVi = o.optString("lastResponseVi", ""),
            createdEpochDay = o.optInt("createdEpochDay", 0),
            isIncomingToUser = o.optBoolean("isIncomingToUser", false)
        )
    }
}

data class CompletedTransferRecord(
    val id: String,
    val playerId: Int,
    val playerName: String,
    val positionVi: String,
    val age: Int,
    val fromClubId: Int,
    val fromClubName: String,
    val toClubId: Int,
    val toClubName: String,
    val feeGbp: Int,
    val isLoan: Boolean,
    val isBosman: Boolean,
    val dateLabelVi: String,
    val epochDay: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("playerId", playerId)
        put("playerName", playerName)
        put("positionVi", positionVi)
        put("age", age)
        put("fromClubId", fromClubId)
        put("fromClubName", fromClubName)
        put("toClubId", toClubId)
        put("toClubName", toClubName)
        put("feeGbp", feeGbp)
        put("isLoan", isLoan)
        put("isBosman", isBosman)
        put("dateLabelVi", dateLabelVi)
        put("epochDay", epochDay)
    }

    companion object {
        fun fromJson(o: JSONObject): CompletedTransferRecord = CompletedTransferRecord(
            id = o.optString("id", ""),
            playerId = o.optInt("playerId", -1),
            playerName = o.optString("playerName", ""),
            positionVi = o.optString("positionVi", ""),
            age = o.optInt("age", 22),
            fromClubId = o.optInt("fromClubId", -1),
            fromClubName = o.optString("fromClubName", ""),
            toClubId = o.optInt("toClubId", -1),
            toClubName = o.optString("toClubName", ""),
            feeGbp = o.optInt("feeGbp", 0),
            isLoan = o.optBoolean("isLoan", false),
            isBosman = o.optBoolean("isBosman", false),
            dateLabelVi = o.optString("dateLabelVi", ""),
            epochDay = o.optInt("epochDay", 0)
        )
    }
}

data class TransferMarketState(
    var userBudgetGbp: Long = -1L,
    val offers: MutableList<TransferOffer> = mutableListOf(),
    val history: MutableList<CompletedTransferRecord> = mutableListOf()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("userBudgetGbp", userBudgetGbp)
        val oArr = JSONArray()
        offers.forEach { oArr.put(it.toJson()) }
        put("offers", oArr)
        val hArr = JSONArray()
        history.forEach { hArr.put(it.toJson()) }
        put("history", hArr)
    }

    companion object {
        fun fromJson(o: JSONObject): TransferMarketState {
            val offs = mutableListOf<TransferOffer>()
            o.optJSONArray("offers")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { offs.add(TransferOffer.fromJson(it)) }
            }
            val hist = mutableListOf<CompletedTransferRecord>()
            o.optJSONArray("history")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { hist.add(CompletedTransferRecord.fromJson(it)) }
            }
            return TransferMarketState(
                userBudgetGbp = o.optLong("userBudgetGbp", -1L),
                offers = offs,
                history = hist
            )
        }
    }
}
