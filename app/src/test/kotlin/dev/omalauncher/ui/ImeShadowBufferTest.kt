package dev.omalauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ImeShadowBufferTest {
    @Test fun appendAndReadBeforeCursor() {
        val buf = ImeShadowBuffer(maxChars = 16)
        buf.appendCommitted("hello world")
        assertEquals("world", buf.textBeforeCursor(5))
        assertEquals("hello world", buf.textBeforeCursor(100))
        assertEquals("", buf.textBeforeCursor(0))
    }

    @Test fun composingReplacesActiveSpanAndFinishesCleanly() {
        val buf = ImeShadowBuffer()
        buf.appendCommitted("hi ")
        buf.setComposing("worl")
        assertEquals("hi worl", buf.textBeforeCursor(50))
        buf.setComposing("world")
        assertEquals("hi world", buf.textBeforeCursor(50))
        assertEquals("world", buf.finishComposing())
        assertEquals("", buf.finishComposing())
        assertEquals("hi world", buf.textBeforeCursor(50))
    }

    @Test fun composingRegionReplacesTargetedSpanOnCommit() {
        val buf = ImeShadowBuffer()
        buf.appendCommitted("teh cat")
        buf.setComposingRegion(0, 3)
        buf.appendCommitted("the")
        assertEquals("the cat", buf.textBeforeCursor(50))
    }

    @Test fun deleteBeforeCountsUtf8BytesAccurately() {
        val buf = ImeShadowBuffer()
        buf.appendCommitted("aé😀")
        val (chars, bytes) = buf.deleteBefore(3)
        assertEquals(3, chars)
        assertEquals(6, bytes)
        assertEquals("a", buf.textBeforeCursor(50))

        val (extraChars, extraBytes) = buf.deleteBefore(4)
        assertEquals(4, extraChars)
        assertEquals(4, extraBytes)
        assertEquals("", buf.textBeforeCursor(50))
    }

    @Test fun trimsBeyondMaxCharsAndClears() {
        val buf = ImeShadowBuffer(maxChars = 6)
        buf.appendCommitted("abcdefgh")
        assertEquals("cdefgh", buf.textBeforeCursor(50))
        buf.setComposing("ij")
        assertEquals("efghij", buf.textBeforeCursor(50))
        buf.clear()
        assertEquals("", buf.textBeforeCursor(50))
    }
}
