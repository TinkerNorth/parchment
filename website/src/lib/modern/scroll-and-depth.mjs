// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math ports for zero-jump prepend anchoring (PrependAnchorPolicy.java),
 * collapsing hero + hysteretic chrome (CollapsingChromeTracker.java),
 * and 3-layer parallax depth offsets (DepthBackdropLayer.java).
 *
 * Zero DOM dependencies.
 */

import { normalizeZero } from "../math-utils.mjs";

// ---------------------------------------------------------------------------
// 4. Zero-Jump Prepend Anchor (PrependAnchorPolicy.java)
// ---------------------------------------------------------------------------

export function createPrependState(
    initialItems = [],
    { scrollTopPx = 0, defaultItemHeightPx = 72, spacingPx = 0 } = {},
) {
    return {
        items: [...initialItems],
        scrollTopPx: Math.max(0, Number.isFinite(scrollTopPx) ? scrollTopPx : 0),
        defaultItemHeightPx:
            Number.isFinite(defaultItemHeightPx) && defaultItemHeightPx > 0
                ? defaultItemHeightPx
                : 72,
        spacingPx: Number.isFinite(spacingPx) && spacingPx >= 0 ? spacingPx : 0,
        newAboveCount: 0,
        showPill: false,
        anchorDriftPx: 0,
    };
}

/**
 * Prepends `newItems` according to `"maintain"` (`MAINTAIN_VIEWPORT_ANCHOR`)
 * or `"pinTop"` (`PIN_TOP_IF_AT_TOP`).
 * Under `"maintain"`, `anchorDriftPx` is strictly `0` even when starting at scrollTop 0.
 */
export function prependItems(state, newItems, policy = "maintain") {
    const incoming = Array.isArray(newItems) ? newItems : [];
    const existing = Array.isArray(state?.items) ? state.items : [];
    const defaultH =
        Number.isFinite(state?.defaultItemHeightPx) && state.defaultItemHeightPx > 0
            ? state.defaultItemHeightPx
            : 72;
    const spacing = Number.isFinite(state?.spacingPx) && state.spacingPx >= 0 ? state.spacingPx : 0;
    const oldScrollTop = Math.max(0, Number.isFinite(state?.scrollTopPx) ? state.scrollTopPx : 0);

    let prependedHeightPx = 0;
    for (const item of incoming) {
        const h =
            item !== null &&
            typeof item === "object" &&
            Number.isFinite(item.heightPx) &&
            item.heightPx > 0
                ? item.heightPx
                : defaultH;
        prependedHeightPx += h + spacing;
    }

    const items = [...incoming, ...existing];
    if (incoming.length === 0) {
        return {
            items,
            scrollTopPx: oldScrollTop,
            anchorDriftPx: 0,
            newAboveCount: state?.newAboveCount ?? 0,
            showPill: (state?.newAboveCount ?? 0) > 0,
            defaultItemHeightPx: defaultH,
            spacingPx: spacing,
        };
    }

    const wasAtTop = oldScrollTop <= 0;
    if (policy === "pinTop" && wasAtTop) {
        return {
            items,
            scrollTopPx: 0,
            anchorDriftPx: prependedHeightPx,
            newAboveCount: 0,
            showPill: false,
            defaultItemHeightPx: defaultH,
            spacingPx: spacing,
        };
    }

    // "maintain" (always) or "pinTop" when already scrolled down
    const newAboveCount = (state?.newAboveCount ?? 0) + incoming.length;
    return {
        items,
        scrollTopPx: oldScrollTop + prependedHeightPx,
        anchorDriftPx: 0,
        newAboveCount,
        showPill: newAboveCount > 0,
        defaultItemHeightPx: defaultH,
        spacingPx: spacing,
    };
}

// ---------------------------------------------------------------------------
// 5. Collapsing Hero & Floating Chrome Hysteresis (CollapsingChromeTracker.java)
// ---------------------------------------------------------------------------

export function createChromeState({
    collapseRangePx = 140,
    hideThresholdPx = 24,
    showThresholdPx = 16,
} = {}) {
    return {
        collapseRangePx:
            Number.isFinite(collapseRangePx) && collapseRangePx > 0 ? collapseRangePx : 140,
        hideThresholdPx:
            Number.isFinite(hideThresholdPx) && hideThresholdPx >= 0 ? hideThresholdPx : 24,
        showThresholdPx:
            Number.isFinite(showThresholdPx) && showThresholdPx >= 0 ? showThresholdPx : 16,
        scrollTopPx: 0,
        collapseProgress: 0,
        chromeVisible: true,
        cumulativeDownPx: 0,
        cumulativeUpPx: 0,
    };
}

export function stepChromeScroll(state, scrollTopPx) {
    const offset = Number.isFinite(scrollTopPx) ? Math.max(0, scrollTopPx) : 0;
    const delta = offset - state.scrollTopPx;
    const collapseProgress = offset <= 0 ? 0 : Math.min(1, offset / state.collapseRangePx);

    let chromeVisible = state.chromeVisible;
    let cumulativeDownPx = state.cumulativeDownPx;
    let cumulativeUpPx = state.cumulativeUpPx;

    if (offset <= 0) {
        chromeVisible = true;
        cumulativeDownPx = 0;
        cumulativeUpPx = 0;
    } else if (delta > 0) {
        cumulativeUpPx = 0;
        cumulativeDownPx += delta;
        if (chromeVisible && cumulativeDownPx >= state.hideThresholdPx) {
            chromeVisible = false;
            cumulativeDownPx = 0;
        }
    } else if (delta < 0) {
        cumulativeDownPx = 0;
        cumulativeUpPx += -delta;
        if (!chromeVisible && cumulativeUpPx >= state.showThresholdPx) {
            chromeVisible = true;
            cumulativeUpPx = 0;
        }
    }

    return {
        ...state,
        scrollTopPx: offset,
        collapseProgress,
        chromeVisible,
        cumulativeDownPx,
        cumulativeUpPx,
    };
}

export function snapChromeTarget(state) {
    return state.collapseProgress >= 0.5 ? state.collapseRangePx : 0;
}

// ---------------------------------------------------------------------------
// 7. 3-Layer Parallax Depth (DepthBackdropLayer.java)
// ---------------------------------------------------------------------------

/**
 * Computes 3-layer parallax offsets: `far` (0.25x), `mid` (0.55x), `fore` (1.00x).
 * Under `reducedMotion === true`, `far` and `mid` freeze cleanly at `0`.
 */
export function computeDepthLayers(scrollPx, reducedMotion = false) {
    const safeScroll = Number.isFinite(scrollPx) ? scrollPx : 0;
    const fore = normalizeZero(safeScroll);
    if (reducedMotion) {
        return {
            far: 0,
            mid: 0,
            fore,
            farSpeed: 0.25,
            midSpeed: 0.55,
            foreSpeed: 1,
        };
    }
    return {
        far: normalizeZero((safeScroll * 25) / 100),
        mid: normalizeZero((safeScroll * 55) / 100),
        fore,
        farSpeed: 0.25,
        midSpeed: 0.55,
        foreSpeed: 1,
    };
}
