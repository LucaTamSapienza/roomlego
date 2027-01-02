package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class EditorGeometryTest {
    private val shape = Geometry(4.0, 3.0)
    private val desk = shape.placeFurniture("A", "desk", "W1", 1.0, 1.0, 0.6, 0.75, 0.92)
    private val door = Opening("A", "W2", 1.5, 0.9)
    private val plan = Floorplan("request", "room", "building", "Studio", "author", shape,
        listOf(door), furniture = listOf(desk))

    @Test fun openingsPreferADoorAndRetainTheChosenWindow() {
        val window = door.copy(id = "B", type = "window", wallId = "W3")
        val room = plan.copy(openings = listOf(window, door))
        assertEquals(PlanElement.Aperture("A"), room.firstOpening(null))
        val selected = PlanElement.Aperture("B")
        assertEquals(selected, room.firstOpening(selected))
        assertEquals(selected, plan.copy(openings = listOf(window)).firstOpening(null))
        assertNull(plan.copy(openings = emptyList()).firstOpening(selected))
    }

    @Test fun browseExistingDoorsAndWindowsWithoutConvertingOrDroppingProfiles() {
        val a = PlanElement.Aperture("A")
        val b = PlanElement.Aperture("B")
        val c = PlanElement.Aperture("C")
        val passage = door.copy(id = "B", wallId = "W1", profile = "passage")
        val window = door.copy(id = "C", wallId = "W4", type = "window")
        val room = plan.copy(confirmed = true, openings = listOf(door, window, passage))
        assertEquals(b, room.nextOpening(a, OpeningKind.DOOR))
        assertEquals(a, room.nextOpening(b, OpeningKind.DOOR))
        assertEquals(c, room.nextOpening(b, OpeningKind.WINDOW))
        assertEquals(a, room.nextOpening(c, OpeningKind.DOOR))
        assertNull(plan.nextOpening(a, OpeningKind.WINDOW))
        assertEquals(OpeningKind.PASSAGE, room.opening(b).kind)
        assertEquals(plan.furniture, room.furniture)
    }

    @Test fun onlyOpeningsHidesDeskWithoutRemovingItFromTheEditedRoom() {
        val shown = plan.visiblePlan(true)
        assertTrue(shown.furniture.isEmpty())
        assertNull(shown.hit(Point(1.0, .3), .15))
        val selected = shown.tap(Point(4.0, 1.5), .15, null)!!
        assertEquals(PlanElement.Aperture("A"), selected)
        val edited = plan.move(selected, Point(0.0, .25))!!
        assertEquals(1.75, edited.openings.single().offsetM, .001)
        assertEquals(plan.furniture, edited.visiblePlan(false).furniture)
    }

    @Test fun tiltWarningCatchesCroppedLintelsBeforeVideoStarts() {
        assertNotNull(openingGuidance(-32.0))
        assertNotNull(openingGuidance(12.0))
        assertNull(openingGuidance(-10.0))
        assertNull(openingGuidance(0.0))
    }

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
    fun tapsCycleOverlappingItemsWithoutBreakingDrag() {
        val p = Point(1.0, 0.3)
        val pile = plan.replace(desk.copy(id = "B")).replace(desk.copy(id = "C"))
        val a = PlanElement.Item("A")
        val b = PlanElement.Item("B")
        val c = PlanElement.Item("C")
        assertEquals(c, pile.tap(p, 0.15, null))
        assertEquals(b, pile.tap(p, 0.15, c))
        assertEquals(a, pile.tap(p, 0.15, b))
        assertEquals(c, pile.tap(p, 0.15, a))
        assertEquals(a, pile.hit(p, 0.15, a))
        assertEquals(PlanElement.Aperture("A"), pile.tap(Point(4.05, 1.8), 0.15, a))
    }

    @Test
    fun alignmentUpdatesOnlyTheChosenTypeAndPreservesReviewFlags() {
        val rotated = desk.copy(id = "B", wallId = "W2", xM = 3.7, yM = 1.0, needsReview = true)
        val other = desk.copy(id = "C", wallId = "W3", type = "chair", xM = 2.0, yM = 2.7)
        val scene = plan.replace(rotated).replace(other)
        val aligned = scene.alignLike(desk)!!
        assertEquals(rotated.copy(wallId = "W1", xM = 3.5), aligned.item(PlanElement.Item("B")))
        assertEquals(other, aligned.item(PlanElement.Item("C")))
        assertEquals(desk, aligned.item(PlanElement.Item("A")))
        assertNull(scene.replace(rotated.copy(dM = 3.5)).alignLike(desk))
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
    fun furnitureDragPreservesOrientationAndSnapsToWallsAndRows() {
        val target = PlanElement.Item("A")
        val interior = plan.move(target, Point(0.82, 1.15))!!.item(target)
        assertEquals(desk.copy(xM = 1.82, yM = 1.45), interior)
        val aligned = plan.replace(desk.copy(id = "B", xM = 3.0, yM = 1.48))
            .move(target, Point(0.82, 1.15))!!.item(target)
        assertEquals(1.48, aligned.yM, 1e-9)
        val bounded = plan.move(target, Point(-0.95, 2.34))!!.item(target)
        assertEquals(0.5, bounded.xM, 1e-9)
        assertEquals(2.7, bounded.yM, 1e-9)
        assertEquals("W1", bounded.wallId)
        assertNull(plan.replace(desk.copy(wM = 4.1)).move(target, Point(3.0, 1.5)))
    }

    @Test
    fun rotationKeepsInteriorCenterAndClampsOnlyAtEdges() {
        val center = desk.copy(xM = 2.0, yM = 1.5)
        var current = center
        for (wall in listOf("W2", "W3", "W4", "W1")) {
            current = current.turn(shape)!!
            assertEquals(center.copy(wallId = wall), current)
        }
        assertEquals(0.5, desk.turn(shape)!!.yM, 1e-9)
        assertNull(desk.copy(wM = 3.5).turn(shape))
    }

    @Test
    fun rowCopiesRespectOrientationOccupiedSpacesHiddenIdsAndUndo() {
        val original = desk.copy(wallId = "W2", xM = 1.5, yM = 1.5, wM = 0.8, needsReview = true)
        val before = plan.replace(original)
        val hidden = listOf(original.copy(id = "F1"))
        val selected = PlanElement.Item(original.id)
        val history = mutableListOf<EditStep>()
        history.record(EditStep(before, selected, hidden))
        val copy = before.duplicateAlongRow(original, hidden)!!
        assertEquals("F2", copy.id)
        assertEquals(2.4, copy.yM, 1e-9)
        assertEquals(original.xM, copy.xM, 1e-9)
        assertEquals(0.0, copy.confidence, 0.0)
        assertFalse(copy.needsReview)
        val after = before.replace(copy)
        val second = after.duplicateAlongRow(original, hidden)!!
        assertEquals(0.6, second.yM, 1e-9)
        assertNull(after.replace(second).duplicateAlongRow(original, hidden))
        val restored = history.removeAt(history.lastIndex)
        assertEquals(before, restored.plan)
        assertEquals(selected, restored.selected)
        assertEquals(hidden, restored.removed)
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
