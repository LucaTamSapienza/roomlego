package it.roomlego

import com.google.gson.JsonParser
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class FurnitureReviewTest {
    private val shape = Geometry(4.0, 3.0)
    private val desk = shape.defaultFurniture("F1", "desk", "W1").copy(needsReview = true, confidence = 0.8)
    private val room = Floorplan("request", "studio", DEMO_BUILDING, "Studio", "luca", shape,
        emptyList(), furniture = listOf(desk))
    private val evidence = FurnitureReview(0, listOf(0.1, 0.2, 0.8, 0.9), "bottom_cut", "table")
    private val building = Detail(DEMO_BUILDING, "Casa", listOf("luca"), emptyList(), null)

    @Test
    fun optionalReviewSurvivesCacheAndIgnoresMalformedEntries() {
        val data = json.toJsonTree(room).asJsonObject
        assertNull(json.fromJson(data, Floorplan::class.java).review)
        data.add("review", JsonParser.parseString("""{
            "F1":{"frame":0,"box":[0.1,0.2,0.8,0.9],"placement":"bottom_cut","alternative":"table"},
            "F2":{"frame":15,"box":[0,0,1,1],"placement":"floor","alternative":"unknown"},
            "F3":{"frame":16,"box":[0,0,1,1],"placement":"floor"},
            "F4":{"frame":1.5,"box":[0,0,1,1],"placement":"floor"},
            "F5":{"frame":2,"box":[0,0,1.1,1],"placement":"floor"},
            "F6":{"frame":2,"box":[0.8,0,0.1,1],"placement":"floor"},
            "F7":{"frame":1,"box":[0,null,1,1],"placement":"floor"},
            "F8":null
        }"""))
        val decoded = json.fromJson(data, Floorplan::class.java)
        assertEquals(mapOf("F1" to evidence,
            "F2" to FurnitureReview(15, listOf(0.0, 0.0, 1.0, 1.0), "floor")), decoded.review)
        assertEquals(decoded, json.fromJson(json.toJson(decoded), Floorplan::class.java))
        data.add("review", JsonParser.parseString("[]"))
        assertEquals(room, json.fromJson(data, Floorplan::class.java))
    }

    @Test
    fun backgroundActionsAreLimitedToUnconfirmedItemsInTheSelectedFrame() {
        val far = evidence.copy(placement = "background")
        val edited = desk.copy(id = "F3", needsReview = false)
        val other = desk.copy(id = "F4")
        val plan = room.copy(furniture = listOf(desk, desk.copy(id = "F2"), edited, other),
            review = mapOf("F1" to far, "F2" to far, "F3" to far, "F4" to far.copy(frame = 1)))
        assertEquals(plan, plan.discardBackground(1, setOf("F4")))
        val cleaned = plan.discardBackground(0, setOf("F1", "F2", "F3", "F4"))
        assertEquals(listOf(edited, other), cleaned.furniture)
        assertEquals(setOf("F3", "F4"), cleaned.review?.keys)
        assertEquals(4, plan.furniture.size)
    }

    @Test
    fun normalizedBoxUsesImageBoundsIncludingLetterboxOffsets() {
        assertEquals(Bounds(20.0, 90.0, 160.0, 230.0), evidence.projectBox(Bounds(0.0, 50.0, 200.0, 250.0)))
        assertEquals(Bounds(70.0, 80.0, 210.0, 360.0), evidence.projectBox(Bounds(50.0, 0.0, 250.0, 400.0)))
    }

    @Test
    fun onlyLocalAuthorKeepsEvidenceDuringRefreshAndPublicationExcludesIt() {
        val local = room.copy(review = mapOf("F1" to evidence))
        val cached = json.fromJson(json.toJson(building.withRoom(local)), Detail::class.java)
        assertEquals(local, building.merge(cached, "luca").rooms.single())
        assertEquals(local, building.withRoom(room).merge(cached, "luca").rooms.single())
        assertEquals(room, building.withRoom(room).merge(cached, "other").rooms.single())
        assertNull(local.forPublication().review)
        MockWebServer().use { server ->
            val host = server.url("/").toString().trimEnd('/')
            val api = Api(Servers(host, host))
            server.enqueue(MockResponse().setBody(json.toJson(cached)))
            assertNull(api.detail("demo-luca", building.buildingId).rooms.single().review)
            server.takeRequest()
            server.enqueue(MockResponse().setBody(json.toJson(local.copy(confirmed = true, version = 1))))
            assertNull(api.confirm("demo-luca", local).review)
            val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
            assertFalse(body["room"].asJsonObject.has("review"))
            assertEquals(mapOf("F1" to evidence), local.review)
        }
    }

    @Test
    fun crossCategoryOverlapWarnsWithoutRemovingAndLegacyFlagsStillWork() {
        val chair = desk.copy(id = "F2", type = "chair", needsReview = false, xM = desk.xM + 0.24)
        val other = desk.copy(id = "F3", needsReview = false, xM = 0.7)
        val plan = room.copy(furniture = listOf(other, desk, chair))
        val checks = plan.furnitureChecks(emptySet())
        assertEquals(listOf(desk, chair, other), checks.map { it.item })
        assertEquals(chair, checks[0].overlap)
        assertEquals(desk, checks[1].overlap)
        assertTrue(checks[1].uncertain)
        assertFalse(checks[2].uncertain)
        assertTrue(room.furnitureChecks(emptySet()).single().uncertain)
        assertEquals(3, plan.furniture.size)
    }

    @Test
    fun alternativePreservesGeometryAndDiscardDoesNotAttachEvidenceToReusedId() {
        val local = room.copy(review = mapOf("F1" to evidence))
        val check = local.furnitureChecks(emptySet()).single()
        assertEquals("table", check.alternative)
        val changed = local.replace(desk.copy(type = check.alternative!!))
        assertEquals(desk.footprint(Placement("studio")), changed.furniture.single().footprint(Placement("studio")))
        assertNull(changed.furnitureChecks(emptySet()).single().alternative)
        val discarded = changed.discardFurniture("F1")
        assertNull(discarded.review)
        assertEquals("F1", discarded.nextFurnitureId(emptyList()))
        assertEquals("F2", changed.copy(furniture = emptyList()).nextFurnitureId(emptyList()))
        assertEquals(evidence, local.review!!["F1"])
    }

    @Test
    fun croppingReviewRemovesOnlySelectedPendingEdgesAndKeepsTheOriginalForUndo() {
        val crop = evidence.copy(placement = "isolated_crop", frame = 15)
        val before = room.copy(furniture = listOf(desk, desk.copy(id = "F2"),
            desk.copy(id = "F3", needsReview = false), desk.copy(id = "F4")),
            review = mapOf("F1" to crop, "F2" to evidence, "F3" to crop, "F4" to crop.copy(frame = 3)))
        assertEquals(listOf("F4", "F1"), before.furnitureChecks(emptySet()).isolatedCrops().map { it.item.id })
        assertSame(before, before.discardCrops(emptySet()))
        val after = before.discardCrops(setOf("F1", "F2", "F3", "absent"))
        assertEquals(listOf("F2", "F3", "F4"), after.furniture.map { it.id })
        assertEquals(setOf("F2", "F3", "F4"), after.review?.keys)
        assertEquals(4, before.furniture.size)
    }

    @Test
    fun wallReviewRequiresAPendingOutsidePairInOnePhotoAndExplicitSelection() {
        val outside = evidence.copy(placement = "outside_room")
        val unrelated = desk.copy(id = "F2", type = "tv")
        val otherFrame = desk.copy(id = "F3", type = "chair")
        val edited = desk.copy(id = "F4", type = "cabinet", needsReview = false)
        val distant = desk.copy(id = "F5", type = "chair", xM = desk.xM + 1.8)
        val partner = desk.copy(id = "F6", type = "radiator")
        val before = room.copy(furniture = listOf(unrelated, desk, otherFrame, edited, distant),
            review = mapOf("F1" to outside, "F2" to evidence.copy(placement = "wall_mounted"),
                "F3" to outside.copy(frame = 1), "F4" to outside, "F5" to outside, "F6" to outside))
        assertTrue(before.furnitureChecks(emptySet()).backgroundGroups().isEmpty())
        val plan = before.copy(furniture = before.furniture + partner)
        val group = plan.furnitureChecks(emptySet()).backgroundGroups().getValue(0)
        assertEquals(setOf("F1", "F6"), group.map { it.item.id }.toSet())
        assertSame(plan, plan.discardBackground(0, emptySet()))
        val after = plan.discardBackground(0, setOf("F2", "F3", "F4", "F5", "F6"))
        assertEquals(before.furniture, after.furniture)
        assertEquals(before.review!! - "F6", after.review)
        assertTrue(after.furnitureChecks(emptySet()).backgroundGroups().isEmpty())
        assertEquals(6, plan.furniture.size)
    }
}
