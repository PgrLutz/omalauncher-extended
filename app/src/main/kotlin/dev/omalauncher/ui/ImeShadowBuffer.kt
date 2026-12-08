package dev.omalauncher.ui

internal class ImeShadowBuffer(
    private val maxChars: Int = 256,
) {
    private val text = StringBuilder()
    private var composingStart = -1
    private var composingEnd = -1

    fun appendCommitted(value: String) {
        if (composingStart >= 0 && composingEnd >= composingStart) {
            text.replace(composingStart, composingEnd, value)
            composingStart = -1
            composingEnd = -1
        } else {
            text.append(value)
        }
        trimToMax()
    }

    fun setComposing(value: String) {
        if (composingStart >= 0 && composingEnd >= composingStart) {
            text.replace(composingStart, composingEnd, value)
            composingEnd = composingStart + value.length
        } else {
            composingStart = text.length
            text.append(value)
            composingEnd = text.length
        }
        if (value.isEmpty()) {
            composingStart = -1
            composingEnd = -1
        }
        trimToMax()
    }

    fun finishComposing(): String {
        if (composingStart < 0 || composingEnd <= composingStart) {
            composingStart = -1
            composingEnd = -1
            return ""
        }
        val out = text.substring(composingStart, composingEnd)
        composingStart = -1
        composingEnd = -1
        trimToMax()
        return out
    }

    fun setComposingRegion(
        start: Int,
        end: Int,
    ) {
        val lo = minOf(start, end).coerceIn(0, text.length)
        val hi = maxOf(start, end).coerceIn(0, text.length)
        if (lo == hi) {
            composingStart = -1
            composingEnd = -1
        } else {
            composingStart = lo
            composingEnd = hi
        }
    }

    fun textBeforeCursor(n: Int): String {
        if (n <= 0 || text.isEmpty()) return ""
        val count = minOf(n, text.length)
        return text.substring(text.length - count, text.length)
    }

    fun deleteBefore(requestedChars: Int): Pair<Int, Int> {
        val chars = requestedChars.coerceAtLeast(0)
        if (chars == 0) return 0 to 0
        val knownChars = minOf(chars, text.length)
        val slice = if (knownChars > 0) text.substring(text.length - knownChars, text.length) else ""
        val bytes = slice.toByteArray(Charsets.UTF_8).size + (chars - knownChars)
        if (knownChars > 0) text.delete(text.length - knownChars, text.length)
        if (composingStart >= text.length) {
            composingStart = -1
            composingEnd = -1
        } else if (composingEnd > text.length) {
            composingEnd = text.length
        }
        return chars to bytes
    }

    fun clear() {
        text.setLength(0)
        composingStart = -1
        composingEnd = -1
    }

    private fun trimToMax() {
        val excess = text.length - maxChars
        if (excess <= 0) return
        text.delete(0, excess)
        if (composingStart >= 0) {
            composingStart = (composingStart - excess).coerceAtLeast(0)
            composingEnd = (composingEnd - excess).coerceAtLeast(0)
            if (composingEnd <= composingStart) {
                composingStart = -1
                composingEnd = -1
            }
        }
    }
}
