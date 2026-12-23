package com.jossephus.chuchu.ui.screens.Dbtop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.data.model.dbtop.DataFreshness
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuCard
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiCommandBand
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.chart.CashflowKpiSummary
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import java.util.Locale

@Composable
internal fun DbtopTopBar(
    freshness: DataFreshness,
    isRefreshing: Boolean,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = ChuColors.current
    // ts=0 (chưa có snapshot) từng bị coi là OFFLINE 2.5e15 giờ. Chưa tải xong
    // thì nói SCANNING, không đoán tuổi của một file chưa tồn tại.
    val ageText = if (isLoading) "SCANNING…" else when (freshness) {
        is DataFreshness.Fresh ->
            if (freshness.ageSeconds < 60) "JUST NOW"
            else "UPDATED ${freshness.ageSeconds / 60}M AGO"
        is DataFreshness.Warning -> "STALE ${freshness.ageSeconds / 60}M AGO"
        is DataFreshness.Dead -> "OFFLINE ${freshness.ageSeconds / 3600}H"
    }
    val tone = if (isLoading) colors.textMuted else when (freshness) {
        is DataFreshness.Fresh -> colors.success
        is DataFreshness.Warning -> colors.warning
        is DataFreshness.Dead -> colors.error
    }
    KohiCommandBand(
        title = "DASHBOARD",
        status = ageText,
        statusColor = tone,
        // Không có nút back trong app (user chốt 16/9): phím/cử chỉ back hệ thống đã lo (BackHandler ở DbtopScreen).
        onBack = null,
        // Tan vao nen theme de khop mau voi vung status bar phia tren —
        // truoc day band xam surface con thanh noti mau background, lo seam.
        containerColor = colors.background,
        // Tiêu đề DASHBOARD to hơn chuẩn (user chốt 17/9: "tăng kích thước chữ dashboard").
        titleSize = 18.sp,
    ) {
        KohiCompactAction(
            label = if (isRefreshing) "…" else "↻",
            onClick = onRefresh,
            enabled = !isRefreshing,
            minHeight = 34.dp,
            contentDescription = if (isRefreshing) "Refreshing dashboard" else "Refresh dashboard",
            modifier = Modifier.widthIn(min = 36.dp),
        )
    }
}

/**
 * Từ bề rộng này (đo BÊN TRONG card, chỗ `BoxWithConstraints` đứng) thì bốn KPI
 * xếp MỘT hàng.
 *
 * Nhãn dài nhất "NET RUN-RATE APR" = 17 ký tự × 7,8dp ≈ 133dp; 4 ô + 3 gap 10dp =
 * 562dp. 27/10: ngưỡng cũ 660dp được so với bề rộng TRONG card nhưng tính như bề
 * rộng pane, lại dựa trên màn trong 853dp — máy thật (vivo X Fold 5, 520dpi) pane
 * 612dp → trong card 566dp, nên bốn ô một hàng chưa bao giờ bật.
 */
private const val KPI_FOUR_UP_MIN_DP = 562f

@Composable
internal fun DashboardSummary(
    netWorth: Double,
    perDay: Double?,
    kpis: CashflowKpiSummary,
    moneyDisplay: MoneyDisplay,
    vndRate: Double,
    loaded: Boolean,
    onCycleMoney: () -> Unit,
) {
    val colors = ChuColors.current

    // 27/9 user: bỏ dòng "OVERVIEW · LIVE YIELD" — card tự nói đủ, đỡ một dải chữ.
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
            // 26/10 (user: "chưa tối ưu cho foldable"): ở màn trong (853dp) hai hàng
            // × hai cột để mỗi ô rộng 416dp cho một số 9 ký tự. Bốn cột trên MỘT
            // hàng khi đủ chỗ — cùng 4 số, nửa chiều cao, mắt đọc một đường ngang.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val fourUp = maxWidth >= KPI_FOUR_UP_MIN_DP.dp
                val netApr = if (loaded) kpis.netRunRateApr else null
                // a = căn ngang của ô; null = mặc định của bố cục hai hàng (alignEnd).
                val cells = listOf<@Composable (Modifier, Alignment.Horizontal?) -> Unit>(
                    { m, a ->
                        val modeTag = when (moneyDisplay) {
                            MoneyDisplay.USD -> "USD"
                            MoneyDisplay.VND -> "VND"
                            MoneyDisplay.HIDDEN -> "HIDE"
                        }
                        MetricCell(
                            label = "NET WORTH · $modeTag",
                            value = if (loaded) formatMoney(netWorth, moneyDisplay, vndRate) else "—",
                            color = colors.accent,
                            align = a,
                            modifier = m
                                .clickable(onClickLabel = "Cycle currency display", onClick = onCycleMoney)
                                .semantics { contentDescription = "Net worth $modeTag, tap to cycle currency display" },
                        )
                    },
                    { m, a ->
                        MetricCell(
                            label = "YIELD / DAY",
                            value = perDay?.let { (if (it >= 0 && moneyDisplay != MoneyDisplay.HIDDEN) "+" else "") + formatMoney(it, moneyDisplay, vndRate) } ?: "—",
                            color = when {
                                perDay == null -> colors.textMuted
                                perDay < 0 -> colors.error
                                else -> colors.success
                            },
                            alignEnd = true,
                            align = a,
                            modifier = m,
                        )
                    },
                    { m, a ->
                        MetricCell(
                            label = "NET RUN-RATE APR",
                            value = netApr?.let { String.format(Locale.US, "%s%.1f%%", if (it >= 0) "+" else "", it) } ?: "—",
                            color = when {
                                netApr == null -> colors.textMuted
                                netApr >= 0 -> colors.success
                                else -> colors.error
                            },
                            align = a,
                            modifier = m,
                        )
                    },
                    { m, a ->
                        MetricCell(
                            label = "GROSS APR",
                            value = if (loaded) kpis.grossApr?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—" else "—",
                            color = colors.accent,
                            alignEnd = true,
                            align = a,
                            modifier = m,
                        )
                    },
                )
                if (fourUp) {
                    // 28/10 (user: "dữ liệu hiển thị ko đối xứng"): bốn ô weight(1f) cùng căn
                    // trái → chữ dồn mép trái từng ô, ô cuối chừa một khoảng trống to bên phải.
                    // Giờ ô đầu sát mép trái, ô cuối sát mép phải, hai ô giữa căn giữa, khe giữa
                    // các ô bằng nhau (SpaceBetween) — hai mép card soi gương nhau.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        cells.forEachIndexed { i, cell ->
                            cell(Modifier, when (i) {
                                0 -> Alignment.Start
                                cells.lastIndex -> Alignment.End
                                else -> Alignment.CenterHorizontally
                            })
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            cells[0](Modifier, null)
                            cells[1](Modifier, null)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            cells[2](Modifier.weight(1f), null)
                            cells[3](Modifier.weight(1f), null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MetricCell(
    label: String,
    value: String,
    color: Color,
    alignEnd: Boolean = false,
    modifier: Modifier = Modifier,
    align: Alignment.Horizontal? = null,
) {
    val type = ChuTypography.current
    val colors = ChuColors.current
    Column(
        modifier = modifier,
        horizontalAlignment = align ?: if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        ChuText(label, style = type.labelSmall, color = colors.textMuted, maxLines = 1)
        ChuText(
            value,
            style = type.title.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.Bold,
            ),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DashboardViewBand(
    selected: DbtopGroup,
    onSelect: (DbtopGroup) -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // 26/9: băng tab 5 ô weight(1f) — ngoặc [ ] + đệm 6/khe 6 ăn ~50% bề rộng ô, chữ 5 ký tự
    // ("WATCH"/"SPEND") bị "…" trên máy 360px (user chọn phương án A, mock proto-subtabs.html).
    // Bỏ ngoặc (tab đang chọn đã có nền Filled làm dấu), đệm 6→2, khe 6→4.
    // 17/10 (user: "các box căn kích thước khớp lề, đừng lởm chởm"): đệm ngang 6 → 10dp
    // = đúng lưới lề của card summary/insights + band trên, các mép hộp thẳng hàng.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DbtopGroup.entries.forEach { view ->
            val active = selected == view
            ChuButton(
                onClick = { onSelect(view) },
                variant = if (active) ChuButtonVariant.Filled else ChuButtonVariant.Ghost,
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 3.dp),
                minHeight = 36.dp,
                modifier = Modifier.weight(1f),
            ) {
                ChuText(
                    view.tab,
                    // Tab dashboard to hơn (user chốt 17/9: "tiêu đề + tab").
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = if (active) colors.onAccent else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
