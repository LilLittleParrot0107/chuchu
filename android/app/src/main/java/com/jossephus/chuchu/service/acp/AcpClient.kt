package com.jossephus.chuchu.service.acp

import com.jossephus.chuchu.service.hostwire.HostLink
import com.jossephus.chuchu.service.hostwire.HostStream
import com.jossephus.chuchu.service.hostwire.HostStreamEvent
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

class AcpRpcException(
    val code: Int,
    override val message: String,
    val data: Any? = null,
) : IOException("ACP RPC error $code: $message")

class AcpClient(
    private val stream: HostStream,
    val keeperId: String,
    initialState: AcpSessionState = AcpSessionState(),
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val nextRpcId = AtomicLong(1L)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val closed = AtomicBoolean(false)

    @Volatile
    private var cancelling = false

    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<AcpSessionState> = _state.asStateFlow()

    @Volatile
    var capabilities: JSONObject = JSONObject()
        private set

    val isClosed: Boolean
        get() = closed.get()

    private val readerJob: Job = scope.launch { runReadLoop() }

    private suspend fun runReadLoop() {
        val lineBuf = ByteArrayOutputStream(4096)
        var failure: Throwable? = null
        try {
            for (event in stream.incoming) {
                when (event) {
                    is HostStreamEvent.Data -> {
                        val bytes = event.bytes
                        var start = 0
                        for (i in bytes.indices) {
                            if (bytes[i] == NEWLINE) {
                                val len = i - start
                                if (lineBuf.size() + len > MAX_LINE_BYTES) {
                                    throw IOException("ACP line exceeded $MAX_LINE_BYTES bytes")
                                }
                                if (len > 0) lineBuf.write(bytes, start, len)
                                val rawLine = lineBuf.toByteArray()
                                lineBuf.reset()
                                handleRawLine(rawLine)
                                start = i + 1
                            }
                        }
                        if (start < bytes.size) {
                            val rem = bytes.size - start
                            if (lineBuf.size() + rem > MAX_LINE_BYTES) {
                                throw IOException("ACP line exceeded $MAX_LINE_BYTES bytes")
                            }
                            lineBuf.write(bytes, start, rem)
                        }
                    }
                    is HostStreamEvent.End -> {
                        val err = HostLink.parseEndError(event.json)
                        if (err != null) failure = err
                        break
                    }
                    is HostStreamEvent.Msg, is HostStreamEvent.MsgArray -> Unit
                }
            }
        } catch (t: Throwable) {
            failure = t
        } finally {
            closeInternal(failure ?: IOException("ACP stream closed"))
        }
    }

    private suspend fun handleRawLine(raw: ByteArray) {
        var end = raw.size
        if (end > 0 && raw[end - 1] == CR) end--
        if (end <= 0) return
        val line = String(raw, 0, end, Charsets.UTF_8).trim()
        if (line.isEmpty()) return

        val msg = runCatching { JSONObject(line) }.getOrNull() ?: return
        val hasMethod = msg.has("method") && !msg.isNull("method")
        val hasId = msg.has("id") && !msg.isNull("id")

        when {
            hasMethod && hasId -> handleServerRequest(msg.opt("id")!!, msg.optCleanString("method"), msg.optJSONObject("params") ?: JSONObject())
            hasMethod -> handleNotification(msg.optCleanString("method"), msg.optJSONObject("params") ?: JSONObject())
            hasId -> handleResponse(msg)
        }
    }

    private fun handleResponse(msg: JSONObject) {
        val key = msg.opt("id")?.toString() ?: return
        val deferred = pending.remove(key) ?: return
        val err = msg.optJSONObject("error")
        if (err != null) {
            val code = err.optInt("code", -32000)
            val message = err.optCleanString("message").ifBlank { "RPC error $code" }
            val data = if (err.has("data") && !err.isNull("data")) err.opt("data") else null
            deferred.completeExceptionally(AcpRpcException(code, message, data))
        } else {
            val result = msg.optJSONObject("result") ?: JSONObject()
            deferred.complete(result)
        }
    }

    private fun handleNotification(method: String, params: JSONObject) {
        when (method) {
            "session/update" -> {
                val update = params.optJSONObject("update") ?: params
                _state.update { it.applyUpdate(update) }
            }
            "$/cancel_request", "_herdr/resolved" -> {
                val id = if (params.has("id") && !params.isNull("id")) params.opt("id") else null
                if (id != null) {
                    _state.update { it.withRequestResolved(id) }
                }
            }
            "_herdr/state" -> {
                _state.update { it.applyStateUpdate(params) }
            }
            "_herdr/agent_exited" -> {
                val reason = params.optCleanString("reason")
                    .ifBlank { params.optCleanString("message") }
                    .ifBlank {
                        if (params.has("code") && !params.isNull("code")) {
                            "Agent exited (code ${params.opt("code")})"
                        } else {
                            "Agent exited"
                        }
                    }
                _state.update { it.withAgentExited(reason) }
            }
            "_herdr/replay" -> {
                when {
                    params.has("replaying") -> _state.update { it.withReplaying(params.optBoolean("replaying")) }
                    params.has("active") -> _state.update { it.withReplaying(params.optBoolean("active")) }
                    params.has("done") -> _state.update { it.withReplaying(!params.optBoolean("done")) }
                }
                params.optJSONObject("update")?.let { update ->
                    _state.update { it.applyUpdate(update) }
                }
            }
        }
    }

    private suspend fun handleServerRequest(rpcId: Any, method: String, params: JSONObject) {
        when (method) {
            "session/request_permission" -> {
                val req = parsePermissionRequest(rpcId, params)
                _state.update { it.withPendingPermission(req) }
            }
            "elicitation/create" -> {
                val mode = params.optCleanString("mode")
                if (mode != "form") {
                    sendError(rpcId, -32602, "Unsupported elicitation mode: ${mode.ifBlank { "<empty>" }}")
                    return
                }
                val req = AcpElicitationRequest(
                    rpcId = rpcId,
                    sessionId = params.optCleanString("sessionId"),
                    message = params.optCleanString("message"),
                    schemaJson = params.optJSONObject("requestedSchema") ?: params.optJSONObject("schema"),
                )
                _state.update { it.withPendingElicitation(req) }
            }
            else -> sendError(rpcId, -32601, "Method not found: $method")
        }
    }

    private suspend fun sendJson(obj: JSONObject) {
        if (closed.get()) throw IOException("ACP client is closed")
        val bytes = (obj.toString() + "\n").toByteArray(Charsets.UTF_8)
        writeMutex.withLock {
            if (closed.get()) throw IOException("ACP client is closed")
            stream.sendData(bytes)
        }
    }

    private suspend fun sendRequest(method: String, params: JSONObject): JSONObject {
        val id = nextRpcId.getAndIncrement()
        val key = id.toString()
        val deferred = CompletableDeferred<JSONObject>()
        pending[key] = deferred
        val req = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
            .put("params", params)
        try {
            sendJson(req)
        } catch (t: Throwable) {
            pending.remove(key)
            throw t
        }
        return deferred.await()
    }

    private suspend fun sendNotification(method: String, params: JSONObject) {
        val note = JSONObject()
            .put("jsonrpc", "2.0")
            .put("method", method)
            .put("params", params)
        sendJson(note)
    }

    private suspend fun sendResult(rpcId: Any, result: JSONObject) {
        val resp = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcId)
            .put("result", result)
        sendJson(resp)
    }

    private suspend fun sendError(rpcId: Any, code: Int, message: String) {
        val resp = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcId)
            .put(
                "error",
                JSONObject()
                    .put("code", code)
                    .put("message", message),
            )
        runCatching { sendJson(resp) }
    }

    suspend fun initialize(): JSONObject {
        val params = JSONObject()
            .put("protocolVersion", 1)
            .put(
                "clientCapabilities",
                JSONObject()
                    .put("fs", JSONObject().put("readTextFile", false).put("writeTextFile", false))
                    .put("terminal", false)
                    .put("elicitation", JSONObject().put("form", JSONObject())),
            )
            .put(
                "clientInfo",
                JSONObject()
                    .put("name", "kohi")
                    .put("version", "1.62"),
            )
        val result = sendRequest("initialize", params)
        capabilities = result.optJSONObject("agentCapabilities") ?: JSONObject()
        return result
    }

    suspend fun newSession(cwd: String, meta: JSONObject? = null): String {
        val params = JSONObject()
            .put("cwd", cwd)
            .put("mcpServers", JSONArray())
        if (meta != null) params.put("_meta", meta)
        val result = sendRequest("session/new", params)
        val sid = result.optCleanString("sessionId")
        applySessionResponse(sid, cwd, result)
        return sid
    }

    suspend fun loadSession(sessionId: String, cwd: String, meta: JSONObject? = null) {
        _state.update { it.withSessionInfo(sessionId = sessionId, cwd = cwd).withReplaying(true) }
        val params = JSONObject()
            .put("sessionId", sessionId)
            .put("cwd", cwd)
            .put("mcpServers", JSONArray())
        if (meta != null) params.put("_meta", meta)
        try {
            val result = sendRequest("session/load", params)
            applySessionResponse(sessionId, cwd, result)
        } finally {
            _state.update { it.withReplaying(false) }
        }
    }

    suspend fun resumeSession(sessionId: String, cwd: String, meta: JSONObject? = null) {
        _state.update { it.withSessionInfo(sessionId = sessionId, cwd = cwd) }
        val params = JSONObject()
            .put("sessionId", sessionId)
            .put("cwd", cwd)
            .put("mcpServers", JSONArray())
        if (meta != null) params.put("_meta", meta)
        val result = sendRequest("session/resume", params)
        applySessionResponse(sessionId, cwd, result)
    }

    private fun applySessionResponse(sessionId: String, cwd: String, result: JSONObject) {
        val configOpts = if (result.has("configOptions")) parseConfigOptions(result.optJSONArray("configOptions")) else null
        val modeId = result.optJSONObject("modes")?.optNullableString("currentModeId")
            ?: result.optNullableString("currentModeId")
        _state.update { cur ->
            cur.copy(
                sessionId = sessionId.ifBlank { cur.sessionId },
                cwd = cwd.ifBlank { cur.cwd },
                configOptions = configOpts ?: cur.configOptions,
                currentModeId = modeId ?: cur.currentModeId,
            )
        }
    }

    suspend fun prompt(text: String): String {
        cancelling = false
        val sid = _state.value.sessionId
        val before = _state.value
        _state.update { it.withUserEcho(text).withTurnStarted() }
        val params = JSONObject()
            .put("sessionId", sid)
            .put(
                "prompt",
                JSONArray().put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", text),
                ),
            )
        return try {
            val result = sendRequest("session/prompt", params)
            val stopReason = result.optCleanString("stopReason").ifBlank { "end_turn" }
            _state.update { it.withTurnEnded(stopReason) }
            stopReason
        } catch (e: AcpRpcException) {
            if (cancelling) {
                _state.update { it.withTurnEnded("cancelled") }
                return "cancelled"
            }
            if (e.code == BUSY_ERROR_CODE) {
                _state.value = before
            } else {
                _state.update { it.withTurnEnded("error", error = e.message) }
            }
            throw e
        } catch (t: Throwable) {
            _state.update { it.withTurnEnded("error", error = t.message ?: "Prompt failed") }
            throw t
        } finally {
            cancelling = false
        }
    }

    suspend fun cancel() {
        cancelling = true
        val sid = _state.value.sessionId
        val pendingPerm = _state.value.pendingPermission
        val pendingElic = _state.value.pendingElicitation
        _state.update { it.withCancelRequested() }
        if (pendingPerm != null) {
            runCatching {
                sendResult(pendingPerm.rpcId, JSONObject().put("outcome", JSONObject().put("outcome", "cancelled")))
            }
        }
        if (pendingElic != null) {
            runCatching {
                sendResult(pendingElic.rpcId, JSONObject().put("action", "cancel"))
            }
        }
        if (sid.isNotBlank()) {
            runCatching {
                sendNotification("session/cancel", JSONObject().put("sessionId", sid))
            }
        }
    }

    suspend fun setConfigOption(configId: String, value: Any) {
        val sid = _state.value.sessionId
        val params = JSONObject()
            .put("sessionId", sid)
            .put("configId", configId)
            .put("value", value)
        if (value is Boolean) {
            params.put("type", "boolean")
        }
        val result = sendRequest("session/set_config_option", params)
        if (result.has("configOptions")) {
            val parsed = parseConfigOptions(result.optJSONArray("configOptions"))
            _state.update { it.copy(configOptions = parsed) }
        } else {
            val valueStr = value.toString()
            _state.update { cur ->
                cur.copy(
                    configOptions = cur.configOptions.map { opt ->
                        if (opt.id == configId) opt.copy(currentValue = valueStr) else opt
                    },
                )
            }
        }
    }

    suspend fun setMode(modeId: String) {
        val sid = _state.value.sessionId
        val params = JSONObject()
            .put("sessionId", sid)
            .put("modeId", modeId)
        sendRequest("session/set_mode", params)
        _state.update { it.copy(currentModeId = modeId) }
    }

    suspend fun respondPermission(optionId: String) {
        val req = _state.value.pendingPermission ?: return
        _state.update { it.withoutPendingPermission() }
        sendResult(
            req.rpcId,
            JSONObject().put(
                "outcome",
                JSONObject()
                    .put("outcome", "selected")
                    .put("optionId", optionId),
            ),
        )
    }

    suspend fun cancelPermission() {
        val req = _state.value.pendingPermission ?: return
        _state.update { it.withoutPendingPermission() }
        sendResult(
            req.rpcId,
            JSONObject().put("outcome", JSONObject().put("outcome", "cancelled")),
        )
    }

    suspend fun respondElicitation(action: String, content: JSONObject? = null) {
        val req = _state.value.pendingElicitation ?: return
        _state.update { it.withoutPendingElicitation() }
        val result = JSONObject().put("action", action)
        if (content != null) result.put("content", content)
        sendResult(req.rpcId, result)
    }

    private fun closeInternal(cause: Throwable) {
        closed.set(true)
        val waiters = pending.values.toList()
        pending.clear()
        for (w in waiters) {
            w.completeExceptionally(cause)
        }
        runCatching { stream.close() }
        scope.cancel()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        readerJob.cancel()
        closeInternal(IOException("ACP client closed"))
    }

    companion object {
        const val MAX_LINE_BYTES = 32 * 1024 * 1024
        const val BUSY_ERROR_CODE = -32003
        private const val NEWLINE: Byte = 0x0A
        private const val CR: Byte = 0x0D

        suspend fun attach(
            link: HostLink,
            keeper: KeeperSummary,
            sessionIdOverride: String? = null,
            meta: JSONObject? = null,
        ): AcpClient {
            val resolvedMeta = meta ?: findAgentRoute(keeper.agent)?.sessionMeta
            val stream = link.openStream(
                svc = "keeper",
                method = "attach",
                args = JSONObject().put("id", keeper.id),
                zctx = true,
            )
            val initial = AcpSessionState(
                sessionId = sessionIdOverride ?: keeper.sessionId.orEmpty(),
                cwd = keeper.cwd,
                title = keeper.title.orEmpty(),
                turnActive = keeper.turnActive,
                lastActivityMs = keeper.lastEventAt,
            )
            val client = AcpClient(stream, keeper.id, initial)
            try {
                client.initialize()
                val targetSid = sessionIdOverride?.takeIf { it.isNotBlank() }
                    ?: keeper.sessionId?.takeIf { it.isNotBlank() }
                val isAlreadyRunning = sessionIdOverride.isNullOrBlank() && !keeper.sessionId.isNullOrBlank()
                if (targetSid != null) {
                    val supportsLoad = client.capabilities.optBoolean("loadSession", true)
                    if (supportsLoad) {
                        try {
                            client.loadSession(targetSid, keeper.cwd, resolvedMeta)
                        } catch (e: AcpRpcException) {
                            when {
                                e.code == BUSY_ERROR_CODE && isAlreadyRunning -> {
                                    // Agent is mid-turn on an already-running keeper: keep stream attached for live updates.
                                }
                                else -> {
                                    try {
                                        client.resumeSession(targetSid, keeper.cwd, resolvedMeta)
                                    } catch (resumeErr: AcpRpcException) {
                                        if (!isAlreadyRunning) throw resumeErr
                                    }
                                }
                            }
                        }
                    } else {
                        try {
                            client.resumeSession(targetSid, keeper.cwd, resolvedMeta)
                        } catch (resumeErr: AcpRpcException) {
                            if (!isAlreadyRunning) throw resumeErr
                        }
                    }
                } else {
                    client.newSession(keeper.cwd, resolvedMeta)
                }
                return client
            } catch (t: Throwable) {
                client.close()
                throw t
            }
        }
    }
}
