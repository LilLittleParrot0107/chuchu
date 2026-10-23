package com.jossephus.chuchu.ui.screens.Dbtop

import com.jossephus.chuchu.data.model.explorer.ProjectEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bộ lọc của tab PROJECTS. Mỗi chip phải ánh xạ vào một trường THẬT của bảng
 * (`age_days`, `growth7d`, `sources`), không phải một bộ lọc trang trí luôn trả về
 * toàn bộ — đó là lỗi của bản nháp đầu, chip "Mới" chỉ có đúng 1 dự án lọt.
 */
class ProjectFilterTest {

    private fun entry(
        age: Double? = null,
        growth: Double? = null,
        sources: List<String> = listOf("defillama"),
    ) = ProjectEntry(key = "k", name = "K", ageDays = age, growth7d = growth, sources = sources)

    @Test
    fun allAcceptsEverything() {
        assertTrue(ProjectFilter.ALL.accepts(entry()))
        assertTrue(ProjectFilter.ALL.accepts(entry(age = 900.0)))
    }

    @Test
    fun freshMeansListedWithinThirtyDays() {
        assertTrue(ProjectFilter.FRESH.accepts(entry(age = 3.0)))
        assertTrue(ProjectFilter.FRESH.accepts(entry(age = 30.0)))
        assertFalse("31 ngày không còn là mới", ProjectFilter.FRESH.accepts(entry(age = 31.0)))
        assertFalse("không có tuổi thì không chứng minh được là mới",
            ProjectFilter.FRESH.accepts(entry(age = null)))
    }

    @Test
    fun growingNeedsPositiveSevenDayGrowth() {
        assertTrue(ProjectFilter.GROWING.accepts(entry(growth = 40.0)))
        assertFalse(ProjectFilter.GROWING.accepts(entry(growth = 10.0)))
        assertFalse("TVL giảm không phải đang tăng", ProjectFilter.GROWING.accepts(entry(growth = -20.0)))
        assertFalse(ProjectFilter.GROWING.accepts(entry(growth = null)))
    }

    @Test
    fun unlistedMeansDefillamaIsNotASource() {
        assertFalse(ProjectFilter.UNLISTED.accepts(entry(sources = listOf("defillama"))))
        assertTrue(ProjectFilter.UNLISTED.accepts(entry(sources = listOf("x"))))
        assertTrue(ProjectFilter.UNLISTED.accepts(entry(sources = listOf("x", "dexscreener"))))
    }
}
