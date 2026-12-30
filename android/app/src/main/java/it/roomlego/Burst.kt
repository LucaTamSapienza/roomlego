package it.roomlego

import android.util.AtomicFile
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.io.File
import java.io.IOException
import java.util.UUID

class Burst private constructor(
    private val filesDir: File, initial: Metadata, val synthetic: Boolean,
    val directory: File = File(filesDir, "bursts/${initial.requestId}"),
    val resumed: Boolean = initial.frames.isNotEmpty()
) {
    constructor(
        filesDir: File,
        buildingId: String,
        name: String,
        width: Double,
        depth: Double,
        synthetic: Boolean = false,
        calibration: Calibration? = null
    ) : this(filesDir, Metadata(UUID.randomUUID().toString(), buildingId, name,
        Dimensions(width, depth), 60.0, emptyList(), calibration = calibration), synthetic)

    init {
        initial.validateCalibration(synthetic)
    }

    val id = initial.requestId
    val name = initial.roomName
    var fov = initial.captureFovDeg
    private val frames = initial.frames.toMutableList()
    private val manifest by lazy { AtomicFile(File(directory, "metadata.json")) }
    private val base = initial
    val metadata get() = base.copy(captureFovDeg = fov, frames = frames.toList())

    var origin: Pose? = null
        private set
    val count get() = frames.size

    fun align(pose: Pose) {
        check(count in 1 until FRAME_COUNT && origin == null)
        origin = pose
    }

    fun prepare(): File {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        return File(directory, "pending.jpg").also {
            if (it.exists() && !it.delete()) throw IOException()
        }
    }

    fun save(pending: File, pose: Pose, source: String) {
        check(count < FRAME_COUNT && (count == 0 || origin != null))
        val filename = "f$count.jpg"
        val image = File(directory, filename)
        val frame = Frame(count, filename, pose.relativeTo(origin ?: pose), pose.pitch, pose.roll)
        val data = if (count == 0) json.toJsonTree(metadata).asJsonObject
            else manifest.openRead().use { json.fromJson(it.reader(), JsonObject::class.java) }
        data.addProperty("synthetic", synthetic)
        data.getAsJsonArray("frames").add(json.toJsonTree(frame).asJsonObject.apply {
            addProperty("target_deg", targetAngle(count))
            addProperty("pose_source", source)
            addProperty("bytes", pending.length())
        })
        if (image.exists() || pending.length() == 0L || !pending.renameTo(image)) throw IOException()
        try {
            writeManifest(data)
        } catch (error: IOException) {
            image.delete()
            throw error
        }
        frames.add(frame)
        if (origin == null) origin = pose
    }

    private fun writeManifest(data: JsonObject) {
        val stream = manifest.startWrite()
        try {
            stream.write(data.toString().toByteArray())
            manifest.finishWrite(stream)
        } catch (error: IOException) {
            manifest.failWrite(stream)
            throw error
        }
    }

    fun saveClosure(degrees: Double) {
        require(count == FRAME_COUNT && !synthetic)
        val data = manifest.openRead().use { JsonParser.parseReader(it.reader()).asJsonObject }
        require(data.get("request_id").asString == id && data.getAsJsonArray("frames").size() == count)
        data.recordClosure(degrees, resumed)
        writeManifest(data)
    }

    // Il giro viene pubblicato in un solo passaggio. Una ripresa fallita
    // lascia la sessione originale disponibile per un nuovo tentativo.
    internal fun saveVideo(result: VideoResult): Burst {
        require(count == 0 && !synthetic && result.frames.size == FRAME_COUNT && !directory.exists())
        val parent = directory.parentFile!!
        val staging = File(parent, ".video-$id")
        val output = Burst(filesDir, metadata, false, staging)
        try {
            if (!staging.mkdirs()) throw IOException()
            for (frame in result.frames) {
                val pending = output.prepare()
                frame.pixels.write(pending)
                output.save(pending, frame.sample.pose, "video")
            }
            if (directory.exists() || !staging.renameTo(directory)) throw IOException()
            return Burst(filesDir, output.metadata, false, directory, resumed = false).apply {
                origin = output.origin
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    companion object {
        fun resume(filesDir: File, draft: Draft, scope: String, buildingId: String): Burst {
            require(UUID.fromString(draft.requestId).toString() == draft.requestId)
            val directory = File(filesDir, "bursts/${draft.requestId}")
            val file = AtomicFile(File(directory, "metadata.json"))
            val local = file.openRead().use { JsonParser.parseReader(it.reader()).asJsonObject }
            return restore(filesDir, draft, scope, buildingId, local)
        }

        internal fun restore(filesDir: File, draft: Draft, scope: String, buildingId: String, local: JsonObject): Burst {
            val directory = File(filesDir, "bursts/${draft.requestId}")
            require(draft.resumable)
            val metadata = validateDraft(draft, scope, buildingId, local, directory)
            require(!File(directory, "f${draft.count}.jpg").exists())
            return Burst(filesDir, metadata, false)
        }
    }
}

val Draft.resumable get() = !synthetic && count in 1 until FRAME_COUNT

internal fun Draft.readMetadata(stored: JsonObject = JsonParser.parseString(manifest).asJsonObject): Metadata {
    val metadata = json.fromJson(stored, Metadata::class.java)
    metadata.validateCalibration(synthetic)
    // Gson supplies primitive defaults for missing fields. Require the exact saved calibration.
    require(stored["calibration"] == metadata.calibration?.let { json.toJsonTree(it) }) {
        "Calibrazione della bozza incompleta o incoerente."
    }
    return metadata
}

// Stored in the two local manifests only. The multipart uses Metadata.
internal fun JsonObject.recordClosure(degrees: Double, resumed: Boolean) {
    require(degrees in 0.0..180.0)
    addProperty("closure_deg", degrees)
    addProperty("closure_partial", resumed)
}

fun Draft.withClosure(degrees: Double, resumed: Boolean = false): Draft {
    require(!synthetic && count == FRAME_COUNT)
    val local = JsonParser.parseString(manifest).asJsonObject
    local.recordClosure(degrees, resumed)
    return copy(manifest = local.toString())
}

val Draft.partialClosure: Boolean
    get() = runCatching {
        JsonParser.parseString(manifest).asJsonObject.get("closure_partial")?.asBoolean
    }.getOrNull() == true

val Draft.closureDegrees: Double?
    get() = if (synthetic || count != FRAME_COUNT) null else runCatching {
        JsonParser.parseString(manifest).asJsonObject.get("closure_deg")?.asDouble
            ?.takeIf { it in 0.0..180.0 }
    }.getOrNull()

internal fun validateDraft(
    draft: Draft, scope: String, buildingId: String, local: JsonObject, directory: File
): Metadata {
    require(draft.count in 1..FRAME_COUNT && draft.scope == scope && draft.buildingId == buildingId)
    val stored = JsonParser.parseString(draft.manifest).asJsonObject
    val comparable = local.deepCopy()
    if (stored.has("closure_deg")) {
        require(draft.closureDegrees != null)
        require(stored.remove("closure_deg") == comparable.remove("closure_deg"))
        require(stored.remove("closure_partial") == comparable.remove("closure_partial"))
    }
    val metadata = draft.readMetadata(stored)
    require(metadata.requestId == draft.requestId && metadata.buildingId == buildingId &&
        metadata.roomName == draft.name && metadata.roomName.isNotBlank() &&
        metadata.mode == "assisted" && metadata.frames.size == draft.count &&
        metadata.captureFovDeg in 0.0..180.0 && metadata.captureFovDeg > 0 &&
        metadata.declaredDimensionsM.run { width > 0 && depth > 0 && width.isFinite() && depth.isFinite() })
    require(stored == json.toJsonTree(metadata))
    require(comparable.remove("synthetic") == JsonPrimitive(draft.synthetic))
    val entries = comparable.getAsJsonArray("frames")
    require(entries.size() == draft.count)
    for ((index, frame) in metadata.frames.withIndex()) {
        require(frame.index == index && frame.filename == "f$index.jpg" &&
            frame.azimuthDeg >= 0 && frame.azimuthDeg < 360 &&
            frame.pitchDeg in -90.0..90.0 && frame.rollDeg in -180.0..180.0)
        val image = File(directory, frame.filename)
        val entry = entries[index].asJsonObject
        require(image.isFile && image.length() > 0 && entry.remove("bytes") == JsonPrimitive(image.length()))
        require(entry.remove("target_deg") == JsonPrimitive(targetAngle(index)))
        val source = entry.remove("pose_source").asString
        require(if (draft.synthetic) source == "synthetic" else source in setOf("capture_start", "tap") ||
            source == "video" && draft.count == FRAME_COUNT)
    }
    require(comparable == stored)
    return metadata
}
