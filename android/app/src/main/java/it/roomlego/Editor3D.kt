package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add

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
    if (edit.batch.items != null) {
        BatchControls(edit.batch, edit.enabled)
        return
    }
    val plan = edit.plan
    val target = edit.selected
    val enabled = edit.enabled
    val overlap = remember(plan, target) {
        (target as? PlanElement.Item)?.let { plan.overlap3D(it) }
    }
    val hint = when {
        touch.error != null -> touch.error
        edit.message != null -> edit.message
        overlap != null -> "Sovrapposizione con ${overlap.name.lowercase()}"
        else -> null
    }
    InspectorHeading(plan, target, if (target != null) ({ edit.select(null) }) else null,
        hint, touch.error != null || overlap != null) {
        EditorMenu { dismiss ->
            if (target is PlanElement.Item || target is PlanElement.Aperture) {
                EditorMenuItem("Misure", dismiss, enabled, action = edit.modify)
                if (target is PlanElement.Item) {
                    EditorMenuItem("Ruota di 90°", dismiss, enabled) {
                        val item = plan.item(target).turn(plan.geometry)
                        if (item == null) touch.error = "Serve più spazio per ruotare."
                        else edit.change(plan.replace(item), target)
                    }
                }
                EditorMenuItem("Elimina", dismiss, enabled, destructive = true, action = edit.delete)
            }
            if (plan.furniture.isNotEmpty() || plan.openings.isNotEmpty()) {
                EditorMenuItem("Seleziona più elementi", dismiss, enabled, action = edit.batch.begin)
            }
            EditorMenuItem("Elenco", dismiss, enabled, action = edit.list)
        }
    }
    when (target) {
        null -> EditorAction("Aggiungi", edit.add, Modifier.fillMaxWidth(), enabled, primary = true, icon = Icons.Default.Add)
        is PlanElement.Wall -> {
            val kinds = listOf(OpeningKind.DOOR, OpeningKind.WINDOW)
            EditorChoice("Aggiungi apertura", kinds.map { it.label }, enabled) { index ->
                val desired = touch.offset?.takeIf { it.first == target.id }?.second
                    ?: plan.geometry.length(target.id) / 2
                val opening = plan.insertOpening(target.id, kinds[index], desired)
                if (opening == null) touch.error = "Scegli una parete con più spazio."
                else edit.change(plan.replace(opening), PlanElement.Aperture(opening.id))
            }
        }
        else -> EditorAction("Sposta", edit.move, Modifier.fillMaxWidth(), enabled, primary = true)
    }
}
