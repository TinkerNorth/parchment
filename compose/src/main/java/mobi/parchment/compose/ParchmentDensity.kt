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
 * Converts `Dp` carousel dimensions into a pixel-based [CarouselStyle] using this [Density].
 */
public fun Density.carouselStyle(
    preset: MaskedCarouselView.Preset,
    preferredCardWidth: Dp,
    cornerRadius: Dp = 0.dp,
    hardwareShaderMasking: Boolean = true,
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
    )
}

/**
 * Remembers a [CarouselStyle] converted from `Dp` dimensions with [LocalDensity].
 */
@Composable
public fun rememberCarouselStyle(
    preset: MaskedCarouselView.Preset,
    preferredCardWidth: Dp,
    cornerRadius: Dp = 0.dp,
    hardwareShaderMasking: Boolean = true,
): CarouselStyle {
    val density = LocalDensity.current
    return remember(density, preset, preferredCardWidth, cornerRadius, hardwareShaderMasking) {
        density.carouselStyle(
            preset = preset,
            preferredCardWidth = preferredCardWidth,
            cornerRadius = cornerRadius,
            hardwareShaderMasking = hardwareShaderMasking,
        )
    }
}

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
