package dev.omalauncher.bridge.hooks

import android.graphics.Rect
import android.view.Display
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig

object DisplayInsetsHook {
    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val displayPolicy = XposedHelpers.findClassIfExists("com.android.server.wm.DisplayPolicy", lpparam.classLoader) ?: return
        XposedBridge.hookAllMethods(
            displayPolicy,
            "getDecorInsetsInfo",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val cfg = BridgeConfig.load()
                    if (!cfg.reserveHudInsets || cfg.hudHeightPx <= 0) return
                    val displayId = runCatching { XposedHelpers.callMethod(param.thisObject, "getDisplayId") as? Int }.getOrDefault(Display.DEFAULT_DISPLAY)
                    if (displayId == Display.DEFAULT_DISPLAY) return
                    val info = param.result ?: return
                    val nonDecor = runCatching { XposedHelpers.getObjectField(info, "mNonDecorInsets") as? Rect }.getOrNull() ?: return
                    if (nonDecor.top < cfg.hudHeightPx) nonDecor.top = cfg.hudHeightPx
                    val configInsets = runCatching { XposedHelpers.getObjectField(info, "mConfigInsets") as? Rect }.getOrNull()
                    if (configInsets != null && configInsets.top < cfg.hudHeightPx) configInsets.top = cfg.hudHeightPx
                }
            },
        )
    }
}
