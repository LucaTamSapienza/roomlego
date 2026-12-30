package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.math.RoundingMode

@Composable
internal fun calibrationForm(room: Dimensions?): Calibration? {
    var height by rememberSaveable { mutableStateOf("") }
    var manual by rememberSaveable { mutableStateOf(false) }
    var x by rememberSaveable { mutableStateOf("") }
    var y by rememberSaveable { mutableStateOf("") }
    var radius by rememberSaveable { mutableStateOf("") }
    var classroom by rememberSaveable { mutableStateOf(false) }
    var deskEnabled by rememberSaveable { mutableStateOf(false) }
    var chairEnabled by rememberSaveable { mutableStateOf(false) }

    HorizontalDivider()
    if (room == null) Text("Inserisci larghezza e profondità della stanza.")
    Text("Misura da terra fino all’obiettivo della fotocamera e mantieni questa altezza per tutto il giro.")
    Dimension("Altezza dell’obiettivo", height, Modifier.fillMaxWidth()) { height = it }
    Text("Punto di rotazione", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!manual, { manual = false }, { Text("Al centro") })
        FilterChip(manual, { manual = true }, { Text("Altro punto") })
    }
    if (manual) {
        Text("Guarda verso W1. Tocca sulla pianta il punto in cui ruoterai e correggi le distanze con il metro.")
        if (room != null) RotationPlan(room, meters(x), meters(y)) { left, front ->
            x = left
            y = front
        }
        Dimension("Dalla parete sinistra W4", x, Modifier.fillMaxWidth()) { x = it }
        Dimension("Dalla parete frontale W1", y, Modifier.fillMaxWidth()) { y = it }
    }
    Text("Misura in orizzontale la distanza dall’asse del corpo all’obiettivo. Se la lasci vuota, il raggio è zero.")
    val radiusM = if (radius.isBlank()) 0.0 else radius.trim().replace(',', '.').toDoubleOrNull()
    OutlinedTextField(
        value = radius, onValueChange = { radius = it }, label = { Text("Raggio (facoltativo)") },
        suffix = { Text("m") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = radiusM == null || radiusM !in 0.0..0.8
    )
    FilterChip(classroom, { classroom = !classroom }, { Text("Aula") })
    val desk = if (classroom) {
        Text("Le file di banchi sono rivolte verso la prima parete W1 (lavagna).")
        Text("Puoi aggiungere le misure di un banco o di una sedia campione.")
        sampleFields("Banco", deskEnabled) { deskEnabled = it }
    } else null
    val chair = if (classroom) sampleFields("Sedia", chairEnabled) { chairEnabled = it } else null

    if (room == null) return null
    val calibration = Calibration(
        cameraHeightM = meters(height) ?: 0.0,
        xM = if (manual) meters(x) ?: 0.0 else room.width / 2,
        yM = if (manual) meters(y) ?: 0.0 else room.depth / 2,
        radiusM = radiusM ?: Double.NaN,
        classroom = classroom, desk = desk, chair = chair
    )
    val problem = calibration.issue(room) ?: when {
        classroom && deskEnabled && desk == null -> "Completa le tre misure del banco o rimuovi il campione."
        classroom && chairEnabled && chair == null -> "Completa le tre misure della sedia o rimuovi il campione."
        else -> null
    }
    if (problem != null && height.isNotBlank()) Text(problem, color = MaterialTheme.colorScheme.error)
    return calibration.takeIf { problem == null }
}

@Composable
private fun sampleFields(label: String, enabled: Boolean, toggle: (Boolean) -> Unit): SampleSize? {
    var width by rememberSaveable { mutableStateOf("") }
    var depth by rememberSaveable { mutableStateOf("") }
    var height by rememberSaveable { mutableStateOf("") }
    TextButton({ toggle(!enabled) }) { Text(if (enabled) "Rimuovi $label" else "+ $label campione") }
    if (!enabled) return null
    Dimension("Larghezza", width, Modifier.fillMaxWidth()) { width = it }
    Dimension("Profondità", depth, Modifier.fillMaxWidth()) { depth = it }
    Dimension("Altezza", height, Modifier.fillMaxWidth()) { height = it }
    return SampleSize(meters(width) ?: return null, meters(depth) ?: return null, meters(height) ?: return null)
}

private fun planBounds(room: Dimensions, width: Float, height: Float): Rect {
    val scale = minOf(width / room.width, height / room.depth)
    val halfWidth = (room.width * scale / 2).toFloat()
    val halfDepth = (room.depth * scale / 2).toFloat()
    return Rect(width / 2 - halfWidth, height / 2 - halfDepth, width / 2 + halfWidth, height / 2 + halfDepth)
}

private fun tappedMeters(value: Double) =
    value.toBigDecimal().setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

@Composable
private fun RotationPlan(room: Dimensions, x: Double?, y: Double?, onTap: (String, String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text("W1 · Fronte", modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("W4")
        Canvas(Modifier.weight(1f).height(160.dp).padding(horizontal = 10.dp).pointerInput(room) {
            detectTapGestures { point ->
                val bounds = planBounds(room, size.width.toFloat(), size.height.toFloat())
                if (bounds.contains(point)) {
                    onTap(tappedMeters((point.x - bounds.left) / bounds.width * room.width),
                        tappedMeters((point.y - bounds.top) / bounds.height * room.depth))
                }
            }
        }) {
            val bounds = planBounds(room, size.width, size.height)
            drawRect(colors.surface, bounds.topLeft, bounds.size)
            drawRect(colors.onSurfaceVariant, bounds.topLeft, bounds.size, style = Stroke(2.dp.toPx()))
            drawLine(colors.primary, bounds.topLeft, bounds.topRight, 4.dp.toPx())
            if (x != null && y != null && x < room.width && y < room.depth) {
                val point = Offset(bounds.left + (x / room.width * bounds.width).toFloat(),
                    bounds.top + (y / room.depth * bounds.height).toFloat())
                drawCircle(colors.primary, 6.dp.toPx(), point)
            }
        }
        Text("W2")
    }
}
