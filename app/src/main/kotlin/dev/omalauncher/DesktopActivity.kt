package dev.omalauncher

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager as AndroidWindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.omalauncher.system.AppLanguage
import dev.omalauncher.theme.Style
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.KeyboardSink
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.LeftToRight
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.applySystemBars
import dev.omalauncher.ui.linuxWindowInput
import dev.omalauncher.wayland.WindowRenderer
import dev.omalauncher.wayland.XdgToplevel

class DesktopActivity : ComponentActivity() {
    private val runtime get() = (application as App).runtime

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
        window.addFlags(AndroidWindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applySystemBars(this, Palette.isLight)
        enterImmersive()
        runtime.desktop.onCloseActivity = {
            if (!isFinishing && !isDestroyed) finishAndRemoveTask()
        }
        setContent {
            BackHandler(enabled = runtime.desktop.window != null) {}
            LeftToRight { DesktopContent() }
        }
    }

    private fun enterImmersive() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun currentDisplayId(): Int =
        (if (Build.VERSION.SDK_INT >= 30) display else window.decorView.display)?.displayId ?: Display.DEFAULT_DISPLAY

    @Composable
    private fun DesktopContent() {
        val desktop = runtime.desktop
        val toplevel = desktop.window
        val error = desktop.lastError
        val displayId = currentDisplayId()
        val external = displayId != Display.DEFAULT_DISPLAY
        LaunchedEffect(toplevel) {
            if (toplevel != null) runtime.wm.focus(toplevel)
        }
        Box(Modifier.fillMaxSize().background(Palette.background)) {
            if (toplevel != null) {
                DesktopSurface(toplevel, external)
            } else {
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    BasicText(
                        stringResource(if (error != null) R.string.linux_desktop_failed else R.string.linux_desktop_starting),
                        style = Mono.copy(color = if (error != null) Palette.red else Palette.foreground, fontSize = TextSize.Large),
                    )
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        BasicText(error, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            BracketAction(stringResource(R.string.linux_retry), Palette.accent) {
                                desktop.start(displayId)
                            }
                            BracketAction(stringResource(R.string.link_close), Palette.muted) {
                                finishAndRemoveTask()
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DesktopSurface(
        toplevel: XdgToplevel,
        external: Boolean,
    ) {
        var sink by remember { mutableStateOf<KeyboardSink?>(null) }
        val background = Palette.background.toArgb()
        val displayId = currentDisplayId()
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                factory = { KeyboardSink(it, runtime.keyboard).also { v -> sink = v } },
                modifier = Modifier.size(1.dp),
            )
            AndroidView(
                factory = { context -> DesktopSurfaceView(context, runtime, toplevel, displayId) },
                update = { it.background = background },
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .linuxWindowInput(runtime.wm, toplevel) {
                        if (!external) sink?.takeUnless { it.showing }?.show()
                    },
            )
            if (!external && LauncherStyle.style[Style.KEYBOARD_BUTTON]) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .size(40.dp)
                        .background(Palette.overlay, CircleShape)
                        .focusProperties { canFocus = false }
                        .clickable { sink?.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("⌨", style = Mono.copy(color = Palette.foreground))
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        runtime.screenStarted()
    }

    override fun onResume() {
        super.onResume()
        enterImmersive()
        runtime.desktop.window?.let(runtime.wm::focus)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enterImmersive()
            runtime.desktop.window?.let(runtime.wm::focus)
        }
    }

    override fun onPause() {
        super.onPause()
        runtime.keyboard.releaseHeld()
    }

    override fun onStop() {
        super.onStop()
        runtime.screenStopped()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            runtime.desktop.onCloseActivity = null
            if (runtime.desktop.running) runtime.desktop.stop()
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (runtime.desktop.window != null && runtime.keyboard.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }
}

private class DesktopSurfaceView(
    context: Context,
    private val runtime: Runtime,
    private val window: XdgToplevel,
    private val displayId: Int,
) : SurfaceView(context),
    SurfaceHolder.Callback {
    private val renderer = WindowRenderer(runtime.server, window)

    var background by renderer::background

    init {
        holder.addCallback(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        window.renderer = renderer
    }

    override fun onDetachedFromWindow() {
        if (window.renderer === renderer) window.renderer = null
        renderer.release()
        super.onDetachedFromWindow()
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int,
    ) {
        renderer.visibleHeight = height
        renderer.attach(holder.surface, width, height)
        runtime.desktop.applySurfaceSize(width, height, display?.displayId ?: displayId)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = renderer.detach()
}
