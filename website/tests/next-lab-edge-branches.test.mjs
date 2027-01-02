// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
    bringCardToFront,
    createCardDeckState,
    dismissTopCard,
    evaluateDeckCard,
    evaluateSpatialPose,
    resetDeck,
    shouldCommitDismiss,
    togglePinCard,
    undoDismiss,
} from "../src/lib/spatial-math.mjs";

import {
    computeIndicatorDrawModel,
    computeScrollingDotEdgeScale,
    createAutoPlayState,
    createCarouselGeometry,
    stepAutoPlay,
} from "../src/lib/carousel-math.mjs";

import {
    applyPinchScale,
    commitPinchTier,
    computeDepthLayers,
    computeEdgeAutoScrollSpeed,
    computeFocalAnchoredScrollTop,
    computeFoldableLayout,
    createChromeState,
    createExtentSumTree,
    createLassoState,
    createPinchZoomState,
    createPrependState,
    endLasso,
    prependItems,
    snapChromeTarget,
    startLasso,
    stepChromeScroll,
    updateLasso,
} from "../src/lib/modern-lab.mjs";

import { clamp, clampProgress, clampUnit, normalizeZero } from "../src/lib/math-utils.mjs";

describe("math-utils.mjs edge cases", () => {
    it("handles non-finite values and -0 normalization cleanly", () => {
        assert.ok(Object.is(normalizeZero(-0), 0));
        assert.equal(normalizeZero(5), 5);
        assert.equal(clamp(NaN, 2, 8), 2);
        assert.equal(clamp(Infinity, 2, 8), 2);
        assert.equal(clamp(10, 2, 8), 8);
        assert.equal(clampUnit(NaN), 0);
        assert.equal(clampUnit(-0.5), 0);
        assert.equal(clampUnit(1.5), 1);
        assert.equal(clampProgress(NaN), 0);
        assert.equal(clampProgress(-2), -1);
        assert.equal(clampProgress(2), 1);
    });
});

describe("spatial-math.mjs — vertical, RTL, culling, density, and invalid input branches", () => {
    it("throws on unknown preset and handles default/non-finite parameters and reducedMotion deck", () => {
        assert.throws(() => evaluateSpatialPose("unknown"), RangeError);
        const def = evaluateSpatialPose("coverflow");
        assert.equal(def.visible, true);
        assert.equal(def.tx, 0);

        const nanPose = evaluateSpatialPose("coverflow", {
            centerDistPx: NaN,
            viewportExtentPx: NaN,
            itemExtentPx: NaN,
        });
        assert.equal(nanPose.visible, true);
        assert.equal(nanPose.tx, 0);

        // reducedMotion deck with itemExtentPx, viewportExtentPx fallback, and zero fallback
        const rmDeckItem = evaluateSpatialPose("deck", {
            reducedMotion: true,
            centerDistPx: 100,
            itemExtentPx: 200,
        });
        assert.equal(rmDeckItem.zOrder, 3.5);
        const rmDeckViewport = evaluateSpatialPose("deck", {
            reducedMotion: true,
            centerDistPx: 100,
            viewportExtentPx: 400,
            itemExtentPx: 0,
        });
        assert.equal(rmDeckViewport.zOrder, 3.75);
        const rmDeckFallback = evaluateSpatialPose("deck", {
            reducedMotion: true,
            centerDistPx: 1,
            viewportExtentPx: 0,
            itemExtentPx: 0,
        });
        assert.equal(rmDeckFallback.zOrder, 3);
    });

    it("covers coverflow vertical axis, slope-clamping, and viewport fallback", () => {
        const vert = evaluateSpatialPose("coverflow", {
            centerDistPx: 120,
            viewportExtentPx: 600,
            itemExtentPx: 220,
            vertical: true,
        });
        assert.equal(vert.tx, 0);
        assert.ok(vert.ty < 0);
        assert.ok(vert.rx > 0);
        assert.equal(vert.ry, 0);

        // Large itemExtentPx triggers pullSlope clamping (maxSlopePerUnitP > maxAllowedSlope)
        const wideItem = evaluateSpatialPose("coverflow", {
            centerDistPx: 150,
            viewportExtentPx: 400,
            itemExtentPx: 800,
        });
        assert.ok(wideItem.tx < 0);

        // viewportExtentPx <= 0 falls back to itemExtentPx (and 1 when both are 0)
        const noVp = evaluateSpatialPose("coverflow", {
            centerDistPx: 50,
            viewportExtentPx: 0,
            itemExtentPx: 200,
        });
        assert.ok(noVp.ry < 0);
        const zeroBoth = evaluateSpatialPose("coverflow", {
            centerDistPx: 0,
            viewportExtentPx: 0,
            itemExtentPx: 0,
        });
        assert.equal(zeroBoth.tx, 0);
    });

    it("covers cylinder vertical orientation, density fallback radius, and culling", () => {
        const vert = evaluateSpatialPose("cylinder", {
            centerDistPx: 100,
            viewportExtentPx: 500,
            itemExtentPx: 200,
            vertical: true,
        });
        assert.equal(vert.tx, 0);
        assert.ok(vert.rx < 0);
        assert.equal(vert.ry, 0);

        const noVpHighDensity = evaluateSpatialPose("cylinder", {
            centerDistPx: 150,
            viewportExtentPx: 0,
            itemExtentPx: 0,
            density: 2.5,
        });
        assert.equal(noVpHighDensity.visible, true);
        assert.ok(noVpHighDensity.ry > 0);

        const culled = evaluateSpatialPose("cylinder", {
            centerDistPx: 2000,
            viewportExtentPx: 400,
            itemExtentPx: 200,
        });
        assert.equal(culled.visible, false);
    });

    it("covers cube vertical/horizontal neutral, positive, negative, and zero-extent fallback", () => {
        const vCenter = evaluateSpatialPose("cube", {
            centerDistPx: 0,
            viewportExtentPx: 400,
            vertical: true,
        });
        assert.equal(vCenter.originY, 0.5);
        assert.equal(vCenter.rx, 0);

        const vPos = evaluateSpatialPose("cube", {
            centerDistPx: 100,
            viewportExtentPx: 400,
            vertical: true,
        });
        assert.equal(vPos.originY, 0);
        assert.ok(vPos.rx < 0);

        const vNeg = evaluateSpatialPose("cube", {
            centerDistPx: -100,
            viewportExtentPx: 400,
            vertical: true,
        });
        assert.equal(vNeg.originY, 1);
        assert.ok(vNeg.rx > 0);

        const hCenter = evaluateSpatialPose("cube", {
            centerDistPx: 0,
            viewportExtentPx: 0,
            itemExtentPx: 0,
            vertical: false,
        });
        assert.equal(hCenter.originX, 0.5);
    });

    it("covers book vertical, RTL, incoming culling, and zero-extent fallback", () => {
        const vOut = evaluateSpatialPose("book", {
            centerDistPx: -80,
            itemExtentPx: 320,
            vertical: true,
        });
        assert.equal(vOut.originY, 0);
        assert.ok(vOut.rx > 0);
        assert.equal(vOut.ty, 80);

        const vIn = evaluateSpatialPose("book", {
            centerDistPx: 80,
            itemExtentPx: 320,
            vertical: true,
        });
        assert.equal(vIn.originY, 0.5);
        assert.equal(vIn.ty, -80);

        const rtlOut = evaluateSpatialPose("book", {
            centerDistPx: 80,
            viewportExtentPx: 320,
            itemExtentPx: 0,
            rtl: true,
        });
        assert.equal(rtlOut.originX, 1);
        assert.ok(rtlOut.ry > 0);

        const rtlInCulled = evaluateSpatialPose("book", {
            centerDistPx: -400,
            viewportExtentPx: 320,
            itemExtentPx: 0,
            rtl: true,
        });
        assert.equal(rtlInCulled.visible, false);

        const zeroFallback = evaluateSpatialPose("book", {
            centerDistPx: 0,
            viewportExtentPx: 0,
            itemExtentPx: 0,
        });
        assert.equal(zeroFallback.visible, true);
    });

    it("covers accordion vertical even/odd and viewport/item fallbacks", () => {
        const vEvenNeg = evaluateSpatialPose("accordion", {
            index: 0,
            centerDistPx: -120,
            viewportExtentPx: 480,
            itemExtentPx: 200,
            vertical: true,
        });
        assert.equal(vEvenNeg.originY, 0);
        assert.ok(vEvenNeg.ty > 0);
        assert.ok(vEvenNeg.rx < 0);

        const vOddPos = evaluateSpatialPose("accordion", {
            index: 1,
            centerDistPx: 120,
            viewportExtentPx: 480,
            itemExtentPx: 0,
            vertical: true,
        });
        assert.equal(vOddPos.originY, 1);
        assert.ok(vOddPos.ty < 0);
        assert.ok(vOddPos.rx > 0);

        const zeroVp = evaluateSpatialPose("accordion", {
            index: 2,
            centerDistPx: 0,
            viewportExtentPx: 0,
            itemExtentPx: 0,
        });
        assert.equal(zeroVp.ty, 0);
    });

    it("covers helix vertical orientation, density scaling, and zero viewport fallback", () => {
        const vert = evaluateSpatialPose("helix", {
            centerDistPx: 150,
            viewportExtentPx: 600,
            vertical: true,
            density: 2,
        });
        assert.ok(vert.tx > 0);
        assert.equal(vert.ty, 0);
        assert.ok(vert.rx > 0);

        const zeroVp = evaluateSpatialPose("helix", {
            centerDistPx: 100,
            viewportExtentPx: 0,
        });
        assert.equal(zeroVp.rx, 0);
        assert.equal(zeroVp.ry, 0);
    });

    it("covers spatial deck vertical, RTL peel/stack, deep culling, and fallbacks", () => {
        const vStack = evaluateSpatialPose("deck", {
            centerDistPx: 200,
            viewportExtentPx: 400,
            itemExtentPx: 0,
            vertical: true,
            density: 2,
        });
        assert.equal(vStack.tx, 0);
        assert.ok(vStack.ty !== 0);
        assert.equal(vStack.visible, true);

        const rtlPeel = evaluateSpatialPose("deck", {
            centerDistPx: 100,
            itemExtentPx: 200,
            rtl: true,
        });
        assert.ok(rtlPeel.rz > 0);
        assert.equal(rtlPeel.visible, true);

        const rtlPeelCulled = evaluateSpatialPose("deck", {
            centerDistPx: 250,
            itemExtentPx: 200,
            rtl: true,
        });
        assert.equal(rtlPeelCulled.visible, false);

        const deepCulled = evaluateSpatialPose("deck", {
            centerDistPx: 900,
            itemExtentPx: 200,
        });
        assert.equal(deepCulled.visible, false);

        const fallbackOne = evaluateSpatialPose("deck", {
            centerDistPx: 0,
            viewportExtentPx: 0,
            itemExtentPx: 0,
        });
        assert.equal(fallbackOne.visible, true);
    });

    it("covers interactive card deck edge branches (normalization, stamps, velocity, undo bounds)", () => {
        assert.deepEqual(createCardDeckState(null).cards, []);
        const mixed = createCardDeckState(["a", { title: "B" }, { id: "c" }], {
            undoCapacity: 1,
        });
        assert.deepEqual(
            mixed.cards.map((c) => c.id),
            ["a", "card-1", "c"],
        );

        // evaluateDeckCard defaults, non-finite inputs, reducedMotion, downward drag fallback, culled depth
        const defCard = evaluateDeckCard(NaN, 0);
        assert.equal(defCard.visible, true);
        assert.equal(defCard.stamp.direction, null);

        const rmTop = evaluateDeckCard(0, 0, {
            dragX: 80,
            dragY: 0,
            reducedMotion: true,
            cardW: NaN,
            cardH: NaN,
        });
        assert.equal(rmTop.rz, 0);
        assert.equal(rmTop.stamp.direction, "RIGHT");

        const downRight = evaluateDeckCard(0, 0, { dragX: 20, dragY: 120 });
        assert.equal(downRight.stamp.direction, "RIGHT");
        const downLeft = evaluateDeckCard(0, 0, { dragX: -20, dragY: 120 });
        assert.equal(downLeft.stamp.direction, "LEFT");
        const pureDown = evaluateDeckCard(0, 0, { dragX: 0, dragY: 120 });
        assert.equal(pureDown.stamp.direction, null);

        const rmBack = evaluateDeckCard(1, 1, { dragX: 80, reducedMotion: true });
        assert.equal(rmBack.rz, 0);
        const culledBack = evaluateDeckCard(4, 2, { visibleDepth: 3 });
        assert.equal(culledBack.visible, false);

        // shouldCommitDismiss: velocity-only commits, disallowed directions, diagonal tie-breakers, NaNs
        assert.equal(shouldCommitDismiss(NaN, NaN, NaN, NaN, NaN, NaN), null);
        assert.equal(shouldCommitDismiss(0, 0, -900, 0, 280, 360), "LEFT");
        assert.equal(shouldCommitDismiss(0, 0, 900, 0, 280, 360), "RIGHT");
        assert.equal(shouldCommitDismiss(0, 0, 0, -900, 280, 360), "UP");
        assert.equal(shouldCommitDismiss(0, 0, 0, 900, 280, 360), null);
        assert.equal(shouldCommitDismiss(0, 200, 0, 0, 280, 360), null);
        assert.equal(shouldCommitDismiss(-150, 0, 0, 0, 280, 360, { allowLeft: false }), null);
        assert.equal(shouldCommitDismiss(150, 0, 0, 0, 280, 360, { allowRight: false }), null);
        assert.equal(shouldCommitDismiss(0, -180, 0, 0, 280, 360, { allowUp: false }), null);
        // Vertical reverse-velocity cancel
        assert.equal(shouldCommitDismiss(0, -200, 0, 500, 280, 360), null);
        // Diagonal commit: horizontal ratio larger vs vertical ratio larger
        assert.equal(shouldCommitDismiss(200, -150, 0, 0, 280, 360), "RIGHT");
        assert.equal(shouldCommitDismiss(120, -300, 0, 0, 280, 360), "UP");

        // dismissTopCard capacity=0, capacity eviction, null/empty guards
        assert.equal(dismissTopCard(null), null);
        const cap0 = createCardDeckState(["x", "y"], { undoCapacity: 0 });
        const afterCap0 = dismissTopCard(cap0);
        assert.equal(afterCap0.undoStack.length, 0);

        let cap1 = dismissTopCard(mixed, "LEFT");
        cap1 = dismissTopCard(cap1, "RIGHT");
        assert.equal(cap1.undoStack.length, 1);
        assert.equal(cap1.undoStack[0].card.id, "card-1");

        assert.equal(undoDismiss(null), null);
        assert.equal(undoDismiss(cap0), cap0);
        assert.equal(bringCardToFront(null, "a"), null);
        assert.equal(bringCardToFront(createCardDeckState(["only"]), "only").cards.length, 1);
        assert.equal(bringCardToFront(mixed, "a"), mixed);
        assert.equal(bringCardToFront(mixed, "missing"), mixed);
        assert.equal(togglePinCard(null, "a"), null);
        const pinned = togglePinCard(mixed, "a");
        assert.equal(pinned.pinnedIds.has("a"), true);
        const unpinned = togglePinCard(pinned, "a");
        assert.equal(unpinned.pinnedIds.has("a"), false);

        const resetNull = resetDeck(null);
        assert.deepEqual(resetNull.cards, []);
        const resetCustom = resetDeck(mixed, ["z"]);
        assert.deepEqual(
            resetCustom.cards.map((c) => c.id),
            ["z"],
        );
    });
});

describe("carousel-math.mjs — geometry, indicator, and auto-play edge branches", () => {
    it("handles unknown preset, empty/degenerate viewports, and all resting/interpolated edges", () => {
        assert.throws(() => createCarouselGeometry({ preset: "nope" }), RangeError);
        const empty = createCarouselGeometry();
        assert.equal(empty.itemCount, 0);
        assert.equal(empty.focalPosition(0), -1);
        assert.equal(empty.focalScroll(2), 0);
        assert.equal(empty.maxFocalIndex(), 0);
        assert.equal(empty.adapterPosition(2), 0);
        assert.deepEqual(empty.visibleSlots(0), []);
        assert.deepEqual(empty.indicatorState(0), {
            pageCount: 0,
            currentPage: 0,
            pageOffsetFraction: 0,
        });
        assert.equal(empty.evaluateSlot(0, NaN).visible, false);

        // Non-finite config inputs and single item
        const one = createCarouselGeometry({
            preset: "centeredHero",
            viewportExtentPx: 400,
            itemCount: 1,
            spacingPx: NaN,
            preferredCardPx: NaN,
            previewPx: NaN,
        });
        assert.equal(one.fullWidth, 400);
        assert.equal(one.focalPosition(10), 0);
        assert.deepEqual(one.indicatorState(10), {
            pageCount: 1,
            currentPage: 0,
            pageOffsetFraction: 0,
        });

        // centeredHero with 0 items, 2 items, tiny viewport (< 2*gap), and >=3 items across all frames
        const ch0 = createCarouselGeometry({
            preset: "centeredHero",
            viewportExtentPx: 0,
            itemCount: 3,
        });
        assert.equal(ch0.fullWidth, 0);

        const ch2 = createCarouselGeometry({
            preset: "centeredHero",
            viewportExtentPx: 400,
            itemCount: 2,
            previewPx: 48,
            spacingPx: 12,
        });
        assert.equal(ch2.symmetricPreviews, false);
        assert.ok(ch2.visibleSlots(0).length === 2);

        const chTight = createCarouselGeometry({
            preset: "centeredHero",
            viewportExtentPx: 4,
            itemCount: 4,
            spacingPx: 2,
            previewPx: 48,
        });
        assert.equal(chTight.symmetricPreviews, false);
        assert.ok(chTight.fullWidth >= 1);

        // Finite centeredHero with symmetricPreviews across frame=0, middle, and last frame (all local offsets)
        const chSym = createCarouselGeometry({
            preset: "centeredHero",
            viewportExtentPx: 400,
            itemCount: 5,
            previewPx: 48,
            spacingPx: 12,
        });
        assert.equal(chSym.symmetricPreviews, true);
        for (const scroll of [
            0,
            chSym.stepPx * 0.4,
            chSym.stepPx * 2,
            chSym.stepPx * 2.5,
            chSym.maxScroll,
        ]) {
            for (let slot = -1; slot <= 6; slot++) {
                chSym.evaluateSlot(slot, scroll, 0.5, slot % 2 === 1);
            }
            chSym.visibleSlots(scroll);
            chSym.indicatorState(scroll);
            chSym.focalPosition(scroll);
        }

        // Circular centeredHero with symmetricPreviews across resting & mid-scroll & negative scroll
        const chCirc = createCarouselGeometry({
            preset: "centeredHero",
            viewportExtentPx: 400,
            itemCount: 5,
            previewPx: 48,
            spacingPx: 12,
            circular: true,
        });
        for (const scroll of [-chCirc.stepPx, 0, chCirc.stepPx * 0.5, chCirc.stepPx * 4.5]) {
            for (let slot = -3; slot <= 6; slot++) {
                chCirc.evaluateSlot(slot, scroll, 0.25, true);
            }
            chCirc.visibleSlots(scroll);
            chCirc.indicatorState(scroll);
            chCirc.focalPosition(scroll);
            chCirc.focalScroll(-2);
        }

        // multiBrowse when all items fit (count === large -> maxScroll === 0) and when count > large
        const mbFits = createCarouselGeometry({
            preset: "multiBrowse",
            viewportExtentPx: 600,
            preferredCardPx: 180,
            itemCount: 2,
            spacingPx: 12,
        });
        assert.equal(mbFits.largeCount, 2);
        assert.equal(mbFits.maxScroll, 0);
        assert.equal(mbFits.maxFocalIndex(), 0);
        assert.equal(mbFits.focalPosition(100), 0);
        assert.deepEqual(mbFits.indicatorState(100), {
            pageCount: 2,
            currentPage: 0,
            pageOffsetFraction: 0,
        });
        assert.equal(mbFits.visibleSlots(0).length, 2);

        // Hero finite at last frame & non-finite scrollPx
        const hero = createCarouselGeometry({
            preset: "hero",
            viewportExtentPx: 400,
            itemCount: 4,
            previewPx: 48,
            spacingPx: 12,
        });
        assert.equal(hero.clampScroll(NaN), 0);
        for (let slot = -1; slot <= 5; slot++) {
            hero.evaluateSlot(slot, hero.maxScroll, 0.5, false);
            hero.evaluateSlot(slot, hero.stepPx * 0.3, 0.5, true);
        }
        // Circular hero resting + mid-scroll
        const heroCirc = createCarouselGeometry({
            preset: "hero",
            viewportExtentPx: 400,
            itemCount: 4,
            previewPx: 48,
            spacingPx: 12,
            circular: true,
        });
        for (let slot = -2; slot <= 6; slot++) {
            heroCirc.evaluateSlot(slot, 0);
            heroCirc.evaluateSlot(slot, heroCirc.stepPx * 0.5);
        }

        // Uncontained & fullScreen circular and edge slots outside viewport
        const uncontainedCirc = createCarouselGeometry({
            preset: "uncontained",
            viewportExtentPx: 400,
            preferredCardPx: 180,
            itemCount: 5,
            spacingPx: 12,
            circular: true,
        });
        assert.equal(uncontainedCirc.evaluateSlot(-5, 0).visible, false);
        assert.equal(uncontainedCirc.evaluateSlot(10, 0).visible, false);
        assert.ok(uncontainedCirc.visibleSlots(-50).length > 0);

        const fullFinite = createCarouselGeometry({
            preset: "fullScreen",
            viewportExtentPx: 400,
            itemCount: 3,
            spacingPx: 16,
        });
        assert.equal(fullFinite.evaluateSlot(0, fullFinite.maxScroll).visible, false);
        assert.equal(fullFinite.evaluateSlot(2, 0).visible, false);
        assert.equal(fullFinite.indicatorState(NaN).currentPage, 0);
    });

    it("covers indicator draw model edge cases across all 4 styles, RTL, single page, and wrap", () => {
        assert.throws(() => computeIndicatorDrawModel({ style: "invalid" }), RangeError);
        assert.equal(computeScrollingDotEdgeScale(NaN), 0);
        assert.equal(computeScrollingDotEdgeScale(-0.5), 0);
        assert.ok(computeScrollingDotEdgeScale(-0.25) > 0);
        assert.ok(computeScrollingDotEdgeScale(0.5) > 0.45);
        assert.ok(computeScrollingDotEdgeScale(1.25) > 0.75);
        assert.equal(computeScrollingDotEdgeScale(2), 1);

        const emptyModel = computeIndicatorDrawModel();
        assert.equal(emptyModel.drawnCount, 0);

        // Single-page and non-finite style dimensions across all 4 styles + RTL
        for (const style of ["worm", "pill", "dots", "segmented"]) {
            const single = computeIndicatorDrawModel({
                style,
                pageCount: 1,
                currentPage: NaN,
                dotDiameterPx: NaN,
                dotSpacingPx: -1,
                pillWidthMultiplier: 0.5,
                rtl: true,
            });
            assert.equal(single.pageCount, 1);
            assert.equal(single.drawnCount, 1);
        }

        // Worm RTL split-wrap at t=0.5 and t=1.0 (rLast=0)
        const wormWrapRtl = computeIndicatorDrawModel({
            style: "worm",
            pageCount: 4,
            currentPage: 3,
            pageOffsetFraction: 0.5,
            circular: true,
            rtl: true,
        });
        assert.equal(wormWrapRtl.worm.splitWrap, true);
        assert.equal(wormWrapRtl.worm.circles.length, 2);

        const wormWrapFull = computeIndicatorDrawModel({
            style: "worm",
            pageCount: 4,
            currentPage: 3,
            pageOffsetFraction: 1,
            circular: true,
        });
        assert.equal(wormWrapFull.worm.circles.length, 1);

        const wormRtl = computeIndicatorDrawModel({
            style: "worm",
            pageCount: 4,
            currentPage: 1,
            pageOffsetFraction: 0.4,
            rtl: true,
        });
        assert.equal(wormRtl.worm.splitWrap, false);

        // Pill RTL + circular wrap
        const pillRtl = computeIndicatorDrawModel({
            style: "pill",
            pageCount: 4,
            currentPage: 3,
            pageOffsetFraction: 0.5,
            circular: true,
            rtl: true,
        });
        assert.equal(pillRtl.pills.length, 4);
        assert.ok(pillRtl.pills[0].x > pillRtl.pills[3].x);

        // Dots small finite RTL + large finite middle + circular RTL
        const dotsSmallRtl = computeIndicatorDrawModel({
            style: "dots",
            pageCount: 5,
            currentPage: 2,
            rtl: true,
        });
        assert.equal(dotsSmallRtl.dots.length, 5);
        const dotsLargeMidRtl = computeIndicatorDrawModel({
            style: "dots",
            pageCount: 15,
            currentPage: 7,
            pageOffsetFraction: 0.5,
            maxVisibleDots: 7,
            rtl: true,
        });
        assert.ok(dotsLargeMidRtl.dots.length > 0);
        const dotsCircRtl = computeIndicatorDrawModel({
            style: "dots",
            pageCount: 10,
            currentPage: 0,
            pageOffsetFraction: 0.25,
            circular: true,
            rtl: true,
        });
        assert.ok(dotsCircRtl.dots.length > 0);

        // Segmented explicit width (tight width forcing effectiveGap=0), RTL, and normalizedOffset fallback
        const segTight = computeIndicatorDrawModel({
            style: "segmented",
            pageCount: 4,
            currentPage: 1,
            pageOffsetFraction: 0.6,
            segmentProgress: 0,
            totalWidthPx: 20,
            dotSpacingPx: 10,
            rtl: true,
        });
        assert.equal(segTight.segments[1].fillFraction, 0.6);
        assert.ok(segTight.segments[0].x > segTight.segments[3].x);
    });

    it("covers auto-play edge cases (invalid config, <=1 page, pingPong reverse-to-forward, stoppedAtEnd)", () => {
        const badCfg = createAutoPlayState({
            intervalMs: -10,
            resumeDelayMs: -5,
            loopMode: "pingPong",
        });
        assert.equal(badCfg.intervalMs, 4000);
        assert.equal(badCfg.resumeDelayMs, 1500);

        const single = stepAutoPlay(badCfg, 5000, { pageCount: 1 });
        assert.equal(single.running, false);

        // pingPong from 0 -> 1 -> 0 -> 1 (exercises both direction reversals)
        const pp = createAutoPlayState({ intervalMs: 1000, loopMode: "pingPong", initialPage: 0 });
        assert.equal(stepAutoPlay(pp, 1000, { pageCount: 2 }).advanceTo, 1);
        assert.equal(stepAutoPlay(pp, 1000, { pageCount: 2 }).advanceTo, 0);
        assert.equal(stepAutoPlay(pp, 1000, { pageCount: 2 }).advanceTo, 1);

        // non-finite dtMs and stoppedAtEnd sticky state
        const stopState = createAutoPlayState({
            intervalMs: 1000,
            loopMode: "stop",
            initialPage: 1,
        });
        assert.equal(stepAutoPlay(stopState, NaN, { pageCount: 2 }).advanceTo, null);
        assert.equal(stepAutoPlay(stopState, 1000, { pageCount: 2 }).running, false);
        assert.equal(stopState.stoppedAtEnd, true);
        assert.equal(stepAutoPlay(stopState, 1000, { pageCount: 2 }).running, false);
    });
});

describe("modern-lab.mjs — pinch, lasso, foldable, prepend, chrome, SumTree, depth edge branches", () => {
    it("covers pinch-to-zoom fallbacks and reducedMotion", () => {
        assert.deepEqual(createPinchZoomState(null).tiers, [1, 2, 3, 4]);
        assert.deepEqual(createPinchZoomState([2, 2, -1, NaN]).tiers, [1, 2, 3, 4]);
        const s0 = createPinchZoomState([1, 2, 4], 2);
        const badScale = applyPinchScale(s0, -1);
        assert.equal(badScale.tierChanged, false);
        const rmScale = applyPinchScale(s0, 1.5, { reducedMotion: true });
        assert.equal(rmScale.visualScale, 1);
        const committedSame = commitPinchTier(rmScale);
        assert.equal(committedSame.pinching, false);

        assert.equal(
            computeFocalAnchoredScrollTop({
                oldCols: 2,
                newCols: 0,
                focalIndex: 4,
                focalViewportOffsetY: NaN,
                rowHeightOld: 100,
                rowHeightNew: NaN,
                spacingPx: -5,
            }),
            200,
        );
        assert.equal(
            computeFocalAnchoredScrollTop({
                oldCols: 0,
                newCols: 0,
                focalIndex: 0,
                focalViewportOffsetY: 0,
                rowHeightOld: 0,
                rowHeightNew: 0,
            }),
            0,
        );
    });

    it("covers lasso unchecking, inactive update, and edge auto-scroll invalid/narrow inputs", () => {
        const idle = createLassoState([1, 2, 3]);
        assert.equal(updateLasso(idle, 2), idle);
        // Start lasso on an already-checked item -> unchecks range
        const started = startLasso(idle, 2);
        assert.equal(started.targetChecked, false);
        assert.equal(started.checked.has(2), false);
        const dragged = updateLasso(started, 3);
        assert.equal(dragged.checked.has(3), false);
        assert.equal(dragged.checked.has(1), true);
        const ended = endLasso(dragged);
        assert.equal(ended.active, false);

        assert.equal(computeEdgeAutoScrollSpeed(NaN, 400), 0);
        assert.equal(computeEdgeAutoScrollSpeed(10, 0), 0);
        assert.equal(computeEdgeAutoScrollSpeed(10, 400, 0), 0);
        assert.equal(computeEdgeAutoScrollSpeed(10, 400, 48, 0), 0);
        assert.equal(computeEdgeAutoScrollSpeed(200, 400, 48, 960), 0);
    });

    it("covers foldable hinge degenerate widths, single-lane split, and all span policies", () => {
        const flatDef = computeFoldableLayout();
        assert.equal(flatDef.posture, "flat");
        const nanDims = computeFoldableLayout("book", {
            widthPx: NaN,
            heightPx: NaN,
            hingeWidthPx: NaN,
            totalLanes: NaN,
            bannerHeightPx: NaN,
        });
        assert.equal(nanDims.leftLanes, 1);

        // Hinge consumes entire width (leftW === 0 && rightW === 0)
        const fullHinge = computeFoldableLayout("book", {
            widthPx: 24,
            hingeWidthPx: 40,
            totalLanes: 4,
            spanPolicy: "right",
        });
        assert.equal(fullHinge.leftLanes, 4);
        assert.equal(fullHinge.bannerRect.x, fullHinge.rightPane.x);

        // Odd width with hinge leaving leftW=0, rightW=1
        const zeroLeft = computeFoldableLayout("book", {
            widthPx: 25,
            hingeWidthPx: 24,
            totalLanes: 2,
            spanPolicy: "across",
        });
        assert.equal(zeroLeft.leftLanes, 0);
        assert.equal(zeroLeft.rightLanes, 2);
        assert.equal(zeroLeft.bannerRect.width, 25);

        // Single lane in book posture (leftW >= rightW -> left=1)
        const oneLane = computeFoldableLayout("book", {
            widthPx: 600,
            hingeWidthPx: 24,
            totalLanes: 1,
        });
        assert.equal(oneLane.leftLanes, 1);
        assert.equal(oneLane.rightLanes, 0);

        // Single lane with odd width where rightW > leftW
        const oneLaneRight = computeFoldableLayout("book", {
            widthPx: 601,
            hingeWidthPx: 24,
            totalLanes: 1,
        });
        assert.equal(oneLaneRight.leftLanes, 0);
        assert.equal(oneLaneRight.rightLanes, 1);
    });

    it("covers prependItems, chrome hysteresis, and depth layer edge branches", () => {
        const pDef = createPrependState();
        assert.equal(pDef.defaultItemHeightPx, 72);
        const pBad = createPrependState([], {
            scrollTopPx: NaN,
            defaultItemHeightPx: -1,
            spacingPx: -2,
        });
        assert.equal(pBad.defaultItemHeightPx, 72);
        assert.equal(pBad.spacingPx, 0);

        // Empty incoming preserves state cleanly
        const emptyPrep = prependItems(pBad, null);
        assert.equal(emptyPrep.anchorDriftPx, 0);
        assert.equal(emptyPrep.showPill, false);

        // Primitive items use defaultItemHeightPx; pinTop when scrolled > 0 maintains anchor
        const scrolled = createPrependState([{ id: "old" }], { scrollTopPx: 140 });
        const prepScrolled = prependItems(scrolled, ["raw-item", null], "pinTop");
        assert.equal(prepScrolled.anchorDriftPx, 0);
        assert.equal(prepScrolled.scrollTopPx, 140 + 144);
        assert.equal(prepScrolled.showPill, true);

        // Missing state object falls back safely
        const fromNull = prependItems(null, [{ heightPx: 50 }]);
        assert.equal(fromNull.scrollTopPx, 50);

        // Chrome state invalid options, no-op delta, below-threshold hysteresis, and scroll-to-0 reset
        const cBad = createChromeState({
            collapseRangePx: 0,
            hideThresholdPx: -1,
            showThresholdPx: -1,
        });
        assert.equal(cBad.collapseRangePx, 140);
        let c = createChromeState({
            collapseRangePx: 100,
            hideThresholdPx: 20,
            showThresholdPx: 15,
        });
        c = stepChromeScroll(c, 10); // down < threshold -> still visible
        assert.equal(c.chromeVisible, true);
        c = stepChromeScroll(c, 10); // delta === 0 -> unchanged
        assert.equal(c.chromeVisible, true);
        c = stepChromeScroll(c, 30); // total down >= 20 -> hidden
        assert.equal(c.chromeVisible, false);
        c = stepChromeScroll(c, 45); // already hidden, scrolling further down
        assert.equal(c.chromeVisible, false);
        c = stepChromeScroll(c, 38); // up < threshold -> still hidden
        assert.equal(c.chromeVisible, false);
        c = stepChromeScroll(c, NaN); // resets to 0 -> visible
        assert.equal(c.chromeVisible, true);
        assert.equal(snapChromeTarget(c), 0);

        // Depth layers with non-finite scroll
        const dNan = computeDepthLayers(NaN);
        assert.equal(dNan.far, 0);
        assert.equal(dNan.fore, 0);
    });

    it("covers ExtentSumTree empty tree, merged runs, internal node split, residual removal, and boundaries", () => {
        const empty = createExtentSumTree(0, 10, []);
        assert.equal(empty.runCount, 0);
        assert.equal(empty.rowHeight(0), 0);
        assert.deepEqual(empty.offsetOf(0), { offsetPx: 0, hops: 0, runCount: 0 });
        assert.deepEqual(empty.indexAtOffset(50), {
            index: -1,
            itemOffsetPx: 0,
            hops: 0,
            runCount: 0,
        });
        assert.deepEqual(empty.visibleWindow(0, 400), { firstIndex: -1, lastIndex: -1, items: [] });

        // Uniform height merges all sectors into a single run
        const merged = createExtentSumTree(500, 100, [50]);
        assert.equal(merged.runCount, 1);
        assert.equal(merged.rowHeight(-1), 0);
        assert.equal(merged.rowHeight(500), 0);
        assert.equal(merged.offsetOf(500).offsetPx, 25000);
        assert.equal(merged.indexAtOffset(NaN).index, 0);
        assert.equal(merged.indexAtOffset(999999).index, 499);

        // Many distinct alternating runs (> 32 * 32) forces internal B+ node splits (treeHeight >= 2)
        const deep = createExtentSumTree(1200, 1, [40, 50]);
        assert.ok(deep.treeHeight >= 2);
        assert.equal(deep.offsetOf(1199).offsetPx, deep.totalExtentPx() - deep.rowHeight(1199));
        const hitDeep = deep.indexAtOffset(deep.offsetOf(850).offsetPx + 5);
        assert.equal(hitDeep.index, 850);
        assert.equal(hitDeep.itemOffsetPx, 5);

        // Residual patches: invalid inputs, floor clamping to height 1, exact hit on patched row, and deletion to 0
        assert.equal(deep.patchRowDelta(-1, 10).deltaApplied, 0);
        assert.equal(deep.patchRowDelta(5, NaN).deltaApplied, 0);
        assert.equal(deep.patchRowDelta(5, 0).deltaApplied, 0);
        const shrink = deep.patchRowDelta(10, -500); // row 10 has height 40 -> applied -39 -> height 1
        assert.equal(shrink.deltaApplied, -39);
        assert.equal(deep.rowHeight(10), 1);
        assert.equal(deep.patchRowDelta(10, -10).deltaApplied, 0); // already height 1

        deep.patchRowDelta(500, 30);
        const onPatchedOffset = deep.offsetOf(500).offsetPx;
        const onPatchedHit = deep.indexAtOffset(onPatchedOffset + 10);
        assert.equal(onPatchedHit.index, 500);
        assert.equal(onPatchedHit.itemOffsetPx, 10);

        const beforeFirstResidual = deep.indexAtOffset(deep.offsetOf(2).offsetPx + 3);
        assert.equal(beforeFirstResidual.index, 2);

        // Revert patch back to net 0 deletes residual entry
        deep.patchRowDelta(500, -30);
        deep.patchRowDelta(10, 39);
        assert.equal(deep.residualCount, 0);

        // visibleWindow invalid viewport and non-finite scroll
        assert.deepEqual(deep.visibleWindow(0, 0), { firstIndex: -1, lastIndex: -1, items: [] });
        const winNan = deep.visibleWindow(NaN, 200);
        assert.equal(winNan.firstIndex, 0);
    });
});
