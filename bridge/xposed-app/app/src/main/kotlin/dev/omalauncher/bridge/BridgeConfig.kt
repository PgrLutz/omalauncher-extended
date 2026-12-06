package dev.omalauncher.bridge

import android.graphics.Color
import android.os.SystemClock
import java.lang.reflect.Method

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
    val fixExternalStatusBarInsets: Boolean = true,
    val allowOmalauncherInDesk: Boolean = true,
    val captionBgColor: Int = 0xFF1A1B26.toInt(),
    val captionFgColor: Int = 0xFFC0CAF5.toInt(),
    val desktopMode: String = "sway",
    val swayActive: Boolean = false,
    val swayForeground: Boolean = false,
    val externalDisplayId: Int = 0,
) {
    fun isAlwaysHideExternalTaskbar(): Boolean =
        hideExternalTaskbarMode == "always" || hideExternalTaskbarMode == "true"

    fun shouldHideExternalTaskbar(): Boolean =
        when (hideExternalTaskbarMode) {
            "always", "true" -> true
            "never", "false" -> false
            else -> desktopMode == "sway" && (swayForeground || swayActive)
        }

    companion object {
        private const val PREFIX = "persist.wm.debug.oma."
        private const val CACHE_MS = 250L

        private val sysPropGetMethod: Method? by lazy {
            runCatching {
                Class.forName("android.os.SystemProperties")
                    .getMethod("get", String::class.java, String::class.java)
            }.getOrNull()
        }

        @Volatile
        private var cached: BridgeConfig = BridgeConfig()

        @Volatile
        private var lastReadMs: Long = -1L

        fun load(): BridgeConfig {
            val now = SystemClock.uptimeMillis()
            if (lastReadMs >= 0L && now - lastReadMs < CACHE_MS) return cached
            val updated =
                BridgeConfig(
                    maxTasks = getInt("max_tasks", 12).coerceIn(0, 32),
                    hideExternalTaskbarMode = getString("hide_taskbar", "sway").lowercase(),
                    respectSwayFullscreen = getBool("sway_fs", true),
                    reserveHudInsets = getBool("hud_insets", false),
                    hudHeightPx = getInt("hud_h", 48).coerceIn(0, 200),
                    themeCaptions = getBool("theme_cap", true),
                    keyPassthrough = getBool("key_pass", true),
                    preferSecondaryHome = getBool("sec_home", true),
                    fixExternalStatusBarInsets = getBool("fix_insets", true),
                    allowOmalauncherInDesk = getBool("unified_desk", true),
                    captionBgColor = parseHex(getProp("cap_bg"), 0xFF1A1B26.toInt()),
                    captionFgColor = parseHex(getProp("cap_fg"), 0xFFC0CAF5.toInt()),
                    desktopMode = getString("mode", "sway").lowercase(),
                    swayActive = getBool("sway_active", false),
                    swayForeground = getBool("sway_fg", false),
                    externalDisplayId = getInt("ext_id", 0).coerceAtLeast(0),
                )
            cached = updated
            lastReadMs = now
            return updated
        }

        private fun getProp(suffix: String): String? =
            runCatching {
                (sysPropGetMethod?.invoke(null, "$PREFIX$suffix", "") as? String)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }.getOrNull()

        private fun getString(
            suffix: String,
            fallback: String,
        ): String = getProp(suffix) ?: fallback

        private fun getInt(
            suffix: String,
            fallback: Int,
        ): Int = getProp(suffix)?.toIntOrNull() ?: fallback

        private fun getBool(
            suffix: String,
            fallback: Boolean,
        ): Boolean = getProp(suffix)?.lowercase()?.toBooleanStrictOrNull() ?: fallback

        private fun parseHex(
            raw: String?,
            fallback: Int,
        ): Int = runCatching { raw?.takeIf { it.isNotEmpty() }?.let(Color::parseColor) ?: fallback }.getOrDefault(fallback)
    }
}
