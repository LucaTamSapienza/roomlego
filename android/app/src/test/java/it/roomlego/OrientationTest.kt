package it.roomlego

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrientationTest {
    @Test
    fun lensHeightChangesTiltAdviceForTheSameFrame() {
        val pose = Pose(0.0, -8.0, 0.0)
        val field = CaptureField(54.0, 4.0 / 3)
        assertEquals("Mantieni l’inclinazione.", framingHint(pose, field, 1.45, 0.8))
        assertEquals("Punta più in basso.", framingHint(pose, field, 1.45, 2.2))
        assertEquals(framingHint(pose, field, 1.45, 1.45), framingHint(pose, field))
    }

    @Test
    fun smallRoomsNeedMoreTiltThanLectureHalls() {
        val pose = Pose(0.0, -8.0, 0.0)
        val field = CaptureField(54.0, 4.0 / 3)
        val room = floorTarget(Dimensions(4.0, 3.5))
        val hall = floorTarget(Dimensions(9.0, 8.0))
        assertEquals(1.25, room, 1e-6)
        assertEquals(1.8, hall, 1e-6)
        assertEquals("Punta più in basso.", framingHint(pose, field, room))
        assertEquals("Mantieni l’inclinazione.", framingHint(pose, field, hall))
        assertEquals("Mantieni l’inclinazione.", framingHint(pose.copy(pitch = -18.0), field, room))
        assertEquals("Punta più in alto.", framingHint(pose.copy(pitch = -21.0), field, room))
    }

    @Test
    fun androidMatrixPointsUpWithPositivePitchAndDownWithNegativePitch() {
        val up = Pose.fromMatrix(floatArrayOf(1f, 0f, 0f, 0f, 0.5f, -0.8660254f, 0f, 0.8660254f, -0.5f))!!
        val down = Pose.fromMatrix(floatArrayOf(1f, 0f, 0f, 0f, -0.5f, -0.8660254f, 0f, 0.8660254f, 0.5f))!!
        assertEquals(30.0, up.pitch, 0.001)
        assertEquals(-30.0, down.pitch, 0.001)
        assertEquals("Punta più in basso.", framingHint(up, null))
        assertEquals("Punta più in alto.", framingHint(down, null))
    }

    @Test
    fun eitherSidewaysTiltCallsForStraighteningFirst() {
        val right = Pose.fromMatrix(floatArrayOf(0.8660254f, 0.5f, 0f, 0f, 0f, -1f, -0.5f, 0.8660254f, 0f))!!
        val left = Pose.fromMatrix(floatArrayOf(0.8660254f, -0.5f, 0f, 0f, 0f, -1f, 0.5f, 0.8660254f, 0f))!!
        assertEquals(-30.0, right.roll, 0.001)
        assertEquals(30.0, left.roll, 0.001)
        assertEquals("Raddrizza il telefono.", framingHint(right, null))
        assertEquals("Raddrizza il telefono.", framingHint(left, null))
    }

    @Test
    fun floorLimitUsesPortraitCropAndLensHeight() {
        val level = Pose(0.0, 0.0, 0.0)
        val fourThree = CaptureField(60.0, 4.0 / 3)
        val sixteenNine = CaptureField(60.0, 16.0 / 9)
        assertEquals(1.884, fourThree.floorDistance(level)!!, 0.001)
        assertEquals(1.413, sixteenNine.floorDistance(level)!!, 0.001)
        assertEquals("Punta più in basso.", framingHint(level, fourThree))
        assertEquals("Mantieni l’inclinazione.", framingHint(level, sixteenNine))
        assertEquals("Mantieni l’inclinazione.", framingHint(level.copy(pitch = -10.0), fourThree))
    }

    @Test
    fun portraitGuidanceKeepsTheHorizonInsideTheFrame() {
        val pose = Pose(0.0, -5.0, 0.0)
        val field = CaptureField(54.0, 4.0 / 3)
        assertEquals("Punta più in basso.", framingHint(pose, field))
        assertEquals("Mantieni l’inclinazione.", framingHint(pose.copy(pitch = -15.0), field))
        assertEquals("Mantieni l’inclinazione.",
            framingHint(pose.copy(pitch = -18.0), CaptureField(42.0, 4.0 / 3)))
    }

    @Test
    fun bottomRayIntersectsFloorOnlyBelowHorizon() {
        val field = CaptureField(90.0, 1.0)
        val level = Pose(0.0, 0.0, 0.0)
        assertEquals(1.45, field.floorDistance(level)!!, 0.001)
        assertEquals(0.0, field.floorDistance(level.copy(pitch = -45.0))!!, 0.001)
        assertEquals(1.45 * kotlin.math.sqrt(7.0), field.floorDistance(level.copy(roll = 60.0))!!, 0.001)
        assertNull(field.floorDistance(level.copy(pitch = 45.0)))
        assertNull(field.floorDistance(level.copy(pitch = 50.0)))
        assertNull(field.floorDistance(level.copy(roll = 90.0)))
        assertNull(CaptureField(180.0, 1.0).floorDistance(level))
        assertNull(CaptureField(60.0, 0.0).floorDistance(level))
    }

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
    fun undefinedVerticalHeading() {
        assertNull(Pose.fromMatrix(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)))
    }
}
