package com.jossephus.chuchu.data.model.dbtop

import com.jossephus.chuchu.ui.screens.Dbtop.DbtopGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OptionsAdvisorTest {

    @Test
    fun decodesLiveSchemaSafely() {
        val raw = """
            {
              "ts": 1797246000,
              "asset": "HYPE",
              "lotSize": 300,
              "market": {
                "spot": 61.762,
                "chg24h": -1.2,
                "rv3d": 53.8,
                "rv7d": 75.9,
                "rv14d": 110.0,
                "rv30d": 105.1,
                "fundingApr": 11.0,
                "atmIv": 78.9,
                "rvRef": 86.1,
                "ivRv": 0.92,
                "skew25": 9.0
              },
              "regime": {
                "signal": "YELLOW",
                "headline": "ƯU TIÊN BÁN PUT",
                "detail": "Put đắt hơn Call +9.0 vol",
                "hotCount": 0,
                "goodCount": 2
              },
              "termStructure": [
                {"expiry": 1797580800, "ymd": "20261218", "label": "18/12", "dte": 3.9, "atmIv": 78.9, "skew25": 9.0, "rvRef": 86.1, "ivRv": 0.92}
              ],
              "portfolio": {
                "deriveDeltaHype": -36.2,
                "netDeltaHype": 207.8,
                "dailyThetaUsd": 136.24,
                "health": 2.81,
                "freeMarginUsd": 12563,
                "equityUsd": 22000,
                "openPositions": [
                  {"venue": "Derive", "name": "Call @72.5 (18/12)", "type": "Call", "strike": 72.5, "dte": 3.9, "qty": 100, "harvestedPct": 90, "bufferPct": 17.4, "delta": 0.04, "imUsd": 1697, "action": "TAKE_PROFIT", "reason": "Đã ăn 90% prem", "priority": 2}
                ]
              },
              "offers": [
                {
                  "id": "HYPE-20261218-55-P",
                  "type": "Put",
                  "strike": 55.0,
                  "expiryLabel": "18/12",
                  "dte": 3.9,
                  "delta": 0.11,
                  "iv": 96.2,
                  "rvRef": 86.1,
                  "ivRv": 1.12,
                  "fairRv": 0.231,
                  "makerPx": 0.297,
                  "takerPx": 0.265,
                  "netApr": 51.0,
                  "takerApr": 45.5,
                  "edgePct": 22.2,
                  "takerEdgePct": 12.8,
                  "pctDeribit": 91.0,
                  "takerPctDeribit": 81.0,
                  "score": 71,
                  "grade": "GOOD",
                  "takerScore": 58,
                  "takerGrade": "GOOD",
                  "bestVenue": "Derive",
                  "takerVenue": "Rysk",
                  "pmFit": "OFFSET"
                }
              ]
            }
        """.trimIndent()

        val state = DbtopJson.decodeFromString(OptionsAdvisorState.serializer(), raw)
        assertEquals("HYPE", state.asset)
        assertEquals("YELLOW", state.regime.signal)
        assertEquals(1, state.termStructure.size)
        assertEquals("TAKE_PROFIT", state.portfolio.openPositions.first().action)
        val o = state.offers.first()
        assertEquals("GOOD", o.effectiveGrade(OptionsExecMode.MAKER))
        assertEquals(71, o.effectiveScore(OptionsExecMode.MAKER))
        assertEquals("Derive", o.effectiveVenue(OptionsExecMode.MAKER))
        assertEquals(58, o.effectiveScore(OptionsExecMode.TAKER))
        assertEquals("Rysk", o.effectiveVenue(OptionsExecMode.TAKER))
    }

    @Test
    fun filtersAndSortsByModeAndSideAndExpiry() {
        val offers = listOf(
            OptionsOffer(id = "p18", type = "Put", expiryLabel = "18/12", score = 70, takerScore = 50, edgePct = 20.0, takerEdgePct = 10.0),
            OptionsOffer(id = "c18", type = "Call", expiryLabel = "18/12", score = 60, takerScore = 75, edgePct = 12.0, takerEdgePct = 22.0),
            OptionsOffer(id = "p25", type = "Put", expiryLabel = "25/12", score = 65, takerScore = 62, edgePct = 15.0, takerEdgePct = 14.0),
        )

        val makerAll = filterOptionOffers(offers, OptionsSideFilter.ALL, null, OptionsExecMode.MAKER)
        assertEquals(listOf("p18", "p25", "c18"), makerAll.map { it.id })

        val takerAll = filterOptionOffers(offers, OptionsSideFilter.ALL, null, OptionsExecMode.TAKER)
        assertEquals(listOf("c18", "p25", "p18"), takerAll.map { it.id })

        val put25 = filterOptionOffers(offers, OptionsSideFilter.PUT, "25/12", OptionsExecMode.MAKER)
        assertEquals(listOf("p25"), put25.map { it.id })

        assertEquals(DbtopGroup.OPT, DbtopGroup.groupOf(3))
        assertEquals(DbtopGroup.OPT, DbtopGroup.groupOf(99))
        assertTrue(DbtopGroup.OPT.tab == "OPT")
    }
}
