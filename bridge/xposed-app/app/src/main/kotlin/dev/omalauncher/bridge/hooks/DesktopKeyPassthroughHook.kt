package dev.omalauncher.bridge.hooks

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Binder
import android.os.Handler
import android.os.SystemClock
import android.os.UserHandle
import android.view.Display
import android.view.KeyEvent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig
import kotlin.math.roundToInt

object DesktopKeyPassthroughHook {
    private val methods = listOf("interceptKeyBeforeDispatching", "interceptSystemKeysAndShortcuts")
    private const val LAUNCHER_PKG = "dev.omalauncher"
    private const val HYBRID_ACTIVITY = "dev.omalauncher.HybridLauncherActivity"
    private const val HYBRID_ACTION = "dev.omalauncher.action.HYBRID_LAUNCHER"

    @Volatile
    private var lastHybridTriggerMs = 0L

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val pwm = XposedHelpers.findClassIfExists("com.android.server.policy.PhoneWindowManager", lpparam.classLoader) ?: return
        val hook =
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val cfg = BridgeConfig.load()
                    val event = param.args.firstOrNull { it is KeyEvent } as? KeyEvent ?: return
                    if (handleHybridAltSpace(param, cfg, event)) return
                    if (!cfg.keyPassthrough) return
                    val isDesktopShortcut =
                        event.keyCode == KeyEvent.KEYCODE_META_LEFT ||
                            event.keyCode == KeyEvent.KEYCODE_META_RIGHT ||
                            event.isMetaPressed ||
                            (event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_TAB)
                    if (!isDesktopShortcut) return
                    if (focusedPackage(param.thisObject) == LAUNCHER_PKG) {
                        param.setResult(false)
                    }
                }
            }
        for (name in methods) {
            XposedBridge.hookAllMethods(pwm, name, hook)
        }
    }

    private fun handleHybridAltSpace(
        param: XC_MethodHook.MethodHookParam,
        cfg: BridgeConfig,
        event: KeyEvent,
    ): Boolean {
        if (cfg.desktopMode != "hybrid") return false
        val isAltSpace =
            event.keyCode == KeyEvent.KEYCODE_SPACE &&
                event.isAltPressed &&
                !event.isCtrlPressed &&
                !event.isMetaPressed &&
                !event.isShiftPressed
        if (!isAltSpace) return false
        val topDisplayId = topDisplayId(param.thisObject)
        val targetDisplay = if (topDisplayId != Display.DEFAULT_DISPLAY) topDisplayId else cfg.externalDisplayId
        if (targetDisplay == Display.DEFAULT_DISPLAY) return false
        if (focusedWindowName(param.thisObject)?.contains("HybridLauncherActivity") == true) {
            param.setResult(false)
            return true
        }
        param.setResult(true)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val now = SystemClock.uptimeMillis()
            if (now - lastHybridTriggerMs >= 250L) {
                lastHybridTriggerMs = now
                triggerHybridLauncher(param.thisObject, targetDisplay)
            }
        }
        return true
    }

    private fun triggerHybridLauncher(
        pwmInstance: Any?,
        targetDisplay: Int,
    ) {
        val ctx = runCatching { XposedHelpers.getObjectField(pwmInstance, "mContext") as? Context }.getOrNull() ?: return
        val handler = runCatching { XposedHelpers.getObjectField(pwmInstance, "mHandler") as? Handler }.getOrNull()
        val launch =
            Runnable {
                val intent =
                    Intent(HYBRID_ACTION)
                        .setClassName(LAUNCHER_PKG, HYBRID_ACTIVITY)
                        .putExtra("display_id", targetDisplay)
                        .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_NO_ANIMATION,
                        )
                val bounds = computeLauncherBounds(ctx, targetDisplay)
                val options =
                    ActivityOptions.makeBasic().apply {
                        setLaunchDisplayId(targetDisplay)
                        if (bounds != null) setLaunchBounds(bounds)
                    }.toBundle()
                val token = Binder.clearCallingIdentity()
                try {
                    val user0 =
                        runCatching {
                            UserHandle::class.java.getMethod("of", Int::class.javaPrimitiveType).invoke(null, 0) as? UserHandle
                        }.getOrNull()
                    val sent =
                        user0 != null &&
                            runCatching {
                                XposedHelpers.callMethod(ctx, "startActivityAsUser", intent, options, user0)
                            }.isSuccess
                    if (!sent) {
                        runCatching { ctx.startActivity(intent, options) }
                    }
                } finally {
                    Binder.restoreCallingIdentity(token)
                }
            }
        if (handler != null) {
            handler.post(launch)
        } else {
            launch.run()
        }
    }

    private fun computeLauncherBounds(
        ctx: Context,
        targetDisplay: Int,
    ): Rect? {
        val dm = runCatching { ctx.getSystemService(DisplayManager::class.java) }.getOrNull() ?: return null
        val display = runCatching { dm.getDisplay(targetDisplay) }.getOrNull() ?: return null
        val mode = runCatching { display.mode }.getOrNull() ?: return null
        val dw = mode.physicalWidth
        val dh = mode.physicalHeight
        if (dw <= 0 || dh <= 0) return null
        val w = (dw * 0.42).roundToInt().coerceIn(520, 760).coerceAtMost(dw)
        val h = (dh * 0.56).roundToInt().coerceIn(420, 660).coerceAtMost(dh)
        val left = ((dw - w) / 2).coerceAtLeast(0)
        val top = ((dh - h) / 2).coerceAtLeast(48)
        return Rect(left, top, (left + w).coerceAtMost(dw), (top + h).coerceAtMost(dh))
    }

    private fun topDisplayId(pwmInstance: Any?): Int =
        runCatching { XposedHelpers.getIntField(pwmInstance, "mTopFocusedDisplayId") }.getOrDefault(Display.DEFAULT_DISPLAY)

    private fun displayPolicy(pwmInstance: Any?): Any? {
        val topDisplayId = topDisplayId(pwmInstance)
        return runCatching { XposedHelpers.callMethod(pwmInstance, "getDisplayPolicy", topDisplayId) }.getOrNull()
            ?: runCatching { XposedHelpers.getObjectField(pwmInstance, "mDefaultDisplayPolicy") }.getOrNull()
    }

    private fun focusedPackage(pwmInstance: Any?): String? {
        val policy = displayPolicy(pwmInstance) ?: return null
        return runCatching { XposedHelpers.getObjectField(policy, "mFocusedPackageName") as? String }.getOrNull()
            ?: runCatching { XposedHelpers.getObjectField(policy, "mFocusedWindow") }.getOrNull()
                ?.let { win -> runCatching { XposedHelpers.callMethod(win, "getOwningPackage") as? String }.getOrNull() }
    }

    private fun focusedWindowName(pwmInstance: Any?): String? {
        val policy = displayPolicy(pwmInstance) ?: return null
        val win = runCatching { XposedHelpers.getObjectField(policy, "mFocusedWindow") }.getOrNull() ?: return null
        return runCatching { XposedHelpers.callMethod(win, "getWindowTag")?.toString() }.getOrNull() ?: win.toString()
    }
}
