package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class WallCaptureTest {
    private val start = Pose(359.7, -12.0, 0.0)
    private val ms = 1_000_000L

    @Test
    fun stillWallAdvancesExactlyOnceEvenWhenUserWaitsAMinute() {
        for (held in listOf(false, true)) {
            for (variance in listOf(0.0, 17.0, 79.9, 120.0)) {
                val sweep = Sweep<Long>(start)
                val saved = mutableListOf<Long>()
                var firstAdvance: Long? = null
                for (tick in 1L..1500L) {
                    val time = tick * 40 * ms
                    val guide = sweep.offer(TimedPose(time, start, held, true), variance) {
                        saved.add(tick)
                        time
                    }
                    if (guide.target > 0 && firstAdvance == null) firstAdvance = time
                    assertTrue(guide.target <= 1)
                }
                assertNotNull("Still wall stalled with held=$held and variance=$variance", firstAdvance)
                assertTrue(firstAdvance!! <= 1500 * ms)
                assertTrue(saved.isNotEmpty())
                assertNull(sweep.result)
            }
        }
    }

    @Test
    fun detailedStillFrameAdvancesWithoutRequiringRotation() {
        val sweep = Sweep<Int>(start)
        val guide = (1..25).map { tick ->
            sweep.offer(TimedPose(tick * 40 * ms, start), 125.0) { tick }
        }.last()
        assertEquals(1, guide.target)
        assertEquals(22.5, guide.delta, 1e-6)
    }
    @Test
    fun wallNeedsOneContinuousPauseAndPrefersTheMostDetailedStationaryFrame() {
        val sweep = Sweep<Int>(start)
        fun offer(tick: Int, variance: Double = 10.0, p: Pose = start) =
            sweep.offer(TimedPose(tick * 50 * ms, p), variance) { tick }
        for (tick in 1..16) assertEquals(0, offer(tick).target)
        assertEquals(0f, offer(17, p = start.copy(heading = 2.0)).pauseProgress!!, 0f)
        for (tick in 18..31) assertEquals(0, offer(tick).target)
        assertEquals(0f, offer(50).pauseProgress!!, 0f)
        for (tick in 51..66) assertEquals(0, offer(tick).target)
        val pending = offer(67, 55.0)
        assertEquals(SweepCue.WALL, pending.cue())
        assertTrue(pending.pauseProgress!! > 0.9f)
        assertEquals(1, offer(68).target)
        for (index in 1 until VIDEO_FRAME_COUNT) {
            val p = start.copy(heading = (start.heading + videoAngle(index)) % 360)
            for (step in 1..40) offer(68 + index * 40 + step, p = p)
        }
        val frames = requireNotNull(sweep.result)
        assertEquals(67, frames.first().pixels)
        assertEquals(55.0, frames.first().variance, 0.0)
        assertTrue(frames.zipWithNext().all { (a, b) -> b.sample.timeNs > a.sample.timeNs })
    }

    @Test
    fun cameraWithoutMatchedTimestampsFinishesAllTargetsOnFlatLitWalls() {
        val sweep = Sweep<Int>(start)
        val sync = VideoSync(0)
        val holds = HoldHistory()
        var now = 1200 * ms
        for (index in 0 until VIDEO_FRAME_COUNT) {
            val pose = start.copy(heading = (start.heading + videoAngle(index)) % 360)
            for (step in 0..90) {
                now += 20 * ms
                holds.add(now, now, pose)
                val sample = requireNotNull(sync.sample(now, null, { null }) { holds.read(now) })
                val quality = frameQuality(16, 16, 18) { 145 }
                val guide = sweep.offer(sample, quality.variance, quality.exposure) { index }
                if (step < 60) assertEquals(index, guide.target)
            }
        }
        val frames = requireNotNull(sweep.result)
        assertEquals((0 until VIDEO_FRAME_COUNT).toList(), frames.map { it.pixels })
        assertTrue(frames.all { it.sample.held && it.sample.stable && it.variance == 0.0 })
    }

    @Test
    fun invalidLightingAndUnstablePosesCannotFillAnEmptyView() {
        for ((value, cue) in listOf(16 to SweepCue.DARK, 235 to SweepCue.BRIGHT)) {
            val quality = frameQuality(16, 16, 18) { if (it % 18 < 16) value else 127 }
            val sweep = Sweep<Int>(start)
            for (tick in 1..100) {
                val guide = sweep.offer(TimedPose(tick * 40 * ms, start), quality.variance, quality.exposure) {
                    error("Invalid exposure")
                }
                assertEquals(cue, guide.cue())
                assertEquals(0, guide.target)
                assertNull(guide.pauseProgress)
            }
        }
        val sweep = Sweep<Int>(start)
        for (tick in 1..250) {
            val pose = when (tick % 5) {
                1 -> start.copy(roll = 10.0)
                2 -> start.copy(pitch = -25.0)
                3 -> start.copy(heading = 5.2)
                else -> start
            }
            val sample = TimedPose(tick * 40 * ms, pose, held = true, stable = tick % 5 != 0)
            assertEquals(0, sweep.offer(sample, 5.0) { error("No stable interval") }.target)
        }
    }

    @Test
    fun rotationAloneCannotCaptureLowDetailFrames() {
        val sweep = Sweep<Int>(start)
        for (i in 1..300) {
            val p = start.copy(heading = (start.heading + i * 0.4) % 360)
            val guide = sweep.offer(TimedPose(i * 40 * ms, p), 30.0) { error("Moving") }
            assertEquals(0, guide.target)
        }
        assertEquals(SweepCue.LEFT, SweepGuide(0, -5.1, false).cue())
        assertEquals(SweepCue.RIGHT, SweepGuide(1, 5.1, false).cue())
    }
}
