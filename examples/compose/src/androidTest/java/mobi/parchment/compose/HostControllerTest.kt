// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class HostControllerTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun detachedControllerCommandsAreSafeNoOpsAndValidateArguments() {
        val controller = ParchmentListController(ShelfStateStore())
        assertFalse(controller.isAttached)

        controller.scrollToPosition(5)
        controller.scrollToPositionWithOffset(5, 12)
        assertEquals(0, controller.scrollByPixels(40))
        controller.stopScroll()
        controller.selectPosition(3)
        controller.setFollowTailThreshold(48)
        controller.clearFollowTailThreshold()
        controller.setSnapAlignment(SnapAlignment(0.0, 0.0))

        runBlocking {
            assertNull(controller.smoothScrollToPosition(5))
            assertNull(controller.smoothScrollToItemId(1_005L, SnapAlignment(0.0, 0.0)))
        }

        var invalidDistance: IllegalArgumentException? = null
        try {
            controller.setFollowTailThreshold(-1)
        } catch (expected: IllegalArgumentException) {
            invalidDistance = expected
        }
        assertNotNull(invalidDistance)
    }

    @Test
    fun singleOwnerDoubleAttachThrowsIllegalStateException() {
        val controller = ParchmentListController(ShelfStateStore())
        val firstRows = CollectionRows(1_000L)
        val secondRows = CollectionRows(2_000L)
        val failure = AtomicReference<IllegalStateException?>(null)

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                Column {
                    ParchmentList(1L, firstRows, controller, Modifier.size(120.dp))
                    ParchmentList(2L, secondRows, controller, Modifier.size(120.dp))
                }
            }
            try {
                screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            } catch (expected: IllegalStateException) {
                failure.set(expected)
            } finally {
                screen.setContentView(View(screen))
            }
        }

        val thrown = failure.get()
        assertNotNull("Expected double-attach IllegalStateException", thrown)
        assertTrue(thrown?.message.orEmpty().contains("already attached"))
    }

    @Test
    fun detachAndReattachSucceedsAcrossHosts() {
        val controller = ParchmentListController(ShelfStateStore())
        val firstRows = CollectionRows(1_000L)
        val secondRows = CollectionRows(2_000L)
        val stage = mutableStateOf(HostStage(HostSlot.FIRST))

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val current = stage.value
                when (current.slot) {
                    HostSlot.FIRST -> ParchmentList(1L, firstRows, controller)
                    HostSlot.DETACHED -> Unit
                    HostSlot.SECOND -> ParchmentList(2L, secondRows, controller)
                }
                SideEffect(current.committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }

        val firstView = awaitList(stage.value)
        assertTrue(controller.isAttached)

        val detached = HostStage(HostSlot.DETACHED)
        stage.value = detached
        assertTrue("Detached stage committed", detached.committed.await(8, TimeUnit.SECONDS))
        assertFalse(controller.isAttached)
        assertEquals(0, controller.scrollByPixels(40))

        val reattached = HostStage(HostSlot.SECOND)
        stage.value = reattached
        val secondView = awaitList(reattached)
        assertNotSame(firstView, secondView)
        assertTrue(controller.isAttached)

        activity.scenario.onActivity { controller.scrollToPosition(8) }
        val moved = awaitCondition(secondView) { it.viewportState.firstVisiblePosition >= 8 }
        assertTrue("Reattached host scrolled to position 8", moved)
    }

    @Test
    fun staleDetachDuringSameFrameHandoffDoesNotClearSuccessor() {
        val controllerA = ParchmentListController(ShelfStateStore())
        val controllerB = ParchmentListController(ShelfStateStore())
        val rowsA = CollectionRows(1_000L)
        val rowsB = CollectionRows(2_000L)
        val handoff = mutableStateOf(HandoffState(controllerA, showSecond = false))

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val current = handoff.value
                Column(Modifier.fillMaxSize()) {
                    ParchmentList(1L, rowsA, current.firstController, Modifier.fillMaxWidth().weight(1f))
                    if (current.showSecond) {
                        ParchmentList(2L, rowsB, controllerA, Modifier.fillMaxWidth().weight(1f))
                    }
                }
                SideEffect(current.committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }

        assertTrue("Initial host committed", handoff.value.committed.await(8, TimeUnit.SECONDS))
        val initialLists = awaitLists(expectedCount = 1)
        assertTrue(controllerA.isAttached)
        assertFalse(controllerB.isAttached)

        val next = HandoffState(controllerB, showSecond = true)
        handoff.value = next
        assertTrue("Handoff committed", next.committed.await(8, TimeUnit.SECONDS))
        val lists = awaitLists(expectedCount = 2)
        assertNotSame(initialLists[0], lists[1])
        assertTrue("Stale detach must not clear successor", controllerA.isAttached)
        assertTrue(controllerB.isAttached)

        activity.scenario.onActivity {
            controllerA.scrollToPosition(10)
            controllerB.scrollToPosition(5)
        }
        assertTrue(awaitCondition(lists[1]) { it.viewportState.firstVisiblePosition >= 10 })
        assertTrue(awaitCondition(lists[0]) { it.viewportState.firstVisiblePosition in 5..9 })
    }

    @Test
    fun imperativeCommandsDriveAttachedList() {
        val rows = CollectionRows(4_294_967_310L)
        val (controller, list) = mountRememberedList(rows)
        assertTrue(controller.isAttached)

        activity.scenario.onActivity {
            controller.setSnapAlignment(SnapAlignment(0.0, 0.0))
            controller.setFollowTailThreshold(48)
            controller.clearFollowTailThreshold()
            val consumed = controller.scrollByPixels(40)
            assertEquals(40, consumed)
            controller.scrollToPosition(12)
        }
        assertTrue(awaitCondition(list) { it.viewportState.firstVisiblePosition == 12 })

        activity.scenario.onActivity { controller.scrollToPositionWithOffset(15, 20) }
        assertTrue(
            awaitCondition(list) {
                val viewport = it.viewportState
                viewport.firstVisiblePosition <= 15 && viewport.lastVisiblePosition >= 15
            },
        )

        activity.scenario.onActivity { controller.selectPosition(18) }
        assertTrue(awaitCondition(list) { it.selectedItemId == rows.getItemId(18) })
    }

    @Test
    fun suspendingSmoothScrollsAndStopScrollReportOutcomes() {
        val rows = CollectionRows(4_294_967_310L)
        val (controller, _) = mountRememberedList(rows)
        assertTrue(controller.isAttached)

        val positionOutcome = runBlocking { controller.smoothScrollToPosition(22) }
        assertEquals(Outcome.COMPLETED, positionOutcome)

        val itemOutcome =
            runBlocking {
                controller.smoothScrollToItemId(rows.getItemId(4), SnapAlignment(0.0, 0.0))
            }
        assertEquals(Outcome.COMPLETED, itemOutcome)

        val missingOutcome =
            runBlocking {
                controller.smoothScrollToItemId(-999L, SnapAlignment(0.0, 0.0))
            }
        assertNull(missingOutcome)

        val interrupted =
            runBlocking {
                val started = CompletableDeferred<Unit>()
                val seek =
                    async(Dispatchers.Main.immediate) {
                        started.complete(Unit)
                        controller.smoothScrollToPosition(30)
                    }
                started.await()
                activity.scenario.onActivity { controller.stopScroll() }
                seek.await()
            }
        assertEquals(Outcome.INTERRUPTED, interrupted)

        val cancelledWait =
            runBlocking {
                val job =
                    async(Dispatchers.Main.immediate) {
                        controller.smoothScrollToPosition(28)
                    }
                job.cancel(CancellationException("stop waiting"))
                job.isCancelled
            }
        assertTrue(cancelledWait)
        activity.scenario.onActivity { controller.stopScroll() }
    }

    private fun mountRememberedList(rows: CollectionRows): Pair<ParchmentListController, ListView<*>> {
        var captured: ParchmentListController? = null
        val committed = CountDownLatch(1)
        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val controller = rememberParchmentListController()
                captured = controller
                ParchmentList(1L, rows, controller)
                SideEffect(committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }
        assertTrue("Host committed", committed.await(8, TimeUnit.SECONDS))
        return requireNotNull(captured) to awaitLists(expectedCount = 1).single()
    }

    private fun awaitList(stage: HostStage): ListView<*> {
        assertTrue("Stage ${stage.slot} committed", stage.committed.await(8, TimeUnit.SECONDS))
        return awaitLists(expectedCount = 1).single()
    }

    private fun awaitLists(expectedCount: Int): List<ListView<*>> {
        val ready = CountDownLatch(1)
        var found: List<ListView<*>> = emptyList()
        activity.scenario.onActivity { screen ->
            val root = screen.findViewById<ViewGroup>(android.R.id.content)
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val lists = collectLists(root)
                        val allReady =
                            lists.size == expectedCount &&
                                lists.all { it.isNotEmpty() && !it.isLayoutRequested }
                        if (allReady) {
                            root.viewTreeObserver.removeOnPreDrawListener(this)
                            found = lists
                            ready.countDown()
                        } else {
                            root.postInvalidateOnAnimation()
                        }
                        return true
                    }
                }
            root.viewTreeObserver.addOnPreDrawListener(watcher)
            root.invalidate()
        }
        assertTrue("Expected $expectedCount laid out lists", ready.await(8, TimeUnit.SECONDS))
        return found
    }

    private fun awaitCondition(
        list: ListView<*>,
        predicate: (ListView<*>) -> Boolean,
    ): Boolean {
        val matched = CountDownLatch(1)
        activity.scenario.onActivity {
            if (predicate(list) && !list.isLayoutRequested) {
                matched.countDown()
                return@onActivity
            }
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (predicate(list) && !list.isLayoutRequested) {
                            list.viewTreeObserver.removeOnPreDrawListener(this)
                            matched.countDown()
                        } else {
                            list.postInvalidateOnAnimation()
                        }
                        return true
                    }
                }
            list.viewTreeObserver.addOnPreDrawListener(watcher)
            list.invalidate()
        }
        return matched.await(8, TimeUnit.SECONDS)
    }

    private fun collectLists(root: ViewGroup): List<ListView<*>> {
        val found = mutableListOf<ListView<*>>()
        val queue = ArrayDeque<ViewGroup>()
        queue.addLast(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (index in 0 until current.childCount) {
                val child = current.getChildAt(index)
                if (child is ListView<*> && child.id == R.id.parchment_compose_list) {
                    found.add(child)
                } else if (child is ViewGroup) {
                    queue.addLast(child)
                }
            }
        }
        return found
    }

    private enum class HostSlot {
        FIRST,
        DETACHED,
        SECOND,
    }

    private class HostStage(
        val slot: HostSlot,
    ) {
        val committed = CountDownLatch(1)
    }

    private class HandoffState(
        val firstController: ParchmentListController,
        val showSecond: Boolean,
    ) {
        val committed = CountDownLatch(1)
    }
}
