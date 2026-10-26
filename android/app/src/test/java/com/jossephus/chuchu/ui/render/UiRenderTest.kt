package com.jossephus.chuchu.ui.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import com.jossephus.chuchu.ui.theme.ChuColors
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.data.model.dbtop.DappDetail
import com.jossephus.chuchu.data.model.dbtop.DappRow
import com.jossephus.chuchu.data.model.dbtop.DbtopState
import com.jossephus.chuchu.data.model.dbtop.TokenPosition
import com.jossephus.chuchu.data.model.dbtop.SpendingState
import com.jossephus.chuchu.data.model.dbtop.WalletToken
import com.jossephus.chuchu.ui.components.chart.CashflowEngine
import com.jossephus.chuchu.ui.screens.Dbtop.SpendingView
import com.jossephus.chuchu.data.model.explorer.ExplorerProjectDetail
import com.jossephus.chuchu.data.model.explorer.ProjectEntry
import com.jossephus.chuchu.data.model.explorer.ProjectsPayload
import com.jossephus.chuchu.data.model.explorer.ExplorerState
import com.jossephus.chuchu.data.model.explorer.ExplorerGain
import com.jossephus.chuchu.ui.screens.Dbtop.ProjectFilter
import com.jossephus.chuchu.ui.screens.Dbtop.ProjectsPane
import com.jossephus.chuchu.ui.screens.Dbtop.WatchlistMergedPane
import com.jossephus.chuchu.ui.screens.Dbtop.buildWatchlist
import com.jossephus.chuchu.ui.components.KohiNavShell
import com.jossephus.chuchu.ui.components.KohiTab
import com.jossephus.chuchu.ui.screens.Dbtop.DashboardSummary
import com.jossephus.chuchu.ui.screens.Dbtop.DashboardViewBand
import com.jossephus.chuchu.ui.screens.Dbtop.DbtopGroup
import com.jossephus.chuchu.ui.screens.Dbtop.DbtopTopBar
import com.jossephus.chuchu.data.model.dbtop.DataFreshness
import com.jossephus.chuchu.ui.screens.Dbtop.MoneyDisplay
import com.jossephus.chuchu.ui.screens.Queue.ChatMessage
import com.jossephus.chuchu.ui.screens.Queue.ChatUiState
import com.jossephus.chuchu.ui.screens.Queue.QueueChatView
import com.jossephus.chuchu.ui.theme.AgentKind
import com.jossephus.chuchu.ui.screens.Queue.QueueComposer
import androidx.compose.foundation.lazy.rememberLazyListState
import com.jossephus.chuchu.ui.theme.ChuTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Render UI THẬT của app ra PNG, trong unit test, không cần máy.
 *
 * 26/10 (user: "prototype đ liên quan gì đến cái hiện tại"): HTML chỉ là hình vẽ
 * lại bằng tay — nó không trả lời được "Compose sẽ vẽ cái này thành gì", vì chỉ
 * Compose mới biết. Test này dựng đúng composable của app với theme thật, đo ở
 * nhiều bề rộng, rồi ghi PNG vào `app/build/reports/ui/`.
 *
 * Dùng Robolectric (Android trên JVM) + `captureToImage()` của compose-ui-test.
 * Chạy: `./gradlew :app:testDebugUnitTest --tests "*UiRenderTest*"`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class UiRenderTest {

    private val outDir = File("build/reports/ui").apply { mkdirs() }

    // ─────────────────────────── dữ liệu thật ───────────────────────────

    private fun project(name: String, tvl: Double, g7: Double, age: Double, sig: List<String>) =
        ProjectEntry(
            key = name.lowercase().replace(' ', '-'),
            name = name,
            tvl = tvl,
            growth7d = g7,
            ageDays = age,
            chains = listOf("Robinhood Chain", "Base"),
            signals = sig,
            sources = listOf("defillama"),
        )

    // Dossier thật: design người dùng duyệt (`preview/project-ui-c-final.html`) có
    // tag hành động + summary 2 dòng, cả hai đều đọc từ đây.
    private val details = mapOf(
        "metric-v1" to ExplorerProjectDetail(
            slug = "metric-v1", name = "Metric V1", verdict = "WATCH", status = "ok",
            summary = "Metric is a propAMM-style DEX for tokenized stocks and RWAs that opened publicly on Ethereum, BNB Chain and Robinhood Chain in October 2026.",
            why = "chưa có pool trên DefiLlama yields",
        ),
        "nullmask" to ExplorerProjectDetail(
            slug = "nullmask", name = "Nullmask", verdict = "ENTRY", status = "ok",
            summary = "Nullmask is a privacy layer for cross-chain transfers, three weeks old with $223k TVL and steady deposits.",
            why = "tăng đều, chưa có dấu hiệu xấu",
        ),
        "goo-exchange-clmm" to ExplorerProjectDetail(
            slug = "goo-exchange-clmm", name = "Goo Exchange CLMM", verdict = "AVOID", status = "ok",
            summary = "Goo Exchange CLMM is a concentrated-liquidity fork that launched five days ago; audits are absent and the team is anonymous.",
            why = "không có audit, team ẩn danh",
        ),
    )

    private val projects = ProjectsPayload(
        count = 8,
        projects = listOf(
            project("Metric V1", 16_974_774.0, 140.9, 10.0, listOf("list 10d", "TVL +141%/7d")),
            project("Nullmask", 222_958.0, 131.1, 17.0, listOf("list 17d")),
            project("Goo Exchange CLMM", 182_815.0, 88.4, 5.0, listOf("list 5d", "TVL +88%/7d")),
            project("Nysa", 64_528.0, 41.2, 3.0, listOf("list 3d")),
            project("Ace.Pro", 204_469.0, 33.8, 9.0, listOf("list 9d")),
            project("Borro", 47_131.0, 22.5, 6.0, listOf("list 6d")),
            project("Aero V2", 38_316_708.0, 795.0, 2.0, listOf("list 2d", "TVL +795%/7d")),
            project("Morpho Midnight", 114_210_544.0, 1_132.0, 93.0, listOf("TVL +1132%/7d")),
        ),
    )

    // 26/10 (tự phản biện): fixture cũ chỉ có 2 token nên ảnh WATCH-853 trông
    // trống và KHÔNG đánh giá được bố cục hai cột. Một fixture phải đủ dữ liệu để
    // lộ vấn đề — nếu không thì ảnh chỉ chứng minh "không crash", không phải "đúng".
    private val state = DbtopState(
        px = mapOf("ETH" to 2351.78, "HYPE" to 77.164, "MON" to 0.0213, "BTC" to 80567.53),
        benchmarks = listOf("BTC"),
        walletTokens = listOf(
            WalletToken(sym = "ETH", amt = 0.0033, usd = 7.93, px = 2351.78),
            WalletToken(sym = "HYPE", amt = 1.2, usd = 92.6, px = 77.164),
            WalletToken(sym = "MON", amt = 1_800.0, usd = 38.3, px = 0.0213),
        ),
        rows = listOf(
            DappRow(
                proto = "Lending",
                name = "Monad lending",
                cap = 40_000.0,
                perday = 12.4,
                apr = 11.3,
                detail = DappDetail(
                    supply = listOf(
                        TokenPosition(sym = "shMON", amt = 1000.0, px = 38.12, usd = 38_124.31),
                        TokenPosition(sym = "WMON", amt = 117_000.0, px = 0.0214, usd = 2_512.0),
                    ),
                ),
            ),
            DappRow(
                proto = "Morpho",
                name = "Morpho Midnight",
                cap = 22_000.0,
                perday = 5.1,
                apr = 8.4,
                detail = DappDetail(
                    supply = listOf(
                        TokenPosition(sym = "WETH", amt = 8.2, px = 2351.78, usd = 19_284.6),
                        TokenPosition(sym = "USDC", amt = 2_400.0, px = 1.0, usd = 2_400.0),
                    ),
                ),
            ),
            DappRow(
                proto = "Hyperliquid",
                name = "HL perps",
                cap = 7_400.0,
                perday = 2.9,
                apr = 14.1,
                detail = DappDetail(
                    supply = listOf(
                        TokenPosition(sym = "HYPE", amt = 96.0, px = 77.164, usd = 7_407.7),
                    ),
                ),
            ),
        ),
    )

    /**
     * Explorer có gainer THẬT. Trước đây các cảnh WATCH truyền `explorer = null`
     * nên cột phải luôn hiện "NO EXPLORER DATA" — ảnh không chứng minh được bố cục
     * hai cột, chỉ chứng minh nhánh rỗng. Fixture phải đủ dữ liệu để lộ vấn đề.
     */
    private val explorer = ExplorerState(
        ts = "26/10 16:00",
        gain = listOf(
            ExplorerGain(sym = "CAP", asset = "cap-4", name = "Cap", rank = 194,
                mcap = 169_189_522.0, vol24 = 114_153_163.0, volx = 2.78,
                chg24 = 36.8, chg7d = 57.3, chg30d = 108.1, px = 0.108417),
            ExplorerGain(sym = "AERO", asset = "aerodrome", name = "Aerodrome", rank = 88,
                mcap = 1_120_000_000.0, vol24 = 88_000_000.0, volx = 1.9,
                chg24 = 21.4, chg7d = 33.2, chg30d = 41.0, px = 1.24),
            ExplorerGain(sym = "MORPHO", asset = "morpho", name = "Morpho", rank = 61,
                mcap = 2_410_000_000.0, vol24 = 41_000_000.0, volx = 1.4,
                chg24 = 18.2, chg7d = 22.8, chg30d = 30.1, px = 2.31),
            ExplorerGain(sym = "NYSA", asset = "nysa", name = "Nysa", rank = 412,
                mcap = 64_500_000.0, vol24 = 9_100_000.0, volx = 3.1,
                chg24 = 14.7, chg7d = 41.2, chg30d = 55.0, px = 0.42),
        ),
    )

    // buildSpendOverview() cần `month` + `byMonth` mới dựng được lưới; thiếu hai
    // field đó thì SpendingView trả về "NO SPENDING DATA" dù byDay có số.
    private val spend = SpendingState(
        month = "2026-10",
        monthUsd = 733.0,
        totalUsd = 5_840.0,
        count = 42,
        byMonth = mapOf(
            "2026-01" to 820.0, "2026-02" to 1_100.0, "2026-03" to 940.0,
            "2026-04" to 1_300.0, "2026-05" to 760.0, "2026-06" to 1_020.0,
            "2026-07" to 1_210.0, "2026-08" to 880.0, "2026-09" to 1_140.0,
            "2026-10" to 733.0,
        ),
        byDay = mapOf(
            "2026-10-01" to 120.0, "2026-10-02" to 88.0, "2026-10-03" to 240.0,
            "2026-10-04" to 60.0, "2026-10-05" to 130.0, "2026-10-06" to 95.0,
        ),
    )

    // ─────────────────────────── helper ───────────────────────────

    /**
     * Dựng content trong một `ComposeView` thật rồi vẽ ra Bitmap.
     *
     * Không dùng `captureToImage()` của compose-ui-test: hàm đó cần window thật
     * của Android và Robolectric không có — nó treo 2 giây rồi ném
     * `ComposeTimeoutException`. `ComposeView` + `draw(Canvas)` chạy được ở
     * Robolectric NATIVE (Skia thật), cho ra pixel thật.
     */
    private fun shoot(name: String, widthDp: Int, content: @Composable () -> Unit): Bitmap {
        val ctx = RuntimeEnvironment.getApplication()
        val w = (widthDp * ctx.resources.displayMetrics.density).toInt()
        val h = (900 * ctx.resources.displayMetrics.density).toInt()
        lateinit var view: ComposeView
        Robolectric.buildActivity(ComponentActivity::class.java).setup().get().also { act ->
            act.setContentView(ComposeView(act).also { view = it })
            view.setContent {
                ChuTheme {
                    Box(Modifier.fillMaxSize().background(ChuColors.current.background)) { content() }
                }
            }
            // Đo + bố cục + vẽ: ba bước tường minh vì không có vòng lặp frame của
            // Android để tự làm.
            view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(0xFF11111B.toInt())
            view.draw(canvas)
            File(outDir, "$name.png").outputStream().use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            return bmp
        }
    }

    /**
     * Đếm số cột của lưới bằng cách quét một hàng pixel ngang qua thân thẻ.
     *
     * Vì sao cần: `UiRenderTest` bản trước chỉ ghi PNG mà KHÔNG assert gì, nên lỗi
     * "màn ngoài còn 1 cột" lộ ra ngay trong ảnh mà test vẫn xanh. Một test render
     * không assert là test chứng minh "không crash", không phải "bố cục đúng".
     *
     * Cách đếm: đi ngang ở độ cao nằm trong thân thẻ, đếm số lần chuyển từ nền
     * (background) sang màu thẻ (surface). Mỗi thẻ là một đoạn liền.
     */
    private fun countCardColumns(bmp: Bitmap, yFraction: Double): Int {
        val y = (bmp.height * yFraction).toInt().coerceIn(0, bmp.height - 1)
        // 1) Gom các đoạn sáng liên tiếp (thẻ) — nhưng đường kẻ hairline bên trong
        //    thẻ cũng sáng, nên đếm thô sẽ ra gấp đôi. Đo cả ĐỘ RỘNG từng đoạn.
        val runs = mutableListOf<Int>()
        var cur = 0
        for (x in 8 until bmp.width - 8) {
            val px = bmp.getPixel(x, y)
            val lum = ((px shr 16 and 0xFF) * 299 + (px shr 8 and 0xFF) * 587 + (px and 0xFF) * 114) / 1000
            if (lum > 40) cur++ else if (cur > 0) { runs.add(cur); cur = 0 }
        }
        if (cur > 0) runs.add(cur)
        // 2) Thẻ thật chiếm phần lớn bề rộng (ở đây ≥15% ảnh). Đoạn hẹp hơn là
        //    hairline/chữ, không phải thẻ.
        val minRun = bmp.width * 0.15
        return runs.count { it >= minRun }
    }

    /**
     * Dựng CẢ màn dashboard như app thật: nav shell (rail 64dp ở màn rộng) + top
     * bar + KPI + tab band + nội dung.
     *
     * Vì sao cần: các ảnh trước chỉ vẽ pane rời. Pane rời không cho thấy
     *   • rail chiếm 64dp nên bề rộng thật của nội dung nhỏ hơn màn hình;
     *   • top bar + KPI + tab band ăn ~19% chiều cao trên cùng;
     *   • thứ tự thị giác: mắt đọc từ tiêu đề xuống, không đọc pane trước.
     */
    private fun shootApp(
        name: String,
        widthDp: Int,
        tab: DbtopGroup,
        content: @Composable () -> Unit,
    ): Bitmap {
        val kpis = CashflowEngine.computeKpis(
            cap = 69_394.0, currentPerDay = 58.63, grossApr = 29.3,
            avgDailySpend = 12.0, points = emptyList(),
        )
        return shoot(name, widthDp) {
            KohiNavShell(
                selectedRoute = KohiTab.DASHBOARD.route,
                queueBadge = null,
                onSelect = {},
            ) {
                Column(Modifier.fillMaxSize()) {
                    DbtopTopBar(
                        freshness = DataFreshness.Fresh(ageSeconds = 42),
                        isRefreshing = false,
                        isLoading = false,
                        onRefresh = {},
                        onClose = {},
                    )
                    DashboardSummary(
                        netWorth = 69_394.34,
                        perDay = 58.63,
                        kpis = kpis,
                        moneyDisplay = MoneyDisplay.USD,
                        vndRate = 25_400.0,
                        loaded = true,
                        onCycleMoney = {},
                    )
                    DashboardViewBand(selected = tab, onSelect = {})
                    Box(Modifier.fillMaxWidth().weight(1f)) { content() }
                }
            }
        }
    }

    private fun msg(role: String, text: String, off: Long) = ChatMessage(
        role = role, uuid = "u$off", ts = "2026-10-26T09:0$off:00", text = text, offset = off,
    )

    private val chat = ChatUiState(
        pane = "w1B:p1",
        name = "kohi remaintain",
        cwd = "/home/a/chuchu",
        home = "/home/a",
        file = "dsh:8da8",
        rev = "1",
        messages = listOf(
            msg("user", "thẻ vẫn dài lêu nghêu, chưa fix", 1),
            msg("assistant", "Chiều cao thẻ giờ tính từ nội dung thật. Ở pane 789dp, lưới 2 cột, " +
                "mỗi thẻ 379dp — đủ chỗ cho summary hai dòng nên không còn khung rỗng ở đáy.", 2),
            msg("assistant", "Đã sửa cả dòng tag: WATCH/ENTRY/AVOID nằm cùng hàng với chain, " +
                "nên dự án chưa có dossier không còn khe trống.", 3),
            msg("user", "còn chat thì sao", 4),
            msg("assistant", "Chat giới hạn 76 ký tự mỗi dòng và căn giữa. Giới hạn này tính " +
                "theo cỡ chữ trong Settings, nên tăng cỡ chữ vẫn giữ đúng số ký tự mỗi dòng.", 5),
        ),
        loading = false,
    )

    /** CHAT trong khung thật ở màn trong: rail + transcript + ô soạn. */
    @Test
    fun appChatFold() {
        shoot("app-chat-853", 853) {
            Column(Modifier.fillMaxSize()) {
                QueueChatView(
                    chat = chat,
                    onLoadOlder = {},
                    messages = chat.messages,
                    kind = AgentKind.DSH,
                    listState = rememberLazyListState(),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                QueueComposer(
                    value = "",
                    onValueChange = {},
                    agent = null,
                    sending = false,
                    onSend = {},
                    placeholder = "Reply to kohi remaintain…",
                )
            }
        }
    }

    // ─────────────────────────── các cảnh ───────────────────────────

    /** PROJECTS ở bề rộng MÀN NGOÀI (410dp) — không có rail. */
    @Test
    fun projectsCompact() {
        val bmp = shoot("projects-410", 410) {
            ProjectsPane(
                payload = projects,
                details = details,
                filter = ProjectFilter.ALL,
            )
        }
        // 410dp: (390 − 10) / 350 = 1,08 → 1 cột thẻ 390dp. Thẻ rộng vì design đã
        // duyệt cần chỗ cho summary 2 dòng, không phải bảng số khô.
        val cols = countCardColumns(bmp, 0.10)
        assertEquals("màn ngoài 410dp phải 1 cột, đếm được $cols", 1, cols)
    }

    /**
     * PROJECTS ở bề rộng PANE THẬT của máy — đo bằng `dbtop-size`, không suy từ PPI.
     *
     * Vivo X Fold 5 mở ra: `w=612dp wide=true dpi=520 density=3.25`. Android chọn
     * density bucket 520 cho panel này, nên cùng một màn hình cho **612dp**, không
     * phải 853dp như tính từ 413ppi. Đây là lý do ba vòng trước preview luôn đẹp
     * mà máy thật thì thẻ vẫn một cột.
     */
    @Test
    fun projectsExpanded() {
        val bmp = shoot("projects-612", 612) {
            ProjectsPane(
                payload = projects,
                details = details,
                filter = ProjectFilter.ALL,
            )
        }
        // 612dp: (592 − 10) / 290 = 2,0 → 2 cột, mỗi thẻ 291dp.
        val cols = countCardColumns(bmp, 0.10)
        assertEquals("pane 612dp phải 2 cột, đếm được $cols", 2, cols)
    }

    /** PROJECTS trong KHUNG APP THẬT ở màn ngoài 410dp. */
    @Test
    fun appProjectsPhone() {
        shootApp("app-projects-410", 410, DbtopGroup.PROJ) {
            ProjectsPane(payload = projects, details = details, filter = ProjectFilter.ALL)
        }
    }

    /** PROJECTS trong KHUNG APP THẬT ở màn trong 853dp (rail 64dp → pane 789dp). */
    @Test
    fun appProjectsFold() {
        val bmp = shootApp("app-projects-853", 853, DbtopGroup.PROJ) {
            ProjectsPane(payload = projects, details = details, filter = ProjectFilter.ALL)
        }
        // Toàn màn 853dp, trừ rail 64dp, trừ padding lưới 20dp = 769dp cho lưới.
        // Ngưỡng 350dp ⇒ 2 cột.
        //
        // Đếm ở 22% chiều cao, KHÔNG phải 40%: trong khung thật, top bar + KPI +
        // tab band + dải lọc chiếm ~19% trên cùng, nên thân thẻ đầu tiên nằm ngay
        // dưới đó. Ở 40% đã sang thẻ thứ hai (vẫn 2 cột) nhưng 0.22 là chỗ chắc
        // chắn nằm trong thân thẻ đầu — đo từ ảnh render.
        val cols = countCardColumns(bmp, 0.22)
        assertEquals("màn trong phải 2 cột trong khung thật, đếm được $cols", 2, cols)
    }

    /** WATCH trong khung thật ở màn trong. */
    @Test
    fun appWatchFold() {
        shootApp("app-watch-853", 853, DbtopGroup.WATCH) {
            WatchlistMergedPane(items = state.buildWatchlist(), explorer = explorer)
        }
    }

    /** PROJECTS ở pane emulator (420dpi) — cùng bố cục 2 cột, thẻ rộng hơn. */
    @Test
    fun projectsEmulator() {
        val bmp = shoot("projects-746", 746) {
            ProjectsPane(payload = projects, details = details, filter = ProjectFilter.ALL)
        }
        val cols = countCardColumns(bmp, 0.10)
        assertEquals("pane 746dp phải 2 cột, đếm được $cols", 2, cols)
    }

    /** SPEND ở 853dp — chỗ `chunked(4)` cứng từng làm ô 208dp cho nội dung 120dp. */
    @Test
    fun spendExpanded() {
        shoot("spend-789", 789) {
            SpendingView(
                spending = spend,
                flow = null,
                currentPerDay = 58.63,
                kpis = CashflowEngine.computeKpis(
                    cap = 69_394.0, currentPerDay = 58.63, grossApr = 29.3,
                    avgDailySpend = 12.0, points = emptyList(),
                ),
                ratePoints = emptyList(),
            )
        }
    }

    /** WATCH ở 410dp. */
    @Test
    fun watchCompact() {
        shoot("watch-410", 410) {
            WatchlistMergedPane(
                items = state.buildWatchlist(),
                explorer = null,
            )
        }
    }

    /** WATCH ở 853dp — một cột danh sách trải hết chiều ngang. */
    @Test
    fun watchExpanded() {
        shoot("watch-789", 789) {
            WatchlistMergedPane(
                items = state.buildWatchlist(),
                explorer = null,
            )
        }
    }
}
