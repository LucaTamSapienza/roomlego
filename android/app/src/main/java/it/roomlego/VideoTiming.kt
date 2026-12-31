package it.roomlego

import kotlin.math.abs

/**
 * Prefer hardware timestamps. Estimate a persistent clock offset only after a
 * regular run of events, never from a single delayed or batched callback.
 */
internal class SensorClock {
    private var first = 0L
    private var last = 0L
    private var count = 0
    private var low = 0L
    private var high = 0L
    var correctionNs = 0L
        private set

    fun align(raw: Long, received: Long): Long? {
        if (raw <= last) return null
        val gap = raw - last
        last = raw
        val age = received - raw
        if (age in -5_000_000L..80_000_000L) {
            count = 0
            correctionNs = 0
            return minOf(raw, received)
        }
        if (correctionNs != 0L && gap <= 100_000_000L &&
            age - correctionNs in -5_000_000L..45_000_000L) {
            return minOf(received, raw + correctionNs)
        }
        correctionNs = 0
        if (count == 0 || gap > 100_000_000L || age !in high - 20_000_000L..low + 20_000_000L) {
            first = raw
            count = 0
            low = age
            high = age
        }
        low = minOf(low, age)
        high = maxOf(high, age)
        if (++count < 12 || raw - first < 100_000_000L) return null
        // The fastest callback is least affected by scheduling jitter.
        correctionNs = low
        count = 0
        return raw + correctionNs
    }
}

internal data class HoldReading(val pose: Pose, val stable: Boolean)

/** A valid stationary interval must span camera latency and include fresh poses. */
internal class HoldHistory {
    private val recent = ArrayDeque<TimedPose>()
    private var lastStamp = 0L

    fun add(stamp: Long, received: Long, pose: Pose?) {
        if (stamp <= lastStamp) return
        lastStamp = stamp
        val last = recent.lastOrNull()
        if (pose == null || last != null && received - last.timeNs !in 1L..85_000_000L) recent.clear()
        if (pose == null) return
        recent.addLast(TimedPose(received, pose))
        while (recent.size > 256 || received - recent.first().timeNs > 550_000_000L) recent.removeFirst()
    }

    fun read(now: Long): HoldReading? {
        val last = recent.lastOrNull() ?: return null
        if (now - last.timeNs !in 0L..85_000_000L) return null
        val stable = last.timeNs - recent.first().timeNs >= 420_000_000L && recent.all {
            abs(correction(0, it.pose.relativeTo(last.pose))) <= 1.5 &&
                abs(it.pose.pitch - last.pose.pitch) <= 1.5 &&
                abs(it.pose.roll - last.pose.roll) <= 1.5
        }
        return HoldReading(last.pose, stable)
    }
}

/** Switch once per take so that a late callback cannot change the instructions mid-pause. */
internal class VideoSync(started: Long) {
    private var lastMatch = started
    private var lastFrameTime = started
    var holding = false
        private set

    fun expired(now: Long) = now - lastMatch > 3_000_000_000L

    fun sample(now: Long, frame: Long?, match: (Long) -> Pose?, hold: () -> HoldReading?): TimedPose? {
        if (!holding && frame != null && frame > lastFrameTime) {
            match(frame)?.let {
                lastMatch = now
                lastFrameTime = frame
                return TimedPose(frame, it)
            }
        }
        if (!holding && now - lastMatch < 1_200_000_000L) return null
        val reading = hold() ?: return null
        holding = true
        lastMatch = now
        return TimedPose(now, reading.pose, held = true, stable = reading.stable)
    }
}
