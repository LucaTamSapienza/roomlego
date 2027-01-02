package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class RoomListTest {
    @Test fun roomNamesKeepTheirSymbolsAcrossVersions() {
        assertEquals(RoomSymbol.LIVING, roomSymbol("Salotto V6"))
        assertEquals(RoomSymbol.PASSAGE, roomSymbol("CORRIDOIO_2"))
        assertEquals(RoomSymbol.KITCHEN, roomSymbol("Cucina-pranzo"))
        assertEquals(RoomSymbol.BEDROOM, roomSymbol("Camera da letto"))
        assertEquals(RoomSymbol.BATH, roomSymbol("Bagno2"))
        assertEquals(RoomSymbol.CLASSROOM, roomSymbol("Aula 5"))
        assertEquals(RoomSymbol.STUDY, roomSymbol("Studio di Luca"))
    }

    @Test fun arbitraryNamesDoNotBorrowAnotherRoomsIcon() {
        assertEquals(RoomSymbol.OTHER, roomSymbol("Anticamera"))
        assertEquals(RoomSymbol.OTHER, roomSymbol("Ripostiglio"))
        assertEquals(RoomSymbol.OTHER, roomSymbol("12"))
    }

    private val a = Floorplan("one", "a", "b", "Sala", "u", Geometry(3.0, 4.0), emptyList(), true)
    private val b = a.copy(requestId = "two", roomId = "b", roomName = "Studio")
    private val c = a.copy(requestId = "three", roomId = "c", roomName = "Camera")
    private val proposal = b.copy(requestId = "prop", confirmed = false)
    private val rooms = listOf(a, b, c, proposal)
    private val plan = Layout("b", "Casa", listOf("u"), connections = listOf(
        Link("a", "1", "b", "1"), Link("b", "2", "a", "2"), Link("c", "3", "a", "3")
    ))

    @Test fun directNeighborsCountRoomsOnceInBothDirections() {
        assertEquals(listOf("Studio", "Camera"), plan.neighborNames(a, rooms))
        assertEquals(listOf("Sala"), plan.neighborNames(b, rooms))
        assertEquals(listOf("Sala"), plan.neighborNames(c, rooms))
    }

    @Test fun noAssumedConnectionsForUnpublishedOrMissingRooms() {
        assertTrue(plan.neighborNames(proposal, rooms).isEmpty())
        assertTrue(plan.neighborNames(a, listOf(a, proposal)).isEmpty())
        assertTrue(null.neighborNames(a, rooms).isEmpty())
    }
}
