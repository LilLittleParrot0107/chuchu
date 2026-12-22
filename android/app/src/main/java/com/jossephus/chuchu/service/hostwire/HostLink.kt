package com.jossephus.chuchu.service.hostwire

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

data class HostInfo(
    val version: String,
    val os: String,
    val arch: String,
    val home: String,
    val hostname: String,
    val user: String,
)

data class HostLimits(
    val maxMsg: Int = HostWireCodec.MAX_PAYLOAD,
    val maxData: Int = HostWireCodec.MAX_DATA,
    val window: Int = HostWireCodec.DEFAULT_WINDOW,
    val maxStreams: Int = 64,
)

sealed interface HostStreamEvent {
    data class Msg(val json: JSONObject) : HostStreamEvent
    data class MsgArray(val array: JSONArray) : HostStreamEvent
    data class Data(val bytes: ByteArray) : HostStreamEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Data) return false
            return bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = bytes.contentHashCode()
    }
    data class End(val json: JSONObject) : HostStreamEvent
}

class HostStream internal constructor(
    val id: Int,
    private val link: HostLink,
    internal val zctx: Boolean,
    private val maxData: Int,
    initialSendCredit: Int,
) : Closeable {
    internal val channel = Channel<HostStreamEvent>(Channel.UNLIMITED)
    val incoming: ReceiveChannel<HostStreamEvent> get() = channel

    internal val sendZctx: StreamZlibContext? = if (zctx) StreamZlibContext() else null
    internal val recvZctx: StreamZlibContext? = if (zctx) StreamZlibContext() else null

    private val sendLock = Any()
    private var sendClosed = false
    private val creditLock = Any()
    private var sendCredit = initialSendCredit
    private val creditWaiters = ArrayDeque<CompletableDeferred<Int>>()
    private var recvConsumed = 0
    private val closedFlag = AtomicBoolean(false)

    internal fun onCredit(delta: Int) {
        if (delta <= 0) return
        val toWake: List<CompletableDeferred<Int>>
        synchronized(creditLock) {
            sendCredit += delta
            if (creditWaiters.isEmpty()) return
            toWake = ArrayList(creditWaiters.size)
            while (sendCredit > 0 && creditWaiters.isNotEmpty()) {
                toWake.add(creditWaiters.removeFirst())
            }
        }
        for (waiter in toWake) {
            waiter.complete(sendCredit)
        }
    }

    private fun adjustSendCredit(delta: Int) {
        when {
            delta > 0 -> onCredit(delta)
            delta < 0 -> synchronized(creditLock) { sendCredit += delta }
        }
    }

    internal fun consumeRecvBytes(count: Int, window: Int): Int {
        synchronized(creditLock) {
            recvConsumed += count
            if (recvConsumed >= window / 2) {
                val grant = recvConsumed
                recvConsumed = 0
                return grant
            }
            return 0
        }
    }

    internal fun failWaiters(cause: Throwable) {
        val toFail: List<CompletableDeferred<Int>>
        synchronized(creditLock) {
            toFail = creditWaiters.toList()
            creditWaiters.clear()
        }
        for (w in toFail) {
            w.completeExceptionally(cause)
        }
    }

    internal fun closeZctx() {
        synchronized(sendLock) {
            sendClosed = true
            sendZctx?.close()
        }
        recvZctx?.close()
    }

    suspend fun sendMsg(json: JSONObject) {
        if (closedFlag.get() || link.isClosed) {
            throw HostWireException("closed", "Stream $id is closed")
        }
        val payload = json.toString().toByteArray(Charsets.UTF_8)
        val grant = awaitSendCredit(maxOf(1, payload.size))
        val wirePayloadLen =
            try {
                encodeAndEnqueue(FrameKind.MSG, payload, useZctx = true, allowDeflate = true)
            } catch (t: Throwable) {
                onCredit(grant)
                throw t
            }
        adjustSendCredit(grant - wirePayloadLen)
    }

    suspend fun sendData(bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            if (closedFlag.get() || link.isClosed) {
                throw HostWireException("closed", "Stream $id is closed")
            }
            val grant = awaitSendCredit(minOf(maxData, bytes.size - offset))
            val end = offset + grant
            val chunk = if (offset == 0 && end == bytes.size) bytes else bytes.copyOfRange(offset, end)
            val wirePayloadLen =
                try {
                    encodeAndEnqueue(FrameKind.DATA, chunk, useZctx = true, allowDeflate = true)
                } catch (t: Throwable) {
                    onCredit(grant)
                    throw t
                }
            adjustSendCredit(grant - wirePayloadLen)
            offset = end
        }
    }

    private fun encodeAndEnqueue(
        kind: FrameKind,
        payload: ByteArray,
        useZctx: Boolean,
        allowDeflate: Boolean,
    ): Int {
        val frame: ByteArray
        synchronized(sendLock) {
            if (sendClosed || link.isClosed) {
                throw HostWireException("closed", "Stream $id is closed")
            }
            val ctx = if (useZctx) sendZctx else null
            frame = HostWireCodec.encode(kind, id, payload, zctx = ctx, allowDeflate = allowDeflate)
            link.enqueueEncoded(frame)
        }
        return frame.size - HostWireCodec.HEADER_BYTES
    }

    private suspend fun awaitSendCredit(want: Int): Int {
        while (true) {
            val waiter: CompletableDeferred<Int>
            synchronized(creditLock) {
                if (sendCredit > 0) {
                    val take = minOf(want, sendCredit)
                    sendCredit -= take
                    return take
                }
                waiter = CompletableDeferred()
                creditWaiters.addLast(waiter)
            }
            waiter.await()
        }
    }

    fun end(json: JSONObject = JSONObject()) {
        if (!closedFlag.compareAndSet(false, true)) return
        val payload = json.toString().toByteArray(Charsets.UTF_8)
        synchronized(sendLock) {
            if (!sendClosed && !link.isClosed) {
                val frame = HostWireCodec.encode(FrameKind.END, id, payload, zctx = sendZctx, allowDeflate = true)
                link.enqueueEncoded(frame)
            }
            sendClosed = true
            sendZctx?.close()
        }
    }

    fun reset(code: String = "cancelled", message: String = "stream reset") {
        if (!closedFlag.compareAndSet(false, true)) return
        val payload =
            JSONObject()
                .put("code", code)
                .put("message", message)
                .toString()
                .toByteArray(Charsets.UTF_8)
        synchronized(sendLock) {
            sendClosed = true
            sendZctx?.close()
            if (!link.isClosed) {
                val frame = HostWireCodec.encode(FrameKind.RESET, id, payload, zctx = null, allowDeflate = false)
                link.enqueueEncoded(frame)
            }
        }
        val err = HostWireException(code, message)
        failWaiters(err)
        channel.close(err)
        link.removeStream(id)
    }

    override fun close() {
        reset("cancelled", "stream closed by client")
    }
}

/**
 * Full-duplex multiplexed client for `herdr-host` hostwire/1 protocol.
 *
 * All [HostWireTransport.read], [HostWireTransport.write], and [HostWireTransport.waitReadable]
 * calls execute on a single dedicated coroutine dispatcher so non-thread-safe transports
 * (libssh2 via [NativeSshService]) are never touched concurrently.
 */
class HostLink(
    private val transport: HostWireTransport,
    private val clientName: String = "kohi",
    private val clientVersion: String = "1.62",
    private val onClosed: ((Throwable) -> Unit)? = null,
    private val herdrSession: String = "default",
    private val herdrSocket: String? = null,
) : Closeable {
    private val dispatcher =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "chuchu-hostwire-io").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    private val ioScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val writeQueue = ConcurrentLinkedQueue<ByteArray>()
    private val nextStreamId = AtomicInteger(1)
    private val streams = ConcurrentHashMap<Int, HostStream>()
    private val closed = AtomicBoolean(false)
    private val helloDeferred = CompletableDeferred<Unit>()
    private var ioJob: Job? = null

    @Volatile var hostInfo: HostInfo? = null
        private set

    @Volatile var limits: HostLimits = HostLimits()
        private set

    @Volatile var services: Set<String> = emptySet()
        private set

    val isClosed: Boolean
        get() = closed.get()

    suspend fun connect() {
        if (ioJob != null) {
            helloDeferred.await()
            return
        }
        ioJob = ioScope.launch { runIoLoop() }
        helloDeferred.await()
    }

    suspend fun call(
        svc: String,
        method: String,
        args: JSONObject = JSONObject(),
    ): JSONObject {
        val raw = callRaw(svc, method, args)
        return when (raw) {
            is JSONObject -> raw
            null -> JSONObject()
            else -> throw HostWireException("protocol", "Expected JSON object from $svc.$method, got ${raw::class.simpleName}")
        }
    }

    suspend fun callArray(
        svc: String,
        method: String,
        args: JSONObject = JSONObject(),
    ): JSONArray {
        val raw = callRaw(svc, method, args)
        return when (raw) {
            is JSONArray -> raw
            null -> JSONArray()
            else -> throw HostWireException("protocol", "Expected JSON array from $svc.$method, got ${raw::class.simpleName}")
        }
    }

    suspend fun callRaw(
        svc: String,
        method: String,
        args: JSONObject = JSONObject(),
    ): Any? {
        val stream = openStream(svc, method, args, zctx = false)
        var result: Any? = null
        for (event in stream.incoming) {
            when (event) {
                is HostStreamEvent.Msg -> result = event.json
                is HostStreamEvent.MsgArray -> result = event.array
                is HostStreamEvent.End -> {
                    checkEndError(event.json)
                    if (result == null && event.json.length() > 0) {
                        result = event.json
                    }
                    return result
                }
                is HostStreamEvent.Data -> Unit
            }
        }
        return result
    }

    suspend fun openStream(
        svc: String,
        method: String,
        args: JSONObject = JSONObject(),
        zctx: Boolean = false,
    ): HostStream {
        ensureOpen()
        val id = nextStreamId.getAndAdd(2)
        val maxData =
            if (zctx) minOf(limits.maxData, HostWireCodec.MAX_DATA_ZCTX)
            else minOf(limits.maxData, HostWireCodec.MAX_DATA)
        val stream = HostStream(id, this, zctx, maxData, limits.window)
        streams[id] = stream

        val openJson =
            JSONObject()
                .put("svc", svc)
                .put("method", method)
                .put("args", args)
        if (zctx) {
            openJson.put("zctx", true)
        }
        val payload = openJson.toString().toByteArray(Charsets.UTF_8)
        enqueueFrame(FrameKind.OPEN, id, payload, zctx = null, allowDeflate = true)
        return stream
    }

    internal fun enqueueFrame(
        kind: FrameKind,
        streamId: Int,
        payload: ByteArray,
        zctx: StreamZlibContext?,
        allowDeflate: Boolean = true,
    ) {
        if (closed.get()) {
            throw HostWireException("closed", "HostLink is closed")
        }
        val frame = HostWireCodec.encode(kind, streamId, payload, zctx = zctx, allowDeflate = allowDeflate)
        writeQueue.add(frame)
        transport.wake()
    }

    internal fun enqueueEncoded(frame: ByteArray) {
        if (closed.get()) return
        writeQueue.add(frame)
        transport.wake()
    }

    internal fun removeStream(id: Int) {
        streams.remove(id)?.closeZctx()
    }

    private fun ensureOpen() {
        if (closed.get()) throw HostWireException("closed", "HostLink is closed")
    }

    private suspend fun runIoLoop() {
        val readBuf = ByteArrayOutputStream(32 * 1024)
        var magicFound = false
        var failure: Throwable? = null

        try {
            // Send HELLO immediately? No: wait for host's magic first so login-shell noise
            // doesn't race and match hostwire/1 spec.
            while (!closed.get()) {
                // 1. Drain outgoing queue first so writes are never delayed by poll().
                while (!closed.get()) {
                    val out = writeQueue.poll() ?: break
                    transport.write(out)
                }

                // 2. Read available bytes.
                val chunk = transport.read(32 * 1024)
                if (chunk == null) {
                    failure = HostWireException("eof", "herdr-host closed connection", retryable = true)
                    break
                }
                if (chunk.isNotEmpty()) {
                    readBuf.write(chunk)
                    var bytes = readBuf.toByteArray()
                    var consumed = 0

                    if (!magicFound) {
                        val magicEnd = HostWireCodec.findMagicEnd(bytes)
                        if (magicEnd >= 0) {
                            magicFound = true
                            consumed = magicEnd
                            sendHello()
                        } else {
                            continue
                        }
                    }

                    while (consumed < bytes.size) {
                        val slice = if (consumed == 0) bytes else bytes.copyOfRange(consumed, bytes.size)
                        val decoded =
                            HostWireCodec.decodeFrame(slice, slice.size) { streamId ->
                                streams[streamId]?.recvZctx
                            } ?: break
                        consumed += decoded.second
                        handleFrame(decoded.first)
                    }

                    if (consumed > 0) {
                        val remaining = bytes.size - consumed
                        readBuf.reset()
                        if (remaining > 0) {
                            readBuf.write(bytes, consumed, remaining)
                        }
                    }
                    continue
                }

                // 3. Flush any frames queued while handling incoming frames.
                if (writeQueue.isNotEmpty()) continue

                // 4. Sleep until readable, woken, or timeout.
                val waitResult = transport.waitReadable(IDLE_POLL_MS)
                if (waitResult == -1) {
                    failure = HostWireException("eof", "herdr-host transport disconnected", retryable = true)
                    break
                }
            }
        } catch (t: Throwable) {
            failure = t
        } finally {
            closeInternal(failure ?: HostWireException("closed", "HostLink closed"))
            dispatcher.close()
        }
    }

    private fun sendHello() {
        val herdrObj =
            JSONObject()
                .put("session", herdrSession)
                .put("socket", herdrSocket ?: JSONObject.NULL)
        val hello =
            JSONObject()
                .put("proto", 1)
                .put(
                    "client",
                    JSONObject()
                        .put("name", clientName)
                        .put("version", clientVersion),
                )
                .put("herdr", herdrObj)
        val encoded = HostWireCodec.encode(FrameKind.HELLO, 0, hello.toString().toByteArray(Charsets.UTF_8), allowDeflate = false)
        enqueueEncoded(encoded)
    }

    private fun handleFrame(frame: HostFrame) {
        when (frame.kind) {
            FrameKind.HELLO -> handleHello(frame.payload)
            FrameKind.MSG -> handleMsg(frame.streamId, frame.payload, frame.wirePayloadLen)
            FrameKind.DATA -> handleData(frame.streamId, frame.payload, frame.wirePayloadLen)
            FrameKind.CREDIT -> {
                val delta = HostWireCodec.decodeCredit(frame.payload)
                streams[frame.streamId]?.onCredit(delta)
            }
            FrameKind.END -> handleEnd(frame.streamId, frame.payload)
            FrameKind.RESET -> handleReset(frame.streamId, frame.payload)
            FrameKind.OPEN -> Unit
        }
    }

    private fun handleHello(payload: ByteArray) {
        val json = JSONObject(payload.toString(Charsets.UTF_8))
        val host = json.optJSONObject("host") ?: JSONObject()
        hostInfo =
            HostInfo(
                version = host.optString("version"),
                os = host.optString("os"),
                arch = host.optString("arch"),
                home = host.optString("home"),
                hostname = host.optString("hostname"),
                user = host.optString("user"),
            )
        val lim = json.optJSONObject("limits")
        limits =
            if (lim != null) {
                HostLimits(
                    maxMsg = lim.optInt("max_msg", HostWireCodec.MAX_PAYLOAD),
                    maxData = lim.optInt("max_data", HostWireCodec.MAX_DATA),
                    window = lim.optInt("window", HostWireCodec.DEFAULT_WINDOW),
                    maxStreams = lim.optInt("max_streams", 64),
                )
            } else {
                HostLimits()
            }
        val svcSet = LinkedHashSet<String>()
        when (val svcNode = json.opt("services")) {
            is JSONObject -> {
                val keys = svcNode.keys()
                while (keys.hasNext()) {
                    val name = keys.next()
                    val entry = svcNode.optJSONObject(name)
                    if (entry == null || entry.optBoolean("available", true)) {
                        svcSet.add(name)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until svcNode.length()) {
                    val name = svcNode.optString(i)
                    if (name.isNotEmpty()) svcSet.add(name)
                }
            }
        }
        services = svcSet
        helloDeferred.complete(Unit)
    }

    private fun handleMsg(streamId: Int, payload: ByteArray, wirePayloadLen: Int) {
        val stream = streams[streamId] ?: return
        val text = payload.toString(Charsets.UTF_8).trim()
        if (text.isNotEmpty()) {
            val value = JSONTokener(text).nextValue()
            when (value) {
                is JSONObject -> stream.channel.trySend(HostStreamEvent.Msg(value))
                is JSONArray -> stream.channel.trySend(HostStreamEvent.MsgArray(value))
            }
        }
        val grant = stream.consumeRecvBytes(wirePayloadLen, limits.window)
        if (grant > 0) {
            enqueueEncoded(HostWireCodec.encodeCredit(streamId, grant))
        }
    }

    private fun handleData(streamId: Int, payload: ByteArray, wirePayloadLen: Int) {
        val stream = streams[streamId] ?: return
        stream.channel.trySend(HostStreamEvent.Data(payload))
        val grant = stream.consumeRecvBytes(wirePayloadLen, limits.window)
        if (grant > 0) {
            enqueueEncoded(HostWireCodec.encodeCredit(streamId, grant))
        }
    }

    private fun handleEnd(streamId: Int, payload: ByteArray) {
        val stream = streams.remove(streamId) ?: return
        val text = payload.toString(Charsets.UTF_8).trim()
        val json = if (text.isEmpty()) JSONObject() else JSONObject(text)
        stream.closeZctx()
        val err = parseEndError(json)
        if (err != null) {
            stream.failWaiters(err)
            stream.channel.trySend(HostStreamEvent.End(json))
            stream.channel.close()
        } else {
            stream.failWaiters(HostWireException("eof", "Stream $streamId ended"))
            stream.channel.trySend(HostStreamEvent.End(json))
            stream.channel.close()
        }
    }

    private fun handleReset(streamId: Int, payload: ByteArray) {
        val stream = streams.remove(streamId) ?: return
        stream.closeZctx()
        val text = payload.toString(Charsets.UTF_8).trim()
        val json = if (text.isEmpty()) JSONObject() else runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
        val errObj = json.optJSONObject("error") ?: json
        val ex =
            HostWireException(
                code = errObj.optString("code", "reset"),
                message = errObj.optString("message", "Stream $streamId reset"),
                retryable = errObj.optBoolean("retryable", false),
            )
        stream.failWaiters(ex)
        stream.channel.close(ex)
    }

    private val closeNotified = AtomicBoolean(false)

    private fun closeInternal(cause: Throwable) {
        closed.set(true)
        if (!helloDeferred.isCompleted) {
            helloDeferred.completeExceptionally(cause)
        }
        val active = streams.values.toList()
        streams.clear()
        for (stream in active) {
            stream.closeZctx()
            stream.failWaiters(cause)
            stream.channel.close(cause)
        }
        runCatching { transport.close() }
        ioScope.cancel()
        if (ioJob == null) {
            dispatcher.close()
        }
        if (closeNotified.compareAndSet(false, true)) {
            runCatching { onClosed?.invoke(cause) }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        transport.wake()
        closeInternal(HostWireException("closed", "HostLink closed"))
    }

    companion object {
        private const val IDLE_POLL_MS = 10_000

        fun parseEndError(endJson: JSONObject): HostWireException? {
            val err = endJson.optJSONObject("error") ?: return null
            return HostWireException(
                code = err.optString("code", "error"),
                message = err.optString("message", "hostwire error"),
                retryable = err.optBoolean("retryable", false),
            )
        }

        fun checkEndError(endJson: JSONObject) {
            parseEndError(endJson)?.let { throw it }
        }
    }
}
