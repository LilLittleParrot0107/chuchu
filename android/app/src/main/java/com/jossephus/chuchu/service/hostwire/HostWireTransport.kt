package com.jossephus.chuchu.service.hostwire

import android.content.Context
import com.jossephus.chuchu.model.AuthMethod
import com.jossephus.chuchu.model.HostProfile
import com.jossephus.chuchu.model.SshKey
import com.jossephus.chuchu.model.Transport
import com.jossephus.chuchu.service.ssh.HostKeyCheck
import com.jossephus.chuchu.service.ssh.HostKeyPolicy
import com.jossephus.chuchu.service.ssh.HostKeyStore
import com.jossephus.chuchu.service.ssh.NativeSshService
import com.jossephus.chuchu.service.tailnet.TailnetManager
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

interface HostWireTransport : Closeable {
    fun read(maxBytes: Int): ByteArray?
    suspend fun write(data: ByteArray)
    fun waitReadable(timeoutMs: Int): Int
    fun wake()
}

/**
 * Local subprocess transport (used for tests against a local `herdr-host serve` binary).
 * A background thread pumps stdout into an internal buffer so [read] never blocks and
 * [waitReadable]/[wake] mirror [SshExecHostTransport] semantics. Stderr is drained
 * separately so binary framing on stdout is never corrupted.
 */
class ProcessHostTransport(
    command: List<String>,
) : HostWireTransport {
    private val process: Process =
        ProcessBuilder(command)
            .redirectErrorStream(false)
            .start()
    private val stdin = process.outputStream
    private val lock = Object()
    private val buffer = ByteArrayOutputStream()
    private var readOffset = 0
    private var woken = false
    private var eof = false
    private var readError: IOException? = null
    private val closed = AtomicBoolean(false)
    @Volatile var stderrText: String = ""
        private set

    init {
        thread(isDaemon = true, name = "hostwire-proc-stdout") {
            val tmp = ByteArray(16 * 1024)
            try {
                val input = process.inputStream
                while (true) {
                    val n = input.read(tmp)
                    if (n < 0) break
                    if (n > 0) {
                        synchronized(lock) {
                            buffer.write(tmp, 0, n)
                            lock.notifyAll()
                        }
                    }
                }
            } catch (e: IOException) {
                synchronized(lock) {
                    if (!closed.get()) readError = e
                    lock.notifyAll()
                }
            } finally {
                synchronized(lock) {
                    eof = true
                    lock.notifyAll()
                }
            }
        }
        thread(isDaemon = true, name = "hostwire-proc-stderr") {
            runCatching {
                stderrText = process.errorStream.bufferedReader(Charsets.UTF_8).readText()
            }
        }
    }

    override fun read(maxBytes: Int): ByteArray? {
        synchronized(lock) {
            val raw = buffer.toByteArray()
            val available = raw.size - readOffset
            if (available > 0) {
                val take = minOf(available, maxBytes)
                val out = raw.copyOfRange(readOffset, readOffset + take)
                readOffset += take
                if (readOffset == raw.size) {
                    buffer.reset()
                    readOffset = 0
                }
                return out
            }
            readError?.let { throw it }
            return if (eof) null else ByteArray(0)
        }
    }

    override suspend fun write(data: ByteArray) {
        if (data.isEmpty()) return
        synchronized(stdin) {
            stdin.write(data)
            stdin.flush()
        }
    }

    override fun waitReadable(timeoutMs: Int): Int {
        synchronized(lock) {
            if (buffer.size() - readOffset > 0) return 1
            if (woken) {
                woken = false
                return 2
            }
            if (eof || closed.get() || readError != null) return -1
            if (timeoutMs > 0) {
                try {
                    lock.wait(timeoutMs.toLong())
                } catch (_: InterruptedException) {
                    return 2
                }
            }
            if (buffer.size() - readOffset > 0) return 1
            if (woken) {
                woken = false
                return 2
            }
            if (eof || closed.get() || readError != null) return -1
            return 0
        }
    }

    override fun wake() {
        synchronized(lock) {
            woken = true
            lock.notifyAll()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { stdin.close() }
        process.destroy()
        synchronized(lock) {
            eof = true
            lock.notifyAll()
        }
    }
}

/**
 * Dedicated non-PTY SSH exec transport launching `herdr-host serve`.
 * All [read], [write], and [waitReadable] calls MUST run on a single dedicated I/O thread
 * (enforced by [HostLink]) because libssh2 is not thread-safe. Only [wake] and [close]
 * may be called from other threads.
 */
class SshExecHostTransport(
    private val ssh: NativeSshService,
) : HostWireTransport {
    private val closed = AtomicBoolean(false)

    override fun read(maxBytes: Int): ByteArray? {
        if (closed.get()) return null
        val chunk = ssh.read(maxBytes)
        if (chunk == null || (chunk.isEmpty() && ssh.isChannelEof())) return null
        return chunk
    }

    override suspend fun write(data: ByteArray) {
        if (closed.get() || data.isEmpty()) return
        ssh.write(data)
    }

    override fun waitReadable(timeoutMs: Int): Int {
        if (closed.get()) return -1
        return ssh.waitReadable(timeoutMs)
    }

    override fun wake() {
        ssh.wake()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        ssh.abortConnect()
        ssh.close()
    }

    companion object {
        const val SERVE_COMMAND: String =
            "sh -c 'export HERDR_KEEPER_STALL_MS=3600000 HERDR_KEEPER_IDLE_MS=86400000; " +
                "b=\"\$HOME/.herdr-mobile/bin/herdr-host\"; " +
                "[ -x \"\$b\" ] || b=\"\$HOME/.local/bin/herdr-host\"; " +
                "[ -x \"\$b\" ] || { echo \"herdr-host not installed\" >&2; exit 65; }; " +
                "mkdir -p \"\$HOME/.herdr-mobile\" 2>/dev/null; " +
                "exec \"\$b\" serve 2>>\"\$HOME/.herdr-mobile/kohi-serve.log\"'"

        suspend fun open(
            context: Context,
            profile: HostProfile,
            sshKey: SshKey?,
        ): SshExecHostTransport {
            if (profile.transport != Transport.SSH && profile.transport != Transport.TailscaleSSH) {
                throw HostWireException(
                    "unsupported_transport",
                    "HostLink requires SSH or TailscaleSSH transport, got ${profile.transport}",
                )
            }
            if (profile.username.isBlank()) {
                throw HostWireException("bad_config", "Host profile '${profile.name}' has no username")
            }

            val hostKeyStore =
                HostKeyStore(
                    context.applicationContext.getSharedPreferences(
                        HostKeyStore.PREFS_NAME,
                        Context.MODE_PRIVATE,
                    ),
                )
            val nonBlockingPolicy = HostKeyPolicy { host, port, algorithm, keyBytes ->
                when (hostKeyStore.check(host, port, algorithm, keyBytes)) {
                    HostKeyCheck.Match -> true
                    is HostKeyCheck.Unknown ->
                        throw HostWireException(
                            "host_key_unknown",
                            "Host key for $host:$port is not trusted yet — open this host once in the Terminal tab to verify and save its fingerprint",
                        )
                    is HostKeyCheck.Changed -> false
                }
            }

            val dialer = TailnetManager.getInstance(context).network
            val ssh = NativeSshService(hostKeyPolicy = nonBlockingPolicy, dialer = dialer)
            try {
                val effectiveAuth =
                    if (profile.transport == Transport.TailscaleSSH && profile.authMethod == AuthMethod.Password && profile.password.isEmpty()) {
                        AuthMethod.None
                    } else {
                        profile.authMethod
                    }

                ssh.connect(
                    host = profile.host,
                    port = profile.port,
                    username = profile.username,
                    authMethod = effectiveAuth,
                    password = profile.password,
                    publicKeyOpenSsh = sshKey?.publicKeyOpenSsh.orEmpty(),
                    privateKeyPem = sshKey?.privateKeyPem.orEmpty(),
                    keyPassphrase = profile.keyPassphrase,
                    direct = false,
                )

                if (!ssh.openExec(SERVE_COMMAND)) {
                    throw HostWireException(
                        "exec_failed",
                        "Failed to open SSH exec channel for herdr-host on ${profile.name}",
                        retryable = true,
                    )
                }
                return SshExecHostTransport(ssh)
            } catch (e: HostWireException) {
                ssh.close()
                throw e
            } catch (e: Exception) {
                ssh.close()
                throw HostWireException(
                    "connect_failed",
                    e.message ?: "Failed to connect to ${profile.host}:${profile.port}",
                    retryable = true,
                )
            }
        }
    }
}
