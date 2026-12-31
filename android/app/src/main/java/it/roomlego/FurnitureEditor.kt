package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.unit.dp
import java.math.BigDecimal

internal fun field(value: Double) = BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP)
    .stripTrailingZeros().toPlainString().replace('.', ',')

// Preserve unedited values at their original precision.
private fun measure(input: String, original: Double?) =
    if (original != null && field(original) == input) original else meters(input)

internal fun Floorplan.description(target: PlanElement): String = when (target) {
    is PlanElement.Wall -> "${number(geometry.length(target.id))} m"
    is PlanElement.Aperture -> opening(target).let {
        "Centro ${number(it.offsetM)} m · Larghezza ${number(it.widthM)} m"
    }
    is PlanElement.Item -> item(target).let {
        "X ${number(it.xM)} · Y ${number(it.yM)} m · ${number(it.wM)} × ${number(it.dM)} × ${number(it.hM)} m"
    }
}

@Composable
internal fun ElementList(
    plan: Floorplan, selected: PlanElement?, invalid: Set<PlanElement>, editable: Boolean, duplicates: Int,
    close: () -> Unit, select: (PlanElement) -> Unit, review: () -> Unit, clear: () -> Unit,
    clearFurniture: () -> Unit, batch: BatchActions
) {
    val chosen = batch.items
    val targets = remember(plan, chosen != null) {
        if (chosen == null) plan.targets() else plan.targets().filterNot { it is PlanElement.Wall }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (chosen == null) "Elementi della stanza" else "Selezione · ${chosen.size}") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                if (chosen == null && duplicates > 0) item {
                    FilledTonalButton(review, Modifier.fillMaxWidth()) { Text("Doppioni · $duplicates") }
                }
                if (chosen == null && editable && plan.furniture.isNotEmpty()) item {
                    OutlinedButton(clearFurniture, Modifier.fillMaxWidth()) { Text("Rimuovi tutti gli arredi") }
                }
                items(targets) { target ->
                    val warning = when {
                        target in invalid -> "Da correggere"
                        target is PlanElement.Item && plan.item(target).needsReview -> "Da verificare"
                        target is PlanElement.Aperture && plan.opening(target).needsReview -> "Da verificare"
                        else -> null
                    }
                    val label = if (selected == target) "${plan.label(target)} · Selezionato" else plan.label(target)
                    TextButton({ if (chosen == null) select(target) else batch.toggle(target) },
                        Modifier.fillMaxWidth().semantics {
                            if (chosen != null) this.selected = target in chosen
                        }, contentPadding = PaddingValues(vertical = 8.dp)) {
                        if (chosen != null) {
                            Checkbox(target in chosen, onCheckedChange = null)
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.titleSmall)
                            Text(plan.description(target), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (warning != null) Text(warning, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    HorizontalDivider()
                }
                if (chosen == null && editable && plan.roomName.startsWith("TEST ·") && plan.openings.isNotEmpty()) item {
                    TextButton(clear) { Text("Rimuovi tutte le aperture") }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(if (chosen == null) "Chiudi" else "Torna alla vista") } },
        dismissButton = {
            if (chosen == null && editable && targets.any { it !is PlanElement.Wall }) {
                TextButton(batch.begin) { Text("Seleziona più") }
            }
        }
    )
}

@Composable
internal fun DuplicateReview(
    duplicates: List<FurnitureDuplicate>, close: () -> Unit, apply: (Set<String>) -> Unit
) {
    var index by remember { mutableIntStateOf(0) }
    var removals by remember { mutableStateOf(emptySet<String>()) }
    val pair = duplicates.getOrNull(index)
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Possibili doppioni · ${duplicates.size}") },
        text = {
            key(index) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (index == 0) {
                        Text("Stesso tipo e almeno l’80% di sovrapposizione. Per ogni gruppo l’app suggerisce di tenere l’arredo con il punteggio più alto.")
                        FilledTonalButton({
                            removals = duplicates.map { it.remove.id }.toSet()
                            index = duplicates.size
                        }, Modifier.fillMaxWidth()) { Text("Seleziona tutti i suggerimenti") }
                    }
                    if (pair != null) {
                        Text("Coppia ${index + 1} di ${duplicates.size} · ${number(pair.overlap * 100)}% in comune")
                        DuplicateDetails("Da conservare", pair.keep)
                        HorizontalDivider()
                        DuplicateDetails("Possibile doppione", pair.remove)
                        OutlinedButton({ index++ }, Modifier.fillMaxWidth()) { Text("Tieni entrambi") }
                        Button({
                            removals = removals + pair.remove.id
                            index++
                        }, Modifier.fillMaxWidth()) { Text("Rimuovi il secondo") }
                    } else {
                        Text("Rimozioni selezionate · ${removals.size}")
                        for (match in duplicates.filter { it.remove.id in removals }) {
                            val item = match.remove
                            Text("${item.name} · ${directions.getValue(item.wallId)} · X ${number(item.xM)} · Y ${number(item.yM)} m")
                        }
                        if (removals.isNotEmpty()) Text("Puoi ripristinare gli arredi finché resti nell’editor.")
                    }
                }
            }
        },
        confirmButton = {
            if (pair == null && removals.isNotEmpty()) Button({ apply(removals) }) { Text("Applica") }
        },
        dismissButton = { TextButton(close) { Text(if (removals.isEmpty()) "Chiudi" else "Annulla") } }
    )
}

@Composable
private fun DuplicateDetails(label: String, item: Furniture) {
    Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    Text("${item.name} · ${directions.getValue(item.wallId)}", style = MaterialTheme.typography.titleMedium)
    Text("X ${number(item.xM)} · Y ${number(item.yM)} m · Punteggio ${field(item.confidence)}")
    Text("${number(item.wM)} × ${number(item.dM)} × ${number(item.hM)} m")
}

@Composable
private fun WallField(shape: Geometry, wall: String, select: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ menu = true }, Modifier.fillMaxWidth()) {
            Text("Parete · ${directions.getValue(wall)}")
        }
        DropdownMenu(menu, { menu = false }) {
            for ((id, name) in directions) {
                DropdownMenuItem(text = { Text(name) }, onClick = { select(id); menu = false })
            }
        }
    }
    Text("Misura il centro dall’inizio della parete in senso orario. Lunghezza ${number(shape.length(wall))} m.",
        style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun RoomDimensions(plan: Floorplan, close: () -> Unit, save: (Floorplan) -> Unit) {
    var width by remember { mutableStateOf(field(plan.geometry.widthM)) }
    var depth by remember { mutableStateOf(field(plan.geometry.depthM)) }
    val w = measure(width, plan.geometry.widthM)
    val d = measure(depth, plan.geometry.depthM)
    val resized = if (w != null && d != null) plan.resize(w, d) else null
    AlertDialog(onDismissRequest = close, title = { Text("Misure della stanza") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Dimension("Larghezza", width, Modifier.fillMaxWidth()) { width = it }
            Dimension("Profondità", depth, Modifier.fillMaxWidth()) { depth = it }
            if (resized != null) {
                Text("Superficie · ${number(resized.geometry.areaM2)} m²")
                if (resized.invalidTargets().isNotEmpty()) Text("Controlla gli elementi in rosso dopo il ridimensionamento.",
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }, confirmButton = { Button({ save(resized!!) }, enabled = resized != null) { Text("Applica") } },
        dismissButton = { TextButton(close) { Text("Annulla") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KindChoices(kind: OpeningKind, choose: (OpeningKind) -> Unit) {
    val doors = kind != OpeningKind.WINDOW
    var styles by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(doors, { if (!doors) choose(OpeningKind.DOOR) }, { Text("Porte") })
        FilterChip(!doors, { choose(OpeningKind.WINDOW) }, { Text("Finestre") })
    }
    if (doors) Box {
        OutlinedButton({ styles = true }, Modifier.fillMaxWidth()) {
            Text(if (kind == OpeningKind.DOOR) "Porta con anta" else kind.label, Modifier.weight(1f))
            Text("Cambia")
        }
        DropdownMenu(styles, { styles = false }) {
            for (option in OpeningKind.entries.filter { it.wireType == "door" }) {
                DropdownMenuItem(
                    text = { Text(if (option == OpeningKind.DOOR) "Porta con anta" else option.label) },
                    onClick = { choose(option); styles = false }
                )
            }
        }
    }
}

@Composable
internal fun OpeningDialog(plan: Floorplan, current: Opening, close: () -> Unit, save: (Opening) -> Unit) {
    var kind by remember { mutableStateOf(current.kind) }
    var wall by remember { mutableStateOf(current.wallId) }
    var center by remember { mutableStateOf(field(current.offsetM)) }
    var width by remember { mutableStateOf(field(current.widthM)) }
    val offset = measure(center, current.offsetM)
    val span = measure(width, current.widthM)
    val next = if (offset != null && span != null) current.asKind(kind).copy(
        wallId = wall, offsetM = offset, widthM = span, needsReview = false
    ) else null
    val valid = next != null && PlanElement.Aperture(current.id) !in plan.replace(next).invalidTargets()
    AlertDialog(onDismissRequest = close, title = { Text("Modifica apertura") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KindChoices(kind) { kind = it }
                WallField(plan.geometry, wall) { wall = it }
                Dimension("Centro", center, Modifier.fillMaxWidth()) { center = it }
                Dimension("Larghezza", width, Modifier.fillMaxWidth()) { width = it }
                if (!valid) Text("Verifica le misure e lascia spazio tra le aperture.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { Button({ save(next!!) }, enabled = valid) { Text("Applica") } },
        dismissButton = { TextButton(close) { Text("Annulla") } })
}

@Composable
internal fun FurniturePicker(close: () -> Unit, choose: (String) -> Unit) {
    var group by remember { mutableStateOf(FurnitureGroup.CLASSROOM) }
    var query by remember { mutableStateOf("") }
    val entries = remember(query, group) {
        val search = query.trim()
        furnitureCatalog.filter { (id, spec) ->
            if (query.isBlank()) spec.group == group
            else spec.name.contains(search, ignoreCase = true) ||
                id.replace('_', ' ').contains(search, ignoreCase = true)
        }.keys.toList()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Arredi") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Cerca arredi") }, modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(FurnitureGroup.entries) { category ->
                        FilterChip(
                            selected = query.isBlank() && category == group,
                            onClick = { group = category; query = "" },
                            label = { Text(category.label) }
                        )
                    }
                }
                if (entries.isEmpty()) Text("Nessun arredo trovato.")
                key(group, query) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 350.dp)) {
                        items(entries, key = { it }) { id ->
                            val spec = furnitureCatalog.getValue(id)
                            TextButton(
                                onClick = { choose(id) }, modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 6.dp)
                            ) {
                                Canvas(Modifier.size(42.dp)) {
                                    val ratio = (spec.width / spec.depth).toFloat().coerceIn(0.6f, 3f)
                                    val width = size.width * minOf(1f, ratio)
                                    val depth = size.height * minOf(1f, 1f / ratio)
                                    val canvas = drawContext.canvas.nativeCanvas
                                    canvas.save()
                                    canvas.translate((size.width - width) / 2, (size.height - depth) / 2)
                                    canvas.drawFurnitureSymbol(id, width, depth, 1.dp.toPx())
                                    canvas.restore()
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(spec.name, style = MaterialTheme.typography.titleSmall)
                                    Text("${field(spec.width)} × ${field(spec.depth)} × ${field(spec.height)} m",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Annulla") } }
    )
}

@Composable
internal fun FurnitureDialog(
    plan: Floorplan, current: Furniture?, initialWall: String?, id: String, close: () -> Unit,
    save: (Floorplan) -> Unit
) {
    val shape = plan.geometry
    var initial by remember { mutableStateOf(current) }
    var choosing by remember { mutableStateOf(current == null) }
    if (choosing) {
        FurniturePicker(close = { if (initial == null) close() else choosing = false }) { type ->
            val spec = furnitureCatalog.getValue(type)
            initial = if (current != null) current.copy(type = type) else {
                val item = shape.defaultFurniture(id, type, initialWall ?: "W1")
                if (initialWall == null && !spec.suspended) {
                    item.copy(xM = shape.widthM / 2, yM = shape.depthM / 2)
                } else item
            }
            choosing = false
        }
        return
    }

    val original = initial ?: return
    val wall = original.wallId
    val count = if (current?.type == original.type && furnitureCatalog[original.type]?.suspended == false) {
        plan.furniture.count { it.type == original.type && it.wallId != wall }
    } else 0
    var align by remember(original.type) { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(current != null) }
    var x by remember { mutableStateOf(field(original.xM)) }
    var y by remember { mutableStateOf(field(original.yM)) }
    var width by remember { mutableStateOf(field(original.wM)) }
    var depth by remember { mutableStateOf(field(original.dM)) }
    var height by remember { mutableStateOf(field(original.hM)) }
    val result = runCatching {
        val item = original.copy(
            needsReview = false,
            xM = requireNotNull(measure(x, original.xM)) { "Inserisci X." },
            yM = requireNotNull(measure(y, original.yM)) { "Inserisci Y." },
            wM = requireNotNull(measure(width, original.wM)) { "Inserisci la larghezza." },
            dM = requireNotNull(measure(depth, original.dM)) { "Inserisci la profondità." },
            hM = requireNotNull(measure(height, original.hM)) { "Inserisci l’altezza." }
        )
        item.validate(shape)
        val next = plan.replace(item)
        if (!align) next else requireNotNull(next.alignLike(item)) {
            "Spazio insufficiente per allineare tutti gli arredi."
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(original.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ choosing = true }, Modifier.fillMaxWidth()) { Text("Cambia tipo") }
                Text("Retro verso ${directions.getValue(wall).lowercase()} · ${original.angle}°")
                if (count > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(align, onCheckedChange = { align = it })
                        Text("Stessa rotazione agli altri dello stesso tipo ($count)")
                    }
                    if (align) Text("Gli arredi vicino alle pareti potranno spostarsi verso l’interno.",
                        style = MaterialTheme.typography.bodySmall)
                }
                if (expanded) {
                    Text("Centro in metri dall’angolo in alto a sinistra", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Dimension("X", x, Modifier.weight(1f)) { x = it }
                        Dimension("Y", y, Modifier.weight(1f)) { y = it }
                    }
                    Dimension("Larghezza", width, Modifier.fillMaxWidth()) { width = it }
                    Dimension("Profondità", depth, Modifier.fillMaxWidth()) { depth = it }
                    Dimension("Altezza", height, Modifier.fillMaxWidth()) { height = it }
                } else {
                    Text("X $x · Y $y m\n$width × $depth × $height m")
                    TextButton({ expanded = true }) { Text("Modifica misure") }
                }
                if (current != null && current.confidence > 0) {
                    Text("Verifica profondità e altezza stimate.", style = MaterialTheme.typography.bodyMedium)
                }
                result.exceptionOrNull()?.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button({ save(result.getOrThrow()) }, enabled = result.isSuccess) { Text("Applica") } },
        dismissButton = { TextButton(close) { Text("Annulla") } }
    )
}
