package it.roomlego

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PhotoOpeningDialog(ui: Ui, plan: Floorplan, existing: Opening?, close: () -> Unit, apply: (Opening) -> Unit) {
    val context = LocalContext.current
    val id = plan.requestId
    val archive = remember(ui.scope, id, plan.buildingId) {
        CaptureArchive(context.filesDir, context.noBackupFilesDir, ui.scope, plan.buildingId)
    }
    var index by remember { mutableIntStateOf(0) }
    var type by remember { mutableStateOf(existing?.type ?: "door") }
    var taps by remember { mutableStateOf(emptyList<Jamb>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var meta by remember(archive) { mutableStateOf<Metadata?>(null) }
    var failed by remember(archive) { mutableStateOf(false) }
    LaunchedEffect(archive) {
        if (ui.uid.isNotBlank() && plan.authorUid == ui.uid && plan.buildingId == ui.detail?.buildingId) {
            meta = withContext(Dispatchers.IO) { archive.reviewMetadata(id) }
        }
        failed = meta == null
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeading(if (existing == null) "Apertura da foto" else "Correggi da foto") {
                    TextButton(close) { Text("Chiudi") }
                }
                val data = meta
                if (data == null) {
                    if (failed) Text("Copia privata non disponibile. Torna alla pianta e tocca una parete.")
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    return@Column
                }
                Text(when (taps.size) {
                    0 -> "Tocca un bordo verticale della porta o finestra."
                    1 -> "Tocca il bordo opposto. Puoi cambiare fotogramma."
                    else -> "Controlla la stima. La posizione dipende dalle misure e dalla direzione di ripresa."
                })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    val count = data.frames.size
                    TextButton({ index = (index + count - 1) % count }) { Text("Precedente") }
                    Text("${index + 1} / $count", style = MaterialTheme.typography.titleMedium)
                    TextButton({ index = (index + 1) % count }) { Text("Successiva") }
                }
                key(archive, index) {
                    var photo by remember { mutableStateOf<Bitmap?>(null) }
                    var missing by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        photo = withContext(Dispatchers.IO) {
                            val file = archive.reviewFrame(id, index) ?: return@withContext null
                            runCatching { thumbnail(file) }.getOrNull()
                        }
                        missing = photo == null
                    }
                    val bitmap = photo
                    Box(Modifier.fillMaxWidth().height(315.dp), contentAlignment = Alignment.Center) {
                        if (missing) Text("Foto illeggibile. Prova la successiva.")
                        else if (bitmap == null) CircularProgressIndicator()
                        else {
                            val image = remember(bitmap) { bitmap.asImageBitmap() }
                            val aspect = bitmap.width.toDouble() / bitmap.height
                            Canvas(Modifier.aspectRatio(aspect.toFloat()).clip(MaterialTheme.shapes.medium)
                                .semantics { contentDescription = "Foto ${index + 1}. Per inserire a mano usa le pareti della pianta." }
                                .pointerInput(taps, bitmap) {
                                    detectTapGestures { point ->
                                        if (taps.size >= 2) return@detectTapGestures
                                        val jamb = data.jamb(index, point.x.toDouble() / size.width,
                                            point.y.toDouble() / size.height, aspect, plan.geometry)
                                        if (jamb != null) {
                                            taps = taps + jamb
                                            error = null
                                        } else error = "Direzione incerta. Scegli una foto più frontale."
                                    }
                                }) {
                                drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                                val dots = taps.filter { it.frame == index }.map {
                                    Offset((it.u * size.width).toFloat(), (it.v * size.height).toFloat())
                                }
                                if (dots.size == 2) drawLine(Color.White, dots[0], dots[1], 2.dp.toPx())
                                for (p in dots) {
                                    drawCircle(Color.White, 9.dp.toPx(), p)
                                    drawCircle(blueprint, 6.dp.toPx(), p)
                                }
                            }
                        }
                    }
                }
                val result = if (taps.size == 2) runCatching {
                    plan.fromJambs(taps[0], taps[1], type, existing?.id)
                } else null
                val opening = result?.getOrNull()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(type == "door", { type = "door" }, { Text("Porta") })
                    FilterChip(type == "window", { type = "window" }, { Text("Finestra") })
                }
                (error ?: result?.exceptionOrNull()?.message)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (opening != null) Text("Parete · ${directions[opening.wallId]} · ${number(opening.widthM)} m",
                    style = MaterialTheme.typography.titleMedium)
                else if (taps.size == 1) Text("Primo bordo · ${directions[taps.first().wall]} · Foto ${taps.first().frame + 1}")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ taps = taps.dropLast(1); error = null }, enabled = taps.isNotEmpty(),
                        modifier = Modifier.weight(1f)) { Text("Annulla punto") }
                    Button({ opening?.let(apply) }, enabled = opening != null && !ui.busy, modifier = Modifier.weight(1f)) {
                        Text(if (existing == null) "Aggiungi" else "Correggi")
                    }
                }
            }
        }
    }
}
