package it.roomlego

import android.opengl.GLSurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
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
    EditorView3D(placements, plans, title, edit, true, compact = false)
}

@Composable
internal fun EditorView3D(
    placements: List<Placement>, plans: List<Floorplan>, title: String, edit: Edit3D?,
    showButton: Boolean, compact: Boolean = true
) {
    val rooms = remember(placements, plans) { rooms3D(placements, plans) }
    var snapshot by remember { mutableStateOf<List<Room3D>?>(null) }
    val focus = LocalFocusManager.current
    if (showButton && rooms.isNotEmpty()) {
        val show = {
            focus.clearFocus()
            snapshot = rooms
        }
        if (compact) {
            CasaCircle("Vista 3D", CubeIcon, show)
        } else if (edit != null) {
            EditorAction("Vista 3D", show, Modifier.fillMaxWidth(), icon = CubeIcon)
        } else {
            FilledTonalButton(show, Modifier.fillMaxWidth(), contentPadding = PaddingValues(4.dp)) { Text("Vista 3D") }
        }
    }
    snapshot?.let { selected ->
        ViewerDialog(if (edit == null) selected else rooms, title, edit) { snapshot = null }
    }
}

@Composable
internal fun ViewerDialog(rooms: List<Room3D>, title: String, edit: Edit3D?, close: () -> Unit) {
    EditorWindow(close = { if (edit?.batch?.items != null) edit.batch.finish() else close() }) {
        Viewer3D(rooms, title, edit, null, close)
    }
}

internal enum class RoomTool { PLAN, FURNITURE, OPENINGS }

@Composable
internal fun Viewer3D(
    rooms: List<Room3D>, title: String, edit: Edit3D?, openTool: ((RoomTool) -> Unit)?, close: () -> Unit
) {
    var failed by remember { mutableStateOf(false) }
    val renderer = remember { Renderer3D { failed = true } }
    val prepared by produceState<PreparedScene?>(null, rooms) {
        value = withContext(Dispatchers.Default) { PreparedScene(buildScene3D(rooms)) }
    }
    val ready = prepared
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.safeDrawingPadding()) {
            if (failed || ready == null) {
                EditorHeader(title, "3D", "Chiudi vista 3D", close, close = true) {}
            }
            when {
                failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Vista 3D non disponibile su questo dispositivo.", Modifier.padding(24.dp))
                }
                ready == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                else -> ViewerBoard(renderer, ready, rooms, edit, title, openTool, close)
            }
        }
    }
}

@Composable
private fun ColumnScope.ViewerBoard(
    renderer: Renderer3D, ready: PreparedScene, rooms: List<Room3D>, edit: Edit3D?, title: String,
    openTool: ((RoomTool) -> Unit)?, close: () -> Unit
) {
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

    val current = selected.singleOrNull()?.plan
    val area = selected.sumOf { it.plan.geometry.areaM2 }
    val dimensions = current?.geometry?.let { "${field(it.widthM)} × ${field(it.depthM)} m" }
        ?: "${selected.size} stanze"
    val leave = { if (edit != null && multiple) edit.batch.finish() else close() }
    val toPlan = { if (openTool != null) openTool(RoomTool.PLAN) else close() }
    val target = edit?.selected
    val header = when {
        multiple -> "${edit?.batch?.items?.size} selezionati"
        target is PlanElement.Item -> edit.plan.item(target).name
        target is PlanElement.Aperture -> edit.plan.opening(target).kind.label
        target is PlanElement.Wall -> edit.plan.label(target)
        else -> current?.roomName ?: title
    }
    val overlap = remember(edit?.plan, target) {
        (target as? PlanElement.Item)?.let { edit?.plan?.overlap3D(it) }
    }
    val detail = touch.error ?: edit?.message ?: when {
        multiple -> "Tocca gli elementi da selezionare"
        overlap != null -> "Sovrapposizione con ${overlap.name}"
        target is PlanElement.Item -> edit.plan.item(target).let { "${number(it.wM)} × ${number(it.dM)} m" }
        target is PlanElement.Aperture -> "Larghezza ${number(edit.plan.opening(target).widthM)} m"
        target is PlanElement.Wall -> "${number(edit.plan.geometry.length(target.id))} m"
        edit?.dirty == true -> "Da salvare · ${field(area)} m²"
        else -> "${areaLabel(area)} · $dimensions"
    }
    fun toggleFurniture() {
        if (view.furniture && target is PlanElement.Item) edit?.select(null)
        view = view.copy(furniture = !view.furniture)
    }
    CasaSheet(middle = 306.dp, background = {
        // The GL surface covers the entire board, including both rows of floating controls.
        Box(Modifier.fillMaxSize().background(editorPaper)) {
            SceneCanvas(renderer, ready, view, rooms, Modifier.fillMaxSize(),
                edit, touch, onAspect = { ratio ->
                    val initial = aspect == 0f
                    aspect = ratio
                    if (initial) frame(view)
                }) { dx, dy, zoom -> view = view.move(dx, dy, zoom) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                CasaCircle("Indietro", Icons.AutoMirrored.Filled.ArrowBack, leave)
                CasaModes(true, toPlan, { frame(view.copy(mode = ViewMode3D.PERSPECTIVE)) })
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (hasFurniture && !multiple) {
                    EditorPill("Arredi", EyeIcon, active = !view.furniture, action = ::toggleFurniture)
                } else if (edit != null) {
                    EditorPill("Elenco", Icons.AutoMirrored.Filled.List, action = edit.list)
                } else Spacer(Modifier.width(1.dp))
                CasaCircle("Ripristina vista", RotateIcon, { frame(view) })
            }
        }
    }, header = {
        SheetHeading(header, detail, touch.error != null || overlap != null) {
            if (target != null) SheetIcon("Deseleziona", Icons.Default.Close) { edit?.select(null) }
            EditorMenu("Opzioni vista 3D", sheet = true) { dismiss ->
                if (edit != null && !multiple) {
                    EditorMenuItem("Annulla ultima modifica", dismiss, edit.enabled && edit.canUndo, action = edit.undo)
                    EditorMenuItem("Salva bozza", dismiss, edit.enabled && edit.dirty, action = edit.save)
                    EditorMenuItem("Aggiungi", dismiss, edit.enabled, action = edit.add)
                    EditorMenuItem("Elenco", dismiss, action = edit.list)
                    if (target is PlanElement.Item || target is PlanElement.Aperture) {
                        EditorMenuItem("Misure", dismiss, edit.enabled, action = edit.modify)
                        EditorMenuItem("Elimina", dismiss, edit.enabled, destructive = true, action = edit.delete)
                    }
                    if (edit.plan.furniture.isNotEmpty() || edit.plan.openings.isNotEmpty()) {
                        EditorMenuItem("Seleziona più elementi", dismiss, edit.enabled, action = edit.batch.begin)
                    }
                }
                for (mode in ViewMode3D.entries) {
                    if (mode != view.mode) EditorMenuItem(mode.label, dismiss) { frame(view.copy(mode = mode)) }
                }
                EditorMenuItem("Ripristina vista", dismiss) { frame(view) }
                if (hasFurniture && !multiple) {
                    EditorMenuItem(if (view.furniture) "Nascondi arredi" else "Mostra arredi", dismiss, action = ::toggleFurniture)
                }
                HorizontalDivider()
                LegendItem("Porte", DOOR_3D)
                LegendItem("Finestre", WINDOW_3D)
                Text("Pizzica per ingrandire", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }, actions = {
        when {
            edit != null && multiple -> CasaButton("Fine", edit.batch.finish, Modifier.weight(1f), icon = Icons.Default.Check)
            edit != null && target != null -> CasaButton("Fine", { edit.select(null) }, Modifier.weight(1f), icon = Icons.Default.Check)
            edit != null -> CasaButton("Modifica stanza", toPlan, Modifier.weight(1f), icon = PencilIcon)
            else -> CasaButton("Torna alla pianta", toPlan, Modifier.weight(1f), icon = PlanIcon)
        }
    }, content = {
        if (edit != null && (target != null || multiple)) {
            EditControls(edit, touch)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EditorTile("Pianta", PlanIcon, active = view.mode == ViewMode3D.TOP && view.furniture) {
                    if (openTool != null) openTool(RoomTool.PLAN)
                    else frame(view.copy(mode = ViewMode3D.TOP, furniture = true))
                }
                EditorTile("Arredi", SofaIcon, hasFurniture) {
                    if (openTool != null) openTool(RoomTool.FURNITURE)
                    else frame(view.copy(mode = ViewMode3D.PERSPECTIVE, furniture = true))
                }
                EditorTile("Aperture", DoorIcon, active = openTool == null && !view.furniture) {
                    if (openTool != null) openTool(RoomTool.OPENINGS)
                    else frame(view.copy(mode = ViewMode3D.TOP, furniture = false))
                }
            }
            HorizontalDivider(Modifier.padding(top = 7.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f))
            if (rooms.size > 1) RoomMenu(rooms, view.room) { frame(view.copy(room = it)) }
        }
    })
}

@Composable
private fun LegendItem(label: String, color: Int) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).background(Color(color or 0xFF000000.toInt()), CircleShape))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RoomMenu(rooms: List<Room3D>, selected: Int?, choose: (Int?) -> Unit) {
    val all = "Tutte le stanze (${rooms.size})"
    val names = remember(rooms) {
        val counts = rooms.groupingBy { it.plan.roomName }.eachCount()
        rooms.mapIndexed { index, room ->
            val name = room.plan.roomName
            if (name.isBlank()) "Stanza ${index + 1}"
            else if (counts[name] == 1) name else "$name · ${index + 1}"
        }
    }
    EditorChoice(selected?.let { names[it] } ?: all, listOf(all) + names) {
        choose(if (it == 0) null else it - 1)
    }
}

@Composable
private fun SceneCanvas(
    renderer: Renderer3D, ready: PreparedScene, view: View3D, rooms: List<Room3D>, modifier: Modifier,
    edit: Edit3D?, touch: Touch3D,
    onAspect: (Float) -> Unit, move: (Float, Float, Float) -> Unit
) {
    var surface by remember { mutableStateOf<GLSurfaceView?>(null) }
    val background = editorPaper.toArgb()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val grid = with(density) { 17.dp.toPx() }
    val controls = with(density) { 128.dp.toPx() }
    val onMove by rememberUpdatedState(move)
    val onTap by rememberUpdatedState { w: Float, h: Float, p: Offset, radius: Float ->
        if (edit != null) touch.tap(edit, ready.scene, view, w, h, p.x, p.y, radius)
    }
    Box(modifier.onSizeChanged { size ->
        // Keep the familiar initial orientation using the space between the floating controls.
        if (size.width > 0 && size.height > 0) onAspect(size.width / (size.height - controls).coerceAtLeast(1f))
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
                renderer.gridStep = grid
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
    val style = MaterialTheme.typography.labelMedium.copy(color = Color.Black)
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
            val origin = Offset(cx - label.size.width / 2f, cy - label.size.height / 2f)
            val pad = Offset(8.dp.toPx(), 5.dp.toPx())
            drawRoundRect(Color.White, origin - pad,
                androidx.compose.ui.geometry.Size(label.size.width + 2 * pad.x, label.size.height + 2 * pad.y),
                androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
            drawText(label, topLeft = origin)
        }
    }
}
