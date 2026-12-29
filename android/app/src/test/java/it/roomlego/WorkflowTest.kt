package it.roomlego

import java.io.File
import java.io.RandomAccessFile
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkflowTest {
    @get:Rule val folder = TemporaryFolder()

    private fun room(id: String, wall: String = "W2", offset: Double = 1.5, width: Double = 0.9) =
        Floorplan("request-$id", id, DEMO_BUILDING, id, "luca", Geometry(4.0, 3.0),
            listOf(Opening("D1", wall, offset, width, confirmed = true)), confirmed = true, version = 1)

    private val building = Detail(DEMO_BUILDING, "Casa", listOf("luca", "giovanni"), emptyList(), null)

    @Test
    fun testImagesRequireDebugAndDemoOrSmokeBuilding() {
        val firebase = Ui("user", false, Servers("", ""), detail = building)
        assertEquals(BuildConfig.DEBUG, firebase.copy(demo = true).canUseTestImages)
        assertEquals(BuildConfig.DEBUG,
            firebase.copy(detail = building.copy(buildingId = "smoke_test")).canUseTestImages)
        assertFalse(firebase.canUseTestImages)
        assertFalse(firebase.copy(detail = null).canUseTestImages)
        for (id in listOf("smoke", "SMOKE_test", "real_smoke_test")) {
            assertFalse(firebase.copy(detail = building.copy(buildingId = id)).canUseTestImages)
        }
    }

    @Test
    fun snapRotatesAroundDoorCentersAtAllFourAngles() {
        val a = room("A")
        val base = building.emptyLayout().first(a)
        for ((wall, angle) in mapOf("W1" to 270, "W2" to 180, "W3" to 90, "W4" to 0)) {
            val b = room("B", wall)
            val da = base.freeDoors(a).single()
            val db = base.freeDoors(b).single()
            val layout = base.snap(da, db, listOf(a, b))
            val p = layout.rooms.last()
            assertEquals(angle, p.rotationDeg)
            assertEquals(da.center, p.world(db.center))
            assertEquals(4.0, p.bounds(b.geometry).left, 1e-8)
            assertEquals(24.0, layout.totalAreaM2, 1e-8)
            assertEquals(setOf("A", "B"), layout.reachable())
            assertTrue(layout.freeDoors(a).isEmpty())
            assertTrue(layout.freeDoors(b).isEmpty())
        }
    }

    @Test
    fun overlapToleranceAndDoorWidth() {
        val box = Bounds(0.0, 0.0, 4.0, 3.0)
        assertFalse(box.overlaps(Bounds(3.999, 0.0, 7.0, 3.0)))
        assertTrue(box.overlaps(Bounds(3.99899, 0.0, 7.0, 3.0)))
        assertFalse(box.overlaps(Bounds(3.0, 2.999, 7.0, 5.0)))
        val a = room("A")
        val b = room("B", width = 0.93)
        val base = building.emptyLayout().first(a)
        assertThrows(IllegalArgumentException::class.java) {
            base.snap(base.freeDoors(a).single(), base.freeDoors(b).single(), listOf(a, b))
        }
        val blocked = base.copy(rooms = base.rooms + Placement("C", 4.0))
        val next = room("B", "W4")
        assertThrows(IllegalArgumentException::class.java) {
            blocked.snap(blocked.freeDoors(a).single(), blocked.freeDoors(next).single(),
                listOf(a, next, room("C")))
        }
    }

    @Test
    fun editorRebuildsWallsAndRejectsOutOfBoundsOpenings() {
        val r = room("A")
        val changed = r.edited(5.0, 2.0, listOf(Opening("D1", "W3", 3.0, 0.9)))
        assertEquals(10.0, changed.geometry.areaM2, 0.0)
        assertEquals(listOf(5.0, 2.0), changed.geometry.walls[2].from)
        assertTrue(changed.openings.single().confirmed)
        assertThrows(IllegalArgumentException::class.java) {
            r.edited(4.0, 3.0, listOf(Opening("D1", "W4", 2.9, 0.9)))
        }
    }

    @Test
    fun concurrentPublicationKeepsLocalEditsForReview() {
        val draft = room("A").copy(confirmed = false, version = 0)
            .edited(5.0, 3.0, emptyList())
        val saved = building.withEdit(draft)
        val remote = building.withRoom(room("A"))
        val merged = remote.merge(saved)
        assertEquals(room("A"), merged.rooms.single())
        assertEquals(draft, merged.localEdits!!.single())
        assertTrue(saved.published(room("A")).localEdits!!.isEmpty())
    }

    @Test
    fun refreshPreservesPendingEditsUntilConfirmed() {
        val original = room("A").copy(confirmed = false, version = 0)
        val pending = original.copy(syncStatus = "PENDING_SYNC").edited(5.0, 3.0, original.openings)
        val local = building.withRoom(pending)
        assertEquals(local, building.merge(local))
        val synced = building.withRoom(original).merge(local)
        assertEquals(pending.copy(syncStatus = "SYNCED"), synced.rooms.single())
        val published = building.withRoom(room("A"))
        assertEquals(published, published.merge(synced))
    }

    @Test
    fun listenerMatchesOwnPendingEvenWhenReceiptArrivesAfterServerSnapshot() {
        val pending = room("A").copy(confirmed = false, version = 0, syncStatus = "PENDING_SYNC")
        val detail = building.withRoom(pending)
        val notice = RoomNotice("A", pending.requestId, "luca", 0, "SYNCED")
        val updates = RoomUpdates("luca", DEMO_BUILDING)
        assertFalse(updates.receive(listOf(notice)))
        assertTrue(updates.released(building).isEmpty())
        assertTrue(updates.released(detail.copy(buildingId = "other")).isEmpty())
        assertEquals(listOf(pending), updates.released(detail))
        assertFalse(updates.receive(listOf(notice)))
        assertTrue(updates.released(detail).isEmpty())
        assertTrue(RoomUpdates("luca", DEMO_BUILDING).run {
            receive(listOf(notice.copy(requestId = "another")))
            released(detail).isEmpty()
        })
        val other = RoomUpdates("giovanni", DEMO_BUILDING)
        assertFalse(other.receive(emptyList()))
        assertTrue(other.receive(listOf(notice)))
        assertTrue(other.released(detail).isEmpty())
        assertFalse(other.receive(listOf(notice)))
        assertTrue(other.receive(listOf(notice.copy(version = 1))))
    }

    @Test
    fun firstServerSnapshotDetectsOtherMembersChangesSinceCachedVersion() {
        val previous = room("A").copy(confirmed = false, version = 0)
        val cache = building.withRoom(previous)
        val notice = RoomNotice("A", previous.requestId, "luca", 0, "SYNCED")
        val updates = RoomUpdates("giovanni", DEMO_BUILDING, cache)
        assertFalse(updates.receive(listOf(notice)))
        val newer = notice.copy(version = 1)
        assertTrue(RoomUpdates("giovanni", DEMO_BUILDING, cache).receive(listOf(newer)))
        assertTrue(RoomUpdates("giovanni", DEMO_BUILDING, building).receive(listOf(notice)))
        assertFalse(RoomUpdates("luca", DEMO_BUILDING, building).receive(listOf(newer)))
    }

    @Test
    fun invalidLocalDraftSurvivesCacheAndSyncUntilCorrectedForPublication() {
        val original = room("A").copy(confirmed = false, version = 0,
            openings = listOf(Opening("D1", "W2", 1.5, 0.9, needsReview = true)))
        val pending = original.copy(syncStatus = "PENDING_SYNC")
        assertThrows(IllegalArgumentException::class.java) { pending.forPublication() }
        val invalid = pending.resize(4.0, 1.6)
        val cached = json.fromJson(json.toJson(building.withEdit(invalid)), Detail::class.java)
        val synced = building.withRoom(original).merge(cached, "luca")
        val saved = synced.rooms.single()
        assertEquals(invalid.copy(syncStatus = "SYNCED"), saved)
        assertEquals(synced.rooms, synced.localEdits)
        assertTrue(saved.invalidTargets().isNotEmpty())
        assertThrows(IllegalArgumentException::class.java) { saved.forPublication() }

        val corrected = saved.resize(4.0, 3.0)
        val local = synced.withEdit(corrected)
        val payload = corrected.forPublication()
        assertTrue(payload.openings.single().confirmed)
        assertFalse(payload.openings.single().needsReview)
        assertEquals(corrected, local.rooms.single())
        assertFalse(local.rooms.single().openings.single().confirmed)
        assertTrue(local.rooms.single().openings.single().needsReview)
        val published = building.withRoom(payload.copy(confirmed = true, version = 1)).merge(local, "luca")
        assertEquals(corrected, published.localEdits!!.single())
        assertTrue(published.rooms.single().confirmed)
    }

    @Test
    fun uploadConflictSuggestsCheckingForExistingProposalBeforeRetry() {
        val feedback = uploadFeedback(HttpFailure(409).message!!, true)
        assertTrue(feedback.contains("Bozza conservata"))
        assertTrue(feedback.contains("già presente"))
        assertFalse(feedback.contains("Invia all’Edge"))
        assertFalse(HttpFailure(401).message!!.contains("Accesso scaduto"))
    }

    @Test
    fun offlineReleaseRetainsOnlyAuthorsEditsAcrossCacheReload() {
        val proposal = room("A").copy(confirmed = false, version = 0)
        val edit = proposal.copy(syncStatus = "PENDING_SYNC").edited(5.0, 3.0, emptyList())
        val cache = json.fromJson(json.toJson(building.withEdit(edit)), Detail::class.java)
        val local = building.merge(cache, "luca")
        assertEquals(edit, local.rooms.single())
        val remote = building.withRoom(proposal)
        val synced = remote.merge(local, "luca")
        assertEquals(edit.copy(syncStatus = "SYNCED"), synced.rooms.single())
        assertEquals(synced.rooms, synced.localEdits)
        assertEquals(proposal, remote.merge(local, "giovanni").rooms.single())
        assertTrue(remote.merge(local, "giovanni").localEdits.orEmpty().isEmpty())
        val confirmed = building.withRoom(room("A")).merge(synced, "luca")
        assertEquals(room("A"), confirmed.rooms.single())
        assertEquals(synced.rooms, confirmed.localEdits)
        assertThrows(IllegalArgumentException::class.java) {
            building.withRoom(proposal.copy(roomId = "B")).merge(local, "luca")
        }
    }

    @Test
    fun reconstructionSummaryHandlesMissingAndPartialTelemetry() {
        val original = room("A")
        assertEquals(1, original.reconstructionSummary().size)
        val data = com.google.gson.JsonObject().apply {
            addProperty("input_bytes", 45812)
            addProperty("cloud_json_bytes", 3241)
            addProperty("server_inference_ms", 121.5)
            addProperty("server_fusion_ms", "invalid")
            addProperty("server_cloud_sync_ms", 0)
        }
        assertEquals(listOf("Pianta · 1 apertura · 0 arredi", "Invio 45812 byte · JSON Cloud 3241 byte",
            "Inferenza 121,5 ms"), original.copy(telemetry = data).reconstructionSummary())
    }

    private fun metadata() = Metadata("abc", DEMO_BUILDING, "TEST", Dimensions(4.0, 3.0), 60.0,
        List(8) { Frame(it, "f$it.jpg", if (it == 1) 47.6 else it * 45.0, 0.0) })

    private fun images(): File = folder.newFolder().also { dir ->
        for (frame in metadata().frames) {
            File(dir, frame.filename).writeBytes(byteArrayOf(-1, -40, 0, -1, -39))
        }
    }

    @Test
    fun multipartCountsHeadersAndMetadataInLimit() {
        val dir = images()
        RandomAccessFile(File(dir, "f0.jpg"), "rw").use { it.setLength(LIMIT - 40) }
        assertThrows(IllegalArgumentException::class.java) { multipart(metadata(), dir) }
    }

    @Test
    fun productionRequiresHttpsAndDemoIsExplicit() {
        assertThrows(IllegalArgumentException::class.java) {
            Servers.parse("https://edge.example", "http://localhost:8080", false)
        }
        assertEquals("http://localhost:8080",
            Servers.parse("http://localhost:8000", "http://localhost:8080/", true).cloud)
    }

    @Test
    fun wireContractAndRetryUseSameRequestId() {
        MockWebServer().use { server ->
            val api = Api(Servers(server.url("/").toString().trimEnd('/'), server.url("/").toString().trimEnd('/')))
            val dir = images()
            val proposal = room("A").copy(confirmed = false, version = 0, requestId = "abc")
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
            server.enqueue(MockResponse().setBody(json.toJson(proposal)))
            val unavailable = assertThrows(HttpFailure::class.java) { api.reconstruct("demo-luca", metadata(), dir) }
            assertTrue(unavailable.message!!.contains("503"))
            assertEquals(1, server.requestCount)
            assertTrue(File(dir, "f7.jpg").isFile)
            assertEquals(proposal, api.reconstruct("demo-luca", metadata(), dir))
            repeat(2) {
                val request = server.takeRequest()
                assertEquals("/v1/reconstruct", request.path)
                assertEquals("Bearer demo-luca", request.getHeader("Authorization"))
                val raw = request.body.readByteArray()
                val body = raw.toString(Charsets.ISO_8859_1)
                assertTrue(body.contains("name=\"metadata\""))
                assertTrue(body.contains("\"request_id\":\"abc\""))
                assertTrue(body.contains("\"azimuth_deg\":47.6"))
                assertEquals(8, Regex("name=\"files\"").findAll(body).count())
                assertEquals(8, Regex("Content-Type: image/jpeg").findAll(body).count())
                assertTrue(body.contains("ÿØ\u0000ÿÙ"))
            }
            server.enqueue(MockResponse().setBody(json.toJson(proposal.copy(confirmed = true, version = 1))))
            assertTrue(api.confirm("demo-luca", proposal).confirmed)
            val confirmation = server.takeRequest()
            assertEquals("/v1/buildings/$DEMO_BUILDING/rooms/A/confirm", confirmation.path)
            assertTrue(confirmation.body.readUtf8().contains("\"base_version\":0"))
            server.enqueue(MockResponse().setResponseCode(409))
            val layout = building.emptyLayout().first(room("A"))
            val failure = assertThrows(HttpFailure::class.java) { api.save("demo-luca", layout) }
            assertEquals(409, failure.status)
            val saving = server.takeRequest()
            assertEquals("PUT", saving.method)
            assertEquals("/v1/buildings/$DEMO_BUILDING/layout", saving.path)
            val body = saving.body.readUtf8()
            assertTrue(body.contains("\"base_layout_version\":0"))
            assertTrue(body.contains("\"origin_x_m\":0.0"))
        }
    }
}
