package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class MeasureProjectionTest {
    // Orthographic test camera looking down, from y=2 at the near plane.
    private val inverse = floatArrayOf(2f,0f,0f,0f, 0f,0f,-2f,0f, 0f,-1f,0f,0f, 0f,1f,0f,1f)

    @Test fun tapUsesDisplayCoordinatesAndKnownFloor() {
        assertEquals(FloorPoint(0.0,0.0,0.0), floorPointAt(inverse, centreAim, 0.0))
        assertEquals(FloorPoint(-1.0,0.0,1.0),floorPointAt(inverse,Aim(.25f,.75f),0.0))
        assertNull(floorPointAt(inverse,Aim(-1f,.2f),0.0))
        assertNull(floorPointAt(inverse,centreAim,3.0))
        assertNull(floorPointAt(inverse.copyOf().apply { this[9] = 0f },centreAim,0.0))
        assertNull(floorPointAt(inverse.copyOf().apply { this[8] = 20f },centreAim,0.0))
    }

    @Test fun visibleSegmentStopsAtScreenEdge() {
        val first = ClipPoint(-2.0,0.0,1.0)
        val second = ClipPoint(2.0,0.0,1.0)
        assertEquals(Aim(0f,.5f) to Aim(1f,.5f),first.segment(second))
        assertNull(first.onScreen())
        assertNull(first.segment(first))
        assertNull(ClipPoint(0.0,0.0,-1.0).onScreen())
    }

    @Test fun fourPointsCloseAndCursorOnlyPreviewsNextSegment() {
        val m = floatArrayOf(1f,0f,0f,0f, 0f,0f,1f,0f, 0f,1f,0f,0f, 0f,0f,0f,1f)
        val a = FloorPoint(-.5,0.0,-.5)
        val points = listOf(a,a.copy(x=.5),a.copy(x=.5,z=.5),a.copy(z=.5))
        val live = rulerDrawing(points.take(2),points[2],m)
        assertEquals(2, live.lines.size)
        assertTrue(live.lines.last().preview)
        assertEquals(1.0, live.liveLength!!, .0001)
        val closed = rulerDrawing(points,null,m)
        assertEquals(4, closed.lines.size)
        assertFalse(closed.lines.any { it.preview })
        assertEquals(closed.lines.first().start, closed.lines.last().end)
    }

    @Test fun allowSmallMisalignmentWithoutAcceptingBowTies() {
        val a = FloorPoint(0.0,0.0,0.0)
        val b = a.copy(x = 5.0)
        val c = b.copy(z = 2.0)
        val d = a.copy(z = 2.33)
        assertNull(floorDimensions(listOf(a,b,c,d)))
        assertNotNull(approximateRoom(listOf(a,b,c,d)))
        assertNull(approximateRoom(listOf(a,c,b,d)))
        assertNull(approximateRoom(listOf(a,b,c,d.copy(z=5.0))))
    }
}
