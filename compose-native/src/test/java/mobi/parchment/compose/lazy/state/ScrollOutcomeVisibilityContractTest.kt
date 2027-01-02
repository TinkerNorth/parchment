// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentScrollOutcome
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.DeferredJumps
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.isItemCompletelyVisible
import mobi.parchment.compose.lazy.isItemVisibleInViewport
import mobi.parchment.compose.lazy.revealItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

public class ScrollOutcomeVisibilityContractTest {
    private class ConfigurableResolver(
        override val viewportExtent: Int = 300,
        override val itemCount: Int = 20,
        override var needsRemeasure: Boolean = false,
        override val deferredJumps: DeferredJumps? = null,
        private val indexLookup: (Long) -> Int = { key ->
            if (key in 0L until itemCount.toLong()) key.toInt() else -1
        },
        private val offsetLookup: (Int, Int) -> Long? = { index, edge -> index.toLong() * 100L + edge },
    ) : ScrollTargetResolver {
        override fun indexForKey(key: Any): Int = (key as? Long)?.let(indexLookup) ?: -1

        override fun scrollOffsetForItem(
            index: Int,
            edgeFromPadding: Int,
        ): Long? = offsetLookup(index, edgeFromPadding)
    }

    private fun layoutWithItem(
        key: Long,
        itemBounds: Pair<IntOffset, IntSize>,
        viewportStartOffset: Long = 0L,
        viewportSize: IntSize = IntSize(300, 300),
        axisConfig: ParchmentAxisConfig = ParchmentAxisConfig(Orientation.Vertical, false),
    ): ParchmentLayoutInfo {
        val mainExtent = if (axisConfig.orientation == Orientation.Vertical) viewportSize.height else viewportSize.width
        val item = ParchmentItemInfo(0, key, itemBounds.first, itemBounds.second)
        return ParchmentLayoutInfo(
            visibleItemsInfo = listOf(item),
            viewportStartOffset = viewportStartOffset,
            viewportEndOffset = viewportStartOffset + mainExtent,
            totalItemsCount = 20,
            viewportSize = viewportSize,
            axisConfig = axisConfig,
        )
    }

    @Test
    public fun smallItemRequiresCompleteVisibilityOnPostScrollAndRejectsPartialOverlap() {
        runBlocking {
            val state = ParchmentState()
            val resolver = ConfigurableResolver(viewportExtent = 300)
            // Clamped short at scroll=250 so a 100px item is only peeking 50px at the bottom [250..350].
            val partialBottom = layoutWithItem(5L, IntOffset(0, 250) to IntSize(300, 100), viewportStartOffset = 250L)
            val partialTop = layoutWithItem(5L, IntOffset(0, -40) to IntSize(300, 100), viewportStartOffset = 250L)
            val complete = layoutWithItem(5L, IntOffset(0, 200) to IntSize(300, 100), viewportStartOffset = 500L)

            var activeLayout = partialBottom
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() {
                        state.applyMeasureResult(activeLayout, 0, 0, null)
                    }
                },
            )
            state.scrollEngine.updateBounds(250L)
            state.attach(resolver, resolver)

            assertEquals(ParchmentScrollOutcome.INTERRUPTED, state.revealItem(key = 5L, animate = false))
            assertTrue(state.isItemVisibleInViewport(5L))
            assertFalse(state.isItemCompletelyVisible(5L))

            activeLayout = partialTop
            state.scrollEngine.jumpTo(0L)
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, state.revealItem(key = 5L, animate = false))

            // Allowing full scroll brings the 100px item completely inside [0..300] -> COMPLETED.
            activeLayout = complete
            state.scrollEngine.updateBounds(1000L)
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 5L, animate = false))
            assertTrue(state.isItemCompletelyVisible(5L))
        }
    }

    @Test
    public fun exactFitItemCompletesOnlyWhenAlignedToPaddedViewportEdges() {
        runBlocking {
            val state = ParchmentState()
            val resolver = ConfigurableResolver(viewportExtent = 260)
            // Viewport height 300 with 20px top and 20px bottom padding -> padded content extent = 260px.
            val paddedAxis = ParchmentAxisConfig(Orientation.Vertical, false, 20, 20)
            val fitSize = IntSize(300, 260)
            val shiftedByOnePx = layoutWithItem(4L, IntOffset(0, 21) to fitSize, 200L, axisConfig = paddedAxis)
            val exactFitAligned = layoutWithItem(4L, IntOffset(0, 20) to fitSize, 400L, axisConfig = paddedAxis)

            var activeLayout = shiftedByOnePx
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() {
                        state.applyMeasureResult(activeLayout, 0, 0, null)
                    }
                },
            )
            state.scrollEngine.updateBounds(200L)
            state.attach(resolver, resolver)

            // Exact-fit item shifted by 1px is clipped at bottom (281 > 280) -> INTERRUPTED.
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, state.revealItem(key = 4L, animate = false))

            // Exact-fit item aligned to [20..280] -> COMPLETED.
            activeLayout = exactFitAligned
            state.scrollEngine.updateBounds(1000L)
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 4L, animate = false))
            // Second reveal hits fast path cleanly.
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 4L, animate = false))
        }
    }

    @Test
    public fun oversizedItemAcceptsOverlapAfterScrollAndRejectsCompletelyOffscreenPlacement() {
        runBlocking {
            val state = ParchmentState()
            val resolver = ConfigurableResolver(viewportExtent = 300)
            // Item height 500 > viewport 300: overlap satisfies post-scroll reveal.
            val tall = IntSize(300, 500)
            val peekingBeforeScroll = layoutWithItem(3L, IntOffset(0, 280) to tall, 0L)
            val spanningAfterScroll = layoutWithItem(3L, IntOffset(0, 0) to tall, 300L)
            val partialOverlapAfterScroll = layoutWithItem(3L, IntOffset(0, 120) to tall, 300L)
            val completelyOffscreen = layoutWithItem(3L, IntOffset(0, 300) to tall, 300L)

            val remeasureCalls = AtomicInteger(0)
            var nextLayout = spanningAfterScroll
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() {
                        remeasureCalls.incrementAndGet()
                        state.applyMeasureResult(nextLayout, 0, 0, null)
                    }
                },
            )
            state.scrollEngine.updateBounds(1000L)
            state.attach(resolver, resolver)
            state.applyMeasureResult(peekingBeforeScroll, 0, 0, null)

            // Oversized item peeking at bottom does NOT take the complete-visibility fast path; it scrolls.
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 3L, animate = false))
            assertTrue(remeasureCalls.get() > 0)
            assertEquals(300L, state.scrollOffsetPixels)

            // Partial overlap for an oversized item (e.g. focal-line alignment) still completes.
            nextLayout = partialOverlapAfterScroll
            state.scrollEngine.jumpTo(0L)
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 3L, animate = false))

            // Oversized item positioned completely outside the viewport -> INTERRUPTED.
            nextLayout = completelyOffscreen
            state.scrollEngine.jumpTo(0L)
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, state.revealItem(key = 3L, animate = false))
        }
    }

    @Test
    public fun horizontalRtlAndTabletopOriginRespectMirroredPaddingForSmallAndOversizedItems() {
        runBlocking {
            val state = ParchmentState()
            state.scrollEngine.layoutDirection = LayoutDirection.Rtl
            val resolver = ConfigurableResolver(viewportExtent = 300)
            // RTL mirrors padding: contentStart = after(30), contentEnd = 300 - before(50) = 250 -> extent = 220.
            // With viewportOriginPx = 10, physical offset x = 40 becomes logical start 30.
            val vp = IntSize(300, 100)
            val rtlAxis = ParchmentAxisConfig(Orientation.Horizontal, false, 50, 30, viewportOriginPx = 10)
            val completeRtl = layoutWithItem(2L, IntOffset(40, 0) to IntSize(220, 100), 200L, vp, rtlAxis)
            val clippedRtl = layoutWithItem(2L, IntOffset(39, 0) to IntSize(220, 100), 200L, vp, rtlAxis)
            val oversizedRtl = layoutWithItem(2L, IntOffset(200, 0) to IntSize(260, 100), 200L, vp, rtlAxis)

            var active = clippedRtl
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() {
                        state.applyMeasureResult(active, 0, 0, null)
                    }
                },
            )
            state.scrollEngine.updateBounds(1000L)
            state.attach(resolver, resolver)

            assertEquals(ParchmentScrollOutcome.INTERRUPTED, state.revealItem(key = 2L, animate = false))

            active = completeRtl
            state.scrollEngine.jumpTo(0L)
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 2L, animate = false))

            active = oversizedRtl
            state.scrollEngine.jumpTo(0L)
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 2L, animate = false))
        }
    }

    @Test
    public fun revealItemCoversEarlyExitsTargetOffsetWindowAndPostStateGuards() {
        runBlocking {
            // 1. Detached state (null resolver) -> TARGET_REMOVED.
            val detached = ParchmentState()
            assertEquals(ParchmentScrollOutcome.TARGET_REMOVED, detached.revealItem(key = 1L, animate = false))
            assertFalse(detached.isItemVisibleInViewport(1L))
            assertFalse(detached.isItemCompletelyVisible(1L))

            // 2. Active scroll mutation with deferredJumps -> fast-path INTERRUPTED.
            val deferredState = ParchmentState()
            val deferredResolver = ConfigurableResolver(deferredJumps = DeferredJumps(deferredState))
            deferredState.attach(deferredResolver, deferredResolver)
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val holder =
                async {
                    deferredState.scroll {
                        started.complete(Unit)
                        gate.await()
                    }
                }
            started.await()
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, deferredState.revealItem(key = 1L, animate = false))
            gate.complete(Unit)
            holder.await()

            // 3. needsRemeasure == true bypasses fast path and yields INTERRUPTED post-scroll.
            val dirtyState = ParchmentState()
            val dirtyResolver = ConfigurableResolver(needsRemeasure = true)
            dirtyState.attach(dirtyResolver, dirtyResolver)
            dirtyState.applyMeasureResult(
                layoutWithItem(1L, IntOffset(0, 0) to IntSize(300, 100), viewportStartOffset = 0L),
                0,
                0,
                null,
            )
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, dirtyState.revealItem(key = 1L, animate = false))

            // 4. Null scrollOffsetForItem (targetOffset == null) with empty layoutInfo -> INTERRUPTED.
            val nullTargetState = ParchmentState()
            val nullTargetResolver = ConfigurableResolver(offsetLookup = { _, _ -> null })
            nullTargetState.attach(nullTargetResolver, nullTargetResolver)
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, nullTargetState.revealItem(key = 1L, animate = false))

            // 5. Headless target window branches: viewportExtent == 0 (exact match vs mismatch) and window range.
            val windowState = ParchmentState()
            val zeroViewportResolver = ConfigurableResolver(viewportExtent = 0)
            windowState.scrollEngine.updateBounds(500L)
            windowState.attach(zeroViewportResolver, zeroViewportResolver)
            assertEquals(ParchmentScrollOutcome.COMPLETED, windowState.revealItem(key = 3L, animate = false))
            windowState.scrollEngine.updateBounds(100L)
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, windowState.revealItem(key = 5L, animate = false))

            val positiveViewportState = ParchmentState()
            val positiveViewportResolver = ConfigurableResolver(viewportExtent = 300)
            positiveViewportState.scrollEngine.updateBounds(400L)
            positiveViewportState.attach(positiveViewportResolver, positiveViewportResolver)
            // Target 500 is inside [current=400, current+300=700) -> COMPLETED via isTargetOffsetReached.
            assertEquals(ParchmentScrollOutcome.COMPLETED, positiveViewportState.revealItem(key = 5L, animate = false))
            // Target 900 is outside [400, 700) -> INTERRUPTED.
            val outOutcome = positiveViewportState.revealItem(key = 9L, animate = false)
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, outOutcome)
        }
    }

    @Test
    public fun animatedRevealRecalculatesShiftedTargetAndRethrowsOuterCancellation() {
        val clock = BroadcastFrameClock()
        runBlocking(clock) {
            var shiftedTarget = 400L
            var keyPresent = true
            val state = ParchmentState()
            val resolver =
                ConfigurableResolver(
                    viewportExtent = 300,
                    indexLookup = { key -> if (keyPresent && key == 4L) 4 else -1 },
                    offsetLookup = { _, _ -> shiftedTarget },
                )
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() = Unit
                },
            )
            state.scrollEngine.updateBounds(1200L)
            state.attach(resolver, resolver)

            // Animated reveal starts toward 400L; target shifts to 450L mid-flight -> triggers correction jump.
            val revealJob = async(start = CoroutineStart.UNDISPATCHED) { state.revealItem(key = 4L, animate = true) }
            yield()
            clock.sendFrame(16_000_000L)
            yield()
            shiftedTarget = 450L
            for (step in 2..80) {
                clock.sendFrame(step * 16_000_000L)
                yield()
                if (revealJob.isCompleted) break
            }
            assertEquals(ParchmentScrollOutcome.COMPLETED, revealJob.await())
            assertEquals(450L, state.scrollOffsetPixels)

            // Key disappears mid-animation -> returns TARGET_REMOVED.
            state.scrollEngine.jumpTo(0L)
            val removedJob = async(start = CoroutineStart.UNDISPATCHED) { state.revealItem(key = 4L, animate = true) }
            yield()
            clock.sendFrame(90 * 16_000_000L)
            yield()
            keyPresent = false
            for (step in 91..160) {
                clock.sendFrame(step * 16_000_000L)
                yield()
                if (removedJob.isCompleted) break
            }
            assertEquals(ParchmentScrollOutcome.TARGET_REMOVED, removedJob.await())
        }
    }

    @Test
    public fun animatedRevealRethrowsOuterCancellationAndHandlesPreemption() {
        val clock = BroadcastFrameClock()
        runBlocking(clock) {
            val state = ParchmentState()
            val resolver = ConfigurableResolver(viewportExtent = 300, offsetLookup = { _, _ -> 450L })
            state.scrollEngine.onRemeasurementAvailable(
                object : Remeasurement {
                    override fun forceRemeasure() = Unit
                },
            )
            state.scrollEngine.updateBounds(1200L)
            state.attach(resolver, resolver)

            // Outer coroutine cancellation must rethrow CancellationException instead of swallowing it.
            val rethrown = AtomicBoolean(false)
            val outer =
                async(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        state.revealItem(key = 4L, animate = true)
                    } catch (cancelled: CancellationException) {
                        rethrown.set(true)
                        throw cancelled
                    }
                }
            yield()
            outer.cancel("caller cancelled")
            val failure = runCatching { outer.await() }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertTrue(rethrown.get())

            // UserInput preemption after non-animated reveal generation check.
            state.scrollEngine.jumpTo(0L)
            val interrupted = async(start = CoroutineStart.UNDISPATCHED) { state.revealItem(key = 4L, animate = true) }
            yield()
            state.scroll(MutatePriority.UserInput) {
                val moved = scrollBy(5f)
                assertTrue(moved.isFinite())
            }
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, interrupted.await())
        }
    }
}
