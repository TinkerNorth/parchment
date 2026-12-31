// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeNavigationRestoreTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val keys = (100L..107L).toList()

    @Test
    fun masonryRatioCallbackReplacesANavigationActionAtTheRequestedEdge() {
        val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
        var armed = false
        val ratios =
            ItemAspectRatios {
                if (armed) {
                    armed = false
                    runBlocking { state.scrollToItem(41, -9) }
                }
                1f
            }
        compose.setContent {
            Viewport {
                LazyParchmentMasonryGrid(
                    columns = ParchmentGridCells.Fixed(2),
                    aspectRatios = ratios,
                    modifier = Modifier.testTag("masonry"),
                    state = state,
                    overscrollEffect = null,
                ) {
                    items(60, key = { 100L + it }) { Tile(100L + it) }
                }
            }
        }
        assertTile(100)
        val grid = compose.onNodeWithTag("masonry")
        grid.performSemanticsAction(SemanticsActions.ScrollToIndex) { jump ->
            armed = true
            assertFalse(jump(24))
            assertFalse(armed)
        }
        assertTile(140, y = 9)
        assertTile(141, x = 80, y = 9)
        assertTile(142, y = 89)
        grid.performSemanticsAction(SemanticsActions.ScrollToIndex) { jump -> assertTrue(jump(6)) }
        assertTile(106)
    }

    @Test
    fun pagerFollowsTheNearestPageAcrossReordersAndLeavingCircularMode() {
        val state = ParchmentState(2, -24)
        var pages by mutableStateOf(keys)
        var circular by mutableStateOf(true)
        compose.setContent {
            Viewport {
                LazyParchmentPager(state = state, circular = circular, overscrollEffect = null) {
                    items(pages, key = { it }) { Tile(it) }
                }
            }
        }
        // The previous page is first visible. The nearer page owns the reading position.
        assertTile(101, x = -136)
        assertTile(102, x = 24)
        compose.runOnIdle { pages = keys.reversed() }
        assertTile(103, x = -136)
        assertTile(102, x = 24)
        compose.runOnIdle { circular = false }
        assertTile(102, x = 24)
        compose.runOnIdle {
            assertEquals(5 * 160L - 24, state.scrollOffsetPixels)
            runBlocking { state.scrollToItem(5, 24) }
        }
        assertTile(102, x = -24)
        compose.runOnIdle { pages = keys }
        assertTile(102, x = -24)
        assertTile(103, x = 136)
    }

    @Test
    fun pagerAppliesUserInputFromTheReorderedPage() {
        checkReorderedScroll { state, pages ->
            LazyParchmentPager(state = state, overscrollEffect = null, content = pages)
        }
    }

    @Test
    fun carouselAppliesUserInputFromTheReorderedCard() {
        checkReorderedScroll { state, cards ->
            LazyParchmentCarousel(
                state = state,
                preset = ParchmentCarouselPreset.FULL_SCREEN,
                options = ParchmentCarouselOptions(itemMaskParallaxFactor = 0f),
                overscrollEffect = null,
                content = cards,
            )
        }
    }

    private fun checkReorderedScroll(surface: @Composable (ParchmentState, ParchmentPatternScope.() -> Unit) -> Unit) {
        val state = ParchmentState(2, 16)
        var pages by mutableStateOf(keys)
        compose.setContent {
            Viewport {
                surface(state) { items(pages, key = { it }) { Tile(it) } }
            }
        }
        assertTile(102, x = -16)

        fun move(
            order: List<Long>,
            delta: Float,
            expectedX: Int,
        ) {
            compose.runOnIdle {
                runBlocking {
                    state.scroll(MutatePriority.UserInput) {
                        // Keep the edit and input in the same frame, before Compose can measure the new order.
                        pages = order
                        assertEquals(delta, scrollBy(delta), 0f)
                        assertEquals(order.indexOf(102L) * 160L - expectedX, state.scrollOffsetPixels)
                        assertEquals(delta > 0f, state.lastScrolledForward)
                    }
                }
            }
            assertTile(102, x = expectedX)
        }

        // The key moves to a higher index while input goes backward, then the reverse.
        move(keys.reversed(), delta = -56f, expectedX = 40)
        assertTile(103, x = -120)
        move(keys, delta = 80f, expectedX = -40)
        assertTile(103, x = 120)
    }

    @Test
    fun pagerUsesTheResizedWidthForPageDown() {
        checkPageDown(LayoutDirection.Ltr) { modifier, state, pages ->
            LazyParchmentPager(modifier = modifier, state = state, overscrollEffect = null, content = pages)
        }
    }

    @Test
    fun carouselUsesTheResizedWidthForPageDownInRtl() {
        checkPageDown(LayoutDirection.Rtl) { modifier, state, cards ->
            LazyParchmentCarousel(
                modifier = modifier,
                state = state,
                preset = ParchmentCarouselPreset.FULL_SCREEN,
                overscrollEffect = null,
                content = cards,
            )
        }
    }

    @Test
    fun skippedPagerDoesNotReplayPageDownAtTheOldWidth() {
        checkPageDown(LayoutDirection.Ltr, skip = true) { modifier, state, pages ->
            LazyParchmentPager(modifier = modifier, state = state, overscrollEffect = null, content = pages)
        }
    }

    @Test
    fun skippedCarouselDoesNotReplayPageDownAtTheOldWidthInRtl() {
        checkPageDown(LayoutDirection.Rtl, skip = true) { modifier, state, cards ->
            LazyParchmentCarousel(
                modifier = modifier,
                state = state,
                preset = ParchmentCarouselPreset.FULL_SCREEN,
                overscrollEffect = null,
                content = cards,
            )
        }
    }

    private fun checkPageDown(
        direction: LayoutDirection,
        skip: Boolean = false,
        surface: @Composable (Modifier, ParchmentState, ParchmentPatternScope.() -> Unit) -> Unit,
    ) {
        val expectedIndex = if (direction == LayoutDirection.Ltr) 3 else 1
        val state = ParchmentState(2)
        val focus = FocusRequester()
        var width by mutableIntStateOf(160)
        lateinit var view: View
        compose.setContent {
            Viewport {
                view = LocalView.current
                val resize =
                    Modifier.layout { measurable, constraints ->
                        if (width == 0) return@layout layout(0, 0) {}
                        val child = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
                        layout(child.width, child.height) { child.place(0, 0) }
                    }
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    surface(resize, state) {
                        items(keys, key = { it }) { key ->
                            val target = if (key == 102L) Modifier.focusRequester(focus) else Modifier
                            Tile(key, target.focusable())
                        }
                    }
                }
            }
        }
        compose.runOnIdle { assertTrue(focus.requestFocus()) }
        assertTile(102)
        compose.runOnIdle {
            // The new width first reaches the controller during the key's synchronous measurement.
            width = if (skip) 0 else 80
            assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN)))
            assertEquals(if (skip) 320L else expectedIndex * 80L, state.scrollOffsetPixels)
        }
        if (skip) {
            compose.runOnIdle {
                // A key passed to Foundation can execute asynchronously at the earlier width.
                assertEquals(320L, state.scrollOffsetPixels)
                width = 80
            }
            assertTile(102)
            compose.runOnIdle { assertEquals(160L, state.scrollOffsetPixels) }
        } else {
            assertTile(keys[expectedIndex])
        }
    }

    @Test
    fun missingPrefixAtAnOffscreenFocusedRowKeepsTheJumpAndNextDrag() {
        val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
        val focus = FocusRequester()
        var rows by mutableStateOf((100L until 1_600L).toList())
        val estimates = missingPrefixEstimates(40)
        compose.setContent {
            Viewport {
                LazyParchmentList(state = state, extentProvider = estimates, overscrollEffect = null) {
                    items(rows, key = { it }) { key ->
                        val target = if (key == 100L) Modifier.focusRequester(focus).focusable() else Modifier
                        Tile(key, target.height(128.dp))
                    }
                }
            }
        }
        compose.runOnIdle { assertTrue(focus.requestFocus()) }
        assertTile(100)
        compose.runOnIdle {
            // Move the focused key offscreen and jump before the next layout.
            rows = rows.toMutableList().apply { add(40, removeAt(0)) }
            runBlocking { state.scrollToItem(1_200, 20) }
            assertEquals(1_200, state.firstVisibleItemIndex)
            assertEquals(20, state.firstVisibleItemScrollOffset)
        }
        assertTile(1_300, y = -20)
        compose.onNodeWithTag("tile-100", useUnmergedTree = true).assertIsFocused()
        compose.runOnIdle { assertEquals(5f, state.dispatchRawDelta(5f), 0f) }
        assertTile(1_300, y = -25)
    }

    @Test
    fun jumpingPastANestedHeaderWithAMissingPrefixKeepsTheRequestedEdge() {
        val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
        val estimates = missingPrefixEstimates(41)
        compose.setContent {
            Viewport {
                LazyParchmentList(state = state, extentProvider = estimates, overscrollEffect = null) {
                    items(40, key = { it.toLong() }) { Tile(it.toLong(), Modifier.height(144.dp)) }
                    stickyHeader(40L) { Tile(40, Modifier.height(24.dp)) }
                    nestedStickyHeader(41L) { Tile(41, Modifier.height(16.dp)) }
                    items(1_458, key = { 42L + it }) { Tile(42L + it, Modifier.height(144.dp)) }
                }
            }
        }
        compose.runOnIdle {
            runBlocking { state.scrollToItem(1_200, 20) }
            assertEquals(1_200, state.firstVisibleItemIndex)
            assertEquals(20, state.firstVisibleItemScrollOffset)
        }
        assertTile(40)
        assertTile(41, y = 24)
        assertTile(1_200, y = -20)
    }

    @Test
    fun appendAndPrependJumpsUseTheEditedIndicesWhileTheOldRowIsStillVisible() {
        val state = ParchmentState(4, 7)
        var rows by mutableStateOf(keys)
        mountList(state) { rows }
        assertTile(104, y = -7)
        compose.runOnIdle {
            rows = keys + (108L..116L)
            runBlocking { state.scrollToItem(11, 11) }
        }
        assertTile(111, y = -11)
        assertTile(112, y = 53)
        compose.runOnIdle {
            rows = listOf(98L, 99L) + rows
            runBlocking { state.scrollToItem(14, -13) }
        }
        assertTile(111, y = -51)
        assertTile(112, y = 13)
        compose.runOnIdle {
            assertEquals(13, state.firstVisibleItemIndex)
            assertEquals(51, state.firstVisibleItemScrollOffset)
        }
    }

    @Test
    fun pagerKeepsPixelsAcceptedWhileItsLayoutWasSkipped() {
        deferScroll { modifier, state, pages ->
            LazyParchmentPager(modifier = modifier, state = state, overscrollEffect = null, content = pages)
        }
    }

    @Test
    fun rejectedRevealPreservesPixelsWhileThePagerSkipsLayout() {
        deferScroll(rejectReveal = true) { modifier, state, pages ->
            LazyParchmentPager(modifier = modifier, state = state, overscrollEffect = null, content = pages)
        }
    }

    @Test
    fun carouselKeepsPixelsAcceptedWhileItsLayoutWasSkipped() {
        deferScroll { modifier, state, cards ->
            LazyParchmentCarousel(
                modifier = modifier,
                state = state,
                preset = ParchmentCarouselPreset.FULL_SCREEN,
                options = ParchmentCarouselOptions(itemMaskParallaxFactor = 0f),
                overscrollEffect = null,
                content = cards,
            )
        }
    }

    private fun deferScroll(
        rejectReveal: Boolean = false,
        surface: @Composable (Modifier, ParchmentState, ParchmentPatternScope.() -> Unit) -> Unit,
    ) {
        val state = ParchmentState(2)
        var width by mutableIntStateOf(160)
        compose.setContent {
            Viewport {
                val resize =
                    Modifier.layout { measurable, constraints ->
                        if (width == 0) return@layout layout(0, 0) {}
                        val child = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
                        layout(child.width, child.height) { child.place(0, 0) }
                    }
                surface(resize, state) { items(keys, key = { it }) { Tile(it) } }
            }
        }
        assertTile(102)
        compose.runOnIdle {
            width = 0
            assertEquals(24f, state.dispatchRawDelta(24f), 0f)
            assertEquals(344L, state.scrollOffsetPixels)
        }
        compose.runOnIdle {
            assertEquals(160, state.layoutInfo.viewportSize.width)
            if (rejectReveal) {
                val outcome = runBlocking { state.revealItem(-1L, animate = false) }
                assertEquals(ParchmentScrollOutcome.TARGET_REMOVED, outcome)
                assertEquals(344L, state.scrollOffsetPixels)
            }
            width = 80
        }
        assertTile(102, x = -24)
        assertTile(103, x = 56)
        compose.runOnIdle { assertEquals(184L, state.scrollOffsetPixels) }
    }

    @Test
    fun revealingAPreviouslyVisibleRowChecksItsNewLocationBeforeReportingCompletion() {
        val state = ParchmentState(1)
        var rows by mutableStateOf(keys)
        mountList(state) { rows }
        assertTile(102, y = 64)
        compose.runOnIdle {
            rows = keys.toMutableList().apply { add(6, removeAt(2)) }
            val result = runBlocking { state.revealItem(102L, animate = false) }
            assertEquals(ParchmentScrollOutcome.COMPLETED, result)
        }
        assertTile(102, y = 0)
        assertTile(107, y = 64)
    }

    @Test
    fun carouselKeepsSignedProgressAcrossSaveLoadingReorderAndSpacingChanges() {
        val restoration = StateRestorationTester(compose)
        lateinit var state: ParchmentState
        lateinit var cards: MutableState<List<Long>>
        var spacing by mutableIntStateOf(40)
        restoration.setContent {
            cards = remember { mutableStateOf(emptyList()) }
            state = rememberParchmentState()
            Viewport {
                LazyParchmentCarousel(
                    state = state,
                    preset = ParchmentCarouselPreset.FULL_SCREEN,
                    spacing = spacing.dp,
                    options = ParchmentCarouselOptions(itemMaskParallaxFactor = 0f),
                    overscrollEffect = null,
                ) {
                    items(cards.value, key = { it }) { Tile(it) }
                }
            }
        }
        compose.runOnIdle { cards.value = keys }
        compose.runOnIdle { runBlocking { state.scrollToItem(3, -50) } }
        assertTile(103, x = 50)
        val original = compose.runOnIdle { state }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertNotSame(original, state)
            assertEquals(0, state.layoutInfo.totalItemsCount)
            spacing = 0
            cards.value = keys.reversed()
        }
        // A quarter of the 200 px step becomes a quarter of the 160 px step.
        assertTile(104, x = -120)
        assertTile(103, x = 40)
        compose.runOnIdle { runBlocking { state.scrollToItem(4, 40) } }
        assertTile(103, x = -40)
        compose.runOnIdle { spacing = 40 }
        assertTile(103, x = -50)
        assertTile(102, x = 150)
    }

    private fun missingPrefixEstimates(missing: Int): ParchmentItemExtentProvider =
        object : ParchmentItemExtentProvider {
            override fun getItemExtent(
                position: Int,
                vertical: Boolean,
            ): Int = 32

            override fun getItemExtentPrefix(
                count: Int,
                vertical: Boolean,
            ): Long = if (count == missing) -1L else 96L * count
        }

    private fun mountList(
        state: ParchmentState,
        rows: () -> List<Long>,
    ) {
        val estimates = ParchmentItemExtentProvider { _, _ -> 64 }
        compose.setContent {
            Viewport {
                LazyParchmentList(state = state, extentProvider = estimates, overscrollEffect = null) {
                    // Read edits in the item builder so the provider sees them before the next frame.
                    items(rows(), key = { it }) { Tile(it, Modifier.height(64.dp)) }
                }
            }
        }
    }

    @Composable
    private fun Viewport(content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalDensity provides Density(1f),
            LocalLayoutDirection provides LayoutDirection.Ltr,
        ) {
            Box(Modifier.requiredSize(160.dp, 128.dp).testTag("viewport")) { content() }
        }
    }

    @Composable
    private fun Tile(
        key: Long,
        modifier: Modifier = Modifier,
    ) {
        Box(modifier.fillMaxSize().testTag("tile-$key"))
    }

    private fun assertTile(
        key: Long,
        x: Int = 0,
        y: Int = 0,
    ) {
        val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode()
        val tile = compose.onNodeWithTag("tile-$key", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        assertEquals("tile $key", IntOffset(x, y), (tile.positionInRoot - viewport.positionInRoot).round())
    }
}
