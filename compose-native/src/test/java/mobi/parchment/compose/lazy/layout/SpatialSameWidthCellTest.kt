// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentPatternScope
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
internal class SpatialSameWidthCellTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun masonryRefreshesCellsAfterRatioChanges() = verifyCell(masonry = true)

    @Test
    fun justifiedRefreshesCellsAfterRatioChanges() = verifyCell(masonry = false)

    @Test
    fun justifiedRefreshesCellsAfterAppend() {
        val state = ParchmentState()
        val count = mutableIntStateOf(3)
        val aspects = floatArrayOf(1.61f, 0.77f, 1.14f, 1.51f)
        val ratios = ItemAspectRatios { aspects[it] }
        val tiles: ParchmentPatternScope.() -> Unit = {
            items(count.intValue) { index -> Box(Modifier.fillMaxSize().testTag("tile-$index")) }
        }
        compose.setContent {
            LazyParchmentJustifiedGrid(100.dp, ratios, Modifier.size(200.dp, 250.dp), state, content = tiles)
        }
        val tile = compose.onNodeWithTag("tile-1", useUnmergedTree = true)

        fun cell() = checkNotNull(tile.fetchSemanticsNode().parent).config[SemanticsProperties.CollectionItemInfo]
        assertEquals(0, cell().rowIndex)
        assertEquals(1, cell().columnIndex)
        compose.runOnIdle { count.intValue++ }
        compose.runOnIdle {
            val item = state.layoutInfo.visibleItemsInfo.single { it.index == 1 }
            assertEquals(124, item.offset.y)
            assertEquals(0, item.offset.x)
        }
        assertEquals(1, cell().rowIndex)
        assertEquals(0, cell().columnIndex)
    }

    private fun verifyCell(masonry: Boolean) {
        val state = ParchmentState()
        val count = mutableIntStateOf(100)
        var changed = false
        val ratios =
            ItemAspectRatios { index ->
                when {
                    !changed -> 1f
                    !masonry -> 2f
                    index == 0 -> 0.5f
                    else -> 1f
                }
            }
        val tiles: ParchmentPatternScope.() -> Unit = {
            items(count.intValue) { index -> Box(Modifier.fillMaxSize().testTag("tile-$index")) }
        }
        compose.setContent {
            val modifier = Modifier.size(200.dp, 220.dp)
            if (masonry) {
                LazyParchmentMasonryGrid(ParchmentGridCells.Fixed(2), ratios, modifier, state, content = tiles)
            } else {
                LazyParchmentJustifiedGrid(100.dp, ratios, modifier, state, content = tiles)
            }
        }
        val index = if (masonry) 2 else 1
        val tile = compose.onNodeWithTag("tile-$index", useUnmergedTree = true)

        fun cell() = checkNotNull(tile.fetchSemanticsNode().parent).config[SemanticsProperties.CollectionItemInfo]
        assertEquals(if (masonry) 1 else 0, cell().rowIndex)
        assertEquals(if (masonry) 0 else 1, cell().columnIndex)
        compose.runOnIdle {
            changed = true
            count.intValue++
        }
        compose.runOnIdle {
            val item = state.layoutInfo.visibleItemsInfo.single { it.index == index }
            assertEquals(100, item.offset.y)
            assertEquals(if (masonry) 100 else 0, item.offset.x)
        }
        assertEquals(1, cell().rowIndex)
        assertEquals(if (masonry) 1 else 0, cell().columnIndex)
    }
}
