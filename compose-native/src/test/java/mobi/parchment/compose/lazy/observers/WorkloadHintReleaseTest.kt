// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.os.Looper
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentWorkloadHints
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.TestStepFrameClock
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.WorkloadHintSink
import mobi.parchment.widget.adapterview.WorkloadHintSink.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class WorkloadHintReleaseTest {
    private val state = ParchmentState()
    private val events = mutableListOf<Reason>()
    private var nowNanos = 1_000_000_000L
    private val sink = WorkloadHintSink { _, _, reason -> events.add(reason) }

    @Test
    fun finalMovementWithIdleSnapshotCountsBeforeStop() {
        release(stopFirst = false)
        assertEquals(listOf(Reason.TOUCH_DOWN, Reason.FLING_START), events)
    }

    @Test
    fun stopBeforeSnapshotStillCountsTheFinalMovement() {
        release(stopFirst = true)
        assertEquals(listOf(Reason.TOUCH_DOWN, Reason.FLING_START), events)
    }

    @Test
    fun releaseInsideTheCooldownDoesNotHint() {
        release(stopFirst = false, releaseMs = 249L)
        assertEquals(listOf(Reason.TOUCH_DOWN), events)
    }

    @Test
    fun subFrameMotionDoesNotCarryIntoAnotherScroll() {
        release(stopFirst = true, windowMs = 15L) { host ->
            assertEquals(listOf(Reason.TOUCH_DOWN), events)
            nowNanos += 1_000_000L
            runBlocking {
                state.scroll(MutatePriority.UserInput) {
                    assertEquals(1f, scrollBy(1f), 0f)
                    host.stepFrames(1)
                }
            }
            host.stepFrames(1)
            assertEquals(listOf(Reason.TOUCH_DOWN), events)
        }
    }

    @Test
    fun slowReleaseDoesNotClaimTheNextJump() {
        release(stopFirst = true, pixels = 23f) { host ->
            assertEquals(listOf(Reason.TOUCH_DOWN), events)
            runBlocking { state.scrollToItem(12) }
            host.stepFrames(1)
            assertEquals(12, state.firstVisibleItemIndex)
            assertEquals(listOf(Reason.TOUCH_DOWN, Reason.PROGRAMMATIC_JUMP), events)
        }
    }

    @Test
    fun coalescedInputAndIdleCorrectionsDoNotImplyAnItemCommand() {
        withList { host ->
            runBlocking {
                state.scroll(MutatePriority.UserInput) { assertEquals(40f, scrollBy(40f), 0f) }
            }
            host.stepFrames(1)
            assertEquals(40L, state.scrollOffsetPixels)
            assertTrue(events.toString(), events.isEmpty())
            assertEquals(1f, state.dispatchRawDelta(1f), 0f)
            host.stepFrames(1)
            state.scrollEngine.setOffsetSilently(42L)
            host.stepFrames(1)
            assertEquals(0, state.scrollCommandGeneration)
            assertTrue(events.toString(), events.isEmpty())
            runBlocking { state.scrollToItem(8) }
            host.stepFrames(1)
            assertEquals(8, state.firstVisibleItemIndex)
            assertEquals(listOf(Reason.PROGRAMMATIC_JUMP), events)
        }
    }

    @Test
    fun itemCommandsAreRecognizedEvenWithoutAnImmediateChangeInOffset() {
        withList { host ->
            runBlocking { state.scrollToItem(0) }
            host.stepFrames(1)
            assertEquals(0L, state.scrollOffsetPixels)
            assertEquals(listOf(Reason.PROGRAMMATIC_JUMP), events)
            nowNanos += 250_000_000L
            runBlocking(TestStepFrameClock()) { state.animateScrollToItem(3) }
            host.stepFrames(1)
            assertEquals(3, state.firstVisibleItemIndex)
            assertEquals(listOf(Reason.PROGRAMMATIC_JUMP, Reason.PROGRAMMATIC_JUMP), events)
        }
    }

    private fun release(
        stopFirst: Boolean,
        releaseMs: Long = 250L,
        pixels: Float = 24f,
        windowMs: Long = 16L,
        after: (ComposeNativeHost) -> Unit = {},
    ) {
        withList { host ->
            val start = DragInteraction.Start()
            assertTrue(state.interactionSource.tryEmit(start))
            host.stepFrames(1)
            assertEquals(listOf(Reason.TOUCH_DOWN), events)
            nowNanos += (releaseMs - windowMs) * 1_000_000L
            runBlocking {
                state.scroll(MutatePriority.UserInput) {
                    assertEquals(1f, scrollBy(1f), 0f)
                    host.stepFrames(1)
                    nowNanos += windowMs * 1_000_000L
                    // Queue Stop first so the collector can run before snapshot delivery.
                    if (stopFirst) assertTrue(state.interactionSource.tryEmit(DragInteraction.Stop(start)))
                    assertEquals(pixels, scrollBy(pixels), 0f)
                }
            }
            if (stopFirst) shadowOf(Looper.getMainLooper()).idle()
            Snapshot.sendApplyNotifications()
            host.stepFrames(1)
            if (!stopFirst) assertTrue(state.interactionSource.tryEmit(DragInteraction.Stop(start)))
            host.stepFrames(1)
            assertEquals(1L + pixels.toLong(), state.scrollOffsetPixels)
            assertEquals(0, state.scrollCommandGeneration)
            after(host)
        }
    }

    private fun withList(block: (ComposeNativeHost) -> Unit) {
        state.scrollEngine.velocityClockNanos = { nowNanos }
        withComposeNativeHost(
            360,
            480,
            content = {
                val hints = Modifier.fillMaxSize().parchmentWorkloadHints(state, sink)
                LazyParchmentList(state = state, modifier = hints) {
                    items(40) { Box(Modifier.fillMaxWidth().height(90.dp)) }
                }
            },
            block = block,
        )
    }
}
