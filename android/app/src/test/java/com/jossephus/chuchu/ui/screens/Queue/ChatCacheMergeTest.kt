package com.jossephus.chuchu.ui.screens.Queue

import org.junit.Assert.*
import org.junit.Test

/** P6 max8 chat-cache (cand-2 fix1): đường ghép duy nhất là withFreshPage + rev guard + LRU. */
class ChatCacheMergeTest {
    private fun msg(offset: Long, sub: Int = 0) = ChatMessage(
        role = "user", uuid = "u$offset:$sub", ts = "", text = "t$offset",
        offset = offset, sub = sub,
    )

    private fun page(rev: String, offsets: List<Long>, hasMore: Boolean = false, cursor: Long? = null,
                     file: String = "", name: String = "a", reset: Boolean = false,
                     afterCursor: Long? = null, hasNewer: Boolean = false) =
        ChatPage(
            pane = "w1:p1", name = name, cwd = "", home = "", file = file, size = 0L,
            rev = rev, reset = reset, messages = offsets.map { msg(it) }, cursor = cursor, hasMore = hasMore,
            afterCursor = afterCursor, hasNewer = hasNewer,
        )

    private fun state(rev: String, offsets: List<Long>, file: String = "") = ChatUiState(
        pane = "w1:p1", name = "a", rev = rev, file = file, messages = offsets.map { msg(it) },
    )

    @Test fun `withFreshPage gop tiep khong trung giu thu tu`() {
        val out = state("100.10", listOf(10, 11)).withFreshPage(page("200.20", listOf(11, 12)))
        assertEquals(listOf(10L, 11L, 12L), out.messages.map { it.offset })
        assertEquals("200.20", out.rev)
    }

    @Test fun `truncate file thi thay toan bo lay cursor moi`() {
        val out = state("100.60", listOf(50, 60))
            .withFreshPage(page("200.6", listOf(5, 6), hasMore = true, cursor = 5L))
        assertEquals(listOf(5L, 6L), out.messages.map { it.offset })
        assertEquals("200.6", out.rev)
        assertTrue(out.hasMore)
        assertEquals(5L, out.cursor)
    }

    @Test fun `rev cu ve tre thi bo giu khung dang xem`() {
        val out = state("200.20", listOf(10, 11, 12)).withFreshPage(page("100.10", listOf(9)))
        assertEquals(listOf(10L, 11L, 12L), out.messages.map { it.offset })
        assertEquals("200.20", out.rev)
    }

    @Test fun `doi nguon transcript thi thay toan bo du rev nho hon`() {
        // /clear sang session moi: rev = so tin.max time nen phien moi it tin hon
        // van phai duoc nhan, khong duoc so nhu rev cu.
        val out = state("148.100", listOf(10, 11), file = "opencode:ses_a")
            .withFreshPage(page("3.200", listOf(1, 2), hasMore = true, cursor = 1L, file = "opencode:ses_b"))
        assertEquals(listOf(1L, 2L), out.messages.map { it.offset })
        assertEquals("3.200", out.rev)
        assertEquals("opencode:ses_b", out.file)
        assertTrue(out.hasMore)
        assertEquals(1L, out.cursor)
    }

    @Test fun `after noi tiep khong dung cursor cua trang cu`() {
        val st = state("1.11", listOf(10, 11), file = "opencode:ses_a")
            .copy(cursor = 9, hasMore = true, afterCursor = 11)
        val out = st.withAfterPage(
            page("2.13", listOf(12, 13), file = "opencode:ses_a", afterCursor = 13, hasNewer = true)
        )
        assertEquals(listOf(10L, 11L, 12L, 13L), out.messages.map { it.offset })
        assertEquals(13L, out.afterCursor)
        assertEquals(9L, out.cursor)
        assertTrue(out.hasMore)
    }

    @Test fun `after khong lap tin da co`() {
        val st = state("1.11", listOf(10, 11), file = "opencode:ses_a").copy(afterCursor = 11)
        val out = st.withAfterPage(
            page("2.12", listOf(11, 12), file = "opencode:ses_a", afterCursor = 12)
        )
        assertEquals(listOf(10L, 11L, 12L), out.messages.map { it.offset })
    }

    @Test fun `after cap nhat text cung key khi agent stream`() {
        // 21/12: OpenCode stream text tai cung seq; qsrv tra lai boundary (cung key)
        // voi text dai hon -> phai THAY tin cu, khong duoc loc "da co" bo mat.
        val st = ChatUiState(
            pane = "w1:p1", name = "a", rev = "2.12", file = "opencode:ses_a",
            messages = listOf(
                msg(10),
                msg(11).copy(role = "assistant", text = "tra loi do"),
            ),
            afterCursor = 11,
        )
        val out = st.withAfterPage(
            ChatPage(
                pane = "w1:p1", name = "a", cwd = "", home = "", file = "opencode:ses_a",
                size = 0L, rev = "2.13",
                messages = listOf(
                    msg(11).copy(role = "assistant", text = "tra loi day du"),
                    msg(12),
                ),
                cursor = null, hasMore = false, afterCursor = 12, hasNewer = false,
            )
        )
        assertEquals(listOf(10L, 11L, 12L), out.messages.map { it.offset })
        assertEquals("tra loi day du", out.messages[1].text)
        assertEquals("2.13", out.rev)
        assertEquals(12L, out.afterCursor)
    }

    @Test fun `after reset thi thay ca trang`() {
        val st = state("1.11", listOf(10, 11), file = "opencode:ses_a").copy(afterCursor = 11)
        val out = st.withAfterPage(
            page("2.1", listOf(1), file = "opencode:ses_a", reset = true)
        )
        assertEquals(listOf(1L), out.messages.map { it.offset })
        assertEquals(1L, out.afterCursor)
    }

    @Test fun `server bao reset thi thay ca trang du rev lui`() {
        // OpenCode rewind trong cung session: rev lui (it tin hon). Rev-guard mot
        // minh se bo qua; co reset tu server thi phai thay ca khung.
        val out = state("100.10", listOf(10, 11), file = "opencode:ses_a")
            .withFreshPage(page("90.5", listOf(1, 2), file = "opencode:ses_a", reset = true))
        assertEquals(listOf(1L, 2L), out.messages.map { it.offset })
        assertEquals("90.5", out.rev)
        assertEquals("opencode:ses_a", out.file)
    }

    @Test fun `cung nguon van ghep binh thuong`() {
        val out = state("100.10", listOf(10, 11), file = "opencode:ses_a")
            .withFreshPage(page("200.20", listOf(11, 12), file = "opencode:ses_a"))
        assertEquals(listOf(10L, 11L, 12L), out.messages.map { it.offset })
        assertEquals("opencode:ses_a", out.file)
    }

    @Test fun `rev bang nhau thi bo`() {
        val out = state("200.20", listOf(10, 11)).withFreshPage(page("200.20", listOf(10, 11)))
        assertEquals(listOf(10L, 11L), out.messages.map { it.offset })
        assertEquals("200.20", out.rev)
    }

    @Test fun `rev so sanh theo so khong theo chuoi`() {
        // So chuỗi thì "90" > "100" (sai); rev qsrv là mtime_ns.size nên so số.
        assertFalse(isChatRevNewer("100.10", "90.5"))
        assertTrue(isChatRevNewer("90.5", "100.10"))
        assertTrue(isChatRevNewer("100.10", "100.20"))
        assertFalse(isChatRevNewer("100.20", "100.10"))
        assertFalse(isChatRevNewer("100.10", "100.10"))
        assertFalse(isChatRevNewer("100.10", ""))
        assertTrue(isChatRevNewer("", "100.10"))
    }

    @Test fun `snapshot qua nap thi rot pane cu nhat`() {
        val cache = ChatSnapshotCache()
        for (i in 0..MAX_CHAT_SNAPSHOTS) {
            cache.store("p$i", state("1.$i", listOf(i.toLong())))
        }
        assertEquals(MAX_CHAT_SNAPSHOTS, cache.size())
        assertNull(cache.forPane("p0"))
        assertNotNull(cache.forPane("p$MAX_CHAT_SNAPSHOTS"))
    }

    @Test fun `store xoa cac co request dang bay de mo lai khong ket`() {
        val cache = ChatSnapshotCache()
        val st = state("1.1", listOf(1)).copy(
            loadingOlder = true, uploading = true, answering = true, sending = true, answered = 2,
        )
        cache.store("p1", st)
        val out = cache.forPane("p1")!!
        assertFalse(out.loadingOlder)
        assertFalse(out.uploading)
        assertFalse(out.answering)
        assertFalse(out.sending)
        assertNull(out.answered)
    }

    @Test fun `after catch-up nhieu trang cung rev khong bi bo`() {
        val st = state("1.11", listOf(10, 11), file = "opencode:ses_a").copy(afterCursor = 11)
        val p1 = st.withAfterPage(
            page("2.20", listOf(12, 13), file = "opencode:ses_a", afterCursor = 13, hasNewer = true)
        )
        // Chưa bắt kịp hết (hasNewer=true) → giữ rev cũ để không bị 304 làm kẹt tin còn thiếu.
        assertEquals("1.11", p1.rev)
        assertEquals(listOf(10L, 11L, 12L, 13L), p1.messages.map { it.offset })
        // Trang 2 có CÙNG rev 2.20, hasNewer=false → chấp nhận và chốt rev mới.
        val p2 = p1.withAfterPage(
            page("2.20", listOf(14, 15), file = "opencode:ses_a", afterCursor = 15, hasNewer = false)
        )
        assertEquals("2.20", p2.rev)
        assertEquals(listOf(10L, 11L, 12L, 13L, 14L, 15L), p2.messages.map { it.offset })
    }

    @Test fun `withFreshPage trang moi khong noi tiep duoi cu thi thay trang tranh hong tin`() {
        val st = state("100.10", listOf(10, 11), file = "a.jsonl").copy(cursor = 5L, hasMore = true)
        val out = st.withFreshPage(
            page("200.50", listOf(40, 41), hasMore = true, cursor = 40L, file = "a.jsonl")
        )
        assertEquals(listOf(40L, 41L), out.messages.map { it.offset })
        assertEquals(40L, out.cursor)
        assertTrue(out.hasMore)
    }

    @Test fun `clear xoa het snapshot`() {
        val cache = ChatSnapshotCache()
        cache.store("p1", state("1.1", listOf(1)))
        cache.clear()
        assertEquals(0, cache.size())
        assertNull(cache.forPane("p1"))
    }
}
