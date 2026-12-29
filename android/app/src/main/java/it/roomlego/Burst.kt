package it.roomlego

import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.util.UUID

class Burst(
    filesDir: File,
    private val buildingId: String,
    val name: String,
    width: Double,
    depth: Double,
    val synthetic: Boolean = false
) {
    val id = UUID.randomUUID().toString()
    val directory = File(filesDir, "bursts/$id")
    var fov = 60.0
    private val frames = mutableListOf<Frame>()
    private val manifest = AtomicFile(File(directory, "metadata.json"))
    private val dimensions = Dimensions(width, depth)
    val metadata get() = Metadata(id, buildingId, name, dimensions, fov, frames.toList())

    var origin: Pose? = null
        private set
    val count get() = frames.size

    fun prepare(): File {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        return File(directory, "pending.jpg")
    }

    fun save(pending: File, pose: Pose, source: String) {
        val filename = "f$count.jpg"
        val image = File(directory, filename)
        if (pending.length() == 0L || !pending.renameTo(image)) throw IOException()
        val frame = Frame(count, filename, pose.relativeTo(origin ?: pose), pose.pitch)
        val data = if (count == 0) json.toJsonTree(metadata).asJsonObject
            else manifest.openRead().use { json.fromJson(it.reader(), com.google.gson.JsonObject::class.java) }
        data.addProperty("synthetic", synthetic)
        data.getAsJsonArray("frames").add(json.toJsonTree(frame).asJsonObject.apply {
            addProperty("target_deg", targetAngle(count))
            addProperty("roll_deg", pose.roll)
            addProperty("pose_source", source)
            addProperty("bytes", image.length())
        })
        val stream = manifest.startWrite()
        try {
            stream.write(data.toString().toByteArray())
            manifest.finishWrite(stream)
        } catch (error: IOException) {
            manifest.failWrite(stream)
            throw error
        }
        frames.add(frame)
        if (origin == null) origin = pose
    }
}
