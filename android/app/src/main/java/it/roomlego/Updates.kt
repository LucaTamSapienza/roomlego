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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges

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
    notifications.notify(1, notification)
}

@Composable
fun ObserveBuilding(ui: Ui, model: RoomModel) {
    if (ui.demo || !model.firebaseReady || ui.detail == null) return
    val context = LocalContext.current.applicationContext
    val building = ui.detail.buildingId
    val enabled by rememberUpdatedState(ui.notifications)
    DisposableEffect(ui.scope, building) {
        val document = FirebaseFirestore.getInstance().collection("buildings").document(building)
        var lastVersion: Long? = null
        var lastRooms: Map<String, Long>? = null
        fun changed(message: String) {
            model.remoteChanged(message)
            if (enabled) notify(context, message)
        }
        val layout = document.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null || snapshot == null || snapshot.metadata.isFromCache) return@addSnapshotListener
            val version = snapshot.getLong("layout.version") ?: 0L
            if (lastVersion != null && version > lastVersion!!) changed("Planimetria v$version disponibile. Aggiorna l’edificio.")
            lastVersion = version
        }
        val rooms = document.collection("rooms").addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null || snapshot == null || snapshot.metadata.isFromCache) return@addSnapshotListener
            val versions = snapshot.documents.filter { it.getString("author_uid") != ui.uid }
                .associate { it.id to (it.getLong("version") ?: 0L) }
            val previous = lastRooms
            if (previous != null && versions.any { (id, version) -> version > (previous[id] ?: -1L) }) {
                changed("Nuova stanza o versione disponibile. Aggiorna l’edificio.")
            }
            lastRooms = versions
        }
        onDispose {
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
    TextButton({
        if (!ui.notifications && Build.VERSION.SDK_INT >= 33) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else model.setNotifications(!ui.notifications)
    }) { Text(if (ui.notifications) "Disattiva notifiche" else "Attiva notifiche") }
}
