package it.roomlego

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun FurnitureReviewDialog(
    ui: Ui, checks: List<FurnitureCheck>, current: FurnitureCheck?, close: () -> Unit,
    inspect: (PlanElement.Item) -> Unit, locate: (PlanElement.Item) -> Unit, edit: () -> Unit,
    keep: (FurnitureCheck) -> Unit, reclassify: (FurnitureCheck, String) -> Unit,
    discard: (FurnitureCheck) -> Unit, discardBackground: (Int, Set<String>) -> Unit,
    discardCrops: (Set<String>) -> Unit
) {
    var listing by remember { mutableStateOf(current == null) }
    var choosing by remember { mutableStateOf(false) }
    var background by remember { mutableStateOf<Int?>(null) }
    val groups = remember(checks) { checks.backgroundGroups() }
    val crops = remember(checks) { checks.isolatedCrops() }
    var reviewingCrops by remember { mutableStateOf(false) }
    if (reviewingCrops && crops.isNotEmpty()) {
        ReviewSelection(ui, crops, "Ai bordi delle foto",
            "Questi arredi compaiono solo in parte. Seleziona eventuali doppioni o errori.",
            { reviewingCrops = false }, discardCrops)
        return
    }
    val frame = background
    if (frame != null && frame in groups) {
        ReviewSelection(ui, groups.getValue(frame), "Oltre la parete? · Foto ${frame + 1}",
            "La distanza stimata supera le misure della stanza. Seleziona solo gli arredi di un altro ambiente.",
            { background = null }) { ids -> discardBackground(frame, ids) }
        return
    }
    if (listing || current == null) {
        ReviewList(checks, groups, { background = it }, crops.size, { reviewingCrops = true }, close) {
            inspect(it)
            listing = false
        }
        return
    }
    val item = current.item
    if (choosing) {
        FurniturePicker({ choosing = false }) { type ->
            if (type == item.type) choosing = false else reclassify(current, type)
        }
        return
    }
    val index = checks.indexOf(current)
    val next = checks.getOrNull(index + 1)
    EditorPage("${item.name} · ${item.id}", "${index + 1} di ${checks.size}", close,
        actions = {
            EditorMenu { dismiss ->
                EditorMenuItem("Cambia categoria", dismiss) { choosing = true }
                EditorMenuItem("Scarta", dismiss, destructive = true) { discard(current) }
            }
        }
    ) {
        key(item.id) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("X ${number(item.xM)} · Y ${number(item.yM)} m",
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                current.evidence?.let { evidence ->
                    Text("Foto ${evidence.frame + 1} · ${evidence.description()}")
                    key(ui.scope, ui.room?.buildingId, ui.room?.requestId, evidence.frame) {
                        ReviewPhoto(ui, evidence)
                    }
                }
                ReviewWarnings(current)
                if (item.confidence > 0) Text("Punteggio di riconoscimento ${field(item.confidence)}",
                    style = MaterialTheme.typography.editorMetric)
                current.alternative?.let { type ->
                    EditorAction("Alternativa · ${furnitureNames.getValue(type)}",
                        { reclassify(current, type) }, Modifier.fillMaxWidth())
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorAction("Misure", edit, Modifier.weight(1f))
                    if (item.needsReview) {
                        EditorAction("Tieni", { keep(current) }, Modifier.weight(1f))
                    }
                }
                Text("Puoi annullare le modifiche nell’editor.", style = MaterialTheme.typography.editorMetric)
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditorAction("Arredi", { listing = true }, Modifier.weight(1f))
            if (next != null) EditorAction("Avanti", { inspect(next.target) }, Modifier.weight(1f))
            EditorAction("In pianta", { locate(current.target) }, Modifier.weight(1.2f), primary = true)
        }
    }
}

@Composable
private fun ReviewList(
    checks: List<FurnitureCheck>, groups: Map<Int, List<FurnitureCheck>>,
    checkGroup: (Int) -> Unit, cropCount: Int, checkCrops: () -> Unit, close: () -> Unit, inspect: (PlanElement.Item) -> Unit
) {
    val count = checks.count { it.uncertain }
    var onlyUncertain by remember { mutableStateOf(count > 0) }
    val visible = if (onlyUncertain) checks.filter { it.uncertain } else checks
    val colors = MaterialTheme.colorScheme
    EditorPage("Verifica arredi", "${checks.size} arredi · $count da verificare", close) {
        if (count > 0) {
            EditorTabs(listOf("Tutti", "Da verificare · $count"), if (onlyUncertain) 1 else 0) {
                onlyUncertain = it == 1
            }
        }
        key(onlyUncertain) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cropCount > 0) item {
                    EditorAction("Controlla i bordi · $cropCount", checkCrops, Modifier.fillMaxWidth())
                }
                groups.forEach { (frame, batch) ->
                    item {
                        EditorAction("Foto ${frame + 1} · ${batch.size} possibili arredi fuori stanza",
                            { checkGroup(frame) }, Modifier.fillMaxWidth())
                    }
                }
                items(visible, key = { it.item.id }) { check ->
                    val item = check.item
                    Surface({ inspect(check.target) }, Modifier.fillMaxWidth(),
                        color = colors.surfaceContainer, shape = MaterialTheme.shapes.small) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${item.name} · ${item.id}", style = MaterialTheme.typography.titleMedium)
                            val photo = check.evidence?.let { "Foto ${it.frame + 1} · " }.orEmpty()
                            Text("${photo}X ${number(item.xM)} · Y ${number(item.yM)} m",
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.editorMetric)
                            ReviewWarnings(check)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewWarnings(check: FurnitureCheck) {
    val colors = MaterialTheme.colorScheme
    if (check.evidence?.placement == "background") Text("Forse oltre la parete", color = colors.tertiary)
    if (check.invalid) Text("Controlla centro e misure", color = colors.error)
    if (check.item.needsReview) Text("Posizione da verificare", color = colors.tertiary)
    check.overlap?.let { Text("Forte sovrapposizione con ${it.name} · ${it.id}", color = colors.tertiary) }
}

@Composable
private fun ReviewPhoto(ui: Ui, evidence: FurnitureReview) {
    val room = ui.room ?: return
    val context = LocalContext.current
    val image by produceState<Bitmap?>(null) {
        if (ui.uid.isBlank() || room.authorUid != ui.uid || room.buildingId != ui.detail?.buildingId) return@produceState
        value = withContext(Dispatchers.IO) {
            val archive = CaptureArchive(context.filesDir, context.noBackupFilesDir, ui.scope, room.buildingId)
            val file = archive.reviewFrame(room.requestId, evidence.frame) ?: return@withContext null
            runCatching { thumbnail(file) }.getOrNull()
        }
    }
    val bitmap = image ?: return
    val photo = remember(bitmap) { bitmap.asImageBitmap() }
    Canvas(Modifier.fillMaxWidth().height(180.dp).semantics {
        contentDescription = "Foto ${evidence.frame + 1} con l’arredo evidenziato"
    }) {
        val scale = minOf(size.width / photo.width, size.height / photo.height)
        val width = (photo.width * scale).roundToInt()
        val height = (photo.height * scale).roundToInt()
        val origin = IntOffset(((size.width - width) / 2).roundToInt(), ((size.height - height) / 2).roundToInt())
        drawImage(photo, dstOffset = origin, dstSize = IntSize(width, height))
        val imageBounds = Bounds(origin.x.toDouble(), origin.y.toDouble(),
            (origin.x + width).toDouble(), (origin.y + height).toDouble())
        val box = evidence.projectBox(imageBounds)
        val start = Offset(box.left.toFloat(), box.top.toFloat())
        val bounds = Size(box.width.toFloat(), box.depth.toFloat())
        drawRect(Color.Black, start, bounds, style = Stroke(5.dp.toPx()))
        drawRect(Color.Yellow, start, bounds, style = Stroke(2.5.dp.toPx()))
    }
}

@Composable
private fun ReviewSelection(
    ui: Ui, batch: List<FurnitureCheck>, title: String, hint: String,
    close: () -> Unit, discard: (Set<String>) -> Unit
) {
    var selected by remember(batch) { mutableStateOf(emptySet<String>()) }
    val colors = MaterialTheme.colorScheme
    EditorPage(title, "${selected.size} di ${batch.size} selezionati", close) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("$hint Puoi annullare nell’editor.", style = MaterialTheme.typography.bodyLarge)
                val all = selected.size == batch.size
                TextButton({
                    selected = if (all) emptySet() else batch.map { it.item.id }.toSet()
                }, Modifier.heightIn(min = 48.dp)) {
                    Text(if (all) "Deseleziona tutti" else "Seleziona tutti")
                }
            }
            items(batch, key = { it.item.id }) { check ->
                val id = check.item.id
                val evidence = requireNotNull(check.evidence)
                val chosen = id in selected
                Surface(Modifier.fillMaxWidth().toggleable(chosen, role = Role.Checkbox) {
                    selected = if (it) selected + id else selected - id
                }, shape = MaterialTheme.shapes.medium,
                    color = if (chosen) colors.primaryContainer else colors.surfaceContainer) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(chosen, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp))
                            Column {
                                Text("${check.item.name} · $id · Foto ${evidence.frame + 1}",
                                    style = MaterialTheme.typography.titleMedium)
                                Text("X ${number(check.item.xM)} · Y ${number(check.item.yM)} m",
                                    style = MaterialTheme.typography.editorMetric)
                            }
                        }
                        ReviewPhoto(ui, evidence)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditorAction("Indietro", close, Modifier.weight(1f))
            EditorAction("Escludi ${selected.size}", { discard(selected) }, Modifier.weight(1f),
                selected.isNotEmpty(), primary = true)
        }
    }
}
