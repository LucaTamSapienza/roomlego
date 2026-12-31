package it.roomlego

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class Viewer3DTest {
    private val geometry = Geometry(5.0, 3.0)
    private fun room(id: String, origin: Double, rotation: Int) = Room3D(
        Placement(id, origin, -7.0, rotation),
        Floorplan(id, id, "home", id, "author", geometry,
            listOf(Opening("door", "W2", 1.5, 0.9), Opening("window", "W1", 2.5, 1.4, "window")),
            furniture = listOf(geometry.defaultFurniture("desk", "desk", "W2")))
    )

    private val scene = buildScene3D(listOf(room("A", 0.0, 0), room("B", 25.0, 90)))

    @Test
    fun cutsKeepDoorAndWindowMarkersWhenFurnitureIsHidden() {
        for (mode in listOf(ViewMode3D.TOP, ViewMode3D.OPENINGS)) {
            val view = scene.preset(View3D(mode, furniture = false), 0.6f)
            val shown = scene.volumes.filter { view.shows(it.layer, it.outward) }
            assertTrue(shown.none { it.layer == Layer3D.WALL || it.layer == Layer3D.FURNITURE })
            for (index in 0..1) {
                val bases = shown.filter { it.room == index && it.layer == Layer3D.BASE }
                assertTrue(bases.any { it.color == DOOR_3D })
                assertTrue(bases.any { it.color == WINDOW_3D })
            }
        }
    }

    @Test
    fun defaultsFitVisibleGeometryIncludingIsolatedRotatedRooms() {
        for (aspect in listOf(0.5f, 1f, 2f)) for (mode in ViewMode3D.entries) {
            for (room in listOf(null, 0, 1)) {
                val view = scene.preset(View3D(mode, room), aspect)
                val matrix = scene.projection(view, aspect)
                for (block in scene.volumes) {
                    if (room != null && block.room != room) continue
                    if (!view.shows(block.layer, block.outward)) continue
                    for (x in listOf(block.base.left, block.base.right))
                        for (y in listOf(block.base.top, block.base.bottom))
                            for (z in listOf(block.bottom, block.top)) {
                                for (axis in 0..2) {
                                    val coordinate = (x - scene.center.x) * matrix[axis] +
                                        (y - scene.center.y) * matrix[axis + 4] +
                                        (z - scene.middle) * matrix[axis + 8] + matrix[axis + 12]
                                    assertTrue(abs(coordinate) <= 0.99)
                                }
                            }
                }
            }
        }
    }

    @Test
    fun topViewZoomKeepsPlanOrientationAndDragRestoresOrbit() {
        val top = scene.preset(View3D(ViewMode3D.TOP, room = 1), 0.5f)
        val zoom = top.move(1f, 1f, 2f)
        assertEquals(ViewMode3D.TOP, zoom.mode)
        assertEquals(2.0, zoom.camera.zoom, 0.0)
        val dragged = zoom.move(30f, -30f, 1f)
        assertEquals(ViewMode3D.PERSPECTIVE, dragged.mode)
        assertEquals(top.room, dragged.room)
        assertTrue(dragged.camera.elevation < top.camera.elevation)
    }
}
