package com.jossephus.chuchu.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import com.jossephus.chuchu.ui.components.KohiBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.ui.screens.AddServer.AddServerScreen
import com.jossephus.chuchu.ui.components.KohiNavShell
import com.jossephus.chuchu.ui.components.KohiTab
import com.jossephus.chuchu.ui.screens.AddServer.AddServerViewModel
import com.jossephus.chuchu.ui.screens.Dbtop.DbtopScreen
import com.jossephus.chuchu.ui.screens.Queue.ObserveQueueConnectivity
import com.jossephus.chuchu.ui.screens.Queue.QueueMode
import com.jossephus.chuchu.ui.screens.Queue.QueueScreen
import com.jossephus.chuchu.ui.screens.Queue.QueueViewModel
import com.jossephus.chuchu.ui.screens.ServerList.ServerListScreen
import com.jossephus.chuchu.ui.screens.ServerList.ServerListViewModel
import com.jossephus.chuchu.ui.screens.Settings.SettingsBackupViewModel
import com.jossephus.chuchu.ui.screens.Settings.SettingsScreen
import com.jossephus.chuchu.ui.screens.Terminal.TerminalScreen
import com.jossephus.chuchu.ui.screens.Terminal.TerminalViewModel
import com.jossephus.chuchu.ui.security.VerificationResult
import com.jossephus.chuchu.ui.security.requireUserVerification
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import com.jossephus.chuchu.ui.bubble.BubbleShell
import com.jossephus.chuchu.ui.bubble.bubbleWindowEligible
import com.jossephus.chuchu.ui.components.KohiCompactAction
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp

private val MAIN_TAB_ROUTES = setOf("servers", "dashboard", "queue")


/**
 * Queue mo tu accessory bar trong terminal. Route rieng voi tab QUEUE de
 * (1) back tu day ve dung terminal (modal semantics), (2) pill QUEUE khong
 * sang den nham, (3) popUpTo(servers) khi chuyen tab khong bao gio bi nham
 * lai la mot "tab visit" dang mang saved state cua queue.
 */
private fun sessionQueueRoute(pane: String?): String =
    if (pane != null) "session-queue?pane=${Uri.encode(pane)}" else "session-queue"

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun ApplicationNavController() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val lifecycleOwner = LocalLifecycleOwner.current

    // Các tab chính (Servers, Files, Dashboard, Queue) là ngang hàng:
    // Back từ gốc của bất kỳ tab nào đều thoát app trực tiếp, không nhảy vòng về Servers.
    val onExitApp: () -> Unit = {
        val activity = context.findActivity()
        if (activity != null) {
            if (!activity.moveTaskToBack(true)) {
                activity.finish()
            }
        }
    }
    var appUnlocked by rememberSaveable { mutableStateOf(false) }
    var unlockPromptRequested by rememberSaveable { mutableStateOf(false) }
    var appLockBlockedUntilToggle by rememberSaveable { mutableStateOf(false) }
    val settingsRepo = SettingsRepository.getInstance(application)
    val appLockEnabled by settingsRepo.appLockEnabled.collectAsStateWithLifecycle()
    // Tab mở khi khởi động (Setting → STARTUP): đọc MỘT lần lúc dựng graph — đổi
    // setting áp dụng từ lần mở app kế tiếp, không rebuild NavHost giữa phiên.
    val startTab = remember { settingsRepo.startTab.value }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { source, event ->
            val sessions = com.jossephus.chuchu.service.terminal.TerminalSessionRepository.getInstance(application)
            // Cổng vẽ của terminal: màn tắt / app xuống nền thì engine ngừng dựng
            // snapshot cho tab đang mở (audit 4/9 P1).
            if (event == Lifecycle.Event.ON_START) {
                sessions.setForeground(true)
                // Về app: UI đầy đủ đã hiện trạng thái agent — tắt vòng trực nền và
                // dọn alert (alert trùng với những gì user đang nhìn).
                //
                // Vào app: huỷ alert/bubble bằng notification chuẩn; SystemUI tự dỡ
                // cửa sổ bubble, app không quản task.
                com.jossephus.chuchu.service.agents.AgentWatch.stop(application)
                com.jossephus.chuchu.service.agents.AgentNotifier
                    .cancelAll(application, force = true)
            }
            if (event == Lifecycle.Event.ON_STOP) {
                sessions.setForeground(false)
                val isConfigChange =
                    (source as? android.app.Activity)?.isChangingConfigurations == true
                if (!isConfigChange) {
                    appUnlocked = false
                    unlockPromptRequested = false
                    appLockBlockedUntilToggle = false
                    // Xuống nền: trực /state hộ user (báo NEEDS YOU / XONG qua bubble).
                    com.jossephus.chuchu.service.agents.AgentWatch.start(application)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Hai effect nay phai nam TRUOC gate `return` ben duoi: tu aea514d (20/8) chung
    // nam SAU return nen khi khoa bat thi khong bao gio vao composition -> khong co
    // BiometricPrompt, man "dang khoa" trong tron, khoa vinh vien (audit 4/9 #1).
    LaunchedEffect(appLockEnabled) {
        if (!appLockEnabled) {
            appUnlocked = false
            unlockPromptRequested = false
            appLockBlockedUntilToggle = false
        }
    }
    LaunchedEffect(appLockEnabled, appUnlocked, unlockPromptRequested, appLockBlockedUntilToggle) {
        if (appLockEnabled && !appUnlocked && !unlockPromptRequested && !appLockBlockedUntilToggle) {
            unlockPromptRequested = true
            requireUserVerification(
                context = context,
                title = "Unlock Kohi",
                subtitle = "Authenticate to continue",
            ) { result ->
                appUnlocked = result == VerificationResult.Success
                if (result != VerificationResult.Success) {
                    // Chan tu dong hien lai (khong spam prompt), nhung nguoi dung
                    // van bam nut "Mo khoa" duoc. Truoc day co day khong co loi ra:
                    // huy mot lan la co khoa vinh vien... ma NavHost van ve, tuc la
                    // "khoa vinh vien" that ra = mo khoa vinh vien.
                    appLockBlockedUntilToggle = true
                }
                unlockPromptRequested = false
            }
        }
    }

    // Khoa app phai CHE noi dung. Truoc day NavHost ve vo dieu kien va khoa chi
    // la BiometricPrompt noi len tren: bam Cancel -> appLockBlockedUntilToggle =
    // true -> prompt khong bao gio hien lai -> huy prompt LA DUNG DUOC app day du
    // (danh sach server, terminal, export khoa SSH).
    if (appLockEnabled && !appUnlocked) {
        LockedGate(
            blocked = appLockBlockedUntilToggle,
            onRetry = { appLockBlockedUntilToggle = false },
        )
        return
    }

    // Telegram deep link consumer: when a /kohi-open?host=<name> link armed
    // the bus, look the profile up by name and jump straight to its terminal.
    // Nam SAU gate khoa app: truoc gate thi luc dang khoa NavHost chua setGraph,
    // navigate() nem "Navigation graph has not been set" (audit 4/9 #2). Bus giu
    // gia tri toi khi mo khoa nen link van duoc tieu thu sau do.
    val deepLinkHost by com.jossephus.chuchu.DeepLinkBus.pendingHostName.collectAsStateWithLifecycle()
    LaunchedEffect(deepLinkHost) {
        val wanted = deepLinkHost ?: return@LaunchedEffect
        val db = com.jossephus.chuchu.data.db.AppDatabase.getInstance(application)
        val list = com.jossephus.chuchu.data.repository.HostRepository(db.hostProfileDao())
            .observeAll()
            .firstOrNull()
        com.jossephus.chuchu.DeepLinkBus.pendingHostName.value = null
        if (list != null) {
            val match = list.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
                ?: list.firstOrNull { it.host.equals(wanted, ignoreCase = true) }
            if (match != null) {
                // singleTop: bam link hai lan khong chong hai entry terminal/{id}
                // = hai TerminalViewModel cho mot host.
                navController.navigate("terminal/${match.id}") { launchSingleTop = true }
            }
        }
    }

    val sharedQueueVm: QueueViewModel = viewModel(factory = QueueViewModel.factory(application))
    // Chat đang mở — tách riêng Boolean + distinctUntilChanged để shell không recompose
    // theo từng tin chat (trước đây đọc cả ChatUiState ở tham số hideRail).
    val chatOpen by remember(sharedQueueVm) {
        sharedQueueVm.chat.map { it.pane != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    LifecycleResumeEffect(Unit) {
        sharedQueueVm.setAppActive(true)
        onPauseOrDispose { sharedQueueVm.setAppActive(false) }
    }

    // ── Bubble shell (Android 17 app-bubbles / split-screen hẹp) ────────────────
    // Cửa sổ thấp là vào màn gọn CHAT+MONEY; ⤢ trong band thoát về UI đầy đủ và
    // nút ⤡ nổi ở góc quay lại. Luật cửa sổ nằm trong bubbleWindowEligible (unit test).
    val configuration = LocalConfiguration.current
    val bubbleWindow = bubbleWindowEligible(
        screenHeightDp = configuration.screenHeightDp,
        inMultiWindow = context.findActivity()?.isInMultiWindowMode == true,
    )
    var bubbleExpanded by rememberSaveable { mutableStateOf(false) }
    if (bubbleWindow && !bubbleExpanded) {
        // Bubble window: alert (bấm thông báo khi app đang ở dạng bubble/split hẹp)
        // mở thẳng chat trong chính shell này — NavHost chưa dựng nên không navigate.
        val alertPane by com.jossephus.chuchu.DeepLinkBus.pendingChatPane.collectAsStateWithLifecycle()
        LaunchedEffect(alertPane) {
            val pane = alertPane ?: return@LaunchedEffect
            com.jossephus.chuchu.DeepLinkBus.pendingChatPane.value = null
            sharedQueueVm.openChat(pane)
        }
        BubbleShell(
            queueVm = sharedQueueVm,
            onExpand = { bubbleExpanded = true },
        )
        return
    }

    // Agent alert (bubble NEEDS YOU / XONG) mở thẳng phiên chat của Queue. Như deep
    // link host: nam SAU gate khoa app + sau nhanh bubble (NavHost chua setGraph).
    val deepLinkChatPane by com.jossephus.chuchu.DeepLinkBus.pendingChatPane.collectAsStateWithLifecycle()
    LaunchedEffect(deepLinkChatPane) {
        val pane = deepLinkChatPane ?: return@LaunchedEffect
        com.jossephus.chuchu.DeepLinkBus.pendingChatPane.value = null
        navController.navigate(sessionQueueRoute(pane)) { launchSingleTop = true }
    }

    val sessionRepository = remember(application) {
        com.jossephus.chuchu.service.terminal.TerminalSessionRepository.getInstance(application)
    }
    val tabToShow by sessionRepository.tabToShow.collectAsStateWithLifecycle()
    LaunchedEffect(tabToShow) {
        val tab = tabToShow ?: return@LaunchedEffect
        sessionRepository.tabShown()
        val hostId = tab.spec.hostId
        val current = navController.currentBackStackEntry
        val showing =
            if (hostId == null) {
                current?.destination?.route == "terminal/local"
            } else {
                current?.destination?.route?.startsWith("terminal/{id}") == true && current.arguments?.getLong("id") == hostId
            }
        if (!showing) {
            navController.navigate(if (hostId == null) "terminal/local" else "terminal/$hostId") {
                popUpTo("servers")
            }
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    // route pattern cua queue la "queue?pane={pane}" — cat phan query de khop tab.
    val currentRoute = backStackEntry?.destination?.route?.substringBefore('?')

    val quickFadeIn = fadeIn(animationSpec = tween(100))
    val quickFadeOut = fadeOut(animationSpec = tween(80))

    val tabEnterTransition = fadeIn(
        animationSpec = tween(220, delayMillis = 40, easing = LinearOutSlowInEasing),
    ) + scaleIn(
        initialScale = 0.96f,
        animationSpec = tween(220, delayMillis = 40, easing = LinearOutSlowInEasing),
    )
    val tabExitTransition = fadeOut(
        animationSpec = tween(150, easing = FastOutLinearInEasing),
    ) + scaleOut(
        targetScale = 0.96f,
        animationSpec = tween(150, easing = FastOutLinearInEasing),
    )

    Box(modifier = Modifier.fillMaxSize()) {
    KohiNavShell(
        selectedRoute = currentRoute,
        // Vào thread chat trên máy gập (28/9): ẩn rail trái cho chat tràn màn.
        // Chỉ nghe pane!=null + distinctUntilChanged (cand-2 pattern) — không đọc cả
        // ChatUiState để app-shell khỏi recompose theo từng tin chat.
        hideRail = currentRoute == "queue" && chatOpen,
        onSelect = { tab ->
            // Tab luon la root doc lap (Material bottom-nav contract): khong bao
            // gio hijack ve terminal. Vao lai phien dang chay bang cach bam
            // host co cham "connected" tren host list (banner resume rieng da
            // bo 26/8 theo yeu cau user) — flag "activeTerminalRoute" da bo vi
            // chi con 3/5 duong exit clear no, phan con de lai bien no thanh
            // zombie dan vao terminal.
            if (tab == KohiTab.QUEUE) sharedQueueVm.homeRequests.request()
            navController.navigate(tab.route) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        },
    ) {
        val startDestination = when (startTab) {
            KohiTab.HOSTS -> "servers"
            KohiTab.DASHBOARD -> "dashboard"
            KohiTab.QUEUE -> "queue?pane={pane}&mode={mode}"
        }
        NavHost(
            navController = navController,
            startDestination = startDestination,
            enterTransition = {
                val targetBase = targetState.destination.route?.substringBefore('?')
                val initialBase = initialState.destination.route?.substringBefore('?')
                if (targetBase in MAIN_TAB_ROUTES && initialBase in MAIN_TAB_ROUTES) {
                    tabEnterTransition
                } else {
                    quickFadeIn
                }
            },
            exitTransition = {
                val targetBase = targetState.destination.route?.substringBefore('?')
                val initialBase = initialState.destination.route?.substringBefore('?')
                if (targetBase in MAIN_TAB_ROUTES && initialBase in MAIN_TAB_ROUTES) {
                    tabExitTransition
                } else {
                    quickFadeOut
                }
            },
            popEnterTransition = {
                val targetBase = targetState.destination.route?.substringBefore('?')
                val initialBase = initialState.destination.route?.substringBefore('?')
                if (targetBase in MAIN_TAB_ROUTES && initialBase in MAIN_TAB_ROUTES) {
                    tabEnterTransition
                } else {
                    quickFadeIn
                }
            },
            popExitTransition = {
                val targetBase = targetState.destination.route?.substringBefore('?')
                val initialBase = initialState.destination.route?.substringBefore('?')
                if (targetBase in MAIN_TAB_ROUTES && initialBase in MAIN_TAB_ROUTES) {
                    tabExitTransition
                } else {
                    quickFadeOut
                }
            },
        ) {
        composable("servers") {
            KohiBackHandler(onBack = onExitApp)
            val vm: ServerListViewModel = viewModel(factory = ServerListViewModel.factory(application))
            val settingsRepo = SettingsRepository.getInstance(application)
            val requireAuthOnConnect by settingsRepo.requireAuthOnConnect.collectAsStateWithLifecycle()
            val localShellEnabled by settingsRepo.localShellEnabled.collectAsStateWithLifecycle()
            val hosts by vm.hosts.collectAsStateWithLifecycle()
            val searchQuery by vm.search.collectAsStateWithLifecycle()
            ServerListScreen(
                hosts = hosts,
                searchQuery = searchQuery,
                onSearchChange = vm::updateSearchQuery,
                onAddServer = { navController.navigate("servers/add") },
                localShellEnabled = localShellEnabled,
                onOpenLocalShell = localShell@{
                    if (!localShellEnabled) return@localShell
                    if (!requireAuthOnConnect) {
                        navController.navigate("terminal/local")
                    } else {
                        requireUserVerification(
                            context = context,
                            title = "Verify to open local shell",
                            subtitle = "Authenticate to open this device shell",
                        ) { result ->
                            if (result == VerificationResult.Success) {
                                navController.navigate("terminal/local")
                            }
                        }
                    }
                },
                onEditServer = { id -> navController.navigate("servers/edit/$id") },
                onConnectServer = { id ->
                    val host = hosts.firstOrNull { it.id == id }
                    val hostRequiresAuth = host?.requireAuthOnConnect == true
                    val mustVerify = requireAuthOnConnect || hostRequiresAuth
                    if (!mustVerify) {
                        navController.navigate("terminal/$id")
                    } else {
                        requireUserVerification(
                            context = context,
                            title = "Verify to connect",
                            subtitle = "Authenticate to open this server session",
                        ) { result ->
                            if (result == VerificationResult.Success) {
                                navController.navigate("terminal/$id")
                            }
                        }
                    }
                },
                onDeleteServer = vm::deleteServer,
                onOpenSettings = { navController.navigate("settings") },
            )
        }
        composable("dashboard") {
            DbtopScreen(
                onClose = onExitApp,
            )
        }
        composable(
            route = "queue?pane={pane}&mode={mode}",
            arguments = listOf(
                navArgument("pane") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                // mode=files: mở thẳng trang FILES (file portal, gộp vào Queue 23/9)
                navArgument("mode") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            QueueDestination(
                sharedQueueVm = sharedQueueVm,
                initialPane = backStackEntry.arguments?.getString("pane"),
                initialMode = if (backStackEntry.arguments?.getString("mode") == "files") QueueMode.Files else null,
                // Sự kiện một lần, VM giữ — remount/xoay màn không phát lại (bài học tick 3/10).
                homeRequests = sharedQueueVm.homeRequests.events,
                onBack = onExitApp,
            )
        }

        // Cung UI voi tab QUEUE nhung NGOAI he tab: mo tu accessory bar trong
        // terminal, an bottom bar (fullscreen modal), back ve dung terminal.
        composable(
            route = "session-queue?pane={pane}",
            arguments = listOf(navArgument("pane") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            }),
        ) { backStackEntry ->
            QueueDestination(
                sharedQueueVm = sharedQueueVm,
                initialPane = backStackEntry.arguments?.getString("pane"),
                onBack = { navController.popBackStack() },
            )
        }

        composable("session-files") {
            val settingsRepo = SettingsRepository.getInstance(application)
            val portalUrl by settingsRepo.webPortalUrl.collectAsStateWithLifecycle()
            val hostLinkHostId by settingsRepo.hostLinkHostId.collectAsStateWithLifecycle()
            val hostLinkState by sharedQueueVm.hostLinkState.collectAsStateWithLifecycle()
            val hostCacheKey = "${hostLinkHostId}:${(hostLinkState as? com.jossephus.chuchu.service.hostwire.HostLinkState.Connected)?.hostLabel.orEmpty()}"
            com.jossephus.chuchu.ui.screens.Web.WebPortalScreen(
                url = portalUrl,
                onClose = { navController.popBackStack() },
                embedded = false,
                onSearch = sharedQueueVm::searchFiles,
                hostList = sharedQueueVm::listHostFiles,
                hostSearch = sharedQueueVm::searchHostFiles,
                hostRead = sharedQueueVm::readHostFile,
                hostThumb = sharedQueueVm::fetchHostThumb,
                hostWatchFile = sharedQueueVm::watchHostFile,
                hostCacheKey = hostCacheKey,
            )
        }

        composable("settings") {
            val settingsRepo = SettingsRepository.getInstance(application)
            val backupViewModel: SettingsBackupViewModel = viewModel(
                factory = SettingsBackupViewModel.factory(application),
            )
            val themeName by settingsRepo.themeName.collectAsStateWithLifecycle()
            val fontName by settingsRepo.fontName.collectAsStateWithLifecycle()
            val appLockEnabled by settingsRepo.appLockEnabled.collectAsStateWithLifecycle()
            val requireAuthOnConnect by settingsRepo.requireAuthOnConnect.collectAsStateWithLifecycle()
            val accessoryLayoutIds by settingsRepo.accessoryLayoutIds.collectAsStateWithLifecycle()
            val accessoryBarSingleRow by settingsRepo.accessoryBarSingleRow.collectAsStateWithLifecycle()
            val accessoryBarOnlyWithKeyboard by settingsRepo.accessoryBarOnlyWithKeyboard.collectAsStateWithLifecycle()
            val customKeyGroups by settingsRepo.terminalCustomKeyGroups.collectAsStateWithLifecycle()
            val showCustomActionsFab by settingsRepo.showCustomActionsFab.collectAsStateWithLifecycle()
            val builtinShortcuts by settingsRepo.builtinShortcuts.collectAsStateWithLifecycle()
            val tabMode by settingsRepo.terminalTabMode.collectAsStateWithLifecycle()
            val localShellEnabled by settingsRepo.localShellEnabled.collectAsStateWithLifecycle()
            val keepScreenAwake by settingsRepo.keepScreenAwake.collectAsStateWithLifecycle()
            val hideStatusBar by settingsRepo.hideStatusBar.collectAsStateWithLifecycle()
            val hideScreenContents by settingsRepo.hideScreenContents.collectAsStateWithLifecycle()
            val remoteClipboardWriteEnabled by settingsRepo.remoteClipboardWriteEnabled.collectAsStateWithLifecycle()
            val agentAlertsEnabled by settingsRepo.agentAlertsEnabled.collectAsStateWithLifecycle()
            val bubbleWindowEnabled by settingsRepo.bubbleWindowEnabled.collectAsStateWithLifecycle()
            val themeMode by settingsRepo.themeMode.collectAsStateWithLifecycle()
            val terminalFontSize by settingsRepo.terminalFontSize.collectAsStateWithLifecycle()
            val lightThemeName by settingsRepo.lightThemeName.collectAsStateWithLifecycle()
            val startTabPref by settingsRepo.startTab.collectAsStateWithLifecycle()
            val hostLinkEnabled by settingsRepo.hostLinkEnabled.collectAsStateWithLifecycle()
            val hostLinkHostId by settingsRepo.hostLinkHostId.collectAsStateWithLifecycle()
            val hostLinkState by sharedQueueVm.hostLinkState.collectAsStateWithLifecycle()
            val availableHosts by sharedQueueVm.availableHosts.collectAsStateWithLifecycle()
            val webPortalUrl by settingsRepo.webPortalUrl.collectAsStateWithLifecycle()
            SettingsScreen(
                currentTheme = themeName,
                currentFont = fontName,
                appLockEnabled = appLockEnabled,
                requireAuthOnConnect = requireAuthOnConnect,
                localShellEnabled = localShellEnabled,
                keepScreenAwake = keepScreenAwake,
                hideStatusBar = hideStatusBar,
                hideScreenContents = hideScreenContents,
                remoteClipboardWriteEnabled = remoteClipboardWriteEnabled,
                currentAccessoryLayoutIds = accessoryLayoutIds,
                accessoryBarSingleRow = accessoryBarSingleRow,
                accessoryBarOnlyWithKeyboard = accessoryBarOnlyWithKeyboard,
                currentTerminalCustomKeyGroups = customKeyGroups,
                showCustomActionsFab = showCustomActionsFab,
                onShowCustomActionsFabChanged = settingsRepo::setShowCustomActionsFab,
                builtinShortcuts = builtinShortcuts,
                onBuiltinShortcutsChanged = settingsRepo::setBuiltinShortcuts,
                currentTabMode = tabMode,
                onTabModeChanged = settingsRepo::setTerminalTabMode,
                startTab = startTabPref,
                onStartTabChanged = settingsRepo::setStartTab,
                themeMode = themeMode,
                lightThemeName = lightThemeName,
                onThemeSelected = settingsRepo::setTheme,
                onThemeModeChanged = settingsRepo::setThemeMode,
                onLightThemeSelected = settingsRepo::setLightTheme,
                onFontSelected = settingsRepo::setFont,
                onAppLockEnabledChanged = settingsRepo::setAppLockEnabled,
                onRequireAuthOnConnectChanged = settingsRepo::setRequireAuthOnConnect,
                onLocalShellEnabledChanged = settingsRepo::setLocalShellEnabled,
                onKeepScreenAwakeChanged = settingsRepo::setKeepScreenAwake,
                onHideStatusBarChanged = settingsRepo::setHideStatusBar,
                onHideScreenContentsChanged = settingsRepo::setHideScreenContents,
                onRemoteClipboardWriteEnabledChanged = settingsRepo::setRemoteClipboardWriteEnabled,
                agentAlertsEnabled = agentAlertsEnabled,
                bubbleWindowEnabled = bubbleWindowEnabled,
                onBubbleWindowEnabledChanged = settingsRepo::setBubbleWindowEnabled,
                onAgentAlertsEnabledChanged = { enabled ->
                    settingsRepo.setAgentAlertsEnabled(enabled)
                    if (!enabled) {
                        // Tắt switch ngay lúc đang mở Settings (service không chạy vì app
                        // đang hiện) — dọn alert treo cho khớp hành vi "app cũ".
                        com.jossephus.chuchu.service.agents.AgentWatch.stop(application)
                        com.jossephus.chuchu.service.agents.AgentNotifier.cancelAll(application)
                    }
                },
                onAccessoryLayoutChanged = settingsRepo::setAccessoryLayoutIds,
                onAccessoryBarSingleRowChanged = settingsRepo::setAccessoryBarSingleRow,
                onAccessoryBarOnlyWithKeyboardChanged = settingsRepo::setAccessoryBarOnlyWithKeyboard,
                currentTerminalFontSize = terminalFontSize,
                onTerminalFontSizeChanged = settingsRepo::setTerminalFontSize,
                onTerminalCustomActionsChanged = settingsRepo::setTerminalCustomKeyGroups,
                hostLinkEnabled = hostLinkEnabled,
                onHostLinkEnabledChanged = settingsRepo::setHostLinkEnabled,
                hostLinkHostId = hostLinkHostId,
                onHostLinkHostIdChanged = sharedQueueVm::setHostLinkHost,
                hostLinkState = hostLinkState,
                availableHosts = availableHosts,
                onReconnectHostLink = sharedQueueVm::reconnectHostLink,
                webPortalUrl = webPortalUrl,
                onWebPortalUrlChanged = settingsRepo::setWebPortalUrl,
                backupViewModel = backupViewModel,
                onBack = {
                    val currentRoute = navController.currentBackStackEntry?.destination?.route
                    if (currentRoute == "settings") {
                        navController.popBackStack()
                    }
                },
            )
        }
        composable("servers/add") {
            val vm: AddServerViewModel = viewModel(factory = AddServerViewModel.factory(application, null))
            AddServerScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = "servers/edit/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("id")
            val vm: AddServerViewModel = viewModel(factory = AddServerViewModel.factory(application, id))
            AddServerScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
            )
        }
        composable("terminal/local") {
            val settingsRepo = SettingsRepository.getInstance(application)
            val localShellEnabled by settingsRepo.localShellEnabled.collectAsStateWithLifecycle()
            if (localShellEnabled) {
                val vm: TerminalViewModel = viewModel(factory = TerminalViewModel.factory(application))
                TerminalScreen(
                    vm = vm,
                    hostId = null,
                    openLocalShell = true,
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenWeb = { navController.navigate("session-files") { launchSingleTop = true } },
                    onOpenQueue = { pane ->
                        navController.navigate(sessionQueueRoute(pane))
                    },
                    onBack = {
                        navController.popBackStack()
                    },
                )
            } else {
                LaunchedEffect(Unit) {
                    val popped = navController.popBackStack("servers", inclusive = false)
                    if (!popped) {
                        navController.navigate("servers") { launchSingleTop = true }
                    }
                }
            }
        }
        composable(
            route = "terminal/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("id")
            val vm: TerminalViewModel = viewModel(factory = TerminalViewModel.factory(application))
            TerminalScreen(
                vm = vm,
                hostId = id,
                onOpenSettings = { navController.navigate("settings") },
                onOpenWeb = { navController.navigate("session-files") { launchSingleTop = true } },
                onOpenQueue = { pane ->
                    navController.navigate(sessionQueueRoute(pane))
                },
                onBack = {
                    navController.popBackStack()
                },
            )
        }

        }
    }
        // Đang ở cửa sổ bubble mà đã ⤢ sang UI đầy đủ: lối quay về màn gọn.
        if (bubbleWindow) {
            KohiCompactAction(
                label = "⤡ kohi",
                onClick = { bubbleExpanded = false },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(6.dp),
            )
        }
    }

}

/**
 * Noi dung Queue dung chung cho ca tab QUEUE ("queue?pane=...") va modal
 * session-queue mo tu terminal. Chi khac nhau o route — dieu huong do caller
 * truyen vao qua onBack. VM truyen tu ngoai de giu nguyen mot instance duy
 * nhat theo Activity (polling + ambient summary dung chung toan app).
 */
@Composable
private fun QueueDestination(
    sharedQueueVm: QueueViewModel,
    initialPane: String?,
    onBack: () -> Unit,
    initialMode: QueueMode? = null,
    /** Kênh "về HỘI THOẠI" khi bấm tab QUEUE (3/10 user) — session-queue truyền null. */
    homeRequests: Flow<Unit>? = null,
) {
    val ui by sharedQueueVm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // FILES trong Queue (23/9): file portal dufs, URL từ Settings như tab Files cũ.
    val settingsRepo = SettingsRepository.getInstance(context.applicationContext as Application)
    val portalUrl by settingsRepo.webPortalUrl.collectAsStateWithLifecycle()
    val hostLinkHostId by settingsRepo.hostLinkHostId.collectAsStateWithLifecycle()
    val hostLinkState by sharedQueueVm.hostLinkState.collectAsStateWithLifecycle()
    val hostCacheKey = "${hostLinkHostId}:${(hostLinkState as? com.jossephus.chuchu.service.hostwire.HostLinkState.Connected)?.hostLabel.orEmpty()}"
    val qUrl by sharedQueueVm.queueUrl.collectAsStateWithLifecycle()
    val qToken by sharedQueueVm.queueToken.collectAsStateWithLifecycle()
    val chat by sharedQueueVm.chat.collectAsStateWithLifecycle()
    val chatPendingByPane by sharedQueueVm.pending.collectAsStateWithLifecycle()
    val queuedMessagesByPane by sharedQueueVm.queuedMessages.collectAsStateWithLifecycle()
    val portProbeResults by sharedQueueVm.portProbeResults.collectAsStateWithLifecycle()
    // Reconnect khôn: nghe mạng ở tầng UI rồi đẩy vào VM. Dùng chung với bubble.
    ObserveQueueConnectivity(sharedQueueVm)
    LifecycleResumeEffect(sharedQueueVm) {
        sharedQueueVm.setQueueVisible(true)
        onPauseOrDispose { sharedQueueVm.setQueueVisible(false) }
    }
    QueueScreen(
        ui = ui,
        initialPane = initialPane,
        onRefresh = sharedQueueVm::refreshNow,
        onShowFeedback = sharedQueueVm::showFeedback,
        onConsumeFeedback = sharedQueueVm::consumeFeedback,
        currentUrl = qUrl,
        currentToken = qToken,
        onSaveConfig = sharedQueueVm::saveConfig,
        machine = sharedQueueVm.machine.collectAsStateWithLifecycle().value,
        stripCells = sharedQueueVm.stripCells.collectAsStateWithLifecycle().value,
        onToggleStripCell = sharedQueueVm::toggleStripCell,
        onMachineVisible = sharedQueueVm::setMachinePolling,
        onUsageVisible = sharedQueueVm::setQuotaWanted,
        onRefreshUsage = sharedQueueVm::requestQuotaRefresh,
        onSwitchAgyAccount = sharedQueueVm::switchAgyAccount,
        chat = chat,
        chatSeen = sharedQueueVm.chatSeen.collectAsStateWithLifecycle().value,
        onOpenChat = sharedQueueVm::openChat,
        onCloseChat = sharedQueueVm::closeChat,
        onLoadOlderChat = sharedQueueVm::loadOlderChat,
        onRefreshChat = sharedQueueVm::refreshChatNow,
        onSendChat = sharedQueueVm::sendChat,
        chatPending = chat.pane?.let { chatPendingByPane[it] }.orEmpty(),
        onRetryPending = { id -> sharedQueueVm.chat.value.pane?.let { sharedQueueVm.retryPending(it, id) } },
        onDismissPending = { id -> sharedQueueVm.chat.value.pane?.let { sharedQueueVm.dismissPending(it, id) } },
        chatDiff = sharedQueueVm.diff.collectAsStateWithLifecycle().value,
        onLoadFileDiff = sharedQueueVm::loadFileDiff,
        onAnswerBlocked = sharedQueueVm::answerBlocked,
        onSubmitBlocked = sharedQueueVm::answerBlockedMulti,
        // FILES + NEW SESSION (23/9, thay TIMELINE)
        portalUrl = portalUrl,
        // Ô search FILES (25/9): debounce ở UI, VM chỉ lo gọi qsrv + hồi phục auth.
        onSearchFiles = sharedQueueVm::searchFiles,
        initialMode = initialMode,
        homeRequests = homeRequests,
        launchDirs = sharedQueueVm.launchDirs.collectAsStateWithLifecycle().value,
        launchSessions = sharedQueueVm.launchSessions.collectAsStateWithLifecycle().value,
        launchModels = sharedQueueVm.launchModels.collectAsStateWithLifecycle().value,
        onLaunchOpen = sharedQueueVm::loadLaunchDirs,
        onLoadLaunchModels = sharedQueueVm::loadLaunchModels,
        onLoadSessions = sharedQueueVm::loadLaunchSessions,
        onLaunch = sharedQueueVm::launch,
        chatModels = sharedQueueVm.chatModels.collectAsStateWithLifecycle().value,
        onLoadChatModels = sharedQueueVm::loadChatModels,
        onSwitchModel = sharedQueueVm::switchChatModel,
        onUploadToInbox = sharedQueueVm::uploadToInbox,
        chatFontSizeSp = sharedQueueVm.terminalFontSize.collectAsStateWithLifecycle().value,
        onCancelAcpTurn = sharedQueueVm::cancelActiveAcpTurn,
        onKillAcpSession = sharedQueueVm::killAcpSession,
        activeElicitation = sharedQueueVm.activeElicitation.collectAsStateWithLifecycle().value,
        onSubmitElicitation = sharedQueueVm::submitElicitation,
        onElicitationAction = sharedQueueVm::respondElicitationAction,
        acpRoutes = sharedQueueVm.acpRoutes.collectAsStateWithLifecycle().value,
        hostLinkState = hostLinkState,
        onReconnectHostLink = sharedQueueVm::reconnectHostLink,
        hostPorts = sharedQueueVm.hostPorts.collectAsStateWithLifecycle().value,
        portsLoading = sharedQueueVm.portsLoading.collectAsStateWithLifecycle().value,
        onRefreshPorts = sharedQueueVm::refreshHostPorts,
        onPortsSheetOpenChange = sharedQueueVm::setPortsSheetOpen,
        portProbeResults = portProbeResults,
        onProbePort = sharedQueueVm::probeHostPort,
        onStartAcpSession = sharedQueueVm::startAcpSession,
        onLoadAcpHistory = sharedQueueVm::loadAcpHistory,
        onResumeAcpSession = sharedQueueVm::resumeAcpSession,
        onHostListFiles = sharedQueueVm::listHostFiles,
        onHostSearchFiles = sharedQueueVm::searchHostFiles,
        onHostReadFile = sharedQueueVm::readHostFile,
        onFetchHostThumb = sharedQueueVm::fetchHostThumb,
        onWatchHostFile = sharedQueueVm::watchHostFile,
        onVerifyMadeAssets = sharedQueueVm::verifyMadeAssets,
        queuedMessages = queuedMessagesByPane,
        onEnqueueMessage = sharedQueueVm::enqueueMessage,
        onRemoveQueuedMessage = sharedQueueVm::removeQueuedMessage,
        hostCacheKey = hostCacheKey,
        onBack = onBack,
    )
}

@Composable
private fun LockedGate(blocked: Boolean, onRetry: () -> Unit) {
    val colors = com.jossephus.chuchu.ui.theme.ChuColors.current
    androidx.compose.foundation.layout.Box(
        modifier = androidx.compose.ui.Modifier
            .fillMaxSize()
            .background(colors.background),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Column(
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            com.jossephus.chuchu.ui.components.ChuText("kohi is locked")
            if (blocked) {
                androidx.compose.foundation.layout.Spacer(
                    androidx.compose.ui.Modifier.height(12.dp),
                )
                com.jossephus.chuchu.ui.components.ChuButton(
                    onClick = onRetry,
                    variant = com.jossephus.chuchu.ui.components.ChuButtonVariant.Filled,
                    bracketed = true,
                ) {
                    com.jossephus.chuchu.ui.components.ChuText(
                        "unlock",
                        color = colors.onAccentFill,
                    )
                }
            }
        }
    }
}
