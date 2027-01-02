// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentSnapFlingBehavior
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.advanceDrag
import mobi.parchment.compose.lazy.internal.core.WorkloadHintTracker
import mobi.parchment.compose.lazy.scrubberIndexForY
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.engine.ScrollPhysicsEngine
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.WorkloadHintSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeInteractionsAndPhysicsTest {
    @Test
    public fun selectionStateSupportsOrderedToggleRangeSelectAndBoundedBundleSaver() {
        val selection = ParchmentSelectionState(maxSavedKeys = 3)
        selection.toggle(10L)
        selection.toggle(20L)
        selection.setSelected(30L, true)
        selection.setSelected(20L, false)
        assertEquals(listOf(10L, 30L), selection.selectedKeys)
        assertTrue(selection.isSelected(10L))
        assertFalse(selection.isSelected(20L))

        val ordered = longArrayOf(10L, 20L, 30L, 40L, 50L)
        selection.selectRange(ordered, fromKey = 50L, toKey = 20L)
        assertEquals(listOf(10L, 30L, 20L, 40L, 50L), selection.selectedKeys)
        assertFalse(selection.isRestoreRequired)

        // Saving more than maxSavedKeys truncates and marks isRestoreRequired on restore.
        val bundle = with(ParchmentSelectionState.Saver) { AlwaysAllowSaverScope.save(selection) }
        assertNotNull(bundle)
        val restored = ParchmentSelectionState.Saver.restore(bundle!!)
        assertNotNull(restored)
        assertEquals(listOf(10L, 30L, 20L), restored!!.selectedKeys)
        assertTrue(restored.isRestoreRequired)

        restored.restoreSelectedKeys(ordered)
        assertFalse(restored.isRestoreRequired)
        assertEquals(5, restored.count)

        restored.clear()
        assertEquals(0, restored.count)
    }

    @Test
    public fun sectionScrubberListValidatesOrderMapsPositionsAndMapsRailY() {
        val sections =
            ParchmentSectionList.of(
                ParchmentSection(1L, "A", 0),
                ParchmentSection(2L, "B", 10),
                ParchmentSection(3L, "C", 25),
            )
        assertEquals(0, sections.indexForPosition(0))
        assertEquals(0, sections.indexForPosition(9))
        assertEquals(1, sections.indexForPosition(10))
        assertEquals(2, sections.indexForPosition(40))
        assertEquals(0, scrubberIndexForY(0f, heightPx = 200, sectionCount = 3))
        assertEquals(1, scrubberIndexForY(100f, heightPx = 200, sectionCount = 3))
        assertEquals(2, scrubberIndexForY(200f, heightPx = 200, sectionCount = 3))

        try {
            ParchmentSectionList.of(
                ParchmentSection(1L, "A", 10),
                ParchmentSection(2L, "B", 5),
            )
            fail("Expected decreasing section starts to fail")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    public fun itemGestureStateResolvesDropTargetAndDispatchesSwipeCallbacks() {
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 100L, IntOffset(0, 0), IntSize(200, 100)),
                        ParchmentItemInfo(1, 200L, IntOffset(0, 100), IntSize(200, 100)),
                        ParchmentItemInfo(2, 300L, IntOffset(0, 200), IntSize(200, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 3,
                viewportSize = IntSize(200, 300),
                orientation = Orientation.Vertical,
            )
        state.applyMeasureResult(info, 0, 0, null)

        val gestures = ParchmentItemGestureState(state)
        var movedFrom = -1
        var movedTo = -1
        gestures.beginDrag(100L)
        gestures.advanceDrag(100L, deltaPx = 110f, autoScrollZonePx = 0f) { from, to ->
            movedFrom = from
            movedTo = to
        }
        assertEquals(0, movedFrom)
        assertEquals(1, movedTo)
        gestures.endDrag(100L)

        var swipedStartKey = -1L
        var swipedEndKey = -1L
        val callbacks =
            ParchmentItemGestureCallbacks(
                onSwipeStart = { _, key -> swipedStartKey = key },
                onSwipeEnd = { _, key -> swipedEndKey = key },
            )
        gestures.updateSwipe(200L, deltaPx = -90f, allowStart = true, allowEnd = true)
        gestures.finishSwipe(200L, index = 1, thresholdPx = 72f, callbacks = callbacks)
        assertEquals(200L, swipedStartKey)

        gestures.updateSwipe(300L, deltaPx = 90f, allowStart = true, allowEnd = true)
        gestures.finishSwipe(300L, index = 2, thresholdPx = 72f, callbacks = callbacks)
        assertEquals(300L, swipedEndKey)
    }

    @Test
    public fun snapFlingPhysicsSettlesWithoutOvershootAndHonorsReducedMotion() {
        val physics = ScrollPhysicsEngine()
        val omega = ScrollPhysicsEngine.chooseSnapOmega(200.0, 500.0, 320f)
        physics.startCriticalSpring(
            0.0,
            200.0,
            500.0,
            omega,
            0L,
        )
        var timeNanos = 0L
        while (!physics.isFinished()) {
            timeNanos += 16_000_000L
            val stepped = physics.step(timeNanos)
            assertTrue("Critical spring must not overshoot target", physics.currentOffset() <= 200.01)
            if (!stepped) break
        }
        assertEquals(200.0, physics.currentOffset(), 0.5)

        // Reduced motion settles immediately in a single scrollBy step.
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 1L, IntOffset(0, 40), IntSize(200, 100)),
                        ParchmentItemInfo(1, 2L, IntOffset(0, 140), IntSize(200, 100)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 300L,
                totalItemsCount = 2,
                viewportSize = IntSize(200, 300),
                orientation = Orientation.Vertical,
            )
        state.applyMeasureResult(info, 0, 0, null)
        val snap = ParchmentSnapFlingBehavior(state, alignment = SnapAlignment(0.5, 0.5), maxCellsPerFling = 1)
        var scrolled = 0f
        val zeroMotion =
            object : MotionDurationScale {
                override val scaleFactor: Float = 0f
            }
        runBlocking {
            withContext(zeroMotion) {
                val scope =
                    object : ScrollScope {
                        override fun scrollBy(pixels: Float): Float {
                            scrolled += pixels
                            return pixels
                        }
                    }
                with(snap) {
                    val remaining = scope.performFling(initialVelocity = 1_200f)
                    assertEquals(0f, remaining, 1e-5f)
                }
            }
        }
        // Center of 300px viewport for a 100px item is y=100; item 1 at y=140 needs +40px scroll.
        assertEquals(40f, scrolled, 0.5f)
    }

    @Test
    public fun workloadHintTrackerEnforcesIdleDwellVelocityThresholdAndCooldown() {
        var nowMs = 1_000L
        val events = mutableListOf<WorkloadHintSink.Reason>()
        val sink = WorkloadHintSink { _, _, reason -> events.add(reason) }
        val tracker = WorkloadHintTracker(sink, flingVelocityThresholdPxPerSec = 1_500f) { nowMs }

        // Initial touch down after >= 100ms dwell emits TOUCH_DOWN.
        assertTrue(tracker.onTouchDown())
        assertEquals(listOf(WorkloadHintSink.Reason.TOUCH_DOWN), events)

        // Within 250ms cooldown, fast fling is suppressed.
        nowMs += 100L
        assertFalse(tracker.onScrollVelocity(2_000f))

        // After >= 250ms cooldown, fast fling emits FLING_START.
        nowMs += 200L
        assertTrue(tracker.onScrollVelocity(2_000f))
        assertEquals(listOf(WorkloadHintSink.Reason.TOUCH_DOWN, WorkloadHintSink.Reason.FLING_START), events)

        // Short idle dwell (< 100ms) does not fire TOUCH_DOWN.
        tracker.onIdle()
        nowMs += 50L
        assertFalse(tracker.onTouchDown())

        // After cooldown, programmatic jump emits PROGRAMMATIC_JUMP.
        nowMs += 300L
        assertTrue(tracker.onProgrammaticJump(500L))
        assertEquals(
            listOf(
                WorkloadHintSink.Reason.TOUCH_DOWN,
                WorkloadHintSink.Reason.FLING_START,
                WorkloadHintSink.Reason.PROGRAMMATIC_JUMP,
            ),
            events,
        )
    }
}
