package dev.omalauncher.bridge.hooks

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig

object DesktopCompatPolicyHook {
    private const val PKG = "dev.omalauncher"

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val compatClass =
            XposedHelpers.findClassIfExists(
                "com.android.internal.policy.DesktopModeCompatPolicy",
                lpparam.classLoader,
            ) ?: return
        XposedBridge.hookAllMethods(
            compatClass,
            "isPartOfDefaultHomePackageOrNoHomeAvailable",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val cfg = BridgeConfig.load()
                    if (!cfg.allowOmalauncherInDesk) return
                    val pkg = param.args.getOrNull(0) as? String ?: return
                    if (pkg != PKG) return
                    val activityName = param.args.getOrNull(2) as? String ?: return
                    if (isAllowedDesktopActivity(activityName, cfg)) {
                        param.setResult(false)
                    }
                }
            },
        )
    }

    fun isAllowedDesktopActivity(
        cls: String,
        cfg: BridgeConfig,
    ): Boolean {
        val simple = cls.substringAfterLast('.')
        if (simple == "MainActivity" || simple == "SecondaryHomeActivity") return false
        if (simple == "DesktopActivity") return cfg.desktopMode == "windowed-sway"
        return simple == "LinuxWindowActivity" ||
            simple == "HybridLauncherActivity" ||
            simple.endsWith("Window") ||
            simple == "FilesActivity" ||
            simple == "SettingsActivity" ||
            simple == "EditorActivity" ||
            simple == "OwlAppActivity" ||
            simple == "VoiceActivity"
    }
}
