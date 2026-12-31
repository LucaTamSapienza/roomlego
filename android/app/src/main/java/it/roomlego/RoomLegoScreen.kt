package it.roomlego

import android.graphics.Bitmap
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
    RoomLegoTheme { darkMode, setDarkMode ->
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                if (ui.page != Page.EDIT) {
                    ScreenHeader(ui, blocked, back) { model.go(Page.SETTINGS) }
                }
                if (blocked) LinearProgressIndicator(Modifier.fillMaxWidth())
                key(ui.page, ui.selected, ui.room?.confirmed) {
                    if (ui.page == Page.EDIT) {
                        Editor(ui, model, back)
                    } else {
                        val scroll = rememberScrollState()
                        LaunchedEffect(ui.message) {
                            if (ui.message != null) scroll.scrollTo(0)
                        }
                        Column(
                            Modifier.weight(1f).verticalScroll(scroll).padding(top = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ui.message?.let { Feedback(it, ui.failed || ui.conflict) }
                            ui.listenerError?.let { Feedback(it, error = true) }
                            if (ui.conflict) {
                                OutlinedButton(model::refresh, enabled = !blocked) { Text("Ricarica dal Cloud") }
                            }
                            when (ui.page) {
                                Page.HOME -> Home(ui, model)
                                Page.SETTINGS -> Settings(ui, model, darkMode, setDarkMode)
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
}

@Composable
private fun ScreenHeader(ui: Ui, blocked: Boolean, back: () -> Unit, settings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (ui.page == Page.HOME) {
            Image(painterResource(R.drawable.roomlego), null, Modifier.size(36.dp))
            Text("RoomLego", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(settings, enabled = !blocked, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("Impostazioni")
            }
        } else {
            TextButton(back, enabled = !blocked, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("‹ Indietro")
            }
            val label = when (ui.page) {
                Page.SETTINGS -> "Impostazioni"
                Page.BUILDING -> "Edifici"
                Page.CAPTURE -> "Scansione"
                else -> ui.detail?.name.orEmpty()
            }
            Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
        }
    }
    HorizontalDivider()
}

@Composable
private fun Feedback(message: String, error: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (error) colors.errorContainer else colors.primaryContainer,
        contentColor = if (error) colors.onErrorContainer else colors.onPrimaryContainer
    ) {
        Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Title(value: String) {
    Text(value, style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun Home(ui: Ui, model: RoomModel) {
    val colors = MaterialTheme.colorScheme
    if (ui.uid.isEmpty()) {
        Title(if (model.firebaseReady) "Il tuo account" else "Accedi")
        if (model.firebaseReady) {
            FirebaseLogin(ui.busy, model)
        } else if (demoUsers.isEmpty()) {
            Text("Configura Firebase per accedere.")
        }
        if (demoUsers.isNotEmpty()) {
            if (model.firebaseReady) HorizontalDivider()
            Text("Demo locale", style = MaterialTheme.typography.titleMedium)
            for (uid in demoUsers) {
                OutlinedButton({ model.loginDemo(uid) }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                    Text(uid.replaceFirstChar { it.uppercase() })
                }
            }
        }
        return
    }
    Text("${if (ui.demo) "Demo locale" else "Account"} · ${ui.uid}",
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Edifici", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
        TextButton(model::refresh, enabled = !ui.busy) { Text("Aggiorna") }
    }
    if (ui.buildings.isEmpty()) {
        Text(if (ui.busy) "Caricamento degli edifici…" else "Tocca Aggiorna per cercare gli edifici a cui hai accesso.",
            color = colors.onSurfaceVariant)
    }
    for (building in ui.buildings) {
        val members = building.members.size
        EntryCard(building.name, enabled = !ui.busy, onClick = { model.open(building) }) {
            Text(if (members == 1) "1 membro" else "$members membri",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
    TextButton(model::logout, enabled = !ui.busy) { Text("Cambia account") }
}

@Composable
private fun EntryCard(
    name: String,
    enabled: Boolean,
    onClick: () -> Unit,
    geometry: Geometry? = null,
    details: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(
            Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            EntryIllustration(geometry)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                details()
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = colors.primary)
        }
    }
}

@Composable
private fun EntryIllustration(geometry: Geometry?) {
    val colors = MaterialTheme.colorScheme
    val ink = if (geometry == null) colors.onPrimaryContainer else colors.onSecondaryContainer
    val background = if (geometry == null) colors.primaryContainer else colors.secondaryContainer
    Canvas(Modifier.size(48.dp).background(background, RoundedCornerShape(12.dp)).padding(10.dp)) {
        val stroke = Stroke(2.dp.toPx())
        if (geometry == null) {
            val unit = size.width / 7f
            drawRect(ink, Offset(unit, 0f), Size(5 * unit, size.height), style = stroke)
            for (row in 1..2) {
                for (column in 2..4 step 2) {
                    drawRect(ink, Offset(column * unit, row * 2 * unit - unit), Size(unit, unit))
                }
            }
            drawRect(ink, Offset(3 * unit, 5 * unit), Size(unit, 2 * unit))
        } else {
            val ratio = (geometry.widthM / geometry.depthM).coerceIn(0.5, 2.0).toFloat()
            val width = size.width * minOf(1f, ratio)
            val height = size.height * minOf(1f, 1f / ratio)
            val corner = center - Offset(width / 2, height / 2)
            drawRect(ink, corner, Size(width, height), style = stroke)
            drawLine(background, corner + Offset(width * 0.2f, height),
                corner + Offset(width * 0.55f, height), 3.dp.toPx())
            drawLine(ink, corner + Offset(width * 0.2f, height),
                corner + Offset(width * 0.2f, height * 0.65f), stroke.width)
        }
    }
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
            Text("Accedi")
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
private fun Settings(ui: Ui, model: RoomModel, darkMode: Boolean, setDarkMode: (Boolean) -> Unit) {
    var edge by remember { mutableStateOf(ui.servers.edge) }
    var cloud by remember { mutableStateOf(ui.servers.cloud) }
    var vision by remember { mutableStateOf(ui.servers.vision) }
    Title("Aspetto")
    Surface(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            Modifier.fillMaxWidth()
                .toggleable(darkMode, role = Role.Switch, onValueChange = setDarkMode)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Tema scuro", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(checked = darkMode, onCheckedChange = null)
        }
    }
    Spacer(Modifier.height(8.dp))
    Title("Server")
    Text(if (ui.demo) "Demo locale · HTTP o HTTPS" else "Usa indirizzi HTTPS completi.")
    OutlinedTextField(edge, { edge = it }, label = { Text("Edge") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(cloud, { cloud = it }, label = { Text("Cloud") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(vision, { vision = it }, label = { Text("Cloud Vision · prove") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Button({ model.configure(edge, cloud, vision) }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Salva indirizzi") }
    OutlinedButton(model::checkServers, Modifier.fillMaxWidth(),
        enabled = !ui.busy && edge == ui.servers.edge && cloud == ui.servers.cloud && vision == ui.servers.vision) { Text("Verifica connessione") }
}

@Composable
private fun BuildingScreen(ui: Ui, model: RoomModel) {
    val detail = ui.detail!!
    val colors = MaterialTheme.colorScheme
    val confirmed = detail.rooms.count { it.confirmed }
    Text(detail.name, style = MaterialTheme.typography.headlineMedium)
    Text(if (confirmed == 1) "1 stanza confermata" else "$confirmed stanze confermate",
        color = colors.onSurfaceVariant)
    ui.remoteUpdate?.let { Feedback(it) }
    val newRoom = { model.go(Page.NEW) }
    val roomButton = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    if (ui.drafts.isEmpty()) {
        Button(newRoom, roomButton, enabled = !ui.busy) { Text("Nuova stanza") }
    } else {
        Title("Bozze sul telefono")
        for (draft in ui.drafts) {
            key(draft.requestId) { DraftCard(draft, ui, model) }
        }
        OutlinedButton(newRoom, roomButton, enabled = !ui.busy) { Text("Nuova stanza") }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Stanze", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        TextButton(model::refresh, enabled = !ui.busy) { Text("Aggiorna") }
    }
    for (room in detail.rooms) {
        EntryCard(room.roomName, enabled = !ui.busy, onClick = { model.edit(room) }, geometry = room.geometry) {
            val status = when {
                room.confirmed -> "Confermata"
                room.syncStatus == "PENDING_SYNC" -> "In attesa di sincronizzazione"
                else -> "Proposta sincronizzata"
            }
            val statusColor = when {
                room.confirmed -> colors.primary
                room.syncStatus == "PENDING_SYNC" -> colors.tertiary
                else -> colors.secondary
            }
            Text(status, style = MaterialTheme.typography.labelLarge, color = statusColor)
            val owner = if (room.authorUid == ui.uid) "La tua stanza" else "Altro membro"
            Text("$owner · ${number(room.geometry.areaM2)} m²",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
    if (detail.rooms.isEmpty()) {
        Text("Qui troverai le stanze dell’edificio e le proposte condivise.", color = colors.onSurfaceVariant)
    }
    HorizontalDivider()
    OutlinedButton({ model.go(Page.LAYOUT) }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
        Text(if (ui.layoutDraft != null) "Riprendi la bozza 2D" else "Planimetria 2D")
    }
    if (ui.captures.isNotEmpty()) CaptureList(ui, model)
    if (!ui.demo && model.firebaseReady && !ui.busy) NotificationSettings(ui, model)
    TextButton({ model.go(Page.LAB) }, enabled = !ui.busy) { Text("Prove di prestazioni") }
}

@Composable
private fun DraftCard(draft: Draft, ui: Ui, model: RoomModel) {
    val colors = MaterialTheme.colorScheme
    var discard by rememberSaveable { mutableStateOf(false) }
    var save by rememberSaveable { mutableStateOf(false) }
    var sending by rememberSaveable { mutableStateOf(false) }
    val received = ui.detail!!.rooms.any { it.requestId == draft.requestId && it.authorUid == ui.uid }
    val complete = draft.complete
    val saved = ui.captures.any { it.id == draft.requestId }
    val suffix = if (ui.drafts.count { it.name == draft.name } > 1) " · ${draft.requestId.take(8)}" else ""
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(draft.name + suffix, style = MaterialTheme.typography.titleLarge)
            val status = when {
                received -> "Proposta già ricevuta"
                complete -> "Pronta per l’invio"
                draft.resumable -> "Scansione da completare"
                else -> "Scansione incompleta"
            }
            Text("$status · ${draft.count}/${if (complete) draft.count else FRAME_COUNT} foto", style = MaterialTheme.typography.titleMedium,
                color = if (complete) colors.primary else colors.tertiary)
            if (draft.synthetic) Text("Immagini di test", color = colors.onSurfaceVariant)
            draft.closureDegrees?.let {
                Text(closureSummary(it, draft.partialClosure), color = if (it > 5) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
            }
            when {
                received -> Text("Puoi eliminare le foto della bozza dal telefono.")
                complete -> {
                    HorizontalDivider()
                    if (saved) {
                        Text("Copia privata salvata · ${draft.requestId.take(8)}", color = colors.primary,
                            style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text("Dopo la ricostruzione, l’app elimina le foto della bozza. " +
                            "Per riutilizzarle, salva prima una copia privata sul telefono.",
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        OutlinedButton({ save = true }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                            Text("Conserva una copia per le prove")
                        }
                    }
                    Button(
                        onClick = {
                            sending = true
                            model.upload(draft)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        enabled = !ui.busy
                    ) { Text("Invia ${draft.count} foto") }
                }
                draft.resumable -> Button({ model.resume(draft) }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                    Text("Riprendi scansione")
                }
            }
            TextButton({ discard = true }, enabled = !ui.busy, modifier = Modifier.align(Alignment.End)) {
                Text("Elimina bozza", color = if (ui.busy) Color.Unspecified else colors.error)
            }
        }
    }
    if (discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text("Eliminare la bozza?") },
        text = { Text("Le foto della bozza di ${draft.name} saranno cancellate.") },
        confirmButton = { TextButton({ discard = false; model.discard(draft) }) { Text("Elimina") } },
        dismissButton = { TextButton({ discard = false }) { Text("Annulla") } }
    )
    if (save) AlertDialog(
        onDismissRequest = { save = false },
        title = { Text("Conservare gli scatti?") },
        text = {
            Text("Le ${draft.count} foto di ${draft.name} e i dati della scansione resteranno nell’archivio privato " +
                "dell’app anche dopo l’invio, l’eliminazione della bozza o la disconnessione. " +
                "Per ritrovare o eliminare la copia, usa lo stesso account, servizio ed edificio.",
                Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = { TextButton({ save = false; model.saveCapture(draft) }) { Text("Salva copia") } },
        dismissButton = { TextButton({ save = false }) { Text("Annulla") } }
    )
    if (sending && ui.busy) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Ricostruzione in corso") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(draft.name, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Il server riceve le ${draft.count} foto e prepara la pianta. Attendi qualche istante.")
                }
            },
            confirmButton = {}
        )
    }
    LaunchedEffect(ui.busy) {
        if (!ui.busy) sending = false
    }
}

@Composable
private fun CaptureList(ui: Ui, model: RoomModel) {
    var expanded by remember(ui.scope, ui.detail?.buildingId) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }, enabled = !ui.busy) {
        Text(if (expanded) "Nascondi copie private" else "Copie private per le prove (${ui.captures.size})")
    }
    if (!expanded) return
    Text("Ogni prova crea una bozza da inviare a parte. Per esportare le copie sul Mac usa ADB con l’app di debug.",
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
                "Per eliminare una bozza usa il comando nella sezione Bozze sul telefono.") },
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
    measureClosure: () -> Unit, skipClosure: () -> Unit,
    videoMode: Boolean, guide: SweepGuide?, switchMode: () -> Unit,
    startVideo: (Boolean) -> Unit, stopVideo: () -> Unit
) {
    val closing = burst.count in setOf(FRAME_COUNT, VIDEO_FRAME_COUNT)
    if (closing) {
        Title("${burst.count} foto salvate")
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
    if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
    if (burst.count == 0 && guide == null) {
        OutlinedButton(switchMode, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (videoMode) "Passa alle 8 foto manuali" else "Passa al video guidato")
        }
    }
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
    if (guide != null) VideoGuide(guide)
    else if (videoMode) Text("Video guidato · 16 foto, una ogni 22,5°", fontWeight = FontWeight.Bold)
    else Guide(burst, pose)
    if (pose != null && guide == null) {
        val metadata = burst.metadata
        val hint = framingHint(pose, field.takeUnless { videoMode && metadata.calibration == null },
            floorTarget(metadata.declaredDimensionsM),
            metadata.calibration?.cameraHeightM ?: 1.45)
        val tilt = if (pose.pitch < -20) " Inclinazione ${abs(pose.pitch).roundToInt()}°. Punta a 10–18° verso il basso." else " Includi la base dei mobili."
        if (videoMode && metadata.calibration?.classroom != true) {
            val warning = openingGuidance(pose.pitch)
            Text(warning ?: "Inquadra stipiti e finestre. Tieni il telefono quasi verticale.",
                color = if (warning != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        } else Text("$hint$tilt", style = MaterialTheme.typography.bodyMedium)
    }
    AndroidView(factory = { preview }, modifier = Modifier.fillMaxWidth().height(if (videoMode) 220.dp else 300.dp)
        .clip(RoundedCornerShape(18.dp)).background(Color.Black))
    if (videoMode) {
        var archive by remember(burst) { mutableStateOf(false) }
        if (guide == null) {
            Text("Inquadra la prima parete. Resta fermo fino a 1/16, poi ruota lentamente a destra sul posto. Mantieni altezza e inclinazione.")
            Row(Modifier.fillMaxWidth().toggleable(archive, enabled = !busy, role = Role.Checkbox) {
                archive = it
            }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(archive, null, enabled = !busy, modifier = Modifier.padding(horizontal = 10.dp))
                Text("Conserva foto e dati dei sensori sul telefono per la verifica, anche dopo l’invio.")
            }
            var checkAngle by remember { mutableStateOf(false) }
            val angleHint = pose?.let { openingGuidance(it.pitch) }
            if (checkAngle) AlertDialog(
                onDismissRequest = { checkAngle = false },
                title = { Text("Controlla l’inquadratura") },
                text = { Text(angleHint ?: "Ora l’inclinazione va bene. Inizia dalla parete frontale.") },
                confirmButton = { TextButton({
                    checkAngle = false
                    startVideo(archive)
                }, enabled = pose != null && !busy) {
                    Text(if (angleHint == null) "Avvia video" else "Avvia comunque")
                } },
                dismissButton = { TextButton({ checkAngle = false }) { Text("Regola") } }
            )
            Button({
                if (angleHint != null && burst.metadata.calibration?.classroom != true) checkAngle = true
                else startVideo(archive)
            }, enabled = pose != null && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Salvataggio…" else "Avvia video senza audio")
            }
        } else {
            OutlinedButton(stopVideo, modifier = Modifier.fillMaxWidth()) { Text("Annulla ripresa") }
        }
        return
    }
    Button(shoot, enabled = pose != null && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(if (busy) "$number · Controllo nitidezza…" else "Scatta foto ${burst.count + 1}/$FRAME_COUNT")
    }
}

@Composable
private fun VideoGuide(guide: SweepGuide) {
    val degrees = abs(guide.delta).roundToInt()
    val instruction = when (guide.cue()) {
        SweepCue.LEVEL -> "Raddrizza il telefono e mantienilo in verticale."
        SweepCue.DOWN -> "Riporta il telefono all’inclinazione iniziale. Punta più in basso."
        SweepCue.UP -> "Riporta il telefono all’inclinazione iniziale. Punta più in alto."
        SweepCue.LEFT -> "Torna a sinistra di $degrees° e fermati."
        SweepCue.RIGHT -> if (guide.holding) "Ruota a destra di $degrees° e fermati."
            else "Ruota lentamente a destra di $degrees°."
        SweepCue.SLOW -> "Rallenta e fermati sul bersaglio."
        SweepCue.DARK -> "Immagine troppo scura. Controlla la lente o accendi una luce."
        SweepCue.BRIGHT -> "Immagine troppo chiara. Evita la luce diretta."
        SweepCue.HOLD -> "Tieni fermo il telefono per lo scatto."
        SweepCue.WALL -> "Pochi dettagli. Resta fermo per un secondo."
        SweepCue.CONTINUE -> "Continua lentamente a destra."
    }
    val angle = videoAngle(guide.target).toString().removeSuffix(".0").replace('.', ',')
    val mode = if (guide.holding) "Con pause" else "Video"
    Text("$mode · ${guide.target}/$VIDEO_FRAME_COUNT · Obiettivo $angle°",
        fontWeight = FontWeight.Bold)
    LinearProgressIndicator(progress = { guide.target.toFloat() / VIDEO_FRAME_COUNT }, modifier = Modifier.fillMaxWidth())
    Text(instruction, color = MaterialTheme.colorScheme.primary)
    guide.pauseProgress?.let { fraction ->
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.tertiary)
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
    Text("Inserisci le dimensioni in metri oppure misurale con il telefono.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(
        value = name, onValueChange = { name = it }, label = { Text("Nome della stanza") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
        isError = name.length > 100 || name.trim().startsWith("TEST ·")
    )
    if (name.length > 100) Text("Usa al massimo 100 caratteri.", color = MaterialTheme.colorScheme.error)
    if (name.trim().startsWith("TEST ·")) {
        Text("Scegli un nome senza il prefisso TEST ·", color = MaterialTheme.colorScheme.error)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Dimension("Larghezza", width, Modifier.weight(1f)) { width = it }
        Dimension("Profondità", depth, Modifier.weight(1f)) { depth = it }
    }
    if ((width.isNotEmpty() && w == null) || (depth.isNotEmpty() && d == null)) {
        Text("Inserisci misure maggiori di zero e fino a 100 m.", color = MaterialTheme.colorScheme.error)
    }
    MeasureButton { measuredWidth, measuredDepth ->
        focus.clearFocus()
        width = measuredWidth
        depth = measuredDepth
        calibrate = false
    }
    HorizontalDivider()
    Text("Prima di scattare", style = MaterialTheme.typography.titleMedium)
    if (!calibrate) {
        Text("Posizionati al centro della stanza. Tieni il telefono vicino al corpo, in verticale, con l’obiettivo a circa 1,45 m da terra.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text("Punta dritto verso la parete frontale (la lavagna in aula). " +
        "Ruota lentamente a destra sul posto. Il video guidato sceglie 16 fotogrammi. Puoi anche scattare 8 foto a mano.",
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton({ calibrate = !calibrate }) {
        Text(if (calibrate) "Usa impostazioni standard" else "Regola posizione e altezza")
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    ) { Text("Apri fotocamera") }
    if (canUseTestImages) {
        HorizontalDivider()
        TextButton({
            val title = name.trim().ifEmpty { "Stanza" }
            start("TEST · $title", w ?: 4.0, d ?: 3.0, true, null)
        }, Modifier.fillMaxWidth(), enabled = name.length <= 93 && (width.isEmpty() || w != null) && (depth.isEmpty() || d != null)) {
            Text("Genera 8 immagini di test")
        }
        Text("Misure predefinite 4 × 3 m.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val colors = MaterialTheme.colorScheme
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
                    index < burst.count -> colors.primary
                    index == burst.count -> colors.onSurface
                    else -> colors.outline
                }
                drawCircle(color, 5.dp.toPx(), point(targetAngle(index).toDouble()))
            }
            if (pose != null) {
                drawLine(colors.primary, center, point(angle), 3.dp.toPx())
                drawCircle(colors.primary, 4.dp.toPx(), center)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Obiettivo $target°", style = MaterialTheme.typography.titleLarge)
            Text(instruction, color = colors.primary)
            if (pose != null) {
                Text("Direzione ${angle.roundToInt() % 360}° · Inclinazione ${pose.pitch.roundToInt()}° · Rollio ${pose.roll.roundToInt()}°",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
