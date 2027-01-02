package it.roomlego

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

@Composable
internal fun ConnectionMap(layout: Layout, plans: List<Floorplan>, doors: List<Door>, selected: DoorRef?,
                           alignment: WallAlignment?, onPick: ((Door) -> Unit)?) {
    val rooms = remember(layout.rooms, plans) {
        val byId = plans.associateBy { it.roomId }
        layout.rooms.mapNotNull { p -> byId[p.roomId]?.let { p to it } }
    }
    if (rooms.isEmpty()) return
    val bounds = remember(rooms) { rooms.map { (p, r) -> p.bounds(r.geometry) }.reduce(Bounds::union) }
    var zoom by remember(layout.rooms) { mutableFloatStateOf(1f) }
    var pan by remember(layout.rooms) { mutableStateOf(Offset.Zero) }
    val pick by rememberUpdatedState(onPick)
    val margin = 52.dp
    Canvas(Modifier.fillMaxSize().semantics {
        contentDescription = "Pianta di " + rooms.joinToString { it.second.roomName }
        if (onPick != null) customActions = doors.map { door ->
            CustomAccessibilityAction(door.caption(layout.connections, plans)) { onPick(door); true }
        }
    }.pointerInput(layout.rooms, doors, onPick != null) {
        if (onPick != null) detectTapGestures { point ->
            val viewport = PlanViewport(size, bounds, margin.toPx(), zoom, pan)
            viewport.pickDoor(point, 26.dp.toPx(), layout.rooms, doors)?.let { pick?.invoke(it) }
        }
    }.pointerInput(layout.rooms) {
        detectTransformGestures { _, move, factor, _ ->
            zoom = (zoom * factor).coerceIn(1f, 6f)
            val limit = Offset(size.width * (zoom - 1f) / 2, size.height * (zoom - 1f) / 2)
            pan = Offset((pan.x + move.x).coerceIn(-limit.x, limit.x), (pan.y + move.y).coerceIn(-limit.y, limit.y))
        }
    }) {
        val viewport = PlanViewport(IntSize(size.width.toInt(), size.height.toInt()), bounds, margin.toPx(), zoom, pan)
        val ink = Color(0xFF262624)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = min(14.sp.toPx(), 19.dp.toPx())
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val native = drawContext.canvas.nativeCanvas
        for ((placement, room) in rooms) {
            val b = placement.bounds(room.geometry)
            val start = viewport.project(b.left, b.top)
            val end = viewport.project(b.right, b.bottom)
            val box = Size(end.x - start.x, end.y - start.y)
            val fill = when {
                room.roomId == alignment?.link?.toRoomId -> Color(0xFFE1EBFF)
                alignment != null -> Color.White
                else -> Color(0xFFF6EFE4)
            }
            drawRect(fill, start, box)
            if (alignment == null) {
                for (item in room.furniture) {
                    val point = placement.world(Point(item.xM, item.yM))
                    val center = viewport.project(point.x, point.y)
                    native.drawFurniture(item, placement, center.x, center.y, viewport.scale.toFloat(), 1.dp.toPx())
                }
            }
            drawRect(ink, start, box, style = Stroke(5.dp.toPx()))
            for (opening in room.openings) {
                fun endpoint(sign: Int): Offset {
                    val point = room.geometry.onWall(opening.wallId, opening.offsetM + sign * opening.widthM / 2)
                    val world = placement.world(point)
                    return viewport.project(world.x, world.y)
                }
                val a = endpoint(-1)
                val c = endpoint(1)
                drawLine(fill, a, c, 6.dp.toPx())
                if (opening.kind == OpeningKind.WINDOW) {
                    val edge = if (a.x == c.x) Offset(3.dp.toPx(), 0f) else Offset(0f, 3.dp.toPx())
                    drawLine(ink, a - edge, c - edge, 1.dp.toPx())
                    drawLine(ink, a + edge, c + edge, 1.dp.toPx())
                }
            }
            val space = box.width - 22.dp.toPx()
            if (space < 16.dp.toPx() || box.height < 30.dp.toPx()) continue
            val name = room.roomName
            val label = if (paint.measureText(name) <= space) name else
                name.take(paint.breakText(name, true, space - paint.measureText("…"), null)) + "…"
            val mid = (start + end) / 2f
            val w = paint.measureText(label) + 18.dp.toPx()
            val h = 28.dp.toPx()
            if (alignment == null) {
                drawRoundRect(Color.White, mid - Offset(w / 2, h / 2), Size(w, h), CornerRadius(8.dp.toPx()))
            }
            native.drawText(label, mid.x, mid.y - (paint.ascent() + paint.descent()) / 2, paint)
        }
        if (alignment != null) {
            val anchor = rooms.find { it.first.roomId == alignment.link.fromRoomId }
            if (anchor != null) drawGuide(viewport, anchor.first.bounds(anchor.second.geometry), alignment.side)
        }
        for (door in doors.sortedBy { it.ref == selected }) {
            val p = layout.rooms.firstOrNull { it.roomId == door.room.roomId } ?: continue
            val world = p.world(door.center)
            val center = viewport.project(world.x, world.y)
            val active = door.ref == selected
            val home = door.ref == layout.entrance
            val linked = layout.connections.any { it.anchor == door.ref }
            if (active) {
                val half = (door.opening.widthM * viewport.scale / 2).toFloat()
                val vector = if ((door.direction + p.rotationDeg) % 180 == 0) Offset(half, 0f) else Offset(0f, half)
                drawLine(editorBlue, center - vector, center + vector, 8.dp.toPx())
                drawCircle(editorBlue.copy(alpha = .2f), 29.dp.toPx(), center)
            }
            val dark = home || linked
            val fill = if (active) editorBlue else if (dark) Color.Black else Color.White
            val outline = if (active || dark) Color.White else Color.Black
            drawCircle(outline, 22.dp.toPx(), center)
            drawCircle(fill, 20.dp.toPx(), center)
            val unit = 1.dp.toPx()
            fun segment(x: Int, y: Int, x2: Int, y2: Int) {
                drawLine(outline, center + Offset(x * unit, y * unit), center + Offset(x2 * unit, y2 * unit),
                    2.dp.toPx(), StrokeCap.Round)
            }
            when {
                home -> {
                    segment(-8, 0, 0, -8)
                    segment(0, -8, 8, 0)
                    segment(-6, -2, -6, 8)
                    segment(-6, 8, 6, 8)
                    segment(6, 8, 6, -2)
                }
                active || linked -> {
                    segment(-7, 0, -2, 5)
                    segment(-2, 5, 7, -5)
                }
                else -> {
                    segment(-7, 0, 7, 0)
                    segment(0, -7, 0, 7)
                }
            }
        }
    }
}

private fun DrawScope.drawGuide(view: PlanViewport, bounds: Bounds, side: String) {
    val topLeft = view.project(bounds.left, bounds.top)
    val bottomRight = view.project(bounds.right, bounds.bottom)
    val x = when (side) {
        "Bordo destro" -> bottomRight.x
        "Bordo sinistro" -> topLeft.x
        else -> null
    }
    val y = when (side) {
        "Bordo superiore" -> topLeft.y
        "Bordo inferiore" -> bottomRight.y
        else -> null
    }
    val dashed = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    if (x != null) drawLine(editorBlue, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx(), pathEffect = dashed)
    if (y != null) drawLine(editorBlue, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), pathEffect = dashed)
}
