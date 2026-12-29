// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's Material 3 CarouselGeometry.java,
 * CarouselWindow.java inner mask parallax, CarouselIndicatorView.java,
 * and CarouselAutoPlayController.java.
 *
 * Zero DOM dependencies.
 */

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

const DEFAULT_PREVIEW_PX = 48;
const DEFAULT_DOT_DIAMETER_PX = 8;
const DEFAULT_DOT_SPACING_PX = 8;
const DEFAULT_PILL_WIDTH_MULTIPLIER = 2.5;
const SEGMENT_DEFAULT_WIDTH_MULTIPLIER = 3;
const MIN_VISIBLE_DOTS = 5;
const MAX_VISIBLE_DOTS = 9;
const DEFAULT_MAX_VISIBLE_DOTS = 7;

function normalizeZero(value) {
    return value === 0 ? 0 : value;
}

function clampUnit(value) {
    if (!Number.isFinite(value) || value <= 0) {
        return 0;
    }
    return value >= 1 ? 1 : value;
}

export function floorDiv(x, y) {
    return Math.floor(x / y);
}

export function floorMod(x, y) {
    const r = x % y;
    const mod = r < 0 ? r + y : r;
    return normalizeZero(mod);
}

/**
 * Creates a Material 3 carousel geometry solver matching CarouselGeometry.java
 * and CarouselWindow.java inner mask parallax.
 */
export function createCarouselGeometry({
    preset = "hero",
    viewportExtentPx,
    preferredCardPx = 180,
    previewPx = DEFAULT_PREVIEW_PX,
    spacingPx = 12,
    itemCount = 0,
    circular = false,
} = {}) {
    if (!CAROUSEL_PRESETS.includes(preset)) {
        throw new RangeError(`Unknown carousel preset: ${preset}`);
    }

    const width = Math.max(0, Number.isFinite(viewportExtentPx) ? Math.trunc(viewportExtentPx) : 0);
    const count = Math.max(0, Number.isFinite(itemCount) ? Math.trunc(itemCount) : 0);
    const rawSpacing = Number.isFinite(spacingPx) ? Math.trunc(spacingPx) : 0;
    const gap = count < 2 ? 0 : Math.min(Math.max(0, rawSpacing), Math.max(0, width - 2));
    const safePreferred = Math.max(
        1,
        Number.isFinite(preferredCardPx) ? Math.trunc(preferredCardPx) : 180,
    );
    const safePreview = Math.max(0, Number.isFinite(previewPx) ? Math.trunc(previewPx) : 0);

    let large = 0;
    let fullWidth = 0;
    let peek = 0;
    let margin = 0;
    let symmetricPreviews = false;
    let circularActive = false;

    if (preset === "fullScreen") {
        if (count > 0 && width > 0) {
            large = 1;
            fullWidth = width;
        }
        circularActive = Boolean(circular) && count > 1 && fullWidth > 0 && fullWidth + gap > 0;
    } else if (preset === "uncontained") {
        if (count > 0 && width > 0) {
            fullWidth = Math.min(width, safePreferred);
            const st = fullWidth + gap;
            const visibleFull = st > 0 ? Math.max(1, Math.trunc((width + gap) / st)) : 1;
            large = Math.min(count, visibleFull);
        }
        circularActive = Boolean(circular) && count > 1 && fullWidth > 0 && fullWidth + gap > 0;
    } else if (preset === "centeredHero") {
        if (count === 0 || width === 0) {
            large = 0;
            fullWidth = 0;
            peek = 0;
            margin = 0;
            symmetricPreviews = false;
        } else if (count === 1) {
            large = 1;
            fullWidth = width;
            peek = 0;
            margin = 0;
            symmetricPreviews = false;
        } else if (count === 2) {
            large = 1;
            symmetricPreviews = false;
            const requestedPeek = Math.min(
                safePreview,
                Math.min(Math.trunc(width / 3), Math.max(0, width - gap - 1)),
            );
            fullWidth = width - requestedPeek - gap;
            const remainder = width - (fullWidth + gap);
            peek = Math.min(remainder, Math.min(safePreview, fullWidth));
            margin = Math.trunc((remainder - peek) / 2);
        } else {
            large = 1;
            const twoGaps = 2 * gap;
            const maxSymPeek = width > twoGaps + 1 ? Math.trunc((width - twoGaps - 1) / 2) : 0;
            const requestedPeek = Math.min(
                safePreview,
                Math.min(Math.trunc(width / 4), maxSymPeek),
            );
            const availForHero = width - 2 * requestedPeek - twoGaps;
            if (availForHero >= 1) {
                fullWidth = availForHero;
                peek = Math.min(requestedPeek, fullWidth);
                const occupied = fullWidth + 2 * peek + twoGaps;
                margin = Math.max(0, Math.trunc((width - occupied) / 2));
                symmetricPreviews = peek > 0;
            } else {
                fullWidth = Math.max(1, width);
                peek = 0;
                margin = 0;
                symmetricPreviews = false;
            }
        }
        circularActive = Boolean(circular) && count > 1 && fullWidth > 0 && fullWidth + gap > 0;
    } else {
        // hero and multiBrowse
        const multi = preset === "multiBrowse";
        const maxPeek = multi ? Math.min(safePreview, safePreferred - 1) : safePreview;
        const requestedPeek = Math.min(
            maxPeek,
            Math.min(Math.trunc(width / 3), Math.max(0, width - gap - 1)),
        );
        const lanes = multi ? Math.trunc((width - requestedPeek) / (safePreferred + gap)) : 1;
        large = Math.min(count, Math.max(1, lanes));
        if (large === 0 || width === 0) {
            fullWidth = 0;
            peek = 0;
            margin = 0;
        } else if (large === count) {
            const space = width - (large - 1) * gap;
            fullWidth = Math.trunc(space / large);
            margin = Math.trunc((space % large) / 2);
            peek = 0;
        } else {
            fullWidth = Math.trunc((width - requestedPeek - large * gap) / large);
            const remainder = width - large * (fullWidth + gap);
            peek = Math.min(remainder, Math.min(maxPeek, fullWidth));
            margin = Math.trunc((remainder - peek) / 2);
        }
        circularActive = Boolean(circular) && count > large && fullWidth > 0 && fullWidth + gap > 0;
    }

    const step = fullWidth + gap;
    const isUncontainedFlow = preset === "uncontained" || preset === "fullScreen";
    const cycleLength = count <= 0 ? 0 : count * step;

    let maxScroll = 0;
    if (count > 0 && width > 0 && fullWidth > 0) {
        if (circularActive) {
            maxScroll = cycleLength;
        } else if (preset === "uncontained") {
            const total = count * fullWidth + (count - 1) * gap;
            maxScroll = Math.max(0, total - width);
        } else {
            maxScroll = (count - large) * step;
        }
    }

    function clampScroll(scrollPx) {
        const s = Number.isFinite(scrollPx) ? scrollPx : 0;
        if (circularActive) {
            return s;
        }
        return Math.max(0, Math.min(maxScroll, s));
    }

    function finiteFrame(bounded) {
        if (step === 0 || count <= large) {
            return 0;
        }
        return Math.min(count - large - 1, Math.floor(bounded / step));
    }

    function circularRestingEdge(slot, frame, end) {
        const local = slot - frame;
        if (preset === "centeredHero" && symmetricPreviews) {
            const occupiedEnd = margin + fullWidth + 2 * peek + 2 * gap;
            if (local < -1) return margin;
            if (local === -1) return margin + (end ? peek : 0);
            if (local === 0) {
                const start = margin + peek + gap;
                return start + (end ? fullWidth : 0);
            }
            if (local === 1) {
                const start = occupiedEnd - peek;
                return start + (end ? peek : 0);
            }
            return occupiedEnd;
        }
        const occupiedEnd = margin + large * step + peek;
        if (local < 0) return margin;
        if (local < large) {
            const start = margin + local * step;
            return start + (end ? fullWidth : 0);
        }
        if (local === large && !end) return occupiedEnd - peek;
        return occupiedEnd;
    }

    function finiteRestingEdge(position, frame, end) {
        if (count === large) {
            return margin + position * step + (end ? fullWidth : 0);
        }
        if (preset === "centeredHero" && symmetricPreviews) {
            const occupiedEnd = margin + fullWidth + 2 * peek + 2 * gap;
            const local = position - frame;
            if (frame === 0) {
                if (local < 0) return margin;
                if (local === 0) return margin + (end ? fullWidth : 0);
                if (local === 1) {
                    const start = margin + fullWidth + gap;
                    return start + (end ? peek : 0);
                }
                if (local === 2) {
                    const start = occupiedEnd - peek;
                    return start + (end ? peek : 0);
                }
                return occupiedEnd;
            }
            if (frame === count - 1) {
                if (local < -2) return margin;
                if (local === -2) return margin + (end ? peek : 0);
                if (local === -1) {
                    const start = margin + peek + gap;
                    return start + (end ? peek : 0);
                }
                if (local === 0) {
                    const start = margin + 2 * peek + 2 * gap;
                    return start + (end ? fullWidth : 0);
                }
                return occupiedEnd;
            }
            if (local < -1) return margin;
            if (local === -1) return margin + (end ? peek : 0);
            if (local === 0) {
                const start = margin + peek + gap;
                return start + (end ? fullWidth : 0);
            }
            if (local === 1) {
                const start = occupiedEnd - peek;
                return start + (end ? peek : 0);
            }
            return occupiedEnd;
        }

        const local = position - frame;
        const last = frame === count - large;
        if (last && local === -1) return margin + (end ? peek : 0);
        if (local < 0) return margin;
        if (local < large) {
            const start = margin + (last ? peek + gap : 0) + local * step;
            return start + (end ? fullWidth : 0);
        }
        const occupiedEnd = margin + large * step + peek;
        if (!last && local === large && !end) return occupiedEnd - peek;
        return occupiedEnd;
    }

    function edgeForSlot(slot, scrollPx, end) {
        if (count === 0 || width === 0 || fullWidth === 0) {
            return 0;
        }
        if (isUncontainedFlow) {
            const s = circularActive ? scrollPx : clampScroll(scrollPx);
            const rawStart = slot * step - s;
            const rawEnd = rawStart + fullWidth;
            if (rawEnd <= 0) {
                return 0;
            }
            if (rawStart >= width) {
                return width;
            }
            return normalizeZero(end ? rawEnd : rawStart);
        }
        if (circularActive) {
            const frame = floorDiv(scrollPx, step);
            const fraction = scrollPx - frame * step;
            const from = circularRestingEdge(slot, frame, end);
            if (fraction === 0 || step === 0) {
                return normalizeZero(from);
            }
            const to = circularRestingEdge(slot, frame + 1, end);
            return normalizeZero(from + ((to - from) * fraction) / step);
        }
        const bounded = clampScroll(scrollPx);
        const frame = finiteFrame(bounded);
        const from = finiteRestingEdge(slot, frame, end);
        if (count === large || step === 0) {
            return normalizeZero(from);
        }
        const fraction = bounded - frame * step;
        if (fraction === 0) {
            return normalizeZero(from);
        }
        const to = finiteRestingEdge(slot, frame + 1, end);
        return normalizeZero(from + ((to - from) * fraction) / step);
    }

    function exposedInViewport(startPx, endPx) {
        if (endPx <= startPx || width <= 0) {
            return 0;
        }
        if (isUncontainedFlow) {
            const clippedStart = Math.max(0, startPx);
            const clippedEnd = Math.min(width, endPx);
            return Math.max(0, clippedEnd - clippedStart);
        }
        return Math.max(0, Math.min(fullWidth, endPx - startPx));
    }

    function computeMaskFraction(exposedPx) {
        if (fullWidth <= 0 || exposedPx <= 0) {
            return 0;
        }
        if (exposedPx >= fullWidth) {
            return 1;
        }
        return exposedPx / fullWidth;
    }

    function computeFocalFraction(exposedPx) {
        if (fullWidth <= 0 || exposedPx <= 0) {
            return 0;
        }
        if (exposedPx >= fullWidth) {
            return 1;
        }
        if (isUncontainedFlow || peek <= 0 || peek >= fullWidth) {
            return computeMaskFraction(exposedPx);
        }
        if (exposedPx <= peek) {
            return 0;
        }
        return (exposedPx - peek) / (fullWidth - peek);
    }

    function adapterPosition(slot) {
        if (count <= 0) {
            return 0;
        }
        return circularActive ? floorMod(slot, count) : Math.max(0, Math.min(count - 1, slot));
    }

    function focalScroll(position) {
        if (count === 0 || step === 0) {
            return 0;
        }
        const pos = Math.trunc(position);
        if (circularActive) {
            return floorMod(pos, count) * step;
        }
        return clampScroll(pos * step);
    }

    function maxFocalIndex() {
        if (count <= 1 || step <= 0) {
            return 0;
        }
        if (circularActive) {
            return count - 1;
        }
        if (maxScroll <= 0) {
            return 0;
        }
        return Math.min(count - 1, Math.trunc((maxScroll - 1) / step) + 1);
    }

    function focalPosition(scrollPx) {
        if (count <= 0) {
            return -1;
        }
        if (count === 1 || step <= 0) {
            return 0;
        }
        const s = Number.isFinite(scrollPx) ? scrollPx : 0;
        if (circularActive) {
            const mod = floorMod(s, cycleLength);
            const nearest = Math.floor((mod + step * 0.5) / step);
            return floorMod(nearest, count);
        }
        const bounded = clampScroll(s);
        if (maxScroll <= 0) {
            return 0;
        }
        const maxIdx = maxFocalIndex();
        const lowerIdx = Math.min(maxIdx, Math.floor(bounded / step));
        const upperIdx = Math.min(maxIdx, lowerIdx + 1);
        const lowerScroll = focalScroll(lowerIdx);
        const upperScroll = focalScroll(upperIdx);
        const distLower = bounded - lowerScroll;
        const distUpper = upperScroll - bounded;
        return distUpper <= distLower ? upperIdx : lowerIdx;
    }

    function firstVirtual(scrollPx) {
        if (count === 0 || width === 0 || fullWidth === 0 || step <= 0) {
            return 0;
        }
        const s = Number.isFinite(scrollPx) ? scrollPx : 0;
        if (isUncontainedFlow) {
            const clamped = circularActive ? s : clampScroll(s);
            const first = floorDiv(Math.floor(clamped) - fullWidth, step) + 1;
            return circularActive ? first : Math.max(0, Math.min(count, first));
        }
        if (circularActive) {
            const frame = floorDiv(s, step);
            return symmetricPreviews ? frame - 1 : frame;
        }
        if (count <= large) {
            return 0;
        }
        const frame = finiteFrame(clampScroll(s));
        return symmetricPreviews ? Math.max(0, frame - 1) : frame;
    }

    function endVirtualExclusive(scrollPx) {
        if (count === 0 || width === 0 || fullWidth === 0 || step <= 0) {
            return 0;
        }
        const s = Number.isFinite(scrollPx) ? scrollPx : 0;
        if (isUncontainedFlow) {
            const clamped = circularActive ? s : clampScroll(s);
            const endEx = floorDiv(Math.ceil(clamped) + width - 1, step) + 1;
            if (circularActive) {
                return endEx;
            }
            const first = firstVirtual(s);
            return Math.max(first, Math.min(count, endEx));
        }
        if (circularActive) {
            const frame = floorDiv(s, step);
            return symmetricPreviews ? frame + 3 : frame + large + 2;
        }
        if (count <= large) {
            return count;
        }
        const frame = finiteFrame(clampScroll(s));
        return symmetricPreviews ? Math.min(count, frame + 3) : Math.min(count, frame + large + 2);
    }

    function evaluateSlot(slot, scrollPx, maskParallaxFactor = 0.5, rtl = false) {
        const s = Number.isFinite(scrollPx) ? scrollPx : 0;
        const startPx = edgeForSlot(slot, s, false);
        const endPx = edgeForSlot(slot, s, true);
        const exposedPx = exposedInViewport(startPx, endPx);
        const maskFraction = computeMaskFraction(exposedPx);
        const focalFraction = computeFocalFraction(exposedPx);
        const windowExtent = Math.max(0, endPx - startPx);
        const excess = Math.max(0, fullWidth - windowExtent);
        const factor = clampUnit(maskParallaxFactor);
        const effectiveFactor = rtl ? 1 - factor : factor;
        const innerOffsetPx = excess > 0 ? normalizeZero(-excess * effectiveFactor) : 0;
        const visible = endPx > startPx && exposedPx > 0;

        return {
            slot,
            adapterIndex: adapterPosition(slot),
            startPx,
            endPx,
            exposedPx,
            fullPx: fullWidth,
            maskFraction,
            focalFraction,
            innerOffsetPx,
            visible,
        };
    }

    function visibleSlots(scrollPx, maskParallaxFactor = 0.5, rtl = false) {
        const first = firstVirtual(scrollPx);
        const endEx = endVirtualExclusive(scrollPx);
        const slots = [];
        for (let slot = first; slot < endEx; slot++) {
            const evaluated = evaluateSlot(slot, scrollPx, maskParallaxFactor, rtl);
            if (evaluated.visible) {
                slots.push(evaluated);
            }
        }
        return slots;
    }

    function indicatorState(scrollPx) {
        if (count <= 0) {
            return { pageCount: 0, currentPage: 0, pageOffsetFraction: 0 };
        }
        if (count === 1 || step <= 0) {
            return { pageCount: count, currentPage: 0, pageOffsetFraction: 0 };
        }
        const s = Number.isFinite(scrollPx) ? scrollPx : 0;
        if (circularActive) {
            const mod = floorMod(s, cycleLength);
            const page = Math.min(count - 1, Math.floor(mod / step));
            const frac = clampUnit((mod - page * step) / step);
            return { pageCount: count, currentPage: page, pageOffsetFraction: frac };
        }
        if (maxScroll <= 0) {
            return { pageCount: count, currentPage: 0, pageOffsetFraction: 0 };
        }
        const bounded = clampScroll(s);
        const maxIdx = maxFocalIndex();
        if (bounded >= maxScroll) {
            return { pageCount: count, currentPage: maxIdx, pageOffsetFraction: 0 };
        }
        const page = Math.min(maxIdx, Math.floor(bounded / step));
        const lowerScroll = focalScroll(page);
        const upperScroll = focalScroll(Math.min(maxIdx, page + 1));
        const span = upperScroll - lowerScroll;
        const frac = span <= 0 ? 0 : clampUnit((bounded - lowerScroll) / span);
        return { pageCount: count, currentPage: page, pageOffsetFraction: frac };
    }

    return {
        preset,
        viewportExtentPx: width,
        itemCount: count,
        fullWidth,
        fullPx: fullWidth,
        largeCount: large,
        peekPx: peek,
        gapPx: gap,
        marginPx: margin,
        stepPx: step,
        circular: circularActive,
        symmetricPreviews,
        maxScroll,
        cycleLength,
        clampScroll,
        adapterPosition,
        focalScroll,
        focalPosition,
        maxFocalIndex,
        evaluateSlot,
        visibleSlots,
        indicatorState,
    };
}

// ---------------------------------------------------------------------------
// CarouselIndicatorView.java exact 1:1 port
// ---------------------------------------------------------------------------

/**
 * Progressive edge scale-down function from CarouselIndicatorView.edgeScale:
 * `<= -0.5 -> 0`, `0 -> 0.45`, `1 -> 0.75`, `>= 1.5 -> 1.0`.
 */
export function computeScrollingDotEdgeScale(edgeDist) {
    if (!Number.isFinite(edgeDist) || edgeDist <= -0.5) {
        return 0;
    }
    if (edgeDist < 0) {
        return ((edgeDist + 0.5) / 0.5) * 0.45;
    }
    if (edgeDist < 1) {
        return 0.45 + edgeDist * 0.3;
    }
    if (edgeDist < 1.5) {
        return 0.75 + ((edgeDist - 1) / 0.5) * 0.25;
    }
    return 1;
}

/**
 * Computes the indicator draw model for worm, pill, dots (O(1) sliding window),
 * or segmented bar matching CarouselIndicatorView.java.
 */
export function computeIndicatorDrawModel({
    style = "worm",
    pageCount = 0,
    currentPage = 0,
    pageOffsetFraction = 0,
    segmentProgress = 0,
    circular = false,
    maxVisibleDots = DEFAULT_MAX_VISIBLE_DOTS,
    dotDiameterPx = DEFAULT_DOT_DIAMETER_PX,
    dotSpacingPx = DEFAULT_DOT_SPACING_PX,
    pillWidthMultiplier = DEFAULT_PILL_WIDTH_MULTIPLIER,
    totalWidthPx = 0,
    rtl = false,
} = {}) {
    if (!INDICATOR_STYLES.includes(style)) {
        throw new RangeError(`Unknown indicator style: ${style}`);
    }
    const safeCount = Math.max(0, Number.isFinite(pageCount) ? Math.trunc(pageCount) : 0);
    const clampedMaxDots = Math.max(
        MIN_VISIBLE_DOTS,
        Math.min(MAX_VISIBLE_DOTS, Math.trunc(maxVisibleDots)),
    );
    const diameter = Number.isFinite(dotDiameterPx) && dotDiameterPx > 0 ? dotDiameterPx : 8;
    const spacing = Number.isFinite(dotSpacingPx) && dotSpacingPx >= 0 ? dotSpacingPx : 8;
    const pillMult =
        Number.isFinite(pillWidthMultiplier) && pillWidthMultiplier >= 1
            ? pillWidthMultiplier
            : DEFAULT_PILL_WIDTH_MULTIPLIER;

    if (safeCount === 0) {
        return {
            style,
            pageCount: 0,
            currentPage: 0,
            pageOffsetFraction: 0,
            circular: Boolean(circular),
            totalWidthPx: 0,
            drawnCount: 0,
            dots: [],
            pills: [],
            segments: [],
            worm: null,
        };
    }

    const rawPage = Number.isFinite(currentPage) ? Math.trunc(currentPage) : 0;
    const normalizedPage = circular
        ? floorMod(rawPage, safeCount)
        : Math.max(0, Math.min(safeCount - 1, rawPage));
    const clampedOffset = clampUnit(pageOffsetFraction);
    const normalizedOffset = !circular && normalizedPage >= safeCount - 1 ? 0 : clampedOffset;

    if (style === "worm") {
        const step = diameter + spacing;
        const desiredWidth = safeCount * diameter + Math.max(0, safeCount - 1) * spacing;
        const radius = diameter * 0.5;
        const dots = [];
        for (let i = 0; i < safeCount; i++) {
            const cx = rtl ? desiredWidth - radius - i * step : radius + i * step;
            dots.push({ index: i, cx, radius, scale: 1 });
        }

        const t = normalizedOffset;
        if (circular && safeCount > 1 && normalizedPage === safeCount - 1 && t > 0) {
            const lastCx = rtl
                ? desiredWidth - radius - (safeCount - 1) * step
                : radius + (safeCount - 1) * step;
            const firstCx = rtl ? desiredWidth - radius : radius;
            const rLast = radius * (1 - t);
            const rFirst = radius * t;
            const circles = [];
            if (rLast > 0) {
                circles.push({ index: safeCount - 1, cx: lastCx, radius: rLast });
            }
            if (rFirst > 0) {
                circles.push({ index: 0, cx: firstCx, radius: rFirst });
            }
            return {
                style,
                pageCount: safeCount,
                currentPage: normalizedPage,
                pageOffsetFraction: normalizedOffset,
                circular: true,
                totalWidthPx: desiredWidth,
                drawnCount: safeCount,
                dots,
                pills: [],
                segments: [],
                worm: {
                    splitWrap: true,
                    headT: t,
                    tailT: t,
                    startPx: null,
                    endPx: null,
                    widthPx: 0,
                    circles,
                },
            };
        }

        const effectiveT = safeCount > 1 && normalizedPage < safeCount - 1 ? t : 0;
        const headT = Math.min(1, effectiveT * 2);
        const tailT = Math.max(0, (effectiveT - 0.5) * 2);
        const wormStart = normalizedPage * step + tailT * step;
        const wormEnd = normalizedPage * step + diameter + headT * step;
        const left = rtl ? desiredWidth - wormEnd : wormStart;
        const right = rtl ? desiredWidth - wormStart : wormEnd;

        return {
            style,
            pageCount: safeCount,
            currentPage: normalizedPage,
            pageOffsetFraction: normalizedOffset,
            circular: Boolean(circular),
            totalWidthPx: desiredWidth,
            drawnCount: safeCount,
            dots,
            pills: [],
            segments: [],
            worm: {
                splitWrap: false,
                headT,
                tailT,
                startPx: normalizeZero(left),
                endPx: normalizeZero(right),
                widthPx: normalizeZero(right - left),
                circles: [],
            },
        };
    }

    if (style === "pill") {
        const pillWidth = diameter * pillMult;
        const extraWidth = pillWidth - diameter;
        const desiredWidth =
            (safeCount - 1) * diameter + pillWidth + Math.max(0, safeCount - 1) * spacing;
        const nextPage = circular
            ? (normalizedPage + 1) % safeCount
            : Math.min(safeCount - 1, normalizedPage + 1);
        const t =
            safeCount > 1 && (circular || normalizedPage < safeCount - 1) ? normalizedOffset : 0;

        const pills = [];
        let cursor = 0;
        for (let i = 0; i < safeCount; i++) {
            let weight = 0;
            if (safeCount === 1) {
                weight = 1;
            } else if (i === normalizedPage) {
                weight = 1 - t;
            } else if (i === nextPage && t > 0) {
                weight = t;
            }
            const widthPx = diameter + extraWidth * weight;
            const widthFactor = 1 + (pillMult - 1) * weight;
            const x = rtl ? desiredWidth - cursor - widthPx : cursor;
            pills.push({
                index: i,
                x: normalizeZero(x),
                widthPx,
                widthFactor,
                activeWeight: weight,
                colorMix: weight,
            });
            cursor += widthPx + spacing;
        }

        return {
            style,
            pageCount: safeCount,
            currentPage: normalizedPage,
            pageOffsetFraction: normalizedOffset,
            circular: Boolean(circular),
            totalWidthPx: desiredWidth,
            drawnCount: pills.length,
            dots: [],
            pills,
            segments: [],
            worm: null,
        };
    }

    if (style === "dots") {
        const vis = Math.min(safeCount, clampedMaxDots);
        const step = diameter + spacing;
        const baseRadius = diameter * 0.5;
        const desiredWidth = vis * diameter + Math.max(0, vis - 1) * spacing;
        const centerX = desiredWidth * 0.5;
        const continuousPos = normalizedPage + normalizedOffset;
        const dots = [];

        if (safeCount <= 1 || (!circular && safeCount <= clampedMaxDots)) {
            const half = (safeCount - 1) * 0.5;
            for (let i = 0; i < safeCount; i++) {
                const delta = i - half;
                const cx = rtl ? centerX - delta * step : centerX + delta * step;
                const activeWeight = Math.max(0, 1 - Math.abs(i - continuousPos));
                dots.push({
                    virtualIndex: i,
                    index: i,
                    cx: normalizeZero(cx),
                    radius: baseRadius,
                    scale: 1,
                    activeWeight,
                    colorMix: activeWeight,
                });
            }
        } else {
            const half = (vis - 1) * 0.5;
            let windowCenter;
            let hasMoreLeading;
            let hasMoreTrailing;
            if (circular) {
                windowCenter = continuousPos;
                hasMoreLeading = true;
                hasMoreTrailing = true;
            } else {
                const minCenter = half;
                const maxCenter = safeCount - 1 - half;
                windowCenter = Math.max(minCenter, Math.min(maxCenter, continuousPos));
                hasMoreLeading = windowCenter > minCenter + 0.001;
                hasMoreTrailing = windowCenter < maxCenter - 0.001;
            }

            let minV = Math.ceil(windowCenter - half - 0.5);
            let maxV = Math.floor(windowCenter + half + 0.5);
            if (!circular) {
                minV = Math.max(0, minV);
                maxV = Math.min(safeCount - 1, maxV);
            }

            for (let v = minV; v <= maxV; v++) {
                const delta = v - windowCenter;
                let scale = 1;
                if (delta < 0 && hasMoreLeading) {
                    scale = computeScrollingDotEdgeScale(half + delta);
                } else if (delta > 0 && hasMoreTrailing) {
                    scale = computeScrollingDotEdgeScale(half - delta);
                }
                if (scale <= 0) {
                    continue;
                }
                const cx = rtl ? centerX - delta * step : centerX + delta * step;
                const activeWeight = Math.max(0, 1 - Math.abs(v - continuousPos));
                const pageIndex = circular ? floorMod(v, safeCount) : v;
                dots.push({
                    virtualIndex: v,
                    index: pageIndex,
                    cx: normalizeZero(cx),
                    radius: baseRadius * scale,
                    scale,
                    activeWeight,
                    colorMix: activeWeight,
                });
            }
        }

        return {
            style,
            pageCount: safeCount,
            currentPage: normalizedPage,
            pageOffsetFraction: normalizedOffset,
            circular: Boolean(circular),
            totalWidthPx: desiredWidth,
            drawnCount: dots.length,
            dots,
            pills: [],
            segments: [],
            worm: null,
        };
    }

    // segmented bar
    const defaultSegWidth = diameter * SEGMENT_DEFAULT_WIDTH_MULTIPLIER;
    const desiredWidth =
        totalWidthPx > 0
            ? totalWidthPx
            : safeCount * defaultSegWidth + Math.max(0, safeCount - 1) * spacing;
    const totalGaps = Math.max(0, safeCount - 1) * spacing;
    const effectiveGap = totalGaps < desiredWidth ? spacing : 0;
    const segmentWidth = (desiredWidth - Math.max(0, safeCount - 1) * effectiveGap) / safeCount;
    const safeSegProgress = clampUnit(segmentProgress);
    const activeFill = safeSegProgress > 0 ? safeSegProgress : normalizedOffset;
    const segments = [];

    for (let i = 0; i < safeCount; i++) {
        const segLeft = rtl
            ? desiredWidth - (i + 1) * segmentWidth - i * effectiveGap
            : i * (segmentWidth + effectiveGap);
        let fillFraction = 0;
        if (i < normalizedPage) {
            fillFraction = 1;
        } else if (i === normalizedPage) {
            fillFraction = activeFill;
        }
        segments.push({
            index: i,
            x: normalizeZero(segLeft),
            widthPx: segmentWidth,
            fillFraction,
            fillWidthPx: segmentWidth * fillFraction,
            completed: i < normalizedPage,
            active: i === normalizedPage,
        });
    }

    return {
        style,
        pageCount: safeCount,
        currentPage: normalizedPage,
        pageOffsetFraction: normalizedOffset,
        circular: Boolean(circular),
        totalWidthPx: desiredWidth,
        drawnCount: segments.length,
        dots: [],
        pills: [],
        segments,
        worm: null,
    };
}

// ---------------------------------------------------------------------------
// CarouselAutoPlayController.java exact 1:1 port
// ---------------------------------------------------------------------------

/**
 * Creates a mutable auto-play timer state matching CarouselAutoPlayController.java.
 *
 * @param {object} [opts]
 * @param {number} [opts.intervalMs=4000]
 * @param {number} [opts.resumeDelayMs=1500]
 * @param {"wrap"|"pingPong"|"stop"} [opts.loopMode="wrap"]
 * @param {number} [opts.initialPage=0]
 */
export function createAutoPlayState({
    intervalMs = 4000,
    resumeDelayMs = 1500,
    loopMode = "wrap",
    initialPage = 0,
} = {}) {
    return {
        intervalMs: Number.isFinite(intervalMs) && intervalMs > 0 ? intervalMs : 4000,
        resumeDelayMs: Number.isFinite(resumeDelayMs) && resumeDelayMs >= 0 ? resumeDelayMs : 1500,
        loopMode,
        currentPage: Math.max(0, Math.trunc(initialPage)),
        direction: 1,
        elapsedMs: 0,
        resumeRemainingMs: 0,
        stoppedAtEnd: false,
        progressFraction: 0,
    };
}

function computeNextAutoPlayPage(state, pageCount) {
    const current = state.currentPage;
    switch (state.loopMode) {
        case "pingPong":
            if (state.direction >= 0) {
                if (current + 1 < pageCount) {
                    return current + 1;
                }
                state.direction = -1;
                return current - 1;
            }
            if (current - 1 >= 0) {
                return current - 1;
            }
            state.direction = 1;
            return current + 1;
        case "stop":
            return current + 1 < pageCount ? current + 1 : -1;
        case "wrap":
        default:
            return (current + 1) % pageCount;
    }
}

/**
 * Advances auto-play dwell timing by `dtMs`.
 * Freezes cleanly on `paused`, `reducedMotion`, or `touchPaused`, and honors `resumeDelayMs`.
 *
 * @returns {{ progressFraction: number, advanceTo: number | null, currentPage: number, running: boolean }}
 */
export function stepAutoPlay(
    state,
    dtMs,
    { paused = false, reducedMotion = false, pageCount = 0, touchPaused = false } = {},
) {
    const safeCount = Math.max(0, Number.isFinite(pageCount) ? Math.trunc(pageCount) : 0);
    if (safeCount <= 1) {
        state.elapsedMs = 0;
        state.progressFraction = 0;
        return {
            progressFraction: 0,
            advanceTo: null,
            currentPage: state.currentPage,
            running: false,
        };
    }

    state.currentPage = Math.max(0, Math.min(safeCount - 1, state.currentPage));

    if (touchPaused) {
        state.elapsedMs = 0;
        state.progressFraction = 0;
        state.resumeRemainingMs = state.resumeDelayMs;
        return {
            progressFraction: 0,
            advanceTo: null,
            currentPage: state.currentPage,
            running: false,
        };
    }

    if (paused || reducedMotion || state.stoppedAtEnd) {
        return {
            progressFraction: state.progressFraction,
            advanceTo: null,
            currentPage: state.currentPage,
            running: false,
        };
    }

    let dt = Number.isFinite(dtMs) && dtMs > 0 ? dtMs : 0;
    if (state.resumeRemainingMs > 0) {
        if (dt < state.resumeRemainingMs) {
            state.resumeRemainingMs -= dt;
            return {
                progressFraction: 0,
                advanceTo: null,
                currentPage: state.currentPage,
                running: false,
            };
        }
        dt -= state.resumeRemainingMs;
        state.resumeRemainingMs = 0;
    }

    state.elapsedMs += dt;
    if (state.elapsedMs >= state.intervalMs) {
        const next = computeNextAutoPlayPage(state, safeCount);
        if (next < 0) {
            state.stoppedAtEnd = true;
            state.elapsedMs = state.intervalMs;
            state.progressFraction = 1;
            return {
                progressFraction: 1,
                advanceTo: null,
                currentPage: state.currentPage,
                running: false,
            };
        }
        state.currentPage = next;
        state.elapsedMs = 0;
        state.progressFraction = 0;
        return {
            progressFraction: 0,
            advanceTo: next,
            currentPage: next,
            running: true,
        };
    }

    state.progressFraction = clampUnit(state.elapsedMs / state.intervalMs);
    return {
        progressFraction: state.progressFraction,
        advanceTo: null,
        currentPage: state.currentPage,
        running: true,
    };
}
