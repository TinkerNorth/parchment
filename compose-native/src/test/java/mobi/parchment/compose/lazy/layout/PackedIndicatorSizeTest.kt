// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentIndicatorDimensions
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.indicatorConstraints
import org.junit.Assert.assertEquals
import org.junit.Test

public class PackedIndicatorSizeTest {
    private val state = ParchmentState()

    @Test
    public fun intrinsicWidthsStopAtThePackingBoundaryWithoutOverflow() {
        val pill = ParchmentIndicatorStyle.EXPANDING_PILL
        val worm = ParchmentIndicatorStyle.WORM
        assertEquals(Constraints.fixed(262132, 8), measure(18723, pill))
        assertEquals(Constraints.fixed(262142, 8), measure(18724, pill))
        assertEquals(Constraints.fixed(262130, 8), measure(18724, worm))
        assertEquals(Constraints.fixed(262142, 8), measure(18725, worm))
        assertEquals(Constraints.fixed(262142, 8), measure(Int.MAX_VALUE, worm))
        assertEquals(Constraints.fixed(92, 8), measure(Int.MAX_VALUE, ParchmentIndicatorStyle.SCROLLING_DOTS))
        assertEquals(Constraints.fixed(1080, 8), measure(Int.MAX_VALUE, pill, Constraints(maxWidth = 1080)))
        assertEquals(Constraints.fixed(65534, 8191), measure(Int.MAX_VALUE, worm, Constraints(minHeight = 8191)))
    }

    @Test
    public fun veryLargeDimensionsRespectBothParentMinimumsAndTheActiveAxis() {
        val huge = ParchmentIndicatorDimensions(1e12f.dp, 1e12f.dp, 1e12f.dp, 1e12f.dp)
        val wide = Constraints(minWidth = 65535, minHeight = 33)
        val pill = ParchmentIndicatorStyle.EXPANDING_PILL
        val bar = ParchmentIndicatorStyle.SEGMENTED_BAR
        assertEquals(Constraints.fixed(262142, 8190), measure(Int.MAX_VALUE, pill, wide, huge))
        assertEquals(Constraints.fixed(160, 262142), measure(1, bar, Constraints(), huge))
        assertEquals(Constraints.fixed(960, 480), measure(1, bar, Constraints.fixed(960, 480), huge))
    }

    private fun measure(
        count: Int,
        style: ParchmentIndicatorStyle,
        constraints: Constraints = Constraints(),
        dimensions: ParchmentIndicatorDimensions = ParchmentIndicatorDimensions.Default,
    ): Constraints {
        state.totalItemsCount = count
        return Density(1f).indicatorConstraints(state, style, dimensions, constraints)
    }
}
