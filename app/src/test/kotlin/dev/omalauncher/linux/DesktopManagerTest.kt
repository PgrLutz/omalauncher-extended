package dev.omalauncher.linux

import dev.omalauncher.HybridLauncherActivity
import dev.omalauncher.theme.DesktopTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopManagerTest {
    @Test
    fun autoScalePicksFractionalFor1080pAndTwoFor4k() {
        assertEquals(1.0, DesktopManager.computeScale(0.0, 1280, 720), 0.001)
        assertEquals(1.25, DesktopManager.computeScale(0.0, 1920, 1080), 0.001)
        assertEquals(1.25, DesktopManager.computeScale(0.0, 2560, 1440), 0.001)
        assertEquals(2.0, DesktopManager.computeScale(0.0, 3840, 2160), 0.001)
        assertEquals(2.0, DesktopManager.computeScale(0.0, 2160, 3840), 0.001)
    }

    @Test
    fun phoneAutoScaleAndExtendedPresetsWork() {
        assertEquals(2.5, DesktopManager.computeScale(0.0, 1344, 2992, phoneDensity = 3.0f), 0.001)
        assertEquals(2.0, DesktopManager.computeScale(0.0, 1080, 2400, phoneDensity = 2.0f), 0.001)
        assertEquals(1.5, DesktopManager.computeScale(0.0, 720, 1600, phoneDensity = 1.5f), 0.001)
        assertEquals(1.75, DesktopManager.computeScale(1.75, 1344, 2992, phoneDensity = 3.0f), 0.001)
        assertTrue(2.5 in DesktopManager.SCALE_PRESETS)
        assertTrue(3.0 in DesktopManager.SCALE_PRESETS)
    }

    @Test
    fun explicitAndSplitScalingWork() {
        assertEquals(1.5, DesktopManager.computeScale(1.5, 1920, 1080), 0.001)
        assertEquals(1, DesktopManager.hostScaleFor(1.25))
        assertEquals(1.25, DesktopManager.swayScaleFor(1.25), 0.001)
        assertEquals(2, DesktopManager.hostScaleFor(2.0))
        assertEquals(1.0, DesktopManager.swayScaleFor(2.0), 0.001)
        assertEquals("1.25", DesktopManager.formatScale(1.25))
        assertEquals("1.5", DesktopManager.formatScale(1.5))
        assertEquals("2", DesktopManager.formatScale(2.0))
    }

    @Test
    fun pickModeChoosesHighestOrRequestedRefreshRate() {
        val display =
            ExternalDisplay(
                id = 10,
                name = "KG271",
                width = 1920,
                height = 1080,
                refreshRate = 60f,
                supportedModes =
                    listOf(
                        DisplayModeInfo(1, 1920, 1080, 60f),
                        DisplayModeInfo(2, 1920, 1080, 120f),
                        DisplayModeInfo(3, 1920, 1080, 144f),
                        DisplayModeInfo(4, 1280, 720, 60f),
                    ),
            )
        assertEquals(3, DesktopManager.pickMode(display, 0)?.modeId)
        assertEquals(1, DesktopManager.pickMode(display, 60)?.modeId)
        assertEquals(2, DesktopManager.pickMode(display, 120)?.modeId)
        assertEquals(3, DesktopManager.pickMode(display, 144)?.modeId)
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
        assertTrue(fuzzel.contains("terminal=foot -e"))
        assertTrue(fuzzel.contains("background=111c18f2"))
        assertTrue(fuzzel.contains("border=509475ff"))

        val mako = DesktopTheme.makoIni(colors)
        assertTrue(mako.contains("background-color=#111c18ee"))
        assertTrue(mako.contains("border-color=#509475"))
    }

    @Test
    fun modeNormalizationAndPresetsWork() {
        assertEquals(DesktopManager.MODE_SWAY, DesktopManager.normalizeMode(null))
        assertEquals(DesktopManager.MODE_SWAY, DesktopManager.normalizeMode("invalid"))
        assertEquals(DesktopManager.MODE_WINDOWED_SWAY, DesktopManager.normalizeMode("  WINDOWED-SWAY "))
        assertEquals(DesktopManager.MODE_HYBRID, DesktopManager.normalizeMode("hybrid"))
        assertEquals(listOf("sway", "windowed-sway", "hybrid"), DesktopManager.MODES)
    }

    @Test
    fun hybridLauncherActionMatchesBridgeConstant() {
        assertEquals("dev.omalauncher.action.HYBRID_LAUNCHER", HybridLauncherActivity.ACTION)
        assertEquals("hybrid", DesktopManager.MODE_HYBRID)
    }
}
