package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class SweepTest {
    @Test
    fun interpolationWrapsAndRejectsAbsentOrStaleSamples() {
        val a = TimedPose(100_000_000L, Pose(359.0, -10.0, 3.0))
        val b = TimedPose(140_000_000L, Pose(1.0, -12.0, 1.0))
        assertEquals(Pose(0.0, -11.0, 2.0), poseAt(a, b, 120_000_000L))
        assertEquals(a.pose, poseAt(a, null, 125_000_000L))
        assertEquals(b.pose, poseAt(null, b, 120_000_000L))
        assertNull(poseAt(a, null, 126_000_000L))
        assertNull(poseAt(a, b.copy(timeNs = 300_000_000L), 180_000_000L))
        assertNull(poseAt(null, null, 100_000_000L))
    }

    @Test
    fun cameraTimeUsesOnlyPlausibleClocks() {
        val elapsed = 12_000_000_000L
        val mono = 2_000_000_000L
        val timestamp = elapsed - 33_000_000
        assertEquals(timestamp, frameTime(timestamp, true, elapsed, mono))
        assertEquals(timestamp, frameTime(mono - 33_000_000, false, elapsed, mono))
        assertNull(frameTime(mono - 33_000_000, true, elapsed, mono))
        assertNull(frameTime(elapsed + 1, false, elapsed, mono))
        assertNull(frameTime(1L, false, elapsed, mono))
    }

    @Test
    fun sweepKeepsBestInWindowAndAnchorsToActualFirstFrame() {
        val sweep = Sweep<Double>(Pose(358.0, -10.0, 0.0))
        var time = 0L
        fun offer(deg: Double, variance: Double = 200.0, roll: Double = 0.0): SweepGuide {
            val p = Pose((358.0 + deg) % 360, -10.0, roll)
            return sweep.offer(TimedPose(++time, p), variance) { deg }
        }
        assertFalse(offer(0.0, 79.9).candidate)
        assertTrue(offer(0.0, 100.0).candidate)
        offer(1.0, 300.0)
        assertEquals(1, offer(3.0).target)
        assertEquals(1, offer(60.0).target)
        assertTrue(offer(60.0).delta < 0)
        assertFalse(offer(23.5, roll = 10.0).candidate)
        assertFalse(offer(23.5, 20.0).candidate)
        assertNull(sweep.result)
        for (index in 1 until VIDEO_FRAME_COUNT) {
            val center = videoAngle(index) + 1
            offer(center - 4, 190.0)
            offer(center, 250.0)
            if (index < VIDEO_FRAME_COUNT - 1) offer(center + 4)
        }
        val frames = requireNotNull(sweep.result)
        assertEquals(VIDEO_FRAME_COUNT, frames.size)
        for ((i, frame) in frames.withIndex()) {
            assertEquals(videoAngle(i) + 1, frame.pixels, 0.0)
            assertEquals(videoAngle(i), frame.sample.pose.relativeTo(frames.first().sample.pose), 0.0)
        }
        assertTrue(frames.zipWithNext().all { it.first.sample.timeNs < it.second.sample.timeNs })
    }

    @Test
    fun smoothTurnAcrossNorthKeepsMeasuredAnglesAndTimes() {
        val sweep = Sweep<Double>(Pose(357.0, -8.0, 0.0))
        for (i in 0..340) {
            val pose = Pose((357.0 + i) % 360, -8.0, 0.0)
            val guide = sweep.offer(TimedPose(1L + i * 50_000_000L, pose), 200.0) { pose.heading }
            assertFalse(guide.tooFast)
            if (sweep.result != null) break
        }
        val frames = requireNotNull(sweep.result)
        assertEquals(16, frames.size)
        val origin = frames.first().sample.pose
        frames.forEachIndexed { index, frame ->
            val angle = frame.sample.pose.relativeTo(origin)
            assertEquals(22.5 * index, angle, 0.5)
            assertEquals(1L + angle.toLong() * 50_000_000L, frame.sample.timeNs)
        }
    }

    @Test
    fun speedWarningUsesFrameTimesAcrossNorth() {
        val sweep = Sweep<Int>(Pose(358.0, -8.0, 0.0))
        fun guide(time: Long, heading: Double) =
            sweep.offer(TimedPose(time, Pose(heading, -8.0, 0.0)), 120.0) { 0 }
        assertFalse(guide(1, 358.0).tooFast)
        assertTrue(guide(250_000_001, 7.0).tooFast)
        assertFalse(guide(500_000_001, 11.0).tooFast)
    }

    @Test
    fun repeatedTimestampCannotReplaceCandidateOrAdvance() {
        val p = Pose(0.0, 0.0, 0.0)
        val sweep = Sweep<Int>(p)
        sweep.offer(TimedPose(12, p), 90.0) { 1 }
        val guide = sweep.offer(TimedPose(12, p.copy(heading = 4.0)), 400.0) { error("Duplicate") }
        assertEquals(0, guide.target)
        assertTrue(guide.candidate)
    }

    @Test
    fun lumaUsesRowStrideAndIgnoresPadding() {
        val samples = IntArray(9 * 7) { if (it % 9 < 7) 127 else 255 }
        assertEquals(0.0, frameQuality(7, 7, 9) { samples[it] }.variance, 0.0)
        samples[10] = 177
        assertTrue(isSharp(frameQuality(7, 7, 9) { samples[it] }.variance))
    }

    @Test
    fun fastFramesCannotWinEvenWithHighContrastInEitherDirection() {
        for (start in listOf(10.0, 350.0)) {
            val sweep = Sweep<Int>(Pose(0.0, -8.0, 0.0))
            fun guide(time: Long, heading: Double) =
                sweep.offer(TimedPose(time, Pose(heading, -8.0, 0.0)), 600.0) { 0 }
            guide(1L, start)
            val fast = guide(250_000_001, 0.0)
            assertTrue(fast.tooFast)
            assertFalse(fast.candidate)
            assertTrue(guide(500_000_001, 0.0).candidate)
        }
    }
}
