// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SceneStripTest {
    @Test
    fun everyPixelAcrossAnUnequalGapPreservesTheFractionInBothDirections() {
        val text = SceneStrip(91, 10, listOf(SceneCell(1, 91), SceneCell(2, 91)))
        val art = SceneStrip(53, 3, listOf(SceneCell(7, 53), SceneCell(8, 53)))
        val pair = PairedScenes(text, art)
        for (offset in (0L..101L) + (101L downTo 0L)) {
            val pose = checkNotNull(pair.at(offset))
            val distance = art.sizes.start(pose.index) - pose.top - pose.fraction
            assertEquals(offset * 56.0 / 101.0, distance, 1e-10)
            assertEquals(if (offset < 51) 7L else 8L, art.key(pose.index))
        }
    }

    @Test
    fun missingArtworkLeavesOnlyItsOwnIntervalsBlank() {
        val text = strip(100, 13, 27, 305)
        val art = strip(200, 22, 24, 28)
        val edited = strip(200, 22, 30, 28)
        val map = ParallaxSceneMap(longArrayOf(305, 13, 27), longArrayOf(28, 22, 24))
        val options = ParallaxOptions.Builder().sceneMap(map).build()
        val complete = PairedScenes(text, art, options)
        val pending = PairedScenes(text, edited, options)
        assertEquals(1, checkNotNull(complete.at(100)).index)
        assertNull(pending.at(50))
        assertNull(pending.at(125))
        assertEquals(0, checkNotNull(pending.at(0)).index)
        assertEquals(2, checkNotNull(pending.at(200)).index)
        assertEquals(1, checkNotNull(complete.at(100)).index)
    }

    @Test
    fun reducedMotionHoldsOneSceneAndChangesAtTheHandoff() {
        val text = strip(100, 1, 2)
        val artwork = strip(100, 21, 22)
        val pair = PairedScenes(text, artwork)
        val first = checkNotNull(pair.at(0, true))
        assertTrue(first.isolated)
        assertEquals(first, pair.at(49, true))
        assertEquals(ScenePosition(1, 0, 0.0, true), pair.at(50, true))
        assertEquals(-49L, checkNotNull(pair.at(49)).top)
    }

    @Test
    fun prefixDistancesUseLongsAndTheInputIsASnapshot() {
        val cells =
            mutableListOf(
                SceneCell(Long.MIN_VALUE, Int.MAX_VALUE),
                SceneCell(8, 100),
                SceneCell(Long.MAX_VALUE, 90),
            )
        val strip = SceneStrip(90, 11, cells)
        cells.clear()
        assertEquals(Long.MIN_VALUE, strip.key(0))
        assertEquals(2_147_483_769L, strip.sizes.start(2))
        assertEquals(2_147_483_769L, strip.maximum)
        assertEquals(1, strip.sizes.indexAt(strip.sizes.start(2) - 1))
        assertEquals(2, strip.sizes.indexAt(strip.sizes.start(2)))
        assertEquals(2, checkNotNull(PairedScenes(strip, strip).at(Long.MAX_VALUE)).index)
    }

    @Test
    fun restorationTracksTheNextVisibleEdgeInAGapAndKeepsShrinkingReadersVisible() {
        val before = SceneSizes(10, listOf(SceneCell(1, 80), SceneCell(2, 110)))
        val after = SceneSizes(12, listOf(SceneCell(9, 40), SceneCell(2, 10), SceneCell(1, 60)))
        assertEquals(42L, after.restore(before, 80))
        assertEquals(51L, after.restore(before, 89))
        assertEquals(52L, after.restore(before, 90))
        assertEquals(61L, after.restore(before, 170))
        assertEquals(74L, after.restore(before, 0))
    }

    @Test
    fun emptyInputsDrawNoSceneAndAmbiguousOrInvalidCellsAreRejected() {
        val empty = strip(100)
        val one = strip(100, 1)
        assertNull(PairedScenes(empty, one).at(0))
        assertNull(PairedScenes(one, empty).at(0))
        assertThrows(IllegalArgumentException::class.java) { strip(100, 1, 1) }
        assertThrows(IllegalArgumentException::class.java) { SceneCell(1, 0) }
        assertThrows(IllegalArgumentException::class.java) { SceneStrip(100, -1, emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { SceneStrip(-1, 0, emptyList()) }
    }

    private fun strip(
        height: Int,
        vararg keys: Long,
    ) = SceneStrip(100, 0, keys.map { SceneCell(it, height) })
}
