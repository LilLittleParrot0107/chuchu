package com.jossephus.chuchu.ui.bubble

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.jossephus.chuchu.MainActivity
import com.jossephus.chuchu.data.repository.SettingsRepository
import com.jossephus.chuchu.service.agents.AgentNotifier
import com.jossephus.chuchu.service.agents.BubbleDiag
import com.jossephus.chuchu.service.agents.BubblePresence
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.screens.Queue.QueueViewModel
import com.jossephus.chuchu.ui.security.VerificationResult
import com.jossephus.chuchu.ui.security.requireUserVerification
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTheme
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.GhosttyThemeRegistry
import com.jossephus.chuchu.ui.theme.resolveActiveThemeName
import kotlinx.coroutines.launch

/** Vì sao cửa sổ bubble đang nằm ở màn khoá. */
private enum class UnlockProblem {
    /** User huỷ prompt, hoặc xác thực sai — bấm lại được. */
    Failed,

    /** Máy không có credential nào dùng được (chưa đặt khoá màn hình) — bấm lại vô ích. */
    Unavailable,
}

/**
 * Cửa sổ bubble gắn thông báo (BubbleMetadata → activity này): chỉ dựng
 * [BubbleShell] với QueueViewModel riêng, KHÔNG mở cả app-shell (NavHost, khóa
 * app, tab…) — bubble là chat + money, còn mọi thứ khác nằm ở MainActivity.
 *
 * Đây là activity bubble TIÊU CHUẨN: SystemUI sở hữu task/instance, app không
 * tự quản task, không tự đóng instance trùng. Manifest chỉ khai `allowEmbedded`
 * + `resizeableActivity`; mọi điều phối window do Android lo.
 */
class AgentBubbleActivity : FragmentActivity() {

    private companion object {
        const val TAG = "KohiBubble"
    }

    private var pane: String? = null
    private var queueVm: QueueViewModel? = null

    /** Hết khoá chưa. Đọc trong composition nên đổi là UI đổi ngay. */
    private var unlocked by mutableStateOf(true)

    /** Trục trặc của lần xác thực gần nhất — quyết định màn khoá hiện gì. */
    private var unlockProblem by mutableStateOf<UnlockProblem?>(null)

    /** Đã xin xác thực lần nào chưa (chỉ tự hỏi MỘT lần mỗi cửa sổ; sau đó là nút bấm). */
    private var unlockAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Compose IME insets đáng tin từ API 30; Android 10 (minSdk 24) với
        // adjustNothing sẽ để bàn phím che composer. Fallback resize cho máy cũ.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0x00000000),
            navigationBarStyle = SystemBarStyle.dark(0x00000000),
        )
        // Cùng privacy flag với MainActivity: bubble từng là lỗ hổng screenshot
        // khi user bật "hide screen contents".
        lifecycleScope.launch {
            SettingsRepository.getInstance(this@AgentBubbleActivity).hideScreenContents.collect { hide ->
                if (hide) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
        // Khoá app bị TẮT trong lúc bubble đang mở: mở luôn. Đừng để user kẹt ở màn khoá
        // của một tính năng vừa bị tắt (19/10 — rà soát bubble). Bật khoá thì không tự
        // khoá lại cửa sổ đang mở (user đang gõ dở); lần mở bubble sau đã phải xác thực.
        lifecycleScope.launch {
            SettingsRepository.getInstance(this@AgentBubbleActivity).appLockEnabled.collect { enabled ->
                if (!enabled) {
                    unlocked = true
                    unlockProblem = null
                }
            }
        }

        val resolvedPane = intent?.getStringExtra(AgentNotifier.EXTRA_PANE)?.trim()?.ifEmpty { null }
        pane = resolvedPane
        // Đăng ký TRƯỚC khi dựng UI: từ giây phút này notification là neo, mọi
        // nhịp poll (Blocked→Working sau khi user trả lời…) phải giữ nó lại.
        resolvedPane?.let { BubblePresence.opened(it) }
        Log.d(TAG, "onCreate pane=$resolvedPane")
        // taskId/isTaskRoot: SystemUI quyết định task; log để phân biệt lỗi ROM.
        BubbleDiag.report(
            this,
            "bubble-create",
            resolvedPane,
            "task=$taskId root=$isTaskRoot multi=$isInMultiWindowMode",
        )

        val appLock = SettingsRepository.getInstance(this).appLockEnabled.value
        unlocked = !appLock

        // 19/10: LUÔN dựng UI trước, kể cả khi đang khoá. Bản cũ xin xác thực ngay
        // trong onCreate rồi finish() khi thất bại — cửa sổ bubble mở ra rồi tắt
        // trong cùng một nhịp, user chỉ thấy "bấm vào không ra gì".
        showBubble()
        // Prompt xác thực KHÔNG gọi ở đây: BiometricPrompt chỉ hiện khi activity đã
        // resumed, gọi trong onCreate là có máy không bao giờ thấy prompt. [onResume] lo.
    }

    override fun onResume() {
        super.onResume()
        val decor = window?.decorView
        // isLaunchedFromBubble separates "SystemUI embedded the TaskView" from
        // "the activity was launched as a normal full-screen task".
        val fromBubble = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isLaunchedFromBubble
        } else {
            false
        }
        BubbleDiag.report(
            this,
            "bubble-resume",
            pane,
            "w=${decor?.width ?: -1} h=${decor?.height ?: -1} multi=$isInMultiWindowMode" +
                " fromBubble=$fromBubble root=$isTaskRoot task=$taskId",
        )
        if (!unlockAsked && !unlocked) {
            unlockAsked = true
            requestUnlock()
        }
    }

    override fun onStart() {
        super.onStart()
        pane?.let { BubblePresence.shown(it) }
    }

    override fun onStop() {
        pane?.let { BubblePresence.hidden(it) }
        super.onStop()
    }

    /**
     * Activity bubble là single conversation instance do SystemUI quản; nếu hệ thống
     * route một pane khác vào đây thì cập nhật lại presence + chat, không tự đóng task.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val next = intent.getStringExtra(AgentNotifier.EXTRA_PANE)?.trim()?.ifEmpty { null } ?: return
        val previous = pane
        if (next == previous) return
        pane = next
        BubblePresence.opened(next)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            BubblePresence.shown(next)
        }
        queueVm?.openChat(next)
        if (previous != null && !isChangingConfigurations) {
            BubblePresence.closed(previous)
            AgentNotifier.onBubbleClosed(applicationContext, previous)
        }
    }

    override fun onDestroy() {
        val closing = pane
        pane = null
        Log.d(TAG, "onDestroy pane=$closing config=$isChangingConfigurations")
        BubbleDiag.report(this, "bubble-destroy", closing, "config=$isChangingConfigurations")
        // Config change: activity mới dựng lại ngay; presence được giữ để notification
        // neo không bị xoá trong khe chuyển.
        if (closing != null && !isChangingConfigurations) {
            BubblePresence.closed(closing)
            AgentNotifier.onBubbleClosed(applicationContext, closing)
        }
        super.onDestroy()
    }

    /**
     * Xin xác thực cho app lock. Thất bại (kể cả [VerificationResult.Unavailable]
     * — máy chưa cài vân tay/mặt, hoặc khoá màn hình vừa bị gỡ) thì GIỮ cửa sổ lại
     * và mời thử lại, tuyệt đối không `finish()`: bubble là surface duy nhất user
     * vừa bấm vào, tự đóng nó là "không có gì xảy ra".
     */
    private fun requestUnlock() {
        requireUserVerification(
            context = this,
            title = "Unlock kohi",
            subtitle = "Authenticate to open this conversation",
        ) { result ->
            if (isFinishing || isDestroyed) return@requireUserVerification
            when (result) {
                VerificationResult.Success -> {
                    unlocked = true
                    unlockProblem = null
                }
                VerificationResult.Failed -> unlockProblem = UnlockProblem.Failed
                // Máy không có credential nào dùng được: bấm lại cũng hỏng, nên màn khoá
                // phải mời một lối khác thay vì một nút chết (19/10 — rà soát bubble).
                VerificationResult.Unavailable -> unlockProblem = UnlockProblem.Unavailable
            }
        }
    }

    private fun showBubble() {
        // Pane giả của nút "test bubble": mở hội thoại "kohi:test" không có thật thì
        // chỉ ra một cửa sổ trống — bấm vào tưởng app hỏng. Vẽ thẳng màn giải thích.
        if (pane == AgentNotifier.TEST_PANE) {
            setContent { BubbleTestScreen(onClose = { finish() }) }
            return
        }
        val vm = ViewModelProvider(this, QueueViewModel.factory(application))
            .get(QueueViewModel::class.java)
        queueVm = vm
        pane?.let(vm::openChat)
        // 23/10 (user: "không muốn cứ vào bubble là dựng keyboard lên"): cửa sổ mới
        // được focus, nên control đầu tiên nhận focus được (ô soạn) kéo bàn phím lên
        // dù user chỉ muốn ĐỌC transcript.
        //
        // KHÔNG dùng SOFT_INPUT_STATE_ALWAYS_HIDDEN: cờ đó áp cho CẢ cửa sổ suốt vòng
        // đời, nên chạm vào ô soạn sau đó bàn phím cũng không hiện — đổi một khó chịu
        // lấy một tính năng hỏng. Chỉ clearFocus một lần sau frame đầu (lúc onCreate
        // window chưa attach, clearFocus sẽ bị bỏ), rồi để mặc định: user chạm ô soạn
        // thì IME lên bình thường.
        window.decorView.post {
            if (isFinishing || isDestroyed) return@post
            val hadFocus = window.decorView.findFocus()
            window.decorView.clearFocus()
            // Chẩn đoán để kiểm được trên máy: nếu bàn phím vẫn tự lên thì dòng
            // `bubble-ime` cho biết lúc đó cái gì đang giữ focus.
            BubbleDiag.report(
                this, "bubble-ime", pane,
                "had=" + (hadFocus?.javaClass?.simpleName ?: "-"),
            )
        }
        setContent {
            BubbleRoot(
                queueVm = vm,
                pane = pane,
                unlocked = unlocked,
                unlockProblem = unlockProblem,
                onRetryUnlock = {
                    unlockProblem = null
                    requestUnlock()
                },
                onOpenApp = {
                    openFullApp(pane)
                    finish()
                },
                onExpand = {
                    openFullApp(pane)
                    finish()
                },
            )
        }
    }

    private fun openFullApp(pane: String?) {
        val intent = Intent(this, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP,
        )
        if (pane != null) intent.putExtra(AgentNotifier.EXTRA_PANE, pane)
        startActivity(intent)
    }
}

@Composable
private fun BubbleRoot(
    queueVm: QueueViewModel,
    pane: String?,
    unlocked: Boolean,
    unlockProblem: UnlockProblem?,
    onRetryUnlock: () -> Unit,
    onOpenApp: () -> Unit,
    onExpand: () -> Unit,
) {
    val context = LocalContext.current
    GhosttyThemeRegistry.init(context)
    // A bubble that never draws a first frame looks identical to an empty
    // TaskView. Report the actual Compose size + state once so the next device
    // reproduction can separate window/task failure from chat-data failure.
    var frameReported by remember { mutableStateOf(false) }
    val settings = SettingsRepository.getInstance(context)
    val fontName by settings.fontName.collectAsStateWithLifecycle()
    val themeName by settings.themeName.collectAsStateWithLifecycle()
    val themeMode by settings.themeMode.collectAsStateWithLifecycle()
    val lightThemeName by settings.lightThemeName.collectAsStateWithLifecycle()
    val resolvedThemeName = resolveActiveThemeName(
        themeMode = themeMode,
        darkThemeName = themeName,
        lightThemeName = lightThemeName,
    )
    ChuTheme(themeName = resolvedThemeName, fontName = fontName) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ChuColors.current.background)
                .onGloballyPositioned { coords ->
                    if (!frameReported && coords.size.width > 0 && coords.size.height > 0) {
                        frameReported = true
                        val ui = queueVm.ui.value
                        val chat = queueVm.chat.value
                        BubbleDiag.report(
                            context,
                            "bubble-first-frame",
                            pane,
                            "w=${coords.size.width} h=${coords.size.height}" +
                                " agents=${ui.state.agents.size} loaded=${ui.everLoaded}" +
                                " chat=${chat.pane ?: "-"} msgs=${chat.messages.size}" +
                                " unlocked=$unlocked",
                        )
                    }
                },
        ) {
            if (unlocked) {
                // Bubble là một "màn hình" độc lập: app-active/queue-visible do CHÍNH
                // activity này quyết định (MainActivity có thể đang dừng ở dưới).
                LifecycleResumeEffect(queueVm) {
                    queueVm.setAppActive(true)
                    onPauseOrDispose { queueVm.setAppActive(false) }
                }
                BubbleShell(queueVm = queueVm, onExpand = onExpand)
            } else {
                BubbleLocked(
                    problem = unlockProblem,
                    onRetry = onRetryUnlock,
                    onOpenApp = onOpenApp,
                )
            }
        }
    }
}

/**
 * Màn của bong bóng THỬ (Settings → send test bubble). Chỉ để user xác nhận đầu
 * bubble nổi + cửa sổ nở ra được, và luôn có đường đóng — trước 20/10 bong bóng thử
 * mượn một pane trông như thật, mở ra trống rỗng và không có nút nào.
 */
@Composable
private fun BubbleTestScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = SettingsRepository.getInstance(context)
    val fontName by settings.fontName.collectAsStateWithLifecycle()
    val themeName by settings.themeName.collectAsStateWithLifecycle()
    val themeMode by settings.themeMode.collectAsStateWithLifecycle()
    val lightThemeName by settings.lightThemeName.collectAsStateWithLifecycle()
    ChuTheme(
        themeName = resolveActiveThemeName(
            themeMode = themeMode,
            darkThemeName = themeName,
            lightThemeName = lightThemeName,
        ),
        fontName = fontName,
    ) {
        val colors = ChuColors.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            ChuText("● BONG BÓNG THỬ", color = colors.accent)
            Spacer(Modifier.height(10.dp))
            ChuText(
                "Cửa sổ đang chạy đúng. Đóng bằng nút dưới, hoặc vuốt đầu bong bóng xuống.",
                style = ChuTypography.current.labelSmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(16.dp))
            ChuButton(onClick = onClose, bracketed = true) {
                ChuText("Đóng", color = colors.onAccent)
            }
        }
    }
}

/**
 * Màn khoá của bubble — KHÔNG phải overlay mờ trên nội dung: bubble là surface
 * riêng, che nửa vời là lộ chat ở sau. Đúng tinh thần `LockedGate` của app-shell,
 * nhưng có thêm lối thoát: xác thực không dùng được thì mời mở app đầy đủ, không
 * để user đứng trước một nút bấm mãi không qua (19/10 — rà soát bubble).
 */
@Composable
private fun BubbleLocked(
    problem: UnlockProblem?,
    onRetry: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 24.dp),
        ) {
            ChuText("kohi đang khoá", color = colors.textPrimary)
            when (problem) {
                UnlockProblem.Unavailable -> {
                    Spacer(Modifier.height(8.dp))
                    ChuText(
                        "Máy chưa đặt khoá màn hình nên không xác thực được",
                        style = type.labelSmall,
                        color = colors.textMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                    ChuButton(onClick = onRetry, bracketed = true) {
                        ChuText("Thử lại", color = colors.onAccent)
                    }
                    Spacer(Modifier.height(8.dp))
                    ChuButton(onClick = onOpenApp) {
                        ChuText("Mở app", color = colors.onAccent)
                    }
                }
                UnlockProblem.Failed -> {
                    Spacer(Modifier.height(12.dp))
                    ChuButton(onClick = onRetry, bracketed = true) {
                        ChuText("Mở khoá", color = colors.onAccent)
                    }
                }
                // null = prompt đang mở; chỉ một dòng chữ, không nút nào để bấm nhầm.
                null -> Unit
            }
        }
    }
}
