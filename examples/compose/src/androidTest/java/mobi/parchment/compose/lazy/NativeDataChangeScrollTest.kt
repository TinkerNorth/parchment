// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeDataChangeScrollTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
    private val countState = mutableIntStateOf(240)
    private val prepended = mutableIntStateOf(0)
    private val generation = mutableLongStateOf(0L)
    private val estimates =
        object : ParchmentItemExtentProvider {
            override fun getItemExtent(
                position: Int,
                vertical: Boolean,
            ): Int = if (generation.longValue == 0L) 96 else 144

            override fun getItemExtentGeneration(vertical: Boolean): Long = generation.longValue
        }

    @Test
    fun listScrollsBackWhileItsTailIsRemoved() = checkScroll(Surface.LIST, Edit.TRIM)

    @Test
    fun shelfScrollsBackWhileItsTailIsRemoved() = checkScroll(Surface.SHELF, Edit.TRIM)

    @Test
    fun gridScrollsBackWhileItsTailIsRemoved() = checkScroll(Surface.GRID, Edit.TRIM)

    @Test
    fun listScrollsBackFromTheSameKeyDuringAPrepend() = checkScroll(Surface.LIST, Edit.PREPEND)

    @Test
    fun shelfScrollsBackFromTheSameKeyDuringAPrepend() = checkScroll(Surface.SHELF, Edit.PREPEND)

    @Test
    fun gridScrollsBackFromTheSameKeyDuringAPrepend() = checkScroll(Surface.GRID, Edit.PREPEND)

    @Test
    fun listScrollsBackWhenTheEstimateGenerationChanges() = checkScroll(Surface.LIST, Edit.GENERATION)

    @Test
    fun shelfScrollsBackWhenTheEstimateGenerationChanges() = checkScroll(Surface.SHELF, Edit.GENERATION)

    private fun checkScroll(
        surface: Surface,
        edit: Edit,
    ) {
        showRows(surface, if (edit == Edit.GENERATION) estimates else null)
        compose.runOnIdle { runBlocking { state.scrollToItem(115 * surface.lanes) } }
        assertRow(surface, 115, 0)
        compose.runOnIdle {
            countState.intValue = edit.count
            prepended.intValue = edit.inserted
            if (edit == Edit.GENERATION) generation.longValue = 1L
            runBlocking { state.scroll { assertEquals(-120f, scrollBy(-120f), 0f) } }
            assertEquals(edit.count * surface.lanes, state.layoutInfo.totalItemsCount)
            assertWindow(surface, edit.inserted)
        }
        assertRow(surface, 110, 0)
        assertRow(surface, 114, 96)
        compose.runOnIdle {
            assertWindow(surface, edit.inserted)
            runBlocking { state.scroll { assertEquals(1f, scrollBy(1f), 0f) } }
        }
        assertRow(surface, 110, -1)
        assertRow(surface, 115, 119)
    }

    private fun showRows(
        surface: Surface,
        provider: ParchmentItemExtentProvider?,
    ) {
        val size =
            if (surface == Surface.SHELF) {
                Modifier.fillMaxHeight().width(24.dp)
            } else {
                Modifier.fillMaxWidth().height(24.dp)
            }
        val rows: ParchmentPatternScope.() -> Unit = {
            // Capture the shift once so the previous collection keeps its original keys.
            val shift = prepended.intValue * surface.lanes
            items(countState.intValue * surface.lanes, key = { it.toLong() - shift }) { index ->
                Box(size.testTag("tile-${index - shift}"))
            }
        }
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.requiredSize(120.dp).testTag("viewport")) {
                    val grid = ParchmentGridCells.Fixed(2)
                    when (surface) {
                        Surface.LIST -> {
                            LazyParchmentList(
                                state = state,
                                extentProvider = provider,
                                overscrollEffect = null,
                                content = rows,
                            )
                        }

                        Surface.SHELF -> {
                            LazyParchmentShelf(
                                state = state,
                                extentProvider = provider,
                                overscrollEffect = null,
                                content = rows,
                            )
                        }

                        Surface.GRID -> {
                            LazyParchmentGrid(grid, state = state, overscrollEffect = null, content = rows)
                        }
                    }
                }
            }
        }
    }

    private fun assertWindow(
        surface: Surface,
        inserted: Int,
    ) {
        val first = (110 + inserted) * surface.lanes
        assertEquals(first, state.firstVisibleItemIndex)
        assertEquals(0, state.firstVisibleItemScrollOffset)
        val visible = state.layoutInfo.visibleItemsInfo
        assertEquals(5 * surface.lanes, visible.size)
        visible.forEachIndexed { i, item ->
            assertEquals(first + i, item.index)
            assertEquals(110L * surface.lanes + i, item.key)
            val start = if (surface == Surface.SHELF) item.offset.x else item.offset.y
            assertEquals(24 * (i / surface.lanes), start)
        }
    }

    private fun assertRow(
        surface: Surface,
        row: Int,
        position: Int,
    ) {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode()
        repeat(surface.lanes) { lane ->
            val tag = "tile-${row * surface.lanes + lane}"
            val tile = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val expected = if (surface == Surface.SHELF) IntOffset(position, 0) else IntOffset(60 * lane, position)
            assertEquals(tag, expected, (tile.positionInRoot - viewport.positionInRoot).round())
        }
    }

    private enum class Edit(
        val count: Int,
        val inserted: Int = 0,
    ) {
        TRIM(188),
        PREPEND(250, 10),
        GENERATION(240),
    }

    private enum class Surface(
        val lanes: Int = 1,
    ) {
        LIST,
        SHELF,
        GRID(2),
    }
}
