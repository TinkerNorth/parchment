// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mobi.parchment.compose.lazy.ParchmentCardDeckScope
import mobi.parchment.compose.lazy.ParchmentCompositeParentData
import mobi.parchment.compose.lazy.ParchmentItemAnimationNode
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentScrollOutcome
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternContentCollector
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.SegmentedSnapshot
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.core.SpatialScrollEngine
import mobi.parchment.compose.lazy.internal.core.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.itemsIndexed
import mobi.parchment.compose.lazy.motion.AnimationFrameContext
import mobi.parchment.compose.lazy.revealItem
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

public class NativeSnapshotSelectionAnimatorHardeningTest {
    @Test
    public fun listAndDeckKeysUseLocalIndicesAndAbsoluteFallbacks() {
        val models = listOf(10L, 20L)
        val pattern =
            PatternItemProvider.collect {
                items(models, key = { it }) {}
                itemsIndexed(models, key = { index, model -> model * 10 + index }) { _, _ -> }
                items(models) {}
                itemsIndexed(models) { _, _ -> }
            }
        val deck = ParchmentCardDeckScope()
        deck.items(models, key = { it }) {}
        deck.itemsIndexed(models, key = { index, model -> model * 10 + index }) { _, _ -> }
        deck.items(models) {}
        deck.itemsIndexed(models) { _, _ -> }

        val expected = longArrayOf(10L, 20L, 100L, 201L, 4L, 5L, 6L, 7L)
        for (provider in listOf(pattern, deck.build())) {
            assertEquals(expected.size, provider.itemCount)
            for (index in expected.indices) {
                assertEquals(expected[index], provider.idAt(index))
                assertEquals(index, provider.positionForStableId(expected[index]))
            }
        }
    }

    @Test
    public fun segmentedSnapshotHandlesMillionOrdinalAndMixedBackingLazily() {
        val million = 1_000_000
        val ordinalProvider = PatternItemProvider.collect { items(million) { _ -> } }
        assertTrue(ordinalProvider.snapshot is SegmentedSnapshot)
        assertEquals(million, ordinalProvider.itemCount)
        assertEquals(0L, ordinalProvider.idAt(0))
        assertEquals(999_999L, ordinalProvider.idAt(million - 1))
        assertEquals(500_000, ordinalProvider.positionForStableId(500_000L))
        assertEquals(-1, ordinalProvider.positionForStableId(-1L))
        assertEquals(-1, ordinalProvider.positionForStableId(million.toLong()))

        val backing = MillionStridedSnapshot(million, offset = 10_000_000L, stride = 2L)
        val mixedProvider =
            PatternItemProvider.collect {
                item(key = -1L) {}
                snapshot(backing) { _ -> }
                items(5) { _ -> }
                item(key = -2L) {}
            }
        assertEquals(million + 7, mixedProvider.itemCount)
        assertEquals(-1L, mixedProvider.idAt(0))
        assertEquals(10_000_000L, mixedProvider.idAt(1))
        assertEquals(backing.idAt(million - 1), mixedProvider.idAt(million))
        assertEquals((million + 1).toLong(), mixedProvider.idAt(million + 1))
        assertEquals(-2L, mixedProvider.idAt(million + 6))
        assertEquals(500_001, mixedProvider.positionForStableId(backing.idAt(500_000)))
        assertEquals(million + 3, mixedProvider.positionForStableId((million + 3).toLong()))
        assertEquals(0, mixedProvider.positionForStableId(-1L))
        assertEquals(million + 6, mixedProvider.positionForStableId(-2L))
        assertEquals(-1, mixedProvider.positionForStableId(-99L))
    }

    @Test
    public fun segmentedSnapshotLazilyIndexesCustomKeysAndRejectsDuplicates() {
        val million = 1_000_000
        var customKeyCalls = 0
        val lazyCustomProvider =
            PatternItemProvider.collect {
                items(
                    count = million,
                    key = { index ->
                        customKeyCalls++
                        index.toLong() * 10L
                    },
                ) { _ -> }
            }
        assertEquals(0, customKeyCalls)
        assertEquals(420L, lazyCustomProvider.idAt(42))
        assertEquals(1, customKeyCalls)

        val duplicateProvider =
            PatternItemProvider.collect {
                items(
                    count = 4,
                    key = { index -> if (index == 3) 10L else index.toLong() * 10L },
                ) { _ -> }
            }
        try {
            val pos = duplicateProvider.positionForStableId(10L)
            fail("Expected duplicate key to fail, got position $pos")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Duplicate stable key 10"))
        }
    }

    @Test
    public fun patternContentCollectorCurrentCountTracksSegmentsInO1() {
        val collector = PatternContentCollector()
        val million = MillionStridedSnapshot(1_000_000, offset = 0L, stride = 1L)
        assertEquals(0, collector.currentCount)

        collector.item(key = -1L) {}
        assertEquals(1, collector.currentCount)

        collector.items(0) { _ -> }
        assertEquals(1, collector.currentCount)

        collector.items(250_000) { _ -> }
        assertEquals(250_001, collector.currentCount)

        collector.snapshot(million) { _ -> }
        assertEquals(1_250_001, collector.currentCount)

        collector.item(key = -2L) {}
        assertEquals(1_250_002, collector.currentCount)
        assertEquals(1_250_002, collector.build().itemCount)
    }

    @Test
    public fun selectionStateIsSelectedIsSnapshotObservableAcrossMutations() {
        val selection = ParchmentSelectionState()
        val observedReads = LinkedHashSet<Any>()
        val initialSelected =
            Snapshot.observe(readObserver = { observedReads += it }) { selection.isSelected(42L) }
        assertFalse(initialSelected)
        assertTrue("isSelected must read Compose snapshot state", observedReads.isNotEmpty())

        var appliedOverlap = false
        val applyHandle =
            Snapshot.registerApplyObserver { changed, _ ->
                if (changed.any { it in observedReads }) appliedOverlap = true
            }
        try {
            Snapshot.withMutableSnapshot { selection.toggle(42L) }
            assertTrue("toggle must invalidate snapshot readers of isSelected", appliedOverlap)
            assertTrue(selection.isSelected(42L))

            appliedOverlap = false
            Snapshot.withMutableSnapshot { selection.setSelected(42L, false) }
            assertTrue("setSelected must invalidate snapshot readers of isSelected", appliedOverlap)
            assertFalse(selection.isSelected(42L))

            appliedOverlap = false
            Snapshot.withMutableSnapshot { selection.restoreSelectedKeys(longArrayOf(7L, 8L)) }
            assertTrue("restoreSelectedKeys must invalidate snapshot readers", appliedOverlap)
            assertTrue(selection.isSelected(7L))

            appliedOverlap = false
            Snapshot.withMutableSnapshot { selection.clear() }
            assertTrue("clear must invalidate snapshot readers", appliedOverlap)
            assertFalse(selection.isSelected(7L))
        } finally {
            applyHandle.dispose()
        }
    }

    @Test
    public fun selectionStateSelectRangeSupportsMillionSnapshotWithoutMaterializing() {
        val selection = ParchmentSelectionState()
        val observedReads = LinkedHashSet<Any>()
        assertFalse(Snapshot.observe(readObserver = { observedReads += it }) { selection.isSelected(1_500_002L) })

        var appliedOverlap = false
        val applyHandle =
            Snapshot.registerApplyObserver { changed, _ ->
                if (changed.any { it in observedReads }) appliedOverlap = true
            }
        var idAtCalls = 0
        val millionSnapshot =
            object : ParchmentSnapshot {
                override val itemCount: Int = 1_000_000

                override fun idAt(position: Int): Long {
                    idAtCalls++
                    return 1_000_000L + position.toLong()
                }

                override fun positionForStableId(stableId: Long): Int {
                    val local = stableId - 1_000_000L
                    return if (local in 0L until itemCount.toLong()) local.toInt() else -1
                }
            }
        try {
            Snapshot.withMutableSnapshot {
                selection.selectRange(millionSnapshot, fromKey = 1_500_004L, toKey = 1_500_000L)
            }
            assertTrue("selectRange(snapshot) must invalidate snapshot readers", appliedOverlap)
            assertEquals(5, idAtCalls)
            assertEquals(
                listOf(1_500_000L, 1_500_001L, 1_500_002L, 1_500_003L, 1_500_004L),
                selection.selectedKeys,
            )
            assertTrue(selection.isSelected(1_500_002L))
            selection.selectRange(millionSnapshot, fromKey = 1_500_000L, toKey = -99L)
            assertEquals(5, selection.count)
        } finally {
            applyHandle.dispose()
        }
    }

    @Test
    public fun spatialScrollEngineGuardsNonFiniteDeltasWithoutThrowing() {
        val engine = SpatialScrollEngine()
        val remeasurement = FakeRemeasurement()
        engine.onRemeasurementAvailable(remeasurement)
        engine.updateBounds(5_000L)
        engine.jumpTo(1_000L)
        val remeasuresBefore = remeasurement.remeasureCount

        assertEquals(0f, engine.consume(Float.NaN), 0f)
        assertEquals(0f, engine.consume(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, engine.consume(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(1_000L, engine.offset)
        assertEquals(0.0, engine.fraction, 0.0)
        assertEquals(remeasuresBefore, remeasurement.remeasureCount)

        assertEquals(25f, engine.consume(25f), 1e-5f)
        assertEquals(1_025L, engine.offset)
        assertEquals(remeasuresBefore + 1, remeasurement.remeasureCount)
    }

    @Test
    public fun stateTracksTotalCountGenerationAndHealingConvergence() {
        runBlocking {
            val state = ParchmentState()
            val countReads = LinkedHashSet<Any>()
            assertEquals(0, Snapshot.observe(readObserver = { countReads += it }) { state.totalItemsCount })
            assertTrue(countReads.isNotEmpty())

            val genReads = LinkedHashSet<Any>()
            assertEquals(0, Snapshot.observe(readObserver = { genReads += it }) { state.scrollCommandGeneration })
            assertTrue(genReads.isNotEmpty())

            val resolver = VariableHeightHealingResolver(state)
            state.scrollEngine.onRemeasurementAvailable(resolver)
            state.scrollEngine.updateBounds(100_000L)
            state.attach(resolver, resolver)

            withContext(FakeMonotonicFrameClock(advanceBeforeFrame = true)) {
                state.animateScrollToItem(index = 500, scrollOffset = 0)
            }
            assertEquals(50_640L, state.scrollOffsetPixels)
            assertEquals(1, state.scrollCommandGeneration)

            state.scrollToItem(index = 0, scrollOffset = 0)
            assertEquals(2, state.scrollCommandGeneration)
        }
    }

    @Test
    public fun revealItemReturnsInterruptedWhenClampedShortAndCompletedWhenVisible() {
        runBlocking {
            val state = ParchmentState()
            val clampedResolver =
                object : ScrollTargetResolver {
                    override val viewportExtent: Int = 300
                    override val itemCount: Int = 20

                    override fun indexForKey(key: Any): Int = (key as? Long)?.takeIf { it in 0L..19L }?.toInt() ?: -1

                    override fun scrollOffsetForItem(
                        index: Int,
                        edgeFromPadding: Int,
                    ): Long = index.toLong() * 100L + edgeFromPadding
                }
            val visibleAt500 =
                layoutInfoForIndices(
                    indices = listOf(5, 6, 7),
                    viewportStartOffset = 500L,
                    viewportHeight = 300,
                    totalItemsCount = 20,
                )
            state.scrollEngine.onRemeasurementAvailable(
                FakeRemeasurement {
                    if (state.scrollOffsetPixels == 500L) {
                        state.applyMeasureResult(visibleAt500, 5, 0, null)
                    }
                },
            )
            state.scrollEngine.updateBounds(500L)
            state.attach(clampedResolver, clampedResolver)
            state.applyMeasureResult(visibleAt500, 5, 0, null)
            assertEquals(20, state.totalItemsCount)

            assertEquals(ParchmentScrollOutcome.INTERRUPTED, state.revealItem(key = 15L, animate = false))
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 6L, animate = false))
        }
    }

    @Test
    public fun layoutInfoFindVisibleItemHandlesContiguousSparseAndWrappedLists() {
        assertNull(ParchmentLayoutInfo.Empty.findVisibleItem(0))

        val contiguous = layoutInfoForIndices(listOf(10, 11, 12, 13, 14), 1_000L, 500, 50)
        assertEquals(10, contiguous.findVisibleItem(10)?.index)
        assertEquals(13, contiguous.findVisibleItem(13)?.index)
        assertEquals(14, contiguous.findVisibleItem(14)?.index)
        assertNull(contiguous.findVisibleItem(9))
        assertNull(contiguous.findVisibleItem(15))

        val sparse = layoutInfoForIndices(listOf(0, 10, 12, 15, 30), 0L, 500, 50)
        assertEquals(0, sparse.findVisibleItem(0)?.index)
        assertEquals(12, sparse.findVisibleItem(12)?.index)
        assertEquals(30, sparse.findVisibleItem(30)?.index)
        assertNull(sparse.findVisibleItem(11))
        assertNull(sparse.findVisibleItem(29))

        val wrapped = layoutInfoForIndices(listOf(18, 19, 0, 1), 0L, 400, 20)
        assertEquals(18, wrapped.findVisibleItem(18)?.index)
        assertEquals(0, wrapped.findVisibleItem(0)?.index)
        assertEquals(1, wrapped.findVisibleItem(1)?.index)
        assertNull(wrapped.findVisibleItem(2))
    }

    @Test
    public fun itemAnimationNodePreservesExistingParentDataAndUnwrapsCleanly() {
        val spec = testAnimationSpec()
        val existingParentData = Any()
        val node = ParchmentItemAnimationNode(spec)
        val density = Density(density = 1f)
        val directData = with(node) { density.modifyParentData(null) }
        assertSame(spec, directData)
        assertSame(spec, extractItemAnimationSpec(directData))

        val compositeData = with(node) { density.modifyParentData(existingParentData) }
        assertTrue(compositeData is ParchmentCompositeParentData)
        assertSame(existingParentData, (compositeData as ParchmentCompositeParentData).previous)
        assertSame(spec, extractItemAnimationSpec(compositeData))
        assertNull(extractItemAnimationSpec(existingParentData))

        val updatedSpec = ParchmentItemAnimationSpec(null, spec.placementSpec, null)
        val updatedNode = ParchmentItemAnimationNode(updatedSpec)
        val rewrappedData = with(updatedNode) { density.modifyParentData(compositeData) }
        assertTrue(rewrappedData is ParchmentCompositeParentData)
        assertSame(existingParentData, (rewrappedData as ParchmentCompositeParentData).previous)
        assertSame(updatedSpec, extractItemAnimationSpec(rewrappedData))
    }

    @Test
    public fun itemAnimatorSkipsMeasureReadsPreservesRemovalOffsetAndFastPaths() {
        val scope =
            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + FakeMonotonicFrameClock(manualStepping = true))
        try {
            val animator = ParchmentItemAnimator(scope, graphicsContext = null)
            val spec = testAnimationSpec()

            // Zero-alloc fast path when no entries carry animation specs.
            animator.prepareFrame(
                entries = listOf(animInput(1L, 0, spec = null)),
                frame = AnimationFrameContext(0L, IntOffset.Zero, animationsDisabled = false) { it == 1L },
            )
            assertFalse(animator.hasActiveAnimations)

            // Frame 1: snapshot contains {10L, 11L}, only 10L visible with spec.
            var measureReads = 0
            val frame1 = AnimationFrameContext(0L, IntOffset.Zero, false) { it == 10L || it == 11L }
            animator.prepareFrameCountingReads(listOf(animInput(10L, 100, spec)), frame1) { measureReads++ }
            assertEquals(0, measureReads)
            assertTrue(animator.hasActiveAnimations)

            // Frame 2: viewport expansion (scrollDelta == 0) reveals pre-existing 11L -> must NOT fade in.
            val frame2Entries = listOf(animInput(10L, 100, spec), animInput(11L, 200, spec))
            animator.prepareFrameCountingReads(frame2Entries, frame1) { measureReads++ }
            assertEquals(0, measureReads)
            assertEquals(1f, animator.placementFor(11L, IntOffset(0, 200)).alpha, 1e-5f)

            // Frame 3: newly added 99L prepended while scrolling -> fades in; 10L moves y=100->300 (delta=-250).
            val frame3Entries = listOf(animInput(99L, 0, spec), animInput(10L, 300, spec), animInput(11L, 150, spec))
            val frame3 = AnimationFrameContext(50L, IntOffset(0, -50), false) { it == 99L || it == 10L || it == 11L }
            animator.prepareFrameCountingReads(frame3Entries, frame3) { measureReads++ }
            assertEquals(0, measureReads)
            assertEquals(0f, animator.placementFor(99L, IntOffset(0, 0)).alpha, 1e-5f)
            assertEquals(IntOffset(0, 50), animator.placementFor(10L, IntOffset(0, 300)).offset)

            // Frame 4: mid-placement removal of 10L preserves active delta: 300 + (-250) + (-20) = 30.
            val frame4Entries = listOf(animInput(99L, -20, spec), animInput(11L, 130, spec))
            val frame4 = AnimationFrameContext(70L, IntOffset(0, -20), false) { it == 99L || it == 11L }
            animator.prepareFrameCountingReads(frame4Entries, frame4) { measureReads++ }
            assertEquals(0, measureReads)
            assertEquals(IntOffset(0, 30), animator.lastRemovedStartOffset)

            animator.releaseAll()
            assertFalse(animator.hasActiveAnimations)
        } finally {
            scope.cancel()
        }
    }
}

private fun testAnimationSpec(): ParchmentItemAnimationSpec =
    ParchmentItemAnimationSpec(
        fadeInSpec = tween(durationMillis = 150),
        placementSpec = tween(durationMillis = 150),
        fadeOutSpec = tween(durationMillis = 150),
    )

private fun animInput(
    key: Long,
    y: Int,
    spec: ParchmentItemAnimationSpec?,
): VisibleItemAnimationInput = VisibleItemAnimationInput(key, IntOffset(0, y), IntSize(100, 100), spec)

private fun ParchmentItemAnimator.prepareFrameCountingReads(
    entries: List<VisibleItemAnimationInput>,
    frame: AnimationFrameContext,
    onRead: () -> Unit,
) {
    Snapshot.observe(readObserver = { onRead() }) {
        prepareFrame(entries = entries, frame = frame)
    }
}

private fun layoutInfoForIndices(
    indices: List<Int>,
    viewportStartOffset: Long,
    viewportHeight: Int,
    totalItemsCount: Int,
): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo =
            indices.mapIndexed { slot, idx ->
                ParchmentItemInfo(idx, idx.toLong(), IntOffset(0, slot * 100), IntSize(200, 100))
            },
        viewportStartOffset = viewportStartOffset,
        viewportEndOffset = viewportStartOffset + viewportHeight.toLong(),
        totalItemsCount = totalItemsCount,
        viewportSize = IntSize(200, viewportHeight),
        orientation = Orientation.Vertical,
    )

private class VariableHeightHealingResolver(
    private val state: ParchmentState,
) : ScrollTargetResolver,
    Remeasurement {
    private var stage: Int = 0
    override val viewportExtent: Int = 400
    override val itemCount: Int = 1_000

    override fun indexForKey(key: Any): Int = (key as? Long)?.takeIf { it in 0L..<itemCount.toLong() }?.toInt() ?: -1

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long =
        when (stage) {
            0 -> 50_000L + edgeFromPadding
            1 -> 50_600L + edgeFromPadding
            else -> 50_640L + edgeFromPadding
        }

    override fun forceRemeasure() {
        if (stage == 0 && state.scrollOffsetPixels >= 49_200L) {
            stage = 1
        } else if (stage == 1 && state.scrollOffsetPixels >= 50_600L) {
            stage = 2
        }
    }
}

private class MillionStridedSnapshot(
    override val itemCount: Int,
    private val offset: Long,
    private val stride: Long,
) : ParchmentSnapshot {
    override fun idAt(position: Int): Long = offset + position.toLong() * stride

    override fun positionForStableId(stableId: Long): Int {
        val shifted = stableId - offset
        if (shifted < 0L || shifted % stride != 0L) return -1
        val candidate = shifted / stride
        return if (candidate in 0L until itemCount.toLong()) candidate.toInt() else -1
    }
}
