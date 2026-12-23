package com.jossephus.chuchu.ui.screens.Queue

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jossephus.chuchu.data.db.AppDatabase
import com.jossephus.chuchu.data.network.InboxUploader
import com.jossephus.chuchu.data.repository.HostRepository
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.model.HostProfile
import com.jossephus.chuchu.model.Transport
import com.jossephus.chuchu.service.acp.AcpBackgroundTask
import com.jossephus.chuchu.service.acp.AcpCommand
import com.jossephus.chuchu.service.acp.AcpConfigOption
import com.jossephus.chuchu.service.acp.AcpElicitationRequest
import com.jossephus.chuchu.service.acp.AcpImageAttachment
import com.jossephus.chuchu.service.acp.AcpPastSession
import com.jossephus.chuchu.service.acp.AcpPlanEntry
import com.jossephus.chuchu.service.acp.AcpRepository
import com.jossephus.chuchu.service.acp.AcpSessionState
import com.jossephus.chuchu.service.acp.AcpSubagent
import com.jossephus.chuchu.service.acp.HttpAcpApi
import com.jossephus.chuchu.service.acp.KeeperSummary
import com.jossephus.chuchu.service.acp.MadeAsset
import com.jossephus.chuchu.service.acp.MadeKind
import com.jossephus.chuchu.service.acp.acpPaneId
import com.jossephus.chuchu.service.acp.findModelConfigId
import com.jossephus.chuchu.service.acp.keeperIdFromPane
import com.jossephus.chuchu.service.acp.toChatUiState
import com.jossephus.chuchu.service.acp.toModelsUiState
import com.jossephus.chuchu.service.acp.toQueueAgent
import com.jossephus.chuchu.service.hostwire.FileWatchEvent
import com.jossephus.chuchu.service.hostwire.FollowRecord
import com.jossephus.chuchu.service.hostwire.HerdrPane
import com.jossephus.chuchu.service.hostwire.HostFileEntry
import com.jossephus.chuchu.service.hostwire.HostFilesService
import com.jossephus.chuchu.service.hostwire.HostHerdrService
import com.jossephus.chuchu.service.hostwire.HostKeeperFollowService
import com.jossephus.chuchu.service.hostwire.HostLink
import com.jossephus.chuchu.service.hostwire.HostLinkManager
import com.jossephus.chuchu.service.hostwire.HostLinkState
import com.jossephus.chuchu.service.hostwire.HostPortListener
import com.jossephus.chuchu.service.hostwire.HostPortsService
import com.jossephus.chuchu.service.hostwire.HostTransferService
import com.jossephus.chuchu.service.hostwire.HostVerifyService
import com.jossephus.chuchu.service.hostwire.VerifyResult
import com.jossephus.chuchu.service.hostwire.VerifyTarget
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import com.jossephus.chuchu.ui.screens.Files.MachineUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Trạng thái màn hình hàng đợi.
 *
 * `state` giữ lại bản đọc được gần nhất kể cả khi đang mất mạng — mất sóng giữa
 * chừng thì vẫn thấy hàng đợi cũ kèm dòng báo lỗi, hơn là màn hình trắng.
 */
/** Trạng thái màn CHAT (tab Queue). [pane] null = đang đóng. */
data class ChatUiState(
    val pane: String? = null,
    val name: String = "",
    val cwd: String = "",
    /**
     * Danh tinh NGUON transcript do qsrv tra (`file`): `opencode:<sessionID>`,
     * đường dẫn .jsonl của Claude/Codex, `agy:<conversationID>`. Dùng để phát hiện
     * pane đã đổi phiên (/clear, chọn session khác) — rev của hai phiên khác nhau
     * không so sánh được, và offset/seq cũng không được ghép qua nguồn.
     */
    val file: String = "",
    val home: String = "",
    val size: Long = 0L,
    val rev: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val cursor: Long? = null,
    val hasMore: Boolean = false,
    val total: Int = 0,
    /** Mốc cuối đã thấy khi chat incremental (after=); 0 = chưa có. */
    val afterCursor: Long = 0L,
    val loading: Boolean = false,
    val loadingOlder: Boolean = false,
    val sending: Boolean = false,
    val uploading: Boolean = false,
    /** Tiến độ khi tải nhiều file cùng lúc (vd `"2/4"`); null khi nghỉ hoặc chỉ 1 file. */
    val uploadProgress: String? = null,
    val error: String? = null,
    val updatedAt: Long = 0L,
    val context: ChatContext? = null,
    /** Prompt đang chặn pane (thẻ NEEDS YOU, 21/9) — null = không có hoặc chưa hỏi. */
    val blocked: BlockedPrompt? = null,
    /** Lựa chọn vừa gửi: ô đó xanh, thẻ khoá tới khi prompt đổi (hoặc hết BLOCKED_LOCK_MS). */
    val answered: Int? = null,
    val answering: Boolean = false,
    /** True when backed by a live `herdr-host` ACP keeper session (`acp:<id>`). */
    val isAcp: Boolean = false,
    /** True while an ACP turn is actively streaming (enables Stop / session/cancel). */
    val turnActive: Boolean = false,
    val plan: List<AcpPlanEntry> = emptyList(),
    val configOptions: List<AcpConfigOption> = emptyList(),
    val currentModeId: String = "",
    val supportsFork: Boolean = false,
    val availableCommands: List<AcpCommand> = emptyList(),
    val subagents: List<AcpSubagent> = emptyList(),
    val backgroundTasks: List<AcpBackgroundTask> = emptyList(),
)

data class QueueUiState(
    val state: QueueState = QueueState.Empty,
    val loading: Boolean = false,
    val everLoaded: Boolean = false,
    val error: String? = null,
    val needsSetup: Boolean = false,
    val busyOps: Set<String> = emptySet(),
    val feedback: QueueFeedback? = null,
)

class QueueViewModel(
    private val settings: SettingsRepository,
    private val application: Application? = null,
) : ViewModel() {

    private val hostLinkManager: HostLinkManager? by lazy {
        application?.let { HostLinkManager.getInstance(it) }
    }
    private val acpRepo: AcpRepository? by lazy {
        application?.let { AcpRepository.getInstance(it) }
    }
    private val hostRepo: HostRepository? by lazy {
        application?.let { HostRepository(AppDatabase.getInstance(it).hostProfileDao()) }
    }

    private val _disconnectedHostLinkState = MutableStateFlow<HostLinkState>(HostLinkState.Disconnected)
    val hostLinkState: StateFlow<HostLinkState>
        get() = hostLinkManager?.state ?: _disconnectedHostLinkState.asStateFlow()

    private val _availableHosts = MutableStateFlow<List<HostProfile>>(emptyList())
    val availableHosts: StateFlow<List<HostProfile>> = _availableHosts.asStateFlow()

    private val _emptyAcpRoutes = MutableStateFlow<List<String>>(emptyList())
    val acpRoutes: StateFlow<List<String>>
        get() = acpRepo?.availableRoutes ?: _emptyAcpRoutes.asStateFlow()

    val hostLinkEnabled: StateFlow<Boolean> = settings.hostLinkEnabled
    val hostLinkHostId: StateFlow<Long> = settings.hostLinkHostId

    private val _qsrvAgents = MutableStateFlow<List<QueueAgent>>(emptyList())
    private val _herdrAgents = MutableStateFlow<List<QueueAgent>>(emptyList())
    private val _hostPorts = MutableStateFlow<List<HostPortListener>>(emptyList())
    val hostPorts: StateFlow<List<HostPortListener>> = _hostPorts.asStateFlow()
    private val _portsLoading = MutableStateFlow(false)
    val portsLoading: StateFlow<Boolean> = _portsLoading.asStateFlow()
    private var portsWatchJob: Job? = null
    private val _portProbeResults = MutableStateFlow<Map<Int, Boolean>>(emptyMap())
    val portProbeResults: StateFlow<Map<Int, Boolean>> = _portProbeResults.asStateFlow()
    private val _activeElicitation = MutableStateFlow<AcpElicitationRequest?>(null)
    val activeElicitation: StateFlow<AcpElicitationRequest?> = _activeElicitation.asStateFlow()
    private var herdrLink: HostLink? = null
    private var herdrService: HostHerdrService? = null
    private var herdrRefreshJob: Job? = null
    private var acpChatJob: Job? = null
    private var acpRefreshJob: Job? = null
    private var acpPollJob: Job? = null
    private var forkJob: Job? = null
    private var acpMessageWindow = ACP_MESSAGE_WINDOW_STEP
    private val hostThumbCache = object : LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    // ── Mạng + cache transcript (cand-2): snapshot + setOnline từ tầng UI ──────
    // VM KHÔNG nghe mạng trực tiếp (khác cand-1 giữ NetworkCallback trong VM):
    // QueueDestination nghe ConnectivityManager theo lifecycle rồi đẩy vào qua
    // setOnline — VM chỉ là người nghe nên unit-test được mà không cần Context.
    // _isOnline mặc định true để unit-test (không có UI) vẫn poll như cũ;
    // máy thật thì UI sửa ngay lúc compose QueueDestination.
    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
    /** true từ lúc rớt mạng tới lần poll online kế — để reset backoff về base. */
    @Volatile private var chatReconnectPending = false

    /** Transcript đã xem theo pane: giữ NGUYÊN snapshot ChatUiState — mở lại
     * phát đúng khung đang xem ngay, mất mạng vẫn đọc được. */
    private val chatSnapshots = ChatSnapshotCache()
    /** Số thứ tự lần refresh chat — trả lời về trễ (long-poll cũ treo trong lúc
     * reconnect/openChat đã đá poll mới) thấy số khác là stale, tự bỏ. */
    private val chatRefreshSeq = AtomicLong(0)

    /** Bấm tab QUEUE → xin về HỘI THOẠI (sự kiện một lần, xem [QueueHomeRequests]). */
    val homeRequests = QueueHomeRequests()

    private val _ui = MutableStateFlow(QueueUiState())
    val ui: StateFlow<QueueUiState> = _ui.asStateFlow()

    // ── Màn CHAT của một agent (16/9): đọc transcript qua qsrv /chat ──────────────
    private val _chat = MutableStateFlow(ChatUiState())
    val chat: StateFlow<ChatUiState> = _chat.asStateFlow()
    /** Diff thư mục của pane đang mở (QueueDiff.kt); null = chưa tải / không phải git. */
    private val _diff = MutableStateFlow<WorkspaceDiff?>(null)
    val diff: StateFlow<WorkspaceDiff?> = _diff.asStateFlow()
    private var diffJob: Job? = null
    private var diffKey: String? = null

    /** Tải lại diff khi mở chat hoặc transcript đổi (agent vừa làm gì đó) — gom 2s. */
    private fun refreshDiff(pane: String, rev: String) {
        if (!_isOnline.value || rev.isBlank()) return
        val key = "$pane|$rev"
        if (key == diffKey) return
        val paneChanged = diffKey?.substringBefore('|') != pane
        diffKey = key
        if (paneChanged) _diff.value = null
        if (keeperIdFromPane(pane) != null) return
        diffJob?.cancel()
        diffJob = viewModelScope.launch {
            if (!paneChanged) delay(2_000)
            val c = client() ?: return@launch
            val d = withContext(Dispatchers.IO) { c.diff(pane) }
            if (_chat.value.pane == pane && (d != null || paneChanged)) _diff.value = d
        }
    }

    suspend fun loadFileDiff(path: String): FileDiff? {
        val pane = _chat.value.pane ?: return null
        if (keeperIdFromPane(pane) != null) return null
        val c = client() ?: return null
        return withContext(Dispatchers.IO) { c.diffFile(pane, path) }
    }

    /** pane -> tin vừa gửi chưa vào transcript (QueuePending.kt). */
    private val _pending = MutableStateFlow<Map<String, List<PendingSend>>>(emptyMap())
    val pending: StateFlow<Map<String, List<PendingSend>>> = _pending.asStateFlow()
    private val pendingSeq = AtomicLong(0)

    private val _queuedMessages = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val queuedMessages: StateFlow<Map<String, List<String>>> = _queuedMessages.asStateFlow()
    private val prevAcpTurnActive = ConcurrentHashMap<String, Boolean>()
    private val queuedDispatchJobs = ConcurrentHashMap<String, Job>()

    fun enqueueMessage(pane: String, text: String) {
        val trimmed = text.trim()
        if (pane.isBlank() || trimmed.isEmpty()) return
        _queuedMessages.update { cur ->
            val list = cur[pane].orEmpty() + trimmed
            cur + (pane to list)
        }
        val keeperId = keeperIdFromPane(pane) ?: return
        val clientState = acpRepo?.clientFor(keeperId)?.state?.value ?: return
        if (!clientState.turnActive && clientState.error == null) {
            dispatchQueuedIfIdle(pane, keeperId)
        }
    }

    private fun requeueFront(pane: String, text: String) {
        val trimmed = text.trim()
        if (pane.isBlank() || trimmed.isEmpty()) return
        _queuedMessages.update { cur ->
            cur + (pane to (listOf(trimmed) + cur[pane].orEmpty()))
        }
    }

    fun removeQueuedMessage(pane: String, index: Int) {
        _queuedMessages.update { cur ->
            val list = cur[pane] ?: return@update cur
            if (index !in list.indices) return@update cur
            val next = list.toMutableList().apply { removeAt(index) }
            if (next.isEmpty()) cur - pane else cur + (pane to next)
        }
    }

    fun clearQueuedMessages(pane: String) {
        _queuedMessages.update { it - pane }
    }

    private fun popNextQueuedMessage(pane: String): String? {
        var popped: String? = null
        _queuedMessages.update { cur ->
            val list = cur[pane]
            if (list.isNullOrEmpty()) return@update cur
            popped = list.first()
            val rest = list.drop(1)
            if (rest.isEmpty()) cur - pane else cur + (pane to rest)
        }
        return popped
    }

    init {
        // Transcript của pane đang mở đổi → tin chờ nào đã vào thì gỡ.
        viewModelScope.launch {
            _chat.collect { c ->
                val pane = c.pane
                if (pane == null) {
                    diffKey = null; diffJob?.cancel(); _diff.value = null
                } else {
                    reconcilePendingFor(pane, c.messages)
                    refreshDiff(pane, c.rev)
                }
            }
        }
    }

    private fun reconcilePendingFor(pane: String, messages: List<ChatMessage>) {
        _pending.update { m ->
            val cur = m[pane] ?: return@update m
            val next = reconcilePending(cur, messages, System.currentTimeMillis())
            if (next === cur) m else if (next.isEmpty()) m - pane else m + (pane to next)
        }
    }

    private fun setPendingState(pane: String, id: Long, state: PendingState) {
        _pending.update { m ->
            val cur = m[pane] ?: return@update m
            m + (pane to cur.map { if (it.id == id) it.copy(state = state, at = System.currentTimeMillis()) else it })
        }
    }

    fun dismissPending(pane: String, id: Long) {
        _pending.update { m ->
            val next = m[pane].orEmpty().filterNot { it.id == id }
            if (next.isEmpty()) m - pane else m + (pane to next)
        }
    }

    /** Gửi lại tin FAILED: gỡ bản cũ rồi gửi lại với CÙNG clientMessageId để qsrv chống trùng.
     *  Pane đang gửi tin khác thì chờ — gỡ trước rồi sendToPane bỏ qua vì busy là mất luôn chữ. */
    fun retryPending(pane: String, id: Long) {
        if ("chat-send:$pane" in _ui.value.busyOps) return
        val p = _pending.value[pane]?.firstOrNull { it.id == id } ?: return
        dismissPending(pane, id)
        sendToPane(pane, p.text, fromChat = _chat.value.pane == pane, clientMessageId = p.clientMessageId)
    }
    /** pane -> rev đã xem; app so với `QueueAgent.chatRev` để hiện "CHAT · MỚI". */
    private val _chatSeen = MutableStateFlow<Map<String, String>>(settings.allChatSeenRevs())
    val chatSeen: StateFlow<Map<String, String>> = _chatSeen.asStateFlow()
    private var chatJob: Job? = null
    private var blockedJob: Job? = null


    init {
        // Thẻ NEEDS YOU: bật/tắt hỏi /blocked theo cặp (pane đang chat, trạng thái agent đó trên
        // /state) — đổi một trong hai mới tính lại, không đụng mỗi lần roster nhấp nháy.
        viewModelScope.launch {
            combine(_ui, _chat) { u, c ->
                c.pane to c.pane?.let { p -> u.state.agents.firstOrNull { it.pane == p }?.state }
            }.distinctUntilChanged().collect { syncBlockedPolling() }
        }
        if (application != null) {
            viewModelScope.launch {
                settings.hostLinkHostId.collect { id ->
                    hostLinkManager?.setPreferredHostId(id)
                }
            }
            viewModelScope.launch {
                var wasEnabled: Boolean? = null
                settings.hostLinkEnabled.collect { enabled ->
                    val prev = wasEnabled
                    wasEnabled = enabled
                    if (!enabled) {
                        herdrRefreshJob?.cancel(); herdrRefreshJob = null
                        closeHerdrService()
                        _herdrAgents.value = emptyList()
                        hostLinkManager?.disconnect()
                        if (httpConfig() == null) {
                            acpPollJob?.cancel(); acpPollJob = null
                            acpChatJob?.cancel(); acpChatJob = null
                            portsWatchJob?.cancel(); portsWatchJob = null
                            _hostPorts.value = emptyList()
                            _portProbeResults.value = emptyMap()
                            _activeElicitation.value = null
                            acpRepo?.detachAll()
                        }
                        rebuildMergedAgents()
                    } else if (prev == false) {
                        syncAcpPolling()
                        reconnectHostLink()
                    }
                }
            }
            viewModelScope.launch {
                var wasConnected = false
                hostLinkManager?.state?.collect { linkState ->
                    val connected = linkState is HostLinkState.Connected
                    if (connected && !wasConnected && settings.hostLinkEnabled.value) {
                        refreshAcpKeepersAsync()
                        val repo = acpRepo
                        if (repo != null && repo.availableRoutes.value.isEmpty()) {
                            viewModelScope.launch(Dispatchers.IO) {
                                runCatching { repo.probeRoutes() }
                            }
                        }
                    }
                    wasConnected = connected
                }
            }
            viewModelScope.launch {
                hostRepo?.observeAll()?.collect { all ->
                    val nonLocal = all.filter { it.transport != Transport.LocalShell }
                    _availableHosts.value = nonLocal
                    if (hasHostLinkOrSshHost() && _ui.value.needsSetup) {
                        _ui.update { it.copy(needsSetup = false) }
                    }
                }
            }
            viewModelScope.launch {
                val repo = acpRepo ?: return@launch
                combine(repo.keepers, repo.activeSessions) { keepers, sessions ->
                    keepers to sessions
                }.collect { (keepers, sessions) ->
                    rebuildMergedAgents(keepers, sessions)
                }
            }
        }
    }

    private fun httpConfig(): Pair<String, String>? {
        val url = settings.queueUrl.value.trim()
        return if (url.isNotBlank()) url to settings.queueToken.value.trim() else null
    }

    private fun acpAvailable(): Boolean =
        settings.queueUrl.value.isNotBlank() || settings.hostLinkEnabled.value

    private fun hasHostLinkOrSshHost(): Boolean {
        if (application == null || !settings.hostLinkEnabled.value) return false
        if (hostLinkManager?.currentLink() != null) return true
        return _availableHosts.value.any {
            it.transport == Transport.SSH || it.transport == Transport.TailscaleSSH
        }
    }

    @Synchronized
    private fun herdrServiceFor(link: HostLink?): HostHerdrService? {
        if (link == null || link.isClosed) {
            closeHerdrService()
            return null
        }
        if (herdrLink !== link || herdrLink?.isClosed == true || herdrService == null) {
            herdrService?.let { runCatching { it.close() } }
            herdrLink = link
            herdrService = HostHerdrService(link)
        }
        return herdrService
    }

    @Synchronized
    private fun closeHerdrService() {
        herdrService?.let { runCatching { it.close() } }
        herdrService = null
        herdrLink = null
    }

    private fun mapHerdrPane(pane: HerdrPane): QueueAgent {
        val status = pane.status.trim().lowercase()
        val label: String
        val tone: QueueTone
        val glyph: String
        val word: String
        when {
            status.contains("block") || status.contains("approv") || status.contains("wait") -> {
                label = "Needs approval"
                tone = QueueTone.Warn
                glyph = "!"
                word = "approve"
            }
            status.contains("work") || status.contains("busy") -> {
                label = "Working"
                tone = QueueTone.Accent
                glyph = "●"
                word = "working"
            }
            status.contains("done") -> {
                label = "Done"
                tone = QueueTone.Ok
                glyph = "✓"
                word = "done"
            }
            else -> {
                label = "Idle"
                tone = QueueTone.Dim
                glyph = "○"
                word = ""
            }
        }
        return QueueAgent(
            pane = pane.paneId,
            name = pane.title.ifBlank { pane.paneId },
            glyph = glyph,
            tone = tone,
            label = label,
            word = word,
            chatRev = "herdr:${pane.paneId}",
            agent = pane.agent.takeIf { it.isNotBlank() },
            cwd = pane.cwd,
        )
    }

    private suspend fun refreshHerdrPanesSuspended(): Boolean {
        if (!settings.hostLinkEnabled.value) return false
        val mgr = hostLinkManager ?: return false
        return withContext(Dispatchers.IO) {
            runCatching {
                val panes = mgr.withLink { link ->
                    val svc = herdrServiceFor(link) ?: throw IllegalStateException("HostLink closed")
                    svc.listPanes()
                }
                _herdrAgents.value = panes.filter { it.paneId.isNotBlank() }.map(::mapHerdrPane)
                rebuildMergedAgents()
                true
            }.getOrDefault(false)
        }
    }

    private fun refreshHerdrPanesAsync() {
        if (!settings.hostLinkEnabled.value) return
        if (hostLinkManager == null) return
        if (herdrRefreshJob?.isActive == true) return
        herdrRefreshJob = viewModelScope.launch {
            refreshHerdrPanesSuspended()
        }
    }

    fun setPortsSheetOpen(open: Boolean) {
        portsWatchJob?.cancel()
        portsWatchJob = null
        if (!open) return
        val http = httpConfig()
        if (http != null) {
            _portsLoading.value = _hostPorts.value.isEmpty()
            portsWatchJob = viewModelScope.launch {
                while (isActive) {
                    try {
                        val list = withContext(Dispatchers.IO) { HttpAcpApi.listPorts(http.first, http.second) }
                        _hostPorts.value = list.sortedBy { it.port }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        if (_hostPorts.value.isEmpty()) {
                            postFeedback(t.message.orEmpty(), "Ports fetch failed", QueueFeedbackTone.Error)
                        }
                    } finally {
                        _portsLoading.value = false
                    }
                    delay(HTTP_PORTS_POLL_MS)
                }
            }
            return
        }
        if (!settings.hostLinkEnabled.value) {
            _hostPorts.value = emptyList()
            return
        }
        val mgr = hostLinkManager ?: run {
            _hostPorts.value = emptyList()
            return
        }
        _portsLoading.value = _hostPorts.value.isEmpty()
        portsWatchJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val link = mgr.ensureConnected()
                    HostPortsService(link).watch(2000).collect { list ->
                        _hostPorts.value = list.sortedBy { it.port }
                        _portsLoading.value = false
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                _portsLoading.value = false
                refreshHostPorts()
            }
        }
    }

    fun probeHostPort(port: Int) {
        val http = httpConfig()
        if (http != null) {
            viewModelScope.launch {
                try {
                    val open = withContext(Dispatchers.IO) {
                        HttpAcpApi.probePort(http.first, http.second, port)
                    }
                    _portProbeResults.update { it + (port to open) }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    postFeedback(t.message.orEmpty(), "Port probe failed", QueueFeedbackTone.Error)
                }
            }
            return
        }
        if (!settings.hostLinkEnabled.value) return
        val mgr = hostLinkManager ?: return
        viewModelScope.launch {
            try {
                val open = withContext(Dispatchers.IO) {
                    mgr.withLink { link -> HostPortsService(link).probe(port) }
                }
                _portProbeResults.update { it + (port to open) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                postFeedback(t.message.orEmpty(), "Port probe failed", QueueFeedbackTone.Error)
            }
        }
    }

    fun refreshHostPorts() {
        val http = httpConfig()
        if (http != null) {
            if (_portsLoading.value) return
            _portsLoading.value = true
            viewModelScope.launch {
                try {
                    val list = withContext(Dispatchers.IO) {
                        HttpAcpApi.listPorts(http.first, http.second)
                    }
                    _hostPorts.value = list.sortedBy { it.port }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    postFeedback(t.message.orEmpty(), "Ports fetch failed", QueueFeedbackTone.Error)
                } finally {
                    _portsLoading.value = false
                }
            }
            return
        }
        if (!settings.hostLinkEnabled.value) {
            _hostPorts.value = emptyList()
            return
        }
        val mgr = hostLinkManager ?: run {
            _hostPorts.value = emptyList()
            return
        }
        if (_portsLoading.value) return
        _portsLoading.value = true
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    mgr.withLink { link -> HostPortsService(link).list() }
                }
                _hostPorts.value = list.sortedBy { it.port }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                postFeedback(t.message.orEmpty(), "Ports fetch failed", QueueFeedbackTone.Error)
            } finally {
                _portsLoading.value = false
            }
        }
    }

    fun submitElicitation(values: Map<String, Any>) {
        val keeperId = keeperIdFromPane(_chat.value.pane) ?: return
        val client = acpRepo?.clientFor(keeperId) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client.respondElicitation("accept", JSONObject(values)) }
                .onFailure { t ->
                    postFeedback(t.message.orEmpty(), "Submit failed", QueueFeedbackTone.Error)
                }
        }
    }

    fun respondElicitationAction(action: String) {
        val keeperId = keeperIdFromPane(_chat.value.pane) ?: return
        val client = acpRepo?.clientFor(keeperId) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client.respondElicitation(action) }
                .onFailure { t ->
                    postFeedback(t.message.orEmpty(), "Elicitation failed", QueueFeedbackTone.Error)
                }
        }
    }

    private fun rebuildMergedAgents(
        keepers: List<KeeperSummary> = acpRepo?.keepers?.value.orEmpty(),
        sessions: Map<String, AcpSessionState> = acpRepo?.activeSessions?.value.orEmpty(),
    ) {
        val acpEnabled = acpAvailable()
        val acpAgents = if (acpEnabled) {
            keepers.map { keeper -> toQueueAgent(keeper, sessions[keeper.id]) }
        } else {
            emptyList()
        }
        val baseAgents = _qsrvAgents.value.ifEmpty { _herdrAgents.value }
        val merged = (baseAgents + acpAgents)
            .distinctBy(QueueAgent::pane)
            .byPriority()
        _ui.update { cur ->
            val nextState = cur.state.copy(agents = merged)
            val nextEverLoaded = cur.everLoaded || acpAgents.isNotEmpty() || _herdrAgents.value.isNotEmpty()
            if (cur.state.agents == merged && cur.everLoaded == nextEverLoaded) cur
            else cur.copy(state = nextState, everLoaded = nextEverLoaded)
        }
        val pending = pendingOpenPane
        if (pending != null && merged.any { it.pane == pending }) {
            pendingOpenPane = null
            openChat(pending)
        }
        if (acpEnabled) {
            sessions.forEach { (keeperId, session) ->
                val pane = acpPaneId(keeperId)
                if (pane != _chat.value.pane) {
                    maybeDispatchQueuedOnTurnEnd(pane, keeperId, session)
                }
            }
        }
    }

    fun setHostLinkHost(hostId: Long) {
        val httpActive = httpConfig() != null
        herdrRefreshJob?.cancel()
        herdrRefreshJob = null
        closeHerdrService()
        hostThumbCache.evictAll()
        _herdrAgents.value = emptyList()
        if (!httpActive) {
            acpChatJob?.cancel()
            acpChatJob = null
            portsWatchJob?.cancel()
            portsWatchJob = null
            prevAcpTurnActive.clear()
            queuedDispatchJobs.values.forEach { it.cancel() }
            queuedDispatchJobs.clear()
            _queuedMessages.value = emptyMap()
            _hostPorts.value = emptyList()
            _portProbeResults.value = emptyMap()
            _activeElicitation.value = null
            if (keeperIdFromPane(_chat.value.pane) != null) {
                closeChat()
            }
            acpRepo?.resetForHostSwitch()
        }
        settings.setHostLinkHostId(hostId)
        val mgr = hostLinkManager ?: return
        mgr.setPreferredHostId(hostId)
        if (!settings.hostLinkEnabled.value) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                mgr.reconnect()
                if (!httpActive) {
                    runCatching { acpRepo?.probeRoutes() }
                    runCatching { acpRepo?.refreshKeepers() }
                }
            }
        }
    }

    fun reconnectHostLink() {
        val mgr = hostLinkManager ?: return
        if (!settings.hostLinkEnabled.value) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                mgr.reconnect()
                runCatching { acpRepo?.probeRoutes() }
                runCatching { acpRepo?.refreshKeepers() }
            }.onFailure { t ->
                postFeedback(t.message.orEmpty(), "HostLink failed", QueueFeedbackTone.Error)
            }
        }
    }

    suspend fun listHostFiles(path: String): List<HostFileEntry>? {
        if (!settings.hostLinkEnabled.value) return null
        val mgr = hostLinkManager ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { mgr.withLink { link -> HostFilesService(link).list(path) } }.getOrNull()
        }
    }

    suspend fun readHostFile(path: String): ByteArray? {
        if (!settings.hostLinkEnabled.value) return null
        val mgr = hostLinkManager ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { mgr.withLink { link -> HostFilesService(link).read(path) } }.getOrNull()
        }
    }

    suspend fun fetchHostThumb(path: String, maxPx: Int = 256): ByteArray? {
        val http = httpConfig()
        if (http != null) {
            return withContext(Dispatchers.IO) {
                try {
                    HttpAcpApi.fetchThumb(http.first, http.second, path, maxPx)
                        ?.takeIf { it.isNotEmpty() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
        }
        if (!settings.hostLinkEnabled.value) return null
        val mgr = hostLinkManager ?: return null
        // WebPortalCache owns decoded ImageBitmap caching keyed by (mtimeMs, size);
        // avoid returning stale bytes here when a file is overwritten at the same path.
        return withContext(Dispatchers.IO) {
            try {
                mgr.withLink { link -> HostFilesService(link).thumb(path, maxPx) }
                    ?.takeIf { it.isNotEmpty() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun watchHostFile(path: String): Flow<FileWatchEvent> = flow {
        if (!settings.hostLinkEnabled.value) return@flow
        val link = hostLinkManager?.ensureConnected() ?: return@flow
        HostFilesService(link).watch(listOf(path)).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun verifyMadeAssets(assets: List<MadeAsset>): Map<String, VerifyResult> {
        val http = httpConfig()
        if (assets.isEmpty() || (http == null && !settings.hostLinkEnabled.value)) return emptyMap()
        val targets = assets.mapNotNull { asset ->
            when {
                asset.port != null && asset.port > 0 -> VerifyTarget.Port(asset.id, asset.port)
                asset.kind == MadeKind.LINK -> null
                asset.pathOrUrl.startsWith("http://", ignoreCase = true) ||
                    asset.pathOrUrl.startsWith("https://", ignoreCase = true) -> null
                asset.pathOrUrl.isNotBlank() -> VerifyTarget.Path(asset.id, asset.pathOrUrl)
                else -> null
            }
        }
        if (targets.isEmpty()) return emptyMap()
        if (http != null) {
            return withContext(Dispatchers.IO) {
                try {
                    HttpAcpApi.verify(http.first, http.second, targets)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyMap()
                }
            }
        }
        val mgr = hostLinkManager ?: return emptyMap()
        return withContext(Dispatchers.IO) {
            try {
                mgr.withLink { link -> HostVerifyService(link).verify(targets) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyMap()
            }
        }
    }

    fun followTerminalLog(
        path: String,
        from: Long = 0L,
        tailBytes: Long = 65536L,
    ): Flow<FollowRecord> = flow {
        if (path.isBlank() || !settings.hostLinkEnabled.value) return@flow
        val link = hostLinkManager?.ensureConnected() ?: return@flow
        HostKeeperFollowService(link).follow(path, from, tailBytes).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun fetchTerminalBlob(path: String, start: Long, hash: String): ByteArray? {
        if (path.isBlank() || start < 0L || hash.isBlank() || !settings.hostLinkEnabled.value) return null
        val mgr = hostLinkManager ?: return null
        return withContext(Dispatchers.IO) {
            try {
                mgr.withLink { link -> HostKeeperFollowService(link).blob(path, start, hash) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

    suspend fun resolveChatFilePath(rawPath: String, cwd: String): List<String> {
        if (!settings.hostLinkEnabled.value) return emptyList()
        val mgr = hostLinkManager ?: return emptyList()
        val cleaned = rawPath
            .trim()
            .trim('"', '\'', '`')
            .replace(FILE_PATH_LINE_COL_SUFFIX, "")
            .trim()
        if (cleaned.isBlank()) return emptyList()
        val candidates = buildList {
            add(cleaned)
            if (!cleaned.startsWith("/") && !cleaned.startsWith("~") && cwd.isNotBlank()) {
                add("${cwd.trimEnd('/')}/$cleaned")
            }
        }.distinct()
        return withContext(Dispatchers.IO) {
            runCatching {
                mgr.withLink { link ->
                    val files = HostFilesService(link)
                    val directHits = candidates.filter { candidate ->
                        val st = runCatching { files.stat(candidate) }.getOrNull()
                        st != null && st.kind != "dir" && st.kind != "directory"
                    }
                    if (directHits.isNotEmpty()) return@withLink directHits.distinct()
                    val basename = cleaned.substringAfterLast('/')
                    if (basename.isBlank()) return@withLink emptyList()
                    val res = files.search(
                        root = cwd.ifBlank { "~" },
                        query = basename,
                        kind = "file",
                        maxResults = 10,
                    )
                    res.entries
                        .mapNotNull { it.path.ifBlank { it.name }.takeIf(String::isNotBlank) }
                        .distinct()
                }
            }.getOrDefault(emptyList())
        }
    }

    suspend fun searchHostFiles(
        root: String,
        query: String,
        modifiedWithinSeconds: Int? = null,
    ): FileSearchResult? {
        if (!settings.hostLinkEnabled.value) return null
        val mgr = hostLinkManager ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                mgr.withLink { link ->
                    val res = HostFilesService(link).search(
                        root = root,
                        query = query,
                        modifiedWithinSeconds = modifiedWithinSeconds,
                    )
                    val homePrefix = link.hostInfo?.home?.trimEnd('/').orEmpty()
                    val hits = res.entries.map { entry ->
                        val rawPath = entry.path.ifBlank { entry.name }
                        val rel = when {
                            homePrefix.isNotEmpty() && rawPath.startsWith("$homePrefix/") ->
                                rawPath.removePrefix("$homePrefix/")
                            rawPath.startsWith("~/") -> rawPath.removePrefix("~/")
                            else -> rawPath.trimStart('/')
                        }
                        FileHit(
                            path = rel,
                            name = entry.name.ifBlank { rel.substringAfterLast('/') },
                            isDir = entry.kind == "dir" || entry.kind == "directory",
                            size = entry.size,
                            mtimeMs = entry.mtimeMs,
                        )
                    }
                    FileSearchResult(
                        hits = hits,
                        total = hits.size,
                        tookMs = res.elapsedMs.toDouble(),
                    )
                }
            }.getOrNull()
        }
    }

    suspend fun startAcpSession(agentId: String, cwd: String): String? {
        val repo = acpRepo ?: return null
        if (!acpAvailable()) {
            postFeedback("", "Configure qsrv URL or enable HostLink in Settings", QueueFeedbackTone.Warning)
            return null
        }
        return try {
            val keeper = withContext(Dispatchers.IO) {
                val started = repo.startSession(agentId, cwd)
                runCatching { repo.refreshKeepers() }
                started
            }
            val pane = acpPaneId(keeper.id)
            openChat(pane)
            pane
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            postFeedback(t.message.orEmpty(), "ACP start failed", QueueFeedbackTone.Error)
            null
        }
    }

    suspend fun loadAcpHistory(agentId: String, cwd: String? = null): List<AcpPastSession> {
        val repo = acpRepo ?: throw IllegalStateException("HostLink is unavailable")
        if (!acpAvailable()) {
            throw IllegalStateException("Configure qsrv URL or enable HostLink in Settings")
        }
        return withContext(Dispatchers.IO) {
            repo.listHistory(agentId, cwd)
        }
    }

    suspend fun resumeAcpSession(agentId: String, cwd: String, sessionId: String): String? {
        val repo = acpRepo ?: return null
        if (!acpAvailable()) {
            postFeedback("", "Configure qsrv URL or enable HostLink in Settings", QueueFeedbackTone.Warning)
            return null
        }
        val viaHttp = httpConfig() != null
        return try {
            val keeper = withContext(Dispatchers.IO) {
                if (viaHttp) {
                    val started = repo.startSession(agentId, cwd, sessionId = sessionId)
                    runCatching { repo.refreshKeepers() }
                    started
                } else {
                    val started = repo.startSession(agentId, cwd)
                    try {
                        repo.attachKeeper(started.id, sessionIdOverride = sessionId)
                    } catch (e: CancellationException) {
                        withContext(NonCancellable + Dispatchers.IO) {
                            runCatching { repo.killKeeper(started.id) }
                        }
                        throw e
                    } catch (t: Throwable) {
                        withContext(NonCancellable + Dispatchers.IO) {
                            runCatching { repo.killKeeper(started.id) }
                        }
                        throw t
                    }
                    runCatching { repo.refreshKeepers() }
                    started
                }
            }
            val pane = acpPaneId(keeper.id)
            openChat(pane)
            pane
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            postFeedback(t.message.orEmpty(), "ACP resume failed", QueueFeedbackTone.Error)
            null
        }
    }

    fun killAcpSession(keeperId: String) {
        val repo = acpRepo ?: return
        val pane = acpPaneId(keeperId)
        prevAcpTurnActive.remove(pane)
        queuedDispatchJobs.remove(pane)?.cancel()
        clearQueuedMessages(pane)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repo.killKeeper(keeperId) } }
                .onFailure { t ->
                    postFeedback(t.message.orEmpty(), "Kill failed", QueueFeedbackTone.Error)
                }
            if (keeperIdFromPane(_chat.value.pane) == keeperId) {
                closeChat()
            }
        }
    }

    fun cancelActiveAcpTurn() {
        val keeperId = keeperIdFromPane(_chat.value.pane) ?: return
        val client = acpRepo?.clientFor(keeperId) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { client.cancel() }
                .onFailure { t ->
                    postFeedback(t.message.orEmpty(), "Cancel failed", QueueFeedbackTone.Error)
                }
        }
    }

    fun setAcpMode(modeId: String) {
        val keeperId = keeperIdFromPane(_chat.value.pane) ?: return
        val client = acpRepo?.clientFor(keeperId) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                client.setMode(modeId)
                postFeedback("mode → $modeId", "Mode updated", QueueFeedbackTone.Success)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                postFeedback(t.message.orEmpty(), "Mode switch failed", QueueFeedbackTone.Error)
            }
        }
    }

    fun setAcpConfigOption(configId: String, value: Any) {
        val keeperId = keeperIdFromPane(_chat.value.pane) ?: return
        val client = acpRepo?.clientFor(keeperId) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                client.setConfigOption(configId, value)
                postFeedback("$configId → $value", "Option updated", QueueFeedbackTone.Success)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                postFeedback(t.message.orEmpty(), "Option update failed", QueueFeedbackTone.Error)
            }
        }
    }

    fun forkAcpSession() {
        if (forkJob?.isActive == true) return
        val pane = _chat.value.pane ?: return
        val keeperId = keeperIdFromPane(pane) ?: return
        val repo = acpRepo ?: return
        if (!acpAvailable()) {
            postFeedback("", "Configure qsrv URL or enable HostLink in Settings", QueueFeedbackTone.Warning)
            return
        }
        val viaHttp = httpConfig() != null
        val client = repo.clientFor(keeperId) ?: run {
            postFeedback("", "ACP session is not attached", QueueFeedbackTone.Error)
            return
        }
        val keeper = repo.keepers.value.firstOrNull { it.id == keeperId }
        val agentId = keeper?.agent.orEmpty()
        if (agentId.isBlank()) {
            postFeedback("", "Cannot fork: unknown agent", QueueFeedbackTone.Error)
            return
        }
        val cwd = _chat.value.cwd.ifBlank { keeper?.cwd.orEmpty() }
        forkJob = viewModelScope.launch {
            try {
                val newKeeper = withContext(Dispatchers.IO) {
                    val newSid = client.forkSession(cwd)
                    if (viaHttp) {
                        val started = repo.startSession(agentId, cwd, sessionId = newSid)
                        runCatching { repo.refreshKeepers() }
                        started
                    } else {
                        val started = repo.startSession(agentId, cwd)
                        try {
                            repo.attachKeeper(started.id, sessionIdOverride = newSid)
                        } catch (e: CancellationException) {
                            withContext(NonCancellable + Dispatchers.IO) {
                                runCatching { repo.killKeeper(started.id) }
                            }
                            throw e
                        } catch (t: Throwable) {
                            withContext(NonCancellable + Dispatchers.IO) {
                                runCatching { repo.killKeeper(started.id) }
                            }
                            throw t
                        }
                        runCatching { repo.refreshKeepers() }
                        started
                    }
                }
                openChat(acpPaneId(newKeeper.id))
                postFeedback("", "Session forked", QueueFeedbackTone.Success)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                postFeedback(t.message.orEmpty(), "Fork failed", QueueFeedbackTone.Error)
            }
        }
    }

    private suspend fun refreshAcpKeepersSuspended(): Boolean {
        val repo = acpRepo ?: return false
        val canRefresh = httpConfig() != null || (settings.hostLinkEnabled.value && hasHostLinkOrSshHost())
        if (!canRefresh) return false
        return withContext(Dispatchers.IO) {
            runCatching {
                repo.refreshKeepers()
                if (repo.availableRoutes.value.isEmpty()) {
                    runCatching { repo.probeRoutes() }
                }
                true
            }.getOrDefault(false)
        }
    }

    private fun refreshAcpKeepersAsync() {
        val repo = acpRepo ?: return
        val canRefresh = httpConfig() != null || (settings.hostLinkEnabled.value && hasHostLinkOrSshHost())
        if (!canRefresh) return
        if (acpRefreshJob?.isActive == true) return
        acpRefreshJob = viewModelScope.launch {
            refreshAcpKeepersSuspended()
        }
    }

    private fun recoverHostLinkAndAcp() {
        if (application == null || !acpAvailable()) return
        val viaHttp = httpConfig() != null
        if (!viaHttp && !hasHostLinkOrSshHost()) return
        val mgr = hostLinkManager
        if (mgr != null && settings.hostLinkEnabled.value && hasHostLinkOrSshHost()) {
            val st = mgr.state.value
            if (st is HostLinkState.Disconnected || st is HostLinkState.Error) {
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching { mgr.reconnect() }
                }
            }
        }
        refreshAcpKeepersAsync()
        val currentPane = _chat.value.pane
        val keeperId = keeperIdFromPane(currentPane)
        if (currentPane != null && keeperId != null) {
            val existingClient = acpRepo?.clientFor(keeperId)
            if (existingClient == null || existingClient.isClosed) {
                openChat(currentPane)
            }
        }
    }

    /**
     * Tầng UI (QueueDestination) đẩy trạng thái mạng vào đây — VM không giữ
     * NetworkCallback nên không rò sau khi VM chết, cũng không cần Context.
     * false->true: đánh dấu reconnect (vòng chat đọc flag này để reset backoff
     * về base) rồi đá poll ngay nếu đang mở chat — không đợi hết nhịp delay cũ.
     */
    fun setOnline(online: Boolean) {
        viewModelScope.launch {
            val was = _isOnline.value
            _isOnline.value = online
            if (!online) {
                // Mất mạng: ngắt SSE/long-poll ngay để khỏi treo 90s nửa mở; vòng poll tự ngủ.
                eventsConn.getAndSet(null)?.let { runCatching { it.disconnect() } }
                syncBlockedPolling()
                return@launch
            }
            if (!was) {
                chatReconnectPending = true
                // Ngắt socket nửa mở và khởi lại poll/chat/blocked ngay, không đợi backoff cũ.
                eventsConn.getAndSet(null)?.let { runCatching { it.disconnect() } }
                if (pollingMode != QueuePollingMode.Stopped) {
                    pollJob?.cancel(); pollJob = null
                    syncPollingMode()
                }
                if (_chat.value.pane != null && keeperIdFromPane(_chat.value.pane) == null) {
                    chatJob?.cancel(); chatJob = null
                    syncChatPolling()
                    syncBlockedPolling()
                    refreshDiff(_chat.value.pane!!, _chat.value.rev)
                }
                recoverHostLinkAndAcp()
            }
        }
    }

    // ── SESSION: NEW / RESUME + model (opencode & agy) ───────────────────────
    private val _launchDirs = MutableStateFlow<List<LaunchDir>>(emptyList())
    val launchDirs: StateFlow<List<LaunchDir>> = _launchDirs.asStateFlow()

    private val _launchSessions = MutableStateFlow(LaunchSessionsState())
    val launchSessions: StateFlow<LaunchSessionsState> = _launchSessions.asStateFlow()
    private val launchSessionsSeq = AtomicLong(0)

    private val _launchModels = MutableStateFlow<ModelsUiState?>(null)
    val launchModels: StateFlow<ModelsUiState?> = _launchModels.asStateFlow()
    private val launchModelsSeq = AtomicLong(0)

    private val _chatModels = MutableStateFlow<ModelsUiState?>(null)
    val chatModels: StateFlow<ModelsUiState?> = _chatModels.asStateFlow()
    private val chatModelsSeq = AtomicLong(0)

    /** Pane vừa mở/resume xong nhưng /state chưa kịp thấy agent — chờ rồi tự mở chat. */
    private var pendingOpenPane: String? = null

    private fun collectLocalLaunchDirs(): List<LaunchDir> {
        val homePrefix = hostLinkManager?.currentLink()?.hostInfo?.home?.trimEnd('/').orEmpty()
        fun shortenPath(path: String): String {
            val trimmed = path.trim()
            return when {
                homePrefix.isNotEmpty() && trimmed == homePrefix -> "~"
                homePrefix.isNotEmpty() && trimmed.startsWith("$homePrefix/") ->
                    "~/" + trimmed.removePrefix("$homePrefix/")
                else -> trimmed
            }
        }
        val byPath = LinkedHashMap<String, LaunchDir>()
        for (keeper in acpRepo?.keepers?.value.orEmpty()) {
            val path = keeper.cwd.trim()
            if (path.isNotBlank() && !byPath.containsKey(path)) {
                byPath[path] = LaunchDir(
                    path = path,
                    short = shortenPath(path),
                    agent = keeper.agent,
                    name = keeper.title.orEmpty(),
                )
            }
        }
        for (agent in _herdrAgents.value) {
            val path = agent.cwd.trim()
            if (path.isNotBlank() && !byPath.containsKey(path)) {
                byPath[path] = LaunchDir(
                    path = path,
                    short = shortenPath(path),
                    agent = agent.agent.orEmpty(),
                    name = agent.name,
                )
            }
        }
        return byPath.values.toList()
    }

    private fun mergeLaunchDirs(primary: List<LaunchDir>, extra: List<LaunchDir>): List<LaunchDir> {
        if (extra.isEmpty()) return primary
        val byPath = LinkedHashMap<String, LaunchDir>()
        for (d in primary) {
            val key = d.path.trim()
            if (key.isNotBlank() && !byPath.containsKey(key)) byPath[key] = d
        }
        for (d in extra) {
            val key = d.path.trim()
            if (key.isNotBlank() && !byPath.containsKey(key)) byPath[key] = d
        }
        return byPath.values.toList()
    }

    /** Mở tấm SESSION: nạp thư mục gợi ý + danh sách session cũ (resume). */
    fun loadLaunchDirs() {
        val localDirs = collectLocalLaunchDirs()
        if (localDirs.isNotEmpty()) {
            _launchDirs.value = mergeLaunchDirs(_launchDirs.value, localDirs)
        }
        viewModelScope.launch {
            val c = client()
            val qsrvDirs = if (c != null) withContext(Dispatchers.IO) { c.launchRecent() }.orEmpty() else emptyList()
            val merged = mergeLaunchDirs(qsrvDirs, collectLocalLaunchDirs())
            if (merged.isNotEmpty() || qsrvDirs.isNotEmpty()) {
                _launchDirs.value = merged
            }
        }
        loadLaunchSessions()
    }

    fun loadLaunchSessions() {
        val seq = launchSessionsSeq.incrementAndGet()
        _launchSessions.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val c = client() ?: run {
                if (seq == launchSessionsSeq.get()) {
                    _launchSessions.value = LaunchSessionsState(error = "No qsrv URL in Settings")
                }
                return@launch
            }
            val r = withContext(Dispatchers.IO) { c.sessions() }
            persistAuthRecovery(c)
            if (seq != launchSessionsSeq.get()) return@launch
            _launchSessions.value = when (r) {
                is QueueClient.SessionsFetch.Ok -> LaunchSessionsState(
                    sessions = r.sessions,
                    error = if (r.sessions.isEmpty() && r.errors.isNotEmpty()) r.errors.values.first() else null,
                )
                is QueueClient.SessionsFetch.Failed -> {
                    if (r.needsAuth) _ui.update { it.copy(needsSetup = true) }
                    LaunchSessionsState(error = r.message)
                }
            }
        }
    }

    /** Nạp catalog model cho NEW SESSION (agent opencode/agy). */
    fun loadLaunchModels(agent: String, cwd: String) {
        if (agent != "opencode" && agent != "agy") {
            launchModelsSeq.incrementAndGet()
            _launchModels.value = null
            return
        }
        val seq = launchModelsSeq.incrementAndGet()
        _launchModels.update { prev ->
            if (prev != null && prev.agent == agent) prev.copy(loading = true, error = null)
            else ModelsUiState(loading = true, agent = agent)
        }
        viewModelScope.launch {
            val c = client() ?: run {
                if (seq == launchModelsSeq.get()) {
                    _launchModels.value = ModelsUiState(agent = agent, error = "No qsrv URL in Settings")
                }
                return@launch
            }
            val r = withContext(Dispatchers.IO) { c.models(agent = agent, cwd = cwd) }
            persistAuthRecovery(c)
            if (seq != launchModelsSeq.get()) return@launch
            _launchModels.value = when (r) {
                is QueueClient.ModelsFetch.Ok -> ModelsUiState(
                    agent = r.agent.ifBlank { agent },
                    current = r.current,
                    models = r.models,
                )
                is QueueClient.ModelsFetch.Failed -> ModelsUiState(agent = agent, error = r.message)
            }
        }
    }

    /** Nạp model hiện tại + catalog của pane đang chat. */
    fun loadChatModels() {
        val pane = _chat.value.pane ?: return
        val keeperId = keeperIdFromPane(pane)
        if (keeperId != null) {
            val repo = acpRepo ?: return
            val client = repo.clientFor(keeperId) ?: return
            val keeper = repo.keepers.value.firstOrNull { it.id == keeperId }
                ?: KeeperSummary(id = keeperId, agent = "", cwd = client.state.value.cwd, state = "unknown")
            _chatModels.value = toModelsUiState(keeper, client.state.value)
            return
        }
        val seq = chatModelsSeq.incrementAndGet()
        _chatModels.update { prev ->
            if (prev?.current != null) prev.copy(loading = true, error = null)
            else ModelsUiState(loading = true, agent = prev?.agent.orEmpty())
        }
        viewModelScope.launch {
            val c = client() ?: run {
                if (seq == chatModelsSeq.get() && _chat.value.pane == pane) {
                    _chatModels.value = ModelsUiState(error = "No qsrv URL in Settings")
                }
                return@launch
            }
            val r = withContext(Dispatchers.IO) { c.models(pane = pane) }
            persistAuthRecovery(c)
            if (seq != chatModelsSeq.get() || _chat.value.pane != pane) return@launch
            _chatModels.value = when (r) {
                is QueueClient.ModelsFetch.Ok ->
                    ModelsUiState(agent = r.agent, current = r.current, models = r.models)
                is QueueClient.ModelsFetch.Failed -> ModelsUiState(error = r.message)
            }
        }
    }

    /** Đổi model pane đang chat (opencode API / agy `/model <slug>`). */
    fun switchChatModel(providerID: String, id: String, variant: String?) {
        val pane = _chat.value.pane ?: return
        if (_chatModels.value?.switching == true) return
        val keeperId = keeperIdFromPane(pane)
        if (keeperId != null) {
            val client = acpRepo?.clientFor(keeperId) ?: return
            val configId = findModelConfigId(client.state.value) ?: run {
                postFeedback("", "Model selection unavailable for this session", QueueFeedbackTone.Warning)
                return
            }
            _chatModels.update { it?.copy(switching = true, error = null) }
            viewModelScope.launch {
                try {
                    withContext(Dispatchers.IO) { client.setConfigOption(configId, id) }
                    if (_chat.value.pane != pane) return@launch
                    val keeper = acpRepo?.keepers?.value?.firstOrNull { it.id == keeperId }
                        ?: KeeperSummary(id = keeperId, agent = "", cwd = client.state.value.cwd, state = "unknown")
                    _chatModels.value = toModelsUiState(keeper, client.state.value)?.copy(switching = false)
                    postFeedback("model → $id", "Model switched", QueueFeedbackTone.Success)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    _chatModels.update { it?.copy(switching = false, error = t.message) }
                    postFeedback(t.message.orEmpty(), "Model switch failed", QueueFeedbackTone.Error)
                }
            }
            return
        }
        _chatModels.update { it?.copy(switching = true, error = null) }
        viewModelScope.launch {
            val c = client() ?: run {
                _chatModels.update { it?.copy(switching = false, error = "No qsrv URL in Settings") }
                return@launch
            }
            val r = withContext(Dispatchers.IO) { c.switchModel(pane, providerID, id, variant) }
            persistAuthRecovery(c)
            if (_chat.value.pane != pane) return@launch
            when (r) {
                is QueueClient.Act.Ok -> {
                    _chatModels.update { st ->
                        if (st == null) st else {
                            val m = st.models.firstOrNull { it.providerID == providerID && it.id == id }
                            val v = variant?.takeIf { it.isNotBlank() }
                            st.copy(
                                switching = false,
                                error = null,
                                current = AgentModelRef(providerID, id, v, m?.name ?: id),
                            )
                        }
                    }
                    val suffix = variant?.takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty()
                    postFeedback("model → $id$suffix", "Model switched", QueueFeedbackTone.Success)
                }
                is QueueClient.Act.Conflict -> {
                    _chatModels.update { it?.copy(switching = false) }
                    postFeedback("State changed — try again", "Model switch conflict", QueueFeedbackTone.Warning)
                }
                is QueueClient.Act.Failed -> {
                    _chatModels.update { it?.copy(switching = false, error = r.message) }
                    if (r.needsAuth) _ui.update { it.copy(needsSetup = true) }
                    postFeedback(r.message, "Model switch failed", QueueFeedbackTone.Error)
                }
            }
        }
    }

    /** START/RESUME trên tấm SESSION: qsrv mở tab herdr; tự mở chat khi pane xuất hiện. */
    fun launch(req: LaunchRequest) {
        // Bỏ pending cũ (lần launch trước có thể chưa kịp thấy pane) — tránh tự nhảy
        // sang phiên cũ khi lần này đang mở phiên khác.
        pendingOpenPane = null
        viewModelScope.launch {
            val c = client() ?: run { postFeedback("", "No qsrv URL in Settings", QueueFeedbackTone.Error); return@launch }
            val r = withContext(Dispatchers.IO) { c.launch(req) }
            persistAuthRecovery(c)
            when (r) {
                is QueueClient.LaunchResult.Ok -> {
                    val where = req.cwd.substringAfterLast('/').ifBlank { req.cwd }
                    val msg = when {
                        r.reused -> "Opening ${req.agent}…"
                        !req.sessionId.isNullOrBlank() -> "Resuming ${req.agent} in $where…"
                        else -> "Starting ${req.agent} in $where…"
                    }
                    postFeedback("", msg, QueueFeedbackTone.Success)
                    val target = r.pane.takeIf { it.isNotBlank() }
                    if (target != null) {
                        val known = _ui.value.state.agents.any { it.pane == target }
                        if (r.reused || known) {
                            pendingOpenPane = null
                            openChat(target)
                        } else if (req.agent.lowercase() in setOf("opencode", "agy")) {
                            // Chỉ tự vào chat cho opencode/agy (control plane mới; qsrv có
                            // trang rỗng cho agy chưa có conversation). Agent khác giữ luồng
                            // cũ: phiên hiện ở roster, user tự chạm.
                            pendingOpenPane = target
                        }
                    }
                    refreshNow()
                }
                is QueueClient.LaunchResult.Conflict ->
                    postFeedback("", r.message.ifBlank { "Launch conflict" }, QueueFeedbackTone.Warning)
                is QueueClient.LaunchResult.Failed -> {
                    if (r.needsAuth) _ui.update { it.copy(needsSetup = true) }
                    postFeedback(r.message, "Launch failed", QueueFeedbackTone.Error)
                }
            }
        }
    }

    // ── Dải trạng thái máy trên ô nhập ────────────────────────────────────
    // Đứng ở Queue là lúc quyết giao việc, nên bốn số cần là RAM/CPU ("máy còn
    // tải nổi không") và quota 5H/tuần ("còn lượt không") — user chốt 3/9.
    // Poller /machine dùng chung với Terminal; chỉ chạy khi app foreground (P4).
    @Volatile private var lastQuotaRequestTs = 0L

    private val machinePoller = MachinePoller(
        viewModelScope,
        { client() },
        {
            val now = System.currentTimeMillis()
            val needAutoRefresh = (now - lastQuotaRequestTs >= QUOTA_AUTO_REFRESH_MS)
            if (quotaWanted || needAutoRefresh) {
                lastQuotaRequestTs = now
                "1"
            } else null
        },
    )
    val machine: StateFlow<MachineUiState> get() = machinePoller.state
    /** True khi trang USAGE đang hiện — chỉ khi đó mới xin server làm mới quota. */
    @Volatile private var quotaWanted = false

    fun setQuotaWanted(wanted: Boolean) { quotaWanted = wanted }

    /** True khi dải máy còn muốn số (màn Queue đang hiện). */
    private var machineWanted = false

    /**
     * Nút ⟳ trên trang USAGE: bắn một phát `quota=force` ngay, không đợi nhịp
     * poll và không đợi TTL 10 phút của script. Bỏ luôn phản hồi — số mới sẽ
     * theo nhịp poll kế tiếp về, cái cần ở đây chỉ là ĐÁ cho server làm mới.
     */
    fun requestQuotaRefresh() {
        lastQuotaRequestTs = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) { client()?.machine("force") }
    }

    /**
     * Tab FILES (25/9): tìm file qua chỉ mục của qsrv. Chặn luồng — UI tự debounce
     * rồi gọi từ Dispatchers.IO. Chưa cấu hình Queue URL thì trả lỗi nhẹ nhàng
     * thay vì ném, ô search chỉ hiện dòng thông báo.
     */
    suspend fun searchFiles(query: String, scope: String = ""): FileSearchResult {
        val c = client()
            ?: return FileSearchResult(emptyList(), 0, 0.0, error = "No qsrv URL in Settings")
        val result = withContext(Dispatchers.IO) {
            when (val r = c.filesSearch(query, scope = scope)) {
                is QueueClient.FilesSearch.Ok -> r.result
                is QueueClient.FilesSearch.Failed ->
                    FileSearchResult(emptyList(), 0, 0.0, error = r.message)
            }
        }
        persistAuthRecovery(c)
        return result
    }

    private val switchMutex = Mutex()

    /**
     * Chuyển tài khoản Antigravity (agy) sang [target] — chỉ đổi token, KHÔNG reload phiên
     * nào (server có thể gõ /exit vào pane agy rảnh, quá mạnh tay để làm từ một nút). Xong
     * thì đá làm mới quota để dải USAGE đổi số.
     */
    fun switchAgyAccount(target: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!switchMutex.tryLock()) return@launch // Chống spam double-tap
            try {
                val c = client()
                if (c == null) {
                    postFeedback("", "No qsrv URL in Settings", QueueFeedbackTone.Error)
                    return@launch
                }
                when (val res = c.switchAgyAccount(target, reloadSessions = false)) {
                    is QueueClient.SwitchAccountResult.Ok -> {
                        postFeedback("", "Switched to ${res.acc}", QueueFeedbackTone.Success)
                        requestQuotaRefresh()
                    }
                    is QueueClient.SwitchAccountResult.Failed -> {
                        postFeedback(res.message, "Switch failed", QueueFeedbackTone.Error)
                    }
                }
            } finally {
                switchMutex.unlock()
            }
        }
    }

    /** Bật khi màn Queue hiện, tắt khi rời — không poll sau lưng người dùng. */
    fun setMachinePolling(active: Boolean) {
        machineWanted = active
        machinePoller.setWanted("queue", active)
    }

    private var pollJob: Job? = null
    private var pollingMode = QueuePollingMode.Stopped
    /** SSE (/events): qsrv hỗ trợ thì thay long-poll — lúc rảnh 0 request; 404 = server cũ. */
    @Volatile private var sseUnsupported = false
    private val eventsConn = AtomicReference<HttpURLConnection?>(null)
    private val configGen = AtomicLong(0)
    private var isAppActive = false
    private var isQueueVisible = false
    private var cachedClientUrl = ""
    private var cachedClientToken = ""
    private var cachedClient: QueueClient? = null
    private val refreshMutex = Mutex()
    private val uploadMutex = Mutex()
    private val feedbackSerial = AtomicLong(0)

    private fun postFeedback(
        raw: String,
        fallback: String,
        tone: QueueFeedbackTone,
    ) {
        val feedback = QueueFeedback(
            id = feedbackSerial.incrementAndGet(),
            text = normalizeQueueFeedbackText(raw, fallback),
            tone = tone,
        )
        _ui.update { it.copy(feedback = feedback) }
    }

    @Synchronized
    private fun client(): QueueClient? {
        val url = settings.queueUrl.value
        if (url.isBlank()) {
            cachedClient = null
            return null
        }
        val token = settings.queueToken.value
        if (cachedClient == null || url != cachedClientUrl || token != cachedClientToken) {
            cachedClientUrl = url
            cachedClientToken = token
            cachedClient = QueueClient(url, token)
        }
        return cachedClient
    }

    /** Persist auth recovery so later launches do not keep retrying a stale token. */
    private fun persistAuthRecovery(client: QueueClient) {
        if (!client.recoveredWithoutToken || settings.queueToken.value.isBlank()) return
        settings.setQueueToken("")
        _ui.update { it.copy(needsSetup = false) }
        postFeedback(
            raw = "Removed the stale qsrv token; using Tailscale identity",
            fallback = "qsrv connection recovered",
            tone = QueueFeedbackTone.Info,
        )
    }

    fun chatSeenRev(pane: String): String? = _chatSeen.value[pane] ?: settings.chatSeenRev(pane)

    /** Ô trên dải machine (28/9): user chọn trong CHAT SETTINGS, áp dụng ngay. */
    val stripCells: StateFlow<List<String>> get() = settings.stripCells
    fun saveStripCells(ids: List<String>) = settings.setStripCells(ids)
    /** Bật/tắt một ô, giữ nguyên thứ tự còn lại (bật lại thì về cuối). */
    fun toggleStripCell(id: String) {
        val cur = settings.stripCells.value
        saveStripCells(if (id in cur) cur - id else cur + id)
    }
    private fun markChatSeen(pane: String, rev: String) {
        if (rev.isBlank()) return
        settings.setChatSeenRev(pane, rev)
        _chatSeen.update { it + (pane to rev) }
    }

    private fun buildWindowedAcpChatUiState(
        keeper: KeeperSummary,
        state: AcpSessionState,
        window: Int,
        supportsFork: Boolean = false,
    ): ChatUiState {
        val raw = toChatUiState(keeper, state, supportsFork = supportsFork)
        val fullMessages = raw.messages
        val sliced = if (fullMessages.size > window) {
            fullMessages.subList(fullMessages.size - window, fullMessages.size).toList()
        } else {
            fullMessages
        }
        return raw.copy(
            messages = sliced,
            hasMore = fullMessages.size > window,
            total = fullMessages.size,
        )
    }

    private fun dispatchQueuedIfIdle(pane: String, keeperId: String) {
        if (_queuedMessages.value[pane].orEmpty().isEmpty()) return
        if (queuedDispatchJobs[pane]?.isActive == true) return
        val busyKey = "chat-send:$pane"
        lateinit var job: Job
        job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val ready = withTimeoutOrNull(2_000L) {
                    _ui.first { busyKey !in it.busyOps }
                    true
                } ?: false
                if (!ready) return@launch
                val client = acpRepo?.clientFor(keeperId) ?: return@launch
                if (client.state.value.turnActive || client.state.value.error != null) return@launch
                val next = popNextQueuedMessage(pane) ?: return@launch
                sendAcpChat(pane, keeperId, next, fromChat = (_chat.value.pane == pane), fromQueue = true)
            } finally {
                queuedDispatchJobs.remove(pane, job)
            }
        }
        val prev = queuedDispatchJobs.putIfAbsent(pane, job)
        if (prev != null) {
            if (prev.isActive) {
                job.cancel()
                return
            }
            queuedDispatchJobs.remove(pane, prev)
            if (queuedDispatchJobs.putIfAbsent(pane, job) != null) {
                job.cancel()
                return
            }
        }
        job.invokeOnCompletion { queuedDispatchJobs.remove(pane, job) }
        job.start()
    }

    private fun maybeDispatchQueuedOnTurnEnd(
        pane: String,
        keeperId: String,
        state: AcpSessionState,
    ) {
        val prevTurnActive = prevAcpTurnActive.put(pane, state.turnActive) ?: false
        if (prevTurnActive && !state.turnActive && state.error == null) {
            dispatchQueuedIfIdle(pane, keeperId)
        }
    }

    private suspend fun applyAcpSessionState(
        pane: String,
        keeper: KeeperSummary,
        state: AcpSessionState,
    ) {
        keeperIdFromPane(pane)?.let { maybeDispatchQueuedOnTurnEnd(pane, it, state) }
        if (_chat.value.pane != pane) return
        val window = acpMessageWindow
        val supportsFork = keeperIdFromPane(pane)?.let { acpRepo?.clientFor(it)?.supportsFork } ?: false
        val (windowedUiState, modelsState) = withContext(Dispatchers.Default) {
            buildWindowedAcpChatUiState(keeper, state, window, supportsFork = supportsFork) to toModelsUiState(keeper, state)
        }
        if (_chat.value.pane != pane) return
        _activeElicitation.value = state.pendingElicitation
        _chat.update { cur ->
            if (cur.pane != pane) return@update cur
            val keepAnswering = cur.answering &&
                windowedUiState.blocked != null &&
                windowedUiState.blocked.signature == cur.blocked?.signature
            windowedUiState.copy(
                sending = cur.sending,
                uploading = cur.uploading,
                uploadProgress = cur.uploadProgress,
                answering = keepAnswering,
            )
        }
        _chatModels.value = modelsState
        if (windowedUiState.rev.isNotBlank()) {
            markChatSeen(pane, windowedUiState.rev)
        }
    }

    /**
     * Mở màn chat của [pane]: có snapshot thì phát tin cũ NGAY (loading=false để
     * đọc được cả khi mất mạng), rồi vòng poll đọc ngầm trang mới và ghép tiếp
     * qua [ChatUiState.withFreshPage]. Chưa xem bao giờ mới hiện LOADING.
     */
    fun openChat(pane: String) {
        pendingOpenPane = null
        val keeperId = keeperIdFromPane(pane)
        if (keeperId != null) {
            chatJob?.cancel(); chatJob = null
            blockedJob?.cancel(); blockedJob = null
            acpChatJob?.cancel(); acpChatJob = null
            chatRefreshSeq.incrementAndGet()
            _chatModels.value = null
            chatModelsSeq.incrementAndGet()
            acpMessageWindow = ACP_MESSAGE_WINDOW_STEP

            val repo = acpRepo
            if (repo == null || !acpAvailable()) {
                _chat.value = ChatUiState(
                    pane = pane,
                    name = pane,
                    loading = false,
                    error = "Configure qsrv URL or enable HostLink",
                    isAcp = true,
                )
                return
            }

            val cachedKeeper = repo.keepers.value.firstOrNull { it.id == keeperId }
            val fallbackKeeper = cachedKeeper ?: KeeperSummary(
                id = keeperId,
                agent = "",
                cwd = "",
                state = "unknown",
            )
            val cachedState = repo.activeSessions.value[keeperId]
            val samePaneWithMessages = _chat.value.pane == pane && _chat.value.messages.isNotEmpty()
            val agent = _ui.value.state.agents.firstOrNull { it.pane == pane }
            if (cachedState != null && cachedState.items.size <= ACP_MESSAGE_WINDOW_STEP) {
                val cur = _chat.value
                val initialSupportsFork = repo.clientFor(keeperId)?.supportsFork ?: false
                val initial = buildWindowedAcpChatUiState(
                    fallbackKeeper,
                    cachedState,
                    acpMessageWindow,
                    supportsFork = initialSupportsFork,
                )
                _chat.value = if (cur.pane == pane) {
                    val keepAnswering = cur.answering &&
                        initial.blocked != null &&
                        initial.blocked.signature == cur.blocked?.signature
                    initial.copy(
                        sending = cur.sending,
                        uploading = cur.uploading,
                        uploadProgress = cur.uploadProgress,
                        answering = keepAnswering,
                    )
                } else {
                    initial
                }
                _chatModels.value = toModelsUiState(fallbackKeeper, cachedState)
                _activeElicitation.value = cachedState.pendingElicitation
            } else if (samePaneWithMessages) {
                _chat.update { it.copy(loading = cachedState == null, error = null, isAcp = true) }
            } else {
                _chat.value = ChatUiState(
                    pane = pane,
                    name = agent?.name?.takeIf { it.isNotBlank() } ?: fallbackKeeper.title ?: keeperId,
                    cwd = fallbackKeeper.cwd,
                    loading = cachedState == null,
                    isAcp = true,
                )
            }

            acpChatJob = viewModelScope.launch {
                if (cachedState != null && cachedState.items.size > ACP_MESSAGE_WINDOW_STEP) {
                    applyAcpSessionState(pane, fallbackKeeper, cachedState)
                }
                var attempt = 0
                while (isActive && _chat.value.pane == pane) {
                    var streamClosed = false
                    var closedCause: Throwable? = null
                    try {
                        val client = withContext(Dispatchers.IO) { repo.attachKeeper(keeperId) }
                        if (client.isClosed || client.closedCause.value != null) {
                            streamClosed = true
                            closedCause = client.closedCause.value
                        } else {
                            if (!client.state.value.turnActive &&
                                client.state.value.error == null &&
                                _queuedMessages.value[pane].orEmpty().isNotEmpty()
                            ) {
                                dispatchQueuedIfIdle(pane, keeperId)
                            }
                            try {
                                coroutineScope {
                                    val closeWatcher = launch {
                                        closedCause = client.closedCause.first { it != null }
                                        streamClosed = true
                                        this@coroutineScope.cancel()
                                    }
                                    var sawInitialState = false
                                    client.state.collect { state ->
                                        if (_chat.value.pane != pane) {
                                            this@coroutineScope.cancel()
                                            return@collect
                                        }
                                        if (sawInitialState) {
                                            attempt = 0
                                        } else {
                                            sawInitialState = true
                                        }
                                        val k = repo.keepers.value.firstOrNull { it.id == keeperId } ?: fallbackKeeper
                                        applyAcpSessionState(pane, k, state)
                                    }
                                    closeWatcher.cancel()
                                }
                            } catch (e: CancellationException) {
                                if (!isActive || !streamClosed) throw e
                            }
                        }
                        if (_chat.value.pane != pane) break
                        // Stream closed while viewing; detach stale client and retry while keeping existing messages visible.
                        repo.detachKeeper(keeperId)
                        val permanentHttp = (closedCause as? com.jossephus.chuchu.service.acp.HttpAcpException)?.code in setOf(401, 403, 404)
                        attempt++
                        if (permanentHttp || attempt > MAX_ACP_RECONNECT_ATTEMPTS) {
                            if (_chat.value.pane == pane) {
                                _chat.update {
                                    it.copy(
                                        loading = false,
                                        turnActive = false,
                                        error = closedCause?.message ?: "ACP connection closed",
                                        isAcp = true,
                                    )
                                }
                            }
                            break
                        }
                        if (_chat.value.pane == pane) {
                            _chat.update {
                                it.copy(
                                    loading = false,
                                    turnActive = false,
                                    error = "Reconnecting… (attempt $attempt/$MAX_ACP_RECONNECT_ATTEMPTS)",
                                    isAcp = true,
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        repo.detachKeeper(keeperId)
                        attempt++
                        if (attempt > MAX_ACP_RECONNECT_ATTEMPTS || _chat.value.pane != pane) {
                            if (_chat.value.pane == pane) {
                                _chat.update {
                                    it.copy(
                                        loading = false,
                                        turnActive = false,
                                        error = t.message ?: "ACP attach failed",
                                        isAcp = true,
                                    )
                                }
                            }
                            break
                        }
                        if (_chat.value.pane == pane) {
                            _chat.update {
                                it.copy(
                                    loading = false,
                                    turnActive = false,
                                    error = "Reconnecting… (attempt $attempt/$MAX_ACP_RECONNECT_ATTEMPTS)",
                                    isAcp = true,
                                )
                            }
                        }
                    }
                    val backoffMs = (1000L shl (attempt - 1).coerceIn(0, 3)).coerceAtMost(8000L)
                    delay(backoffMs)
                }
            }
            return
        }

        acpChatJob?.cancel(); acpChatJob = null
        _activeElicitation.value = null
        if (_chat.value.pane != pane) {
            // Đổi phiên ngay trong chat (dải agent 28/9): job poll cũ còn sống sẽ chặn
            // job mới ở guard isActive trong sync*Polling, còn chính nó thì tự thoát vì
            // pane đã đổi — kết quả là màn mới kẹt LOADING mãi. Huỷ TRƯỚC khi reset state
            // (kết quả bay về trễ đã có guard pane trong chatRefreshOnce nên không corrupt).
            chatJob?.cancel(); chatJob = null
            blockedJob?.cancel(); blockedJob = null
            // Vô hiệu trả lời đang bay của pane cũ (singleflight).
            chatRefreshSeq.incrementAndGet()
            // Model thuộc pane cũ — bỏ kẻo chip hiện model phiên trước trong lúc nạp pane mới.
            _chatModels.value = null
            chatModelsSeq.incrementAndGet()
            val cached = chatSnapshots.forPane(pane)
            val agent = _ui.value.state.agents.firstOrNull { it.pane == pane }
            val name = agent?.name?.takeIf { it.isNotBlank() }
                ?: cached?.name?.takeIf { it.isNotBlank() } ?: pane
            _chat.value = if (cached != null && (cached.messages.isNotEmpty() || cached.rev.isNotBlank())) {
                // Snapshot nguyên khung: tin + rev + cursor + meta — phát là đọc được liền.
                cached.copy(pane = pane, name = name, loading = false, error = null)
            } else {
                ChatUiState(pane = pane, name = name, loading = true)
            }
        }
        // Mở lại đúng pane đang xem: giữ nguyên tin, chỉ đảm bảo poll chạy.
        syncChatPolling()
        syncBlockedPolling()
        // Chỉ opencode + agy có model picker; agent chưa lộ diện (pane vừa launch)
        // cứ thử — qsrv có binding tạm nên trả lời ngay.
        val agent = _ui.value.state.agents.firstOrNull { it.pane == pane }?.agent
        if ((agent == null || agent == "opencode" || agent == "agy") && _chatModels.value == null) {
            loadChatModels()
        }
    }

    /** Đóng màn chat nhưng GIỮ snapshot — mở lại hiện ngay, offline vẫn đọc được. */
    fun closeChat() {
        val currentPane = _chat.value.pane
        if (currentPane != null && keeperIdFromPane(currentPane) == null) {
            chatSnapshots.store(currentPane, _chat.value)
        }
        acpChatJob?.cancel(); acpChatJob = null
        chatJob?.cancel(); chatJob = null
        blockedJob?.cancel(); blockedJob = null
        chatRefreshSeq.incrementAndGet()
        _activeElicitation.value = null
        _chatModels.value = null
        chatModelsSeq.incrementAndGet()
        _chat.value = ChatUiState()
    }

    private fun syncChatPolling() {
        val pane = _chat.value.pane
        val shouldRun = pane != null && keeperIdFromPane(pane) == null && isAppActive && isQueueVisible
        if (!shouldRun) { chatJob?.cancel(); chatJob = null; return }
        if (chatJob?.isActive == true) return
        chatJob = viewModelScope.launch {
            var backoff = 0L
            var wasOffline = false
            while (isActive && _chat.value.pane == pane) {
                // Mất mạng: KHÔNG gọi client.chat (kể cả long-poll cũng không),
                // chỉ ngủ ngắn rồi nhìn lại — log khỏi loè, pin khỏi thức, backoff
                // ĐÓNG BĂNG (không nhân, không reset) tới khi có mạng lại.
                if (!shouldPollChat(_isOnline.value)) {
                    wasOffline = true
                    delay(FOREGROUND_POLL_MS)
                    continue
                }
                val reconnected = wasOffline || chatReconnectPending
                wasOffline = false
                chatReconnectPending = false
                val t0 = System.currentTimeMillis()
                val failed = chatRefreshOnce(pane, waitSec = LONGPOLL_S)
                backoff = nextChatBackoff(backoff, reconnected, failed)
                val elapsed = System.currentTimeMillis() - t0
                delay(maxOf(backoff, MIN_GAP_MS - elapsed))
            }
        }
    }

    /**
     * Thẻ NEEDS YOU (21/9): chỉ hỏi `/blocked` khi phiên đang chat KẸT theo nhãn /state — mỗi lần
     * hỏi là qsrv đọc màn hình pane, nên lúc agent chạy bình thường không hỏi. Kẹt thì đọc lại
     * mỗi [BLOCKED_POLL_MS]: prompt đổi theo giây (trả lời xong có thể ra ngay prompt kế).
     */
    private fun syncBlockedPolling() {
        val pane = _chat.value.pane
        if (keeperIdFromPane(pane) != null) {
            blockedJob?.cancel(); blockedJob = null
            return
        }
        val agent = pane?.let { p -> _ui.value.state.agents.firstOrNull { it.pane == p } }
        val isBlocked = agent?.state == AgentState.Blocked
        val wanted = pane != null && isAppActive && isQueueVisible && isBlocked && _isOnline.value
        if (!wanted) {
            blockedJob?.cancel(); blockedJob = null
            if (!isBlocked && (_chat.value.blocked != null || _chat.value.answered != null)) {
                _chat.update { it.copy(blocked = null, answered = null) }
            }
            return
        }
        if (blockedJob?.isActive == true) return
        blockedJob = viewModelScope.launch {
            while (isActive && _chat.value.pane == pane) {
                blockedRefreshOnce(pane)
                delay(BLOCKED_POLL_MS)
            }
        }
    }

    private suspend fun blockedRefreshOnce(pane: String) {
        val c = client() ?: return
        val r = withContext(Dispatchers.IO) { c.blocked(pane) }
        if (_chat.value.pane != pane) return
        // Lỗi tạm (herdr bận, mạng): giữ thẻ đang xem, lần poll sau đọc lại.
        if (r !is QueueClient.BlockedFetch.Ok) return
        _chat.update { cur ->
            // Prompt đổi hay biến mất sau khi đã trả lời → câu trả lời đã "ăn", mở khoá thẻ.
            val answered = cur.answered?.takeIf { r.prompt?.signature == cur.blocked?.signature }
            cur.copy(blocked = r.prompt, answered = answered)
        }
    }

    /** Chạm một lựa chọn trên thẻ NEEDS YOU: qsrv gõ đúng MỘT chữ số vào pane (không Enter). */
    fun answerBlocked(n: Int) {
        val cur = _chat.value
        val pane = cur.pane ?: return
        val keeperId = keeperIdFromPane(pane)
        if (keeperId != null) {
            val opt = cur.blocked?.options?.firstOrNull { it.n == n } ?: return
            if (cur.answering) return
            val client = acpRepo?.clientFor(keeperId) ?: return
            _chat.update { it.copy(answering = true) }
            viewModelScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        when {
                            opt.optionId.startsWith("elicit:") -> {
                                client.respondElicitation(if (opt.optionId == "elicit:decline") "decline" else "cancel")
                            }
                            opt.optionId.isBlank() -> client.cancelPermission()
                            else -> client.respondPermission(opt.optionId)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    postFeedback(t.message.orEmpty(), "Answer failed", QueueFeedbackTone.Error)
                } finally {
                    if (_chat.value.pane == pane) _chat.update { it.copy(answering = false) }
                }
            }
            return
        }
        val promptSig = cur.blocked?.signature ?: return
        if (cur.answering || cur.answered != null || cur.blocked.options.none { it.n == n }) return
        _chat.update { it.copy(answering = true) }
        viewModelScope.launch {
            val r = try {
                val c = client() ?: return@launch
                withContext(Dispatchers.IO) { c.blockedAnswer(pane, n) }.also { persistAuthRecovery(c) }
            } finally {
                if (_chat.value.pane == pane) _chat.update { it.copy(answering = false) }
            }
            if (_chat.value.pane != pane) return@launch
            when (r) {
                is QueueClient.Act.Ok -> {
                    _chat.update { it.copy(answered = n) }
                    // Prompt vẫn y nguyên sau một lúc (số không ăn?) → mở khoá cho chạm lại.
                    delay(BLOCKED_LOCK_MS)
                    _chat.update {
                        if (it.pane == pane && it.blocked?.signature == promptSig && it.answered == n) {
                            it.copy(answered = null)
                        } else it
                    }
                }
                is QueueClient.Act.Conflict -> {
                    postFeedback("", "Prompt changed — reread", QueueFeedbackTone.Warning)
                    blockedRefreshOnce(pane)
                }
                is QueueClient.Act.Failed -> {
                    if (r.needsAuth) _ui.update { it.copy(needsSetup = true) }
                    postFeedback(r.message, "Answer failed", QueueFeedbackTone.Error)
                }
            }
        }
    }

    /** SUBMIT trên thẻ chọn nhiều (23/9): qsrv tích đúng các ô `ns` rồi Tab + gửi. Khoá thẻ như trả lời một số. */
    fun answerBlockedMulti(ns: List<Int>) {
        val cur = _chat.value
        val pane = cur.pane ?: return
        val prompt = cur.blocked ?: return
        val promptSig = prompt.signature
        if (cur.answering || cur.answered != null || !prompt.multi || ns.isEmpty()) return
        if (ns.any { n -> prompt.options.none { it.n == n && it.checkbox && !it.opensComposer } }) return
        _chat.update { it.copy(answering = true) }
        viewModelScope.launch {
            val r = try {
                val c = client() ?: return@launch
                withContext(Dispatchers.IO) { c.blockedAnswerMulti(pane, ns) }.also { persistAuthRecovery(c) }
            } finally {
                if (_chat.value.pane == pane) _chat.update { it.copy(answering = false) }
            }
            if (_chat.value.pane != pane) return@launch
            when (r) {
                is QueueClient.Act.Ok -> {
                    _chat.update { it.copy(answered = BLOCKED_MULTI_SENT) }
                    delay(BLOCKED_LOCK_MS)
                    _chat.update {
                        if (it.pane == pane && it.blocked?.signature == promptSig && it.answered == BLOCKED_MULTI_SENT) {
                            it.copy(answered = null)
                        } else it
                    }
                }
                is QueueClient.Act.Conflict -> {
                    postFeedback("", "Prompt changed — reread", QueueFeedbackTone.Warning)
                    blockedRefreshOnce(pane)
                }
                is QueueClient.Act.Failed -> {
                    if (r.needsAuth) _ui.update { it.copy(needsSetup = true) }
                    postFeedback(r.message, "Submit failed", QueueFeedbackTone.Error)
                }
            }
        }
    }

    /** true nếu hỏng. Trang mới về thì GHÉP với tin cũ hơn đã tải (offset là vị trí byte, ổn định). */
    private suspend fun readHerdrPanePreview(pane: String): Boolean {
        if (!settings.hostLinkEnabled.value) return false
        val mgr = hostLinkManager ?: return false
        val text = withContext(Dispatchers.IO) {
            runCatching {
                mgr.withLink { link ->
                    herdrServiceFor(link)?.readPane(pane)
                }
            }.getOrNull()
        } ?: return false
        if (_chat.value.pane != pane) return false
        val msg = ChatMessage(
            role = "assistant",
            uuid = "herdr:$pane",
            ts = "",
            text = text.ifBlank { "(empty pane)" },
            offset = 0L,
        )
        _chat.update { cur ->
            cur.copy(
                messages = listOf(msg),
                rev = "herdr:${text.hashCode()}",
                loading = false,
                error = null,
            )
        }
        return true
    }

    private suspend fun chatRefreshOnce(pane: String, waitSec: Int): Boolean {
        val c = client() ?: run {
            if (readHerdrPanePreview(pane)) return false
            _chat.update { it.copy(loading = false, error = "qsrv is not configured yet") }
            return true
        }
        val cur0 = _chat.value
        val since = cur0.rev.takeIf { it.isNotBlank() }
        // OpenCode: hội thoại dài/chạy nền thì xin "mọi tin sau mốc" thay vì trang mới
        // nhất — tránh mất đoạn giữa khi >CHAT_PAGE tin đến lúc chat đóng (Paseo
        // direction:"after"). Provider khác giữ đường cũ tới khi có reader after.
        val after = if (cur0.file.startsWith("opencode:") && cur0.messages.isNotEmpty() && !cur0.loadingOlder) {
            cur0.afterCursor.takeIf { it > 0 } ?: cur0.messages.maxOfOrNull { it.offset }
        } else null
        val mySeq = chatRefreshSeq.incrementAndGet()
        val result = withContext(Dispatchers.IO) {
            val activeConn = AtomicReference<HttpURLConnection?>(null)
            val handle = currentCoroutineContext()[Job]?.invokeOnCompletion {
                activeConn.getAndSet(null)?.let { runCatching { it.disconnect() } }
            }
            try {
                c.chat(
                    pane,
                    limit = CHAT_PAGE,
                    sinceRev = since,
                    waitSec = waitSec,
                    after = after,
                    onConnection = if (waitSec > 0) { conn -> activeConn.set(conn) } else null,
                )
            } finally {
                handle?.dispose()
                activeConn.set(null)
            }
        }
        persistAuthRecovery(c)
        // Singleflight: trong lúc long-poll treo đã có lần refresh mới hơn
        // (reconnect đá poll, đổi pane) — trả lời này stale, bỏ.
        if (chatRefreshSeq.get() != mySeq) return false
        // Job đã bị huỷ (đổi pane/đóng chat/saveConfig) — không đụng state nữa.
        if (!currentCoroutineContext().isActive) return false
        if (_chat.value.pane != pane) return false
        // Rev đã nhích trong lúc bay (lần refresh khác vào trước): trang này tính
        // trên since cũ — chỉ ghép khi rev của nó vẫn mới hơn khung đang xem,
        // nếu không là lùi lịch sử (mất tin). Ngoại lệ: pane đổi NGUỒN transcript
        // (/clear, chọn session khác) hoặc server báo reset (rewind/truncate).
        val cur = _chat.value
        return when (val r = result) {
            is QueueClient.ChatFetch.Fresh -> {
                var page = r.page
                val sourceChanged = cur.file.isNotBlank() && page.file.isNotBlank()
                    && page.file != cur.file
                if (sourceChanged) loadChatModels()
                if (!sourceChanged && !page.reset && !isChatRevNewer(cur.rev, page.rev)) {
                    _chat.update { it.copy(loading = false, error = null) }
                    return false
                }
                if (after != null && !sourceChanged && !page.reset) {
                    _chat.update { st -> st.withAfterPage(page) }
                    // Còn tin mới hơn page: xin tiếp ngay, tối đa 10 trang để một
                    // phiên bận không giữ coroutine vô hạn.
                    var guard = 0
                    while (page.hasNewer && guard++ < 10) {
                        if (chatRefreshSeq.get() != mySeq || !currentCoroutineContext().isActive || _chat.value.pane != pane) {
                            return false
                        }
                        val nextAfter = page.afterCursor ?: _chat.value.afterCursor
                        if (nextAfter <= 0) break
                        val next = withContext(Dispatchers.IO) {
                            c.chat(pane, limit = CHAT_PAGE, after = nextAfter, waitSec = 0)
                        }
                        if (chatRefreshSeq.get() != mySeq || !currentCoroutineContext().isActive || _chat.value.pane != pane) {
                            return false
                        }
                        if (next !is QueueClient.ChatFetch.Fresh) break
                        page = next.page
                        val curNow = _chat.value
                        if (page.reset || (curNow.file.isNotBlank() && page.file.isNotBlank() && page.file != curNow.file)) {
                            _chat.update { st -> st.withFreshPage(page) }
                            break
                        }
                        // Trang 2+ của catch-up thường có CÙNG rev với trang 1 — chỉ dừng nếu rev thực sự cũ hơn.
                        if (curNow.rev.isNotBlank() && page.rev.isNotBlank() && isChatRevNewer(page.rev, curNow.rev)) break
                        _chat.update { st -> st.withAfterPage(page) }
                    }
                } else {
                    _chat.update { st -> st.withFreshPage(page) }
                }
                // Trang mới về là cất snapshot ngay — lần mở sau hiện liền, rớt mạng vẫn còn.
                // Nhánh Failed/Unchanged bên dưới cố tình KHÔNG đụng snapshot.
                chatSnapshots.store(pane, _chat.value)
                markChatSeen(pane, _chat.value.rev)
                false
            }
            QueueClient.ChatFetch.Unchanged -> { _chat.update { it.copy(loading = false, error = null) }; false }
            is QueueClient.ChatFetch.Failed -> {
                if (readHerdrPanePreview(pane)) return false
                _chat.update { it.copy(loading = false, error = r.message) }
                if (r.needsAuth) _ui.update { it.copy(needsSetup = true) }
                true
            }
        }
    }

    /** "tải thêm": trang cũ hơn trước cursor, nối lên đầu. */
    fun loadOlderChat() {
        val cur = _chat.value
        val pane = cur.pane ?: return
        val keeperId = keeperIdFromPane(pane)
        if (keeperId != null) {
            if (!cur.hasMore || cur.loadingOlder) return
            val repo = acpRepo ?: return
            val state = repo.clientFor(keeperId)?.state?.value
                ?: repo.activeSessions.value[keeperId]
                ?: return
            val keeper = repo.keepers.value.firstOrNull { it.id == keeperId }
                ?: KeeperSummary(id = keeperId, agent = "", cwd = state.cwd, state = "unknown")
            acpMessageWindow += ACP_MESSAGE_WINDOW_STEP
            _chat.update { it.copy(loadingOlder = true) }
            viewModelScope.launch {
                applyAcpSessionState(pane, keeper, state)
            }
            return
        }
        val before = cur.cursor ?: return
        if (cur.loadingOlder) return
        _chat.update { it.copy(loadingOlder = true) }
        viewModelScope.launch {
            val c = client() ?: run { _chat.update { it.copy(loadingOlder = false) }; return@launch }
            val result = withContext(Dispatchers.IO) { c.chat(pane, limit = CHAT_PAGE, before = before) }
            persistAuthRecovery(c)
            if (_chat.value.pane != pane) return@launch
            if (result is QueueClient.ChatFetch.Failed && result.needsAuth) {
                _ui.update { it.copy(needsSetup = true) }
            }
            _chat.update { st ->
                if (st.pane != pane || st.cursor != before) return@update st.copy(loadingOlder = false)
                when (result) {
                    is QueueClient.ChatFetch.Fresh -> {
                        val page = result.page
                        // Pane đổi nguồn trong lúc xin trang cũ -> trang này của
                        // session khác, bỏ (lần refresh kế sẽ nạp nguồn mới).
                        if (st.file.isNotBlank() && page.file.isNotBlank() && page.file != st.file) {
                            st.copy(loadingOlder = false)
                        } else {
                            val seen = st.messages.mapTo(HashSet()) { it.key }
                            val older = page.messages.filter { it.key !in seen }
                            st.copy(
                                messages = older + st.messages,
                                file = page.file.ifBlank { st.file },
                                cursor = page.cursor,
                                hasMore = page.hasMore,
                                loadingOlder = false,
                            )
                        }
                    }
                    else -> st.copy(loadingOlder = false, error = (result as? QueueClient.ChatFetch.Failed)?.message ?: st.error)
                }
            }
            // Trang cũ hơn cũng cất — mở lại là đủ cả đầu + đuôi, không phải tải thêm lại.
            chatSnapshots.store(pane, _chat.value)
        }
    }

    /**
     * ⊕ trong màn chat (16/9): tải một hoặc nhiều file tuần tự lên `~/inbox` trên host qua dufs
     * (cùng đường với ⊕ của terminal; chạy tuần tự để tránh HEAD→PUT đua nhau khi trùng tên file)
     * rồi trả về danh sách đường dẫn đã tải thành công để dán vào tin.
     */
    suspend fun uploadToInbox(items: List<InboxUploadItem>): List<String> {
        if (items.isEmpty()) return emptyList()
        val pane = _chat.value.pane
        val mgr = hostLinkManager
        val app = application
        if (settings.hostLinkEnabled.value && mgr != null && app != null && hasHostLinkOrSshHost()) {
            val sessionKey = keeperIdFromPane(pane) ?: pane?.takeIf { it.isNotBlank() } ?: "kohi"
            return uploadMutex.withLock {
                val uploadedPaths = mutableListOf<String>()
                var failed = 0
                var lastError: String? = null
                try {
                    items.forEachIndexed { index, item ->
                        if (_chat.value.pane == pane) {
                            _chat.update {
                                it.copy(
                                    uploading = true,
                                    uploadProgress = if (items.size > 1) "${index + 1}/${items.size}" else null,
                                )
                            }
                        }
                        try {
                            val result = withContext(Dispatchers.IO) {
                                mgr.withLink { link ->
                                    val input = item.open()
                                        ?: throw IllegalStateException("Could not open the file")
                                    input.use {
                                        HostTransferService(link).upload(sessionKey, item.name, it, item.length, app.cacheDir)
                                    }
                                }
                            }
                            uploadedPaths += result.path
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            failed++
                            lastError = t.message ?: t.javaClass.simpleName
                        }
                    }
                } finally {
                    if (_chat.value.pane == pane) {
                        _chat.update { it.copy(uploading = false, uploadProgress = null) }
                    }
                }
                val names = uploadedPaths.map { it.substringAfterLast('/') }
                val feedback = formatUploadBatchFeedback(names, failed, lastError)
                if (feedback.raw.isNotBlank() || feedback.fallback.isNotBlank()) {
                    postFeedback(feedback.raw, feedback.fallback, feedback.tone)
                }
                uploadedPaths
            }
        }
        val portal = settings.webPortalUrl.value.trim().trimEnd('/')
        if (portal.isBlank()) {
            postFeedback("", "No Web portal URL in Settings", QueueFeedbackTone.Error)
            return emptyList()
        }
        val home = _chat.value.home.ifBlank { "/home/a" }
        val uploader = InboxUploader("${portal.removeSuffix("/home")}/home/inbox")
        return uploadMutex.withLock {
            val batch = try {
                runInboxUploadBatch(
                    items = items,
                    onProgress = { progress ->
                        if (_chat.value.pane == pane) {
                            _chat.update { it.copy(uploading = true, uploadProgress = progress) }
                        }
                    },
                    uploadOne = { item ->
                        withContext(Dispatchers.IO) {
                            val input = item.open()
                                ?: return@withContext InboxUploader.Result.Failed("Could not open the file")
                            input.use { uploader.put(item.name, it, item.length) }
                        }
                    },
                )
            } finally {
                if (_chat.value.pane == pane) {
                    _chat.update { it.copy(uploading = false, uploadProgress = null) }
                }
            }
            val feedback = formatUploadBatchFeedback(batch.uploadedNames, batch.failedCount, batch.lastError)
            if (feedback.raw.isNotBlank() || feedback.fallback.isNotBlank()) {
                postFeedback(feedback.raw, feedback.fallback, feedback.tone)
            }
            batch.uploadedNames.map { "$home/inbox/$it" }
        }
    }

    /** Gửi từ màn chat. DSH tự xếp sau lượt đang chạy; agent khác nhận trực tiếp. */
    fun sendChat(text: String) {
        sendToPane(_chat.value.pane ?: return, text, fromChat = true)
    }

    /**
     * Gửi tới một pane từ hàng HỘI THOẠI (chip đang chọn) — cùng luật với màn chat, chỉ
     * khác không phụ thuộc màn chat đang mở. Khoá busyOps theo pane để nút GỬI biết chờ.
     *
     * Luôn gõ thẳng vào session (27/10, user: "nhắn thì cứ send cho session thôi") —
     * agent đang chạy thì TUI của nó tự nhận tin làm follow-up.
     */
    fun sendToPane(
        pane: String,
        text: String,
        fromChat: Boolean = false,
        clientMessageId: String? = null,
    ) {
        if (pane.isBlank() || text.isBlank()) return
        val keeperId = keeperIdFromPane(pane)
        if (keeperId != null) {
            sendAcpChat(pane, keeperId, text.trim(), fromChat)
            return
        }
        val key = "chat-send:$pane"
        if (key in _ui.value.busyOps) return
        val agent = _ui.value.state.agents.firstOrNull { it.pane == pane }
        _ui.update { it.copy(busyOps = it.busyOps + key) }
        if (fromChat) _chat.update { it.copy(sending = true) }
        val baseMsgs = if (_chat.value.pane == pane) _chat.value.messages else chatSnapshots.forPane(pane)?.messages.orEmpty()
        val known = knownUserUuids(baseMsgs, text)
        val msgId = clientMessageId?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString()
        val pend = PendingSend(
            id = pendingSeq.incrementAndGet(),
            pane = pane,
            text = text.trim(),
            at = System.currentTimeMillis(),
            known = known,
            clientMessageId = msgId,
        )
        _pending.update { it + (pane to (it[pane].orEmpty() + pend)) }
        viewModelScope.launch {
            try {
                val c = client() ?: run {
                    if (sendHerdrFallback(pane, text.trim(), pend.id, agent, fromChat)) return@launch
                    postFeedback("", "No qsrv URL in Settings", QueueFeedbackTone.Error)
                    return@launch
                }
                val r = withContext(Dispatchers.IO) { c.chatSend(pane, text.trim(), msgId) }
                persistAuthRecovery(c)
                val name = agent?.name?.takeIf { it.isNotBlank() } ?: pane
                when (r) {
                    is QueueClient.Act.Ok -> {
                        setPendingState(pane, pend.id, PendingState.Queued)
                        // Tin chờ đã nằm trong chat thì band "Sent" là thừa; chỉ báo khi gửi từ ngoài chat.
                        if (_chat.value.pane != pane) postFeedback("", "Sent to $name", QueueFeedbackTone.Success)
                        // Đá 1 vòng chat nhanh sau nhịp nhỏ để qsrv/agent kịp ghi tin vào transcript;
                        // không huỷ long-poll bằng increment dư trước khi gọi.
                        if (_chat.value.pane == pane) {
                            launch { chatRefreshOnce(pane, waitSec = 0) }
                        }
                    }
                    is QueueClient.Act.Conflict -> {
                        setPendingState(pane, pend.id, PendingState.Failed)
                        postFeedback("", "Send again", QueueFeedbackTone.Warning)
                    }
                    is QueueClient.Act.Failed -> {
                        if (sendHerdrFallback(pane, text.trim(), pend.id, agent, fromChat)) return@launch
                        setPendingState(pane, pend.id, PendingState.Failed)
                        if (r.needsAuth) _ui.update { it.copy(needsSetup = true) }
                        postFeedback(r.message, "Send failed", QueueFeedbackTone.Error)
                    }
                }
            } finally {
                // Không tới được qsrv (chưa cấu hình, huỷ giữa chừng): tin không được nằm SENDING mãi.
                if (_pending.value[pane]?.any { it.id == pend.id && it.state == PendingState.Sending } == true) {
                    setPendingState(pane, pend.id, PendingState.Failed)
                }
                _ui.update { it.copy(busyOps = it.busyOps - key) }
                if (fromChat && _chat.value.pane == pane) _chat.update { it.copy(sending = false) }
            }
        }
    }

    private suspend fun sendHerdrFallback(
        pane: String,
        text: String,
        pendingId: Long,
        agent: QueueAgent?,
        fromChat: Boolean,
    ): Boolean {
        if (!settings.hostLinkEnabled.value) return false
        val mgr = hostLinkManager ?: return false
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                mgr.withLink { link ->
                    val svc = herdrServiceFor(link) ?: return@withLink false
                    svc.sendKeys(pane, text)
                    true
                }
            }.getOrDefault(false)
        }
        if (!ok) return false
        dismissPending(pane, pendingId)
        val name = agent?.name?.takeIf { it.isNotBlank() } ?: pane
        if (!fromChat) postFeedback("", "Sent to $name", QueueFeedbackTone.Success)
        if (_chat.value.pane == pane) {
            viewModelScope.launch { readHerdrPanePreview(pane) }
        }
        return true
    }

    private fun sendAcpChat(
        pane: String,
        keeperId: String,
        text: String,
        fromChat: Boolean,
        fromQueue: Boolean = false,
    ) {
        val repo = acpRepo ?: run {
            if (fromQueue) requeueFront(pane, text)
            postFeedback("", "HostLink is unavailable", QueueFeedbackTone.Error)
            return
        }
        val key = "chat-send:$pane"
        if (key in _ui.value.busyOps || repo.clientFor(keeperId)?.state?.value?.turnActive == true) {
            if (fromQueue) requeueFront(pane, text)
            else postFeedback("", "Agent is busy — tap STOP first", QueueFeedbackTone.Warning)
            return
        }
        _ui.update { it.copy(busyOps = it.busyOps + key) }
        if (fromChat) _chat.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            try {
                val client = withContext(Dispatchers.IO) {
                    repo.clientFor(keeperId) ?: repo.attachKeeper(keeperId)
                }
                if (client.state.value.turnActive) {
                    if (fromQueue) requeueFront(pane, text)
                    else postFeedback("", "Agent is busy — tap STOP first", QueueFeedbackTone.Warning)
                    return@launch
                }
                withContext(Dispatchers.IO) { client.prompt(text) }
            } catch (e: CancellationException) {
                if (fromQueue) requeueFront(pane, text)
                throw e
            } catch (t: Throwable) {
                if (fromQueue && t is com.jossephus.chuchu.service.acp.AcpRpcException && t.code == com.jossephus.chuchu.service.acp.AcpClient.BUSY_ERROR_CODE) {
                    requeueFront(pane, text)
                    return@launch
                }
                val msg = t.message ?: "ACP prompt failed"
                if (_chat.value.pane == pane) {
                    _chat.update { it.copy(error = msg) }
                }
                postFeedback(msg, "Send failed", QueueFeedbackTone.Error)
            } finally {
                _ui.update { it.copy(busyOps = it.busyOps - key) }
                if (fromChat && _chat.value.pane == pane) _chat.update { it.copy(sending = false) }
            }
        }
    }

    fun sendAcpWithImages(pane: String, text: String, imageUris: List<Uri>): Boolean {
        if (pane.isBlank()) return false
        val trimmed = text.trim()
        val cappedUris = imageUris.take(MAX_ACP_IMAGES)
        if (trimmed.isEmpty() && cappedUris.isEmpty()) return false
        val keeperId = keeperIdFromPane(pane) ?: run {
            if (trimmed.isNotEmpty()) {
                if ("chat-send:$pane" in _ui.value.busyOps) return false
                sendToPane(pane, trimmed, fromChat = _chat.value.pane == pane)
                return true
            }
            return false
        }
        val repo = acpRepo ?: run {
            postFeedback("", "HostLink is unavailable", QueueFeedbackTone.Error)
            return false
        }
        val key = "chat-send:$pane"
        if (key in _ui.value.busyOps || repo.clientFor(keeperId)?.state?.value?.turnActive == true) {
            postFeedback("", "Agent is busy — tap STOP first", QueueFeedbackTone.Warning)
            return false
        }
        if (cappedUris.isEmpty()) {
            sendAcpChat(pane, keeperId, trimmed, fromChat = _chat.value.pane == pane)
            return true
        }
        val app = application ?: run {
            postFeedback("", "Context unavailable", QueueFeedbackTone.Error)
            return false
        }
        val fromChat = _chat.value.pane == pane
        _ui.update { it.copy(busyOps = it.busyOps + key) }
        if (fromChat) _chat.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            try {
                val attachments = withContext(Dispatchers.IO) {
                    cappedUris.mapIndexed { idx, uri -> encodeAcpImage(app, uri, idx) }
                }
                val client = withContext(Dispatchers.IO) {
                    repo.clientFor(keeperId) ?: repo.attachKeeper(keeperId)
                }
                if (client.state.value.turnActive) {
                    postFeedback("", "Agent is busy — tap STOP first", QueueFeedbackTone.Warning)
                    return@launch
                }
                withContext(Dispatchers.IO) { client.prompt(trimmed, attachments) }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val msg = t.message ?: "ACP image send failed"
                if (_chat.value.pane == pane) {
                    _chat.update { it.copy(error = msg) }
                }
                postFeedback(msg, "Send failed", QueueFeedbackTone.Error)
            } finally {
                _ui.update { it.copy(busyOps = it.busyOps - key) }
                if (fromChat && _chat.value.pane == pane) _chat.update { it.copy(sending = false) }
            }
        }
        return true
    }

    private fun encodeAcpImage(app: Application, uri: Uri, index: Int): AcpImageAttachment {
        val resolver = app.contentResolver
        var displayName: String? = null
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0 && !c.isNull(col)) displayName = c.getString(col)
                }
            }
        }
        val name = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "image_${index + 1}.jpg"

        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: throw IllegalStateException("Could not open $name")

        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) {
            throw IllegalStateException("Could not decode $name")
        }
        var sampleSize = 1
        while (maxOf(rawW / sampleSize, rawH / sampleSize) > ACP_IMAGE_MAX_DIM_PX * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: throw IllegalStateException("Could not decode $name")

        var scaled: Bitmap? = null
        var rotated: Bitmap? = null
        val jpegBytes = try {
            val maxDim = maxOf(decoded.width, decoded.height)
            val sizedBitmap = if (maxDim > ACP_IMAGE_MAX_DIM_PX) {
                val scale = ACP_IMAGE_MAX_DIM_PX.toFloat() / maxDim.toFloat()
                val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) scaled = it
                }
            } else {
                decoded
            }
            val matrix = exifOrientationMatrix(orientation)
            val outputBitmap = if (matrix != null) {
                Bitmap.createBitmap(
                    sizedBitmap,
                    0,
                    0,
                    sizedBitmap.width,
                    sizedBitmap.height,
                    matrix,
                    true,
                ).also {
                    if (it !== sizedBitmap) rotated = it
                }
            } else {
                sizedBitmap
            }
            ByteArrayOutputStream().use { out ->
                // Re-encoding Bitmap as JPEG strips EXIF metadata.
                if (!outputBitmap.compress(Bitmap.CompressFormat.JPEG, ACP_IMAGE_JPEG_QUALITY, out)) {
                    throw IllegalStateException("Could not compress $name")
                }
                out.toByteArray()
            }
        } finally {
            rotated?.recycle()
            scaled?.recycle()
            decoded.recycle()
        }

        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        return AcpImageAttachment(mimeType = "image/jpeg", base64Data = b64, name = name)
    }

    private fun exifOrientationMatrix(orientation: Int): Matrix? {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return null
        }
        return m
    }

    /** Keep polling off while the app is paused, regardless of the visible route. */
    fun setAppActive(active: Boolean) {
        val wasActive = isAppActive
        isAppActive = active
        syncPollingMode()
        syncChatPolling()
        syncBlockedPolling()
        // machinePoller tự dừng khi setAppActive(false) — không xoá quotaWanted kẻo quay lại
        // trang USAGE sau khi tắt màn hình bị mất auto-refresh quota.
        machinePoller.setAppActive(active)
        if (active && !wasActive && _isOnline.value) {
            recoverHostLinkAndAcp()
        }
    }

    /** Select foreground cadence only while the Queue destination is composed. */
    fun setQueueVisible(visible: Boolean) {
        isQueueVisible = visible
        syncPollingMode()
        syncChatPolling()
        syncBlockedPolling()
    }

    /** Cập nhật cùng lúc active + visible (BubbleShell) để tránh bật/huỷ thừa chế độ Ambient. */
    fun setActiveAndVisible(active: Boolean, visible: Boolean) {
        val wasActive = isAppActive
        isAppActive = active
        isQueueVisible = visible
        syncPollingMode()
        syncChatPolling()
        syncBlockedPolling()
        machinePoller.setAppActive(active)
        if (active && !wasActive && _isOnline.value) {
            recoverHostLinkAndAcp()
        }
    }

    private fun syncAcpPolling() {
        acpPollJob?.cancel()
        acpPollJob = null
        if (application == null || !acpAvailable()) return
        val intervalMs = when (pollingMode) {
            QueuePollingMode.Stopped -> return
            QueuePollingMode.Foreground -> ACP_FOREGROUND_POLL_MS
            QueuePollingMode.Ambient -> ACP_AMBIENT_POLL_MS
        }
        acpPollJob = viewModelScope.launch {
            while (isActive) {
                if (_isOnline.value && acpAvailable()) {
                    refreshAcpKeepersAsync()
                }
                delay(intervalMs)
            }
        }
    }

    private fun syncPollingMode() {
        val targetMode = resolveQueuePollingMode(isAppActive, isQueueVisible)
        if (targetMode == pollingMode && pollJob?.isActive == true) {
            if (acpPollJob?.isActive != true && acpAvailable() && targetMode != QueuePollingMode.Stopped) {
                syncAcpPolling()
            }
            return
        }

        eventsConn.getAndSet(null)?.let { runCatching { it.disconnect() } }
        pollJob?.cancel()
        pollingMode = targetMode
        pollJob = when (targetMode) {
            QueuePollingMode.Stopped -> null
            QueuePollingMode.Ambient -> launchAmbientPolling()
            QueuePollingMode.Foreground -> launchForegroundPolling()
        }
        syncAcpPolling()
    }

    private sealed interface SseOutcome {
        data object Connected : SseOutcome
        data object Unsupported : SseOutcome
        data class Failed(val message: String, val needsAuth: Boolean = false) : SseOutcome
    }

    private suspend fun streamEventsOnce(): SseOutcome = withContext(Dispatchers.IO) {
        val gen = configGen.get()
        val c = client() ?: return@withContext SseOutcome.Unsupported
        val connection = when (val open = c.openEvents()) {
            is QueueClient.EventsOpen.Unsupported -> return@withContext SseOutcome.Unsupported
            is QueueClient.EventsOpen.Failed -> return@withContext SseOutcome.Failed(open.message, open.needsAuth)
            is QueueClient.EventsOpen.Ok -> open.conn
        }
        if (!isActive || configGen.get() != gen) {
            runCatching { connection.disconnect() }
            return@withContext SseOutcome.Failed("Stream cancelled")
        }
        eventsConn.getAndSet(connection)?.let { prev ->
            if (prev !== connection) runCatching { prev.disconnect() }
        }
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
            runCatching { connection.disconnect() }
        }
        persistAuthRecovery(c)
        refreshAcpKeepersAsync()
        val startedAt = System.currentTimeMillis()
        var receivedState = false
        try {
            connection.inputStream.bufferedReader().use { reader ->
                var event = ""
                while (isActive && configGen.get() == gen) {
                    val line = reader.readLine() ?: break
                    when {
                        line.startsWith("event:") -> event = line.substring(6).trim()
                        line.startsWith("data:") && event == "state" -> {
                            val st = runCatching { QueueState.parse(line.substring(5).trim()) }.getOrNull()
                            if (st != null && st.rev.isNotBlank()) {
                                receivedState = true
                                applyPushedState(st, gen)
                            }
                        }
                        line.isBlank() -> event = ""
                    }
                }
            }
        } catch (_: Exception) {
            // Đứt/timeout giữa stream — kiểm tra bên dưới xem có phải đứt tức thì không.
        } finally {
            cancelHandle?.dispose()
            eventsConn.compareAndSet(connection, null)
            runCatching { connection.disconnect() }
        }
        val aliveMs = System.currentTimeMillis() - startedAt
        if (receivedState || aliveMs >= 5_000L) {
            SseOutcome.Connected
        } else {
            SseOutcome.Failed("qsrv stream closed immediately")
        }
    }

    /** Áp state đẩy từ /events — cùng đường với refreshOnce.Fresh. */
    private suspend fun applyPushedState(state: QueueState, gen: Long) {
        refreshMutex.withLock {
            if (configGen.get() == gen) applyStateLocked(state)
        }
    }

    private fun applyStateLocked(state: QueueState) {
        _qsrvAgents.value = state.agents
        _herdrAgents.value = emptyList()
        val acpAgents = if (acpAvailable()) {
            val repo = acpRepo
            if (repo != null) {
                val sessions = repo.activeSessions.value
                repo.keepers.value.map { k -> toQueueAgent(k, sessions[k.id]) }
            } else emptyList()
        } else emptyList()
        val merged = (state.agents + acpAgents)
            .distinctBy(QueueAgent::pane)
            .byPriority()
        _ui.update {
            it.copy(
                state = state.copy(agents = merged),
                loading = false,
                everLoaded = true,
                error = null,
                needsSetup = false,
            )
        }
        val pending = pendingOpenPane
        if (pending != null && merged.any { it.pane == pending }) {
            pendingOpenPane = null
            openChat(pending)
        }
    }

    private fun launchForegroundPolling(): Job = viewModelScope.launch {
        var backoff = 0L
        var firstScan = true
        while (isActive) {
            if (!_isOnline.value) {
                delay(FOREGROUND_POLL_MS)
                continue
            }
            if (!sseUnsupported) {
                when (val outcome = streamEventsOnce()) {
                    SseOutcome.Connected -> {
                        backoff = 0L
                        firstScan = false
                        delay(MIN_GAP_MS)
                        continue
                    }
                    SseOutcome.Unsupported -> sseUnsupported = true   // rơi xuống long-poll
                    is SseOutcome.Failed -> {
                        _ui.update {
                            it.copy(
                                loading = false,
                                error = outcome.message,
                                needsSetup = it.needsSetup || outcome.needsAuth,
                            )
                        }
                        backoff = minOf(maxOf(backoff * 2, FOREGROUND_POLL_MS), MAX_FOREGROUND_BACKOFF_MS)
                        delay(backoff)
                        continue
                    }
                }
            }
            val t0 = System.currentTimeMillis()
            // Mỗi lần mở Queue phải lấy lại full payload. Nếu chỉ gửi `since`,
            // một state UI cũ/khuyết có thể mắc kẹt mãi sau các lượt 304.
            val failed = refreshOnce(forceFull = firstScan, waitSec = LONGPOLL_S)
            firstScan = false
            backoff = if (failed) minOf(maxOf(backoff * 2, FOREGROUND_POLL_MS), MAX_FOREGROUND_BACKOFF_MS) else 0L
            val elapsed = System.currentTimeMillis() - t0
            val minGap = if (client() == null && !failed) HOSTLINK_FOREGROUND_GAP_MS else MIN_GAP_MS
            delay(maxOf(backoff, minGap - elapsed))
        }
    }

    /** Ambient (app mở nhưng không ở tab Queue): cũng long-poll, chỉ khác nhịp lúc hỏng. */
    private fun launchAmbientPolling(): Job = viewModelScope.launch {
        while (isActive) {
            if (!_isOnline.value) {
                delay(AMBIENT_IDLE_POLL_MS)
                continue
            }
            if (!sseUnsupported) {
                when (streamEventsOnce()) {
                    SseOutcome.Connected -> { delay(AMBIENT_MIN_GAP_MS); continue }
                    SseOutcome.Unsupported -> sseUnsupported = true   // rơi xuống long-poll
                    is SseOutcome.Failed -> { delay(AMBIENT_IDLE_POLL_MS); continue }
                }
            }
            val t0 = System.currentTimeMillis()
            val failed = refreshOnce(waitSec = LONGPOLL_S)
            val elapsed = System.currentTimeMillis() - t0
            val gap = if (failed || client() == null) AMBIENT_IDLE_POLL_MS else maxOf(0L, AMBIENT_MIN_GAP_MS - elapsed)
            delay(gap)
        }
    }

    /**
     * Trả về true nếu lần đọc này hỏng (để phía gọi giãn nhịp poll ra).
     * Mutex CHỈ bọc phần áp kết quả, KHÔNG bọc cú mạng: long-poll giữ tới 25s, mà
     * refreshNow cũng gọi hàm này — giữ mutex xuyên mạng là bấm SYNC xong phải đợi
     * long-poll xả mới thấy state đổi.
     */
    private suspend fun refreshOnce(forceFull: Boolean = false, waitSec: Int = 0): Boolean {
        val gen = configGen.get()
        val c = client() ?: run {
            var hostLinkOk = false
            if (settings.hostLinkEnabled.value && hasHostLinkOrSshHost()) {
                val acpOk = refreshAcpKeepersSuspended()
                val herdrOk = refreshHerdrPanesSuspended()
                hostLinkOk = acpOk || herdrOk || hostLinkManager?.currentLink() != null
            }
            refreshMutex.withLock {
                if (configGen.get() == gen) {
                    val keepWithoutQsrv = hasHostLinkOrSshHost() || acpRepo?.keepers?.value?.isNotEmpty() == true
                    _ui.update {
                        it.copy(
                            needsSetup = !keepWithoutQsrv,
                            loading = false,
                            error = null,
                            everLoaded = it.everLoaded || hostLinkOk,
                        )
                    }
                }
            }
            return !hostLinkOk
        }
        refreshAcpKeepersAsync()
        val since = _ui.value.state.rev.takeIf { !forceFull && _ui.value.everLoaded }
        _ui.update { it.copy(loading = forceFull || !it.everLoaded) }

        val result = withContext(Dispatchers.IO) {
            val activeConn = AtomicReference<HttpURLConnection?>(null)
            val handle = currentCoroutineContext()[Job]?.invokeOnCompletion {
                activeConn.getAndSet(null)?.let { runCatching { it.disconnect() } }
            }
            try {
                c.fetch(since, waitSec, onConnection = if (waitSec > 0) { conn -> activeConn.set(conn) } else null)
            } finally {
                handle?.dispose()
                activeConn.set(null)
            }
        }
        persistAuthRecovery(c)
        val herdrFallbackOk = if (result is QueueClient.Fetch.Failed && settings.hostLinkEnabled.value && hasHostLinkOrSshHost()) {
            refreshHerdrPanesSuspended()
        } else {
            false
        }
        return refreshMutex.withLock {
            if (configGen.get() != gen) return@withLock false
            when (val r = result) {
                is QueueClient.Fetch.Fresh -> {
                    applyStateLocked(r.state)
                    false
                }
                QueueClient.Fetch.Unchanged -> {
                    _ui.update {
                        it.copy(
                            loading = false,
                            error = null,
                        )
                    }
                    false
                }
                is QueueClient.Fetch.Failed -> {
                    if (herdrFallbackOk) {
                        _qsrvAgents.value = emptyList()
                        rebuildMergedAgents()
                    }
                    val hasHostLinkFallback = herdrFallbackOk || (hasHostLinkOrSshHost() && hostLinkManager?.currentLink() != null)
                    val keepWithoutQsrv = hasHostLinkOrSshHost() || acpRepo?.keepers?.value?.isNotEmpty() == true
                    _ui.update {
                        it.copy(
                            loading = false,
                            error = if (hasHostLinkFallback) null else r.message,
                            everLoaded = it.everLoaded || hasHostLinkFallback,
                            needsSetup = if (keepWithoutQsrv) false else r.needsAuth,
                        )
                    }
                    true
                }
            }
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refreshOnce(forceFull = true) }
    }

    /** RETRY trên màn chat / bubble: đá một vòng /chat ngay, không đợi long-poll. */
    fun refreshChatNow() {
        val pane = _chat.value.pane ?: return
        val keeperId = keeperIdFromPane(pane)
        if (keeperId != null) {
            acpRepo?.detachKeeper(keeperId)
            openChat(pane)
            return
        }
        viewModelScope.launch { chatRefreshOnce(pane, waitSec = 0) }
    }

    /** Cỡ chữ terminal (Settings, sp) — màn CHAT dùng đúng cỡ này cho tin (user 16/9). */
    val terminalFontSize: StateFlow<Float> = settings.terminalFontSize
    val queueUrl: StateFlow<String> = settings.queueUrl
    val queueToken: StateFlow<String> = settings.queueToken

    fun saveConfig(url: String, token: String) {
        val urlChanged = settings.queueUrl.value.trim() != url.trim()
        configGen.incrementAndGet()
        settings.setQueueUrl(url)
        settings.setQueueToken(token)
        synchronized(this) { cachedClient = null }
        if (urlChanged) {
            acpChatJob?.cancel(); acpChatJob = null
            forkJob?.cancel(); forkJob = null
            portsWatchJob?.cancel(); portsWatchJob = null
            queuedDispatchJobs.values.forEach { it.cancel() }
            queuedDispatchJobs.clear()
            prevAcpTurnActive.clear()
            _queuedMessages.value = emptyMap()
            _activeElicitation.value = null
            acpRepo?.detachAll()
            _hostPorts.value = emptyList()
            _portProbeResults.value = emptyMap()
            if (keeperIdFromPane(_chat.value.pane) != null) {
                _chat.value = ChatUiState()
                _chatModels.value = null
                chatModelsSeq.incrementAndGet()
            }
        }
        // Server mới: thử lại SSE từ đầu (server cũ 404 thì đã lùi long-poll) + cắt stream
        // đang mở của server cũ và khởi lại pollJob ngay.
        sseUnsupported = false
        eventsConn.getAndSet(null)?.let { runCatching { it.disconnect() } }
        pollJob?.cancel(); pollJob = null
        // Đổi server: transcript + pending + rev đã xem của qsrv CŨ là rác — xoá hết.
        chatRefreshSeq.incrementAndGet()
        chatJob?.cancel(); chatJob = null
        blockedJob?.cancel(); blockedJob = null
        chatSnapshots.clear()
        _pending.value = emptyMap()
        if (keeperIdFromPane(_chat.value.pane) == null) {
            _chat.value = ChatUiState()
            _chatModels.value = null
            chatModelsSeq.incrementAndGet()
        }
        _launchModels.value = null
        launchModelsSeq.incrementAndGet()
        launchSessionsSeq.incrementAndGet()
        _launchSessions.value = LaunchSessionsState()
        pendingOpenPane = null
        _chatSeen.value = emptyMap()
        settings.clearChatSeenRevs()
        _qsrvAgents.value = emptyList()
        _ui.update {
            it.copy(
                state = QueueState.Empty,
                error = null,
                needsSetup = false,
                everLoaded = false,
            )
        }
        rebuildMergedAgents()
        syncPollingMode()
        refreshNow()
    }

    fun showFeedback(text: String, tone: QueueFeedbackTone = QueueFeedbackTone.Info) {
        postFeedback(text, "Done", tone)
    }

    /** Chỉ xoá đúng event đã hiển thị; timeout cũ không được nuốt feedback mới. */
    fun consumeFeedback(id: Long) = _ui.update { current ->
        if (current.feedback?.id == id) current.copy(feedback = null) else current
    }

    override fun onCleared() {
        eventsConn.getAndSet(null)?.let { runCatching { it.disconnect() } }   // stream SSE không thoát theo cancel
        pollJob?.cancel()
        pollJob = null
        pollingMode = QueuePollingMode.Stopped
        chatJob?.cancel(); chatJob = null
        blockedJob?.cancel(); blockedJob = null
        acpChatJob?.cancel(); acpChatJob = null
        acpRefreshJob?.cancel(); acpRefreshJob = null
        acpPollJob?.cancel(); acpPollJob = null
        herdrRefreshJob?.cancel(); herdrRefreshJob = null
        portsWatchJob?.cancel(); portsWatchJob = null
        closeHerdrService()
        // Không có callback mạng nào trong VM (cand-2 nghe ở tầng UI) nên không cần unregister.
        super.onCleared()
    }

    companion object {
        /** 5s — ở Queue người ta liếc chứ không theo dõi; tab MACHINE thì 2s. */
        private const val MACHINE_POLL_MS = 5_000L
        /** Tự làm mới quota mỗi 10 phút khi Queue đang hiện (user chốt 17/9). */
        private const val QUOTA_AUTO_REFRESH_MS = 10 * 60_000L
        private const val LONGPOLL_S = 25
        /** Số tin mỗi trang màn CHAT. */
        private const val CHAT_PAGE = 15   // 28/9 user: mở chat chỉ cần 15 tin, còn lại tải thêm
        /** Thẻ NEEDS YOU: đọc lại màn hình pane mỗi 3 s khi agent kẹt; khoá thẻ 3 s sau khi trả lời. */
        private const val BLOCKED_POLL_MS = 3_000L
        private const val BLOCKED_LOCK_MS = 3_000L
        private const val MIN_GAP_MS = 1_000L
        private const val AMBIENT_MIN_GAP_MS = 2_000L
        // Nhịp poll chat (base/backoff cap) — canonical cho QueueChatCache.nextChatBackoff.
        const val FOREGROUND_POLL_MS = 2_000L
        const val MAX_FOREGROUND_BACKOFF_MS = 30_000L
        private const val AMBIENT_IDLE_POLL_MS = 15_000L
        private const val ACP_FOREGROUND_POLL_MS = 10_000L
        private const val ACP_AMBIENT_POLL_MS = 30_000L
        private const val HTTP_PORTS_POLL_MS = 3_000L
        private const val HOSTLINK_FOREGROUND_GAP_MS = 5_000L
        private const val ACP_MESSAGE_WINDOW_STEP = 80
        private const val MAX_ACP_RECONNECT_ATTEMPTS = 5
        const val MAX_ACP_IMAGES = 6
        private const val ACP_IMAGE_MAX_DIM_PX = 1600
        private const val ACP_IMAGE_JPEG_QUALITY = 82
        private val FILE_PATH_LINE_COL_SUFFIX = Regex(":\\d+(?::\\d+)?$")

        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(QueueViewModel::class.java)) {
                        @Suppress("UNCHECKED_CAST")
                        return QueueViewModel(SettingsRepository.getInstance(application), application) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: " + modelClass.name)
                }
            }
    }
}

/** Một file người dùng chọn từ picker để tải lên `~/inbox`. */
data class InboxUploadItem(
    val name: String,
    val length: Long,
    val open: () -> java.io.InputStream?,
)

internal data class UploadBatchResult(
    val uploadedNames: List<String>,
    val failedCount: Int,
    val lastError: String?,
)

internal data class UploadBatchFeedback(
    val raw: String,
    val fallback: String,
    val tone: QueueFeedbackTone,
)

/** Chạy tuần tự cả lô upload; lỗi từng file không ngắt các file còn lại, trừ huỷ coroutine. */
internal suspend fun runInboxUploadBatch(
    items: List<InboxUploadItem>,
    onProgress: (String?) -> Unit,
    uploadOne: suspend (InboxUploadItem) -> InboxUploader.Result,
): UploadBatchResult {
    val total = items.size
    val uploadedNames = mutableListOf<String>()
    var failed = 0
    var lastError: String? = null
    items.forEachIndexed { index, item ->
        onProgress(if (total > 1) "${index + 1}/$total" else null)
        val result = try {
            uploadOne(item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            InboxUploader.Result.Failed(e.message ?: e.javaClass.simpleName)
        }
        when (result) {
            is InboxUploader.Result.Ok -> uploadedNames += result.name
            is InboxUploader.Result.Failed -> {
                failed++
                lastError = result.message
            }
        }
    }
    return UploadBatchResult(uploadedNames, failed, lastError)
}

internal fun formatUploadBatchFeedback(
    uploadedNames: List<String>,
    failedCount: Int,
    lastError: String?,
): UploadBatchFeedback {
    val err = lastError?.trim()?.takeIf { it.isNotBlank() }
    val ok = uploadedNames.size
    return when {
        ok == 0 && failedCount <= 0 -> UploadBatchFeedback("", "", QueueFeedbackTone.Success)
        failedCount == 0 && ok == 1 -> UploadBatchFeedback("", "Uploaded ${uploadedNames.first()}", QueueFeedbackTone.Success)
        failedCount == 0 -> UploadBatchFeedback("", "Uploaded $ok files", QueueFeedbackTone.Success)
        ok > 0 -> {
            val base = "Uploaded $ok, $failedCount failed"
            UploadBatchFeedback(if (err != null) "$base: $err" else base, base, QueueFeedbackTone.Warning)
        }
        failedCount == 1 -> UploadBatchFeedback(err.orEmpty(), "Upload failed", QueueFeedbackTone.Error)
        else -> {
            val base = "$failedCount uploads failed"
            UploadBatchFeedback(if (err != null) "$base: $err" else base, base, QueueFeedbackTone.Error)
        }
    }
}
