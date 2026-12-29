package it.roomlego

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

class Burst(filesDir: File, val name: String, width: Double, depth: Double) {
    val id = UUID.randomUUID().toString()
    private val directory = File(filesDir, "bursts/$id")
    private val metadata = JSONObject()
        .put("request_id", id)
        .put("room_name", name)
        .put("declared_dimensions_m", JSONObject().put("width", width).put("depth", depth))
    private val frames = mutableListOf<JSONObject>()

    var origin: Pose? = null
        private set
    val count get() = frames.size

    fun prepare(): File {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        return File(directory, "pending.jpg")
    }

    fun save(pending: File, pose: Pose, atCaptureStart: Boolean) {
        val filename = "f$count.jpg"
        val image = File(directory, filename)
        if (pending.length() == 0L || !pending.renameTo(image)) throw IOException()
        val frame = JSONObject()
            .put("index", count)
            .put("filename", filename)
            .put("target_deg", targetAngle(count))
            .put("azimuth_deg", pose.relativeTo(origin ?: pose))
            .put("pitch_deg", pose.pitch)
            .put("roll_deg", pose.roll)
            .put("pose_source", if (atCaptureStart) "capture_start" else "tap")
            .put("bytes", image.length())
        val manifest = AtomicFile(File(directory, "metadata.json"))
        val stream = manifest.startWrite()
        try {
            metadata.put("frames", JSONArray(frames + frame))
            stream.write(metadata.toString(2).toByteArray())
            manifest.finishWrite(stream)
        } catch (error: IOException) {
            manifest.failWrite(stream)
            throw error
        }
        frames.add(frame)
        if (origin == null) origin = pose
    }
}
