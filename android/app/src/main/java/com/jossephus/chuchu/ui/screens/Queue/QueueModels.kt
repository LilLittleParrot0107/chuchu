package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.jossephus.chuchu.ui.theme.ChuColors
import org.json.JSONArray
import org.json.JSONObject

/**
 * Defensive models for qsrv `GET /state?view=app`.
 *
 * Presentation metadata comes from qsrv. The parser tolerates missing or future
 * fields so server and app can be upgraded independently.
 */

enum class QueueTone {
    Dim, Accent, Ok, Warn, Error;

    companion object {
        /** Unknown tones stay readable without pretending to carry meaning. */
        fun from(raw: String?): QueueTone = when (raw) {
            "accent" -> Accent
            "ok" -> Ok
            "warn" -> Warn
            "error" -> Error
            else -> Dim
        }
    }
}

data class QueueAgent(
    val pane: String,
    val name: String,
    val glyph: String,
    val tone: QueueTone,
    val label: String,
    /** Short attention marker from qsrv; qq calls this the agent word. */
    val word: String,
    /**
     * Vân tay (mtime.size) transcript Claude Code của agent — qsrv chỉ stat, không đọc.
     * App so với lần xem cuối để hiện "CHAT · MỚI". null = agent không có transcript.
     */
    val chatRev: String? = null,
    /** Loại agent herdr báo ("claude"/"opencode"/"agy"/"codex") — tô màu tên theo loại (user chốt 16/9). */
    val agent: String? = null,
    /** Tin cuối của transcript, dồn 1 dòng ≤160 ký tự — hàng HỘI THOẠI (UI G1) đọc nhanh. */
    val preview: String = "",
    /** Giờ ISO UTC của tin cuối (qsrv /state preview_ts); "" = không có. */
    val previewTs: String = "",
    /** Thư mục làm việc hiện tại (working directory) của session agent. */
    val cwd: String = "",
) {
    /** Trạng thái runtime đọc từ nhãn qsrv — xem [AgentState]. */
    val state: AgentState get() = AgentState.of(label)
}

/**
 * Trạng thái runtime của một session, đọc từ NHÃN đã dịch của qsrv (A_VIEW) chứ không theo
 * tone: tone chỉ là màu, hai trạng thái khác nhau có thể cùng màu. MỘT chỗ duy nhất cho
 * roster, chấm trạng thái, màu tên và ô gõ — trước 21/9 bốn nơi tự liệt kê nhãn, lệch nhau.
 * Thứ tự khai báo = thứ tự roster (user chốt 4/9, 16/9): cần TAY người trên cùng, rồi đang
 * chạy, vừa xong NGAY DƯỚI đang chạy, rảnh, chưa rõ; nhãn lạ (down/gone) xuống đáy.
 */
enum class AgentState {
    Blocked, Working, Done, Idle, Unknown, Other;

    companion object {
        fun of(label: String): AgentState = when (label.trim().lowercase()) {
            "needs approval", "blocked" -> Blocked
            "working", "busy" -> Working
            "done" -> Done
            "idle" -> Idle
            "unknown", "unsure" -> Unknown
            else -> Other
        }
    }
}

/**
 * Sắp theo [AgentState]. Trong nhóm ĐÃ XONG / RẢNH, session có hoạt động gần nhất
 * (previewTs mới nhất) lên trước (18/9). Nhóm cần duyệt / đang chạy GIỮ thứ tự server
 * (= thứ tự herdr, sortedWith là stable): agent vừa nói mà nhảy lên đầu thì hàng đảo liên tục
 * khi nhiều agent cùng chạy — đúng cái đã cố tình tránh từ 4/9.
 */
fun List<QueueAgent>.byPriority(): List<QueueAgent> = sortedWith(
    compareBy<QueueAgent> { it.state }
        .thenByDescending { if (it.state >= AgentState.Done) it.previewTs else "" }
)

/** Transient action result; connection failures remain durable UI errors. */
enum class QueueFeedbackTone { Info, Success, Warning, Error }

data class QueueFeedback(
    val id: Long,
    val text: String,
    val tone: QueueFeedbackTone,
)

// Bản dịch tone -> màu sống ở models (không phải QueueScreen): mọi composable
// ngoài màn hình Queue (pill, FAB, banner) đều cần, để đây tránh mỗi nơi tự viết.
@Composable
internal fun QueueTone.color(): Color {
    val colors = ChuColors.current
    return when (this) {
        QueueTone.Accent -> colors.accent
        QueueTone.Ok -> colors.success
        QueueTone.Warn -> colors.warning
        QueueTone.Error -> colors.error
        QueueTone.Dim -> colors.textMuted
    }
}

@Composable
internal fun QueueFeedbackTone.color(): Color {
    val colors = ChuColors.current
    return when (this) {
        QueueFeedbackTone.Info -> colors.accent
        QueueFeedbackTone.Success -> colors.success
        QueueFeedbackTone.Warning -> colors.warning
        QueueFeedbackTone.Error -> colors.error
    }
}

private val queueFeedbackWhitespace = Regex("\\s+")
/** org.json trả chuỗi "null" cho optString của giá trị null — quy về null thật, rỗng cũng vậy. */
private fun JSONObject.optStringOrNull(key: String): String? =
    optString(key).takeIf { it.isNotBlank() && it != "null" }

/** Keep transient feedback compact; full details remain in logs. */
internal fun normalizeQueueFeedbackText(raw: String, fallback: String): String {
    val compact = raw.trim().replace(queueFeedbackWhitespace, " ").ifBlank { fallback.trim() }
    if (compact.length <= 160) return compact
    return compact.take(159).trimEnd() + "…"
}

data class QueueState(
    val rev: String,
    val agents: List<QueueAgent>,
    /** qsrv không đọc được herdr — [agents] rỗng KHÔNG có nghĩa là hết pane. */
    val agentsError: String? = null,
) {
    companion object {
        val Empty = QueueState(
            rev = "",
            agents = emptyList(),
            agentsError = null,
        )

        fun parse(json: String): QueueState = fromObject(JSONObject(json))

        fun fromObject(o: JSONObject): QueueState = QueueState(
            rev = o.optString("rev"),
            agentsError = o.optStringOrNull("agents_error"),
            agents = o.optJSONArray("agents")
                .mapObjects(::parseAgent)
                .filter { it.pane.isNotBlank() }
                .distinctBy(QueueAgent::pane)
                // Sắp ở đây chứ không ở roster: agents.first() là pane mặc
                // định khi chưa chọn gì, nên mở Queue là đứng ngay ở agent
                // đang cần duyệt.
                .byPriority(),
        )

        private fun parseAgent(o: JSONObject) = QueueAgent(
            pane = o.optStringSafe("pane"),
            name = o.optStringSafe("name").ifEmpty { o.optStringSafe("pane") },
            glyph = o.optStringSafe("glyph").ifEmpty { "•" },
            tone = QueueTone.from(o.optStringSafe("tone")),
            label = o.optStringSafe("label"),
            word = o.optStringSafe("word"),
            chatRev = o.optStringOrNull("chat_rev"),
            agent = o.optStringOrNull("agent"),
            preview = o.optStringSafe("preview"),
            previewTs = o.optStringSafe("preview_ts"),
            cwd = o.optStringSafe("cwd"),
        )

        /** A malformed row must not hide the rest of a valid state. */
        private fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T): List<T> {
            if (this == null) return emptyList()
            val out = ArrayList<T>(length())
            for (i in 0 until length()) {
                optJSONObject(i)?.let { out.add(f(it)) }
            }
            return out
        }
    }
}


/**
 * Một tin trong màn CHAT của agent (qsrv `GET /chat`, 16/9). qsrv đọc thẳng transcript
 * Claude Code từ đuôi file, không sao chép; app chỉ giữ trang đang xem.
 *
 * [role]: `user` (anh gõ) · `assistant` (markdown) · `tool` (một lần gọi tool, [res] là
 * kết quả đã cắt còn 2 KB, [resLen] độ dài thật) · `think` (chỉ hiện một dòng nhỏ).
 * [offset] = vị trí byte của bản ghi trong file — ổn định vì file chỉ nối thêm, dùng
 * để ghép trang mới với trang cũ và làm key danh sách.
 */
data class ChatMessage(
    val role: String,
    val uuid: String,
    val ts: String,
    val text: String = "",
    val toolName: String = "",
    val desc: String = "",
    val toolId: String = "",
    val res: String? = null,
    val resLen: Int = 0,
    val err: Boolean = false,
    val offset: Long = 0L,
    /** Thứ tự trong cùng bản ghi (một bản ghi assistant có thể vừa text vừa tool_use). */
    val sub: Int = 0,
    /**
     * Các đoạn dẫn trước của CÙNG một lượt (collapse ở read side — xem
     * [collapseAssistantTurns]); rỗng = tin một đoạn như trước. Bubble thường
     * chỉ hiện đoạn cuối, đoạn này nở ra khi chạm "N earlier".
     */
    val paras: List<String> = emptyList(),
    /**
     * Chỉ dùng cho role "summary" (sinh ở client): các tool call của lượt, giữ
     * nguyên để mở rộng xem chi tiết. Không đến từ JSON /chat.
     */
    val children: List<ChatMessage> = emptyList(),
    /** qsrv tóm tắt tool của lượt (chỉ tin user): "3 read · 1 edit". */
    val summary: String = "",
) {
    // /chat cũ/khuyết `off` từng gán offset=-1 cho mọi tin → key trùng và
    // LazyColumn ném "Key was already used". UUID là duy nhất trong file.
    val key: String get() = if (offset >= 0) "$offset:$sub" else "u:$uuid:$sub"
    val isTool: Boolean get() = role == "tool"
}

/**
 * Context đã dùng của phiên (7/11, học Paseo context-window-meter): biết lúc nào nên /compact
 * khi đang ở trên điện thoại. qsrv đọc usage của lượt assistant cuối trong transcript.
 */
data class ChatContext(val used: Long, val max: Long) {
    val percent: Int get() = ((used * 100) / max).toInt().coerceIn(0, 100)
}

data class ChatPage(
    val pane: String,
    val name: String,
    val cwd: String,
    /** Home của user trên host (qsrv), để ghép đường dẫn file ⊕ tải lên: `<home>/inbox/<tên>`. */
    val home: String,
    val file: String,
    val size: Long,
    val rev: String,
    /**
     * Server bao nguon bi rewind/truncate (Paseo: cursor stale -> reset). Khi true
     * phải THAY ca trang, khong ghep theo offset — rev lui se bi rev-guard bo qua.
     */
    val reset: Boolean = false,
    val messages: List<ChatMessage>,
    /** Offset để xin trang cũ hơn (`before=`); null = đã tới đầu file. */
    val cursor: Long?,
    val hasMore: Boolean,
    /** Mốc cuối đã quét khi xin incremental (`after=`), kể cả row không tạo tin. */
    val afterCursor: Long? = null,
    /** Còn tin MỚI hơn sau [afterCursor] — app xin tiếp ngay, không đợi long-poll. */
    val hasNewer: Boolean = false,
    /** Token context phiên đang chiếm / cửa sổ của model (7/11); null = nguồn không báo. */
    val context: ChatContext? = null,
) {
    companion object {
        fun parse(json: String): ChatPage {
            val o = JSONObject(json)
            val arr = o.optJSONArray("messages")
            val out = ArrayList<ChatMessage>(arr?.length() ?: 0)
            var lastOff = -1L
            var sub = 0
            if (arr != null) for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val role = m.optStringSafe("role")
                if (role !in CHAT_ROLES) continue
                val off = m.optLong("off", -1L)
                sub = if (off == lastOff) sub + 1 else 0
                lastOff = off
                out += ChatMessage(
                    role = role,
                    uuid = m.optStringSafe("uuid"),
                    ts = m.optStringSafe("ts"),
                    text = m.optStringSafe("text"),
                    toolName = m.optStringSafe("name"),
                    desc = m.optStringSafe("desc"),
                    toolId = m.optStringSafe("id"),
                    res = if (m.has("res") && !m.isNull("res")) m.optString("res") else null,
                    resLen = m.optInt("resLen", 0),
                    err = m.optBoolean("err", false),
                    offset = off,
                    sub = sub,
                    summary = m.optStringSafe("summary"),
                )
            }
            return ChatPage(
                pane = o.optStringSafe("pane"),
                name = o.optStringSafe("name"),
                cwd = o.optStringSafe("cwd"),
                home = o.optStringSafe("home"),
                file = o.optStringSafe("file"),
                size = o.optLong("size", 0L),
                rev = o.optStringSafe("rev"),
                reset = o.optBoolean("reset", false),
                messages = out,
                cursor = if (o.has("cursor") && !o.isNull("cursor")) o.optLong("cursor") else null,
                hasMore = o.optBoolean("has_more", false),
                afterCursor = if (o.has("after_cursor") && !o.isNull("after_cursor")) o.optLong("after_cursor") else null,
                hasNewer = o.optBoolean("has_newer", false),
                context = o.optJSONObject("context")?.let { c ->
                    ChatContext(c.optLong("used"), c.optLong("max")).takeIf { it.max > 0 }
                },
            )
        }

        private val CHAT_ROLES = setOf("user", "assistant", "tool", "think")
    }
}

/**
 * Một dòng của `qsrv /files/search` (25/9): [path] tương đối trong vùng portal,
 * [isDir] = mục này là thư mục (qsrv đặt khóa JSON "dir" nhưng giá trị là BOOL).
 */
data class FileHit(
    val path: String,
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val mtimeMs: Long,
) {
    /** Thư mục CHỨA mục này ("" = gốc portal) — cột phụ trên hàng kết quả search. */
    val parentDir: String get() = path.substringBeforeLast('/', "")
}

/**
 * Kết quả `GET /files/search`: [total] là TỔNG khớp trên chỉ mục, [hits] chỉ là
 * trang đầu (server cắt theo limit). [error] chỉ khác null khi client tự điền
 * lúc gọi hỏng — parse JSON thành công thì không bao giờ có.
 */
data class FileSearchResult(
    val hits: List<FileHit>,
    val total: Int,
    val tookMs: Double,
    val error: String? = null,
) {
    companion object {
        fun parse(json: String): FileSearchResult {
            val o = JSONObject(json)
            val arr = o.optJSONArray("results")
            val out = ArrayList<FileHit>(arr?.length() ?: 0)
            if (arr != null) for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                out += FileHit(
                    path = h.optString("path"),
                    name = h.optString("name"),
                    isDir = h.optBoolean("dir", false),
                    size = h.optLong("size", 0L),
                    // qsrv trả mtime GIÂY (st.st_mtime) — UI quen mili giây như dufs.
                    mtimeMs = h.optLong("mtime", 0L) * 1000,
                )
            }
            return FileSearchResult(
                hits = out,
                total = o.optInt("total", out.size),
                tookMs = o.optDouble("took_ms", 0.0),
            )
        }
    }
}

/**
 * Gộp các đoạn assistant LIÊN TIẾP của cùng một lượt (không có user/tool chen giữa)
 * thành một bubble: đoạn cuối là `text`, các đoạn trước nằm trong [ChatMessage.paras]
 * (bubble thường chỉ hiện đoạn cuối). `think` bị bỏ khỏi tầm nhìn mặc định — và vì
 * nó bị bỏ NÊN hai đoạn assistant kề nhau qua một block think vẫn gộp làm một.
 * Key giữ của tin ĐẦU để bubble không đổi chỗ khi lượt dài thêm giữa hai lần poll.
 */
/**
 * Tin của anh gửi cuối cùng trong danh sách ĐÃ gộp — neo của lần mở chat (25/9, user:
 * "xuống đoạn chat cuối cùng t nhắn"): mở hội thoại là đọc tiếp từ "lần trước mình nhắn
 * gì" + phần agent trả lời bên dưới, không phải đuôi agent đang chạy ở đáy tuyệt đối.
 * −1 = hội thoại chưa có tin của anh → giữ nguyên nhảy đáy. Trong LazyColumn của
 * QueueChatView tin này nằm ở index + 1 (item 0 là nút "load older").
 */
internal fun lastUserMessageIndex(messages: List<ChatMessage>): Int =
    messages.indexOfLast { it.role == "user" }

fun collapseAssistantTurns(messages: List<ChatMessage>): List<ChatMessage> {
    val out = ArrayList<ChatMessage>(messages.size)
    var tools = ArrayList<ChatMessage>()

    // Paseo fold: tool call của một lượt gom thành MỘT dòng tóm tắt dưới tin user;
    // chạm mới mở children. Trước đây tool bị bỏ hẳn nên chat chỉ thấy chữ cuối.
    fun flushTools() {
        if (tools.isEmpty()) return
        val first = tools.first()
        out.add(first.copy(
            role = "summary",
            uuid = "summary:${first.key}",
            text = summarizeTools(tools),
            offset = -1L,
            sub = 0,
            toolName = "",
            desc = "",
            res = null,
            resLen = 0,
            err = false,
            paras = emptyList(),
            children = tools.toList(),
        ))
        tools = ArrayList()
    }

    var i = 0
    while (i < messages.size) {
        val m = messages[i]
        when {
            m.role == "think" -> i++
            m.role == "tool" -> { tools.add(m); i++ }
            m.role == "assistant" && m.text.isBlank() -> i++
            m.role == "assistant" -> {
                flushTools()
                val run = ArrayList<String>()
                run.add(m.text)
                var last = m
                var j = i + 1
                while (j < messages.size) {
                    val n = messages[j]
                    // think + assistant rỗng (bản ghi chỉ tool_use) là "vô hình" nên
                    // bị NHẢY QUA chứ không cắt lượt.
                    if (n.role == "think" || (n.role == "assistant" && n.text.isBlank())) { j++; continue }
                    if (n.role != "assistant") break
                    run.add(n.text); last = n; j++
                }
                out.add(if (run.size == 1) m else m.copy(text = last.text, ts = last.ts, paras = run.dropLast(1)))
                i = j
            }
            else -> { flushTools(); out.add(m); i++ }
        }
    }
    flushTools()
    return out
}

/** Nhãn ngắn cho tool, giữ đúng các tool phổ biến của Claude/OpenCode/Codex. */
internal fun toolCategory(name: String): String = when (val n = name.trim().lowercase()) {
    "read", "view", "open", "cat" -> "read"
    "edit", "write", "patch", "apply_patch", "multiedit" -> "edit"
    "shell", "bash", "exec", "command", "run", "terminal" -> "shell"
    "grep", "glob", "search", "find", "ls" -> "search"
    "webfetch", "websearch", "fetch", "browser" -> "web"
    "task", "agent", "subagent" -> "agent"
    else -> n.ifBlank { "tool" }
}

/** "1 read · 2 edit · 3 shell" theo thứ tự xuất hiện; không đếm think. */
internal fun summarizeTools(tools: List<ChatMessage>): String {
    val counts = LinkedHashMap<String, Int>()
    for (t in tools) {
        val k = toolCategory(t.toolName)
        counts[k] = (counts[k] ?: 0) + 1
    }
    return counts.entries.joinToString(" · ") { (k, v) -> "$v $k" }
}

/**
 * Prompt đang chặn một pane — qsrv `GET /blocked` bóc từ màn hình pane (21/9): Claude Code
 * xin quyền chạy lệnh (`permission`), AskUserQuestion (`question`) hay menu lạ (`generic`).
 * Thẻ NEEDS YOU cuối chat vẽ từ đây; chạm lựa chọn = `POST /blocked/answer {pane, n}`.
 */
data class BlockedPrompt(
    val kind: String,
    val title: String,
    val question: String,
    /** Lệnh + mô tả (prompt xin quyền) — hiện trong khung xám trên câu hỏi. */
    val detail: List<String>,
    val options: List<BlockedOption>,
    /** Chân prompt nguyên văn ("Esc to cancel · Tab to amend"). */
    val hint: String,
    /** Form AskUserQuestion chọn NHIỀU (23/9): ô "[ ]", tích rồi SUBMIT = `POST /blocked/answer {pane, ns}`. */
    val multi: Boolean = false,
    /** Form NHIỀU câu hỏi (23/9): số ô tab trên đầu form; ≥ 2 thì nút của thẻ chọn nhiều là NEXT, không phải SUBMIT. */
    val tabCount: Int = 0,
    /** "2/3" = đang ở câu 2 của 3 (rỗng khi form một câu hoặc trang Review). */
    val step: String = "",
    /** Trang cuối "Review your answers": detail = các cặp câu hỏi → trả lời, lựa chọn Submit answers / Cancel. */
    val review: Boolean = false,
    /**
     * Nút của thẻ chọn nhiều GỬI luôn (true) hay chỉ SANG CÂU KẾ (false) — qsrv tính theo từng TUI (23/9):
     * Claude/opencode form một câu = gửi, nhiều câu = sang câu kế rồi trang Review; agy câu cuối = gửi, câu giữa = Next.
     */
    val submits: Boolean = true,
) {
    /** Đổi khi prompt đổi (gồm cả detail/step/review) — tránh 2 lệnh Bash liên tiếp bị giữ khoá. */
    val signature: String
        get() = "$kind|$title|$question|$step|$review|${detail.joinToString("\n")}|" +
            options.joinToString("|") { "${it.n}:${it.label}" }

    companion object {
        /** null = pane không có prompt bóc được (hoặc không có lựa chọn nào — không có gì để chạm). */
        fun parse(o: JSONObject?): BlockedPrompt? {
            if (o == null) return null
            val options = ArrayList<BlockedOption>()
            o.optJSONArray("options")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val x = arr.optJSONObject(i) ?: continue
                    val n = x.optInt("n", -1)
                    if (n < 1) continue
                    options += BlockedOption(
                        n, x.optStringSafe("label"), x.optStringSafe("desc"), x.optBoolean("selected", false),
                        checkbox = x.optBoolean("checkbox", false), checked = x.optBoolean("checked", false),
                    )
                }
            }
            if (options.isEmpty()) return null
            val detail = ArrayList<String>()
            o.optJSONArray("detail")?.let { arr ->
                for (i in 0 until arr.length()) {
                    if (!arr.isNull(i)) arr.optString(i).takeIf { it.isNotBlank() }?.let(detail::add)
                }
            }
            return BlockedPrompt(
                kind = o.optStringSafe("kind").ifBlank { "generic" },
                title = o.optStringSafe("title"),
                question = o.optStringSafe("question"),
                detail = detail,
                options = options,
                hint = o.optStringSafe("hint"),
                multi = o.optBoolean("multi", false),
                tabCount = o.optJSONArray("tabs")?.length() ?: 0,
                step = o.optStringSafe("step"),
                review = o.optBoolean("review", false),
                submits = o.optBoolean("submits", (o.optJSONArray("tabs")?.length() ?: 0) < 2),
            )
        }
    }
}

/** `answered` của thẻ khi đã SUBMIT một bộ ô tích (không phải một số lựa chọn). */
/** Thư mục gợi ý cho tấm NEW SESSION (qsrv /launch/recent): cwd các phiên đang chạy + lịch sử mở. */
data class LaunchDir(val path: String, val short: String, val agent: String = "", val name: String = "")

/** Model mà pane/phiên đang dùng (qsrv GET /models). */
data class AgentModelRef(
    val providerID: String = "",
    val id: String,
    val variant: String? = null,
    val label: String = "",
) {
    val displayName: String get() = label.ifBlank { id }
    val variantLabel: String? get() = variant?.takeIf { it.isNotBlank() && it != "default" }
    val display: String get() = variantLabel?.let { "#$it ${displayName}" } ?: displayName
}

data class AgentModel(
    val providerID: String = "",
    val id: String,
    val name: String,
    val variants: List<String> = emptyList(),
) {
    fun ref(variant: String?): AgentModelRef = AgentModelRef(providerID, id, variant, name)
}

/** Trạng thái model dùng chung cho chip model trong chat và selector của NEW SESSION. */
data class ModelsUiState(
    val loading: Boolean = false,
    val agent: String = "",
    val current: AgentModelRef? = null,
    val models: List<AgentModel> = emptyList(),
    val error: String? = null,
    val switching: Boolean = false,
)

/** Một session cũ để RESUME (qsrv GET /sessions: opencode + agy). */
data class AgentSession(
    val agent: String,
    val id: String,
    val title: String,
    val cwd: String,
    val updated: Long,
    val pane: String? = null,
    val live: Boolean = false,
)

data class LaunchSessionsState(
    val loading: Boolean = false,
    val sessions: List<AgentSession> = emptyList(),
    val error: String? = null,
)

/** Yêu cầu mở phiên từ tấm SESSION (NEW hoặc RESUME). */
data class LaunchRequest(
    val agent: String,
    val cwd: String,
    val prompt: String = "",
    val sessionId: String? = null,
    val model: AgentModelRef? = null,
)

const val BLOCKED_MULTI_SENT = -1

data class BlockedOption(
    val n: Int,
    val label: String,
    val desc: String = "",
    /** Lựa chọn Claude đang trỏ (❯) trên terminal. */
    val selected: Boolean = false,
    /** Ô tích của form chọn nhiều ("[ ] apple"); `checked` = đang tích trên terminal. */
    val checkbox: Boolean = false,
    val checked: Boolean = false,
    /** ACP permission option requiring long-press confirmation (e.g. allow_always or destructive cmd). */
    val risky: Boolean = false,
    /** Exact ACP permission `optionId` (empty for qsrv TUI prompts). */
    val optionId: String = "",
) {
    /**
     * Lựa chọn "gõ tiếp": gửi số xong, câu trả lời gõ ở ô dưới đi thẳng vào pane. Claude Code:
     * "Type something." / "Chat about this"; opencode: "Type your own answer"; agy: "Write-in...".
     */
    val opensComposer: Boolean
        get() = label.trim().trimEnd('.', '…').lowercase().let {
            it == "type something" || it == "chat about this" || it == "type your own answer" || it.startsWith("write-in")
        }
}

// ── DÒNG THỜI GIAN kiểu T2 (user chốt 22/9): ô 30 phút, trong ô gom theo phiên ──────────────

/**
 * Bỏ tiền tố "OC | " mà TUI opencode gắn vào title pane (qsrv cũng dùng nó để map
 * phiên — app chỉ HIỂN THỊ tên, nên cắt ở lớp hiển thị; màu session vẫn hash từ tên
 * gốc qua [AgentKind.sessionColor] nên không đổi màu khi cắt). 1B duyệt preview 16/10.
 */
/** Tránh bug Android `JSONObject.optString` trả chuỗi `"null"` khi giá trị JSON là null. */
private fun JSONObject.optStringSafe(key: String): String =
    if (isNull(key)) "" else optString(key, "")

internal fun cleanSessionName(name: String): String = when {
    name.startsWith("OC | ") -> name.removePrefix("OC | ")
    name.startsWith("DSH | ") -> name.removePrefix("DSH | ")
    else -> name
}
