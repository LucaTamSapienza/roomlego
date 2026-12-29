package it.roomlego

import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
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
fun RoomLegoScreen(ui: Ui, model: RoomModel, shooting: Boolean, camera: @Composable () -> Unit) {
    ObserveBuilding(ui, model)
    val blocked = ui.busy || shooting
    val back = {
        model.go(when (ui.page) {
            Page.SETTINGS, Page.BUILDING -> Page.HOME
            Page.CAPTURE -> Page.NEW
            else -> Page.BUILDING
        })
    }
    androidx.activity.compose.BackHandler(ui.page != Page.HOME || blocked) {
        if (!blocked) back()
    }
    MaterialTheme(colorScheme = palette) {
        Surface(Modifier.fillMaxSize(), color = palette.background) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (ui.page != Page.HOME) TextButton(back, enabled = !blocked) { Text("‹ Indietro") }
                    Image(painterResource(R.drawable.roomlego), null, Modifier.size(36.dp))
                    Text("RoomLego", color = mint, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    if (ui.page == Page.HOME) {
                        TextButton({ model.go(Page.SETTINGS) }, enabled = !blocked) { Text("Server") }
                    }
                }
                if (blocked) LinearProgressIndicator(Modifier.fillMaxWidth())
                ui.message?.let {
                    Text(it, color = if (ui.conflict) palette.error else mint, modifier = Modifier.padding(vertical = 8.dp))
                }
                if (ui.conflict) {
                    OutlinedButton(model::refresh, enabled = !blocked) { Text("Ricarica dal Cloud") }
                }
                key(ui.page, ui.selected) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (ui.page) {
                            Page.HOME -> Home(ui, model)
                            Page.SETTINGS -> Settings(ui, model)
                            Page.BUILDING -> BuildingScreen(ui, model)
                            Page.NEW -> RoomForm(ui.canUseTestImages, model::start)
                            Page.CAPTURE -> camera()
                            Page.EDIT -> Editor(ui, model)
                            Page.LAYOUT -> Builder(ui, model)
                            Page.LAB -> Lab(ui, model)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Title(value: String) {
    Text(value, style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun Home(ui: Ui, model: RoomModel) {
    if (ui.uid.isEmpty()) {
        Title("Accedi")
        if (demoUsers.isNotEmpty()) {
            Text("Demo locale", color = mint)
            for (uid in demoUsers) {
                OutlinedButton({ model.loginDemo(uid) }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                    Text(uid.replaceFirstChar { it.uppercase() })
                }
            }
        }
        if (model.firebaseReady) {
            var email by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Button({ model.login(email, password) }, enabled = !ui.busy && email.isNotBlank() && password.isNotBlank()) {
                Text("Accedi con Firebase")
            }
            TextButton({ model.resetPassword(email) }, enabled = !ui.busy && validResetEmail(email)) {
                Text("Imposta o recupera password")
            }
        } else if (demoUsers.isEmpty()) Text("Configura Firebase per accedere.")
        return
    }
    Text("${if (ui.demo) "Demo locale" else "Account"} · ${ui.uid}", color = mint)
    Title("Edifici")
    Button(model::refresh, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Aggiorna dal Cloud") }
    if (ui.buildings.isEmpty()) Text("Nessun edificio disponibile.")
    for (building in ui.buildings) {
        OutlinedButton({ model.open(building) }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
            Text(building.name)
        }
    }
    TextButton(model::logout, enabled = !ui.busy) { Text("Cambia account") }
}

@Composable
private fun Settings(ui: Ui, model: RoomModel) {
    var edge by remember { mutableStateOf(ui.servers.edge) }
    var cloud by remember { mutableStateOf(ui.servers.cloud) }
    var vision by remember { mutableStateOf(ui.servers.vision) }
    Title("Server")
    Text(if (ui.demo) "Demo locale · HTTP o HTTPS" else "Usa indirizzi HTTPS completi.")
    OutlinedTextField(edge, { edge = it }, label = { Text("Edge") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(cloud, { cloud = it }, label = { Text("Cloud") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(vision, { vision = it }, label = { Text("Cloud Vision · benchmark") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Button({ model.configure(edge, cloud, vision) }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Salva indirizzi") }
    OutlinedButton(model::checkServers, Modifier.fillMaxWidth(),
        enabled = !ui.busy && edge == ui.servers.edge && cloud == ui.servers.cloud && vision == ui.servers.vision) { Text("Verifica connessione") }
}

@Composable
private fun BuildingScreen(ui: Ui, model: RoomModel) {
    val detail = ui.detail!!
    Title(detail.name)
    val confirmed = detail.rooms.count { it.confirmed }
    val count = if (confirmed == 1) "1 stanza confermata" else "$confirmed stanze confermate"
    Text("$count · Pianta v${detail.layout?.version ?: 0}",
        color = palette.onSurfaceVariant)
    ui.remoteUpdate?.let { Text(it, color = mint) }
    Button({ model.go(Page.NEW) }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Nuova stanza") }
    OutlinedButton({ model.go(Page.LAYOUT) }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
        Text(if (ui.layoutDraft != null) "Riprendi bozza 2D" else "Assembla in 2D")
    }
    TextButton(model::refresh, enabled = !ui.busy) { Text("Aggiorna e sincronizza") }
    if (!ui.demo && model.firebaseReady) NotificationSettings(ui, model)
    if (ui.drafts.isNotEmpty()) Title("Bozze locali")
    for (draft in ui.drafts) {
        var discard by remember(draft.requestId) { mutableStateOf(false) }
        Text("${draft.name} · ${draft.count}/8 foto", fontWeight = FontWeight.Bold)
        if (draft.synthetic) Text("Immagini di test", color = mint)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (draft.count == FRAME_COUNT) {
                Button({ model.upload(draft) }, enabled = !ui.busy) { Text("Invia all’Edge") }
            } else Text("Incompleta")
            TextButton({ discard = true }, enabled = !ui.busy) { Text("Elimina") }
        }
        if (discard) AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Eliminare la bozza?") },
            text = { Text("Le foto di ${draft.name} saranno cancellate.") },
            confirmButton = { TextButton({ discard = false; model.discard(draft) }) { Text("Elimina") } },
            dismissButton = { TextButton({ discard = false }) { Text("Annulla") } }
        )
    }
    HorizontalDivider()
    Title("Stanze")
    for (room in detail.rooms) {
        val status = when {
            room.confirmed -> "Confermata · v${room.version}"
            room.syncStatus == "PENDING_SYNC" -> "In attesa del Cloud"
            else -> "Proposta sincronizzata"
        }
        OutlinedButton({ model.edit(room) }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(room.roomName, fontWeight = FontWeight.Bold)
                Text("${room.authorUid} · $status", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (detail.rooms.isEmpty()) Text("Nessuna stanza. Aggiorna per leggere le proposte condivise.")
    HorizontalDivider()
    TextButton({ model.go(Page.LAB) }, enabled = !ui.busy) { Text("Benchmark Lab") }
}

@Composable
fun CaptureScreen(
    burst: Burst, preview: PreviewView, pose: Pose?, sensorReady: Boolean,
    ready: Boolean, busy: Boolean, error: String?, retry: () -> Unit, shoot: () -> Unit
) {
    Title(burst.name)
    if (!sensorReady) {
        Text("Sensore di rotazione indisponibile.")
        return
    }
    if (error != null) Text(error, color = palette.error)
    if (!ready) {
        if (error == null) Text("Apertura della fotocamera…")
        else Button(retry) { Text("Riprova") }
        return
    }
    Guide(burst, pose)
    AndroidView(factory = { preview }, modifier = Modifier.fillMaxWidth().height(300.dp)
        .clip(RoundedCornerShape(18.dp)).background(Color.Black))
    Button(shoot, enabled = pose != null && !busy, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(if (busy) "Controllo nitidezza…" else "Scatta foto ${burst.count + 1} di 8")
    }
}

@Composable
private fun RoomForm(canUseTestImages: Boolean, start: (String, Double, Double, Boolean) -> Unit) {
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
            start(name.trim(), w!!, d!!, false)
        },
        enabled = name.isNotBlank() && name.length <= 100 && !name.trim().startsWith("TEST ·") && w != null && d != null,
        modifier = Modifier.fillMaxWidth().height(56.dp)
    ) { Text("Apri fotocamera") }
    if (canUseTestImages) {
        OutlinedButton({
            val title = name.trim().ifEmpty { "Stanza" }
            start("TEST · $title", w ?: 4.0, d ?: 3.0, true)
        }, Modifier.fillMaxWidth(), enabled = name.length <= 93 && (width.isEmpty() || w != null) && (depth.isEmpty() || d != null)) {
            Text("Prova con 8 immagini di test")
        }
        Text("Genera JPEG sintetici sul telefono. Misure predefinite 4 × 3 m.", style = MaterialTheme.typography.bodyMedium)
    }
}

fun meters(value: String) = value.trim().replace(',', '.').toDoubleOrNull()
    ?.takeIf { it.isFinite() && it > 0 && it <= 100 }

@Composable
fun Dimension(label: String, value: String, modifier: Modifier, update: (String) -> Unit) {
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
                Text("Direzione ${angle.roundToInt() % 360}° · Inclinazione ${pose.pitch.roundToInt()}° · Rollio ${pose.roll.roundToInt()}°",
                    style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant)
            }
        }
    }
}
