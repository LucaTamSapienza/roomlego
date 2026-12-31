package it.roomlego

import android.opengl.GLSurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun View3DButton(placements: List<Placement>, plans: List<Floorplan>, title: String, edit: Edit3D? = null) {
    val rooms = remember(placements, plans) { rooms3D(placements, plans) }
    var snapshot by remember { mutableStateOf<List<Room3D>?>(null) }
    val focus = LocalFocusManager.current
    if (rooms.isNotEmpty()) {
        val show = {
            focus.clearFocus()
            snapshot = rooms
        }
        if (edit != null) {
            EditorAction("Vista 3D", show, Modifier.fillMaxWidth(), icon = CubeIcon)
        } else {
            FilledTonalButton(show, Modifier.fillMaxWidth(), contentPadding = PaddingValues(4.dp)) { Text("Vista 3D") }
        }
    }
    snapshot?.let { selected ->
        EditorWindow(close = {
            if (edit?.batch?.items != null) edit.batch.finish() else snapshot = null
        }) {
            Viewer3D(if (edit == null) selected else rooms, title, edit) { snapshot = null }
        }
    }
}

@Composable
private fun Viewer3D(rooms: List<Room3D>, title: String, edit: Edit3D?, close: () -> Unit) {
    var failed by remember { mutableStateOf(false) }
    val renderer = remember { Renderer3D { failed = true } }
    val prepared by produceState<PreparedScene?>(null, rooms) {
        value = withContext(Dispatchers.Default) { PreparedScene(buildScene3D(rooms)) }
    }
    val ready = prepared
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.safeDrawingPadding()) {
            if (edit != null) {
                val status = when {
                    edit.dirty -> "Modifiche da salvare"
                    LocalDensity.current.fontScale > 1.2f -> "Proposta · v${edit.plan.version}"
                    else -> edit.plan.objectCounts()
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    EditorHeader(title, status, "Chiudi vista 3D", close, close = true) {
                        if (edit.batch.items == null) {
                            EditorIcon(UndoIcon, "Annulla ultima modifica", edit.enabled && edit.canUndo, edit.undo)
                            EditorAction("Salva", edit.save, Modifier.widthIn(min = 70.dp),
                                edit.enabled && edit.dirty, primary = edit.dirty)
                        }
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge)
                        if (rooms.size == 1) {
                            Text(rooms.first().plan.objectCounts(), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    TextButton(close) { Text("Chiudi") }
                }
            }
            when {
                failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Vista 3D non disponibile su questo dispositivo.", Modifier.padding(24.dp))
                }
                ready == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                else -> ViewerBoard(renderer, ready, rooms, edit)
            }
        }
    }
}

@Composable
private fun ViewerBoard(renderer: Renderer3D, ready: PreparedScene, rooms: List<Room3D>, edit: Edit3D?) {
    var view by remember { mutableStateOf(View3D(furniture = edit?.initialFurniture ?: true)) }
    val touch = remember(edit?.plan) { Touch3D() }
    val multiple = edit?.batch?.items != null
    LaunchedEffect(edit?.selected, multiple) {
        touch.error = null
        if (edit?.selected !is PlanElement.Wall) touch.offset = null
        if ((edit?.selected is PlanElement.Item || multiple) && !view.furniture) {
            view = view.copy(furniture = true)
        }
    }
    var aspect by remember(renderer) { mutableFloatStateOf(0f) }
    val selected = view.room?.let { listOf(rooms[it]) } ?: rooms
    val hasFurniture = selected.any { it.plan.furniture.isNotEmpty() }

    fun frame(next: View3D) {
        view = ready.scene.preset(next, aspect)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 380.dp && maxWidth >= 520.dp
        val canvas: @Composable (Modifier) -> Unit = { modifier ->
            SceneCanvas(renderer, ready, view, rooms, modifier, edit, touch, onAspect = { ratio ->
                val initial = aspect == 0f
                aspect = ratio
                if (initial) frame(view)
            }) { dx, dy, zoom ->
                view = view.move(dx, dy, zoom)
            }
        }
        val toggleFurniture: (Boolean) -> Unit = {
            if (!it && edit?.selected is PlanElement.Item) edit.select(null)
            view = view.copy(furniture = it)
        }
        val controls: @Composable () -> Unit = {
            val colors = MaterialTheme.colorScheme
            val padding = if (edit != null) 8.dp else 6.dp
            Column(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 12.dp, vertical = padding),
                verticalArrangement = Arrangement.spacedBy(if (edit != null) 6.dp else 0.dp)) {
                if (edit == null) {
                    ViewerControls(view, rooms, hasFurniture, compact, ::frame, toggleFurniture)
                } else {
                    if (compact) {
                        SceneTools(view, hasFurniture && !multiple, ::frame, toggleFurniture)
                        HorizontalDivider(color = colors.outlineVariant)
                    }
                    EditControls(edit, touch)
                }
            }
        }
        if (compact) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                canvas(Modifier.weight(1f).fillMaxHeight())
                Surface(Modifier.width(if (edit != null) 328.dp else 270.dp).fillMaxHeight(),
                    color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { controls() }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                if (edit != null) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        SceneTools(view, hasFurniture && !multiple, ::frame, toggleFurniture)
                    }
                }
                canvas(Modifier.weight(1f).fillMaxWidth())
                Surface(Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * (if (edit != null) .40f else .56f)),
                    color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { controls() }
                }
            }
        }
    }
}

@Composable
private fun SceneTools(
    view: View3D, hasFurniture: Boolean, onFrame: (View3D) -> Unit, onFurniture: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wrap = maxWidth < 306.dp * LocalDensity.current.fontScale && hasFurniture
        val modes: @Composable (Modifier) -> Unit = { modifier ->
            SingleChoiceSegmentedButtonRow(modifier) {
                ViewMode3D.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = mode == view.mode,
                        onClick = { onFrame(view.copy(mode = mode)) },
                        shape = SegmentedButtonDefaults.itemShape(index, ViewMode3D.entries.size),
                        icon = {},
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = colors.primaryContainer,
                            activeContentColor = colors.onPrimaryContainer,
                            activeBorderColor = colors.primary,
                            inactiveContainerColor = colors.surface,
                            inactiveContentColor = colors.onSurface,
                            inactiveBorderColor = colors.outline
                        ),
                        modifier = Modifier.weight(if (index == 0) .72f else 1.28f).heightIn(min = 48.dp)
                    ) {
                        Text(mode.label, style = MaterialTheme.typography.editorAction)
                    }
                }
            }
        }
        val actions: @Composable RowScope.() -> Unit = {
            if (hasFurniture) {
                EditorAction("Arredi", { onFurniture(!view.furniture) },
                    (if (wrap) Modifier.weight(1f) else Modifier.widthIn(min = 82.dp)).semantics {
                        contentDescription = if (view.furniture) "Nascondi arredi" else "Mostra arredi"
                    }, icon = if (view.furniture) Icons.Default.Check else null)
            }
            EditorIcon(FrameIcon, "Ripristina vista") { onFrame(view) }
        }
        val spacing = Arrangement.spacedBy(6.dp)
        if (wrap) {
            Column(verticalArrangement = spacing) {
                modes(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = spacing, content = actions)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = spacing) {
                modes(Modifier.weight(1f))
                actions()
            }
        }
    }
}

@Composable
private fun ViewerControls(
    view: View3D, rooms: List<Room3D>, hasFurniture: Boolean, compact: Boolean,
    onFrame: (View3D) -> Unit, onFurniture: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    if (rooms.size > 1) {
        RoomMenu(rooms, view.room) { onFrame(view.copy(room = it)) }
    }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ViewMode3D.entries.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = mode == view.mode,
                onClick = { onFrame(view.copy(mode = mode)) },
                shape = SegmentedButtonDefaults.itemShape(index, ViewMode3D.entries.size),
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.primary,
                    activeContentColor = colors.onPrimary,
                    activeBorderColor = colors.primary,
                    inactiveContainerColor = colors.surfaceContainerHigh,
                    inactiveContentColor = colors.onSurface,
                    inactiveBorderColor = colors.outlineVariant
                )
            ) {
                Text(mode.label,
                    style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (hasFurniture) {
            Row(
                Modifier.heightIn(min = 48.dp).toggleable(view.furniture, role = Role.Switch,
                    onValueChange = onFurniture),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Switch(checked = view.furniture, onCheckedChange = null, colors = SwitchDefaults.colors(
                    uncheckedTrackColor = colors.surfaceVariant, uncheckedThumbColor = colors.onSurfaceVariant))
                Spacer(Modifier.width(8.dp))
                Text("Arredi", style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton({ onFrame(view) }, colors = ButtonDefaults.textButtonColors(
            containerColor = colors.surface, contentColor = colors.primary)) { Text("Ripristina vista") }
    }
    if (!compact) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendItem("Porte", DOOR_3D)
            LegendItem("Finestre", WINDOW_3D)
            Spacer(Modifier.weight(1f))
            Text("Pizzica per zoomare", style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun LegendItem(label: String, color: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).background(Color(color or 0xFF000000.toInt()), CircleShape))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RoomMenu(rooms: List<Room3D>, selected: Int?, choose: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val all = "Tutte le stanze (${rooms.size})"
    val names = remember(rooms) {
        val counts = rooms.groupingBy { it.plan.roomName }.eachCount()
        rooms.mapIndexed { index, room ->
            val name = room.plan.roomName
            if (name.isBlank()) "Stanza ${index + 1}"
            else if (counts[name] == 1) name else "$name · ${index + 1}"
        }
    }
    Box {
        TextButton({ open = true }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(selected?.let { names[it] } ?: all, Modifier.weight(1f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text("Cambia")
        }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 360.dp)) {
            DropdownMenuItem(text = { Text(all) }, onClick = { open = false; choose(null) })
            names.forEachIndexed { index, name ->
                DropdownMenuItem(
                    text = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    onClick = { open = false; choose(index) }
                )
            }
        }
    }
}

@Composable
private fun SceneCanvas(
    renderer: Renderer3D, ready: PreparedScene, view: View3D, rooms: List<Room3D>, modifier: Modifier,
    edit: Edit3D?, touch: Touch3D,
    onAspect: (Float) -> Unit, move: (Float, Float, Float) -> Unit
) {
    var surface by remember { mutableStateOf<GLSurfaceView?>(null) }
    val background = MaterialTheme.colorScheme.surfaceContainer.toArgb()
    val onMove by rememberUpdatedState(move)
    val onTap by rememberUpdatedState { w: Float, h: Float, p: Offset, radius: Float ->
        if (edit != null) touch.tap(edit, ready.scene, view, w, h, p.x, p.y, radius)
    }
    Box(modifier.onSizeChanged { size ->
        if (size.width > 0 && size.height > 0) onAspect(size.width.toFloat() / size.height)
    }) {
        AndroidView(
            factory = { context ->
                GLSurfaceView(context).also { gl ->
                    gl.setEGLContextClientVersion(2)
                    gl.setRenderer(renderer)
                    gl.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    surface = gl
                }
            },
            update = { gl ->
                renderer.frame = ready
                renderer.view = view
                renderer.selection = edit?.batch?.items ?: setOfNotNull(edit?.selected)
                renderer.background = background
                gl.requestRender()
            },
            modifier = Modifier.fillMaxSize().pointerInput(edit != null) {
                if (edit != null) detectTapGestures { point ->
                    onTap(size.width.toFloat(), size.height.toFloat(), point, 10.dp.toPx())
                }
            }.pointerInput(renderer) {
                detectTransformGestures { _, movement, zoom, _ ->
                    onMove(movement.x, movement.y, zoom)
                }
            }
        )
        if (view.mode != ViewMode3D.PERSPECTIVE && view.room == null && rooms.size > 1 && !view.furniture) {
            RoomLabels(ready.scene, view, rooms)
        }
        surface?.let { gl ->
            LifecycleResumeEffect(gl) {
                gl.onResume()
                onPauseOrDispose { gl.onPause() }
            }
        }
    }
}

@Composable
private fun RoomLabels(scene: Scene3D, view: View3D, rooms: List<Room3D>) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(color = Color(0xFF13213B))
    val floors = remember(rooms) { rooms.map { it.placement.bounds(it.plan.geometry) } }
    Canvas(Modifier.fillMaxSize()) {
        val matrix = scene.projection(view, size.width / size.height)
        for ((index, floor) in floors.withIndex()) {
            val width = (floor.width * kotlin.math.abs(matrix[0]) +
                floor.depth * kotlin.math.abs(matrix[4])).toFloat() * size.width / 2
            val height = (floor.width * kotlin.math.abs(matrix[1]) +
                floor.depth * kotlin.math.abs(matrix[5])).toFloat() * size.height / 2
            if (width < 64.dp.toPx() || height < 36.dp.toPx()) continue
            val x = floor.left - scene.center.x + floor.width / 2
            val y = floor.top - scene.center.y + floor.depth / 2
            val cx = (1 + x * matrix[0] + y * matrix[4] + matrix[12]).toFloat() * size.width / 2
            val cy = (1 - x * matrix[1] - y * matrix[5] + scene.middle * matrix[9] - matrix[13])
                .toFloat() * size.height / 2
            val label = measurer.measure(
                rooms[index].plan.roomName.ifBlank { "Stanza ${index + 1}" }, style,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = (width * 0.72f).toInt())
            )
            drawText(label, topLeft = Offset(cx - label.size.width / 2f, cy - label.size.height / 2f))
        }
    }
}
