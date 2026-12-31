package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class VideoTimingTest {
    private val ms = 1_000_000L
    private val pose = Pose(359.5, -12.0, 0.0)

    @Test
    fun measuredCadenceLeavesSensorTimesAloneAndInterpolatesAtExposure() {
        val clock = SensorClock()
        val now = 2_000 * ms
        val samples = (0..20).map {
            val t = now - (200 - 10 * it) * ms
            TimedPose(requireNotNull(clock.align(t, t + 510_000)), pose.copy(heading = it.toDouble()))
        }
        val time = requireNotNull(frameTime(now - 92_100_000, true, now, 0L))
        val sync = VideoSync(now - 200 * ms)
        val frame = sync.sample(now, time, { t ->
            poseAt(samples.last { it.timeNs <= t }, samples.first { it.timeNs >= t }, t)
        }, { error("No pause required") })
        assertEquals(0, clock.correctionNs)
        assertEquals(10.79, frame!!.pose.heading, 1e-8)
        assertFalse(frame.held)
    }

    @Test
    fun positiveAndNegativeOffsetsNeedRegularEventsAndResetOnGapsOrRecovery() {
        for (lag in listOf(425, -180)) {
            val clock = SensorClock()
            for (i in 0..15) {
                val stamp = (1000 + 10 * i) * ms
                val result = clock.align(stamp, stamp + (lag + i % 4) * ms)
                if (i < 11) assertNull(result) else assertEquals(stamp + lag * ms, result)
            }
            assertEquals(lag * ms, clock.correctionNs)
            assertNull(clock.align(1150 * ms, 1600 * ms))
            assertNull(clock.align(1140 * ms, 1600 * ms))
            assertNull(clock.align(1600 * ms, (1600 + lag) * ms))
            assertEquals(0, clock.correctionNs)
            assertEquals(1620 * ms, clock.align(1620 * ms, 1621 * ms))
            assertEquals(1639 * ms, clock.align(1640 * ms, 1639 * ms))
        }
    }

    @Test
    fun jitterAndBurstsCannotInventAnOffset() {
        val clock = SensorClock()
        for (i in 0..40) {
            val stamp = (500 + i * 30) * ms
            assertNull(clock.align(stamp, stamp + (200 + 24 * (i % 2)) * ms))
        }
        for (i in 0..30) assertNull(clock.align((2000 + i) * ms, 2500 * ms))
        assertEquals(0, clock.correctionNs)
    }

    @Test
    fun stabilityRequiresRecentDistinctEventsAndAllThreeAngles() {
        var history = HoldHistory()
        fun add(t: Int, p: Pose?) = history.add(t * ms, t * ms, p)
        for (t in 20..460 step 20) add(t, if (t % 40 == 0) pose else pose.copy(heading = 0.5))
        assertTrue(history.read(460 * ms)!!.stable)
        history.add(460 * ms, 555 * ms, pose)
        assertNull(history.read(555 * ms))
        add(560, pose)
        assertFalse(history.read(560 * ms)!!.stable)
        for (moving in listOf(pose.copy(heading = 4.0), pose.copy(pitch = -16.0), pose.copy(roll = 2.0))) {
            history = HoldHistory()
            for (t in 580..1040 step 20) add(t, pose)
            add(1060, moving)
            assertFalse(history.read(1060 * ms)!!.stable)
            add(1080, null)
            assertNull(history.read(1080 * ms))
        }
    }

    @Test
    fun transientMissRecoversButAbsentSensorStillExpires() {
        val sync = VideoSync(0)
        assertNull(sync.sample(1100 * ms, null, { null }, { error("Too soon") }))
        assertNotNull(sync.sample(1150 * ms, 1050 * ms, { pose }, { null }))
        assertNull(sync.sample(1200 * ms, 1050 * ms, { error("Duplicate") }, { null }))
        assertNull(sync.sample(4100 * ms, null, { null }, { null }))
        assertFalse(sync.expired(4100 * ms))
        assertTrue(sync.expired(4200 * ms))
    }

    @Test
    fun pauseModeDropsPendingCandidateAndRequiresSharpStableFramesForFullTurn() {
        val sweep = Sweep<Double>(pose)
        val sync = VideoSync(0)
        val history = HoldHistory()
        val pending = requireNotNull(sync.sample(120 * ms, 20 * ms, { pose }, { null }))
        assertTrue(sweep.offer(pending, 400.0) { -1.0 }.candidate)
        var now = 1400 * ms
        for (index in 0 until VIDEO_FRAME_COUNT) {
            val target = videoAngle(index)
            val direction = pose.copy(heading = (pose.heading + target) % 360)
            for (step in 0..45) {
                now += 20 * ms
                history.add(now, now, direction)
                val frame = if (index == 0) null else now - 80 * ms
                val sample = requireNotNull(sync.sample(now, frame, { error("Stay in pause mode") }) {
                    history.read(now)
                })
                val guide = sweep.offer(sample, if (step in 20..32) 15.0 else 300.0) { target }
                assertTrue(guide.holding)
                if (step <= 32) assertEquals(index, guide.target)
            }
        }
        val saved = requireNotNull(sweep.result)
        assertEquals((0 until VIDEO_FRAME_COUNT).map(::videoAngle), saved.map { it.pixels })
        assertTrue(saved.all { it.sample.held && it.sample.stable && isSharp(it.variance) })
    }
}
