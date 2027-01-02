// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's Material 3 CarouselGeometry.java
 * and CarouselWindow.java inner mask parallax. Zero DOM dependencies.
 */

import { clampUnit, normalizeZero } from "../math-utils.mjs";
import { CAROUSEL_PRESETS, floorDiv, floorMod } from "./presets.mjs";

const DEFAULT_PREVIEW_PX = 48;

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
