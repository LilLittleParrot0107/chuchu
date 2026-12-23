package com.jossephus.chuchu.ui.screens.Dbtop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import com.jossephus.chuchu.ui.layout.gridColumns
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.saveable.rememberSaveable
import com.jossephus.chuchu.ui.components.KohiCompactAction
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.data.model.dbtop.DailyYield
import com.jossephus.chuchu.data.model.dbtop.DeFiFormatter
import com.jossephus.chuchu.data.model.dbtop.DayTx
import com.jossephus.chuchu.data.model.dbtop.FlowDay
import com.jossephus.chuchu.data.model.dbtop.flowDayRows
import com.jossephus.chuchu.data.model.dbtop.buildSpendOverview
import com.jossephus.chuchu.data.model.dbtop.currentMonthKey
import com.jossephus.chuchu.data.model.dbtop.FlowState
import com.jossephus.chuchu.data.model.dbtop.SpendingState
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.ChuCard
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiSectionBand
import com.jossephus.chuchu.ui.components.KohiSelectableRow
import com.jossephus.chuchu.ui.components.RemoteLogo
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.components.chart.CashflowEngine
import com.jossephus.chuchu.ui.components.chart.CashflowKpiSummary
import com.jossephus.chuchu.ui.components.chart.NetRateChart
import com.jossephus.chuchu.ui.components.chart.NetRatePoint
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import java.util.Locale
import kotlin.math.abs

/**
 * Hàng TOKENS theo đúng khuôn 2 dòng của GainRow (user chốt proto 27/9 —
 * "đổi TOKENS theo TRENDING/GAINERS"): logo · SYM, dòng 2 = giá trị đang giữ
 * (`hold $…` từ totalUsd, theo chế độ tiền đang chọn), cột phải là vùng liếc số
 * (giá · %24h). 5/10: WATCH gộp TOKENS+GAINERS một trang (WatchlistMergedPane) nên
 * hàng này internal để file explore dùng lại, không còn TokensPane riêng.
 */
@Composable
internal fun WatchlistTokenRow(
    token: WatchlistTokenItem,
    img: String?,
    hold: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    compact: Boolean = false,
    /** false = không vẽ vạch dưới hàng (bubble MONEY gộp vùng). */
    showDivider: Boolean = true,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val pct = token.changePct24h
    val isZero = pct == null || kotlin.math.abs(pct) < 0.05

    KohiSelectableRow(
        selected = false,
        tone = colors.accent,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = if (compact) 4.dp else 6.dp),
        modifier = modifier,
        divider = showDivider,
    ) {
        RemoteLogo(url = img, fallback = "●", tint = colors.accent)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            ChuText(
                token.symbol,
                style = type.label.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // hold = null: ẩn hẳn dòng số đang giữ (6/10 user: riêng BTC không hiện).
            hold?.let {
                ChuText(
                    "hold $it",
                    style = type.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.textMuted,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
            ChuText(
                if (token.price > 0.0) DeFiFormatter.formatTokenPrice(token.price) else "—",
                style = type.label.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.textPrimary,
                maxLines = 1,
            )
            // Cot % 24h (user 27/8) — so voi px24 tu snapshot debank ~24h
            // truoc, KHONG phai pxPrev (gia lan quet truoc, 30 phut).
            ChuText(
                pct?.let {
                    if (kotlin.math.abs(it) < 0.05) "0.0%" else String.format(Locale.US, "%+.1f%%", it)
                } ?: "—",
                style = type.labelSmall.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold,
                ),
                color = when {
                    isZero -> colors.textMuted
                    pct >= 0.05 -> colors.success
                    else -> colors.error
                },
                maxLines = 1,
            )
        }
    }
}

/**
 * Phân vùng NET RATE — từ 26/9 nằm trong tab SPEND (user chốt: "gộp chart vào
 * spend"), không còn tab CHART riêng. Bảng KPI + curve NET WORTH đã lên bảng
 * summary đầu màn nên ở đây chỉ còn chart.
 */
@Composable
internal fun NetRateSection(
    currentPerDay: Double?,
    daily: List<DailyYield>,
    kpis: CashflowKpiSummary,
    ratePoints: List<NetRatePoint>,
    aprFactor: Double? = null,
    hideUsd: Boolean = false,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current

    val perDay = kpis.netRunRatePerDay
    val netColor = if (perDay >= 0) colors.success else colors.error
    val netDayText = if (hideUsd) "••••/D NET" else "${if (perDay >= 0) "+" else "-"}${DeFiFormatter.formatUsd(abs(perDay))}/D NET"
    val baseMeta = when {
        currentPerDay == null && daily.isEmpty() -> "SCAN OFFLINE"
        kpis.burnRatioPct != null -> "$netDayText · BURN ${String.format(Locale.US, "%.0f%%", kpis.burnRatioPct)}"
        else -> netDayText
    }
    val meta = if (kpis.windowDays < CashflowEngine.SPEND_WINDOW_DAYS) "$baseMeta · n=${kpis.windowDays}" else baseMeta
    KohiSectionBand(
        label = "NET RATE · TRAILING · 30D",
        meta = meta,
        containerColor = colors.background,
        accent = netColor,
    )
    ChuCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (ratePoints.isEmpty()) {
                ChuText("NO DAILY YIELD DATA", style = type.bodySmall, color = colors.textMuted)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChuText("▪ YIELD", style = type.labelSmall, color = colors.accent)
                    ChuText("▪ SPEND", style = type.labelSmall, color = colors.accentSecondary)
                    ChuText("╌ GROSS", style = type.labelSmall, color = colors.accent)
                    ChuText("─ NET", style = type.labelSmall, color = netColor)
                }
                NetRateChart(
                    points = ratePoints,
                    grossColor = colors.accent,
                    netColor = netColor,
                    spendColor = colors.accentSecondary,
                    gridColor = colors.border.copy(alpha = 0.4f),
                    textColor = colors.textSecondary,
                    tooltipBg = colors.background.copy(alpha = 0.94f),
                    tooltipText = colors.textPrimary,
                    tooltipBorder = colors.border,
                    aprFactor = aprFactor,
                    hideUsd = hideUsd,
                    height = 168.dp,
                )
            }
        }
    }
}

/**
 * Tab SPENDING — bố cục lưới, không all-time (luật 26/8), không danh sách giao dịch.
 * 22/9 (user chốt "kiểu 2" sau 8 vòng prototype): phần chi tiêu y bản 27/8 — card, lưới BY DAY
 * hai cột, lưới tháng — chỉ đổi ô phải của card thành FLOW · <tháng> (ròng USDC/USDT/USDG của ví
 * chính, dòng nhỏ vào · ra) và tổng năm dời xuống meta dải năm. FLOW là PHÂN VÙNG RIÊNG ở cuối,
 * dải GẤP (user 22/9 tối gọi lại: "có ẩn hiện như lúc trước"); xổ ra là BẢNG ngày · in · out như
 * bản 1.62.3, chạm hàng mở tấm chi tiết ngày cùng khung với tấm vị thế.
 * Chạm ô ngày chi tiêu không làm gì. Chưa có flow.json → ô phải hiện tổng năm, không có phân vùng.
 * 27/9 (user chốt phương án "chart dưới lưới năm" của prototype): lưới BY DAY và lưới tháng đều
 * 4 ô/dòng — ô ngày dùng số rút gọn; chart NET RATE rời đầu tab, xuống dưới lưới năm, ngay trên
 * phân vùng FLOW.
 */
/**
 * Bề rộng tối thiểu một ô lưới SPEND. Ô chứa nhãn ngày/tháng + số tiền rút gọn;
 * 120dp là chỗ đủ cho "$1,234" cộng nhãn mà không phải cắt.
 * 410dp → 3 cột · 853dp → 6 cột.
 */
private const val SPEND_CELL_MIN_W_DP = 120f

@Composable
internal fun SpendingView(
    spending: SpendingState?,
    flow: FlowState? = null,
    moneyDisplay: MoneyDisplay = MoneyDisplay.USD,
    currentPerDay: Double? = null,
    daily: List<DailyYield> = emptyList(),
    kpis: CashflowKpiSummary,
    ratePoints: List<NetRatePoint>,
    aprFactor: Double? = null,
    spendingError: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    if (spending == null) {
        DashboardEmpty(
            text = if (spendingError != null) "FAILED TO LOAD · TAP TO RETRY" else "NO SPENDING DATA (SCAN PENDING)",
            isError = spendingError != null,
            onClick = if (spendingError != null) onRetry else null,
        )
        return
    }
    // Data join nằm trong SpendOverview (thuần, có test); composable chỉ vẽ.
    val nowMonth = currentMonthKey()
    val overview = remember(spending, flow, nowMonth) {
        buildSpendOverview(spending, flow, nowMonth)
    } ?: run {
        DashboardEmpty("NO SPENDING DATA (SCAN PENDING)")
        return
    }
    val flowMonth = overview.currentFlow
    val flowDays = overview.flowDays
    val year = overview.year
    val yearTotal = overview.yearSpendUsd
    val currentMonth = overview.isCurrentMonth
    var flowOpen by rememberSaveable { mutableStateOf(false) }
    // UI toan tieng Anh (nguyen tac app) — thang hien dang JAN..DEC.
    fun monthAbbr(m: String): String =
        MONTH_ABBR.getOrElse((m.substringAfter('-').toIntOrNull() ?: 1) - 1) { m }
    val rate = spending.usdVnd
    val hidden = moneyDisplay == MoneyDisplay.HIDDEN
    val neg = if (hidden) "" else "-"
    val pos = if (hidden) "" else "+"
    fun money(v: Double, compact: Boolean = false, decimals: Int = 2) = formatMoney(v, moneyDisplay, rate, compact, decimals)
    var openDay by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(overview.month) { openDay = null }
    openDay?.let { day ->
        FlowDaySheet(
            day = day,
            rows = remember(day, flow) { flowDayRows(day, flow) },
            hidden = hidden,
            money = { money(it) },
            onDismiss = { openDay = null },
        )
    }

    // 26/10 (user: "sao có 4 cột ở mọi bề rộng"): trước đây `chunked(4)` cứng. Ở
    // màn trong foldable (853dp) 4 cột cho ô 208dp trong khi nội dung cần ~120dp —
    // lãng phí 47% chiều ngang và các số nằm cách xa nhau. Số cột giờ tính từ bề
    // rộng PANE (`BoxWithConstraints`, không phải screenWidthDp — cái đó trả bề
    // rộng cửa sổ, sai khi pane nằm trong layout chia đôi).
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val spendCols = gridColumns(maxWidth - 20.dp, SPEND_CELL_MIN_W_DP.dp, gap = 8.dp)
    val monthRows = overview.months.chunked(spendCols)
    val dayRows = overview.days.chunked(spendCols)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        item(key = "summary") {
            ChuCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MetricCell(
                        label = if (currentMonth) "THIS MONTH" else "AS OF ${monthAbbr(overview.month)}",
                        value = neg + money(overview.monthUsd),
                        color = colors.warning,
                    )
                    if (flowMonth != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            MetricCell(
                                label = "FLOW · ${monthAbbr(overview.month)}",
                                value = if (!hidden && flowMonth.net > 0) "+" + money(flowMonth.net) else money(flowMonth.net),
                                color = if (flowMonth.net >= 0) colors.success else colors.error,
                                alignEnd = true,
                            )
                            Row {
                                ChuText(pos + money(flowMonth.inUsd), style = type.labelSmall, color = colors.success)
                                ChuText(" · ", style = type.labelSmall, color = colors.textMuted)
                                ChuText(neg + money(flowMonth.out), style = type.labelSmall, color = colors.warning)
                            }
                        }
                    } else {
                        MetricCell(
                            label = "YEAR $year",
                            value = neg + money(yearTotal),
                            color = colors.textPrimary,
                            alignEnd = true,
                        )
                    }
                }
            }
        }
        if (dayRows.isNotEmpty()) {
            item(key = "days_band") {
                KohiSectionBand(
                    label = "BY DAY",
                    meta = monthAbbr(overview.month),
                    containerColor = colors.background,
                )
            }
            items(dayRows, key = { row -> "d-" + row.joinToString("|") { it.day } }) { rowDays ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowDays.forEach { cell ->
                        SpendCell(
                            label = cell.day.shortDay(),
                            value = neg + money(cell.usd, compact = true),
                            highlight = false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // 4 ô/dòng (user chốt 27/9): dòng cuối lẻ thì để trống giữ cột thẳng,
                    // không kéo giãn ô.
                    repeat(spendCols - rowDays.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (monthRows.isNotEmpty()) {
            item(key = "year_band") {
                KohiSectionBand(year, meta = neg + money(yearTotal), containerColor = colors.background)
            }
            items(monthRows, key = { row -> "m-" + row.joinToString("|") { it.month } }) { rowMonths ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowMonths.forEach { cell ->
                        val fnet = cell.flow?.net
                        SpendCell(
                            label = monthAbbr(cell.month),
                            value = cell.spendUsd?.let { neg + money(it, compact = true) } ?: "—",
                            highlight = cell.month == nowMonth,
                            modifier = Modifier.weight(1f),
                            // Số thứ hai trong ô là FLOW ròng của tháng (màu +/− tách nó khỏi số
                            // chi). 28/10 user bỏ nhãn "flow " thêm 27/10 — thừa chữ.
                            flow = fnet?.let { (if (it >= 0 && !hidden) "+" else "") + money(it, compact = true) },
                            flowPositive = (fnet ?: 0.0) >= 0,
                        )
                    }
                    repeat(spendCols - rowMonths.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        // Chart NET RATE xuống dưới lưới năm (user chốt 27/9, phương án "chart dưới lưới
        // năm" của prototype): SPEND mở đầu bằng số chi tiêu, chart nằm cuối khu spend.
        item(key = "net_rate") {
            NetRateSection(
                currentPerDay = currentPerDay,
                daily = daily,
                kpis = kpis,
                ratePoints = ratePoints,
                aprFactor = aprFactor,
                hideUsd = hidden,
            )
        }
        if (flowMonth != null) {
            // Phân vùng FLOW: dải gấp, không lặp IN/OUT đã hiện trên summary card.
            item(key = "flow_fold") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .padding(top = 8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 36.dp)
                            .background(colors.surface)
                            .noRippleClickable { flowOpen = !flowOpen }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChuText(
                            (if (flowOpen) "▾ " else "▸ ") + "FLOW · ${monthAbbr(overview.month)}",
                            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.accent,
                        )
                        ChuText(
                            "${flowDays.size} DAYS",
                            style = type.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = colors.textMuted,
                        )
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)))
                }
            }
            if (flowOpen) {
                if (flowDays.isEmpty()) {
                    item(key = "flow_empty") { DashboardHint("no transfers this month yet") }
                } else {
                    item(key = "flow_table") {
                        FlowDayTable(
                            days = flowDays,
                            selected = openDay,
                            hidden = hidden,
                            money = { money(it) },
                            onSelect = { openDay = it },
                        )
                    }
                }
            }
        }
    }
    }

}

/**
 * Bảng FLOW theo ngày (khung bảng 1.62.3, user gọi lại 22/9 tối): một hàng một ngày, IN · OUT căn
 * phải theo cột để quét dọc được; thiếu số ghi "0" mờ giữ cột thẳng; đầu bảng nền surfaceVariant.
 * Chạm hàng mở tấm chi tiết ngày, hàng đang mở nền nhấn nhẹ.
 */
@Composable
private fun FlowDayTable(
    days: List<Pair<String, FlowDay>>,
    selected: String?,
    hidden: Boolean,
    money: (Double) -> String,
    onSelect: (String) -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val numStyle = type.label.copy(
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Bold,
    )

    @Composable
    fun RowScope.Head(text: String) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            ChuText(text, style = type.labelSmall, color = colors.textMuted, maxLines = 1)
        }
    }

    @Composable
    fun RowScope.Num(value: Double, prefix: String, color: Color) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (value <= 0.0) {
                ChuText("0", style = numStyle.copy(fontWeight = FontWeight.Normal), color = colors.textMuted, maxLines = 1)
            } else {
                ChuText((if (hidden) "" else prefix) + money(value), style = numStyle, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .background(colors.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceVariant)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChuText("DAY", style = type.labelSmall, color = colors.textMuted, maxLines = 1, modifier = Modifier.width(44.dp))
            Head("IN")
            Head("OUT")
        }
        days.forEachIndexed { i, (day, fd) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (day == selected) colors.accent.copy(alpha = 0.08f) else Color.Transparent)
                    .noRippleClickable { onSelect(day) }
                    // hàng cao hơn bản 1.62.3 (4dp) — user 22/9 tối: "tăng kích thước mỗi hàng lên xíu"
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText(
                    day.shortDay(),
                    style = type.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    modifier = Modifier.width(44.dp),
                )
                Num(fd.inUsd, "+", colors.success)
                Num(fd.out, "-", colors.warning)
            }
            if (i < days.lastIndex) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)))
            }
        }
    }
}

/**
 * Tấm chi tiết một ngày FLOW — cùng khung với [PositionDetailPane] (user 22/9 tối: "vibe phải giống
 * cái position"): ngày lớn màu accent + dòng phụ, nút CLOSE, section TOTAL (in / out / net) và
 * TRANSFERS (giờ · số có dấu · token) bằng đúng DetailSection/SpecRow của tấm vị thế. Không mũi tên,
 * không đối tác, không chỉ dẫn. Nền tảng: [KohiBottomSheet] (neo đáy, inset đo từ cửa sổ gốc).
 */
@Composable
private fun FlowDaySheet(
    day: String,
    rows: List<DayTx>,
    hidden: Boolean,
    money: (Double) -> String,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // Ngày trên bảng do flow-scan gom theo giờ VN (+07); giờ trong tấm phải cùng
    // múi giờ, nếu không máy đặt UTC sẽ thấy lệch sang ngày hôm trước.
    val clock = remember {
        SimpleDateFormat("HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        }
    }
    val sumIn = rows.filter { it.usd > 0 }.sumOf { it.usd }
    val sumOut = rows.filter { it.usd < 0 }.sumOf { -it.usd }
    val net = sumIn - sumOut
    val pos = if (hidden) "" else "+"
    val neg = if (hidden) "" else "-"
    KohiBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .background(colors.surface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    ChuText(
                        day.shortDay(),
                        style = type.title.copy(fontWeight = FontWeight.Bold),
                        color = colors.accent,
                        maxLines = 1,
                    )
                    ChuText(
                        "FLOW · ${rows.size} TRANSFER" + if (rows.size == 1) "" else "S",
                        style = type.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                KohiCompactAction(label = "CLOSE", onClick = onDismiss, minHeight = 32.dp)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                DetailSection("TOTAL")
                SpecRow("IN", pos + money(sumIn), colors.success)
                SpecRow("OUT", neg + money(sumOut), colors.warning)
                SpecRow(
                    "NET",
                    (if (net >= 0) pos else neg) + money(kotlin.math.abs(net)),
                    if (net >= 0) colors.accent else colors.warning,
                )

                DetailSection("TRANSFERS")
                if (rows.isEmpty()) {
                    ChuText("no transfers", style = type.bodySmall, color = colors.textSecondary)
                }
                rows.forEachIndexed { i, tx ->
                    val inbound = tx.usd >= 0
                    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        SpecRow(
                            label = remember(tx.ts) { clock.format(Date(tx.ts * 1000)) },
                            value = (if (inbound) pos else neg) + money(kotlin.math.abs(tx.usd)) + " " + tx.token,
                            valueColor = if (inbound) colors.success else colors.warning,
                        )
                    }
                    if (i < rows.lastIndex) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.textMuted.copy(alpha = 0.25f)))
                    }
                }
            }
        }
    }
}

private val MONTH_ABBR = arrayOf(
    "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
    "JUL", "AUG", "SEP", "OCT", "NOV", "DEC",
)

/** O luoi chi tieu: label nho tren, so mono dam duoi, vien hairline. */
@Composable
private fun SpendCell(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
    // 2/10 (user): dòng flow ròng tháng — null thì ô gọn như cũ.
    flow: String? = null,
    flowPositive: Boolean = true,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Column(
        modifier = modifier
            .background(colors.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        ChuText(
            label,
            style = type.labelSmall,
            color = if (highlight) colors.warning else colors.textMuted,
            maxLines = 1,
        )
        ChuText(
            value,
            style = type.label.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.Bold,
            ),
            color = if (highlight) colors.warning else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (flow != null) {
            ChuText(
                flow,
                style = type.labelSmall,
                color = if (flowPositive) colors.success else colors.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun DashboardEmpty(
    text: String,
    isError: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = ChuColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        ChuText(
            text,
            style = ChuTypography.current.body,
            color = if (isError) colors.error else colors.textMuted,
        )
    }
}

@Composable
internal fun DashboardHint(text: String) {
    ChuText(
        text,
        style = ChuTypography.current.labelSmall,
        color = ChuColors.current.textMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .background(ChuColors.current.background)
            .padding(horizontal = 11.dp, vertical = 5.dp),
    )
}

/** Ngày "YYYY-MM-DD" gọn "DD/MM" — key lạ ngắn hơn thì giữ nguyên, không crash (30/9 review). */
private fun String.shortDay(): String =
    if (length >= 10) substring(8) + "/" + substring(5, 7) else this
