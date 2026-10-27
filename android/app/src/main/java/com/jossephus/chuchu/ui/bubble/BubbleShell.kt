package com.jossephus.chuchu.ui.bubble

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import com.jossephus.chuchu.ui.screens.Queue.ConversationItem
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
import com.jossephus.chuchu.ui.screens.Queue.QueueFeedback
import com.jossephus.chuchu.ui.screens.Queue.QueueFeedbackTone
import com.jossephus.chuchu.ui.screens.Queue.ObserveQueueConnectivity
import com.jossephus.chuchu.ui.screens.Queue.color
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
import com.jossephus.chuchu.ui.screens.Queue.ChatMessage
import com.jossephus.chuchu.ui.screens.Queue.ChatThreadView
import com.jossephus.chuchu.ui.screens.Queue.ChatUiState
import com.jossephus.chuchu.ui.screens.Queue.QueueAgent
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
import kotlin.math.roundToInt

/**
 * Bubble shell (Android 17 app-bubbles / cửa sổ đa nhiệm thấp) — bản gọn của app:
 * màn CHAT (band + transcript + rail phiên + composer) và màn MONEY (thu nhập +
 * WATCH gộp token/gainers). Không phải chế độ màn mới của Queue/Dashboard: chỉ là
 * composition riêng, tái dùng NGUYÊN các mảnh có sẵn (ChatThreadView, ConversationItem,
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
) {
    val colors = ChuColors.current
    val ui by queueVm.ui.collectAsStateWithLifecycle()
    val chat by queueVm.chat.collectAsStateWithLifecycle()
    val chatSeen by queueVm.chatSeen.collectAsStateWithLifecycle()
    var segment by rememberSaveable { mutableStateOf(SEG_CHAT) }
    // Draft/scroll thuộc về shell, không thuộc pane: đổi CHAT↔MONEY không được
    // xoá chữ đang gõ hoặc nhảy về tin cũ.
    var prompt by rememberSaveable { mutableStateOf("") }
    var pendingSend by rememberSaveable { mutableStateOf<String?>(null) }
    // Bubble là cửa sổ riêng: mở browser ở task khác làm Android collapse bubble và
    // destroy activity; khi đó app không được xoá notification neo (xem
    // AgentBubbleActivity.onDestroy). Để không kéo theo cả đống task/lifecycle đó,
    // link trong bubble chỉ copy — user tự mở browser khi muốn. Không WebView.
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
        val next = chat.pane
        if (lastChatPane != null && next != null && lastChatPane != next) {
            prompt = ""
            pendingSend = null
        }
        lastChatPane = next
    }
    // Bubble từng nuốt lỗi gửi: prompt bị xoá ngay, không có band lỗi.
    // Giữ text đang gửi và trả lại ô soạn nếu POST lỗi.
    // Thành công/Info không cần band: tin nhắn đã nằm trong transcript, band chỉ
    // làm bubble nhấp nháy. Nuốt luôn để không rò sang Queue đầy đủ sau đó.
    LaunchedEffect(feedback?.id) {
        val f = feedback ?: return@LaunchedEffect
        val pending = pendingSend
        if (pending != null) {
            if (f.tone == QueueFeedbackTone.Error && prompt.isBlank()) prompt = pending
            pendingSend = null
        }
        if (!bubbleFeedbackBandVisible(f.tone)) queueVm.consumeFeedback(f.id)
    }
    // Badge trên tab CHAT: số phiên có tin mới (cùng luật chấm "tin mới" của rail/roster).
    val unreadSessions = ui.state.agents.count { it.chatRev != null && it.chatRev != chatSeen[it.pane] }
    // 1B (duyệt preview 16/10): tên phiên sạch — hết tiền tố "OC |" lặp. 27/10: chữ
    // thường (IN HOA bị cắt "KOHI REMAI…"); tab MONEY không dính tên phiên chat.
    val title = if (segment == SEG_MONEY) "Money"
    else chatAgent?.name?.let { cleanSessionName(it) }?.takeIf { it.isNotBlank() } ?: "kohi"
    val titleColor = if (segment == SEG_MONEY) colors.textPrimary
    else chatAgent?.let { AgentKind.of(it.agent).sessionColor(it.name) } ?: colors.textPrimary
    var picking by rememberSaveable { mutableStateOf(false) }

    // Chat chỉ chạy khi "queue đang hiện" + online — cùng hợp đồng với màn Queue đầy đủ.
    LifecycleResumeEffect(queueVm) {
        queueVm.setQueueVisible(true)
        onPauseOrDispose { queueVm.setQueueVisible(false) }
    }
    ObserveQueueConnectivity(queueVm)

    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            // Bubble thật thường không có system bar (insets = 0); split-screen thì có —
            // thiếu cái này là band chui dưới status bar / composer dưới thanh gesture.
            // 18/10: hợp safeDrawing với IME (max mỗi phía) để bàn phím lên/xuống là
            // layout trượt theo animation ngay trong cửa sổ, không nhường cho
            // adjustResize (xem manifest AgentBubbleActivity) — hết nhịp nền xám.
            .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)),
    ) {
        BubbleBand(
            title = title,
            titleColor = titleColor,
            segment = segment,
            unreadSessions = unreadSessions,
            onSegment = { segment = it },
            onExpand = onExpand,
            onTitleClick = if (segment == SEG_CHAT && ui.state.agents.size > 1) ({ picking = true }) else null,
        )
        when (segment) {
            SEG_MONEY -> BubbleMoneyPane(Modifier.fillMaxWidth().weight(1f))
            else -> BubbleChatPane(
                vm = queueVm,
                chatSeen = chatSeen,
                feedback = feedback,
                prompt = prompt,
                onPromptChange = { prompt = it },
                listState = listState,
                picking = picking,
                onPickDone = { picking = false },
                onSend = {
                    val text = prompt.trim()
                    if (text.isNotEmpty()) {
                        pendingSend = text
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
    /** Bấm tên phiên → danh sách phiên (thay hàng tab ngang ở đáy, 27/10). null = không bấm được. */
    onTitleClick: (() -> Unit)? = null,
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
        // 27/10: bỏ hậu tố "· CHAT/MONEY" — ô CHAT|MONEY ngay cạnh đã nói đang ở đâu.
        Row(
            Modifier
                .weight(1f)
                .then(if (onTitleClick != null) Modifier.noRippleClickable(onClick = onTitleClick) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChuText("●", style = type.labelSmall, color = titleColor)
            Spacer(Modifier.width(5.dp))
            ChuText(
                title,
                style = type.label.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (onTitleClick != null) {
                Spacer(Modifier.width(4.dp))
                ChuText("▾", style = type.labelSmall, color = colors.textMuted)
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
    chatSeen: Map<String, String>,
    feedback: QueueFeedback?,
    prompt: String,
    onPromptChange: (String) -> Unit,
    listState: LazyListState,
    picking: Boolean,
    onPickDone: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val chat by vm.chat.collectAsStateWithLifecycle()
    val fontSize by vm.terminalFontSize.collectAsStateWithLifecycle()
    val agents = ui.state.agents
    val chatAgent = agents.firstOrNull { it.pane == chat.pane }
    val chatMessages = remember(chat.messages) { collapseAssistantTurns(chat.messages) }
    val composerFocus = remember { FocusRequester() }

    // Bubble mở vào thẳng một phiên: ưu tiên phiên CÓ tin mới, rồi phiên CÓ
    // transcript, cuối cùng mới tới phiên đầu (pane không có transcript thì
    // mở ra cũng chỉ thấy lỗi).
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
        onRetryState = { vm.refreshNow() },
        onConsumeFeedback = vm::consumeFeedback,
        composerFocus = composerFocus,
        picking = picking,
        onPickDone = onPickDone,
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
    picking: Boolean = false,
    onPickDone: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    if (picking) {
        KohiBottomSheet(onDismiss = onPickDone) {
            BubbleSessionList(agents, chat.pane, chatSeen, onPick = { onSwitch(it); onPickDone() })
        }
    }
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
                    composerFocus = composerFocus,
                    keyboard = keyboard,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    // 27/10: bỏ dòng thư mục — cửa sổ bubble thấp, tên phiên đã nói phiên nào.
                    showMeta = false,
                )
                // 27/10: bỏ hàng tab phiên ngang ở đáy (tên cắt ~12 ký tự, phải cuộn
                // ngang mới thấy). Chuyển phiên bằng tên phiên trên dải tiêu đề.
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
    }
}

/** Danh sách chọn phiên của bubble — cùng thẻ phiên với trang Chat (tên · giờ · câu cuối). */
@Composable
internal fun BubbleSessionList(
    agents: List<QueueAgent>,
    current: String?,
    chatSeen: Map<String, String>,
    onPick: (String) -> Unit,
) {
    val colors = ChuColors.current
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).background(colors.surface),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(agents, key = { it.pane }) { agent ->
            Box(
                Modifier.then(
                    if (agent.pane == current) Modifier.border(1.dp, colors.accent.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    else Modifier,
                ),
            ) {
                ConversationItem(agent, chatSeen, previewLines = 1, onClick = { onPick(agent.pane) })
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
            lastDay != null -> "LAST · ${lastDay.date.substring(5)}"
            else -> "TODAY"
        }
        MiniRow(
            dayLabel,
            dayPoint?.let { (if (it.yieldUsd >= 0) "+" else "") + formatMoney(it.yieldUsd, ui.moneyDisplay, vnd) } ?: "—",
            colors.success,
        )
        state.mtd?.let { mtd ->
            MiniRow(
                "MONTH",
                (if (mtd.usd >= 0) "+" else "") + formatMoney(mtd.usd, ui.moneyDisplay, vnd),
                colors.success,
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
