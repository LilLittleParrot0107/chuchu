package com.jossephus.chuchu.ui.screens.Dbtop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.data.model.dbtop.DeFiFormatter
import com.jossephus.chuchu.data.model.dbtop.OptionsAdvisorState
import com.jossephus.chuchu.data.model.dbtop.OptionsExecMode
import com.jossephus.chuchu.data.model.dbtop.OptionsOffer
import com.jossephus.chuchu.data.model.dbtop.OptionsOpenPosition
import com.jossephus.chuchu.data.model.dbtop.OptionsSideFilter
import com.jossephus.chuchu.data.model.dbtop.OptionsStressPoint
import com.jossephus.chuchu.data.model.dbtop.filterOptionOffers
import com.jossephus.chuchu.ui.components.ChuCard
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiSectionBand
import com.jossephus.chuchu.ui.components.KohiSelectableRow
import com.jossephus.chuchu.ui.layout.windowSizeOf
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColorPalette
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuShapes
import com.jossephus.chuchu.ui.theme.ChuTypography
import java.util.Locale
import kotlin.math.abs

/**
 * Tab OPT (thay cho tab PROJ) — Option Edge Scanner & Advisor cho HYPE:
 * 1) Regime & Vol card: đèn tín hiệu (GREEN/YELLOW/RED), IV/RV, Put Skew, Term Structure, Funding.
 * 2) Manage card: Greeks PM2 (Δ / θ / HF / Free Margin) + cảnh báo chốt sớm / áp sát strike.
 * 3) Offer scanner: lọc PUT/CALL · kỳ đáo hạn · MAKER/TAKER, chấm điểm Edge sau phí trên Derive & Rysk.
 */
@Composable
internal fun OptionsAdvisorPane(
    advisor: OptionsAdvisorState?,
    sideFilter: OptionsSideFilter,
    expiryFilter: String?,
    execMode: OptionsExecMode,
    nowSec: Long = System.currentTimeMillis() / 1_000L,
    onSideFilter: (OptionsSideFilter) -> Unit,
    onExpiryFilter: (String?) -> Unit,
    onExecMode: (OptionsExecMode) -> Unit,
    optionsError: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current

    if (advisor == null || advisor.ts == 0L) {
        DashboardEmpty(
            text = if (optionsError != null) "FAILED TO LOAD · TAP TO RETRY" else "OPTIONS ADVISOR · SCAN PENDING",
            isError = optionsError != null,
            onClick = if (optionsError != null) onRetry else null,
        )
        return
    }

    var selectedOfferId by remember { mutableStateOf<String?>(null) }
    var showAllOpen by remember { mutableStateOf(false) }
    var showStress by remember { mutableStateOf(false) }

    val filteredOffers = remember(advisor.offers, sideFilter, expiryFilter, execMode) {
        filterOptionOffers(advisor.offers, sideFilter, expiryFilter, execMode)
    }
    val openPos = advisor.portfolio.openPositions
    val actionableOpen = remember(openPos) { openPos.filter { it.action != "HOLD" } }
    val visibleOpen = if (showAllOpen) openPos else actionableOpen

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = windowSizeOf(maxWidth).isAtLeastMedium
        val selectedOffer = remember(selectedOfferId, filteredOffers, advisor.offers, wide) {
            selectedOfferId?.let { id -> advisor.offers.find { it.id == id } }
                ?: if (wide) filteredOffers.firstOrNull() else null
        }

        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.weight(if (wide) 1.05f else 1f).fillMaxHeight(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                item(key = "regime") {
                    RegimeVolCard(advisor = advisor, nowSec = nowSec)
                }

                if (openPos.isNotEmpty() || advisor.portfolio.equityUsd > 0) {
                    item(key = "manage_band") {
                        val alertMeta = if (actionableOpen.isNotEmpty()) "${actionableOpen.size} ACTION" else "${openPos.size} OPEN"
                        KohiSectionBand(
                            label = "MANAGE · BOOK GREEKS",
                            meta = alertMeta,
                            containerColor = colors.background,
                            accent = if (actionableOpen.any { it.action == "WATCH" }) colors.warning else colors.accent,
                            trailing = {
                                if (advisor.portfolio.stressGrid.isNotEmpty()) {
                                    KohiCompactAction(
                                        label = if (showStress) "STRESS ▴" else "STRESS ▾",
                                        onClick = { showStress = !showStress },
                                        minHeight = 32.dp,
                                    )
                                }
                            },
                        )
                    }
                    item(key = "manage_card") {
                        ManageBookCard(
                            advisor = advisor,
                            visibleOpen = visibleOpen,
                            totalOpen = openPos.size,
                            showAll = showAllOpen,
                            showStress = showStress,
                            onToggleShowAll = { showAllOpen = !showAllOpen },
                        )
                    }
                }

                item(key = "offers_band") {
                    val goodCnt = filteredOffers.count {
                        val g = it.effectiveGrade(execMode)
                        g == "HOT" || g == "GOOD"
                    }
                    KohiSectionBand(
                        label = "OFFERS · ${execMode.label} (${advisor.lotSize} ${advisor.asset})",
                        meta = "$goodCnt +EV / ${filteredOffers.size}",
                        containerColor = colors.background,
                        accent = if (goodCnt > 0) colors.success else colors.textSecondary,
                    )
                }
                item(key = "offers_filters") {
                    OfferFilterBar(
                        advisor = advisor,
                        sideFilter = sideFilter,
                        expiryFilter = expiryFilter,
                        execMode = execMode,
                        onSideFilter = onSideFilter,
                        onExpiryFilter = onExpiryFilter,
                        onExecMode = onExecMode,
                    )
                }

                if (filteredOffers.isEmpty()) {
                    item(key = "offers_empty") {
                        ChuCard(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                ChuText(
                                    "No strikes match current filters.",
                                    style = type.bodySmall,
                                    color = colors.textMuted,
                                )
                                if (sideFilter != OptionsSideFilter.ALL || expiryFilter != null) {
                                    KohiCompactAction(
                                        label = "RESET FILTERS",
                                        onClick = {
                                            onSideFilter(OptionsSideFilter.ALL)
                                            onExpiryFilter(null)
                                        },
                                        minHeight = 32.dp,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    items(filteredOffers, key = { it.id }) { offer ->
                        Box(Modifier.padding(horizontal = 10.dp)) {
                            OfferRow(
                                offer = offer,
                                mode = execMode,
                                selected = selectedOffer?.id == offer.id,
                                onClick = { selectedOfferId = offer.id },
                            )
                        }
                    }
                }
            }

            if (wide) {
                Box(
                    modifier = Modifier
                        .weight(0.95f)
                        .fillMaxHeight()
                        .padding(top = 4.dp, end = 10.dp, bottom = 10.dp),
                ) {
                    if (selectedOffer != null) {
                        OptionOfferDetailSheet(
                            offer = selectedOffer,
                            mode = execMode,
                            lotSize = advisor.lotSize,
                            onClose = { selectedOfferId = null },
                            inline = true,
                        )
                    } else {
                        DashboardEmpty("SELECT AN OFFER")
                    }
                }
            }
        }

        if (!wide) {
            selectedOffer?.let { offer ->
                KohiBottomSheet(onDismiss = { selectedOfferId = null }) {
                    OptionOfferDetailSheet(
                        offer = offer,
                        mode = execMode,
                        lotSize = advisor.lotSize,
                        onClose = { selectedOfferId = null },
                        inline = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun RegimeVolCard(advisor: OptionsAdvisorState, nowSec: Long) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val m = advisor.market
    val r = advisor.regime

    val sigColor = when (r.signal.uppercase(Locale.US)) {
        "GREEN" -> colors.success
        "RED" -> colors.error
        else -> colors.warning
    }
    val ageMin = ((nowSec - advisor.ts).coerceAtLeast(0L)) / 60L
    val ageText = when {
        ageMin < 15L -> null
        ageMin >= 60L -> "${ageMin / 60L}H AGO"
        else -> "${ageMin}M AGO"
    }

    ChuCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Top signal badge + live spot
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .background(sigColor.copy(alpha = 0.16f), ChuShapes.Tag)
                            .border(1.dp, sigColor.copy(alpha = 0.6f), ChuShapes.Tag)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        ChuText(
                            r.signal.uppercase(Locale.US),
                            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = sigColor,
                        )
                    }
                    ChuText(
                        r.headline.ifBlank { "REGIME" },
                        style = type.label.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Column(horizontalAlignment = Alignment.End) {
                    ChuText(
                        "${advisor.asset} ${DeFiFormatter.formatTokenPrice(m.spot)}",
                        style = type.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.accent,
                    )
                    ageText?.let {
                        ChuText(it, style = type.labelSmall, color = colors.textMuted)
                    }
                }
            }

            if (r.detail.isNotBlank()) {
                ChuText(
                    r.detail,
                    style = type.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)))

            // 4-cell Vol Regime KPI row
            val ivRvTone = when {
                (m.ivRv ?: 0.0) >= 1.15 -> colors.success
                (m.ivRv ?: 0.0) >= 1.00 -> colors.warning
                else -> colors.error
            }
            val skewTone = when {
                (m.skew25 ?: 0.0) >= 6.0 -> colors.success
                (m.skew25 ?: 0.0) <= -6.0 -> colors.accent
                else -> colors.textPrimary
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OptKpiCell("ATM IV", m.atmIv?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—", colors.textPrimary, Alignment.Start)
                OptKpiCell(
                    if (m.rvModel != null) m.rvModel else "RV 7/14D",
                    when {
                        m.rvRef != null -> String.format(Locale.US, "%.1f%%", m.rvRef)
                        m.rv7d != null && m.rv14d != null -> "${m.rv7d.toInt()}/${m.rv14d.toInt()}%"
                        else -> "—"
                    },
                    colors.textSecondary,
                    Alignment.CenterHorizontally,
                )
                OptKpiCell("IV / RV", m.ivRv?.let { String.format(Locale.US, "%.2f×", it) } ?: "—", ivRvTone, Alignment.CenterHorizontally)
                OptKpiCell(
                    "PUT SKEW",
                    m.skew25?.let { String.format(Locale.US, "%+.1fv", it) } ?: "—",
                    skewTone,
                    Alignment.End,
                )
            }

            // Term structure + Funding + IV Percentile chips
            if (advisor.termStructure.isNotEmpty() || m.fundingApr != null || m.historySamples > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    advisor.termStructure.forEach { t ->
                        val tTone = when {
                            (t.ivRv ?: 0.0) >= 1.15 -> colors.success
                            (t.ivRv ?: 0.0) >= 1.00 -> colors.warning
                            else -> colors.textSecondary
                        }
                        Box(
                            modifier = Modifier
                                .background(colors.surfaceVariant, ChuShapes.Tag)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            ChuText(
                                "${t.label} (${String.format(Locale.US, "%.0fd", t.dte)}) · IV ${t.atmIv?.let { "${it.toInt()}%" } ?: "—"} · ${t.ivRv?.let { String.format(Locale.US, "%.2f×", it) } ?: "—"}",
                                style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = tTone,
                                maxLines = 1,
                            )
                        }
                    }
                    m.fundingApr?.let { f ->
                        val fTone = if (abs(f) >= 25.0) colors.warning else colors.textMuted
                        Box(
                            modifier = Modifier
                                .background(colors.surfaceVariant, ChuShapes.Tag)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            ChuText(
                                String.format(Locale.US, "FUND %+.0f%%/Y", f),
                                style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = fTone,
                                maxLines = 1,
                            )
                        }
                    }
                    if (m.ivPercentile != null) {
                        val ivpTxt = buildString {
                            append(String.format(Locale.US, "IVP %.0f%%", m.ivPercentile))
                            m.skewZ?.let { append(String.format(Locale.US, " · Z %+.1fσ", it)) }
                        }
                        val ivpTone = when {
                            m.ivPercentile >= 70.0 -> colors.success
                            m.ivPercentile <= 25.0 -> colors.error
                            else -> colors.textSecondary
                        }
                        Box(
                            modifier = Modifier
                                .background(colors.surfaceVariant, ChuShapes.Tag)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            ChuText(
                                ivpTxt,
                                style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = ivpTone,
                                maxLines = 1,
                            )
                        }
                    } else if (m.historySamples > 0) {
                        Box(
                            modifier = Modifier
                                .background(colors.surfaceVariant, ChuShapes.Tag)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            ChuText(
                                "HIST ${m.historySamples}/12H",
                                style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Swing Trigger Strip (chg3d / 30d box tactic signal)
            m.swing?.takeIf { it.label.isNotBlank() }?.let { sw ->
                val swTone = when (sw.tone.uppercase(Locale.US)) {
                    "GREEN" -> colors.success
                    "RED" -> colors.error
                    "YELLOW" -> colors.warning
                    else -> colors.textSecondary
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .background(swTone.copy(alpha = 0.14f), ChuShapes.Tag)
                            .border(1.dp, swTone.copy(alpha = 0.45f), ChuShapes.Tag)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        ChuText(
                            sw.label,
                            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = swTone,
                            maxLines = 1,
                        )
                    }
                    ChuText(
                        sw.note,
                        style = type.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun OptKpiCell(label: String, value: String, tone: Color, align: Alignment.Horizontal) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Column(horizontalAlignment = align) {
        ChuText(label, style = type.labelSmall, color = colors.textMuted, maxLines = 1)
        ChuText(
            value,
            style = type.label.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.Bold,
            ),
            color = tone,
            maxLines = 1,
        )
    }
}

@Composable
private fun ManageBookCard(
    advisor: OptionsAdvisorState,
    visibleOpen: List<OptionsOpenPosition>,
    totalOpen: Int,
    showAll: Boolean,
    showStress: Boolean,
    onToggleShowAll: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val p = advisor.portfolio

    ChuCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Portfolio Greeks summary bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OptKpiCell(
                    "PM2 Δ",
                    String.format(Locale.US, "%+.0f", p.deriveDeltaHype),
                    if (abs(p.deriveDeltaHype) > 150) colors.warning else colors.textPrimary,
                    Alignment.Start,
                )
                val thetaText = if (p.dailyThetaUsd >= 0) {
                    "+${DeFiFormatter.formatUsd(p.dailyThetaUsd)}"
                } else {
                    "-${DeFiFormatter.formatUsd(abs(p.dailyThetaUsd))}"
                }
                OptKpiCell(
                    "THETA/D",
                    thetaText,
                    if (p.dailyThetaUsd >= 0) colors.success else colors.error,
                    Alignment.CenterHorizontally,
                )
                OptKpiCell(
                    "PM2 HF",
                    p.health?.let { String.format(Locale.US, "%.2f×", it) } ?: "—",
                    when {
                        (p.health ?: 9.0) < 1.3 -> colors.error
                        (p.health ?: 9.0) < 1.8 -> colors.warning
                        else -> colors.success
                    },
                    Alignment.CenterHorizontally,
                )
                OptKpiCell(
                    "FREE MGN",
                    DeFiFormatter.formatUsdCompact(p.freeMarginUsd),
                    colors.accent,
                    Alignment.End,
                )
            }

            // Gamma / Daily Breakeven Move + nearest Derive Liquidation strip + Stress Grid toggle
            if (p.dailyBreakevenPct != null || p.liqUpPrice != null || p.liqDownPrice != null || p.stressGrid.isNotEmpty()) {
                val beTone = if ((p.dailyBreakevenPct ?: 9.0) <= 3.5) colors.warning else colors.textSecondary

                // Always surface whichever liquidation side (↑ or ↓) is closer to current spot!
                val showUpLiq = when {
                    p.liqUpPrice != null && p.liqDownPrice != null ->
                        abs(p.liqUpPct ?: 999.0) <= abs(p.liqDownPct ?: 999.0)
                    p.liqUpPrice != null -> true
                    else -> false
                }
                val primaryLiqPrice = if (showUpLiq) p.liqUpPrice else p.liqDownPrice
                val primaryLiqPct = if (showUpLiq) p.liqUpPct else p.liqDownPct
                val primaryLiqArrow = if (showUpLiq) "↑" else "↓"
                val primaryLiqTone = when {
                    abs(primaryLiqPct ?: 99.0) <= 22.0 -> colors.error
                    abs(primaryLiqPct ?: 99.0) <= 32.0 -> colors.warning
                    else -> colors.textSecondary
                }
                val otherLiqArrow = if (showUpLiq) "↓" else "↑"
                val otherLiqPrice = if (showUpLiq) p.liqDownPrice else p.liqUpPrice
                val otherLiqPct = if (showUpLiq) p.liqDownPct else p.liqUpPct

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (p.dailyBreakevenPct != null) {
                        ChuText(
                            String.format(Locale.US, "Γ%.0f · BE±%.1f%%", p.deriveGammaHype, p.dailyBreakevenPct),
                            style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = beTone,
                            maxLines = 1,
                        )
                    }
                    if (primaryLiqPrice != null) {
                        ChuText(
                            String.format(Locale.US, "LIQ%s$%.1f(%+.0f%%)", primaryLiqArrow, primaryLiqPrice, primaryLiqPct ?: 0.0),
                            style = type.labelSmall.copy(
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.Bold,
                            ),
                            color = primaryLiqTone,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (showStress && p.stressGrid.isNotEmpty()) {
                    StressGridBlock(
                        grid = p.stressGrid,
                        hasDeriveEquity = p.equityUsd > 0.0,
                        otherLiqArrow = otherLiqArrow,
                        otherLiqPrice = otherLiqPrice,
                        otherLiqPct = otherLiqPct,
                    )
                }
            }

            if (visibleOpen.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)))
                visibleOpen.forEach { pos ->
                    val (badgeTxt, badgeTone) = when (pos.action) {
                        "TAKE_PROFIT" -> "TAKE PROFIT" to colors.success
                        "WATCH" -> "WATCH" to colors.error
                        "EXPIRING" -> "EXPIRING" to colors.warning
                        else -> "HOLD" to colors.textMuted
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .background(badgeTone.copy(alpha = 0.14f), ChuShapes.Tag)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            ChuText(
                                badgeTxt,
                                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = badgeTone,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            ChuText(
                                "${pos.venue} · ${pos.name} (×${formatQtyCompact(pos.qty)})",
                                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            ChuText(
                                pos.reason,
                                style = type.labelSmall,
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (totalOpen > visibleOpen.size || showAll) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clickable(onClick = onToggleShowAll)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ChuText(
                            if (showAll) "COLLAPSE" else "SHOW ALL ($totalOpen POSITIONS)",
                            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.accent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OfferFilterBar(
    advisor: OptionsAdvisorState,
    sideFilter: OptionsSideFilter,
    expiryFilter: String?,
    execMode: OptionsExecMode,
    onSideFilter: (OptionsSideFilter) -> Unit,
    onExpiryFilter: (String?) -> Unit,
    onExecMode: (OptionsExecMode) -> Unit,
) {
    val colors = ChuColors.current
    val expiries = remember(advisor.termStructure, advisor.offers) {
        (advisor.termStructure.map { it.label } + advisor.offers.map { it.expiryLabel })
            .filter { it.isNotBlank() }
            .distinct()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Execution mode toggle (MAKER / TAKER)
        val isMaker = execMode == OptionsExecMode.MAKER
        FilterPill(
            text = if (isMaker) "⚡ MAKER" else "⚡ TAKER",
            selected = true,
            tone = if (isMaker) colors.accent else colors.warning,
            onClick = { onExecMode(if (isMaker) OptionsExecMode.TAKER else OptionsExecMode.MAKER) },
        )

        Box(Modifier.width(1.dp).height(14.dp).background(colors.border))

        // Side filters
        OptionsSideFilter.entries.forEach { sf ->
            FilterPill(
                text = sf.label,
                selected = sideFilter == sf,
                tone = when (sf) {
                    OptionsSideFilter.PUT -> colors.success
                    OptionsSideFilter.CALL -> colors.accentSecondary
                    OptionsSideFilter.ALL -> colors.accent
                },
                onClick = { onSideFilter(sf) },
            )
        }

        if (expiries.size > 1) {
            Box(Modifier.width(1.dp).height(14.dp).background(colors.border))
            FilterPill(
                text = "ALL EXP",
                selected = expiryFilter == null,
                tone = colors.accent,
                onClick = { onExpiryFilter(null) },
            )
            expiries.forEach { label ->
                FilterPill(
                    text = label,
                    selected = expiryFilter == label,
                    tone = colors.accent,
                    onClick = { onExpiryFilter(if (expiryFilter == label) null else label) },
                )
            }
        }
    }
}

@Composable
private fun FilterPill(text: String, selected: Boolean, tone: Color, onClick: () -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Box(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .background(
                if (selected) tone.copy(alpha = 0.16f) else colors.surface,
                ChuShapes.Tag,
            )
            .border(
                1.dp,
                if (selected) tone.copy(alpha = 0.65f) else colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                ChuShapes.Tag,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        ChuText(
            text,
            style = type.labelSmall.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
            color = if (selected) tone else colors.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun OfferRow(
    offer: OptionsOffer,
    mode: OptionsExecMode,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val grade = offer.effectiveGrade(mode)
    val score = offer.effectiveScore(mode)
    val apr = offer.effectiveApr(mode)
    val px = offer.effectivePx(mode)
    val tailEdgePct = offer.effectiveTailEdgePct(mode)
    val ivRv = offer.effectiveIvRv(mode)
    val venue = offer.effectiveVenue(mode)
    val tone = gradeColor(grade, colors)

    val strikeStr = if (abs(offer.strike - offer.strike.toInt()) < 1e-6) {
        offer.strike.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", offer.strike)
    }

    val isDerive = venue.equals("Derive", ignoreCase = true)
    val metricLine = buildList {
        add(String.format(Locale.US, "IV/RV %.2f×", ivRv))
        add(String.format(Locale.US, "Edge %+.0f%%", tailEdgePct))
        add(String.format(Locale.US, "Δ%.2f", offer.delta))
        if (isDerive && !offer.pm2Valid) {
            add("MARGIN!")
        } else if (isDerive && offer.pmFit == "OFFSET") {
            add("OFFSET")
        }
    }.joinToString(" · ")

    KohiSelectableRow(
        selected = selected,
        tone = tone,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        fillFraction = (score / 100f).coerceIn(0f, 1f),
        fillColor = tone,
    ) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .background(tone.copy(alpha = 0.14f), ChuShapes.Tag)
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            ChuText(
                grade,
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = tone,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(7.dp))
        Column(modifier = Modifier.weight(1f)) {
            ChuText(
                "${offer.type.uppercase(Locale.US)} @$strikeStr · ${offer.expiryLabel} (${String.format(Locale.US, "%.0fd", offer.dte)})",
                style = type.label.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ChuText(
                metricLine,
                style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = if (tailEdgePct > 0) colors.textSecondary else colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
            ChuText(
                String.format(Locale.US, "%.1f%%", apr),
                style = type.label.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold,
                ),
                color = tone,
                maxLines = 1,
            )
            ChuText(
                String.format(Locale.US, "$%.2f · %s", px, venue.uppercase(Locale.US)),
                style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = colors.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OptionOfferDetailSheet(
    offer: OptionsOffer,
    mode: OptionsExecMode,
    lotSize: Int,
    onClose: () -> Unit,
    inline: Boolean = false,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val grade = offer.effectiveGrade(mode)
    val score = offer.effectiveScore(mode)
    val tone = gradeColor(grade, colors)
    val px = offer.effectivePx(mode)
    val apr = offer.effectiveApr(mode)
    val romApr = offer.effectiveRomApr(mode)
    val execIv = offer.effectiveIv(mode)
    val ivRv = offer.effectiveIvRv(mode)
    val venue = offer.effectiveVenue(mode)
    val isDerive = venue.equals("Derive", ignoreCase = true)
    val edgePct = offer.effectiveEdgePct(mode)
    val tailEdgePct = offer.effectiveTailEdgePct(mode)
    val tailEdgeApr = offer.effectiveTailEdgeApr(mode)
    val edgePerDay = offer.effectiveEdgeUsdPerDay(mode)
    val be = offer.effectiveBreakeven(mode)
    val beBuf = offer.effectiveBeBufferPct(mode)
    val adviceTxt = offer.effectiveAdvice(mode)
    val fairRef = offer.fairTail ?: offer.fairRv
    val tailEdgeUsd = px - fairRef
    val pctDb = offer.effectivePctDeribit(mode)

    val strikeStr = if (abs(offer.strike - offer.strike.toInt()) < 1e-6) {
        offer.strike.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", offer.strike)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (inline) Modifier.fillMaxHeight() else Modifier.fillMaxHeight(0.88f))
            .background(colors.surface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Pinned header so CLOSE stays accessible on compact/landscape screens
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                ChuText(
                    "${offer.type.uppercase(Locale.US)} ${offer.asset} @$strikeStr · ${offer.expiryLabel}",
                    style = type.title.copy(fontWeight = FontWeight.Bold),
                    color = tone,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ChuText(
                    "$grade ($score/100) · ${String.format(Locale.US, "%.1fD LEFT", offer.dte)} · ${mode.label} · ${venue.uppercase(Locale.US)}",
                    style = type.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                )
            }
            if (!inline) {
                KohiCompactAction(label = "CLOSE", onClick = onClose, minHeight = 32.dp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (adviceTxt.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tone.copy(alpha = 0.10f), ChuShapes.Tag)
                        .border(1.dp, tone.copy(alpha = CHU_HAIRLINE_ALPHA), ChuShapes.Tag)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    ChuText(adviceTxt, style = type.bodySmall, color = colors.textPrimary)
                }
            }

            DetailSection("PRICING & EDGE (NET)")
            OptSpecRow("NET PREM", String.format(Locale.US, "$%.3f / %s (~$%,.0f / %d)", px, offer.asset, px * lotSize, lotSize), colors.success)
            OptSpecRow("FAIR BS", String.format(Locale.US, "$%.3f (HAR-RV %.1f%%)", offer.fairRv, offer.rvRef))
            offer.fairEmp?.let { fe ->
                val empNote = offer.empItmPct?.let { String.format(Locale.US, " · ITM %.1f%%", it) } ?: ""
                OptSpecRow(
                    "FAIR 365D",
                    String.format(Locale.US, "$%.3f (fat-tail%s)", fe, empNote),
                    if (fe > offer.fairRv * 1.15) colors.warning else colors.textPrimary,
                )
            }
            val edgeSign = if (tailEdgeUsd >= 0) "+" else "-"
            val edgeExtra = buildString {
                tailEdgeApr?.let { append(String.format(Locale.US, " · %+.1f%%/Y", it)) }
                edgePerDay?.let { eDay ->
                    val s = if (eDay >= 0) "+" else "-"
                    append(String.format(Locale.US, " · %s$%.1f/d", s, abs(eDay)))
                }
            }
            OptSpecRow(
                "TAIL EDGE",
                String.format(Locale.US, "%s$%.3f (%+.1f%%%s)", edgeSign, abs(tailEdgeUsd), tailEdgePct, edgeExtra),
                if (tailEdgePct > 0) colors.success else colors.error,
            )
            if (abs(edgePct - tailEdgePct) >= 3.0) {
                OptSpecRow("BS EDGE", String.format(Locale.US, "%+.1f%% (excl. fat-tail)", edgePct), colors.textMuted)
            }
            OptSpecRow("1× APR", String.format(Locale.US, "%.1f%%", apr), tone)
            if (pctDb != null && offer.deribitMid != null) {
                OptSpecRow("VS DERIBIT", String.format(Locale.US, "%.0f%% mid ($%.3f)", pctDb, offer.deribitMid))
            }
            OptSpecRow("BREAKEVEN", String.format(Locale.US, "$%.2f (buf %+.1f%%)", be, beBuf))

            DetailSection("VOL, MARGIN & SIZING")
            val markHint = if (offer.markIv != null && abs(offer.markIv - execIv) >= 1.5) {
                String.format(Locale.US, " (mark %.0f%%)", offer.markIv)
            } else ""
            OptSpecRow("EXEC IV/RV", String.format(Locale.US, "%.1f%% / %.1f%% = %.2f×%s", execIv, offer.rvRef, ivRv, markHint), tone)
            OptSpecRow("DELTA", String.format(Locale.US, "%.2f (~%.0f%% ITM · OTM %.1f%%)", offer.delta, offer.delta * 100, offer.otmPct))
            if (isDerive && offer.deltaImUsd != null) {
                val dIm = offer.deltaImUsd
                val dImFmt = when {
                    dIm < -0.5 -> String.format(Locale.US, "-$%,.0f", abs(dIm))
                    dIm <= 0.5 -> "$0"
                    else -> String.format(Locale.US, "+$%,.0f", dIm)
                }
                val imText = when {
                    !offer.pm2Valid -> "$dImFmt (EXCEEDS FREE MARGIN!)"
                    dIm < -0.5 -> "$dImFmt (REDUCES PM2 MARGIN)"
                    romApr != null -> String.format(Locale.US, "%s / %d · ROM %,.0f%%", dImFmt, lotSize, romApr)
                    else -> String.format(Locale.US, "%s / %d (OFFSET ~0 IM)", dImFmt, lotSize)
                }
                val imColor = when {
                    !offer.pm2Valid -> colors.error
                    dIm <= 100 -> colors.success
                    else -> colors.textPrimary
                }
                OptSpecRow("PM2 ΔIM", imText, imColor)
            }
            if (isDerive) {
                offer.maxSafeQty?.let { safeQ ->
                    OptSpecRow(
                        "MAX SAFE",
                        String.format(Locale.US, "≤ %d %s (Naked · cap 15%% eq)", safeQ, offer.asset),
                        if (safeQ < lotSize) colors.warning else colors.textPrimary,
                    )
                }
            }
            if (isDerive) {
                OptSpecRow("PM2 FIT", when (offer.pmFit) {
                    "OFFSET" -> "OFFSET (reduces margin)"
                    "STACK" -> "STACK (adds book risk)"
                    else -> "NEUTRAL"
                }, if (offer.pmFit == "OFFSET") colors.success else colors.textPrimary)
            }

            if (isDerive && offer.spread != null) {
                val sp = offer.spread
                val wingStr = if (abs(sp.wingStrike - sp.wingStrike.toInt()) < 1e-6) {
                    sp.wingStrike.toInt().toString()
                } else {
                    String.format(Locale.US, "%.1f", sp.wingStrike)
                }
                DetailSection(
                    if (mode == OptionsExecMode.TAKER) "DERIVE CREDIT SPREAD (MAKER SHORT)"
                    else "CREDIT SPREAD (DEFINED RISK)",
                )
                OptSpecRow(
                    "BUY WING",
                    String.format(Locale.US, "%s @%s ($%.3f · %.0f%% prem · depth %d)", offer.type, wingStr, sp.wingAskPx, sp.wingCostPct, sp.wingAskDepth),
                )
                OptSpecRow(
                    "NET PREM",
                    String.format(Locale.US, "$%.3f / %s (~$%,.0f / %d)", sp.netPrem, offer.asset, sp.netPrem * lotSize, lotSize),
                    colors.success,
                )
                OptSpecRow(
                    "MAX LOSS",
                    String.format(Locale.US, "$%,.0f capped (width $%.1f)", sp.maxLossLotUsd, sp.width),
                    colors.accent,
                )
                sp.deltaImUsd?.let { sIm ->
                    val saveStr = sp.imSavedPct?.takeIf { it >= 5 }?.let { String.format(Locale.US, " · -%.0f%% IM", it) } ?: ""
                    val romStr = sp.romApr?.let { String.format(Locale.US, " · ROM %,.0f%%", it) } ?: ""
                    val sImFmt = when {
                        sIm < -0.5 -> String.format(Locale.US, "-$%,.0f", abs(sIm))
                        sIm <= 0.5 -> "$0"
                        else -> String.format(Locale.US, "+$%,.0f", sIm)
                    }
                    OptSpecRow("PM2 SPREAD", "$sImFmt$saveStr$romStr", if (!sp.pm2Valid) colors.error else colors.success)
                }
                sp.maxSafeQty?.let { sSafe ->
                    val boost = offer.maxSafeQty != null && sSafe > offer.maxSafeQty
                    OptSpecRow(
                        "SAFE SIZE",
                        String.format(Locale.US, "≤ %d %s (Spread · defined risk)", sSafe, offer.asset),
                        if (boost) colors.success else colors.textPrimary,
                    )
                }
            }

            DetailSection("VENUE COMPARISON (NET)")
            OptSpecRow("DERIVE MKR", String.format(Locale.US, "$%.3f (bid %.2f / ask %.2f)", offer.deriveMakerNet, offer.topBid, offer.topAsk))
            OptSpecRow("DERIVE TKR", String.format(Locale.US, "$%.3f (depth %d %s)", offer.deriveTakerNet, offer.bidDepth, offer.asset))
            OptSpecRow("RYSK FIRM", offer.ryskNet?.let { String.format(Locale.US, "$%.3f", it) } ?: "No quote")
            offer.spreadPct?.let { OptSpecRow("SPREAD", String.format(Locale.US, "%.1f%%", it)) }
        }
    }
}

@Composable
private fun OptSpecRow(label: String, value: String, valueColor: Color = Color.Unspecified) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val resolved = if (valueColor == Color.Unspecified) colors.textPrimary else valueColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ChuText(
            label,
            style = type.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.width(84.dp).padding(top = 1.dp),
            maxLines = 1,
        )
        ChuText(
            value,
            style = type.body.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = resolved,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StressGridBlock(
    grid: List<OptionsStressPoint>,
    hasDeriveEquity: Boolean,
    otherLiqArrow: String,
    otherLiqPrice: Double?,
    otherLiqPct: Double?,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val shockW = if (hasDeriveEquity) 0.16f else 0.22f
    val spotW = if (hasDeriveEquity) 0.20f else 0.26f
    val pnlW = if (hasDeriveEquity) 0.40f else 0.52f
    val eqW = 0.24f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant.copy(alpha = 0.65f), ChuShapes.Tag)
            .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA), ChuShapes.Tag)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            ChuText("SHOCK", style = type.labelSmall, color = colors.textMuted, modifier = Modifier.weight(shockW))
            ChuText("SPOT", style = type.labelSmall, color = colors.textMuted, modifier = Modifier.weight(spotW))
            Box(Modifier.weight(pnlW), contentAlignment = Alignment.CenterEnd) {
                ChuText(if (hasDeriveEquity) "DERIVE PNL" else "TOTAL PNL", style = type.labelSmall, color = colors.textMuted, maxLines = 1)
            }
            if (hasDeriveEquity) {
                Box(Modifier.weight(eqW), contentAlignment = Alignment.CenterEnd) {
                    ChuText("POST EQ", style = type.labelSmall, color = colors.textMuted, maxLines = 1)
                }
            }
        }
        grid.forEach { pt ->
            val pnlVal = if (hasDeriveEquity) pt.derivePnlUsd else pt.totalPnlUsd
            val pnlTone = when {
                pt.liqBreach -> colors.error
                (pt.derivePnlPct ?: 0.0) <= -20.0 -> colors.error
                (pt.derivePnlPct ?: 0.0) <= -8.0 -> colors.warning
                pnlVal >= 0 -> colors.success
                else -> colors.textSecondary
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText(
                    String.format(Locale.US, "%+d%%", pt.shockPct),
                    style = type.labelSmall.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold),
                    color = if (pt.shockPct > 0) colors.accent else colors.textSecondary,
                    modifier = Modifier.weight(shockW),
                    maxLines = 1,
                )
                ChuText(
                    String.format(Locale.US, "$%.1f", pt.spotShock),
                    style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary,
                    modifier = Modifier.weight(spotW),
                    maxLines = 1,
                )
                val pnlSign = if (pnlVal >= 0) "+" else "-"
                val pnlStr = if (hasDeriveEquity && pt.derivePnlPct != null) {
                    String.format(Locale.US, "%s$%,.0f (%+.0f%%)", pnlSign, abs(pnlVal), pt.derivePnlPct)
                } else {
                    String.format(Locale.US, "%s$%,.0f", pnlSign, abs(pnlVal))
                }
                Box(Modifier.weight(pnlW), contentAlignment = Alignment.CenterEnd) {
                    ChuText(
                        pnlStr,
                        style = type.labelSmall.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold),
                        color = pnlTone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasDeriveEquity) {
                    Box(Modifier.weight(eqW), contentAlignment = Alignment.CenterEnd) {
                        ChuText(
                            if (pt.liqBreach) "LIQ!" else DeFiFormatter.formatUsdCompact(pt.deriveEquityUsd),
                            style = type.labelSmall.copy(
                                fontFeatureSettings = "tnum",
                                fontWeight = if (pt.liqBreach) FontWeight.Bold else FontWeight.Normal,
                            ),
                            color = if (pt.liqBreach) colors.error else colors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        val otherTxt = if (otherLiqPrice != null) {
            String.format(Locale.US, " · Liq %s$%.1f (%+.0f%%)", otherLiqArrow, otherLiqPrice, otherLiqPct ?: 0.0)
        } else ""
        ChuText(
            "Shock IV +10..40%$otherTxt",
            style = type.labelSmall,
            color = colors.textMuted,
            maxLines = 2,
        )
    }
}

private fun gradeColor(grade: String, colors: ChuColorPalette): Color = when (grade.uppercase(Locale.US)) {
    "HOT" -> colors.success
    "GOOD" -> colors.accent
    "FAIR" -> colors.warning
    else -> colors.textMuted
}

private fun formatQtyCompact(q: Double): String =
    if (abs(q - q.toInt()) < 1e-4) q.toInt().toString() else String.format(Locale.US, "%.1f", q)
