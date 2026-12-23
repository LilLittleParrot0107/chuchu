package com.jossephus.chuchu.ui.screens.Dbtop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.data.model.dbtop.DeFiFormatter
import com.jossephus.chuchu.data.model.explorer.ExplorerCoinDetail
import com.jossephus.chuchu.data.model.explorer.ExplorerGain
import com.jossephus.chuchu.data.model.explorer.ExplorerState
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiSelectableRow
import com.jossephus.chuchu.ui.components.RemoteLogo
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColorPalette
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuShapes
import com.jossephus.chuchu.ui.theme.ChuTypography
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Width threshold where WATCH splits into two columns (tokens | gainers).
 * Measured from real Vivo X Fold 5 inner pane (612dp).
 */
internal const val WATCH_TWO_COL_MIN_DP = 600f

@Composable
internal fun WatchlistMergedPane(
    items: List<WatchlistTokenItem>,
    explorer: ExplorerState?,
    moneyDisplay: MoneyDisplay = MoneyDisplay.USD,
    vndRate: Double = 0.0,
    compact: Boolean = false,
    merged: Boolean = false,
    explorerError: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    if (items.isEmpty() && explorer == null) {
        DashboardEmpty(
            text = if (explorerError != null) "FAILED TO LOAD · TAP TO RETRY" else "NO TOKENS IN WATCHLIST",
            isError = explorerError != null,
            onClick = if (explorerError != null) onRetry else null,
        )
        return
    }
    val colors = ChuColors.current
    var gainSheet by remember { mutableStateOf<ExplorerGain?>(null) }
    val gains = explorer?.gain ?: emptyList()
    val heldBySym = remember(explorer?.held) {
        (explorer?.held ?: emptyList()).associateBy { it.sym.uppercase() }
    }
    val imgs = explorer?.imgs ?: emptyMap()
    val listPad = if (merged) PaddingValues(bottom = 8.dp) else PaddingValues(horizontal = 10.dp, vertical = 4.dp)

    @Composable
    fun TokenRow(token: WatchlistTokenItem) {
        val heldCoin = heldBySym[token.symbol.uppercase()]
        WatchlistTokenRow(
            token = token,
            img = imgs[token.symbol],
            hold = if (token.symbol.equals("BTC", ignoreCase = true)) null
            else if (token.totalUsd > 0.0) formatMoney(token.totalUsd, moneyDisplay, vndRate, compact = true)
            else "—",
            onClick = heldCoin?.let { coin -> { gainSheet = coin } },
            compact = compact,
            showDivider = !merged,
        )
    }

    val gainEmptyText = if (explorer == null && explorerError != null) {
        "FAILED TO LOAD · TAP TO RETRY"
    } else if (explorer == null) {
        "NO EXPLORER DATA (SCAN PENDING)"
    } else {
        "NO GAINER DATA · CHECK PIPELINE"
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoCol = maxWidth >= WATCH_TWO_COL_MIN_DP.dp && !merged && !compact
        if (twoCol) {
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 10.dp, end = 6.dp, bottom = 8.dp),
                ) {
                    items(items, key = { "tok:" + it.symbol }) { token -> TokenRow(token) }
                    if (items.isEmpty()) item(key = "empty-tok") { EmptyPane("NO TOKENS IN WATCHLIST") }
                }
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(1.dp)
                        .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
                )
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 6.dp, end = 10.dp, bottom = 8.dp),
                ) {
                    items(gains, key = { "gain:" + (it.asset ?: it.sym) }) { g ->
                        GainRow(gain = g, onClick = { gainSheet = g }, compact = compact, showDivider = true, narrow = true)
                    }
                    if (gains.isEmpty()) {
                        item(key = "gain-empty") {
                            DashboardEmpty(
                                text = gainEmptyText,
                                isError = explorer == null && explorerError != null,
                                onClick = if (explorer == null && explorerError != null) onRetry else null,
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = listPad,
            ) {
                items(items, key = { "tok:" + it.symbol }) { token -> TokenRow(token) }
                if (items.isEmpty()) {
                    item(key = "empty-tok") { EmptyPane("NO TOKENS IN WATCHLIST") }
                }
                if (merged && gains.isNotEmpty() && items.isNotEmpty()) {
                    item(key = "gain-sep") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .height(1.dp)
                                .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
                        )
                    }
                }
                items(gains, key = { "gain:" + (it.asset ?: it.sym) }) { g ->
                    GainRow(gain = g, onClick = { gainSheet = g }, compact = compact, showDivider = !merged)
                }
                if (gains.isEmpty()) {
                    item(key = "empty-gain") {
                        DashboardEmpty(
                            text = gainEmptyText,
                            isError = explorer == null && explorerError != null,
                            onClick = if (explorer == null && explorerError != null) onRetry else null,
                        )
                    }
                }
            }
        }
    }

    gainSheet?.let { g ->
        GainerSheet(gain = g, detail = g.asset?.let { explorer?.coinDetails?.get(it) }, onDismiss = { gainSheet = null })
    }
}

@Composable
private fun GainRow(
    gain: ExplorerGain,
    onClick: () -> Unit,
    compact: Boolean = false,
    showDivider: Boolean = true,
    narrow: Boolean = false,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val line2 = if (compact) {
        null
    } else {
        buildString {
            append("#").append(gain.rank ?: "—")
            append(" · vol ").append(gain.vol24?.let { DeFiFormatter.formatUsdCompact(it) } ?: "—")
            gain.volx?.let { append(" · ").append(String.format(Locale.US, "%.1f", it)).append(if (narrow) "×" else "× avg") }
        }
    }
    KohiSelectableRow(
        selected = false,
        tone = colors.accent,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = if (compact) 4.dp else 6.dp),
        divider = showDivider,
    ) {
        RemoteLogo(url = gain.img, fallback = "◆", tint = colors.accent)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText(
                    gain.sym,
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                if (!compact && !narrow && gain.name.isNotBlank() && !gain.name.equals(gain.sym, ignoreCase = true)) {
                    Spacer(Modifier.width(8.dp))
                    ChuText(
                        gain.name,
                        style = type.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            line2?.let {
                ChuText(
                    it,
                    style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.textMuted,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
            ChuText(
                gain.px?.let { DeFiFormatter.formatTokenPrice(it) } ?: "—",
                style = type.label.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.textPrimary,
                maxLines = 1,
            )
            ChuText(
                gain.chg24?.let { DeFiFormatter.formatPercent(it, decimals = 1) } ?: "—",
                style = type.labelSmall.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold,
                ),
                color = pctColor(gain.chg24, colors),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DetailBullets(label: String, items: List<String>) {
    if (items.isEmpty()) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    SheetSection(label)
    items.forEach { item ->
        ChuText("• $item", style = type.bodySmall, color = colors.textSecondary)
    }
}

@Composable
private fun DetailText(label: String, text: String) {
    if (text.isBlank()) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    SheetSection(label)
    ChuText(text, style = type.bodySmall, color = colors.textSecondary)
}

@Composable
private fun PlayBox(play: String, exit: String) {
    if (play.isBlank() && exit.isBlank()) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(colors.surfaceVariant, ChuShapes.Tag),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(colors.accent))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (play.isNotBlank()) {
                ChuText("PLAY", style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = colors.textMuted)
                ChuText(play, style = type.bodySmall, color = colors.textPrimary)
            }
            if (exit.isNotBlank()) {
                ChuText("EXIT IF", style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = colors.textMuted)
                ChuText(exit, style = type.bodySmall, color = colors.textSecondary)
            }
        }
    }
}

private fun verdictColor(verdict: String?, colors: ChuColorPalette): Color? = when (verdict) {
    "ENTRY" -> colors.success
    "AVOID" -> colors.error
    "WATCH" -> colors.warning
    else -> null
}

@Composable
private fun GainerSheet(
    gain: ExplorerGain,
    detail: ExplorerCoinDetail?,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    KohiBottomSheet(onDismiss = onDismiss) {
        Box(Modifier.fillMaxWidth().heightIn(max = 640.dp).background(colors.surface)) {
            GainerDetail(gain = gain, detail = detail, onClose = onDismiss)
        }
    }
}

@Composable
internal fun GainerDetail(gain: ExplorerGain, detail: ExplorerCoinDetail? = null, onClose: () -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val uriHandler = LocalUriHandler.current
    // Use LocalUriHandler rather than launching an external Intent directly so Bubble windows stay intact.
    fun open(url: String) = runCatching { uriHandler.openUri(url) }
    val numLabel = type.label.copy(fontFeatureSettings = "tnum")
    fun pct(v: Double?) = v?.let { DeFiFormatter.formatPercent(it, decimals = 1) } ?: "—"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteLogo(url = gain.img, fallback = "◆", tint = colors.accent, size = 26.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                ChuText(gain.sym, style = type.title.copy(fontWeight = FontWeight.Bold), color = colors.textPrimary, maxLines = 1)
                if (gain.name.isNotBlank() && !gain.name.equals(gain.sym, ignoreCase = true)) {
                    ChuText(gain.name, style = type.bodySmall, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            KohiCompactAction(label = "CLOSE", onClick = onClose, minHeight = 32.dp)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    ChuText(
                        gain.px?.let { DeFiFormatter.formatTokenPrice(it) } ?: "—",
                        style = type.headline.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold),
                        color = colors.textPrimary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(10.dp))
                    ChuText(
                        pct(gain.chg24),
                        style = numLabel.copy(fontWeight = FontWeight.Bold),
                        color = pctColor(gain.chg24, colors),
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    ChuText("24h", style = type.labelSmall, color = colors.textMuted, modifier = Modifier.padding(bottom = 4.dp))
                }
                Row {
                    ChuText("7d ", style = type.labelSmall, color = colors.textMuted)
                    ChuText(pct(gain.chg7d), style = type.labelSmall.copy(fontFeatureSettings = "tnum"), color = pctColor(gain.chg7d, colors))
                    ChuText("  ·  30d ", style = type.labelSmall, color = colors.textMuted)
                    ChuText(pct(gain.chg30d), style = type.labelSmall.copy(fontFeatureSettings = "tnum"), color = pctColor(gain.chg30d, colors))
                }
                ChuText(
                    buildString {
                        append("#").append(gain.rank ?: "—")
                        gain.mcap?.let { append(" · mcap ").append(DeFiFormatter.formatUsdCompact(it)) }
                        gain.vol24?.let { append(" · vol ").append(DeFiFormatter.formatUsdCompact(it)) }
                        gain.volx?.let { append(String.format(Locale.US, " (%.1f× avg)", it)) }
                    },
                    style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (gain.why.isNotBlank()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .background(colors.surfaceVariant, ChuShapes.Tag),
                ) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(colors.accent))
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ChuText("WHY", style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = colors.textMuted)
                        ChuText(gain.why, style = type.body, color = colors.textPrimary)
                        gain.whyUrl?.takeIf { it.startsWith("http") }?.let { url ->
                            ChuText(
                                "source ↗",
                                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.accent,
                                modifier = Modifier
                                    .noRippleClickable { open(url) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                            )
                        }
                    }
                }
            }

            if (gain.family.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChuText(
                        "SECTOR",
                        style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                        color = colors.textMuted,
                        modifier = Modifier.width(64.dp),
                    )
                    ChuText(gain.family, style = type.bodySmall, color = colors.textSecondary)
                }
            }

            if (detail != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val checked = detail.checkedAt?.let { SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(it * 1000L)) }
                    ChuText(
                        buildString {
                            append(detail.verdict)
                            append(" · confidence ").append((detail.confidence * 100).toInt()).append("%")
                            if (checked != null) append(" · checked ").append(checked)
                        },
                        style = type.label.copy(fontWeight = FontWeight.Bold),
                        color = verdictColor(detail.verdict, colors) ?: colors.textPrimary,
                    )
                    PlayBox(detail.play, detail.exit)
                    DetailText("WHY IT MOVED", detail.why)
                    DetailText("MOMENTUM", detail.sustain)
                    DetailText("WHAT IT IS", detail.summary)
                    DetailBullets("BULL CASE", detail.bull)
                    DetailBullets("RISKS", detail.risks)
                    DetailText("TOKENOMICS", detail.token)
                    DetailBullets("CATALYSTS", detail.catalysts)
                    if (detail.sources.isNotEmpty()) {
                        SheetSection("SOURCES")
                        detail.sources.forEach { source ->
                            ChuText(
                                "↗ " + source.label,
                                style = type.bodySmall,
                                color = colors.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .noRippleClickable { open(source.url) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                            )
                        }
                    }
                }
            }

            gain.asset?.let { asset ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ChuText(
                        "COINGECKO ↗",
                        style = type.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                        color = colors.accent,
                        modifier = Modifier
                            .noRippleClickable { open("https://www.coingecko.com/en/coins/$asset") }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetSection(label: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    ChuText(
        label,
        style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = colors.accent,
        modifier = Modifier.padding(top = 3.dp),
    )
}

@Composable
internal fun EmptyPane(text: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ChuText(text, style = type.labelSmall, color = colors.textMuted)
    }
}

private fun pctColor(value: Double?, colors: ChuColorPalette): Color = when {
    value == null -> colors.textMuted
    value >= 0 -> colors.success
    else -> colors.error
}
