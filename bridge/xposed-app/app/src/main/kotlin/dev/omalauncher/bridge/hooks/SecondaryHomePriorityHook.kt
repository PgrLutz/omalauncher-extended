package dev.omalauncher.bridge.hooks

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.util.Pair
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

        val rwcClass = XposedHelpers.findClassIfExists("com.android.server.wm.RootWindowContainer", lpparam.classLoader)
        if (rwcClass != null) {
            XposedBridge.hookAllMethods(
                rwcClass,
                "resolveSecondaryHomeActivity",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!BridgeConfig.load().preferSecondaryHome) return
                        val current = param.result as? Pair<*, *>
                        val curInfo = current?.first as? ActivityInfo
                        if (curInfo != null && curInfo.packageName == TARGET_PKG && curInfo.name == TARGET_CLS) return
                        val userId = param.args.getOrNull(0) as? Int ?: return
                        val tda = param.args.getOrNull(1) ?: return
                        val intent =
                            Intent(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_SECONDARY_HOME)
                                .setComponent(ComponentName(TARGET_PKG, TARGET_CLS))
                        val aInfo =
                            runCatching {
                                XposedHelpers.callMethod(param.thisObject, "resolveHomeActivity", userId, intent) as? ActivityInfo
                            }.getOrNull() ?: return
                        if (aInfo.packageName != TARGET_PKG || aInfo.name != TARGET_CLS) return
                        val allowed =
                            runCatching {
                                XposedHelpers.callMethod(param.thisObject, "canStartHomeOnDisplayArea", aInfo, tda, false) as? Boolean
                            }.getOrDefault(false)
                        if (allowed) {
                            param.result = Pair.create(aInfo, intent)
                        }
                    }
                },
            )
        }
    }
}
