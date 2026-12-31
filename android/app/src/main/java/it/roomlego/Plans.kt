package it.roomlego

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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

fun number(n: Double) = String.format(Locale.ITALY, "%.2f", n)

@Composable
internal fun Plan(placements: List<Placement>, plans: List<Floorplan>, links: List<Link> = emptyList()) {
    if (placements.isEmpty()) return
    val rooms = placements.mapNotNull { p -> plans.find { it.roomId == p.roomId }?.let { p to it } }
    if (rooms.isEmpty()) return
    val bounds = rooms.map { (p, r) -> p.bounds(r.geometry) }.reduce(Bounds::union)
    val left = bounds.left
    val top = bounds.top
    val width = bounds.width
    val depth = bounds.depth
    var zoom by remember(placements) { mutableFloatStateOf(1f) }
    var pan by remember(placements) { mutableStateOf(Offset.Zero) }
    Canvas(Modifier.fillMaxWidth().height(238.dp).clip(RoundedCornerShape(16.dp))
        .background(Color(0xFF122347)).pointerInput(placements) {
            detectTransformGestures { _, move, factor, _ ->
                zoom = (zoom * factor).coerceIn(1f, 6f)
                val limitX = size.width * (zoom - 1f) / 2
                val limitY = size.height * (zoom - 1f) / 2
                pan = Offset((pan.x + move.x).coerceIn(-limitX, limitX),
                    (pan.y + move.y).coerceIn(-limitY, limitY))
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
        val gap = 12.dp.toPx()
        val corner = screen(left, top)
        val opposite = screen(bounds.right, bounds.bottom)
        dimension(corner - Offset(0f, gap), Offset(opposite.x, corner.y - gap), width)
        dimension(corner - Offset(gap, 0f), Offset(corner.x - gap, opposite.y), depth)
        for ((p, r) in rooms) {
            val shape = r.geometry
            val b = p.bounds(shape)
            val a = screen(b.left, b.top)
            val c = screen(b.right, b.bottom)
            drawRect(Color(0xFF294782), a, Size(c.x - a.x, c.y - a.y))
            drawRect(Color(0xFFD8E1FF), a, Size(c.x - a.x, c.y - a.y),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            for (item in r.furniture) {
                val center = p.world(Point(item.xM, item.yM))
                val pos = screen(center.x, center.y)
                native.drawFurniture(item, p, pos.x, pos.y, scale.toFloat(), 1.dp.toPx())
            }
            val midpoint = (a + c) / 2f
            val space = c.x - a.x - 12.dp.toPx()
            if (c.y - a.y > 32.dp.toPx() && space > 22.dp.toPx()) {
                val name = r.roomName
                val short = if (label.measureText(name) <= space) name else
                    name.take(label.breakText(name, true, space - label.measureText("…"), null)) + "…"
                val dimensions = "${number(shape.widthM)} × ${number(shape.depthM)} m"
                val showSize = measure.measureText(dimensions) <= space && c.y - a.y > 44.dp.toPx()
                val halfWidth = maxOf(label.measureText(short), if (showSize) measure.measureText(dimensions) else 0f) / 2
                val halfHeight = if (showSize) 20.dp.toPx() else 12.dp.toPx()
                val padding = 4.dp.toPx()
                drawRoundRect(Color(0xF0122347), midpoint - Offset(halfWidth + padding, halfHeight),
                    Size(2 * (halfWidth + padding), 2 * halfHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(padding))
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
                val from = endpoint(-1)
                val to = endpoint(1)
                val linked = links.any {
                    (it.fromRoomId == r.roomId && it.fromDoorId == opening.id) ||
                        (it.toRoomId == r.roomId && it.toDoorId == opening.id)
                }
                if (linked) {
                    drawLine(Color(0xFF294782), from, to, 7.dp.toPx())
                    val jamb = if (from.x == to.x) Offset(6.dp.toPx(), 0f) else Offset(0f, 6.dp.toPx())
                    for (end in listOf(from, to)) drawLine(Color(0xFF80E4C0), end - jamb, end + jamb, 3.dp.toPx())
                } else {
                    val color = if (opening.type == "door") Color(0xFF80E4C0) else Color(0xFF87C7FF)
                    drawLine(color, from, to, 5.dp.toPx())
                }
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

@Composable
fun Builder(ui: Ui, model: RoomModel) {
    val layout = ui.layout!!
    val detail = ui.detail!!
    val plans = detail.rooms.filter { it.confirmed }
    val available = plans.filter { room -> layout.rooms.none { it.roomId == room.roomId } }
    var replacing by remember(layout) { mutableStateOf(false) }
    var detaching by remember(layout) { mutableStateOf(false) }
    var preview by remember(layout) { mutableStateOf<Layout?>(null) }
    var anchor by remember(layout) { mutableStateOf<Door?>(null) }
    var issue by remember(layout) { mutableStateOf<String?>(null) }
    val links = if (layout.connections.size == 1) "1 collegamento" else "${layout.connections.size} collegamenti"
    BlueprintHeader("PLANIMETRIA   /   V${layout.version}",
        if (layout.rooms.isEmpty()) "Unisci le stanze" else "${number(layout.totalAreaM2)} m²",
        if (layout.rooms.isEmpty()) "Collega le porte in comune per costruire la pianta dell’edificio."
        else "${layout.rooms.size} di ${plans.size} stanze · $links")
    val missing = layout.rooms.any { p -> plans.none { it.roomId == p.roomId } }
    val stale = missing || layout.version != (detail.layout?.version ?: 0)
    val changed = ui.layoutDraft != null
    if (missing) Text("Una stanza non è più disponibile. Ripristina la planimetria salvata.",
        color = MaterialTheme.colorScheme.error)
    else if (stale) Text("Bozza v${layout.version} · Cloud v${detail.layout?.version ?: 0}. Ripristina la versione Cloud per ripartire.",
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
    if (missing) return
    if (detail.rooms.any { !it.confirmed && it.authorUid == ui.uid }) {
        Text("Manca una stanza? Aprila e scegli ⋮ → Pubblica per poterla collegare.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (plans.isEmpty()) {
        Text("Pubblica una stanza per iniziare.")
        return
    }
    if (layout.rooms.isEmpty() || replacing) {
        SectionHeading("Scegli la prima stanza", if (replacing)
            "Potrai ripristinare la pianta precedente fino al salvataggio."
            else "Puoi iniziare dall’ingresso o dal corridoio.")
        if (replacing) TextButton({ replacing = false }) { Text("Annulla") }
        for (room in available) {
            OutlinedCard({
                model.changeLayout(if (replacing) layout.replaceFirst(room) else layout.first(room))
            }, Modifier.fillMaxWidth(), enabled = !ui.busy && !stale) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RoomThumbnail(room)
                    Column(Modifier.weight(1f)) {
                        Text(room.roomName, style = MaterialTheme.typography.titleMedium)
                        Text("${number(room.geometry.widthM)} × ${number(room.geometry.depthM)} m",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("＋", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        return
    }
    Plan(layout.rooms, plans, layout.connections)
    View3DButton(layout.rooms, plans, detail.name)
    val reachable = layout.reachable().size
    val reach = if (layout.rooms.size == 1) "1 stanza raggiungibile" else "$reachable su ${layout.rooms.size} stanze raggiungibili"
    SectionHeading(reach, "Verde per le porte, azzurro per le finestre.")
    fun name(id: String) = plans.find { it.roomId == id }?.roomName ?: id
    for (link in layout.connections) {
        Text("${name(link.fromRoomId)} · ${link.fromDoorId} ↔ ${name(link.toRoomId)} · ${link.toDoorId}")
    }
    if (!stale && layout.rooms.size == 1 && available.isNotEmpty()) {
        OutlinedButton({ replacing = true }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
            Text("Cambia stanza iniziale")
        }
    }
    val last = layout.connections.lastOrNull()
    val detachable = layout.rooms.filter { layout.canDetach(it.roomId) }
    if (!stale && changed && last != null && last !in detail.layout?.connections.orEmpty() &&
        layout.canDetach(last.toRoomId)) {
        TextButton({ model.changeLayout(layout.detach(last.toRoomId, plans)) }, enabled = !ui.busy) {
            Text("Annulla ultimo collegamento")
        }
    } else if (!stale && detachable.isNotEmpty()) {
        OutlinedButton({ detaching = true }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
            Text("Scollega stanza")
        }
    }
    if (detaching) {
        val close = { detaching = false }
        AlertDialog(onDismissRequest = close, title = { Text("Scollega stanza") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("La stanza rimane nell’elenco. Puoi ricollegarla da un’altra porta prima di salvare.")
                if (detachable.size < layout.rooms.size) Text("Puoi scollegare solo stanze con al massimo un collegamento.")
                for (p in detachable) {
                    OutlinedButton({
                        close()
                        model.changeLayout(layout.detach(p.roomId, plans))
                    }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text(name(p.roomId)) }
                }
            }
        }, confirmButton = { TextButton(close) { Text("Annulla") } })
    }
    if (changed) Text("Bozza salvata sul dispositivo", color = MaterialTheme.colorScheme.primary)
    Button(model::saveLayout, Modifier.fillMaxWidth(), enabled = changed && !stale && !ui.busy && !ui.conflict) {
        Text("Salva planimetria")
    }
    if (available.isEmpty() || stale) return
    val anchors = plans.filter { it !in available }.flatMap { layout.freeDoors(it) }
    val targets = available.flatMap { layout.freeDoors(it) }
    if (anchors.isEmpty() || targets.isEmpty()) {
        Text(if (anchors.isEmpty() && layout.rooms.size == 1)
            "La stanza iniziale non ha porte libere. Puoi cambiarla per iniziare da un’altra stanza."
            else "Serve una porta libera per ciascuna stanza da collegare.")
        return
    }
    SectionHeading("1   Porta di partenza", "Scegli la porta in comune. Le pareti sono indicate come nell’editor della stanza.")
    for (door in anchors) {
        val compatible = targets.any { door.fits(it) }
        FilterChip(anchor == door, { anchor = door; issue = null }, {
            Text(door.label() + if (compatible) "" else " · Nessuna larghezza compatibile")
        }, enabled = !ui.busy && compatible)
    }
    if (anchor != null) {
        SectionHeading("2   Porta di arrivo", "L’app allinea i centri e ruota la stanza. Le larghezze possono differire al massimo di 2 cm.")
        issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        for (door in targets.filter { anchor!!.fits(it) }) {
            OutlinedButton({
                runCatching { layout.snap(anchor!!, door, plans) }
                    .onSuccess { preview = it; issue = null }
                    .onFailure { issue = it.message }
            }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text(door.label()) }
        }
    }
    preview?.let { next ->
        val link = next.connections.last()
        val close = { preview = null }
        AlertDialog(onDismissRequest = close, title = { Text("Anteprima collegamento") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Plan(next.rooms, plans, next.connections)
                Text("${name(link.fromRoomId)} · ${link.fromDoorId} ↔ ${name(link.toRoomId)} · ${link.toDoorId}")
                Text("Salva la planimetria per condividere questa disposizione.")
            }
        }, confirmButton = {
            TextButton({ close(); model.changeLayout(next) }, enabled = !ui.busy) { Text("Collega") }
        }, dismissButton = { TextButton(close) { Text("Cambia porta") } })
    }
}

private fun Door.label() = "${room.roomName} · ${directions[opening.wallId]} · ${opening.kind.label} ${opening.id} · ${number(opening.widthM)} m"
