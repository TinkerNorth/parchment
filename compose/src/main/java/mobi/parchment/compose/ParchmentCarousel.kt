// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ShelfStateStore

private val carouselHost = CollectionHost(::createCarousel, ::applyCarouselStyle, ::releaseCarousel)

/**
 * Hosts a Parchment [MaskedCarouselView] styled by [style] and backed by [state].
 *
 * @param carouselId stable state key for reading position restoration
 * @param adapter adapter supplying carousel item views
 * @param style immutable preset, card width, and corner radius configuration
 * @param state state store persisting the reading anchor
 * @param modifier layout modifier applied to the host
 */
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

/**
 * Hosts a controller-managed Parchment [MaskedCarouselView] styled by [style].
 *
 * @param carouselId stable state key for reading position restoration
 * @param adapter adapter supplying carousel item views
 * @param style immutable preset, card width, and corner radius configuration
 * @param controller single-owner controller attached to this carousel
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 */
@Composable
public fun ParchmentCarousel(
    carouselId: Long,
    adapter: Adapter,
    style: CarouselStyle,
    controller: ParchmentCarouselController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    carouselHost.Content(carouselId, adapter, controller, style, modifier, callbacks)
}

/**
 * Single-owner controller for [ParchmentCarousel] exposing active hardware shader masking state.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentCarouselController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    /** Whether the attached carousel is currently using hardware shader masking. */
    public val isHardwareShaderMaskingActive: Boolean
        get() = (attachedView as? MaskedCarouselView<*>)?.isHardwareShaderMaskingActive ?: false
}

/**
 * Remembers a [ParchmentCarouselController] backed by a saveable [ShelfStateStore].
 *
 * @return remembered [ParchmentCarouselController]
 */
@Composable
public fun rememberParchmentCarouselController(): ParchmentCarouselController {
    val state = rememberShelfStateStore()
    return rememberParchmentCarouselController(state)
}

/**
 * Remembers a [ParchmentCarouselController] bound to an existing [state] store.
 *
 * @param state shared or hoisted [ShelfStateStore]
 * @return remembered [ParchmentCarouselController]
 */
@Composable
public fun rememberParchmentCarouselController(state: ShelfStateStore): ParchmentCarouselController {
    val controller = remember(state) { ParchmentCarouselController(state) }
    return controller
}

private fun createCarousel(context: Context): MaskedCarouselView<Adapter> = MaskedCarouselView(context)

private fun applyCarouselStyle(
    carousel: MaskedCarouselView<Adapter>,
    style: CarouselStyle,
) {
    style.apply(carousel)
}

private fun releaseCarousel(carousel: MaskedCarouselView<Adapter>) {
    carousel.isHardwareShaderMaskingEnabled = false
    carousel.isVertical = false
    carousel.isCircularScroll = false
    carousel.itemMaskParallaxFactor = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR
    carousel.isTapToFocusEnabled = false
    releaseCollection(carousel)
}
