package com.jossephus.chuchu.service.acp

import android.content.Context
import com.jossephus.chuchu.service.hostwire.HostLinkManager
import java.util.LinkedHashMap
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
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val attachMutex = Mutex()
    private val clients = LinkedHashMap<String, AcpClient>(MAX_ATTACHED, 0.75f, true)
    private val collectorJobs = HashMap<String, Job>()

    private val _keepers = MutableStateFlow<List<KeeperSummary>>(emptyList())
    val keepers: StateFlow<List<KeeperSummary>> = _keepers.asStateFlow()

    private val _availableRoutes = MutableStateFlow<List<String>>(emptyList())
    val availableRoutes: StateFlow<List<String>> = _availableRoutes.asStateFlow()

    private val _activeSessions = MutableStateFlow<Map<String, AcpSessionState>>(emptyMap())
    val activeSessions: StateFlow<Map<String, AcpSessionState>> = _activeSessions.asStateFlow()

    suspend fun refreshKeepers(): List<KeeperSummary> {
        val link = linkManager.ensureConnected()
        val arr = link.callArray("keeper", "list")
        val list = parseKeepers(arr)
        _keepers.value = list
        return list
    }

    suspend fun probeRoutes(): List<String> {
        val link = linkManager.ensureConnected()
        val resp = link.call("keeper", "probe")
        val routes = parseProbedRoutes(resp)
        _availableRoutes.value = routes
        return routes
    }

    suspend fun startSession(agentId: String, cwd: String): KeeperSummary {
        val link = linkManager.ensureConnected()
        val args = JSONObject()
            .put("agent", agentId)
            .put("cwd", cwd)
        val resp = link.call("keeper", "start", args)
        val keeper = parseKeeper(resp)
        _keepers.update { cur ->
            val rest = cur.filterNot { it.id == keeper.id }
            listOf(keeper) + rest
        }
        return keeper
    }

    suspend fun listHistory(agentId: String, cwd: String? = null): List<AcpPastSession> {
        val link = linkManager.ensureConnected()
        val args = JSONObject().put("agent", agentId)
        if (!cwd.isNullOrBlank()) args.put("cwd", cwd)
        val resp = link.call("keeper", "history", args)
        return parsePastSessions(resp)
    }

    suspend fun killKeeper(keeperId: String) {
        detachKeeper(keeperId)
        val link = linkManager.ensureConnected()
        link.call("keeper", "kill", JSONObject().put("id", keeperId))
        _keepers.update { list -> list.filterNot { it.id == keeperId } }
    }

    suspend fun attachKeeper(keeperId: String, sessionIdOverride: String? = null): AcpClient {
        attachMutex.withLock {
            synchronized(clients) {
                val existing = clients[keeperId]
                if (existing != null && !existing.isClosed && sessionIdOverride == null) {
                    return existing
                }
                if (existing != null) {
                    removeLocked(keeperId)
                }

                while (clients.size >= MAX_ATTACHED) {
                    val eldestKey = clients.keys.firstOrNull() ?: break
                    removeLocked(eldestKey)
                }
            }

            val keeper = _keepers.value.firstOrNull { it.id == keeperId }
                ?: refreshKeepers().firstOrNull { it.id == keeperId }
                ?: KeeperSummary(id = keeperId, agent = "", cwd = "", state = "unknown")

            val link = linkManager.ensureConnected()
            val client = AcpClient.attach(link, keeper, sessionIdOverride = sessionIdOverride)
            synchronized(clients) {
                clients[keeperId] = client
                _activeSessions.update { it + (keeperId to client.state.value) }
                collectorJobs[keeperId] = scope.launch {
                    client.state.collect { state ->
                        _activeSessions.update { it + (keeperId to state) }
                    }
                }
            }
            return client
        }
    }

    fun clientFor(keeperId: String): AcpClient? = synchronized(clients) {
        clients[keeperId]?.takeUnless { it.isClosed }
    }

    fun detachKeeper(keeperId: String) {
        synchronized(clients) {
            removeLocked(keeperId)
        }
    }

    fun detachAll() {
        synchronized(clients) {
            val keys = clients.keys.toList()
            for (k in keys) removeLocked(k)
        }
    }

    fun resetForHostSwitch() {
        detachAll()
        _keepers.value = emptyList()
        _availableRoutes.value = emptyList()
        _activeSessions.value = emptyMap()
    }

    private fun removeLocked(keeperId: String) {
        collectorJobs.remove(keeperId)?.cancel()
        clients.remove(keeperId)?.close()
        _activeSessions.update { it - keeperId }
    }

    companion object {
        const val MAX_ATTACHED = 4

        @Volatile
        private var instance: AcpRepository? = null

        fun getInstance(context: Context): AcpRepository =
            instance ?: synchronized(this) {
                instance ?: AcpRepository(HostLinkManager.getInstance(context.applicationContext))
                    .also { instance = it }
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
