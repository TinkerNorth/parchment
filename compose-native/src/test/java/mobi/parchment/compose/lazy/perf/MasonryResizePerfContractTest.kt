// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.perf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRange
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.focus.ItemElement
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
import mobi.parchment.engine.SpatialIndexEngine
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
internal class MasonryResizePerfContractTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun masonryWidthCacheReusesEngineAcrossRoundTripWithZeroRepackAndDeferredPrefetch() {
        verifyWidthCacheRoundTrip(masonry = true)
    }

    @Test
    fun justifiedWidthCacheReusesEngineAcrossRoundTripWithZeroRepackAndDeferredPrefetch() {
        verifyWidthCacheRoundTrip(masonry = false)
    }

    @Test
    fun widthCacheInvalidatesOnAppendAndStructuralSnapshotMutation() {
        withSpatialFixture { fixture ->
            val wide = fixture.measure(1080)
            val engine1080 = fixture.currentEngine()
            fixture.measure(840)
            val engine840 = fixture.currentEngine()
            assertNotSame(engine1080, engine840)

            assertEquals(wide, fixture.measure(1080))
            assertSame(engine1080, fixture.currentEngine())

            // Appending items at 1080 must invalidate the cached 840 engine.
            fixture.setSnapshot(SequentialSnapshot(11_000, offset = 0L))
            fixture.measure(1080)
            assertEquals(11_000, fixture.state.layoutInfo.totalItemsCount)
            fixture.measure(840)
            assertNotSame(engine840, fixture.currentEngine())
            assertEquals(11_000, fixture.state.layoutInfo.totalItemsCount)

            // Re-prime 1080 <-> 840, then structurally mutate stable IDs with identical itemCount.
            fixture.measure(1080)
            val beforeMutation1080 = fixture.currentEngine()
            fixture.measure(840)
            val readsBefore = fixture.ratioReads
            fixture.setSnapshot(SequentialSnapshot(11_000, offset = 50_000L))
            fixture.measure(1080)
            assertNotSame(beforeMutation1080, fixture.currentEngine())
            assertTrue(fixture.ratioReads > readsBefore)
        }
    }

    @Test
    fun widthCacheInvalidatesOnAspectRatioLaneCountAndSpacingChanges() {
        withSpatialFixture { fixture ->
            val wide = fixture.measure(1080)
            val engine1080 = fixture.currentEngine()
            fixture.measure(840)

            // Replacing aspectRatios lookup must invalidate the cached 1080 engine.
            val ratiosB = ItemAspectRatios { 2f }
            val updatedRatiosItems = fixture.measure(1080, lookup = ratiosB)
            val engineRatiosB = fixture.currentEngine()
            assertNotSame(engine1080, engineRatiosB)
            assertTrue(updatedRatiosItems.first().size != wide.first().size)

            // Changing lane count must invalidate the cached prior-width engine.
            fixture.measure(840, lookup = ratiosB)
            val twoLaneItems = fixture.measure(1080, lookup = ratiosB, lanes = 2)
            val engineTwoLanes = fixture.currentEngine()
            assertNotSame(engineRatiosB, engineTwoLanes)
            assertEquals(2, engineTwoLanes.columnCount())
            assertTrue(twoLaneItems.first().size.width > updatedRatiosItems.first().size.width)

            // Changing horizontal spacing must invalidate the cached prior-width engine.
            fixture.measure(840, lookup = ratiosB, lanes = 2, hGap = 21)
            val widerGapItems = fixture.measure(1080, lookup = ratiosB, lanes = 2, hGap = 40)
            assertNotSame(engineTwoLanes, fixture.currentEngine())
            assertTrue(widerGapItems.first().size.width < twoLaneItems.first().size.width)
        }
    }

    @Test
    fun collectionItemInfoDoesNotSubscribeToEngineSnapshotReads() {
        withSpatialFixture { fixture ->
            fixture.measure(1080)
            val observedReads = LinkedHashSet<Any>()
            val infoBefore =
                Snapshot.observe(readObserver = { observedReads += it }) {
                    fixture.controller.collectionItemInfo(5)
                }
            assertTrue("collectionItemInfo must not read SnapshotState", observedReads.isEmpty())
            val engine1080 = fixture.currentEngine()
            assertEquals(engine1080.itemRow(5), infoBefore.rowIndex)
            assertEquals(engine1080.itemLane(5), infoBefore.columnIndex)

            var invalidated = false
            val applyHandle =
                Snapshot.registerApplyObserver { changed, _ ->
                    if (changed.any { it in observedReads }) invalidated = true
                }
            try {
                Snapshot.withMutableSnapshot {
                    fixture.measure(840)
                    fixture.measure(1080)
                }
                assertFalse("Width-only resize must not trigger spurious snapshot invalidations", invalidated)
            } finally {
                applyHandle.dispose()
            }
        }
    }

    @Test
    fun semanticsCellsStayAccurateAcrossMasonryWidthResizeRoundTrip() {
        val state = ParchmentState(72, 0)
        val widthDp = mutableIntStateOf(360)
        val ratios = ItemAspectRatios { (60 + (it * 37) % 121) / 100f }
        compose.setContent {
            LazyParchmentMasonryGrid(
                columns = ParchmentGridCells.Fixed(3),
                aspectRatios = ratios,
                modifier = Modifier.requiredSize(widthDp.intValue.dp, 600.dp),
                state = state,
                horizontalSpacing = 8.dp,
                verticalSpacing = 8.dp,
            ) {
                items(300, key = { it.toLong() }) { index ->
                    Box(Modifier.fillMaxSize().testTag("masonry-tile-$index"))
                }
            }
        }

        fun verifyVisibleSemanticsMatchOracle(widthPx: Int) {
            val oracle = SpatialIndexEngine.masonry(ratios::getItemAspectRatio, widthPx, 3, 8, 8)
            val visible = compose.runOnIdle { state.layoutInfo.visibleItemsInfo }
            assertTrue(visible.isNotEmpty())
            oracle.ensurePosition(visible.last().index, 300)
            for (item in visible) {
                val tag = "masonry-tile-${item.index}"
                val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
                val cell = checkNotNull(node.parent).config[SemanticsProperties.CollectionItemInfo]
                assertEquals("row for index ${item.index} at $widthPx", oracle.itemRow(item.index), cell.rowIndex)
                assertEquals("col for index ${item.index} at $widthPx", oracle.itemLane(item.index), cell.columnIndex)
            }
        }

        verifyVisibleSemanticsMatchOracle(360)
        compose.runOnIdle { widthDp.intValue = 280 }
        verifyVisibleSemanticsMatchOracle(280)
        compose.runOnIdle { widthDp.intValue = 360 }
        verifyVisibleSemanticsMatchOracle(360)
    }

    @Test
    fun focusMemoryFastExitAndSnapshotFreeOnPlaced() {
        val state = ParchmentState()
        val memory = state.focusMemory
        assertFalse(memory.hasActivePlacementWatch)

        memory.pendingHeader = 42L
        assertTrue(memory.hasActivePlacementWatch)
        memory.pendingHeader = null
        assertFalse(memory.hasActivePlacementWatch)

        memory.pendingMorphHandoff = 99L
        assertTrue(memory.hasActivePlacementWatch)
        memory.cancelMorphHandoff()
        assertFalse(memory.hasActivePlacementWatch)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val provider = mutableStateOf(PatternItemProvider.collect { items(10, key = { it.toLong() }) {} })
        val controller = SpatialGridController(state, provider, scope, null)
        try {
            val node = ItemElement(controller, 5L, 5, null).create()
            memory.setRestorationEnabled(true)
            assertFalse(memory.hasActivePlacementWatch)
            memory.onFocusChanged(5L, node, hasFocus = true)
            assertTrue(memory.hasActivePlacementWatch)

            val reads = ArrayList<Any>()
            Snapshot.observe(readObserver = { reads += it }) {
                memory.onPlaced(5L, node)
                memory.onPlaced(6L, node)
            }
            assertTrue("ParchmentFocusMemory.onPlaced must not read SnapshotState", reads.isEmpty())

            memory.setRestorationEnabled(false)
            assertFalse(memory.hasActivePlacementWatch)
        } finally {
            controller.dispose()
            scope.cancel()
        }
    }

    @Test
    fun masonryKernelInitialCapacityHintMatchesDefaultBitForBit() {
        val ratios = SpatialIndexEngine.AspectRatioLookup { pos -> (60 + (pos * 37) % 121) / 100f }
        val widths = intArrayOf(0, 18, 840, 1080)
        val columnsList = intArrayOf(1, 2, 3, 5)
        for (width in widths) {
            for (columns in columnsList) {
                verifyInitialCapacityHints(ratios, width, columns)
            }
        }
    }

    private fun verifyInitialCapacityHints(
        ratios: SpatialIndexEngine.AspectRatioLookup,
        width: Int,
        columns: Int,
    ) {
        val itemCount = 400
        val baseline = SpatialIndexEngine.masonry(ratios, width, columns, 12, 16, null)
        baseline.ensureThrough(Long.MAX_VALUE, itemCount)
        val hints = intArrayOf(-1, 0, 4, 8, 64, 400, 1_024)
        for (hint in hints) {
            val hinted = SpatialIndexEngine.masonry(ratios, width, columns, 12, 16, null, hint)
            hinted.ensureThrough(Long.MAX_VALUE, itemCount)
            assertEngineParity(baseline, hinted, itemCount)
        }
    }

    private fun assertEngineParity(
        baseline: SpatialIndexEngine,
        hinted: SpatialIndexEngine,
        itemCount: Int,
    ) {
        assertEquals(baseline.packedCount(), hinted.packedCount())
        assertEquals(baseline.totalExtent(), hinted.totalExtent())
        assertEquals(baseline.knownRowCount(), hinted.knownRowCount())
        assertEquals(baseline.columnCount(), hinted.columnCount())
        for (pos in 0 until baseline.packedCount()) {
            assertEquals(baseline.itemStart(pos), hinted.itemStart(pos))
            assertEquals(baseline.itemEnd(pos), hinted.itemEnd(pos))
            assertEquals(baseline.itemCrossStart(pos), hinted.itemCrossStart(pos))
            assertEquals(baseline.itemCrossSize(pos), hinted.itemCrossSize(pos))
            assertEquals(baseline.itemLane(pos), hinted.itemLane(pos))
            assertEquals(baseline.itemRow(pos), hinted.itemRow(pos))
        }
        val expectedVis = baseline.queryVisible(2_400L, 4_800L, itemCount)
        val actualVis = hinted.queryVisible(2_400L, 4_800L, itemCount)
        assertEquals(expectedVis, actualVis)
        for (slot in 0 until expectedVis) {
            assertEquals(baseline.visiblePosition(slot), hinted.visiblePosition(slot))
        }
    }

    private fun verifyWidthCacheRoundTrip(masonry: Boolean) {
        withSpatialFixture(masonry = masonry) { fixture ->
            // Match the gallery reflow benchmark: scroll 180 * 47 = 8,460 px at 1,080 px width.
            fixture.measure(1080)
            repeat(180) {
                fixture.state.scrollEngine.consume(47f)
                fixture.measure(1080)
            }
            assertEquals(8460L, fixture.state.scrollOffsetPixels)
            val wide = fixture.state.layoutInfo.visibleItemsInfo
            val engine1080 = fixture.currentEngine()
            val packed1080 = engine1080.packedCount()
            val anchor = wide.first()
            assertTrue(fixture.controller.prefetcher.activeHandleCount > 0)

            // Shrink 1080 -> 840: anchor stays within <= 2 px and prefetch is deferred on resize frame.
            val narrow = fixture.measure(840)
            val engine840 = fixture.currentEngine()
            assertNotSame(engine1080, engine840)
            val narrowAnchor = narrow.single { it.key == anchor.key }
            assertTrue(abs(narrowAnchor.offset.y - anchor.offset.y) <= 2)
            assertEquals(ParchmentWorkingRange.Empty, fixture.controller.prefetcher.currentWorkingRange)
            assertEquals(0, fixture.controller.prefetcher.activeHandleCount)

            // Restore 840 -> 1080: exact 1-slot cache hit, zero repacking, identical geometry.
            val readsBeforeRestore = fixture.ratioReads
            val restored = fixture.measure(1080)
            assertSame(engine1080, fixture.currentEngine())
            assertEquals(packed1080, engine1080.packedCount())
            assertEquals(readsBeforeRestore, fixture.ratioReads)
            assertEquals(wide, restored)
            assertEquals(0, fixture.controller.prefetcher.activeHandleCount)

            // Next idle/scroll pass resumes prefetch cleanly with 1080px constraints.
            fixture.measure(1080)
            assertTrue(fixture.controller.prefetcher.activeHandleCount > 0)
            assertTrue(fixture.controller.prefetcher.currentWorkingRange.firstIndex > wide.last().index)

            // Second shrink 1080 -> 840 hits the swapped 1-slot cache with zero repacking.
            val narrowAgain = fixture.measure(840)
            assertSame(engine840, fixture.currentEngine())
            assertEquals(narrow, narrowAgain)
        }
    }

    private fun withSpatialFixture(
        masonry: Boolean = true,
        block: (SpatialFixture) -> Unit,
    ) {
        val fixture = SpatialFixture(masonry)
        try {
            block(fixture)
        } finally {
            fixture.close()
        }
    }

    private class SpatialFixture(
        private val masonry: Boolean,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val state = ParchmentState()
        private val provider =
            mutableStateOf(PatternItemProvider.collect { snapshot(SequentialSnapshot(10_000, offset = 0L)) {} })
        val controller = SpatialGridController(state, provider, scope, null)
        private val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 1 }
        private val flags = SpatialGridFlags(PaddingValues(), false, false, false, true)
        var ratioReads: Int = 0
            private set
        private val defaultRatios =
            ItemAspectRatios { pos ->
                ratioReads++
                (60 + (pos * 37) % 121) / 100f
            }

        init {
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.attach(controller, controller)
        }

        fun setSnapshot(snapshot: ParchmentSnapshot) {
            provider.value = PatternItemProvider.collect { snapshot(snapshot) {} }
        }

        fun currentEngine(): SpatialIndexEngine = checkNotNull(controller.currentSpatialEngine)

        fun measure(
            width: Int,
            lookup: ItemAspectRatios = defaultRatios,
            lanes: Int = 3,
            hGap: Int = 21,
            vGap: Int = 21,
        ): List<ParchmentItemInfo> {
            controller.sync(SpatialGridConfig(masonry, lookup, lanes, 578, hGap, vGap), flags)
            with(controller) { measureScope.measure(Constraints.fixed(width, 2400)) }.placeChildren()
            return state.layoutInfo.visibleItemsInfo
        }

        fun close() {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }

    private class SequentialSnapshot(
        override val itemCount: Int,
        private val offset: Long,
    ) : ParchmentSnapshot {
        override fun idAt(position: Int): Long = offset + position.toLong()

        override fun positionForStableId(stableId: Long): Int {
            val local = stableId - offset
            return if (local in 0L until itemCount.toLong()) local.toInt() else -1
        }
    }
}
