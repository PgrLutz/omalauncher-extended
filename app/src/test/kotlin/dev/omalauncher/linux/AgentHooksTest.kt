package dev.omalauncher.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentHooksTest {
    @Test fun mergesAndRemovesHooksWithoutDroppingUserHooks() {
        val initial = """{"theme":"dark","hooks":{"Stop":[{"hooks":[{"type":"command","command":"echo hi"}]}]}}"""
        val added = AgentHooks.merge(initial, "claude", AgentHooks.CLAUDE_EVENTS)
        assertNotNull(added)
        assertTrue(added!!.contains(AgentHooks.HELPER))
        assertTrue(added.contains("echo hi"))
        assertNull(AgentHooks.merge(added, "claude", AgentHooks.CLAUDE_EVENTS))
        val removed = AgentHooks.merge(added, "claude", emptyList())
        assertNotNull(removed)
        assertFalse(removed!!.contains(AgentHooks.HELPER))
        assertTrue(removed.contains("echo hi"))
    }

    @Test fun parsesMessagesAndTracksSessions() {
        val msg = AgentMessage.parse("report\nclaude\n10 20\nwait\n{\"hook_event_name\":\"PermissionRequest\",\"session_id\":\"s1\",\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"ls\"}}")
        val report = msg as AgentMessage.Report
        assertTrue(report.waits)
        val event = AgentEvent.parse(report.payload)!!
        assertEquals(AgentEvent.Kind.Permission, event.kind)
        assertEquals("Bash: ls", event.summary)
        val model = AgentSessionModel()
        val (session, alert) = model.apply("claude", event, report.pids, "req-1", 100L)
        assertTrue(alert)
        assertEquals(AgentPhase.Permission, session?.phase)
        assertEquals("req-1", session?.request?.id)
        val resolved = model.resolve("req-1", 200L)
        assertEquals(AgentPhase.Running, resolved?.phase)
        assertNull(resolved?.request)
    }
}
