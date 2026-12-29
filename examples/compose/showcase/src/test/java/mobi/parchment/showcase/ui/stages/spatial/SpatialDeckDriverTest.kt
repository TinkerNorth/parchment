// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.showcase.domain.stages.SpatialDeckCommand
import org.junit.Assert.assertEquals
import org.junit.Test

internal class SpatialDeckDriverTest {
    @Test
    fun allRenderersShareOneHistoryIncludingExhaustionAndReset() {
        val deck = ParchmentCardDeckState()
        val driver = SpatialDeckDriver(deck, 2)
        assertEquals("undo:empty", driver.dispatch(SpatialDeckCommand.UNDO))
        assertEquals("dismiss:right", driver.dispatch(SpatialDeckCommand.DISMISS_RIGHT))
        assertEquals(1, deck.topIndex)
        assertEquals("dismiss:up", driver.dispatch(SpatialDeckCommand.DISMISS_UP))
        assertEquals(2, deck.dismissedCount)
        assertEquals("deck:empty", driver.dispatch(SpatialDeckCommand.DISMISS_LEFT))
        assertEquals("undo", driver.dispatch(SpatialDeckCommand.UNDO))
        assertEquals(1, deck.topIndex)
        assertEquals("dismiss:left", driver.dispatch(SpatialDeckCommand.DISMISS_LEFT))
        assertEquals("reset", driver.dispatch(SpatialDeckCommand.RESET))
        assertEquals(0, deck.dismissedCount)
        assertEquals(0, deck.topIndex)
    }
}
