package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun BuildingHeading(title: String, subtitle: String?, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium,
                fontSize = 29.sp, lineHeight = 32.sp, letterSpacing = (-1.06).sp)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                fontSize = 16.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
    }
}

internal fun Layout?.neighborNames(room: Floorplan, plans: List<Floorplan>): List<String> {
    if (!room.confirmed || this == null) return emptyList()
    val ids = connections.mapNotNull { link ->
        when (room.roomId) {
            link.fromRoomId -> link.toRoomId
            link.toRoomId -> link.fromRoomId
            else -> null
        }
    }.toSet()
    return plans.filter { it.confirmed && it.roomId in ids }.map { it.roomName }
}

private val roomsLink = lineIcon("Collegamenti",
    "m10 7 3-3a5 5 0 0 1 7 7l-4 4M14 17l-3 3a5 5 0 0 1-7-7l4-4M8 16l8-8", 2.05f)

@Composable
internal fun RoomOverview(
    ui: Ui, model: RoomModel, room: Floorplan, rooms: List<Room3D>, plan: Layout?,
    selectRoom: (Floorplan) -> Unit, clearSearch: () -> Unit, back: () -> Unit
) {
    val enabled = !ui.busy
    val owner = room.authorUid == ui.uid
    val single = remember(room) { rooms3D(listOf(Placement(room.roomId)), listOf(room)) }
    // A proposal can have the same roomId as a published version.
    val board = if (rooms.any { it.plan.requestId == room.requestId }) rooms else single
    val neighbors = plan.neighborNames(room, ui.detail!!.rooms)
    val status = when {
        room.syncStatus == "PENDING_SYNC" -> "Da sincronizzare"
        !room.confirmed -> "Proposta"
        !owner -> "Condivisa"
        else -> "Pubblicata"
    }
    val g = room.geometry
    var showViewer by rememberSaveable(room.requestId) { mutableStateOf(false) }
    var measures by rememberSaveable(room.requestId) { mutableStateOf(false) }
    val openPlan = { model.edit(room) }
    CasaSheet(middle = 306.dp, collapsed = 182.dp, background = {
        BuildingBoard(board, enabled, back, { model.go(Page.NEW) }, selectRoom, room.roomId)
    }, header = {
        BuildingHeading(room.roomName, "${areaLabel(g.areaM2)} · $status") {
            if (owner) key(room.requestId) { RoomActions(room, ui, model, clearSearch) }
            else SheetIcon("Pianta della stanza", PlanIcon, enabled, openPlan)
        }
    }, actions = {
        if (room.confirmed && single.isNotEmpty()) {
            CasaButton("Esplora in 3D", { showViewer = true }, Modifier.weight(1f), enabled, CubeIcon)
        } else {
            CasaButton(if (owner && !room.confirmed) "Modifica stanza" else "Pianta della stanza",
                openPlan, Modifier.weight(1f), enabled, PlanIcon)
        }
    }) {
        BuildingFeedback(ui, model)
        Column {
            if (room.confirmed) {
                val summary = when (neighbors.size) {
                    0 -> "Nessuna stanza collegata"
                    1 -> neighbors.single()
                    else -> "${neighbors.size} stanze"
                }
                CasaListItem("Collegamenti", summary, roomsLink, enabled) { model.go(Page.LAYOUT) }
            }
            CasaListItem("Misure", "${number(g.widthM)} × ${number(g.depthM)} m", RulerIcon, enabled,
                divider = room.confirmed) { measures = true }
            if (room.confirmed) CasaListItem("Pianta della stanza", room.objectCounts(), PlanIcon,
                enabled, divider = true, click = openPlan)
        }
    }
    if (showViewer && single.isNotEmpty()) ViewerDialog(single, room.roomName, null) { showViewer = false }
    if (measures) HomeDialog("Misure", { measures = false }) {
        Text(room.roomName, style = MaterialTheme.typography.titleMedium)
        Text("Larghezza  ${number(g.widthM)} m")
        Text("Profondità  ${number(g.depthM)} m")
        Text("Altezza  ${number(g.ceilingHeightM)} m")
        Text("Superficie  ${areaLabel(g.areaM2)}")
        TextButton({ measures = false }) { Text("Chiudi") }
    }
}
