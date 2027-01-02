// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import mobi.parchment.compose.internal.CollectionHost
import mobi.parchment.compose.internal.releaseCollection
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ShelfStateStore

private val carouselHost =
    CollectionHost<MaskedCarouselView<Adapter>, CarouselStyle, ParchmentCarouselController>(
        create = ::createCarousel,
        configure = ::applyCarouselStyle,
        release = ::releaseCarousel,
        resolveAxis = { carousel ->
            if (carousel.isVertical) View.SCROLL_AXIS_VERTICAL else View.SCROLL_AXIS_HORIZONTAL
        },
    )

/**
 * Hosts a Parchment [MaskedCarouselView] styled by [style] and backed by [state].
 *
 * @param carouselId stable state key for reading position restoration
 * @param adapter adapter supplying carousel item views
 * @param style immutable carousel preset, sizing, masking, orientation, circularity, tap-to-focus,
 * and focal-snap configuration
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
 * Hosts a controller-managed Parchment [MaskedCarouselView] styled by [style] with optional item
 * callbacks and same-axis nested scroll handoff.
 *
 * @param carouselId stable state key for reading position restoration
 * @param adapter adapter supplying carousel item views
 * @param style immutable carousel preset, sizing, masking, orientation, circularity, tap-to-focus,
 * and focal-snap configuration
 * @param controller single-owner controller attached to this carousel
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 * @param nestedScroll opt-in same-axis nested drag/fling sharing mode
 */
@Composable
public fun ParchmentCarousel(
    carouselId: Long,
    adapter: Adapter,
    style: CarouselStyle,
    controller: ParchmentCarouselController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    nestedScroll: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
) {
    carouselHost.Content(carouselId, adapter, controller, style, modifier, callbacks, nestedScroll)
}

/**
 * Single-owner controller for [ParchmentCarousel] exposing snapshot-backed hardware shader masking
 * status and focal item tracking.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentCarouselController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var hardwareShaderMaskingActiveState: Boolean by mutableStateOf(false)
    private var currentFocalPositionState: Int by mutableIntStateOf(AbstractAdapterView.INVALID_POSITION)

    /** Snapshot-backed status indicating whether the attached carousel uses hardware shader masking. */
    public val isHardwareShaderMaskingActive: Boolean
        get() = hardwareShaderMaskingActiveState

    /**
     * Snapshot-backed adapter position currently closest to the attached carousel's resting focal
     * slot, or [AbstractAdapterView.INVALID_POSITION] (`-1`) when empty or detached.
     */
    public val currentFocalPosition: Int
        get() = currentFocalPositionState

    /**
     * Returns the focal scroll offset in pixels that places [position] in its resting focal slot,
     * or `0L` while detached or unmeasured.
     *
     * @param position target adapter position
     * @return focal scroll offset in pixels, or `0L` when detached or unmeasured
     */
    public fun focalOffsetForPosition(position: Int): Long =
        (attachedView as? MaskedCarouselView<*>)?.focalOffsetForPosition(position) ?: 0L

    override fun syncViewState(view: AbstractAdapterView<*, *>) {
        val carousel = view as? MaskedCarouselView<*> ?: return
        hardwareShaderMaskingActiveState = carousel.isHardwareShaderMaskingActive
        currentFocalPositionState = carousel.currentFocalPosition
    }

    override fun clearViewState() {
        hardwareShaderMaskingActiveState = false
        currentFocalPositionState = AbstractAdapterView.INVALID_POSITION
    }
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

private fun createCarousel(context: Context): MaskedCarouselView<Adapter> =
    MaskedCarouselView<Adapter>(context).apply {
        isSaveEnabled = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

private fun applyCarouselStyle(
    carousel: MaskedCarouselView<Adapter>,
    style: CarouselStyle,
) {
    carousel.preset = style.preset
    carousel.preferredCardWidth = style.preferredCardWidthPx
    carousel.cardCornerRadius = style.cornerRadiusPx
    carousel.isHardwareShaderMaskingEnabled = style.hardwareShaderMasking
    carousel.isVertical = style.isVertical
    carousel.isCircularScroll = style.isCircular
    carousel.itemMaskParallaxFactor = style.itemMaskParallaxFactor
    carousel.isTapToFocusEnabled = style.tapToFocus
    carousel.isFocalSnapEnabled = style.focalSnap
}

private fun releaseCarousel(carousel: MaskedCarouselView<Adapter>) {
    carousel.isHardwareShaderMaskingEnabled = false
    carousel.isVertical = false
    carousel.isCircularScroll = false
    carousel.itemMaskParallaxFactor = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR
    carousel.isTapToFocusEnabled = false
    carousel.isFocalSnapEnabled = false
    releaseCollection(carousel)
}
