// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.collection.mutableIntListOf
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.MeasuredRanges
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.ScrollVelocityTracker
import mobi.parchment.compose.lazy.internal.core.SnapshotBoundaryMeta
import mobi.parchment.compose.lazy.internal.core.ViewportItemMetrics
import mobi.parchment.compose.lazy.internal.core.animateToTarget
import mobi.parchment.compose.lazy.internal.core.setJumpOffset
import mobi.parchment.compose.lazy.items
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

public class InternalCorePrependAndExtentBranchTest {
    private class ArraySnapshot(
        private val ids: LongArray,
    ) : ParchmentSnapshot {
        override val itemCount: Int
            get() = ids.size

        override fun idAt(position: Int): Long = ids[position]

        override fun positionForStableId(stableId: Long): Int = ids.indexOf(stableId)
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected IllegalArgumentException but got $error", error is IllegalArgumentException)
    }

    @Test
    public fun prependAnchorCoreAndVerifierCoverUnchangedAppendPrependAndGuards() {
        val empty = ArraySnapshot(LongArray(0))
        assertEquals(PrependAnchorCore.EMPTY_BOUNDARY, PrependAnchorCore.capture(empty))
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(empty, PrependAnchorCore.EMPTY_BOUNDARY, null))
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(empty, PrependAnchorCore.EMPTY_BOUNDARY, null))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(empty, PrependAnchorCore.EMPTY_BOUNDARY, null))

        // Dispatch callback: null no-op & pure JVM direct fallback (Looper.getMainLooper() unavailable).
        var dispatched: ParchmentPrependEvent? = null
        val sampleEvent = ParchmentPrependEvent(2, 0, 10L)
        PrependAnchorCore.dispatchPrependEvent(null, sampleEvent)
        PrependAnchorCore.dispatchPrependEvent({ dispatched = it }, sampleEvent)
        assertEquals(sampleEvent, dispatched)

        // Single-item and 2-item snapshots exercise MIN_COUNT_FOR_SECOND / THIRD boundaries.
        val one = ArraySnapshot(longArrayOf(10L))
        val oneMeta = PrependAnchorCore.capture(one)
        assertTrue(PrependAnchorCore.isSnapshotUnchanged(one, oneMeta, ParchmentAnchor(10L, 0, 0)))
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(one, oneMeta, ParchmentAnchor(99L, 0, 0)))
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(one, oneMeta, ParchmentAnchor(10L, 1, 0)))

        val two = ArraySnapshot(longArrayOf(10L, 20L))
        val twoMeta = PrependAnchorCore.capture(two)
        assertTrue(PrependAnchorCore.isSnapshotUnchanged(two, twoMeta, null))
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(ArraySnapshot(longArrayOf(10L, 21L)), twoMeta, null))

        val base = ArraySnapshot(longArrayOf(10L, 20L, 30L, 40L, 50L))
        val meta = PrependAnchorCore.capture(base)
        assertTrue(PrependAnchorCore.isSnapshotUnchanged(base, meta, ParchmentAnchor(30L, 2, 0)))
        val badMid = ArraySnapshot(longArrayOf(10L, 20L, 31L, 40L, 50L))
        val badPen = ArraySnapshot(longArrayOf(10L, 20L, 30L, 41L, 50L))
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(badMid, meta, null))
        assertFalse(PrependAnchorCore.isSnapshotUnchanged(badPen, meta, null))

        // Pure tail append vs footer tail append vs rejected append.
        val pureAppend = ArraySnapshot(longArrayOf(10L, 20L, 30L, 40L, 50L, 60L))
        assertEquals(0, PrependAnchorCore.detectAppendFooterCount(pureAppend, meta, ParchmentAnchor(20L, 1, 0)))
        val footerAppend = ArraySnapshot(longArrayOf(10L, 20L, 30L, 40L, 55L, 50L))
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(footerAppend, meta, ParchmentAnchor(50L, 4, 0)))
        assertEquals(1, PrependAnchorCore.detectAppendFooterCount(footerAppend, meta, ParchmentAnchor(20L, 1, 0)))
        val badFooterMid = ArraySnapshot(longArrayOf(10L, 20L, 31L, 40L, 55L, 50L))
        val badLead = ArraySnapshot(longArrayOf(10L, 99L, 30L, 40L, 50L, 60L))
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(badFooterMid, meta, null))
        assertEquals(-1, PrependAnchorCore.detectAppendFooterCount(badLead, meta, null))
        assertEquals(
            -1,
            PrependAnchorCore.detectAppendFooterCount(
                ArraySnapshot(longArrayOf(10L, 20L, 30L, 40L, 50L, 60L)),
                meta,
                ParchmentAnchor(99L, 1, 0),
            ),
        )

        // Prepend at index 0, prepend after header (index 1), merged leading separator, and eviction.
        verifyPrependAndGuards(meta)
        verifyResolvePrependPolicies(meta)
    }

    private fun verifyPrependAndGuards(meta: SnapshotBoundaryMeta) {
        val prepend0 = ArraySnapshot(longArrayOf(1L, 2L, 10L, 20L, 30L, 40L, 50L))
        val packed0 = PrependAnchorCore.detectPrependPacked(prepend0, meta, ParchmentAnchor(30L, 2, 0))
        assertTrue(packed0 >= 0L)
        assertEquals(0, PrependAnchorCore.unpackInsertIndex(packed0))
        assertEquals(2, PrependAnchorCore.unpackDelta(packed0))
        assertFalse(PrependAnchorCore.replacesLeadingSeparator(packed0))
        assertEquals(10L, PrependAnchorCore.unpackAnchorFirstId(packed0, meta))

        val prependAfterHeader = ArraySnapshot(longArrayOf(10L, 1L, 2L, 20L, 30L, 40L, 50L))
        val packed1 = PrependAnchorCore.detectPrependPacked(prependAfterHeader, meta, ParchmentAnchor(10L, 0, 0))
        assertTrue(packed1 >= 0L)
        assertEquals(1, PrependAnchorCore.unpackInsertIndex(packed1))
        assertEquals(2, PrependAnchorCore.unpackDelta(packed1))
        assertEquals(20L, PrependAnchorCore.unpackAnchorFirstId(packed1, meta))
        assertTrue(PrependAnchorCore.detectPrependPacked(prependAfterHeader, meta, ParchmentAnchor(30L, 2, 0)) >= 0L)

        // Merged leading separator: old index 0 (10L) replaced by 1L, plus 2L inserted before 20L -> delta = 1.
        val mergedSep = ArraySnapshot(longArrayOf(1L, 2L, 20L, 30L, 40L, 50L))
        val packedMerged = PrependAnchorCore.detectPrependPacked(mergedSep, meta, ParchmentAnchor(10L, 0, 0))
        assertTrue(packedMerged >= 0L)
        assertTrue(PrependAnchorCore.replacesLeadingSeparator(packedMerged))
        assertTrue(PrependAnchorCore.detectPrependPacked(mergedSep, meta, ParchmentAnchor(30L, 2, 0)) >= 0L)
        // Merged separator rejected when anchor at 2 moved inconsistently or index 1 equals prev.lastId.
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(mergedSep, meta, ParchmentAnchor(99L, 2, 0)))
        val mergedWithTailDup = ArraySnapshot(longArrayOf(1L, 50L, 20L, 30L, 40L, 50L))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(mergedWithTailDup, meta, null))

        // Rotation guard & tail eviction & moved key & anchor eviction checks.
        val rotated = ArraySnapshot(longArrayOf(50L, 10L, 20L, 30L, 40L))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(rotated, meta, null))
        val movedMid = ArraySnapshot(longArrayOf(30L, 10L, 20L, 40L, 50L))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(movedMid, meta, null))
        val evictedTailRetained = ArraySnapshot(longArrayOf(1L, 2L, 10L, 40L, 50L))
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(evictedTailRetained, meta, null))
        // Valid prepend with tail eviction (new count smaller than old + delta, tail items evicted cleanly).
        val prependWithEviction = ArraySnapshot(longArrayOf(1L, 2L, 10L, 20L, 30L))
        assertTrue(PrependAnchorCore.detectPrependPacked(prependWithEviction, meta, ParchmentAnchor(50L, 4, 0)) >= 0L)
        assertEquals(-1L, PrependAnchorCore.detectPrependPacked(prependWithEviction, meta, ParchmentAnchor(20L, 4, 0)))

        // afterRebuild & resolvePrependAnchor across policies and lost anchors.
    }

    private fun verifyResolvePrependPolicies(meta: SnapshotBoundaryMeta) {
        val keep = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
        val pin = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START
        val prepend0 = ArraySnapshot(longArrayOf(1L, 2L, 10L, 20L, 30L, 40L, 50L))
        val prependAfterHeader = ArraySnapshot(longArrayOf(10L, 1L, 2L, 20L, 30L, 40L, 50L))
        val rebuilt = meta.afterRebuild(ArraySnapshot(longArrayOf(99L, 98L)), null)
        assertEquals(ExtentReuseMode.REBUILT, rebuilt.mode)
        assertFalse(rebuilt.isReusable)
        assertNull(PrependAnchorCore.resolvePrependAnchor(prepend0, 0L, null, rebuilt, keep))

        val none = ParchmentPrependAnchorPolicy.NONE
        val prepended = meta.afterRebuild(prepend0, null)
        assertEquals(ExtentReuseMode.PREPENDED, prepended.mode)
        assertNull(PrependAnchorCore.resolvePrependAnchor(prepend0, 0L, null, prepended, none))

        val pinnedTop = PrependAnchorCore.resolvePrependAnchor(prepend0, 0L, ParchmentAnchor(10L, 0, 0), prepended, pin)
        assertTrue(checkNotNull(pinnedTop).pinToStart)

        val negEdge = PrependAnchorCore.resolvePrependAnchor(prepend0, 0L, ParchmentAnchor(10L, 0, -5), prepended, pin)
        assertFalse(checkNotNull(negEdge).pinToStart)
        assertEquals(2, negEdge.anchorPosition)

        val missAnchor = ParchmentAnchor(999L, 2, -10)
        val fallback = PrependAnchorCore.resolvePrependAnchor(prepend0, 100L, missAnchor, prepended, keep)
        assertEquals(2, checkNotNull(fallback).anchorPosition)
        assertEquals(10L, checkNotNull(fallback.event).anchorKey)

        val afterHdr = meta.afterRebuild(prependAfterHeader, null)
        val hdrAnchor = ParchmentAnchor(10L, 0, -4)
        val hdrKept = PrependAnchorCore.resolvePrependAnchor(prependAfterHeader, 50L, hdrAnchor, afterHdr, keep)
        assertEquals(0, checkNotNull(hdrKept).anchorPosition)

        val missingRes = ExtentResolveResult(ExtentReuseMode.PREPENDED, 2, 10L, true, 0)
        val missingSnap = ArraySnapshot(longArrayOf(777L, 888L))
        val badAnchor = ParchmentAnchor(999L, 2, 0)
        assertNull(PrependAnchorCore.resolvePrependAnchor(missingSnap, 50L, badAnchor, missingRes, keep))
        assertEquals(0, SnapshotBoundaryMeta(null).count)
    }

    @Test
    public fun listExtentSurfacePositionEstimatesAndMeasuredRangesCoverAllBranches() {
        // Invalid constructor arguments.
        assertThrowsIllegalArgument { ListExtentSurface(-1, 0, null, true) }
        assertThrowsIllegalArgument { ListExtentSurface(5, -1, null, true) }
        assertThrowsIllegalArgument { ListExtentSurface(5, 0, null, true, defaultExtentPx = 0) }

        // Uniform surface: splice guards, insertBeforeTail, replaceLeading, truncateTail, observeMeasured.
        val uniform =
            ListExtentSurface(
                itemCount = 4,
                spacingPx = 8,
                provider = null,
                vertical = true,
                defaultExtentPx = 50,
                snapshot = ArraySnapshot(longArrayOf(1L, 2L, 3L, 4L)),
            )
        assertFalse(uniform.usesPrefix)
        assertFalse(uniform.canInsertItemsBeforeTail(-1, 1))
        assertFalse(uniform.canInsertItemsBeforeTail(5, 1))
        assertFalse(uniform.canInsertItemsBeforeTail(0, -1))
        assertFalse(uniform.canInsertItemsBeforeTail(0, Int.MAX_VALUE))
        assertThrowsIllegalArgument { uniform.insertItemsBeforeTail(5, 1) }
        uniform.insertItemsBeforeTail(tailCount = 1, delta = 2)
        assertEquals(6, uniform.itemCount)

        assertFalse(uniform.canSpliceInsertAt(-1, 1))
        assertFalse(uniform.canSpliceInsertAt(7, 1))
        assertFalse(uniform.canSpliceInsertAt(0, -1))
        assertFalse(uniform.canSpliceInsertAt(0, 1, trimmedTailCount = -1))
        assertFalse(uniform.canSpliceInsertAt(0, 1, trimmedTailCount = 100))
        assertThrowsIllegalArgument { uniform.spliceInsertAt(-1, 1) }
        assertThrowsIllegalArgument { uniform.spliceInsertAt(1, 0, replaceLeading = true) }
        uniform.spliceInsertAt(0, 0, 0, false) // no-op
        uniform.spliceInsertAt(0, 1, trimmedTailCount = 1, replaceLeading = true)
        assertEquals(6, uniform.itemCount)
        assertThrowsIllegalArgument { uniform.truncateTail(-1) }
        assertThrowsIllegalArgument { uniform.truncateTail(10) }
        uniform.truncateTail(4)
        assertEquals(4, uniform.itemCount)

        // observeMeasured on uniform: out of bounds, non-positive, change from default, repeat same, revert to default.
        assertFalse(uniform.observeMeasured(-1, 80))
        assertFalse(uniform.observeMeasured(4, 80))
        assertFalse(uniform.observeMeasured(0, 0))
        assertTrue(uniform.observeMeasured(0, 80))
        assertFalse(uniform.observeMeasured(0, 80))
        assertTrue(uniform.observeMeasured(0, 50)) // revert back to defaultExtentPx
        assertEquals(50, uniform.extentOf(-1))
        assertEquals(50, uniform.extentOf(99))
        assertEquals(0, uniform.firstIndexAt(-10L))
        assertEquals(3, uniform.firstIndexAt(Long.MAX_VALUE))

        val emptyUniform = ListExtentSurface(0, 0, null, true)
        assertEquals(0L, emptyUniform.totalContentExtent())
        assertEquals(0, emptyUniform.firstIndexAt(100L))
        assertThrowsIllegalArgument { emptyUniform.spliceInsertAt(0, 0, replaceLeading = true) }
    }

    private fun hybridExtent(position: Int): Int =
        when {
            position == 2 -> 0
            position % 2 == 0 -> 40
            else -> 50
        }

    @Test
    public fun listExtentSurfaceCoversPrefixFallbackAndMeasuredRanges() {
        // Indexed surface transitioning from valid to invalid prefix mid-lookup forces fallback.
        var corruptPrefixAt = -1
        val hybridProvider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = hybridExtent(position)

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = if (corruptPrefixAt in 0..count) -1L else count.toLong() * 45L
            }
        val indexed =
            ListExtentSurface(
                6,
                4,
                hybridProvider,
                true,
                defaultExtentPx = 50,
                snapshot = ArraySnapshot(longArrayOf(1L, 2L, 3L, 4L, 5L, 6L)),
            )
        assertTrue(indexed.usesPrefix)
        assertTrue(indexed.observeMeasured(1, 70))
        assertTrue(indexed.observeMeasured(2, 75))
        assertTrue(indexed.observeMeasured(0, 60))
        assertFalse(indexed.observeMeasured(0, 60))
        // Splice inside measured range & replaceLeading on indexed surface.
        indexed.spliceInsertAt(0, 1, trimmedTailCount = 0, replaceLeading = true)
        indexed.spliceInsertAt(2, 2, trimmedTailCount = 1, replaceLeading = false)
        assertTrue(indexed.firstIndexAt(200L) in 0 until indexed.itemCount)

        // Now corrupt prefix -> unmeasured extentOf(6) falls back cleanly to ExtentSumEngine!
        corruptPrefixAt = 2
        assertTrue(indexed.extentOf(6) > 0)
        assertFalse(indexed.usesPrefix)
        indexed.spliceInsertAt(indexed.itemCount, 3, trimmedTailCount = 0)
        indexed.truncateTail(3)

        // Bad initial prefix (getItemExtentPrefix(0) != 0) immediately indexes estimates.
        val badInitProvider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 30

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = 5L
            }
        val fallbackSurface = ListExtentSurface(3, 0, badInitProvider, true)
        assertFalse(fallbackSurface.usesPrefix)
        assertEquals(30, fallbackSurface.extentOf(1))

        // MeasuredRanges direct edge cases: single-element range replaceLeading, split via remove, tail trim.
        val ranges = MeasuredRanges()
        assertTrue(ranges.record(0, 100, 50))
        assertFalse(ranges.record(0, 100, 50))
        assertTrue(ranges.record(2, 100, 50))
        assertTrue(ranges.record(3, 100, 50))
        assertTrue(ranges.record(4, 100, 50))
        ranges.remove(mutableIntListOf(3)) // splits [2, 5) into [2, 3) and [4, 5)
        assertEquals(0, ranges.sizeAt(3))
        assertEquals(100, ranges.sizeAt(2))
        assertEquals(100, ranges.sizeAt(4))
        ranges.splice(insertIndex = 0, delta = 0, newCount = 3, replaceLeading = true)
        assertEquals(0, ranges.sizeAt(0))
        assertEquals(100, ranges.sizeAt(2))
    }

    @Test
    public fun scrollAnimationVelocityTrackerAndViewportMetricsCoverEdgePaths() {
        // animateToTarget: long jump forward/backward, rebases, and convergence passes.
        val clock = BroadcastFrameClock()
        runBlocking(clock) {
            val state = ParchmentState()
            var jumpShift = 0L
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() {
                        if (jumpShift != 0L) {
                            val shift = jumpShift
                            jumpShift = 0L
                            state.scrollEngine.rebaseScroll(shift, state.scrollEngine.maximum + shift)
                        }
                    }
                },
            )
            state.scrollEngine.updateBounds(10_000L)

            // Forward long jump (> glideSpan=1600) with jumpRebase != 0 and null resolveTarget.
            jumpShift = 40L
            val correction = AtomicReference<Long?>(null)
            val job1 =
                async(start = CoroutineStart.UNDISPATCHED) {
                    state.scroll { correction.set(animateToTarget(state, 4_000L, 800, resolveTarget = null)) }
                }
            for (step in 1..120) {
                yield()
                if (step == 2) state.scrollEngine.rebaseScroll(10L, 10_050L) // asyncRebase mid-glide
                clock.sendFrame(step * 16_000_000L)
                if (job1.isCompleted) break
            }
            job1.await()
            val firstCorrection = correction.get()
            assertTrue(firstCorrection == null || firstCorrection > 0L)

            // Backward long jump (> glideSpan) with dynamic resolveTarget exhausting convergence passes.
            val calls = AtomicInteger(0)
            val job2 =
                async(start = CoroutineStart.UNDISPATCHED) {
                    state.scroll {
                        correction.set(
                            animateToTarget(state, 500L, 400) { 500L + calls.incrementAndGet() * 25L },
                        )
                    }
                }
            for (step in 121..450) {
                yield()
                clock.sendFrame(step * 16_000_000L)
                if (job2.isCompleted) break
            }
            job2.await()
            assertTrue(calls.get() > 0)
            assertNotNull(correction.get())
        }
    }

    @Test
    public fun engineJumpVelocityTrackerAndViewportMetricsCoverEdgePaths() {
        // SpatialScrollEngine.setJumpOffset clipped & unclipped, rebaseScroll.
        val engine = ParchmentState().scrollEngine
        engine.updateBounds(500L)
        engine.postJumpPixels = 900L
        engine.setJumpOffset(100L)
        assertEquals(500L, engine.offset)
        engine.rebaseScroll(-200L, 400L)
        assertEquals(300L, engine.offset)

        // ScrollVelocityTracker stale decay and scrollInProgress transitions.
        var fakeTime = 1_000_000_000L
        val tracker = ScrollVelocityTracker().apply { clockNanos = { fakeTime } }
        tracker.record(50f, fakeTime)
        fakeTime += 20_000_000L
        tracker.record(50f, fakeTime)
        assertTrue(tracker.current(scrollInProgress = true, nowNanos = fakeTime) > 0f)
        // Stale > 120ms decays velocity to 0f.
        fakeTime += 200_000_000L
        assertEquals(0f, tracker.current(scrollInProgress = true, nowNanos = fakeTime), 0f)
        // Transition from scrollInProgress=true -> false clears tracker.
        assertEquals(0f, tracker.current(scrollInProgress = false, nowNanos = fakeTime), 0f)

        // ViewportItemMetrics & CircularVirtualSpace edge cases.
        assertEquals(0, ViewportItemMetrics.findCenterMostItemIndex(ParchmentLayoutInfo.Empty, fallbackIndex = 0))
        assertNull(ViewportItemMetrics.findMostVisibleItem(emptyList(), true, 300))
        val items =
            listOf(
                ParchmentItemInfo(0, 1L, IntOffset(-50, -50), IntSize(100, 100)),
                ParchmentItemInfo(1, 2L, IntOffset(100, 100), IntSize(100, 100)),
            )
        val vertInfo = ParchmentLayoutInfo(items, 0L, 300L, 2, IntSize(300, 300), Orientation.Vertical)
        val horizInfo = ParchmentLayoutInfo(items, 0L, 300L, 2, IntSize(300, 300), Orientation.Horizontal)
        assertEquals(1, ViewportItemMetrics.findCenterMostItemIndex(vertInfo, fallbackIndex = 0))
        assertEquals(1, ViewportItemMetrics.findCenterMostItemIndex(horizInfo, fallbackIndex = 0))
        assertEquals(1, checkNotNull(ViewportItemMetrics.findMostVisibleItem(items, false, 300)).index)
        assertEquals(100, ViewportItemMetrics.logicalItemStart(items[1], false, 300, false))
        assertEquals(100, ViewportItemMetrics.logicalItemStart(items[1], false, 300, true))
        assertEquals(0L, CircularVirtualSpace.wrapCircularPosition(50L, 0L))
        assertEquals(90L, CircularVirtualSpace.wrapCircularPosition(-10L, 100L))
        assertTrue(CircularVirtualSpace.isEffectiveReverseScrolling(Orientation.Horizontal, false, LayoutDirection.Rtl))
        assertFalse(CircularVirtualSpace.isEffectiveReverseScrolling(Orientation.Horizontal, true, LayoutDirection.Rtl))
    }
}
