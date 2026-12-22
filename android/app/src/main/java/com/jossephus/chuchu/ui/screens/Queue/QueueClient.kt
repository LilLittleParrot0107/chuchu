package com.jossephus.chuchu.ui.screens.Queue

import com.jossephus.chuchu.data.model.machine.MachineSnapshot
import com.jossephus.chuchu.data.model.machine.parseMachineSnapshot
import com.jossephus.chuchu.data.network.normalizeQueueBaseUrl
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.SSLException
import org.json.JSONArray

/**
 * Client HTTP cho qsrv. Chặn luồng — gọi từ Dispatchers.IO.
 *
 * qsrv chỉ nghe loopback và ra tailnet qua `tailscale serve`, nên đường đi này
 * không bao giờ chạm internet. Vẫn gửi Bearer token vì hàng đợi này **gõ được
 * lệnh vào agent**: một node tailnet bị chiếm cũng không được phép sai khiến.
 */
class QueueClient(
    private val baseUrl: String,
    private val token: String,
    private val connectTimeoutMs: Int = 4000,
    private val readTimeoutMs: Int = 8000,
) {
    @Volatile
    private var omitConfiguredToken = token.isBlank()

    /**
     * `qsrv` accepts the authenticated Tailscale identity without a token. If
     * an old token is still stored on the phone, it deliberately returns 401
     * so a broken configuration is visible. The native app can safely recover
     * by retrying without that token: Tailscale identity is still checked by
     * the server before the request reaches any queue operation.
     */
    @Volatile
    var recoveredWithoutToken: Boolean = false
        private set

    sealed interface Fetch {
        data class Fresh(val state: QueueState) : Fetch
        /** Server báo rev không đổi (304) — giữ nguyên state đang hiển thị. */
        data object Unchanged : Fetch
        data class Failed(val message: String, val needsAuth: Boolean = false) : Fetch
    }

    /** Kết quả mở stream SSE: phân biệt "qsrv cũ không có /events" (lùi hẳn về long-poll)
     *  với "đứt mạng/lỗi auth" kèm thông báo thật để UI không bị màn hình trắng. */
    sealed interface EventsOpen {
        data class Ok(val conn: HttpURLConnection) : EventsOpen
        data object Unsupported : EventsOpen
        data class Failed(val message: String, val needsAuth: Boolean = false) : EventsOpen
    }

    /**
     * Mở `/events` (SSE): giữ kết nối, server đẩy `event: state` mỗi khi rev đổi.
     * 404 → Unsupported (qsrv cũ). 401 + có token → thử lại KHÔNG token trước; CHỈ khi
     * thử lại thành công (200/404) mới đánh dấu recoveredWithoutToken (tránh xoá oan token).
     */
    fun openEvents(): EventsOpen {
        val configuredToken = token.takeUnless { omitConfiguredToken || it.isBlank() }
        val first = openEventsOnce(configuredToken)
        if (first !is EventsOpen.Failed || !first.needsAuth || configuredToken == null) return first
        val withoutToken = openEventsOnce(null)
        if (withoutToken is EventsOpen.Ok || withoutToken is EventsOpen.Unsupported) {
            omitConfiguredToken = true
            recoveredWithoutToken = true
        }
        return withoutToken
    }

    private fun openEventsOnce(bearerToken: String?): EventsOpen {
        val endpoint = normalizeQueueBaseUrl(baseUrl)
        val conn = try {
            TailnetHttp.open(URL(endpoint + "/events")).apply {
                connectTimeout = connectTimeoutMs
                // > heartbeat 15s của qsrv: im quá 90s = đứt, đọc sẽ ném timeout để nối lại.
                readTimeout = 90_000
                if (!bearerToken.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                }
                setRequestProperty("Accept", "text/event-stream")
            }
        } catch (e: Exception) {
            return EventsOpen.Failed("Could not open qsrv stream (${e.javaClass.simpleName})")
        }
        return try {
            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_OK -> EventsOpen.Ok(conn)
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    runCatching { conn.disconnect() }
                    EventsOpen.Unsupported
                }
                HttpURLConnection.HTTP_UNAUTHORIZED -> {
                    runCatching { conn.disconnect() }
                    EventsOpen.Failed("The token is invalid or has changed", needsAuth = true)
                }
                HttpURLConnection.HTTP_FORBIDDEN -> {
                    runCatching { conn.disconnect() }
                    EventsOpen.Failed("qsrv access denied (403) — open Tailscale and verify the account", needsAuth = true)
                }
                else -> {
                    runCatching { conn.disconnect() }
                    EventsOpen.Failed("qsrv server error ($code)")
                }
            }
        } catch (e: SocketTimeoutException) {
            runCatching { conn.disconnect() }
            EventsOpen.Failed("qsrv timed out — check Tailscale")
        } catch (e: UnknownHostException) {
            runCatching { conn.disconnect() }
            EventsOpen.Failed("qsrv host not found — check Tailscale VPN/DNS")
        } catch (e: SSLException) {
            runCatching { conn.disconnect() }
            EventsOpen.Failed("Could not establish HTTPS to qsrv (${e.javaClass.simpleName})")
        } catch (e: IOException) {
            runCatching { conn.disconnect() }
            EventsOpen.Failed(offlineMessage(e))
        } catch (e: Exception) {
            runCatching { conn.disconnect() }
            EventsOpen.Failed("Could not read qsrv stream (${e.javaClass.simpleName})")
        }
    }

    sealed interface Act {
        data class Ok(val rev: String) : Act
        /** Prompt/agent state đã đổi từ lúc đọc — phải tải lại rồi thao tác lại. */
        data class Conflict(val rev: String) : Act
        data class Failed(val message: String, val needsAuth: Boolean = false) : Act
    }

    sealed interface MachineFetch {
        data class Ok(val snapshot: MachineSnapshot) : MachineFetch
        data class Failed(val message: String, val needsAuth: Boolean = false) : MachineFetch
    }

    sealed interface ChatFetch {
        data class Fresh(val page: ChatPage) : ChatFetch
        /** since == rev trên server (304) — giữ trang đang xem. */
        data object Unchanged : ChatFetch
        data class Failed(val message: String, val needsAuth: Boolean = false) : ChatFetch
    }

    sealed interface SwitchAccountResult {
        /** Server trả ngay `{ok, acc}`; việc làm mới quota chạy nền phía server. */
        data class Ok(val acc: String) : SwitchAccountResult
        data class Failed(val message: String, val needsAuth: Boolean = false) : SwitchAccountResult
    }

    sealed interface FilesSearch {
        data class Ok(val result: FileSearchResult) : FilesSearch
        data class Failed(val message: String, val needsAuth: Boolean = false) : FilesSearch
    }

    /**
     * `GET /chat` (16/9): [limit] tin cuối của transcript agent [pane]; [before] = cursor
     * trang trước để lấy tin cũ hơn; [sinceRev] + [waitSec] = long-poll như /state, server
     * giữ tới khi file đổi rồi trả 200, hết giờ trả 304.
     */
    fun chat(
        pane: String,
        limit: Int = 50,
        before: Long? = null,
        sinceRev: String? = null,
        waitSec: Int = 0,
        tools: Boolean = false,
        after: Long? = null,
        onConnection: ((HttpURLConnection?) -> Unit)? = null,
    ): ChatFetch {
        val wait = if (sinceRev.isNullOrEmpty() || before != null) 0 else waitSec.coerceIn(0, 25)
        // tools=1 mới lấy dòng tool/suy nghĩ; mặc định bỏ (user 16/9) — trang nhẹ hơn nhiều.
        val q = StringBuilder("/chat?pane=").append(URLEncoder.encode(pane, "UTF-8")).append("&limit=").append(limit)
        if (tools) q.append("&tools=1")
        if (before != null) q.append("&before=").append(before)
        if (after != null) q.append("&after=").append(after)
        if (!sinceRev.isNullOrEmpty() && before == null) {
            q.append("&since=").append(URLEncoder.encode(sinceRev, "UTF-8"))
            if (wait > 0) q.append("&wait=").append(wait)
        }
        return try {
            val (code, body) = request(q.toString(), null, readTimeoutMs + wait * 1000, onConnection)
            when (code) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> ChatFetch.Unchanged
                HttpURLConnection.HTTP_OK -> ChatFetch.Fresh(ChatPage.parse(body))
                HttpURLConnection.HTTP_NOT_FOUND -> ChatFetch.Failed(
                    runCatching { JSONObject(body).optString("error") }.getOrNull()?.takeIf { it.isNotBlank() }
                        ?: "This qsrv has no /chat yet — update qsrv on the host",
                )
                HttpURLConnection.HTTP_UNAUTHORIZED -> ChatFetch.Failed("The token is invalid or has changed", needsAuth = true)
                HttpURLConnection.HTTP_FORBIDDEN -> ChatFetch.Failed("Access denied (403) — open Tailscale and verify the account", needsAuth = true)
                else -> ChatFetch.Failed("Chat server error ($code)")
            }
        } catch (e: SocketTimeoutException) {
            ChatFetch.Failed("Chat read timed out — check Tailscale")
        } catch (e: UnknownHostException) {
            ChatFetch.Failed("Host not found — check Tailscale VPN/DNS")
        } catch (e: IOException) {
            ChatFetch.Failed(offlineMessage(e))
        } catch (e: Exception) {
            ChatFetch.Failed("Could not read the chat (${e.javaClass.simpleName})")
        }
    }

    /** `POST /chat/send`: gõ thẳng [text] + Enter vào pane của agent (không qua hàng đợi). */
    fun chatSend(pane: String, text: String, clientMessageId: String? = null): Act {
        val payload = JSONObject().apply {
            put("pane", pane)
            put("text", text)
            if (!clientMessageId.isNullOrBlank()) put("clientMessageId", clientMessageId)
        }
        return send("/chat/send", payload)
    }

    sealed interface BlockedFetch {
        /** [prompt] null = không bóc được prompt nào dù herdr có thể vẫn báo kẹt. */
        data class Ok(val blocked: Boolean, val prompt: BlockedPrompt?) : BlockedFetch
        data class Failed(val message: String, val needsAuth: Boolean = false) : BlockedFetch
    }

    /**
     * `GET /blocked?pane=` (21/9): qsrv đọc màn hình pane NGAY LÚC GỌI (không cache) và bóc
     * prompt đang chặn — chỉ gọi khi agent kẹt, và thưa (xem QueueViewModel.syncBlockedPolling).
     */
    /** `GET /diff?pane=`: thay đổi chưa commit trong thư mục của pane (null = lỗi / không phải git). */
    fun diff(pane: String): WorkspaceDiff? = runCatching {
        val (code, body) = request("/diff?pane=" + URLEncoder.encode(pane, "UTF-8"), null)
        if (code == HttpURLConnection.HTTP_OK) WorkspaceDiff.parse(body) else null
    }.getOrNull()

    /** `GET /diff/file?pane=&path=`: patch của một file nằm trong danh sách diff. */
    fun diffFile(pane: String, path: String): FileDiff? = runCatching {
        val (code, body) = request(
            "/diff/file?pane=" + URLEncoder.encode(pane, "UTF-8") + "&path=" + URLEncoder.encode(path, "UTF-8"),
            null,
        )
        if (code == HttpURLConnection.HTTP_OK) FileDiff.parse(body) else null
    }.getOrNull()

    fun blocked(pane: String): BlockedFetch = try {
        val (code, body) = request("/blocked?pane=" + URLEncoder.encode(pane, "UTF-8"), null)
        when (code) {
            HttpURLConnection.HTTP_OK -> {
                val o = JSONObject(body)
                BlockedFetch.Ok(o.optBoolean("blocked", false), BlockedPrompt.parse(o.optJSONObject("prompt")))
            }
            HttpURLConnection.HTTP_NOT_FOUND -> BlockedFetch.Failed(
                runCatching { JSONObject(body).optString("error") }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: "This qsrv has no /blocked yet — update qsrv on the host",
            )
            HttpURLConnection.HTTP_UNAUTHORIZED -> BlockedFetch.Failed("The token is invalid or has changed", needsAuth = true)
            HttpURLConnection.HTTP_FORBIDDEN -> BlockedFetch.Failed("Access denied (403) — open Tailscale and verify the account", needsAuth = true)
            else -> BlockedFetch.Failed("qsrv /blocked $code")
        }
    } catch (e: IOException) {
        BlockedFetch.Failed(offlineMessage(e))
    } catch (e: Exception) {
        BlockedFetch.Failed("Could not read the prompt (${e.javaClass.simpleName})")
    }

    /**
     * `POST /blocked/answer {pane, n}`: qsrv đọc lại màn hình rồi gõ đúng MỘT chữ số (Claude Code
     * nhận số là chọn, không cần Enter). Prompt đã đổi → 409 [Act.Conflict], không gõ gì.
     */
    fun blockedAnswer(pane: String, n: Int): Act = send(
        "/blocked/answer",
        JSONObject().apply {
            put("pane", pane)
            put("n", n)
        },
    )

    /** Form chọn nhiều (23/9): `{pane, ns}` — qsrv tích đúng các ô rồi Tab + gửi. */
    fun blockedAnswerMulti(pane: String, ns: List<Int>): Act = send(
        "/blocked/answer",
        JSONObject().apply {
            put("pane", pane)
            put("ns", JSONArray(ns))
        },
    )

    /** `GET /launch/recent` (23/9): thư mục gợi ý cho tấm NEW SESSION. null = hỏng. */
    fun launchRecent(): List<LaunchDir>? = try {
        val (code, body) = request("/launch/recent", null)
        if (code != HttpURLConnection.HTTP_OK) null else {
            val arr = JSONObject(body).optJSONArray("dirs")
            val out = ArrayList<LaunchDir>()
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val path = o.optString("path"); if (path.isBlank()) continue
                out += LaunchDir(path = path, short = o.optString("short").ifBlank { path }, agent = o.optString("agent"), name = o.optString("name"))
            }
            out
        }
    } catch (e: Exception) { null }

    sealed interface ModelsFetch {
        data class Ok(
            val agent: String,
            val current: AgentModelRef?,
            val models: List<AgentModel>,
        ) : ModelsFetch
        data class Failed(val message: String, val needsAuth: Boolean = false) : ModelsFetch
    }

    /** `GET /models?pane=` (đang chat) hoặc `?agent=&cwd=` (NEW SESSION). */
    fun models(pane: String? = null, agent: String? = null, cwd: String? = null): ModelsFetch {
        val q = StringBuilder("/models?")
        if (!pane.isNullOrBlank()) {
            q.append("pane=").append(URLEncoder.encode(pane, "UTF-8"))
        } else {
            q.append("agent=").append(URLEncoder.encode(agent.orEmpty(), "UTF-8"))
            if (!cwd.isNullOrBlank()) q.append("&cwd=").append(URLEncoder.encode(cwd, "UTF-8"))
        }
        return try {
            val (code, body) = request(q.toString(), null, readTimeout = 15_000)
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val o = JSONObject(body)
                    val cur = o.optJSONObject("current")?.let { m ->
                        val id = m.jstr("id")
                        if (id.isBlank()) null else AgentModelRef(
                            providerID = m.jstr("providerID"),
                            id = id,
                            variant = m.jstr("variant").takeIf { it.isNotBlank() },
                            label = m.jstr("label"),
                        )
                    }
                    val out = ArrayList<AgentModel>()
                    o.optJSONArray("models")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val m = arr.optJSONObject(i) ?: continue
                            val mid = m.jstr("id")
                            if (mid.isBlank()) continue
                            val vs = ArrayList<String>()
                            m.optJSONArray("variants")?.let { va ->
                                for (j in 0 until va.length()) vs += va.optString(j)
                            }
                            out += AgentModel(m.jstr("providerID"), mid, m.jstr("name").ifBlank { mid }, vs)
                        }
                    }
                    ModelsFetch.Ok(o.jstr("agent").ifBlank { agent.orEmpty() }, cur, out)
                }
                HttpURLConnection.HTTP_UNAUTHORIZED ->
                    ModelsFetch.Failed("The token is invalid or has changed", needsAuth = true)
                HttpURLConnection.HTTP_FORBIDDEN ->
                    ModelsFetch.Failed("Access denied — the request did not come through the tailnet", needsAuth = true)
                else -> ModelsFetch.Failed(
                    runCatching { JSONObject(body).jstr("error") }.getOrNull()?.takeIf { it.isNotBlank() }
                        ?: "Could not load models ($code)",
                )
            }
        } catch (e: SocketTimeoutException) {
            ModelsFetch.Failed("Model list timed out — check Tailscale")
        } catch (e: UnknownHostException) {
            ModelsFetch.Failed("Host not found — check Tailscale VPN/DNS")
        } catch (e: IOException) {
            ModelsFetch.Failed(offlineMessage(e))
        } catch (e: Exception) {
            ModelsFetch.Failed("Could not load models (${e.javaClass.simpleName})")
        }
    }

    /** `POST /model` — đổi model của pane đang chat (opencode: API; agy: `/model <slug>`). */
    fun switchModel(pane: String, providerID: String, id: String, variant: String?): Act = send(
        "/model",
        JSONObject().apply {
            put("pane", pane)
            if (providerID.isNotBlank()) put("providerID", providerID)
            put("id", id)
            if (!variant.isNullOrBlank()) put("variant", variant)
        },
    )

    sealed interface SessionsFetch {
        data class Ok(val sessions: List<AgentSession>, val errors: Map<String, String> = emptyMap()) : SessionsFetch
        data class Failed(val message: String, val needsAuth: Boolean = false) : SessionsFetch
    }

    /** `GET /sessions` — lịch sử opencode + agy, mới nhất trước; session đang mở có `pane`. */
    fun sessions(limit: Int = 80): SessionsFetch = try {
        val (code, body) = request("/sessions?limit=$limit", null, readTimeout = 15_000)
        when (code) {
            HttpURLConnection.HTTP_OK -> {
                val o = JSONObject(body)
                val out = ArrayList<AgentSession>()
                o.optJSONArray("sessions")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        val id = s.jstr("id")
                        val ag = s.jstr("agent")
                        if (id.isBlank() || ag.isBlank()) continue
                        out += AgentSession(
                            agent = ag,
                            id = id,
                            title = s.jstr("title").ifBlank { "Untitled" },
                            cwd = s.jstr("cwd"),
                            updated = s.optLong("updated", 0L),
                            pane = s.jstr("pane").takeIf { it.isNotBlank() },
                            live = s.optBoolean("live", false),
                        )
                    }
                }
                val errs = LinkedHashMap<String, String>()
                o.optJSONObject("errors")?.let { e ->
                    val it = e.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        val v = e.jstr(k)
                        if (v.isNotBlank()) errs[k] = v
                    }
                }
                SessionsFetch.Ok(out, errs)
            }
            HttpURLConnection.HTTP_UNAUTHORIZED ->
                SessionsFetch.Failed("The token is invalid or has changed", needsAuth = true)
            HttpURLConnection.HTTP_FORBIDDEN ->
                SessionsFetch.Failed("Access denied — the request did not come through the tailnet", needsAuth = true)
            else -> SessionsFetch.Failed(
                runCatching { JSONObject(body).jstr("error") }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: "Could not load sessions ($code)",
            )
        }
    } catch (e: SocketTimeoutException) {
        SessionsFetch.Failed("Session list timed out — check Tailscale")
    } catch (e: UnknownHostException) {
        SessionsFetch.Failed("Host not found — check Tailscale VPN/DNS")
    } catch (e: IOException) {
        SessionsFetch.Failed(offlineMessage(e))
    } catch (e: Exception) {
        SessionsFetch.Failed("Could not load sessions (${e.javaClass.simpleName})")
    }

    sealed interface LaunchResult {
        data class Ok(
            val pane: String,
            val name: String,
            val reused: Boolean,
            val agent: String,
            val sessionId: String,
        ) : LaunchResult
        data class Conflict(val message: String) : LaunchResult
        data class Failed(val message: String, val needsAuth: Boolean = false) : LaunchResult
    }

    /** `POST /launch`: mở phiên mới (opencode/agy/claude/codex/dsh) hoặc resume session cũ. */
    fun launch(request: LaunchRequest): LaunchResult {
        val payload = JSONObject().apply {
            put("agent", request.agent)
            put("cwd", request.cwd)
            put("prompt", request.prompt)
            if (!request.sessionId.isNullOrBlank()) put("session_id", request.sessionId)
            request.model?.let { m ->
                put("model", JSONObject().apply {
                    if (m.providerID.isNotBlank()) put("providerID", m.providerID)
                    put("id", m.id)
                    if (!m.variant.isNullOrBlank()) put("variant", m.variant)
                })
            }
        }
        return try {
            val (code, body) = request(
                "/launch",
                payload.toString().toByteArray(Charsets.UTF_8),
                readTimeout = 15_000,
            )
            val o = runCatching { JSONObject(body) }.getOrNull()
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val pane = o?.jstr("pane").orEmpty()
                    if (pane.isBlank()) LaunchResult.Failed("qsrv did not return a pane")
                    else LaunchResult.Ok(
                        pane = pane,
                        name = o?.jstr("name").orEmpty(),
                        reused = o?.optBoolean("reused", false) == true,
                        agent = o?.jstr("agent").orEmpty().ifBlank { request.agent },
                        sessionId = o?.jstr("session_id").orEmpty(),
                    )
                }
                HttpURLConnection.HTTP_CONFLICT ->
                    LaunchResult.Conflict(o?.jstr("error").orEmpty().ifBlank { "Launch conflict" })
                HttpURLConnection.HTTP_UNAUTHORIZED ->
                    LaunchResult.Failed("The token is invalid or has changed", needsAuth = true)
                HttpURLConnection.HTTP_FORBIDDEN ->
                    LaunchResult.Failed("Access denied — the request did not come through the tailnet", needsAuth = true)
                else -> LaunchResult.Failed(
                    o?.jstr("error").orEmpty().ifBlank { "qsrv launch failed ($code)" },
                )
            }
        } catch (e: SocketTimeoutException) {
            LaunchResult.Failed("Launch timed out — check Tailscale")
        } catch (e: UnknownHostException) {
            LaunchResult.Failed("Host not found — check Tailscale VPN/DNS")
        } catch (e: IOException) {
            LaunchResult.Failed(offlineMessage(e))
        } catch (e: Exception) {
            LaunchResult.Failed("Could not launch (${e.javaClass.simpleName})")
        }
    }

    sealed interface FocusFetch {
        /** Pane herdr đang được nhìn: tên agent + thư mục làm việc (null nếu herdr không biết). */
        data class Ok(val name: String, val cwd: String?) : FocusFetch
        /** Không pane nào focus, hoặc qsrv cũ chưa có route (404). */
        data object None : FocusFetch
        data class Failed(val message: String) : FocusFetch
    }

    /**
     * `/focus` — pane herdr đang được nhìn (15/9): tab Files mở thẳng vào thư mục của phiên
     * đang chat thay vì home. Đọc từ cache agent 3 s của qsrv, không fork gì thêm.
     */
    fun focus(): FocusFetch = try {
        val (code, body) = request("/focus", null)
        when (code) {
            HttpURLConnection.HTTP_OK -> {
                val f = JSONObject(body).optJSONObject("focus")
                if (f == null) FocusFetch.None
                else FocusFetch.Ok(f.optString("name"), f.optString("cwd").takeIf { it.isNotBlank() })
            }
            HttpURLConnection.HTTP_NOT_FOUND -> FocusFetch.None
            else -> FocusFetch.Failed("qsrv /focus $code")
        }
    } catch (e: Exception) {
        FocusFetch.Failed(e.javaClass.simpleName)
    }

    /**
     * [waitSec] > 0 (và có [sinceRev]) = LONG-POLL: server giữ request tới khi rev đổi hoặc
     * hết [waitSec] rồi mới trả (200 mới / 304 không đổi). Tab Queue mở từng bắn 30 request
     * mỗi phút dù 304 — radio thức liên tục (pin, 7/9); giờ lúc rảnh ~2 request/phút mà
     * thay đổi hiện NGAY. Read-timeout nới theo wait để không tự cắt ngang.
     */
    fun fetch(
        sinceRev: String?,
        waitSec: Int = 0,
        onConnection: ((HttpURLConnection?) -> Unit)? = null,
    ): Fetch {
        val wait = if (sinceRev.isNullOrEmpty()) 0 else waitSec.coerceIn(0, 25)
        val q = if (sinceRev.isNullOrEmpty()) "" else
            "&since=" + URLEncoder.encode(sinceRev, "UTF-8") + (if (wait > 0) "&wait=$wait" else "")
        return try {
            val (code, body) = request("/state?view=app$q", null, readTimeoutMs + wait * 1000, onConnection)
            when {
                code == HttpURLConnection.HTTP_NOT_MODIFIED -> Fetch.Unchanged
                code == HttpURLConnection.HTTP_OK -> {
                    val state = QueueState.parse(body)
                    if (state.rev.isBlank()) {
                        Fetch.Failed(
                            "This URL does not point to qsrv — use the base URL ending in /q",
                            needsAuth = false,
                        )
                    } else {
                        Fetch.Fresh(state)
                    }
                }
                code == HttpURLConnection.HTTP_UNAUTHORIZED ->
                    Fetch.Failed("The token is invalid or has changed", needsAuth = true)
                code == HttpURLConnection.HTTP_FORBIDDEN ->
                    Fetch.Failed("qsrv access denied (403) — open Tailscale and verify the account", needsAuth = true)
                code == HttpURLConnection.HTTP_NOT_FOUND ->
                    Fetch.Failed("QSRV was not found (404) — the URL must end in /q")
                else -> Fetch.Failed("qsrv server error ($code)")
            }
        } catch (e: SocketTimeoutException) {
            Fetch.Failed("qsrv timed out — check Tailscale")
        } catch (e: UnknownHostException) {
            Fetch.Failed("qsrv host not found — check Tailscale VPN/DNS")
        } catch (e: SSLException) {
            Fetch.Failed("Could not establish HTTPS to qsrv (${e.javaClass.simpleName})")
        } catch (e: IOException) {
            Fetch.Failed(offlineMessage(e))
        } catch (e: Exception) {
            Fetch.Failed(
                "Could not read qsrv data (${e.javaClass.simpleName}: ${e.localizedMessage ?: "unknown error"})",
            )
        }
    }

    /**
     * Trang thai may. Cung duong, cung auth voi hang doi — tab Queue chay duoc
     * thi tab nay cung chay duoc.
     */
    fun machine(quota: String? = null): MachineFetch = try {
        // quota=1 chi gui khi nguoi dung dang XEM trang USAGE: server se lam moi
        // cache quota (ton mot tien trinh claude ~5s/380MB), con binh thuong thi
        // chi doc cache co san. User chot 3/9: dung ton tai nguyen khi khong ai nhin.
        // null = chi doc cache · "1" = lam moi neu qua han · "force" = lam moi ngay
        val (code, body) = request(if (quota == null) "/machine" else "/machine?quota=$quota", null)
        when (code) {
            HttpURLConnection.HTTP_OK -> MachineFetch.Ok(parseMachineSnapshot(body))
            HttpURLConnection.HTTP_NOT_FOUND ->
                MachineFetch.Failed("This qsrv has no /machine yet — update qsrv on the host")
            HttpURLConnection.HTTP_UNAUTHORIZED ->
                MachineFetch.Failed("The token is invalid or has changed", needsAuth = true)
            HttpURLConnection.HTTP_FORBIDDEN ->
                MachineFetch.Failed("Access denied (403) — open Tailscale and verify the account", needsAuth = true)
            else -> MachineFetch.Failed("Machine server error ($code)")
        }
    } catch (e: SocketTimeoutException) {
        MachineFetch.Failed("Machine read timed out — check Tailscale")
    } catch (e: UnknownHostException) {
        MachineFetch.Failed("Host not found — check Tailscale VPN/DNS")
    } catch (e: IOException) {
        MachineFetch.Failed(offlineMessage(e))
    } catch (e: Exception) {
        MachineFetch.Failed("Could not read machine state (${e.javaClass.simpleName})")
    }

    /**
     * `GET /files/search` (25/9) cho tab FILES: tìm trong chỉ mục tên file phía
     * server (đúng vùng dufs portal, bỏ dấu tiếng Việt, TTL 5 phút). [query] nhiều
     * từ thì từ nào cũng phải khớp trong đường dẫn; server xếp: khớp ở TÊN trước,
     * rồi mới sửa gần đây. Chặn luồng — gọi từ Dispatchers.IO.
     */
    fun filesSearch(query: String, limit: Int = 80, scope: String = ""): FilesSearch {
        val q = StringBuilder("/files/search?q=").append(URLEncoder.encode(query, "UTF-8"))
            .append("&limit=").append(limit)
        if (scope.isNotBlank()) {
            q.append("&scope=").append(URLEncoder.encode(scope.trim('/'), "UTF-8"))
        }
        return try {
            val (code, body) = request(q.toString(), null)
            when (code) {
                HttpURLConnection.HTTP_OK -> FilesSearch.Ok(FileSearchResult.parse(body))
                HttpURLConnection.HTTP_NOT_FOUND -> FilesSearch.Failed(
                    "This qsrv has no /files/search yet — update qsrv on the host",
                )
                HttpURLConnection.HTTP_UNAUTHORIZED ->
                    FilesSearch.Failed("The token is invalid or has changed", needsAuth = true)
                HttpURLConnection.HTTP_FORBIDDEN ->
                    FilesSearch.Failed("Access denied (403) — open Tailscale and verify the account", needsAuth = true)
                else -> FilesSearch.Failed("Search server error ($code)")
            }
        } catch (e: SocketTimeoutException) {
            FilesSearch.Failed("Search timed out — check Tailscale")
        } catch (e: UnknownHostException) {
            FilesSearch.Failed("Host not found — check Tailscale VPN/DNS")
        } catch (e: IOException) {
            FilesSearch.Failed(offlineMessage(e))
        } catch (e: Exception) {
            FilesSearch.Failed("Could not search (${e.javaClass.simpleName})")
        }
    }

    /**
     * `POST /agy/switch`: đổi tài khoản Antigravity sang [target]. [reloadSessions] mặc định TẮT:
     * bật là server gõ `/exit` + `agy --conversation` vào mọi pane agy "xong" không được nhìn —
     * quá mạnh tay để làm ngầm từ một nút trên điện thoại.
     */
    fun switchAgyAccount(target: String, reloadSessions: Boolean = false): SwitchAccountResult {
        val payload = JSONObject().apply {
            put("target", target)
            put("reload_sessions", reloadSessions)
        }
        return try {
            val (code, body) = request("/agy/switch", payload.toString().toByteArray(Charsets.UTF_8), readTimeout = 15000)
            val o = runCatching { JSONObject(body) }.getOrNull()
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    if (o != null && !o.optBoolean("ok", true)) {
                        val err = o.optString("error").takeIf { it.isNotBlank() } ?: "Switch failed"
                        SwitchAccountResult.Failed(err)
                    } else {
                        SwitchAccountResult.Ok(o?.optString("acc").orEmpty().ifBlank { target })
                    }
                }
                HttpURLConnection.HTTP_UNAUTHORIZED ->
                    SwitchAccountResult.Failed("The token is invalid or has changed", needsAuth = true)
                HttpURLConnection.HTTP_FORBIDDEN ->
                    SwitchAccountResult.Failed("Access denied (403)", needsAuth = true)
                else -> {
                    val err = o?.optString("error")?.takeIf { it.isNotBlank() } ?: "Switch failed ($code)"
                    SwitchAccountResult.Failed(err)
                }
            }
        } catch (e: SocketTimeoutException) {
            SwitchAccountResult.Failed("Switch request timed out")
        } catch (e: UnknownHostException) {
            SwitchAccountResult.Failed("Host not found — check Tailscale VPN/DNS")
        } catch (e: IOException) {
            SwitchAccountResult.Failed(offlineMessage(e))
        } catch (e: Exception) {
            SwitchAccountResult.Failed("Could not switch account (${e.javaClass.simpleName})")
        }
    }

    private fun send(path: String, payload: JSONObject): Act = try {
        val (code, body) = request(path, payload.toString().toByteArray(Charsets.UTF_8))
        val o = runCatching { JSONObject(body) }.getOrNull()
        when (code) {
            HttpURLConnection.HTTP_OK -> Act.Ok(rev = o?.optString("rev").orEmpty())
            HttpURLConnection.HTTP_CONFLICT -> Act.Conflict(o?.optString("rev").orEmpty())
            HttpURLConnection.HTTP_UNAUTHORIZED ->
                Act.Failed("The token is invalid or has changed", needsAuth = true)
            HttpURLConnection.HTTP_FORBIDDEN ->
                Act.Failed("Access denied — the request did not come through the tailnet", needsAuth = true)
            // qsrv kèm `error` đọc được (vd "prompt hien tai khong co lua chon 5") — hơn mã số trần.
            else -> Act.Failed(o?.optString("error")?.takeIf { it.isNotBlank() } ?: "qsrv command failed ($code)")
        }
    } catch (e: IOException) {
        Act.Failed(offlineMessage(e))
    } catch (e: Exception) {
        Act.Failed("Could not send the command")
    }

    private fun request(
        path: String,
        body: ByteArray?,
        readTimeout: Int = readTimeoutMs,
        onConnection: ((HttpURLConnection?) -> Unit)? = null,
    ): Pair<Int, String> {
        val configuredToken = token.takeUnless { omitConfiguredToken || it.isBlank() }
        val first = requestOnce(path, body, configuredToken, readTimeout, onConnection)
        if (first.first != HttpURLConnection.HTTP_UNAUTHORIZED || configuredToken == null) {
            return first
        }

        // A 401 is produced before qsrv mutates state, so retrying POST here
        // cannot duplicate an add/action. Custom servers that require a token
        // simply return 401 again and retain the original auth failure.
        val withoutToken = requestOnce(path, body, null, readTimeout, onConnection)
        if (withoutToken.first in 200..299 ||
            withoutToken.first == HttpURLConnection.HTTP_NOT_MODIFIED
        ) {
            omitConfiguredToken = true
            recoveredWithoutToken = true
        }
        return withoutToken
    }

    private fun requestOnce(
        path: String,
        body: ByteArray?,
        bearerToken: String?,
        readTimeout: Int = readTimeoutMs,
        onConnection: ((HttpURLConnection?) -> Unit)? = null,
    ): Pair<Int, String> {
        val endpoint = normalizeQueueBaseUrl(baseUrl)
        val conn = TailnetHttp.open(URL(endpoint + path)).apply {
            connectTimeout = connectTimeoutMs
            this.readTimeout = readTimeout
            instanceFollowRedirects = true
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(body.size)
            }
        }
        onConnection?.invoke(conn)
        return try {
            if (body != null) conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            // 4xx/5xx: inputStream ném FileNotFoundException, thân lỗi ở errorStream.
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            code to text
        } finally {
            onConnection?.invoke(null)
            // KHONG conn.disconnect(): no dong han socket, giet keep-alive pool
            // → moi lan poll 2s la mot cu bat tay TCP/TLS moi, ton pin radio.
            // Doc het + dong stream (use{} o tren) la du de tra connection ve pool.
            runCatching { conn.errorStream?.close() }
        }
    }

    private fun offlineMessage(e: IOException): String {
        val why = e.message.orEmpty()
        return when {
            why.contains("ECONNREFUSED", true) || why.contains("refused", true) ->
                "QSRV is not running on the host"
            why.contains("timed out", true) || why.contains("timeout", true) ->
                "The host did not respond — check Tailscale"
            else -> "Could not connect to qsrv (${e.javaClass.simpleName}: ${why.ifBlank { "unknown error" }})"
        }
    }
}


private fun JSONObject.jstr(key: String): String = if (isNull(key)) "" else optString(key, "")
