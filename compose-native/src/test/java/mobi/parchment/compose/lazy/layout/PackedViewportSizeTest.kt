// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.motion.resolveStageSize
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.compose.lazy.testing.createFakeSubcomposeScope
import org.junit.Assert.assertEquals
import org.junit.Test

public class PackedViewportSizeTest {
    @Test
    public fun unboundedFallbackRespectsPackedAxesAndParentMinimums() {
        val stage =
            object : SubcomposeMeasureScope by createFakeSubcomposeScope(mutableListOf()) {
                override fun Dp.roundToPx(): Int = (value * 24).toInt()
            }
        for (axis in Orientation.entries) {
            val vertical = axis == Orientation.Vertical
            val bounds = if (vertical) Constraints(maxHeight = 65535) else Constraints(maxWidth = 65535)
            val expected = if (vertical) IntSize(8190, 65535) else IntSize(65535, 8190)
            val scope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical, density = 24f) { 1 }
            assertEquals(expected, LayoutPlacementCore.resolveViewportSize(scope, bounds, true))
            assertEquals(expected, stage.resolveStageSize(bounds, true))
            for (inspection in listOf(true, false)) {
                assertEquals(expected, pagerSize(scope, bounds, axis, inspection))
                val minimum = Constraints(minWidth = 9000, minHeight = 9000)
                assertEquals(IntSize(9000, 9000), pagerSize(scope, minimum, axis, inspection))
            }
        }
    }

    private fun pagerSize(
        scope: LazyLayoutMeasureScope,
        bounds: Constraints,
        axis: Orientation,
        inspection: Boolean,
    ): IntSize {
        val state = ParchmentState()
        val host = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val provider = derivedStateOf { PatternItemProvider.collect { items(2, key = { it.toLong() }) {} } }
        val pager = PagerLayoutController(state, provider, host, null)
        pager.sync(PagerLayoutConfig(axis, false, 0, PaddingValues(), inspection), true)
        state.attach(pager, pager)
        try {
            val result = with(pager) { scope.measure(bounds) }
            result.placeChildren()
            return IntSize(result.width, result.height)
        } finally {
            state.detach(pager)
            host.cancel()
        }
    }
}
