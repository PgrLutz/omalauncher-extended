package dev.omalauncher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TwoFingerMoveTest {
    @Test fun distinguishesSwipesPinchesAndThreshold() {
        assertNull(twoFingerMove(0f, 0f, 100f, 0f, 10f, 10f, 110f, 10f, 48f))
        assertEquals(TwoFingerMove.Up, twoFingerMove(0f, 100f, 100f, 100f, 0f, 20f, 100f, 20f, 48f))
        assertEquals(TwoFingerMove.Down, twoFingerMove(0f, 0f, 100f, 0f, 0f, 80f, 100f, 80f, 48f))
        assertEquals(TwoFingerMove.PinchIn, twoFingerMove(0f, 0f, 200f, 0f, 40f, 0f, 160f, 0f, 48f))
        assertEquals(TwoFingerMove.PinchOut, twoFingerMove(50f, 0f, 150f, 0f, 0f, 0f, 200f, 0f, 48f))
        assertEquals(TwoFingerMove.Sideways, twoFingerMove(0f, 0f, 0f, 100f, 80f, 0f, 80f, 100f, 48f))
    }
}
