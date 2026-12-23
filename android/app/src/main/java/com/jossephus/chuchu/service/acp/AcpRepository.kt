package com.jossephus.chuchu.service.acp

import android.content.Context
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.service.hostwire.HostLinkManager
import com.jossephus.chuchu.service.hostwire.HostLinkState
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

class AcpRepository private constructor(
    private val linkManager: HostLinkManager,
    private val settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val attachMutexes = ConcurrentHashMap<String, Mutex>()
    private val clients = LinkedHashMap<String, AcpSessionHandle>(MAX_ATTACHED, 0.75f, true)
    private val collectorJobs = HashMap<String, Job>()
    private val hostGen = AtomicLong(0L)

    private val _keepers = MutableStateFlow<List<KeeperSummary>>(emptyList())
    val keepers: StateFlow<List<KeeperSummary>> = _keepers.asStateFlow()

    private val _availableRoutes = MutableStateFlow<List<String>>(emptyList())
    val availableRoutes: StateFlow<List<String>> = _availableRoutes.asStateFlow()

    private val _activeSessions = MutableStateFlow<Map<String, AcpSessionState>>(emptyMap())
    val activeSessions: StateFlow<Map<String, AcpSessionState>> = _activeSessions.asStateFlow()

    init {
        scope.launch {
            linkManager.state.collect { linkState ->
                if (linkState is HostLinkState.Disconnected || linkState is HostLinkState.Error) {
                    if (httpConfig() == null) {
                        detachStaleOnLinkLoss()
                    }
                }
            }
        }
    }

    private fun httpConfig(): Pair<String, String>? {
        val url = settings.queueUrl.value.trim()
        return if (url.isNotBlank()) url to settings.queueToken.value.trim() else null
    }

    private fun mutexFor(keeperId: String): Mutex =
        attachMutexes.computeIfAbsent(keeperId) { Mutex() }

    suspend fun refreshKeepers(): List<KeeperSummary> {
        val gen = hostGen.get()
        val http = httpConfig()
        val list = if (http != null) {
            HttpAcpApi.listSessions(http.first, http.second)
        } else {
            val arr = linkManager.withLink { it.callArray("keeper", "list") }
            parseKeepers(arr)
        }
        if (gen == hostGen.get()) {
            _keepers.value = list
        }
        return list
    }

    suspend fun probeRoutes(): List<String> {
        val gen = hostGen.get()
        val http = httpConfig()
        val routes = if (http != null) {
            HttpAcpApi.probeRoutes(http.first, http.second)
        } else {
            val resp = linkManager.withLink { it.call("keeper", "probe") }
            parseProbedRoutes(resp)
        }
        if (gen == hostGen.get()) {
            _availableRoutes.value = routes
        }
        return routes
    }

    suspend fun startSession(agentId: String, cwd: String, sessionId: String? = null): KeeperSummary {
        val gen = hostGen.get()
        val http = httpConfig()
        val keeper = if (http != null) {
            HttpAcpApi.startSession(http.first, http.second, agentId, cwd, sessionId)
        } else {
            val args = JSONObject()
                .put("agent", agentId)
                .put("cwd", cwd)
            val resp = linkManager.withLink { it.call("keeper", "start", args) }
            parseKeeper(resp)
        }
        if (gen == hostGen.get()) {
            _keepers.update { cur ->
                val rest = cur.filterNot { it.id == keeper.id }
                listOf(keeper) + rest
            }
        }
        return keeper
    }

    suspend fun listHistory(agentId: String, cwd: String? = null): List<AcpPastSession> {
        val http = httpConfig()
        if (http != null) {
            return HttpAcpApi.listHistory(http.first, http.second, agentId, cwd)
        }
        val args = JSONObject().put("agent", agentId)
        if (!cwd.isNullOrBlank()) args.put("cwd", cwd)
        val resp = linkManager.withLink { it.call("keeper", "history", args) }
        return parsePastSessions(resp)
    }

    suspend fun killKeeper(keeperId: String) {
        detachKeeper(keeperId)
        val http = httpConfig()
        if (http != null) {
            HttpAcpApi.killSession(http.first, http.second, keeperId)
        } else {
            linkManager.withLink { it.call("keeper", "kill", JSONObject().put("id", keeperId)) }
        }
        _keepers.update { list -> list.filterNot { it.id == keeperId } }
    }

    suspend fun attachKeeper(keeperId: String, sessionIdOverride: String? = null): AcpSessionHandle {
        return mutexFor(keeperId).withLock {
            val gen = hostGen.get()
            val http = httpConfig()
            synchronized(clients) {
                pruneClosedLocked()
                val existing = clients[keeperId]
                val matchesTransport = if (http != null) existing is HttpAcpClient else existing is AcpClient
                if (existing != null && !existing.isClosed && sessionIdOverride == null && matchesTransport) {
                    return existing
                }
                if (existing != null) {
                    removeLocked(keeperId, removeSession = false)
                }
            }

            var keeper = _keepers.value.firstOrNull { it.id == keeperId }
                ?: refreshKeepers().firstOrNull { it.id == keeperId }
                ?: KeeperSummary(id = keeperId, agent = "", cwd = "", state = "unknown")

            if (sessionIdOverride.isNullOrBlank() && keeper.sessionId.isNullOrBlank()) {
                val cachedSid = _activeSessions.value[keeperId]?.sessionId?.takeIf { it.isNotBlank() }
                if (cachedSid != null) {
                    keeper = keeper.copy(sessionId = cachedSid)
                } else {
                    val refreshed = runCatching { refreshKeepers() }.getOrNull()?.firstOrNull { it.id == keeperId }
                    if (refreshed != null) {
                        keeper = refreshed
                    }
                }
            }

            if (gen != hostGen.get()) {
                throw CancellationException("Host switched before ACP attach")
            }

            val clientRef = AtomicReference<AcpSessionHandle?>(null)
            val client: AcpSessionHandle = if (http != null) {
                val initial = AcpSessionState(
                    sessionId = sessionIdOverride ?: keeper.sessionId.orEmpty(),
                    cwd = keeper.cwd,
                    title = keeper.title.orEmpty(),
                    turnActive = keeper.turnActive,
                    lastActivityMs = keeper.lastEventAt,
                )
                HttpAcpClient(
                    baseUrl = http.first,
                    token = http.second,
                    keeperId = keeperId,
                    initialState = initial,
                    onSummary = { summary ->
                        if (gen == hostGen.get() && summary.id.isNotBlank()) {
                            _keepers.update { list ->
                                val idx = list.indexOfFirst { it.id == summary.id }
                                if (idx >= 0) {
                                    list.toMutableList().apply { set(idx, summary) }
                                } else {
                                    listOf(summary) + list
                                }
                            }
                        }
                    },
                    onClosed = {
                        clientRef.get()?.let { closedClient ->
                            onClientClosed(keeperId, closedClient, gen)
                        }
                    },
                ).also { clientRef.set(it) }
            } else {
                val link = linkManager.ensureConnected()
                AcpClient.attach(
                    link = link,
                    keeper = keeper,
                    sessionIdOverride = sessionIdOverride,
                    onClosed = {
                        clientRef.get()?.let { closedClient ->
                            onClientClosed(keeperId, closedClient, gen)
                        }
                    },
                ).also { clientRef.set(it) }
            }

            if (gen != hostGen.get()) {
                client.close()
                throw CancellationException("Host switched during ACP attach")
            }

            synchronized(clients) {
                if (gen != hostGen.get()) {
                    client.close()
                    throw CancellationException("Host switched during ACP attach")
                }
                pruneClosedLocked()
                if (client.isClosed) {
                    _activeSessions.update { it + (keeperId to client.state.value) }
                    return client
                }

                removeLocked(keeperId, removeSession = false)

                while (clients.size >= MAX_ATTACHED) {
                    val victimKey = selectEvictionVictimLocked(excludeKey = keeperId) ?: break
                    removeLocked(victimKey, removeSession = true)
                }

                clients[keeperId] = client
                val initialState = client.state.value
                _activeSessions.update { it + (keeperId to initialState) }
                collectorJobs[keeperId] = scope.launch {
                    client.state.collect { state ->
                        if (gen == hostGen.get()) {
                            _activeSessions.update { it + (keeperId to state) }
                        }
                    }
                }
            }

            val resolvedSid = client.state.value.sessionId
            if (resolvedSid.isNotBlank() && gen == hostGen.get()) {
                _keepers.update { list ->
                    list.map { k ->
                        if (k.id == keeperId && k.sessionId.isNullOrBlank()) {
                            k.copy(sessionId = resolvedSid)
                        } else {
                            k
                        }
                    }
                }
            }

            client
        }
    }

    fun clientFor(keeperId: String): AcpSessionHandle? = synchronized(clients) {
        val c = clients[keeperId]
        if (c != null && c.isClosed) {
            collectorJobs.remove(keeperId)?.cancel()
            clients.remove(keeperId)
            null
        } else {
            c
        }
    }

    fun detachKeeper(keeperId: String) {
        synchronized(clients) {
            removeLocked(keeperId, removeSession = true)
        }
    }

    fun detachAll() {
        synchronized(clients) {
            val keys = clients.keys.toList()
            for (k in keys) removeLocked(k, removeSession = true)
        }
    }

    fun resetForHostSwitch() {
        hostGen.incrementAndGet()
        detachAll()
        _keepers.value = emptyList()
        _availableRoutes.value = emptyList()
        _activeSessions.value = emptyMap()
    }

    private fun onClientClosed(keeperId: String, closedClient: AcpSessionHandle, gen: Long) {
        synchronized(clients) {
            if (clients[keeperId] === closedClient) {
                clients.remove(keeperId)
                collectorJobs.remove(keeperId)?.cancel()
                if (gen == hostGen.get()) {
                    _activeSessions.update { it + (keeperId to closedClient.state.value) }
                }
            }
        }
    }

    private fun detachStaleOnLinkLoss() {
        val gen = hostGen.get()
        val toClose: List<Pair<String, AcpSessionHandle>>
        synchronized(clients) {
            if (clients.isEmpty()) return
            val sshEntries = clients.entries.filter { it.value !is HttpAcpClient }
            if (sshEntries.isEmpty()) return
            toClose = sshEntries.map { it.key to it.value }
            for ((k, _) in toClose) {
                clients.remove(k)
                collectorJobs.remove(k)?.cancel()
            }
        }
        for ((keeperId, client) in toClose) {
            runCatching { client.close() }
            if (gen == hostGen.get()) {
                _activeSessions.update { cur ->
                    if (cur.containsKey(keeperId)) cur + (keeperId to client.state.value) else cur
                }
            }
        }
    }

    private fun pruneClosedLocked() {
        val closedKeys = clients.entries.filter { it.value.isClosed }.map { it.key }
        for (k in closedKeys) {
            collectorJobs.remove(k)?.cancel()
            clients.remove(k)
        }
    }

    private fun selectEvictionVictimLocked(excludeKey: String): String? {
        val idleVictim = clients.entries.firstOrNull { (k, c) ->
            k != excludeKey && isIdleSession(c.state.value)
        }?.key
        return idleVictim ?: clients.keys.firstOrNull { it != excludeKey }
    }

    private fun isIdleSession(state: AcpSessionState): Boolean =
        !state.turnActive && state.pendingPermission == null && state.pendingElicitation == null

    private fun removeLocked(keeperId: String, removeSession: Boolean) {
        collectorJobs.remove(keeperId)?.cancel()
        clients.remove(keeperId)?.close()
        if (removeSession) {
            _activeSessions.update { it - keeperId }
        }
    }

    companion object {
        const val MAX_ATTACHED = 4

        @Volatile
        private var instance: AcpRepository? = null

        fun getInstance(context: Context): AcpRepository =
            instance ?: synchronized(this) {
                val appCtx = context.applicationContext
                instance ?: AcpRepository(
                    HostLinkManager.getInstance(appCtx),
                    SettingsRepository.getInstance(appCtx),
                ).also { instance = it }
            }

        private fun parseProbedRoutes(json: JSONObject): List<String> {
            val out = LinkedHashSet<String>()
            val arr = json.optJSONArray("routes") ?: json.optJSONArray("agents")
            if (arr != null) {
                parseRouteArray(arr, out)
                return out.toList()
            }
            val obj = json.optJSONObject("routes") ?: json.optJSONObject("agents") ?: json
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val v = obj.opt(key)
                when (v) {
                    is Boolean -> if (v) out.add(key)
                    is JSONObject -> {
                        val avail = v.optBoolean("available", v.optBoolean("installed", v.optBoolean("ok", true)))
                        if (avail) out.add(key)
                    }
                    is String -> if (v.isNotBlank()) out.add(key)
                }
            }
            return out.toList()
        }

        private fun parseRouteArray(arr: JSONArray, out: MutableSet<String>) {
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
    }
}
