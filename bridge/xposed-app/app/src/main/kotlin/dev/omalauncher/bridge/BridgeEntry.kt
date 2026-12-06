package dev.omalauncher.bridge

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import dev.omalauncher.bridge.hooks.CaptionThemeHook
import dev.omalauncher.bridge.hooks.DesktopCompatPolicyHook
import dev.omalauncher.bridge.hooks.DesktopFirstPolicyHook
import dev.omalauncher.bridge.hooks.DesktopKeyPassthroughHook
import dev.omalauncher.bridge.hooks.DesktopTaskLimitHook
import dev.omalauncher.bridge.hooks.DisplayInsetsHook
import dev.omalauncher.bridge.hooks.ExternalStatusBarInsetsHook
import dev.omalauncher.bridge.hooks.ExternalTaskbarHook
import dev.omalauncher.bridge.hooks.SecondaryHomePriorityHook

class BridgeEntry : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        when (lpparam.packageName) {
            "android" -> {
                runSafely("DesktopCompatPolicyHook") { DesktopCompatPolicyHook.install(lpparam) }
                runSafely("ExternalStatusBarInsetsHook") { ExternalStatusBarInsetsHook.install(lpparam) }
                runSafely("SecondaryHomePriorityHook") { SecondaryHomePriorityHook.install(lpparam) }
                runSafely("DesktopKeyPassthroughHook") { DesktopKeyPassthroughHook.install(lpparam) }
                runSafely("DisplayInsetsHook") { DisplayInsetsHook.install(lpparam) }
            }
            "com.android.systemui" -> {
                runSafely("DesktopCompatPolicyHook") { DesktopCompatPolicyHook.install(lpparam) }
                runSafely("ExternalStatusBarInsetsHook") { ExternalStatusBarInsetsHook.install(lpparam) }
                runSafely("DesktopTaskLimitHook") { DesktopTaskLimitHook.install(lpparam) }
                runSafely("DesktopFirstPolicyHook") { DesktopFirstPolicyHook.install(lpparam) }
                runSafely("CaptionThemeHook") { CaptionThemeHook.install(lpparam) }
            }
            "com.google.android.apps.nexuslauncher" -> {
                runSafely("DesktopCompatPolicyHook") { DesktopCompatPolicyHook.install(lpparam) }
                runSafely("ExternalTaskbarHook") { ExternalTaskbarHook.install(lpparam) }
            }
        }
    }

    private fun runSafely(
        name: String,
        block: () -> Unit,
    ) {
        runCatching(block).onFailure { err ->
            XposedBridge.log("OmalauncherBridge[$name] skipped: ${err.message}")
        }
    }
}
