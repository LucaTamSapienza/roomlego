package it.roomlego

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal data class FloorPoint(val x: Double, val y: Double, val z: Double) {
    fun distance(other: FloorPoint) = hypot(x - other.x, z - other.z)
}

// ARCore uses metres and a vertical Y axis. Read all poses from the same
// frame since the world coordinate system can change as tracking improves.
internal fun floorDimensions(corners: List<FloorPoint>): Dimensions? {
    if (corners.size != 4 || corners.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() }) return null
    if (corners.maxOf { it.y } - corners.minOf { it.y } > 0.12) return null
    val lengths = corners.mapIndexed { i, p -> p.distance(corners[(i + 1) % 4]) }
    if (lengths.any { it !in 0.8..100.0 }) return null
    fun similar(a: Double, b: Double) = abs(a - b) <= max(0.10, 0.12 * min(a, b))
    if (!similar(lengths[0], lengths[2]) || !similar(lengths[1], lengths[3])) return null
    if (!similar(corners[0].distance(corners[2]), corners[1].distance(corners[3]))) return null
    for (i in corners.indices) {
        val p = corners[i]
        val a = corners[(i + 3) % 4]
        val b = corners[(i + 1) % 4]
        val dot = (a.x - p.x) * (b.x - p.x) + (a.z - p.z) * (b.z - p.z)
        // Each angle must be within about 12 degrees of square.
        if (abs(dot) > 0.21 * lengths[i] * lengths[(i + 3) % 4]) return null
    }
    return Dimensions((lengths[0] + lengths[2]) / 2, (lengths[1] + lengths[3]) / 2)
}

internal data class Aim(val u: Float, val v: Float)
internal val centreAim = Aim(.5f, .5f)

// Project against the frame visible at touch-down. The renderer reuses its
// matrix buffers and the phone can move between pressing and lifting a finger.
internal class FloorProjection(
    inverse: FloatArray,
    private val groundY: Double,
    private val count: Int,
    private val timeMs: Long
) {
    private val matrix = inverse.copyOf()

    fun point(aim: Aim, currentCount: Int, nowMs: Long): FloorPoint? {
        if (count != currentCount || nowMs - timeMs !in 0L..500L) return null
        return floorPointAt(matrix, aim, groundY)
    }
}

// Column-major OpenGL projection. Clip line segments before dividing by w,
// otherwise a corner behind the camera appears across the room.
internal data class ClipPoint(val x: Double, val y: Double, val w: Double) {
    fun onScreen(): Aim? {
        if (w < .03 || abs(x) > w || abs(y) > w) return null
        return Aim((.5 + .5 * x / w).toFloat(), (.5 - .5 * y / w).toFloat())
    }

    fun segment(b: ClipPoint): Pair<Aim, Aim>? {
        var low = 0.0
        var high = 1.0
        fun clip(a: Double, z: Double): Boolean {
            if (a < 0 && z < 0) return false
            if (a < 0) low = max(low, a / (a - z))
            if (z < 0) high = min(high, a / (a - z))
            return low < high
        }
        if (!clip(w - .03, b.w - .03) || !clip(w + x, b.w + b.x) || !clip(w - x, b.w - b.x) ||
            !clip(w + y, b.w + b.y) || !clip(w - y, b.w - b.y)) return null
        fun at(t: Double): Aim {
            val scale = .5 / (w + (b.w - w) * t)
            return Aim((.5 + (x + (b.x - x) * t) * scale).toFloat(),
                       (.5 - (y + (b.y - y) * t) * scale).toFloat())
        }
        return at(low) to at(high)
    }
}

internal fun FloorPoint.project(m: FloatArray): ClipPoint {
    fun component(i: Int) = m[i] * x + m[4+i] * y + m[8+i] * z + m[12+i]
    return ClipPoint(component(0), component(1), component(3))
}

// Extend a measured floor to its wall boundary. The last few centimetres
// are usually outside the polygon of ARCore's observed floor features.
internal fun floorPointAt(inverse: FloatArray, aim: Aim, groundY: Double): FloorPoint? {
    if (aim.u !in 0f..1f || aim.v !in 0f..1f || !groundY.isFinite()) return null
    fun rayPoint(z: Double): FloorPoint? {
        fun component(i: Int) = inverse[i] * (2.0 * aim.u - 1) +
            inverse[4+i] * (1.0 - 2 * aim.v) + inverse[8+i] * z + inverse[12+i]
        val w = component(3)
        if (!w.isFinite() || abs(w) < 1e-8) return null
        return FloorPoint(component(0)/w, component(1)/w, component(2)/w)
    }
    val start = rayPoint(-1.0) ?: return null
    val through = rayPoint(0.0) ?: return null
    val drop = start.y - through.y
    if (drop <= 1e-6 || start.y <= groundY) return null
    val t = (start.y - groundY) / drop
    val point = FloorPoint(start.x + (through.x - start.x) * t, groundY, start.z + (through.z - start.z) * t)
    return point.takeIf { it.distance(start) <= 8.0 }
}

// A slightly skewed quadrilateral can still yield useful approximate sizes.
// Reject crossed sides, repeated corners, extreme angles and inconsistent levels.
internal fun approximateRoom(points: List<FloorPoint>): Dimensions? {
    floorDimensions(points)?.let { return it }
    if (points.size != 4 || points.any { !it.y.isFinite() } ||
        points.maxOf { it.y } - points.minOf { it.y } > .22) return null
    val lengths = points.mapIndexed { i, p -> p.distance(points[(i+1)%4]) }
    if (lengths.any { it !in .5..100.0 }) return null
    var orientation = 0.0
    for (i in points.indices) {
        val p = points[i]
        val a = points[(i+3)%4]
        val b = points[(i+1)%4]
        val cross = ((a.x-p.x)*(b.z-p.z) - (b.x-p.x)*(a.z-p.z)) / (lengths[i]*lengths[(i+3)%4])
        if (abs(cross) < .82 || cross * orientation < 0) return null
        orientation = cross
        val other = lengths[(i+2)%4]
        if (abs(lengths[i] - other) > max(.35, .3 * max(lengths[i], other))) return null
    }
    return Dimensions((lengths[0]+lengths[2])/2, (lengths[1]+lengths[3])/2)
}

internal data class RulerLine(val start: Aim, val end: Aim, val metres: Double, val preview: Boolean)
internal data class RulerDrawing(
    val points: List<Aim?> = emptyList(),
    val lines: List<RulerLine> = emptyList(),
    val floor: List<FloorPoint> = emptyList(),
    val liveLength: Double? = null
)

internal fun rulerDrawing(points: List<FloorPoint>, cursor: FloorPoint?, matrix: FloatArray): RulerDrawing {
    val clips = points.map { it.project(matrix) }
    val edges = mutableListOf<RulerLine>()
    val liveLength = if (cursor != null && points.isNotEmpty()) points.last().distance(cursor) else null
    for (i in points.indices) {
        val live = i == points.lastIndex && points.size < 4
        val end = if (live) cursor?.project(matrix) ?: continue else clips[(i+1)%points.size]
        val line = clips[i].segment(end) ?: continue
        val distance = if (live) liveLength!! else points[i].distance(points[(i+1)%points.size])
        edges.add(RulerLine(line.first, line.second, distance, live))
    }
    return RulerDrawing(clips.map { it.onScreen() }, edges, points, liveLength)
}
