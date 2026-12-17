package com.jossephus.chuchu.ui.screens.Queue

import com.jossephus.chuchu.data.network.InboxUploader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kiểm tra luồng chèn nhiều file cùng lúc trong ô gõ chat (⊕). */
class QueueUploadBatchTest {
    private fun dummyItem(name: String) = InboxUploadItem(name, 10L) { null }

    @Test
    fun `appendUploadedPaths giu nguyen prompt khi rong va boc nhay ten co dau cach`() {
        assertEquals("giữ nguyên", appendUploadedPaths("giữ nguyên", emptyList()))
        assertEquals("/home/a/inbox/a.png", appendUploadedPaths("", listOf("/home/a/inbox/a.png")))
        assertEquals(
            "/home/a/inbox/a.png '/home/a/inbox/Anh chup 2.png'",
            appendUploadedPaths("   ", listOf("/home/a/inbox/a.png", "/home/a/inbox/Anh chup 2.png")),
        )
        assertEquals(
            "xem giúp /home/a/inbox/a.png /home/a/inbox/b.png",
            appendUploadedPaths("xem giúp   ", listOf("/home/a/inbox/a.png", "/home/a/inbox/b.png")),
        )
        assertEquals(
            "xem 2 ảnh:\n/home/a/inbox/a.png /home/a/inbox/b.png",
            appendUploadedPaths("xem 2 ảnh:\n", listOf("/home/a/inbox/a.png", "/home/a/inbox/b.png")),
        )
    }

    @Test
    fun `runInboxUploadBatch chay tuan tu, bao tien do va khong ngat khi 1 file loi`() = runBlocking {
        val progress = mutableListOf<String?>()
        val order = mutableListOf<String>()
        val items = listOf(dummyItem("1.png"), dummyItem("2.png"), dummyItem("3.png"), dummyItem("4.png"))

        val res = runInboxUploadBatch(
            items = items,
            onProgress = { progress += it },
            uploadOne = { item ->
                order += item.name
                when (item.name) {
                    "2.png" -> InboxUploader.Result.Failed("dufs PUT 403")
                    "3.png" -> throw SecurityException("revoked uri")
                    else -> InboxUploader.Result.Ok(item.name)
                }
            },
        )

        assertEquals(listOf("1/4", "2/4", "3/4", "4/4"), progress)
        assertEquals(listOf("1.png", "2.png", "3.png", "4.png"), order)
        assertEquals(listOf("1.png", "4.png"), res.uploadedNames)
        assertEquals(2, res.failedCount)
        assertEquals("revoked uri", res.lastError)
    }

    @Test
    fun `runInboxUploadBatch gui null tien do khi chi chon 1 file`() = runBlocking {
        val progress = mutableListOf<String?>()
        val res = runInboxUploadBatch(
            items = listOf(dummyItem("only.jpg")),
            onProgress = { progress += it },
            uploadOne = { InboxUploader.Result.Ok("only.jpg") },
        )
        assertEquals(listOf<String?>(null), progress)
        assertEquals(listOf("only.jpg"), res.uploadedNames)
        assertEquals(0, res.failedCount)
    }

    @Test
    fun `runInboxUploadBatch truyen thang CancellationException`() = runBlocking {
        var cancelled = false
        try {
            runInboxUploadBatch(
                items = listOf(dummyItem("a.png"), dummyItem("b.png")),
                onProgress = {},
                uploadOne = { throw CancellationException("left screen") },
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun `formatUploadBatchFeedback gop 1 dong dung tone cho don, da, loi mot phan va loi het`() {
        val oneOk = formatUploadBatchFeedback(listOf("pic.png"), 0, null)
        assertEquals(UploadBatchFeedback("", "Uploaded pic.png", QueueFeedbackTone.Success), oneOk)

        val manyOk = formatUploadBatchFeedback(listOf("a.png", "b.png", "c.png"), 0, null)
        assertEquals(UploadBatchFeedback("", "Uploaded 3 files", QueueFeedbackTone.Success), manyOk)

        val partial = formatUploadBatchFeedback(listOf("a.png", "b.png"), 1, "timeout")
        assertEquals(UploadBatchFeedback("Uploaded 2, 1 failed: timeout", "Uploaded 2, 1 failed", QueueFeedbackTone.Warning), partial)

        val oneFail = formatUploadBatchFeedback(emptyList(), 1, "dufs PUT 500")
        assertEquals(UploadBatchFeedback("dufs PUT 500", "Upload failed", QueueFeedbackTone.Error), oneFail)

        val manyFail = formatUploadBatchFeedback(emptyList(), 3, "  ")
        assertEquals(UploadBatchFeedback("3 uploads failed", "3 uploads failed", QueueFeedbackTone.Error), manyFail)
    }

    @Test
    fun `ChatSnapshotCache xoa ca uploadProgress khi cat snapshot`() {
        val cache = ChatSnapshotCache()
        cache.store(
            "p1",
            ChatUiState(pane = "p1", rev = "r1", uploading = true, uploadProgress = "2/5"),
        )
        val restored = cache.forPane("p1")!!
        assertFalse(restored.uploading)
        assertNull(restored.uploadProgress)
    }
}
