package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class AcquisitionGuideTest {
    @Test fun doorGuidanceAcceptsLevelAndSlightDownwardTilt() {
        for (pitch in listOf(0.0, -10.0)) {
            assertTrue(pitch.toInt() in openingTarget)
            assertNull(openingGuidance(pitch))
        }
        assertTrue(openingHint(-30.0).contains("più in alto"))
        assertTrue(openingHint(15.0).contains("più in basso"))
    }

    @Test fun tapUsesOriginalProjectionAndExpiresAcrossCornersOrDelays() {
        val matrix = floatArrayOf(2f,0f,0f,0f, 0f,0f,-2f,0f, 0f,-1f,0f,0f, 0f,1f,0f,1f)
        val frame = FloorProjection(matrix, 0.0, 2, 1000)
        matrix[12] = 4f
        val tap = Aim(.25f, .75f)
        assertEquals(FloorPoint(-1.0, 0.0, 1.0), frame.point(tap, 2, 1100))
        assertNull(frame.point(tap, 3, 1100))
        assertNull(frame.point(tap, 2, 1501))
    }
}
