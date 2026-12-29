package it.roomlego

import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val mint = Color(0xFF80E4C0)
private val palette = darkColorScheme(
    primary = mint,
    onPrimary = Color(0xFF073929),
    background = Color(0xFF101D20),
    surface = Color(0xFF192C30),
    onSurface = Color(0xFFF0F7F5),
    onSurfaceVariant = Color(0xFFB8CDC9),
    error = Color(0xFFFFB8AB)
)

@Composable
fun RoomLegoScreen(
    burst: Burst?,
    preview: PreviewView,
    pose: Pose?,
    sensorReady: Boolean,
    ready: Boolean,
    busy: Boolean,
    error: String?,
    start: (String, Double, Double) -> Unit,
    retry: () -> Unit,
    shoot: () -> Unit,
    reset: () -> Unit
) {
    MaterialTheme(colorScheme = palette) {
        Surface(Modifier.fillMaxSize(), color = palette.background) {
            Column(
                Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("RoomLego", color = mint, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                if (!sensorReady) {
                    Text("Sensore di rotazione non disponibile su questo dispositivo.", color = palette.error)
                } else if (burst == null) {
                    RoomForm(start)
                } else if (burst.count == FRAME_COUNT) {
                    Text("Stanza salvata", style = MaterialTheme.typography.headlineMedium)
                    Text("${burst.name} · 8 foto nella memoria privata dell’app")
                    Text("Cartella di acquisizione", color = palette.onSurfaceVariant)
                    Text(burst.id)
                    Button(reset, Modifier.fillMaxWidth()) { Text("Nuova stanza") }
                } else {
                    Text(burst.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                    if (ready) {
                        Guide(burst, pose)
                        AndroidView(
                            factory = { preview },
                            modifier = Modifier.fillMaxWidth().height(310.dp)
                                .clip(RoundedCornerShape(20.dp)).background(Color.Black)
                        )
                        if (error != null) Text(error, color = palette.error)
                        Button(
                            onClick = shoot,
                            enabled = pose != null && !busy,
                            modifier = Modifier.fillMaxWidth().height(56.dp)
                        ) {
                            Text(if (busy) "Salvataggio…" else "Scatta foto ${burst.count + 1} di 8")
                        }
                    } else if (error == null) {
                        Text("Apertura della fotocamera…")
                    } else {
                        Text(error, color = palette.error)
                        Button(retry, Modifier.fillMaxWidth()) { Text("Riprova") }
                    }
                    TextButton(reset, enabled = !busy) { Text("Torna ai dati della stanza") }
                }
            }
        }
    }
}

@Composable
private fun RoomForm(start: (String, Double, Double) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var width by rememberSaveable { mutableStateOf("") }
    var depth by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val w = meters(width)
    val d = meters(depth)
    Text("Nuova stanza", style = MaterialTheme.typography.headlineMedium)
    Text("Misura la stanza e inserisci le dimensioni in metri.", color = palette.onSurfaceVariant)
    OutlinedTextField(
        value = name, onValueChange = { name = it }, label = { Text("Nome della stanza") },
        singleLine = true, modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Dimension("Larghezza", width, Modifier.weight(1f)) { width = it }
        Dimension("Profondità", depth, Modifier.weight(1f)) { depth = it }
    }
    Text("Mettiti al centro, tieni il telefono verticale e inquadra la prima parete. " +
        "Dopo ogni foto ruota di 45° verso destra.", color = palette.onSurfaceVariant)
    Button(
        onClick = {
            focus.clearFocus()
            start(name.trim(), w!!, d!!)
        },
        enabled = name.isNotBlank() && w != null && d != null,
        modifier = Modifier.fillMaxWidth().height(56.dp)
    ) { Text("Apri fotocamera") }
}

private fun meters(value: String) = value.trim().replace(',', '.').toDoubleOrNull()
    ?.takeIf { it.isFinite() && it > 0 }

@Composable
private fun Dimension(label: String, value: String, modifier: Modifier, update: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = update, label = { Text(label) },
        suffix = { Text("m") }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = value.isNotEmpty() && meters(value) == null
    )
}

@Composable
private fun Guide(burst: Burst, pose: Pose?) {
    val target = targetAngle(burst.count)
    val angle = burst.origin?.let { pose?.relativeTo(it) } ?: 0.0
    val delta = correction(target, angle)
    val instruction = when {
        pose == null -> "Tieni il telefono verticale"
        burst.count == 0 -> "Inquadra la prima parete"
        abs(delta) <= 5 -> "Mantieni la posizione"
        delta > 0 -> "Ruota a destra di ${delta.roundToInt()}°"
        else -> "Ruota a sinistra di ${(-delta).roundToInt()}°"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Canvas(Modifier.size(92.dp)) {
            val radius = size.minDimension / 2 - 7.dp.toPx()
            fun point(degrees: Double): Offset {
                val theta = Math.toRadians(degrees)
                return center + Offset(sin(theta).toFloat(), -cos(theta).toFloat()) * radius
            }
            repeat(FRAME_COUNT) { index ->
                val color = when {
                    index < burst.count -> mint
                    index == burst.count -> Color.White
                    else -> Color(0xFF476064)
                }
                drawCircle(color, 5.dp.toPx(), point(targetAngle(index).toDouble()))
            }
            if (pose != null) {
                drawLine(mint, center, point(angle), 3.dp.toPx())
                drawCircle(mint, 4.dp.toPx(), center)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Obiettivo $target°", style = MaterialTheme.typography.titleLarge)
            Text(instruction, color = mint)
            if (pose != null) {
                Text("Direzione ${angle.roundToInt() % 360}° · Inclinazione ${pose.pitch.roundToInt()}°",
                    style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant)
            }
        }
    }
}
