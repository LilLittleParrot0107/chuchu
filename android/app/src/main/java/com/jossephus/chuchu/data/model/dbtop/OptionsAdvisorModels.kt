package com.jossephus.chuchu.data.model.dbtop

import kotlinx.serialization.Serializable

/**
 * Payload `options_advisor.json` do `debank/collect/options_advisor.js` (v2) sinh ra mỗi vòng quét:
 * - Black-76 Forward + Execution IV, HAR-YZ RV, 365d Empirical Fat-Tail Fair Value, IVP/Skew Z
 * - Swing Trigger (chg3d / hộp 30d), Portfolio Greeks + Gamma/BE Move + Derive Liq + 6-scenario Stress Grid
 * - Live Derive PM2 marginal IM (ΔIM & ROM APR), Tail-Cap Max Safe Size, và Credit Spread Optimizer.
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
data class OptionsSwingSignal(
    /** BREAKOUT_CAUTION | PUMP_CALL_WINDOW | DUMP_DEEP_PUT | RANGE_NEUTRAL */
    val code: String = "RANGE_NEUTRAL",
    val label: String = "",
    /** RED | GREEN | YELLOW | NEUTRAL */
    val tone: String = "NEUTRAL",
    val chg3d: Double? = null,
    val chg7d: Double? = null,
    val low30d: Double? = null,
    val high30d: Double? = null,
    val range30dPos: Double? = null,
    val note: String = "",
)

@Serializable
data class OptionsMarketSummary(
    val spot: Double = 0.0,
    val chg24h: Double? = null,
    val chg3d: Double? = null,
    val chg7d: Double? = null,
    val swing: OptionsSwingSignal? = null,
    val rv3d: Double? = null,
    val rv7d: Double? = null,
    val rv7dRange: Double? = null,
    val rv14d: Double? = null,
    val rv30d: Double? = null,
    val rvGk7d: Double? = null,
    val rvYz3d: Double? = null,
    val rvYz7d: Double? = null,
    val rvYz14d: Double? = null,
    val rvYz30d: Double? = null,
    val rvYz90d: Double? = null,
    val rvModel: String? = null,
    val empSkew7d: Double? = null,
    val empKurtosis7d: Double? = null,
    val fundingApr: Double? = null,
    val oiUsd: Double? = null,
    val atmIv: Double? = null,
    val rvRef: Double? = null,
    val ivRv: Double? = null,
    val skew25: Double? = null,
    val ivPercentile: Double? = null,
    val ivRank: Double? = null,
    val skewZ: Double? = null,
    val historySamples: Int = 0,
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
    val forward: Double? = null,
    val basisApr: Double? = null,
    val atmIv: Double? = null,
    val put25Iv: Double? = null,
    val call25Iv: Double? = null,
    val skew25: Double? = null,
    val rvRef: Double? = null,
    val ivRv: Double? = null,
)

@Serializable
data class OptionsStressPoint(
    val shockPct: Int = 0,
    val ivShockPct: Int = 0,
    val spotShock: Double = 0.0,
    val derivePnlUsd: Double = 0.0,
    val derivePnlPct: Double? = null,
    val deriveEquityUsd: Double = 0.0,
    val totalPnlUsd: Double = 0.0,
    val liqBreach: Boolean = false,
)

@Serializable
data class OptionsPortfolioSummary(
    val deriveDeltaHype: Double = 0.0,
    val netDeltaHype: Double = 0.0,
    val netDeltaUsd: Double = 0.0,
    val deriveGammaHype: Double = 0.0,
    val netGammaHype: Double = 0.0,
    val dailyBreakevenPct: Double? = null,
    val dailyThetaUsd: Double = 0.0,
    val vegaUsd: Double = 0.0,
    val health: Double? = null,
    val freeMarginUsd: Double = 0.0,
    val equityUsd: Double = 0.0,
    val liqUpPrice: Double? = null,
    val liqUpPct: Double? = null,
    val liqDownPrice: Double? = null,
    val liqDownPct: Double? = null,
    val shortCallNotional: Double = 0.0,
    val shortPutNotional: Double = 0.0,
    val deriveShortCallNtl: Double = 0.0,
    val deriveShortPutNtl: Double = 0.0,
    val stressGrid: List<OptionsStressPoint> = emptyList(),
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
    val closeBidPx: Double? = null,
    val closeAskPx: Double? = null,
    val closeMakerPx: Double? = null,
    val harvestedPct: Double = 0.0,
    val takerHarvestedPct: Double? = null,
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
data class OptionsSpreadSuggestion(
    val wingId: String = "",
    val wingStrike: Double = 0.0,
    val wingAskPx: Double = 0.0,
    val wingAskDepth: Int = 0,
    val wingCostPct: Double = 0.0,
    val netPrem: Double = 0.0,
    val width: Double = 0.0,
    val maxLossLotUsd: Double = 0.0,
    val deltaImUsd: Double? = null,
    val imSavedUsd: Double? = null,
    val imSavedPct: Double? = null,
    val romApr: Double? = null,
    val pm2Valid: Boolean = true,
    val maxSafeQty: Int? = null,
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
    val forward: Double? = null,
    val otmPct: Double = 0.0,
    val delta: Double = 0.0,
    val iv: Double = 0.0,
    val takerIv: Double? = null,
    val markIv: Double? = null,
    val rvRef: Double = 0.0,
    val ivRv: Double = 0.0,
    val takerIvRv: Double? = null,
    val fairRv: Double = 0.0,
    val fairEmp: Double? = null,
    val fairTail: Double? = null,
    val empItmPct: Double? = null,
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
    val deltaImUsd: Double? = null,
    val deltaImPerHype: Double? = null,
    val pm2Valid: Boolean = true,
    val maxSafeQty: Int? = null,
    val bestVenue: String = "Derive",
    val makerPx: Double = 0.0,
    val takerPx: Double = 0.0,
    val netApr: Double = 0.0,
    val takerApr: Double = 0.0,
    val romApr: Double? = null,
    val takerRomApr: Double? = null,
    val edgeUsd: Double = 0.0,
    val edgePct: Double = 0.0,
    val empEdgePct: Double? = null,
    val tailEdgeApr: Double? = null,
    val takerTailEdgeApr: Double? = null,
    val edgeUsdPerDay: Double? = null,
    val takerEdgeUsdPerDay: Double? = null,
    val takerEdgePct: Double = 0.0,
    val takerEmpEdgePct: Double? = null,
    val pctDeribit: Double? = null,
    val takerPctDeribit: Double? = null,
    val breakeven: Double = 0.0,
    val beBufferPct: Double = 0.0,
    val takerBreakeven: Double? = null,
    val takerBeBufferPct: Double? = null,
    val score: Int = 0,
    /** HOT | GOOD | FAIR | SKIP */
    val grade: String = "SKIP",
    val takerScore: Int = 0,
    val takerGrade: String = "SKIP",
    val takerVenue: String = "Derive",
    val spread: OptionsSpreadSuggestion? = null,
    val advice: String = "",
    val takerAdvice: String? = null,
) {
    fun effectiveScore(mode: OptionsExecMode): Int = if (mode == OptionsExecMode.MAKER) score else takerScore
    fun effectiveGrade(mode: OptionsExecMode): String = if (mode == OptionsExecMode.MAKER) grade else takerGrade
    fun effectiveApr(mode: OptionsExecMode): Double = if (mode == OptionsExecMode.MAKER) netApr else takerApr
    fun effectiveRomApr(mode: OptionsExecMode): Double? = if (mode == OptionsExecMode.MAKER) romApr else takerRomApr
    fun effectivePx(mode: OptionsExecMode): Double = if (mode == OptionsExecMode.MAKER) makerPx else takerPx
    fun effectiveIv(mode: OptionsExecMode): Double = if (mode == OptionsExecMode.MAKER) iv else (takerIv ?: iv)
    fun effectiveIvRv(mode: OptionsExecMode): Double = if (mode == OptionsExecMode.MAKER) ivRv else (takerIvRv ?: ivRv)
    fun effectiveEdgePct(mode: OptionsExecMode): Double = if (mode == OptionsExecMode.MAKER) edgePct else takerEdgePct
    fun effectiveTailEdgePct(mode: OptionsExecMode): Double =
        if (mode == OptionsExecMode.MAKER) (empEdgePct ?: edgePct) else (takerEmpEdgePct ?: takerEdgePct)
    fun effectiveTailEdgeApr(mode: OptionsExecMode): Double? =
        if (mode == OptionsExecMode.MAKER) tailEdgeApr else takerTailEdgeApr
    fun effectiveEdgeUsdPerDay(mode: OptionsExecMode): Double? =
        if (mode == OptionsExecMode.MAKER) edgeUsdPerDay else takerEdgeUsdPerDay
    fun effectiveBreakeven(mode: OptionsExecMode): Double =
        if (mode == OptionsExecMode.MAKER) breakeven else (takerBreakeven ?: breakeven)
    fun effectiveBeBufferPct(mode: OptionsExecMode): Double =
        if (mode == OptionsExecMode.MAKER) beBufferPct else (takerBeBufferPct ?: beBufferPct)
    fun effectivePctDeribit(mode: OptionsExecMode): Double? = if (mode == OptionsExecMode.MAKER) pctDeribit else takerPctDeribit
    fun effectiveVenue(mode: OptionsExecMode): String = if (mode == OptionsExecMode.MAKER) bestVenue else takerVenue
    fun effectiveAdvice(mode: OptionsExecMode): String =
        if (mode == OptionsExecMode.MAKER) advice else (takerAdvice?.takeIf { it.isNotBlank() } ?: advice)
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
            .thenByDescending { it.effectiveTailEdgeApr(mode) ?: it.effectiveTailEdgePct(mode) }
            .thenByDescending { it.effectiveApr(mode) },
    )
