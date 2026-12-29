package it.roomlego

import android.Manifest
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
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity(), SensorEventListener {
    private val callbacks by lazy { ContextCompat.getMainExecutor(this) }
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val rotation by lazy { sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) }
    private val matrix = FloatArray(9)
    private var sampleTime = 0L
    private var sensorReady by mutableStateOf(false)
    private var pose by mutableStateOf<Pose?>(null)
    private var burst by mutableStateOf<Burst?>(null)
    private var capture by mutableStateOf<ImageCapture?>(null)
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
        enableEdgeToEdge()
        preview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
        setContent {
            RoomLegoScreen(
                burst = burst,
                preview = preview,
                pose = pose,
                sensorReady = sensorReady,
                ready = capture != null,
                busy = busy,
                error = error,
                start = { name, width, depth ->
                    burst = Burst(filesDir, name, width, depth)
                    bindCamera()
                },
                retry = ::bindCamera,
                shoot = ::shoot,
                reset = {
                    provider?.unbindAll()
                    capture = null
                    error = null
                    burst = null
                }
            )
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
                camera.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, viewfinder, photo)
                capture = photo
            } catch (failure: Exception) {
                error = "Fotocamera posteriore indisponibile. Riprova."
            }
        }, callbacks)
    }

    private fun shoot() {
        val session = burst ?: return
        val camera = capture ?: return
        if (busy || session.count >= FRAME_COUNT) return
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
                    lifecycleScope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                session.save(pending, atStart ?: tap, atStart != null)
                            }
                            if (session.count == FRAME_COUNT) {
                                provider?.unbindAll()
                                capture = null
                            }
                        } catch (failure: IOException) {
                            pending.delete()
                            error = "Salvataggio fallito. Controlla lo spazio libero e riprova."
                        } finally {
                            busy = false
                        }
                    }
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
