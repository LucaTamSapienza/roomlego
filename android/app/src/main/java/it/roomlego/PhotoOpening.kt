package it.roomlego

import kotlin.math.*

/** A manually picked jamb on one of the four walls, measured from its clockwise start. */
internal data class Jamb(val frame: Int, val u: Double, val v: Double, val wall: String, val offset: Double)

// As in Vision geometry._camera, azimuth starts at the front wall and increases clockwise.
// Only horizontal bearing is needed. The tap may be anywhere on the vertical edge.
internal fun Metadata.jamb(index: Int, u: Double, v: Double, aspect: Double, room: Geometry): Jamb? {
    if (mode != "assisted") return null
    val frame = frames.getOrNull(index) ?: return null
    if (frame.index != index || u !in 0.0..1.0 || v !in 0.0..1.0 ||
        captureFovDeg !in 1.0..179.0 || !aspect.isFinite() || aspect <= 0.0) return null
    val yaw = Math.toRadians(frame.azimuthDeg)
    val pitch = Math.toRadians(frame.pitchDeg)
    val roll = Math.toRadians(frame.rollDeg)
    val k = 2 * tan(Math.toRadians(captureFovDeg / 2))
    val x = (u - .5) * k
    val y = (.5 - v) * k / aspect
    val horizontal = x * cos(roll) - y * sin(roll)
    val vertical = y * cos(roll) + x * sin(roll)
    val forward = cos(pitch) - vertical * sin(pitch)
    if (forward <= 1e-6) return null
    val angle = yaw + atan2(horizontal, forward)
    val dx = sin(angle)
    val dy = -cos(angle)
    val w = room.widthM
    val d = room.depthM
    val cx = calibration?.let { it.xM + it.radiusM * sin(yaw) } ?: (w / 2)
    val cy = calibration?.let { it.yM - it.radiusM * cos(yaw) } ?: (d / 2)
    if (cx <= 0 || cy <= 0 || cx >= w || cy >= d) return null
    val tx = if (abs(dx) < 1e-9) Double.POSITIVE_INFINITY else (if (dx > 0) w - cx else -cx) / dx
    val ty = if (abs(dy) < 1e-9) Double.POSITIVE_INFINITY else (if (dy > 0) d - cy else -cy) / dy
    val t = min(tx, ty)
    if (!t.isFinite() || t <= 0) return null
    val px = (cx + t * dx).coerceIn(0.0, w)
    val py = (cy + t * dy).coerceIn(0.0, d)
    val (wall, offset) = when {
        tx < ty && dx > 0 -> "W2" to py
        tx < ty -> "W4" to (d - py)
        dy > 0 -> "W3" to (w - px)
        else -> "W1" to px
    }
    return Jamb(index, u, v, wall, offset)
}

internal fun Floorplan.fromJambs(a: Jamb, b: Jamb, type: String, replaceId: String? = null): Opening {
    require(type == "door" || type == "window")
    require(a.wall == b.wall) { "I due bordi cadono su pareti diverse. Prova una vista più frontale." }
    val width = abs(a.offset - b.offset)
    require(width >= .2) { "Bordi troppo vicini. Segna il lato opposto." }
    require(if (replaceId == null) openings.size < 256 else openings.any { it.id == replaceId })
    val id = replaceId ?: nextOpeningId(type)
    val candidate = Opening(id, a.wall, (a.offset + b.offset) / 2, width, type,
        confidence = 0.0, needsReview = true)
    require(PlanElement.Aperture(id) !in replace(candidate).invalidTargets()) {
        "Spazio occupato. Apri l’apertura esistente per correggerla o scegli altri bordi."
    }
    return candidate
}
