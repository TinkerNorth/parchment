// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.ReusableContentHost
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.children
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class ComposeLifecycleHardeningTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun composeRowUnboundTearsDownSubtreeRebindsAfterReleaseAndDisposesOnContextSwap() =
        onMainScreen { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            val row = ParchmentComposeRow(screen)
            row.setComposeViewContext(ComposeViewContext(parent))

            var compositions = 0
            var disposals = 0
            var renderedKey = -1L
            val firstContent: @Composable () -> Unit = {
                DisposableEffect(Unit) { onDispose { disposals++ } }
                SideEffect {
                    compositions++
                    renderedKey = 1L
                }
            }

            row.bindContent(1L, firstContent)
            awaitFrame()
            assertTrue(row.hasComposition)
            assertEquals(1L, renderedKey)
            val compositionsAfterFirst = compositions

            row.bindContent(1L, firstContent)
            awaitFrame()
            assertEquals("Identical rebind must not invalidate snapshot", compositionsAfterFirst, compositions)

            row.onRowUnbound()
            awaitFrame()
            assertTrue("onRowUnbound keeps outer composition warm", row.hasComposition)
            assertEquals("onRowUnbound disposes item subtree", 1, disposals)

            row.onRowReleased()
            assertFalse("onRowReleased disposes composition", row.hasComposition)

            parent.addView(row, 160, 160)
            try {
                row.bindContent(2L) {
                    DisposableEffect(Unit) { onDispose { disposals++ } }
                    SideEffect { renderedKey = 2L }
                }
                awaitFrame()
                assertTrue("Rebinding released attached row must recreate composition", row.hasComposition)
                assertEquals(2L, renderedKey)

                row.setComposeViewContext(ComposeViewContext(parent))
                awaitFrame()
                assertTrue("Context swap recreates composition on new context", row.hasComposition)
                assertEquals("Context swap disposes prior composition", 2, disposals)
            } finally {
                parent.removeView(row)
                row.onRowReleased()
            }
        }

    @Test
    fun restoreCheckedItemIdsSyncsAppliedMultiSelectAndUnchangedRecompositionShortCircuits() =
        onMainScreen { screen ->
            val rows = CollectionRows(500L)
            val controller = ParchmentListController(ShelfStateStore())
            val callbacks = mutableStateOf(ParchmentItemCallbacks.None)
            val tick = mutableIntStateOf(0)
            val host = ComposeView(screen)
            host.setContent {
                if (tick.intValue >= 0) {
                    ParchmentList(1L, rows, controller, Modifier.fillMaxSize(), callbacks = callbacks.value)
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            val list = awaitReadyList(screen, controller)

            val id1 = rows.getItemId(1)
            val id3 = rows.getItemId(3)
            controller.restoreCheckedItemIds(longArrayOf(id1, id3))
            assertTrue(list.isMultiSelectEnabled)
            assertEquals(listOf(id1, id3), controller.checkedItemIds)

            tick.intValue = 1
            awaitFrame()
            assertTrue("Unchanged callbacks recomposition must short-circuit SideEffect", list.isMultiSelectEnabled)
            assertEquals(listOf(id1, id3), controller.checkedItemIds)

            callbacks.value = ParchmentItemCallbacks(onItemClick = { _, _ -> }, multiSelectEnabled = false)
            awaitFrame()
            assertTrue(
                "Unrelated onItemClick recomposition must preserve restored checked items",
                list.isMultiSelectEnabled,
            )
            assertEquals(listOf(id1, id3), controller.checkedItemIds)

            callbacks.value = ParchmentItemCallbacks(onItemClick = { _, _ -> }, multiSelectEnabled = true)
            awaitFrame()
            assertTrue(list.isMultiSelectEnabled)
            assertEquals(listOf(id1, id3), controller.checkedItemIds)

            callbacks.value = ParchmentItemCallbacks(onItemClick = { _, _ -> }, multiSelectEnabled = false)
            awaitFrame()
            assertFalse("Explicit multiSelectEnabled=false transition disables multi-select", list.isMultiSelectEnabled)
            assertTrue(controller.checkedItemIds.isEmpty())
            screen.setContentView(View(screen))
        }

    @Test
    fun equalReplacementOnNestedListTransfersSelectionEventsAndSurvivesPooling() =
        onMainScreen { screen ->
            val controller = ParchmentListController(ShelfStateStore())
            val first = CollectionRows(100L)
            val second = CollectionRows(200L)
            val old = EqualRows(first)
            val next = EqualRows(second)
            val previousEvents = mutableListOf<List<Long>>()
            val nextEvents = mutableListOf<List<Long>>()
            val previousCallbacks = selectionCallbacks(previousEvents)
            val nextCallbacks = selectionCallbacks(nextEvents)
            val replace = mutableStateOf(false)
            val active = mutableStateOf(true)
            val host = ComposeView(screen)
            host.setContent {
                ReusableContentHost(active.value) {
                    ParchmentList(
                        1L,
                        if (replace.value) next else old,
                        controller,
                        Modifier.fillMaxSize(),
                        if (replace.value) nextCallbacks else previousCallbacks,
                        ParchmentNestedScroll.DRAG_AND_FLING,
                    )
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            val list = awaitReadyList(screen, controller)
            controller.setItemChecked(1, true)
            replace.value = true
            awaitCondition { list.adapter === next && !list.isLayoutRequested }
            assertEquals(0, first.observers)
            assertEquals(1, second.observers)
            assertEquals(listOf(emptyList<Long>()), nextEvents)

            active.value = false
            awaitCondition { !controller.isAttached && list.adapter == null }
            assertEquals(0, second.observers)
            active.value = true
            assertSame(list, awaitReadyList(screen, controller))
            controller.setItemChecked(2, true)
            host.disposeComposition()
            assertEquals(0, second.observers)
            assertEquals(listOf(listOf(101L)), previousEvents)
            assertEquals(listOf(emptyList(), listOf(202L)), nextEvents)
        }

    private fun selectionCallbacks(events: MutableList<List<Long>>) =
        ParchmentItemCallbacks(
            multiSelectEnabled = true,
            onCheckedItemsChanged = { events.add(it.toList()) },
        )

    private class EqualRows(
        rows: CollectionRows,
    ) : Adapter by rows {
        override fun equals(other: Any?): Boolean = other is EqualRows

        override fun hashCode(): Int = EqualRows::class.java.hashCode()
    }

    @Test
    fun detachedHostSmoothScrollReturnsNullImmediatelyWithoutHanging() =
        onMainScreen { screen ->
            val rows = CollectionRows(700L)
            val controller = ParchmentListController(ShelfStateStore())
            val container = FrameLayout(screen)
            val host = ComposeView(screen)
            host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            host.setContent { ParchmentList(1L, rows, controller, Modifier.fillMaxSize()) }
            container.addView(host, ViewGroup.LayoutParams(240, 320))
            screen.setContentView(container, ViewGroup.LayoutParams(240, 320))
            val list = awaitReadyList(screen, controller)

            container.removeView(host)
            assertTrue("Controller remains attached while view is detached", controller.isAttached)
            assertFalse(list.isAttachedToWindow)
            assertNull(controller.smoothScrollToPosition(20))
            assertNull(controller.smoothScrollToItemId(rows.getItemId(20)))
            host.disposeComposition()
            screen.setContentView(View(screen))
        }

    @Test
    fun gridMinLaneSizeSurvivesAdapterAndIdUpdatesAndResetsOnClearOrColumnChange() =
        onMainScreen { screen ->
            val firstRows = CollectionRows(1_000L)
            val secondRows = CollectionRows(2_000L)
            val adapter = mutableStateOf(firstRows)
            val gridId = mutableLongStateOf(1L)
            val columns = mutableIntStateOf(2)
            val controller = ParchmentGridController(ShelfStateStore())
            val host = ComposeView(screen)
            host.setContent {
                ParchmentGrid(gridId.longValue, adapter.value, columns.intValue, controller, Modifier.fillMaxSize())
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            awaitCondition { controller.isAttached && controller.resolvedLaneCount == 2 }

            controller.minLaneSizePx = 60
            awaitCondition { controller.resolvedLaneCount == 4 }

            adapter.value = secondRows
            gridId.longValue = 2L
            awaitFrame()
            awaitCondition {
                val grid = screen.findFirstHostView<GridView<*>>()
                grid != null && grid.adapter === secondRows && !grid.isLayoutRequested
            }
            assertEquals("minLaneSize must survive adapter and gridId updates", 4, controller.resolvedLaneCount)

            controller.minLaneSizePx = null
            awaitCondition { controller.resolvedLaneCount == 2 }

            controller.minLaneSizePx = 60
            awaitCondition { controller.resolvedLaneCount == 4 }
            columns.intValue = 3
            awaitCondition { controller.resolvedLaneCount == 3 }
            screen.setContentView(View(screen))
        }

    @Test
    fun onResetClearsGridConfigAndControllerPersistsSettingsAcrossReattach() =
        onMainScreen { screen ->
            val rows = CollectionRows(3_000L)
            val customSpec = WorkingRangeSpec.Builder().preloadLeadingScreens(1.5f).build()
            val configured = configuredGridController(customSpec)
            val fresh = ParchmentGridController(ShelfStateStore())
            val reuseKey = mutableIntStateOf(0)
            val activeController = mutableStateOf(configured)
            mountReusableGrid(screen, rows, reuseKey, activeController)

            awaitCondition { configured.isAttached && configured.resolvedLaneCount == 4 }
            val pooledGrid = requireNotNull(screen.findFirstHostView<GridView<*>>())
            awaitCondition { pooledGrid.isNotEmpty() && !pooledGrid.isLayoutRequested }
            assertEquals(customSpec, pooledGrid.workingRangeSpec)
            assertEquals(120, pooledGrid.getChildAt(0).width)
            assertGridSnapFromStart(pooledGrid, configured, expectedTop = 120)

            activeController.value = fresh
            reuseKey.intValue = 1
            awaitGridLanes(fresh, pooledGrid, expectedLanes = 2)
            assertSame(pooledGrid, screen.findFirstHostView<GridView<*>>())
            assertEquals(WorkingRangeSpec.DEFAULT, pooledGrid.workingRangeSpec)
            assertEquals(120, pooledGrid.getChildAt(0).width)
            assertEquals(120, pooledGrid.getChildAt(1).left)
            assertEquals(0, pooledGrid.getChildAt(1).top)
            assertGridSnapFromStart(pooledGrid, fresh, expectedTop = 240)

            activeController.value = configured
            reuseKey.intValue = 2
            awaitGridLanes(configured, pooledGrid, expectedLanes = 4)
            assertSame(pooledGrid, screen.findFirstHostView<GridView<*>>())
            assertEquals(customSpec, pooledGrid.workingRangeSpec)
            assertEquals(120, pooledGrid.getChildAt(0).width)
            assertGridSnapFromStart(pooledGrid, configured, expectedTop = 120)
            screen.setContentView(View(screen))
        }

    private suspend fun assertGridSnapFromStart(
        grid: GridView<*>,
        controller: ParchmentGridController,
        expectedTop: Int,
    ) {
        // From the first page, onScreen reveals the target at the bottom edge.
        val itemId = grid.getItemIdAtPosition(12)
        assertTrue(controller.lastVisiblePosition < 12)
        assertEquals(Outcome.COMPLETED, controller.smoothScrollToItemId(itemId))
        assertEquals(expectedTop, grid.rowForId(itemId).top)
    }

    private fun configuredGridController(spec: WorkingRangeSpec): ParchmentGridController =
        ParchmentGridController(ShelfStateStore()).apply {
            minLaneSizePx = 60
            spanSizeLookup = TwoSpanLookup()
            snapAlignment = SnapAlignment.CENTER
            prefetchConfig = ParchmentHostPrefetchConfig(itemPrefetchCount = 1, workingRangeSpec = spec)
        }

    private fun mountReusableGrid(
        screen: ShelfConsumerActivity,
        rows: CollectionRows,
        reuseKey: MutableIntState,
        activeController: MutableState<ParchmentGridController>,
    ) {
        val host = ComposeView(screen)
        host.setContent {
            ReusableContent(reuseKey.intValue) {
                ParchmentGrid(
                    gridId = reuseKey.intValue.toLong() + 1L,
                    adapter = rows,
                    columns = 2,
                    controller = activeController.value,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
    }

    private suspend fun awaitGridLanes(
        controller: ParchmentGridController,
        grid: GridView<*>,
        expectedLanes: Int,
    ) {
        awaitCondition {
            controller.isAttached &&
                controller.resolvedLaneCount == expectedLanes &&
                grid.isNotEmpty() &&
                !grid.isLayoutRequested
        }
    }

    @Test
    fun listControllerPersistsFollowTailAndSnapAcrossDetachAndOnResetClearsView() =
        onMainScreen { screen ->
            val rows = AppendableRows(initialCount = 10)
            val customSpec = WorkingRangeSpec.Builder().preloadLeadingScreens(1.5f).build()
            val configured = ParchmentListController(ShelfStateStore())
            configured.followTailThresholdPx = 48
            configured.snapAlignment = SnapAlignment.CENTER
            configured.prefetchConfig =
                ParchmentHostPrefetchConfig(itemPrefetchCount = 1, workingRangeSpec = customSpec)
            val fresh = ParchmentListController(ShelfStateStore())

            val reuseKey = mutableIntStateOf(0)
            val activeController = mutableStateOf(configured)
            val host = ComposeView(screen)
            host.setContent {
                ReusableContent(reuseKey.intValue) {
                    ParchmentList(
                        listId = reuseKey.intValue.toLong() + 1L,
                        adapter = rows,
                        controller = activeController.value,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
            val pooledList = awaitReadyList(screen, configured)
            assertEquals(customSpec, pooledList.workingRangeSpec)

            assertTrue(configured.scrollByPixels(10_000) >= 0)
            awaitCondition { configured.lastVisiblePosition == 9 }
            rows.append(2)
            awaitCondition { configured.lastVisiblePosition == 11 }
            assertSnapFromTail(pooledList, configured, expectedTop = 120)

            activeController.value = fresh
            reuseKey.intValue = 1
            assertSame(pooledList, awaitReadyList(screen, fresh))
            assertEquals(WorkingRangeSpec.DEFAULT, pooledList.workingRangeSpec)
            assertTrue(fresh.scrollByPixels(10_000) >= 0)
            awaitCondition { fresh.lastVisiblePosition == 11 }
            rows.append(2)
            awaitFrame()
            awaitCondition { !pooledList.isLayoutRequested }
            assertEquals("onReset must clear followTailThreshold on pooled list", 11, fresh.lastVisiblePosition)
            assertSnapFromTail(pooledList, fresh, expectedTop = 0)

            activeController.value = configured
            reuseKey.intValue = 2
            assertSame(pooledList, awaitReadyList(screen, configured))
            assertEquals(customSpec, pooledList.workingRangeSpec)
            assertTrue(configured.scrollByPixels(10_000) >= 0)
            awaitCondition { configured.lastVisiblePosition == 13 }
            rows.append(2)
            awaitCondition { configured.lastVisiblePosition == 15 }
            assertSnapFromTail(pooledList, configured, expectedTop = 120)
            screen.setContentView(View(screen))
        }

    private suspend fun assertSnapFromTail(
        list: ListView<*>,
        controller: ParchmentListController,
        expectedTop: Int,
    ) {
        // From the tail, onScreen reveals the target at the top edge.
        // CENTER puts the 80 px row in the middle of the 320 px viewport.
        val itemId = list.getItemIdAtPosition(5)
        assertTrue(controller.firstVisiblePosition > 5)
        assertEquals(Outcome.COMPLETED, controller.smoothScrollToItemId(itemId))
        assertEquals(expectedTop, list.rowForId(itemId).top)
    }

    private fun AdapterView<*>.rowForId(itemId: Long): View =
        children.single { child ->
            val position = getPositionForView(child)
            getItemIdAtPosition(position) == itemId
        }

    private suspend fun awaitReadyList(
        screen: ShelfConsumerActivity,
        controller: ParchmentListController,
    ): ListView<*> {
        awaitCondition {
            val list = screen.findFirstHostView<ListView<*>>()
            controller.isAttached && list != null && list.isNotEmpty() && !list.isLayoutRequested
        }
        return requireNotNull(screen.findFirstHostView<ListView<*>>())
    }

    private fun onMainScreen(block: suspend (ShelfConsumerActivity) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) {
            withTimeout(10_000L) {
                block(screen)
            }
        }
    }

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(8_000L) {
            while (!predicate()) awaitFrame()
        }
    }

    private class TwoSpanLookup : GridSpanSizeLookup {
        override fun getSpanSize(
            position: Int,
            laneCount: Int,
        ): Int = minOf(2, laneCount)
    }

    private class AppendableRows(
        initialCount: Int,
    ) : IncrementalAdapter() {
        private var size = initialCount

        fun append(extra: Int) {
            val start = size
            size += extra
            notifyItemRangeInserted(start, extra)
        }

        override fun getCount(): Int = size

        override fun hasStableIds(): Boolean = true

        override fun getItem(position: Int): Long = getItemId(position)

        override fun getItemId(position: Int): Long = 1_000L + position

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(240, 80) }
    }
}
