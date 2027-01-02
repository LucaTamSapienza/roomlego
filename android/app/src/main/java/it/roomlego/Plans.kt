package it.roomlego

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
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

internal data class PlanViewport(
    val size: IntSize, val bounds: Bounds, val margin: Float, val zoom: Float, val pan: Offset
) {
    val scale = min((size.width - margin).coerceAtLeast(1f) / bounds.width,
        (size.height - margin).coerceAtLeast(1f) / bounds.depth) * zoom
    fun project(x: Double, y: Double) = pan + Offset(
        size.width / 2f + ((x - bounds.left - bounds.width / 2) * scale).toFloat(),
        size.height / 2f + ((y - bounds.top - bounds.depth / 2) * scale).toFloat()
    )
}

internal fun PlanViewport.pickDoor(
    tap: Offset, touchRadius: Float, placements: List<Placement>, doors: List<Door>
): Door? {
    val byId = placements.associateBy { it.roomId }
    // A long door must be tappable at either jamb, even when zoomed in.
    return doors.mapNotNull { door ->
        val p = byId[door.room.roomId] ?: return@mapNotNull null
        val world = p.world(door.center)
        val delta = tap - project(world.x, world.y)
        val half = (door.opening.widthM * scale / 2).toFloat()
        val edge = if ((p.rotationDeg + door.direction) % 180 == 0)
            Offset(delta.x.coerceIn(-half, half), 0f) else Offset(0f, delta.y.coerceIn(-half, half))
        if ((delta - edge).getDistance() <= touchRadius) door to delta.getDistance() else null
    }.minByOrNull { it.second }?.first
}

@Composable
internal fun Plan(
    placements: List<Placement>, plans: List<Floorplan>, modifier: Modifier = Modifier,
    links: List<Link> = emptyList(), doors: List<Door> = emptyList(),
    selected: DoorRef? = null, entrance: DoorRef? = null, onPick: ((Door) -> Unit)? = null
) {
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
    val pick by rememberUpdatedState(onPick)
    val margin = 96.dp
    val map = modifier.fillMaxWidth().height(238.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF122347))
        .semantics {
            contentDescription = "Pianta di " + rooms.joinToString { it.second.roomName }
            if (onPick != null) customActions = doors.map { door ->
                CustomAccessibilityAction(door.caption(links, plans)) { onPick(door); true }
            }
        }
        .pointerInput(placements, doors, onPick != null) {
            if (pick != null) detectTapGestures { tap ->
                val view = PlanViewport(size, bounds, margin.toPx(), zoom, pan)
                view.pickDoor(tap, 26.dp.toPx(), placements, doors)?.let { pick?.invoke(it) }
            }
        }
        .pointerInput(placements) {
            detectTransformGestures { _, move, factor, _ ->
                zoom = (zoom * factor).coerceIn(1f, 6f)
                val limitX = size.width * (zoom - 1f) / 2
                val limitY = size.height * (zoom - 1f) / 2
                pan = Offset((pan.x + move.x).coerceIn(-limitX, limitX),
                    (pan.y + move.y).coerceIn(-limitY, limitY))
            }
        }
    Canvas(map) {
        val viewport = PlanViewport(IntSize(size.width.toInt(), size.height.toInt()), bounds, margin.toPx(), zoom, pan)
        val scale = viewport.scale
        fun screen(x: Double, y: Double) = viewport.project(x, y)
        val grid = 18.dp.toPx()
        for (x in 0..(size.width / grid).toInt()) for (y in 0..(size.height / grid).toInt()) {
            drawCircle(Color(0x244D86EA), 1.dp.toPx(), Offset(grid * x, grid * y))
        }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 13.sp.toPx()
            textAlign = Paint.Align.CENTER
        }
        val native = drawContext.canvas.nativeCanvas
        val measure = Paint(label).apply {
            textSize = 11.sp.toPx().coerceAtMost(14.dp.toPx())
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
        val gap = 26.dp.toPx()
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
        val markerText = Paint(label).apply {
            isFakeBoldText = true
            textSize = 12.dp.toPx()
            color = android.graphics.Color.rgb(10, 28, 57)
        }
        // Render the active opening last, so a nearby marker cannot obscure it.
        for (door in doors.sortedBy { it.ref == selected }) {
            val p = placements.firstOrNull { it.roomId == door.room.roomId } ?: continue
            val point = p.world(door.center)
            val at = screen(point.x, point.y)
            val active = door.ref == selected
            val home = door.ref == entrance
            val joint = links.any { it.anchor == door.ref }
            val ink = Color(0xFF122347)
            val color = when {
                active -> Color(0xFFFFCF61)
                home -> Color(0xFFFFE6A8)
                joint -> Color(0xFFBAD4FF)
                else -> Color(0xFFB8F4E2)
            }
            if (active) {
                val half = (door.opening.widthM * scale / 2).toFloat()
                val vector = if ((door.direction + p.rotationDeg) % 180 == 0) Offset(half, 0f) else Offset(0f, half)
                drawLine(color.copy(alpha = 0.35f), at - vector, at + vector, 24.dp.toPx())
                drawLine(color, at - vector, at + vector, 8.dp.toPx())
                drawCircle(Color.White, 21.dp.toPx(), at, style = Stroke(2.dp.toPx()))
            }
            val radius = if (active) 17.dp.toPx() else 14.dp.toPx()
            drawCircle(ink, radius + 1.5.dp.toPx(), at)
            drawCircle(color, radius, at)
            if (joint) {
                val x = Offset(8.dp.toPx(), 0f)
                val y = Offset(4.dp.toPx(), 4.dp.toPx())
                drawLine(ink, at - x, at + x, 2.dp.toPx())
                for (side in listOf(-1f, 1f)) {
                    val tip = at + x * side
                    drawLine(ink, tip, tip - y * side, 2.dp.toPx())
                    drawLine(ink, tip, tip - (x - y) * side, 2.dp.toPx())
                }
            } else if (home) {
                val roof = 8.dp.toPx()
                val dx = Offset(roof, 0f)
                val dy = Offset(0f, roof)
                drawLine(ink, at - dx, at - dy, 2.dp.toPx())
                drawLine(ink, at + dx, at - dy, 2.dp.toPx())
                drawRect(ink, at - dx * 0.65f, Size(roof * 1.3f, roof * 0.85f))
                drawRect(color, at - dx * 0.2f + dy * 0.35f, Size(roof * 0.4f, roof * 0.55f))
            } else {
                val id = door.opening.id.takeIf { it.length <= 3 } ?: "+"
                native.drawText(id, at.x, at.y - (markerText.ascent() + markerText.descent()) / 2, markerText)
            }
        }
        val maxLength = 60.dp.toPx() / scale
        val unit = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(maxLength)))
        val meters = listOf(5.0, 2.0, 1.0).first { it * unit <= maxLength } * unit
        val start = Offset(14.dp.toPx(), size.height - 12.dp.toPx())
        val end = start + Offset((meters * scale).toFloat(), 0f)
        drawLine(Color.White, start, end, 2.dp.toPx())
        for (p in listOf(start, end)) drawLine(Color.White, p, p - Offset(0f, 5.dp.toPx()))
        native.drawText("${number(meters)} m", end.x + 32.dp.toPx(), end.y + 3.dp.toPx(), measure)
    }
}
