package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import com.jossephus.chuchu.ui.layout.windowSizeOf
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.service.acp.keeperIdFromPane
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.components.LinkifiedText
import com.jossephus.chuchu.ui.components.MiniMarkdownText
import com.jossephus.chuchu.ui.theme.AgentKind
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChatTone
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.chatTone
import com.jossephus.chuchu.ui.theme.sessionColor
import com.jossephus.chuchu.ui.theme.userColor

internal const val ALL_AGENTS = "ALL"

/**
 * Preview HỘI THOẠI là một dòng chữ trơn: lột `**` và backtick cho đọc trôi (học
 * từ prototype sleek terminal, user 17/9). Bản đầy đủ có markdown đã nằm trong
 * thread khi mở — hàng danh sách chỉ cần nội dung, không cần cú pháp.
 */
internal fun stripPreviewMarkdown(text: String): String =
    stripStepMarker(text.replace("**", "").replace("`", "").replace('\n', ' ').trim())

/**
 * Dot chi the hien RUNTIME STATUS cua agent — tuyet doi khong dung de bieu thi
 * selection (selection = background + border + cursor '>' ben trai). Truoc day
 * glyph server ('●' cho working, '·' cho idle) lam agent dang chay nhin giong
 * dang duoc chon.
 */
internal fun runtimeDot(agent: QueueAgent): String = when (agent.state) {
    // Kẹt/chờ duyệt = chấm ĐỎ như sidebar herdr (user chốt 21/9), không còn tam giác vàng.
    AgentState.Working, AgentState.Blocked -> "●"
    AgentState.Idle, AgentState.Done -> "○"
    else -> agent.glyph.ifBlank { "?" }   // unsure '?' giữ nguyên
}

/** Ba trang của Queue (25/9, user: "mang bảng usage/machine ra riêng"): HỘI THOẠI (trái, mặc định) ↔ FILES = file portal dufs ↔ MACHINE = bảng usage/machine. */
enum class QueueMode { Threads, Files, Machine }

@Composable
internal fun QueueModeSwitch(
    mode: QueueMode,
    threadsCount: Int,
    onSelect: (QueueMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            // User 25/9: bỏ hairline chân hàng tab ("khe trắng" dưới hàng tab) —
            // nền tab liền một tấm với nội dung, không nét kẻ phân cách.
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        QueueModeTab(
            label = "CONVERSATIONS",
            meta = threadsCount.toString(),
            active = mode == QueueMode.Threads,
            onClick = { onSelect(QueueMode.Threads) },
        )
        QueueModeTab(
            label = "FILES",
            meta = null,
            active = mode == QueueMode.Files,
            onClick = { onSelect(QueueMode.Files) },
        )
        QueueModeTab(
            label = "MACHINE",
            meta = null,
            active = mode == QueueMode.Machine,
            onClick = { onSelect(QueueMode.Machine) },
        )
    }
}

/**
 * Tab kiểu con trỏ CLI (học từ prototype queue-sleek-terminal, user 17/9): không
 * hộp viền kín, tab đang mở đánh dấu bằng '›' + accent + đậm. Tab kia vẫn giữ
 * đúng một ô cho '›' (vẽ trong suốt) để đổi chế độ không nhảy ngang chữ.
 */
@Composable
private fun QueueModeTab(
    label: String,
    meta: String?,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    Row(
        modifier = Modifier.noRippleClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Tab to hơn labelSmall (user chốt 17/9: "tăng kích thước timeline vs
        // conversations") — 13sp, vẫn giữ dáng con trỏ CLI.
        ChuText("›", style = type.label, color = if (active) colors.accent else Color.Transparent)
        Spacer(Modifier.width(4.dp))
        ChuText(
            label,
            style = type.label.copy(
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = 0.6.sp,
            ),
            color = if (active) colors.accent else colors.textMuted,
        )
        if (meta != null) {
            Spacer(Modifier.width(5.dp))
            ChuText(
                meta,
                style = type.label,
                color = if (active) colors.accent else colors.textMuted.copy(alpha = 0.6f),
            )
        }
    }
}

/**
 * Chấm trạng thái một session (user chốt 17/9: "để cho t mấy chấm show status thanh lịch"):
 * đỏ/vàng khi CẦN ANH, accent khi đang chạy, xanh khi vừa xong, xám khi rảnh — thay hẳn
 * các tag chữ "new"/"N waiting" rẻ tiền.
 */
@Composable
internal fun sessionStatusColor(agent: QueueAgent): Color {
    val colors = ChuColors.current
    return when (agent.state) {
        AgentState.Blocked -> colors.error      // đỏ, khớp herdr
        AgentState.Working -> colors.accent
        else -> agent.tone.color()
    }
}

/**
 * HỘI THOẠI (G1, gọn lại 17/9): danh sách session như hàng đợi thật — việc cần anh lên
 * đầu (thứ tự đã sắp từ /state), một chấm trạng thái + một dòng xem trước; chạm = mở thread.
 */
@Composable
internal fun QueueConversationList(
    agents: List<QueueAgent>,
    selectedPane: String,
    chatSeen: Map<String, String>,
    onOpenChat: (String) -> Unit,
    onSelect: (String) -> Unit,
    /** Dải "+ NEW SESSION" đầu danh sách (23/9): mở tấm trượt chọn agent · thư mục · lệnh. */
    onNewSession: () -> Unit = {},
    onKillAcpSession: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val newSession: @Composable () -> Unit = {
        // Cùng khuôn một hàng phiên (rãnh 22 + khối) nhưng viền đứt accent, không nền — không nhầm là phiên.
        Row(modifier = Modifier.fillMaxWidth().noRippleClickable(onClick = onNewSession), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(22.dp))
            Row(
                modifier = Modifier
                    .weight(1f)
                    .dashedBorder(colors.accent.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 27/10: bỏ chú thích "agent · folder · prompt" — tấm trượt mở ra đã hỏi
                // đúng ba thứ đó, đọc trước ở đây không giúp gì.
                ChuText("+ NEW SESSION", style = type.label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = colors.accent)
            }
        }
    }
    val empty: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
            ChuText("NO AGENTS FOUND · CHECK HERDR/QSRV", style = type.labelSmall, color = colors.textMuted)
        }
    }
    val onTap: (QueueAgent) -> Unit = { agent ->
        // Có transcript hoặc là phiên ACP keeper thì chạm là mở thread; chưa có thì chỉ chọn.
        if (agent.chatRev != null || keeperIdFromPane(agent.pane) != null) onOpenChat(agent.pane) else onSelect(agent.pane)
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        // 27/10 (foldable, user chọn PA B): màn trong 676dp mỗi thẻ phiên kéo 600dp mà
        // chỉ có hai dòng chữ, nửa dưới màn trống. Rộng ≥ 600dp → lưới hai cột thẻ,
        // câu cuối được hai dòng. Màn ngoài giữ một cột như cũ.
        val wide = windowSizeOf(maxWidth).isAtLeastMedium
        if (wide) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "new-session", span = { GridItemSpan(maxLineSpan) }) { newSession() }
                if (agents.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { empty() }
                items(agents, key = QueueAgent::pane) { agent ->
                    val hasNew = agent.chatRev != null && agent.chatRev != chatSeen[agent.pane]
                    val keeperId = keeperIdFromPane(agent.pane)
                    ConversationItem(
                        agent = agent,
                        hasNew = hasNew,
                        onClick = { onTap(agent) },
                        onKill = if (keeperId != null && onKillAcpSession != null) {
                            { onKillAcpSession(keeperId) }
                        } else null,
                        modifier = Modifier.fillMaxHeight(),
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "new-session") { newSession() }
                if (agents.isEmpty()) item(key = "empty") { empty() }
                items(agents, key = QueueAgent::pane) { agent ->
                    val hasNew = agent.chatRev != null && agent.chatRev != chatSeen[agent.pane]
                    val keeperId = keeperIdFromPane(agent.pane)
                    ConversationItem(
                        agent = agent,
                        hasNew = hasNew,
                        onClick = { onTap(agent) },
                        onKill = if (keeperId != null && onKillAcpSession != null) {
                            { onKillAcpSession(keeperId) }
                        } else null,
                    )
                }
            }
        }
    }
}

/** Một phiên trong HỘI THOẠI: rãnh glyph trạng thái + khối tint màu agent (tên · giờ · câu cuối). */
@Composable
private fun ConversationItem(
    agent: QueueAgent,
    hasNew: Boolean,
    onClick: () -> Unit,
    onKill: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    // ③ Gutter Rail + Tint Strip (chốt 18/9): Cột gutter 22dp căn thẳng glyph;
    // thân phải là TintStrip bo 4dp (10% màu agent) đồng bộ với TintBox của Chat.
    // TUYỆT ĐỐI KHÔNG làm sáng vàng cho session đã truy cập và back ra.
    val kColor = AgentKind.of(agent.agent).sessionColor(agent.name)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .noRippleClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Rãnh Gutter 22dp: căn giữa glyph runtime (●/○/▲), mắt quét thẳng trục
        ChuText(
            runtimeDot(agent),
            style = type.labelSmall.copy(textAlign = TextAlign.Center),
            color = sessionStatusColor(agent),
            modifier = Modifier.width(22.dp),
        )
        // Thân TintStrip: Khối bo 4dp không viền, nền 10% màu agent (khớp TintBox của Chat)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(kColor.copy(alpha = 0.10f), BoxShape)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            // 28/10 (user): tên hai dòng + câu cuối một dòng, như rail khi chat ở màn gập.
            // 1/11 (user: "tên 1 dòng thì trống ở giữa"): thẻ luôn đủ 3 dòng — tên ngắn
            // thì câu cuối lấy dòng thứ hai. label và bodySmall cùng lineHeight 18sp nên
            // mọi thẻ vẫn cao bằng nhau. Đo tên NGAY trong lượt dàn bố cục (subcompose)
            // chứ không qua state — state trễ một frame, thẻ chớp 4 dòng rồi mới co lại.
            val preview = agent.preview.ifBlank {
                if (agent.chatRev != null) "no messages yet" else "no transcript"
            }
            SubcomposeLayout { constraints ->
                val loose = constraints.copy(minHeight = 0)
                var titleLines = 1
                val head = subcompose("head") {
                    Row(verticalAlignment = Alignment.Top) {
                        ChuText(
                            // 1B (duyệt preview 16/10): tên phiên sạch — hết "OC |" lặp.
                            cleanSessionName(agent.name),
                            style = type.label.copy(fontWeight = FontWeight.Bold),
                            color = kColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                            onTextLayout = { titleLines = it.lineCount.coerceIn(1, 2) },
                        )
                        if (hasNew) {
                            Spacer(Modifier.width(6.dp))
                            ChuText("●", style = type.labelSmall.copy(fontSize = 7.5.sp), color = colors.accent)
                        }
                        Spacer(Modifier.width(8.dp))
                        ChuText(
                            chatWhen(agent.previewTs),
                            style = type.labelSmall.copy(textAlign = TextAlign.End),
                            color = colors.textSecondary,
                            maxLines = 1,
                        )
                        if (onKill != null) {
                            Spacer(Modifier.width(6.dp))
                            ChuText(
                                "×",
                                style = type.label.copy(fontWeight = FontWeight.Bold),
                                color = colors.textMuted,
                                maxLines = 1,
                                modifier = Modifier
                                    .noRippleClickable(onClick = onKill)
                                    .padding(horizontal = 4.dp),
                            )
                        }
                    }
                }.map { it.measure(loose) }
                val lines = 3 - titleLines
                val body = subcompose("body") {
                    ChuText(
                        stripPreviewMarkdown(preview),
                        style = type.bodySmall,
                        color = colors.textPrimary.copy(alpha = 0.88f),
                        maxLines = lines,
                        minLines = lines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }.map { it.measure(loose) }
                val headH = head.maxOfOrNull { it.height } ?: 0
                val h = headH + (body.maxOfOrNull { it.height } ?: 0)
                layout(constraints.maxWidth, h.coerceIn(constraints.minHeight, constraints.maxHeight)) {
                    head.forEach { it.placeRelative(0, 0) }
                    body.forEach { it.placeRelative(0, headH) }
                }
            }
        }
    }
}

/**
 * Composer mot dong gan nhu terminal prompt: recipient + '>' va o nhap nam trong
 * CUNG khung, nut send o ben phai trong khung do — bo cuc rieng le lam input
 * cao loi, nut SEND chiem block rieng va dau '>' tach khoi input.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun QueueComposer(
    value: String,
    onValueChange: (String) -> Unit,
    agent: QueueAgent?,
    sending: Boolean,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusChanged: (Boolean) -> Unit = {},
    /** Màn CHAT truyền "Reply to <agent>…"; null = "Describe the task…" như cũ. */
    placeholder: String? = null,
    sendLabel: String = "[SEND]",
    /** Màn CHAT truyền false — bỏ "@agent" trong ô gõ; placeholder đã nói rõ người nhận. */
    showAgentMention: Boolean = true,
    /** Thẻ NEEDS YOU chọn "Type something" → xin focus ô gõ để trả lời ngay (21/9). */
    focusRequester: FocusRequester? = null,
    /** Nút đứng GIỮA ô gõ và nút gửi (màn CHAT: ⊕ đính file). null = không có. */
    trailing: (@Composable () -> Unit)? = null,
    /** Cho phép bấm SEND khi không có chữ nhưng đã đính ảnh ACP. */
    hasAttachments: Boolean = false,
    /** Nhấn giữ nút SEND (màn CHAT: kích hoạt nhập giọng nói). */
    onLongClickSend: (() -> Unit)? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val canSend = agent != null && (value.isNotBlank() || hasAttachments) && !sending
    val inputShape = RoundedCornerShape(6.dp)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    // Màn CHAT bỏ "@agent": placeholder "Reply to <phiên>…" đã nói rõ người nhận,
    // tránh lặp "@OC | Đọc r… › Reply to OC | Đọc repo…".
    // 26/10: một nguồn ngưỡng duy nhất (xem ui/layout/WindowSize.kt).
        val wide = windowSizeOf(maxWidth).isAtLeastMedium
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Học từ prototype sleek terminal: composer là MỘT lớp — nền theme +
            // hairline, chỉ còn đúng một khung nhập có viền; bỏ dải surface đậm
            // từng làm "hộp trong hộp".
            .background(colors.background)
            .drawBehind {
                val stroke = 1.dp.toPx()
                drawLine(
                    colors.border.copy(alpha = CHU_HAIRLINE_ALPHA),
                    Offset(0f, stroke / 2),
                    Offset(size.width, stroke / 2),
                    stroke,
                )
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                // 23/10 (user: "thanh chat và nút send lệch chiều rộng"): khung gõ
                // cao 56dp trong khi nút SEND chỉ minHeight 34dp, nên hai thứ nằm
                // cạnh nhau mà lệch hẳn một khoảng dọc. Cho khung bằng đúng chiều cao
                // nút (34dp) để thành MỘT hàng thẳng; khi gõ nhiều dòng khung vẫn tự
                // cao lên vì đây là defaultMinSize, không phải height cứng.
                .defaultMinSize(minHeight = 34.dp)
                .clip(inputShape)
                .background(colors.surfaceVariant, inputShape)
                .border(1.dp, if (canSend) colors.accent.copy(alpha = 0.45f) else colors.border, inputShape)
                .padding(horizontal = 10.dp, vertical = 2.dp),
            // 23/10 (user: "không thấy snippet" — ô soạn khuất chữ): CenterVertically
            // + maxLines=4 trong khung chỉ minHeight 56dp làm dòng 1 và 4 bị đẩy ra
            // ngoài khung khi chữ xuống 3–4 dòng (4 dòng cần 80dp chữ + 10dp đệm).
            // Căn TOP để dòng đầu luôn nằm trong khung; chiều cao Row tự lớn theo nội
            // dung vì đây là Row trong Column không bị ép.
            // Căn theo chiều dọc của TỪNG item không còn phù hợp: ô chữ cần chiếm hết
            // chiều cao khung và tự căn nội dung bên trong, còn nút/attachment căn giữa.
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (wide && showAgentMention) agent?.let {
                ChuText(
                    "@${it.name}",
                    style = type.label,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 110.dp),
                )
            }
            ChuText("›", style = type.headline, color = if (canSend) colors.accent else colors.textMuted)
            // Đa dòng như qq: gõ dài thì text WRAP để luôn nhìn thấy toàn bộ,
            // tối đa 4 dòng rồi mới cuộn bên trong. Trước đây singleLine khiến
            // đoạn dài trôi ngang khỏi màn — "typing không thấy snippet".
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = false,
                maxLines = 4,
                textStyle = type.body.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accent),
                // Enter = xuống dòng. Gửi bằng nút SEND để soạn được nhiều dòng
                // bằng bàn phím mềm (trước đây Enter gửi luôn, maxLines=4 vô dụng).
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                modifier = Modifier.weight(1f)
                    // đệm dọc 2dp: khung cao 34dp, 1 dòng chữ ~20sp + 2+2 đệm + 2+2
                    // của khung = 28dp, vừa trong 34. Nhiều dòng thì khung tự cao.
                    .padding(vertical = 2.dp)
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    // Chạm vào ô gõ = bàn phím sắp chiếm nửa màn -> panel máy
                    // phải hạ xuống, không thì nó chắn mất chỗ gõ (user 3/9).
                    .onFocusChanged { onFocusChanged(it.isFocused) },
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) {
                            ChuText(
                                agent?.let { placeholder ?: "Describe the task…" } ?: "Pick an agent first…",
                                style = type.body,
                                color = colors.disabledText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            )
        }
        Spacer(Modifier.width(6.dp))
        if (trailing != null) {
            trailing()
            Spacer(Modifier.width(2.dp))
        }
        // Send la hanh dong van ban trong terminal, KHONG phai block rieng;
        // disabled thi moi mo di chu khong bien thanh nut "co ve bi liet".
        val canLongClickVoice = !sending && onLongClickSend != null
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 34.dp)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = if (canSend) LocalIndication.current else null,
                    enabled = canSend || canLongClickVoice,
                    role = Role.Button,
                    onLongClickLabel = if (canLongClickVoice) "Voice input" else null,
                    onClick = { if (canSend) onSend() },
                    onLongClick = if (canLongClickVoice) onLongClickSend else null,
                )
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            ChuText(
                if (sending) "[…]" else sendLabel,
                style = type.label.copy(fontWeight = FontWeight.Bold),
                color = when {
                    sending -> colors.textMuted
                    canSend -> colors.accent
                    else -> colors.disabledText
                },
            )
        }
    }
    }
}
