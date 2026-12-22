package com.jossephus.chuchu.service.acp

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

data class AcpAgentRoute(
    val id: String,
    val label: String,
    val sessionMeta: JSONObject? = null,
)

val acpAgentRoutes: List<AcpAgentRoute> = listOf(
    AcpAgentRoute(id = "antigravity_cli", label = "Antigravity"),
    AcpAgentRoute(id = "opencode", label = "OpenCode"),
    AcpAgentRoute(
        id = "claude",
        label = "Claude Code",
        sessionMeta = JSONObject().put(
            "claudeCode",
            JSONObject().put(
                "emitRawSDKMessages",
                JSONArray()
                    .put(JSONObject().put("type", "system").put("subtype", "background_tasks_changed"))
                    .put(JSONObject().put("type", "system").put("subtype", "task_notification")),
            ),
        ),
    ),
    AcpAgentRoute(id = "codex", label = "Codex"),
    AcpAgentRoute(id = "pi", label = "pi"),
    AcpAgentRoute(id = "kimi", label = "Kimi"),
)

fun findAgentRoute(agentId: String): AcpAgentRoute? =
    acpAgentRoutes.firstOrNull { it.id == agentId }

data class KeeperSummary(
    val id: String,
    val agent: String,
    val cwd: String,
    val state: String,
    val startedAt: Long = 0L,
    val pid: Int = 0,
    val pending: Int = 0,
    val turnActive: Boolean = false,
    val unseenDone: Boolean = false,
    val clients: Int = 0,
    val sessionId: String? = null,
    val title: String? = null,
    val lastEventAt: Long = 0L,
)

fun parseKeeper(o: JSONObject): KeeperSummary {
    val pendingVal = o.opt("pending")
    val pendingCount = when (pendingVal) {
        is Number -> pendingVal.toInt()
        is Boolean -> if (pendingVal) 1 else 0
        is JSONArray -> pendingVal.length()
        else -> 0
    }
    return KeeperSummary(
        id = o.optCleanString("id"),
        agent = o.optCleanString("agent"),
        cwd = o.optCleanString("cwd"),
        state = o.optCleanString("state"),
        startedAt = o.optLong("startedAt", o.optLong("started_at", 0L)),
        pid = o.optInt("pid", 0),
        pending = pendingCount,
        turnActive = o.optBoolean("turnActive", o.optBoolean("turn_active", false)),
        unseenDone = o.optBoolean("unseenDone", o.optBoolean("unseen_done", false)),
        clients = o.optInt("clients", 0),
        sessionId = o.optNullableString("sessionId") ?: o.optNullableString("session_id"),
        title = o.optNullableString("title"),
        lastEventAt = o.optLong("lastEventAt", o.optLong("last_event_at", 0L)),
    )
}

fun parseKeepers(array: JSONArray): List<KeeperSummary> {
    val out = ArrayList<KeeperSummary>(array.length())
    for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        val keeper = parseKeeper(obj)
        if (keeper.id.isNotBlank()) out.add(keeper)
    }
    return out
}

data class AcpPastSession(
    val sessionId: String,
    val cwd: String,
    val title: String,
    val updatedAt: Long,
)

fun parsePastSessions(json: JSONObject): List<AcpPastSession> {
    val arr = json.optJSONArray("sessions") ?: return emptyList()
    val out = ArrayList<AcpPastSession>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val sid = o.optCleanString("sessionId")
            .ifBlank { o.optCleanString("session_id") }
            .ifBlank { o.optCleanString("id") }
        if (sid.isBlank()) continue
        out.add(
            AcpPastSession(
                sessionId = sid,
                cwd = o.optCleanString("cwd"),
                title = o.optCleanString("title"),
                updatedAt = parseUpdatedAt(o),
            ),
        )
    }
    return out
}

private fun parseUpdatedAt(o: JSONObject): Long {
    for (key in listOf("updatedAt", "updated_at", "updated")) {
        if (!o.has(key) || o.isNull(key)) continue
        when (val raw = o.opt(key)) {
            is Number -> return raw.toLong()
            is String -> {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) continue
                runCatching { return Instant.parse(trimmed).toEpochMilli() }
                trimmed.toLongOrNull()?.let { return it }
            }
        }
    }
    return 0L
}

private val riskyPatterns: List<Regex> = listOf(
    Regex("""\brm\s+""", RegexOption.IGNORE_CASE),
    Regex("""\bgit\s+push\b""", RegexOption.IGNORE_CASE),
    Regex("""\bsudo\s+""", RegexOption.IGNORE_CASE),
    Regex("""\bdd\s+""", RegexOption.IGNORE_CASE),
    Regex("""\bmkfs(\.\w+)?\b""", RegexOption.IGNORE_CASE),
    Regex("""\bchmod\s+.*-R\b"""),
    Regex("""curl[^\n]*\|\s*(sudo\s+)?(ba|z|da)?sh\b""", RegexOption.IGNORE_CASE),
    Regex("""\bdrop\s+table\b""", RegexOption.IGNORE_CASE),
)

fun isRiskyCommand(text: String): Boolean {
    if (text.isBlank()) return false
    return riskyPatterns.any { it.containsMatchIn(text) }
}

data class AcpPermissionOption(
    val optionId: String,
    val name: String,
    val kind: String,
    val risky: Boolean,
)

data class AcpPermissionRequest(
    val rpcId: Any,
    val sessionId: String,
    val toolCallId: String,
    val title: String,
    val kind: String,
    val commandPreview: String,
    val detail: List<String>,
    val options: List<AcpPermissionOption>,
)

fun parsePermissionRequest(rpcId: Any, params: JSONObject): AcpPermissionRequest {
    val sessionId = params.optCleanString("sessionId")
    val toolCall = params.optJSONObject("toolCall") ?: JSONObject()
    val toolCallId = toolCall.optCleanString("toolCallId").ifBlank { params.optCleanString("toolCallId") }
    val title = toolCall.optCleanString("title").ifBlank { params.optCleanString("title") }
    val kind = toolCall.optCleanString("kind").ifBlank { params.optCleanString("kind") }
    val rawInput = toolCall.opt("rawInput") ?: params.opt("rawInput")
    val commandPreview = extractCommandPreview(rawInput)
    val contentText = extractToolContentText(toolCall.optJSONArray("content"))

    val detail = ArrayList<String>()
    if (commandPreview.isNotBlank()) detail.add(commandPreview)
    if (contentText.isNotBlank() && contentText != commandPreview) detail.add(contentText)
    val rawInputStr = rawInputToString(rawInput)
    if (detail.isEmpty() && rawInputStr.isNotBlank()) detail.add(rawInputStr)

    val cmdIsRisky = isRiskyCommand(commandPreview) || detail.any { isRiskyCommand(it) } || isRiskyCommand(title)
    val optArr = params.optJSONArray("options")
    val options = ArrayList<AcpPermissionOption>(optArr?.length() ?: 0)
    if (optArr != null) {
        for (i in 0 until optArr.length()) {
            val o = optArr.optJSONObject(i) ?: continue
            val optionId = o.optCleanString("optionId").ifBlank { o.optCleanString("id") }
            if (optionId.isBlank()) continue
            val name = o.optCleanString("name").ifBlank { optionId }
            val optKind = o.optCleanString("kind")
            val isAllow = optKind.startsWith("allow") || optKind.isBlank()
            val risky = optKind == "allow_always" || (cmdIsRisky && isAllow)
            options.add(AcpPermissionOption(optionId = optionId, name = name, kind = optKind, risky = risky))
        }
    }

    return AcpPermissionRequest(
        rpcId = rpcId,
        sessionId = sessionId,
        toolCallId = toolCallId,
        title = title,
        kind = kind,
        commandPreview = commandPreview,
        detail = detail,
        options = options,
    )
}

data class AcpElicitationRequest(
    val rpcId: Any,
    val sessionId: String,
    val message: String,
    val schemaJson: JSONObject?,
)

data class AcpConfigOption(
    val id: String,
    val name: String,
    val category: String,
    val currentValue: String,
    val values: List<Pair<String, String>>,
)

fun parseConfigOptions(arr: JSONArray?): List<AcpConfigOption> {
    if (arr == null) return emptyList()
    val out = ArrayList<AcpConfigOption>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optCleanString("id")
        if (id.isBlank()) continue
        val name = o.optCleanString("name").ifBlank { id }
        val category = o.optCleanString("category")
        val currentValue = o.optCleanString("currentValue")
        val values = ArrayList<Pair<String, String>>()
        val optArr = o.optJSONArray("options")
        if (optArr != null) {
            for (j in 0 until optArr.length()) {
                val entry = optArr.optJSONObject(j) ?: continue
                val nested = entry.optJSONArray("options")
                if (nested != null) {
                    for (k in 0 until nested.length()) {
                        val sub = nested.optJSONObject(k) ?: continue
                        val v = sub.optCleanString("value")
                        if (v.isNotBlank()) values.add(v to sub.optCleanString("name").ifBlank { v })
                    }
                } else {
                    val v = entry.optCleanString("value")
                    if (v.isNotBlank()) values.add(v to entry.optCleanString("name").ifBlank { v })
                }
            }
        }
        out.add(
            AcpConfigOption(
                id = id,
                name = name,
                category = category,
                currentValue = currentValue,
                values = values,
            ),
        )
    }
    return out
}

data class AcpPlanEntry(
    val content: String,
    val priority: String = "medium",
    val status: String = "pending",
)

data class AcpUsage(
    val used: Long,
    val size: Long,
    val costAmount: Double? = null,
    val costCurrency: String? = null,
)

sealed interface AcpTranscriptItem {
    val id: String

    data class User(
        override val id: String,
        val text: String,
        val tsMs: Long = 0L,
        val messageId: String? = null,
        val isEcho: Boolean = false,
    ) : AcpTranscriptItem

    data class Assistant(
        override val id: String,
        val text: String,
        val tsMs: Long = 0L,
        val messageId: String? = null,
    ) : AcpTranscriptItem

    data class Thought(
        override val id: String,
        val text: String,
        val tsMs: Long = 0L,
        val messageId: String? = null,
    ) : AcpTranscriptItem

    data class ToolCall(
        override val id: String,
        val toolCallId: String,
        val title: String,
        val kind: String,
        val status: String,
        val commandPreview: String = "",
        val contentText: String = "",
        val rawInput: String = "",
        val rawOutput: String = "",
        val tsMs: Long = 0L,
        val isError: Boolean = false,
    ) : AcpTranscriptItem

    data class Plan(
        override val id: String,
        val entries: List<AcpPlanEntry>,
        val tsMs: Long = 0L,
    ) : AcpTranscriptItem

    data class StopNote(
        override val id: String,
        val stopReason: String,
        val message: String = "",
        val isError: Boolean = false,
        val tsMs: Long = 0L,
    ) : AcpTranscriptItem
}

data class AcpSessionState(
    val sessionId: String = "",
    val cwd: String = "",
    val title: String = "",
    val items: List<AcpTranscriptItem> = emptyList(),
    val plan: List<AcpPlanEntry> = emptyList(),
    val configOptions: List<AcpConfigOption> = emptyList(),
    val currentModeId: String = "",
    val availableCommands: List<String> = emptyList(),
    val usage: AcpUsage? = null,
    val turnActive: Boolean = false,
    val pendingPermission: AcpPermissionRequest? = null,
    val pendingElicitation: AcpElicitationRequest? = null,
    val replaying: Boolean = false,
    val lastActivityMs: Long = 0L,
    val stopReason: String? = null,
    val error: String? = null,
) {
    fun applyUpdate(update: JSONObject, nowMs: Long = System.currentTimeMillis()): AcpSessionState {
        val kind = update.optCleanString("sessionUpdate").ifBlank { update.optCleanString("type") }
        return when (kind) {
            "user_message_chunk" -> applyUserChunk(update, nowMs)
            "agent_message_chunk" -> applyAssistantChunk(update, nowMs)
            "agent_thought_chunk" -> applyThoughtChunk(update, nowMs)
            "user_message" -> applyUserUpsert(update, nowMs)
            "agent_message" -> applyAssistantUpsert(update, nowMs)
            "agent_thought" -> applyThoughtUpsert(update, nowMs)
            "tool_call" -> applyToolCall(update, isPatch = false, nowMs = nowMs)
            "tool_call_update" -> applyToolCall(update, isPatch = true, nowMs = nowMs)
            "tool_call_content_chunk" -> applyToolCallContentChunk(update, nowMs)
            "plan", "plan_update" -> applyPlan(update, nowMs)
            "config_option_update" -> copy(
                configOptions = parseConfigOptions(update.optJSONArray("configOptions")),
                lastActivityMs = nowMs,
            )
            "current_mode_update" -> copy(
                currentModeId = update.optCleanString("currentModeId")
                    .ifBlank { update.optCleanString("modeId") },
                lastActivityMs = nowMs,
            )
            "session_info_update" -> copy(
                title = update.optNullableString("title") ?: title,
                cwd = update.optNullableString("cwd") ?: cwd,
                lastActivityMs = nowMs,
            )
            "usage_update" -> applyUsage(update, nowMs)
            "available_commands_update" -> applyAvailableCommands(update, nowMs)
            "state_update" -> applyStateUpdate(update, nowMs)
            else -> this
        }
    }

    fun applyStateUpdate(params: JSONObject, nowMs: Long = System.currentTimeMillis()): AcpSessionState {
        val nextTurnActive = when {
            params.has("turnActive") && !params.isNull("turnActive") -> params.optBoolean("turnActive")
            params.has("turn_active") && !params.isNull("turn_active") -> params.optBoolean("turn_active")
            params.has("active") && !params.isNull("active") -> params.optBoolean("active")
            else -> turnActive
        }
        val nextStopReason = when {
            params.has("stopReason") -> params.optNullableString("stopReason")
            params.has("stop_reason") -> params.optNullableString("stop_reason")
            else -> stopReason
        }
        return copy(
            turnActive = nextTurnActive,
            stopReason = nextStopReason,
            lastActivityMs = nowMs,
        )
    }

    fun withRequestResolved(rpcId: Any): AcpSessionState {
        val target = rpcId.toString()
        val clearPerm = pendingPermission?.rpcId?.toString() == target
        val clearElic = pendingElicitation?.rpcId?.toString() == target
        if (!clearPerm && !clearElic) return this
        return copy(
            pendingPermission = if (clearPerm) null else pendingPermission,
            pendingElicitation = if (clearElic) null else pendingElicitation,
        )
    }

    fun withAgentExited(
        message: String = "Agent exited",
        nowMs: Long = System.currentTimeMillis(),
    ): AcpSessionState {
        val base = copy(pendingPermission = null, pendingElicitation = null)
        return if (turnActive) {
            base.withTurnEnded("agent_exited", error = message, nowMs = nowMs)
        } else {
            base.copy(stopReason = "agent_exited", error = message, lastActivityMs = nowMs)
        }
    }

    fun withUserEcho(text: String, nowMs: Long = System.currentTimeMillis()): AcpSessionState {
        val item = AcpTranscriptItem.User(
            id = "echo:${items.size}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = null,
            isEcho = true,
        )
        return copy(items = items + item, lastActivityMs = nowMs, stopReason = null, error = null)
    }

    fun withTurnStarted(nowMs: Long = System.currentTimeMillis()): AcpSessionState =
        copy(turnActive = true, stopReason = null, error = null, lastActivityMs = nowMs)

    fun withTurnEnded(
        stopReason: String,
        error: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): AcpSessionState {
        val updatedItems = if (error != null && error.isNotBlank()) {
            items + AcpTranscriptItem.StopNote(
                id = "stop:${items.size}:$nowMs",
                stopReason = stopReason,
                message = error,
                isError = true,
                tsMs = nowMs,
            )
        } else {
            items
        }
        return copy(
            items = updatedItems,
            turnActive = false,
            stopReason = stopReason,
            error = error,
            lastActivityMs = nowMs,
        )
    }

    fun withCancelRequested(nowMs: Long = System.currentTimeMillis()): AcpSessionState {
        val updatedItems = items.map { item ->
            if (item is AcpTranscriptItem.ToolCall && item.status.isInFlightToolStatus()) {
                item.copy(status = "cancelled", tsMs = nowMs)
            } else {
                item
            }
        }
        return copy(
            items = updatedItems,
            turnActive = false,
            pendingPermission = null,
            pendingElicitation = null,
            stopReason = "cancelled",
            lastActivityMs = nowMs,
        )
    }

    fun withPendingPermission(req: AcpPermissionRequest): AcpSessionState =
        copy(pendingPermission = req)

    fun withoutPendingPermission(): AcpSessionState =
        copy(pendingPermission = null)

    fun withPendingElicitation(req: AcpElicitationRequest): AcpSessionState =
        copy(pendingElicitation = req)

    fun withoutPendingElicitation(): AcpSessionState =
        copy(pendingElicitation = null)

    fun withReplaying(replaying: Boolean): AcpSessionState =
        copy(replaying = replaying)

    fun withSessionInfo(
        sessionId: String,
        cwd: String = this.cwd,
        title: String = this.title,
    ): AcpSessionState = copy(sessionId = sessionId, cwd = cwd, title = title)

    fun withError(error: String?): AcpSessionState = copy(error = error)

    private fun applyUserChunk(update: JSONObject, nowMs: Long): AcpSessionState {
        val text = extractContentText(update.opt("content"))
        if (text.isEmpty()) return this
        val messageId = update.optNullableString("messageId")
        val last = items.lastOrNull()

        // Drop duplicate echo when the agent mirrors our optimistic user message.
        if (last is AcpTranscriptItem.User && last.isEcho) {
            val matchesFull = last.text == text || last.text.trim() == text.trim()
            val matchesPrefix = last.text.startsWith(text)
            if (matchesFull || matchesPrefix) {
                val replaced = AcpTranscriptItem.User(
                    id = messageId ?: last.id,
                    text = text,
                    tsMs = nowMs,
                    messageId = messageId,
                    isEcho = false,
                )
                return copy(items = items.dropLast(1) + replaced, lastActivityMs = nowMs)
            }
        }

        if (last is AcpTranscriptItem.User && !last.isEcho && last.messageId == messageId) {
            val merged = last.copy(text = last.text + text, tsMs = nowMs)
            return copy(items = items.dropLast(1) + merged, lastActivityMs = nowMs)
        }

        val item = AcpTranscriptItem.User(
            id = messageId ?: "u:${items.size}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
            isEcho = false,
        )
        return copy(items = items + item, lastActivityMs = nowMs)
    }

    private fun applyAssistantChunk(update: JSONObject, nowMs: Long): AcpSessionState {
        val text = extractContentText(update.opt("content"))
        if (text.isEmpty()) return this
        val messageId = update.optNullableString("messageId")
        val last = items.lastOrNull()
        if (last is AcpTranscriptItem.Assistant && last.messageId == messageId) {
            val merged = last.copy(text = last.text + text, tsMs = nowMs)
            return copy(items = items.dropLast(1) + merged, lastActivityMs = nowMs)
        }
        val item = AcpTranscriptItem.Assistant(
            id = messageId ?: "a:${items.size}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
        )
        return copy(items = items + item, lastActivityMs = nowMs)
    }

    private fun applyThoughtChunk(update: JSONObject, nowMs: Long): AcpSessionState {
        val text = extractContentText(update.opt("content"))
        if (text.isEmpty()) return this
        val messageId = update.optNullableString("messageId")
        val last = items.lastOrNull()
        if (last is AcpTranscriptItem.Thought && last.messageId == messageId) {
            val merged = last.copy(text = last.text + text, tsMs = nowMs)
            return copy(items = items.dropLast(1) + merged, lastActivityMs = nowMs)
        }
        val item = AcpTranscriptItem.Thought(
            id = messageId ?: "t:${items.size}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
        )
        return copy(items = items + item, lastActivityMs = nowMs)
    }

    private fun applyUserUpsert(update: JSONObject, nowMs: Long): AcpSessionState {
        val text = extractContentText(update.opt("content"))
        val messageId = update.optNullableString("messageId") ?: update.optNullableString("id")
        if (messageId != null) {
            val idx = items.indexOfFirst { it is AcpTranscriptItem.User && (it.messageId == messageId || it.id == messageId) }
            if (idx >= 0) {
                val existing = items[idx] as AcpTranscriptItem.User
                val next = existing.copy(text = text, tsMs = nowMs, isEcho = false)
                return copy(items = items.replaceAt(idx, next), lastActivityMs = nowMs)
            }
        }
        val last = items.lastOrNull()
        if (last is AcpTranscriptItem.User && last.isEcho && last.text.trim() == text.trim()) {
            val next = AcpTranscriptItem.User(
                id = messageId ?: last.id,
                text = text,
                tsMs = nowMs,
                messageId = messageId,
                isEcho = false,
            )
            return copy(items = items.dropLast(1) + next, lastActivityMs = nowMs)
        }
        val item = AcpTranscriptItem.User(
            id = messageId ?: "u:${items.size}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
            isEcho = false,
        )
        return copy(items = items + item, lastActivityMs = nowMs)
    }

    private fun applyAssistantUpsert(update: JSONObject, nowMs: Long): AcpSessionState {
        val text = extractContentText(update.opt("content"))
        val messageId = update.optNullableString("messageId") ?: update.optNullableString("id")
        if (messageId != null) {
            val idx = items.indexOfFirst { it is AcpTranscriptItem.Assistant && (it.messageId == messageId || it.id == messageId) }
            if (idx >= 0) {
                val existing = items[idx] as AcpTranscriptItem.Assistant
                return copy(items = items.replaceAt(idx, existing.copy(text = text, tsMs = nowMs)), lastActivityMs = nowMs)
            }
        }
        val item = AcpTranscriptItem.Assistant(
            id = messageId ?: "a:${items.size}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
        )
        return copy(items = items + item, lastActivityMs = nowMs)
    }

    private fun applyThoughtUpsert(update: JSONObject, nowMs: Long): AcpSessionState {
        val text = extractContentText(update.opt("content"))
        val messageId = update.optNullableString("messageId") ?: update.optNullableString("id")
        if (messageId != null) {
            val idx = items.indexOfFirst { it is AcpTranscriptItem.Thought && (it.messageId == messageId || it.id == messageId) }
            if (idx >= 0) {
                val existing = items[idx] as AcpTranscriptItem.Thought
                return copy(items = items.replaceAt(idx, existing.copy(text = text, tsMs = nowMs)), lastActivityMs = nowMs)
            }
        }
        val item = AcpTranscriptItem.Thought(
            id = messageId ?: "t:${items.size}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
        )
        return copy(items = items + item, lastActivityMs = nowMs)
    }

    private fun applyToolCall(update: JSONObject, isPatch: Boolean, nowMs: Long): AcpSessionState {
        val toolCallId = update.optCleanString("toolCallId").ifBlank { update.optCleanString("id") }
        if (toolCallId.isBlank()) return this
        val idx = items.indexOfFirst { it is AcpTranscriptItem.ToolCall && it.toolCallId == toolCallId }
        val existing = if (idx >= 0) items[idx] as AcpTranscriptItem.ToolCall else null

        val newTitle = update.optNullableString("title")
        val newKind = update.optNullableString("kind")
        val newStatus = update.optNullableString("status")
        val rawInputObj = if (update.has("rawInput") && !update.isNull("rawInput")) update.opt("rawInput") else null
        val rawOutputObj = if (update.has("rawOutput") && !update.isNull("rawOutput")) update.opt("rawOutput") else null
        val newRawInput = rawInputToString(rawInputObj)
        val newRawOutput = rawInputToString(rawOutputObj)
        val newPreview = extractCommandPreview(rawInputObj)
        val newContentText = extractToolContentText(update.optJSONArray("content"))

        val merged = if (existing == null) {
            val status = newStatus ?: "pending"
            AcpTranscriptItem.ToolCall(
                id = "tc:$toolCallId",
                toolCallId = toolCallId,
                title = newTitle.orEmpty(),
                kind = newKind.orEmpty(),
                status = status,
                commandPreview = newPreview,
                contentText = newContentText,
                rawInput = newRawInput,
                rawOutput = newRawOutput,
                tsMs = nowMs,
                isError = status == "failed" || status == "error",
            )
        } else {
            val status = newStatus ?: existing.status
            existing.copy(
                title = newTitle ?: existing.title,
                kind = newKind ?: existing.kind,
                status = status,
                commandPreview = if (newPreview.isNotBlank()) newPreview else existing.commandPreview,
                contentText = if (isPatch) {
                    if (newContentText.isNotBlank()) newContentText else existing.contentText
                } else {
                    newContentText.ifBlank { existing.contentText }
                },
                rawInput = if (newRawInput.isNotBlank()) newRawInput else existing.rawInput,
                rawOutput = if (newRawOutput.isNotBlank()) newRawOutput else existing.rawOutput,
                tsMs = nowMs,
                isError = status == "failed" || status == "error",
            )
        }

        val nextItems = if (idx >= 0) items.replaceAt(idx, merged) else items + merged
        return copy(items = nextItems, lastActivityMs = nowMs)
    }

    private fun applyToolCallContentChunk(update: JSONObject, nowMs: Long): AcpSessionState {
        val toolCallId = update.optCleanString("toolCallId").ifBlank { update.optCleanString("id") }
        if (toolCallId.isBlank()) return this
        val chunk = extractToolContentChunkText(update)
        if (chunk.isEmpty()) return this

        val idx = items.indexOfFirst { it is AcpTranscriptItem.ToolCall && it.toolCallId == toolCallId }
        val nextItems = if (idx >= 0) {
            val existing = items[idx] as AcpTranscriptItem.ToolCall
            items.replaceAt(idx, existing.copy(contentText = existing.contentText + chunk, tsMs = nowMs))
        } else {
            items + AcpTranscriptItem.ToolCall(
                id = "tc:$toolCallId",
                toolCallId = toolCallId,
                title = "",
                kind = "",
                status = "in_progress",
                contentText = chunk,
                tsMs = nowMs,
            )
        }
        return copy(items = nextItems, lastActivityMs = nowMs)
    }

    private fun applyPlan(update: JSONObject, nowMs: Long): AcpSessionState {
        val arr = update.optJSONArray("entries") ?: return this
        val entries = ArrayList<AcpPlanEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val content = o.optCleanString("content")
            if (content.isBlank()) continue
            entries.add(
                AcpPlanEntry(
                    content = content,
                    priority = o.optCleanString("priority").ifBlank { "medium" },
                    status = o.optCleanString("status").ifBlank { "pending" },
                ),
            )
        }
        // Update the most recent Plan item in the current turn if present so live plan ticks stay compact.
        val lastUserIdx = items.indexOfLast { it is AcpTranscriptItem.User }
        val existingPlanIdx = items.indexOfLast { it is AcpTranscriptItem.Plan }
        val nextItems = if (existingPlanIdx > lastUserIdx && existingPlanIdx >= 0) {
            val prev = items[existingPlanIdx] as AcpTranscriptItem.Plan
            items.replaceAt(existingPlanIdx, prev.copy(entries = entries, tsMs = nowMs))
        } else {
            items + AcpTranscriptItem.Plan(id = "plan:${items.size}:$nowMs", entries = entries, tsMs = nowMs)
        }
        return copy(items = nextItems, plan = entries, lastActivityMs = nowMs)
    }

    private fun applyUsage(update: JSONObject, nowMs: Long): AcpSessionState {
        val used = update.optLong("used", -1L)
        val size = update.optLong("size", update.optLong("max", update.optLong("limit", -1L)))
        if (used < 0L || size <= 0L) return this
        val cost = update.optJSONObject("cost")
        val costAmount = if (cost != null && cost.has("amount") && !cost.isNull("amount")) cost.optDouble("amount") else null
        val costCurrency = cost?.optNullableString("currency")
        return copy(
            usage = AcpUsage(used = used, size = size, costAmount = costAmount, costCurrency = costCurrency),
            lastActivityMs = nowMs,
        )
    }

    private fun applyAvailableCommands(update: JSONObject, nowMs: Long): AcpSessionState {
        val arr = update.optJSONArray("availableCommands") ?: return this
        val cmds = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val entry = arr.opt(i)
            when (entry) {
                is String -> if (entry.isNotBlank()) cmds.add(entry)
                is JSONObject -> entry.optCleanString("name").takeIf { it.isNotBlank() }?.let(cmds::add)
            }
        }
        return copy(availableCommands = cmds, lastActivityMs = nowMs)
    }
}

private fun String.isInFlightToolStatus(): Boolean =
    this == "pending" || this == "in_progress" || this == "running"

private fun <T> List<T>.replaceAt(index: Int, value: T): List<T> {
    val copy = ArrayList(this)
    copy[index] = value
    return copy
}

internal fun JSONObject.optCleanString(key: String): String =
    if (isNull(key)) "" else optString(key, "")

internal fun JSONObject.optNullableString(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key, "").takeIf { it.isNotEmpty() }

internal fun extractContentText(content: Any?): String = when (content) {
    null, JSONObject.NULL -> ""
    is String -> content
    is JSONObject -> extractContentBlockText(content)
    is JSONArray -> buildString {
        for (i in 0 until content.length()) {
            val part = extractContentText(content.opt(i))
            if (part.isNotEmpty()) append(part)
        }
    }
    else -> content.toString()
}

private fun extractContentBlockText(obj: JSONObject): String {
    val type = obj.optCleanString("type")
    return when (type) {
        "text" -> obj.optCleanString("text")
        "resource_link" -> obj.optCleanString("name").ifBlank { obj.optCleanString("uri") }
        "resource" -> obj.optJSONObject("resource")?.let { res ->
            res.optCleanString("text").ifBlank { res.optCleanString("uri") }
        }.orEmpty()
        "diff" -> formatDiffBlock(obj)
        "content" -> extractContentText(obj.opt("content"))
        else -> obj.optCleanString("text")
    }
}

private fun extractToolContentText(arr: JSONArray?): String {
    if (arr == null) return ""
    val parts = ArrayList<String>(arr.length())
    for (i in 0 until arr.length()) {
        val text = extractContentText(arr.opt(i))
        if (text.isNotEmpty()) parts.add(text)
    }
    return parts.joinToString("\n")
}

private fun extractToolContentChunkText(update: JSONObject): String {
    if (update.has("content") && !update.isNull("content")) {
        val text = extractContentText(update.opt("content"))
        if (text.isNotEmpty()) return text
    }
    return update.optCleanString("delta").ifBlank { update.optCleanString("text") }
}

private fun formatDiffBlock(obj: JSONObject): String {
    val path = obj.optCleanString("path")
    val oldText = obj.optNullableString("oldText")
    val newText = obj.optCleanString("newText")
    return buildString {
        if (path.isNotBlank()) {
            append("--- ").append(path).append('\n')
        }
        if (!oldText.isNullOrEmpty()) {
            for (line in oldText.lines()) append('-').append(line).append('\n')
        }
        if (newText.isNotEmpty()) {
            for (line in newText.lines()) append('+').append(line).append('\n')
        }
    }.trimEnd('\n')
}

private val previewKeys = listOf("command", "cmd", "script", "path", "file_path", "filePath", "pattern", "query", "url")

internal fun extractCommandPreview(rawInput: Any?): String {
    return when (rawInput) {
        null, JSONObject.NULL -> ""
        is String -> rawInput.trim()
        is JSONObject -> {
            for (key in previewKeys) {
                val v = rawInput.opt(key)
                when (v) {
                    is String -> if (v.isNotBlank()) return v.trim()
                    is JSONArray -> {
                        val joined = (0 until v.length()).mapNotNull { idx ->
                            v.opt(idx)?.takeIf { it != JSONObject.NULL }?.toString()
                        }.joinToString(" ")
                        if (joined.isNotBlank()) return joined.trim()
                    }
                }
            }
            ""
        }
        else -> ""
    }
}

private fun rawInputToString(raw: Any?): String = when (raw) {
    null, JSONObject.NULL -> ""
    is String -> raw
    is JSONObject, is JSONArray -> raw.toString()
    else -> raw.toString()
}
