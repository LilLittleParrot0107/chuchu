package com.jossephus.chuchu.ui.bubble

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import com.jossephus.chuchu.ui.components.KohiFeedbackBand
import com.jossephus.chuchu.ui.screens.Queue.PendingSend
import com.jossephus.chuchu.ui.screens.Queue.QueueFeedback
import com.jossephus.chuchu.ui.screens.Queue.QueueFeedbackTone
import com.jossephus.chuchu.ui.screens.Queue.QueueUiState
import com.jossephus.chuchu.ui.screens.Queue.ObserveQueueConnectivity
import com.jossephus.chuchu.ui.screens.Queue.color
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.DashboardTheme
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.screens.Dbtop.DbtopUiState
import com.jossephus.chuchu.ui.screens.Dbtop.DbtopViewModel
import com.jossephus.chuchu.ui.screens.Dbtop.WatchlistMergedPane
import com.jossephus.chuchu.ui.screens.Dbtop.buildWatchlist
import com.jossephus.chuchu.ui.screens.Dbtop.formatMoney
import com.jossephus.chuchu.ui.screens.Queue.AgentRailOrientation
import com.jossephus.chuchu.ui.screens.Queue.ChatMessage
import com.jossephus.chuchu.ui.screens.Queue.ChatThreadView
import com.jossephus.chuchu.ui.screens.Queue.ChatUiState
import com.jossephus.chuchu.ui.screens.Queue.AgentModelSheet
import com.jossephus.chuchu.ui.screens.Queue.ModelsUiState
import com.jossephus.chuchu.ui.screens.Queue.QueueAgent
import com.jossephus.chuchu.ui.screens.Queue.QueueAgentRail
import com.jossephus.chuchu.ui.screens.Queue.cleanSessionName
import com.jossephus.chuchu.ui.screens.Queue.QueueComposer
import com.jossephus.chuchu.ui.screens.Queue.QueueViewModel
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.screens.Queue.collapseAssistantTurns
import com.jossephus.chuchu.ui.theme.AgentKind
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.sessionColor
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Bubble shell (Android 17 app-bubbles / cửa sổ đa nhiệm thấp) — bản gọn của app:
 * màn CHAT (band + transcript + rail phiên + composer) và màn MONEY (thu nhập +
 * WATCH gộp token/gainers). Không phải chế độ màn mới của Queue/Dashboard: chỉ là
 * composition riêng, tái dùng NGUYÊN các mảnh có sẵn (ChatThreadView, QueueAgentRail,
 * QueueComposer, WatchlistMergedPane) nên hành vi chat/blocked/WATCH không lệch bản đầy đủ.
 *
 * Điều kiện vào bubble: cửa sổ thấp (xem [bubbleWindowEligible]) — Android 17 mở app
 * thành bubble là rơi vào đây; split-screen hẹp cũng vậy (chấp nhận, cùng một trải nghiệm).
 * ⤢ trong band = thoát chế độ gọn, quay lại UI đầy đủ (nút ⤡ nổi ở góc để quay về).
 */
@Composable
fun BubbleShell(
    queueVm: QueueViewModel,
    onExpand: () -> Unit,
    onPaneChanged: (String) -> Unit = {},
    manageQueueVisible: Boolean = true,
) {
    val colors = ChuColors.current
    val ui by queueVm.ui.collectAsStateWithLifecycle()
    val chat by queueVm.chat.collectAsStateWithLifecycle()
    val chatSeen by queueVm.chatSeen.collectAsStateWithLifecycle()
    val pendingByPane by queueVm.pending.collectAsStateWithLifecycle()
    var segment by rememberSaveable { mutableStateOf(SEG_CHAT) }
    // Draft/scroll thuộc về shell, không thuộc pane: đổi CHAT↔MONEY không được
    // xoá chữ đang gõ hoặc nhảy về tin cũ.
    var prompt by rememberSaveable { mutableStateOf("") }
    // Bubble là cửa sổ riêng: mở browser ở task khác làm Android collapse bubble và
    // destroy activity; link trong bubble chỉ copy — user tự mở browser khi muốn.
    val context = LocalContext.current
    val clipboard = remember(context) {
        context.getSystemService(ClipboardManager::class.java)
    }
    val uriHandler = remember(context, clipboard) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val text = uri.trim()
                if (text.isEmpty()) return
                val copied = clipboard != null && runCatching {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Link", text))
                }.isSuccess
                Toast.makeText(
                    context,
                    if (copied) "Link copied" else "Couldn't copy link",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val listState = rememberLazyListState()
    var lastChatPane by rememberSaveable { mutableStateOf<String?>(null) }

    val chatAgent = ui.state.agents.firstOrNull { it.pane == chat.pane }
    val feedback = ui.feedback
    LaunchedEffect(chat.pane) {
        val next = chat.pane ?: return@LaunchedEffect
        if (lastChatPane != null && lastChatPane != next) {
            prompt = ""
        }
        lastChatPane = next
        onPaneChanged(next)
    }
    // Thành công/Info nuốt ngay; Error/Warning tự ẩn sau 3.2s giống QueueScreen.
    LaunchedEffect(feedback?.id) {
        val f = feedback ?: return@LaunchedEffect
        if (!bubbleFeedbackBandVisible(f.tone)) {
            queueVm.consumeFeedback(f.id)
        } else {
            delay(3_200L)
            queueVm.consumeFeedback(f.id)
        }
    }
    // Badge trên tab CHAT: số phiên có tin mới (cùng luật chấm "tin mới" của rail/roster).
    val unreadSessions = ui.state.agents.count { it.chatRev != null && it.chatRev != chatSeen[it.pane] }
    val title = if (segment == SEG_MONEY) "Money"
    else chatAgent?.name?.let { cleanSessionName(it) }?.uppercase(Locale.US)
        ?.takeIf { it.isNotBlank() } ?: "KOHI"
    val titleColor = if (segment == SEG_MONEY) colors.textPrimary
    else chatAgent?.let { AgentKind.of(it.agent).sessionColor(it.name) } ?: colors.textPrimary

    if (manageQueueVisible) {
        LifecycleResumeEffect(queueVm) {
            queueVm.setQueueVisible(true)
            onPauseOrDispose { queueVm.setQueueVisible(false) }
        }
    }
    ObserveQueueConnectivity(queueVm)

    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)),
    ) {
        BubbleBand(
            title = title,
            titleColor = titleColor,
            segment = segment,
            unreadSessions = unreadSessions,
            onSegment = { segment = it },
            onExpand = onExpand,
        )
        when (segment) {
            SEG_MONEY -> BubbleMoneyPane(Modifier.fillMaxWidth().weight(1f))
            else -> BubbleChatPane(
                vm = queueVm,
                ui = ui,
                chat = chat,
                chatSeen = chatSeen,
                chatPending = chat.pane?.let { pendingByPane[it] }.orEmpty(),
                feedback = feedback,
                prompt = prompt,
                onPromptChange = { prompt = it },
                listState = listState,
                onSend = {
                    val text = prompt.trim()
                    if (text.isNotEmpty()) {
                        queueVm.sendChat(text)
                        prompt = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
    }
}

/** Cửa sổ có được vào chế độ bubble không. Tách khỏi Compose để unit-test được. */
internal fun bubbleWindowEligible(screenHeightDp: Int, inMultiWindow: Boolean): Boolean =
    // Chỉ cửa sổ đa nhiệm/freeform mới là bubble. Trước đây "rất thấp" (<=479dp)
    // cũng đủ, nên xoay điện thoại ngang (cao ~360–450dp, full-screen) biến cả
    // app thành CHAT+MONEY và giấu HOSTS/DASHBOARD/terminal.
    inMultiWindow && screenHeightDp in 1..639

/**
 * Bubble chỉ cần band khi thao tác thất bại; "Sent to…"/"Uploaded…" là nhiễu
 * vì transcript đã phản ánh kết quả. Tách khỏi Compose để unit-test được.
 */
internal fun bubbleFeedbackBandVisible(tone: QueueFeedbackTone): Boolean = when (tone) {
    QueueFeedbackTone.Error, QueueFeedbackTone.Warning -> true
    QueueFeedbackTone.Info, QueueFeedbackTone.Success -> false
}

private const val SEG_CHAT = "chat"
private const val SEG_MONEY = "money"

@Composable
internal fun BubbleBand(
    title: String,
    titleColor: Color,
    segment: String,
    unreadSessions: Int,
    onSegment: (String) -> Unit,
    onExpand: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Nhóm trái co giãn: cửa sổ siêu hẹp (bubble ~267dp) title cắt ellipsis,
        // segmented + ⤢ LUÔN giữ chỗ — trước đây title cứng 16 ký tự đẩy 2 thứ đó ra ngoài mép.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            ChuText("●", style = type.labelSmall, color = titleColor)
            Spacer(Modifier.width(5.dp))
            ChuText(
                title,
                style = type.label.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 0.5.sp),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            // Tab MONEY: tiêu đề đã là "Money", hậu tố chỉ lặp lại (27/10).
            if (segment != SEG_MONEY) {
                Spacer(Modifier.width(5.dp))
                ChuText(
                    "· CHAT",
                    style = type.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        BubbleSegment(segment, unreadSessions, onSegment)
        Spacer(Modifier.width(6.dp))
        KohiCompactAction(label = "⤢", onClick = onExpand)
    }
}

/** Segmented CHAT|MONEY — S1 đã chốt: 1 chạm, không cử chỉ ẩn. */
@Composable
private fun BubbleSegment(segment: String, unreadSessions: Int, onSelect: (String) -> Unit) {
    val colors = ChuColors.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .background(colors.surfaceVariant, shape)
            .border(1.dp, colors.border.copy(alpha = 0.7f), shape),
    ) {
        SegmentCell("CHAT", segment == SEG_CHAT, unreadSessions.takeIf { it > 0 }) { onSelect(SEG_CHAT) }
        SegmentCell("MONEY", segment == SEG_MONEY, null) { onSelect(SEG_MONEY) }
    }
}

@Composable
private fun SegmentCell(label: String, active: Boolean, badge: Int?, onClick: () -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = Modifier
            .noRippleClickable(onClick = onClick)
            .background(if (active) colors.surface else colors.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText(
            label,
            style = type.labelSmall.copy(letterSpacing = 0.6.sp),
            color = if (active) colors.accent else colors.textMuted,
            maxLines = 1,
        )
        if (badge != null) {
            Spacer(Modifier.width(5.dp))
            Box(
                Modifier
                    .background(colors.error, CircleShape)
                    .padding(horizontal = 4.dp),
            ) {
                ChuText(
                    badge.toString(),
                    style = type.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                    color = colors.onAccent,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BubbleChatPane(
    vm: QueueViewModel,
    ui: QueueUiState,
    chat: ChatUiState,
    chatSeen: Map<String, String>,
    chatPending: List<PendingSend>,
    feedback: QueueFeedback?,
    prompt: String,
    onPromptChange: (String) -> Unit,
    listState: LazyListState,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontSize by vm.terminalFontSize.collectAsStateWithLifecycle()
    val chatModels by vm.chatModels.collectAsStateWithLifecycle()
    val agents = ui.state.agents
    val chatAgent = agents.firstOrNull { it.pane == chat.pane }
    val chatMessages = remember(chat.messages) { collapseAssistantTurns(chat.messages) }
    val composerFocus = remember { FocusRequester() }

    LaunchedEffect(chat.pane, agents.size) {
        if (chat.pane == null && agents.isNotEmpty()) {
            val withTranscript = agents.filter { it.chatRev != null }
            val target = withTranscript.firstOrNull { it.chatRev != chatSeen[it.pane] }
                ?: withTranscript.firstOrNull()
                ?: agents.first()
            vm.openChat(target.pane)
        }
    }

    BubbleChatLayout(
        chat = chat,
        chatAgent = chatAgent,
        agents = agents,
        chatSeen = chatSeen,
        chatMessages = chatMessages,
        chatPending = chatPending,
        fontSize = fontSize,
        listState = listState,
        feedback = feedback,
        error = ui.error,
        prompt = prompt,
        onPromptChange = onPromptChange,
        onSend = onSend,
        onSwitch = { p -> vm.openChat(p) },
        onLoadOlder = vm::loadOlderChat,
        onAnswerBlocked = vm::answerBlocked,
        onSubmitBlocked = vm::answerBlockedMulti,
        onRetryChat = vm::refreshChatNow,
        onRetryPending = { id -> chat.pane?.let { vm.retryPending(it, id) } },
        onDismissPending = { id -> chat.pane?.let { vm.dismissPending(it, id) } },
        onRetryState = { vm.refreshNow() },
        onConsumeFeedback = vm::consumeFeedback,
        chatModels = chatModels,
        onLoadChatModels = vm::loadChatModels,
        onSwitchModel = vm::switchChatModel,
        composerFocus = composerFocus,
        modifier = modifier,
    )
}

/**
 * Bố cục CHAT của bubble, không phụ thuộc ViewModel — để render test vẽ đúng thứ máy
 * vẽ (27/10, cùng lý do `PositionsWide`).
 */
@Composable
internal fun BubbleChatLayout(
    chat: ChatUiState,
    chatAgent: QueueAgent?,
    agents: List<QueueAgent>,
    chatSeen: Map<String, String>,
    chatMessages: List<ChatMessage>,
    fontSize: Float,
    listState: LazyListState,
    feedback: QueueFeedback?,
    error: String?,
    prompt: String,
    onPromptChange: (String) -> Unit,
    onSend: () -> Unit,
    onSwitch: (String) -> Unit,
    onLoadOlder: () -> Unit,
    onAnswerBlocked: (Int) -> Unit,
    onSubmitBlocked: (List<Int>) -> Unit,
    onRetryChat: () -> Unit,
    onRetryState: () -> Unit,
    onConsumeFeedback: (Long) -> Unit,
    composerFocus: FocusRequester,
    modifier: Modifier = Modifier,
    chatPending: List<PendingSend> = emptyList(),
    onRetryPending: (Long) -> Unit = {},
    onDismissPending: (Long) -> Unit = {},
    chatModels: ModelsUiState? = null,
    onLoadChatModels: () -> Unit = {},
    onSwitchModel: (String, String, String?) -> Unit = { _, _, _ -> },
) {
    val colors = ChuColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    var modelSheet by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(chat.pane) { modelSheet = false }
    val modelCapable = chatAgent?.agent?.lowercase() in setOf("opencode", "agy") ||
        chatModels?.agent?.lowercase() in setOf("opencode", "agy")
    Box(modifier) {
        Column(Modifier.fillMaxSize()) {
            if (chat.pane != null) {
                ChatThreadView(
                    chat = chat,
                    chatAgent = chatAgent,
                    chatMessages = chatMessages,
                    chatFontSizeSp = fontSize,
                    chatListState = listState,
                    onLoadOlder = onLoadOlder,
                    onAnswerBlocked = onAnswerBlocked,
                    onSubmitBlocked = onSubmitBlocked,
                    onRetry = onRetryChat,
                    pending = chatPending,
                    onRetryPending = onRetryPending,
                    onDismissPending = onDismissPending,
                    modelState = if (modelCapable) chatModels else null,
                    onOpenModels = { modelSheet = true; onLoadChatModels() },
                    composerFocus = composerFocus,
                    keyboard = keyboard,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                if (agents.size > 1) {
                    QueueAgentRail(
                        agents = agents,
                        currentPane = chat.pane,
                        chatSeen = chatSeen,
                        onSwitch = onSwitch,
                        orientation = AgentRailOrientation.Horizontal,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                feedback
                    ?.takeIf { bubbleFeedbackBandVisible(it.tone) }
                    ?.let {
                        KohiFeedbackBand(
                            text = it.text,
                            color = it.tone.color(),
                            onDismiss = { onConsumeFeedback(it.id) },
                        )
                    }
                QueueComposer(
                    value = prompt,
                    onValueChange = onPromptChange,
                    agent = chatAgent,
                    sending = chat.sending,
                    onSend = onSend,
                    placeholder = "Reply to ${chatAgent?.name?.let { cleanSessionName(it) } ?: "agent"}…",
                    showAgentMention = false,
                    focusRequester = composerFocus,
                )
            } else {
                // Chưa có pane nào để mở: state đang nạp, hoặc qsrv không tới được. Bản
                // cũ chỉ có chữ "connecting…" mờ treo vĩnh viễn — bubble mở ra mà không
                // có gì bấm được, đúng kiểu "hiện lên xong bấm không ra cái gì".
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ChuText(
                        text = error ?: "connecting…",
                        style = ChuTypography.current.labelSmall,
                        color = if (error != null) colors.textSecondary else colors.textMuted,
                        maxLines = if (error != null) 4 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (error != null) {
                        Spacer(Modifier.height(10.dp))
                        KohiCompactAction("RETRY", onClick = onRetryState)
                    }
                }
            }
        }
        if (modelSheet && chat.pane != null) {
            KohiBottomSheet(onDismiss = { modelSheet = false }) {
                AgentModelSheet(
                    state = chatModels,
                    title = cleanSessionName(chatAgent?.name ?: chat.name),
                    onReload = onLoadChatModels,
                    onPick = { providerID, id, variant -> onSwitchModel(providerID, id, variant) },
                )
            }
        }
    }
}

/**
 * MONEY — M3 (thu nhập) + WATCH gộp như tab WATCH thật: token của mình trước, dải
 * "GAINERS", rồi gainer, cuộn liền (WatchlistMergedPane). Số hôm nay = mốc daily mới
 * nhất của đúng ngày UTC (debank chốt ngày theo UTC), không bịa "hôm qua là hôm nay".
 */
@Composable
private fun BubbleMoneyPane(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val vm: DbtopViewModel = viewModel(factory = DbtopViewModel.factory(context.applicationContext as Application))
    val ui by vm.ui.collectAsStateWithLifecycle()
    // 27/10 (review bubble): trước đây MONEY chỉ nạp MỘT lần lúc VM tạo (cache +
    // refresh trong init) — mở bubble cả buổi thì số đứng yên. Cùng hợp đồng với
    // DbtopScreen: poll khi cửa sổ đang resumed.
    LifecycleResumeEffect(vm) {
        vm.startPolling()
        onPauseOrDispose { vm.stopPolling() }
    }
    BubbleMoneyLayout(ui, modifier)
}

/** Bố cục MONEY của bubble từ một [DbtopUiState] — không ViewModel, render test vẽ được. */
@Composable
internal fun BubbleMoneyLayout(ui: DbtopUiState, modifier: Modifier = Modifier) {
    val vnd = ui.spending?.usdVnd ?: 0.0
    val perDay = ui.currentPerDay(ui.nowSec)
    val state = ui.state
    val items = remember(state, ui.spending) { state.buildWatchlist(ui.spending?.px24 ?: emptyMap()) }
    val lastDay = state.daily.lastOrNull()
    val utcToday = remember(ui.nowSec) { LocalDate.now(ZoneOffset.UTC).toString() }
    val today = lastDay?.takeIf { it.date == utcToday }

    // MONEY là mảnh của Dashboard → cùng màu nhuộm theme (user 27/10).
    DashboardTheme {
    Column(modifier.background(ChuColors.current.background).padding(horizontal = 12.dp)) {
        val colors = ChuColors.current
        val type = ChuTypography.current
        Spacer(Modifier.height(6.dp))
        // 22/10 (user: "form đã đẹp, chỉ thừa chú thích — xoá càng nhiều càng tốt"):
        // caption xuống DƯỚI số, ngắn còn "PER DAY". Bỏ hẳn câu "ước theo vị thế
        // đang gửi" — nó giải thích cách tính cho chính người viết ra nó, và
        // không ai cần đọc để hiểu con số. Màu xanh cũng đã nói là tăng.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ChuText(
                perDay?.let { (if (it >= 0) "+" else "") + formatMoney(it, ui.moneyDisplay, vnd) } ?: "—",
                style = type.label.copy(
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
                color = if ((perDay ?: 0.0) >= 0) colors.success else colors.error,
                maxLines = 1,
            )
            ChuText(
                "PER DAY",
                style = type.labelSmall.copy(letterSpacing = 0.9.sp),
                color = colors.textMuted,
            )
        }
        Spacer(Modifier.height(6.dp))
        Hairline()
        val dayPoint = today ?: lastDay
        // Nhãn chỉ còn đúng từ cần đọc: TODAY/MONTH. "(đo 6h)" là chi tiết vận
        // hành, "· đã kiếm" thừa vì đã có dấu +. Riêng ngày CŨ (không phải hôm
        // nay) thì vẫn phải nói rõ nó cũ — giữ "LAST · <ngày>" để không nhầm là
        // số hôm nay, đây là thông tin chứ không phải chú thích.
        val dayLabel = when {
            today != null -> "TODAY"
            lastDay != null -> "LAST · ${lastDay.date.drop(5)}"
            else -> "TODAY"
        }
        MiniRow(
            dayLabel,
            dayPoint?.let { (if (it.yieldUsd >= 0) "+" else "") + formatMoney(it.yieldUsd, ui.moneyDisplay, vnd) } ?: "—",
            if ((dayPoint?.yieldUsd ?: 0.0) >= 0.0) colors.success else colors.error,
        )
        state.mtd?.let { mtd ->
            MiniRow(
                "MONTH",
                (if (mtd.usd >= 0) "+" else "") + formatMoney(mtd.usd, ui.moneyDisplay, vnd),
                if (mtd.usd >= 0.0) colors.success else colors.error,
            )
        }
        MiniRow("NET WORTH", formatMoney(state.netWorth, ui.moneyDisplay, vnd), colors.accent)
        Spacer(Modifier.height(4.dp))
        Hairline()
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            WatchlistMergedPane(
                items = items,
                explorer = ui.explorer,
                moneyDisplay = ui.moneyDisplay,
                vndRate = vnd,
                compact = true,
                // 22/10 (chốt PA C): gộp thành MỘT danh sách — bỏ nhãn GAINERS và
                // hairline từng dòng, chỉ còn một vạch làm mốc giữa hai vùng.
                merged = true,
            )
        }
    }
    }
}

@Composable
private fun MiniRow(label: String, value: String, valueColor: Color) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText(label, style = type.labelSmall, color = colors.textMuted, maxLines = 1)
        ChuText(
            value,
            style = type.label.copy(
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun Hairline() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(ChuColors.current.border.copy(alpha = CHU_HAIRLINE_ALPHA)),
    )
}
