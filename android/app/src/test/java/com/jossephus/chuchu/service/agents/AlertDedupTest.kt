package com.jossephus.chuchu.service.agents

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chống báo trùng cho MỘT pane (20/10).
 *
 * Đã xảy ra thật: FCM gửi trùng (hoặc push tới đúng nhịp vòng guard vừa tick) làm
 * cùng một pane post 2 alert trong cùng một giây. Mỗi lần post là một delivery đẩy
 * vào SystemUI, và với bubble thì đó là nguồn của "2 đầu bubble". Nhưng luật này
 * cũng có thể sai theo chiều ngược lại — nuốt mất một lần báo thật — nên khoá bằng
 * test.
 */
class AlertDedupTest {

    private val kind = AgentAlertKind.NeedsYou
    private val body = "Approve the patch?"

    @Test
    fun `cung pane cung noi dung trong nguong thi bo qua`() {
        assertTrue(
            isDuplicateAlert(kind, body, prevAt = 1_000L, kind = kind, body = body, now = 2_000L),
        )
    }

    @Test
    fun `noi dung khac thi van bao`() {
        assertFalse(
            isDuplicateAlert(
                kind, body, prevAt = 1_000L,
                kind = kind, body = "Something else entirely", now = 2_000L,
            ),
        )
    }

    @Test
    fun `qua nguong thi bao lai — agent co the hoi lai dung cau do`() {
        assertFalse(
            isDuplicateAlert(
                kind, body, prevAt = 1_000L,
                kind = kind, body = body, now = 1_000L + DUPLICATE_ALERT_MS + 1,
            ),
        )
        // Đúng biên vẫn tính là trùng.
        assertTrue(
            isDuplicateAlert(
                kind, body, prevAt = 1_000L,
                kind = kind, body = body, now = 1_000L + DUPLICATE_ALERT_MS,
            ),
        )
    }

    @Test
    fun `khac loai alert thi van bao`() {
        assertFalse(
            isDuplicateAlert(
                AgentAlertKind.Done, body, prevAt = 1_000L,
                kind = kind, body = body, now = 2_000L,
            ),
        )
    }

    @Test
    fun `chua co alert truoc do thi bao`() {
        assertFalse(
            isDuplicateAlert(null, null, prevAt = 0L, kind = kind, body = body, now = 2_000L),
        )
    }

    @Test
    fun `dong ho lui thi khong coi la trung`() {
        // prevAt ở tương lai (đổi giờ hệ thống): tuổi âm — không được nuốt báo.
        assertFalse(
            isDuplicateAlert(kind, body, prevAt = 5_000L, kind = kind, body = body, now = 1_000L),
        )
    }
}
