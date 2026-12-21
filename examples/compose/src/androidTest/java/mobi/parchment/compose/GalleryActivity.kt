// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout

internal enum class GalleryLayout {
    PATTERN,
    LIST,
    SHELF,
    FIXED,
    MASONRY,
    JUSTIFIED,
    CAROUSEL,
    PARALLAX,
}

class GalleryActivity :
    ComponentActivity(),
    AdapterView.OnItemSelectedListener {
    private val selected = mutableStateOf(GalleryLayout.PATTERN)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.gallery_screen)
        findViewById<Spinner>(R.id.gallery_picker).onItemSelectedListener = this
        findViewById<ComposeView>(R.id.gallery_content).setContent {
            Gallery(selected.value)
        }
    }

    override fun onItemSelected(
        parent: AdapterView<*>,
        view: View?,
        position: Int,
        id: Long,
    ) {
        selected.value = GalleryLayout.entries[position]
        val prompt =
            when (selected.value) {
                GalleryLayout.SHELF, GalleryLayout.CAROUSEL -> R.string.gallery_horizontal
                GalleryLayout.PARALLAX -> R.string.gallery_layers
                else -> R.string.gallery_vertical
            }
        findViewById<TextView>(R.id.gallery_hint).setText(prompt)
    }

    override fun onNothingSelected(parent: AdapterView<*>) = Unit
}

@Composable
private fun Gallery(layout: GalleryLayout) {
    val history = rememberShelfStateStore()
    val cards = remember(layout) { GalleryCards(layout) }
    val id = layout.ordinal.toLong()
    val density = LocalDensity.current
    val strip = Modifier.fillMaxWidth().height(240.dp)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (layout) {
            GalleryLayout.PATTERN -> ParchmentPatternGrid(id, cards, remember { pattern() }, history)
            GalleryLayout.LIST -> ParchmentList(id, cards, history)
            GalleryLayout.SHELF -> ParchmentShelf(id, cards, history, strip)
            GalleryLayout.FIXED -> ParchmentGrid(id, cards, 3, history)
            GalleryLayout.MASONRY -> ParchmentMasonryGrid(id, cards, 2, history)
            GalleryLayout.JUSTIFIED -> ParchmentJustifiedGrid(id, cards, with(density) { 128.dp.roundToPx() }, history)
            GalleryLayout.CAROUSEL -> {
                val style = with(density) { CarouselStyle(Preset.MULTI_BROWSE, 180.dp.roundToPx(), 12.dp.toPx()) }
                ParchmentCarousel(id, cards, style, history, strip)
            }
            GalleryLayout.PARALLAX -> {
                val background = remember { GalleryCards(layout, backdrop = true) }
                ParchmentParallax(id, ParallaxLayers(background, cards), history)
            }
        }
    }
}

private fun pattern(): SectionLayout {
    val tiles =
        listOf(
            GridPatternItemDefinition(0, 0, 2, 2),
            GridPatternItemDefinition(0, 2, 1, 1),
            GridPatternItemDefinition(1, 2, 1, 1),
        )
    return SectionLayout.mosaic(GridPatternGroupDefinition(true, tiles))
}
