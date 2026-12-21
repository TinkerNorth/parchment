// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.IdentityHashMap

private const val TILE_COUNT = 100_003
private const val CROSS = 107
private const val VIEWPORT = 220
private const val SPACING = 3
private const val TIMEOUT_MS = 8_000L

@RunWith(AndroidJUnit4::class)
class LazyMosaicTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun columnReusesGroupsBetweenHeaderAndFooter() {
        exercise(vertical = true)
    }

    @Test
    fun rowReusesGroupsBetweenHeaderAndFooter() {
        exercise(vertical = false)
    }

    @Test
    fun emptyAndLargeFeedsHaveExactGroupCounts() {
        val empty = MosaicPattern(true, emptyList())
        assertEquals(0, empty.groupCount(0))
        assertThrows(IllegalArgumentException::class.java) { empty.groupCount(1) }
        val pattern = MosaicPattern(true, mosaicPlacements(true))
        assertThrows(IllegalArgumentException::class.java) { pattern.groupCount(-1) }
        assertEquals(0, pattern.groupCount(0))
        assertEquals(1, pattern.groupCount(4))
        assertEquals(2, pattern.groupCount(5))
        assertEquals(536_870_912, pattern.groupCount(Int.MAX_VALUE))
    }

    private fun exercise(vertical: Boolean) {
        val feed = Feed(vertical)
        activity.scenario.onActivity(feed::install)
        try {
            runBlocking(Dispatchers.Main) {
                withTimeout(TIMEOUT_MS) { feed.scroll() }
            }
        } finally {
            activity.scenario.onActivity(feed::release)
        }
    }
}

private class Feed(
    private val vertical: Boolean,
) {
    private val layout = LazyMosaic(MosaicPattern(vertical, mosaicPlacements(vertical)), SPACING, 1.5f)
    private val state = LazyListState()
    private lateinit var host: ComposeView
    private val retained = mutableSetOf<Int>()
    private val placements = IdentityHashMap<LayoutCoordinates, Int>()
    private var reused = false
    private var compositions = 0
    private var measurements = 0

    fun install(screen: ShelfConsumerActivity) {
        host = ComposeView(screen)
        host.setContent {
            val gap = with(LocalDensity.current) { SPACING.toDp() }
            val spacing = Arrangement.spacedBy(gap)
            if (vertical) {
                LazyColumn(state = state, verticalArrangement = spacing, content = ::sections)
            } else {
                LazyRow(state = state, horizontalArrangement = spacing, content = ::sections)
            }
        }
        val width = if (vertical) CROSS else VIEWPORT
        val height = if (vertical) VIEWPORT else CROSS
        screen.setContentView(host, ViewGroup.LayoutParams(width, height))
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        host.measure(widthSpec, heightSpec)
        host.layout(0, 0, width, height)
    }

    private fun sections(scope: LazyListScope) {
        scope.item(key = "header") { Neighbor(17) }
        scope.mosaicGroups(layout, TILE_COUNT) { Tile(it) }
        scope.item(key = "footer") { Neighbor(21) }
    }

    suspend fun scroll() {
        assertEquals(25_003, state.layoutInfo.totalItemsCount)
        assertEquals(
            "header",
            state.layoutInfo.visibleItemsInfo
                .first()
                .key,
        )
        assertSlots(0..1, listOf(0, 20), 0..3)
        assertOrigin(0, 72f)
        assertEquals(228f, state.scrollBy(228f), 0f)
        assertSlots(2..3, listOf(0, 208), 4..11)
        assertOrigin(4, 52f)
        state.scrollToItem(12_345)
        assertSlots(12_345..12_346, listOf(0, 208), 49_376..49_383)
        assertOrigin(49_376, 52f)
        state.scrollToItem(25_002)
        assertSlots(25_000..25_002, listOf(-113, 95, 199), 99_996..100_002)
        assertOrigin(100_000, 147f)
        val end = state.layoutInfo.visibleItemsInfo
        assertEquals(listOf(205, 101, 21), end.map { it.size })
        assertEquals("footer", end.last().key)
        assertFalse(state.canScrollForward)
        state.scrollToItem(0)
        assertSlots(0..1, listOf(0, 20), 0..3)
        val work = "Composed $compositions and measured $measurements tiles"
        assertTrue("Expected a reused tile. $work", reused)
        assertTrue(work, compositions in 1..64 && measurements in 1..96)
    }

    private fun assertSlots(
        slots: IntRange,
        offsets: List<Int>,
        tiles: IntRange,
    ) {
        val visible = state.layoutInfo.visibleItemsInfo
        assertEquals(slots.toList(), visible.map { it.index })
        assertEquals(offsets, visible.map { it.offset })
        assertTrue("Expected $tiles in $retained", retained.containsAll(tiles.toList()))
        assertTrue(retained.all { it in 0 until TILE_COUNT })
    }

    private fun assertOrigin(
        index: Int,
        along: Float,
    ) {
        val tile = placements.entries.single { it.value == index && it.key.isAttached }
        val expected = if (vertical) Offset(72f, along) else Offset(along, 72f)
        assertEquals(expected, tile.key.positionInRoot())
    }

    fun release(screen: ShelfConsumerActivity) {
        screen.findViewById<ViewGroup>(android.R.id.content).removeView(host)
        assertTrue(retained.isEmpty())
    }

    @Composable
    private fun Neighbor(extent: Int) {
        Layout(modifier = Modifier.drawBehind { drawRect(Color.Gray) }) { _, _ ->
            layout(if (vertical) CROSS else extent, if (vertical) extent else CROSS) {}
        }
    }

    @Composable
    private fun Tile(index: Int) {
        DisposableEffect(index) {
            compositions++
            retained += index
            onDispose { retained -= index }
        }
        val tile = Modifier.onPlaced { placed(it, index) }.drawBehind { drawRect(Color.Blue) }
        Layout(modifier = tile) { _, constraints ->
            measurements++
            layout(constraints.minWidth, constraints.minHeight) {}
        }
    }

    private fun placed(
        coordinates: LayoutCoordinates,
        index: Int,
    ) {
        val previous = placements.put(coordinates, index)
        if (previous != null && previous != index) reused = true
    }
}
