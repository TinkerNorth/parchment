// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ShelfStateStore

/**
 * Converts `Dp` carousel dimensions and styling options into a pixel-based [CarouselStyle] using
 * this [Density].
 *
 * @param preset carousel sizing preset
 * @param preferredCardWidth finite positive preferred card width in `Dp`
 * @param cornerRadius finite nonnegative corner mask radius in `Dp`
 * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
 * @param isVertical whether the carousel scrolls vertically instead of horizontally
 * @param isCircular whether the carousel wraps infinitely at both ends
 * @param itemMaskParallaxFactor normalized content alignment factor in `[0f, 1f]` inside clipped windows
 * @param tapToFocus whether tapping a cropped non-focal preview card smoothly scrolls it into focus
 * @param focalSnap whether drag releases and flings snap to reachable focal offsets
 * @return immutable pixel-based [CarouselStyle]
 */
@Suppress("LongParameterList")
public fun Density.carouselStyle(
    preset: MaskedCarouselView.Preset,
    preferredCardWidth: Dp,
    cornerRadius: Dp = 0.dp,
    hardwareShaderMasking: Boolean = true,
    isVertical: Boolean = false,
    isCircular: Boolean = false,
    itemMaskParallaxFactor: Float = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
    tapToFocus: Boolean = false,
    focalSnap: Boolean = false,
): CarouselStyle {
    require(preferredCardWidth.value.isFinite() && preferredCardWidth.value > 0f) {
        "Preferred card width must be finite and positive"
    }
    require(cornerRadius.value.isFinite() && cornerRadius.value >= 0f) {
        "Corner radius must be finite and nonnegative"
    }
    val preferredCardWidthPx = maxOf(1, preferredCardWidth.roundToPx())
    val cornerRadiusPx = cornerRadius.toPx()
    return CarouselStyle(
        preset = preset,
        preferredCardWidthPx = preferredCardWidthPx,
        cornerRadiusPx = cornerRadiusPx,
        hardwareShaderMasking = hardwareShaderMasking,
        isVertical = isVertical,
        isCircular = isCircular,
        itemMaskParallaxFactor = itemMaskParallaxFactor,
        tapToFocus = tapToFocus,
        focalSnap = focalSnap,
    )
}

/**
 * Binary-compatibility overload forwarding precompiled 4-parameter callers to [carouselStyle].
 *
 * @param preset carousel sizing preset
 * @param preferredCardWidth finite positive preferred card width in `Dp`
 * @param cornerRadius finite nonnegative corner mask radius in `Dp`
 * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
 * @return immutable pixel-based [CarouselStyle]
 */
@Deprecated(
    message = "Binary compatibility overload for callers compiled before carousel extensions were added.",
    level = DeprecationLevel.HIDDEN,
)
public fun Density.carouselStyle(
    preset: MaskedCarouselView.Preset,
    preferredCardWidth: Dp,
    cornerRadius: Dp = 0.dp,
    hardwareShaderMasking: Boolean = true,
): CarouselStyle =
    carouselStyle(
        preset = preset,
        preferredCardWidth = preferredCardWidth,
        cornerRadius = cornerRadius,
        hardwareShaderMasking = hardwareShaderMasking,
        isVertical = false,
        isCircular = false,
        itemMaskParallaxFactor = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
        tapToFocus = false,
        focalSnap = false,
    )

/**
 * Remembers a [CarouselStyle] converted from `Dp` dimensions and styling options with [LocalDensity].
 *
 * @param preset carousel sizing preset
 * @param preferredCardWidth finite positive preferred card width in `Dp`
 * @param cornerRadius finite nonnegative corner mask radius in `Dp`
 * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
 * @param isVertical whether the carousel scrolls vertically instead of horizontally
 * @param isCircular whether the carousel wraps infinitely at both ends
 * @param itemMaskParallaxFactor normalized content alignment factor in `[0f, 1f]` inside clipped windows
 * @param tapToFocus whether tapping a cropped non-focal preview card smoothly scrolls it into focus
 * @param focalSnap whether drag releases and flings snap to reachable focal offsets
 * @return remembered pixel-based [CarouselStyle]
 */
@Composable
public fun rememberCarouselStyle(
    preset: MaskedCarouselView.Preset,
    preferredCardWidth: Dp,
    cornerRadius: Dp = 0.dp,
    hardwareShaderMasking: Boolean = true,
    isVertical: Boolean = false,
    isCircular: Boolean = false,
    itemMaskParallaxFactor: Float = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
    tapToFocus: Boolean = false,
    focalSnap: Boolean = false,
): CarouselStyle {
    val density = LocalDensity.current
    return remember(
        density,
        preset,
        preferredCardWidth,
        cornerRadius,
        hardwareShaderMasking,
        isVertical,
        isCircular,
        itemMaskParallaxFactor,
        tapToFocus,
        focalSnap,
    ) {
        density.carouselStyle(
            preset = preset,
            preferredCardWidth = preferredCardWidth,
            cornerRadius = cornerRadius,
            hardwareShaderMasking = hardwareShaderMasking,
            isVertical = isVertical,
            isCircular = isCircular,
            itemMaskParallaxFactor = itemMaskParallaxFactor,
            tapToFocus = tapToFocus,
            focalSnap = focalSnap,
        )
    }
}

/**
 * Binary-compatibility overload forwarding precompiled 4-parameter callers to [rememberCarouselStyle].
 *
 * @param preset carousel sizing preset
 * @param preferredCardWidth finite positive preferred card width in `Dp`
 * @param cornerRadius finite nonnegative corner mask radius in `Dp`
 * @param hardwareShaderMasking whether hardware shader masking is preferred when supported
 * @return remembered pixel-based [CarouselStyle]
 */
@Deprecated(
    message = "Binary compatibility overload for callers compiled before carousel extensions were added.",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun rememberCarouselStyle(
    preset: MaskedCarouselView.Preset,
    preferredCardWidth: Dp,
    cornerRadius: Dp = 0.dp,
    hardwareShaderMasking: Boolean = true,
): CarouselStyle =
    rememberCarouselStyle(
        preset = preset,
        preferredCardWidth = preferredCardWidth,
        cornerRadius = cornerRadius,
        hardwareShaderMasking = hardwareShaderMasking,
        isVertical = false,
        isCircular = false,
        itemMaskParallaxFactor = DEFAULT_CAROUSEL_MASK_PARALLAX_FACTOR,
        tapToFocus = false,
        focalSnap = false,
    )

/**
 * Hosts a Parchment [mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView] using a density-aware
 * [targetRowHeight] in `Dp` backed by [state].
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying views and optional aspect ratios
 * @param targetRowHeight positive finite target row height in `Dp`
 * @param state state store persisting the reading anchor
 * @param modifier layout modifier applied to the host
 */
@Composable
public fun ParchmentJustifiedGrid(
    gridId: Long,
    adapter: Adapter,
    targetRowHeight: Dp,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    val targetRowHeightPx = resolveTargetRowHeightPx(targetRowHeight)
    ParchmentJustifiedGrid(
        gridId = gridId,
        adapter = adapter,
        targetRowHeightPx = targetRowHeightPx,
        state = state,
        modifier = modifier,
    )
}

/**
 * Hosts a controller-managed Parchment [mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView] using
 * a density-aware [targetRowHeight] in `Dp`.
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying views and optional aspect ratios
 * @param targetRowHeight positive finite target row height in `Dp`
 * @param controller single-owner controller attached to the host
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item interaction and multi-selection callbacks
 */
@Composable
public fun ParchmentJustifiedGrid(
    gridId: Long,
    adapter: Adapter,
    targetRowHeight: Dp,
    controller: ParchmentJustifiedGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    val targetRowHeightPx = resolveTargetRowHeightPx(targetRowHeight)
    ParchmentJustifiedGrid(
        gridId = gridId,
        adapter = adapter,
        targetRowHeightPx = targetRowHeightPx,
        controller = controller,
        modifier = modifier,
        callbacks = callbacks,
    )
}

@Composable
private fun resolveTargetRowHeightPx(targetRowHeight: Dp): Int {
    require(targetRowHeight.value.isFinite() && targetRowHeight.value > 0f) {
        "Target row height must be finite and positive"
    }
    val density = LocalDensity.current
    return maxOf(1, with(density) { targetRowHeight.roundToPx() })
}
