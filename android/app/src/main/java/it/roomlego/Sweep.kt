package it.roomlego

import kotlin.math.abs
import kotlin.math.min

internal data class TimedPose(val timeNs: Long, val pose: Pose)

internal fun poseAt(before: TimedPose?, after: TimedPose?, timeNs: Long): Pose? {
    val left = before?.takeIf { timeNs - it.timeNs in 0..60_000_000 }
    val right = after?.takeIf { it.timeNs - timeNs in 0..60_000_000 }
    if (left == null || right == null) {
        return (left ?: right)?.takeIf { abs(timeNs - it.timeNs) <= 25_000_000 }?.pose
    }
    if (left.timeNs == right.timeNs) return left.pose
    val fraction = (timeNs - left.timeNs).toDouble() / (right.timeNs - left.timeNs)
    val a = left.pose
    val b = right.pose
    val turn = (b.heading - a.heading + 540.0) % 360.0 - 180.0
    return Pose(
        (a.heading + fraction * turn + 360.0) % 360.0,
        a.pitch + fraction * (b.pitch - a.pitch),
        a.roll + fraction * (b.roll - a.roll)
    )
}

// Camera2 REALTIME usa elapsedRealtimeNanos. Su alcuni HAL UNKNOWN usa
// CLOCK_MONOTONIC. Accetta solo tempi compatibili con la consegna del frame.
internal fun frameTime(raw: Long, realtime: Boolean, elapsed: Long, monotonic: Long): Long? {
    if (raw <= 0) return null
    if (elapsed - raw in 0..400_000_000) return raw
    if (!realtime && monotonic - raw in 0..400_000_000) return elapsed - (monotonic - raw)
    return null
}

internal data class Selected<T>(val sample: TimedPose, val variance: Double, val pixels: T)
internal data class SweepGuide(
    val target: Int, val delta: Double, val candidate: Boolean, val pitchError: Double = 0.0, val roll: Double = 0.0
)

internal class Sweep<T>(private val start: Pose) {
    private val saved = mutableListOf<Selected<T>>()
    private var best: Selected<T>? = null
    private var bestScore = 0.0
    private var latest = 0L
    val result get() = saved.takeIf { it.size == FRAME_COUNT }?.toList()

    fun offer(sample: TimedPose, variance: Double, copy: (T?) -> T): SweepGuide {
        val pose = sample.pose
        val origin = saved.firstOrNull()?.sample?.pose ?: start
        var delta = correction(targetAngle(saved.size), pose.relativeTo(origin))
        val pitchError = pose.pitch - start.pitch
        if (sample.timeNs > latest && saved.size < FRAME_COUNT) {
            latest = sample.timeNs
            if (abs(delta) <= 5 && abs(pose.roll) <= 8 && abs(pose.pitch - start.pitch) <= 8 &&
                variance.isFinite() && isSharp(variance)) {
                // Il limite riduce il peso dei bordi molto contrastati rispetto alla posa.
                val score = min(variance, 600.0) / (1.0 + 0.06 * delta * delta)
                if (score > bestScore) {
                    best = Selected(sample, variance, copy(best?.pixels))
                    bestScore = score
                }
            }
            val winner = best
            val passed = delta <= -3 || (saved.size == FRAME_COUNT - 1 && delta <= 0)
            if (winner != null && passed) {
                saved.add(winner)
                best = null
                bestScore = 0.0
                delta = correction(targetAngle(saved.size), pose.relativeTo(saved.first().sample.pose))
            }
        }
        return SweepGuide(saved.size, delta, best != null, pitchError, pose.roll)
    }
}

// Stessa varianza del Laplaciano a quattro vicini usata per gli scatti.
// Campiona la luminanza a passi di tre senza decodificare il colore.
internal inline fun lumaVariance(width: Int, height: Int, stride: Int, pixel: (Int) -> Int): Double {
    var sum = 0L
    var squares = 0L
    var count = 0
    for (y in 1 until height - 1 step 3) {
        for (x in 1 until width - 1 step 3) {
            val i = y * stride + x
            val v = 4 * pixel(i) - pixel(i - 1) - pixel(i + 1) - pixel(i - stride) - pixel(i + stride)
            sum += v
            squares += v * v
            count++
        }
    }
    if (count == 0) return 0.0
    val mean = sum.toDouble() / count
    return squares.toDouble() / count - mean * mean
}
