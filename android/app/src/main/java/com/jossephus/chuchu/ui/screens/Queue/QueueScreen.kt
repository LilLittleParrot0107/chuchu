package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.ui.text.font.FontWeight
import com.jossephus.chuchu.ui.layout.windowSizeOf
import androidx.compose.runtime.snapshotFlow
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.net.Uri
import android.provider.OpenableColumns
import com.jossephus.chuchu.ui.screens.Files.shellQuotePath
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Row
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import com.jossephus.chuchu.ui.components.KohiBackHandler
import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.util.Size
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Job
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.border
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.offset
import com.jossephus.chuchu.service.acp.AcpBackgroundTask
import com.jossephus.chuchu.service.acp.AcpConfigOption
import com.jossephus.chuchu.service.acp.AcpElicitationRequest
import com.jossephus.chuchu.service.acp.AcpPastSession
import com.jossephus.chuchu.service.acp.AcpSubagent
import com.jossephus.chuchu.service.acp.AcpTranscriptItem
import com.jossephus.chuchu.service.acp.MadeAsset
import com.jossephus.chuchu.service.acp.MadeKind
import com.jossephus.chuchu.service.acp.SessionMadeExtractor
import com.jossephus.chuchu.service.hostwire.FileWatchEvent
import com.jossephus.chuchu.service.hostwire.HostFileEntry
import com.jossephus.chuchu.service.hostwire.HostLinkState
import com.jossephus.chuchu.service.hostwire.HostPortListener
import com.jossephus.chuchu.service.hostwire.VerifyResult
import kotlinx.coroutines.flow.Flow
import com.jossephus.chuchu.ui.components.ChuDialog
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.components.KohiCommandBand
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.KohiFeedbackBand
import com.jossephus.chuchu.ui.components.KohiNoticeBand
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.screens.Files.MachineUiState
import com.jossephus.chuchu.ui.theme.AgentKind
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.sessionColor
import com.jossephus.chuchu.ui.theme.ChuTypography
import kotlinx.coroutines.delay

/**
 * Tab CHAT: command band, danh sách hội thoại agent | FILES, mở một hội thoại thì
 * transcript + ô gõ. Tin gửi đi gõ thẳng vào session — không có hàng đợi ở giữa.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QueueScreen(
    ui: QueueUiState,
    initialPane: String? = null,
    onRefresh: () -> Unit,
    onShowFeedback: (String, QueueFeedbackTone) -> Unit = { _, _ -> },
    onConsumeFeedback: (Long) -> Unit = {},
    currentUrl: String,
    currentToken: String,
    onSaveConfig: (String, String) -> Unit,
    onBack: () -> Unit = {},
    machine: MachineUiState = MachineUiState(),
    /** Ô trên dải machine (28/9): user chọn trong CHAT SETTINGS. */
    stripCells: List<String> = StripCells.DEFAULT,
    onToggleStripCell: (String) -> Unit = {},
    onMachineVisible: (Boolean) -> Unit = {},
    onUsageVisible: (Boolean) -> Unit = {},
    onRefreshUsage: () -> Unit = {},
    onSwitchAgyAccount: (String) -> Unit = {},
    // Màn CHAT của agent (16/9): xem transcript Claude Code ngay trong Queue.
    chat: ChatUiState = ChatUiState(),
    chatSeen: Map<String, String> = emptyMap(),
    onOpenChat: (String) -> Unit = {},
    onCloseChat: () -> Unit = {},
    onLoadOlderChat: () -> Unit = {},
    onRefreshChat: () -> Unit = {},
    onSendChat: (String) -> Unit = {},
    /** Tin vừa gửi chưa vào transcript của pane đang mở (6/11). */
    chatPending: List<PendingSend> = emptyList(),
    onRetryPending: (Long) -> Unit = {},
    onDismissPending: (Long) -> Unit = {},
    chatDiff: WorkspaceDiff? = null,
    onLoadFileDiff: suspend (String) -> FileDiff? = { null },
    /** Thẻ NEEDS YOU trong chat (21/9): chạm lựa chọn n → qsrv gõ số đó vào pane. */
    onAnswerBlocked: (Int) -> Unit = {},
    onSubmitBlocked: (List<Int>) -> Unit = {},
    // FILES (23/9, thay TIMELINE): file portal dufs nhúng vào trang phải của pager.
    portalUrl: String = "",
    /** Ô search tab FILES (25/9): UI debounce rồi gọi cái này → qsrv /files/search (có hỗ trợ scope thư mục). */
    onSearchFiles: (suspend (String, String) -> com.jossephus.chuchu.ui.screens.Queue.FileSearchResult)? = null,
    /** Trang mở khi vào màn (deep link "file portal" từ terminal → Files); null = giữ trang đang có. */
    initialMode: QueueMode? = null,
    /** Kênh "về HỘI THOẠI" khi bấm tab QUEUE; session-queue truyền null (không collect). */
    homeRequests: kotlinx.coroutines.flow.Flow<Unit>? = null,
    // SESSION: tấm trượt đáy NEW (agent · folder · model · prompt) / RESUME (session cũ).
    launchDirs: List<LaunchDir> = emptyList(),
    launchSessions: LaunchSessionsState = LaunchSessionsState(),
    launchModels: ModelsUiState? = null,
    onLaunchOpen: () -> Unit = {},
    onLoadLaunchModels: (String, String) -> Unit = { _, _ -> },
    onLoadSessions: () -> Unit = {},
    onLaunch: (LaunchRequest) -> Unit = {},
    // Model đang dùng của pane chat + picker (opencode qua API, agy /model).
    chatModels: ModelsUiState? = null,
    onLoadChatModels: () -> Unit = {},
    onSwitchModel: (String, String, String?) -> Unit = { _, _, _ -> },
    /** ⊕ trong chat: tải 1 hoặc nhiều file lên ~/inbox trên host, trả danh sách đường dẫn đã xong. */
    onUploadToInbox: suspend (List<InboxUploadItem>) -> List<String> = { emptyList() },
    /** Cỡ chữ terminal (sp) để tin trong chat cùng cỡ với terminal. */
    chatFontSizeSp: Float = 0f,
    onCancelAcpTurn: (() -> Unit)? = null,
    onKillAcpSession: ((String) -> Unit)? = null,
    onSetAcpMode: ((String) -> Unit)? = null,
    onSetAcpConfigOption: ((String, Any) -> Unit)? = null,
    onForkAcpSession: (() -> Unit)? = null,
    activeElicitation: AcpElicitationRequest? = null,
    onSubmitElicitation: (Map<String, Any>) -> Unit = {},
    onElicitationAction: (String) -> Unit = {},
    acpRoutes: List<String> = emptyList(),
    hostLinkState: HostLinkState = HostLinkState.Disconnected,
    onReconnectHostLink: () -> Unit = {},
    hostPorts: List<HostPortListener> = emptyList(),
    portsLoading: Boolean = false,
    onRefreshPorts: () -> Unit = {},
    onPortsSheetOpenChange: ((Boolean) -> Unit)? = null,
    portProbeResults: Map<Int, Boolean> = emptyMap(),
    onProbePort: ((Int) -> Unit)? = null,
    onStartAcpSession: (suspend (String, String) -> String?)? = null,
    onLoadAcpHistory: (suspend (String, String?) -> List<AcpPastSession>)? = null,
    onResumeAcpSession: (suspend (String, String, String) -> String?)? = null,
    onHostListFiles: (suspend (String) -> List<HostFileEntry>?)? = null,
    onHostSearchFiles: (suspend (String, String, Int?) -> FileSearchResult?)? = null,
    onHostReadFile: (suspend (String) -> ByteArray?)? = null,
    onFetchHostThumb: (suspend (String, Int) -> ByteArray?)? = null,
    onWatchHostFile: ((String) -> Flow<FileWatchEvent>)? = null,
    onResolveChatPath: (suspend (String, String) -> List<String>)? = null,
    onVerifyMadeAssets: (suspend (List<MadeAsset>) -> Map<String, VerifyResult>)? = null,
    queuedMessages: Map<String, List<String>> = emptyMap(),
    onEnqueueMessage: ((String, String) -> Unit)? = null,
    onRemoveQueuedMessage: ((String, Int) -> Unit)? = null,
    onSendAcpWithImages: ((String, String, List<Uri>) -> Boolean)? = null,
    hostCacheKey: String = "",
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val context = LocalContext.current
    val chatOpen = chat.pane != null
    val chatListState = rememberLazyListState()
    // Sheet CHANGES (6/11): danh sách file → patch của một file.
    var diffOpen by remember { mutableStateOf(false) }
    var diffFile by remember { mutableStateOf<DiffFile?>(null) }
    var fileDiff by remember { mutableStateOf<FileDiff?>(null) }
    var loadingFileDiff by remember { mutableStateOf(false) }
    var fileDiffError by remember { mutableStateOf(false) }
    var fileDiffRetrySeq by remember { mutableIntStateOf(0) }
    LaunchedEffect(diffFile, fileDiffRetrySeq) {
        val f = diffFile ?: return@LaunchedEffect
        loadingFileDiff = true
        fileDiffError = false
        try {
            val loaded = onLoadFileDiff(f.path)
            fileDiff = loaded
            fileDiffError = loaded == null
        } finally {
            loadingFileDiff = false
        }
    }
    LaunchedEffect(chat.pane) { diffOpen = false; diffFile = null; fileDiff = null; fileDiffError = false }
    // Anh đang xem phiên này (app đầy đủ — bubble có BubblePresence riêng): dùng LifecycleStartEffect
    // để khi bấm Home/khoá màn hình thì hidden(pane) ngay, không làm im thông báo push vĩnh viễn.
    LifecycleStartEffect(chat.pane) {
        val pane = chat.pane
        com.jossephus.chuchu.service.agents.ChatPresence.shown(pane)
        if (pane != null) com.jossephus.chuchu.service.agents.AgentNotifier.cancel(context, pane)
        onStopOrDispose { com.jossephus.chuchu.service.agents.ChatPresence.hidden(pane) }
    }
    // Nhận xét trên diff (7/11): giữ qua lúc đóng/mở sheet, mất khi đổi phiên.
    var reviewComments by remember(chat.pane) { mutableStateOf(listOf<ReviewComment>()) }
    if (diffOpen && chatDiff != null) {
        DiffSheet(
            diff = chatDiff,
            open = diffFile,
            fileDiff = fileDiff,
            loadingFile = loadingFileDiff,
            fileError = fileDiffError,
            onRetryFile = { fileDiffRetrySeq++ },
            onOpenFile = { diffFile = it },
            onDismiss = { diffOpen = false; diffFile = null; fileDiff = null; fileDiffError = false },
            comments = reviewComments,
            onAddComment = { reviewComments = reviewComments + it },
            onRemoveComment = { c -> reviewComments = reviewComments - c },
            onSendReview = {
                if (chat.sending || (chat.isAcp && chat.turnActive)) {
                    onShowFeedback("Still busy — wait for the current turn to finish", QueueFeedbackTone.Warning)
                } else {
                    onSendChat(buildReviewMessage(reviewComments))
                    reviewComments = emptyList()
                    diffOpen = false; diffFile = null; fileDiff = null; fileDiffError = false
                }
            },
        )
    }
    val chatScope = rememberCoroutineScope()
    // Tấm SESSION: mở là nạp thư mục gợi ý + danh sách session cũ.
    var launchOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(launchOpen) { if (launchOpen) onLaunchOpen() }
    // Tấm chọn model của pane đang chat.
    var modelSheet by rememberSaveable { mutableStateOf(false) }
    var optsSheet by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchCursor by remember { mutableIntStateOf(0) }
    var attachSheetOpen by remember { mutableStateOf(false) }
    var pathFinderOpen by remember { mutableStateOf(false) }
    var madeSheetOpen by remember { mutableStateOf(false) }
    var swarmSheetOpen by remember { mutableStateOf(false) }
    LaunchedEffect(chat.pane) {
        modelSheet = false
        optsSheet = false
        searchOpen = false
        searchQuery = ""
        searchCursor = 0
        attachSheetOpen = false
        pathFinderOpen = false
        madeSheetOpen = false
        swarmSheetOpen = false
    }
    val madeAssets by produceState(
        initialValue = emptyList<MadeAsset>(),
        chatOpen,
        chat.pane,
        chat.messages,
        chat.cwd,
        chat.turnActive,
    ) {
        if (!chatOpen || chat.messages.isEmpty()) {
            value = emptyList()
            return@produceState
        }
        if (chat.turnActive) {
            delay(500L)
        }
        value = withContext(Dispatchers.Default) {
            SessionMadeExtractor.extract(chat.messages, chat.cwd)
        }
    }
    val swarmCount = if (chatOpen) chat.subagents.size + chat.backgroundTasks.size else 0
    var portsOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(portsOpen) {
        onPortsSheetOpenChange?.invoke(portsOpen)
        if (portsOpen && onPortsSheetOpenChange == null) {
            onRefreshPorts()
        }
    }
    DisposableEffect(Unit) {
        onDispose { onPortsSheetOpenChange?.invoke(false) }
    }
    var killKeeperId by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current

    // HorizontalPager: vuốt trái/phải giữa HỘI THOẠI (0) ↔ FILES (1) ↔ MACHINE (2).
    // Trang pager LÀ chế độ màn — nguồn sự thật duy nhất (21/9). Trước đây còn biến `mode`
    // chạy song song rồi hai effect đồng bộ qua lại + `modeBeforeChat` để nhớ đường về;
    // thực ra rememberPagerState tự lưu qua xoay màn, còn mở chat chỉ tháo pager khỏi
    // cây UI chứ không mất trang — đóng lại là đứng đúng chỗ cũ.
    val pagerState = rememberPagerState(pageCount = { QueueMode.entries.size })
    val mode = QueueMode.entries[pagerState.currentPage]
    val pagerScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    fun goTo(target: QueueMode) {
        // Bấm tab = tới thẳng trang, KHÔNG lướt (user 27/9); vuốt tay vẫn đi lần lượt.
        pagerScope.launch { pagerState.scrollToPage(target.ordinal) }
    }
    // Deep link "file portal" (terminal) → mở thẳng trang FILES.
    LaunchedEffect(initialMode) { if (initialMode != null) pagerState.scrollToPage(initialMode.ordinal) }
    // 3/10 (user): bấm tab QUEUE lúc nào cũng về HỘI THOẠI — đang đọc thread thì
    // đóng về list, đang FILES/MACHINE thì scroll về trang 0. homeRequests là kênh
    // sự-kiện-một-lần do VM giữ: remount/xoay màn không phát lại (bài học tick Int cũ).
    // rememberUpdatedState: effect không restart theo recomposition nên phải đọc
    // chat.pane + callback hiện tại, không giữ closure cũ.
    val chatNow by rememberUpdatedState(chat)
    val onCloseNow by rememberUpdatedState(onCloseChat)
    LaunchedEffect(homeRequests) {
        homeRequests?.collect {
            if (chatNow.pane != null) onCloseNow()
            pagerState.scrollToPage(QueueMode.Threads.ordinal)
        }
    }
    // Rung nhẹ khi sang trang; bỏ giá trị đầu để mở màn không rung.
    LaunchedEffect(Unit) {
        snapshotFlow { pagerState.currentPage }.drop(1).collect {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    var configOpen by remember { mutableStateOf(false) }
    var setupPromptDismissed by remember { mutableStateOf(false) }
    // Back hệ thống bóc từng lớp (xem queueBackAction). Dialog task/CFG là cửa sổ riêng,
    // tự ăn back nên không có cấp ở đây; manifest đã tắt predictive back nên mỗi cử chỉ
    // là đúng một sự kiện — không cần cửa sổ "nuốt cú dội" như trước.
    KohiBackHandler {
        when (queueBackAction(chatOpen, mode)) {
            QueueBackAction.CloseChat -> onCloseChat()
            QueueBackAction.GoToThreads -> goTo(QueueMode.Threads)
            QueueBackAction.Leave -> onBack()
        }
    }
    if (launchOpen) {
        QueueLaunchSheet(
            dirs = launchDirs,
            sessions = launchSessions,
            models = launchModels,
            onDismiss = { launchOpen = false },
            onLoadModels = onLoadLaunchModels,
            onLoadSessions = onLoadSessions,
            onStart = { req ->
                launchOpen = false
                onLaunch(req)
            },
            acpRoutes = acpRoutes,
            hostLinkConnected = hostLinkState is HostLinkState.Connected,
            onStartAcp = onStartAcpSession,
            onLoadAcpHistory = onLoadAcpHistory,
            onResumeAcp = onResumeAcpSession,
        )
    }
    if (modelSheet && chatOpen) {
        KohiBottomSheet(onDismiss = { modelSheet = false }) {
            AgentModelSheet(
                state = chatModels,
                title = cleanSessionName(ui.state.agents.firstOrNull { it.pane == chat.pane }?.name ?: chat.name),
                onReload = onLoadChatModels,
                onPick = { providerID, id, variant -> onSwitchModel(providerID, id, variant) },
            )
        }
    }
    val modeConfigOpt = remember(chat.configOptions) {
        chat.configOptions.firstOrNull { it.category == "mode" || it.id == "mode" }
    }
    val nonModelConfigOpts = remember(chat.configOptions) {
        chat.configOptions.filterNot {
            it.category == "model" || it.id == "model" || it.category == "mode" || it.id == "mode"
        }
    }
    val hasAcpOpts = chat.isAcp && (
        modeConfigOpt != null ||
            nonModelConfigOpts.isNotEmpty()
        )
    if (optsSheet && chatOpen && hasAcpOpts) {
        KohiBottomSheet(onDismiss = { optsSheet = false }) {
            AcpOptionsSheetContent(
                currentModeId = chat.currentModeId,
                modeConfigOption = modeConfigOpt,
                configOptions = nonModelConfigOpts,
                supportsFork = chat.supportsFork,
                onSetConfigOption = onSetAcpConfigOption,
                onForkSession = if (chat.supportsFork && onForkAcpSession != null) {
                    {
                        optsSheet = false
                        onForkAcpSession()
                    }
                } else null,
            )
        }
    }
    if (portsOpen) {
        KohiBottomSheet(onDismiss = { portsOpen = false }) {
            HostPortsSheetContent(
                ports = hostPorts,
                loading = portsLoading,
                probeResults = portProbeResults,
                onRefresh = onRefreshPorts,
                onProbePort = onProbePort,
                onCopy = { port ->
                    val url = "http://127.0.0.1:$port"
                    clipboard.setText(AnnotatedString(url))
                    onShowFeedback("Copied $url", QueueFeedbackTone.Success)
                },
            )
        }
    }
    killKeeperId?.let { keeperId ->
        ChuDialog(
            title = "Stop this ACP session?",
            confirmLabel = "STOP",
            dismissLabel = "CANCEL",
            onConfirm = {
                killKeeperId = null
                onKillAcpSession?.invoke(keeperId)
            },
            onDismiss = { killKeeperId = null },
        ) {
            ChuText(
                "acp:$keeperId",
                style = ChuTypography.current.labelSmall,
                color = colors.textMuted,
            )
        }
    }
    var prompt by rememberSaveable { mutableStateOf("") }
    var voiceLang by rememberSaveable { mutableStateOf("vi-VN") }
    var warnedUnknownCmd by remember(chat.pane) { mutableStateOf<String?>(null) }
    var selectedAcpPhotos by remember(chat.pane) { mutableStateOf<List<Uri>>(emptyList()) }
    val quickPhrases = remember(context) { QuickPhrasesStore.getInstance(context) }
    val learnedPhrases by quickPhrases.topPhrasesFlow.collectAsStateWithLifecycle()
    // Đổi phiên chat (A→B): bỏ draft của phiên A — trước đây
    // chữ đang gõ dở theo sang phiên B và bấm SEND là gửi nhầm người nhận. Đóng
    // chat (pane → null) KHÔNG xoá draft.
    var lastChatPane by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(chat.pane) {
        val next = chat.pane ?: return@LaunchedEffect
        if (lastChatPane != null && lastChatPane != next) {
            prompt = ""
        }
        lastChatPane = next
    }
    val onUploadNow by rememberUpdatedState(onUploadToInbox)
    val onShowFeedbackNow by rememberUpdatedState(onShowFeedback)
    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        if (spoken.isNotEmpty()) {
            prompt = if (prompt.isBlank()) spoken else "${prompt.trimEnd()} $spoken"
        }
    }
    val launchVoiceDictation: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, voiceLang)
        }
        runCatching { speechLauncher.launch(intent) }
            .onFailure { onShowFeedbackNow("Voice input unavailable on this device", QueueFeedbackTone.Warning) }
    }
    // ⊕ trong chat: chọn 1 hoặc nhiều file → tải lên ~/inbox qua dufs → dán đường dẫn vào ô gõ.
    val attachLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        // Đọc qua chatNow (rememberUpdatedState) để so đúng pane HIỆN TẠI sau khi suspend upload.
        val targetPane = chatNow.pane
        chatScope.launch {
            val items = withContext(Dispatchers.IO) {
                uris.mapIndexed { index, uri -> resolveUploadItem(context, uri, index) }
            }
            val paths = onUploadNow(items)
            if (paths.isEmpty()) return@launch
            if (chatNow.pane == targetPane) {
                prompt = appendUploadedPaths(prompt, paths)
            } else {
                val msg = if (paths.size == 1) {
                    "Uploaded for another session — path not inserted"
                } else {
                    "Uploaded ${paths.size} files for another session — paths not inserted"
                }
                onShowFeedbackNow(msg, QueueFeedbackTone.Warning)
            }
        }
    }
    if (attachSheetOpen && chatOpen) {
        KohiBottomSheet(onDismiss = { attachSheetOpen = false }) {
            AttachSheetContent(
                isAcp = chat.isAcp && onSendAcpWithImages != null,
                cwd = chat.cwd,
                existingPhotoCount = selectedAcpPhotos.size,
                onPickDeviceFiles = {
                    attachSheetOpen = false
                    attachLauncher.launch("*/*")
                },
                onAddAcpPhotos = { uris ->
                    val merged = (selectedAcpPhotos + uris).distinct().take(QueueViewModel.MAX_ACP_IMAGES)
                    selectedAcpPhotos = merged
                    attachSheetOpen = false
                },
                onInsertHostPath = { relPath ->
                    val token = "@${relPath.trimStart('/')}"
                    prompt = when {
                        prompt.isBlank() -> "$token "
                        prompt.endsWith(' ') || prompt.endsWith('\n') -> "$prompt$token "
                        else -> "${prompt.trimEnd()} $token "
                    }
                    attachSheetOpen = false
                },
                onHostSearchFiles = onHostSearchFiles,
                onResolveChatPath = onResolveChatPath,
            )
        }
    }
    if (madeSheetOpen && chatOpen && madeAssets.isNotEmpty()) {
        KohiBottomSheet(onDismiss = { madeSheetOpen = false }) {
            MadeAssetsSheetContent(
                assets = madeAssets,
                onVerify = onVerifyMadeAssets,
                onCopy = { text ->
                    clipboard.setText(AnnotatedString(text))
                    onShowFeedback("Copied $text", QueueFeedbackTone.Success)
                },
                onOpen = { asset ->
                    val target = asset.pathOrUrl
                    when {
                        asset.kind == MadeKind.APP || asset.port != null -> {
                            val port = asset.port
                            if (port != null && port > 0) {
                                val url = "http://127.0.0.1:$port"
                                clipboard.setText(AnnotatedString(url))
                                madeSheetOpen = false
                                portsOpen = true
                                onShowFeedback("Copied localhost:$port — check host Ports", QueueFeedbackTone.Info)
                            } else {
                                clipboard.setText(AnnotatedString(target))
                                madeSheetOpen = false
                                portsOpen = true
                                onShowFeedback("Check host Ports for $target", QueueFeedbackTone.Info)
                            }
                        }
                        asset.kind == MadeKind.LINK ||
                            target.startsWith("http://", ignoreCase = true) ||
                            target.startsWith("https://", ignoreCase = true) -> {
                            val opened = runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            }.isSuccess
                            if (!opened) {
                                clipboard.setText(AnnotatedString(target))
                                onShowFeedback("Copied $target", QueueFeedbackTone.Info)
                            }
                        }
                        onHostReadFile != null -> {
                            chatScope.launch {
                                val savedFile = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val bytes = onHostReadFile(target) ?: return@runCatching null
                                        val dir = File(context.cacheDir, "made-assets")
                                        dir.mkdirs()
                                        val baseName = target.substringAfterLast('/').ifBlank { "asset" }.replace('/', '_')
                                        val safeName = "${target.hashCode().toUInt().toString(16)}_$baseName"
                                        val file = File(dir, safeName).also { it.writeBytes(bytes) }
                                        dir.listFiles()
                                            ?.filter { it.isFile }
                                            ?.sortedByDescending { it.lastModified() }
                                            ?.drop(16)
                                            ?.forEach { runCatching { it.delete() } }
                                        file
                                    }.getOrNull()
                                }
                                if (savedFile == null) {
                                    clipboard.setText(AnnotatedString(target))
                                    onShowFeedback("Copied $target", QueueFeedbackTone.Info)
                                    return@launch
                                }
                                val ext = savedFile.extension.lowercase()
                                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
                                val opened = runCatching {
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        savedFile,
                                    )
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, mime)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    val chooser = Intent.createChooser(intent, null).apply {
                                        if (context !is Activity) {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    }
                                    context.startActivity(chooser)
                                }.isSuccess
                                if (!opened) {
                                    clipboard.setText(AnnotatedString(target))
                                    onShowFeedback("Copied $target", QueueFeedbackTone.Info)
                                }
                            }
                        }
                        else -> {
                            clipboard.setText(AnnotatedString(target))
                            onShowFeedback("Copied $target", QueueFeedbackTone.Success)
                        }
                    }
                },
            )
        }
    }
    if (swarmSheetOpen && chatOpen && swarmCount > 0) {
        KohiBottomSheet(onDismiss = { swarmSheetOpen = false }) {
            SubagentSwarmSheetContent(
                subagents = chat.subagents,
                backgroundTasks = chat.backgroundTasks,
            )
        }
    }
    if (pathFinderOpen && chatOpen && onResolveChatPath != null) {
        KohiBottomSheet(onDismiss = { pathFinderOpen = false }) {
            SmartPathFinderSheetContent(
                cwd = chat.cwd,
                onResolve = onResolveChatPath,
                onInsertPath = { resolved ->
                    val token = "@$resolved"
                    prompt = when {
                        prompt.isBlank() -> "$token "
                        prompt.endsWith(' ') || prompt.endsWith('\n') -> "$prompt$token "
                        else -> "${prompt.trimEnd()} $token "
                    }
                    pathFinderOpen = false
                },
                onOpenInFiles = { resolved ->
                    clipboard.setText(AnnotatedString(resolved))
                    onShowFeedback("Copied $resolved", QueueFeedbackTone.Info)
                    pathFinderOpen = false
                    onCloseChat()
                    goTo(QueueMode.Files)
                },
            )
        }
    }

    // Chỉ hỏi khi màn Queue còn hiện; rời màn là dừng poll.
    DisposableEffect(Unit) {
        onMachineVisible(true)
        onDispose { onMachineVisible(false) }
    }

    // "Type something" trên thẻ NEEDS YOU: gửi số xong nhảy vào ô gõ, bàn phím lên luôn.
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var selectedPane by remember(initialPane) { mutableStateOf(initialPane) }
    val onOpenChatNow by rememberUpdatedState(onOpenChat)
    var handledInitialPane by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(initialPane) {
        if (!initialPane.isNullOrBlank() && initialPane != handledInitialPane) {
            handledInitialPane = initialPane
            onOpenChatNow(initialPane)
        }
    }
    val agents = ui.state.agents
    // Mặc định TẤT CẢ — dòng thời gian luôn của cả chuồng; đây chỉ là ĐÍCH cho ô gõ,
    // đổi bằng cách chạm một tin trên dòng thời gian / một dòng HỘI THOẠI (user 17/9).
    val pane = selectedPane
        ?.takeIf { candidate -> candidate == ALL_AGENTS || agents.any { it.pane == candidate } }
        ?: ALL_AGENTS
    val selectedAgent = agents.firstOrNull { it.pane == pane }
    // Agent đang mở CHAT — tô màu tên/tin theo LOẠI agent (user chốt 16/9, 1B + 2B).
    val chatAgent = if (chatOpen) agents.firstOrNull { it.pane == chat.pane } else null
    // Chip ◆ model chỉ có ở opencode/agy hoặc phiên ACP có configOption model.
    val chatModelCapable = chatAgent?.agent?.lowercase() in setOf("opencode", "agy") ||
        chatModels?.agent?.lowercase() in setOf("opencode", "agy") ||
        (chat.isAcp && chatModels != null)
    // Dọn "response thừa" (user duyệt 17/9): một lượt assistant nhiều đoạn về BỌT một
    // bubble, think ẩn. Tính ở đây để dòng đếm, danh sách và chip dùng chung một nguồn.
    val chatMessages = remember(chat.messages) { collapseAssistantTurns(chat.messages) }
    val searchMatches = remember(chatMessages, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else chatMessages.mapIndexedNotNull { idx, msg ->
            if (chatMessageMatchesQuery(msg, q)) idx else null
        }
    }
    LaunchedEffect(searchMatches) {
        if (searchCursor >= searchMatches.size) searchCursor = 0
    }
    val activeSearchMatchIndex = if (searchOpen && searchMatches.isNotEmpty()) {
        searchMatches[searchCursor.coerceIn(0, searchMatches.lastIndex)]
    } else null
    LaunchedEffect(searchOpen, activeSearchMatchIndex) {
        if (!searchOpen) return@LaunchedEffect
        val idx = activeSearchMatchIndex ?: return@LaunchedEffect
        chatListState.animateScrollToItem(idx + 1)
    }
    LaunchedEffect(ui.feedback?.id) {
        ui.feedback?.let { feedback ->
            delay(FEEDBACK_TTL_MS)
            onConsumeFeedback(feedback.id)
        }
    }
    LaunchedEffect(ui.needsSetup) {
        if (!ui.needsSetup) setupPromptDismissed = false
    }

    // Feedback la OVERLAY (khong in-flow): truoc day band chen vao Column roi
    // shrink di -> roster nhun len xuong moi lan send/copy (giat). Gio no dap
    // len vung band AGENTS ngay duoi command band, chi fade vao/ra — layout
    // khong bao gio doi chieu cao. Do cao command band duoc do de neo dung.
    var composerHeightPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(chatOpen) { if (!chatOpen) composerHeightPx = 0 }

    // BoxWithConstraints để biết còn bao nhiêu chỗ SAU KHI bàn phím đã lấy
    // phần của nó (imePadding nằm trên modifier này nên maxHeight đã trừ IME).
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding(),
    ) {
        // Màn rộng (máy gập mở, ≥ 600dp — cùng ngưỡng KohiNavShell/Dbtop/composer):
        // dải agent trong chat xoay dọc trái. Chốt ở tầng BoxWithConstraints vì sâu
        // trong Column là ColumnScope che mất maxWidth.
        // 26/10: một nguồn ngưỡng duy nhất (xem ui/layout/WindowSize.kt).
        val wide = windowSizeOf(maxWidth).isAtLeastMedium
        // Roster cu (cao toi 35% man) da thay bang dai chip luon cao 36dp, khong
        // con tranh cho voi ban phim — hang so dpmax cu bo theo.
        // Scrim status bar = surface: khop voi command band ngay duoi, het
        // seam "thanh noti khac mau phan duoi". Mau lay tu palette active.
        Spacer(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(colors.background),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Status ngan de title khong bi ep; so luong agent da co o band
            // AGENTS, khong lap lai o day.
            // Text status la logic thuan -> ham non-composable queueStatusText;
            // mau phu thuoc ChuColors.current nen van map tai cho goi.
            val status = queueStatusText(ui, hostLinkState)
            val statusColor = when {
                ui.error != null -> colors.error
                ui.loading || (!ui.everLoaded && hostLinkState !is HostLinkState.Connected) -> colors.textMuted
                else -> colors.success
            }
            val hasElicitationForm = remember(activeElicitation?.rpcId) {
                hasSimpleElicitationForm(activeElicitation)
            }
            KohiCommandBand(
                // 1B (duyệt preview 16/10): bỏ tiền tố "OC |" (màu band đã báo loại
                // agent) và bỏ .take(16) cắt cứng GIỮA TỪ — band tự Ellipsis theo
                // độ rộng thật của màn (mở 760dp hay gập 390dp đều dùng hết chỗ).
                title = if (chatOpen) cleanSessionName(chat.name) else "CHAT",
                // Tên phiên tô màu theo loại agent khi mở CHAT (như roster).
                titleColor = if (chatOpen) AgentKind.of(chatAgent?.agent).sessionColor(chatAgent?.name ?: chat.name) else colors.textPrimary,
                // 26/10 (user: "ai cũng biết đây là chat rồi"): bỏ hậu tố "· CHAT".
                // Màn này chỉ có một nghĩa — đang mở hội thoại — nên nhãn lặp lại
                // điều người dùng vừa bấm để vào. Khi không mở chat thì vẫn hiện
                // status kết nối thật (đang quét, offline, live).
                status = if (chatOpen) "" else status,
                statusColor = if (chatOpen) colors.textSecondary else statusColor,
                // Không có nút back trong app (user chốt 16/9): back hệ thống đóng chat (BackHandler) hoặc rời màn.
                onBack = null,
                // Toi mau nen theme: status bar + band + content + rail (man
                // rong) la MOT ton, khong con khoi surface sac bep o tren.
                containerColor = colors.background,
                // 17/10 (user: "tăng kích thước font của tên session ở trên cùng,
                // scale theo font chữ"): tiêu đề phiên bám cỡ chữ terminal (mặc định
                // 14sp): 14 → ~19sp, font to thì tiêu đề to theo (linear) — trần 26sp
                // cho band không vỡ, sàn 16sp. Tiêu đề tab (không phải tên phiên) giữ
                // 18sp (user chốt 17/9 "tăng kích thước chữ Queue").
                titleSize = if (chatOpen) {
                    val baseFont = chatFontSizeSp.takeIf { it > 0f } ?: 14f
                    (baseFont * 1.35f).coerceIn(16f, 26f).sp
                } else {
                    18.sp
                },
            ) {
                if (chatOpen) {
                    KohiCompactAction(
                        label = "⌕",
                        onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) {
                                searchQuery = ""
                                searchCursor = 0
                            }
                        },
                    )
                }
                if (chatOpen && hasAcpOpts) {
                    KohiCompactAction(label = "OPTS", onClick = { optsSheet = true })
                }
                if (chatOpen && chat.isAcp && chat.supportsFork && onForkAcpSession != null) {
                    KohiCompactAction(label = "FORK", onClick = onForkAcpSession)
                }
                if (chatOpen && chat.isAcp && chat.turnActive && onCancelAcpTurn != null) {
                    KohiCompactAction(label = "STOP", onClick = onCancelAcpTurn)
                }
                if (chatOpen && chatListState.canScrollForward) {
                    // 4B (duyệt preview 16/10): ↓ "nhảy xuống tin mới nhất" chỉ hiện
                    // khi ĐÃ cuộn lên — dùng scrollToBottom để xuống tận đáy tin cuối.
                    val bottomIdx = chatBottomIndex(
                        messageCount = chatMessages.size,
                        pendingCount = chatPending.size,
                        hasTailCard = hasElicitationForm || chat.blocked != null,
                        showAcpRunning = chat.isAcp && chat.turnActive && onCancelAcpTurn != null,
                    )
                    KohiCompactAction(label = "↓", onClick = {
                        chatScope.launch { if (bottomIdx >= 0) chatListState.scrollToBottom(bottomIdx) }
                    })
                }
                if (!chatOpen && hostLinkState is HostLinkState.Connected) {
                    KohiCompactAction(label = "PORTS", onClick = { portsOpen = true })
                }
                if (!chatOpen) KohiCompactAction(label = "SYNC", onClick = onRefresh)
                if (!chatOpen) KohiCompactAction(label = "CFG", onClick = { configOpen = true })
            }

            if (chatOpen && searchOpen) {
                InChatSearchBar(
                    query = searchQuery,
                    onQueryChange = {
                        searchQuery = it
                        searchCursor = 0
                    },
                    matchIndex = if (searchMatches.isEmpty()) 0 else searchCursor.coerceIn(0, searchMatches.lastIndex) + 1,
                    matchCount = searchMatches.size,
                    onPrev = {
                        if (searchMatches.isNotEmpty()) {
                            searchCursor = (searchCursor - 1 + searchMatches.size) % searchMatches.size
                        }
                    },
                    onNext = {
                        if (searchMatches.isNotEmpty()) {
                            searchCursor = (searchCursor + 1) % searchMatches.size
                        }
                    },
                    onClose = {
                        searchOpen = false
                        searchQuery = ""
                        searchCursor = 0
                    },
                )
            }
            if (!chatOpen || chat.isAcp) {
                when (val hl = hostLinkState) {
                    is HostLinkState.Error -> Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.error.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChuText(
                            "HostLink: ${hl.message.ifBlank { "disconnected" }}",
                            style = ChuTypography.current.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        KohiCompactAction(label = "RECONNECT", onClick = onReconnectHostLink)
                    }
                    is HostLinkState.Connecting -> KohiNoticeBand(
                        text = "Connecting to ${hl.hostLabel.ifBlank { "host" }}…",
                        color = colors.accent,
                    )
                    else -> Unit
                }
            }

            // Hoist bằng movableContentOf để đổi bố cục wide-rail ↔ narrow (fold/unfold hoặc
            // agents.size chuyển 1 ↔ 2) KHÔNG phá hủy IME focus, cuộn chat hay media viewer.
            val movableBottomBar = remember {
                movableContentOf<@Composable () -> Unit> { content -> content() }
            }
            val queueBottomBar: @Composable () -> Unit = {
                movableBottomBar {
                Column(
                    Modifier
                        .navigationBarsPadding()
                        .onSizeChanged { composerHeightPx = it.height },
                ) {
                MachineStrip(machine, preview = true, cells = stripCells)
                val composerBusy = chat.sending || (chat.isAcp && chat.turnActive)
                val paneQueued = chat.pane?.let { queuedMessages[it] }.orEmpty()
                if (paneQueued.isNotEmpty() && chat.pane != null) {
                    val activePane = chat.pane
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                            .heightIn(max = 120.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        paneQueued.forEachIndexed { idx, qText ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.surfaceVariant, BoxShape)
                                    .border(1.dp, colors.accent.copy(alpha = 0.35f), BoxShape)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ChuText(
                                    "#${idx + 1}",
                                    style = ChuTypography.current.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = colors.accent,
                                    maxLines = 1,
                                )
                                ChuText(
                                    qText,
                                    style = ChuTypography.current.labelSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .noRippleClickable {
                                            prompt = qText
                                            onRemoveQueuedMessage?.invoke(activePane, idx)
                                        },
                                )
                                ChuText(
                                    "×",
                                    style = ChuTypography.current.label.copy(fontWeight = FontWeight.Bold),
                                    color = colors.textMuted,
                                    modifier = Modifier
                                        .noRippleClickable { onRemoveQueuedMessage?.invoke(activePane, idx) }
                                        .padding(horizontal = 4.dp),
                                )
                            }
                        }
                    }
                }
                if (selectedAcpPhotos.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        selectedAcpPhotos.forEach { uri ->
                            SelectedPhotoChip(
                                uri = uri,
                                onRemove = { selectedAcpPhotos = selectedAcpPhotos.filterNot { it == uri } },
                            )
                        }
                    }
                }
                val acpCommands = if (chat.isAcp) chat.availableCommands else emptyList()
                val slashAutocomplete = remember(acpCommands, prompt) {
                    if (acpCommands.isEmpty() || !prompt.startsWith("/") || prompt.contains(' ') || prompt.contains('\n')) {
                        emptyList()
                    } else {
                        val typed = prompt.removePrefix("/")
                        acpCommands
                            .filter { cmd ->
                                typed.isEmpty() ||
                                    cmd.name.contains(typed, ignoreCase = true) ||
                                    cmd.description.contains(typed, ignoreCase = true)
                            }
                            .sortedBy { if (typed.isNotEmpty() && it.name.startsWith(typed, ignoreCase = true)) 0 else 1 }
                    }
                }
                if (slashAutocomplete.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        slashAutocomplete.forEach { cmd ->
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 220.dp)
                                    .background(colors.surfaceVariant, BoxShape)
                                    .border(1.dp, colors.accent.copy(alpha = 0.45f), BoxShape)
                                    .noRippleClickable {
                                        prompt = "/${cmd.name} "
                                        warnedUnknownCmd = null
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    ChuText(
                                        "/${cmd.name}",
                                        style = ChuTypography.current.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = colors.accent,
                                        maxLines = 1,
                                    )
                                    if (cmd.inputHint.isNotBlank()) {
                                        ChuText(
                                            cmd.inputHint,
                                            style = ChuTypography.current.labelSmall,
                                            color = colors.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (cmd.description.isNotBlank()) {
                                    ChuText(
                                        cmd.description,
                                        style = ChuTypography.current.labelSmall,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (prompt.isBlank() && acpCommands.isNotEmpty()) {
                            ChuText(
                                "/",
                                style = ChuTypography.current.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.accent,
                                modifier = Modifier
                                    .background(colors.surfaceVariant, BoxShape)
                                    .border(1.dp, colors.accent.copy(alpha = 0.45f), BoxShape)
                                    .noRippleClickable {
                                        prompt = "/"
                                        warnedUnknownCmd = null
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        val voiceTag = if (voiceLang == "vi-VN") "VI" else "EN"
                        ChuText(
                            "MIC $voiceTag",
                            style = ChuTypography.current.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.textSecondary,
                            modifier = Modifier
                                .background(colors.surfaceVariant, BoxShape)
                                .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA), BoxShape)
                                .combinedClickable(
                                    onClick = { launchVoiceDictation() },
                                    onLongClick = {
                                        voiceLang = if (voiceLang == "vi-VN") "en-US" else "vi-VN"
                                        val label = if (voiceLang == "vi-VN") "VN (vi-VN)" else "EN (en-US)"
                                        onShowFeedbackNow("Voice language: $label", QueueFeedbackTone.Info)
                                    },
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                        val queuePane = chat.pane
                        if (chat.isAcp && chat.turnActive && prompt.isNotBlank() && onEnqueueMessage != null && queuePane != null) {
                            KohiCompactAction(
                                label = "QUEUE",
                                onClick = {
                                    val q = prompt.trim()
                                    if (q.isNotEmpty()) {
                                        onEnqueueMessage(queuePane, q)
                                        prompt = ""
                                        warnedUnknownCmd = null
                                    }
                                },
                            )
                        }
                        if (onResolveChatPath != null) {
                            ChuText(
                                "PATH",
                                style = ChuTypography.current.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.textSecondary,
                                modifier = Modifier
                                    .background(colors.surfaceVariant, BoxShape)
                                    .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA), BoxShape)
                                    .noRippleClickable { pathFinderOpen = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        if (prompt.isBlank()) {
                            learnedPhrases.forEach { phrase ->
                                ChuText(
                                    phrase,
                                    style = ChuTypography.current.labelSmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .widthIn(max = 180.dp)
                                        .background(colors.surfaceVariant, BoxShape)
                                        .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA), BoxShape)
                                        .noRippleClickable {
                                            prompt = phrase
                                            warnedUnknownCmd = null
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
                QueueComposer(
                    value = prompt,
                    onValueChange = {
                        prompt = it
                        warnedUnknownCmd = null
                    },
                    agent = chatAgent,
                    sending = composerBusy,
                    hasAttachments = chat.isAcp && selectedAcpPhotos.isNotEmpty(),
                    focusRequester = composerFocus,
                    placeholder = "Reply to ${cleanSessionName(chat.name)}…",
                    sendLabel = "[SEND ↵]",
                    showAgentMention = false,
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            ChuButton(
                                onClick = { if (!chat.uploading) attachSheetOpen = true },
                                enabled = !chat.uploading,
                                variant = ChuButtonVariant.Ghost,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
                                minHeight = 34.dp,
                            ) {
                                ChuText(
                                    when {
                                        !chat.uploading -> "⊕"
                                        chat.uploadProgress != null -> chat.uploadProgress
                                        else -> "…"
                                    },
                                    style = ChuTypography.current.label.copy(fontWeight = FontWeight.Bold),
                                    color = if (chat.uploading) colors.disabledText else colors.textMuted,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    },
                    onSend = {
                        if (composerBusy) return@QueueComposer
                        val text = prompt.trim()
                        val photos = selectedAcpPhotos
                        val activePane = chat.pane
                        if (chat.isAcp && photos.isNotEmpty() && activePane != null && onSendAcpWithImages != null) {
                            warnedUnknownCmd = null
                            val accepted = onSendAcpWithImages(activePane, text, photos)
                            if (accepted) {
                                if (text.isNotEmpty()) quickPhrases.record(text)
                                selectedAcpPhotos = emptyList()
                                prompt = ""
                            }
                            return@QueueComposer
                        }
                        if (text.isEmpty()) return@QueueComposer
                        if (acpCommands.isNotEmpty() && text.startsWith("/")) {
                            val cmdName = text.removePrefix("/").substringBefore(' ').substringBefore('\n').trim()
                            val cmdKey = cmdName.lowercase()
                            val known = acpCommands.any { it.name.equals(cmdName, ignoreCase = true) }
                            if (cmdName.isNotEmpty() && !known && warnedUnknownCmd != cmdKey) {
                                warnedUnknownCmd = cmdKey
                                onShowFeedback(
                                    "Unknown command /$cmdName — tap Send again to send as text",
                                    QueueFeedbackTone.Warning,
                                )
                                return@QueueComposer
                            }
                        }
                        warnedUnknownCmd = null
                        quickPhrases.record(text)
                        onSendChat(text)
                        prompt = ""
                    },
                )
                }
                }
            }
            // Nhận lambda mới mỗi lần recompose (như movableBottomBar) — KHÔNG capture `chat`
            // trong `remember { movableContentOf { ... } }`, nếu không chat/messages bị đóng băng
            // ở lần compose đầu tiên (mở session ra trống trơn).
            val movableThread = remember {
                movableContentOf<@Composable () -> Unit> { content -> content() }
            }
            @Composable
            fun threadContent(diffForHeader: WorkspaceDiff?) {
                movableThread {
                    ChatThreadView(
                        chat = chat,
                        chatAgent = chatAgent,
                        chatMessages = chatMessages,
                        chatFontSizeSp = chatFontSizeSp,
                        chatListState = chatListState,
                        onLoadOlder = onLoadOlderChat,
                        onAnswerBlocked = onAnswerBlocked,
                        onSubmitBlocked = onSubmitBlocked,
                        onRetry = onRefreshChat,
                        pending = chatPending,
                        onRetryPending = onRetryPending,
                        onDismissPending = onDismissPending,
                        onCancelAcpTurn = onCancelAcpTurn,
                        activeElicitation = activeElicitation,
                        onSubmitElicitation = onSubmitElicitation,
                        onElicitationAction = onElicitationAction,
                        diff = diffForHeader,
                        onOpenDiff = { diffOpen = true },
                        madeCount = madeAssets.size,
                        onOpenMade = { madeSheetOpen = true },
                        swarmCount = swarmCount,
                        onOpenSwarm = { swarmSheetOpen = true },
                        modelState = if (chatModelCapable) chatModels else null,
                        onOpenModels = { modelSheet = true; onLoadChatModels() },
                        composerFocus = composerFocus,
                        keyboard = keyboard,
                        searchQuery = if (searchOpen) searchQuery.trim() else "",
                        activeSearchIndex = activeSearchMatchIndex,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            if (chatOpen) {
                val onSwitchAgent: (String) -> Unit = { p -> selectedPane = p; onOpenChat(p) }
                val railVisible = agents.size > 1
                if (wide && railVisible) {
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        Column(Modifier.width(176.dp).fillMaxHeight()) {
                            QueueAgentRail(
                                agents = agents,
                                currentPane = chat.pane,
                                chatSeen = chatSeen,
                                onSwitch = onSwitchAgent,
                                orientation = AgentRailOrientation.Vertical,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                            )
                            RailWorkspace(chatDiff, onOpenDiff = { diffOpen = true })
                        }
                        Box(
                            Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
                        )
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Box(Modifier.weight(1f).fillMaxWidth()) { threadContent(null) }
                            queueBottomBar()
                        }
                    }
                } else {
                    Box(Modifier.fillMaxWidth().weight(1f)) { threadContent(chatDiff) }
                    if (railVisible) {
                        QueueAgentRail(
                            agents = agents,
                            currentPane = chat.pane,
                            chatSeen = chatSeen,
                            onSwitch = onSwitchAgent,
                            orientation = AgentRailOrientation.Horizontal,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
            // Lỗi mạng của app, hoặc qsrv không đọc được herdr (agents rỗng KHÔNG có
            // nghĩa là hết phiên) — cả hai đều phải nói ra, không để danh sách trống im.
            val notice = ui.error ?: ui.state.agentsError?.let { "Could not read agents: $it" }
            if (!notice.isNullOrBlank()) {
                KohiNoticeBand(
                    text = notice,
                    color = colors.error,
                    urgent = ui.error != null,
                )
            }

            QueueModeSwitch(
                mode = mode,
                threadsCount = agents.size,
                onSelect = { picked -> goTo(picked) },
            )

                // HorizontalPager: vuốt trái/phải siêu mượt giữa HỘI THOẠI ↔ FILES (đồng bộ Dashboard)
                // Không compose sẵn trang kề (mặc định 0): trang được compose ngay khi bắt đầu
                // kéo nên vẫn mượt, mà không phải recompose cả hai danh sách mỗi lần state đổi.
                HorizontalPager(
                    state = pagerState,
                    key = { page -> QueueMode.entries[page].name.lowercase() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) { page ->
                    when (QueueMode.entries[page]) {
                        QueueMode.Threads -> QueueConversationList(
                            agents = agents,
                            selectedPane = pane,
                            chatSeen = chatSeen,
                            // Mở chat cũng nhớ phiên đó làm đích ô gõ khi quay lại (17/9).
                            onOpenChat = { p ->
                                selectedPane = p
                                onOpenChat(p)
                            },
                            onSelect = { p -> selectedPane = p },
                            onNewSession = { launchOpen = true },
                            onKillAcpSession = if (onKillAcpSession != null) { id -> killKeeperId = id } else null,
                        )
                        // FILES = file portal dufs (trước là tab riêng ở thanh dưới; user gộp 23/9).
                        // BackHandler của nó đứng trong trang này nên back = lên thư mục cha, ở gốc thì về HỘI THOẠI.
                        QueueMode.Files -> com.jossephus.chuchu.ui.screens.Web.WebPortalScreen(
                            url = portalUrl,
                            onClose = { goTo(QueueMode.Threads) },
                            embedded = true,
                            onSearch = onSearchFiles,
                            hostList = onHostListFiles,
                            hostSearch = onHostSearchFiles,
                            hostRead = onHostReadFile,
                            hostThumb = onFetchHostThumb,
                            hostWatchFile = onWatchHostFile,
                            hostCacheKey = hostCacheKey,
                        )
                        // MACHINE (25/9): bảng usage/machine — tab xem, không ô gõ.
                        QueueMode.Machine -> MachineStrip(
                            machine,
                            cells = stripCells,
                            onUsageVisible = onUsageVisible,
                            onRefreshUsage = onRefreshUsage,
                            onSwitchAgyAccount = onSwitchAgyAccount,
                            asPage = true,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // Ô gõ chỉ hiện trong HỘI THOẠI. Queue task đang chờ nằm ngay trong
            // transcript; CONVERSATIONS / FILES / MACHINE là bề mặt xem.
            // Nhánh wide-rail đã gọi queueBottomBar trong cột phải — bỏ ở đây
            // khỏi nhân đôi dải máy + ô gõ.
            if (chatOpen && !(chatOpen && wide && agents.size > 1)) {
                queueBottomBar()
            }
        }

        if (configOpen || (ui.needsSetup && !setupPromptDismissed)) {
            QueueConfigDialog(
                currentUrl = currentUrl,
                currentToken = currentToken,
                stripCells = stripCells,
                onToggleStripCell = onToggleStripCell,
                onSave = { url, token ->
                    onSaveConfig(url, token)
                    configOpen = false
                    setupPromptDismissed = false
                },
                onDismiss = {
                    configOpen = false
                    setupPromptDismissed = true
                },
            )
        }


        // Overlay feedback: dap len canh DUOI, ngay tren composer (user doi
        // 26/8 — truoc day o tren, che band AGENTS). Van la overlay fade
        // vao/ra, khong anh huong layout; truot len tu duoi cho hop huong.
        androidx.compose.animation.AnimatedVisibility(
            visible = ui.feedback != null,
            enter = androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(150),
            ) + androidx.compose.animation.slideInVertically(
                androidx.compose.animation.core.tween(150),
            ) { it / 3 },
            exit = androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(250),
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .offset { IntOffset(0, -composerHeightPx) },
        ) {
            ui.feedback?.let { feedback ->
                KohiFeedbackBand(
                    text = feedback.text,
                    color = feedback.tone.color(),
                    onDismiss = { onConsumeFeedback(feedback.id) },
                )
            }
        }
    }
}

/**
 * WHY: text status la logic thuan, khong cham Compose state — cung mot
 * QueueUiState luon ra cung mot chuoi, test duoc khong can compose harness.
 * Thu tu if LA nghiep vu: loading nuot error (dang quet lai); mau tuong ung
 * van map rieng tai composable.
 */
private fun queueStatusText(
    ui: QueueUiState,
    hostLinkState: HostLinkState = HostLinkState.Disconnected,
): String = when {
    ui.loading -> "SCANNING"
    ui.error != null -> "OFFLINE"
    !ui.everLoaded && hostLinkState is HostLinkState.Connected -> "LIVE"
    !ui.everLoaded -> "NOT SCANNED"
    else -> "LIVE"
}

private const val FEEDBACK_TTL_MS = 3_200L

/**
 * Thân thread chat (hàng meta + danh sách tin): tách riêng để nhánh chatOpen rẽ
 * hẹp/rộng (28/9) mà không chép hai bản — meta và QueueChatView chỉ định nghĩa một lần.
 */
@Composable
// internal (đổi từ private 12/10): BubbleShell tái dùng đúng màn chat này —
// một implementation duy nhất cho cả Queue đầy đủ lẫn bubble, không fork UI chat.
internal fun ChatThreadView(
    chat: ChatUiState,
    chatAgent: QueueAgent?,
    chatMessages: List<ChatMessage>,
    chatFontSizeSp: Float,
    chatListState: LazyListState,
    onLoadOlder: () -> Unit,
    onAnswerBlocked: (Int) -> Unit,
    onSubmitBlocked: (List<Int>) -> Unit,
    onRetry: () -> Unit = {},
    pending: List<PendingSend> = emptyList(),
    onRetryPending: (Long) -> Unit = {},
    onDismissPending: (Long) -> Unit = {},
    onCancelAcpTurn: (() -> Unit)? = null,
    activeElicitation: AcpElicitationRequest? = null,
    onSubmitElicitation: (Map<String, Any>) -> Unit = {},
    onElicitationAction: (String) -> Unit = {},
    /** Diff thư mục của pane (6/11); null = không hiện pill (bubble không truyền). */
    diff: WorkspaceDiff? = null,
    onOpenDiff: () -> Unit = {},
    madeCount: Int = 0,
    onOpenMade: () -> Unit = {},
    swarmCount: Int = 0,
    onOpenSwarm: () -> Unit = {},
    /** Model hiện tại + catalog; null = agent không hỗ trợ đổi model (không hiện chip). */
    modelState: ModelsUiState? = null,
    onOpenModels: () -> Unit = {},
    composerFocus: FocusRequester,
    keyboard: SoftwareKeyboardController?,
    searchQuery: String = "",
    activeSearchIndex: Int? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        ChatMetaRow(
            chat = chat,
            diff = diff,
            onOpenDiff = onOpenDiff,
            madeCount = madeCount,
            onOpenMade = onOpenMade,
            swarmCount = swarmCount,
            onOpenSwarm = onOpenSwarm,
            modelState = modelState,
            onOpenModels = onOpenModels,
        )
        QueueChatView(
            chat = chat,
            onLoadOlder = onLoadOlder,
            messages = chatMessages,
            fontSizeSp = chatFontSizeSp,
            kind = AgentKind.of(chatAgent?.agent),
            listState = chatListState,
            onAnswerBlocked = { opt ->
                onAnswerBlocked(opt.n)
                if (opt.opensComposer) {
                    composerFocus.requestFocus()
                    keyboard?.show()
                }
            },
            onSubmitBlocked = onSubmitBlocked,
            onRetry = onRetry,
            pending = pending,
            onRetryPending = onRetryPending,
            onDismissPending = onDismissPending,
            onCancelAcpTurn = onCancelAcpTurn,
            activeElicitation = activeElicitation,
            onSubmitElicitation = onSubmitElicitation,
            onElicitationAction = onElicitationAction,
            searchQuery = searchQuery,
            activeSearchIndex = activeSearchIndex,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        if (chat.plan.isNotEmpty()) {
            key(chat.pane) {
                StickyPlanCard(
                    plan = chat.plan,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * Hàng meta của chat: thư mục làm việc + chip ◆ model (opencode/agy) + context +
 * pill diff. Trạng thái, loại agent và tuổi tin nhắn đã hiện ở chỗ khác.
 */
@Composable
private fun ChatMetaRow(
    chat: ChatUiState,
    diff: WorkspaceDiff? = null,
    onOpenDiff: () -> Unit = {},
    madeCount: Int = 0,
    onOpenMade: () -> Unit = {},
    swarmCount: Int = 0,
    onOpenSwarm: () -> Unit = {},
    modelState: ModelsUiState? = null,
    onOpenModels: () -> Unit = {},
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val cwd = chat.cwd.trim()
    val hasSessionChips = madeCount > 0 || swarmCount > 0
    if (cwd.isBlank() && modelState == null && !hasSessionChips) return
    val home = chat.home.trimEnd('/')
    val shortCwd = if (home.isNotBlank() && (cwd == home || cwd.startsWith("$home/"))) {
        "~" + cwd.removePrefix(home)
    } else {
        cwd
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        val narrowWithChip = maxWidth < 380.dp && (modelState != null || hasSessionChips)
        val contextText: @Composable () -> Unit = {
            chat.context?.let { cx ->
                val p = cx.percent
                ChuText(
                    "ctx $p%",
                    style = type.labelSmall,
                    color = when {
                        p >= 85 -> colors.error
                        p >= 70 -> colors.warning
                        else -> colors.textMuted
                    },
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        val sessionChips: @Composable () -> Unit = {
            if (madeCount > 0) {
                ChuText(
                    "MADE $madeCount",
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.accent,
                    maxLines = 1,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .background(colors.accent.copy(alpha = 0.12f), BoxShape)
                        .border(1.dp, colors.accent.copy(alpha = 0.45f), BoxShape)
                        .noRippleClickable(onClick = onOpenMade)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (swarmCount > 0) {
                ChuText(
                    "SWARM $swarmCount",
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.warning,
                    maxLines = 1,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .background(colors.warning.copy(alpha = 0.12f), BoxShape)
                        .border(1.dp, colors.warning.copy(alpha = 0.45f), BoxShape)
                        .noRippleClickable(onClick = onOpenSwarm)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        val chip: @Composable () -> Unit = {
            if (modelState != null) {
                AgentModelChip(
                    state = modelState,
                    onClick = onOpenModels,
                    modifier = Modifier.padding(start = 4.dp).widthIn(max = 180.dp),
                )
            }
        }
        if (narrowWithChip) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChuText(
                        shortCwd,
                        style = type.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    contextText()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    sessionChips()
                    DiffPill(diff, onClick = onOpenDiff, modifier = Modifier.padding(start = 8.dp))
                    chip()
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChuText(
                    shortCwd,
                    style = type.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                contextText()
                sessionChips()
                DiffPill(diff, onClick = onOpenDiff, modifier = Modifier.padding(start = 8.dp))
                chip()
            }
        }
    }
}

/** Việc cần làm với một cú back khi đang ở màn Queue. */
internal enum class QueueBackAction { CloseChat, GoToThreads, Leave }
/**
 * Luật back của màn Queue, tách khỏi Compose để test được. Bóc lớp từ trên xuống:
 * chat toàn màn → trang FILES/MACHINE lùi về HỘI THOẠI → ở gốc mới nhường cho nav.
 * Dialog là cửa sổ riêng, tự xử lý back nên không nằm trong luật này.
 */
internal fun queueBackAction(chatOpen: Boolean, mode: QueueMode): QueueBackAction = when {
    chatOpen -> QueueBackAction.CloseChat
    mode != QueueMode.Threads -> QueueBackAction.GoToThreads
    else -> QueueBackAction.Leave
}

private fun resolveUploadItem(context: Context, uri: Uri, index: Int): InboxUploadItem {
    var name: String? = null
    var size = -1L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { i ->
                    if (!c.isNull(i)) name = c.getString(i)
                }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { i ->
                    if (!c.isNull(i)) size = c.getLong(i)
                }
            }
        }
    }
    val fallback = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "file_${index + 1}"
    val safeName = (name?.takeIf { it.isNotBlank() } ?: fallback).replace(Regex("[/\\\\\u0000]"), "_")
    return InboxUploadItem(safeName, size) { context.contentResolver.openInputStream(uri) }
}

/**
 * Ghép một hoặc nhiều đường dẫn vừa tải lên vào ô gõ chat.
 * Dùng [shellQuotePath] để tên file có khoảng trắng không dính lẫn khi chèn nhiều file liền nhau;
 * tên sạch vẫn giữ nguyên không bọc nháy.
 */
private fun isRiskyModeValue(value: String, label: String): Boolean {
    val hay = "$value $label".lowercase()
    return hay.contains("bypass") || hay.contains("yolo") || hay.contains("autopilot")
}

@Composable
private fun InChatSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matchIndex: Int,
    matchCount: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant)
            .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChuText("⌕", style = type.label, color = colors.accent)
        ChuTextField(
            value = query,
            onValueChange = onQueryChange,
            label = "",
            placeholder = "search messages…",
            singleLine = true,
            showLabel = false,
            autoFocus = true,
            verticalPadding = 6.dp,
            modifier = Modifier.weight(1f),
        )
        if (query.isNotBlank()) {
            ChuText(
                if (matchCount == 0) "0/0" else "$matchIndex/$matchCount",
                style = type.labelSmall,
                color = if (matchCount == 0) colors.textMuted else colors.accent,
                maxLines = 1,
            )
            KohiCompactAction(label = "↑", onClick = onPrev)
            KohiCompactAction(label = "↓", onClick = onNext)
        }
        KohiCompactAction(label = "×", onClick = onClose)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AcpOptionsSheetContent(
    currentModeId: String,
    modeConfigOption: AcpConfigOption?,
    configOptions: List<AcpConfigOption>,
    supportsFork: Boolean,
    onSetConfigOption: ((String, Any) -> Unit)?,
    onForkSession: (() -> Unit)?,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val context = LocalContext.current
    val activeMode = modeConfigOption?.currentValue?.ifBlank { currentModeId } ?: currentModeId
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .heightIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChuText("▌", style = type.labelSmall, color = colors.accent)
            Spacer(Modifier.width(6.dp))
            ChuText(
                "SESSION OPTIONS",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
        }
        if (modeConfigOption != null || activeMode.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChuText(
                    "MODE",
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textMuted,
                )
                val choices = modeConfigOption?.values.orEmpty()
                if (choices.isEmpty()) {
                    ChuText(
                        activeMode,
                        style = type.label,
                        color = colors.accent,
                        modifier = Modifier
                            .background(colors.surfaceVariant, BoxShape)
                            .border(1.dp, colors.accent, BoxShape)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                } else {
                    choices.forEach { (value, label) ->
                        val selected = value == activeMode
                        val risky = isRiskyModeValue(value, label)
                        val borderColor = when {
                            selected -> colors.accent
                            risky -> colors.warning.copy(alpha = 0.7f)
                            else -> colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)
                        }
                        val applyMode = {
                            if (modeConfigOption != null) {
                                onSetConfigOption?.invoke(modeConfigOption.id, value)
                            }
                        }
                        val clickMod = if (risky && !selected) {
                            Modifier.combinedClickable(
                                onClick = {
                                    Toast.makeText(context, "Hold to confirm", Toast.LENGTH_SHORT).show()
                                },
                                onLongClick = { applyMode() },
                            )
                        } else {
                            Modifier.noRippleClickable { applyMode() }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (risky && !selected) colors.warning.copy(alpha = 0.08f)
                                    else colors.surfaceVariant,
                                    BoxShape,
                                )
                                .border(1.dp, borderColor, BoxShape)
                                .then(clickMod)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChuText(
                                if (selected) "●" else "○",
                                style = type.labelSmall,
                                color = if (selected) colors.accent else colors.textMuted,
                            )
                            Spacer(Modifier.width(8.dp))
                            ChuText(
                                label.ifBlank { value },
                                style = type.label.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                                color = if (selected) colors.textPrimary else colors.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            if (risky && !selected) {
                                ChuText("hold", style = type.labelSmall, color = colors.warning)
                            }
                        }
                    }
                }
            }
        }
        if (configOptions.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(configOptions, key = AcpConfigOption::id) { opt ->
                    val valueSet = opt.values.map { it.first.lowercase() }.toSet()
                    val isBool = (opt.values.isEmpty() && (opt.currentValue == "true" || opt.currentValue == "false")) ||
                        valueSet == setOf("true", "false")
                    if (isBool) {
                        val checked = opt.currentValue.equals("true", ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.surfaceVariant, BoxShape)
                                .border(
                                    1.dp,
                                    if (checked) colors.accent else colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                                    BoxShape,
                                )
                                .noRippleClickable { onSetConfigOption?.invoke(opt.id, !checked) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChuText(
                                if (checked) "[✔]" else "[ ]",
                                style = type.label.copy(fontWeight = FontWeight.Bold),
                                color = if (checked) colors.success else colors.textMuted,
                            )
                            Spacer(Modifier.width(8.dp))
                            ChuText(
                                opt.name,
                                style = type.label,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ChuText(
                                opt.name.uppercase(),
                                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.textMuted,
                            )
                            opt.values.forEach { (value, label) ->
                                val selected = value == opt.currentValue
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colors.surfaceVariant, BoxShape)
                                        .border(
                                            1.dp,
                                            if (selected) colors.accent else colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                                            BoxShape,
                                        )
                                        .noRippleClickable { onSetConfigOption?.invoke(opt.id, value) }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ChuText(
                                        if (selected) "●" else "○",
                                        style = type.labelSmall,
                                        color = if (selected) colors.accent else colors.textMuted,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    ChuText(
                                        label.ifBlank { value },
                                        style = type.label.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                                        color = if (selected) colors.textPrimary else colors.textSecondary,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (supportsFork && onForkSession != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                KohiCompactAction(label = "FORK SESSION", onClick = onForkSession)
            }
        }
    }
}

@Composable
private fun HostPortsSheetContent(
    ports: List<HostPortListener>,
    loading: Boolean,
    probeResults: Map<Int, Boolean> = emptyMap(),
    onRefresh: () -> Unit,
    onProbePort: ((Int) -> Unit)? = null,
    onCopy: (Int) -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val sortedPorts = remember(ports) {
        ports.sortedWith(
            compareByDescending<HostPortListener> { it.isWebLikely }
                .thenBy { it.port },
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChuText("▌", style = type.labelSmall, color = colors.accent)
            Spacer(Modifier.width(6.dp))
            ChuText(
                "LISTENING PORTS",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            KohiCompactAction(label = "SYNC", onClick = onRefresh)
        }
        when {
            loading && sortedPorts.isEmpty() -> ChuText(
                "Loading ports…",
                style = type.labelSmall,
                color = colors.textMuted,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            sortedPorts.isEmpty() -> ChuText(
                "No listening ports",
                style = type.labelSmall,
                color = colors.textMuted,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(sortedPorts, key = { "${it.family}:${it.addr}:${it.port}:${it.pid}" }) { listener ->
                    val webLikely = listener.isWebLikely
                    val probeOpen = probeResults[listener.port]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (webLikely) colors.surfaceVariant else colors.surfaceVariant.copy(alpha = 0.55f),
                                BoxShape,
                            )
                            .border(
                                1.dp,
                                if (webLikely) colors.accent.copy(alpha = 0.45f)
                                else colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                                BoxShape,
                            )
                            .noRippleClickable { onCopy(listener.port) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            ChuText(
                                listener.process.ifBlank { "—" },
                                style = type.label.copy(fontWeight = if (webLikely) FontWeight.Bold else FontWeight.Normal),
                                color = if (webLikely) colors.textPrimary else colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            ChuText(
                                "${listener.addr}:${listener.port}",
                                style = type.labelSmall.copy(fontWeight = if (webLikely) FontWeight.Bold else FontWeight.Normal),
                                color = if (webLikely) colors.accent else colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (listener.pid > 0) {
                            ChuText(
                                "pid ${listener.pid}",
                                style = type.labelSmall,
                                color = colors.textMuted,
                                maxLines = 1,
                            )
                        }
                        if (probeOpen != null) {
                            ChuText(
                                if (probeOpen) "OPEN" else "CLOSED",
                                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (probeOpen) colors.success else colors.error,
                                maxLines = 1,
                            )
                        }
                        if (onProbePort != null) {
                            KohiCompactAction(
                                label = "PROBE",
                                onClick = { onProbePort(listener.port) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class AttachTab(val label: String) {
    Photos("PHOTOS"),
    Device("DEVICE"),
    Host("HOST"),
}

@Composable
private fun SelectedPhotoChip(
    uri: Uri,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val colors = ChuColors.current
    val type = ChuTypography.current
    var thumb by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        thumb = withContext(Dispatchers.IO) { loadLocalPhotoThumb(context, uri, 96) }
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(BoxShape)
            .background(colors.surfaceVariant)
            .border(1.dp, colors.accent.copy(alpha = 0.45f), BoxShape),
    ) {
        val img = thumb
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            ChuText(
                "IMG",
                style = type.labelSmall,
                color = colors.textMuted,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        ChuText(
            "×",
            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .background(colors.background.copy(alpha = 0.8f))
                .noRippleClickable(onClick = onRemove)
                .padding(horizontal = 3.dp),
        )
    }
}

@Composable
private fun AttachSheetContent(
    isAcp: Boolean,
    cwd: String,
    existingPhotoCount: Int = 0,
    onPickDeviceFiles: () -> Unit,
    onAddAcpPhotos: (List<Uri>) -> Unit,
    onInsertHostPath: (String) -> Unit,
    onHostSearchFiles: (suspend (String, String, Int?) -> FileSearchResult?)?,
    onResolveChatPath: (suspend (String, String) -> List<String>)?,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val context = LocalContext.current
    var tab by remember { mutableStateOf(if (isAcp) AttachTab.Photos else AttachTab.Device) }
    val photoPerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
    } else if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    fun checkPhotoPerm(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, photoPerms.first()) == PackageManager.PERMISSION_GRANTED
    }
    var hasPhotoPerm by remember { mutableStateOf(checkPhotoPerm()) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        hasPhotoPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            grants[Manifest.permission.READ_MEDIA_IMAGES] == true ||
                grants[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true ||
                checkPhotoPerm()
        } else {
            grants[photoPerms.first()] == true || checkPhotoPerm()
        }
    }
    var recentPhotos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var loadingPhotos by remember { mutableStateOf(false) }
    var pickedPhotos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var hostQuery by remember { mutableStateOf("") }
    var hostResults by remember { mutableStateOf<List<String>>(emptyList()) }
    var hostSearching by remember { mutableStateOf(false) }

    LaunchedEffect(tab, hasPhotoPerm) {
        if (tab != AttachTab.Photos || !hasPhotoPerm) return@LaunchedEffect
        loadingPhotos = true
        try {
            recentPhotos = withContext(Dispatchers.IO) { queryRecentPhotos(context, 48) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            recentPhotos = emptyList()
        } finally {
            loadingPhotos = false
        }
    }

    LaunchedEffect(tab, hostQuery, cwd) {
        if (tab != AttachTab.Host) return@LaunchedEffect
        val q = hostQuery.trim()
        if (q.isEmpty()) {
            hostResults = emptyList()
            hostSearching = false
            return@LaunchedEffect
        }
        delay(200)
        hostSearching = true
        try {
            val hits = if (onHostSearchFiles != null) {
                onHostSearchFiles(cwd.ifBlank { "~" }, q, null)?.hits?.map { it.path }.orEmpty()
            } else {
                emptyList()
            }
            hostResults = if (hits.isNotEmpty() || onResolveChatPath == null) {
                hits
            } else {
                onResolveChatPath(q, cwd)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            hostResults = emptyList()
        } finally {
            hostSearching = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .heightIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AttachTab.entries.forEach { t ->
                val selected = t == tab
                ChuText(
                    t.label,
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (selected) colors.accent else colors.textMuted,
                    modifier = Modifier
                        .background(
                            if (selected) colors.accent.copy(alpha = 0.14f) else colors.surfaceVariant,
                            BoxShape,
                        )
                        .border(
                            1.dp,
                            if (selected) colors.accent else colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                            BoxShape,
                        )
                        .noRippleClickable { tab = t }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (tab == AttachTab.Photos && isAcp) {
                val totalCount = (existingPhotoCount + pickedPhotos.size).coerceAtMost(QueueViewModel.MAX_ACP_IMAGES)
                ChuText(
                    "$totalCount/${QueueViewModel.MAX_ACP_IMAGES}",
                    style = type.labelSmall,
                    color = if (totalCount >= QueueViewModel.MAX_ACP_IMAGES) colors.warning else colors.textMuted,
                    maxLines = 1,
                )
            }
            if (tab == AttachTab.Photos && pickedPhotos.isNotEmpty() && isAcp) {
                KohiCompactAction(
                    label = "ADD (${pickedPhotos.size})",
                    onClick = { onAddAcpPhotos(pickedPhotos) },
                )
            }
        }

        when (tab) {
            AttachTab.Photos -> {
                if (!isAcp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChuText(
                            "Native photo attachments require an ACP session. Use DEVICE to upload files to ~/inbox.",
                            style = type.labelSmall,
                            color = colors.textMuted,
                        )
                        KohiCompactAction(label = "PICK FROM DEVICE", onClick = onPickDeviceFiles)
                    }
                } else if (!hasPhotoPerm) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChuText(
                            "Allow photo access to browse recent images here, or pick directly via system picker.",
                            style = type.labelSmall,
                            color = colors.textMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KohiCompactAction(
                                label = "ALLOW PHOTOS",
                                onClick = { permLauncher.launch(photoPerms) },
                            )
                            KohiCompactAction(label = "DEVICE PICKER", onClick = onPickDeviceFiles)
                        }
                    }
                } else if (loadingPhotos && recentPhotos.isEmpty()) {
                    ChuText("Loading recent photos…", style = type.labelSmall, color = colors.textMuted)
                } else if (recentPhotos.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChuText("No recent photos found", style = type.labelSmall, color = colors.textMuted)
                        KohiCompactAction(label = "DEVICE PICKER", onClick = onPickDeviceFiles)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        gridItems(recentPhotos, key = { it.toString() }) { uri ->
                            val selected = uri in pickedPhotos
                            AttachPhotoTile(
                                uri = uri,
                                selected = selected,
                                onClick = {
                                    val remaining = (QueueViewModel.MAX_ACP_IMAGES - existingPhotoCount).coerceAtLeast(0)
                                    pickedPhotos = when {
                                        selected -> pickedPhotos - uri
                                        pickedPhotos.size < remaining -> pickedPhotos + uri
                                        else -> pickedPhotos
                                    }
                                },
                            )
                        }
                    }
                }
            }
            AttachTab.Device -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChuText(
                        "Pick one or more files from this device to upload to ~/inbox on the host.",
                        style = type.labelSmall,
                        color = colors.textMuted,
                    )
                    KohiCompactAction(label = "OPEN SYSTEM PICKER", onClick = onPickDeviceFiles)
                }
            }
            AttachTab.Host -> {
                ChuTextField(
                    value = hostQuery,
                    onValueChange = { hostQuery = it },
                    label = "",
                    placeholder = "search host path to insert @path…",
                    singleLine = true,
                    showLabel = false,
                    autoFocus = true,
                    verticalPadding = 8.dp,
                )
                when {
                    hostSearching -> ChuText("Searching…", style = type.labelSmall, color = colors.textMuted)
                    hostQuery.isBlank() -> ChuText(
                        "Type a filename or path fragment on the host.",
                        style = type.labelSmall,
                        color = colors.textMuted,
                    )
                    hostResults.isEmpty() -> ChuText(
                        "No matching host paths",
                        style = type.labelSmall,
                        color = colors.textMuted,
                    )
                    else -> LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(hostResults, key = { it }) { rel ->
                            ChuText(
                                "@$rel",
                                style = type.labelSmall,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.surfaceVariant, BoxShape)
                                    .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA), BoxShape)
                                    .noRippleClickable { onInsertHostPath(rel) }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachPhotoTile(
    uri: Uri,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val colors = ChuColors.current
    val type = ChuTypography.current
    var bitmap by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        bitmap = withContext(Dispatchers.IO) { loadLocalPhotoThumb(context, uri, 220) }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(BoxShape)
            .background(colors.surfaceVariant)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.accent else colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                shape = BoxShape,
            )
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            ChuText("…", style = type.labelSmall, color = colors.textMuted)
        }
        ChuText(
            if (selected) "✓" else "",
            style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = colors.background,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .background(
                    if (selected) colors.accent else colors.background.copy(alpha = 0.45f),
                    BoxShape,
                )
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun SmartPathFinderSheetContent(
    cwd: String,
    onResolve: suspend (String, String) -> List<String>,
    onInsertPath: (String) -> Unit,
    onOpenInFiles: (String) -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var lookedUp by remember { mutableStateOf(false) }
    var lookupJob by remember { mutableStateOf<Job?>(null) }

    fun runLookup() {
        val raw = input.trim()
        if (raw.isEmpty()) return
        lookupJob?.cancel()
        searching = true
        lookedUp = true
        lookupJob = scope.launch {
            try {
                candidates = onResolve(raw, cwd)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                candidates = emptyList()
            } finally {
                searching = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .heightIn(max = 420.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChuText(
                "PATH FINDER",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            KohiCompactAction(label = "FIND", onClick = ::runLookup)
        }
        ChuTextField(
            value = input,
            onValueChange = { input = it },
            label = "",
            placeholder = "src/Foo.kt:42 or filename…",
            singleLine = true,
            showLabel = false,
            autoFocus = true,
            verticalPadding = 8.dp,
        )
        when {
            searching -> ChuText("Resolving…", style = type.labelSmall, color = colors.textMuted)
            lookedUp && candidates.isEmpty() -> ChuText(
                "No matches on host",
                style = type.labelSmall,
                color = colors.textMuted,
            )
            candidates.isNotEmpty() -> LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(candidates, key = { it }) { resolved ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceVariant, BoxShape)
                            .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA), BoxShape)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ChuText(
                            resolved,
                            style = type.labelSmall,
                            color = colors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .noRippleClickable { onInsertPath(resolved) },
                        )
                        KohiCompactAction(label = "INSERT", onClick = { onInsertPath(resolved) })
                        KohiCompactAction(label = "FILES", onClick = { onOpenInFiles(resolved) })
                    }
                }
            }
        }
    }
}

private enum class MadeFilter(val label: String, val kind: MadeKind?) {
    All("ALL", null),
    Apps("APPS", MadeKind.APP),
    Pages("PAGES", MadeKind.PAGE),
    Media("MEDIA", MadeKind.MEDIA),
    Docs("DOCS", MadeKind.DOC),
    Links("LINKS", MadeKind.LINK),
}

@Composable
private fun MadeAssetsSheetContent(
    assets: List<MadeAsset>,
    onVerify: (suspend (List<MadeAsset>) -> Map<String, VerifyResult>)?,
    onCopy: (String) -> Unit,
    onOpen: (MadeAsset) -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf(MadeFilter.All) }
    val latestAssets by rememberUpdatedState(assets)
    var verifyMap by remember { mutableStateOf<Map<String, VerifyResult>>(emptyMap()) }
    var verifying by remember { mutableStateOf(false) }
    var verifyJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(assets) {
        val ids = assets.mapTo(HashSet()) { it.id }
        val pruned = verifyMap.filterKeys { it in ids }
        if (pruned.size != verifyMap.size) verifyMap = pruned
    }

    fun runVerify(targetAssets: List<MadeAsset> = latestAssets) {
        val fn = onVerify ?: return
        if (targetAssets.isEmpty()) return
        verifyJob?.cancel()
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            verifying = true
            try {
                val results = fn(targetAssets)
                val activeIds = latestAssets.mapTo(HashSet()) { it.id }
                verifyMap = (verifyMap + results).filterKeys { it in activeIds }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep prior results if verification fails transiently.
            } finally {
                if (verifyJob === job) {
                    verifying = false
                    verifyJob = null
                }
            }
        }
        verifyJob = job
        job.start()
    }

    LaunchedEffect(assets, onVerify) {
        if (onVerify != null && assets.isNotEmpty()) {
            runVerify(assets)
        } else {
            verifyJob?.cancel()
            verifyJob = null
            verifying = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            verifyJob?.cancel()
            verifyJob = null
        }
    }

    val filtered = remember(assets, filter) {
        val target = filter.kind
        if (target == null) assets else assets.filter { it.kind == target }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .heightIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChuText("▌", style = type.labelSmall, color = colors.accent)
            ChuText(
                "SESSION OUTPUTS (${assets.size})",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            if (onVerify != null) {
                KohiCompactAction(
                    label = if (verifying) "…" else "VERIFY",
                    onClick = { runVerify() },
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MadeFilter.entries.forEach { entry ->
                val count = if (entry.kind == null) assets.size else assets.count { it.kind == entry.kind }
                if (entry != MadeFilter.All && count == 0) return@forEach
                val selected = filter == entry
                ChuText(
                    "${entry.label} $count",
                    style = type.labelSmall.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                    color = if (selected) colors.accent else colors.textMuted,
                    modifier = Modifier
                        .background(
                            if (selected) colors.accent.copy(alpha = 0.14f) else colors.surfaceVariant,
                            BoxShape,
                        )
                        .border(
                            1.dp,
                            if (selected) colors.accent else colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                            BoxShape,
                        )
                        .noRippleClickable { filter = entry }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (filtered.isEmpty()) {
            ChuText("No matching items", style = type.labelSmall, color = colors.textMuted)
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.id }) { asset ->
                    val vr = verifyMap[asset.id]
                    val statusTag: Pair<String, androidx.compose.ui.graphics.Color>? = when {
                        vr?.listening == true -> "LIVE" to colors.success
                        vr?.listening == false -> "STOPPED" to colors.warning
                        vr?.exists == true -> "LIVE" to colors.success
                        vr?.exists == false -> "MISSING" to colors.error
                        else -> null
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceVariant, BoxShape)
                            .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA), BoxShape)
                            .noRippleClickable { onOpen(asset) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ChuText(
                                    asset.title.ifBlank { asset.pathOrUrl.substringAfterLast('/') },
                                    style = type.label.copy(fontWeight = FontWeight.Bold),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                statusTag?.let { (tag, tagColor) ->
                                    ChuText(
                                        tag,
                                        style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = tagColor,
                                        maxLines = 1,
                                    )
                                }
                            }
                            ChuText(
                                asset.subtitle.ifBlank { asset.pathOrUrl },
                                style = type.labelSmall,
                                color = colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        KohiCompactAction(label = "OPEN", onClick = { onOpen(asset) })
                        KohiCompactAction(label = "COPY", onClick = { onCopy(asset.pathOrUrl) })
                    }
                }
            }
        }
    }
}

private fun formatSwarmItemPreview(item: AcpTranscriptItem): String = when (item) {
    is AcpTranscriptItem.User -> "> ${item.text}"
    is AcpTranscriptItem.Assistant -> item.text
    is AcpTranscriptItem.Thought -> "… ${item.text}"
    is AcpTranscriptItem.ToolCall -> "${item.kind.ifBlank { "tool" }}: ${item.title.ifBlank { item.commandPreview }}"
    is AcpTranscriptItem.Plan -> "plan (${item.entries.size})"
    is AcpTranscriptItem.StopNote -> "${item.stopReason} ${item.message}".trim()
}

private fun subagentGroupOf(status: String): Int = when (status.trim().lowercase()) {
    "waiting", "paused", "blocked", "idle", "queued" -> 1
    "done", "completed", "finished", "failed", "error", "cancelled", "canceled", "killed", "stopped" -> 2
    else -> 0
}

@Composable
private fun SubagentSwarmSheetContent(
    subagents: List<AcpSubagent>,
    backgroundTasks: List<AcpBackgroundTask>,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val running = remember(subagents) { subagents.filter { subagentGroupOf(it.status) == 0 } }
    val waiting = remember(subagents) { subagents.filter { subagentGroupOf(it.status) == 1 } }
    val completed = remember(subagents) { subagents.filter { subagentGroupOf(it.status) == 2 } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .heightIn(max = 480.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ChuText("▌", style = type.labelSmall, color = colors.warning)
            ChuText(
                "SWARM (${subagents.size + backgroundTasks.size})",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
        }
        val groups = listOf(
            "RUNNING (${running.size})" to (running to colors.accent),
            "WAITING (${waiting.size})" to (waiting to colors.warning),
            "FINISHED (${completed.size})" to (completed to colors.textMuted),
        )
        groups.forEach { (header, pair) ->
            val (list, accentColor) = pair
            if (list.isEmpty()) return@forEach
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChuText(
                    header,
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = accentColor,
                )
                list.forEach { sa ->
                    val expanded = sa.id in expandedIds
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceVariant, BoxShape)
                            .border(1.dp, accentColor.copy(alpha = 0.4f), BoxShape)
                            .noRippleClickable {
                                expandedIds = if (expanded) expandedIds - sa.id else expandedIds + sa.id
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ChuText(
                                if (expanded) "▾" else "▸",
                                style = type.labelSmall,
                                color = accentColor,
                            )
                            ChuText(
                                sa.label.ifBlank { sa.id },
                                style = type.label.copy(fontWeight = FontWeight.Bold),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (sa.toolName.isNotBlank()) {
                                ChuText(
                                    sa.toolName,
                                    style = type.labelSmall,
                                    color = colors.textMuted,
                                    maxLines = 1,
                                )
                            }
                            ChuText(
                                sa.status.uppercase(),
                                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = accentColor,
                                maxLines = 1,
                            )
                        }
                        if (expanded) {
                            if (sa.prompt.isNotBlank()) {
                                ChuText(
                                    sa.prompt,
                                    style = type.labelSmall,
                                    color = colors.textSecondary,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            sa.items.takeLast(5).forEach { item ->
                                ChuText(
                                    formatSwarmItemPreview(item),
                                    style = type.labelSmall,
                                    color = colors.textMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (backgroundTasks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChuText(
                    "BACKGROUND TASKS (${backgroundTasks.size})",
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textSecondary,
                )
                backgroundTasks.forEach { task ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceVariant, BoxShape)
                            .border(1.dp, colors.border.copy(alpha = CHU_HAIRLINE_ALPHA), BoxShape)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ChuText(
                                task.label.ifBlank { task.id },
                                style = type.label,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            ChuText(
                                task.status.uppercase(),
                                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.textMuted,
                                maxLines = 1,
                            )
                        }
                        if (task.detail.isNotBlank()) {
                            ChuText(
                                task.detail,
                                style = type.labelSmall,
                                color = colors.textMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun queryRecentPhotos(context: Context, limit: Int): List<Uri> {
    val out = ArrayList<Uri>(limit)
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(MediaStore.Images.Media._ID)
    val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
    context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        while (cursor.moveToNext() && out.size < limit) {
            val id = cursor.getLong(idCol)
            out.add(ContentUris.withAppendedId(collection, id))
        }
    }
    return out
}

private fun loadLocalPhotoThumb(context: Context, uri: Uri, px: Int): ImageBitmap? {
    return runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            context.contentResolver.loadThumbnail(uri, Size(px, px), null).asImageBitmap()
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > px * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)?.asImageBitmap()
            }
        }
    }.getOrNull()
}

internal fun appendUploadedPaths(prompt: String, paths: List<String>): String {
    if (paths.isEmpty()) return prompt
    val joined = paths.joinToString(" ") { shellQuotePath(it) }
    return when {
        prompt.isBlank() -> joined
        prompt.endsWith('\n') -> prompt + joined
        else -> prompt.trimEnd() + " " + joined
    }
}
