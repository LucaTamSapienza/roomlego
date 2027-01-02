package it.roomlego

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val chevron = lineIcon("Avanti", "M9 6l6 6-6 6", 2.05f, mirror = true)

internal enum class RoomSymbol(val icon: ImageVector) {
    LIVING(lineIcon("Salotto", "M5 11V8a3 3 0 0 1 3-3h8a3 3 0 0 1 3 3v3M6 14v-2a2 2 0 1 0-4 0v5q0 2 2 2h16q2 0 2-2v-5a2 2 0 1 0-4 0v2zM5 19v2m14-2v2M12 5v8", 2.05f)),
    PASSAGE(lineIcon("Corridoio", "M2 21h20M5 21V3h14v18m-5-8h.1M7 3l8-1v20l-8-1", 2.05f)),
    KITCHEN(lineIcon("Cucina", "M4 21l15-15c-4-3-7 0-9 5l3 2M4 4l4 4m7 7 6 6M2 6l4 4 3-3-4-4", 2.05f)),
    BEDROOM(lineIcon("Camera", "M3 20V5m18 15v-7a2 2 0 0 0-2-2H9v5M3 16h18M5 9h2v2H5z", 2.05f)),
    BATH(lineIcon("Bagno", "M2 12h20m-18 0v3a4 4 0 0 0 4 4h8a4 4 0 0 0 4-4v-3M6 12V6a3 3 0 0 1 6 0M9 7h5M7 19l-1 2m11-2 1 2", 2.05f)),
    STUDY(lineIcon("Studio", "M3 20V10H21V20M3 14H21M9 14V20M6 10V4H16V10", 2.05f)),
    CLASSROOM(lineIcon("Aula", "M2 3H22V15H2ZM12 15V21M6 21H18M6 11L10 7L13 10L17 6", 2.05f)),
    OTHER(PlanIcon)
}

private val nonLetters = Regex("[^\\p{L}]+")

internal fun roomSymbol(name: String): RoomSymbol {
    for (word in name.lowercase().split(nonLetters)) {
        when (word) {
            "salotto", "soggiorno", "sala", "salone", "living", "lounge" -> return RoomSymbol.LIVING
            "ingresso", "corridoio", "disimpegno", "atrio", "hall", "corridor", "hallway" -> return RoomSymbol.PASSAGE
            "cucina", "cucinotto", "kitchen" -> return RoomSymbol.KITCHEN
            "camera", "cameretta", "letto", "bedroom" -> return RoomSymbol.BEDROOM
            "bagno", "wc", "toilette", "bathroom" -> return RoomSymbol.BATH
            "studio", "ufficio", "office" -> return RoomSymbol.STUDY
            "aula", "laboratorio", "classroom" -> return RoomSymbol.CLASSROOM
        }
    }
    return RoomSymbol.OTHER
}

@Composable
internal fun RoomList(
    groups: List<RoomGroup>, draft: Layout?, uid: String, enabled: Boolean, open: (Floorplan) -> Unit
) {
    val light = MaterialTheme.colorScheme.surface.luminance() > .5f
    val accent = if (light) Color(0xFF316DEB) else MaterialTheme.colorScheme.secondary
    val connection = if (draft != null) "Collegata nella bozza 2D" else "Collegata nella planimetria"
    Column(Modifier.fillMaxWidth()) {
        for ((section, group) in groups.withIndex()) key(group.rooms.first().requestId) {
            val connected = group.total > 1
            val rail = if (!connected) Modifier else Modifier.drawBehind {
                val radius = 1.5.dp.toPx()
                val x = if (layoutDirection == LayoutDirection.Ltr) radius else size.width - radius
                val inset = 20.dp.toPx() + radius
                drawLine(accent, Offset(x, inset), Offset(x, size.height - inset), 2 * radius, StrokeCap.Round)
            }
            Column(rail) {
                for ((index, room) in group.rooms.withIndex()) key(room.requestId) {
                    val status = when {
                        room.syncStatus == "PENDING_SYNC" -> "Da sincronizzare"
                        !room.confirmed -> "Proposta"
                        draft.containsRoom(room) && !connected -> "In bozza 2D"
                        room.authorUid != uid -> "Condivisa"
                        else -> null
                    }
                    val icon = remember(room.roomName) { roomSymbol(room.roomName).icon }
                    CasaListItem(room.roomName, listOfNotNull(areaLabel(room.geometry.areaM2), status).joinToString(" · "),
                        icon, enabled, divider = section > 0 || index > 0, room = true,
                        state = if (connected) connection else null) { open(room) }
                }
            }
        }
    }
}

@Composable
internal fun CasaListItem(
    title: String, subtitle: String?, icon: ImageVector, enabled: Boolean,
    divider: Boolean = false, room: Boolean = false, state: String? = null, click: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val light = colors.surface.luminance() > .5f
    val start = if (room) 63.dp else 61.dp
    Row(Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = click)
        .semantics { if (state != null) stateDescription = state }
        .drawBehind {
            if (divider) {
                val ltr = layoutDirection == LayoutDirection.Ltr
                val x1 = if (ltr) start.toPx() else 1.dp.toPx()
                val x2 = size.width - if (ltr) 1.dp.toPx() else start.toPx()
                val y = .5.dp.toPx()
                drawLine(if (light) Color(0xFFE8E8E8) else colors.outlineVariant, Offset(x1, y), Offset(x2, y), 2 * y)
            }
        }
        .heightIn(min = if (room) 66.dp else 68.dp)
        .padding(start = if (room) 14.dp else 0.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
        Box(if (room) Modifier.width(34.dp) else Modifier.size(46.dp).background(colors.surfaceContainer, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(23.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, lineHeight = 21.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-.37).sp)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, lineHeight = 17.sp,
                color = if (light) Color(0xFF626362) else colors.onSurfaceVariant)
        }
        Icon(chevron, null, Modifier.size(20.dp), tint = if (light) Color(0xFF555555) else colors.onSurfaceVariant)
    }
}
