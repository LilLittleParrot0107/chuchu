package com.jossephus.chuchu.service.acp

import com.jossephus.chuchu.data.network.normalizeQueueBaseUrl
import com.jossephus.chuchu.service.hostwire.HostPortListener
import com.jossephus.chuchu.service.hostwire.VerifyResult
import com.jossephus.chuchu.service.hostwire.VerifyTarget
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

class HttpAcpException(
    val code: Int,
    override val message: String,
) : IOException("HTTP $code: $message")

/**
 * HTTP helpers against the `qsrv` ACP/Ports/Verify/Thumb endpoints over [TailnetHttp].
 * Follows `QueueClient.kt` URL normalization and Bearer-token auth convention: sends the
 * configured token if non-blank, and retries once without it on HTTP 401 so Tailscale
 * identity auth works seamlessly even when a stale token is stored on the device.
 */
object HttpAcpApi {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private const val DEFAULT_CONNECT_TIMEOUT_MS = 5_000L
    private const val DEFAULT_READ_TIMEOUT_MS = 20_000L
    private const val LONG_READ_TIMEOUT_MS = 65_000L
    private const val MAX_VERIFY_BATCH = 200
    private val noTokenRecovered = ConcurrentHashMap.newKeySet<String>()

    private fun httpClient(readTimeoutMs: Long = DEFAULT_READ_TIMEOUT_MS): OkHttpClient =
        TailnetHttp.client().newBuilder()
            .connectTimeout(DEFAULT_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .build()

    internal fun authCacheKey(endpoint: String, token: String): String = "$endpoint|$token"

    internal fun effectiveToken(endpoint: String, token: String): String? {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return null
        return if (noTokenRecovered.contains(authCacheKey(endpoint, trimmed))) null else trimmed
    }

    internal fun markNoTokenRecovered(endpoint: String, token: String) {
        val trimmed = token.trim()
        if (trimmed.isNotEmpty()) {
            noTokenRecovered.add(authCacheKey(endpoint, trimmed))
        }
    }

    internal fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun executeJson(
        baseUrl: String,
        token: String,
        path: String,
        body: JSONObject? = null,
        readTimeoutMs: Long = DEFAULT_READ_TIMEOUT_MS,
    ): JSONObject {
        val endpoint = normalizeQueueBaseUrl(baseUrl)
        val url = "$endpoint$path"
        val reqBody = body?.toString()?.toRequestBody(JSON_MEDIA_TYPE)
        val firstToken = effectiveToken(endpoint, token)

        var resp = executeOnce(url, reqBody, firstToken, readTimeoutMs)
        if (resp.first == 401 && firstToken != null) {
            val retry = executeOnce(url, reqBody, null, readTimeoutMs)
            if (retry.first in 200..299) {
                markNoTokenRecovered(endpoint, token)
            }
            resp = retry
        } else if (resp.first == 401 && firstToken == null && token.trim().isNotEmpty()) {
            noTokenRecovered.remove(authCacheKey(endpoint, token.trim()))
            resp = executeOnce(url, reqBody, token.trim(), readTimeoutMs)
        }

        val (code, text) = resp
        val json = runCatching { if (text.isBlank()) JSONObject() else JSONObject(text) }.getOrNull()
        if (code !in 200..299) {
            val errMsg = json?.optNullableString("error")
                ?: json?.optNullableString("message")
                ?: text.take(240).ifBlank { "HTTP $code" }
            throw HttpAcpException(code, errMsg)
        }
        val parsed = json ?: JSONObject()
        if (parsed.has("ok") && !parsed.optBoolean("ok", true)) {
            val errMsg = parsed.optNullableString("error")
                ?: parsed.optNullableString("message")
                ?: "Request failed"
            throw HttpAcpException(code, errMsg)
        }
        return parsed
    }

    private fun executeOnce(
        url: String,
        body: okhttp3.RequestBody?,
        bearerToken: String?,
        readTimeoutMs: Long,
    ): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
        if (!bearerToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $bearerToken")
        }
        if (body != null) {
            builder.post(body)
        } else {
            builder.get()
        }
        httpClient(readTimeoutMs).newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            return response.code to text
        }
    }

    fun probeRoutes(baseUrl: String, token: String): List<String> {
        val resp = executeJson(baseUrl, token, "/acp/probe")
        val out = LinkedHashSet<String>()
        val arr = resp.optJSONArray("routes") ?: resp.optJSONArray("agents")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                when (val entry = arr.opt(i)) {
                    is String -> if (entry.isNotBlank()) out.add(entry)
                    is JSONObject -> {
                        val id = entry.optCleanString("id").ifBlank { entry.optCleanString("agent") }
                        val avail = entry.optBoolean("available", entry.optBoolean("installed", entry.optBoolean("ok", true)))
                        if (id.isNotBlank() && avail) out.add(id)
                    }
                }
            }
        }
        return out.toList()
    }

    fun listSessions(baseUrl: String, token: String): List<KeeperSummary> {
        val resp = executeJson(baseUrl, token, "/acp/sessions")
        val arr = resp.optJSONArray("sessions") ?: return emptyList()
        return parseKeepers(arr)
    }

    fun listHistory(
        baseUrl: String,
        token: String,
        agentId: String,
        cwd: String? = null,
    ): List<AcpPastSession> {
        val q = StringBuilder("/acp/history?agent=").append(enc(agentId))
        if (!cwd.isNullOrBlank()) {
            q.append("&cwd=").append(enc(cwd))
        }
        val resp = executeJson(baseUrl, token, q.toString())
        return parsePastSessions(resp)
    }

    fun startSession(
        baseUrl: String,
        token: String,
        agentId: String,
        cwd: String,
        sessionId: String? = null,
    ): KeeperSummary {
        val payload = JSONObject()
            .put("agent", agentId)
            .put("cwd", cwd)
        if (!sessionId.isNullOrBlank()) {
            payload.put("session_id", sessionId)
        }
        val resp = executeJson(baseUrl, token, "/acp/start", payload, readTimeoutMs = LONG_READ_TIMEOUT_MS)
        val sessionObj = resp.optJSONObject("session") ?: resp
        return parseKeeper(sessionObj)
    }

    fun killSession(baseUrl: String, token: String, keeperId: String) {
        executeJson(baseUrl, token, "/acp/kill", JSONObject().put("id", keeperId))
    }

    fun postPrompt(
        baseUrl: String,
        token: String,
        keeperId: String,
        text: String,
        images: List<AcpImageAttachment> = emptyList(),
        echoId: String? = null,
    ): JSONObject {
        val payload = JSONObject()
            .put("id", keeperId)
            .put("text", text)
        if (!echoId.isNullOrBlank()) {
            payload.put("echo_id", echoId)
        }
        if (images.isNotEmpty()) {
            val arr = JSONArray()
            for (img in images) {
                arr.put(
                    JSONObject()
                        .put("mimeType", img.mimeType)
                        .put("data", img.base64Data),
                )
            }
            payload.put("images", arr)
        }
        return executeJson(baseUrl, token, "/acp/prompt", payload)
    }

    fun postCancel(baseUrl: String, token: String, keeperId: String) {
        executeJson(baseUrl, token, "/acp/cancel", JSONObject().put("id", keeperId))
    }

    fun postConfig(
        baseUrl: String,
        token: String,
        keeperId: String,
        configId: String,
        value: Any,
    ): JSONObject {
        val payload = JSONObject()
            .put("id", keeperId)
            .put("configId", configId)
            .put("value", value)
        return executeJson(baseUrl, token, "/acp/config", payload)
    }

    fun postMode(
        baseUrl: String,
        token: String,
        keeperId: String,
        modeId: String,
    ): JSONObject {
        val payload = JSONObject()
            .put("id", keeperId)
            .put("modeId", modeId)
        return executeJson(baseUrl, token, "/acp/mode", payload)
    }

    fun postFork(
        baseUrl: String,
        token: String,
        keeperId: String,
        cwd: String? = null,
    ): String {
        val payload = JSONObject().put("id", keeperId)
        if (!cwd.isNullOrBlank()) payload.put("cwd", cwd)
        val resp = executeJson(baseUrl, token, "/acp/fork", payload, readTimeoutMs = LONG_READ_TIMEOUT_MS)
        val newSid = resp.optCleanString("sessionId")
        if (newSid.isBlank()) throw IOException("ACP fork returned empty sessionId")
        return newSid
    }

    fun postPermission(
        baseUrl: String,
        token: String,
        keeperId: String,
        rpcId: Any,
        optionId: String?,
    ) {
        val payload = JSONObject()
            .put("id", keeperId)
            .put("rpcId", rpcId)
            .put("optionId", optionId ?: JSONObject.NULL)
        executeJson(baseUrl, token, "/acp/permission", payload)
    }

    fun postElicitation(
        baseUrl: String,
        token: String,
        keeperId: String,
        rpcId: Any,
        action: String,
        content: JSONObject? = null,
    ) {
        val payload = JSONObject()
            .put("id", keeperId)
            .put("rpcId", rpcId)
            .put("action", action)
        if (content != null) payload.put("content", content)
        executeJson(baseUrl, token, "/acp/elicitation", payload)
    }

    fun listPorts(baseUrl: String, token: String): List<HostPortListener> {
        val resp = executeJson(baseUrl, token, "/ports")
        val arr = resp.optJSONArray("listeners") ?: return emptyList()
        val out = ArrayList<HostPortListener>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            out.add(
                HostPortListener(
                    family = obj.optInt("family", 0),
                    addr = obj.optString("addr", obj.optString("address", "")),
                    port = obj.optInt("port", 0),
                    pid = obj.optInt("pid", 0),
                    process = obj.optString("process", obj.optString("comm", "")),
                    user = obj.optString("user", ""),
                ),
            )
        }
        return out
    }

    fun probePort(baseUrl: String, token: String, port: Int): Boolean {
        val resp = executeJson(baseUrl, token, "/ports/probe?port=$port")
        for (key in listOf("open", "listening", "reachable")) {
            if (resp.has(key) && !resp.isNull(key)) {
                return resp.optBoolean(key, false)
            }
        }
        return false
    }

    fun verify(baseUrl: String, token: String, targets: List<VerifyTarget>): Map<String, VerifyResult> {
        if (targets.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, VerifyResult>(targets.size)
        for (batch in targets.chunked(MAX_VERIFY_BATCH)) {
            val items = JSONArray()
            for (target in batch) {
                val item = JSONObject().put("id", target.id)
                when (target) {
                    is VerifyTarget.Path -> item.put("path", target.path)
                    is VerifyTarget.Port -> item.put("port", target.port)
                }
                items.put(item)
            }
            val resp = executeJson(baseUrl, token, "/verify", JSONObject().put("items", items))
            val results = resp.optJSONArray("results") ?: continue
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").takeIf { it.isNotEmpty() } ?: continue
                out[id] = VerifyResult(
                    id = id,
                    exists = if (obj.has("exists") && !obj.isNull("exists")) obj.optBoolean("exists") else null,
                    kind = if (obj.has("kind") && !obj.isNull("kind")) obj.optString("kind").takeIf { it.isNotEmpty() } else null,
                    size = if (obj.has("size") && !obj.isNull("size")) obj.optLong("size") else null,
                    mtimeMs = when {
                        obj.has("mtime_ms") && !obj.isNull("mtime_ms") -> obj.optLong("mtime_ms")
                        obj.has("mtimeMs") && !obj.isNull("mtimeMs") -> obj.optLong("mtimeMs")
                        else -> null
                    },
                    listening = if (obj.has("listening") && !obj.isNull("listening")) obj.optBoolean("listening") else null,
                    pid = if (obj.has("pid") && !obj.isNull("pid")) obj.optInt("pid") else null,
                    process = when {
                        obj.has("process") && !obj.isNull("process") -> obj.optString("process").takeIf { it.isNotEmpty() }
                        obj.has("comm") && !obj.isNull("comm") -> obj.optString("comm").takeIf { it.isNotEmpty() }
                        else -> null
                    },
                )
            }
        }
        return out
    }

    fun fetchThumb(
        baseUrl: String,
        token: String,
        path: String,
        maxPx: Int = 256,
        quality: Int = 70,
    ): ByteArray? {
        val endpoint = normalizeQueueBaseUrl(baseUrl)
        val clampedPx = maxPx.coerceIn(32, 1024)
        val clampedQ = quality.coerceIn(30, 90)
        val url = "$endpoint/files/thumb?path=${enc(path)}&max_px=$clampedPx&quality=$clampedQ"
        val firstToken = effectiveToken(endpoint, token)

        var resp = executeBytesOnce(url, firstToken)
        if (resp.first == 401 && firstToken != null) {
            val retry = executeBytesOnce(url, null)
            if (retry.first in 200..299 || retry.first == 404 || retry.first == 400) {
                markNoTokenRecovered(endpoint, token)
            }
            resp = retry
        }

        val (code, bytes) = resp
        return when {
            code in 200..299 && bytes.isNotEmpty() -> bytes
            code == 404 || code == 400 -> null
            else -> null
        }
    }

    private fun executeBytesOnce(url: String, bearerToken: String?): Pair<Int, ByteArray> {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "image/jpeg")
        if (!bearerToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $bearerToken")
        }
        httpClient().newCall(builder.build()).execute().use { response ->
            val bytes = if (response.code in 200..299) response.body?.bytes() ?: ByteArray(0) else ByteArray(0)
            return response.code to bytes
        }
    }
}

/**
 * [AcpSessionHandle] backed by `qsrv` HTTP POST actions and a delta-resuming SSE event stream
 * (`GET /acp/events?id=<id>&since_seq=<seq>`).
 *
 * On transient drops or EOF, reconnects automatically from `lastSeq` with short exponential
 * backoff (`500ms -> 1s -> 2s -> 4s`) without clearing transcript items or reloading history.
 * Closes permanently only on HTTP 404 (or unrecoverable auth error) or explicit [close].
 */
class HttpAcpClient(
    private val baseUrl: String,
    private val token: String,
    override val keeperId: String,
    initialState: AcpSessionState = AcpSessionState(),
    initialCapabilities: JSONObject = JSONObject(),
    private val onSummary: ((KeeperSummary) -> Unit)? = null,
    private val onClosed: ((Throwable) -> Unit)? = null,
) : AcpSessionHandle {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)
    private val finalized = AtomicBoolean(false)
    private val activeCall = AtomicReference<Call?>(null)

    private val stateLock = Any()
    private val liveAccumulator = AcpTranscriptAccumulator(initialState)
    private var flushJob: Job? = null
    private var lastSeq: Long = 0L
    private var lastReplayEpoch: Long = Long.MIN_VALUE

    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<AcpSessionState> = _state.asStateFlow()

    private val _closedCause = MutableStateFlow<Throwable?>(null)
    override val closedCause: StateFlow<Throwable?> = _closedCause.asStateFlow()

    @Volatile
    private var capabilities: JSONObject = initialCapabilities

    override val isClosed: Boolean
        get() = closed.get()

    override val supportsFork: Boolean
        get() = capabilities.optJSONObject("sessionCapabilities").hasTruthyCapability("fork") ||
            capabilities.optJSONObject("session_capabilities").hasTruthyCapability("fork")

    private val sseClient: OkHttpClient by lazy {
        TailnetHttp.client().newBuilder()
            .connectTimeout(10_000L, TimeUnit.MILLISECONDS)
            .readTimeout(SSE_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val readerJob: Job = scope.launch { runSseLoop() }

    private fun publishStateNowLocked() {
        flushJob?.cancel()
        flushJob = null
        _state.value = liveAccumulator.snapshot()
    }

    private fun scheduleThrottledPublishLocked() {
        if (flushJob?.isActive == true) return
        flushJob = scope.launch {
            delay(STATE_EMIT_THROTTLE_MS)
            synchronized(stateLock) {
                flushJob = null
                if (!closed.get()) {
                    _state.value = liveAccumulator.snapshot()
                }
            }
        }
    }

    private suspend fun runSseLoop() {
        val endpoint = normalizeQueueBaseUrl(baseUrl)
        var attempt = 0
        var permanentFailure: Throwable? = null

        try {
            while (scope.isActive && !closed.get()) {
                val sinceSeq = synchronized(stateLock) { lastSeq }
                val url = "$endpoint/acp/events?id=${HttpAcpApi.enc(keeperId)}&since_seq=$sinceSeq"
                val firstToken = HttpAcpApi.effectiveToken(endpoint, token)

                var response: Response? = null
                try {
                    response = openSseOnce(url, firstToken)
                    if (response.code == 401 && firstToken != null) {
                        response.close()
                        val retry = openSseOnce(url, null)
                        if (retry.code in 200..299 || retry.code == 404) {
                            HttpAcpApi.markNoTokenRecovered(endpoint, token)
                        }
                        response = retry
                    }

                    when (response.code) {
                        200 -> {
                            attempt = 0
                            readSseStream(response)
                            if (synchronized(stateLock) { liveAccumulator.stopReason == "agent_exited" }) {
                                permanentFailure = IOException(
                                    synchronized(stateLock) { liveAccumulator.error ?: "Agent exited" },
                                )
                                break
                            }
                        }
                        404 -> {
                            permanentFailure = HttpAcpException(404, "ACP session not found")
                            break
                        }
                        401, 403 -> {
                            permanentFailure = HttpAcpException(response.code, "ACP stream unauthorized (${response.code})")
                            break
                        }
                        else -> {
                            // Transient server error; reconnect with backoff.
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Transient network drop or read timeout; reconnect cleanly from lastSeq.
                    if (closed.get()) break
                } finally {
                    activeCall.set(null)
                    runCatching { response?.close() }
                }

                if (closed.get() || !scope.isActive) break
                val backoffMs = RECONNECT_BACKOFF_MS[attempt.coerceIn(0, RECONNECT_BACKOFF_MS.lastIndex)]
                attempt++
                delay(backoffMs)
            }
        } catch (_: CancellationException) {
            // Closed explicitly or scope cancelled.
        } finally {
            closeInternal(permanentFailure ?: IOException("ACP SSE stream closed"))
        }
    }

    private fun openSseOnce(url: String, bearerToken: String?): Response {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
        if (!bearerToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $bearerToken")
        }
        val call = sseClient.newCall(builder.build())
        activeCall.set(call)
        if (closed.get()) {
            call.cancel()
            throw IOException("HttpAcpClient closed")
        }
        return try {
            call.execute()
        } catch (t: Throwable) {
            activeCall.compareAndSet(call, null)
            throw t
        }
    }

    private fun readSseStream(response: Response) {
        val body = response.body ?: return
        BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
            var eventName = ""
            var eventId: Long? = null
            val dataBuf = StringBuilder()

            while (!closed.get() && scope.isActive) {
                val line = reader.readLine() ?: break
                when {
                    line.isEmpty() -> {
                        if (dataBuf.isNotEmpty()) {
                            handleSseEvent(eventName, eventId, dataBuf.toString())
                        }
                        eventName = ""
                        eventId = null
                        dataBuf.setLength(0)
                    }
                    line.startsWith(":") -> Unit // Keepalive comment (e.g. `: hb`)
                    line.startsWith("id:") -> {
                        eventId = line.substring(3).trim().toLongOrNull()
                    }
                    line.startsWith("event:") -> {
                        eventName = line.substring(6).trim()
                    }
                    line.startsWith("data:") -> {
                        if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                        val payload = line.substring(5)
                        dataBuf.append(if (payload.startsWith(" ")) payload.substring(1) else payload)
                    }
                }
            }
            if (dataBuf.isNotEmpty() && !closed.get()) {
                handleSseEvent(eventName, eventId, dataBuf.toString())
            }
        }
    }

    private fun handleSseEvent(eventName: String, eventId: Long?, data: String) {
        val obj = runCatching { JSONObject(data) }.getOrNull() ?: return
        when (eventName) {
            "summary" -> {
                val isReconnect = obj.optBoolean("reconnect", false) ||
                    synchronized(stateLock) { lastSeq > 0L }
                val summary = applySummary(obj, flush = true, preserveTurnActive = isReconnect)
                if (summary != null) onSummary?.invoke(summary)
            }
            "acp", "" -> {
                val seq = obj.optLong("seq", eventId ?: -1L)
                synchronized(stateLock) {
                    if (seq > 0L) {
                        if (seq <= lastSeq) return
                        lastSeq = seq
                    }
                }
                val ts = obj.optLong("ts", 0L).takeIf { it > 0L } ?: System.currentTimeMillis()
                val method = obj.optCleanString("method")
                val params = obj.optJSONObject("params") ?: JSONObject()
                val rpcId = if (obj.has("id") && !obj.isNull("id")) obj.opt("id") else null
                handleAcpEvent(method, rpcId, params, ts)
            }
        }
    }

    private fun applySummary(summary: JSONObject, flush: Boolean, preserveTurnActive: Boolean = false): KeeperSummary? {
        val caps = summary.optJSONObject("capabilities")
        if (caps != null) {
            capabilities = caps
        }
        val nowMs = summary.optLong("last_event_at", summary.optLong("lastEventAt", 0L))
            .takeIf { it > 0L } ?: System.currentTimeMillis()
        synchronized(stateLock) {
            val sid = summary.optNullableString("session_id") ?: summary.optNullableString("sessionId")
            val cwd = summary.optNullableString("cwd")
            val title = summary.optNullableString("title")
            liveAccumulator.setSessionInfo(
                sessionId = sid ?: liveAccumulator.sessionId,
                cwd = cwd ?: liveAccumulator.cwd,
                title = title ?: liveAccumulator.title,
            )
            val cfgArr = when {
                summary.has("config_options") && !summary.isNull("config_options") -> summary.optJSONArray("config_options")
                summary.has("configOptions") && !summary.isNull("configOptions") -> summary.optJSONArray("configOptions")
                else -> null
            }
            if (cfgArr != null) {
                liveAccumulator.configOptions = parseConfigOptions(cfgArr)
            }
            val modeId = when {
                summary.has("current_mode_id") && !summary.isNull("current_mode_id") -> summary.optCleanString("current_mode_id")
                summary.has("currentModeId") && !summary.isNull("currentModeId") -> summary.optCleanString("currentModeId")
                else -> null
            }
            if (modeId != null) {
                liveAccumulator.currentModeId = modeId
            }
            val summaryTurnActive = when {
                summary.has("turn_active") && !summary.isNull("turn_active") ->
                    summary.optBoolean("turn_active")
                summary.has("turnActive") && !summary.isNull("turnActive") ->
                    summary.optBoolean("turnActive")
                else -> null
            }
            if (summaryTurnActive != null) {
                if (!preserveTurnActive) {
                    liveAccumulator.turnActive = summaryTurnActive
                } else if (!summaryTurnActive && pendingEchoIds.isEmpty()) {
                    liveAccumulator.turnActive = false
                }
            }
            if (nowMs > liveAccumulator.lastActivityMs) {
                liveAccumulator.lastActivityMs = nowMs
            }
            val exitReason = summary.optNullableString("exit_reason") ?: summary.optNullableString("exitReason")
            val stateStr = summary.optCleanString("state")
            if ((!exitReason.isNullOrBlank() || stateStr == "exited") && liveAccumulator.stopReason != "agent_exited") {
                liveAccumulator.markAgentExited(exitReason?.ifBlank { "Agent exited" } ?: "Agent exited", nowMs)
            }
            if (flush) {
                publishStateNowLocked()
            }
        }
        return if (summary.optCleanString("id").isNotBlank()) parseKeeper(summary) else null
    }

    private fun handleAcpEvent(method: String, rpcId: Any?, params: JSONObject, ts: Long) {
        when (method) {
            "_hub/state" -> {
                val summary = applySummary(params, flush = true)
                if (summary != null) onSummary?.invoke(summary)
            }
            "_hub/user_echo" -> {
                val text = params.optCleanString("text")
                val echoId = params.optCleanString("echo_id")
                val turnActive = params.optBoolean("turn_active", params.optBoolean("turnActive", true))
                synchronized(stateLock) {
                    val alreadyEchoed = (echoId.isNotEmpty() && pendingEchoIds.remove(echoId)) ||
                        recentItemMatchesEchoLocked(text)
                    if (text.isNotEmpty() && !alreadyEchoed) {
                        liveAccumulator.appendUserEcho(text, nowMs = ts)
                    }
                    if (turnActive) {
                        liveAccumulator.markTurnStarted(nowMs = ts)
                    }
                    publishStateNowLocked()
                }
            }
            "_hub/gap" -> {
                val missedFrom = params.optLong("missed_from", 0L)
                synchronized(stateLock) {
                    liveAccumulator.appendStopNote(
                        "Some older events (#$missedFrom+) were missed during reconnect",
                        nowMs = ts,
                    )
                    publishStateNowLocked()
                }
            }
            "_hub/turn_ended" -> {
                val stopReason = params.optCleanString("stopReason").ifBlank { "end_turn" }
                val error = params.optNullableString("error")
                synchronized(stateLock) {
                    liveAccumulator.markTurnEnded(stopReason, error = error, nowMs = ts)
                    publishStateNowLocked()
                }
            }
            "session/update" -> {
                val update = params.optJSONObject("update") ?: params
                val kind = update.optCleanString("sessionUpdate").ifBlank { update.optCleanString("type") }
                synchronized(stateLock) {
                    if (liveAccumulator.applyUpdate(update, nowMs = ts)) {
                        if (kind == "state_update") {
                            publishStateNowLocked()
                        } else {
                            scheduleThrottledPublishLocked()
                        }
                    }
                }
            }
            "session/request_permission" -> {
                if (rpcId == null) return
                val req = parsePermissionRequest(rpcId, params)
                synchronized(stateLock) {
                    liveAccumulator.addPendingPermission(req)
                    publishStateNowLocked()
                }
            }
            "elicitation/create" -> {
                if (rpcId == null) return
                val mode = params.optCleanString("mode")
                if (mode != "form") return
                val req = AcpElicitationRequest(
                    rpcId = rpcId,
                    sessionId = params.optCleanString("sessionId"),
                    message = params.optCleanString("message"),
                    schemaJson = params.optJSONObject("requestedSchema") ?: params.optJSONObject("schema"),
                )
                synchronized(stateLock) {
                    liveAccumulator.addPendingElicitation(req)
                    publishStateNowLocked()
                }
            }
            "$/cancel_request", "_herdr/resolved" -> {
                val id = AcpClient.extractRequestId(params) ?: return
                synchronized(stateLock) {
                    if (liveAccumulator.resolveRequest(id)) {
                        publishStateNowLocked()
                    }
                }
            }
            "_herdr/state" -> {
                synchronized(stateLock) {
                    liveAccumulator.applyStateUpdate(params, nowMs = ts)
                    publishStateNowLocked()
                }
            }
            "_claude/sdkMessage" -> {
                synchronized(stateLock) {
                    if (liveAccumulator.applySdkMessage(params, nowMs = ts)) {
                        publishStateNowLocked()
                    }
                }
            }
            "background_tasks_changed" -> {
                synchronized(stateLock) {
                    if (liveAccumulator.applyBackgroundTasksChanged(params, nowMs = ts)) {
                        publishStateNowLocked()
                    }
                }
            }
            "task_notification" -> {
                synchronized(stateLock) {
                    if (liveAccumulator.applyTaskNotification(params, nowMs = ts)) {
                        publishStateNowLocked()
                    }
                }
            }
            "_herdr/agent_exited" -> {
                val exitCode = when {
                    params.has("exit_code") && !params.isNull("exit_code") -> params.opt("exit_code")
                    params.has("exitCode") && !params.isNull("exitCode") -> params.opt("exitCode")
                    params.has("code") && !params.isNull("code") -> params.opt("code")
                    else -> null
                }
                val reason = params.optCleanString("reason")
                    .ifBlank { params.optCleanString("message") }
                    .ifBlank {
                        if (exitCode != null && exitCode != JSONObject.NULL) {
                            "Agent exited (code $exitCode)"
                        } else {
                            "Agent exited"
                        }
                    }
                synchronized(stateLock) {
                    liveAccumulator.markAgentExited(reason, nowMs = ts)
                    publishStateNowLocked()
                }
            }
            "_herdr/replay" -> {
                synchronized(stateLock) {
                    val epoch = if (params.has("epoch") && !params.isNull("epoch")) {
                        params.optLong("epoch", Long.MIN_VALUE)
                    } else {
                        Long.MIN_VALUE
                    }
                    if (epoch != Long.MIN_VALUE) {
                        if (epoch < lastReplayEpoch) return
                        lastReplayEpoch = epoch
                    }
                    val activeFlag: Boolean? = when {
                        params.has("replaying") && !params.isNull("replaying") -> params.optBoolean("replaying")
                        params.has("active") && !params.isNull("active") -> params.optBoolean("active")
                        params.has("done") && !params.isNull("done") -> !params.optBoolean("done")
                        else -> null
                    }
                    if (activeFlag != null) {
                        liveAccumulator.replaying = activeFlag
                    }
                    val update = params.optJSONObject("update")
                    val updated = if (update != null) liveAccumulator.applyUpdate(update, nowMs = ts) else false
                    when {
                        activeFlag != null -> publishStateNowLocked()
                        updated -> scheduleThrottledPublishLocked()
                    }
                }
            }
        }
    }

    private val pendingEchoIds = HashSet<String>()

    private fun recentItemMatchesEchoLocked(incomingText: String): Boolean {
        val inc = incomingText.trim()
        if (inc.isEmpty()) return false
        val items = liveAccumulator.snapshot().items
        val from = (items.size - 8).coerceAtLeast(0)
        for (i in items.lastIndex downTo from) {
            val user = items[i] as? AcpTranscriptItem.User ?: continue
            if (!user.isEcho) continue
            val echo = user.text.trim()
            if (echo == inc || echo.startsWith(inc)) return true
        }
        return false
    }

    override suspend fun prompt(
        text: String,
        images: List<AcpImageAttachment>,
    ): String {
        require(text.isNotBlank() || images.isNotEmpty()) {
            "ACP prompt requires text or at least one image attachment"
        }
        val imageSummary = when (images.size) {
            0 -> ""
            1 -> "[image]"
            else -> "[${images.size} images]"
        }
        val echoText = when {
            text.isNotBlank() && images.isNotEmpty() -> "$text\n$imageSummary"
            text.isNotBlank() -> text
            else -> imageSummary
        }
        val echoId = synchronized(stateLock) {
            val id = liveAccumulator.appendUserEcho(echoText)
            pendingEchoIds.add(id)
            liveAccumulator.markTurnStarted()
            publishStateNowLocked()
            id
        }
        return try {
            val resp = HttpAcpApi.postPrompt(baseUrl, token, keeperId, text, images, echoId = echoId)
            resp.optJSONObject("session")?.let { sessionObj ->
                applySummary(sessionObj, flush = true, preserveTurnActive = true)?.let { onSummary?.invoke(it) }
            }
            resp.optCleanString("stopReason").ifBlank { "queued" }
        } catch (e: CancellationException) {
            synchronized(stateLock) {
                if (pendingEchoIds.remove(echoId)) {
                    liveAccumulator.removeById(echoId)
                    if (liveAccumulator.stopReason != "agent_exited") {
                        liveAccumulator.turnActive = false
                    }
                    publishStateNowLocked()
                }
            }
            throw e
        } catch (e: HttpAcpException) {
            synchronized(stateLock) {
                pendingEchoIds.remove(echoId)
                if (e.code == 409) {
                    liveAccumulator.removeById(echoId)
                    liveAccumulator.turnActive = true
                    publishStateNowLocked()
                    throw AcpRpcException(AcpClient.BUSY_ERROR_CODE, e.message)
                }
                liveAccumulator.removeById(echoId)
                if (liveAccumulator.stopReason != "agent_exited") {
                    liveAccumulator.markTurnEnded("error", error = e.message)
                }
                publishStateNowLocked()
            }
            throw e
        } catch (t: Throwable) {
            synchronized(stateLock) {
                pendingEchoIds.remove(echoId)
                liveAccumulator.removeById(echoId)
                if (liveAccumulator.stopReason != "agent_exited") {
                    liveAccumulator.markTurnEnded("error", error = t.message ?: "Prompt failed")
                }
                publishStateNowLocked()
            }
            throw t
        }
    }

    override suspend fun cancel() {
        synchronized(stateLock) {
            liveAccumulator.markCancelRequested()
            publishStateNowLocked()
        }
        runCatching { HttpAcpApi.postCancel(baseUrl, token, keeperId) }
    }

    override suspend fun setConfigOption(configId: String, value: Any) {
        val resp = HttpAcpApi.postConfig(baseUrl, token, keeperId, configId, value)
        synchronized(stateLock) {
            val resultCfg = resp.optJSONObject("result")?.optJSONArray("configOptions")
                ?: resp.optJSONObject("session")?.optJSONArray("config_options")
                ?: resp.optJSONObject("session")?.optJSONArray("configOptions")
            if (resultCfg != null) {
                liveAccumulator.configOptions = parseConfigOptions(resultCfg)
            } else {
                liveAccumulator.updateConfigOptionValue(configId, value.toString())
            }
            publishStateNowLocked()
        }
        resp.optJSONObject("session")?.let { onSummary?.invoke(parseKeeper(it)) }
    }

    override suspend fun setMode(modeId: String) {
        val resp = HttpAcpApi.postMode(baseUrl, token, keeperId, modeId)
        synchronized(stateLock) {
            val sessionMode = resp.optJSONObject("session")?.optNullableString("current_mode_id")
                ?: resp.optJSONObject("session")?.optNullableString("currentModeId")
            liveAccumulator.currentModeId = sessionMode ?: modeId
            publishStateNowLocked()
        }
        resp.optJSONObject("session")?.let { onSummary?.invoke(parseKeeper(it)) }
    }

    override suspend fun forkSession(cwd: String?): String {
        val targetCwd = cwd?.takeIf { it.isNotBlank() } ?: _state.value.cwd
        return HttpAcpApi.postFork(baseUrl, token, keeperId, targetCwd)
    }

    override suspend fun respondPermission(optionId: String) {
        val req = synchronized(stateLock) { liveAccumulator.pendingPermission() } ?: return
        HttpAcpApi.postPermission(baseUrl, token, keeperId, req.rpcId, optionId)
        synchronized(stateLock) {
            liveAccumulator.removePendingPermission(req.rpcId)
            publishStateNowLocked()
        }
    }

    override suspend fun cancelPermission() {
        val req = synchronized(stateLock) { liveAccumulator.pendingPermission() } ?: return
        HttpAcpApi.postPermission(baseUrl, token, keeperId, req.rpcId, null)
        synchronized(stateLock) {
            liveAccumulator.removePendingPermission(req.rpcId)
            publishStateNowLocked()
        }
    }

    override suspend fun respondElicitation(action: String, content: JSONObject?) {
        val req = synchronized(stateLock) { liveAccumulator.pendingElicitation() } ?: return
        HttpAcpApi.postElicitation(baseUrl, token, keeperId, req.rpcId, action, content)
        synchronized(stateLock) {
            liveAccumulator.removePendingElicitation(req.rpcId)
            publishStateNowLocked()
        }
    }

    private fun closeInternal(cause: Throwable) {
        closed.set(true)
        if (!finalized.compareAndSet(false, true)) return
        _closedCause.compareAndSet(null, cause)
        synchronized(stateLock) {
            flushJob?.cancel()
            flushJob = null
            liveAccumulator.replaying = false
            liveAccumulator.markDisconnected()
            _state.value = liveAccumulator.snapshot()
        }
        activeCall.getAndSet(null)?.cancel()
        scope.cancel()
        runCatching { onClosed?.invoke(cause) }
    }

    override fun close() {
        closed.set(true)
        activeCall.getAndSet(null)?.cancel()
        readerJob.cancel()
        closeInternal(IOException("ACP SSE client closed"))
    }

    companion object {
        private const val SSE_READ_TIMEOUT_MS = 60_000L
        private const val STATE_EMIT_THROTTLE_MS = 40L
        private val RECONNECT_BACKOFF_MS = longArrayOf(500L, 1_000L, 2_000L, 4_000L)
    }
}
