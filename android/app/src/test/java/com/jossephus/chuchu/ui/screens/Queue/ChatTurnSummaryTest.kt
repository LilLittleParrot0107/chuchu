package com.jossephus.chuchu.ui.screens.Queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Paseo-style turn summary: tool của một lượt gom thành 1 dòng, mở ra xem children. */
class ChatTurnSummaryTest {
    private fun m(role: String, text: String = "", name: String = "", off: Long = 0L, sub: Int = 0) =
        ChatMessage(role = role, uuid = "$role:$off:$sub", ts = "", text = text,
            toolName = name, offset = off, sub = sub)

    @Test fun `tool cua mot luot gom thanh summary`() {
        val out = collapseAssistantTurns(listOf(
            m("user", "q", off = 1),
            m("tool", name = "read", off = 2),
            m("tool", name = "read", off = 3),
            m("tool", name = "edit", off = 4),
            m("assistant", "answer", off = 5),
        ))
        assertEquals(listOf("user", "summary", "assistant"), out.map { it.role })
        assertEquals("2 read · 1 edit", out[1].text)
        assertEquals(3, out[1].children.size)
        assertEquals("read", out[1].children[0].toolName)
        assertTrue(out[1].key.startsWith("u:summary:"))
    }

    @Test fun `tool cua luot sau khong bi gop vao luot truoc`() {
        val out = collapseAssistantTurns(listOf(
            m("user", "q1", off = 1),
            m("tool", name = "shell", off = 2),
            m("assistant", "a1", off = 3),
            m("user", "q2", off = 4),
            m("tool", name = "edit", off = 5),
            m("assistant", "a2", off = 6),
        ))
        assertEquals(listOf("user", "summary", "assistant", "user", "summary", "assistant"),
            out.map { it.role })
        assertEquals("1 shell", out[1].text)
        assertEquals("1 edit", out[4].text)
    }

    @Test fun `khong co tool thi khong chen summary`() {
        val out = collapseAssistantTurns(listOf(
            m("user", "q", off = 1),
            m("assistant", "a", off = 2),
        ))
        assertEquals(listOf("user", "assistant"), out.map { it.role })
    }

    @Test fun `think bi bo va tool sau assistant van co summary`() {
        val out = collapseAssistantTurns(listOf(
            m("user", "q", off = 1),
            m("assistant", "a", off = 2),
            m("think", off = 3),
            m("tool", name = "grep", off = 4),
        ))
        assertEquals(listOf("user", "assistant", "summary"), out.map { it.role })
        assertEquals("1 search", out[2].text)
    }

    @Test fun `toolCategory map cac ten pho bien`() {
        assertEquals("read", toolCategory("Read"))
        assertEquals("edit", toolCategory("apply_patch"))
        assertEquals("shell", toolCategory("bash"))
        assertEquals("search", toolCategory("Glob"))
        assertEquals("web", toolCategory("webfetch"))
        assertEquals("agent", toolCategory("task"))
        assertEquals("mystery", toolCategory("mystery"))
    }
}
