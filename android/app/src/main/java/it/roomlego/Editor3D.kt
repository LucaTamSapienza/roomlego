package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.ui.unit.dp

// Only an editable single room supplies these actions. History, dialogs and
// persistence are owned by Editor so closing the viewer never forks the draft.
internal class Edit3D(
    val plan: Floorplan, val selected: PlanElement?, val enabled: Boolean, val dirty: Boolean,
    val canUndo: Boolean, val initialFurniture: Boolean, val message: String?,
    val select: (PlanElement?) -> Unit,
    val change: (Floorplan, PlanElement) -> Unit,
    val undo: () -> Unit, val save: () -> Unit, val add: () -> Unit, val list: () -> Unit,
    val modify: () -> Unit, val delete: () -> Unit, val move: () -> Unit, val batch: BatchActions
)

internal class Touch3D {
    var error by mutableStateOf<String?>(null)
    var offset: Pair<String, Double>? = null

    fun tap(edit: Edit3D, scene: Scene3D, view: View3D, w: Float, h: Float, x: Float, y: Float, slop: Float) {
        if (!edit.enabled) return
        val plan = edit.plan
        error = null
        val hit = scene.pick(view, w, h, x, y, slop)
        if (edit.batch.items != null) {
            edit.batch.toggle(hit)
            return
        }
        offset = if (hit is PlanElement.Wall) {
            scene.wallOffset(view, w, h, x, y, plan.geometry, hit.id)?.let { hit.id to it }
        } else null
        edit.select(hit)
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            edit.batch.items != null -> {
                EditorTile("Elenco", Icons.AutoMirrored.Filled.List, enabled, action = edit.list)
                EditorTile("Elimina", Icons.Default.Delete, enabled && !edit.batch.items.isNullOrEmpty(), action = edit.batch.delete)
            }
            target is PlanElement.Wall -> {
                for (kind in listOf(OpeningKind.DOOR, OpeningKind.WINDOW)) {
                    EditorTile(kind.label, if (kind == OpeningKind.DOOR) DoorIcon else WindowIcon, enabled) {
                        val desired = touch.offset?.takeIf { it.first == target.id }?.second
                            ?: plan.geometry.length(target.id) / 2
                        val opening = plan.insertOpening(target.id, kind, desired)
                        if (opening == null) touch.error = "Scegli una parete con più spazio."
                        else edit.change(plan.replace(opening), PlanElement.Aperture(opening.id))
                    }
                }
            }
            target is PlanElement.Item || target is PlanElement.Aperture -> {
                EditorTile("Sposta", MoveIcon, enabled, action = edit.move)
                if (target is PlanElement.Item) {
                    EditorTile("Ruota 90°", RotateIcon, enabled) {
                        val item = plan.item(target).turn(plan.geometry)
                        if (item == null) touch.error = "Serve più spazio per ruotare."
                        else edit.change(plan.replace(item), target)
                    }
                } else EditorTile("Misure", RulerIcon, enabled, action = edit.modify)
                EditorTile("Elimina", Icons.Default.Delete, enabled, action = edit.delete)
            }
        }
    }
}
