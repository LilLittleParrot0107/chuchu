package com.jossephus.chuchu.service.ssh

import com.jossephus.chuchu.model.AuthMethod
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

class NativeSshService(
    private val bridge: NativeSshBridge = NativeSshBridge(),
    private val hostKeyPolicy: HostKeyPolicy,
    private val dialer: SocketDialer = SocketDialer.Direct,
) : Closeable {
    private companion object {
        // Absolute in-memory ceiling; callers request 16/32 MiB, so this is the effective download limit.
        private const val MAX_SFTP_READ_BYTES = 4 * 1024 * 1024
    }

    private fun passwordAuthErrorMessage(nativeError: String?): String {
        if (nativeError.isNullOrBlank()) return "Native SSH password auth failed"
        if (nativeError.contains("Keyboard-interactive auth failed", ignoreCase = true)) {
            return "$nativeError. Server-side password authentication may be disabled for this endpoint (for example Tailscale SSH or sshd Match rules on tailnet addresses)."
        }
        return nativeError
    }

    private object Ipc {
        private const val VERSION: Byte = 1
        private const val TAG_WRITE: Byte = 1
        private const val TAG_READ: Byte = 2
        private const val TAG_ACK: Byte = 100.toByte()
        private const val TAG_DATA: Byte = 101.toByte()
        private const val TAG_ERROR: Byte = 255.toByte()
        private const val HEADER_SIZE = 6

        fun encodeWrite(data: ByteArray): ByteArray {
            val frame = ByteArray(HEADER_SIZE + data.size)
            val buffer = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put(VERSION)
            buffer.put(TAG_WRITE)
            buffer.putInt(data.size)
            if (data.isNotEmpty()) {
                buffer.put(data)
            }
            return frame
        }

        fun encodeRead(maxBytes: Int): ByteArray {
            val payload =
                ByteBuffer.allocate(4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(maxBytes.coerceAtLeast(1))
                    .array()
            val frame = ByteArray(HEADER_SIZE + payload.size)
            val buffer = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put(VERSION)
            buffer.put(TAG_READ)
            buffer.putInt(payload.size)
            buffer.put(payload)
            return frame
        }

        data class DecodedFrame(val tag: Byte, val payload: ByteArray)

        fun decode(frame: ByteArray): DecodedFrame {
            require(frame.size >= HEADER_SIZE) { "Invalid IPC response" }
            val buffer = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
            val version = buffer.get()
            require(version == VERSION) { "Unsupported IPC version: $version" }
            val tag = buffer.get()
            val len = buffer.int
            require(len >= 0) { "Invalid IPC payload length" }
            require(frame.size == HEADER_SIZE + len) { "Truncated IPC response" }
            val payload = ByteArray(len)
            if (len > 0) {
                buffer.get(payload)
            }
            return DecodedFrame(tag, payload)
        }

        fun parseAckWritten(payload: ByteArray): Int {
            require(payload.size == 4) { "Invalid ACK payload" }
            return ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).int
        }

        fun parseError(payload: ByteArray): String {
            if (payload.isEmpty()) return "Native IPC error"
            return payload.toString(Charsets.UTF_8)
        }

        val tagAck: Byte
            get() = TAG_ACK

        val tagData: Byte
            get() = TAG_DATA

        val tagError: Byte
            get() = TAG_ERROR
    }

    @Volatile private var handle: Long = 0L
    // abortConnect() chay tu thread khac (UI) trong luc close() co the dang huy handle
    // tren dispatcher cua session: khoa chung de khong dua handle da free vao native.
    private val handleLock = Any()

    fun isAvailable(): Boolean = bridge.isLoaded()

    suspend fun connect(
        host: String,
        port: Int,
        username: String,
        authMethod: AuthMethod = AuthMethod.Password,
        password: String,
        publicKeyOpenSsh: String = "",
        privateKeyPem: String = "",
        keyPassphrase: String = "",
        direct: Boolean = false,
    ) {
        require(bridge.isLoaded()) { "Native SSH unavailable: ${bridge.nativeStatus()}" }
        close()
        handle = bridge.nativeCreateSession()
        check(handle != 0L) { "Failed to create native SSH session" }

        if (!openConnection(handle, host, port, username, direct)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SSH connect failed"
            )
        }

        val algorithm =
            bridge.nativeGetHostKeyAlgorithm(handle)
                ?: throw IllegalStateException("Missing server host key algorithm")
        val keyBytes =
            bridge.nativeGetHostKey(handle)
                ?: throw IllegalStateException("Missing server host key")
        if (!hostKeyPolicy.verify(host, port, algorithm, keyBytes)) {
            throw IllegalStateException("Host key rejected")
        }

        when (authMethod) {
            AuthMethod.None -> {
                if (!bridge.nativeAuthenticateNone(handle)) {
                    throw IllegalStateException(
                        bridge.nativeGetLastError(handle)
                            ?: "Server did not accept none authentication"
                    )
                }
            }
            AuthMethod.Password -> {
                if (!bridge.nativeAuthenticatePassword(handle, password)) {
                    throw IllegalStateException(
                        passwordAuthErrorMessage(bridge.nativeGetLastError(handle))
                    )
                }
            }
            AuthMethod.Key -> {
                val normalizedKey = normalizePemPrivateKey(privateKeyPem)
                check(normalizedKey.isNotBlank()) { "Missing in-app private key for key auth" }
                val ok =
                    bridge.nativeAuthenticatePublicKeyMemory(
                        handle,
                        publicKeyOpenSsh.ifBlank { null },
                        normalizedKey,
                        null,
                    )
                if (!ok) {
                    throw IllegalStateException(
                        bridge.nativeGetLastError(handle) ?: "Native SSH public key auth failed"
                    )
                }
            }
            AuthMethod.KeyWithPassphrase -> {
                val normalizedKey = normalizePemPrivateKey(privateKeyPem)
                check(normalizedKey.isNotBlank()) { "Missing in-app private key for key auth" }
                check(keyPassphrase.isNotBlank()) {
                    "Missing key passphrase for encrypted private key"
                }
                val ok =
                    bridge.nativeAuthenticatePublicKeyMemory(
                        handle,
                        publicKeyOpenSsh.ifBlank { null },
                        normalizedKey,
                        keyPassphrase,
                    )
                if (!ok) {
                    val nativeError = bridge.nativeGetLastError(handle)
                    val hint =
                        if (
                            nativeError?.contains("Callback returned error", ignoreCase = true) ==
                                true ||
                                nativeError?.contains(
                                    "Public key memory auth failed",
                                    ignoreCase = true,
                                ) == true
                        ) {
                            "Encrypted key authentication failed. Verify you entered the key passphrase (not the server account password)."
                        } else {
                            null
                        }
                    throw IllegalStateException(
                        hint ?: nativeError ?: "Native SSH public key auth failed"
                    )
                }
            }
        }
    }

    fun openShell(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeOpenShell(handle, cols, rows, widthPx, heightPx, "xterm-ghostty")) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SSH shell open failed"
            )
        }
    }

    fun openExec(command: String): Boolean {
        check(handle != 0L) { "Not connected" }
        return bridge.nativeOpenExec(handle, command)
    }

    fun openExecPty(command: String, cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeOpenExecPty(handle, command, cols, rows, widthPx, heightPx, "xterm-ghostty")) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SSH exec PTY open failed"
            )
        }
    }

    fun isChannelEof(): Boolean {
        if (handle == 0L) return true
        return bridge.nativeChannelEof(handle)
    }

    fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        if (handle == 0L) return
        if (!bridge.nativeResize(handle, cols, rows, widthPx, heightPx)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SSH resize failed"
            )
        }
    }

    /**
     * suspend + delay thay vì Thread.sleep(4)×64: hàm này chạy trên dispatcher đơn
     * luồng của session, ngay trong read-loop (flushPtyWrites). Cửa sổ SSH đầy
     * (remote `less`, ngưng đọc) từng ghim thread 256ms rồi ném "stalled" → mất
     * kết nối vì backpressure thoáng qua. Ngưỡng stall giờ theo THỜI GIAN
     * ([WRITE_STALL_MS]) — kết nối chết thật mới báo lỗi (audit 4/9 P13).
     */
    suspend fun write(data: ByteArray) {
        if (handle == 0L || data.isEmpty()) return
        var offset = 0
        var stalledSinceMs = -1L
        while (offset < data.size) {
            val chunk = if (offset == 0) data else data.copyOfRange(offset, data.size)
            val response =
                bridge.nativeIpcExchange(handle, Ipc.encodeWrite(chunk))
                    ?: throw IllegalStateException(
                        bridge.nativeGetLastError(handle) ?: "Native SSH write failed"
                    )
            val decoded = Ipc.decode(response)
            val written =
                when (decoded.tag) {
                    Ipc.tagAck -> Ipc.parseAckWritten(decoded.payload)
                    Ipc.tagError -> throw IllegalStateException(Ipc.parseError(decoded.payload))
                    else ->
                        throw IllegalStateException(
                            "Unexpected IPC write response tag: ${decoded.tag}"
                        )
                }
            if (written == 0) {
                val now = System.currentTimeMillis()
                if (stalledSinceMs < 0) stalledSinceMs = now
                if (now - stalledSinceMs > WRITE_STALL_MS) {
                    throw IllegalStateException("Native SSH write stalled")
                }
                kotlinx.coroutines.delay(4)
                continue
            }
            val remaining = data.size - offset
            if (written < 0 || written > remaining) {
                throw IllegalStateException(
                    "Invalid native SSH ACK size: $written (remaining=$remaining)"
                )
            }
            stalledSinceMs = -1L
            offset += written
        }
    }

    /** Ngủ tới khi socket có data / bị wake / hết giờ — xem NativeSshBridge.nativeWaitReadable. */
    fun waitReadable(timeoutMs: Int): Int = if (handle == 0L) -1 else bridge.nativeWaitReadable(handle, timeoutMs)

    fun wake() { if (handle != 0L) bridge.nativeWake(handle) }

    /**
     * Huy cu connect dang cho (9/9): poll cua TCP connect / handshake / auth / mo kenh
     * ben native nghe ong wake, tra ve ngay voi loi "Connection cancelled". Khong co
     * connect dang cho (handle rong hoac da qua pha noi) thi la no-op.
     */
    fun abortConnect() {
        synchronized(handleLock) { if (handle != 0L) bridge.nativeAbortConnect(handle) }
    }

    fun read(maxBytes: Int = 8192): ByteArray? {
        if (handle == 0L) return null
        val response = bridge.nativeIpcExchange(handle, Ipc.encodeRead(maxBytes)) ?: return null
        val decoded = Ipc.decode(response)
        return when (decoded.tag) {
            Ipc.tagData -> decoded.payload
            Ipc.tagError -> throw IllegalStateException(Ipc.parseError(decoded.payload))
            else -> throw IllegalStateException("Unexpected IPC read response tag: ${decoded.tag}")
        }
    }

    fun sftpListDirectory(path: String): List<String> {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeSftpInit(handle)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP init failed"
            )
        }
        val names =
            bridge.nativeSftpListDirectory(handle, path)
                ?: throw IllegalStateException(
                    bridge.nativeGetLastError(handle) ?: "Native SFTP list failed"
                )
        return names.toList()
    }

    fun sftpRealpath(path: String): String {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeSftpInit(handle)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP init failed"
            )
        }
        return bridge.nativeSftpRealpath(handle, path)
            ?: throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP realpath failed"
            )
    }

    fun sftpOpenWrite(path: String) {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeSftpInit(handle)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP init failed"
            )
        }
        if (!bridge.nativeSftpOpenWrite(handle, path)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP open failed"
            )
        }
    }

    fun sftpWriteChunk(data: ByteArray): Int {
        check(handle != 0L) { "Not connected" }
        val written = bridge.nativeSftpWriteChunk(handle, data)
        if (written < 0) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP write failed"
            )
        }
        return written
    }

    fun sftpCloseWrite() {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeSftpCloseWrite(handle)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP close failed"
            )
        }
    }

    fun sftpReadFile(path: String, maxBytes: Int = 4 * 1024 * 1024): ByteArray {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeSftpInit(handle)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP init failed"
            )
        }
        require(maxBytes > 0) { "maxBytes must be > 0" }
        val boundedMaxBytes = minOf(maxBytes, MAX_SFTP_READ_BYTES)
        return bridge.nativeSftpReadFile(handle, path, boundedMaxBytes)
            ?: throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP read failed"
            )
    }

    /** Tao thu muc; tra false neu khong tao duoc (ke ca khi no da co san). */
    fun sftpMkdir(path: String): Boolean {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeSftpInit(handle)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP init failed"
            )
        }
        return bridge.nativeSftpMkdir(handle, path)
    }

    fun sftpDeleteFile(path: String) {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeSftpInit(handle)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP init failed"
            )
        }
        if (!bridge.nativeSftpDeleteFile(handle, path)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP delete file failed"
            )
        }
    }

    fun sftpDeleteDirectory(path: String) {
        check(handle != 0L) { "Not connected" }
        if (!bridge.nativeSftpInit(handle)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP init failed"
            )
        }
        if (!bridge.nativeSftpDeleteDirectory(handle, path)) {
            throw IllegalStateException(
                bridge.nativeGetLastError(handle) ?: "Native SFTP delete directory failed"
            )
        }
    }

    /** [direct] skips [dialer]: callers like Mosh need a real IP peer, not a tailnet-relayed socket. */
    private fun openConnection(
        target: Long,
        host: String,
        port: Int,
        username: String,
        direct: Boolean = false,
    ): Boolean {
        val fd = (if (direct) null else dialer.dial(host, port))
            ?: return bridge.nativeConnect(target, host, port, username)
        return bridge.nativeConnectFd(target, fd, host, port, username)
    }

    override fun close() {
        synchronized(handleLock) {
            if (handle == 0L) return
            bridge.nativeClose(handle)
            bridge.nativeDestroySession(handle)
            handle = 0L
        }
    }
}

/** Cửa sổ SSH đóng lâu hơn thế này = kết nối chết thật. */
private const val WRITE_STALL_MS = 2_000L
