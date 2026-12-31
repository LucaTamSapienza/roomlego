package it.roomlego

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withSave
import kotlin.math.min

private val ink = Color(0xFF142545)
private val focus = Color(0xFF2049D9)
private val danger = Color(0xFFB32D23)
private val door = Color(0xFF168657)
private val window = Color(0xFF147BB0)

private class Projection(val scale: Double, val origin: Offset) {
    fun point(p: Point) = origin + Offset((p.x * scale).toFloat(), (p.y * scale).toFloat())
    fun meters(p: Offset) = Point((p.x - origin.x) / scale, (p.y - origin.y) / scale)
}

private fun projection(shape: Geometry, size: Size, pad: Float, zoom: Float, pan: Offset): Projection {
    val scale = min((size.width - 2 * pad).coerceAtLeast(1f) / shape.widthM,
        (size.height - 2 * pad).coerceAtLeast(1f) / shape.depthM) * zoom
    val origin = Offset((size.width - shape.widthM * scale).toFloat() / 2,
        (size.height - shape.depthM * scale).toFloat() / 2)
    return Projection(scale, origin + pan)
}

@Composable
internal fun EditorCanvas(
    plan: Floorplan, selected: PlanElement?, editable: Boolean, invalid: Set<PlanElement>,
    onSelect: (PlanElement?) -> Unit, onMove: (Floorplan, PlanElement) -> Unit, onError: (String) -> Unit,
    locate: Int, openingsOnly: Boolean = false
) {
    val shown = plan.visiblePlan(openingsOnly)
    val shape = plan.geometry
    var zoom by remember(shape) { mutableFloatStateOf(1f) }
    var pan by remember(shape) { mutableStateOf(Offset.Zero) }
    var moving by remember(plan, editable, openingsOnly) { mutableStateOf<Floorplan?>(null) }
    val selection by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val commit by rememberUpdatedState(onMove)
    val error by rememberUpdatedState(onError)
    val description = selected?.let { plan.label(it) } ?: "Pianta della stanza"
    var viewport by remember { mutableStateOf(Size.Zero) }
    val pad = with(LocalDensity.current) { 38.dp.toPx() }
    LaunchedEffect(locate) {
        val target = selected as? PlanElement.Item ?: return@LaunchedEffect
        if (locate == 0 || viewport == Size.Zero) return@LaunchedEffect
        val item = plan.item(target)
        val bounds = item.footprint(Placement(plan.roomId))
        val scale = projection(shape, viewport, pad, 1f, Offset.Zero).scale
        val fit = min(viewport.width / (bounds.width * scale), viewport.height / (bounds.depth * scale))
        zoom = (fit * 0.65).toFloat().coerceIn(1f, 4f)
        val map = projection(shape, viewport, pad, zoom, Offset.Zero)
        val delta = viewport.center - map.point(Point(item.xM, item.yM))
        val limits = viewport.center * (zoom - 1f)
        pan = Offset(delta.x.coerceIn(-limits.x, limits.x), delta.y.coerceIn(-limits.y, limits.y))
    }
    Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))
        .onSizeChanged { viewport = Size(it.width.toFloat(), it.height.toFloat()) }
        .background(Color(0xFFE6ECF7))
        .semantics { contentDescription = "$description. Per selezionare un elemento usa Elenco." }
        .pointerInput(plan, editable, openingsOnly) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val map = projection(shape, Size(size.width.toFloat(), size.height.toFloat()), pad, zoom, pan)
                val point = map.meters(down.position)
                val radius = 15.dp.toPx() / map.scale
                val target = shown.hit(point, radius, selection)
                val movable = target.canDrag(selection, editable)
                fun panTo(next: Offset) {
                    val limit = Offset(size.width * (zoom - 1) / 2, size.height * (zoom - 1) / 2)
                    pan = Offset(next.x.coerceIn(-limit.x, limit.x), next.y.coerceIn(-limit.y, limit.y))
                }
                val initialPan = pan
                var dragged = false
                var multi = false
                try {
                    do {
                        val event = awaitPointerEvent()
                        val finger = event.changes.firstOrNull { it.id == down.id }
                        if (event.changes.count { it.pressed } > 1) {
                            multi = true
                            moving = null
                            zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                            panTo(pan + event.calculatePan())
                        } else if (!multi && finger != null) {
                            val delta = finger.position - down.position
                            if (!dragged && delta.getDistance() > viewConfiguration.touchSlop) {
                                dragged = true
                            }
                            if (dragged && movable && target != null) {
                                moving = plan.move(target, Point(delta.x / map.scale, delta.y / map.scale))
                            } else if (dragged && zoom > 1f) {
                                panTo(initialPan + delta)
                            }
                        }
                        if (dragged || multi) event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    if (!multi && !dragged) select(shown.tap(point, radius, selection))
                    if (!multi && dragged && movable && target != null) {
                        val result = moving
                        if (result != null) commit(result, target)
                        else error("Spazio insufficiente. Verifica le misure.")
                    }
                } finally {
                    moving = null
                }
            }
        }) {
        val map = projection(shape, size, pad, zoom, pan)
        val active = moving
        val errors = if (active == null || selected == null) invalid else invalid - selected
        drawEditorPlan(active?.visiblePlan(openingsOnly) ?: shown, map, selected, errors, zoom == 1f)
    }
}

private fun DrawScope.drawEditorPlan(
    plan: Floorplan, map: Projection, selected: PlanElement?, invalid: Set<PlanElement>, labels: Boolean
) {
    val g = plan.geometry
    val corner = map.point(Point(g.widthM, g.depthM))
    drawRect(Color.White, map.origin, Size(corner.x - map.origin.x, corner.y - map.origin.y))
    val native = drawContext.canvas.nativeCanvas
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(20, 37, 69)
        textAlign = Paint.Align.CENTER
        textSize = 12.sp.toPx()
        isFakeBoldText = true
    }
    for ((wall, name) in directions) {
        val from = map.point(g.onWall(wall, 0.0))
        val to = map.point(g.onWall(wall, g.length(wall)))
        val active = selected == PlanElement.Wall(wall)
        drawLine(if (active) focus else ink, from, to, if (active) 8.dp.toPx() else 4.dp.toPx())
        if (labels) {
            val mid = (from + to) / 2f
            val vertical = wall == "W2" || wall == "W4"
            val direction = if (wall == "W1" || wall == "W4") -1 else 1
            val gap = 19.dp.toPx() * direction
            val label = "$name · ${number(g.length(wall))} m"
            val available = if (vertical) size.height else size.width
            native.withSave {
                translate(mid.x + (if (vertical) gap else 0f), mid.y + (if (vertical) 0f else gap))
                if (vertical) rotate(-90f)
                drawText(if (text.measureText(label) <= available - 16.dp.toPx()) label else name,
                    0f, -(text.ascent() + text.descent()) / 2, text)
            }
        }
    }
    val placement = Placement(plan.roomId)
    for (item in plan.furniture.sortedBy { selected == PlanElement.Item(it.id) }) {
        val target = PlanElement.Item(item.id)
        val active = selected == target
        val b = item.footprint(placement)
        val start = map.point(Point(b.left, b.top))
        val end = map.point(Point(b.right, b.bottom))
        val box = Size(end.x - start.x, end.y - start.y)
        val outline = when {
            target in invalid -> danger
            active -> focus
            item.needsReview -> Color(0xFFAD640F)
            else -> Color(0xFF597876)
        }
        val mid = (start + end) / 2f
        native.drawFurniture(item, placement, mid.x, mid.y, map.scale.toFloat(), 1.dp.toPx())
        if (active || target in invalid || item.needsReview) {
            drawRect(outline, start, box, style = Stroke(if (active) 3.dp.toPx() else 1.5.dp.toPx()))
        }
        if (active) {
            val edge = Point(0.0, -item.dM / 2).rotate(item.angle)
            val back = map.point(Point(item.xM, item.yM) + edge)
            drawCircle(focus, 4.dp.toPx(), back)
        }
        if (target in invalid) {
            val anchor = map.point(g.onWall(item.wallId, item.offset(g).coerceIn(0.0, g.length(item.wallId))))
            drawCircle(danger, 6.dp.toPx(), anchor)
        }
    }
    for (opening in plan.openings.sortedBy { selected == PlanElement.Aperture(it.id) }) {
        val target = PlanElement.Aperture(opening.id)
        val wall = opening.wallId
        val length = g.length(wall)
        val from = map.point(g.onWall(wall, (opening.offsetM - opening.widthM / 2).coerceIn(0.0, length)))
        val to = map.point(g.onWall(wall, (opening.offsetM + opening.widthM / 2).coerceIn(0.0, length)))
        val color = if (target in invalid) danger else if (opening.type == "door") door else window
        if (selected == target) drawLine(ink, from, to, 14.dp.toPx())
        drawLine(color, from, to, 7.dp.toPx())
        if (opening.kind == OpeningKind.WINDOW) {
            drawLine(Color.White, from, to, 2.dp.toPx())
        } else if (opening.kind != OpeningKind.DOOR) {
            drawLine(Color.White, from, to, 5.dp.toPx())
            val path = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))
            drawLine(color, from, to, 1.5.dp.toPx(), pathEffect = path)
            if (opening.kind == OpeningKind.ARCH) {
                val inside = Offset(from.y - to.y, to.x - from.x) * .16f
                val arch = androidx.compose.ui.graphics.Path().apply {
                    moveTo(from.x, from.y)
                    val mid = (from + to) / 2f + inside
                    quadraticTo(mid.x, mid.y, to.x, to.y)
                }
                drawPath(arch, color, style = Stroke(1.5.dp.toPx()))
            }
        } else {
            // Conventional door symbol. Capture does not determine the hinge side.
            val span = (to - from).getDistance()
            val depth = if (wall == "W1" || wall == "W3") corner.y - map.origin.y else corner.x - map.origin.x
            if (span in 10.dp.toPx()..depth) {
                val angle = when (wall) { "W1" -> 0f; "W2" -> 90f; "W3" -> 180f; else -> 270f }
                drawArc(color.copy(alpha = .7f), angle, 90f, false, from - Offset(span, span),
                    Size(span * 2, span * 2), style = Stroke(1.dp.toPx()))
                drawLine(color, from, from + Offset(from.y - to.y, to.x - from.x), 1.5.dp.toPx())
            }
        }
        val tick = if (from.x == to.x) Offset(6.dp.toPx(), 0f) else Offset(0f, 6.dp.toPx())
        for (point in listOf(from, to)) drawLine(color, point - tick, point + tick, 3.dp.toPx())
        if (target in invalid || selected == target) drawCircle(color, 6.dp.toPx(), (from + to) / 2f)
    }
}
