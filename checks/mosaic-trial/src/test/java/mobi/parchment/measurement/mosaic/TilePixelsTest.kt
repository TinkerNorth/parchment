// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class TilePixelsTest {
    private val home = IntArray(96 * 48) { 0xff326ab5.toInt() }
    private val deep = IntArray(96 * 48) { 0xff329090.toInt() }

    @Test
    fun everyStopRequiresItsOwnOpaqueFill() {
        for (stop in listOf("start", "return")) {
            assertTrue(matchesTile(stop, home))
            assertFalse(matchesTile(stop, deep))
        }
        for (stop in listOf("jump", "restore")) {
            assertTrue(matchesTile(stop, deep))
            assertFalse(matchesTile(stop, home))
        }
        assertFalse(matchesTile("other", deep))
    }

    @Test
    fun aSingleStalePixelRejectsTheEntireWindow() {
        for (position in listOf(0, home.size / 2, home.lastIndex)) {
            val mixed = home.copyOf()
            mixed[position] = deep[position]
            assertFalse(matchesTile("start", mixed))
        }
        assertFalse(matchesTile("start", home.copyOf(home.size - 1)))
        assertFalse(matchesTile("restore", intArrayOf()))
    }
}
