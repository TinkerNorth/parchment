// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentCrossCollectionDragState
import mobi.parchment.compose.lazy.ParchmentDragPayload
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMagneticSnapPolicy
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPatternGroup
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentScrollOutcome
import mobi.parchment.compose.lazy.ParchmentSectionDecoration
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRange
import mobi.parchment.compose.lazy.StickyHeaderState
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.layout.nearestCarouselFocalDelta
import mobi.parchment.compose.lazy.internal.layout.queryPatternVisibleTiles
import mobi.parchment.compose.lazy.itemKey
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.resolveDropTargetIndex2D
import mobi.parchment.compose.lazy.resolveParchmentFrameRateCategory
import mobi.parchment.compose.lazy.revealItem
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.engine.CarouselEngine
import mobi.parchment.engine.PatternViewportEngine
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

public class NativeCompleteFeaturesTest {
    @Test
    public fun multiGroupPatternDslBuildsImmutableAlternatingGroups() {
        val pattern =
            parchmentPattern(Orientation.Vertical) {
                group(GridPatternItemDefinition(0, 0, 2, 2))
                group(
                    GridPatternItemDefinition(0, 0, 1, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                )
            }
        val duplicate =
            ParchmentPattern.groups(
                groups =
                    listOf(
                        ParchmentPatternGroup(listOf(GridPatternItemDefinition(0, 0, 2, 2))),
                        ParchmentPatternGroup(
                            listOf(
                                GridPatternItemDefinition(0, 0, 1, 1),
                                GridPatternItemDefinition(0, 1, 1, 1),
                            ),
                        ),
                    ),
                orientation = Orientation.Vertical,
            )

        assertEquals(2, pattern.groups.size)
        assertEquals(3, pattern.capacity)
        assertEquals(duplicate, pattern)
        assertEquals(duplicate.hashCode(), pattern.hashCode())

        val surface = PatternViewportEngine.forChapters(pattern.template, null, 6, 200, 0, 1f)
        val visible = queryPatternVisibleTiles(surface, offset = 0L, extent = 600)
        assertEquals(6, visible.size)
        assertEquals(200, visible[0].width)
        assertEquals(200, visible[0].height)
        assertEquals(100, visible[1].width)
        assertEquals(100, visible[2].width)
        assertEquals(200, visible[3].width)
    }

    @Test
    public fun workingRangeObserverTracksLookaheadEntriesReversalsAndDispose() {
        val prefetcher = ParchmentPrefetcher()
        val enteredLog = ArrayList<IntArray>()
        val exitedLog = ArrayList<IntArray>()
        val ranges = ArrayList<ParchmentWorkingRange>()
        val config =
            ParchmentPrefetchConfig(
                lookaheadCount = 3,
                workingRangeObserver = { entered, exited, range ->
                    enteredLog.add(entered.sortedArray())
                    exitedLog.add(exited.sortedArray())
                    ranges.add(range)
                },
            )

        val win1 = PrefetchWindow(scrollDelta = 40L, firstVisible = 0, lastVisible = 4, itemCount = 20)
        prefetcher.update(win1, config) { null }
        assertEquals(ParchmentWorkingRange(firstIndex = 5, lastIndex = 7, direction = 1), ranges.last())
        assertArrayEquals(intArrayOf(5, 6, 7), enteredLog.last())
        assertArrayEquals(intArrayOf(), exitedLog.last())

        val win2 = PrefetchWindow(scrollDelta = 20L, firstVisible = 1, lastVisible = 5, itemCount = 20)
        prefetcher.update(win2, config) { null }
        assertEquals(ParchmentWorkingRange(firstIndex = 6, lastIndex = 8, direction = 1), ranges.last())
        assertArrayEquals(intArrayOf(8), enteredLog.last())
        assertArrayEquals(intArrayOf(5), exitedLog.last())

        val win3 = PrefetchWindow(scrollDelta = -20L, firstVisible = 4, lastVisible = 8, itemCount = 20)
        prefetcher.update(win3, config) { null }
        assertEquals(ParchmentWorkingRange(firstIndex = 1, lastIndex = 3, direction = -1), ranges.last())

        prefetcher.cancelAll()
        assertEquals(ParchmentWorkingRange.Empty, ranges.last())
        assertArrayEquals(intArrayOf(1, 2, 3), exitedLog.last())
    }

    @Test
    public fun revealItemHandlesCompletedAndRemovedKeys() {
        runBlocking {
            val state = ParchmentState()
            val resolver = FakeTargetResolver(itemCount = 20, itemExtent = 100, viewportExtent = 300)
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.scrollEngine.updateBounds(1700L)
            state.attach(resolver, resolver)

            assertEquals(ParchmentScrollOutcome.TARGET_REMOVED, state.revealItem(key = 999L, animate = false))
            assertEquals(ParchmentScrollOutcome.COMPLETED, state.revealItem(key = 10L, animate = false))
            assertEquals(1000L, state.scrollOffsetPixels)

            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val blocker =
                async {
                    state.scroll {
                        started.complete(Unit)
                        gate.await()
                    }
                }
            started.await()
            val removedReveal = async { state.revealItem(key = 12L, animate = false) }
            resolver.removedKeys.add(12L)
            gate.complete(Unit)
            blocker.await()
            assertEquals(ParchmentScrollOutcome.TARGET_REMOVED, removedReveal.await())
        }
    }

    @Test
    public fun revealItemDistinguishesReplacedFromUserInterrupted() {
        runBlocking {
            val state = ParchmentState()
            val resolver = FakeTargetResolver(itemCount = 20, itemExtent = 100, viewportExtent = 300)
            state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
            state.scrollEngine.updateBounds(1700L)
            state.attach(resolver, resolver)

            // 1. Animated reveal suspended on frame clock, then superseded by scrollToItem -> REPLACED.
            val replaceClock = FakeMonotonicFrameClock(manualStepping = true)
            val replacedJob = async(replaceClock) { state.revealItem(key = 5L, animate = true) }
            replaceClock.awaitFirstFrameRequest()
            state.scrollToItem(index = 2, scrollOffset = 0)
            assertEquals(ParchmentScrollOutcome.REPLACED, replacedJob.await())

            // 2. Animated reveal suspended on frame clock, then interrupted by UserInput scroll -> INTERRUPTED.
            val interruptClock = FakeMonotonicFrameClock(manualStepping = true)
            val interruptedJob = async(interruptClock) { state.revealItem(key = 15L, animate = true) }
            interruptClock.awaitFirstFrameRequest()
            state.scroll(MutatePriority.UserInput) {
                val delta = scrollBy(10f)
                check(delta.isFinite())
            }
            assertEquals(ParchmentScrollOutcome.INTERRUPTED, interruptedJob.await())
        }
    }

    @Test
    public fun drag2DAndCrossCollectionTransferResolveGridTargetsCleanly() {
        val items =
            listOf(
                ParchmentItemInfo(0, 100L, IntOffset(0, 0), IntSize(100, 100)),
                ParchmentItemInfo(1, 101L, IntOffset(110, 0), IntSize(100, 100)),
                ParchmentItemInfo(2, 102L, IntOffset(0, 110), IntSize(100, 100)),
                ParchmentItemInfo(3, 103L, IntOffset(110, 110), IntSize(100, 100)),
            )
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = items,
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 4,
                viewportSize = IntSize(220, 300),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical),
            )
        assertEquals(3, resolveDropTargetIndex2D(info, 100L, 155f, 160f))
        assertEquals(1, resolveDropTargetIndex2D(info, 100L, 160f, 50f))

        val transferState = ParchmentCrossCollectionDragState()
        assertNull(transferState.activePayload)
        transferState.beginTransfer(sourceCollectionId = "gridA", itemKey = 100L, sourceIndex = 0)
        transferState.updateTarget(targetCollectionId = "shelfB", targetIndex = 2)
        var transferred: Triple<ParchmentDragPayload, Any, Int>? = null
        val committed =
            transferState.commitTransfer { payload, targetId, targetIndex ->
                transferred = Triple(payload, targetId, targetIndex)
            }
        assertTrue(committed)
        assertEquals(ParchmentDragPayload("gridA", 100L, 0), transferred?.first)
        assertEquals("shelfB", transferred?.second)
        assertEquals(2, transferred?.third)
        assertNull(transferState.activePayload)
        assertFalse(transferState.commitTransfer { _, _, _ -> })
    }

    @Test
    public fun circularMathMagneticPolicyCarouselFocalSnapAndFrameRateContractsHold() {
        val period = 1000L
        val maxScroll = CircularVirtualSpace.circularVirtualMaxScroll(period)
        val center = CircularVirtualSpace.circularCenterOffset(period)
        assertEquals(950L, CircularVirtualSpace.wrapCircularPosition(center - 50L, period))
        val forwardJump = CircularVirtualSpace.nearestCircularOffset(center + 950L, period, 50L, maxScroll)
        val backwardJump = CircularVirtualSpace.nearestCircularOffset(center + 50L, period, 950L, maxScroll)
        assertEquals(center + 1050L, forwardJump)
        assertEquals(center - 50L, backwardJump)

        val policy = ParchmentMagneticSnapPolicy(captureRadiusPx = 40f, escapeVelocityPxPerSec = 1500f)
        assertTrue(policy.shouldCapture(40.0, 1500f))
        assertFalse(policy.shouldCapture(40.1, 1500f))
        assertFalse(policy.shouldCapture(20.0, 1501f))
        assertEquals(120.0, policy.evaluateTarget(100.0, 120.0, 800f), 1e-6)
        assertEquals(100.0, policy.evaluateTarget(100.0, 120.0, 1800f), 1e-6)
        assertEquals(10.0, policy.evaluateTarget(10.0, -15.0, 500f), 1e-6)

        val hero = CarouselEngine.create(400, 8, 180, 48, ParchmentCarouselPreset.HERO.enginePreset, 6, false)
        val step = hero.step().toLong()
        assertEquals(step.toDouble(), nearestCarouselFocalDelta(hero, 0L, step * 0.7, 500f), 1e-6)
        assertEquals(0.0, nearestCarouselFocalDelta(hero, 0L, step * 0.3, 500f), 1e-6)
        val multi = CarouselEngine.create(400, 8, 140, 48, ParchmentCarouselPreset.MULTI_BROWSE.enginePreset, 8, false)
        assertTrue(multi.largeCount() > 1)
        val nearEnd = multi.maxScroll() - multi.step() / 4L
        val terminalDelta = nearestCarouselFocalDelta(multi, nearEnd, 0.0, 0f)
        assertEquals((multi.maxScroll() - nearEnd).toDouble(), terminalDelta, 1e-6)

        val state = ParchmentState()
        assertEquals(FrameRateCategory.Default, resolveParchmentFrameRateCategory(state, enabled = true))
        assertEquals(FrameRateCategory.Default, resolveParchmentFrameRateCategory(state, enabled = false))

        val header =
            StickyHeaderState(
                key = 1L,
                index = 2,
                pinProgress = 0.75f,
                parentHeaderIndex = 0,
                childHeaderIndex = 2,
                pushProgress = 0.2f,
            )
        assertEquals(1, header.level)
        assertEquals(ParchmentSectionDecoration.None, ParchmentSectionDecoration())
    }
}

private class FakeTargetResolver(
    override val itemCount: Int,
    private val itemExtent: Int,
    override val viewportExtent: Int,
) : ScrollTargetResolver {
    val removedKeys: HashSet<Long> = HashSet()

    override fun indexForKey(key: Any): Int {
        val longKey = key as? Long
        val valid = longKey != null && longKey !in removedKeys && longKey in 0L until itemCount.toLong()
        return if (valid) longKey.toInt() else -1
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long = (index.toLong() * itemExtent.toLong() + edgeFromPadding.toLong()).coerceAtLeast(0L)
}
