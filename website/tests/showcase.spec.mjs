import { expect, test } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";

test("1. Paired Snap vs Paging diverge on identical short swipes, strong flings, and keyboard drag releases", async ({
    page,
}) => {
    await page.goto("/demos/#compare-snap-paging");
    const snapReadout = page.locator("#snap-settled");
    const pagingReadout = page.locator("#paging-settled");
    const delta = page.locator("#snap-paging-delta");

    await expect(snapReadout).toContainText("Card 1 of 6 (Signal Point)");
    await expect(pagingReadout).toContainText("Card 1 of 6 (Signal Point)");

    // Short swipe (+0.35 card): Snap settles back on nearest Card 1; Paging advances +1 to Card 2.
    await page.locator('[data-sp-gesture="short"]').click();
    await expect(snapReadout).toContainText("Card 1 of 6 (Signal Point)");
    await expect(pagingReadout).toContainText("Card 2 of 6 (Fog Arch)");
    await expect(delta).toContainText("Divergence: 1 card apart");

    // Reset and apply strong fling (+2.6 cards): Snap coasts +3 cards (1 -> 4); Paging clamps to +1 (1 -> 2).
    await page.locator('[data-sp-gesture="reset"]').click();
    await page.locator('[data-sp-gesture="fling"]').click();
    await expect(snapReadout).toContainText("Card 4 of 6 (Spruce Reach)");
    await expect(pagingReadout).toContainText("Card 2 of 6 (Fog Arch)");
    await expect(delta).toContainText("Divergence: 2 cards apart");

    // Reverse fling (-2.6 cards): Snap jumps back 3 cards (4 -> 1); Paging clamps -1 (2 -> 1).
    await page.locator('[data-sp-gesture="reverse"]').click();
    await expect(snapReadout).toContainText("Card 1 of 6 (Signal Point)");
    await expect(pagingReadout).toContainText("Card 1 of 6 (Signal Point)");

    // Keyboard slider preview + release button applies identical drag to both strips.
    const slider = page.locator("#sp-gesture-slider");
    await slider.fill("180");
    await slider.dispatchEvent("input");
    await page.locator("#sp-release-btn").click();
    await expect(snapReadout).toContainText("Card 3 of 6 (Red Wharf)");
    await expect(pagingReadout).toContainText("Card 2 of 6 (Fog Arch)");
});

test("2. Paired Parallax On vs Off updates foreground identically while diverging background travel", async ({
    page,
}) => {
    await page.goto("/demos/#compare-parallax");
    const slider = page.locator("#parallax-scroll");

    // Initial contrast at 35% is visible immediately on load.
    await expect(page.locator("#parallax-fg-px")).toHaveText("Foreground: 140 px");
    await expect(page.locator("#parallax-on-px")).toHaveText("Parallax ON bg: 77 px (0.55×)");
    await expect(page.locator("#parallax-off-px")).toHaveText(
        "Parallax OFF bg: 0 px (0.00× static)",
    );
    await expect(page.locator("#parallax-delta-px")).toHaveText("BG travel delta: Δ 77 px");

    // Jump to 50% and verify exact CSS transforms on both panes.
    await page.locator('[data-parallax-stop="50"]').click();
    await expect(page.locator("#parallax-fg-px")).toHaveText("Foreground: 200 px");
    await expect(page.locator("#parallax-on-px")).toHaveText("Parallax ON bg: 110 px (0.55×)");
    await expect(page.locator("#parallax-delta-px")).toHaveText("BG travel delta: Δ 110 px");
    await expect
        .poll(() =>
            page.evaluate(() => {
                const tx = (sel) =>
                    Math.round(
                        new DOMMatrixReadOnly(
                            getComputedStyle(document.querySelector(sel)).transform,
                        ).m41,
                    );
                return {
                    onFg: tx("#parallax-on-fg"),
                    offFg: tx("#parallax-off-fg"),
                    onBg: tx("#parallax-on-bg"),
                    offBg: tx("#parallax-off-bg"),
                };
            }),
        )
        .toEqual({ onFg: -200, offFg: -200, onBg: -110, offBg: 0 });

    // Switch OFF pane to 1:1 locked scroll (1.00x) and verify updated contrast delta.
    await page.locator('[data-parallax-off="locked"]').click();
    await expect(page.locator("#parallax-off-px")).toHaveText(
        "Parallax OFF bg: 200 px (1.00× locked)",
    );
    await expect(page.locator("#parallax-delta-px")).toHaveText("BG travel delta: Δ 90 px");

    // Keyboard arrow increment on shared slider updates both planes synchronously.
    await slider.focus();
    await page.keyboard.press("ArrowRight");
    await expect(page.locator("#parallax-pct")).toHaveText("51%");
});

test("3. Synchronized scrubber updates planes step-by-step via keyboard and switches cleanly at ONE_SCENE midpoint", async ({
    page,
}) => {
    await page.goto("/demos/#lab-scrubber");
    const scrubber = page.locator("#sync-scrubber");

    await expect(page.locator("#scrub-frame")).toHaveText("Frame 0 / 100");
    await scrubber.focus();
    await page.keyboard.press("ArrowRight");
    await expect(page.locator("#scrub-frame")).toHaveText("Frame 1 / 100");
    await expect(page.locator("#scrub-fg-px")).toHaveText("FG: 6 px");

    // Step +10 and test End/Home keyboard bounds.
    await page.locator('[data-scrub-step="10"]').click();
    await expect(page.locator("#scrub-frame")).toHaveText("Frame 11 / 100");

    // Switch to ONE_SCENE with handoff(0.5): Frame 16 stays at Scene 1 (BG 0px), Frame 17 cuts to Scene 2 (BG 120px).
    await page.locator('[data-scrub-mode="one-scene"]').click();
    await scrubber.fill("16");
    await scrubber.dispatchEvent("input");
    await expect(page.locator("#scrub-scene")).toContainText("Scene 1 of 4");
    await expect(page.locator("#scrub-bg-px")).toHaveText("BG: 0 px");

    await scrubber.fill("17");
    await scrubber.dispatchEvent("input");
    await expect(page.locator("#scrub-scene")).toContainText("Scene 2 of 4");
    await expect(page.locator("#scrub-bg-px")).toHaveText("BG: 120 px");

    await scrubber.focus();
    await page.keyboard.press("End");
    await expect(page.locator("#scrub-frame")).toHaveText("Frame 100 / 100");
    await expect(page.locator("#scrub-scene")).toContainText("Scene 4 of 4");
    await page.keyboard.press("Home");
    await expect(page.locator("#scrub-frame")).toHaveText("Frame 0 / 100");
});

for (const route of ["/demos/", "/next/demos/"]) {
    test(`ONE_SCENE cuts to a single visible background and restores STRIP on ${route}`, async ({
        page,
    }) => {
        await page.goto(route + "#lab-scrubber");
        const slider = page.locator("#sync-scrubber");
        const background = page.locator("#scrub-bg-strip");
        const foreground = page.locator("#scrub-fg-strip");
        const offset = (strip) =>
            strip.evaluate((el) => new DOMMatrixReadOnly(getComputedStyle(el).transform).m41);

        for (const reducedMotion of ["no-preference", "reduce"]) {
            await page.emulateMedia({ reducedMotion });
            await page.locator('[data-scrub-mode="one-scene"]').click();
            for (const [frame, scene] of [
                [16, 1],
                [17, 2],
                [16, 1],
                [49, 2],
                [50, 3],
                [100, 4],
            ]) {
                // Read geometry in the input task, before a sliding transition could finish.
                const cut = await slider.evaluate((input, value) => {
                    input.value = String(value);
                    input.dispatchEvent(new Event("input"));
                    const strip = document.querySelector("#scrub-bg-strip");
                    const clip = strip.parentElement.getBoundingClientRect();
                    const visible = [];
                    for (const [index, tile] of [...strip.children].entries()) {
                        const box = tile.getBoundingClientRect();
                        if (
                            tile.checkVisibility() &&
                            box.right > clip.left &&
                            box.left < clip.right &&
                            box.bottom > clip.top &&
                            box.top < clip.bottom
                        ) {
                            visible.push(index + 1);
                        }
                    }
                    return { visible, duration: getComputedStyle(strip).transitionDuration };
                }, frame);
                expect(cut, `frame ${frame}, ${reducedMotion}`).toEqual({
                    visible: [scene],
                    duration: "0s",
                });
                await expect(page.locator("#scrub-bg-px")).toHaveText(
                    `BG: ${(scene - 1) * 120} px`,
                );
            }
            await expect.poll(() => offset(foreground)).toBe(-600);
            await page.locator('[data-scrub-mode="strip"]').click();
            await expect(background.locator(".scrubber-scene-tile:visible")).toHaveCount(4);
            await slider.fill("50");
            await expect(page.locator("#scrub-bg-px")).toHaveText("BG: 180 px");
            await expect.poll(() => offset(background)).toBe(-180);
            await expect.poll(() => offset(foreground)).toBe(-300);
        }
    });
}

test("4. Adaptive reflow crosses 415 dp (2 lanes) to 416 dp (3 lanes) and tracks the anchored print", async ({
    page,
}) => {
    await page.goto("/next/demos/#lab-adaptive");
    const slider = page.locator("#adaptive-width");

    await expect(page.locator("#adaptive-size")).toHaveText("415 dp");
    await expect(page.locator("#adaptive-lanes")).toHaveText("2 lanes");
    await expect(page.locator("#adaptive-col-width")).toHaveText("Column width: 185.5 dp");
    await expect(page.locator("#adaptive-anchor")).toHaveText("Anchor: Red Wharf · Row 2, Col 1");

    // Single keyboard ArrowRight step crosses exact 415 -> 416 dp boundary.
    await slider.focus();
    await page.keyboard.press("ArrowRight");
    await expect(page.locator("#adaptive-size")).toHaveText("416 dp");
    await expect(page.locator("#adaptive-lanes")).toHaveText("3 lanes");
    await expect(page.locator("#adaptive-col-width")).toHaveText("Column width: 120.0 dp");
    await expect(page.locator("#adaptive-anchor")).toHaveText("Anchor: Red Wharf · Row 1, Col 3");

    // Selecting another tile updates the tracked anchor print across resizes.
    await page.locator('.adaptive-tile[data-anchor-idx="4"]').click();
    await expect(page.locator("#adaptive-anchor")).toHaveText("Anchor: Tide Pool · Row 2, Col 2");
    await page.locator('[data-adaptive-width="415"]').click();
    await expect(page.locator("#adaptive-anchor")).toHaveText("Anchor: Tide Pool · Row 3, Col 1");
});

test("5. Matched Masonry vs Justified gallery renders shortest-column packing beside flush balanced rows", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.goto("/next/demos/#compare-masonry-justified");

    await expect(page.locator("#masonry-canvas .gallery-tile")).toHaveCount(8);
    await expect(page.locator("#justified-canvas .gallery-tile")).toHaveCount(8);

    // Verify exact layout geometry contrast in DOM.
    const geometry = await page.evaluate(() => {
        const mTiles = [...document.querySelectorAll("#masonry-canvas .gallery-tile")].map(
            (el) => ({
                col: Number(el.dataset.col),
                width: Number(el.dataset.width),
                height: Number(el.dataset.height),
            }),
        );
        const jRows = new Map();
        for (const el of document.querySelectorAll("#justified-canvas .gallery-tile")) {
            const row = Number(el.dataset.row);
            if (!jRows.has(row)) jRows.set(row, []);
            jRows.get(row).push({
                width: Number(el.dataset.width),
                height: Number(el.dataset.height),
                right: el.offsetLeft + el.offsetWidth,
            });
        }
        return {
            masonryFirstThreeCols: mTiles.slice(0, 3).map((t) => t.col),
            masonryUniqueHeights: new Set(mTiles.map((t) => t.height)).size,
            justifiedRowUniformHeights: [...jRows.values()].every(
                (items) => new Set(items.map((i) => i.height)).size === 1,
            ),
            justifiedFirstRowFlushWidth: Math.max(...jRows.get(0).map((i) => i.right)),
            justifiedCanvasWidth: document.querySelector("#justified-canvas").offsetWidth,
        };
    });

    // Item 0 (tall portrait) in col 0, item 1 (wide) in col 1 -> item 2 enters shorter col 1.
    expect(geometry.masonryFirstThreeCols).toEqual([0, 1, 1]);
    expect(geometry.masonryUniqueHeights).toBeGreaterThan(3);
    expect(geometry.justifiedRowUniformHeights).toBe(true);
    expect(
        Math.abs(geometry.justifiedFirstRowFlushWidth - geometry.justifiedCanvasWidth),
    ).toBeLessThanOrEqual(2);

    // Changing column count and target row height dynamically reflows both canvases.
    await page.locator('[data-masonry-cols="3"]').click();
    await expect(page.locator("#masonry-stats")).toContainText("3 cols");
    await page.locator('[data-justified-target="145"]').click();
    await expect(page.locator("#justified-stats")).toContainText("rows");
});

test("6. Reorder, swipe/button dismiss, and Undo restore items to exact original index with live announcement", async ({
    page,
}) => {
    await page.goto("/demos/#lab-gestures-undo");
    const rowTitles = () => page.locator("#gesture-list .gesture-info strong").allTextContents();

    expect(await rowTitles()).toEqual([
        "Signal Point",
        "Fog Arch",
        "Red Wharf",
        "Spruce Reach",
        "Tide Pool",
    ]);

    // Button reorder: move Signal Point (index 0) down to index 1.
    await page.getByRole("button", { name: "Move down: Signal Point" }).click();
    expect(await rowTitles()).toEqual([
        "Fog Arch",
        "Signal Point",
        "Red Wharf",
        "Spruce Reach",
        "Tide Pool",
    ]);
    await expect(page.locator("#gesture-log")).toContainText("notifyItemRangeMoved(0, 1, 1)");
    await expect(page.locator("#gesture-live")).toContainText("Moved Signal Point to position 2");

    // Keyboard Alt+ArrowDown on grip handle moves Signal Point from index 1 to index 2.
    const grip = page.locator('li[data-item-id="101"] .row-grip');
    await grip.focus();
    await page.keyboard.press("Alt+ArrowDown");
    expect(await rowTitles()).toEqual([
        "Fog Arch",
        "Red Wharf",
        "Signal Point",
        "Spruce Reach",
        "Tide Pool",
    ]);
    await expect(grip).toBeFocused();

    // Dismiss Red Wharf at index 1, verify Undo bar appears and announces.
    await page.getByRole("button", { name: "Archive Red Wharf" }).click();
    expect(await rowTitles()).toEqual(["Fog Arch", "Signal Point", "Spruce Reach", "Tide Pool"]);
    await expect(page.locator("#gesture-undo-bar")).toBeVisible();
    await expect(page.locator("#gesture-undo-btn")).toBeFocused();
    await expect(page.locator("#gesture-live")).toContainText(
        "Archived Red Wharf from position 2. Undo available.",
    );

    // Undo restores Red Wharf to its exact original index (index 1, position 2).
    await page.locator("#gesture-undo-btn").click();
    expect(await rowTitles()).toEqual([
        "Fog Arch",
        "Red Wharf",
        "Signal Point",
        "Spruce Reach",
        "Tide Pool",
    ]);
    await expect(page.locator("#gesture-undo-bar")).toBeHidden();
    await expect(page.locator("#gesture-live")).toContainText("Restored Red Wharf to position 2");
    await expect(page.locator("#gesture-log")).toContainText("notifyItemRangeInserted(1, 1)");
});

test("7. Independent nested shelves retain distinct horizontal scroll positions across outer virtualization", async ({
    page,
}) => {
    await page.goto("/next/demos/#lab-nested-shelves");

    // Scroll Shelf A once (+160 px) and Shelf B twice (+320 px).
    await page.getByRole("button", { name: "Scroll Shelf A right" }).click();
    await page.getByRole("button", { name: "Scroll Shelf B right" }).click();
    await page.getByRole("button", { name: "Scroll Shelf B right" }).click();

    await expect(page.locator("#shelf-a-readout")).toContainText("160 px");
    await expect(page.locator("#shelf-b-readout")).toContainText("320 px");

    // Scroll outer feed to bottom so Shelves A and B leave viewport and recycle.
    await page.locator("#nested-bottom").click();
    await expect(page.locator('[data-shelf-row="10"]')).toHaveAttribute("data-recycled", "true");
    await expect(page.locator('[data-shelf-row="20"]')).toHaveAttribute("data-recycled", "true");

    // Return to top: ShelfStateStore restores each shelf's exact independent scrollLeft offset.
    await page.locator("#nested-top").click();
    await expect(page.locator('[data-shelf-row="10"]')).toHaveAttribute("data-recycled", "false");
    await expect(page.locator('[data-shelf-row="20"]')).toHaveAttribute("data-recycled", "false");

    const restoredOffsets = await page.evaluate(() => ({
        a: Math.round(document.querySelector('.shelf-track[data-shelf-key="10"]').scrollLeft),
        b: Math.round(document.querySelector('.shelf-track[data-shelf-key="20"]').scrollLeft),
    }));
    expect(restoredOffsets).toEqual({ a: 160, b: 320 });
    await expect(page.locator("#shelf-store-readout")).toContainText("Restored: 2");

    // Toggling ShelfStateStore OFF resets recycled shelves back to 0 px on return.
    await page.locator("#shelf-store-toggle").click();
    await expect(page.locator("#shelf-store-toggle")).toHaveAttribute("aria-pressed", "false");
    await page.locator("#nested-bottom").click();
    await page.locator("#nested-top").click();
    const unmanagedOffsets = await page.evaluate(() => ({
        a: Math.round(document.querySelector('.shelf-track[data-shelf-key="10"]').scrollLeft),
        b: Math.round(document.querySelector('.shelf-track[data-shelf-key="20"]').scrollLeft),
    }));
    expect(unmanagedOffsets).toEqual({ a: 0, b: 0 });

    // Resetting while scrolled at bottom clears recycled/restored counters to zero.
    await page.locator("#nested-bottom").click();
    await page.locator("#nested-reset").click();
    await expect(page.locator("#shelf-store-readout")).toHaveText("Recycled: 0 · Restored: 0");
});

test("8. Chapter scrubber highlights active sections and stable-ID jump follows Spruce Reach across edits", async ({
    page,
}) => {
    await page.goto("/next/demos/#lab-chapter-scrubber");

    // Initial active chapter is Spring.
    await expect(
        page.locator('#chapter-rail-buttons button[data-chapter-key="10"]'),
    ).toHaveAttribute("aria-current", "true");

    // Scrub to Autumn via chapter rail button.
    await page.locator('#chapter-rail-buttons button[data-chapter-key="30"]').click();
    await expect(
        page.locator('#chapter-rail-buttons button[data-chapter-key="30"]'),
    ).toHaveAttribute("aria-current", "true");
    await expect(page.locator("#scrubber-active-chapter")).toContainText("Autumn (key 30 · pos 6)");

    // Insert a print into Autumn -> Winter shifts from pos 9 to pos 10.
    await page.locator("#chapter-insert-autumn").click();
    await expect(page.locator('#chapter-rail-buttons button[data-chapter-key="40"]')).toContainText(
        "#10",
    );

    // Jump by stable ID 401 -> lands directly on Spruce Reach at updated pos 10 in Winter,
    // and holds aria-current="true" across async scroll animation frames.
    await page.locator("#chapter-jump-401").click();
    await page.evaluate(
        () => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))),
    );
    await expect(
        page.locator('#chapter-rail-buttons button[data-chapter-key="40"]'),
    ).toHaveAttribute("aria-current", "true");
    await expect(page.locator('#chapter-viewport [data-stable-id="401"]')).toHaveAttribute(
        "data-highlighted",
        "true",
    );
    await expect(page.locator('#chapter-viewport [data-stable-id="401"]')).toHaveAttribute(
        "data-pos",
        "10",
    );
    await expect(page.locator("#scrubber-jump-status")).toContainText(
        "smoothScrollToItemId(401, SnapAlignment(0.25, 0)) → Spruce Reach at pos 10 (Winter)",
    );

    // Direct Winter rail click also holds aria-current="true" across animation frames.
    await page.locator('#chapter-rail-buttons button[data-chapter-key="10"]').click();
    await page.locator('#chapter-rail-buttons button[data-chapter-key="40"]').click();
    await page.evaluate(
        () => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))),
    );
    await expect(
        page.locator('#chapter-rail-buttons button[data-chapter-key="40"]'),
    ).toHaveAttribute("aria-current", "true");
    await expect(page.locator("#scrubber-active-chapter")).toContainText(
        "Winter (key 40 · pos 10)",
    );
});

test("opt-in gesture and metric overlay toggle defaults off and reveals annotations cleanly when pressed", async ({
    page,
}) => {
    await page.goto("/demos/");
    const lab = page.locator(".motion-lab");
    const toggle = page.locator("#overlay-toggle");
    const snapOverlay = page.locator("#snap-overlay");

    await expect(toggle).toHaveAttribute("aria-pressed", "false");
    await expect(lab).toHaveAttribute("data-overlays", "off");
    await expect(snapOverlay).toBeHidden();

    await toggle.click();
    await expect(toggle).toHaveAttribute("aria-pressed", "true");
    await expect(lab).toHaveAttribute("data-overlays", "on");
    await expect(snapOverlay).toBeVisible();
    await expect(page.locator("#parallax-on-overlay")).toBeVisible();
    await expect(page.locator("#adaptive-overlay")).toBeVisible();
    await expect(page.locator("#gesture-overlay")).toBeVisible();

    await toggle.click();
    await expect(toggle).toHaveAttribute("aria-pressed", "false");
    await expect(snapOverlay).toBeHidden();
});

test("reduced motion keeps all interactive comparisons responsive and version switcher preserves track", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/demos/");
    await page.locator('[data-sp-gesture="fling"]').click();
    await expect(page.locator("#snap-settled")).toContainText("Card 4 of 6");
    await expect(page.locator("#paging-settled")).toContainText("Card 2 of 6");

    await page.locator(".version summary").click();
    await page.locator(".version a").click();
    await expect(page).toHaveURL(/\/next\/demos\/$/);
    await expect(page.locator("h1")).toHaveText("Interactive motion lab");
});

test("motion lab degrades cleanly with JavaScript disabled", async ({ browser, baseURL }) => {
    const page = await browser.newPage({ javaScriptEnabled: false, baseURL });
    await page.goto("/demos/");
    await expect(page.locator("h1")).toHaveText("Interactive motion lab");
    await expect(page.locator(".lab-noscript")).toBeVisible();
    await expect(page.locator("#overlay-toggle")).toBeHidden();
    await expect(page.locator('[href="/gifs/snap.gif"]')).toBeVisible();
    await expect(page.locator(".adaptive-tile").first()).toBeDisabled();
    await expect(page.locator("#chapter-rail-buttons button").first()).toBeDisabled();
    await expect(page.locator("#android-spring-evaluation")).toContainText("EdgeEffect");
    await page.close();
});

for (const width of [320, 390, 1280]) {
    test(`zero horizontal overflow on /demos/ and /next/demos/ at ${width}px`, async ({ page }) => {
        await page.setViewportSize({ width, height: 860 });
        for (const route of ["/demos/", "/next/demos/"]) {
            await page.goto(route);
            // Check with overlays both OFF and ON, including internal gallery container clipping.
            for (const overlaysOn of [false, true]) {
                if (overlaysOn) await page.locator("#overlay-toggle").click();
                const overflow = await page.evaluate(async () => {
                    await document.fonts.ready;
                    const mWrap = document.querySelector("#masonry-wrap");
                    const jWrap = document.querySelector("#justified-wrap");
                    return Math.max(
                        document.documentElement.scrollWidth - window.innerWidth,
                        document.querySelector(".topbar").scrollWidth -
                            document.querySelector(".topbar").clientWidth,
                        mWrap.scrollWidth - mWrap.clientWidth,
                        jWrap.scrollWidth - jWrap.clientWidth,
                    );
                });
                expect(overflow, `${route} at ${width}px (overlays=${overlaysOn})`).toBeLessThan(2);
            }
        }
    });
}

for (const route of ["/demos/", "/next/demos/"]) {
    for (const colorScheme of ["light", "dark"]) {
        test(`${colorScheme} WCAG 2.1 AA accessibility on ${route} (overlays off and on)`, async ({
            page,
        }) => {
            await page.emulateMedia({ colorScheme });
            await page.goto(route);
            for (const overlaysOn of [false, true]) {
                if (overlaysOn) await page.locator("#overlay-toggle").click();
                const results = await new AxeBuilder({ page })
                    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                    .analyze();
                expect(
                    results.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
                    `${route} ${colorScheme} overlays=${overlaysOn}`,
                ).toEqual([]);
            }
        });
    }
}
