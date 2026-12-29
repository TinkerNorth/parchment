// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class HostCallbacksTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun itemCallbacksValueEqualityAndDetachedSelectionNoOps() {
        val click: (Int, Long) -> Unit = { _, _ -> }
        val longClick: (Int, Long) -> Boolean = { _, _ -> true }
        val checked: (LongArray) -> Unit = { _ -> }
        val first = ParchmentItemCallbacks(click, longClick, multiSelectEnabled = true, checked)
        val same = ParchmentItemCallbacks(click, longClick, multiSelectEnabled = true, checked)
        assertEquals(first, same)
        assertEquals(first.hashCode(), same.hashCode())
        assertNotEquals(first, ParchmentItemCallbacks.None)

        val controller = ParchmentListController(ShelfStateStore())
        assertTrue(controller.checkedItemIds.isEmpty())
        assertFalse(controller.isCheckedItemRestoreRequired)
        assertFalse(controller.isItemChecked(0))
        controller.setItemChecked(0, true)
        controller.restoreCheckedItemIds(longArrayOf(100L))
        controller.clearChoices()
        assertTrue(controller.checkedItemIds.isEmpty())
    }

    @Test
    fun itemClickAndLongClickForwardLatestLambdasWithoutUpdateChurn() {
        val rows = CollectionRows(4_294_967_310L)
        val controller = ParchmentListController(ShelfStateStore())
        val generation = mutableIntStateOf(1)
        val clearCallbacks = mutableStateOf(false)
        val committed = mutableStateOf(CountDownLatch(1))
        val clicks = mutableListOf<String>()
        val longClicks = mutableListOf<String>()

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val gen = generation.intValue
                val callbacks =
                    if (clearCallbacks.value) {
                        ParchmentItemCallbacks.None
                    } else {
                        ParchmentItemCallbacks(
                            onItemClick = { pos, id -> clicks.add("g$gen:$pos:$id") },
                            onItemLongClick = { pos, id ->
                                longClicks.add("g$gen:$pos:$id")
                                true
                            },
                        )
                    }
                ParchmentList(1L, rows, controller, callbacks = callbacks)
                SideEffect(committed.value::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }

        assertTrue("Initial frame committed", committed.value.await(8, TimeUnit.SECONDS))
        val list = awaitReadyList()
        val layouts = AtomicInteger(0)
        val bindsBefore = rows.binds

        activity.scenario.onActivity {
            list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layouts.incrementAndGet() }
            triggerClickAndLongClick(list, rows)
        }
        assertEquals(listOf("g1:1:${rows.getItemId(1)}"), clicks)
        assertEquals(listOf("g1:2:${rows.getItemId(2)}"), longClicks)

        recomposeAndAwait(committed) { generation.intValue = 2 }
        activity.scenario.onActivity { triggerClickAndLongClick(list, rows) }
        assertEquals(0, layouts.get())
        assertEquals(bindsBefore, rows.binds)
        assertEquals(listOf("g1:1:${rows.getItemId(1)}", "g2:1:${rows.getItemId(1)}"), clicks)
        assertEquals(listOf("g1:2:${rows.getItemId(2)}", "g2:2:${rows.getItemId(2)}"), longClicks)

        recomposeAndAwait(committed) { clearCallbacks.value = true }
        activity.scenario.onActivity {
            assertNull(list.onItemClickListener)
            assertNull(list.onItemLongClickListener)
        }
    }

    @Test
    fun multiSelectTracksCheckedItemIdsRestoreClearAndCleansUpOnDetach() {
        val rows = CollectionRows(4_294_967_310L)
        val controller = ParchmentListController(ShelfStateStore())
        val mounted = mutableStateOf(MountFrame(attached = true))
        val observedChanges = mutableListOf<List<Long>>()

        activity.scenario.onActivity { screen ->
            val host = ComposeView(screen)
            host.setContent {
                val frame = mounted.value
                if (frame.attached) {
                    val callbacks =
                        ParchmentItemCallbacks(
                            multiSelectEnabled = true,
                            onCheckedItemsChanged = { ids ->
                                observedChanges.add(ids.toList())
                                if (ids.isNotEmpty()) ids[0] = -1L
                            },
                        )
                    ParchmentList(1L, rows, controller, callbacks = callbacks)
                }
                SideEffect(frame.committed::countDown)
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
        }

        assertTrue("Mounted frame committed", mounted.value.committed.await(8, TimeUnit.SECONDS))
        val list = awaitReadyList()
        activity.scenario.onActivity { verifyMultiSelectOperations(list, rows, controller, observedChanges) }

        val detached = MountFrame(attached = false)
        mounted.value = detached
        assertTrue("Detached frame committed", detached.committed.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity {
            assertFalse(controller.isAttached)
            assertTrue(controller.checkedItemIds.isEmpty())
            assertFalse(controller.isCheckedItemRestoreRequired)
            assertFalse(list.isMultiSelectEnabled)
            assertNull(list.onItemClickListener)
            assertNull(list.onItemLongClickListener)
            assertNull(list.adapter)
        }
    }

    private fun triggerClickAndLongClick(
        list: ListView<*>,
        rows: CollectionRows,
    ) {
        assertTrue(list.performItemClick(list.getChildAt(1), 1, rows.getItemId(1)))
        val longClickListener = requireNotNull(list.onItemLongClickListener)
        assertTrue(longClickListener.onItemLongClick(list, list.getChildAt(2), 2, rows.getItemId(2)))
    }

    private fun recomposeAndAwait(
        committed: MutableState<CountDownLatch>,
        mutate: () -> Unit,
    ) {
        val nextLatch = CountDownLatch(1)
        Snapshot.withMutableSnapshot {
            committed.value = nextLatch
            mutate()
        }
        assertTrue("Recomposition committed", nextLatch.await(8, TimeUnit.SECONDS))
    }

    private fun verifyMultiSelectOperations(
        list: ListView<*>,
        rows: CollectionRows,
        controller: ParchmentListController,
        observedChanges: List<List<Long>>,
    ) {
        val id1 = rows.getItemId(1)
        val id2 = rows.getItemId(2)
        val id3 = rows.getItemId(3)
        val id4 = rows.getItemId(4)
        assertTrue(list.isMultiSelectEnabled)
        controller.setItemChecked(1, true)
        controller.setItemChecked(3, true)
        assertTrue(controller.isItemChecked(1))
        assertTrue(controller.isItemChecked(3))
        assertEquals(listOf(id1, id3), controller.checkedItemIds)
        assertEquals(listOf(listOf(id1), listOf(id1, id3)), observedChanges)

        controller.clearChoices()
        assertFalse(controller.isItemChecked(1))
        assertTrue(controller.checkedItemIds.isEmpty())

        controller.restoreCheckedItemIds(longArrayOf(id2, id4))
        assertTrue(controller.isItemChecked(2))
        assertTrue(controller.isItemChecked(4))
        assertFalse(controller.isCheckedItemRestoreRequired)
        assertEquals(listOf(id2, id4), controller.checkedItemIds)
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

    private class MountFrame(
        val attached: Boolean,
    ) {
        val committed = CountDownLatch(1)
    }
}
