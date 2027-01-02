package it.roomlego

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun Publication(
    plan: Floorplan, building: String, close: () -> Unit, confirm: (() -> Unit)? = null
) {
    val sent = confirm == null
    val preview = remember(plan) { rooms3D(listOf(Placement(plan.roomId)), listOf(plan)) }
    BackHandler(onBack = close)
    CasaSheet(
        middle = 306.dp, collapsed = 188.dp,
        background = {
            CasaMiniature(preview, Modifier.fillMaxSize().padding(14.dp, 52.dp, 14.dp, 18.dp))
            if (!sent) CasaCircle("Torna alle modifiche", Icons.AutoMirrored.Filled.ArrowBack, close,
                Modifier.padding(16.dp, 10.dp))
        },
        header = {
            SheetHeading(if (sent) "Stanza pubblicata" else "Pubblica stanza")
        },
        actions = {
            if (confirm != null) {
                CasaButton("Conferma e pubblica", confirm, Modifier.weight(1f), icon = Icons.Default.Check)
            } else {
                CasaButton("Torna a $building", close, Modifier.weight(1f), icon = Icons.Default.Home)
            }
        }
    ) {
        Text(if (sent) "La stanza è visibile agli altri membri."
            else "Gli altri membri vedranno la stanza. Dopo la pubblicazione potrai cambiare solo il nome.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            RoomThumbnail(plan)
            Column {
                Text(plan.roomName, style = MaterialTheme.typography.titleMedium)
                Text("${areaLabel(plan.geometry.areaM2)} · ${plan.objectCounts()}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
