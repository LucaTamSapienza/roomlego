package it.roomlego

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody

const val LIMIT = 20L * 1024 * 1024
const val DEMO_BUILDING = "bldg_casa_demo"

data class Servers(val edge: String, val cloud: String, val vision: String = "") {
    companion object {
        fun parse(edge: String, cloud: String, demo: Boolean, vision: String = ""): Servers {
            fun normalize(input: String): String {
                val url = input.trim().toHttpUrlOrNull()
                require(url != null && (demo || url.isHttps) && url.encodedPath == "/" &&
                    url.query == null && url.fragment == null && url.username.isEmpty() &&
                    url.password.isEmpty()) {
                    "Inserisci gli indirizzi completi dei server. Per Firebase usa HTTPS."
                }
                return url.toString().removeSuffix("/")
            }
            return Servers(normalize(edge), normalize(cloud), if (vision.isBlank()) "" else normalize(vision))
        }
    }
}

data class Dimensions(val width: Double, val depth: Double)
data class Frame(
    val index: Int,
    val filename: String,
    val azimuthDeg: Double,
    val pitchDeg: Double,
    val rollDeg: Double = 0.0,
    val wallHint: String = "W${((azimuthDeg + 45).toInt() / 90) % 4 + 1}"
)
data class Metadata(
    val requestId: String,
    val buildingId: String,
    val roomName: String,
    val declaredDimensionsM: Dimensions,
    val captureFovDeg: Double,
    val frames: List<Frame>,
    val mode: String = "assisted",
    val calibration: Calibration? = null
) {
    fun validateCalibration(synthetic: Boolean = false) {
        val settings = calibration ?: return
        require(!synthetic) { "Le immagini di test usano le impostazioni standard." }
        settings.issue(declaredDimensionsM)?.let { throw IllegalArgumentException(it) }
    }
}

fun multipart(metadata: Metadata, folder: File): MultipartBody {
    metadata.validateCalibration()
    val video = metadata.frames.size == VIDEO_FRAME_COUNT
    require(video || metadata.frames.size in 6..FRAME_COUNT) { "Acquisizione incompleta." }
    val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("metadata", json.toJson(metadata))
    for ((index, frame) in metadata.frames.withIndex()) {
        require(frame.index == index && frame.filename == "f$index.jpg" &&
            frame.azimuthDeg >= 0 && frame.azimuthDeg < 360) { "Dati dello scatto non validi." }
        val image = File(folder, frame.filename)
        require(image.isFile && image.length() > 0) { "Manca la foto ${index + 1}." }
        body.addFormDataPart("files", frame.filename, image.asRequestBody("image/jpeg".toMediaType()))
    }
    return body.build().also {
        val bytes = it.contentLength()
        require(bytes in 1L..LIMIT && (!video || bytes < LIMIT)) {
            "Invio oltre 20 MiB. Ripeti la cattura con foto più piccole."
        }
    }
}

internal fun uploadFeedback(message: String, conflict: Boolean): String {
    val advice = if (conflict) "Controlla se la proposta è già presente prima di reinviare."
        else "Verifica lo stato dell’edificio prima di riprovare."
    return "$message Bozza conservata. $advice"
}

class HttpFailure(val status: Int) : IOException(when (status) {
    401 -> "Verifica dell’accesso fallita. Controlla Internet e riprova prima di accedere di nuovo."
    403 -> "Accesso negato per questo edificio."
    409 -> "Conflitto di versione. Aggiorna dal Cloud prima di riprovare."
    413 -> "Invio oltre 20 MiB."
    422 -> "Dati rifiutati. Controlla misure, porte e posizioni."
    503 -> "Servizio indisponibile (503). Verifica la connessione al Cloud e riprova."
    else -> "Il server ha risposto con errore $status."
})

class Api(private val servers: Servers, initial: Boolean = false) {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(if (initial) 5L else 125L, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val videoClient by lazy {
        client.newBuilder().callTimeout(310, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    }

    // A series alternates hosts. The LAN server may retire its idle socket
    // while Android is talking to Cloud Run. Start every measurement equally.
    internal val benchmarkClient by lazy {
        client.newBuilder().connectionPool(okhttp3.ConnectionPool(0, 1, TimeUnit.SECONDS)).build()
    }

    private fun send(url: String, token: String? = null, method: String = "GET", body: RequestBody? = null,
        http: OkHttpClient = client): String {
        val request = Request.Builder().url(url).method(method, body)
        if (token != null) request.header("Authorization", "Bearer $token")
        return http.newCall(request.build()).execute().use {
            if (!it.isSuccessful) throw HttpFailure(it.code)
            it.body?.string().orEmpty()
        }
    }

    fun health(server: String) {
        send("$server/health")
    }

    fun buildings(token: String): List<Building> =
        json.fromJson(send("${servers.cloud}/v1/buildings", token), Buildings::class.java).buildings

    fun createBuilding(token: String, name: String, requestId: String): Building {
        val body = payload(mapOf("name" to name, "request_id" to requestId))
        val response = send("${servers.cloud}/v1/buildings", token, "POST", body)
        return json.fromJson(response, Building::class.java)
    }

    private fun path(id: String) = "${servers.cloud}/v1/buildings/$id"

    fun detail(token: String, id: String): Detail {
        val detail = json.fromJson(send(path(id), token), Detail::class.java)
        return detail.copy(rooms = detail.rooms.map { it.copy(review = null) },
            localEdits = null, trash = detail.trash?.map { it.copy(review = null) })
    }

    fun reconstruct(token: String, metadata: Metadata, folder: File): Floorplan {
        val parts = multipart(metadata, folder)
        // Anche un 503 con Retry-After: 0 richiede un nuovo gesto dell’utente.
        val body = object : RequestBody() {
            override fun isOneShot() = true
            override fun contentType() = parts.contentType()
            override fun contentLength() = parts.contentLength()
            override fun writeTo(sink: okio.BufferedSink) = parts.writeTo(sink)
        }
        val http = if (metadata.frames.size == VIDEO_FRAME_COUNT) videoClient else client
        val reply = send("${servers.edge}/v1/reconstruct", token, "POST", body, http)
        return json.fromJson(reply, Floorplan::class.java)
    }

    private fun payload(data: Any) = json.toJson(data).toRequestBody("application/json".toMediaType())

    internal fun changeRoom(token: String, room: Floorplan, change: RoomChange): RoomChangeResult {
        val url = "${path(room.buildingId)}/rooms/${room.roomId}"
        return json.fromJson(send(url, token, "PATCH", payload(change)), RoomChangeResult::class.java)
    }

    fun confirm(token: String, room: Floorplan): Floorplan {
        val url = "${path(room.buildingId)}/rooms/${room.roomId}/confirm"
        val body = payload(mapOf("base_version" to room.version, "room" to room.copy(review = null)))
        return json.fromJson(send(url, token, "POST", body), Floorplan::class.java).copy(review = null)
    }

    fun save(token: String, layout: Layout): Layout {
        val body = payload(mapOf("base_layout_version" to layout.version, "layout" to layout))
        return json.fromJson(send("${path(layout.buildingId)}/layout", token, "PUT", body), Layout::class.java)
    }
}
