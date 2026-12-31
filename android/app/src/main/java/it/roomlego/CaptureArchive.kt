package it.roomlego

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

data class SavedCapture(val id: String, val name: String?, val synthetic: Boolean)

internal class CaptureArchive(
    private val files: File,
    private val privateFiles: File,
    private val scope: String,
    private val building: String
) {
    private val root = File(privateFiles, "captures/" + MessageDigest.getInstance("SHA-256")
        .digest("${scope.length}:$scope$building".toByteArray())
        .joinToString("") { "%02x".format(it) })

    private fun directory(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(root, id)
    }

    private fun manifest(folder: File): JsonObject =
        File(folder, "metadata.json").reader().use { JsonParser.parseReader(it).asJsonObject }

    fun reviewMetadata(id: String): Metadata? = runCatching {
        require(reviewFrame(id, 0) != null)
        json.fromJson(manifest(directory(id)), Metadata::class.java).also {
            require(it.frames.all { frame -> frame.azimuthDeg.isFinite() && frame.pitchDeg.isFinite() && frame.rollDeg.isFinite() })
        }
    }.getOrNull()

    fun reviewFrame(id: String, frame: Int): File? = runCatching {
        require(frame in 0 until VIDEO_FRAME_COUNT)
        val folder = directory(id)
        val data = manifest(folder)
        require(data["request_id"].asString == id && data["building_id"].asString == building)
        require(data["mode"].asString == "assisted")
        val frames = data["frames"].asJsonArray
        require(frames.size() in setOf(FRAME_COUNT, VIDEO_FRAME_COUNT) && frame < frames.size())
        val entry = frames[frame].asJsonObject
        val name = "f$frame.jpg"
        require(entry["index"].asInt == frame && entry["filename"].asString == name)
        val file = File(folder, name)
        require(file.isFile && file.length() > 0 && entry["bytes"].asLong == file.length())
        file
    }.getOrNull()

    fun list(): List<SavedCapture> {
        if (!root.exists()) return emptyList()
        val folders = root.listFiles() ?: throw IOException()
        return folders.sortedByDescending { it.lastModified() }.mapNotNull { folder ->
            if (folder.name.startsWith(".pending-")) {
                if (!folder.deleteRecursively()) throw IOException()
                return@mapNotNull null
            }
            val id = folder.name
            if (runCatching { directory(id) }.getOrNull() != folder) return@mapNotNull null
            try {
                val local = manifest(folder)
                require(local["request_id"].asString == id && local["building_id"].asString == building)
                SavedCapture(id, local["room_name"].asString, local["synthetic"].asBoolean)
            } catch (_: Exception) {
                SavedCapture(id, null, false)
            }
        }
    }

    fun save(draft: Draft, sensorLog: String? = null): SavedCapture {
        require(draft.complete && !draft.walk)
        val destination = directory(draft.requestId)
        val source = File(files, "bursts/${draft.requestId}")
        val data = File(source, "metadata.json").readBytes()
        val local = JsonParser.parseString(data.decodeToString()).asJsonObject
        validateDraft(draft, scope, building, local, source)
        if (sensorLog != null) {
            require(local["frames"].asJsonArray.all { it.asJsonObject["pose_source"].asString == "video" })
        }
        copy(source, destination, draft.count, data, sensorLog?.encodeToByteArray())
        return SavedCapture(draft.requestId, draft.name, draft.synthetic)
    }

    // Video archiving happens at the end of the sweep, before the optional
    // alignment check. Update only the matching, already saved manifest.
    fun saveClosure(draft: Draft) {
        val folder = directory(draft.requestId)
        val local = manifest(folder)
        local.recordClosure(requireNotNull(draft.closureDegrees), draft.partialClosure)
        validateDraft(draft, scope, building, local, folder)
        val pending = File.createTempFile(".closure-", ".tmp", folder)
        try {
            pending.writeText(local.toString())
            if (!pending.renameTo(File(folder, "metadata.json"))) throw IOException()
        } finally {
            pending.delete()
        }
    }

    fun delete(id: String) {
        if (!directory(id).deleteRecursively()) throw IOException()
    }

    fun replay(capture: SavedCapture): Draft {
        val source = directory(capture.id)
        val local = manifest(source)
        val metadata = json.fromJson(local, Metadata::class.java)
        require(metadata.mode == "assisted")
        val original = Draft(scope, capture.id, building, requireNotNull(capture.name),
            json.toJson(metadata), metadata.frames.size, capture.synthetic)
        val draft = if (local.has("closure_deg")) {
            original.withClosure(local["closure_deg"].asDouble, local["closure_partial"].asBoolean)
        } else original
        validateDraft(draft, scope, building, local, source)
        val id = UUID.randomUUID().toString()
        local.addProperty("request_id", id)
        val replay = original.copy(requestId = id, manifest = json.toJson(metadata.copy(requestId = id)))
        val result = draft.closureDegrees?.let { replay.withClosure(it, draft.partialClosure) } ?: replay
        copy(source, File(files, "bursts/$id"), draft.count, local.toString().toByteArray())
        return result
    }

    private fun copy(source: File, destination: File, count: Int, data: ByteArray, sensorLog: ByteArray? = null) {
        val parent = destination.parentFile!!
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException()
        require(!destination.exists()) { "Copia già presente." }
        val images = List(count) { File(source, "f$it.jpg") }
        if (parent.usableSpace < images.sumOf { it.length() } + data.size + (sensorLog?.size ?: 0)) {
            throw IllegalArgumentException("Spazio insufficiente per copiare gli scatti.")
        }
        val pending = File(root, ".pending-${UUID.randomUUID()}")
        if (!pending.mkdir()) throw IOException()
        try {
            for (image in images) {
                val target = image.copyTo(File(pending, image.name))
                if (target.length() != image.length()) throw IOException()
            }
            File(pending, "metadata.json").writeBytes(data)
            if (sensorLog != null) File(pending, "sensors.csv").writeBytes(sensorLog)
            if (destination.exists() || !pending.renameTo(destination)) throw IOException()
        } finally {
            pending.deleteRecursively()
        }
    }
}
