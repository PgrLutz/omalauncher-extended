package dev.omalauncher.ui

import android.net.Uri
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import dev.omalauncher.Runtime
import dev.omalauncher.wayland.XdgToplevel
import kotlinx.coroutines.launch

/** Android's photo picker needs no permission: it hands over only what's picked. */
class ImagePicker(
    private val activity: ComponentActivity,
    private val runtime: () -> Runtime,
) {
    private var target: XdgToplevel? = null
    private var keyTarget: KeyTarget? = null
    private var sink: KeyboardSink? = null
    private var quietSink = false

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(), ::picked)

    fun launch() {
        keyTarget = runtime().keyboard.target
        target = if (keyTarget == null) runtime().wm.focused else null
        if (keyTarget == null && target == null) return
        val focused = activity.currentFocus as? KeyboardSink
        sink = focused
        quietSink = focused != null && focused.wanted && !focused.showing
        launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun picked(uris: List<Uri>) {
        val window = target
        val keyTarget = keyTarget
        if (window == null && keyTarget == null) return
        val sink = sink
        val wasQuiet = quietSink
        target = null
        this.keyTarget = null
        this.sink = null
        quietSink = false
        // Android delivers the result before onResume, which takes the keyboard from home's terminal tiles.
        activity.lifecycleScope.launch {
            activity.withResumed {
                val runtime = runtime()
                if (keyTarget != null && runtime.keyboard.target !== keyTarget) return@withResumed
                if (window != null) {
                    if (window === runtime.desktop.window) {
                        if (runtime.wm.focused !== window) runtime.wm.focus(window)
                    } else if (!runtime.terminals.refocus(window)) {
                        return@withResumed
                    }
                }
                sink?.takeIf { it.isAttachedToWindow }?.let { restoreKeyboard(it, wasQuiet) }
                if (uris.isNotEmpty()) runtime.keyboard.insertImages(uris)
            }
        }
    }

    /** Android shows the soft keyboard only once the window has focus again, a moment after it resumes. */
    private fun restoreKeyboard(
        sink: KeyboardSink,
        quiet: Boolean,
    ) {
        if (sink.hasWindowFocus()) {
            if (quiet) sink.attachQuiet() else sink.show()
            return
        }
        sink.viewTreeObserver.addOnWindowFocusChangeListener(
            object : ViewTreeObserver.OnWindowFocusChangeListener {
                override fun onWindowFocusChanged(hasFocus: Boolean) {
                    if (!hasFocus) return
                    sink.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                    if (quiet) sink.attachQuiet() else sink.show()
                }
            },
        )
    }
}
