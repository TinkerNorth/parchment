// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's CarouselIndicatorView.java
 * (worm, expanding pill, scrolling dots, and segmented bar styles).
 */

import { clampUnit, normalizeZero } from "../math-utils.mjs";
import { INDICATOR_STYLES, floorMod } from "./presets.mjs";

const DEFAULT_DOT_DIAMETER_PX = 8;
const DEFAULT_DOT_SPACING_PX = 8;
const DEFAULT_PILL_WIDTH_MULTIPLIER = 2.5;
const SEGMENT_DEFAULT_WIDTH_MULTIPLIER = 3;
const MIN_VISIBLE_DOTS = 5;
const MAX_VISIBLE_DOTS = 9;
const DEFAULT_MAX_VISIBLE_DOTS = 7;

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
