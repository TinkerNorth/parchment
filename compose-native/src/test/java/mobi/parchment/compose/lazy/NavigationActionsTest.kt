// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.internal.core.ParchmentSemanticsNode
import mobi.parchment.compose.lazy.internal.focus.KeyboardNav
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
internal class NavigationActionsTest {
    private val ids = (100L until 140L).toList()

    @Test
    fun semanticJumpBackToAnUnmeasuredTallRowKeepsTheTargetAtTheLeadingEdge() {
        for (kind in listOf(Kind.LIST, Kind.SHELF, Kind.GRID)) {
            for (extent in listOf(48, 144, 288)) {
                Host(kind).use { host ->
                    host.extent = extent
                    host.load(ids)
                    host.jump(30, 0)
                    assertTrue(host.actions().jump(12))
                    host.assertEdge(12, 0)
                    host.measure()
                    host.assertEdge(12, 0)
                }
            }
        }
    }

    @Test
    fun indexAndEndUseAppendedRowsBeforeTheNextMeasure() {
        for (kind in Kind.entries) {
            Host(kind).use { host ->
                host.load(ids.take(8))
                val actions = host.actions()
                host.rows = ids
                assertTrue(actions.jump(30))
                host.assertEdge(30, 0)
                host.rows = ids + 140L
                assertTrue(host.key(KeyboardNav.NAV_ACTION_END))
                val visible = host.state.layoutInfo.visibleItemsInfo
                assertTrue(kind.name, visible.any { it.key == 140L })
            }
        }
    }

    @Test
    fun directionalInputCanLeaveThePreviousEndWhenTheKeyMovesAway() {
        for (page in listOf(false, true)) {
            Host(Kind.PAGER).use { host ->
                host.load(ids)
                host.jump(ids.lastIndex, 0)
                val actions = host.actions()
                host.rows = ids.toMutableList().apply { add(12, removeAt(lastIndex)) }
                if (page) {
                    assertTrue(host.key(KeyboardNav.NAV_ACTION_PAGE_FORWARD))
                    host.assertEdge(13, 0)
                } else {
                    assertTrue(actions.scroll(0f, 7f))
                    host.assertEdge(12, 7)
                }
            }
        }
    }

    @Test
    fun pageKeysUseTheViewportMeasuredDuringTheAction() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.jump(12, 7)
            val initial = host.requests
            host.size = 144
            assertTrue(host.key(KeyboardNav.NAV_ACTION_PAGE_FORWARD))
            host.assertEdge(13, 7)
            host.size = 288
            assertTrue(host.key(KeyboardNav.NAV_ACTION_PAGE_BACKWARD))
            host.assertEdge(12, 7)
            assertEquals(initial + 2, host.requests)
        }
    }

    @Test
    fun pageKeysRequireMeasurementAndLeaveAcceptedPixelsAlone() {
        val host = Host(Kind.PAGER)
        try {
            host.load(ids)
            host.jump(12, 7)
            host.defer = true
            assertEquals(24f, host.state.dispatchRawDelta(24f), 0f)
            assertFalse(host.key(KeyboardNav.NAV_ACTION_PAGE_FORWARD))
            assertEquals(12L * host.size + 31L, host.state.scrollOffsetPixels)
            host.size = 144
            host.defer = false
            host.measure()
            host.assertEdge(12, 31)
            assertTrue(host.key(KeyboardNav.NAV_ACTION_PAGE_BACKWARD))
            host.assertEdge(11, 31)
        } finally {
            host.close()
        }
    }

    @Test
    fun rejectedActionsPreserveTheAnchorAndCommandGeneration() {
        for (kind in Kind.entries) {
            Host(kind).use { host ->
                host.load(ids)
                host.jump(12, 7)
                val actions = host.actions()
                assertFalse(actions.jump(-1))
                assertFalse(actions.jump(ids.size))
                host.size = 0
                host.measure()
                assertFalse(kind.name, actions.jump(0))
                assertFalse(kind.name, host.key(KeyboardNav.NAV_ACTION_END))
                host.size = 288
                host.measure()
                host.assertEdge(12, 7)
                assertEquals(1, host.state.scrollCommandGeneration)
            }
        }
    }

    @Test
    fun retainedActionsCannotMoveTheNewOwnerOfAReusedState() {
        val state = ParchmentState()
        val actions =
            Host(Kind.PAGER, state).use { host ->
                host.load(ids)
                host.actions()
            }
        Host(Kind.LIST, state).use { host ->
            host.load(ids)
            host.jump(12, 7)
            assertFalse(actions.jump(0))
            assertFalse(actions.scroll(0f, 96f))
            val moved = runBlocking { actions[SemanticsActions.ScrollByOffset](Offset(0f, 96f)) }
            assertEquals(Offset.Zero, moved)
            host.assertEdge(12, 7)
        }
    }

    @Test
    fun pageKeysAndAccessibilityUseTheLiveClippedLengthOnBothAxes() {
        for (kind in listOf(Kind.LIST, Kind.SHELF)) {
            for (direction in LayoutDirection.entries) {
                Host(kind, direction = direction).use { it.verifyPaging(kind == Kind.LIST) }
                Host(kind, direction = direction).use { host ->
                    host.reverse = true
                    host.verifyPaging(kind == Kind.LIST)
                }
            }
        }
    }

    private fun Host.verifyPaging(vertical: Boolean) {
        size = 480
        load(ids)
        val actions = actions()
        val mirrored = reverse xor (!vertical && direction == LayoutDirection.Rtl)
        val forward = if (mirrored) KeyboardNav.NAV_ACTION_PAGE_BACKWARD else KeyboardNav.NAV_ACTION_PAGE_FORWARD
        val backward = if (mirrored) KeyboardNav.NAV_ACTION_PAGE_FORWARD else KeyboardNav.NAV_ACTION_PAGE_BACKWARD
        assertEquals(480f, actions.pageLength())
        padding =
            if (vertical) {
                PaddingValues(top = 96.dp, bottom = 192.dp)
            } else {
                PaddingValues(start = 96.dp, end = 192.dp)
            }
        measure()
        assertEquals(480f, actions.pageLength())
        clip = true
        measure()
        assertEquals(192f, actions.pageLength())
        assertTrue(key(forward))
        assertEquals(listOf(2, 3), state.layoutInfo.visibleItemsInfo.map { it.index })
        assertTrue(key(backward))
        assertEquals(0L, state.scrollOffsetPixels)
        val amount = if (mirrored) -actions.pageLength() else actions.pageLength()
        assertTrue(if (vertical) actions.scroll(0f, amount) else actions.scroll(amount, 0f))
        assertEquals(listOf(2, 3), state.layoutInfo.visibleItemsInfo.map { it.index })
    }

    @Test
    fun acceptedInputOwnsTheScrollAfterInterruptingAnAnimation() {
        for (action in Action.entries) {
            val clock = BroadcastFrameClock()
            Host(Kind.LIST).use { host ->
                host.load(ids)
                runBlocking(clock) {
                    val animation = launch { host.state.animateScrollToItem(14) }
                    clock.advance(0, 5)
                    val before = host.state.scrollOffsetPixels
                    assertTrue(before > 0L && !animation.isCompleted)
                    val expected = host.interrupt(action, before)
                    assertEquals(action.name, expected, host.state.scrollOffsetPixels)
                    clock.advance(5, 90)
                    assertEquals(action.name, expected, host.state.scrollOffsetPixels)
                    assertTrue(action.name, animation.isCancelled)
                    assertFalse(host.state.isScrollInProgress)
                }
            }
        }
    }

    private enum class Action { HOME, INDEX, PAGE, DELTA, DETACH }

    private fun Host.interrupt(
        action: Action,
        before: Long,
    ): Long =
        when (action) {
            Action.HOME -> {
                assertTrue(key(KeyboardNav.NAV_ACTION_HOME))
                0L
            }
            Action.INDEX -> {
                assertTrue(actions().jump(3))
                288L
            }
            Action.PAGE -> {
                assertTrue(key(KeyboardNav.NAV_ACTION_PAGE_FORWARD))
                before + size
            }
            Action.DELTA -> {
                assertTrue(actions().scroll(0f, 96f))
                before + 96L
            }
            Action.DETACH -> {
                state.detach(controller)
                before
            }
        }

    @Test
    fun indexCommandReplacesARevealAndDeltaInterruptsIt() {
        val clock = BroadcastFrameClock()
        Host(Kind.LIST).use { host ->
            host.load(ids)
            runBlocking(clock) {
                val replaced = async { host.state.revealItem(114L) }
                clock.advance(0, 5)
                assertTrue(host.actions().jump(0))
                clock.advance(5, 90)
                assertEquals(ParchmentScrollOutcome.REPLACED, replaced.await())
                val interrupted = async { host.state.revealItem(114L) }
                clock.advance(90, 95)
                assertTrue(host.actions().scroll(0f, -96f))
                clock.advance(95, 180)
                assertEquals(ParchmentScrollOutcome.INTERRUPTED, interrupted.await())
            }
        }
    }

    @Test
    fun synchronousActionSupersedesAnAnimationWaitingForThePreviousOneToRelease() {
        val clock = BroadcastFrameClock()
        Host(Kind.LIST).use { host ->
            host.load(ids)
            runBlocking(clock) {
                val first = launch { host.state.animateScrollToItem(14) }
                clock.advance(0, 5)
                val next = launch(start = CoroutineStart.UNDISPATCHED) { host.state.animateScrollToItem(12) }
                assertTrue(host.actions().jump(2))
                clock.advance(5, 90)
                host.assertEdge(2, 0)
                assertTrue(first.isCancelled)
                assertTrue(next.isCancelled)
            }
        }
    }

    @Test
    fun cancelledMutationCannotMoveTheNewTargetWhileUnwinding() {
        val clock = BroadcastFrameClock()
        Host(Kind.LIST).use { host ->
            host.load(ids)
            runBlocking(clock) {
                var consumed = -1f
                val first =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        host.state.scroll {
                            try {
                                clock.withFrameNanos { }
                            } finally {
                                consumed = scrollBy(96f)
                            }
                        }
                    }
                assertTrue(host.actions().jump(12))
                clock.advance(0, 2)
                assertTrue(first.isCancelled)
                assertEquals(0f, consumed)
                host.assertEdge(12, 0)
            }
        }
    }

    @Test
    fun resolutionCannotOverwriteAnIndexRequestedByTheAspectRatioProvider() {
        Host(Kind.MASONRY).use { host ->
            var request = false
            host.ratios =
                ItemAspectRatios {
                    if (request) {
                        request = false
                        host.jump(1, 0)
                    }
                    1f
                }
            host.load(ids)
            request = true
            assertFalse(host.actions().jump(35))
            host.assertEdge(1, 0)
            assertEquals(1, host.state.scrollCommandGeneration)
        }
    }

    @Test
    fun cancellationCanSynchronouslySubmitANewerJump() {
        Host(Kind.LIST).use { host ->
            host.load(ids)
            host.duringCancellation({ assertTrue(host.actions().jump(3)) }) {
                assertFalse(host.actions().jump(12))
            }
            host.assertEdge(3, 0)
            host.duringCancellation({ host.jump(4, 0) }) {
                assertFalse(host.key(KeyboardNav.NAV_ACTION_PAGE_FORWARD))
            }
            host.assertEdge(4, 0)
            host.duringCancellation({ host.jump(5, 0) }) {
                assertFalse(host.actions().scroll(0f, 96f))
            }
            host.assertEdge(5, 0)
        }
    }

    @Test
    fun cancellationCanTransferOwnershipWithoutMovingOrDetachingTheNextLayout() {
        for (detach in listOf(false, true)) {
            Host(Kind.LIST).use { host ->
                host.load(ids)
                lateinit var fresh: Host
                val transfer = {
                    host.state.detach(host.controller)
                    fresh = Host(Kind.SHELF, host.state)
                    fresh.load(ids.take(20))
                }
                host.duringCancellation(transfer) {
                    if (detach) host.state.detach(host.controller) else assertFalse(host.actions().jump(12))
                }
                fresh.use {
                    host.state.detach(host.controller)
                    it.assertEdge(0, 0)
                    assertTrue(it.actions().jump(5))
                    it.assertEdge(5, 0)
                }
            }
        }
    }

    private fun Host.duringCancellation(
        onCancel: () -> Unit,
        input: () -> Unit,
    ) {
        runBlocking {
            val mutation =
                launch(Dispatchers.Unconfined) {
                    try {
                        state.scroll { awaitCancellation() }
                    } finally {
                        onCancel()
                    }
                }
            input()
            assertTrue(mutation.isCancelled)
        }
    }

    @Test
    fun higherPriorityRequestsAreProtectedWhileWaitingForTheScrollLock() {
        for (priority in listOf(MutatePriority.UserInput, MutatePriority.PreventUserInput)) {
            Host(Kind.LIST).use { host ->
                host.load(ids)
                host.verifyQueuedPriority(priority)
                host.assertEdge(1, 0)
                assertTrue(host.actions().jump(3))
                host.assertEdge(3, 0)
            }
        }
    }

    private fun Host.verifyQueuedPriority(priority: MutatePriority) {
        runBlocking {
            val old = launch(start = CoroutineStart.UNDISPATCHED) { state.scroll { awaitCancellation() } }
            val pending = launch(start = CoroutineStart.UNDISPATCHED) { state.scroll(priority) { scrollBy(96f) } }
            assertFalse(actions().jump(12))
            assertFalse(actions().scroll(0f, 96f))
            assertFalse(key(KeyboardNav.NAV_ACTION_PAGE_FORWARD))
            pending.join()
            assertTrue(old.isCancelled)
            assertFalse(pending.isCancelled)
        }
    }

    @Test
    fun synchronousActionsRespectPreventUserInput() {
        Host(Kind.LIST).use { host ->
            host.load(ids)
            runBlocking {
                host.state.scroll(MutatePriority.PreventUserInput) {
                    assertFalse(host.actions().jump(12))
                    assertFalse(host.actions().scroll(0f, 96f))
                    assertFalse(host.key(KeyboardNav.NAV_ACTION_PAGE_FORWARD))
                }
            }
            assertEquals(0L, host.state.scrollOffsetPixels)
            assertEquals(0, host.state.scrollCommandGeneration)
        }
    }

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

    private fun Host.actions(): SemanticsConfiguration {
        val node = ParchmentSemanticsNode(controller, direction, null)
        return SemanticsConfiguration().also { with(node) { it.applySemantics() } }
    }

    private fun Host.key(action: Int): Boolean = KeyboardNav.executeNavigationAction(controller, action, direction)

    private fun SemanticsConfiguration.jump(index: Int): Boolean {
        val jump = requireNotNull(this[SemanticsActions.ScrollToIndex].action)
        return jump(index)
    }

    private fun SemanticsConfiguration.scroll(
        x: Float,
        y: Float,
    ): Boolean = requireNotNull(this[SemanticsActions.ScrollBy].action)(x, y)

    private fun SemanticsConfiguration.pageLength(): Float {
        val lengths = mutableListOf<Float>()
        assertTrue(requireNotNull(this[SemanticsActions.GetScrollViewportLength].action)(lengths))
        return lengths.single()
    }
}
