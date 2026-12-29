package it.roomlego

import java.io.File
import java.util.UUID
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink

enum class Target(val label: String) {
    EDGE("Edge"), CLOUD_RAW("Cloud · originale"), CLOUD_RESIZED("Cloud · ridotta")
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
    val status: String = ""
) {
    val wanBytes get() = if (status != "200") null else if (target == Target.EDGE) 0L else sent!! + received!!

    fun csv() = listOf(burstId, runId, repeat, target.name.lowercase(), synthetic,
        resizeMs, writeMs, sent, received, wanBytes, firstInference, backend,
        decodeMs, inferenceMs, fusionMs, syncMs, totalMs, status).joinToString(",") { it?.toString().orEmpty() }

    companion object {
        const val HEADER = "burst_id,run_id,repeat,target,synthetic,resize_ms,body_write_ms,sent_bytes," +
            "received_bytes,wan_body_bytes,first_inference,backend,decode_ms,inference_ms,fusion_ms,sync_ms,total_ms,status"
    }
}

fun runBenchmark(
    api: Api,
    servers: Servers,
    token: String,
    source: Metadata,
    folder: File,
    temp: File,
    synthetic: Boolean,
    target: Target,
    repeat: Int,
    resize: (File, File) -> Unit
): Measurement {
    val runId = UUID.randomUUID().toString()
    val start = System.nanoTime()
    val original = Measurement(source.requestId, runId, repeat, target, synthetic)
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
