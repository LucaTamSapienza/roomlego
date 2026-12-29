package it.roomlego

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.nextUp

class FurnitureTest {
    private val shape = Geometry(4.0, 3.0)
    private val room = Floorplan("request", "studio", DEMO_BUILDING, "Studio", "luca", shape, emptyList())

    private fun item(wall: String) = shape.placeFurniture("F$wall", "desk", wall, 1.0, 1.2, 0.6, 0.75, 0.81)
    private fun checkPosition(actual: Furniture, x: Double, y: Double) {
        assertEquals(x, actual.xM, 1e-10)
        assertEquals(y, actual.yM, 1e-10)
    }

    @Test
    fun catalogAndInteriorDraftsRoundTripForEveryType() {
        val expected = """
            desk chair table sofa bed bookshelf cabinet
            student_desk lecture_seat bench lectern teacher_desk whiteboard blackboard projection_screen
            monitor computer stool office_chair armchair coffee_table nightstand wardrobe dresser tv
            fridge sink oven washing_machine radiator plant trash_bin floor_lamp printer locker
            bookcase_low piano counter coat_rack water_dispenser
        """.trim().split(Regex("\\s+")).toSet()
        assertEquals(expected, furnitureNames.keys)
        assertEquals(FurnitureGroup.CLASSROOM, furnitureCatalog.values.first().group)
        val items = expected.mapIndexed { index, type ->
            shape.defaultFurniture("F$index", type, "W3").copy(
                xM = 2.0137, yM = 1.5033, confidence = 0.75, needsReview = true
            )
        }
        val plan = room.copy(furniture = items)
        val decoded = json.fromJson(json.toJson(plan), Floorplan::class.java)
        assertEquals(plan, decoded)
        assertEquals(items, decoded.edited(4.0, 3.0, emptyList()).furniture)
        assertEquals(items, mergeFurnitureEdits(items, decoded.furniture, emptySet(), shape, shape))
        for (item in decoded.furniture) {
            item.validate(shape)
            val bounds = item.footprint(Placement(room.roomId, 5.0, -2.0, 90))
            assertEquals(5.0 - item.yM, (bounds.left + bounds.right) / 2, 1e-9)
            assertEquals(item.xM - 2.0, (bounds.top + bounds.bottom) / 2, 1e-9)
        }
    }

    @Test
    fun visionCentersFollowClockwiseWalls() {
        checkPosition(item("W1"), 1.0, 0.3)
        checkPosition(item("W2"), 3.7, 1.0)
        checkPosition(item("W3"), 3.0, 2.7)
        checkPosition(item("W4"), 0.3, 2.0)
        for (wall in listOf("W1", "W2", "W3", "W4")) {
            assertEquals(1.0, item(wall).offset(shape), 1e-10)
            item(wall).validate(shape)
        }
    }

    @Test
    fun sideWallFootprintsRotateWithTheRoom() {
        for (wall in listOf("W2", "W4")) {
            val furniture = item(wall)
            for (angle in listOf(0, 90, 180, 270)) {
                val p = Placement("studio", 7.0, -2.0, angle)
                val box = furniture.footprint(p)
                val center = p.world(Point(furniture.xM, furniture.yM))
                assertEquals(center.x, (box.left + box.right) / 2, 1e-10)
                assertEquals(center.y, (box.top + box.bottom) / 2, 1e-10)
                assertEquals(if (angle % 180 == 0) 0.6 else 1.2, box.width, 1e-10)
                assertEquals(if (angle % 180 == 0) 1.2 else 0.6, box.depth, 1e-10)
                val bounds = p.bounds(shape)
                assertTrue(box.left >= bounds.left - 1e-10 && box.right <= bounds.right + 1e-10)
                assertTrue(box.top >= bounds.top - 1e-10 && box.bottom <= bounds.bottom + 1e-10)
            }
        }
        val rotated = item("W2").footprint(Placement("studio", 3.0, 0.0, 90))
        assertEquals(1.4, rotated.left, 1e-10)
        assertEquals(3.4, rotated.top, 1e-10)
        assertEquals(4.0, rotated.bottom, 1e-10)
    }

    @Test
    fun changingDimensionsKeepsOffsetsAndReviewFlags() {
        val items = listOf("W1", "W2", "W3", "W4").map { item(it).copy(needsReview = true) }
        val plan = room.copy(furniture = items)
        val edited = plan.edited(5.0, 4.0, emptyList())
        checkPosition(edited.furniture[1], 4.7, 1.0)
        checkPosition(edited.furniture[2], 4.0, 3.7)
        checkPosition(edited.furniture[3], 0.3, 3.0)
        for (f in edited.furniture) {
            assertEquals(1.0, f.offset(edited.geometry), 1e-10)
            assertTrue(f.needsReview)
            assertEquals(0.81, f.confidence, 0.0)
        }
        assertEquals(items, plan.edited(4.0, 3.0, emptyList()).furniture)
        assertThrows(IllegalArgumentException::class.java) { plan.edited(4.0, 1.5, emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            plan.edited(4.0, 3.0, emptyList(), listOf(item("W4").copy(dM = -0.5)))
        }
    }

    @Test
    fun perimeterAllowsOneMillimeterPlusEpsilonButRejectsLargerOverhangs() {
        val tolerance = 0.001 + 1e-9
        val desk = item("W2").copy(wM = 1.0, dM = 0.5)
        fun atEdges(overhang: Double) = listOf(
            desk.copy(xM = 0.25 - overhang),
            desk.copy(xM = shape.widthM - 0.25 + overhang),
            desk.copy(yM = 0.5 - overhang),
            desk.copy(yM = shape.depthM - 0.5 + overhang)
        )
        for (furniture in atEdges(0.001)) furniture.validate(shape)
        val boundary = desk.copy(xM = 0.0, dM = 2 * tolerance)
        boundary.validate(shape)
        assertThrows(IllegalArgumentException::class.java) {
            boundary.copy(dM = boundary.dM.nextUp()).validate(shape)
        }
        for (furniture in atEdges(tolerance + 1e-8)) {
            assertThrows(IllegalArgumentException::class.java) { furniture.validate(shape) }
        }
    }

    @Test
    fun editorCanReplaceSuggestionsAndInsertWindowWithoutCreatingDoor() {
        val original = room.copy(furniture = listOf(item("W1")))
        val manual = shape.placeFurniture("F2", "chair", "W4", 2.0, 0.5, 0.4, 0.85)
        val window = Opening("WIN1", "W2", 1.0, 1.5, type = "window")
        val edited = original.edited(4.0, 3.0, listOf(window), listOf(manual))
        assertEquals(listOf(manual), edited.furniture)
        assertEquals(0.0, manual.confidence, 0.0)
        assertTrue(edited.openings.single().confirmed)
        assertTrue(Layout(DEMO_BUILDING, "Casa", listOf("luca")).freeDoors(edited).isEmpty())
    }

    @Test
    fun existingJsonAndLocalEditsRoundTripThroughConfirmation() {
        val oldJson = """{"id":"F1","type":"desk","wall_id":"W2","x_m":3.675,"y_m":1.5,
            "w_m":1.6,"d_m":0.65,"h_m":0.75,"confidence":0.9}"""
        val original = json.fromJson(oldJson, Furniture::class.java)
        assertFalse(original.needsReview)
        val proposal = room.copy(furniture = listOf(original.copy(needsReview = true)),
            syncStatus = "PENDING_SYNC")
        val edited = proposal.edited(4.5, 3.0, listOf(Opening("WIN1", "W1", 1.5, 1.0, "window")))
        val building = Detail(DEMO_BUILDING, "Casa", listOf("luca"), emptyList(), null)
        val local = building.withEdit(edited)
        val cached = json.fromJson(json.toJson(local), Detail::class.java)
        assertEquals(local, cached)
        val synced = building.withRoom(proposal.copy(syncStatus = "SYNCED")).merge(cached).rooms.single()
        assertEquals(edited.furniture, synced.furniture)
        assertTrue(synced.furniture.single().needsReview)
        MockWebServer().use { server ->
            val host = server.url("/").toString().trimEnd('/')
            val confirmed = synced.copy(confirmed = true, version = 1)
            server.enqueue(MockResponse().setBody(json.toJson(confirmed)))
            assertEquals(confirmed, Api(Servers(host, host)).confirm("demo-luca", synced))
            val payload = json.fromJson(server.takeRequest().body.readUtf8(), com.google.gson.JsonObject::class.java)
            val item = payload["room"].asJsonObject["furniture"].asJsonArray.single().asJsonObject
            assertEquals(setOf("id", "type", "wall_id", "x_m", "y_m", "w_m", "d_m", "h_m", "confidence",
                "needs_review"), item.keySet())
            assertEquals(4.175, item["x_m"].asDouble, 1e-10)
            assertEquals(1.5, item["y_m"].asDouble, 0.0)
            assertEquals(0.9, item["confidence"].asDouble, 0.0)
            assertTrue(item["needs_review"].asBoolean)
        }
    }

    @Test
    fun totalDimensionsOfTwoRoomsUseWorldBounds() {
        val a = Placement("a").bounds(shape)
        val b = Placement("b", 4.0).bounds(shape)
        assertEquals(Bounds(0.0, 0.0, 8.0, 3.0), a.union(b))
        val rotated = Placement("b", 7.0, -1.0, 90).bounds(shape)
        assertEquals(Bounds(0.0, -1.0, 7.0, 3.0), a.union(rotated))
    }
}
