package it.roomlego

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class VideoFrame(image: ImageProxy, previous: VideoFrame?) {
    private val width = image.width
    private val height = image.height
    private val rotation = image.imageInfo.rotationDegrees
    private val size = width * height * 3 / 2
    private val bytes: ByteArray = previous?.bytes?.takeIf { it.size == size } ?: ByteArray(size)

    init {
        require(width % 2 == 0 && height % 2 == 0)
        val y = image.planes[0]
        val luma = y.buffer.duplicate()
        for (row in 0 until height) {
            luma.position(row * y.rowStride)
            luma.get(bytes, row * width, width)
        }
        // YUV_420_888 può avere piani separati, padding e pixel stride 1 o 2.
        for (plane in 1..2) {
            val chroma = image.planes[plane]
            val buffer = chroma.buffer
            for (row in 0 until height / 2) {
                val offset = width * height + row * width + (2 - plane)
                for (col in 0 until width / 2) {
                    bytes[offset + col * 2] = buffer.get(row * chroma.rowStride + col * chroma.pixelStride)
                }
            }
        }
    }

    fun write(file: File) {
        val image = YuvImage(bytes, ImageFormat.NV21, width, height, null)
        file.outputStream().use {
            if (!image.compressToJpeg(Rect(0, 0, width, height), 92, it)) throw IOException()
        }
        rotateJpeg(file, rotation)
        // Riserva spazio per i metadati e le intestazioni del multipart.
        if (file.length() > (LIMIT - 65536) / VIDEO_FRAME_COUNT) {
            val reduced = File(file.parentFile, "reduced.jpg")
            resizeJpeg(file, reduced)
            if (!reduced.renameTo(file)) throw IOException()
        }
    }
}

internal data class VideoResult(val frames: List<Selected<VideoFrame>>, val log: String?)

internal class VideoTake(
    start: Pose,
    private val realtime: Boolean,
    archive: Boolean,
    private val progress: (SweepGuide) -> Unit,
    private val complete: (VideoResult) -> Unit,
    private val fail: (String) -> Unit
) : ImageAnalysis.Analyzer {
    private val started = SystemClock.elapsedRealtimeNanos()
    private val sweep = Sweep<VideoFrame>(start)
    private val lock = Object()
    private val poses = ArrayDeque<TimedPose>()
    private val log = if (archive) StringBuilder("elapsed_ns,type,x,y,z,w,frame,variance\n") else null
    private val sync = VideoSync(started)
    private val holds = HoldHistory()
    private var target = 0
    private var nextDiagnostic = started + 3_000_000_000L
    @Volatile private var stopped = false

    fun stop() {
        stopped = true
    }

    fun sensor(event: SensorEvent, pose: Pose?, arrival: Long = SystemClock.elapsedRealtimeNanos(),
               aligned: Long? = event.timestamp) {
        if (stopped || arrival < started) return
        val type = when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> "game_rotation_vector"
            Sensor.TYPE_ROTATION_VECTOR -> "rotation_vector"
            Sensor.TYPE_GYROSCOPE -> "gyro_rad_s"
            Sensor.TYPE_ACCELEROMETER -> "accel_m_s2"
            else -> return
        }
        synchronized(lock) {
            if (type.endsWith("rotation_vector")) holds.add(event.timestamp, arrival, pose)
            if (pose != null && aligned != null && aligned >= started) {
                if (poses.isNotEmpty() && poses.last().timeNs >= aligned) poses.clear()
                poses.addLast(TimedPose(aligned, pose))
                if (poses.size > 128) poses.removeFirst()
                lock.notifyAll()
            }
            log?.apply {
                if (pose != null && aligned != null && aligned != event.timestamp) {
                    append(aligned).append(",sensor_offset_ns,").append(aligned - event.timestamp).append(",,,,,\n")
                }
                append(event.timestamp).append(',').append(type)
                for (i in 0..3) append(',').append(event.values.getOrNull(i) ?: "")
                append(",,\n")
            }
        }
    }

    private fun match(time: Long): Pose? = synchronized(lock) {
        // La consegna del sensore può seguire quella dell'immagine.
        val deadline = System.nanoTime() + 40_000_000
        while (!stopped && (poses.lastOrNull()?.timeNs ?: 0L) < time) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) break
            TimeUnit.NANOSECONDS.timedWait(lock, remaining)
        }
        poseAt(poses.lastOrNull { it.timeNs <= time }, poses.firstOrNull { it.timeNs >= time }, time)
    }

    override fun analyze(image: ImageProxy) {
        try {
            if (stopped) return
            val monotonic = System.nanoTime()
            val now = SystemClock.elapsedRealtimeNanos()
            val time = frameTime(image.imageInfo.timestamp, realtime, now, monotonic)
            val wasHolding = sync.holding
            val sample = sync.sample(now, time, ::match) {
                synchronized(lock) { holds.read(SystemClock.elapsedRealtimeNanos()) }
            }
            if (stopped) return
            if (sample == null) {
                if (sync.expired(now)) {
                    stopped = true
                    fail("Sensore di rotazione assente. Raddrizza il telefono o usa le foto manuali.")
                }
                return
            }
            if (!wasHolding && sync.holding) android.util.Log.i("RoomLegoVideo", "Stationary guidance enabled")
            val plane = image.planes[0]
            val buffer = plane.buffer
            val quality = if (sample.stable) {
                frameQuality(image.width, image.height, plane.rowStride) { buffer.get(it).toInt() and 255 }
            } else FrameQuality(Double.NaN, Exposure.NORMAL)
            val guide = sweep.offer(sample, quality.variance, quality.exposure) { VideoFrame(image, it) }
            if (guide.target != target) {
                target = guide.target
                nextDiagnostic = now + 3_000_000_000L
            } else if (now >= nextDiagnostic) {
                android.util.Log.i("RoomLegoVideo", "Waiting at $target, reason=${guide.cue()}")
                nextDiagnostic = now + 5_000_000_000L
            }
            val frames = sweep.result
            if (frames == null) {
                progress(guide)
                return
            }
            stopped = true
            val csv = synchronized(lock) {
                log?.apply {
                    frames.forEachIndexed { index, frame ->
                        val p = frame.sample.pose
                        append(frame.sample.timeNs).append(if (frame.sample.held) ",held_frame_deg," else ",frame_deg,")
                        append(p.heading).append(',').append(p.pitch).append(',').append(p.roll)
                        append(",,").append(index).append(',').append(frame.variance).append('\n')
                    }
                }?.toString()
            }
            complete(VideoResult(frames, csv))
        } catch (_: Exception) {
            stopped = true
            fail("Ripresa interrotta. Riprova o usa le foto manuali.")
        } finally {
            image.close()
        }
    }
}
