package it.roomlego

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.unit.dp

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
    var confirmArchive by remember { mutableStateOf(false) }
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
            when {
                selected != null -> select(null)
                dirty -> panel = Panel.EXIT
                else -> back()
            }
        }
    }
    BackHandler { leave() }
    val compactHeader = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    val pending = room.syncStatus == "PENDING_SYNC"
    val canPublish = enabled && invalid.isEmpty() && room.syncStatus == "SYNCED" && !ui.conflict
    val status = when {
        room.confirmed -> "Pubblicata"
        !editable -> "Sola lettura"
        ui.conflict -> "Ricarica la stanza"
        dirty -> "Da salvare"
        pending -> "In attesa di sincronizzazione"
        else -> "Bozza"
    }
    Column(Modifier.fillMaxSize()) {
        EditorHeader(room.roomName, status, "Indietro", ::leave, enabled = !ui.busy, warning = ui.conflict) {
            val edit = if (!editable) null else Edit3D(
                plan, selected, enabled, dirty, history.isNotEmpty(), !openingsOnly,
                message = ui.message, select = ::select, change = { next, item -> change(next, item) },
                undo = ::undo, save = { model.saveRoom(plan) },
                add = { select(null); panel = Panel.ADD },
                list = { panel = Panel.LIST },
                modify = { panel = if (selected is PlanElement.Item) Panel.ITEM else Panel.OPENING },
                delete = { panel = Panel.DELETE }, move = { panel = Panel.MOVE }, batch = group
            )
            EditorView3D(listOf(Placement(plan.roomId)), listOf(edit?.plan ?: visible), room.roomName, edit, batch == null)
            if (editable && batch == null) {
                if (history.isNotEmpty() && !compactHeader) EditorIcon(UndoIcon, "Annulla ultima modifica", enabled, ::undo)
                if (dirty || !canPublish) {
                    TextButton({ model.saveRoom(plan) }, enabled = enabled) { Text("Salva") }
                } else {
                    TextButton({ panel = Panel.PUBLISH }) { Text("Pubblica") }
                }
            }
        }
        val canvas: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier) {
                EditorCanvas(plan, selected, enabled, invalid, if (batch != null) group.toggle else ::select,
                    { next, target -> change(next, target) }, { issue = it }, locate, openingsOnly, batch)
            }
        }
        val inspector: @Composable (Modifier) -> Unit = { modifier ->
            Surface(modifier, color = colors.surface) {
                val scroll = rememberScrollState()
                LaunchedEffect(selected, batch != null, issue, ui.message) { scroll.scrollTo(0) }
                Column(Modifier.verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) inspector@{
                    if (batch != null) {
                        BatchControls(group, enabled)
                        return@inspector
                    }
                    val target = selected
                    val hint = when {
                        ui.failed -> ui.message
                        issue != null -> issue
                        target in invalid -> "Correggi le misure."
                        invalid.isNotEmpty() -> "Correggi gli elementi in rosso per pubblicare."
                        ui.conflict -> "Verifica la versione online."
                        ui.listenerError != null -> ui.listenerError
                        ui.message != null -> ui.message
                        currentCheck?.overlap != null -> "Sovrapposizione con ${currentCheck.overlap.name}."
                        currentCheck?.item?.needsReview == true -> "Verifica la posizione."
                        target is PlanElement.Aperture && plan.opening(target).needsReview -> "Verifica la posizione."
                        ui.remoteUpdate != null -> ui.remoteUpdate
                        target == null && openingsOnly -> "Arredi nascosti"
                        else -> null
                    }
                    val warning = ui.failed || issue != null || invalid.isNotEmpty() || ui.conflict || ui.listenerError != null
                    InspectorHeading(plan, target, if (target != null) ({ select(null) }) else null, hint, warning) {
                        EditorMenu { dismiss ->
                            if (editable) {
                                if (compactHeader && history.isNotEmpty()) {
                                    EditorMenuItem("Annulla ultima modifica", dismiss, enabled, action = ::undo)
                                }
                                if (target is PlanElement.Item || target is PlanElement.Aperture) {
                                    EditorMenuItem("Misure", dismiss, enabled) {
                                        panel = if (target is PlanElement.Item) Panel.ITEM else Panel.OPENING
                                    }
                                    if (target is PlanElement.Item) {
                                        EditorMenuItem("Ruota di 90°", dismiss, enabled) {
                                            val rotated = plan.item(target).turn(plan.geometry)
                                            if (rotated == null) issue = "Serve più spazio per ruotare."
                                            else change(plan.replace(rotated), target)
                                        }
                                        EditorMenuItem("Duplica", dismiss, enabled) {
                                            val copy = plan.duplicateAlongRow(plan.item(target), removed)
                                            if (copy == null) issue = "Libera spazio accanto all’arredo."
                                            else change(plan.replace(copy), PlanElement.Item(copy.id))
                                        }
                                    } else if (canMarkPhoto) {
                                        EditorMenuItem("Correggi da foto", dismiss, enabled) { panel = Panel.PHOTO }
                                    }
                                    EditorMenuItem("Elimina", dismiss, enabled, destructive = true) { panel = Panel.DELETE }
                                } else {
                                    EditorMenuItem("Misure della stanza", dismiss, enabled) { panel = Panel.DIMENSIONS }
                                }
                                if (checks.isNotEmpty()) {
                                    val count = checks.count { it.uncertain }
                                    EditorMenuItem(if (count > 0) "Verifica arredi · $count" else "Verifica arredi",
                                        dismiss, enabled) { panel = Panel.REVIEW }
                                }
                                if (plan.furniture.isNotEmpty() || plan.openings.isNotEmpty()) {
                                    EditorMenuItem("Seleziona più elementi", dismiss, enabled, action = group.begin)
                                }
                                if (removed.isNotEmpty()) {
                                    EditorMenuItem("Ripristina doppioni", dismiss, enabled) {
                                        change(plan.copy(furniture = plan.furniture + removed), null, emptyList())
                                    }
                                } else if (duplicates.isNotEmpty()) {
                                    EditorMenuItem("Doppioni · ${duplicates.size}", dismiss, enabled) { panel = Panel.DUPLICATES }
                                }
                                HorizontalDivider()
                                if (pending && !ui.conflict && (dirty || target != null)) {
                                    EditorMenuItem("Aggiorna stato", dismiss, enabled) { model.refreshRoom(plan) }
                                }
                                if (dirty || !canPublish) {
                                    EditorMenuItem("Pubblica", dismiss, canPublish) { panel = Panel.PUBLISH }
                                } else {
                                    EditorMenuItem("Salva", dismiss, enabled) { model.saveRoom(plan) }
                                }
                            }
                            EditorMenuItem("Elenco", dismiss) { panel = Panel.LIST }
                            if (plan.furniture.isNotEmpty()) {
                                EditorMenuItem(if (openingsOnly) "Mostra arredi" else "Nascondi arredi", dismiss) {
                                    select(null)
                                    openingsOnly = !openingsOnly
                                }
                            }
                            EditorMenuItem("Dettagli", dismiss) { panel = Panel.DETAILS }
                        }
                    }
                    when {
                        !editable && ui.archivedEdit != null -> EditorAction("Confronta bozza", { panel = Panel.ARCHIVE },
                            Modifier.fillMaxWidth(), !ui.busy, primary = true)
                        !editable -> Unit
                        ui.conflict || pending && !dirty && target == null -> EditorAction(
                            if (ui.conflict) "Ricarica" else "Aggiorna stato",
                            { model.refreshRoom(plan) }, Modifier.fillMaxWidth(), enabled, primary = true)
                        target == null || target is PlanElement.Wall -> EditorAction("Aggiungi", { panel = Panel.ADD },
                            Modifier.fillMaxWidth(), enabled, primary = true, icon = Icons.Default.Add)
                        else -> EditorAction("Sposta", { panel = Panel.MOVE }, Modifier.fillMaxWidth(), enabled, primary = true)
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth >= 520.dp && maxHeight < 360.dp) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    canvas(Modifier.weight(1f).fillMaxHeight())
                    inspector(Modifier.width(248.dp).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    canvas(Modifier.weight(1f).fillMaxWidth())
                    inspector(Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * .45f))
                }
            }
        }
    }

    val close = { panel = null }
    when (panel) {
        Panel.ADD -> AddPanel(
            plan, selected as? PlanElement.Wall, close, canAddFurniture = enabled && plan.furniture.size + removed.size < 512,
            canMarkPhoto = canMarkPhoto, addFurniture = { panel = Panel.ITEM },
            photo = { panel = Panel.PHOTO }, selectWall = {
                select(PlanElement.Wall(it))
                panel = Panel.ADD
            },
            addOpening = { wall, kind ->
                val opening = plan.insertOpening(wall, kind)
                if (opening == null) {
                    close()
                    issue = "Scegli una parete con più spazio."
                } else change(plan.replace(opening), PlanElement.Aperture(opening.id))
            }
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
            "Rimuovi tutti i ${plan.furniture.size} arredi, anche quelli aggiunti a mano. Puoi annullare.",
            "Rimuovi arredi", close) {
            change(plan.copy(furniture = emptyList(), review = null), null, emptyList())
            issue = "Arredi rimossi · Usa Annulla per ripristinarli."
        }
        Panel.CLEAR -> Confirm("Rimuovere tutte le aperture?", "Puoi annullare questa operazione.",
            "Rimuovi", close) { change(plan.copy(openings = emptyList()), null) }
        Panel.PUBLISH -> Confirm("Pubblicare ${room.roomName}?",
            "I membri dell’edificio vedranno la stanza. Potrai cambiare solo il nome.",
            "Pubblica", close) {
            close()
            model.publishRoom(plan)
        }
        Panel.EXIT -> AlertDialog(onDismissRequest = close, title = { Text("Salvare prima di uscire?") },
            text = { Text("Potrai riprendere la bozza sul dispositivo.") },
            confirmButton = { Button({ close(); model.saveRoom(plan, exit = true) }) { Text("Salva ed esci") } },
            dismissButton = {
                TextButton(close) { Text("Annulla") }
                TextButton(back) { Text("Esci senza salvare", color = colors.error) }
            })
        Panel.ARCHIVE -> ui.archivedEdit?.let { local ->
            AlertDialog(onDismissRequest = close, title = { Text("Bozza locale") }, text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Plan(listOf(Placement(local.roomId)), listOf(local))
                    Text("${number(local.geometry.widthM)} × ${number(local.geometry.depthM)} m")
                    Text("${local.openings.size} aperture · ${local.furniture.size} arredi")
                }
            }, confirmButton = { TextButton(close) { Text("Conserva") } },
                dismissButton = { TextButton({ confirmArchive = true }) { Text("Elimina bozza", color = colors.error) } })
        }
        Panel.DETAILS -> AlertDialog(onDismissRequest = close, title = { Text(room.roomName) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(status)
                Text("Porte in verde · Finestre in azzurro")
                Text("Pizzica per ingrandire. Trascina lo sfondo o usa due dita per spostare la pianta.")
                if (editable) Text("Tocca un elemento per selezionarlo. Apri ⋮ per modificare le misure o duplicare un arredo.")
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
    if (confirmArchive) {
        Confirm("Eliminare la bozza?", "Perderai le modifiche salvate sul dispositivo.", "Elimina",
            { confirmArchive = false }) {
            confirmArchive = false
            close()
            model.discardArchivedEdit()
        }
    }
}

@Composable
private fun Confirm(title: String, description: String, action: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(description, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { Button(confirm, colors = if (action == "Pubblica") ButtonDefaults.buttonColors()
            else ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError)) { Text(action) } }, dismissButton = { TextButton(close) { Text("Annulla") } })
}


@Composable
private fun AddPanel(
    plan: Floorplan, wall: PlanElement.Wall?, close: () -> Unit, canAddFurniture: Boolean, canMarkPhoto: Boolean,
    addFurniture: () -> Unit, photo: () -> Unit, selectWall: (String) -> Unit,
    addOpening: (String, OpeningKind) -> Unit
) {
    EditorPage("Aggiungi", wall?.let(plan::label) ?: plan.roomName, close) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorAction("Arredo", addFurniture, Modifier.fillMaxWidth(), canAddFurniture)
            if (canMarkPhoto) EditorAction("Apertura da foto", photo, Modifier.fillMaxWidth())
            if (wall != null) {
                for (kind in listOf(OpeningKind.DOOR, OpeningKind.WINDOW)) {
                    EditorAction(kind.label, { addOpening(wall.id, kind) }, Modifier.fillMaxWidth())
                }
            } else {
                Text("Porta o finestra", style = MaterialTheme.typography.titleMedium)
                for ((id, name) in directions) {
                    EditorAction("$name · ${number(plan.geometry.length(id))} m", { selectWall(id) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}
