package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SECTORS = 8
private const val STEP = 45.0

internal fun walkDirection(turn: Int, sector: Int) = sector * STEP + turn * STEP / 2

private fun sectorAt(turn: Int, yaw: Double) =
    ((yaw - walkDirection(turn, 0) + 360) / STEP).roundToInt() % SECTORS

// Rebuild the dial from accepted shots, so deleting a photo also restores the
// previous suggestion. The guide never decides whether a photo is accepted.
internal class WalkGuide(private val frames: List<Frame>) {
    val baseline = frames.baseline()
    val turn = if (frames.size < SECTORS) 0 else 1
    val inTurn = frames.size - turn * SECTORS
    val covered = List(2) { ring ->
        frames.drop(ring * SECTORS).take(SECTORS).map { sectorAt(ring, it.azimuthDeg) }.toSet()
    }

    val target: Double? = if (frames.size == WALK_MAX) null else {
        val start = if (inTurn == 0) 0 else sectorAt(turn, frames.last().azimuthDeg) + 1
        val sector = (start until start + SECTORS).first { it % SECTORS !in covered[turn] }
        walkDirection(turn, sector % SECTORS)
    }

    fun suggestMove(look: WalkLook) = frames.size == SECTORS &&
        look.distance(requireNotNull(frames.first().camera)) < .7

    fun duplicate(look: WalkLook) = frames.any { frame ->
        look.distance(requireNotNull(frame.camera)) < .25 && abs(correction(frame.azimuthDeg, look.yaw)) <= 10
    }

    fun hint(look: WalkLook): String {
        if (suggestMove(look)) return "Se hai spazio, spostati di 70–100 cm per il secondo giro."
        if (duplicate(look)) return "Vista simile a una foto già scattata. Prova un altro angolo."
        val goal = target ?: return "Hai raggiunto il limite. Salva la bozza."
        val delta = correction(goal, look.yaw)
        val degrees = abs(delta).roundToInt()
        return when {
            degrees <= 6 && look.pitch < -23 -> "Alza un po’ la lente. Inquadra anche la parte alta delle porte."
            degrees <= 6 && look.pitch > 7 -> "Abbassa un po’ la lente. Includi il pavimento sotto i mobili."
            degrees <= 6 -> "Inquadra il mobile intero. Fermati e scatta."
            delta > 0 -> "Ruota a destra di circa $degrees°."
            else -> "Ruota a sinistra di circa $degrees°."
        }
    }
}

@Composable
internal fun WalkCompass(guide: WalkGuide, look: WalkLook?, modifier: Modifier) {
    val heading = look?.yaw?.roundToInt()?.rem(360)
    val goal = guide.target?.toString()?.removeSuffix(".0")?.replace('.', ',')
    Surface(modifier, shape = RoundedCornerShape(16.dp),
        color = Color(0xE6101B2A), contentColor = Color.White) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(Modifier.size(76.dp)) {
                val radius = size.minDimension / 2
                fun point(degrees: Double, distance: Float): Offset {
                    val angle = Math.toRadians(degrees)
                    return center + Offset(sin(angle).toFloat(), -cos(angle).toFloat()) * distance
                }
                for (ring in 0..1) {
                    val track = radius * if (ring == 0) .88f else .65f
                    for (sector in 0 until SECTORS) {
                        val angle = walkDirection(ring, sector)
                        val color = when {
                            sector in guide.covered[ring] -> Color(0xFF72DFBE)
                            ring == guide.turn && angle == guide.target -> Color(0xFFFFC45B)
                            else -> Color(0xFF62748D)
                        }
                        drawArc(color, (angle - 108).toFloat(), 36f, false,
                            center - Offset(track, track), Size(2 * track, 2 * track),
                            style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
                if (look != null) {
                    val head = point(look.yaw, radius * .46f)
                    drawLine(Color.White, center, head, 3.dp.toPx(), StrokeCap.Round)
                    drawCircle(Color.White, 3.dp.toPx(), head)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Giro ${guide.turn + 1} · ${guide.inTurn}/8", style = MaterialTheme.typography.labelLarge)
                Text(heading?.let { "$it°" } ?: "—", style = MaterialTheme.typography.titleMedium)
                if (goal != null) Text("Verso $goal°", color = Color(0xFFFFC45B),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
