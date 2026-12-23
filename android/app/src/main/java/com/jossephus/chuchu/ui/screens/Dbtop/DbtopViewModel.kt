package com.jossephus.chuchu.ui.screens.Dbtop

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jossephus.chuchu.data.model.dbtop.DappRow
import com.jossephus.chuchu.data.model.dbtop.DataFreshness
import com.jossephus.chuchu.data.model.dbtop.DbtopJson
import com.jossephus.chuchu.data.model.dbtop.DbtopState
import com.jossephus.chuchu.data.model.dbtop.FlowState
import com.jossephus.chuchu.data.model.dbtop.OptionsAdvisorState
import com.jossephus.chuchu.data.model.dbtop.OptionsExecMode
import com.jossephus.chuchu.data.model.dbtop.OptionsSideFilter
import com.jossephus.chuchu.data.model.dbtop.SpendingState
import com.jossephus.chuchu.data.model.explorer.ExplorerState
import com.jossephus.chuchu.data.model.explorer.decodeExplorer
import com.jossephus.chuchu.data.network.CgQuote
import com.jossephus.chuchu.data.network.CoinGeckoQuotes
import com.jossephus.chuchu.data.network.DbtopClient
import com.jossephus.chuchu.data.network.JsonFileClient
import com.jossephus.chuchu.data.repository.DbtopCacheManager
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.service.agents.BubbleDiag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// `tab` = nhãn ngắn trên dải chuyển màn. 26/9: CHART gộp vào SPEND, BUZZ gộp vào PROJ.
// 27/9 (user chốt qua mock proto-subtab-swipe.html): dải còn 4 nhóm theo thứ tự
// POS · SPEND · WATCH · PROJ, và toàn bộ nội dung là MỘT pager phẳng — sub-tab cũng
// là trang thật nên vuốt ngang đi lần lượt qua sub-tab (TOKENS/GAINERS, BUZZ/PROJECTS/YIELD).
// 26/10: MỘT nhóm = MỘT trang. Trước đây PROJ khai `3..5` (ba trang) trong khi cả
// ba vẽ CÙNG một `ProjectsPane` — vì sub-tab BUZZ/FOLLOW/PROJECTS đã bị xoá từ
// 23/10 nhưng khoảng trang thì không. Hệ quả người dùng thấy: đứng ở PROJ vuốt
// sang phải thì nội dung y hệt hiện lại thêm hai lần, và `PAGE_COUNT = 6` khai
// sáu trang trong khi chỉ có bốn màn thật.
// 27/10 (user): WATCH lên trước SPEND.
enum class DbtopGroup(val tab: String, val pages: IntRange) {
    POS("POS", 0..0),
    WATCH("WATCH", 1..1),
    SPEND("SPEND", 2..2),
    OPT("OPT", 3..3);

    val firstPage: Int get() = pages.first

    companion object {
        const val PAGE_COUNT = 4

        // Total (29/9 review): page lạ (vd state cũ sau khi đổi số trang) không được
        // ném — âm về POS, vượt về OPT (cuối).
        fun groupOf(page: Int): DbtopGroup =
            entries.firstOrNull { page in it.pages } ?: if (page < 0) POS else OPT
    }
}

fun normalizeBaseToken(sym: String): String {
    val s = sym.trim().uppercase()
    return when {
        s in listOf("SMON", "SHMON", "GMON", "WMON", "MON") -> "MON"
        s in listOf("WHYPE", "SHYPE", "HYPE") -> "HYPE"
        s in listOf("UBTC", "WBTC", "CBBTC", "TBTC", "FBTC", "BTC") -> "BTC"
        s in listOf("WETH", "STETH", "WSTETH", "RETH", "UETH", "ETH") -> "ETH"
        s in listOf("WS", "S") -> "S"
        s in listOf("WMATIC", "MATIC", "POL") -> "POL"
        s in listOf("WBNB", "BNB") -> "BNB"
        s in listOf("WAVAX", "AVAX") -> "AVAX"
        s in listOf("WFTM", "FTM") -> "FTM"
        else -> s
    }
}

fun isUsdStablecoin(sym: String): Boolean {
    val s = sym.trim().uppercase()
    if (s == "EURM") return false
    if (s in listOf("USDC", "USDT", "USDT0", "AUSD", "USDM", "DAI", "USD+", "USDE", "FDUSD", "PYUSD", "CRVUSD", "FRAX", "LUSD", "TUSD", "BUSD", "GUSD", "USDD", "USDY")) {
        return true
    }
    if (s.startsWith("USD") || s.endsWith("USD") || s.contains("USDT") || s.contains("USDC")) {
        return true
    }
    return false
}

data class WatchlistTokenItem(
    val symbol: String,
    val price: Double,
    val totalUsd: Double,
    val changePct24h: Double? = null,
)

private data class TokenHoldingAccum(
    val amount: Double,
    val usd: Double,
    val price: Double,
    val proto: String,
)

fun DbtopState.buildWatchlist(
    px24: Map<String, Double> = emptyMap(),
    /** Giá CoinGecko theo mã coin (12/11) — có thì thay giá DeBank cho dòng token đó. */
    quotes: Map<String, CgQuote> = emptyMap(),
): List<WatchlistTokenItem> {
    val map = mutableMapOf<String, MutableList<TokenHoldingAccum>>()

    fun add(sym: String, amt: Double, usd: Double, px: Double, proto: String) {
        val raw = sym.trim()
        if (raw.isBlank()) return
        val base = normalizeBaseToken(raw)
        if (isUsdStablecoin(base)) return
        val list = map.getOrPut(base) { mutableListOf() }
        list.add(TokenHoldingAccum(amt, usd, px, proto))
    }

    for (row in rows) {
        val d = row.detail
        d?.collateral?.forEach { add(it.sym, it.amt, it.usd, it.px, row.proto) }
        d?.supply?.forEach { add(it.sym, it.amt, it.usd, it.px, row.proto) }
        d?.borrow?.forEach { add(it.sym, -it.amt, -it.usd, it.px, row.proto) }
        d?.reward?.forEach { add(it.sym, it.amt, it.usd, it.px, row.proto) }
        // 14/11 (user: "hold hype bên watch vẫn bị lỗi"): KHÔNG cộng option.underlying — đó là quy mô
        // danh nghĩa của hợp đồng, không phải token thứ hai. Call Rysk có thế chấp chính là số WHYPE
        // underlying → cộng cả hai thành 650 WHYPE trong khi ví chỉ có 325. Hold = token thật sự sở
        // hữu (thế chấp/gửi − vay + ví); put thế chấp USDC nên không tính HYPE khống.
    }

    for (wt in walletTokens) {
        add(wt.sym, wt.amt, wt.usd, wt.px, "Wallet")
    }

    val activeBenchmarks = (if (benchmarks.isNotEmpty()) benchmarks else listOf("BTC"))
        .map { normalizeBaseToken(it) }
        .toSet()

    for (bm in activeBenchmarks) {
        if (!map.containsKey(bm)) {
            map[bm] = mutableListOf()
        }
    }

    val px24Upper = px24.mapKeys { it.key.uppercase() }

    return map.mapNotNull { (baseSym, holdings) ->
        val totalUsd = holdings.sumOf { it.usd }
        val grossUsd = holdings.sumOf { kotlin.math.abs(it.usd) }
        val isBenchmark = baseSym in activeBenchmarks
        // Luật dbtop: chỉ show token có vị thế trong danh mục >= 100 USD (trừ tài sản benchmark cấu hình từ server)
        if (grossUsd < 100.0 && !isBenchmark) return@mapNotNull null

        // Giá của token gốc (LST -> giá token gốc: MON, HYPE, BTC, ETH...)
        val currentPx = px[baseSym]
            ?: px[baseSym.lowercase()]
            ?: px[baseSym.uppercase()]
            ?: holdings.firstOrNull { it.price > 0.0 }?.price
            ?: 0.0

        if (currentPx <= 0.0 || !currentPx.isFinite()) return@mapNotNull null

        // px24 có thể mang ký hiệu wrap (UBTC, WMON) hoặc alias (cbBTC, TBTC, FBTC) thay vì symbol chuẩn
        val prev = px24Upper[baseSym]
            ?: px24Upper["W$baseSym"]
            ?: px24Upper["U$baseSym"]
            ?: (if (baseSym == "BTC") px24Upper["CBBTC"] ?: px24Upper["TBTC"] ?: px24Upper["FBTC"] else null)

        val changePct = prev?.takeIf { it > 0.0 && it.isFinite() }?.let {
            ((currentPx - it) / it * 100.0).takeIf { pct -> pct.isFinite() }
        }

        // CoinGecko (12/11): giá + % 24h tươi; số đang giữ quy theo giá mới để khớp dòng.
        val q = (cg[baseSym] ?: cg["W$baseSym"])?.let { quotes[it] }
        if (q != null) {
            WatchlistTokenItem(
                symbol = baseSym,
                price = q.usd,
                totalUsd = totalUsd * (q.usd / currentPx),
                changePct24h = q.chg24 ?: changePct,
            )
        } else WatchlistTokenItem(
            symbol = baseSym,
            price = currentPx,
            totalUsd = totalUsd,
            changePct24h = changePct,
        )
    }.sortedWith(
        compareBy<WatchlistTokenItem> { if (it.symbol in activeBenchmarks) 0 else 1 }
            .thenByDescending { kotlin.math.abs(it.totalUsd) }
            .thenByDescending { it.price }
            .thenBy { it.symbol }
    )
}

/** Names are not unique across protocols, so selection needs a composite key. */
internal fun DappRow.positionKey(): String =
    // 30/9 review: key ỔN ĐỊNH theo danh tính (proto/name/src) — bản cũ trộn hash
    // cap/perday nên mỗi scan số nhích là mất selection/scroll. Cặp sinh đôi giống
    // hệt nhau (debank trả về thế) thì PositionsView đánh số thứ tự vào key list.
    "$proto\u0000$name\u0000$src"

/**
 * Trạng thái UI toàn diện của Dashboard dbtop.
 */
data class DbtopUiState(
    val state: DbtopState = DbtopState(),
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val everLoaded: Boolean = false,
    val freshness: DataFreshness = DataFreshness.Fresh(0L),
    /**
     * "Bây giờ" của lần poll gần nhất. Màn hình đọc cái này thay vì tự remember(ui.state):
     * server chết thì không có state mới, đồng hồ đứng, freshness mãi Fresh, banner SCAN
     * OFFLINE không bao giờ hiện (audit 4/9 #5). Poll nào (kể cả 304/lỗi) cũng ghi lại.
     */
    val nowSec: Long = System.currentTimeMillis() / 1_000L,
    /** Trang đang đứng trong pager phẳng (DbtopGroup.PAGE_COUNT trang) — nguồn state duy nhất của dashboard. */
    val dashboardPage: Int = 0,
    val selectedPositionKey: String? = null,
    val spending: SpendingState? = null,
    val spendingError: String? = null,
    /** flow.json (22/9): dòng USDC/USDT vào/ra ví chính; null = chưa tải được. */
    val flow: FlowState? = null,
    /** explorer.json: trend/gain cho tab WATCH. */
    val explorer: ExplorerState? = null,
    val explorerError: String? = null,
    /** options_advisor.json: bộ quét & dẫn dắt kèo option cho tab OPT. */
    val optionsAdvisor: OptionsAdvisorState? = null,
    val optionsError: String? = null,
    val optSideFilter: OptionsSideFilter = OptionsSideFilter.ALL,
    val optExpiryFilter: String? = null,
    val optExecMode: OptionsExecMode = OptionsExecMode.MAKER,
    val moneyDisplay: MoneyDisplay = MoneyDisplay.USD,
    /** Giá CoinGecko theo mã coin cho tab WATCH (12/11); rỗng = dùng giá DeBank. */
    val cgQuotes: Map<String, CgQuote> = emptyMap(),
    val cgAt: Long = 0L,
) {
    /**
     * dbtop tính tốc độ từ các row chưa đáo hạn và ẩn hẳn khi snapshot chết.
     * Không dùng thẳng state.perday: option có thể đáo hạn giữa hai lần scan.
     */
    fun currentPerDay(nowSec: Long = System.currentTimeMillis() / 1_000L): Double? {
        if (!everLoaded || freshness is DataFreshness.Dead) return null
        return state.rows.sumOf { row ->
            if (row.expiry != null && row.expiry <= nowSec) 0.0 else row.perday
        }
    }
}

/**
 * ViewModel quản lý dữ liệu và vòng đời polling của dbtop Dashboard.
 */
class DbtopViewModel(
    private val settings: SettingsRepository,
    private val cacheManager: DbtopCacheManager,
) : ViewModel() {

    private data class ClientConfig(
        val endpoint: String,
    )

    private val _ui = MutableStateFlow(DbtopUiState())
    val ui: StateFlow<DbtopUiState> = _ui.asStateFlow()

    private var pollJob: Job? = null
    // Vòng giá CoinGecko cho WATCH: chỉ chạy khi màn đang hiện (pollJob sống) VÀ đang ở WATCH.
    private var watchJob: Job? = null
    @Volatile private var watchVisible = false
    private var client: DbtopClient? = null
    private var clientConfig: ClientConfig? = null
    private var spendingClient: JsonFileClient<SpendingState>? = null
    private var spendingClientUrl: String? = null
    private var flowClient: JsonFileClient<FlowState>? = null
    private var flowClientUrl: String? = null
    private var explorerClient: JsonFileClient<ExplorerState>? = null
    private var explorerClientUrl: String? = null
    private var optionsClient: JsonFileClient<OptionsAdvisorState>? = null
    private var optionsClientUrl: String? = null
    private val refreshMutex = Mutex()

    init {
        _ui.update { it.copy(moneyDisplay = MoneyDisplay.fromId(settings.dbtopMoneyDisplay)) }
        // 1. Khởi nạp Offline Cache tức thì (0ms Instant Load)
        loadCachedSnapshot()
        loadCachedExplorer()
        // 2. Chạy ngầm tải bản mới nhất từ server
        refreshNow()
    }

    private fun getOrCreateClient(): DbtopClient {
        val config = ClientConfig(
            endpoint = settings.resolvedDbtopUrl,
        )
        val existing = client
        if (existing != null && config == clientConfig) return existing

        return DbtopClient(
            endpointUrl = config.endpoint,
        ).also {
            client = it
            clientConfig = config
        }
    }

    /**
     * Nạp snapshot đã lưu từ disk để hiển thị ngay tức khắc.
     */
    private fun loadCachedSnapshot() {
        val cachedState = cacheManager.loadSnapshot()
        // ts>0 = đã từng có snapshot. netWorth=0 là ví rỗng thật, vẫn phải hiện
        // (trước đây điều kiện >0 làm snapshot 0 bị coi như chưa có cache).
        if (cachedState != null && cachedState.ts > 0) {
            val freshness = cachedState.freshness()
            _ui.update {
                it.copy(
                    state = cachedState,
                    everLoaded = true,
                    freshness = freshness,
                )
            }
        }
    }

    /** WATCH có số ngay cả khi lượt tải đầu fail (xem DbtopCacheManager.saveExplorer). */
    private fun loadCachedExplorer() {
        viewModelScope.launch(Dispatchers.IO) {
            val cached = cacheManager.loadExplorer() ?: return@launch
            _ui.update { if (it.explorer == null) it.copy(explorer = cached) else it }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val sp = cacheManager.loadAux("spending")?.let { j -> runCatching { DbtopJson.decodeFromString(SpendingState.serializer(), j) }.getOrNull() }
            val fl = cacheManager.loadAux("flow")?.let { j -> runCatching { DbtopJson.decodeFromString(FlowState.serializer(), j) }.getOrNull() }
            val opt = cacheManager.loadAux("options_advisor")?.let { j -> runCatching { DbtopJson.decodeFromString(OptionsAdvisorState.serializer(), j) }.getOrNull() }
            _ui.update {
                it.copy(
                    spending = it.spending ?: sp,
                    flow = it.flow ?: fl,
                    optionsAdvisor = it.optionsAdvisor ?: opt,
                )
            }
        }
    }

    // =========================================================================
    // LIFECYCLE-AWARE ADAPTIVE POLLING (20s ACTIVE, 0s BACKGROUND)
    // =========================================================================

    /**
     * Bắt đầu Polling khi màn hình Active (LifecycleResumeEffect).
     * Chu kỳ chuẩn: 20s, tự động backoff khi gặp lỗi mạng (20s -> 40s -> 60s).
     */
    fun startPolling() {
        if (pollJob?.isActive == true) { ensureWatchLoop(); return }
        pollJob = viewModelScope.launch {
            var currentInterval = ACTIVE_POLL_INTERVAL_MS
            while (isActive) {
                val hasError = refreshOnce(isBackgroundPoll = true)
                currentInterval = if (hasError) {
                    minOf(currentInterval * 2, MAX_BACKOFF_INTERVAL_MS)
                } else {
                    ACTIVE_POLL_INTERVAL_MS
                }
                delay(currentInterval)
            }
        }
        ensureWatchLoop()
    }

    /**
     * Dừng Polling ngay lập tức khi màn hình bị che khuất / app vào background.
     */
    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
        watchJob?.cancel()
        watchJob = null
    }

    /** Màn gọi khi đổi trang: đang đứng ở WATCH thì cập nhật giá CoinGecko liên tục. */
    fun setWatchVisible(visible: Boolean) {
        watchVisible = visible
        if (!visible) {
            watchJob?.cancel(); watchJob = null
        } else {
            ensureWatchLoop()
        }
    }

    /**
     * 12/11 (user: WATCH "cập nhật càng sớm càng tốt"): 30s/lần — nhịp an toàn của API công khai
     * CoinGecko; bị 429 thì giãn 90s. Mã coin: `cg` của state.json (token trong danh mục) + mã
     * asset của gainer (pipeline market vốn lấy từ CoinGecko).
     */
    private fun ensureWatchLoop() {
        if (watchJob?.isActive == true || !watchVisible || pollJob?.isActive != true) return
        watchJob = viewModelScope.launch {
            while (isActive && watchVisible) {
                val ui = _ui.value
                val ids = ui.state.cg.values.toMutableSet()
                ui.explorer?.gain?.forEach { g -> g.asset?.let { ids += it } }
                val wait = when (val r = withContext(Dispatchers.IO) { CoinGeckoQuotes.fetch(ids) }) {
                    is CoinGeckoQuotes.Result.Ok -> {
                        if (r.quotes.isNotEmpty()) {
                            _ui.update { it.copy(cgQuotes = it.cgQuotes + r.quotes, cgAt = System.currentTimeMillis()) }
                        }
                        WATCH_CG_INTERVAL_MS
                    }
                    CoinGeckoQuotes.Result.RateLimited -> WATCH_CG_BACKOFF_MS
                    is CoinGeckoQuotes.Result.Failed -> WATCH_CG_INTERVAL_MS
                }
                delay(wait)
            }
        }
    }

    /**
     * Thực hiện một lần fetch dữ liệu.
     */
    private suspend fun refreshOnce(isBackgroundPoll: Boolean = false): Boolean = refreshMutex.withLock {
        val httpClient = getOrCreateClient()

        if (!isBackgroundPoll) {
            _ui.update { it.copy(isRefreshing = true) }
        }

        // 27/10: năm file tải SONG SONG. Trước đây tuần tự trong mutex — spending,
        // flow, projects, explorer (~300KB) rồi mới tới state.json, nên một file phụ
        // chậm là số chính của dashboard đứng chờ theo. Mỗi file độc lập: hỏng hay
        // 304 thì giữ bản cũ, không làm đỏ cả màn.
        val spendingSrc = getOrCreateSpendingClient()
        val flowSrc = getOrCreateFlowClient()
        val optionsSrc = getOrCreateOptionsClient()
        val explorerSrc = getOrCreateExplorerClient()
        val fetched = coroutineScope {
            val spending = async(Dispatchers.IO) { spendingSrc.fetch() }
            val flow = async(Dispatchers.IO) { flowSrc.fetch() }
            val options = async(Dispatchers.IO) { optionsSrc.fetch() }
            val explorer = async(Dispatchers.IO) { explorerSrc.fetch() }
            val main = async(Dispatchers.IO) { httpClient.fetch(forceRefresh = !isBackgroundPoll) }
            AuxResults(spending.await(), flow.await(), options.await(), explorer.await()) to main.await()
        }
        val (aux, mainResult) = fetched
        when (val spendingResult = aux.spending) {
            is JsonFileClient.FetchResult.Fresh -> {
                _ui.update { it.copy(spending = spendingResult.state, spendingError = null) }
                withContext(Dispatchers.IO) { cacheManager.saveAux("spending", spendingResult.raw) }
            }
            is JsonFileClient.FetchResult.Failed -> {
                val msg = spendingSrc.lastError.ifBlank { "fetch failed" }
                _ui.update { it.copy(spendingError = msg) }
            }
            JsonFileClient.FetchResult.Unchanged -> {
                _ui.update { it.copy(spendingError = null) }
            }
        }
        val flowResult = aux.flow
        if (flowResult is JsonFileClient.FetchResult.Fresh) {
            _ui.update { it.copy(flow = flowResult.state) }
            withContext(Dispatchers.IO) { cacheManager.saveAux("flow", flowResult.raw) }
        }
        when (val optionsResult = aux.options) {
            is JsonFileClient.FetchResult.Fresh -> {
                _ui.update { it.copy(optionsAdvisor = optionsResult.state, optionsError = null) }
                withContext(Dispatchers.IO) { cacheManager.saveAux("options_advisor", optionsResult.raw) }
            }
            is JsonFileClient.FetchResult.Failed -> {
                val msg = optionsSrc.lastError.ifBlank { "fetch failed" }
                _ui.update { it.copy(optionsError = msg) }
            }
            JsonFileClient.FetchResult.Unchanged -> {
                _ui.update { it.copy(optionsError = null) }
            }
        }
        // 26/10 (user: "cả lô token cũng mất luôn"): tab WATCH trống cả danh sách
        // token LẪN gainers, cả hai đều đọc từ `ui.explorer`. Trước đây nhánh này
        // IM LẶNG khi fail — `FetchResult.Failed` không được ghi đi đâu, nên màn chỉ
        // hiện trạng thái rỗng mà không ai biết vì sao. Ghi lại để lần sau có dấu vết.
        when (val explorerResult = aux.explorer) {
            is JsonFileClient.FetchResult.Fresh -> {
                lastExplorerDiag = null
                _ui.update { it.copy(explorer = explorerResult.state, explorerError = null) }
                withContext(Dispatchers.IO) { cacheManager.saveExplorer(explorerResult.raw) }
            }
            is JsonFileClient.FetchResult.Failed -> {
                val msg = explorerSrc.lastError.ifBlank { "fetch failed" }
                diagExplorer(settings.resolvedExplorerUrl, msg)
                _ui.update { it.copy(explorerError = msg) }
            }
            JsonFileClient.FetchResult.Unchanged -> {
                _ui.update { it.copy(explorerError = null) }
            }
        }

        when (val result = mainResult) {
            is DbtopClient.FetchResult.Fresh -> {
                withContext(Dispatchers.IO) {
                    // Chi ghi khi payload doi — truoc day ghi de XML moi 20s poll.
                    if (cacheManager.lastRaw() != result.rawJson) {
                        cacheManager.saveSnapshot(result.rawJson)
                    }
                }
                _ui.update {
                    it.copy(
                        state = result.state,
                        isRefreshing = false,
                        everLoaded = true,
                        freshness = result.freshness,
                        nowSec = System.currentTimeMillis() / 1_000L,
                        error = null,
                    )
                }
                false
            }
            is DbtopClient.FetchResult.Unchanged -> {
                // 304 means the file is unchanged, not that its financial data
                // is fresh. dbtop treats state.ts as the only source of truth.
                val currentFreshness = _ui.value.state.freshness()
                _ui.update {
                    it.copy(
                        isRefreshing = false,
                        freshness = currentFreshness,
                        nowSec = System.currentTimeMillis() / 1_000L,
                        error = null,
                    )
                }
                false
            }
            is DbtopClient.FetchResult.Failed -> {
                _ui.update {
                    it.copy(
                        isRefreshing = false,
                        // nowSec đổi mỗi lần nên StateFlow emit dù error trùng chuỗi cũ —
                        // đúng lúc server chết là lúc tuổi dữ liệu phải nhích.
                        nowSec = System.currentTimeMillis() / 1_000L,
                        freshness = it.state.freshness(),
                        error = result.message,
                    )
                }
                true
            }
        }
    }

    private class AuxResults(
        val spending: JsonFileClient.FetchResult<SpendingState>,
        val flow: JsonFileClient.FetchResult<FlowState>,
        val options: JsonFileClient.FetchResult<OptionsAdvisorState>,
        val explorer: JsonFileClient.FetchResult<ExplorerState>,
    )

    private fun getOrCreateSpendingClient(): JsonFileClient<SpendingState> {
        val url = settings.resolvedSpendingUrl
        val existing = spendingClient
        if (existing != null && url == spendingClientUrl) return existing
        return JsonFileClient(url, SpendingState.serializer(), connectTimeoutMs = 10_000, readTimeoutMs = 15_000).also {
            spendingClient = it
            spendingClientUrl = url
        }
    }

    private fun getOrCreateFlowClient(): JsonFileClient<FlowState> {
        val url = settings.resolvedFlowUrl
        val existing = flowClient
        if (existing != null && url == flowClientUrl) return existing
        return JsonFileClient(url, FlowState.serializer(), connectTimeoutMs = 10_000, readTimeoutMs = 15_000).also {
            flowClient = it
            flowClientUrl = url
        }
    }

    /** Bộ lọc cục bộ tab OPT: đổi tức thì, không gọi mạng. */
    fun setOptSideFilter(f: OptionsSideFilter) {
        _ui.update { it.copy(optSideFilter = f) }
    }

    fun setOptExpiryFilter(label: String?) {
        _ui.update { it.copy(optExpiryFilter = label) }
    }

    fun setOptExecMode(m: OptionsExecMode) {
        _ui.update { it.copy(optExecMode = m) }
    }

    /** Lý do lỗi explorer.json đã báo gần nhất — chỉ báo lại khi lý do ĐỔI. */
    private var lastExplorerDiag: String? = null

    /**
     * Ghi một dòng chẩn đoán khi explorer.json không đọc được (xem chỗ gọi). Mỗi lần
     * báo là một POST /diag, mà poll chạy 20 giây một lần — lỗi kéo dài không được
     * biến thành 180 request/giờ.
     */
    private fun diagExplorer(url: String, reason: String) {
        if (reason == lastExplorerDiag) return
        lastExplorerDiag = reason
        val app = settings.appContext
        BubbleDiag.report(
            app, "dbtop-explorer",
            detail = "fail reason=$reason url=${url.take(60)}",
        )
    }

    private fun getOrCreateOptionsClient(): JsonFileClient<OptionsAdvisorState> {
        val url = settings.resolvedOptionsAdvisorUrl
        val existing = optionsClient
        if (existing != null && url == optionsClientUrl) return existing
        return JsonFileClient(url, OptionsAdvisorState.serializer(), connectTimeoutMs = 10_000, readTimeoutMs = 15_000).also {
            optionsClient = it
            optionsClientUrl = url
        }
    }

    private fun getOrCreateExplorerClient(): JsonFileClient<ExplorerState> {
        val url = settings.resolvedExplorerUrl
        val existing = explorerClient
        if (existing != null && url == explorerClientUrl) return existing
        // ~400KB, không gzip qua dufs: 5s đọc dễ hụt lúc 4G yếu/tailscale vừa thức dậy.
        return JsonFileClient(
            url, ExplorerState.serializer(),
            connectTimeoutMs = 10_000, readTimeoutMs = 15_000,
            decode = ::decodeExplorer,
        ).also {
            explorerClient = it
            explorerClientUrl = url
        }
    }

    fun refreshNow() {
        viewModelScope.launch {
            refreshOnce(isBackgroundPoll = false)
        }
    }

    fun cycleMoneyDisplay() {
        _ui.update { it.copy(moneyDisplay = it.moneyDisplay.next()) }
        settings.dbtopMoneyDisplay = _ui.value.moneyDisplay.name
    }

    fun selectPage(page: Int) {
        val target = page.coerceIn(0, DbtopGroup.PAGE_COUNT - 1)
        _ui.update {
            it.copy(
                dashboardPage = target,
                selectedPositionKey = it.selectedPositionKey.takeIf { DbtopGroup.groupOf(target) == DbtopGroup.POS },
            )
        }
    }

    /** Mở đúng vị thế này (banner rủi ro): không đảo trạng thái như [togglePosition]. */
    fun showPosition(key: String) {
        _ui.update { it.copy(dashboardPage = DbtopGroup.POS.firstPage, selectedPositionKey = key) }
    }

    fun togglePosition(key: String) {
        _ui.update {
            it.copy(selectedPositionKey = if (it.selectedPositionKey == key) null else key)
        }
    }

    override fun onCleared() {
        stopPolling()
        super.onCleared()
    }

    companion object {
        private const val ACTIVE_POLL_INTERVAL_MS = 20_000L
        private const val MAX_BACKOFF_INTERVAL_MS = 60_000L
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(DbtopViewModel::class.java)) {
                        @Suppress("UNCHECKED_CAST")
                        return DbtopViewModel(
                            settings = SettingsRepository.getInstance(application),
                            cacheManager = DbtopCacheManager(application),
                        ) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}

private const val WATCH_CG_INTERVAL_MS = 30_000L
private const val WATCH_CG_BACKOFF_MS = 90_000L
