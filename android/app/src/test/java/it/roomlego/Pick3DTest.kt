package it.roomlego

import kotlin.math.PI
import org.junit.Assert.*
import org.junit.Test

class Pick3DTest {
    private val shape = Geometry(4.0, 3.0)
    private val view = View3D(camera = Orbit3D(yaw = 0.0))
    private val top = View3D(ViewMode3D.TOP, camera = Orbit3D(yaw = 0.0, elevation = PI / 2))
    private val width = 900f
    private val height = 600f

    private fun scene(items: List<Furniture> = emptyList()): Scene3D {
        val plan = Floorplan("A", "A", "home", "A", "author", shape, listOf(
            Opening("door", "W1", 1.0, 0.9),
            Opening("window", "W1", 3.0, 1.0, "window"),
            Opening("cut", "W3", 1.0, 0.9)
        ), confirmed = true, furniture = items)
        return buildScene3D(listOf(Room3D(Placement("A"), plan)))
    }

    private fun Scene3D.pixel(camera: View3D, x: Double, y: Double, z: Double): Point {
        val m = projection(camera, width / height)
        val dx = x - center.x
        val dy = y - center.y
        val dz = z - middle
        return Point(
            (1 + m[0] * dx + m[4] * dy + m[12]) * width / 2,
            (1 - m[1] * dx - m[5] * dy - m[9] * dz - m[13]) * height / 2
        )
    }

    private fun Scene3D.touch(camera: View3D, point: Point, tolerance: Float = 0f) =
        pick(camera, width, height, point.x.toFloat(), point.y.toFloat(), tolerance)

    @Test
    fun floorRoundTripsWithOrbitZoomAndTopView() {
        val scene = scene()
        for (camera in listOf(view, top, View3D(camera = Orbit3D(2.4, 0.48, 1.4)))) {
            val p = scene.pixel(camera, 1.8, 1.4, 0.0)
            val floor = scene.floorAt(camera, width, height, p.x.toFloat(), p.y.toFloat())!!
            assertEquals(1.8, floor.x, 1e-5)
            assertEquals(1.4, floor.y, 1e-5)
        }
        assertNull(scene.floorAt(top, width, height, 0f, 0f))
        assertNull(scene.floorAt(top, 0f, height, 0f, 0f))
    }

    @Test
    fun wallFacesBasesAndOpeningsIncludeTheEmptyDoorway() {
        val scene = scene()
        fun at(x: Double, y: Double, z: Double) = scene.touch(view, scene.pixel(view, x, y, z))
        assertEquals(PlanElement.Wall("W1"), at(2.0, 0.1, 1.5))
        assertEquals(PlanElement.Wall("W3"), at(2.0, 2.95, 0.16))
        assertEquals(PlanElement.Aperture("door"), at(1.0, 0.05, 1.0))
        assertEquals(PlanElement.Aperture("window"), at(3.2, 0.05, 1.4))
        assertEquals(PlanElement.Aperture("cut"), at(3.0, 2.95, 0.02))
        assertNull(at(2.0, 2.95, 1.5))
        for (target in listOf(PlanElement.Wall("W1"), PlanElement.Wall("W3"),
            PlanElement.Aperture("door"), PlanElement.Aperture("cut"))) {
            assertEquals(target, scene.touch(view, scene.anchor(view, width, height, target)!!))
        }
    }

    @Test
    fun pixelToleranceFavorsOpeningOverAdjacentWall() {
        val scene = scene()
        val edge = scene.pixel(top, 1.45, 0.05, 0.0) + Point(4.0, 0.0)
        assertEquals(PlanElement.Wall("W1"), scene.touch(top, edge, 2f))
        assertEquals(PlanElement.Aperture("door"), scene.touch(top, edge, 6f))
    }

    @Test
    fun actualFurniturePartsAndVisibilityFollowTheView() {
        val chair = Furniture("chair", "chair", "W1", 2.0, 1.5, 0.6, 0.6, 1.0, 1.0)
        val panel = shape.defaultFurniture("panel", "blackboard", "W3")
        val scene = scene(listOf(chair, panel))
        val target = PlanElement.Item("chair")
        val seat = scene.pixel(view, 2.0, 1.5, 0.56)
        assertEquals(target, scene.touch(view, seat))
        assertEquals(target, scene.touch(view, scene.anchor(view, width, height, target)!!))
        assertNull(scene.touch(view, scene.pixel(view, 2.0, 1.8, 0.1)))
        val hidden = view.copy(furniture = false)
        assertNull(scene.anchor(hidden, width, height, target))
        assertNull(scene.touch(hidden, scene.pixel(hidden, 2.0, 1.5, 0.56)))
        assertNull(scene.anchor(view, width, height, PlanElement.Item("panel")))
        assertNotNull(scene.anchor(view.copy(camera = Orbit3D(PI)), width, height, PlanElement.Item("panel")))
    }

    @Test
    fun nearerObjectOccludesTheOtherRegardlessOfOrder() {
        val rear = PlanElement.Item("rear")
        val front = PlanElement.Item("front")
        val a = Volume3D(Bounds(1.0, 1.0, 2.0, 2.0), 0.0, 0.5, 0, target = rear)
        val b = a.copy(bottom = 0.5, top = 1.0, target = front)
        for (blocks in listOf(listOf(a, b), listOf(b, a))) {
            val scene = Scene3D(blocks)
            assertEquals(front, scene.touch(top, Point(450.0, 300.0)))
            assertNull(scene.anchor(top, width, height, rear))
        }
    }
}
