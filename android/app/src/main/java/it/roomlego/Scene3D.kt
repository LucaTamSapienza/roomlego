package it.roomlego

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.abs
import kotlin.math.hypot

internal data class Room3D(val placement: Placement, val plan: Floorplan)

internal fun rooms3D(placements: List<Placement>, plans: List<Floorplan>): List<Room3D> {
    val byId = plans.associateBy { it.roomId }
    return placements.mapNotNull { p ->
        val plan = byId[p.roomId] ?: return@mapNotNull null
        val g = plan.geometry
        if (p.rotationDeg !in listOf(0, 90, 180, 270) ||
            !p.originXM.isFinite() || !p.originYM.isFinite() ||
            !g.widthM.isFinite() || !g.depthM.isFinite() || g.widthM <= 0 || g.depthM <= 0
        ) return@mapNotNull null
        Room3D(p, plan)
    }
}

internal data class Volume3D(
    val base: Bounds, val bottom: Double, val top: Double, val color: Int,
    val outward: Point? = null
)

internal data class Scene3D(val volumes: List<Volume3D>) {
    val bounds = volumes.map { it.base }.reduce(Bounds::union)
    val bottom = volumes.minOf { it.bottom }
    val top = volumes.maxOf { it.top }

    // Le coordinate inviate alla GPU sono centrate per conservare precisione anche lontano dall'origine.
    val center = Point(bounds.left + bounds.width / 2, bounds.top + bounds.depth / 2)
    val middle = (bottom + top) / 2

    fun projection(camera: Orbit3D, aspect: Float): FloatArray {
        val (x, y) = camera.right
        val s = sin(camera.elevation)
        val c = cos(camera.elevation)
        val width = abs(x) * bounds.width + abs(y) * bounds.depth
        val depth = abs(y) * bounds.width + abs(x) * bounds.depth
        val height = top - bottom
        val halfHeight = maxOf(width / aspect, depth * s + height * c) * 0.56 / camera.zoom
        val halfWidth = halfHeight * aspect
        val radius = hypot(hypot(bounds.width, bounds.depth), height) / 2
        // Matrice per colonne. La profondità diminuisce verso la camera.
        return floatArrayOf(
            (x / halfWidth).toFloat(), (y * s / halfHeight).toFloat(), (y * c / radius).toFloat(), 0f,
            (y / halfWidth).toFloat(), (-x * s / halfHeight).toFloat(), (-x * c / radius).toFloat(), 0f,
            0f, (c / halfHeight).toFloat(), (-s / radius).toFloat(), 0f,
            0f, 0f, 0f, 1f
        )
    }
}

internal data class Orbit3D(val yaw: Double = 0.55, val elevation: Double = 0.84, val zoom: Double = 1.0) {
    val right = Point(cos(yaw), sin(yaw))
    val towards = Point(-right.y, right.x)

    fun move(dx: Float, dy: Float, factor: Float) = Orbit3D(
        (yaw - dx * 0.008) % (2 * Math.PI),
        (elevation + dy * 0.006).coerceIn(0.35, 1.54),
        (zoom * factor).coerceIn(0.7, 5.0)
    )

    fun visible(outward: Point?) = outward == null ||
        outward.x * towards.x + outward.y * towards.y <= 1e-6
}

internal fun buildScene3D(rooms: List<Room3D>): Scene3D {
    val volumes = mutableListOf<Volume3D>()
    for ((index, room) in rooms.withIndex()) {
        val (placement, plan) = room
        val g = plan.geometry
        val height = g.ceilingHeightM.takeIf { it.isFinite() && it > 0 } ?: 2.8
        val floor = placement.bounds(g)
        val slab = minOf(0.14, height * 0.08)
        volumes += Volume3D(floor, -slab, 0.0, 0x779198)
        val boards = (g.depthM / 0.25).toInt().coerceIn(1, 64)
        val wood = listOf(0xEAD5B5, 0xE4CDA9, 0xE8D1AF, 0xEBD7B8)
        for (i in 0 until boards) {
            val a = g.depthM * i / boards
            val b = g.depthM * (i + 1) / boards
            val board = placement.bounds(Point(0.0, a), Point(g.widthM, b))
            volumes += Volume3D(board, -slab * 0.3, slab * 0.03, wood[(i + index) % wood.size])
        }
        val wallDepth = minOf(0.1, g.widthM * 0.08, g.depthM * 0.08)
        for (i in 0..3) {
            val wall = "W${i + 1}"
            val origin = placement.world(g.onWall(wall, 0.0))
            val angle = (placement.rotationDeg + i * 90) % 360
            val openings = plan.openings.filter { it.wallId == wall }
            addWall(volumes, origin, angle, g.length(wall), height, openings, wallDepth)
        }
        for (item in plan.furniture) {
            if (item.wallId !in setOf("W1", "W2", "W3", "W4") ||
                !item.xM.isFinite() || !item.yM.isFinite() ||
                listOf(item.wM, item.dM, item.hM).any { it <= 0 || !it.isFinite() }
            ) continue
            // The walls extend into the room. Keep panels on their visible face
            // and cut them away together with the wall when orbiting.
            val back = when (item.wallId) {
                "W1" -> item.yM
                "W2" -> g.widthM - item.xM
                "W3" -> g.depthM - item.yM
                else -> item.xM
            } - item.dM / 2
            val mounted = furnitureCatalog[item.type]?.suspended == true && back <= wallDepth
            val inset = if (mounted) wallDepth - back else 0.0
            val delta = Point(0.0, inset).rotate(item.angle)
            val outward = if (mounted) Point(0.0, -1.0).rotate((item.angle + placement.rotationDeg) % 360) else null
            addFurniture3D(volumes, placement,
                item.copy(xM = item.xM + delta.x, yM = item.yM + delta.y),
                height, outward, supportHeight(item, plan.furniture))

        }
    }
    return Scene3D(volumes)
}

private fun addWall(
    volumes: MutableList<Volume3D>, origin: Point, angle: Int, length: Double,
    height: Double, openings: List<Opening>, thickness: Double
) {
    val outward = Point(0.0, -1.0).rotate(angle)
    val cut = minOf(0.16, height * 0.1)
    val lintel = minOf(2.1, height * 0.86)
    val sill = minOf(0.9, lintel * 0.45)
    val cap = minOf(0.035, (height - lintel) * 0.25)
    val wallColor = 0xF5F2E9
    val trim = 0x93ADB0

    fun block(
        a: Double, b: Double, low: Double, high: Double, color: Int, hide: Boolean = true,
        front: Double = 0.0, back: Double = thickness
    ) {
        if (a >= b || low >= high) return
        val start = origin + Point(a, front).rotate(angle)
        val end = origin + Point(b, back).rotate(angle)
        val base = Bounds(minOf(start.x, end.x), minOf(start.y, end.y),
            maxOf(start.x, end.x), maxOf(start.y, end.y))
        volumes += Volume3D(base, low, high, color, if (hide) outward else null)
    }

    fun solid(a: Double, b: Double, top: Double, sillFrame: Int? = null) {
        block(a, b, 0.0, cut, trim, false)
        if (sillFrame != null) block(a, b, cut, cut + cap, sillFrame, false)
        block(a, b, if (sillFrame != null) cut + cap else cut, top - cap, wallColor)
        block(a, b, top - cap, top, trim)
    }

    var cursor = 0.0
    for (opening in openings.sortedBy { it.offsetM }) {
        if (!opening.widthM.isFinite() || !opening.offsetM.isFinite() || opening.widthM <= 0) continue
        val a = maxOf(cursor, opening.offsetM - opening.widthM / 2)
        val b = minOf(length, opening.offsetM + opening.widthM / 2)
        if (a >= b) continue
        solid(cursor, a, height)
        block(a, b, lintel, height - cap, wallColor)
        block(a, b, height - cap, height, trim)
        val window = opening.type == "window"
        val frame = if (window) 0x579AB9 else 0x4C9581
        val low = if (window) sill else 0.0
        val edge = minOf(0.045, (b - a) * 0.12, (lintel - low) * 0.08)
        if (window) {
            solid(a, b, sill, frame)
            block(a, b, sill, sill + edge, frame)
            block(a + edge, b - edge, sill + edge, lintel - edge, 0xA7D9EB,
                front = thickness * 0.45, back = thickness * 0.55)
            val mid = (a + b) / 2
            block(mid - edge / 2, mid + edge / 2, sill + edge, lintel - edge, frame)
        } else {
            block(a, b, 0.0, cut * 0.12, frame, false)
        }
        block(a, a + edge, low, lintel - edge, frame)
        block(b - edge, b, low, lintel - edge, frame)
        block(a, b, lintel - edge, lintel, frame)
        cursor = b
    }
    solid(cursor, length, height)
}
