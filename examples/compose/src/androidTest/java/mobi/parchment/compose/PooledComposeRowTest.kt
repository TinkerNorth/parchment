// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.recyclerview.PooledRowLayout
import mobi.parchment.widget.adapterview.AdapterViewManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val CARD_SIZE = 160
private const val FIRST_ID = 101L
private const val SECOND_ID = 207L
private const val FRAME_TIMEOUT_SECONDS = 8L

@RunWith(AndroidJUnit4::class)
class PooledComposeRowTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private lateinit var content: ComposeView
    private val cards = Cards()
    private val recycler = AdapterViewManager()
    private val size = MeasureSpec.makeMeasureSpec(CARD_SIZE, MeasureSpec.EXACTLY)

    @Test
    fun detachedMeasurementAndTypedReuseKeepOneCompositionAndIsolateRememberedState() {
        activity.scenario.onActivity(::bindAndRecycle)
        val committed = cards.rebound.await(FRAME_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertTrue("Second item committed", committed)
        activity.scenario.onActivity(::verifyAndRelease)
    }

    @Test
    fun removingTheChildReleasesItsCompositionBeforeTheRowIsCleared() {
        activity.scenario.onActivity(::removeChild)
    }

    private fun bindAndRecycle(screen: ShelfConsumerActivity) {
        val parent = screen.findViewById<ViewGroup>(android.R.id.content)
        val row = measureDetached(parent)
        parent.addView(row)
        assertTrue(content.isAttachedToWindow)
        parent.removeView(row)
        assertFalse(content.isAttachedToWindow)
        recycler.recycle(row)
        assertTrue(content.hasComposition)
        assertEquals(0, cards.disposals)
        val rebound = recycler.getView(parent, 1, size, size) as PooledRowLayout
        assertSame(row, rebound)
        assertSame(content, rebound.getChildAt(0))
        parent.addView(rebound)
    }

    private fun measureDetached(parent: ViewGroup): PooledRowLayout {
        recycler.setAdapter(cards)
        val row = recycler.getView(parent, 0, size, size) as PooledRowLayout
        content = row.getChildAt(0) as ComposeView
        assertFalse(content.isAttachedToWindow)
        assertEquals(CARD_SIZE, content.measuredWidth)
        assertTrue(content.hasComposition)
        assertEquals(FIRST_ID, cards.remembered)
        return row
    }

    private fun verifyAndRelease(screen: ShelfConsumerActivity) {
        val parent = screen.findViewById<ViewGroup>(android.R.id.content)
        val row = content.parent as PooledRowLayout
        assertEquals(SECOND_ID, cards.remembered)
        assertEquals(0, cards.disposals)
        parent.removeView(row)
        recycler.recycle(row)
        assertTrue(content.hasComposition)
        recycler.clearRecycledViews()
        assertFalse(content.hasComposition)
        assertEquals(1, cards.disposals)
        recycler.setAdapter(null)
        assertEquals(1, cards.disposals)
    }

    private fun removeChild(screen: ShelfConsumerActivity) {
        val parent = screen.findViewById<ViewGroup>(android.R.id.content)
        val row = measureDetached(parent)
        row.removeView(content)
        assertFalse(content.hasComposition)
        assertEquals(1, cards.disposals)
        recycler.setAdapter(null)
        assertEquals(1, cards.disposals)
    }

    private class Cards : BaseAdapter() {
        private val ids = longArrayOf(FIRST_ID, SECOND_ID)
        val rebound = CountDownLatch(1)
        var remembered = 0L
            private set
        var disposals = 0
            private set

        override fun getCount() = ids.size

        override fun getItem(position: Int) = getItemId(position)

        override fun getItemId(position: Int) = ids[position]

        override fun hasStableIds() = true

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val row = convertView as? PooledRowLayout ?: newRow(parent)
            val content = row.getChildAt(0) as ComposeView
            val id = getItemId(position)
            content.setContent { Card(id) }
            if (!content.hasComposition) {
                val host = ComposeViewContext(parent)
                content.createComposition(host)
            }
            return row
        }

        private fun newRow(parent: ViewGroup): PooledRowLayout {
            val row = PooledRowLayout(parent.context)
            row.addView(ComposeView(parent.context))
            return row
        }

        @Composable
        private fun Card(id: Long) {
            DisposableEffect(Unit) { onDispose { disposals++ } }
            val initialId = remember(id) { id }
            SideEffect { record(id, initialId) }
        }

        private fun record(
            id: Long,
            initialId: Long,
        ) {
            remembered = initialId
            if (id == SECOND_ID) rebound.countDown()
        }
    }
}
