// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ShelfStateStore

private val carouselHost = CollectionHost(::createCarousel, ::applyCarouselStyle)

@Composable
public fun ParchmentCarousel(
    carouselId: Long,
    adapter: Adapter,
    style: CarouselStyle,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    carouselHost.Content(carouselId, adapter, state, style, modifier)
}

private fun createCarousel(context: Context): MaskedCarouselView<Adapter> = MaskedCarouselView(context)

private fun applyCarouselStyle(
    carousel: MaskedCarouselView<Adapter>,
    style: CarouselStyle,
) {
    style.apply(carousel)
}
