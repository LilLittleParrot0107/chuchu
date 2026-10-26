package com.jossephus.chuchu.ui.screens.Dbtop

import android.app.Application
import com.jossephus.chuchu.ui.components.KohiBackHandler
import androidx.compose.foundation.background
import com.jossephus.chuchu.ui.layout.windowSizeOf
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import com.jossephus.chuchu.service.agents.BubbleDiag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jossephus.chuchu.data.model.dbtop.DataFreshness
import com.jossephus.chuchu.data.model.dbtop.HealthRisk
import com.jossephus.chuchu.data.model.dbtop.healthRisk
import com.jossephus.chuchu.data.model.explorer.projectRows
import com.jossephus.chuchu.ui.components.DAYS_PER_MONTH
import com.jossephus.chuchu.ui.components.chart.CashflowEngine
import com.jossephus.chuchu.ui.components.LocalDashboardRefined
import com.jossephus.chuchu.ui.components.KohiNoticeBand
import com.jossephus.chuchu.ui.components.KohiSubTabs
import com.jossephus.chuchu.ui.components.rememberTallSafeInsets
import com.jossephus.chuchu.ui.theme.ChuColors
import java.util.Locale

/** dbtop's stacked mobile hierarchy with one selection rail and detail pane. */
@Composable
fun DbtopScreen(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DbtopViewModel = viewModel(
        factory = DbtopViewModel.factory(LocalContext.current.applicationContext as Application),
    ),
) {
    val colors = ChuColors.current
    val haptics = LocalHapticFeedback.current
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    // Khoá Gemini của nút DỊCH trong buzz (27/9) — Settings đổi là sheet nhận ngay.
    val geminiKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    // Lấy từ VM: nó nhích theo MỌI poll, kể cả khi server chết (xem DbtopUiState.nowSec).
    val nowSec = ui.nowSec
    val currentPerDay = ui.currentPerDay(nowSec)
    val selectedRow = ui.state.rows.firstOrNull { it.positionKey() == ui.selectedPositionKey }
    val watchlistItems = remember(ui.state, ui.spending) { ui.state.buildWatchlist(ui.spending?.px24 ?: emptyMap()) }
    // 26/10 (user: "scan token bên dashboard ngỏm"): tab WATCH trống. Logic
    // `buildWatchlist` đã có test chạy trên chính số dư thật và cho ra MON + BTC,
    // nên nếu trên máy vẫn trống thì nguyên nhân nằm ở dữ liệu app NHẬN được, không
    // phải ở phép tính. Dòng log này ghi đúng những con số quyết định kết quả:
    // bao nhiêu row/walletToken/px, và watchlist ra mấy dòng.
    val diagCtx = LocalContext.current
    LaunchedEffect(watchlistItems, ui.state, ui.spending) {
        BubbleDiag.report(
            diagCtx,
            "dbtop-watch",
            detail = "rows=${ui.state.rows.size} wallet=${ui.state.walletTokens.size} " +
                "px=${ui.state.px.size} px24=${ui.spending?.px24?.size ?: -1} " +
                "bench=${ui.state.benchmarks} out=${watchlistItems.size} " +
                "syms=${watchlistItems.joinToString("/") { it.symbol }.take(60)}",
        )
    }
    // Bang summary va chart NET RATE dung CHUNG mot bo so KPI (user chot 26/9):
    // tinh mot lan o day roi truyen xuong, thay vi moi noi tu tinh lai.
    val spendByDay = ui.spending?.byDay ?: emptyMap()
    val capForKpi = ui.state.cap.takeIf { it > 0 }
        ?: ui.state.rows.sumOf { it.cap }.takeIf { it > 0 }
        ?: ui.state.netWorth
    val cashflowPoints = remember(ui.state.daily, spendByDay) {
        CashflowEngine.calculatePoints(ui.state.daily, spendByDay)
    }
    val fallbackSpendPerDay = ui.spending?.monthUsd?.takeIf { it > 0.0 }?.div(DAYS_PER_MONTH) ?: 0.0
    // 3/10 (user): SPEND chỉ 30 ngày — cắt cửa sổ TRƯỚC khi tính trailing để đường
    // dàn chi + yield% đều theo 30d; takeLast an toàn khi history < 30 ngày.
    val windowedPoints = remember(cashflowPoints) { cashflowPoints.takeLast(CashflowEngine.SPEND_WINDOW_DAYS) }
    val ratePoints = remember(windowedPoints, fallbackSpendPerDay) {
        CashflowEngine.calculateRatePoints(windowedPoints, fallbackSpendPerDay = fallbackSpendPerDay)
    }
    // %APR ung voi moi 1 USD/ngay — chinh he so bien truc USD thanh truc APR.
    val aprFactor = remember(capForKpi) { if (capForKpi > 0.0) 365.0 / capForKpi * 100.0 else null }
    // 24/10 (ảnh user: NET RUN-RATE APR +38,0% > GROSS APR 29,3% — vô lý vì net
    // phải nhỏ hơn gross): dùng gross trên CÙNG cửa sổ trailing với net. Trước đây
    // gross lấy trung bình 30 ngày còn net lấy currentPerDay tức thời, nên hai số
    // đo hai thời điểm khác nhau và không so sánh được.
    // grossApr30() vẫn giữ nguyên cho chỗ khác cần khung 30 ngày.
    val gross30Apr = remember(ratePoints, capForKpi, currentPerDay) {
        CashflowEngine.grossAprTrailing(currentPerDay, ratePoints, capForKpi)
    }
    val kpiSummary = remember(capForKpi, currentPerDay, gross30Apr, ratePoints, windowedPoints) {
        CashflowEngine.computeKpis(capForKpi, currentPerDay, gross30Apr, ratePoints.lastOrNull()?.trailSpend, windowedPoints)
    }
    val pagerState = rememberPagerState(initialPage = ui.dashboardPage) { DbtopGroup.PAGE_COUNT }
    val coroutineScope = rememberCoroutineScope()
    // Nhớ sub-tab xem dở của PROJ (user chốt 27/9: chạm BUZZ/FOLLOW/PROJECTS về đúng chỗ
    // đang xem). WATCH từ 5/10 chỉ còn MỘT trang (TOKENS+GAINERS gộp) nên bỏ watchPage.
    var projPage by rememberSaveable { mutableIntStateOf(DbtopGroup.PROJ.firstPage) }
    val currentPage = pagerState.currentPage
    val currentGroup = DbtopGroup.groupOf(currentPage)

    // 5/10 (user: mở app vào dashboard bị "lửng lơ giữa POS và SPEND"): pager là
    // rememberSaveable nên khi app bị kill giữa chừng, nó khôi phục NGUYÊN cả offset
    // đang dở (nửa trang giữa POS và SPEND), còn dashboardPage trong VM thì không lưu
    // → VM mới = 0; hai effect dưới chỉ so currentPage (đã tròn) với VM nên thấy "khớp"
    // và không kéo về → dải nằm lửng lơ mãi. Lần compose đầu: snap offset lẻ về trang
    // hiện tại, kẹp trang lưu từ bản cũ (7→6 trang) và để PAGER làm chuẩn khôi phục —
    // đẩy ngược vào VM thay vì animate về 0.
    LaunchedEffect(Unit) {
        val page = pagerState.currentPage.coerceIn(0, DbtopGroup.PAGE_COUNT - 1)
        if (pagerState.currentPageOffsetFraction != 0f || page != pagerState.currentPage) {
            pagerState.scrollToPage(page)
        }
        if (ui.dashboardPage == 0 && pagerState.currentPage != 0) {
            viewModel.selectPage(pagerState.currentPage)
        }
    }

    // Đồng bộ khi người dùng vuốt xong sang trang khác (settled)
    LaunchedEffect(pagerState.settledPage) {
        val settled = pagerState.settledPage
        when (DbtopGroup.groupOf(settled)) {
            DbtopGroup.PROJ -> projPage = settled
            else -> Unit
        }
        if (ui.dashboardPage != settled) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.selectPage(settled)
        }
    }

    // Đồng bộ khi ViewModel đổi trang từ nguồn ngoài (vd: banner cảnh báo rủi ro)
    LaunchedEffect(ui.dashboardPage) {
        if (pagerState.currentPage != ui.dashboardPage) {
            pagerState.animateScrollToPage(ui.dashboardPage)
        }
    }

    KohiBackHandler {
        if (pagerState.currentPage != 0) {
            coroutineScope.launch {
                pagerState.animateScrollToPage(0)
            }
        } else {
            onClose()
        }
    }
    LifecycleResumeEffect(Unit) {
        viewModel.startPolling()
        onPauseOrDispose { viewModel.stopPolling() }
    }

    CompositionLocalProvider(LocalDashboardRefined provides true) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        // 26/10: một nguồn ngưỡng duy nhất (xem ui/layout/WindowSize.kt).
        val wide = windowSizeOf(maxWidth).isAtLeastMedium
        // 26/10 (user: "app chưa tối ưu cho foldable"): KHÔNG biết ngưỡng 600dp có
        // đúng với máy thật hay không. `bubble-first-frame` chỉ ghi px (1584x2011)
        // mà không ghi dp/density, nên không quy đổi được. Trước khi thiết kế lại
        // layout cho màn mở rộng, phải biết app THẬT SỰ thấy bao nhiêu dp.
        val diagCtx = LocalContext.current
        LaunchedEffect(maxWidth) {
            BubbleDiag.report(
                diagCtx, "dbtop-size",
                detail = "w=${maxWidth.value.toInt()}dp h=${maxHeight.value.toInt()}dp " +
                    "wide=$wide dpi=${diagCtx.resources.displayMetrics.densityDpi} " +
                    "density=${diagCtx.resources.displayMetrics.density}",
            )
        }
        // 30/9: dọc đủ + ngang thoáng (fix dải trống camera không chèn noti).
        val tallInsets = rememberTallSafeInsets()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(tallInsets),
        ) {
            DbtopTopBar(
                freshness = ui.state.freshness(nowSec),
                isRefreshing = ui.isRefreshing,
                isLoading = !ui.everLoaded,
                onRefresh = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.refreshNow()
                },
                onClose = onClose,
            )

            // Lỗi từng bị nuốt: chỉ dùng để tắt banner offline, không hiện ở đâu.
            // Giờ hiện thành dải bấm được để retry; dữ liệu cũ (nếu có) vẫn giữ.
            ui.error?.let { err ->
                KohiNoticeBand(
                    text = (if (ui.everLoaded) "REFRESH FAILED — LAST DATA KEPT" else "SCAN FAILED") +
                        " · " + err.take(120) + " · TAP TO RETRY",
                    color = colors.error,
                    urgent = !ui.everLoaded,
                    modifier = Modifier.clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.refreshNow()
                    },
                )
            }
            if (ui.error == null && ui.everLoaded && ui.state.freshness(nowSec) is DataFreshness.Dead) {
                KohiNoticeBand(
                    text = "SCAN OFFLINE — YIELD AND APR ARE HIDDEN · RESTART DEBANK/RUN.SH",
                    color = colors.error,
                    urgent = true,
                )
            }
            ui.criticalLendingRow?.let { critical ->
                val criticalRisk = healthRisk(critical.health) == HealthRisk.Critical
                KohiNoticeBand(
                    text = (if (criticalRisk) "⚠ CRITICAL" else "⚠ HIGH RISK") +
                        " · ${critical.name} · HF ${String.format(Locale.US, "%.2fx", critical.health ?: 0.0)} · TAP TO VIEW",
                    color = if (criticalRisk) colors.error else colors.warning,
                    modifier = Modifier.clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.selectPage(0)
                        viewModel.togglePosition(critical.positionKey())
                    },
                )
            }

            DashboardSummary(
                netWorth = ui.state.netWorth,
                perDay = currentPerDay,
                kpis = kpiSummary,
                moneyDisplay = ui.moneyDisplay,
                vndRate = ui.spending?.usdVnd ?: 0.0,
                loaded = ui.everLoaded,
                onCycleMoney = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.cycleMoneyDisplay()
                },
            )
            DashboardViewBand(
                selected = currentGroup,
                onSelect = { nextGroup ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    // Coerce đề phòng số trang đã lưu từ bản cũ (29/9 review: pager 8→7).
                    val target = when (nextGroup) {
                        DbtopGroup.POS -> 0
                        DbtopGroup.SPEND -> 1
                        DbtopGroup.WATCH -> DbtopGroup.WATCH.firstPage
                        DbtopGroup.PROJ -> projPage.coerceIn(DbtopGroup.PROJ.pages)
                    }
                    // Bấm tab = tới thẳng trang, KHÔNG lướt (user 27/9); vuốt tay vẫn
                    // đi lần lượt như cũ.
                    coroutineScope.launch {
                        pagerState.scrollToPage(target)
                    }
                },
            )

            // 23/10: dải sub-tab của PROJ đã bị xoá cùng 3 sub-tab cũ (BUZZ/FOLLOW/
            // PROJECTS). PROJ giờ là MỘT trang — bảng dự án duy nhất — nên không còn
            // dải thứ hai nằm dưới tab band.

            // HorizontalPager: vuốt trái/phải đi lần lượt 6 trang — POS · SPEND ·
            // WATCH (tokens + gainers gộp) · BUZZ · FOLLOW · PROJECTS (5/10 gộp WATCH,
            // trước là 7 trang với TOKENS/GAINERS riêng).
            if (!ui.everLoaded) {
                // Chưa có snapshot (cold start / scan đầu lỗi): đừng render
                // "NO POSITIONS" + $0.00 như thể ví thật sự rỗng.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    DashboardEmpty(
                        if (ui.error != null) "NO SNAPSHOT YET — RETRY ABOVE" else "SCANNING…",
                    )
                }
            } else {
            HorizontalPager(
                state = pagerState,
                key = { it },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (page) {
                    0 -> {
                        if (wide) {
                            // Layout Master-Detail tối ưu cho màn hình gập mở rộng của Vivo X Fold 5
                            Row(
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1.1f)
                                        .fillMaxHeight(),
                                ) {
                                    PositionsView(
                                        rows = ui.state.rows,
                                        selectedKey = ui.selectedPositionKey,
                                        showYield = currentPerDay != null,
                                        nowSec = nowSec,
                                        wallet = ui.state.wallet,
                                        onSelect = { row ->
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.togglePosition(row.positionKey())
                                        },
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(colors.surface)
                                        .border(1.dp, colors.border),
                                ) {
                                    if (selectedRow != null) {
                                        PositionDetailPane(
                                            row = selectedRow,
                                            showYield = currentPerDay != null && (selectedRow.expiry == null || selectedRow.expiry > nowSec),
                                            onClose = { viewModel.togglePosition(selectedRow.positionKey()) },
                                            maxHeight = androidx.compose.ui.unit.Dp.Infinity,
                                        )
                                    } else {
                                        YieldInsightPane(
                                            state = ui.state,
                                            currentPerDay = currentPerDay,
                                        )
                                    }
                                }
                            }
                        } else {
                            PositionsView(
                                rows = ui.state.rows,
                                selectedKey = ui.selectedPositionKey,
                                showYield = currentPerDay != null,
                                nowSec = nowSec,
                                wallet = ui.state.wallet,
                                onSelect = { row ->
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.togglePosition(row.positionKey())
                                },
                            )
                        }
                    }
                    1 -> SpendingView(
                        spending = ui.spending,
                        flow = ui.flow,
                        moneyDisplay = ui.moneyDisplay,
                        currentPerDay = currentPerDay,
                        daily = ui.state.daily,
                        kpis = kpiSummary,
                        ratePoints = ratePoints,
                        aprFactor = aprFactor,
                    )
                    DbtopGroup.WATCH.firstPage -> WatchlistMergedPane(
                        items = watchlistItems,
                        explorer = ui.explorer,
                        moneyDisplay = ui.moneyDisplay,
                        vndRate = ui.spending?.usdVnd ?: 0.0,
                    )
                    else -> ProjectsPane(
                        payload = ui.projects,
                        details = ui.explorer?.details ?: emptyMap(),
                        filter = ui.projFilter,
                        onFilter = viewModel::setProjectFilter,
                    )
                    }
                }
            }
        }
    }
    }
}

