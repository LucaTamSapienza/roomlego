package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

// The parent scrolls vertically, so its maximum height is unbounded.
@Composable
internal fun captureHeight(video: Boolean = false): androidx.compose.ui.unit.Dp {
    val pixels = LocalWindowInfo.current.containerSize.height
    val height = with(LocalDensity.current) { pixels.toDp() }
    return if (video) (height * .64f).coerceIn(280.dp, 640.dp)
    else (height * .48f).coerceIn(200.dp, 520.dp)
}

@Composable
internal fun CaptureProgress(done: Int, total: Int) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(total) { index ->
            val color = when {
                index < done -> colors.primary
                index == done -> colors.onSurface
                else -> colors.outlineVariant
            }
            Surface(Modifier.weight(1f).height(5.dp), color = color, shape = RoundedCornerShape(3.dp)) {}
        }
    }
}

@Composable
internal fun CaptureTilt(pose: Pose?, openings: Boolean, instruction: String) {
    val colors = MaterialTheme.colorScheme
    val pitch = pose?.pitch?.roundToInt()
    val onTarget = pitch != null && pitch in openingTarget
    val indicator = if (onTarget) Color(0xFF61D9B6) else Color(0xFFFFAD56)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = colors.surfaceContainer) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(pitch?.let { "$it°" } ?: "—", style = MaterialTheme.typography.titleLarge)
                if (openings) {
                    Canvas(Modifier.weight(1f).height(24.dp)) {
                        val radius = 6.dp.toPx()
                        fun x(degrees: Int) = radius + (size.width - 2 * radius) *
                            (degrees.coerceIn(-30, 20) + 30) / 50f
                        drawLine(colors.outlineVariant, Offset(radius, center.y),
                            Offset(size.width - radius, center.y), 4.dp.toPx())
                        val left = x(openingTarget.first)
                        val right = x(openingTarget.last)
                        drawRect(Color(0xFF61D9B6), Offset(left, center.y - 4.dp.toPx()),
                            Size(right - left, 8.dp.toPx()))
                        if (pitch != null) {
                            val point = Offset(x(pitch), center.y)
                            drawCircle(colors.onSurface, radius + 1.dp.toPx(), point)
                            drawCircle(indicator, radius - 1.dp.toPx(), point)
                        }
                    }
                    Text("−10° a 0°", style = MaterialTheme.typography.labelMedium)
                } else {
                    Text("Inclinazione", style = MaterialTheme.typography.labelLarge)
                }
            }
            Text(instruction, style = MaterialTheme.typography.bodyMedium)
        }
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
        title = { Text("Altezza dell’obiettivo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            TextButton({ height?.let { applyHeight(it) } }, enabled = height != null) { Text("Applica") }
        },
        dismissButton = { TextButton(dismiss) { Text("Annulla") } }
    )
}
