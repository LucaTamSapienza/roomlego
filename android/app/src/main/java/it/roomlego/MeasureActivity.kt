package it.roomlego

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import android.opengl.Matrix
import android.os.SystemClock
import com.google.ar.core.Pose as ArPose
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private const val WIDTH = "measuredWidth"
private const val DEPTH = "measuredDepth"
private fun metres(value: Double) = String.format(Locale.ITALY, "%.2f", value)

@Composable
internal fun MeasureButton(fill: (String, String) -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var explain by remember { mutableStateOf(false) }
    val launch = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val width = data.getDoubleExtra(WIDTH, 0.0)
            val depth = data.getDoubleExtra(DEPTH, 0.0)
            if (width in 0.5..100.0 && depth in 0.5..100.0) fill(metres(width), metres(depth))
        }
    }
    OutlinedButton({ explain = true }, Modifier.fillMaxWidth()) { Text("Misura con AR · sperimentale") }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Segna i quattro angoli a terra") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Per stanze rettangolari con il pavimento visibile. Inizia dalla parete frontale, " +
                    "da sinistra a destra, poi continua in senso orario. Tocca un angolo a terra oppure centralo nel mirino e premi +. " +
                    "Guarda dove cammini e fermati prima di segnare ogni punto.")
                Spacer(Modifier.height(12.dp))
                Text("RoomLego userà solo le due misure che confermi. La stima può avere errori. " +
                    "Questa funzione usa Google Play Services per AR (ARCore), fornito da Google " +
                    "e soggetto alle sue norme sulla privacy.")
                TextButton({ uri.openUri("https://policies.google.com/privacy") }) { Text("Privacy di Google") }
            }
        },
        confirmButton = { TextButton({
            explain = false
            launch.launch(Intent(context, MeasureActivity::class.java))
        }) { Text("Inizia") } },
        dismissButton = { TextButton({ explain = false }) { Text("Annulla") } }
    )
}

private val names = listOf("Davanti a sinistra", "Davanti a destra", "Dietro a destra", "Dietro a sinistra")
private data class MeasureState(
    val count: Int = 0, val ready: Boolean = false, val result: Dimensions? = null,
    val offerHeight: Boolean = false,
    val drawing: RulerDrawing = RulerDrawing(),
    val message: String = "Muovi lentamente il telefono da un lato all’altro inquadrando il pavimento."
)

private sealed interface Action {
    data class Mark(val aim: Aim) : Action
    data object Undo : Action
    data object Reset : Action
    data object Height : Action
}

class MeasureActivity : ComponentActivity(), GLSurfaceView.Renderer {
    private lateinit var preview: GLSurfaceView
    private var state by mutableStateOf(MeasureState())
    private var failure by mutableStateOf<String?>(null)
    private var installationRequested = false
    private var permissionRequested = false
    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) failure = "Per la misura serve il permesso fotocamera."
        else if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) startSession()
    }

    private var session: Session? = null
    @Volatile private var running = false
    @Volatile private var rebind = true
    private val action = AtomicReference<Action?>()
    // Only the GL thread touches these while the session is running.
    private val anchors = mutableListOf<Anchor>()
    private var camera: MeasureCamera? = null
    private var width = 0
    private var height = 0
    private var last = MeasureState()
    private var renderFailed = false
    private var byHeight = false
    private var notice = ""
    private var until = 0L
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val combined = FloatArray(16)
    private val inverse = FloatArray(16)
    private val mark: (Aim) -> Unit = { aim -> action.compareAndSet(null, Action.Mark(aim)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(this@MeasureActivity)
            keepScreenOn = true
        }
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding()) {
                        val s = state
                        val error = failure
                        if (error == null) {
                            Text(names.getOrNull(s.count)?.let { "${s.count + 1} di 4 · $it" } ?: "Quattro angoli segnati",
                                Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                                RulerOverlay(s.drawing, s.ready, mark)
                                RulerMap(s.drawing.floor, Modifier.align(Alignment.TopEnd).padding(10.dp))
                                val length = s.drawing.liveLength ?: s.drawing.floor.takeIf { it.size >= 2 }?.let {
                                    it[it.lastIndex-1].distance(it.last())
                                }
                                if (length != null && s.count < 4) {
                                    Surface(Modifier.align(Alignment.BottomCenter).padding(8.dp),
                                        color = MaterialTheme.colorScheme.inverseSurface, shape = MaterialTheme.shapes.large) {
                                        Text((if (s.drawing.liveLength != null) "Al mirino" else "Ultimo lato") + " · ${metres(length)} m",
                                            Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                                    }
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth().weight(0.64f).verticalScroll(rememberScrollState()).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (error != null) {
                                Text(error, style = MaterialTheme.typography.titleMedium)
                                Text("Puoi inserire le misure a mano.")
                            } else {
                                Text(s.message)
                                val result = s.result
                                if (result != null) {
                                    Button({
                                        setResult(RESULT_OK, Intent().putExtra(WIDTH, result.width).putExtra(DEPTH, result.depth))
                                        finish()
                                    }, Modifier.fillMaxWidth()) { Text("Usa queste misure") }
                                } else if (s.count < 4) {
                                    Button({ mark(centreAim) }, Modifier.fillMaxWidth(), enabled = s.ready) {
                                        Text("＋  Segna angolo ${s.count + 1}")
                                    }
                                    if (s.count == 0 && s.offerHeight) {
                                        TextButton({ action.set(Action.Height) }) {
                                            Text("Usa altezza stimata della lente · 1,45 m")
                                        }
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton({ finish() }) { Text("Torna indietro") }
                                if (error == null && s.count > 1) TextButton({ action.set(Action.Reset) }) { Text("Azzera") }
                                if (error == null && s.count > 0) TextButton({ action.set(Action.Undo) }) { Text("Annulla punto") }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        preview.onResume()
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startSession()
        else if (!permissionRequested) {
            permissionRequested = true
            requestCamera.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startSession() {
        if (running || failure != null) return
        try {
            if (session == null) {
                val status = ArCoreApk.getInstance().requestInstall(this, !installationRequested)
                if (status == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    installationRequested = true
                    return
                }
                val ar = Session(this)
                session = ar
                ar.configure(Config(ar).apply {
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    focusMode = Config.FocusMode.AUTO
                })
            }
            session!!.resume()
            rebind = true
            running = true
        } catch (_: Exception) {
            failure = "Impossibile avviare ARCore. Verifica Google Play Services per AR e la fotocamera."
        }
    }

    override fun onPause() {
        val active = running
        running = false
        preview.onPause()
        action.set(null)
        if (active) session?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        anchors.forEach { it.detach() }
        session?.let { ar -> Thread { ar.close() }.start() }
        super.onDestroy()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        camera = runCatching { MeasureCamera() }.getOrNull()
        rebind = true
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w
        height = h
        GLES20.glViewport(0, 0, w, h)
        rebind = true
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!running || renderFailed) return
        try {
            val ar = session ?: return
            val previewCamera = checkNotNull(camera)
            if (rebind) {
                ar.setCameraTextureName(previewCamera.texture)
                ar.setDisplayGeometry(preview.display.rotation, width, height)
                rebind = false
            }
            val frame = ar.update()
            if (frame.timestamp == 0L) return
            previewCamera.draw(frame)
            val next = measure(ar, frame)
            if (next != last) {
                last = next
                runOnUiThread { state = next }
            }
        } catch (_: Exception) {
            renderFailed = true
            runOnUiThread { failure = "La misura si è interrotta. Riapri la fotocamera per riprovare." }
        }
    }

    private fun measure(ar: Session, frame: com.google.ar.core.Frame): MeasureState {
        val input = action.getAndSet(null)
        if (input == Action.Reset) {
            anchors.forEach { it.detach() }
            anchors.clear()
            byHeight = false
        }
        if (input == Action.Undo && anchors.isNotEmpty()) {
            anchors.removeAt(anchors.lastIndex).detach()
            if (anchors.isEmpty()) byHeight = false
        }
        if (input != null) until = 0
        val camera = frame.camera
        if (camera.trackingState != TrackingState.TRACKING ||
            anchors.any { it.trackingState != TrackingState.TRACKING }) {
            val hint = when (camera.trackingFailureReason) {
                TrackingFailureReason.INSUFFICIENT_LIGHT -> "Aumenta la luce e lascia libera la fotocamera."
                TrackingFailureReason.EXCESSIVE_MOTION -> "Rallenta. Tieni il telefono fermo per un momento."
                TrackingFailureReason.INSUFFICIENT_FEATURES -> "Cerca una zona del pavimento con dettagli visibili."
                TrackingFailureReason.CAMERA_UNAVAILABLE -> "Fotocamera occupata. Chiudi le altre app e riprova."
                else -> if (anchors.isEmpty()) MeasureState().message
                    else "Tracciamento perso. Inquadra di nuovo il pavimento già visto."
            }
            return MeasureState(anchors.size, message = hint)
        }
        camera.getProjectionMatrix(projection, 0, .03f, 60f)
        camera.getViewMatrix(view, 0)
        Matrix.multiplyMM(combined, 0, projection, 0, view, 0)
        if (!Matrix.invertM(inverse, 0, combined, 0)) return MeasureState(anchors.size)
        fun positions() = anchors.map { a ->
            val p = a.pose
            FloorPoint(p.tx().toDouble(), p.ty().toDouble(), p.tz().toDouble())
        }
        var points = positions()
        val cameraY = camera.pose.ty().toDouble()
        val floor = if (points.isEmpty()) ar.getAllTrackables(Plane::class.java)
            .filter { it.type == Plane.Type.HORIZONTAL_UPWARD_FACING && it.subsumedBy == null &&
                it.trackingState == TrackingState.TRACKING && cameraY - it.centerPose.ty() in .75..2.35 }
            .minByOrNull { it.centerPose.ty() } else null
        if (input == Action.Height && points.isEmpty()) byHeight = true
        if (points.isEmpty() && floor != null) byHeight = false
        val y = when {
            points.isNotEmpty() -> points.map { it.y }.average()
            floor != null -> floor.centerPose.ty().toDouble()
            byHeight -> cameraY - 1.45
            else -> return MeasureState(offerHeight = true,
                message = "Inquadra un tratto di pavimento con dettagli e spostati di lato. Se non lo rileva puoi stimare l’altezza.")
        }
        val now = SystemClock.elapsedRealtime()
        if (input is Action.Mark && points.size < 4) {
            val p = floorPointAt(inverse, input.aim, y)
            val warning = when {
                p == null -> "Punta più in basso o avvicinati all’angolo."
                points.any { p.distance(it) < .5 } -> "Punto troppo vicino a un angolo già segnato."
                else -> null
            }
            if (warning != null) {
                notice = warning
                until = now + 1900
            } else if (p != null) {
                val pose = ArPose.makeTranslation(p.x.toFloat(), p.y.toFloat(), p.z.toFloat())
                anchors.add(ar.createAnchor(pose))
                points = positions()
            }
        }
        if (points.size == 4) {
            val strict = floorDimensions(points)
            val room = strict ?: approximateRoom(points)
            val message = if (room == null) {
                "Gli angoli non chiudono una stanza rettangolare. Verifica l’ordine o annulla l’ultimo punto."
            } else {
                val intro = if (strict == null || byHeight) "Stima indicativa · controlla i lati" else "Stima dei lati opposti"
                "$intro · ${metres(room.width)} × ${metres(room.depth)} m"
            }
            return MeasureState(4, result = room, drawing = rulerDrawing(points, null, combined), message = message)
        }
        val cursor = floorPointAt(inverse, centreAim, y)
        val ready = cursor != null && points.none { it.distance(cursor) < .5 }
        val message = when {
            now < until -> notice
            cursor == null -> "Tocca l’angolo a terra oppure punta il mirino più in basso."
            !ready -> "Punto già segnato. Sposta il mirino o tocca il prossimo angolo."
            byHeight -> "Stima con lente a 1,45 m. Tocca l’angolo a terra o usa il mirino."
            else -> "Tocca l’angolo a terra o centralo nel mirino e premi ＋. Fermati prima di segnare."
        }
        return MeasureState(points.size, ready, drawing = rulerDrawing(points, cursor, combined), message = message)
    }
}
