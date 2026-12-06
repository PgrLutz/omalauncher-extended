package dev.omalauncher.bridge.hooks

import android.app.ActivityManager
import android.content.Context
import android.graphics.Insets
import android.graphics.Rect
import android.os.Build
import android.view.Display
import android.view.View
import android.view.WindowManager
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig
import kotlin.math.roundToInt

object ExternalStatusBarInsetsHook {
    private val applying = ThreadLocal.withInitial { false }

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val barUtils = XposedHelpers.findClassIfExists("com.android.internal.policy.SystemBarUtils", lpparam.classLoader)
        if (barUtils != null) {
            val clampHook =
                object : XC_MethodHook(PRIORITY_HIGHEST) {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!BridgeConfig.load().fixExternalStatusBarInsets) return
                        val ctx = param.args.firstOrNull() as? Context ?: return
                        if (displayIdOf(ctx) == Display.DEFAULT_DISPLAY || hasTopCutout(ctx)) return
                        val returned = param.result as? Int ?: return
                        val targetH = targetExternalBarHeight(ctx, 0)
                        if (returned > targetH) {
                            param.result = targetH
                        }
                    }
                }
            XposedBridge.hookAllMethods(barUtils, "getStatusBarHeight", clampHook)
            XposedBridge.hookAllMethods(barUtils, "getStatusBarHeightForRotation", clampHook)
        }

        val sbwc = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.window.StatusBarWindowControllerImpl", lpparam.classLoader)
        if (sbwc != null) {
            XposedBridge.hookAllMethods(
                sbwc,
                "getBarLayoutParamsForRotation",
                object : XC_MethodHook(PRIORITY_HIGHEST) {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!BridgeConfig.load().fixExternalStatusBarInsets) return
                        val displayId = runCatching { XposedHelpers.getIntField(param.thisObject, "mDisplayId") }.getOrDefault(Display.DEFAULT_DISPLAY)
                        if (displayId == Display.DEFAULT_DISPLAY) return
                        val ctx = runCatching { XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context }.getOrNull()
                        if (hasTopCutout(ctx)) return
                        val barH = runCatching { XposedHelpers.getIntField(param.thisObject, "mBarHeight") }.getOrDefault(0)
                        val targetH = targetExternalBarHeight(ctx, barH)
                        sanitizeLayoutParams(param.result as? WindowManager.LayoutParams, targetH, HashSet())
                    }
                },
            )
            XposedBridge.hookAllMethods(
                sbwc,
                "refreshStatusBarHeight",
                object : XC_MethodHook(PRIORITY_HIGHEST) {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!BridgeConfig.load().fixExternalStatusBarInsets) return
                        val displayId = runCatching { XposedHelpers.getIntField(param.thisObject, "mDisplayId") }.getOrDefault(Display.DEFAULT_DISPLAY)
                        if (displayId == Display.DEFAULT_DISPLAY) return
                        val ctx = runCatching { XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context }.getOrNull()
                        if (hasTopCutout(ctx)) return
                        val barH = runCatching { XposedHelpers.getIntField(param.thisObject, "mBarHeight") }.getOrDefault(0)
                        val targetH = targetExternalBarHeight(ctx, barH)
                        if (barH > targetH) {
                            runCatching { XposedHelpers.setIntField(param.thisObject, "mBarHeight", targetH) }
                        }
                    }
                },
            )
            XposedBridge.hookAllMethods(
                sbwc,
                "apply",
                object : XC_MethodHook(PRIORITY_HIGHEST) {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (applying.get() == true) return
                        if (!BridgeConfig.load().fixExternalStatusBarInsets) return
                        val displayId = runCatching { XposedHelpers.getIntField(param.thisObject, "mDisplayId") }.getOrDefault(Display.DEFAULT_DISPLAY)
                        if (displayId == Display.DEFAULT_DISPLAY) return
                        val ctx = runCatching { XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context }.getOrNull()
                        if (hasTopCutout(ctx)) return
                        val barH = runCatching { XposedHelpers.getIntField(param.thisObject, "mBarHeight") }.getOrDefault(0)
                        val targetH = targetExternalBarHeight(ctx, barH)
                        if (barH > targetH) {
                            runCatching { XposedHelpers.setIntField(param.thisObject, "mBarHeight", targetH) }
                        }
                        val lpChanged = runCatching { XposedHelpers.getObjectField(param.thisObject, "mLpChanged") as? WindowManager.LayoutParams }.getOrNull()
                        val lp = runCatching { XposedHelpers.getObjectField(param.thisObject, "mLp") as? WindowManager.LayoutParams }.getOrNull()
                        val c1 = sanitizeLayoutParams(lpChanged, targetH, HashSet())
                        val c2 = sanitizeLayoutParams(lp, targetH, HashSet())
                        if ((c1 || c2) && lp != null) {
                            val attached = runCatching { XposedHelpers.getBooleanField(param.thisObject, "mIsAttached") }.getOrDefault(false)
                            val wm = runCatching { XposedHelpers.getObjectField(param.thisObject, "mWindowManager") as? WindowManager }.getOrNull()
                            val view = runCatching { XposedHelpers.getObjectField(param.thisObject, "mStatusBarWindowView") as? View }.getOrNull()
                            if (attached && wm != null && view != null) {
                                applying.set(true)
                                try {
                                    runCatching { wm.updateViewLayout(view, lp) }
                                } finally {
                                    applying.set(false)
                                }
                            }
                        }
                    }
                },
            )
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

        val dtc = XposedHelpers.findClassIfExists("com.android.wm.shell.desktopmode.DesktopTasksController", lpparam.classLoader)
        if (dtc != null) {
            XposedBridge.hookAllMethods(
                dtc,
                "calculateRememberedBounds",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!BridgeConfig.load().fixExternalStatusBarInsets) return
                        val rect = param.result as? Rect ?: return
                        val layout = param.args.getOrNull(2) ?: return
                        val taskInfo = param.args.getOrNull(3) ?: return
                        val displayId = runCatching { XposedHelpers.getIntField(taskInfo, "displayId") }.getOrDefault(Display.DEFAULT_DISPLAY)
                        if (displayId == Display.DEFAULT_DISPLAY) return
                        val dw = runCatching { XposedHelpers.getIntField(layout, "mWidth") }.getOrDefault(0)
                        val dh = runCatching { XposedHelpers.getIntField(layout, "mHeight") }.getOrDefault(0)
                        if (dw > 0 && dh > 0 && (rect.bottom > dh || rect.right > dw || rect.top < 0 || rect.left < 0)) {
                            param.result = null
                        }
                    }
                },
            )
        }
    }

    private fun displayIdOf(ctx: Context?): Int {
        if (ctx == null) return Display.DEFAULT_DISPLAY
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { ctx.display?.displayId }.getOrNull()?.let { return it }
        }
        return runCatching { XposedHelpers.callMethod(ctx, "getDisplayId") as? Int }.getOrNull() ?: Display.DEFAULT_DISPLAY
    }

    private fun hasTopCutout(ctx: Context?): Boolean {
        if (ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return runCatching { ctx.display?.cutout?.safeInsetTop ?: 0 }.getOrDefault(0) > 0
    }

    private fun targetExternalBarHeight(
        ctx: Context?,
        existingBarHeight: Int,
    ): Int {
        val density = ctx?.resources?.displayMetrics?.density ?: 1f
        val maxSensible = (28f * density).roundToInt().coerceIn(22, 48)
        return if (existingBarHeight in 16..maxSensible) existingBarHeight else maxSensible
    }

    private fun sanitizeLayoutParams(
        lp: WindowManager.LayoutParams?,
        targetH: Int,
        visited: MutableSet<Any>,
    ): Boolean {
        if (lp == null || !visited.add(lp)) return false
        var changed = false
        if (lp.height > targetH) {
            lp.height = targetH
            changed = true
        }
        val providers = runCatching { XposedHelpers.getObjectField(lp, "providedInsets") as? Array<*> }.getOrNull()
        for (p in providers.orEmpty()) {
            if (p == null) continue
            val cur = runCatching { XposedHelpers.callMethod(p, "getInsetsSize") as? Insets }.getOrNull() ?: continue
            if (cur.top > targetH) {
                runCatching { XposedHelpers.callMethod(p, "setInsetsSize", Insets.of(cur.left, targetH, cur.right, cur.bottom)) }
                changed = true
            }
        }
        val perRot = runCatching { XposedHelpers.getObjectField(lp, "paramsForRotation") as? Array<*> }.getOrNull()
        for (r in perRot.orEmpty()) {
            if (r is WindowManager.LayoutParams && sanitizeLayoutParams(r, targetH, visited)) {
                changed = true
            }
        }
        return changed
    }
}
