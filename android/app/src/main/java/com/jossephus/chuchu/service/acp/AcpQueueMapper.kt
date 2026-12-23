package com.jossephus.chuchu.service.acp

import com.jossephus.chuchu.ui.screens.Queue.AgentModel
import com.jossephus.chuchu.ui.screens.Queue.AgentModelRef
import com.jossephus.chuchu.ui.screens.Queue.BlockedOption
import com.jossephus.chuchu.ui.screens.Queue.BlockedPrompt
import com.jossephus.chuchu.ui.screens.Queue.ChatContext
import com.jossephus.chuchu.ui.screens.Queue.ChatMessage
import com.jossephus.chuchu.ui.screens.Queue.ChatUiState
import com.jossephus.chuchu.ui.screens.Queue.ModelsUiState
import com.jossephus.chuchu.ui.screens.Queue.QueueAgent
import com.jossephus.chuchu.ui.screens.Queue.QueueTone
import java.time.Instant

const val ACP_PANE_PREFIX = "acp:"

fun acpPaneId(keeperId: String): String = "$ACP_PANE_PREFIX$keeperId"

fun keeperIdFromPane(pane: String?): String? {
    if (pane.isNullOrBlank() || !pane.startsWith(ACP_PANE_PREFIX)) return null
    return pane.removePrefix(ACP_PANE_PREFIX).takeIf { it.isNotBlank() }
}

fun mapAgentBadge(agentId: String): String = when (agentId) {
    "antigravity_cli" -> "agy"
    "opencode" -> "opencode"
    "claude" -> "claude"
    "codex" -> "codex"
    else -> agentId
}

private val previewWhitespace = Regex("\\s+")

fun toQueueAgent(keeper: KeeperSummary, liveState: AcpSessionState?): QueueAgent {
    val isBlocked = if (liveState != null) {
        liveState.pendingPermission != null || liveState.pendingElicitation != null
    } else {
        keeper.pending > 0
    }
    val isWorking = liveState?.turnActive ?: keeper.turnActive
    val isDone = keeper.unseenDone || (liveState != null && liveState.stopReason == "end_turn")

    val label: String
    val tone: QueueTone
    val glyph: String
    val word: String
    when {
        isBlocked -> {
            label = "Needs approval"
            tone = QueueTone.Warn
            glyph = "!"
            word = "approve"
        }
        isWorking -> {
            label = "Working"
            tone = QueueTone.Accent
            glyph = "●"
            word = "working"
        }
        isDone -> {
            label = "Done"
            tone = QueueTone.Ok
            glyph = "✓"
            word = "done"
        }
        else -> {
            label = "Idle"
            tone = QueueTone.Dim
            glyph = "○"
            word = ""
        }
    }

    val cwd = liveState?.cwd?.takeIf { it.isNotBlank() } ?: keeper.cwd
    val name = liveState?.title?.takeIf { it.isNotBlank() }
        ?: keeper.title?.takeIf { it.isNotBlank() }
        ?: cwd.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() }
        ?: keeper.id

    val preview = liveState?.items
        ?.asReversed()
        ?.firstNotNullOfOrNull { item ->
            val raw = when (item) {
                is AcpTranscriptItem.Assistant -> item.text
                is AcpTranscriptItem.User -> item.text
                else -> ""
            }
            raw.trim().takeIf { it.isNotEmpty() }
        }
        ?.let { compactPreview(it) }
        .orEmpty()

    val tsMs = maxOf(liveState?.lastActivityMs ?: 0L, keeper.lastEventAt)
    val previewTs = if (tsMs > 0L) Instant.ofEpochMilli(tsMs).toString() else ""

    return QueueAgent(
        pane = acpPaneId(keeper.id),
        name = name,
        glyph = glyph,
        tone = tone,
        label = label,
        word = word,
        chatRev = liveState?.let { "${it.items.size}:${it.lastActivityMs}" }
            ?: "keeper:${keeper.id}:${keeper.lastEventAt}:${keeper.pending}:${keeper.turnActive}",
        agent = mapAgentBadge(keeper.agent),
        preview = preview,
        previewTs = previewTs,
        cwd = cwd,
    )
}

fun toChatUiState(
    keeper: KeeperSummary,
    state: AcpSessionState,
    supportsFork: Boolean = false,
): ChatUiState {
    val messages = ArrayList<ChatMessage>(state.items.size)
    state.items.forEachIndexed { idx, item ->
        val ts = if (item.tsMsCompat() > 0L) Instant.ofEpochMilli(item.tsMsCompat()).toString() else ""
        val off = idx.toLong()
        when (item) {
            is AcpTranscriptItem.User -> messages.add(
                ChatMessage(
                    role = "user",
                    uuid = item.id,
                    ts = ts,
                    text = item.text,
                    offset = off,
                ),
            )
            is AcpTranscriptItem.Assistant -> messages.add(
                ChatMessage(
                    role = "assistant",
                    uuid = item.id,
                    ts = ts,
                    text = item.text,
                    offset = off,
                ),
            )
            is AcpTranscriptItem.Thought -> messages.add(
                ChatMessage(
                    role = "think",
                    uuid = item.id,
                    ts = ts,
                    text = item.text,
                    offset = off,
                ),
            )
            is AcpTranscriptItem.ToolCall -> {
                val resText = item.contentText.ifBlank { item.rawOutput }.ifBlank { null }
                messages.add(
                    ChatMessage(
                        role = "tool",
                        uuid = item.id,
                        ts = ts,
                        toolName = item.kind.ifBlank { item.title.ifBlank { "tool" } },
                        desc = item.commandPreview.ifBlank { item.title },
                        toolId = item.toolCallId,
                        res = resText,
                        resLen = resText?.length ?: 0,
                        err = item.isError || item.status == "failed" || item.status == "error",
                        offset = off,
                    ),
                )
            }
            is AcpTranscriptItem.Plan -> {
                if (state.plan.isEmpty()) {
                    val body = item.entries.joinToString("\n") { entry ->
                        val box = when (entry.status) {
                            "completed" -> "[x]"
                            "in_progress" -> "[~]"
                            else -> "[ ]"
                        }
                        "- $box ${entry.content}"
                    }
                    messages.add(
                        ChatMessage(
                            role = "assistant",
                            uuid = item.id,
                            ts = ts,
                            text = body,
                            offset = off,
                        ),
                    )
                }
            }
            is AcpTranscriptItem.StopNote -> {
                val body = item.message.ifBlank { "Stopped: ${item.stopReason}" }
                messages.add(
                    ChatMessage(
                        role = "assistant",
                        uuid = item.id,
                        ts = ts,
                        text = body,
                        err = item.isError,
                        offset = off,
                    ),
                )
            }
        }
    }

    val context = state.usage?.takeIf { it.size > 0L }?.let { ChatContext(it.used, it.size) }
    val pendingPerm = state.pendingPermission
    val pendingElic = state.pendingElicitation
    val blocked = when {
        pendingPerm != null -> {
            val options = if (pendingPerm.options.isEmpty()) {
                listOf(BlockedOption(1, "Cancel", "cancel", optionId = ""))
            } else {
                pendingPerm.options.mapIndexed { idx, opt ->
                    BlockedOption(
                        n = idx + 1,
                        label = opt.name,
                        desc = opt.kind,
                        risky = opt.risky,
                        optionId = opt.optionId,
                    )
                }
            }
            BlockedPrompt(
                kind = "permission",
                title = pendingPerm.title.ifBlank { "Permission required" },
                question = pendingPerm.commandPreview,
                detail = pendingPerm.detail,
                options = options,
                hint = if (pendingPerm.options.isNotEmpty()) "Hold risky options to confirm" else "",
            )
        }
        pendingElic != null -> {
            BlockedPrompt(
                kind = "elicitation",
                title = "Input requested",
                question = "",
                detail = listOf(pendingElic.message),
                options = listOf(
                    BlockedOption(1, "Decline", "decline", optionId = "elicit:decline"),
                    BlockedOption(2, "Cancel", "cancel", optionId = "elicit:cancel"),
                ),
                hint = "",
            )
        }
        else -> null
    }

    val cwd = state.cwd.ifBlank { keeper.cwd }
    val name = state.title.ifBlank {
        keeper.title?.takeIf { it.isNotBlank() }
            ?: cwd.trimEnd('/').substringAfterLast('/').ifBlank { keeper.id }
    }

    return ChatUiState(
        pane = acpPaneId(keeper.id),
        name = name,
        cwd = cwd,
        file = "acp:${keeper.id}:${state.sessionId}",
        rev = "${state.items.size}:${state.lastActivityMs}",
        messages = messages,
        context = context,
        blocked = blocked,
        error = state.error,
        updatedAt = state.lastActivityMs,
        isAcp = true,
        turnActive = state.turnActive,
        plan = state.plan,
        configOptions = state.configOptions,
        currentModeId = state.currentModeId,
        availableCommands = state.availableCommandSpecs,
        supportsFork = supportsFork,
        subagents = state.subagents,
        backgroundTasks = state.backgroundTasks,
    )
}

fun findModelConfigId(state: AcpSessionState): String? =
    state.configOptions.firstOrNull { it.category == "model" || it.id == "model" }?.id

fun toModelsUiState(keeper: KeeperSummary, state: AcpSessionState): ModelsUiState? {
    val modelOpt = state.configOptions.firstOrNull { it.category == "model" || it.id == "model" }
        ?: return null
    val models = modelOpt.values.map { (id, label) ->
        AgentModel(providerID = "", id = id, name = label.ifBlank { id })
    }
    val currentLabel = modelOpt.values.firstOrNull { it.first == modelOpt.currentValue }?.second
        ?: modelOpt.currentValue
    val current = if (modelOpt.currentValue.isNotBlank()) {
        AgentModelRef(providerID = "", id = modelOpt.currentValue, label = currentLabel)
    } else {
        null
    }
    return ModelsUiState(
        loading = false,
        agent = mapAgentBadge(keeper.agent),
        current = current,
        models = models,
    )
}

private fun AcpTranscriptItem.tsMsCompat(): Long = when (this) {
    is AcpTranscriptItem.User -> tsMs
    is AcpTranscriptItem.Assistant -> tsMs
    is AcpTranscriptItem.Thought -> tsMs
    is AcpTranscriptItem.ToolCall -> tsMs
    is AcpTranscriptItem.Plan -> tsMs
    is AcpTranscriptItem.StopNote -> tsMs
}

private fun compactPreview(raw: String): String {
    val compact = raw.replace(previewWhitespace, " ").trim()
    if (compact.length <= 160) return compact
    return compact.take(159).trimEnd() + "…"
}
