package it.roomlego

import android.opengl.GLSurfaceView
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun View3DButton(placements: List<Placement>, plans: List<Floorplan>, title: String) {
    val rooms = remember(placements, plans) { rooms3D(placements, plans) }
    var snapshot by remember { mutableStateOf<List<Room3D>?>(null) }
    val focus = LocalFocusManager.current
    if (rooms.isNotEmpty()) {
        OutlinedButton({
            focus.clearFocus()
            snapshot = rooms
        }, Modifier.fillMaxWidth()) { Text("Vista 3D") }
    }
    snapshot?.let { selected ->
        Dialog(
            onDismissRequest = { snapshot = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Viewer3D(selected, title) { snapshot = null }
        }
    }
}

@Composable
private fun Viewer3D(rooms: List<Room3D>, title: String, close: () -> Unit) {
    var failed by remember { mutableStateOf(false) }
    val renderer by produceState<Renderer3D?>(null, rooms) {
        value = withContext(Dispatchers.Default) {
            Renderer3D(buildScene3D(rooms)) { failed = true }
        }
    }
    var camera by remember { mutableStateOf(Orbit3D()) }
    Surface(Modifier.fillMaxSize(), color = Color(0xFF17292E), contentColor = Color.White) {
        Column(Modifier.safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(close) { Text("‹ Chiudi", color = Color.White) }
                Text(title, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                TextButton({ camera = Orbit3D() }) { Text("Ripristina", color = Color.White) }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val ready = renderer
                when {
                    failed -> Text("Vista 3D non disponibile su questo dispositivo.")
                    ready == null -> CircularProgressIndicator(color = Color.White)
                    else -> {
                        var surface by remember { mutableStateOf<GLSurfaceView?>(null) }
                        AndroidView(
                            factory = { context ->
                                GLSurfaceView(context).also { view ->
                                    view.setEGLContextClientVersion(2)
                                    view.setRenderer(ready)
                                    view.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                                    surface = view
                                }
                            },
                            update = { view ->
                                ready.orbit = camera
                                view.requestRender()
                            },
                            modifier = Modifier.fillMaxSize().pointerInput(ready) {
                                detectTransformGestures { _, movement, zoom, _ ->
                                    camera = camera.move(movement.x, movement.y, zoom)
                                }
                            }
                        )
                        surface?.let { view ->
                            LifecycleResumeEffect(view) {
                                view.onResume()
                                onPauseOrDispose { view.onPause() }
                            }
                        }
                    }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("Trascina per ruotare e inclinare · Pizzica per zoomare",
                    style = MaterialTheme.typography.bodyMedium)
                Text("Altezze convenzionali per pareti, aperture e arredi. Porte in verde, finestre in azzurro.",
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFFB7CFD1))
            }
        }
    }
}
