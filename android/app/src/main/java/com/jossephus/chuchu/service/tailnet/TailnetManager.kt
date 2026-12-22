package com.jossephus.chuchu.service.tailnet

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import com.jossephus.chuchu.service.ssh.TailscaleStatusChecker
import java.io.File
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

enum class TailnetPhase { Stopped, Starting, NeedsLogin, Running, Failed }

data class TailnetState(
    val phase: TailnetPhase = TailnetPhase.Stopped,
    val authUrl: String? = null,
    val error: String? = null,
    val address: String? = null,
    val hostname: String = "",
    val signedIn: Boolean = false,
)

class TailnetManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val bridge = NativeTailnetBridge()
    private val stateDir = File(appContext.filesDir, "tailnet").absolutePath
    private val hostname = deviceHostname()
    private val vpnChecker = TailscaleStatusChecker(appContext)
    private val netExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "chuchu-tailnet-net").apply { isDaemon = true }
    }
    @Volatile private var lastVpnActive: Boolean = runCatching { vpnChecker.isActive() }.getOrDefault(false)
    @Volatile private var lastNetwork: Network? = null
    private val _state = MutableStateFlow(read())
    val state: StateFlow<TailnetState> = _state.asStateFlow()
    val network = TailnetNetwork(this)

    init {
        if (bridge.isLoaded()) {
            thread(isDaemon = true, name = "chuchu-tailnet-state") { followChanges() }
            registerNetworkWatcher()
        }
    }

    private fun registerNetworkWatcher() {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(net: Network) {
                onNetworkTransition(changedNetwork = net, isCapabilitiesOnly = false)
            }

            override fun onLost(net: Network) {
                onNetworkTransition(changedNetwork = net, isCapabilitiesOnly = false)
            }

            override fun onCapabilitiesChanged(net: Network, caps: NetworkCapabilities) {
                onNetworkTransition(changedNetwork = net, isCapabilitiesOnly = true)
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
    }

    private fun onNetworkTransition(changedNetwork: Network, isCapabilitiesOnly: Boolean) {
        val vpnActive = runCatching { vpnChecker.isActive() }.getOrDefault(false)
        val prevVpn = lastVpnActive
        val prevNet = lastNetwork
        lastVpnActive = vpnActive
        if (!isCapabilitiesOnly) {
            lastNetwork = changedNetwork
        }
        val vpnChanged = vpnActive != prevVpn
        val netChanged = !isCapabilitiesOnly && prevNet != null && prevNet != changedNetwork
        if (!vpnChanged && !netChanged) return

        netExecutor.execute {
            if (vpnActive && !prevVpn) {
                // System Tailscale VPN turned ON: stop built-in node to avoid double-tunnel conflict.
                network.evictConnections()
                if (_state.value.phase != TailnetPhase.Stopped) stop()
            } else if (!vpnActive && prevVpn) {
                // System Tailscale VPN turned OFF: drop stale tun0 sockets and restart built-in node if signed in.
                network.evictConnections()
                if (_state.value.signedIn) {
                    stop()
                    start()
                }
            } else if (netChanged && !vpnActive) {
                network.evictConnections()
            }
        }
    }

    fun isAvailable(): Boolean = bridge.isLoaded()

    fun start() {
        if (!bridge.isLoaded()) {
            _state.value = _state.value.copy(phase = TailnetPhase.Failed, error = "Tailnet library unavailable")
            return
        }
        bridge.nativeStart(stateDir, hostname, null)
        _state.value = read()
    }

    fun stop() {
        if (bridge.isLoaded()) bridge.nativeStop()
    }

    fun signOut() {
        if (bridge.isLoaded()) bridge.nativeSignOut(stateDir)
    }

    internal fun route(host: String): String? {
        if (runCatching { vpnChecker.isActive() }.getOrDefault(false)) return null
        if (!ensureRunning()) return null
        return bridge.nativeRoute(host)
    }

    internal fun connect(ip: String, port: Int): Int = bridge.nativeConnect(ip, port)

    internal fun proxy(ip: String, port: Int, clientPort: Int): Int = bridge.nativeProxy(ip, port, clientPort)

    private fun ensureRunning(): Boolean {
        val current = _state.value
        if (current.phase == TailnetPhase.Running) return true
        if (!current.signedIn) return false
        start()
        val settled = runBlocking {
            withTimeoutOrNull(START_TIMEOUT_MS) {
                state.first { it.phase != TailnetPhase.Starting }
            }
        }
        return settled?.phase == TailnetPhase.Running
    }

    private fun followChanges() {
        var seen = 0L
        while (true) {
            seen = bridge.nativeAwaitChange(seen, WAKE_INTERVAL_MS)
            _state.value = read()
        }
    }

    private fun read(): TailnetState {
        if (!bridge.isLoaded()) return TailnetState(hostname = hostname)
        return TailnetState(
            phase = TailnetPhase.entries.getOrElse(bridge.nativePhase()) { TailnetPhase.Failed },
            authUrl = bridge.nativeAuthUrl(),
            error = bridge.nativeError(),
            address = bridge.nativeSelfAddress(),
            hostname = hostname,
            signedIn = bridge.nativeSignedIn(stateDir),
        )
    }

    companion object {
        private const val WAKE_INTERVAL_MS = 60_000L
        private const val START_TIMEOUT_MS = 35_000L

        @Volatile private var instance: TailnetManager? = null

        fun getInstance(context: Context): TailnetManager =
            instance ?: synchronized(this) {
                instance ?: TailnetManager(context).also { instance = it }
            }

        private fun deviceHostname(): String {
            val model = Build.MODEL.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            return if (model.isEmpty()) "chuchu" else "chuchu-$model"
        }
    }
}
