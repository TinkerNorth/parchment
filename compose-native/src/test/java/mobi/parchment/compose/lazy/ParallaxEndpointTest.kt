// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.internal.focus.KeyboardNav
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
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxSceneMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class ParallaxEndpointTest {
    @Test
    public fun resizingCentersShortArtAndSuspendingTheMapLeavesOnlyTheForeground() {
        verifyPlacement(multiple = false)
        verifyPlacement(multiple = true)
    }

    @Test
    public fun animationAndInputUseTheLatestComposedForeground() {
        verifyRetargeting(delayed = false)
        verifyRetargeting(delayed = true)
    }

    private fun verifyRetargeting(delayed: Boolean) {
        fun scenes(count: Int) = StageForeground(List(count) { ParallaxSceneEntry(100L + it, 96) }, 0, PaddingValues())
        val state = ParchmentState(37)
        val latest = mutableStateOf(scenes(40))
        val resolver = ParallaxStageResolver(state, latest)
        val scope = createFakeSubcomposeScope(ArrayList())
        val cache = MultiLayerParallaxCache()
        val viewport = Constraints.fixed(96, 288)
        val measured = mutableListOf<ParchmentAnchor?>()

        fun measure() {
            val params = MultiLayerStageParams(latest.value, emptyList(), ParallaxOptions.DEFAULT, false, false)
            scope.measureMultiLayerStage(viewport, params, resolver, cache, {}).placeChildren()
            measured.add(state.anchor)
        }
        state.attach(resolver, resolver)
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() {
                    if (!delayed) measure()
                }
            },
        )
        try {
            measure()
            assertEquals(ParchmentAnchor(137L, 37, 0), state.anchor)
            latest.value = scenes(80)
            runBlocking(TestStepFrameClock()) { state.animateScrollToItem(65, 5) }
            if (delayed) {
                assertEquals(65, state.pendingTarget?.index)
                measure()
            } else {
                assertTrue("Measured $measured", measured.size > 2)
                assertEquals(ParchmentAnchor(165L, 65, -5), measured.last())
            }
            assertEquals(ParchmentAnchor(165L, 65, -5), state.anchor)

            latest.value = scenes(100)
            assertTrue(resolver.scrollToIndex(85))
            if (delayed) measure()
            assertEquals(ParchmentAnchor(185L, 85, 0), state.anchor)

            latest.value = scenes(90)
            assertTrue(KeyboardNav.executeNavigationAction(resolver, KeyboardNav.NAV_ACTION_END))
            if (delayed) measure()
            assertEquals(ParchmentAnchor(187L, 87, 0), state.anchor)

            latest.value = scenes(4)
            assertFalse(resolver.scrollToIndex(5))
        } finally {
            state.detach(resolver)
        }
    }

    private fun verifyPlacement(multiple: Boolean) {
        val state = ParchmentState(0, 1)
        val resolver = ParallaxStageResolver(state)
        val placements = mutableListOf<Pair<Int, Int>>()
        val scope = createFakeSubcomposeScope(placements)
        val front = StageForeground(listOf(ParallaxSceneEntry(1L, 200)), 0, PaddingValues())
        val art = listOf(ParallaxSceneEntry(9L, 80))
        val layer = PreparedParallaxLayer(0, 1f, art, 0) {}
        val cache = TwoPlaneParallaxCache()
        val multiCache = MultiLayerParallaxCache()
        val options = ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER)

        fun measure(
            height: Int,
            map: ParallaxSceneMap?,
        ) {
            placements.clear()
            val viewport = Constraints.fixed(100, height)
            val policy = options.sceneMap(map).build()
            if (multiple) {
                val params = MultiLayerStageParams(front, listOf(layer), policy, false, false)
                scope.measureMultiLayerStage(viewport, params, resolver, multiCache, {}).placeChildren()
            } else {
                val params = StageLayoutParams(front, art, 0, policy, false)
                val renderers = StageRenderers(false, {}, {})
                scope.measureParallaxStage(viewport, params, resolver, cache, renderers).placeChildren()
            }
            assertEquals(ParchmentAnchor(1L, 0, -1), state.anchor)
        }
        state.attach(resolver, resolver)
        try {
            measure(60, null)
            assertEquals(listOf(0 to 80, -1 to 200), placements)
            measure(100, null)
            assertEquals(listOf(10 to 80, -1 to 200), placements)
            measure(100, ParallaxSceneMap.byPosition(intArrayOf(0, 0)))
            assertEquals(listOf(-1 to 200), placements)
            measure(100, ParallaxSceneMap(longArrayOf(1), longArrayOf(8)))
            assertEquals(listOf(-1 to 200), placements)
            measure(100, ParallaxSceneMap(longArrayOf(1), longArrayOf(9)))
            assertEquals(listOf(10 to 80, -1 to 200), placements)
        } finally {
            state.detach(resolver)
        }
    }
}
