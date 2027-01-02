package it.roomlego

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

/** Never invent a relative position for rooms the user has not linked yet. */
internal fun Detail.previewRooms(draft: Layout?): List<Room3D> {
    val plan = currentLayoutDraft(draft) ?: layout
    val confirmed = rooms.filter { it.confirmed }
    val placed = rooms3D(plan?.rooms.orEmpty(), confirmed)
    if (placed.isNotEmpty()) return placed
    val single = confirmed.lastOrNull() ?: rooms.lastOrNull() ?: return emptyList()
    return rooms3D(listOf(Placement(single.roomId)), listOf(single))
}

internal fun areaLabel(area: Double) = number(area).trimEnd('0').trimEnd(',') + " m²"

internal fun List<Room3D>.summaryLabel(): String {
    val count = if (size == 1) "1 stanza" else "$size stanze"
    return "$count · ${areaLabel(sumOf { it.plan.geometry.areaM2 })}"
}

private val buildingIcon = lineIcon("Edificio",
    "M3 21h18M5 21V3h11v18m0-12h4v12M8 7h1m3 0h1m-5 4h1m3 0h1m-5 4h1m3 0h1", 2.05f)

@Composable
internal fun BuildingCard(building: Building, ui: Ui, model: RoomModel) {
    val colors = MaterialTheme.colorScheme
    val snapshot by produceState<RoomModel.CachedBuilding?>(null, ui.scope, building) {
        value = try {
            model.cachedBuilding(ui.scope, building)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A missing/unreadable snapshot must not make the building list unusable.
            null
        }
    }
    val rooms = remember(snapshot) { snapshot?.let { it.detail.previewRooms(it.draft) }.orEmpty() }
    val open: () -> Unit = { model.open(building) }
    if (rooms.isEmpty()) {
        val members = building.members.size
        val label = when {
            snapshot?.downloaded == true && snapshot?.detail?.rooms?.isEmpty() == true -> "Nessuna stanza"
            members == 1 -> "1 membro"
            else -> "$members membri"
        }
        CasaListItem(building.name, label, buildingIcon, !ui.busy, click = open)
        return
    }
    Surface(
        modifier = Modifier.fillMaxWidth(), onClick = open, enabled = !ui.busy,
        color = colors.surfaceContainer, shape = MaterialTheme.shapes.large
    ) {
        Box {
            CasaMiniature(rooms, Modifier.align(Alignment.TopEnd).padding(end = 7.dp)
                .fillMaxWidth(.78f).height(184.dp).rotate(-5f))
            // Let the card grow downwards for long names and large accessibility fonts.
            Row(
                Modifier.fillMaxWidth().padding(19.dp, 169.dp, 19.dp, 15.dp),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(building.name, style = MaterialTheme.typography.headlineSmall)
                    Text(rooms.summaryLabel(), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                Box(Modifier.size(46.dp).background(colors.surface, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(23.dp))
                }
            }
        }
    }
}

@Composable
internal fun BuildingBoard(
    rooms: List<Room3D>, enabled: Boolean, back: () -> Unit, newRoom: () -> Unit,
    selectRoom: (Floorplan) -> Unit, selected: String? = null
) {
    var is3D by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxSize()) {
        val step = 18.dp.toPx()
        var x = step / 2
        while (x < size.width) {
            var y = step / 2
            while (y < size.height) {
                drawCircle(colors.onSurface.copy(alpha = .085f), .7.dp.toPx(), Offset(x, y))
                y += step
            }
            x += step
        }
    }
    Box(Modifier.fillMaxSize().padding(top = 66.dp, start = 5.dp, end = 5.dp, bottom = 5.dp),
        contentAlignment = Alignment.Center) {
        if (rooms.isEmpty()) {
            Canvas(Modifier.size(236.dp, 184.dp)) {
                val x = size.width
                val y = size.height
                val cap = Path().apply {
                    moveTo(x * .5f, 0f)
                    lineTo(x, y / 3)
                    lineTo(x * .5f, y * 2 / 3)
                    lineTo(0f, y / 3)
                    close()
                }
                drawPath(Path().apply {
                    moveTo(0f, y / 3)
                    lineTo(x, y / 3)
                    lineTo(x, y * 2 / 3)
                    lineTo(x * .5f, y)
                    lineTo(0f, y * 2 / 3)
                    close()
                }, colors.outlineVariant)
                drawPath(cap, colors.surface)
                drawPath(cap, colors.outline, style = Stroke(1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 7.dp.toPx()))))
            }
            FilledIconButton(newRoom, enabled = enabled, modifier = Modifier.padding(bottom = 54.dp).size(58.dp)) {
                Icon(Icons.Default.Add, "Aggiungi la prima stanza", Modifier.size(30.dp))
            }
        } else {
            CasaMiniature(rooms, Modifier.fillMaxSize(), overhead = !is3D, selected = selected) { id ->
                if (enabled) rooms.firstOrNull { it.plan.roomId == id }?.let { selectRoom(it.plan) }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        CasaCircle("Indietro", Icons.AutoMirrored.Filled.ArrowBack, back, enabled = enabled)
        if (rooms.isNotEmpty()) CasaModes(is3D, { is3D = false }, { is3D = true })
    }
}

@Composable
internal fun LinkButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp),
        color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.small) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.casa_link), label, Modifier.size(24.dp))
        }
    }
}
