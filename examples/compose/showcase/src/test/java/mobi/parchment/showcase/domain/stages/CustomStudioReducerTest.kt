// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioOrientation
import mobi.parchment.showcase.domain.CustomStudioSnap
import org.junit.Assert.assertEquals
import org.junit.Test

internal class CustomStudioReducerTest {
    @Test
    fun studioShortcutsWrapLayoutsWithoutChangingOptions() {
        val start = initialStudioConfig()
        val previous = start.adjacentLayout(forward = false)
        assertEquals(CustomStudioLayout.PAGER, previous.layout)
        assertEquals(start, previous.adjacentLayout(forward = true))
        assertEquals(CustomStudioOrientation.HORIZONTAL, start.toggleOrientation().orientation)
        assertEquals(start, start.toggleOrientation().toggleOrientation())
    }

    @Test
    fun repeatedSnapSelectionReturnsToFreeScrolling() {
        val start = initialStudioConfig()
        assertEquals(CustomStudioSnap.NONE, start.snap)
        val center = start.toggleSnap(CustomStudioSnap.CENTER)
        assertEquals(CustomStudioSnap.CENTER, center.snap)
        assertEquals(start, center.toggleSnap(CustomStudioSnap.CENTER))
        assertEquals(CustomStudioSnap.END, center.toggleSnap(CustomStudioSnap.END).snap)
    }

    @Test
    fun columnsAndSpacingCycleThroughSupportedValues() {
        val start = initialStudioConfig()
        assertEquals(2, start.columns)
        assertEquals(3, start.nextColumns().columns)
        assertEquals(4, start.nextColumns().nextColumns().columns)
        assertEquals(
            1,
            start
                .nextColumns()
                .nextColumns()
                .nextColumns()
                .columns,
        )
        assertEquals(
            start,
            start
                .nextColumns()
                .nextColumns()
                .nextColumns()
                .nextColumns(),
        )
        assertEquals(8, start.spacingDp)
        assertEquals(16, start.nextSpacing().spacingDp)
        assertEquals(0, start.nextSpacing().nextSpacing().spacingDp)
        assertEquals(start, start.nextSpacing().nextSpacing().nextSpacing())
    }
}
