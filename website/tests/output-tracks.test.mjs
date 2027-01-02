// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { join, sep } from "node:path";
import { test } from "node:test";
import { demos } from "../src/lib/motion.mjs";
import { nextRef, published, repo, stable } from "../src/lib/paths.mjs";
import { dist, files, pages, read, site, unescapeAll } from "./output-helpers.mjs";

test("no page leaks non-endnote Markdown links and all GitHub blob/tree links match Git object types", () => {
    const typeCache = new Map();
    const gitType = (ref, filePath) => {
        const clean = filePath.replace(/\/$/, "");
        const key = `${ref}:${clean}`;
        if (!typeCache.has(key)) {
            typeCache.set(
                key,
                execFileSync("git", ["cat-file", "-t", key], { encoding: "utf8" }).trim(),
            );
        }
        return typeCache.get(key);
    };

    const anchorPattern = /<a\b[^>]*href="([^"]+)"[^>]*>([\s\S]*?)<\/a>/g;
    const endnotePattern = /<div class="endnotes">([\s\S]*?)<\/div>/g;
    const repoLinkPattern =
        /^https:\/\/github\.com\/TinkerNorth\/parchment\/(blob|tree)\/([^/]+)\/([^?#]+)(?:[?#].*)?$/;
    const markdownLinkPattern = /\/(?:blob|raw)\/[^/]+\/.*\.md([?#]|$)/i;
    let checkedRepoLinks = 0;

    for (const [path, page] of pages) {
        if (path === "404.html") continue;
        const isGuidePage = /^(next\/)?guides\/[^/]+\/$/.test(path);
        const endnotes = [...page.html.matchAll(endnotePattern)];
        assert.ok(
            endnotes.length <= (isGuidePage ? 1 : 0),
            `/${path} has ${endnotes.length} .endnotes block(s)`,
        );
        for (const [, block] of endnotes) {
            const endnoteAnchors = [...block.matchAll(anchorPattern)];
            assert.equal(endnoteAnchors.length, 1, `/${path} .endnotes must have 1 link`);
            const endnoteLabel = endnoteAnchors[0][2]
                .replace(/<[^>]+>/g, "")
                .replace(/\s+/g, " ")
                .trim();
            assert.equal(
                endnoteLabel,
                "Original Markdown",
                `/${path} .endnotes link must be Original Markdown`,
            );
        }

        const bodyWithoutEndnotes = page.html.replace(endnotePattern, "");
        for (const [, rawHref, rawLabel] of bodyWithoutEndnotes.matchAll(anchorPattern)) {
            const href = unescapeAll(rawHref);
            const label = rawLabel
                .replace(/<[^>]+>/g, "")
                .replace(/\s+/g, " ")
                .trim();
            assert.doesNotMatch(
                href,
                markdownLinkPattern,
                `/${path} [${label}] must not link to GitHub Markdown: ${href}`,
            );
        }

        for (const [, rawHref, rawLabel] of page.html.matchAll(anchorPattern)) {
            const href = unescapeAll(rawHref);
            const label = rawLabel
                .replace(/<[^>]+>/g, "")
                .replace(/\s+/g, " ")
                .trim();
            const match = href.match(repoLinkPattern);
            if (!match) continue;
            checkedRepoLinks++;
            const [, urlKind, ref, filePath] = match;
            assert.equal(
                gitType(ref, filePath),
                urlKind,
                `/${path} [${label}] uses /${urlKind}/ for Git ${gitType(ref, filePath)}: ${href}`,
            );
        }
    }
    assert.ok(checkedRepoLinks > 100, `Expected >100 repo links checked, got ${checkedRepoLinks}`);
});

test("every sample route links Read the guide before Open the code to an explicit task destination", () => {
    const catalogGuides = {
        "configure-a-grid": "adaptive/",
        "design-a-mosaic": "grid/",
        "linear-list": "start/",
        "column-grid": "grid/",
        "adaptive-grid": "adaptive/",
        "featured-prints": "xml-attributes/#per-item-spans",
        "pattern-grid": "grid/",
        "masonry-prints": "masonry-photo-grids/",
        "justified-prints": "justified-photo-rows/",
        "coastal-carousel": "masked-photo-carousels/",
        dividers: "dividers/",
        "custom-setup": "exploring-the-sample-app/",
        "gallery-sections": "different-layouts-in-one-collection/",
        "chapter-mosaics": "scrub-to-a-named-chapter/",
        "pinned-gallery-titles": "pin-a-section-heading/",
        "chapter-field-guide": "give-a-chapter-a-header-footer-and-background/",
        "coastal-shelves": "remember-an-independently-scrolling-shelf/",
        "paired-layout": "paired-parallax/",
        "headland-passage": "paired-parallax/",
        "collectors-notes": "paired-parallax/",
        "contact-sheets": "paired-parallax/",
        "tide-pool-descent": "paired-parallax/",
        "shoreline-field-log": "androidx-foreground/",
        "configure-paging": "paging-through-adapter-cells/",
        "order-direction": "horizontal-reading-direction/",
        "center-snap": "snapping/",
        paging: "paging/",
        "circular-scroll": "snapping/",
        "pixel-controls": "pixel-movement-and-exact-offsets/",
        "scroll-listener": "scroll-listener/",
        "motion-and-edges": "finite-edges-and-fling-friction/",
        "configure-selection": "xml-attributes/",
        "live-selection": "xml-attributes/",
        "archive-prints": "loading-an-empty-result-and-retry/#row-gestures",
        "editable-field-notes": "update-data/#keep-editable-rows-by-field-id",
        "print-selection": "check-multiple-rows/",
        "collection-load-states": "loading-an-empty-result-and-retry/",
        "coastal-dispatches": "update-data/#follow-a-message-feed",
        "row-recycling": "row-resources/",
        "survey-index": "update-data/#combining-adapters",
        "compose-shelves": "compose/",
        "paging-and-placeholders": "bridge/#page-remote-data-with-placeholders",
        "fragment-pages-and-tabs": "fragment-pages-and-tabs/",
        "espresso-actions": "testing/",
        "build-and-install": "start/",
    };
    const nextOnlyCatalogGuides = {
        "editorial-issue-1m-survey": "collapsible-accordion-sections/",
        "spatial-3d-gallery": "spatial-3d-motion-and-card-transforms/",
        "shoreline-cinema": "active-playback-focus/",
    };
    const nextGuideOverrides = {
        "linear-list": "xml/",
        "coastal-shelves": "android-tv/",
    };
    const expected = {};
    for (const [sampleSlug, guide] of Object.entries(catalogGuides)) {
        expected["samples/" + sampleSlug + "/"] = guide;
        expected["next/samples/" + sampleSlug + "/"] = nextGuideOverrides[sampleSlug] || guide;
    }
    for (const [sampleSlug, guide] of Object.entries(nextOnlyCatalogGuides)) {
        expected["next/samples/" + sampleSlug + "/"] = guide;
    }

    const actualSampleRoutes = [...pages.keys()]
        .filter((path) => /^(next\/)?samples\/[^/]+\/$/.test(path))
        .sort();
    assert.deepEqual(
        actualSampleRoutes,
        Object.keys(expected).sort(),
        "Expected sample route list must match all 93 built sample pages",
    );
    assert.equal(actualSampleRoutes.length, 93);

    const codeGuideSources = {
        "compose-shelves": {
            file: "examples/compose/src/main/java/mobi/parchment/compose/ParchmentShelf.kt",
        },
        "paging-and-placeholders": {
            file: "recyclerview/src/test/java/mobi/parchment/recyclerview/PagingBridgeTest.java",
        },
        "fragment-pages-and-tabs": {
            file: "library/src/main/java/mobi/parchment/widget/adapterview/AbstractAdapterView.java",
            symbol: /protected Parcelable onSaveInstanceState\(\)/,
        },
        "espresso-actions": {
            file: "library/src/androidTest/java/mobi/parchment/testing/ParchmentActions.java",
        },
        "build-and-install": {
            file: "sample/build.gradle.kts",
        },
    };

    for (const [route, guide] of Object.entries(expected)) {
        const { html } = pages.get(route);
        const prefix = route.startsWith("next/") ? "next/" : "";
        const ref = prefix ? nextRef : stable;
        const sampleSlug = route.slice((prefix + "samples/").length, -1);
        const relatedMatch = html.match(/<div class="related">([\s\S]*?)<\/div>/);
        assert.ok(relatedMatch, `Missing .related links on /${route}`);
        const related = relatedMatch[1];
        const anchors = [...related.matchAll(/<a\b[^>]*href="([^"]+)"[^>]*>([\s\S]*?)<\/a>/g)].map(
            (m) => ({
                href: unescapeAll(m[1]),
                label: m[2]
                    .replace(/<[^>]+>/g, "")
                    .replace(/\s+/g, " ")
                    .trim(),
                index: m.index,
            }),
        );
        const guideLink = anchors.find((a) => a.label === "Read the guide");
        const codeLink = anchors.find((a) => a.label === "Open the code");
        assert.ok(guideLink, `Missing "Read the guide" link on /${route}`);
        assert.ok(codeLink, `Missing "Open the code" link on /${route}`);
        assert.equal(
            guideLink.href,
            site.pathname + prefix + "guides/" + guide,
            `/${route} "Read the guide" href`,
        );
        assert.ok(
            guideLink.index < codeLink.index,
            `/${route} must render "Read the guide" before "Open the code"`,
        );
        assert.ok(
            codeLink.href.startsWith(`${repo}/blob/${ref}/`),
            `/${route} "Open the code" must pin ${ref}, got ${codeLink.href}`,
        );
        assert.doesNotMatch(
            codeLink.href,
            /\.md(#|$)/i,
            `/${route} "Open the code" must target code, not Markdown: ${codeLink.href}`,
        );
        if (codeGuideSources[sampleSlug]) {
            const { file: original, symbol } = codeGuideSources[sampleSlug];
            const library = original.replace(/^examples\//, "");
            const file =
                sampleSlug === "compose-shelves" &&
                spawnSync("git", ["cat-file", "-e", `${ref}:${library}`]).status === 0
                    ? library
                    : original;
            const expectedBase = `${repo}/blob/${ref}/${file}`;
            if (symbol) {
                assert.ok(
                    codeLink.href.startsWith(expectedBase + "#L"),
                    `/${route} "Open the code" must anchor ${expectedBase}#L<line>, got ${codeLink.href}`,
                );
                const lineNumber = Number(codeLink.href.slice((expectedBase + "#L").length));
                assert.ok(
                    Number.isInteger(lineNumber) && lineNumber > 0,
                    `Invalid line anchor in ${codeLink.href}`,
                );
                const lines = execFileSync("git", ["show", `${ref}:${file}`], {
                    encoding: "utf8",
                }).split("\n");
                assert.ok(
                    lineNumber <= lines.length,
                    `Out-of-range #L${lineNumber} in ${ref}:${file}`,
                );
                assert.match(
                    lines[lineNumber - 1],
                    symbol,
                    `${codeLink.href} pointed to "${lines[lineNumber - 1].trim()}" instead of ${symbol}`,
                );
            } else {
                assert.equal(codeLink.href, expectedBase, `/${route} "Open the code" source path`);
            }
        }
    }
});

test("every page has unique titles, clean non-code descriptions, and verified social card metadata", () => {
    const socialCard = readFileSync(join(dist, "social-card.png"));
    assert.deepEqual(
        [...socialCard.subarray(0, 8)],
        [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a],
        "social-card.png must have a valid PNG signature",
    );
    assert.equal(socialCard.toString("ascii", 12, 16), "IHDR");
    assert.equal(socialCard.readUInt32BE(16), 1200, "social-card.png width must be 1200");
    assert.equal(socialCard.readUInt32BE(20), 630, "social-card.png height must be 630");
    assert.ok(socialCard.length > 10_000, "social-card.png must be a composed raster image");

    const demoMeta = new Map([
        ["tide-pool-descent", { id: "depth", title: "One print, three depths" }],
        ["coastal-carousel", { id: "carousel", title: "A peek at the next print" }],
        ["motion-and-edges", { id: "stretch", title: "Feel the end of the grid" }],
        ["circular-scroll", { id: "loop", title: "A strip with no last stop" }],
        ["headland-passage", { id: "parallax", title: "Two tracks, one gesture" }],
        ["pattern-grid", { id: "mosaic", title: "A changing rhythm of tiles" }],
        ["center-snap", { id: "snap", title: "Bring a card into focus" }],
        ["paging", { id: "paging", title: "One swipe, one print" }],
        ["pinned-gallery-titles", { id: "pinned", title: "Keep the chapter in sight" }],
        ["contact-sheets", { id: "scenes", title: "Cut from scene to scene" }],
        ["spatial-3d-gallery", { id: "coverflow", title: "Tilt prints in 3D depth" }],
        [
            "coastal-shelves",
            { id: "tv-browse", title: "Browse rails on a 10-foot screen", nextOnly: true },
        ],
    ]);

    const metaOf = (page, attr, key) =>
        page.elements.find((el) => el.name === "meta" && el.attrs[attr] === key)?.attrs.content;

    const titles = new Set();
    const descriptions = new Set();
    let demoCardCount = 0;

    for (const [path, page] of pages) {
        if (path === "404.html") continue;
        const title = unescapeAll(page.html.match(/<title>(.*?)<\/title>/s)?.[1] || "");
        const description = metaOf(page, "name", "description") || "";
        const ogTitle = metaOf(page, "property", "og:title") || "";
        const ogDescription = metaOf(page, "property", "og:description") || "";
        const ogUrl = metaOf(page, "property", "og:url") || "";
        const ogType = metaOf(page, "property", "og:type") || "";
        const ogImage = metaOf(page, "property", "og:image") || "";
        const ogWidth = metaOf(page, "property", "og:image:width") || "";
        const ogHeight = metaOf(page, "property", "og:image:height") || "";
        const ogAlt = metaOf(page, "property", "og:image:alt") || "";
        const twitterCard = metaOf(page, "name", "twitter:card") || "";

        assert.ok(title && !titles.has(title), `Duplicate or missing title on /${path}: ${title}`);
        titles.add(title);
        assert.equal(ogTitle, title, `og:title mismatch on /${path}`);

        assert.ok(
            description && !descriptions.has(description),
            `Duplicate or missing description on /${path}: ${description}`,
        );
        descriptions.add(description);
        assert.equal(ogDescription, description, `og:description mismatch on /${path}`);
        assert.ok(
            description.length >= 30 && description.length <= 160,
            `Description length ${description.length} out of bounds [30, 160] on /${path}: ${description}`,
        );
        assert.doesNotMatch(
            description,
            /<mobi\.|\bfinal ListView\b|^xml\s|^java\s|^kotlin\s|xmlns:android=/i,
            `Code leaked into description on /${path}: ${description}`,
        );
        assert.match(
            description,
            /[.!?]$/,
            `Description must end on a complete sentence without truncation on /${path}: ${description}`,
        );

        assert.equal(ogType, "website", `og:type on /${path}`);
        assert.equal(ogUrl, new URL(path, site).href, `og:url on /${path}`);
        assert.equal(twitterCard, "summary_large_image", `twitter:card on /${path}`);
        assert.ok(ogAlt.length >= 15, `Missing or too-short og:image:alt on /${path}: ${ogAlt}`);

        if (path.startsWith("next/")) {
            assert.equal(
                metaOf(page, "name", "robots"),
                "noindex, follow",
                `robots meta on /${path}`,
            );
        }

        const sampleSlug = path.match(/^(?:next\/)?samples\/([^/]+)\/$/)?.[1];
        const rawDemo = sampleSlug ? demoMeta.get(sampleSlug) : undefined;
        const demo =
            rawDemo && (!rawDemo.nextOnly || path.startsWith("next/")) ? rawDemo : undefined;
        if (demo) {
            demoCardCount++;
            const asset = "motion/" + demo.id + ".webp";
            assert.equal(ogImage, new URL(asset, site).href, `Demo og:image on /${path}`);
            assert.ok(files.has(asset), `Missing demo poster ${asset}`);
            assert.equal(ogWidth, "810", `Demo og:image:width on /${path}`);
            assert.equal(ogHeight, "540", `Demo og:image:height on /${path}`);
            assert.ok(
                ogAlt.includes(demo.title),
                `Demo og:image:alt must describe ${demo.title} on /${path}, got: ${ogAlt}`,
            );
        } else {
            assert.equal(
                ogImage,
                new URL("social-card.png", site).href,
                `Default og:image on /${path}`,
            );
            assert.equal(ogWidth, "1200", `Default og:image:width on /${path}`);
            assert.equal(ogHeight, "630", `Default og:image:height on /${path}`);
            assert.match(ogAlt, /Parchment/i, `Default og:image:alt on /${path}`);
        }
    }

    assert.equal(demoCardCount, 22, "Expected 10 stable + 12 Next static demo sample OG cards");
});

for (const route of ["demos/", "next/demos/"]) {
    function labSection(id) {
        const section = pages.get(route).html.split(`id="${id}"`)[1]?.split("</section>")[0];
        assert.ok(section, `Missing /${route}#${id}`);
        return unescapeAll(section.replace(/<[^>]+>/g, "")).replace(/\s+/g, " ");
    }

    test(`motion lab copy on /${route} identifies the browser gesture examples`, () => {
        const snap = labSection("compare-snap-paging");
        assert.match(snap, /browser model.*0\.35 card.*2\.6 cards/i);
        assert.match(snap, /Android.*velocity.*friction/i);
    });

    test(`motion lab copy on /${route} explains paired scenes and reduced motion`, () => {
        const pair = labSection("compare-parallax");
        assert.doesNotMatch(pair, /ParallaxView · 0\.55×/);
        assert.match(pair, /browser model.*0\.55×/i);
        assert.match(pair, /scene sizes, spacing and alignment/i);
        assert.match(pair, /setMotionEnabled\(false\).*holds.*handoff/i);
        const scrubber = labSection("lab-scrubber");
        assert.match(scrubber, /16%.*17%.*midpoint/i);
    });

    test(`motion lab copy on /${route} separates snapping from platform edge effects`, () => {
        const physics = labSection("android-spring-evaluation");
        assert.doesNotMatch(physics, /\bScroller\b|DecelerateInterpolator/i);
        assert.match(physics, /spline.*velocity-matched deceleration.*critically damped spring/i);
        assert.match(physics, /higher friction shortens/i);
        assert.match(physics, /android\.widget\.EdgeEffect/);
    });
}

test("interactive motion lab builds cleanly on both tracks without bloating homepage assets", () => {
    const requiredSections = [
        "compare-snap-paging",
        "compare-parallax",
        "lab-scrubber",
        "lab-adaptive",
        "compare-masonry-justified",
        "lab-gestures-undo",
        "lab-nested-shelves",
        "lab-chapter-scrubber",
        "android-spring-evaluation",
    ];
    for (const [route, expectedPrefix] of [
        ["", ""],
        ["next/", "next/"],
    ]) {
        const home = pages.get(route);
        assert.ok(home, `Missing homepage /${route}`);
        assert.ok(
            !home.html.includes("MotionLab"),
            `Homepage /${route} must not load MotionLab CSS/JS bundles`,
        );
        assert.ok(
            home.links.has(site.pathname + expectedPrefix + "demos/"),
            `Homepage /${route} must link cleanly to /${expectedPrefix}demos/`,
        );
    }

    const titles = new Set();
    for (const route of ["demos/", "next/demos/"]) {
        const page = pages.get(route);
        assert.ok(page, `Missing /${route}`);
        const title = page.html.match(/<title>([^<]+)<\/title>/)?.[1];
        assert.ok(title, `Missing <title> on /${route}`);
        assert.ok(!titles.has(title), `Duplicate title "${title}" on /${route}`);
        titles.add(title);
        const description = page.elements.find(
            (el) => el.name === "meta" && el.attrs.name === "description",
        )?.attrs.content;
        assert.ok(
            description && description.length >= 60 && !description.includes("..."),
            `Expected complete non-ellipsis description on /${route}`,
        );
        assert.ok(
            page.html.includes("MotionLab"),
            `/${route} must load its isolated MotionLab bundle`,
        );
        assert.ok(
            page.html.includes('data-overlays="off"'),
            `/${route} must default gesture/metric overlays to off`,
        );
        const overlayBtn = page.elementsById.get("overlay-toggle");
        assert.ok(
            overlayBtn && overlayBtn.name === "button",
            `Missing #overlay-toggle on /${route}`,
        );
        assert.equal(overlayBtn.attrs["aria-pressed"], "false", `Overlay default on /${route}`);
        assert.notEqual(
            overlayBtn.attrs.hidden,
            undefined,
            `#overlay-toggle must carry hidden for no-script cleanliness on /${route}`,
        );
        assert.ok(page.html.includes("<noscript>"), `Missing <noscript> fallback on /${route}`);
        for (const sectionId of requiredSections) {
            assert.ok(page.ids.has(sectionId), `Missing #${sectionId} on /${route}`);
        }
        for (const gifId of ["snap", "paging", "parallax", "depth", "scenes", "stretch"]) {
            assert.ok(
                page.links.has(site.pathname + "gifs/" + gifId + ".gif"),
                `/${route} must link unmodified ${gifId}.gif`,
            );
        }
        assert.match(page.html, /Clean Snap GIF <span>\d+\.\d+ MB<\/span>/, route);
        assert.match(page.html, /Clean Edge Stretch GIF <span>\d+\.\d+ MB<\/span>/, route);
        assert.doesNotMatch(
            page.html,
            /[a-z,.:;]<code>/i,
            `/${route} must not drop whitespace before inline <code> elements`,
        );
        assert.doesNotMatch(
            page.html,
            /\bseekStableItem\b/,
            `/${route} must not reference protected internal seekStableItem`,
        );
        assert.ok(
            page.html.includes("<code>STRIP</code>"),
            `/${route} must document ParallaxOptions.Presentation.STRIP`,
        );
        for (const token of [
            "EdgeEffect",
            "CollectionEdgeEffectFactory",
            "setFlingFriction",
            "critically damped spring",
            "SpringForce",
            "SpringAnimation",
            "API 31+",
            "Not shipped",
        ]) {
            assert.ok(
                page.html.includes(token),
                `/${route} missing spring evaluation detail: ${token}`,
            );
        }
    }

    const contextualChecks = [
        ["guides/snapping/", "demos/#compare-snap-paging"],
        ["guides/paired-parallax/", "demos/#compare-parallax"],
        ["guides/adaptive/", "demos/#lab-adaptive"],
        ["guides/masonry-photo-grids/", "demos/#compare-masonry-justified"],
        ["guides/justified-photo-rows/", "demos/#compare-masonry-justified"],
        ["guides/remember-an-independently-scrolling-shelf/", "demos/#lab-nested-shelves"],
        ["guides/scrub-to-a-named-chapter/", "demos/#lab-chapter-scrubber"],
        ["guides/finite-edges-and-fling-friction/", "demos/#android-spring-evaluation"],
    ];
    for (const prefix of ["", "next/"]) {
        for (const [guideRoute, expectedTarget] of contextualChecks) {
            const guidePage = pages.get(prefix + guideRoute);
            assert.ok(guidePage, `Missing /${prefix}${guideRoute}`);
            assert.ok(
                guidePage.links.has(site.pathname + prefix + expectedTarget),
                `/${prefix}${guideRoute} must link to /${prefix}${expectedTarget}`,
            );
        }
    }

    const rowGestureDestinations = [
        ["demos/", "guides/loading-an-empty-result-and-retry/", "row-gestures"],
        ["next/demos/", "next/guides/loading-an-empty-result-and-retry/", "row-gestures"],
    ];
    for (const [labRoute, targetRoute, fragment] of rowGestureDestinations) {
        const labPage = pages.get(labRoute);
        const targetPage = pages.get(targetRoute);
        assert.ok(targetPage, `Missing target /${targetRoute}`);
        assert.ok(targetPage.ids.has(fragment), `Target /${targetRoute} must define #${fragment}`);
        assert.ok(
            labPage.links.has(`${site.pathname}${targetRoute}#${fragment}`),
            `/${labRoute} must link Row gestures guide to /${targetRoute}#${fragment}`,
        );
    }
});

test("Promoted 3.1.0 Phase 14 APIs and cardCornerRadius XML attr render on both stable and Next", () => {
    for (const prefix of ["", "next/"]) {
        for (const [type, guide] of [
            ["WorkloadHintSink", "finite-edges-and-fling-friction/"],
            ["WorkloadHintSink.Reason", "finite-edges-and-fling-friction/"],
            ["AdpfWorkloadHintSink", "finite-edges-and-fling-friction/"],
            ["BlurEffects", "masked-photo-carousels/"],
            ["BlurEffects.DownsampledBlur", "masked-photo-carousels/"],
        ]) {
            const page = pages.get(`${prefix}api/${type}/`);
            assert.ok(page, `Missing /${prefix}api/${type}/`);
            assert.ok(
                page.links.has(`${site.pathname}${prefix}guides/${guide}`),
                `/${prefix}api/${type}/ must link to /${prefix}guides/${guide}`,
            );
        }

        const adpfPage = pages.get(`${prefix}api/AdpfWorkloadHintSink/`);
        assert.ok(adpfPage.html.includes("Inherited API"), `/${prefix}api/AdpfWorkloadHintSink/`);
        assert.ok(adpfPage.links.has(`${site.pathname}${prefix}api/WorkloadHintSink/`));
        assert.ok(adpfPage.links.has(`${site.pathname}${prefix}api/WorkloadHintSink.Reason/`));

        assert.ok(
            pages
                .get(`${prefix}api/MaskedCarouselView/`)
                .ids.has("attr-parchment_cardCornerRadius"),
            `/${prefix}api/MaskedCarouselView/ must declare #attr-parchment_cardCornerRadius`,
        );

        const expectedRef = prefix ? nextRef : stable;
        assert.ok(
            pages
                .get(`${prefix}guides/adapter-updates-and-reuse/`)
                .links.has(
                    `https://github.com/TinkerNorth/parchment/tree/${expectedRef}/layout-compiler`,
                ),
            `/${prefix}guides/adapter-updates-and-reuse/ must link to layout-compiler tree`,
        );
        assert.ok(
            pages
                .get(`${prefix}guides/finite-edges-and-fling-friction/`)
                .links.has(`https://github.com/TinkerNorth/parchment/tree/${expectedRef}/adpf`),
            `/${prefix}guides/finite-edges-and-fling-friction/ must link to adpf tree`,
        );
    }

    for (const [route, page] of pages) {
        assert.doesNotMatch(
            page.html,
            /\bonce published\b|\buntil the next release\b/i,
            `/${route} must not retain pre-publication phrasing`,
        );
    }
    assert.doesNotMatch(
        read("search.json"),
        /\bonce published\b|\buntil the next release\b/i,
        "search.json must not retain pre-publication phrasing",
    );
});

test("Next-only 3.2.0 APIs, 5-preset MaskedCarouselView, and companion guides stay scoped to Next", () => {
    for (const [type, guide] of [
        ["CardTransformPresets", "spatial-3d-motion-and-card-transforms/"],
        ["SpatialMotionPolicy", "spatial-3d-motion-and-card-transforms/"],
        ["CardDeckTouchController", "interactive-card-decks/"],
        ["CarouselIndicatorView", "masked-photo-carousels/"],
        ["CarouselAutoPlayController", "masked-photo-carousels/"],
        ["ImageCropParallax", "crop-parallax-and-depth-backdrops/"],
        ["FoldHingeBounds", "foldable-hinges-and-multi-pane-grids/"],
        ["CollapsingChromeTracker", "collapsing-headers-and-chrome/"],
        ["HapticDetentConfig", "haptic-detents/"],
        ["DragRangeSelectController", "check-multiple-rows/"],
        ["GridPinchZoomController", "pinch-to-zoom-grid-columns/"],
        ["PrependAnchorPolicy", "zero-jump-prepend-anchoring/"],
        ["PlaybackFocusConfig", "active-playback-focus/"],
        ["ActivePlaybackFocusController", "active-playback-focus/"],
    ]) {
        const nextPage = pages.get(`next/api/${type}/`);
        assert.ok(nextPage, `Missing /next/api/${type}/`);
        assert.ok(
            nextPage.links.has(`${site.pathname}next/guides/${guide}`),
            `/next/api/${type}/ must link to /next/guides/${guide}`,
        );
        assert.ok(!pages.has(`api/${type}/`), `Next-only API ${type} leaked to stable`);
    }

    const nextCarouselPreset = pages
        .get("next/api/MaskedCarouselView/")
        .html.match(/<section id="attr-parchment_carouselPreset"[\s\S]*?<\/section>/)?.[0];
    assert.ok(nextCarouselPreset, "Missing #attr-parchment_carouselPreset on Next");
    for (const preset of ["hero", "multiBrowse", "centeredHero", "uncontained", "fullScreen"]) {
        assert.ok(
            nextCarouselPreset.includes(preset),
            `Next MaskedCarouselView must document preset ${preset}`,
        );
    }

    const stableCarouselPreset = pages
        .get("api/MaskedCarouselView/")
        .html.match(/<section id="attr-parchment_carouselPreset"[\s\S]*?<\/section>/)?.[0];
    assert.ok(stableCarouselPreset, "Missing #attr-parchment_carouselPreset on stable");
    for (const nextOnlyPreset of ["centeredHero", "uncontained", "fullScreen"]) {
        assert.ok(
            !stableCarouselPreset.includes(nextOnlyPreset),
            `Stable MaskedCarouselView must not leak Next preset ${nextOnlyPreset}`,
        );
    }
});

test("Next Motion Labs isolate bundles strictly to /next/demos/ and keep stable /demos/ and / untouched", () => {
    const nextOnlyLabIds = [
        "lab-spatial-3d",
        "lab-m3-carousel",
        "lab-modern-interactions",
        "lab-pinch-zoom",
        "lab-drag-lasso",
        "lab-foldable-hinge",
        "lab-prepend-anchor",
        "lab-collapsing-chrome",
        "lab-million-rows",
        "lab-depth-parallax",
        "twin-showcase-apps",
    ];

    for (const route of ["", "next/", "demos/"]) {
        const html = pages.get(route).html;
        assert.ok(
            !html.includes("NextMotionLabs"),
            `/${route} must not reference NextMotionLabs bundle`,
        );
        assert.ok(!html.includes("demos-next"), `/${route} must not reference demos-next bundle`);
    }

    const stableDemos = pages.get("demos/");
    const nextDemos = pages.get("next/demos/");
    assert.ok(
        nextDemos.html.includes("NextMotionLabs"),
        "/next/demos/ must load its isolated NextMotionLabs bundle",
    );
    for (const id of nextOnlyLabIds) {
        assert.ok(nextDemos.ids.has(id), `/next/demos/ missing Next-only lab section #${id}`);
        assert.ok(!stableDemos.ids.has(id), `Stable /demos/ must not include Next-only #${id}`);
        assert.ok(
            !stableDemos.html.includes(`#${id}`),
            `Stable /demos/ must not link to Next-only #${id}`,
        );
    }

    const stableHome = pages.get("");
    const nextHome = pages.get("next/");
    const extractLabBar = (html, label) => {
        const match = html.match(/<div class="show-lab-bar"[\s\S]*?<\/section>/);
        assert.ok(match, `Missing .show-lab-bar on ${label}`);
        return match[0];
    };
    const stableBar = extractLabBar(stableHome.html, "/");
    const nextBar = extractLabBar(nextHome.html, "/next/");

    for (const anchor of [
        "lab-spatial-3d",
        "lab-m3-carousel",
        "lab-modern-interactions",
        "twin-showcase-apps",
    ]) {
        const expectedHref = `${site.pathname}next/demos/#${anchor}`;
        assert.ok(nextHome.links.has(expectedHref), `/next/ missing link ${expectedHref}`);
        assert.ok(
            nextBar.includes(`href="${expectedHref}"`),
            `/next/ .show-lab-bar missing #${anchor}`,
        );
        assert.ok(
            !stableBar.includes(`#${anchor}`),
            `Stable / .show-lab-bar must stay untouched without #${anchor}`,
        );
    }
    assert.ok(
        !stableBar.includes("show-lab-pills"),
        "Stable / .show-lab-bar must keep its 3.1.0 layout without preview pills",
    );

    assert.ok(
        nextDemos.html.includes('data-reduced-motion="false"'),
        "/next/demos/ SSR HTML must standardize data-reduced-motion to false",
    );
    assert.ok(
        !nextDemos.html.includes('data-reduced-motion="off"'),
        "/next/demos/ SSR HTML must not emit legacy data-reduced-motion=off",
    );
});

test("Resize lab links stay strictly within their own track and every dist/screens/ asset is referenced", () => {
    const stableAdaptive = pages.get("guides/adaptive/");
    const nextAdaptive = pages.get("next/guides/adaptive/");
    assert.ok(stableAdaptive, "Missing /guides/adaptive/");
    assert.ok(nextAdaptive, "Missing /next/guides/adaptive/");

    assert.ok(
        stableAdaptive.links.has(`${site.pathname}demos/#lab-adaptive`),
        "Stable /guides/adaptive/ Resize lab must link to /demos/#lab-adaptive",
    );
    assert.ok(
        !stableAdaptive.html.includes("next/demos/#lab-adaptive"),
        "Stable /guides/adaptive/ must not leak a link to /next/demos/#lab-adaptive",
    );
    assert.ok(
        nextAdaptive.links.has(`${site.pathname}next/demos/#lab-adaptive`),
        "Next /next/guides/adaptive/ Resize lab must link to /next/demos/#lab-adaptive",
    );

    const screenFiles = [...files].filter((name) => name.startsWith("screens/")).sort();
    assert.ok(screenFiles.length > 0, "Expected built screenshot assets under dist/screens/");
    const referencedScreens = new Set();
    for (const page of pages.values()) {
        for (const ref of page.references) {
            const match = ref.match(/(?:^|\/)(screens\/[^?#]+)/);
            if (match) referencedScreens.add(match[1]);
        }
    }
    const orphaned = screenFiles.filter((file) => !referencedScreens.has(file));
    assert.deepEqual(orphaned, [], `Orphaned screenshot assets in dist/screens/: ${orphaned}`);
});
