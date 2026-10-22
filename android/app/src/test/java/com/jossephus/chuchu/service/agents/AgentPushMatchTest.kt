package com.jossephus.chuchu.service.agents

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FCM payload is only a wakeup. A stale "done" must not match an agent that
 * has already returned to idle; otherwise the app posts another XONG forever.
 */
class AgentPushMatchTest {

    @Test
    fun `done payload matches only done state`() {
        assertTrue(pushKindMatchesState(AgentAlertKind.Done, "done"))
        assertFalse(pushKindMatchesState(AgentAlertKind.Done, "idle"))
        assertFalse(pushKindMatchesState(AgentAlertKind.Done, "working"))
        assertFalse(pushKindMatchesState(AgentAlertKind.Done, "busy"))
    }

    @Test
    fun `needs-you payload matches blocked state`() {
        assertTrue(pushKindMatchesState(AgentAlertKind.NeedsYou, "blocked"))
        assertTrue(pushKindMatchesState(AgentAlertKind.NeedsYou, "needs approval"))
        assertFalse(pushKindMatchesState(AgentAlertKind.NeedsYou, "idle"))
        assertFalse(pushKindMatchesState(AgentAlertKind.NeedsYou, "done"))
    }

    @Test
    fun `unknown labels never match`() {
        assertFalse(pushKindMatchesState(AgentAlertKind.Done, ""))
        assertFalse(pushKindMatchesState(AgentAlertKind.NeedsYou, "unknown"))
    }
}
