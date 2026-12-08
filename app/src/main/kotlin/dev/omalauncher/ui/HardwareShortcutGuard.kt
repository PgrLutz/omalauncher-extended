package dev.omalauncher.ui

import android.view.KeyEvent

class HardwareShortcutGuard(
    private val sink: () -> KeyboardSink?,
    private val onImagePicker: () -> Unit,
    private val onAltSpace: (KeyEvent) -> Boolean,
) {
    private var swallowAltSpaceUp = false
    private var swallowCtrlAltKUp = false
    private var swallowCtrlAltIUp = false

    fun handle(event: KeyEvent): Boolean {
        val action = event.action
        val code = event.keyCode
        if (action == KeyEvent.ACTION_UP) {
            if (swallowAltSpaceUp && code == KeyEvent.KEYCODE_SPACE) {
                swallowAltSpaceUp = false
                return onAltSpace(event)
            }
            if (swallowCtrlAltKUp && code == KeyEvent.KEYCODE_K) {
                swallowCtrlAltKUp = false
                return true
            }
            if (swallowCtrlAltIUp && code == KeyEvent.KEYCODE_I) {
                swallowCtrlAltIUp = false
                return true
            }
            return false
        }
        if (action != KeyEvent.ACTION_DOWN) return false
        if (code == KeyEvent.KEYCODE_SPACE && event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed && !event.isShiftPressed) {
            swallowAltSpaceUp = true
            if (event.repeatCount == 0) sink()?.hide()
            return onAltSpace(event)
        }
        if (code == KeyEvent.KEYCODE_K && event.isCtrlPressed && event.isAltPressed && !event.isMetaPressed) {
            swallowCtrlAltKUp = true
            if (event.repeatCount == 0) sink()?.toggleQuiet()
            return true
        }
        if (code == KeyEvent.KEYCODE_I && event.isCtrlPressed && event.isAltPressed && !event.isMetaPressed) {
            swallowCtrlAltIUp = true
            if (event.repeatCount == 0) onImagePicker()
            return true
        }
        return false
    }

    fun reset() {
        swallowAltSpaceUp = false
        swallowCtrlAltKUp = false
        swallowCtrlAltIUp = false
    }
}
