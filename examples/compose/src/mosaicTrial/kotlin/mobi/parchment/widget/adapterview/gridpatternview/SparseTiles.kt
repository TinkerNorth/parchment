// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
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
import org.json.JSONArray
import org.json.JSONObject

private const val TOTAL = 262_144
private const val TILE_COLOR = 0xff326ab5

private fun tileColor(id: Long) = TILE_COLOR.toInt() xor (id - SPARSE_BASE).toInt()

internal class SparseItems(
    private val trace: SparseTrace,
) : LazyLayoutItemProvider {
    override val itemCount = TOTAL

    override fun getKey(index: Int): Any = trace.ids[index]

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        trace.Tile(trace.ids[index])
    }
}

internal class SparseRows(
    private val trace: SparseTrace,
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

internal class SparseTileWork {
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

internal class SparseTrace {
    val bounds = mutableMapOf<Long, Rect>()
    var work = SparseTileWork()
        private set
    var active = 0
        private set
    val ids =
        object : AbstractList<Long>() {
            override val size = TOTAL

            override fun get(index: Int): Long {
                work.reads++
                return SPARSE_BASE + index
            }
        }

    fun beginStop() {
        bounds.clear()
        work = SparseTileWork()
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
}
