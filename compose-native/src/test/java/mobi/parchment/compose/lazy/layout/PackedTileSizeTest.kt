// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRange
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.focus.ItemElement
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialMeasureFrame
import mobi.parchment.compose.lazy.internal.layout.SpatialRatioCache
import mobi.parchment.compose.lazy.internal.layout.buildSpatialEngine
import mobi.parchment.compose.lazy.internal.layout.tileConstraints
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.engine.PatternViewportEngine
import mobi.parchment.engine.SpatialIndexEngine
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition as Tile

public class PackedTileSizeTest {
    private fun spatialEngine(
        config: SpatialGridConfig,
        breadth: Int,
    ): SpatialIndexEngine = buildSpatialEngine(config, breadth, SpatialRatioCache(config.aspectRatios), 0)

    @Test
    public fun masonryFitsEachLaneAndLeavesOrdinaryAndViewSizesAlone() {
        val ratio = ItemAspectRatios { 1f / 128 }
        val config = SpatialGridConfig(true, ratio, 1, 96, 0, 0)
        val control = spatialEngine(config, 2047)
        assertEquals(Constraints.fixed(2047, 262016), control.tileConstraints(0, 1))
        val resized = spatialEngine(config, 2048)
        assertEquals(Constraints.fixed(2048, 262142), resized.tileConstraints(0, 1))
        val lanes = spatialEngine(SpatialGridConfig(true, ratio, 2, 96, 0, 5), 16381)
        assertEquals(Constraints.fixed(8191, 65534), lanes.tileConstraints(0, 3))
        assertEquals(Constraints.fixed(8190, 262142), lanes.tileConstraints(1, 3))
        assertEquals(65539L, lanes.topOf(2, 3))
        val views = SpatialIndexEngine.masonry(ratio::getItemAspectRatio, 2048, 1, 0, 0)
        views.ensurePosition(0, 1)
        assertEquals(262144, views.itemMainSize(0))
    }

    @Test
    public fun masonryClampsOnlyAboveTheExactMaximumOfEachTier() {
        for (width in listOf(8190, 8191, 32766, 32767, 65534, 65535, 262142)) {
            val maximum = Constraints.fitPrioritizingWidth(width, width, 0, 16777215).maxHeight
            for (height in maximum - 1..maximum + 1) {
                val ratio = ItemAspectRatios { width.toFloat() / height }
                val engine = spatialEngine(SpatialGridConfig(true, ratio, 1, 96, 0, 0), width)
                assertEquals(Constraints.fixed(width, minOf(height, maximum)), engine.tileConstraints(0, 1))
            }
        }
    }

    @Test
    public fun justifiedUsesTheWidestActualTileToFitEachRow() {
        val small = SpatialGridConfig(false, ItemAspectRatios { 1e-6f }, 1, 96, 8, 8)
        val rows = spatialEngine(small, 48)
        assertEquals(Constraints.fixed(1, 262142), rows.tileConstraints(0, 128))
        val next = rows.endOfRow(0, 128)
        assertEquals(262150L, rows.topOf(next, 128))
        val tail = SpatialGridConfig(false, ItemAspectRatios { 1f / 16 }, 1, 100000, 0, 0)
        val single = spatialEngine(tail, 16384)
        assertEquals(Constraints.fixed(6250, 100000), single.tileConstraints(0, 1))
        val pair = spatialEngine(tail, 16384)
        assertEquals(Constraints.fixed(6250, 100000), pair.tileConstraints(0, 2))
        assertEquals(pair.itemEnd(0), pair.itemEnd(1))
        val mixed = ItemAspectRatios { if (it == 0) 0.009f else 0.005f }
        val widest = spatialEngine(SpatialGridConfig(false, mixed, 1, 1000000, 0, 0), 16384)
        assertEquals(Constraints.fixed(9000, 65534), widest.tileConstraints(0, 2))
        assertEquals(Constraints.fixed(5000, 65534), widest.tileConstraints(1, 2))
    }

    @Test
    public fun placedMeasuredAndAnimatedSizesMatchThePublishedBounds() {
        val provider = PatternItemProvider.collect { items(1, key = { it.toLong() }) {} }
        val flags = SpatialGridFlags(PaddingValues(), true, true, false, false)
        val padding = ResolvedContentPadding(0, 0, 0, 0)
        val frame = SpatialMeasureFrame(provider, IntSize(8191, 900), padding, flags)
        val animations = AnimationFrameContext()
        animations.reset(provider, disabled = false, active = true)
        frame.animations = animations
        val config = SpatialGridConfig(true, ItemAspectRatios { 1f / 128 }, 1, 96, 0, 0)
        val engine = spatialEngine(config, 8191)
        val count = engine.queryVisible(0L, 900L, 1)
        val scope = createCircularAxisMeasureScope(LayoutDirection.Rtl, true) { 1 }
        with(frame) { scope.measureVisibleSpatialTiles(engine, count, 0L) }
        val item = frame.infos.single()
        val placement = frame.placed.single()
        val measured = placement.placeable
        val animation = animations.entries.single()
        assertEquals(IntSize(8191, 65534), item.size)
        assertEquals(900 - 65534, item.offset.y)
        assertEquals(item.size, IntSize(measured.width, measured.height))
        assertEquals(item.size, animation.size)
        assertEquals(item.offset, placement.offset)
        assertEquals(item.offset, animation.offset)
    }

    @Test
    public fun patternFitsSharedEdgesPerGroupIncludingPartialRepeatsAndSparseTiles() {
        val pattern =
            parchmentPattern {
                group(Tile(0, 0, 486, 1), Tile(0, 0, 243, 1), Tile(243, 0, 243, 1))
                group(Tile(0, 0, 1, 1), Tile(2000, 0, 1, 1))
            }
        val engine = PatternViewportEngine.forChapters(pattern.template, null, 7, 1080, 8, 1f)
        assertEquals(262142, engine.tileHeight(0))
        assertEquals(engine.tileEnd(0), engine.tileEnd(2))
        assertEquals(engine.tileEnd(1) + 8, engine.tileStart(2))
        assertEquals(engine.tileEnd(0) + 8, engine.tileStart(3))
        assertEquals(1080, engine.tileHeight(3))
        assertEquals(2000 * 1088L, engine.tileStart(4) - engine.tileStart(3))
        assertEquals(engine.tileEnd(4) + 8, engine.tileStart(5))
        assertEquals(engine.tileEnd(5), engine.totalLength())
        assertEquals(1, engine.queryVisible(engine.totalLength() - 1, 1))
        assertEquals(5, engine.visiblePosition(0))
        assertEquals(0, engine.queryVisible(engine.totalLength(), 1))
    }

    @Test
    public fun patternHonorsEveryPackedBreadthTierOnBothAxes() {
        for (axis in Orientation.entries) {
            val vertical = axis == Orientation.Vertical
            val tile = if (vertical) Tile(0, 0, 256, 1) else Tile(0, 0, 1, 256)
            val pattern = ParchmentPattern(listOf(tile), axis)
            for (cross in listOf(8190, 8191, 32766, 32767, 65534, 65535, 262142, 8190)) {
                val engine = PatternViewportEngine.forChapters(pattern.template, null, 2, cross, 0, 1f)
                val main = Constraints.fitPrioritizingWidth(cross, cross, 0, 16777215).maxHeight
                val size = if (vertical) Constraints.fixed(cross, main) else Constraints.fixed(main, cross)
                assertEquals(size, engine.tileConstraints(0))
                assertEquals(main.toLong(), engine.tileStart(1))
                assertEquals(2L * main, engine.totalLength())
            }
        }
    }

    @Test
    public fun prefetchFocusPinsAndSeeksUseTheSameDimensionsAsVisibleTiles() {
        for (vertical in listOf(true, false)) {
            val tiles = if (vertical) Tile(0, 0, 243, 1) else Tile(0, 0, 1, 243)
            val axis = if (vertical) Orientation.Vertical else Orientation.Horizontal
            val pattern =
                parchmentPattern(axis) {
                    group(Tile(0, 0, 1, 1))
                    group(tiles)
                }
            checkMeasurement(pattern)
        }
        checkMeasurement(null)
    }

    private fun checkMeasurement(pattern: ParchmentPattern?) {
        val vertical = pattern == null || pattern.orientation == Orientation.Vertical
        val state = ParchmentState()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = controller(pattern, state, scope)
        val composed = mutableListOf<Int>()
        val measureScope =
            createCircularAxisMeasureScope(LayoutDirection.Rtl, vertical) {
                composed += it
                1
            }
        val initial = if (vertical) Constraints.fixed(1080, 900) else Constraints.fixed(900, 1080)
        var bounds = initial
        val host =
            FakeRemeasurement {
                composed.clear()
                with(controller) { measureScope.measure(bounds) }.placeChildren()
            }
        state.attach(controller, controller)
        state.scrollEngine.layoutDirection = LayoutDirection.Rtl
        state.scrollEngine.onRemeasurementAvailable(host)
        try {
            verifyResizes(controller, vertical, initial) {
                bounds = it
                host.forceRemeasure()
            }
            val found = controller.searchBeyondBounds(true, { null }, 1) { 1 in composed }
            assertEquals(true, found)
            val node = ItemElement(controller, 1L, 1, null).create()
            state.focusMemory.setRestorationEnabled(true)
            state.focusMemory.onFocusChanged(1L, node, true)
            state.focusMemory.onFocusChanged(1L, node, false)
            host.forceRemeasure()
            assertTrue(1 in composed)
            assertTrue(controller.scrollToIndex(1))
            assertEquals(1080L, state.scrollOffsetPixels)
            val item = state.layoutInfo.visibleItemsInfo.single()
            assertEquals(1, item.index)
            assertEquals(if (vertical) IntSize(1080, 262142) else IntSize(262142, 1080), item.size)
            runBlocking { state.scrollToItem(2, 1000) }
            assertEquals(1080L + 262142 + 1080 - 900, state.scrollOffsetPixels)
            val last = state.layoutInfo.visibleItemsInfo.single()
            assertEquals(2, last.index)
        } finally {
            state.detach(controller)
            scope.cancel()
        }
    }

    private fun verifyResizes(
        controller: BaseParchmentLayoutController,
        vertical: Boolean,
        initial: Constraints,
        measure: (Constraints) -> Unit,
    ) {
        val narrow = if (vertical) Constraints.fixed(450, 900) else Constraints.fixed(900, 450)
        val long = if (vertical) Constraints.fixed(1080, 1500) else Constraints.fixed(1500, 1080)
        measure(initial)
        assertEquals(ParchmentWorkingRange(1, 2, 1), controller.prefetcher.currentWorkingRange)
        for (changed in listOf(narrow, long)) {
            val deferSpatialReflow = controller is SpatialGridController && changed == narrow
            measure(changed)
            if (deferSpatialReflow) {
                assertEquals(ParchmentWorkingRange.Empty, controller.prefetcher.currentWorkingRange)
                measure(changed)
            }
            assertEquals(ParchmentWorkingRange(2, 2, 1), controller.prefetcher.currentWorkingRange)
            measure(initial)
            if (deferSpatialReflow) {
                assertEquals(ParchmentWorkingRange.Empty, controller.prefetcher.currentWorkingRange)
                measure(initial)
            }
            assertEquals(ParchmentWorkingRange(1, 2, 1), controller.prefetcher.currentWorkingRange)
        }
    }

    @Test
    public fun circularModeDiscardsScheduledFiniteMeasurements() {
        val state = ParchmentState()
        val pattern = ParchmentPattern(listOf(Tile(0, 0, 1, 1)), Orientation.Vertical)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = controller(pattern, state, scope) as PatternLayoutController
        val host = createCircularAxisMeasureScope(LayoutDirection.Ltr, true) { 1 }
        val bounds = Constraints.fixed(1080, 900)
        state.attach(controller, controller)
        try {
            with(controller) { host.measure(bounds) }.placeChildren()
            assertEquals(ParchmentWorkingRange(1, 2, 1), controller.prefetcher.currentWorkingRange)
            val flags = PatternLayoutFlags(true, true, circular = true)
            controller.sync(PatternLayoutConfig(pattern, 0, 1f, PaddingValues(), flags), false, true)
            with(controller) { host.measure(bounds) }.placeChildren()
            assertEquals(ParchmentWorkingRange.Empty, controller.prefetcher.currentWorkingRange)
        } finally {
            state.detach(controller)
            scope.cancel()
        }
    }

    private fun controller(
        pattern: ParchmentPattern?,
        state: ParchmentState,
        scope: CoroutineScope,
    ): BaseParchmentLayoutController {
        val provider =
            derivedStateOf {
                PatternItemProvider.collect(state.pinnedItems) { items(3, key = { it.toLong() }) {} }
            }
        return if (pattern == null) {
            SpatialGridController(state, provider, scope, null).apply {
                val ratios = ItemAspectRatios { if (it == 1) 1f / 256 else 1f }
                val flags = SpatialGridFlags(PaddingValues(), true, true, false, true)
                sync(SpatialGridConfig(true, ratios, 1, 96, 0, 0), flags)
            }
        } else {
            PatternLayoutController(state, provider, scope, null).apply {
                val flags = PatternLayoutFlags(true, true)
                sync(PatternLayoutConfig(pattern, 0, 1f, PaddingValues(), flags), false, true)
            }
        }
    }
}
