package dev.omalauncher.bridge

import android.graphics.Color
import android.os.SystemClock
import java.io.File
import java.util.Properties

data class BridgeConfig(
    val maxTasks: Int = 12,
    val protectOom: Boolean = true,
    val hideExternalTaskbarMode: String = "sway",
    val respectSwayFullscreen: Boolean = true,
    val reserveHudInsets: Boolean = false,
    val hudHeightPx: Int = 48,
    val themeCaptions: Boolean = true,
    val keyPassthrough: Boolean = true,
    val preferSecondaryHome: Boolean = true,
    val captionBgColor: Int = 0xFF1A1B26.toInt(),
    val captionFgColor: Int = 0xFFC0CAF5.toInt(),
    val desktopMode: String = "sway",
    val swayActive: Boolean = false,
    val swayForeground: Boolean = false,
) {
    fun shouldHideExternalTaskbar(): Boolean =
        when (hideExternalTaskbarMode) {
            "always", "true" -> true
            "never", "false" -> false
            else -> desktopMode == "sway" && (swayForeground || swayActive)
        }

    companion object {
        private const val CONFIG_PATH = "/data/adb/omalauncher-bridge/config.properties"
        private const val STATE_PATH = "/data/adb/omalauncher-bridge/state.properties"
        private const val CACHE_MS = 500L

        @Volatile
        private var cached: BridgeConfig = BridgeConfig()

        @Volatile
        private var lastReadMs: Long = 0L

        fun load(): BridgeConfig {
            val now = SystemClock.uptimeMillis()
            if (now - lastReadMs < CACHE_MS) return cached
            val cfgProps = readProperties(CONFIG_PATH)
            val stateProps = readProperties(STATE_PATH)
            val updated =
                BridgeConfig(
                    maxTasks = cfgProps.getProperty("max_tasks")?.trim()?.toIntOrNull()?.coerceIn(0, 32) ?: 12,
                    protectOom = cfgProps.getProperty("protect_oom")?.trim()?.toBooleanStrictOrNull() ?: true,
                    hideExternalTaskbarMode = cfgProps.getProperty("hide_external_taskbar")?.trim()?.lowercase() ?: "sway",
                    respectSwayFullscreen = cfgProps.getProperty("respect_sway_fullscreen")?.trim()?.toBooleanStrictOrNull() ?: true,
                    reserveHudInsets = cfgProps.getProperty("reserve_hud_insets")?.trim()?.toBooleanStrictOrNull() ?: false,
                    hudHeightPx = cfgProps.getProperty("hud_height_px")?.trim()?.toIntOrNull()?.coerceIn(0, 200) ?: 48,
                    themeCaptions = cfgProps.getProperty("theme_captions")?.trim()?.toBooleanStrictOrNull() ?: true,
                    keyPassthrough = cfgProps.getProperty("key_passthrough")?.trim()?.toBooleanStrictOrNull() ?: true,
                    preferSecondaryHome = cfgProps.getProperty("prefer_secondary_home")?.trim()?.toBooleanStrictOrNull() ?: true,
                    captionBgColor = parseHex(cfgProps.getProperty("caption_bg_hex"), 0xFF1A1B26.toInt()),
                    captionFgColor = parseHex(cfgProps.getProperty("caption_fg_hex"), 0xFFC0CAF5.toInt()),
                    desktopMode = stateProps.getProperty("desktop_mode")?.trim()?.lowercase() ?: "sway",
                    swayActive = stateProps.getProperty("sway_active")?.trim()?.toBooleanStrictOrNull() ?: false,
                    swayForeground = stateProps.getProperty("sway_foreground")?.trim()?.toBooleanStrictOrNull() ?: false,
                )
            cached = updated
            lastReadMs = now
            return updated
        }

        private fun readProperties(path: String): Properties =
            Properties().apply {
                runCatching {
                    val f = File(path)
                    if (f.isFile && f.canRead()) f.inputStream().use(::load)
                }
            }

        private fun parseHex(
            raw: String?,
            fallback: Int,
        ): Int = runCatching { raw?.trim()?.takeIf { it.isNotEmpty() }?.let(Color::parseColor) ?: fallback }.getOrDefault(fallback)
    }
}
