package it.roomlego

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun RoomLegoScreen(ui: Ui, model: RoomModel, shooting: Boolean, camera: @Composable () -> Unit) {
    ObserveBuilding(ui, model)
    val blocked = ui.busy || shooting
    var sendingId by rememberSaveable { mutableStateOf<String?>(null) }
    val sending = if (ui.page == Page.BUILDING && ui.busy) {
        ui.drafts.firstOrNull { it.requestId == sendingId }
    } else null
    LaunchedEffect(ui.busy) {
        if (!ui.busy) sendingId = null
    }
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
            Column(Modifier.safeDrawingPadding().imePadding()) {
                key(ui.page, ui.selected, ui.room?.confirmed) {
                    when (ui.page) {
                        Page.EDIT -> Editor(ui, model, back)
                        Page.LAYOUT -> Builder(ui, model)
                        Page.CAPTURE -> Box(Modifier.fillMaxSize()) { camera() }
                        Page.BUILDING -> BuildingScreen(ui, model, back, sending != null) { draft ->
                            sendingId = draft.requestId
                            model.upload(draft)
                        }
                        else -> {
                            if (blocked) LinearProgressIndicator(Modifier.fillMaxWidth())
                            val scroll = rememberScrollState()
                            LaunchedEffect(ui.message) {
                                if (ui.message != null) scroll.scrollTo(0)
                            }
                            Column(
                                Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(20.dp, 0.dp, 20.dp, 24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ScreenHeader(ui, blocked, back, model)
                                ui.message?.let { Feedback(it, ui.failed || ui.conflict) }
                                ui.listenerError?.let { Feedback(it, error = true) }
                                if (ui.conflict) {
                                    OutlinedButton(model::refresh, enabled = !blocked) { Text("Ricarica dal Cloud") }
                                }
                                when (ui.page) {
                                    Page.HOME -> Home(ui, model)
                                    Page.SETTINGS -> Settings(ui, model, darkMode, setDarkMode)
                                    Page.NEW -> formState.SaveableStateProvider("newRoom") {
                                        RoomForm(ui.canUseTestImages, model::start)
                                    }
                                    Page.BUILDING, Page.CAPTURE -> Unit
                                    Page.EDIT, Page.LAYOUT -> Unit
                                    Page.LAB -> Lab(ui, model)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenHeader(ui: Ui, blocked: Boolean, back: () -> Unit, model: RoomModel) {
    val home = ui.page == Page.HOME
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
        if (home) {
            Icon(painterResource(R.drawable.roomlego_mark), null, Modifier.size(32.dp))
            Text("RoomLego", Modifier.weight(1f).padding(start = 9.dp), style = MaterialTheme.typography.titleLarge)
            if (ui.uid.isNotEmpty()) EditorIcon(Icons.Default.Refresh, "Aggiorna edifici", !blocked, model::refresh)
            IconButton({ model.go(Page.SETTINGS) }, enabled = !blocked,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )) { Icon(Icons.Default.Person, "Impostazioni") }
        } else {
            EditorIcon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro", !blocked, back)
        }
    }
    val pageTitle = when (ui.page) {
        Page.HOME -> if (ui.uid.isEmpty()) "Bentornato" else "Edifici"
        Page.SETTINGS -> "Impostazioni"
        Page.LAB -> "Prestazioni"
        else -> null
    }
    if (pageTitle != null) Text(pageTitle, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
}

@Composable
internal fun HomeDialog(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                content()
            }
        }
    }
}

@Composable
private fun Feedback(message: String, error: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = if (error) colors.errorContainer else colors.primaryContainer,
        contentColor = if (error) colors.onErrorContainer else colors.onPrimaryContainer
    ) {
        Text(message, Modifier.padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Title(value: String) {
    Text(value, style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun Home(ui: Ui, model: RoomModel) {
    if (ui.uid.isEmpty()) {
        if (model.firebaseReady) {
            FirebaseLogin(ui.busy, model)
        } else if (demoUsers.isEmpty()) {
            Text("Accedi dopo aver configurato Firebase.")
        }
        if (demoUsers.isNotEmpty()) {
            var showDemo by rememberSaveable { mutableStateOf(false) }
            val open = { showDemo = true }
            if (model.firebaseReady) {
                TextButton(open, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Apri demo locale") }
            } else {
                Button(open, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Apri demo locale") }
            }
            if (showDemo) HomeDialog("Demo locale", { showDemo = false }) {
                for (uid in demoUsers) {
                    OutlinedButton({
                        showDemo = false
                        model.loginDemo(uid)
                    }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                        Text(uid.replaceFirstChar { it.uppercase() })
                    }
                }
                TextButton({ showDemo = false }) { Text("Annulla") }
            }
        }
        return
    }
    if (ui.demo) Text("Demo locale", color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (ui.buildings.isEmpty()) {
        Text(if (ui.busy) "Caricamento…" else "Nessun edificio condiviso. Tocca Aggiorna per riprovare.")
    }
    for (building in ui.buildings) key(ui.scope, building.buildingId) {
        BuildingCard(building, ui, model)
    }
}

@Composable
internal fun BuildingIcon() {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(52.dp).background(colors.primaryContainer, MaterialTheme.shapes.small).padding(12.dp)) {
        val unit = size.width / 7f
        val ink = colors.onPrimaryContainer
        val stroke = Stroke(1.7.dp.toPx())
        drawRect(ink, Offset(unit, 0f), Size(5 * unit, size.height), style = stroke)
        for (row in 1..2) for (column in 2..4 step 2) {
            drawRect(ink, Offset(column * unit, row * 2 * unit - unit), Size(unit, unit))
        }
        drawRect(ink, Offset(3 * unit, 5 * unit), Size(unit, 2 * unit))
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
    val emailFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val passwordGroup = remember { BringIntoViewRequester() }
    val focus = LocalFocusManager.current
    var reset by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    val canLogin = !busy && email.isNotBlank() && password.isNotBlank()

    fun next() {
        passwordFocus.requestFocus()
    }

    fun login() {
        tried = true
        if (!canLogin) {
            if (email.isBlank()) emailFocus.requestFocus() else passwordFocus.requestFocus()
            return
        }
        focus.clearFocus()
        model.login(email, password)
    }

    val fill = MaterialTheme.colorScheme.surfaceContainer
    val fields = TextFieldDefaults.colors(focusedContainerColor = fill, unfocusedContainerColor = fill,
        unfocusedIndicatorColor = Color.Transparent, errorContainerColor = fill)
    Text("Accedi per ritrovare i tuoi edifici.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("Email", style = MaterialTheme.typography.labelLarge)
    TextField(
        value = email,
        onValueChange = { email = it },
        modifier = Modifier.fillMaxWidth().focusRequester(emailFocus).onEnter(action = ::next),
        placeholder = { Text("Email") }, shape = MaterialTheme.shapes.small, colors = fields,
        isError = tried && email.isBlank(),
        supportingText = if (tried && email.isBlank()) { { Text("Inserisci l’email.") } } else null,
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
        Text("Password", style = MaterialTheme.typography.labelLarge)
        TextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth()
                .focusRequester(passwordFocus)
                .onFocusChanged { passwordFocused = it.isFocused }
                .onEnter(enabled = passwordFocused, action = ::login),
            placeholder = { Text("Password") }, shape = MaterialTheme.shapes.small, colors = fields,
            trailingIcon = {
                IconButton({ showPassword = !showPassword }) {
                    Icon(EyeIcon, if (showPassword) "Nascondi password" else "Mostra password")
                }
            },
            isError = tried && password.isBlank(),
            supportingText = if (tried && password.isBlank()) { { Text("Inserisci la password.") } } else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { login() }),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        )
        CasaButton("Accedi", ::login, Modifier.fillMaxWidth(), enabled = !busy)
    }
    TextButton({
        focus.clearFocus()
        reset = true
    }, Modifier.fillMaxWidth(), enabled = !busy) {
        Text("Imposta o recupera password")
    }
    if (reset) PasswordReset(email, { reset = false }) {
        email = it
        reset = false
        model.resetPassword(it)
    }
}

@Composable
private fun Settings(ui: Ui, model: RoomModel, darkMode: Boolean, setDarkMode: (Boolean) -> Unit) {
    var edge by remember { mutableStateOf(ui.servers.edge) }
    var cloud by remember { mutableStateOf(ui.servers.cloud) }
    var vision by remember { mutableStateOf(ui.servers.vision) }
    var servers by rememberSaveable { mutableStateOf(false) }
    if (ui.demo) Text("Demo locale")
    Surface(shape = MaterialTheme.shapes.medium) {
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
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().clickable { servers = !servers }.padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(Icons.Default.Settings, null, Modifier.size(44.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape).padding(11.dp))
        Column(Modifier.weight(1f)) {
            Text("Connessioni", style = MaterialTheme.typography.titleMedium)
            Text("Edge e Cloud", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (servers) "Chiudi" else "Configura", style = MaterialTheme.typography.labelLarge)
    }
    if (servers) {
        var configure by rememberSaveable { mutableStateOf(false) }
        val colors = MaterialTheme.colorScheme
        if (!configure) {
            for ((name, url) in listOf("Edge" to ui.servers.edge, "Cloud" to ui.servers.cloud, "Vision" to ui.servers.vision)) {
                val status = ui.checkedServers[name]
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(when {
                        url.isBlank() -> "Da configurare"
                        ui.busy -> "Verifica…"
                        status == null -> "Da verificare"
                        status -> "Online"
                        else -> "Irraggiungibile"
                    }, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (ui.busy) colors.onSurfaceVariant else when (status) {
                            true -> colors.tertiary
                            false -> colors.error
                            null -> colors.onSurfaceVariant
                        })
                }
            }
            TextButton({ configure = true }, enabled = !ui.busy) { Text("Configura server") }
            CasaButton("Verifica connessione", model::checkServers, Modifier.fillMaxWidth(), !ui.busy)
        } else {
            Text(if (ui.demo) "Usa indirizzi HTTP o HTTPS." else "Usa indirizzi HTTPS. Le foto vanno al server Edge.")
            OutlinedTextField(edge, { edge = it }, label = { Text("Edge") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(cloud, { cloud = it }, label = { Text("Cloud") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(vision, { vision = it }, label = { Text("Cloud Vision") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            val changed = edge != ui.servers.edge || cloud != ui.servers.cloud || vision != ui.servers.vision
            CasaButton("Salva indirizzi", { model.configure(edge, cloud, vision) }, Modifier.fillMaxWidth(),
                enabled = !ui.busy && changed)
            TextButton({
                edge = ui.servers.edge
                cloud = ui.servers.cloud
                vision = ui.servers.vision
                configure = false
            }, enabled = !ui.busy) { Text("Annulla") }
        }
    }
    if (ui.uid.isNotBlank()) {
        HorizontalDivider()
        var account by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().clickable { account = !account }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Default.Person, null, Modifier.size(44.dp)
                .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape).padding(11.dp))
            Text("Account", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(if (account) "Nascondi ID" else "Mostra ID", style = MaterialTheme.typography.labelLarge)
        }
        if (account) Text(ui.uid, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(model::logout, enabled = !ui.busy) { Text("Cambia account") }
    }
}

private enum class BuildingPanel { TRASH, ARCHIVE, NOTIFICATIONS }

@Composable
private fun BuildingScreen(ui: Ui, model: RoomModel, back: () -> Unit, sending: Boolean, upload: (Draft) -> Unit) {
    val published = ui.publishedId?.let { id ->
        ui.detail?.rooms?.find { it.requestId == id && it.confirmed }
    }
    if (published != null) {
        Publication(published, ui.detail!!.name, { model.go(Page.BUILDING) })
        return
    }
    val reviewing = ui.drafts.firstOrNull { it.requestId == ui.reviewDraftId && it.complete }
    if (reviewing != null) {
        key(reviewing.requestId) { DraftReview(ui, model, reviewing, sending) { upload(reviewing) } }
        return
    }
    val detail = ui.detail!!
    val colors = MaterialTheme.colorScheme
    val trashCount = detail.trash.orEmpty().count { it.authorUid == ui.uid }
    var panel by rememberSaveable { mutableStateOf<BuildingPanel?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(detail.buildingId) { mutableStateOf("") }
    val clearSearch = {
        query = ""
        searching = false
    }
    androidx.activity.compose.BackHandler(searching && !ui.busy, onBack = clearSearch)
    val close = { panel = null }

    when (panel) {
        BuildingPanel.TRASH -> HomeDialog("Cestino", close) {
            RoomTrash(ui, model) {
                close()
                clearSearch()
            }
            TextButton(close) { Text("Chiudi") }
        }
        BuildingPanel.ARCHIVE -> HomeDialog("Scansioni salvate", close) {
            CaptureList(ui, model, close)
            TextButton(close) { Text("Chiudi") }
        }
        BuildingPanel.NOTIFICATIONS -> HomeDialog("Notifiche", close) {
            NotificationSettings(ui, model)
            TextButton(close) { Text("Chiudi") }
        }
        null -> Unit
    }

    val draft = detail.currentLayoutDraft(ui.layoutDraft)
    val plan = draft ?: detail.layout
    val rooms = remember(detail, draft) { detail.previewRooms(draft) }
    val layout = if (ui.layoutDraft != null) "Riprendi bozza 2D" else "Planimetria 2D"
    val canSearch = detail.rooms.size > 4
    val term = if (canSearch && searching) query else ""
    val groups = remember(detail, plan, term) { detail.roomGroups(plan, term) }
    val newRoom = { model.go(Page.NEW) }
    val openLayout = { model.go(Page.LAYOUT) }
    val hasDrafts = ui.drafts.isNotEmpty()
    val pending = hasDrafts && !searching
    CasaSheet(
        middle = when {
            pending -> 468.dp
            detail.rooms.isEmpty() -> 252.dp
            else -> 312.dp
        },
        collapsed = 182.dp,
        background = {
            BuildingBoard(rooms, !ui.busy, if (searching) clearSearch else back, newRoom, model::edit)
        },
        header = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(detail.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                    if (rooms.isNotEmpty()) {
                        val label = when {
                            !rooms.first().plan.confirmed -> "Proposta · ${areaLabel(rooms.first().plan.geometry.areaM2)}"
                            draft != null -> "Bozza · ${rooms.summaryLabel()}"
                            else -> rooms.summaryLabel()
                        }
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
                EditorMenu("Azioni edificio", !ui.busy, sheet = true) { dismiss ->
                    EditorMenuItem(layout, dismiss) { openLayout() }
                    if (canSearch) EditorMenuItem("Cerca stanza", dismiss) { searching = true }
                    EditorMenuItem("Aggiorna", dismiss) { model.refresh() }
                    if (trashCount > 0) EditorMenuItem("Cestino ($trashCount)", dismiss) { panel = BuildingPanel.TRASH }
                    if (ui.captures.isNotEmpty()) {
                        EditorMenuItem("Scansioni salvate (${ui.captures.size})", dismiss) { panel = BuildingPanel.ARCHIVE }
                    }
                    if (!ui.demo && model.firebaseReady) {
                        EditorMenuItem("Notifiche", dismiss) { panel = BuildingPanel.NOTIFICATIONS }
                    }
                    EditorMenuItem("Prestazioni", dismiss) { model.go(Page.LAB) }
                }
            }
        },
        actions = {
            CasaButton("Aggiungi stanza", newRoom, Modifier.weight(1f), !ui.busy, Icons.Default.Add)
            if (rooms.isNotEmpty() || ui.layoutDraft != null) LinkButton(layout, !ui.busy, openLayout)
        }
    ) {
        if (ui.busy && !hasDrafts) LinearProgressIndicator(Modifier.fillMaxWidth())
        ui.message?.let { Feedback(it, ui.failed || ui.conflict) }
        if (ui.conflict) TextButton(model::refresh, enabled = !ui.busy) { Text("Ricarica dal Cloud") }
        ui.listenerError?.let { Feedback(it, error = true) }
        ui.remoteUpdate?.let {
            Feedback(it)
            TextButton(model::refresh, enabled = !ui.busy) { Text("Aggiorna") }
        }
        if (pending) Drafts(ui, model)
        if (detail.rooms.isEmpty()) {
            if (!hasDrafts && !ui.busy) Text("Scansiona la prima stanza. Qui vedrai la pianta crescere a ogni collegamento.",
                color = colors.onSurfaceVariant)
        } else {
            if (canSearch && searching) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(query, { query = it }, Modifier.weight(1f),
                        singleLine = true, label = { Text("Cerca una stanza") })
                    TextButton(clearSearch) { Text("Chiudi") }
                }
            }
            if (groups.isEmpty()) {
                Text("Nessuna stanza trovata. Prova un altro nome.")
            }
            for (group in groups) key(group.rooms.first().requestId) {
                RoomSection(group, draft != null) { room, rail ->
                    val status = when {
                        room.syncStatus == "PENDING_SYNC" -> "Da sincronizzare"
                        !room.confirmed -> "Proposta"
                        draft.containsRoom(room) && group.total == 1 -> "In bozza 2D"
                        room.authorUid != ui.uid -> "Condivisa"
                        else -> null
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable(enabled = !ui.busy) { model.edit(room) }
                            .then(rail).heightIn(min = 64.dp).padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RoomThumbnail(room)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(room.roomName, style = MaterialTheme.typography.titleMedium)
                                Text(listOfNotNull(areaLabel(room.geometry.areaM2), status).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            }
                        }
                        if (room.authorUid == ui.uid) RoomActions(room, ui, model, clearSearch)
                        else Text("›", Modifier.padding(end = 14.dp), style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomSection(group: RoomGroup, draft: Boolean, row: @Composable (Floorplan, Modifier) -> Unit) {
    if (group.total == 1) {
        row(group.rooms.single(), Modifier)
        return
    }
    val colors = MaterialTheme.colorScheme
    val connection = if (draft) "Collegata nella bozza 2D" else "Collegata nella planimetria"
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column {
            for ((index, room) in group.rooms.withIndex()) key(room.requestId) {
                val rail = Modifier.semantics { stateDescription = connection }.drawBehind {
                    val x = if (layoutDirection == LayoutDirection.Ltr) 6.dp.toPx() else size.width - 6.dp.toPx()
                    val top = if (index == 0) center.y else 0f
                    val bottom = if (index == group.rooms.lastIndex) center.y else size.height
                    drawLine(colors.secondary, Offset(x, top), Offset(x, bottom), 2.dp.toPx())
                    drawCircle(colors.surface, 6.dp.toPx(), Offset(x, center.y))
                    drawCircle(colors.secondary, 5.dp.toPx(), Offset(x, center.y), style = Stroke(2.dp.toPx()))
                }.padding(start = 21.dp)
                row(room, rail)
            }
        }
    }
}

@Composable
private fun Drafts(ui: Ui, model: RoomModel) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val draft = ui.drafts.find { it.requestId == selected } ?: ui.drafts.first()
    key(draft.requestId) { DraftCard(draft, ui, model) }
    if (ui.drafts.size > 1) {
        TextButton({ choosing = true }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
            Text("Altre bozze (${ui.drafts.size - 1})")
        }
        if (choosing) HomeDialog("Bozze sul telefono", { choosing = false }) {
            for (item in ui.drafts) {
                val suffix = if (ui.drafts.count { it.name == item.name } > 1) " · ${item.requestId.take(8)}" else ""
                OutlinedButton({
                    selected = item.requestId
                    choosing = false
                }, Modifier.fillMaxWidth()) {
                    Text("${item.name}$suffix · ${item.count} foto")
                }
            }
            TextButton({ choosing = false }) { Text("Chiudi") }
        }
    }
}

@Composable
private fun DraftCard(draft: Draft, ui: Ui, model: RoomModel) {
    val colors = MaterialTheme.colorScheme
    var discard by rememberSaveable { mutableStateOf(false) }
    var save by rememberSaveable { mutableStateOf(false) }
    val received = ui.detail!!.rooms.any { it.requestId == draft.requestId && it.authorUid == ui.uid }
    val saved = ui.captures.any { it.id == draft.requestId }
    val suffix = if (ui.drafts.count { it.name == draft.name } > 1) " · ${draft.requestId.take(8)}" else ""
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = colors.surfaceContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(draft.name + suffix, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                EditorMenu("Azioni bozza di ${draft.name}", !ui.busy) { dismiss ->
                    if (draft.complete && !received && !saved) {
                        EditorMenuItem("Salva copia privata", dismiss) { save = true }
                    }
                    EditorMenuItem("Elimina bozza", dismiss, destructive = true) { discard = true }
                }
            }
            val status = when {
                received -> "Proposta ricevuta. Puoi eliminare la bozza."
                draft.complete -> "Bozza pronta"
                draft.resumable -> "Bozza · ${draft.count} di $FRAME_COUNT foto"
                else -> "Bozza incompleta · ${draft.count} foto"
            }
            Text(status, style = MaterialTheme.typography.bodyMedium)
            if (draft.synthetic) Text("Immagini di test", color = colors.onSurfaceVariant)
            draft.closureDegrees?.let {
                Text(closureSummary(it, draft.partialClosure), color = if (it > 5) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
            }
            when {
                received -> Unit
                draft.complete -> {
                    Text(if (saved) "Copia privata salvata." else "Dopo l’invio le foto saranno eliminate. Puoi salvare una copia dal menu.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    CasaButton("Controlla e invia ${draft.count} foto", { model.reviewDraft(draft) }, Modifier.fillMaxWidth(), !ui.busy)
                }
                draft.resumable -> CasaButton("Riprendi scansione", { model.resume(draft) },
                    Modifier.fillMaxWidth(), !ui.busy)
            }
        }
    }
    if (discard) HomeDialog("Eliminare la bozza?", { discard = false }) {
        Text("Le foto di ${draft.name} saranno eliminate dal telefono.")
        TextButton({
            discard = false
            model.discard(draft)
        }, enabled = !ui.busy) { Text("Elimina", color = colors.error) }
        TextButton({ discard = false }) { Text("Annulla") }
    }
    if (save) HomeDialog("Salvare una copia?", { save = false }) {
        Text("Le foto e i dati di ${draft.name} resteranno sul telefono anche dopo l’invio, l’eliminazione della bozza o la disconnessione.")
        Text("Per ritrovare la copia usa lo stesso account, servizio ed edificio.")
        Button({
            save = false
            model.saveCapture(draft)
        }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Salva copia") }
        TextButton({ save = false }) { Text("Annulla") }
    }
}

@Composable
private fun CaptureList(ui: Ui, model: RoomModel, close: () -> Unit) {
    Text("Crea una bozza per ripetere una prova.", style = MaterialTheme.typography.bodyMedium)
    if (BuildConfig.DEBUG) Text("Per esportare le copie usa ADB.", style = MaterialTheme.typography.bodyMedium)
    for (capture in ui.captures) key(capture.id) {
        var delete by rememberSaveable { mutableStateOf(false) }
        val name = capture.name ?: "Copia illeggibile"
        val replay = capture.name != null && (!capture.synthetic || ui.canUseTestImages)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(if (capture.synthetic) "Immagini di test" else "Copia privata · ${capture.id.take(8)}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            EditorMenu("Azioni copia di $name", !ui.busy) { dismiss ->
                if (replay) EditorMenuItem("Crea bozza", dismiss) {
                    close()
                    model.replayCapture(capture)
                }
                EditorMenuItem("Elimina copia", dismiss, destructive = true) { delete = true }
            }
        }
        if (delete) HomeDialog("Eliminare la copia?", { delete = false }) {
            Text("Le foto archiviate di $name saranno eliminate dal telefono.")
            TextButton({
                delete = false
                close()
                model.deleteCapture(capture)
            }, enabled = !ui.busy) { Text("Elimina", color = MaterialTheme.colorScheme.error) }
            TextButton({ delete = false }) { Text("Annulla") }
        }
    }
}

@Composable
internal fun CaptureScreen(
    burst: Burst, livePreview: @Composable (Modifier) -> Unit, pose: Pose?, field: CaptureField?, sensorReady: Boolean,
    ready: Boolean, busy: Boolean, error: String?, retry: () -> Unit, shoot: () -> Unit,
    reference: Bitmap?, review: Review?, align: () -> Unit, repeat: () -> Unit, accept: (Review) -> Unit,
    measureClosure: () -> Unit, skipClosure: () -> Unit,
    videoMode: Boolean, guide: SweepGuide?, switchMode: () -> Unit,
    startVideo: (Boolean) -> Unit, stopVideo: () -> Unit
) {
    val count = burst.count
    val closing = count == FRAME_COUNT || count == VIDEO_FRAME_COUNT
    val metadata = burst.metadata
    val room = metadata.declaredDimensionsM
    val calibration = metadata.calibration
    val offCenter = calibration != null && (calibration.xM != room.width / 2 || calibration.yM != room.depth / 2)
    val classroom = calibration?.classroom == true
    val openings = videoMode && !classroom
    var archive by rememberSaveable(burst.id) { mutableStateOf(false) }
    var lensHeight by rememberSaveable(burst.id) { mutableDoubleStateOf(1.45) }
    var editHeight by remember(burst) { mutableStateOf(false) }
    val height = calibration?.cameraHeightM ?: lensHeight
    val dispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var cancel by remember(guide != null) { mutableStateOf(false) }
    val exit: () -> Unit = {
        when {
            guide != null -> cancel = true
            review != null -> repeat()
            else -> dispatcher?.onBackPressed()
        }
    }
    androidx.activity.compose.BackHandler(guide != null || review != null && !busy, exit)

    val tag = when {
        closing -> "$count foto salvate"
        guide != null -> "${guide.target} / $VIDEO_FRAME_COUNT"
        videoMode -> "Video guidato"
        else -> "Foto ${count + 1} / $FRAME_COUNT"
    }
    val title = when {
        review != null -> "Foto poco nitida"
        closing -> "Controlla il giro"
        reference != null -> "Ritrova la prima parete"
        !sensorReady -> "Sensore indisponibile"
        !ready -> if (error == null) "Apertura fotocamera…" else "Fotocamera indisponibile"
        guide != null -> guide.instruction()
        videoMode -> if (offCenter) "Inizia dal punto scelto" else "Inizia dal centro"
        else -> manualHeading(burst, pose, classroom)
    }
    val instruction = when {
        review != null -> "Controlla i dettagli della foto ${count + 1} di $FRAME_COUNT."
        closing && reference == null -> "Prima inquadratura non disponibile."
        closing -> "Completa il giro a destra e ritrova la prima inquadratura."
        reference != null -> "Torna al punto di partenza e inquadra la stessa parete."
        !sensorReady || !ready -> null
        guide != null -> guide.advice()
        videoMode -> if (classroom) "Inquadra la lavagna. Il primo scatto è automatico."
            else "Inquadra la parete intera. Il primo scatto è automatico."
        else -> "Per ogni scatto, ruota a destra di 45°."
    }
    val hint = when {
        review != null || !ready || !sensorReady -> null
        pose == null -> "Tieni il telefono in verticale."
        guide != null || reference != null || closing -> null
        openings && abs(pose.roll) > 5 -> "Raddrizza il telefono."
        openings -> openingHint(pose.pitch)
        else -> framingHint(pose, field, floorTarget(room), height)
    }
    val canShoot = ready && sensorReady && pose != null && !busy
    val canSwitch = !busy && count == 0 && guide == null && review == null
    val canUseCamera = ready && sensorReady && review == null && !closing && reference == null
    val retryCamera = !ready && error != null && review == null
    CasaSheet(
        middle = if (guide != null || reference != null || review != null) 262.dp else 250.dp,
        collapsed = 168.dp,
        background = {
            // Keep the PreviewView in one slot throughout binding, recording and cancellation.
            Row(Modifier.fillMaxSize().background(Color.Black)) {
                if (reference != null && ready && sensorReady) {
                    Image(reference.asImageBitmap(), "Prima inquadratura", Modifier.weight(1f).fillMaxHeight(),
                        contentScale = ContentScale.Fit)
                }
                livePreview(Modifier.weight(1f).fillMaxHeight())
            }
            if (review != null) {
                Image(review.image.asImageBitmap(), "Scatto da controllare", Modifier.fillMaxSize().background(Color.Black),
                    contentScale = ContentScale.Fit)
            }
            ScanShade()
            if (canUseCamera) {
                ScanReticle()
                if (guide != null) {
                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        val diameter = minOf(118.dp, maxHeight * .3f, maxWidth * .4f)
                        if (diameter >= 46.dp) {
                            VideoGuide(guide, Modifier.padding(bottom = 20.dp).size(diameter))
                        }
                    }
                }
            } else if (reference != null && ready && sensorReady) {
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 16.dp)) {
                    for (label in listOf("Prima foto", "In diretta")) {
                        Text(label, Modifier.weight(1f), color = Color.White,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            ScanToolbar(tag, exit, enabled = !busy || guide != null, recording = guide != null) {
                ScanMenu("Opzioni di scansione", enabled = !busy || guide != null) { dismiss ->
                    Text(burst.name, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium)
                    if (canSwitch) {
                        EditorMenuItem(if (videoMode) "Passa alle 8 foto manuali" else "Passa al video guidato",
                            dismiss, action = switchMode)
                    }
                    val lens = "Altezza della lente · ${lensMetres(height)}"
                    if (calibration == null && canUseCamera && guide == null) {
                        EditorMenuItem(lens, dismiss) { editHeight = true }
                    } else Text(lens, Modifier.padding(12.dp))
                    if (openings && pose != null) {
                        field?.floorDistance(pose, height)?.let {
                            Text("Pavimento visibile da circa ${lensMetres(it)}.", Modifier.padding(12.dp))
                        }
                    }
                    if (guide != null) {
                        EditorMenuItem("Annulla ripresa", dismiss, destructive = true) { cancel = true }
                    } else if (videoMode && canSwitch) {
                        DropdownMenuItem(
                            text = { Text("Conserva foto e dati dei sensori sul telefono anche dopo l’invio") },
                            leadingIcon = { Checkbox(archive, null) },
                            onClick = { archive = !archive },
                            modifier = Modifier.semantics {
                                role = Role.Checkbox
                                toggleableState = androidx.compose.ui.state.ToggleableState(archive)
                            }
                        )
                    }
                }
            }
        },
        header = {
            CaptureHeading(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        },
        actions = {
            val button = Modifier.weight(1f)
            when {
                review != null -> CasaButton("Ripeti lo scatto", repeat, button, !busy, Icons.Default.Refresh)
                retryCamera -> CasaButton("Riprova", retry, button, !busy, Icons.Default.Refresh)
                closing && (reference == null || !ready || !sensorReady) ->
                    CasaButton("Salta il controllo", skipClosure, button, !busy)
                reference != null -> CasaButton(if (closing) "Misura lo scarto" else "Allinea e continua",
                    if (closing) measureClosure else align, button, canShoot)
                guide != null -> CasaButton("Annulla ripresa", { cancel = true }, button)
                !sensorReady -> CasaButton("Indietro", exit, button, !busy, Icons.AutoMirrored.Filled.ArrowBack)
                else -> {
                    val label = when {
                        busy && videoMode -> "Salvataggio…"
                        busy -> "Controllo nitidezza…"
                        videoMode -> "Avvia video"
                        else -> "Scatta"
                    }
                    CasaButton(label, { if (videoMode) startVideo(archive) else shoot() }, button,
                        canShoot && !closing, if (videoMode) scanVideoIcon else scanCameraIcon)
                }
            }
        }
    ) {
        val colors = MaterialTheme.colorScheme
        val body = MaterialTheme.typography.bodyLarge
        if (error != null) {
            Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = colors.error)
        }
        if (!sensorReady && review == null) {
            Text("Sensore di rotazione indisponibile. Torna indietro e riprova.", color = colors.error)
        }
        if (instruction != null) Text(instruction, style = body, color = colors.onSurfaceVariant)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        if (guide != null || (!videoMode && !closing && reference == null && ready)) {
            Column {
                CaptureProgress(guide?.target ?: count + 1, if (guide != null) VIDEO_FRAME_COUNT else FRAME_COUNT)
                CaptureTilt(pose, if (guide != null) "Scatto automatico" else "${count + 1} di $FRAME_COUNT scatti")
            }
        }
        if (review != null) {
            TextButton({ accept(review) }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Usa comunque") }
        } else if (closing && reference != null && (ready && sensorReady || retryCamera)) {
            TextButton(skipClosure, Modifier.fillMaxWidth(), enabled = !busy) { Text("Salta il controllo") }
        } else if (canSwitch && videoMode && ready && sensorReady) {
            TextButton(switchMode, contentPadding = PaddingValues(0.dp)) {
                Text("Usa 8 foto manuali", color = colors.onSurface,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
            }
        }
    }

    if (editHeight && guide == null) {
        LensHeightDialog(height, false, { editHeight = false }) {
            lensHeight = it ?: 1.45
            editHeight = false
        }
    }
    if (cancel && guide != null) {
        AlertDialog(
            onDismissRequest = { cancel = false },
            title = { Text("Annullare la ripresa?") },
            text = { Text("Perderai le foto di questo giro.") },
            confirmButton = {
                TextButton({ cancel = false; stopVideo() }) {
                    Text("Annulla ripresa", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ cancel = false }) { Text("Continua") } }
        )
    }
}

@Composable
private fun RoomForm(canUseTestImages: Boolean, start: (String, Double, Double, Boolean, Calibration?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var width by rememberSaveable { mutableStateOf("") }
    var depth by rememberSaveable { mutableStateOf("") }
    var calibrate by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val w = meters(width)
    val d = meters(depth)
    val room = if (w != null && d != null) Dimensions(w, d) else null
    val nameError = when {
        name.length > 100 -> "Usa al massimo 100 caratteri."
        name.trim().startsWith("TEST ·") -> "Scegli un nome senza il prefisso TEST ·"
        submitted && name.isBlank() -> "Inserisci il nome della stanza."
        else -> null
    }
    val invalidSize = (width.isNotBlank() && w == null) || (depth.isNotBlank() && d == null)
    val colors = MaterialTheme.colorScheme
    val action = Modifier.fillMaxWidth()
    val nameFocus = remember { FocusRequester() }
    val widthFocus = remember { FocusRequester() }
    val depthFocus = remember { FocusRequester() }

    fun validate(): Boolean {
        submitted = true
        val invalid = when {
            nameError != null || name.isBlank() -> nameFocus
            w == null -> widthFocus
            d == null -> depthFocus
            else -> null
        }
        if (invalid != null) {
            invalid.requestFocus()
            return false
        }
        focus.clearFocus()
        return true
    }

    var classroom by rememberSaveable { mutableStateOf(false) }
    if (calibrate) {
        androidx.activity.compose.BackHandler { calibrate = false }
        CaptureHeading("Posizione e altezza")
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Nuova stanza", Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium)
            if (canUseTestImages) {
                EditorMenu("Opzioni della stanza") { dismiss ->
                    EditorMenuItem("Genera 8 immagini di test", dismiss,
                        enabled = name.length <= 93 && (width.isEmpty() || w != null) && (depth.isEmpty() || d != null)
                    ) {
                        focus.clearFocus()
                        val title = name.trim().ifEmpty { "Stanza" }
                        start("TEST · $title", w ?: 4.0, d ?: 3.0, true, null)
                    }
                    Text("Misure predefinite 4 × 3 m.", Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        RoomField("Nome", name, Modifier.fillMaxWidth().focusRequester(nameFocus), nameError != null,
            isDimension = false) { name = it }
        if (nameError != null) Text(nameError, color = colors.error)
        Text("Dimensioni", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge)
        MeasureButton { measuredWidth, measuredDepth ->
            focus.clearFocus()
            width = measuredWidth
            depth = measuredDepth
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 310.dp * LocalDensity.current.fontScale
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Dimension("Larghezza", width, Modifier.fillMaxWidth().focusRequester(widthFocus)) { width = it }
                    Dimension("Profondità", depth, Modifier.fillMaxWidth().focusRequester(depthFocus)) { depth = it }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Dimension("Larghezza", width, Modifier.weight(1f).focusRequester(widthFocus)) { width = it }
                    Dimension("Profondità", depth, Modifier.weight(1f).focusRequester(depthFocus)) { depth = it }
                }
            }
        }
        when {
            invalidSize -> Text("Inserisci misure maggiori di zero e fino a 100 m.", color = colors.error)
            submitted && room == null -> Text("Inserisci larghezza e profondità o misura con il telefono.", color = colors.error)
            room != null -> Text("Superficie stimata · ${number(room.width * room.depth).removeSuffix(",00")} m²",
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        HorizontalDivider(Modifier.padding(top = 4.dp))
    }
    val calibration = calibrationForm(room, calibrate, classroom, onClassroom = { classroom = it }) {
        if (validate()) calibrate = true
    }
    if (calibrate) {
        CasaButton("Applica", {
            focus.clearFocus()
            calibrate = false
        }, action, enabled = calibration != null)
    } else {
        CasaButton("Apri fotocamera", {
            if (validate() && room != null && calibration != null) {
                val standard = Calibration(1.45, room.width / 2, room.depth / 2)
                start(name.trim(), room.width, room.depth, false, calibration.takeUnless { it == standard })
            }
        }, action.padding(top = 12.dp), enabled = room == null || calibration != null, icon = scanCameraIcon)
    }
}

fun meters(value: String) = value.trim().replace(',', '.').toDoubleOrNull()
    ?.takeIf { it.isFinite() && it > 0 && it <= 100 }

@Composable
fun Dimension(label: String, value: String, modifier: Modifier, update: (String) -> Unit) {
    RoomField(label, value, modifier, value.isNotEmpty() && meters(value) == null, isDimension = true, update)
}

@Composable
private fun RoomField(
    label: String, value: String, modifier: Modifier, error: Boolean, isDimension: Boolean,
    update: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val background = colors.onSurface.copy(alpha = .06f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        TextField(
            value, update, Modifier.fillMaxWidth(), singleLine = true, isError = error,
            suffix = if (isDimension) { { Text("m") } } else null,
            shape = MaterialTheme.shapes.small,
            textStyle = MaterialTheme.typography.bodyLarge,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = background, unfocusedContainerColor = background,
                errorContainerColor = background, unfocusedIndicatorColor = Color.Transparent
            ),
            keyboardOptions = if (isDimension) KeyboardOptions(keyboardType = KeyboardType.Decimal)
                else KeyboardOptions(imeAction = ImeAction.Next)
        )
    }
}

private fun manualHeading(burst: Burst, pose: Pose?, classroom: Boolean): String {
    if (burst.count == 0 && classroom) return "Inquadra la lavagna"
    val origin = burst.origin
    if (burst.count == 0 || pose == null || origin == null) return "Inquadra la parete"
    val delta = correction(targetAngle(burst.count), pose.relativeTo(origin))
    return when {
        abs(delta) <= 3 -> "Mantieni la posizione"
        delta > 0 -> "Ruota a destra di ${delta.roundToInt()}°"
        else -> "Ruota a sinistra di ${(-delta).roundToInt()}°"
    }
}
