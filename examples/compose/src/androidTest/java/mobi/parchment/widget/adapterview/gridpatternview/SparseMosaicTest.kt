// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.MosaicAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val SIZE = 96
private const val HEIGHT = 48
private const val BASE = 4_294_967_296L
private val first = MosaicAnchor(BASE, 0, 0)
private val distant = MosaicAnchor(BASE + 64_037, 64_037, -13)

@RunWith(AndroidJUnit4::class)
class SparseMosaicTest {
    @get:Rule
    val activity = ActivityScenarioRule(ComponentActivity::class.java)

    @Test
    fun sparseJumpRestoresTheClippedTileWithBoundedWork() {
        val renderers = SparseRenderer.entries
        assertEquals(listOf("View", "AndroidView", "groups", "items"), renderers.map { it.label })
        activity.scenario.onActivity { screen ->
            for (renderer in renderers) compare(screen, renderer)
        }
    }

    @Test
    fun restoreUsesBothTilesAndSignedEdgesReturnedByTheObserver() {
        activity.scenario.onActivity { screen ->
            val trial = screen.showSparseMosaic(SparseRenderer.ITEMS)
            val home = MosaicAnchor(BASE + 8, 8, -4)
            val selected = MosaicAnchor(BASE + 91, 91, -7)
            var returned = emptyMap<Long, Rect>()
            var restored = emptyMap<Long, Rect>()
            trial.host.place()
            runBlocking {
                trial.run { stop ->
                    if (stop == "return") returned = trial.visible()
                    if (stop == "restore") restored = trial.visible()
                    if (stop == "jump") selected else home
                }
            }
            assertEquals(mapOf(home.itemId to Rect(0, -4, 96, 92)), returned)
            assertEquals(mapOf(selected.itemId to Rect(0, -7, 96, 89)), restored)
            screen.setContentView(View(screen))
            assertEquals(0, trial.trace.active)
        }
    }

    @Test
    fun cancellingTheObserverEndsTheSequenceBeforeTheReturnJump() {
        activity.scenario.onActivity { screen ->
            val trial = screen.showSparseMosaic(SparseRenderer.ITEMS)
            val visited = mutableListOf<String>()
            trial.host.place()
            assertThrows(CancellationException::class.java) {
                runBlocking {
                    trial.run { stop ->
                        visited += stop
                        if (stop == "jump") throw CancellationException("stop observing")
                        first
                    }
                }
            }
            assertEquals(listOf("start", "jump"), visited)
            assertEquals(mapOf(distant.itemId to Rect(0, -13, SIZE, SIZE - 13)), trial.visible())
            screen.setContentView(View(screen))
            assertEquals(0, trial.trace.active)
        }
    }

    @Test
    fun itemWindowUsesTheNewBreadthAndIncludesThePartlyVisibleNextTile() {
        activity.scenario.onActivity { screen ->
            val trace = SparseTrace()
            val items = VerticalMosaic(sparseLayout(), SparseItems(trace))
            val host = ComposeView(screen)
            assertThrows(IllegalStateException::class.java) { items.jump(1, 0) }
            assertThrows(IllegalArgumentException::class.java) { items.submit(null) }
            host.setContent { items.Content() }
            screen.setContentView(host, ViewGroup.LayoutParams(SIZE, HEIGHT))
            host.place()
            trace.bounds.clear()
            host.place(120, 260)
            val expected = mapOf(BASE to Rect(0, 0, 120, 120), BASE + 1 to Rect(0, 240, 120, 360))
            assertEquals(expected, trace.bounds)
            screen.setContentView(View(screen))
            assertThrows(IllegalStateException::class.java) { items.jump(1, 0) }
        }
    }

    @Test
    fun unboundedDimensionsAndChangedItemCountsRejectMeasurement() {
        activity.scenario.onActivity { screen ->
            // Install the Activity's view tree owners before composing detached hosts.
            screen.setContentView(View(screen))
            val bounded = MeasureSpec.makeMeasureSpec(SIZE, MeasureSpec.EXACTLY)
            val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            val trace = SparseTrace()
            screen.reject(VerticalMosaic(sparseLayout(), SparseItems(trace)), unbounded, bounded)
            screen.reject(VerticalMosaic(sparseLayout(), SparseItems(trace)), bounded, unbounded)
            val source = SparseItems(trace)
            val provider =
                object : LazyLayoutItemProvider by source {
                    override var itemCount = source.itemCount
                }
            val stale = VerticalMosaic(sparseLayout(), provider)
            provider.itemCount--
            screen.reject(stale, bounded, bounded)
        }
    }

    private fun ComponentActivity.reject(
        items: VerticalMosaic,
        widthSpec: Int,
        heightSpec: Int,
    ) {
        val host = ComposeView(this)
        host.setContent { items.Content() }
        host.createComposition(ComposeViewContext(findViewById(android.R.id.content)))
        try {
            assertThrows(IllegalArgumentException::class.java) { host.measure(widthSpec, heightSpec) }
        } finally {
            host.disposeComposition()
        }
    }

    private fun compare(
        screen: ComponentActivity,
        renderer: SparseRenderer,
    ) {
        val trial = screen.showSparseMosaic(renderer)
        val bitmap = createBitmap(SIZE, HEIGHT)
        val pixels = IntArray(SIZE * HEIGHT)
        val canvas = Canvas(bitmap)
        val visited = mutableListOf<String>()
        trial.host.place()
        runBlocking {
            withTimeout(2_000) {
                trial.run { stop ->
                    visited += stop
                    if (stop != "start") trial.grid?.place()
                    val start = stop == "start" || stop == "return"
                    val expected = if (start) first else distant
                    val color = if (start) 0xff326ab5.toInt() else 0xff329090.toInt()
                    bitmap.eraseColor(0)
                    trial.host.draw(canvas)
                    bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, HEIGHT)
                    assertTrue("$renderer did not draw $expected", pixels.all { it == color })
                    capture(trial, stop, expected)
                }
            }
        }
        assertEquals(listOf("start", "jump", "return", "restore"), visited)
        screen.setContentView(View(screen))
        assertEquals(0, trial.trace.active)
    }

    private fun capture(
        trial: SparseWorkload,
        stop: String,
        anchor: MosaicAnchor,
    ): MosaicAnchor {
        val visible = trial.visible()
        val renderer = trial.renderer
        val budget =
            when (renderer) {
                SparseRenderer.VIEW, SparseRenderer.WRAPPED -> 2
                SparseRenderer.GROUPS -> 64
                SparseRenderer.ITEMS -> 1
            }
        val work = trial.trace.work
        val active = trial.trace.active
        val edge = anchor.edgeFromPadding
        val expected = mapOf(anchor.itemId to Rect(0, edge, SIZE, edge + SIZE))
        assertEquals("$renderer $stop", expected, visible)
        val (id, rect) = visible.entries.single()
        val detail = work.report(renderer.label, stop, id, rect, active)
        assertTrue(detail, work.measures <= budget && work.binds <= budget)
        assertTrue(detail, work.reads in 1..maxOf(8, budget))
        assertTrue(detail, work.placements > 0 && work.draws > 0)
        assertTrue(detail, work.binds > 0 || active > 0)
        if (stop == "start") assertTrue(detail, work.creates > 0 || work.applies > 0)
        println(detail)
        return MosaicAnchor(id, (id - BASE).toInt(), rect.top)
    }
}

private fun View.place(
    width: Int = SIZE,
    height: Int = HEIGHT,
) {
    val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
    measure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    layout(0, 0, width, height)
}
