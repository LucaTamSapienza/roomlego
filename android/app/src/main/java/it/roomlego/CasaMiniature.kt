package it.roomlego

import androidx.core.graphics.createBitmap
import androidx.core.content.res.ResourcesCompat
import androidx.compose.ui.platform.LocalContext
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

internal data class CasaImageKey(val rooms: List<Room3D>, val overhead: Boolean, val density: Float)
internal data class CasaImage(val bitmap: Bitmap, val scale: Double)

// Scoped to the active account and server. An eviction must not recycle a bitmap still being drawn.
internal class CasaImages : LruCache<CasaImageKey, CasaImage>(10 * 1024 * 1024) {
    override fun sizeOf(key: CasaImageKey, value: CasaImage) = value.bitmap.allocationByteCount
}

internal val LocalCasaImages = staticCompositionLocalOf { CasaImages() }

private fun CasaImageKey.render(size: IntSize): CasaImage {
    val ratio = minOf(1f, 1280f / maxOf(size.width, size.height))
    val image = createBitmap(ceil(size.width * ratio).toInt(), ceil(size.height * ratio).toInt())
    val camera = CasaProjection(rooms, overhead, image.width.toDouble(), image.height.toDouble())
    CasaPainter(AndroidCanvas(image), camera, density * ratio).draw(rooms)
    image.prepareToDraw()
    return CasaImage(image, camera.scale)
}

@Composable
internal fun CasaMiniature(
    rooms: List<Room3D>,
    modifier: Modifier = Modifier,
    overhead: Boolean = false,
    selected: String? = null,
    onRoom: ((String) -> Unit)? = null
) {
    val callback by rememberUpdatedState(onRoom)
    val context = LocalContext.current
    val face = remember(context) { ResourcesCompat.getFont(context, R.font.figtree_700) ?: Typeface.DEFAULT_BOLD }
    val map = remember(rooms, overhead, onRoom != null, selected) {
        CasaMap(rooms, overhead, onRoom != null, selected)
    }
    val touch = if (onRoom == null) Modifier else Modifier.pointerInput(map) {
        detectTapGestures { point -> map.hit(point)?.let { callback?.invoke(it) } }
    }
    val images = LocalCasaImages.current
    val density = LocalDensity.current.density
    val key = remember(rooms, overhead, density) { CasaImageKey(map.rooms, overhead, density) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var raster by remember(images, key) { mutableStateOf(images.get(key)) }
    LaunchedEffect(images, key, viewport) {
        val size = viewport
        if (size.width <= 0 || size.height <= 0 || key.rooms.isEmpty()) return@LaunchedEffect
        val current = raster
        if (current != null) {
            // While the sheet moves, project the previous image to the new viewport.
            // Rerender only if a larger scale is actually needed after settling.
            delay(120)
            val requested = CasaProjection(key.rooms, overhead, size.width.toDouble(), size.height.toDouble())
            val scale = requested.scale * minOf(1.0, 1280.0 / maxOf(size.width, size.height))
            if (scale <= current.scale * 1.08) return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.Default) { key.render(size) }
        images.put(key, rendered)
        raster = rendered
    }
    Box(modifier.clipToBounds().onSizeChanged { viewport = it }, contentAlignment = Alignment.Center) {
        val image = raster
        if (image == null) {
            if (map.rooms.isNotEmpty()) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            return@Box
        }
        Canvas(Modifier.matchParentSize().then(touch).drawWithCache {
            val width = size.width
            val height = size.height
            if (width <= 0f || height <= 0f) {
                map.clear()
                return@drawWithCache onDrawBehind {}
            }
            val camera = CasaProjection(map.rooms, overhead, width.toDouble(), height.toDouble())
            val zoom = (camera.scale / image.scale).toFloat()
            val dx = (width - image.bitmap.width * zoom) / 2
            val dy = (height - image.bitmap.height * zoom) / 2
            val destination = RectF(dx, dy, width - dx, height - dy)
            val filter = Paint(Paint.FILTER_BITMAP_FLAG)
            val labels = map.layout(camera, RectF(0f, 0f, width, height), 14.5.sp.toPx(), 1.dp.toPx(), face)
            onDrawBehind {
                val canvas = drawContext.canvas.nativeCanvas
                canvas.drawBitmap(image.bitmap, null, destination, filter)
                map.rooms.find { it.plan.roomId == selected }?.let { room ->
                    val g = room.plan.geometry
                    val outline = android.graphics.Path()
                    val corners = listOf(Point(0.0, 0.0), Point(g.widthM, 0.0), Point(g.widthM, g.depthM), Point(0.0, g.depthM))
                    for ((index, corner) in corners.withIndex()) {
                        val point = camera.project(room.placement.world(corner))
                        if (index == 0) outline.moveTo(point.x.toFloat(), point.y.toFloat())
                        else outline.lineTo(point.x.toFloat(), point.y.toFloat())
                    }
                    outline.close()
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    paint.color = 0x24316deb
                    canvas.drawPath(outline, paint)
                    paint.color = 0xff316deb.toInt()
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2.dp.toPx()
                    canvas.drawPath(outline, paint)
                }
                labels?.draw(canvas)
            }
        }) {}
    }
}

private class CasaMap(source: List<Room3D>, val overhead: Boolean, val interactive: Boolean, val selected: String?) {
    val rooms = source.filter { room ->
        val p = room.placement
        val g = room.plan.geometry
        p.rotationDeg in listOf(0, 90, 180, 270) && p.originXM.isFinite() && p.originYM.isFinite() &&
            g.widthM.isFinite() && g.depthM.isFinite() && g.widthM > 0 && g.depthM > 0
    }
    private var projection: CasaProjection? = null
    private var labels: CasaLabels? = null

    fun clear() {
        projection = null
        labels = null
    }

    fun layout(camera: CasaProjection, frame: RectF, font: Float, dp: Float, face: Typeface): CasaLabels? {
        projection = camera
        val visible = if (selected == null) rooms else rooms.filter { it.plan.roomId == selected }
        labels = if (interactive && visible.isNotEmpty()) {
            CasaLabels(visible, camera, frame, font, dp, selected != null, face)
        } else null
        return labels
    }

    fun hit(point: Offset): String? {
        val camera = projection ?: return null
        return labels?.hit(point) ?: camera.hit(rooms, Point(point.x.toDouble(), point.y.toDouble()))
    }
}

private class CasaLabels(
    rooms: List<Room3D>, camera: CasaProjection, frame: RectF, font: Float, dp: Float, focused: Boolean, face: Typeface
) {
    private data class Label(val id: String, val name: String, val box: RectF, val anchor: Point)

    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (focused) android.graphics.Color.WHITE else 0xff101111.toInt()
        typeface = face
        textAlign = Paint.Align.CENTER
        textSize = font
        letterSpacing = -0.02f
    }
    private val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (focused) 0xff090909.toInt() else 0xfffefefe.toInt()
        setShadowLayer(5 * dp, 0f, dp, 0x30000000)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff454542.toInt()
        strokeWidth = dp
    }
    private val radius = 7 * dp
    private val labels = mutableListOf<Label>()
    private var offset = 0f

    init {
        val gap = 4 * dp
        val padding = 9 * dp
        val available = RectF(frame).apply { inset(gap, gap) }
        val count = rooms.size
        val columns = ceil(kotlin.math.sqrt(count * frame.width() / frame.height())).toInt()
            .coerceIn(1, count)
        val rows = (count + columns - 1) / columns
        val maxWidth = minOf(132 * dp, available.width() / columns - gap)
        val height = minOf(available.height() / rows - gap, maxOf(27 * dp, font * 1.9f))
        if (maxWidth > 0 && height > 0) {
            ink.textSize = minOf(font, height * .54f, maxWidth * .6f)
            val pad = minOf(padding, maxWidth * .15f)
            val metric = ink.fontMetrics
            offset = (metric.ascent + metric.descent) / 2
            val ordered = rooms.sortedBy { it.plan.geometry.widthM * it.plan.geometry.depthM }
            val entries = ordered.map { room ->
                val name = TextUtils.ellipsize(
                    room.plan.roomName.ifBlank { "Stanza" }.replace('\n', ' '),
                    ink, maxWidth - pad * 2, TextUtils.TruncateAt.END
                ).toString()
                val width = ink.measureText(name) + 2 * pad
                val center = camera.anchor(room)
                Label(room.plan.roomId, name, RectF(0f, 0f, width, height), center)
            }
            for (entry in entries) {
                val box = nearest(entry.anchor, entry.box.width(), height, available, gap) ?: break
                labels += entry.copy(box = box)
            }
            if (labels.size < count) {
                // In una pianta molto densa riposiziona anche le etichette già assegnate.
                labels.clear()
                for ((i, entry) in entries.withIndex()) {
                    val x = available.left + (i % columns + .5f) * available.width() / columns
                    val y = available.top + (i / columns + .5f) * available.height() / rows
                    entry.box.offsetTo(x - entry.box.width() / 2, y - height / 2)
                    labels += entry
                }
            }
        }
    }

    private fun nearest(anchor: Point, width: Float, height: Float, frame: RectF, gap: Float): RectF? {
        val x = anchor.x.toFloat() - width / 2
        val y = anchor.y.toFloat() - height / 2
        val xs = mutableListOf(x.coerceIn(frame.left, maxOf(frame.left, frame.right - width)))
        val ys = mutableListOf(y.coerceIn(frame.top, maxOf(frame.top, frame.bottom - height)))
        for (label in labels) {
            if (label.box.right < x - width || label.box.left > x + 2 * width ||
                label.box.bottom < y - height || label.box.top > y + 2 * height) continue
            xs += label.box.left - gap - width
            xs += label.box.right + gap
            ys += label.box.top - gap - height
            ys += label.box.bottom + gap
        }
        var best: RectF? = null
        var distance = Float.POSITIVE_INFINITY
        for (left in xs) for (top in ys) {
            if (left < frame.left || top < frame.top || left + width > frame.right || top + height > frame.bottom) continue
            val d = (left - x) * (left - x) + (top - y) * (top - y)
            if (d >= distance || labels.any {
                    it.box.left < left + width + gap && it.box.right > left - gap &&
                        it.box.top < top + height + gap && it.box.bottom > top - gap
                }) continue
            best = RectF(left, top, left + width, top + height)
            if (d == 0f) return best
            distance = d
        }
        return best
    }

    fun hit(point: Offset) = labels.firstOrNull { it.box.contains(point.x, point.y) }?.id

    fun draw(canvas: AndroidCanvas) {
        for ((_, _, box, anchor) in labels) {
            if (!box.contains(anchor.x.toFloat(), anchor.y.toFloat())) {
                canvas.drawLine(anchor.x.toFloat(), anchor.y.toFloat(), box.centerX(), box.centerY(), line)
            }
        }
        for ((_, name, box) in labels) {
            canvas.drawRoundRect(box, radius, radius, paper)
            canvas.drawText(name, box.centerX(), box.centerY() - offset, ink)
        }
    }
}
