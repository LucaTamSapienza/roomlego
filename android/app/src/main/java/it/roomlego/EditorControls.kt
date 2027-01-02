package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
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
        Column(Modifier.weight(1f).heightIn(max = 112.dp).verticalScroll(rememberScrollState()).padding(end = 4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (subtitle.isNotBlank()) Text(subtitle, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.editorMetric,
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
    Button(action, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = if (primary) ButtonDefaults.buttonColors()
        else ButtonDefaults.buttonColors(
            containerColor = tileColor, contentColor = MaterialTheme.colorScheme.onSurface
        ), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)) {
        if (icon != null && LocalDensity.current.fontScale <= 1.25f) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(label, style = MaterialTheme.typography.editorAction, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun EditorMenu(
    label: String = "Altre azioni", enabled: Boolean = true, floating: Boolean = false, sheet: Boolean = false,
    content: @Composable ColumnScope.(() -> Unit) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (floating) CasaCircle(label, menuIcon, { open = true }, enabled = enabled)
        else if (sheet) SheetIcon(label, menuIcon, enabled) { open = true }
        else EditorIcon(Icons.Default.MoreVert, label, enabled) { open = true }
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
internal fun EditorChoice(label: String, choices: List<String>, enabled: Boolean = true, select: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = enabled, shape = MaterialTheme.shapes.small, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text(label, Modifier.weight(1f))
            Icon(Icons.Default.KeyboardArrowDown, null)
        }
        DropdownMenu(open, { open = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            choices.forEachIndexed { index, choice ->
                EditorMenuItem(choice, { open = false }) { select(index) }
            }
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

internal val editorBlue = Color(0xFF245BEC)
internal val editorPaper = Color(0xFFEDEEEB)
private val tileColor: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainer

internal fun lineIcon(name: String, data: String, stroke: Float = 1.9f, mirror: Boolean = false) =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror)
        .addPath(PathParser().parsePathString(data).toNodes(), fill = null, stroke = SolidColor(Color.Black),
            strokeLineWidth = stroke, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()

internal val menuIcon = lineIcon("Menu", "M5 12H5.5 M12 12H12.5 M19 12H19.5")
internal val NetworkIcon = lineIcon("Rete", "M2 8Q12 -1 22 8 M5 12Q12 5 19 12 M8 16Q12 12 16 16 M12 20H12.1")
internal val DoorIcon = lineIcon("Porta", "M3 21H21 M6 21V4H18V21 M6 4L15 2V22L6 21 M12 12H12.5")
internal val WindowIcon = lineIcon("Finestra", "M3 21H21 M5 21V3H19V21 M12 3V21")
internal val MultiIcon = lineIcon("Seleziona", "M8 8H21V21H8Z M3 16V3H16 M11 14L14 17L18 12")
internal val MoveIcon = lineIcon("Sposta", "M2 12H22 M12 2V22 M5 9L2 12L5 15 M19 9L22 12L19 15 M9 5L12 2L15 5 M9 19L12 22L15 19")
internal val RotateIcon = lineIcon("Ruota", "M4 10A8.5 8.5 0 1 1 4.5 16 M4 4V10H10")
internal val RulerIcon = lineIcon("Misure", "M2 15L15 2L22 9L9 22Z M6 11L9 14 M10 7L13 10 M14 3L17 6")
internal val EyeIcon = lineIcon("Arredi", "M2 12Q12 -3 22 12Q12 27 2 12Z M15 12A3 3 0 1 1 9 12A3 3 0 1 1 15 12")
internal val SofaIcon = lineIcon("Divano", "M5 10V7Q5 4 8 4H16Q19 4 19 7V10 M12 4V14 M5 18V20 M19 18V20 M4 10Q2 10 2 12V16Q2 18 4 18H20Q22 18 22 16V12Q22 10 20 10Q18 10 18 12V14H6V12Q6 10 4 10Z")
internal val PencilIcon = lineIcon("Modifica", "M3 21l1-5L17 3a2 2 0 0 1 3 0l1 1a2 2 0 0 1 0 3L8 20zM14 6l4 4M5 15l4 4")
internal val PlanIcon = lineIcon("Pianta", "M3 3H21V21H3Z M3 13H10 M14 3V11 M14 15V21")

internal fun Modifier.editorGrid() = drawWithCache {
    val step = 17.dp.toPx()
    val area = size
    val points = buildList {
        var y = area.height / 2 % step
        while (y < area.height) {
            var x = area.width / 2 % step
            while (x < area.width) {
                add(Offset(x, y))
                x += step
            }
            y += step
        }
    }
    onDrawBehind {
        drawRect(editorPaper)
        drawPoints(points, PointMode.Points, Color(0xFFD8D9D6), 1.2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
internal fun SheetHeading(title: String, detail: String? = null, warning: Boolean = false,
                          actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(title, Modifier.semantics { heading() }, fontSize = 29.sp, lineHeight = 32.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
                color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
internal fun SheetIcon(label: String, icon: ImageVector, enabled: Boolean = true, action: () -> Unit) {
    IconButton(action, Modifier.size(48.dp).background(tileColor, CircleShape), enabled = enabled) {
        Icon(icon, label, Modifier.size(22.dp))
    }
}

@Composable
internal fun RowScope.EditorTile(label: String, icon: ImageVector, enabled: Boolean = true,
                                 active: Boolean = false, action: () -> Unit) {
    Surface(action, Modifier.weight(1f).heightIn(min = 76.dp), enabled = enabled, shape = RoundedCornerShape(15.dp),
        color = if (active) MaterialTheme.colorScheme.primary else tileColor,
        contentColor = when {
            active -> MaterialTheme.colorScheme.onPrimary
            enabled -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }) {
        Column(Modifier.padding(horizontal = 3.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(24.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 16.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun EditorPill(label: String, icon: ImageVector, modifier: Modifier = Modifier,
                        active: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
    Surface(action, modifier.heightIn(min = 46.dp), shape = CircleShape, shadowElevation = 3.dp,
        enabled = enabled, color = if (active) Color.Black else Color.White,
        contentColor = if (active) Color.White else Color.Black) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.editorAction)
        }
    }
}
