// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Material 3 carousel preset metadata, indicator style metadata, and
 * Java-compatible floor division / modulo helpers.
 */

import { normalizeZero } from "../math-utils.mjs";

export const CAROUSEL_PRESETS = Object.freeze([
    "hero",
    "multiBrowse",
    "centeredHero",
    "uncontained",
    "fullScreen",
]);

export const INDICATOR_STYLES = Object.freeze(["worm", "pill", "dots", "segmented"]);

export const CAROUSEL_PRESET_META = Object.freeze({
    hero: Object.freeze({
        id: "hero",
        label: "Hero",
        javaEnum: "MaskedCarouselView.Preset.HERO",
        summary: "One dominant hero card alongside a cropped trailing preview.",
    }),
    multiBrowse: Object.freeze({
        id: "multiBrowse",
        label: "Multi-Browse",
        javaEnum: "MaskedCarouselView.Preset.MULTI_BROWSE",
        summary: "Multiple large cards sized near preferredCardPx with a trailing preview.",
    }),
    centeredHero: Object.freeze({
        id: "centeredHero",
        label: "Centered Hero",
        javaEnum: "MaskedCarouselView.Preset.CENTERED_HERO",
        summary: "Centered focal hero framed symmetrically by leading and trailing preview cards.",
    }),
    uncontained: Object.freeze({
        id: "uncontained",
        label: "Uncontained",
        javaEnum: "MaskedCarouselView.Preset.UNCONTAINED",
        summary: "Uniform preferred-width cards flowing naturally past the viewport edge.",
    }),
    fullScreen: Object.freeze({
        id: "fullScreen",
        label: "Full Screen",
        javaEnum: "MaskedCarouselView.Preset.FULL_SCREEN",
        summary: "Single 100% viewport main-axis card with optional inter-card spacing.",
    }),
});

export const INDICATOR_STYLE_META = Object.freeze({
    worm: Object.freeze({
        id: "worm",
        label: "Worm",
        javaEnum: "CarouselIndicatorView.Style.WORM",
    }),
    pill: Object.freeze({
        id: "pill",
        label: "Expanding Pill",
        javaEnum: "CarouselIndicatorView.Style.EXPANDING_PILL",
    }),
    dots: Object.freeze({
        id: "dots",
        label: "Scrolling Dots",
        javaEnum: "CarouselIndicatorView.Style.SCROLLING_DOTS",
    }),
    segmented: Object.freeze({
        id: "segmented",
        label: "Segmented Bar",
        javaEnum: "CarouselIndicatorView.Style.SEGMENTED_BAR",
    }),
});

export function floorDiv(x, y) {
    return Math.floor(x / y);
}

export function floorMod(x, y) {
    const r = x % y;
    const mod = r < 0 ? r + y : r;
    return normalizeZero(mod);
}
