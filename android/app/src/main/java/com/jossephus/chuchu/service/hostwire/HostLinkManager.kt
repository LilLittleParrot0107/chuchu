package com.jossephus.chuchu.service.hostwire

import android.content.Context
import com.jossephus.chuchu.data.db.AppDatabase
import com.jossephus.chuchu.data.repository.HostRepository
import com.jossephus.chuchu.data.repository.SshKeyRepository
import com.jossephus.chuchu.model.HostProfile
import com.jossephus.chuchu.model.Transport
import com.jossephus.chuchu.service.tailnet.TailnetManager
import com.jossephus.chuchu.service.tailnet.TailnetPhase
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface HostLinkState {
    data object Disconnected : HostLinkState
    data class Connecting(val hostLabel: String) : HostLinkState
    data class Connected(val hostLabel: String, val hostInfo: HostInfo) : HostLinkState
    data class Error(val message: String) : HostLinkState
}

class HostLinkManager private constructor(
    private val context: Context,
    private val hostRepository: HostRepository,
    private val sshKeyRepository: SshKeyRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()
    private val _state = MutableStateFlow<HostLinkState>(HostLinkState.Disconnected)
    val state: StateFlow<HostLinkState> = _state.asStateFlow()

    @Volatile private var activeLink: HostLink? = null
    @Volatile private var preferredHostId: Long = -1L
    @Volatile private var keepaliveJob: Job? = null

    init {
        scope.launch {
            var prevPhase: TailnetPhase? = null
            TailnetManager.getInstance(context).state
                .map { it.phase }
                .distinctUntilChanged()
                .collect { phase ->
                    if (phase == TailnetPhase.Running && prevPhase != TailnetPhase.Running) {
                        val cur = _state.value
                        if (cur is HostLinkState.Error || cur is HostLinkState.Disconnected || currentLink() == null) {
                            runCatching { reconnect() }
                        }
                    } else if (prevPhase == TailnetPhase.Running && phase != TailnetPhase.Running) {
                        // Built-in Tailnet stopped (e.g. system VPN turned ON): drop stale link so next call reconnects via VPN.
                        disconnect()
                    }
                    prevPhase = phase
                }
        }
    }

    fun setPreferredHostId(hostId: Long) {
        if (preferredHostId != hostId) {
            preferredHostId = hostId
        }
    }

    fun getPreferredHostId(): Long = preferredHostId

    fun currentLink(): HostLink? = activeLink?.takeUnless { it.isClosed }

    suspend fun ensureConnected(): HostLink {
        currentLink()?.let { return it }
        return connectMutex.withLock {
            currentLink()?.let { return it }
            val profile = resolveHostProfile()
            _state.value = HostLinkState.Connecting(profile.name)
            try {
                val sshKey = profile.keyId?.let { sshKeyRepository.getById(it) }
                val transport = SshExecHostTransport.open(context, profile, sshKey)
                lateinit var link: HostLink
                link = HostLink(
                    transport = transport,
                    onClosed = {
                        if (activeLink === link) {
                            activeLink = null
                            keepaliveJob?.cancel()
                            keepaliveJob = null
                            if (_state.value is HostLinkState.Connected) {
                                _state.value = HostLinkState.Disconnected
                            }
                        }
                    },
                )
                link.connect()
                val info =
                    link.hostInfo
                        ?: throw HostWireException("protocol", "Host HELLO missing host info")
                activeLink = link
                _state.value = HostLinkState.Connected(profile.name, info)
                startKeepalive(link)
                link
            } catch (t: Throwable) {
                activeLink = null
                _state.value = HostLinkState.Error(t.message ?: "Failed to connect host link")
                throw t
            }
        }
    }

    suspend fun <T> withLink(block: suspend (HostLink) -> T): T {
        val link = ensureConnected()
        return try {
            block(link)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val transient = link.isClosed ||
                (t is HostWireException && (t.retryable || t.code == "eof" || t.code == "closed")) ||
                t is IOException
            if (!transient) throw t
            if (activeLink === link) {
                disconnect()
            }
            val fresh = ensureConnected()
            block(fresh)
        }
    }

    private fun startKeepalive(link: HostLink) {
        keepaliveJob?.cancel()
        keepaliveJob = scope.launch {
            while (isActive && !link.isClosed && activeLink === link) {
                delay(KEEPALIVE_INTERVAL_MS)
                if (link.isClosed || activeLink !== link) break
                runCatching { link.callArray("keeper", "list") }
            }
        }
    }

    fun disconnect() {
        keepaliveJob?.cancel()
        keepaliveJob = null
        val old = activeLink
        activeLink = null
        old?.close()
        _state.value = HostLinkState.Disconnected
    }

    suspend fun reconnect(): HostLink {
        disconnect()
        return ensureConnected()
    }

    private suspend fun resolveHostProfile(): HostProfile {
        val id = preferredHostId
        if (id > 0L) {
            val found = hostRepository.getById(id)
            if (found != null && found.transport != Transport.LocalShell) {
                return found
            }
        }
        val all = hostRepository.observeAll().first()
        return all.firstOrNull {
            it.transport == Transport.SSH || it.transport == Transport.TailscaleSSH
        } ?: throw HostWireException("no_host", "No SSH host profile configured for HostLink")
    }

    companion object {
        private const val KEEPALIVE_INTERVAL_MS = 30_000L

        @Volatile private var instance: HostLinkManager? = null

        fun getInstance(context: Context): HostLinkManager =
            instance ?: synchronized(this) {
                instance ?: run {
                    val appContext = context.applicationContext
                    val db = AppDatabase.getInstance(appContext)
                    HostLinkManager(
                        context = appContext,
                        hostRepository = HostRepository(db.hostProfileDao()),
                        sshKeyRepository = SshKeyRepository(db.sshKeyDao()),
                    ).also { instance = it }
                }
            }
    }
}
