// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.motion.MultiLayerParallaxCache
import mobi.parchment.compose.lazy.internal.motion.MultiLayerStageParams
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxStageResolver
import mobi.parchment.compose.lazy.internal.motion.PreparedParallaxLayer
import mobi.parchment.compose.lazy.internal.motion.StageForeground
import mobi.parchment.compose.lazy.internal.motion.StageLayoutParams
import mobi.parchment.compose.lazy.internal.motion.StageRenderers
import mobi.parchment.compose.lazy.internal.motion.TwoPlaneParallaxCache
import mobi.parchment.compose.lazy.internal.motion.measureMultiLayerStage
import mobi.parchment.compose.lazy.internal.motion.measureParallaxStage
import mobi.parchment.compose.lazy.testing.createFakeSubcomposeScope
import mobi.parchment.widget.adapterview.ParallaxOptions
import org.junit.Assert.assertEquals
import org.junit.Test

public class PackedStageSizeTest {
    @Test
    public fun foregroundAndBackgroundFitTheirOwnBreadthsAndRebuildAcrossPackingTiers() {
        verifyStage(multiple = false)
        verifyStage(multiple = true)
    }

    private fun verifyStage(multiple: Boolean) {
        val state = ParchmentState()
        val resolver = ParallaxStageResolver(state)
        val placements = mutableListOf<Pair<Int, Int>>()
        val scope = createFakeSubcomposeScope(placements)
        val scenes = listOf(ParallaxSceneEntry(1L, 262143), ParallaxSceneEntry(2L, 1000))
        val front = StageForeground(scenes, 5, PaddingValues(horizontal = 1.dp))
        val layer = PreparedParallaxLayer(0, 1f, scenes, 0) {}
        val options = ParallaxOptions.DEFAULT
        val layers = MultiLayerStageParams(front, listOf(layer), options, false, false)
        val params = StageLayoutParams(front, scenes, 0, options, false)
        val cache = TwoPlaneParallaxCache()
        val multiCache = MultiLayerParallaxCache()
        state.attach(resolver, resolver)
        try {
            for (width in listOf(1080, 8191, 8193, 1080)) {
                placements.clear()
                val viewport = Constraints.fixed(width, 900)
                if (multiple) {
                    scope.measureMultiLayerStage(viewport, layers, resolver, multiCache, {}).placeChildren()
                } else {
                    val renderers = StageRenderers(false, {}, {})
                    scope.measureParallaxStage(viewport, params, resolver, cache, renderers).placeChildren()
                }
                val frontHeight = if (width > 8192) 65534 else 262142
                val backHeight = if (width > 8190) 65534 else 262142
                val first = state.layoutInfo.visibleItemsInfo.single()
                assertEquals(IntSize(width - 2, frontHeight), first.size)
                assertEquals(frontHeight + 5L, resolver.scrollOffsetForItem(1, 0))
                assertEquals(frontHeight + 105L, state.scrollEngine.maximum)
                assertEquals(listOf(0 to backHeight, 0 to frontHeight), placements)
            }
        } finally {
            state.detach(resolver)
        }
    }
}
