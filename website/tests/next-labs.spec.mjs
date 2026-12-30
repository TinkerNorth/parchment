// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { expect, test } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";

test("Next Spatial 3D stage switches all 6 presets, centers Cylinder frame 0, toggles shading, and flattens under reduced motion", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.goto("/next/demos/#lab-spatial-3d");

    const stage = page.locator("[data-spatial-stage]");
    const scrub = page.locator("#spatial-scrub");
    const scrubOut = page.locator("#spatial-scrub-out");
    const metricPreset = page.locator('[data-spatial-metric="preset"]');
    const metricPose = page.locator('[data-spatial-metric="pose"]');
    const metricShading = page.locator('[data-spatial-metric="shading"]');
    const reducedToggle = page.locator("#reduced-motion-toggle");

    await expect(stage).toHaveAttribute("data-hydrated", "true");
    await expect(metricShading).toContainText("SRC_OVER clipped");

    const presets = [
        ["coverflow", "Cover Flow 3D"],
        ["cylinder", "Cylindrical Wheel"],
        ["cube", "Card Cube"],
        ["book", "Book Flip"],
        ["accordion", "Accordion Fold"],
        ["helix", "Helix Depth Wheel"],
    ];

    for (const [id, label] of presets) {
        const btn = page.locator(`[data-spatial-preset="${id}"]`);
        await btn.click();
        await expect(btn).toHaveAttribute("aria-pressed", "true");
        await expect(stage).toHaveAttribute("data-preset", id);
        await expect(metricPreset).toContainText(label);
    }

    // Scrub across cards and verify readout + active card update
    await page.locator('[data-spatial-preset="coverflow"]').click();
    await scrub.fill("200");
    await scrub.dispatchEvent("input");
    await expect(scrubOut).toContainText("Card 3 / 6 (2.00)");
    await expect(page.locator('[data-spatial-card][data-card-index="2"]')).toHaveAttribute(
        "data-active",
        "true",
    );

    // Cylinder centers frame 0 cleanly when scrubbed to 0
    await page.locator('[data-spatial-preset="cylinder"]').click();
    await scrub.fill("0");
    await scrub.dispatchEvent("input");
    await expect(scrubOut).toContainText("Card 1 / 6 (0.00)");
    const cylinderCenter = await page.evaluate(() => {
        const stageRect = document.querySelector("[data-spatial-stage]").getBoundingClientRect();
        const card0 = document.querySelector('[data-spatial-card][data-card-index="0"]');
        const cardRect = card0.getBoundingClientRect();
        return {
            active: card0.dataset.active,
            transform: card0.style.transform,
            centerDeltaPx: Math.abs(
                cardRect.left + cardRect.width / 2 - (stageRect.left + stageRect.width / 2),
            ),
        };
    });
    expect(cylinderCenter.active).toBe("true");
    expect(cylinderCenter.transform).toMatch(/rotateY\(0(?:\.0+)?deg\)/);
    expect(cylinderCenter.centerDeltaPx).toBeLessThan(2);

    // Toggle rounded, transparent, scrim, and unclipped bug
    await page.locator('[data-spatial-toggle="rounded"]').click();
    await expect(stage).toHaveAttribute("data-rounded", "false");
    await expect(metricShading).toContainText("Square 2px");
    await page.locator('[data-spatial-toggle="transparent"]').click();
    await expect(stage).toHaveAttribute("data-transparent", "true");
    await expect(metricShading).toContainText("SRC_ATOP masked · Transparent arch");
    await page.locator('[data-spatial-toggle="unclipped"]').click();
    await expect(stage).toHaveAttribute("data-unclipped", "true");
    await expect(metricShading).toContainText("Unclipped bug (SRC_OVER)");
    await expect(page.locator(".spatial-card-unclipped-ghost").first()).toBeVisible();
    // Unclipped ghost opacity is tied to --card-dim so centered focal card (dim=0) is never darkened
    const unclippedOpacities = await page.evaluate(() => ({
        focal: Number(
            getComputedStyle(
                document.querySelector(
                    '[data-spatial-card][data-card-index="0"] .spatial-card-unclipped-ghost',
                ),
            ).opacity,
        ),
        offCenter: Number(
            getComputedStyle(
                document.querySelector(
                    '[data-spatial-card][data-card-index="1"] .spatial-card-unclipped-ghost',
                ),
            ).opacity,
        ),
    }));
    expect(unclippedOpacities.focal).toBe(0);
    expect(unclippedOpacities.offCenter).toBeGreaterThan(0);
    // Turning off SRC_ATOP shading hides the unclipped ghost too and reports Shading off
    await page.locator('[data-spatial-toggle="scrim"]').click();
    await expect(stage).toHaveAttribute("data-scrim", "false");
    await expect(metricShading).toContainText("Shading off");
    const ghostHidden = await page.evaluate(
        () =>
            getComputedStyle(
                document.querySelector(
                    '[data-spatial-card][data-card-index="1"] .spatial-card-unclipped-ghost',
                ),
            ).display,
    );
    expect(ghostHidden).toBe("none");
    await page.locator('[data-spatial-toggle="unclipped"]').click();
    await expect(stage).toHaveAttribute("data-unclipped", "false");

    // Clicking #reduced-motion-toggle flattens 3D transforms immediately
    await page.locator('[data-spatial-preset="coverflow"]').click();
    await scrub.fill("150");
    await scrub.dispatchEvent("input");
    await reducedToggle.click();
    await expect(reducedToggle).toHaveAttribute("aria-pressed", "true");
    await expect(page.locator(".motion-lab")).toHaveAttribute("data-reduced-motion", "true");
    await expect(metricPose).toContainText("Reduced motion (flat)");
    const flattened = await page.evaluate(() => ({
        perspective: document.querySelector("[data-spatial-stage]").style.perspective,
        transforms: [...document.querySelectorAll("[data-spatial-card]")].map(
            (card) => card.style.transform,
        ),
    }));
    expect(flattened.perspective).toBe("none");
    for (const transform of flattened.transforms) {
        expect(transform).toMatch(
            /rotateX\(0(?:\.0+)?deg\)\s+rotateY\(0(?:\.0+)?deg\)\s+rotateZ\(0(?:\.0+)?deg\)/,
        );
    }
});

test("Next Swipe Card Deck pins without dismissing, swipes via buttons and 2D drag, promotes peeking cards, undoes, and resets", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.goto("/next/demos/#lab-spatial-3d");

    const stage = page.locator("[data-spatial-stage]");
    const deckControls = page.locator("[data-deck-controls]");
    const scrubWrap = page.locator("[data-spatial-scrub-wrap]");
    const poseMetric = page.locator('[data-spatial-metric="pose"]');
    const pinMetric = page.locator('[data-spatial-metric="pins"]');
    const undoBtn = page.locator('[data-deck-action="undo"]');

    await page.locator('[data-spatial-preset="deck"]').click();
    await expect(stage).toHaveAttribute("data-preset", "deck");
    await expect(deckControls).toBeVisible();
    await expect(scrubWrap).toBeHidden();
    await expect(undoBtn).toBeDisabled();
    await expect(poseMetric).toContainText("Top: Signal Point · 6 left · 0 swiped");

    // Click ★ Pin inside top card: toggles aria-pressed & pin count WITHOUT dismissing card
    const pinTop = page.locator('[data-spatial-pin="light"]');
    await pinTop.click();
    await expect(pinTop).toHaveAttribute("aria-pressed", "true");
    await expect(pinTop).toHaveText("★ Pinned");
    await expect(pinTop).toHaveAccessibleName("Pinned Signal Point");
    await expect(pinMetric).toHaveText("Pinned: 1");
    await expect(poseMetric).toContainText("Top: Signal Point · 6 left · 0 swiped");

    // Dismiss via Like and Nope buttons
    await page.locator('[data-deck-action="like"]').click();
    await expect(poseMetric).toContainText("Top: Fog Arch · 5 left · 1 swiped");
    const dismissed = page.locator('[data-spatial-card][data-card-id="light"]');
    await expect(dismissed).toHaveJSProperty("inert", true);
    await expect(dismissed.locator("[data-spatial-peek]")).toBeHidden();
    await expect(pinTop).toHaveJSProperty("inert", true);
    await expect(undoBtn).toBeEnabled();
    await expect(undoBtn).toContainText("Undo (1)");

    await page.locator('[data-deck-action="nope"]').click();
    await expect(poseMetric).toContainText("Top: Red Wharf · 4 left · 2 swiped");
    await expect(undoBtn).toContainText("Undo (2)");

    // Dismiss via real 2D pointer drag across top card
    await stage.evaluate((el) => el.scrollIntoView({ block: "center", behavior: "instant" }));
    const topCard = page.locator('[data-spatial-card][data-deck-depth="0"]');
    const topBox = await topCard.boundingBox();
    const startX = topBox.x + topBox.width * 0.45;
    const startY = topBox.y + topBox.height * 0.45;
    await page.mouse.move(startX, startY);
    await page.mouse.down();
    await page.mouse.move(startX + 165, startY - 14, { steps: 8 });
    await page.mouse.up();
    await expect(poseMetric).toContainText("Top: Spruce Reach · 3 left · 3 swiped");
    await expect(undoBtn).toContainText("Undo (3)");

    // Click a peeking background card (depth === 1) to promote it to top of deck
    const peekCard = page.locator('[data-spatial-card][data-deck-depth="1"]');
    const peekId = await peekCard.getAttribute("data-card-id");
    expect(peekId).toBeTruthy();
    const clickPoint = await page.evaluate(() => {
        const topRect = document
            .querySelector('[data-spatial-card][data-deck-depth="0"]')
            .getBoundingClientRect();
        const peekRect = document
            .querySelector('[data-spatial-card][data-deck-depth="1"]')
            .getBoundingClientRect();
        const x = peekRect.left + peekRect.width * 0.5;
        const y = Math.min(peekRect.bottom - 4, topRect.bottom + 8);
        const hit = document.elementFromPoint(x, y)?.closest("[data-spatial-card]");
        return { x, y, hitDepth: hit?.dataset.deckDepth, hitId: hit?.dataset.cardId };
    });
    expect(clickPoint.hitDepth).toBe("1");
    expect(clickPoint.hitId).toBe(peekId);
    await page.mouse.click(clickPoint.x, clickPoint.y);
    await expect(page.locator(`[data-spatial-card][data-card-id="${peekId}"]`)).toHaveAttribute(
        "data-deck-depth",
        "0",
    );
    await expect(page.locator(`[data-spatial-card][data-card-id="${peekId}"]`)).toHaveAttribute(
        "data-active",
        "true",
    );

    // Undo restores all 3 dismissed cards step-by-step
    await undoBtn.click();
    await expect(poseMetric).toContainText("4 left · 2 swiped");
    await expect(undoBtn).toContainText("Undo (2)");
    await undoBtn.click();
    await expect(poseMetric).toContainText("5 left · 1 swiped");
    await expect(undoBtn).toContainText("Undo (1)");
    await undoBtn.click();
    await expect(poseMetric).toContainText("6 left · 0 swiped");
    await expect(dismissed).toHaveJSProperty("inert", false);
    await expect(pinTop).toHaveJSProperty("inert", false);
    await expect(pinTop).toHaveAttribute("aria-pressed", "true");
    await expect(undoBtn).toBeDisabled();

    // Dismiss one more and Reset deck restores all 6 cards cleanly
    await page.locator('[data-deck-action="like"]').click();
    await expect(poseMetric).toContainText("5 left · 1 swiped");
    await page.locator('[data-deck-action="reset"]').click();
    await expect(poseMetric).toContainText("Top: Signal Point · 6 left · 0 swiped");
    await expect(undoBtn).toBeDisabled();
    await expect(pinMetric).toHaveText("Pinned: 0");
});

test("Next Material 3 Carousel lab exercises all 5 presets, options, 100-item dots, autoplay reduced-motion pause, parallax, and 4 canvas indicators", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.goto("/next/demos/#lab-m3-carousel");

    const stage = page.locator("[data-carousel-stage]");
    const canvas = page.locator("[data-carousel-indicator]");
    const metricPreset = page.locator('[data-carousel-metric="preset"]');
    const metricActive = page.locator('[data-carousel-metric="active"]');
    const metricMask = page.locator('[data-carousel-metric="mask"]');
    const metricAutoPlay = page.locator('[data-carousel-metric="autoplay"]');

    await expect(stage).toHaveAttribute("data-hydrated", "true");

    for (const [preset, label] of [
        ["hero", "Hero"],
        ["multiBrowse", "Multi-Browse"],
        ["centeredHero", "Centered Hero"],
        ["uncontained", "Uncontained"],
        ["fullScreen", "Full Screen"],
    ]) {
        const btn = page.locator(`[data-carousel-preset="${preset}"]`);
        await btn.click();
        await expect(btn).toHaveAttribute("aria-pressed", "true");
        await expect(stage).toHaveAttribute("data-preset", preset);
        await expect(metricPreset).toContainText(label);
    }

    // Toggle vertical, circular, and 100 items + dots indicator
    await page.locator('[data-carousel-preset="centeredHero"]').click();
    await page.locator('[data-carousel-toggle="vertical"]').click();
    await expect(stage).toHaveAttribute("data-axis", "vertical");
    await expect(metricPreset).toContainText("Vertical");
    await page.locator('[data-carousel-toggle="vertical"]').click();
    await expect(stage).toHaveAttribute("data-axis", "horizontal");

    await page.locator('[data-carousel-toggle="circular"]').click();
    await expect(metricPreset).toContainText("Circular");

    await page.locator('[data-carousel-toggle="hundredItems"]').click();
    await expect(metricActive).toContainText("1 / 100");
    await page.locator('[data-indicator-style="dots"]').click();
    await expect(metricMask).toContainText("Scrolling Dots (7 drawn / 100)");

    const dotsCanvasCheck = await canvas.evaluate((el) => {
        const ctx = el.getContext("2d");
        const data = ctx.getImageData(0, 0, el.width, el.height).data;
        let nonZeroAlpha = 0;
        for (let i = 3; i < data.length; i += 4) if (data[i] > 0) nonZeroAlpha++;
        return {
            width: el.width,
            height: el.height,
            cssWidth: el.getBoundingClientRect().width,
            parentWidth: el.parentElement.getBoundingClientRect().width,
            nonZeroAlpha,
        };
    });
    expect(dotsCanvasCheck.nonZeroAlpha).toBeGreaterThan(20);
    expect(dotsCanvasCheck.cssWidth).toBeLessThanOrEqual(dotsCanvasCheck.parentWidth + 1);

    // Turn off 100 items & circular to test autoplay + reduced motion + tapFocus + parallax + all 4 indicators
    await page.locator('[data-carousel-toggle="hundredItems"]').click();
    await page.locator('[data-carousel-toggle="circular"]').click();
    await expect(metricActive).toContainText("1 / 6");

    // Auto-play starts playing and immediately pauses under #reduced-motion-toggle
    const autoplayBtn = page.locator('[data-carousel-toggle="autoplay"]');
    const reducedToggle = page.locator("#reduced-motion-toggle");
    await autoplayBtn.click();
    await expect(autoplayBtn).toHaveAttribute("aria-pressed", "true");
    await expect(metricAutoPlay).toHaveText("Auto-play: Playing");
    await reducedToggle.click();
    await expect(metricAutoPlay).toHaveText("Auto-play: Paused (Reduced motion)");
    await reducedToggle.click();
    await expect(metricAutoPlay).toHaveText("Auto-play: Playing");
    await autoplayBtn.click();
    await expect(metricAutoPlay).toHaveText("Auto-play: Off");

    // Toggle tapFocus off/on and verify tapping masked preview centers it
    const tapFocusBtn = page.locator('[data-carousel-toggle="tapFocus"]');
    await tapFocusBtn.click();
    await expect(tapFocusBtn).toHaveAttribute("aria-pressed", "false");
    await expect(stage.locator("[data-carousel-focus]:not([hidden])")).toHaveCount(0);
    await tapFocusBtn.click();
    await expect(tapFocusBtn).toHaveAttribute("aria-pressed", "true");

    await page.locator('[data-carousel-preset="hero"]').click();
    const previewCard = stage.locator('[data-carousel-card][data-card-index="1"]');
    await expect(previewCard).not.toHaveAttribute("tabindex");
    const center = previewCard.locator("button[data-carousel-focus]");
    await expect(center).toHaveAccessibleName("Center Fog Arch");
    await center.click();
    await expect(metricActive).toContainText("Active: 2 / 6");
    await expect(page.locator("#carousel-scrub-out")).toHaveText("Item 2 / 6 (1.00)");
    await expect(
        stage.locator('[data-active="true"]:visible [data-carousel-focus]'),
    ).toHaveJSProperty("hidden", true);

    // Scrub #carousel-parallax and verify metric & image transform shift
    const parallax = page.locator("#carousel-parallax");
    const getPreviewImgX = () =>
        stage.locator('[data-carousel-card][data-card-index="2"] img').evaluate((img) => {
            const m = new DOMMatrixReadOnly(getComputedStyle(img).transform);
            return Math.round(m.m41);
        });
    await parallax.fill("0");
    await parallax.dispatchEvent("input");
    await expect(page.locator("#carousel-parallax-out")).toContainText("0.00 (leading edge)");
    const xAtZero = await getPreviewImgX();
    await parallax.fill("100");
    await parallax.dispatchEvent("input");
    await expect(page.locator("#carousel-parallax-out")).toContainText("1.00 (trailing edge)");
    const xAtOne = await getPreviewImgX();
    expect(xAtOne).not.toBe(xAtZero);

    // Cycle all 4 indicator styles and confirm each paints onto the canvas
    for (const [style, label] of [
        ["worm", "Worm"],
        ["pill", "Expanding Pill"],
        ["dots", "Scrolling Dots"],
        ["segmented", "Segmented Bar"],
    ]) {
        const btn = page.locator(`[data-indicator-style="${style}"]`);
        await btn.click();
        await expect(btn).toHaveAttribute("aria-pressed", "true");
        await expect(canvas).toHaveAttribute("aria-label", new RegExp(label));
        const painted = await canvas.evaluate((el) => {
            const data = el.getContext("2d").getImageData(0, 0, el.width, el.height).data;
            let count = 0;
            for (let i = 3; i < data.length; i += 4) if (data[i] > 0) count++;
            return count;
        });
        expect(painted, `${style} canvas pixels`).toBeGreaterThan(20);
    }
});

test("Next Modern Interactions Lab exercises pinch/zoom, 2D drag lasso, foldable hinge, prepend anchor, collapsing chrome, 1M rows, and 3-layer parallax", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.goto("/next/demos/#lab-modern-interactions");

    // 1. Pinch/Zoom: column tiers 1..4 via buttons & slider preserve Δ focal Y: 0 px
    const pinchGrid = page.locator("[data-pinch-grid]");
    const pinchDelta = page.locator('[data-pinch-metric="delta"]');
    const pinchSlider = page.locator("#pinch-zoom-slider");
    for (const cols of [1, 2, 4, 3]) {
        await page.locator(`[data-zoom-cols="${cols}"]`).click();
        await expect(pinchGrid).toHaveAttribute("data-cols", String(cols));
        await expect(page.locator('[data-pinch-metric="cols"]')).toHaveText(`Columns: ${cols}`);
        await expect(pinchDelta).toHaveText("Δ focal Y: 0 px");
    }
    await pinchSlider.fill("180");
    await pinchSlider.dispatchEvent("input");
    await pinchSlider.dispatchEvent("change");
    await expect(pinchGrid).toHaveAttribute("data-cols", "2");
    await expect(pinchDelta).toHaveText("Δ focal Y: 0 px");

    // 2. 2D Drag Lasso: pointer drag selects range, sample button updates range, clear resets to 0
    const tile0 = page.locator('[data-lasso-tile="0"]');
    const tile5 = page.locator('[data-lasso-tile="5"]');
    await tile0.scrollIntoViewIfNeeded();
    await expect(page.locator("#lab-drag-lasso")).toHaveAttribute("data-lab-ready", "true");
    const b0 = await tile0.boundingBox();
    const b5 = await tile5.boundingBox();
    await page.mouse.move(b0.x + b0.width / 2, b0.y + b0.height / 2);
    await page.mouse.down();
    await page.mouse.move(b5.x + b5.width / 2, b5.y + b5.height / 2, { steps: 6 });
    await page.mouse.up();
    await expect(page.locator('[data-lasso-metric="count"]')).toHaveText("Selected: 6 / 16");
    await expect(page.locator('[data-lasso-metric="range"]')).toHaveText("Range: #01–#06");

    await page.locator("[data-lasso-sample]").click();
    await expect(page.locator('[data-lasso-metric="count"]')).toHaveText("Selected: 8 / 16");
    await expect(page.locator('[data-lasso-metric="range"]')).toHaveText("Range: #03–#10");

    await page.locator("[data-lasso-clear]").click();
    await expect(page.locator('[data-lasso-metric="count"]')).toHaveText("Selected: 0 / 16");
    await expect(page.locator('[data-lasso-metric="range"]')).toHaveText("Range: none");

    // 3. Foldable Hinge: flat / book / tabletop + span policies keep 0 occluded cards
    const hingeStage = page.locator("[data-hinge-stage]");
    const hingeOccluded = page.locator('[data-hinge-metric="occluded"]');
    for (const posture of ["flat", "book", "tabletop"]) {
        await page.locator(`[data-hinge-posture="${posture}"]`).click();
        await expect(hingeStage).toHaveAttribute("data-posture", posture);
        for (const span of ["left", "right", "across"]) {
            await page.locator(`[data-hinge-span="${span}"]`).click();
            await expect(hingeStage).toHaveAttribute("data-span", span);
            await expect(hingeOccluded).toHaveText("Occluded cards: 0");
        }
        if (posture !== "flat") {
            const overlaps = await page.evaluate(() => {
                const crease = document
                    .querySelector("[data-hinge-crease]")
                    .getBoundingClientRect();
                const cards = [...document.querySelectorAll(".hinge-card")];
                return cards.filter((c) => {
                    const r = c.getBoundingClientRect();
                    return (
                        r.right > crease.left + 0.5 &&
                        r.left < crease.right - 0.5 &&
                        r.bottom > crease.top + 0.5 &&
                        r.top < crease.bottom - 0.5
                    );
                }).length;
            });
            expect(overlaps, `${posture} crease overlaps`).toBe(0);
        }
    }

    // 4. Prepend Anchor: scroll mid -> +5 new dispatches keeps Δ jump: 0 px & shows ↑ 5 new pill -> pill scrolls to top
    const prependViewport = page.locator("[data-prepend-viewport]");
    const prependPill = page.locator("[data-prepend-pill]");
    await page.locator("[data-prepend-scroll-mid]").click();
    await expect(page.locator('[data-prepend-metric="anchor"]')).toContainText(
        "Top visible: Dispatch #10",
    );
    await page.locator("[data-prepend-add]").click();
    await expect(page.locator('[data-prepend-metric="anchor"]')).toHaveText(
        "Top visible: Dispatch #10 · Δ jump: 0 px",
    );
    await expect(page.locator('[data-prepend-metric="total"]')).toHaveText("Total dispatches: 23");
    await expect(prependPill).toBeVisible();
    await expect(prependPill).toHaveText("↑ 5 new");
    await prependPill.click();
    await expect.poll(() => prependViewport.evaluate((el) => Math.round(el.scrollTop))).toBe(0);
    await expect(prependPill).toBeHidden();

    // 5. Collapsing Chrome: scroll down collapses hero & hides FAB; scroll up reveals FAB; scrubber jumps cleanly
    const chromeViewport = page.locator("[data-chrome-viewport]");
    const chromeFab = page.locator("button[data-chrome-fab]");
    await chromeViewport.scrollIntoViewIfNeeded();
    await expect(page.locator("#lab-collapsing-chrome")).toHaveAttribute("data-lab-ready", "true");
    await chromeViewport.evaluate((el) => {
        el.scrollTop = 220;
        el.dispatchEvent(new Event("scroll"));
    });
    await expect(page.locator('[data-chrome-metric="collapse"]')).toHaveText(
        "Collapse progress: 100%",
    );
    await expect(chromeFab).toHaveAttribute("data-hidden", "true");
    await expect(page.locator('[data-chrome-metric="fab"]')).toHaveText("Floating chrome: Hidden");

    await chromeViewport.evaluate((el) => {
        el.scrollTop = 140;
        el.dispatchEvent(new Event("scroll"));
    });
    await expect(chromeFab).toHaveAttribute("data-hidden", "false");
    await expect(page.locator('[data-chrome-metric="fab"]')).toHaveText("Floating chrome: Visible");

    await page.locator('[data-chrome-section="2"]').click();
    await expect(page.locator('[data-chrome-section="2"]')).toHaveAttribute("aria-current", "true");
    await expect(page.locator('[data-chrome-metric="section"]')).toHaveText(
        "Active section: Basin",
    );

    // 6. 1,000,000-Row Jump: #750,000 jumps with 12 mounted DOM rows; patching #500,000 shifts downstream offset by +40 px
    await page.locator('[data-million-jump="749999"]').click();
    await expect(page.locator('[data-million-metric="row"]')).toContainText(
        "Row: #749,999 / 1,000,000",
    );
    const mountedRows = await page.locator("#lab-million-rows .million-row").count();
    expect(mountedRows).toBe(12);
    expect(mountedRows).toBeLessThanOrEqual(16);

    const parseOffset = async () => {
        const text = await page.locator('[data-million-metric="offset"]').textContent();
        const match = text.match(/64-bit offset:\s*([\d,]+)\s*px/);
        expect(match, `Unexpected offset text: ${text}`).toBeTruthy();
        return Number(match[1].replaceAll(",", ""));
    };
    const offsetBefore = await parseOffset();
    await page.locator("[data-million-patch]").click();
    await expect(page.locator('[data-million-metric="deltas"]')).toContainText(
        "Sparse deltas K: 1",
    );
    expect(await parseOffset()).toBe(offsetBefore + 40);

    // 7. 3-Layer Depth Parallax: scrub moves far/mid/fore; #reduced-motion-toggle locks far & mid to 0 px while fore still moves
    const depthSlider = page.locator("#depth-parallax-slider");
    const layerX = () =>
        page.evaluate(() => {
            const tx = (sel) =>
                Math.round(
                    new DOMMatrixReadOnly(getComputedStyle(document.querySelector(sel)).transform)
                        .m41,
                );
            return {
                far: tx('[data-depth-layer="far"]'),
                mid: tx('[data-depth-layer="mid"]'),
                fore: tx('[data-depth-layer="fore"]'),
            };
        });
    await depthSlider.scrollIntoViewIfNeeded();
    await expect(page.locator("#lab-depth-parallax")).toHaveAttribute("data-lab-ready", "true");
    await depthSlider.fill("80");
    await depthSlider.dispatchEvent("input");
    await expect.poll(layerX).toEqual({ far: -80, mid: -176, fore: -320 });

    await page.locator("#reduced-motion-toggle").click();
    await expect(page.locator('[data-depth-metric="motion"]')).toHaveText(
        "Motion: Reduced (backdrops locked)",
    );
    await expect.poll(layerX).toEqual({ far: 0, mid: 0, fore: -320 });

    await depthSlider.fill("100");
    await depthSlider.dispatchEvent("input");
    await expect.poll(layerX).toEqual({ far: 0, mid: 0, fore: -400 });
});

test("Next TwinCodeTabs sync across sections, persist across reload, and keep both code blocks visible without JS", async ({
    page,
    browser,
    baseURL,
}) => {
    await page.goto("/next/demos/");

    const spatialDetails = page.locator("#lab-spatial-3d details.twin-snippet");
    const carouselDetails = page.locator("#lab-m3-carousel details.twin-snippet");
    await spatialDetails.locator("summary").click();
    await carouselDetails.locator("summary").click();

    await expect(spatialDetails.locator('[data-twin-tab="views"]')).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await expect(spatialDetails.locator('[data-twin-panel="views"]')).toBeVisible();
    await expect(spatialDetails.locator('[data-twin-panel="compose"]')).toBeHidden();
    const views = spatialDetails.locator('[data-twin-tab="views"]');
    const compose = spatialDetails.locator('[data-twin-tab="compose"]');
    await views.press("ArrowRight");
    await expect(compose).toBeFocused();
    await expect(spatialDetails.locator('[data-twin-panel="views"]')).toHaveJSProperty(
        "inert",
        true,
    );
    await expect(spatialDetails.locator('[data-twin-panel="compose"]')).toHaveJSProperty(
        "inert",
        false,
    );
    await expect(carouselDetails.locator('[data-twin-tab="compose"]')).toHaveAttribute(
        "tabindex",
        "0",
    );
    await page.keyboard.press("Home");
    await expect(views).toBeFocused();
    await expect(carouselDetails.locator('[data-twin-panel="compose"]')).toHaveJSProperty(
        "inert",
        true,
    );

    // Switching to Jetpack Compose syncs across all TwinCodeTabs instances
    await spatialDetails.locator('[data-twin-tab="compose"]').click();
    await expect(spatialDetails.locator('[data-twin-tab="compose"]')).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await expect(spatialDetails.locator('[data-twin-panel="compose"]')).toBeVisible();
    await expect(spatialDetails.locator('[data-twin-panel="views"]')).toBeHidden();
    await expect(carouselDetails.locator('[data-twin-tab="compose"]')).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await expect(carouselDetails.locator('[data-twin-panel="compose"]')).toBeVisible();
    await expect(carouselDetails.locator('[data-twin-panel="views"]')).toBeHidden();

    // Selection persists across reload
    await page.reload();
    await carouselDetails.locator("summary").click();
    await expect(carouselDetails.locator('[data-twin-tab="compose"]')).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await expect(carouselDetails.locator('[data-twin-panel="compose"]')).toBeVisible();

    // Switch back to Views / XML cleanly
    await carouselDetails.locator('[data-twin-tab="views"]').click();
    await expect(carouselDetails.locator('[data-twin-tab="views"]')).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await expect(carouselDetails.locator('[data-twin-panel="views"]')).toBeVisible();

    // With JS disabled, both Views and Compose code blocks remain visible and readable inside <details>
    const noJsPage = await browser.newPage({ javaScriptEnabled: false, baseURL });
    try {
        await noJsPage.goto("/next/demos/");
        await expect(noJsPage.locator(".motion-lab")).toHaveAttribute(
            "data-reduced-motion",
            "false",
        );
        await expect(noJsPage.locator("#reduced-motion-toggle")).toBeHidden();
        const noJsDetails = noJsPage.locator("#lab-spatial-3d details.twin-snippet");
        await noJsDetails.locator("summary").click();
        await expect(noJsDetails.locator("[data-twin-tablist]")).toBeHidden();
        await expect(noJsDetails.locator('[data-twin-panel="views"] pre code')).toBeVisible();
        await expect(noJsDetails.locator('[data-twin-panel="compose"] pre code')).toBeVisible();
        await expect(noJsDetails.locator('[data-twin-panel="views"]')).toContainText(
            "CardTransformPresets.coverFlow3D()",
        );
        await expect(noJsDetails.locator('[data-twin-panel="compose"]')).toContainText(
            "LazyParchmentCardDeck",
        );
    } finally {
        await noJsPage.close();
    }
});

for (const width of [320, 390, 1280]) {
    test(`/next/demos/ has zero horizontal overflow at ${width}px with overlays off, on, and deck mode active`, async ({
        page,
    }) => {
        await page.setViewportSize({ width, height: 860 });
        await page.goto("/next/demos/");
        for (const step of ["default", "overlays-on", "deck-mode"]) {
            if (step === "overlays-on") await page.locator("#overlay-toggle").click();
            if (step === "deck-mode") await page.locator('[data-spatial-preset="deck"]').click();
            const overflow = await page.evaluate(async () => {
                await document.fonts.ready;
                return Math.max(
                    document.documentElement.scrollWidth - window.innerWidth,
                    document.querySelector(".topbar").scrollWidth -
                        document.querySelector(".topbar").clientWidth,
                );
            });
            expect(overflow, `/next/demos/ at ${width}px (${step})`).toBeLessThan(2);
        }
    });
}

for (const colorScheme of ["light", "dark"]) {
    test(`${colorScheme} WCAG 2.1 AA accessibility on /next/demos/ with overlays off, on, and deck mode pinned`, async ({
        page,
    }) => {
        await page.emulateMedia({ colorScheme });
        await page.setViewportSize({ width: 1280, height: 860 });
        await page.goto("/next/demos/");
        for (const step of ["overlays-off", "overlays-on", "deck-pinned"]) {
            if (step === "overlays-on") await page.locator("#overlay-toggle").click();
            if (step === "deck-pinned") {
                await page.locator('[data-spatial-preset="deck"]').click();
                await page.locator('[data-spatial-pin="light"]').click();
            }
            const results = await new AxeBuilder({ page })
                .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                .analyze();
            expect(
                results.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
                `/next/demos/ ${colorScheme} (${step})`,
            ).toEqual([]);
        }
    });
}

test("Deck preview buttons promote on Enter and Space and release pointer capture after a cancelled drag", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.goto("/next/demos/#lab-spatial-3d");
    await page.locator('[data-spatial-preset="deck"]').click();
    const stage = page.locator("[data-spatial-stage]");
    const peekCard = stage.locator('[data-spatial-card][data-deck-depth="1"]');
    const peekButton = peekCard.locator("button[data-spatial-peek]");
    const peekId = await peekCard.getAttribute("data-card-id");
    const promoted = stage.locator(`[data-spatial-card][data-card-id="${peekId}"]`);
    await expect(peekCard).not.toHaveAttribute("tabindex");
    await expect(peekCard.locator("[data-spatial-pin]")).toHaveJSProperty("inert", true);
    await expect(peekButton).toHaveAccessibleName("Bring Fog Arch to front");
    await peekButton.focus();
    await expect(peekButton).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(promoted).toHaveAttribute("data-deck-depth", "0");
    await expect(promoted).not.toHaveAttribute("tabindex");
    await expect(promoted).not.toHaveAttribute("aria-label", /Bring/);
    await expect(promoted.locator("[data-spatial-peek]")).toHaveJSProperty("hidden", true);
    await expect(promoted.locator("[data-spatial-pin]")).toHaveJSProperty("inert", false);
    await expect(stage).toBeFocused();

    // Off-stage drag release from peeking card must not leave dangling deckPtr
    await stage.evaluate((element) =>
        element.scrollIntoView({ block: "center", behavior: "instant" }),
    );
    const peekPt = await page.evaluate(() => {
        const topRect = document
            .querySelector('[data-spatial-card][data-deck-depth="0"]')
            .getBoundingClientRect();
        const peekRect = document
            .querySelector('[data-spatial-card][data-deck-depth="1"]')
            .getBoundingClientRect();
        return {
            x: peekRect.left + peekRect.width * 0.5,
            y: Math.min(peekRect.bottom - 4, topRect.bottom + 8),
        };
    });
    const topBeforeOffStage = await page
        .locator('[data-spatial-card][data-deck-depth="0"]')
        .getAttribute("data-card-id");
    await page.mouse.move(peekPt.x, peekPt.y);
    await page.mouse.down();
    await page.mouse.move(10, 10, { steps: 4 });
    await page.mouse.up();
    // Moving > 10px cancels peek promotion and cleans up capture cleanly
    await expect(page.locator('[data-spatial-card][data-deck-depth="0"]')).toHaveAttribute(
        "data-card-id",
        topBeforeOffStage,
    );
    await expect(peekCard).not.toHaveAttribute("tabindex");
    await expect(peekButton).toHaveAccessibleName("Bring Signal Point to front");
    await peekButton.press("Space");
    await expect(stage.locator('[data-deck-depth="0"]')).toHaveAttribute("data-card-id", "light");
    await expect(stage).toBeFocused();
});

test("Carousel switches to dots for 100 items and schedules no autoplay frames while focused", async ({
    page,
}) => {
    await page.goto("/next/demos/#lab-m3-carousel");
    await expect(page.locator("#lab-m3-carousel")).toHaveAttribute("data-lab-ready", "true");
    await page.locator('[data-indicator-style="pill"]').click();
    await expect(page.locator('[data-indicator-style="pill"]')).toHaveAttribute(
        "aria-pressed",
        "true",
    );
    await page.locator('[data-carousel-toggle="hundredItems"]').click();
    await expect(page.locator('[data-indicator-style="dots"]')).toHaveAttribute(
        "aria-pressed",
        "true",
    );
    await expect(page.locator('[data-carousel-metric="mask"]')).toContainText(
        "Scrolling Dots (7 drawn / 100)",
    );
    const preview = page.locator('[data-carousel-card][data-card-index="1"]');
    const previewButton = preview.locator("button[data-carousel-focus]");
    await expect(previewButton).toHaveAccessibleName("Center Fog Arch #2");
    await expect(preview.locator("img")).toHaveAttribute("alt", "Fog Arch #2");
    await expect(preview.locator("strong")).toHaveText("Fog Arch #2");
    await expect(
        page.locator("[data-carousel-card][data-card-index]").filter({ visible: false }),
    ).toHaveCount(0);
    await page.locator('[data-carousel-toggle="hundredItems"]').click();
    await expect(previewButton).toHaveAccessibleName("Center Fog Arch");
    await expect(preview.locator("img")).toHaveAttribute("alt", "Fog Arch");
    await expect(preview.locator("strong")).toHaveText("Fog Arch");

    const carouselStage = page.locator("[data-carousel-stage]");
    await page.locator('[data-carousel-toggle="autoplay"]').click();
    await expect(page.locator('[data-carousel-metric="autoplay"]')).toHaveText(
        "Auto-play: Playing",
    );
    await carouselStage.focus();
    await expect(page.locator('[data-carousel-metric="autoplay"]')).toHaveText(
        "Auto-play: Paused (Focused)",
    );
    const idleRafCalls = await page.evaluate(async () => {
        const orig = window.requestAnimationFrame;
        // Let the in-flight frame retire, then observe 15 presentation frames
        // without counting the probe itself as scheduler work.
        const nextFrame = () => new Promise((resolve) => orig.call(window, resolve));
        await nextFrame();
        let count = 0;
        window.requestAnimationFrame = (cb) => {
            count += 1;
            return orig.call(window, cb);
        };
        try {
            for (let frame = 0; frame < 15; ++frame) await nextFrame();
        } finally {
            window.requestAnimationFrame = orig;
        }
        return count;
    });
    expect(idleRafCalls).toBe(0);
    await page.locator('[data-carousel-toggle="autoplay"]').click();
});

test("A lasso drag leaves keyboard activation and range selection available", async ({ page }) => {
    await page.goto("/next/demos/#lab-drag-lasso");
    const tile0 = page.locator('[data-lasso-tile="0"]');
    const tile3 = page.locator('[data-lasso-tile="3"]');
    const tile8 = page.locator('[data-lasso-tile="8"]');
    await tile0.scrollIntoViewIfNeeded();
    await expect(page.locator("#lab-drag-lasso")).toHaveAttribute("data-lab-ready", "true");
    const b0 = await tile0.boundingBox();
    const b3 = await tile3.boundingBox();
    await page.mouse.move(b0.x + b0.width / 2, b0.y + b0.height / 2);
    await page.mouse.down();
    await page.mouse.move(b3.x + b3.width / 2, b3.y + b3.height / 2, { steps: 5 });
    await page.mouse.up();
    await expect(tile8).toHaveAttribute("aria-pressed", "false");
    await tile8.focus();
    await page.keyboard.press("Enter");
    await expect(tile8).toHaveAttribute("aria-pressed", "true");

    await page.keyboard.press("ArrowRight");
    await expect(page.locator('[data-lasso-tile="9"]')).toBeFocused();
    await page.keyboard.press("Shift+ArrowDown");
    await expect(page.locator('[data-lasso-tile="13"]')).toBeFocused();
    await expect(page.locator("[data-lasso-status]")).toContainText("#09–#14");
});

test("Flat hinge keeps both panes visible under either span policy", async ({ page }) => {
    await page.goto("/next/demos/#lab-foldable-hinge");
    await expect(page.locator("#lab-foldable-hinge")).toHaveAttribute("data-lab-ready", "true");
    await page.locator('[data-hinge-posture="flat"]').click();
    for (const span of ["left", "right"]) {
        await page.locator(`[data-hinge-span="${span}"]`).click();
        const flatStyles = await page.evaluate(() => {
            const p = document.querySelector('[data-hinge-pane="primary"]');
            const s = document.querySelector('[data-hinge-pane="secondary"]');
            return {
                primaryOpacity: Number(getComputedStyle(p).opacity),
                secondaryOpacity: Number(getComputedStyle(s).opacity),
                primaryDisplay: getComputedStyle(p).display,
                secondaryDisplay: getComputedStyle(s).display,
            };
        });
        expect(flatStyles.primaryOpacity, `flat span=${span} primary opacity`).toBe(1);
        expect(flatStyles.secondaryOpacity, `flat span=${span} secondary opacity`).toBe(1);
        expect(flatStyles.primaryDisplay).toBe("contents");
        expect(flatStyles.secondaryDisplay).toBe("contents");
    }
});

test("Collapsing chrome hides its floating button and moves focus to the viewport", async ({
    page,
}) => {
    await page.goto("/next/demos/#lab-collapsing-chrome");
    const chromeViewport = page.locator("[data-chrome-viewport]");
    const chromeFab = page.locator("button[data-chrome-fab]");
    await chromeViewport.scrollIntoViewIfNeeded();
    await expect(page.locator("#lab-collapsing-chrome")).toHaveAttribute("data-lab-ready", "true");
    await expect(chromeFab).not.toHaveAttribute("tabindex");
    await expect(chromeFab).toHaveJSProperty("inert", false);
    await expect(chromeFab).not.toHaveAttribute("aria-hidden");
    await chromeFab.focus();
    await expect(chromeFab).toBeFocused();
    await chromeViewport.evaluate((el) => {
        el.scrollTop = 240;
        el.dispatchEvent(new Event("scroll"));
    });
    await expect(chromeFab).toHaveAttribute("data-hidden", "true");
    await expect(chromeFab).not.toHaveAttribute("tabindex");
    await expect(chromeFab).toHaveJSProperty("inert", true);
    await expect(chromeFab).toHaveAttribute("aria-hidden", "true");
    await expect(chromeViewport).toBeFocused();
    await chromeFab.evaluate((button) => button.focus());
    await expect(chromeViewport).toBeFocused();
    await chromeViewport.evaluate((el) => {
        el.scrollTop = 120;
        el.dispatchEvent(new Event("scroll"));
    });
    await expect(chromeFab).toHaveAttribute("data-hidden", "false");
    await expect(chromeFab).not.toHaveAttribute("tabindex");
    await expect(chromeFab).toHaveJSProperty("inert", false);
    await expect(chromeFab).not.toHaveAttribute("aria-hidden");

    await chromeFab.focus();
    await expect(chromeFab).toBeFocused();
});

test("Million-row jump and patch buttons match the announced zero-based indices", async ({
    page,
}) => {
    await page.goto("/next/demos/#lab-million-rows");
    await expect(page.locator('[data-million-jump="0"]')).toHaveText("Row #0");
    await expect(page.locator('[data-million-jump="249999"]')).toHaveText("#249,999");
    await expect(page.locator('[data-million-jump="749999"]')).toHaveText("#749,999");
    await expect(page.locator('[data-million-jump="999999"]')).toHaveText("#999,999");
    await expect(page.locator("[data-million-patch]")).toHaveText("Patch #499,999 (+40 px)");
    await page.locator('[data-million-jump="249999"]').click();
    await expect(page.locator("[data-million-status]")).toContainText("row #249,999");
});

test("A cold Next page mounts spatial controls and code tabs before loading the other labs", async ({
    page,
}) => {
    await page.goto("/next/demos/");
    const carousel = page.locator("#lab-m3-carousel");
    const pinch = page.locator("#lab-pinch-zoom");
    const tv = page.locator("#lab-tv-focus");
    await expect(page.locator(".motion-lab")).toHaveAttribute("data-reduced-motion", "false");
    await expect(page.locator("#lab-spatial-3d")).toHaveAttribute("data-lab-ready", "true");
    await expect(tv.locator("[data-twin-tabs]")).toHaveAttribute("data-hydrated", "true");
    for (const section of [carousel, pinch, tv]) {
        await expect(section).toBeAttached();
        await expect(section).not.toHaveAttribute("data-lab-ready");
    }

    await page.locator("#reduced-motion-toggle").click();
    await carousel.scrollIntoViewIfNeeded();
    await expect(carousel).toHaveAttribute("data-lab-ready", "true");
    await carousel.locator('[data-carousel-toggle="autoplay"]').click();
    await expect(carousel.locator('[data-carousel-metric="autoplay"]')).toHaveText(
        "Auto-play: Paused (Reduced motion)",
    );
    await expect(tv).not.toHaveAttribute("data-lab-ready");
    await page.goto("/next/demos/#lab-pinch-zoom");
    await expect(pinch).toHaveAttribute("data-lab-ready", "true");
    await expect(tv).not.toHaveAttribute("data-lab-ready");
});

test("The first D-pad key is delivered exactly once when focus precedes the lazy import", async ({
    page,
}) => {
    await page.goto("/next/demos/");
    const tv = page.locator("#lab-tv-focus");
    const first = tv.locator("[data-tv-card]").first();
    await expect(first).not.toBeInViewport();
    await expect(tv).not.toHaveAttribute("data-lab-ready");
    const requested = Promise.withResolvers();
    const release = Promise.withResolvers();
    // Hold the first script fetched after startup without depending on a chunk filename.
    await page.route(
        "**/_astro/*.js",
        async (route) => {
            requested.resolve();
            await release.promise;
            await route.continue();
        },
        { times: 1 },
    );
    try {
        await first.evaluate((button) => button.focus({ preventScroll: true }));
        await requested.promise;
        await expect(first).toBeFocused();
        await page.keyboard.press("ArrowRight");
        await expect(first).toBeFocused();
        await expect(tv).not.toHaveAttribute("data-lab-ready");
    } finally {
        release.resolve();
    }
    await expect(tv).toHaveAttribute("data-lab-ready", "true");
    await expect(tv.locator("[data-tv-card]").nth(1)).toBeFocused();
    await tv.scrollIntoViewIfNeeded();
    await page.keyboard.press("ArrowRight");
    await expect(tv.locator("[data-tv-card]").nth(2)).toBeFocused();
});

test("Carousel preview buttons center a print from the keyboard and return focus to the stage", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/next/demos/#lab-m3-carousel");
    const stage = page.locator("[data-carousel-stage]");
    const active = page.locator('[data-carousel-metric="active"]');
    const preview = stage.getByRole("button", { name: "Center Fog Arch" });
    await expect(preview).toBeVisible();
    await preview.press("Enter");
    await expect(stage).toBeFocused();
    await expect(active).toHaveText("Active: 2 / 6 · Fog Arch");
    await expect(preview).toHaveCount(0);
    await page.keyboard.press("Home");
    await expect(active).toHaveText("Active: 1 / 6 · Signal Point");
    await preview.press("Space");
    await expect(stage).toBeFocused();
    await expect(active).toHaveText("Active: 2 / 6 · Fog Arch");
    await page.keyboard.press("ArrowRight");
    await expect(active).toHaveText("Active: 3 / 6 · Red Wharf");
    await expect(stage.locator("[data-carousel-card][tabindex]")).toHaveCount(0);
});

test("Pinch tiles expose a single pressed focal anchor across keyboard and pointer changes", async ({
    page,
}) => {
    await page.goto("/next/demos/#lab-pinch-zoom");
    const grid = page.locator("[data-pinch-grid]");
    const buttons = grid.locator("button[data-pinch-tile]");
    const pressed = grid.getByRole("button", { pressed: true });
    await expect(buttons).toHaveCount(12);
    await expect(grid.locator("[data-pinch-tile][tabindex]")).toHaveCount(0);
    await expect(pressed).toHaveAccessibleName(/Tide Pool\s*#5/);
    const first = buttons.first();
    await first.press("Space");
    await expect(first).toBeFocused();
    await expect(pressed).toHaveAccessibleName(/Signal Point\s*#1/);
    await expect(grid.locator('[data-focal="true"]')).toHaveAttribute("data-pinch-tile", "0");
    await expect(page.locator("[data-pinch-status]")).toHaveText(
        "Focal anchor moved to Signal Point (#1).",
    );
    await buttons.nth(1).press("Enter");
    await expect(pressed).toHaveAccessibleName(/Fog Arch\s*#2/);
    await buttons.nth(2).click();
    await expect(pressed).toHaveAccessibleName(/Red Wharf\s*#3/);
    await expect(page.locator('[data-pinch-metric="anchor"]')).toHaveText(
        "Focal anchor: Red Wharf (#3)",
    );
});

async function expectTvFocus(section, shelf, title) {
    const card = section.getByRole("group", { name: shelf }).getByRole("button", { name: title });
    await expect(card).toBeFocused();
    await expect(card).toHaveAttribute("aria-current", "true");
    await expect(card).toHaveAttribute("tabindex", "0");
    await expect(section.locator('[data-tv-card][aria-current="true"]')).toHaveCount(1);
    await expect(section.locator('[data-tv-card][tabindex="0"]')).toHaveCount(1);
    await expect(section.locator('[data-tv-metric="rail"]')).toHaveText("Rail: " + shelf);
    await expect(section.locator('[data-tv-metric="card"]')).toContainText(title);
    return card;
}

async function expectTvAlignment(card) {
    await expect
        .poll(() =>
            card.evaluate((button) => {
                const rail = button.closest("[data-tv-rail]");
                return Math.abs(button.offsetLeft - rail.scrollLeft - rail.clientWidth * 0.16);
            }),
        )
        .toBeLessThan(1);
}

test("TV D-pad restores each shelf, maintains one Tab stop, and realigns on resize", async ({
    page,
}) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/next/demos/#lab-tv-focus");
    const tv = page.locator("#lab-tv-focus");
    await expect(tv).toHaveAttribute("data-lab-ready", "true");
    await expect(tv.locator('[data-tv-card][tabindex="-1"]')).toHaveCount(11);
    await tv.locator('[data-tv-direction="down"]').press("Tab");
    await expectTvFocus(tv, "Headlands", "Signal Point");
    await page.keyboard.press("ArrowRight");
    await page.keyboard.press("ArrowRight");
    const headlandCard = await expectTvFocus(tv, "Headlands", "Red Wharf");
    await expectTvAlignment(headlandCard);
    await page.keyboard.press("ArrowDown");
    await expectTvFocus(tv, "Harbor", "Red Wharf");
    await page.keyboard.press("End");
    await expectTvFocus(tv, "Harbor", "Fog Arch");
    await page.keyboard.press("ArrowRight");
    await expectTvFocus(tv, "Harbor", "Fog Arch");
    await page.keyboard.press("Home");
    await page.keyboard.press("ArrowRight");
    const harborCard = await expectTvFocus(tv, "Harbor", "Spruce Reach");
    await expectTvAlignment(harborCard);
    await page.keyboard.press("Enter");
    await expect(tv.locator("[data-tv-status]")).toHaveText("Selected Spruce Reach on Harbor.");
    await page.keyboard.press("ArrowUp");
    await expectTvFocus(tv, "Headlands", "Red Wharf");
    await page.keyboard.press("Space");
    await expect(tv.locator("[data-tv-status]")).toHaveText("Selected Red Wharf on Headlands.");
    await page.setViewportSize({ width: 540, height: 844 });
    await expectTvAlignment(headlandCard);
    await expectTvAlignment(harborCard);
    await page.keyboard.press("ArrowDown");
    await expectTvFocus(tv, "Harbor", "Spruce Reach");
    await page.keyboard.press("Shift+Tab");
    await expect(tv.locator('[data-tv-direction="down"]')).toBeFocused();
    await page.keyboard.press("Tab");
    await expect(harborCard).toBeFocused();
});

test("TV remote and pointer selection honor the system motion preference at startup and on change", async ({
    page,
}) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/next/demos/#lab-tv-focus");
    const tv = page.locator("#lab-tv-focus");
    const remote = tv.getByRole("group", { name: "TV remote" });
    const motion = page.locator("#reduced-motion-toggle");
    await expect(tv).toHaveAttribute("data-lab-ready", "true");
    await expect(motion).toHaveAttribute("aria-pressed", "true");
    await expect(page.locator("[data-spatial-stage]")).toHaveCSS("perspective", "none");
    const rail = tv.getByRole("group", { name: "Headlands" });
    await rail.evaluate((element) => {
        const scroll = element.scrollTo.bind(element);
        element.scrollTo = (options) => {
            element.dataset.lastScroll = options.behavior;
            scroll(options);
        };
    });
    await remote.getByRole("button", { name: "Right" }).click();
    const card = await expectTvFocus(tv, "Headlands", "Fog Arch");
    await expect(rail).toHaveAttribute("data-last-scroll", "instant");
    await expectTvAlignment(card);
    await remote.getByRole("button", { name: "Down" }).click();
    await expectTvFocus(tv, "Harbor", "Red Wharf");
    await remote.getByRole("button", { name: "Up" }).click();
    await expectTvFocus(tv, "Headlands", "Fog Arch");
    await page.emulateMedia({ reducedMotion: "no-preference" });
    await expect(motion).toHaveAttribute("aria-pressed", "false");
    await remote.getByRole("button", { name: "Left" }).click();
    await expectTvFocus(tv, "Headlands", "Signal Point");
    await expect(rail).toHaveAttribute("data-last-scroll", "smooth");
    await page.emulateMedia({ reducedMotion: "reduce" });
    await expect(motion).toHaveAttribute("aria-pressed", "true");
    await expect(rail).toHaveAttribute("data-last-scroll", "instant");
    await card.click();
    await expectTvFocus(tv, "Headlands", "Fog Arch");
    await expect(tv.locator("[data-tv-status]")).toHaveText("Selected Fog Arch on Headlands.");
});
