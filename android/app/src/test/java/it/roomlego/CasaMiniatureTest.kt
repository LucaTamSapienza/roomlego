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
    fun aCenteredCachedBitmapStaysAlignedWithHitTestingWhileThePanelMoves() {
        val rooms = listOf(room("A", -1.0, 3.0, 90), room("B", 2.0, -4.0, 0))
        for (overhead in listOf(true, false)) {
            val source = CasaProjection(rooms, overhead, 1080.0, 1280.0)
            for (height in listOf(220.0, 900.0, 1470.0)) {
                val target = CasaProjection(rooms, overhead, 920.0, height)
                val zoom = target.scale / source.scale
                for (room in rooms) {
                    val floor = room.placement.world(Point(1.0, 0.8))
                    val original = source.project(floor)
                    val scaled = Point(460 + (original.x - 540) * zoom, height / 2 + (original.y - 640) * zoom)
                    assertEquals(target.project(floor).x, scaled.x, 1e-6)
                    assertEquals(target.project(floor).y, scaled.y, 1e-6)
                    assertEquals(room.plan.roomId, target.hit(rooms, scaled))
                }
            }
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
