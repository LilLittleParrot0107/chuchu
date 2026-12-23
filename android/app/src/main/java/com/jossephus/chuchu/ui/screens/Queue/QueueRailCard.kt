package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
 * Rail phiên dọc kiểu THẺ có SỌC (7/11, user chọn B2 trong 3 biến thể thẻ): nền thẻ + sọc màu
 * agent bên trái, tên trung tính một dòng, dòng dưới "● done · 00:38". Mọi thẻ CAO BẰNG NHAU —
 * thẻ đang mở không nở thêm câu cuối (user: "kích thước các ô đều bằng nhau"). Dải tab ngang ở
 * màn ngoài dùng cùng KHUNG thẻ này nhưng ruột như tab cũ — chấm trạng thái + tên màu session +
 * chấm tin mới ([compact]; 7/11 user: "cái thẻ thì t duyệt, nma nội dung bên trong giống hiện tại").
 */
@Composable
private fun stateBits(agent: QueueAgent): Triple<String, Color, String> {
    val c = ChuColors.current
    return when (agent.state) {
        AgentState.Blocked -> Triple("●", c.error, "needs you")
        AgentState.Working -> Triple("●", c.accent, "working")
        AgentState.Done -> Triple("○", c.success, "done")
        AgentState.Idle -> Triple("○", c.textMuted, "idle")
        else -> Triple("?", c.warning, agent.word.ifBlank { "?" })
    }
}

@Composable
internal fun RailCard(
    agent: QueueAgent,
    active: Boolean,
    hasNew: Boolean,
    onClick: () -> Unit,
    /** Rail dọc: rộng hết cột; dải tab ngang (màn ngoài) truyền bề rộng cố định. */
    modifier: Modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp),
    /** Dải tab ngang: một dòng "● tên ●" như tab cũ, không dòng trạng thái/giờ. */
    compact: Boolean = false,
) {
    val c = ChuColors.current
    val t = ChuTypography.current
    val k = AgentKind.of(agent.agent).sessionColor(agent.name)
    val stripeColor = if (active) k else k.copy(alpha = 0.35f)
    Row(
        modifier
            .clip(BoxShape)
            .background(if (active) c.surface else c.surfaceVariant.copy(alpha = 0.55f), BoxShape)
            .drawBehind { drawRect(color = stripeColor, size = Size(3.dp.toPx(), size.height)) }
            .padding(start = 3.dp)
            .noRippleClickable(onClick = onClick),
    ) {
        if (compact) {
            Row(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                ChuText(runtimeDot(agent), style = t.labelSmall, color = sessionStatusColor(agent))
                Spacer(Modifier.width(6.dp))
                ChuText(
                    cleanSessionName(agent.name),
                    style = t.label,
                    // Như tab cũ (30/9): tên luôn màu session, chưa mở thì nhạt.
                    color = if (active) k else k.copy(alpha = 0.45f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hasNew) {
                    Spacer(Modifier.width(5.dp))
                    ChuText("●", style = t.labelSmall.copy(fontSize = 7.5.sp), color = c.accent)
                }
            }
            return@Row
        }
        val (dot, dotColor, word) = stateBits(agent)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)) {
            ChuText(
                cleanSessionName(agent.name),
                style = t.label.copy(fontWeight = if (active || hasNew) FontWeight.Bold else FontWeight.Normal),
                // Chưa đọc = tên sáng + đậm (thay cho chấm cam "tin mới" cũ).
                color = if (active || hasNew) c.textPrimary else c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChuText("$dot $word", style = t.labelSmall, color = dotColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val age = chatWhen(agent.previewTs)
                if (age.isNotBlank()) ChuText(" · $age", style = t.labelSmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Chân rail = thông tin repo của phiên đang mở (7/11, user: "các cái như git branch, thay đổi
 * các thứ" — như khối workspace của Paseo). Nhánh, lệch với upstream, thay đổi chưa commit
 * (chạm = mở sheet CHANGES), commit cuối. Thư mục không phải git thì không vẽ gì.
 */
@Composable
internal fun RailWorkspace(diff: WorkspaceDiff?, onOpenDiff: () -> Unit) {
    if (diff == null) return
    val c = ChuColors.current
    val t = ChuTypography.current
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border.copy(alpha = CHU_HAIRLINE_ALPHA)))
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            // Không dùng "⎇": font mono của app không có glyph đó (vẽ ra méo).
            ChuText("BRANCH", style = t.labelSmall, color = c.textMuted)
            ChuText(
                diff.branch.ifBlank { "detached" },
                style = t.label.copy(fontWeight = FontWeight.Bold),
                color = c.accent,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (diff.upstream.isNotBlank()) {
                Row(Modifier.padding(top = 2.dp)) {
                    val a = diff.ahead ?: 0
                    val b = diff.behind ?: 0
                    ChuText("↑$a", style = t.labelSmall, color = if (a > 0) c.warning else c.textMuted)
                    ChuText(" ↓$b", style = t.labelSmall, color = if (b > 0) c.warning else c.textMuted)
                    ChuText(" " + diff.upstream.substringBefore('/'), style = t.labelSmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                ChuText("no upstream", style = t.labelSmall, color = c.textMuted, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.height(8.dp))
            // Thay đổi chưa commit — chạm mở sheet CHANGES.
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(c.surface.copy(alpha = 0.55f), BoxShape)
                    .noRippleClickable(enabled = !diff.isEmpty, onClick = onOpenDiff)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                if (diff.isEmpty) {
                    ChuText("clean", style = t.labelSmall, color = c.success)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CountText(diff.add, diff.del)
                        Spacer(Modifier.weight(1f))
                        ChuText("›", style = t.label, color = c.textMuted)
                    }
                    val untracked = diff.files.count { it.status == "?" }
                    val parts = buildList {
                        add(if (diff.count == 1) "1 file" else "${diff.count} files")
                        if (diff.staged > 0) add("${diff.staged} staged")
                        if (untracked > 0) add("$untracked new")
                    }
                    ChuText(parts.joinToString(" · "), style = t.labelSmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (diff.lastHash.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row {
                    ChuText(diff.lastHash, style = t.labelSmall, color = c.accentSecondary)
                    val age = commitAge(diff.lastTs)
                    if (age.isNotBlank()) ChuText(" · $age", style = t.labelSmall, color = c.textMuted)
                }
                ChuText(diff.lastSubject, style = t.labelSmall, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Tuổi commit gọn: 5m / 3h / 2d / 7/11. */
internal fun commitAge(ts: Long, now: Long = System.currentTimeMillis() / 1000): String {
    if (ts <= 0) return ""
    val s = now - ts
    return when {
        s < 3600 -> "${maxOf(1, s / 60)}m"
        s < 86_400 -> "${s / 3600}h"
        s < 7 * 86_400 -> "${s / 86_400}d"
        else -> java.text.SimpleDateFormat("d/M", java.util.Locale.US).format(java.util.Date(ts * 1000))
    }
}
