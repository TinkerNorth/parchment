// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's modern collection mechanics:
 * - GridPinchZoomController.java (focal-anchored continuous column morphing)
 * - DragRangeSelectController.java + ItemGestures.java (2D lasso + quadratic edge auto-scroll)
 * - FoldHingeBounds.java + HingeSpanPolicy.java (book & tabletop hinge splitting)
 * - PrependAnchorPolicy.java (zero-jump prepend anchoring)
 * - CollapsingChromeTracker.java (collapsing hero + hysteretic chrome)
 * - listview/ExtentSumTree.java (run-length compressed B+ SumTree + sparse residual deltas)
 * - DepthBackdropLayer.java (3-layer parallax depth offsets)
 *
 * Zero DOM dependencies.
 */

// ---------------------------------------------------------------------------
// 1. Pinch-to-Zoom Continuous Column Morphing (GridPinchZoomController.java)
// ---------------------------------------------------------------------------

const PINCH_SCALE_PER_TIER = 1.4;
const PINCH_LOG_SCALE_PER_TIER = Math.log(PINCH_SCALE_PER_TIER);
const PINCH_MIN_VISUAL_SCALE = 0.75;
const PINCH_MAX_VISUAL_SCALE = 1.35;

function normalizeZero(value) {
    return value === 0 ? 0 : value;
}

function clamp(value, min, max) {
    if (!Number.isFinite(value)) {
        return min;
    }
    return Math.max(min, Math.min(max, value));
}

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
// 6. 1,000,000-Row Run-Length Compressed B+ ExtentSumTree (ExtentSumTree.java)
// ---------------------------------------------------------------------------

const SUMTREE_MAX_ENTRIES = 32;
const SUMTREE_APPEND_LEFT_SPLIT = 24;

function createRunLeaf() {
    return {
        isLeaf: true,
        lengths: [],
        steps: [],
        rowCount: 0,
        runCount: 0,
        sum: 0n,
    };
}

function refreshRunLeaf(leaf) {
    let rows = 0;
    let sum = 0n;
    for (let i = 0; i < leaf.lengths.length; i++) {
        rows += leaf.lengths[i];
        sum += BigInt(leaf.lengths[i]) * leaf.steps[i];
    }
    leaf.rowCount = rows;
    leaf.runCount = leaf.lengths.length;
    leaf.sum = sum;
}

function createRunInternal() {
    return {
        isLeaf: false,
        childCounts: [],
        childSums: [],
        children: [],
        rowCount: 0,
        runCount: 0,
        sum: 0n,
    };
}

function refreshRunInternal(internal) {
    let rows = 0;
    let runs = 0;
    let sum = 0n;
    internal.childCounts.length = internal.children.length;
    internal.childSums.length = internal.children.length;
    for (let i = 0; i < internal.children.length; i++) {
        const child = internal.children[i];
        internal.childCounts[i] = child.rowCount;
        internal.childSums[i] = child.sum;
        rows += child.rowCount;
        runs += child.runCount;
        sum += child.sum;
    }
    internal.rowCount = rows;
    internal.runCount = runs;
    internal.sum = sum;
}

function appendToRightEdge(node, length, stepBig, runSum) {
    if (node.isLeaf) {
        const last = node.lengths.length - 1;
        if (last >= 0 && node.steps[last] === stepBig) {
            node.lengths[last] += length;
            node.rowCount += length;
            node.sum += runSum;
            return null;
        }
        if (node.lengths.length < SUMTREE_MAX_ENTRIES) {
            node.lengths.push(length);
            node.steps.push(stepBig);
            node.rowCount += length;
            node.runCount += 1;
            node.sum += runSum;
            return null;
        }
        const right = createRunLeaf();
        right.lengths = node.lengths.slice(SUMTREE_APPEND_LEFT_SPLIT);
        right.steps = node.steps.slice(SUMTREE_APPEND_LEFT_SPLIT);
        right.lengths.push(length);
        right.steps.push(stepBig);
        node.lengths.length = SUMTREE_APPEND_LEFT_SPLIT;
        node.steps.length = SUMTREE_APPEND_LEFT_SPLIT;
        refreshRunLeaf(node);
        refreshRunLeaf(right);
        return right;
    }

    const last = node.children.length - 1;
    const child = node.children[last];
    const prevRuns = child.runCount;
    const overflow = appendToRightEdge(child, length, stepBig, runSum);
    if (overflow === null) {
        node.childCounts[last] = child.rowCount;
        node.childSums[last] = child.sum;
        node.rowCount += length;
        node.runCount += child.runCount - prevRuns;
        node.sum += runSum;
        return null;
    }
    if (node.children.length < SUMTREE_MAX_ENTRIES) {
        node.children.push(overflow);
        refreshRunInternal(node);
        return null;
    }
    const right = createRunInternal();
    right.children = node.children.slice(SUMTREE_APPEND_LEFT_SPLIT);
    right.children.push(overflow);
    node.children.length = SUMTREE_APPEND_LEFT_SPLIT;
    refreshRunInternal(node);
    refreshRunInternal(right);
    return right;
}

/**
 * Creates a run-length compressed B+ ExtentSumTree backed by BigInt prefix sums
 * and a sparse residual delta Map<index, deltaPx>.
 */
export function createExtentSumTree(
    rowCount = 1_000_000,
    sectorRows = 5000,
    sectorHeights = [64, 78, 96],
) {
    const totalRows = Math.max(0, Math.trunc(rowCount));
    const safeSectorRows = Math.max(1, Math.trunc(sectorRows));
    const heights =
        Array.isArray(sectorHeights) && sectorHeights.length > 0
            ? sectorHeights.map((h) => Math.max(1, Math.trunc(h)))
            : [64, 78, 96];

    let root = null;
    let height = 0;

    function appendRun(length, stepPx) {
        if (length <= 0 || stepPx <= 0) {
            return;
        }
        const stepBig = BigInt(stepPx);
        const runSum = BigInt(length) * stepBig;
        if (root === null) {
            const leaf = createRunLeaf();
            leaf.lengths.push(length);
            leaf.steps.push(stepBig);
            leaf.rowCount = length;
            leaf.runCount = 1;
            leaf.sum = runSum;
            root = leaf;
            height = 0;
            return;
        }
        const overflow = appendToRightEdge(root, length, stepBig, runSum);
        if (overflow !== null) {
            const newRoot = createRunInternal();
            newRoot.children.push(root, overflow);
            refreshRunInternal(newRoot);
            root = newRoot;
            height += 1;
        }
    }

    let built = 0;
    let sectorIndex = 0;
    while (built < totalRows) {
        const len = Math.min(safeSectorRows, totalRows - built);
        const h = heights[sectorIndex % heights.length];
        appendRun(len, h);
        built += len;
        sectorIndex += 1;
    }

    // Sparse residual deltas: Map<rowIndex, deltaPx (integer)>
    const residuals = new Map();
    let totalResidualDelta = 0n;
    let sortedKeys = [];
    let prefixDeltas = []; // prefixDeltas[i] = sum of deltas for sortedKeys[0..i-1] (BigInt)
    let residualCacheDirty = false;

    function ensureResidualCache() {
        if (!residualCacheDirty) {
            return;
        }
        sortedKeys = Array.from(residuals.keys()).sort((a, b) => a - b);
        prefixDeltas = new Array(sortedKeys.length + 1);
        prefixDeltas[0] = 0n;
        for (let i = 0; i < sortedKeys.length; i++) {
            prefixDeltas[i + 1] = prefixDeltas[i] + BigInt(residuals.get(sortedKeys[i]));
        }
        residualCacheDirty = false;
    }

    function residualPrefixBefore(index) {
        if (residuals.size === 0 || index <= 0) {
            return 0n;
        }
        ensureResidualCache();
        // Lower bound: count of sortedKeys < index
        let lo = 0;
        let hi = sortedKeys.length;
        while (lo < hi) {
            const mid = (lo + hi) >>> 1;
            if (sortedKeys[mid] < index) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return prefixDeltas[lo];
    }

    function baseStepAt(index) {
        if (root === null || index < 0 || index >= totalRows) {
            return 0;
        }
        let remaining = index;
        let node = root;
        while (!node.isLeaf) {
            for (let i = 0; i < node.children.length; i++) {
                const childRows = node.childCounts[i];
                if (remaining < childRows) {
                    node = node.children[i];
                    break;
                }
                remaining -= childRows;
            }
        }
        for (let i = 0; i < node.lengths.length; i++) {
            const runLen = node.lengths[i];
            if (remaining < runLen) {
                return Number(node.steps[i]);
            }
            remaining -= runLen;
        }
        return 0;
    }

    function baseOffsetWithHops(index) {
        if (root === null || index <= 0) {
            return { offset: 0n, hops: root === null ? 0 : 1 };
        }
        if (index >= totalRows) {
            return { offset: root.sum, hops: 1 };
        }
        let remaining = index;
        let offset = 0n;
        let hops = 1;
        let node = root;
        while (!node.isLeaf) {
            for (let i = 0; i < node.children.length; i++) {
                const childRows = node.childCounts[i];
                if (remaining < childRows) {
                    node = node.children[i];
                    hops += 1;
                    break;
                }
                remaining -= childRows;
                offset += node.childSums[i];
            }
        }
        for (let i = 0; i < node.lengths.length; i++) {
            const runLen = node.lengths[i];
            const step = node.steps[i];
            if (remaining < runLen) {
                return { offset: offset + BigInt(remaining) * step, hops };
            }
            remaining -= runLen;
            offset += BigInt(runLen) * step;
        }
        return { offset, hops };
    }

    function baseFindAtOffset(targetBig) {
        if (root === null || totalRows === 0) {
            return { index: -1, itemOffset: 0n, hops: 0 };
        }
        if (targetBig <= 0n) {
            return { index: 0, itemOffset: 0n, hops: 1 };
        }
        if (targetBig >= root.sum) {
            const last = totalRows - 1;
            const lastStep = BigInt(baseStepAt(last));
            return { index: last, itemOffset: lastStep, hops: 1 };
        }
        let remaining = targetBig;
        let cell = 0;
        let hops = 1;
        let node = root;
        while (!node.isLeaf) {
            for (let i = 0; i < node.children.length; i++) {
                const childSum = node.childSums[i];
                if (remaining < childSum) {
                    node = node.children[i];
                    hops += 1;
                    break;
                }
                remaining -= childSum;
                cell += node.childCounts[i];
            }
        }
        for (let i = 0; i < node.lengths.length; i++) {
            const runLen = node.lengths[i];
            const step = node.steps[i];
            const runSum = BigInt(runLen) * step;
            if (remaining < runSum) {
                const offsetInRun = remaining / step;
                const itemOffset = remaining - offsetInRun * step;
                return { index: cell + Number(offsetInRun), itemOffset, hops };
            }
            remaining -= runSum;
            cell += runLen;
        }
        return { index: totalRows - 1, itemOffset: 0n, hops };
    }

    function rowHeight(index) {
        const idx = Math.trunc(index);
        if (idx < 0 || idx >= totalRows) {
            return 0;
        }
        return baseStepAt(idx) + (residuals.get(idx) ?? 0);
    }

    function offsetOfBig(index) {
        const idx = Math.max(0, Math.min(totalRows, Math.trunc(index)));
        const base = baseOffsetWithHops(idx);
        return {
            offset: base.offset + residualPrefixBefore(idx),
            hops: base.hops,
        };
    }

    function offsetOf(index) {
        const idx = Math.max(0, Math.min(totalRows, Math.trunc(index)));
        const res = offsetOfBig(idx);
        return {
            offsetPx: Number(res.offset),
            hops: res.hops,
            runCount: root === null ? 0 : root.runCount,
        };
    }

    function totalExtentBig() {
        return (root === null ? 0n : root.sum) + totalResidualDelta;
    }

    function totalExtentPx() {
        return Number(totalExtentBig());
    }

    function indexAtOffset(offsetPx) {
        const runCount = root === null ? 0 : root.runCount;
        if (root === null || totalRows === 0) {
            return { index: -1, itemOffsetPx: 0, hops: 0, runCount: 0 };
        }
        const safeOffset = Number.isFinite(offsetPx) ? Math.floor(offsetPx) : 0;
        if (safeOffset <= 0) {
            return { index: 0, itemOffsetPx: 0, hops: 1, runCount };
        }
        const target = BigInt(safeOffset);
        const total = totalExtentBig();
        if (target >= total) {
            const last = totalRows - 1;
            const lastOff = offsetOfBig(last);
            return {
                index: last,
                itemOffsetPx: Number(total - lastOff.offset),
                hops: lastOff.hops,
                runCount,
            };
        }

        if (residuals.size === 0) {
            const hit = baseFindAtOffset(target);
            return {
                index: hit.index,
                itemOffsetPx: Number(hit.itemOffset),
                hops: hit.hops,
                runCount,
            };
        }

        // Exact O(log K + log R) search partitioning around sparse residual keys
        ensureResidualCache();
        let lo = 0;
        let hi = sortedKeys.length;
        let totalHops = 0;
        while (lo < hi) {
            const mid = (lo + hi) >>> 1;
            const key = sortedKeys[mid];
            const base = baseOffsetWithHops(key);
            totalHops = Math.max(totalHops, base.hops);
            const startEff = base.offset + prefixDeltas[mid];
            const hEff = BigInt(baseStepAt(key) + residuals.get(key));
            if (target < startEff) {
                hi = mid;
            } else if (target >= startEff + hEff) {
                lo = mid + 1;
            } else {
                return {
                    index: key,
                    itemOffsetPx: Number(target - startEff),
                    hops: Math.max(1, totalHops),
                    runCount,
                };
            }
        }
        // `target` falls strictly between sortedKeys[lo - 1] and sortedKeys[lo]
        // where cumulative residual delta is prefixDeltas[lo]
        const baseTarget = target - prefixDeltas[lo];
        const hit = baseFindAtOffset(baseTarget);
        return {
            index: hit.index,
            itemOffsetPx: Number(hit.itemOffset),
            hops: Math.max(totalHops, hit.hops),
            runCount,
        };
    }

    function patchRowDelta(index, deltaPx) {
        const idx = Math.trunc(index);
        if (idx < 0 || idx >= totalRows || !Number.isFinite(deltaPx)) {
            return { deltaApplied: 0, residualCount: residuals.size };
        }
        const rawDelta = Math.trunc(deltaPx);
        if (rawDelta === 0) {
            return { deltaApplied: 0, residualCount: residuals.size };
        }
        const curH = rowHeight(idx);
        const applied = Math.max(1 - curH, rawDelta);
        if (applied === 0) {
            return { deltaApplied: 0, residualCount: residuals.size };
        }
        const nextResidual = (residuals.get(idx) ?? 0) + applied;
        if (nextResidual === 0) {
            residuals.delete(idx);
        } else {
            residuals.set(idx, nextResidual);
        }
        totalResidualDelta += BigInt(applied);
        residualCacheDirty = true;
        return { deltaApplied: applied, residualCount: residuals.size };
    }

    function visibleWindow(scrollOffsetPx, viewportHeightPx, overscan = 2) {
        if (totalRows === 0 || !Number.isFinite(viewportHeightPx) || viewportHeightPx <= 0) {
            return { firstIndex: -1, lastIndex: -1, items: [] };
        }
        const total = totalExtentPx();
        if (total <= 0) {
            return { firstIndex: -1, lastIndex: -1, items: [] };
        }
        const clampedScroll = clamp(
            Number.isFinite(scrollOffsetPx) ? scrollOffsetPx : 0,
            0,
            Math.max(0, total - 1),
        );
        const startHit = indexAtOffset(clampedScroll);
        const endScroll = Math.min(total - 1, clampedScroll + viewportHeightPx - 1);
        const endHit = indexAtOffset(Math.max(clampedScroll, endScroll));
        const safeOverscan = Math.max(0, Math.trunc(overscan));
        const firstIndex = Math.max(0, startHit.index - safeOverscan);
        const lastIndex = Math.min(totalRows - 1, endHit.index + safeOverscan);

        const items = [];
        let topPx = offsetOf(firstIndex).offsetPx;
        for (let i = firstIndex; i <= lastIndex; i++) {
            const heightPx = rowHeight(i);
            items.push({
                index: i,
                topPx,
                heightPx,
                sector: Math.floor(i / safeSectorRows),
            });
            topPx += heightPx;
        }
        return { firstIndex, lastIndex, items };
    }

    return {
        rowCount: totalRows,
        sectorRows: safeSectorRows,
        sectorHeights: heights,
        get runCount() {
            return root === null ? 0 : root.runCount;
        },
        get treeHeight() {
            return height;
        },
        get residualCount() {
            return residuals.size;
        },
        rowHeight,
        offsetOf,
        indexAtOffset,
        patchRowDelta,
        totalExtentPx,
        visibleWindow,
    };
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
