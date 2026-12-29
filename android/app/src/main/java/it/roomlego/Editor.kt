package it.roomlego

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private enum class Panel { LIST, DIMENSIONS, OPENING, ITEM, DUPLICATES, DELETE, CLEAR, PUBLISH, EXIT, ARCHIVE, DETAILS }

private data class EditStep(val plan: Floorplan, val selected: PlanElement?, val removed: List<Furniture>)
private val planSaver = Saver<Floorplan, String>(
    save = { json.toJson(it) },
    restore = { json.fromJson(it, Floorplan::class.java) }
)

@Composable
fun Editor(ui: Ui, model: RoomModel, back: () -> Unit) {
    val room = ui.room!!
    val editable = !room.confirmed && room.authorUid == ui.uid
    val enabled = editable && !ui.busy
    var plan by rememberSaveable(room.requestId, stateSaver = planSaver) { mutableStateOf(room) }
    var selected by remember { mutableStateOf<PlanElement?>(null) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    val history = remember { mutableStateListOf<EditStep>() }
    var removed by remember { mutableStateOf(emptyList<Furniture>()) }
    val invalid = remember(plan) { plan.invalidTargets() }
    val duplicates = remember(plan.furniture) { if (editable) furnitureDuplicates(plan.furniture) else emptyList() }
    val preview = remember(plan) {
        if (editable) runCatching {
            plan.edited(plan.geometry.widthM, plan.geometry.depthM, plan.openings)
        }.getOrNull() else plan
    }
    val colors = MaterialTheme.colorScheme
    fun select(target: PlanElement?) {
        selected = target
        issue = null
        panel = null
    }
    fun change(updated: Floorplan, target: PlanElement?, hidden: List<Furniture> = removed) {
        if (!enabled) return
        if (plan != updated || hidden != removed) {
            if (history.size >= 24) history.removeAt(0)
            history.add(EditStep(plan, selected, removed))
            plan = updated
            removed = hidden
        }
        select(target)
    }
    fun leave() {
        if (!ui.busy) {
            if (plan != room) panel = Panel.EXIT else back()
        }
    }
    BackHandler { leave() }
    val status = when {
        room.confirmed -> "Sola lettura · v${room.version}"
        !editable -> "Sola lettura · Altro membro"
        ui.conflict -> "Conflitto · Ricarica dal Cloud"
        room.syncStatus == "PENDING_SYNC" -> "In attesa del Cloud"
        plan != room -> "Modifiche da salvare"
        else -> "Proposta · v0"
    }
    Column(Modifier.fillMaxSize().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(::leave, enabled = !ui.busy, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("‹ Indietro")
            }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(room.roomName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge)
                Text(status, style = MaterialTheme.typography.labelMedium,
                    color = if (ui.conflict) colors.error else colors.primary)
            }
            TextButton({ panel = Panel.DETAILS }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("Dettagli")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({ panel = Panel.LIST }, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                Text("Elenco")
            }
            if (editable) {
                OutlinedButton({ panel = Panel.DIMENSIONS }, Modifier.weight(1f), enabled = enabled,
                    contentPadding = PaddingValues(4.dp)) { Text("Stanza") }
            }
            Box(Modifier.weight(1f)) {
                View3DButton(listOf(Placement(plan.roomId)), listOf(plan), room.roomName)
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            EditorCanvas(plan, selected, enabled, invalid, ::select, { next, target -> change(next, target) },
                { issue = it })
        }
        val target = selected
        val hint = when {
            issue != null -> issue
            target in invalid -> "Fuori misura o sovrapposto. Correggi con Misure."
            invalid.isNotEmpty() -> "Controlla gli elementi in rosso nell’elenco prima di salvare."
            ui.conflict && plan != room -> "Salva le modifiche locali prima di ricaricare."
            ui.conflict -> ui.message
            ui.remoteUpdate != null -> ui.remoteUpdate
            ui.message != null && target == null && plan == room -> ui.message
            editable && room.syncStatus == "PENDING_SYNC" -> "Salva e aggiorna l’edificio prima di pubblicare."
            target is PlanElement.Item && plan.item(target).needsReview -> "Controlla la posizione e le eventuali sovrapposizioni."
            target is PlanElement.Aperture && plan.opening(target).needsReview -> "Controlla la posizione e le eventuali sovrapposizioni."
            target != null && target !is PlanElement.Wall && editable -> "Trascina per spostare · Misure per la precisione"
            target == null && editable -> "Tocca una parete per aggiungere un elemento."
            else -> null
        }
        // Mantiene ferma la pianta quando cambia la selezione durante un trascinamento.
        Text(hint.orEmpty(), color = if (issue != null || invalid.isNotEmpty() || ui.conflict) colors.error else colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(target?.let { plan.label(it) } ?: "${number(plan.geometry.areaM2)} m²",
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val details = when (target) {
                    null -> plan.objectCounts()
                    is PlanElement.Wall -> "${number(plan.geometry.length(target.id))} m"
                    is PlanElement.Item -> "Centro ${number(plan.centerOf(target))} m"
                    is PlanElement.Aperture -> "Larghezza ${number(plan.opening(target).widthM)} m"
                }
                Text(details, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (editable) {
                TextButton({
                    val last = history.removeAt(history.lastIndex)
                    plan = last.plan
                    removed = last.removed
                    select(last.selected)
                }, enabled = enabled && history.isNotEmpty(), contentPadding = PaddingValues(6.dp)) {
                    Text("Annulla")
                }
                if (target != null) {
                    TextButton({ select(null) }, contentPadding = PaddingValues(6.dp)) { Text("Chiudi") }
                }
            }
        }
        if (editable) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                when (target) {
                    is PlanElement.Wall -> {
                        for (type in listOf("door", "window")) {
                            val name = if (type == "door") "Porta" else "Finestra"
                            FilledTonalButton({
                                val opening = plan.insertOpening(target.id, type)
                                if (opening == null) {
                                    issue = "Spazio insufficiente per $name. Verifica le misure."
                                } else change(plan.replace(opening), PlanElement.Aperture(opening.id))
                            }, Modifier.weight(1f), enabled = enabled, contentPadding = PaddingValues(4.dp)) {
                                Text("+ $name")
                            }
                        }
                        FilledTonalButton({ panel = Panel.ITEM }, Modifier.weight(1f), enabled = enabled,
                            contentPadding = PaddingValues(4.dp)) { Text("+ Arredo") }
                    }
                    null -> {
                        if (duplicates.isNotEmpty()) {
                            FilledTonalButton({ panel = Panel.DUPLICATES }, Modifier.weight(1f), enabled = enabled,
                                contentPadding = PaddingValues(4.dp)) { Text("Doppioni · ${duplicates.size}") }
                        } else if (removed.isEmpty()) {
                            TextButton({ panel = Panel.LIST }, Modifier.weight(1f), enabled = enabled) {
                                Text("Scegli parete")
                            }
                        }
                        if (removed.isNotEmpty()) {
                            TextButton({
                                change(plan.copy(furniture = plan.furniture + removed), null, emptyList())
                            }, Modifier.weight(1f), enabled = enabled, contentPadding = PaddingValues(4.dp)) {
                                Text("Ripristina doppioni")
                            }
                        }
                    }
                    else -> {
                        FilledTonalButton({ panel = if (target is PlanElement.Item) Panel.ITEM else Panel.OPENING },
                            Modifier.weight(1f), enabled = enabled) { Text("Misure") }
                        TextButton({ panel = Panel.DELETE }, Modifier.weight(1f), enabled = enabled) {
                            Text("Elimina", color = colors.error)
                        }
                    }
                }
            }
            if (ui.conflict) {
                OutlinedButton({ model.refresh() }, Modifier.fillMaxWidth(), enabled = enabled && plan == room) {
                    Text("Ricarica dal Cloud")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ model.saveRoom(preview!!, false) }, Modifier.weight(1f),
                    enabled = enabled && preview != null) { Text("Salva") }
                Button({ panel = Panel.PUBLISH }, Modifier.weight(1f),
                    enabled = enabled && preview != null && room.syncStatus == "SYNCED" && !ui.conflict) {
                    Text("Pubblica")
                }
            }
        } else if (ui.archivedEdit != null) {
            OutlinedButton({ panel = Panel.ARCHIVE }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                Text("Confronta bozza locale")
            }
        }
    }

    val close = { panel = null }
    when (panel) {
        Panel.LIST -> ElementList(plan, selected, invalid, editable, duplicates.size, close, ::select,
            { panel = Panel.DUPLICATES }, { panel = Panel.CLEAR })
        Panel.DIMENSIONS -> RoomDimensions(plan, close) { next ->
            change(next, selected, removed.map { it.rebase(plan.geometry, next.geometry) })
        }
        Panel.OPENING -> OpeningDialog(plan, plan.opening(selected as PlanElement.Aperture), close) {
            change(plan.replace(it), PlanElement.Aperture(it.id))
        }
        Panel.ITEM -> {
            val current = (selected as? PlanElement.Item)?.let { plan.item(it) }
            val id = current?.id ?: generateSequence(1) { it + 1 }.map { "F$it" }
                .first { candidate -> (plan.furniture + removed).none { it.id == candidate } }
            FurnitureDialog(plan.geometry, current, plan.wallOf(selected!!), id, close) {
                change(plan.replace(it), PlanElement.Item(it.id))
            }
        }
        Panel.DUPLICATES -> DuplicateReview(plan.geometry, duplicates, close) { ids ->
            val batch = plan.furniture.filter { it.id in ids }
            change(plan.copy(furniture = plan.furniture - batch.toSet()), null, removed + batch)
        }
        Panel.DELETE -> Confirm("Eliminare ${plan.label(selected!!).lowercase()}?",
            "Puoi annullare la rimozione prima di salvare.", "Elimina", close) {
            val next = when (val item = selected) {
                is PlanElement.Aperture -> plan.copy(openings = plan.openings.filterNot { it.id == item.id })
                is PlanElement.Item -> plan.copy(furniture = plan.furniture.filterNot { it.id == item.id })
                else -> plan
            }
            change(next, null)
        }
        Panel.CLEAR -> Confirm("Rimuovere tutte le aperture?", "Puoi annullare questa operazione.",
            "Rimuovi", close) { change(plan.copy(openings = emptyList()), null) }
        Panel.PUBLISH -> Confirm("Pubblicare ${room.roomName}?",
            "La stanza sarà visibile ai membri dell’edificio. La versione 1 sarà definitiva e in sola lettura anche per te.",
            "Pubblica v1", close) {
            close()
            model.saveRoom(preview!!, true)
        }
        Panel.EXIT -> Confirm("Uscire senza salvare?", "Le modifiche successive all’ultimo salvataggio andranno perse.",
            "Esci", close, back)
        Panel.ARCHIVE -> ui.archivedEdit?.let { local ->
            AlertDialog(onDismissRequest = close, title = { Text("Bozza locale") }, text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Plan(listOf(Placement(local.roomId)), listOf(local))
                    Text("${number(local.geometry.widthM)} × ${number(local.geometry.depthM)} m")
                    Text("${local.openings.size} aperture · ${local.furniture.size} arredi")
                }
            }, confirmButton = { TextButton(close) { Text("Conserva") } },
                dismissButton = { TextButton({ close(); model.discardArchivedEdit() }) { Text("Elimina bozza") } })
        }
        Panel.DETAILS -> AlertDialog(onDismissRequest = close, title = { Text(room.roomName) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(status)
                Text("Porte in verde · Finestre in azzurro")
                Text("Pizzica per ingrandire. Usa due dita per spostare la pianta.")
                if (editable) Text("Tocca una parete per aggiungere un elemento. Seleziona un oggetto e apri Misure per regolarlo. Usa Stanza per cambiare le quote della stanza.")
                ui.message?.let { Text(it) }
                ui.remoteUpdate?.let { Text(it) }
                if (room.telemetry != null) {
                    HorizontalDivider()
                    for (line in room.reconstructionSummary()) Text(line)
                }
            }
        }, confirmButton = { TextButton(close) { Text("Chiudi") } })
        null -> Unit
    }
}

@Composable
private fun Confirm(title: String, description: String, action: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(description) },
        confirmButton = { Button(confirm) { Text(action) } }, dismissButton = { TextButton(close) { Text("Annulla") } })
}
