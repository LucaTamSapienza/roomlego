package it.roomlego

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import java.util.Locale
import kotlin.math.min

private val marker = Color(0xFF61D9B6)
private val outline = Color(0xE613213B)

@Composable
internal fun RulerOverlay(
    drawing: RulerDrawing, ready: Boolean, projection: FloorProjection?,
    mark: (Aim, FloorProjection) -> Unit
) {
    val visible by rememberUpdatedState(projection)
    var pressed by remember { mutableStateOf<Aim?>(null) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    } }
    Canvas(Modifier.fillMaxSize().semantics {
        contentDescription = "Inquadratura del pavimento"
        stateDescription = when {
            drawing.floor.size == 4 -> "Quattro angoli segnati"
            ready -> "Mirino pronto"
            else -> "Sposta il mirino"
        }
    }.pointerInput(mark) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val frame = visible ?: return@awaitEachGesture
            val aim = Aim(down.position.x / size.width, down.position.y / size.height)
            down.consume()
            pressed = aim
            try {
                while (true) {
                    val touch = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (touch.isConsumed || touch.id != down.id ||
                        (touch.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    if (!touch.pressed) {
                        touch.consume()
                        mark(aim, frame)
                        break
                    }
                }
            } finally {
                pressed = null
            }
        }
    }) {
        fun screen(a: Aim) = Offset(size.width * a.u, size.height * a.v)
        fun badge(text: String, at: Offset) {
            paint.textSize = 14.dp.toPx() * fontScale.coerceAtMost(1.5f)
            val w = paint.measureText(text) / 2 + 9.dp.toPx()
            val h = paint.textSize * .7f + 4.dp.toPx()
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
        if (projection != null) {
            val pos = pressed?.let { screen(it) } ?: center
            val color = if (pressed != null) Color(0xFFFFAD56) else if (ready) marker else Color.White
            drawCircle(outline, 16.dp.toPx(), pos, style = Stroke(6.dp.toPx()))
            drawCircle(color, 16.dp.toPx(), pos, style = Stroke(3.dp.toPx()))
            drawCircle(Color.White, 2.dp.toPx(), pos)
        }
    }
}

// A small top view stays visible while earlier anchors move out of the camera.
@Composable
internal fun RulerMap(points: List<FloorPoint>, modifier: Modifier) {
    if (points.isEmpty()) return
    Surface(modifier.semantics {
        contentDescription = "Pianta della stanza"
        stateDescription = "${points.size} di 4 angoli segnati"
    }, shape = MaterialTheme.shapes.small, color = outline) {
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
