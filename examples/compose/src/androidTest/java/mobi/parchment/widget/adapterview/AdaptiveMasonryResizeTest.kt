// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val ONE_LANE_WIDTH = TWO_LANE_WIDTH - 1

@RunWith(AndroidJUnit4::class)
class AdaptiveMasonryResizeTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun earlierLaneAndCollapsedWindowDoNotReplaceTheClippedPhoto() {
        activity.scenario.onActivity { screen ->
            val frames = screen.squares()
            frames.grid.jump(1, -13)
            val original = frames.bounds
            assertEquals(-13, original.getValue(frames.photos.idAt(1)).top)
            frames.resize(TWO_LANE_WIDTH)
            frames.checkFirst(0, -13)
            frames.resize(0)
            assertEquals(0L, frames.grid.scroll.offset)
            frames.resize(ONE_LANE_WIDTH)
            assertEquals(original, frames.bounds)
        }
    }

    @Test
    fun scrollAndLaneChangeInOneMeasureUseTheMovedPhoto() {
        narrowDuringMovement { frames ->
            val scroll = frames.grid.scroll.state
            assertEquals(1f, runBlocking { scroll.scrollBy(1f) }, 0f)
            frames.checkFirst(0, -14)
        }
    }

    @Test
    fun jumpAndLaneChangeInOneMeasureUseTheNewRow() {
        narrowDuringMovement { frames ->
            frames.grid.jump(2, -9)
            frames.checkFirst(2, -9)
        }
    }

    private fun narrowDuringMovement(move: (MasonryFrames) -> Unit) {
        activity.scenario.onActivity { screen ->
            var narrow = false
            val modifier =
                Modifier.layout { measurable, constraints ->
                    val width = if (narrow) ONE_LANE_WIDTH else constraints.maxWidth
                    val grid = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
                    layout(constraints.maxWidth, constraints.maxHeight) { grid.place(0, 0) }
                }
            val frames = MasonryFrames(screen, ONE_LANE_WIDTH, LayoutDirection.Ltr, fixedRatio = 1f)
            frames.attach(standard = false, modifier = modifier)
            frames.grid.jump(1, -13)
            frames.resize(TWO_LANE_WIDTH)
            frames.checkFirst(0, -13)
            narrow = true
            move(frames)
            val first = frames.bounds.values.first()
            assertEquals(ONE_LANE_WIDTH, first.width())
        }
    }

    @Test
    fun scrollingBackToTheSameOffsetKeepsTheNewLeadingPhoto() {
        activity.scenario.onActivity { screen ->
            val frames = screen.squares()
            frames.grid.jump(1, -13)
            frames.resize(TWO_LANE_WIDTH)
            val scroll = frames.grid.scroll.state
            assertEquals(1f, runBlocking { scroll.scrollBy(1f) }, 0f)
            frames.checkFirst(0, -14)
            assertEquals(-1f, runBlocking { scroll.scrollBy(-1f) }, 0f)
            frames.checkFirst(0, -13)
            frames.resize(ONE_LANE_WIDTH)
            frames.checkFirst(0, -13)
        }
    }

    @Test
    fun aPixelScrolledInsideAGapReplacesTheResizeAnchor() {
        activity.scenario.onActivity { screen ->
            val frames = screen.squares()
            frames.resize(TWO_LANE_WIDTH)
            val lane = frames.bounds.getValue(frames.photos.idAt(0)).height()
            frames.resize(ONE_LANE_WIDTH)
            frames.grid.jump(1, -lane)
            frames.resize(TWO_LANE_WIDTH, 1)
            assertTrue(frames.bounds.isEmpty())
            val scroll = frames.grid.scroll.state
            assertEquals(1f, runBlocking { scroll.scrollBy(1f) }, 0f)
            assertTrue(frames.bounds.isEmpty())
            frames.resize(0)
            assertEquals(0L, frames.grid.scroll.offset)
            frames.resize(ONE_LANE_WIDTH)
            frames.checkFirst(0, -lane - 1)
        }
    }

    @Test
    fun aJumpToAnotherRowReplacesTheResizeAnchor() {
        activity.scenario.onActivity { screen ->
            val frames = screen.squares()
            frames.grid.jump(1, -13)
            frames.resize(TWO_LANE_WIDTH)
            frames.grid.jump(2, -9)
            frames.checkFirst(2, -9)
            frames.resize(ONE_LANE_WIDTH)
            frames.checkFirst(2, -9)
        }
    }

    @Test
    fun aTallerWindowClampsTemporarilyAtTheLastRow() {
        activity.scenario.onActivity { screen ->
            val frames = screen.squares()
            val last = frames.photos.itemCount - 1
            frames.grid.jump(last - 1, -13)
            val original = frames.bounds
            val height = original.getValue(frames.photos.idAt(last)).bottom + 1
            val offset = frames.grid.scroll.offset
            frames.resize(ONE_LANE_WIDTH, height)
            assertEquals(offset - 1, frames.grid.scroll.offset)
            assertFalse(frames.grid.scroll.state.canScrollForward)
            val scroll = frames.grid.scroll.state
            assertEquals(0f, runBlocking { scroll.scrollBy(1f) }, 0f)
            frames.resize(ONE_LANE_WIDTH)
            assertEquals(original, frames.bounds)
        }
    }

    @Test
    fun aJumpAtTheClampedEndCancelsThePreviousPhotoEvenWithoutMovement() {
        activity.scenario.onActivity { screen ->
            val frames = screen.squares()
            val last = frames.photos.itemCount - 1
            frames.grid.jump(last - 1, -13)
            frames.checkFirst(last - 1, -13)
            frames.resize(TWO_LANE_WIDTH)
            assertFalse(frames.grid.scroll.state.canScrollForward)
            val end = frames.grid.scroll.offset
            val clamped = frames.bounds
            frames.grid.jump(last, 0)
            assertEquals(end, frames.grid.scroll.offset)
            assertEquals(clamped, frames.bounds)
            val first = clamped.keys.min()
            frames.resize(ONE_LANE_WIDTH)
            assertEquals(clamped.getValue(first).top, frames.bounds.getValue(first).top)
        }
    }

    @Test
    fun insertingWhileCollapsedKeepsTheLastVisiblePhoto() {
        activity.scenario.onActivity { screen ->
            val frames = screen.squares()
            frames.grid.jump(1, -13)
            frames.resize(TWO_LANE_WIDTH)
            frames.checkFirst(0, -13)
            frames.resize(TWO_LANE_WIDTH, 0)
            val keys = List(frames.photos.itemCount, frames.photos::idAt)
            val next = listOf(keys.first() - 1) + keys
            frames.grid.submit(MasonryAlbum(next, frames.start, 1f), 0)
            frames.resize(ONE_LANE_WIDTH)
            frames.checkFirst(0, -13)
        }
    }

    @Test
    fun aRemovedLeadingPhotoFallsBackToItsCurrentPosition() {
        activity.scenario.onActivity { screen ->
            val frames = screen.squares()
            frames.grid.jump(1, -13)
            frames.resize(TWO_LANE_WIDTH)
            frames.checkFirst(0, -13)
            val last = frames.photos.itemCount - 1
            val remaining = (last downTo 1).map(frames.photos::idAt)
            frames.grid.submit(MasonryAlbum(remaining, frames.start, 1f), 0)
            frames.resize(ONE_LANE_WIDTH)
            assertEquals(-13, frames.bounds.getValue(remaining.first()).top)
        }
    }

    private fun ShelfConsumerActivity.squares(): MasonryFrames {
        val frames = MasonryFrames(this, ONE_LANE_WIDTH, LayoutDirection.Ltr, fixedRatio = 1f)
        frames.attach(standard = false)
        return frames
    }

    private fun MasonryFrames.checkFirst(
        originalPosition: Int,
        edge: Int,
    ) {
        val visible = bounds
        val key = photos.idAt(originalPosition)
        assertEquals(key, visible.keys.min())
        assertEquals(edge, visible.getValue(key).top)
    }
}
