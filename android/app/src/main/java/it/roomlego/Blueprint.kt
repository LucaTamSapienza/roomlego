package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

internal val blueprint = Color(0xFF2049D9)
private val mint = Color(0xFF94F3CE)
private val apricot = Color(0xFFFFB375)

/** Decorative cutaway for section headers. Actual measurements are separate. */
@Composable
internal fun BlueprintHeader(kicker: String, title: String, subtitle: String, large: Boolean = false) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = blueprint, contentColor = Color.White) {
        Column {
            Column(Modifier.padding(start = 19.dp, top = 18.dp, end = 19.dp,
                bottom = if (large) 0.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(kicker, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = mint)
                Text(title, style = MaterialTheme.typography.headlineMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            }
            if (large) Canvas(Modifier.fillMaxWidth().height(116.dp)) { cutaway() }
        }
    }
}

private fun DrawScope.cutaway() {
    val unit = min(size.width / 296f, size.height / 114f)
    val white = Color.White
    withTransform({
        translate(center.x - 147 * unit, center.y - 56 * unit)
        scale(unit, unit, Offset.Zero)
    }) {
        fun p(x: Int, z: Int, h: Int = 0) = Offset(142f + x * 14 - z * 14, 30f + (x + z) * 4 - h)
        fun line(a: Offset, b: Offset, color: Color = white, weight: Float = 1.6f) =
            drawLine(color, a, b, weight, cap = StrokeCap.Round)
        fun face(a: Offset, b: Offset, c: Offset, d: Offset, fill: Color) {
            val path = Path().apply {
                moveTo(a.x, a.y)
                lineTo(b.x, b.y)
                lineTo(c.x, c.y)
                lineTo(d.x, d.y)
                close()
            }
            drawPath(path, fill)
            drawPath(path, white, style = Stroke(1.45f))
        }
        for (i in -2..11) {
            line(p(i,-2), p(i,11), white.copy(.18f), .55f)
            line(p(-2,i), p(11,i), white.copy(.18f), .55f)
        }
        face(p(0,0), p(9,0), p(9,8), p(0,8), fill = Color(0xFF4267ED))
        fun wall(x: Int, z: Int, endX: Int, endZ: Int, color: Color) =
            face(p(x,z), p(x,z,24), p(endX,endZ,24), p(endX,endZ), fill = color)
        wall(0,0,9,0,Color(0xFF143AAD))
        wall(0,0,0,8,Color(0xFF3258CD))
        face(p(0,2,7), p(0,2,18), p(0,5,18), p(0,5,7), fill = mint)
        line(p(0,3,7),p(0,3,18))
        face(p(6,0), p(6,0,19), p(8,0,19), p(8,0), fill = apricot)
        wall(4,0,4,3,Color(0xFF6185FF))
        wall(4,5,4,8,Color(0xFF6185FF))
        wall(0,8,4,8,Color(0xFF143AAD))
        wall(4,8,5,8,Color(0xFF143AAD))
        wall(7,8,9,8,Color(0xFF143AAD))
        wall(9,0,9,8,Color(0xFF3258CD))
        face(p(9,2,7), p(9,2,18), p(9,5,18), p(9,5,7), fill = mint)
        line(p(9,4,7),p(9,4,18))
        line(p(5,8),p(5,6),apricot,2f)
        line(p(5,8),p(7,8),apricot,2f)
    }
}

@Composable
internal fun SectionHeading(title: String, detail: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action?.invoke()
    }
}

/** Miniature uses the wall's local orientation, including reversed W3 and W4. */
@Composable
internal fun RoomThumbnail(plan: Floorplan) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Canvas(Modifier.size(64.dp).padding(10.dp)) {
            val g = plan.geometry
            val scale = min(size.width / g.widthM, size.height / g.depthM)
            fun map(p: Point) = center + Offset(
                ((p.x - g.widthM / 2) * scale).toFloat(),
                ((p.y - g.depthM / 2) * scale).toFloat())
            for (id in directions.keys) {
                drawLine(colors.onSurface, map(g.onWall(id, 0.0)), map(g.onWall(id, g.length(id))), 2.dp.toPx())
            }
            for (gap in plan.openings) {
                fun end(sign: Int) = map(g.onWall(gap.wallId,
                    (gap.offsetM + sign * gap.widthM / 2).coerceIn(0.0, g.length(gap.wallId))))
                drawLine(if (gap.type == "door") colors.secondary else colors.primary, end(-1), end(1), 4.dp.toPx())
            }
        }
    }
}
