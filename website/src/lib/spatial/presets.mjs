// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's true 3D SpatialMotionPolicy presets
 * (CardTransformPresets.java, MotionTransform3D.java).
 *
 * Zero DOM dependencies.
 */

import { clampProgress, clampUnit, normalizeZero } from "../math-utils.mjs";
import { SPATIAL_PRESETS } from "./preset-meta.mjs";

const HALF_PI = Math.PI * 0.5;
const DEG_TO_RAD = Math.PI / 180;
const RAD_TO_DEG = 180 / Math.PI;

// Exact defaults from CardTransformPresets.java
const DEFAULT_COVER_FLOW_3D_ROTATION_DEG = 42;
const DEFAULT_COVER_FLOW_3D_MIN_SCALE = 0.78;
const DEFAULT_COVER_FLOW_3D_MIN_ALPHA = 0.65;
const DEFAULT_COVER_FLOW_3D_OVERLAP = 0.45;
const DEFAULT_COVER_FLOW_3D_DIM = 0.32;
const COVER_FLOW_SPECULAR_PEAK = 0.14;
const COVER_FLOW_MAX_PULL_SLOPE_RATIO = 0.72;

const DEFAULT_CYLINDER_ARC_DEG = 110;
const DEFAULT_CYLINDER_MIN_SCALE = 0.72;
const DEFAULT_CYLINDER_FALLBACK_RADIUS_DP = 360;
const CYLINDER_AUTO_RADIUS_VIEWPORT_FRACTION = 0.65;
const CYLINDER_AUTO_RADIUS_ITEM_FACTOR = 1.15;
const CYLINDER_MAX_DIM = 0.35;

const DEFAULT_CUBE_DIM = 0.4;
const DEFAULT_BOOK_FLIP_DIM = 0.35;
const DEFAULT_ACCORDION_DIM = 0.35;
const ACCORDION_MAX_FOLD_DEG = 65;

const DEFAULT_HELIX_TWIST_DEG = 28;
const DEFAULT_HELIX_DEPTH_SCALE = 0.78;
const DEFAULT_HELIX_RADIAL_OFFSET_DP = 28;
const HELIX_MAX_DIM = 0.24;
const HELIX_SPECULAR_PEAK = 0.12;

const DEFAULT_DECK_VISIBLE_DEPTH = 4;
const DEFAULT_DECK_SCALE_STEP = 0.06;
const DEFAULT_DECK_OFFSET_STEP_DP = 16;
const DEFAULT_DECK_FAN_ROTATION_DEG = 2.5;
const MIN_DECK_SCALE = 0.25;
const DECK_MAX_DIM = 0.35;
const DECK_MAX_ALPHA_REDUCTION = 0.35;
const DECK_PEEL_ROTATION_DEG = 12;

function resolveExtent(itemExtentPx, viewportExtentPx) {
    if (Number.isFinite(itemExtentPx) && itemExtentPx > 0) {
        return itemExtentPx;
    }
    if (Number.isFinite(viewportExtentPx) && viewportExtentPx > 0) {
        return viewportExtentPx * 0.5;
    }
    return 0;
}

function safeDensity(density) {
    return Number.isFinite(density) && density > 1 ? density : 1;
}

function neutralPose(zOrder = 0) {
    return {
        tx: 0,
        ty: 0,
        sx: 1,
        sy: 1,
        rx: 0,
        ry: 0,
        rz: 0,
        originX: 0.5,
        originY: 0.5,
        alpha: 1,
        zOrder: normalizeZero(zOrder),
        dimAlpha: 0,
        specular: 0,
        visible: true,
    };
}

function culledPose(zOrder = -1) {
    return {
        tx: 0,
        ty: 0,
        sx: 1,
        sy: 1,
        rx: 0,
        ry: 0,
        rz: 0,
        originX: 0.5,
        originY: 0.5,
        alpha: 0,
        zOrder: normalizeZero(zOrder),
        dimAlpha: 0,
        specular: 0,
        visible: false,
    };
}

function evaluateCoverFlow(centerDistPx, viewportExtentPx, itemExtentPx, vertical) {
    const extent = resolveExtent(itemExtentPx, viewportExtentPx);
    const safeCenterDist = Number.isFinite(centerDistPx) ? centerDistPx : 0;
    let halfViewport;
    let p;
    if (Number.isFinite(viewportExtentPx) && viewportExtentPx > 0) {
        halfViewport = viewportExtentPx * 0.5;
        const clampedCenterDist = Math.max(-halfViewport, Math.min(halfViewport, safeCenterDist));
        p = clampedCenterDist / halfViewport;
    } else {
        halfViewport = extent > 0 ? extent : 1;
        p = clampProgress(safeCenterDist / halfViewport);
    }

    const absP = Math.abs(p);
    const angleDeg = p * DEFAULT_COVER_FLOW_3D_ROTATION_DEG;
    const thetaRad = Math.abs(angleDeg) * DEG_TO_RAD;
    const cosTheta = Math.cos(thetaRad);
    const scale = 1 - (1 - DEFAULT_COVER_FLOW_3D_MIN_SCALE) * absP;
    const alpha = 1 - (1 - DEFAULT_COVER_FLOW_3D_MIN_ALPHA) * absP;

    const halfExtent = extent * 0.5;
    const rawPullMag = (1 - scale * cosTheta + DEFAULT_COVER_FLOW_3D_OVERLAP * absP) * halfExtent;
    const maxThetaRad = DEFAULT_COVER_FLOW_3D_ROTATION_DEG * DEG_TO_RAD;
    const sinMax = maxThetaRad >= HALF_PI ? 1 : Math.sin(maxThetaRad);
    const maxSlopePerUnitP =
        (1 -
            DEFAULT_COVER_FLOW_3D_MIN_SCALE +
            maxThetaRad * sinMax +
            DEFAULT_COVER_FLOW_3D_OVERLAP) *
        halfExtent;
    const maxAllowedSlope = COVER_FLOW_MAX_PULL_SLOPE_RATIO * halfViewport;
    const pullScale =
        maxSlopePerUnitP > maxAllowedSlope && maxSlopePerUnitP > 0
            ? maxAllowedSlope / maxSlopePerUnitP
            : 1;
    const pull = normalizeZero(-Math.sign(p) * rawPullMag * pullScale);

    return {
        tx: vertical ? 0 : pull,
        ty: vertical ? pull : 0,
        sx: scale,
        sy: scale,
        rx: vertical ? normalizeZero(angleDeg) : 0,
        ry: vertical ? 0 : normalizeZero(-angleDeg),
        rz: 0,
        originX: 0.5,
        originY: 0.5,
        alpha: clampUnit(alpha),
        zOrder: normalizeZero(1 - absP),
        dimAlpha: clampUnit(absP * DEFAULT_COVER_FLOW_3D_DIM),
        specular: clampUnit(Math.max(0, 1 - 2 * absP) * COVER_FLOW_SPECULAR_PEAK),
        visible: true,
    };
}

function evaluateCylinder(centerDistPx, viewportExtentPx, itemExtentPx, vertical, density) {
    const validViewport =
        Number.isFinite(viewportExtentPx) && viewportExtentPx > 0 ? viewportExtentPx : 0;
    const validItem = Number.isFinite(itemExtentPx) && itemExtentPx > 0 ? itemExtentPx : 0;
    const radius =
        validViewport > 0
            ? Math.max(
                  validViewport * CYLINDER_AUTO_RADIUS_VIEWPORT_FRACTION,
                  validItem * CYLINDER_AUTO_RADIUS_ITEM_FACTOR,
              )
            : Math.max(
                  DEFAULT_CYLINDER_FALLBACK_RADIUS_DP * safeDensity(density),
                  validItem * CYLINDER_AUTO_RADIUS_ITEM_FACTOR,
              );

    const safeCenterDist = Number.isFinite(centerDistPx) ? centerDistPx : 0;
    const thetaRad = safeCenterDist / radius;
    const maxVisibleRad = Math.min(HALF_PI, DEFAULT_CYLINDER_ARC_DEG * DEG_TO_RAD);
    if (Math.abs(thetaRad) >= maxVisibleRad) {
        return culledPose(-1);
    }

    const cosTheta = Math.cos(thetaRad);
    const translation = normalizeZero(radius * Math.sin(thetaRad) - safeCenterDist);
    const depth = Math.max(0, cosTheta);
    const scale = DEFAULT_CYLINDER_MIN_SCALE + (1 - DEFAULT_CYLINDER_MIN_SCALE) * depth;
    const thetaDeg = normalizeZero(thetaRad * RAD_TO_DEG);

    return {
        tx: vertical ? 0 : translation,
        ty: vertical ? translation : 0,
        sx: scale,
        sy: scale,
        rx: vertical ? normalizeZero(-thetaDeg) : 0,
        ry: vertical ? 0 : thetaDeg,
        rz: 0,
        originX: 0.5,
        originY: 0.5,
        alpha: clampUnit(cosTheta),
        zOrder: normalizeZero(cosTheta),
        dimAlpha: clampUnit((1 - cosTheta) * CYLINDER_MAX_DIM),
        specular: 0,
        visible: true,
    };
}

function evaluateCube(centerDistPx, viewportExtentPx, itemExtentPx, vertical) {
    const validItem = Number.isFinite(itemExtentPx) && itemExtentPx > 0 ? itemExtentPx : 0;
    const validViewport =
        Number.isFinite(viewportExtentPx) && viewportExtentPx > 0 ? viewportExtentPx : 0;
    const maxExtent = Math.max(validItem, validViewport);
    const denom = maxExtent > 0 ? maxExtent : 1;
    const safeCenterDist = Number.isFinite(centerDistPx) ? centerDistPx : 0;
    const t = safeCenterDist / denom;
    const absT = Math.abs(t);
    if (absT >= 1) {
        return culledPose(-1);
    }

    let originX = 0.5;
    let originY = 0.5;
    let rx = 0;
    let ry = 0;
    if (vertical) {
        if (t > 0) {
            originY = 0;
        } else if (t < 0) {
            originY = 1;
        }
        rx = normalizeZero(-t * 90);
    } else {
        if (t > 0) {
            originX = 0;
        } else if (t < 0) {
            originX = 1;
        }
        ry = normalizeZero(t * 90);
    }

    return {
        tx: 0,
        ty: 0,
        sx: 1,
        sy: 1,
        rx,
        ry,
        rz: 0,
        originX,
        originY,
        alpha: 1,
        zOrder: normalizeZero(1 - absT),
        dimAlpha: clampUnit(absT * DEFAULT_CUBE_DIM),
        specular: 0,
        visible: true,
    };
}

function evaluateBook(centerDistPx, viewportExtentPx, itemExtentPx, vertical, rtl) {
    const denom =
        Number.isFinite(itemExtentPx) && itemExtentPx > 0
            ? itemExtentPx
            : Number.isFinite(viewportExtentPx) && viewportExtentPx > 0
              ? viewportExtentPx
              : 1;
    const safeCenterDist = Number.isFinite(centerDistPx) ? centerDistPx : 0;
    const horizontalRtl = !vertical && rtl;
    const logicalT = horizontalRtl ? -safeCenterDist / denom : safeCenterDist / denom;

    if (logicalT <= 0) {
        const flip = Math.max(0, Math.min(1, -logicalT));
        if (flip >= 0.5) {
            return culledPose(-1);
        }
        return {
            tx: vertical ? 0 : normalizeZero(-safeCenterDist),
            ty: vertical ? normalizeZero(-safeCenterDist) : 0,
            sx: 1,
            sy: 1,
            rx: vertical ? normalizeZero(flip * 180) : 0,
            ry: vertical ? 0 : normalizeZero((horizontalRtl ? 1 : -1) * flip * 180),
            rz: 0,
            originX: vertical ? 0.5 : horizontalRtl ? 1 : 0,
            originY: vertical ? 0 : 0.5,
            alpha: 1,
            zOrder: normalizeZero(2 - flip),
            dimAlpha: clampUnit(flip * DEFAULT_BOOK_FLIP_DIM * 0.5),
            specular: 0,
            visible: true,
        };
    }

    const u = Math.max(0, Math.min(1, logicalT));
    if (u >= 1) {
        return culledPose(-1);
    }
    return {
        tx: vertical ? 0 : normalizeZero(-safeCenterDist),
        ty: vertical ? normalizeZero(-safeCenterDist) : 0,
        sx: 1,
        sy: 1,
        rx: 0,
        ry: 0,
        rz: 0,
        originX: 0.5,
        originY: 0.5,
        alpha: 1,
        zOrder: normalizeZero(1 - u),
        dimAlpha: clampUnit(u * DEFAULT_BOOK_FLIP_DIM),
        specular: 0,
        visible: true,
    };
}

function evaluateAccordion(index, centerDistPx, viewportExtentPx, itemExtentPx, vertical) {
    const denom =
        Number.isFinite(viewportExtentPx) && viewportExtentPx > 0 ? viewportExtentPx * 0.5 : 1;
    const safeCenterDist = Number.isFinite(centerDistPx) ? centerDistPx : 0;
    const p = clampProgress(safeCenterDist / denom);
    const absP = Math.abs(p);
    const even = (Math.trunc(index) & 1) === 0;
    const foldDeg = absP * ACCORDION_MAX_FOLD_DEG;
    const foldRad = foldDeg * DEG_TO_RAD;
    const extent = Number.isFinite(itemExtentPx) && itemExtentPx > 0 ? itemExtentPx : denom;
    const foreshorten = (1 - Math.cos(foldRad)) * extent;

    let pull = 0;
    if (even && safeCenterDist < 0) {
        pull = foreshorten;
    } else if (!even && safeCenterDist > 0) {
        pull = -foreshorten;
    }
    pull = normalizeZero(pull);

    return {
        tx: vertical ? 0 : pull,
        ty: vertical ? pull : 0,
        sx: 1,
        sy: 1,
        rx: vertical ? normalizeZero(even ? -foldDeg : foldDeg) : 0,
        ry: vertical ? 0 : normalizeZero(even ? foldDeg : -foldDeg),
        rz: 0,
        originX: vertical ? 0.5 : even ? 0 : 1,
        originY: vertical ? (even ? 0 : 1) : 0.5,
        alpha: 1,
        zOrder: normalizeZero(1 - absP),
        dimAlpha: clampUnit(absP * DEFAULT_ACCORDION_DIM),
        specular: 0,
        visible: true,
    };
}

function evaluateHelix(centerDistPx, viewportExtentPx, vertical, density) {
    const halfViewport =
        Number.isFinite(viewportExtentPx) && viewportExtentPx > 0 ? viewportExtentPx * 0.5 : 0;
    const safeCenterDist = Number.isFinite(centerDistPx) ? centerDistPx : 0;
    const p = halfViewport > 0 ? clampProgress(safeCenterDist / halfViewport) : 0;
    const absP = Math.abs(p);
    const effectiveRadialOffset = DEFAULT_HELIX_RADIAL_OFFSET_DP * safeDensity(density);
    const crossArc = normalizeZero(Math.sin(p * HALF_PI) * effectiveRadialOffset);
    const focus = Math.cos(absP * HALF_PI);
    const scale = DEFAULT_HELIX_DEPTH_SCALE + (1 - DEFAULT_HELIX_DEPTH_SCALE) * focus;
    const alpha = 0.55 + 0.45 * focus;
    const twist = -p * DEFAULT_HELIX_TWIST_DEG;
    const roll = normalizeZero(p * (DEFAULT_HELIX_TWIST_DEG * 0.45));

    return {
        tx: vertical ? crossArc : 0,
        ty: vertical ? 0 : crossArc,
        sx: scale,
        sy: scale,
        rx: vertical ? normalizeZero(-twist) : normalizeZero(-twist * 0.5),
        ry: vertical ? normalizeZero(twist * 0.5) : normalizeZero(twist),
        rz: roll,
        originX: 0.5,
        originY: 0.5,
        alpha: clampUnit(alpha),
        zOrder: normalizeZero(1 - absP),
        dimAlpha: clampUnit(absP * HELIX_MAX_DIM),
        specular: clampUnit(Math.max(0, 1 - 2 * absP) * HELIX_SPECULAR_PEAK),
        visible: true,
    };
}

function evaluateSpatialDeck(centerDistPx, viewportExtentPx, itemExtentPx, vertical, rtl, density) {
    const stepExtent =
        Number.isFinite(itemExtentPx) && itemExtentPx > 0
            ? itemExtentPx
            : Number.isFinite(viewportExtentPx) && viewportExtentPx > 0
              ? viewportExtentPx
              : 1;
    const safeCenterDist = Number.isFinite(centerDistPx) ? centerDistPx : 0;
    const horizontalRtl = !vertical && rtl;
    const logicalDist = horizontalRtl ? -safeCenterDist : safeCenterDist;
    const signedDepth = logicalDist / stepExtent;

    if (signedDepth < 0) {
        const peel = Math.min(1, -signedDepth);
        if (peel >= 1) {
            return culledPose(DEFAULT_DECK_VISIBLE_DEPTH + 2);
        }
        return {
            tx: 0,
            ty: 0,
            sx: 1,
            sy: 1,
            rx: 0,
            ry: 0,
            rz: normalizeZero((horizontalRtl ? 1 : -1) * peel * DECK_PEEL_ROTATION_DEG),
            originX: 0.5,
            originY: 0.5,
            alpha: clampUnit(1 - peel),
            zOrder: normalizeZero(DEFAULT_DECK_VISIBLE_DEPTH + 1 + peel),
            dimAlpha: 0,
            specular: 0,
            visible: true,
        };
    }

    if (signedDepth >= DEFAULT_DECK_VISIBLE_DEPTH) {
        return culledPose(-1);
    }

    const effectiveOffsetStep = DEFAULT_DECK_OFFSET_STEP_DP * safeDensity(density);
    const scale = Math.max(MIN_DECK_SCALE, 1 - signedDepth * DEFAULT_DECK_SCALE_STEP);
    const stackDirection = horizontalRtl ? -1 : 1;
    const peekDisplacement = signedDepth * effectiveOffsetStep + 0.5 * stepExtent * (1 - scale);
    const anchorShift = normalizeZero(-safeCenterDist + stackDirection * peekDisplacement);
    const depthFraction = signedDepth / DEFAULT_DECK_VISIBLE_DEPTH;

    return {
        tx: vertical ? 0 : anchorShift,
        ty: vertical ? anchorShift : 0,
        sx: scale,
        sy: scale,
        rx: 0,
        ry: 0,
        rz: normalizeZero(stackDirection * signedDepth * DEFAULT_DECK_FAN_ROTATION_DEG),
        originX: 0.5,
        originY: 0.5,
        alpha: clampUnit(1 - depthFraction * DECK_MAX_ALPHA_REDUCTION),
        zOrder: normalizeZero(DEFAULT_DECK_VISIBLE_DEPTH - signedDepth),
        dimAlpha: clampUnit(depthFraction * DECK_MAX_DIM),
        specular: 0,
        visible: true,
    };
}

/**
 * Evaluates a true 3D spatial motion pose matching CardTransformPresets.java.
 *
 * @param {string} preset One of SPATIAL_PRESETS
 * @param {object} params
 * @param {number} [params.index=0]
 * @param {number} [params.centerDistPx=0]
 * @param {number} [params.viewportExtentPx=640]
 * @param {number} [params.itemExtentPx=0]
 * @param {boolean} [params.vertical=false]
 * @param {boolean} [params.rtl=false]
 * @param {boolean} [params.reducedMotion=false]
 * @param {number} [params.density=1]
 */
export function evaluateSpatialPose(
    preset,
    {
        index = 0,
        centerDistPx = 0,
        viewportExtentPx = 640,
        itemExtentPx = 0,
        vertical = false,
        rtl = false,
        reducedMotion = false,
        density = 1,
    } = {},
) {
    if (!SPATIAL_PRESETS.includes(preset)) {
        throw new RangeError(`Unknown spatial preset: ${preset}`);
    }
    const safeCenterDist = Number.isFinite(centerDistPx) ? centerDistPx : 0;
    const safeViewport = Number.isFinite(viewportExtentPx) ? viewportExtentPx : 0;

    if (reducedMotion) {
        if (preset === "deck") {
            const stepExtent =
                Number.isFinite(itemExtentPx) && itemExtentPx > 0
                    ? itemExtentPx
                    : safeViewport > 0
                      ? safeViewport
                      : 1;
            const signedDepth = safeCenterDist / stepExtent;
            return neutralPose(Math.max(0, DEFAULT_DECK_VISIBLE_DEPTH - Math.abs(signedDepth)));
        }
        const zOrder = 1 - Math.min(1, Math.abs(safeCenterDist) / Math.max(1, safeViewport));
        return neutralPose(zOrder);
    }

    switch (preset) {
        case "coverflow":
            return evaluateCoverFlow(safeCenterDist, safeViewport, itemExtentPx, vertical);
        case "cylinder":
            return evaluateCylinder(safeCenterDist, safeViewport, itemExtentPx, vertical, density);
        case "cube":
            return evaluateCube(safeCenterDist, safeViewport, itemExtentPx, vertical);
        case "book":
            return evaluateBook(safeCenterDist, safeViewport, itemExtentPx, vertical, rtl);
        case "accordion":
            return evaluateAccordion(index, safeCenterDist, safeViewport, itemExtentPx, vertical);
        case "helix":
            return evaluateHelix(safeCenterDist, safeViewport, vertical, density);
        case "deck":
            return evaluateSpatialDeck(
                safeCenterDist,
                safeViewport,
                itemExtentPx,
                vertical,
                rtl,
                density,
            );
    }
}
