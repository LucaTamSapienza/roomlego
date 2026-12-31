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
