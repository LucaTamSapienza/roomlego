package it.roomlego

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.min

private fun number(n: Double) = String.format(Locale.ITALY, "%.2f", n)

@Composable
private fun Plan(placements: List<Placement>, plans: List<Floorplan>) {
    if (placements.isEmpty()) return
    val rooms = placements.mapNotNull { p -> plans.find { it.roomId == p.roomId }?.let { p to it } }
    if (rooms.isEmpty()) return
    val bounds = rooms.map { (p, r) -> p.bounds(r.geometry) }
    val left = bounds.minOf { it.left }
    val top = bounds.minOf { it.top }
    val width = bounds.maxOf { it.right } - left
    val depth = bounds.maxOf { it.bottom } - top
    var zoom by remember(placements) { mutableFloatStateOf(1f) }
    var pan by remember(placements) { mutableStateOf(Offset.Zero) }
    Canvas(Modifier.fillMaxWidth().height(238.dp).clip(RoundedCornerShape(16.dp))
        .background(Color(0xFF192C30)).pointerInput(placements) {
            detectTransformGestures { _, move, factor, _ ->
                zoom = (zoom * factor).coerceIn(1f, 6f)
                pan = if (zoom == 1f) Offset.Zero else pan + move
            }
        }) {
        val scale = min((size.width - 28.dp.toPx()) / width, (size.height - 28.dp.toPx()) / depth) * zoom
        fun screen(x: Double, y: Double) = center + pan + Offset(
            ((x - left - width / 2) * scale).toFloat(),
            ((y - top - depth / 2) * scale).toFloat()
        )
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 13.dp.toPx()
            textAlign = Paint.Align.CENTER
        }
        for ((p, r) in rooms) {
            val shape = r.geometry
            val b = p.bounds(shape)
            val a = screen(b.left, b.top)
            val c = screen(b.right, b.bottom)
            drawRect(Color(0xFF315057), a, Size(c.x - a.x, c.y - a.y))
            drawRect(Color(0xFFC9DFDA), a, Size(c.x - a.x, c.y - a.y),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            val midpoint = (a + c) / 2f
            val native = drawContext.canvas.nativeCanvas
            if (c.y - a.y > 44.dp.toPx()) {
                native.drawText(r.roomName.take(20), midpoint.x, midpoint.y - 3.dp.toPx(), label)
                native.drawText("${number(shape.widthM)} × ${number(shape.depthM)} m",
                    midpoint.x, midpoint.y + 15.dp.toPx(), label)
            }
        }
        for ((p, r) in rooms) {
            for (opening in r.openings) {
                fun endpoint(sign: Int): Offset {
                    val point = r.geometry.onWall(opening.wallId, opening.offsetM + sign * opening.widthM / 2)
                    val world = p.world(point)
                    return screen(world.x, world.y)
                }
                val color = if (opening.type == "door") Color(0xFF80E4C0) else Color(0xFF87C7FF)
                drawLine(color, endpoint(-1), endpoint(1), 5.dp.toPx())
            }
        }
    }
}

private data class Entry(val opening: Opening, val center: String, val width: String)

@Composable
fun Editor(ui: Ui, model: RoomModel) {
    val room = ui.room!!
    val editable = !room.confirmed && ui.uid == room.authorUid
    Title(room.roomName)
    Text(if (room.confirmed) "Confermata · v${room.version}" else if (editable) "Pianta assistita" else "Proposta · sola lettura")
    if (room.syncStatus == "PENDING_SYNC") {
        Text("In attesa del Cloud. Salva le modifiche e aggiorna l’edificio prima di pubblicare.")
    }
    var w by remember(room.requestId) { mutableStateOf(room.geometry.widthM.toString()) }
    var d by remember(room.requestId) { mutableStateOf(room.geometry.depthM.toString()) }
    var entries by remember(room.requestId) {
        mutableStateOf(room.openings.map { Entry(it, it.offsetM.toString(), it.widthM.toString()) })
    }
    val result = runCatching {
        val openings = entries.map {
            it.opening.copy(
                offsetM = requireNotNull(meters(it.center)) { "Inserisci il centro di ogni apertura." },
                widthM = requireNotNull(meters(it.width)) { "Inserisci la larghezza di ogni apertura." }
            )
        }
        room.edited(requireNotNull(meters(w)) { "Controlla la larghezza." },
            requireNotNull(meters(d)) { "Controlla la profondità." }, openings)
    }
    val preview = result.getOrNull()
    Plan(listOf(Placement(room.roomId)), listOf(preview ?: room))
    Text("Porte in verde · Finestre in azzurro", style = MaterialTheme.typography.bodyMedium)
    if (!editable) {
        for (opening in room.openings) {
            Text("${opening.id} · ${opening.wallId} · Centro ${number(opening.offsetM)} m · ${number(opening.widthM)} m")
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Dimension("Larghezza", w, Modifier.weight(1f)) { w = it }
        Dimension("Profondità", d, Modifier.weight(1f)) { d = it }
    }
    Text("Pareti in senso orario, da W1 in alto. Misura il centro dall’inizio della parete.")
    for ((index, entry) in entries.withIndex()) {
        key(entry.opening.id) {
            val opening = entry.opening
            fun replace(value: Entry) {
                entries = entries.toMutableList().apply { set(index, value) }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${if (opening.type == "door") "Porta" else "Finestra"} ${opening.id}", Modifier.weight(1f))
                TextButton({ entries = entries - entry }) { Text("Elimina") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (wall in listOf("W1", "W2", "W3", "W4")) {
                    FilterChip(wall == opening.wallId,
                        { replace(entry.copy(opening = opening.copy(wallId = wall))) }, { Text(wall) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Dimension("Centro", entry.center, Modifier.weight(1f)) { replace(entry.copy(center = it)) }
                Dimension("Larghezza", entry.width, Modifier.weight(1f)) { replace(entry.copy(width = it)) }
            }
        }
    }
    OutlinedButton({
        val id = generateSequence(1) { it + 1 }.map { "D$it" }.first { candidate ->
            entries.none { it.opening.id == candidate }
        }
        entries = entries + Entry(Opening(id, "W1", 1.0, 0.9), "1", "0,9")
    }, Modifier.fillMaxWidth()) { Text("Aggiungi porta") }
    result.exceptionOrNull()?.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    OutlinedButton({ model.saveRoom(preview!!, false) }, Modifier.fillMaxWidth(),
        enabled = preview != null && !ui.busy) { Text("Salva modifiche locali") }
    Button({ model.saveRoom(preview!!, true) }, Modifier.fillMaxWidth(),
        enabled = preview != null && !ui.busy && room.syncStatus == "SYNCED" && !ui.conflict) {
        Text("Conferma e pubblica v1")
    }
}

@Composable
fun Builder(ui: Ui, model: RoomModel) {
    val layout = ui.layout!!
    val detail = ui.detail!!
    val plans = detail.rooms.filter { it.confirmed }
    val available = plans.filter { room -> layout.rooms.none { it.roomId == room.roomId } }
    var anchor by remember(layout) { mutableStateOf<Door?>(null) }
    var issue by remember(layout) { mutableStateOf<String?>(null) }
    Title("Planimetria · v${layout.version}")
    if (plans.isEmpty()) {
        Text("Conferma una stanza per iniziare.")
        return
    }
    if (layout.rooms.isEmpty()) {
        Text("Scegli la prima stanza.")
        for (room in plans) {
            OutlinedButton({ model.changeLayout(layout.first(room)) }, Modifier.fillMaxWidth()) { Text(room.roomName) }
        }
        return
    }
    Plan(layout.rooms, plans)
    val reachable = layout.reachable().size
    Text("${number(layout.totalAreaM2)} m² · $reachable su ${layout.rooms.size} stanze raggiungibili")
    fun name(id: String) = plans.find { it.roomId == id }?.roomName ?: id
    for (link in layout.connections) {
        Text("${name(link.fromRoomId)} · ${link.fromDoorId} ↔ ${name(link.toRoomId)} · ${link.toDoorId}")
    }
    val changed = layout != detail.layout
    if (changed) Text("Modifiche da salvare", color = MaterialTheme.colorScheme.primary)
    Button(model::saveLayout, Modifier.fillMaxWidth(), enabled = changed && !ui.busy && !ui.conflict) {
        Text("Salva planimetria")
    }
    if (changed) {
        TextButton({ model.changeLayout(detail.layout ?: detail.emptyLayout()) }, enabled = !ui.busy) {
            Text("Ripristina ultima versione")
        }
    }
    if (available.isEmpty()) return
    val anchors = plans.filter { it !in available }.flatMap { layout.freeDoors(it) }
    val targets = available.flatMap { layout.freeDoors(it) }
    if (anchors.isEmpty() || targets.isEmpty()) {
        Text("Serve una porta libera per ciascuna stanza da collegare.")
        return
    }
    Text("Scegli una porta della pianta")
    for (door in anchors) {
        FilterChip(anchor == door, { anchor = door; issue = null }, { Text(door.label()) })
    }
    if (anchor != null) {
        Text("Aggancia una stanza")
        issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        for (door in targets) {
            OutlinedButton({
                runCatching { layout.snap(anchor!!, door, plans) }
                    .onSuccess(model::changeLayout)
                    .onFailure { issue = it.message }
            }, Modifier.fillMaxWidth()) { Text(door.label()) }
        }
    }
}

private fun Door.label() = "${room.roomName} · ${opening.id} · ${opening.wallId} · ${number(opening.widthM)} m"
