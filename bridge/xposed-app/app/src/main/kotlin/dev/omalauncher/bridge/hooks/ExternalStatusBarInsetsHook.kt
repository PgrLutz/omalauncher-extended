package dev.omalauncher.bridge.hooks

import android.app.ActivityManager
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.Display
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig
import kotlin.math.roundToInt

object ExternalStatusBarInsetsHook {
    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val barUtils = XposedHelpers.findClassIfExists("com.android.internal.policy.SystemBarUtils", lpparam.classLoader)
        if (barUtils != null) {
            val clampHook =
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!BridgeConfig.load().fixExternalStatusBarInsets) return
                        val ctx = param.args.firstOrNull() as? Context ?: return
                        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { ctx.display }.getOrNull() else null
                        if (display == null || display.displayId == Display.DEFAULT_DISPLAY) return
                        val cutoutTop = runCatching { display.cutout?.safeInsetTop ?: 0 }.getOrDefault(0)
                        if (cutoutTop > 0) return
                        val returned = param.result as? Int ?: return
                        val density = ctx.resources?.displayMetrics?.density ?: 1f
                        val maxSensible = (36f * density).roundToInt().coerceIn(24, 64)
                        if (returned > maxSensible) {
                            param.result = maxSensible
                        }
                    }
                }
            XposedBridge.hookAllMethods(barUtils, "getStatusBarHeight", clampHook)
            XposedBridge.hookAllMethods(barUtils, "getStatusBarHeightForRotation", clampHook)
        }

        val dmUtils = XposedHelpers.findClassIfExists("com.android.wm.shell.desktopmode.DesktopModeUtils", lpparam.classLoader)
        if (dmUtils != null) {
            XposedBridge.hookAllMethods(
                dmUtils,
                "calculateMaximizeBounds",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!BridgeConfig.load().fixExternalStatusBarInsets) return
                        val taskInfo = param.args.getOrNull(0) as? ActivityManager.RunningTaskInfo ?: return
                        val displayId = runCatching { XposedHelpers.getIntField(taskInfo, "displayId") }.getOrDefault(Display.DEFAULT_DISPLAY)
                        if (displayId == Display.DEFAULT_DISPLAY) return
                        val layout = param.args.getOrNull(1) ?: return
                        val rect = param.result as? Rect ?: return
                        val dw = runCatching { XposedHelpers.getIntField(layout, "mWidth") }.getOrDefault(0)
                        val dh = runCatching { XposedHelpers.getIntField(layout, "mHeight") }.getOrDefault(0)
                        if (dw > 0 && dh > 0) {
                            rect.left = rect.left.coerceIn(0, dw - 1)
                            rect.top = rect.top.coerceIn(0, dh - 1)
                            rect.right = rect.right.coerceIn(rect.left + 1, dw)
                            rect.bottom = rect.bottom.coerceIn(rect.top + 1, dh)
                        }
                    }
                },
            )
        }
    }
}
