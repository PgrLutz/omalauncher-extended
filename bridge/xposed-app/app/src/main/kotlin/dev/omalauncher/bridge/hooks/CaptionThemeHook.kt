package dev.omalauncher.bridge.hooks

import android.view.View
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig

object CaptionThemeHook {
    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val decor =
            XposedHelpers.findClassIfExists(
                "com.android.wm.shell.windowdecor.DesktopModeWindowDecoration",
                lpparam.classLoader,
            ) ?: return
        XposedBridge.hookAllMethods(
            decor,
            "relayout",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val cfg = BridgeConfig.load()
                    if (!cfg.themeCaptions) return
                    val view =
                        runCatching { XposedHelpers.getObjectField(param.thisObject, "mResult") }.getOrNull()
                            ?.let { res -> runCatching { XposedHelpers.getObjectField(res, "mRootView") as? View }.getOrNull() }
                            ?: return
                    view.setBackgroundColor(cfg.captionBgColor)
                }
            },
        )
    }
}
