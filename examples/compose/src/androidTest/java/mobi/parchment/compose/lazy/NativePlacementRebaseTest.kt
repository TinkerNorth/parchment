// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativePlacementRebaseTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(ComposeUiTestConfig(effectContext = SharedSwitchableMotionScale()))

    @Test
    fun circularPagerKeepsThePageOnScreenAtResizeAndExit() {
        val state = ParchmentState(2)
        var width by mutableIntStateOf(240)
        var circular by mutableStateOf(true)
        mount {
            LazyParchmentPager(
                modifier = Modifier.size(width.dp, 80.dp).testTag("viewport"),
                state = state,
                circular = circular,
                overscrollEffect = null,
            ) {
                items(8, key = { it.toLong() }) { Tile(it.toLong()) }
            }
        }
        assertEquals(IntOffset.Zero, placed(2))
        firstFrame { width-- }
        assertEquals(239, state.layoutInfo.viewportSize.width)
        assertEquals(IntOffset.Zero, placed(2))
        firstFrame { circular = false }
        assertEquals(478L, state.scrollOffsetPixels)
        assertEquals(IntOffset.Zero, placed(2))
    }

    @Test
    fun shrinkingAPartiallyScrolledPagerPlacesTheNewPageImmediately() {
        checkPartialResize(carousel = false)
    }

    @Test
    fun shrinkingAPartiallyScrolledCarouselWithNewContentKeepsBothCardsVisible() {
        checkPartialResize(carousel = true)
    }

    @Test
    fun jumpAfterTailRemovalPlacesTheRemainingRowsWithoutOverlap() {
        val state = ParchmentState(5)
        var count by mutableIntStateOf(8)
        val estimates = ParchmentItemExtentProvider { _, _ -> 80 }
        mount {
            LazyParchmentList(
                modifier = Modifier.size(80.dp, 240.dp).testTag("viewport"),
                state = state,
                extentProvider = estimates,
                overscrollEffect = null,
            ) {
                items(count, key = { it.toLong() }) { Tile(it.toLong(), Modifier.height(80.dp)) }
            }
        }
        assertEquals(0, placed(5).y)
        firstFrame {
            count--
            runBlocking { state.scrollToItem(4) }
        }
        assertEquals(0, placed(4).y)
        assertEquals(80, placed(5).y)
        assertEquals(160, placed(6).y)
    }

    @Test
    fun jumpDuringAPatternSwapMovesTheAnchorImmediatelyAndAnimatesItsNeighbors() {
        val state = ParchmentState(1)
        var keys by mutableStateOf(List(8) { it.toLong() })
        val pattern = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
        mount {
            LazyParchmentPattern(
                pattern = pattern,
                modifier = Modifier.size(80.dp, 240.dp).testTag("viewport"),
                state = state,
                overscrollEffect = null,
            ) {
                items(keys, key = { it }) { Tile(it) }
            }
        }
        assertEquals(80, placed(2).y)
        assertEquals(160, placed(3).y)
        firstFrame {
            keys = listOf(0L, 1L, 3L, 2L, 4L, 5L, 6L, 7L)
            runBlocking { state.scrollToItem(1, 16) }
        }
        assertEquals(-16, placed(1).y)
        assertEquals(64, placed(2).y)
        assertEquals(144, placed(3).y)
        compose.mainClock.advanceTimeBy(112)
        assertTrue(placed(2).y in 65..143)
        assertTrue(placed(3).y in 65..143)
        compose.mainClock.advanceTimeBy(320)
        assertEquals(144, placed(2).y)
        assertEquals(64, placed(3).y)
    }

    private fun checkPartialResize(carousel: Boolean) {
        val state = ParchmentState(1, 120)
        var width by mutableIntStateOf(240)
        var count by mutableIntStateOf(8)
        val content: ParchmentPatternScope.() -> Unit = {
            items(count, key = { it.toLong() }) { Tile(it.toLong()) }
        }
        mount {
            val modifier = Modifier.size(width.dp, 80.dp).testTag("viewport")
            if (carousel) {
                LazyParchmentCarousel(
                    modifier = modifier,
                    preset = ParchmentCarouselPreset.FULL_SCREEN,
                    state = state,
                    options = ParchmentCarouselOptions(circular = true, itemMaskParallaxFactor = 0f),
                    overscrollEffect = null,
                    content = content,
                )
            } else {
                LazyParchmentPager(
                    modifier = modifier,
                    state = state,
                    circular = true,
                    overscrollEffect = null,
                    content = content,
                )
            }
        }
        assertEquals(-120, placed(1).x)
        assertEquals(120, placed(2).x)
        firstFrame {
            width = 120
            if (carousel) count++
        }
        assertEquals(120, state.layoutInfo.viewportSize.width)
        val expected = state.layoutInfo.visibleItemsInfo.associate { it.key to it.offset }
        assertEquals(if (carousel) setOf(1L, 2L) else setOf(2L), expected.keys)
        for ((key, offset) in expected) assertEquals(offset, placed(key))
        compose.mainClock.advanceTimeBy(112)
        for ((key, offset) in expected) assertEquals(offset, placed(key))
    }

    private fun mount(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.fillMaxSize()) { content() }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun firstFrame(change: () -> Unit) {
        compose.runOnIdle {
            change()
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    // Read the child placement before clipping. The logical layout can already be correct
    // while the animated child is still outside the viewport.
    private fun placed(key: Long): IntOffset {
        val viewport = compose.onNodeWithTag("viewport", useUnmergedTree = true).fetchSemanticsNode()
        val child = compose.onNodeWithTag("tile-$key", useUnmergedTree = true).assertIsDisplayed()
        return (child.fetchSemanticsNode().positionInRoot - viewport.positionInRoot).round()
    }

    @Composable
    private fun ParchmentItemScope.Tile(
        key: Long,
        modifier: Modifier = Modifier,
    ) {
        Box(
            modifier
                .fillMaxSize()
                .animateItem(null, tween(320, easing = LinearEasing), null)
                .background(if (key % 2 == 0L) Color.Blue else Color.Green)
                .testTag("tile-$key"),
        )
    }
}
