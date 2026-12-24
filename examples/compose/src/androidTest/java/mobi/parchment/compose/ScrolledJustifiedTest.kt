// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.get
import androidx.core.view.allViews
import androidx.core.view.drawToBitmap
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.LazyJustifiedGrid
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class ScrolledJustifiedTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private lateinit var screen: ShelfConsumerActivity

    @Test
    fun matchingRowsReverseJumpAndAlignTheLastPrintToTheReadingEdge() {
        activity.scenario.onActivity(::capture)
        runBlocking(Dispatchers.Main) {
            for (direction in LayoutDirection.entries) {
                val views = JustifiedReplay(screen, compose = false).play(direction)
                val native = JustifiedReplay(screen, compose = true).play(direction)
                for (index in views.indices) {
                    assertEquals("$direction at stop $index", views[index], native[index])
                }
            }
        }
    }

    private fun capture(activity: ShelfConsumerActivity) {
        screen = activity
    }
}

private class JustifiedReplay(
    private val screen: ShelfConsumerActivity,
    private val compose: Boolean,
) {
    private val host = ComposeView(screen)
    private val views get() = host.allViews.filterIsInstance<JustifiedGridView<*>>()
    private lateinit var native: LazyJustifiedGrid

    suspend fun play(direction: LayoutDirection): List<Map<Long, GalleryPrint>> {
        mount(direction)
        val first = stop(0L, 0, 0x235D62)
        assertEquals((0L..5L).toSet(), first.keys)
        val cover = first.getValue(0L).artwork
        if (direction == LayoutDirection.Ltr) assertEquals(0, cover.left) else assertEquals(host.width, cover.right)
        val entering = first.getValue(3L)
        assertTrue(entering.clip.height < entering.artwork.height)
        move(17)
        val scrolled = stop(0L, -17, 0x235D62)
        assertEquals(first.keys, scrolled.keys)
        assertEquals(entering.clip.height + 17, scrolled.getValue(3L).clip.height)
        move(-17)
        assertEquals(first, stop(0L, 0, 0x235D62))
        jump(32, -13)
        val destination = stop(32L, -13, 0x345687)
        assertEquals((31L..35L).toSet(), destination.keys)
        move(-13)
        val aligned = stop(32L, 0, 0x345687)
        assertEquals(setOf(31L, 32L), aligned.keys)
        move(-1)
        val previous = stop(32L, 1, 0x345687)
        assertEquals((28L..32L).toSet(), previous.keys)
        for (id in 28L..30L) assertEquals("Print ID $id", 1, previous.getValue(id).clip.height)
        move(1)
        assertEquals(aligned, stop(32L, 0, 0x345687))
        move(1)
        val crossing = stop(32L, -1, 0x345687)
        assertEquals(destination.keys, crossing.keys)
        for (id in 33L..35L) assertEquals("Print ID $id", 1, crossing.getValue(id).clip.height)
        move(12)
        assertEquals(destination, stop(32L, -13, 0x345687))
        jump(47, -13)
        val last = stop(47L, 0, 0x854563)
        assertEquals(setOf(47L), last.keys)
        val width = (1.1f.toDouble() * host.height).roundToInt()
        val left = if (direction == LayoutDirection.Ltr) 0 else host.width - width
        val expected = IntRect(left, 0, left + width, host.height)
        assertEquals(expected, last.getValue(47L).artwork)
        move(17, consumed = 0)
        assertEquals(last, stop(47L, 0, 0x854563))
        jump(0, 0)
        assertEquals(first, stop(0L, 0, 0x235D62))
        return listOf(first, scrolled, destination, aligned, previous, crossing, last)
    }

    private suspend fun mount(direction: LayoutDirection) {
        val resolved = if (direction == LayoutDirection.Rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        host.layoutDirection = resolved
        val cards = GalleryCards(GalleryLayout.JUSTIFIED)
        host.setContent { JustifiedPrints(cards, compose, ::onReady) }
        val height = (128 * screen.resources.displayMetrics.density).roundToInt()
        val width = 5 * height / 2
        screen.setContentView(host, ViewGroup.LayoutParams(width, height))
        host.awaitPhotoLayout(compose, ::ready)
        assertEquals(resolved, host.layoutDirection)
        assertEquals(width, host.width)
        assertEquals(height, host.height)
    }

    private fun onReady(grid: LazyJustifiedGrid) {
        native = grid
    }

    private fun ready(): Boolean =
        if (compose) {
            ::native.isInitialized
        } else {
            val grid = views.singleOrNull()
            grid != null && grid.isNotEmpty() && !grid.isLayoutRequested
        }

    private suspend fun move(
        delta: Int,
        consumed: Int = delta,
    ) {
        if (compose) {
            assertEquals(consumed.toFloat(), native.scroll.scrollBy(delta.toFloat()), 0f)
        } else {
            assertEquals(consumed, views.single().scrollByPixels(delta))
        }
        host.awaitPhotoLayout(compose, ::ready)
    }

    private suspend fun jump(
        index: Int,
        edge: Int,
    ) {
        if (compose) native.jump(index, edge) else views.single().scrollToPositionWithOffset(index, edge)
        host.awaitPhotoLayout(compose, ::ready)
    }

    private fun stop(
        id: Long,
        top: Int,
        rgb: Int,
    ): Map<Long, GalleryPrint> {
        val image = host.drawToBitmap()
        val prints = if (compose) galleryCompose(host) else galleryViews(host, views.single())
        val print = prints.getValue(id)
        val bounds = print.artwork
        assertEquals(print.label, top, bounds.top)
        assertEquals(print.label, top.coerceAtLeast(0), print.clip.top)
        val inset = (4 * host.resources.displayMetrics.density).roundToInt()
        val x = bounds.left + host.height / 6
        val bottom = bounds.bottom - inset
        val fill = Color.BLACK or rgb
        assertEquals(print.label, fill, image[x, bottom - 1])
        assertNotEquals(print.label, fill, image[x, bottom])
        val left = bounds.left + inset
        val y = host.height / 6
        assertNotEquals(print.label, fill, image[left - 1, y])
        assertEquals(print.label, fill, image[left, y])
        return prints
    }
}
