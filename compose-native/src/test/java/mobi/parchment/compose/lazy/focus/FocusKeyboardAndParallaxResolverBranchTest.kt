// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import android.os.Looper
import android.view.KeyEvent
import android.view.SoundEffectConstants
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnableItem
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.focus.FocusNav.applySemantics
import mobi.parchment.compose.lazy.internal.focus.KeyboardNav
import mobi.parchment.compose.lazy.internal.focus.ParchmentKeyboardNavElement
import mobi.parchment.compose.lazy.internal.motion.ParallaxPlaneStrip
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxStageResolver
import mobi.parchment.compose.lazy.internal.motion.StageForeground
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentTvFocusGroup
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class FocusKeyboardAndParallaxResolverBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertReflexiveEquals(value: Any) {
        val alias: Any = value
        assertTrue(value == alias)
        assertEquals(value.hashCode(), alias.hashCode())
    }

    private class FakeSurface(
        override val scrollHostState: ParchmentState,
        override var orientation: Orientation = Orientation.Vertical,
        override var reverseLayout: Boolean = false,
        override var lineCount: Int = 20,
        override var viewportExtent: Int = 300,
    ) : ParchmentSemantics,
        ScrollTargetResolver {
        var jumpedTo: Int = -1
        override val itemCount: Int
            get() = lineCount
        override val isCircular: Boolean = false
        override val circularPeriod: Long = 0L
        override val breadthUnits: Int = 1
        override val scrollOffset: Long
            get() = scrollHostState.scrollOffsetPixels
        override val maxScrollOffset: Long
            get() = scrollHostState.scrollEngine.maximum

        override fun indexForKey(key: Any): Int = (key as? Long)?.toInt()?.takeIf { it in 0 until lineCount } ?: -1

        override fun scrollOffsetForItem(
            index: Int,
            edgeFromPadding: Int,
        ): Long = (index * 100L + edgeFromPadding).coerceIn(0L, maxScrollOffset)

        override fun scrollToIndex(position: Int): Boolean {
            if (position !in 0 until lineCount) return false
            jumpedTo = position
            scrollHostState.scrollEngine.jumpTo(position * 100L)
            return true
        }
    }

    @Test
    public fun focusNavCollectPinnedIndicesAndKeyboardNavCoverAllBranches() {
        val state = ParchmentState()
        val surface = FakeSurface(state)
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(1500L)
        state.attach(surface, surface)

        // FocusNav.mapDirectionKeyToFocus
        assertEquals(FocusDirection.Up, FocusNav.mapDirectionKeyToFocus(Key.DirectionUp))
        assertEquals(FocusDirection.Down, FocusNav.mapDirectionKeyToFocus(Key.DirectionDown))
        assertEquals(FocusDirection.Left, FocusNav.mapDirectionKeyToFocus(Key.DirectionLeft))
        assertEquals(FocusDirection.Right, FocusNav.mapDirectionKeyToFocus(Key.DirectionRight))
        assertNull(FocusNav.mapDirectionKeyToFocus(Key.Spacebar))

        // FocusNav.runBeyondBoundsFocusSearch with null host -> null.
        assertNull(FocusNav.runBeyondBoundsFocusSearch(null, 3, { true }, {}, { "ok" }))

        // FocusNav.collectPinnedIndices & combinePins via real LazyLayoutPinnableItem + TvFocusGroup.
        verifyPinnedIndicesCollection(surface)
    }

    private fun verifyPinnedIndicesCollection(surface: FakeSurface) {
        val pinState = ParchmentState()
        val item2Req = FocusRequester()
        var pinMode by mutableIntStateOf(0)
        var useFocusGroup by mutableStateOf(true)
        withComposeNativeHost(
            width = 200,
            height = 240,
            content = {
                val mod = if (useFocusGroup) Modifier.fillMaxSize().parchmentTvFocusGroup() else Modifier.fillMaxSize()
                LazyParchmentList(modifier = mod, state = pinState) {
                    items(10, key = { it.toLong() }) { idx ->
                        val base = Modifier.size(60.dp)
                        Box((if (idx == 2) base.focusRequester(item2Req) else base).focusable())
                    }
                }
                if (pinMode == 1 || pinMode == 2) PinProbe(2L, 2, pinState)
                if (pinMode == 2) PinProbe(null, 7, pinState)
                if (pinMode == 2 || pinMode == 3) PinProbe(999L, 999, pinState)
            },
        ) { host ->
            val resolver = checkNotNull(pinState.targetResolver)
            pinState.suppressOffscreenPinned = true
            assertEquals(0, FocusNav.collectPinnedIndices(pinState, resolver).size)
            pinState.suppressOffscreenPinned = false
            assertEquals(0, FocusNav.collectPinnedIndices(pinState, resolver).size)
            item2Req.requestFocus()
            host.stepFrames(2)
            assertArrayEquals(intArrayOf(2), FocusNav.collectPinnedIndices(pinState, resolver))
            pinMode = 1
            host.stepFrames(1)
            assertArrayEquals(intArrayOf(2), FocusNav.collectPinnedIndices(pinState, resolver))
            pinMode = 2
            host.stepFrames(1)
            assertArrayEquals(intArrayOf(2, 7), FocusNav.collectPinnedIndices(pinState, resolver))
            useFocusGroup = false
            pinMode = 3
            host.stepFrames(1)
        }
        val invalidPinState = ParchmentState()
        withComposeNativeHost(100, 100, content = { PinProbe(999L, 999, invalidPinState) }) { _ ->
            assertEquals(0, FocusNav.collectPinnedIndices(invalidPinState, surface).size)
        }
    }

    @androidx.compose.runtime.Composable
    private fun PinProbe(
        key: Any?,
        index: Int,
        state: ParchmentState,
    ) {
        LazyLayoutPinnableItem(key = key, index = index, pinnedItemList = state.pinnedItems) {
            val container = LocalPinnableContainer.current
            DisposableEffect(container) {
                val handle = container?.pin()
                onDispose { handle?.release() }
            }
        }
    }

    @Test
    public fun keyboardNavCoversInteractionKeysAndRepeatThrottling() {
        val navKeys =
            listOf(
                Key.DirectionLeft,
                Key.DirectionRight,
                Key.DirectionUp,
                Key.DirectionDown,
                Key.DirectionCenter,
                Key.Enter,
                Key.NumPadEnter,
                Key.PageUp,
                Key.PageDown,
                Key.ChannelUp,
                Key.ChannelDown,
                Key.MoveHome,
                Key.MoveEnd,
                Key.ButtonL1,
                Key.ButtonR1,
                Key.ButtonA,
                Key.Tab,
            )
        for (k in navKeys) assertTrue(KeyboardNav.isAutoPlayInteractionKey(k))
        assertFalse(KeyboardNav.isAutoPlayInteractionKey(Key.A))
        assertFalse(KeyboardNav.isAutoPlayInteractionKey(Key.Spacebar))

        val fwd = KeyboardNav.NAV_ACTION_PAGE_FORWARD
        assertTrue(KeyboardNav.shouldThrottleRepeat(fwd, 1, 100L, 50L))
        assertTrue(KeyboardNav.shouldThrottleRepeat(KeyboardNav.NAV_ACTION_HOME, 1, 100L, 50L))
        assertTrue(KeyboardNav.shouldThrottleRepeat(KeyboardNav.NAV_ACTION_END, 1, 100L, 50L))
        assertFalse(KeyboardNav.shouldThrottleRepeat(fwd, 0, 100L, 50L))
        assertFalse(KeyboardNav.shouldThrottleRepeat(fwd, 1, 100L, Long.MIN_VALUE))
        assertFalse(KeyboardNav.shouldThrottleRepeat(fwd, 1, 300L, 50L))
    }

    @Test
    public fun keyboardNavCoversSoundEffectsAndPageScrollExecution() {
        val state = ParchmentState()
        val surface = FakeSurface(state)
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(1500L)
        state.attach(surface, surface)

        val fwd = KeyboardNav.NAV_ACTION_PAGE_FORWARD
        val bwd = KeyboardNav.NAV_ACTION_PAGE_BACKWARD
        val home = KeyboardNav.NAV_ACTION_HOME
        val end = KeyboardNav.NAV_ACTION_END

        fun sound(
            action: Int,
            dir: LayoutDirection,
        ): Int = KeyboardNav.resolveSoundEffect(surface, action, dir)

        surface.orientation = Orientation.Vertical
        surface.reverseLayout = false
        assertEquals(SoundEffectConstants.NAVIGATION_DOWN, sound(fwd, LayoutDirection.Ltr))
        surface.reverseLayout = true
        assertEquals(SoundEffectConstants.NAVIGATION_UP, sound(fwd, LayoutDirection.Ltr))
        surface.orientation = Orientation.Horizontal
        surface.reverseLayout = false
        assertEquals(SoundEffectConstants.NAVIGATION_RIGHT, sound(end, LayoutDirection.Ltr))
        assertEquals(SoundEffectConstants.NAVIGATION_LEFT, sound(end, LayoutDirection.Rtl))
        assertEquals(SoundEffectConstants.NAVIGATION_LEFT, sound(home, LayoutDirection.Ltr))
        assertEquals(SoundEffectConstants.NAVIGATION_RIGHT, sound(home, LayoutDirection.Rtl))

        surface.orientation = Orientation.Vertical
        surface.viewportExtent = 0
        assertFalse(KeyboardNav.executeNavigationAction(surface, fwd, LayoutDirection.Ltr))
        surface.viewportExtent = 300
        assertTrue(KeyboardNav.executeNavigationAction(surface, fwd, LayoutDirection.Ltr))
        assertTrue(KeyboardNav.executeNavigationAction(surface, bwd, LayoutDirection.Ltr))
        assertTrue(KeyboardNav.executeNavigationAction(surface, end, LayoutDirection.Ltr))
        assertTrue(KeyboardNav.executeNavigationAction(surface, home, LayoutDirection.Ltr))
        assertFalse(KeyboardNav.executeNavigationAction(surface, KeyboardNav.NAV_ACTION_NONE, LayoutDirection.Ltr))
    }

    @Test
    public fun keyboardNavNodeAndParallaxStageResolverCoverDispatchFocusAndBeyondBounds() {
        val state = ParchmentState()
        val surface = FakeSurface(state)
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(1500L)
        state.attach(surface, surface)

        // Element equality & hashCode & inspectableProperties.
        val elA = ParchmentKeyboardNavElement(surface, LayoutDirection.Ltr)
        val elNull = ParchmentKeyboardNavElement(surface, null)
        assertReflexiveEquals(elA)
        assertReflexiveEquals(elNull)
        assertFalse(elA.equals("x"))
        assertNotEquals(elA, elNull)
        assertNotEquals(elA, ParchmentKeyboardNavElement(FakeSurface(ParchmentState()), LayoutDirection.Ltr))
        with(elA) { InspectorInfo().inspectableProperties() }

        val requester = FocusRequester()
        var mountNav by mutableStateOf(true)
        var explicitDir by mutableStateOf<LayoutDirection?>(null)
        withComposeNativeHost(
            width = 200,
            height = 200,
            content = {
                if (mountNav) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .focusRequester(requester)
                                .applySemantics(surface, explicitDir)
                                .focusable(),
                    )
                }
            },
        ) { host ->
            requester.requestFocus()
            host.stepFrames(2)
            assertTrue(state.hasFocusedDescendant)
            host.view.isSoundEffectsEnabled = true
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_PAGE_DOWN))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_PAGE_UP))
            host.view.isSoundEffectsEnabled = false
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_END))
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_HOME))
            assertFalse(host.dispatchKey(KeyEvent.KEYCODE_A))
            explicitDir = LayoutDirection.Rtl
            host.stepFrames(1)
            // Detach while pending focus runnable may be queued exercises cancelPendingFocus & onDetach.
            assertTrue(host.dispatchKey(KeyEvent.KEYCODE_PAGE_DOWN))
            mountNav = false
            host.stepFrames(2)
            assertFalse(state.hasFocusedDescendant)
        }
    }

    @Test
    public fun parallaxStageResolverCoversUnmeasuredPendingAndBeyondBounds() {
        // Unmeasured, pendingForeground, indexForKey, scrollOffsetForItem, scrollToIndex, beyondBounds.
        val stageState = ParchmentState()
        val entries = listOf(ParallaxSceneEntry(10L, 100), ParallaxSceneEntry(20L, 100), ParallaxSceneEntry(30L, 100))
        val fg1 = StageForeground(entries, 0, PaddingValues())
        val fg2 = StageForeground(entries + ParallaxSceneEntry(40L, 100), 0, PaddingValues())
        val latestState = mutableStateOf(fg1)
        val unbackedResolver = ParallaxStageResolver(stageState, null)
        assertEquals(-1, unbackedResolver.indexForKey(10L))
        val resolver = ParallaxStageResolver(stageState, latestState)
        assertEquals(0, resolver.indexForKey(10L))
        assertEquals(-1, resolver.indexForKey("non-long"))
        assertNull(resolver.scrollOffsetForItem(0, 0))
        assertFalse(resolver.scrollToIndex(0))
        assertNull(resolver.searchBeyondBounds(true, { null }, 2) { null })

        // Attach host & populate strip.
        stageState.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        stageState.attach(resolver, resolver)
        val strip = ParallaxPlaneStrip(viewportPx = 200, gapPx = 0, scenes = entries)
        resolver.update(strip, viewportPx = 200, source = fg1)
        stageState.scrollEngine.updateBounds(strip.maximumScroll)
        stageState.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(1, 20L, IntOffset(0, 0), IntSize(200, 100))),
                viewportStartOffset = 100L,
                viewportEndOffset = 300L,
                totalItemsCount = 3,
                viewportSize = IntSize(200, 200),
                orientation = Orientation.Vertical,
            ),
            1,
            0,
            null,
        )
        assertEquals(1, resolver.indexForKey(20L))
        assertEquals(-1, resolver.indexForKey(999L))
        assertEquals(100L, resolver.scrollOffsetForItem(1, 0))
        assertTrue(resolver.scrollToIndex(2))
        assertFalse(resolver.scrollToIndex(99))
        assertNotNull(resolver.searchBeyondBounds(forward = true, focusedBounds = { null }, maxSteps = 2) { "fwd" })
        assertNotNull(resolver.searchBeyondBounds(forward = false, focusedBounds = { null }, maxSteps = 2) { "bwd" })

        // Mutate latest foreground without remeasuring -> pendingForeground returns null for scrollOffsetForItem.
        latestState.value = fg2
        assertEquals(3, resolver.indexForKey(40L))
        assertNull(resolver.scrollOffsetForItem(3, 0))
    }
}
