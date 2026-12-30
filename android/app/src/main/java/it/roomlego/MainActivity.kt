package it.roomlego

import android.Manifest
import java.io.IOException
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity(), SensorEventListener {
    private val callbacks by lazy { ContextCompat.getMainExecutor(this) }
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val rotation by lazy { sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    private val matrix = FloatArray(9)
    private var sampleTime = 0L
    private var sensorReady by mutableStateOf(false)
    private var pose by mutableStateOf<Pose?>(null)
    private val model by viewModels<RoomModel>()
    private val burst get() = model.state.value.burst
    private var capture by mutableStateOf<ImageCapture?>(null)
    private var field by mutableStateOf<CaptureField?>(null)
    private var busy by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var provider: ProcessCameraProvider? = null
    private lateinit var preview: PreviewView

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) bindCamera()
        else error = "Consenti l’accesso alla fotocamera nelle impostazioni di RoomLego e riprova."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        preview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
        setContent {
            val ui by model.state.collectAsStateWithLifecycle()
            RoomLegoScreen(ui, model, busy) {
                val session = ui.burst!!
                DisposableEffect(session) {
                    bindCamera()
                    onDispose {
                        provider?.unbindAll()
                        capture = null
                        field = null
                        error = null
                    }
                }
                CaptureScreen(session, preview, pose, field, sensorReady, capture != null,
                    busy || ui.busy, error, ::bindCamera, ::shoot, ui.reference, ui.review,
                    ::align, model::repeatShot, model::accept, ::measureClosure, { model.closeTurn(null) })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        sensorReady = rotation?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        } ?: false
    }

    override fun onPause() {
        sensors.unregisterListener(this)
        pose = null
        super.onPause()
    }

    override fun onStop() {
        model.repeatShot()
        super.onStop()
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        sampleTime = event.timestamp
        pose = Pose.fromMatrix(matrix)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private fun currentPose(): Pose? =
        pose?.takeIf { SystemClock.elapsedRealtimeNanos() - sampleTime in 0L..500_000_000L }

    private fun bindCamera() {
        error = null
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.CAMERA)
            return
        }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (isDestroyed || burst == null) return@addListener
            try {
                val camera = future.get()
                provider = camera
                val viewfinder = Preview.Builder().build()
                viewfinder.surfaceProvider = preview.surfaceProvider
                val selector = ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(
                        android.util.Size(1920, 1440),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                    )).build()
                val photo = ImageCapture.Builder()
                    .setResolutionSelector(selector)
                    .setJpegQuality(90)
                    .build()
                val bound = camera.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, viewfinder, photo)
                val fov = horizontalFov(bound.cameraInfo, photo)
                burst?.takeIf { it.count == 0 }?.fov = fov
                field = photo.resolutionInfo?.let { info ->
                    val crop = info.cropRect
                    val ratio = if (info.rotationDegrees % 180 == 0) {
                        crop.height().toDouble() / crop.width()
                    } else {
                        crop.width().toDouble() / crop.height()
                    }
                    CaptureField(fov, ratio)
                }
                capture = photo
            } catch (failure: Exception) {
                error = "Fotocamera posteriore indisponibile. Riprova."
            }
        }, callbacks)
    }

    private fun measureClosure() {
        val current = currentPose()
        if (preview.previewStreamState.value != PreviewView.StreamState.STREAMING || current == null) {
            error = "Attendi la diretta e tieni il telefono verticale, oppure salta il controllo."
            return
        }
        error = null
        model.closeTurn(current)
    }

    private fun align() {
        if (preview.previewStreamState.value != PreviewView.StreamState.STREAMING) {
            error = "Attendi la comparsa dell’immagine in diretta."
            return
        }
        val current = currentPose()
        if (current == null) {
            error = "Posa assente. Tieni il telefono verticale e riprova."
            return
        }
        error = null
        model.align(current)
    }

    private fun shoot() {
        val session = burst ?: return
        val camera = capture ?: return
        val ui = model.state.value
        if (busy || ui.busy || ui.review != null || ui.reference != null || session.count >= FRAME_COUNT) return
        val tap = currentPose()
        if (tap == null) {
            error = "Posa assente. Tieni il telefono verticale e riprova."
            return
        }
        error = null
        val pending = try {
            session.prepare()
        } catch (failure: IOException) {
            error = "Impossibile creare la cartella. Controlla lo spazio libero."
            return
        }
        busy = true
        camera.takePicture(
            ImageCapture.OutputFileOptions.Builder(pending).build(),
            callbacks,
            object : ImageCapture.OnImageSavedCallback {
                private var atStart: Pose? = null

                override fun onCaptureStarted() {
                    atStart = currentPose()
                }

                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    val shot = Shot(pending, atStart ?: tap, if (atStart != null) "capture_start" else "tap")
                    model.capture(session, shot)
                    busy = false
                }

                override fun onError(exception: ImageCaptureException) {
                    pending.delete()
                    busy = false
                    error = "Scatto fallito. Riprova."
                }
            }
        )
    }
}
