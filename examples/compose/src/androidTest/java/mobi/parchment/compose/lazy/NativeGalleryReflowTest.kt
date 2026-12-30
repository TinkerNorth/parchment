// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeGalleryReflowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = ParchmentState()
    private val tiles = mutableMapOf<Long, LayoutCoordinates>()
    private lateinit var panel: LayoutCoordinates
    private lateinit var grid: LayoutCoordinates

    @Test
    fun masonryRestoresEveryTileAfterNarrowingAndAppending() = exercise(masonry = true)

    @Test
    fun justifiedRestoresEveryTileAfterNarrowingAndAppending() = exercise(masonry = false)

    @Test
    fun pinnedMasonryTileReportsItsNewCellAfterScrollingBackIntoView() {
        var width by mutableIntStateOf(1080)
        val ratios = ItemAspectRatios { (60 + (it * 37) % 121) / 100f }
        compose.setContent {
            val density = Density(420f / 160f)
            CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Ltr) {
                LazyParchmentMasonryGrid(
                    ParchmentGridCells.Fixed(3),
                    ratios,
                    with(density) { Modifier.requiredSize(width.toDp(), 2400.toDp()) },
                    state,
                    horizontalSpacing = 8.dp,
                    verticalSpacing = 8.dp,
                ) {
                    items(10_000, key = { it.toLong() }) { index ->
                        if (index == 80) {
                            val container = LocalPinnableContainer.current
                            DisposableEffect(container) {
                                val handle = checkNotNull(container).pin()
                                onDispose { handle.release() }
                            }
                        }
                        Box(Modifier.fillMaxSize().testTag("tile-$index"))
                    }
                }
            }
        }
        move(180, 47f)
        compose.runOnIdle { assertTrue(state.layoutInfo.visibleItemsInfo.any { it.index == 80 }) }
        move(140, -47f)
        compose.runOnIdle {
            assertTrue(state.layoutInfo.visibleItemsInfo.none { it.index == 80 })
            width = 840
        }
        move(110, 47f)
        compose.runOnIdle {
            val item = state.layoutInfo.visibleItemsInfo.single { it.index == 80 }
            assertEquals(287, item.offset.x)
        }
        val node = compose.onNodeWithTag("tile-80", useUnmergedTree = true).fetchSemanticsNode()
        val cell = checkNotNull(node.parent).config[SemanticsProperties.CollectionItemInfo]
        assertEquals(25, cell.rowIndex)
        assertEquals(1, cell.columnIndex)
    }

    private fun move(
        steps: Int,
        delta: Float,
    ) {
        compose.runOnIdle {
            runBlocking { state.scroll { repeat(steps) { assertEquals(delta, scrollBy(delta), 0f) } } }
        }
    }

    private fun exercise(masonry: Boolean) {
        var width by mutableIntStateOf(1080)
        var count by mutableIntStateOf(10_000)
        val ratios = ItemAspectRatios { (60 + (it * 37) % 121) / 100f }
        val content: ParchmentPatternScope.() -> Unit = {
            items(count, key = { it.toLong() }) { index ->
                Box(Modifier.fillMaxSize().onGloballyPositioned { tiles[index.toLong()] = it })
            }
        }
        compose.setContent {
            // Match the gallery trial's 420 dpi measurements even on smaller windows.
            val density = Density(420f / 160f)
            CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Ltr) {
                val size = with(density) { Modifier.requiredSize(1080.toDp(), 2400.toDp()) }
                Box(size.onGloballyPositioned { panel = it }, contentAlignment = Alignment.Center) {
                    val bounds = with(density) { Modifier.requiredWidth(width.toDp()).fillMaxSize() }
                    val surface = bounds.onGloballyPositioned { grid = it }
                    if (masonry) {
                        LazyParchmentMasonryGrid(
                            ParchmentGridCells.Fixed(3),
                            ratios,
                            surface,
                            state,
                            horizontalSpacing = 8.dp,
                            verticalSpacing = 8.dp,
                            content = content,
                        )
                    } else {
                        LazyParchmentJustifiedGrid(220.dp, ratios, surface, state, spacing = 8.dp, content = content)
                    }
                }
            }
        }
        // A single oversized delta stops at the currently packed frontier.
        move(180, 47f)
        compose.runOnIdle { assertEquals(8460L, state.scrollOffsetPixels) }
        val before = placements(1080, 10_000)
        val anchor = compose.runOnIdle { state.firstVisibleItemIndex.toLong() }
        compose.runOnIdle { width = 840 }
        val narrow = placements(840, 10_000)
        assertEquals(before.getValue(anchor).top, narrow.getValue(anchor).top)
        compose.runOnIdle { width = 1080 }
        assertEquals(before, placements(1080, 10_000))
        compose.runOnIdle { count += 1000 }
        assertEquals(before, placements(1080, 11_000))
    }

    private fun placements(
        width: Int,
        count: Int,
    ): Map<Long, IntRect> =
        compose.runOnIdle {
            val inset = (1080 - width) / 2
            val origin = IntOffset(inset, 0)
            assertEquals(IntSize(1080, 2400), panel.size)
            assertEquals(IntSize(width, 2400), grid.size)
            assertEquals(origin, panel.localPositionOf(grid, Offset.Zero).round())
            assertEquals(count, state.layoutInfo.totalItemsCount)
            val placed =
                state.layoutInfo.visibleItemsInfo.associate { item ->
                    val tile = tiles.getValue(item.key)
                    val offset = panel.localPositionOf(tile, Offset.Zero).round()
                    assertEquals("tile ${item.key}", origin + item.offset, offset)
                    assertEquals("tile ${item.key}", item.size, tile.size)
                    item.key to IntRect(offset, tile.size)
                }
            assertEquals(inset, placed.values.minOf { it.left })
            assertEquals(inset, 1080 - placed.values.maxOf { it.right })
            placed
        }
}
