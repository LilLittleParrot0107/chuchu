package com.jossephus.chuchu.ui.screens.Queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMediaTest {
    @Test fun `nhan dien anh va video theo duoi`() {
        val links = extractChatMedia(
            "xem https://cdn.example.com/a.PNG?x=1 và https://cdn.example.com/v.mp4 nhé"
        )
        assertEquals(2, links.size)
        assertFalse(links[0].video)
        assertTrue(links[1].video)
    }

    @Test fun `markdown image va dau cau duoi link`() {
        val links = extractChatMedia("![ảnh](https://x.test/pic.webp), và (https://x.test/clip.webm).")
        assertEquals(listOf("https://x.test/pic.webp", "https://x.test/clip.webm"), links.map { it.url })
        assertTrue(links[1].video)
    }

    @Test fun `khong nhan link thuong va khong lap`() {
        val links = extractChatMedia(
            "https://x.test/doc.pdf https://x.test/a.png https://x.test/a.png#frag"
        )
        // #frag khác URL nhưng cùng path; MVP giữ cả hai vì URL khác nhau.
        assertEquals(listOf("https://x.test/a.png", "https://x.test/a.png#frag"), links.map { it.url })
    }

    @Test fun `gioi han so media moi tin`() {
        val text = (1..10).joinToString(" ") { "https://x.test/$it.jpg" }
        assertEquals(6, extractChatMedia(text).size)
    }

    @Test fun `khong co media thi rong`() {
        assertTrue(extractChatMedia("chỉ là chữ https://example.com/page").isEmpty())
        assertTrue(extractChatMedia("https://example.com/v1.png/details").isEmpty())
    }
}
