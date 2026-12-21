// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.shelf

import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout

@Composable
fun Reader(
    id: Long,
    adapter: Adapter,
    modifier: Modifier = Modifier,
) {
    val state: ShelfStateStore = rememberShelfStateStore()
    ParchmentShelf(id, adapter, state, modifier = modifier)
    ParchmentShelf(shelfId = id, adapter = adapter, state = rememberShelfStateStore())
}

@Composable
fun ListReader(
    id: Long,
    adapter: Adapter,
    modifier: Modifier = Modifier,
) {
    ParchmentList(id, adapter, rememberShelfStateStore(), modifier = modifier)
    ParchmentList(listId = id, adapter = adapter, state = rememberShelfStateStore())
}

@Composable
fun GridReader(
    id: Long,
    adapter: Adapter,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    ParchmentGrid(id, adapter, columns, rememberShelfStateStore(), modifier = modifier)
    ParchmentGrid(gridId = id, adapter = adapter, columns = columns, state = rememberShelfStateStore())
}

@Composable
fun PatternGridReader(
    id: Long,
    adapter: Adapter,
    layout: SectionLayout,
    modifier: Modifier = Modifier,
) {
    ParchmentPatternGrid(id, adapter, layout, rememberShelfStateStore(), modifier = modifier)
    ParchmentPatternGrid(gridId = id, adapter = adapter, layout = layout, state = rememberShelfStateStore())
}

@Composable
fun MasonryGridReader(
    id: Long,
    adapter: Adapter,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    ParchmentMasonryGrid(id, adapter, columns, rememberShelfStateStore(), modifier = modifier)
    ParchmentMasonryGrid(gridId = id, adapter = adapter, columns = columns, state = rememberShelfStateStore())
}

@Composable
fun JustifiedGridReader(
    id: Long,
    adapter: Adapter,
    targetRowHeightPx: Int,
    modifier: Modifier = Modifier,
) {
    ParchmentJustifiedGrid(id, adapter, targetRowHeightPx, rememberShelfStateStore(), modifier = modifier)
    ParchmentJustifiedGrid(
        gridId = id,
        adapter = adapter,
        targetRowHeightPx = targetRowHeightPx,
        state = rememberShelfStateStore(),
    )
}

@Composable
fun CarouselReader(
    id: Long,
    adapter: Adapter,
    preferredCardWidthPx: Int,
    modifier: Modifier = Modifier,
) {
    val style = CarouselStyle(preset = Preset.MULTI_BROWSE, preferredCardWidthPx = preferredCardWidthPx)
    ParchmentCarousel(id, adapter, style, rememberShelfStateStore(), modifier = modifier)
    ParchmentCarousel(carouselId = id, adapter = adapter, style = style, state = rememberShelfStateStore())
}

@Composable
fun ParallaxReader(
    id: Long,
    background: Adapter,
    foreground: Adapter,
    modifier: Modifier = Modifier,
) {
    val layers = ParallaxLayers(background = background, foreground = foreground)
    ParchmentParallax(id, layers, rememberShelfStateStore(), modifier = modifier)
    ParchmentParallax(pairId = id, layers = layers, state = rememberShelfStateStore())
}
