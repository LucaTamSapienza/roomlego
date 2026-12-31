package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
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
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(when (count) {
            0 -> "Tocca gli elementi da eliminare"
            1 -> "1 elemento selezionato"
            else -> "$count elementi selezionati"
        }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        TextButton(actions.finish) { Text("Esci") }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(actions.list, Modifier.weight(1f), enabled) { Text("Elenco") }
        Button(actions.delete, Modifier.weight(1.3f), enabled && count > 0,
            colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)) {
            Text(if (count > 0) "Elimina ($count)" else "Elimina")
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
    var error by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    EditorWindow(cancel) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(cancel, contentPadding = PaddingValues(6.dp)) { Text("Annulla") }
                Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Sposta in 2D", style = MaterialTheme.typography.titleMedium)
                    Text(preview.label(target), style = MaterialTheme.typography.labelLarge,
                        color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button({ apply(preview) }, enabled = enabled, contentPadding = PaddingValues(horizontal = 20.dp)) {
                    Text("Fine")
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                EditorCanvas(preview, target, enabled, remember(preview) { preview.invalidTargets() }, {},
                    { next, _ -> preview = next; error = null }, { error = it }, locate = 0, moveMode = true)
            }
            Text(error ?: if (target is PlanElement.Item) "Trascina con un dito da qualsiasi punto della pianta."
                else "Trascina con un dito verso la parete di destinazione.",
                style = MaterialTheme.typography.titleSmall, color = if (error == null) colors.onSurface else colors.error)
            Text(preview.description(target), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text("Usa due dita per spostare o ingrandire la vista.", style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
    }
}
