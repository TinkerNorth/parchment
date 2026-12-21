// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MosaicPatternTest {
    @Test
    fun verticalWindowsRequireAnOccupiedVerticalPatternAndNonnegativeItemCount() {
        val tile = listOf(GridPatternItemDefinition(0, 0, 1, 1))
        val invalid = IllegalArgumentException::class.java
        assertThrows(invalid) { MosaicPattern(false, tile).verticalIndex(1) }
        assertThrows(invalid) { MosaicPattern(true, emptyList()).verticalIndex(1) }
        assertThrows(invalid) { MosaicPattern(true, tile).verticalIndex(-1) }
    }

    @Test
    fun geometryIsReusedUntilBreadthSpacingOrRatioChanges() {
        val pattern = MosaicPattern(true, listOf(GridPatternItemDefinition(0, 0, 1, 1)))
        val initial = pattern.geometry(107, 3, 1.5f, 1)
        assertSame(initial, pattern.geometry(107, 3, 1.5f, 1))
        val wider = pattern.geometry(110, 3, 1.5f, 1)
        assertNotSame(initial, wider)
        val spaced = pattern.geometry(110, 4, 1.5f, 1)
        assertNotSame(wider, spaced)
        val taller = pattern.geometry(110, 4, 2f, 1)
        assertNotSame(spaced, taller)
        assertSame(taller, pattern.geometry(110, 4, 2f, 1))
    }
}
