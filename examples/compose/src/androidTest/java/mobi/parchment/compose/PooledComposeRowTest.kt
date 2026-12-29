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
import mobi.parchment.recyclerview.PooledRowLayout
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

private const val CARD_SIZE = 160
private const val FIRST_ID = 101L
private const val LAST_ID = 207L
private const val FRAME_TIMEOUT_SECONDS = 8L

@RunWith(AndroidJUnit4::class)
class PooledComposeRowTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private lateinit var content: ComposeView
    private lateinit var cards: Cards
    private lateinit var shelf: ListView<Adapter>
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

    @Test
    fun shelfLaidOutBeforeAttachmentReusesCardsAndReleasesThemOnAdapterRemoval() {
        activity.scenario.onActivity(::scrollShelf)
        val committed = cards.rebound.await(FRAME_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertTrue("Last item committed", committed)
        activity.scenario.onActivity(::releaseShelf)
    }

    @Test
    fun scrollingToAPrefetchedCardAttachesItWithoutAnotherBind() {
        withPrefetchedCard { host, card ->
            val binds = cards.binds
            assertEquals(CARD_SIZE, host.scrollByPixels(CARD_SIZE))
            val row = host.getChildAt(host.childCount - 1)
            assertSame(card.parent, row)
            assertEquals(1, host.getPositionForView(row))
            assertEquals(0, row.left)
            assertTrue(card.isAttachedToWindow)
            assertEquals(binds, cards.binds)
        }
    }

    @Test
    fun evictedPrefetchStaysPooledUntilAdapterRemoval() {
        withPrefetchedCard { host, card ->
            host.setItemPrefetchEnabled(false)
            assertNull(host.cachedCard(1))
            assertFalse(card.isAttachedToWindow)
            assertTrue(card.hasComposition)
        }
    }

    private fun withPrefetchedCard(check: (PrefetchShelf, ComposeView) -> Unit) {
        lateinit var host: PrefetchShelf
        activity.scenario.onActivity { screen ->
            val parent = screen.findViewById<ViewGroup>(android.R.id.content)
            host = PrefetchShelf(screen)
            cards = Cards(ComposeViewContext(parent))
            host.setItemViewCacheSize(0)
            host.setItemPrefetchEnabled(true)
            host.adapter = cards
            // A card touching the viewport edge is already attached during normal layout.
            val width = CARD_SIZE - 1
            parent.addView(host, width, CARD_SIZE)
            host.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), size)
            host.layout(0, 0, width, CARD_SIZE)
            assertEquals(1, host.childCount)
            val binds = cards.binds
            host.prefetchWithExpiredDeadline()
            assertNull(host.cachedCard(1))
            host.scheduleNextCard()
            assertEquals(binds, cards.binds)
            assertEquals(1L, cards.rebound.count)
        }
        assertTrue("Detached card committed", cards.rebound.await(FRAME_TIMEOUT_SECONDS, TimeUnit.SECONDS))
        activity.scenario.onActivity {
            assertEquals(1, host.childCount)
            val row = host.cachedCard(1) as PooledRowLayout
            val card = row.getChildAt(0) as ComposeView
            assertFalse(card.isAttachedToWindow)
            assertTrue(card.hasComposition)
            assertEquals(CARD_SIZE, card.measuredWidth)
            assertEquals(LAST_ID, card.tag)
            check(host, card)
            assertEquals(0, cards.disposals)
            host.adapter = null
            cards.assertReleased()
        }
    }

    private fun scrollShelf(screen: ShelfConsumerActivity) {
        val parent = screen.findViewById<ViewGroup>(android.R.id.content)
        shelf = ListView(screen, Orientation.horizontal, SnapPosition.onScreen)
        val ids = longArrayOf(FIRST_ID, 113L, 122L, 144L, 156L, LAST_ID)
        cards = Cards(ComposeViewContext(parent), ids)
        shelf.setItemViewCacheSize(0)
        shelf.setItemPrefetchEnabled(false)
        shelf.adapter = cards
        layoutShelf()
        assertFalse(shelf.isAttachedToWindow)
        val firstRow = shelf.getChildAt(0) as PooledRowLayout
        val firstCard = firstRow.getChildAt(0) as ComposeView
        assertEquals(CARD_SIZE, firstCard.measuredWidth)
        assertEquals(FIRST_ID, firstCard.tag)
        parent.addView(shelf, CARD_SIZE, CARD_SIZE)
        layoutShelf()
        assertTrue(shelf.isLaidOut)
        for (position in 1 until cards.count) {
            val consumed = shelf.scrollByPixels(CARD_SIZE)
            assertEquals("Scroll to card $position", CARD_SIZE, consumed)
        }
    }

    private fun layoutShelf() {
        shelf.measure(size, size)
        shelf.layout(0, 0, CARD_SIZE, CARD_SIZE)
    }

    private fun releaseShelf(screen: ShelfConsumerActivity) {
        val parent = screen.findViewById<ViewGroup>(android.R.id.content)
        val row = shelf.getChildAt(shelf.childCount - 1) as PooledRowLayout
        assertEquals(cards.count - 1, shelf.getPositionForView(row))
        assertEquals(0, row.left)
        assertEquals(CARD_SIZE, row.right)
        assertTrue(cards.reused)
        val card = row.getChildAt(0) as ComposeView
        assertTrue(card.isAttachedToWindow)
        assertEquals(LAST_ID, card.tag)
        assertEquals(0, cards.disposals)
        shelf.adapter = null
        cards.assertReleased()
        parent.removeView(shelf)
        cards.assertReleased()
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
        cards = Cards(ComposeViewContext(parent))
        recycler.setAdapter(cards)
        val row = recycler.getView(parent, 0, size, size) as PooledRowLayout
        content = row.getChildAt(0) as ComposeView
        assertFalse(content.isAttachedToWindow)
        assertEquals(CARD_SIZE, content.measuredWidth)
        assertTrue(content.hasComposition)
        assertEquals(FIRST_ID, content.tag)
        return row
    }

    private fun verifyAndRelease(screen: ShelfConsumerActivity) {
        val parent = screen.findViewById<ViewGroup>(android.R.id.content)
        val row = content.parent as PooledRowLayout
        assertEquals(LAST_ID, content.tag)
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

    private class Cards(
        private val host: ComposeViewContext,
        private val ids: LongArray = longArrayOf(FIRST_ID, LAST_ID),
    ) : BaseAdapter() {
        val rebound = CountDownLatch(1)
        var disposals = 0
            private set
        var binds = 0
            private set
        private val created = mutableListOf<ComposeView>()
        var reused = false
            private set

        fun assertReleased() {
            assertEquals(created.size, disposals)
            for (card in created) assertFalse(card.hasComposition)
        }

        override fun getCount() = ids.size

        override fun getItem(position: Int) = getItemId(position)

        override fun getItemId(position: Int) = ids[position]

        override fun hasStableIds() = true

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            binds++
            val row = convertView as? PooledRowLayout ?: newRow(parent)
            val content = row.getChildAt(0) as ComposeView
            val id = getItemId(position)
            if (id == LAST_ID) reused = convertView != null && content.hasComposition
            content.setContent { Card(content, id) }
            if (!content.hasComposition) content.createComposition(host)
            return row
        }

        private fun newRow(parent: ViewGroup): PooledRowLayout {
            val row = PooledRowLayout(parent.context)
            row.layoutParams = ViewGroup.LayoutParams(CARD_SIZE, CARD_SIZE)
            val card = ComposeView(parent.context)
            created += card
            row.addView(card)
            return row
        }

        @Composable
        private fun Card(
            content: ComposeView,
            id: Long,
        ) {
            DisposableEffect(Unit) { onDispose { disposals++ } }
            val initialId = remember(id) { id }
            SideEffect { record(content, id, initialId) }
        }

        private fun record(
            content: ComposeView,
            id: Long,
            initialId: Long,
        ) {
            content.tag = initialId
            if (id == LAST_ID) rebound.countDown()
        }
    }
}
