package it.roomlego

internal fun String.validRoomName() = trim().let { name ->
    name.isNotEmpty() && name.codePointCount(0, name.length) <= 128 && name.none { it.isISOControl() }
}

internal enum class RoomAction { RENAME, TRASH, RESTORE }

internal data class RoomChange(
    val action: String, val requestId: String, val baseVersion: Int, val baseRevision: Long,
    val roomName: String? = null, val clearLayoutVersion: Int? = null
)

internal data class RoomChangeResult(val room: Floorplan, val clearedLayout: Layout?)

internal fun Layout?.containsRoom(room: Floorplan) = this?.rooms.orEmpty().any { it.roomId == room.roomId }

internal fun Detail.trashBlock(room: Floorplan, draft: Layout?): String? = when {
    room.syncStatus != "SYNCED" -> "Attendi la sincronizzazione e aggiorna l’edificio."
    draft.containsRoom(room) || (layout.containsRoom(room) && draft != null) ->
        "Salva o ripristina la bozza 2D prima di rimuovere questa stanza."
    layout != null && layout.containsRoom(room) && (layout.rooms.size > 1 || layout.connections.isNotEmpty()) ->
        "La stanza fa parte della planimetria condivisa. Usa «Scollega stanza» in Planimetria 2D e salva prima di cestinarla."
    else -> null
}

internal fun Detail.changeFor(
    room: Floorplan, action: RoomAction, input: String?, uid: String, draft: Layout?
): RoomChange {
    val source = if (action == RoomAction.RESTORE) trash.orEmpty() else rooms
    require(room in source && room.authorUid == uid && room.buildingId == buildingId) {
        "Stanza cambiata. Aggiorna l’edificio e riprova."
    }
    val name = if (action == RoomAction.RENAME) input?.trim() else null
    require(action != RoomAction.RENAME || name?.validRoomName() == true) { "Inserisci un nome da 1 a 128 caratteri." }
    val clear = if (action == RoomAction.TRASH) {
        val block = trashBlock(room, draft)
        require(block == null) { block.orEmpty() }
        layout?.version?.takeIf { layout.containsRoom(room) }
    } else null
    return RoomChange(action.name.lowercase(), room.requestId, room.version, room.revision ?: 0, name, clear)
}

internal fun Detail.applyChange(room: Floorplan, change: RoomChange, result: RoomChangeResult): Detail {
    val updated = result.room
    require(updated.sameRoom(room) && updated.version == room.version && updated.confirmed == room.confirmed &&
        updated.revision == change.baseRevision + 1 && (change.roomName == null || updated.roomName == change.roomName))
    val cleared = result.clearedLayout
    if (change.clearLayoutVersion != null) {
        require(cleared != null && cleared.buildingId == buildingId && cleared.version == change.clearLayoutVersion + 1 &&
            cleared.rooms.isEmpty() && cleared.connections.isEmpty() && cleared.totalAreaM2 == 0.0)
    } else require(cleared == null)
    // The remote proposal lacks any local corrections made before publication.
    val next = if (updated.confirmed) updated else room.copy(revision = updated.revision)
    val archived = change.action == "trash"
    val active = rooms.filterNot { it.sameRoom(room) }
    val removed = trash.orEmpty().filterNot { it.sameRoom(room) }
    return copy(
        rooms = if (archived) active else active + next,
        trash = if (archived) removed + next else removed,
        layout = cleared ?: layout,
        localEdits = localEdits?.map { if (!next.confirmed && it.sameRoom(room)) next else it }
    )
}

internal fun Layout.replaceFirst(room: Floorplan): Layout {
    require(rooms.size == 1 && connections.isEmpty() && buildingId == room.buildingId)
    return copy(rooms = emptyList(), entrance = null).first(room)
}

private fun Link.touches(id: String) = fromRoomId == id || toRoomId == id

internal fun Layout.canDetach(id: String) = rooms.size > 1 && rooms.any { it.roomId == id } &&
    connections.count { it.touches(id) } <= 1

internal fun Layout.detach(id: String, plans: List<Floorplan>): Layout {
    require(canDetach(id)) { "Prima scollega le stanze che dipendono da questa." }
    val remaining = rooms.filterNot { it.roomId == id }
    return copy(rooms = remaining, connections = connections.filterNot { it.touches(id) },
        entrance = entrance?.takeUnless { it.roomId == id },
        totalAreaM2 = remaining.sumOf { p -> plans.single { it.roomId == p.roomId }.geometry.areaM2 })
}
