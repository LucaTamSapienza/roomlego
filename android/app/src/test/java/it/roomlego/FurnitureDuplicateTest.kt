package it.roomlego

import org.junit.Assert.*
import org.junit.Test

class FurnitureDuplicateTest {
    private val shape = Geometry(4.0, 3.0)

    private fun desk(id: String, center: Double = 1.0, score: Double = 0.9) =
        shape.placeFurniture(id, "desk", "W1", center, 1.0, 0.5, 0.75, score)

    @Test
    fun thresholdUsesSmallerAreaAndIncludesEightyPercent() {
        val wide = desk("A").copy(wM = 2.0)
        val narrow = desk("B", 1.7)
        val match = furnitureDuplicates(listOf(wide, narrow)).single()
        assertEquals(0.8, match.overlap, 1e-12)
        assertTrue(furnitureDuplicates(listOf(wide, narrow.copy(xM = 1.7001))).isEmpty())
        assertEquals(1.0, furnitureDuplicates(listOf(wide, desk("B"))).single().overlap, 0.0)
    }

    @Test
    fun touchingEdgesAndCornersAreExcluded() {
        val a = desk("A")
        val b = desk("B", 2.0)
        assertTrue(furnitureDuplicates(listOf(a, b)).isEmpty())
        assertTrue(furnitureDuplicates(listOf(a, b.copy(yM = 0.75))).isEmpty())
        assertTrue(furnitureDuplicates(listOf(a, b.copy(xM = 1.0, yM = 0.75))).isEmpty())
    }

    @Test
    fun sideWallsRotateWidthAndDepthForCrossWallComparison() {
        for (wall in listOf("W2", "W4")) {
            val side = shape.placeFurniture("A", "desk", wall, 1.5, 2.0, 0.5, 0.75, 0.9)
            val cross = desk("B", side.xM).copy(yM = side.yM, wM = 0.5, dM = 2.0)
            assertEquals(1.0, furnitureDuplicates(listOf(side, cross)).single().overlap, 1e-12)
            assertTrue(furnitureDuplicates(listOf(side, cross.copy(wM = 2.0, dM = 0.5))).isEmpty())
        }
    }

    @Test
    fun manualItemsAndOtherTypesNeverParticipate() {
        val detected = desk("A")
        val manual = desk("B", score = 0.0)
        val chair = desk("C").copy(type = "chair")
        assertTrue(furnitureDuplicates(listOf(detected, manual, chair)).isEmpty())
        assertTrue(furnitureDuplicates(listOf(manual, manual.copy(id = "D"))).isEmpty())
        assertTrue(furnitureDuplicates(listOf(detected, desk("E", score = -0.1))).isEmpty())
    }

    @Test
    fun scoreThenIdBreakTiesIndependentlyOfInputOrder() {
        val items = listOf(desk("A", score = 0.7), desk("C"), desk("B"), desk("D", score = 0.8))
        val matches = furnitureDuplicates(items)
        assertEquals(listOf("C", "D", "A"), matches.map { it.remove.id })
        assertTrue(matches.all { it.keep.id == "B" })
        assertEquals(matches, furnitureDuplicates(items.reversed()))
        assertEquals(matches, furnitureDuplicates(items.sortedBy { it.id }))
    }

    @Test
    fun undoRestoresOriginalOrderAndCoordinatesWithoutLosingOtherEdits() {
        val removed = desk("B", score = 0.6).copy(needsReview = true)
        val keep = desk("A")
        val original = listOf(removed, keep, desk("C", 3.0))
        val resized = Geometry(5.0, 3.0)
        val added = resized.placeFurniture("D", "chair", "W2", 1.0, 0.5, 0.4, 0.85)
        val edited = keep.copy(hM = 0.8)
        val ids = setOf("B")
        val restored = mergeFurnitureEdits(original, listOf(edited, added), ids, shape, resized)
        assertEquals(listOf(removed, edited, added.rebase(resized, shape)), restored)
        assertEquals(listOf(edited, added), restored.filterNot { it.id in ids }.map { it.rebase(shape, resized) })
    }

    @Test
    fun chainOnlySuggestsRemovalAgainstAnItemThatWillRemain() {
        val a = desk("A", 1.0, 0.9)
        val b = desk("B", 1.15, 0.8)
        val c = desk("C", 1.3, 0.7)
        val chain = listOf(c, b, a)
        val matches = furnitureDuplicates(chain)
        assertEquals(a, matches.single().keep)
        assertEquals(b, matches.single().remove)
        assertTrue(furnitureDuplicates(listOf(a, c)).isEmpty())
        val middleFirst = furnitureDuplicates(listOf(a, b.copy(confidence = 1.0), c))
        assertEquals(listOf(a, c), middleFirst.map { it.remove })
        assertTrue(middleFirst.all { it.keep.id == "B" })
        assertEquals(listOf(c, b, a), chain)
    }
}
