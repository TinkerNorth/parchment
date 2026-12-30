// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeGridEditsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun replacementAndAppendRepackAFullWidthBanner() = checkEditedTile(Grid.BANDS)

    @Test
    fun replacementAndAppendRepackAPortraitMasonryTile() = checkEditedTile(Grid.MASONRY)

    @Test
    fun replacementAndAppendRepackAJustifiedRow() = checkEditedTile(Grid.JUSTIFIED)

    private fun checkEditedTile(grid: Grid) {
        var ids by mutableStateOf((100L until 140L).toList())
        var fresh by mutableStateOf(false)
        // Keep the same lookup objects so a new lambda cannot accidentally clear the cache.
        val spans = GridSpanSizeLookup { index, lanes -> if (ids[index] == 906L) lanes else 1 }
        val ratios = ItemAspectRatios { index -> if (ids[index] == 906L) 0.5f else 1f }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                key(fresh) {
                    val snapshot = ids
                    val bounds = Modifier.size(128.dp, 320.dp)
                    val columns = ParchmentGridCells.Fixed(2)
                    val content: ParchmentPatternScope.() -> Unit = {
                        items(snapshot.size, key = { snapshot[it] }) { index ->
                            val tile =
                                if (grid == Grid.BANDS) {
                                    Modifier.fillMaxWidth().height(64.dp)
                                } else {
                                    Modifier.fillMaxSize()
                                }
                            Box(tile.testTag("tile-${snapshot[index]}"))
                        }
                    }
                    when (grid) {
                        Grid.BANDS -> LazyParchmentGrid(columns, bounds, spanSizeLookup = spans, content = content)
                        Grid.MASONRY -> LazyParchmentMasonryGrid(columns, ratios, bounds, content = content)
                        Grid.JUSTIFIED -> LazyParchmentJustifiedGrid(64.dp, ratios, bounds, content = content)
                    }
                }
            }
        }
        val original = sizeOf(106)
        compose.runOnIdle { ids = ids.map { if (it == 106L) 906L else it } + 140L }
        val edited = sizeOf(906)
        compose.onNodeWithTag("tile-106", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { fresh = true }
        assertEquals("A live edit must match a fresh grid", sizeOf(906), edited)
        assertNotEquals("The replacement needs a different shape", original, edited)
    }

    private fun sizeOf(id: Long): IntSize =
        compose
            .onNodeWithTag("tile-$id", useUnmergedTree = true)
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .size

    @Test
    fun completingATallFinalRowKeepsItsSignedPositionOnScreen() {
        val state = ParchmentState(initialFirstVisibleItemIndex = 6, initialFirstVisibleItemScrollOffset = 200)
        var count by mutableIntStateOf(7)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(2),
                    modifier = Modifier.size(192.dp, 96.dp).testTag("feed"),
                    state = state,
                ) {
                    items(count, key = { 100L + it }) { index ->
                        val height = if (index >= 6) 480.dp else 96.dp
                        Box(Modifier.fillMaxWidth().height(height).testTag("row-$index"))
                    }
                }
            }
        }
        assertTop(6)
        compose.runOnIdle { count = 8 }
        assertTop(6)
        assertTop(7)
        compose.runOnIdle { assertEquals(8, state.layoutInfo.totalItemsCount) }
    }

    private fun assertTop(index: Int) {
        val tile =
            compose.onNodeWithTag("row-$index", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val top =
            compose
                .onNodeWithTag("feed", useUnmergedTree = true)
                .fetchSemanticsNode()
                .positionInRoot.y
        assertEquals(-200f, tile.positionInRoot.y - top, 0f)
    }

    private enum class Grid { BANDS, MASONRY, JUSTIFIED }
}
