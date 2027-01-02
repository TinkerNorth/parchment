// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyHorizontalParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.focus.BeyondBoundsNavigator
import mobi.parchment.compose.lazy.internal.focus.ParchmentBeyondBoundsNode
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class GridFocusBandAndLayoutComposablesBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    public fun gridBeyondBoundsFocusBandMeasuresLeadingAndTrailingBandsInLtrRtlAndReverse() {
        for (dir in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            for (reverse in listOf(false, true)) {
                val state = ParchmentState(initialFirstVisibleItemIndex = 4)
                val rendered = HashSet<Int>()

                withComposeNativeHost(
                    width = 200,
                    height = 200,
                    content = {
                        CompositionLocalProvider(LocalLayoutDirection provides dir) {
                            LazyParchmentGrid(
                                columns = ParchmentGridCells.Fixed(2),
                                modifier = Modifier.fillMaxSize(),
                                state = state,
                                reverseLayout = reverse,
                                contentPadding = PaddingValues(12.dp),
                                clipToPadding = true,
                                verticalSpacing = 4.dp,
                                horizontalSpacing = 4.dp,
                                overscrollEffect = null,
                            ) {
                                items(20, key = { it.toLong() + 1L }) { index ->
                                    rendered.add(index)
                                    val h = if (index % 3 == 0) 80.dp else 50.dp
                                    Box(Modifier.height(h))
                                }
                            }
                        }
                    },
                ) { host ->
                    val nav = state.targetResolver as? BeyondBoundsNavigator
                    assertNotNull(nav)
                    val checkedNav = checkNotNull(nav)
                    val forwardFound =
                        checkedNav.searchBeyondBounds(true, { null }, 2) { _ ->
                            if (rendered.any { it >= 10 }) "found-forward" else null
                        }
                    assertNotNull(forwardFound)
                    val backwardFound =
                        checkedNav.searchBeyondBounds(false, { null }, 2) { _ ->
                            if (rendered.any { it < 4 }) "found-backward" else null
                        }
                    assertNotNull(backwardFound)

                    val bbNode = ParchmentBeyondBoundsNode(checkedNav, Orientation.Horizontal, reverse)
                    assertEquals(true, bbNode.resolveForward(BeyondBoundsLayout.LayoutDirection.After, dir))
                    assertEquals(false, bbNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Before, dir))
                    assertEquals(null, bbNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Above, dir))
                    assertEquals(null, bbNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Below, dir))
                    assertNotNull(bbNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Left, dir))
                    assertNotNull(bbNode.resolveForward(BeyondBoundsLayout.LayoutDirection.Right, dir))

                    // Scroll up & down to trigger observeGridBandHeal with variable band heights.
                    state.dispatchRawDelta(90f)
                    host.stepFrames(2)
                    state.dispatchRawDelta(-60f)
                    host.stepFrames(2)
                }
            }
        }
    }

    @Test
    public fun lazyPatternMasonryJustifiedCarouselAndShelfCoverAllComposableBranches() {
        val vPattern =
            ParchmentPattern(
                listOf(
                    GridPatternItemDefinition(0, 0, 2, 1),
                    GridPatternItemDefinition(0, 1, 1, 1),
                    GridPatternItemDefinition(1, 1, 1, 1),
                ),
                Orientation.Vertical,
            )
        val vPatState = ParchmentState()
        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                LazyParchmentPattern(
                    pattern = vPattern,
                    modifier = Modifier.fillMaxSize(),
                    state = vPatState,
                    contentPadding = PaddingValues(8.dp),
                    spacing = 6.dp,
                    reverseLayout = true,
                    userScrollEnabled = false,
                    overscrollEffect = null,
                ) {
                    items(12, key = { it.toLong() }) { Box(Modifier.size(60.dp)) }
                }
            },
        ) { host ->
            assertTrue(vPatState.layoutInfo.visibleItemsInfo.isNotEmpty())
            host.drawFrame()
        }
    }

    @Test
    public fun lazyHorizontalPatternCoversComposableBranches() {
        val hPattern =
            ParchmentPattern(
                listOf(
                    GridPatternItemDefinition(0, 0, 1, 2),
                    GridPatternItemDefinition(1, 0, 1, 1),
                    GridPatternItemDefinition(1, 1, 1, 1),
                ),
                Orientation.Horizontal,
            )
        val hPatState = ParchmentState()

        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                LazyHorizontalParchmentPattern(
                    pattern = hPattern,
                    modifier = Modifier.fillMaxSize(),
                    state = hPatState,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    spacing = 4.dp,
                    reverseLayout = false,
                    overscrollEffect = null,
                ) {
                    items(12, key = { it.toLong() }) { Box(Modifier.size(60.dp)) }
                }
            },
        ) { host ->
            assertTrue(hPatState.layoutInfo.visibleItemsInfo.isNotEmpty())
            hPatState.dispatchRawDelta(50f)
            host.stepFrames(2)
            assertTrue(hPatState.scrollOffsetPixels > 0L)
        }
    }

    @Test
    public fun lazyMasonryAndJustifiedGridsCoverComposableBranches() {
        // LazyParchmentMasonryGrid & LazyParchmentJustifiedGrid.
        val masonryState = ParchmentState()
        val justifiedState = ParchmentState()
        val ratios = ItemAspectRatios { pos -> if (pos % 2 == 0) 0.75f else 1.5f }
        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                LazyParchmentMasonryGrid(
                    columns = ParchmentGridCells.Fixed(2),
                    aspectRatios = ratios,
                    modifier = Modifier.fillMaxSize(),
                    state = masonryState,
                    contentPadding = PaddingValues(6.dp),
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 6.dp,
                    reverseLayout = true,
                    overscrollEffect = null,
                ) {
                    items(15, key = { it.toLong() }) { Box(Modifier.fillMaxSize()) }
                }
            },
        ) { host ->
            assertTrue(masonryState.layoutInfo.visibleItemsInfo.isNotEmpty())
            masonryState.dispatchRawDelta(60f)
            host.stepFrames(2)
        }

        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                LazyParchmentJustifiedGrid(
                    targetRowHeight = 80.dp,
                    aspectRatios = ratios,
                    modifier = Modifier.fillMaxSize(),
                    state = justifiedState,
                    contentPadding = PaddingValues(6.dp),
                    spacing = 4.dp,
                    reverseLayout = false,
                    overscrollEffect = null,
                ) {
                    items(15, key = { it.toLong() }) { Box(Modifier.fillMaxSize()) }
                }
            },
        ) { host ->
            assertTrue(justifiedState.layoutInfo.visibleItemsInfo.isNotEmpty())
            justifiedState.dispatchRawDelta(50f)
            host.stepFrames(2)
        }
    }

    @Test
    public fun lazyCarouselCoversCircularFiniteAndOrientationSwitches() {
        // LazyParchmentCarousel: circular & finite, vertical & horizontal, tap-to-focus.
        var circularCarousel by mutableStateOf(true)
        var carouselOrientation by mutableStateOf(Orientation.Horizontal)
        val carouselState = ParchmentState()
        withComposeNativeHost(
            width = 300,
            height = 200,
            content = {
                LazyParchmentCarousel(
                    preferredCardWidth = 140.dp,
                    modifier = Modifier.fillMaxSize(),
                    state = carouselState,
                    spacing = 8.dp,
                    cornerRadius = 12.dp,
                    focalSnap = true,
                    overscrollEffect = null,
                    options =
                        ParchmentCarouselOptions(
                            orientation = carouselOrientation,
                            circular = circularCarousel,
                            tapToFocus = true,
                        ),
                ) {
                    items(8, key = { it.toLong() }) { Box(Modifier.fillMaxSize()) }
                }
            },
        ) { host ->
            assertTrue(carouselState.layoutInfo.visibleItemsInfo.isNotEmpty())
            carouselState.dispatchRawDelta(80f)
            host.stepFrames(2)
            circularCarousel = false
            carouselOrientation = Orientation.Vertical
            host.stepFrames(2)
            assertTrue(carouselState.layoutInfo.visibleItemsInfo.isNotEmpty())
        }
    }

    @Test
    public fun lazyShelfAndListCoverComposableBranches() {
        val shelfState = ParchmentState()
        val listState = ParchmentState()
        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                LazyParchmentShelf(
                    modifier = Modifier.fillMaxSize(),
                    state = shelfState,
                    contentPadding = PaddingValues(8.dp),
                    spacing = 6.dp,
                    reverseLayout = true,
                    overscrollEffect = null,
                ) {
                    items(10, key = { it.toLong() }) { Box(Modifier.width(80.dp).height(80.dp)) }
                }
            },
        ) { host ->
            assertTrue(shelfState.layoutInfo.visibleItemsInfo.isNotEmpty())
            shelfState.dispatchRawDelta(60f)
            host.stepFrames(2)
        }

        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                LazyParchmentList(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(8.dp),
                    spacing = 4.dp,
                    reverseLayout = false,
                    overscrollEffect = null,
                ) {
                    stickyHeader(key = -1L) { Box(Modifier.height(30.dp)) }
                    items(10, key = { it.toLong() + 1L }) { Box(Modifier.height(50.dp)) }
                }
            },
        ) { host ->
            assertTrue(listState.layoutInfo.visibleItemsInfo.isNotEmpty())
            listState.dispatchRawDelta(80f)
            host.stepFrames(2)
        }
    }
}
