package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class EditorGeometryTest {
    private val shape = Geometry(4.0, 3.0)
    private val desk = shape.placeFurniture("A", "desk", "W1", 1.0, 1.0, 0.6, 0.75, 0.92)
    private val door = Opening("A", "W2", 1.5, 0.9)
    private val plan = Floorplan("request", "room", "building", "Studio", "author", shape,
        listOf(door), furniture = listOf(desk))

    @Test
    fun hitTestsUseFootprintsAndKeepDifferentElementKindsSeparate() {
        assertEquals(PlanElement.Item("A"), plan.hit(Point(1.0, 0.3), 0.15))
        assertEquals(PlanElement.Aperture("A"), plan.hit(Point(4.05, 1.8), 0.15))
        assertEquals(PlanElement.Wall("W1"), plan.hit(Point(1.0, -0.08), 0.15))
        assertEquals(PlanElement.Wall("W3"), plan.hit(Point(2.0, 3.05), 0.15))
        assertNull(plan.hit(Point(2.0, 1.5), 0.15))
        assertEquals(6, plan.targets().size)
        assertEquals("Porta · Destra", plan.label(PlanElement.Aperture("A")))
    }

    @Test
    fun onlySelectedObjectsMoveAndTheSelectedFootprintTakesPriority() {
        val target = PlanElement.Item("A")
        val overlap = plan.replace(desk.copy(id = "B"))
        val point = Point(1.0, 0.3)
        assertEquals(PlanElement.Item("B"), overlap.hit(point, 0.15))
        assertEquals(target, overlap.hit(point, 0.15, target))
        assertFalse(target.canDrag(null, true))
        assertFalse(target.canDrag(target, false))
        assertTrue(target.canDrag(target, true))
        val aperture = PlanElement.Aperture("A")
        assertFalse(aperture.canDrag(target, true))
        assertTrue(aperture.canDrag(aperture, true))
        val wall = PlanElement.Wall("W1")
        assertFalse(wall.canDrag(wall, true))
    }

    @Test
    fun newFurnitureStartsCenteredAndFieldsHideFloatingPointNoise() {
        for (type in furnitureNames.keys) for (wall in directions.keys) {
            val item = shape.defaultFurniture("F1", type, wall)
            assertEquals(type, item.type)
            assertEquals(shape.length(wall) / 2, item.offset(shape), 1e-9)
            assertEquals(0.0, item.confidence, 0.0)
            item.validate(shape)
        }
        assertEquals("1,3", field(1.3000000000000003))
        assertEquals("0,751", field(0.7506))
        assertEquals("2", field(2.0))
    }

    @Test
    fun furnitureDragRotatesToEachWallAndPreservesMeasurements() {
        val target = PlanElement.Item("A")
        for (wall in directions.keys) {
            val anchor = shape.onWall(wall, 1.25)
            val moved = plan.move(target, anchor - Point(1.0, 0.0))!!.item(target)
            assertEquals(wall, moved.wallId)
            assertEquals(1.25, moved.offset(shape), 1e-9)
            assertEquals(desk.confidence, moved.confidence, 0.0)
            assertEquals(desk.dM, moved.dM, 0.0)
            moved.validate(shape)
        }
        val bounded = plan.move(target, Point(-0.95, 0.0))!!.item(target)
        assertEquals(0.5, bounded.offset(shape), 1e-9)
        assertNull(plan.copy(furniture = listOf(desk.copy(wM = 3.5))).move(target, Point(3.0, 1.5)))
    }

    @Test
    fun openingMovesClockwiseAndAvoidsOverlap() {
        val target = PlanElement.Aperture("A")
        val moved = plan.move(target, Point(-3.0, 1.5))!!.opening(target)
        assertEquals("W3", moved.wallId)
        assertEquals(3.0, moved.offsetM, 1e-9)
        val blocked = plan.replace(Opening("B", "W3", 3.0, 1.0))
        val next = blocked.move(target, Point(-3.0, 1.5))!!
        assertEquals(2.05, next.opening(target).offsetM, 1e-9)
        assertTrue(next.invalidTargets().isEmpty())
        assertNull(blocked.replace(Opening("C", "W3", 1.25, 2.5)).move(target, Point(-3.0, 1.5)))
    }

    @Test
    fun newOpeningsUseNearestGapAndKeepUniqueIds() {
        val first = plan.insertOpening("W4", "door")!!
        assertEquals(1.5, first.offsetM, 0.0)
        assertEquals(0.9, first.widthM, 0.0)
        val second = plan.replace(first).insertOpening("W4", "door")!!
        assertNotEquals(first.id, second.id)
        assertEquals(0.9, kotlin.math.abs(first.offsetM - second.offsetM), 1e-9)
        assertNull(plan.replace(first).insertOpening("W4", "window"))
    }

    @Test
    fun resizePreservesAnchorsAndLeavesInvalidElementsAvailableForCorrection() {
        val side = shape.placeFurniture("B", "chair", "W3", 3.2, 1.0, 0.6, 0.7)
        val changed = plan.replace(side).resize(2.0, 1.6)
        assertEquals(3.2, changed.item(PlanElement.Item("B")).offset(changed.geometry), 1e-9)
        assertEquals(setOf(PlanElement.Item("B"), PlanElement.Aperture("A")), changed.invalidTargets())
        assertTrue(changed.targets().containsAll(changed.invalidTargets()))
        assertThrows(IllegalArgumentException::class.java) {
            changed.edited(2.0, 1.6, changed.openings)
        }
        val restored = changed.resize(4.0, 3.0)
        assertTrue(restored.invalidTargets().isEmpty())
        assertEquals(side.xM, restored.item(PlanElement.Item("B")).xM, 1e-9)
    }
}
