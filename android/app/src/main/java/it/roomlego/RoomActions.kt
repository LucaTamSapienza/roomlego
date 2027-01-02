package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun RoomActions(room: Floorplan, ui: Ui, model: RoomModel, clearSearch: () -> Unit) {
    val detail = ui.detail!!
    var action by rememberSaveable(room.requestId) { mutableStateOf<RoomAction?>(null) }
    val close = { action = null }
    EditorMenu("Azioni per ${room.roomName}", !ui.busy, sheet = true) { dismiss ->
        if (room.confirmed) EditorMenuItem("Pianta della stanza", dismiss) { model.edit(room) }
        EditorMenuItem("Rinomina", dismiss, !ui.busy) { action = RoomAction.RENAME }
        EditorMenuItem("Sposta nel cestino", dismiss, !ui.busy, destructive = true) { action = RoomAction.TRASH }
    }
    when (action) {
        RoomAction.RENAME -> {
            var name by rememberSaveable(room.roomName) { mutableStateOf(room.roomName) }
            val valid = name.validRoomName()
            HomeDialog("Rinomina stanza", close) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Nome della stanza") }, isError = !valid,
                    supportingText = { if (!valid) Text("Inserisci da 1 a 128 caratteri.") })
                Text(if (room.confirmed) "Il nuovo nome sarà visibile a tutti."
                    else "Il nome resta sul telefono finché non pubblichi la stanza.")
                Button({
                    close()
                    clearSearch()
                    model.manage(room, RoomAction.RENAME, name)
                }, Modifier.fillMaxWidth(), enabled = !ui.busy && valid && name.trim() != room.roomName) {
                    Text("Rinomina")
                }
                TextButton(close) { Text("Annulla") }
            }
        }
        RoomAction.TRASH -> {
            val block = detail.trashBlock(room, ui.layoutDraft)
            val placed = detail.layout.containsRoom(room)
            HomeDialog(if (block == null) "Spostare nel cestino?" else "Stanza in uso", close) {
                Text(room.roomName, style = MaterialTheme.typography.titleMedium)
                Text(block ?: if (placed)
                    "La planimetria condivisa resterà vuota. Potrai ripristinare la stanza e inserirla di nuovo."
                else "La stanza sparirà per tutti. Potrai ripristinarla dal cestino.")
                if (block == null) {
                    TextButton({
                        close()
                        model.manage(room, RoomAction.TRASH)
                    }, enabled = !ui.busy) { Text("Sposta nel cestino", color = MaterialTheme.colorScheme.error) }
                }
                if (block != null && placed && room.syncStatus == "SYNCED") {
                    TextButton({ close(); model.go(Page.LAYOUT) }, enabled = !ui.busy) { Text("Vedi collegamenti") }
                }
                TextButton(close) { Text(if (block == null) "Annulla" else "Chiudi") }
            }
        }
        else -> Unit
    }
}

@Composable
internal fun RoomTrash(ui: Ui, model: RoomModel, clearSearch: () -> Unit) {
    val rooms = ui.detail!!.trash.orEmpty().filter { it.authorUid == ui.uid }
    for (room in rooms) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoomThumbnail(room)
            Column(Modifier.weight(1f)) {
                Text(room.roomName, style = MaterialTheme.typography.titleMedium)
                Text("${number(room.geometry.areaM2)} m²", style = MaterialTheme.typography.bodyMedium)
            }
        }
        OutlinedButton({
            clearSearch()
            model.manage(room, RoomAction.RESTORE)
        }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text("Ripristina ${room.roomName}") }
    }
}
