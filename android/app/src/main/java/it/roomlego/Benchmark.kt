package it.roomlego

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink

enum class Target(val label: String) {
    EDGE("Edge"), CLOUD_RAW("Cloud · originale"), CLOUD_RESIZED("Cloud · ridotta")
}

enum class TrialNetwork(val code: String, val label: String) {
    UNSPECIFIED("", "Altra"), WIFI("wifi", "Wi-Fi"), HOTSPOT("hotspot", "Hotspot")
}

internal data class TrialSession(
    val id: String, val deployment: String, val network: TrialNetwork, val fingerprint: String
)

internal fun trialSession(
    source: Metadata, folder: File, servers: Servers, demo: Boolean, network: TrialNetwork
): TrialSession {
    require(source.mode == "assisted" && source.frames.none { it.camera != null })
    // Hash only the immutable input, once per series and outside the timings.
    val digest = MessageDigest.getInstance("SHA-256")
    val poses = source.copy(requestId = "", buildingId = "", roomName = "")
    digest.update(json.toJson(poses).toByteArray())
    val buffer = ByteArray(65536)
    for (frame in source.frames) {
        require(frame.filename == "f${frame.index}.jpg")
        val file = File(folder, frame.filename)
        digest.update("${file.length()}:".toByteArray())
        file.inputStream().use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
    }
    val vision = servers.vision.toHttpUrlOrNull()
    val deployment = when {
        demo -> "local"
        vision?.isHttps == true && vision.host.endsWith(".run.app") -> "cloud-run"
        else -> "unknown"
    }
    return TrialSession(UUID.randomUUID().toString(), deployment, network,
        digest.digest().joinToString("") { "%02x".format(it) })
}

internal fun trialOrder(repeat: Int): List<Target> {
    val targets = Target.entries
    return targets.indices.map { targets[(repeat - 1 + it) % targets.size] }
}

private fun elapsed(start: Long) = (System.nanoTime() - start) / 1_000_000.0

private class TimedBody(private val body: RequestBody) : RequestBody() {
    var writeMs: Double? = null
    override fun isOneShot() = true
    override fun contentType() = body.contentType()
    override fun contentLength() = body.contentLength()
    override fun writeTo(sink: BufferedSink) {
        val start = System.nanoTime()
        body.writeTo(sink)
        sink.flush()
        writeMs = elapsed(start)
    }
}

data class Measurement(
    val burstId: String,
    val runId: String,
    val repeat: Int,
    val target: Target,
    val synthetic: Boolean,
    val resizeMs: Double? = null,
    val writeMs: Double? = null,
    val sent: Long? = null,
    val received: Int? = null,
    val firstInference: String? = null,
    val backend: String? = null,
    val decodeMs: Double? = null,
    val inferenceMs: Double? = null,
    val fusionMs: Double? = null,
    val syncMs: Double? = null,
    val totalMs: Double? = null,
    val status: String = "",
    val sessionId: String = "",
    val capturedAtUtc: String = "",
    val appVersion: String = "",
    val deployment: String = "",
    val network: String = "",
    val authMs: Double? = null,
    val captureSha256: String = ""
) {
    val wanBytes get() = if (status != "200" || target == Target.EDGE) null else sent!! + received!!

    fun csv() = listOf(burstId, runId, repeat, target.name.lowercase(), synthetic,
        resizeMs, writeMs, sent, received, wanBytes, firstInference, backend,
        decodeMs, inferenceMs, fusionMs, syncMs, totalMs, status, sessionId, capturedAtUtc, appVersion,
        deployment, network, authMs, captureSha256).joinToString(",") { it?.toString().orEmpty() }

    companion object {
        internal const val ORIGINAL_HEADER = "burst_id,run_id,repeat,target,synthetic,resize_ms,body_write_ms,sent_bytes," +
            "received_bytes,wan_body_bytes,first_inference,backend,decode_ms,inference_ms,fusion_ms,sync_ms,total_ms,status"
        const val HEADER = ORIGINAL_HEADER +
            ",session_id,captured_at_utc,app_version,deployment,network,auth_ms,capture_sha256"
    }
}

internal fun prepareCsv(csv: File) {
    val header = if (csv.isFile) csv.bufferedReader().use { it.readLine() } else null
    if (header == Measurement.HEADER) return
    require(header == Measurement.ORIGINAL_HEADER || csv.length() == 0L) {
        "Formato delle misure sconosciuto. Esporta il CSV esistente."
    }
    val temp = File.createTempFile("measurements-", ".tmp", csv.parentFile)
    try {
        temp.bufferedWriter().use { writer ->
            writer.appendLine(Measurement.HEADER)
            if (header != null) {
                val missing = ",".repeat(Measurement.HEADER.count { it == ',' } - header.count { it == ',' })
                csv.useLines { lines ->
                    lines.drop(1).filter { it.isNotBlank() }.forEach { writer.appendLine(it + missing) }
                }
            }
        }
        Files.move(temp.toPath(), csv.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        temp.delete()
    }
}

internal fun runBenchmark(
    api: Api,
    servers: Servers,
    token: String,
    source: Metadata,
    folder: File,
    temp: File,
    synthetic: Boolean,
    target: Target,
    repeat: Int,
    session: TrialSession? = null,
    resize: (File, File) -> Unit
): Measurement {
    require(source.mode == "assisted" && source.frames.none { it.camera != null })
    require(source.frames.size == FRAME_COUNT) { "Il benchmark richiede 8 foto." }
    val runId = UUID.randomUUID().toString()
    val original = Measurement(source.requestId, runId, repeat, target, synthetic,
        sessionId = session?.id.orEmpty(), capturedAtUtc = Instant.now().toString(),
        appVersion = BuildConfig.VERSION_NAME, deployment = session?.deployment.orEmpty(),
        network = session?.network?.code.orEmpty(), captureSha256 = session?.fingerprint.orEmpty())
    val start = System.nanoTime()
    var result = original
    var body: TimedBody? = null
    try {
        val reduced = target == Target.CLOUD_RESIZED
        if (reduced) {
            check(temp.mkdir())
            for (frame in source.frames) {
                resize(File(folder, frame.filename), File(temp, frame.filename))
            }
        }
        result = result.copy(resizeMs = if (reduced) elapsed(start) else 0.0)
        val meta = source.copy(requestId = runId)
        body = TimedBody(multipart(meta, if (reduced) temp else folder))
        val host = if (target == Target.EDGE) servers.edge else servers.vision
        val request = Request.Builder().url("$host/v1/reconstruct")
            .header("Authorization", "Bearer $token")
            .header("X-RoomLego-Benchmark", "1")
            .post(body).build()
        api.benchmarkClient.newCall(request).execute().use { reply ->
            val bytes = reply.body!!.bytes()
            result = result.copy(received = bytes.size, status = reply.code.toString())
            if (reply.isSuccessful) {
                val room = json.fromJson(bytes.decodeToString(), Floorplan::class.java)
                val telemetry = requireNotNull(room.telemetry)
                val mode = if (target == Target.EDGE) "edge" else "cloud"
                require(room.requestId == runId && room.processedOn == mode &&
                    telemetry["cloud_json_bytes"].asLong == 0L &&
                    telemetry["input_bytes"].asLong == body.contentLength())
                val first = reply.header("X-RoomLego-First-Inference")
                val backend = reply.header("X-RoomLego-Backend")
                require(first in listOf("0", "1") && backend in listOf("opencv", "yolo"))
                result = result.copy(firstInference = first, backend = backend,
                    authMs = reply.header("X-RoomLego-Auth-Ms")?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 },
                    decodeMs = telemetry["server_decode_ms"].asDouble,
                    inferenceMs = telemetry["server_inference_ms"].asDouble,
                    fusionMs = telemetry["server_fusion_ms"].asDouble,
                    syncMs = telemetry["server_cloud_sync_ms"].asDouble)
            }
        }
    } catch (error: Exception) {
        result = result.copy(status = error.javaClass.simpleName)
    } finally {
        if (target == Target.CLOUD_RESIZED) temp.deleteRecursively()
    }
    return result.copy(totalMs = elapsed(start), writeMs = body?.writeMs,
        sent = body?.takeIf { it.writeMs != null }?.contentLength())
}
