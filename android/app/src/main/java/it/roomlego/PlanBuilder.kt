package it.roomlego

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private enum class Picker { DOORS, ROOMS, DETACH, FIRST, RESET, ALIGN }

internal fun Door.description(): String =
    "${room.roomName} · ${opening.id} · ${number(opening.widthM)} m"

private fun Link.caption(plans: List<Floorplan>): String {
    fun name(id: String) = plans.find { it.roomId == id }?.roomName ?: "Stanza"
    return "${name(fromRoomId)} · $fromDoorId ↔ ${name(toRoomId)} · $toDoorId"
}

internal fun Door.caption(links: List<Link>, plans: List<Floorplan>): String =
    links.find { it.anchor == ref }?.caption(plans) ?: description()

private fun Door.location(placement: Placement): String {
    val wall = ((direction + placement.rotationDeg) % 360) / 90
    return listOf("In alto", "A destra", "In basso", "A sinistra")[wall] +
        " · ${number(opening.widthM)} m"
}

@Composable
fun Builder(ui: Ui, model: RoomModel) {
    key(ui.layout) { PlanContent(ui, model) }
}

@Composable
private fun PlanContent(ui: Ui, model: RoomModel) {
    val detail = ui.detail!!
    val layout = ui.layout!!
    val plans = detail.rooms.filter { it.confirmed }
    val placed = plans.filter { layout.containsRoom(it) }
    val available = plans - placed.toSet()
    val missing = placed.size != layout.rooms.size
    val changed = ui.layoutDraft != null
    val stale = missing || layout.version != (detail.layout?.version ?: 0) || ui.conflict
    val enabled = !ui.busy && !stale
    val adjustments = remember(layout, plans) { layout.alignments(plans) }
    val exit = { model.go(Page.BUILDING) }
    // A saved layout, reloaded layout or new draft invalidates previous picks.
    var dialog by remember { mutableStateOf<Picker?>(null) }
    var choosingEntrance by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf<Door?>(null) }
    var other by remember { mutableStateOf<Floorplan?>(null) }
    var second by remember { mutableStateOf<Door?>(null) }
    var preview by remember { mutableStateOf<Layout?>(null) }
    var adjustment by remember { mutableStateOf<WallAlignment?>(null) }
    var before by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val close = { dialog = null }
    val back = {
        when {
            dialog != null -> close()
            adjustment != null -> { adjustment = null; before = false }
            preview != null -> preview = null
            second != null -> second = null
            other != null -> other = null
            first != null -> first = null
            choosingEntrance -> choosingEntrance = false
            else -> exit()
        }
        error = null
    }
    val start = first
    val destination = other
    val selected = if (destination == null) start else second
    val join = preview
    val alignment = adjustment
    val overview = !choosingEntrance && destination == null && alignment == null
    val base = join ?: layout
    val showing = when {
        alignment != null && !before -> alignment.layout
        join != null || alignment != null -> base
        destination != null -> detail.emptyLayout().first(destination)
        else -> layout
    }
    val visible = remember(showing, plans) { showing.projected(plans) }
    val mapRooms = if (destination == null) placed else listOf(destination)
    val free = mapRooms.flatMap { showing.copy(entrance = null).freeDoors(it) }
    val doors = if (overview) free + showing.joints(visible) else free
    val joint = if (overview) showing.connections.find { it.anchor == selected?.ref } else null
    val hasPlan = !missing && layout.rooms.isNotEmpty()
    val pick: (Door) -> Unit = {
        if (destination == null) first = it else second = it
        error = null
    }
    val matches = if (start == null || joint != null) emptyList() else available.filter {
        layout.freeDoors(it).any(start::fits)
    }
    val commit: (Layout) -> Unit = {
        close()
        model.changeLayout(it)
    }
    val detached = placed.filter { layout.canDetach(it.roomId) }
    val options = remember(join, adjustments, joint, plans) {
        when {
            join != null -> join.alignments(plans).filter { it.link == join.connections.lastOrNull() }
            joint != null -> adjustments.filter { it.link == joint }
            else -> adjustments
        }
    }
    val chooseAlignment = {
        if (options.size == 1) adjustment = options.first() else dialog = Picker.ALIGN
        before = false
        error = null
    }
    BackHandler { if (!ui.busy) back() }
    val isEntrance = selected != null && layout.entrance == selected.ref
    val canJoin = !choosingEntrance && matches.isNotEmpty()
    val entrance = free.find { it.ref == layout.entrance }
    val location = selected?.let { door ->
        showing.rooms.find { it.roomId == door.room.roomId }?.let(door::location)
    }
    val feedback = error ?: ui.message?.takeIf { ui.failed } ?: ui.listenerError ?: ui.remoteUpdate
    val title = when {
        stale -> "Planimetria"
        !hasPlan -> if (plans.isEmpty()) "Pubblica una stanza" else "Prima stanza"
        alignment != null -> "Allinea le pareti"
        join != null -> "Verifica il collegamento"
        joint != null -> "Porta in comune"
        destination != null -> "Collega a ${destination.roomName}"
        choosingEntrance || isEntrance -> "Ingresso di casa"
        changed && selected == null -> "Bozza sul telefono"
        else -> "Collega le stanze"
    }
    val subtitle = when {
        stale -> if (missing) "Una stanza non è più disponibile." else "La pianta condivisa è cambiata."
        !hasPlan -> if (plans.isEmpty()) "Pubblica una stanza per iniziare." else "Scegli da dove iniziare"
        alignment != null && before -> "Scarto · ${alignment.label()}"
        alignment != null -> if (alignment.reset) "Posizione originale" else "Pareti allineate"
        join != null -> "${start!!.room.roomName} ↔ ${second!!.room.roomName}"
        joint != null -> joint.caption(visible)
        destination != null -> "${start!!.room.roomName} · ${location ?: "Scegli l’altra porta"}"
        selected != null -> "${selected.room.roomName} · $location"
        choosingEntrance -> "Tocca la porta che dà sull’esterno"
        changed -> "Salva per condividerla con gli altri membri."
        ui.message?.startsWith("Planimetria salvata") == true -> "Planimetria salvata"
        doors.isNotEmpty() -> "Scegli una porta sulla pianta"
        else -> "Nessuna porta libera"
    }
    val markLabel = if (layout.entrance == null) "Imposta come ingresso" else "Sposta qui l’ingresso"
    val mark = { if (selected != null) commit(layout.withEntrance(selected)) }
    val canPreview = destination != null && selected != null && start != null && start.fits(selected)
    val chooseRoom = {
        if (matches.size == 1) other = matches.first() else dialog = Picker.ROOMS
        error = null
    }
    val pickEntrance = {
        choosingEntrance = true
        first = entrance
        error = null
    }
    val suggestion = options.firstOrNull { !it.reset }
    val clearPick = {
        if (destination != null) second = null else first = null
        error = null
    }
    CasaSheet(middle = 306.dp, background = {
        Box(Modifier.fillMaxSize().editorGrid()) {
            if (hasPlan) {
                val picking = enabled && join == null && alignment == null
                val highlight = alignment?.link?.anchor ?: join?.connections?.lastOrNull()?.anchor
                val markers = if (picking) doors else showing.joints(visible).filter { it.ref == highlight }
                Box(Modifier.fillMaxSize().padding(top = 72.dp, bottom = 16.dp)) {
                    ConnectionMap(showing, visible, markers, highlight ?: selected?.ref, alignment, if (picking) pick else null)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                CasaCircle("Indietro", Icons.AutoMirrored.Filled.ArrowBack, back, enabled = !ui.busy)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (alignment != null) {
                        EditorPill("Ripristina", UndoIcon, enabled = enabled && !before) { before = true }
                    } else {
                        if (hasPlan && (overview || join != null)) {
                            EditorView3D(showing.rooms, visible, detail.name, null, !ui.busy)
                        }
                        val hasActions = doors.isNotEmpty() || (overview && (adjustments.isNotEmpty() ||
                            detached.isNotEmpty() || (placed.size == 1 && available.isNotEmpty())))
                        if (join == null && (changed || (enabled && hasActions))) {
                            EditorMenu("Opzioni planimetria", !ui.busy, floating = true) { dismiss ->
                                if (enabled && doors.isNotEmpty()) {
                                    EditorMenuItem("Elenco porte", dismiss) { dialog = Picker.DOORS }
                                }
                                if (enabled && overview) {
                                    if (free.isNotEmpty()) EditorMenuItem("Ingresso di casa", dismiss, action = pickEntrance)
                                    if (options.isNotEmpty()) EditorMenuItem("Allinea pareti", dismiss, action = chooseAlignment)
                                    if (placed.size == 1 && available.isNotEmpty()) EditorMenuItem("Cambia stanza iniziale", dismiss) {
                                        dialog = Picker.FIRST
                                    }
                                    if (detached.isNotEmpty()) EditorMenuItem("Scollega stanza", dismiss) {
                                        dialog = Picker.DETACH
                                    }
                                    val last = layout.connections.lastOrNull()
                                    if (changed && last != null && last !in detail.layout?.connections.orEmpty() &&
                                        layout.canDetach(last.toRoomId)) {
                                        EditorMenuItem("Annulla ultimo collegamento", dismiss) {
                                            commit(layout.detach(last.toRoomId, plans))
                                        }
                                    }
                                }
                                if (changed && enabled) EditorMenuItem("Salva planimetria", dismiss, action = model::saveLayout)
                                if (changed) EditorMenuItem("Ripristina ultima versione", dismiss, destructive = true) {
                                    dialog = Picker.RESET
                                }
                            }
                        }
                    }
                }
            }
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter))
        }
    }, header = {
        SheetHeading(title, feedback ?: subtitle, feedback != null || stale) {
            if (selected != null && alignment == null && join == null) {
                SheetIcon("Deseleziona porta", Icons.Default.Close, !ui.busy, clearPick)
            }
        }
    }, actions = {
        val wide = Modifier.weight(1f)
        when {
            stale && (ui.conflict || !changed) -> CasaButton("Aggiorna edificio", model::refresh, wide, !ui.busy)
            stale -> CasaButton("Ripristina ultima versione", { dialog = Picker.RESET }, wide, !ui.busy)
            !hasPlan && plans.isEmpty() -> CasaButton("Torna alle stanze", exit, wide, !ui.busy)
            !hasPlan -> CasaButton("Scegli la stanza", { dialog = Picker.FIRST }, wide, enabled)
            alignment != null -> {
                val label = when {
                    join != null -> "Collega stanze"
                    alignment.reset -> "Ripristina posizione"
                    else -> "Applica allineamento"
                }
                CasaButton(label, { commit(showing) }, wide, enabled && (!before || join != null), Icons.Default.Check)
            }
            join != null -> CasaButton("Collega stanze", { commit(join) }, wide, enabled, Icons.Default.Check)
            joint != null && options.isNotEmpty() -> CasaButton("Allinea le pareti", chooseAlignment, wide, enabled, MoveIcon)
            joint != null -> CasaButton("Fine", clearPick, wide, !ui.busy, Icons.Default.Check)
            destination != null -> CasaButton("Verifica allineamento", {
                runCatching { layout.snap(start!!, second!!, plans) }
                    .onSuccess { preview = it }
                    .onFailure { error = it.message }
            }, wide, enabled && canPreview, Icons.AutoMirrored.Filled.ArrowForward)
            isEntrance -> CasaButton("Rimuovi ingresso", { commit(layout.withEntrance(null)) }, wide, enabled)
            canJoin -> CasaButton(if (matches.size == 1) "Collega a ${matches.first().roomName}"
                else "Scegli la stanza", chooseRoom, wide, enabled, Icons.AutoMirrored.Filled.ArrowForward)
            selected != null && (choosingEntrance || layout.entrance == null) -> CasaButton(markLabel, mark, wide, enabled, Icons.Default.Home)
            choosingEntrance -> CasaButton("Scegli una porta", { dialog = Picker.DOORS }, wide, enabled, DoorIcon)
            changed -> CasaButton("Salva planimetria", model::saveLayout, wide, enabled, Icons.Default.Check)
            doors.isNotEmpty() -> CasaButton("Scegli una porta", { dialog = Picker.DOORS }, wide, enabled, DoorIcon)
            placed.size == 1 && available.isNotEmpty() -> CasaButton("Cambia stanza iniziale", { dialog = Picker.FIRST }, wide, enabled)
            else -> CasaButton("Torna alle stanze", exit, wide, !ui.busy)
        }
    }, content = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                stale -> Unit
                !hasPlan -> {
                    for (room in plans) PlanRoomChoice(room, enabled) { commit(layout.first(room)) }
                    if (detail.rooms.any { !it.confirmed && it.authorUid == ui.uid })
                        Text("Per aggiungere una bozza, aprila e scegli Pubblica.")
                }
                alignment != null -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(MoveIcon, null, Modifier.size(24.dp))
                        Column(Modifier.weight(1f)) {
                            Text(alignment.side, fontWeight = FontWeight.SemiBold)
                            Text("Adatta la posizione della porta", style = MaterialTheme.typography.editorMetric)
                        }
                        Switch(checked = !before, onCheckedChange = { before = !it }, enabled = enabled)
                    }
                    if (options.size > 1) EditorAction("Altre pareti", { dialog = Picker.ALIGN }, Modifier.fillMaxWidth(), enabled)
                }
                join != null -> {
                    if (options.isNotEmpty()) EditorAction("Allinea le pareti", chooseAlignment, Modifier.fillMaxWidth(), enabled, icon = MoveIcon)
                    EditorAction("Cambia porta", back, Modifier.fillMaxWidth(), enabled)
                }
                joint != null -> Text("Le stanze sono collegate.")
                destination != null -> {
                    val width = number(start!!.opening.widthM)
                    if (selected != null && !canPreview) Text("Scegli una porta larga $width m, con 2 cm di tolleranza.")
                    else PlanRow(destination.roomName, location ?: "Porta da $width m", DoorIcon, enabled) { dialog = Picker.DOORS }
                }
                isEntrance -> Text("Questa porta dà sull’esterno.")
                selected != null -> {
                    if (canJoin) {
                        PlanRow(if (matches.size == 1) matches.first().roomName else "Stanze disponibili",
                            "Porte compatibili", DoorIcon, enabled, chooseRoom)
                        EditorAction(markLabel, mark, Modifier.fillMaxWidth(), enabled, icon = Icons.Default.Home)
                    } else if (!choosingEntrance) {
                        Text(if (available.isEmpty()) "Per collegarla, pubblica un’altra stanza."
                            else "Nessuna porta compatibile (±2 cm).")
                        if (layout.entrance != null) EditorAction(markLabel, mark, Modifier.fillMaxWidth(), enabled)
                    }
                }
                choosingEntrance -> PlanRow("Porte esterne", "Scegli dall’elenco", DoorIcon, enabled) { dialog = Picker.DOORS }
                else -> {
                    if (free.isNotEmpty()) {
                        PlanRow("Ingresso di casa", entrance?.description() ?: "Scegli la porta esterna",
                            Icons.Default.Home, enabled, pickEntrance)
                    }
                    if (suggestion != null) {
                        PlanRow("Allinea le pareti", suggestion.label(), MoveIcon, enabled, chooseAlignment)
                    }
                    if (doors.isEmpty() && placed.size == 1 && available.isNotEmpty()) {
                        EditorAction("Cambia stanza iniziale", { dialog = Picker.FIRST }, Modifier.fillMaxWidth(), enabled)
                    }
                }
            }
        }
    })
    when (dialog) {
        Picker.DOORS -> PlanChoices("Porte sulla pianta", close) {
            for (door in doors) OutlinedButton({ close(); pick(door) }, Modifier.fillMaxWidth()) {
                Text(door.caption(showing.connections, visible))
            }
        }
        Picker.ROOMS -> PlanChoices("Quale stanza comunica qui?", close) {
            for (room in matches) PlanRoomChoice(room, enabled) { close(); other = room }
        }
        Picker.FIRST -> PlanChoices(if (hasPlan) "Cambia stanza iniziale" else "Prima stanza", close) {
            for (room in if (hasPlan) available else plans) PlanRoomChoice(room, enabled) {
                commit(if (hasPlan) layout.replaceFirst(room) else layout.first(room))
            }
        }
        Picker.DETACH -> PlanChoices("Scollega stanza", close) {
            Text("La stanza rimane nell’elenco. Puoi ricollegarla da un’altra porta.")
            if (detached.size < placed.size) Text("Prima scollega le stanze alle estremità.")
            for (room in detached) PlanRoomChoice(room, enabled) { commit(layout.detach(room.roomId, plans)) }
        }
        Picker.ALIGN -> PlanChoices("Allinea pareti", close) {
            for (a in options) OutlinedButton({ close(); adjustment = a; before = false }, Modifier.fillMaxWidth()) {
                Text("${a.room} · ${a.label()}")
            }
        }
        Picker.RESET -> AlertDialog(onDismissRequest = close, title = { Text("Eliminare la bozza 2D?") },
            text = { Text("Tornerai all’ultima pianta scaricata. Perderai le modifiche locali.") },
            confirmButton = { TextButton({ close(); model.restoreLayout() }) { Text("Ripristina") } },
            dismissButton = { TextButton(close) { Text("Annulla") } })
        null -> Unit
    }
}

private fun WallAlignment.label() = "$side · ${String.format(java.util.Locale.ITALY, "%.1f", shiftM * 100)} cm"

@Composable
private fun PlanRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                    enabled: Boolean, action: () -> Unit) {
    Surface(action, Modifier.fillMaxWidth(), enabled = enabled) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = CircleShape, color = Color(0xFFF1F1F1)) {
                Icon(icon, null, Modifier.padding(12.dp).size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.editorMetric, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun PlanRoomChoice(room: Floorplan, enabled: Boolean, action: () -> Unit) {
    OutlinedCard(action, Modifier.fillMaxWidth(), enabled = enabled) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            RoomThumbnail(room)
            Column(Modifier.weight(1f)) {
                Text(room.roomName, style = MaterialTheme.typography.titleMedium)
                Text("${number(room.geometry.widthM)} × ${number(room.geometry.depthM)} m",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PlanChoices(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            content()
        }
    }, confirmButton = { TextButton(close) { Text("Annulla") } })
}
