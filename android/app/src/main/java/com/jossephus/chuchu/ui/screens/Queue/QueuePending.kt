package com.jossephus.chuchu.ui.screens.Queue

/**
 * Tin anh vừa gửi mà transcript chưa có (6/11, học Paseo composer/submission): agent đang
 * chạy thì Claude xếp hàng tin và chỉ ghi vào transcript khi bắt đầu xử lý — trước đây chat
 * không hiện gì, chỉ một band "Sent to X" thoáng qua. Giờ tin nằm ngay cuối chat, mờ, với
 * trạng thái thật: SENDING (POST đang bay) → QUEUED (qsrv đã gõ vào pane) → biến mất khi
 * transcript có tin đó; FAILED thì giữ lại để gửi lại.
 */
enum class PendingState { Sending, Queued, Failed }

data class PendingSend(
    val id: Long,
    val pane: String,
    val text: String,
    /** Lần đổi trạng thái gần nhất (đếm hạn QUEUED). */
    val at: Long,
    val state: PendingState = PendingState.Sending,
    /** uuid các tin của anh CÙNG nội dung đã có lúc gửi — tin mới khớp mới tính là đã vào. */
    val known: Set<String> = emptySet(),
    /** Lúc bấm gửi — không đổi theo trạng thái. Tin transcript cũ hơn mốc này không phải nó. */
    val sentAt: Long = at,
    /** ID ổn định cho mỗi tin gửi — giữ nguyên khi bấm RETRY để qsrv chống gửi trùng. */
    val clientMessageId: String = java.util.UUID.randomUUID().toString(),
)

/** Lệch đồng hồ điện thoại ↔ host chấp nhận được khi so mốc tin. */
private const val CLOCK_SKEW_MS = 120_000L
private val PENDING_WS = Regex("\\s+")

/** `2026-11-07T01:02:03…Z` hoặc có offset `+07:00` → epoch ms; không đọc được → null. */
internal fun chatTsMillis(ts: String): Long? {
    val s = ts.trim()
    if (s.length < 19) return null
    return runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching {
            java.time.LocalDateTime.parse(s.substring(0, 19)).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
}

/** QUEUED quá lâu mà transcript không có (nguồn không ghi tin user, phiên bị đổi…) thì thôi hiện. */
const val PENDING_QUEUED_TTL_MS = 15 * 60_000L

internal fun pendingKey(text: String): String = text.trim().replace(PENDING_WS, " ")

private fun ChatMessage.pendingId(): String = uuid.ifBlank { key }

internal fun knownUserUuids(messages: List<ChatMessage>, text: String): Set<String> {
    val k = pendingKey(text)
    return messages.filter { it.role == "user" && pendingKey(it.text) == k }.mapTo(HashSet()) { it.pendingId() }
}

/** Bỏ tin đã vào transcript (mỗi tin transcript chỉ khớp TỐI ĐA 1 pending) và tin QUEUED quá hạn; giữ thứ tự gửi. */
internal fun reconcilePending(
    pending: List<PendingSend>,
    messages: List<ChatMessage>,
    now: Long,
): List<PendingSend> {
    if (pending.isEmpty()) return pending
    val users = messages.filter { it.role == "user" }
    val consumed = HashSet<String>()
    val out = ArrayList<PendingSend>(pending.size)
    for (p in pending) {
        val k = pendingKey(p.text)
        // Gửi từ ngoài chat thì [known] có thể rỗng: tin cũ hơn lúc bấm gửi không được tính là nó.
        val match = users.firstOrNull { u ->
            val uid = u.pendingId()
            uid !in consumed && uid !in p.known && pendingKey(u.text) == k &&
                (chatTsMillis(u.ts)?.let { it >= p.sentAt - CLOCK_SKEW_MS } ?: true)
        }
        val landed = if (match != null) {
            consumed += match.pendingId()
            true
        } else {
            false
        }
        val expired = p.state == PendingState.Queued && now - p.at > PENDING_QUEUED_TTL_MS
        if (!landed && !expired) out += p
    }
    return if (out.size == pending.size) pending else out
}
