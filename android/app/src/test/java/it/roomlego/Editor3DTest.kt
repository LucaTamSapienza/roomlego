package it.roomlego

import kotlin.math.PI
import org.junit.Assert.*
import org.junit.Test

class Editor3DTest {
    private val shape = Geometry(6.0, 4.0)
    private val draft = Floorplan("request", "room", "building", "Studio", "author", shape, emptyList())
    private fun scene(plan: Floorplan) = buildScene3D(listOf(Room3D(Placement(plan.roomId), plan)))

    @Test fun profilesSurviveDraftAndPublicationAndClearWhenConvertingToWindow() {
        val passage = draft.insertOpening("W1", OpeningKind.PASSAGE, 1.0)!!
        val arch = draft.replace(passage).insertOpening("W1", OpeningKind.ARCH, 1.3)!!
        val next = draft.replace(passage).replace(arch)
        assertTrue(next.invalidTargets().isEmpty())
        assertEquals(2.2, arch.offsetM, 1e-8)
        val wire = json.toJson(next)
        val published = json.fromJson(wire, Floorplan::class.java).forPublication()
        assertEquals(listOf("passage", "arch"), published.openings.map { it.profile })
        assertTrue(published.openings.all { it.type == "door" && it.confirmed })
        assertNull(arch.asKind(OpeningKind.WINDOW).profile)
        assertNull(passage.asKind(OpeningKind.DOOR).profile)
        assertEquals(OpeningKind.DOOR, json.fromJson(
            """{"id":"D","wall_id":"W3","type":"door","width_m":1,"offset_m":2}""",
            Opening::class.java
        ).kind)
    }

    @Test fun smallGapAtTouchTakesPriorityOverEmptyOtherEndOfWall() {
        val plan = draft.replace(Opening("window", "W1", 1.4, 1.1, "window"))
        val passage = plan.insertOpening("W1", OpeningKind.PASSAGE, .42)!!
        assertEquals(.8, passage.widthM, .001)
        assertTrue(passage.offsetM < .5)
        assertTrue(plan.replace(passage).invalidTargets().isEmpty())
    }

    @Test fun openThresholdHasNoDoorFrameAndArchRisesTowardCenter() {
        for (kind in listOf(OpeningKind.PASSAGE, OpeningKind.ARCH)) {
            val opening = draft.insertOpening("W1", kind)!!
            val scene = scene(draft.replace(opening))
            val target = PlanElement.Aperture(opening.id)
            val cut = scene.volumes.filter { it.target == target }
            assertTrue(cut.none { it.color == DOOR_3D || it.bottom < 1.45 && it.top > .02 })
            val top = cut.filter { it.layer == Layer3D.WALL }.sortedBy { it.base.left }
            assertTrue(top.isNotEmpty())
            if (kind == OpeningKind.ARCH) {
                assertTrue(top[top.size / 2].bottom > top.first().bottom + .25)
                assertEquals(top.last().bottom, top.first().bottom, 1e-8)
            } else assertEquals(1, top.size)
            val view = View3D(camera = Orbit3D(yaw = 0.0))
            val marker = scene.anchor(view, 680f, 900f, target)!!
            assertEquals(target, scene.pick(view, 680f, 900f, marker.x.toFloat(), marker.y.toFloat(), 0f))
        }
    }

    @Test fun wallTouchRespectsOffsetInOrbitAndTopIncludingReversedWalls() {
        val scene = scene(draft)
        for ((i, wall) in directions.keys.withIndex()) {
            val p = shape.onWall(wall, 1.35)
            for (elevation in listOf(0.7, PI / 2)) {
                val view = View3D(camera = Orbit3D(i * PI / 2 + .3, elevation))
                val m = scene.projection(view, 1f)
                val u = p.x - scene.center.x
                val v = p.y - scene.center.y
                val x = (1 + u * m[0] + v * m[4] + m[12]) * 400
                val y = (1 - u * m[1] - v * m[5] - (1.3 - scene.middle) * m[9] - m[13]) * 400
                val offset = scene.wallOffset(view, 800f, 800f, x.toFloat(), y.toFloat(), shape, wall)
                assertEquals(wall, 1.35, offset!!, 0.001)
            }
        }
    }

    @Test fun sameTypeOverlapIsVisibleAndDoesNotDeleteEitherObject() {
        val chair = shape.defaultFurniture("chair-1", "chair", "W1")
        val plan = draft.copy(furniture = listOf(chair, chair.copy(id = "chair-2")))
        val target = PlanElement.Item(chair.id)
        assertEquals("chair-2", plan.overlap3D(target)?.id)
        val moved = plan.move(target, Point(0.0, 1.6))!!
        assertEquals(2, moved.furniture.size)
        assertNull(moved.overlap3D(target))
    }

    @Test fun moveRequiresValidTargetAndCanChangeWallWithSameProfile() {
        val opening = draft.insertOpening("W4", OpeningKind.ARCH)!!
        val plan = draft.replace(opening)
        val scene = scene(plan)
        val board = Touch3D()
        var updated: Floorplan? = null
        val edit = Edit3D(plan, PlanElement.Aperture(opening.id), true, false, false, true, null,
            {}, { next, _ -> updated = next }, {}, {}, {}, {}, {}, {})
        val view = scene.preset(View3D(ViewMode3D.TOP), 1f)
        board.moving = true
        board.tap(edit, scene, view, 800f, 800f, 400f, 400f, 0f)
        assertNull(updated)
        assertTrue(board.moving)
        val wall = scene.anchor(view, 800f, 800f, PlanElement.Wall("W1"))!!
        board.tap(edit, scene, view, 800f, 800f, wall.x.toFloat(), wall.y.toFloat(), 0f)
        assertFalse(board.moving)
        val next = updated!!.openings.single()
        assertEquals("W1", next.wallId)
        assertEquals(OpeningKind.ARCH, next.kind)
        assertEquals(opening.id, next.id)
    }
}
