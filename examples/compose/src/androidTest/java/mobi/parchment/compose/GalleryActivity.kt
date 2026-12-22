// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.AdaptiveMasonry
import mobi.parchment.widget.adapterview.LazyJustifiedGrid
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridpatternview.VerticalMosaic
import mobi.parchment.widget.adapterview.gridpatternview.centerFittedPattern

internal enum class GalleryLayout(
    val paired: Boolean = false,
) {
    PATTERN(true),
    LIST,
    SHELF,
    FIXED,
    MASONRY(true),
    JUSTIFIED(true),
    CAROUSEL,
    PARALLAX,
}

class GalleryActivity :
    ComponentActivity(),
    AdapterView.OnItemSelectedListener,
    RadioGroup.OnCheckedChangeListener,
    CompoundButton.OnCheckedChangeListener {
    private val selected = mutableStateOf(GalleryLayout.PATTERN)
    private val compose = mutableStateOf(false)
    private val sample = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.gallery_screen)
        findViewById<Spinner>(R.id.gallery_picker).onItemSelectedListener = this
        findViewById<RadioGroup>(R.id.gallery_renderer).setOnCheckedChangeListener(this)
        findViewById<CheckBox>(R.id.gallery_sample).setOnCheckedChangeListener(this)
        findViewById<ComposeView>(R.id.gallery_content).setContent {
            Gallery(selected.value, compose.value, sample.value)
        }
    }

    override fun onCheckedChanged(
        group: RadioGroup,
        checkedId: Int,
    ) {
        compose.value = checkedId == R.id.gallery_compose
    }

    override fun onCheckedChanged(
        button: CompoundButton,
        checked: Boolean,
    ) {
        sample.value = checked
        updateHint()
    }

    override fun onItemSelected(
        parent: AdapterView<*>,
        view: View?,
        position: Int,
        id: Long,
    ) {
        selected.value = GalleryLayout.entries[position]
        val controls = findViewById<View>(R.id.gallery_comparison)
        controls.visibility = if (selected.value.paired) View.VISIBLE else View.GONE
        updateHint()
    }

    private fun updateHint() {
        val prompt =
            when (selected.value) {
                GalleryLayout.SHELF, GalleryLayout.CAROUSEL -> R.string.gallery_horizontal
                GalleryLayout.PARALLAX -> R.string.gallery_layers
                GalleryLayout.PATTERN, GalleryLayout.MASONRY, GalleryLayout.JUSTIFIED ->
                    if (sample.value) R.string.gallery_preview else R.string.gallery_vertical
                else -> R.string.gallery_vertical
            }
        findViewById<TextView>(R.id.gallery_hint).setText(prompt)
    }

    override fun onNothingSelected(parent: AdapterView<*>) = Unit
}

@Composable
private fun Gallery(
    layout: GalleryLayout,
    compose: Boolean,
    sample: Boolean,
) {
    val history = rememberShelfStateStore()
    val count = if (layout.paired && sample) 5 else 48
    val cards = remember(layout, count) { GalleryCards(layout, itemCount = count) }
    val id = layout.ordinal.toLong()
    val density = LocalDensity.current
    val strip = Modifier.fillMaxWidth().height(240.dp)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (layout) {
            GalleryLayout.PATTERN -> key(compose, count) { PatternPrints(cards, compose) }
            GalleryLayout.LIST -> ParchmentList(id, cards, history)
            GalleryLayout.SHELF -> ParchmentShelf(id, cards, history, strip)
            GalleryLayout.FIXED -> ParchmentGrid(id, cards, 3, history)
            GalleryLayout.MASONRY -> key(compose, count) { MasonryPrints(cards, compose) }
            GalleryLayout.JUSTIFIED -> key(compose, count) { JustifiedPrints(cards, compose) }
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

private val tiles =
    listOf(
        GridPatternItemDefinition(0, 0, 2, 2),
        GridPatternItemDefinition(0, 2, 1, 1),
        GridPatternItemDefinition(1, 2, 1, 1),
    )

@Composable
private fun PatternPrints(
    cards: GalleryCards,
    compose: Boolean,
) {
    if (compose) {
        val pattern = remember { LazyMosaic(MosaicPattern(true, tiles), 0, 1f) }
        val frame = remember(cards) { Modifier.centerFittedPattern(pattern, cards.itemCount) }
        remember(cards) { VerticalMosaic(pattern, cards) }.Content(frame)
    } else {
        val layout = remember { SectionLayout.mosaic(GridPatternGroupDefinition(true, tiles)) }
        ParchmentPatternGrid(0L, cards, layout, rememberShelfStateStore(), Modifier.fillMaxSize())
    }
}

@Composable
private fun MasonryPrints(
    cards: GalleryCards,
    compose: Boolean,
) {
    val minimum = with(LocalDensity.current) { 160.dp.roundToPx() }
    if (compose) {
        remember(cards, minimum) { AdaptiveMasonry(minimum, 0, cards) }.Content()
    } else {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = (constraints.maxWidth / minimum).coerceAtLeast(1)
            ParchmentMasonryGrid(0L, cards, columns, rememberShelfStateStore(), Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun JustifiedPrints(
    cards: GalleryCards,
    compose: Boolean,
) {
    val height = with(LocalDensity.current) { 128.dp.roundToPx() }
    if (compose) {
        remember(cards, height) { LazyJustifiedGrid(cards, height, 0) }.Content()
    } else {
        ParchmentJustifiedGrid(0L, cards, height, rememberShelfStateStore(), Modifier.fillMaxSize())
    }
}
