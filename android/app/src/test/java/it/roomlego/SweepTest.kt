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
        val sweep = Sweep<Int>(Pose(358.0, -10.0, 0.0))
        var time = 0L
        fun offer(deg: Int, variance: Double = 200.0, roll: Double = 0.0): SweepGuide {
            val p = Pose((358.0 + deg) % 360, -10.0, roll)
            return sweep.offer(TimedPose(++time, p), variance) { deg }
        }
        assertFalse(offer(0, 79.9).candidate)
        assertTrue(offer(0, 100.0).candidate)
        offer(1, 300.0)
        assertEquals(1, offer(3).target)
        assertEquals(1, offer(60).target)
        assertTrue(offer(60).delta < 0)
        assertFalse(offer(46, roll = 10.0).candidate)
        assertFalse(offer(46, 20.0).candidate)
        assertNull(sweep.result)
        for (index in 1 until FRAME_COUNT) {
            val center = targetAngle(index) + 1
            offer(center - 4, 190.0)
            offer(center, 250.0)
            if (index < FRAME_COUNT - 1) offer(center + 4)
        }
        val frames = requireNotNull(sweep.result)
        assertEquals(FRAME_COUNT, frames.size)
        for ((i, frame) in frames.withIndex()) {
            assertEquals(targetAngle(i) + 1, frame.pixels)
            assertEquals(targetAngle(i).toDouble(), frame.sample.pose.relativeTo(frames.first().sample.pose), 0.0)
        }
        assertTrue(frames.zipWithNext().all { it.first.sample.timeNs < it.second.sample.timeNs })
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
        assertEquals(0.0, lumaVariance(7, 7, 9) { samples[it] }, 0.0)
        samples[10] = 177
        assertTrue(isSharp(lumaVariance(7, 7, 9) { samples[it] }))
    }
}
