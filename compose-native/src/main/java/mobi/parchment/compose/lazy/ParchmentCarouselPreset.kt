// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import mobi.parchment.engine.CarouselEngine

/**
 * Material 3 carousel sizing preset controlling focal slot count, preview peek arrangement, and
 * masking geometry in [LazyParchmentCarousel].
 *
 * @param enginePreset corresponding sizing policy in the shared carousel engine
 */
@Immutable
public enum class ParchmentCarouselPreset(
    @JvmField internal val enginePreset: CarouselEngine.Preset,
) {
    /** Single full-extent hero card paired with a trailing preview peek card. */
    HERO(CarouselEngine.Preset.HERO),

    /** Multiple equal-extent focal cards paired with a trailing preview peek card. */
    MULTI_BROWSE(CarouselEngine.Preset.MULTI_BROWSE),

    /** Single centered hero card flanked by symmetric leading and trailing preview peeks. */
    CENTERED_HERO(CarouselEngine.Preset.CENTERED_HERO),

    /** Unmasked fixed-extent cards flowing continuously across the viewport. */
    UNCONTAINED(CarouselEngine.Preset.UNCONTAINED),

    /** Full-viewport single-card paging arrangement. */
    FULL_SCREEN(CarouselEngine.Preset.FULL_SCREEN),
}
