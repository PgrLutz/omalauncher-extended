package dev.omalauncher.wayland

import dev.omalauncher.linux.ImeBridge
import dev.omalauncher.terminal.TerminalSession
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaylandImeAndClipboardTest {
    @Test fun imeBridgeEscapesControlCharactersAndQuotes() {
        val json = ImeBridge.jsonString("hi\n\"a\"\\b\t\u0007")
        assertEquals("\"hi\\n\\\"a\\\"\\\\b\\t\\u0007\"", json)
    }

    @Test fun styleUserModeDefaultsFalseAndDecodesFromToml() {
        assertFalse(Style()[Style.TERMINAL_USER_MODE])
        val decoded = StyleFile.decode(mapOf("terminal.user-mode" to true))
        assertEquals(emptyList<String>(), decoded.problems)
        assertTrue(decoded.style[Style.TERMINAL_USER_MODE])
        assertEquals(1, StyleFile.decode(mapOf("terminal.user-mode" to "yes")).problems.size)
    }

    @Test fun guestScriptUsesOmaTermOnlyForPlainUserModeShells() {
        val userShell = TerminalSession.guestScript(command = null, useSetsid = false, userMode = true)
        assertTrue(userShell.contains("/usr/local/bin/oma-term --shell --user"))
        assertFalse(userShell.contains("setsid -c"))

        val explicitCmd = TerminalSession.guestScript(command = "claude", useSetsid = false, userMode = true)
        assertFalse(explicitCmd.contains("oma-term"))
        assertTrue(explicitCmd.contains("claude"))

        val rootShell = TerminalSession.guestScript(command = null, useSetsid = true, userMode = false)
        assertFalse(rootShell.contains("oma-term"))
        assertTrue(rootShell.contains("setsid -c"))
    }
}
