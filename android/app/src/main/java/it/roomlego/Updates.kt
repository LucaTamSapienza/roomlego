package it.roomlego

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges

internal data class RoomNotice(
    val roomId: String, val requestId: String?, val author: String, val version: Long, val status: String?,
    val revision: Long = 0
)

internal class RoomUpdates(private val uid: String, private val building: String, cached: Detail? = null) {
    private var others = cached?.rooms?.filter { it.authorUid != uid }?.associate {
        it.roomId to (it.version.toLong() to (it.revision ?: 0L))
    }
    private var own = emptyList<RoomNotice>()
    private val reported = mutableSetOf<String>()

    fun receive(rooms: List<RoomNotice>): Boolean {
        own = rooms.filter { it.author == uid && it.status == "SYNCED" }
        val versions = rooms.filter { it.author != uid }.associate { it.roomId to (it.version to it.revision) }
        val previous = others
        others = versions
        return previous != null && previous != versions
    }

    // La prima risposta del server può precedere la ricevuta dell’Edge o arrivare
    // dopo la riapertura di una proposta ancora in attesa nella cache Room.
    fun released(detail: Detail?): List<Floorplan> {
        if (detail?.buildingId != building) return emptyList()
        return detail.rooms.filter { local ->
            local.buildingId == building && local.authorUid == uid && !local.confirmed &&
                local.syncStatus == "PENDING_SYNC" && own.any {
                    it.roomId == local.roomId && it.requestId == local.requestId
                } && reported.add(local.requestId)
        }
    }
}

private const val CHANNEL = "roomlego_updates"

private fun notify(context: Context, message: String) {
    if (Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val notifications = context.getSystemService(NotificationManager::class.java)
    notifications.createNotificationChannel(
        NotificationChannel(CHANNEL, "Aggiornamenti degli edifici", NotificationManager.IMPORTANCE_DEFAULT)
    )
    val notification = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.roomlego)
        .setContentTitle("RoomLego")
        .setContentText(message)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setAutoCancel(true)
        .build()
    notifications.notify(java.util.UUID.randomUUID().toString(), 1, notification)
}

@Composable
fun ObserveBuilding(ui: Ui, model: RoomModel) {
    if (ui.demo || !model.firebaseReady || ui.detail == null) return
    val context = LocalContext.current.applicationContext
    val building = ui.detail.buildingId
    val updates = remember(ui.scope, building) { RoomUpdates(ui.uid, building, ui.detail) }
    fun changed(message: String) {
        if (model.remoteChanged(ui.scope, building, message)) notify(context, message)
    }
    fun checkOwn() {
        val released = updates.released(model.state.value.detail)
        if (released.isNotEmpty()) {
            changed("Edge ha sincronizzato la tua proposta. Aggiorna l’edificio per pubblicare.")
        }
    }
    LaunchedEffect(updates, ui.detail) { checkOwn() }
    DisposableEffect(ui.scope, building) {
        val document = FirebaseFirestore.getInstance().collection("buildings").document(building)
        var lastVersion = ui.detail.layout?.version?.toLong() ?: 0L
        var active = true
        val layout = document.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (!active) return@addSnapshotListener
            if (error != null) {
                model.listenerFailed(ui.scope, building)
                return@addSnapshotListener
            }
            if (snapshot == null || snapshot.metadata.isFromCache ||
                snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
            val version = snapshot.getLong("layout.version") ?: 0L
            if (version > lastVersion) changed("Planimetria v$version disponibile. Aggiorna l’edificio.")
            lastVersion = version
        }
        val rooms = document.collection("rooms").addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (!active) return@addSnapshotListener
            if (error != null) {
                model.listenerFailed(ui.scope, building)
                return@addSnapshotListener
            }
            if (snapshot == null || snapshot.metadata.isFromCache ||
                snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
            val notices = snapshot.documents.mapNotNull {
                if (it.getBoolean("trashed") == true) return@mapNotNull null
                val author = it.getString("author_uid") ?: return@mapNotNull null
                RoomNotice(it.id, it.getString("request_id"), author, it.getLong("version") ?: 0L,
                    it.getString("sync_status"), it.getLong("revision") ?: 0L)
            }
            if (updates.receive(notices)) {
                changed("Le stanze sono cambiate. Aggiorna l’edificio.")
            }
            checkOwn()
        }
        onDispose {
            active = false
            layout.remove()
            rooms.remove()
        }
    }
}

@Composable
fun NotificationSettings(ui: Ui, model: RoomModel) {
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.setNotifications(granted)
    }
    val toggle: (Boolean) -> Unit = { enabled ->
        if (!ui.notifications && Build.VERSION.SDK_INT >= 33) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else model.setNotifications(enabled)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(ui.notifications, enabled = !ui.busy, role = Role.Switch, onValueChange = toggle),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Avvisi sugli edifici", Modifier.weight(1f))
        Switch(checked = ui.notifications, onCheckedChange = null)
    }
}
