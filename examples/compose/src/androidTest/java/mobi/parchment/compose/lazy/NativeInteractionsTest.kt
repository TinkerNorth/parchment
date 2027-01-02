// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.awaitCondition
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.awaitFrames
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.findNodeByTag
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.findRootForTest
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.mountMeasuredCompose
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.runOnMain
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.withRecomposer
import mobi.parchment.compose.lazy.ComposeAndroidTestInput.dispatchTap
import mobi.parchment.compose.lazy.ComposeAndroidTestInput.dispatchTouch
import mobi.parchment.compose.lazy.ComposeAndroidTestInput.dispatchTouchSwipe
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.WorkloadHintSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TOUCH_VIEW_W = 360
private const val TOUCH_VIEW_H = 480
private const val ROW_PX = 90
private const val SWIPE_THRESHOLD_PX = 100
private const val SETTLE_TIMEOUT_MS = 5_000L

@RunWith(AndroidJUnit4::class)
class NativeInteractionsTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun scrubberSemanticsGestureActionsSnapFlingAndWorkloadHintsIntegrateCleanly() {
        activity.scenario.onActivity { screen ->
            val state = ParchmentState()
            val selection = ParchmentSelectionState()
            val sections =
                ParchmentSectionList.of(
                    ParchmentSection(1L, "Alpha", 0),
                    ParchmentSection(2L, "Beta", 5),
                    ParchmentSection(3L, "Gamma", 10),
                )
            val selectedSections = mutableListOf<Long>()
            val hintReasons = mutableListOf<WorkloadHintSink.Reason>()
            val sink = WorkloadHintSink { _, _, reason -> hintReasons.add(reason) }
            var movedPair: Pair<Int, Int>? = null
            var swipedKey = -1L

            val host =
                mountMeasuredCompose(screen, IntSize(300, 300)) {
                    InteractionHarness(
                        state = state,
                        selection = selection,
                        sections = sections,
                        sink = sink,
                        onMove = { from, to -> movedPair = from to to },
                        onSwipeStart = { id -> swipedKey = id },
                        onSectionSelected = { selectedSections.add(it.key) },
                    )
                }

            val root = findRootForTest(host).semanticsOwner.unmergedRootSemanticsNode
            val scrubber = findNodeByTag(root, "scrubber")
            assertEquals("Alpha", scrubber.config[SemanticsProperties.StateDescription])
            val setProgress = checkNotNull(scrubber.config[SemanticsActions.SetProgress].action)
            assertTrue(setProgress(2f))
            assertEquals(listOf(3L), selectedSections)

            val firstItem = findNodeByTag(root, "item-0")
            val customActions = firstItem.config[SemanticsActions.CustomActions]
            val moveLater = customActions.first { it.label == "Move later" }
            assertTrue(moveLater.action())
            assertEquals(0 to 1, movedPair)

            val swipeStart = customActions.first { it.label == "Swipe start" }
            assertTrue(swipeStart.action())
            assertEquals(1L, swipedKey)
            assertEquals(listOf(1L), selection.selectedKeys)
            assertTrue(hintReasons.none { it == WorkloadHintSink.Reason.FLING_START })
        }
    }

    @Test
    fun realTouchFlingUpAndDownSettlesOnSnapAlignmentAndEmitsWorkloadHints() {
        val state = ParchmentState()
        val hintReasons = mutableListOf<WorkloadHintSink.Reason>()
        val sink = WorkloadHintSink { _, _, reason -> hintReasons.add(reason) }
        withRecomposer(activity, IntSize(TOUCH_VIEW_W, TOUCH_VIEW_H), content = {
            val density = LocalDensity.current
            val rowHeight = with(density) { ROW_PX.toDp() }
            val snapFling = rememberParchmentSnapFlingBehavior(state, SnapAlignment(0.0, 0.0), maxCellsPerFling = 3)
            LazyParchmentList(
                state = state,
                flingBehavior = snapFling,
                overscrollEffect = null,
                modifier = Modifier.fillMaxSize().parchmentWorkloadHints(state, sink),
            ) {
                items(40, key = { it.toLong() + 1L }) {
                    Box(Modifier.fillMaxWidth().height(rowHeight))
                }
            }
        }) { host ->
            awaitFrames(3)
            dispatchFastFlingSwipe(host, state, hintReasons, startY = 450f, endY = 24f)
            awaitCondition("Snap fling up settles forward", SETTLE_TIMEOUT_MS) {
                !state.isScrollInProgress && state.scrollOffsetPixels > 0L
            }
            awaitFrames(3)
            val afterUpOffset = state.scrollOffsetPixels
            assertTrue(
                "Expected fling up to advance index, got ${state.firstVisibleItemIndex}",
                state.firstVisibleItemIndex >= 1,
            )
            assertTrue(
                "Expected snap alignment to settle near row start, offset=${state.firstVisibleItemScrollOffset}",
                state.firstVisibleItemScrollOffset <= 2,
            )
            assertTrue(
                "Expected FLING_START workload hint, saw $hintReasons",
                WorkloadHintSink.Reason.FLING_START in hintReasons,
            )

            dispatchTouchSwipe(host, TouchStroke(Offset(180f, 30f), Offset(180f, 450f), steps = 6, stepMs = 8L))
            awaitCondition("Snap fling down settles backward", SETTLE_TIMEOUT_MS) {
                !state.isScrollInProgress && state.scrollOffsetPixels < afterUpOffset
            }
            awaitFrames(2)
            assertTrue("Expected reverse fling to reduce offset", state.scrollOffsetPixels < afterUpOffset)
            assertTrue(
                "No item command during either fling, saw $hintReasons",
                WorkloadHintSink.Reason.PROGRAMMATIC_JUMP !in hintReasons,
            )
        }
    }

    @Test
    fun realHorizontalSwipeCommitsAboveThresholdAndCancelsBelowOrOnCancel() {
        val state = ParchmentState()
        val swipedStart = mutableListOf<Long>()
        val swipedEnd = mutableListOf<Long>()
        var gesturesRef: ParchmentItemGestureState? = null
        withRecomposer(activity, IntSize(TOUCH_VIEW_W, 360), content = {
            val density = LocalDensity.current
            val rowHeight = with(density) { ROW_PX.toDp() }
            val thresholdDp = with(density) { SWIPE_THRESHOLD_PX.toDp() }
            val gestures = rememberParchmentItemGestureState(state)
            gesturesRef = gestures
            val config =
                ParchmentItemGestureConfig(
                    swipeStartEnabled = true,
                    swipeEndEnabled = true,
                    swipeThreshold = thresholdDp,
                )
            LazyParchmentList(state = state, overscrollEffect = null, modifier = Modifier.fillMaxSize()) {
                items(10, key = { it.toLong() + 1L }) { index ->
                    val key = index.toLong() + 1L
                    val callbacks =
                        ParchmentItemGestureCallbacks(
                            onSwipeStart = { _, id -> swipedStart.add(id) },
                            onSwipeEnd = { _, id -> swipedEnd.add(id) },
                        )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(rowHeight)
                            .parchmentItemGestures(key, index, gestures, config, callbacks),
                    )
                }
            }
        }) { host ->
            awaitFrames(3)
            val gestures = checkNotNull(gesturesRef)

            // Below threshold drag on row 0 -> snaps back with zero callbacks.
            dispatchTouchSwipe(host, TouchStroke(Offset(120f, 45f), Offset(175f, 45f), steps = 8, stepMs = 20L))
            awaitFrames(3)
            assertTrue("Sub-threshold swipe must not commit start", swipedStart.isEmpty())
            assertTrue("Sub-threshold swipe must not commit end", swipedEnd.isEmpty())
            assertNull("Active swipe clears after sub-threshold release", gestures.activeSwipeKey)

            // Cancelled swipe past threshold on row 0 -> must not commit.
            val cancelledSwipe =
                TouchStroke(Offset(40f, 45f), Offset(280f, 45f), steps = 8, stepMs = 16L, cancel = true)
            dispatchTouchSwipe(host, cancelledSwipe)
            awaitFrames(3)
            assertTrue("Cancelled swipe must not commit end", swipedEnd.isEmpty())
            assertNull("Active swipe clears after cancel", gestures.activeSwipeKey)

            // Swipe right past threshold on row 0 -> commits onSwipeEnd.
            dispatchTouchSwipe(host, TouchStroke(Offset(40f, 45f), Offset(280f, 45f), steps = 8, stepMs = 16L))
            awaitFrames(3)
            assertEquals(listOf(1L), swipedEnd)

            // Swipe left past threshold on row 1 -> commits onSwipeStart.
            dispatchTouchSwipe(host, TouchStroke(Offset(300f, 135f), Offset(40f, 135f), steps = 8, stepMs = 16L))
            awaitFrames(3)
            assertEquals(listOf(2L), swipedStart)
        }
    }

    @Test
    fun sectionScrubberRepeatTapReJumpsAfterScrollingAway() {
        val state = ParchmentState()
        val sections =
            ParchmentSectionList.of(
                ParchmentSection(1L, "Alpha", 0),
                ParchmentSection(2L, "Beta", 10),
                ParchmentSection(3L, "Gamma", 20),
            )
        val selectedSections = mutableListOf<Long>()
        withRecomposer(activity, IntSize(TOUCH_VIEW_W, 360), content = {
            val density = LocalDensity.current
            val rowHeight = with(density) { ROW_PX.toDp() }
            val railWidth = with(density) { 48.toDp() }
            Row(Modifier.fillMaxSize()) {
                LazyParchmentList(
                    state = state,
                    overscrollEffect = null,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    items(30, key = { it.toLong() + 1L }) {
                        Box(Modifier.fillMaxWidth().height(rowHeight))
                    }
                }
                ParchmentSectionScrubber(
                    sections = sections,
                    state = state,
                    modifier = Modifier.width(railWidth).fillMaxHeight(),
                    onSectionSelected = { selectedSections.add(it.key) },
                )
            }
        }) { host ->
            awaitFrames(3)
            dispatchTap(host, Offset(336f, 330f))
            awaitCondition("First Gamma tap jumps to section Gamma", SETTLE_TIMEOUT_MS) {
                state.firstVisibleItemIndex >= 15
            }
            assertEquals(listOf(3L), selectedSections)

            // Scroll away back to Alpha, then tap Gamma a second time.
            runOnMain { runBlocking { state.scrollToItem(0) } }
            awaitCondition("Scrolled back to Alpha", SETTLE_TIMEOUT_MS) { state.firstVisibleItemIndex == 0 }

            dispatchTap(host, Offset(336f, 330f))
            awaitCondition("Repeat Gamma tap jumps to Gamma again", SETTLE_TIMEOUT_MS) {
                state.firstVisibleItemIndex >= 15 && selectedSections.count { it == 3L } == 2
            }
            assertEquals(listOf(3L, 3L), selectedSections)
        }
    }

    @Composable
    private fun InteractionHarness(
        state: ParchmentState,
        selection: ParchmentSelectionState,
        sections: ParchmentSectionList,
        sink: WorkloadHintSink,
        onMove: (Int, Int) -> Unit,
        onSwipeStart: (Long) -> Unit,
        onSectionSelected: (ParchmentSection) -> Unit,
    ) {
        val gestures = rememberParchmentItemGestureState(state)
        val snapFling =
            rememberParchmentSnapFlingBehavior(
                state = state,
                alignment = SnapAlignment(0.0, 0.0),
                maxCellsPerFling = 2,
            )
        val gestureConfig =
            ParchmentItemGestureConfig(
                dragEnabled = true,
                swipeStartEnabled = true,
                swipeEndEnabled = true,
            )
        Row(Modifier.fillMaxSize()) {
            LazyParchmentList(
                state = state,
                flingBehavior = snapFling,
                overscrollEffect = null,
                modifier = Modifier.weight(1f).fillMaxHeight().parchmentWorkloadHints(state, sink),
            ) {
                items(15, key = { it.toLong() + 1L }) { index ->
                    val key = index.toLong() + 1L
                    val gestureCallbacks =
                        ParchmentItemGestureCallbacks(
                            onMove = onMove,
                            onSwipeStart = { _, id ->
                                selection.toggle(id)
                                onSwipeStart(id)
                            },
                        )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .testTag("item-$index")
                            .parchmentItemGestures(key, index, gestures, gestureConfig, gestureCallbacks),
                    )
                }
            }
            ParchmentSectionScrubber(
                sections = sections,
                state = state,
                modifier = Modifier.width(32.dp).fillMaxHeight().testTag("scrubber"),
                onSectionSelected = onSectionSelected,
            )
        }
    }

    private fun dispatchFastFlingSwipe(
        view: View,
        state: ParchmentState,
        hintReasons: List<WorkloadHintSink.Reason>,
        startY: Float,
        endY: Float,
    ) {
        val x = 180f
        val dir = if (endY < startY) -1f else 1f
        val engagedY = startY + dir * 36f
        val anchorY = engagedY + dir * 2f
        val downTime = SystemClock.uptimeMillis()
        runOnMain {
            dispatchTouch(view, downTime, downTime, MotionEvent.ACTION_DOWN, Offset(x, startY))
            dispatchTouch(view, downTime, downTime + 8L, MotionEvent.ACTION_MOVE, Offset(x, engagedY))
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Active drag delivered TOUCH_DOWN", SETTLE_TIMEOUT_MS) {
            state.isScrollInProgress && WorkloadHintSink.Reason.TOUCH_DOWN in hintReasons
        }
        val observedDown = SystemClock.uptimeMillis()
        awaitCondition("Touch hint cooldown elapsed", SETTLE_TIMEOUT_MS) {
            SystemClock.uptimeMillis() - observedDown >= 250L
        }
        val beforeAnchor = state.scrollOffsetPixels
        val anchorTime = SystemClock.uptimeMillis()
        runOnMain {
            dispatchTouch(view, downTime, anchorTime, MotionEvent.ACTION_MOVE, Offset(x, anchorY))
            Snapshot.sendApplyNotifications()
        }
        awaitCondition("Drag moved to the velocity anchor", SETTLE_TIMEOUT_MS) {
            state.isScrollInProgress && state.scrollOffsetPixels != beforeAnchor
        }
        // Synthetic event timestamps drive Compose's fling, but the hint observer times real offsets.
        val observedAnchor = System.nanoTime()
        awaitCondition("Full velocity sample window elapsed", SETTLE_TIMEOUT_MS) {
            System.nanoTime() - observedAnchor >= 16_000_000L
        }
        val burstStartTime = SystemClock.uptimeMillis()
        val steps = 6
        val stepMs = 8L
        runOnMain {
            for (step in 1..steps) {
                val frac = step.toFloat() / steps.toFloat()
                val y = anchorY + (endY - anchorY) * frac
                dispatchTouch(view, downTime, burstStartTime + step * stepMs, MotionEvent.ACTION_MOVE, Offset(x, y))
            }
            val upTime = burstStartTime + (steps + 1) * stepMs
            dispatchTouch(view, downTime, upTime, MotionEvent.ACTION_UP, Offset(x, endY))
            Snapshot.sendApplyNotifications()
        }
    }
}
