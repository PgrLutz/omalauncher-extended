package dev.omalauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowInputTest {
    @Test
    fun discreteWheelStepsPreservesDirectionAndRounds() {
        assertEquals(0, discreteWheelSteps(0f))
        assertEquals(1, discreteWheelSteps(1f))
        assertEquals(-1, discreteWheelSteps(-1f))
        assertEquals(1, discreteWheelSteps(0.2f))
        assertEquals(-1, discreteWheelSteps(-0.2f))
        assertEquals(3, discreteWheelSteps(2.6f))
        assertEquals(-3, discreteWheelSteps(-2.6f))
    }
}
