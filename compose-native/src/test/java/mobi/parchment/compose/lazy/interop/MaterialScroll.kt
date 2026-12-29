// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interop

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.rememberParchmentSnapFlingBehavior
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

private const val SURFACE = "collection"

internal enum class MaterialScrollCase {
    LIST,
    GRID,
    PATTERN,
    CAROUSEL,
}

@OptIn(ExperimentalMaterial3Api::class)
internal fun ComposeContentTestRule.verifyPullToRefresh(reverse: Boolean) {
    val state = ParchmentState()
    var refreshes = 0
    setContent {
        val pull = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = { refreshes++ },
            state = pull,
            modifier = Modifier.size(240.dp, 320.dp).testTag(SURFACE),
        ) {
            LazyParchmentList(
                state = state,
                reverseLayout = reverse,
                flingBehavior = rememberParchmentSnapFlingBehavior(state),
            ) {
                items(80) { Box(Modifier.fillMaxWidth().height(64.dp)) }
            }
        }
    }
    onNodeWithTag(SURFACE).performTouchInput {
        swipe(Offset(center.x, height * 0.1f), Offset(center.x, height * 0.9f), 450L)
    }
    runOnIdle {
        if (reverse) {
            assertTrue(state.scrollOffsetPixels > 0L)
            assertEquals(0, refreshes)
        } else {
            assertEquals(0L, state.scrollOffsetPixels)
            assertEquals(1, refreshes)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
internal fun ComposeContentTestRule.verifyAppBarFling(layout: MaterialScrollCase) {
    val state = ParchmentState()
    lateinit var bar: TopAppBarState
    lateinit var trace: FlingTrace
    setContent {
        val behavior =
            if (layout == MaterialScrollCase.GRID) {
                TopAppBarDefaults.enterAlwaysScrollBehavior()
            } else {
                TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
            }
        bar = behavior.state
        trace = remember(behavior) { FlingTrace(state, behavior.nestedScrollConnection) }
        Box(Modifier.size(240.dp, 320.dp).nestedScroll(trace).testTag(SURFACE)) {
            ScrollableContent(state, layout)
            LargeTopAppBar(title = {}, scrollBehavior = behavior)
        }
    }
    onNodeWithTag(SURFACE).performTouchInput {
        swipe(Offset(center.x, height * 0.9f), Offset(center.x, height * 0.2f), 400L)
    }
    runOnIdle {
        assertEquals(1f, bar.collapsedFraction, 0.01f)
        val distance = with(density) { 140.dp.toPx() }
        state.dispatchRawDelta(distance - state.scrollOffsetPixels)
        assertEquals(distance, state.scrollOffsetPixels.toFloat(), 1f)
        trace.releaseOffset = -1L
        trace.availableY = Float.NaN
    }
    onNodeWithTag(SURFACE).performTouchInput {
        swipe(Offset(center.x, height * 0.5f), Offset(center.x, height * 0.8f), 64L)
    }
    runOnIdle {
        assertTrue("Expected the list to reach its edge after release", trace.releaseOffset > 0L)
        assertEquals(0L, state.scrollOffsetPixels)
        assertTrue("No impact velocity reached Material3", trace.availableY > 0f)
        assertEquals(0f, bar.collapsedFraction, 0.01f)
    }
}

private class FlingTrace(
    val state: ParchmentState,
    val parent: NestedScrollConnection,
) : NestedScrollConnection by parent {
    var releaseOffset = -1L
    var availableY = Float.NaN

    override suspend fun onPreFling(available: Velocity): Velocity {
        releaseOffset = state.scrollOffsetPixels
        return parent.onPreFling(available)
    }

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity {
        availableY = available.y
        return parent.onPostFling(consumed, available)
    }
}

@Composable
private fun ScrollableContent(
    state: ParchmentState,
    layout: MaterialScrollCase,
) {
    val snap = rememberParchmentSnapFlingBehavior(state, SnapAlignment.START)
    when (layout) {
        MaterialScrollCase.LIST ->
            LazyParchmentList(state = state, flingBehavior = snap) {
                items(80) { Box(Modifier.fillMaxWidth().height(64.dp)) }
            }
        MaterialScrollCase.GRID ->
            LazyParchmentGrid(columns = ParchmentGridCells.Fixed(2), state = state) {
                items(80) { Box(Modifier.fillMaxWidth().height(64.dp)) }
            }
        MaterialScrollCase.PATTERN -> {
            val pattern = remember { ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 2, 2))) }
            LazyParchmentPattern(pattern, state = state, flingBehavior = snap) {
                items(80) { Box(Modifier.fillMaxSize()) }
            }
        }
        MaterialScrollCase.CAROUSEL ->
            LazyParchmentCarousel(
                state = state,
                focalSnap = true,
                preferredCardWidth = 120.dp,
                options = ParchmentCarouselOptions(orientation = Orientation.Vertical),
            ) {
                items(80) { Box(Modifier.fillMaxSize()) }
            }
    }
}
