package it.roomlego

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class FloorMeasurementTest {
    private val a = FloorPoint(0.0, -1.3, 0.0)
    private val b = a.copy(x = 7.0)
    private val c = b.copy(z = 3.5)
    private val d = a.copy(z = 3.5)
    private val corners = listOf(a, b, c, d)

    @Test fun rotatedRoomHasMetricScaleAndFirstWallIsWidth() {
        val rotated = corners.map { p ->
            p.copy(x = 12 + cos(1.3)*p.x - sin(1.3)*p.z, z = -4 + sin(1.3)*p.x + cos(1.3)*p.z)
        }
        val room = floorDimensions(rotated)!!
        assertEquals(7.0, room.width, 1e-8)
        assertEquals(3.5, room.depth, 1e-8)
        assertEquals(Dimensions(3.5, 7.0), floorDimensions(listOf(b,c,d,a)))
    }

    @Test fun oppositeWallsAreAveraged() {
        val room = floorDimensions(listOf(a,b,c.copy(x = 7.08, y = -1.23),d))!!
        assertEquals(7.04, room.width, .001)
        assertEquals(3.5, room.depth, .001)
    }

    @Test fun refusesUnstableCornersAndNonRectangles() {
        assertNull(floorDimensions(listOf(a,b,c)))
        assertNull(floorDimensions(listOf(a,b,c,c)))
        assertNull(floorDimensions(listOf(a,c,b,d)))
        assertNull(floorDimensions(listOf(a,b,c.copy(y = -0.5),d)))
        assertNull(floorDimensions(listOf(a,b,c.copy(x = 5.0),d)))
        assertNull(floorDimensions(listOf(a,b,c.copy(x = 8.5),d.copy(x = 1.5))))
        assertNull(floorDimensions(listOf(a,b,c.copy(z = Double.NaN),d)))
    }
}
