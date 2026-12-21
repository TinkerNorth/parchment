// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.os.Parcel
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val SHELVES = 12
private const val FIRST = 4_294_967_296L
private const val WIDTH = 456
private const val HEIGHT = 120

@RunWith(AndroidJUnit4::class)
class LazyShelfTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val state = LazyListState()
    private lateinit var store: ShelfStateStore
    private lateinit var host: ComposeView

    @Test
    fun dpadFocusSelectionAndPixelReturnAfterLazyReuse() {
        activity.scenario.onActivity(::install)
        val original = visit(0) { shelf -> assertTrue(shelf.getChildAt(0).requestFocusFromTouch()) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        repeat(4) { instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT) }
        activity.scenario.onActivity { assertReading(original) }
        var reused = false
        for (index in 1 until SHELVES) {
            val next =
                visit(index) { shelf ->
                    assertEquals(0, shelf.getChildAt(0).left)
                    // A focused lazy item can stay pinned until input moves to another shelf.
                    if (index == 1) assertTrue(shelf.getChildAt(0).requestFocus())
                }
            if (next === original) reused = true
        }
        assertTrue("Expected the first host to display a different shelf", reused)
        visit(0) { shelf ->
            assertTrue(shelf.requestFocus(View.FOCUS_FORWARD))
            assertReading(shelf)
        }
    }

    @Test
    fun forgettingOffscreenShelvesBoundsTheSavedHistory() {
        activity.scenario.onActivity(::install)
        var oneShelf = 0
        visit(0) { shelf ->
            shelf.setSelection(1)
            assertEquals(FIRST + 1, shelf.selectedItemId)
            oneShelf = savedBytes()
        }
        for (index in 1 until SHELVES) {
            visit(index) {
                assertTrue(savedBytes() > oneShelf)
                store.forget(shelfId(index - 1))
                assertEquals(oneShelf, savedBytes())
            }
        }
        visit(0) { shelf -> assertEquals(AdapterView.INVALID_ROW_ID, shelf.selectedItemId) }
    }

    private fun install(screen: ShelfConsumerActivity) {
        host = ComposeView(screen)
        host.setContent {
            val history = rememberShelfStateStore()
            SideEffect { store = history }
            LazyColumn(state = state) {
                items(SHELVES, key = ::shelfId) { index ->
                    val id = shelfId(index)
                    val cards = remember(id) { ShelfConsumerActivity.Cards(id, focusable = true) }
                    ParchmentShelf(id, cards, history, Modifier.fillParentMaxSize())
                }
            }
        }
        screen.setContentView(host, ViewGroup.LayoutParams(WIDTH, HEIGHT))
    }

    private fun shelfId(index: Int): Long = FIRST + index * 1000L

    private fun visit(
        index: Int,
        check: (ListView<*>) -> Unit,
    ): ListView<*> =
        runBlocking(Dispatchers.Main) {
            withTimeout(8_000) {
                state.scrollToItem(index)
                val id = shelfId(index)
                val visibleItem = state.layoutInfo.visibleItemsInfo.single()
                assertEquals(id, visibleItem.key)
                var shelf = visible(id)
                while (shelf == null) {
                    awaitFrame()
                    shelf = visible(id)
                }
                check(shelf)
                shelf
            }
        }

    private fun visible(id: Long): ListView<*>? =
        host.allViews.filterIsInstance<ListView<*>>().singleOrNull { shelf ->
            shelf.hasWindowFocus() &&
                shelf.getGlobalVisibleRect(Rect()) &&
                shelf.isNotEmpty() &&
                shelf.adapter?.getItemId(0) == id
        }

    private fun assertReading(shelf: ListView<*>) {
        val focused = checkNotNull(shelf.findFocus())
        assertEquals(FIRST + 4, shelf.selectedItemId)
        assertEquals(FIRST + 4, shelf.getItemIdAtPosition(shelf.getPositionForView(focused)))
        val leading = shelf.getChildAt(0)
        assertEquals(FIRST + 2, shelf.getItemIdAtPosition(shelf.getPositionForView(leading)))
        assertEquals(-24, leading.left)
    }

    private fun savedBytes(): Int {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(store.saveState())
            parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }
}
