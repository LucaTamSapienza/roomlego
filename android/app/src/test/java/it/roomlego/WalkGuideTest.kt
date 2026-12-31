package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class WalkGuideTest {
    private val lens = WalkCamera(1.0, 1.0, 1.4, .9, .8, .48, .51)
    private fun shot(index: Int, angle: Double, x: Double = 1.0) =
        Frame(index, "f$index.jpg", angle, 0.0, camera = lens.copy(xM = x))
    private fun look(yaw: Double, x: Double = 1.0) = WalkLook(x, 1.0, 1.4, yaw, 0.0)

    @Test
    fun tiltedCameraGetsAdviceWithoutChangingTheTarget() {
        val guide = WalkGuide(emptyList())
        assertTrue(guide.hint(look(0.0).copy(pitch = -30.0)).contains("Alza"))
        assertTrue(guide.hint(look(0.0).copy(pitch = 12.0)).contains("Abbassa"))
        assertTrue(guide.hint(look(0.0).copy(pitch = -12.0)).contains("scatta"))
        assertEquals(0.0, requireNotNull(guide.target), 1e-8)
    }

    @Test
    fun twoTurnsUseAbsoluteDirectionsAndHalfSectorOffset() {
        val frames = mutableListOf<Frame>()
        for (i in 0 until 16) {
            val guide = WalkGuide(frames)
            val direction = (i % 8) * 45.0 + if (i < 8) 0.0 else 22.5
            assertEquals(i / 8, guide.turn)
            assertEquals(i % 8, guide.inTurn)
            assertEquals(direction, requireNotNull(guide.target), 1e-8)
            assertEquals(i % 8, guide.covered[guide.turn].size)
            frames.add(shot(i, direction, if (i < 8) 1.0 else 1.8))
        }
        val finished = WalkGuide(frames)
        assertNull(finished.target)
        assertEquals(listOf(8, 8), finished.covered.map { it.size })
        frames.removeAt(15)
        assertEquals(337.5, requireNotNull(WalkGuide(frames).target), 1e-8)
    }

    @Test
    fun movementAdviceIsIndependentOfTheMinimumDistance() {
        val frames = List(8) { shot(it, it * 45.0) }
        val guide = WalkGuide(frames)
        assertTrue(guide.suggestMove(look(22.5, 1.5)))
        assertFalse(guide.suggestMove(look(22.5, 1.8)))
        assertFalse(WalkGuide(frames.take(7)).suggestMove(look(0.0)))
        val free = frames.take(5) + shot(5, 0.0, 1.5)
        val meta = Metadata("id", "building", "Studio", Dimensions(4.0, 3.0),
            lens.fov, free, WALK_MODE)
        meta.validateCapture()
        assertFalse(WalkGuide(free).duplicate(look(0.0, 2.0)))
    }

    @Test
    fun repeatedDirectionWarnsOnlyAtNearbyPositionsAndAcrossZero() {
        val guide = WalkGuide(listOf(shot(0, 358.0)))
        assertTrue(guide.duplicate(look(4.0, 1.05)))
        assertFalse(guide.duplicate(look(4.0, 1.7)))
        assertFalse(guide.duplicate(look(20.0)))
        assertEquals(45.0, requireNotNull(guide.target), 1e-8)
        assertTrue(guide.hint(look(4.0)).contains("simile"))
        assertTrue(guide.hint(look(40.0)).contains("scatta"))
    }

    @Test
    fun freeAnglesAndUndoUseActualCoverageWithoutBlockingDuplicates() {
        val frames = listOf(shot(0, 90.0), shot(1, 134.0), shot(2, 91.0))
        val guide = WalkGuide(frames)
        assertEquals(setOf(2, 3), guide.covered.first())
        assertEquals(180.0, requireNotNull(guide.target), 1e-8)
        val undone = WalkGuide(frames.take(1))
        assertEquals(setOf(2), undone.covered.first())
        assertEquals(135.0, requireNotNull(undone.target), 1e-8)
    }

    @Test
    fun intrinsicsMatchEdgeBounds() {
        val room = Dimensions(4.0, 3.0)
        assertTrue(lens.copy(fx = .1, fy = 10.0, cx = .001, cy = .999).valid(room))
        for (camera in listOf(lens.copy(fx = .099), lens.copy(fy = 10.001), lens.copy(cx = 0.0),
            lens.copy(cy = 1.0), lens.copy(cx = Double.NaN), lens.copy(fx = Double.POSITIVE_INFINITY))) {
            assertFalse(camera.valid(room))
        }
    }
}
