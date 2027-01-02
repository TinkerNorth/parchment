// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LocalPinnableContainer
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
internal class SpatialPinnedCellTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun masonryRetainsTheCellOfAPinnedItemAcrossAResize() = verifyCell(masonry = true)

    @Test
    fun justifiedRetainsTheCellOfAPinnedItemAcrossAResize() = verifyCell(masonry = false)

    private fun verifyCell(masonry: Boolean) {
        val state = ParchmentState(12)
        val width = mutableIntStateOf(if (masonry) 300 else 180)
        val ratios = ItemAspectRatios { 1f }
        val tiles: ParchmentPatternScope.() -> Unit = {
            items(100) { index ->
                if (index == 14) {
                    val container = LocalPinnableContainer.current
                    DisposableEffect(container) {
                        val handle = checkNotNull(container).pin()
                        onDispose { handle.release() }
                    }
                }
                Box(Modifier.fillMaxSize().testTag("tile-$index"))
            }
        }
        compose.setContent {
            val modifier = Modifier.size(width.intValue.dp, 175.dp)
            if (masonry) {
                LazyParchmentMasonryGrid(ParchmentGridCells.Fixed(3), ratios, modifier, state, content = tiles)
            } else {
                LazyParchmentJustifiedGrid(100.dp, ratios, modifier, state, content = tiles)
            }
        }
        compose.runOnIdle {
            assertTrue(state.layoutInfo.visibleItemsInfo.any { it.index == 14 })
            assertTrue(state.dispatchRawDelta(-1_000f) < 0f)
        }
        compose.runOnIdle { width.intValue = if (masonry) 180 else 300 }
        compose.runOnIdle {
            assertTrue(state.layoutInfo.visibleItemsInfo.none { it.index == 14 })
            val step = if (masonry) 60f else 100f
            repeat(4) { assertEquals(step, state.dispatchRawDelta(step)) }
        }
        compose.runOnIdle { assertTrue(state.layoutInfo.visibleItemsInfo.any { it.index == 14 }) }
        val tile = compose.onNodeWithTag("tile-14", useUnmergedTree = true).fetchSemanticsNode()
        val cell = checkNotNull(tile.parent).config[SemanticsProperties.CollectionItemInfo]
        assertEquals(4, cell.rowIndex)
        assertEquals(2, cell.columnIndex)
    }
}
