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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
    val colors = MaterialTheme.colorScheme
    Button(
        { explain = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.onSurface.copy(alpha = .07f), contentColor = colors.onSurface
        )
    ) {
        Icon(scanRulerIcon, null)
        Spacer(Modifier.width(10.dp))
        Text("Misura con il telefono", style = MaterialTheme.typography.titleMedium)
    }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Segna i quattro angoli") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Per stanze rettangolari. Inizia davanti a sinistra e procedi in senso orario.")
                Spacer(Modifier.height(12.dp))
                Text("Guarda dove cammini. Da fermo, tocca l’angolo a terra o centralo nel mirino.")
                Spacer(Modifier.height(12.dp))
                Text("La stima può essere imprecisa. RoomLego usa solo le misure che confermi.")
                Spacer(Modifier.height(12.dp))
                Text("La funzione sperimentale usa Google Play Services per AR (ARCore) ed è soggetta alle norme sulla privacy di Google.")
                TextButton({ uri.openUri("https://policies.google.com/privacy") }) { Text("Privacy di Google") }
            }
        },
        confirmButton = { Button({
            explain = false
            launch.launch(Intent(context, MeasureActivity::class.java))
        }) { Text("Inizia") } },
        dismissButton = { TextButton({ explain = false }) { Text("Annulla") } }
    )
}

private val names = listOf("Davanti a sinistra", "Davanti a destra", "Dietro a destra", "Dietro a sinistra")
private data class MeasureState(
    val count: Int = 0, val ready: Boolean = false, val result: Dimensions? = null,
    val lensHeight: Double? = null,
    val projection: FloorProjection? = null,
    val drawing: RulerDrawing = RulerDrawing(),
    val message: String = "Muovi lentamente il telefono da un lato all’altro inquadrando il pavimento."
)

private sealed interface Action {
    data class Mark(val aim: Aim, val projection: FloorProjection) : Action
    data object Undo : Action
    data object Reset : Action
    data class Height(val metres: Double?) : Action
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
    private var lensHeight: Double? = null
    private var notice = ""
    private var until = 0L
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val combined = FloatArray(16)
    private val inverse = FloatArray(16)
    private val mark: (Aim, FloorProjection) -> Unit = { aim, frame ->
        action.compareAndSet(null, Action.Mark(aim, frame))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(this@MeasureActivity)
            keepScreenOn = true
        }
        setContent {
            RoomLegoTheme { _, _ ->
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                        val s = state
                        val error = failure
                        val haptic = LocalHapticFeedback.current
                        var editHeight by remember { mutableStateOf(false) }
                        var previousCount by remember { mutableIntStateOf(0) }
                        LaunchedEffect(s.count) {
                            if (s.count > previousCount) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            previousCount = s.count
                        }
                        var reset by remember { mutableStateOf(false) }
                        val undo = { action.set(Action.Undo) }
                        val result = s.result
                        val title = when {
                            error != null -> "Misura non disponibile"
                            s.count == 4 -> "Misure della stanza"
                            s.count == 0 -> "Segna il primo angolo"
                            else -> "Segna il prossimo angolo"
                        }
                        CasaSheet(
                            middle = 250.dp, collapsed = 168.dp,
                            background = {
                                if (error == null) {
                                    AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                                    ScanShade()
                                    RulerOverlay(s.drawing, s.ready, s.projection, mark)
                                    if (s.drawing.points.any { it == null }) {
                                        RulerMap(s.drawing.floor,
                                            Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 16.dp))
                                    }
                                }
                                ScanToolbar("${s.count} di 4 punti", { finish() }) {
                                    if (s.count == 0 || error != null) {
                                        ScanMenu("Opzioni di misura", enabled = error == null) { dismiss ->
                                            val height = s.lensHeight?.let { " · ${lensMetres(it)}" }.orEmpty()
                                            EditorMenuItem("Altezza della lente$height", dismiss) { editHeight = true }
                                        }
                                    } else {
                                        CasaCircle("Annulla ultimo punto", scanUndoIcon, undo)
                                    }
                                }
                            },
                            header = {
                                CaptureHeading(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            },
                            actions = {
                                if (error != null) {
                                    CasaButton("Inserisci le misure a mano", { finish() }, Modifier.weight(1f))
                                } else {
                                    if (s.count > 0) CasaCircle("Annulla ultimo punto", scanUndoIcon, undo)
                                    when {
                                        result != null -> CasaButton("Usa misure", {
                                            setResult(RESULT_OK, Intent().putExtra(WIDTH, result.width)
                                                .putExtra(DEPTH, result.depth))
                                            finish()
                                        }, Modifier.weight(1f), icon = Icons.Default.Check)
                                        s.count < 4 -> CasaButton("Segna punto", {
                                            s.projection?.let { mark(centreAim, it) }
                                        }, Modifier.weight(1f), enabled = s.ready, icon = Icons.Default.Add)
                                        else -> CasaButton("Azzera misure", { reset = true }, Modifier.weight(1f))
                                    }
                                }
                            }
                        ) {
                            val colors = MaterialTheme.colorScheme
                            if (error != null) {
                                Text(error, style = MaterialTheme.typography.bodyLarge, color = colors.error)
                            } else {
                                Text(s.message, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                                CaptureProgress(s.count, 4)
                                val length = s.drawing.liveLength ?: s.drawing.floor.takeIf { it.size >= 2 }?.let {
                                    it[it.lastIndex - 1].distance(it.last())
                                }
                                Row(Modifier.fillMaxWidth().padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween) {
                                    val next = names.getOrNull(s.count) ?: "Stima"
                                    Text(next, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    if (result != null) {
                                        Text("${number(result.width * result.depth)} m²",
                                            style = MaterialTheme.typography.bodySmall)
                                    } else if (length != null && s.count < 4) {
                                        val label = if (s.drawing.liveLength != null) "Al mirino" else "Ultimo lato"
                                        Text("$label · ${metres(length)} m", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (s.count > 1 && (s.count < 4 || result != null)) {
                                    TextButton({ reset = true }, contentPadding = PaddingValues(0.dp)) {
                                        Text("Azzera misure")
                                    }
                                }
                            }
                        }
                        if (reset) {
                            AlertDialog(
                                onDismissRequest = { reset = false },
                                title = { Text("Azzera misure") },
                                text = { Text("Perderai i ${s.count} punti segnati e dovrai ricominciare.") },
                                confirmButton = {
                                    TextButton({ reset = false; action.set(Action.Reset) }) {
                                        Text("Azzera", color = MaterialTheme.colorScheme.error)
                                    }
                                },
                                dismissButton = { TextButton({ reset = false }) { Text("Annulla") } }
                            )
                        }
                        if (editHeight && s.count == 0) {
                            LensHeightDialog(s.lensHeight ?: 1.45, true, { editHeight = false }) {
                                action.set(Action.Height(it))
                                editHeight = false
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
            lensHeight = null
        }
        if (input == Action.Undo && anchors.isNotEmpty()) {
            anchors.removeAt(anchors.lastIndex).detach()
        }
        if (input is Action.Height && anchors.isEmpty()) lensHeight = input.metres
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
            return MeasureState(anchors.size, lensHeight = lensHeight, message = hint)
        }
        camera.getProjectionMatrix(projection, 0, .03f, 60f)
        camera.getViewMatrix(view, 0)
        Matrix.multiplyMM(combined, 0, projection, 0, view, 0)
        if (!Matrix.invertM(inverse, 0, combined, 0)) return MeasureState(anchors.size, lensHeight = lensHeight)
        fun positions() = anchors.map { a ->
            val p = a.pose
            FloorPoint(p.tx().toDouble(), p.ty().toDouble(), p.tz().toDouble())
        }
        var points = positions()
        val cameraY = camera.pose.ty().toDouble()
        val floor = if (points.isEmpty() && lensHeight == null) ar.getAllTrackables(Plane::class.java)
            .filter { it.type == Plane.Type.HORIZONTAL_UPWARD_FACING && it.subsumedBy == null &&
                it.trackingState == TrackingState.TRACKING && cameraY - it.centerPose.ty() in .75..2.35 }
            .minByOrNull { it.centerPose.ty() } else null
        val y = when {
            points.isNotEmpty() -> points.map { it.y }.average()
            floor != null -> floor.centerPose.ty().toDouble()
            lensHeight != null -> cameraY - requireNotNull(lensHeight)
            else -> return MeasureState(
                message = "Spostati di lato per rilevare il pavimento oppure inserisci l’altezza della lente.")
        }
        val now = SystemClock.elapsedRealtime()
        if (input is Action.Mark && points.size < 4) {
            val p = input.projection.point(input.aim, points.size, now)
            val warning = when {
                p == null -> "Tieni fermo il telefono e tocca di nuovo l’angolo a terra."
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
                val intro = if (strict == null || lensHeight != null) "Stima indicativa" else "Media dei lati opposti"
                "$intro\n${metres(room.width)} m di larghezza · ${metres(room.depth)} m di profondità"
            }
            return MeasureState(4, result = room, drawing = rulerDrawing(points, null, combined), message = message)
        }
        val cursor = floorPointAt(inverse, centreAim, y)
        val ready = cursor != null && points.none { it.distance(cursor) < .5 }
        val message = when {
            now < until -> notice
            cursor == null -> "Tocca l’angolo a terra oppure punta il mirino più in basso."
            !ready -> "Punto già segnato. Sposta il mirino o tocca il prossimo angolo."
            lensHeight != null -> "Lente a ${lensMetres(requireNotNull(lensHeight))}. Tocca l’angolo a terra o usa il mirino."
            else -> "Mira al punto in cui la parete tocca il pavimento. Da fermo, tocca l’angolo o usa il mirino."
        }
        return MeasureState(points.size, ready, lensHeight = lensHeight,
            projection = FloorProjection(inverse, y, points.size, now),
            drawing = rulerDrawing(points, cursor, combined), message = message)
    }
}
