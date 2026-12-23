package com.jossephus.chuchu.ui.layout

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowSizeTest {

    private companion object {
        const val CARD_MIN_WIDTH_DP = 290f
    }

    @Test
    fun `gridColumns scales cleanly across phone foldable and wide panes`() {
        assertEquals(1, gridColumns(410.dp - 20.dp, CARD_MIN_WIDTH_DP.dp, gap = 10.dp))
        assertEquals(2, gridColumns(612.dp - 20.dp, CARD_MIN_WIDTH_DP.dp, gap = 10.dp))
        assertEquals(2, gridColumns(746.dp - 20.dp, CARD_MIN_WIDTH_DP.dp, gap = 10.dp))
        assertEquals(1, gridColumns(120.dp, CARD_MIN_WIDTH_DP.dp))
        assertEquals(12, gridColumns(6000.dp, CARD_MIN_WIDTH_DP.dp))
    }

    @Test
    fun `gridColumns never drops below minimum card width`() {
        listOf(410, 600, 853, 1000, 1400).forEach { w ->
            val cols = gridColumns(w.dp - 20.dp, CARD_MIN_WIDTH_DP.dp, gap = 10.dp)
            val cardW = (w.dp - 20.dp - 10.dp * (cols - 1)) / cols
            assertTrue(
                "at ${w}dp: $cols cols gives card ${cardW.value}dp < ${CARD_MIN_WIDTH_DP}dp",
                cardW.value >= CARD_MIN_WIDTH_DP,
            )
        }
    }

    @Test
    fun `gridColumns respects explicit 350dp card width`() {
        assertEquals(1, gridColumns(410.dp - 20.dp, 350.dp, gap = 10.dp))
        assertEquals(2, gridColumns(746.dp - 20.dp, 350.dp, gap = 10.dp))
    }

    @Test
    fun `windowSize breakpoints match compact medium and expanded bounds`() {
        assertEquals(WindowSize.Compact, WindowSize.of(410.dp))
        assertEquals(WindowSize.Expanded, WindowSize.of(853.dp))
        assertEquals(WindowSize.Medium, WindowSize.of(614.dp))
        assertEquals(WindowSize.Compact, WindowSize.of(599.dp))
        assertEquals(WindowSize.Medium, WindowSize.of(600.dp))
        assertEquals(WindowSize.Medium, WindowSize.of(839.dp))
        assertEquals(WindowSize.Expanded, WindowSize.of(840.dp))
    }
}
