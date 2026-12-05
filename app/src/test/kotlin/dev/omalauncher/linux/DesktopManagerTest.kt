package dev.omalauncher.linux

import dev.omalauncher.theme.DesktopTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopManagerTest {
    @Test
    fun autoScalePicksOneFor1080pAnd1440pAndTwoFor4k() {
        assertEquals(1, DesktopManager.computeScale(0, 1920, 1080))
        assertEquals(1, DesktopManager.computeScale(0, 2560, 1440))
        assertEquals(2, DesktopManager.computeScale(0, 3840, 2160))
        assertEquals(2, DesktopManager.computeScale(0, 2160, 3840))
    }

    @Test
    fun explicitScaleOverridesAuto() {
        assertEquals(1, DesktopManager.computeScale(1, 3840, 2160))
        assertEquals(2, DesktopManager.computeScale(2, 1920, 1080))
        assertEquals(3, DesktopManager.computeScale(3, 1920, 1080))
    }

    @Test
    fun desktopThemeGeneratesAllConfigsWithPaletteColors() {
        val colors =
            mapOf(
                "background" to "#111c18",
                "darker_background" to "#090f0d",
                "lighter_background" to "#23372b",
                "foreground" to "#c1c497",
                "muted" to "#53685b",
                "accent" to "#509475",
                "selection" to "#32473b",
                "red" to "#ff5345",
                "green" to "#549e6a",
            )
        val sway = DesktopTheme.swayColors(colors)
        assertTrue(sway.contains("client.focused"))
        assertTrue(sway.contains("#509475"))

        val waybar = DesktopTheme.waybarCss(colors)
        assertTrue(waybar.contains("@define-color accent #509475;"))
        assertTrue(waybar.contains("window#waybar"))

        val fuzzel = DesktopTheme.fuzzelIni(colors)
        assertTrue(fuzzel.contains("background=111c18f2"))
        assertTrue(fuzzel.contains("border=509475ff"))

        val mako = DesktopTheme.makoIni(colors)
        assertTrue(mako.contains("background-color=#111c18ee"))
        assertTrue(mako.contains("border-color=#509475"))
    }
}
