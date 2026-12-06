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

    // Ref-count theo pane: khi SystemUI relaunch AgentBubbleActivity cho cùng pane,
    // Android chạy new.onCreate/onStart TRƯỚC old.onStop/onDestroy — Set thường bị
    // old.onDestroy xoá mất pane đang sống khiến notification neo bị huỷ và dỡ bubble.
    private val open = mutableMapOf<String, Int>()
    private val visible = mutableMapOf<String, Int>()
    private val lock = Any()

    fun opened(pane: String) {
        if (pane.isBlank()) return
        synchronized(lock) { open[pane] = (open[pane] ?: 0) + 1 }
    }

    fun closed(pane: String) {
        if (pane.isBlank()) return
        synchronized(lock) {
            val nextOpen = (open[pane] ?: 0) - 1
            if (nextOpen <= 0) {
                open.remove(pane)
                visible.remove(pane)
            } else {
                open[pane] = nextOpen
                val curVis = visible[pane] ?: 0
                if (curVis > nextOpen) visible[pane] = nextOpen
            }
        }
    }

    fun shown(pane: String) {
        if (pane.isBlank()) return
        synchronized(lock) { visible[pane] = (visible[pane] ?: 0) + 1 }
    }

    fun hidden(pane: String) {
        if (pane.isBlank()) return
        synchronized(lock) {
            val nextVis = (visible[pane] ?: 0) - 1
            if (nextVis <= 0) visible.remove(pane) else visible[pane] = nextVis
        }
    }

    fun isOpen(pane: String): Boolean = synchronized(lock) { (open[pane] ?: 0) > 0 }

    fun isVisible(pane: String): Boolean = synchronized(lock) { (visible[pane] ?: 0) > 0 }

    /** Test-only reset. */
    fun reset() {
        synchronized(lock) {
            open.clear()
            visible.clear()
        }
    }
}

/**
 * Pane đang mở trên màn CHAT của app đầy đủ (6/11, học Paseo agent-attention-policy):
 * thông báo chỉ im khi anh đang nhìn ĐÚNG phiên đó, không phải khi app mở ở bất kỳ màn nào.
 */
internal object ChatPresence {
    @Volatile private var pane: String? = null

    fun shown(p: String?) { pane = p?.takeIf { it.isNotBlank() } }

    fun hidden(p: String?) { if (p == null || pane == p) pane = null }

    fun isViewing(p: String): Boolean = pane == p
}
