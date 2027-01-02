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

data class TransferInstallmentPlan(
    val id: String,
    val playerId: Int,
    val playerName: String,
    val payerClubId: Int,
    val payeeClubId: Int,
    var remainingAmountGbp: Long,
    var remainingMonths: Int,
    val monthlyAmountGbp: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("playerId", playerId)
        put("playerName", playerName)
        put("payerClubId", payerClubId)
        put("payeeClubId", payeeClubId)
        put("remainingAmountGbp", remainingAmountGbp)
        put("remainingMonths", remainingMonths)
        put("monthlyAmountGbp", monthlyAmountGbp)
    }

    companion object {
        fun fromJson(o: JSONObject): TransferInstallmentPlan = TransferInstallmentPlan(
            id = o.optString("id", ""),
            playerId = o.optInt("playerId", -1),
            playerName = o.optString("playerName", ""),
            payerClubId = o.optInt("payerClubId", -1),
            payeeClubId = o.optInt("payeeClubId", -1),
            remainingAmountGbp = o.optLong("remainingAmountGbp", 0L),
            remainingMonths = o.optInt("remainingMonths", 0),
            monthlyAmountGbp = o.optLong("monthlyAmountGbp", 0L)
        )
    }
}

data class SellOnClause(
    val playerId: Int,
    val beneficiaryClubId: Int,
    val currentOwnerClubId: Int,
    val sellOnPct: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("playerId", playerId)
        put("beneficiaryClubId", beneficiaryClubId)
        put("currentOwnerClubId", currentOwnerClubId)
        put("sellOnPct", sellOnPct)
    }

    companion object {
        fun fromJson(o: JSONObject): SellOnClause = SellOnClause(
            playerId = o.optInt("playerId", -1),
            beneficiaryClubId = o.optInt("beneficiaryClubId", -1),
            currentOwnerClubId = o.optInt("currentOwnerClubId", -1),
            sellOnPct = o.optInt("sellOnPct", 0)
        )
    }
}

data class TransferMarketState(
    var userBudgetGbp: Long = -1L,
    val offers: MutableList<TransferOffer> = mutableListOf(),
    val history: MutableList<CompletedTransferRecord> = mutableListOf(),
    val installments: MutableList<TransferInstallmentPlan> = mutableListOf(),
    val sellOnClauses: MutableList<SellOnClause> = mutableListOf(),
    val aiClubBudgetsGbp: MutableMap<Int, Long> = mutableMapOf()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("userBudgetGbp", userBudgetGbp)
        val oArr = JSONArray()
        offers.forEach { oArr.put(it.toJson()) }
        put("offers", oArr)
        val hArr = JSONArray()
        history.forEach { hArr.put(it.toJson()) }
        put("history", hArr)
        val iArr = JSONArray()
        installments.forEach { iArr.put(it.toJson()) }
        put("installments", iArr)
        val sArr = JSONArray()
        sellOnClauses.forEach { sArr.put(it.toJson()) }
        put("sellOnClauses", sArr)
        val bObj = JSONObject()
        aiClubBudgetsGbp.forEach { (k, v) -> bObj.put(k.toString(), v) }
        put("aiClubBudgetsGbp", bObj)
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
            val insts = mutableListOf<TransferInstallmentPlan>()
            o.optJSONArray("installments")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { insts.add(TransferInstallmentPlan.fromJson(it)) }
            }
            val sellOns = mutableListOf<SellOnClause>()
            o.optJSONArray("sellOnClauses")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { sellOns.add(SellOnClause.fromJson(it)) }
            }
            val aiBudgets = mutableMapOf<Int, Long>()
            o.optJSONObject("aiClubBudgetsGbp")?.let { bObj ->
                val keys = bObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val cid = k.toIntOrNull() ?: continue
                    aiBudgets[cid] = bObj.optLong(k, 0L)
                }
            }
            return TransferMarketState(
                userBudgetGbp = o.optLong("userBudgetGbp", -1L),
                offers = offs,
                history = hist,
                installments = insts,
                sellOnClauses = sellOns,
                aiClubBudgetsGbp = aiBudgets
            )
        }
    }
}
