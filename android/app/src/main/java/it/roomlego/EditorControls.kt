package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val UndoIcon = ImageVector.Builder("Undo", 24.dp, 24.dp, 24f, 24f, autoMirror = true).apply {
    path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(9f, 4f)
        lineTo(4f, 9f)
        lineTo(9f, 14f)
        moveTo(4f, 9f)
        horizontalLineTo(14f)
        curveTo(23f, 9f, 23f, 20f, 14f, 20f)
    }
}.build()

internal val FrameIcon = ImageVector.Builder("Frame", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(3f, 8f)
        verticalLineTo(3f)
        horizontalLineTo(8f)
        moveTo(16f, 3f)
        horizontalLineTo(21f)
        verticalLineTo(8f)
        moveTo(21f, 16f)
        verticalLineTo(21f)
        horizontalLineTo(16f)
        moveTo(8f, 21f)
        horizontalLineTo(3f)
        verticalLineTo(16f)
        moveTo(9f, 12f)
        horizontalLineTo(15f)
        moveTo(12f, 9f)
        verticalLineTo(15f)
    }
}.build()

internal val CubeIcon = ImageVector.Builder("Cube", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(12f, 2f)
        lineTo(21f, 7f)
        verticalLineTo(17f)
        lineTo(12f, 22f)
        lineTo(3f, 17f)
        verticalLineTo(7f)
        close()
        moveTo(3f, 7f)
        lineTo(12f, 12f)
        lineTo(21f, 7f)
        moveTo(12f, 12f)
        verticalLineTo(22f)
    }
}.build()

internal val Typography.editorMetric get() = bodyMedium.copy(
    fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp, fontFeatureSettings = "tnum"
)

internal val Typography.editorAction get() = labelLarge.copy(
    fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold
)

@Composable
internal fun EditorIcon(icon: ImageVector, label: String, enabled: Boolean = true, action: () -> Unit) {
    IconButton(action, Modifier.size(48.dp), enabled = enabled) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
    }
}

@Composable
internal fun EditorHeader(
    title: String, subtitle: String, backLabel: String, back: () -> Unit,
    enabled: Boolean = true, warning: Boolean = false, close: Boolean = false,
    actions: @Composable RowScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
        EditorIcon(if (close) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack, backLabel, enabled, back)
        Column(Modifier.weight(1f).padding(end = 4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                maxLines = if (LocalDensity.current.fontScale > 1.2f) 2 else 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.editorMetric,
                color = if (warning) colors.error else colors.onSurfaceVariant)
        }
        actions()
    }
}

@Composable
internal fun EditorAction(
    label: String, action: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, primary: Boolean = false, icon: ImageVector? = null
) {
    val colors = MaterialTheme.colorScheme
    Button(action, modifier.heightIn(min = 48.dp), enabled = enabled, shape = MaterialTheme.shapes.small,
        colors = if (primary) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
            containerColor = colors.surfaceVariant, contentColor = colors.onSurface
        ), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)) {
        if (icon != null && (LocalDensity.current.fontScale <= 1.25f || icon == Icons.Default.Refresh || icon == Icons.Default.Check)) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(label, style = MaterialTheme.typography.editorAction, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun EditorMenu(
    label: String = "Altre azioni", enabled: Boolean = true,
    content: @Composable ColumnScope.(() -> Unit) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        EditorIcon(Icons.Default.MoreVert, label, enabled) { open = true }
        DropdownMenu(open, { open = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            content { open = false }
        }
    }
}

@Composable
internal fun EditorMenuItem(
    label: String, dismiss: () -> Unit, enabled: Boolean = true, destructive: Boolean = false,
    action: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyLarge,
            color = if (destructive && enabled) MaterialTheme.colorScheme.error else Color.Unspecified) },
        onClick = { dismiss(); action() }, enabled = enabled
    )
}

@Composable
internal fun InspectorHeading(
    plan: Floorplan, target: PlanElement?, clear: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val title = target?.let { plan.label(it) } ?: "${number(plan.geometry.areaM2)} m²"
    val details = when (target) {
        null -> plan.objectCounts()
        is PlanElement.Wall -> "${number(plan.geometry.length(target.id))} m"
        is PlanElement.Item -> plan.item(target).let { "X ${number(it.xM)} · Y ${number(it.yM)} m · ${it.angle}°" }
        is PlanElement.Aperture -> "Larghezza ${number(plan.opening(target).widthM)} m"
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(details, style = MaterialTheme.typography.editorMetric, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
        if (clear != null) EditorIcon(Icons.Default.Close, "Deseleziona", action = clear)
    }
}

@Composable
internal fun RowScope.RotateAction(enabled: Boolean, rotate: () -> Unit) {
    EditorAction("90°", rotate, Modifier.weight(.95f).semantics {
        contentDescription = "Ruota di 90 gradi"
    }, enabled, icon = Icons.Default.Refresh)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdaptiveEditorRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth < 260.dp * scale) {
            FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = 2,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

@Composable
internal fun EditorPage(
    title: String, subtitle: String, close: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    EditorWindow(close) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EditorHeader(title, subtitle, "Chiudi", close, close = true, actions = actions)
                content()
            }
        }
    }
}

@Composable
internal fun EditorTabs(labels: List<String>, index: Int, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    AdaptiveEditorRow(Modifier.selectableGroup()) {
        labels.forEachIndexed { i, label ->
            val selected = index == i
            Surface(
                modifier = Modifier.weight(1f).selectable(selected, role = Role.Tab, onClick = { select(i) }),
                shape = MaterialTheme.shapes.small,
                color = if (selected) colors.primaryContainer else colors.surfaceContainer,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface
            ) {
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                    Text(label, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.editorAction,
                        textAlign = TextAlign.Center)
                    if (selected) {
                        Spacer(Modifier.align(Alignment.BottomCenter).width(20.dp).height(3.dp)
                            .background(colors.primary))
                    }
                }
            }
        }
    }
}
