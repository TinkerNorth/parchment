// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.SoundEffectConstants
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.focus.KeyboardNav
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeTvFocusRemoteAndCircularTest {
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

        withComposeNativeHost(300, 200, content = {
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

        withComposeNativeHost(500, 600, content = {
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

        withComposeNativeHost(320, 400, content = {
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
        withComposeNativeHost(400, 220, content = {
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

private fun ComposeNativeHost.dispatchKeyDown(
    keyCode: Int,
    eventTime: Long = SystemClock.uptimeMillis(),
    repeat: Int = 0,
): Boolean {
    val down = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, repeat)
    val handled = view.dispatchKeyEvent(down)
    shadowOf(Looper.getMainLooper()).idle()
    return handled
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

private fun verifyCircularShelfWrap() {
    val state = ParchmentState()
    val lastReq = FocusRequester()
    var fm: FocusManager? = null
    var focused = -1
    withComposeNativeHost(320, 160, content = {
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
    withComposeNativeHost(300, 300, content = {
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
    withComposeNativeHost(600, 240, content = {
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
    withComposeNativeHost(400, 200, content = {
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
