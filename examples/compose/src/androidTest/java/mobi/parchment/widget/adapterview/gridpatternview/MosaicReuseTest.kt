// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.LazyMosaic
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.IdentityHashMap

private const val SHAPES = 3
private const val FIRST_ID = 4_294_967_296L

@RunWith(AndroidJUnit4::class)
class MosaicReuseTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun compatibleTilesReuseSlotsAcrossReversalsAndDistantJumps() {
        activity.scenario.onActivity { screen ->
            val tiles = TypedTiles()
            val positions = List(64) { GridPatternItemDefinition(it * 2, 0, 1, 1) }
            val mosaic = VerticalMosaic(LazyMosaic(MosaicPattern(true, positions), 0, 1f), tiles)
            val host = ComposeView(screen)
            host.setContent { mosaic.Content() }
            screen.setContentView(host, ViewGroup.LayoutParams(96, 48))
            val width = MeasureSpec.makeMeasureSpec(96, MeasureSpec.EXACTLY)
            host.measure(width, MeasureSpec.makeMeasureSpec(48, MeasureSpec.EXACTLY))
            host.layout(0, 0, 96, 48)
            tiles.check(0, 0)
            runBlocking {
                for (index in 1..40) {
                    assertEquals(192f, mosaic.scroll.scrollBy(192f), 0f)
                    tiles.check(index, 0)
                }
                for (index in 39 downTo 0) {
                    assertEquals(-192f, mosaic.scroll.scrollBy(-192f), 0f)
                    tiles.check(index, 0)
                }
            }
            for (step in 1..120) {
                val index = step * 1024 + 37
                mosaic.jump(index, -13)
                tiles.check(index, -13)
            }
            assertTrue(tiles.reused)
            screen.setContentView(View(screen))
            assertEquals(0, tiles.retained)
        }
    }
}

private class TypedTiles : KeyedMosaicItems {
    override val itemCount = 262_144
    private val slots = IdentityHashMap<LayoutCoordinates, Int>()
    private var placed = -1
    private var top = 0f
    private var measures = 0
    var reused = false
        private set
    var retained = 0
        private set

    override fun idAt(position: Int): Long = FIRST_ID + position

    override fun positionForStableId(id: Long): Int {
        val index = id - FIRST_ID
        return if (index in 0L until itemCount) index.toInt() else -1
    }

    override fun getContentType(index: Int): Any = index % SHAPES

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        DisposableEffect(key) {
            retained++
            onDispose { retained-- }
        }
        val tile =
            Modifier.onPlaced {
                val previous = slots.put(it, index)
                if (previous != null && previous != index) {
                    assertEquals(previous % SHAPES, index % SHAPES)
                    reused = true
                }
                placed = index
                top = it.positionInRoot().y
            }
        Layout(modifier = tile) { _, bounds ->
            measures++
            layout(bounds.minWidth, bounds.minHeight) {}
        }
    }

    fun check(
        index: Int,
        edge: Int,
    ) {
        assertEquals(index, placed)
        assertEquals(edge.toFloat(), top, 0f)
        assertEquals(1, measures)
        assertTrue("$retained active effects at $index", retained in 1..2 * SHAPES)
        assertTrue("${slots.size} slot identities seen at $index", slots.size <= 2 * SHAPES)
        placed = -1
        measures = 0
    }
}
