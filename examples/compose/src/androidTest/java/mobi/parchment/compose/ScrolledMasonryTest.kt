// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Color
import android.view.View
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.get
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class ScrolledMasonryTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private lateinit var screen: ShelfConsumerActivity

    @Test
    fun matchingPrintsMoveReverseAndJumpAcrossTheSecondLaneThreshold() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            val minimum = (160 * screen.resources.displayMetrics.density).roundToInt()
            for (difference in -1..1) {
                val width = 2 * minimum + difference
                val ltr = compareLanes(width, minimum, LayoutDirection.Ltr)
                val rtl = compareLanes(width, minimum, LayoutDirection.Rtl)
                assertEquals("Physical lanes at width $width", ltr, rtl)
            }
        }
    }

    private suspend fun compareLanes(
        width: Int,
        minimum: Int,
        direction: LayoutDirection,
    ): List<Stop> {
        val views = replay(mountMasonry(screen, width, 3 * minimum, direction, compose = false))
        val native = replay(mountMasonry(screen, width, 3 * minimum, direction, compose = true))
        checkColumns(views.first(), width, minimum)
        checkColumns(native.first(), width, minimum)
        for (index in views.indices) {
            assertEquals("Width $width, $direction at stop $index", views[index], native[index])
        }
        return views
    }

    @Test
    fun changingDirectionPreservesTheClippedPrintAndItsLane() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            val minimum = (160 * screen.resources.displayMetrics.density).roundToInt()
            for (compose in listOf(false, true)) {
                val grid = mountMasonry(screen, 2 * minimum + 1, 3 * minimum, LayoutDirection.Ltr, compose)
                grid.jump(32, -13)
                val initial = grid.stop(32L, -13)
                for (direction in listOf(View.LAYOUT_DIRECTION_RTL, View.LAYOUT_DIRECTION_LTR)) {
                    grid.host.layoutDirection = direction
                    grid.awaitLayout()
                    assertEquals(direction, grid.host.layoutDirection)
                    assertEquals("Compose $compose, direction $direction", initial, grid.stop(32L, -13))
                }
            }
        }
    }

    private fun checkColumns(
        first: Stop,
        width: Int,
        minimum: Int,
    ) {
        val left = first.prints.getValue(0L).artwork
        assertEquals("Print 01 at width $width", 0, left.left)
        if (width < 2 * minimum) {
            assertEquals(width, left.width)
        } else {
            val right = first.prints.getValue(1L).artwork
            assertEquals(width - minimum, left.width)
            assertEquals(left.right, right.left)
            assertEquals(width, right.right)
        }
    }

    @Test
    fun fourthPrintEntersAtTheBottomAndLeavesOnReversal() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            val minimum = (160 * screen.resources.displayMetrics.density).roundToInt()
            val height = (minimum / 0.8f.toDouble()).roundToInt()
            for (direction in LayoutDirection.entries) {
                val views = crossBottom(mountMasonry(screen, 2 * minimum, height, direction, compose = false))
                val native = crossBottom(mountMasonry(screen, 2 * minimum, height, direction, compose = true))
                assertEquals(direction.name, views, native)
            }
        }
    }

    private suspend fun crossBottom(grid: MasonrySession): Map<Long, GalleryPrint> {
        val initial = grid.prints()
        assertEquals(setOf(0L, 1L, 2L), initial.keys)
        grid.move(17)
        val moved = grid.prints()
        assertEquals(setOf(0L, 1L, 2L, 3L), moved.keys)
        val fourth = moved.getValue(3L)
        assertEquals(grid.host.height - 17, fourth.artwork.top)
        assertEquals(17, fourth.clip.height)
        grid.move(-17)
        assertEquals(initial, grid.prints())
        return moved
    }

    private fun capture(activity: ShelfConsumerActivity) {
        screen = activity
    }

    private suspend fun replay(grid: MasonrySession): List<Stop> {
        val first = grid.stop(0L, 0)
        assertEquals(0L, first.offset)
        grid.move(17)
        val scrolled = grid.stop(0L, -17)
        assertEquals(17L, scrolled.offset)
        grid.move(-17)
        assertEquals(first, grid.stop(0L, 0))
        grid.jump(32, -13)
        val destination = grid.stop(32L, -13)
        assertFalse(0L in destination.prints)
        grid.move(17)
        val further = grid.stop(32L, -30)
        assertEquals(destination.offset + 17, further.offset)
        grid.move(-17)
        assertEquals(destination, grid.stop(32L, -13))
        grid.jump(0, 0)
        assertEquals(first, grid.stop(0L, 0))
        return listOf(first, scrolled, destination, further)
    }

    private fun MasonrySession.stop(
        id: Long,
        top: Int,
    ): Stop {
        val prints = prints()
        val target = checkNotNull(prints[id]) { "Missing print $id at $offset px, visible IDs ${prints.keys}" }
        val bounds = target.artwork
        assertEquals(target.label, top, bounds.top)
        assertEquals(target.label, 0, target.clip.top)
        val image = host.drawToBitmap()
        val density = host.resources.displayMetrics.density
        val inset = (4 * density).roundToInt()
        val x = bounds.left + bounds.width / 4
        val y = bounds.bottom - inset
        val fill = Color.BLACK or if (id == 0L) 0x235D62 else 0x345687
        assertEquals(target.label, fill, image[x, y - 1])
        assertNotEquals(target.label, fill, image[x, y])
        assertEquals(target.label, top < 0, image[x, inset - 1] == fill)
        val left = bounds.left + inset
        val row = (24 * density).roundToInt()
        assertNotEquals(target.label, fill, image[left - 1, row])
        assertEquals(target.label, fill, image[left, row])
        return Stop(offset, prints)
    }

    private data class Stop(
        val offset: Long,
        val prints: Map<Long, GalleryPrint>,
    )
}
