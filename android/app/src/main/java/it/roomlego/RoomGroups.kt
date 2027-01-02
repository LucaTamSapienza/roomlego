package it.roomlego

/** A section can contain a single search hit from a larger connected plan. */
internal data class RoomGroup(val rooms: List<Floorplan>, val total: Int = rooms.size)

internal fun Detail.currentLayoutDraft(draft: Layout?): Layout? = draft?.takeIf {
    it.buildingId == buildingId && it.version == (layout?.version ?: 0) &&
        it.rooms.all { place -> rooms.any { room -> room.confirmed && room.roomId == place.roomId } }
}

// Walk the door graph before filtering. A search must not break a connection
// just because the corridor between two rooms has a different name.
internal fun Detail.roomGroups(plan: Layout?, query: String): List<RoomGroup> {
    val term = query.trim()
    val placed = plan?.rooms.orEmpty().mapTo(linkedSetOf()) { it.roomId }
    val unvisited = rooms.filter { it.confirmed && it.roomId in placed }
        .associateByTo(mutableMapOf()) { it.roomId }
    val neighbors = mutableMapOf<String, MutableList<String>>()
    for (link in plan?.connections.orEmpty()) {
        neighbors.getOrPut(link.fromRoomId) { mutableListOf() }.add(link.toRoomId)
        neighbors.getOrPut(link.toRoomId) { mutableListOf() }.add(link.fromRoomId)
    }
    val groups = mutableListOf<RoomGroup>()
    val grouped = mutableSetOf<String>()
    fun Floorplan.matches() = roomName.contains(term, ignoreCase = true)
    for (root in listOfNotNull(plan?.entrance?.roomId) + placed) {
        if (root !in unvisited) continue
        val component = mutableListOf<Floorplan>()
        val pending = ArrayDeque<String>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val id = pending.removeFirst()
            component.add(unvisited.remove(id) ?: continue)
            pending.addAll(neighbors[id].orEmpty())
        }
        if (component.size < 2) continue
        val visible = component.filter { it.matches() }
        grouped.addAll(component.map { it.requestId })
        if (visible.isNotEmpty()) groups.add(RoomGroup(visible, component.size))
    }
    for (room in rooms) {
        if (room.requestId !in grouped && room.matches()) groups.add(RoomGroup(listOf(room)))
    }
    return groups
}
