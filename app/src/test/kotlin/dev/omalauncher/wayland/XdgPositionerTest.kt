package dev.omalauncher.wayland

import org.junit.Assert.assertEquals
import org.junit.Test

class XdgPositionerTest {
    @Test
    fun unconstrainedPopupInsideBoundsStaysUnchanged() {
        val result =
            constrainPopupGeometry(
                anchorRect = Geometry(100, 100, 40, 20),
                anchor = 6,
                gravity = 8,
                width = 120,
                height = 80,
                offsetX = 0,
                offsetY = 0,
                constraintAdjustment = XdgPositioner.SLIDE_X or XdgPositioner.FLIP_Y,
                boundsWidth = 1000,
                boundsHeight = 800,
            )
        assertEquals(Geometry(100, 120, 120, 80), result)
    }

    @Test
    fun flipXMovesOverflowingRightPopupLeft() {
        val result =
            constrainPopupGeometry(
                anchorRect = Geometry(920, 100, 60, 30),
                anchor = 8,
                gravity = 8,
                width = 200,
                height = 80,
                offsetX = 0,
                offsetY = 0,
                constraintAdjustment = XdgPositioner.FLIP_X,
                boundsWidth = 1000,
                boundsHeight = 800,
            )
        assertEquals(Geometry(720, 130, 200, 80), result)
    }

    @Test
    fun flipYMovesOverflowingBottomPopupAbove() {
        val result =
            constrainPopupGeometry(
                anchorRect = Geometry(100, 740, 60, 40),
                anchor = 6,
                gravity = 8,
                width = 150,
                height = 120,
                offsetX = 0,
                offsetY = 0,
                constraintAdjustment = XdgPositioner.FLIP_Y,
                boundsWidth = 1000,
                boundsHeight = 800,
            )
        assertEquals(Geometry(100, 620, 150, 120), result)
    }

    @Test
    fun slideClampsPopupInsideBounds() {
        val result =
            constrainPopupGeometry(
                anchorRect = Geometry(450, 760, 20, 20),
                anchor = 2,
                gravity = 2,
                width = 200,
                height = 100,
                offsetX = 0,
                offsetY = 0,
                constraintAdjustment = XdgPositioner.SLIDE_X or XdgPositioner.SLIDE_Y,
                boundsWidth = 500,
                boundsHeight = 800,
            )
        assertEquals(Geometry(300, 700, 200, 100), result)
    }

    @Test
    fun resizeShrinksOversizedPopupToBounds() {
        val result =
            constrainPopupGeometry(
                anchorRect = Geometry(0, 0, 10, 10),
                anchor = 8,
                gravity = 8,
                width = 1200,
                height = 900,
                offsetX = 0,
                offsetY = 0,
                constraintAdjustment = XdgPositioner.RESIZE_X or XdgPositioner.RESIZE_Y,
                boundsWidth = 1000,
                boundsHeight = 700,
            )
        assertEquals(Geometry(10, 10, 990, 690), result)
    }

    @Test
    fun nestedParentOffsetFlipsRelativeToToplevelBounds() {
        val result =
            constrainPopupGeometry(
                anchorRect = Geometry(0, 10, 180, 24),
                anchor = 4,
                gravity = 4,
                width = 250,
                height = 80,
                offsetX = 0,
                offsetY = 0,
                constraintAdjustment = XdgPositioner.FLIP_X,
                boundsWidth = 1000,
                boundsHeight = 700,
                parentX = 800,
                parentY = 50,
            )
        assertEquals(Geometry(-250, -18, 250, 80), result)
    }
}
