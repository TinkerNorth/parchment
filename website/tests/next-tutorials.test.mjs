// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, test } from "node:test";
import { fileURLToPath } from "node:url";
import MarkdownIt from "markdown-it";
import { createSearchIndex, searchGroups } from "../src/lib/search.mjs";
import { nextTutorials, stableTutorials } from "../src/lib/tutorials.mjs";

const root = fileURLToPath(new URL("../../", import.meta.url));
const dist = join(root, "website/dist");
const md = new MarkdownIt({ html: false });
const { unescapeAll } = md.utils;

const readRepo = (relPath) => readFileSync(join(root, relPath), "utf8");
const readDist = (relPath) => readFileSync(join(dist, relPath), "utf8");

function fencedBlocks(markdown) {
    return md
        .parse(markdown, {})
        .filter((token) => token.type === "fence")
        .map((token) => ({ language: token.info.trim(), source: token.content.trimEnd() }));
}

function metaContent(html, attr, key) {
    const pattern = new RegExp(
        `<meta[^>]*\\b${attr}="${key}"[^>]*\\bcontent="([^"]*)"|<meta[^>]*\\bcontent="([^"]*)"[^>]*\\b${attr}="${key}"`,
    );
    const match = html.match(pattern);
    return match ? unescapeAll(match[1] ?? match[2] ?? "") : "";
}

const NEW_TUTORIALS = [
    {
        id: "spatial-3d",
        labAnchor: "lab-spatial-3d",
        api: "CardTransformPresets",
        sample: "spatial-3d-gallery",
        searchQueries: ["spatial 3d tutorial", "3d gallery tutorial", "coverflow 3d tutorial"],
    },
    {
        id: "card-deck",
        labAnchor: "lab-spatial-3d",
        api: "CardDeckTouchController",
        sample: "spatial-3d-gallery",
        searchQueries: ["card deck tutorial", "swipeable card deck", "swipe card deck tutorial"],
    },
    {
        id: "m3-carousel",
        labAnchor: "lab-m3-carousel",
        api: "MaskedCarouselView",
        sample: "coastal-carousel",
        searchQueries: ["m3 carousel", "material 3 carousel tutorial", "carousel tutorial"],
    },
    {
        id: "android-tv",
        labAnchor: "lab-tv-focus",
        api: "ShelfStateStore",
        sample: "coastal-shelves",
        searchQueries: [
            "Android TV",
            "Google TV",
            "Leanback",
            "10-foot",
            "gamepad",
            "controller",
            "TV browse",
            "D-pad",
        ],
    },
    {
        id: "compose-native-start",
        labAnchor: "twin-showcase-apps",
        api: "SpatialMotionPolicy",
        sample: "compose-shelves",
        searchQueries: [
            "compose native quickstart",
            "compose native tutorial",
            "jetpack compose native quickstart",
        ],
    },
];

describe("Next-track 3D spatial, card deck, M3 carousel, and Compose Native tutorials", () => {
    test("tutorial manifests keep Stable 3.1.0 pure while exposing all 4 new tutorials on Next", () => {
        assert.deepEqual(stableTutorials, ["start", "grid", "bridge", "adapters"]);
        assert.deepEqual(nextTutorials, [
            "start",
            "grid",
            "spatial-3d",
            "card-deck",
            "m3-carousel",
            "android-tv",
            "compose-native-start",
        ]);

        for (const { id, labAnchor, api, sample } of NEW_TUTORIALS) {
            const nextPath = join(dist, "next/guides", id, "index.html");
            const stablePath = join(dist, "guides", id, "index.html");
            assert.ok(existsSync(nextPath), `Missing built /next/guides/${id}/`);
            assert.ok(!existsSync(stablePath), `Next-only tutorial leaked to /guides/${id}/`);

            const html = readFileSync(nextPath, "utf8");
            const desc = metaContent(html, "name", "description");
            assert.ok(
                desc.length >= 30 && desc.length <= 160,
                `/next/guides/${id}/ description length ${desc.length} out of [30, 160]: ${desc}`,
            );
            assert.match(desc, /[.!?]$/, `/next/guides/${id}/ description truncated: ${desc}`);
            assert.ok(
                html.includes(`href="/next/demos/#${labAnchor}"`),
                `/next/guides/${id}/ must link to /next/demos/#${labAnchor}`,
            );
            assert.ok(
                html.includes(`href="/next/api/${api}/"`),
                `/next/guides/${id}/ must link related API /next/api/${api}/`,
            );
            assert.ok(
                html.includes(`href="/next/samples/${sample}/"`),
                `/next/guides/${id}/ must link related sample /next/samples/${sample}/`,
            );
        }
    });

    test("Views and Native Compose tutorials link to both local staging recipes", () => {
        for (const id of ["android-tv", "card-deck", "m3-carousel", "spatial-3d"]) {
            const html = readDist(`next/guides/${id}/index.html`);
            for (const anchor of [
                "test-a-feature-from-your-own-app",
                "try-the-preview-in-another-app",
            ]) {
                const href = `/next/guides/start/#${anchor}`;
                assert.ok(html.includes(`href="${href}"`), `${id} must link to ${href}`);
            }
        }
    });

    test("the Views showcase distinguishes the sample app, its core and the gallery", () => {
        const samples = JSON.parse(readRepo("website/src/data/samples.json")).next;
        const card = readDist("next/demos/index.html")
            .split('aria-labelledby="heading-app-views"')[1]
            .split("</article>")[0]
            .replace(/<[^>]+>/g, "")
            .replace(/\s+/g, " ");
        assert.match(card, /:library\) has no runtime dependencies/);
        assert.match(card, /sample app uses Glide/);
        assert.ok(card.includes(`${samples.length} samples and code guides`));
        assert.doesNotMatch(card, /runnable screens|interactive Android screens/);
    });

    test("all 4 new tutorials are discoverable in /next/ search without hijacking Stable queries", () => {
        const index = createSearchIndex(JSON.parse(readDist("search.json")));
        const first = (query, version) => searchGroups(index, query, version)[0]?.items[0]?.path;

        for (const { id, searchQueries } of NEW_TUTORIALS) {
            const expectedPath = `next/guides/${id}/`;
            for (const query of searchQueries) {
                assert.equal(first(query, "next"), expectedPath, `${query} (next)`);
                assert.equal(first(query, "stable"), expectedPath, `${query} (stable)`);
            }
        }

        // Common Stable single-word queries must never be hijacked by Next tutorials.
        for (const query of [
            "grid",
            "rows",
            "observe",
            "list",
            "snap",
            "page",
            "gap",
            "margin",
            "divider",
            "pool",
            "section",
            "carousel",
            "Compose",
            "Kotlin",
        ]) {
            const groups = searchGroups(index, query, "stable");
            assert.equal(groups[0]?.version, "stable", `"${query}" must lead with stable on /`);
        }

        // Existing Next reference guides keep their top rank.
        assert.equal(
            first("3d spatial", "next"),
            "next/guides/spatial-3d-motion-and-card-transforms/",
        );
        assert.equal(first("card deck", "next"), "next/guides/interactive-card-decks/");
        assert.equal(first("Compose Native", "next"), "next/guides/compose-native/");
        assert.equal(first("material 3 carousel", "next"), "next/demos/#lab-m3-carousel");
    });

    test("spatial-3d.md snippets match real :library and :compose-native signatures", () => {
        const markdown = readRepo("website/src/content/next/spatial-3d.md");
        const blocks = fencedBlocks(markdown);
        const xmlBlock = blocks.find((b) => b.language === "xml")?.source || "";
        const javaCode = blocks
            .filter((b) => b.language === "java")
            .map((b) => b.source)
            .join("\n");
        const kotlinCode = blocks
            .filter((b) => b.language === "kotlin")
            .map((b) => b.source)
            .join("\n");

        // Cube and Book Flip rotate adjoining edges around a common hinge.
        assert.match(xmlBlock, /p:parchment_cellSpacing="0dp"/);
        assert.match(kotlinCode, /\bspacing\s*=\s*0\.dp\b/);
        const attrsXml = readRepo("library/src/main/res/values/attrs.xml");
        const listStyleable =
            attrsXml.match(
                /<declare-styleable name="ListView">([\s\S]*?)<\/declare-styleable>/,
            )?.[1] || "";
        for (const [, attr] of xmlBlock.matchAll(/p:(parchment_\w+)\s*=/g)) {
            assert.ok(listStyleable.includes(`name="${attr}"`), `Undeclared ListView attr ${attr}`);
        }

        const presetsJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/CardTransformPresets.java",
        );
        const transformJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/MotionTransform3D.java",
        );
        for (const method of [
            "coverFlow3D",
            "cylindricalWheel",
            "cardCube",
            "bookFlip",
            "accordionFold",
            "helixDepthWheel",
        ]) {
            assert.match(
                presetsJava,
                new RegExp(`public static SpatialMotionPolicy ${method}\\(\\)`),
            );
            assert.ok(javaCode.includes(`CardTransformPresets.${method}()`), method);
        }
        for (const setter of [
            "setRotationY",
            "setScaleX",
            "setScaleY",
            "setZOrder",
            "setCameraDistanceMultiplier",
            "setDimAlpha",
            "setSpecularIntensity",
        ]) {
            assert.match(transformJava, new RegExp(`public void ${setter}\\(`));
            assert.ok(javaCode.includes(`out.${setter}(`), setter);
        }

        const listKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentList.kt",
        );
        const spatialKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSpatialMotionPolicy.kt",
        );
        const presetsKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentMotionPresets.kt",
        );
        assert.match(listKt, /public fun LazyParchmentShelf\([\s\S]*?\bspacing:\s*Dp\b/);
        assert.match(spatialKt, /public fun Modifier\.parchmentSpatialMotion\(/);
        assert.doesNotMatch(kotlinCode, /\bitemSpacing\b/);
        for (const preset of [
            "coverFlow3D",
            "cylindricalWheel",
            "cardCube",
            "bookFlip",
            "accordionFold",
            "helixDepthWheel",
        ]) {
            assert.match(presetsKt, new RegExp(`public fun ${preset}\\(`));
            assert.ok(kotlinCode.includes(`ParchmentMotionPresets.${preset}()`), preset);
        }
    });

    test("card-deck.md snippets match real CardDeckTouchController and LazyParchmentCardDeck APIs", () => {
        const markdown = readRepo("website/src/content/next/card-deck.md");
        const blocks = fencedBlocks(markdown);
        const javaCode = blocks
            .filter((b) => b.language === "java")
            .map((b) => b.source)
            .join("\n");
        const kotlinCode = blocks
            .filter((b) => b.language === "kotlin")
            .map((b) => b.source)
            .join("\n");

        const deckJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/CardDeckTouchController.java",
        );
        for (const method of [
            "setAllowedDirections",
            "setTapBackgroundToFocusEnabled",
            "setOnSwipeProgressListener",
            "setOnCardDismissedListener",
            "setOnCardUndoListener",
            "setOnCardFocusListener",
            "attach",
            "canUndo",
            "undoLastDismiss",
            "saveState",
            "restoreState",
        ]) {
            assert.match(deckJava, new RegExp(`public [A-Za-z0-9_<>]+ ${method}\\(`));
            assert.ok(javaCode.includes(`.${method}(`), method);
        }
        assert.match(deckJava, /public Bundle saveState\(\)/);
        assert.match(deckJava, /public void restoreState\([^)]*Bundle\b/);
        assert.ok(javaCode.includes("deck.saveState()"));
        assert.ok(javaCode.includes("deck.restoreState("));

        const deckKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentCardDeck.kt",
        );
        const deckStateKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentCardDeckState.kt",
        );
        assert.match(deckKt, /public fun LazyParchmentCardDeck\(/);
        assert.match(deckKt, /public fun items\(\s*count:\s*Int/);
        assert.match(deckStateKt, /public fun rememberParchmentCardDeckState\(/);
        assert.match(kotlinCode, /rememberParchmentCardDeckState\(\)/);
        assert.match(
            kotlinCode,
            /items\(count\s*=\s*cards\.size,\s*key\s*=\s*\{\s*cards\[it\]\.id\s*\}\)/,
        );
        assert.ok(kotlinCode.includes("cardShape = shape"));
        assert.ok(kotlinCode.includes("deckState.undo()"));
        assert.ok(kotlinCode.includes("deckState.reset()"));
    });

    test("m3-carousel.md snippets match real MaskedCarouselView, indicator, auto-play, and Compose Native APIs", () => {
        const markdown = readRepo("website/src/content/next/m3-carousel.md");
        const blocks = fencedBlocks(markdown);
        const xmlBlock = blocks.find((b) => b.language === "xml")?.source || "";
        const javaCode = blocks
            .filter((b) => b.language === "java")
            .map((b) => b.source)
            .join("\n");
        const kotlinCode = blocks
            .filter((b) => b.language === "kotlin")
            .map((b) => b.source)
            .join("\n");

        const attrsXml = readRepo("library/src/main/res/values/attrs.xml");
        const styleable =
            attrsXml.match(
                /<declare-styleable name="MaskedCarouselView">([\s\S]*?)<\/declare-styleable>/,
            )?.[1] || "";
        for (const [, attr] of xmlBlock.matchAll(/p:(parchment_\w+)\s*=/g)) {
            assert.ok(
                styleable.includes(`name="${attr}"`),
                `Undeclared MaskedCarouselView attr ${attr}`,
            );
        }

        const carouselJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/MaskedCarouselView.java",
        );
        const indicatorJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/CarouselIndicatorView.java",
        );
        const autoPlayJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/CarouselAutoPlayController.java",
        );
        for (const method of [
            "setPreset",
            "setVertical",
            "setCircularScroll",
            "setItemMaskParallaxFactor",
            "setTapToFocusEnabled",
            "setFocalSnapEnabled",
        ]) {
            assert.match(carouselJava, new RegExp(`public void ${method}\\(`));
            assert.ok(javaCode.includes(`carousel.${method}(`), method);
        }
        for (const method of ["setStyle", "setMaxVisibleDots", "attachTo", "setSegmentProgress"]) {
            assert.match(indicatorJava, new RegExp(`public void ${method}\\(`));
            assert.ok(javaCode.includes(`indicator.${method}(`), method);
        }
        for (const method of [
            "setIntervalMillis",
            "setResumeDelayMillis",
            "setLoopMode",
            "setOnAutoPlayProgressListener",
            "attach",
        ]) {
            assert.match(autoPlayJava, new RegExp(`public void ${method}\\(`));
            assert.ok(javaCode.includes(`autoPlay.${method}(`), method);
        }

        const carouselKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentCarousel.kt",
        );
        const indicatorKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentPageIndicator.kt",
        );
        const autoPlayKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentAutoPlayController.kt",
        );
        assert.match(carouselKt, /public fun LazyParchmentCarousel\(/);
        assert.match(carouselKt, /preset:\s*ParchmentCarouselPreset\b/);
        assert.ok(kotlinCode.includes("ParchmentCarouselPreset.CENTERED_HERO"));
        assert.ok(markdown.includes("ParchmentCarouselPreset.CENTERED_HERO"));
        assert.match(indicatorKt, /public fun ParchmentPageIndicator\(/);
        assert.match(autoPlayKt, /public fun rememberParchmentAutoPlayController\(/);
        assert.doesNotMatch(kotlinCode, /\b(itemCount|pageCount)\s*=/);
        assert.ok(kotlinCode.includes("ParchmentCarouselOptions("));
        assert.ok(kotlinCode.includes("ParchmentPageIndicator("));
        assert.ok(kotlinCode.includes("rememberParchmentAutoPlayController("));
    });

    test("android-tv.md embeds all five 1080p TV captures and matches real Views and Compose Native TV APIs", () => {
        const markdown = readRepo("website/src/content/next/android-tv.md");
        const blocks = fencedBlocks(markdown);
        const javaCode = blocks
            .filter((b) => b.language === "java")
            .map((b) => b.source)
            .join("\n");
        const kotlinCode = blocks
            .filter((b) => b.language === "kotlin")
            .map((b) => b.source)
            .join("\n");

        for (const screen of [
            "/screens/tv-browse-views.png",
            "/screens/tv-spatial-3d.png",
            "/screens/tv-card-deck.png",
            "/screens/tv-browse-compose.png",
            "/screens/tv-browse-compose-carousel.png",
        ]) {
            assert.ok(markdown.includes(`](${screen})`), `Missing TV screenshot ${screen}`);
        }
        assert.ok(javaCode.includes("SnapAlignment.keyline(0.16, 0)"));
        assert.ok(javaCode.includes("deck.setKeyboardControlEnabled(true)"));
        assert.ok(javaCode.includes("autoPlay.setPauseOnFocus(true)"));
        assert.ok(javaCode.includes(".preferFocusedItem(true)"));

        assert.ok(kotlinCode.includes("ParchmentPivotBringIntoViewSpec("));
        assert.ok(!kotlinCode.includes(".parchmentTvFocusGroup()"));
        assert.ok(!kotlinCode.includes(".parchmentFocusToAlign("));
        assert.ok(kotlinCode.includes(".parchmentPlaybackFocusTarget("));
        assert.ok(kotlinCode.includes("ParchmentHapticDetentConfig(soundFallbackEnabled = true)"));
        assert.ok(kotlinCode.includes("clipShape = cardShape"));
        assert.ok(kotlinCode.includes("cardShape = cardShape"));
        assert.ok(kotlinCode.includes("focusToFocus = true"));
        assert.ok(kotlinCode.includes("ParchmentCarouselPreset.HERO"));
        assert.ok(markdown.includes("ParchmentCarouselPreset.HERO"));
        assert.ok(kotlinCode.includes(".parchmentAutoPlayFocusPause(autoPlay)"));

        const reorder = markdown
            .split("\n")
            .find((line) => line.includes("Modifier.parchmentItemGestures"));
        assert.ok(reorder, "Native Compose reorder requires an item gesture modifier");
        assert.match(reorder, /dragEnabled/);
        assert.match(reorder, /onMove/);

        const media = blocks.find(({ source }) => source.includes("LazyParchmentCardDeck(")).source;
        assert.match(media, /Column\(modifier = Modifier\.fillMaxWidth\(\)\.height\(720\.dp\)\)/);
        for (const layout of [
            "LazyParchmentShelf",
            "LazyParchmentCardDeck",
            "LazyParchmentCarousel",
        ]) {
            const params = media.split(layout + "(")[1]?.split("{")[0] || "";
            assert.match(params, /\.weight\(1f\)/, layout + " must share the available TV height");
        }

        const html = readDist("next/guides/android-tv/index.html");
        assert.match(html, /class="gallery-screen gallery-screen-tv"/);
    });

    test("compose-native-start.md uses real Modifier.parchmentPinchToZoom, ParchmentGridCells.Fixed, and showcase command", () => {
        const markdown = readRepo("website/src/content/next/compose-native-start.md");
        assert.ok(markdown.includes("ParchmentItemExtentProvider"));
        const blocks = fencedBlocks(markdown);
        const kotlinCode = blocks
            .filter((b) => b.language === "kotlin")
            .map((b) => b.source)
            .join("\n");

        const pinchKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentPinchZoom.kt",
        );
        const gridKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentGrid.kt",
        );
        assert.match(pinchKt, /public fun Modifier\.parchmentPinchToZoom\(/);
        assert.match(gridKt, /public fun LazyParchmentGrid\(\s*columns:\s*ParchmentGridCells/);

        assert.ok(kotlinCode.includes("rememberParchmentState()"));
        assert.ok(kotlinCode.includes("LazyParchmentList("));
        assert.ok(kotlinCode.includes("LazyParchmentGrid("));
        assert.ok(kotlinCode.includes("ParchmentGridCells.Fixed("));
        assert.ok(kotlinCode.includes(".parchmentPinchToZoom("));
        assert.ok(kotlinCode.includes(".parchmentSpatialMotion("));
        assert.ok(kotlinCode.includes("clipShape = cardShape"));
        assert.ok(markdown.includes("BlendMode.SrcOver"));
        assert.doesNotMatch(kotlinCode, /\.parchmentPinchZoom\(/);
        assert.doesNotMatch(markdown, /mobi\.parchment:parchment-compose-native/);
    });
});

describe("Guide <-> Lab and Guide <-> API/Sample cross-link graph and track isolation", () => {
    test("all 11 new/updated Next guides and 4 new tutorials link to their matching /next/demos/ labs", () => {
        const expectedLabs = [
            ["spatial-3d-motion-and-card-transforms", "lab-spatial-3d"],
            ["interactive-card-decks", "lab-spatial-3d"],
            ["masked-photo-carousels", "lab-m3-carousel"],
            ["pinch-to-zoom-grid-columns", "lab-pinch-zoom"],
            ["check-multiple-rows", "lab-drag-lasso"],
            ["foldable-hinges-and-multi-pane-grids", "lab-foldable-hinge"],
            ["zero-jump-prepend-anchoring", "lab-prepend-anchor"],
            ["collapsing-headers-and-chrome", "lab-collapsing-chrome"],
            ["lists-with-known-variable-row-sizes", "lab-million-rows"],
            ["crop-parallax-and-depth-backdrops", "lab-depth-parallax"],
            ["compose-native", "twin-showcase-apps"],
            ["spatial-3d", "lab-spatial-3d"],
            ["card-deck", "lab-spatial-3d"],
            ["m3-carousel", "lab-m3-carousel"],
            ["android-tv", "lab-tv-focus"],
            ["android-tv-google-tv-and-10-foot-ui", "lab-tv-focus"],
            ["compose-native-start", "twin-showcase-apps"],
        ];

        for (const [guideId, anchor] of expectedLabs) {
            const html = readDist(`next/guides/${guideId}/index.html`);
            assert.ok(
                html.includes(`href="/next/demos/#${anchor}"`),
                `/next/guides/${guideId}/ must link to /next/demos/#${anchor}`,
            );
        }
    });

    test("Stable guides shared with Next never link to /next/demos/", () => {
        for (const guideId of [
            "masked-photo-carousels",
            "check-multiple-rows",
            "lists-with-known-variable-row-sizes",
        ]) {
            const html = readDist(`guides/${guideId}/index.html`);
            assert.doesNotMatch(
                html,
                /\/next\/demos\/|#lab-m3-carousel|#lab-drag-lasso|#lab-million-rows/,
                `Stable /guides/${guideId}/ must never link to /next/demos/`,
            );
        }
    });

    test("all 10 new Next USAGE guides, compose-native, coroutines, and 4 new tutorials expose related API and Sample links", () => {
        const expectedRelated = [
            ["spatial-3d-motion-and-card-transforms", "SpatialMotionPolicy", "spatial-3d-gallery"],
            ["interactive-card-decks", "CardDeckTouchController", "spatial-3d-gallery"],
            ["crop-parallax-and-depth-backdrops", "ImageCropParallax", "headland-passage"],
            ["foldable-hinges-and-multi-pane-grids", "FoldHingeBounds", "print-selection"],
            ["collapsible-accordion-sections", "SectionAdapter", "editorial-issue-1m-survey"],
            [
                "collapsing-headers-and-chrome",
                "CollapsingChromeTracker",
                "editorial-issue-1m-survey",
            ],
            ["haptic-detents", "HapticDetentConfig", "coastal-shelves"],
            ["pinch-to-zoom-grid-columns", "GridPinchZoomController", "print-selection"],
            ["zero-jump-prepend-anchoring", "PrependAnchorPolicy", "coastal-dispatches"],
            ["active-playback-focus", "ActivePlaybackFocusController", "shoreline-cinema"],
            ["compose-native", "ItemExtentProvider", "compose-shelves"],
            ["coroutines", "ViewportState", "scroll-listener"],
            ["spatial-3d", "CardTransformPresets", "spatial-3d-gallery"],
            ["card-deck", "CardDeckTouchController", "spatial-3d-gallery"],
            ["m3-carousel", "MaskedCarouselView", "coastal-carousel"],
            ["android-tv", "ShelfStateStore", "coastal-shelves"],
            ["android-tv-google-tv-and-10-foot-ui", "ShelfStateStore", "coastal-shelves"],
            ["compose-native-start", "SpatialMotionPolicy", "compose-shelves"],
        ];

        for (const [guideId, apiType, sampleSlug] of expectedRelated) {
            const html = readDist(`next/guides/${guideId}/index.html`);
            assert.ok(
                html.includes(`href="/next/api/${apiType}/"`),
                `/next/guides/${guideId}/ missing related API /next/api/${apiType}/`,
            );
            assert.ok(
                html.includes(`href="/next/samples/${sampleSlug}/"`),
                `/next/guides/${guideId}/ missing related sample /next/samples/${sampleSlug}/`,
            );
        }
    });

    test("Next /next/demos/ metadata features 3D, Card Deck, M3 Carousels, and Modern Interactions while Stable /demos/ stays 3.1.0", () => {
        const stableDemos = readDist("demos/index.html");
        const nextDemos = readDist("next/demos/index.html");

        const stableDesc = metaContent(stableDemos, "name", "description");
        const nextDesc = metaContent(nextDemos, "name", "description");

        assert.ok(nextDesc.length <= 160, `/next/demos/ meta description too long: ${nextDesc}`);
        assert.match(
            nextDesc,
            /3D spatial motion.*swipeable card deck.*Material 3 carousels.*modern interactions/i,
        );
        assert.match(
            nextDemos,
            /Explore 3D spatial motion, a swipeable card deck, Material 3 masked carousels/i,
        );

        assert.doesNotMatch(stableDesc, /3D spatial|card deck|Material 3/i);
        assert.match(stableDemos, /Drag two strips together to compare where they stop/);
    });
});

test("TV recipes provide focusable cards without a second focus alignment policy", () => {
    const card = readRepo("website/recipes/motion_tv_card.xml");
    assert.match(card, /android:focusable="true"/);
    for (const file of ["TvBrowseJavaActivity.java", "com/example/coast/TvBrowseActivity.kt"]) {
        assert.match(readRepo("website/recipes/" + file), /R\.layout\.motion_tv_card/);
    }
    const guide = readRepo("website/src/content/next/android-tv.md");
    assert.match(guide, /API 21–23/);
    assert.match(guide, /drawable-xhdpi\/tv_banner\.png/);
    const shelf = guide.split("### Jetpack Compose Native (Kotlin)")[1].split("## 3.")[0];
    assert.match(shelf, /LocalBringIntoViewSpec provides pivotSpec/);
    assert.doesNotMatch(shelf, /\.parchmentTvFocusGroup\(|\.parchmentFocusToAlign\(/);
});
