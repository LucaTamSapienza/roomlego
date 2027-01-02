package it.roomlego

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CasaMiniatureTest {
    private fun room(id: String, x: Double, y: Double, angle: Int) = Room3D(
        Placement(id, x, y, angle),
        Floorplan(id, id, "edificio", id, "autore", Geometry(5.0, 2.0), emptyList())
    )

    @Test
    fun fitsRotatedRoomsAndPicksTheWholeFloorInBothViews() {
        val rooms = listOf(
            room("A", -9.0, -6.0, 0), room("B", 2.0, -6.0, 90),
            room("C", 2.0, 5.0, 180), room("D", -9.0, 5.0, 270)
        )
        for (overhead in listOf(false, true)) for (width in listOf(160.0, 540.0)) {
            val camera = CasaProjection(rooms, overhead, width, 310.0)
            for (room in rooms) {
                for (u in listOf(.01, 2.5, 4.99)) for (v in listOf(.01, 1.0, 1.99)) {
                    val point = room.placement.world(Point(u, v))
                    assertEquals(room.plan.roomId, camera.hit(rooms, camera.project(point)))
                    for (height in listOf(-.16, camera.wallHeight(room))) {
                        val projected = camera.project(point, height)
                        assertTrue(projected.x in 0.0..width && projected.y in 0.0..310.0)
                    }
                }
            }
            assertNull(camera.hit(rooms, Point(0.0, 0.0)))
            assertNull(camera.hit(rooms, camera.project(Point(-4.0, 0.0))))
        }
    }

    @Test
    fun tallBackWallIsSelectableAboveTheProjectedFloor() {
        val rooms = listOf(room("A", 10.0, 3.0, 0))
        val camera = CasaProjection(rooms, false, 300.0, 300.0)
        val wall = camera.project(Point(12.0, 3.0), 1.5)
        assertEquals("A", camera.hit(rooms, wall))
    }
}
