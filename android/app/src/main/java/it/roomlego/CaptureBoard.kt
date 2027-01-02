package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

private fun scanIcon(name: String, outline: String) = ImageVector.Builder(
    name, 22.dp, 22.dp, 24f, 24f
).addPath(
    pathData = addPathNodes(outline),
    fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
    strokeLineCap = StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round
).build()

private val scanMoreIcon = scanIcon("Altro", "M5 12h.1 M12 12h.1 M19 12h.1")
internal val scanUndoIcon = scanIcon("Annulla", "M9 5l-6 6 6 6 M3 11h12a5 5 0 0 1 0 10h-2")
internal val scanCameraIcon = scanIcon("Camera",
    "M3 7h4l2 -3h6l2 3h4v13H3z M16 13a4 4 0 1 1 -8 0a4 4 0 1 1 8 0")
internal val scanVideoIcon = scanIcon("Video", "M3 6h12v12H3z M15 10l6 -3v10l-6 -3z")
internal val scanRulerIcon = scanIcon("Metro",
    "M3 15L15 3l6 6L9 21z M7 11l2 2 M11 7l2 2 M15 11l2 2")
internal val scanPositionIcon = scanIcon("Posizione",
    "M20 12a8 8 0 1 1 -16 0a8 8 0 1 1 16 0 M12 2v4 M12 18v4 M2 12h4 M18 12h4 M12 12h.1")
internal val scanClassroomIcon = scanIcon("Aula",
    "M3 21h18 M5 21V3h10v18 M15 9h4v12 M9 7h.1 M12 7h.1 M9 11h.1 M12 11h.1 M9 15h.1 M12 15h.1")

@Composable
internal fun ScanToolbar(
    title: String, exit: () -> Unit, enabled: Boolean = true, recording: Boolean = false,
    actions: @Composable () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        CasaCircle("Esci", Icons.Default.Close, exit, enabled = enabled)
        Surface(
            modifier = Modifier.weight(1f, fill = false).padding(horizontal = 8.dp),
            color = Color(0xE6121212), contentColor = Color.White, shape = CircleShape
        ) {
            Row(
                Modifier.heightIn(min = 38.dp).padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                if (recording) Canvas(Modifier.size(8.dp)) { drawCircle(Color(0xFFFF5843)) }
                Text(title, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
            }
        }
        actions()
    }
}

@Composable
internal fun ScanMenu(label: String, enabled: Boolean = true, content: @Composable ColumnScope.(() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        CasaCircle(label, scanMoreIcon, { open = true }, enabled = enabled)
        DropdownMenu(open, { open = false }) { content { open = false } }
    }
}

@Composable
internal fun ScanShade() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(
            0f to Color(0x55100C0A), .33f to Color.Transparent, .6f to Color.Transparent, 1f to Color(0x331B140B)
        ))
    }
}

@Composable
internal fun ScanReticle() {
    Canvas(Modifier.fillMaxSize()) {
        val width = 2.5.dp.toPx()
        val r = minOf(39.dp.toPx(), size.minDimension / 5)
        val corner = Path().apply {
            moveTo(-r, -r * .56f)
            lineTo(-r, -r * .88f)
            quadraticTo(-r, -r, -r * .88f, -r)
            lineTo(-r * .56f, -r)
        }
        val aim = Offset(center.x, size.height * .48f)
        translate(aim.x, aim.y) {
            repeat(4) { index ->
                rotate(index * 90f, pivot = Offset.Zero) {
                    drawPath(corner, Color.Black.copy(alpha = .2f), style = Stroke(width * 2, cap = StrokeCap.Round))
                    drawPath(corner, Color.White, style = Stroke(width, cap = StrokeCap.Round))
                }
            }
        }
        drawCircle(Color.White, 6.dp.toPx(), aim)
    }
}

@Composable
internal fun CaptureHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
}

@Composable
internal fun CaptureProgress(done: Int, total: Int) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(done.toFloat(), 0f..total.toFloat())
            stateDescription = "$done di $total"
        },
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        repeat(total) { index ->
            val color = if (index < done) colors.onSurface else colors.outlineVariant
            Surface(Modifier.weight(1f).height(5.dp), color = color, shape = RoundedCornerShape(3.dp)) {}
        }
    }
}

@Composable
internal fun CaptureTilt(pose: Pose?, label: String) {
    val pitch = pose?.pitch?.roundToInt()?.let { "$it°" } ?: "—"
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Text("Inclinazione $pitch", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"))
    }
}

internal fun lensMetres(value: Double) = String.format(Locale.ITALY, "%.2f m", value)

@Composable
internal fun LensHeightDialog(
    initial: Double, forFloor: Boolean, dismiss: () -> Unit, applyHeight: (Double?) -> Unit
) {
    var value by remember { mutableStateOf(lensMetres(initial).removeSuffix(" m")) }
    val height = meters(value)?.takeIf { it in 0.8..2.2 }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Altezza della lente") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val task = if (forFloor) "la misura" else "il giro"
                Text("Misura dal pavimento alla lente. Mantieni questa altezza durante $task.")
                OutlinedTextField(
                    value, { value = it }, singleLine = true,
                    label = { Text("Altezza") }, suffix = { Text("m") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = { Text("Da 0,8 a 2,2 m") },
                    isError = height == null && value.isNotBlank()
                )
                TextButton({ applyHeight(null) }) {
                    Text(if (forFloor) "Rileva il pavimento" else "Usa 1,45 m")
                }
            }
        },
        confirmButton = {
            Button({ height?.let { applyHeight(it) } }, enabled = height != null) { Text("Applica") }
        },
        dismissButton = { TextButton(dismiss) { Text("Annulla") } }
    )
}
