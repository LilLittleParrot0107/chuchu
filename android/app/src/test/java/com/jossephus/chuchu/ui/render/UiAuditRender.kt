package com.jossephus.chuchu.ui.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import com.jossephus.chuchu.data.model.dbtop.DataFreshness
import com.jossephus.chuchu.data.model.dbtop.DbtopJson
import com.jossephus.chuchu.data.model.dbtop.DbtopState
import com.jossephus.chuchu.data.model.dbtop.FlowState
import com.jossephus.chuchu.data.model.dbtop.SpendingState
import com.jossephus.chuchu.data.model.explorer.ExplorerState
import com.jossephus.chuchu.data.model.explorer.ProjectsPayload
import com.jossephus.chuchu.data.model.machine.derive
import com.jossephus.chuchu.data.model.machine.parseMachineSnapshot
import com.jossephus.chuchu.ui.components.KohiNavShell
import com.jossephus.chuchu.ui.components.KohiTab
import com.jossephus.chuchu.ui.layout.windowSizeOf
import com.jossephus.chuchu.ui.components.chart.CashflowEngine
import com.jossephus.chuchu.ui.screens.Dbtop.DashboardSummary
import com.jossephus.chuchu.ui.screens.Dbtop.DashboardViewBand
import com.jossephus.chuchu.ui.screens.Dbtop.DbtopGroup
import com.jossephus.chuchu.ui.screens.Dbtop.DbtopTopBar
import com.jossephus.chuchu.ui.screens.Dbtop.DbtopUiState
import com.jossephus.chuchu.ui.screens.Dbtop.MoneyDisplay
import com.jossephus.chuchu.ui.screens.Dbtop.PositionDetailPane
import com.jossephus.chuchu.ui.screens.Dbtop.PositionsView
import com.jossephus.chuchu.ui.screens.Dbtop.PositionsWide
import com.jossephus.chuchu.ui.screens.Dbtop.ProjectFilter
import com.jossephus.chuchu.ui.screens.Dbtop.ProjectsPane
import com.jossephus.chuchu.ui.screens.Dbtop.SpendingView
import com.jossephus.chuchu.ui.screens.Dbtop.WatchlistMergedPane
import com.jossephus.chuchu.ui.screens.Dbtop.YieldInsightPane
import com.jossephus.chuchu.ui.screens.Dbtop.buildWatchlist
import com.jossephus.chuchu.ui.screens.Dbtop.positionKey
import com.jossephus.chuchu.ui.screens.Files.MachineUiState
import com.jossephus.chuchu.ui.screens.Queue.ChatPage
import com.jossephus.chuchu.ui.screens.Queue.ChatUiState
import com.jossephus.chuchu.ui.screens.Queue.QueueScreen
import com.jossephus.chuchu.ui.screens.Queue.QueueState
import com.jossephus.chuchu.ui.screens.Queue.QueueUiState
import com.jossephus.chuchu.ui.screens.Queue.withFreshPage
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.dp
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Chụp TOÀN MÀN tab CHAT và DASHBOARD bằng DỮ LIỆU THẬT ở đúng kích thước máy user.
 *
 * Kích thước lấy từ log `dbtop-size` app gửi về (27/10): màn ngoài **360×773dp**,
 * màn trong pane dashboard **612dp** (+ rail 64dp = 676dp toàn màn) × 763dp, cả hai
 * 520dpi. `UiRenderTest` cũ chụp 410/853dp — không khớp máy nào.
 *
 * Dữ liệu: `build/ui-audit-data/` (state.json, explorer.json, projects.json,
 * spending.json, flow.json, qstate.json, chat.json, machine.json) — chép từ máy chủ
 * trước khi chạy. Không có thư mục đó thì test tự bỏ qua, nên CI không bị ảnh hưởng.
 * Ảnh ra `build/reports/ui-audit/<tag>/` với tag đọc từ `build/ui-audit-data/TAG`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h773dp-xxhdpi")
class UiAuditRender {

    private val dataDir = File("build/ui-audit-data")
    private val tag = File(dataDir, "TAG").takeIf { it.exists() }?.readText()?.trim().orEmpty().ifBlank { "now" }
    private val outDir = File("build/reports/ui-audit/$tag").apply { mkdirs() }

    private fun data(name: String): String? = File(dataDir, name).takeIf { it.exists() }?.readText()

    private val sizes = listOf(Triple("phone", 360, 773), Triple("fold", 676, 763))

    private val theme: String? by lazy {
        File(dataDir, "THEME").takeIf { it.isFile }?.readText()?.trim()?.ifBlank { null }
    }

    private fun shoot(name: String, widthDp: Int, heightDp: Int, content: @Composable () -> Unit) {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val d = ctx.resources.displayMetrics.density
        val w = (widthDp * d).toInt()
        val h = (heightDp * d).toInt()
        lateinit var view: ComposeView
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().also { act ->
            act.setContentView(ComposeView(act).also { view = it })
            view.setContent {
                // Inspection mode: chart vẽ thẳng trạng thái cuối thay vì frame 0 của animation.
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalInspectionMode provides true) {
                // build/ui-audit-data/THEME = tên theme Ghostty đang dùng trên máy (vd "Banana
                // Blueberry"); thiếu file thì theme mặc định của app.
                ChuTheme(themeName = theme) {
                    Box(Modifier.fillMaxSize().background(ChuColors.current.background)) { content() }
                }
                }
            }
            view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp))
            File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // Huỷ activity NGAY: prefetch của LazyList tự xin frame mới mãi, mà đồng hồ giả
        // của Robolectric không chạy — để activity sống thì `setup()` của ảnh kế tiếp
        // đợi looper rảnh vĩnh viễn (treo 27/10 ở ảnh chat thứ hai).
        view.disposeComposition()
        controller.pause().stop().destroy()
    }

    // ───────────────────────────── DASHBOARD ─────────────────────────────

    private class Dash(
        val state: DbtopState,
        val spending: SpendingState?,
        val flow: FlowState?,
        val explorer: ExplorerState?,
        val projects: ProjectsPayload?,
    )

    private fun dash(): Dash? {
        val st = data("debank_state.json") ?: return null
        return Dash(
            state = DbtopJson.decodeFromString(DbtopState.serializer(), st),
            spending = data("spending_spending.json")?.let { DbtopJson.decodeFromString(SpendingState.serializer(), it) },
            flow = data("spending_flow.json")?.let { DbtopJson.decodeFromString(FlowState.serializer(), it) },
            explorer = data("market_out_explorer.json")?.let { DbtopJson.decodeFromString(ExplorerState.serializer(), it) },
            projects = data("market_out_projects.json")?.let { DbtopJson.decodeFromString(ProjectsPayload.serializer(), it) },
        )
    }

    /** Dựng giống DbtopScreen: shell + top bar + KPI + band + trang [group]. */
    private fun shootDash(group: DbtopGroup, d: Dash, sel: Boolean = false) {
        val ui = DbtopUiState(state = d.state, everLoaded = true, spending = d.spending, flow = d.flow,
            explorer = d.explorer, projects = d.projects, freshness = d.state.freshness())
        val now = d.state.ts.takeIf { it > 0 } ?: (System.currentTimeMillis() / 1000)
        val perDay = ui.currentPerDay(now)
        val cap = d.state.cap.takeIf { it > 0 } ?: d.state.rows.sumOf { it.cap }.takeIf { it > 0 } ?: d.state.netWorth
        val spendByDay = d.spending?.byDay ?: emptyMap()
        val points = CashflowEngine.calculatePoints(d.state.daily, spendByDay).takeLast(CashflowEngine.SPEND_WINDOW_DAYS)
        val fallbackSpend = d.spending?.monthUsd?.takeIf { it > 0.0 }?.div(30.0) ?: 0.0
        val rate = CashflowEngine.calculateRatePoints(points, fallbackSpendPerDay = fallbackSpend)
        val gross = CashflowEngine.grossAprTrailing(perDay, rate, cap)
        val kpis = CashflowEngine.computeKpis(cap, perDay, gross, rate.lastOrNull()?.trailSpend, points)
        val selectedRow = if (sel) d.state.rows.maxByOrNull { it.cap } else null
        for ((label, w, h) in sizes) {
            shoot("dash-${group.tab.lowercase()}${if (sel) "-sel" else ""}-$label", w, h) {
                KohiNavShell(selectedRoute = KohiTab.DASHBOARD.route, onSelect = {}) {
                    com.jossephus.chuchu.ui.components.DashboardTheme {
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                        val wide = windowSizeOf(maxWidth).isAtLeastMedium
                        Column(Modifier.fillMaxSize()) {
                            DbtopTopBar(freshness = d.state.freshness(now), isRefreshing = false, isLoading = false,
                                onRefresh = {}, onClose = {})
                            DashboardSummary(netWorth = d.state.netWorth, perDay = perDay, kpis = kpis,
                                moneyDisplay = MoneyDisplay.USD, vndRate = d.spending?.usdVnd ?: 0.0, loaded = true,
                                onCycleMoney = {})
                            DashboardViewBand(selected = group, onSelect = {})
                            Box(Modifier.fillMaxWidth().weight(1f)) {
                                when (group) {
                                    DbtopGroup.POS -> if (wide) PositionsWide(state = d.state, selectedRow = selectedRow,
                                        selectedKey = selectedRow?.positionKey(), currentPerDay = perDay, nowSec = now, onSelect = {})
                                    else PositionsView(d.state.rows, selectedRow?.positionKey(),
                                        perDay != null, now, d.state.wallet) {}
                                    DbtopGroup.SPEND -> SpendingView(spending = d.spending, flow = d.flow,
                                        currentPerDay = perDay, daily = d.state.daily, kpis = kpis,
                                        ratePoints = rate, aprFactor = if (cap > 0) 365.0 / cap * 100.0 else null)
                                    DbtopGroup.WATCH -> WatchlistMergedPane(
                                        items = d.state.buildWatchlist(d.spending?.px24 ?: emptyMap()),
                                        explorer = d.explorer, vndRate = d.spending?.usdVnd ?: 0.0)
                                    DbtopGroup.PROJ -> ProjectsPane(payload = d.projects,
                                        details = d.explorer?.details ?: emptyMap(), filter = ProjectFilter.ALL)
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    /** Tấm chi tiết từng vị thế ở màn ngoài (360dp), đặt sát đáy như bottom sheet. */
    @Test fun posDetails() {
        val d = dash(); assumeTrue(d != null)
        val now = d!!.state.ts.takeIf { it > 0 } ?: (System.currentTimeMillis() / 1000)
        d.state.rows.forEachIndexed { i, row ->
            shoot("pos-detail-$i", 360, 773) {
                com.jossephus.chuchu.ui.components.DashboardTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                    PositionDetailPane(row = row, showYield = true, onClose = {}, maxHeight = 560.dp)
                }
                }
            }
        }
    }

    /** Cỡ cửa sổ bubble thật (log bubble-first-frame / bubble-resume, density 3.25):
     *  màn ngoài 1068×2038px = 328×627dp, màn trong 1584×2011px = 487×619dp. */
    private val bubbleSizes = listOf(Triple("phone", 328, 627), Triple("fold", 487, 619))

    @Test fun bubbleMoney() {
        val d = dash(); assumeTrue(d != null)
        val ui = DbtopUiState(state = d!!.state, everLoaded = true, spending = d.spending, flow = d.flow,
            explorer = d.explorer, projects = d.projects, freshness = d.state.freshness())
        for ((label, w, h) in bubbleSizes) shoot("bubble-money-$label", w, h) {
            Column(Modifier.fillMaxSize()) {
                com.jossephus.chuchu.ui.bubble.BubbleBand(title = "Money", titleColor = ChuColors.current.textPrimary,
                    segment = "money", unreadSessions = 2, onSegment = {}, onExpand = {})
                com.jossephus.chuchu.ui.bubble.BubbleMoneyLayout(ui, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }

    /** Danh sách chọn phiên (mở khi bấm tên phiên trên dải bubble), đặt sát đáy như sheet. */
    @Test fun bubblePicker() {
        val qs = data("qstate.json"); assumeTrue(qs != null)
        val state = QueueState.parse(qs!!)
        for ((label, w, h) in bubbleSizes) shoot("bubble-picker-$label", w, h) {
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                com.jossephus.chuchu.ui.bubble.BubbleSessionList(state.agents, state.agents.firstOrNull()?.pane, emptyMap(), onPick = {})
            }
        }
    }

    @Test fun bubbleChat() {
        val qs = data("qstate.json"); val cj = data("chat.json")
        assumeTrue(qs != null && cj != null)
        val state = QueueState.parse(qs!!)
        val page = ChatPage.parse(cj!!)
        val chat = ChatUiState(pane = page.pane, name = page.name).withFreshPage(page)
        val agent = state.agents.firstOrNull { it.pane == chat.pane }
        for ((label, w, h) in bubbleSizes) shoot("bubble-chat-$label", w, h) {
            Column(Modifier.fillMaxSize()) {
                com.jossephus.chuchu.ui.bubble.BubbleBand(title = com.jossephus.chuchu.ui.screens.Queue.cleanSessionName(page.name),
                    titleColor = ChuColors.current.accent, segment = "chat", unreadSessions = 2, onSegment = {}, onExpand = {},
                    onTitleClick = {})
                com.jossephus.chuchu.ui.bubble.BubbleChatLayout(
                    chat = chat, chatAgent = agent, agents = state.agents, chatSeen = emptyMap(),
                    chatMessages = com.jossephus.chuchu.ui.screens.Queue.collapseAssistantTurns(chat.messages),
                    fontSize = 14f, listState = androidx.compose.foundation.lazy.rememberLazyListState(),
                    feedback = null, error = null, prompt = "", onPromptChange = {}, onSend = {}, onSwitch = {},
                    onLoadOlder = {}, onAnswerBlocked = {}, onSubmitBlocked = {}, onRetryChat = {}, onRetryState = {},
                    onConsumeFeedback = {}, composerFocus = androidx.compose.ui.focus.FocusRequester(),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }

    /** Tấm chi tiết gainer (27/10 làm lại) — 3 đồng đầu, màn ngoài, đặt sát đáy như sheet. */
    @Test fun gainerDetails() {
        val d = dash(); assumeTrue(d != null)
        d!!.explorer?.gain.orEmpty().take(3).forEachIndexed { i, g ->
            shoot("gainer-detail-$i", 360, 773) {
                com.jossephus.chuchu.ui.components.DashboardTheme {
                    Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().background(ChuColors.current.surface)) {
                            com.jossephus.chuchu.ui.screens.Dbtop.GainerDetail(gain = g, onClose = {})
                        }
                    }
                }
            }
        }
    }

    @Test fun dashPos() { val d = dash(); assumeTrue(d != null); shootDash(DbtopGroup.POS, d!!) }
    @Test fun dashPosSelected() { val d = dash(); assumeTrue(d != null); shootDash(DbtopGroup.POS, d!!, sel = true) }
    @Test fun dashSpend() { val d = dash(); assumeTrue(d != null); shootDash(DbtopGroup.SPEND, d!!) }
    @Test fun dashWatch() { val d = dash(); assumeTrue(d != null); shootDash(DbtopGroup.WATCH, d!!) }
    @Test fun dashProj() { val d = dash(); assumeTrue(d != null); shootDash(DbtopGroup.PROJ, d!!) }

    // ─────────────────────────────── CHAT ───────────────────────────────

    private fun chatScreen(name: String, open: Boolean) {
        val qs = data("qstate.json") ?: return
        val state = QueueState.parse(qs)
        val page = data("chat.json")?.let { ChatPage.parse(it) }
        val chat = if (open && page != null) {
            ChatUiState(pane = page.pane, name = page.name).withFreshPage(page)
        } else ChatUiState()
        val machine = data("machine.json")?.let { MachineUiState(readout = derive(null, parseMachineSnapshot(it))) }
            ?: MachineUiState()
        for ((label, w, h) in sizes) {
            shoot("$name-$label", w, h) {
                KohiNavShell(selectedRoute = KohiTab.QUEUE.route, onSelect = {}, hideRail = open) {
                    QueueScreen(
                        ui = QueueUiState(state = state, everLoaded = true),
                        onRefresh = {},
                        currentUrl = "https://x/q",
                        currentToken = "",
                        onSaveConfig = { _, _ -> },
                        machine = machine,
                        chat = chat,
                    )
                }
            }
        }
    }

    @Test fun chatList() { assumeTrue(data("qstate.json") != null); chatScreen("chat-list", open = false) }
    @Test fun chatThread() { assumeTrue(data("chat.json") != null); chatScreen("chat-thread", open = true) }
}
