package com.jossephus.chuchu.ui.screens.Queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueuePendingTest {
    private fun user(uuid: String, text: String, ts: String = "") = ChatMessage(role = "user", uuid = uuid, ts = ts, text = text)

    @Test
    fun `tin vao transcript thi bien mat`() {
        val p = PendingSend(1, "w1:p1", "sửa lỗi  này", at = 0, state = PendingState.Queued)
        val out = reconcilePending(listOf(p), listOf(user("u1", "sửa lỗi này")), now = 1_000)
        assertTrue(out.isEmpty())
    }

    @Test
    fun `tin cung noi dung da co tu truoc khong tinh la da vao`() {
        val old = listOf(user("u1", "ok"))
        val p = PendingSend(1, "w1:p1", "ok", at = 0, state = PendingState.Queued, known = knownUserUuids(old, "ok"))
        assertEquals(listOf(p), reconcilePending(listOf(p), old, now = 1_000))
        assertTrue(reconcilePending(listOf(p), old + user("u2", "ok"), now = 2_000).isEmpty())
    }

    @Test
    fun `queued qua han thi thoi hien, failed thi giu`() {
        val q = PendingSend(1, "w1:p1", "a", at = 0, state = PendingState.Queued)
        val f = PendingSend(2, "w1:p1", "b", at = 0, state = PendingState.Failed)
        val out = reconcilePending(listOf(q, f), emptyList(), now = PENDING_QUEUED_TTL_MS + 1)
        assertEquals(listOf(f), out)
    }

    @Test
    fun `gui tu ngoai chat - tin cung noi dung nhung cu hon khong tinh`() {
        val sent = chatTsMillis("2026-11-07T10:00:00Z")!!
        val p = PendingSend(1, "w1:p1", "tiếp tục đi", at = sent, state = PendingState.Queued)
        val old = user("u1", "tiếp tục đi", ts = "2026-11-07T08:00:00.123Z")
        assertEquals(listOf(p), reconcilePending(listOf(p), listOf(old), now = sent + 1_000))
        val fresh = user("u2", "tiếp tục đi", ts = "2026-11-07T10:00:05.000Z")
        assertTrue(reconcilePending(listOf(p), listOf(old, fresh), now = sent + 6_000).isEmpty())
    }

    @Test
    fun `gui trung noi dung 2 lan khong bi 1 tin transcript xoa ca hai`() {
        val p1 = PendingSend(1, "w1:p1", "ok", at = 1_000, state = PendingState.Queued)
        val p2 = PendingSend(2, "w1:p1", "ok", at = 2_000, state = PendingState.Queued)
        val out = reconcilePending(listOf(p1, p2), listOf(user("u1", "ok")), now = 3_000)
        assertEquals(listOf(p2), out)
    }

    @Test
    fun `moi pending send co clientMessageId rieng va giu nguyen khi copy`() {
        val a = PendingSend(1, "w1:p1", "hi", at = 0)
        val b = PendingSend(2, "w1:p1", "hi", at = 0)
        assertTrue(a.clientMessageId.isNotBlank())
        assertTrue(a.clientMessageId != b.clientMessageId)
        assertEquals(a.clientMessageId, a.copy(state = PendingState.Failed).clientMessageId)
    }
}

class QueueDiffTest {
    @Test
    fun `patch danh so dong theo hunk`() {
        val patch = """
            diff --git a/x.kt b/x.kt
            index 1..2 100644
            --- a/x.kt
            +++ b/x.kt
            @@ -10,3 +10,4 @@ object X {
             val a = 1
            -val b = 2
            +val b = 3
            +val c = 4
             val d = 5
            \ No newline at end of file
        """.trimIndent()
        val rows = parsePatch(patch)
        assertEquals('@', rows[0].kind)
        assertEquals("object X {", rows[0].text)
        assertEquals(PatchRow(' ', 10, 10, "val a = 1"), rows[1])
        assertEquals(PatchRow('-', 11, null, "val b = 2"), rows[2])
        assertEquals(PatchRow('+', null, 11, "val b = 3"), rows[3])
        assertEquals(PatchRow('+', null, 12, "val c = 4"), rows[4])
        assertEquals(PatchRow(' ', 12, 13, "val d = 5"), rows[5])
        assertEquals(6, rows.size)
    }

    @Test
    fun `thu muc gon giu hai cap cuoi`() {
        assertEquals("…/screens/Queue", shortDir("android/app/src/ui/screens/Queue"))
        assertEquals("a/b", shortDir("a/b"))
    }

    @Test
    fun `phan tram context`() {
        assertEquals(67, ChatContext(670_923, 1_000_000).percent)
        assertEquals(100, ChatContext(250_000, 200_000).percent)
    }

    @Test
    fun `tin review ghi file dong va code`() {
        val msg = buildReviewMessage(listOf(
            ReviewComment("a/X.kt", 12, '+', "  val b = 3", "đổi tên biến"),
            ReviewComment("a/Y.kt", 4, '-', "old()", "sao xoá?\ngiữ lại"),
        ))
        assertTrue(msg.contains("1. a/X.kt:12 (added line)\n   `val b = 3`\n   đổi tên biến"))
        assertTrue(msg.contains("2. a/Y.kt:4 (removed line)"))
        assertTrue(msg.contains("   sao xoá?\n   giữ lại"))
    }
}
