// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.lazy.DeckBoundsHolder
import mobi.parchment.compose.lazy.DeckLayoutMath
import mobi.parchment.compose.lazy.DeckVisualConfig
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.fakeAxisMeasurable
import org.junit.Assert.assertEquals
import org.junit.Test

public class PackedDeckSizeTest {
    private val scope = FakeMeasureScope()

    @Test
    public fun unboundedDeckClampsHeadroomAfterMeasuringTheTallestCard() {
        val unbounded = Constraints(maxWidth = 1080)
        assertDeck(unbounded, 8f, 58, 8f)
        assertDeck(unbounded, 8388586f, 16777214, 8388586f)
        assertDeck(unbounded, 8388587f, 16777215, 8388586.5f)
        assertDeck(unbounded, Float.MAX_VALUE, 16777215, 8388586.5f)
        assertDeck(Constraints(maxWidth = 1080, maxHeight = 480), Float.MAX_VALUE, 282, 120f)
    }

    private fun assertDeck(
        constraints: Constraints,
        offset: Float,
        height: Int,
        step: Float,
    ) {
        val config = DeckVisualConfig(3, 0.05f, offset, 0f, 0.3f)
        val cards = listOf(fakeAxisMeasurable(42, true), fakeAxisMeasurable(24, true))
        val bounds = DeckBoundsHolder()
        val state = ParchmentCardDeckState()
        val result = with(DeckLayoutMath) { scope.measureDeck(cards, constraints, config, bounds, state) }
        assertEquals(1080, result.width)
        assertEquals(height, result.height)
        assertEquals(42f, bounds.cardHeightPx, 0f)
        assertEquals(step, bounds.effectiveOffsetStepPx, 0f)
    }
}
