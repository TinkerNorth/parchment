// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.IndicatorMath
import mobi.parchment.compose.lazy.IndicatorProgress
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CarouselPageSource
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.IndexedExtentSource
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.core.SnapshotBoundaryMeta
import mobi.parchment.compose.lazy.internal.layout.SnapDeltaOptions
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.compose.lazy.resolveAutoPlayReachableCount
import mobi.parchment.compose.lazy.scrubberIndexForY
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

public class CoreBoundaryAndSnapMetricsBranchTest {
    private fun snapshotOf(vararg ids: Long): ParchmentSnapshot =
        object : ParchmentSnapshot {
            override val itemCount: Int = ids.size

            override fun idAt(position: Int): Long = ids[position]

            override fun positionForStableId(stableId: Long): Int = ids.indexOf(stableId)
        }

    @Test
    public fun prependBoundaryVerifierCoversAppendRotationConsistencyAndAnchorBranches() {
        val baseSnap = snapshotOf(10L, 20L, 30L, 40L, 50L)
        val baseMeta = SnapshotBoundaryMeta(baseSnap)
        val anchorMid = ParchmentAnchor(position = 2, itemId = 30L, edgeFromPadding = -12)
        val anchorFooter = ParchmentAnchor(position = 4, itemId = 50L, edgeFromPadding = 0)
        val anchorOut = ParchmentAnchor(position = 9, itemId = 99L, edgeFromPadding = 0)

        // isSnapshotUnchanged across sizes & anchor mismatches.
        assertTrue(PrependAnchorCore.isSnapshotUnchanged(baseSnap, baseMeta, null))
        assertTrue(PrependAnchorCore.isSnapshotUnchanged(baseSnap, baseMeta, anchorMid))
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(baseSnap, baseMeta, anchorOut))
        assertFalse(
            PrependAnchorCore.isSnapshotUnchanged(baseSnap, baseMeta, ParchmentAnchor(999L, 2, 0)),
        )
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(snapshotOf(10L, 20L, 99L, 40L, 50L), baseMeta, null))
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(snapshotOf(10L, 20L, 30L, 99L, 50L), baseMeta, null))
        assertTrue(PrependAnchorCore.isSnapshotUnchanged(snapshotOf(10L), SnapshotBoundaryMeta(snapshotOf(10L)), null))
        val twoSnap = snapshotOf(10L, 20L)
        assertTrue(PrependAnchorCore.isSnapshotUnchanged(twoSnap, SnapshotBoundaryMeta(twoSnap), null))

        // detectAppendFooterCount: pure tail, footer tail (2-item & 5-item), anchors, non-append.
        val pureAppend = snapshotOf(10L, 20L, 30L, 40L, 50L, 60L)
        assertEquals(0, PrependAnchorCore.detectAppendFooterCount(pureAppend, baseMeta, null))
        assertEquals(0, PrependAnchorCore.detectAppendFooterCount(pureAppend, baseMeta, anchorMid))
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(pureAppend, baseMeta, anchorOut))

        val footerAppend = snapshotOf(10L, 20L, 30L, 40L, 55L, 50L)
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(footerAppend, baseMeta, null))
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(footerAppend, baseMeta, anchorFooter))
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(footerAppend, baseMeta, anchorMid))
        assertEquals(
            -1,
            PrependAnchorCore.detectAppendFooterCount(footerAppend, baseMeta, ParchmentAnchor(999L, 2, 0)),
        )
        val badMidFooter = snapshotOf(10L, 20L, 99L, 40L, 55L, 50L)
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(badMidFooter, baseMeta, null))
        // 2-item footer append exercises midIndex >= oldCount - 1 shortcut.
        val twoMeta = SnapshotBoundaryMeta(snapshotOf(10L, 99L))
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(snapshotOf(10L, 20L, 99L), twoMeta, null))
        // 1-item cannot be footer append when lastId moved.
        val oneMeta = SnapshotBoundaryMeta(snapshotOf(10L))
        val badOneAnchor = ParchmentAnchor(99L, 0, 0)
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(snapshotOf(10L, 20L), oneMeta, badOneAnchor))
    }

    @Test
    public fun prependBoundaryVerifierCoversPrependAlignedAndMergedSeparator() {
        val baseSnap = snapshotOf(10L, 20L, 30L, 40L, 50L)
        val baseMeta = SnapshotBoundaryMeta(baseSnap)
        val anchorMid = ParchmentAnchor(position = 2, itemId = 30L, edgeFromPadding = -12)

        val prep0 = snapshotOf(1L, 2L, 10L, 20L, 30L, 40L, 50L)
        val packed0 = PrependAnchorCore.detectPrependPacked(prep0, baseMeta, anchorMid)
        assertTrue(packed0 >= 0L)
        assertEquals(0, PrependAnchorCore.unpackInsertIndex(packed0))
        assertFalse(PrependAnchorCore.replacesLeadingSeparator(packed0))
        assertEquals(2, PrependAnchorCore.unpackDelta(packed0))
        assertEquals(10L, PrependAnchorCore.unpackAnchorFirstId(packed0, baseMeta))

        val prepHeader = snapshotOf(10L, 1L, 2L, 20L, 30L, 40L, 50L)
        val packedHdr =
            PrependAnchorCore.detectPrependPacked(prepHeader, baseMeta, ParchmentAnchor(10L, 0, 0))
        assertTrue(packedHdr >= 0L)
        assertEquals(1, PrependAnchorCore.unpackInsertIndex(packedHdr))
        assertEquals(20L, PrependAnchorCore.unpackAnchorFirstId(packedHdr, baseMeta))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(prepHeader, baseMeta, ParchmentAnchor(999L, 0, 0)))

        val prepMerged = snapshotOf(5L, 6L, 7L, 20L, 30L, 40L, 50L)
        val packedMerged =
            PrependAnchorCore.detectPrependPacked(prepMerged, baseMeta, ParchmentAnchor(10L, 0, 0))
        assertTrue(packedMerged >= 0L && PrependAnchorCore.replacesLeadingSeparator(packedMerged))
        assertTrue(PrependAnchorCore.detectPrependPacked(prepMerged, baseMeta, anchorMid) >= 0L)
        val badMerged = snapshotOf(5L, 50L, 7L, 20L, 30L, 40L, 50L)
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(badMerged, baseMeta, null))

        verifyPrependAnchorResolution(prep0, prepHeader, anchorMid)
    }

    @Test
    public fun prependBoundaryVerifierCoversRotationGuardsAndEvictions() {
        val baseSnap = snapshotOf(10L, 20L, 30L, 40L, 50L)
        val baseMeta = SnapshotBoundaryMeta(baseSnap)
        val anchorMid = ParchmentAnchor(position = 2, itemId = 30L, edgeFromPadding = -12)

        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(snapshotOf(1L, 10L, 20L, 40L, 50L), baseMeta, null))
        val rotLast = snapshotOf(50L, 10L, 20L, 30L, 40L, 50L)
        val rotMid = snapshotOf(30L, 10L, 20L, 30L, 40L, 50L)
        val rotPen = snapshotOf(40L, 10L, 20L, 30L, 40L, 50L)
        val rotEnd = snapshotOf(1L, 50L, 10L, 20L, 30L, 40L, 50L)
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(rotLast, baseMeta, null))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(rotMid, baseMeta, null))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(rotPen, baseMeta, null))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(rotEnd, baseMeta, null))

        val evictTailSnap = snapshotOf(1L, 2L, 10L, 20L, 30L)
        assertTrue(PrependAnchorCore.detectPrependPacked(evictTailSnap, baseMeta, anchorMid) >= 0L)
        val evictedOk = ParchmentAnchor(50L, 4, 0)
        val evictedPresent = ParchmentAnchor(20L, 4, 0)
        assertTrue(PrependAnchorCore.detectPrependPacked(evictTailSnap, baseMeta, evictedOk) >= 0L)
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(evictTailSnap, baseMeta, evictedPresent))

        val badMid = snapshotOf(1L, 10L, 20L, 99L, 40L, 50L)
        val badTail = snapshotOf(1L, 10L, 20L, 30L, 40L, 99L)
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(badMid, baseMeta, null))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(badTail, baseMeta, null))
        val shortRetain = snapshotOf(1L, 2L, 10L)
        assertTrue(PrependAnchorCore.detectPrependPacked(shortRetain, baseMeta, null) >= 0L)
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(snapshotOf(1L, 2L, 10L, 99L), baseMeta, null))
    }

    private fun verifyPrependAnchorResolution(
        prep0: ParchmentSnapshot,
        prepHeader: ParchmentSnapshot,
        anchorMid: ParchmentAnchor,
    ) {
        val keep = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
        val pin = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START
        val none = ParchmentPrependAnchorPolicy.NONE
        val res = ExtentResolveResult(ExtentReuseMode.PREPENDED, 2, 10L, true, 0)
        val resNoFirst = ExtentResolveResult(ExtentReuseMode.PREPENDED, 2, 0L, false, 1)
        assertNull(PrependAnchorCore.resolvePrependAnchor(prep0, 0L, null, res, none))

        val pinAtStart = PrependAnchorCore.resolvePrependAnchor(prep0, 0L, ParchmentAnchor(10L, 0, 0), res, pin)
        assertTrue(checkNotNull(pinAtStart).pinToStart)

        val keepScrolled = PrependAnchorCore.resolvePrependAnchor(prep0, 120L, anchorMid, res, pin)
        assertEquals(4, keepScrolled?.anchorPosition)

        val hdrAnchor = ParchmentAnchor(10L, 0, -5)
        val beforeHdr = PrependAnchorCore.resolvePrependAnchor(prepHeader, 50L, hdrAnchor, resNoFirst, keep)
        assertEquals(0, beforeHdr?.anchorPosition)

        val fallback = PrependAnchorCore.resolvePrependAnchor(prep0, 50L, ParchmentAnchor(999L, 4, 0), res, keep)
        assertEquals(2, fallback?.anchorPosition)

        val missing = snapshotOf(1L, 2L)
        assertNull(PrependAnchorCore.resolvePrependAnchor(missing, 50L, ParchmentAnchor(999L, 0, 0), res, keep))
    }

    private fun carouselSource(
        count: Int,
        maxScroll: Long,
        circular: Boolean,
    ): ScrollTargetResolver =
        object : ScrollTargetResolver, CarouselPageSource {
            override val viewportExtent: Int = 200
            override val itemCount: Int = count
            override val carouselStep: Int = 100
            override val carouselItemCount: Int = count
            override val carouselMaxScroll: Long = maxScroll
            override val carouselIsCircular: Boolean = circular

            override fun indexForKey(key: Any): Int = -1

            override fun scrollOffsetForItem(
                index: Int,
                edgeFromPadding: Int,
            ): Long = if (circular) index * 100L else (index * 100L).coerceIn(0L, maxScroll)
        }

    @Test
    public fun indicatorMathScrubberAndAutoPlayPureHelpersCoverAllBranches() {
        assertEquals(0, IndicatorMath.normalizePageProgress(2f, 0, circular = false).pageCount)
        assertEquals(0f, IndicatorMath.normalizePageProgress(Float.NaN, 5, circular = false).exactPage, 0f)
        assertEquals(4f, IndicatorMath.normalizePageProgress(-1f, 5, circular = true).exactPage, 1e-5f)
        assertEquals(1.5f, IndicatorMath.normalizePageProgress(6.5f, 5, circular = true).exactPage, 1e-5f)
        assertEquals(4f, IndicatorMath.normalizePageProgress(9f, 5, circular = false).exactPage, 0f)

        val state = ParchmentState()
        val finiteCarousel = carouselSource(count = 5, maxScroll = 350L, circular = false)
        state.attach(finiteCarousel, finiteCarousel)
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(100, 100))),
                viewportStartOffset = 350L,
                viewportEndOffset = 550L,
                totalItemsCount = 5,
                viewportSize = IntSize(200, 100),
                orientation = Orientation.Horizontal,
            ),
            0,
            0,
            null,
        )
        assertTrue(IndicatorMath.resolveProgress(state, circular = false).exactPage >= 3f)
        assertEquals(5, resolveAutoPlayReachableCount(state, 5))

        state.detach(finiteCarousel)
        val zeroMaxCarousel = carouselSource(count = 5, maxScroll = 0L, circular = false)
        state.attach(zeroMaxCarousel, zeroMaxCarousel)
        assertEquals(0f, IndicatorMath.resolveProgress(state, circular = false).exactPage, 0f)
        assertEquals(1, resolveAutoPlayReachableCount(state, 5))
        assertEquals(1, resolveAutoPlayReachableCount(state, 1))

        state.detach(zeroMaxCarousel)
        val circCarousel = carouselSource(count = 4, maxScroll = Long.MAX_VALUE, circular = true)
        state.attach(circCarousel, circCarousel)
        assertTrue(IndicatorMath.resolveProgress(state, circular = true).exactPage in 0f..4f)
        assertEquals(4, resolveAutoPlayReachableCount(state, 4))
    }

    @Test
    public fun indicatorMathWindowsSegmentedFillAndScrubberCoverPureBranches() {
        // resolveProgressFromLayoutInfo: empty, single item, multi item, vertical & horizontal RTL.
        assertEquals(0f, IndicatorMath.resolveProgressFromLayoutInfo(ParchmentLayoutInfo.Empty, false).exactPage, 0f)
        val singleVis =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(1, 1L, IntOffset(0, -25), IntSize(100, 100))),
                viewportStartOffset = 125L,
                viewportEndOffset = 325L,
                totalItemsCount = 5,
                viewportSize = IntSize(100, 200),
                orientation = Orientation.Vertical,
            )
        assertEquals(1.25f, IndicatorMath.resolveProgressFromLayoutInfo(singleVis, false).exactPage, 1e-4f)
        val twoVis =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(1, 1L, IntOffset(120, 0), IntSize(100, 100)),
                        ParchmentItemInfo(2, 2L, IntOffset(10, 0), IntSize(100, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 200L,
                totalItemsCount = 5,
                viewportSize = IntSize(200, 100),
                orientation = Orientation.Horizontal,
            )
        assertTrue(IndicatorMath.resolveProgressFromLayoutInfo(twoVis, false, LayoutDirection.Rtl).exactPage >= 0f)

        // computeScrollingDotScale & computeScrollingDotWindow & segmented helpers.
        assertEquals(1f, IndicatorMath.computeScrollingDotScale(1f, 2f, hasMoreOnSide = false), 0f)
        assertEquals(0f, IndicatorMath.computeScrollingDotScale(5f, 2f, hasMoreOnSide = false), 0f)
        assertEquals(1f, IndicatorMath.computeScrollingDotScale(0.5f, 2f, hasMoreOnSide = true), 0f)
        assertTrue(IndicatorMath.computeScrollingDotScale(1.8f, 2f, hasMoreOnSide = true) in 0.4f..1f)
        assertTrue(IndicatorMath.computeScrollingDotScale(2.5f, 2f, hasMoreOnSide = true) in 0f..0.7f)
        assertEquals(0f, IndicatorMath.computeScrollingDotScale(3.5f, 2f, hasMoreOnSide = true), 0f)

        val wAll = IndicatorMath.computeScrollingDotWindow(IndicatorProgress(3, 1f), false, 5)
        assertFalse(wAll.hasMoreLeading || wAll.hasMoreTrailing)
        val wStart = IndicatorMath.computeScrollingDotWindow(IndicatorProgress(10, 0f), false, 5)
        assertFalse(wStart.hasMoreLeading)
        assertTrue(wStart.hasMoreTrailing)
        val wMid = IndicatorMath.computeScrollingDotWindow(IndicatorProgress(10, 5f), false, 5)
        assertTrue(wMid.hasMoreLeading && wMid.hasMoreTrailing)
        val wEnd = IndicatorMath.computeScrollingDotWindow(IndicatorProgress(10, 9f), false, 5)
        assertTrue(wEnd.hasMoreLeading && !wEnd.hasMoreTrailing)
        val wCirc = IndicatorMath.computeScrollingDotWindow(IndicatorProgress(6, 2.5f), true, 5)
        assertTrue(wCirc.hasMoreLeading && wCirc.hasMoreTrailing)

        assertEquals(1f, IndicatorMath.computeSegmentedBarFill(0, 1, 0.5f), 0f)
        assertEquals(0f, IndicatorMath.computeSegmentedBarFill(2, 1, 0.5f), 0f)
        assertEquals(0f, IndicatorMath.computeSegmentedBarFill(1, 1, Float.NaN), 0f)
        assertEquals(0.4f, IndicatorMath.computeSegmentedBarFill(1, 1, 0.4f), 1e-5f)
        assertEquals(0, IndicatorMath.resolveActiveSegmentIndex(IndicatorProgress(1, 0f), false))
        assertEquals(0, IndicatorMath.resolveActiveSegmentIndex(IndicatorProgress(5, 4.8f), circular = true))
        assertEquals(4, IndicatorMath.resolveActiveSegmentIndex(IndicatorProgress(5, 4.8f), circular = false))

        // scrubberIndexForY pure branches.
        assertEquals(0, scrubberIndexForY(50f, 100, sectionCount = 1))
        assertEquals(0, scrubberIndexForY(50f, 0, sectionCount = 5))
        assertEquals(0, scrubberIndexForY(Float.NaN, 100, sectionCount = 5))
        assertEquals(0, scrubberIndexForY(50f, 100, sectionCount = 5, thumbRadiusPx = Float.NaN))
        assertEquals(0, scrubberIndexForY(50f, 100, sectionCount = 5, thumbRadiusPx = 60f)) // span <= 0
        assertEquals(4, scrubberIndexForY(100f, 100, sectionCount = 5, thumbRadiusPx = 0f, reverseLayout = false))
        assertEquals(0, scrubberIndexForY(100f, 100, sectionCount = 5, thumbRadiusPx = 0f, reverseLayout = true))
    }

    @Test
    public fun offscreenSnapResolverCoversFiniteCircularMultiCycleAndNullBranches() {
        val visibleInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(2, 2L, IntOffset(0, 0), IntSize(200, 100)),
                        ParchmentItemInfo(3, 3L, IntOffset(0, 100), IntSize(200, 100)),
                    ),
                viewportStartOffset = 200L,
                viewportEndOffset = 400L,
                totalItemsCount = 10,
                viewportSize = IntSize(200, 200),
                orientation = Orientation.Vertical,
            )

        // 1. Finite IndexedExtentSource offscreen forward & backward + null mid-search fallback.
        var returnNullForIndex = -1
        val finiteResolver =
            object : ScrollTargetResolver, IndexedExtentSource {
                override val viewportExtent: Int = 200
                override val itemCount: Int = 10
                override val itemSpacingPx: Int = 0

                override fun estimatedItemExtent(index: Int): Int = 100

                override fun indexForKey(key: Any): Int = -1

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long? = if (index == returnNullForIndex) null else index * 100L + edgeFromPadding
            }
        val finiteOpts = SnapDeltaOptions(LayoutDirection.Ltr, false, finiteResolver, 200L)
        val dFwd = computeSnapDelta(visibleInfo, SnapAlignment.START, 500.0, 0, finiteOpts)
        assertTrue(dFwd > 300.0)
        val dBwd = computeSnapDelta(visibleInfo, SnapAlignment.START, -180.0, 3, finiteOpts)
        assertTrue(dBwd < 0.0)
        returnNullForIndex = 5
        assertTrue(computeSnapDelta(visibleInfo, SnapAlignment.START, 600.0, 0, finiteOpts).isFinite())
    }

    @Test
    public fun offscreenSnapResolverCoversCircularMultiCycleAndZeroPeriod() {
        val visibleInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(2, 2L, IntOffset(0, 0), IntSize(200, 100)),
                        ParchmentItemInfo(3, 3L, IntOffset(0, 100), IntSize(200, 100)),
                    ),
                viewportStartOffset = 200L,
                viewportEndOffset = 400L,
                totalItemsCount = 10,
                viewportSize = IntSize(200, 200),
                orientation = Orientation.Vertical,
            )
        var circPeriod = 1000L
        val circResolver =
            object : ScrollTargetResolver {
                override val viewportExtent: Int = 200
                override val itemCount: Int = 10
                override val isCircular: Boolean = true
                override val circularPeriod: Long
                    get() = circPeriod

                override fun indexForKey(key: Any): Int = -1

                override fun scrollOffsetForItem(
                    index: Int,
                    edgeFromPadding: Int,
                ): Long = Math.floorMod(index * 100L + edgeFromPadding, 1000L)
            }
        val circOpts = SnapDeltaOptions(LayoutDirection.Ltr, true, circResolver, 200L)
        assertTrue(computeSnapDelta(visibleInfo, SnapAlignment.START, 1450.0, 0, circOpts) > 1000.0)
        assertTrue(computeSnapDelta(visibleInfo, SnapAlignment.START, -1350.0, 0, circOpts) < -1000.0)
        assertTrue(computeSnapDelta(visibleInfo, SnapAlignment.START, 400.0, 2, circOpts) <= 250.0)
        circPeriod = 0L
        assertTrue(computeSnapDelta(visibleInfo, SnapAlignment.START, 300.0, 0, circOpts).isFinite())
    }
}
