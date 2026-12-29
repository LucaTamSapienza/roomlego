package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.math.BigDecimal

internal fun field(value: Double) = BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP)
    .stripTrailingZeros().toPlainString().replace('.', ',')

// Conserva i valori originali se l’utente ha modificato solo un altro campo.
private fun measure(input: String, original: Double?) =
    if (original != null && field(original) == input) original else meters(input)

internal fun Floorplan.description(target: PlanElement): String = when (target) {
    is PlanElement.Wall -> "${number(geometry.length(target.id))} m"
    is PlanElement.Aperture -> opening(target).let {
        "Centro ${number(it.offsetM)} m · Larghezza ${number(it.widthM)} m"
    }
    is PlanElement.Item -> item(target).let {
        "Centro ${number(it.offset(geometry))} m · ${number(it.wM)} × ${number(it.dM)} × ${number(it.hM)} m"
    }
}

@Composable
internal fun ElementList(
    plan: Floorplan, selected: PlanElement?, invalid: Set<PlanElement>, editable: Boolean, duplicates: Int,
    close: () -> Unit, select: (PlanElement) -> Unit, review: () -> Unit, clear: () -> Unit
) {
    val targets = remember(plan) { plan.targets() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Elementi della stanza") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                if (duplicates > 0) item {
                    FilledTonalButton(review, Modifier.fillMaxWidth()) { Text("Doppioni · $duplicates") }
                }
                items(targets) { target ->
                    val warning = when {
                        target in invalid -> "Da correggere"
                        target is PlanElement.Item && plan.item(target).needsReview -> "Da verificare"
                        target is PlanElement.Aperture && plan.opening(target).needsReview -> "Da verificare"
                        else -> null
                    }
                    val label = if (selected == target) "${plan.label(target)} · Selezionato" else plan.label(target)
                    TextButton({ select(target) }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(label, style = MaterialTheme.typography.titleSmall)
                            Text(plan.description(target), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (warning != null) Text(warning, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    HorizontalDivider()
                }
                if (editable && plan.roomName.startsWith("TEST ·") && plan.openings.isNotEmpty()) item {
                    TextButton(clear) { Text("Rimuovi tutte le aperture") }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Chiudi") } }
    )
}

@Composable
internal fun DuplicateReview(
    shape: Geometry, duplicates: List<FurnitureDuplicate>, close: () -> Unit, apply: (Set<String>) -> Unit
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
                        DuplicateDetails("Da conservare", pair.keep, shape)
                        HorizontalDivider()
                        DuplicateDetails("Possibile doppione", pair.remove, shape)
                        OutlinedButton({ index++ }, Modifier.fillMaxWidth()) { Text("Tieni entrambi") }
                        Button({
                            removals = removals + pair.remove.id
                            index++
                        }, Modifier.fillMaxWidth()) { Text("Rimuovi il secondo") }
                    } else {
                        Text("Rimozioni selezionate · ${removals.size}")
                        for (match in duplicates.filter { it.remove.id in removals }) {
                            val item = match.remove
                            Text("${item.name} · ${directions.getValue(item.wallId)} · ${number(item.offset(shape))} m")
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
private fun DuplicateDetails(label: String, item: Furniture, shape: Geometry) {
    Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    Text("${item.name} · ${directions.getValue(item.wallId)}", style = MaterialTheme.typography.titleMedium)
    Text("Centro ${number(item.offset(shape))} m · Punteggio ${field(item.confidence)}")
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

@Composable
internal fun OpeningDialog(plan: Floorplan, current: Opening, close: () -> Unit, save: (Opening) -> Unit) {
    var wall by remember { mutableStateOf(current.wallId) }
    var center by remember { mutableStateOf(field(current.offsetM)) }
    var width by remember { mutableStateOf(field(current.widthM)) }
    val offset = measure(center, current.offsetM)
    val span = measure(width, current.widthM)
    val next = if (offset != null && span != null) current.copy(
        wallId = wall, offsetM = offset, widthM = span, needsReview = false
    ) else null
    val valid = next != null && PlanElement.Aperture(current.id) !in plan.replace(next).invalidTargets()
    AlertDialog(onDismissRequest = close, title = { Text(if (current.type == "door") "Porta" else "Finestra") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
internal fun FurnitureDialog(
    shape: Geometry, current: Furniture?, initialWall: String, id: String, close: () -> Unit,
    save: (Furniture) -> Unit
) {
    val initial = remember { current ?: shape.defaultFurniture(id, "desk", initialWall) }
    var wall by remember { mutableStateOf(initialWall) }
    var type by remember { mutableStateOf(initial.type) }
    var menu by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(current != null) }
    var center by remember { mutableStateOf(field(initial.offset(shape))) }
    var width by remember { mutableStateOf(field(initial.wM)) }
    var depth by remember { mutableStateOf(field(initial.dM)) }
    var height by remember { mutableStateOf(field(initial.hM)) }
    val result = runCatching {
        val offset = requireNotNull(measure(center, current?.offset(shape))) { "Inserisci il centro in metri." }
        val w = requireNotNull(measure(width, current?.wM)) { "Inserisci la larghezza." }
        val d = requireNotNull(measure(depth, current?.dM)) { "Inserisci la profondità." }
        val h = requireNotNull(measure(height, current?.hM)) { "Inserisci l’altezza." }
        val item = if (current != null && current.wallId == wall && offset == current.offset(shape) &&
            current.dM == d) {
            current.copy(type = type, wM = w, hM = h, needsReview = false)
        } else shape.placeFurniture(id, type, wall, offset, w, d, h, current?.confidence ?: 0.0)
        item.validate(shape)
        item
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (current == null) "Nuovo arredo" else "Modifica arredo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton({ menu = true }, Modifier.fillMaxWidth()) {
                        Text(furnitureNames[type] ?: type)
                    }
                    DropdownMenu(menu, { menu = false }) {
                        furnitureNames.forEach { (key, name) ->
                            DropdownMenuItem(text = { Text(name) }, onClick = {
                                if (current == null && key != type) {
                                    val defaults = shape.defaultFurniture(id, key, wall)
                                    width = field(defaults.wM)
                                    depth = field(defaults.dM)
                                    height = field(defaults.hM)
                                }
                                type = key
                                menu = false
                            })
                        }
                    }
                }
                WallField(shape, wall) {
                    if (current == null && center == field(shape.length(wall) / 2)) {
                        center = field(shape.length(it) / 2)
                    }
                    wall = it
                }
                if (expanded) {
                    Dimension("Centro", center, Modifier.fillMaxWidth()) { center = it }
                    Dimension("Larghezza", width, Modifier.fillMaxWidth()) { width = it }
                    Dimension("Profondità", depth, Modifier.fillMaxWidth()) { depth = it }
                    Dimension("Altezza", height, Modifier.fillMaxWidth()) { height = it }
                } else {
                    Text("Centro $center m · $width × $depth × $height m")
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
