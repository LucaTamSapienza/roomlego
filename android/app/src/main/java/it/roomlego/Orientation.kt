package it.roomlego

import kotlin.math.asin
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

const val FRAME_COUNT = 8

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

fun correction(target: Int, actual: Double) = (target - actual + 540.0) % 360.0 - 180.0

// Scarto circolare dalla posa della prima inquadratura, dopo il riallineamento visivo.
fun closureError(origin: Pose, current: Pose) = abs(correction(0, current.relativeTo(origin)))

fun closureSummary(degrees: Double, partial: Boolean = false): String {
    val value = String.format(java.util.Locale.ITALY, "%.1f", degrees)
    val warning = if (degrees > 5) " · oltre 5°" else ""
    return if (partial) "Scarto dal riallineamento $value°$warning"
    else "Scarto di chiusura stimato $value°$warning"
}
