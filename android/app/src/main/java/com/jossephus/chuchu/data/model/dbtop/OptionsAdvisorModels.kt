package com.jossephus.chuchu.data.model.dbtop

import kotlinx.serialization.Serializable

/**
 * Payload `options_advisor.json` do `debank/collect/options_advisor.js` sinh ra mỗi vòng quét:
 * đo VRP (IV/RV), Skew 25Δ, Edge sau phí (Derive Maker/Taker & Rysk vs Fair RV & Deribit Mid),
 * tổng Greeks danh mục và cảnh báo quản trị vị thế đang mở cho tab OPT.
 */
@Serializable
data class OptionsAdvisorState(
    val ts: Long = 0L,
    val asset: String = "HYPE",
    val lotSize: Int = 300,
    val market: OptionsMarketSummary = OptionsMarketSummary(),
    val regime: OptionsRegime = OptionsRegime(),
    val termStructure: List<OptionsTermPoint> = emptyList(),
    val portfolio: OptionsPortfolioSummary = OptionsPortfolioSummary(),
    val offers: List<OptionsOffer> = emptyList(),
)

@Serializable
data class OptionsMarketSummary(
    val spot: Double = 0.0,
    val chg24h: Double? = null,
    val rv3d: Double? = null,
    val rv7d: Double? = null,
    val rv7dRange: Double? = null,
    val rv14d: Double? = null,
    val rv30d: Double? = null,
    val fundingApr: Double? = null,
    val oiUsd: Double? = null,
    val atmIv: Double? = null,
    val rvRef: Double? = null,
    val ivRv: Double? = null,
    val skew25: Double? = null,
    val ryskQuoteAgeSec: Long? = null,
)

@Serializable
data class OptionsRegime(
    /** GREEN | YELLOW | RED */
    val signal: String = "YELLOW",
    val headline: String = "",
    val detail: String = "",
    val hotCount: Int = 0,
    val goodCount: Int = 0,
)

@Serializable
data class OptionsTermPoint(
    val expiry: Long = 0L,
    val ymd: String = "",
    val label: String = "",
    val dte: Double = 0.0,
    val atmIv: Double? = null,
    val put25Iv: Double? = null,
    val call25Iv: Double? = null,
    val skew25: Double? = null,
    val rvRef: Double? = null,
    val ivRv: Double? = null,
)

@Serializable
data class OptionsPortfolioSummary(
    val deriveDeltaHype: Double = 0.0,
    val netDeltaHype: Double = 0.0,
    val netDeltaUsd: Double = 0.0,
    val dailyThetaUsd: Double = 0.0,
    val vegaUsd: Double = 0.0,
    val health: Double? = null,
    val freeMarginUsd: Double = 0.0,
    val equityUsd: Double = 0.0,
    val shortCallNotional: Double = 0.0,
    val shortPutNotional: Double = 0.0,
    val deriveShortCallNtl: Double = 0.0,
    val deriveShortPutNtl: Double = 0.0,
    val openPositions: List<OptionsOpenPosition> = emptyList(),
)

@Serializable
data class OptionsOpenPosition(
    val venue: String = "",
    val name: String = "",
    val type: String = "",
    val strike: Double = 0.0,
    val expiry: Long = 0L,
    val dte: Double = 0.0,
    val qty: Double = 0.0,
    val side: String = "SHORT",
    val entryPx: Double? = null,
    val markPx: Double? = null,
    val harvestedPct: Double = 0.0,
    val bufferPct: Double = 0.0,
    val delta: Double = 0.0,
    val imUsd: Double = 0.0,
    val upnlUsd: Double? = null,
    /** TAKE_PROFIT | WATCH | EXPIRING | HOLD */
    val action: String = "HOLD",
    val reason: String = "",
    val priority: Int = 0,
)

@Serializable
data class OptionsOffer(
    val id: String = "",
    val asset: String = "HYPE",
    val type: String = "", // "Put" or "Call"
    val strike: Double = 0.0,
    val expiry: Long = 0L,
    val expiryLabel: String = "",
    val dte: Double = 0.0,
    val otmPct: Double = 0.0,
    val delta: Double = 0.0,
    val iv: Double = 0.0,
    val rvRef: Double = 0.0,
    val ivRv: Double = 0.0,
    val fairRv: Double = 0.0,
    val deribitMid: Double? = null,
    val topBid: Double = 0.0,
    val topAsk: Double = 0.0,
    val spreadPct: Double? = null,
    val bidDepth: Int = 0,
    val deriveMakerNet: Double = 0.0,
    val deriveTakerNet: Double = 0.0,
    val ryskNet: Double? = null,
    /** OFFSET | NEUTRAL | STACK */
    val pmFit: String = "NEUTRAL",
    val bestVenue: String = "Derive",
    val makerPx: Double = 0.0,
    val takerPx: Double = 0.0,
    val netApr: Double = 0.0,
    val takerApr: Double = 0.0,
    val edgeUsd: Double = 0.0,
    val edgePct: Double = 0.0,
    val takerEdgePct: Double = 0.0,
    val pctDeribit: Double? = null,
    val takerPctDeribit: Double? = null,
    val breakeven: Double = 0.0,
    val beBufferPct: Double = 0.0,
    val score: Int = 0,
    /** HOT | GOOD | FAIR | SKIP */
    val grade: String = "SKIP",
    val takerScore: Int = 0,
    val takerGrade: String = "SKIP",
    val takerVenue: String = "Derive",
    val advice: String = "",
) {
    fun effectiveScore(mode: OptionsExecMode): Int = if (mode == OptionsExecMode.MAKER) score else takerScore
    fun effectiveGrade(mode: OptionsExecMode): String = if (mode == OptionsExecMode.MAKER) grade else takerGrade
    fun effectiveApr(mode: OptionsExecMode): Double = if (mode == OptionsExecMode.MAKER) netApr else takerApr
    fun effectivePx(mode: OptionsExecMode): Double = if (mode == OptionsExecMode.MAKER) makerPx else takerPx
    fun effectiveEdgePct(mode: OptionsExecMode): Double = if (mode == OptionsExecMode.MAKER) edgePct else takerEdgePct
    fun effectivePctDeribit(mode: OptionsExecMode): Double? = if (mode == OptionsExecMode.MAKER) pctDeribit else takerPctDeribit
    fun effectiveVenue(mode: OptionsExecMode): String = if (mode == OptionsExecMode.MAKER) bestVenue else takerVenue
}

enum class OptionsSideFilter(val label: String) {
    ALL("ALL"),
    PUT("PUT"),
    CALL("CALL"),
}

enum class OptionsExecMode(val label: String) {
    MAKER("MAKER"),
    TAKER("TAKER"),
}

fun filterOptionOffers(
    offers: List<OptionsOffer>,
    side: OptionsSideFilter = OptionsSideFilter.ALL,
    expiryLabel: String? = null,
    mode: OptionsExecMode = OptionsExecMode.MAKER,
): List<OptionsOffer> = offers
    .filter { o ->
        val sideOk = when (side) {
            OptionsSideFilter.ALL -> true
            OptionsSideFilter.PUT -> o.type.equals("Put", ignoreCase = true)
            OptionsSideFilter.CALL -> o.type.equals("Call", ignoreCase = true)
        }
        val expOk = expiryLabel == null || o.expiryLabel == expiryLabel
        sideOk && expOk
    }
    .sortedWith(
        compareByDescending<OptionsOffer> { it.effectiveScore(mode) }
            .thenByDescending { it.effectiveEdgePct(mode) }
            .thenByDescending { it.effectiveApr(mode) },
    )
