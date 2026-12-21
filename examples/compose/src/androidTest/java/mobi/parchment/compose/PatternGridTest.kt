// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PatternGridTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val rows = CollectionRows(4_294_967_300L)
    private val tiles =
        listOf(
            GridPatternItemDefinition(0, 0, 2, 2),
            GridPatternItemDefinition(0, 2, 1, 1),
            GridPatternItemDefinition(1, 2, 1, 1),
        )
    private val mosaic = SectionLayout.mosaic(GridPatternGroupDefinition(true, tiles))
    private val page = mutableStateOf(Frame(rows, mosaic))

    @Test
    fun replacingThePolicyReflowsTheSameViewAndRestartsThePatternBelowAHeading() {
        activity.scenario.onActivity(::install)
        val first = draw(page.value)
        assertEquals(Rect(0, 0, 160, 160), first.bounds[0])
        assertEquals(Rect(160, 0, 240, 80), first.bounds[1])
        assertEquals(Rect(160, 80, 240, 160), first.bounds[2])
        assertEquals(Rect(0, 160, 160, 320), first.bounds[3])

        val same = draw(Frame(rows, mosaic, "second"))
        assertSame(first.grid, same.grid)
        assertEquals(first.binds, same.binds)
        assertEquals(0, first.reflows)

        val header = draw(Frame(rows, mosaic.withPinnedHeader(36)))
        assertSame(first.grid, header.grid)
        assertEquals(Rect(0, 0, 240, 36), header.bounds[0])
        assertEquals(Rect(0, 36, 160, 196), header.bounds[1])
        assertEquals(Rect(160, 116, 240, 196), header.bounds[3])
        assertEquals(first.bounds, draw(Frame(rows, mosaic)).bounds)
    }

    @Test
    fun keepingThePatternWhileReplacingTheAdapterTransfersOwnership() {
        activity.scenario.onActivity(::install)
        val first = draw(page.value)
        val next = CollectionRows(1000L)
        val rebound = draw(Frame(next, mosaic))
        assertSame(first.grid, rebound.grid)
        assertEquals(first.bounds, rebound.bounds)
        assertEquals(0, rows.observers)
        assertTrue(next.observers > 0)
        activity.scenario.onActivity(rebound::remove)
    }

    private fun install(screen: ShelfConsumerActivity) {
        val host = ComposeView(screen)
        host.setContent {
            val state = rememberShelfStateStore()
            val frame = page.value
            ParchmentPatternGrid(7L, frame.rows, frame.layout, state, Modifier.testTag(frame.tag))
            SideEffect(frame.committed::countDown)
        }
        screen.setContentView(host, ViewGroup.LayoutParams(240, 320))
    }

    private fun draw(frame: Frame): Frame {
        page.value = frame
        assertTrue("Pattern committed", frame.committed.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(frame::observe)
        assertTrue("Pattern drew", frame.drawn.await(8, TimeUnit.SECONDS))
        activity.scenario.onActivity(frame::capture)
        return frame
    }

    private class Frame(
        val rows: CollectionRows,
        val layout: SectionLayout,
        val tag: String = "first",
    ) : ViewTreeObserver.OnPreDrawListener,
        View.OnLayoutChangeListener {
        val committed = CountDownLatch(1)
        val drawn = CountDownLatch(1)
        lateinit var grid: GridPatternView<*>
        val bounds = mutableMapOf<Int, Rect>()
        var binds = 0
        var reflows = 0

        fun observe(screen: ShelfConsumerActivity) {
            grid = screen.findViewById(R.id.parchment_compose_pattern_grid)
            grid.viewTreeObserver.addOnPreDrawListener(this)
            grid.invalidate()
        }

        override fun onPreDraw(): Boolean {
            if (grid.isLayoutRequested || grid.childCount < 4) return true
            grid.viewTreeObserver.removeOnPreDrawListener(this)
            drawn.countDown()
            return true
        }

        fun capture(screen: ShelfConsumerActivity) {
            assertSame(grid, screen.findViewById<View>(R.id.parchment_compose_pattern_grid))
            assertSame(rows, grid.adapter)
            binds = rows.binds
            grid.addOnLayoutChangeListener(this)
            for (index in 0 until grid.childCount) {
                val child = grid.getChildAt(index)
                val position = grid.getPositionForView(child)
                val box = Rect(child.left, child.top, child.right, child.bottom)
                assertNull(bounds.put(position, box))
            }
        }

        override fun onLayoutChange(
            view: View,
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            oldLeft: Int,
            oldTop: Int,
            oldRight: Int,
            oldBottom: Int,
        ) {
            reflows++
        }

        fun remove(screen: ShelfConsumerActivity) {
            screen.setContentView(View(screen))
            assertNull(grid.adapter)
            assertEquals(0, rows.observers)
        }
    }
}
