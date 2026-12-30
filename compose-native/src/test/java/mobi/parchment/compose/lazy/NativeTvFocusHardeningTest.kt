// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.focus.KeyboardNav
import mobi.parchment.compose.lazy.internal.focus.ViewportInsetBringIntoViewSpec
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeTvFocusHardeningTest {
    @Test
    public fun pivotBringIntoViewSpecComputesAlignmentClampingInsetsAndValidation() {
        val defaultSpec = ParchmentPivotBringIntoViewSpec()
        assertEquals(0.3f, defaultSpec.pivotFraction, 0.0001f)
        assertEquals(0f, defaultSpec.itemFraction, 0.0001f)
        assertEquals(200f, defaultSpec.calculateScrollDistance(500f, 100f, 1000f), 0.01f)
        assertEquals(-250f, defaultSpec.calculateScrollDistance(50f, 100f, 1000f), 0.01f)
        val nearEndSpec = ParchmentPivotBringIntoViewSpec(pivotFraction = 0.95f)
        assertEquals(100f, nearEndSpec.calculateScrollDistance(900f, 200f, 1000f), 0.01f)
        assertEquals(100f, defaultSpec.calculateScrollDistance(400f, 1200f, 1000f), 0.01f)
        val tallCentered = ParchmentPivotBringIntoViewSpec(pivotFraction = 0.3f, itemFraction = 0.5f)
        assertEquals(400f, tallCentered.calculateScrollDistance(400f, 1200f, 1000f), 0.01f)

        var inset = 100f
        val centeredSpec = ParchmentPivotBringIntoViewSpec(0.5f, 0.5f) { inset }
        assertEquals(200f, centeredSpec.calculateScrollDistance(700f, 100f, 1000f), 0.01f)
        inset = 200f
        assertEquals(150f, centeredSpec.calculateScrollDistance(700f, 100f, 1000f), 0.01f)

        assertEquals(0f, defaultSpec.calculateScrollDistance(Float.NaN, 100f, 1000f), 0.001f)
        assertEquals(0f, defaultSpec.calculateScrollDistance(100f, Float.POSITIVE_INFINITY, 1000f), 0.001f)
        assertEquals(0f, defaultSpec.calculateScrollDistance(100f, 100f, 0f), 0.001f)

        val insetFn: () -> Float = { 0f }
        val a = ParchmentPivotBringIntoViewSpec(0.3f, 0.5f, insetFn)
        val b = ParchmentPivotBringIntoViewSpec(0.3f, 0.5f, insetFn)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, ParchmentPivotBringIntoViewSpec(0.4f, 0.5f, insetFn))
        assertTrue(a.toString().contains("0.3"))

        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(pivotFraction = -0.1f) }
        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(pivotFraction = 1.1f) }
        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(pivotFraction = Float.NaN) }
        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(itemFraction = -0.01f) }
        assertInvalidPivot { ParchmentPivotBringIntoViewSpec(itemFraction = 1.01f) }
    }

    @Test
    public fun stickyInsetBringIntoViewSpecShiftsViewportBelowPinnedHeaders() {
        var inset = 0f
        val defaultSpec = object : BringIntoViewSpec {}
        val state = ParchmentState()
        val defaultWrapped = ViewportInsetBringIntoViewSpec(defaultSpec, state) { inset }
        assertEquals(0f, defaultWrapped.calculateScrollDistance(40f, 80f, 500f), 0.01f)
        inset = 120f
        assertEquals(-80f, defaultWrapped.calculateScrollDistance(40f, 80f, 500f), 0.01f)
        inset = Float.NaN
        assertEquals(0f, defaultWrapped.calculateScrollDistance(40f, 80f, 500f), 0.01f)

        inset = 100f
        val pivot = ParchmentPivotBringIntoViewSpec(0.3f, 0f)
        val pivotWrapped = ViewportInsetBringIntoViewSpec(pivot, state) { inset }
        assertEquals(80f, pivotWrapped.calculateScrollDistance(300f, 80f, 500f), 0.01f)
    }

    @Test
    public fun listPinningKeepsFocusedItemComposedOffscreenAndAlignsToPivot() {
        val state = ParchmentState()
        val firstReq = FocusRequester()
        var focusManager: FocusManager? = null
        val composed = HashSet<Int>()
        var focused = -1
        val tops = HashMap<Int, Float>()

        withTvComposeHost(400, 500, content = {
            focusManager = LocalFocusManager.current
            TvPivotListHarness(state, firstReq, composed, tops) { focused = it }
        }) { host ->
            assertTrue(firstReq.requestFocus())
            host.stepFrames(2)
            assertEquals(0, focused)
            assertTrue(0 in composed)
            assertTrue(state.pinnedItems.isNotEmpty())

            state.scrollEngine.jumpTo(1_200L)
            host.stepFrames(3)
            assertTrue("Focused item 0 must stay composed off-screen", 0 in composed)
            assertTrue(state.layoutInfo.visibleItemsInfo.none { it.index == 0 })

            state.scrollEngine.jumpTo(0L)
            host.stepFrames(3)
            assertTrue(firstReq.requestFocus())
            host.stepFrames(2)
            repeat(8) {
                assertTrue(checkNotNull(focusManager).moveFocus(FocusDirection.Down))
                host.stepFrames(12)
            }
            assertEquals(8, focused)
            val top8 = checkNotNull(tops[8])
            assertTrue("Expected item 8 near 150px pivot, got $top8", abs(top8 - 150f) <= 12f)
        }
    }

    @Test
    public fun beyondBoundsFocusSkipsNonFocusableHeadersInListPagerAndParallax() {
        verifyListMultiStepBeyondBounds()
        verifyPagerPinningAndMultiStepBeyondBounds()
        verifyParallaxPinningAndMultiStepBeyondBounds()
    }

    @Test
    public fun stickyHeaderOcclusionFixKeepsDpadUpFocusedItemBelowPinnedHeaders() {
        val state = ParchmentState()
        val targetReq = FocusRequester()
        var fm: FocusManager? = null
        val itemTops = HashMap<Int, Float>()
        var focusedIdx = -1

        withTvComposeHost(320, 400, content = {
            fm = LocalFocusManager.current
            TvStickyListHarness(state, targetReq, itemTops) { focusedIdx = it }
        }) { host ->
            state.scrollEngine.jumpTo(360L)
            host.stepFrames(3)
            assertTrue(targetReq.requestFocus())
            host.stepFrames(3)
            assertEquals(4, focusedIdx)

            repeat(3) {
                assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Up))
                host.stepFrames(15)
                val top = checkNotNull(itemTops[focusedIdx])
                assertTrue("Focused item $focusedIdx top ($top) occluded behind 120px headers", top >= 118f)
            }
            assertEquals(1, focusedIdx)
        }
    }

    @Test
    public fun expandableSectionCollapseTransfersFocusToSectionHeaderOnlyWhenChildFocused() {
        val state = ParchmentState()
        val accordion = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(10L, 20L))
        val childReq = FocusRequester()
        var focusedLabel = ""

        withTvComposeHost(320, 480, content = {
            TvAccordionHarness(state, accordion, childReq) { focusedLabel = it }
        }) { host ->
            assertTrue(childReq.requestFocus())
            host.stepFrames(2)
            assertEquals("child-10-0", focusedLabel)

            accordion.collapse(20L)
            host.stepFrames(4)
            assertEquals("child-10-0", focusedLabel)

            accordion.collapse(10L)
            host.stepFrames(5)
            assertEquals("header-10", focusedLabel)
        }
    }

    @Test
    public fun circularFocusWrapWorksAcrossShelfAndPattern() {
        verifyCircularShelfWrap()
        verifyCircularPatternWrap()
    }

    @Test
    public fun circularFocusWrapWorksAcrossSmallCarouselAndPager() {
        verifyCircularCarouselWrap()
        verifyCircularPagerWrap()
    }

    @Test
    public fun masonryFullBandProbingKeepsDpadLockedInVisualColumn() {
        val state = ParchmentState()
        val col1Req = FocusRequester()
        var fm: FocusManager? = null
        var focusedIdx = -1
        val itemX = HashMap<Int, Float>()

        withTvComposeHost(300, 200, content = {
            fm = LocalFocusManager.current
            LazyParchmentMasonryGrid(
                columns = ParchmentGridCells.Fixed(3),
                aspectRatios = ItemAspectRatios { 1f },
                state = state,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(18, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(if (idx == 1) Modifier.focusRequester(col1Req) else Modifier)
                            .onGloballyPositioned { itemX[idx] = it.positionInRoot().x }
                            .onFocusChanged { if (it.isFocused) focusedIdx = idx }
                            .focusable(),
                    )
                }
            }
        }) { host ->
            assertTrue(col1Req.requestFocus())
            host.stepFrames(2)
            val startColX = checkNotNull(itemX[1])
            repeat(4) {
                assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down))
                host.stepFrames(15)
                assertEquals(startColX, checkNotNull(itemX[focusedIdx]), 2f)
            }
            assertEquals(13, focusedIdx)
        }
    }

    @Test
    public fun nestedBrowseShelvesRestoreLastFocusedCardViaParchmentTvFocusGroup() {
        val outerState = ParchmentState()
        val shelfStates = List(3) { ParchmentState() }
        val startReq = FocusRequester()
        var fm: FocusManager? = null
        var focusedPair: Pair<Int, Int> = -1 to -1

        withTvComposeHost(500, 600, content = {
            fm = LocalFocusManager.current
            TvNestedShelvesHarness(outerState, shelfStates, startReq) { focusedPair = it }
        }) { host ->
            assertTrue(startReq.requestFocus())
            host.stepFrames(2)
            assertEquals(0 to 0, focusedPair)

            assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right))
            host.stepFrames(4)
            assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right))
            host.stepFrames(4)
            assertEquals(0 to 2, focusedPair)

            assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down))
            host.stepFrames(4)
            assertEquals(1, focusedPair.first)
            repeat(focusedPair.second) {
                assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Left))
                host.stepFrames(3)
            }
            assertEquals(1 to 0, focusedPair)

            assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Up))
            host.stepFrames(4)
            assertEquals("Returning to Shelf 0 must restore card 2", 0 to 2, focusedPair)
        }
    }

    @Test
    public fun tvRemoteKeyClassificationThrottlingAndSoundEffectsWork() {
        assertEquals(
            KeyboardNav.NAV_ACTION_PAGE_FORWARD,
            KeyboardNav.classifyNavigationKey(Key.ChannelDown, KeyEventType.KeyDown),
        )
        assertEquals(
            KeyboardNav.NAV_ACTION_PAGE_BACKWARD,
            KeyboardNav.classifyNavigationKey(Key.ChannelUp, KeyEventType.KeyDown),
        )
        assertEquals(
            KeyboardNav.NAV_ACTION_PAGE_FORWARD,
            KeyboardNav.classifyNavigationKey(Key.ButtonR1, KeyEventType.KeyDown),
        )
        assertEquals(
            KeyboardNav.NAV_ACTION_PAGE_BACKWARD,
            KeyboardNav.classifyNavigationKey(Key.ButtonL1, KeyEventType.KeyDown),
        )
        assertEquals(
            KeyboardNav.NAV_ACTION_NONE,
            KeyboardNav.classifyNavigationKey(Key.ChannelDown, KeyEventType.KeyUp),
        )

        assertFalse(KeyboardNav.shouldThrottleRepeat(KeyboardNav.NAV_ACTION_PAGE_FORWARD, 0, 100L, 90L))
        assertTrue(KeyboardNav.shouldThrottleRepeat(KeyboardNav.NAV_ACTION_PAGE_FORWARD, 1, 150L, 100L))
        assertFalse(KeyboardNav.shouldThrottleRepeat(KeyboardNav.NAV_ACTION_PAGE_FORWARD, 1, 250L, 100L))
        assertTrue(KeyboardNav.shouldThrottleRepeat(KeyboardNav.NAV_ACTION_HOME, 1, 9_999L, 100L))
        assertTrue(KeyboardNav.shouldThrottleRepeat(KeyboardNav.NAV_ACTION_END, 1, 9_999L, 100L))
    }

    @Test
    public fun tvRemoteAndGamepadKeysRetainViewportFocusAndHandleNonFocusableDestinations() {
        val state = ParchmentState()
        val req0 = FocusRequester()
        var focusedIdx = -1
        var allItemsFocusable by mutableStateOf(true)

        withTvComposeHost(320, 400, content = {
            val rowH = with(LocalDensity.current) { 100.toDp() }
            LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                items(30, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(rowH)
                            .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                            .onFocusChanged { if (it.isFocused) focusedIdx = idx }
                            .then(if (allItemsFocusable || idx == 0) Modifier.focusable() else Modifier),
                    )
                }
            }
        }) { host ->
            val sem = checkNotNull(state.targetResolver as? ParchmentSemantics)
            assertEquals(
                SoundEffectConstants.NAVIGATION_DOWN,
                KeyboardNav.resolveSoundEffect(sem, KeyboardNav.NAV_ACTION_PAGE_FORWARD, LayoutDirection.Ltr),
            )
            assertTrue(req0.requestFocus())
            host.stepFrames(2)
            assertEquals(0, focusedIdx)

            val t0 = SystemClock.uptimeMillis() + 500L
            assertTrue(host.dispatchKeyDown(KeyEvent.KEYCODE_CHANNEL_DOWN, t0, repeat = 0))
            host.stepFrames(4)
            val afterChannelDown = state.scrollOffsetPixels
            assertTrue("ChannelDown must scroll forward", afterChannelDown >= 300L)
            assertTrue("Focus must enter new viewport, got $focusedIdx", focusedIdx >= 3)

            assertTrue(host.dispatchKeyDown(KeyEvent.KEYCODE_CHANNEL_DOWN, t0 + 50L, repeat = 1))
            host.stepFrames(2)
            assertEquals(afterChannelDown, state.scrollOffsetPixels)

            assertTrue(host.dispatchKeyDown(KeyEvent.KEYCODE_BUTTON_R1, t0 + 200L, repeat = 0))
            host.stepFrames(4)
            assertTrue(state.scrollOffsetPixels > afterChannelDown)
            assertTrue(focusedIdx >= 7)

            assertTrue(host.dispatchKeyDown(KeyEvent.KEYCODE_MOVE_END, t0 + 400L, repeat = 0))
            host.stepFrames(4)
            assertTrue(focusedIdx >= 25)

            assertTrue(host.dispatchKeyDown(KeyEvent.KEYCODE_MOVE_HOME, t0 + 600L, repeat = 0))
            host.stepFrames(4)
            assertEquals(0L, state.scrollOffsetPixels)
            assertTrue(focusedIdx in 0..3)

            allItemsFocusable = false
            host.stepFrames(2)
            assertTrue(req0.requestFocus())
            host.stepFrames(2)
            assertTrue(host.dispatchKeyDown(KeyEvent.KEYCODE_PAGE_DOWN, t0 + 800L, repeat = 0))
            host.stepFrames(4)
            assertFalse(state.suppressOffscreenPinned)
        }
    }

    @Test
    public fun crossAxisFocusHaloShelfRendersWithMainAxisOnlyClipping() {
        val state = ParchmentState()
        val req = FocusRequester()
        var focused = false
        withTvComposeHost(400, 220, content = {
            Column(Modifier.fillMaxSize()) {
                LazyParchmentShelf(state = state, modifier = Modifier.fillMaxWidth().height(120.dp)) {
                    items(5, key = { it.toLong() + 1L }) { idx ->
                        Box(
                            Modifier
                                .size(100.dp)
                                .then(if (idx == 0) Modifier.focusRequester(req) else Modifier)
                                .onFocusChanged { if (idx == 0) focused = it.isFocused }
                                .focusable(),
                        )
                    }
                }
            }
        }) { host ->
            assertTrue(req.requestFocus())
            host.stepFrames(2)
            assertTrue(focused)
            assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())
        }
    }
}

private fun assertInvalidPivot(block: () -> Unit) {
    try {
        block()
        fail("Expected IllegalArgumentException")
    } catch (_: IllegalArgumentException) {
        // Expected validation failure.
    }
}

@Composable
private fun TvPivotListHarness(
    state: ParchmentState,
    firstReq: FocusRequester,
    composed: MutableSet<Int>,
    tops: MutableMap<Int, Float>,
    onFocused: (Int) -> Unit,
) {
    val rowH = with(LocalDensity.current) { 100.toDp() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides ParchmentPivotBringIntoViewSpec(0.3f, 0f)) {
        LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
            items(30, key = { it.toLong() + 1L }) { idx ->
                DisposableEffect(idx) {
                    composed.add(idx)
                    onDispose { composed.remove(idx) }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 0) Modifier.focusRequester(firstReq) else Modifier)
                        .onGloballyPositioned { tops[idx] = it.positionInRoot().y }
                        .onFocusChanged { if (it.isFocused) onFocused(idx) }
                        .focusable(),
                )
            }
        }
    }
}

@Composable
private fun TvStickyListHarness(
    state: ParchmentState,
    targetReq: FocusRequester,
    itemTops: MutableMap<Int, Float>,
    onFocused: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val headerH = with(density) { 60.toDp() }
    val rowH = with(density) { 80.toDp() }
    LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
        stickyHeader(key = 1_000L) { Box(Modifier.fillMaxWidth().height(headerH)) }
        nestedStickyHeader(key = 1_001L) { Box(Modifier.fillMaxWidth().height(headerH)) }
        items(12, key = { it.toLong() + 1L }) { idx ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(rowH)
                    .then(if (idx == 4) Modifier.focusRequester(targetReq) else Modifier)
                    .onGloballyPositioned { itemTops[idx] = it.positionInRoot().y }
                    .onFocusChanged { if (it.isFocused) onFocused(idx) }
                    .focusable(),
            )
        }
    }
}

@Composable
private fun TvAccordionHarness(
    state: ParchmentState,
    accordion: ParchmentAccordionState,
    childReq: FocusRequester,
    onFocused: (String) -> Unit,
) {
    val rowH = with(LocalDensity.current) { 64.toDp() }
    LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
        expandableSection(
            sectionKey = 10L,
            accordionState = accordion,
            header = { _, headerModifier ->
                Box(
                    headerModifier
                        .fillMaxWidth()
                        .height(rowH)
                        .onFocusChanged { if (it.isFocused) onFocused("header-10") }
                        .focusable(),
                )
            },
        ) {
            items(2, key = { 100L + it }) { idx ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 0) Modifier.focusRequester(childReq) else Modifier)
                        .onFocusChanged { if (it.isFocused) onFocused("child-10-$idx") }
                        .focusable(),
                )
            }
        }
        expandableSection(
            sectionKey = 20L,
            accordionState = accordion,
            header = { _, headerModifier ->
                Box(
                    headerModifier
                        .fillMaxWidth()
                        .height(rowH)
                        .onFocusChanged { if (it.isFocused) onFocused("header-20") }
                        .focusable(),
                )
            },
        ) {
            items(2, key = { 200L + it }) { idx ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .onFocusChanged { if (it.isFocused) onFocused("child-20-$idx") }
                        .focusable(),
                )
            }
        }
    }
}

@Composable
private fun TvNestedShelvesHarness(
    outerState: ParchmentState,
    shelfStates: List<ParchmentState>,
    startReq: FocusRequester,
    onFocused: (Pair<Int, Int>) -> Unit,
) {
    val density = LocalDensity.current
    val rowH = with(density) { 180.toDp() }
    val cardW = with(density) { 120.toDp() }
    LazyParchmentList(state = outerState, modifier = Modifier.fillMaxSize()) {
        items(3, key = { it.toLong() + 1L }) { shelfIdx ->
            LazyParchmentShelf(state = shelfStates[shelfIdx], modifier = Modifier.fillMaxWidth().height(rowH)) {
                items(6, key = { shelfIdx * 100L + it + 1L }) { cardIdx ->
                    val reqMod = if (shelfIdx == 0 && cardIdx == 0) Modifier.focusRequester(startReq) else Modifier
                    Box(
                        Modifier
                            .width(cardW)
                            .fillMaxHeight()
                            .then(reqMod)
                            .onFocusChanged { if (it.isFocused) onFocused(shelfIdx to cardIdx) }
                            .focusable(),
                    )
                }
            }
        }
    }
}

private fun verifyListMultiStepBeyondBounds() {
    val state = ParchmentState()
    val req = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    withTvComposeHost(300, 200, content = {
        fm = LocalFocusManager.current
        val rowH = with(LocalDensity.current) { 100.toDp() }
        LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
            items(10, key = { it.toLong() + 1L }) { idx ->
                val canFocus = idx == 0 || idx >= 4
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 0) Modifier.focusRequester(req) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = idx }
                        .then(if (canFocus) Modifier.focusable() else Modifier),
                )
            }
        }
    }) { host ->
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down))
        host.stepFrames(15)
        assertEquals(4, focused)
        assertTrue(state.scrollOffsetPixels > 0L)
    }
}

private fun verifyPagerPinningAndMultiStepBeyondBounds() {
    val state = ParchmentState()
    val req = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    val composed = HashSet<Int>()
    withTvComposeHost(300, 200, content = {
        fm = LocalFocusManager.current
        LazyParchmentPager(state = state, modifier = Modifier.fillMaxSize()) {
            items(6, key = { it.toLong() + 1L }) { idx ->
                DisposableEffect(idx) {
                    composed.add(idx)
                    onDispose { composed.remove(idx) }
                }
                val canFocus = idx == 0 || idx >= 3
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (idx == 0) Modifier.focusRequester(req) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = idx }
                        .then(if (canFocus) Modifier.focusable() else Modifier),
                )
            }
        }
    }) { host ->
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        state.scrollEngine.jumpTo(900L)
        host.stepFrames(2)
        assertTrue("Pinned page 0 must remain composed off-screen", 0 in composed)
        state.scrollEngine.jumpTo(0L)
        host.stepFrames(2)
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right))
        host.stepFrames(20)
        assertEquals(3, focused)
    }
}

private fun verifyParallaxPinningAndMultiStepBeyondBounds() {
    val state = ParchmentState()
    val req = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1L
    val composed = HashSet<Long>()
    withTvComposeHost(300, 200, content = {
        fm = LocalFocusManager.current
        val sceneH = with(LocalDensity.current) { 100.toDp() }
        val scenes = ParchmentSceneList.of(*Array(6) { ParchmentSceneSpec(it.toLong() + 1L, sceneH) })
        ParchmentParallaxStage(
            foregroundScenes = scenes,
            backgroundScenes = scenes,
            state = state,
            options = ParallaxOptions.DEFAULT,
            modifier = Modifier.fillMaxSize(),
            backgroundContent = { Box(Modifier.fillMaxSize()) },
            foregroundContent = { sceneId ->
                DisposableEffect(sceneId) {
                    composed.add(sceneId)
                    onDispose { composed.remove(sceneId) }
                }
                val canFocus = sceneId == 1L || sceneId >= 4L
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (sceneId == 1L) Modifier.focusRequester(req) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = sceneId }
                        .then(if (canFocus) Modifier.focusable() else Modifier),
                )
            },
        )
    }) { host ->
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        state.scrollEngine.jumpTo(350L)
        host.stepFrames(2)
        assertTrue("Pinned foreground scene 1 must stay composed off-screen", 1L in composed)
        state.scrollEngine.jumpTo(0L)
        host.stepFrames(2)
        assertTrue(req.requestFocus())
        host.stepFrames(2)
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down))
        host.stepFrames(20)
        assertEquals(4L, focused)
    }
}

private fun verifyCircularShelfWrap() {
    val state = ParchmentState()
    val lastReq = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    withTvComposeHost(320, 160, content = {
        fm = LocalFocusManager.current
        val cardW = with(LocalDensity.current) { 160.toDp() }
        LazyParchmentShelf(state = state, circular = true, modifier = Modifier.fillMaxSize()) {
            items(5, key = { it.toLong() + 1L }) { idx ->
                Box(
                    Modifier
                        .width(cardW)
                        .fillMaxHeight()
                        .then(if (idx == 4) Modifier.focusRequester(lastReq) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = idx }
                        .focusable(),
                )
            }
        }
    }) { host ->
        // Jump so items 3 (x=0..160) and 4 (x=160..320) fill the 320px viewport while item 0 is off-screen right.
        state.scrollEngine.jumpTo(state.scrollOffsetPixels + 480L)
        host.stepFrames(3)
        assertTrue(lastReq.requestFocus())
        host.stepFrames(2)
        val beforeFwd = state.scrollOffsetPixels
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right))
        host.stepFrames(18)
        assertEquals(0, focused)
        assertTrue("Forward circular wrap 4->0 must advance scroll", state.scrollOffsetPixels > beforeFwd)

        // Advance so item 0 is at the leading edge (x=0..160) and item 4 is off-screen left, then wrap backward 0->4.
        state.scrollEngine.jumpTo(state.scrollOffsetPixels + 160L)
        host.stepFrames(3)
        val beforeBwd = state.scrollOffsetPixels
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Left))
        host.stepFrames(18)
        assertEquals(4, focused)
        assertTrue("Backward circular wrap 0->4 must decrease scroll", state.scrollOffsetPixels < beforeBwd)
    }
}

private fun verifyCircularPatternWrap() {
    val state = ParchmentState()
    val req0 = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    val pattern =
        ParchmentPattern.vertical(listOf(GridPatternItemDefinition(0, 0, 1, 1), GridPatternItemDefinition(0, 1, 1, 1)))
    withTvComposeHost(300, 300, content = {
        fm = LocalFocusManager.current
        LazyParchmentPattern(pattern = pattern, state = state, circular = true, modifier = Modifier.fillMaxSize()) {
            items(6, key = { it.toLong() + 1L }) { idx ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = idx }
                        .focusable(),
                )
            }
        }
    }) { host ->
        val ctrl = checkNotNull(state.targetResolver as? PatternLayoutController)
        assertTrue(ctrl.isCircular)
        assertTrue(ctrl.circularPeriod > 0L)
        assertTrue(req0.requestFocus())
        host.stepFrames(2)
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Up))
        host.stepFrames(18)
        assertTrue("Backward circular pattern wrap should reach tail row, got $focused", focused in 4..5)
    }
}

private fun verifyCircularCarouselWrap() {
    val state = ParchmentState()
    val req0 = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    withTvComposeHost(600, 240, content = {
        fm = LocalFocusManager.current
        val cardW = with(LocalDensity.current) { 300.toDp() }
        LazyParchmentCarousel(
            preset = ParchmentCarouselPreset.CENTERED_HERO,
            preferredCardWidth = cardW,
            state = state,
            options = ParchmentCarouselOptions(circular = true),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(3, key = { it.toLong() + 1L }) { idx ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = idx }
                        .focusable(),
                )
            }
        }
    }) { host ->
        assertTrue(req0.requestFocus())
        host.stepFrames(2)
        val seen = mutableListOf(focused)
        repeat(4) {
            assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right))
            host.stepFrames(18)
            seen.add(focused)
        }
        assertEquals(listOf(0, 1, 2, 0, 1), seen)
    }
}

private fun verifyCircularPagerWrap() {
    val state = ParchmentState()
    val req0 = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    withTvComposeHost(400, 200, content = {
        fm = LocalFocusManager.current
        val pad = with(LocalDensity.current) { 40.toDp() }
        LazyParchmentPager(
            state = state,
            circular = true,
            contentPadding = PaddingValues(horizontal = pad),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(2, key = { it.toLong() + 1L }) { idx ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                        .onFocusChanged { if (it.isFocused) focused = idx }
                        .focusable(),
                )
            }
        }
    }) { host ->
        assertTrue(req0.requestFocus())
        host.stepFrames(2)
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right))
        host.stepFrames(18)
        assertEquals(1, focused)
        val beforeWrap = state.scrollOffsetPixels
        assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right))
        host.stepFrames(18)
        assertEquals(0, focused)
        assertTrue(state.scrollOffsetPixels > beforeWrap)
    }
}

private class TvTestLifecycleOwner :
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedController = SavedStateRegistryController.create(this)

    init {
        savedController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedController.savedStateRegistry

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

private class TvComposeHost(
    val activity: Activity,
    val view: ComposeView,
    private val size: IntSize,
    private val frameClock: BroadcastFrameClock,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(count: Int) {
        repeat(count) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            view.forceLayout()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size.height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, size.width, size.height)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    fun dispatchKeyDown(
        keyCode: Int,
        eventTime: Long = SystemClock.uptimeMillis(),
        repeat: Int = 0,
    ): Boolean {
        val down = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, repeat)
        val handled = view.dispatchKeyEvent(down)
        shadowOf(Looper.getMainLooper()).idle()
        return handled
    }
}

private class TvMainHandlerDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun withTvComposeHost(
    width: Int,
    height: Int,
    content: @Composable () -> Unit,
    block: (TvComposeHost) -> Unit,
) {
    val activityController = Robolectric.buildActivity(Activity::class.java).setup()
    val activity = activityController.get()
    val composeView = ComposeView(activity)
    val owner = TvTestLifecycleOwner()
    val frameClock = BroadcastFrameClock()
    val durationScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }
    val hostContext = TvMainHandlerDispatcher() + frameClock + durationScale
    val recomposer = Recomposer(hostContext)
    val scope = CoroutineScope(SupervisorJob() + hostContext)
    val recomposeJob = scope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activity.window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activity.setContentView(composeView, ViewGroup.LayoutParams(width, height))
        composeView.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                content()
            }
        }
        val host = TvComposeHost(activity, composeView, IntSize(width, height), frameClock)
        host.stepFrames(2)
        block(host)
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        scope.cancel()
        owner.destroy()
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
