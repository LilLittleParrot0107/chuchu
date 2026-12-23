package com.jossephus.chuchu.ui.screens.Dbtop

import com.jossephus.chuchu.data.model.dbtop.DappDetail
import com.jossephus.chuchu.data.model.dbtop.DappRow
import com.jossephus.chuchu.data.model.dbtop.DataFreshness
import com.jossephus.chuchu.data.model.dbtop.DbtopState
import com.jossephus.chuchu.data.model.dbtop.OptionDetail
import com.jossephus.chuchu.data.model.dbtop.TokenPosition
import com.jossephus.chuchu.data.model.dbtop.UnderlyingAsset
import com.jossephus.chuchu.data.model.dbtop.WalletToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DbtopUiStateTest {

    private val state = DbtopState(
        rows = listOf(
            DappRow(name = "Call BTC", detail = DappDetail(option = OptionDetail())),
            DappRow(name = "Lending position", health = 1.5),
            DappRow(name = "Stable Pool"),
            DappRow(name = "Unclassified"),
        ),
    )

    @Test
    fun `dashboard defaults to the positions page without stale selection`() {
        val ui = DbtopUiState(state = state)

        assertEquals(0, ui.dashboardPage)
        assertEquals(DbtopGroup.POS, DbtopGroup.groupOf(ui.dashboardPage))
        assertNull(ui.selectedPositionKey)
    }

    @Test
    fun `position selection key includes protocol and source`() {
        val first = DappRow(name = "Vault", proto = "alpha", src = "wallet-a")
        val sameName = DappRow(name = "Vault", proto = "beta", src = "wallet-b")

        assertNotEquals(first.positionKey(), sameName.positionKey())
    }

    @Test
    fun `per day bo option da dao han nhu dbtop`() {
        val ui = DbtopUiState(
            state = DbtopState(
                rows = listOf(
                    DappRow(name = "expired", perday = 12.0, expiry = 999L),
                    DappRow(name = "live", perday = 5.5, expiry = 2_000L),
                    DappRow(name = "lending", perday = 3.0),
                ),
            ),
            freshness = DataFreshness.Fresh(ageSeconds = 30L),
            // currentPerDay an yield khi chua everLoaded (23/8) — test nay
            // kiem tra logic tru/bo option het han nen phai gia lap da load.
            everLoaded = true,
        )

        assertEquals(8.5, ui.currentPerDay(nowSec = 1_000L)!!, 0.001)
    }

    @Test
    fun `snapshot chet thi an yield nhu dbtop`() {
        val ui = DbtopUiState(
            state = DbtopState(rows = listOf(DappRow(perday = 99.0))),
            freshness = DataFreshness.Dead(ageSeconds = 8_000L),
        )

        assertEquals(null, ui.currentPerDay(nowSec = 1_000L))
    }

    @Test
    fun `buildWatchlist dung gia CoinGecko khi co, vi the van theo DeBank`() {
        val testState = DbtopState(
            px = mapOf("HYPE" to 84.0, "BTC" to 77000.0),
            walletTokens = listOf(WalletToken(sym = "HYPE", amt = 10.0, usd = 840.0, px = 84.0)),
            cg = mapOf("HYPE" to "hyperliquid", "WHYPE" to "hyperliquid"),
        )
        val quotes = mapOf("hyperliquid" to com.jossephus.chuchu.data.network.CgQuote(86.0, 3.5))
        val hype = testState.buildWatchlist(quotes = quotes).first { it.symbol == "HYPE" }
        assertEquals(86.0, hype.price, 0.001)
        assertEquals(860.0, hype.totalUsd, 0.001)
        assertEquals(3.5, hype.changePct24h!!, 0.001)
        // BTC không có mã trong cg → giữ giá DeBank.
        assertEquals(77000.0, testState.buildWatchlist(quotes = quotes).first { it.symbol == "BTC" }.price, 0.01)
    }

    @Test
    fun `buildWatchlist khong cong underlying cua option vao hold`() {
        // 14/11: call Rysk thế chấp 325 WHYPE, underlying cũng là 325 WHYPE đó — hold phải là 325, không phải 650.
        val testState = DbtopState(
            px = mapOf("HYPE" to 70.0, "BTC" to 77000.0),
            rows = listOf(DappRow(name = "Call WHYPE @75", proto = "Rysk", detail = DappDetail(
                collateral = listOf(TokenPosition(sym = "WHYPE", amt = 325.0, px = 70.0, usd = 22750.0)),
                option = OptionDetail(type = "Call", underlying = UnderlyingAsset(sym = "WHYPE", amt = 325.0, px = 70.0)),
            ))),
            walletTokens = listOf(WalletToken(sym = "HYPE", amt = 1.0, usd = 70.0, px = 70.0)),
        )
        val hype = testState.buildWatchlist().first { it.symbol == "HYPE" }
        assertEquals(22820.0, hype.totalUsd, 0.01)
    }

    @Test
    fun `buildWatchlist always includes and pins BTC first even with zero holdings`() {
        val testState = DbtopState(
            px = mapOf("ETH" to 2500.0, "BTC" to 77000.0, "MON" to 0.025),
            walletTokens = listOf(
                WalletToken(sym = "ETH", amt = 1.0, usd = 2500.0, px = 2500.0),
            ),
        )

        val watchlist = testState.buildWatchlist()
        assertEquals(2, watchlist.size)
        assertEquals("BTC", watchlist[0].symbol)
        assertEquals(77000.0, watchlist[0].price, 0.01)
        assertEquals(0.0, watchlist[0].totalUsd, 0.01)
        assertEquals("ETH", watchlist[1].symbol)
    }

    @Test
    fun `buildWatchlist subtracts borrowed tokens from totalUsd`() {
        val testState = DbtopState(
            px = mapOf("BTC" to 70000.0),
            rows = listOf(
                DappRow(
                    proto = "Lending",
                    detail = DappDetail(
                        supply = listOf(TokenPosition(sym = "BTC", amt = 2.0, px = 70000.0, usd = 140000.0)),
                        borrow = listOf(TokenPosition(sym = "BTC", amt = 0.5, px = 70000.0, usd = 35000.0)),
                    ),
                ),
            ),
        )
        val watchlist = testState.buildWatchlist()
        assertEquals(1, watchlist.size)
        assertEquals("BTC", watchlist[0].symbol)
        assertEquals(105000.0, watchlist[0].totalUsd, 0.01)
    }

    @Test
    fun `buildWatchlist respects dynamic benchmarks from state`() {
        val testState = DbtopState(
            benchmarks = listOf("SOL"),
            px = mapOf("SOL" to 150.0, "BTC" to 70000.0),
        )
        val watchlist = testState.buildWatchlist()
        assertEquals(1, watchlist.size)
        assertEquals("SOL", watchlist[0].symbol)
    }

    @Test
    fun `buildWatchlist normalizes FBTC to BTC and aggregates`() {
        val testState = DbtopState(
            px = mapOf("BTC" to 70000.0),
            walletTokens = listOf(
                WalletToken(sym = "FBTC", amt = 0.1, px = 70000.0, usd = 7000.0),
            ),
        )
        val watchlist = testState.buildWatchlist()
        assertEquals(1, watchlist.size)
        assertEquals("BTC", watchlist[0].symbol)
        assertEquals(7000.0, watchlist[0].totalUsd, 0.01)
    }

    @Test
    fun `buildWatchlist retains net debt positions exceeding 100 USD threshold`() {
        val testState = DbtopState(
            benchmarks = listOf("BTC"),
            px = mapOf("BTC" to 70000.0, "ETH" to 2500.0),
            rows = listOf(
                DappRow(
                    proto = "Aave",
                    detail = DappDetail(
                        borrow = listOf(TokenPosition(sym = "ETH", amt = 2.0, px = 2500.0, usd = 5000.0)),
                    ),
                ),
            ),
        )
        val watchlist = testState.buildWatchlist()
        assertEquals(2, watchlist.size)
        assertEquals("BTC", watchlist[0].symbol)
        assertEquals("ETH", watchlist[1].symbol)
        assertEquals(-5000.0, watchlist[1].totalUsd, 0.01)
    }

    @Test
    fun `buildWatchlist resolves mixed-case aliases in px24 such as cbBTC`() {
        val testState = DbtopState(
            benchmarks = listOf("BTC"),
            px = mapOf("BTC" to 70000.0),
        )
        val watchlist = testState.buildWatchlist(px24 = mapOf("cbBTC" to 68000.0))
        assertEquals(1, watchlist.size)
        assertEquals("BTC", watchlist[0].symbol)
        assertEquals(2.94, watchlist[0].changePct24h!!, 0.01)
    }

    @Test
    fun `buildWatchlist filters out NaN or non-finite prices`() {
        val testState = DbtopState(
            benchmarks = listOf("BTC"),
            px = mapOf("BTC" to Double.NaN),
        )
        val watchlist = testState.buildWatchlist()
        assertEquals(0, watchlist.size)
    }

    @Test
    fun `formatMoney formats negative VND and boundary rounding cleanly`() {
        assertEquals("-₫13.0M", formatMoney(-500.0, MoneyDisplay.VND, 26_000.0))
        assertEquals("₫1.0M", formatMoney(999_600.0, MoneyDisplay.VND, 1.0))
        assertEquals("₫1.00B", formatMoney(999_960_000.0, MoneyDisplay.VND, 1.0))
        assertEquals("••••", formatMoney(-500.0, MoneyDisplay.HIDDEN, 26_000.0))
    }
}
