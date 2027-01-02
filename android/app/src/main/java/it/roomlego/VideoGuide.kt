package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val targetColor = Color(0xFF81DCC5)
private val markerColor = Color(0xFFB7C7FF)
private val warningColor = Color(0xFFFFB980)

@Composable
internal fun VideoGuide(guide: SweepGuide, pose: Pose?) {
    val cue = guide.cue()
    val degrees = abs(guide.delta).roundToInt()
    val instruction = when (cue) {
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
    val color = when (cue) {
        SweepCue.HOLD, SweepCue.WALL -> targetColor
        SweepCue.LEFT, SweepCue.RIGHT, SweepCue.CONTINUE -> markerColor
        else -> warningColor
    }
    val angle = videoAngle(guide.target).toString().removeSuffix(".0").replace('.', ',')
    val pitch = pose?.pitch?.roundToInt()?.let { "$it°" } ?: "—"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = Color(0xFF0F1628),
        contentColor = Color.White
    ) {
        BoxWithConstraints(Modifier.padding(10.dp)) {
            val stacked = maxWidth < 235.dp * LocalDensity.current.fontScale
            val dialSize = if (stacked) 76.dp else 96.dp
            FlowRow(
                maxItemsInEachRow = if (stacked) 1 else 2,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Canvas(Modifier.size(dialSize).align(Alignment.CenterVertically)) {
                    drawDial(guide, cue, color)
                }
                Column(Modifier.weight(1f).align(Alignment.CenterVertically),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Foto ${guide.target + 1} di $VIDEO_FRAME_COUNT",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
                    Text(instruction, color = color, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Text("Obiettivo $angle° ±${videoTolerance(guide.holding)}° · Inclinazione $pitch",
                        color = Color(0xFFBBC9E1),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
                }
            }
        }
    }
}

private fun DrawScope.drawDial(guide: SweepGuide, cue: SweepCue, color: Color) {
    val radius = size.minDimension / 2
    fun point(degrees: Double, distance: Float): Offset {
        val radians = Math.toRadians(degrees)
        return center + Offset(sin(radians).toFloat(), -cos(radians).toFloat()) * distance
    }

    val target = videoAngle(guide.target)
    val tolerance = videoTolerance(guide.holding)
    val track = radius - 5.dp.toPx()
    drawCircle(Color(0xFF394C6C), track, style = Stroke(1.dp.toPx()))
    drawArc(
        color = targetColor,
        startAngle = (target - tolerance - 90).toFloat(),
        sweepAngle = 2f * tolerance,
        useCenter = false,
        topLeft = center - Offset(track, track),
        size = Size(track * 2, track * 2),
        style = Stroke(9.dp.toPx())
    )
    repeat(VIDEO_FRAME_COUNT) { index ->
        val angle = videoAngle(index)
        val tick = when {
            index == guide.target -> Color.White
            index < guide.target -> targetColor
            else -> Color(0xFF92A3C5)
        }
        val length = if (index % 4 == 0) 9.dp else 6.dp
        drawLine(tick, point(angle, track - length.toPx()), point(angle, track + 3.dp.toPx()),
            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
    }

    // Separate radii keep the live marker and the tolerance band visible at alignment.
    val heading = guide.dialHeading
    val marker = point(heading, radius * .57f)
    drawLine(markerColor, marker, point(heading, radius * .79f), 2.dp.toPx())
    drawCircle(markerColor, 6.dp.toPx(), marker)
    drawCircle(Color.White, 3.dp.toPx(), marker)

    guide.pauseProgress?.let { fraction ->
        val ring = radius * .34f
        drawCircle(Color(0xFF394C6C), ring, style = Stroke(3.dp.toPx()))
        drawArc(targetColor, -90f, fraction * 360f, false, center - Offset(ring, ring),
            Size(ring * 2, ring * 2), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }

    val unit = radius * .15f
    val stroke = 3.dp.toPx()
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
        drawLine(color, center + Offset(x1, y1) * unit, center + Offset(x2, y2) * unit,
            stroke, StrokeCap.Round)
    }
    when (cue) {
        SweepCue.HOLD, SweepCue.WALL -> {
            line(-.4f, -1f, -.4f, 1f)
            line(.4f, -1f, .4f, 1f)
        }
        SweepCue.LEFT, SweepCue.RIGHT, SweepCue.CONTINUE, SweepCue.UP, SweepCue.DOWN -> {
            val direction = when (cue) {
                SweepCue.LEFT -> 180f
                SweepCue.UP -> -90f
                SweepCue.DOWN -> 90f
                else -> 0f
            }
            rotate(direction) {
                line(-1.1f, 0f, 1.1f, 0f)
                line(.15f, -.95f, 1.1f, 0f)
                line(.15f, .95f, 1.1f, 0f)
            }
        }
        else -> {
            line(0f, -1f, 0f, .25f)
            drawCircle(color, stroke / 2, center + Offset(0f, unit))
        }
    }
}
