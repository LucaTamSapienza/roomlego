package it.roomlego

import kotlin.math.hypot
import kotlin.math.sqrt

internal class CasaProjection private constructor(
    private val bounds: Bounds, rooms: List<Room3D>, val overhead: Boolean,
    width: Double, height: Double, itemHeight: Double? = null
) {
    constructor(rooms: List<Room3D>, overhead: Boolean, width: Double, height: Double) : this(
        rooms.map { it.placement.bounds(it.plan.geometry) }.reduce(Bounds::union), rooms, overhead, width, height
    )

    constructor(spec: FurnitureSpec, width: Double, height: Double) : this(
        Bounds(0.0, 0.0, spec.width, spec.depth), emptyList(), false, width, height, spec.height
    )

    private val center = Point(bounds.left + bounds.width / 2, bounds.top + bounds.depth / 2)
    private val cosine = if (overhead) 1.0 else .8
    private val sine = if (overhead) 0.0 else .6
    private val tilt = if (overhead) 1.0 else .59
    private val rise = sqrt(1 - tilt * tilt)
    private val wallLimit = if (rooms.size == 1) 2.45 else 1.42
    private val span = cosine * bounds.width + sine * bounds.depth
    private val depth = tilt * (sine * bounds.width + cosine * bounds.depth)
    private val extra = if (overhead) 0.0 else ((itemHeight ?: rooms.maxOf(::wallHeight)) + .16) * rise
    val scale = minOf(width / span, height / (depth + extra)) * if (overhead) .94 else .91
    private val origin = Point(width / 2, height / 2 + (extra - .32 * rise) * scale / 2)

    fun wallHeight(room: Room3D): Double {
        val g = room.plan.geometry
        return minOf(wallLimit, g.ceilingHeightM.takeIf { it.isFinite() && it > 0 } ?: 2.8,
            hypot(g.widthM, g.depthM) * .46)
    }

    fun depth(p: Point) = (p.x - center.x) * sine + (p.y - center.y) * cosine

    fun project(p: Point, z: Double = 0.0): Point {
        val dx = p.x - center.x
        val dy = p.y - center.y
        return Point(origin.x + (dx * cosine - dy * sine) * scale,
            origin.y + (depth(p) * tilt - z * rise) * scale)
    }

    fun anchor(room: Room3D): Point {
        val g = room.plan.geometry
        return project(room.placement.world(Point(g.widthM / 2, g.depthM / 2)), wallHeight(room) * .33)
    }

    fun hit(rooms: List<Room3D>, screen: Point): String? {
        val x = (screen.x - origin.x) / scale
        val y = (screen.y - origin.y) / (scale * tilt)
        val floor = Point(center.x + cosine * x + sine * y, center.y - sine * x + cosine * y)
        val direct = rooms.firstOrNull {
            val b = it.placement.bounds(it.plan.geometry)
            floor.x in b.left..b.right && floor.y in b.top..b.bottom
        }
        if (direct != null || overhead) return direct?.plan?.roomId
        // Anche la parte di parete che sporge sopra il pavimento può ricevere un tocco.
        return rooms.filter {
            val b = it.placement.bounds(it.plan.geometry)
            val limit = wallHeight(it) * rise / tilt
            val start = maxOf((b.left - floor.x) / sine, (b.top - floor.y) / cosine)
            val end = minOf((b.right - floor.x) / sine, (b.bottom - floor.y) / cosine)
            maxOf(0.0, start) <= minOf(limit, end)
        }.maxByOrNull {
            val b = it.placement.bounds(it.plan.geometry)
            depth(Point(b.right, b.bottom))
        }?.plan?.roomId
    }
}
