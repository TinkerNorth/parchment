import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { test } from "node:test";
import {
    GALLERY_PRINTS,
    LAB_SECTIONS,
    PRINTS,
    adaptiveMetrics,
    computeJustifiedLayout,
    computeMasonryLayout,
    parallaxOffsets,
    removeItemWithSnapshot,
    reorderItem,
    restoreRemovedItem,
    scrubState,
    settlePaging,
    settleSnap,
} from "../src/lib/lab.mjs";

test("Snap vs Paging diverge on both incomplete gestures and strong flings", () => {
    // Incomplete short gesture (+0.35 card): Snap stays on nearest (0), Paging advances +1 (1).
    assert.equal(settleSnap(0, 0.35, PRINTS.length), 0);
    assert.equal(settlePaging(0, 0.35, PRINTS.length), 1);

    // Sub-threshold jitter (+0.1 card): both remain on current card.
    assert.equal(settleSnap(2, 0.1, PRINTS.length), 2);
    assert.equal(settlePaging(2, 0.1, PRINTS.length), 2);

    // Strong forward fling (+2.6 cards): Snap coasts +3 cards, Paging strictly clamps to +1.
    assert.equal(settleSnap(0, 2.6, PRINTS.length), 3);
    assert.equal(settlePaging(0, 2.6, PRINTS.length), 1);

    // Strong reverse fling (-2.6 cards): Snap coasts -3 cards, Paging strictly clamps to -1.
    assert.equal(settleSnap(4, -2.6, PRINTS.length), 1);
    assert.equal(settlePaging(4, -2.6, PRINTS.length), 3);

    // Clamping at finite bounds.
    assert.equal(settleSnap(0, -4, PRINTS.length), 0);
    assert.equal(settlePaging(0, -2, PRINTS.length), 0);
    assert.equal(settleSnap(5, 4, PRINTS.length), 5);
    assert.equal(settlePaging(5, 2, PRINTS.length), 5);
});

test("Parallax On vs Off calculates exact differential, static, and 1:1 locked offsets", () => {
    const start = parallaxOffsets(0, { offMode: "static" });
    assert.equal(start.fgPx, 0);
    assert.equal(start.onBgPx, 0);
    assert.equal(start.offBgPx, 0);
    assert.equal(start.deltaPx, 0);

    const midStatic = parallaxOffsets(50, { fgSpan: 400, ratio: 0.55, offMode: "static" });
    assert.equal(midStatic.fgPx, 200);
    assert.equal(midStatic.onBgPx, 110);
    assert.equal(midStatic.offBgPx, 0);
    assert.equal(midStatic.deltaPx, 110);

    const midLocked = parallaxOffsets(50, { fgSpan: 400, ratio: 0.55, offMode: "locked" });
    assert.equal(midLocked.fgPx, 200);
    assert.equal(midLocked.onBgPx, 110);
    assert.equal(midLocked.offBgPx, 200);
    assert.equal(midLocked.deltaPx, 90);

    const endStatic = parallaxOffsets(100, { fgSpan: 400, ratio: 0.55, offMode: "static" });
    assert.equal(endStatic.fgPx, 400);
    assert.equal(endStatic.onBgPx, 220);
    assert.equal(endStatic.deltaPx, 220);
});

test("Synchronized scrubber switches cleanly between STRIP interpolation and 0.5 midpoint handoff", () => {
    const stripMid = scrubState(20, "strip", 4);
    assert.equal(stripMid.fgPx, 120);
    assert.equal(stripMid.bgPx, 72);
    assert.equal(stripMid.activeScene, 1);

    // For 4 scenes (0..3), rawScene = (pct / 100) * 3.
    // At 16%, rawScene = 0.48 -> before 0.5 handoff, ONE_SCENE stays at scene 0 (bgPx = 0).
    const beforeHandoff = scrubState(16, "one-scene", 4);
    assert.equal(beforeHandoff.activeScene, 0);
    assert.equal(beforeHandoff.bgPx, 0);

    // At 17%, rawScene = 0.51 -> past 0.5 handoff, ONE_SCENE switches to scene 1 (bgPx = 120).
    const afterHandoff = scrubState(17, "one-scene", 4);
    assert.equal(afterHandoff.activeScene, 1);
    assert.equal(afterHandoff.bgPx, 120);

    const end = scrubState(100, "one-scene", 4);
    assert.equal(end.activeScene, 3);
    assert.equal(end.bgPx, 360);
});

test("a single scene keeps its background still across the full scrub range", () => {
    for (const progress of [0, 50, 100]) {
        const pose = scrubState(progress, "one-scene", 1);
        assert.equal(pose.activeScene, 0);
        assert.equal(pose.bgPx, 0);
        assert.equal(pose.fgPx, progress * 6);
    }
});

test("Adaptive reflow crosses exact 415 dp (2 lanes) to 416 dp (3 lanes) boundary and updates anchor coordinates", () => {
    const at415 = adaptiveMetrics(415, { anchorIndex: 2 });
    assert.equal(at415.lanes, 2);
    assert.equal(at415.colWidthDp, 185.5);
    assert.equal(at415.anchorRow, 2);
    assert.equal(at415.anchorCol, 1);
    assert.equal(at415.thresholdDelta, -1);

    const at416 = adaptiveMetrics(416, { anchorIndex: 2 });
    assert.equal(at416.lanes, 3);
    assert.equal(at416.colWidthDp, 120);
    assert.equal(at416.anchorRow, 1);
    assert.equal(at416.anchorCol, 3);
    assert.equal(at416.thresholdDelta, 0);

    const narrow = adaptiveMetrics(240, { anchorIndex: 2 });
    assert.equal(narrow.lanes, 1);
    assert.equal(narrow.anchorRow, 3);
    assert.equal(narrow.anchorCol, 1);
});

test("Masonry shortest-column packing and Justified balanced full-width rows match Android layout rules", () => {
    const masonry = computeMasonryLayout(GALLERY_PRINTS, 400, 2, 8);
    assert.equal(masonry.items.length, GALLERY_PRINTS.length);
    // First item goes to col 0 (leftmost tie), second to col 1.
    assert.equal(masonry.items[0].col, 0);
    assert.equal(masonry.items[1].col, 1);
    // First item is portrait (0.7 -> taller) and second is wide (1.65 -> shorter),
    // so third item must enter shorter column 1!
    assert.equal(masonry.items[2].col, 1);
    assert.ok(masonry.items[0].height > masonry.items[1].height);
    assert.equal(masonry.colWidth, 196);

    const justified = computeJustifiedLayout(GALLERY_PRINTS, 400, 110, 8);
    assert.equal(justified.items.length, GALLERY_PRINTS.length);
    assert.ok(justified.rows.length >= 2);
    for (const row of justified.rows) {
        const heights = new Set(row.items.map((item) => item.height));
        assert.equal(heights.size, 1, "Every item in a justified row must share one height");
        if (row.completed) {
            assert.equal(row.filledWidth, 400, "Completed justified row must fill container width");
        }
    }

    // Exact tie case from docs/USAGE.md: 320px container, gap 10, target 100? Check tie rule:
    // 2:1 landscape + two squares (ratios 2, 1, 1) with gap 10 in 320px -> 300/4 = 75px.
    const docExample = [
        { id: "a", ratio: 2 },
        { id: "b", ratio: 1 },
        { id: "c", ratio: 1 },
    ];
    const exampleLayout = computeJustifiedLayout(docExample, 320, 75, 10);
    assert.equal(exampleLayout.rows.length, 1);
    assert.equal(exampleLayout.rows[0].height, 75);
    assert.deepEqual(
        exampleLayout.rows[0].items.map((i) => i.width),
        [150, 75, 75],
    );
});

test("Reorder, dismiss, and undo restore items to their exact original index", () => {
    const initial = PRINTS.slice(0, 5);
    const reordered = reorderItem(initial, 1, 3);
    assert.deepEqual(
        reordered.map((i) => i.id),
        ["light", "wharf", "spruce", "arch", "pool"],
    );

    const { items: afterDismiss, removed } = removeItemWithSnapshot(reordered, 2);
    assert.equal(removed.item.id, "spruce");
    assert.equal(removed.index, 2);
    assert.equal(afterDismiss.length, 4);

    const { items: afterUndo, index: restoredIndex } = restoreRemovedItem(afterDismiss, removed);
    assert.equal(restoredIndex, 2);
    assert.deepEqual(
        afterUndo.map((i) => i.id),
        reordered.map((i) => i.id),
    );
});

test("LAB_SECTIONS catalog avoids search-isolated terms iOS/iPhone/gif in metadata", () => {
    const stableSections = LAB_SECTIONS.filter((s) => !s.previewOnly);
    const previewSections = LAB_SECTIONS.filter((s) => s.previewOnly === true);
    assert.equal(stableSections.length, 9, "Expected 9 stable motion lab sections");
    assert.equal(previewSections.length, 11, "Expected 11 Next preview-only motion lab sections");
    assert.equal(LAB_SECTIONS.length, 20, "Expected 20 total motion lab sections");
    assert.ok(previewSections.some((section) => section.id === "lab-tv-focus"));
    const ids = new Set(LAB_SECTIONS.map((s) => s.id));
    assert.equal(ids.size, LAB_SECTIONS.length);
    for (const section of LAB_SECTIONS) {
        const combined = [section.title, section.terms, ...(section.aliases || [])].join(" ");
        assert.doesNotMatch(
            combined,
            /\b(ios|iphone|gif|gifs)\b/i,
            `${section.id} metadata must not collide with isolated search queries`,
        );
        assert.ok(
            !(section.aliases || []).includes("spring"),
            `${section.id} must not use bare "spring" alias so Edge stretch keeps rank 1`,
        );
    }
});

test("Every lab controller sets loading=lazy before Object.assign(..., artwork(...)) at every dynamic img site", () => {
    const demoArtworkSites = new Set([
        "gallery.js",
        "gestures.js",
        "nested-shelves.js",
        "chapter-scrubber.js",
    ]);
    const targets = [
        { file: "../src/scripts/demos.js", expectedSites: 0 },
        ...readdirSync(new URL("../src/scripts/demos/", import.meta.url))
            .filter((name) => name.endsWith(".js"))
            .map((name) => ({
                file: "../src/scripts/demos/" + name,
                expectedSites: demoArtworkSites.has(name) ? 1 : 0,
            })),
        { file: "../src/scripts/demos-next.js", expectedSites: 0 },
        ...readdirSync(new URL("../src/scripts/labs/", import.meta.url))
            .filter((name) => name.endsWith(".js"))
            .map((name) => ({
                file: "../src/scripts/labs/" + name,
                expectedSites: name === "m3-carousel-lab.js" ? 1 : 0,
            })),
    ];
    for (const { file, expectedSites } of targets) {
        const source = readFileSync(new URL(file, import.meta.url), "utf8");
        const lines = source.split("\n");
        const assignIndices = [];
        for (let i = 0; i < lines.length; i++) {
            const match = lines[i].match(/Object\.assign\((\w+),\s*artwork\(/);
            if (match) assignIndices.push({ line: i, varName: match[1] });
        }
        assert.equal(
            assignIndices.length,
            expectedSites,
            `Expected ${expectedSites} dynamic artwork img site(s) in ${file}`,
        );
        for (const { line, varName } of assignIndices) {
            const createLine = lines
                .slice(Math.max(0, line - 5), line)
                .findIndex((text) =>
                    text.includes(`const ${varName} = document.createElement("img")`),
                );
            assert.notEqual(
                createLine,
                -1,
                `${file}:${line + 1}: expected createElement("img") for ${varName}`,
            );
            const precedingBlock = lines.slice(Math.max(0, line - 5) + createLine, line).join("\n");
            assert.ok(
                precedingBlock.includes(`${varName}.loading = "lazy";`),
                `${file}:${line + 1}: ${varName}.loading = "lazy" must be set before Object.assign(${varName}, artwork(...))`,
            );
        }
    }
});

test("MotionLab.astro and NextMotionLabs.astro source every preview track label from paths.mjs instead of hardcoding Next", () => {
    for (const file of [
        "../src/components/MotionLab.astro",
        "../src/components/NextMotionLabs.astro",
        ...readdirSync(new URL("../src/components/labs/", import.meta.url))
            .filter((name) => name.endsWith(".astro"))
            .map((name) => "../src/components/labs/" + name),
    ]) {
        const source = readFileSync(new URL(file, import.meta.url), "utf8");
        const template = source.split("---").slice(2).join("---");
        assert.doesNotMatch(
            template,
            /\bNext\b/,
            `${file} markup must use paths.mjs track helpers instead of hardcoded 'Next'`,
        );
    }
});
