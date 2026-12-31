package it.roomlego

import kotlin.math.asin
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

const val FRAME_COUNT = 8
const val VIDEO_FRAME_COUNT = 16

fun isSharp(variance: Double) = variance >= 80.0

data class Pose(val heading: Double, val pitch: Double, val roll: Double) {
    fun relativeTo(origin: Pose) = (heading - origin.heading + 360.0) % 360.0

    companion object {
        // La camera posteriore guarda lungo -Z del dispositivo. La matrice
        // trasforma gli assi del telefono nel riferimento del sensore.
        fun fromMatrix(matrix: FloatArray): Pose? {
            val east = -matrix[2].toDouble()
            val north = -matrix[5].toDouble()
            if (hypot(east, north) < 0.1) return null
            return Pose(
                heading = (Math.toDegrees(atan2(east, north)) + 360.0) % 360.0,
                pitch = Math.toDegrees(asin(-matrix[8].toDouble().coerceIn(-1.0, 1.0))),
                roll = Math.toDegrees(atan2(matrix[6].toDouble(), matrix[7].toDouble()))
            )
        }
    }
}

fun targetAngle(index: Int) = index * 360 / FRAME_COUNT

internal data class CaptureField(val horizontalFov: Double, val heightOverWidth: Double) {
    // Estimate at the bottom centre of the photo, assuming a flat floor and
    // a rectilinear camera held at the declared lens height.
    fun floorDistance(pose: Pose, cameraHeightM: Double = 1.45): Double? {
        if (horizontalFov <= 0 || horizontalFov >= 180 || !horizontalFov.isFinite() ||
            heightOverWidth <= 0 || !heightOverWidth.isFinite()) return null
        val halfWidth = tan(Math.toRadians(horizontalFov / 2))
        val halfHeight = halfWidth * heightOverWidth
        val pitch = Math.toRadians(pose.pitch)
        val roll = Math.toRadians(pose.roll)
        // The bottom ray is one focal length forward and half a frame down.
        val down = halfHeight * cos(roll)
        val verticalDrop = down * cos(pitch) - sin(pitch)
        if (verticalDrop <= 1e-9) return null
        val forward = cos(pitch) + down * sin(pitch)
        val sideways = halfHeight * sin(roll)
        return cameraHeightM * hypot(forward, sideways) / verticalDrop
    }
}

// Leave room for a typical half-metre desk in front of the nearest wall.
// Keep one target throughout the sweep to preserve overlap between photos.
internal fun floorTarget(room: Dimensions) =
    (minOf(room.width, room.depth) / 2 - 0.5).coerceIn(1.2, 1.8)

internal fun framingHint(
    pose: Pose, field: CaptureField?, target: Double = 1.45, cameraHeightM: Double = 1.45
): String = when {
    abs(pose.roll) > 5 -> "Raddrizza il telefono."
    pose.pitch < -20 -> "Punta più in alto."
    // Avoid sacrificing the upper half of the room with a narrow lens.
    pose.pitch > 0 || (pose.pitch > -18 && (field?.floorDistance(pose, cameraHeightM) ?: 0.0) > target) ->
        "Punta più in basso."
    else -> "Mantieni l’inclinazione."
}

internal fun videoAngle(index: Int) = index * 360.0 / VIDEO_FRAME_COUNT

fun correction(target: Int, actual: Double) = correction(target.toDouble(), actual)

internal fun correction(target: Double, actual: Double) = (target - actual + 540.0) % 360.0 - 180.0

// Scarto circolare dalla posa della prima inquadratura, dopo il riallineamento visivo.
fun closureError(origin: Pose, current: Pose) = abs(correction(0, current.relativeTo(origin)))

fun closureSummary(degrees: Double, partial: Boolean = false): String {
    val value = String.format(java.util.Locale.ITALY, "%.1f", degrees)
    val warning = if (degrees > 5) " · oltre 5°" else ""
    return if (partial) "Scarto dal riallineamento $value°$warning"
    else "Scarto di chiusura stimato $value°$warning"
}


// The first frame sets the tilt for the whole sweep. Keep both the
// lintels and the thresholds in view, allowing a little sensor noise.
internal val openingTarget = -10..0

internal fun openingGuidance(pitch: Double): String? = when {
    pitch < -18.0 -> "Punta più in alto per includere la parte alta delle porte."
    pitch > 5.0 -> "Punta più in basso per includere le soglie."
    else -> null
}

internal fun openingHint(pitch: Double): String = openingGuidance(pitch) ?: when {
    pitch.roundToInt() < openingTarget.first -> "Alza di poco l’inquadratura."
    pitch.roundToInt() > openingTarget.last -> "Abbassa di poco l’inquadratura."
    else -> "Inquadra porte e finestre per intero."
}
