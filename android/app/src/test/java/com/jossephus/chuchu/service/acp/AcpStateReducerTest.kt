package com.jossephus.chuchu.service.acp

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
                        .put(JSONObject().put("name", "compact"))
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
        assertEquals(listOf("compact", "clear"), state.availableCommands)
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
}
