package com.jossephus.chuchu.ui.screens.Dbtop

import com.jossephus.chuchu.data.model.dbtop.DappDetail
import com.jossephus.chuchu.data.model.dbtop.DappRow
import com.jossephus.chuchu.data.model.dbtop.DbtopState
import com.jossephus.chuchu.data.model.dbtop.TokenPosition
import com.jossephus.chuchu.data.model.dbtop.WalletToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `buildWatchlist` với DỮ LIỆU THẬT của tài khoản, không phải đồ giả.
 *
 * 26/10 (user: "scan token bên dashboard ngỏm"): tab WATCH trống. Điều tra ra
 * `debank/state.json` có 12 `walletTokens` và 10 `rows`, nhưng `px` chỉ chứa BỐN
 * ký hiệu: ETH, HYPE, MON, BTC. Mọi token khác đều bị nhánh
 * `currentPx <= 0 -> return null` loại, và ngưỡng `grossUsd < 100` loại thêm
 * phần còn lại — nên danh sách rỗng dù dữ liệu vẫn về đều mỗi giờ.
 */
class BuildWatchlistRealDataTest {

    /** Số dư thật lúc 03:02 26/10, đã rút gọn còn các token lớn. */
    private fun realState() = DbtopState(
        px = mapOf("ETH" to 2351.78, "HYPE" to 77.164, "MON" to 0.02132293, "BTC" to 80567.53),
        benchmarks = listOf("BTC"),
        walletTokens = listOf(
            WalletToken(sym = "ETH", amt = 0.003373475935203941, usd = 7.933673234893925, px = 2351.78),
        ),
        rows = listOf(
            DappRow(
                proto = "Lending",
                name = "Monad lending",
                cap = 40000.0,
                detail = DappDetail(
                    supply = listOf(
                        TokenPosition(sym = "shMON", amt = 1000.0, px = 38.12431, usd = 38124.31),
                        TokenPosition(sym = "WMON", amt = 117000.0, px = 0.0214, usd = 2512.0),
                        TokenPosition(sym = "MON", amt = 2418.0, px = 0.0213, usd = 51.55),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `lst variants collapse to the base token and use its price`() {
        // shMON + WMON + MON đều là MON; gộp lại $40.687 trên giá MON có trong `px`.
        val list = realState().buildWatchlist()
        val mon = list.firstOrNull { it.symbol == "MON" }
        assertTrue("MON phải có trong watchlist, thực tế: ${list.map { it.symbol }}", mon != null)
        assertEquals(40687.86, mon!!.totalUsd, 0.5)
        assertEquals(0.02132293, mon.price, 1e-9)
    }

    @Test
    fun `btc benchmark is always present`() {
        val list = realState().buildWatchlist()
        assertEquals("BTC", list[0].symbol)
        assertEquals(80567.53, list[0].price, 0.01)
    }

    @Test
    fun `eth below the hundred dollar floor is hidden but btc stays`() {
        // ETH chỉ $7,93 — dưới ngưỡng $100, và không phải benchmark -> ẩn.
        // Đây là hành vi ĐÚNG: ví có $8 ETH không đáng một dòng trong watchlist.
        val list = realState().buildWatchlist()
        assertTrue("ETH $7.93 phải bị ẩn", list.none { it.symbol == "ETH" })
        assertTrue("BTC là benchmark nên luôn hiện", list.any { it.symbol == "BTC" })
    }

    @Test
    fun `token with real value but no price is dropped`() {
        // USDG $43k nhưng `px` không có USDG -> bị loại bởi `currentPx <= 0`.
        // Test này ghi lại ĐÚNG hành vi hiện tại; nếu sau này thêm đường lấy giá
        // dự phòng thì nó phải đổi thành "phải có mặt".
        val state = realState().copy(
            rows = listOf(
                DappRow(
                    proto = "Lending",
                    name = "x",
                    detail = DappDetail(
                        supply = listOf(TokenPosition(sym = "USDG", amt = 43000.0, px = 1.0, usd = 43000.0)),
                    ),
                ),
            ),
        )
        assertTrue(state.buildWatchlist().none { it.symbol == "USDG" })
    }
}
