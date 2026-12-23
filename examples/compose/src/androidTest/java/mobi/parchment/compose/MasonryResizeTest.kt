// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class MasonryResizeTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun onePixelResizeReturnsToTheSameClippedPrintInCompose() = returnToPrint(compose = true)

    @Test
    fun onePixelResizeReturnsToTheSameClippedPrintInViews() = returnToPrint(compose = false)

    @Test
    fun composeKeepsTheClippedPrintThroughLaneChangesAndZeroSize() = crossLanes(compose = true)

    @Test
    fun viewsKeepTheClippedPrintThroughLaneChangesAndZeroSize() = crossLanes(compose = false)

    private fun returnToPrint(compose: Boolean) =
        runBlocking {
            val screen = screen()
            withContext(Dispatchers.Main) {
                val lane = (160 * screen.resources.displayMetrics.density).roundToInt()
                val wide = 2 * lane
                val narrow = wide - 1
                val grid = mountMasonry(screen, narrow, 3 * lane, LayoutDirection.Ltr, compose)
                grid.jump(32, -13)
                val start = grid.stop(32L, -13)
                assertEquals(32L, start.prints.keys.min())
                grid.resize(wide, 3 * lane)
                val middle = grid.stop(32L, -13)
                assertTrue(middle.prints.keys.min() < 32L)
                grid.resize(narrow, 3 * lane)
                assertEquals(start, grid.stop(32L, -13))
            }
        }

    private fun crossLanes(compose: Boolean) =
        runBlocking {
            val screen = screen()
            withContext(Dispatchers.Main) {
                val lane = (160 * screen.resources.displayMetrics.density).roundToInt()
                val widths = listOf(2 * lane - 1, 2 * lane, 2 * lane + 1, 3 * lane - 1, 3 * lane, 3 * lane + 1)
                val controls = widths.associateWith { screen.reference(it, lane) }
                val grid = mountMasonry(screen, widths.first(), 3 * lane, LayoutDirection.Ltr, compose)
                grid.jump(30, -lane)
                for (width in widths) grid.checkWidth(width, lane, controls.getValue(width))
                grid.resize(0, 0)
                assertEquals(0L, grid.offset)
                grid.host.layoutDirection = View.LAYOUT_DIRECTION_RTL
                grid.awaitLayout()
                assertEquals(View.LAYOUT_DIRECTION_RTL, grid.host.layoutDirection)
                for (width in widths.asReversed()) grid.checkWidth(width, lane, controls.getValue(width))
                grid.checkEnd(lane)
            }
        }

    private suspend fun screen(): ShelfConsumerActivity =
        suspendCoroutine { next ->
            activity.scenario.onActivity(next::resume)
        }

    private suspend fun ShelfConsumerActivity.reference(
        width: Int,
        lane: Int,
    ): Stop {
        val grid = mountMasonry(this, width, 3 * lane, LayoutDirection.Ltr, compose = false)
        assertEquals(width / lane, grid.prints().values.count { it.artwork.top == 0 })
        grid.jump(30, -lane)
        return grid.stop(30L, -lane)
    }

    private suspend fun MasonrySession.checkWidth(
        width: Int,
        lane: Int,
        expected: Stop,
    ) {
        resize(width, 3 * lane)
        assertEquals("Width $width, direction ${host.layoutDirection}", expected, stop(30L, -lane))
    }

    private fun MasonrySession.stop(
        id: Long,
        edge: Int,
    ): Stop {
        val visible = prints()
        val bounds = visible[id]?.artwork
        assertEquals("Print ID $id at width ${host.width}", edge, bounds?.top)
        return Stop(offset, visible)
    }

    private suspend fun MasonrySession.checkEnd(lane: Int) {
        jump(45, -13)
        stop(45L, -13)
        resize(2 * lane, 3 * lane)
        val end = Stop(offset, prints())
        val anchor = end.prints.getValue(45L)
        assertTrue(anchor.artwork.top > -13)
        assertEquals(host.height, end.prints.values.maxOf { it.artwork.bottom })
        jump(47, 0)
        assertEquals(end, Stop(offset, prints()))
    }

    private data class Stop(
        val offset: Long,
        val prints: Map<Long, MasonryPrint>,
    )
}
