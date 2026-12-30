package it.roomlego

import android.graphics.Bitmap
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
    val formState = rememberSaveableStateHolder()
    if (ui.page != Page.NEW && ui.page != Page.CAPTURE) {
        LaunchedEffect(ui.page) { formState.removeState("newRoom") }
    }
    val back = {
        model.go(when (ui.page) {
            Page.SETTINGS, Page.BUILDING -> Page.HOME
            Page.CAPTURE -> if (ui.burst?.count == 0) Page.NEW else Page.BUILDING
            else -> Page.BUILDING
        })
    }
    androidx.activity.compose.BackHandler(ui.page != Page.HOME || blocked) {
        if (!blocked) back()
    }
    MaterialTheme(colorScheme = palette) {
        Surface(Modifier.fillMaxSize(), color = palette.background) {
            val signingIn = ui.page == Page.HOME && ui.uid.isEmpty()
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                if (ui.page != Page.EDIT) {
                    Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (ui.page != Page.HOME) TextButton(back, enabled = !blocked) { Text("‹ Indietro") }
                        Image(painterResource(R.drawable.roomlego), null, Modifier.size(36.dp))
                        Text("RoomLego", color = mint, style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        if (ui.page == Page.HOME) {
                            TextButton({ model.go(Page.SETTINGS) }, enabled = !blocked) { Text("Server") }
                        }
                    }
                }
                if (blocked) LinearProgressIndicator(Modifier.fillMaxWidth())
                key(ui.page, ui.selected, ui.room?.confirmed) {
                    if (ui.page == Page.EDIT) {
                        Editor(ui, model, back)
                    } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!signingIn) ui.message?.let {
                            Text(it, color = if (ui.failed || ui.conflict) palette.error else mint)
                        }
                        ui.listenerError?.let { Text(it, color = palette.error) }
                        if (ui.conflict) {
                            OutlinedButton(model::refresh, enabled = !blocked) { Text("Ricarica dal Cloud") }
                        }
                        when (ui.page) {
                            Page.HOME -> Home(ui, model)
                            Page.SETTINGS -> Settings(ui, model)
                            Page.BUILDING -> BuildingScreen(ui, model)
                            Page.NEW -> formState.SaveableStateProvider("newRoom") {
                                RoomForm(ui.canUseTestImages, model::start)
                            }
                            Page.CAPTURE -> camera()
                            Page.EDIT -> Unit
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
        if (model.firebaseReady) {
            FirebaseLogin(ui.busy, model)
        } else if (demoUsers.isEmpty()) {
            Text("Configura Firebase per accedere.")
        }
        ui.message?.let { Text(it, color = mint) }
        if (demoUsers.isNotEmpty()) {
            Text("Demo locale", color = mint)
            for (uid in demoUsers) {
                OutlinedButton({ model.loginDemo(uid) }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                    Text(uid.replaceFirstChar { it.uppercase() })
                }
            }
        }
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

private fun Modifier.onEnter(enabled: Boolean = true, action: () -> Unit) = onPreviewKeyEvent { event ->
    if (enabled && (event.key == Key.Enter || event.key == Key.NumPadEnter)) {
        if (event.type == KeyEventType.KeyUp) action()
        true
    } else false
}

@Composable
private fun FirebaseLogin(busy: Boolean, model: RoomModel) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var passwordFocused by remember { mutableStateOf(false) }
    val passwordFocus = remember { FocusRequester() }
    val passwordGroup = remember { BringIntoViewRequester() }
    val focus = LocalFocusManager.current
    val canLogin = !busy && email.isNotBlank() && password.isNotBlank()

    fun next() {
        passwordFocus.requestFocus()
    }

    fun login() {
        if (!canLogin) return
        focus.clearFocus()
        model.login(email, password)
    }

    OutlinedTextField(
        value = email,
        onValueChange = { email = it },
        modifier = Modifier.fillMaxWidth().onEnter(action = ::next),
        label = { Text("Email") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { next() }, onDone = { next() })
    )
    // Ripeti la richiesta se la tastiera ridimensiona la finestra dopo il cambio di focus.
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(passwordFocused, imeBottom) {
        if (passwordFocused) passwordGroup.bringIntoView()
    }
    Column(Modifier.bringIntoViewRequester(passwordGroup), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth()
                .focusRequester(passwordFocus)
                .onFocusChanged { passwordFocused = it.isFocused }
                .onEnter(enabled = passwordFocused, action = ::login),
            label = { Text("Password") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { login() }),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { showPassword = !showPassword }) {
                    Text(if (showPassword) "Nascondi" else "Mostra")
                }
            }
        )
        Button(::login, Modifier.fillMaxWidth(), enabled = canLogin) {
            Text("Accedi con Firebase")
        }
    }
    TextButton(
        onClick = {
            focus.clearFocus()
            model.resetPassword(email)
        },
        enabled = !busy && validResetEmail(email)
    ) {
        Text("Imposta o recupera password")
    }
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
        val suffix = if (ui.drafts.count { it.name == draft.name } > 1) " · ${draft.requestId.take(8)}" else ""
        Text("${draft.name} · ${draft.count}/8 foto$suffix", fontWeight = FontWeight.Bold)
        if (draft.synthetic) Text("Immagini di test", color = mint)
        draft.closureDegrees?.let {
            Text(closureSummary(it, draft.partialClosure), color = if (it > 5) palette.error else mint)
        }
        val received = detail.rooms.any { it.requestId == draft.requestId && it.authorUid == ui.uid }
        if (received) Text("Proposta già presente nelle stanze. Puoi eliminare le foto locali.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (received) {
                Text("Foto locali")
            } else if (draft.count == FRAME_COUNT) {
                Button({ model.upload(draft) }, enabled = !ui.busy) { Text("Invia all’Edge") }
            } else if (draft.resumable) {
                Button({ model.resume(draft) }, enabled = !ui.busy) { Text("Riprendi") }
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
        if (!received && draft.count == FRAME_COUNT) {
            if (ui.captures.any { it.id == draft.requestId }) {
                Text("Copia privata salvata · ${draft.requestId.take(8)}", color = mint,
                    style = MaterialTheme.typography.bodyMedium)
            } else {
                var save by remember(draft.requestId) { mutableStateOf(false) }
                TextButton({ save = true }, enabled = !ui.busy) { Text("Conserva per le prove") }
                if (save) AlertDialog(
                    onDismissRequest = { save = false },
                    title = { Text("Conservare gli scatti?") },
                    text = { Text("Salva una copia delle 8 foto di ${draft.name} e dei dati di scansione " +
                        "nell’archivio privato dell’app. Resterà sul telefono dopo l’invio o l’eliminazione " +
                        "della bozza, anche dopo il logout. Per ritrovarla o eliminarla usa lo stesso " +
                        "account, servizio ed edificio. Per copiarla sul Mac serve ADB con l’app di debug.") },
                    confirmButton = {
                        TextButton({ save = false; model.saveCapture(draft) }) { Text("Salva copia") }
                    },
                    dismissButton = { TextButton({ save = false }) { Text("Annulla") } }
                )
            }
        }
    }
    if (ui.captures.isNotEmpty()) CaptureList(ui, model)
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
                val owner = if (room.authorUid == ui.uid) "La tua stanza" else "Altro membro"
                Text("$owner · $status", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (detail.rooms.isEmpty()) Text("Nessuna stanza. Aggiorna per leggere le proposte condivise.")
    HorizontalDivider()
    TextButton({ model.go(Page.LAB) }, enabled = !ui.busy) { Text("Benchmark Lab") }
}

@Composable
private fun CaptureList(ui: Ui, model: RoomModel) {
    var expanded by remember(ui.scope, ui.detail?.buildingId) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }, enabled = !ui.busy) {
        Text(if (expanded) "Nascondi copie private" else "Copie private per le prove (${ui.captures.size})")
    }
    if (!expanded) return
    Text("Per il Mac usa ADB con l’app di debug. Ogni prova crea una bozza locale da inviare a parte.",
        style = MaterialTheme.typography.bodyMedium)
    for (capture in ui.captures) {
        var delete by remember(capture.id) { mutableStateOf(false) }
        Text("${capture.name ?: "Copia illeggibile"} · ${capture.id.take(8)}", fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (capture.name != null && (!capture.synthetic || ui.canUseTestImages)) {
                OutlinedButton({ model.replayCapture(capture) }, enabled = !ui.busy) { Text("Nuova bozza") }
            }
            TextButton({ delete = true }, enabled = !ui.busy) { Text("Elimina copia") }
        }
        if (delete) AlertDialog(
            onDismissRequest = { delete = false },
            title = { Text("Eliminare la copia privata?") },
            text = { Text("Saranno cancellati gli scatti archiviati (${capture.id.take(8)}). " +
                "Per eliminare una bozza usa il comando nella sezione Bozze locali.") },
            confirmButton = {
                TextButton({ delete = false; model.deleteCapture(capture) }) { Text("Elimina") }
            },
            dismissButton = { TextButton({ delete = false }) { Text("Annulla") } }
        )
    }
}

@Composable
internal fun CaptureScreen(
    burst: Burst, preview: PreviewView, pose: Pose?, field: CaptureField?, sensorReady: Boolean,
    ready: Boolean, busy: Boolean, error: String?, retry: () -> Unit, shoot: () -> Unit,
    reference: Bitmap?, review: Review?, align: () -> Unit, repeat: () -> Unit, accept: (Review) -> Unit,
    measureClosure: () -> Unit, skipClosure: () -> Unit
) {
    val closing = burst.count == FRAME_COUNT
    if (closing) {
        Title("8 foto salvate")
        Text("Ruota ancora a destra e ritrova la prima inquadratura. Quando le immagini coincidono, misura lo scarto.")
        TextButton(skipClosure, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Salta il controllo") }
        if (reference == null) return
    }
    val number = "Foto ${burst.count + 1}/$FRAME_COUNT"
    if (review != null) {
        Title("$number · Nitidezza bassa")
        Text("La foto potrebbe essere mossa o mostrare una parete uniforme. Controlla i dettagli.")
        Image(review.image.asImageBitmap(), "Scatto da controllare",
            Modifier.fillMaxWidth().height(220.dp).background(Color.Black), contentScale = ContentScale.Fit)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(repeat, enabled = !busy) { Text("Ripeti") }
            Button({ accept(review) }, Modifier.weight(1f), enabled = !busy) { Text("Usa comunque") }
        }
        return
    }
    if (!closing) Title(burst.name)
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
    if (reference != null) {
        if (!closing) {
            Text("$number · Obiettivo ${targetAngle(burst.count)}°", fontWeight = FontWeight.Bold)
            Text("Torna nello stesso punto e riallinea la fotocamera alla prima inquadratura.")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Prima foto")
                Image(reference.asImageBitmap(), "Prima inquadratura",
                    Modifier.fillMaxWidth().height(200.dp).background(Color.Black), contentScale = ContentScale.Fit)
            }
            Column(Modifier.weight(1f)) {
                Text("In diretta")
                AndroidView(factory = { preview }, modifier = Modifier.fillMaxWidth().height(200.dp)
                    .background(Color.Black))
            }
        }
        Button(if (closing) measureClosure else align, enabled = pose != null && !busy,
            modifier = Modifier.fillMaxWidth()) {
            Text(if (closing) "Misura lo scarto" else "Allinea e continua")
        }
        return
    }
    Guide(burst, pose)
    if (pose != null) {
        val metadata = burst.metadata
        val hint = framingHint(pose, field, floorTarget(metadata.declaredDimensionsM),
            metadata.calibration?.cameraHeightM ?: 1.45)
        Text("$hint Includi la base dei mobili.",
            style = MaterialTheme.typography.bodyMedium)
    }
    AndroidView(factory = { preview }, modifier = Modifier.fillMaxWidth().height(300.dp)
        .clip(RoundedCornerShape(18.dp)).background(Color.Black))
    Button(shoot, enabled = pose != null && !busy, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(if (busy) "$number · Controllo nitidezza…" else "Scatta foto ${burst.count + 1}/$FRAME_COUNT")
    }
}

@Composable
private fun RoomForm(canUseTestImages: Boolean, start: (String, Double, Double, Boolean, Calibration?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var width by rememberSaveable { mutableStateOf("") }
    var depth by rememberSaveable { mutableStateOf("") }
    var calibrate by rememberSaveable { mutableStateOf(false) }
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
    Text("Per la prima foto punta l’obiettivo perpendicolarmente alla parete frontale W1 " +
        "(la lavagna in aula). Usa il formato ritratto e ruota sul posto di 45° a destra dopo ogni foto.",
        color = palette.onSurfaceVariant)
    if (!calibrate) {
        Text("Parti dal centro, con il telefono vicino al corpo e l’obiettivo a circa 1,45 m da terra.",
            color = palette.onSurfaceVariant)
    }
    TextButton({ calibrate = !calibrate }) {
        Text(if (calibrate) "Usa impostazioni standard" else "Calibra posizione e altezza (facoltativo)")
    }
    val room = if (w != null && d != null) Dimensions(w, d) else null
    val calibration = if (calibrate) calibrationForm(room) else null
    Button(
        onClick = {
            focus.clearFocus()
            start(name.trim(), room!!.width, room.depth, false, calibration)
        },
        enabled = name.isNotBlank() && name.length <= 100 && !name.trim().startsWith("TEST ·") &&
            room != null && (!calibrate || calibration != null),
        modifier = Modifier.fillMaxWidth().height(56.dp)
    ) { Text("Apri fotocamera") }
    if (canUseTestImages) {
        OutlinedButton({
            val title = name.trim().ifEmpty { "Stanza" }
            start("TEST · $title", w ?: 4.0, d ?: 3.0, true, null)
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
        burst.count == 0 && burst.metadata.calibration?.classroom == true -> "Punta perpendicolarmente alla lavagna (W1)"
        burst.count == 0 -> "Punta perpendicolarmente alla parete W1"
        abs(delta) <= 3 -> "Mantieni la posizione"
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
