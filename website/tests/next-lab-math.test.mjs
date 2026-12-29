// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { describe, test } from "node:test";
import {
    SPATIAL_PRESETS,
    SPATIAL_PRESET_META,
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
    CAROUSEL_PRESETS,
    CAROUSEL_PRESET_META,
    INDICATOR_STYLES,
    INDICATOR_STYLE_META,
    computeIndicatorDrawModel,
    computeScrollingDotEdgeScale,
    createAutoPlayState,
    createCarouselGeometry,
    floorDiv,
    floorMod,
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
import {
    createFrameScheduler,
    createReducedMotionController,
    stepCriticallyDampedSpring,
} from "../src/scripts/lab-runtime.js";

function approx(actual, expected, eps = 1e-6, label = "") {
    assert.ok(
        Math.abs(actual - expected) <= eps,
        `${label ? `${label}: ` : ""}expected ${actual} to be within ${eps} of ${expected}`,
    );
}

// ===========================================================================
// 1. spatial-math.mjs
// ===========================================================================

describe("spatial-math.mjs — presets & evaluateSpatialPose", () => {
    test("exports exact SPATIAL_PRESETS and complete metadata", () => {
        assert.deepEqual(SPATIAL_PRESETS, [
            "coverflow",
            "cylinder",
            "cube",
            "book",
            "accordion",
            "helix",
            "deck",
        ]);
        for (const preset of SPATIAL_PRESETS) {
            assert.equal(SPATIAL_PRESET_META[preset].id, preset);
            assert.ok(SPATIAL_PRESET_META[preset].label.length > 0);
            assert.ok(SPATIAL_PRESET_META[preset].javaFactory.startsWith("CardTransformPresets."));
        }
        assert.throws(() => evaluateSpatialPose("unknown"), RangeError);
    });

    test("reducedMotion returns exact neutral identity pose across all presets", () => {
        for (const preset of SPATIAL_PRESETS) {
            const pose = evaluateSpatialPose(preset, {
                index: 2,
                centerDistPx: 160,
                viewportExtentPx: 640,
                itemExtentPx: 240,
                reducedMotion: true,
            });
            const expectedZOrder =
                preset === "deck" ? Math.max(0, 4 - Math.abs(160 / 240)) : 1 - 160 / 640;
            assert.deepEqual(pose, {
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
                zOrder: expectedZOrder,
                dimAlpha: 0,
                specular: 0,
                visible: true,
            });
        }

        // Deck reduced-motion zOrder matches CardTransformPresets.java: max(0, visibleDepth - |signedDepth|)
        const deckCenter = evaluateSpatialPose("deck", {
            centerDistPx: 0,
            viewportExtentPx: 640,
            itemExtentPx: 240,
            reducedMotion: true,
        });
        assert.equal(deckCenter.zOrder, 4);
        const deckFar = evaluateSpatialPose("deck", {
            centerDistPx: 1200,
            viewportExtentPx: 640,
            itemExtentPx: 240,
            reducedMotion: true,
        });
        assert.equal(deckFar.zOrder, 0);
    });

    test("coverflow matches CardTransformPresets.coverFlow3D() exactly", () => {
        const center = evaluateSpatialPose("coverflow", {
            centerDistPx: 0,
            viewportExtentPx: 600,
            itemExtentPx: 240,
        });
        assert.equal(center.tx, 0);
        assert.equal(center.sx, 1);
        assert.equal(center.ry, 0);
        assert.equal(center.alpha, 1);
        assert.equal(center.zOrder, 1);
        assert.equal(center.dimAlpha, 0);
        approx(center.specular, 0.14);
        assert.equal(center.visible, true);

        const right = evaluateSpatialPose("coverflow", {
            centerDistPx: 150,
            viewportExtentPx: 600,
            itemExtentPx: 240,
        });
        // p = 150 / 300 = 0.5
        approx(right.ry, -21);
        approx(right.sx, 1 - 0.22 * 0.5);
        approx(right.sy, right.sx);
        approx(right.alpha, 1 - 0.35 * 0.5);
        approx(right.zOrder, 0.5);
        approx(right.dimAlpha, 0.16);
        approx(right.specular, 0);
        // Inward pull is negative for positive centerDistPx
        assert.ok(right.tx < 0);

        const vert = evaluateSpatialPose("coverflow", {
            centerDistPx: 150,
            viewportExtentPx: 600,
            itemExtentPx: 240,
            vertical: true,
        });
        approx(vert.rx, 21);
        assert.equal(vert.ry, 0);
        assert.equal(vert.tx, 0);
        approx(vert.ty, right.tx);
    });

    test("cylinder matches CardTransformPresets.cylindricalWheel() with 90-degree culling", () => {
        const viewport = 600;
        const item = 200;
        const radius = Math.max(viewport * 0.65, item * 1.15); // 390
        const dist = 195; // theta = 0.5 rad
        const pose = evaluateSpatialPose("cylinder", {
            centerDistPx: dist,
            viewportExtentPx: viewport,
            itemExtentPx: item,
        });
        const theta = dist / radius;
        const cos = Math.cos(theta);
        approx(pose.tx, radius * Math.sin(theta) - dist);
        approx(pose.ry, (theta * 180) / Math.PI);
        approx(pose.sx, 0.72 + 0.28 * cos);
        approx(pose.alpha, cos);
        approx(pose.zOrder, cos);
        approx(pose.dimAlpha, (1 - cos) * 0.35);
        assert.equal(pose.visible, true);

        // Past 90 degrees (theta >= pi/2) -> back-face culled
        const culled = evaluateSpatialPose("cylinder", {
            centerDistPx: radius * (Math.PI * 0.5) + 1,
            viewportExtentPx: viewport,
            itemExtentPx: item,
        });
        assert.equal(culled.visible, false);
        assert.equal(culled.alpha, 0);
        assert.equal(culled.zOrder, -1);
    });

    test("cube pivots on inner shared edges (0 vs 1) and culls at |t| >= 1", () => {
        const right = evaluateSpatialPose("cube", {
            centerDistPx: 150,
            viewportExtentPx: 300,
            itemExtentPx: 300,
        });
        assert.equal(right.originX, 0);
        approx(right.ry, 45);
        approx(right.dimAlpha, 0.2);
        approx(right.zOrder, 0.5);
        assert.equal(right.visible, true);

        const left = evaluateSpatialPose("cube", {
            centerDistPx: -150,
            viewportExtentPx: 300,
            itemExtentPx: 300,
        });
        assert.equal(left.originX, 1);
        approx(left.ry, -45);

        const vert = evaluateSpatialPose("cube", {
            centerDistPx: 150,
            viewportExtentPx: 300,
            itemExtentPx: 300,
            vertical: true,
        });
        assert.equal(vert.originY, 0);
        approx(vert.rx, -45);

        const culled = evaluateSpatialPose("cube", {
            centerDistPx: 300,
            viewportExtentPx: 300,
            itemExtentPx: 300,
        });
        assert.equal(culled.visible, false);
        assert.equal(culled.alpha, 0);
    });

    test("book lifts outgoing leaf around leading spine, respects RTL, and culls past 90 degrees", () => {
        const outgoing = evaluateSpatialPose("book", {
            centerDistPx: -60,
            viewportExtentPx: 400,
            itemExtentPx: 240,
        });
        // flip = 60 / 240 = 0.25 -> ry = -45, originX = 0, tx = +60
        assert.equal(outgoing.originX, 0);
        approx(outgoing.tx, 60);
        approx(outgoing.ry, -45);
        approx(outgoing.zOrder, 1.75);
        approx(outgoing.dimAlpha, 0.25 * 0.35 * 0.5);
        assert.equal(outgoing.visible, true);

        // Outgoing past 90 deg (flip >= 0.5) -> culled
        const culledOut = evaluateSpatialPose("book", {
            centerDistPx: -120,
            viewportExtentPx: 400,
            itemExtentPx: 240,
        });
        assert.equal(culledOut.visible, false);

        // Incoming leaf stays flat underneath
        const incoming = evaluateSpatialPose("book", {
            centerDistPx: 120,
            viewportExtentPx: 400,
            itemExtentPx: 240,
        });
        assert.equal(incoming.ry, 0);
        approx(incoming.tx, -120);
        approx(incoming.zOrder, 0.5);
        approx(incoming.dimAlpha, 0.5 * 0.35);
        assert.equal(incoming.visible, true);

        // RTL mirrors spine to right edge (originX = 1) and flips sign
        const rtlOutgoing = evaluateSpatialPose("book", {
            centerDistPx: 60,
            viewportExtentPx: 400,
            itemExtentPx: 240,
            rtl: true,
        });
        assert.equal(rtlOutgoing.originX, 1);
        approx(rtlOutgoing.ry, 45);
        approx(rtlOutgoing.tx, -60);
    });

    test("accordion alternates even/odd pivots with opposing folds and foreshortening pull", () => {
        const evenLeft = evaluateSpatialPose("accordion", {
            index: 0,
            centerDistPx: -150,
            viewportExtentPx: 600,
            itemExtentPx: 200,
        });
        const oddRight = evaluateSpatialPose("accordion", {
            index: 1,
            centerDistPx: 150,
            viewportExtentPx: 600,
            itemExtentPx: 200,
        });
        const foldDeg = 0.5 * 65;
        const expectedPull = (1 - Math.cos((foldDeg * Math.PI) / 180)) * 200;

        assert.equal(evenLeft.originX, 0);
        approx(evenLeft.ry, foldDeg);
        approx(evenLeft.tx, expectedPull);
        approx(evenLeft.dimAlpha, 0.5 * 0.35);

        assert.equal(oddRight.originX, 1);
        approx(oddRight.ry, -foldDeg);
        approx(oddRight.tx, -expectedPull);
    });

    test("helix computes sinusoidal cross-axis arc, focal scale, 3D twist, and specular", () => {
        const center = evaluateSpatialPose("helix", {
            centerDistPx: 0,
            viewportExtentPx: 600,
        });
        assert.equal(center.ty, 0);
        approx(center.sx, 1);
        approx(center.alpha, 1);
        approx(center.specular, 0.12);

        const edge = evaluateSpatialPose("helix", {
            centerDistPx: 300,
            viewportExtentPx: 600,
        });
        // p = 1 -> crossArc = sin(pi/2)*28 = 28, focus = cos(pi/2) = 0
        approx(edge.ty, 28);
        approx(edge.sx, 0.78);
        approx(edge.alpha, 0.55);
        approx(edge.ry, -28);
        approx(edge.rx, 14);
        approx(edge.rz, 28 * 0.45);
        approx(edge.dimAlpha, 0.24);
        approx(edge.specular, 0);
    });

    test("spatial deck preset anchors trailing cards behind front and peels leading card", () => {
        const behind = evaluateSpatialPose("deck", {
            centerDistPx: 200,
            viewportExtentPx: 600,
            itemExtentPx: 200,
        });
        // signedDepth = 1, scale = 0.94, peek = 16 + 0.5 * 200 * 0.06 = 22
        approx(behind.sx, 0.94);
        approx(behind.tx, -200 + 22);
        approx(behind.rz, 2.5);
        assert.equal(behind.visible, true);

        const peeled = evaluateSpatialPose("deck", {
            centerDistPx: -100,
            viewportExtentPx: 600,
            itemExtentPx: 200,
        });
        approx(peeled.rz, -6);
        approx(peeled.alpha, 0.5);
        assert.ok(peeled.zOrder > behind.zOrder);
    });
});

describe("spatial-math.mjs — interactive card deck", () => {
    const sampleItems = [
        { id: "c0", title: "Lighthouse" },
        { id: "c1", title: "Basalt Arch" },
        { id: "c2", title: "Red Wharf" },
        { id: "c3", title: "Tide Pool" },
        { id: "c4", title: "Sea Stacks" },
    ];

    test("evaluateDeckCard applies exact shrinkage-compensated offsetY and alternating fan rotation", () => {
        const cardH = 360;
        const top = evaluateDeckCard(0, 0, { dragX: 70, dragY: -10, cardW: 280, cardH });
        assert.equal(top.tx, 70);
        assert.equal(top.ty, -10);
        approx(top.rz, (70 / 280) * 16);
        assert.equal(top.scale, 1);
        assert.equal(top.stamp.direction, "RIGHT");
        assert.ok(top.stamp.alpha > 0.6);

        const bg1Even = evaluateDeckCard(1, 2, { dragX: 0, dragY: 0, cardW: 280, cardH });
        const expectedScale1 = 1 - 1 * 0.06;
        const expectedOffsetY1 = 1 * 18 + cardH * (1 - expectedScale1) * 0.5;
        approx(bg1Even.scale, expectedScale1);
        approx(bg1Even.ty, expectedOffsetY1);
        approx(bg1Even.rz, 2.5); // even cardIndex -> +fanDeg
        assert.equal(bg1Even.visible, true);

        const bg2Odd = evaluateDeckCard(2, 3, { dragX: 0, dragY: 0, cardW: 280, cardH });
        const expectedScale2 = 1 - 2 * 0.06;
        const expectedOffsetY2 = 2 * 18 + cardH * (1 - expectedScale2) * 0.5;
        approx(bg2Odd.scale, expectedScale2);
        approx(bg2Odd.ty, expectedOffsetY2);
        approx(bg2Odd.rz, -5); // odd cardIndex -> -2 * fanDeg
        assert.equal(bg2Odd.visible, true);

        // Live drag promotion: full threshold drag promotes depth 1 toward scale 1 & offsetY 0
        const promoted = evaluateDeckCard(1, 2, { dragX: 120, dragY: 0, cardW: 280, cardH });
        approx(promoted.scale, 1);
        approx(promoted.ty, 0);
        approx(promoted.rz, 0);

        // Depth >= visibleDepth culled at rest
        const culled = evaluateDeckCard(3, 3, {
            dragX: 0,
            dragY: 0,
            cardW: 280,
            cardH,
            visibleDepth: 3,
        });
        assert.equal(culled.visible, false);
        assert.equal(culled.alpha, 0);

        // Reduced motion zeroes tilt & fan rotation and freezes background promotion
        const reducedTop = evaluateDeckCard(0, 0, {
            dragX: 100,
            dragY: 0,
            cardW: 280,
            cardH,
            reducedMotion: true,
        });
        assert.equal(reducedTop.rz, 0);
        const reducedBg = evaluateDeckCard(1, 2, {
            dragX: 120,
            dragY: 0,
            cardW: 280,
            cardH,
            reducedMotion: true,
        });
        assert.equal(reducedBg.rz, 0);
        approx(reducedBg.scale, expectedScale1);
    });

    test("shouldCommitDismiss handles distance, fling velocity, UP, and reverse-cancel", () => {
        const cardW = 280;
        const cardH = 360;
        // Distance threshold: 280 * 0.38 = 106.4
        assert.equal(shouldCommitDismiss(110, 0, 0, 0, cardW, cardH), "RIGHT");
        assert.equal(shouldCommitDismiss(-110, 0, 0, 0, cardW, cardH), "LEFT");
        assert.equal(shouldCommitDismiss(0, -140, 0, 0, cardW, cardH), "UP");
        // Sub-threshold snap back
        assert.equal(shouldCommitDismiss(50, -30, 100, -50, cardW, cardH), null);
        // Fast fling commits even below distance threshold
        assert.equal(shouldCommitDismiss(20, 0, 800, 0, cardW, cardH), "RIGHT");
        assert.equal(shouldCommitDismiss(-20, 0, -800, 0, cardW, cardH), "LEFT");
        assert.equal(shouldCommitDismiss(0, -20, 0, -800, cardW, cardH), "UP");
        // Reverse-velocity cancel blocks dismissal when pulling back sharply
        assert.equal(shouldCommitDismiss(120, 0, -400, 0, cardW, cardH), null);
        // Downward drag does not commit by default
        assert.equal(shouldCommitDismiss(0, 200, 0, 900, cardW, cardH), null);
    });

    test("dismissTopCard, undoDismiss, bringCardToFront, togglePinCard, and resetDeck", () => {
        let deck = createCardDeckState(sampleItems, { undoCapacity: 2 });
        assert.equal(deck.cards.length, 5);

        deck = dismissTopCard(deck, "RIGHT");
        deck = dismissTopCard(deck, "LEFT");
        deck = dismissTopCard(deck, "UP");
        assert.equal(deck.cards.length, 2);
        assert.equal(deck.cards[0].id, "c3");
        // Bounded undo stack capped at capacity 2
        assert.equal(deck.undoStack.length, 2);
        assert.equal(deck.undoStack[0].card.id, "c1");
        assert.equal(deck.undoStack[1].card.id, "c2");

        // Undo LIFO restores c2 then c1
        deck = undoDismiss(deck);
        assert.equal(deck.cards[0].id, "c2");
        assert.equal(deck.undoStack.length, 1);

        // Bring peeking background card c4 to front
        deck = bringCardToFront(deck, "c4");
        assert.equal(deck.cards[0].id, "c4");
        assert.equal(deck.cards[1].id, "c2");

        // Toggle pin immutably
        const beforePin = deck;
        deck = togglePinCard(deck, "c4");
        assert.equal(beforePin.pinnedIds.has("c4"), false);
        assert.equal(deck.pinnedIds.has("c4"), true);
        deck = togglePinCard(deck, "c4");
        assert.equal(deck.pinnedIds.has("c4"), false);

        // Reset restores initial deck cleanly
        deck = togglePinCard(deck, "c2");
        deck = resetDeck(deck, sampleItems);
        assert.equal(deck.cards.length, 5);
        assert.equal(deck.cards[0].id, "c0");
        assert.equal(deck.undoStack.length, 0);
        assert.equal(deck.pinnedIds.size, 0);
    });
});

// ===========================================================================
// 2. carousel-math.mjs
// ===========================================================================

describe("carousel-math.mjs — geometry, indicators, and auto-play", () => {
    test("exports presets, styles, metadata, and exact floorDiv/floorMod", () => {
        assert.deepEqual(CAROUSEL_PRESETS, [
            "hero",
            "multiBrowse",
            "centeredHero",
            "uncontained",
            "fullScreen",
        ]);
        assert.deepEqual(INDICATOR_STYLES, ["worm", "pill", "dots", "segmented"]);
        for (const p of CAROUSEL_PRESETS) assert.equal(CAROUSEL_PRESET_META[p].id, p);
        for (const s of INDICATOR_STYLES) assert.equal(INDICATOR_STYLE_META[s].id, s);

        assert.equal(floorDiv(-1, 5), -1);
        assert.equal(floorDiv(-5, 5), -1);
        assert.equal(floorDiv(-6, 5), -2);
        assert.equal(floorMod(-1, 5), 4);
        assert.equal(floorMod(-5, 5), 0);
        assert.equal(floorMod(7, 5), 2);
    });

    test("hero, multiBrowse, centeredHero, uncontained, and fullScreen match CarouselGeometry.java", () => {
        // HERO: width 600, spacing 12, preview 48, 6 items
        const hero = createCarouselGeometry({
            preset: "hero",
            viewportExtentPx: 600,
            preferredCardPx: 180,
            spacingPx: 12,
            itemCount: 6,
        });
        assert.equal(hero.largeCount, 1);
        assert.equal(hero.fullWidth, 540);
        assert.equal(hero.peekPx, 48);
        assert.equal(hero.stepPx, 552);
        assert.equal(hero.maxScroll, 5 * 552);
        const heroSlots0 = hero.visibleSlots(0);
        assert.equal(heroSlots0.length, 2);
        assert.equal(heroSlots0[0].exposedPx, 540);
        assert.equal(heroSlots0[0].focalFraction, 1);
        assert.equal(heroSlots0[1].exposedPx, 48);
        assert.equal(heroSlots0[1].focalFraction, 0);
        // Inner parallax offset at factor 0, 0.5, 1
        assert.equal(hero.evaluateSlot(1, 0, 0).innerOffsetPx, 0);
        approx(hero.evaluateSlot(1, 0, 0.5).innerOffsetPx, -(540 - 48) * 0.5);
        approx(hero.evaluateSlot(1, 0, 1).innerOffsetPx, -(540 - 48));

        // MULTI_BROWSE: width 600, preferred 180, spacing 12 -> 2 large cards + preview
        const multi = createCarouselGeometry({
            preset: "multiBrowse",
            viewportExtentPx: 600,
            preferredCardPx: 180,
            spacingPx: 12,
            itemCount: 8,
        });
        assert.equal(multi.largeCount, 2);
        assert.ok(multi.peekPx > 0);
        const multiSlots0 = multi.visibleSlots(0);
        assert.equal(multiSlots0.length, 3);
        assert.equal(multiSlots0[0].focalFraction, 1);
        assert.equal(multiSlots0[1].focalFraction, 1);
        assert.equal(multiSlots0[2].focalFraction, 0);

        // CENTERED_HERO: symmetric previews on both sides at interior frames
        const centered = createCarouselGeometry({
            preset: "centeredHero",
            viewportExtentPx: 600,
            preferredCardPx: 180,
            spacingPx: 12,
            itemCount: 6,
        });
        assert.equal(centered.symmetricPreviews, true);
        assert.equal(centered.fullWidth, 480);
        assert.equal(centered.peekPx, 48);
        const midScroll = centered.focalScroll(2);
        const midSlots = centered.visibleSlots(midScroll);
        assert.equal(midSlots.length, 3);
        assert.equal(midSlots[0].slot, 1);
        assert.equal(midSlots[0].startPx, 0);
        assert.equal(midSlots[0].endPx, 48);
        assert.equal(midSlots[1].slot, 2);
        assert.equal(midSlots[1].startPx, 60);
        assert.equal(midSlots[1].endPx, 540);
        assert.equal(midSlots[2].slot, 3);
        assert.equal(midSlots[2].startPx, 552);
        assert.equal(midSlots[2].endPx, 600);
        // Linear interpolation at half-step between frame 1 and frame 2
        const halfScroll = centered.focalScroll(1) + centered.stepPx * 0.5;
        const halfSlot2 = centered.evaluateSlot(2, halfScroll);
        approx(halfSlot2.exposedPx, (48 + 480) * 0.5);
        approx(halfSlot2.focalFraction, 0.5);

        // UNCONTAINED: uniform preferredCardPx cards flowing naturally off edge
        const uncontained = createCarouselGeometry({
            preset: "uncontained",
            viewportExtentPx: 600,
            preferredCardPx: 220,
            spacingPx: 12,
            itemCount: 6,
        });
        assert.equal(uncontained.fullWidth, 220);
        assert.equal(uncontained.maxScroll, 6 * 220 + 5 * 12 - 600);
        const unSlots = uncontained.visibleSlots(0);
        assert.equal(unSlots.length, 3); // 0..220, 232..452, 464..684 (136px exposed)
        assert.equal(unSlots[2].exposedPx, 600 - 464);

        // FULL_SCREEN: 100% viewport extent per card
        const full = createCarouselGeometry({
            preset: "fullScreen",
            viewportExtentPx: 600,
            spacingPx: 12,
            itemCount: 4,
        });
        assert.equal(full.fullWidth, 600);
        assert.equal(full.stepPx, 612);
        assert.equal(full.focalPosition(612), 1);
    });

    test("circular carousel wraps virtual slots cleanly across negative and large scroll offsets", () => {
        const circular = createCarouselGeometry({
            preset: "centeredHero",
            viewportExtentPx: 600,
            preferredCardPx: 180,
            spacingPx: 12,
            itemCount: 5,
            circular: true,
        });
        assert.equal(circular.circular, true);
        assert.equal(circular.cycleLength, 5 * circular.stepPx);

        // At scroll = 0: leading symmetric preview wraps to adapterIndex 4!
        const atZero = circular.visibleSlots(0);
        assert.deepEqual(
            atZero.map((s) => s.adapterIndex),
            [4, 0, 1],
        );

        // Negative scroll (-1 step) centers item 4 with previews [3, 4, 0]
        const atNeg = circular.visibleSlots(-circular.stepPx);
        assert.deepEqual(
            atNeg.map((s) => s.adapterIndex),
            [3, 4, 0],
        );
        assert.equal(circular.focalPosition(-circular.stepPx), 4);
        assert.equal(circular.focalPosition(circular.cycleLength + circular.stepPx), 1);
    });

    test("computeIndicatorDrawModel matches CarouselIndicatorView.java across all 4 styles", () => {
        // WORM: advancing head on t <= 0.5, retracting tail on t > 0.5
        const wormQ1 = computeIndicatorDrawModel({
            style: "worm",
            pageCount: 5,
            currentPage: 1,
            pageOffsetFraction: 0.25,
        });
        approx(wormQ1.worm.headT, 0.5);
        approx(wormQ1.worm.tailT, 0);
        assert.equal(wormQ1.worm.splitWrap, false);

        const wormQ3 = computeIndicatorDrawModel({
            style: "worm",
            pageCount: 5,
            currentPage: 1,
            pageOffsetFraction: 0.75,
        });
        approx(wormQ3.worm.headT, 1);
        approx(wormQ3.worm.tailT, 0.5);

        // WORM circular split-dot wrap from last page to first page
        const wormWrap = computeIndicatorDrawModel({
            style: "worm",
            pageCount: 5,
            currentPage: 4,
            pageOffsetFraction: 0.4,
            circular: true,
        });
        assert.equal(wormWrap.worm.splitWrap, true);
        assert.equal(wormWrap.worm.circles.length, 2);
        approx(wormWrap.worm.circles[0].radius, 4 * 0.6);
        approx(wormWrap.worm.circles[1].radius, 4 * 0.4);

        // PILL: active width 1 + 1.5*(1-t), next width 1 + 1.5*t
        const pill = computeIndicatorDrawModel({
            style: "pill",
            pageCount: 5,
            currentPage: 1,
            pageOffsetFraction: 0.4,
        });
        approx(pill.pills[1].widthFactor, 1 + 1.5 * 0.6);
        approx(pill.pills[2].widthFactor, 1 + 1.5 * 0.4);
        approx(pill.pills[0].widthFactor, 1);
        approx(pill.pills[1].colorMix, 0.6);
        approx(pill.pills[2].colorMix, 0.4);

        // DOTS: exact edgeScale breakpoints & strict O(1) window for pageCount = 100
        assert.equal(computeScrollingDotEdgeScale(-0.5), 0);
        approx(computeScrollingDotEdgeScale(0), 0.45);
        approx(computeScrollingDotEdgeScale(1), 0.75);
        approx(computeScrollingDotEdgeScale(1.5), 1);
        const dots100 = computeIndicatorDrawModel({
            style: "dots",
            pageCount: 100,
            currentPage: 50,
            pageOffsetFraction: 0,
            maxVisibleDots: 7,
        });
        assert.equal(dots100.dots.length, 7);
        assert.equal(dots100.drawnCount, 7);
        approx(dots100.dots[0].scale, 0.45);
        approx(dots100.dots[1].scale, 0.75);
        approx(dots100.dots[3].scale, 1);
        approx(dots100.dots[5].scale, 0.75);
        approx(dots100.dots[6].scale, 0.45);

        // SEGMENTED: completed=1, active=segmentProgress (or pageOffsetFraction), future=0
        const seg = computeIndicatorDrawModel({
            style: "segmented",
            pageCount: 4,
            currentPage: 1,
            pageOffsetFraction: 0,
            segmentProgress: 0.65,
        });
        assert.equal(seg.segments.length, 4);
        assert.equal(seg.segments[0].fillFraction, 1);
        approx(seg.segments[1].fillFraction, 0.65);
        assert.equal(seg.segments[2].fillFraction, 0);
        assert.equal(seg.segments[3].fillFraction, 0);

        const segFallback = computeIndicatorDrawModel({
            style: "segmented",
            pageCount: 4,
            currentPage: 1,
            pageOffsetFraction: 0.35,
        });
        approx(segFallback.segments[1].fillFraction, 0.35);
    });

    test("createAutoPlayState & stepAutoPlay handle wrap, pingPong, stop, reducedMotion, and touch resume delay", () => {
        // Wrap mode + reduced motion freeze
        const wrap = createAutoPlayState({
            intervalMs: 4000,
            resumeDelayMs: 1500,
            loopMode: "wrap",
        });
        const step1 = stepAutoPlay(wrap, 1000, {
            paused: false,
            reducedMotion: false,
            pageCount: 3,
        });
        approx(step1.progressFraction, 0.25);
        assert.equal(step1.advanceTo, null);

        const frozen = stepAutoPlay(wrap, 2000, {
            paused: false,
            reducedMotion: true,
            pageCount: 3,
        });
        approx(frozen.progressFraction, 0.25);
        assert.equal(frozen.advanceTo, null);

        const adv1 = stepAutoPlay(wrap, 3000, {
            paused: false,
            reducedMotion: false,
            pageCount: 3,
        });
        assert.equal(adv1.advanceTo, 1);
        assert.equal(adv1.progressFraction, 0);

        // Touch pause triggers resumeDelayMs countdown
        stepAutoPlay(wrap, 100, { touchPaused: true, pageCount: 3 });
        const waiting = stepAutoPlay(wrap, 1000, { pageCount: 3 });
        assert.equal(waiting.progressFraction, 0);
        assert.equal(waiting.advanceTo, null);
        const resumed = stepAutoPlay(wrap, 1500, { pageCount: 3 }); // 500ms delay left, 1000ms dwell
        approx(resumed.progressFraction, 0.25);

        // Ping-pong oscillates 0 -> 1 -> 2 -> 1 -> 0
        const pp = createAutoPlayState({ intervalMs: 1000, loopMode: "pingPong" });
        const seq = [];
        for (let i = 0; i < 4; i++) {
            seq.push(stepAutoPlay(pp, 1000, { pageCount: 3 }).advanceTo);
        }
        assert.deepEqual(seq, [1, 2, 1, 0]);

        // Stop mode halts at final page with progress 1
        const stop = createAutoPlayState({ intervalMs: 1000, loopMode: "stop" });
        assert.equal(stepAutoPlay(stop, 1000, { pageCount: 2 }).advanceTo, 1);
        const end = stepAutoPlay(stop, 1000, { pageCount: 2 });
        assert.equal(end.advanceTo, null);
        assert.equal(end.progressFraction, 1);
        assert.equal(stop.stoppedAtEnd, true);
    });
});

// ===========================================================================
// 3. modern-lab.mjs
// ===========================================================================

describe("modern-lab.mjs — pinch, lasso, foldable, prepend, chrome, SumTree, depth", () => {
    test("pinch-to-zoom morphs tiers and guarantees Δ focal Y === 0 px", () => {
        let state = createPinchZoomState([1, 2, 3, 4], 2);
        assert.equal(state.cols, 2);
        assert.equal(state.tierIndex, 1);

        // Pinch fingers together (scale < 1) -> zooms out toward more cols (3)
        state = applyPinchScale(state, 1 / 1.4);
        assert.equal(state.cols, 3);
        assert.equal(state.tierChanged, true);

        // Spread fingers (scale > 1) -> zooms back in toward fewer cols (2)
        state = applyPinchScale(state, 1.4);
        assert.equal(state.cols, 2);
        assert.equal(state.tierChanged, true);

        // Reduced motion keeps visualScale strictly 1
        const reduced = applyPinchScale(state, 1.15, { reducedMotion: true });
        assert.equal(reduced.visualScale, 1);

        state = commitPinchTier(state, 4);
        assert.equal(state.cols, 4);
        assert.equal(state.visualScale, 1);
        assert.equal(state.pinching, false);

        // Focal-anchored scrollTop invariant: Δ focal Y === 0 px across tier changes
        for (const [oldCols, newCols, rowOld, rowNew] of [
            [2, 4, 180, 90],
            [4, 1, 90, 320],
            [3, 2, 120, 180],
        ]) {
            const focalIndex = 27;
            const focalViewportOffsetY = 84;
            const spacingPx = 12;
            const newScrollTop = computeFocalAnchoredScrollTop({
                oldCols,
                newCols,
                focalIndex,
                focalViewportOffsetY,
                rowHeightOld: rowOld,
                rowHeightNew: rowNew,
                spacingPx,
            });
            const newItemTop = Math.floor(focalIndex / newCols) * (rowNew + spacingPx);
            const renderedFocalY = newItemTop - newScrollTop;
            assert.equal(renderedFocalY - focalViewportOffsetY, 0);
        }
    });

    test("2D drag lasso preserves preLassoSnapshot rollback and computes quadratic edge auto-scroll", () => {
        // Initially items 1 and 7 are checked
        let lasso = createLassoState([1, 7]);
        // Start on unchecked tile 3 -> targetChecked = true
        lasso = startLasso(lasso, 3);
        assert.equal(lasso.targetChecked, true);
        assert.deepEqual(
            [...lasso.checked].sort((a, b) => a - b),
            [1, 3, 7],
        );

        // Sweep forward to 6 -> checks 3..6
        lasso = updateLasso(lasso, 6);
        assert.deepEqual(
            [...lasso.checked].sort((a, b) => a - b),
            [1, 3, 4, 5, 6, 7],
        );

        // Pull back to 4 -> rolls back 5 and 6 to unchecked, keeps 1 and 7!
        lasso = updateLasso(lasso, 4);
        assert.deepEqual(
            [...lasso.checked].sort((a, b) => a - b),
            [1, 3, 4, 7],
        );

        // Reverse past anchor to 0 -> checks 0..3, restores 4..6!
        lasso = updateLasso(lasso, 0);
        assert.deepEqual(
            [...lasso.checked].sort((a, b) => a - b),
            [0, 1, 2, 3, 7],
        );

        lasso = endLasso(lasso);
        assert.equal(lasso.active, false);

        // Start on checked tile 1 -> targetChecked = false (deselect range)
        lasso = startLasso(lasso, 1);
        assert.equal(lasso.targetChecked, false);
        lasso = updateLasso(lasso, 3);
        assert.deepEqual(
            [...lasso.checked].sort((a, b) => a - b),
            [0, 7],
        );

        // Quadratic edge auto-scroll speed
        assert.equal(computeEdgeAutoScrollSpeed(200, 400, 48, 960), 0);
        assert.equal(computeEdgeAutoScrollSpeed(0, 400, 48, 960), -960);
        assert.equal(computeEdgeAutoScrollSpeed(400, 400, 48, 960), 960);
        // Halfway into 48px zone -> proximity = 0.5 -> 0.25 * 960 = 240
        approx(computeEdgeAutoScrollSpeed(24, 400, 48, 960), -240);
        approx(computeEdgeAutoScrollSpeed(376, 400, 48, 960), 240);
    });

    test("foldable hinge split handles flat, book, and tabletop with zero hinge overlap", () => {
        const flat = computeFoldableLayout("flat", { widthPx: 640, heightPx: 360, totalLanes: 4 });
        assert.equal(flat.hingeRect.width, 0);
        assert.equal(flat.leftLanes, 4);
        assert.equal(flat.rightLanes, 0);
        assert.equal(flat.bannerRect.width, 640);

        const bookLeft = computeFoldableLayout("book", {
            widthPx: 640,
            heightPx: 360,
            hingeWidthPx: 24,
            totalLanes: 4,
            spanPolicy: "left",
        });
        assert.deepEqual(bookLeft.hingeRect, { x: 308, y: 0, width: 24, height: 360 });
        assert.deepEqual(bookLeft.leftPane, { x: 0, y: 0, width: 308, height: 360 });
        assert.deepEqual(bookLeft.rightPane, { x: 332, y: 0, width: 308, height: 360 });
        assert.equal(bookLeft.leftLanes, 2);
        assert.equal(bookLeft.rightLanes, 2);
        assert.equal(bookLeft.bannerRect.x, 0);
        assert.equal(bookLeft.bannerRect.width, 308); // never crosses hinge!

        const bookRight = computeFoldableLayout("book", {
            widthPx: 640,
            heightPx: 360,
            hingeWidthPx: 24,
            totalLanes: 4,
            spanPolicy: "right",
        });
        assert.equal(bookRight.bannerRect.x, 332);
        assert.equal(bookRight.bannerRect.width, 308);

        const bookAcross = computeFoldableLayout("book", {
            widthPx: 640,
            heightPx: 360,
            hingeWidthPx: 24,
            totalLanes: 4,
            spanPolicy: "across",
        });
        assert.equal(bookAcross.bannerRect.x, 0);
        assert.equal(bookAcross.bannerRect.width, 640);

        const tabletop = computeFoldableLayout("tabletop", {
            widthPx: 640,
            heightPx: 360,
            hingeWidthPx: 24,
            totalLanes: 4,
        });
        assert.deepEqual(tabletop.hingeRect, { x: 0, y: 168, width: 640, height: 24 });
        assert.deepEqual(tabletop.topPane, { x: 0, y: 0, width: 640, height: 168 });
        assert.deepEqual(tabletop.bottomPane, { x: 0, y: 192, width: 640, height: 168 });
        assert.equal(tabletop.leftLanes, 4);
        assert.equal(tabletop.rightLanes, 0);
    });

    test("prependItems guarantees anchorDriftPx === 0 under maintain and pins top at 0 under pinTop", () => {
        const base = createPrependState([{ id: "old-1", heightPx: 80 }], {
            scrollTopPx: 0,
            defaultItemHeightPx: 72,
        });
        const incoming = [
            { id: "new-1", heightPx: 64 },
            { id: "new-2", heightPx: 96 },
        ];

        const maintained = prependItems(base, incoming, "maintain");
        assert.equal(maintained.anchorDriftPx, 0);
        assert.equal(maintained.scrollTopPx, 160);
        assert.equal(maintained.newAboveCount, 2);
        assert.equal(maintained.showPill, true);
        assert.equal(maintained.items.length, 3);
        assert.equal(maintained.items[0].id, "new-1");

        const pinnedAtTop = prependItems(base, incoming, "pinTop");
        assert.equal(pinnedAtTop.scrollTopPx, 0);
        assert.equal(pinnedAtTop.anchorDriftPx, 160);
        assert.equal(pinnedAtTop.newAboveCount, 0);
        assert.equal(pinnedAtTop.showPill, false);

        // When already scrolled down, pinTop also holds the viewport anchor at zero drift
        const scrolled = createPrependState([{ id: "old-1", heightPx: 80 }], { scrollTopPx: 240 });
        const pinnedScrolled = prependItems(scrolled, incoming, "pinTop");
        assert.equal(pinnedScrolled.scrollTopPx, 400);
        assert.equal(pinnedScrolled.anchorDriftPx, 0);
        assert.equal(pinnedScrolled.showPill, true);
        assert.equal(pinnedScrolled.newAboveCount, 2);
    });

    test("collapsing hero chrome enforces hysteresis thresholds and snaps to nearest edge", () => {
        let chrome = createChromeState({
            collapseRangePx: 140,
            hideThresholdPx: 24,
            showThresholdPx: 16,
        });
        assert.equal(chrome.collapseProgress, 0);
        assert.equal(chrome.chromeVisible, true);

        // Down 20px (< 24px threshold) -> chrome stays visible
        chrome = stepChromeScroll(chrome, 20);
        approx(chrome.collapseProgress, 20 / 140);
        assert.equal(chrome.chromeVisible, true);
        assert.equal(snapChromeTarget(chrome), 0);

        // Down another 10px (cumulative 30 >= 24) -> chrome hides
        chrome = stepChromeScroll(chrome, 30);
        assert.equal(chrome.chromeVisible, false);

        // Scroll to 80px (> 50% of 140) -> snap targets 140
        chrome = stepChromeScroll(chrome, 80);
        approx(chrome.collapseProgress, 80 / 140);
        assert.equal(snapChromeTarget(chrome), 140);

        // Up 10px (< 16px show threshold) -> stays hidden
        chrome = stepChromeScroll(chrome, 70);
        assert.equal(chrome.chromeVisible, false);

        // Up another 10px (cumulative 20 >= 16) -> reveals chrome
        chrome = stepChromeScroll(chrome, 60);
        assert.equal(chrome.chromeVisible, true);

        // Scroll back to 0 -> resets cleanly
        chrome = stepChromeScroll(chrome, 0);
        assert.equal(chrome.collapseProgress, 0);
        assert.equal(chrome.chromeVisible, true);
    });

    test("1,000,000-row ExtentSumTree gives exact BigInt offsets, O(log N) hops, sparse patches, and <= 16 mounted rows", () => {
        const tree = createExtentSumTree(1_000_000, 5000, [64, 78, 96]);
        assert.equal(tree.rowCount, 1_000_000);
        assert.equal(tree.runCount, 200);
        // 67 sectors of 64 + 67 sectors of 78 + 66 sectors of 96 = 15850 * 5000 = 79,250,000
        assert.equal(tree.totalExtentPx(), 79_250_000);
        assert.equal(tree.rowHeight(0), 64);
        assert.equal(tree.rowHeight(5000), 78);
        assert.equal(tree.rowHeight(10000), 96);

        // Exact offsetOf & indexAtOffset round-trips across entire 1M range
        for (const idx of [0, 1, 4999, 5000, 123_456, 500_000, 999_999]) {
            const off = tree.offsetOf(idx);
            assert.ok(off.hops <= 4, `expected logarithmic hops <= 4, got ${off.hops}`);
            assert.equal(off.runCount, 200);
            const hit = tree.indexAtOffset(off.offsetPx);
            assert.equal(hit.index, idx);
            assert.equal(hit.itemOffsetPx, 0);
            const midHit = tree.indexAtOffset(off.offsetPx + 17);
            assert.equal(midHit.index, idx);
            assert.equal(midHit.itemOffsetPx, 17);
        }

        // Sparse residual patches shift downstream offsets and preserve exact indexAtOffset round-trip
        const before500k = tree.offsetOf(500_000).offsetPx;
        const p1 = tree.patchRowDelta(100, 36); // row 100: 64 -> 100
        assert.deepEqual(p1, { deltaApplied: 36, residualCount: 1 });
        const p2 = tree.patchRowDelta(250_000, -18);
        assert.deepEqual(p2, { deltaApplied: -18, residualCount: 2 });
        assert.equal(tree.rowHeight(100), 100);
        assert.equal(tree.offsetOf(500_000).offsetPx, before500k + 18);
        assert.equal(tree.totalExtentPx(), 79_250_018);

        for (const idx of [0, 99, 100, 101, 249_999, 250_000, 250_001, 500_000, 999_999]) {
            const off = tree.offsetOf(idx).offsetPx;
            const hit = tree.indexAtOffset(off);
            assert.equal(hit.index, idx);
            assert.equal(hit.itemOffsetPx, 0);
            const innerHit = tree.indexAtOffset(off + 19);
            assert.equal(innerHit.index, idx);
            assert.equal(innerHit.itemOffsetPx, 19);
        }

        // Patch first and last rows and verify interior hit inside patched row 0
        tree.patchRowDelta(0, 20); // 64 -> 84
        tree.patchRowDelta(999_999, 14); // 78 -> 92
        assert.equal(tree.rowHeight(0), 84);
        assert.deepEqual(tree.indexAtOffset(75).index, 0);
        assert.deepEqual(tree.indexAtOffset(75).itemOffsetPx, 75);
        assert.deepEqual(tree.indexAtOffset(84).index, 1);
        assert.deepEqual(tree.indexAtOffset(84).itemOffsetPx, 0);
        tree.patchRowDelta(0, -20);
        tree.patchRowDelta(999_999, -14);

        // Cancelling a delta removes it from sparse residual map
        const cancel = tree.patchRowDelta(100, -36);
        assert.deepEqual(cancel, { deltaApplied: -36, residualCount: 1 });

        // Visible window mounts <= 16 rows across top, middle, and bottom of 1M rows
        const viewportH = 420;
        for (const scroll of [
            0,
            tree.offsetOf(500_000).offsetPx,
            tree.totalExtentPx() - viewportH,
        ]) {
            const win = tree.visibleWindow(scroll, viewportH, 2);
            assert.ok(win.items.length > 0 && win.items.length <= 16);
            assert.equal(win.items[0].index, win.firstIndex);
            assert.equal(win.items[win.items.length - 1].index, win.lastIndex);
            for (let i = 1; i < win.items.length; i++) {
                assert.equal(
                    win.items[i].topPx,
                    win.items[i - 1].topPx + win.items[i - 1].heightPx,
                );
            }
        }
    });

    test("computeDepthLayers outputs 0.25x / 0.55x / 1.00x and freezes far & mid under reducedMotion", () => {
        const active = computeDepthLayers(400, false);
        assert.equal(active.far, 100);
        assert.equal(active.mid, 220);
        assert.equal(active.fore, 400);

        const reduced = computeDepthLayers(400, true);
        assert.equal(reduced.far, 0);
        assert.equal(reduced.mid, 0);
        assert.equal(reduced.fore, 400);
    });
});

// ===========================================================================
// 4. lab-runtime.js
// ===========================================================================

describe("lab-runtime.js — critically-damped spring, frame scheduler, reduced motion", () => {
    test("stepCriticallyDampedSpring matches exact analytical solution with zero overshoot", () => {
        const stiffness = 240;
        const omega = Math.sqrt(stiffness);
        const dt = 0.05;
        const spring = { value: 180, target: 0, velocity: 0 };
        const stillRunning = stepCriticallyDampedSpring(spring, dt, stiffness);
        assert.equal(stillRunning, true);
        const expectedX = 180 * (1 + omega * dt) * Math.exp(-omega * dt);
        const expectedV = -omega * omega * 180 * dt * Math.exp(-omega * dt);
        approx(spring.value, expectedX, 1e-9);
        approx(spring.velocity, expectedV, 1e-9);

        // Simulate 120 frames from rest -> strictly monotonically approaches target, zero overshoot
        const s2 = { value: 250, target: 0, velocity: 0 };
        let prev = s2.value;
        let settled = false;
        for (let frame = 0; frame < 120; frame++) {
            const active = stepCriticallyDampedSpring(s2, 1 / 60, stiffness);
            assert.ok(s2.value >= 0, `overshoot detected: ${s2.value}`);
            assert.ok(s2.value <= prev, `non-monotonic step: ${s2.value} > ${prev}`);
            prev = s2.value;
            if (!active) {
                settled = true;
                break;
            }
        }
        assert.equal(settled, true);
        assert.equal(s2.value, 0);
        assert.equal(s2.velocity, 0);

        // Instant settle on reducedMotion
        const sReduced = { value: 300, target: 50, velocity: 400, reducedMotion: true };
        assert.equal(stepCriticallyDampedSpring(sReduced, 1 / 60), false);
        assert.equal(sReduced.value, 50);
        assert.equal(sReduced.velocity, 0);

        // Instant settle when |x| < 0.25 && |v| < 2
        const sTiny = { value: 10.2, target: 10, velocity: 1.5 };
        assert.equal(stepCriticallyDampedSpring(sTiny, 1 / 60), false);
        assert.equal(sTiny.value, 10);
        assert.equal(sTiny.velocity, 0);
    });

    test("createFrameScheduler coalesces into single rAF and idles at 0% CPU", () => {
        let nextId = 1;
        const queued = new Map();
        const mockEnv = {
            requestAnimationFrame(cb) {
                const id = nextId++;
                queued.set(id, cb);
                return id;
            },
            cancelAnimationFrame(id) {
                queued.delete(id);
            },
        };

        const scheduler = createFrameScheduler(mockEnv);
        let ticksA = 0;
        let ticksB = 0;
        scheduler.register("a", () => {
            ticksA++;
            return ticksA < 2;
        });
        scheduler.register("b", () => {
            ticksB++;
            return false;
        });

        // Two registered tasks coalesce into ONE rAF request
        assert.equal(queued.size, 1);
        assert.equal(scheduler.isRunning(), true);

        // Frame 1: a continues, b becomes idle
        const [[id1, cb1]] = queued.entries();
        queued.delete(id1);
        cb1(100);
        assert.equal(ticksA, 1);
        assert.equal(ticksB, 1);
        assert.equal(queued.size, 1);
        assert.equal(scheduler.activeCount(), 1);

        // Frame 2: a becomes idle -> no further rAF scheduled!
        const [[id2, cb2]] = queued.entries();
        queued.delete(id2);
        cb2(116);
        assert.equal(ticksA, 2);
        assert.equal(ticksB, 1);
        assert.equal(queued.size, 0);
        assert.equal(scheduler.isRunning(), false);
        assert.equal(scheduler.activeCount(), 0);

        // Waking task b schedules exactly one rAF again
        scheduler.wake("b");
        assert.equal(queued.size, 1);
        scheduler.stop();
        assert.equal(queued.size, 0);
        assert.equal(scheduler.isRunning(), false);
    });

    test("createReducedMotionController syncs matchMedia, aria-pressed, dataset, and listeners", () => {
        let mediaListener = null;
        let clickListener = null;
        const attrs = {};
        const rootEl = { dataset: {} };
        const toggleBtn = {
            setAttribute(k, v) {
                attrs[k] = v;
            },
            addEventListener(type, fn) {
                if (type === "click") clickListener = fn;
            },
            removeEventListener(type, fn) {
                if (type === "click" && clickListener === fn) clickListener = null;
            },
        };
        const mockEnv = {
            matchMedia() {
                return {
                    matches: false,
                    addEventListener(type, fn) {
                        if (type === "change") mediaListener = fn;
                    },
                    removeEventListener(type, fn) {
                        if (type === "change" && mediaListener === fn) mediaListener = null;
                    },
                };
            },
        };

        const controller = createReducedMotionController(rootEl, toggleBtn, mockEnv);
        assert.equal(controller.isReduced(), false);
        assert.equal(rootEl.dataset.reducedMotion, "false");
        assert.equal(attrs["aria-pressed"], "false");

        const seen = [];
        const unsub = controller.subscribe((val) => seen.push(val));

        // Button click toggles reduced motion on
        clickListener();
        assert.equal(controller.isReduced(), true);
        assert.equal(rootEl.dataset.reducedMotion, "true");
        assert.equal(attrs["aria-pressed"], "true");
        assert.deepEqual(seen, [true]);

        // OS media query change syncs and notifies
        mediaListener({ matches: false });
        assert.equal(controller.isReduced(), false);
        assert.equal(rootEl.dataset.reducedMotion, "false");
        assert.equal(attrs["aria-pressed"], "false");
        assert.deepEqual(seen, [true, false]);

        unsub();
        controller.toggle();
        assert.deepEqual(seen, [true, false]); // unsubscribed cleanly

        controller.destroy();
        assert.equal(clickListener, null);
        assert.equal(mediaListener, null);
    });
});
