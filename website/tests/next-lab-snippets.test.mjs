// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, test } from "node:test";
import { fileURLToPath } from "node:url";
import MarkdownIt from "markdown-it";
import { workingTreeDocs } from "../src/lib/guides.mjs";

const root = fileURLToPath(new URL("../../", import.meta.url));
const astroPath = join(root, "website/src/components/NextMotionLabs.astro");
const distNextDemosPath = join(root, "website/dist/next/demos/index.html");
const astroSource = readFileSync(astroPath, "utf8");
const { escapeHtml } = new MarkdownIt().utils;

const readRepo = (relPath) => readFileSync(join(root, relPath), "utf8");

function extractSnippets(source) {
    const snippets = {};
    for (const match of source.matchAll(/^const (\w+Code) = `([\s\S]*?)`;$/gm)) {
        snippets[match[1]] = match[2];
    }
    return snippets;
}

const snippets = extractSnippets(astroSource);

const EXPECTED_SNIPPET_KEYS = [
    "spatialViewsCode",
    "spatialComposeCode",
    "carouselViewsCode",
    "carouselComposeCode",
    "pinchViewsCode",
    "pinchComposeCode",
    "lassoViewsCode",
    "lassoComposeCode",
    "hingeViewsCode",
    "hingeComposeCode",
    "prependViewsCode",
    "prependComposeCode",
    "chromeViewsCode",
    "chromeComposeCode",
    "millionViewsCode",
    "millionComposeCode",
    "depthViewsCode",
    "depthComposeCode",
];

describe("NextMotionLabs.astro TwinCodeTabs snippets vs real :library & :compose-native sources", () => {
    test("all 18 code snippets exist in NextMotionLabs.astro and render into /next/demos/", () => {
        assert.deepEqual(Object.keys(snippets).sort(), [...EXPECTED_SNIPPET_KEYS].sort());
        const builtHtml = readFileSync(distNextDemosPath, "utf8");
        for (const key of EXPECTED_SNIPPET_KEYS) {
            assert.ok(
                builtHtml.includes(escapeHtml(snippets[key])),
                `Built /next/demos/index.html must contain rendered snippet ${key}`,
            );
        }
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

        const tagMatch = code.match(/<(mobi\.parchment\.[A-Za-z0-9_.]+)([\s\S]*?)\/>/);
        assert.ok(tagMatch, "carouselViewsCode must declare a Parchment XML view");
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

    test("hingeComposeCode matches ParchmentHingeBounds constructor and ParchmentGridCells.Fixed", () => {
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

    test("millionComposeCode passes extentProvider to LazyParchmentList backed by ListExtentSurface", () => {
        const providerKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentItemExtentProvider.kt",
        );
        const extentKt = readRepo(
            "compose-native/src/main/java/mobi/parchment/compose/lazy/internal/core/ListExtentSurface.kt",
        );
        const code = snippets.millionComposeCode;
        assert.match(code, /object\s*:\s*ParchmentItemExtentProvider\b/);
        for (const method of ["getItemExtent", "getItemExtentPrefix"]) {
            const signature = new RegExp("fun " + method + "\\(([^)]*)\\)");
            const parameters = (source) =>
                source.match(signature)?.[1].replace(/\s/g, "").replace(/,$/, "");
            const expected = parameters(providerKt);
            assert.ok(expected, method);
            assert.equal(parameters(code), expected, method);
        }
        assert.match(code, /count\.toLong\(\)\s*\*\s*rowHeightPx/);
        assert.match(extentKt, /getItemExtentPrefix\(/);
        assert.match(
            snippets.millionComposeCode,
            /LazyParchmentList\([^)]*extentProvider\s*=\s*extentProvider/,
        );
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
