package it.roomlego

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.PI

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

internal enum class Layer3D { FLOOR, BASE, WALL, FURNITURE }

internal data class Volume3D(
    val base: Bounds, val bottom: Double, val top: Double, val color: Int,
    val outward: Point? = null, val layer: Layer3D = Layer3D.FLOOR, val room: Int = 0,
    val target: PlanElement? = null
)

internal enum class ViewMode3D(val label: String) {
    PERSPECTIVE("3D"), TOP("Dall’alto"), OPENINGS("Varchi")
}

internal data class View3D(
    val mode: ViewMode3D = ViewMode3D.PERSPECTIVE,
    val room: Int? = null,
    val furniture: Boolean = true,
    val camera: Orbit3D = Orbit3D()
) {
    fun shows(layer: Layer3D, outward: Point?) = when (layer) {
        Layer3D.WALL -> mode == ViewMode3D.PERSPECTIVE && camera.visible(outward)
        Layer3D.FURNITURE -> furniture && camera.visible(outward)
        else -> true
    }

    fun move(dx: Float, dy: Float, factor: Float): View3D {
        val next = camera.move(dx, dy, factor)
        if (mode != ViewMode3D.TOP) return copy(camera = next)
        // Durante il pinch il centro delle dita può spostarsi di qualche pixel.
        if (factor != 1f || (dx == 0f && dy == 0f)) return copy(camera = camera.copy(zoom = next.zoom))
        return copy(camera = next, mode = ViewMode3D.PERSPECTIVE)
    }
}

internal data class Scene3D(val volumes: List<Volume3D>) {
    val bounds = volumes.map { it.base }.reduce(Bounds::union)
    val bottom = volumes.minOf { it.bottom }
    val top = volumes.maxOf { it.top }

    // Le coordinate inviate alla GPU sono centrate per conservare precisione anche lontano dall'origine.
    val center = Point(bounds.left + bounds.width / 2, bounds.top + bounds.depth / 2)
    val middle = (bottom + top) / 2

    // I limiti dei gruppi sono calcolati una sola volta, anche per edifici con molti arredi.
    internal val groups = volumes.groupBy { Triple(it.room, it.layer, it.outward) }.map { (key, blocks) ->
        Frame3D(key.first, key.second, key.third, blocks.map { it.base }.reduce(Bounds::union),
            blocks.minOf { it.bottom }, blocks.maxOf { it.top }, blocks)
    }

    fun preset(view: View3D, aspect: Float): View3D {
        val floor = groups.filter { it.layer == Layer3D.FLOOR && (view.room == null || view.room == it.room) }
            .map { it.bounds }.reduce(Bounds::union)
        val turn = if ((floor.width > floor.depth) != (aspect >= 1f)) PI / 2 else 0.0
        val camera = when (view.mode) {
            ViewMode3D.PERSPECTIVE -> Orbit3D(yaw = turn + 0.36, elevation = 0.96)
            ViewMode3D.TOP -> Orbit3D(yaw = 0.0, elevation = PI / 2)
            ViewMode3D.OPENINGS -> Orbit3D(yaw = turn + 0.18, elevation = 1.18)
        }
        return view.copy(camera = camera)
    }

    fun projection(camera: Orbit3D, aspect: Float) = projection(View3D(camera = camera), aspect)

    fun projection(view: View3D, aspect: Float): FloatArray {
        val camera = view.camera
        val (x, y) = camera.right
        val s = sin(camera.elevation)
        val c = cos(camera.elevation)
        var left = Double.POSITIVE_INFINITY
        var right = Double.NEGATIVE_INFINITY
        var low = Double.POSITIVE_INFINITY
        var high = Double.NEGATIVE_INFINITY
        for (frame in groups) {
            if (view.room != null && frame.room != view.room) continue
            if (!view.shows(frame.layer, frame.outward)) continue
            val b = frame.bounds
            val dx = b.left - center.x + b.width / 2
            val dy = b.top - center.y + b.depth / 2
            val horizontal = x * dx + y * dy
            val vertical = (y * dx - x * dy) * s
            val width = (abs(x) * b.width + abs(y) * b.depth) / 2
            val depth = (abs(y) * b.width + abs(x) * b.depth) * s / 2
            left = minOf(left, horizontal - width)
            right = maxOf(right, horizontal + width)
            low = minOf(low, vertical - depth + (frame.bottom - middle) * c)
            high = maxOf(high, vertical + depth + (frame.top - middle) * c)
        }
        val halfHeight = maxOf((right - left) / aspect, high - low) * 0.55 / camera.zoom
        val halfWidth = halfHeight * aspect
        val radius = hypot(hypot(bounds.width, bounds.depth), top - bottom) * 0.51
        // Matrice per colonne. La profondità diminuisce verso la camera.
        return floatArrayOf(
            (x / halfWidth).toFloat(), (y * s / halfHeight).toFloat(), (y * c / radius).toFloat(), 0f,
            (y / halfWidth).toFloat(), (-x * s / halfHeight).toFloat(), (-x * c / radius).toFloat(), 0f,
            0f, (c / halfHeight).toFloat(), (-s / radius).toFloat(), 0f,
            (-(left + right) / (2 * halfWidth)).toFloat(), (-(low + high) / (2 * halfHeight)).toFloat(), 0f, 1f
        )
    }
}

internal data class Frame3D(
    val room: Int, val layer: Layer3D, val outward: Point?, val bounds: Bounds,
    val bottom: Double, val top: Double, val blocks: List<Volume3D>
)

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
        volumes += Volume3D(floor, -slab, -slab * 0.3, 0x52647F, room = index)
        val boards = (g.depthM / 0.25).toInt().coerceIn(1, 64)
        val wood = listOf(0xEEDCC2, 0xE9D5B8, 0xEFDDC4, 0xEBD8BE)
        for (i in 0 until boards) {
            val a = g.depthM * i / boards
            val b = g.depthM * (i + 1) / boards
            val board = placement.bounds(Point(0.0, a), Point(g.widthM, b))
            volumes += Volume3D(board, -slab * 0.3, 0.0, wood[(i + index) % wood.size], room = index)
        }
        val wallDepth = minOf(0.1, g.widthM * 0.08, g.depthM * 0.08)
        for (i in 0..3) {
            val wall = "W${i + 1}"
            val origin = placement.world(g.onWall(wall, 0.0))
            val angle = (placement.rotationDeg + i * 90) % 360
            val openings = plan.openings.filter { it.wallId == wall }
            addWall(volumes, origin, angle, g.length(wall), height, openings, wallDepth, index, wall)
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
            val first = volumes.size
            addFurniture3D(volumes, placement,
                item.copy(xM = item.xM + delta.x, yM = item.yM + delta.y),
                height, outward, supportHeight(item, plan.furniture), index)
            val target = PlanElement.Item(item.id)
            for (i in first until volumes.size) volumes[i] = volumes[i].copy(target = target)
        }
    }
    return Scene3D(volumes)
}

internal const val PASSAGE_3D = 0x078D93
internal const val DOOR_3D = 0x168268
internal const val WINDOW_3D = 0x2689C0

private fun addWall(
    volumes: MutableList<Volume3D>, origin: Point, angle: Int, length: Double,
    height: Double, openings: List<Opening>, thickness: Double, room: Int, wallId: String
) {
    val wall = PlanElement.Wall(wallId)
    val outward = Point(0.0, -1.0).rotate(angle)
    val cut = minOf(0.16, height * 0.1)
    val lintel = minOf(2.1, height * 0.86)
    val sill = minOf(0.9, lintel * 0.45)
    val cap = minOf(0.035, (height - lintel) * 0.25)
    val wallColor = 0xF8F9FC
    val trim = 0x536785

    fun block(
        a: Double, b: Double, low: Double, high: Double, color: Int, hide: Boolean = true,
        front: Double = 0.0, back: Double = thickness, target: PlanElement = wall
    ) {
        if (a >= b || low >= high) return
        val start = origin + Point(a, front).rotate(angle)
        val end = origin + Point(b, back).rotate(angle)
        val base = Bounds(minOf(start.x, end.x), minOf(start.y, end.y),
            maxOf(start.x, end.x), maxOf(start.y, end.y))
        volumes += Volume3D(base, low, high, color, if (hide) outward else null,
            if (hide) Layer3D.WALL else Layer3D.BASE, room, target)
    }

    fun solid(a: Double, b: Double, top: Double, window: PlanElement.Aperture? = null) {
        block(a, b, 0.0, cut, trim, false)
        if (window != null) block(a, b, cut, cut + cap, WINDOW_3D, false, target = window)
        block(a, b, if (window != null) cut + cap else cut, top - cap, wallColor)
        block(a, b, top - cap, top, trim)
    }

    var cursor = 0.0
    for (opening in openings.sortedBy { it.offsetM }) {
        if (!opening.widthM.isFinite() || !opening.offsetM.isFinite() || opening.widthM <= 0) continue
        val a = maxOf(cursor, opening.offsetM - opening.widthM / 2)
        val b = minOf(length, opening.offsetM + opening.widthM / 2)
        if (a >= b) continue
        solid(cursor, a, height)
        val target = PlanElement.Aperture(opening.id)
        block(a, b, height - cap, height, trim)
        if (opening.kind == OpeningKind.ARCH || opening.kind == OpeningKind.PASSAGE) {
            // Keep the passage clear. Only the thin threshold survives the wall cut.
            block(a, b, 0.0, 0.012, PASSAGE_3D, false, target = target)
            val arch = opening.kind == OpeningKind.ARCH
            val rise = if (arch) minOf((b - a) * .5, lintel * .25) else 0.0
            val crown = lintel + minOf(rise * .45, (height - cap - lintel) * .65)
            val slices = if (arch) 32 else 1
            for (i in 0 until slices) {
                val u = (i + .5) * 2 / slices - 1
                val bottom = crown - rise * (1 - kotlin.math.sqrt(1 - u * u))
                val x0 = a + (b - a) * i / slices
                val x1 = a + (b - a) * (i + 1) / slices
                block(x0, x1, bottom, bottom + cap, PASSAGE_3D, target = target)
                block(x0, x1, bottom + cap, height - cap, wallColor)
            }
            cursor = b
            continue
        }
        block(a, b, lintel, height - cap, wallColor)
        val window = opening.type == "window"
        val frame = if (window) WINDOW_3D else DOOR_3D
        val low = if (window) sill else 0.0
        val edge = minOf(0.045, (b - a) * 0.12, (lintel - low) * 0.08)
        if (window) {
            solid(a, b, sill, target)
            block(a, b, sill, sill + edge, frame, target = target)
            block(a + edge, b - edge, sill + edge, lintel - edge, 0xA7D9EB,
                front = thickness * 0.45, back = thickness * 0.55, target = target)
            val mid = (a + b) / 2
            block(mid - edge / 2, mid + edge / 2, sill + edge, lintel - edge, frame, target = target)
        } else {
            block(a, b, 0.0, cut * 0.18, frame, false, target = target)
            // Gli stipiti restano visibili quando la parete viene tagliata.
            block(a, a + edge, cut * 0.18, cut, frame, false, target = target)
            block(b - edge, b, cut * 0.18, cut, frame, false, target = target)
        }
        val start = if (window) low else cut
        block(a, a + edge, start, lintel - edge, frame, target = target)
        block(b - edge, b, start, lintel - edge, frame, target = target)
        block(a, b, lintel - edge, lintel, frame, target = target)
        cursor = b
    }
    solid(cursor, length, height)
}
