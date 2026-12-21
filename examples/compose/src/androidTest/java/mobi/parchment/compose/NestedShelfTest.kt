// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TRAVEL = 144

@RunWith(AndroidJUnit4::class)
class NestedShelfTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private lateinit var host: ComposeView
    private lateinit var shelf: ListView<*>
    private val column = LazyListState()
    private val direction = mutableStateOf(LayoutDirection.Ltr)

    @Test
    fun dragsStayOnTheChosenAxisAcrossLayoutDirectionChanges() =
        exercise {
            swipe(-TRAVEL, 0)
            val reading = horizontal()
            assertTrue(reading > 0)
            assertEquals(0, column.firstVisibleItemScrollOffset)
            direction.value = LayoutDirection.Rtl
            while (shelf.layoutDirection != View.LAYOUT_DIRECTION_RTL) awaitFrame()
            assertSame(shelf, host.findViewById(R.id.compose_shelf))
            assertEquals(reading, horizontal())
            swipe(-TRAVEL, 0)
            assertTrue(horizontal() > reading)
            swipe(TRAVEL, 0)
            assertEquals(reading, horizontal())
            swipe(0, -TRAVEL)
            while (column.firstVisibleItemScrollOffset == 0) awaitFrame()
            val offset = column.firstVisibleItemScrollOffset
            assertEquals(reading, horizontal())
            swipe(0, TRAVEL)
            while (column.firstVisibleItemScrollOffset >= offset) awaitFrame()
            direction.value = LayoutDirection.Ltr
            while (shelf.layoutDirection != View.LAYOUT_DIRECTION_LTR) awaitFrame()
            assertEquals(0, column.firstVisibleItemScrollOffset)
            assertEquals(reading, horizontal())
        }

    @Test
    fun eachFlingContinuesOnTheAxisThatHandledTheDrag() =
        exercise {
            swipe(-TRAVEL, 0, fling = true)
            while (horizontal() <= TRAVEL || shelf.scrollItemState.scrollState != ScrollState.idle) awaitFrame()
            val reading = horizontal()
            assertTrue("Horizontal fling travelled $reading px", reading > TRAVEL)
            assertEquals(0, column.firstVisibleItemIndex)
            assertEquals(0, column.firstVisibleItemScrollOffset)
            swipe(0, -TRAVEL, fling = true)
            while (column.firstVisibleItemIndex == 0 && column.firstVisibleItemScrollOffset <= TRAVEL) awaitFrame()
            while (column.isScrollInProgress) awaitFrame()
            assertTrue(column.firstVisibleItemIndex > 0 || column.firstVisibleItemScrollOffset > TRAVEL)
            column.scrollToItem(0)
            shelf = firstShelf()
            assertEquals(reading, horizontal())
        }

    private fun exercise(check: suspend () -> Unit) {
        activity.scenario.onActivity { screen ->
            host = ComposeView(screen)
            host.setContent {
                val history = rememberShelfStateStore()
                CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                    LazyColumn(modifier = Modifier.padding(16.dp), state = column) {
                        items(24, key = { it.toLong() }) { index ->
                            val cards = remember(index) { ShelfConsumerActivity.Cards(index * 1000L) }
                            ParchmentShelf(index.toLong(), cards, history, Modifier.fillParentMaxSize())
                        }
                    }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(640, 480))
        }
        runBlocking(Dispatchers.Main) {
            withTimeout(12_000) {
                while (!host.hasWindowFocus() || column.layoutInfo.visibleItemsInfo.isEmpty()) awaitFrame()
                shelf = firstShelf()
                check()
            }
        }
    }

    private suspend fun firstShelf(): ListView<*> {
        var first: ListView<*>?
        do {
            awaitFrame()
            first =
                host.allViews.filterIsInstance<ListView<*>>().firstOrNull {
                    it.adapter?.getItemId(0) == 0L && it.isNotEmpty() && it.isShown
                }
        } while (first == null)
        return first
    }

    private fun horizontal(): Int {
        val card = shelf.getChildAt(0)
        return shelf.getPositionForView(card) * card.width - card.left
    }

    private suspend fun swipe(
        dx: Int,
        dy: Int,
        fling: Boolean = false,
    ) {
        val down = SystemClock.uptimeMillis() - 64L
        for (step in 0..4) {
            val action =
                when (step) {
                    0 -> MotionEvent.ACTION_DOWN
                    4 -> if (fling) MotionEvent.ACTION_UP else MotionEvent.ACTION_CANCEL
                    else -> MotionEvent.ACTION_MOVE
                }
            val fraction = step.coerceAtMost(3) / 3f
            val x = host.width / 2f + dx * fraction
            val y = host.height / 2f + dy * fraction
            val event = MotionEvent.obtain(down, down + step * 16L, action, x, y, 0)
            try {
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                val sent = host.dispatchTouchEvent(event)
                if (action != MotionEvent.ACTION_CANCEL) assertTrue(sent)
            } finally {
                event.recycle()
            }
        }
        awaitFrame()
        assertFalse(shelf.hasNestedScrollingParent())
    }
}
