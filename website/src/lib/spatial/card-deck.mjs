// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's interactive 2D card-deck controller
 * (CardDeckTouchController.java + CardDeckStackPolicy).
 *
 * Zero DOM dependencies.
 */

import { clamp, clampUnit, normalizeZero } from "../math-utils.mjs";

const DEFAULT_DECK_SCALE_STEP = 0.06;
const DEFAULT_DECK_FAN_ROTATION_DEG = 2.5;
const MIN_DECK_SCALE = 0.25;
const DECK_MAX_DIM = 0.35;
const DECK_MAX_ALPHA_REDUCTION = 0.35;

const DEFAULT_INTERACTIVE_DECK_OFFSET_STEP_PX = 18;
const DEFAULT_DISMISS_THRESHOLD = 0.38;
const DEFAULT_DISMISS_VELOCITY_PX = 720;
const DEFAULT_MAX_TILT_DEG = 16;
const DEFAULT_UNDO_CAPACITY = 64;
const REVERSE_CANCEL_VELOCITY_FACTOR = 0.5;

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
