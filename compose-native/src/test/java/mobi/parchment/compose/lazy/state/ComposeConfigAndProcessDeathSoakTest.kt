// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentChromeScrollState
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentParallaxStage
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentPatternScope
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.rememberParchmentAccordionState
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class ComposeConfigAndProcessDeathSoakTest {
    @get:Rule
    public val compose: ComposeContentTestRule = createComposeRule()

    @Test
    public fun deckRestoresTopAndBoundedUndoAfterAnEmptyLoadingFrame() {
        val restoration = StateRestorationTester(compose)
        lateinit var deck: ParchmentCardDeckState
        lateinit var rows: MutableIntState
        restoration.setContent {
            rows = remember { mutableIntStateOf(0) }
            deck = rememberParchmentCardDeckState()
            LazyParchmentCardDeck(state = deck) {
                items(rows.intValue) { Box(Modifier.fillMaxSize()) }
            }
        }
        compose.runOnIdle { rows.intValue = 100 }
        compose.runOnIdle { repeat(75) { deck.dismiss(ParchmentCardSwipeDirection.LEFT) } }
        val before = compose.runOnIdle { deck }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertNotSame(before, deck)
            assertEquals(0, rows.intValue)
            rows.intValue = 100
        }
        compose.runOnIdle {
            assertEquals(75, deck.topIndex)
            assertEquals(64, deck.dismissedCount)
            assertTrue(deck.undo())
            assertEquals(74, deck.topIndex)
        }
    }

    @Test
    public fun repeatedRtlAndFontScaleChangesKeepEveryAnchorAcrossLoadingAndZeroSize() {
        val restoration = StateRestorationTester(compose)
        var large by mutableStateOf(false)
        var collapsed by mutableStateOf(false)
        val states = mutableMapOf<Layout, ParchmentState>()
        lateinit var rows: MutableIntState
        restoration.setContent {
            rows = remember { mutableIntStateOf(0) }
            val direction = if (large) LayoutDirection.Rtl else LayoutDirection.Ltr
            val config =
                DeviceConfigurationOverride.DarkMode(large) then
                    DeviceConfigurationOverride.LayoutDirection(direction) then
                    DeviceConfigurationOverride.FontScale(if (large) 2f else 0.85f)
            DeviceConfigurationOverride(config) {
                Box(Modifier.size(if (collapsed) 0.dp else 192.dp)) {
                    for (layout in Layout.entries) {
                        val state = rememberParchmentState()
                        states[layout] = state
                        Collection(layout, state, rows.intValue)
                    }
                }
            }
        }
        compose.runOnIdle { rows.intValue = 64 }
        repeat(4) { pass ->
            val target = 12 + pass * 4
            compose.runOnIdle { runBlocking { states.values.forEach { it.scrollToItem(target, 7) } } }
            val before = compose.runOnIdle { states.toMap() }
            compose.runOnIdle {
                checkAnchors(before, target)
                large = !large
                collapsed = true
            }
            compose.runOnIdle {
                for ((layout, state) in states) {
                    assertTrue(layout.name, state.scrollOffsetPixels > 0L)
                    assertEquals(layout.name, 0, state.layoutInfo.viewportSize.height)
                }
            }
            restoration.emulateSavedInstanceStateRestore()
            compose.runOnIdle {
                assertEquals(0, rows.intValue)
                for ((layout, state) in states) assertNotSame(layout.name, before[layout], state)
                collapsed = false
            }
            compose.runOnIdle {
                for ((layout, state) in states) assertEquals(layout.name, 0, state.layoutInfo.totalItemsCount)
                rows.intValue = 64
            }
            compose.runOnIdle { checkAnchors(states, target) }
        }
    }

    @Test
    public fun jumpRequestedDuringLoadingSurvivesASecondSaveBeforeDataArrives() {
        val restoration = StateRestorationTester(compose)
        lateinit var state: ParchmentState
        lateinit var rows: MutableIntState
        restoration.setContent {
            rows = remember { mutableIntStateOf(0) }
            state = rememberParchmentState()
            Collection(Layout.LIST, state, rows.intValue)
        }
        compose.runOnIdle { rows.intValue = 64 }
        compose.runOnIdle { runBlocking { state.scrollToItem(9, 3) } }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { runBlocking { state.scrollToItem(27, 11) } }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { rows.intValue = 64 }
        compose.runOnIdle {
            assertEquals(27, state.firstVisibleItemIndex)
            assertEquals(11, state.firstVisibleItemScrollOffset)
        }
    }

    @Test
    public fun accordionRestoresOnlyTheBoundedPrefixOfExpandedKeys() {
        val restoration = StateRestorationTester(compose)
        lateinit var accordion: ParchmentAccordionState
        restoration.setContent { accordion = rememberParchmentAccordionState() }
        compose.runOnIdle { accordion.expandAll((1L..101L).toList()) }
        compose.runOnIdle { assertEquals(101, accordion.expandedKeys.size) }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertEquals((1L..64L).toSet(), accordion.expandedKeys) }
    }

    @Test
    public fun chromeKeepsItsHiddenStateAfterRestoreBelowTheHideThreshold() {
        val restoration = StateRestorationTester(compose)
        lateinit var chrome: ParchmentChromeScrollState
        lateinit var state: ParchmentState
        restoration.setContent {
            state = rememberParchmentState()
            chrome = rememberParchmentChromeScrollState(state, hideThreshold = 64.dp, showThreshold = 64.dp)
            Collection(Layout.LIST, state, 64)
        }
        compose.runOnIdle { state.dispatchRawDelta(with(compose.density) { 80.dp.toPx() }) }
        compose.runOnIdle { state.dispatchRawDelta(with(compose.density) { -32.dp.toPx() }) }
        compose.runOnIdle { assertFalse(chrome.isFloatingChromeVisible) }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertFalse(chrome.isFloatingChromeVisible) }
    }

    @Test
    public fun explicitAutoPlayPausePersistsAndCanBeResumed() {
        val restoration = StateRestorationTester(compose)
        lateinit var play: ParchmentAutoPlayController
        restoration.setContent {
            val state = rememberParchmentState()
            play = rememberParchmentAutoPlayController(state, intervalMillis = 60_000L)
            Collection(Layout.PAGER, state, 1)
        }
        compose.runOnIdle {
            assertFalse(play.isPaused)
            play.pause()
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertTrue(play.isPaused)
            play.resume()
            assertFalse(play.isPaused)
        }
    }

    @Test
    public fun zoomRestoresTheClosestNewColumnCountInsteadOfTheOldTierIndex() {
        val restoration = StateRestorationTester(compose)
        lateinit var zoom: ParchmentPinchZoomState
        var landscape = false
        restoration.setContent {
            val tiers = if (landscape) ParchmentPinchColumnTiers(2, 3, 5, 7) else ParchmentPinchColumnTiers(1, 3, 4, 6)
            zoom = rememberParchmentPinchZoomState(tiers, initialColumns = 1)
            val state = rememberParchmentState()
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(zoom.columnCount),
                state = state,
                modifier = Modifier.parchmentPinchToZoom(state, zoom),
            ) {
                items(30) { Box(Modifier.height(44.dp)) }
            }
        }
        compose.runOnIdle { assertTrue(zoom.setColumnCount(4)) }
        landscape = true
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertEquals(3, zoom.columnCount) }
    }

    private fun checkAnchors(
        states: Map<Layout, ParchmentState>,
        target: Int,
    ) {
        assertEquals(Layout.entries.size, states.size)
        for ((layout, state) in states) {
            assertEquals(layout.name, target, state.firstVisibleItemIndex)
            assertEquals(layout.name, 7, state.firstVisibleItemScrollOffset)
            assertTrue(layout.name, state.layoutInfo.visibleItemsInfo.any { it.index == target })
        }
    }

    private enum class Layout { LIST, GRID, MASONRY, JUSTIFIED, PAGER, PATTERN, CAROUSEL, STAGE }

    @Composable
    private fun Collection(
        layout: Layout,
        state: ParchmentState,
        count: Int,
    ) {
        val rowHeight = 64.dp
        val cells = ParchmentGridCells.Fixed(2)
        val ratios = ItemAspectRatios { 1f }
        val pattern = remember { ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 2, 2))) }
        val content: ParchmentPatternScope.() -> Unit = {
            items(count, key = { it.toLong() }) { Box(Modifier.fillMaxSize()) }
        }
        when (layout) {
            Layout.LIST -> {
                LazyParchmentList(state = state) {
                    items(count, key = { it.toLong() }) { Box(Modifier.fillMaxWidth().height(rowHeight)) }
                }
                val sections = ParchmentSectionList(listOf(ParchmentSection(0L, "A", 0), ParchmentSection(1L, "B", 12)))
                ParchmentSectionScrubber(sections, state)
            }
            Layout.GRID ->
                LazyParchmentGrid(cells, state = state) {
                    items(count, key = { it.toLong() }) { Box(Modifier.fillMaxWidth().height(rowHeight)) }
                }
            Layout.MASONRY -> LazyParchmentMasonryGrid(cells, ratios, state = state, content = content)
            Layout.JUSTIFIED -> LazyParchmentJustifiedGrid(96.dp, ratios, state = state, content = content)
            Layout.PAGER -> LazyParchmentPager(state = state, content = content)
            Layout.PATTERN -> LazyParchmentPattern(pattern, state = state, content = content)
            Layout.CAROUSEL -> LazyParchmentCarousel(state = state, preferredCardWidth = 96.dp, content = content)
            Layout.STAGE -> {
                val scenes = ParchmentSceneList(List(count) { ParchmentSceneSpec(it.toLong(), 64.dp) })
                ParchmentParallaxStage(scenes, scenes, state = state, foregroundContent = {}, backgroundContent = {})
            }
        }
    }
}
