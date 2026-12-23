package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.service.acp.AcpPastSession
import com.jossephus.chuchu.service.acp.acpAgentRoutes
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.components.KohiBottomSheet
import com.jossephus.chuchu.ui.components.KohiCompactAction
import com.jossephus.chuchu.ui.components.KohiSectionBand
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.theme.AgentKind
import com.jossephus.chuchu.ui.theme.CHU_HAIRLINE_ALPHA
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuShapes
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.rosterColor
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Năm con agent qsrv biết mở (POST /launch) — thứ tự như roster. */
private val LAUNCH_AGENTS = listOf("claude", "opencode", "agy", "codex", "dsh")
private val PRIMARY_ACP_IDS = listOf("antigravity_cli", "opencode", "claude", "codex")
private val MODEL_AGENTS = setOf("opencode", "agy")

/**
 * Tấm SESSION (trượt đáy): một chỗ cho cả NEW lẫn RESUME.
 *
 * NEW: agent · thư mục (cwd các phiên đang chạy + lịch sử mở, hoặc gõ tay) · model
 * (opencode/agy, tuỳ chọn) · lệnh đầu (tuỳ chọn) → START. qsrv mở tab herdr, chạy
 * agent (opencode/agy resume/mở đúng session id), gửi lệnh khi sẵn sàng.
 *
 * RESUME: danh sách session cũ opencode + agy (qsrv /sessions), mới nhất trước —
 * chạm là mở lại trong tab mới (hoặc nhảy về pane đang mở nếu session còn sống).
 */
@Composable
internal fun QueueLaunchSheet(
    dirs: List<LaunchDir>,
    sessions: LaunchSessionsState = LaunchSessionsState(),
    models: ModelsUiState? = null,
    onDismiss: () -> Unit,
    onLoadModels: (agent: String, cwd: String) -> Unit = { _, _ -> },
    onLoadSessions: () -> Unit = {},
    onStart: (LaunchRequest) -> Unit,
    acpRoutes: List<String> = emptyList(),
    hostLinkConnected: Boolean = false,
    onStartAcp: (suspend (agentId: String, cwd: String) -> String?)? = null,
    onLoadAcpHistory: (suspend (agentId: String, cwd: String?) -> List<AcpPastSession>)? = null,
    onResumeAcp: (suspend (agentId: String, cwd: String, sessionId: String) -> String?)? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf("new") }
    var useAcp by rememberSaveable { mutableStateOf(onStartAcp != null && hostLinkConnected) }
    var agent by rememberSaveable { mutableStateOf("claude") }
    val acpOptions = remember(acpRoutes) {
        val base = acpAgentRoutes.filter { it.id in PRIMARY_ACP_IDS }
        if (acpRoutes.isEmpty()) base
        else acpAgentRoutes.filter { it.id in acpRoutes }.ifEmpty { base }
    }
    var acpAgent by rememberSaveable { mutableStateOf(acpOptions.firstOrNull()?.id ?: "antigravity_cli") }
    var acpHistory by remember { mutableStateOf<List<AcpPastSession>>(emptyList()) }
    var acpHistoryLoading by remember { mutableStateOf(false) }
    var acpHistoryError by remember { mutableStateOf<String?>(null) }
    var acpHistoryReloadSeq by remember { mutableStateOf(0) }
    var acpBusy by remember { mutableStateOf(false) }
    var lastHistoryAgent by remember { mutableStateOf(acpAgent) }
    LaunchedEffect(acpOptions) {
        if (acpOptions.isNotEmpty() && acpOptions.none { it.id == acpAgent }) {
            acpAgent = acpOptions.first().id
            acpHistory = emptyList()
            acpHistoryError = null
        }
    }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var other by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var modelProvider by rememberSaveable { mutableStateOf("") }
    var modelId by rememberSaveable { mutableStateOf("") }
    var modelVariant by rememberSaveable { mutableStateOf("") }
    var modelLabel by rememberSaveable { mutableStateOf("") }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val cwd = other.trim().ifBlank { picked ?: "" }
    val modelCapable = !useAcp && agent in MODEL_AGENTS
    val resumeAcp = onLoadAcpHistory != null && onResumeAcp != null && (
        useAcp || (hostLinkConnected && sessions.sessions.isEmpty() && sessions.error != null)
    )
    val pickedModel = modelId.takeIf { it.isNotBlank() }?.let {
        AgentModelRef(
            providerID = modelProvider,
            id = it,
            variant = modelVariant.takeIf { v -> v.isNotBlank() },
            label = modelLabel,
        )
    }
    fun clearModel() {
        modelProvider = ""; modelId = ""; modelVariant = ""; modelLabel = ""
    }
    fun selectAcpAgent(id: String) {
        if (acpAgent != id) {
            acpAgent = id
            acpHistory = emptyList()
            acpHistoryError = null
            lastHistoryAgent = id
        }
    }

    // Nạp catalog model cho agent đã chọn (opencode/agy); gõ thư mục thì debounce
    // nhẹ để không bắn request mỗi phím.
    LaunchedEffect(mode, useAcp, agent, cwd) {
        if (mode == "new" && !useAcp && agent in MODEL_AGENTS) {
            delay(250)
            onLoadModels(agent, cwd)
        }
    }
    LaunchedEffect(mode, resumeAcp, acpAgent, onLoadAcpHistory, acpHistoryReloadSeq) {
        val wantAcpHistory = onLoadAcpHistory != null && mode == "resume" && resumeAcp
        if (!wantAcpHistory) {
            acpHistoryLoading = false
            return@LaunchedEffect
        }
        if (lastHistoryAgent != acpAgent) {
            acpHistory = emptyList()
            acpHistoryError = null
            lastHistoryAgent = acpAgent
        }
        acpHistoryLoading = true
        acpHistoryError = null
        try {
            val list = onLoadAcpHistory(acpAgent, null)
            acpHistory = list
            acpHistoryError = null
            acpHistoryLoading = false
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            acpHistory = emptyList()
            acpHistoryError = err.message?.takeIf { it.isNotBlank() } ?: "Failed to load ACP history"
            acpHistoryLoading = false
        }
    }

    val chipShape = ChuShapes.Input
    val hairlineBorder = colors.border.copy(alpha = CHU_HAIRLINE_ALPHA)
    val sheetHeight = if (pickerOpen && modelCapable) 0.86f else if (mode == "resume") 0.86f else 0.76f
    KohiBottomSheet(
        onDismiss = {
            if (pickerOpen && modelCapable) {
                pickerOpen = false
            } else if (!acpBusy) {
                onDismiss()
            }
        },
        dismissible = !acpBusy,
        containerColor = colors.background,
    ) {
        if (pickerOpen && modelCapable) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(sheetHeight)
                    .background(colors.background)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KohiSectionBand(
                    label = "MODEL",
                    meta = agent.uppercase(),
                    containerColor = colors.background,
                    trailing = {
                        KohiCompactAction("BACK", minHeight = 32.dp, onClick = { pickerOpen = false })
                        KohiCompactAction("SYNC", minHeight = 32.dp, onClick = { onLoadModels(agent, cwd) })
                    },
                )
                AgentModelList(
                    state = models?.takeIf { it.agent == agent || it.agent.isBlank() },
                    current = pickedModel ?: models?.takeIf { it.agent == agent }?.current,
                    onPick = { p, id, v ->
                        val m = models?.models?.firstOrNull { it.providerID == p && it.id == id }
                        modelProvider = p
                        modelId = id
                        modelVariant = v.orEmpty()
                        modelLabel = m?.name ?: id
                        pickerOpen = false
                    },
                    onRetry = { onLoadModels(agent, cwd) },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
            return@KohiBottomSheet
        }

        if (mode == "resume") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(sheetHeight)
                    .background(colors.background)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChuText("RESUME", style = type.title.copy(fontWeight = FontWeight.Bold), color = colors.accent)
                    val shownCount = if (resumeAcp) acpHistory.size else sessions.sessions.size
                    if (shownCount > 0) {
                        ChuText("· $shownCount", style = type.labelSmall, color = colors.textMuted)
                    }
                    Spacer(Modifier.weight(1f))
                    KohiCompactAction("SYNC", enabled = !acpBusy, minHeight = 32.dp, onClick = {
                        if (resumeAcp) acpHistoryReloadSeq++ else onLoadSessions()
                    })
                    KohiCompactAction("+ NEW", enabled = !acpBusy, minHeight = 32.dp, onClick = { mode = "new" })
                    KohiCompactAction("CLOSE", enabled = !acpBusy, minHeight = 32.dp, onClick = { if (!acpBusy) onDismiss() })
                }
                if (resumeAcp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        acpOptions.forEach { route ->
                            val on = route.id == acpAgent
                            val badge = when (route.id) {
                                "antigravity_cli" -> "agy"
                                else -> route.id
                            }
                            val tone = AgentKind.of(badge).rosterColor()
                            Row(
                                modifier = Modifier
                                    .background(if (on) colors.accent.copy(alpha = 0.08f) else Color.Transparent, chipShape)
                                    .border(1.dp, if (on) colors.accent else hairlineBorder, chipShape)
                                    .noRippleClickable(enabled = !acpBusy) { selectAcpAgent(route.id) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ChuText("● ", style = type.labelSmall.copy(fontSize = 9.sp), color = tone, maxLines = 1, softWrap = false)
                                ChuText(
                                    route.label,
                                    style = type.label,
                                    color = if (on) colors.textPrimary else colors.textSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    if (!hostLinkConnected) {
                        ChuText(
                            "Host bridge offline — will connect on start",
                            style = type.labelSmall,
                            color = colors.warning,
                        )
                    }
                    when {
                        acpHistoryLoading && acpHistory.isEmpty() ->
                            ChuText("loading sessions…", style = type.bodySmall, color = colors.textMuted)
                        acpHistoryError != null && acpHistory.isEmpty() ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                ChuText(acpHistoryError!!, style = type.bodySmall, color = colors.error)
                                KohiCompactAction("RETRY", enabled = !acpBusy, minHeight = 32.dp, onClick = { acpHistoryReloadSeq++ })
                            }
                        acpHistory.isEmpty() ->
                            ChuText("no saved sessions yet", style = type.bodySmall, color = colors.textMuted)
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        ) {
                            items(acpHistory, key = { "${acpAgent}:${it.sessionId}" }) { past ->
                                val rel = shortSessionCwd(past.cwd)
                                val whenText = if (past.updatedAt > 0L) {
                                    runCatching { chatWhen(Instant.ofEpochMilli(past.updatedAt).toString()) }.getOrDefault("")
                                } else ""
                                val meta = buildString {
                                    if (rel.isNotBlank()) append(rel)
                                    if (whenText.isNotBlank()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(whenText)
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .noRippleClickable(enabled = !acpBusy) {
                                            val targetCwd = past.cwd.ifBlank { cwd.ifBlank { "~" } }
                                            acpBusy = true
                                            scope.launch {
                                                val pane = try {
                                                    onResumeAcp!!(acpAgent, targetCwd, past.sessionId)
                                                } finally {
                                                    acpBusy = false
                                                }
                                                if (pane != null) onDismiss()
                                            }
                                        },
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp, vertical = 9.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        ChuText(
                                            past.title.ifBlank { past.sessionId.take(12) },
                                            style = type.label.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (acpBusy) colors.textMuted else colors.textPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (meta.isNotBlank()) {
                                            ChuText(
                                                meta,
                                                style = type.labelSmall,
                                                color = colors.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(hairlineBorder),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    when {
                        sessions.loading && sessions.sessions.isEmpty() ->
                            ChuText("loading sessions…", style = type.bodySmall, color = colors.textMuted)
                        sessions.error != null && sessions.sessions.isEmpty() ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                ChuText(sessions.error, style = type.bodySmall, color = colors.error)
                                KohiCompactAction("RETRY", minHeight = 32.dp, onClick = onLoadSessions)
                            }
                        sessions.sessions.isEmpty() ->
                            ChuText("no saved sessions yet", style = type.bodySmall, color = colors.textMuted)
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        ) {
                            items(sessions.sessions, key = { it.agent + ":" + it.id }) { s ->
                                SessionHistoryRow(s) {
                                    onStart(LaunchRequest(agent = s.agent, cwd = s.cwd, sessionId = s.id))
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(hairlineBorder),
                                )
                            }
                        }
                    }
                }
            }
            return@KohiBottomSheet
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(sheetHeight)
                .background(colors.background)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ChuText("NEW SESSION", style = type.title.copy(fontWeight = FontWeight.Bold), color = colors.accent)
                Spacer(Modifier.weight(1f))
                if (onStartAcp != null) {
                    KohiCompactAction(
                        label = if (useAcp) "ACP" else "PANE",
                        enabled = !acpBusy,
                        minHeight = 32.dp,
                        onClick = { useAcp = !useAcp },
                    )
                }
                KohiCompactAction("↺ RESUME", enabled = !acpBusy, minHeight = 32.dp, onClick = {
                    mode = "resume"
                    pickerOpen = false
                    if (!useAcp) onLoadSessions()
                })
                KohiCompactAction("CLOSE", enabled = !acpBusy, minHeight = 32.dp, onClick = { if (!acpBusy) onDismiss() })
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (useAcp && !hostLinkConnected) {
                    ChuText(
                        "Host bridge offline — will connect on start",
                        style = type.labelSmall,
                        color = colors.warning,
                    )
                }

                SheetLabel("AGENT")
                if (useAcp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        acpOptions.forEach { route ->
                            val on = route.id == acpAgent
                            val badge = when (route.id) {
                                "antigravity_cli" -> "agy"
                                else -> route.id
                            }
                            val tone = AgentKind.of(badge).rosterColor()
                            Row(
                                modifier = Modifier
                                    .background(if (on) colors.accent.copy(alpha = 0.08f) else Color.Transparent, chipShape)
                                    .border(1.dp, if (on) colors.accent else hairlineBorder, chipShape)
                                    .noRippleClickable(enabled = !acpBusy) { selectAcpAgent(route.id) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ChuText("● ", style = type.labelSmall.copy(fontSize = 9.sp), color = tone, maxLines = 1, softWrap = false)
                                ChuText(
                                    route.label,
                                    style = type.label,
                                    color = if (on) colors.textPrimary else colors.textSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LAUNCH_AGENTS.forEach { kind ->
                            val on = kind == agent
                            val tone = AgentKind.of(kind).rosterColor()
                            Row(
                                modifier = Modifier
                                    .background(if (on) colors.accent.copy(alpha = 0.08f) else Color.Transparent, chipShape)
                                    .border(1.dp, if (on) colors.accent else hairlineBorder, chipShape)
                                    .noRippleClickable {
                                        if (agent != kind) {
                                            agent = kind
                                            clearModel()
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ChuText("● ", style = type.labelSmall.copy(fontSize = 9.sp), color = tone, maxLines = 1, softWrap = false)
                                ChuText(
                                    kind,
                                    style = type.label,
                                    color = if (on) colors.textPrimary else colors.textSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                if (modelCapable) {
                    SheetLabel("MODEL")
                    val shown = pickedModel?.display
                        ?: models?.takeIf { it.agent == agent || it.agent.isBlank() }?.let { st ->
                            st.current?.display ?: if (st.loading) "loading…" else null
                        }
                    val modelText = shown ?: "default"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.accent.copy(alpha = 0.04f), chipShape)
                            .border(1.dp, hairlineBorder, chipShape)
                            .noRippleClickable {
                                pickerOpen = true
                                if (models == null || models.agent != agent || models.error != null) {
                                    onLoadModels(agent, cwd)
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChuText(
                            "◆ $modelText",
                            style = type.label,
                            color = if (pickedModel != null) colors.textPrimary else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        ChuText("CHANGE ›", style = type.labelSmall, color = colors.accent)
                    }
                }

                SheetLabel("FOLDER · RECENT")
                if (dirs.isEmpty()) {
                    ChuText("no running sessions yet — type a folder below", style = type.labelSmall, color = colors.textMuted)
                }
                dirs.forEach { d ->
                    val on = other.isBlank() && picked == d.path
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (on) colors.accent.copy(alpha = 0.08f) else Color.Transparent, chipShape)
                            .border(1.dp, if (on) colors.accent else hairlineBorder, chipShape)
                            .noRippleClickable(enabled = !acpBusy) {
                                picked = d.path; other = ""
                                // Hàng thư mục ghi tên agent đang chạy ở đó → chọn luôn chip đó (23/9: anh bấm hàng
                                // "agy · aivid-main" rồi START mà chip vẫn claude mặc định → lòi phiên Claude thừa).
                                if (d.agent in LAUNCH_AGENTS && d.agent != agent) {
                                    agent = d.agent
                                    clearModel()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChuText(d.short, style = type.label, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (d.agent.isNotBlank() || d.name.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            ChuText(listOf(d.agent, d.name).filter { it.isNotBlank() }.joinToString(" · "), style = type.labelSmall, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                ChuTextField(
                    value = other,
                    onValueChange = { other = it },
                    label = "",
                    placeholder = "other folder… (~/path)",
                    singleLine = true,
                    showLabel = false,
                    autoFocus = false,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!useAcp) {
                    SheetLabel("PROMPT · OPTIONAL")
                    ChuTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = "",
                        placeholder = "what should it do first?",
                        singleLine = false,
                        showLabel = false,
                        autoFocus = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(hairlineBorder),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (useAcp && onStartAcp != null) {
                    val effectiveCwd = cwd.ifBlank { "~" }
                    val label = acpOptions.firstOrNull { it.id == acpAgent }?.label ?: acpAgent
                    ChuButton(
                        enabled = !acpBusy,
                        variant = ChuButtonVariant.Filled,
                        minHeight = 40.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        onClick = {
                            acpBusy = true
                            scope.launch {
                                val pane = try {
                                    onStartAcp(acpAgent, effectiveCwd)
                                } finally {
                                    acpBusy = false
                                }
                                if (pane != null) onDismiss()
                            }
                        },
                    ) {
                        ChuText(
                            if (acpBusy) "STARTING…" else "▸ START $label",
                            style = type.label.copy(fontWeight = FontWeight.Bold),
                            color = if (!acpBusy) colors.onAccent else colors.disabledText,
                        )
                    }
                } else {
                    val canStart = cwd.isNotBlank()
                    ChuButton(
                        enabled = canStart,
                        variant = ChuButtonVariant.Filled,
                        minHeight = 40.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        onClick = {
                            onStart(
                                LaunchRequest(
                                    agent = agent,
                                    cwd = cwd,
                                    prompt = text.trim(),
                                    model = pickedModel?.takeIf { modelCapable },
                                ),
                            )
                        },
                    ) {
                        ChuText(
                            "▸ START $agent",
                            style = type.label.copy(fontWeight = FontWeight.Bold),
                            color = if (canStart) colors.onAccent else colors.disabledText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionHistoryRow(session: AgentSession, onClick: () -> Unit) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    val tone = AgentKind.of(session.agent).rosterColor()
    val whenText = if (session.updated > 0) {
        runCatching { chatWhen(Instant.ofEpochMilli(session.updated).toString()) }.getOrDefault("")
    } else ""
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText("●", style = type.labelSmall, color = tone, modifier = Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            ChuText(
                session.title,
                style = type.label.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildString {
                append(session.agent)
                shortSessionCwd(session.cwd).takeIf { it.isNotBlank() }?.let { append(" · $it") }
                if (whenText.isNotBlank()) append(" · $whenText")
            }
            ChuText(
                meta,
                style = type.labelSmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (session.live) {
            Spacer(Modifier.width(8.dp))
            ChuText("OPEN", style = type.labelSmall.copy(fontWeight = FontWeight.Bold), color = colors.success)
        }
    }
}

private fun shortSessionCwd(cwd: String): String {
    val trimmed = cwd.trim()
    if (trimmed == "/") return "/"
    val raw = trimmed.trimEnd('/')
    if (raw.isEmpty()) return ""
    val parts = raw.split('/').filter { it.isNotEmpty() }
    return when {
        parts.size == 2 && parts[0] == "home" -> "~"
        parts.size >= 3 && parts[0] == "home" -> parts.last()
        parts.size <= 2 -> raw
        else -> "…/" + parts.takeLast(2).joinToString("/")
    }
}

@Composable
private fun SheetLabel(text: String) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    ChuText(text, style = type.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp), color = colors.textSecondary, modifier = Modifier.padding(top = 2.dp))
}
