package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class RoomGroupsTest {
    private fun room(id: String, name: String = id, confirmed: Boolean = true) =
        Floorplan("req-$id", id, "b", name, "owner", Geometry(3.0, 4.0), emptyList(), confirmed)
    private val a = room("a", "Sala")
    private val b = room("b", "Ingresso")
    private val c = room("c", "Sala")
    private val d = room("d", "Studio")
    private val proposal = room("p", "Sala", false)
    private val plan = Layout("b", "Casa", listOf("owner"), 4, listOf(Placement("a"), Placement("b")),
        listOf(Link("b", "D1", "a", "D2")))
    private val detail = Detail("b", "Casa", listOf("owner"), listOf(d, b, proposal, a, c), plan)
    private val chain = plan.copy(rooms = plan.rooms + Placement("c"),
        connections = plan.connections + Link("c", "D1", "b", "D3"), entrance = DoorRef("c", "D2"))

    @Test fun connectedRoomsComeFirstWithStableOrderForOtherRooms() {
        val sections = detail.roomGroups(plan, "")
        assertEquals(listOf(a, b), sections.first().rooms)
        assertEquals(listOf(d, proposal, c), sections.drop(1).map { it.rooms.single() })
        assertEquals(listOf(c, b, a), detail.roomGroups(chain, "").first().rooms)
    }

    @Test fun filterKeepsRealGroupSizeAndSeparateNamesakes() {
        assertEquals(listOf(RoomGroup(listOf(c, a), 3), RoomGroup(listOf(proposal))),
            detail.roomGroups(chain, " SALA "))
        assertEquals(listOf(RoomGroup(listOf(b), 3)), detail.roomGroups(chain, "Ingresso"))
        assertTrue(detail.roomGroups(chain, "Bagno").isEmpty())
    }

    @Test fun placementAloneAndMissingEndpointsDoNotCreateConnections() {
        for (layout in listOf(null, plan.copy(connections = emptyList()),
            plan.copy(connections = listOf(Link("a", "D1", "p", "D2"), Link("b", "D2", "x", "D1"))))) {
            assertEquals(detail.rooms, detail.roomGroups(layout, "").map { it.rooms.single() })
        }
        assertEquals(listOf(c, b, a), detail.roomGroups(chain.copy(
            connections = chain.connections + Link("a", "D4", "c", "D4")), "").first().rooms)
    }

    @Test fun onlyCurrentLocalDraftCanReplaceSharedGrouping() {
        assertSame(chain, detail.currentLayoutDraft(chain))
        assertNull(detail.currentLayoutDraft(chain.copy(version = 3)))
        assertNull(detail.currentLayoutDraft(chain.copy(buildingId = "other")))
        assertNull(detail.copy(rooms = listOf(a, b)).currentLayoutDraft(chain))
        assertNotNull(detail.copy(layout = null).currentLayoutDraft(chain.copy(version = 0)))
        val detached = chain.detach("c", detail.rooms)
        assertEquals(listOf(a, b), detail.roomGroups(detached, "").first().rooms)
    }
}
