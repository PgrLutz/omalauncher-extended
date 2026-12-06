package dev.omalauncher.bridge.hooks

import android.content.ComponentName
import android.content.Intent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.BridgeConfig

object SecondaryHomePriorityHook {
    private const val TARGET_PKG = "dev.omalauncher"
    private const val TARGET_CLS = "dev.omalauncher.SecondaryHomeActivity"

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val atmsClass = XposedHelpers.findClassIfExists("com.android.server.wm.ActivityTaskManagerService", lpparam.classLoader)
        if (atmsClass != null) {
            XposedBridge.hookAllMethods(
                atmsClass,
                "getSecondaryHomeIntent",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (BridgeConfig.load().preferSecondaryHome && param.args.isNotEmpty()) {
                            param.args[0] = TARGET_PKG
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!BridgeConfig.load().preferSecondaryHome) return
                        val intent = param.result as? Intent ?: return
                        intent.setPackage(TARGET_PKG)
                        intent.component = ComponentName(TARGET_PKG, TARGET_CLS)
                    }
                },
            )
        }
    }
}
