package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.util.UUID
import androidx.compose.ui.Alignment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val archiveIcon = lineIcon("Archivio", "M3 8h18V3H3zM5 8v13h14V8m-9 4h4", 2.05f)
internal val chartIcon = lineIcon("Prestazioni", "M4 21V11h3v10zM11 21V4h3v17zM18 21v-7h3v7z", 2.05f)

internal fun savedCountLabel(count: Int) = when (count) {
    0 -> "Nessuna copia su questo telefono"
    1 -> "1 copia su questo telefono"
    else -> "$count copie su questo telefono"
}

@Composable
internal fun HomeBuildings(ui: Ui, model: RoomModel) {
    key(ui.scope) { BuildingList(ui, model) }
}

@Composable
private fun BuildingList(ui: Ui, model: RoomModel) {
    var archives by remember { mutableStateOf<Map<Building, List<SavedCapture>>?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ui.buildings, ui.busy) {
        if (!ui.busy) {
            try {
                archives = model.savedScans(ui)
                unavailable = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                archives = null
                unavailable = true
            }
        }
    }
    if (ui.buildings.isEmpty() && !ui.busy) {
        Text("Crea il tuo primo edificio per iniziare.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // Resolve the card shapes together. A pending local read is not an empty building.
    val cards by produceState<List<HomeCard>?>(null, ui.buildings) {
        value = withContext(Dispatchers.IO) {
            ui.buildings.map { building ->
                try {
                    val snapshot = model.cachedBuilding(ui.scope, building)
                    HomeCard(building, snapshot.detail.previewRooms(snapshot.draft),
                        snapshot.downloaded && snapshot.detail.rooms.isEmpty())
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    HomeCard(building, emptyList(), false)
                }
            }
        }
    }
    if (ui.buildings.isEmpty() && ui.busy) return
    val ready = cards
    if (ready == null || ready.map { it.building } != ui.buildings) {
        if (!ui.busy) Box(Modifier.fillMaxWidth().height(238.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
        }
        return
    }
    for (card in ready) key(card.building.buildingId) {
        BuildingCard(card, ui, model)
    }
    val saved = archives
    val summary = when {
        unavailable -> "Archivio non disponibile"
        saved == null -> "Lettura delle copie…"
        else -> savedCountLabel(saved.values.sumOf { it.size })
    }
    Column {
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f))
        CasaListItem("Scansioni salvate", summary, archiveIcon, !ui.busy) { showArchive = true }
        CasaListItem("Prestazioni", "Confronta Edge e Cloud", chartIcon, !ui.busy, divider = true) { model.openLab() }
    }
    if (showArchive) HomeDialog("Scansioni salvate", { showArchive = false }) {
        when {
            saved == null -> Text(summary)
            saved.isEmpty() -> Text("Dopo una scansione scegli «Conserva una copia» per ritrovarla qui.")
            else -> CaptureList(ui, model, saved) { showArchive = false }
        }
        TextButton({ showArchive = false }) { Text("Chiudi") }
    }
}

@Composable
internal fun NewBuildingAction(ui: Ui, model: RoomModel) = key(ui.scope) {
    var show by rememberSaveable { mutableStateOf(false) }
    CasaButton("Nuovo edificio", { show = true },
        Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 12.dp), !ui.busy, Icons.Default.Add)
    if (show) {
        var name by rememberSaveable { mutableStateOf("") }
        // Keep this identifier through retries and activity recreation.
        val requestId = rememberSaveable(name.trim()) { UUID.randomUUID().toString() }
        var submitted by rememberSaveable { mutableStateOf(false) }
        val close = { if (!ui.busy) show = false }
        val valid = name.validRoomName()
        val create = {
            if (valid && !ui.busy) {
                submitted = true
                model.createBuilding(name, requestId)
            }
        }
        HomeDialog("Nuovo edificio", close) {
            OutlinedTextField(name, { name = it; submitted = false }, Modifier.fillMaxWidth(),
                enabled = !ui.busy, singleLine = true, label = { Text("Nome") },
                placeholder = { Text("Es. Università") }, isError = name.isNotEmpty() && !valid,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { create() }))
            if (name.isNotEmpty() && !valid) {
                Text("Inserisci da 1 a 128 caratteri.", color = MaterialTheme.colorScheme.error)
            }
            if (submitted && ui.failed) ui.message?.let { Feedback(it, true) }
            CasaButton(if (ui.busy) "Creazione…" else "Crea edificio", create, Modifier.fillMaxWidth(), valid && !ui.busy)
            TextButton(close, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Annulla") }
        }
    }
}
