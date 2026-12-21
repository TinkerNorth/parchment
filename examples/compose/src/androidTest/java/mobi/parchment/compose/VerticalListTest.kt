// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.database.DataSetObserver
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntOffset
import androidx.test.core.app.ActivityScenario.ActivityAction
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class VerticalListTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val prints = Rows(4_294_967_310L)
    private val model = mutableStateOf(Screen(1L, prints, "original"))

    @Test
    fun recomposingTheModifierPreservesTheAdapterAndVisibleRow() {
        activity.scenario.onActivity(::install)
        val before = frame()
        val after = show(Screen(1L, prints, "changed", 7))
        assertSame(before.list, after.list)
        assertEquals(before.top + 7, after.top)
        assertSame(before.firstRow, after.firstRow)
        assertEquals(before.binds, after.binds)
    }

    @Test
    fun replacingTheAdapterForTheSameListRestoresHistoryAndDropsTheOldObserver() {
        activity.scenario.onActivity(::install)
        val initial = frame()
        assertTrue(initial.observers > 0)
        activity.scenario.onActivity(::select)
        val selected = prints.getItemId(22)
        val reading = frame(selected)
        val replacement = Rows(prints.getItemId(0))
        val rebound = show(Screen(1L, replacement, "replacement"), selected)
        assertSame(reading.list, rebound.list)
        assertEquals(0, prints.observers)
        assertEquals(initial.observers, rebound.observers)
        assertEquals(reading.leadingEdge, rebound.leadingEdge)
    }

    @Test
    fun switchingListsKeepsEachSelectionAndRemovalClearsTheAdapter() {
        activity.scenario.onActivity(::install)
        val first = frame()
        assertEquals(0, first.leadingEdge)
        activity.scenario.onActivity(::select)
        val reading = frame(prints.getItemId(22))
        assertEquals(-17, reading.leadingEdge)
        val others = Rows(2000L)
        val second = show(Screen(2L, others, "second"))
        assertSame(first.list, second.list)
        assertNotEquals(prints.getItemId(22), second.selection)
        val restored = show(Screen(1L, prints, "return"), prints.getItemId(22))
        assertSame(first.list, restored.list)
        assertEquals(reading.leadingEdge, restored.leadingEdge)
        activity.scenario.onActivity(restored::remove)
    }

    private fun install(activity: ShelfConsumerActivity) {
        val host = ComposeView(activity)
        host.setContent {
            val store = rememberShelfStateStore()
            val page = model.value
            ParchmentList(page.id, page.rows, store, Modifier.offset { IntOffset(0, page.shift) })
            SideEffect(page.committed::countDown)
        }
        activity.setContentView(host, ViewGroup.LayoutParams(240, 320))
    }

    private fun select(activity: ShelfConsumerActivity) {
        val list = listIn(activity)
        val distance = 21 * list.getChildAt(0).height + 17
        assertEquals(distance, list.scrollByPixels(distance))
        list.setSelection(22)
    }

    private fun show(
        page: Screen,
        selected: Long? = null,
    ): Frame {
        model.value = page
        return frame(selected)
    }

    private fun frame(selected: Long? = null): Frame {
        val page = model.value
        assertTrue("List composable committed", page.committed.await(8, TimeUnit.SECONDS))
        val frame = Frame(page.rows, selected)
        activity.scenario.onActivity(frame)
        val drawn = frame.drawn.await(8, TimeUnit.SECONDS)
        assertTrue("Expected ${page.label} with selection $selected. Last pre-draw ${frame.observed}", drawn)
        frame.verifyGeometry()
        return frame
    }

    private class Screen(
        val id: Long,
        val rows: Rows,
        val label: String,
        val shift: Int = 0,
    ) {
        val committed = CountDownLatch(1)
    }

    private class Frame(
        private val rows: Rows,
        private val selected: Long?,
    ) : ActivityAction<ShelfConsumerActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val drawn = CountDownLatch(1)

        @Volatile var observed = "none"
        lateinit var list: ListView<*>
        lateinit var firstRow: View
        private var vertical = false
        private var horizontalOffset = 0
        private var gap = 0
        var binds = 0
        var observers = 0
        var top = 0
        var leadingEdge = 0
        var selection = -1L

        override fun perform(activity: ShelfConsumerActivity) {
            list = listIn(activity)
            list.viewTreeObserver.addOnPreDrawListener(this)
            list.invalidate()
        }

        override fun onPreDraw(): Boolean {
            val matched = list.adapter === rows
            selection = list.selectedItemId
            observed = "matched adapter=$matched, rows=${list.childCount}, selection=$selection"
            val ready = matched && list.childCount >= 2 && !list.isLayoutRequested
            if (!ready || (selected != null && selection != selected)) return true
            list.viewTreeObserver.removeOnPreDrawListener(this)
            val location = IntArray(2)
            list.getLocationInWindow(location)
            top = location[1]
            firstRow = list.getChildAt(0)
            val next = list.getChildAt(1)
            val viewport = list.viewportState
            vertical = viewport.isVertical
            leadingEdge = viewport.firstVisibleEdgePixels
            horizontalOffset = next.left - firstRow.left
            gap = next.top - firstRow.bottom
            binds = rows.binds
            observers = rows.observers
            drawn.countDown()
            return true
        }

        fun verifyGeometry() {
            assertTrue(vertical)
            assertEquals(0, horizontalOffset)
            assertEquals(0, gap)
        }

        fun remove(activity: ShelfConsumerActivity) {
            activity.setContentView(View(activity))
            assertNull(list.adapter)
            assertEquals(0, rows.observers)
        }
    }

    private class Rows(
        private val start: Long,
    ) : BaseAdapter() {
        var binds = 0

        var observers = 0

        override fun registerDataSetObserver(observer: DataSetObserver) {
            super.registerDataSetObserver(observer)
            observers++
        }

        override fun unregisterDataSetObserver(observer: DataSetObserver) {
            super.unregisterDataSetObserver(observer)
            observers--
        }

        override fun getCount() = 40

        override fun hasStableIds() = true

        override fun getItemId(position: Int) = start + position

        override fun getItem(position: Int) = getItemId(position)

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            binds++
            val row = convertView as? TextView ?: TextView(parent.context)
            row.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80)
            row.text = String.format(Locale.getDefault(), "%d", getItemId(position))
            return row
        }
    }
}

private fun listIn(activity: ShelfConsumerActivity): ListView<*> = activity.findViewById(R.id.parchment_compose_list)
