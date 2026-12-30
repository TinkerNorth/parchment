// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import mobi.parchment.showcase.domain.SpatialGalleryMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

internal class SpatialGalleryReducerTest {
    @Test
    fun turnsFollowPhysicalDirectionInRtlAndStopAtTheEdges() {
        assertEquals(2, spatialPagerTarget(1, 3, right = true, rtl = false))
        assertEquals(0, spatialPagerTarget(1, 3, right = true, rtl = true))
        assertEquals(2, spatialPagerTarget(1, 3, right = false, rtl = true))
        assertEquals(0, spatialPagerTarget(1, 3, right = false, rtl = false))
        assertNull(spatialPagerTarget(2, 3, right = true, rtl = false))
        assertNull(spatialPagerTarget(0, 3, right = true, rtl = true))
        assertNull(spatialPagerTarget(0, 0, right = true, rtl = false))
    }

    @Test
    fun modeCommandsWrapInBothDirections() {
        val first = SpatialGalleryMode.entries.first()
        val last = SpatialGalleryMode.entries.last()
        assertEquals(last, adjacentSpatialMode(first, forward = false))
        assertEquals(first, adjacentSpatialMode(last, forward = true))
    }

    @Test
    fun viewEventsRejectAStaleRowAndDoNotDismissTheNextCard() {
        assertNull(deckDismissal(6002L, 6001L, "RIGHT"))
        assertNull(deckDismissal(null, 6001L, "LEFT"))
        assertEquals(SpatialDeckCommand.DISMISS_RIGHT, deckDismissal(6001L, 6001L, "RIGHT"))
        assertEquals(SpatialDeckCommand.DISMISS_LEFT, deckDismissal(6001L, 6001L, "LEFT"))
        assertEquals(SpatialDeckCommand.DISMISS_UP, deckDismissal(6001L, 6001L, "UP"))
    }
}
