package it.roomlego

import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WalkWorkflowTest {
    @get:Rule val folder = TemporaryFolder()
    private val target = WalkTarget("scope", "building", "Studio")
    private val room = Dimensions(4.0, 3.0)
    private val lens = WalkCamera(1.0, 1.0, 1.4, .9, .8, .48, .51)

    private fun metadata(count: Int, shift: Double = .6): Metadata {
        val frames = List(count) { i ->
            Frame(i, "f$i.jpg", (i * 43.0) % 360, -4.0, 2.0,
                camera = lens.copy(xM = if (i == count - 1) 1.0 + shift else 1.0))
        }
        return Metadata("request", target.building, target.name, room, lens.fov, frames, WALK_MODE)
    }

    private fun pictures(meta: Metadata): File = folder.newFolder().also { dir ->
        meta.frames.forEach { File(dir, it.filename).writeBytes(byteArrayOf(1, 2, 3)) }
    }

    @Test
    fun onlyWalkAllowsIntermediateCountsAndRequiresTwoPositions() {
        for (size in 6..16) {
            val meta = metadata(size)
            multipart(meta, pictures(meta))
            assertNull(meta.jamb(0, .5, .5, 1.33, Geometry(4.0, 3.0)))
        }
        for (meta in listOf(metadata(5), metadata(17), metadata(8, .44), metadata(8, 0.0),
            metadata(8).copy(captureFovDeg = 60.0), metadata(8).copy(mode = "assisted"),
            metadata(8).copy(frames = metadata(8).frames.map { it.copy(camera = null) }))) {
            assertThrows(IllegalArgumentException::class.java) { multipart(meta, pictures(meta)) }
        }
        val assisted = metadata(10).copy(mode = "assisted", frames = metadata(10).frames.map { it.copy(camera = null) })
        assertThrows(IllegalArgumentException::class.java) { multipart(assisted, pictures(assisted)) }
        assertFalse(json.toJson(assisted).contains("camera"))
        val wire = JsonParser.parseString(json.toJson(metadata(7))).asJsonObject
        assertEquals("walk", wire["mode"].asString)
        assertFalse(wire.has("calibration"))
        assertEquals(setOf("x_m", "y_m", "height_m", "fx", "fy", "cx", "cy"),
            wire["frames"].asJsonArray[0].asJsonObject["camera"].asJsonObject.keySet())
    }

    @Test
    fun missingCapabilityPreventsPostingAndEachRetryChecksAgain() {
        val meta = metadata(10)
        val images = pictures(meta)
        MockWebServer().use { server ->
            val edge = server.url("/").toString().trimEnd('/')
            val api = Api(Servers(edge, "https://api.example", "https://vision.example"))
            for (response in listOf(MockResponse(), MockResponse().setHeader("X-RoomLego-Walk", "0"),
                MockResponse().setHeader("X-RoomLego-Walk", "1").setResponseCode(503))) {
                server.enqueue(response)
                assertThrows(IllegalArgumentException::class.java) { api.reconstruct("token", meta, images) }
                val probe = server.takeRequest()
                assertEquals("/health", probe.path)
                assertNull(probe.getHeader("Authorization"))
                assertEquals(0L, probe.bodySize)
            }
            assertEquals(3, server.requestCount)
            server.enqueue(MockResponse().setHeader("X-RoomLego-Walk", "1"))
            server.enqueue(MockResponse().setResponseCode(503))
            assertThrows(HttpFailure::class.java) { api.reconstruct("token", meta, images) }
            assertEquals("/health", server.takeRequest().path)
            val upload = server.takeRequest()
            assertEquals("/v1/reconstruct", upload.path)
            assertEquals("Bearer token", upload.getHeader("Authorization"))
            val body = upload.body.readUtf8()
            assertEquals(10, Regex("name=\"files\"").findAll(body).count())
            assertTrue(body.contains("\"mode\":\"walk\""))
            assertTrue(body.contains("\"camera\":"))
            assertFalse(body.contains("pose_source"))
            assertFalse(body.contains("calibration"))
            assertTrue(File(images, "f9.jpg").isFile)
            server.enqueue(MockResponse())
            assertThrows(IllegalArgumentException::class.java) { api.reconstruct("token", meta, images) }
            assertEquals(6, server.requestCount)
        }
    }

    @Test
    fun completeDraftSurvivesCleanupAndOrphansAreRemoved() = runBlocking {
        val retained = mutableListOf<Draft>()
        val store = object : Store {
            override suspend fun retain(draft: Draft) { retained.add(draft) }
            override suspend fun draftIds() = retained.map { it.requestId }
            override suspend fun read(scope: String, id: String) = error("unused")
            override suspend fun write(snapshot: Snapshot) = error("unused")
            override suspend fun forget(scope: String, id: String) = error("unused")
            override suspend fun drafts(scope: String, building: String) = error("unused")
            override suspend fun remove(scope: String, id: String) = error("unused")
        }
        val files = folder.newFolder()
        val photos = metadata(7).frames.map { WalkPhoto(it, byteArrayOf(1, 2, 3)) }
        val id = saveWalk(files, store, target, room, photos)
        val draft = retained.single()
        assertTrue(draft.complete)
        assertFalse(draft.resumable)
        assertTrue(draft.walk)
        val dir = File(files, "bursts/$id")
        val unrelated = File(files, "bursts/other").apply { mkdir() }
        val orphan = File(files, "bursts/orphan").apply { mkdir() }
        File(orphan, ".walk").createNewFile()
        cleanWalkFolders(files, store)
        assertFalse(orphan.exists())
        assertTrue(unrelated.isDirectory)
        assertTrue(File(dir, "f6.jpg").isFile)
        val local = JsonParser.parseString(File(dir, "metadata.json").readText()).asJsonObject
        val restored = validateDraft(draft, target.scope, target.building, local, dir)
        assertEquals(photos.map { it.frame }, restored.frames)
        File(dir, "f0.jpg").delete()
        assertThrows(IllegalArgumentException::class.java) { validateDraft(draft, target.scope, target.building, local, dir) }
        val failing = object : Store by store {
            override suspend fun retain(draft: Draft) = throw IOException()
        }
        val failed = runCatching { saveWalk(files, failing, target, room, photos) }
        assertTrue(failed.exceptionOrNull() is IOException)
        assertEquals(setOf(dir, unrelated), File(files, "bursts").listFiles()!!.toSet())
    }
}
