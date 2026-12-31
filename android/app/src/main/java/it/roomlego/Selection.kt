package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toDrawable

internal fun Set<PlanElement>.toggleElement(target: PlanElement?): Set<PlanElement> = when {
    target == null || target is PlanElement.Wall -> this
    target in this -> this - target
    else -> this + target
}

// Opening and furniture identifiers have independent namespaces.
internal fun Floorplan.deleteSelection(targets: Set<PlanElement>): Floorplan {
    if (confirmed) return this
    val items = targets.filterIsInstance<PlanElement.Item>().mapTo(mutableSetOf()) { it.id }
    return copy(
        furniture = furniture.filterNot { it.id in items },
        review = review?.minus(items)?.takeIf { it.isNotEmpty() },
        openings = openings.filterNot { PlanElement.Aperture(it.id) in targets }
    )
}

internal class BatchActions(
    val items: Set<PlanElement>?,
    val begin: () -> Unit,
    val toggle: (PlanElement?) -> Unit,
    val finish: () -> Unit,
    val list: () -> Unit,
    val delete: () -> Unit
)

@Composable
internal fun BatchControls(actions: BatchActions, enabled: Boolean) {
    val items = actions.items ?: return
    val colors = MaterialTheme.colorScheme
    val count = items.size
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(when (count) {
                0 -> "Seleziona più elementi"
                1 -> "1 elemento selezionato"
                else -> "$count elementi selezionati"
            }, style = MaterialTheme.typography.titleMedium)
            Text("Tocca per includere o escludere", style = MaterialTheme.typography.editorMetric,
                color = colors.onSurfaceVariant)
        }
        TextButton(actions.finish, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(8.dp)) {
            Text("Esci")
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EditorAction("Elenco", actions.list, Modifier.weight(1f), enabled, icon = Icons.AutoMirrored.Filled.List)
        Button(actions.delete, Modifier.weight(1.3f).heightIn(min = 48.dp), enabled && count > 0,
            colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
            shape = MaterialTheme.shapes.small, contentPadding = PaddingValues(6.dp)) {
            Icon(Icons.Default.Delete, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (count > 0) "Elimina ($count)" else "Elimina", style = MaterialTheme.typography.editorAction)
        }
    }
}

// GLSurfaceView has its own layer. Give the dialog window and all space
// outside the GL viewport an opaque backing, including system bar insets.
@Composable
internal fun EditorWindow(close: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
        DisposableEffect(window, color) {
            window?.setBackgroundDrawable(color.toArgb().toDrawable())
            onDispose { }
        }
        Surface(Modifier.fillMaxSize(), color = color, contentColor = MaterialTheme.colorScheme.onSurface) {
            content()
        }
    }
}

@Composable
internal fun MoveDialog(plan: Floorplan, target: PlanElement, enabled: Boolean,
                        cancel: () -> Unit, apply: (Floorplan) -> Unit) {
    var preview by remember(plan, target) { mutableStateOf(plan) }
    var dragging by remember(plan, target) { mutableStateOf<Floorplan?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    EditorWindow(cancel) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val shown = dragging ?: preview
            EditorHeader(shown.label(target), "Sposta in 2D", "Annulla spostamento", cancel, close = true) {
                EditorAction("Fine", { apply(preview) }, Modifier.widthIn(min = 78.dp), enabled, primary = true)
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                EditorCanvas(preview, target, enabled, remember(preview) { preview.invalidTargets() }, {},
                    { next, _ -> preview = next; error = null }, { error = it }, locate = 0, moveMode = true,
                    onPreview = { dragging = it })
            }
            Surface(color = colors.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (target) {
                            is PlanElement.Item -> {
                                val item = shown.item(target)
                                PositionValue("Centro X", "${number(item.xM)} m")
                                PositionValue("Centro Y", "${number(item.yM)} m")
                            }
                            is PlanElement.Aperture -> {
                                val opening = shown.opening(target)
                                PositionValue("Parete", directions.getValue(opening.wallId))
                                PositionValue("Centro", "${number(opening.offsetM)} m")
                            }
                            is PlanElement.Wall -> Unit
                        }
                    }
                    val instruction = if (target is PlanElement.Item) "Trascina da qualsiasi punto della pianta."
                        else "Trascina verso la parete di destinazione."
                    Text(error ?: instruction, style = MaterialTheme.typography.bodyMedium,
                        color = if (error == null) colors.onSurface else colors.error)
                    Text("Usa due dita per spostare o ingrandire la vista.",
                        style = MaterialTheme.typography.editorMetric, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun RowScope.PositionValue(label: String, value: String) {
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.editorMetric, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
    }
}
