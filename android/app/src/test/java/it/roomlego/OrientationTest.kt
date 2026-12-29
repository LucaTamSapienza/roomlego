package it.roomlego

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrientationTest {
    @Test
    fun uprightCameraPointsForwardAndTurnsClockwise() {
        val north = Pose.fromMatrix(floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f))!!
        val east = Pose.fromMatrix(floatArrayOf(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f))!!
        assertEquals(0.0, north.pitch, 0.001)
        assertEquals(0.0, north.roll, 0.001)
        assertEquals(90.0, east.relativeTo(north), 0.001)
    }

    @Test
    fun firstShotDefinesZeroAndWrapsBothWays() {
        val first = Pose(350.0, 0.0, 0.0)
        assertEquals(0.0, first.relativeTo(first), 0.001)
        assertEquals(45.0, first.copy(heading = 35.0).relativeTo(first), 0.001)
        assertEquals(359.0, first.copy(heading = 349.0).relativeTo(first), 0.001)
        assertEquals(1.0, correction(0, 359.0), 0.001)
        assertEquals(-1.0, correction(0, 1.0), 0.001)
    }

    @Test
    fun closureUsesFirstDirectionAcrossNorth() {
        val first = Pose(358.0, 0.0, 0.0)
        assertEquals(0.0, closureError(first, first), 0.0)
        assertEquals(4.0, closureError(first, first.copy(heading = 2.0)), 0.0)
        assertEquals(4.0, closureError(first, first.copy(heading = 354.0)), 0.0)
        assertEquals(45.0, closureError(first, first.copy(heading = 313.0)), 0.0)
        assertEquals("Scarto di chiusura stimato 5,0°", closureSummary(5.0))
        assertEquals("Scarto di chiusura stimato 5,1° · oltre 5°", closureSummary(5.1))
    }

    @Test
    fun eightTargetsCoverOneTurn() {
        assertEquals(listOf(0, 45, 90, 135, 180, 225, 270, 315), (0 until FRAME_COUNT).map(::targetAngle))
    }

    @Test
    fun rollingAroundOpticalAxisKeepsHeading() {
        val rolled = Pose.fromMatrix(floatArrayOf(0f, -1f, 0f, 0f, 0f, -1f, 1f, 0f, 0f))!!
        assertEquals(0.0, rolled.heading, 0.001)
        assertEquals(90.0, rolled.roll, 0.001)
    }

    @Test
    fun tiltedCameraAndUndefinedVerticalHeading() {
        val tilted = Pose.fromMatrix(floatArrayOf(1f, 0f, 0f, 0f, 0.5f, -0.8660254f, 0f, 0.8660254f, -0.5f))!!
        assertEquals(30.0, tilted.pitch, 0.001)
        assertNull(Pose.fromMatrix(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)))
    }
}
