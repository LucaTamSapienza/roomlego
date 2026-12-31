package it.roomlego

import kotlin.math.abs
import kotlin.math.min

internal data class TimedPose(
    val timeNs: Long, val pose: Pose, val held: Boolean = false, val stable: Boolean = !held
)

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
internal enum class Exposure { NORMAL, DARK, BRIGHT }
internal data class FrameQuality(val variance: Double, val exposure: Exposure)
internal data class SweepGuide(
    val target: Int, val delta: Double, val candidate: Boolean, val pitchError: Double = 0.0,
    val roll: Double = 0.0, val tooFast: Boolean = false, val holding: Boolean = false,
    val exposure: Exposure = Exposure.NORMAL, val pauseProgress: Float? = null
)

// The frame's delta already accounts for the first selected photo and north crossing.
internal val SweepGuide.dialHeading: Double
    get() = (videoAngle(target) - delta + 360.0) % 360.0

internal fun videoTolerance(held: Boolean) = if (held) 3 else 5

internal enum class SweepCue {
    LEVEL, DOWN, UP, LEFT, RIGHT, SLOW, DARK, BRIGHT, HOLD, WALL, CONTINUE
}

internal fun SweepGuide.cue(): SweepCue {
    val tolerance = videoTolerance(holding)
    return when {
        abs(roll) > 8 -> SweepCue.LEVEL
        pitchError > 8 -> SweepCue.DOWN
        pitchError < -8 -> SweepCue.UP
        delta < -tolerance && !candidate -> SweepCue.LEFT
        delta > tolerance -> SweepCue.RIGHT
        tooFast -> SweepCue.SLOW
        exposure == Exposure.DARK -> SweepCue.DARK
        exposure == Exposure.BRIGHT -> SweepCue.BRIGHT
        pauseProgress != null && !candidate -> SweepCue.WALL
        pauseProgress != null || holding || !candidate -> SweepCue.HOLD
        else -> SweepCue.CONTINUE
    }
}

// A blank wall can have zero Laplacian variance even when it is in focus.
// Require a continuous pause at ONE direction before relaxing the texture check.
private class Dwell {
    private var anchor: TimedPose? = null
    private var last = 0L

    fun clear() { anchor = null }

    fun elapsed(sample: TimedPose): Long {
        val first = anchor
        val current = sample.pose
        if (first == null || first.held != sample.held || sample.timeNs - last > 250_000_000L ||
            abs(correction(0, current.relativeTo(first.pose))) > 1.5 ||
            abs(current.pitch - first.pose.pitch) > 1.5 || abs(current.roll - first.pose.roll) > 1.5) {
            anchor = sample
        }
        last = sample.timeNs
        return last - requireNotNull(anchor).timeNs
    }
}

private const val DETAIL_PAUSE_NS = 450_000_000L
private const val WALL_PAUSE_NS = 900_000_000L

internal class Sweep<T>(private val start: Pose) {
    private val saved = mutableListOf<Selected<T>>()
    private var best: Selected<T>? = null
    private var bestScore = 0.0
    private val dwell = Dwell()
    private var wallFrame: Selected<T>? = null
    private var latest = 0L
    private var speedOrigin: TimedPose? = null
    private var speed = 0.0
    private val tooFast get() = speed > 25.0
    val result get() = saved.takeIf { it.size == VIDEO_FRAME_COUNT }?.toList()

    fun offer(
        sample: TimedPose, variance: Double, exposure: Exposure = Exposure.NORMAL, copy: (T?) -> T
    ): SweepGuide {
        val pose = sample.pose
        val origin = saved.firstOrNull()?.sample?.pose ?: start
        var delta = correction(videoAngle(saved.size), pose.relativeTo(origin))
        val pitchError = pose.pitch - origin.pitch
        var progress: Float? = null
        if (sample.timeNs > latest && saved.size < VIDEO_FRAME_COUNT) {
            latest = sample.timeNs
            val previous = speedOrigin
            if (previous == null) {
                speedOrigin = sample
            } else {
                val elapsed = sample.timeNs - previous.timeNs
                if (elapsed >= 250_000_000L) {
                    val turn = -correction(0, pose.relativeTo(previous.pose))
                    speed = abs(turn) * 1e9 / elapsed
                    speedOrigin = sample
                }
            }
            if (sample.held && best != null) {
                best = null
                bestScore = 0.0
            }
            val tolerance = videoTolerance(sample.held)
            val eligible = sample.stable && abs(delta) <= tolerance && abs(pose.roll) <= 8 &&
                abs(pitchError) <= 8 && !tooFast && variance.isFinite() && variance >= 0 &&
                exposure == Exposure.NORMAL
            if (!eligible) dwell.clear()
            val paused = if (eligible) dwell.elapsed(sample) else 0L
            if (paused == 0L) wallFrame = null
            if (eligible && isSharp(variance)) {
                // Il limite riduce il peso dei bordi molto contrastati rispetto alla posa.
                val motion = ((speed - 10.0).coerceAtLeast(0.0) / 10.0)
                val score = min(variance, 600.0) / (1.0 + 0.12 * delta * delta + motion * motion)
                if (score > bestScore) {
                    best = Selected(sample, variance, copy(best?.pixels ?: wallFrame?.pixels))
                    wallFrame = null
                    bestScore = score
                }
            } else if (best == null && paused >= DETAIL_PAUSE_NS &&
                variance > (wallFrame?.variance ?: -1.0)) {
                wallFrame = Selected(sample, variance, copy(wallFrame?.pixels))
            }

            val duration = if (best == null) WALL_PAUSE_NS else DETAIL_PAUSE_NS
            val winner = best ?: wallFrame?.takeIf { paused >= WALL_PAUSE_NS }
            val passed = sample.held || delta <= -3 || (saved.size == VIDEO_FRAME_COUNT - 1 && delta <= 0)
            if (winner != null && (passed || paused >= duration)) {
                saved.add(winner)
                dwell.clear()
                wallFrame = null
                best = null
                bestScore = 0.0
                delta = correction(videoAngle(saved.size), pose.relativeTo(saved.first().sample.pose))
            } else if (eligible && (best == null || saved.isEmpty() || paused >= 250_000_000L)) {
                progress = (paused.toFloat() / duration).coerceIn(0f, 1f)
            }
        }
        return SweepGuide(saved.size, delta, best != null, pitchError, pose.roll, tooFast,
            sample.held, exposure, progress)
    }
}

// Stessa varianza del Laplaciano a quattro vicini usata per gli scatti.
// Campiona la luminanza a passi di tre senza decodificare il colore.
internal inline fun frameQuality(width: Int, height: Int, stride: Int, pixel: (Int) -> Int): FrameQuality {
    var dark = 0
    var bright = 0
    var sum = 0L
    var squares = 0L
    var count = 0
    for (y in 1 until height - 1 step 3) {
        for (x in 1 until width - 1 step 3) {
            val i = y * stride + x
            val yValue = pixel(i)
            if (yValue <= 24) dark++
            if (yValue >= 233) bright++
            val v = 4 * yValue - pixel(i - 1) - pixel(i + 1) - pixel(i - stride) - pixel(i + stride)
            sum += v
            squares += v * v
            count++
        }
    }
    if (count == 0) return FrameQuality(Double.NaN, Exposure.DARK)
    val exposure = when {
        dark >= 0.96 * count -> Exposure.DARK
        bright >= 0.96 * count -> Exposure.BRIGHT
        else -> Exposure.NORMAL
    }
    val mean = sum.toDouble() / count
    return FrameQuality((squares.toDouble() / count - mean * mean).coerceAtLeast(0.0), exposure)
}
