package it.roomlego

import kotlin.math.abs

internal fun Layout.withEntrance(door: Door?): Layout {
    if (door == null) return copy(entrance = null)
    require(door.room.confirmed && containsRoom(door.room) && door.room.buildingId == buildingId &&
        door in copy(entrance = null).freeDoors(door.room)) { "Scegli una porta libera nella pianta." }
    return copy(entrance = door.ref)
}

// A correction belongs to a connection. The published plan stays reusable on its own.
internal fun Layout.projected(plans: List<Floorplan>): List<Floorplan> {
    val offsets = connections.filter { it.toOffsetM != null }
        .associate { DoorRef(it.toRoomId, it.toDoorId) to it.toOffsetM!! }
    if (offsets.isEmpty()) return plans
    return plans.map { room ->
        room.copy(openings = room.openings.map { opening ->
            offsets[DoorRef(room.roomId, opening.id)]?.let { opening.copy(offsetM = it) } ?: opening
        })
    }
}

internal val Link.anchor get() = DoorRef(fromRoomId, fromDoorId)

// The two jambs coincide. Pick the anchor just once, even after a layout correction.
internal fun Layout.joints(plans: List<Floorplan>): List<Door> = connections.mapNotNull { link ->
    val room = plans.find { it.roomId == link.fromRoomId } ?: return@mapNotNull null
    val opening = room.openings.find { it.id == link.fromDoorId } ?: return@mapNotNull null
    Door(room, opening)
}

internal data class WallAlignment(
    val layout: Layout, val link: Link, val room: String, val side: String, val shiftM: Double, val reset: Boolean
)

// Move the entire branch beyond a joint. A cycle cannot slide independently.
private fun Layout.beyond(link: Link): Set<String> {
    val branch = mutableSetOf(link.toRoomId)
    val pending = ArrayDeque<String>()
    pending.add(link.toRoomId)
    while (pending.isNotEmpty()) {
        val id = pending.removeFirst()
        for (edge in connections) {
            if (edge == link) continue
            val neighbor = when (id) {
                edge.fromRoomId -> edge.toRoomId
                edge.toRoomId -> edge.fromRoomId
                else -> continue
            }
            if (branch.add(neighbor)) pending.add(neighbor)
        }
    }
    return branch
}

internal fun Layout.alignments(plans: List<Floorplan>): List<WallAlignment> {
    val original = plans.associateBy { it.roomId }
    val shown = projected(plans).associateBy { it.roomId }
    val placements = rooms.associateBy { it.roomId }
    if (!shown.keys.containsAll(placements.keys)) return emptyList()
    val bounds = rooms.associate { it.roomId to it.bounds(shown.getValue(it.roomId).geometry) }
    return connections.flatMap { link ->
        val room = shown[link.toRoomId] ?: return@flatMap emptyList()
        val target = placements[room.roomId] ?: return@flatMap emptyList()
        val opening = room.openings.find { it.id == link.toDoorId } ?: return@flatMap emptyList()
        val initial = original.getValue(room.roomId).openings.first { it.id == link.toDoorId }.offsetM
        val from = bounds[link.fromRoomId] ?: return@flatMap emptyList()
        val to = bounds.getValue(room.roomId)
        val branch = beyond(link)
        if (link.fromRoomId in branch) return@flatMap emptyList()
        val angle = (target.rotationDeg + Door(room, opening).direction) % 360
        val tangent = Point(1.0, 0.0).rotate(angle)
        val horizontal = tangent.x != 0.0
        val sign = if (horizontal) tangent.x else tangent.y
        val shifts = if (link.toOffsetM != null) {
            listOf("Posizione originale" to (opening.offsetM - initial) * sign)
        } else if (horizontal) {
            listOf("Bordo destro" to from.right - to.right, "Bordo sinistro" to from.left - to.left)
        } else {
            listOf("Bordo superiore" to from.top - to.top, "Bordo inferiore" to from.bottom - to.bottom)
        }
        shifts.distinctBy { it.second }.mapNotNull { (label, shift) ->
            if (abs(shift) <= 0.001 || abs(shift) > 0.500000001) return@mapNotNull null
            val offset = opening.offsetM - shift * sign
            if (offset < opening.widthM / 2 - 1e-9 ||
                offset + opening.widthM / 2 > room.geometry.length(opening.wallId) + 1e-9 ||
                room.openings.any { it.wallId == opening.wallId && it.id != opening.id &&
                    abs(it.offsetM - offset) < (it.widthM + opening.widthM) / 2 - 1e-9 }
            ) return@mapNotNull null
            val moved = rooms.map { p ->
                if (p.roomId !in branch) p else p.copy(
                    originXM = p.originXM + if (horizontal) shift else 0.0,
                    originYM = p.originYM + if (horizontal) 0.0 else shift
                )
            }
            if (moved.any { p ->
                if (p.roomId !in branch) false else {
                    val box = p.bounds(shown.getValue(p.roomId).geometry)
                    bounds.any { (id, other) -> id !in branch && box.overlaps(other) }
                }
            }) return@mapNotNull null
            val reset = link.toOffsetM != null
            val changed = link.copy(toOffsetM = if (reset) null else offset)
            WallAlignment(copy(rooms = moved, connections = connections.map { if (it == link) changed else it }),
                link, room.roomName, label, abs(shift), reset)
        }
    }
}
