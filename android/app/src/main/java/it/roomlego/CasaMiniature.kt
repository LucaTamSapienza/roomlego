package it.roomlego

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

@Composable
internal fun CasaMiniature(
    rooms: List<Room3D>,
    modifier: Modifier = Modifier,
    overhead: Boolean = false,
    onRoom: ((String) -> Unit)? = null
) {
    val callback by rememberUpdatedState(onRoom)
    val map = remember(rooms, overhead, onRoom != null) {
        CasaMap(rooms, overhead, onRoom != null)
    }
    val touch = if (onRoom == null) Modifier else Modifier.pointerInput(map) {
        detectTapGestures { point -> map.hit(point)?.let { callback?.invoke(it) } }
    }
    Canvas(modifier.then(touch).drawWithCache {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f || map.rooms.isEmpty()) {
            map.clear()
            return@drawWithCache onDrawBehind {}
        }
        // Una sola rasterizzazione per dimensione. Le etichette restano alla risoluzione dello schermo.
        val ratio = minOf(1f, 1440f / maxOf(width, height))
        val image = Bitmap.createBitmap(
            ceil(width * ratio).toInt(), ceil(height * ratio).toInt(), Bitmap.Config.ARGB_8888
        )
        val camera = CasaProjection(map.rooms, overhead, width.toDouble(), height.toDouble())
        val surface = AndroidCanvas(image)
        surface.scale(ratio, ratio)
        CasaPainter(surface, camera, density).draw(map.rooms)
        val frame = RectF(0f, 0f, width, height)
        val filter = Paint(Paint.FILTER_BITMAP_FLAG)
        val labels = map.layout(camera, frame, 14.sp.toPx(), 1.dp.toPx())
        onDrawBehind {
            val canvas = drawContext.canvas.nativeCanvas
            canvas.drawBitmap(image, null, frame, filter)
            labels?.draw(canvas)
        }
    }) {}
}

private class CasaMap(source: List<Room3D>, val overhead: Boolean, val interactive: Boolean) {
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

    fun layout(camera: CasaProjection, frame: RectF, font: Float, dp: Float): CasaLabels? {
        projection = camera
        labels = if (interactive) CasaLabels(rooms, camera, frame, font, dp) else null
        return labels
    }

    fun hit(point: Offset): String? {
        val camera = projection ?: return null
        return labels?.hit(point) ?: camera.hit(rooms, Point(point.x.toDouble(), point.y.toDouble()))
    }
}

private class CasaLabels(
    rooms: List<Room3D>, camera: CasaProjection, frame: RectF, font: Float, dp: Float
) {
    private data class Label(val id: String, val name: String, val box: RectF, val anchor: Point)

    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff101111.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        textSize = font
        letterSpacing = -0.02f
    }
    private val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xfffefefe.toInt()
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
        val padding = 8 * dp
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
