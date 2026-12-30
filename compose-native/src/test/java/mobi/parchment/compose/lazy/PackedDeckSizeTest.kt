// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

public class PackedDeckSizeTest {
    private val scope =
        object : MeasureScope {
            override val density: Float = 1f
            override val fontScale: Float = 1f
            override val layoutDirection: LayoutDirection = LayoutDirection.Ltr
        }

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
        val cards = listOf(CircularHardeningMeasurable(42, true), CircularHardeningMeasurable(24, true))
        val bounds = DeckBoundsHolder()
        val state = ParchmentCardDeckState()
        val result = with(DeckLayoutMath) { scope.measureDeck(cards, constraints, config, bounds, state) }
        assertEquals(1080, result.width)
        assertEquals(height, result.height)
        assertEquals(42f, bounds.cardHeightPx, 0f)
        assertEquals(step, bounds.effectiveOffsetStepPx, 0f)
    }
}
