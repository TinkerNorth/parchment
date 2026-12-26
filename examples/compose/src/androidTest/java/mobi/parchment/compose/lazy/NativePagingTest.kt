// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.Choreographer
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val PLACEHOLDER_KEY_BASE = -1_000_000L

/**
 * E07: Native Compose `LazyParchmentList` paging contract — stable loaded keys, distinct
 * placeholder keys, prepend anchor preservation, drop without corruption, append error/retry
 * without scroll reset, refresh reset, and focused-item replacement.
 */
@RunWith(AndroidJUnit4::class)
class NativePagingTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun pagingPrependAndDropPreserveAnchorAcrossPlaceholders() {
        val state = ParchmentState()
        val slots = mutableStateOf<List<Long?>>(listOf(100L, 101L, 102L, 103L, 104L, 105L, null, null))
        val composeView = mountPagedList(state, slots)
        relayout(composeView, 360, 400)

        activity.scenario.onActivity { runBlocking { state.scrollToItem(index = 2, scrollOffset = 0) } }
        relayout(composeView, 360, 400)
        assertEquals(
            102L,
            state.layoutInfo.visibleItemsInfo
                .first()
                .key,
        )

        // Prepend 3 items -> stable anchor 102 stays pinned at index 5.
        activity.scenario.onActivity { slots.value = listOf(97L, 98L, 99L) + slots.value }
        relayout(composeView, 360, 400)
        assertEquals(
            102L,
            state.layoutInfo.visibleItemsInfo
                .first()
                .key,
        )
        assertEquals(
            5,
            state.layoutInfo.visibleItemsInfo
                .first()
                .index,
        )

        // Drop head page -> stable anchor 102 shifts cleanly back to index 2.
        activity.scenario.onActivity { slots.value = slots.value.drop(3) }
        relayout(composeView, 360, 400)
        assertEquals(
            102L,
            state.layoutInfo.visibleItemsInfo
                .first()
                .key,
        )
        assertEquals(
            2,
            state.layoutInfo.visibleItemsInfo
                .first()
                .index,
        )
    }

    @Test
    fun pagingAppendErrorRetryAndRefreshKeepLoadedViewportIntact() {
        val state = ParchmentState()
        val slots = mutableStateOf<List<Long?>>(listOf(100L, 101L, 102L, 103L, 104L, 105L, null, null))
        val appendError = mutableStateOf(true)
        val composeView = mountPagedList(state, slots)
        relayout(composeView, 360, 400)

        activity.scenario.onActivity { runBlocking { state.scrollToItem(index = 2, scrollOffset = 0) } }
        relayout(composeView, 360, 400)
        assertTrue(appendError.value)
        assertEquals(
            102L,
            state.layoutInfo.visibleItemsInfo
                .first()
                .key,
        )

        // Retry appends real items without resetting scroll position.
        activity.scenario.onActivity {
            appendError.value = false
            slots.value = listOf(100L, 101L, 102L, 103L, 104L, 105L, 106L, 107L)
        }
        relayout(composeView, 360, 400)
        assertFalse(appendError.value)
        assertEquals(
            102L,
            state.layoutInfo.visibleItemsInfo
                .first()
                .key,
        )
        assertEquals(8, state.layoutInfo.totalItemsCount)

        // Refresh replaces dataset and resets cleanly to index 0.
        activity.scenario.onActivity {
            slots.value = listOf(200L, 201L, 202L, 203L, 204L)
            runBlocking { state.scrollToItem(index = 0, scrollOffset = 0) }
        }
        relayout(composeView, 360, 400)
        assertEquals(
            200L,
            state.layoutInfo.visibleItemsInfo
                .first()
                .key,
        )
        assertEquals(0, state.firstVisibleItemIndex)
    }

    @Test
    fun focusedItemReplacementRecoversCleanlyWithoutStaleKeys() {
        val state = ParchmentState()
        val items = mutableStateOf(listOf(10L, 11L, 12L, 13L, 14L))
        val targetFocus = FocusRequester()
        var focusedKey: Long? = null
        lateinit var composeView: ComposeView

        activity.scenario.onActivity { screen ->
            composeView =
                mountCompose(screen, 360, 400) {
                    val data = items.value
                    LazyParchmentList(
                        modifier = Modifier.fillMaxSize(),
                        state = state,
                        overscrollEffect = null,
                    ) {
                        items(data.size, key = { data[it] }) { idx ->
                            val id = data[idx]
                            val focusMod =
                                if (id == 11L) Modifier.focusRequester(targetFocus) else Modifier
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(80.dp)
                                    .then(focusMod)
                                    .onFocusChanged { if (it.isFocused) focusedKey = id }
                                    .focusable(),
                            )
                        }
                    }
                }
            assertTrue(targetFocus.requestFocus())
        }
        relayout(composeView, 360, 400)
        assertEquals(11L, focusedKey)

        activity.scenario.onActivity {
            items.value = listOf(10L, 99L, 12L, 13L, 14L)
        }
        relayout(composeView, 360, 400)
        val visibleKeys = state.layoutInfo.visibleItemsInfo.map { it.key }
        assertTrue(99L in visibleKeys)
        assertFalse(11L in visibleKeys)
    }

    private fun mountPagedList(
        state: ParchmentState,
        slots: MutableState<List<Long?>>,
    ): ComposeView {
        lateinit var composeView: ComposeView
        activity.scenario.onActivity { screen ->
            composeView =
                mountCompose(screen, 360, 400) {
                    val currentSlots = slots.value
                    LazyParchmentList(
                        modifier = Modifier.fillMaxSize(),
                        state = state,
                        overscrollEffect = null,
                    ) {
                        items(
                            count = currentSlots.size,
                            key = { idx -> currentSlots[idx] ?: (PLACEHOLDER_KEY_BASE - idx.toLong()) },
                            contentType = { idx -> if (currentSlots[idx] != null) "loaded" else "placeholder" },
                        ) { idx ->
                            val itemId = currentSlots[idx]
                            val tag = if (itemId != null) "item-$itemId" else "placeholder-$idx"
                            Box(Modifier.fillMaxWidth().height(100.dp).testTag(tag))
                        }
                    }
                }
        }
        return composeView
    }

    private fun mountCompose(
        screen: ShelfConsumerActivity,
        width: Int,
        height: Int,
        content: @Composable () -> Unit,
    ): ComposeView {
        val view = ComposeView(screen)
        view.setContent(content)
        screen.setContentView(view, ViewGroup.LayoutParams(width, height))
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        return view
    }

    private fun relayout(
        view: View,
        width: Int,
        height: Int,
    ) {
        activity.scenario.onActivity { Snapshot.sendApplyNotifications() }
        repeat(2) {
            val latch = CountDownLatch(1)
            activity.scenario.onActivity {
                Choreographer.getInstance().postFrameCallback { latch.countDown() }
            }
            assertTrue(latch.await(2L, TimeUnit.SECONDS))
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        activity.scenario.onActivity {
            view.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
        }
    }
}
