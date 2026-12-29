// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.widget.adapterview.AdapterViewManager
import mobi.parchment.widget.adapterview.Orientation
import mobi.parchment.widget.adapterview.PrefetchShelf
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val ROW_SIZE = 160
private const val ROW_FIRST_ID = 301L
private const val ROW_LAST_ID = 407L
private const val ROW_TIMEOUT_SECONDS = 8L

@RunWith(AndroidJUnit4::class)
class ParchmentComposeRowTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private lateinit var rows: PooledComposeCards
    private lateinit var shelf: ListView<Adapter>
    private val recycler = AdapterViewManager()
    private val exactSize = MeasureSpec.makeMeasureSpec(ROW_SIZE, MeasureSpec.EXACTLY)

    @Test
    fun detachedMeasurementAndReuseKeepOneCompositionAndIsolateRememberedState() {
        lateinit var row: ParchmentComposeRow
        lateinit var content: ComposeView
        activity.scenario.onActivity { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            row = bindDetachedRow(parent)
            content = row.getChildAt(0) as ComposeView
            parent.addView(row)
            assertTrue(content.isAttachedToWindow)
            parent.removeView(row)
            assertFalse(content.isAttachedToWindow)
            recycler.recycle(row)
            assertTrue(row.hasComposition)
            assertEquals(0, rows.keyDisposals)

            val rebound = recycler.getView(parent, 1, exactSize, exactSize) as ParchmentComposeRow
            assertSame(row, rebound)
            assertSame(content, rebound.getChildAt(0))
            parent.addView(rebound)
        }
        assertTrue("Rebound item committed", rows.rebound.await(ROW_TIMEOUT_SECONDS, TimeUnit.SECONDS))
        activity.scenario.onActivity { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            assertEquals("Remembered state must reset for new itemKey", ROW_LAST_ID, content.tag)
            assertEquals(1, rows.keyDisposals)
            parent.removeView(row)
            recycler.recycle(row)
            assertTrue(row.hasComposition)
            recycler.clearRecycledViews()
            assertFalse(row.hasComposition)
            assertEquals(2, rows.keyDisposals)
            recycler.setAdapter(null)
            assertEquals(2, rows.keyDisposals)
        }
    }

    @Test
    fun removingComposeChildReleasesItsCompositionImmediately() {
        activity.scenario.onActivity { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            val row = bindDetachedRow(parent)
            val content = row.getChildAt(0) as ComposeView
            row.removeView(content)
            assertFalse(content.hasComposition)
            assertEquals(1, rows.keyDisposals)
            recycler.setAdapter(null)
        }
    }

    @Test
    fun adapterRemovalDisposesAllPooledAndVisibleComposeRows() {
        activity.scenario.onActivity { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            shelf = ListView(screen, Orientation.horizontal, SnapPosition.onScreen)
            val ids = longArrayOf(ROW_FIRST_ID, 313L, 322L, 344L, 356L, ROW_LAST_ID)
            rows = PooledComposeCards(ComposeViewContext(parent), ids)
            shelf.setItemViewCacheSize(0)
            shelf.setItemPrefetchEnabled(false)
            shelf.adapter = rows
            layoutShelf()
            assertFalse(shelf.isAttachedToWindow)
            parent.addView(shelf, ROW_SIZE, ROW_SIZE)
            layoutShelf()
            for (position in 1 until rows.count) {
                assertEquals(ROW_SIZE, shelf.scrollByPixels(ROW_SIZE))
            }
        }
        assertTrue("Last item committed", rows.rebound.await(ROW_TIMEOUT_SECONDS, TimeUnit.SECONDS))
        activity.scenario.onActivity { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            assertTrue(rows.reused)
            val row = shelf.getChildAt(shelf.childCount - 1) as ParchmentComposeRow
            val card = row.getChildAt(0) as ComposeView
            assertEquals(ROW_LAST_ID, card.tag)
            shelf.adapter = null
            rows.assertAllDisposed()
            parent.removeView(shelf)
            rows.assertAllDisposed()
        }
    }

    @Test
    fun evictedPrefetchRowStaysPooledUntilAdapterRemoval() {
        lateinit var host: PrefetchShelf
        activity.scenario.onActivity { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            host = PrefetchShelf(screen)
            rows = PooledComposeCards(ComposeViewContext(parent))
            host.setItemViewCacheSize(0)
            host.setItemPrefetchEnabled(true)
            host.adapter = rows
            val width = ROW_SIZE - 1
            parent.addView(host, width, ROW_SIZE)
            host.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), exactSize)
            host.layout(0, 0, width, ROW_SIZE)
            assertEquals(1, host.childCount)
            host.scheduleNextCard()
        }
        assertTrue("Prefetched row committed", rows.rebound.await(ROW_TIMEOUT_SECONDS, TimeUnit.SECONDS))
        activity.scenario.onActivity {
            val prefetched = host.cachedCard(1) as ParchmentComposeRow
            val card = prefetched.getChildAt(0) as ComposeView
            assertFalse(card.isAttachedToWindow)
            assertTrue(prefetched.hasComposition)
            assertEquals(ROW_SIZE, card.measuredWidth)
            assertEquals(ROW_LAST_ID, card.tag)

            host.setItemPrefetchEnabled(false)
            assertNull(host.cachedCard(1))
            assertFalse(card.isAttachedToWindow)
            assertTrue(prefetched.hasComposition)

            host.adapter = null
            rows.assertAllDisposed()
        }
    }

    private fun bindDetachedRow(parent: ViewGroup): ParchmentComposeRow {
        rows = PooledComposeCards(ComposeViewContext(parent))
        recycler.setAdapter(rows)
        val row = recycler.getView(parent, 0, exactSize, exactSize) as ParchmentComposeRow
        val content = row.getChildAt(0) as ComposeView
        assertFalse(content.isAttachedToWindow)
        assertEquals(ROW_SIZE, content.measuredWidth)
        assertTrue(row.hasComposition)
        assertEquals(ROW_FIRST_ID, content.tag)
        return row
    }

    private fun layoutShelf() {
        shelf.measure(exactSize, exactSize)
        shelf.layout(0, 0, ROW_SIZE, ROW_SIZE)
    }

    private class PooledComposeCards(
        private val hostContext: ComposeViewContext,
        private val ids: LongArray = longArrayOf(ROW_FIRST_ID, ROW_LAST_ID),
    ) : BaseAdapter() {
        val rebound = CountDownLatch(1)
        var keyDisposals = 0
            private set
        var reused = false
            private set
        private val created = mutableListOf<ParchmentComposeRow>()

        fun assertAllDisposed() {
            for (row in created) {
                assertFalse(row.hasComposition)
            }
        }

        override fun getCount(): Int = ids.size

        override fun getItem(position: Int): Any = getItemId(position)

        override fun getItemId(position: Int): Long = ids[position]

        override fun hasStableIds(): Boolean = true

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val row = convertView as? ParchmentComposeRow ?: createRow(parent)
            val content = row.getChildAt(0) as ComposeView
            val id = getItemId(position)
            if (id == ROW_LAST_ID) reused = convertView != null && row.hasComposition
            row.bindContent(id) { Card(content, id) }
            return row
        }

        private fun createRow(parent: ViewGroup): ParchmentComposeRow {
            val row = ParchmentComposeRow(parent.context)
            row.layoutParams = ViewGroup.LayoutParams(ROW_SIZE, ROW_SIZE)
            row.setComposeViewContext(hostContext)
            created.add(row)
            return row
        }

        @Composable
        private fun Card(
            content: ComposeView,
            id: Long,
        ) {
            val rememberedId = remember { id }
            DisposableEffect(Unit) {
                onDispose { keyDisposals++ }
            }
            SideEffect {
                content.tag = rememberedId
                if (id == ROW_LAST_ID) rebound.countDown()
            }
        }
    }
}
