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

export {
    applyPinchScale,
    commitPinchTier,
    computeEdgeAutoScrollSpeed,
    computeFocalAnchoredScrollTop,
    computeFoldableLayout,
    createLassoState,
    createPinchZoomState,
    endLasso,
    startLasso,
    updateLasso,
} from "./modern/gestures-and-layout.mjs";
export {
    computeDepthLayers,
    createChromeState,
    createPrependState,
    prependItems,
    snapChromeTarget,
    stepChromeScroll,
} from "./modern/scroll-and-depth.mjs";
export { createExtentSumTree } from "./modern/extent-sum-tree.mjs";
