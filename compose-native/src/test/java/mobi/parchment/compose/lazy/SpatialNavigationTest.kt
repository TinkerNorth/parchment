// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.layout.Remeasurement
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.internal.focus.KeyboardNav
import mobi.parchment.compose.lazy.internal.layout.SpatialRatioCache
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class SpatialNavigationTest {
    private val ids = (100L until 140L).toList()

    @Test
    fun signedJumpFromARatioCallbackCanMoveBeforeOrBeyondTheCurrentRequest() {
        for (target in listOf(1, 35)) {
            withSpatialRequest({ jump(target, -7) }) {
                assertFalse(scrollToIndex(20))
                assertEdge(target, -7)
                assertEquals(1, state.scrollCommandGeneration)
                assertTrue(scrollToIndex(12))
                assertEdge(12, 0)
            }
        }
    }

    @Test
    fun resolutionRespectsTheLastJumpEvenWhenTheHostDefersLayout() {
        withSpatialRequest({
            assertTrue(key(KeyboardNav.NAV_ACTION_END))
            assertTrue(scrollToIndex(30))
        }) {
            defer = true
            assertFalse(key(KeyboardNav.NAV_ACTION_END))
            assertEquals(1, requests)
            assertEquals(2, state.scrollCommandGeneration)
            defer = false
            measure()
            assertEdge(30, 0)
        }
    }

    @Test
    fun revealReplacedDuringPackingDoesNotMoveTheNewTarget() {
        withSpatialRequest({ jump(6, 4) }) {
            val result = runBlocking { state.revealItem(120L, animate = false) }
            assertEquals(ParchmentScrollOutcome.REPLACED, result)
            assertEdge(6, 4)
        }
    }

    @Test
    fun resolutionCannotMoveANewOwnerOrReplayADeferredJump() {
        lateinit var fresh: Host
        withSpatialRequest({
            jump(12, 0)
            state.detach(controller)
            fresh = Host(Kind.LIST, state)
            fresh.load(ids.take(8))
        }) {
            assertFalse(scrollToIndex(20))
            fresh.use {
                it.assertEdge(0, 0)
                assertEquals(0, it.requests)
                assertEquals(480L, state.scrollEngine.maximum)
            }
        }
    }

    @Test
    fun appendStillChecksRatiosPackedByANestedJump() {
        for (kind in listOf(Kind.MASONRY, Kind.JUSTIFIED)) {
            Host(kind).use { host ->
                var changed = false
                var request = false
                host.ratios =
                    ItemAspectRatios { position ->
                        if (request) {
                            request = false
                            val result = runBlocking { host.state.revealItem(135L, animate = false) }
                            assertEquals(ParchmentScrollOutcome.COMPLETED, result)
                        }
                        if (changed && position == 12) 2f else 1f
                    }
                host.load(ids)
                request = true
                assertFalse(host.scrollToIndex(5))
                host.assertEdge(35, 0)
                changed = true
                host.load(ids + 140L)
                host.jump(20, 0)
                host.assertEdge(20, 0)
                assertEquals(20L * 96 - 48, host.state.scrollOffsetPixels)
            }
        }
    }

    @Test
    fun cancelledIndexRequestCannotReappearOnTheNextMeasure() {
        withSpatialRequest({ assertTrue(scrollToIndex(30)) }) {
            runBlocking {
                val replaced = launch { state.scrollToItem(20) }
                replaced.join()
                assertTrue(replaced.isCancelled)
            }
            assertEdge(30, 0)
            measure()
            assertEdge(30, 0)
        }
    }

    @Test
    fun failedRatioLookupLeavesTheNextJumpUsable() {
        val failure = IllegalStateException("ratio failure")
        withSpatialRequest({ throw failure }) {
            val observed = runCatching { scrollToIndex(20) }.exceptionOrNull()
            assertTrue(observed === failure)
            assertTrue(scrollToIndex(30))
            assertEdge(30, 0)
        }
    }

    @Test
    fun aLaterJumpCanReplaceAnotherWhileResolvingItsUnpackedTail() {
        for (kind in listOf(Kind.MASONRY, Kind.JUSTIFIED)) {
            Host(kind).use { host ->
                var armed = false
                host.ratios =
                    ItemAspectRatios { position ->
                        if (armed) {
                            when (position) {
                                8 -> assertTrue(host.scrollToIndex(35))
                                30 -> assertTrue(host.scrollToIndex(15))
                            }
                        }
                        1f
                    }
                host.load(ids)
                armed = true
                assertFalse(host.scrollToIndex(12))
                host.assertEdge(15, 0)
                assertEquals(2, host.state.scrollCommandGeneration)
                assertEquals(1, host.requests)
            }
        }
    }

    @Test
    fun cancelledRatioCallbackCannotReplaceTheCurrentInput() {
        withSpatialRequest({
            runBlocking {
                val cancelled =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        cancel()
                        state.scrollToItem(28)
                    }
                assertTrue(cancelled.isCancelled)
            }
        }) {
            assertTrue(scrollToIndex(20))
            assertEdge(20, 0)
            assertEquals(1, state.scrollCommandGeneration)
        }
    }

    @Test
    fun animatedReplacementFromARatioCallbackStillGlides() {
        val clock = BroadcastFrameClock()
        for (kind in listOf(Kind.MASONRY, Kind.JUSTIFIED)) {
            Host(kind).use { host ->
                runBlocking(clock) {
                    var armed = false
                    lateinit var animation: Job
                    host.ratios =
                        ItemAspectRatios {
                            if (armed) {
                                armed = false
                                animation =
                                    launch(start = CoroutineStart.UNDISPATCHED) {
                                        host.state.animateScrollToItem(12, 7)
                                    }
                            }
                            1f
                        }
                    host.load(ids)
                    armed = true
                    assertFalse(host.scrollToIndex(20))
                    assertTrue(animation.isActive)
                    assertEquals(0L, host.state.scrollOffsetPixels)
                    clock.advance(0, 5)
                    assertTrue(host.state.scrollOffsetPixels in 1L until (12 * 96L + 7))
                    clock.advance(5, 90)
                    assertTrue(animation.isCompleted && !animation.isCancelled)
                    host.assertEdge(12, 7)
                }
            }
        }
    }

    @Test
    fun synchronousRevealDuringInputUsesTheNestedKey() {
        withSpatialRequest({
            val result = runBlocking { state.revealItem(130L, animate = false) }
            assertEquals(ParchmentScrollOutcome.COMPLETED, result)
        }) {
            assertFalse(scrollToIndex(20))
            assertEdge(30, 0)
        }
    }

    @Test
    fun replacingTheHostSkipsEvenTheDeferredLookup() {
        val replacement =
            object : Remeasurement {
                override fun forceRemeasure() = error("Retired request reached the new host")
            }
        for (kind in listOf(Kind.MASONRY, Kind.JUSTIFIED)) {
            Host(kind).use { host ->
                var armed = false
                host.ratios =
                    ItemAspectRatios { position ->
                        if (armed) {
                            armed = false
                            host.jump(35, 0)
                            host.state.scrollEngine.onRemeasurementAvailable(replacement)
                        }
                        check(position < 25) { "Resolved a deferred jump after the host changed" }
                        1f
                    }
                host.load(ids)
                armed = true
                assertFalse(host.scrollToIndex(12))
                host.assertEdge(0, 0)
                assertFalse(armed)
            }
        }
    }

    @Test
    fun resetDuringLookupCannotRepopulateAnOldPrefix() {
        for (trigger in listOf(0, 8)) {
            val source =
                object : ItemAspectRatios {
                    val cache = SpatialRatioCache(this)
                    var reset = false

                    override fun getItemAspectRatio(position: Int): Float {
                        if (reset) return 2f
                        if (position == trigger) {
                            reset = true
                            cache.clear()
                        }
                        return 1f
                    }
                }
            val cache = source.cache
            for (position in 0..trigger) cache.getItemAspectRatio(position)
            for (position in 0..trigger) assertEquals(2f, cache.getItemAspectRatio(position), 0f)
        }
    }

    private fun withSpatialRequest(
        request: Host.() -> Unit,
        verify: Host.() -> Unit,
    ) {
        for (kind in listOf(Kind.MASONRY, Kind.JUSTIFIED)) {
            Host(kind).use { host ->
                var armed = false
                host.ratios =
                    ItemAspectRatios {
                        if (armed) {
                            armed = false
                            host.request()
                        }
                        1f
                    }
                host.load(ids)
                armed = true
                host.verify()
                assertFalse(armed)
            }
        }
    }

    private fun Host.key(action: Int): Boolean = KeyboardNav.executeNavigationAction(controller, action, direction)

    private suspend fun BroadcastFrameClock.advance(
        start: Int,
        end: Int,
    ) {
        for (frame in start until end) {
            yield()
            sendFrame(frame * 16_000_000L)
        }
        yield()
    }
}
