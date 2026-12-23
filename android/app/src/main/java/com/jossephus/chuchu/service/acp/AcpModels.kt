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
            is Number -> {
                val v = raw.toLong()
                return if (v in 1L..99_999_999_999L) v * 1000L else v
            }
            is String -> {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) continue
                runCatching { return Instant.parse(trimmed).toEpochMilli() }
                trimmed.toLongOrNull()?.let { v ->
                    return if (v in 1L..99_999_999_999L) v * 1000L else v
                }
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

data class AcpCommand(
    val name: String,
    val description: String = "",
    val inputHint: String = "",
)

data class AcpUsage(
    val used: Long,
    val size: Long,
    val costAmount: Double? = null,
    val costCurrency: String? = null,
)

data class AcpSubagent(
    val id: String,
    val label: String,
    val prompt: String = "",
    val status: String = "running",
    val toolName: String = "",
    val startedAtMs: Long = 0L,
    val items: List<AcpTranscriptItem> = emptyList(),
)

data class AcpBackgroundTask(
    val id: String,
    val label: String,
    val status: String = "running",
    val detail: String = "",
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
    val availableCommandSpecs: List<AcpCommand> = emptyList(),
    val usage: AcpUsage? = null,
    val turnActive: Boolean = false,
    val pendingPermissions: List<AcpPermissionRequest> = emptyList(),
    val pendingElicitations: List<AcpElicitationRequest> = emptyList(),
    val replaying: Boolean = false,
    val lastActivityMs: Long = 0L,
    val stopReason: String? = null,
    val error: String? = null,
    val subagents: List<AcpSubagent> = emptyList(),
    val backgroundTasks: List<AcpBackgroundTask> = emptyList(),
) {
    val pendingPermission: AcpPermissionRequest?
        get() = pendingPermissions.firstOrNull()

    val pendingElicitation: AcpElicitationRequest?
        get() = pendingElicitations.firstOrNull()

    fun applyUpdate(
        update: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
        ignoreParentToolUseId: Boolean = false,
    ): AcpSessionState {
        val kind = update.optCleanString("sessionUpdate").ifBlank { update.optCleanString("type") }
        val parentToolUseId = if (ignoreParentToolUseId) null else extractParentToolUseId(update)
        if (parentToolUseId != null && isSubagentChildUpdateKind(kind)) {
            val nextSubagents = upsertSubagentChildUpdate(
                subagents = subagents,
                items = items,
                parentToolUseId = parentToolUseId,
                update = update,
                kind = kind,
                nowMs = nowMs,
            ) ?: return this
            return copy(subagents = nextSubagents, lastActivityMs = nowMs)
        }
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
            "background_tasks_changed" -> applyBackgroundTasksChanged(update, nowMs)
            "task_notification" -> applyTaskNotification(update, nowMs)
            else -> this
        }
    }

    fun applyBackgroundTasksChanged(
        params: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
    ): AcpSessionState {
        val parsed = parseBackgroundTasksChanged(params) ?: return this
        return copy(backgroundTasks = parsed, lastActivityMs = nowMs)
    }

    fun applyTaskNotification(
        params: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
    ): AcpSessionState {
        val result = reduceTaskNotification(backgroundTasks, subagents, params) ?: return this
        return copy(
            backgroundTasks = result.first,
            subagents = result.second,
            lastActivityMs = nowMs,
        )
    }

    fun applySdkMessage(
        params: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
    ): AcpSessionState {
        val msg = unwrapSdkMessage(params) ?: return this
        val type = msg.optCleanString("type")
        val subtype = msg.optCleanString("subtype")
        if (subtype == "background_tasks_changed" || type == "background_tasks_changed") {
            return applyBackgroundTasksChanged(msg, nowMs)
        }
        if (subtype == "task_notification" || type == "task_notification") {
            return applyTaskNotification(msg, nowMs)
        }
        val parentToolUseId = extractParentToolUseId(msg) ?: extractParentToolUseId(params)
        if (parentToolUseId != null) {
            val nextSubagents = upsertSubagentSdkMessage(
                subagents = subagents,
                items = items,
                parentToolUseId = parentToolUseId,
                msg = msg,
                nowMs = nowMs,
            ) ?: return this
            return copy(subagents = nextSubagents, lastActivityMs = nowMs)
        }
        return this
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
        val nextPerms = pendingPermissions.filterNot { it.rpcId.toString() == target }
        val nextElics = pendingElicitations.filterNot { it.rpcId.toString() == target }
        if (nextPerms.size == pendingPermissions.size && nextElics.size == pendingElicitations.size) {
            return this
        }
        return copy(
            pendingPermissions = nextPerms,
            pendingElicitations = nextElics,
        )
    }

    fun withAgentExited(
        message: String = "Agent exited",
        nowMs: Long = System.currentTimeMillis(),
    ): AcpSessionState {
        val base = copy(pendingPermissions = emptyList(), pendingElicitations = emptyList())
        return if (turnActive) {
            base.withTurnEnded("agent_exited", error = message, nowMs = nowMs)
        } else {
            base.copy(stopReason = "agent_exited", error = message, lastActivityMs = nowMs)
        }
    }

    fun withUserEcho(
        text: String,
        nowMs: Long = System.currentTimeMillis(),
        id: String = "echo:${items.size}:$nowMs",
    ): AcpSessionState {
        val item = AcpTranscriptItem.User(
            id = id,
            text = text,
            tsMs = nowMs,
            messageId = null,
            isEcho = true,
        )
        return copy(items = items + item, lastActivityMs = nowMs, stopReason = null, error = null)
    }

    fun withRemovedItem(id: String): AcpSessionState {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return this
        val next = ArrayList<AcpTranscriptItem>(items.size - 1)
        for (i in items.indices) {
            if (i != idx) next.add(items[i])
        }
        return copy(items = next)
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
            pendingPermissions = emptyList(),
            pendingElicitations = emptyList(),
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
        val updatedSubagents = subagents.map { sa ->
            if (sa.status.isInFlightToolStatus()) sa.copy(status = "cancelled") else sa
        }
        val updatedTasks = backgroundTasks.map { task ->
            if (task.status.isInFlightToolStatus()) task.copy(status = "cancelled") else task
        }
        return copy(
            items = updatedItems,
            subagents = updatedSubagents,
            backgroundTasks = updatedTasks,
            turnActive = false,
            pendingPermissions = emptyList(),
            pendingElicitations = emptyList(),
            stopReason = "cancelled",
            lastActivityMs = nowMs,
        )
    }

    fun withPendingPermission(req: AcpPermissionRequest): AcpSessionState {
        val key = req.rpcId.toString()
        val existingIdx = pendingPermissions.indexOfFirst { it.rpcId.toString() == key }
        val next = if (existingIdx >= 0) {
            pendingPermissions.replaceAt(existingIdx, req)
        } else {
            pendingPermissions + req
        }
        return copy(pendingPermissions = next)
    }

    fun withoutPendingPermission(rpcId: Any? = null): AcpSessionState {
        if (pendingPermissions.isEmpty()) return this
        val next = if (rpcId == null) {
            pendingPermissions.drop(1)
        } else {
            val target = rpcId.toString()
            val filtered = pendingPermissions.filterNot { it.rpcId.toString() == target }
            if (filtered.size == pendingPermissions.size) return this
            filtered
        }
        return copy(pendingPermissions = next)
    }

    fun withPendingElicitation(req: AcpElicitationRequest): AcpSessionState {
        val key = req.rpcId.toString()
        val existingIdx = pendingElicitations.indexOfFirst { it.rpcId.toString() == key }
        val next = if (existingIdx >= 0) {
            pendingElicitations.replaceAt(existingIdx, req)
        } else {
            pendingElicitations + req
        }
        return copy(pendingElicitations = next)
    }

    fun withoutPendingElicitation(rpcId: Any? = null): AcpSessionState {
        if (pendingElicitations.isEmpty()) return this
        val next = if (rpcId == null) {
            pendingElicitations.drop(1)
        } else {
            val target = rpcId.toString()
            val filtered = pendingElicitations.filterNot { it.rpcId.toString() == target }
            if (filtered.size == pendingElicitations.size) return this
            filtered
        }
        return copy(pendingElicitations = next)
    }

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
        if (last is AcpTranscriptItem.User && last.isEcho && matchesUserEcho(last.text, text)) {
            val replaced = AcpTranscriptItem.User(
                id = messageId ?: last.id,
                text = text,
                tsMs = nowMs,
                messageId = messageId,
                isEcho = false,
            )
            return copy(items = items.dropLast(1) + replaced, lastActivityMs = nowMs)
        }

        // Only merge consecutive user chunks when they share a non-null messageId.
        if (last is AcpTranscriptItem.User && !last.isEcho && messageId != null && last.messageId == messageId) {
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
        if (last is AcpTranscriptItem.User && last.isEcho && matchesUserEcho(last.text, text)) {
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
        val merged = mergeToolCallItem(existing, toolCallId, update, isPatch, nowMs)
        val nextItems = if (idx >= 0) items.replaceAt(idx, merged) else items + merged
        val nextSubagents = syncParentSubagentFromToolCall(subagents, merged)
        return copy(items = nextItems, subagents = nextSubagents, lastActivityMs = nowMs)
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
        val entries = parsePlanEntries(update) ?: return this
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
        val parsed = parseUsageUpdate(update) ?: return this
        return copy(usage = parsed, lastActivityMs = nowMs)
    }

    private fun applyAvailableCommands(update: JSONObject, nowMs: Long): AcpSessionState {
        val specs = parseAvailableCommandsUpdate(update) ?: return this
        return copy(
            availableCommands = specs.map { it.name },
            availableCommandSpecs = specs,
            lastActivityMs = nowMs,
        )
    }
}

/**
 * Mutable O(1) transcript accumulator backed by an [ArrayList] and [HashMap] indices for
 * `toolCallId`, `messageId`, and item `id`. Used by [AcpClient] for replay staging and live
 * streaming so 1,851+ item replays run in O(N) total time instead of O(N^2).
 */
internal class AcpTranscriptAccumulator(initial: AcpSessionState = AcpSessionState()) {
    var sessionId: String = initial.sessionId
    var cwd: String = initial.cwd
    var title: String = initial.title
    var plan: List<AcpPlanEntry> = initial.plan
    var configOptions: List<AcpConfigOption> = initial.configOptions
    var currentModeId: String = initial.currentModeId
    var availableCommands: List<String> = initial.availableCommands
    var availableCommandSpecs: List<AcpCommand> = initial.availableCommandSpecs
    var usage: AcpUsage? = initial.usage
    var turnActive: Boolean = initial.turnActive
    var replaying: Boolean = initial.replaying
    var lastActivityMs: Long = initial.lastActivityMs
    var stopReason: String? = initial.stopReason
    var error: String? = initial.error
    var subagents: List<AcpSubagent> = initial.subagents
    var backgroundTasks: List<AcpBackgroundTask> = initial.backgroundTasks

    private val items = ArrayList<AcpTranscriptItem>(initial.items.size.coerceAtLeast(16))
    private val idIndex = HashMap<String, Int>()
    private val toolCallIndex = HashMap<String, Int>()
    private val userMsgIndex = HashMap<String, Int>()
    private val assistantMsgIndex = HashMap<String, Int>()
    private val thoughtMsgIndex = HashMap<String, Int>()
    private var lastUserIdx: Int = -1
    private var lastPlanIdx: Int = -1
    private var nextSeq: Long = initial.items.size.toLong()

    private val pendingPermissions = ArrayList<AcpPermissionRequest>(initial.pendingPermissions)
    private val pendingElicitations = ArrayList<AcpElicitationRequest>(initial.pendingElicitations)

    init {
        for (item in initial.items) {
            appendItem(item)
        }
    }

    val itemCount: Int get() = items.size

    fun pendingPermission(): AcpPermissionRequest? = pendingPermissions.firstOrNull()

    fun pendingElicitation(): AcpElicitationRequest? = pendingElicitations.firstOrNull()

    fun pendingPermissionsSnapshot(): List<AcpPermissionRequest> = ArrayList(pendingPermissions)

    fun pendingElicitationsSnapshot(): List<AcpElicitationRequest> = ArrayList(pendingElicitations)

    fun snapshot(): AcpSessionState = AcpSessionState(
        sessionId = sessionId,
        cwd = cwd,
        title = title,
        items = ArrayList(items),
        plan = plan,
        configOptions = configOptions,
        currentModeId = currentModeId,
        availableCommands = availableCommands,
        availableCommandSpecs = availableCommandSpecs,
        usage = usage,
        turnActive = turnActive,
        pendingPermissions = ArrayList(pendingPermissions),
        pendingElicitations = ArrayList(pendingElicitations),
        replaying = replaying,
        lastActivityMs = lastActivityMs,
        stopReason = stopReason,
        error = error,
        subagents = subagents,
        backgroundTasks = backgroundTasks,
    )

    fun applyUpdate(
        update: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
        ignoreParentToolUseId: Boolean = false,
    ): Boolean {
        val kind = update.optCleanString("sessionUpdate").ifBlank { update.optCleanString("type") }
        val parentToolUseId = if (ignoreParentToolUseId) null else extractParentToolUseId(update)
        if (parentToolUseId != null && isSubagentChildUpdateKind(kind)) {
            val nextSubagents = upsertSubagentChildUpdate(
                subagents = subagents,
                items = items,
                parentToolUseId = parentToolUseId,
                update = update,
                kind = kind,
                nowMs = nowMs,
            ) ?: return false
            subagents = nextSubagents
            lastActivityMs = nowMs
            return true
        }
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
            "config_option_update" -> {
                configOptions = parseConfigOptions(update.optJSONArray("configOptions"))
                lastActivityMs = nowMs
                true
            }
            "current_mode_update" -> {
                currentModeId = update.optCleanString("currentModeId")
                    .ifBlank { update.optCleanString("modeId") }
                lastActivityMs = nowMs
                true
            }
            "session_info_update" -> {
                title = update.optNullableString("title") ?: title
                cwd = update.optNullableString("cwd") ?: cwd
                lastActivityMs = nowMs
                true
            }
            "usage_update" -> {
                val parsed = parseUsageUpdate(update) ?: return false
                usage = parsed
                lastActivityMs = nowMs
                true
            }
            "available_commands_update" -> {
                val specs = parseAvailableCommandsUpdate(update) ?: return false
                availableCommands = specs.map { it.name }
                availableCommandSpecs = specs
                lastActivityMs = nowMs
                true
            }
            "state_update" -> {
                applyStateUpdate(update, nowMs)
                true
            }
            "background_tasks_changed" -> applyBackgroundTasksChanged(update, nowMs)
            "task_notification" -> applyTaskNotification(update, nowMs)
            else -> false
        }
    }

    fun applyBackgroundTasksChanged(
        params: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val parsed = parseBackgroundTasksChanged(params) ?: return false
        backgroundTasks = parsed
        lastActivityMs = nowMs
        return true
    }

    fun applyTaskNotification(
        params: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val result = reduceTaskNotification(backgroundTasks, subagents, params) ?: return false
        backgroundTasks = result.first
        subagents = result.second
        lastActivityMs = nowMs
        return true
    }

    fun applySdkMessage(
        params: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val msg = unwrapSdkMessage(params) ?: return false
        val type = msg.optCleanString("type")
        val subtype = msg.optCleanString("subtype")
        if (subtype == "background_tasks_changed" || type == "background_tasks_changed") {
            return applyBackgroundTasksChanged(msg, nowMs)
        }
        if (subtype == "task_notification" || type == "task_notification") {
            return applyTaskNotification(msg, nowMs)
        }
        val parentToolUseId = extractParentToolUseId(msg) ?: extractParentToolUseId(params)
        if (parentToolUseId != null) {
            val nextSubagents = upsertSubagentSdkMessage(
                subagents = subagents,
                items = items,
                parentToolUseId = parentToolUseId,
                msg = msg,
                nowMs = nowMs,
            ) ?: return false
            subagents = nextSubagents
            lastActivityMs = nowMs
            return true
        }
        return false
    }

    fun applyStateUpdate(params: JSONObject, nowMs: Long = System.currentTimeMillis()) {
        turnActive = when {
            params.has("turnActive") && !params.isNull("turnActive") -> params.optBoolean("turnActive")
            params.has("turn_active") && !params.isNull("turn_active") -> params.optBoolean("turn_active")
            params.has("active") && !params.isNull("active") -> params.optBoolean("active")
            else -> turnActive
        }
        stopReason = when {
            params.has("stopReason") -> params.optNullableString("stopReason")
            params.has("stop_reason") -> params.optNullableString("stop_reason")
            else -> stopReason
        }
        lastActivityMs = nowMs
    }

    fun appendUserEcho(text: String, nowMs: Long = System.currentTimeMillis()): String {
        val id = "echo:${nextSeq++}:$nowMs"
        val item = AcpTranscriptItem.User(
            id = id,
            text = text,
            tsMs = nowMs,
            messageId = null,
            isEcho = true,
        )
        appendItem(item)
        lastActivityMs = nowMs
        stopReason = null
        error = null
        return id
    }

    fun removeById(id: String): Boolean {
        val idx = idIndex[id] ?: return false
        val removed = items.removeAt(idx)
        if (idx == items.size) {
            idIndex.remove(removed.id)
            when (removed) {
                is AcpTranscriptItem.User -> {
                    userMsgIndex.remove(removed.id)
                    removed.messageId?.let { userMsgIndex.remove(it) }
                    if (lastUserIdx == idx) {
                        lastUserIdx = items.indexOfLast { it is AcpTranscriptItem.User }
                    }
                }
                is AcpTranscriptItem.Assistant -> {
                    assistantMsgIndex.remove(removed.id)
                    removed.messageId?.let { assistantMsgIndex.remove(it) }
                }
                is AcpTranscriptItem.Thought -> {
                    thoughtMsgIndex.remove(removed.id)
                    removed.messageId?.let { thoughtMsgIndex.remove(it) }
                }
                is AcpTranscriptItem.ToolCall -> {
                    toolCallIndex.remove(removed.toolCallId)
                }
                is AcpTranscriptItem.Plan -> {
                    if (lastPlanIdx == idx) {
                        lastPlanIdx = items.indexOfLast { it is AcpTranscriptItem.Plan }
                    }
                }
                is AcpTranscriptItem.StopNote -> Unit
            }
        } else {
            rebuildIndices()
        }
        return true
    }

    fun markTurnStarted(nowMs: Long = System.currentTimeMillis()) {
        turnActive = true
        stopReason = null
        error = null
        lastActivityMs = nowMs
    }

    fun appendStopNote(
        message: String,
        stopReason: String = "notice",
        isError: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (message.isBlank()) return
        appendItem(
            AcpTranscriptItem.StopNote(
                id = "stop:${nextSeq++}:$nowMs",
                stopReason = stopReason,
                message = message,
                isError = isError,
                tsMs = nowMs,
            ),
        )
        lastActivityMs = nowMs
    }

    fun markTurnEnded(
        stopReason: String,
        error: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (error != null && error.isNotBlank()) {
            appendItem(
                AcpTranscriptItem.StopNote(
                    id = "stop:${nextSeq++}:$nowMs",
                    stopReason = stopReason,
                    message = error,
                    isError = true,
                    tsMs = nowMs,
                ),
            )
        }
        turnActive = false
        pendingPermissions.clear()
        pendingElicitations.clear()
        this.stopReason = stopReason
        this.error = error
        lastActivityMs = nowMs
    }

    fun markCancelRequested(nowMs: Long = System.currentTimeMillis()) {
        for (i in items.indices) {
            val item = items[i]
            if (item is AcpTranscriptItem.ToolCall && item.status.isInFlightToolStatus()) {
                items[i] = item.copy(status = "cancelled", tsMs = nowMs)
            }
        }
        subagents = subagents.map { sa ->
            if (sa.status.isInFlightToolStatus()) sa.copy(status = "cancelled") else sa
        }
        backgroundTasks = backgroundTasks.map { task ->
            if (task.status.isInFlightToolStatus()) task.copy(status = "cancelled") else task
        }
        turnActive = false
        pendingPermissions.clear()
        pendingElicitations.clear()
        stopReason = "cancelled"
        lastActivityMs = nowMs
    }

    fun markAgentExited(
        message: String = "Agent exited",
        nowMs: Long = System.currentTimeMillis(),
    ) {
        pendingPermissions.clear()
        pendingElicitations.clear()
        if (turnActive) {
            markTurnEnded("agent_exited", error = message, nowMs = nowMs)
        } else {
            stopReason = "agent_exited"
            error = message
            lastActivityMs = nowMs
        }
    }

    fun markDisconnected() {
        if (turnActive) {
            turnActive = false
        }
    }

    fun addPendingPermission(req: AcpPermissionRequest) {
        val key = req.rpcId.toString()
        val idx = pendingPermissions.indexOfFirst { it.rpcId.toString() == key }
        if (idx >= 0) {
            pendingPermissions[idx] = req
        } else {
            pendingPermissions.add(req)
        }
    }

    fun removePendingPermission(rpcId: Any? = null): AcpPermissionRequest? {
        if (pendingPermissions.isEmpty()) return null
        return if (rpcId == null) {
            pendingPermissions.removeAt(0)
        } else {
            val target = rpcId.toString()
            val idx = pendingPermissions.indexOfFirst { it.rpcId.toString() == target }
            if (idx >= 0) pendingPermissions.removeAt(idx) else null
        }
    }

    fun addPendingElicitation(req: AcpElicitationRequest) {
        val key = req.rpcId.toString()
        val idx = pendingElicitations.indexOfFirst { it.rpcId.toString() == key }
        if (idx >= 0) {
            pendingElicitations[idx] = req
        } else {
            pendingElicitations.add(req)
        }
    }

    fun removePendingElicitation(rpcId: Any? = null): AcpElicitationRequest? {
        if (pendingElicitations.isEmpty()) return null
        return if (rpcId == null) {
            pendingElicitations.removeAt(0)
        } else {
            val target = rpcId.toString()
            val idx = pendingElicitations.indexOfFirst { it.rpcId.toString() == target }
            if (idx >= 0) pendingElicitations.removeAt(idx) else null
        }
    }

    fun resolveRequest(rpcId: Any): Boolean {
        val target = rpcId.toString()
        val removedPerm = pendingPermissions.removeAll { it.rpcId.toString() == target }
        val removedElic = pendingElicitations.removeAll { it.rpcId.toString() == target }
        return removedPerm || removedElic
    }

    fun setSessionInfo(sessionId: String, cwd: String = this.cwd, title: String = this.title) {
        this.sessionId = sessionId
        this.cwd = cwd
        this.title = title
    }

    fun applySessionResponse(
        sessionId: String,
        cwd: String,
        configOptions: List<AcpConfigOption>?,
        currentModeId: String?,
    ) {
        if (sessionId.isNotBlank()) this.sessionId = sessionId
        if (cwd.isNotBlank()) this.cwd = cwd
        if (configOptions != null) this.configOptions = configOptions
        if (currentModeId != null) this.currentModeId = currentModeId
    }

    fun updateConfigOptionValue(configId: String, value: String) {
        configOptions = configOptions.map { opt ->
            if (opt.id == configId) opt.copy(currentValue = value) else opt
        }
    }

    private fun applyUserChunk(update: JSONObject, nowMs: Long): Boolean {
        val text = extractContentText(update.opt("content"))
        if (text.isEmpty()) return false
        val messageId = update.optNullableString("messageId")
        val lastIdx = items.lastIndex
        val last = if (lastIdx >= 0) items[lastIdx] else null

        if (last is AcpTranscriptItem.User && last.isEcho && matchesUserEcho(last.text, text)) {
            val replaced = AcpTranscriptItem.User(
                id = messageId ?: last.id,
                text = text,
                tsMs = nowMs,
                messageId = messageId,
                isEcho = false,
            )
            replaceItem(lastIdx, replaced)
            lastActivityMs = nowMs
            return true
        }

        if (last is AcpTranscriptItem.User && !last.isEcho && messageId != null && last.messageId == messageId) {
            replaceItem(lastIdx, last.copy(text = last.text + text, tsMs = nowMs))
            lastActivityMs = nowMs
            return true
        }

        val item = AcpTranscriptItem.User(
            id = messageId ?: "u:${nextSeq++}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
            isEcho = false,
        )
        appendItem(item)
        lastActivityMs = nowMs
        return true
    }

    private fun applyAssistantChunk(update: JSONObject, nowMs: Long): Boolean {
        val text = extractContentText(update.opt("content"))
        if (text.isEmpty()) return false
        val messageId = update.optNullableString("messageId")
        val lastIdx = items.lastIndex
        val last = if (lastIdx >= 0) items[lastIdx] else null
        if (last is AcpTranscriptItem.Assistant && last.messageId == messageId) {
            replaceItem(lastIdx, last.copy(text = last.text + text, tsMs = nowMs))
            lastActivityMs = nowMs
            return true
        }
        val item = AcpTranscriptItem.Assistant(
            id = messageId ?: "a:${nextSeq++}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
        )
        appendItem(item)
        lastActivityMs = nowMs
        return true
    }

    private fun applyThoughtChunk(update: JSONObject, nowMs: Long): Boolean {
        val text = extractContentText(update.opt("content"))
        if (text.isEmpty()) return false
        val messageId = update.optNullableString("messageId")
        val lastIdx = items.lastIndex
        val last = if (lastIdx >= 0) items[lastIdx] else null
        if (last is AcpTranscriptItem.Thought && last.messageId == messageId) {
            replaceItem(lastIdx, last.copy(text = last.text + text, tsMs = nowMs))
            lastActivityMs = nowMs
            return true
        }
        val item = AcpTranscriptItem.Thought(
            id = messageId ?: "t:${nextSeq++}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
        )
        appendItem(item)
        lastActivityMs = nowMs
        return true
    }

    private fun applyUserUpsert(update: JSONObject, nowMs: Long): Boolean {
        val text = extractContentText(update.opt("content"))
        val messageId = update.optNullableString("messageId") ?: update.optNullableString("id")
        if (messageId != null) {
            val idx = userMsgIndex[messageId]
            if (idx != null && idx < items.size) {
                val existing = items[idx] as? AcpTranscriptItem.User
                if (existing != null) {
                    replaceItem(idx, existing.copy(text = text, tsMs = nowMs, isEcho = false))
                    lastActivityMs = nowMs
                    return true
                }
            }
        }
        val lastIdx = items.lastIndex
        val last = if (lastIdx >= 0) items[lastIdx] else null
        if (last is AcpTranscriptItem.User && last.isEcho && matchesUserEcho(last.text, text)) {
            val next = AcpTranscriptItem.User(
                id = messageId ?: last.id,
                text = text,
                tsMs = nowMs,
                messageId = messageId,
                isEcho = false,
            )
            replaceItem(lastIdx, next)
            lastActivityMs = nowMs
            return true
        }
        val item = AcpTranscriptItem.User(
            id = messageId ?: "u:${nextSeq++}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
            isEcho = false,
        )
        appendItem(item)
        lastActivityMs = nowMs
        return true
    }

    private fun applyAssistantUpsert(update: JSONObject, nowMs: Long): Boolean {
        val text = extractContentText(update.opt("content"))
        val messageId = update.optNullableString("messageId") ?: update.optNullableString("id")
        if (messageId != null) {
            val idx = assistantMsgIndex[messageId]
            if (idx != null && idx < items.size) {
                val existing = items[idx] as? AcpTranscriptItem.Assistant
                if (existing != null) {
                    replaceItem(idx, existing.copy(text = text, tsMs = nowMs))
                    lastActivityMs = nowMs
                    return true
                }
            }
        }
        val item = AcpTranscriptItem.Assistant(
            id = messageId ?: "a:${nextSeq++}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
        )
        appendItem(item)
        lastActivityMs = nowMs
        return true
    }

    private fun applyThoughtUpsert(update: JSONObject, nowMs: Long): Boolean {
        val text = extractContentText(update.opt("content"))
        val messageId = update.optNullableString("messageId") ?: update.optNullableString("id")
        if (messageId != null) {
            val idx = thoughtMsgIndex[messageId]
            if (idx != null && idx < items.size) {
                val existing = items[idx] as? AcpTranscriptItem.Thought
                if (existing != null) {
                    replaceItem(idx, existing.copy(text = text, tsMs = nowMs))
                    lastActivityMs = nowMs
                    return true
                }
            }
        }
        val item = AcpTranscriptItem.Thought(
            id = messageId ?: "t:${nextSeq++}:$nowMs",
            text = text,
            tsMs = nowMs,
            messageId = messageId,
        )
        appendItem(item)
        lastActivityMs = nowMs
        return true
    }

    private fun applyToolCall(update: JSONObject, isPatch: Boolean, nowMs: Long): Boolean {
        val toolCallId = update.optCleanString("toolCallId").ifBlank { update.optCleanString("id") }
        if (toolCallId.isBlank()) return false
        val idx = toolCallIndex[toolCallId]
        val existing = if (idx != null && idx < items.size) items[idx] as? AcpTranscriptItem.ToolCall else null
        val merged = mergeToolCallItem(existing, toolCallId, update, isPatch, nowMs)
        if (idx != null && existing != null) {
            replaceItem(idx, merged)
        } else {
            appendItem(merged)
        }
        subagents = syncParentSubagentFromToolCall(subagents, merged)
        lastActivityMs = nowMs
        return true
    }

    private fun applyToolCallContentChunk(update: JSONObject, nowMs: Long): Boolean {
        val toolCallId = update.optCleanString("toolCallId").ifBlank { update.optCleanString("id") }
        if (toolCallId.isBlank()) return false
        val chunk = extractToolContentChunkText(update)
        if (chunk.isEmpty()) return false

        val idx = toolCallIndex[toolCallId]
        val existing = if (idx != null && idx < items.size) items[idx] as? AcpTranscriptItem.ToolCall else null
        if (idx != null && existing != null) {
            replaceItem(idx, existing.copy(contentText = existing.contentText + chunk, tsMs = nowMs))
        } else {
            appendItem(
                AcpTranscriptItem.ToolCall(
                    id = "tc:$toolCallId",
                    toolCallId = toolCallId,
                    title = "",
                    kind = "",
                    status = "in_progress",
                    contentText = chunk,
                    tsMs = nowMs,
                ),
            )
        }
        lastActivityMs = nowMs
        return true
    }

    private fun applyPlan(update: JSONObject, nowMs: Long): Boolean {
        val entries = parsePlanEntries(update) ?: return false
        if (lastPlanIdx > lastUserIdx && lastPlanIdx >= 0 && lastPlanIdx < items.size) {
            val prev = items[lastPlanIdx] as? AcpTranscriptItem.Plan
            if (prev != null) {
                replaceItem(lastPlanIdx, prev.copy(entries = entries, tsMs = nowMs))
            } else {
                appendItem(AcpTranscriptItem.Plan(id = "plan:${nextSeq++}:$nowMs", entries = entries, tsMs = nowMs))
            }
        } else {
            appendItem(AcpTranscriptItem.Plan(id = "plan:${nextSeq++}:$nowMs", entries = entries, tsMs = nowMs))
        }
        plan = entries
        lastActivityMs = nowMs
        return true
    }

    private fun appendItem(item: AcpTranscriptItem) {
        val idx = items.size
        items.add(item)
        indexItem(idx, item)
    }

    private fun replaceItem(idx: Int, item: AcpTranscriptItem) {
        val prev = items[idx]
        if (prev.id != item.id) {
            idIndex.remove(prev.id)
            if (prev is AcpTranscriptItem.User) userMsgIndex.remove(prev.id)
            if (prev is AcpTranscriptItem.Assistant) assistantMsgIndex.remove(prev.id)
            if (prev is AcpTranscriptItem.Thought) thoughtMsgIndex.remove(prev.id)
        }
        items[idx] = item
        indexItem(idx, item)
    }

    private fun indexItem(idx: Int, item: AcpTranscriptItem) {
        idIndex[item.id] = idx
        when (item) {
            is AcpTranscriptItem.User -> {
                if (idx > lastUserIdx) lastUserIdx = idx
                userMsgIndex[item.id] = idx
                item.messageId?.let { userMsgIndex[it] = idx }
            }
            is AcpTranscriptItem.Assistant -> {
                assistantMsgIndex[item.id] = idx
                item.messageId?.let { assistantMsgIndex[it] = idx }
            }
            is AcpTranscriptItem.Thought -> {
                thoughtMsgIndex[item.id] = idx
                item.messageId?.let { thoughtMsgIndex[it] = idx }
            }
            is AcpTranscriptItem.ToolCall -> {
                toolCallIndex[item.toolCallId] = idx
            }
            is AcpTranscriptItem.Plan -> {
                if (idx > lastPlanIdx) lastPlanIdx = idx
            }
            is AcpTranscriptItem.StopNote -> Unit
        }
    }

    private fun rebuildIndices() {
        idIndex.clear()
        toolCallIndex.clear()
        userMsgIndex.clear()
        assistantMsgIndex.clear()
        thoughtMsgIndex.clear()
        lastUserIdx = -1
        lastPlanIdx = -1
        for (i in items.indices) {
            indexItem(i, items[i])
        }
    }
}

private fun matchesUserEcho(echoText: String, incomingText: String): Boolean {
    if (echoText == incomingText || echoText.trim() == incomingText.trim()) return true
    if (incomingText.isNotEmpty() && echoText.startsWith(incomingText)) return true
    val trimmedEcho = echoText.trimStart()
    val trimmedIncoming = incomingText.trimStart()
    return trimmedIncoming.isNotEmpty() && trimmedEcho.startsWith(trimmedIncoming)
}

private fun mergeToolCallItem(
    existing: AcpTranscriptItem.ToolCall?,
    toolCallId: String,
    update: JSONObject,
    isPatch: Boolean,
    nowMs: Long,
): AcpTranscriptItem.ToolCall {
    val newTitle = update.optNullableString("title")
    val newKind = update.optNullableString("kind")
    val newStatus = update.optNullableString("status")
    val rawInputObj = if (update.has("rawInput") && !update.isNull("rawInput")) update.opt("rawInput") else null
    val rawOutputObj = if (update.has("rawOutput") && !update.isNull("rawOutput")) update.opt("rawOutput") else null
    val newRawInput = rawInputToString(rawInputObj)
    val newRawOutput = rawInputToString(rawOutputObj)
    val newPreview = extractCommandPreview(rawInputObj)
    val newContentText = extractToolContentText(update.optJSONArray("content"))

    return if (existing == null) {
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
}

private fun parsePlanEntries(update: JSONObject): List<AcpPlanEntry>? {
    val arr = update.optJSONArray("entries") ?: return null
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
    return entries
}

private fun parseUsageUpdate(update: JSONObject): AcpUsage? {
    val used = update.optLong("used", -1L)
    val size = update.optLong("size", update.optLong("max", update.optLong("limit", -1L)))
    if (used < 0L || size <= 0L) return null
    val cost = update.optJSONObject("cost")
    val costAmount = if (cost != null && cost.has("amount") && !cost.isNull("amount")) cost.optDouble("amount") else null
    val costCurrency = cost?.optNullableString("currency")
    return AcpUsage(used = used, size = size, costAmount = costAmount, costCurrency = costCurrency)
}

private fun parseAvailableCommandsUpdate(update: JSONObject): List<AcpCommand>? {
    val arr = update.optJSONArray("availableCommands") ?: return null
    val specs = ArrayList<AcpCommand>(arr.length())
    for (i in 0 until arr.length()) {
        val entry = arr.opt(i)
        when (entry) {
            is String -> if (entry.isNotBlank()) specs.add(AcpCommand(name = entry))
            is JSONObject -> {
                val name = entry.optCleanString("name").takeIf { it.isNotBlank() } ?: continue
                val description = entry.optCleanString("description")
                val inputHint = entry.optJSONObject("input")?.optCleanString("hint").orEmpty()
                    .ifBlank { entry.optCleanString("inputHint") }
                specs.add(AcpCommand(name = name, description = description, inputHint = inputHint))
            }
        }
    }
    return specs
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
        "image" -> "[image]"
        "audio" -> "[audio]"
        "terminal" -> {
            val text = obj.optCleanString("text")
                .ifBlank { obj.optCleanString("output") }
                .ifBlank { obj.optCleanString("command") }
            val tid = obj.optCleanString("terminalId").ifBlank { obj.optCleanString("terminal_id") }
            when {
                text.isNotBlank() -> text
                tid.isNotBlank() -> "[terminal: $tid]"
                else -> "[terminal]"
            }
        }
        "resource_link" -> obj.optCleanString("name").ifBlank { obj.optCleanString("uri") }.ifBlank { "[resource]" }
        "resource" -> obj.optJSONObject("resource")?.let { res ->
            res.optCleanString("text").ifBlank { res.optCleanString("uri") }
        }.orEmpty().ifBlank { "[resource]" }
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

private fun isSubagentChildUpdateKind(kind: String): Boolean = when (kind) {
    "agent_message_chunk",
    "agent_thought_chunk",
    "agent_message",
    "agent_thought",
    "tool_call",
    "tool_call_update",
    "tool_call_content_chunk",
    -> true
    else -> false
}

internal fun extractParentToolUseId(obj: JSONObject): String? {
    for (key in listOf("parentToolUseId", "parent_tool_use_id")) {
        obj.optNullableString(key)?.takeIf { it.isNotBlank() }?.let { return it }
    }
    for (metaKey in listOf("_meta", "meta")) {
        val meta = obj.optJSONObject(metaKey) ?: continue
        for (key in listOf("parentToolUseId", "parent_tool_use_id")) {
            meta.optNullableString(key)?.takeIf { it.isNotBlank() }?.let { return it }
        }
    }
    return null
}

private fun normalizeSubagentStatus(status: String): String = when (status.lowercase()) {
    "pending", "in_progress", "running", "" -> "running"
    "completed", "done", "succeeded", "success" -> "completed"
    "failed", "error" -> "failed"
    "cancelled", "canceled", "stopped", "killed" -> "cancelled"
    else -> status
}

private fun syncParentSubagentFromToolCall(
    subagents: List<AcpSubagent>,
    toolCall: AcpTranscriptItem.ToolCall,
): List<AcpSubagent> {
    val idx = subagents.indexOfFirst { it.id == toolCall.toolCallId }
    if (idx < 0) return subagents
    val current = subagents[idx]
    val next = current.copy(
        label = toolCall.title.ifBlank { current.label },
        prompt = toolCall.commandPreview.ifBlank { current.prompt },
        toolName = toolCall.kind.ifBlank { current.toolName },
        status = normalizeSubagentStatus(toolCall.status),
        startedAtMs = if (current.startedAtMs > 0L) current.startedAtMs else toolCall.tsMs,
    )
    return if (next == current) subagents else subagents.replaceAt(idx, next)
}

private fun findOrCreateSubagent(
    subagents: List<AcpSubagent>,
    items: List<AcpTranscriptItem>,
    parentToolUseId: String,
    nowMs: Long,
): Pair<Int, AcpSubagent> {
    val existingIdx = subagents.indexOfFirst { it.id == parentToolUseId }
    if (existingIdx >= 0) return existingIdx to subagents[existingIdx]
    val parentTool = items.firstOrNull {
        it is AcpTranscriptItem.ToolCall && it.toolCallId == parentToolUseId
    } as? AcpTranscriptItem.ToolCall
    val created = AcpSubagent(
        id = parentToolUseId,
        label = parentTool?.title?.takeIf { it.isNotBlank() }
            ?: parentTool?.commandPreview?.takeIf { it.isNotBlank() }
            ?: parentToolUseId,
        prompt = parentTool?.commandPreview.orEmpty(),
        status = parentTool?.let { normalizeSubagentStatus(it.status) } ?: "running",
        toolName = parentTool?.let { it.kind.ifBlank { it.title } }.orEmpty(),
        startedAtMs = parentTool?.tsMs?.takeIf { it > 0L } ?: nowMs,
        items = emptyList(),
    )
    return -1 to created
}

internal const val MAX_SUBAGENT_ITEMS = 200
internal const val MAX_SUBAGENTS = 64

private fun capSubagentItems(items: List<AcpTranscriptItem>): List<AcpTranscriptItem> =
    if (items.size <= MAX_SUBAGENT_ITEMS) items else items.subList(items.size - MAX_SUBAGENT_ITEMS, items.size).toList()

private fun capSubagents(subagents: List<AcpSubagent>): List<AcpSubagent> =
    if (subagents.size <= MAX_SUBAGENTS) subagents else subagents.subList(subagents.size - MAX_SUBAGENTS, subagents.size).toList()

private fun upsertSubagentChildUpdate(
    subagents: List<AcpSubagent>,
    items: List<AcpTranscriptItem>,
    parentToolUseId: String,
    update: JSONObject,
    kind: String,
    nowMs: Long,
): List<AcpSubagent>? {
    val (idx, current) = findOrCreateSubagent(subagents, items, parentToolUseId, nowMs)
    val childState = AcpSessionState(items = current.items)
        .applyUpdate(update, nowMs = nowMs, ignoreParentToolUseId = true)
    val nextItems = capSubagentItems(childState.items)
    if (idx >= 0 && nextItems == current.items) return null
    val updated = current.copy(items = nextItems)
    return if (idx >= 0) subagents.replaceAt(idx, updated) else capSubagents(subagents + updated)
}

private fun unwrapSdkMessage(params: JSONObject): JSONObject? {
    val nested = params.optJSONObject("message") ?: params.optJSONObject("sdkMessage")
    return nested ?: params.takeIf { it.length() > 0 }
}

private fun upsertSubagentSdkMessage(
    subagents: List<AcpSubagent>,
    items: List<AcpTranscriptItem>,
    parentToolUseId: String,
    msg: JSONObject,
    nowMs: Long,
): List<AcpSubagent>? {
    val type = msg.optCleanString("type")
    val (idx, current) = findOrCreateSubagent(subagents, items, parentToolUseId, nowMs)
    val nextItems = ArrayList(current.items)
    var changed = idx < 0

    val contentBlocks = msg.optJSONObject("message")?.optJSONArray("content")
        ?: msg.optJSONArray("content")
    if (contentBlocks != null) {
        for (i in 0 until contentBlocks.length()) {
            val block = contentBlocks.optJSONObject(i) ?: continue
            when (block.optCleanString("type")) {
                "text" -> {
                    val text = block.optCleanString("text")
                    if (text.isNotEmpty()) {
                        nextItems.add(
                            AcpTranscriptItem.Assistant(
                                id = "sa:$parentToolUseId:a:${nextItems.size}:$nowMs",
                                text = text,
                                tsMs = nowMs,
                            ),
                        )
                        changed = true
                    }
                }
                "thinking" -> {
                    val text = block.optCleanString("thinking").ifBlank { block.optCleanString("text") }
                    if (text.isNotEmpty()) {
                        nextItems.add(
                            AcpTranscriptItem.Thought(
                                id = "sa:$parentToolUseId:t:${nextItems.size}:$nowMs",
                                text = text,
                                tsMs = nowMs,
                            ),
                        )
                        changed = true
                    }
                }
                "tool_use" -> {
                    val tid = block.optCleanString("id").ifBlank { "tu:$i" }
                    val name = block.optCleanString("name")
                    val input = block.opt("input")
                    val existingIdx = nextItems.indexOfFirst {
                        it is AcpTranscriptItem.ToolCall && it.toolCallId == tid
                    }
                    val tc = AcpTranscriptItem.ToolCall(
                        id = "tc:$tid",
                        toolCallId = tid,
                        title = name,
                        kind = name,
                        status = "in_progress",
                        commandPreview = extractCommandPreview(input),
                        rawInput = rawInputToString(input),
                        tsMs = nowMs,
                    )
                    if (existingIdx >= 0) nextItems[existingIdx] = tc else nextItems.add(tc)
                    changed = true
                }
                "tool_result" -> {
                    val tid = block.optCleanString("tool_use_id").ifBlank { block.optCleanString("toolUseId") }
                    val isErr = block.optBoolean("is_error", block.optBoolean("isError", false))
                    val out = extractContentText(block.opt("content"))
                    val existingIdx = nextItems.indexOfFirst {
                        it is AcpTranscriptItem.ToolCall && it.toolCallId == tid
                    }
                    if (existingIdx >= 0) {
                        val prev = nextItems[existingIdx] as AcpTranscriptItem.ToolCall
                        nextItems[existingIdx] = prev.copy(
                            status = if (isErr) "failed" else "completed",
                            contentText = out.ifBlank { prev.contentText },
                            isError = isErr,
                            tsMs = nowMs,
                        )
                        changed = true
                    }
                }
            }
        }
    } else if (type == "assistant" || type == "text") {
        val text = extractContentText(msg.opt("content"))
            .ifBlank { msg.optCleanString("text") }
        if (text.isNotEmpty()) {
            nextItems.add(
                AcpTranscriptItem.Assistant(
                    id = "sa:$parentToolUseId:a:${nextItems.size}:$nowMs",
                    text = text,
                    tsMs = nowMs,
                ),
            )
            changed = true
        }
    }

    if (!changed) return null
    val updated = current.copy(items = capSubagentItems(nextItems))
    return if (idx >= 0) subagents.replaceAt(idx, updated) else capSubagents(subagents + updated)
}

private fun parseBackgroundTasksChanged(params: JSONObject): List<AcpBackgroundTask>? {
    val msg = params.optJSONObject("message") ?: params.optJSONObject("sdkMessage") ?: params
    val arr = when {
        msg.has("tasks") -> msg.optJSONArray("tasks")
        msg.has("backgroundTasks") -> msg.optJSONArray("backgroundTasks")
        msg.has("background_tasks") -> msg.optJSONArray("background_tasks")
        else -> null
    } ?: return null

    val out = ArrayList<AcpBackgroundTask>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optCleanString("id")
            .ifBlank { obj.optCleanString("task_id") }
            .ifBlank { obj.optCleanString("taskId") }
            .ifBlank { "task:$i" }
        val label = obj.optCleanString("label")
            .ifBlank { obj.optCleanString("description") }
            .ifBlank { obj.optCleanString("summary") }
            .ifBlank { obj.optCleanString("title") }
            .ifBlank { obj.optCleanString("command") }
            .ifBlank { obj.optCleanString("name") }
            .ifBlank { id }
        val status = obj.optCleanString("status")
            .ifBlank { obj.optCleanString("state") }
            .ifBlank { "running" }
        val detail = obj.optCleanString("detail")
            .ifBlank { obj.optCleanString("output") }
            .ifBlank { obj.optCleanString("error") }
            .ifBlank { obj.optCleanString("output_file") }
            .ifBlank { obj.optCleanString("outputFile") }
            .ifBlank {
                obj.optCleanString("summary").takeIf { it != label }.orEmpty()
            }
        out.add(AcpBackgroundTask(id = id, label = label, status = status, detail = detail))
    }
    return out
}

private fun reduceTaskNotification(
    tasks: List<AcpBackgroundTask>,
    subagents: List<AcpSubagent>,
    params: JSONObject,
): Pair<List<AcpBackgroundTask>, List<AcpSubagent>>? {
    val msg = params.optJSONObject("message") ?: params.optJSONObject("sdkMessage") ?: params
    val taskId = msg.optCleanString("task_id")
        .ifBlank { msg.optCleanString("taskId") }
        .ifBlank { msg.optCleanString("id") }
    val toolUseId = msg.optCleanString("tool_use_id")
        .ifBlank { msg.optCleanString("toolUseId") }
    val effectiveId = taskId.ifBlank { toolUseId }
    if (effectiveId.isBlank()) return null

    val status = msg.optCleanString("status")
        .ifBlank { msg.optCleanString("state") }
        .ifBlank { "completed" }
    val label = msg.optCleanString("label")
        .ifBlank { msg.optCleanString("summary") }
        .ifBlank { msg.optCleanString("description") }
        .ifBlank { msg.optCleanString("title") }
    val detail = msg.optCleanString("detail")
        .ifBlank { msg.optCleanString("output") }
        .ifBlank { msg.optCleanString("error") }
        .ifBlank { msg.optCleanString("output_file") }
        .ifBlank { msg.optCleanString("outputFile") }

    val taskIdx = tasks.indexOfFirst { it.id == effectiveId || (taskId.isNotBlank() && it.id == taskId) }
    val nextTasks = if (taskIdx >= 0) {
        val prev = tasks[taskIdx]
        tasks.replaceAt(
            taskIdx,
            prev.copy(
                label = label.ifBlank { prev.label },
                status = status,
                detail = detail.ifBlank { prev.detail },
            ),
        )
    } else {
        tasks + AcpBackgroundTask(
            id = effectiveId,
            label = label.ifBlank { effectiveId },
            status = status,
            detail = detail,
        )
    }

    val saIdx = subagents.indexOfFirst {
        it.id == effectiveId ||
            (toolUseId.isNotBlank() && it.id == toolUseId) ||
            (taskId.isNotBlank() && it.id == taskId)
    }
    val nextSubagents = if (saIdx >= 0) {
        val prev = subagents[saIdx]
        subagents.replaceAt(
            saIdx,
            prev.copy(
                status = normalizeSubagentStatus(status),
                label = if (prev.label.isBlank() || prev.label == prev.id) label.ifBlank { prev.label } else prev.label,
            ),
        )
    } else {
        subagents
    }

    return nextTasks to nextSubagents
}
