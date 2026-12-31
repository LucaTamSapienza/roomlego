package it.roomlego

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.min

internal data class RulerLine(val start: Aim, val end: Aim, val metres: Double, val preview: Boolean)
internal data class RulerDrawing(
    val points: List<Aim?> = emptyList(),
    val lines: List<RulerLine> = emptyList(),
    val floor: List<FloorPoint> = emptyList(),
    val liveLength: Double? = null
)

internal fun rulerDrawing(points: List<FloorPoint>, cursor: FloorPoint?, matrix: FloatArray): RulerDrawing {
    val clips = points.map { it.project(matrix) }
    val edges = mutableListOf<RulerLine>()
    val liveLength = if (cursor != null && points.isNotEmpty()) points.last().distance(cursor) else null
    for (i in points.indices) {
        val live = i == points.lastIndex && points.size < 4
        val end = if (live) cursor?.project(matrix) ?: continue else clips[(i+1)%points.size]
        val line = clips[i].segment(end) ?: continue
        val distance = if (live) liveLength!! else points[i].distance(points[(i+1)%points.size])
        edges.add(RulerLine(line.first, line.second, distance, live))
    }
    return RulerDrawing(clips.map { it.onScreen() }, edges, points, liveLength)
}

private val marker = Color(0xFFFFD35C)
private val outline = Color(0xDF12212B)

@Composable
internal fun RulerOverlay(drawing: RulerDrawing, ready: Boolean, mark: (Aim) -> Unit) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    } }
    Canvas(Modifier.fillMaxSize().pointerInput(mark) {
        detectTapGestures { point -> mark(Aim(point.x / size.width, point.y / size.height)) }
    }) {
        fun screen(a: Aim) = Offset(size.width * a.u, size.height * a.v)
        fun badge(text: String, at: Offset) {
            paint.textSize = 14.dp.toPx()
            val w = paint.measureText(text) / 2 + 9.dp.toPx()
            val h = 14.dp.toPx()
            if (size.width < 2*w || size.height < 2*h) return
            val pos = Offset(at.x.coerceIn(w, size.width-w), at.y.coerceIn(h, size.height-h))
            drawRoundRect(outline, pos - Offset(w,h), androidx.compose.ui.geometry.Size(2*w,2*h),
                androidx.compose.ui.geometry.CornerRadius(h))
            drawContext.canvas.nativeCanvas.drawText(text, pos.x, pos.y - (paint.ascent()+paint.descent())/2, paint)
        }
        for (line in drawing.lines) {
            val start = screen(line.start)
            val end = screen(line.end)
            val dash = if (line.preview) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(),5.dp.toPx())) else null
            drawLine(outline, start, end, 5.dp.toPx(), pathEffect = dash)
            drawLine(if (line.preview) Color.White else marker, start, end, 3.dp.toPx(), pathEffect = dash)
            if ((end - start).getDistance() > 84.dp.toPx()) {
                badge(String.format(Locale.ITALY, "%.2f m", line.metres), (start + end)/2f)
            }
        }
        drawing.points.forEachIndexed { index, p ->
            if (p != null) {
                val pos = screen(p)
                drawCircle(outline, 9.dp.toPx(), pos)
                drawCircle(marker, 6.dp.toPx(), pos)
                badge((index+1).toString(), pos - Offset(0f,26.dp.toPx()))
            }
        }
        if (drawing.floor.size < 4) {
            drawCircle(outline, 15.dp.toPx(), style = Stroke(5.dp.toPx()))
            drawCircle(if (ready) marker else Color.White, 15.dp.toPx(), style = Stroke(3.dp.toPx()))
            drawCircle(Color.White, 2.dp.toPx())
        }
    }
}

// A small top view stays visible while earlier anchors move out of the camera.
@Composable
internal fun RulerMap(points: List<FloorPoint>, modifier: Modifier) {
    if (points.isEmpty()) return
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = outline) {
        Canvas(Modifier.size(108.dp, 88.dp).padding(10.dp)) {
            val minX = points.minOf { it.x }
            val minZ = points.minOf { it.z }
            val dx = (points.maxOf { it.x } - minX).toFloat()
            val dz = (points.maxOf { it.z } - minZ).toFloat()
            val scale = min(size.width / dx.coerceAtLeast(.1f), size.height / dz.coerceAtLeast(.1f))
            val screen = points.map {
                center + Offset((it.x-minX).toFloat()-dx/2, (it.z-minZ).toFloat()-dz/2) * scale
            }
            for (i in 1 until screen.size) drawLine(marker, screen[i-1], screen[i], 2.dp.toPx())
            if (screen.size == 4) drawLine(marker, screen.last(), screen.first(), 2.dp.toPx())
            for (p in screen) drawCircle(Color.White, 4.dp.toPx(), p)
            drawCircle(marker, 5.dp.toPx(), screen.last())
        }
    }
}
