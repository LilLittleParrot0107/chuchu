package com.jossephus.chuchu.service.acp

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpStateReducerTest {

    @Test
    fun mergesAdjacentChunksWithSameRoleAndMessageId() {
        var state = AcpSessionState()
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_message_chunk")
                .put("messageId", "m1")
                .put("content", JSONObject().put("type", "text").put("text", "Hello ")),
            nowMs = 100L,
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_message_chunk")
                .put("messageId", "m1")
                .put("content", JSONObject().put("type", "text").put("text", "world!")),
            nowMs = 120L,
        )
        // Different messageId starts a new item
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_message_chunk")
                .put("messageId", "m2")
                .put("content", JSONObject().put("type", "text").put("text", "Next")),
            nowMs = 130L,
        )

        assertEquals(2, state.items.size)
        val first = state.items[0] as AcpTranscriptItem.Assistant
        val second = state.items[1] as AcpTranscriptItem.Assistant
        assertEquals("Hello world!", first.text)
        assertEquals("m1", first.messageId)
        assertEquals(120L, first.tsMs)
        assertEquals("Next", second.text)
    }

    @Test
    fun mergesThoughtChunksSeparatelyFromAssistant() {
        var state = AcpSessionState()
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_thought_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "Think ")),
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_thought_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "hard")),
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_message_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "Answer")),
        )

        assertEquals(2, state.items.size)
        assertEquals("Think hard", (state.items[0] as AcpTranscriptItem.Thought).text)
        assertEquals("Answer", (state.items[1] as AcpTranscriptItem.Assistant).text)
    }

    @Test
    fun v2UpsertReplacesExistingMessageByMessageId() {
        var state = AcpSessionState()
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_message")
                .put("messageId", "a1")
                .put("content", JSONObject().put("type", "text").put("text", "draft")),
            nowMs = 1L,
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_message")
                .put("messageId", "a1")
                .put("content", JSONObject().put("type", "text").put("text", "final text")),
            nowMs = 2L,
        )

        assertEquals(1, state.items.size)
        assertEquals("final text", (state.items[0] as AcpTranscriptItem.Assistant).text)
    }

    @Test
    fun toolCallPatchExtractsCommandPreviewDiffAndStatus() {
        var state = AcpSessionState()
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "tool_call")
                .put("toolCallId", "tc-1")
                .put("title", "Run tests")
                .put("kind", "execute")
                .put("status", "in_progress")
                .put("rawInput", JSONObject().put("command", "./gradlew test")),
            nowMs = 10L,
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "tool_call_update")
                .put("toolCallId", "tc-1")
                .put("status", "completed")
                .put(
                    "content",
                    JSONArray().put(
                        JSONObject()
                            .put("type", "diff")
                            .put("path", "Foo.kt")
                            .put("oldText", "val a = 1")
                            .put("newText", "val a = 2"),
                    ),
                ),
            nowMs = 20L,
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "tool_call_content_chunk")
                .put("toolCallId", "tc-1")
                .put("delta", "\nBUILD SUCCESSFUL"),
            nowMs = 30L,
        )

        assertEquals(1, state.items.size)
        val tc = state.items[0] as AcpTranscriptItem.ToolCall
        assertEquals("Run tests", tc.title)
        assertEquals("execute", tc.kind)
        assertEquals("completed", tc.status)
        assertEquals("./gradlew test", tc.commandPreview)
        assertTrue(tc.contentText.contains("--- Foo.kt"))
        assertTrue(tc.contentText.contains("-val a = 1"))
        assertTrue(tc.contentText.contains("+val a = 2"))
        assertTrue(tc.contentText.endsWith("BUILD SUCCESSFUL"))
        assertFalse(tc.isError)
    }

    @Test
    fun planUpdateReplacesActiveTurnPlanInPlace() {
        var state = AcpSessionState().withUserEcho("implement feature", nowMs = 1L)
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "plan")
                .put(
                    "entries",
                    JSONArray()
                        .put(JSONObject().put("content", "Step 1").put("priority", "high").put("status", "in_progress"))
                        .put(JSONObject().put("content", "Step 2").put("priority", "medium").put("status", "pending")),
                ),
            nowMs = 2L,
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "plan_update")
                .put(
                    "entries",
                    JSONArray()
                        .put(JSONObject().put("content", "Step 1").put("priority", "high").put("status", "completed"))
                        .put(JSONObject().put("content", "Step 2").put("priority", "medium").put("status", "in_progress")),
                ),
            nowMs = 3L,
        )

        assertEquals(2, state.plan.size)
        assertEquals("completed", state.plan[0].status)
        assertEquals("in_progress", state.plan[1].status)
        // User + 1 updated Plan item (no duplicate plan spam)
        assertEquals(2, state.items.size)
        val planItem = state.items[1] as AcpTranscriptItem.Plan
        assertEquals("completed", planItem.entries[0].status)
    }

    @Test
    fun cancelMarksInFlightToolsCancelledAndClearsPendingRequests() {
        val perm = AcpPermissionRequest(
            rpcId = 7,
            sessionId = "s1",
            toolCallId = "tc-run",
            title = "Shell",
            kind = "execute",
            commandPreview = "sleep 10",
            detail = listOf("sleep 10"),
            options = emptyList(),
        )
        val elic = AcpElicitationRequest(
            rpcId = 8,
            sessionId = "s1",
            message = "Enter token",
            schemaJson = null,
        )
        var state = AcpSessionState(sessionId = "s1")
            .withTurnStarted()
            .applyUpdate(
                JSONObject()
                    .put("sessionUpdate", "tool_call")
                    .put("toolCallId", "tc-done")
                    .put("title", "Read")
                    .put("status", "completed"),
            )
            .applyUpdate(
                JSONObject()
                    .put("sessionUpdate", "tool_call")
                    .put("toolCallId", "tc-run")
                    .put("title", "Exec")
                    .put("status", "in_progress"),
            )
            .withPendingPermission(perm)
            .withPendingElicitation(elic)

        state = state.withCancelRequested(nowMs = 500L)

        assertFalse(state.turnActive)
        assertNull(state.pendingPermission)
        assertNull(state.pendingElicitation)
        assertEquals("cancelled", state.stopReason)
        val doneTool = state.items[0] as AcpTranscriptItem.ToolCall
        val runTool = state.items[1] as AcpTranscriptItem.ToolCall
        assertEquals("completed", doneTool.status)
        assertEquals("cancelled", runTool.status)
    }

    @Test
    fun handlesConfigOptionUsageModeSessionInfoAndCommandsUpdates() {
        var state = AcpSessionState()
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "config_option_update")
                .put(
                    "configOptions",
                    JSONArray().put(
                        JSONObject()
                            .put("id", "model")
                            .put("name", "Model")
                            .put("category", "model")
                            .put("currentValue", "sonnet-4")
                            .put(
                                "options",
                                JSONArray()
                                    .put(JSONObject().put("value", "sonnet-4").put("name", "Claude Sonnet 4"))
                                    .put(JSONObject().put("value", "opus-4").put("name", "Claude Opus 4")),
                            ),
                    ),
                ),
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "usage_update")
                .put("used", 42_000L)
                .put("size", 200_000L)
                .put("cost", JSONObject().put("amount", 0.35).put("currency", "USD")),
        )
        state = state.applyUpdate(
            JSONObject().put("sessionUpdate", "current_mode_update").put("currentModeId", "plan"),
        )
        state = state.applyUpdate(
            JSONObject().put("sessionUpdate", "session_info_update").put("title", "Refactor ACP"),
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "available_commands_update")
                .put(
                    "availableCommands",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("name", "compact")
                                .put("description", "Compact conversation")
                                .put("input", JSONObject().put("hint", "optional instructions")),
                        )
                        .put(
                            JSONObject()
                                .put("name", "search")
                                .put("description", "Search files")
                                .put("inputHint", "query"),
                        )
                        .put("clear"),
                ),
        )

        assertEquals(1, state.configOptions.size)
        assertEquals("sonnet-4", state.configOptions[0].currentValue)
        assertEquals(2, state.configOptions[0].values.size)
        assertNotNull(state.usage)
        assertEquals(42_000L, state.usage!!.used)
        assertEquals(200_000L, state.usage!!.size)
        assertEquals(0.35, state.usage!!.costAmount!!, 0.0001)
        assertEquals("USD", state.usage!!.costCurrency)
        assertEquals("plan", state.currentModeId)
        assertEquals("Refactor ACP", state.title)
        assertEquals(listOf("compact", "search", "clear"), state.availableCommands)
        assertEquals(
            listOf(
                AcpCommand(name = "compact", description = "Compact conversation", inputHint = "optional instructions"),
                AcpCommand(name = "search", description = "Search files", inputHint = "query"),
                AcpCommand(name = "clear"),
            ),
            state.availableCommandSpecs,
        )
    }

    @Test
    fun dropsDuplicateUserEchoForSingleAndMultiChunkReplay() {
        var state = AcpSessionState().withUserEcho("hello world", nowMs = 1L)
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "user_message_chunk")
                .put("messageId", "u1")
                .put("content", JSONObject().put("type", "text").put("text", "hello ")),
            nowMs = 2L,
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "user_message_chunk")
                .put("messageId", "u1")
                .put("content", JSONObject().put("type", "text").put("text", "world")),
            nowMs = 3L,
        )

        assertEquals(1, state.items.size)
        val user = state.items[0] as AcpTranscriptItem.User
        assertEquals("hello world", user.text)
        assertFalse(user.isEcho)

        // Exact single-chunk echo drop
        var exact = AcpSessionState().withUserEcho("ping", nowMs = 10L)
        exact = exact.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "user_message_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "ping")),
            nowMs = 11L,
        )
        assertEquals(1, exact.items.size)
        assertEquals("ping", (exact.items[0] as AcpTranscriptItem.User).text)
        assertFalse((exact.items[0] as AcpTranscriptItem.User).isEcho)

        // Sending the exact same message a second time appends a new item
        exact = exact.withUserEcho("ping", nowMs = 12L)
        assertEquals(2, exact.items.size)
    }

    @Test
    fun requestResolvedClearsMatchingPendingPermissionOrElicitation() {
        val perm = AcpPermissionRequest(
            rpcId = 7,
            sessionId = "s1",
            toolCallId = "tc-1",
            title = "Shell",
            kind = "execute",
            commandPreview = "ls",
            detail = listOf("ls"),
            options = emptyList(),
        )
        val elic = AcpElicitationRequest(
            rpcId = "el-9",
            sessionId = "s1",
            message = "Need input",
            schemaJson = null,
        )
        val state = AcpSessionState(sessionId = "s1")
            .withPendingPermission(perm)
            .withPendingElicitation(elic)

        // Non-matching ID leaves both intact
        val unchanged = state.withRequestResolved(99)
        assertNotNull(unchanged.pendingPermission)
        assertNotNull(unchanged.pendingElicitation)

        // Numeric/string ID match clears permission (covers $/cancel_request and _herdr/resolved)
        val permCleared = state.withRequestResolved("7")
        assertNull(permCleared.pendingPermission)
        assertNotNull(permCleared.pendingElicitation)

        val bothCleared = permCleared.withRequestResolved("el-9")
        assertNull(bothCleared.pendingPermission)
        assertNull(bothCleared.pendingElicitation)
    }

    @Test
    fun stateUpdateUpdatesTurnActiveAndStopReason() {
        var state = AcpSessionState(turnActive = false, stopReason = "end_turn")
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "state_update")
                .put("turnActive", true)
                .put("stopReason", JSONObject.NULL),
            nowMs = 100L,
        )
        assertTrue(state.turnActive)
        assertNull(state.stopReason)
        assertEquals(100L, state.lastActivityMs)

        state = state.applyStateUpdate(
            JSONObject()
                .put("turn_active", false)
                .put("stop_reason", "max_tokens"),
            nowMs = 200L,
        )
        assertFalse(state.turnActive)
        assertEquals("max_tokens", state.stopReason)
        assertEquals(200L, state.lastActivityMs)
    }

    @Test
    fun agentExitedEndsActiveTurnWithErrorStopNote() {
        val perm = AcpPermissionRequest(
            rpcId = 3,
            sessionId = "s1",
            toolCallId = "tc-1",
            title = "Shell",
            kind = "execute",
            commandPreview = "echo hi",
            detail = listOf("echo hi"),
            options = emptyList(),
        )
        val active = AcpSessionState(sessionId = "s1", turnActive = true)
            .withPendingPermission(perm)
        val exited = active.withAgentExited("Agent exited (code 1)", nowMs = 300L)
        assertFalse(exited.turnActive)
        assertNull(exited.pendingPermission)
        assertEquals("agent_exited", exited.stopReason)
        assertEquals("Agent exited (code 1)", exited.error)
        assertEquals(1, exited.items.size)
        val note = exited.items[0] as AcpTranscriptItem.StopNote
        assertTrue(note.isError)
        assertEquals("agent_exited", note.stopReason)
        assertEquals("Agent exited (code 1)", note.message)

        val idle = AcpSessionState(sessionId = "s1", turnActive = false)
        val idleExited = idle.withAgentExited("Process terminated", nowMs = 400L)
        assertFalse(idleExited.turnActive)
        assertEquals("agent_exited", idleExited.stopReason)
        assertEquals("Process terminated", idleExited.error)
        assertTrue(idleExited.items.isEmpty())
    }

    @Test
    fun parsePastSessionsHandlesIso8601AndNumericUpdatedAt() {
        val iso = "2026-12-22T10:15:30.250Z"
        val expectedIsoMs = Instant.parse(iso).toEpochMilli()
        val parsed = parsePastSessions(
            JSONObject().put(
                "sessions",
                JSONArray()
                    .put(JSONObject().put("sessionId", "s-iso").put("cwd", "/a").put("title", "ISO").put("updatedAt", iso))
                    .put(JSONObject().put("session_id", "s-num").put("cwd", "/b").put("title", "Num").put("updated_at", 1_700_000_000_000L))
                    .put(JSONObject().put("id", "s-str").put("cwd", "/c").put("title", "StrNum").put("updatedAt", "1700000001234"))
                    .put(JSONObject().put("sessionId", "s-bad").put("cwd", "/d").put("title", "Bad").put("updatedAt", "not-a-date")),
            ),
        )
        assertEquals(4, parsed.size)
        assertEquals(expectedIsoMs, parsed[0].updatedAt)
        assertEquals(1_700_000_000_000L, parsed[1].updatedAt)
        assertEquals(1_700_000_001_234L, parsed[2].updatedAt)
        assertEquals(0L, parsed[3].updatedAt)
    }

    @Test
    fun fifoPendingPermissionAndElicitationQueuesAndTurnEndClear() {
        val p1 = AcpPermissionRequest(1, "s1", "tc1", "Cmd 1", "execute", "ls", listOf("ls"), emptyList())
        val p2 = AcpPermissionRequest(2, "s1", "tc2", "Cmd 2", "execute", "pwd", listOf("pwd"), emptyList())
        val p1Dup = p1.copy(title = "Cmd 1 updated")
        val e1 = AcpElicitationRequest("e1", "s1", "First?", null)
        val e2 = AcpElicitationRequest("e2", "s1", "Second?", null)

        var state = AcpSessionState(sessionId = "s1")
            .withPendingPermission(p1)
            .withPendingPermission(p2)
            .withPendingPermission(p1Dup)
            .withPendingElicitation(e1)
            .withPendingElicitation(e2)

        assertEquals(2, state.pendingPermissions.size)
        assertEquals("Cmd 1 updated", state.pendingPermission?.title)
        assertEquals(2, state.pendingElicitations.size)
        assertEquals("e1", state.pendingElicitation?.rpcId)

        // Removing specific rpcId preserves FIFO order of remaining items
        state = state.withoutPendingPermission(1)
        assertEquals(1, state.pendingPermissions.size)
        assertEquals(2, state.pendingPermission?.rpcId)

        // withRequestResolved removes from both queues
        state = state.withRequestResolved("e1")
        assertEquals(1, state.pendingElicitations.size)
        assertEquals("e2", state.pendingElicitation?.rpcId)

        // withTurnEnded clears both queues
        val ended = state.withTurnEnded("end_turn")
        assertTrue(ended.pendingPermissions.isEmpty())
        assertTrue(ended.pendingElicitations.isEmpty())
        assertNull(ended.pendingPermission)
        assertNull(ended.pendingElicitation)
    }

    @Test
    fun withRemovedItemRemovesOnlySpecificEchoWithoutLosingLiveUpdates() {
        var state = AcpSessionState(sessionId = "s1")
            .withUserEcho("optimistic", nowMs = 1L, id = "echo:0:1")
            .applyUpdate(
                JSONObject()
                    .put("sessionUpdate", "agent_message_chunk")
                    .put("content", JSONObject().put("type", "text").put("text", "live reply")),
                nowMs = 2L,
            )

        state = state.withRemovedItem("echo:0:1")
        assertEquals(1, state.items.size)
        assertEquals("live reply", (state.items[0] as AcpTranscriptItem.Assistant).text)
    }

    @Test
    fun userNullMessageIdDoesNotMergeAndNonTextBlocksRenderPlaceholders() {
        var state = AcpSessionState()
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "user_message_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "first prompt")),
            nowMs = 1L,
        )
        state = state.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "user_message_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "second prompt")),
            nowMs = 2L,
        )
        assertEquals(2, state.items.size)
        assertEquals("first prompt", (state.items[0] as AcpTranscriptItem.User).text)
        assertEquals("second prompt", (state.items[1] as AcpTranscriptItem.User).text)

        // Trimmed prefix echo dedup
        var trimmed = AcpSessionState().withUserEcho("  hello world", nowMs = 3L)
        trimmed = trimmed.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "user_message_chunk")
                .put("messageId", "u-trim")
                .put("content", JSONObject().put("type", "text").put("text", "hello ")),
            nowMs = 4L,
        )
        assertEquals(1, trimmed.items.size)
        assertFalse((trimmed.items[0] as AcpTranscriptItem.User).isEcho)

        // Non-text content blocks
        assertEquals("[image]", extractContentText(JSONObject().put("type", "image")))
        assertEquals("[audio]", extractContentText(JSONObject().put("type", "audio")))
        assertEquals("stdout", extractContentText(JSONObject().put("type", "terminal").put("output", "stdout")))
        assertEquals("[terminal: t1]", extractContentText(JSONObject().put("type", "terminal").put("terminalId", "t1")))
        assertEquals("[terminal]", extractContentText(JSONObject().put("type", "terminal")))
    }

    @Test
    fun transcriptAccumulatorHandlesLargeReplayAndBusyEchoRemoval() {
        val acc = AcpTranscriptAccumulator(AcpSessionState(sessionId = "s1"))
        for (i in 0 until 1000) {
            acc.applyUpdate(
                JSONObject()
                    .put("sessionUpdate", "tool_call")
                    .put("toolCallId", "tc-$i")
                    .put("title", "Tool $i")
                    .put("status", "in_progress"),
                nowMs = i.toLong(),
            )
            acc.applyUpdate(
                JSONObject()
                    .put("sessionUpdate", "tool_call_update")
                    .put("toolCallId", "tc-$i")
                    .put("status", "completed"),
                nowMs = i.toLong() + 1L,
            )
        }
        val echoId = acc.appendUserEcho("busy prompt", nowMs = 5000L)
        acc.applyUpdate(
            JSONObject()
                .put("sessionUpdate", "agent_message_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "streamed while busy")),
            nowMs = 5001L,
        )
        assertTrue(acc.removeById(echoId))

        val snap = acc.snapshot()
        assertEquals(1001, snap.items.size)
        assertEquals("completed", (snap.items[999] as AcpTranscriptItem.ToolCall).status)
        assertEquals("streamed while busy", (snap.items[1000] as AcpTranscriptItem.Assistant).text)
    }

    @Test
    fun extractRequestIdChecksAllHerdrFieldNames() {
        assertEquals(42, AcpClient.extractRequestId(JSONObject().put("requestId", 42)))
        assertEquals("r-7", AcpClient.extractRequestId(JSONObject().put("request_id", "r-7")))
        assertEquals(9, AcpClient.extractRequestId(JSONObject().put("id", 9)))
        assertEquals(
            "fallback",
            AcpClient.extractRequestId(JSONObject().put("requestId", JSONObject.NULL).put("id", "fallback")),
        )
        assertNull(AcpClient.extractRequestId(JSONObject().put("requestId", JSONObject.NULL)))
    }

    @Test
    fun subagentParentToolUseIdAndBackgroundTaskNotificationsUpdateStateAndAccumulator() {
        val parentCall = JSONObject()
            .put("sessionUpdate", "tool_call")
            .put("toolCallId", "tc-agent-1")
            .put("title", "Explore backend")
            .put("kind", "Task")
            .put("status", "in_progress")
            .put("rawInput", JSONObject().put("prompt", "Find auth bugs"))
        val childMsg = JSONObject()
            .put("sessionUpdate", "agent_message_chunk")
            .put("parentToolUseId", "tc-agent-1")
            .put("content", JSONObject().put("type", "text").put("text", "Scanning files..."))
        val childTool = JSONObject()
            .put("sessionUpdate", "tool_call")
            .put("parent_tool_use_id", "tc-agent-1")
            .put("toolCallId", "tc-sub-1")
            .put("title", "grep auth")
            .put("status", "completed")
        val bgChanged = JSONObject()
            .put("type", "system")
            .put("subtype", "background_tasks_changed")
            .put(
                "tasks",
                JSONArray().put(
                    JSONObject()
                        .put("id", "bg-1")
                        .put("description", "npm run build")
                        .put("status", "running"),
                ),
            )
        val taskNotif = JSONObject()
            .put("type", "system")
            .put("subtype", "task_notification")
            .put("task_id", "bg-1")
            .put("status", "completed")
            .put("summary", "Build succeeded")
        val subagentNotif = JSONObject()
            .put("task_id", "tc-agent-1")
            .put("status", "completed")
            .put("summary", "Found 2 issues")
        val unknownSdk = JSONObject()
            .put("type", "system")
            .put("subtype", "something_new")
            .put("payload", JSONObject().put("nested", true))

        var state = AcpSessionState(sessionId = "s1")
            .applyUpdate(parentCall, nowMs = 10L)
            .applyUpdate(childMsg, nowMs = 20L)
            .applyUpdate(childTool, nowMs = 30L)
            .applySdkMessage(JSONObject().put("message", bgChanged), nowMs = 40L)
            .applySdkMessage(JSONObject().put("message", unknownSdk), nowMs = 45L)
            .applySdkMessage(taskNotif, nowMs = 50L)
            .applyTaskNotification(subagentNotif, nowMs = 60L)

        assertEquals(1, state.items.size)
        assertEquals(1, state.subagents.size)
        val sa = state.subagents[0]
        assertEquals("tc-agent-1", sa.id)
        assertEquals("Explore backend", sa.label)
        assertEquals("completed", sa.status)
        assertEquals(2, sa.items.size)
        assertEquals("Scanning files...", (sa.items[0] as AcpTranscriptItem.Assistant).text)
        assertEquals("grep auth", (sa.items[1] as AcpTranscriptItem.ToolCall).title)

        assertEquals(2, state.backgroundTasks.size)
        assertEquals("bg-1", state.backgroundTasks[0].id)
        assertEquals("completed", state.backgroundTasks[0].status)
        assertEquals("Build succeeded", state.backgroundTasks[0].label)

        // Verify parity with mutable AcpTranscriptAccumulator
        val acc = AcpTranscriptAccumulator(AcpSessionState(sessionId = "s1"))
        assertTrue(acc.applyUpdate(parentCall, nowMs = 10L))
        assertTrue(acc.applyUpdate(childMsg, nowMs = 20L))
        assertTrue(acc.applyUpdate(childTool, nowMs = 30L))
        assertTrue(acc.applySdkMessage(JSONObject().put("message", bgChanged), nowMs = 40L))
        assertFalse(acc.applySdkMessage(JSONObject().put("message", unknownSdk), nowMs = 45L))
        assertTrue(acc.applySdkMessage(taskNotif, nowMs = 50L))
        assertTrue(acc.applyTaskNotification(subagentNotif, nowMs = 60L))

        val snap = acc.snapshot()
        assertEquals(state.subagents, snap.subagents)
        assertEquals(state.backgroundTasks, snap.backgroundTasks)
    }
}
