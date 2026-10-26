package com.jossephus.chuchu.ui.screens.Dbtop

import com.jossephus.chuchu.ui.layout.WindowSize
import com.jossephus.chuchu.ui.layout.gridColumns
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Số cột và chiều cao thẻ PROJECTS.
 *
 * 26/10: bỏ `CARD_ASPECT` và `CARD_MAX_HEIGHT_DP`. Hai hằng số đó tồn tại chỉ để
 * chứa lỗi "grid luôn 2 cột": ở 853dp, 2 cột cho thẻ 407dp trong khi nội dung
 * cần 234dp, nên phải có tỉ lệ để kéo chiều cao lên và trần để chặn nó lại.
 * Khi số cột theo bề rộng thì thẻ hẹp lại, chiều cao = đúng nội dung, cả hai
 * hằng số thành vô dụng — để lại chỉ làm người đọc sau tưởng chúng còn tác dụng.
 */
class ProjectCardHeightTest {

    @Test
    fun `so cot theo be rong that`() {
        // (bề rộng pane - 20 padding) / 200dp mỗi thẻ
        assertEquals(2, gridColumns(410.dp - 20.dp, MIN_CARD_WIDTH_DP.dp, gap = 10.dp))
        assertEquals(4, gridColumns(853.dp - 20.dp, MIN_CARD_WIDTH_DP.dp, gap = 10.dp))
        // Màn rất hẹp vẫn phải có ít nhất 1 cột, không ra 0.
        assertEquals(1, gridColumns(120.dp, 200.dp))
        // Trần 12 cột để lưới không vỡ trên màn siêu rộng.
        assertEquals(12, gridColumns(4000.dp, 200.dp))
    }

    @Test
    fun `man trong foldable ra 4 cot`() {
        // 853dp là màn trong Vivo X Fold 5 (2200px / 2.58).
        assertEquals(4, gridColumns(853.dp - 20.dp, MIN_CARD_WIDTH_DP.dp, gap = 10.dp))
    }

    @Test
    fun `man ngoai ra 2 cot`() {
        // 410dp là màn ngoài (1172px / 2.86).
        assertEquals(2, gridColumns(410.dp - 20.dp, MIN_CARD_WIDTH_DP.dp, gap = 10.dp))
    }

    @Test
    fun `be rong the khong bao gio duoi 200dp`() {
        // Nếu thẻ hẹp hơn 200dp thì tên dự án Ellipsis quá sớm — bất biến của lưới.
        listOf(410, 600, 853, 1000, 1400).forEach { w ->
            val cols = gridColumns(w.dp - 20.dp, MIN_CARD_WIDTH_DP.dp, gap = 10.dp)
            val cardW = (w.dp - 20.dp - 10.dp * (cols - 1)) / cols
            assertTrue(
                "ở ${w}dp: $cols cột cho thẻ ${cardW.value}dp < ${MIN_CARD_WIDTH_DP}dp",
                cardW.value >= MIN_CARD_WIDTH_DP,
            )
        }
    }

    @Test
    fun `ba bac cua WindowSize khop hai man cua may`() {
        // 410dp (màn ngoài) -> Compact; 853dp (màn trong) -> Expanded.
        assertEquals(WindowSize.Compact, WindowSize.of(410.dp))
        assertEquals(WindowSize.Expanded, WindowSize.of(853.dp))
        // Cửa sổ freeform 614dp (bubble ghi trong diag) -> Medium.
        assertEquals(WindowSize.Medium, WindowSize.of(614.dp))
        // Biên: 599 vẫn Compact, 600 lên Medium, 839 vẫn Medium, 840 lên Expanded.
        assertEquals(WindowSize.Compact, WindowSize.of(599.dp))
        assertEquals(WindowSize.Medium, WindowSize.of(600.dp))
        assertEquals(WindowSize.Medium, WindowSize.of(839.dp))
        assertEquals(WindowSize.Expanded, WindowSize.of(840.dp))
    }
}
