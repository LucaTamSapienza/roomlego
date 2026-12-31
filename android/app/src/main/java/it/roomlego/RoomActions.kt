package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    EditorMenu("Azioni per ${room.roomName}", !ui.busy) { dismiss ->
        EditorMenuItem("Rinomina", dismiss, !ui.busy) { action = RoomAction.RENAME }
        EditorMenuItem("Sposta nel cestino", dismiss, !ui.busy, destructive = true) { action = RoomAction.TRASH }
    }
    when (action) {
        RoomAction.RENAME -> {
            var name by rememberSaveable(room.roomName) { mutableStateOf(room.roomName) }
            val valid = name.validRoomName()
            AlertDialog(onDismissRequest = close, title = { Text("Rinomina stanza") }, text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Nome della stanza") }, isError = !valid,
                        supportingText = { if (!valid) Text("Inserisci da 1 a 128 caratteri.") })
                    Text(if (room.confirmed) "Il nuovo nome sarà visibile a tutti i membri. I collegamenti restano invariati."
                        else "Il nome resta sul telefono finché non pubblichi la stanza.")
                }
            }, confirmButton = {
                TextButton({
                    close()
                    clearSearch()
                    model.manage(room, RoomAction.RENAME, name)
                }, enabled = !ui.busy && valid && name.trim() != room.roomName) { Text("Rinomina") }
            }, dismissButton = { TextButton(close) { Text("Annulla") } })
        }
        RoomAction.TRASH -> {
            val block = detail.trashBlock(room, ui.layoutDraft)
            val placed = detail.layout.containsRoom(room)
            AlertDialog(onDismissRequest = close, title = {
                Text(if (block == null) "Spostare «${room.roomName}» nel cestino?" else "Stanza in uso")
            }, text = {
                Text(block ?: if (placed)
                    "È l’unica stanza nella planimetria condivisa. La pianta verrà svuotata per tutti. Potrai recuperare la stanza dal cestino e inserirla di nuovo."
                else "La stanza scomparirà dall’elenco di tutti i membri. Potrai recuperarla dal cestino.")
            }, confirmButton = {
                if (block == null) TextButton({
                    close()
                    model.manage(room, RoomAction.TRASH)
                }, enabled = !ui.busy) {
                    Text("Sposta nel cestino", color = MaterialTheme.colorScheme.error)
                } else TextButton(close) { Text("Ho capito") }
            }, dismissButton = { if (block == null) TextButton(close) { Text("Annulla") } })
        }
        else -> Unit
    }
}

@Composable
internal fun RoomTrash(ui: Ui, model: RoomModel, clearSearch: () -> Unit) {
    val rooms = ui.detail!!.trash.orEmpty().filter { it.authorUid == ui.uid }
    if (rooms.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = !open }) { Text(if (open) "Chiudi cestino" else "Cestino (${rooms.size})") }
    if (open) for (room in rooms) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoomThumbnail(room)
            Column(Modifier.weight(1f)) {
                Text(room.roomName, style = MaterialTheme.typography.titleMedium)
                Text("${number(room.geometry.areaM2)} m²", style = MaterialTheme.typography.bodyMedium)
            }
            TextButton({
                clearSearch()
                model.manage(room, RoomAction.RESTORE)
            }, enabled = !ui.busy) { Text("Ripristina") }
        }
    }
}
