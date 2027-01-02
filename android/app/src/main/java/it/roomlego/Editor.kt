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
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

private enum class Panel { ADD, ADD_OPENING, PHOTO, LIST, FURNITURE, REVIEW, DIMENSIONS, OPENING, ITEM, DUPLICATES, DELETE, DELETE_BATCH, MOVE, CLEAR, CLEAR_FURNITURE, PUBLISH, EXIT, ARCHIVE, DETAILS }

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
    val canMarkPhoto = editable && ui.captures.any { it.id == room.requestId && it.name != null }
    val dirty = plan != room
    var selected by remember { mutableStateOf<PlanElement?>(null) }
    var batch by remember(room.requestId, editable) { mutableStateOf<Set<PlanElement>?>(null) }
    var locate by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var catalog by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<String?>(null) }
    var emptyOpenings by remember(room.requestId) { mutableStateOf(false) }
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
        emptyOpenings = false
        catalog = false
        moving = false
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
                catalog -> catalog = false
                moving -> moving = false
                selected != null -> select(null)
                dirty -> panel = Panel.EXIT
                else -> back()
            }
        }
    }
    BackHandler { leave() }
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
    val target = selected
    val canAdd = enabled && plan.furniture.size + removed.size < 512
    fun rotate(item: PlanElement.Item) {
        val rotated = plan.item(item).turn(plan.geometry)
        if (rotated == null) issue = "Serve più spazio per ruotare."
        else change(plan.replace(rotated), item)
    }
    fun showOpenings() {
        openingsOnly = false
        select(plan.firstOpening(selected))
        if (selected == null) {
            if (enabled) panel = Panel.ADD_OPENING else emptyOpenings = true
        }
    }
    fun addFurniture(type: String) {
        val shape = plan.geometry
        val id = plan.nextFurnitureId(removed)
        val item = shape.defaultFurniture(id, type, "W1")
            .copy(xM = shape.widthM / 2, yM = shape.depthM / 2).fit(shape)
        if (item == null) {
            issue = "Serve più spazio. Scegli un altro arredo."
        } else {
            change(plan.replace(item), PlanElement.Item(id))
            moving = true
        }
    }
    val hint = when {
        ui.failed -> ui.message
        issue != null -> issue
        emptyOpenings -> "Nessuna apertura in questa stanza."
        target in invalid -> "Correggi le misure."
        invalid.isNotEmpty() -> "Correggi gli elementi in rosso per pubblicare."
        ui.conflict -> "Verifica la versione online."
        ui.listenerError != null -> ui.listenerError
        ui.message != null -> ui.message
        currentCheck?.overlap != null -> "Sovrapposizione con ${currentCheck.overlap.name}."
        currentCheck?.item?.needsReview == true -> "Verifica la posizione."
        target is PlanElement.Aperture && plan.opening(target).needsReview -> "Verifica la posizione."
        ui.remoteUpdate != null -> ui.remoteUpdate
        else -> null
    }
    val warning = ui.failed || issue != null || invalid.isNotEmpty() || ui.conflict || ui.listenerError != null
    val title = when {
        catalog -> "Aggiungi"
        batch != null -> "${batch!!.size} selezionati"
        moving -> "Trascina sulla pianta"
        target is PlanElement.Item -> plan.item(target).name
        target is PlanElement.Aperture -> plan.opening(target).kind.label
        target is PlanElement.Wall -> plan.label(target)
        else -> room.roomName
    }
    val detail = hint ?: when {
        catalog -> null
        batch != null -> "Tocca gli elementi da selezionare"
        moving -> "Sposta con un dito"
        target is PlanElement.Item -> plan.item(target).let { "${number(it.wM)} × ${number(it.dM)} m" }
        target is PlanElement.Aperture -> "Larghezza ${number(plan.opening(target).widthM)} m"
        target is PlanElement.Wall -> "${number(plan.geometry.length(target.id))} m"
        else -> "$status · ${field(plan.geometry.areaM2)} m²"
    }
    var showViewer by rememberSaveable(room.requestId) { mutableStateOf(ui.openIn3D) }
    var directEntry by rememberSaveable(room.requestId) { mutableStateOf(ui.openIn3D) }
    fun openTool(tool: RoomTool) {
        directEntry = false
        showViewer = false
        openingsOnly = false
        when (tool) {
            RoomTool.PLAN -> if (!editable) select(null)
            RoomTool.FURNITURE -> { select(null); panel = Panel.FURNITURE }
            RoomTool.OPENINGS -> showOpenings()
        }
    }
    val edit = if (!editable) null else Edit3D(
        plan, selected, enabled, dirty, history.isNotEmpty(), !openingsOnly,
        message = hint, select = ::select, change = { next, item -> change(next, item) },
        undo = ::undo, save = { model.saveRoom(plan) },
        add = { select(null); panel = Panel.ADD },
        list = { panel = Panel.LIST },
        modify = { panel = if (selected is PlanElement.Item) Panel.ITEM else Panel.OPENING },
        delete = { panel = Panel.DELETE }, move = { panel = Panel.MOVE }, batch = group
    )
    val scene = if (showViewer) remember(plan) { rooms3D(listOf(Placement(plan.roomId)), listOf(plan)) } else emptyList()
    if (scene.isNotEmpty()) {
        val leaveViewer = {
            when {
                batch != null -> group.finish()
                directEntry && !dirty && !ui.busy -> back()
                else -> { directEntry = false; showViewer = false }
            }
        }
        BackHandler(onBack = leaveViewer)
        Viewer3D(scene, room.roomName, edit, ::openTool, leaveViewer)
    } else CasaSheet(middle = when {
        catalog -> 414.dp
        target is PlanElement.Aperture && !moving && batch == null -> 274.dp
        else -> 290.dp
    }, background = {
        Box(Modifier.fillMaxSize().editorGrid()) {
            Box(Modifier.fillMaxSize().padding(top = 65.dp, bottom = 64.dp)) {
                EditorCanvas(plan, selected, enabled, invalid, if (batch != null) group.toggle else ::select,
                    { next, item -> change(next, item) }, { issue = it }, locate, openingsOnly, batch, moving)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                CasaCircle("Indietro", Icons.AutoMirrored.Filled.ArrowBack, ::leave, enabled = !ui.busy)
                CasaModes(false, {}, {
                    catalog = false
                    moving = false
                    showViewer = true
                })
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                CasaCircle("Annulla ultima modifica", UndoIcon, ::undo, enabled = enabled && history.isNotEmpty())
                EditorPill("Elenco", Icons.AutoMirrored.Filled.List, enabled = !ui.busy) { panel = Panel.LIST }
            }
        }
    }, header = {
        SheetHeading(title, detail, warning) {
            when {
                catalog -> SheetIcon("Chiudi", Icons.Default.Close) { catalog = false }
                moving -> SheetIcon("Termina spostamento", Icons.Default.Check) { moving = false }
                batch != null -> SheetIcon("Fine selezione", Icons.Default.Close, action = group.finish)
                target is PlanElement.Aperture -> SheetIcon("Deseleziona", Icons.Default.Close) { select(null) }
                target is PlanElement.Item && editable -> SheetIcon("Selezione multipla", MultiIcon, enabled, group.begin)
            }
            if (!catalog && batch == null && !moving && target !is PlanElement.Aperture) {
                EditorMenu(sheet = true) { dismiss ->
                    if (editable) {
                        if (history.isNotEmpty()) {
                            EditorMenuItem("Annulla ultima modifica", dismiss, enabled, action = ::undo)
                        }
                        if (target is PlanElement.Item) {
                            EditorMenuItem("Sposta con precisione", dismiss, enabled) { panel = Panel.MOVE }
                            EditorMenuItem("Misure", dismiss, enabled) { panel = Panel.ITEM }
                            EditorMenuItem("Ruota di 90°", dismiss, enabled) { rotate(target) }
                            EditorMenuItem("Duplica", dismiss, enabled) {
                                val copy = plan.duplicateAlongRow(plan.item(target), removed)
                                if (copy == null) issue = "Libera spazio accanto all’arredo."
                                else change(plan.replace(copy), PlanElement.Item(copy.id))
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
                        EditorMenuItem("Salva bozza", dismiss, enabled) { model.saveRoom(plan) }
                        EditorMenuItem("Salva e chiudi", dismiss, enabled) { model.saveRoom(plan, exit = true) }
                        EditorMenuItem("Pubblica", dismiss, canPublish) { panel = Panel.PUBLISH }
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
        }
    }, actions = {
        val wide = Modifier.weight(1f)
        when {
            catalog -> CasaButton("Tutti gli arredi", { panel = Panel.ITEM }, wide, canAdd, SofaIcon)
            batch != null -> CasaButton("Fine", group.finish, wide, icon = Icons.Default.Check)
            target != null -> CasaButton("Fine", { select(null) }, wide, icon = Icons.Default.Check)
            !editable && ui.archivedEdit != null -> CasaButton("Confronta bozza", { panel = Panel.ARCHIVE }, wide, !ui.busy)
            !editable -> CasaButton("Esplora in 3D", { showViewer = true }, wide, !ui.busy, CubeIcon)
            ui.conflict || pending && !dirty -> CasaButton(if (ui.conflict) "Ricarica" else "Aggiorna stato",
                { model.refreshRoom(plan) }, wide, enabled)
            !canPublish -> CasaButton("Salva bozza", { model.saveRoom(plan) }, wide, enabled)
            else -> CasaButton("Rivedi e pubblica", { panel = Panel.PUBLISH }, wide, enabled, Icons.AutoMirrored.Filled.ArrowForward)
        }
    }, content = {
        if (catalog) {
            QuickCatalog(canAdd, ::addFurniture) { panel = Panel.ADD }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    batch != null -> {
                        EditorTile("Elenco", Icons.AutoMirrored.Filled.List, enabled, action = group.list)
                        EditorTile("Elimina", Icons.Default.Delete, enabled && !batch.isNullOrEmpty(), action = group.delete)
                    }
                    target is PlanElement.Aperture -> {
                        val opening = plan.opening(target)
                        // Published plans are immutable. These two tiles browse existing openings there.
                        fun choose(kind: OpeningKind) {
                            if (editable) {
                                if (opening.type != kind.wireType) change(plan.replace(opening.asKind(kind)), target)
                            } else {
                                val next = plan.nextOpening(target, kind)
                                if (next != null) select(next)
                            }
                        }
                        val canPick = { kind: OpeningKind ->
                            enabled || (!editable && !ui.busy && plan.openings.any { it.type == kind.wireType })
                        }
                        EditorTile("Porta", DoorIcon, canPick(OpeningKind.DOOR), opening.type == "door") {
                            choose(OpeningKind.DOOR)
                        }
                        EditorTile("Finestra", WindowIcon, canPick(OpeningKind.WINDOW), opening.type == "window") {
                            choose(OpeningKind.WINDOW)
                        }
                        EditorTile("Misure", RulerIcon, !ui.busy) { panel = Panel.OPENING }
                    }
                    !editable -> {
                        EditorTile("Pianta", PlanIcon, active = !openingsOnly) { openTool(RoomTool.PLAN) }
                        EditorTile("Arredi", SofaIcon) { openTool(RoomTool.FURNITURE) }
                        EditorTile("Aperture", DoorIcon, active = openingsOnly) { showOpenings() }
                    }
                    target is PlanElement.Item -> {
                        EditorTile("Sposta", MoveIcon, enabled, moving) { moving = !moving }
                        EditorTile("Ruota 90°", RotateIcon, enabled) { rotate(target) }
                        EditorTile("Elimina", Icons.Default.Delete, enabled) { panel = Panel.DELETE }
                    }
                    else -> {
                        EditorTile("Aggiungi", Icons.Default.Add, enabled) {
                            if (target is PlanElement.Wall) panel = Panel.ADD else catalog = true
                        }
                        EditorTile("Aperture", DoorIcon, enabled) {
                            if (target is PlanElement.Wall) panel = Panel.ADD_OPENING else showOpenings()
                        }
                        EditorTile("Seleziona", MultiIcon, enabled && (plan.openings.isNotEmpty() || plan.furniture.isNotEmpty()),
                            action = group.begin)
                    }
                }
            }
            if (editable && batch == null) {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                if (target is PlanElement.Item) {
                    EditorAction("Misure dell’arredo", { panel = Panel.ITEM }, Modifier.fillMaxWidth(), enabled, icon = RulerIcon)
                }
                if (target is PlanElement.Aperture) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditorAction("Sposta", {
                            openingsOnly = false
                            moving = !moving
                        }, Modifier.weight(1f), enabled, icon = MoveIcon)
                        EditorMenu("Azioni apertura", enabled, sheet = true) { dismiss ->
                            EditorMenuItem("Sposta con precisione", dismiss) { panel = Panel.MOVE }
                            if (canMarkPhoto) EditorMenuItem("Correggi da foto", dismiss) { panel = Panel.PHOTO }
                            EditorMenuItem("Seleziona più elementi", dismiss, action = group.begin)
                            EditorMenuItem("Elimina", dismiss, destructive = true) { panel = Panel.DELETE }
                        }
                    }
                    EditorAction("Aggiungi apertura", { select(null); panel = Panel.ADD_OPENING }, Modifier.fillMaxWidth(), enabled)
                }
                EditorAction("Misure della stanza", { panel = Panel.DIMENSIONS }, Modifier.fillMaxWidth(), enabled, icon = RulerIcon)
            }
        }
    })
    val close = { panel = null }
    when (panel) {
        Panel.ADD, Panel.ADD_OPENING -> AddPanel(
            plan, selected as? PlanElement.Wall, close, openingOnly = panel == Panel.ADD_OPENING,
            canAddFurniture = enabled && plan.furniture.size + removed.size < 512,
            canMarkPhoto = canMarkPhoto, addFurniture = { panel = Panel.ITEM },
            photo = { panel = Panel.PHOTO }, selectWall = {
                val adding = panel
                select(PlanElement.Wall(it))
                panel = adding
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
        Panel.LIST, Panel.FURNITURE -> ElementList(plan, selected, invalid, editable, duplicates.size, close,
            { if (it is PlanElement.Item) locateItem(it) else select(it) },
            { panel = Panel.DUPLICATES }, { panel = Panel.CLEAR }, { panel = Panel.CLEAR_FURNITURE }, group,
            furnitureFirst = panel == Panel.FURNITURE)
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
        Panel.OPENING -> (selected as? PlanElement.Aperture)?.let { aperture ->
            val opening = plan.opening(aperture)
            if (editable) OpeningDialog(plan, opening, close) {
                change(plan.replace(it), PlanElement.Aperture(it.id))
            } else HomeDialog(opening.kind.label, close) {
                Text("Larghezza  ${number(opening.widthM)} m")
                Text("Centro a ${number(opening.offsetM)} m dall’inizio della parete")
                Text(plan.label(PlanElement.Wall(opening.wallId)))
                Text("Sola lettura", color = colors.onSurfaceVariant)
                TextButton(close) { Text("Chiudi") }
            }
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
        Panel.PUBLISH -> EditorWindow(close) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Publication(plan, ui.detail!!.name, close) {
                    close()
                    model.publishRoom(plan)
                }
            }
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
                Text("Le linee doppie indicano le finestre.")
                Text("Pizzica per ingrandire. Trascina lo sfondo o usa due dita per spostare la pianta.")
                if (editable) Text("Tocca un elemento per selezionarlo. Apri il menu per modificare le misure o duplicare un arredo.")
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
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        text = { Text(description, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { Button(confirm, colors = ButtonDefaults.buttonColors()) { Text(action) } },
        dismissButton = { TextButton(close) { Text("Annulla") } })
}


@Composable
private fun AddPanel(
    plan: Floorplan, wall: PlanElement.Wall?, close: () -> Unit, openingOnly: Boolean, canAddFurniture: Boolean, canMarkPhoto: Boolean,
    addFurniture: () -> Unit, photo: () -> Unit, selectWall: (String) -> Unit,
    addOpening: (String, OpeningKind) -> Unit
) {
    EditorPage(if (openingOnly) "Aggiungi apertura" else "Aggiungi", wall?.let(plan::label) ?: plan.roomName, close) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!openingOnly) EditorAction("Arredo", addFurniture, Modifier.fillMaxWidth(), canAddFurniture)
            if (canMarkPhoto) EditorAction("Apertura da foto", photo, Modifier.fillMaxWidth())
            if (wall != null) {
                for (kind in OpeningKind.entries) {
                    EditorAction(kind.label, { addOpening(wall.id, kind) }, Modifier.fillMaxWidth())
                }
            } else {
                Text("Scegli la parete", style = MaterialTheme.typography.titleMedium)
                for ((id, name) in directions) {
                    EditorAction("$name · ${number(plan.geometry.length(id))} m", { selectWall(id) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}
