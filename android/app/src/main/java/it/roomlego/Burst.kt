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
    val resumed: Boolean = initial.frames.isNotEmpty(),
    private val limit: Int = FRAME_COUNT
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

    fun save(pending: File, pose: Pose, source: String, timeNs: Long? = null) {
        check(count < limit && (count == 0 || origin != null))
        val filename = "f$count.jpg"
        val image = File(directory, filename)
        val frame = Frame(count, filename, pose.relativeTo(origin ?: pose), pose.pitch, pose.roll)
        val data = if (count == 0) json.toJsonTree(metadata).asJsonObject
            else manifest.openRead().use { json.fromJson(it.reader(), JsonObject::class.java) }
        data.addProperty("synthetic", synthetic)
        data.getAsJsonArray("frames").add(json.toJsonTree(frame).asJsonObject.apply {
            if (limit == VIDEO_FRAME_COUNT) {
                addProperty("target_deg", videoAngle(count))
                addProperty("elapsed_ns", requireNotNull(timeNs))
            } else {
                addProperty("target_deg", targetAngle(count))
            }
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
        require(count == limit && !synthetic)
        val data = manifest.openRead().use { JsonParser.parseReader(it.reader()).asJsonObject }
        require(data.get("request_id").asString == id && data.getAsJsonArray("frames").size() == count)
        data.recordClosure(degrees, resumed)
        writeManifest(data)
    }

    // Il giro viene pubblicato in un solo passaggio. Una ripresa fallita
    // lascia la sessione originale disponibile per un nuovo tentativo.
    internal fun saveVideo(result: VideoResult): Burst {
        require(count == 0 && !synthetic && result.frames.size == VIDEO_FRAME_COUNT && !directory.exists())
        val parent = directory.parentFile!!
        val staging = File(parent, ".video-$id")
        val output = Burst(filesDir, metadata, false, staging, limit = VIDEO_FRAME_COUNT)
        try {
            if (!staging.mkdirs()) throw IOException()
            for (frame in result.frames) {
                val pending = output.prepare()
                frame.pixels.write(pending)
                output.save(pending, frame.sample.pose, "video", frame.sample.timeNs)
            }
            multipart(output.metadata, staging)
            if (directory.exists() || !staging.renameTo(directory)) throw IOException()
            return Burst(filesDir, output.metadata, false, directory, resumed = false, limit = VIDEO_FRAME_COUNT).apply {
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

internal val Draft.mode: String? get() = runCatching {
    JsonParser.parseString(manifest).asJsonObject["mode"].asString
}.getOrNull()

internal val Draft.walk get() = mode == WALK_MODE

internal val Draft.complete get() = when (mode) {
    WALK_MODE -> !synthetic && count in WALK_MIN..WALK_MAX
    "assisted" -> count == FRAME_COUNT || (!synthetic && count == VIDEO_FRAME_COUNT)
    else -> false
}

val Draft.resumable get() = mode == "assisted" && !synthetic && count in 1 until FRAME_COUNT

internal fun Draft.readMetadata(stored: JsonObject = JsonParser.parseString(manifest).asJsonObject): Metadata {
    val metadata = json.fromJson(stored, Metadata::class.java)
    metadata.validateCalibration(synthetic)
    if (complete) metadata.validateCapture()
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
    require(!synthetic && complete && !walk)
    val local = JsonParser.parseString(manifest).asJsonObject
    local.recordClosure(degrees, resumed)
    return copy(manifest = local.toString())
}

val Draft.partialClosure: Boolean
    get() = runCatching {
        JsonParser.parseString(manifest).asJsonObject.get("closure_partial")?.asBoolean
    }.getOrNull() == true

val Draft.closureDegrees: Double?
    get() = if (synthetic || !complete || walk) null else runCatching {
        JsonParser.parseString(manifest).asJsonObject.get("closure_deg")?.asDouble
            ?.takeIf { it in 0.0..180.0 }
    }.getOrNull()

internal fun validateDraft(
    draft: Draft, scope: String, buildingId: String, local: JsonObject, directory: File
): Metadata {
    require((draft.complete || draft.resumable) && draft.scope == scope && draft.buildingId == buildingId)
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
        metadata.frames.size == draft.count &&
        metadata.captureFovDeg in 0.0..180.0 && metadata.captureFovDeg > 0 &&
        metadata.declaredDimensionsM.run { width > 0 && depth > 0 && width.isFinite() && depth.isFinite() })
    require(stored == json.toJsonTree(metadata))
    require(comparable.remove("synthetic") == JsonPrimitive(draft.synthetic))
    val entries = comparable.getAsJsonArray("frames")
    require(entries.size() == draft.count)
    val video = draft.count == VIDEO_FRAME_COUNT
    var previousTime = 0L
    for ((index, frame) in metadata.frames.withIndex()) {
        require(frame.index == index && frame.filename == "f$index.jpg" &&
            frame.azimuthDeg >= 0 && frame.azimuthDeg < 360 &&
            frame.pitchDeg in -90.0..90.0 && frame.rollDeg in -180.0..180.0)
        val image = File(directory, frame.filename)
        val entry = entries[index].asJsonObject
        require(image.isFile && image.length() > 0 && entry.remove("bytes") == JsonPrimitive(image.length()))
        val source = entry.remove("pose_source").asString
        if (draft.walk) {
            require(source == "arcore")
        } else if (video) {
            require(source == "video" && entry.remove("target_deg") == JsonPrimitive(videoAngle(index)))
            val time = entry.remove("elapsed_ns").asLong
            require(time > previousTime)
            previousTime = time
        } else {
            require(entry.remove("target_deg") == JsonPrimitive(targetAngle(index)))
            require(if (draft.synthetic) source == "synthetic" else source in setOf("capture_start", "tap") ||
                source == "video" && draft.count == FRAME_COUNT)
        }
    }
    require(comparable == stored)
    return metadata
}
