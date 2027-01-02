package it.roomlego

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity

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
    val showing = when {
        alignment != null -> if (before) layout else alignment.layout
        join != null -> join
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
    val chooseAlignment = {
        if (adjustments.size == 1) adjustment = adjustments.first() else dialog = Picker.ALIGN
    }
    BackHandler { if (!ui.busy) back() }
    val title = when {
        alignment != null -> "Allinea pareti"
        join != null -> "Anteprima"
        destination != null -> "Porta in comune"
        choosingEntrance -> "Ingresso di casa"
        else -> "Planimetria"
    }
    val subtitle = when {
        !hasPlan -> detail.name
        destination != null && join == null -> destination.roomName
        else -> number(showing.totalAreaM2) + " m² · " +
            if (showing.rooms.size == 1) "1 stanza" else "${showing.rooms.size} stanze"
    }
    EditorHeader(title, subtitle, "Indietro", back, enabled = !ui.busy) {
        if (hasPlan && (overview || join != null || alignment != null)) {
            EditorView3D(showing.rooms, visible, detail.name, null, !ui.busy)
        }
        val hasActions = doors.isNotEmpty() || (overview && (adjustments.isNotEmpty() ||
            detached.isNotEmpty() || (placed.size == 1 && available.isNotEmpty())))
        if (join == null && alignment == null && (changed || (enabled && hasActions))) EditorMenu("Opzioni planimetria", !ui.busy) { dismiss ->
            if (enabled && doors.isNotEmpty()) {
                EditorMenuItem("Elenco porte", dismiss) { dialog = Picker.DOORS }
            }
            if (enabled && overview) {
                if (free.isNotEmpty()) EditorMenuItem("Ingresso di casa", dismiss) {
                    choosingEntrance = true
                    first = doors.find { it.ref == layout.entrance }
                }
                if (adjustments.isNotEmpty()) EditorMenuItem("Allinea pareti", dismiss) {
                    first = null
                    chooseAlignment()
                }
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
            if (changed) EditorMenuItem("Ripristina ultima versione", dismiss, destructive = true) {
                dialog = Picker.RESET
            }
        }
    }
    if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (!hasPlan && !stale) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (plans.isEmpty()) "Pubblica una stanza per iniziare." else "Quale stanza vuoi posare per prima?",
                style = MaterialTheme.typography.titleLarge)
            if (plans.isEmpty()) TextButton(exit) { Text("Torna alle stanze") }
            for (room in plans) PlanRoomChoice(room, enabled) { commit(layout.first(room)) }
            if (detail.rooms.any { !it.confirmed && it.authorUid == ui.uid })
                Text("Per aggiungere una bozza, aprila e scegli Pubblica.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (ui.failed) Text(ui.message.orEmpty(), color = MaterialTheme.colorScheme.error)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Reserve the same space while picking. The door under a finger must not move.
        val panelHeight = minOf(maxHeight * 0.48f, 160.dp + 40.dp * LocalDensity.current.fontScale)
        val panelScroll = rememberScrollState()
        LaunchedEffect(selected, alignment, join, destination, error, ui.failed) { panelScroll.scrollTo(0) }
        Column(Modifier.fillMaxSize().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (hasPlan) {
                val picking = enabled && join == null && alignment == null
                val highlight = alignment?.link?.anchor ?: join?.connections?.lastOrNull()?.anchor
                val markers = if (picking) doors else showing.joints(visible).filter { it.ref == highlight }
                Plan(showing.rooms, visible, Modifier.fillMaxWidth().weight(1f), showing.connections,
                    doors = markers, selected = highlight ?: selected?.ref,
                    entrance = showing.entrance, onPick = if (picking) pick else null)
            }
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface) {
                val size = if (hasPlan) Modifier.height(panelHeight) else Modifier.heightIn(max = this@BoxWithConstraints.maxHeight)
                Column(size.verticalScroll(panelScroll).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                    val feedback = error ?: ui.message?.takeIf { ui.failed } ?: ui.listenerError ?: ui.remoteUpdate
                    if (!feedback.isNullOrBlank()) Text(feedback, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    when {
                        stale -> {
                            Text(if (missing) "Una stanza non è più disponibile." else "La pianta condivisa è cambiata.")
                            if (ui.conflict || !changed) PrimaryPlanAction("Aggiorna edificio", !ui.busy, model::refresh)
                            else PrimaryPlanAction("Ripristina ultima versione", !ui.busy) { dialog = Picker.RESET }
                        }
                        alignment != null -> {
                            PlanCaption(alignment.room, alignment.label())
                            TextButton({ before = !before }) {
                                Text(if (before) "Mostra modifica" else "Mostra originale")
                            }
                            PrimaryPlanAction(if (alignment.reset) "Ripristina posizione" else "Applica allineamento",
                                enabled && !before) { commit(alignment.layout) }
                        }
                        join != null -> {
                            PlanCaption("Le stanze combaciano?", "${start!!.room.roomName} · ${start.opening.id} ↔ " +
                                "${second!!.room.roomName} · ${second!!.opening.id}")
                            PrimaryPlanAction("Collega", enabled) { commit(join) }
                            TextButton(back, Modifier.align(Alignment.CenterHorizontally)) { Text("Cambia porta") }
                        }
                        joint != null -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    PlanCaption("Porta in comune", joint.caption(visible))
                                }
                                EditorIcon(Icons.Default.Close, "Deseleziona porta", !ui.busy) { back() }
                            }
                            val fixes = adjustments.filter { it.link == joint }
                            if (fixes.isNotEmpty()) TextButton({
                                if (fixes.size == 1) adjustment = fixes.single() else dialog = Picker.ALIGN
                            }) { Text(if (fixes.singleOrNull()?.reset == true) "Rivedi allineamento" else "Allinea pareti") }
                        }
                        selected != null -> {
                            val isEntrance = layout.entrance == selected.ref
                            val p = showing.rooms.first { it.roomId == selected.room.roomId }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    PlanCaption(if (isEntrance) "Ingresso di casa" else
                                        "${selected.room.roomName} · ${selected.opening.id}", selected.location(p))
                                }
                                EditorIcon(Icons.Default.Close, "Deseleziona porta", !ui.busy) { back() }
                            }
                            when {
                                destination != null -> {
                                    if (!start!!.fits(selected)) {
                                        Text("Scegli una porta larga ${number(start.opening.widthM)} m, con 2 cm di tolleranza.")
                                    } else PrimaryPlanAction("Vedi anteprima", enabled) {
                                        runCatching { layout.snap(start, selected, plans) }
                                            .onSuccess { preview = it }
                                            .onFailure { error = it.message }
                                    }
                                }
                                isEntrance -> {
                                    Text("Questa porta dà sull’esterno.")
                                    TextButton({ commit(layout.withEntrance(null)) }, enabled = enabled) {
                                        Text("Rimuovi indicazione ingresso")
                                    }
                                }
                                else -> {
                                    val canJoin = !choosingEntrance && matches.isNotEmpty()
                                    val mark = { commit(layout.withEntrance(selected)) }
                                    val markLabel = if (layout.entrance == null) "Segna come ingresso" else "Sposta qui l’ingresso"
                                    if (canJoin) {
                                        PrimaryPlanAction(if (matches.size == 1) "Collega a ${matches.first().roomName}"
                                            else "Scegli la stanza da collegare", enabled) {
                                            if (matches.size == 1) other = matches.first() else dialog = Picker.ROOMS
                                        }
                                        if (layout.entrance == null) {
                                            TextButton(mark, Modifier.align(Alignment.CenterHorizontally), enabled) { Text(markLabel) }
                                        }
                                    } else {
                                        if (!choosingEntrance && (available.isNotEmpty() || layout.entrance != null))
                                            Text(if (available.isEmpty())
                                            "Per collegarla, pubblica un’altra stanza."
                                            else "Nessuna porta compatibile (±2 cm).",
                                            style = MaterialTheme.typography.bodyMedium)
                                        if (choosingEntrance || layout.entrance == null) {
                                            PrimaryPlanAction(markLabel, enabled, mark)
                                        }
                                    }
                                }
                            }
                        }
                        destination != null -> PlanCaption("Dov’è l’altra porta?",
                            "Tocca la porta di «${destination.roomName}» che comunica con «${start!!.room.roomName}».")
                        choosingEntrance -> PlanCaption("Qual è l’ingresso di casa?", "Tocca la porta che dà sull’esterno.")
                        else -> {
                            val suggestion = adjustments.firstOrNull { !it.reset }
                            if (changed) {
                                PlanCaption("Bozza sul telefono", "Salva per condividerla con gli altri membri.")
                                PrimaryPlanAction("Salva planimetria", enabled, model::saveLayout)
                            } else {
                                val hint = when {
                                    doors.isNotEmpty() -> "Tocca una porta sulla pianta"
                                    placed.size == 1 && available.isNotEmpty() -> "Questa stanza non ha porte libere"
                                    else -> "Nessuna porta libera"
                                }
                                PlanCaption(hint, when {
                                    ui.message?.startsWith("Planimetria salvata") == true -> "Planimetria salvata"
                                    layout.entrance != null -> "La casetta indica l’ingresso."
                                    free.isNotEmpty() -> "Collega una stanza o indica l’ingresso."
                                    doors.isNotEmpty() -> "Controlla le porte in comune."
                                    else -> "Apri ⋮ per gestire le stanze."
                                })
                            }
                            if (suggestion != null) {
                                TextButton({ if (adjustments.size == 1) adjustment = suggestion else dialog = Picker.ALIGN },
                                    enabled = enabled) {
                                    Text(if (adjustments.size == 1) "Allinea ${suggestion.label().lowercase()}" else "Allinea pareti")
                                }
                            } else if (doors.isEmpty() && placed.size == 1 && available.isNotEmpty()) {
                                TextButton({ dialog = Picker.FIRST }, enabled = enabled) { Text("Cambia stanza iniziale") }
                            }
                        }
                    }
                }
            }
        }
    }
    when (dialog) {
        Picker.DOORS -> PlanChoices("Porte sulla pianta", close) {
            for (door in doors) OutlinedButton({ close(); pick(door) }, Modifier.fillMaxWidth()) {
                Text(door.caption(showing.connections, visible))
            }
        }
        Picker.ROOMS -> PlanChoices("Quale stanza comunica qui?", close) {
            for (room in matches) PlanRoomChoice(room, enabled) { close(); other = room }
        }
        Picker.FIRST -> PlanChoices("Cambia stanza iniziale", close) {
            for (room in available) PlanRoomChoice(room, enabled) { commit(layout.replaceFirst(room)) }
        }
        Picker.DETACH -> PlanChoices("Scollega stanza", close) {
            Text("La stanza rimane nell’elenco. Puoi ricollegarla da un’altra porta.")
            if (detached.size < placed.size) Text("Prima scollega le stanze alle estremità.")
            for (room in detached) PlanRoomChoice(room, enabled) { commit(layout.detach(room.roomId, plans)) }
        }
        Picker.ALIGN -> PlanChoices("Allinea pareti", close) {
            for (a in adjustments.filter { joint == null || it.link == joint }) OutlinedButton({ close(); adjustment = a }, Modifier.fillMaxWidth()) {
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
private fun PlanCaption(heading: String, description: String) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(heading, style = MaterialTheme.typography.titleMedium)
        Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PrimaryPlanAction(label: String, enabled: Boolean, action: () -> Unit) {
    Button(action, Modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled, shape = MaterialTheme.shapes.medium) {
        Text(label, textAlign = TextAlign.Center)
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
