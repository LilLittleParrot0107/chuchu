package com.jossephus.chuchu.service.hostwire

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class HerdrPane(
    val paneId: String,
    val title: String,
    val cwd: String,
    val agent: String,
    val status: String,
    val sessionName: String,
)

class HostHerdrService(
    private val link: HostLink,
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val openMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()

    @Volatile private var stream: HostStream? = null
    @Volatile private var readerJob: Job? = null
    @Volatile private var readyDeferred: CompletableDeferred<Unit>? = null

    suspend fun listPanes(): List<HerdrPane> {
        val response = rpc("pane.list", JSONObject())
        return parsePaneListResponse(response)
    }

    suspend fun readPane(paneId: String, lines: Int = 80): String {
        val params =
            JSONObject()
                .put("pane_id", paneId)
                .put("lines", lines)
        val response = rpc("pane.read", params)
        return parseReadResponse(response)
    }

    suspend fun sendKeys(paneId: String, text: String) {
        val params =
            JSONObject()
                .put("pane_id", paneId)
                .put("text", text)
        rpc("pane.send_keys", params)
    }

    internal suspend fun rpc(method: String, params: JSONObject = JSONObject()): JSONObject {
        val activeStream = ensureStream()
        val id = nextId.getAndIncrement().toString()
        val deferred = CompletableDeferred<JSONObject>()
        pending[id] = deferred

        if (closed.get()) {
            pending.remove(id)
            throw IOException("HostHerdrService is closed")
        }

        val req =
            JSONObject()
                .put("id", id)
                .put("method", method)
                .put("params", params)

        try {
            activeStream.sendMsg(req)
        } catch (t: Throwable) {
            pending.remove(id)
            throw t
        }

        val response =
            try {
                withTimeout(15_000L) { deferred.await() }
            } catch (t: Throwable) {
                pending.remove(id)
                throw t
            }
        val err = response.optJSONObject("error")
        if (err != null) {
            throw HostWireException(
                code = err.optString("code", "herdr_error"),
                message = err.optString("message", "herdr RPC $method failed"),
                retryable = err.optBoolean("retryable", false),
            )
        }
        return response
    }

    private suspend fun ensureStream(): HostStream {
        if (closed.get()) {
            throw IOException("HostHerdrService is closed")
        }
        val existingStream = stream
        val existingReady = readyDeferred
        if (existingStream != null && existingReady != null && readerJob?.isActive == true) {
            awaitReady(existingStream, existingReady)
            return existingStream
        }

        val readyToAwait: CompletableDeferred<Unit>
        val openedStream: HostStream
        openMutex.withLock {
            if (closed.get()) {
                throw IOException("HostHerdrService is closed")
            }
            val currentStream = stream
            val currentReady = readyDeferred
            if (currentStream != null && currentReady != null && readerJob?.isActive == true) {
                openedStream = currentStream
                readyToAwait = currentReady
            } else {
                // Clean up any dead prior stream state before reopening.
                readerJob?.cancel()
                stream?.close()

                val args =
                    JSONObject()
                        .put("session", "default")
                        .put("socket", JSONObject.NULL)
                val newStream = link.openStream("herdr", "mux", args)
                val newReady = CompletableDeferred<Unit>()
                stream = newStream
                readyDeferred = newReady
                openedStream = newStream
                readyToAwait = newReady
                readerJob = scope.launch { runReader(newStream, newReady) }
            }
        }
        awaitReady(openedStream, readyToAwait)
        return openedStream
    }

    private suspend fun awaitReady(
        targetStream: HostStream,
        targetReady: CompletableDeferred<Unit>,
    ) {
        try {
            withTimeout(READY_TIMEOUT_MS) {
                targetReady.await()
            }
        } catch (_: TimeoutCancellationException) {
            val err = HostWireException("timeout", "Timed out waiting for herdr.mux ready", retryable = true)
            if (!targetReady.isCompleted) {
                targetReady.completeExceptionally(err)
            }
            if (stream === targetStream) {
                stream = null
                readyDeferred = null
                readerJob?.cancel()
                readerJob = null
            }
            runCatching { targetStream.close() }
            throw err
        }
    }

    private suspend fun runReader(activeStream: HostStream, ready: CompletableDeferred<Unit>) {
        var failure: Throwable? = null
        try {
            for (event in activeStream.incoming) {
                when (event) {
                    is HostStreamEvent.Msg -> {
                        val json = event.json
                        if (!ready.isCompleted && json.optBoolean("ready", false)) {
                            ready.complete(Unit)
                            if (!json.has("id")) continue
                        }
                        val id = extractId(json)
                        if (id != null) {
                            pending.remove(id)?.complete(json)
                        }
                    }
                    is HostStreamEvent.End -> {
                        val err = HostLink.parseEndError(event.json)
                        failure = err ?: IOException("herdr.mux stream ended")
                        break
                    }
                    is HostStreamEvent.Data, is HostStreamEvent.MsgArray -> Unit
                }
            }
        } catch (t: Throwable) {
            failure = t
        } finally {
            val cause = failure ?: IOException("herdr.mux stream closed")
            if (!ready.isCompleted) {
                ready.completeExceptionally(cause)
            }
            if (stream === activeStream) {
                stream = null
                readyDeferred = null
                failAllPending(cause)
            }
            runCatching { activeStream.close() }
        }
    }

    private fun failAllPending(cause: Throwable) {
        val entries = pending.entries.toList()
        pending.clear()
        for (entry in entries) {
            entry.value.completeExceptionally(cause)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val cause = IOException("HostHerdrService closed")
        readyDeferred?.let { if (!it.isCompleted) it.completeExceptionally(cause) }
        failAllPending(cause)
        readerJob?.cancel()
        readerJob = null
        stream?.let { runCatching { it.close() } }
        stream = null
        scope.cancel()
    }

    internal companion object {
        private const val READY_TIMEOUT_MS = 15_000L

        private fun extractId(json: JSONObject): String? {
            if (!json.has("id") || json.isNull("id")) return null
            return json.opt("id")?.toString()?.takeIf { it.isNotEmpty() }
        }

        fun parsePaneListResponse(response: JSONObject): List<HerdrPane> {
            val panesArray =
                when (val result = response.opt("result")) {
                    is JSONArray -> result
                    is JSONObject ->
                        result.optJSONArray("panes")
                            ?: result.optJSONArray("items")
                            ?: JSONArray()
                    else -> response.optJSONArray("panes") ?: JSONArray()
                }
            val out = ArrayList<HerdrPane>(panesArray.length())
            for (i in 0 until panesArray.length()) {
                val obj = panesArray.optJSONObject(i) ?: continue
                out.add(parsePane(obj))
            }
            return out
        }

        fun parsePane(obj: JSONObject): HerdrPane {
            val paneId = obj.optString("pane_id", obj.optString("id", ""))
            val title = obj.optString("title", "")
            val cwd = obj.optString("cwd", "")
            val agent = obj.optString("agent", "")
            val status = obj.optString("agent_status", obj.optString("status", ""))
            val sessionName = obj.optString("session_name", obj.optString("session", ""))
            return HerdrPane(
                paneId = paneId,
                title = title,
                cwd = cwd,
                agent = agent,
                status = status,
                sessionName = sessionName,
            )
        }

        fun parseReadResponse(response: JSONObject): String {
            return when (val result = response.opt("result")) {
                is String -> result
                is JSONObject ->
                    when {
                        result.has("text") && !result.isNull("text") -> result.optString("text", "")
                        result.has("content") && !result.isNull("content") -> result.optString("content", "")
                        result.has("output") && !result.isNull("output") -> result.optString("output", "")
                        result.optJSONArray("lines") != null -> {
                            val arr = result.optJSONArray("lines")!!
                            buildString {
                                for (i in 0 until arr.length()) {
                                    if (i > 0) append('\n')
                                    append(arr.optString(i, ""))
                                }
                            }
                        }
                        else -> ""
                    }
                else -> response.optString("text", "")
            }
        }
    }
}
