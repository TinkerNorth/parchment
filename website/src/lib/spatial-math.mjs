// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's true 3D SpatialMotionPolicy presets
 * (CardTransformPresets.java, MotionTransform3D.java) and 2D card-deck
 * interaction controller (CardDeckTouchController.java).
 *
 * Zero DOM dependencies.
 */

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

// Interactive CardDeckTouchController.java defaults
const DEFAULT_INTERACTIVE_DECK_OFFSET_STEP_PX = 18;
const DEFAULT_DISMISS_THRESHOLD = 0.38;
const DEFAULT_DISMISS_VELOCITY_PX = 720;
const DEFAULT_MAX_TILT_DEG = 16;
const DEFAULT_UNDO_CAPACITY = 64;
const REVERSE_CANCEL_VELOCITY_FACTOR = 0.5;

export const SPATIAL_PRESETS = Object.freeze([
    "coverflow",
    "cylinder",
    "cube",
    "book",
    "accordion",
    "helix",
    "deck",
]);

export const SPATIAL_PRESET_META = Object.freeze({
    coverflow: Object.freeze({
        id: "coverflow",
        label: "Cover Flow 3D",
        javaFactory: "CardTransformPresets.coverFlow3D()",
        summary:
            "Monotonic inward foreshortening pull, cross-axis tilt, Z-ordering, and specular sheen.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    cylinder: Object.freeze({
        id: "cylinder",
        label: "Cylindrical Wheel",
        javaFactory: "CardTransformPresets.cylindricalWheel()",
        summary:
            "Convex drum projection along arc-length angle with automatic 90-degree back-face culling.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    cube: Object.freeze({
        id: "cube",
        label: "Card Cube",
        javaFactory: "CardTransformPresets.cardCube()",
        summary: "Edge-pivoted 90-degree cube faces sharing inner hinge edges with zero seam gaps.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    book: Object.freeze({
        id: "book",
        label: "Book Flip",
        javaFactory: "CardTransformPresets.bookFlip()",
        summary:
            "Spine-hinged page turns lifting outgoing leaves with back-face culling past 90 degrees.",
        perspectivePx: 1400,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    accordion: Object.freeze({
        id: "accordion",
        label: "Accordion Fold",
        javaFactory: "CardTransformPresets.accordionFold()",
        summary: "Alternating even/odd V-fold hinges with inward trigonometric crease compression.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    helix: Object.freeze({
        id: "helix",
        label: "Helix Depth Wheel",
        javaFactory: "CardTransformPresets.helixDepthWheel()",
        summary: "Sinusoidal cross-axis arc with focal magnification, radial 3D twist, and roll.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    deck: Object.freeze({
        id: "deck",
        label: "Card Deck Stack",
        javaFactory: "CardTransformPresets.cardDeckStack()",
        summary:
            "In-place anchor-collapsed card stack with shrinkage-compensated peeks and fan tilt.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
});

function normalizeZero(value) {
    return value === 0 ? 0 : value;
}

function clamp(value, min, max) {
    if (!Number.isFinite(value)) {
        return min;
    }
    return Math.max(min, Math.min(max, value));
}

function clampUnit(value) {
    if (!Number.isFinite(value) || value <= 0) {
        return 0;
    }
    return value >= 1 ? 1 : value;
}

function clampProgress(value) {
    if (!Number.isFinite(value)) {
        return 0;
    }
    return Math.max(-1, Math.min(1, value));
}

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
        default:
            throw new RangeError(`Unknown spatial preset: ${preset}`);
    }
}

// ---------------------------------------------------------------------------
// Interactive 2D Card Deck (CardDeckTouchController.java + CardDeckStackPolicy)
// ---------------------------------------------------------------------------

function normalizeDeckCards(items) {
    if (!Array.isArray(items)) {
        return [];
    }
    return items.map((item, idx) => {
        if (item !== null && typeof item === "object") {
            return item.id !== undefined ? { ...item } : { ...item, id: `card-${idx}` };
        }
        return { id: item };
    });
}

/**
 * Creates an immutable interactive card deck state matching CardDeckTouchController.java.
 */
export function createCardDeckState(
    items,
    {
        visibleDepth = 3,
        undoCapacity = DEFAULT_UNDO_CAPACITY,
        dismissThreshold = DEFAULT_DISMISS_THRESHOLD,
        dismissVelocityPx = DEFAULT_DISMISS_VELOCITY_PX,
        maxTiltDeg = DEFAULT_MAX_TILT_DEG,
    } = {},
) {
    const cards = normalizeDeckCards(items);
    return {
        cards,
        initialCards: cards.map((card) => ({ ...card })),
        undoStack: [],
        pinnedIds: new Set(),
        dismissedCount: 0,
        lastAction: null,
        config: {
            visibleDepth: Math.max(1, Math.trunc(visibleDepth)),
            undoCapacity: Math.max(0, Math.trunc(undoCapacity)),
            dismissThreshold: clamp(dismissThreshold, 0.05, 1),
            dismissVelocityPx: Math.max(1, dismissVelocityPx),
            maxTiltDeg: clamp(maxTiltDeg, 0, 90),
        },
    };
}

/**
 * Evaluates visual transform, depth peek, fan tilt, and swipe stamp for a card in the deck.
 * Uses exact shrinkage-compensated vertical peek:
 * `offsetY = effectiveDepth * 18 + cardH * (1 - scale) * 0.5`.
 */
export function evaluateDeckCard(
    depth,
    cardIndex,
    {
        dragX = 0,
        dragY = 0,
        cardW = 280,
        cardH = 360,
        visibleDepth = 3,
        maxTiltDeg = DEFAULT_MAX_TILT_DEG,
        dismissThreshold = DEFAULT_DISMISS_THRESHOLD,
        scaleStep = DEFAULT_DECK_SCALE_STEP,
        offsetStepPx = DEFAULT_INTERACTIVE_DECK_OFFSET_STEP_PX,
        fanDeg = DEFAULT_DECK_FAN_ROTATION_DEG,
        reducedMotion = false,
    } = {},
) {
    const safeDepth = Math.max(0, Number.isFinite(depth) ? depth : 0);
    const safeVisDepth = Math.max(1, Math.trunc(visibleDepth));
    const safeW = Math.max(1, Number.isFinite(cardW) ? cardW : 280);
    const safeH = Math.max(1, Number.isFinite(cardH) ? cardH : 360);
    const safeDx = Number.isFinite(dragX) ? dragX : 0;
    const safeDy = Number.isFinite(dragY) ? dragY : 0;
    const thresholdX = Math.max(1, safeW * dismissThreshold);
    const thresholdY = Math.max(1, safeH * dismissThreshold);
    const sx = clamp(safeDx / thresholdX, -1, 1);
    const sy = clamp(safeDy / thresholdY, -1, 1);

    if (safeDepth === 0) {
        const tilt = reducedMotion ? 0 : clamp(safeDx / safeW, -1, 1) * maxTiltDeg;
        let stampDirection = null;
        let stampAlpha = 0;
        const absSx = Math.abs(sx);
        const absSy = Math.abs(sy);
        if (absSx > 0 || absSy > 0) {
            if (absSx >= absSy && absSx > 0) {
                stampDirection = sx < 0 ? "LEFT" : "RIGHT";
                stampAlpha = absSx;
            } else if (sy < 0) {
                stampDirection = "UP";
                stampAlpha = absSy;
            } else if (absSx > 0) {
                stampDirection = sx < 0 ? "LEFT" : "RIGHT";
                stampAlpha = absSx;
            }
        }
        return {
            tx: normalizeZero(safeDx),
            ty: normalizeZero(safeDy),
            rz: normalizeZero(tilt),
            scale: 1,
            alpha: 1,
            dimAlpha: 0,
            zOrder: safeVisDepth + 1,
            visible: true,
            stamp: {
                direction: stampDirection,
                alpha: clampUnit(stampAlpha),
            },
        };
    }

    const dragProgress = Math.min(1, Math.max(Math.abs(sx), Math.abs(sy)));
    const effectiveDepth = Math.max(0, safeDepth - (reducedMotion ? 0 : dragProgress));
    const scale = Math.max(MIN_DECK_SCALE, 1 - effectiveDepth * scaleStep);
    const offsetY = normalizeZero(effectiveDepth * offsetStepPx + safeH * (1 - scale) * 0.5);

    if (effectiveDepth >= safeVisDepth) {
        return {
            tx: 0,
            ty: offsetY,
            rz: 0,
            scale,
            alpha: 0,
            dimAlpha: DECK_MAX_DIM,
            zOrder: -1,
            visible: false,
            stamp: { direction: null, alpha: 0 },
        };
    }

    const fanSign = (Math.abs(Math.trunc(cardIndex)) & 1) === 0 ? 1 : -1;
    const rz = reducedMotion ? 0 : normalizeZero(fanSign * effectiveDepth * fanDeg);
    const depthFraction = clampUnit(effectiveDepth / safeVisDepth);

    return {
        tx: 0,
        ty: offsetY,
        rz,
        scale,
        alpha: clampUnit(1 - depthFraction * DECK_MAX_ALPHA_REDUCTION),
        dimAlpha: clampUnit(depthFraction * DECK_MAX_DIM),
        zOrder: normalizeZero(safeVisDepth - effectiveDepth),
        visible: true,
        stamp: { direction: null, alpha: 0 },
    };
}

/**
 * Resolves whether a released drag/fling should commit dismissal ("LEFT" | "RIGHT" | "UP" | null).
 * Faithful 1:1 port of CardDeckTouchController.resolveCommitDirection (including reverse-velocity cancel).
 */
export function shouldCommitDismiss(dragX, dragY, vx, vy, cardW, cardH, opts = {}) {
    const {
        dismissThreshold = DEFAULT_DISMISS_THRESHOLD,
        dismissVelocityPx = DEFAULT_DISMISS_VELOCITY_PX,
        allowLeft = true,
        allowRight = true,
        allowUp = true,
    } = opts;

    const safeDx = Number.isFinite(dragX) ? dragX : 0;
    const safeDy = Number.isFinite(dragY) ? dragY : 0;
    const safeVx = Number.isFinite(vx) ? vx : 0;
    const safeVy = Number.isFinite(vy) ? vy : 0;
    const safeW = Math.max(1, Number.isFinite(cardW) ? cardW : 1);
    const safeH = Math.max(1, Number.isFinite(cardH) ? cardH : 1);

    const distThresholdX = Math.max(1, safeW * dismissThreshold);
    const distThresholdY = Math.max(1, safeH * dismissThreshold);
    const absDx = Math.abs(safeDx);
    const absDy = Math.abs(safeDy);
    const absVx = Math.abs(safeVx);
    const absVy = Math.abs(safeVy);

    let hDir = null;
    if (safeDx < 0) hDir = "LEFT";
    else if (safeDx > 0) hDir = "RIGHT";
    else if (safeVx < 0) hDir = "LEFT";
    else if (safeVx > 0) hDir = "RIGHT";

    let vDir = null;
    if (safeDy < 0) vDir = "UP";
    else if (safeDy > 0) vDir = "DOWN";
    else if (safeVy < 0) vDir = "UP";
    else if (safeVy > 0) vDir = "DOWN";

    const isAllowed = (dir) =>
        (dir === "LEFT" && allowLeft) ||
        (dir === "RIGHT" && allowRight) ||
        (dir === "UP" && allowUp);

    const reverseVelocityThreshold = dismissVelocityPx * REVERSE_CANCEL_VELOCITY_FACTOR;

    const hReverseCancel = safeDx !== 0 && safeDx * safeVx < 0 && absVx >= reverseVelocityThreshold;
    const hVelCommit = absVx >= dismissVelocityPx && (safeDx === 0 || safeDx * safeVx > 0);
    const hCommit =
        hDir !== null &&
        isAllowed(hDir) &&
        !hReverseCancel &&
        (absDx >= distThresholdX || hVelCommit);

    const vReverseCancel = safeDy !== 0 && safeDy * safeVy < 0 && absVy >= reverseVelocityThreshold;
    const vVelCommit = absVy >= dismissVelocityPx && (safeDy === 0 || safeDy * safeVy > 0);
    const vCommit =
        vDir !== null &&
        isAllowed(vDir) &&
        !vReverseCancel &&
        (absDy >= distThresholdY || vVelCommit);

    if (hCommit && vCommit) {
        return absDx / distThresholdX >= absDy / distThresholdY ? hDir : vDir;
    }
    if (hCommit) {
        return hDir;
    }
    if (vCommit) {
        return vDir;
    }
    return null;
}

/**
 * Dismisses the top card in `direction`, pushing it onto the bounded undo stack.
 */
export function dismissTopCard(state, direction = "RIGHT") {
    if (!state || state.cards.length === 0) {
        return state;
    }
    const [topCard, ...remaining] = state.cards;
    const capacity = state.config?.undoCapacity ?? DEFAULT_UNDO_CAPACITY;
    let nextUndo = [...state.undoStack, { card: topCard, direction }];
    if (capacity === 0) {
        nextUndo = [];
    } else if (nextUndo.length > capacity) {
        nextUndo = nextUndo.slice(nextUndo.length - capacity);
    }
    return {
        ...state,
        cards: remaining,
        undoStack: nextUndo,
        pinnedIds: new Set(state.pinnedIds),
        dismissedCount: state.dismissedCount + 1,
        lastAction: { type: "dismiss", card: topCard, direction },
    };
}

/**
 * Restores the most recently dismissed card back to the top of the deck.
 */
export function undoDismiss(state) {
    if (!state || state.undoStack.length === 0) {
        return state;
    }
    const entry = state.undoStack[state.undoStack.length - 1];
    const nextUndo = state.undoStack.slice(0, -1);
    return {
        ...state,
        cards: [entry.card, ...state.cards],
        undoStack: nextUndo,
        pinnedIds: new Set(state.pinnedIds),
        dismissedCount: Math.max(0, state.dismissedCount - 1),
        lastAction: { type: "undo", card: entry.card, previousDirection: entry.direction },
    };
}

/**
 * Promotes a peeking background card matching `cardId` to depth 0 (Apple Wallet focus behavior).
 */
export function bringCardToFront(state, cardId) {
    if (!state || state.cards.length <= 1) {
        return state;
    }
    const idx = state.cards.findIndex((card) => card.id === cardId);
    if (idx <= 0) {
        return state;
    }
    const target = state.cards[idx];
    const nextCards = [target, ...state.cards.slice(0, idx), ...state.cards.slice(idx + 1)];
    return {
        ...state,
        cards: nextCards,
        undoStack: [...state.undoStack],
        pinnedIds: new Set(state.pinnedIds),
        lastAction: { type: "focus", card: target, fromDepth: idx },
    };
}

/**
 * Immutably toggles `cardId` in `state.pinnedIds`.
 */
export function togglePinCard(state, cardId) {
    if (!state) {
        return state;
    }
    const nextPinned = new Set(state.pinnedIds);
    let pinned;
    if (nextPinned.has(cardId)) {
        nextPinned.delete(cardId);
        pinned = false;
    } else {
        nextPinned.add(cardId);
        pinned = true;
    }
    return {
        ...state,
        cards: [...state.cards],
        undoStack: [...state.undoStack],
        pinnedIds: nextPinned,
        lastAction: { type: "pin", cardId, pinned },
    };
}

/**
 * Resets the deck back to `initialItems` (or the initial cards captured at creation),
 * clearing undo history and pinned state while preserving config.
 */
export function resetDeck(state, initialItems) {
    const source = initialItems !== undefined ? initialItems : (state?.initialCards ?? []);
    const cards = normalizeDeckCards(source);
    return {
        cards,
        initialCards: cards.map((card) => ({ ...card })),
        undoStack: [],
        pinnedIds: new Set(),
        dismissedCount: 0,
        lastAction: { type: "reset" },
        config: {
            visibleDepth: state?.config?.visibleDepth ?? 3,
            undoCapacity: state?.config?.undoCapacity ?? DEFAULT_UNDO_CAPACITY,
            dismissThreshold: state?.config?.dismissThreshold ?? DEFAULT_DISMISS_THRESHOLD,
            dismissVelocityPx: state?.config?.dismissVelocityPx ?? DEFAULT_DISMISS_VELOCITY_PX,
            maxTiltDeg: state?.config?.maxTiltDeg ?? DEFAULT_MAX_TILT_DEG,
        },
    };
}
