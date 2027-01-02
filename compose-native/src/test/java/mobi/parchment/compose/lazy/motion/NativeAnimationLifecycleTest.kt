// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.animation.core.tween
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeAnimationLifecycleTest {
    private val spec = ParchmentItemAnimationSpec(tween(150), tween(150), tween(150))
    private val frame = AnimationFrameContext(0L, IntOffset.Zero, false) { true }

    @Test
    public fun disabledFramesReleaseActiveItemsWithoutReadingOrRetainingRowsForTheNextFrame() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + BroadcastFrameClock())
        try {
            val animator = ParchmentItemAnimator(scope, null)
            animator.prepareFrame(listOf(entry(0, spec)), frame)
            val entries = CountingRows(entry(100, spec))
            val disabled = AnimationFrameContext(0L, IntOffset.Zero, true) { true }
            repeat(3) { animator.prepareFrame(entries, disabled) }
            assertFalse(animator.hasActiveAnimations)
            assertEquals(0, entries.reads)
            val next = entry(200, spec)
            animator.prepareFrame(listOf(next), frame)
            assertEquals(next.offset, animator.placementFor(next.key, next.offset).offset)
            animator.releaseAll()
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun frameReusesItsBufferSkippingRowsUntilAnimationOrCleanupNeedsThem() {
        val records = frame.entries
        val size = IntSize(100, 100)
        frame.record(1L, IntOffset.Zero, size, null)
        frame.record(2L, IntOffset.Zero, size, ParchmentItemAnimationSpec(null, null, null))
        assertTrue(records.isEmpty())
        frame.record(3L, IntOffset.Zero, size, spec)
        assertEquals(3L, records.single().key)
        frame.reset(frame.snapshot, disabled = false, active = true)
        frame.record(4L, IntOffset.Zero, size, null)
        assertEquals(4L, records.single().key)
        frame.reset(frame.snapshot, disabled = true, active = true)
        frame.record(5L, IntOffset.Zero, size, spec)
        assertTrue(records.isEmpty())
        assertSame(records, frame.entries)
    }

    @Test
    public fun droppingOnlyFadeOutReleasesItsLayerImmediatelyAndCanReenableIt() {
        lateinit var graphics: GraphicsContext
        withComposeNativeHost(120, 120, content = { graphics = LocalGraphicsContext.current }) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + BroadcastFrameClock())
            val animator = ParchmentItemAnimator(scope, graphics)
            try {
                animator.prepareFrame(listOf(entry(0, spec)), frame)
                val old = checkNotNull(animator.placementFor(1L, IntOffset.Zero).layer)
                assertFalse(old.isReleased)
                val placementOnly = ParchmentItemAnimationSpec(null, spec.placementSpec, null)
                animator.prepareFrame(listOf(entry(0, placementOnly)), frame)
                assertTrue(animator.hasActiveAnimations)
                assertTrue(old.isReleased)
                assertNull(animator.placementFor(1L, IntOffset.Zero).layer)
                animator.prepareFrame(listOf(entry(0, spec)), frame)
                val next = checkNotNull(animator.placementFor(1L, IntOffset.Zero).layer)
                assertFalse(next.isReleased)
                animator.releaseAll()
                assertTrue(next.isReleased)
            } finally {
                animator.releaseAll()
                scope.cancel()
            }
        }
    }

    private fun entry(
        y: Int,
        animation: ParchmentItemAnimationSpec,
    ): VisibleItemAnimationInput = VisibleItemAnimationInput(1L, IntOffset(0, y), IntSize(100, 100), animation)

    private class CountingRows(
        val row: VisibleItemAnimationInput,
    ) : AbstractList<VisibleItemAnimationInput>() {
        var reads: Int = 0
        override val size: Int = 1

        override fun get(index: Int): VisibleItemAnimationInput {
            reads++
            return row
        }
    }
}

internal fun AnimationFrameContext(
    scrollOffset: Long,
    scrollShift: IntOffset,
    animationsDisabled: Boolean,
    isStillInSnapshot: (Long) -> Boolean,
): AnimationFrameContext {
    require(scrollOffset >= 0L)
    val frame = AnimationFrameContext()
    frame.scrollShift = scrollShift
    frame.reset({ if (isStillInSnapshot(it)) 0 else -1 }, animationsDisabled, active = false)
    return frame
}
