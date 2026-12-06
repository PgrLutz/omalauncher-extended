package dev.omalauncher.bridge.hooks

import android.app.ActivityManager
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig

object DesktopFirstPolicyHook {
    private const val PKG = "dev.omalauncher"

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val ctrlClass = XposedHelpers.findClassIfExists("com.android.wm.shell.desktopmode.DesktopTasksController", lpparam.classLoader) ?: return
        XposedBridge.hookAllMethods(
            ctrlClass,
            "shouldForceEnterDesktopByDesktopFirstPolicy",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val cfg = BridgeConfig.load()
                    val taskInfo = param.args.firstOrNull() as? ActivityManager.RunningTaskInfo ?: return
                    val comp = taskInfo.baseActivity ?: taskInfo.topActivity ?: return
                    if (comp.packageName == PKG) {
                        val cls = comp.className
                        when {
                            cls.endsWith("SecondaryHomeActivity") -> param.setResult(false)
                            cls.endsWith("DesktopActivity") -> {
                                when {
                                    cfg.desktopMode == "windowed-sway" -> param.setResult(true)
                                    cfg.respectSwayFullscreen -> param.setResult(false)
                                }
                            }
                            cls.endsWith("LinuxWindowActivity") ||
                                cls.endsWith("TerminalWindow") ||
                                cls.endsWith("BtopWindow") -> {
                                if (cfg.desktopMode == "hybrid") {
                                    param.setResult(true)
                                }
                            }
                        }
                    } else if (cfg.respectSwayFullscreen && cfg.desktopMode == "sway" && cfg.swayForeground) {
                        param.setResult(false)
                    }
                }
            },
        )
    }
}
