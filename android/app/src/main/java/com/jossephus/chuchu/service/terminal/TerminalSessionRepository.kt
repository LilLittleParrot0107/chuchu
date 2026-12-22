package com.jossephus.chuchu.service.terminal

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.model.MultiplexerType
import com.jossephus.chuchu.model.Transport
import com.jossephus.chuchu.service.multiplexer.MultiplexerRegistry
import com.jossephus.chuchu.service.multiplexer.RemoteMultiplexerSession
import com.jossephus.chuchu.service.ssh.HostKeyStore
import com.jossephus.chuchu.service.ssh.TailscaleStatusChecker
import com.jossephus.chuchu.service.tailnet.TailnetHttp
import com.jossephus.chuchu.service.tailnet.TailnetManager
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalCoroutinesApi::class)
class TerminalSessionRepository private constructor(application: Application) {
    private sealed interface PreflightAttempt<out T> {
        data class Completed<T>(val value: T) : PreflightAttempt<T>

        data class HostKeyVerificationRequired(
            val verification: PreflightHostKeyVerification,
        ) : PreflightAttempt<Nothing>
    }

    private data class PreflightHostKeyVerification(
        val prompt: HostKeyPrompt,
        val keyBytes: ByteArray,
    )

    private val appContext = application.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val hostKeyStore =
        HostKeyStore(appContext.getSharedPreferences(HostKeyStore.PREFS_NAME, Application.MODE_PRIVATE))
    private val tailscaleStatusChecker = TailscaleStatusChecker(appContext)
    private val tailnet = TailnetManager.getInstance(appContext).also { TailnetHttp.init(it.network) }
    private val clipboard = appContext.getSystemService(ClipboardManager::class.java)
    private val settingsRepository = SettingsRepository.getInstance(appContext)

    private fun publishTerminalClipboard(tabId: String, text: String) {
        if (!canPublishTerminalClipboard(tabId)) return
        clipboard?.setPrimaryClip(ClipData.newPlainText("terminal clipboard", text))
    }

    private fun canPublishTerminalClipboard(tabId: String): Boolean {
        if (!settingsRepository.remoteClipboardWriteEnabled.value) return false
        return attachedClients > 0 && foreground && _activeTabId.value == tabId
    }

    private val _tabs = MutableStateFlow<List<TabSession>>(emptyList())
    val tabs: StateFlow<List<TabSession>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String?>(null)
    val activeTabId: StateFlow<String?> = _activeTabId.asStateFlow()

    val activeTab: StateFlow<TabSession?> =
        combine(_tabs, _activeTabId) { tabs, id -> tabs.firstOrNull { it.id == id } }
            .stateIn(scope, SharingStarted.Eagerly, null)

    val sessionState: StateFlow<SessionState> =
        activeTab
            .flatMapLatest { tab -> tab?.sessionState ?: flowOf(SessionState()) }
            .stateIn(scope, SharingStarted.Eagerly, SessionState())

    private val _preflightHostKeyPrompt = MutableStateFlow<HostKeyPrompt?>(null)
    private val preflightMutex = Mutex()
    private var preflightEngine: TerminalSessionEngine? = null
    @Volatile private var preflightHostKeyDecision: CompletableDeferred<Boolean>? = null
    @Volatile private var preflightGeneration = 0L

    private val activeHostKeyPrompt: StateFlow<HostKeyPrompt?> =
        activeTab
            .flatMapLatest { tab -> tab?.hostKeyPrompt ?: flowOf(null) }
            .stateIn(scope, SharingStarted.Eagerly, null)

    val hostKeyPrompt: StateFlow<HostKeyPrompt?> =
        combine(_preflightHostKeyPrompt, activeHostKeyPrompt) { preflight, active -> preflight ?: active }
            .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * (tab, status) cho moi tab. distinctUntilChanged tren status la bat buoc:
     * sessionState re-emit theo nhip snapshot 16ms cua MOI tab, trong khi hai
     * consumer duoi day chi quan tam status — truoc day ca hai pipeline chay
     * lai 60 lan/s/tab tren Main.immediate ke ca khi app o background.
     */
    private val tabStatuses: Flow<List<Pair<TabSession, SessionStatus>>> =
        _tabs.flatMapLatest { tabs ->
            if (tabs.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(
                    tabs.map { tab ->
                        tab.sessionState
                            .map { state -> state.status }
                            .distinctUntilChanged()
                            .map { status -> tab to status }
                    },
                ) { it.toList() }
            }
        }

    private fun SessionStatus.isAlive(): Boolean =
        this == SessionStatus.Connecting ||
            this == SessionStatus.Connected ||
            this == SessionStatus.Reconnecting

    val connectedHostIds: StateFlow<Set<Long>> =
        tabStatuses
            .map { pairs ->
                pairs
                    .asSequence()
                    .filter { (_, status) -> status.isAlive() }
                    .mapNotNull { (tab, _) -> tab.spec.hostId }
                    .toSet()
            }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())

    private val _tabToShow = MutableStateFlow<TabSession?>(null)
    val tabToShow: StateFlow<TabSession?> = _tabToShow.asStateFlow()

    private val programStatusNotifier = ProgramStatusNotifier(appContext)
    private val programStates = mutableMapOf<String, Pair<String, ProgramState>?>()

    private var attachedClients = 0
    // App có đang ở foreground không (nav báo qua ON_START/ON_STOP). TerminalScreen
    // vẫn attached khi màn tắt nên attachedClients một mình không đủ để tắt vẽ.
    // @Volatile: đọc từ thread FCM (xem AgentWatch.onPush), ghi từ main.
    @Volatile private var foreground = true
    private var foregroundServiceRunning = false
    private var foregroundNotificationLabel: String? = null

    init {
        scope.launch {
            tabStatuses
                .collect { pairs ->
                    val anyAlive = pairs.any { (_, status) -> status.isAlive() }
                    val label = if (anyAlive) currentNotificationLabel() else null
                    if (anyAlive && (!foregroundServiceRunning || foregroundNotificationLabel != label)) {
                        SessionForegroundService.start(appContext, label ?: "Active session")
                        foregroundServiceRunning = true
                        foregroundNotificationLabel = label
                    } else if (!anyAlive && foregroundServiceRunning) {
                        SessionForegroundService.stop(appContext)
                        foregroundServiceRunning = false
                        foregroundNotificationLabel = null
                    }
                }
        }
        scope.launch {
            _tabs
                .flatMapLatest { tabs ->
                    if (tabs.isEmpty()) {
                        flowOf(emptyList())
                    } else {
                        combine(
                            tabs.map { tab ->
                                tab.programStatusUpdates().map { status -> tab to status }
                            },
                        ) { it.toList() }
                    }
                }
                .collect(::notifyProgramStatus)
        }
    }

    private fun TabSession.programStatusUpdates(): Flow<ProgramStatus?> =
        programStatus.distinctUntilChanged { old, new -> old?.identity() == new?.identity() }

    private fun ProgramStatus.identity(): Pair<String, ProgramState> = id to state

    private fun notifyProgramStatus(tabs: List<Pair<TabSession, ProgramStatus?>>) {
        val open = tabs.map { it.first.id }.toSet()
        (programStates.keys - open).forEach { id ->
            programStates.remove(id)
            programStatusNotifier.cancel(id)
        }
        for ((tab, status) in tabs) {
            val previous = programStates.put(tab.id, status?.identity())
            if (status?.identity() == previous) continue
            if (status == null || status.state == ProgramState.Working || status.state == ProgramState.Idle) {
                programStatusNotifier.cancel(tab.id)
                continue
            }
            if (foreground && attachedClients > 0 && _activeTabId.value == tab.id) continue
            programStatusNotifier.notify(tab.id, tab.notificationTitle(), status)
        }
    }

    private fun TabSession.notificationTitle(): String {
        val host = spec.tabLabel
        val pane = sessionState.value.title?.takeIf { it.isNotBlank() && it != host } ?: return host
        return "$pane · $host"
    }

    fun attachClient() {
        attachedClients += 1
        _activeTabId.value?.let(programStatusNotifier::cancel)
        syncRenderGates()
    }

    fun showTab(id: String) {
        val tab = _tabs.value.firstOrNull { it.id == id } ?: return
        selectTab(id)
        _tabToShow.value = tab
    }

    fun tabShown() {
        _tabToShow.value = null
    }

    fun detachClient() {
        attachedClients = (attachedClients - 1).coerceAtLeast(0)
        // Man terminal cuoi cung dong (back) khi tab con dang noi: huy cu connect ngay
        // (user chot 9/9 "back la huy"). Tab giu nguyen voi loi "Connection cancelled" + Retry;
        // app xuong nen (ON_STOP) KHONG di qua day nen connect chay tiep binh thuong.
        if (attachedClients == 0) _tabs.value.forEach { it.engine.abortConnectIfPending() }
        syncRenderGates()
    }

    fun setForeground(value: Boolean) {
        if (foreground == value) return
        foreground = value
        if (value && attachedClients > 0) _activeTabId.value?.let(programStatusNotifier::cancel)
        syncRenderGates()
    }

    /** App đang hiện trước mặt user (không phải chỉ tiến trình còn sống). */
    fun isForeground(): Boolean = foreground

    /**
     * Chỉ tab ĐANG HIỆN được dựng snapshot; tab nền và lúc màn tắt thì engine chỉ
     * bơm dữ liệu vào ghostty rồi thôi (audit 4/9 P1). Gọi mỗi khi một trong ba
     * đầu vào đổi: tab active, số client attached, foreground.
     */
    private fun syncRenderGates() {
        val activeId = _activeTabId.value
        val on = attachedClients > 0 && foreground
        _tabs.value.forEach { it.engine.setRenderEnabled(on && it.id == activeId) }
    }

    private fun currentNotificationLabel(): String {
        val tabs = _tabs.value
        if (tabs.isEmpty()) return "Active session"
        val active = tabs.firstOrNull { it.id == _activeTabId.value } ?: tabs.first()
        if (tabs.size == 1) return active.spec.notificationLabel
        return "${tabs.size} sessions  ·  ${active.spec.notificationLabel}"
    }

    fun tabsForHost(hostId: Long?): List<TabSession> =
        _tabs.value.filter { it.spec.hostId == hostId }

    fun openMultiplexerSessionNamesForHost(
        hostId: Long?,
        multiplexer: MultiplexerType,
    ): List<String> = tabsForHost(hostId)
        .filter { it.spec.multiplexer == multiplexer }
        .mapNotNull { it.spec.multiplexerSessionName }

    suspend fun resolveMultiplexerSessionName(
        spec: TabSpec,
        reuseDetachedChuchuSession: Boolean = false,
    ): String = withPreflightEngine { engine ->
        engine.resolveMultiplexerSessionName(
            spec = spec,
            localSessionNames = openMultiplexerSessionNamesForHost(
                hostId = spec.hostId,
                multiplexer = spec.multiplexer ?: MultiplexerRegistry.defaultType,
            ),
            reuseDetachedChuchuSession = reuseDetachedChuchuSession,
        )
    }

    suspend fun listMultiplexerSessions(spec: TabSpec): List<RemoteMultiplexerSession> =
        withPreflightEngine { engine -> engine.listMultiplexerSessions(spec) }

    private suspend fun <T> withPreflightEngine(block: suspend (TerminalSessionEngine) -> T): T {
        val generation = preflightGeneration
        return preflightMutex.withLock { runPreflightWithHostKeyRetries(generation, block) }
    }

    private suspend fun <T> runPreflightWithHostKeyRetries(
        generation: Long,
        block: suspend (TerminalSessionEngine) -> T,
    ): T {
        while (true) {
            when (val attempt = runPreflightAttempt(block)) {
                is PreflightAttempt.Completed -> return attempt.value
                is PreflightAttempt.HostKeyVerificationRequired -> {
                    if (!awaitPreflightHostKeyDecision(generation, attempt.verification)) {
                        throw IllegalStateException("Host key rejected")
                    }
                    ensurePreflightCurrent(generation)
                    val prompt = attempt.verification.prompt
                    hostKeyStore.saveKey(
                        prompt.host,
                        prompt.port,
                        prompt.algorithm,
                        attempt.verification.keyBytes,
                    )
                }
            }
        }
    }

    private fun ensurePreflightCurrent(generation: Long) {
        check(preflightGeneration == generation) { "Disconnected while preparing the connection" }
    }

    private suspend fun <T> runPreflightAttempt(
        block: suspend (TerminalSessionEngine) -> T,
    ): PreflightAttempt<T> {
        var verification: PreflightHostKeyVerification? = null
        val engine =
            TerminalSessionEngine(
                {},
                scope,
                newLocalShellService(),
                hostKeyStore,
                tailscaleStatusChecker,
                tailnet.network,
                onHostKeyVerificationRequired = { prompt, keyBytes ->
                    verification = PreflightHostKeyVerification(prompt, keyBytes)
                },
            )
        preflightEngine = engine
        return try {
            PreflightAttempt.Completed(block(engine))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            verification?.let { PreflightAttempt.HostKeyVerificationRequired(it) } ?: throw error
        } finally {
            // A preflight key check must not retain a live libssh2 session while the
            // user is deciding whether to trust the key.
            if (preflightEngine === engine) {
                preflightEngine = null
            }
            engine.dispose()
        }
    }

    private suspend fun awaitPreflightHostKeyDecision(
        generation: Long,
        verification: PreflightHostKeyVerification,
    ): Boolean {
        val decision = CompletableDeferred<Boolean>()
        preflightHostKeyDecision = decision
        return try {
            ensurePreflightCurrent(generation)
            _preflightHostKeyPrompt.value = verification.prompt
            decision.await()
        } finally {
            if (preflightHostKeyDecision === decision) {
                preflightHostKeyDecision = null
            }
            _preflightHostKeyPrompt.value = null
        }
    }

    fun openTab(spec: TabSpec): TabSession {
        val id = UUID.randomUUID().toString()
        val engine =
            TerminalSessionEngine(
                { text -> publishTerminalClipboard(id, text) },
                scope,
                newLocalShellService(),
                hostKeyStore,
                tailscaleStatusChecker,
                tailnet.network,
            )
        val tab = TabSession(id, spec, engine)
        _tabs.value = _tabs.value + tab
        _activeTabId.value = id
        syncRenderGates()
        engine.connect(
            host = spec.host,
            port = spec.port,
            username = spec.username,
            password = spec.password,
            authMethod = spec.authMethod,
            publicKeyOpenSsh = spec.publicKeyOpenSsh,
            privateKeyPem = spec.privateKeyPem,
            keyPassphrase = spec.keyPassphrase,
            transport = spec.transport,
            sessionKey = sessionKeyFor(tab),
            postConnectCommand = spec.postConnectCommand,
            multiplexer = spec.multiplexer,
            multiplexerSessionName = spec.multiplexerSessionName,
            multiplexerCreateIfMissing = spec.multiplexerCreateIfMissing,
        )
        return tab
    }

    fun selectTab(id: String) {
        if (_tabs.value.any { it.id == id }) {
            _activeTabId.value = id
            programStatusNotifier.cancel(id)
            syncRenderGates()
        }
    }

    fun closeTab(id: String) {
        val tab = _tabs.value.firstOrNull { it.id == id } ?: return
        programStates.remove(id)
        programStatusNotifier.cancel(id)
        val remaining = _tabs.value.filterNot { it.id == id }
        _tabs.value = remaining
        if (_activeTabId.value == id) {
            val nextSameHost = remaining.firstOrNull { it.spec.hostId == tab.spec.hostId }
            _activeTabId.value = nextSameHost?.id ?: remaining.firstOrNull()?.id
            syncRenderGates()
        }
        tab.engine.dispose()
    }

    fun reconnectActive() {
        val tab = activeTab.value ?: return
        reconnectTab(tab)
    }

    fun switchActiveMultiplexerSession(sessionName: String): Boolean {
        val tab = activeTab.value ?: return false
        val type = tab.spec.multiplexer ?: MultiplexerRegistry.defaultType
        MultiplexerRegistry.forType(type) ?: return false
        val updatedSpec = tab.spec.copy(
            multiplexer = type,
            multiplexerSessionName = sessionName,
            multiplexerCreateIfMissing = false,
        )
        tab.spec = updatedSpec
        reconnectTab(tab)
        return true
    }

    fun reconnectTab(tab: TabSession) {
        val spec = tab.spec
        tab.engine.connect(
            host = spec.host,
            port = spec.port,
            username = spec.username,
            password = spec.password,
            authMethod = spec.authMethod,
            publicKeyOpenSsh = spec.publicKeyOpenSsh,
            privateKeyPem = spec.privateKeyPem,
            keyPassphrase = spec.keyPassphrase,
            transport = spec.transport,
            sessionKey = sessionKeyFor(tab),
            postConnectCommand = spec.postConnectCommand,
            multiplexer = spec.multiplexer,
            multiplexerSessionName = spec.multiplexerSessionName,
            multiplexerCreateIfMissing = spec.multiplexerCreateIfMissing,
        )
    }

    fun disconnect() {
        preflightGeneration += 1
        preflightHostKeyDecision?.cancel()
        preflightHostKeyDecision = null
        preflightEngine?.dispose()
        preflightEngine = null
        _preflightHostKeyPrompt.value = null
        val tabs = _tabs.value
        _tabs.value = emptyList()
        _activeTabId.value = null
        programStates.keys.toList().forEach(programStatusNotifier::cancel)
        programStates.clear()
        syncRenderGates()
        tabs.forEach { it.engine.dispose() }
    }

    private fun activeEngine(): TerminalSessionEngine? = activeTab.value?.engine

    private fun sessionKeyFor(tab: TabSession): String =
        if (tab.spec.transport == Transport.LocalShell) {
            "local-shell:${tab.id}"
        } else {
            tab.spec.sessionKey
        }

    private fun newLocalShellService(): NativeLocalShellService =
        NativeLocalShellService(appContext.filesDir, appContext.cacheDir)

    private fun activeSftpEngine(): TerminalSessionEngine? =
        activeTab.value?.takeIf { it.spec.transport != Transport.LocalShell }?.engine

    private fun sftpTab(tabId: String): TabSession? =
        _tabs.value.firstOrNull { it.id == tabId && it.spec.transport != Transport.LocalShell }

    private fun sftpEngineForTab(tabId: String): TerminalSessionEngine? = sftpTab(tabId)?.engine

    private suspend fun <T> withSftpSession(
        tabId: String,
        operation: suspend (TerminalSessionEngine) -> T,
    ): T? {
        val tab = sftpTab(tabId) ?: return null
        awaitSessionReady(tab)
        return try {
            operation(tab.engine)
        } catch (err: CancellationException) {
            throw err
        } catch (err: Exception) {
            if (!awaitReconnectAfterFailure(tab)) throw err
            operation(tab.engine)
        }
    }

    private suspend fun awaitSessionReady(tab: TabSession) {
        val settled =
            withTimeoutOrNull(SFTP_RECONNECT_TIMEOUT_MS) {
                tab.sessionState.first {
                    it.status != SessionStatus.Connecting && it.status != SessionStatus.Reconnecting
                }
            } ?: throw IllegalStateException("Timed out waiting for the session to reconnect")
        if (settled.status != SessionStatus.Connected) {
            throw IllegalStateException(
                settled.error?.let { "Session is not connected: $it" } ?: "Session is not connected"
            )
        }
    }

    private suspend fun awaitReconnectAfterFailure(tab: TabSession): Boolean {
        withTimeoutOrNull(SFTP_DROP_DETECTION_MS) {
            tab.sessionState.first { it.status != SessionStatus.Connected }
        } ?: return false
        awaitSessionReady(tab)
        return true
    }

    fun resize(
        cols: Int,
        rows: Int,
        cellWidth: Int,
        cellHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
    ) {
        activeEngine()?.resize(cols, rows, cellWidth, cellHeight, screenWidth, screenHeight)
    }

    fun scroll(delta: Int, x: Float, y: Float) {
        activeEngine()?.scroll(delta, x, y)
    }

    fun scrollToActive() {
        activeEngine()?.scrollToActive()
    }

    fun writeKey(key: Int, codepoint: Int, mods: Int, action: Int, utf8: String? = null) {
        activeEngine()?.writeKey(key, codepoint, mods, action, utf8)
    }

    fun writeKeyRepeat(key: Int, codepoint: Int, mods: Int, action: Int, repeat: Int) {
        activeEngine()?.writeKeyRepeat(key, codepoint, mods, action, repeat)
    }

    fun writeText(text: String) {
        activeEngine()?.writeText(text)
    }

    fun writePaste(text: String) {
        activeEngine()?.writePaste(text)
    }

    fun sendFocusEvent(focused: Boolean) {
        activeEngine()?.sendFocusEvent(focused)
    }

    fun sendMouseEvent(
        action: Int,
        button: Int,
        mods: Int,
        x: Float,
        y: Float,
        anyButtonPressed: Boolean,
        trackLastCell: Boolean,
    ) {
        activeEngine()?.sendMouseEvent(action, button, mods, x, y, anyButtonPressed, trackLastCell)
    }

    fun setColorScheme(isDark: Boolean) {
        _tabs.value.forEach { it.engine.setColorScheme(isDark) }
    }

    fun setDefaultColors(fg: IntArray?, bg: IntArray?, cursor: IntArray?, palette: ByteArray?) {
        _tabs.value.forEach { it.engine.setDefaultColors(fg, bg, cursor, palette) }
    }

    fun respondToHostKey(accepted: Boolean) {
        preflightHostKeyDecision?.let { decision ->
            decision.complete(accepted)
            return
        }
        activeEngine()?.respondToHostKey(accepted)
    }

    suspend fun sftpListDirectory(path: String): List<String> =
        activeSftpEngine()?.sftpListDirectory(path) ?: emptyList()

    suspend fun sftpListDirectory(tabId: String, path: String): List<String> =
        withSftpSession(tabId) { it.sftpListDirectory(path) } ?: emptyList()

    suspend fun sftpRealpath(path: String): String = activeSftpEngine()?.sftpRealpath(path) ?: "/"

    suspend fun sftpRealpath(tabId: String, path: String): String =
        withSftpSession(tabId) { it.sftpRealpath(path) } ?: "/"

    suspend fun sftpOpenWrite(path: String) {
        activeSftpEngine()?.sftpOpenWrite(path)
    }

    suspend fun sftpOpenWrite(tabId: String, path: String) {
        withSftpSession(tabId) { it.sftpOpenWrite(path) }
    }

    suspend fun sftpWriteChunk(data: ByteArray): Int = activeSftpEngine()?.sftpWriteChunk(data) ?: 0

    suspend fun sftpWriteChunk(tabId: String, data: ByteArray): Int =
        sftpEngineForTab(tabId)?.sftpWriteChunk(data) ?: 0

    suspend fun sftpCloseWrite() {
        activeSftpEngine()?.sftpCloseWrite()
    }

    suspend fun sftpCloseWrite(tabId: String) {
        sftpEngineForTab(tabId)?.sftpCloseWrite()
    }

    suspend fun sftpReadFile(tabId: String, path: String, maxBytes: Int): ByteArray =
        withSftpSession(tabId) { it.sftpReadFile(path, maxBytes) } ?: ByteArray(0)

    suspend fun sftpMkdir(tabId: String, path: String): Boolean =
        withSftpSession(tabId) { it.sftpMkdir(path) } ?: false

    suspend fun sftpDelete(tabId: String, path: String, isDirectory: Boolean) {
        withSftpSession(tabId) { it.sftpDelete(path, isDirectory) }
    }

    companion object {
        private const val SFTP_RECONNECT_TIMEOUT_MS = 20_000L
        private const val SFTP_DROP_DETECTION_MS = 1_000L

        @Volatile private var instance: TerminalSessionRepository? = null

        fun getInstance(application: Application): TerminalSessionRepository {
            return instance
                ?: synchronized(this) {
                    instance
                        ?: TerminalSessionRepository(application).also { created ->
                            instance = created
                        }
                }
        }
    }
}
