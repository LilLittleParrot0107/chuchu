package com.jossephus.chuchu.ui.screens.Queue

/**
 * Cache transcript theo pane + chính sách reconnect khôn (cand-2, 10/2026).
 *
 * Khác cand-1 (VM giữ Map bản thô + NetworkCallback TRONG VM): cand-2 giữ NGUYÊN
 * snapshot [ChatUiState] theo pane (không tách messages/rev/cursor thành struct
 * riêng), ghép trang mới qua [withFreshPage]; còn mạng do TẦNG UI
 * (QueueDestination trong ApplicationNavController) nghe rồi đẩy vào VM qua
 * [QueueViewModel.setOnline] — VM chỉ là người nghe, không giữ callback nên
 * unit-test được mà không cần Context.
 *
 * Mở chat phải hiện tin cũ NGAY (kể cả mất mạng vẫn đọc được), rồi mới refresh
 * ngầm qua chatRefreshOnce. Mất mạng thì vòng poll dừng hẳn (không bắn
 * `client.chat`), có mạng lại thì reset backoff + đọc ngay.
 */

/** Số snapshot pane giữ tối đa — quá thì rớt pane ít xem nhất (LRU). */
const val MAX_CHAT_SNAPSHOTS = 20

/**
 * Có nên poll chat không. Mất mạng là dừng hẳn để khỏi bắn request chết
 * (radio thức + log lỗi loè), có mạng lại vòng poll tự chạy tiếp.
 */
fun shouldPollChat(isOnline: Boolean): Boolean = isOnline

/**
 * Backoff vòng poll chat: reconnect về base để đọc ngay nhịp sau; lỗi server thì
 * nhân đôi có sàn base + trần max (tránh nhân từ 0 ra 0 rồi spam); còn lại giữ nguyên.
 * Base/cap lấy từ QueueViewModel — một nguồn duy nhất, khỏi lệch nhịp 2s/30s.
 */
fun nextChatBackoff(currentBackoffMs: Long, reconnected: Boolean, failed: Boolean): Long = when {
    !failed -> 0L
    reconnected -> QueueViewModel.FOREGROUND_POLL_MS
    else -> minOf(maxOf(currentBackoffMs * 2, QueueViewModel.FOREGROUND_POLL_MS), QueueViewModel.MAX_FOREGROUND_BACKOFF_MS)
}

/**
 * true nếu [freshRev] mới hơn [currentRev]. Rev của qsrv là `mtime_ns.size`
 * (xem `chat_rev`) nên phải so SỐ từng phần — so chuỗi thì "90" > "100" là sai.
 * Không parse được mà chuỗi khác nhau thì coi như mới (đỡ kẹt); rỗng/không đổi
 * thì không mới hơn.
 */
fun isChatRevNewer(currentRev: String, freshRev: String): Boolean {
    if (freshRev.isBlank()) return false
    if (currentRev.isBlank()) return true
    if (freshRev == currentRev) return false
    val cur = currentRev.split('.')
    val fresh = freshRev.split('.')
    if (cur.size == 2 && fresh.size == 2) {
        val curMtime = cur[0].toLongOrNull()
        val freshMtime = fresh[0].toLongOrNull()
        if (curMtime != null && freshMtime != null && curMtime != freshMtime) {
            return freshMtime > curMtime
        }
        val curSize = cur[1].toLongOrNull()
        val freshSize = fresh[1].toLongOrNull()
        if (curSize != null && freshSize != null && curSize != freshSize) {
            return freshSize > curSize
        }
        if (curMtime != null || curSize != null) return true
    }
    return true
}

/**
 * Ghép trang mới [page] vào snapshot đang xem: giữ tin cũ hơn đã tải (offset là
 * vị trí byte, ổn định vì file chỉ nối thêm), nối trang mới vào đuôi. Lần đầu
 * (chưa có gì) thì lấy hasMore/cursor của server; đã có tin thì giữ cursor cũ
 * (cursor là mốc "trang cũ hơn", trang fresh long-poll không mang mốc đó).
 */
fun ChatUiState.withFreshPage(page: ChatPage): ChatUiState {
    val now = System.currentTimeMillis()
    // Pane đổi nguồn (/clear sang session khác, chọn session khác trong TUI): rev
    // của hai phiên không so sánh được với nhau (opencode rev = số tin.max time —
    // phiên mới ít tin hơn sẽ bị isChatRevNewer coi là cũ), và offset/seq cũng
    // thuộc nguồn khác. Thay TOÀN BỘ, không ghép.
    // page.reset: server thấy rev LUI trong cùng nguồn (rewind/truncate — Paseo
    // gọi là cursor stale). Rev-guard bên dưới sẽ bỏ qua rev lui, nên phải thay cả trang.
    val sourceChanged = file.isNotBlank() && page.file.isNotBlank() && page.file != file
    if (sourceChanged || page.reset) {
        return copy(
            name = page.name.ifBlank { name },
            cwd = page.cwd,
            home = page.home.ifBlank { home },
            size = page.size,
            file = page.file,
            rev = page.rev,
            messages = page.messages,
            hasMore = page.hasMore,
            cursor = page.cursor,
            afterCursor = page.messages.maxOfOrNull { it.offset } ?: page.afterCursor ?: 0L,
            context = page.context,
            loading = false,
            error = null,
            updatedAt = now,
        )
    }
    // Trả lời về trễ (long-poll cũ xả sau khi trang mới đã vào) mà đè rev cũ lên
    // là mất tin — rev không mới hơn thì giữ nguyên khung đang xem.
    if (!isChatRevNewer(rev, page.rev)) return copy(loading = false, error = null)
    val firstNew = page.messages.firstOrNull()?.offset ?: Long.MAX_VALUE
    val lastOld = messages.lastOrNull()?.offset
    // Trang non-OpenCode (limit=15) nếu có >15 tin mới lúc chat đóng thì page.messages không
    // nối tiếp đuôi cũ (lastOld < firstNew và còn trang giữa page.hasMore) → KHÔNG ghép dính
    // để tránh hổng tin vĩnh viễn không loadOlder được; thay bằng trang mới + cursor mới.
    val disjointGap = lastOld != null && page.messages.isNotEmpty() && lastOld < firstNew && page.hasMore
    val kept = if (disjointGap) emptyList() else messages.filter { it.offset < firstNew }
    val merged = kept + page.messages
    val hasMore = if (kept.isEmpty()) page.hasMore else this.hasMore
    val cursor = if (kept.isEmpty()) page.cursor else this.cursor
    return copy(
        name = page.name.ifBlank { name },
        cwd = page.cwd,
        home = page.home.ifBlank { home },
        size = page.size,
        file = page.file.ifBlank { file },
        rev = page.rev,
        messages = merged,
        hasMore = hasMore,
        cursor = cursor,
        afterCursor = page.afterCursor ?: merged.maxOfOrNull { it.offset } ?: afterCursor,
        context = page.context ?: context,
        loading = false,
        error = null,
        updatedAt = now,
    )
}

/**
 * Ghép trang incremental (`after=`) vào snapshot: chỉ nối tin CHƯA có, KHÔNG đụng
 * cursor/hasMore của trang cũ. `reset`/đổi nguồn thì thay cả trang như withFreshPage.
 * Đây là phần học từ Paseo: hội thoại dài/chạy nền không bị mất đoạn giữa vì server
 * trả "mọi tin sau mốc" thay vì "trang mới nhất".
 */
fun ChatUiState.withAfterPage(page: ChatPage): ChatUiState {
    val now = System.currentTimeMillis()
    val sourceChanged = file.isNotBlank() && page.file.isNotBlank() && page.file != file
    if (sourceChanged || page.reset) return withFreshPage(page)
    // Catch-up nhiều trang (hasNewer=true) có thể trả CÙNG rev (phiên không đổi giữa trang 1 và 2):
    // chỉ bỏ nếu page.rev THỰC SỰ CŨ HƠN rev đang xem. Nếu vẫn còn hasNewer, giữ rev cũ để lần
    // poll sau không bị server trả 304 làm kẹt phần tin còn thiếu.
    if (rev.isNotBlank() && page.rev.isNotBlank() && isChatRevNewer(page.rev, rev)) {
        return copy(loading = false, error = null)
    }
    val seen = messages.mapTo(HashSet()) { it.key }
    val add = page.messages.filter { it.key !in seen }
    // 21/12: OpenCode stream text bang UPDATE tai cung seq -> qsrv tra lai dong
    // boundary voi cung key. Thay tin cung key thay vi loc bo, neu khong chat dung
    // o doan stream dau tien (khong cap nhat cau tra loi cua agent).
    val byKey = LinkedHashMap<String, ChatMessage>(messages.size + page.messages.size)
    for (m in messages) byKey[m.key] = m
    for (m in page.messages) byKey[m.key] = m
    val merged = byKey.values.toList()
    val nextRev = if (page.hasNewer && rev.isNotBlank()) rev else page.rev.ifBlank { rev }
    return copy(
        name = page.name.ifBlank { name },
        cwd = page.cwd,
        home = page.home.ifBlank { home },
        size = page.size,
        file = page.file.ifBlank { file },
        rev = nextRev,
        messages = merged,
        afterCursor = page.afterCursor ?: add.maxOfOrNull { it.offset } ?: afterCursor,
        context = page.context ?: context,
        loading = false,
        error = null,
        updatedAt = now,
    )
}

/**
 * Holder cache transcript theo pane: giữ NGUYÊN snapshot [ChatUiState] (không
 * tách messages/rev/cursor... thành struct thô như cand-1) để mở lại là phát
 * đúng khung đang xem, kể cả lúc offline. Trang trắng (chưa tải được gì) không
 * đè cache cũ — nếu không rớt mạng một phát là mất sạch tin đã đọc.
 */
class ChatSnapshotCache(private val maxPanes: Int = MAX_CHAT_SNAPSHOTS) {
    // Access-order = LRU thật: pane vừa xem/sờ vào thì "mới", rớt pane cũ nhất.
    private val snapshots = object : LinkedHashMap<String, ChatUiState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChatUiState>): Boolean =
            size > maxPanes
    }

    /** Snapshot đã xem của [pane], null = chưa xem bao giờ. */
    fun forPane(pane: String): ChatUiState? = snapshots[pane]

    /** Cất snapshot đang xem; bỏ qua trang trắng để khỏi đè cache cũ. */
    fun store(pane: String, snapshot: ChatUiState) {
        if (snapshot.messages.isEmpty() && snapshot.rev.isBlank()) return
        // 23/10 (user: nút SEND kẹt ở "[…]", không bấm được): snapshot là ảnh chụp
        // để MỞ LẠI màn chat, không phải để khôi phục thao tác đang bay. `sending`
        // (và `answering`/`loading`) là trạng thái của một request cụ thể — lưu nó
        // vào cache rồi `openChat` làm `cached.copy(...)` là nút bị khoá vĩnh viễn
        // cho tới khi có request mới thành công, mà request đó không bao giờ chạy
        // vì nút đã khoá. Đúng vòng lặp chết người dùng gặp.
        snapshots[pane] = snapshot.copy(
            sending = false,
            answering = false,
            loading = false,
            // 27/11 (audit): đóng chat giữa lúc "load older"/upload/đang trả lời mà
            // không xoá cờ thì mở lại bị kẹt (nút load older bị chặn, card NEEDS YOU
            // khoá vĩnh viễn). Đều là trạng thái của request đang bay, không phải dữ liệu.
            loadingOlder = false,
            uploading = false,
            uploadProgress = null,
            blocked = null,
            answered = null,
            error = null,
        )
    }

    /** Đổi server (saveConfig): snapshot cũ là của qsrv khác — bỏ hết. */
    fun clear() {
        snapshots.clear()
    }

    /** Số pane đang giữ — test nắp LRU. */
    fun size(): Int = snapshots.size
}
