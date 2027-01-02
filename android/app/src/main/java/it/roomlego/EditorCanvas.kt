package it.roomlego

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withSave
import kotlin.math.min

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
    locate: Int, openingsOnly: Boolean = false,
    batch: Set<PlanElement>? = null, moveMode: Boolean = false,
    onPreview: ((Floorplan?) -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val shown = plan.visiblePlan(openingsOnly)
    val shape = plan.geometry
    val multiple = batch != null
    val dragTarget = if (moveMode && !multiple && !openingsOnly) selected else null
    val highlights = batch ?: setOfNotNull(selected)
    var zoom by remember(shape) { mutableFloatStateOf(1f) }
    var pan by remember(shape) { mutableStateOf(Offset.Zero) }
    var moving by remember(plan, editable, openingsOnly, multiple, moveMode, dragTarget) {
        mutableStateOf<Floorplan?>(null)
    }
    val preview by rememberUpdatedState(onPreview)
    val selection by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val commit by rememberUpdatedState(onMove)
    val error by rememberUpdatedState(onError)
    val description = when {
        multiple -> "Pianta della stanza. Elementi selezionati ${highlights.size}"
        moveMode -> "${selected?.let { plan.label(it) }.orEmpty()}. Trascina da qualsiasi punto della pianta."
        else -> selected?.let { plan.label(it) } ?: "Pianta della stanza"
    }
    var viewport by remember { mutableStateOf(Size.Zero) }
    val pad = with(LocalDensity.current) {
        val margin = 34.dp.toPx()
        if (viewport == Size.Zero) margin else min(margin, viewport.minDimension / 5f)
    }
    LaunchedEffect(moveMode) {
        if (moveMode) {
            zoom = 1f
            pan = Offset.Zero
        }
    }
    LaunchedEffect(locate) {
        if (moveMode || multiple) return@LaunchedEffect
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
        .editorGrid()
        .semantics {
            contentDescription = if (moveMode) description else "$description. Per selezionare un elemento usa Elenco."
        }
        .pointerInput(plan, editable, openingsOnly, multiple, moveMode, dragTarget, pad) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val map = projection(shape, Size(size.width.toFloat(), size.height.toFloat()), pad, zoom, pan)
                val point = map.meters(down.position)
                val radius = 15.dp.toPx() / map.scale
                val target = if (moveMode) dragTarget else shown.hit(point, radius, if (multiple) null else selection)
                val movable = !multiple && target.canDrag(selection, editable)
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
                        if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                        val finger = event.changes.firstOrNull { it.id == down.id }
                        if (event.changes.count { it.pressed || it.previousPressed } > 1) {
                            multi = true
                            moving = null
                            preview?.invoke(null)
                            val oldZoom = zoom
                            zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                            val center = event.calculateCentroid(useCurrent = false)
                            val scaledPan = if (moveMode && center != Offset.Unspecified) {
                                val anchor = center - Offset(size.width / 2f, size.height / 2f)
                                anchor + (pan - anchor) * (zoom / oldZoom)
                            } else pan
                            panTo(scaledPan + event.calculatePan())
                        } else if (!multi && finger != null) {
                            val delta = finger.position - down.position
                            if (!dragged && delta.getDistance() > viewConfiguration.touchSlop) {
                                dragged = true
                            }
                            if (dragged && movable && target != null) {
                                moving = plan.move(target, Point(delta.x / map.scale, delta.y / map.scale))
                                preview?.invoke(moving)
                            } else if (dragged && zoom > 1f) {
                                panTo(initialPan + delta)
                            }
                        }
                        if (dragged || multi) {
                            event.changes.forEach { it.consume() }
                        } else if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) {
                            return@awaitEachGesture
                        }
                    } while (event.changes.any { it.pressed })
                    if (!multi && !dragged && !moveMode) {
                        if (multiple) target?.let(select)
                        else select(shown.tap(point, radius, selection))
                    }
                    if (!multi && dragged && movable && target != null) {
                        val result = moving
                        if (result != null) commit(result, target)
                        else error("Spazio insufficiente. Verifica le misure.")
                    }
                } finally {
                    moving = null
                    preview?.invoke(null)
                }
            }
        }) {
        val map = projection(shape, size, pad, zoom, pan)
        val active = moving
        val errors = if (active == null || selected == null) invalid else invalid - selected
        drawEditorPlan(active?.visiblePlan(openingsOnly) ?: shown, map, highlights, errors, zoom == 1f, colors)
    }
}

private fun DrawScope.drawEditorPlan(
    plan: Floorplan, map: Projection, selected: Set<PlanElement>, invalid: Set<PlanElement>, labels: Boolean,
    colors: ColorScheme
) {
    val ink = Color(0xFF252623)
    val focus = editorBlue
    val danger = colors.error
    val paper = Color(0xFFFCFBF8)
    val g = plan.geometry
    val corner = map.point(Point(g.widthM, g.depthM))
    drawRect(paper, map.origin, Size(corner.x - map.origin.x, corner.y - map.origin.y))
    val native = drawContext.canvas.nativeCanvas
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink.toArgb()
        textAlign = Paint.Align.CENTER
        textSize = min(13.sp.toPx(), 19.dp.toPx())
        isFakeBoldText = true
        fontFeatureSettings = "tnum"
    }
    for (wall in directions.keys) {
        val from = map.point(g.onWall(wall, 0.0))
        val to = map.point(g.onWall(wall, g.length(wall)))
        val active = PlanElement.Wall(wall) in selected
        drawLine(if (active) focus else ink, from, to, if (active) 8.dp.toPx() else 6.dp.toPx())
        if (labels && (wall == "W1" || wall == "W2" || active)) {
            val vertical = wall == "W2" || wall == "W4"
            val direction = if (wall == "W1" || wall == "W4") -1f else 1f
            val normal = if (vertical) Offset(direction, 0f) else Offset(0f, direction)
            val guide = normal * min(23.dp.toPx(), size.minDimension / 7f)
            val tick = normal * 7.dp.toPx()
            val ruler = if (active) focus else Color(0xFFACADA9)
            val mid = (from + to) / 2f + guide
            text.color = if (active) focus.toArgb() else Color(0xFF575855).toArgb()
            val label = "${number(g.length(wall))} m"
            val half = text.measureText(label) / 2
            val span = (to - from).getDistance()
            if (span > 2 * half + 20.dp.toPx()) {
                val gap = (to - from) * ((half + 10.dp.toPx()) / span)
                drawLine(ruler, from + guide, mid - gap, 1.dp.toPx())
                drawLine(ruler, mid + gap, to + guide, 1.dp.toPx())
                for (end in listOf(from, to)) drawLine(ruler, end + guide - tick, end + guide + tick, 1.dp.toPx())
            }
            native.withSave {
                translate(mid.x, mid.y)
                if (vertical) rotate(-90f)
                drawText(label, 0f, -(text.ascent() + text.descent()) / 2, text)
            }
        }
    }
    val placement = Placement(plan.roomId)
    for (item in plan.furniture.sortedBy { PlanElement.Item(it.id) in selected }) {
        val target = PlanElement.Item(item.id)
        val active = target in selected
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
        if (active) {
            val gap = Offset(4.dp.toPx(), 4.dp.toPx())
            val outer = Size(box.width + 2 * gap.x, box.height + 2 * gap.y)
            val radius = CornerRadius(8.dp.toPx())
            drawRoundRect(focus.copy(alpha = .18f), start - gap, outer, radius)
            drawRoundRect(Color.White, start - gap, outer, radius, style = Stroke(5.dp.toPx()))
            drawRoundRect(outline, start - gap, outer, radius, style = Stroke(2.5.dp.toPx()))
        }
        if (active || target in invalid || item.needsReview) {
            drawRect(outline, start, box, style = Stroke(if (active) 3.dp.toPx() else 1.5.dp.toPx()))
        }
        if (target in invalid) {
            val anchor = map.point(g.onWall(item.wallId, item.offset(g).coerceIn(0.0, g.length(item.wallId))))
            drawCircle(danger, 6.dp.toPx(), anchor)
        }
    }
    for (opening in plan.openings.sortedBy { PlanElement.Aperture(it.id) in selected }) {
        val target = PlanElement.Aperture(opening.id)
        val wall = opening.wallId
        val length = g.length(wall)
        val from = map.point(g.onWall(wall, (opening.offsetM - opening.widthM / 2).coerceIn(0.0, length)))
        val to = map.point(g.onWall(wall, (opening.offsetM + opening.widthM / 2).coerceIn(0.0, length)))
        val active = target in selected
        val color = when {
            target in invalid -> danger
            active -> focus
            else -> Color(0xFF5F615E)
        }
        drawLine(paper, from, to, 8.dp.toPx())
        if (opening.kind == OpeningKind.WINDOW) {
            val edge = if (from.x == to.x) Offset(4.dp.toPx(), 0f) else Offset(0f, 4.dp.toPx())
            for (shift in listOf(-edge, Offset.Zero, edge)) {
                drawLine(color, from + shift, to + shift, 1.dp.toPx())
            }
        } else if (opening.kind != OpeningKind.DOOR) {
            drawLine(paper, from, to, 5.dp.toPx())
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
        for (point in listOf(from, to)) drawLine(color, point - tick, point + tick, 1.5.dp.toPx())
        if (active) {
            drawLine(color, from, to, 8.dp.toPx())
            if (selected.size == 1) {
                val label = "${number(opening.widthM)} m"
                val width = text.measureText(label) + 32.dp.toPx()
                val height = 30.dp.toPx()
                val normal = when (wall) {
                    "W1" -> Offset(0f, -1f)
                    "W2" -> Offset(1f, 0f)
                    "W3" -> Offset(0f, 1f)
                    else -> Offset(-1f, 0f)
                }
                val mid = (from + to) / 2f
                val clearance = (if (normal.x == 0f) height else width) / 2 + 12.dp.toPx()
                val outside = mid + normal * clearance
                // On a side wall the chip may not fit between the opening and the screen edge.
                val center = if (outside.x < width / 2 || outside.x > size.width - width / 2 ||
                    outside.y < height / 2 || outside.y > size.height - height / 2) {
                    mid - normal * clearance
                } else outside
                val x = center.x.coerceIn(width / 2, maxOf(width / 2, size.width - width / 2))
                val y = center.y.coerceIn(height / 2, maxOf(height / 2, size.height - height / 2))
                drawRoundRect(Color.Black, Offset(x - width / 2, y - height / 2), Size(width, height),
                    CornerRadius(height / 2))
                text.color = Color.White.toArgb()
                native.drawText(label, x, y - (text.ascent() + text.descent()) / 2, text)
            }
        }
        if (target in invalid) drawCircle(color, 6.dp.toPx(), (from + to) / 2f)
    }
    // Keep the orientation visible when an opening crosses the back of a selected item.
    for (item in plan.furniture) {
        val target = PlanElement.Item(item.id)
        if (target !in selected) continue
        val edge = Point(0.0, -item.dM / 2).rotate(item.angle)
        val back = map.point(Point(item.xM, item.yM) + edge)
        val halfWidth = min(9.dp.toPx(), (item.wM * map.scale * .32).toFloat())
        val half = if (item.angle % 180 == 0) Offset(halfWidth, 0f) else Offset(0f, halfWidth)
        drawLine(if (target in invalid) danger else focus, back - half, back + half, 5.dp.toPx())
        drawLine(Color.White, back - half, back + half, 2.dp.toPx())
    }
}
