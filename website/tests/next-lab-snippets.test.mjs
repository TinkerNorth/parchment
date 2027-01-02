// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { existsSync, readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { describe, test } from "node:test";
import { fileURLToPath } from "node:url";
import MarkdownIt from "markdown-it";
import { source as gitSource } from "../src/lib/git-source.mjs";
import { workingTreeDocs } from "../src/lib/guides.mjs";
import { LAB_SECTIONS } from "../src/lib/lab.mjs";
import { nextRef } from "../src/lib/paths.mjs";

const root = fileURLToPath(new URL("../../", import.meta.url));
const astroPath = join(root, "website/src/components/NextMotionLabs.astro");
const distNextDemosPath = join(root, "website/dist/next/demos/index.html");
const astroSource = readFileSync(astroPath, "utf8");
const { escapeHtml } = new MarkdownIt().utils;

const readRepo = (relPath) => readFileSync(join(root, relPath), "utf8");

const components = join(root, "website/src/components");
const labs = join(components, "labs");

test("Next labs share one script and keep source examples outside the templates", () => {
    assert.equal(astroSource.match(/<script\b/g)?.length, 1);
    assert.match(astroSource, /import "\.\.\/scripts\/demos-next\.js";/);
    assert.doesNotMatch(astroSource, /(?:Views|Compose)Code\s*=\s*`/);
    const ids = [];
    for (const name of readdirSync(labs).filter((name) => name.endsWith(".astro"))) {
        const partial = readFileSync(join(labs, name), "utf8");
        assert.doesNotMatch(partial, /<script\b|(?:Views|Compose)Code\s*=\s*`/, name);
        const sections = [...partial.matchAll(/<(?:section|article)\b[^>]*\bid="(lab-[^"]+)"/g)];
        assert.ok(sections.length <= 1, `${name} contains multiple labs`);
        for (const [, id] of sections) ids.push(id);
    }
    assert.deepEqual(
        ids.sort(),
        ["lab-modern-interactions", ...Object.values(examples).map(([id]) => "lab-" + id)].sort(),
    );
});

test("Interactive cards use native buttons and the TV rails have an accessible status", () => {
    for (const [name, hooks] of [
        ["Spatial3dLab", ["spatial-peek", "spatial-pin"]],
        ["M3CarouselLab", ["carousel-focus"]],
        ["PinchZoomLab", ["pinch-tile"]],
        ["TvFocusLab", ["tv-card", "tv-direction"]],
    ]) {
        const source = readFileSync(join(labs, name + ".astro"), "utf8");
        for (const hook of hooks) {
            assert.match(source, new RegExp(`<button[^>]*data-${hook}\\b`), name);
        }
        if (name === "TvFocusLab") {
            assert.match(source, /data-tv-status\s+role="status"/);
            assert.match(source, /data-tv-rail\s+tabindex="-1"\s+role="group"\s+aria-label=/);
        }
    }
});

const sourceRoot = join(root, "website/src/data/lab-snippets");
const source = (path) => readFileSync(join(sourceRoot, path), "utf8").trimEnd();
const examples = {
    spatial: ["spatial-3d", "SpatialGallerySetup.java", "SpatialGalleryScreen.kt"],
    carousel: ["m3-carousel", "CoastalCarouselSetup.java", "CoastalCarouselScreen.kt"],
    pinch: ["pinch-zoom", "GridPinchSetup.java", "GridPinchScreen.kt"],
    lasso: ["drag-lasso", "LassoSelectionSetup.java", "LassoSelectionScreen.kt"],
    hinge: ["foldable-hinge", "FoldableGridSetup.java", "FoldableGridScreen.kt"],
    prepend: ["prepend-anchor", "PrependAnchorSetup.java", "PrependAnchorScreen.kt"],
    chrome: ["collapsing-chrome", "CollapsingChromeSetup.java", "CollapsingChromeScreen.kt"],
    million: ["million-rows", "SurveyAdapter.java", "SurveyScreen.kt"],
    depth: ["depth-parallax", "DepthParallaxSetup.java", "DepthParallaxScreen.kt"],
    tv: ["tv-focus", "TvFocusSetup.java", "TvFocusShelf.kt"],
};
const snippets = {};
for (const [name, [, views, compose]] of Object.entries(examples)) {
    snippets[name + "ViewsCode"] = source("java/" + views);
    snippets[name + "ComposeCode"] = source("kotlin/" + compose);
}
const carouselXml = source("res/layout/coastal_carousel.xml");

describe("Next lab examples and their Android sources", () => {
    test("Every interactive preview has one pair of examples and each source file is used", () => {
        const entries = Object.values(examples);
        const ids = LAB_SECTIONS.filter(
            ({ previewOnly, id }) => previewOnly && id.startsWith("lab-"),
        ).map(({ id }) => id);
        assert.deepEqual(entries.map(([id]) => "lab-" + id).sort(), ids.sort());
        for (const [dir, files] of [
            ["java", entries.map(([, views]) => views)],
            ["kotlin", entries.map(([, , compose]) => compose)],
            ["res/layout", ["coastal_carousel.xml"]],
        ]) {
            assert.deepEqual(readdirSync(join(sourceRoot, dir)).sort(), files.sort());
        }
        const header = readRepo("config/spotless/license-header.java").trimEnd();
        for (const [key, code] of Object.entries(snippets)) {
            assert.ok(code.startsWith(header), key);
            assert.match(code, /^package com\.example\.labs;?$/m, key);
            assert.match(code, /^import mobi\.parchment\./m, key);
        }
    });

    test("Built code panels contain the exact consumer sources, with XML and Java copied separately", () => {
        const html = readFileSync(distNextDemosPath, "utf8");
        const panelPattern =
            /<div [^>]*id="twin-panel-([^"]+)"[^>]*>([\s\S]*?)(?=<div [^>]*id="twin-panel-|<\/details>)/g;
        const panels = new Map();
        for (const [, key, contents] of html.matchAll(panelPattern)) {
            assert.ok(!panels.has(key), key);
            const code = [...contents.matchAll(/<pre[^>]*><code>([\s\S]*?)<\/code><\/pre>/g)].map(
                (match) => match[1],
            );
            assert.equal(contents.match(/<button[^>]*class="copy"/g)?.length, code.length, key);
            panels.set(key, code);
        }
        assert.equal(panels.size, Object.keys(examples).length * 2);
        for (const [name, [id]] of Object.entries(examples)) {
            const views = [snippets[name + "ViewsCode"]];
            if (name === "carousel") views.unshift(carouselXml);
            assert.deepEqual(panels.get(id + "-views"), views.map(escapeHtml), id);
            assert.deepEqual(
                panels.get(id + "-compose"),
                [escapeHtml(snippets[name + "ComposeCode"])],
                id,
            );
        }
    });

    test("Spatial examples demonstrate the clipped SrcOver path for the shelf and deck", () => {
        const policy = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSpatialMotionPolicy.kt",
        );
        const deck = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentCardDeck.kt",
        );
        assert.match(policy, /clipShape:\s*Shape\?\s*=\s*null/);
        assert.match(deck, /cardShape:\s*Shape\?\s*=\s*null/);
        assert.match(deck, /BlendMode\.SrcOver/);
        assert.match(deck, /BlendMode\.SrcAtop/);
        assert.match(snippets.spatialComposeCode, /clipShape\s*=\s*shape/);
        assert.match(snippets.spatialComposeCode, /cardShape\s*=\s*shape/);
        assert.match(snippets.spatialViewsCode, /CardTransformPresets\.cardDeckStack\(\)/);
        const template = readFileSync(join(labs, "Spatial3dLab.astro"), "utf8");
        assert.match(template, /SRC_OVER clipped/);
        assert.doesNotMatch(template, /SRC_ATOP clipped/);
    });

    test("The spatial shelf and deck share a bounded column even in a scrolling parent", () => {
        const code = snippets.spatialComposeCode;
        assert.match(code, /Column\(modifier = Modifier\.height\(480\.dp\)\)/);
        for (const layout of ["LazyParchmentShelf", "LazyParchmentCardDeck"]) {
            const params = code.split(layout + "(")[1]?.split("{")[0] || "";
            assert.match(params, /modifier = Modifier\.weight\(1f\)/, layout);
        }
    });

    test("Lasso uses host-owned selection and pinch uses typed column tiers", () => {
        assert.match(
            snippets.lassoViewsCode,
            /DragRangeSelectController\.attach\(\s*grid,\s*\(anchor, current, count\) ->/,
        );
        assert.doesNotMatch(snippets.lassoViewsCode, /getCheckedItems/);
        assert.match(snippets.pinchComposeCode, /ParchmentPinchColumnTiers\(1, 2, 3, 4\)/);
    });

    test("TV shelves opt into a single pivot and use focusable content", () => {
        assert.match(snippets.tvViewsCode, /SnapAlignment\.keyline\(0\.16, 0\)/);
        assert.match(snippets.tvViewsCode, /shelves\.bind\(railId, rail, adapter\)/);
        assert.match(
            snippets.tvComposeCode,
            /ParchmentPivotBringIntoViewSpec\(pivotFraction = 0\.16f\)/,
        );
        assert.match(snippets.tvComposeCode, /LocalBringIntoViewSpec provides pivot/);
        assert.match(
            snippets.tvComposeCode,
            /LazyParchmentShelf\([^{]*modifier = Modifier\.height\(240\.dp\)/,
        );
        assert.match(snippets.tvComposeCode, /Modifier\.clickable/);
        assert.doesNotMatch(snippets.tvComposeCode, /parchmentFocusToAlign|parchmentTvFocusGroup/);
    });

    test("spatialComposeCode matches LazyParchmentShelf and LazyParchmentCardDeck signatures", () => {
        const listKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentList.kt",
        );
        const deckKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentCardDeck.kt",
        );
        assert.match(listKt, /public fun LazyParchmentShelf\([\s\S]*?\bspacing:\s*Dp\b/);
        assert.doesNotMatch(listKt, /\bitemSpacing\b/);
        assert.match(deckKt, /public fun items\(\s*count:\s*Int/);

        const code = snippets.spatialComposeCode;
        assert.match(code, /LazyParchmentShelf\([^)]*\bspacing\s*=\s*12\.dp/);
        assert.doesNotMatch(code, /\bitemSpacing\b/);
        assert.match(
            code,
            /items\(count\s*=\s*prints\.size,\s*key\s*=\s*\{\s*prints\[it\]\.id\s*\}\)/,
        );
    });

    test("carouselViewsCode uses real MaskedCarouselView class, valid XML attrs, and Java setters", () => {
        const attrsXml = readRepo("library/src/main/res/values/attrs.xml");
        const carouselJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/MaskedCarouselView.java",
        );
        const code = snippets.carouselViewsCode;

        const tagMatch = carouselXml.match(/<(mobi\.parchment\.[A-Za-z0-9_.]+)([\s\S]*?)\/>/);
        assert.ok(tagMatch, "coastal_carousel.xml must declare a Parchment XML view");
        const [, fqcn, xmlBody] = tagMatch;
        const javaRelPath = `library/src/main/java/${fqcn.replaceAll(".", "/")}.java`;
        assert.ok(
            existsSync(join(root, javaRelPath)),
            `XML class ${fqcn} does not exist at ${javaRelPath}`,
        );

        const styleableMatch = attrsXml.match(
            /<declare-styleable name="MaskedCarouselView">([\s\S]*?)<\/declare-styleable>/,
        );
        assert.ok(styleableMatch, "Missing MaskedCarouselView declare-styleable in attrs.xml");
        const declaredAttrs = new Set(
            [...styleableMatch[1].matchAll(/<attr name="([^"]+)"/g)].map((m) => m[1]),
        );

        const usedAttrs = [...xmlBody.matchAll(/parchment:(parchment_\w+)\s*=/g)].map((m) => m[1]);
        assert.ok(usedAttrs.length > 0, "Expected parchment XML attributes on MaskedCarouselView");
        for (const attr of usedAttrs) {
            assert.ok(
                declaredAttrs.has(attr),
                `XML attr ${attr} is not declared on MaskedCarouselView in attrs.xml`,
            );
        }

        assert.match(carouselJava, /public void setItemMaskParallaxFactor\(/);
        assert.match(carouselJava, /public void setCircularScroll\(/);
        assert.match(code, /carousel\.setItemMaskParallaxFactor\(0\.5f\);/);
        assert.match(code, /carousel\.setCircularScroll\(true\);/);
    });

    test("carouselComposeCode matches auto-play, ParchmentCarouselOptions, and ParchmentPageIndicator signatures", () => {
        const autoPlayKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentAutoPlayController.kt",
        );
        const carouselScopeKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentCarouselItemScope.kt",
        );
        const indicatorKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentPageIndicator.kt",
        );
        const code = snippets.carouselComposeCode;
        const carouselKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentCarousel.kt",
        );
        assert.match(carouselKt, /preset:\s*ParchmentCarouselPreset\b/);
        assert.match(code, /preset\s*=\s*ParchmentCarouselPreset\.HERO\b/);

        const autoPlaySig = autoPlayKt.match(
            /public fun rememberParchmentAutoPlayController\(([\s\S]*?)\):/,
        )?.[1];
        assert.ok(autoPlaySig);
        assert.doesNotMatch(autoPlaySig, /\bitemCount\b/);
        assert.doesNotMatch(code, /\bitemCount\s*=/);

        const optionsSig = carouselScopeKt.match(
            /public class ParchmentCarouselOptions\(([\s\S]*?)\)/,
        )?.[1];
        assert.ok(optionsSig);
        for (const prop of ["circular", "itemMaskParallaxFactor", "tapToFocus"]) {
            assert.match(optionsSig, new RegExp(`\\b${prop}\\b`));
        }
        assert.match(code, /options\s*=\s*ParchmentCarouselOptions\(/);
        const optionsCall = code.match(/ParchmentCarouselOptions\(([\s\S]*?)\)/)?.[1] || "";
        for (const prop of ["circular", "itemMaskParallaxFactor", "tapToFocus"]) {
            assert.match(optionsCall, new RegExp(`\\b${prop}\\s*=`));
        }

        const indicatorSig = indicatorKt.match(
            /public fun ParchmentPageIndicator\(([\s\S]*?)\)\s*\{/,
        )?.[1];
        assert.ok(indicatorSig);
        assert.doesNotMatch(indicatorSig, /\bpageCount\b/);
        assert.doesNotMatch(code, /\bpageCount\s*=/);
    });

    test("pinchViewsCode and pinchComposeCode match GridPinchZoomController and LazyParchmentGrid", () => {
        const pinchJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/GridPinchZoomController.java",
        );
        const listenerParams = pinchJava
            .match(/void onColumnTierChanged\(([\s\S]*?)\);/)?.[1]
            ?.split(",")
            .map((s) => s.trim())
            .filter(Boolean);
        assert.equal(listenerParams?.length, 4);

        const lambdaMatch = snippets.pinchViewsCode.match(/\(([^()]+)\)\s*->/);
        assert.ok(
            lambdaMatch,
            "pinchViewsCode must pass a lambda to GridPinchZoomController.attach",
        );
        const lambdaParams = lambdaMatch[1].split(",").map((s) => s.trim());
        assert.equal(
            lambdaParams.length,
            listenerParams.length,
            "GridPinchZoomController.attach lambda must take 4 parameters",
        );

        const gridKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/LazyParchmentGrid.kt",
        );
        assert.match(gridKt, /public fun LazyParchmentGrid\(\s*columns:\s*ParchmentGridCells/);
        assert.match(
            snippets.pinchComposeCode,
            /columns\s*=\s*ParchmentGridCells\.Fixed\(zoomState\.columnCount\)/,
        );
    });

    test("lassoComposeCode passes ParchmentGridCells.Fixed and orderedKeys lambda", () => {
        const lassoKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentDragRangeSelect.kt",
        );
        assert.match(lassoKt, /orderedKeys:\s*\(\)\s*->\s*List<Long>/);
        assert.match(snippets.lassoComposeCode, /columns\s*=\s*ParchmentGridCells\.Fixed\(4\)/);
        assert.match(snippets.lassoComposeCode, /orderedKeys\s*=\s*\{\s*orderedKeys\s*\}/);
    });

    test("Hinge examples forward host-local bounds and clear the Views split on unfolding", () => {
        assert.doesNotMatch(snippets.hingeViewsCode, /parallax/i);
        assert.match(
            snippets.hingeViewsCode,
            /^import mobi\.parchment\.widget\.foldable\.FoldHingeBounds;$/m,
        );
        assert.doesNotMatch(snippets.hingeViewsCode, /widget\.adapterview\.FoldHingeBounds/);
        assert.match(snippets.hingeViewsCode, /grid\.setFoldHingeBounds\(FoldHingeBounds\.NONE\)/);
        const hingeKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentHingeBounds.kt",
        );
        const ctorSig = hingeKt.match(/public class ParchmentHingeBounds\(([\s\S]*?)\)/)?.[1] || "";
        for (const param of [
            "leftPx",
            "topPx",
            "rightPx",
            "bottomPx",
            "isVerticalHinge",
            "isSeparating",
        ]) {
            assert.match(ctorSig, new RegExp(`\\b${param}:`));
            assert.match(snippets.hingeComposeCode, new RegExp(`\\b${param}\\s*=`));
        }
        assert.doesNotMatch(snippets.hingeComposeCode, /\bhingeRect\s*=/);
        assert.doesNotMatch(snippets.hingeComposeCode, /\bisVertical\s*=/);
        assert.match(snippets.hingeComposeCode, /columns\s*=\s*ParchmentGridCells\.Fixed\(4\)/);
    });

    test("prependViewsCode matches 2-parameter OnPrependAnchorListener signature", () => {
        const listenerJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/OnPrependAnchorListener.java",
        );
        const listenerParams = listenerJava
            .match(/void onItemsPrepended\(([\s\S]*?)\);/)?.[1]
            ?.split(",")
            .map((s) => s.trim())
            .filter(Boolean);
        assert.equal(listenerParams?.length, 2);

        const lambdaMatch = snippets.prependViewsCode.match(
            /setOnPrependAnchorListener\(\s*\(([^()]+)\)\s*->/,
        );
        assert.ok(lambdaMatch, "prependViewsCode must pass a lambda to setOnPrependAnchorListener");
        const lambdaParams = lambdaMatch[1].split(",").map((s) => s.trim());
        assert.equal(
            lambdaParams.length,
            listenerParams.length,
            "setOnPrependAnchorListener lambda must take exactly 2 parameters",
        );
    });

    test("The million-row survey matches the pinned and current extent provider contracts", () => {
        const lazy = "compose-native/src/main/java/mobi/parchment/compose/lazy/";
        const provider = lazy + "ParchmentItemExtentProvider.kt";
        const pinned = gitSource(nextRef, provider);
        const current = readRepo(provider);
        const code = snippets.millionComposeCode;
        assert.match(code, /object\s*:\s*ParchmentItemExtentProvider\b/);
        for (const method of ["getItemExtent", "getItemExtentPrefix"]) {
            const declaration = new RegExp("fun " + method + "\\([^)]*\\)\\s*:\\s*\\w+");
            const signature = (source) =>
                source.match(declaration)?.[0].replace(/\s/g, "").replace(",)", ")");
            const expected = signature(pinned);
            assert.ok(expected, method);
            assert.equal(signature(code), expected, method);
            assert.equal(signature(current), expected, method);
        }
        assert.match(code, /getItemExtent\([^)]*\): Int = rowHeightPx/);
        assert.match(code, /getItemExtentPrefix\([^)]*\): Long = count\.toLong\(\) \* rowHeightPx/);
        assert.match(code, /LazyParchmentList\([^)]*extentProvider\s*=\s*extentProvider/);
        assert.match(code, /items\(count\s*=\s*1_000_000\b/);

        const core = lazy + "internal/core/";
        const surface = readRepo(core + "ListExtentSurface.kt");
        const estimates = readRepo(core + "PositionEstimates.kt");
        assert.match(surface, /PositionEstimates\(provider,\s*vertical,/);
        assert.match(estimates, /provider\.getItemExtentPrefix\(position,\s*vertical\)/);
        assert.match(estimates, /provider\.getItemExtent\(index,\s*vertical\)/);
    });

    test("depthViewsCode implements full ItemMotionPolicy and passes overscanPx", () => {
        const policyJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/ItemMotionPolicy.java",
        );
        assert.match(policyJava, /void apply\(/);
        assert.match(policyJava, /void reset\(/);

        const parallaxJava = readRepo(
            "library/src/main/java/mobi/parchment/widget/adapterview/ImageCropParallax.java",
        );
        assert.match(parallaxJava, /public void applyToImageView\([\s\S]*?overscanPx\)/);

        const code = snippets.depthViewsCode;
        assert.doesNotMatch(code, /setItemMotionPolicy\(\s*\([^)]*\)\s*->/);
        assert.match(code, /new ItemMotionPolicy\(\)/);
        assert.match(code, /public void apply\(/);
        assert.match(code, /public void reset\(/);
        assert.match(code, /cropParallax\.applyToImageView\(photo,\s*pose,\s*overscanPx\)/);
        assert.doesNotMatch(code, /\bviewportSpanPx\b/);
    });

    test("depthComposeCode uses ParchmentDepthLayerList.of and Orientation.Horizontal", () => {
        const layerKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentDepthLayer.kt",
        );
        const backdropKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentDepthBackdrop.kt",
        );
        assert.match(layerKt, /public fun of\(vararg layers: ParchmentDepthLayer\)/);
        assert.match(backdropKt, /orientation:\s*Orientation\s*=\s*Orientation\.Vertical/);

        const code = snippets.depthComposeCode;
        assert.match(code, /ParchmentDepthLayerList\.of\(/);
        assert.match(code, /orientation\s*=\s*Orientation\.Horizontal/);
    });

    test("workingTreeDocs covers compose-native and coroutines READMEs", () => {
        assert.ok(workingTreeDocs.includes("compose-native/README.md"));
        assert.ok(workingTreeDocs.includes("coroutines/README.md"));
    });
});
