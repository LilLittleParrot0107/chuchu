package com.jossephus.chuchu.ui.screens.Dbtop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.data.model.dbtop.DeFiFormatter
import com.jossephus.chuchu.data.model.dbtop.OptionsAdvisorState
import com.jossephus.chuchu.data.model.dbtop.OptionsExecMode
import com.jossephus.chuchu.data.model.dbtop.OptionsOffer
import com.jossephus.chuchu.data.model.dbtop.OptionsOpenPosition
import com.jossephus.chuchu.data.model.dbtop.OptionsSideFilter
import com.jossephus.chuchu.data.model.dbtop.filterOptionOffers
import com.jossephus.chuchu.ui.components.ChuCard
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiSectionBand
import com.jossephus.chuchu.ui.components.KohiSelectableRow
import com.jossephus.chuchu.ui.theme.ChuColorPalette
import com.jossephus.chuchu.ui.theme.ChuColors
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
) {
    val colors = ChuColors.current
    val type = ChuTypography.current

    if (advisor == null || advisor.ts == 0L) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            DashboardEmpty("OPTIONS ADVISOR · SCAN PENDING")
        }
        return
    }

    var selectedOffer by remember { mutableStateOf<OptionsOffer?>(null) }
    var showAllOpen by remember { mutableStateOf(false) }

    val filteredOffers = remember(advisor.offers, sideFilter, expiryFilter, execMode) {
        filterOptionOffers(advisor.offers, sideFilter, expiryFilter, execMode)
    }
    val openPos = advisor.portfolio.openPositions
    val actionableOpen = remember(openPos) { openPos.filter { it.action != "HOLD" } }
    val visibleOpen = if (showAllOpen) openPos else actionableOpen

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        // 1. REGIME & VOL SIGNAL CARD
        item(key = "regime") {
            RegimeVolCard(advisor = advisor, nowSec = nowSec)
        }

        // 2. PORTFOLIO GREEKS & MANAGE ALERTS
        if (openPos.isNotEmpty() || advisor.portfolio.equityUsd > 0) {
            item(key = "manage_band") {
                val alertMeta = if (actionableOpen.isNotEmpty()) "${actionableOpen.size} ACTION" else "${openPos.size} OPEN"
                KohiSectionBand(
                    label = "MANAGE · BOOK GREEKS",
                    meta = alertMeta,
                    containerColor = colors.background,
                    accent = if (actionableOpen.any { it.action == "WATCH" }) colors.warning else colors.accent,
                )
            }
            item(key = "manage_card") {
                ManageBookCard(
                    advisor = advisor,
                    visibleOpen = visibleOpen,
                    totalOpen = openPos.size,
                    showAll = showAllOpen,
                    onToggleShowAll = { showAllOpen = !showAllOpen },
                )
            }
        }

        // 3. OFFERS HEADER + FILTERS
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
                    ChuText(
                        "Không có strike nào khớp bộ lọc hiện tại.",
                        style = type.bodySmall,
                        color = colors.textMuted,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        } else {
            items(filteredOffers, key = { it.id }) { offer ->
                Box(Modifier.padding(horizontal = 10.dp)) {
                    OfferRow(
                        offer = offer,
                        mode = execMode,
                        selected = selectedOffer?.id == offer.id,
                        onClick = { selectedOffer = offer },
                    )
                }
            }
        }
    }

    selectedOffer?.let { offer ->
        KohiBottomSheet(onDismiss = { selectedOffer = null }) {
            OptionOfferDetailSheet(
                offer = offer,
                mode = execMode,
                lotSize = advisor.lotSize,
                onClose = { selectedOffer = null },
            )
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
    val ageText = if (ageMin < 1L) "JUST NOW" else "${ageMin}M AGO"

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
                            .background(sigColor.copy(alpha = 0.16f), RoundedCornerShape(3.dp))
                            .border(1.dp, sigColor.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        ChuText(
                            r.signal.uppercase(Locale.US),
                            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = sigColor,
                        )
                    }
                    ChuText(
                        r.headline.ifBlank { "SCANNING" },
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
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.accent,
                    )
                    ChuText(ageText, style = type.labelSmall, color = colors.textMuted)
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

            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.5f)))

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
                    "RV 7/14D",
                    if (m.rv7d != null && m.rv14d != null) "${m.rv7d.toInt()}/${m.rv14d.toInt()}%" else "—",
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

            // Term structure + Funding chips
            if (advisor.termStructure.isNotEmpty() || m.fundingApr != null) {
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
                                .background(colors.surfaceVariant, RoundedCornerShape(3.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            ChuText(
                                "${t.label} (${String.format(Locale.US, "%.0fd", t.dte)}) · IV ${t.atmIv?.toInt() ?: 0}% · ${t.ivRv?.let { String.format(Locale.US, "%.2f×", it) } ?: "—"}",
                                style = type.labelSmall.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
                                color = tTone,
                                maxLines = 1,
                            )
                        }
                    }
                    m.fundingApr?.let { f ->
                        val fTone = if (abs(f) >= 25.0) colors.warning else colors.textMuted
                        Box(
                            modifier = Modifier
                                .background(colors.surfaceVariant, RoundedCornerShape(3.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            ChuText(
                                String.format(Locale.US, "FUND %+.0f%%/Y", f),
                                style = type.labelSmall.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
                                color = fTone,
                                maxLines = 1,
                            )
                        }
                    }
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
                fontFamily = FontFamily.Monospace,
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
                OptKpiCell(
                    "THETA/D",
                    "+${DeFiFormatter.formatUsd(p.dailyThetaUsd)}",
                    colors.success,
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

            if (visibleOpen.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.5f)))
                visibleOpen.forEach { pos ->
                    val (badgeTxt, badgeTone) = when (pos.action) {
                        "TAKE_PROFIT" -> "CHỐT SỚM" to colors.success
                        "WATCH" -> "CHÚ Ý" to colors.error
                        "EXPIRING" -> "SẮP ĐÁO HẠN" to colors.warning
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
                                .background(badgeTone.copy(alpha = 0.14f), RoundedCornerShape(3.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            ChuText(
                                badgeTxt,
                                style = type.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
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
                    ChuText(
                        if (showAll) "THU GỌN" else "XEM TẤT CẢ ($totalOpen VỊ THẾ)",
                        style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.accent,
                        modifier = Modifier
                            .clickable(onClick = onToggleShowAll)
                            .padding(vertical = 2.dp),
                    )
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
                text = "ALL KỲ",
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
            .background(
                if (selected) tone.copy(alpha = 0.16f) else colors.surface,
                RoundedCornerShape(3.dp),
            )
            .border(
                1.dp,
                if (selected) tone.copy(alpha = 0.65f) else colors.border,
                RoundedCornerShape(3.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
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
    val edgePct = offer.effectiveEdgePct(mode)
    val pctDb = offer.effectivePctDeribit(mode)
    val venue = offer.effectiveVenue(mode)
    val tone = gradeColor(grade, colors)

    val strikeStr = if (abs(offer.strike - offer.strike.toInt()) < 1e-6) {
        offer.strike.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", offer.strike)
    }

    val metricLine = buildList {
        add(String.format(Locale.US, "IV/RV %.2f×", offer.ivRv))
        add(String.format(Locale.US, "EDGE %+.0f%%", edgePct))
        add(String.format(Locale.US, "Δ %.2f", offer.delta))
        if (pctDb != null) add(String.format(Locale.US, "%.0f%% DB", pctDb))
        if (offer.pmFit == "OFFSET") add("OFFSET")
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
                .width(38.dp)
                .background(tone.copy(alpha = 0.14f), RoundedCornerShape(3.dp))
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            ChuText(
                grade,
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                color = tone,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(7.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                ChuText(
                    "${offer.type.uppercase(Locale.US)} @$strikeStr · ${offer.expiryLabel} (${String.format(Locale.US, "%.0fd", offer.dte)})",
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                ChuText(
                    "$score",
                    style = type.labelSmall.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
                    color = tone,
                    maxLines = 1,
                )
            }
            ChuText(
                metricLine,
                style = type.labelSmall.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
                color = if (edgePct > 0) colors.textSecondary else colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
            ChuText(
                String.format(Locale.US, "%.1f%%", apr),
                style = type.label.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold,
                ),
                color = tone,
                maxLines = 1,
            )
            ChuText(
                String.format(Locale.US, "$%.2f · %s", px, venue.uppercase(Locale.US)),
                style = type.labelSmall.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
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
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val grade = offer.effectiveGrade(mode)
    val score = offer.effectiveScore(mode)
    val tone = gradeColor(grade, colors)
    val px = offer.effectivePx(mode)
    val apr = offer.effectiveApr(mode)
    val edgePct = offer.effectiveEdgePct(mode)
    val edgeUsd = px - offer.fairRv
    val pctDb = offer.effectivePctDeribit(mode)

    val strikeStr = if (abs(offer.strike - offer.strike.toInt()) < 1e-6) {
        offer.strike.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", offer.strike)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 560.dp)
            .background(colors.surface)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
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
                    "$grade ($score/100) · ${String.format(Locale.US, "%.1fD LEFT", offer.dte)} · ${mode.label} · ${offer.effectiveVenue(mode).uppercase(Locale.US)}",
                    style = type.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                )
            }
            KohiCompactAction(label = "CLOSE", onClick = onClose)
        }

        if (offer.advice.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tone.copy(alpha = 0.10f), RoundedCornerShape(4.dp))
                    .border(1.dp, tone.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                ChuText(offer.advice, style = type.bodySmall, color = colors.textPrimary)
            }
        }

        DetailSection("PRICING & EDGE (SAU PHÍ)")
        SpecRow("NET PREM", String.format(Locale.US, "$%.3f / %s (~$%,.0f / %d)", px, offer.asset, px * lotSize, lotSize), colors.success)
        SpecRow("FAIR RV", String.format(Locale.US, "$%.3f (tại RV %.1f%%)", offer.fairRv, offer.rvRef))
        SpecRow(
            "NET EDGE",
            String.format(Locale.US, "%+.3f$ (%+.1f%%)", edgeUsd, edgePct),
            if (edgePct > 0) colors.success else colors.error,
        )
        SpecRow("1× APR", String.format(Locale.US, "%.1f%%", apr), tone)
        if (pctDb != null && offer.deribitMid != null) {
            SpecRow("VS DERIBIT", String.format(Locale.US, "%.0f%% mid ($%.3f)", pctDb, offer.deribitMid))
        }
        SpecRow("BREAKEVEN", String.format(Locale.US, "$%.2f (đệm %+.1f%%)", offer.breakeven, offer.beBufferPct))

        DetailSection("VOL & RISK")
        SpecRow("IV / RV", String.format(Locale.US, "%.1f%% / %.1f%% = %.2f×", offer.iv, offer.rvRef, offer.ivRv), tone)
        SpecRow("DELTA", String.format(Locale.US, "%.2f (~%.0f%% xác suất ITM)", offer.delta, offer.delta * 100))
        SpecRow("OTM", String.format(Locale.US, "%.1f%% từ spot", offer.otmPct))
        SpecRow("PM2 FIT", when (offer.pmFit) {
            "OFFSET" -> "OFFSET (bù trừ hướng — nhẹ margin)"
            "STACK" -> "STACK (cùng chiều danh mục hiện tại)"
            else -> "NEUTRAL"
        }, if (offer.pmFit == "OFFSET") colors.success else colors.textPrimary)

        DetailSection("SO SÁNH SÀN (NET SAU PHÍ)")
        SpecRow("DERIVE MKR", String.format(Locale.US, "$%.3f (bid %.2f / ask %.2f)", offer.deriveMakerNet, offer.topBid, offer.topAsk))
        SpecRow("DERIVE TKR", String.format(Locale.US, "$%.3f (depth %d %s)", offer.deriveTakerNet, offer.bidDepth, offer.asset))
        SpecRow("RYSK FIRM", offer.ryskNet?.let { String.format(Locale.US, "$%.3f", it) } ?: "Không có báo giá")
        offer.spreadPct?.let { SpecRow("SPREAD", String.format(Locale.US, "%.1f%%", it)) }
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
