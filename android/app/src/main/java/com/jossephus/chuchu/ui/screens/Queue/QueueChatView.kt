package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.jossephus.chuchu.service.acp.AcpElicitationRequest
import com.jossephus.chuchu.service.acp.AcpPlanEntry
import com.jossephus.chuchu.ui.components.ChuTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import android.widget.Toast
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.components.MiniMarkdownText
import com.jossephus.chuchu.ui.components.LinkifiedText
import com.jossephus.chuchu.ui.theme.AgentKind
import com.jossephus.chuchu.ui.theme.ChatTone
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuShapes
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.chatTone
import com.jossephus.chuchu.ui.theme.rememberGlyphFallback
import com.jossephus.chuchu.ui.theme.sessionColor
import com.jossephus.chuchu.ui.theme.userColor
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate

/**
 * Màn CHAT của một agent trong tab Queue (16/9, prototype kohi-queue-chat-prototype.html,
 * user chốt "mở hoàn toàn"): đọc lại cuộc chat mà không cần terminal.
 *
 * Danh sách là LazyColumn thường — cuộn không vẽ lại terminal, không đi qua SSH. Tin của
 * anh có vạch vàng, tin của agent là markdown; một lượt bị cắt nhiều đoạn được gộp về MỘT
 * bubble (đoạn dẫn giấu sau "· N earlier"), tool thành công lùi về dòng `⚙ ✓` mờ, suy nghĩ
 * ẩn mặc định — toàn bộ nằm ở [collapseAssistantTurns]. Tin mới nhất ở dưới cùng; về sau
 * khi có tin mới và đang ở đáy thì tự trôi theo.
 */
/**
 * Cùng giới hạn nhưng tính theo `sp` của theme, không theo dp cứng.
 *
 * 26/10: 593dp ở trên là con số ĐÚNG cho font mặc định 13sp, nhưng sai khi người
 * dùng tăng cỡ chữ — chữ to hơn thì 593dp chứa được ít ký tự hơn, dòng vẫn dài
 * quá ngưỡng đọc. Đây là lý do app có cài đặt font: giới hạn đọc phải theo font.
 * 76 ký tự là ngưỡng trên của khoảng đọc thoải mái; `em` của JetBrains Mono ≈ 0,6.
 */
@Composable
internal fun chatReadMax(fontSize: androidx.compose.ui.unit.TextUnit): androidx.compose.ui.unit.Dp {
    val sp = if (fontSize.value > 0f) fontSize.value else 13f
    return (76f * sp * 0.6f).dp
}

/**
 * Đưa list xuống ĐÁY thật, không chỉ đưa item cuối lên đầu viewport: item cuối
 * thường cao hơn màn hình (một lượt agent dài), scrollToItem(index) để lộ phần
 * đầu rồi đứng im — đúng lỗi "stream thêm chữ mà không tự xuống". Sau khi item
 * cuối vào viewport, bù phần overshoot để thấy dòng cuối.
 */
internal suspend fun LazyListState.scrollToBottom(index: Int) {
    if (index < 0) return
    scrollToItem(index)
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return
    val overshoot = last.offset + last.size - info.viewportEndOffset
    if (overshoot > 0) scrollBy(overshoot.toFloat())
}

internal fun chatBottomIndex(
    messageCount: Int,
    pendingCount: Int,
    hasTailCard: Boolean,
    showAcpRunning: Boolean,
): Int = messageCount + pendingCount + (if (hasTailCard) 1 else 0) + (if (showAcpRunning) 1 else 0)

internal fun hasSimpleElicitationForm(req: AcpElicitationRequest?): Boolean =
    parseSimpleElicitationFields(req).isNotEmpty()

@Composable
internal fun StickyPlanCard(
    plan: List<AcpPlanEntry>,
    modifier: Modifier = Modifier,
) {
    if (plan.isEmpty()) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    val done = remember(plan) { plan.count { it.status == "completed" } }
    val allCompleted = done == plan.size
    var expanded by remember(allCompleted) { mutableStateOf(!allCompleted) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant, BoxShape)
            .border(
                1.dp,
                if (allCompleted) colors.success.copy(alpha = 0.45f) else colors.border,
                BoxShape,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 32.dp)
                .noRippleClickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChuText(
                if (expanded) "▾" else "▸",
                style = type.labelSmall,
                color = colors.textMuted,
            )
            ChuText(
                "PLAN",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            ChuText(
                "$done/${plan.size}",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (allCompleted) colors.success else colors.accent,
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                plan.forEach { entry ->
                    val glyph: String
                    val glyphColor: Color
                    val textColor: Color
                    when (entry.status) {
                        "completed" -> {
                            glyph = "✓"
                            glyphColor = colors.success
                            textColor = colors.textMuted
                        }
                        "in_progress" -> {
                            glyph = "●"
                            glyphColor = colors.accent
                            textColor = colors.textPrimary
                        }
                        else -> {
                            glyph = "○"
                            glyphColor = colors.textMuted
                            textColor = colors.textSecondary
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ChuText(glyph, style = type.labelSmall, color = glyphColor)
                        ChuText(
                            entry.content,
                            style = type.labelSmall,
                            color = textColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun QueueChatView(
    chat: ChatUiState,
    onLoadOlder: () -> Unit,
    /**
     * Danh sách ĐÃ qua [collapseAssistantTurns] (gộp lượt assistant, ẩn think) —
     * QueueScreen tính một lần để dòng đếm và chip dùng chung.
     */
    messages: List<ChatMessage>,
    /** Cỡ chữ (sp) cho tin của anh và của agent; ≤ 0 = cỡ body của theme. */
    fontSizeSp: Float = 0f,
    /** Loại agent của phiên — tin của agent tô màu như terminal từng tool (user chốt 16/9, 2B). */
    kind: AgentKind = AgentKind.OTHER,
    listState: LazyListState = rememberLazyListState(),
    /** Thẻ NEEDS YOU (21/9): chạm một lựa chọn của prompt đang chặn pane. */
    onAnswerBlocked: (BlockedOption) -> Unit = {},
    onSubmitBlocked: (List<Int>) -> Unit = {},
    onRetry: () -> Unit = {},
    /** Tin vừa gửi chưa vào transcript (QueuePending.kt) — nằm cuối chat, mờ. */
    pending: List<PendingSend> = emptyList(),
    onRetryPending: (Long) -> Unit = {},
    onDismissPending: (Long) -> Unit = {},
    onCancelAcpTurn: (() -> Unit)? = null,
    activeElicitation: AcpElicitationRequest? = null,
    onSubmitElicitation: (Map<String, Any>) -> Unit = {},
    onElicitationAction: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val tone = remember(kind, colors) { kind.chatTone(colors) }
    val sessionColor = kind.sessionColor(chat.name)
    val blocked = chat.blocked
    val armedSignatures = remember(chat.pane) { mutableStateMapOf<String, Boolean>() }
    val elicitationFields = remember(activeElicitation?.rpcId) {
        parseSimpleElicitationFields(activeElicitation)
    }
    val hasElicitationForm = activeElicitation != null && elicitationFields.isNotEmpty()
    val hasTailCard = hasElicitationForm || blocked != null
    val showAcpRunning = chat.isAcp && chat.turnActive && onCancelAcpTurn != null
    val textSize = if (fontSizeSp > 0f) fontSizeSp.sp else type.body.fontSize
    // Như terminal: cỡ chữ Settings, dãn dòng tự nhiên của font, không thêm leading.
    val bodyStyle = type.body.copy(fontSize = textSize, lineHeight = TextUnit.Unspecified)

    // Tự trôi xuống đáy: chỉ bỏ ghim khi NGƯỜI DÙNG chủ động cuộn lên (không bỏ ghim khi
    // viewport co vì bàn phím mở hoặc tin cuối dài ra).
    var pinnedToBottom by remember(chat.pane) { mutableStateOf(true) }
    LaunchedEffect(listState, chat.pane) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }.collect { (scrolling, canScroll) ->
            if (!canScroll) {
                pinnedToBottom = true
            } else if (scrolling) {
                pinnedToBottom = false
            }
        }
    }
    // LazyColumn luôn có đúng 1 header item "older" (0) trước messages; chat.error ghim ngoài LazyColumn.
    val headerCount = 1
    val lastIndex = chatBottomIndex(
        messageCount = messages.size,
        pendingCount = pending.size,
        hasTailCard = hasTailCard,
        showAcpRunning = showAcpRunning,
    )
    // Vừa bấm gửi: luôn kéo xuống tin mình vừa gửi (theo id của pending cuối, không theo size).
    val latestPendingId = pending.lastOrNull()?.id
    var lastScrolledPendingId by remember(chat.pane) { mutableStateOf(latestPendingId) }
    LaunchedEffect(chat.pane, latestPendingId) {
        if (latestPendingId != null && latestPendingId != lastScrolledPendingId && lastIndex > 0) {
            listState.scrollToBottom(lastIndex)
        }
        lastScrolledPendingId = latestPendingId
    }
    // Bàn phím mở làm viewport co lại: đọc WindowInsets.ime trong snapshotFlow (KHÔNG đọc
    // trực tiếp trong composition để tránh recompose toàn màn mỗi frame animation IME).
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val lastIndexNow by rememberUpdatedState(lastIndex)
    val pinnedNow by rememberUpdatedState(pinnedToBottom)
    LaunchedEffect(listState, density) {
        var prevIme = 0
        snapshotFlow { imeInsets.getBottom(density) }.collect { imePx ->
            if (imePx > prevIme && pinnedNow && lastIndexNow > 0) {
                listState.scrollToBottom(lastIndexNow)
            }
            prevIme = imePx
        }
    }
    // Mở chat (25/9): neo vào tin CỦA ANH gửi cuối cùng (hoặc thẻ NEEDS YOU / elicitation / đáy).
    // Tách riêng key đuôi (tail) khỏi tổng số tin để loadOlderChat (chèn đầu) không kéo tụt đáy.
    var anchoredPane by remember { mutableStateOf<String?>(null) }
    val tail = messages.lastOrNull()
    val tailTextLen = tail?.text?.length ?: 0
    val tailParasLen = remember(tail?.paras) { tail?.paras?.sumOf { it.length } ?: 0 }
    val messagesNow by rememberUpdatedState(messages)
    val hasTailCardNow by rememberUpdatedState(hasTailCard)
    LaunchedEffect(
        chat.pane,
        tail?.key,
        tail?.ts,
        blocked?.signature,
        activeElicitation?.rpcId,
        hasElicitationForm,
        showAcpRunning,
    ) {
        if (lastIndexNow <= 0) return@LaunchedEffect
        if (anchoredPane != chat.pane) {
            val switchingPane = anchoredPane != null
            anchoredPane = chat.pane
            // Giữ vị trí cuộn sẵn khi remount cùng pane (vd BubbleShell CHAT↔MONEY),
            // nhưng khi đổi sang pane khác phải luôn neo về tin cuối của user / đáy.
            if (switchingPane || (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0)) {
                if (hasTailCardNow) {
                    listState.scrollToBottom(lastIndexNow)
                } else {
                    val idx = lastUserMessageIndex(messagesNow)
                    if (idx >= 0) listState.scrollToItem(idx + headerCount)
                    else listState.scrollToBottom(lastIndexNow)
                }
            }
            return@LaunchedEffect
        }
        if (pinnedNow) listState.scrollToBottom(lastIndexNow)
    }
    // Throttle auto-scroll during rapid streaming (~80ms) while keeping instant snap on
    // new messages, user sends, and tail cards above.
    val streamLenNow by rememberUpdatedState(tailTextLen + tailParasLen)
    LaunchedEffect(chat.pane, listState) {
        var lastScrolledLen = streamLenNow
        var lastScrollAtMs = 0L
        snapshotFlow { streamLenNow }.conflate().collect { len ->
            if (len == lastScrolledLen) return@collect
            if (!pinnedNow || lastIndexNow <= 0 || anchoredPane != chat.pane) {
                lastScrolledLen = len
                return@collect
            }
            val now = System.nanoTime() / 1_000_000L
            val waitMs = 80L - (now - lastScrollAtMs)
            if (waitMs > 0L) delay(waitMs)
            if (pinnedNow && lastIndexNow > 0 && anchoredPane == chat.pane) {
                lastScrolledLen = streamLenNow
                listState.scrollToBottom(lastIndexNow)
                lastScrollAtMs = System.nanoTime() / 1_000_000L
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            // NEEDS YOU / elicitation độc lập với transcript: có thể về trước /chat,
            // hoặc /chat lỗi. Không để loading/error che mất.
            !hasTailCard && chat.loading && messages.isEmpty() && pending.isEmpty() -> Center("LOADING CHAT…")
            !hasTailCard && chat.error != null && messages.isEmpty() && pending.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ChuText("▌ ${chat.error}", style = type.bodySmall, color = colors.error)
                Spacer(Modifier.height(10.dp))
                KohiCompactAction(label = "RETRY", onClick = onRetry)
            }
            messages.isEmpty() && !hasTailCard && pending.isEmpty() -> Center(
                if (kind == AgentKind.DSH) "DSH session ready — send the first message"
                else "no messages yet"
            )
            else -> Column(Modifier.fillMaxSize()) {
              if (chat.error != null) {
                  Row(
                      modifier = Modifier
                          .fillMaxWidth()
                          .background(colors.error.copy(alpha = 0.14f))
                          .padding(horizontal = 10.dp, vertical = 5.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                      ChuText(
                          "▌ ${chat.error}",
                          style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                          color = colors.error,
                          maxLines = 2,
                          overflow = TextOverflow.Ellipsis,
                          modifier = Modifier.weight(1f),
                      )
                      KohiCompactAction(label = "RETRY", onClick = onRetry)
                  }
              }
              BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                // 26/10 (user: "chưa tối ưu cho foldable"): không có giới hạn bề rộng
                // đọc, nên ở màn trong (853dp, sau rail còn 705dp) một đoạn văn trải
                // hết ≈98 ký tự/dòng — quá xa khoảng đọc thoải mái 60–80. Đặt trần
                // 76 ký tự (~547dp ở 7.2dp/ký tự) và CĂN GIỮA khung đó: phần dư chia
                // đều hai bên, mắt không phải quét ngang.
                val readMax = chatReadMax(textSize)
                // Dp trừ Dp không cần density; `coerceAtLeast` một lần là đủ.
                val readPad = ((maxWidth - readMax).coerceAtLeast(0.dp)) / 2
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 10.dp + readPad,
                        end = 10.dp + readPad,
                        top = 10.dp,
                        bottom = 10.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                item(key = "older") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                        when {
                            chat.loadingOlder -> ChuText("loading…", style = type.labelSmall, color = colors.textMuted)
                            chat.hasMore -> ChuText(
                                "load $CHAT_OLDER_LABEL older messages",
                                style = type.labelSmall,
                                color = colors.accent,
                                modifier = Modifier.noRippleClickable(onClick = onLoadOlder).padding(6.dp),
                            )
                            else -> ChuText("start of chat", style = type.labelSmall, color = colors.textMuted)
                        }
                    }
                }
                itemsIndexed(messages, key = { _, m -> m.key }) { _, m ->
                    when (m.role) {
                        "user" -> UserRow(m, bodyStyle)
                        "assistant" -> AssistantRow(m, textSize, tone = tone, bubbleColor = sessionColor)
                        "tool" -> ToolRow(m, tone = tone)
                        "summary" -> TurnSummaryRow(m, tone = tone)
                        // think/tin rỗng đã bị collapseAssistantTurns bỏ ở tầng đọc.
                        else -> Unit
                    }
                }
                items(pending, key = { "pending:${it.id}" }) { p ->
                    PendingRow(p, bodyStyle, onRetry = { onRetryPending(p.id) }, onDismiss = { onDismissPending(p.id) })
                }
                if (hasElicitationForm) item(key = "elicitation_form") {
                    ElicitationFormCard(
                        elicitation = activeElicitation!!,
                        fields = elicitationFields,
                        textSize = textSize,
                        onSubmit = onSubmitElicitation,
                        onDecline = { onElicitationAction("decline") },
                        onCancel = { onElicitationAction("cancel") },
                    )
                } else if (blocked != null) item(key = "blocked") {
                    BlockedCard(
                        prompt = blocked,
                        answered = chat.answered,
                        answering = chat.answering,
                        armed = armedSignatures[blocked.signature] == true,
                        onArmed = { armedSignatures[blocked.signature] = true },
                        textSize = textSize,
                        onAnswer = onAnswerBlocked,
                        onSubmit = onSubmitBlocked,
                    )
                }
                if (showAcpRunning) {
                    item(key = "acp_turn_active") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Nút STOP đã có duy nhất ở header (L2 — không vẽ lặp 2 nút STOP).
                            ChuText("● running", style = type.labelSmall, color = colors.accent)
                        }
                    }
                }
                }
              }
            }
        }
    }
}

private data class SimpleElicitationField(
    val key: String,
    val label: String,
    val description: String,
    val isBoolean: Boolean,
    val defaultString: String = "",
    val defaultBoolean: Boolean = false,
)

private fun parseSimpleElicitationFields(req: AcpElicitationRequest?): List<SimpleElicitationField> {
    val props = req?.schemaJson?.optJSONObject("properties") ?: return emptyList()
    val out = ArrayList<SimpleElicitationField>()
    val keys = props.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        val spec = props.optJSONObject(key) ?: continue
        val type = spec.optString("type", "")
        if (type != "string" && type != "boolean") continue
        val label = spec.optString("title", "").ifBlank { key }
        val desc = spec.optString("description", "")
        out.add(
            SimpleElicitationField(
                key = key,
                label = label,
                description = desc,
                isBoolean = type == "boolean",
                defaultString = if (type == "string" && !spec.isNull("default")) spec.optString("default", "") else "",
                defaultBoolean = if (type == "boolean" && !spec.isNull("default")) spec.optBoolean("default", false) else false,
            ),
        )
    }
    return out
}

@Composable
private fun ElicitationFormCard(
    elicitation: AcpElicitationRequest,
    fields: List<SimpleElicitationField>,
    textSize: TextUnit,
    onSubmit: (Map<String, Any>) -> Unit,
    onDecline: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val stringValues = remember(elicitation.rpcId) {
        mutableStateMapOf<String, String>().apply {
            fields.filter { !it.isBoolean }.forEach { put(it.key, it.defaultString) }
        }
    }
    val boolValues = remember(elicitation.rpcId) {
        mutableStateMapOf<String, Boolean>().apply {
            fields.filter { it.isBoolean }.forEach { put(it.key, it.defaultBoolean) }
        }
    }
    var armed by remember(elicitation.rpcId) { mutableStateOf(false) }
    LaunchedEffect(elicitation.rpcId) {
        armed = false
        delay(400L)
        armed = true
    }
    Column(
        Modifier
            .fillMaxWidth(0.96f)
            .background(colors.error.copy(alpha = 0.07f), BoxShape)
            .border(1.dp, colors.error.copy(alpha = 0.55f), BoxShape)
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChuText("● INPUT REQUESTED", style = type.labelSmall.copy(fontWeight = FontWeight.Bold), color = colors.error)
        }
        if (elicitation.message.isNotBlank()) {
            ChuText(
                elicitation.message,
                style = type.body.copy(fontSize = textSize, lineHeight = TextUnit.Unspecified),
                color = colors.textPrimary,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            fields.forEach { field ->
                if (field.isBoolean) {
                    val checked = boolValues[field.key] == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceVariant, BoxShape)
                            .border(1.dp, if (checked) colors.accent else colors.border, BoxShape)
                            .noRippleClickable { boolValues[field.key] = !checked }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChuText(
                            if (checked) "[✔]" else "[ ]",
                            style = type.label.copy(fontWeight = FontWeight.Bold),
                            color = if (checked) colors.success else colors.textMuted,
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            ChuText(field.label, style = type.label, color = colors.textPrimary)
                            if (field.description.isNotBlank()) {
                                ChuText(field.description, style = type.labelSmall, color = colors.textMuted)
                            }
                        }
                    }
                } else {
                    ChuTextField(
                        value = stringValues[field.key].orEmpty(),
                        onValueChange = { stringValues[field.key] = it },
                        label = field.label.uppercase(),
                        placeholder = field.description.ifBlank { field.key },
                        singleLine = true,
                        autoFocus = false,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().alpha(if (armed) 1f else 0.55f),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KohiCompactAction(label = "CANCEL", enabled = armed, minHeight = 32.dp, onClick = onCancel)
            KohiCompactAction(label = "DECLINE", enabled = armed, minHeight = 32.dp, onClick = onDecline)
            KohiCompactAction(
                label = "SUBMIT",
                enabled = armed,
                minHeight = 32.dp,
                onClick = {
                    val values = LinkedHashMap<String, Any>()
                    fields.forEach { f ->
                        values[f.key] = if (f.isBoolean) {
                            boolValues[f.key] == true
                        } else {
                            stringValues[f.key].orEmpty()
                        }
                    }
                    onSubmit(values)
                },
            )
        }
    }
}

/**
 * Thẻ NEEDS YOU (prototype kohi-chat-blocked-prototype.html, user duyệt 21/9): viền/nền đỏ
 * nhạt như chấm trạng thái, tiêu đề + loại prompt, lệnh trong khung xám, câu hỏi, rồi ĐÚNG
 * các lựa chọn Claude đưa với số y như terminal. Chạm = gõ số đó vào pane; ô vừa gửi đổi
 * xanh và thẻ khoá tới khi prompt đổi (ô con trỏ terminal KHÔNG tô — user 21/9). "Type
 * something" / "Chat about this" viền đứt: gửi số xong câu trả lời gõ ở ô dưới.
 * Form chọn NHIỀU (23/9): ô "[ ]" chạm là tích/bỏ tại chỗ (chưa gửi gì), nút ✔ SUBMIT mới
 * gửi cả bộ; "Type something" của form này không chạm được (mở ô nhập trong terminal).
 */
@Composable
private fun BlockedCard(
    prompt: BlockedPrompt,
    answered: Int?,
    answering: Boolean,
    armed: Boolean,
    onArmed: () -> Unit,
    textSize: TextUnit,
    onAnswer: (BlockedOption) -> Unit,
    onSubmit: (List<Int>) -> Unit = {},
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val locked = answering || answered != null
    // 400ms tap-guard keyed by prompt.signature, hoisted in QueueChatView so
    // scrolling off-screen and back does not re-lock an already armed card.
    LaunchedEffect(prompt.signature, armed) {
        if (!armed) {
            delay(400L)
            onArmed()
        }
    }
    // Bộ ô đang tích (form chọn nhiều): khởi từ trạng thái terminal, đổi tại chỗ khi chạm.
    var picked by remember(prompt.signature) { mutableStateOf(prompt.options.filter { it.checked }.map { it.n }.toSet()) }
    Column(
        Modifier
            .fillMaxWidth(0.96f)
            .background(colors.error.copy(alpha = 0.07f), BoxShape)
            .border(1.dp, colors.error.copy(alpha = 0.55f), BoxShape)
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChuText("● NEEDS YOU", style = type.labelSmall.copy(fontWeight = FontWeight.Bold), color = colors.error)
            Spacer(Modifier.width(8.dp))
            ChuText(
                prompt.title + if (prompt.step.isNotBlank()) " · ${prompt.step}" else "",
                style = type.labelSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ChuText(prompt.kind, style = type.labelSmall, color = colors.textMuted)
        }
        if (prompt.detail.isNotEmpty()) {
            ChuText(
                text = prompt.detail.joinToString("\n"),
                style = type.labelSmall,
                color = colors.textSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .background(colors.surfaceVariant, BoxShape)
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        if (prompt.question.isNotBlank()) {
            ChuText(
                prompt.question,
                style = type.body.copy(fontSize = textSize, lineHeight = TextUnit.Unspecified),
                color = colors.textPrimary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Column(
            Modifier
                .padding(top = 8.dp)
                .alpha(if (armed || locked) 1f else 0.55f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            prompt.options.forEach { opt ->
                val box = prompt.multi && opt.checkbox
                val writeIn = box && opt.opensComposer
                BlockedOptionRow(
                    opt,
                    sent = if (box) answered == BLOCKED_MULTI_SENT && opt.n in picked else answered == opt.n,
                    enabled = armed && !locked && !writeIn,
                    tick = if (box && !writeIn) opt.n in picked else null,
                    onClick = {
                        if (!armed) return@BlockedOptionRow
                        if (box) picked = if (opt.n in picked) picked - opt.n else picked + opt.n
                        else onAnswer(opt)
                    },
                )
            }
        }
        if (prompt.multi) {
            val can = armed && picked.isNotEmpty() && !locked
            // qsrv nói nút này gửi luôn hay chỉ sang câu kế (form nhiều câu: Claude/opencode tới trang Review, agy → Next).
            val verb = if (prompt.submits) "✔ SUBMIT" else "NEXT ▸"
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                ChuText(
                    verb + if (picked.isEmpty()) "" else " · ${picked.size}",
                    style = type.label.copy(fontWeight = FontWeight.Bold),
                    color = if (can) colors.success else colors.textMuted,
                    modifier = Modifier
                        .alpha(if (armed || locked) 1f else 0.55f)
                        .border(1.dp, if (can) colors.success else colors.border, BoxShape)
                        .noRippleClickable(enabled = can) { onSubmit(picked.sorted()) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        val foot = when {
            answered == BLOCKED_MULTI_SENT -> "submitted ${picked.size} · waiting for the agent…"
            answered != null -> "sent $answered · waiting for the agent…"
            answering -> "sending…"
            prompt.multi && !prompt.submits -> "tap = tick · NEXT = next question" + prompt.hint.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            prompt.multi -> "tap = tick · SUBMIT = send" + prompt.hint.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            else -> "tap = answer on the pane" + prompt.hint.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        }
        ChuText(
            foot,
            style = type.labelSmall,
            color = colors.textMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BlockedOptionRow(
    opt: BlockedOption,
    sent: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    /** null = không phải ô tích; true/false = ô tích của form chọn nhiều, vẽ "[✔]"/"[ ]" trước nhãn. */
    tick: Boolean? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val context = LocalContext.current
    val isRisky = opt.risky && tick == null
    // Không tô ô con trỏ terminal đang đứng (opt.selected): trên máy thật viền vàng nhìn như
    // "đã chọn" dù chưa chạm (user 21/9). Chỉ ô ĐÃ GỬI mới đổi xanh; cờ selected vẫn giữ
    // trong model vì qsrv cần nó để điều hướng ←/→ ↑/↓.
    val borderColor = when {
        sent -> colors.success
        isRisky -> colors.warning.copy(alpha = 0.7f)
        else -> colors.border
    }
    val bgColor = when {
        sent -> colors.success.copy(alpha = 0.10f)
        isRisky -> colors.warning.copy(alpha = 0.08f)
        else -> colors.surfaceVariant
    }
    val desc = opt.desc.ifBlank {
        when {
            opt.opensComposer && !enabled && opt.checkbox -> "type it on the terminal"
            opt.opensComposer -> "type in the box below"
            else -> ""
        }
    }
    val interactionModifier = if (isRisky) {
        Modifier.combinedClickable(
            enabled = enabled,
            onClick = {
                Toast.makeText(context, "Hold to confirm", Toast.LENGTH_SHORT).show()
            },
            onLongClick = onClick,
        )
    } else {
        Modifier.noRippleClickable(enabled = enabled, onClick = onClick)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(bgColor, BoxShape)
            .then(if (opt.opensComposer && !sent) Modifier.dashedBorder(borderColor) else Modifier.border(1.dp, borderColor, BoxShape))
            .then(interactionModifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ChuText(
            "${opt.n}",
            style = type.label.copy(fontWeight = FontWeight.Bold),
            color = when {
                sent -> colors.success
                isRisky -> colors.warning
                else -> colors.accent
            },
            modifier = Modifier.width(18.dp),
        )
        val optionAnnotated = buildAnnotatedString {
            if (tick != null) {
                withStyle(SpanStyle(color = if (tick) colors.success else colors.textMuted, fontWeight = FontWeight.Bold)) {
                    append(if (tick) "[✔] " else "[ ] ")
                }
            }
            append(opt.label)
            if (desc.isNotBlank()) {
                withStyle(SpanStyle(color = colors.textMuted, fontSize = type.labelSmall.fontSize)) { append("  — $desc") }
            }
        }
        BasicText(
            text = rememberGlyphFallback(optionAnnotated),
            style = type.body.copy(color = colors.textPrimary),
            modifier = Modifier.weight(1f),
        )
        if (isRisky && !sent) {
            Spacer(Modifier.width(6.dp))
            ChuText("hold", style = type.labelSmall, color = colors.warning)
        }
    }
}

/** Viền đứt 1dp bo 4dp (lựa chọn "gõ tiếp") — cache Stroke/PathEffect bằng drawWithCache. */
internal fun Modifier.dashedBorder(color: Color): Modifier = drawWithCache {
    val stroke = Stroke(
        width = 1.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
    )
    val radius = CornerRadius(4.dp.toPx())
    onDrawBehind {
        drawRoundRect(color = color, cornerRadius = radius, style = stroke)
    }
}

@Composable
private fun Center(text: String) {
    val colors = ChuColors.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ChuText(text, style = ChuTypography.current.labelSmall, color = colors.textMuted)
    }
}

/**
 * Tin vừa gửi chưa vào transcript: cùng hộp với tin của anh nhưng mờ, góc dưới là trạng thái
 * thay cho giờ. FAILED thì chữ đỏ + RETRY / × (gỡ).
 */
@Composable
private fun PendingRow(
    p: PendingSend,
    bodyStyle: androidx.compose.ui.text.TextStyle,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val failed = p.state == PendingState.Failed
    TintBox(fillColor = userColor(), fraction = 0.88f, alignEnd = true) {
        SelectionContainer {
            LinkifiedText(
                p.text,
                style = bodyStyle,
                color = if (failed) colors.textPrimary else colors.textMuted,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            if (failed) {
                ChuText("not sent", style = type.labelSmall, color = colors.error)
                Spacer(Modifier.width(8.dp))
                KohiCompactAction(label = "RETRY", onClick = onRetry)
                Spacer(Modifier.width(4.dp))
                KohiCompactAction(label = "×", onClick = onDismiss)
            } else {
                ChuText(
                    if (p.state == PendingState.Sending) "sending…" else "queued",
                    style = type.labelSmall,
                    color = colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun UserRow(m: ChatMessage, bodyStyle: androidx.compose.ui.text.TextStyle) {
    val colors = ChuColors.current
    // Ghi chú máy (ảnh, file đính, ngắt lượt) — xem userNoteLabel.
    val note = userNoteLabel(m.text)
    if (note != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            ChuText(
                note,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = ChuTypography.current.labelSmall,
                color = colors.textMuted,
                modifier = Modifier
                    .border(1.dp, colors.border, BoxShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        return
    }
    // ② + tint (user chốt 18/9): hộp TÔ MÀU không viền — accent 12%, lề phải, bo 4dp,
    // không tem tên (tin của anh luôn là của anh vì ở bên phải), giờ góc dưới phải.
    // Nền bọt của anh = màu riêng xa cả ba họ agent, tối để chữ dễ đọc (user 22/9), không còn
    // accent vàng dễ lẫn với sắc Claude ngả vàng.
    TintBox(fillColor = userColor(), fraction = 0.88f, alignEnd = true) {
        SelectionContainer {
            LinkifiedText(m.text, style = bodyStyle, color = colors.textPrimary, modifier = Modifier.fillMaxWidth())
        }
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            TimeStamp(m.ts)
        }
    }
    ChatMediaStrip(m.text, Modifier.padding(top = 4.dp))
}

@Composable
private fun AssistantRow(m: ChatMessage, textSize: TextUnit, tone: ChatTone?, bubbleColor: androidx.compose.ui.graphics.Color) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val clipboard = LocalClipboardManager.current
    var copied by remember(m.key) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(bottom = 3.dp),
        ) {
            ChuText("●", style = type.labelSmall, color = bubbleColor)
            Spacer(Modifier.width(5.dp))
            TimeStamp(m.ts, color = tone?.meta ?: colors.textMuted)
            Spacer(Modifier.weight(1f))
            ChuText(
                if (copied) "✓" else "COPY",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (copied) colors.success else (tone?.meta ?: colors.textMuted),
                modifier = Modifier
                    .noRippleClickable {
                        val full = (m.paras + m.text).filter { it.isNotBlank() }.joinToString("\n\n")
                        clipboard.setText(AnnotatedString(full))
                        copied = true
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        TintBox(fillColor = bubbleColor.copy(alpha = 0.10f)) {
            ParasFold(m.key, m.paras, textSize, tone)
            SelectionContainer {
                MiniMarkdownText(stripStepMarker(m.text), fontSize = textSize, tone = tone)
            }
            ChatMediaStrip(m.text, Modifier.padding(top = 6.dp))
        }
    }
}

/**
 * Khối tô màu KHÔNG viền (kiểu 2 + tint, duyệt 18/9): nền là màu nhận diện
 * (agent = 10% màu của nó, anh = 12% accent), bo 4dp, tem nằm ngoài trên đầu.
 * Dùng chung chat + timeline.
 */
@Composable
internal fun TintBox(
    fillColor: androidx.compose.ui.graphics.Color,
    fraction: Float = 1f,
    alignEnd: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            Modifier
                .fillMaxWidth(fraction)
                .background(fillColor, BoxShape)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            content = content,
        )
    }
}

/**
 * DSH mở mỗi bước bằng "⏵ " (dòng tiến độ của TUI). Font mono không có glyph này nên
 * nó rơi sang font ký hiệu có khoảng đệm trái lớn: dòng đầu bị đẩy vào, dòng gãy sau
 * dính lề — đoạn văn lởm chởm (render thật 27/10). Trong chat mỗi bước đã là một đoạn
 * riêng, marker không thêm thông tin.
 */
internal fun stripStepMarker(text: String): String =
    text.trimStart().removePrefix("\u23F5").trimStart()

/** Bo góc khối tint — thống nhất theo ChuShapes.Tag (4dp). */
internal val BoxShape = ChuShapes.Tag

/**
 * "· N earlier" — các đoạn dẫn trước của cùng lượt (mục 5, duyệt 17/9). Mặc định
 * bubble chỉ giữ đoạn CUỐI (thứ thật sự còn giá trị đọc); chạm một lần để mở ngược
 * các đoạn đó ngay trên. Dùng chung cho cả màn CHAT và DÒNG THỜI GIAN.
 */
@Composable
internal fun ParasFold(key: String, paras: List<String>, textSize: TextUnit, tone: ChatTone?) {
    if (paras.isEmpty()) return
    val colors = ChuColors.current
    val type = ChuTypography.current
    // 23/10 (user: "chat không load được phản hồi"): DSH ghi MỖI tool-call là một
    // assistant/message, nên một lượt dài thành 40–50 đoạn và tất cả bị gộp vào đây,
    // chỉ còn đoạn cuối hiện ra. Đo trên /chat thật của một session: 50 message ->
    // 3 bubble, 49 đoạn nằm sau nút "earlier" đóng sẵn — người đọc thấy như mất phản
    // hồi. Trên ngưỡng này thì MỞ SẴN: gộp vẫn giữ được nhịp đọc khi lượt ngắn, còn
    // lượt dài thì nội dung phải hiện, không bắt người dùng đi tìm.
    val autoOpen = paras.size >= AUTO_OPEN_PARAS
    var open by remember(key) { mutableStateOf(autoOpen) }
    var userToggled by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key, autoOpen) {
        if (autoOpen && !userToggled) open = true
    }
    ChuText(
        text = if (open) "▴ ${paras.size} earlier" else "· ${paras.size} earlier ▾",
        style = type.labelSmall,
        color = if (autoOpen) colors.textSecondary else colors.textMuted,
        modifier = Modifier
            .noRippleClickable { userToggled = true; open = !open }
            .padding(vertical = 8.dp, horizontal = 2.dp),
    )
    if (open) {
        SelectionContainer {
            Column {
                paras.forEach { MiniMarkdownText(stripStepMarker(it), fontSize = textSize, tone = tone) }
            }
        }
    }
}

/**
 * Số đoạn dẫn trước mà từ đó nội dung mở sẵn. 6 là ngưỡng thực dụng: dưới đó là
 * "một lượt có vài bước" (gộp lại đọc gọn hơn), trên đó là "một lượt dài" — giấu đi
 * thì thành mất phản hồi.
 */
private const val AUTO_OPEN_PARAS = 6

/**
 * Một lần gọi tool — mục 4 (duyệt 17/9): tool THÀNH CÔNG chỉ còn một dòng nhỏ
 * `⚙ ✓ tên`, mô tả/kết quả ẩn cho tới khi chạm; tool LỖI nổi bật màu đỏ và hiện
 * mô tả luôn vì đó là thứ cần đọc ngay. (Mặc định qsrv lọc hết tool — dòng này
 * chỉ xuất hiện khi bật `tools=true`.)
 */
@Composable
private fun ToolRow(m: ChatMessage, tone: ChatTone?) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    var open by remember(m.key) { mutableStateOf(false) }
    val canOpen = !m.res.isNullOrEmpty() || m.desc.isNotBlank()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 26.dp)
            .then(if (open) Modifier.border(1.dp, colors.border).background(colors.surfaceVariant).padding(6.dp) else Modifier)
            .noRippleClickable(enabled = canOpen) { open = !open }
            .defaultMinSize(minHeight = if (canOpen) 32.dp else 0.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChuText(if (m.err) "└ ⚙ ✕ " else "└ ⚙ ✓ ", style = type.labelSmall, color = if (m.err) colors.error else (tone?.meta ?: colors.textMuted))
            ChuText(
                m.toolName,
                style = type.labelSmall.copy(fontWeight = FontWeight.Medium),
                // Lỗi thì đỏ để nhảy mắt; thành công lùi về chữ mờ vì nó là nhiễu nền.
                color = if (m.err) colors.error else colors.textMuted,
            )
            if (m.desc.isNotBlank() && (open || m.err)) {
                ChuText(
                    " · ${m.desc}",
                    style = type.labelSmall,
                    color = if (m.err) colors.error else (tone?.meta ?: colors.textMuted),
                    maxLines = if (open) 6 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        if (open && canOpen) {
            SelectionContainer {
                ChuText(
                    text = m.res.orEmpty(),
                    style = type.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 40,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (m.resLen > (m.res?.length ?: 0)) {
                ChuText("… ${m.resLen - (m.res?.length ?: 0)} more chars", style = type.labelSmall, color = colors.accentSecondary)
            }
        }
    }
}

/**
 * Dòng tóm tắt một lượt (Paseo turn-collapse): "1 read · 2 edit · 3 shell".
 * Chạm để mở children (các ToolRow đã gom khỏi danh sách chính).
 */
@Composable
private fun TurnSummaryRow(m: ChatMessage, tone: ChatTone?) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    var open by remember(m.key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 26.dp)) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 32.dp)
                .noRippleClickable(enabled = m.children.isNotEmpty()) { open = !open }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChuText(if (open) "▾ " else "▸ ", style = type.labelSmall, color = tone?.meta ?: colors.textMuted)
            ChuText(m.text, style = type.labelSmall, color = tone?.meta ?: colors.textMuted)
        }
        if (open) m.children.forEach { ToolRow(it, tone = tone) }
    }
}

@Composable
private fun TimeStamp(ts: String, color: androidx.compose.ui.graphics.Color? = null) {
    val colors = ChuColors.current
    val label = remember(ts) { chatClock(ts) }
    if (label.isNotEmpty()) {
        ChuText(label, style = ChuTypography.current.labelSmall, color = color ?: colors.textMuted)
    }
}

private const val CHAT_OLDER_LABEL = "15"

private val CLOCK_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val DAY_MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d/M", Locale.US)

/** "2026-09-16T05:04:31.123Z" → "12:04" theo giờ máy; chuỗi lạ thì rỗng. */
internal fun chatClock(ts: String): String {
    val millis = chatTsMillis(ts) ?: return ""
    return runCatching {
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(CLOCK_FMT)
    }.getOrDefault("")
}

/**
 * Giờ ngắn cho hàng HỘI THOẠI (UI G1): "just now" · "12′" · "20:59" (hôm nay) · "3d" ·
 * "16/9". Cùng nguồn ISO UTC với chatClock; chuỗi lạ thì rỗng (không đoán).
 */
internal fun chatWhen(ts: String, now: Long = System.currentTimeMillis()): String {
    val rawMillis = chatTsMillis(ts) ?: return ""
    // Làm tròn xuống giây (khớp hành vi parser cũ) để tuổi không bị hụt 1 phút vì ms lẻ.
    val millis = (rawMillis / 1_000L) * 1_000L
    val age = now - millis
    return when {
        age < 60_000L -> "just now"
        age < 3_600_000L -> "${age / 60_000L}′"
        age < 86_400_000L -> runCatching {
            Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(CLOCK_FMT)
        }.getOrDefault("")
        age < 7 * 86_400_000L -> "${age / 86_400_000L}d"
        else -> runCatching {
            Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DAY_MONTH_FMT)
        }.getOrDefault("")
    }
}


/**
 * "Tin" của anh mà thực ra là ghi chú máy chèn vào transcript (7/11, ảnh chat của user):
 * `[Image: original WxH…]` khi gửi ảnh, `Uploaded file: <tên>\nPath:…` khi đính file qua
 * Paseo, `[Request interrupted by user]` khi ngắt lượt. Trả nhãn gọn để vẽ thành chip, null =
 * tin thật.
 */
private val IMAGE_NOTE = Regex("""^\[Image: original \d+x\d+[^\]]*]$""")
private val UPLOAD_NOTE = Regex("""^Uploaded file: ([^\n]+)\n(?:Path|MIME|Size):""")

internal fun userNoteLabel(text: String): String? {
    val t = text.trim()
    return when {
        IMAGE_NOTE.matches(t) -> "▣ image"
        t == "[Request interrupted by user]" || t == "[Request interrupted by user for tool use]" -> "interrupted"
        else -> UPLOAD_NOTE.find(t)?.let { "▣ " + it.groupValues[1].trim() }
    }
}
