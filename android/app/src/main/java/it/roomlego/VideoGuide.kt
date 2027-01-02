package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

private val targetColor = Color(0xFF61DEAE)

internal fun SweepGuide.instruction(): String {
    val degrees = abs(delta).roundToInt()
    return when (cue()) {
        SweepCue.LEVEL -> "Raddrizza il telefono"
        SweepCue.DOWN -> "Punta più in basso"
        SweepCue.UP -> "Punta più in alto"
        SweepCue.LEFT -> "Ruota a sinistra di $degrees°"
        SweepCue.RIGHT -> "Ruota a destra di $degrees°"
        SweepCue.SLOW -> "Rallenta e fermati"
        SweepCue.DARK -> "Troppo buio. Accendi una luce"
        SweepCue.BRIGHT -> "Evita la luce diretta"
        SweepCue.HOLD -> "Resta fermo per lo scatto"
        SweepCue.WALL -> "Pochi dettagli. Resta fermo"
        SweepCue.CONTINUE -> "Continua lentamente a destra"
    }
}

internal fun SweepGuide.advice(): String = when (cue()) {
    SweepCue.LEFT, SweepCue.RIGHT -> "Segui la freccia e fermati sul verde."
    SweepCue.CONTINUE -> "Ruota sul posto senza cambiare altezza."
    SweepCue.HOLD, SweepCue.WALL -> "Aspetta lo scatto automatico prima di ruotare."
    SweepCue.LEVEL -> "Tieni il telefono in verticale."
    SweepCue.UP, SweepCue.DOWN -> "Riprendi l’inclinazione della prima foto."
    SweepCue.SLOW -> "Riparti lentamente quando compare la freccia."
    SweepCue.DARK, SweepCue.BRIGHT -> "Mantieni la stessa inquadratura."
}

@Composable
internal fun VideoGuide(guide: SweepGuide, modifier: Modifier) {
    Canvas(modifier.shadow(6.dp, CircleShape).background(Color(0xED111111), CircleShape)) {
        drawDial(guide)
    }
}

private fun DrawScope.drawDial(guide: SweepGuide) {
    val radius = size.minDimension / 2
    val unit = radius / 60f
    val track = 51 * unit
    val tolerance = videoTolerance(guide.holding)
    repeat(48) { index ->
        val major = index % 4 == 0
        rotate(index * 7.5f) {
            val length = if (major) 9 else 4
            drawLine(
                if (index < 3 * guide.target) Color.White else Color(0xFF909191),
                center - Offset(0f, track), center - Offset(0f, track - length * unit),
                (if (major) 2.5f else 1.6f) * unit, StrokeCap.Round
            )
        }
    }
    // The dot follows the phone. The green sector is the actual acceptance window.
    drawArc(
        targetColor, (guide.delta - tolerance - 90).toFloat(), 2f * tolerance, false,
        center - Offset(track, track), Size(2 * track, 2 * track),
        style = Stroke(6 * unit, cap = StrokeCap.Round)
    )
    drawCircle(Color.White, 5 * unit, center - Offset(0f, 47 * unit))

    guide.pauseProgress?.let { fraction ->
        val ring = 32 * unit
        drawArc(targetColor, -90f, fraction * 360f, false, center - Offset(ring, ring),
            Size(2 * ring, 2 * ring), style = Stroke(3 * unit, cap = StrokeCap.Round))
    }

    val stroke = Stroke(4 * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val cue = guide.cue()
    when (cue) {
        SweepCue.LEFT, SweepCue.RIGHT, SweepCue.CONTINUE -> {
            val arrow = Path().apply {
                moveTo(center.x - 17 * unit, center.y + 9 * unit)
                cubicTo(center.x - 17 * unit, center.y - 16 * unit, center.x + 6 * unit,
                    center.y - 16 * unit, center.x + 18 * unit, center.y - 5 * unit)
                moveTo(center.x + 18 * unit, center.y - 18 * unit)
                lineTo(center.x + 18 * unit, center.y - 4 * unit)
                lineTo(center.x + 4 * unit, center.y - 4 * unit)
            }
            scale(scaleX = if (cue == SweepCue.LEFT) -1f else 1f, scaleY = 1f) {
                drawPath(arrow, Color.White, style = stroke)
            }
        }
        SweepCue.UP, SweepCue.DOWN -> rotate(if (cue == SweepCue.UP) 0f else 180f) {
            drawLine(Color.White, center + Offset(0f, 15 * unit), center - Offset(0f, 15 * unit),
                stroke.width, StrokeCap.Round)
            drawLine(Color.White, center - Offset(0f, 15 * unit), center - Offset(11 * unit, 4 * unit),
                stroke.width, StrokeCap.Round)
            drawLine(Color.White, center - Offset(0f, 15 * unit), center + Offset(11 * unit, -4 * unit),
                stroke.width, StrokeCap.Round)
        }
        SweepCue.HOLD, SweepCue.WALL -> {
            for (x in listOf(-7, 7)) {
                drawLine(Color.White, center + Offset(x * unit, -12 * unit),
                    center + Offset(x * unit, 12 * unit), stroke.width, StrokeCap.Round)
            }
        }
        else -> {
            drawLine(Color.White, center - Offset(0f, 14 * unit), center + Offset(0f, 4 * unit),
                stroke.width, StrokeCap.Round)
            drawCircle(Color.White, 2.5f * unit, center + Offset(0f, 13 * unit))
        }
    }
}
