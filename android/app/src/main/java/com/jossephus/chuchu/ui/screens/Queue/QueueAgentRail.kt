package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.theme.AgentKind
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.sessionColor

/**
 * Dải chuyển agent NGAY TRONG CHAT (28/9): đang đọc một phiên vẫn nhảy sang
 * phiên khác mà không cần back ra HỘI THOẠI. Cảm hứng từ tab browser.
 *
 * Màn hẹp: hàng ngang cuộn được, đặt ngay TRÊN dải machine (dưới vùng chat,
 * trên machine + composer). Màn rộng (máy gập mở, ≥ 600dp): cùng dải đó xoay
 * dọc TRÁI full-height, kiểu KohiSideRail. 7/11: cả hai chiều dùng khung thẻ B2
 * (QueueRailCard.kt, sọc màu agent); dọc có dòng "● done · giờ", ngang giữ ruột tab cũ.
 */
internal enum class AgentRailOrientation { Horizontal, Vertical }

/** Rộng mỗi tab ngang — CỐ ĐỊNH cho mọi phiên (28/9, user: không show hết tên,
 *  tab nào cũng bằng nhau kiểu browser tab); tên dài tự cắt … . 29/9: 112 → 140
 *  cho thấy thêm tên. */
private val RAIL_TAB_WIDTH = 146.dp   // 7/11: +6 bù lề thẻ + sọc, chỗ cho tên như tab cũ

@Composable
internal fun QueueAgentRail(
    agents: List<QueueAgent>,
    currentPane: String?,
    chatSeen: Map<String, String>,
    onSwitch: (String) -> Unit,
    orientation: AgentRailOrientation,
    modifier: Modifier = Modifier,
) {
    if (agents.isEmpty()) return
    val listState = rememberLazyListState()
    // Animation đưa tab đang mở về MÉP TRÁI (dệt theo prototype đã duyệt 29/9):
    // mượt thay vì giật như scrollToItem cũ. Chạy khi đổi tab HOẶC khi tab đổi vị
    // trí trong list (reorder) — key gồm cả thứ tự panes. Tab đang mở mà đã hiện
    // rõ thì animate cũng chỉ trượt nhẹ (hoặc đứng yên nếu đã ở mép).
    val orderKey = agents.joinToString { it.pane }
    LaunchedEffect(currentPane, orderKey) {
        val idx = agents.indexOfFirst { it.pane == currentPane }
        if (idx >= 0) listState.animateScrollToItem(idx)
    }
    when (orientation) {
        AgentRailOrientation.Horizontal -> LazyRow(
            modifier = modifier.fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 7/11: cùng thẻ B2 với rail dọc — rộng bằng nhau, không vạch ngăn.
            itemsIndexed(agents, key = { _, a -> a.pane }) { _, agent ->
                RailCard(
                    agent = agent,
                    active = agent.pane == currentPane,
                    hasNew = agent.chatRev != null && agent.chatRev != chatSeen[agent.pane],
                    onClick = { if (agent.pane != currentPane) onSwitch(agent.pane) },
                    modifier = Modifier.width(RAIL_TAB_WIDTH).padding(horizontal = 3.dp, vertical = 6.dp),
                    compact = true,
                )
            }
        }
        AgentRailOrientation.Vertical -> LazyColumn(
            modifier = modifier,
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            // 7/11 (user: "thanh tab bên trái rất xấu"): bỏ vạch kẻ giữa hàng — hàng tách bằng
            // khoảng trống 2dp, hàng đang mở đã có nền + vạch nhấn trái.
            // 7/11: thẻ phiên (B) — xem QueueRailCard.kt.
            itemsIndexed(agents, key = { _, a -> a.pane }) { _, agent ->
                RailCard(
                    agent = agent,
                    active = agent.pane == currentPane,
                    hasNew = agent.chatRev != null && agent.chatRev != chatSeen[agent.pane],
                    onClick = { if (agent.pane != currentPane) onSwitch(agent.pane) },
                )
            }
        }
    }
}

