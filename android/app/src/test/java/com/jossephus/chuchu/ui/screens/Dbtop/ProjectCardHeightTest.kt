package com.jossephus.chuchu.ui.screens.Dbtop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chiều cao thẻ PROJECTS. Lỗi thật 26/10: thẻ "dài lêu nghêu" — nội dung bị cắt
 * hoặc khung rỗng, tuỳ màn hình.
 *
 * `aspectRatio` một mình KHÔNG ép được chiều cao trong `LazyVerticalGrid`: ô được
 * đo theo nội dung trước, rồi tỉ lệ mới suy từ chiều rộng và kết quả bị bỏ qua.
 * Nên chiều cao phải là một con số dp tính sẵn, có SÀN (nội dung không bị cắt) và
 * TRẦN (không thành khung rỗng trên màn rộng).
 */
class ProjectCardHeightTest {

    // Bản sao công thức trong DbtopExplore.kt — giữ hai bên khớp nhau.
    private fun cardHeight(screenW: Float): Float {
        val colW = (screenW - 20f - 10f) / 2f
        return (colW / CARD_ASPECT).coerceAtLeast(CARD_MIN_HEIGHT_DP)
            .coerceAtMost(CARD_MAX_HEIGHT_DP)
    }

    @Test
    fun `moi man hinh deu du cho noi dung`() {
        // 234dp là tổng đo từ typography thật; thẻ thấp hơn là cắt mất footer.
        listOf(320f, 360f, 390f, 412f, 480f, 600f, 800f).forEach { w ->
            val h = cardHeight(w)
            assertTrue(
                "màn $w dp cho thẻ ${h}dp, thiếu so với ${CARD_MIN_HEIGHT_DP}dp",
                h >= CARD_MIN_HEIGHT_DP,
            )
        }
    }

    @Test
    fun `man hep thi san quyet dinh`() {
        // 360dp: tỉ lệ 0.72 chỉ cho 229dp < 234dp, nên sàn phải thắng.
        assertEquals(CARD_MIN_HEIGHT_DP, cardHeight(360f), 0.01f)
        assertEquals(CARD_MIN_HEIGHT_DP, cardHeight(320f), 0.01f)
    }

    @Test
    fun `man rong thi tran chan lai`() {
        // Không có trần thì 800dp cho thẻ ~530dp: nội dung 234dp nằm giữa khung
        // rỗng, đúng cái "lai lêu nghêu" cần tránh.
        assertEquals(CARD_MAX_HEIGHT_DP, cardHeight(800f), 0.01f)
        assertEquals(CARD_MAX_HEIGHT_DP, cardHeight(600f), 0.01f)
    }

    @Test
    fun `man thuong thi ti le quyet dinh`() {
        // 390dp: 180/0.72 = 250dp, nằm giữa sàn và trần.
        assertEquals(250f, cardHeight(390f), 0.5f)
    }

    @Test
    fun `tran phai cao hon san`() {
        assertTrue(
            "trần ${CARD_MAX_HEIGHT_DP}dp phải > sàn ${CARD_MIN_HEIGHT_DP}dp",
            CARD_MAX_HEIGHT_DP > CARD_MIN_HEIGHT_DP,
        )
    }
}
