package it.roomlego

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class RoomManagementTest {
    private val a = Floorplan("one", "a", "house", "Studio", "me", Geometry(3.0, 3.0),
        listOf(Opening("D1", "W2", 1.0, 0.9, confirmed = true)), confirmed = true, version = 1)
    private val b = a.copy(requestId = "two", roomId = "b", geometry = Geometry(4.0, 3.0))
    private val c = a.copy(requestId = "three", roomId = "c", roomName = "Sala")
    private val rooms = listOf(a, b, c)
    private val home = Detail("house", "Home", listOf("me", "other"), rooms, null)
    private val base = home.emptyLayout().copy(version = 3).first(a)

    @Test
    fun replacingAnIsolatedRoomAndTryingDoorsKeepsTheSavedLayoutIntact() {
        val starting = base.replaceFirst(b)
        val door = starting.freeDoors(b).single()
        val target = starting.freeDoors(c).single()
        assertTrue(door.fits(target.copy(opening = target.opening.copy(widthM = 0.92))))
        assertFalse(door.fits(target.copy(opening = target.opening.copy(widthM = 0.921))))
        val connected = starting.snap(door, target, rooms)
        assertEquals(3, connected.version)
        assertEquals(21.0, connected.totalAreaM2, 0.0)
        assertEquals(listOf("b", "c"), connected.rooms.map { it.roomId })
        assertEquals(starting, connected.detach(c.roomId, rooms))
        assertEquals("a", base.rooms.single().roomId)
        assertThrows(IllegalArgumentException::class.java) { connected.replaceFirst(a) }
        assertThrows(IllegalArgumentException::class.java) { base.replaceFirst(b.copy(buildingId = "elsewhere")) }
    }

    @Test
    fun detachingALeafKeepsAllOtherPlacementsAndProtectsTheMiddleRoom() {
        val chain = base.copy(rooms = rooms.mapIndexed { i, r -> Placement(r.roomId, originXM = i * 5.0) },
            connections = listOf(Link("a", "D1", "b", "D1"), Link("b", "D2", "c", "D1")))
        assertFalse(base.canDetach("a"))
        assertThrows(IllegalArgumentException::class.java) { chain.detach("b", rooms) }
        val next = chain.detach("a", rooms)
        assertEquals(chain.rooms.drop(1), next.rooms)
        assertEquals(chain.connections.drop(1), next.connections)
        assertEquals(setOf("b", "c"), next.reachable())
        assertEquals(21.0, next.totalAreaM2, 0.0)
    }

    @Test
    fun onlyTheOwnerCanRenameTheChosenRoomAndLinksKeepTheirIds() {
        val joined = base.snap(base.freeDoors(a).single(), base.freeDoors(b).single(), rooms)
        val shared = home.copy(layout = joined)
        val change = shared.changeFor(a, RoomAction.RENAME, "  Bagno ", "me", null)
        val updated = a.copy(revision = 1, roomName = "Bagno")
        val next = shared.applyChange(a, change, RoomChangeResult(updated, null))
        assertEquals(joined, next.layout)
        assertTrue(b in next.rooms && updated in next.rooms)
        assertThrows(IllegalArgumentException::class.java) {
            shared.changeFor(a, RoomAction.RENAME, "Altro", "other", null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            shared.applyChange(a, change, RoomChangeResult(updated.copy(roomId = "b"), null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            shared.changeFor(a, RoomAction.TRASH, null, "me", null)
        }
        for (invalid in listOf(" ", "a\nb", "x".repeat(129))) {
            assertThrows(IllegalArgumentException::class.java) {
                shared.changeFor(a, RoomAction.RENAME, invalid, "me", null)
            }
        }
        assertTrue("🪴".repeat(128).validRoomName())
    }

    @Test
    fun clearingRequiresTheSingleRoomAndTheExactLayoutVersion() {
        val shared = home.copy(layout = base)
        assertNotNull(shared.trashBlock(b, base.replaceFirst(b)))
        assertNotNull(shared.trashBlock(a, base.replaceFirst(b)))
        assertNotNull(shared.trashBlock(a.copy(syncStatus = "PENDING_SYNC"), null))
        val change = shared.changeFor(a, RoomAction.TRASH, null, "me", null)
        assertEquals(3, change.clearLayoutVersion)
        val archived = a.copy(revision = 1)
        val cleared = home.emptyLayout().copy(version = 4)
        assertThrows(IllegalArgumentException::class.java) {
            shared.applyChange(a, change, RoomChangeResult(archived, null))
        }
        val removed = shared.applyChange(a, change, RoomChangeResult(archived, cleared))
        assertEquals(cleared, removed.layout)
        assertEquals(listOf(b, c), removed.rooms)
        assertEquals(archived, removed.trash!!.single())
        val another = removed.copy(layout = cleared.first(b))
        val restore = another.changeFor(archived, RoomAction.RESTORE, null, "me", null)
        val restored = another.applyChange(archived, restore, RoomChangeResult(a.copy(revision = 2), null))
        assertEquals(another.layout, restored.layout)
        assertTrue(restored.trash!!.isEmpty())
    }

    @Test
    fun draftCorrectionsSurviveRefreshTrashAndRestoreAcrossDevices() {
        val proposal = a.copy(confirmed = false, version = 0)
        val edited = proposal.copy(roomName = "Ingresso", openings = emptyList())
        val remote = home.withRoom(proposal)
        val cached = remote.withEdit(edited)
        val refreshed = remote.merge(cached, "me")
        assertEquals("Ingresso", refreshed.rooms.single { it.roomId == "a" }.forPublication().roomName)
        val removed = home.copy(rooms = listOf(b, c), trash = listOf(proposal.copy(revision = 1)))
            .merge(refreshed, "me")
        assertEquals(listOf(b, c), removed.rooms)
        val trashed = removed.trash!!.single()
        assertEquals(edited.copy(revision = 1), trashed)
        val restore = removed.changeFor(trashed, RoomAction.RESTORE, null, "me", null)
        val reply = proposal.copy(revision = 2)
        val restored = removed.applyChange(trashed, restore, RoomChangeResult(reply, null))
        assertEquals(edited.copy(revision = 2), restored.localEdits!!.single())
        assertEquals(restored.rooms, remote.withRoom(reply).merge(removed, "me").rooms)
    }

    @Test
    fun patchOnlySendsMetadataAndOtherMembersReceiveChanges() {
        val renamed = a.copy(revision = 1, roomName = "Biblioteca")
        MockWebServer().use { server ->
            val api = Api(Servers("", server.url("/").toString().trimEnd('/')))
            val change = home.changeFor(a, RoomAction.RENAME, renamed.roomName, "me", null)
            server.enqueue(MockResponse().setBody(json.toJson(RoomChangeResult(renamed, null))))
            assertEquals(renamed, api.changeRoom("demo", a, change).room)
            val request = server.takeRequest()
            assertEquals("PATCH", request.method)
            assertEquals("/v1/buildings/house/rooms/a", request.path)
            assertEquals(setOf("action", "request_id", "base_version", "base_revision", "room_name"),
                json.fromJson(request.body.readUtf8(), Map::class.java).keys)
        }
        val listener = RoomUpdates("other", "house", home.copy(rooms = listOf(a)))
        val notice = RoomNotice("a", "one", "me", 1, "SYNCED", 1)
        assertTrue(listener.receive(listOf(notice)))
        assertFalse(listener.receive(listOf(notice)))
        assertTrue(listener.receive(emptyList()))
        assertTrue(listener.receive(listOf(notice.copy(revision = 3))))
    }
}
