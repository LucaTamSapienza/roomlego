package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class CasaOverviewTest {
    private val a = Floorplan("one", "a", "b", "Sala", "u", Geometry(3.0, 4.0), emptyList(), true)
    private val b = a.copy(requestId = "two", roomId = "b", roomName = "Studio", geometry = Geometry(2.5, 3.0))
    private val c = a.copy(requestId = "three", roomId = "c", confirmed = false)
    private val layout = Layout("b", "Casa", listOf("u"), 2, listOf(Placement("b", -3.0, 1.0, 90), Placement("a")))
    private val home = Detail("b", "Casa", listOf("u"), listOf(a, b, c), layout)

    @Test fun storedAndWireWallKeysDecodeToTheSamePoints() {
        val standard = json.toJson(rectangle(4.0, 3.0).first())
        val alternate = standard.replace("from", "start")
        val wall = json.fromJson(alternate, Wall::class.java)
        assertEquals(listOf(0.0, 0.0), wall.from)
        assertEquals(standard, json.toJson(wall))
    }

    @Test fun previewMatchesPlacedRoomsAndAreaOnly() {
        val placed = home.previewRooms(null)
        assertEquals(layout.rooms, placed.map { it.placement })
        assertEquals("2 stanze · 19,5 m²", placed.summaryLabel())
        assertEquals("1 stanza · 12 m²", home.previewRooms(layout.copy(rooms = listOf(Placement("a")))).summaryLabel())
    }

    @Test fun staleOrUnrelatedDraftCannotReplacePublishedPreview() {
        val other = layout.copy(rooms = listOf(Placement("a")))
        for (invalid in listOf(other.copy(buildingId = "other"), other.copy(version = 1),
            other.copy(rooms = listOf(Placement("c"))))) {
            assertEquals(home.previewRooms(null), home.previewRooms(invalid))
        }
    }

    @Test fun noAssumedLayoutForUnplacedRooms() {
        val unplaced = home.copy(layout = null)
        assertEquals(listOf(b), unplaced.previewRooms(null).map { it.plan })
        assertTrue(unplaced.copy(rooms = emptyList()).previewRooms(null).isEmpty())
        assertEquals(c, unplaced.copy(rooms = listOf(c)).previewRooms(null).single().plan)
    }

    @Test fun sheetSnapsInDirectionOfTravelWithoutExceedingBounds() {
        val stops = listOf(154f, 340f, 680f)
        assertEquals(1, sheetTarget(1, 4f, 0f, stops))
        assertEquals(0, sheetTarget(1, -28f, 0f, stops))
        assertEquals(2, sheetTarget(1, 2f, 500f, stops))
        assertEquals(0, sheetTarget(0, 0f, -900f, stops))
        assertEquals(2, sheetTarget(0, 504f, 780f, stops))
        assertEquals(2, sheetTarget(2, 0f, 650f, stops))
    }
}
