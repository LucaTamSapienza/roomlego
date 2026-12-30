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
    discard: (FurnitureCheck) -> Unit, discardBackground: (Int) -> Unit,
    discardCrops: (Set<String>) -> Unit
) {
    var listing by remember { mutableStateOf(current == null) }
    var choosing by remember { mutableStateOf(false) }
    var background by remember { mutableStateOf<Int?>(null) }
    val groups = remember(checks) { checks.backgroundGroups() }
    val crops = remember(checks) { checks.isolatedCrops() }
    var reviewingCrops by remember { mutableStateOf(false) }
    if (reviewingCrops && crops.isNotEmpty()) {
        CropReview(ui, crops, { reviewingCrops = false }, discardCrops)
        return
    }
    val frame = background
    if (frame != null && frame in groups) {
        val batch = groups.getValue(frame)
        AlertDialog(onDismissRequest = { background = null },
            title = { Text("Oltre la parete? · Foto ${frame + 1}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Questi arredi sembrano oltre le misure della stanza. Controlla se fanno parte di un altro ambiente.")
                    ReviewPhoto(ui, batch.first().evidence!!)
                    Text(batch.joinToString { "${it.item.name} · ${it.item.id}" })
                    Text("Puoi annullare la rimozione nell’editor.")
                }
            },
            confirmButton = { Button({ discardBackground(frame) }) { Text("Escludi ${batch.size}") } },
            dismissButton = { TextButton({ background = null }) { Text("Indietro") } })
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
    AlertDialog(
        onDismissRequest = close,
        title = { Text("${item.name} · ${item.id}") },
        text = {
            key(item.id) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${index + 1} di ${checks.size} · X ${number(item.xM)} · Y ${number(item.yM)} m")
                    current.evidence?.let { evidence ->
                        Text("Foto ${evidence.frame + 1} · ${evidence.description()}")
                        key(ui.scope, ui.room?.buildingId, ui.room?.requestId, evidence.frame) {
                            ReviewPhoto(ui, evidence)
                        }
                    }
                    ReviewWarnings(current)
                    if (item.confidence > 0) Text("Punteggio di riconoscimento ${field(item.confidence)}")
                    current.alternative?.let { type ->
                        FilledTonalButton({ reclassify(current, type) }, Modifier.fillMaxWidth()) {
                            Text("Alternativa · ${furnitureNames.getValue(type)}")
                        }
                    }
                    OutlinedButton({ choosing = true }, Modifier.fillMaxWidth()) { Text("Cambia categoria") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(edit, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                            Text("Misure")
                        }
                        if (item.needsReview) {
                            OutlinedButton({ keep(current) }, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                                Text("Tieni")
                            }
                        }
                        TextButton({ discard(current) }, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                            Text("Scarta", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Text("Puoi annullare le modifiche nell’editor.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (next != null) TextButton({ inspect(next.target) }) { Text("Avanti") }
            Button({ locate(current.target) }) { Text("In pianta") }
        },
        dismissButton = { TextButton({ listing = true }) { Text("Arredi") } }
    )
}

@Composable
private fun ReviewList(
    checks: List<FurnitureCheck>, groups: Map<Int, List<FurnitureCheck>>,
    checkGroup: (Int) -> Unit, cropCount: Int, checkCrops: () -> Unit, close: () -> Unit, inspect: (PlanElement.Item) -> Unit
) {
    val count = checks.count { it.uncertain }
    var onlyUncertain by remember { mutableStateOf(count > 0) }
    val visible = if (onlyUncertain) checks.filter { it.uncertain } else checks
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Arredi") },
        text = {
            Column {
                if (count > 0) {
                    FilterChip(onlyUncertain, { onlyUncertain = !onlyUncertain }, {
                        Text("Da verificare · $count")
                    })
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    if (cropCount > 0) item {
                        FilledTonalButton(checkCrops, Modifier.fillMaxWidth()) {
                            Text("Controlla i bordi · $cropCount")
                        }
                    }
                    groups.forEach { (frame, batch) ->
                        item {
                            FilledTonalButton({ checkGroup(frame) }, Modifier.fillMaxWidth()) {
                                Text("Foto ${frame + 1} · ${batch.size} possibili arredi fuori stanza")
                            }
                        }
                    }
                    items(visible, key = { it.item.id }) { check ->
                        val item = check.item
                        TextButton({ inspect(check.target) }, Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 8.dp)) {
                            Column(Modifier.fillMaxWidth()) {
                                Text("${item.name} · ${item.id}", style = MaterialTheme.typography.titleSmall)
                                val photo = check.evidence?.let { "Foto ${it.frame + 1} · " }.orEmpty()
                                Text("${photo}X ${number(item.xM)} · Y ${number(item.yM)} m",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                ReviewWarnings(check)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Chiudi") } }
    )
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
private fun CropReview(ui: Ui, crops: List<FurnitureCheck>, close: () -> Unit, discard: (Set<String>) -> Unit) {
    var selected by remember(crops) { mutableStateOf(emptySet<String>()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Ai bordi delle foto") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                item {
                    Text("Questi arredi compaiono solo in parte. Seleziona eventuali doppioni o errori. Puoi annullare nell’editor.")
                }
                items(crops, key = { it.item.id }) { check ->
                    val id = check.item.id
                    val evidence = requireNotNull(check.evidence)
                    Column(Modifier.fillMaxWidth().toggleable(id in selected, role = Role.Checkbox) {
                        selected = if (it) selected + id else selected - id
                    }.padding(vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(id in selected, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp))
                            Text("${check.item.name} · $id · Foto ${evidence.frame + 1}")
                        }
                        Text("X ${number(check.item.xM)} · Y ${number(check.item.yM)} m", style = MaterialTheme.typography.bodySmall)
                        ReviewPhoto(ui, evidence)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = {
            Button({ discard(selected) }, enabled = selected.isNotEmpty()) { Text("Escludi ${selected.size}") }
        },
        dismissButton = { TextButton(close) { Text("Indietro") } }
    )
}
