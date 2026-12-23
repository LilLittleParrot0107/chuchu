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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

data class AcpImageAttachment(
    val mimeType: String,
    val base64Data: String,
    val name: String = "",
)

class AcpRpcException(
    val code: Int,
    override val message: String,
    val data: Any? = null,
) : IOException("ACP RPC error $code: $message")

interface AcpSessionHandle : Closeable {
    val keeperId: String
    val state: StateFlow<AcpSessionState>
    val closedCause: StateFlow<Throwable?>
    val isClosed: Boolean
    val supportsFork: Boolean

    suspend fun prompt(
        text: String,
        images: List<AcpImageAttachment> = emptyList(),
    ): String

    suspend fun cancel()

    suspend fun setConfigOption(configId: String, value: Any)

    suspend fun setMode(modeId: String)

    suspend fun forkSession(cwd: String? = null): String

    suspend fun respondPermission(optionId: String)

    suspend fun cancelPermission()

    suspend fun respondElicitation(action: String, content: JSONObject? = null)
}

internal fun JSONObject?.hasTruthyCapability(key: String): Boolean {
    if (this == null || !has(key) || isNull(key)) return false
    return opt(key) != false
}

class AcpClient(
    private val stream: HostStream,
    override val keeperId: String,
    initialState: AcpSessionState = AcpSessionState(),
    private val onClosed: ((Throwable) -> Unit)? = null,
) : AcpSessionHandle {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val nextRpcId = AtomicLong(1L)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val closed = AtomicBoolean(false)
    private val finalized = AtomicBoolean(false)

    private val stateLock = Any()
    private var liveAccumulator = AcpTranscriptAccumulator(initialState)
    private var stagingAccumulator: AcpTranscriptAccumulator? = null
    private var flushJob: Job? = null
    private var lastReplayEpoch: Long = Long.MIN_VALUE

    @Volatile
    private var cancelling = false

    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<AcpSessionState> = _state.asStateFlow()

    private val _closedCause = MutableStateFlow<Throwable?>(null)
    override val closedCause: StateFlow<Throwable?> = _closedCause.asStateFlow()

    @Volatile
    var capabilities: JSONObject = JSONObject()
        private set

    override val isClosed: Boolean
        get() = closed.get()

    override val supportsFork: Boolean
        get() = capabilities.optJSONObject("sessionCapabilities").hasTruthyCapability("fork") ||
            capabilities.optJSONObject("session_capabilities").hasTruthyCapability("fork")

    private val readerJob: Job = scope.launch { runReadLoop() }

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
            hasMethod && hasId -> handleServerRequest(
                msg.opt("id")!!,
                msg.optCleanString("method"),
                msg.optJSONObject("params") ?: JSONObject(),
            )
            hasMethod -> handleNotification(
                msg.optCleanString("method"),
                msg.optJSONObject("params") ?: JSONObject(),
            )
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
                val kind = update.optCleanString("sessionUpdate").ifBlank { update.optCleanString("type") }
                synchronized(stateLock) {
                    val staging = stagingAccumulator
                    if (staging != null) {
                        staging.applyUpdate(update)
                        if (kind == "state_update") {
                            liveAccumulator.applyUpdate(update)
                            publishStateNowLocked()
                        }
                    } else if (liveAccumulator.applyUpdate(update)) {
                        if (kind == "state_update") {
                            publishStateNowLocked()
                        } else {
                            scheduleThrottledPublishLocked()
                        }
                    }
                }
            }
            "$/cancel_request", "_herdr/resolved" -> {
                val id = extractRequestId(params)
                if (id != null) {
                    synchronized(stateLock) {
                        val liveChanged = liveAccumulator.resolveRequest(id)
                        stagingAccumulator?.resolveRequest(id)
                        if (liveChanged) {
                            publishStateNowLocked()
                        }
                    }
                }
            }
            "_herdr/state" -> {
                synchronized(stateLock) {
                    liveAccumulator.applyStateUpdate(params)
                    stagingAccumulator?.applyStateUpdate(params)
                    publishStateNowLocked()
                }
            }
            "_claude/sdkMessage" -> {
                synchronized(stateLock) {
                    val target = stagingAccumulator ?: liveAccumulator
                    val changed = target.applySdkMessage(params)
                    if (stagingAccumulator == null && changed) {
                        publishStateNowLocked()
                    }
                }
            }
            "background_tasks_changed" -> {
                synchronized(stateLock) {
                    val target = stagingAccumulator ?: liveAccumulator
                    val changed = target.applyBackgroundTasksChanged(params)
                    if (stagingAccumulator == null && changed) {
                        publishStateNowLocked()
                    }
                }
            }
            "task_notification" -> {
                synchronized(stateLock) {
                    val target = stagingAccumulator ?: liveAccumulator
                    val changed = target.applyTaskNotification(params)
                    if (stagingAccumulator == null && changed) {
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
                    liveAccumulator.markAgentExited(reason)
                    stagingAccumulator?.markAgentExited(reason)
                    publishStateNowLocked()
                }
                val err = IOException(reason)
                val waiters = pending.values.toList()
                pending.clear()
                for (w in waiters) {
                    w.completeExceptionally(err)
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
                        stagingAccumulator?.replaying = activeFlag
                    }

                    val update = params.optJSONObject("update")
                    val target = stagingAccumulator ?: liveAccumulator
                    val updated = if (update != null) target.applyUpdate(update) else false

                    if (stagingAccumulator == null) {
                        when {
                            activeFlag != null -> publishStateNowLocked()
                            updated -> scheduleThrottledPublishLocked()
                        }
                    }
                }
            }
        }
    }

    private suspend fun handleServerRequest(rpcId: Any, method: String, params: JSONObject) {
        when (method) {
            "session/request_permission" -> {
                val req = parsePermissionRequest(rpcId, params)
                synchronized(stateLock) {
                    liveAccumulator.addPendingPermission(req)
                    stagingAccumulator?.addPendingPermission(req)
                    publishStateNowLocked()
                }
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
                synchronized(stateLock) {
                    liveAccumulator.addPendingElicitation(req)
                    stagingAccumulator?.addPendingElicitation(req)
                    publishStateNowLocked()
                }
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

    private suspend fun sendRequest(
        method: String,
        params: JSONObject,
        timeoutMs: Long? = null,
    ): JSONObject {
        val id = nextRpcId.getAndIncrement()
        val key = id.toString()
        val deferred = CompletableDeferred<JSONObject>()
        pending[key] = deferred
        val req = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
            .put("params", params)
        return try {
            sendJson(req)
            if (timeoutMs != null) {
                withTimeoutOrNull(timeoutMs) { deferred.await() }
                    ?: throw IOException("ACP RPC timed out after ${timeoutMs}ms: $method")
            } else {
                deferred.await()
            }
        } finally {
            pending.remove(key)
        }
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
        val result = sendRequest("initialize", params, timeoutMs = CONTROL_TIMEOUT_MS)
        capabilities = result.optJSONObject("agentCapabilities") ?: JSONObject()
        return result
    }

    suspend fun newSession(cwd: String, meta: JSONObject? = null): String {
        val params = JSONObject()
            .put("cwd", cwd)
            .put("mcpServers", JSONArray())
        if (meta != null) params.put("_meta", meta)
        val result = sendRequest("session/new", params, timeoutMs = SESSION_TIMEOUT_MS)
        val sid = result.optCleanString("sessionId")
        applySessionResponse(sid, cwd, result)
        return sid
    }

    suspend fun loadSession(sessionId: String, cwd: String, meta: JSONObject? = null) {
        synchronized(stateLock) {
            liveAccumulator.setSessionInfo(sessionId = sessionId, cwd = cwd)
            liveAccumulator.replaying = true
            stagingAccumulator = AcpTranscriptAccumulator(
                AcpSessionState(
                    sessionId = sessionId,
                    cwd = cwd,
                    title = liveAccumulator.title,
                    configOptions = liveAccumulator.configOptions,
                    currentModeId = liveAccumulator.currentModeId,
                    availableCommands = liveAccumulator.availableCommands,
                    availableCommandSpecs = liveAccumulator.availableCommandSpecs,
                    usage = liveAccumulator.usage,
                    turnActive = liveAccumulator.turnActive,
                    pendingPermissions = liveAccumulator.pendingPermissionsSnapshot(),
                    pendingElicitations = liveAccumulator.pendingElicitationsSnapshot(),
                    replaying = true,
                    lastActivityMs = liveAccumulator.lastActivityMs,
                ),
            )
            publishStateNowLocked()
        }
        val params = JSONObject()
            .put("sessionId", sessionId)
            .put("cwd", cwd)
            .put("mcpServers", JSONArray())
        if (meta != null) params.put("_meta", meta)
        var committed = false
        try {
            val result = sendRequest("session/load", params, timeoutMs = SESSION_TIMEOUT_MS)
            val configOpts = if (result.has("configOptions")) parseConfigOptions(result.optJSONArray("configOptions")) else null
            val modeId = result.optJSONObject("modes")?.optNullableString("currentModeId")
                ?: result.optNullableString("currentModeId")
            synchronized(stateLock) {
                val staged = stagingAccumulator
                stagingAccumulator = null
                if (staged != null) {
                    staged.applySessionResponse(sessionId, cwd, configOpts, modeId)
                    staged.replaying = false
                    liveAccumulator = staged
                } else {
                    liveAccumulator.applySessionResponse(sessionId, cwd, configOpts, modeId)
                    liveAccumulator.replaying = false
                }
                committed = true
                publishStateNowLocked()
            }
        } finally {
            if (!committed) {
                synchronized(stateLock) {
                    stagingAccumulator = null
                    liveAccumulator.replaying = false
                    publishStateNowLocked()
                }
            }
        }
    }

    suspend fun resumeSession(sessionId: String, cwd: String, meta: JSONObject? = null) {
        synchronized(stateLock) {
            liveAccumulator.setSessionInfo(sessionId = sessionId, cwd = cwd)
            publishStateNowLocked()
        }
        val params = JSONObject()
            .put("sessionId", sessionId)
            .put("cwd", cwd)
            .put("mcpServers", JSONArray())
        if (meta != null) params.put("_meta", meta)
        val result = sendRequest("session/resume", params, timeoutMs = SESSION_TIMEOUT_MS)
        applySessionResponse(sessionId, cwd, result)
    }

    override suspend fun forkSession(cwd: String?): String {
        val current = _state.value
        val sid = current.sessionId
        if (sid.isBlank()) {
            throw IOException("ACP session is not initialized")
        }
        val params = JSONObject()
            .put("sessionId", sid)
            .put("cwd", cwd?.takeIf { it.isNotBlank() } ?: current.cwd)
        val result = sendRequest("session/fork", params, timeoutMs = SESSION_TIMEOUT_MS)
        val newSid = result.optCleanString("sessionId")
        if (newSid.isBlank()) throw IOException("session/fork returned empty sessionId")
        return newSid
    }

    private fun applySessionResponse(sessionId: String, cwd: String, result: JSONObject) {
        val configOpts = if (result.has("configOptions")) parseConfigOptions(result.optJSONArray("configOptions")) else null
        val modeId = result.optJSONObject("modes")?.optNullableString("currentModeId")
            ?: result.optNullableString("currentModeId")
        synchronized(stateLock) {
            liveAccumulator.applySessionResponse(sessionId, cwd, configOpts, modeId)
            publishStateNowLocked()
        }
    }

    override suspend fun prompt(
        text: String,
        images: List<AcpImageAttachment>,
    ): String {
        require(text.isNotBlank() || images.isNotEmpty()) {
            "ACP prompt requires text or at least one image attachment"
        }
        cancelling = false
        val sid = synchronized(stateLock) { liveAccumulator.sessionId }
        if (sid.isBlank()) {
            throw IOException("ACP session is not initialized")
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
            liveAccumulator.markTurnStarted()
            publishStateNowLocked()
            id
        }
        val promptBlocks = JSONArray()
        if (text.isNotBlank()) {
            promptBlocks.put(
                JSONObject()
                    .put("type", "text")
                    .put("text", text),
            )
        }
        for (img in images) {
            promptBlocks.put(
                JSONObject()
                    .put("type", "image")
                    .put("mimeType", img.mimeType)
                    .put("data", img.base64Data),
            )
        }
        val params = JSONObject()
            .put("sessionId", sid)
            .put("prompt", promptBlocks)
        return try {
            val result = sendRequest("session/prompt", params, timeoutMs = null)
            val stopReason = result.optCleanString("stopReason").ifBlank { "end_turn" }
            synchronized(stateLock) {
                liveAccumulator.markTurnEnded(stopReason)
                publishStateNowLocked()
            }
            stopReason
        } catch (e: CancellationException) {
            throw e
        } catch (e: AcpRpcException) {
            if (cancelling) {
                synchronized(stateLock) {
                    liveAccumulator.markTurnEnded("cancelled")
                    publishStateNowLocked()
                }
                return "cancelled"
            }
            synchronized(stateLock) {
                if (e.code == BUSY_ERROR_CODE) {
                    liveAccumulator.removeById(echoId)
                    liveAccumulator.turnActive = true
                } else if (liveAccumulator.stopReason != "agent_exited") {
                    liveAccumulator.markTurnEnded("error", error = e.message)
                }
                publishStateNowLocked()
            }
            throw e
        } catch (t: Throwable) {
            synchronized(stateLock) {
                if (liveAccumulator.stopReason != "agent_exited") {
                    liveAccumulator.markTurnEnded("error", error = t.message ?: "Prompt failed")
                    publishStateNowLocked()
                }
            }
            throw t
        } finally {
            cancelling = false
        }
    }

    override suspend fun cancel() {
        cancelling = true
        val sid: String
        val pendingPerms: List<AcpPermissionRequest>
        val pendingElics: List<AcpElicitationRequest>
        synchronized(stateLock) {
            sid = liveAccumulator.sessionId
            pendingPerms = liveAccumulator.pendingPermissionsSnapshot()
            pendingElics = liveAccumulator.pendingElicitationsSnapshot()
            liveAccumulator.markCancelRequested()
            stagingAccumulator?.markCancelRequested()
            publishStateNowLocked()
        }
        for (perm in pendingPerms) {
            runCatching {
                sendResult(perm.rpcId, JSONObject().put("outcome", JSONObject().put("outcome", "cancelled")))
            }
        }
        for (elic in pendingElics) {
            runCatching {
                sendResult(elic.rpcId, JSONObject().put("action", "cancel"))
            }
        }
        if (sid.isNotBlank()) {
            runCatching {
                sendNotification("session/cancel", JSONObject().put("sessionId", sid))
            }
        }
    }

    override suspend fun setConfigOption(configId: String, value: Any) {
        val sid = synchronized(stateLock) { liveAccumulator.sessionId }
        val params = JSONObject()
            .put("sessionId", sid)
            .put("configId", configId)
            .put("value", value)
        if (value is Boolean) {
            params.put("type", "boolean")
        }
        val result = sendRequest("session/set_config_option", params, timeoutMs = CONTROL_TIMEOUT_MS)
        synchronized(stateLock) {
            if (result.has("configOptions")) {
                liveAccumulator.configOptions = parseConfigOptions(result.optJSONArray("configOptions"))
            } else {
                liveAccumulator.updateConfigOptionValue(configId, value.toString())
            }
            publishStateNowLocked()
        }
    }

    override suspend fun setMode(modeId: String) {
        val sid = synchronized(stateLock) { liveAccumulator.sessionId }
        val params = JSONObject()
            .put("sessionId", sid)
            .put("modeId", modeId)
        sendRequest("session/set_mode", params, timeoutMs = CONTROL_TIMEOUT_MS)
        synchronized(stateLock) {
            liveAccumulator.currentModeId = modeId
            publishStateNowLocked()
        }
    }

    override suspend fun respondPermission(optionId: String) {
        val req = synchronized(stateLock) { liveAccumulator.pendingPermission() } ?: return
        sendResult(
            req.rpcId,
            JSONObject().put(
                "outcome",
                JSONObject()
                    .put("outcome", "selected")
                    .put("optionId", optionId),
            ),
        )
        synchronized(stateLock) {
            liveAccumulator.removePendingPermission(req.rpcId)
            stagingAccumulator?.removePendingPermission(req.rpcId)
            publishStateNowLocked()
        }
    }

    override suspend fun cancelPermission() {
        val req = synchronized(stateLock) { liveAccumulator.pendingPermission() } ?: return
        sendResult(
            req.rpcId,
            JSONObject().put("outcome", JSONObject().put("outcome", "cancelled")),
        )
        synchronized(stateLock) {
            liveAccumulator.removePendingPermission(req.rpcId)
            stagingAccumulator?.removePendingPermission(req.rpcId)
            publishStateNowLocked()
        }
    }

    override suspend fun respondElicitation(action: String, content: JSONObject?) {
        val req = synchronized(stateLock) { liveAccumulator.pendingElicitation() } ?: return
        val result = JSONObject().put("action", action)
        if (content != null) result.put("content", content)
        sendResult(req.rpcId, result)
        synchronized(stateLock) {
            liveAccumulator.removePendingElicitation(req.rpcId)
            stagingAccumulator?.removePendingElicitation(req.rpcId)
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
            stagingAccumulator = null
            liveAccumulator.replaying = false
            liveAccumulator.markDisconnected()
            _state.value = liveAccumulator.snapshot()
        }
        val waiters = pending.values.toList()
        pending.clear()
        for (w in waiters) {
            w.completeExceptionally(cause)
        }
        runCatching { stream.close() }
        scope.cancel()
        runCatching { onClosed?.invoke(cause) }
    }

    override fun close() {
        closed.set(true)
        readerJob.cancel()
        closeInternal(IOException("ACP client closed"))
    }

    companion object {
        const val MAX_LINE_BYTES = 32 * 1024 * 1024
        const val BUSY_ERROR_CODE = -32003
        private const val NEWLINE: Byte = 0x0A
        private const val CR: Byte = 0x0D
        private const val STATE_EMIT_THROTTLE_MS = 40L
        private const val CONTROL_TIMEOUT_MS = 20_000L
        private const val SESSION_TIMEOUT_MS = 60_000L

        internal fun extractRequestId(params: JSONObject): Any? {
            for (key in listOf("requestId", "request_id", "id")) {
                if (params.has(key) && !params.isNull(key)) {
                    val v = params.opt(key)
                    if (v != null && v != JSONObject.NULL) return v
                }
            }
            return null
        }

        suspend fun attach(
            link: HostLink,
            keeper: KeeperSummary,
            sessionIdOverride: String? = null,
            meta: JSONObject? = null,
            onClosed: ((Throwable) -> Unit)? = null,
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
            val client = AcpClient(stream, keeper.id, initial, onClosed = onClosed)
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
                                isAlreadyRunning && (e.code == BUSY_ERROR_CODE || keeper.turnActive) -> {
                                    // Agent is mid-turn on an already-running keeper: do NOT call resumeSession
                                    // (which could disrupt the live turn); keep stream attached for live updates.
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
                    } else if (!(isAlreadyRunning && keeper.turnActive)) {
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
