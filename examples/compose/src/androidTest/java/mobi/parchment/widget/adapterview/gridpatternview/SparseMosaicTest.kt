// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Constraints
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.LazyMosaic
import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.compose.keyedMosaicGroups
import mobi.parchment.compose.library.R
import mobi.parchment.compose.rememberShelfStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val CAPACITY = 64
private const val SIZE = 96
private const val HEIGHT = 48
private const val TOTAL = 262_144
private const val BASE = 4_294_967_296L
private val positions = List(CAPACITY) { GridPatternItemDefinition(it * 2, 0, 1, 1) }
private val first = MosaicAnchor(BASE, 0, 0)
private val distant = MosaicAnchor(BASE + 64_037, 64_037, -13)

@RunWith(AndroidJUnit4::class)
class SparseMosaicTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun sparseJumpRestoresTheClippedTileWithBoundedWork() {
        activity.scenario.onActivity(::compare)
    }

    private fun compare(screen: ShelfConsumerActivity) {
        val policy = SectionLayout.mosaic(GridPatternGroupDefinition(true, positions))
        val direct = Trace("View", 2)
        val parent = screen.findViewById<ViewGroup>(android.R.id.content)
        val grid =
            screen.layoutInflater
                .inflate(R.layout.parchment_compose_pattern_grid, parent, false)
                .findViewById<GridPatternView<Adapter>>(R.id.parchment_compose_pattern_grid)
        grid.setSectionLayoutLookup { policy }
        grid.adapter = Rows(direct)
        screen.mount(grid)
        direct.compareGrid(grid)

        val wrapped = Trace("AndroidView", 2)
        val rows = Rows(wrapped)
        val host = ComposeView(screen)
        host.setContent { ParchmentPatternGrid(7L, rows, policy, rememberShelfStateStore()) }
        screen.mount(host)
        wrapped.compareGrid(screen.findViewById(R.id.parchment_compose_pattern_grid))
        groups(screen)
        items(screen)
    }

    private fun groups(screen: ShelfConsumerActivity) {
        val layout = LazyMosaic(MosaicPattern(true, positions), 0, 1f)
        val state = LazyListState()
        val trace = Trace("groups", CAPACITY)
        val host = ComposeView(screen)
        host.setContent {
            LazyColumn(state = state) {
                keyedMosaicGroups(layout, trace.ids) { trace.Tile(it) }
            }
        }
        screen.mount(host)
        trace.compare { target ->
            val within = target.position % CAPACITY * 2 * SIZE - target.edgeFromPadding
            runBlocking { withTimeout(2_000) { state.scrollToItem(target.position / CAPACITY, within) } }
        }
    }

    private fun items(screen: ShelfConsumerActivity) {
        val trace = Trace("items", 1)
        val items = SparseItems(trace)
        val host = ComposeView(screen)
        host.setContent { LazyLayout(itemProvider = { items }, modifier = items, measurePolicy = items) }
        screen.mount(host)
        trace.compare(items::jump)
    }
}

private class SparseItems(
    private val trace: Trace,
) : LazyLayoutItemProvider,
    LazyLayoutMeasurePolicy,
    RemeasurementModifier {
    override val itemCount = TOTAL
    private val template = PatternChapterIndex.Template(true, listOf(GridPatternGroupDefinition(true, positions)))
    private val viewport = MosaicViewport(PatternChapterIndex(template, intArrayOf(), itemCount), SIZE, 0, 1f)
    private var offset = 0L
    private lateinit var control: Remeasurement

    override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
        control = remeasurement
    }

    fun jump(anchor: MosaicAnchor) {
        offset = viewport.pixels.scrollForTile(anchor.position, anchor.edgeFromPadding, HEIGHT)
        control.forceRemeasure()
    }

    override fun getKey(index: Int): Any = trace.ids[index]

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        trace.Tile(trace.ids[index])
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult =
        measureTiles(viewport.visible(offset, HEIGHT), constraints)
}

private fun ShelfConsumerActivity.mount(host: View) {
    setContentView(host, ViewGroup.LayoutParams(SIZE, HEIGHT))
    host.place()
}

private fun View.place() {
    val widthSpec = MeasureSpec.makeMeasureSpec(SIZE, MeasureSpec.EXACTLY)
    measure(widthSpec, MeasureSpec.makeMeasureSpec(HEIGHT, MeasureSpec.EXACTLY))
    layout(0, 0, SIZE, HEIGHT)
}

private class Rows(
    private val trace: Trace,
) : BaseAdapter() {
    override fun getCount() = TOTAL

    override fun hasStableIds() = true

    override fun getItem(position: Int) = getItemId(position)

    override fun getItemId(position: Int) = trace.ids[position]

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        trace.binds++
        val view =
            convertView ?: object : View(parent.context) {
                override fun onMeasure(
                    widthMeasureSpec: Int,
                    heightMeasureSpec: Int,
                ) {
                    trace.measures++
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                }
            }
        view.tag = getItemId(position)
        return view
    }
}

private class Trace(
    private val renderer: String,
    private val budget: Int,
) {
    private val bounds = mutableMapOf<Long, Rect>()
    private var reads = 0
    val ids =
        object : AbstractList<Long>() {
            override val size = TOTAL

            override fun get(index: Int): Long {
                reads++
                return BASE + index
            }
        }
    var measures = 0
    var binds = 0

    fun compare(jump: (MosaicAnchor) -> Unit) {
        fun visit(anchor: MosaicAnchor): MosaicAnchor {
            bounds.clear()
            measures = 0
            binds = 0
            reads = 0
            jump(anchor)
            return capture(anchor)
        }

        capture(first)
        val saved = visit(distant)
        visit(first)
        visit(saved)
    }

    fun compareGrid(grid: GridPatternView<*>) {
        fun record() {
            for (index in 0 until grid.childCount) {
                val child = grid.getChildAt(index)
                bounds[child.tag as Long] = Rect(child.left, child.top, child.right, child.bottom)
            }
        }

        record()
        compare { target ->
            grid.scrollToPositionWithOffset(target.position, target.edgeFromPadding)
            grid.place()
            record()
        }
    }

    @Composable
    fun Tile(id: Long) {
        val record =
            Modifier.onPlaced {
                val origin = it.positionInRoot()
                val x = origin.x.toInt()
                val y = origin.y.toInt()
                bounds[id] = Rect(x, y, x + it.size.width, y + it.size.height)
            }
        Layout(modifier = record) { _, constraints ->
            measures++
            layout(constraints.minWidth, constraints.minHeight) {}
        }
    }

    private fun capture(anchor: MosaicAnchor): MosaicAnchor {
        val viewport = Rect(0, 0, SIZE, HEIGHT)
        val visible = bounds.filterValues { Rect.intersects(viewport, it) }
        val edge = anchor.edgeFromPadding
        val expected = mapOf(anchor.itemId to Rect(0, edge, SIZE, edge + SIZE))
        val detail = "$renderer measured $measures tiles, bound $binds and read $reads IDs at $anchor"
        println(detail)
        assertEquals(detail, expected, visible)
        assertTrue(detail, measures <= budget && binds <= budget)
        assertTrue(detail, reads <= maxOf(8, budget))
        val (id, rect) = visible.entries.single()
        return MosaicAnchor(id, (id - BASE).toInt(), rect.top)
    }
}
