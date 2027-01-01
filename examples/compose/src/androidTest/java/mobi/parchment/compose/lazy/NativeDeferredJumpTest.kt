// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeDeferredJumpTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val keys = (100L..107L).toList()
    private val estimates = ParchmentItemExtentProvider { _, _ -> 64 }
    private val ratios = ItemAspectRatios { 1f }
    private val columns = ParchmentGridCells.Fixed(1)
    private val tiles: ParchmentPatternScope.() -> Unit = {
        items(keys, key = { it }) { Box(Modifier.fillMaxSize().testTag("tile-$it")) }
    }

    @Test
    fun listRestoresTheDragAfterAJump() = checkList(circular = false)

    @Test
    fun circularListRestoresTheDragAfterAJump() = checkList(circular = true)

    private fun checkList(circular: Boolean) {
        checkSavedJump { resize, state ->
            LazyParchmentList(resize, state, extentProvider = estimates, circular = circular, overscrollEffect = null) {
                items(keys, key = { it }) { Box(Modifier.height(64.dp).fillMaxSize().testTag("tile-$it")) }
            }
        }
    }

    @Test
    fun shelfRestoresTheDragAfterAJump() {
        checkSavedJump(horizontal = true) { resize, state ->
            LazyParchmentShelf(resize, state, extentProvider = estimates, overscrollEffect = null) {
                items(keys, key = { it }) { Box(Modifier.width(64.dp).fillMaxSize().testTag("tile-$it")) }
            }
        }
    }

    @Test
    fun gridRestoresTheDragAfterAJump() {
        checkSavedJump { resize, state ->
            LazyParchmentGrid(columns, resize, state, overscrollEffect = null) {
                items(keys, key = { it }) { Box(Modifier.height(96.dp).fillMaxSize().testTag("tile-$it")) }
            }
        }
    }

    @Test
    fun masonryRestoresTheDragAfterAJump() {
        checkSavedJump { resize, state ->
            LazyParchmentMasonryGrid(columns, ratios, resize, state, overscrollEffect = null, content = tiles)
        }
    }

    @Test
    fun justifiedGridRestoresTheDragAfterAJump() {
        checkSavedJump { resize, state ->
            LazyParchmentJustifiedGrid(160.dp, ratios, resize, state, overscrollEffect = null, content = tiles)
        }
    }

    @Test
    fun patternRestoresTheDragAfterAJump() = checkPattern(circular = false)

    @Test
    fun circularPatternRestoresTheDragAfterAJump() = checkPattern(circular = true)

    private fun checkPattern(circular: Boolean) {
        val pattern = ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1)))
        checkSavedJump { resize, state ->
            LazyParchmentPattern(pattern, resize, state, circular = circular, overscrollEffect = null, content = tiles)
        }
    }

    @Test
    fun pagerRestoresTheDragAfterAJump() {
        checkSavedJump(horizontal = true) { resize, state ->
            LazyParchmentPager(resize, state, overscrollEffect = null, content = tiles)
        }
    }

    @Test
    fun carouselRestoresTheDragAfterAJump() {
        checkSavedJump(horizontal = true) { resize, state ->
            LazyParchmentCarousel(
                modifier = resize,
                state = state,
                preset = ParchmentCarouselPreset.FULL_SCREEN,
                options = ParchmentCarouselOptions(itemMaskParallaxFactor = 0f),
                overscrollEffect = null,
                content = tiles,
            )
        }
    }

    private fun checkSavedJump(
        horizontal: Boolean = false,
        surface: @Composable (Modifier, ParchmentState) -> Unit,
    ) {
        val restoration = StateRestorationTester(compose)
        lateinit var state: ParchmentState
        var visible by mutableStateOf(true)
        restoration.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                Box(Modifier.requiredSize(160.dp, 128.dp).testTag("viewport")) {
                    state = rememberParchmentState(2)
                    val resize =
                        Modifier.layout { measurable, constraints ->
                            // Leave the collection mounted but skip its measurement until after recreation.
                            if (!visible) return@layout layout(0, 0) {}
                            val child = measurable.measure(constraints)
                            layout(child.width, child.height) { child.place(0, 0) }
                        }
                    surface(resize, state)
                }
            }
        }
        assertTile(102, IntOffset.Zero)
        val original = state
        compose.runOnIdle {
            visible = false
            runBlocking { state.scrollToItem(3, 7) }
            val requested = state.scrollOffsetPixels
            assertEquals(5f, state.dispatchRawDelta(5f), 0f)
            assertEquals(requested + 5, state.scrollOffsetPixels)
            assertEquals(2, state.firstVisibleItemIndex)
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertNotSame(original, state)
            visible = true
        }
        assertTile(103, if (horizontal) IntOffset(-12, 0) else IntOffset(0, -12))
    }

    private fun assertTile(
        key: Long,
        expected: IntOffset,
    ) {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode()
        val tile = compose.onNodeWithTag("tile-$key", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        assertEquals("tile $key", expected, (tile.positionInRoot - viewport.positionInRoot).round())
    }
}
