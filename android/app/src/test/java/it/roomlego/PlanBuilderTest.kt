package it.roomlego

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class PlanBuilderTest {
    private fun room(id: String, geometry: Geometry, vararg doors: Opening) = Floorplan(
        "req-$id", id, "building", id, "user", geometry, doors.toList(), confirmed = true, version = 1
    )
    private val a = room("a", Geometry(4.0, 3.0),
        Opening("front", "W1", 1.0, 1.25, confirmed = true),
        Opening("pass", "W1", 3.2, 0.9, confirmed = true))
    private val b = room("b", Geometry(4.0, 2.0),
        Opening("near", "W4", 1.1, 0.9, confirmed = true),
        Opening("far", "W2", 1.0, 0.9, confirmed = true))
    private val c = room("c", Geometry(3.0, 2.0), Opening("c1", "W4", 1.0, 0.9, confirmed = true))
    private val plans = listOf(a, b, c)
    private val base = Layout("building", "Demo", listOf("user")).first(a)
    private val front = base.freeDoors(a).first()
    private val joined = base.snap(base.freeDoors(a).last(), base.freeDoors(b).first(), plans)

    @Test fun entranceIsIndependentOfWidthAndPreservedOnDisk() {
        val marked = joined.withEntrance(front)
        assertEquals(0, marked.freeDoors(a).size)
        assertEquals(front.ref, json.fromJson(json.toJson(marked), Layout::class.java).entrance)
        assertEquals(listOf(front), marked.withEntrance(null).freeDoors(a))
        assertThrows(IllegalArgumentException::class.java) { marked.withEntrance(base.freeDoors(a).last()) }
        assertThrows(IllegalArgumentException::class.java) { marked.withEntrance(base.freeDoors(c).single()) }
        assertNull(marked.detach("a", plans).entrance)
        assertNull(base.withEntrance(front).replaceFirst(c).entrance)
        assertEquals(setOf("a", "b"), marked.reachable())
    }

    @Test fun snapAlignsRotatedWallAndMovesAllDownstreamRoomsTogether() {
        val chain = joined.snap(joined.freeDoors(b).single(), joined.freeDoors(c).single(), plans)
        val fix = chain.alignments(plans).single { it.room == "b" }
        assertEquals(0.30, fix.shiftM, 1e-8)
        val shifted = json.fromJson(json.toJson(fix.layout), Layout::class.java)
        assertEquals(chain.rooms.first(), shifted.rooms.first())
        assertEquals(4.0, shifted.rooms[1].bounds(b.geometry).right, 1e-8)
        assertEquals(chain.rooms[2].originXM - 0.30, shifted.rooms[2].originXM, 1e-8)
        val result = shifted.projected(plans)
        val corrected = result[1].openings.first()
        assertEquals(0.8, corrected.offsetM, 1e-8)
        assertEquals(1.1, b.openings.first().offsetM, 1e-8)
        assertEquals(3.2, shifted.rooms[1].world(Door(result[1], corrected).center).x, 1e-8)
        assertEquals(chain.totalAreaM2, shifted.totalAreaM2, 0.0)
        val restored = shifted.alignments(plans).single { it.reset }.layout
        assertEquals(chain.connections, restored.connections)
        assertEquals(chain.rooms[1].originXM, restored.rooms[1].originXM, 1e-8)
        assertEquals(plans, restored.projected(plans))
    }

    @Test fun noSilentCorrectionsThroughWindowsOtherRoomsOrExcessiveGaps() {
        val window = Opening("win", "W4", 0.35, 0.4, type = "window", confirmed = true)
        val glazed = b.copy(openings = b.openings + window)
        assertTrue(joined.alignments(listOf(a, glazed)).isEmpty())
        val obstacle = Placement("c", -0.9, -3.0)
        assertTrue(joined.copy(rooms = joined.rooms + obstacle).alignments(plans).isEmpty())
        val off = a.copy(geometry = Geometry(5.2, 3.0))
        assertTrue(joined.alignments(listOf(off, b)).isEmpty())
        val cycle = joined.copy(connections = joined.connections + Link("b", "far", "a", "front"))
        assertTrue(cycle.alignments(plans).isEmpty())
    }

    @Test fun oneSelectableMarkerNamesBothDoorsBeforeAndAfterAlignment() {
        for (plan in listOf(joined, joined.alignments(plans).single().layout)) {
            val shown = plan.projected(plans)
            val marker = plan.joints(shown).single()
            assertEquals(plan.connections.single().anchor, marker.ref)
            assertEquals("a · pass ↔ b · near", marker.caption(plan.connections, shown))
            assertEquals(plan.connections.single(), plan.alignments(plans).single().link)
            assertFalse(marker in plan.freeDoors(a))
            assertFalse(marker in plan.freeDoors(b))
        }
    }

    @Test fun doorHitTestingUsesTheRenderedPanZoomAndRotationEvenAtTheJamb() {
        val view = PlanViewport(IntSize(500, 700), Bounds(0.0, -4.0, 4.3, 3.0), 80f, 2f, Offset(35f, 62f))
        val far = joined.freeDoors(b).single()
        val point = joined.rooms[1].world(far.center)
        val atJamb = view.project(point.x + 0.44, point.y)
        assertEquals(far, view.pickDoor(atJamb, 24f, joined.rooms, listOf(front, far)))
        assertNull(view.pickDoor(atJamb + Offset(0f, 45f), 24f, joined.rooms, listOf(front, far)))
        assertEquals(front, view.pickDoor(view.project(1.0, 0.0), 24f, joined.rooms, listOf(front, far)))
    }
}
