// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class DeckReleaseMotionTest {
    @Test
    public fun brakingPastTheThresholdDoesNotReverseARightwardSwipe() {
        // A smooth 45% swipe on a 60 Hz display. A quadratic fit reports negative final velocity.
        swipe(
            intArrayOf(145, 257, 342, 403, 443, 468, 481, 485, 486),
            ParchmentCardSwipeDirection.RIGHT,
            elapsed = frames(9, 60),
        )
    }

    @Test
    public fun aRapidFlickStillCommitsAfterAStationaryUp() {
        swipe(intArrayOf(30, 61, 92, 123, 154), ParchmentCardSwipeDirection.RIGHT)
    }

    @Test
    public fun aOnePixelCorrectionDoesNotCancelAQuickFlick() {
        swipe(intArrayOf(30, 61, 92, 123, 154, 153), ParchmentCardSwipeDirection.RIGHT)
    }

    @Test
    public fun aOnePixelCorrectionDoesNotTurnBrakingIntoAReverseFlick() {
        swipe(
            intArrayOf(145, 257, 342, 403, 443, 468, 481, 485, 486, 485),
            ParchmentCardSwipeDirection.RIGHT,
            elapsed = frames(10, 60),
        )
    }

    @Test
    public fun theLastFreshFrameCanStillCommitAFlick() {
        swipe(intArrayOf(30, 61, 92, 123, 154), ParchmentCardSwipeDirection.RIGHT, hold = 40L)
    }

    @Test
    public fun theFirstStaleFrameDoesNotCommitAFlick() {
        swipe(intArrayOf(30, 61, 92, 123, 154), null, hold = 41L)
    }

    @Test
    public fun aVerticalFlickAfterAHorizontalOneUsesTheFreshAxis() {
        swipe(
            intArrayOf(30, 61, 92, 123, 154, 154, 154, 154, 154, 154),
            ParchmentCardSwipeDirection.DOWN,
            vertical = intArrayOf(0, 0, 0, 0, 0, 25, 50, 75, 100, 125),
        )
    }

    @Test
    public fun brakingPastTheThresholdCanDismissUpwardAsWell() {
        swipe(
            IntArray(9),
            ParchmentCardSwipeDirection.UP,
            elapsed = frames(9, 60),
            vertical = intArrayOf(-106, -190, -252, -298, -328, -347, -356, -359, -360),
        )
    }

    @Test
    public fun anUnevenlyPacedRightwardSwipeCanStillClearTheThreshold() {
        // A 120 Hz drag with three consecutive moves arriving seven milliseconds late.
        val early = intArrayOf(85, 161, 229, 290, 343, 390, 431, 466, 495, 520)
        val late = intArrayOf(540, 556, 569, 578, 585, 589, 592, 593, 594, 595)
        val times = LongArray(20) { ((it + 1) * 1000L + 40) / 120 }
        for (i in 7..9) times[i] += 7L
        swipe(early + late, ParchmentCardSwipeDirection.RIGHT, elapsed = times)
    }

    @Test
    public fun noiseAfterAPauseDoesNotTurnARightwardSwipeIntoALeftDismissal() {
        // Keep delivering MOVE events even during a pause on the horizontal axis.
        swipe(
            intArrayOf(97, 194, 291, 388, 485, 485, 485, 485, 485, 485, 484),
            ParchmentCardSwipeDirection.RIGHT,
            vertical = IntArray(11) { it },
        )
    }

    @Test
    public fun aFreshFlickCanStartAfterPausing() {
        swipe(
            intArrayOf(30, 31, 32, 33, 34, 65, 96, 127, 158, 189),
            ParchmentCardSwipeDirection.RIGHT,
            elapsed = longArrayOf(8, 17, 25, 33, 42, 150, 158, 167, 175, 183),
        )
    }

    @Test
    public fun holdingAShortFlickBeforeLiftingDiscardsItsVelocity() {
        swipe(intArrayOf(30, 61, 92, 123, 154), null, hold = 300L)
    }

    private val outward = intArrayOf(30, 62, 99, 141, 184, 227, 270, 313, 356, 399, 442, 485, 518, 533, 536)

    @Test
    public fun aRealReverseFlickCanCancelAnOtherwiseLongEnoughSwipe() {
        swipe(outward + intArrayOf(530, 517, 497, 473), null)
    }

    @Test
    public fun aStrongReversalCanCommitInTheOppositeDirection() {
        swipe(
            outward + intArrayOf(513, 470, 408, 339, 269, 199),
            ParchmentCardSwipeDirection.LEFT,
        )
    }

    @Test
    public fun aSlowContinuousReversalCanStillCancelADismissal() {
        // Crossing the 21 px slop takes over 80 ms, but the finger never pauses.
        val forward = IntArray(15) { (it + 1) * 462 / 15 }
        val backward = IntArray(15) { 462 - 2 * (it + 1) }
        swipe(forward + backward, null)
    }

    private fun frames(
        count: Int,
        hz: Int,
    ): LongArray = LongArray(count) { (it + 1) * 1000L / hz }

    private fun swipe(
        offsets: IntArray,
        expected: ParchmentCardSwipeDirection?,
        hold: Long = 8L,
        vertical: IntArray = IntArray(offsets.size),
        elapsed: LongArray = frames(offsets.size, 120),
    ) {
        val state = ParchmentCardDeckState()
        val dismissed = mutableListOf<ParchmentCardSwipeDirection>()
        withComposeNativeHost(1080, 800, motionScaleFactor = 0f, content = {
            val config =
                object : ViewConfiguration by LocalViewConfiguration.current {
                    override val touchSlop: Float = 21f
                }
            CompositionLocalProvider(LocalViewConfiguration provides config) {
                LazyParchmentCardDeck(
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    onCardDismissed = { _, _, direction -> dismissed.add(direction) },
                ) {
                    items(4) { Box(Modifier.fillMaxSize()) }
                }
            }
        }) { host ->
            val down = SystemClock.uptimeMillis()

            fun send(
                action: Int,
                time: Long,
                x: Int,
                y: Int,
            ) {
                sendRobolectricMotion(host.view, down, down + time, action, Offset(100f + x, 500f + y))
            }
            send(MotionEvent.ACTION_DOWN, 0L, 0, 0)
            offsets.forEachIndexed { i, x -> send(MotionEvent.ACTION_MOVE, elapsed[i], x, vertical[i]) }
            assertTrue(state.isDragging)
            assertEquals(offsets.last() / 1080f, state.swipeProgressX, 0.0001f)
            send(MotionEvent.ACTION_UP, elapsed.last() + hold, offsets.last(), vertical.last())
            host.stepFrames(2)
            assertFalse(state.isDragging)
            assertEquals(listOfNotNull(expected), dismissed)
            assertEquals(dismissed.size, state.topIndex)
            assertEquals(dismissed.size, state.dismissedCount)
            assertEquals(0f, state.swipeProgressX, 0f)
            if (expected != null) {
                assertTrue(state.undo())
                assertEquals(0, state.topIndex)
                assertEquals(0, state.dismissedCount)
            }
        }
    }
}
