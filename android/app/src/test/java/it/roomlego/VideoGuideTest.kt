package it.roomlego

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoGuideTest {
    @Test
    fun headingWrapsAtZeroAndTracksTheFirstSelectedFrame() {
        val sweep = Sweep<Int>(Pose(358.0, -8.0, 0.0))
        fun frame(time: Long, heading: Double, variance: Double) =
            sweep.offer(TimedPose(time, Pose(heading, -8.0, 0.0)), variance) { 0 }

        val before = frame(1L, 356.0, 10.0)
        assertEquals(358.0, before.dialHeading, 0.0)
        val after = frame(2L, 359.0, 200.0)
        assertEquals(1.0, after.dialHeading, 0.0)
        val next = frame(3L, 1.0, 90.0)
        assertEquals(1, next.target)
        assertEquals(2.0, next.dialHeading, 0.0)
        assertEquals(SweepCue.RIGHT, next.cue())
    }

    @Test
    fun arrowsAndPauseFollowTheActiveTolerance() {
        val guide = SweepGuide(1, 4.0, false)
        assertEquals(18.5, guide.dialHeading, 0.0)
        assertEquals(SweepCue.HOLD, guide.cue())
        assertEquals(SweepCue.RIGHT, guide.copy(holding = true).cue())
        assertEquals(SweepCue.LEFT, guide.copy(holding = true, delta = -4.0).cue())
        assertEquals(SweepCue.SLOW, guide.copy(tooFast = true).cue())
        assertEquals(SweepCue.WALL, guide.copy(pauseProgress = .5f).cue())
    }
}
