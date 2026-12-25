// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario.ActivityAction
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.gridview.GridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class FixedGridTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val rows = CollectionRows(4_294_967_300L)
    private val model = mutableStateOf(Page(rows, 2))

    @Test
    fun recomposingTheColumnsReflowsRowsAndTheirAccessibilityNodes() {
        activity.scenario.onActivity(::install)
        val original = frame()
        val wider = show(Page(rows, 3))
        assertSame(original.grid, wider.grid)
        val returned = show(Page(rows, 2))
        assertSame(wider.grid, returned.grid)
        assertEquals(original.observers, returned.observers)
    }

    @Test
    fun replacingAndRemovingTheGridLeavesNoObservers() {
        activity.scenario.onActivity(::install)
        val first = frame()
        assertTrue(first.observers > 0)
        val next = CollectionRows(2000L)
        val rebound = show(Page(next, 3))
        assertSame(first.grid, rebound.grid)
        assertEquals(0, rows.observers)
        assertEquals(first.observers, rebound.observers)
        activity.scenario.onActivity(rebound::remove)
    }

    private fun install(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.setContent {
            val state = rememberShelfStateStore()
            val page = model.value
            ParchmentGrid(1L, page.rows, page.columns, state)
            SideEffect(page.committed::countDown)
        }
        screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
    }

    private fun show(page: Page): Page {
        model.value = page
        return frame()
    }

    private fun frame(): Page {
        val page = model.value
        assertTrue("Grid committed", page.committed.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(page)
        assertTrue("Grid drew ${page.columns} columns", page.drawn.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(page::verify)
        return page
    }

    private class Page(
        val rows: CollectionRows,
        val columns: Int,
    ) : ActivityAction<ShelfConsumerActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val committed = CountDownLatch(1)
        val drawn = CountDownLatch(1)
        lateinit var grid: GridView<*>
        var observers = 0

        override fun perform(activity: ShelfConsumerActivity) {
            grid = activity.findViewById(R.id.parchment_compose_grid)
            grid.viewTreeObserver.addOnPreDrawListener(this)
            grid.invalidate()
        }

        override fun onPreDraw(): Boolean {
            if (grid.isLayoutRequested || grid.childCount <= columns) return true
            grid.viewTreeObserver.removeOnPreDrawListener(this)
            drawn.countDown()
            return true
        }

        fun verify(activity: ShelfConsumerActivity) {
            assertSame(grid, activity.findViewById<View>(R.id.parchment_compose_grid))
            assertSame(rows, grid.adapter)
            assertEquals(columns, grid.resolvedLaneCount)
            val collection = requireNotNull(grid.createAccessibilityNodeInfo().collectionInfo)
            assertEquals(columns, collection.columnCount)
            assertEquals((rows.count + columns - 1) / columns, collection.rowCount)
            observers = rows.observers
            for (position in 0..columns) verifyTile(position)
        }

        private fun verifyTile(position: Int) {
            val tile = grid.getChildAt(position)
            assertEquals(position, grid.getPositionForView(tile))
            assertEquals(240 / columns, tile.width)
            val column = position % columns
            val row = position / columns
            assertEquals(column * tile.width, tile.left)
            assertEquals(row * tile.height, tile.top)
            val info = requireNotNull(tile.createAccessibilityNodeInfo().collectionItemInfo)
            assertEquals(column, info.columnIndex)
            assertEquals(row, info.rowIndex)
        }

        fun remove(activity: ShelfConsumerActivity) {
            activity.setContentView(View(activity))
            assertNull(grid.adapter)
            assertEquals(0, rows.observers)
        }
    }
}
