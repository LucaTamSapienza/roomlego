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
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withSave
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
        val scale = min((size.width - 72.dp.toPx()) / width, (size.height - 72.dp.toPx()) / depth) * zoom
        fun screen(x: Double, y: Double) = center + pan + Offset(
            ((x - left - width / 2) * scale).toFloat(),
            ((y - top - depth / 2) * scale).toFloat()
        )
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 13.sp.toPx()
            textAlign = Paint.Align.CENTER
        }
        val native = drawContext.canvas.nativeCanvas
        val measure = Paint(label).apply {
            textSize = 11.sp.toPx()
            color = android.graphics.Color.rgb(186, 222, 214)
        }
        fun dimension(start: Offset, end: Offset, value: Double) {
            val tick = if (start.x == end.x) Offset(4.dp.toPx(), 0f) else Offset(0f, 4.dp.toPx())
            drawLine(Color.LightGray, start, end)
            for (p in listOf(start, end)) drawLine(Color.LightGray, p - tick, p + tick)
            val mid = (start + end) / 2f
            native.withSave {
                if (start.x == end.x) rotate(-90f, mid.x, mid.y)
                drawText("${number(value)} m", mid.x, mid.y - 5.dp.toPx(), measure)
            }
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
            if (rooms.size == 1) {
                val gap = 12.dp.toPx()
                dimension(a - Offset(0f, gap), Offset(c.x, a.y - gap), shape.widthM)
                dimension(a - Offset(gap, 0f), Offset(a.x - gap, c.y), shape.depthM)
            }
            val space = c.x - a.x - 12.dp.toPx()
            if (c.y - a.y > 32.dp.toPx() && space > 22.dp.toPx()) {
                val name = r.roomName.removePrefix("TEST · ")
                val short = if (label.measureText(name) <= space) name else
                    name.take(label.breakText(name, true, space - label.measureText("…"), null)) + "…"
                val dimensions = "${number(shape.widthM)} × ${number(shape.depthM)} m"
                val showSize = measure.measureText(dimensions) <= space && c.y - a.y > 44.dp.toPx()
                native.drawText(short, midpoint.x, midpoint.y + if (showSize) -2.dp.toPx() else 4.dp.toPx(), label)
                if (showSize) native.drawText(dimensions, midpoint.x, midpoint.y + 15.dp.toPx(), measure)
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
        val maxLength = 72.dp.toPx() / scale
        val unit = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(maxLength)))
        val meters = listOf(5.0, 2.0, 1.0).first { it * unit <= maxLength } * unit
        val start = Offset(14.dp.toPx(), size.height - 12.dp.toPx())
        val end = start + Offset((meters * scale).toFloat(), 0f)
        drawLine(Color.White, start, end, 2.dp.toPx())
        for (p in listOf(start, end)) drawLine(Color.White, p, p - Offset(0f, 5.dp.toPx()))
        native.drawText("${number(meters)} m", end.x + 32.dp.toPx(), end.y + 3.dp.toPx(), measure)
    }
}

private data class Entry(val opening: Opening, val center: String, val width: String)

@Composable
fun Editor(ui: Ui, model: RoomModel) {
    val room = ui.room!!
    val editable = !room.confirmed && ui.uid == room.authorUid
    Title(room.roomName)
    ui.archivedEdit?.let { local ->
        var reviewing by remember { mutableStateOf(false) }
        Text("Questa stanza è già pubblicata. La tua bozza locale è conservata.")
        TextButton({ reviewing = true }) { Text("Confronta bozza locale") }
        if (reviewing) AlertDialog(
            onDismissRequest = { reviewing = false },
            title = { Text("Bozza locale · v${local.version}") },
            text = {
                Column {
                    Plan(listOf(Placement(local.roomId)), listOf(local))
                    Text("${number(local.geometry.widthM)} × ${number(local.geometry.depthM)} m")
                    Text("${local.openings.size} aperture")
                }
            },
            confirmButton = { TextButton({ reviewing = false }) { Text("Conserva") } },
            dismissButton = { TextButton({ reviewing = false; model.discardArchivedEdit() }) { Text("Elimina bozza") } }
        )
    }
    val status = if (room.confirmed) "Confermata" else if (editable) "Pianta assistita" else "Sola lettura"
    Text("$status · v${room.version} · ${room.authorUid}", color = MaterialTheme.colorScheme.primary)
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
    room.telemetry?.let { telemetry ->
        var show by remember { mutableStateOf(false) }
        TextButton({ show = !show }) { Text(if (show) "Nascondi telemetria" else "Telemetria Edge") }
        if (show) {
            fun value(key: String) = telemetry[key]?.asDouble?.let(::number) ?: "—"
            Text("Ingresso ${value("input_bytes")} B · Cloud ${value("cloud_json_bytes")} B")
            Text("Decodifica ${value("server_decode_ms")} ms · Inferenza ${value("server_inference_ms")} ms")
            Text("Fusione ${value("server_fusion_ms")} ms · Sync ${value("server_cloud_sync_ms")} ms")
        }
    }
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
    fun insert(wall: String) {
        val id = generateSequence(1) { it + 1 }.map { "D$it" }.first { candidate ->
            entries.none { it.opening.id == candidate }
        }
        val center = (if (wall == "W1") meters(w) else meters(d))?.div(2) ?: return
        entries = entries + Entry(Opening(id, wall, center, 0.9), center.toString(), "0,9")
    }
    Text("Porta centrale · 90 cm", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (wall in listOf("W2", "W4")) {
            OutlinedButton({ insert(wall) }, Modifier.weight(1f), enabled = !ui.busy && (meters(d) ?: 0.0) >= 0.9) {
                Text(if (wall == "W2") "W2 · Destra" else "W4 · Sinistra")
            }
        }
    }
    if (room.roomName.startsWith("TEST ·") && entries.isNotEmpty()) {
        var clear by remember { mutableStateOf(false) }
        TextButton({ clear = true }) { Text("Rimuovi tutte le aperture") }
        if (clear) AlertDialog(
            onDismissRequest = { clear = false }, title = { Text("Ripulire la proposta?") },
            text = { Text("Rimuovi ${entries.size} aperture dalla bozza di test.") },
            confirmButton = { TextButton({ entries = emptyList(); clear = false }) { Text("Rimuovi") } },
            dismissButton = { TextButton({ clear = false }) { Text("Annulla") } }
        )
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
    OutlinedButton({ insert("W1") }, Modifier.fillMaxWidth(), enabled = !ui.busy && (meters(w) ?: 0.0) >= 0.9) {
        Text("Aggiungi porta")
    }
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
    val stale = layout.version != (detail.layout?.version ?: 0)
    val changed = ui.layoutDraft != null
    if (stale) Text("Bozza v${layout.version} · Cloud v${detail.layout?.version ?: 0}. Ripristina la versione Cloud per ripartire.",
        color = MaterialTheme.colorScheme.error)
    if (changed) {
        var restore by remember { mutableStateOf(false) }
        TextButton({ restore = true }, enabled = !ui.busy) { Text("Ripristina ultima versione") }
        if (restore) AlertDialog(
            onDismissRequest = { restore = false }, title = { Text("Eliminare la bozza 2D?") },
            text = { Text("Verrà mostrata l’ultima versione scaricata dal Cloud.") },
            confirmButton = { TextButton({ restore = false; model.restoreLayout() }) { Text("Ripristina") } },
            dismissButton = { TextButton({ restore = false }) { Text("Annulla") } }
        )
    }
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
    if (changed) Text("Bozza salvata sul dispositivo", color = MaterialTheme.colorScheme.primary)
    Button(model::saveLayout, Modifier.fillMaxWidth(), enabled = changed && !stale && !ui.busy && !ui.conflict) {
        Text("Salva planimetria")
    }
    if (available.isEmpty() || stale) return
    val anchors = plans.filter { it !in available }.flatMap { layout.freeDoors(it) }
    val targets = available.flatMap { layout.freeDoors(it) }
    if (anchors.isEmpty() || targets.isEmpty()) {
        Text("Serve una porta libera per ciascuna stanza da collegare.")
        return
    }
    Text("Scegli una porta della pianta, poi una porta di un’altra stanza. L’app ruota la stanza e allinea i centri. Tolleranza di larghezza 2 cm.")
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
