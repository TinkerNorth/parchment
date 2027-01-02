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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToLong

@RunWith(AndroidJUnit4::class)
class NativeDeferredEdgeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // Five rows fit. Clamp the jump to row 495 or row 0 before applying the drag.
    private val tail = Jump(row = 496, offset = 0, drag = -50f, first = 492, position = -22)
    private val start = Jump(row = 1, offset = -36, drag = 40f, first = 1, position = -16)

    @Test
    fun listDragsBackFromTheMeasuredEnd() = checkJump(Surface.LIST, tail, restore = false)

    @Test
    fun shelfDragsBackFromTheMeasuredEnd() = checkJump(Surface.SHELF, tail, restore = false)

    @Test
    fun gridDragsBackFromTheMeasuredEnd() = checkJump(Surface.GRID, tail, restore = false)

    @Test
    fun listDragsForwardFromTheMeasuredStart() = checkJump(Surface.LIST, start, restore = false)

    @Test
    fun shelfDragsForwardFromTheMeasuredStart() = checkJump(Surface.SHELF, start, restore = false)

    @Test
    fun gridDragsForwardFromTheMeasuredStart() = checkJump(Surface.GRID, start, restore = false)

    @Test
    fun listRestoresTheDragFromTheMeasuredEnd() = checkJump(Surface.LIST, tail, restore = true)

    @Test
    fun shelfRestoresTheDragFromTheMeasuredEnd() = checkJump(Surface.SHELF, tail, restore = true)

    @Test
    fun gridRestoresTheDragFromTheMeasuredEnd() = checkJump(Surface.GRID, tail, restore = true)

    @Test
    fun listRestoresTheDragFromTheMeasuredStart() = checkJump(Surface.LIST, start, restore = true)

    @Test
    fun shelfRestoresTheDragFromTheMeasuredStart() = checkJump(Surface.SHELF, start, restore = true)

    @Test
    fun gridRestoresTheDragFromTheMeasuredStart() = checkJump(Surface.GRID, start, restore = true)

    @Test
    fun gridRejectsFractionalMovementPastTheMeasuredEnd() {
        val jump = Jump(row = 496, offset = 0, drag = 5.75f, first = 495, position = 0)
        val state = performJump(Surface.GRID, jump, restore = false)
        compose.runOnIdle {
            assertFalse(state.canScrollForward)
            assertEquals(0f, state.dispatchRawDelta(0.25f), 0f)
            assertEquals(-1f, state.dispatchRawDelta(-1f), 0f)
        }
        assertFirstRow(Surface.GRID, state, 494, -23)
    }

    @Test
    fun listRejectsFractionalMovementPastTheMeasuredStart() {
        val jump = Jump(row = 6, offset = 0, drag = -145.75f, first = 0, position = 0)
        val state = performJump(Surface.LIST, jump, restore = false)
        compose.runOnIdle {
            assertFalse(state.canScrollBackward)
            assertEquals(0f, state.dispatchRawDelta(-0.25f), 0f)
            assertEquals(1f, state.dispatchRawDelta(1f), 0f)
        }
        assertFirstRow(Surface.LIST, state, 0, -1)
    }

    private fun checkJump(
        surface: Surface,
        jump: Jump,
        restore: Boolean,
    ) {
        val state = performJump(surface, jump, restore)
        compose.runOnIdle { assertEquals(1f, state.dispatchRawDelta(1f), 0f) }
        assertFirstRow(surface, state, jump.first, jump.position - 1)
    }

    private fun performJump(
        surface: Surface,
        jump: Jump,
        restore: Boolean,
    ): ParchmentState {
        val restoration = StateRestorationTester(compose)
        lateinit var state: ParchmentState
        var visible by mutableStateOf(true)
        restoration.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.requiredSize(120.dp).testTag("viewport")) {
                    state = rememberParchmentState(250 * surface.lanes)
                    state.prefetchConfig = ParchmentPrefetchConfig.Disabled
                    val resize =
                        Modifier.layout { measurable, constraints ->
                            if (!visible) return@layout layout(0, 0) {}
                            val child = measurable.measure(constraints)
                            layout(child.width, child.height) { child.place(0, 0) }
                        }
                    Tiles(surface, resize, state)
                }
            }
        }
        val original = compose.runOnIdle { state }
        assertFirstRow(surface, original, 250, 0)
        compose.runOnIdle {
            visible = false
            runBlocking { state.scrollToItem(jump.row * surface.lanes, jump.offset) }
            val requested = state.scrollOffsetPixels
            assertEquals(jump.drag, state.dispatchRawDelta(jump.drag), 0f)
            assertEquals(requested + jump.drag.roundToLong(), state.scrollOffsetPixels)
            assertEquals(250 * surface.lanes, state.firstVisibleItemIndex)
        }
        if (restore) restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            if (restore) assertNotSame(original, state)
            visible = true
        }
        assertFirstRow(surface, state, jump.first, jump.position)
        return state
    }

    @Composable
    private fun Tiles(
        surface: Surface,
        modifier: Modifier,
        state: ParchmentState,
    ) {
        val row = Modifier.fillMaxWidth().height(24.dp)
        when (surface) {
            Surface.LIST -> {
                LazyParchmentList(modifier, state, overscrollEffect = null) {
                    items(500, key = { it.toLong() }) { Box(row.testTag("tile-$it")) }
                }
            }

            Surface.SHELF -> {
                LazyParchmentShelf(modifier, state, overscrollEffect = null) {
                    val tile = Modifier.fillMaxHeight().width(24.dp)
                    items(500, key = { it.toLong() }) { Box(tile.testTag("tile-$it")) }
                }
            }

            Surface.GRID -> {
                LazyParchmentGrid(ParchmentGridCells.Fixed(2), modifier, state, overscrollEffect = null) {
                    items(1_000, key = { it.toLong() }) { Box(row.testTag("tile-$it")) }
                }
            }
        }
    }

    private fun assertFirstRow(
        surface: Surface,
        state: ParchmentState,
        row: Int,
        position: Int,
    ) {
        val first = row * surface.lanes
        compose.runOnIdle {
            assertEquals(first, state.firstVisibleItemIndex)
            assertEquals(-position, state.firstVisibleItemScrollOffset)
        }
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode()
        repeat(surface.lanes) { lane ->
            val tag = "tile-${first + lane}"
            val tile = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val expected = if (surface == Surface.SHELF) IntOffset(position, 0) else IntOffset(60 * lane, position)
            assertEquals(tag, expected, (tile.positionInRoot - viewport.positionInRoot).round())
        }
    }

    private enum class Surface(
        val lanes: Int = 1,
    ) {
        LIST,
        SHELF,
        GRID(2),
    }

    private data class Jump(
        val row: Int,
        val offset: Int,
        val drag: Float,
        val first: Int,
        val position: Int,
    )
}
