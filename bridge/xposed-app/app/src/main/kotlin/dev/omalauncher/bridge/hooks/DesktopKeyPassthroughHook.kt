package dev.omalauncher.bridge.hooks

import android.view.Display
import android.view.KeyEvent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig

object DesktopKeyPassthroughHook {
    private val methods = listOf("interceptKeyBeforeDispatching", "interceptSystemKeysAndShortcuts")

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val pwm = XposedHelpers.findClassIfExists("com.android.server.policy.PhoneWindowManager", lpparam.classLoader) ?: return
        val hook =
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!BridgeConfig.load().keyPassthrough) return
                    val event = param.args.firstOrNull { it is KeyEvent } as? KeyEvent ?: return
                    val isDesktopShortcut =
                        event.keyCode == KeyEvent.KEYCODE_META_LEFT ||
                            event.keyCode == KeyEvent.KEYCODE_META_RIGHT ||
                            event.isMetaPressed ||
                            (event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_TAB)
                    if (!isDesktopShortcut) return
                    if (focusedPackage(param.thisObject) == "dev.omalauncher") {
                        param.setResult(false)
                    }
                }
            }
        for (name in methods) {
            XposedBridge.hookAllMethods(pwm, name, hook)
        }
    }

    private fun focusedPackage(pwmInstance: Any?): String? {
        val topDisplayId = runCatching { XposedHelpers.getIntField(pwmInstance, "mTopFocusedDisplayId") }.getOrDefault(Display.DEFAULT_DISPLAY)
        val policy =
            runCatching { XposedHelpers.callMethod(pwmInstance, "getDisplayPolicy", topDisplayId) }.getOrNull()
                ?: runCatching { XposedHelpers.getObjectField(pwmInstance, "mDefaultDisplayPolicy") }.getOrNull()
                ?: return null
        return runCatching { XposedHelpers.getObjectField(policy, "mFocusedPackageName") as? String }.getOrNull()
            ?: runCatching { XposedHelpers.getObjectField(policy, "mFocusedWindow") }.getOrNull()
                ?.let { win -> runCatching { XposedHelpers.callMethod(win, "getOwningPackage") as? String }.getOrNull() }
    }
}
