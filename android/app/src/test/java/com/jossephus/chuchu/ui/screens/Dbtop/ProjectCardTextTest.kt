package com.jossephus.chuchu.ui.screens.Dbtop

import com.jossephus.chuchu.ui.screens.Queue.stripStepMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectCardTextTest {

    /** Signal lặp lại số đã có trên thẻ (AGE, 7D) bị bỏ; signal mang thông tin riêng thì giữ. */
    @Test
    fun `signal nhac lai so tren the bi loai`() {
        assertTrue("list 13d".isStatEcho())
        assertTrue("TVL +74%/7d".isStatEcho())
        assertTrue("TVL +2851%/7d".isStatEcho())
        assertFalse("6 endorsers".isStatEcho())
        assertFalse("TVL $1.2M".isStatEcho())
    }

    /** Marker tiến độ "⏵" của DSH bị lột ở đầu tin, chữ còn lại giữ nguyên. */
    @Test
    fun `marker dsh bi lot o dau tin`() {
        assertEquals("**Tìm ra**: lỗi ở offset 70884", stripStepMarker("⏵ **Tìm ra**: lỗi ở offset 70884"))
        assertEquals("không có marker", stripStepMarker("không có marker"))
        assertEquals("giữa ⏵ vẫn giữ", stripStepMarker("giữa ⏵ vẫn giữ"))
    }
}
