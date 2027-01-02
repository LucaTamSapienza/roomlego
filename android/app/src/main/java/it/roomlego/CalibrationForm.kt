package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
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
internal fun calibrationForm(
    room: Dimensions?, editing: Boolean, classroom: Boolean, onClassroom: (Boolean) -> Unit, onEdit: () -> Unit
): Calibration? {
    var height by rememberSaveable { mutableStateOf("1,45") }
    var manual by rememberSaveable { mutableStateOf(false) }
    var x by rememberSaveable { mutableStateOf("") }
    var y by rememberSaveable { mutableStateOf("") }
    var radius by rememberSaveable { mutableStateOf("") }
    var deskEnabled by rememberSaveable { mutableStateOf(false) }
    var chairEnabled by rememberSaveable { mutableStateOf(false) }

    val radiusM = if (radius.isBlank()) 0.0 else radius.trim().replace(',', '.').toDoubleOrNull()
    if (editing) {
        TextButton({
            height = "1,45"
            manual = false
            radius = ""
            x = ""
            y = ""
            deskEnabled = false
            chairEnabled = false
            onClassroom(false)
        }) { Text("Usa impostazioni standard") }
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
        OutlinedTextField(
            value = radius, onValueChange = { radius = it }, label = { Text("Raggio (facoltativo)") },
            suffix = { Text("m") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = radiusM == null || radiusM !in 0.0..0.8
        )
        if (classroom) {
            Text("Le file di banchi sono rivolte verso la prima parete W1 (lavagna).")
            Text("Puoi aggiungere le misure di un banco o di una sedia campione.")
        }
    } else {
        val position = if (manual) "Altro punto" else "Al centro"
        val lens = meters(height)?.let { lensMetres(it) } ?: "Altezza da correggere"
        CalibrationRow(
            scanPositionIcon, "Posizione e altezza", "$position · $lens", Modifier.clickable(onClick = onEdit)
        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
        CalibrationRow(
            scanClassroomIcon, "Modalità aula", "Per file di banchi e sedie",
            Modifier.toggleable(classroom, role = Role.Switch, onValueChange = onClassroom)
        ) {
            val colors = MaterialTheme.colorScheme
            Switch(classroom, onCheckedChange = null, colors = SwitchDefaults.colors(
                checkedTrackColor = colors.onSurface, checkedThumbColor = colors.surface,
                uncheckedTrackColor = colors.onSurface.copy(alpha = .2f),
                uncheckedThumbColor = colors.surface, uncheckedBorderColor = androidx.compose.ui.graphics.Color.Transparent
            ))
        }
    }
    val desk = sampleFields("Banco", editing && classroom, classroom && deskEnabled) { deskEnabled = it }
    val chair = sampleFields("Sedia", editing && classroom, classroom && chairEnabled) { chairEnabled = it }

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
    if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error)
    return calibration.takeIf { problem == null }
}

@Composable
private fun CalibrationRow(
    icon: ImageVector, title: String, subtitle: String, modifier: Modifier, trailing: @Composable () -> Unit
) {
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .06f)) {
            Icon(icon, null, Modifier.size(46.dp).padding(12.dp), tint = MaterialTheme.colorScheme.onSurface)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
private fun sampleFields(label: String, visible: Boolean, enabled: Boolean, toggle: (Boolean) -> Unit): SampleSize? {
    var width by rememberSaveable { mutableStateOf("") }
    var depth by rememberSaveable { mutableStateOf("") }
    var height by rememberSaveable { mutableStateOf("") }
    if (visible) TextButton({ toggle(!enabled) }) { Text(if (enabled) "Rimuovi $label" else "+ $label campione") }
    if (!enabled) return null
    if (visible) {
        Dimension("Larghezza", width, Modifier.fillMaxWidth()) { width = it }
        Dimension("Profondità", depth, Modifier.fillMaxWidth()) { depth = it }
        Dimension("Altezza", height, Modifier.fillMaxWidth()) { height = it }
    }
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
