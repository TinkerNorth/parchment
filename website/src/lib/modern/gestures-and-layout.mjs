// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math ports for pinch-to-zoom column morphing (GridPinchZoomController.java),
 * 2D drag lasso + quadratic edge auto-scroll (DragRangeSelectController.java + ItemGestures.java),
 * and foldable hinge layout splitting (FoldHingeBounds.java + HingeSpanPolicy.java).
 *
 * Zero DOM dependencies.
 */

import { clamp, normalizeZero } from "../math-utils.mjs";

// ---------------------------------------------------------------------------
// 1. Pinch-to-Zoom Continuous Column Morphing (GridPinchZoomController.java)
// ---------------------------------------------------------------------------

const PINCH_SCALE_PER_TIER = 1.4;
const PINCH_LOG_SCALE_PER_TIER = Math.log(PINCH_SCALE_PER_TIER);
const PINCH_MIN_VISUAL_SCALE = 0.75;
const PINCH_MAX_VISUAL_SCALE = 1.35;

function normalizeTiers(tiers) {
    if (!Array.isArray(tiers) || tiers.length === 0) {
        return [1, 2, 3, 4];
    }
    const valid = tiers
        .map((n) => Math.trunc(n))
        .filter((n) => Number.isFinite(n) && n > 0)
        .sort((a, b) => a - b);
    const unique = [];
    for (const v of valid) {
        if (unique.length === 0 || unique[unique.length - 1] !== v) {
            unique.push(v);
        }
    }
    return unique.length >= 2 ? unique : [1, 2, 3, 4];
}

function findNearestTierIndex(tiers, targetCols) {
    let bestIndex = 0;
    let bestDist = Math.abs(tiers[0] - targetCols);
    for (let i = 1; i < tiers.length; i++) {
        const dist = Math.abs(tiers[i] - targetCols);
        if (dist < bestDist) {
            bestDist = dist;
            bestIndex = i;
        }
    }
    return bestIndex;
}

export function createPinchZoomState(tiers = [1, 2, 3, 4], initialCols = 2) {
    const normalized = normalizeTiers(tiers);
    const tierIndex = findNearestTierIndex(normalized, initialCols);
    return {
        tiers: normalized,
        tierIndex,
        cols: normalized[tierIndex],
        zoomProgress: tierIndex,
        visualScale: 1,
        pinching: false,
    };
}

/**
 * Applies a multiplicative pinch `scaleFactor` (>1 spreads fingers = zooms in toward fewer cols;
 * <1 pinches together = zooms out toward more cols).
 */
export function applyPinchScale(state, scaleFactor, { reducedMotion = false } = {}) {
    if (!Number.isFinite(scaleFactor) || scaleFactor <= 0) {
        return { ...state, tierChanged: false };
    }
    const maxProgress = state.tiers.length - 1;
    const deltaTiers = Math.log(scaleFactor) / PINCH_LOG_SCALE_PER_TIER;
    const zoomProgress = clamp(state.zoomProgress - deltaTiers, 0, maxProgress);
    const nextTier = Math.max(0, Math.min(maxProgress, Math.round(zoomProgress)));
    const tierChanged = nextTier !== state.tierIndex;
    const fractional = nextTier - zoomProgress;
    const visualScale = reducedMotion
        ? 1
        : clamp(
              Math.pow(PINCH_SCALE_PER_TIER, fractional),
              PINCH_MIN_VISUAL_SCALE,
              PINCH_MAX_VISUAL_SCALE,
          );

    return {
        ...state,
        tierIndex: nextTier,
        cols: state.tiers[nextTier],
        zoomProgress,
        visualScale,
        pinching: true,
        tierChanged,
    };
}

export function commitPinchTier(state, nextCols) {
    const tierIndex =
        nextCols === undefined
            ? state.tierIndex
            : findNearestTierIndex(state.tiers, Math.trunc(nextCols));
    return {
        ...state,
        tierIndex,
        cols: state.tiers[tierIndex],
        zoomProgress: tierIndex,
        visualScale: 1,
        pinching: false,
    };
}

/**
 * Computes the new `scrollTop` that keeps `focalIndex` pinned at `focalViewportOffsetY`,
 * guaranteeing `Δ focal Y === 0 px` whenever the focal row has sufficient content above it.
 */
export function computeFocalAnchoredScrollTop({
    oldCols,
    newCols,
    focalIndex,
    focalViewportOffsetY,
    rowHeightOld,
    rowHeightNew,
    spacingPx = 0,
}) {
    const safeNewCols = Math.max(1, Math.trunc(newCols || oldCols || 1));
    const safeIndex = Math.max(0, Math.trunc(focalIndex || 0));
    const safeRowHNew =
        Number.isFinite(rowHeightNew) && rowHeightNew > 0
            ? rowHeightNew
            : Number.isFinite(rowHeightOld) && rowHeightOld > 0
              ? rowHeightOld
              : 0;
    const safeSpacing = Number.isFinite(spacingPx) && spacingPx >= 0 ? spacingPx : 0;
    const safeViewportY = Number.isFinite(focalViewportOffsetY) ? focalViewportOffsetY : 0;
    const newRow = Math.floor(safeIndex / safeNewCols);
    const newItemTop = newRow * (safeRowHNew + safeSpacing);
    return normalizeZero(Math.max(0, newItemTop - safeViewportY));
}

// ---------------------------------------------------------------------------
// 2. 2D Drag Lasso & Quadratic Edge Auto-Scroll (DragRangeSelectController.java)
// ---------------------------------------------------------------------------

export function createLassoState(initialChecked = []) {
    return {
        checked: new Set(initialChecked),
        active: false,
        anchorIndex: -1,
        currentIndex: -1,
        targetChecked: false,
        preLassoSnapshot: null,
    };
}

export function startLasso(state, anchorIndex) {
    const anchor = Math.trunc(anchorIndex);
    const preLassoSnapshot = new Set(state.checked);
    const targetChecked = !preLassoSnapshot.has(anchor);
    const nextChecked = new Set(preLassoSnapshot);
    if (targetChecked) {
        nextChecked.add(anchor);
    } else {
        nextChecked.delete(anchor);
    }
    return {
        checked: nextChecked,
        active: true,
        anchorIndex: anchor,
        currentIndex: anchor,
        targetChecked,
        preLassoSnapshot,
    };
}

export function updateLasso(state, currentIndex) {
    if (!state.active || !state.preLassoSnapshot) {
        return state;
    }
    const current = Math.trunc(currentIndex);
    const nextChecked = new Set(state.preLassoSnapshot);
    const lo = Math.min(state.anchorIndex, current);
    const hi = Math.max(state.anchorIndex, current);
    for (let i = lo; i <= hi; i++) {
        if (state.targetChecked) {
            nextChecked.add(i);
        } else {
            nextChecked.delete(i);
        }
    }
    return {
        checked: nextChecked,
        active: true,
        anchorIndex: state.anchorIndex,
        currentIndex: current,
        targetChecked: state.targetChecked,
        preLassoSnapshot: state.preLassoSnapshot,
    };
}

export function endLasso(state) {
    return {
        checked: new Set(state.checked),
        active: false,
        anchorIndex: -1,
        currentIndex: -1,
        targetChecked: false,
        preLassoSnapshot: null,
    };
}

/**
 * Signed quadratic edge auto-scroll speed in px/s matching ItemGestures.java:
 * - Leading edge (`pointerOffsetPx < edgeZonePx`): negative speed (`-maxSpeed * p^2`)
 * - Trailing edge (`pointerOffsetPx > viewportExtentPx - edgeZonePx`): positive speed (`+maxSpeed * p^2`)
 * - Interior: `0`
 */
export function computeEdgeAutoScrollSpeed(
    pointerOffsetPx,
    viewportExtentPx,
    edgeZonePx = 48,
    maxSpeedPxSec = 960,
) {
    if (
        !Number.isFinite(pointerOffsetPx) ||
        !Number.isFinite(viewportExtentPx) ||
        !Number.isFinite(edgeZonePx) ||
        !Number.isFinite(maxSpeedPxSec) ||
        viewportExtentPx <= 0 ||
        edgeZonePx <= 0 ||
        maxSpeedPxSec <= 0
    ) {
        return 0;
    }
    const zone = Math.min(edgeZonePx, viewportExtentPx * 0.5);
    if (pointerOffsetPx < zone) {
        const distFromEdge = Math.max(0, pointerOffsetPx);
        const proximity = clamp((zone - distFromEdge) / zone, 0, 1);
        return normalizeZero(-maxSpeedPxSec * proximity * proximity);
    }
    if (pointerOffsetPx > viewportExtentPx - zone) {
        const distFromEdge = Math.max(0, viewportExtentPx - pointerOffsetPx);
        const proximity = clamp((zone - distFromEdge) / zone, 0, 1);
        return normalizeZero(maxSpeedPxSec * proximity * proximity);
    }
    return 0;
}

// ---------------------------------------------------------------------------
// 3. Foldable Hinge Split (FoldHingeBounds.java + HingeSpanPolicy.java)
// ---------------------------------------------------------------------------

/**
 * Computes pane rects, proportional lane splitting, and banner span rect for
 * `"flat"`, `"book"` (vertical hinge), and `"tabletop"` (horizontal hinge).
 */
export function computeFoldableLayout(
    posture = "flat",
    {
        widthPx = 640,
        heightPx = 360,
        hingeWidthPx = 24,
        totalLanes = 4,
        spanPolicy = "left",
        bannerHeightPx = 56,
    } = {},
) {
    const w = Math.max(0, Number.isFinite(widthPx) ? widthPx : 0);
    const h = Math.max(0, Number.isFinite(heightPx) ? heightPx : 0);
    const lanes = Math.max(1, Number.isFinite(totalLanes) ? Math.trunc(totalLanes) : 1);
    const rawHinge = Number.isFinite(hingeWidthPx) ? Math.max(0, hingeWidthPx) : 0;
    const rawBannerH = Number.isFinite(bannerHeightPx) ? Math.max(0, bannerHeightPx) : 56;

    if (posture === "book") {
        const hingeW = Math.min(rawHinge, w);
        const hingeX = Math.floor((w - hingeW) / 2);
        const leftW = hingeX;
        const rightStart = hingeX + hingeW;
        const rightW = Math.max(0, w - rightStart);

        let leftLanes;
        if (leftW <= 0 && rightW <= 0) {
            leftLanes = lanes;
        } else if (leftW <= 0) {
            leftLanes = 0;
        } else if (rightW <= 0) {
            leftLanes = lanes;
        } else if (lanes === 1) {
            leftLanes = leftW >= rightW ? 1 : 0;
        } else {
            const proportional = Math.round((lanes * leftW) / (leftW + rightW));
            leftLanes = Math.max(1, Math.min(lanes - 1, proportional));
        }
        const rightLanes = lanes - leftLanes;

        const hingeRect = { x: hingeX, y: 0, width: hingeW, height: h };
        const leftPane = { x: 0, y: 0, width: leftW, height: h };
        const rightPane = { x: rightStart, y: 0, width: rightW, height: h };
        const topPane = { x: 0, y: 0, width: w, height: h };
        const bottomPane = { x: 0, y: h, width: w, height: 0 };

        const bannerH = Math.min(rawBannerH, h);
        let bannerRect;
        if (spanPolicy === "right") {
            bannerRect = { x: rightPane.x, y: 0, width: rightPane.width, height: bannerH };
        } else if (spanPolicy === "span" || spanPolicy === "across") {
            bannerRect = { x: 0, y: 0, width: w, height: bannerH };
        } else {
            bannerRect = { x: leftPane.x, y: 0, width: leftPane.width, height: bannerH };
        }

        return {
            posture: "book",
            hingeRect,
            leftPane,
            rightPane,
            topPane,
            bottomPane,
            leftLanes,
            rightLanes,
            bannerRect,
        };
    }

    if (posture === "tabletop") {
        const hingeH = Math.min(rawHinge, h);
        const hingeY = Math.floor((h - hingeH) / 2);
        const topH = hingeY;
        const bottomStart = hingeY + hingeH;
        const bottomH = Math.max(0, h - bottomStart);

        const hingeRect = { x: 0, y: hingeY, width: w, height: hingeH };
        const leftPane = { x: 0, y: 0, width: w, height: h };
        const rightPane = { x: w, y: 0, width: 0, height: h };
        const topPane = { x: 0, y: 0, width: w, height: topH };
        const bottomPane = { x: 0, y: bottomStart, width: w, height: bottomH };
        const bannerRect = { x: 0, y: 0, width: w, height: Math.min(rawBannerH, topH) };

        return {
            posture: "tabletop",
            hingeRect,
            leftPane,
            rightPane,
            topPane,
            bottomPane,
            leftLanes: lanes,
            rightLanes: 0,
            bannerRect,
        };
    }

    // flat
    return {
        posture: "flat",
        hingeRect: { x: 0, y: 0, width: 0, height: 0 },
        leftPane: { x: 0, y: 0, width: w, height: h },
        rightPane: { x: w, y: 0, width: 0, height: h },
        topPane: { x: 0, y: 0, width: w, height: h },
        bottomPane: { x: 0, y: h, width: w, height: 0 },
        leftLanes: lanes,
        rightLanes: 0,
        bannerRect: { x: 0, y: 0, width: w, height: Math.min(rawBannerH, h) },
    };
}
