// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.focus.BeyondBoundsNavigator
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListMeasurePass
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SectionDecorationRange
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialSurfaceCache
import mobi.parchment.compose.lazy.internal.layout.StickyHeaderEntry
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.internal.layout.buildParentHeaderSlots
import mobi.parchment.compose.lazy.internal.layout.canReuseSpatialSurface
import mobi.parchment.compose.lazy.internal.layout.drawSectionDecorations
import mobi.parchment.compose.lazy.internal.layout.findActiveChildHeaderSlot
import mobi.parchment.compose.lazy.internal.layout.findActiveParentSlotIndex
import mobi.parchment.compose.lazy.internal.layout.findFirstDecorationRangeIndex
import mobi.parchment.compose.lazy.internal.layout.isSameSpatialGeometry
import mobi.parchment.compose.lazy.internal.layout.observeFiniteHeal
import mobi.parchment.compose.lazy.internal.layout.recordListState
import mobi.parchment.compose.lazy.internal.layout.tileConstraints
import mobi.parchment.compose.lazy.internal.layout.updatePinnedItemInfo
import mobi.parchment.engine.SpatialIndexEngine
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

public class NativeLayoutsAndSectionsHardeningTest {
    @Test
    public fun listItemProviderCollectHandlesFiveHundredStickyHeadersAndDecorations() {
        val sectionCount = 500
        val itemsPerSection = 10
        val itemsPerBlock = itemsPerSection + 3
        val tracker = StickyPinTracker()
        val decoration = ParchmentSectionDecoration(background = { _, _ -> })

        val provider =
            ListItemProvider.collect(tracker) {
                for (section in 0 until sectionCount) {
                    val baseKey = section.toLong() * 100L
                    sectionDecoration(decoration)
                    stickyHeader(key = baseKey + 1L) { _ -> }
                    nestedStickyHeader(key = baseKey + 2L) { _ -> }
                    items(count = itemsPerSection, key = { idx -> baseKey + 10L + idx.toLong() }) { _ -> }
                    sectionFooter(key = baseKey + 99L) {}
                }
            }

        assertEquals(sectionCount * itemsPerBlock, provider.itemCount)
        assertEquals(sectionCount * 2, provider.stickyEntries.size)
        assertEquals(sectionCount, provider.parentHeaderSlots.size)
        assertEquals(sectionCount, provider.footerIndices.size)
        assertEquals(sectionCount, provider.sectionDecorations.size)

        for (section in listOf(0, 1, 250, sectionCount - 1)) {
            val start = section * itemsPerBlock
            val parentSlot = provider.parentHeaderSlots[section]
            assertEquals(section * 2, parentSlot)
            assertEquals(start, provider.stickyEntries[parentSlot].position)
            assertEquals(0, provider.stickyEntries[parentSlot].level)
            assertEquals(start + 1, provider.stickyEntries[parentSlot + 1].position)
            assertEquals(1, provider.stickyEntries[parentSlot + 1].level)
            assertEquals(start + itemsPerBlock - 1, provider.footerIndices[section])
            assertEquals(start, provider.sectionDecorations[section].startIndex)
            assertEquals(start + itemsPerBlock - 1, provider.sectionDecorations[section].endIndex)
        }
    }

    @Test
    public fun binarySearchStickyHeadersMatchLinearOracle() {
        val parentCount = 200
        val childrenPerParent = 3
        val stride = 10
        val entries = ArrayList<StickyHeaderEntry>(parentCount * (1 + childrenPerParent))
        for (p in 0 until parentCount) {
            val basePos = p * stride
            entries.add(StickyHeaderEntry(basePos, level = 0))
            for (c in 1..childrenPerParent) {
                entries.add(StickyHeaderEntry(basePos + c * 2, level = 1))
            }
        }
        val surface =
            ListExtentSurface(
                itemCount = parentCount * stride,
                spacingPx = 0,
                provider = null,
                vertical = true,
                defaultExtentPx = 50,
            )
        val parentSlots = buildParentHeaderSlots(entries)
        assertEquals(parentCount, parentSlots.size)

        val probeOffsets = longArrayOf(-10L, 0L, 49L, 50L, 100L, 250L, 49_950L, 50_000L, 99_999L, 500_000L)
        for (offset in probeOffsets) {
            val actualParentIdx = findActiveParentSlotIndex(entries, parentSlots, offset, surface::startOf)
            val expectedParentSlot =
                entries.indices.lastOrNull { slot ->
                    entries[slot].level == 0 && surface.startOf(entries[slot].position) <= offset
                } ?: -1
            if (expectedParentSlot < 0) {
                assertEquals(-1, actualParentIdx)
            } else {
                val actualParentSlot = parentSlots[actualParentIdx]
                assertEquals(expectedParentSlot, actualParentSlot)
                val nextParentSlot =
                    if (actualParentIdx + 1 < parentSlots.size) parentSlots[actualParentIdx + 1] else entries.size
                val threshold = offset + 50L
                val actualChildSlot =
                    findActiveChildHeaderSlot(
                        entries = entries,
                        startSlot = actualParentSlot + 1,
                        endExclusiveSlot = nextParentSlot,
                        thresholdOffset = threshold,
                        startOf = surface::startOf,
                    )
                val expectedChildSlot =
                    ((actualParentSlot + 1) until nextParentSlot).lastOrNull { slot ->
                        entries[slot].level == 1 && surface.startOf(entries[slot].position) <= threshold
                    } ?: -1
                assertEquals(expectedChildSlot, actualChildSlot)
            }
        }
    }

    @Test
    public fun binarySearchSectionDecorationsDrawSortedPinnedAndWrappedItems() {
        val parentCount = 200
        val stride = 10
        val totalItems = parentCount * stride
        val ranges = ArrayList<SectionDecorationRange>(parentCount)
        val drawn = ArrayList<Triple<Int, IntOffset, IntSize>>()
        for (p in 0 until parentCount) {
            val basePos = p * stride
            val decoration =
                ParchmentSectionDecoration(
                    background = { origin, size -> drawn.add(Triple(p, origin, size)) },
                )
            ranges.add(SectionDecorationRange(basePos, basePos + stride - 1, decoration))
        }

        assertEquals(0, findFirstDecorationRangeIndex(ranges, 0))
        assertEquals(150, findFirstDecorationRangeIndex(ranges, 1505))
        assertEquals(parentCount, findFirstDecorationRangeIndex(ranges, totalItems + 5))

        val visibleWithPinned =
            listOf(
                ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(300, 50)),
                ParchmentItemInfo(1500, 1500L, IntOffset(0, 50), IntSize(300, 50)),
                ParchmentItemInfo(1501, 1501L, IntOffset(0, 100), IntSize(300, 50)),
                ParchmentItemInfo(1510, 1510L, IntOffset(0, 150), IntSize(300, 60)),
            )
        CanvasDrawScope().drawSectionDecorations(
            verticalLayoutInfo(visibleWithPinned, totalItems, 75_000L),
            ranges,
            backgroundPass = true,
        )
        assertEquals(3, drawn.size)
        assertEquals(Triple(0, IntOffset(0, 0), IntSize(300, 50)), drawn[0])
        assertEquals(Triple(150, IntOffset(0, 50), IntSize(300, 100)), drawn[1])
        assertEquals(Triple(151, IntOffset(0, 150), IntSize(300, 60)), drawn[2])

        drawn.clear()
        val wrappedVisible =
            listOf(
                ParchmentItemInfo(totalItems - 1, (totalItems - 1).toLong(), IntOffset(0, 0), IntSize(300, 40)),
                ParchmentItemInfo(0, 0L, IntOffset(0, 40), IntSize(300, 50)),
            )
        CanvasDrawScope().drawSectionDecorations(
            verticalLayoutInfo(wrappedVisible, totalItems, 0L),
            ranges,
            backgroundPass = true,
        )
        assertEquals(2, drawn.size)
        assertEquals(0, drawn[0].first)
        assertEquals(parentCount - 1, drawn[1].first)
    }

    private fun verticalLayoutInfo(
        visible: List<ParchmentItemInfo>,
        totalItems: Int,
        startOffset: Long,
    ): ParchmentLayoutInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo = visible,
            viewportStartOffset = startOffset,
            viewportEndOffset = startOffset + 600L,
            totalItemsCount = totalItems,
            viewportSize = IntSize(300, 600),
            axisConfig = ParchmentAxisConfig(Orientation.Vertical),
        )

    @Test
    public fun updatePinnedItemInfoMaintainsOrderAndPreservesFirstMeasuredAnchor() {
        val provider =
            ListItemProvider.collect(StickyPinTracker()) {
                items(count = 100, key = { idx -> 1000L + idx.toLong() }) { _ -> }
            }
        val surface = ListExtentSurface(100, spacingPx = 0, provider = null, vertical = true, defaultExtentPx = 100)
        val state = ParchmentState()
        state.scrollEngine.updateBounds(9400L)
        state.scrollEngine.setOffsetSilently(5020L)
        val config = ListLayoutConfig(Orientation.Vertical, 0, null, 0, PaddingValues(), ListLayoutFlags(false))
        val pass =
            ListMeasurePass(
                config = config,
                provider = provider,
                surface = surface,
                childConstraints = Constraints.fixedWidth(300),
                viewportSize = IntSize(300, 600),
                padding = ResolvedContentPadding(0, 0, 0, 0),
            )
        pass.firstMeasured = 50
        pass.lastMeasured = 55
        pass.infos.add(ParchmentItemInfo(50, 1050L, IntOffset(0, -20), IntSize(300, 100)))
        pass.infos.add(ParchmentItemInfo(51, 1051L, IntOffset(0, 80), IntSize(300, 100)))

        // Insert off-viewport pinned header 0 at index 0 and update existing item 50 offset.
        updatePinnedItemInfo(pass.infos, ParchmentItemInfo(0, 1000L, IntOffset(0, 0), IntSize(300, 60)))
        updatePinnedItemInfo(pass.infos, ParchmentItemInfo(50, 1050L, IntOffset(0, 60), IntSize(300, 100)))

        assertEquals(listOf(0, 50, 51), pass.infos.map { it.index })
        assertEquals(IntOffset(0, 0), pass.infos[0].offset)
        assertEquals(IntOffset(0, 60), pass.infos[1].offset)

        // recordListState must anchor to firstMeasured (50), not stuck at pinned header 0.
        recordListState(state, pass)
        assertEquals(50, state.firstVisibleItemIndex)
        assertEquals(50, state.anchor?.position)
        assertEquals(1050L, state.anchor?.itemId)
    }

    @Test
    public fun spatialSurfaceProvidesTileConstraintsInvalidatesOnMutationAndUpdatesBoundsForDistantJumps() {
        val ratios = ItemAspectRatios { pos -> if (pos % 3 == 0) 1.5f else 0.8f }
        val ratioLookup = SpatialIndexEngine.AspectRatioLookup { pos -> ratios.getItemAspectRatio(pos) }
        val itemCount = 5_000
        val masonry = SpatialIndexEngine.masonry(ratioLookup, 320, 2, 8, 8)
        val firstVisibleCount = masonry.queryVisible(0L, 800L, itemCount)
        assertTrue(firstVisibleCount > 0)

        val prefetched = masonry.tileConstraints(masonry.visiblePosition(firstVisibleCount - 1) + 1, itemCount)
        assertNotNull(prefetched)
        assertTrue(prefetched!!.hasFixedWidth && prefetched.hasFixedHeight)
        assertTrue(prefetched.maxWidth > 0 && prefetched.maxHeight > 0)
        assertNull(masonry.tileConstraints(-1, itemCount))
        assertNull(masonry.tileConstraints(itemCount, itemCount))

        masonry.ensurePosition(25, itemCount)
        assertTrue(masonry.itemCrossSize(25) > 0 && masonry.itemMainSize(25) > 0)

        // Mutation invalidation: same config + breadth but changed count or snapshot must NOT reuse surface.
        val config = SpatialGridConfig(true, ratios, fixedLanes = 2, 0, 8, 8)
        val initialProvider = PatternItemProvider.collect { items(count = 20, key = { it.toLong() }) { _ -> } }
        val grownProvider = PatternItemProvider.collect { items(count = 25, key = { it.toLong() }) { _ -> } }
        val reorderedProvider =
            PatternItemProvider.collect { items(count = 20, key = { (19 - it).toLong() }) { _ -> } }
        val cache =
            SpatialSurfaceCache(
                masonry,
                config,
                initialProvider.itemCount,
                initialProvider.snapshot,
                PrependAnchorCore.capture(initialProvider),
            )

        assertTrue(canReuseSpatialSurface(cache, config, initialProvider, breadth = 320))
        assertFalse(canReuseSpatialSurface(cache, config, grownProvider, breadth = 320))
        assertTrue(isSameSpatialGeometry(cache, config, breadth = 320))
        assertFalse(canReuseSpatialSurface(cache, config, reorderedProvider, breadth = 320))
        assertFalse(canReuseSpatialSurface(cache, config, initialProvider, breadth = 400))

        // Distant jump on 5,000-item Masonry and Justified grids must expand scrollEngine.maximum instead of clamping.
        verifyDistantJumpExpandsBounds(
            SpatialIndexEngine.masonry(ratioLookup, 320, 2, 8, 8),
            itemCount = itemCount,
            targetIndex = 2_000,
        )
        verifyDistantJumpExpandsBounds(
            SpatialIndexEngine.justified(ratioLookup, 360, 120, 8),
            itemCount = itemCount,
            targetIndex = 2_000,
        )
    }

    @Test
    public fun beyondBoundsMultiStepTraversesNonFocusableItemsAndCapsAtMaxSteps() {
        // Skips 3 non-focusable items (e.g. sticky headers/dividers) and stops on focusable step 4.
        val visited = ArrayList<Pair<Int, Boolean>>()
        val focused =
            FocusNav.runBeyondBoundsSteps(
                maxSteps = FocusNav.MAX_BEYOND_BOUNDS_STEPS,
                hasTarget = { step -> step <= 10 },
                evaluate = { step, hasMore ->
                    visited.add(step to hasMore)
                    if (step == 4) "item-4" else null
                },
            )
        assertEquals("item-4", focused)
        assertEquals(listOf(1 to true, 2 to true, 3 to true, 4 to true), visited)

        // Stops cleanly when hitting end of list before maxSteps, reporting hasMoreContent = false on last item.
        visited.clear()
        val endResult =
            FocusNav.runBeyondBoundsSteps(
                maxSteps = FocusNav.MAX_BEYOND_BOUNDS_STEPS,
                hasTarget = { step -> step <= 3 },
                evaluate = { step, hasMore ->
                    visited.add(step to hasMore)
                    null
                },
            )
        assertNull(endResult)
        assertEquals(listOf(1 to true, 2 to true, 3 to false), visited)

        // Caps strictly at MAX_BEYOND_BOUNDS_STEPS (8) when all items are non-focusable.
        visited.clear()
        val capped =
            FocusNav.runBeyondBoundsSteps(
                maxSteps = FocusNav.MAX_BEYOND_BOUNDS_STEPS,
                hasTarget = { step -> step <= 100 },
                evaluate = { step, hasMore ->
                    visited.add(step to hasMore)
                    null
                },
            )
        assertNull(capped)
        assertEquals(FocusNav.MAX_BEYOND_BOUNDS_STEPS, visited.size)
        assertTrue(visited.dropLast(1).all { it.second })
        assertFalse(visited.last().second)

        // Default 4-arg BeyondBoundsNavigator method remains compatible with 3-arg legacy implementations.
        val legacyNavigator =
            object : BeyondBoundsNavigator {
                override fun <T> searchBeyondBounds(
                    forward: Boolean,
                    focusedBounds: () -> Rect?,
                    block: () -> T?,
                ): T? = block()
            }
        var legacyHasMore: Boolean? = null
        val legacyOut =
            legacyNavigator.searchBeyondBounds(forward = true, focusedBounds = { null }, maxSteps = 8) { hasMore ->
                legacyHasMore = hasMore
                "legacy"
            }
        assertEquals("legacy", legacyOut)
        assertEquals(false, legacyHasMore)
    }

    @Test
    public fun safeMeasuredContentHandlesZeroOneAndMultipleMeasurables() {
        val empty = LayoutPlacementCore.measureItemSafely(stubScope(emptyList()), 0, Constraints.fixedWidth(200))
        assertNull(empty.primary)
        assertNull(empty.extras)
        assertEquals(0, empty.width)
        assertEquals(0, empty.height)

        val spec = ParchmentItemAnimationSpec(fadeInSpec = tween(100), placementSpec = null, fadeOutSpec = null)
        val single =
            LayoutPlacementCore.measureItemSafely(
                stubScope(listOf(FakeMeasurable(width = 120, height = 48, parentData = spec))),
                0,
                Constraints(0, 300, 0, 300),
            )
        assertNotNull(single.primary)
        assertNull(single.extras)
        assertEquals(120, single.width)
        assertEquals(48, single.height)
        assertEquals(spec, single.animationSpec)

        val multi =
            LayoutPlacementCore.measureItemSafely(
                stubScope(
                    listOf(
                        FakeMeasurable(width = 80, height = 40, parentData = null),
                        FakeMeasurable(width = 150, height = 30, parentData = spec),
                        FakeMeasurable(width = 100, height = 90, parentData = null),
                    ),
                ),
                0,
                Constraints(0, 300, 0, 300),
            )
        assertNotNull(multi.primary)
        assertEquals(2, multi.extras?.size)
        assertEquals(150, multi.width)
        assertEquals(90, multi.height)
        assertEquals(spec, multi.animationSpec)
    }

    private fun stubScope(measurables: List<Measurable>): LazyLayoutMeasureScope =
        Proxy.newProxyInstance(
            LazyLayoutMeasureScope::class.java.classLoader,
            arrayOf(LazyLayoutMeasureScope::class.java),
        ) { _, method, _ ->
            if (method.name == "compose") measurables else error("Unexpected call: ${method.name}")
        } as LazyLayoutMeasureScope

    @Test
    public fun finiteHealCompensatesUpwardScrollAndRepinsFollowTail() {
        val provider =
            ListItemProvider.collect(StickyPinTracker()) {
                items(count = 100, key = { it.toLong() }) { _ -> }
            }
        val surface = ListExtentSurface(100, spacingPx = 0, provider = null, vertical = true, defaultExtentPx = 96)
        val config =
            ListLayoutConfig(Orientation.Vertical, 0, null, followTailPx = 48, PaddingValues(), ListLayoutFlags(false))
        val viewport = IntSize(300, 600)
        val padding = ResolvedContentPadding(0, 0, 0, 0)

        // 1. Upward variable-height heal locks items below to their screen pixel.
        val state = ParchmentState()
        state.scrollEngine.updateBounds(surface.totalContentExtent() - viewport.height)
        state.scrollEngine.setOffsetSilently(5_000L)
        val pass = ListMeasurePass(config, provider, surface, Constraints.fixedWidth(300), viewport, padding)
        val startOf52 = surface.startOf(52) // 52 * 96 = 4992 < 5000
        val screenYOf53Before = surface.startOf(53) - state.scrollEngine.offset

        val healShift = observeFiniteHeal(state, pass, cursor = 52, start = startOf52, measuredMain = 200)
        assertEquals(104L, healShift)
        assertEquals(5_104L, state.scrollEngine.offset)
        assertEquals(104L, pass.silentOffsetShift)
        assertEquals(screenYOf53Before, surface.startOf(53) - state.scrollEngine.offset)

        // 2. Follow-tail re-pins to updated maximum when a tall appended tail row heals larger.
        val tailPass = ListMeasurePass(config, provider, surface, Constraints.fixedWidth(300), viewport, padding)
        tailPass.pinToTail = true
        val maxBeforeTail = state.scrollEngine.maximum
        state.scrollEngine.setOffsetSilently(maxBeforeTail)

        val tailShift = observeFiniteHeal(state, tailPass, cursor = 99, start = surface.startOf(99), measuredMain = 400)
        assertEquals(304L, tailShift)
        assertEquals(maxBeforeTail + 304L, state.scrollEngine.maximum)
        assertEquals(state.scrollEngine.maximum, state.scrollEngine.offset)
    }

    @Test
    public fun patternLayoutControllerSyncDoesNotWriteSurfaceStateDuringComposition() {
        val state = ParchmentState()
        val provider = PatternItemProvider.collect { items(count = 10, key = { it.toLong() }) { _ -> } }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = PatternLayoutController(state, mutableStateOf(provider), scope, graphicsContext = null)
            val patternA = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
            val patternB = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 2, 1)))
            val flags = PatternLayoutFlags(reverseLayout = false, clipToPadding = false, circular = false)

            controller.sync(PatternLayoutConfig(patternA, 0, 1f, PaddingValues(), flags), false, true)
            controller.sync(PatternLayoutConfig(patternB, 0, 1f, PaddingValues(), flags), false, true)
            assertNull(controller.scrollOffsetForItem(0, 0))
            controller.dispose()
        } finally {
            scope.cancel()
        }
    }

    private fun verifyDistantJumpExpandsBounds(
        engine: SpatialIndexEngine,
        itemCount: Int,
        targetIndex: Int,
    ) {
        val viewportHeight = 800
        val initialCount = engine.queryVisible(0L, viewportHeight.toLong(), itemCount)
        assertTrue(initialCount > 0)
        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        val initialMax = (engine.totalExtent() - viewportHeight).coerceAtLeast(0L)
        state.scrollEngine.updateBounds(initialMax)
        val resolver =
            object : ScrollTargetResolver {
                override val viewportExtent: Int = viewportHeight
                override val itemCount: Int = itemCount

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long {
                    val bounded = index.coerceIn(0, itemCount - 1)
                    val top = engine.topOf(bounded, itemCount)
                    val target = (top + edgeFromPadding.toLong()).coerceAtLeast(0L)
                    engine.ensureThrough(target + viewportHeight.toLong(), itemCount)
                    val rawMax = (engine.totalExtent() - viewportHeight.toLong()).coerceAtLeast(0L)
                    val bound =
                        if (engine.packedCount() < itemCount) {
                            maxOf(state.scrollEngine.maximum, rawMax, target + viewportHeight.toLong())
                        } else {
                            rawMax
                        }
                    state.scrollEngine.updateBounds(bound)
                    return target.coerceIn(0L, state.scrollEngine.maximum)
                }
            }
        state.attach(resolver, resolver)

        runBlocking {
            state.scrollToItem(targetIndex, 0)
        }
        val expectedTop = engine.topOf(targetIndex, itemCount)
        assertTrue(expectedTop > initialMax)
        assertEquals(expectedTop, state.scrollOffsetPixels)
        assertTrue(state.scrollEngine.maximum >= expectedTop)

        runBlocking {
            state.scrollToItem(itemCount - 1, 0)
        }
        val finalMax = (engine.totalExtent() - viewportHeight).coerceAtLeast(0L)
        assertEquals(finalMax, state.scrollEngine.maximum)
        assertEquals(finalMax, state.scrollOffsetPixels)
    }
}

private class FakeMeasurable(
    private val width: Int,
    private val height: Int,
    override val parentData: Any?,
) : Measurable {
    override fun measure(constraints: Constraints): Placeable = FakePlaceable(width, height, parentData)

    override fun minIntrinsicWidth(height: Int): Int = width

    override fun maxIntrinsicWidth(height: Int): Int = width

    override fun minIntrinsicHeight(width: Int): Int = height

    override fun maxIntrinsicHeight(width: Int): Int = height
}

private class FakePlaceable(
    width: Int,
    height: Int,
    override val parentData: Any?,
) : Placeable() {
    init {
        measurementConstraints = Constraints.fixed(width, height)
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) = Unit
}
