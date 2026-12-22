package com.jossephus.chuchu.service.tailnet

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.jossephus.chuchu.service.ssh.TailscaleStatusChecker
import java.io.File
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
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
    private val transitionLock = Any()
    private val startLock = Any()
    private val ensureRunningLock = Any()

    private var lastVpnActive: Boolean = runCatching { vpnChecker.isActive() }.getOrDefault(false)
    private var lastNetwork: Network? = null
    private var hadDefaultNetwork: Boolean = false

    private val _state = MutableStateFlow(read())
    val state: StateFlow<TailnetState> = _state.asStateFlow()

    private val _networkEpoch = MutableStateFlow(0L)
    val networkEpoch: StateFlow<Long> = _networkEpoch.asStateFlow()

    val network = TailnetNetwork(this)

    init {
        if (bridge.isLoaded()) {
            thread(isDaemon = true, name = "chuchu-tailnet-state") { followChanges() }
            registerNetworkWatcher()
        }
    }

    private fun registerNetworkWatcher() {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return

        val defaultCb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(net: Network) {
                handleNetworkEvent(changedDefaultNet = net, lostDefault = false)
            }

            override fun onLost(net: Network) {
                handleNetworkEvent(changedDefaultNet = net, lostDefault = true)
            }

            override fun onCapabilitiesChanged(net: Network, caps: NetworkCapabilities) {
                handleNetworkEvent(changedDefaultNet = null, lostDefault = false)
            }

            override fun onLinkPropertiesChanged(net: Network, linkProperties: LinkProperties) {
                handleNetworkEvent(changedDefaultNet = null, lostDefault = false)
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(defaultCb) }

        val vpnRequest =
            NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
        val vpnCb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(net: Network) {
                handleNetworkEvent(changedDefaultNet = null, lostDefault = false)
            }

            override fun onLost(net: Network) {
                handleNetworkEvent(changedDefaultNet = null, lostDefault = false)
            }

            override fun onCapabilitiesChanged(net: Network, caps: NetworkCapabilities) {
                handleNetworkEvent(changedDefaultNet = null, lostDefault = false)
            }

            override fun onLinkPropertiesChanged(net: Network, linkProperties: LinkProperties) {
                handleNetworkEvent(changedDefaultNet = null, lostDefault = false)
            }
        }
        runCatching { cm.registerNetworkCallback(vpnRequest, vpnCb) }
    }

    private fun handleNetworkEvent(changedDefaultNet: Network?, lostDefault: Boolean) {
        val vpnActive = runCatching { vpnChecker.isActive() }.getOrDefault(false)
        val prevVpn: Boolean
        val vpnChanged: Boolean
        val netChanged: Boolean
        synchronized(transitionLock) {
            prevVpn = lastVpnActive
            vpnChanged = vpnActive != prevVpn
            lastVpnActive = vpnActive

            if (changedDefaultNet != null) {
                if (lostDefault) {
                    if (lastNetwork == changedDefaultNet) {
                        lastNetwork = null
                        netChanged = true
                    } else {
                        netChanged = false
                    }
                } else {
                    val switched =
                        (lastNetwork != null && lastNetwork != changedDefaultNet) ||
                            (lastNetwork == null && hadDefaultNetwork)
                    lastNetwork = changedDefaultNet
                    hadDefaultNetwork = true
                    netChanged = switched
                }
            } else {
                netChanged = false
            }
        }
        if (!vpnChanged && !netChanged) return

        netExecutor.execute {
            if (vpnActive && !prevVpn) {
                // System Tailscale VPN turned ON: stop built-in node to avoid double-tunnel conflict.
                network.evictConnections()
                if (_state.value.phase != TailnetPhase.Stopped) stop()
                bumpNetworkEpoch()
            } else if (!vpnActive && prevVpn) {
                // System Tailscale VPN turned OFF: drop stale tun0 sockets and restart built-in node if signed in.
                network.evictConnections()
                if (_state.value.signedIn) {
                    stop()
                    start()
                }
                bumpNetworkEpoch()
            } else if (netChanged && !vpnActive) {
                // Underlying network switched (e.g. Wi-Fi <-> 5G): evict pooled sockets and rebind tsnet if running.
                network.evictConnections()
                if (!lostDefault && _state.value.phase == TailnetPhase.Running) {
                    synchronized(startLock) {
                        if (_state.value.phase == TailnetPhase.Running &&
                            !runCatching { vpnChecker.isActive() }.getOrDefault(false)
                        ) {
                            stop()
                            start()
                        }
                    }
                }
                bumpNetworkEpoch()
            }
        }
    }

    private fun bumpNetworkEpoch() {
        _networkEpoch.update { it + 1L }
    }

    fun isAvailable(): Boolean = bridge.isLoaded()

    fun start() {
        synchronized(startLock) {
            if (!bridge.isLoaded()) {
                _state.value = _state.value.copy(phase = TailnetPhase.Failed, error = "Tailnet library unavailable")
                return
            }
            if (runCatching { vpnChecker.isActive() }.getOrDefault(false)) {
                _state.value =
                    _state.value.copy(
                        phase = TailnetPhase.Stopped,
                        error = "System Tailscale VPN is active; disable it before starting built-in Tailnet",
                    )
                return
            }
            // Mark Starting before nativeStart so ensureRunning()'s state.first does not short-circuit on stale Stopped/Failed.
            _state.value = _state.value.copy(phase = TailnetPhase.Starting, error = null)
            val ok = bridge.nativeStart(stateDir, hostname, null)
            val updated = read()
            _state.value =
                when {
                    !ok && updated.phase != TailnetPhase.Failed ->
                        updated.copy(phase = TailnetPhase.Failed, error = updated.error ?: "Failed to start built-in Tailnet")
                    ok && updated.phase == TailnetPhase.Stopped ->
                        updated.copy(phase = TailnetPhase.Starting, error = null)
                    else -> updated
                }
        }
    }

    fun stop() {
        synchronized(startLock) {
            if (bridge.isLoaded()) {
                bridge.nativeStop()
                _state.value = read()
            }
        }
    }

    fun signOut() {
        synchronized(startLock) {
            if (bridge.isLoaded()) {
                bridge.nativeSignOut(stateDir)
                _state.value = read()
            }
        }
    }

    internal fun route(host: String): String? {
        if (runCatching { vpnChecker.isActive() }.getOrDefault(false)) return null
        if (!ensureRunning()) return null
        return bridge.nativeRoute(host)
    }

    internal fun connect(ip: String, port: Int): Int = bridge.nativeConnect(ip, port)

    internal fun proxy(ip: String, port: Int, clientPort: Int): Int = bridge.nativeProxy(ip, port, clientPort)

    private fun ensureRunning(): Boolean {
        if (_state.value.phase == TailnetPhase.Running) return true
        synchronized(ensureRunningLock) {
            val current = _state.value
            if (current.phase == TailnetPhase.Running) return true
            if (!current.signedIn) return false
            if (runCatching { vpnChecker.isActive() }.getOrDefault(false)) return false
            if (current.phase != TailnetPhase.Starting) {
                start()
            }
            val afterStart = _state.value
            if (afterStart.phase == TailnetPhase.Running) return true
            if (afterStart.phase == TailnetPhase.Failed || afterStart.phase == TailnetPhase.Stopped) {
                return false
            }
            val settled = runBlocking {
                withTimeoutOrNull(START_TIMEOUT_MS) {
                    state.first { it.phase != TailnetPhase.Starting }
                }
            }
            return settled?.phase == TailnetPhase.Running
        }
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
