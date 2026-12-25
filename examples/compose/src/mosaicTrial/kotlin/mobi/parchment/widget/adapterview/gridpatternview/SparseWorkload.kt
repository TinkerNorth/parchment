// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.platform.ComposeView
import mobi.parchment.compose.LazyMosaic
import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.keyedMosaicGroups
import mobi.parchment.compose.library.R
import mobi.parchment.compose.rememberShelfStateStore

internal const val SPARSE_BASE = 4_294_967_296L
private const val CAPACITY = 64
private const val SIZE = 96
private const val HEIGHT = 48
private const val GRID_ID = 7L
private const val DISTANT_POSITION = 64_037
private const val CLIPPED_EDGE = -13
private val positions = List(CAPACITY) { GridPatternItemDefinition(it * 2, 0, 1, 1) }
private val distant = MosaicAnchor(SPARSE_BASE + DISTANT_POSITION, DISTANT_POSITION, CLIPPED_EDGE)

internal enum class SparseRenderer(
    val label: String,
) {
    VIEW("View"),
    WRAPPED("AndroidView"),
    GROUPS("groups"),
    ITEMS("items"),
}

internal fun sparseLayout() = LazyMosaic(MosaicPattern(true, positions), 0, 1f)

internal class SparseWorkload(
    val renderer: SparseRenderer,
    val host: View,
    val trace: SparseTrace,
    private val move: suspend (MosaicAnchor) -> Unit,
) {
    val grid: GridPatternView<Adapter>?
        get() = host.findViewById(R.id.parchment_compose_pattern_grid)

    suspend fun run(observe: suspend (String) -> MosaicAnchor) {
        suspend fun jump(
            stop: String,
            anchor: MosaicAnchor,
        ): MosaicAnchor {
            trace.beginStop()
            move(anchor)
            return observe(stop)
        }

        val home = observe("start")
        val saved = jump("jump", distant)
        jump("return", home)
        jump("restore", saved)
    }

    fun visible(): Map<Long, Rect> {
        val viewport = Rect(0, 0, SIZE, HEIGHT)
        val views = grid
        if (views != null) {
            trace.bounds.clear()
            for (index in 0 until views.childCount) {
                val child = views.getChildAt(index)
                trace.bounds[child.tag as Long] = Rect(child.left, child.top, child.right, child.bottom)
            }
        }
        return trace.bounds.filterValues { Rect.intersects(viewport, it) }
    }
}

internal fun ComponentActivity.showSparseMosaic(renderer: SparseRenderer): SparseWorkload {
    val trace = SparseTrace()
    val trial =
        when (renderer) {
            SparseRenderer.VIEW, SparseRenderer.WRAPPED -> gridTrial(renderer, trace)
            SparseRenderer.GROUPS -> groupedTrial(trace)
            SparseRenderer.ITEMS -> itemTrial(trace)
        }
    setContentView(trial.host, ViewGroup.LayoutParams(SIZE, HEIGHT))
    return trial
}

private fun ComponentActivity.gridTrial(
    renderer: SparseRenderer,
    trace: SparseTrace,
): SparseWorkload {
    val policy = SectionLayout.mosaic(GridPatternGroupDefinition(true, positions))
    val rows = SparseRows(trace)
    val host =
        if (renderer == SparseRenderer.WRAPPED) {
            ComposeView(this).apply {
                setContent { ParchmentPatternGrid(GRID_ID, rows, policy, rememberShelfStateStore()) }
            }
        } else {
            val parent = findViewById<ViewGroup>(android.R.id.content)
            val grid =
                layoutInflater
                    .inflate(R.layout.parchment_compose_pattern_grid, parent, false)
                    .findViewById<GridPatternView<Adapter>>(R.id.parchment_compose_pattern_grid)
            grid.setSectionLayoutLookup { policy }
            grid.adapter = rows
            grid
        }
    return SparseWorkload(renderer, host, trace) { target ->
        val grid = host.findViewById<GridPatternView<Adapter>>(R.id.parchment_compose_pattern_grid)
        grid.scrollToPositionWithOffset(target.position, target.edgeFromPadding)
    }
}

private fun ComponentActivity.groupedTrial(trace: SparseTrace): SparseWorkload {
    val layout = sparseLayout()
    val state = LazyListState()
    val host = ComposeView(this)
    host.setContent {
        LazyColumn(state = state) {
            keyedMosaicGroups(layout, trace.ids) { trace.Tile(it) }
        }
    }
    return SparseWorkload(SparseRenderer.GROUPS, host, trace) { target ->
        val positionInGroup = target.position % CAPACITY
        val itemOffset = positionInGroup * 2 * SIZE
        val within = itemOffset - target.edgeFromPadding
        state.scrollToItem(target.position / CAPACITY, within)
    }
}

private fun ComponentActivity.itemTrial(trace: SparseTrace): SparseWorkload {
    val items = VerticalMosaic(sparseLayout(), SparseItems(trace))
    val host = ComposeView(this)
    host.setContent { items.Content() }
    return SparseWorkload(SparseRenderer.ITEMS, host, trace) { items.jump(it.position, it.edgeFromPadding) }
}
