package dev.omalauncher.bridge.hooks

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig

object DesktopTaskLimitHook {
    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cfgClass = XposedHelpers.findClassIfExists("com.android.wm.shell.shared.desktopmode.DesktopConfigImpl", lpparam.classLoader)
        if (cfgClass != null) {
            XposedBridge.hookAllConstructors(
                cfgClass,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val maxTasks = BridgeConfig.load().maxTasks
                        if (maxTasks > 0) {
                            runCatching { XposedHelpers.setIntField(param.thisObject, "maxTaskLimit", maxTasks) }
                        }
                    }
                },
            )
        }

        val limiterClass = XposedHelpers.findClassIfExists("com.android.wm.shell.desktopmode.DesktopTasksLimiter", lpparam.classLoader)
        if (limiterClass != null) {
            XposedBridge.hookAllConstructors(
                limiterClass,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val maxTasks = BridgeConfig.load().maxTasks
                        if (maxTasks > 0) {
                            runCatching { XposedHelpers.setObjectField(param.thisObject, "maxTasksLimit", Integer.valueOf(maxTasks)) }
                        }
                    }
                },
            )
            XposedBridge.hookAllMethods(
                limiterClass,
                "getTaskIdToMinimize",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val maxTasks = BridgeConfig.load().maxTasks
                        if (maxTasks <= 0) return
                        runCatching { XposedHelpers.setObjectField(param.thisObject, "maxTasksLimit", Integer.valueOf(maxTasks)) }
                        val list = param.args.firstOrNull() as? List<*> ?: return
                        if (list.size <= maxTasks) {
                            param.setResult(null)
                        }
                    }
                },
            )
        }
    }
}
