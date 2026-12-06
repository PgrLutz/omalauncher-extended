package dev.omalauncher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

class HybridShortcutService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val isAltSpace =
            event.keyCode == KeyEvent.KEYCODE_SPACE &&
                event.isAltPressed &&
                !event.isCtrlPressed &&
                !event.isMetaPressed &&
                !event.isShiftPressed
        if (!isAltSpace) return false
        if (DesktopActivity.isForeground || SpotlightOverlay.isShowing || HybridLauncherActivity.isForeground) {
            return false
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val now = SystemClock.uptimeMillis()
            if (now - lastTriggerMs >= DEBOUNCE_MS) {
                lastTriggerMs = now
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    (application as? App)?.runtime?.openHybridLauncher(caller = this)
                } else {
                    main.post { (application as? App)?.runtime?.openHybridLauncher(caller = this) }
                }
            }
        }
        return true
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        active = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        active = false
        super.onDestroy()
    }

    companion object {
        private const val DEBOUNCE_MS = 250L

        @Volatile
        var active = false
            private set

        @Volatile
        private var lastTriggerMs = 0L

        fun isEnabled(context: Context): Boolean {
            if (active) return true
            val enabled =
                runCatching {
                    Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                }.getOrNull() ?: return false
            val component = ComponentName(context, HybridShortcutService::class.java)
            val full = component.flattenToString()
            val shortName = component.flattenToShortString()
            return enabled.split(':').any { it.equals(full, ignoreCase = true) || it.equals(shortName, ignoreCase = true) }
        }
    }
}
