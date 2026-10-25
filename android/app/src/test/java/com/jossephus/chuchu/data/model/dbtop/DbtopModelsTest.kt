package com.jossephus.chuchu.data.model.dbtop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DbtopModelsTest {

    private val sampleJson = """
    {
      "ts": 1787331339,
      "addr": "0xe0bcc717cd73a85da94099320963dcf0009737d7",
      "netWorth": 83266.16149807558,
      "defi": 83152.55025845605,
      "wallet": 113.6112396195322,
      "rows": [
        {
          "name": "Call UBTC @65k",
          "proto": "Rysk",
          "cap": 12568.56,
          "perday": 7.25,
          "apr": 21.05,
          "src": "hợp đồng",
          "expiry": 1787904000,
          "detail": {
            "netUsd": 13036.76,
            "option": {
              "type": "Call",
              "strike": 65000.0,
              "strikeTotal": 13000,
              "expiry": 1787904000,
              "itmUsd": 2409.66,
              "dte": 13.94,
              "prem": 101.06,
              "apr": 21.05
            }
          }
        },
        {
          "name": "neverland · Lending",
          "proto": "neverland",
          "cap": 26492.40,
          "perday": 15.20,
          "apr": 20.95,
          "health": 1.129567,
          "liqDrop": 11.47,
          "liqPx": 0.0278,
          "liqAt": 0.0246,
          "debt": 29676.04,
          "coll": 56167.85,
          "lev": 2.12
        }
      ],
      "curve": [
        [1787221669, 74378.8],
        [1787331339, 83266.16]
      ],
      "daily": [
        ["2026-08-20", 49.2486, 0.564],
        ["2026-08-21", 48.556, 0.7053]
      ],
      "roll": [
        {
          "asset": "UBTC",
          "type": "Call",
          "strike": 80000.0,
          "apr": 44.75,
          "days": 14,
          "spot": 77464.84,
          "cap": 0.0
        }
      ]
    }
    """.trimIndent()

    @Test
    fun testParseStateJson() {
        val state = DbtopJson.decodeFromString<DbtopState>(sampleJson)
        assertEquals("0xe0bcc717cd73a85da94099320963dcf0009737d7", state.addr)
        assertEquals(83266.16, state.netWorth, 0.01)
        assertEquals(2, state.rows.size)
        assertEquals("Call UBTC @65k", state.rows[0].name)
        assertEquals("Rysk", state.rows[0].proto)
        assertEquals("Call", state.rows[0].detail?.option?.type)
        assertEquals(13000.0, state.rows[0].detail?.option?.strikeTotal)

        assertEquals("neverland · Lending", state.rows[1].name)
        assertEquals(1.129567, state.rows[1].health!!, 0.0001)
        assertEquals(2.12, state.rows[1].lev!!, 0.01)

        assertEquals(2, state.curve.size)
        assertEquals(1787221669L, state.curve[0].ts)
        assertEquals(74378.8, state.curve[0].nw, 0.1)

        assertEquals(2, state.daily.size)
        assertEquals("2026-08-20", state.daily[0].date)
        assertEquals(49.2486, state.daily[0].yieldUsd, 0.0001)

        assertEquals(1, state.roll.size)
        assertEquals("UBTC", state.roll[0].asset)
        assertEquals(44.75, state.roll[0].apr, 0.01)
    }


    @Test
    fun healthRiskUsesOneThresholdSource() {
        assertEquals(HealthRisk.Critical, healthRisk(1.14))
        assertEquals(HealthRisk.Warning, healthRisk(1.15))
        assertEquals(HealthRisk.Warning, healthRisk(1.1496)) // hiển thị 1.15x
        assertEquals(HealthRisk.Critical, healthRisk(1.144))
        assertEquals(HealthRisk.Warning, healthRisk(1.24))
        assertEquals(HealthRisk.Safe, healthRisk(1.25))
        assertEquals(null, healthRisk(null))
        assertEquals(null, healthRisk(0.0))
    }

    @Test
    fun testDeFiFormatter() {
        assertEquals("$83,266.16", DeFiFormatter.formatUsd(83266.1615))
        assertEquals("$83.3k", DeFiFormatter.formatUsdCompact(83266.16))
        assertEquals("$543", DeFiFormatter.formatUsdCompact(543.15))
        assertEquals("$77,232.10", DeFiFormatter.formatTokenPrice(77232.10))
        assertEquals("$0.02784", DeFiFormatter.formatTokenPrice(0.0278364))
        assertEquals("+10.19%", DeFiFormatter.formatPercent(10.19))
        assertEquals("-0.36%", DeFiFormatter.formatPercent(-0.36))
    }

    /**
     * Bốn lỗi biên của `formatUsdCompact`, đo bằng cách chạy chính công thức cũ:
     *
     *     $999,999     -> "$1000.0k"   (vượt ngưỡng đơn vị, phải "$1.0M")
     *     $999,999,999 -> "$1000.0M"   (phải "$1.0B")
     *     $999.5       -> "$1,000"     (mất hậu tố k, phải "$1.0k")
     *     $0.99999     -> "$1.0000"    (làm tròn lên trong khi vẫn ở nhánh <$1)
     *
     * Nguyên nhân chung: chọn đơn vị theo giá trị THÔ rồi mới làm tròn, nên số đã
     * làm tròn có thể vượt ngưỡng của đơn vị nhỏ hơn.
     */
    @Test
    fun testUsdCompactRoundingBoundaries() {
        assertEquals("$1.0M", DeFiFormatter.formatUsdCompact(999_999.0))
        assertEquals("$1.0M", DeFiFormatter.formatUsdCompact(999_950.0))
        assertEquals("$1.0B", DeFiFormatter.formatUsdCompact(999_999_999.0))
        assertEquals("$1.0k", DeFiFormatter.formatUsdCompact(999.5))
        // $999.4 vẫn phải ở dạng số đầy đủ, không nhảy lên 1.0k.
        assertEquals("$999", DeFiFormatter.formatUsdCompact(999.4))
        // Dưới $1: làm tròn 4 chữ số không được vượt lên 1.0000.
        assertEquals("$1.0000", DeFiFormatter.formatUsdCompact(0.99999))
        assertEquals("$0.5000", DeFiFormatter.formatUsdCompact(0.5))
        assertEquals("<$0.0001", DeFiFormatter.formatUsdCompact(0.00001))
    }

    /**
     * `null` KHÁC `0`. 42/185 dự án chưa có `growth7d` và 19 chưa có TVL — hiện
     * "0.0%"/"$0" khiến người đọc tưởng dự án đứng yên hoặc đã chết, trong khi sự
     * thật là chưa có số.
     */
    @Test
    fun testNullIsNotZero() {
        assertEquals("—", DeFiFormatter.formatPercent(null))
        assertEquals("—", DeFiFormatter.formatUsdCompact(null))
        // Số 0 thật thì vẫn phải hiện 0.
        assertEquals("0.00%", DeFiFormatter.formatPercent(0.0))
        assertEquals("$0", DeFiFormatter.formatUsdCompact(0.0))
    }

}
