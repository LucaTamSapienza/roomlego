package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.math.BigDecimal

private fun field(value: Double) = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.', ',')

@Composable
fun FurniturePanel(
    shape: Geometry,
    items: List<Furniture>,
    editable: Boolean,
    removedIds: Set<String> = emptySet(),
    onRemoveDuplicates: (Set<String>) -> Unit = {},
    onUndoReview: () -> Unit = {},
    onChange: (List<Furniture>) -> Unit
) {
    var selected by remember { mutableStateOf<Furniture?>(null) }
    var editing by remember { mutableStateOf(false) }
    HorizontalDivider()
    Text("Arredi · ${items.size}", style = MaterialTheme.typography.titleMedium)
    if (editable) {
        val duplicates = remember(items) { furnitureDuplicates(items) }
        var reviewing by remember(items) { mutableStateOf(false) }
        OutlinedButton({ reviewing = true }, Modifier.fillMaxWidth(), enabled = duplicates.isNotEmpty()) {
            Text("Rivedi possibili doppioni (${duplicates.size})")
        }
        if (removedIds.isNotEmpty()) {
            TextButton(onUndoReview) { Text("Annulla rimozioni dei doppioni") }
        }
        if (reviewing) {
            DuplicateReview(shape, duplicates, { reviewing = false }) { ids ->
                onRemoveDuplicates(ids)
                reviewing = false
            }
        }
    }
    if (items.isNotEmpty()) {
        Text("Larghezza × profondità × altezza. Per i suggerimenti Edge, profondità e altezza iniziali sono convenzionali.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    for (wall in listOf("W1", "W2", "W3", "W4")) {
        val group = items.filter { it.wallId == wall }.sortedBy { it.offset(shape) }
        if (group.isEmpty()) continue
        Text(wall, color = MaterialTheme.colorScheme.primary)
        for (item in group) {
            key(item.id) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${item.name} · ${item.id}", style = MaterialTheme.typography.titleSmall)
                        Text("Centro ${number(item.offset(shape))} m", style = MaterialTheme.typography.bodyMedium)
                        Text("${number(item.wM)} × ${number(item.dM)} × ${number(item.hM)} m",
                            style = MaterialTheme.typography.bodyMedium)
                        if (item.needsReview) Text("Da verificare · vicino a un angolo",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (editable) TextButton({ selected = item; editing = true }) { Text("Modifica") }
                }
            }
        }
    }
    if (!editable) return
    OutlinedButton({ selected = null; editing = true }, Modifier.fillMaxWidth(), enabled = items.size + removedIds.size < 512) {
        Text("Aggiungi arredo")
    }
    if (editing) {
        val current = selected
        val id = current?.id ?: generateSequence(1) { it + 1 }.map { "F$it" }
            .first { candidate -> candidate !in removedIds && items.none { it.id == candidate } }
        FurnitureDialog(shape, current, id, { editing = false }, { updated ->
            onChange(if (current == null) items + updated else items.map { if (it.id == id) updated else it })
            editing = false
        }, {
            onChange(items.filterNot { it.id == id })
            editing = false
        })
    }
}

@Composable
private fun DuplicateReview(
    shape: Geometry,
    duplicates: List<FurnitureDuplicate>,
    close: () -> Unit,
    apply: (Set<String>) -> Unit
) {
    var index by remember { mutableIntStateOf(0) }
    var removals by remember { mutableStateOf(emptySet<String>()) }
    val pair = duplicates.getOrNull(index)
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Possibili doppioni · ${minOf(index + 1, duplicates.size)}/${duplicates.size}") },
        text = {
            key(index) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pair != null) {
                        Text("Area in comune · ${number(pair.overlap * 100)}% dell’ingombro più piccolo")
                        DuplicateDetails("Da conservare", pair.keep, shape)
                        HorizontalDivider()
                        DuplicateDetails("Possibile doppione", pair.remove, shape)
                        OutlinedButton({ index++ }, Modifier.fillMaxWidth()) { Text("Tieni entrambi") }
                        Button({
                            removals = removals + pair.remove.id
                            index++
                        }, Modifier.fillMaxWidth()) { Text("Rimuovi ${pair.remove.id}") }
                    } else {
                        Text("Rimozioni selezionate · ${removals.size}")
                        if (removals.isNotEmpty()) Text(removals.joinToString(", "))
                    }
                }
            }
        },
        confirmButton = {
            if (pair == null && removals.isNotEmpty()) {
                Button({ apply(removals) }) { Text("Applica alla bozza") }
            }
        },
        dismissButton = { TextButton(close) { Text(if (removals.isEmpty()) "Chiudi" else "Annulla") } }
    )
}

@Composable
private fun DuplicateDetails(label: String, item: Furniture, shape: Geometry) {
    Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    Text("${item.name} · ${item.id} · ${item.wallId}", style = MaterialTheme.typography.titleMedium)
    Text("Centro ${number(item.offset(shape))} m · Detector ${field(item.confidence)}")
    Text("${number(item.wM)} × ${number(item.dM)} × ${number(item.hM)} m")
}

@Composable
private fun FurnitureDialog(
    shape: Geometry, current: Furniture?, id: String, close: () -> Unit,
    save: (Furniture) -> Unit, remove: () -> Unit
) {
    var wall by remember { mutableStateOf(current?.wallId ?: "W1") }
    var type by remember { mutableStateOf(current?.type) }
    var menu by remember { mutableStateOf(false) }
    var center by remember { mutableStateOf(current?.let { field(it.offset(shape)) }.orEmpty()) }
    var width by remember { mutableStateOf(current?.let { field(it.wM) }.orEmpty()) }
    var depth by remember { mutableStateOf(current?.let { field(it.dM) }.orEmpty()) }
    var height by remember { mutableStateOf(current?.let { field(it.hM) }.orEmpty()) }
    val result = runCatching {
        val kind = requireNotNull(type) { "Scegli una tipologia." }
        val offset = requireNotNull(meters(center)) { "Inserisci il centro in metri." }
        val w = requireNotNull(meters(width)) { "Inserisci la larghezza." }
        val d = requireNotNull(meters(depth)) { "Inserisci la profondità." }
        val h = requireNotNull(meters(height)) { "Inserisci l’altezza." }
        val item = if (current != null && current.wallId == wall && offset == current.offset(shape) &&
            current.dM == d) {
            current.copy(type = kind, wM = w, hM = h, needsReview = false)
        } else shape.placeFurniture(id, kind, wall, offset, w, d, h, current?.confidence ?: 0.0)
        item.validate(shape)
        item
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (current == null) "Nuovo arredo" else "Arredo · $id") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton({ menu = true }, Modifier.fillMaxWidth()) {
                        Text(furnitureNames[type] ?: type ?: "Scegli tipologia")
                    }
                    DropdownMenu(menu, { menu = false }) {
                        furnitureNames.forEach { (key, name) ->
                            DropdownMenuItem(text = { Text(name) }, onClick = { type = key; menu = false })
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (idWall in listOf("W1", "W2", "W3", "W4")) {
                        FilterChip(wall == idWall, { wall = idWall }, { Text(idWall) })
                    }
                }
                Text("Centro dall’inizio di $wall in senso orario. Parete di ${number(shape.length(wall))} m.")
                if (current != null && current.confidence > 0) {
                    Text("Suggerimento Edge · verifica profondità e altezza convenzionali.",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Dimension("Centro", center, Modifier.fillMaxWidth()) { center = it }
                Dimension("Larghezza lungo la parete", width, Modifier.fillMaxWidth()) { width = it }
                Dimension("Profondità", depth, Modifier.fillMaxWidth()) { depth = it }
                Dimension("Altezza", height, Modifier.fillMaxWidth()) { height = it }
                if (current?.needsReview == true) Text("Controlla l’angolo prima di applicare le misure.")
                result.exceptionOrNull()?.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (current != null) TextButton(remove) { Text("Rimuovi arredo") }
            }
        },
        confirmButton = { Button({ save(result.getOrThrow()) }, enabled = result.isSuccess) { Text("Applica") } },
        dismissButton = { TextButton(close) { Text("Annulla") } }
    )
}
