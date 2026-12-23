package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiSectionBand
import com.jossephus.chuchu.ui.components.KohiSelectableRow
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography

/**
 * Chip ◆ model đứng cuối hàng meta phòng chat (opencode + agy) — dùng chung màn
 * CHAT đầy đủ và bubble. Nhãn: tên model đang dùng (kèm #variant nếu có); chưa
 * nạp xong thì "◆ …" / "◆ model".
 */
@Composable
internal fun AgentModelChip(
    state: ModelsUiState?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val cur = state?.current
    val label = when {
        cur != null -> "◆ ${cur.display}"
        state?.loading == true -> "◆ …"
        else -> "◆ model"
    }
    ChuButton(
        onClick = onClick,
        modifier = modifier,
        variant = ChuButtonVariant.Ghost,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
        minHeight = 34.dp,
    ) {
        ChuText(
            label,
            style = ChuTypography.current.labelSmall,
            color = if (cur != null) colors.textSecondary else colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Tấm chọn model dùng chung cho chat (opencode qua API, agy qua `/model <slug>`).
 * Mỗi model một hàng; model có variant (reasoning effort) hiện hàng chip [LOW]
 * [HIGH] [MAX] ngay dưới — chạm chip là đổi luôn. Tấm giữ mở để chỉnh tiếp.
 */
@Composable
internal fun AgentModelSheet(
    state: ModelsUiState?,
    title: String,
    onReload: () -> Unit,
    onPick: (providerID: String, id: String, variant: String?) -> Unit,
) {
    val loading = state?.loading == true
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.88f)
            .imePadding()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KohiSectionBand(
            label = "MODEL",
            meta = title,
            trailing = {
                KohiCompactAction(
                    label = if (loading) "SYNCING…" else "SYNC",
                    enabled = !loading,
                    minHeight = 32.dp,
                    onClick = onReload,
                )
            },
        )
        AgentModelList(
            state = state,
            current = state?.current,
            onPick = onPick,
            onRetry = onReload,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
    }
}

/**
 * Danh sách model + ô lọc + nhóm provider. Dùng chung trong tấm chat và màn hình
 * chọn model của NEW SESSION. Caller truyền modifier có chiều cao hữu hạn.
 */
@Composable
internal fun AgentModelList(
    state: ModelsUiState?,
    current: AgentModelRef?,
    onPick: (providerID: String, id: String, variant: String?) -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    var query by rememberSaveable(state?.agent) { mutableStateOf("") }
    val all = state?.models.orEmpty()
    val models = remember(all, query) {
        val q = query.trim()
        if (q.isBlank()) all
        else all.filter {
            it.name.contains(q, true) || it.id.contains(q, true) || it.providerID.contains(q, true)
        }
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            state?.error != null && all.isEmpty() -> {
                ChuText(state.error, style = type.bodySmall, color = colors.error)
                if (onRetry != null) KohiCompactAction(label = "RETRY", onClick = onRetry)
            }
            state?.loading == true && all.isEmpty() ->
                ChuText("loading models…", style = type.bodySmall, color = colors.textMuted)
            all.isEmpty() ->
                ChuText("no models", style = type.bodySmall, color = colors.textMuted)
            else -> {
                state?.error?.let { err ->
                    ChuText(err, style = type.bodySmall, color = colors.error, maxLines = 2)
                }
                if (all.size > 12) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ChuTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = "SEARCH",
                            placeholder = "filter model / provider…",
                            singleLine = true,
                            showLabel = false,
                            autoFocus = false,
                            modifier = Modifier.weight(1f),
                        )
                        if (query.isNotEmpty()) {
                            KohiCompactAction(label = "×", minHeight = 36.dp, contentDescription = "Clear filter", onClick = { query = "" })
                        }
                    }
                }
                if (models.isEmpty()) {
                    ChuText("no matching models", style = type.bodySmall, color = colors.textMuted)
                } else {
                    val showProvider = remember(models) { models.any { it.providerID.isNotBlank() } }
                    val headerFlags = remember(models, showProvider) {
                        val seen = HashSet<String>()
                        BooleanArray(models.size).also { flags ->
                            models.forEachIndexed { i, m ->
                                flags[i] = showProvider && seen.add(m.providerID)
                            }
                        }
                    }
                    val providerCount = remember(models) {
                        HashMap<String, Int>().also { c ->
                            models.forEach { c[it.providerID] = (c[it.providerID] ?: 0) + 1 }
                        }
                    }
                    LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        itemsIndexed(models, key = { _, m -> m.providerID + "/" + m.id }) { i, m ->
                            if (headerFlags[i]) {
                                ChuText(
                                    "${m.providerID.uppercase()} · ${providerCount[m.providerID] ?: 0}",
                                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = colors.textMuted,
                                    modifier = Modifier.padding(start = 2.dp, top = 8.dp, bottom = 3.dp),
                                )
                            }
                            val isCur = current != null &&
                                current.providerID == m.providerID && current.id == m.id
                            KohiSelectableRow(
                                selected = isCur,
                                tone = colors.accent,
                                onClick = { onPick(m.providerID, m.id, if (isCur) current?.variant else null) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    ChuText(
                                        m.name,
                                        style = type.label.copy(
                                            fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                                        ),
                                        color = if (isCur) colors.accent else colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (query.isNotBlank() && m.id != m.name) {
                                        ChuText(
                                            m.id,
                                            style = type.labelSmall,
                                            color = colors.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (m.variants.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            m.variants.forEach { v ->
                                                val vCur = isCur && current?.variant == v
                                                ChuText(
                                                    "[${v.uppercase()}]",
                                                    style = type.labelSmall.copy(
                                                        fontWeight = if (vCur) FontWeight.Bold else FontWeight.Normal,
                                                    ),
                                                    color = if (vCur) colors.accent else colors.textSecondary,
                                                    modifier = Modifier
                                                        .noRippleClickable { onPick(m.providerID, m.id, v) }
                                                        .padding(horizontal = 6.dp, vertical = 8.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
