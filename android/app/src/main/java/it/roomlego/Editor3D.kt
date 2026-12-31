package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Only an editable single room supplies these actions. History, dialogs and
// persistence are owned by Editor so closing the viewer never forks the draft.
internal class Edit3D(
    val plan: Floorplan, val selected: PlanElement?, val enabled: Boolean, val dirty: Boolean,
    val canUndo: Boolean, val initialFurniture: Boolean, val message: String?,
    val select: (PlanElement?) -> Unit,
    val change: (Floorplan, PlanElement) -> Unit,
    val undo: () -> Unit, val save: () -> Unit, val add: () -> Unit, val list: () -> Unit,
    val modify: () -> Unit, val delete: () -> Unit
)

internal class Touch3D {
    var moving by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var offset: Pair<String, Double>? = null

    fun tap(edit: Edit3D, scene: Scene3D, view: View3D, w: Float, h: Float, x: Float, y: Float, slop: Float) {
        if (!edit.enabled) return
        val plan = edit.plan
        val selected = edit.selected
        error = null
        if (moving && selected is PlanElement.Item) {
            val p = scene.floorAt(view, w, h, x, y)
            val item = plan.item(selected)
            val updated = p?.let { plan.move(selected, it - Point(item.xM, item.yM)) }
            if (updated == null) error = "Tocca un punto sul pavimento della stanza."
            else {
                moving = false
                edit.change(updated, selected)
            }
            return
        }
        val hit = scene.pick(view, w, h, x, y, slop)
        val wall = when (hit) {
            is PlanElement.Wall -> hit.id
            is PlanElement.Aperture -> plan.opening(hit).wallId
            else -> null
        }
        val desired = wall?.let { scene.wallOffset(view, w, h, x, y, plan.geometry, it) }
        if (moving && selected is PlanElement.Aperture) {
            if (wall == null || desired == null) {
                error = "Tocca la parete dove vuoi spostare l’apertura."
                return
            }
            val opening = plan.opening(selected)
            val center = plan.freeCenter(wall, opening.widthM, desired, opening.id)
            if (center == null) error = "Serve più spazio su questa parete."
            else {
                moving = false
                edit.change(plan.replace(opening.copy(wallId = wall, offsetM = center, needsReview = false)), selected)
            }
            return
        }
        edit.select(hit)
        offset = if (hit is PlanElement.Wall && desired != null) hit.id to desired else null
    }
}

@Composable
internal fun RowScope.OpeningButtons(enabled: Boolean, add: (OpeningKind) -> Unit) {
    for (kind in OpeningKind.entries) {
        FilledTonalButton({ add(kind) }, Modifier.weight(if (kind == OpeningKind.WINDOW) 1.24f else 1f),
            enabled = enabled, contentPadding = PaddingValues(2.dp)) {
            Text("+ ${kind.label}", maxLines = 1, style = MaterialTheme.typography.labelMedium)
        }
    }
}

// Report a large overlap without automatically removing stacked furniture.
internal fun Floorplan.overlap3D(selected: PlanElement.Item): Furniture? {
    val placement = Placement(roomId)
    val box = item(selected).footprint(placement)
    return furniture.firstOrNull {
        it.id != selected.id && box.sharedFraction(it.footprint(placement)) >= .8 - 1e-12
    }
}

@Composable
internal fun EditControls(edit: Edit3D, touch: Touch3D) {
    val plan = edit.plan
    val target = edit.selected
    val enabled = edit.enabled
    val colors = MaterialTheme.colorScheme
    val heading = when (target) {
        is PlanElement.Wall -> "${plan.label(target)} · ${number(plan.geometry.length(target.id))} m"
        is PlanElement.Item -> plan.item(target).let { "${it.name} · ${it.angle}°" }
        is PlanElement.Aperture -> "${plan.label(target)} · ${number(plan.opening(target).widthM)} m"
        null -> "Tocca una parete o un oggetto"
    }
    val overlap = remember(plan, target) {
        (target as? PlanElement.Item)?.let { plan.overlap3D(it) }
    }
    val hint = when {
        touch.error != null -> touch.error
        touch.moving -> if (target is PlanElement.Item) "Tocca la nuova posizione sul pavimento"
            else "Tocca la nuova posizione sulla parete"
        edit.message != null -> edit.message
        overlap != null -> "Sovrapposizione con ${overlap.name.lowercase()}"
        else -> null
    }
    HorizontalDivider(color = colors.outlineVariant)
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(heading, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall,
                color = if (touch.error == null) colors.primary else colors.error)
        }
        if (target != null) TextButton({ edit.select(null) }, contentPadding = PaddingValues(5.dp)) { Text("Deseleziona") }
    }
    val pad = PaddingValues(3.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        when (target) {
            null -> {
                Button(edit.add, Modifier.weight(1f), enabled, contentPadding = pad) { Text("+ Aggiungi") }
                OutlinedButton(edit.list, Modifier.weight(1f), enabled, contentPadding = pad) { Text("Elenco") }
            }
            is PlanElement.Wall -> OpeningButtons(enabled) { kind ->
                val desired = touch.offset?.takeIf { it.first == target.id }?.second
                    ?: plan.geometry.length(target.id) / 2
                val opening = plan.insertOpening(target.id, kind, desired)
                if (opening == null) touch.error = "Serve più spazio su questa parete."
                else edit.change(plan.replace(opening), PlanElement.Aperture(opening.id))
            }
            else -> if (touch.moving) {
                OutlinedButton({ touch.moving = false; touch.error = null }, Modifier.fillMaxWidth()) {
                    Text("Annulla spostamento")
                }
            } else {
                if (target is PlanElement.Item) {
                    FilledTonalButton({
                        val item = plan.item(target).turn(plan.geometry)
                        if (item == null) touch.error = "Spazio insufficiente per ruotare."
                        else edit.change(plan.replace(item), target)
                    }, Modifier.weight(1f), enabled, contentPadding = pad) { Text("↻ 90°") }
                }
                FilledTonalButton({ touch.moving = true; touch.error = null },
                    Modifier.weight(1f), enabled, contentPadding = pad) { Text("Sposta") }
                OutlinedButton(edit.modify, Modifier.weight(1f), enabled, contentPadding = pad) {
                    Text(if (target is PlanElement.Item) "Misure" else "Modifica")
                }
                TextButton(edit.delete, Modifier.weight(1f), enabled, contentPadding = pad) {
                    Text("Elimina", color = colors.error)
                }
            }
        }
    }
}
