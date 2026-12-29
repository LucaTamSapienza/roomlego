package it.roomlego

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI

class Scene3DTest {
    private val shape = Geometry(4.0, 3.0)
    private fun room(id: String, openings: List<Opening> = emptyList()) =
        Floorplan(id, id, "home", id, "author", shape, openings, confirmed = true)

    private fun Scene3D.occupied(point: Point, height: Double) = volumes.any {
        point.x in it.base.left..it.base.right && point.y in it.base.top..it.base.bottom &&
            height in it.bottom..it.top
    }

    @Test
    fun connectedDoorsLeaveClearPassageAtEveryRotation() {
        val a = room("A", listOf(Opening("a", "W2", 1.5, 0.9, confirmed = true)))
        for (wall in listOf("W1", "W2", "W3", "W4")) {
            val b = room("B", listOf(Opening("b", wall, 1.2, 0.9, confirmed = true)))
            val layout = Layout("home", "Casa", emptyList()).first(a)
            val plans = listOf(a, b)
            val joined = layout.snap(layout.freeDoors(a).single(), layout.freeDoors(b).single(), plans)
            val scene = buildScene3D(rooms3D(joined.rooms, plans))
            for (x in listOf(3.95, 4.05)) {
                assertFalse(scene.occupied(Point(x, 1.5), 1.0))
                assertTrue(scene.occupied(Point(x, 1.5), 2.3))
                assertTrue(scene.occupied(Point(x, 1.0), 1.0))
                assertTrue(scene.occupied(Point(x, 2.0), 1.0))
            }
        }
    }

    @Test
    fun windowHasSillAndGlazingAtReversedWallOffset() {
        val plan = room("A", listOf(Opening("w", "W3", 1.0, 1.0, "window")))
        val scene = buildScene3D(listOf(Room3D(Placement("A"), plan)))
        assertTrue(scene.occupied(Point(3.2, 2.98), 0.8))
        assertFalse(scene.occupied(Point(3.2, 2.98), 1.4))
        assertTrue(scene.occupied(Point(3.2, 2.95), 1.4))
        assertTrue(scene.occupied(Point(3.2, 2.98), 2.2))
        assertTrue(scene.occupied(Point(1.0, 2.98), 1.4))
    }

    @Test
    fun furnitureMatchesFootprintAndHeightForAllWallAndRoomRotations() {
        for (type in furnitureNames.keys) for (wall in listOf("W1", "W2", "W3", "W4")) {
            val item = shape.placeFurniture("item", type, wall, 1.5, 1.2, 0.6, 1.3)
            for (rotation in listOf(0, 90, 180, 270)) {
                val p = Placement("A", -1.0, 5.0, rotation)
                val blocks = mutableListOf<Volume3D>()
                addFurniture3D(blocks, p, item)
                val bounds = blocks.map { it.base }.reduce(Bounds::union)
                val expected = item.footprint(p)
                assertEquals(expected.left, bounds.left, 1e-9)
                assertEquals(expected.right, bounds.right, 1e-9)
                assertEquals(expected.top, bounds.top, 1e-9)
                assertEquals(expected.bottom, bounds.bottom, 1e-9)
                assertEquals(0.0, blocks.minOf { it.bottom }, 1e-9)
                assertEquals(item.hM, blocks.maxOf { it.top }, 1e-9)
            }
        }
    }

    @Test
    fun orbitCutsOnlyNearWallsAndProjectsHeightAndDepth() {
        val camera = Orbit3D(yaw = 0.0, elevation = PI / 4)
        assertFalse(camera.visible(Point(0.0, 1.0)))
        assertTrue(camera.visible(Point(0.0, -1.0)))
        assertTrue(camera.visible(Point(1.0, 0.0)))
        val rotated = camera.copy(yaw = PI / 2)
        assertFalse(rotated.visible(Point(-1.0, 0.0)))
        val scene = buildScene3D(listOf(Room3D(Placement("A"), room("A"))))
        val matrix = scene.projection(camera, 0.6f)
        assertTrue(matrix[9] > 0 && matrix[10] < 0)
        assertTrue(matrix[5] < 0 && matrix[6] < 0)
        assertEquals(matrix[0] * 2, scene.projection(camera.copy(zoom = 2.0), 0.6f)[0], 1e-6f)
        assertEquals(5.0, camera.move(0f, 0f, 100f).zoom, 0.0)
        assertEquals(0.35, camera.move(0f, -1000f, 0.1f).elevation, 0.0)
    }

    @Test
    fun invalidRoomsAreSkippedAndShortWallsClipOpenings() {
        val invalid = room("B").copy(geometry = Geometry(Double.NaN, 1.0))
        val short = room("A", listOf(
            Opening("left", "W1", 0.1, 0.6),
            Opening("overlap", "W1", 0.3, 0.4),
            Opening("bad", "W2", 0.3, Double.NaN)
        )).copy(geometry = Geometry(0.8, 0.7, 1.0))
        val rooms = rooms3D(listOf(Placement("A"), Placement("B"), Placement("absent"),
            Placement("A", rotationDeg = 45)), listOf(invalid, short))
        assertEquals(1, rooms.size)
        val scene = buildScene3D(rooms)
        assertEquals(1.0, scene.top, 1e-9)
        assertFalse(scene.occupied(Point(0.15, 0.02), 0.6))
        assertTrue(scene.occupied(Point(0.15, 0.02), 0.95))
        assertTrue(scene.volumes.all { it.base.width > 0 && it.base.depth > 0 && it.bottom < it.top })
        assertTrue(scene.projection(Orbit3D(), 1f).all { it.isFinite() })
    }
}
