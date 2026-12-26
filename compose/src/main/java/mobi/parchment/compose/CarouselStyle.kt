// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.Adapter
import androidx.compose.runtime.Immutable
import mobi.parchment.widget.adapterview.MaskedCarouselView

@Immutable
public data class CarouselStyle(
    public val preset: MaskedCarouselView.Preset,
    public val preferredCardWidthPx: Int,
    public val cornerRadiusPx: Float = 0f,
    public val hardwareShaderMasking: Boolean = true,
) {
    init {
        require(preferredCardWidthPx > 0) { "Preferred card width must be positive" }
        require(cornerRadiusPx.isFinite() && cornerRadiusPx >= 0f) { "Corner radius must be finite and nonnegative" }
    }

    internal fun apply(carousel: MaskedCarouselView<Adapter>) {
        carousel.preset = preset
        carousel.preferredCardWidth = preferredCardWidthPx
        carousel.cardCornerRadius = cornerRadiusPx
        carousel.isHardwareShaderMaskingEnabled = hardwareShaderMasking
    }
}
