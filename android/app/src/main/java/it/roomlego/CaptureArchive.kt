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

    fun save(draft: Draft): SavedCapture {
        require(draft.count == FRAME_COUNT)
        val destination = directory(draft.requestId)
        val source = File(files, "bursts/${draft.requestId}")
        val data = File(source, "metadata.json").readBytes()
        val local = JsonParser.parseString(data.decodeToString()).asJsonObject
        validateDraft(draft, scope, building, local, source)
        copy(source, destination, data)
        return SavedCapture(draft.requestId, draft.name, draft.synthetic)
    }

    fun delete(id: String) {
        if (!directory(id).deleteRecursively()) throw IOException()
    }

    fun replay(capture: SavedCapture): Draft {
        val source = directory(capture.id)
        val local = manifest(source)
        val metadata = json.fromJson(local, Metadata::class.java)
        val original = Draft(scope, capture.id, building, requireNotNull(capture.name),
            json.toJson(metadata), FRAME_COUNT, capture.synthetic)
        val draft = if (local.has("closure_deg")) {
            original.withClosure(local["closure_deg"].asDouble, local["closure_partial"].asBoolean)
        } else original
        validateDraft(draft, scope, building, local, source)
        val id = UUID.randomUUID().toString()
        local.addProperty("request_id", id)
        val replay = original.copy(requestId = id, manifest = json.toJson(metadata.copy(requestId = id)))
        val result = draft.closureDegrees?.let { replay.withClosure(it, draft.partialClosure) } ?: replay
        copy(source, File(files, "bursts/$id"), local.toString().toByteArray())
        return result
    }

    private fun copy(source: File, destination: File, data: ByteArray) {
        val parent = destination.parentFile!!
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException()
        require(!destination.exists()) { "Copia già presente." }
        val images = List(FRAME_COUNT) { File(source, "f$it.jpg") }
        if (parent.usableSpace < images.sumOf { it.length() } + data.size) {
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
            if (destination.exists() || !pending.renameTo(destination)) throw IOException()
        } finally {
            pending.deleteRecursively()
        }
    }
}
