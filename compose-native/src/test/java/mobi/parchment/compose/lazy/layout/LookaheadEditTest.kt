// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
import mobi.parchment.compose.lazy.internal.motion.readLiveScrollVelocity
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.state.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class LookaheadEditTest {
    private val ids = (100L until 140L).toList()
    private val layouts = listOf(Kind.LIST, Kind.SHELF, Kind.GRID, Kind.MASONRY, Kind.JUSTIFIED, Kind.PATTERN)

    @Test
    fun prependPoliciesRunOnceAgainstThePlacedWindow() {
        for (kind in layouts) {
            for (policy in ParchmentPrependAnchorPolicy.entries) {
                verifyPrepend(kind, policy, 0)
                verifyPrepend(kind, policy, 10)
                verifyPrepend(kind, policy, 37)
            }
        }
    }

    private fun verifyPrepend(
        kind: Kind,
        policy: ParchmentPrependAnchorPolicy,
        start: Int,
    ) {
        val label = "$kind $policy $start"
        val events = mutableListOf<ParchmentPrependEvent>()
        Host(kind).use { host ->
            host.prepend = PrependAnchorOptions(policy, events::add)
            host.followTail = 8
            host.load(ids)
            if (start != 0) host.jump(start, 0)
            host.rows = listOf(99L) + ids
            host.size = 483
            host.measureWithoutPlacement(lookahead = true).placeChildren()
            host.size = 392
            val stale = host.measureWithoutPlacement()
            host.size = 288
            val placed = host.measureWithoutPlacement()
            stale.placeChildren()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(label, events.isEmpty())
            placed.placeChildren()
            host.measure()
            shadowOf(Looper.getMainLooper()).idle()
            val anchored =
                policy == ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR ||
                    (policy == ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START && start != 0)
            val expected = if (anchored) listOf(ParchmentPrependEvent(1, 0, ids[start])) else emptyList()
            assertEquals(label, expected, events)
            host.assertEdge(if (anchored) start + 1 else start, 0)
        }
    }

    @Test
    fun revertingAnUnplacedPrependDoesNotSendAnEvent() {
        for (kind in layouts) {
            val events = mutableListOf<ParchmentPrependEvent>()
            Host(kind).use { host ->
                host.prepend = PrependAnchorOptions(onPrepend = events::add)
                host.load(ids)
                host.jump(10, 7)
                host.rows = listOf(99L) + ids
                host.size = 483
                host.measureWithoutPlacement(lookahead = true).placeChildren()
                host.size = 288
                host.load(ids)
                shadowOf(Looper.getMainLooper()).idle()
                assertTrue(kind.name, events.isEmpty())
                host.assertEdge(10, 7)
            }
        }
    }

    @Test
    fun aJumpQueuedBeforeLookaheadUsesThePlacedEnd() {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.load(ids)
                host.defer = true
                host.jump(39, 0)
                assertEquals(-17.25f, host.state.dispatchRawDelta(-17.25f), 0f)
                host.predictAndPlace(288)
                host.assertEdge(36, 79)
                assertEquals(kind.name, -0.25, host.state.scrollEngine.fraction, 0.0)
            }
        }
    }

    @Test
    fun theActualViewportDeterminesWhetherToFollowAnAppendOrAShrink() {
        for (follow in listOf(0, 8)) {
            for (distance in listOf(0, 7, 9)) {
                Host(Kind.LIST).use { host ->
                    host.followTail = follow
                    host.load(ids)
                    host.jump(37, -distance)
                    val shouldFollow = follow > 0 && distance <= follow
                    host.rows = ids + 140L
                    host.size = 483
                    host.measureWithoutPlacement(lookahead = true).placeChildren()
                    host.size = 160
                    host.measureWithoutPlacement()
                    host.size = 288
                    host.measure()
                    val original = 3552L - distance
                    assertEquals(if (shouldFollow) 3648L else original, host.state.scrollOffsetPixels)
                    host.predictAndPlace(192)
                    assertEquals(if (shouldFollow) 3744L else original, host.state.scrollOffsetPixels)
                    assertEquals(!shouldFollow, host.state.canScrollForward)
                }
            }
        }
    }

    @Test
    fun aDeferredMovementRetainsItsWholeAndFractionalPixels() {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.load(ids)
                host.jump(39, 0)
                host.defer = true
                assertEquals(-47.25f, host.state.dispatchRawDelta(-47.25f), 0f)
                host.predictAndPlace(288)
                assertEquals(kind.name, 3505L, host.state.scrollOffsetPixels)
                assertEquals(kind.name, -0.25, host.state.scrollEngine.fraction, 0.0)
                host.assertEdge(36, 49)
            }
        }
    }

    private fun Host.predictAndPlace(height: Int) {
        size = 483
        measureWithoutPlacement(lookahead = true).placeChildren()
        size = height
        measure()
    }

    @Test
    fun mountedEditsKeepTheFirstRowReadingEdgeAndAnimatedTail() {
        val rows = mutableStateOf(ids)
        val height = mutableIntStateOf(288)
        val state = ParchmentState()
        val events = mutableListOf<ParchmentPrependEvent>()
        val positions = mutableMapOf<Long, Float>()
        withComposeNativeHost(96, 288, content = {
            val rowHeight = with(LocalDensity.current) { 96.toDp() }
            LookaheadScope {
                Layout(content = {
                    LazyParchmentList(state = state, followTailThreshold = 8.dp, onPrepend = events::add) {
                        items(rows.value, key = { it }) { id ->
                            Box(
                                Modifier.height(rowHeight).animateItem().onGloballyPositioned {
                                    positions[id] = it.positionInRoot().y
                                },
                            )
                        }
                    }
                }) { children, _ ->
                    val size = if (isLookingAhead) 483 else height.intValue
                    val child = children.single().measure(Constraints.fixed(96, size))
                    layout(96, 288) { child.place(0, 0) }
                }
            }
        }) { host ->
            rows.value = listOf(99L) + ids
            host.stepFrames(3)
            assertEquals(0L, state.scrollOffsetPixels)
            assertEquals(0f, positions[99L])
            runBlocking { state.scrollToItem(11, 7) }
            host.stepFrames(3)
            val animator = (state.targetResolver as BaseParchmentLayoutController).animator
            val layer = requireNotNull(animator.placementFor(110L, IntOffset.Zero).layer)
            rows.value = listOf(98L) + rows.value
            host.stepFrames(3)
            assertEquals(listOf(ParchmentPrependEvent(1, 0, 110L)), events)
            assertEquals(-7f, positions[110L])
            assertSame(layer, animator.placementFor(110L, IntOffset.Zero).layer)
            assertFalse(layer.isReleased)
            verifyMotion(state, host)
            runBlocking { state.scrollToItem(rows.value.lastIndex) }
            host.stepFrames(3)
            rows.value += 140L
            host.stepFrames(3)
            assertFalse(state.canScrollForward)
            assertEquals(192f, positions[140L])
            height.intValue = 192
            host.stepFrames(3)
            assertFalse(state.canScrollForward)
            assertEquals(96f, positions[140L])
            assertEquals(-1.25f, state.dispatchRawDelta(-1.25f), 0f)
            host.stepFrames(3)
            assertEquals(97f, positions[140L])
            assertEquals(-0.25, state.scrollEngine.fraction, 0.0)
        }
    }

    private fun verifyMotion(
        state: ParchmentState,
        host: ComposeNativeHost,
    ) {
        var now = 1_000_000L
        state.scrollEngine.velocityClockNanos = { now }
        runBlocking {
            state.scroll {
                repeat(3) {
                    now += 16_000_000L
                    assertEquals(8f, scrollBy(8f), 0f)
                    host.stepFrames(1)
                }
                assertEquals(500f, readLiveScrollVelocity(state), 0f)
            }
        }
        state.scrollEngine.velocityClockNanos = null
    }
}
