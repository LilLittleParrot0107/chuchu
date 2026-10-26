package com.jossephus.chuchu.ui.screens.Queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class QueueModelsTest {

    /** Bản chụp `curl /state` (27/10): hàng đợi taskq đã nghỉ hưu, state chỉ còn agent. */
    private val realPayload = """
    {"rev":"1139b0e1","agents_error":"",
     "agents":[{"pane":"w1B:p2","name":"Context session kohi","glyph":"●","tone":"accent",
                "label":"working","word":"","cwd":"/home/a/chuchu","agent":"claude",
                "chat_rev":"r9","preview":"Đang sửa","preview_ts":"2026-10-27T01:56:03Z"}]}
    """.trimIndent()

    @Test
    fun `doc duoc payload that`() {
        val s = QueueState.parse(realPayload)
        assertEquals("1139b0e1", s.rev)
        assertNull(s.agentsError)
        assertEquals(1, s.agents.size)
        val a = s.agents.single()
        assertEquals("Context session kohi", a.name)
        assertEquals(QueueTone.Accent, a.tone)
        assertEquals(AgentState.Working, a.state)
        assertEquals("claude", a.agent)
        assertEquals("r9", a.chatRev)
    }

    @Test
    fun `tong la thi ve nhat chu khong vo hinh`() {
        val s = QueueState.parse("""{"agents":[{"pane":"p1","tone":"neon-pink"}]}""")
        assertEquals(QueueTone.Dim, s.agents.single().tone)
    }

    @Test
    fun `thieu truong khong lam vo`() {
        val s = QueueState.parse("{}")
        assertEquals("", s.rev)
        assertTrue(s.agents.isEmpty())
        assertNull(s.agentsError)
    }

    /** Server thêm trường mới — hay qsrv cũ còn gửi tasks/paused — không được làm app hỏng. */
    @Test
    fun `truong la bi bo qua`() {
        val s = QueueState.parse(
            """{"rev":"r1","tuong_lai":{"a":1},"paused":true,"tasks":[{"id":5}],
                "agents":[{"pane":"p1","name":"a"}]}"""
        )
        assertEquals("r1", s.rev)
        assertEquals(listOf("p1"), s.agents.map { it.pane })
    }

    @Test
    fun `phan tu khong phai object bi bo qua chu khong lam hong danh sach`() {
        val s = QueueState.parse("""{"agents":["rac",null,{"pane":"p7","name":"that"}]}""")
        assertEquals(listOf("p7"), s.agents.map { it.pane })
    }

    @Test
    fun `roster xep theo uu tien - can duyet tren cung, ranh duoi day, cung hang giu thu tu server`() {
        val s = QueueState.parse("""{"rev":1,"agents":[
            {"pane":"p1","name":"a","tone":"dim","label":"idle"},
            {"pane":"p2","name":"b","tone":"accent","label":"working"},
            {"pane":"p3","name":"c","tone":"warn","label":"needs approval"},
            {"pane":"p4","name":"d","tone":"warn","label":"unknown"},
            {"pane":"p5","name":"e","tone":"accent","label":"busy"},
            {"pane":"p6","name":"f","tone":"error","label":"gone"},
            {"pane":"p7","name":"g","tone":"dim","label":"idle"},
            {"pane":"p8","name":"h","tone":"ok","label":"done"}
        ],"tasks":[]}""")
        // 16/9 user chốt: vừa xong (done) đứng NGAY DƯỚI đang chạy, trên idle; unknown sau idle.
        assertEquals(listOf("p3", "p2", "p5", "p8", "p1", "p7", "p4", "p6"), s.agents.map { it.pane })
    }

    @Test
    fun `trang thai agent doc tu nhan qsrv o mot cho duy nhat`() {
        assertEquals(AgentState.Blocked, AgentState.of("needs approval"))
        assertEquals(AgentState.Working, AgentState.of(" Busy "))
        assertEquals(AgentState.Done, AgentState.of("done"))
        assertEquals(AgentState.Idle, AgentState.of("idle"))
        assertEquals(AgentState.Unknown, AgentState.of("unknown"))
        assertEquals(AgentState.Other, AgentState.of("gone"))
    }

    @Test
    fun `session vua xong hoac co previewTs moi nhat xep ngay duoi dang chay`() {
        val s = QueueState.parse("""{"agents":[
            {"pane":"wM:p3","name":"ancient-idle","label":"idle","preview_ts":"2026-09-16T07:58:52Z"},
            {"pane":"wD:pP","name":"working-agent","label":"working","preview_ts":"2026-09-17T20:04:02Z"},
            {"pane":"wM:p2","name":"just-finished","label":"done","preview_ts":"2026-09-17T20:05:00Z"},
            {"pane":"wH:pF","name":"recent-idle","label":"idle","preview_ts":"2026-09-17T20:00:00Z"}
        ],"tasks":[]}""")
        // working đứng đầu (wD:pP) -> vừa xong đứng ngay dưới (wM:p2) -> idle mới hơn (wH:pF) -> idle cũ (wM:p3)
        assertEquals(listOf("wD:pP", "wM:p2", "wH:pF", "wM:p3"), s.agents.map { it.pane })
        // Nhóm ĐANG CHẠY giữ thứ tự server dù previewTs khác nhau — không đảo hàng khi agent nói.
        val w = QueueState.parse("""{"agents":[
            {"pane":"a","label":"working","preview_ts":"2026-09-17T20:00:00Z"},
            {"pane":"b","label":"working","preview_ts":"2026-09-17T21:00:00Z"}
        ],"tasks":[]}""")
        assertEquals(listOf("a", "b"), w.agents.map { it.pane })
    }

    @Test
    fun `agent without a unique pane is omitted`() {
        val state = QueueState.parse(
            """{"agents":[
                {"pane":"","name":"invalid"},
                {"pane":"p1","name":"first"},
                {"pane":"p1","name":"duplicate"}
            ]}""",
        )

        assertEquals(listOf("first"), state.agents.map(QueueAgent::name))
    }

    @Test
    fun `doc duoc cwd cua agent`() {
        val state = QueueState.parse(
            """{"agents":[{"pane":"w3:p1","name":"agy-1","cwd":"/home/a/aividstudio"}]}""",
        )
        assertEquals("/home/a/aividstudio", state.agents.single().cwd)
    }

    @Test
    fun `feedback duoc rut gon thanh mot dong`() {
        assertEquals(
            "Đã thêm task #12 vào hàng đợi",
            normalizeQueueFeedbackText("  Đã thêm task #12\n  vào   hàng đợi  ", "fallback"),
        )
    }

    @Test
    fun `feedback rong dung noi dung du phong`() {
        assertEquals("Đã cập nhật hàng đợi", normalizeQueueFeedbackText("  \n ", "Đã cập nhật hàng đợi"))
    }

    @Test
    fun `feedback qua dai bi gioi han`() {
        val normalized = normalizeQueueFeedbackText("a".repeat(200), "fallback")
        assertEquals(160, normalized.length)
        assertTrue(normalized.endsWith("…"))
    }

    @Test
    fun `doc duoc loai agent cua pane`() {
        // qsrv chuyển nguyên field `agent` của herdr (16/9) — app tô màu tên theo loại.
        val s = QueueState.parse(
            """{"agents":[{"pane":"w1:p1","name":"OC | build","glyph":"●","tone":"ok",
                "label":"idle","word":"","agent":"opencode","chat_rev":"12.3"},
               {"pane":"w1:p2","name":"agy","glyph":"○","tone":"dim","label":"idle","word":""}]}"""
        )
        assertEquals("opencode", s.agents[0].agent)
        assertEquals("12.3", s.agents[0].chatRev)
        assertNull(s.agents[1].agent)
    }

    // ── UI G1 (16/9): preview trên /state + trang /feed ─────────────────────────

    @Test
    fun `doc duoc preview tin cuoi cua agent`() {
        val s = QueueState.parse(
            """{"agents":[{"pane":"w1:p1","name":"OC | build","glyph":"●","tone":"ok",
                "label":"idle","preview":"xong rồi anh","preview_ts":"2026-09-16T05:04:31.123Z"}]}"""
        )
        val a = s.agents.single()
        assertEquals("xong rồi anh", a.preview)
        assertEquals("2026-09-16T05:04:31.123Z", a.previewTs)
    }

    @Test
    fun `agent cu khong co preview van doc duoc`() {
        val a = QueueState.parse("""{"agents":[{"pane":"p1","name":"a"}]}""").agents.single()
        assertEquals("", a.preview)
        assertEquals("", a.previewTs)
    }

    @Test
    fun `agents_error duoc giu lai de khong huy alert khi herdr loi`() {
        val s = QueueState.parse(
            """{"rev":"1","agents":[],"agents_error":"herdr khong tra loi trong 3 giay"}"""
        )
        assertEquals("herdr khong tra loi trong 3 giay", s.agentsError)
        assertTrue(s.agents.isEmpty())
    }

    @Test
    fun `chatWhen doi gio iso thanh nhan ngan`() {
        val base = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .parse("2026-09-16T05:04:31")!!.time
        assertEquals("just now", chatWhen("2026-09-16T05:04:31.123Z", base + 1_000))
        assertEquals("3′", chatWhen("2026-09-16T05:04:31.123Z", base + 3 * 60_000))
        assertEquals("", chatWhen("rác", base))
    }
}
