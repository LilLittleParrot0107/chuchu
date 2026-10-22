package com.jossephus.chuchu.service.agents

/**
 * Pane nào đang có cửa sổ bubble mở trong tiến trình này.
 *
 * Bubble của kohi là bubble gắn thông báo: notification (tag=pane, id=ALERT_ID)
 * là cái neo. Không được xoá notification khi cửa sổ còn mở — SystemUI sẽ dỡ
 * luôn bubble. Đây là bookkeeping tối thiểu, không quản task hay instance:
 * Android bubble API đã lo việc mở/đóng activity.
 */
internal object BubblePresence {

    private val open = mutableSetOf<String>()
    private val visible = mutableSetOf<String>()
    private val lock = Any()

    fun opened(pane: String) {
        if (pane.isBlank()) return
        synchronized(lock) { open += pane }
    }

    fun closed(pane: String) {
        if (pane.isBlank()) return
        synchronized(lock) {
            open -= pane
            visible -= pane
        }
    }

    fun shown(pane: String) {
        if (pane.isBlank()) return
        synchronized(lock) { visible += pane }
    }

    fun hidden(pane: String) {
        if (pane.isBlank()) return
        synchronized(lock) { visible -= pane }
    }

    fun isOpen(pane: String): Boolean = synchronized(lock) { pane in open }

    fun isVisible(pane: String): Boolean = synchronized(lock) { pane in visible }

    /** Test-only reset. */
    fun reset() {
        synchronized(lock) {
            open.clear()
            visible.clear()
        }
    }
}
