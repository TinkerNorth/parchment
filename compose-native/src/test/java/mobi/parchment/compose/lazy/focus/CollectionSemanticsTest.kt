// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentList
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
@Config(sdk = [35])
internal class CollectionSemanticsTest {
    @get:Rule
    val compose: ComposeContentTestRule = createComposeRule()

    @Test
    fun gridPublishesBandCountAfterAppend() = verifyGrowth(Grid.FIXED)

    @Test
    fun masonryPublishesRowsPackedWhileScrolling() = verifyGrowth(Grid.MASONRY)

    @Test
    fun justifiedPublishesRowsPackedWhileScrolling() = verifyGrowth(Grid.JUSTIFIED)

    @Test
    fun pageDownFromAFocusedChildAdvancesByTheUnobscuredRows() {
        val state = ParchmentState()
        val start = FocusRequester()
        compose.setContent {
            LazyParchmentList(
                modifier = Modifier.size(96.dp, 192.dp).testTag("list"),
                state = state,
                contentPadding = PaddingValues(top = 48.dp, bottom = 48.dp),
                clipToPadding = true,
            ) {
                items(40) { index ->
                    val focus = if (index == 0) Modifier.focusRequester(start) else Modifier
                    Box(focus.size(48.dp).focusable())
                }
            }
        }
        compose.runOnIdle { assertTrue(start.requestFocus()) }
        compose.onNodeWithTag("list").performKeyInput { pressKey(Key.PageDown) }
        compose.runOnIdle {
            assertEquals(listOf(2, 3), state.layoutInfo.visibleItemsInfo.map { it.index })
        }
    }

    private enum class Grid { FIXED, MASONRY, JUSTIFIED }

    private fun verifyGrowth(grid: Grid) {
        val count = mutableIntStateOf(4)
        val columns = ParchmentGridCells.Fixed(2)
        val ratios = ItemAspectRatios { 1f }
        val modifier = Modifier.size(128.dp, 192.dp).testTag("grid")
        val tiles: ParchmentPatternScope.() -> Unit = {
            items(count.intValue) { Box(Modifier.size(64.dp)) }
        }
        compose.setContent {
            when (grid) {
                Grid.FIXED -> LazyParchmentGrid(columns, modifier, content = tiles)
                Grid.MASONRY -> LazyParchmentMasonryGrid(columns, ratios, modifier, content = tiles)
                Grid.JUSTIFIED -> LazyParchmentJustifiedGrid(64.dp, ratios, modifier, content = tiles)
            }
        }
        val surface = compose.onNodeWithTag("grid", useUnmergedTree = true)
        val initial = surface.fetchSemanticsNode()
        assertEquals(2, initial.config[SemanticsProperties.CollectionInfo].rowCount)
        compose.runOnIdle { count.intValue = 40 }
        val grown = surface.fetchSemanticsNode().config[SemanticsProperties.CollectionInfo]
        assertEquals(if (grid == Grid.FIXED) 20 else -1, grown.rowCount)
        assertEquals(if (grid == Grid.JUSTIFIED) -1 else 2, grown.columnCount)
        surface.performSemanticsAction(SemanticsActions.ScrollToIndex) { jump -> assertTrue(jump(38)) }
        val end = surface.fetchSemanticsNode()
        val lastRow = end.children.maxOf { it.config[SemanticsProperties.CollectionItemInfo].rowIndex }
        assertEquals(19, lastRow)
        assertEquals(lastRow + 1, end.config[SemanticsProperties.CollectionInfo].rowCount)
        assertEquals(2, end.config[SemanticsProperties.CollectionInfo].columnCount)
        compose.runOnIdle { count.intValue = 2 }
        assertEquals(1, surface.fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount)
    }
}
