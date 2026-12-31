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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import java.util.Locale
import kotlin.math.roundToInt
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private const val WALK_ID = "walkId"
private const val WALK_SCOPE = "walkScope"
private const val WALK_BUILDING = "walkBuilding"
private const val WALK_NAME = "walkName"
private const val WIDTH = "measuredWidth"
private const val DEPTH = "measuredDepth"
private fun metres(value: Double) = String.format(Locale.ITALY, "%.2f", value)

@Composable
internal fun MeasureButton(
    target: WalkTarget, saved: (String) -> Unit, enabled: Boolean, fill: (String, String) -> Unit
) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var explain by remember { mutableStateOf(false) }
    val launch = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            data.getStringExtra(WALK_ID)?.let {
                saved(it)
                return@rememberLauncherForActivityResult
            }
            val width = data.getDoubleExtra(WIDTH, 0.0)
            val depth = data.getDoubleExtra(DEPTH, 0.0)
            if (width in 0.5..100.0 && depth in 0.5..100.0) fill(metres(width), metres(depth))
        }
    }
    OutlinedButton({ explain = true }, Modifier.fillMaxWidth(), enabled = enabled) { Text("Misura con AR · sperimentale") }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Segna i quattro angoli a terra") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Per stanze rettangolari con il pavimento visibile. Inizia dalla parete frontale, " +
                    "da sinistra a destra, poi continua in senso orario. Tocca un angolo a terra oppure centralo nel mirino e premi +. " +
                    "Guarda dove cammini e fermati prima di segnare ogni punto.")
                Spacer(Modifier.height(12.dp))
                Text("Dopo la misura puoi continuare con Percorso AR e scattare foto da più posizioni.")
                Spacer(Modifier.height(12.dp))
                Text("La stima può avere errori. " +
                    "Questa funzione usa Google Play Services per AR (ARCore), fornito da Google " +
                    "e soggetto alle sue norme sulla privacy.")
                TextButton({ uri.openUri("https://policies.google.com/privacy") }) { Text("Privacy di Google") }
            }
        },
        confirmButton = { TextButton({
            explain = false
            launch.launch(Intent(context, MeasureActivity::class.java).apply {
                putExtra(WALK_SCOPE, target.scope)
                putExtra(WALK_BUILDING, target.building)
                putExtra(WALK_NAME, target.name)
            })
        }) { Text("Inizia") } },
        dismissButton = { TextButton({ explain = false }) { Text("Annulla") } }
    )
}

private val names = listOf("Davanti a sinistra", "Davanti a destra", "Dietro a destra", "Dietro a sinistra")
private data class MeasureState(
    val count: Int = 0, val ready: Boolean = false, val result: Dimensions? = null,
    val lensHeight: Double? = null, val strict: Dimensions? = null, val look: WalkLook? = null,
    val projection: FloorProjection? = null,
    val drawing: RulerDrawing = RulerDrawing(),
    val message: String = "Muovi lentamente il telefono da un lato all’altro inquadrando il pavimento."
)

private sealed interface Action {
    data class Mark(val aim: Aim, val projection: FloorProjection) : Action
    data object Undo : Action
    data object Reset : Action
    data class Height(val metres: Double?) : Action
    data class Shoot(val id: Int, val index: Int, val room: Dimensions) : Action
}

class MeasureActivity : ComponentActivity(), GLSurfaceView.Renderer {
    private lateinit var preview: GLSurfaceView
    private var state by mutableStateOf(MeasureState())
    private var failure by mutableStateOf<String?>(null)
    private val target by lazy {
        val scope = intent.getStringExtra(WALK_SCOPE)
        val building = intent.getStringExtra(WALK_BUILDING)
        val name = intent.getStringExtra(WALK_NAME)
        if (scope != null && building != null && name != null) WalkTarget(scope, building, name) else null
    }
    private var walkRoom by mutableStateOf<Dimensions?>(null)
    @Volatile private var previewRoom: Dimensions? = null
    private var guided by mutableStateOf(true)
    private var walkTarget: WalkTarget? = null
    private val photos = mutableStateListOf<WalkPhoto>()
    private var shooting by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var walkNotice by mutableStateOf<String?>(null)
    private var shotId = 0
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
    private var lastShotTimestamp = 0L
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
                    Column(Modifier.safeDrawingPadding()) {
                        val s = state
                        val error = failure
                        val haptic = LocalHapticFeedback.current
                        var editHeight by remember { mutableStateOf(false) }
                        var startWalk by remember { mutableStateOf(false) }
                        val walk = walkRoom
                        val guide = remember(photos.toList()) { WalkGuide(photos.map { it.frame }) }
                        if (walk != null) BackHandler { if (!saving) leaveWalk() }
                        var previousCount by remember { mutableIntStateOf(0) }
                        LaunchedEffect(s.count) {
                            if (s.count > previousCount) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            previousCount = s.count
                        }
                        if (error == null) {
                            Column(Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (walk != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Percorso AR · ${photos.size}/$WALK_MAX", Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleMedium)
                                        TextButton({ guided = !guided }, enabled = !shooting && !saving) {
                                            Text(if (guided) "Scatto libero" else "Mostra guida")
                                        }
                                    }
                                    CaptureProgress(photos.size, WALK_MAX)
                                } else Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(if (s.count < 4) "Angolo ${s.count + 1} di 4" else "Misura della stanza",
                                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        Text(names.getOrNull(s.count) ?: "Quattro angoli segnati",
                                            style = MaterialTheme.typography.titleLarge)
                                    }
                                    if (s.count == 0) {
                                        TextButton({ editHeight = true }) {
                                            Text(s.lensHeight?.let { lensMetres(it) } ?: "Altezza lente")
                                        }
                                    }
                                }
                                if (walk == null) CaptureProgress(s.count, 4)
                            }
                            if (editHeight && s.count == 0) {
                                LensHeightDialog(s.lensHeight ?: 1.45, true, { editHeight = false }) {
                                    action.set(Action.Height(it))
                                    editHeight = false
                                }
                            }
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                                if (walk == null) {
                                    RulerOverlay(s.drawing, s.ready, s.projection, mark)
                                    RulerMap(s.drawing.floor, Modifier.align(Alignment.TopEnd).padding(10.dp))
                                }
                                if (walk != null && guided) {
                                    BoxWithConstraints(Modifier.align(Alignment.TopStart)) {
                                        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                                        if (maxWidth >= 200.dp * scale && maxHeight >= 116.dp * scale) {
                                            WalkCompass(guide, s.look, Modifier.padding(8.dp))
                                        }
                                    }
                                }
                                val length = s.drawing.liveLength ?: s.drawing.floor.takeIf { it.size >= 2 }?.let {
                                    it[it.lastIndex - 1].distance(it.last())
                                }
                                if (length != null && s.count < 4) {
                                    Surface(Modifier.align(Alignment.BottomCenter).padding(8.dp),
                                        color = MaterialTheme.colorScheme.inverseSurface, shape = MaterialTheme.shapes.large) {
                                        val label = if (s.drawing.liveLength != null) "Al mirino" else "Ultimo lato"
                                        Text("$label · ${metres(length)} m", Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                                    }
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth().heightIn(max = captureHeight() * 0.8f).verticalScroll(rememberScrollState()).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (walk != null) {
                                WalkControls(walk, error, guide)
                            } else if (error != null) {
                                Text(error, style = MaterialTheme.typography.titleMedium)
                                Text("Puoi inserire le misure a mano.")
                            } else {
                                val result = s.result
                                Text(s.message, style = MaterialTheme.typography.bodyMedium, minLines = 3)
                                val button = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                if (result != null) {
                                    Button({
                                        setResult(RESULT_OK, Intent().putExtra(WIDTH, result.width).putExtra(DEPTH, result.depth))
                                        finish()
                                    }, button) { Text("Usa queste misure") }
                                    if (target != null && s.strict != null) {
                                        OutlinedButton({ startWalk = true }, button) { Text("Continua con Percorso AR") }
                                    } else if (target != null) {
                                        Text("Per Percorso AR segna i quattro angoli in senso orario e verifica il rettangolo.")
                                    }
                                } else if (s.count < 4) {
                                    Button({
                                        s.projection?.let { mark(centreAim, it) }
                                    }, button, enabled = s.ready) { Text("Segna con il mirino") }
                                }
                            }
                            if (walk == null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton({ finish() }) { Text("Indietro") }
                                if (error == null && s.count > 1) TextButton({ action.set(Action.Reset) }) { Text("Azzera") }
                                if (error == null && s.count > 0) TextButton({ action.set(Action.Undo) }) { Text("Annulla punto") }
                            }
                        }
                        val destination = target
                        if (startWalk && destination != null) {
                            WalkIntro(s.strict, destination, { startWalk = false }) { room, destination ->
                                walkTarget = destination
                                previewRoom = room
                                walkRoom = room
                                guided = true
                                startWalk = false
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun WalkIntro(
        room: Dimensions?, destination: WalkTarget, close: () -> Unit, start: (Dimensions, WalkTarget) -> Unit
    ) {
        var name by remember { mutableStateOf(destination.name) }
        val valid = name.isNotBlank() && name.length <= 100 && !name.trim().startsWith("TEST ·")
        AlertDialog(
            onDismissRequest = close,
            title = { Text("Percorso AR") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { name = it }, singleLine = true,
                        label = { Text("Nome della stanza") }, isError = !valid && name.isNotEmpty())
                    if (!valid && name.isNotEmpty()) Text("Usa al massimo 100 caratteri, senza il prefisso TEST ·.")
                    if (room == null) Text("Inquadra di nuovo il pavimento per riprendere il tracciamento.")
                    else Text("Stanza di ${metres(room.width)} × ${metres(room.depth)} m. " +
                        "Prova due giri da 8 foto. Dal primo punto ruota di 45° tra gli scatti. " +
                        "Se hai spazio, spostati di 70–100 cm e ripeti il giro a metà tra le prime direzioni.")
                    Text("Puoi scegliere Scatto libero e salvare da 6 a 16 foto. " +
                        "Servono due posizioni distanti almeno 45 cm.")
                    Text("Guarda dove cammini. Fermati prima di ogni scatto e tieni il telefono verticale.")
                    Text("Evita persone e documenti. Le foto restano in memoria finché salvi la bozza. " +
                        "Per inviarle all’Edge dovrai confermare nell’edificio.")
                }
            },
            confirmButton = {
                TextButton({
                    if (room != null) start(room, destination.copy(name = name.trim()))
                }, enabled = room != null && valid) { Text("Inizia a scattare") }
            },
            dismissButton = { TextButton(close) { Text("Annulla") } }
        )
    }

    private var discardWalk by mutableStateOf(false)

    private fun leaveWalk() {
        if (photos.isEmpty() && !shooting) endWalk() else discardWalk = true
    }

    private fun endWalk() {
        if (failure != null) finish()
        shotId++
        action.set(null)
        shooting = false
        photos.clear()
        walkNotice = null
        discardWalk = false
        previewRoom = null
        walkRoom = null
        walkTarget = null
    }

    @Composable
    private fun WalkControls(room: Dimensions, error: String?, guide: WalkGuide) {
        val haptic = LocalHapticFeedback.current
        val count = photos.size
        LaunchedEffect(count) {
            if (count > 0) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        val look = state.look
        val enough = count >= WALK_MIN && guide.baseline >= WALK_BASELINE
        val busy = shooting || saving
        val hint = when {
            saving -> "Salvataggio sul telefono…"
            shooting -> "Tieni il telefono fermo."
            error != null -> error
            state.strict == null && state.result != null -> "Gli angoli sono cambiati. Torna a inquadrare il pavimento."
            state.strict == null -> state.message
            look == null -> "Punta il telefono verso la stanza."
            count == WALK_MAX && !enough -> "Elimina l’ultima foto e scatta da un’altra posizione."
            count == WALK_MAX -> "Hai raggiunto il limite. Salva la bozza o elimina l’ultima foto."
            guided -> guide.hint(look)
            guide.duplicate(look) -> "Vista simile a una foto già scattata. Prova un altro angolo."
            count == 0 -> "Inquadra un mobile intero. Fermati e scatta."
            guide.baseline < WALK_BASELINE -> "Spostati di almeno mezzo metro. Inquadra gli stessi mobili da un altro angolo."
            count < WALK_MIN -> "Scatta almeno altre ${WALK_MIN - count} foto, anche da altri punti."
            else -> "Puoi salvare o continuare con foto da angoli diversi."
        }
        val status = when {
            error != null -> "AR interrotta"
            state.strict == null || look == null -> "Tracciamento in pausa"
            else -> "Tracciamento attivo · ${look.yaw.roundToInt() % 360}°"
        }
        Text(status, style = MaterialTheme.typography.labelMedium,
            color = if (look != null && error == null) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error)
        Text(hint, style = MaterialTheme.typography.bodyMedium, minLines = 2)
        walkNotice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val button = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        if (count < WALK_MAX && error == null) {
            Button({
                if (shooting || saving) return@Button
                walkNotice = null
                shooting = true
                action.set(Action.Shoot(++shotId, count, room))
            }, button, enabled = !busy && state.strict != null && look != null) { Text("Scatta foto") }
        }
        if (enough) {
            OutlinedButton({ saveWalkDraft(room) }, button, enabled = !busy) {
                Text("Salva $count foto in bozza")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(::leaveWalk, enabled = !busy) { Text("Esci") }
            if (count > 0) TextButton({
                if (shooting || saving || photos.isEmpty()) return@TextButton
                photos.removeAt(photos.lastIndex)
                walkNotice = null
            }, enabled = !busy) { Text("Elimina ultima foto") }
        }
        if (discardWalk) AlertDialog(
            onDismissRequest = { discardWalk = false },
            title = { Text("Abbandonare Percorso AR?") },
            text = { Text("Le foto in memoria saranno eliminate.") },
            confirmButton = { TextButton(::endWalk) { Text("Abbandona") } },
            dismissButton = { TextButton({ discardWalk = false }) { Text("Continua") } }
        )
    }

    private fun saveWalkDraft(room: Dimensions) {
        if (saving || shooting) return
        val destination = walkTarget ?: return
        val batch = photos.toList()
        saving = true
        walkNotice = null
        lifecycleScope.launch {
            try {
                val id = withContext(Dispatchers.IO + NonCancellable) {
                    saveWalk(filesDir, LocalDb.store(application), destination, room, batch)
                }
                setResult(RESULT_OK, Intent().putExtra(WALK_ID, id))
                finish()
            } catch (_: Exception) {
                saving = false
                walkNotice = "Salvataggio non riuscito. Controlla lo spazio libero e riprova."
            }
        }
    }

    private fun captureWalk(input: Action.Shoot, frame: com.google.ar.core.Frame, next: MeasureState) {
        val image = try {
            if (next.strict == null || frame.timestamp <= lastShotTimestamp) null
            else frame.walkImage(input.index, input.room, next.drawing.floor)
        } catch (_: Exception) {
            runOnUiThread { finishShot(input.id, null, "Foto non disponibile. Resta fermo e riprova.") }
            return
        }
        if (image == null) {
            runOnUiThread {
                finishShot(input.id, null, if (next.strict == null) next.message
                    else "Resta nella stanza, tieni il telefono verticale e riprova.")
            }
            return
        }
        lastShotTimestamp = frame.timestamp
        lifecycleScope.launch {
            val photo = withContext(Dispatchers.Default) { runCatching { image.encode() }.getOrNull() }
            finishShot(input.id, photo, "Foto non salvata. Riprova.")
        }
    }

    private fun finishShot(id: Int, photo: WalkPhoto?, error: String) {
        if (id != shotId || !shooting || isFinishing) return
        if (photo != null) {
            val camera = requireNotNull(photo.frame.camera)
            val look = WalkLook(camera.xM, camera.yM, camera.heightM, photo.frame.azimuthDeg, photo.frame.pitchDeg)
            if (WalkGuide(photos.map { it.frame }).duplicate(look)) {
                walkNotice = "Foto salvata. La vista è simile a uno scatto precedente."
            }
            photos.add(photo)
        } else walkNotice = error
        shooting = false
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
            lastShotTimestamp = 0L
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
        if (shooting) {
            shotId++
            shooting = false
            walkNotice = "Scatto interrotto. Riprova."
        }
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
            val input = action.getAndSet(null)
            val next = measure(ar, frame, input)
            if (input is Action.Shoot) captureWalk(input, frame, next)
            if (next != last) {
                last = next
                runOnUiThread { state = next }
            }
        } catch (_: Exception) {
            renderFailed = true
            runOnUiThread {
                shotId++
                shooting = false
                failure = "La misura si è interrotta. Riapri la fotocamera per riprovare."
            }
        }
    }

    private fun measure(ar: Session, frame: com.google.ar.core.Frame, input: Action?): MeasureState {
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
            val look = previewRoom?.let { walkRoom ->
                val pose = FloatArray(16)
                camera.pose.toMatrix(pose, 0)
                walkLook(walkRoom, points, pose)
            }
            return MeasureState(4, result = room, strict = walkDimensions(points), look = look,
                drawing = rulerDrawing(points, null, combined), message = message)
        }
        val cursor = floorPointAt(inverse, centreAim, y)
        val ready = cursor != null && points.none { it.distance(cursor) < .5 }
        val message = when {
            now < until -> notice
            cursor == null -> "Tocca l’angolo a terra oppure punta il mirino più in basso."
            !ready -> "Punto già segnato. Sposta il mirino o tocca il prossimo angolo."
            lensHeight != null -> "Lente a ${lensMetres(requireNotNull(lensHeight))}. Tocca l’angolo a terra o usa il mirino."
            else -> "Fermati e tocca l’angolo a terra oppure centralo nel mirino."
        }
        return MeasureState(points.size, ready, lensHeight = lensHeight,
            projection = FloorProjection(inverse, y, points.size, now),
            drawing = rulerDrawing(points, cursor, combined), message = message)
    }
}
