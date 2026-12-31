package it.roomlego

import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Optional loopback test against disposable demo services. See android/WALK.md. */
class WalkIntegrationTest {

    @Test
    fun projectDoorUploadAndReadTheSyncedFloorplan() {
        assumeTrue(System.getenv("ROOMLEGO_WALK_INTEGRATION") == "1")
        val api = Api(Servers("http://127.0.0.1:19800", "http://127.0.0.1:19880"))
        val images = File("build/walk-smoke")
        val frames = List(10) { i ->
            // Door on W1 from 1.55 m to 2.45 m. The camera moves sideways.
            val x = 1.55 + i * .10
            val camera = WalkCamera(x, 2.8, 1.35, .9, .675, .5, .5)
            Frame(i, "f$i.jpg", 0.0, 0.0, camera = camera)
        }
        val manifest = Metadata(UUID.randomUUID().toString(), DEMO_BUILDING, "Test porta AR",
            Dimensions(4.0, 4.0), requireNotNull(frames[0].camera).fov, frames, WALK_MODE)
        val proposal = api.reconstruct("demo-luca", manifest, images)
        assertEquals("SYNCED", proposal.syncStatus)
        assertTrue(proposal.invalidTargets().isEmpty())
        val door = proposal.openings.single()
        assertEquals("W1", door.wallId)
        assertEquals("door", door.type)
        assertEquals(2.0, door.offsetM, .03)
        assertEquals(.90, door.widthM, .03)
        val stored = api.detail("demo-luca", DEMO_BUILDING).rooms.single { it.requestId == manifest.requestId }
        assertEquals(proposal.openings, stored.openings)
        assertEquals(stored.roomId, api.reconstruct("demo-luca", manifest, images).roomId)
    }
}
