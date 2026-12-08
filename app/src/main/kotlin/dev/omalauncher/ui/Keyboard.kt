package dev.omalauncher.ui

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.SurroundingText
import android.view.inputmethod.TextAttribute
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.omalauncher.linux.ImeBridge
import dev.omalauncher.theme.Style
import dev.omalauncher.wayland.GuestImages
import dev.omalauncher.wayland.Keys
import dev.omalauncher.widgets.lang.KeyNames
import kotlin.concurrent.thread

enum class Latch { Off, Once, Locked }

class StickyModifier(
    val code: Int,
) {
    var latch by mutableStateOf(Latch.Off)
}

interface KeyTarget {
    fun key(
        code: Int,
        pressed: Boolean,
    )

    fun typeCodePoint(cp: Int)

    fun paste(text: String)

    fun composing(text: CharSequence) = Unit
}

class KeyboardBridge(
    private val wm: WindowManager,
    private val images: GuestImages,
) {
    var onShortcut: (Int) -> Boolean = { false }

    var onPreImeKey: (KeyEvent) -> Boolean = { false }

    var onCursorMoved: () -> Unit = {}

    var imeBridge: ImeBridge? = null

    var isDesktopFocused: () -> Boolean = { false }

    var flush: () -> Unit = {}

    var target: KeyTarget? = null
        set(value) {
            if (value === field) return
            releaseHeld()
            field = value
        }

    val ctrl = StickyModifier(Keys.KEY_LEFTCTRL)
    val alt = StickyModifier(Keys.KEY_LEFTALT)
    val shift = StickyModifier(Keys.KEY_LEFTSHIFT)
    private val sticky = listOf(ctrl, alt, shift)

    /** Named as `latch(...)` and `android.modifiers` name them. */
    val latches = mapOf("ctrl" to ctrl, "alt" to alt, "shift" to shift)

    private var swallowUp: Int? = null

    fun handle(event: KeyEvent): Boolean {
        if (event.isMetaPressed && event.action == KeyEvent.ACTION_DOWN && onShortcut(event.keyCode)) return true
        // Volume buttons stay Android's; their scancodes would otherwise reach the window as KEY_VOLUMEUP/DOWN. So do
        // Back and a gamepad's buttons: B is Back once nothing takes it, the way out of a window or a terminal tile.
        if (event.keyCode in volumeKeys || event.keyCode == KeyEvent.KEYCODE_BACK || KeyEvent.isGamepadButton(event.keyCode)) return false
        val code = Keys.evdev(event) ?: event.scanCode.takeIf { it > 0 } ?: return false
        if (wm.focused == null && target == null) return false
        if (!Keys.isModifier(code)) {
            if (event.action == KeyEvent.ACTION_DOWN && resetsImeContext(event)) onCursorMoved()
            holdImplied(event.metaState)
        } else if (event.action == KeyEvent.ACTION_DOWN) {
            implied -= code
        }
        forward(event, code)
        if (event.action == KeyEvent.ACTION_UP) liftImplied()
        return true
    }

    private fun forward(
        event: KeyEvent,
        code: Int,
    ) {
        if (event.action == KeyEvent.ACTION_UP && code == swallowUp) {
            swallowUp = null
            return
        }
        if (event.action == KeyEvent.ACTION_UP && code !in down) return
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && latched() && !Keys.isModifier(code)) {
            tap(code)
            swallowUp = code
            return
        }
        // Key repeat is ours (clients get rate 0): replay Android's repeats as release + press.
        if (event.repeatCount > 0) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                key(code, false)
                key(code, true)
            }
            return
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> key(code, true)
            KeyEvent.ACTION_UP -> key(code, false)
        }
    }

    fun type(text: CharSequence) {
        liftImplied()
        for (cp in text.codePoints().toArray()) {
            val mapped = if (cp <= 0xffff) KeyNames.forChar(cp.toChar()) else null
            if (mapped == null) {
                if (!Character.isISOControl(cp)) target?.typeCodePoint(cp) ?: wm.server.postInput { typeCodePoint(cp) }
                continue
            }
            val (code, shift) = mapped
            val heldShifts = down.filter { it == Keys.KEY_LEFTSHIFT || it == Keys.KEY_RIGHTSHIFT }
            withLatched {
                for ((k, pressed) in typingKeys(code, shift, heldShifts)) key(k, pressed)
            }
        }
    }

    fun paste(text: String) {
        liftImplied()
        onCursorMoved()
        val desktopIme = imeBridge
        target?.paste(text)
            ?: if (isDesktopFocused() && desktopIme?.paste(text) == true) {
                Unit
            } else {
                wm.server.insertText(text)
                tap(Keys.KEY_INSERT, Keys.KEY_LEFTSHIFT)
            }
    }

    /** Agents attach an image's path only when it comes as a paste. */
    fun insertImage(
        uri: Uri,
        mime: String,
        done: () -> Unit,
    ) = insertImages(listOf(uri), mime, done)

    fun insertImages(
        uris: List<Uri>,
        mime: String? = null,
        done: () -> Unit = {},
    ) {
        thread(name = "keyboard-image", isDaemon = true) {
            val paths = uris.mapNotNull { images.save(it, mime)?.let(images::guestPath) }
            done()
            if (paths.isEmpty()) return@thread
            val text = paths.joinToString(" ")
            main.post { paste(text) }
        }
    }

    var imagePicker: ImagePicker? = null

    fun pickImages() {
        imagePicker?.launch()
    }

    private val main = Handler(Looper.getMainLooper())

    fun tap(
        code: Int,
        held: Int? = null,
    ) = withLatched {
        held?.let { key(it, true) }
        key(code, true)
        key(code, false)
        held?.let { key(it, false) }
    }

    fun press(combo: KeyNames.Combo) {
        val held = combo.held.filter { code -> sticky.none { it.code == code && it.latch != Latch.Off } }
        withLatched {
            held.forEach { key(it, true) }
            key(combo.code, true)
            key(combo.code, false)
            held.asReversed().forEach { key(it, false) }
        }
    }

    fun latch(
        name: String,
        how: String?,
    ) {
        val m = latches[name] ?: return
        m.latch =
            when (how) {
                "once" -> Latch.Once
                "locked" -> Latch.Locked
                "off" -> Latch.Off
                else -> if (m.latch == Latch.Off) Latch.Once else Latch.Off
            }
    }

    fun clearLatches() = sticky.forEach { it.latch = Latch.Off }

    private fun latched() = sticky.any { it.latch != Latch.Off }

    private inline fun withLatched(block: () -> Unit) {
        val held = sticky.filter { it.latch != Latch.Off }
        held.forEach { key(it.code, true) }
        block()
        held.forEach { key(it.code, false) }
        held.filter { it.latch == Latch.Once }.forEach { it.latch = Latch.Off }
    }

    private val implied = mutableSetOf<Int>()

    /**
     * Some keyboard apps keep a hardware Shift for themselves, like FlorisBoard, which uses it for its own shift key:
     * only the shifted letter comes through, and without this Shift+X typed x (#160). Others send a Ctrl+C as one key
     * with Ctrl in its meta state.
     */
    private fun holdImplied(metaState: Int) {
        for ((mask, left, right) in impliedModifiers) {
            if (metaState and mask != 0 && left !in down && right !in down) {
                key(left, true)
                implied += left
            }
        }
    }

    private fun liftImplied() = implied.toList().forEach { key(it, false) }

    fun releaseHeld() = down.toList().forEach { key(it, false) }

    private val down = mutableSetOf<Int>()

    private fun key(
        code: Int,
        pressed: Boolean,
    ) {
        if (pressed) {
            down += code
        } else {
            down -= code
            implied -= code
        }
        target?.key(code, pressed) ?: wm.server.postInput { key(code, pressed) }
    }

    fun composing(text: CharSequence) {
        target?.composing(text)
    }

    fun imePreedit(text: CharSequence) {
        val t = target
        if (t != null) {
            t.composing(text)
            return
        }
        val s = text.toString()
        val bridge = imeBridge
        if (isDesktopFocused() && bridge?.preedit(s) == true) return
        if (wm.server.hasActiveTextInput) wm.server.postInput { imePreedit(s) }
    }

    fun imeCommit(text: String) {
        if (text.isEmpty()) return
        val t = target
        if (t != null) {
            if ('\n' in text || '\r' in text || '\t' in text || text.length > 16) t.paste(text) else type(text)
            return
        }
        val bridge = imeBridge
        if (isDesktopFocused() && bridge?.commit(text) == true) return
        if (wm.server.hasActiveTextInput) {
            liftImplied()
            wm.server.postInput { imeCommit(text) }
            return
        }
        if ('\n' in text || '\r' in text || '\t' in text || text.length > 16) {
            paste(text)
        } else {
            type(text)
        }
    }

    fun imeDeleteSurrounding(
        beforeChars: Int,
        beforeBytes: Int,
    ) {
        if (beforeChars <= 0 && beforeBytes <= 0) return
        val t = target
        if (t != null) {
            repeat(beforeChars.coerceAtLeast(1)) { tap(Keys.KEY_BACKSPACE) }
            return
        }
        val bridge = imeBridge
        if (isDesktopFocused() && bridge?.deleteSurrounding(beforeBytes, beforeChars.coerceAtLeast(1)) == true) return
        if (wm.server.hasActiveTextInput) {
            wm.server.postInput { imeDeleteSurrounding(beforeBytes, 0) }
            return
        }
        repeat(beforeChars.coerceAtLeast(1)) { tap(Keys.KEY_BACKSPACE) }
    }

    private fun resetsImeContext(event: KeyEvent): Boolean =
        event.isCtrlPressed ||
            event.keyCode in cursorResetKeys
}

class KeyboardSink(
    context: Context,
    private val bridge: KeyboardBridge,
) : View(context) {
    /**
     * A focused editor makes Android route hardware keys through the keyboard app first, which hands some back
     * asynchronously and reorders or doubles keystrokes.
     */
    private var softKeyboard = false

    val wanted get() = softKeyboard

    /** Back closes the soft keyboard without [hide]. */
    val showing get() = ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    // Focusable only while it has the keyboard: one that always is takes the window's focus on its own, and the keys'
    // arrows then never reach home's tiles.
    init {
        isFocusable = false
    }

    private var cjk = false

    private val subtypeObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (softKeyboard && cjkKeyboard() != cjk) imm().restartInput(this@KeyboardSink)
            }
        }

    /** A window can't show what the IME is still composing (pinyin before a candidate is picked); the IME's candidate bar does. */
    private var composing: CharSequence = ""
        set(value) {
            field = value
            bridge.imePreedit(value)
        }

    private val shadow = ImeShadowBuffer()

    var onPreImeKey: ((KeyEvent) -> Boolean)? = null

    private val flushComposing: () -> Unit = {
        val text = composing.toString()
        if (text.isNotEmpty()) {
            composing = ""
            shadow.finishComposing()
            bridge.imeCommit(text)
            imm().restartInput(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        bridge.flush = flushComposing
        bridge.onCursorMoved = shadow::clear
        val uri = Settings.Secure.getUriFor(Settings.Secure.SELECTED_INPUT_METHOD_SUBTYPE)
        context.contentResolver.registerContentObserver(uri, false, subtypeObserver)
    }

    override fun onDetachedFromWindow() {
        if (bridge.flush === flushComposing) bridge.flush = {}
        bridge.onCursorMoved = {}
        context.contentResolver.unregisterContentObserver(subtypeObserver)
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        if (onPreImeKey?.invoke(event) == true || bridge.onPreImeKey(event)) return true
        return super.dispatchKeyEventPreIme(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = bridge.handle(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = bridge.handle(event) || super.onKeyUp(keyCode, event)

    override fun onCheckIsTextEditor() = softKeyboard

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        cjk = cjkKeyboard()
        // Like Termux: no suggestions or autocorrect, raw keys where the IME allows. Gboard
        // drops pinyin and the like in such a field, so those get plain text, autocorrect and all, as does the
        // terminal.keyboard-suggestions setting.
        outAttrs.inputType = terminalInputType(cjk || LauncherStyle.style[Style.TERMINAL_SUGGESTIONS])
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        // So Gboard's clipboard and screenshot suggestions can insert an image, see [KeyboardBridge.insertImage].
        outAttrs.contentMimeTypes = arrayOf("image/*")
        return object : BaseInputConnection(this, false) {
            override fun getTextBeforeCursor(
                n: Int,
                flags: Int,
            ): CharSequence = shadow.textBeforeCursor(n)

            override fun getSurroundingText(
                beforeLength: Int,
                afterLength: Int,
                flags: Int,
            ): SurroundingText? {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
                val before = shadow.textBeforeCursor(beforeLength)
                return SurroundingText(before, before.length, before.length, 0)
            }

            override fun setComposingRegion(
                start: Int,
                end: Int,
            ): Boolean {
                shadow.setComposingRegion(start, end)
                return true
            }

            override fun setComposingText(
                text: CharSequence,
                newCursorPosition: Int,
            ): Boolean {
                shadow.setComposing(text.toString())
                composing = text
                return true
            }

            override fun finishComposingText(): Boolean {
                val text = composing.toString()
                composing = ""
                shadow.finishComposing()
                bridge.imeCommit(text)
                return true
            }

            override fun commitText(
                text: CharSequence,
                newCursorPosition: Int,
            ): Boolean {
                composing = ""
                val s = text.toString()
                shadow.appendCommitted(s)
                bridge.imeCommit(s)
                return true
            }

            override fun deleteSurroundingText(
                beforeLength: Int,
                afterLength: Int,
            ): Boolean {
                if (beforeLength <= 0) return true
                val (chars, bytes) = shadow.deleteBefore(beforeLength)
                bridge.imeDeleteSurrounding(chars, bytes)
                return true
            }

            /**
             * A suggestion tapped that changes letters already typed, teh to the: Gboard replaces them here instead of
             * composing. They end at the cursor, so they're backspaced over; the base class would only edit its own
             * empty buffer, and the terminal would keep the old word.
             */
            override fun replaceText(
                start: Int,
                end: Int,
                text: CharSequence,
                newCursorPosition: Int,
                textAttribute: TextAttribute?,
            ): Boolean {
                composing = ""
                if (end > start) {
                    val (chars, bytes) = shadow.deleteBefore(end - start)
                    bridge.imeDeleteSurrounding(chars, bytes)
                }
                val s = text.toString()
                shadow.appendCommitted(s)
                bridge.imeCommit(s)
                return true
            }

            override fun commitContent(
                info: InputContentInfo,
                flags: Int,
                opts: Bundle?,
            ): Boolean {
                val description = info.description
                val mime = (0 until description.mimeTypeCount).map(description::getMimeType).firstOrNull { it.startsWith("image/") }
                if (mime == null) return false
                if (flags and INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0) {
                    runCatching { info.requestPermission() }.onFailure { return false }
                }
                bridge.insertImage(info.contentUri, mime) { info.releasePermission() }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                // Text with no key code, which some IMEs send as one event.
                if (event.action == KeyEvent.ACTION_MULTIPLE && event.keyCode == KeyEvent.KEYCODE_UNKNOWN) {
                    event.characters?.let {
                        shadow.appendCommitted(it)
                        bridge.imeCommit(it)
                    }
                } else {
                    bridge.handle(event)
                }
                return true
            }
        }
    }

    private fun imm() = context.getSystemService(InputMethodManager::class.java)

    private fun cjkKeyboard(): Boolean {
        val subtype = imm().currentInputMethodSubtype ?: return false
        @Suppress("DEPRECATION")
        val language = subtype.languageTag.ifEmpty { subtype.locale }.substringBefore('-').substringBefore('_')
        return language in cjkLanguages
    }

    fun toggle() = if (softKeyboard) hide() else show()

    fun toggleQuiet() = if (softKeyboard) hide() else attachQuiet()

    fun attachQuiet() {
        val imm = imm()
        softKeyboard = true
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
        imm.restartInput(this)
    }

    fun show() {
        val imm = imm()
        softKeyboard = true
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
        imm.restartInput(this)
        imm.showSoftInput(this, 0)
    }

    fun hide() {
        if (!softKeyboard) return
        val imm = imm()
        imm.hideSoftInputFromWindow(windowToken, 0)
        softKeyboard = false
        if (composing.isNotEmpty()) composing = ""
        shadow.clear()
        bridge.clearLatches()
        imm.restartInput(this)
        clearFocus()
        isFocusable = false
    }
}

/** The terminal input's type: plain text, or a password field that hides suggestions and takes raw keys. */
internal fun terminalInputType(plain: Boolean) =
    if (plain) {
        InputType.TYPE_CLASS_TEXT
    } else {
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }

/**
 * The key presses that type the US key [code], shifted or not, while the keyboard's own Shift keys [heldShifts] are
 * down: a Russian layout types "," with Shift held, which the US comma key gives only without it (#418).
 */
internal fun typingKeys(
    code: Int,
    shift: Boolean,
    heldShifts: List<Int>,
): List<Pair<Int, Boolean>> =
    buildList {
        val lifted = if (shift) emptyList() else heldShifts
        val added = shift && heldShifts.isEmpty()
        lifted.forEach { add(it to false) }
        if (added) add(Keys.KEY_LEFTSHIFT to true)
        add(code to true)
        add(code to false)
        if (added) add(Keys.KEY_LEFTSHIFT to false)
        lifted.forEach { add(it to true) }
    }

private val cjkLanguages = setOf("zh", "ja", "ko")

private val impliedModifiers =
    listOf(
        Triple(KeyEvent.META_SHIFT_ON, Keys.KEY_LEFTSHIFT, Keys.KEY_RIGHTSHIFT),
        Triple(KeyEvent.META_CTRL_ON, Keys.KEY_LEFTCTRL, Keys.KEY_RIGHTCTRL),
        Triple(KeyEvent.META_ALT_ON, Keys.KEY_LEFTALT, Keys.KEY_RIGHTALT),
        Triple(KeyEvent.META_META_ON, Keys.KEY_LEFTMETA, Keys.KEY_RIGHTMETA),
    )

private val volumeKeys = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)

private val cursorResetKeys =
    setOf(
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_MOVE_HOME,
        KeyEvent.KEYCODE_MOVE_END,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_TAB,
        KeyEvent.KEYCODE_ESCAPE,
    )
