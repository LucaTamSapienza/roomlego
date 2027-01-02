package it.roomlego

import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.annotations.JsonAdapter
import com.google.gson.annotations.SerializedName
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

val json = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()

data class Building(val buildingId: String, val name: String, val members: List<String>)
data class Buildings(val buildings: List<Building>)
data class Detail(
    val buildingId: String,
    val name: String,
    val members: List<String>,
    val rooms: List<Floorplan>,
    val layout: Layout?,
    // Campo locale opzionale per le cache create dalla versione 0.2.
    val localEdits: List<Floorplan>? = null,
    val trash: List<Floorplan>? = null
) {
    fun emptyLayout() = Layout(buildingId, name, members)
    fun withRoom(room: Floorplan) = copy(
        rooms = rooms.filterNot { it.requestId == room.requestId } + room
    )

    fun withEdit(room: Floorplan) = withRoom(room).copy(
        localEdits = localEdits.orEmpty().filterNot { it.requestId == room.requestId } + room
    )

    fun published(room: Floorplan) = withRoom(room).copy(
        localEdits = localEdits.orEmpty().filterNot { it.requestId == room.requestId }
    )
}

data class Floorplan(
    val requestId: String,
    val roomId: String,
    val buildingId: String,
    val roomName: String,
    val authorUid: String,
    val geometry: Geometry,
    val openings: List<Opening>,
    val confirmed: Boolean = false,
    val version: Int = 0,
    val processedOn: String = "edge",
    val syncStatus: String = "SYNCED",
    val furniture: List<Furniture> = emptyList(),
    val telemetry: JsonObject? = null,
    @JsonAdapter(FurnitureReviewReader::class)
    val review: Map<String, FurnitureReview>? = null,
    val revision: Long? = null
)

fun Floorplan.objectCounts(): String {
    val gaps = if (openings.size == 1) "1 apertura" else "${openings.size} aperture"
    val items = if (furniture.size == 1) "1 arredo" else "${furniture.size} arredi"
    return "$gaps · $items"
}

fun Floorplan.reconstructionSummary(): List<String> = buildList {
    add("Pianta · ${objectCounts()}")
    val data = telemetry ?: return@buildList
    fun value(key: String) = runCatching { data.get(key)?.asDouble }.getOrNull()
        ?.takeIf { it.isFinite() && it >= 0 }
    val sizes = listOfNotNull(
        value("input_bytes")?.let { "Invio ${it.toLong()} byte" },
        value("cloud_json_bytes")?.let { "JSON Cloud ${it.toLong()} byte" }
    )
    if (sizes.isNotEmpty()) add(sizes.joinToString(" · "))
    val times = listOf("Decodifica" to "server_decode_ms", "Inferenza" to "server_inference_ms",
        "Fusione" to "server_fusion_ms", "Tentativo Cloud" to "server_cloud_sync_ms")
    for ((label, key) in times) {
        val ms = value(key) ?: continue
        if (key == "server_cloud_sync_ms" && ms == 0.0) continue
        add("$label ${String.format(java.util.Locale.ITALY, "%.1f", ms)} ms")
    }
}

data class Wall(
    val id: String,
    @SerializedName(value = "from", alternate = ["start"]) val from: List<Double>,
    val to: List<Double>
)
data class Geometry(
    val widthM: Double,
    val depthM: Double,
    val ceilingHeightM: Double = 2.8,
    val estimationMode: String = "assisted",
    val areaM2: Double = widthM * depthM,
    val walls: List<Wall> = rectangle(widthM, depthM)
) {
    fun length(wall: String) = if (wall == "W1" || wall == "W3") widthM else depthM
}

fun rectangle(w: Double, d: Double): List<Wall> {
    val corners = listOf(listOf(0.0, 0.0), listOf(w, 0.0), listOf(w, d), listOf(0.0, d))
    return corners.indices.map { Wall("W${it + 1}", corners[it], corners[(it + 1) % 4]) }
}

data class Opening(
    val id: String,
    val wallId: String,
    val offsetM: Double,
    val widthM: Double,
    val type: String = "door",
    val confidence: Double = 1.0,
    val confirmed: Boolean = false,
    val needsReview: Boolean = false,
    val profile: String? = null
)

internal enum class OpeningKind(val label: String, val wireType: String, val profile: String? = null) {
    DOOR("Porta", "door"),
    PASSAGE("Porta senza anta", "door", "passage"),
    ARCH("Porta ad arco", "door", "arch"),
    WINDOW("Finestra", "window")
}

internal val Opening.kind: OpeningKind
    get() = OpeningKind.entries.find { it.wireType == type && it.profile == profile }
        ?: if (type == "window") OpeningKind.WINDOW else OpeningKind.DOOR

internal fun Opening.asKind(kind: OpeningKind) = copy(
    type = kind.wireType, profile = kind.profile
)

internal fun Floorplan.forPublication(): Floorplan {
    require(syncStatus == "SYNCED") { "Aggiorna dopo la sincronizzazione dell’Edge." }
    return edited(geometry.widthM, geometry.depthM, openings).copy(review = null)
}

fun Floorplan.edited(
    width: Double,
    depth: Double,
    apertures: List<Opening>,
    items: List<Furniture> = furniture
): Floorplan {
    require(width > 0 && depth > 0 && (width * depth).isFinite()) { "Controlla le dimensioni." }
    val shape = Geometry(width, depth, geometry.ceilingHeightM, geometry.estimationMode)
    for (opening in apertures) {
        val half = opening.widthM / 2
        require(half > 0 && opening.offsetM + 1e-9 >= half &&
            opening.offsetM + half <= shape.length(opening.wallId) + 1e-9) {
            "${opening.id} esce dalla parete. Controlla centro e larghezza."
        }
        require(apertures.none {
            it.id != opening.id && it.wallId == opening.wallId &&
                abs(it.offsetM - opening.offsetM) < (it.widthM + opening.widthM) / 2 - 1e-9
        }) { "Due aperture si sovrappongono sulla parete ${opening.wallId}." }
    }
    val adjusted = items.map { it.rebase(geometry, shape) }
    for (item in adjusted) item.validate(shape)
    return copy(geometry = shape, furniture = adjusted,
        openings = apertures.map { it.copy(confirmed = true, needsReview = false) })
}

data class Layout(
    val buildingId: String,
    val name: String,
    val members: List<String>,
    val version: Int = 0,
    val rooms: List<Placement> = emptyList(),
    val connections: List<Link> = emptyList(),
    val totalAreaM2: Double = 0.0,
    val entrance: DoorRef? = null
)

data class DoorRef(val roomId: String, val doorId: String)

data class Link(
    val fromRoomId: String, val fromDoorId: String, val toRoomId: String, val toDoorId: String,
    val toOffsetM: Double? = null
)

data class Point(val x: Double, val y: Double) {
    operator fun plus(other: Point) = Point(x + other.x, y + other.y)
    operator fun minus(other: Point) = Point(x - other.x, y - other.y)
    fun rotate(degrees: Int) = when (degrees) {
        0 -> this
        90 -> Point(-y, x)
        180 -> Point(-x, -y)
        270 -> Point(y, -x)
        else -> error("Rotazione non valida")
    }
}

data class Placement(
    val roomId: String,
    val originXM: Double = 0.0,
    val originYM: Double = 0.0,
    val rotationDeg: Int = 0
) {
    fun world(point: Point) = Point(originXM, originYM) + point.rotate(rotationDeg)
    fun bounds(g: Geometry): Bounds {
        return bounds(Point(0.0, 0.0), Point(g.widthM, g.depthM))
    }

    fun bounds(start: Point, end: Point): Bounds {
        val a = world(start)
        val b = world(end)
        return Bounds(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
    }
}

data class Bounds(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width get() = right - left
    val depth get() = bottom - top

    fun union(other: Bounds) = Bounds(min(left, other.left), min(top, other.top),
        max(right, other.right), max(bottom, other.bottom))

    fun overlaps(b: Bounds) =
        min(right, b.right) - max(left, b.left) > 0.001 + 1e-10 &&
            min(bottom, b.bottom) - max(top, b.top) > 0.001 + 1e-10
}

fun Geometry.onWall(wall: String, offset: Double) = when (wall) {
    "W1" -> Point(offset, 0.0)
    "W2" -> Point(widthM, offset)
    "W3" -> Point(widthM - offset, depthM)
    "W4" -> Point(0.0, depthM - offset)
    else -> error("Parete sconosciuta")
}

data class Door(val room: Floorplan, val opening: Opening) {
    val ref get() = DoorRef(room.roomId, opening.id)
    val center get() = room.geometry.onWall(opening.wallId, opening.offsetM)
    val direction get() = (opening.wallId.last().digitToInt() - 1) * 90
}

fun Layout.freeDoors(room: Floorplan) = room.openings.filter { door ->
    door.type == "door" && door.confirmed && entrance != DoorRef(room.roomId, door.id) && connections.none {
        (it.fromRoomId == room.roomId && it.fromDoorId == door.id) ||
            (it.toRoomId == room.roomId && it.toDoorId == door.id)
    }
}.map { Door(room, it) }

fun Layout.first(room: Floorplan): Layout {
    require(rooms.isEmpty() && room.confirmed)
    return copy(rooms = listOf(Placement(room.roomId)), totalAreaM2 = room.geometry.areaM2)
}

internal fun Door.fits(other: Door) = abs(opening.widthM - other.opening.widthM) <= 0.02 + 1e-9

fun Layout.snap(a: Door, b: Door, plans: List<Floorplan>): Layout {
    require(a.room.confirmed && b.room.confirmed && a in freeDoors(a.room) && b in freeDoors(b.room)) {
        "Seleziona due porte confermate e libere."
    }
    val anchor = rooms.single { it.roomId == a.room.roomId }
    require(rooms.none { it.roomId == b.room.roomId }) { "Stanza già inserita." }
    require(a.fits(b)) {
        "Le larghezze delle porte differiscono di oltre 2 cm."
    }
    val angle = (anchor.rotationDeg + a.direction + 180 - b.direction + 360) % 360
    val origin = anchor.world(a.center) - b.center.rotate(angle)
    val next = Placement(b.room.roomId, origin.x, origin.y, angle)
    val footprint = next.bounds(b.room.geometry)
    require(rooms.none { placed ->
        footprint.overlaps(placed.bounds(plans.single { it.roomId == placed.roomId }.geometry))
    }) { "Le stanze si sovrappongono. Scegli un’altra porta." }
    val link = Link(a.room.roomId, a.opening.id, b.room.roomId, b.opening.id)
    return copy(rooms = rooms + next, connections = connections + link,
        totalAreaM2 = totalAreaM2 + b.room.geometry.areaM2)
}

fun Layout.reachable(): Set<String> {
    val seen = mutableSetOf<String>()
    val pending = ArrayDeque<String>()
    rooms.firstOrNull()?.let { pending.add(it.roomId) }
    while (pending.isNotEmpty()) {
        val id = pending.removeFirst()
        if (!seen.add(id)) continue
        for (link in connections) {
            if (link.fromRoomId == id) pending.add(link.toRoomId)
            if (link.toRoomId == id) pending.add(link.fromRoomId)
        }
    }
    return seen
}
