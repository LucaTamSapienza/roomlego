package it.roomlego

import android.Manifest
import java.io.IOException
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import java.util.concurrent.Executors
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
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
    private var sensorClock = SensorClock()
    private var sensorReady by mutableStateOf(false)
    private var pose by mutableStateOf<Pose?>(null)
    private val model by viewModels<RoomModel>()
    private val burst get() = model.state.value.burst
    private var capture by mutableStateOf<ImageCapture?>(null)
    private var videoMode by mutableStateOf(false)
    private var analysis by mutableStateOf<ImageAnalysis?>(null)
    private var guide by mutableStateOf<SweepGuide?>(null)
    private var recording: VideoTake? = null
    private var realtime = false
    private val videoExecutor = Executors.newSingleThreadExecutor()
    private val timer = Handler(Looper.getMainLooper())
    private var binding = 0
    private val timeout = Runnable { cancelVideo("Tempo scaduto. Riprova con una rotazione lenta o usa le foto manuali.") }
    private var field by mutableStateOf<CaptureField?>(null)
    private var busy by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var provider: ProcessCameraProvider? = null
    private var preview: PreviewView? = null
    private var viewfinder: Preview? = null
    private val streaming get() = preview?.previewStreamState?.value == PreviewView.StreamState.STREAMING

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && burst != null) bindCamera()
        else error = "Consenti l’accesso alla fotocamera nelle impostazioni di RoomLego e riprova."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            val ui by model.state.collectAsStateWithLifecycle()
            RoomLegoScreen(ui, model, busy) {
                val session = ui.burst!!
                DisposableEffect(session) {
                    videoMode = session.count == 0 || session.count == VIDEO_FRAME_COUNT
                    bindCamera()
                    onDispose {
                        cancelVideo()
                        binding++
                        viewfinder = null
                        provider?.unbindAll()
                        capture = null
                        analysis = null
                        field = null
                        error = null
                    }
                }
                CaptureScreen(session, { CameraFeed(it) }, pose, field, sensorReady, capture != null || analysis != null,
                    busy || ui.busy, error ?: ui.message, ::bindCamera, ::shoot, ui.reference, ui.review,
                    ::align, model::repeatShot, model::accept, ::measureClosure, { model.closeTurn(null) },
                    videoMode, guide, ::switchMode, ::startVideo, { cancelVideo() })
            }
        }
    }

    // Each AndroidView owns its PreviewView. CameraX can also bind before the view is mounted.
    @Composable
    private fun CameraFeed(modifier: Modifier) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                PreviewView(context).also { view ->
                    view.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    view.scaleType = PreviewView.ScaleType.FIT_CENTER
                    preview = view
                    viewfinder?.setSurfaceProvider(view.surfaceProvider)
                }
            },
            onRelease = { view ->
                if (preview === view) {
                    preview = null
                    viewfinder?.setSurfaceProvider(null)
                }
            }
        )
    }

    override fun onResume() {
        super.onResume()
        sensorClock = SensorClock()
        sensorReady = rotation?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        } ?: false
    }

    override fun onPause() {
        if (recording != null) cancelVideo("Ripresa interrotta. Ricomincia dalla parete W1.")
        sensors.unregisterListener(this)
        pose = null
        super.onPause()
    }

    override fun onDestroy() {
        videoExecutor.shutdown()
        super.onDestroy()
    }

    override fun onStop() {
        model.repeatShot()
        super.onStop()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor != rotation) {
            recording?.sensor(event, null)
            return
        }
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        val arrival = SystemClock.elapsedRealtimeNanos()
        val aligned = sensorClock.align(event.timestamp, arrival)
        val current = Pose.fromMatrix(matrix)
        if (aligned != null || current == null) {
            sampleTime = aligned ?: 0L
            pose = current
        }
        recording?.sensor(event, current, arrival, aligned)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private fun currentPose(): Pose? =
        pose?.takeIf { SystemClock.elapsedRealtimeNanos() - sampleTime in 0L..500_000_000L }

    private fun bindCamera() {
        val request = ++binding
        error = null
        capture = null
        analysis = null
        field = null
        viewfinder = null
        provider?.unbindAll()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.CAMERA)
            return
        }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (isDestroyed || burst == null || request != binding) return@addListener
            try {
                val camera = future.get()
                provider = camera
                val cameraPreview = Preview.Builder().build()
                viewfinder = cameraPreview
                preview?.let { cameraPreview.setSurfaceProvider(it.surfaceProvider) }
                val selector = ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(
                        if (videoMode) android.util.Size(1280, 960) else android.util.Size(1920, 1440),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                    )).build()
                val useCase = if (videoMode) ImageAnalysis.Builder()
                    .setResolutionSelector(selector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                else ImageCapture.Builder()
                    .setResolutionSelector(selector)
                    .setJpegQuality(90)
                    .build()
                val bound = camera.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, cameraPreview, useCase)
                val resolution = when (useCase) {
                    is ImageAnalysis -> useCase.resolutionInfo
                    is ImageCapture -> useCase.resolutionInfo
                    else -> null
                }
                val fov = horizontalFov(bound.cameraInfo, resolution)
                burst?.takeIf { it.count == 0 }?.fov = fov
                field = resolution?.let { info ->
                    val crop = info.cropRect
                    val ratio = if (info.rotationDegrees % 180 == 0) {
                        crop.height().toDouble() / crop.width()
                    } else {
                        crop.width().toDouble() / crop.height()
                    }
                    CaptureField(fov, ratio)
                }
                if (useCase is ImageAnalysis) {
                    realtime = realtimeTimestamps(bound.cameraInfo)
                    analysis = useCase
                } else capture = useCase as ImageCapture
            } catch (failure: Exception) {
                error = "Fotocamera posteriore indisponibile. Riprova."
            }
        }, callbacks)
    }

    private fun switchMode() {
        if (busy || model.state.value.busy || burst?.count != 0) return
        videoMode = !videoMode
        bindCamera()
    }

    private fun startVideo(archive: Boolean) {
        val session = burst ?: return
        val stream = analysis ?: return
        if (busy || model.state.value.busy || session.count != 0) return
        val start = currentPose()
        if (start == null || !streaming) {
            error = "Attendi la diretta e tieni il telefono verticale."
            return
        }
        error = null
        busy = true
        guide = SweepGuide(0, 0.0, false)
        val request = ++binding
        val take = VideoTake(start, realtime, archive,
            progress = { update -> callbacks.execute { if (request == binding) guide = update } },
            complete = { result -> callbacks.execute {
                if (request == binding) {
                    cancelVideo()
                    model.captureVideo(session, result)
                }
            } },
            fail = { message -> callbacks.execute { if (request == binding) cancelVideo(message) } })
        recording = take
        try {
            if (archive) {
                for (type in listOf(Sensor.TYPE_GYROSCOPE, Sensor.TYPE_ACCELEROMETER)) {
                    sensors.getDefaultSensor(type)?.let {
                        sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
                    }
                }
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            timer.postDelayed(timeout, 90_000)
            stream.setAnalyzer(videoExecutor, take)
        } catch (_: Exception) {
            cancelVideo("Video indisponibile. Riprova o usa le foto manuali.")
        }
    }

    private fun cancelVideo(message: String? = null) {
        val take = recording ?: return
        binding++
        take.stop()
        recording = null
        analysis?.clearAnalyzer()
        timer.removeCallbacks(timeout)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        for (type in listOf(Sensor.TYPE_GYROSCOPE, Sensor.TYPE_ACCELEROMETER)) {
            sensors.getDefaultSensor(type)?.let { sensors.unregisterListener(this, it) }
        }
        guide = null
        busy = false
        error = message
    }

    private fun measureClosure() {
        val current = currentPose()
        if (!streaming || current == null) {
            error = "Attendi la diretta e tieni il telefono verticale, oppure salta il controllo."
            return
        }
        error = null
        model.closeTurn(current)
    }

    private fun align() {
        if (!streaming) {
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
