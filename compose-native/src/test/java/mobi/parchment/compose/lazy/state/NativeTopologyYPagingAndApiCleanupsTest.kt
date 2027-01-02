// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.layout.GridControllerHarness
import mobi.parchment.compose.lazy.layout.ListControllerHarness
import mobi.parchment.compose.lazy.parchmentStableKey
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxSceneMap
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID
import mobi.parchment.compose.lazy.library.R as NativeR

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeTopologyYPagingAndApiCleanupsTest {
    @Test
    public fun mergedSeparatorDropsOnlyItsMeasurementOnPrependAndTailEviction() {
        verifyMergedSeparator(null, 96)
    }

    @Test
    public fun mergedSeparatorDropsItsSparseDeltaAndKeepsNeighborDeltas() {
        val provider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 80

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = count.toLong() * 80L
            }
        verifyMergedSeparator(provider, 80)
    }

    private fun verifyMergedSeparator(
        provider: ParchmentItemExtentProvider?,
        estimate: Int,
    ) {
        val state = ParchmentState()
        val ids = mutableStateOf(listOf(500L) + (10L until 100L))
        val events = ArrayList<ParchmentPrependEvent>()
        val harness =
            ListControllerHarness(
                state,
                ids,
                mapOf(500L to 240, 10L to 134),
                ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                provider,
            ) { events.add(it) }
        try {
            harness.measure(300, 600)
            val extents = requireNotNull(harness.controller.currentExtentSurface)
            assertEquals(240, extents.extentOf(0))
            assertEquals(134, extents.extentOf(1))
            state.scrollEngine.consume(700f)
            harness.measure(300, 600)
            val anchor = state.layoutInfo.visibleItemsInfo.first()

            ids.value = listOf(501L) + (8L until 98L)
            harness.measure(300, 600)

            assertSame(extents, harness.controller.currentExtentSurface)
            assertEquals(estimate, extents.extentOf(2))
            assertEquals(134, extents.extentOf(3))
            assertEquals(listOf(ParchmentPrependEvent(2, 0, anchor.key)), events)
            val restored = state.layoutInfo.visibleItemsInfo.first { it.key == anchor.key }
            assertEquals(anchor.offset, restored.offset)
        } finally {
            harness.dispose()
        }
    }

    @Test
    public fun mergedSeparatorInvalidatesOnlyTheAffectedGridBandAfterAlignedPrepend() {
        val ids = mutableStateOf(listOf(500L) + (10L until 100L))
        val state = ParchmentState()
        val events = ArrayList<ParchmentPrependEvent>()
        val harness = GridControllerHarness(state, ids) { events.add(it) }
        val policy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
        try {
            harness.measure(policy)
            val bands = requireNotNull(harness.controller.currentBandExtents)
            val retainedHeight = bands.extentOf(1)
            assertEquals(150, bands.extentOf(0))
            state.scrollEngine.consume(700f)
            harness.measure(policy)
            val anchor = state.layoutInfo.visibleItemsInfo.first()

            ids.value = listOf(501L) + (7L until 100L)
            harness.measure(policy)

            assertSame(bands, harness.controller.currentBandExtents)
            assertEquals(96, bands.extentOf(1))
            assertEquals(retainedHeight, bands.extentOf(2))
            assertEquals(listOf(ParchmentPrependEvent(3, 0, anchor.key)), events)
            val restored = state.layoutInfo.visibleItemsInfo.first { it.key == anchor.key }
            assertEquals(anchor.offset, restored.offset)
        } finally {
            harness.dispose()
        }
    }

    @Test
    public fun oneDataRowAndFooterRecognizeAppendWithoutMisclassifyingReplacements() {
        val before = PrependAnchorCore.capture(listSnapshot(listOf(10L, 999L)))
        val after = listSnapshot(listOf(10L, 11L, 999L))
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(after, before, ParchmentAnchor(999L, 1, 0)))
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(after, before, ParchmentAnchor(10L, 0, 0)))
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(after, before, ParchmentAnchor(50L, 1, 0)))
        val replaced = listSnapshot(listOf(10L, 11L, 12L))
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(replaced, before, null))
        val pureAppend = listSnapshot(listOf(10L, 999L, 11L))
        assertEquals(0, PrependAnchorCore.detectAppendFooterCount(pureAppend, before, null))
    }

    @Test
    public fun boundaryMetaDetectsAppendWithFooterHeaderPrependSeparatorMergeAndRejectsRotations() {
        val base = listSnapshot(listOf(10L, 11L, 12L, 13L, 14L, 15L))
        val meta = PrependAnchorCore.capture(base)

        // Pure tail append -> footerCount == 0
        val pureAppend = listSnapshot(listOf(10L, 11L, 12L, 13L, 14L, 15L, 16L, 17L))
        assertEquals(0, PrependAnchorCore.detectAppendFooterCount(pureAppend, meta, anchor = null))

        // Append before a trailing LoadState footer -> footerCount == 1
        val withFooter = listSnapshot(listOf(10L, 11L, 12L, 13L, 999L))
        val footerMeta = PrependAnchorCore.capture(withFooter)
        val appendedBeforeFooter = listSnapshot(listOf(10L, 11L, 12L, 13L, 14L, 15L, 999L))
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(appendedBeforeFooter, footerMeta, anchor = null))

        // Prepend at index 0 -> insertIndex == 0, delta == 3
        val prepended0 = listSnapshot(listOf(7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L, 15L))
        val packed0 = PrependAnchorCore.detectPrependPacked(prepended0, meta, anchor = null)
        assertTrue(packed0 >= 0L)
        assertEquals(0, PrependAnchorCore.unpackInsertIndex(packed0))
        assertEquals(3, PrependAnchorCore.unpackDelta(packed0))

        // Prepend after a static leading header at index 0 -> insertIndex == 1, delta == 2
        val withHeader = listSnapshot(listOf(1L, 10L, 11L, 12L, 13L, 14L))
        val headerMeta = PrependAnchorCore.capture(withHeader)
        val prependedAfterHeader = listSnapshot(listOf(1L, 8L, 9L, 10L, 11L, 12L, 13L, 14L))
        val packedHeader = PrependAnchorCore.detectPrependPacked(prependedAfterHeader, headerMeta, anchor = null)
        assertTrue(packedHeader >= 0L)
        assertEquals(1, PrependAnchorCore.unpackInsertIndex(packedHeader))
        assertEquals(2, PrependAnchorCore.unpackDelta(packedHeader))

        // Merged boundary separator at index 0 (old firstId removed, old secondId shifted by +delta)
        val withSep = listSnapshot(listOf(500L, 10L, 11L, 12L, 13L, 14L))
        val sepMeta = PrependAnchorCore.capture(withSep)
        val mergedSep = listSnapshot(listOf(501L, 8L, 9L, 10L, 11L, 12L, 13L, 14L))
        val packedMerged = PrependAnchorCore.detectPrependPacked(mergedSep, sepMeta, anchor = null)
        assertTrue(packedMerged >= 0L)
        assertEquals(2, PrependAnchorCore.unpackDelta(packedMerged))

        // Prepend with maxSize tail eviction (count unchanged)
        val evicted = listSnapshot(listOf(8L, 9L, 10L, 11L, 12L, 13L))
        val packedEvicted = PrependAnchorCore.detectPrependPacked(evicted, meta, anchor = null)
        assertTrue(packedEvicted >= 0L)
        assertEquals(2, PrependAnchorCore.unpackDelta(packedEvicted))

        // Rotation / reorder guard MUST reject [A,B,C,D] -> [D,C,A,B] and [C,D,A,B]
        val abcd = listSnapshot(listOf(1L, 2L, 3L, 4L))
        val abcdMeta = PrependAnchorCore.capture(abcd)
        val rot1 = listSnapshot(listOf(4L, 3L, 1L, 2L))
        val rot2 = listSnapshot(listOf(3L, 4L, 1L, 2L))
        assertTrue(PrependAnchorCore.detectPrependPacked(rot1, abcdMeta, null) < 0L)
        assertTrue(PrependAnchorCore.detectPrependPacked(rot2, abcdMeta, null) < 0L)
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(rot1, abcdMeta, null))
    }

    @Test
    public fun listExtentSurfaceInsertBeforeTailSpliceInsertAtAndTruncateTailMatchOracle() {
        // 1. Insert items before trailing footer preserves all prior measured heights + footer height
        val surface =
            ListExtentSurface(itemCount = 6, spacingPx = 4, provider = null, vertical = true, defaultExtentPx = 50)
        assertTrue(surface.observeMeasured(0, 120))
        assertTrue(surface.observeMeasured(2, 180))
        assertTrue(surface.observeMeasured(5, 72)) // trailing LoadState footer
        assertTrue(surface.canInsertItemsBeforeTail(1, 3))
        surface.insertItemsBeforeTail(1, 3)
        assertEquals(9, surface.itemCount)
        assertEquals(120, surface.extentOf(0))
        assertEquals(180, surface.extentOf(2))
        assertEquals(50, surface.extentOf(5))
        assertEquals(50, surface.extentOf(7))
        assertEquals(72, surface.extentOf(8))

        // 2. Splice insert at index 1 preserves static header height at index 0 and shifts body heights
        assertTrue(surface.canSpliceInsertAt(1, 2, 1))
        surface.spliceInsertAt(1, 2, 1)
        assertEquals(10, surface.itemCount)
        assertEquals(120, surface.extentOf(0)) // static header untouched!
        assertEquals(50, surface.extentOf(1))
        assertEquals(50, surface.extentOf(2))
        assertEquals(180, surface.extentOf(4)) // shifted from 2 -> 4

        // 3. Truncate tail shrinks count cleanly while retaining earlier heights
        surface.truncateTail(8)
        assertEquals(8, surface.itemCount)
        assertEquals(120, surface.extentOf(0))
        assertEquals(180, surface.extentOf(4))

        // 4. Provider-backed prefix mode supports insertItemsBeforeTail and spliceInsertAt
        val prefixProvider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 60

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = count.toLong() * 60L
            }
        val prefixed = ListExtentSurface(itemCount = 10, spacingPx = 0, provider = prefixProvider, vertical = true)
        assertTrue(prefixed.observeMeasured(0, 150))
        assertTrue(prefixed.observeMeasured(4, 210))
        assertTrue(prefixed.observeMeasured(9, 88))
        assertTrue(prefixed.canInsertItemsBeforeTail(1, 5))
        prefixed.insertItemsBeforeTail(1, 5)
        assertEquals(15, prefixed.itemCount)
        assertEquals(150, prefixed.extentOf(0))
        assertEquals(210, prefixed.extentOf(4))
        assertEquals(88, prefixed.extentOf(14))

        assertTrue(prefixed.canSpliceInsertAt(1, 3, 2))
        prefixed.spliceInsertAt(1, 3, 2)
        assertEquals(16, prefixed.itemCount)
        assertEquals(150, prefixed.extentOf(0))
        assertEquals(210, prefixed.extentOf(7))
    }

    @Test
    public fun parchmentStableKeyIsDeterministicDomainSeparatedAndSegmentedSnapshotUsesNeighborhoodLookup() {
        assertEquals(42L, parchmentStableKey(42L))
        assertEquals(parchmentStableKey("abc"), parchmentStableKey("abc"))
        assertNotEquals(parchmentStableKey("42"), parchmentStableKey(42L))
        assertNotEquals(parchmentStableKey(42), parchmentStableKey("42"))
        val uuid = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
        val sameUuid = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
        assertEquals(parchmentStableKey(uuid), parchmentStableKey(sameUuid))
        assertNotEquals(parchmentStableKey(ParchmentMorphMode.LIST), parchmentStableKey(ParchmentMorphMode.GRID))
        assertNotEquals(parchmentStableKey(ParchmentMorphMode.LIST), parchmentStableKey("LIST"))

        // Neighborhood-first lookup on large (> 256) snapshot MUST NOT probe middle indices!
        val probed = HashSet<Int>()
        val largeProvider =
            PatternItemProvider.collect {
                items(
                    count = 2_000,
                    key = { index ->
                        probed.add(index)
                        10_000L + index.toLong()
                    },
                ) { _ -> }
            }
        assertTrue("Collecting large snapshot must remain O(1)", probed.isEmpty())
        assertEquals(5, largeProvider.positionForStableId(10_005L))
        assertEquals(1_995, ParchmentAnchor(11_995L, 1_990, 0).positionIn(largeProvider))
        assertFalse("Neighborhood lookup must not touch middle item 1000", 1_000 in probed)
    }

    @Test
    public fun listProviderForwardsTheAnchorNeighborhoodAcrossALargePrepend() {
        val probes = ArrayList<Int>()
        val provider =
            ListItemProvider.collect(StickyPinTracker()) {
                items(count = 4_116, key = { index ->
                    probes.add(index)
                    index.toLong() - 20L
                }) { _ -> }
            }
        val anchor = ParchmentAnchor(2_000L, 2_000, 0)
        assertEquals(2_020, anchor.positionIn(provider))
        assertTrue("Expected a probe at the shifted anchor", 2_020 in probes)
        assertTrue("Expected a local anchor lookup, read ${probes.size} keys", probes.size < 256)
    }

    @Test
    public fun prependDetectionUsesTheShiftedAnchorNeighborhoodInLargePatternProviders() {
        val previous =
            PatternItemProvider.collect {
                items(count = 4_096, key = { it.toLong() }) { _ -> }
            }
        val before = PrependAnchorCore.capture(previous)
        val probes = ArrayList<Int>()
        val current =
            PatternItemProvider.collect {
                items(count = 4_116, key = { index ->
                    probes.add(index)
                    index.toLong() - 20L
                }) { _ -> }
            }
        val anchor = ParchmentAnchor(2_000L, 2_000, 0)
        val packed = PrependAnchorCore.detectPrependPacked(current, before, anchor)
        assertEquals(20, PrependAnchorCore.unpackDelta(packed))
        assertTrue("Expected a probe at the shifted anchor", 2_020 in probes)
        assertTrue("Expected bounded key probes, read ${probes.size} keys", probes.size < 256)
    }

    @Test
    public fun prefetcherInitialBindSchedulesForwardLookaheadWhenStationary() {
        val prefetcher = ParchmentPrefetcher()
        val requested = ArrayList<Int>()
        val config = ParchmentPrefetchConfig(lookaheadCount = 3)

        // Stationary without initialBind does nothing (preserves fast path)
        prefetcher.update(
            PrefetchWindow(scrollDelta = 0L, firstVisible = 0, lastVisible = 4, itemCount = 30, initialBind = false),
            config,
        ) { idx ->
            requested.add(idx)
            null
        }
        assertTrue(requested.isEmpty())

        // Initial bind schedules forward lookahead immediately
        prefetcher.update(
            PrefetchWindow(scrollDelta = 0L, firstVisible = 0, lastVisible = 4, itemCount = 30, initialBind = true),
            config,
        ) { idx ->
            requested.add(idx)
            null
        }
        assertEquals(listOf(5, 6, 7), requested)
    }

    @Test
    public fun spatialGridTailAppendWithFooterAndPrependAnchorPolicyWork() {
        val state = ParchmentState()
        val idsState = mutableStateOf((0L until 10L).toList() + listOf(999L))
        val providerState =
            mutableStateOf(
                PatternItemProvider.collect {
                    items(count = idsState.value.size, key = { idsState.value[it] }) { _ -> }
                },
            )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val spatialController = SpatialGridController(state, providerState, scope, graphicsContext = null)
        val ratios = ItemAspectRatios { pos -> if (pos % 2 == 0) 1.0f else 1.5f }
        try {
            val measureScope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) { 150 }
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.attach(spatialController, spatialController)
            val justifiedCfg = SpatialGridConfig(false, ratios, fixedLanes = 0, 120, 8, 8)
            val prependEvents = ArrayList<ParchmentPrependEvent>()
            val flags =
                SpatialGridFlags(
                    PaddingValues(),
                    reverseLayout = false,
                    clipToPadding = false,
                    isInspection = true,
                    animationsDisabled = true,
                    prependOptions =
                        PrependAnchorOptions(
                            ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                        ) { prependEvents.add(it) },
                )
            spatialController.sync(justifiedCfg, flags)
            with(spatialController) { measureScope.measure(Constraints.fixed(360, 480)) }.placeChildren()
            val engineBefore = requireNotNull(spatialController.currentSpatialEngine)

            // Append 5 items before footer 999L -> engine instance is reused!
            idsState.value = (0L until 15L).toList() + listOf(999L)
            providerState.value =
                PatternItemProvider.collect {
                    items(count = idsState.value.size, key = { idsState.value[it] }) { _ -> }
                }
            with(spatialController) { measureScope.measure(Constraints.fixed(360, 480)) }.placeChildren()
            assertTrue(spatialController.currentSpatialEngine === engineBefore)

            // Prepend 4 items on Justified -> fires onPrepend and maintains viewport anchor
            idsState.value = (-4L until 15L).toList() + listOf(999L)
            providerState.value =
                PatternItemProvider.collect {
                    items(count = idsState.value.size, key = { idsState.value[it] }) { _ -> }
                }
            with(spatialController) { measureScope.measure(Constraints.fixed(360, 480)) }.placeChildren()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, prependEvents.size)
            assertEquals(4, prependEvents[0].prependedCount)
            assertTrue(state.scrollOffsetPixels > 0L)
        } finally {
            spatialController.dispose()
            state.detach(spatialController)
            scope.cancel()
        }
    }

    @Test
    public fun patternControllerPrependAnchorPolicyMaintainsAnchor() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val patternState = ParchmentState()
        val patternIds = mutableStateOf((100L until 120L).toList())
        val patternProvider =
            mutableStateOf(
                PatternItemProvider.collect {
                    items(count = patternIds.value.size, key = { patternIds.value[it] }) { _ -> }
                },
            )
        val patternEvents = ArrayList<ParchmentPrependEvent>()
        val patternController = PatternLayoutController(patternState, patternProvider, scope, graphicsContext = null)
        try {
            val measureScope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = true) { 150 }
            val pattern = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
            val flags =
                PatternLayoutFlags(
                    reverseLayout = false,
                    clipToPadding = false,
                    circular = false,
                    prependOptions =
                        PrependAnchorOptions(
                            ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                        ) { patternEvents.add(it) },
                )
            patternController.sync(PatternLayoutConfig(pattern, 0, 1f, PaddingValues(), flags), true, true)
            with(patternController) { measureScope.measure(Constraints.fixed(300, 600)) }.placeChildren()

            patternIds.value = (96L until 120L).toList()
            patternProvider.value =
                PatternItemProvider.collect {
                    items(count = patternIds.value.size, key = { patternIds.value[it] }) { _ -> }
                }
            with(patternController) { measureScope.measure(Constraints.fixed(300, 600)) }.placeChildren()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, patternEvents.size)
            assertEquals(4, patternEvents[0].prependedCount)
            assertEquals(100L, patternEvents[0].anchorKey)
            assertTrue(patternState.scrollOffsetPixels > 0L)
        } finally {
            patternController.dispose()
            scope.cancel()
        }
    }

    @Test
    public fun shelfControllerPrependAnchorPolicyMaintainsAnchor() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val shelfState = ParchmentState()
        val shelfTracker = StickyPinTracker()
        val shelfIds = mutableStateOf((100L until 120L).toList())
        val shelfProvider =
            mutableStateOf(
                ListItemProvider.collect(shelfTracker) {
                    items(count = shelfIds.value.size, key = { shelfIds.value[it] }) { _ -> }
                },
            )
        val shelfEvents = ArrayList<ParchmentPrependEvent>()
        val shelfController =
            ListLayoutController(shelfState, shelfProvider, shelfTracker, scope, graphicsContext = null)
        try {
            val measureScope = createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical = false) { 120 }
            val flags =
                ListLayoutFlags(
                    reverseLayout = false,
                    circular = false,
                    prependOptions =
                        PrependAnchorOptions(
                            ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                        ) { shelfEvents.add(it) },
                )
            val cfg = ListLayoutConfig(Orientation.Horizontal, 0, null, 0, PaddingValues(), flags)
            shelfController.sync(cfg, clip = false, inspection = true, disableAnimations = true)
            with(shelfController) { measureScope.measure(Constraints.fixed(360, 120)) }.placeChildren()

            shelfIds.value = (97L until 120L).toList()
            shelfProvider.value =
                ListItemProvider.collect(shelfTracker) {
                    items(count = shelfIds.value.size, key = { shelfIds.value[it] }) { _ -> }
                }
            with(shelfController) { measureScope.measure(Constraints.fixed(360, 120)) }.placeChildren()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, shelfEvents.size)
            assertEquals(3, shelfEvents[0].prependedCount)
            assertEquals(100L, shelfEvents[0].anchorKey)
            assertTrue(shelfState.scrollOffsetPixels > 0L)
        } finally {
            shelfController.dispose()
            scope.cancel()
        }
    }

    @Test
    public fun pureKotlinPublicApiTypesAndLocalizedAccessibilityStringsWorkCleanly() {
        val byPos = ParallaxSceneMap.byPosition(intArrayOf(0, 1, 1))
        assertEquals(byPos, ParallaxSceneMap.byPosition(intArrayOf(0, 1, 1)))
        val byKeys = ParallaxSceneMap(longArrayOf(1L, 2L), longArrayOf(10L, 20L))
        val reordered = ParallaxSceneMap(longArrayOf(2L, 1L), longArrayOf(20L, 10L))
        assertEquals(
            ParallaxOptions.Builder().sceneMap(byKeys).build(),
            ParallaxOptions.Builder().sceneMap(reordered).build(),
        )

        // Pure-Kotlin ParchmentSection & ParchmentCarouselPreset
        val sec = ParchmentSection(key = 7L, label = "A", firstPosition = 0)
        assertEquals(ParchmentSection(7L, "A", 0), sec)
        assertEquals(5, ParchmentCarouselPreset.entries.size)

        // Pure-Kotlin ParchmentHingeBounds.preferredSnapAlignment
        assertEquals(SnapAlignment.CENTER, ParchmentHingeBounds.None.preferredSnapAlignment(1000, 1000))
        val bookHinge = ParchmentHingeBounds(480, 0, 520, 1000, isVerticalHinge = true, isSeparating = true)
        assertNotNull(bookHinge.preferredSnapAlignment(1000, 1000))

        // Localized strings.xml resolution + null fallback
        val resources = RuntimeEnvironment.getApplication().resources
        assertEquals(
            "Page 2 of 5",
            ParchmentA11y.formattedString(
                resources,
                NativeR.string.parchment_compose_page_indicator_description,
                2,
                5,
                "fallback",
            ),
        )
        assertEquals(
            "Expanded",
            ParchmentA11y.string(resources, NativeR.string.parchment_compose_accordion_expanded, "fallback"),
        )
        assertEquals(
            "3 selected",
            ParchmentA11y.quantityString(resources, NativeR.plurals.parchment_compose_selected_count, 3, "fallback"),
        )
        assertEquals("fallback", ParchmentA11y.string(null, NativeR.string.parchment_compose_zoom_in, "fallback"))
    }

    private fun listSnapshot(ids: List<Long>): ParchmentSnapshot =
        PatternItemProvider.collect {
            items(count = ids.size, key = { ids[it] }) { _ -> }
        }
}
