// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.r8

import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import mobi.parchment.adpf.AdpfWorkloadHintSink
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParallaxLayers
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentGrid
import mobi.parchment.compose.ParchmentJustifiedGrid
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentMasonryGrid
import mobi.parchment.compose.ParchmentParallax
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.recyclerview.PooledRowLayout
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.R8GeometrySpiProbe
import mobi.parchment.widget.adapterview.RecyclerParallaxView
import mobi.parchment.widget.adapterview.WorkloadHintSink
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.R8PatternSpiProbe
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios

class R8SmokeActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val adapter = SmokeAdapter()
        val spi = R8GeometrySpiProbe.verify()
        val pattern = R8PatternSpiProbe.verify()
        val adpfAvailable = AdpfWorkloadHintSink.isAvailable()
        AdpfWorkloadHintSink.create().use { sink ->
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP)
        }
        val pooled = PooledRowLayout(this)
        val recyclerParallax = RecyclerParallaxView(this)
        val standalone = ListView<SmokeAdapter>(this)
        standalone.adapter = adapter
        val mode = intent.getIntExtra("mode", 0)
        val host = ComposeView(this)
        host.setContent { SmokeHosts(mode, adapter) }
        setContentView(host)
        scope.launch {
            val state = standalone.viewportStates().first()
            val outcome = standalone.awaitSmoothScrollToPosition(0)
            Log.i(
                TAG,
                "R8_SMOKE_OK spi=$spi pattern=$pattern adpf=$adpfAvailable " +
                    "pooled=${pooled.childCount} parallax=${recyclerParallax.childCount} " +
                    "viewport=${state.itemCount} outcome=$outcome",
            )
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "ParchmentR8Smoke"
    }
}

@Composable
private fun SmokeHosts(
    mode: Int,
    adapter: SmokeAdapter,
) {
    val state = rememberShelfStateStore()
    when (mode) {
        0 -> ParchmentList(1L, adapter, state, Modifier)
        1 -> ParchmentShelf(2L, adapter, state, Modifier)
        2 -> ParchmentGrid(3L, adapter, 2, state, Modifier)
        3 -> {
            val layout = SectionLayout.mosaic(GridPatternGroupDefinition(true, listOf(GridPatternItemDefinition(0, 0, 1, 1))))
            ParchmentPatternGrid(4L, adapter, layout, state, Modifier)
        }
        4 -> ParchmentMasonryGrid(5L, adapter, 2, state, Modifier)
        5 -> ParchmentJustifiedGrid(6L, adapter, 120, state, Modifier)
        6 -> ParchmentCarousel(7L, adapter, CarouselStyle(Preset.MULTI_BROWSE, 180), state, Modifier)
        else -> ParchmentParallax(8L, ParallaxLayers(adapter, adapter), state, Modifier)
    }
}

private class SmokeAdapter :
    BaseAdapter(),
    MasonryItemAspectRatios {
    override fun getCount(): Int = 8

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = position.toLong()

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getItemAspectRatio(position: Int): Float = if (position % 2 == 0) 1.0f else 1.4f

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row = (convertView as? PooledRowLayout) ?: PooledRowLayout(parent.context)
        val label =
            (row.getChildAt(0) as? TextView) ?: TextView(parent.context).also {
                row.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 96))
            }
        label.text = "Item $position"
        return row
    }
}
