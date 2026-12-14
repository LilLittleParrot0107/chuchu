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

    @Test
    fun decodesPackage2FieldsAndSortsByTailEdgeApr() {
        val raw = """
            {
              "ts": 1797258000,
              "asset": "HYPE",
              "lotSize": 300,
              "market": {
                "spot": 62.57,
                "chg3d": 8.6,
                "chg7d": 5.1,
                "rvModel": "HAR-YZ",
                "rvYz3d": 61.7,
                "rvYz7d": 79.9,
                "rvYz90d": 90.8,
                "rvRef": 82.1,
                "atmIv": 78.3,
                "ivRv": 0.95,
                "skew25": 7.5,
                "ivPercentile": 64.0,
                "skewZ": 1.15,
                "historySamples": 24,
                "swing": {
                  "code": "PUMP_CALL_WINDOW",
                  "label": "CỬA SỔ BÁN CALL",
                  "tone": "GREEN",
                  "chg3d": 8.6,
                  "low30d": 52.0,
                  "high30d": 69.5,
                  "range30dPos": 60.0,
                  "note": "HYPE tăng +8.6%/3d"
                }
              },
              "portfolio": {
                "deriveDeltaHype": -124.2,
                "netDeltaHype": 134.8,
                "deriveGammaHype": -46.87,
                "netGammaHype": -49.1,
                "dailyBreakevenPct": 4.4,
                "dailyThetaUsd": 178.85,
                "health": 2.17,
                "freeMarginUsd": 9735,
                "equityUsd": 21948,
                "liqUpPrice": 75.54,
                "liqUpPct": 20.7,
                "liqDownPrice": 18.04,
                "liqDownPct": -71.2,
                "stressGrid": [
                  {"shockPct": -20, "ivShockPct": 25, "spotShock": 50.06, "derivePnlUsd": -2189, "derivePnlPct": -10.0, "deriveEquityUsd": 19759, "totalPnlUsd": -6080, "liqBreach": false},
                  {"shockPct": 35, "ivShockPct": 40, "spotShock": 84.47, "derivePnlUsd": -14440, "derivePnlPct": -65.8, "deriveEquityUsd": 7508, "totalPnlUsd": -12875, "liqBreach": true}
                ],
                "openPositions": [
                  {"venue": "Derive", "name": "Call @72.5 (18/12)", "type": "Call", "strike": 72.5, "dte": 3.7, "qty": 150, "closeAskPx": 0.10, "closeMakerPx": 0.08, "takerHarvestedPct": 84, "harvestedPct": 88, "action": "TAKE_PROFIT", "reason": "Đã ăn 88%", "priority": 2}
                ]
              },
              "offers": [
                {
                  "id": "HYPE-20261225-77_5-C",
                  "type": "Call",
                  "strike": 77.5,
                  "expiryLabel": "25/12",
                  "dte": 10.7,
                  "delta": 0.15,
                  "iv": 79.0,
                  "takerIv": 75.5,
                  "markIv": 82.0,
                  "rvRef": 85.9,
                  "ivRv": 0.92,
                  "takerIvRv": 0.88,
                  "fairRv": 0.45,
                  "fairEmp": 0.62,
                  "fairTail": 0.62,
                  "empItmPct": 11.2,
                  "makerPx": 0.36,
                  "takerPx": 0.31,
                  "netApr": 19.6,
                  "takerApr": 16.9,
                  "romApr": 38,
                  "edgePct": -25.0,
                  "empEdgePct": -72.2,
                  "tailEdgeApr": -14.0,
                  "edgeUsdPerDay": -7.3,
                  "takerEdgeUsdPerDay": -8.7,
                  "breakeven": 77.86,
                  "beBufferPct": 24.4,
                  "takerBreakeven": 77.81,
                  "takerBeBufferPct": 24.3,
                  "deltaImUsd": 3192,
                  "pm2Valid": true,
                  "maxSafeQty": 175,
                  "score": 28,
                  "grade": "SKIP",
                  "takerScore": 28,
                  "takerGrade": "SKIP",
                  "bestVenue": "Derive",
                  "advice": "Maker advice",
                  "takerAdvice": "Taker advice",
                  "spread": {
                    "wingId": "HYPE-20261225-95-C",
                    "wingStrike": 95.0,
                    "wingAskPx": 0.15,
                    "wingAskDepth": 203,
                    "wingCostPct": 42,
                    "netPrem": 0.21,
                    "width": 17.5,
                    "maxLossLotUsd": 5187,
                    "deltaImUsd": 809,
                    "imSavedUsd": 2383,
                    "imSavedPct": 75,
                    "romApr": 265,
                    "pm2Valid": true,
                    "maxSafeQty": 275
                  }
                }
              ]
            }
        """.trimIndent()

        val state = DbtopJson.decodeFromString(OptionsAdvisorState.serializer(), raw)
        assertEquals("HAR-YZ", state.market.rvModel)
        assertEquals("PUMP_CALL_WINDOW", state.market.swing?.code)
        assertEquals(64.0, state.market.ivPercentile)
        assertEquals(4.4, state.portfolio.dailyBreakevenPct)
        assertEquals(75.54, state.portfolio.liqUpPrice)
        assertEquals(2, state.portfolio.stressGrid.size)
        assertTrue(state.portfolio.stressGrid.last().liqBreach)

        val o = state.offers.first()
        assertEquals(0.62, o.fairEmp)
        assertEquals(-72.2, o.effectiveTailEdgePct(OptionsExecMode.MAKER), 1e-6)
        assertEquals(75.5, o.effectiveIv(OptionsExecMode.TAKER), 1e-6)
        assertEquals(0.88, o.effectiveIvRv(OptionsExecMode.TAKER), 1e-6)
        assertEquals(77.81, o.effectiveBreakeven(OptionsExecMode.TAKER), 1e-6)
        assertEquals(-8.7, o.effectiveEdgeUsdPerDay(OptionsExecMode.TAKER)!!, 1e-6)
        assertEquals("Taker advice", o.effectiveAdvice(OptionsExecMode.TAKER))
        assertEquals(175, o.maxSafeQty)
        assertEquals(95.0, o.spread?.wingStrike)
        assertEquals(75.0, o.spread?.imSavedPct)
        assertEquals(275, o.spread?.maxSafeQty)

        // Tie-breaker prefers higher tailEdgeApr when scores are equal
        val tie = filterOptionOffers(
            listOf(
                OptionsOffer(id = "low", type = "Put", score = 60, tailEdgeApr = 6.0, empEdgePct = 30.0, netApr = 30.0),
                OptionsOffer(id = "high", type = "Put", score = 60, tailEdgeApr = 12.5, empEdgePct = 18.0, netApr = 65.0),
            ),
        )
        assertEquals(listOf("high", "low"), tie.map { it.id })
    }
}
