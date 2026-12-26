// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class HostViewportStateTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun detachedViewportStartsEmptyAndResetsOnDetach() {
        val controller = ParchmentListController(ShelfStateStore())
        assertEmptyViewport(controller)

        val rows = CollectionRows(4_294_967_310L)
        val mounted = mutableStateOf(MountState(attached = true))

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val current = mounted.value
                if (current.attached) {
                    ParchmentList(1L, rows, controller)
                }
                SideEffect(current.committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }

        assertTrue("Initial host committed", mounted.value.committed.await(8, TimeUnit.SECONDS))
        val list = awaitReadyList()
        assertTrue(awaitViewport(list) { controller.itemCount == rows.count && controller.firstVisiblePosition == 0 })
        assertTrue(controller.lastVisiblePosition > 0)
        assertEquals(list.viewportState, controller.viewport)
        assertEquals(ScrollState.idle, controller.scrollState)

        val detached = MountState(attached = false)
        mounted.value = detached
        assertTrue("Detached host committed", detached.committed.await(8, TimeUnit.SECONDS))
        assertFalse(controller.isAttached)
        assertEmptyViewport(controller)
    }

    @Test
    fun viewportSnapshotTracksScrollChangesAndReattachesCleanly() {
        val controller = ParchmentListController(ShelfStateStore())
        val firstRows = CollectionRows(1_000L)
        val secondRows = CollectionRows(2_000L)
        val slot = mutableStateOf(SlotState(1))

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val current = slot.value
                when (current.index) {
                    1 -> ParchmentList(1L, firstRows, controller)
                    2 -> ParchmentList(2L, secondRows, controller)
                    else -> Unit
                }
                SideEffect(current.committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }

        assertTrue("First slot committed", slot.value.committed.await(8, TimeUnit.SECONDS))
        val firstList = awaitReadyList()
        assertTrue(awaitViewport(firstList) { controller.itemCount == firstRows.count })
        verifyScrollTracking(controller, firstList)

        val emptySlot = SlotState(0)
        slot.value = emptySlot
        assertTrue("Empty slot committed", emptySlot.committed.await(8, TimeUnit.SECONDS))
        assertEmptyViewport(controller)

        val secondSlot = SlotState(2)
        slot.value = secondSlot
        assertTrue("Second slot committed", secondSlot.committed.await(8, TimeUnit.SECONDS))
        val secondList = awaitReadyList()
        assertTrue(
            awaitViewport(secondList) {
                controller.itemCount == secondRows.count && controller.firstVisiblePosition == 0
            },
        )
        assertEquals(secondList.viewportState, controller.viewport)
    }

    private fun verifyScrollTracking(
        controller: ParchmentListController,
        list: ListView<*>,
    ) {
        activity.scenario.onActivity { assertEquals(17, controller.scrollByPixels(17)) }
        assertTrue(
            awaitViewport(list) {
                controller.firstVisiblePosition == 0 &&
                    controller.firstVisibleEdgePx == -17 &&
                    controller.scrollOffsetPx == 17L
            },
        )
        assertEquals(list.viewportState, controller.viewport)

        activity.scenario.onActivity {
            val distance = 2 * list.getChildAt(0).height
            assertEquals(distance, controller.scrollByPixels(distance))
        }
        assertTrue(
            awaitViewport(list) {
                controller.firstVisiblePosition == 2 &&
                    controller.firstVisibleEdgePx == -17 &&
                    controller.scrollOffsetPx == list.viewportState.scrollOffsetPixels
            },
        )
        assertEquals(list.viewportState, controller.viewport)

        activity.scenario.onActivity { controller.scrollToPosition(12) }
        assertTrue(
            awaitViewport(list) {
                controller.firstVisiblePosition == 12 && controller.lastVisiblePosition >= 12
            },
        )
    }

    @Test
    fun viewportChangesRecomposeOnlyViewportReadersAndNotHostOrUnrelatedSiblings() {
        val controller = ParchmentListController(ShelfStateStore())
        val rows = CollectionRows(4_294_967_310L)
        val unrelatedTick = mutableIntStateOf(0)
        val hostRecompositions = AtomicInteger(0)
        val unrelatedRecompositions = AtomicInteger(0)
        val badgeRecompositions = AtomicInteger(0)
        val observedPosition = AtomicInteger(-1)
        val observedOffset = AtomicReference(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET)
        val observedTick = AtomicInteger(-1)

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                Column {
                    HostWrapper(1L, rows, controller, hostRecompositions)
                    UnrelatedSibling(unrelatedTick, unrelatedRecompositions, observedTick)
                    ViewportBadge(controller, badgeRecompositions, observedPosition, observedOffset)
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }

        val list = awaitReadyList()
        assertTrue(
            awaitViewport(list) {
                controller.itemCount == rows.count && observedPosition.get() == 0
            },
        )
        val baselineHost = hostRecompositions.get()
        val baselineUnrelated = unrelatedRecompositions.get()
        val baselineBadge = badgeRecompositions.get()

        activity.scenario.onActivity { controller.scrollToPosition(10) }
        assertTrue(awaitViewport(list) { observedPosition.get() == 10 })

        activity.scenario.onActivity { assertEquals(25, controller.scrollByPixels(25)) }
        assertTrue(awaitViewport(list) { observedOffset.get() == list.viewportState.scrollOffsetPixels })

        assertTrue("Viewport reader recomposed", badgeRecompositions.get() > baselineBadge)
        assertEquals("Host did not recompose on viewport updates", baselineHost, hostRecompositions.get())
        assertEquals(
            "Unrelated sibling did not recompose on viewport updates",
            baselineUnrelated,
            unrelatedRecompositions.get(),
        )

        unrelatedTick.intValue++
        assertTrue(awaitViewport(list) { observedTick.get() == 1 })
        assertEquals(baselineUnrelated + 1, unrelatedRecompositions.get())
        assertEquals("Host did not recompose on unrelated state", baselineHost, hostRecompositions.get())
    }

    private fun assertEmptyViewport(controller: ParchmentHostController) {
        assertEquals(ViewportState.EMPTY, controller.viewport)
        assertEquals(-1, controller.firstVisiblePosition)
        assertEquals(-1, controller.lastVisiblePosition)
        assertEquals(0, controller.firstVisibleEdgePx)
        assertEquals(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET, controller.scrollOffsetPx)
        assertEquals(0, controller.itemCount)
        assertEquals(ScrollState.idle, controller.scrollState)
    }

    private fun awaitReadyList(): ListView<*> {
        val ready = CountDownLatch(1)
        var target: ListView<*>? = null
        activity.scenario.onActivity { screen ->
            val root = screen.findViewById<ViewGroup>(android.R.id.content)
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val candidate = screen.findViewById<ListView<*>>(R.id.parchment_compose_list)
                        if (candidate != null && candidate.isNotEmpty() && !candidate.isLayoutRequested) {
                            root.viewTreeObserver.removeOnPreDrawListener(this)
                            target = candidate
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
        assertTrue("List laid out", ready.await(8, TimeUnit.SECONDS))
        return requireNotNull(target)
    }

    private fun awaitViewport(
        list: ListView<*>,
        predicate: () -> Boolean,
    ): Boolean {
        val matched = CountDownLatch(1)
        activity.scenario.onActivity {
            if (predicate() && !list.isLayoutRequested) {
                matched.countDown()
                return@onActivity
            }
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (predicate() && !list.isLayoutRequested) {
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

    private class MountState(
        val attached: Boolean,
    ) {
        val committed = CountDownLatch(1)
    }

    private class SlotState(
        val index: Int,
    ) {
        val committed = CountDownLatch(1)
    }
}

@Composable
private fun HostWrapper(
    listId: Long,
    rows: CollectionRows,
    controller: ParchmentListController,
    recompositions: AtomicInteger,
) {
    SideEffect { recompositions.incrementAndGet() }
    ParchmentList(listId, rows, controller, Modifier.size(240.dp, 240.dp))
}

@Composable
private fun UnrelatedSibling(
    tick: IntState,
    recompositions: AtomicInteger,
    observedTick: AtomicInteger,
) {
    val current = tick.intValue
    SideEffect {
        recompositions.incrementAndGet()
        observedTick.set(current)
    }
}

@Composable
private fun ViewportBadge(
    controller: ParchmentHostController,
    recompositions: AtomicInteger,
    observedPosition: AtomicInteger,
    observedOffset: AtomicReference<Long>,
) {
    val first = controller.firstVisiblePosition
    val offset = controller.scrollOffsetPx
    SideEffect {
        recompositions.incrementAndGet()
        observedPosition.set(first)
        observedOffset.set(offset)
    }
}
