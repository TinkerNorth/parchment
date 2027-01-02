// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.layout.GridMeasurePass
import mobi.parchment.compose.lazy.internal.layout.measureGridBand
import mobi.parchment.compose.lazy.internal.motion.MultiLayerParallaxCache
import mobi.parchment.compose.lazy.internal.motion.MultiLayerStageParams
import mobi.parchment.compose.lazy.internal.motion.ParallaxPlaneStrip
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxStageResolver
import mobi.parchment.compose.lazy.internal.motion.PlaneMeasureSpec
import mobi.parchment.compose.lazy.internal.motion.StageForeground
import mobi.parchment.compose.lazy.internal.motion.StageLayoutParams
import mobi.parchment.compose.lazy.internal.motion.StagePlacedChild
import mobi.parchment.compose.lazy.internal.motion.StageRenderers
import mobi.parchment.compose.lazy.internal.motion.TabletopPaneWindow
import mobi.parchment.compose.lazy.internal.motion.TwoPlaneParallaxCache
import mobi.parchment.compose.lazy.internal.motion.measureMultiLayerStage
import mobi.parchment.compose.lazy.internal.motion.measureParallaxStage
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
import mobi.parchment.compose.lazy.testing.createFakeSubcomposeScope
import mobi.parchment.engine.GridSpanEngine
import mobi.parchment.widget.adapterview.ParallaxOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeStageAndGridPlacementTest {
    @Test
    public fun gridPlacementSaturatesAfterReversingInsteadOfWrappingIntoViewport() {
        val scope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 100 }
        val provider = PatternItemProvider.collect { items(listOf(42L), key = { it }) { _ -> } }
        val far = (1L shl 32) + 17L
        for (reverse in listOf(false, true)) {
            val pass =
                GridMeasurePass(
                    provider,
                    GridSpanEngine.fixed(600, 0, 1, null),
                    ListExtentSurface(1, 0, null, true),
                    IntSize(600, 400),
                    ResolvedContentPadding(4, 0, 0, 0),
                    reverse,
                )
            val animations = AnimationFrameContext()
            animations.reset(provider, disabled = false, active = true)
            pass.animations = animations
            scope.measureGridBand(pass, 0, far, 0L)
            scope.measureGridBand(pass, 0, 0L, far)
            val expected = if (reverse) listOf(Int.MIN_VALUE, Int.MAX_VALUE) else listOf(Int.MAX_VALUE, Int.MIN_VALUE)
            assertEquals(expected, pass.placed.map { it.offset.y })
            assertEquals(expected, pass.infos.map { it.offset.y })
            assertEquals(expected, animations.entries.map { it.offset.y })
        }
    }

    @Test
    public fun paneOriginIsAddedBeforeClampingOffscreenScenes() {
        val scope = createFakeSubcomposeScope(ArrayList())
        val strip = ParallaxPlaneStrip(480, 0, listOf(ParallaxSceneEntry(1L, 300)))
        for (dy in listOf(-(1L shl 32), 1L shl 32, Int.MIN_VALUE.toLong() - 15)) {
            val children = ArrayList<StagePlacedChild>()
            val window = TabletopPaneWindow(520, 520, 1000, HashMap())
            PlaneMeasureSpec(strip, 0, dy, 0.0, true, IntSize(1000, 480))
                .configureBackground(paneWindow = window)
                .measurePlane(scope, {}, children)
            val expected = (dy + 520).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            assertEquals(expected, children.single().y)
        }
    }

    @Test
    public fun tabletopCacheOnlyRetainsClipsForTheCurrentFrameAndClearsOnUnfold() {
        val scope = createFakeSubcomposeScope(ArrayList())
        val resolver = ParallaxStageResolver(ParchmentState())
        val cache = TwoPlaneParallaxCache()
        val hinge = ParchmentHingeBounds(0, 480, 1000, 520, isVerticalHinge = false, isSeparating = true)
        val renderers = StageRenderers(false, {}, {})

        fun frame(
            id: Long,
            fold: ParchmentHingeBounds,
        ) {
            val scene = listOf(ParallaxSceneEntry(id, 480))
            val foreground = StageForeground(scene, 0, PaddingValues(0.dp))
            val params = StageLayoutParams(foreground, scene, 0, ParallaxOptions.DEFAULT, false).withHingeBounds(fold)
            val viewport = Constraints.fixed(1000, 1000)
            scope.measureParallaxStage(viewport, params, resolver, cache, renderers).placeChildren()
        }
        repeat(20) { frame(it.toLong() + 1, hinge) }
        assertEquals(2, cache.paneClips.size)
        frame(21L, ParchmentHingeBounds.None)
        assertTrue(cache.paneClips.isEmpty())
    }

    @Test
    public fun bothStagesRestoreTheKeyAfterLoadingAndUsePhysicalRtlPadding() {
        for (multi in listOf(false, true)) {
            val host = StageFixture(multi)
            val entries = List(10) { ParallaxSceneEntry(it.toLong(), 100) }
            val state = ParchmentState(2, 13)
            host.measure(state, entries)
            val first = state.layoutInfo.visibleItemsInfo.first()
            assertEquals(IntOffset(30, 7), first.offset)
            assertEquals(560, first.size.width)
            assertEquals(20, state.layoutInfo.beforeContentPadding)
            assertEquals(40, state.layoutInfo.afterContentPadding)
            assertEquals(660L, state.scrollEngine.maximum)
            val loading = saveAndRestore(state)
            repeat(2) { host.measure(loading, emptyList()) }
            val restored = saveAndRestore(loading)
            val reordered = entries.take(2) + entries[3] + entries[2] + entries.drop(4)
            host.measure(restored, reordered, height = 60)
            assertTrue(restored.layoutInfo.visibleItemsInfo.isEmpty())
            assertEquals(10, restored.totalItemsCount)
            host.measure(restored, reordered)
            assertEquals(313L, restored.scrollOffsetPixels)
            assertEquals(ParchmentAnchor(2L, 3, -13), restored.anchor)
            host.measure(restored, reordered, width = 40)
            assertTrue(restored.layoutInfo.visibleItemsInfo.isEmpty())
            assertEquals(313L, restored.scrollOffsetPixels)
            host.measure(restored, emptyList())
            host.measure(restored, reordered)
            assertEquals(0L, restored.scrollOffsetPixels)
        }
    }

    private fun saveAndRestore(state: ParchmentState): ParchmentState =
        with(ParchmentState.Saver) { checkNotNull(restore(checkNotNull(AlwaysAllowSaverScope.save(state)))) }
}

private class StageFixture(
    private val multi: Boolean,
) {
    private val scope = createFakeSubcomposeScope(ArrayList(), LayoutDirection.Rtl)
    private val cache = TwoPlaneParallaxCache()
    private val layers = MultiLayerParallaxCache()
    private val padding = PaddingValues(start = 10.dp, top = 20.dp, end = 30.dp, bottom = 40.dp)

    fun measure(
        state: ParchmentState,
        scenes: List<ParallaxSceneEntry>,
        width: Int = 600,
        height: Int = 400,
    ) {
        val size = Constraints.fixed(width, height)
        val resolver = ParallaxStageResolver(state)
        state.attach(resolver, resolver)
        val foreground = StageForeground(scenes, 0, padding)
        if (multi) {
            val params = MultiLayerStageParams(foreground, emptyList(), ParallaxOptions.DEFAULT, false, false)
            scope.measureMultiLayerStage(size, params, resolver, layers, {}).placeChildren()
        } else {
            val params = StageLayoutParams(foreground, scenes, 0, ParallaxOptions.DEFAULT, false)
            val renderers = StageRenderers(false, {}, {})
            scope.measureParallaxStage(size, params, resolver, cache, renderers).placeChildren()
        }
        assertEquals(scenes.size, resolver.itemCount)
        state.detach(resolver)
    }
}
