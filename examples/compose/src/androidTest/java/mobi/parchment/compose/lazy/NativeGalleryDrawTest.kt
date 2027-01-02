// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeGalleryDrawTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = ParchmentState()
    private val draws = mutableListOf<Draw>()
    private val edges = GalleryEdges()
    private lateinit var panel: LayoutCoordinates
    private lateinit var gallery: LayoutCoordinates
    private lateinit var scope: CoroutineScope
    private lateinit var host: View
    private var width by mutableIntStateOf(1080)
    private var count by mutableIntStateOf(10_000)
    private var redraw by mutableIntStateOf(0)

    @Test
    fun masonryPaintsBothEdgesThroughTheDragResizeAndAppend() = exercise(masonry = true)

    @Test
    fun justifiedPaintsBothEdgesThroughTheDragResizeAndAppend() = exercise(masonry = false)

    private fun exercise(masonry: Boolean) {
        mount(masonry)
        val before = drag()
        assertEquals(if (masonry) 25 else 7, before.size)
        val anchor = compose.runOnIdle { state.firstVisibleItemIndex.toLong() }
        val narrow = nextDraw { width = 840 }
        assertEquals(if (masonry) 31 else 9, narrow.size)
        assertEquals(before.getValue(anchor).top, narrow.getValue(anchor).top)
        assertEquals(narrow, nextDraw { redraw++ })
        assertEquals(before, nextDraw { width = 1080 })
        assertEquals(before, nextDraw { redraw++ })
        assertEquals(before, nextDraw { count += 1_000 })
        assertEquals(before, nextDraw { redraw++ })
    }

    private fun drag(): Map<Long, IntRect> {
        var previous = nextDraw { redraw++ }
        val job =
            compose.runOnIdle {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    state.scroll {
                        repeat(180) {
                            withFrameNanos {}
                            assertEquals(47f, scrollBy(47f), 0f)
                        }
                        withFrameNanos {}
                    }
                }
            }
        repeat(180) { step ->
            val current = nextDraw {}
            assertTrue(state.isScrollInProgress)
            assertEquals("step ${step + 1}", (step + 1) * 47L, state.scrollOffsetPixels)
            val retained = previous.filterValues { it.bottom > 47 }.mapValues { it.value.translate(IntOffset(0, -47)) }
            assertEquals("step ${step + 1}", retained, current.filterValues { it.top < 2400 - 47 })
            previous = current
        }
        assertEquals(previous, nextDraw { redraw++ })
        assertFalse(state.isScrollInProgress)
        assertTrue(job.isCompleted && !job.isCancelled)
        return previous
    }

    private fun nextDraw(change: () -> Unit): Map<Long, IntRect> {
        compose.runOnIdle {
            if (draws.isNotEmpty()) verifyDraws()
            change()
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        return compose.runOnIdle {
            // Retained display lists can skip content drawing on a stationary frame.
            // Force one replay and check every draw recorded since the previous sample.
            host.draw(android.graphics.Canvas())
            verifyDraws()
        }
    }

    private fun verifyDraws(): Map<Long, IntRect> {
        val info = state.layoutInfo
        val origin = IntOffset((1080 - width) / 2, 0)
        val visible = info.visibleItemsInfo.associate { it.key to IntRect(origin + it.offset, it.size) }
        val message = "offset ${state.scrollOffsetPixels}, width $width, count $count"
        assertEquals(message, IntSize(1080, 2400), panel.size)
        assertEquals(message, info.viewportSize, gallery.size)
        assertEquals(message, count, info.totalItemsCount)
        assertEquals(message, info.visibleItemsInfo.size, visible.size)
        assertEquals(message, IntSize(width, 2400), info.viewportSize)
        assertTrue("No draw at $message", draws.isNotEmpty())
        for (frame in draws) {
            assertEquals(message, origin, frame.origin)
            assertEquals(message, info, frame.info)
            assertEquals(message, redraw, frame.redraw)
            assertEquals(message, null, frame.error)
        }
        draws.clear()
        return visible
    }

    private fun mount(masonry: Boolean) {
        val ratios = ItemAspectRatios { (60 + (it * 37) % 121) / 100f }
        val content: ParchmentPatternScope.() -> Unit = {
            items(count, key = { it.toLong() }) { index ->
                Box(Modifier.fillMaxSize().background(Color(edges.color(index))))
            }
        }
        val density = Density(420f / 160f)
        val size = with(density) { Modifier.requiredSize(1080.toDp(), 2400.toDp()) }
        val frame = size.onPlaced { panel = it }.drawWithContent { record() }
        compose.setContent {
            host = LocalView.current
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(frame, contentAlignment = Alignment.Center) {
                    val bounds = with(density) { Modifier.requiredWidth(width.toDp()).fillMaxSize() }
                    val surface = bounds.onPlaced { gallery = it }
                    if (masonry) {
                        LazyParchmentMasonryGrid(
                            ParchmentGridCells.Fixed(3),
                            ratios,
                            surface,
                            state,
                            horizontalSpacing = 8.dp,
                            verticalSpacing = 8.dp,
                            content = content,
                        )
                    } else {
                        LazyParchmentJustifiedGrid(220.dp, ratios, surface, state, spacing = 8.dp, content = content)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun ContentDrawScope.record() {
        drawContent()
        val info = state.layoutInfo
        val origin = panel.localPositionOf(gallery, Offset.Zero).round()
        // Replay the same content into an app-only bitmap, including any part beyond a small test window.
        draw(this, layoutDirection, edges.clear(), size) { this@record.drawContent() }
        draws.add(Draw(info, origin, redraw, edges.check(info)))
    }

    private data class Draw(
        val info: ParchmentLayoutInfo,
        val origin: IntOffset,
        val redraw: Int,
        val error: String?,
    )
}

private class GalleryEdges {
    private val bitmap = createBitmap(1080, 2400)
    private val canvas = Canvas(bitmap.asImageBitmap())
    private val pixels = IntArray(122 * 2400)
    private val expected = IntArray(pixels.size)

    fun color(index: Int): Int = 0xFF225500.toInt() + index

    fun clear(): Canvas {
        bitmap.eraseColor(0)
        return canvas
    }

    fun check(info: ParchmentLayoutInfo): String? {
        val inset = (1080 - info.viewportSize.width) / 2
        if (inset != 0 && inset != 120) return "Unexpected width ${info.viewportSize.width}"
        return checkSide(info, inset, left = true) ?: checkSide(info, inset, left = false)
    }

    private fun checkSide(
        info: ParchmentLayoutInfo,
        inset: Int,
        left: Boolean,
    ): String? {
        val columns = inset + 2
        val x = if (left) 0 else 1080 - columns
        val edge = if (left) inset else 0
        bitmap.getPixels(pixels, 0, columns, x, 0, columns, 2400)
        return fillEdge(info, left, columns, edge) ?: comparePixels(columns, x)
    }

    private fun fillEdge(
        info: ParchmentLayoutInfo,
        left: Boolean,
        columns: Int,
        edge: Int,
    ): String? {
        expected.fill(0, 0, columns * 2400)
        val outer =
            info.visibleItemsInfo.filter {
                if (left) it.offset.x == 0 else it.offset.x + it.size.width == info.viewportSize.width
            }
        var last = 0
        for ((row, item) in outer.sortedBy { it.offset.y }.withIndex()) {
            val top = item.offset.y.coerceAtLeast(0)
            val minimumGap = if (row == 0) 0 else 21
            if (top - last !in minimumGap..21) return "Gap before ${item.index} from $last to $top"
            last = (item.offset.y + item.size.height).coerceAtMost(2400)
            for (y in top until last) {
                val start = y * columns + edge
                expected[start] = color(item.index)
                expected[start + 1] = color(item.index)
            }
        }
        return if (last < 2400 - 21) "Missing edge below $last" else null
    }

    private fun comparePixels(
        columns: Int,
        x: Int,
    ): String? {
        for (i in 0 until columns * 2400) {
            if (pixels[i] != expected[i]) {
                return "Pixel (${x + i % columns}, ${i / columns}) expected ${expected[i]}, found ${pixels[i]}"
            }
        }
        return null
    }
}
