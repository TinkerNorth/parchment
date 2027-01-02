// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's Material 3 CarouselGeometry.java,
 * CarouselWindow.java inner mask parallax, CarouselIndicatorView.java,
 * and CarouselAutoPlayController.java.
 *
 * Zero DOM dependencies.
 */

export {
    CAROUSEL_PRESETS,
    CAROUSEL_PRESET_META,
    INDICATOR_STYLES,
    INDICATOR_STYLE_META,
    floorDiv,
    floorMod,
} from "./carousel/presets.mjs";
export { createCarouselGeometry } from "./carousel/geometry.mjs";
export { computeIndicatorDrawModel, computeScrollingDotEdgeScale } from "./carousel/indicator.mjs";
export { createAutoPlayState, stepAutoPlay } from "./carousel/autoplay.mjs";
