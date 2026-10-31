package com.jossephus.chuchu.data.model.explorer

import com.jossephus.chuchu.data.model.dbtop.DbtopJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Decode ĐÚNG payload `explorer.json` đang được serve (rút gọn còn 2 gain + 2 trend).
 *
 * 26/10 (user: "cả lô token cũng mất luôn"): tab WATCH trống cả danh sách token LẪN
 * gainers. Cả hai đọc từ `ui.explorer`, nên nghi phạm là decode hỏng — khi đó
 * `JsonFileClient` trả `Failed` và state giữ `null`, màn hiện trạng thái rỗng.
 *
 * Fixture lấy từ file thật lúc 03:08 26/10, không phải đồ giả: nếu decode được ở
 * đây thì lỗi nằm ở đường mạng của máy, không phải ở model.
 */
class ExplorerRealPayloadTest {

    private val payload = """
{
 "ts": "03:08 26/10",
 "gain": [
  {
   "asset": "cap-4",
   "sym": "CAP",
   "name": "Cap",
   "rank": 194,
   "mcap": 169189522,
   "vol24": 114153163,
   "volx": 2.78,
   "chg24": 36.8,
   "chg7d": 57.3,
   "chg30d": 108.1,
   "px": 0.108417,
   "img": "https://coin-images.coingecko.com/coins/images/102174107/large/cap.jpg?1782391237",
   "driver": "riêng nó tăng, họ không tăng",
   "why": "Tin: Is CAP crypto’s 24% rally retail led? THIS positioning signal offers a clue (AMBCrypto)",
   "family": "Lending/Borrowing Protocols: cả họ 7d -1.1%"
  },
  {
   "asset": "stonk-3",
   "sym": "STONK",
   "name": "STONK",
   "rank": 271,
   "mcap": 103132331,
   "vol24": 17669580,
   "volx": 1.07,
   "chg24": 25.1,
   "chg7d": 42.0,
   "chg30d": -55.4,
   "px": 0.131462,
   "img": "https://coin-images.coingecko.com/coins/images/102175239/large/tscmgapqpfx5j4hu8gbs3aj85s7a.?1785895603",
   "driver": "riêng nó tăng, họ không tăng",
   "why": "Không có tin trong 48h — nhiều khả năng dòng tiền đầu cơ.",
   "family": "Launchpad: cả họ 7d -2.1%"
  }
 ],
 "trend": [
  {
   "sym": "PEARL",
   "name": "Pearl",
   "px": 1.9,
   "chg": -0.47786,
   "img": "https://coin-images.coingecko.com/coins/images/102173580/large/pearl.png?1780324634",
   "mc_rank": 91,
   "vol": 7199650
  },
  {
   "sym": "BTC",
   "name": "Bitcoin",
   "px": 80430,
   "chg": -0.07666,
   "img": "https://coin-images.coingecko.com/coins/images/1/large/bitcoin.png?1696501400",
   "mc_rank": 1,
   "vol": 12960448441
  }
 ],
 "imgs": {
  "BTC": "https://coin-images.coingecko.com/coins/images/1/large/bitcoin.png?1696501400",
  "ETH": "https://coin-images.coingecko.com/coins/images/279/large/ethereum.png?1696501628",
  "USDT": "https://coin-images.coingecko.com/coins/images/325/large/Tether.png?1696501661"
 },
 "hot": {
  "projects": [
   {
    "name": "Aero Basic",
    "slug": "aero-basic",
    "img": "https://icons.llamao.fi/icons/protocols/aero-basic?w=64",
    "age": 4,
    "tvl": 48918281,
    "g7": 1233652.4,
    "action": "WATCH",
    "why": "chưa có pool trên DefiLlama yields"
   },
   {
    "name": "Aero Slipstream",
    "slug": "aero-slipstream",
    "img": "https://icons.llamao.fi/icons/protocols/aero-slipstream?w=64",
    "age": 36,
    "tvl": 84716780,
    "g7": 2471.0,
    "action": "WATCH",
    "why": "chưa có pool trên DefiLlama yields"
   },
   {
    "name": "Morpho Midnight",
    "slug": "morpho-midnight",
    "img": "https://icons.llamao.fi/icons/protocols/morpho-midnight?w=64",
    "age": 94,
    "tvl": 112860713,
    "g7": 1118.3,
    "action": "WATCH",
    "why": "chưa có pool trên DefiLlama yields"
   },
   {
    "name": "Bucket Protocol V2",
    "slug": "bucket-protocol-v2",
    "img": "https://icons.llamao.fi/icons/protocols/bucket-protocol-v2?w=64",
    "age": 411,
    "tvl": 27889214,
    "g7": 214.8,
    "action": "WATCH",
    "why": "chưa có pool trên DefiLlama yields"
   },
   {
    "name": "KTON",
    "slug": "kton",
    "img": "https://icons.llamao.fi/icons/protocols/kton?w=64",
    "age": 536,
    "tvl": 7676430,
    "g7": 208.5,
    "action": "ENTRY",
    "why": "KTON 13.4% — phí gốc 13.4% là chính, pool $2.3M"
   },
   {
    "name": "Metric V1",
    "slug": "metric-v1",
    "img": "https://icons.llamao.fi/icons/protocols/metric-v1?w=64",
    "age": 12,
    "tvl": 17219822,
    "g7": 111.0,
    "action": "WATCH",
    "why": "chưa có pool trên DefiLlama yields"
   },
   {
    "name": "Plasma One",
    "slug": "plasma-one",
    "img": "https://icons.llamao.fi/icons/protocols/plasma-one?w=64",
    "age": null,
    "tvl": 30914069,
    "g7": 106.0,
    "action": "WATCH",
    "why": "chưa có pool trên DefiLlama yields"
   },
   {
    "name": "Stellar DeFi Hub",
    "slug": "stellar-defi-hub",
    "img": "https://icons.llamao.fi/icons/protocols/stellar-defi-hub?w=64",
    "age": 71,
    "tvl": 112521648,
    "g7": 104.4,
    "action": "WATCH",
    "why": "chưa có pool trên DefiLlama yields"
   }
  ],
  "pools": [
   {
    "pool": "8f93560a-8aa5-4673-aec6-4c42ce3b6369",
    "project": "uniswap-v3",
    "symbol": "AVA-WETH",
    "chain": "Ethereum",
    "tvl": 222245,
    "apy": 73.3,
    "base": 73.3,
    "age_d": 6,
    "grow7d": null,
    "why": "pool mới 6d",
    "stable": false,
    "outlier": false,
    "il_risk": "yes",
    "exposure": "multi"
   },
   {
    "pool": "d87a2b4b-50d5-587d-b816-ca9bb97587cc",
    "project": "spectra-v2",
    "symbol": "SJEUR",
    "chain": "Base",
    "tvl": 389826,
    "apy": 41.5,
    "base": 23.6,
    "age_d": 12,
    "grow7d": null,
    "why": "pool mới 12d",
    "stable": true,
    "outlier": false,
    "il_risk": "no",
    "exposure": "single"
   },
   {
    "pool": "6abca940-35f5-460b-92f2-039b02fb7038",
    "project": "stake-dao-yield",
    "symbol": "FRXETH-CVX",
    "chain": "Ethereum",
    "tvl": 118090,
    "apy": 38.3,
    "base": 2.3,
    "age_d": 2,
    "grow7d": null,
    "why": "pool mới 2d",
    "stable": false,
    "outlier": false,
    "il_risk": "yes",
    "exposure": "multi"
   },
   {
    "pool": "2c0157cf-7c00-5b95-98f0-ef5ec4eacf35",
    "project": "uniswap-v4",
    "symbol": "USDP-USDC",
    "chain": "Ethereum",
    "tvl": 63394,
    "apy": 37.1,
    "base": 37.1,
    "age_d": 7,
    "grow7d": null,
    "why": "pool mới 7d",
    "stable": true,
    "outlier": false,
    "il_risk": "no",
    "exposure": "multi"
   },
   {
    "pool": "3ba2731d-e9c6-52d7-b373-e9cf7cd28b8f",
    "project": "thena-integral",
    "symbol": "ETH-WBNB",
    "chain": "BSC",
    "tvl": 241197,
    "apy": 36.8,
    "base": 0,
    "age_d": 14,
    "grow7d": null,
    "why": "pool mới 14d",
    "stable": false,
    "outlier": false,
    "il_risk": "yes",
    "exposure": "multi"
   },
   {
    "pool": "3b0e9098-8475-53af-90b7-fafc8bf923a3",
    "project": "raydium-amm",
    "symbol": "WSOL-MONEYBIZ",
    "chain": "Solana",
    "tvl": 144955,
    "apy": 34.6,
    "base": 34.6,
    "age_d": 3,
    "grow7d": null,
    "why": "pool mới 3d",
    "stable": false,
    "outlier": false,
    "il_risk": "yes",
    "exposure": "multi"
   },
   {
    "pool": "6543b5ba-69a5-5931-9eb6-510064daca55",
    "project": "uniswap-v3",
    "symbol": "AERO-CBBTC",
    "chain": "Base",
    "tvl": 622337,
    "apy": 28.2,
    "base": 28.2,
    "age_d": 1,
    "grow7d": null,
    "why": "pool mới 1d",
    "stable": false,
    "outlier": false,
    "il_risk": "yes",
    "exposure": "multi"
   },
   {
    "pool": "c75d3d62-e552-4b54-ab22-9d3cd0f6cfc8",
    "project": "uniswap-v4",
    "symbol": "XRP-USDT",
    "chain": "BSC",
    "tvl": 83469,
    "apy": 27.6,
    "base": 27.6,
    "age_d": 14,
    "grow7d": null,
    "why": "pool mới 14d",
    "stable": false,
    "outlier": false,
    "il_risk": "yes",
    "exposure": "multi"
   }
  ],
  "gainers": [
   {
    "sym": "TAG",
    "name": "TAGGER",
    "img": "https://coin-images.coingecko.com/coins/images/53206/large/IMG_3196.png?1735664645",
    "chg24": 10.3,
    "chg7d": 2.8,
    "mcap": 53661718
   }
  ]
 },
 "details": {}
}
"""

    /**
     * 27/10: dossier thật có `facts.age_d` lẻ (cardboard-trade 6.5, urm 1.7). Khi model khai
     * Int, một số lẻ làm hỏng decode CẢ file: details rỗng + WATCH trống. Fixture rút từ
     * explorer.json lúc 01:09 27/10.
     */
    @Test
    fun `dossier co tuoi le van decode duoc ca file`() {
        val json = """
{"ts":"01:09 27/10","trend":[{"sym":"BTC","px":1.0,"mc_rank":1.0}],
 "details":{"cardboard-trade":{"slug":"cardboard-trade","name":"Cardboard","status":"ok",
   "verdict":"WATCH","confidence":0.6,"summary":"Sàn giao dịch thẻ bài on-chain.",
   "checked_at":1792990000.7,"facts":{"tvl":1200000.0,"g7":35.2,"age_d":6.5,"audits":2.0}},
  "urm":{"slug":"urm","name":"URM","facts":{"age_d":1.7}}}}
"""
        val s = DbtopJson.decodeFromString(ExplorerState.serializer(), json)
        assertEquals(2, s.details.size)
        assertEquals(6.5, s.details["cardboard-trade"]!!.facts.age!!, 0.0)
        assertEquals("Sàn giao dịch thẻ bài on-chain.", s.details["cardboard-trade"]!!.summary)
        assertEquals(1, s.trend.size)
        // Trường số nguyên nhận cả số thực — không để một trường lệch kiểu giết cả file.
        assertEquals(1, s.trend.single().mcRank)
        assertEquals(1792990000L, s.details["cardboard-trade"]!!.checkedAt)
        assertEquals(2, s.details["cardboard-trade"]!!.facts.audits)
    }

    @Test
    fun `payload thật decode được`() {
        val state = DbtopJson.decodeFromString(ExplorerState.serializer(), payload)
        assertEquals("03:08 26/10", state.ts)
        assertEquals(2, state.gain.size)
        assertEquals(2, state.trend.size)
        assertTrue("imgs phải có", state.imgs.isNotEmpty())
    }

    @Test
    fun `gainer giữ đủ số để vẽ dòng`() {
        val state = DbtopJson.decodeFromString(ExplorerState.serializer(), payload)
        val g = state.gain.first()
        assertEquals("CAP", g.sym)
        assertEquals(36.8, g.chg24!!, 0.001)
        assertEquals(0.108417, g.px!!, 1e-9)
        assertTrue("why phải có để hiện lý do", !g.why.isNullOrBlank())
    }

    @Test
    fun `trend giữ đủ số để vẽ dòng`() {
        val state = DbtopJson.decodeFromString(ExplorerState.serializer(), payload)
        val t = state.trend.first()
        assertTrue(t.sym.isNotBlank())
        assertTrue((t.px ?: 0.0) > 0.0)
    }

    /** 31/10: một mục lệch kiểu (sym là object, details hỏng) chỉ mất mục đó, không mất cả WATCH. */
    @Test
    fun `mot muc hong khong giet ca file`() {
        val json = """
{"ts":"18:16 31/10","gain":[{"sym":"OK1","chg24":30.1},{"sym":{"x":1},"chg24":"?"},{"sym":"OK2"}],
 "trend":[{"sym":"BTC","px":1.0}],"imgs":{"BTC":"u","BAD":[1]},
 "details":{"a":{"slug":"a","name":"A"},"b":[1,2]}}
"""
        val s = decodeExplorer(json)
        assertEquals("18:16 31/10", s.ts)
        assertEquals(listOf("OK1", "OK2"), s.gain.map { it.sym })
        assertEquals(1, s.trend.size)
        assertEquals(setOf("BTC"), s.imgs.keys)
        assertEquals(setOf("a"), s.details.keys)
    }

    /** File đang serve thật (nếu chạy trên máy pipeline) phải decode NGUYÊN KHỐI, không rơi xuống đường vá. */
    @Test
    fun `explorer json dang serve decode nguyen khoi`() {
        val f = java.io.File("/home/a/chuchu/market/out/explorer.json")
        org.junit.Assume.assumeTrue(f.exists())
        val s = DbtopJson.decodeFromString(ExplorerState.serializer(), f.readText())
        assertTrue("gain phải có", s.gain.isNotEmpty())
    }
}
