package com.jossephus.chuchu.ui.screens.Terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalTabStripScrollTest {
    @Test
    fun `tab already in view does not scroll`() {
        assertNull(scrollToReveal(bounds = 100 until 220, scroll = 0, viewport = 600))
        assertNull(scrollToReveal(bounds = 1000 until 1200, scroll = 800, viewport = 600))
    }

    @Test
    fun `tab clipped on the left scrolls back to its start`() {
        assertEquals(150, scrollToReveal(bounds = 150 until 300, scroll = 200, viewport = 600))
        assertEquals(0, scrollToReveal(bounds = 0 until 120, scroll = 500, viewport = 600))
    }

    @Test
    fun `tab clipped on the right scrolls just far enough to show its end`() {
        assertEquals(100, scrollToReveal(bounds = 500 until 700, scroll = 0, viewport = 600))
        assertEquals(1900, scrollToReveal(bounds = 2300 until 2500, scroll = 1000, viewport = 600))
    }
}
