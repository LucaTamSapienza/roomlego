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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

// The parent scrolls vertically, so its maximum height is unbounded.
@Composable
internal fun captureHeight(video: Boolean = false): androidx.compose.ui.unit.Dp {
    val pixels = LocalWindowInfo.current.containerSize.height
    val height = with(LocalDensity.current) { pixels.toDp() }
    val fraction = if (video) .55f else .43f
    return (height * fraction).coerceIn(180.dp, 580.dp)
}

@Composable
internal fun CaptureHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
}

@Composable
internal fun CaptureProgress(done: Int, total: Int) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(done.toFloat(), 0f..total.toFloat())
            stateDescription = "$done di $total"
        },
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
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
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(instruction, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (pitch != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "$pitch°", Modifier.semantics { contentDescription = "Inclinazione $pitch gradi" },
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
                )
                if (openings) {
                    Canvas(Modifier.size(76.dp, 14.dp).semantics {
                        contentDescription = "Intervallo consigliato da meno 10 a 0 gradi"
                    }) {
                        val radius = 5.dp.toPx()
                        fun x(degrees: Int) = radius + (size.width - 2 * radius) *
                            (degrees.coerceIn(-30, 20) + 30) / 50f
                        drawLine(colors.outline, Offset(radius, center.y),
                            Offset(size.width - radius, center.y), 2.dp.toPx())
                        val left = x(openingTarget.first)
                        val right = x(openingTarget.last)
                        drawRect(colors.secondary, Offset(left, center.y - 3.dp.toPx()),
                            Size(right - left, 6.dp.toPx()))
                        val point = Offset(x(pitch), center.y)
                        drawCircle(colors.onSurface, radius, point)
                        drawCircle(colors.surface, radius / 2, point)
                    }
                }
            }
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
