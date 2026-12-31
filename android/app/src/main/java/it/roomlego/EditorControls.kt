package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
                maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(label, style = MaterialTheme.typography.editorAction)
    }
}

@Composable
internal fun EditorMenu(content: @Composable ColumnScope.(() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        EditorIcon(Icons.Default.MoreVert, "Altre azioni") { open = true }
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
    title: String, details: String, clear: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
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
    EditorAction("90°", rotate, Modifier.weight(.85f).semantics {
        contentDescription = "Ruota di 90 gradi"
    }, enabled, icon = Icons.Default.Refresh)
}
