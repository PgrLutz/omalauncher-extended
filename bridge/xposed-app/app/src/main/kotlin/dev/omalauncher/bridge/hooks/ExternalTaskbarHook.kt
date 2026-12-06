package dev.omalauncher.bridge.hooks

import android.content.Context
import android.os.Build
import android.view.Display
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig

object ExternalTaskbarHook {
    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val managerClass = XposedHelpers.findClassIfExists("com.android.launcher3.taskbar.TaskbarManagerImpl", lpparam.classLoader)
        if (managerClass != null) {
            XposedBridge.hookAllMethods(
                managerClass,
                "recreateTaskbarForDisplay",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val displayId = (param.args.getOrNull(1) as? Int) ?: (param.args.firstOrNull { it is Int } as? Int) ?: return
                        if (displayId != Display.DEFAULT_DISPLAY && BridgeConfig.load().shouldHideExternalTaskbar()) {
                            param.setResult(null)
                        }
                    }
                },
            )
        }

        val ctxClass = XposedHelpers.findClassIfExists("com.android.launcher3.taskbar.TaskbarActivityContext", lpparam.classLoader)
        if (ctxClass != null) {
            XposedBridge.hookAllMethods(
                ctxClass,
                "isNavBarForceVisible",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (displayIdOf(param.thisObject) != Display.DEFAULT_DISPLAY && BridgeConfig.load().shouldHideExternalTaskbar()) {
                            param.setResult(false)
                        }
                    }
                },
            )
        }

        val stashClass = XposedHelpers.findClassIfExists("com.android.launcher3.taskbar.TaskbarStashController", lpparam.classLoader)
        if (stashClass != null) {
            XposedBridge.hookAllMethods(
                stashClass,
                "shouldAllowTaskbarToAutoStash",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (BridgeConfig.load().shouldHideExternalTaskbar()) {
                            param.setResult(true)
                        }
                    }
                },
            )
            XposedBridge.hookAllMethods(
                stashClass,
                "updateFlagForDesktopModeOnCD",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (BridgeConfig.load().shouldHideExternalTaskbar() && param.args.isNotEmpty() && param.args[0] is Boolean) {
                            param.args[0] = false
                        }
                    }
                },
            )
        }
    }

    private fun displayIdOf(taskbarCtx: Any?): Int {
        val ctx = runCatching { XposedHelpers.getObjectField(taskbarCtx, "mWindowContext") as? Context }.getOrNull() ?: return Display.DEFAULT_DISPLAY
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { ctx.display?.displayId }.getOrNull()?.let { return it }
        }
        return runCatching { XposedHelpers.callMethod(ctx, "getDisplayId") as? Int }.getOrNull() ?: Display.DEFAULT_DISPLAY
    }
}
