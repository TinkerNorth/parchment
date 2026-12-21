// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.core.graphics.createBitmap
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
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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

private fun tileColor(id: Long) = 0xff326ab5.toInt() xor (id - BASE).toInt()

@RunWith(AndroidJUnit4::class)
class SparseMosaicTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun sparseJumpRestoresTheClippedTileWithBoundedWork() {
        activity.scenario.onActivity(::compare)
    }

    @Test
    fun itemWindowUsesTheNewBreadthAndIncludesThePartlyVisibleNextTile() {
        activity.scenario.onActivity { screen ->
            val trace = Trace("items", 2)
            val items = sparseMosaic(trace)
            val host = ComposeView(screen)
            assertThrows(IllegalStateException::class.java) { items.jump(1, 0) }
            assertThrows(IllegalArgumentException::class.java) { items.submit(null) }
            host.setContent { items.Content() }
            screen.mount(host)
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
            val bounded = MeasureSpec.makeMeasureSpec(SIZE, MeasureSpec.EXACTLY)
            val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            val trace = Trace("items", 1)
            screen.reject(sparseMosaic(trace), unbounded, bounded)
            screen.reject(sparseMosaic(trace), bounded, unbounded)
            val provider = SparseItems(trace)
            val stale = VerticalMosaic(LazyMosaic(MosaicPattern(true, positions), 0, 1f), provider)
            provider.itemCount--
            screen.reject(stale, bounded, bounded)
        }
    }

    private fun ShelfConsumerActivity.reject(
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
        direct.compareGrid(grid, grid)

        val wrapped = Trace("AndroidView", 2)
        val rows = Rows(wrapped)
        val host = ComposeView(screen)
        host.setContent { ParchmentPatternGrid(7L, rows, policy, rememberShelfStateStore()) }
        screen.mount(host)
        wrapped.compareGrid(screen.findViewById(R.id.parchment_compose_pattern_grid), host)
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
        trace.compare(host) { target ->
            val within = target.position % CAPACITY * 2 * SIZE - target.edgeFromPadding
            runBlocking { withTimeout(2_000) { state.scrollToItem(target.position / CAPACITY, within) } }
        }
        screen.setContentView(View(screen))
        assertEquals(0, trace.active)
    }

    private fun items(screen: ShelfConsumerActivity) {
        val trace = Trace("items", 1)
        val items = sparseMosaic(trace)
        val host = ComposeView(screen)
        host.setContent { items.Content() }
        screen.mount(host)
        trace.compare(host) { items.jump(it.position, it.edgeFromPadding) }
        screen.setContentView(View(screen))
        assertEquals(0, trace.active)
    }
}

private fun sparseMosaic(trace: Trace): VerticalMosaic {
    val layout = LazyMosaic(MosaicPattern(true, positions), 0, 1f)
    return VerticalMosaic(layout, SparseItems(trace))
}

private class SparseItems(
    private val trace: Trace,
) : LazyLayoutItemProvider {
    override var itemCount = TOTAL

    override fun getKey(index: Int): Any = trace.ids[index]

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        trace.Tile(trace.ids[index])
    }
}

private fun ShelfConsumerActivity.mount(host: View) {
    setContentView(host, ViewGroup.LayoutParams(SIZE, HEIGHT))
    host.place()
}

private fun View.place(
    width: Int = SIZE,
    height: Int = HEIGHT,
) {
    val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
    measure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    layout(0, 0, width, height)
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
        trace.work.binds++
        val view =
            convertView ?: object : View(parent.context) {
                init {
                    trace.work.creates++
                }

                override fun onMeasure(
                    widthMeasureSpec: Int,
                    heightMeasureSpec: Int,
                ) {
                    trace.work.measures++
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                }

                override fun onLayout(
                    changed: Boolean,
                    left: Int,
                    top: Int,
                    right: Int,
                    bottom: Int,
                ) {
                    trace.work.placements++
                    super.onLayout(changed, left, top, right, bottom)
                }

                override fun onDraw(canvas: Canvas) {
                    trace.work.draws++
                    canvas.drawColor(tileColor(tag as Long))
                }
            }
        view.tag = getItemId(position)
        return view
    }
}

private class TileWork {
    var reads = 0
    var creates = 0
    var binds = 0
    var applies = 0
    var measures = 0
    var placements = 0
    var draws = 0

    fun report(
        renderer: String,
        stop: String,
        id: Long,
        rect: Rect,
        active: Int,
    ): String =
        JSONObject()
            .put("renderer", renderer)
            .put("stop", stop)
            .put("id", id)
            .put("boundsPx", JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom)))
            .put("idReads", reads)
            .put("viewCreates", creates)
            .put("viewBinds", binds)
            .put("tileApplies", applies)
            .put("activeEffects", active)
            .put("measures", measures)
            .put("placements", placements)
            .put("draws", draws)
            .toString()
}

private class Trace(
    private val renderer: String,
    private val budget: Int,
) {
    val bounds = mutableMapOf<Long, Rect>()
    var work = TileWork()
        private set
    var active = 0
        private set
    val ids =
        object : AbstractList<Long>() {
            override val size = TOTAL

            override fun get(index: Int): Long {
                work.reads++
                return BASE + index
            }
        }

    fun compare(
        host: View,
        jump: (MosaicAnchor) -> Unit,
    ) {
        val bitmap = createBitmap(SIZE, HEIGHT)
        val pixels = IntArray(SIZE * HEIGHT)
        val canvas = Canvas(bitmap)

        fun observe(
            stop: String,
            anchor: MosaicAnchor,
        ): MosaicAnchor {
            bitmap.eraseColor(0)
            host.draw(canvas)
            bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, HEIGHT)
            val expected = tileColor(anchor.itemId)
            assertTrue("$renderer did not draw $anchor", pixels.all { it == expected })
            return capture(stop, anchor)
        }

        fun visit(
            stop: String,
            anchor: MosaicAnchor,
        ): MosaicAnchor {
            bounds.clear()
            work = TileWork()
            jump(anchor)
            return observe(stop, anchor)
        }

        observe("start", first)
        val saved = visit("jump", distant)
        visit("return", first)
        visit("restore", saved)
    }

    fun compareGrid(
        grid: GridPatternView<*>,
        host: View,
    ) {
        fun record() {
            for (index in 0 until grid.childCount) {
                val child = grid.getChildAt(index)
                bounds[child.tag as Long] = Rect(child.left, child.top, child.right, child.bottom)
            }
        }

        record()
        compare(host) { target ->
            grid.scrollToPositionWithOffset(target.position, target.edgeFromPadding)
            grid.place()
            record()
        }
    }

    @Composable
    fun Tile(id: Long) {
        SideEffect { work.applies++ }
        DisposableEffect(id) {
            active++
            onDispose { active-- }
        }
        val record =
            Modifier
                .onPlaced {
                    work.placements++
                    val origin = it.positionInRoot()
                    val x = origin.x.toInt()
                    val y = origin.y.toInt()
                    bounds[id] = Rect(x, y, x + it.size.width, y + it.size.height)
                }.drawBehind {
                    work.draws++
                    drawRect(Color(tileColor(id)))
                }
        Layout(modifier = record) { _, constraints ->
            work.measures++
            layout(constraints.minWidth, constraints.minHeight) {}
        }
    }

    private fun capture(
        stop: String,
        anchor: MosaicAnchor,
    ): MosaicAnchor {
        val viewport = Rect(0, 0, SIZE, HEIGHT)
        val visible = bounds.filterValues { Rect.intersects(viewport, it) }
        val edge = anchor.edgeFromPadding
        val expected = mapOf(anchor.itemId to Rect(0, edge, SIZE, edge + SIZE))
        assertEquals("$renderer $stop", expected, visible)
        val (id, rect) = visible.entries.single()
        val detail = work.report(renderer, stop, id, rect, active)
        assertTrue(detail, work.measures <= budget && work.binds <= budget)
        assertTrue(detail, work.reads in 1..maxOf(8, budget))
        assertTrue(detail, work.placements > 0 && work.draws > 0)
        assertTrue(detail, work.binds > 0 || active > 0)
        if (stop == "start") assertTrue(detail, work.creates > 0 || work.applies > 0)
        println(detail)
        return MosaicAnchor(id, (id - BASE).toInt(), rect.top)
    }
}
