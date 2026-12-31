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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

private enum class Panel { ADD, PHOTO, LIST, REVIEW, DIMENSIONS, OPENING, ITEM, DUPLICATES, DELETE, DELETE_BATCH, MOVE, CLEAR, CLEAR_FURNITURE, PUBLISH, EXIT, ARCHIVE, DETAILS }

internal data class EditStep(val plan: Floorplan, val selected: PlanElement?, val removed: List<Furniture>)
internal fun MutableList<EditStep>.record(step: EditStep) {
    if (size >= 24) removeAt(0)
    add(step)
}

private val planSaver = Saver<Floorplan, String>(
    save = { json.toJson(it) },
    restore = { json.fromJson(it, Floorplan::class.java) }
)

@Composable
fun Editor(ui: Ui, model: RoomModel, back: () -> Unit) {
    val room = ui.room!!
    val editable = !room.confirmed && room.authorUid == ui.uid
    val enabled = editable && !ui.busy
    var draft by rememberSaveable(room.requestId, stateSaver = planSaver) { mutableStateOf(room) }
    // Sync status may change while undo entries are still in memory.
    val plan = draft.copy(syncStatus = room.syncStatus)
    var openingsOnly by rememberSaveable(room.requestId) { mutableStateOf(false) }
    val visible = plan.visiblePlan(openingsOnly)
    val canMarkPhoto = editable && ui.captures.any { it.id == room.requestId && it.name != null }
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val inspectorHeight = with(LocalDensity.current) { windowHeight.toDp() * .40f }
    val dirty = plan != room
    var selected by remember { mutableStateOf<PlanElement?>(null) }
    var batch by remember(room.requestId, editable) { mutableStateOf<Set<PlanElement>?>(null) }
    var locate by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    val history = remember { mutableStateListOf<EditStep>() }
    var removed by remember { mutableStateOf(emptyList<Furniture>()) }
    val invalid = remember(plan) { plan.invalidTargets() }
    val checks = remember(plan, invalid, editable) { if (editable) plan.furnitureChecks(invalid) else emptyList() }
    val currentCheck = checks.firstOrNull { it.target == selected }
    val duplicates = remember(plan.furniture) { if (editable) furnitureDuplicates(plan.furniture) else emptyList() }
    val colors = MaterialTheme.colorScheme
    fun select(target: PlanElement?) {
        batch = null
        if (target is PlanElement.Item) openingsOnly = false
        selected = target
        if (ui.message != null) model.dismissEditorMessage()
        issue = null
        panel = null
    }
    fun locateItem(target: PlanElement.Item) {
        select(target)
        locate++
    }
    fun change(updated: Floorplan, target: PlanElement?, hidden: List<Furniture> = removed) {
        if (!enabled) return
        if (updated.furniture.isEmpty()) openingsOnly = false
        if (plan != updated || hidden != removed) {
            history.record(EditStep(plan, selected, removed))
            draft = updated
            removed = hidden
        }
        select(target)
    }
    fun undo() {
        if (!enabled || history.isEmpty()) return
        val last = history.removeAt(history.lastIndex)
        draft = last.plan
        removed = last.removed
        select(last.selected)
    }
    val group = BatchActions(
        items = batch,
        begin = {
            if (enabled) {
                val first = selected
                select(null)
                openingsOnly = false
                batch = emptySet<PlanElement>().toggleElement(first)
            }
        },
        toggle = { target -> if (enabled) batch = batch?.toggleElement(target) },
        finish = { batch = null },
        list = { panel = Panel.LIST },
        delete = { if (enabled && !batch.isNullOrEmpty()) panel = Panel.DELETE_BATCH }
    )
    fun leave() {
        if (batch != null) {
            group.finish()
            return
        }
        if (!ui.busy) {
            if (dirty) panel = Panel.EXIT else back()
        }
    }
    BackHandler { leave() }
    val status = when {
        room.confirmed -> "Sola lettura · v${room.version}"
        !editable -> "Sola lettura · Altro membro"
        ui.conflict -> "Conflitto · Ricarica dal Cloud"
        dirty -> "Modifiche da salvare"
        room.syncStatus == "PENDING_SYNC" -> "In attesa del Cloud"
        else -> "Proposta · v0"
    }
    Column(Modifier.fillMaxSize().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EditorHeader(room.roomName, status, "Indietro", ::leave, enabled = !ui.busy, warning = ui.conflict) {
            if (editable && batch == null) {
                EditorIcon(UndoIcon, "Annulla ultima modifica", enabled && history.isNotEmpty(), ::undo)
                EditorAction("Salva", { model.saveRoom(plan) }, Modifier.widthIn(min = 70.dp),
                    enabled, primary = dirty)
            } else if (!editable) {
                EditorIcon(Icons.Default.Info, "Dettagli") { panel = Panel.DETAILS }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (batch == null) {
                EditorAction("Elenco", { panel = Panel.LIST }, Modifier.weight(1f), icon = Icons.AutoMirrored.Filled.List)
                if (plan.furniture.isNotEmpty()) {
                    val filter = if (openingsOnly) "Solo aperture. Mostra gli arredi" else "Arredi visibili. Mostra solo le aperture"
                    EditorAction(if (openingsOnly) "Solo aperture" else "Arredi", {
                        select(null)
                        openingsOnly = !openingsOnly
                    }, Modifier.weight(1.1f).semantics { contentDescription = filter },
                        icon = if (openingsOnly) null else Icons.Default.Check)
                }
            }
            Box(Modifier.weight(1f)) {
                val edit = if (!editable) null else Edit3D(
                    plan, selected, enabled, dirty, history.isNotEmpty(), !openingsOnly,
                    message = ui.message, select = ::select, change = { next, target -> change(next, target) },
                    undo = ::undo, save = { model.saveRoom(plan) },
                    add = { select(null); panel = Panel.ADD },
                    list = { panel = Panel.LIST },
                    modify = { panel = if (selected is PlanElement.Item) Panel.ITEM else Panel.OPENING },
                    delete = { panel = Panel.DELETE }, move = { panel = Panel.MOVE }, batch = group
                )
                View3DButton(listOf(Placement(plan.roomId)), listOf(edit?.plan ?: visible), room.roomName, edit)
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            EditorCanvas(plan, selected, enabled, invalid, if (batch != null) group.toggle else ::select,
                { next, target -> change(next, target) }, { issue = it }, locate, openingsOnly, batch)
        }
        Surface(Modifier.fillMaxWidth().heightIn(max = inspectorHeight),
            color = colors.surface, shape = MaterialTheme.shapes.large) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) inspector@{
                if (batch != null) {
                    BatchControls(group, enabled)
                    return@inspector
                }
                val target = selected
                val hint = when {
                    ui.failed -> ui.message
                    issue != null -> issue
                    target in invalid -> "Fuori misura o sovrapposto. Correggi con Misure."
                    invalid.isNotEmpty() -> "Correggi gli elementi in rosso prima di pubblicare. Puoi salvare la bozza."
                    ui.conflict -> "Ricarica dal Cloud per verificare la versione."
                    ui.message != null -> ui.message
                    currentCheck?.overlap != null -> "Forte sovrapposizione con ${currentCheck.overlap.name} · Apri Verifica."
                    currentCheck?.item?.needsReview == true -> "Controlla la proposta in Verifica."
                    target is PlanElement.Aperture && plan.opening(target).needsReview -> "Controlla la posizione e le eventuali sovrapposizioni."
                    target is PlanElement.Item && editable -> "Trascina per spostare. La linea bianca indica il retro."
                    target is PlanElement.Aperture && editable -> "Trascina per spostare. Usa Misure per la precisione."
                    editable && room.syncStatus == "PENDING_SYNC" -> "In attesa del Cloud. Aggiorna stato per verificare."
                    ui.remoteUpdate != null -> ui.remoteUpdate
                    target == null && openingsOnly -> "Arredi nascosti anche in 3D. Salva e Pubblica includono tutti gli arredi."
                    target == null && editable -> "Tocca una parete o un oggetto per modificarlo. Pizzica per ingrandire."
                    else -> null
                }
                val warning = ui.failed || issue != null || invalid.isNotEmpty() || ui.conflict
                val details = when (target) {
                    null -> plan.objectCounts()
                    is PlanElement.Wall -> "${number(plan.geometry.length(target.id))} m"
                    is PlanElement.Item -> plan.item(target).let {
                        "X ${number(it.xM)} · Y ${number(it.yM)} m · ${it.angle}°"
                    }
                    is PlanElement.Aperture -> "Larghezza ${number(plan.opening(target).widthM)} m"
                }
                InspectorHeading(
                    target?.let { plan.label(it) } ?: "${number(plan.geometry.areaM2)} m²",
                    details, if (target != null) ({ select(null) }) else null
                ) {
                    if (editable && checks.isNotEmpty() && (target == null || currentCheck != null)) {
                        val count = checks.count { it.uncertain }
                        val label = if (currentCheck != null) "Verifica" else if (count > 0) "Arredi · $count" else "Arredi"
                        EditorAction(label, { panel = Panel.REVIEW }, enabled = enabled)
                    }
                }
                if (editable) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        when (target) {
                            is PlanElement.Wall -> OpeningButtons(enabled) { kind ->
                                val opening = plan.insertOpening(target.id, kind)
                                if (opening == null) issue = "Spazio insufficiente. Scegli un’altra parete."
                                else change(plan.replace(opening), PlanElement.Aperture(opening.id))
                            }
                            null -> {
                                EditorAction("Aggiungi", { panel = Panel.ADD }, Modifier.weight(1f),
                                    enabled, primary = true, icon = Icons.Default.Add)
                                EditorAction("Misure", { panel = Panel.DIMENSIONS }, Modifier.weight(1f), enabled)
                            }
                            is PlanElement.Item, is PlanElement.Aperture -> {
                                EditorAction("Sposta", { panel = Panel.MOVE }, Modifier.weight(1f), enabled, primary = true)
                                if (target is PlanElement.Item) {
                                    RotateAction(enabled) {
                                        val rotated = plan.item(target).turn(plan.geometry)
                                        if (rotated == null) issue = "Spazio insufficiente per ruotare."
                                        else change(plan.replace(rotated), target)
                                    }
                                } else if (canMarkPhoto) {
                                    EditorAction("Da foto", { panel = Panel.PHOTO }, Modifier.weight(1f), enabled)
                                }
                                EditorAction("Misure", {
                                    panel = if (target is PlanElement.Item) Panel.ITEM else Panel.OPENING
                                }, Modifier.weight(1f), enabled)
                            }
                        }
                        EditorMenu { dismiss ->
                            if (target is PlanElement.Item) {
                                EditorMenuItem("Duplica in fila", dismiss, enabled) {
                                    val copy = plan.duplicateAlongRow(plan.item(target), removed)
                                    if (copy == null) issue = "Serve spazio libero accanto all’arredo per duplicarlo."
                                    else change(plan.replace(copy), PlanElement.Item(copy.id))
                                }
                            }
                            if (target is PlanElement.Wall) {
                                EditorMenuItem("Aggiungi arredo", dismiss, enabled && plan.furniture.size + removed.size < 512) {
                                    panel = Panel.ITEM
                                }
                            } else if (plan.furniture.isNotEmpty() || plan.openings.isNotEmpty()) {
                                EditorMenuItem("Seleziona più", dismiss, enabled, action = group.begin)
                            }
                            if (target == null && removed.isNotEmpty()) {
                                EditorMenuItem("Ripristina doppioni", dismiss, enabled) {
                                    change(plan.copy(furniture = plan.furniture + removed), null, emptyList())
                                }
                            } else if (target == null && duplicates.isNotEmpty()) {
                                EditorMenuItem("Doppioni · ${duplicates.size}", dismiss, enabled) { panel = Panel.DUPLICATES }
                            }
                            if (target != null && target !is PlanElement.Wall) {
                                EditorMenuItem("Elimina", dismiss, enabled, destructive = true) { panel = Panel.DELETE }
                            }
                            HorizontalDivider()
                            EditorMenuItem("Dettagli", dismiss) { panel = Panel.DETAILS }
                            EditorMenuItem("Pubblica", dismiss,
                                enabled && invalid.isEmpty() && room.syncStatus == "SYNCED" && !ui.conflict) {
                                panel = Panel.PUBLISH
                            }
                        }
                    }
                    if (ui.conflict || room.syncStatus == "PENDING_SYNC") {
                        EditorAction(if (ui.conflict) "Ricarica dal Cloud" else "Aggiorna stato",
                            { model.refreshRoom(plan) }, Modifier.fillMaxWidth(), enabled)
                    }
                } else if (ui.archivedEdit != null) {
                    OutlinedButton({ panel = Panel.ARCHIVE }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                        Text("Confronta bozza locale")
                    }
                }
                if (hint != null) Text(hint, color = if (warning) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.editorMetric, minLines = 2)
                ui.listenerError?.let { Text(it, color = colors.error, style = MaterialTheme.typography.editorMetric) }
            }
        }
    }

    val close = { panel = null }
    when (panel) {
        Panel.ADD -> AlertDialog(
            onDismissRequest = close, title = { Text("Aggiungi alla pianta") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ panel = Panel.ITEM }, Modifier.fillMaxWidth(),
                        enabled = enabled && plan.furniture.size + removed.size < 512) { Text("+ Arredo") }
                    if (canMarkPhoto) FilledTonalButton({ panel = Panel.PHOTO }, Modifier.fillMaxWidth()) {
                        Text("Apertura da foto")
                    }
                    Text("Scegli una parete per aggiungere una porta o una finestra.")
                    for ((wall, name) in directions) {
                        OutlinedButton({ select(PlanElement.Wall(wall)) }, Modifier.fillMaxWidth()) {
                            Text("$name · ${number(plan.geometry.length(wall))} m")
                        }
                    }
                }
            },
            confirmButton = { TextButton(close) { Text("Chiudi") } }
        )
        Panel.PHOTO -> PhotoOpeningDialog(ui, plan, (selected as? PlanElement.Aperture)?.let(plan::opening), close) {
            change(plan.replace(it), PlanElement.Aperture(it.id))
            issue = null
        }
        Panel.LIST -> ElementList(plan, selected, invalid, editable, duplicates.size, close,
            { if (it is PlanElement.Item) locateItem(it) else select(it) },
            { panel = Panel.DUPLICATES }, { panel = Panel.CLEAR }, { panel = Panel.CLEAR_FURNITURE }, group)
        Panel.REVIEW -> FurnitureReviewDialog(
            ui, checks, currentCheck, close,
            inspect = { target ->
                locateItem(target)
                panel = Panel.REVIEW
            },
            locate = ::locateItem,
            edit = { panel = Panel.ITEM },
            keep = { check -> change(plan.replace(check.item.copy(needsReview = false)), check.target) },
            reclassify = { check, type ->
                change(plan.replace(check.item.copy(type = type)), check.target)
                issue = "Categoria aggiornata · Puoi annullare o correggere le misure."
            },
            discardCrops = { ids ->
                change(plan.discardCrops(ids), null)
                issue = "Ritagli esclusi · Usa Annulla per ripristinarli."
            },
            discardBackground = { frame, ids ->
                change(plan.discardBackground(frame, ids), null)
                issue = "Arredi esclusi · Usa Annulla per ripristinarli."
            },
            discard = { check ->
                change(plan.discardFurniture(check.item.id), null)
                issue = "Arredo scartato · Usa Annulla per ripristinarlo."
            }
        )
        Panel.DIMENSIONS -> RoomDimensions(plan, close) { next ->
            change(next, selected, removed.map { it.rebase(plan.geometry, next.geometry) })
        }
        Panel.OPENING -> OpeningDialog(plan, plan.opening(selected as PlanElement.Aperture), close) {
            change(plan.replace(it), PlanElement.Aperture(it.id))
        }
        Panel.ITEM -> {
            val current = (selected as? PlanElement.Item)?.let { plan.item(it) }
            val id = current?.id ?: plan.nextFurnitureId(removed)
            FurnitureDialog(plan, current, selected?.let { plan.wallOf(it) }, id, close) { next ->
                change(next, PlanElement.Item(id))
            }
        }
        Panel.DUPLICATES -> DuplicateReview(duplicates, close) { ids ->
            val batch = plan.furniture.filter { it.id in ids }
            change(plan.copy(furniture = plan.furniture - batch.toSet()), null, removed + batch)
        }
        Panel.MOVE -> selected?.let { target ->
            MoveDialog(plan, target, enabled, close) { next -> change(next, target) }
        }
        Panel.DELETE_BATCH -> batch?.let { targets ->
            val count = targets.size
            val summary = targets.groupingBy { target ->
                when (target) {
                    is PlanElement.Item -> plan.item(target).name
                    is PlanElement.Aperture -> plan.opening(target).kind.label
                    is PlanElement.Wall -> error("Parete esclusa dalla selezione")
                }
            }.eachCount().entries.joinToString(" · ") { (name, n) -> "$name × $n" }
            Confirm(if (count == 1) "Eliminare un elemento?" else "Eliminare $count elementi?",
                "$summary\n\nPuoi ripristinare l’intera selezione con Annulla.", "Elimina", close) {
                change(plan.deleteSelection(targets), null)
            }
        }
        Panel.DELETE -> Confirm("Eliminare ${plan.label(selected!!).lowercase()}?",
            "Puoi annullare la rimozione finché resti nell’editor.", "Elimina", close) {
            change(plan.deleteSelection(setOfNotNull(selected)), null)
        }
        Panel.CLEAR_FURNITURE -> Confirm("Conservare solo la struttura?",
            "Rimuovi tutti gli arredi della pianta (${plan.furniture.size}), anche quelli inseriti a mano. Porte, finestre e misure rimangono.",
            "Rimuovi arredi", close) {
            change(plan.copy(furniture = emptyList(), review = null), null, emptyList())
            issue = "Arredi rimossi · Usa Annulla per ripristinarli."
        }
        Panel.CLEAR -> Confirm("Rimuovere tutte le aperture?", "Puoi annullare questa operazione.",
            "Rimuovi", close) { change(plan.copy(openings = emptyList()), null) }
        Panel.PUBLISH -> Confirm("Pubblicare ${room.roomName}?",
            "La stanza sarà visibile ai membri dell’edificio. La versione 1 sarà definitiva e in sola lettura anche per te.",
            "Pubblica v1", close) {
            close()
            model.publishRoom(plan)
        }
        Panel.EXIT -> AlertDialog(onDismissRequest = close, title = { Text("Salvare prima di uscire?") },
            text = { Text("Puoi conservare la bozza sul dispositivo e riprendere la correzione in seguito.") },
            confirmButton = { Button({ close(); model.saveRoom(plan, exit = true) }) { Text("Salva ed esci") } },
            dismissButton = {
                TextButton(close) { Text("Annulla") }
                TextButton(back) { Text("Esci senza salvare") }
            })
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
                Text("Pizzica per ingrandire. Trascina lo sfondo o usa due dita per spostare la pianta.")
                if (editable) Text("Usa + Aggiungi per inserire un oggetto o tocca una parete per aggiungere porte e finestre. Seleziona un arredo per spostarlo, ruotarlo o duplicarlo in fila. Apri Misure per regolare il centro e le dimensioni.")
                ui.message?.let { Text(it) }
                ui.listenerError?.let { Text(it, color = colors.error) }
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
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(description, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { Button(confirm) { Text(action) } }, dismissButton = { TextButton(close) { Text("Annulla") } })
}
