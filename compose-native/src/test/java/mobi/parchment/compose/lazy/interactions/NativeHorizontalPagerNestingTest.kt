// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class NativeHorizontalPagerNestingTest {
    @Test
    fun ltrDisabledStartPassesToPager() = checkOneWaySwipe(LayoutDirection.Ltr, enabled = false)

    @Test
    fun rtlDisabledStartPassesToPager() = checkOneWaySwipe(LayoutDirection.Rtl, enabled = false)

    @Test
    fun ltrEnabledEndBelongsToItem() = checkOneWaySwipe(LayoutDirection.Ltr, enabled = true)

    @Test
    fun rtlEnabledEndBelongsToItem() = checkOneWaySwipe(LayoutDirection.Rtl, enabled = true)

    @Test
    fun diagonalMotionBelowBothAxisSlopsKeepsThePendingSwipe() {
        val state = ParchmentState()
        val gestures = ParchmentItemGestureState(state)
        val commits = mutableListOf<Long>()
        withComposeNativeHost(360, 240, content = {
            val config =
                object : ViewConfiguration by LocalViewConfiguration.current {
                    override val touchSlop: Float = 24f
                }
            CompositionLocalProvider(LocalViewConfiguration provides config) {
                SwipeList(gestures, commits)
            }
        }) { host ->
            val down = SystemClock.uptimeMillis()
            sendGestureMotion(host.view, down, down, MotionEvent.ACTION_DOWN, Offset(50f, 50f))
            sendGestureMotion(host.view, down, down + 16L, MotionEvent.ACTION_MOVE, Offset(69f, 66f))
            sendGestureMotion(host.view, down, down + 32L, MotionEvent.ACTION_MOVE, Offset(230f, 66f))
            sendGestureMotion(host.view, down, down + 48L, MotionEvent.ACTION_UP, Offset(230f, 66f))
            assertEquals(listOf(9L), commits)
        }
    }

    private fun checkOneWaySwipe(
        direction: LayoutDirection,
        enabled: Boolean,
    ) {
        val gestures = ParchmentItemGestureState(ParchmentState())
        val commits = mutableListOf<Long>()
        lateinit var pager: PagerState
        withComposeNativeHost(360, 240, content = {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                pager = rememberPagerState(initialPage = 1) { 3 }
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                    if (page == 1) SwipeList(gestures, commits) else Box(Modifier.fillMaxSize())
                }
            }
        }) { host ->
            val right = enabled == (direction == LayoutDirection.Ltr)
            val start = if (right) 30f else 330f
            dispatchGestureDrag(host.view, Offset(start, 100f), Offset(360f - start, 100f), 8, 16L)
            host.stepFrames(60)
            assertEquals(if (enabled) 1 else 2, pager.settledPage)
            assertEquals(if (enabled) listOf(9L) else emptyList(), commits)
            assertNull(gestures.activeSwipeKey)
            assertNull(gestures.hapticHostView)
        }
    }

    @Composable
    private fun SwipeList(
        gestures: ParchmentItemGestureState,
        commits: MutableList<Long>,
    ) {
        LazyParchmentList(state = gestures.state, modifier = Modifier.fillMaxSize()) {
            item(key = 9L) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .height(200.dp)
                        .parchmentItemGestures(
                            key = 9L,
                            index = 0,
                            gestureState = gestures,
                            config = ParchmentItemGestureConfig(swipeEndEnabled = true, swipeThreshold = 16.dp),
                            callbacks = ParchmentItemGestureCallbacks(onSwipeEnd = { _, key -> commits.add(key) }),
                        ),
                )
            }
        }
    }
}
