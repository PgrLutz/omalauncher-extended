package dev.omalauncher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.LeftToRight
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.applySystemBars

class SecondaryHomeActivity : ComponentActivity() {
    private val runtime get() = (application as App).runtime
    private var actionsExpanded by mutableStateOf(false)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (application !is App) {
            finish()
            return
        }
        applySystemBars(this, Palette.isLight)
        setContent {
            LeftToRight { SecondaryHomeContent() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        actionsExpanded = !actionsExpanded
    }

    override fun onResume() {
        super.onResume()
        runtime.desktop.refreshDisplays()
        runtime.desktop.registerForegroundHost(currentDisplayId(), this)
    }

    override fun onPause() {
        super.onPause()
        runtime.desktop.unregisterForegroundHost(this)
    }

    private fun currentDisplayId(): Int =
        (if (Build.VERSION.SDK_INT >= 30) display else window.decorView.display)?.displayId ?: Display.DEFAULT_DISPLAY

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_SPACE &&
            event.isAltPressed &&
            !event.isCtrlPressed &&
            !event.isMetaPressed &&
            event.action == KeyEvent.ACTION_DOWN &&
            runtime.desktop.mode == dev.omalauncher.linux.DesktopManager.MODE_HYBRID
        ) {
            if (event.repeatCount == 0) runtime.openHybridLauncher(currentDisplayId())
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Composable
    private fun SecondaryHomeContent() {
        val displayId = currentDisplayId()
        val ext =
            runtime.desktop.externalDisplays.firstOrNull { it.id == displayId }
                ?: runtime.desktop.externalDisplays.firstOrNull()
        val displayName = ext?.name ?: stringResource(R.string.linux_desktop_title)
        val linuxWindows = runtime.wm.appWindows.size
        val swayRunning = runtime.desktop.running && runtime.desktop.window != null

        Box(Modifier.fillMaxSize().background(Palette.background).padding(24.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(
                    stringResource(R.string.linux_desktop_secondary_ready, displayName),
                    style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Large),
                )
                BasicText(
                    stringResource(R.string.linux_desktop_secondary_windows, linuxWindows),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BracketAction(stringResource(R.string.linux_desktop_open_terminal), Palette.accent) {
                        runtime.terminal(null, getString(R.string.activity_terminal), displayId = displayId)
                    }
                    BracketAction(stringResource(R.string.linux_desktop_open_sway), Palette.green) {
                        runtime.desktop.start(displayId, forceSway = true)
                    }
                    if (swayRunning) {
                        BracketAction(stringResource(R.string.linux_desktop_park_sway), Palette.muted) {
                            runtime.desktop.park()
                        }
                    }
                    BracketAction(stringResource(R.string.linux_desktop_open_apps), Palette.foreground) {
                        if (runtime.desktop.mode == dev.omalauncher.linux.DesktopManager.MODE_HYBRID) {
                            runtime.openHybridLauncher(displayId)
                        } else {
                            actionsExpanded = !actionsExpanded
                        }
                    }
                }
                if (actionsExpanded) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (app in runtime.linuxApps.apps.take(8)) {
                            BracketAction(app.name, Palette.accent) { runtime.launch(app) }
                        }
                        for (app in runtime.androidApps.apps.take(12)) {
                            BracketAction(app.label, Palette.foreground) { runtime.androidApps.open(app, displayId) }
                        }
                    }
                }
            }
        }
    }
}
