package it.roomlego

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

@Composable
internal fun CasaButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, icon: ImageVector? = null
) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp)
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(23.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun CasaCircle(
    label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        modifier = modifier.size(48.dp), onClick = onClick, enabled = enabled,
        shape = CircleShape, shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surface
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(23.dp), tint = MaterialTheme.colorScheme.onSurface.copy(
                alpha = if (enabled) 1f else .38f
            ))
        }
    }
}

@Composable
internal fun CasaModes(
    is3D: Boolean, on2D: () -> Unit, on3D: () -> Unit, modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, shape = CircleShape, shadowElevation = 3.dp, color = colors.surface) {
        Row(Modifier.selectableGroup().padding(4.dp)) {
            for (mode in listOf(false, true)) {
                val active = mode == is3D
                Box(
                    Modifier.clip(CircleShape)
                        .background(if (active) colors.primary else colors.surface)
                        .selectable(active, role = Role.Tab, onClick = if (mode) on3D else on2D)
                        .sizeIn(minWidth = 52.dp, minHeight = 40.dp).padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (mode) "3D" else "2D", color = if (active) colors.onPrimary else colors.onSurface,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Positive travel means the handle moved up. A tap cycles through the same positions. */
internal fun sheetTarget(level: Int, travel: Float, velocity: Float, positions: List<Float>): Int {
    val nearest = positions.indices.minBy { abs(positions[it] - (positions[level] + travel)) }
    return when {
        abs(travel) < 18 && abs(velocity) < 350 -> level
        abs(velocity) > 350 -> if (velocity > 0) maxOf(nearest, level + 1) else minOf(nearest, level - 1)
        nearest != level -> nearest
        travel > 0 -> level + 1
        else -> level - 1
    }.coerceIn(positions.indices)
}

/**
 * The board always receives the visible space above the sheet. CameraX, canvas
 * gestures and GL surfaces keep their composition slot throughout a drag.
 */
@Composable
internal fun CasaSheet(
    middle: Dp, modifier: Modifier = Modifier, collapsed: Dp = 154.dp,
    background: @Composable BoxScope.() -> Unit,
    header: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxSize().background(colors.surfaceContainerLow)) {
        val density = LocalDensity.current
        val available = maxHeight.value
        val expanded = (available - 64f).coerceAtLeast(available * .72f)
        val half = (middle.value * density.fontScale.coerceIn(1f, 1.24f))
            .coerceAtMost(available * .65f).coerceAtMost(expanded)
        val small = collapsed.value.coerceAtMost(half * .83f)
        val stops = listOf(small, half, expanded)
        var level by rememberSaveable { mutableIntStateOf(1) }
        var drag by remember { mutableStateOf<Float?>(null) }
        val display by animateDpAsState(
            (drag ?: stops[level]).coerceIn(small, expanded).dp,
            animationSpec = tween(if (drag == null) 210 else 0), label = "Pannello"
        )
        val dragState = rememberDraggableState { delta ->
            drag = ((drag ?: stops[level]) - delta / density.density).coerceIn(small, expanded)
        }
        val scroll = rememberScrollState()
        // Preserve the list position when returning from a room or rotating the phone.
        var previousLevel by rememberSaveable { mutableIntStateOf(level) }
        LaunchedEffect(level) {
            if (previousLevel != level && level != 2) scroll.scrollTo(0)
            previousLevel = level
        }
        Box(Modifier.fillMaxWidth().height((maxHeight - display).coerceAtLeast(1.dp)).clip(RoundedCornerShape(0.dp)),
            content = background)
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(display),
            color = colors.surface, shadowElevation = 10.dp,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column {
                Box(
                    Modifier.fillMaxWidth().height(31.dp)
                        .semantics {
                            contentDescription = "Altezza pannello"
                            stateDescription = listOf("Ridotto", "Intermedio", "Esteso")[level]
                            if (level < 2) expand { level++; true }
                            if (level > 0) collapse { level--; true }
                        }.draggable(dragState, Orientation.Vertical,
                            onDragStarted = { drag = display.value },
                            onDragStopped = { speed ->
                                val moved = (drag ?: stops[level]) - stops[level]
                                level = sheetTarget(level, moved, -speed / density.density, stops)
                                drag = null
                            })
                        .clickable(role = Role.Button, onClickLabel = "Cambia altezza") { level = (level + 1) % 3 },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(45.dp, 5.dp).background(colors.outlineVariant, CircleShape))
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    header()
                    content()
                    Spacer(Modifier.height(6.dp))
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions
                )
            }
        }
    }
}
