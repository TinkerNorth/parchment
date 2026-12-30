// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Immutable
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.showcase.domain.stages.PhotoCarouselPreset

internal const val PHOTO_CAROUSEL_CARD_DP: Int = 224
internal const val PHOTO_CAROUSEL_HEIGHT_DP: Int = 248
internal const val PHOTO_CORNER_DP: Int = 16
internal const val PHOTO_CAROUSEL_PARALLAX: Float = 0.5f

@Immutable
internal data class PhotoCarouselConfig(
    val preset: PhotoCarouselPreset = PhotoCarouselPreset.CENTERED_HERO,
    val autoPlayEnabled: Boolean = false,
    val vertical: Boolean = false,
    val circular: Boolean = false,
    val indicatorStyle: ParchmentIndicatorStyle = ParchmentIndicatorStyle.SCROLLING_DOTS,
) {
    fun toggleAutoPlay(): PhotoCarouselConfig {
        val nextAutoPlay = !autoPlayEnabled
        val nextIndicator =
            if (nextAutoPlay) {
                ParchmentIndicatorStyle.SEGMENTED_BAR
            } else {
                ParchmentIndicatorStyle.SCROLLING_DOTS
            }
        return copy(autoPlayEnabled = nextAutoPlay, indicatorStyle = nextIndicator)
    }

    fun cycleIndicatorStyle(): PhotoCarouselConfig {
        val nextIndicator =
            when (indicatorStyle) {
                ParchmentIndicatorStyle.WORM -> ParchmentIndicatorStyle.EXPANDING_PILL
                ParchmentIndicatorStyle.EXPANDING_PILL -> ParchmentIndicatorStyle.SCROLLING_DOTS
                ParchmentIndicatorStyle.SCROLLING_DOTS -> ParchmentIndicatorStyle.SEGMENTED_BAR
                ParchmentIndicatorStyle.SEGMENTED_BAR -> ParchmentIndicatorStyle.WORM
            }
        return copy(indicatorStyle = nextIndicator)
    }
}
