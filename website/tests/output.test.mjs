// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { hash } from "node:crypto";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { guideForType } from "../src/lib/api.mjs";
import { memberAnchor } from "../src/lib/members.mjs";
import { demos, demosForTrack } from "../src/lib/motion.mjs";
import {
    availabilityLabel,
    bridgeArtifact,
    coreArtifact,
    eyebrowLabel,
    localVersion,
    nextRef,
    published,
    repo,
    sampleCheckout,
    slug,
    stable,
    trackLabel,
} from "../src/lib/paths.mjs";
import { placeholderNames } from "../src/lib/tutorials.mjs";
import { dist, files, pages, read, site, unescapeAll } from "./output-helpers.mjs";

test("the main routes exist on both tracks", () => {
    for (const prefix of ["", "next/"]) {
        for (const path of [
            "",
            "demos/",
            "guides/",
            "guides/start/",
            "guides/grid/",
            "guides/adaptive/",
            "guides/bridge/",
            "guides/compose/",
            "guides/testing/",
            "api/",
            "samples/",
            "releases/",
        ]) {
            assert.ok(pages.has(prefix + path), `Missing /${prefix}${path}`);
        }
    }
    for (const path of ["donate/", "guides/adapters/"]) {
        assert.ok(pages.has(path), `Missing /${path}`);
    }
    for (const path of [
        "guides/compose-native/",
        "guides/coroutines/",
        "guides/spatial-3d-motion-and-card-transforms/",
        "guides/interactive-card-decks/",
        "guides/crop-parallax-and-depth-backdrops/",
        "guides/foldable-hinges-and-multi-pane-grids/",
        "guides/android-tv-google-tv-and-10-foot-ui/",
        "guides/android-tv/",
        "guides/collapsible-accordion-sections/",
        "guides/collapsing-headers-and-chrome/",
        "guides/haptic-detents/",
        "guides/pinch-to-zoom-grid-columns/",
        "guides/zero-jump-prepend-anchoring/",
        "guides/active-playback-focus/",
    ]) {
        assert.ok(pages.has("next/" + path), `Missing /next/${path}`);
        assert.ok(!pages.has(path), `Next-only route leaked to stable /${path}`);
    }
});

test("each page has exactly one canonical URL on its deployment path", () => {
    assert.equal(site.protocol, "https:");
    for (const [path, page] of pages) {
        if (path === "404.html") continue;
        assert.deepEqual(page.canonicals, [new URL(path, site).href], `Canonical on /${path}`);
    }
});

test("only published pages are indexable and listed in the sitemap", () => {
    assert.ok(pages.has("404.html"));
    const expected = [];
    for (const [path, page] of pages) {
        const excluded = path === "404.html" || path.startsWith("next/");
        assert.equal(page.noIndex, excluded, `Robots directive on /${path}`);
        if (!excluded) expected.push(new URL(path, site).href);
    }
    const locations = [...read("sitemap.xml").matchAll(/<loc>([^<]+)<\/loc>/g)].map(([, url]) =>
        unescapeAll(url),
    );
    assert.deepEqual(locations.sort(), expected.sort());
    assert.ok(read("robots.txt").includes(`Sitemap: ${new URL("sitemap.xml", site).href}`));
});

test("search covers each non-home content page in its own version", () => {
    const entries = JSON.parse(read("search.json"));
    const expected = [...pages.keys()].filter((path) => !["", "next/", "404.html"].includes(path));
    const paths = entries.map((item) => item.path);
    assert.deepEqual(paths.filter((path) => !path.includes("#")).sort(), expected.sort());
    assert.equal(new Set(paths).size, paths.length, "Search destinations must be unique");
    for (const { path, title, version } of entries) {
        const [route, id] = path.split("#");
        if (id) assert.ok(pages.get(route)?.ids.has(id), `Missing target /${path}`);
        assert.ok(title.trim(), `Missing title for /${path}`);
        assert.equal(
            version,
            path === "donate/" ? "shared" : path.startsWith("next/") ? "next" : "stable",
            path,
        );
    }
});

test("Numbered API links retain the original declaration order for each track", () => {
    const aliases = JSON.parse(
        readFileSync(new URL("../src/data/member-aliases.json", import.meta.url), "utf8"),
    );
    // The same numbered link had different targets before signature links were introduced.
    assert.equal(aliases.stable.AbstractAdapterView[0], "member-getCount");
    assert.equal(aliases.next.AbstractAdapterView[0], "field-UNKNOWN_SCROLL_OFFSET");
    assert.equal(aliases.next.AbstractAdapterView[2], "member-getCount");
    for (const [version, prefix, count] of [
        ["stable", "", 125],
        ["next", "next/", 313],
    ]) {
        let numbered = 0;
        for (const [name, targets] of Object.entries(aliases[version])) {
            const path = prefix + "api/" + name + "/";
            const declarations = pages
                .get(path)
                .html.matchAll(
                    /<div\b[^>]*\bid="(member-\d+)"[^>]*>\s*<a\b[^>]*\bhref="#([^"]+)"/g,
                );
            const legacy = new Map([...declarations].map(([, number, anchor]) => [number, anchor]));
            assert.equal(legacy.size, targets.length, path);
            numbered += legacy.size;
            for (const [i, id] of targets.entries()) {
                assert.equal(legacy.get("member-" + i), id, path + "#" + id);
            }
        }
        assert.equal(numbered, count, version);
    }
});

test("all demos, API declarations, XML attributes, shared attributes and inherited APIs resolve cleanly", () => {
    const entries = JSON.parse(read("search.json"));
    const api = JSON.parse(readFileSync(new URL("../src/data/api.json", import.meta.url), "utf8"));
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        const links = entries.filter((entry) => entry.version === version);
        const typeMap = new Map(api[version].map((entry) => [entry.name, entry]));
        assert.deepEqual(
            links.filter((entry) => entry.kind === "Demo").map((entry) => entry.path),
            demosForTrack(Boolean(prefix)).map((demo) => prefix + "#demo-" + demo.id),
        );
        for (const { name, members, attributes, sharedAttributes, memberTypes, supertypes } of api[
            version
        ]) {
            const path = prefix + "api/" + name + "/";
            const page = pages.get(path);
            const expectedGuide = guideForType(name, version === "next");
            const expectedGuideUrl = site.pathname + prefix + "guides/" + expectedGuide;
            assert.ok(page.links.has(expectedGuideUrl), `${path} must link to ${expectedGuideUrl}`);
            const [guideTopic, guideFragment] = expectedGuide.replace(/\/(?=#|$)/, "").split("#");
            const guidePage = pages.get(prefix + "guides/" + guideTopic + "/");
            assert.ok(guidePage, `Missing guide page for ${path} → ${expectedGuide}`);
            if (guideFragment) {
                assert.ok(
                    guidePage.ids.has(guideFragment),
                    `Missing guide fragment #${guideFragment} on /${prefix}guides/${guideTopic}/ for ${path}`,
                );
            }
            for (const type of Object.values(memberTypes || {}).flat()) {
                assert.ok(
                    page.links.has(site.pathname + prefix + "api/" + type + "/"),
                    path + " → " + type,
                );
            }
            for (const parent of supertypes || []) {
                assert.ok(
                    page.links.has(site.pathname + prefix + "api/" + parent + "/"),
                    `${path} must link inherited supertype ${parent}`,
                );
                if (members.length === 0) {
                    for (const inherited of typeMap.get(parent).members) {
                        assert.ok(
                            page.links.has(
                                site.pathname +
                                    prefix +
                                    "api/" +
                                    parent +
                                    "/#" +
                                    memberAnchor(inherited),
                            ),
                            `${path} must surface inherited member ${parent}.${inherited}`,
                        );
                    }
                }
            }
            for (const attr of Object.keys(attributes || {})) {
                assert.ok(page.ids.has("attr-" + attr), `${path} missing #attr-${attr}`);
                assert.ok(
                    links.some(
                        (entry) =>
                            entry.path === path + "#attr-" + attr &&
                            entry.title === attr &&
                            entry.kind === "XML",
                    ),
                    `${version} missing XML search entry for ${attr}`,
                );
            }
            for (const [attr, owner] of Object.entries(sharedAttributes || {})) {
                const targetHref = site.pathname + prefix + "api/" + owner + "/#attr-" + attr;
                assert.ok(
                    page.links.has(targetHref),
                    `${path} missing shared XML attribute link ${targetHref}`,
                );
                assert.ok(
                    !page.ids.has("attr-" + attr),
                    `${path} must not duplicate canonical id #attr-${attr} owned by ${owner}`,
                );
            }
            const declarations = links.filter(
                (entry) => entry.kind === "Member" && entry.path.startsWith(path + "#"),
            );
            assert.equal(declarations.length, members.length, path);
            for (const [i, entry] of declarations.entries()) {
                assert.ok(members[i].endsWith(entry.title), entry.path);
                assert.equal(entry.path, path + "#" + memberAnchor(members[i]));
                assert.equal(entry.group, name);
                assert.ok(page.links.has(entry.path.slice(path.length)), entry.path);
            }
        }
    }
});

test("API guide links, shared XML attributes, and dynamic inherited APIs point to verified destinations", () => {
    for (const [type, guide] of [
        ["api/GridView/", "guides/grid/"],
        ["next/api/GridView/", "next/guides/adaptive/"],
        ["api/NestedFlingConnection/", "guides/bridge/#share-a-fling-with-a-scrolling-parent"],
        [
            "next/api/NestedFlingConnection/",
            "next/guides/bridge/#using-an-androidx-parent-with-a-parchment-child",
        ],
    ]) {
        assert.ok(pages.get(type).links.has(site.pathname + guide), `${type} → ${guide}`);
    }

    for (const prefix of ["", "next/"]) {
        for (const [type, guide] of [
            ["ParallaxOptions.Curve", "paired-parallax/"],
            ["SectionAdapter.ViewTypeMode", "update-data/#combining-adapters"],
            ["ScrollCompletion.Outcome", "completion-for-an-animated-request/"],
            ["OnTileExposureListener", "tile-visibility-and-dwell/"],
            ["RecyclerUpcomingMedia", "upcoming-media/"],
            ["MaskedCarouselView.Preset", "masked-photo-carousels/"],
            ["ItemAspectRatios", "justified-photo-rows/"],
            ["MasonryItemAspectRatios", "masonry-photo-grids/"],
            ["OnItemGestureListener", "loading-an-empty-result-and-retry/#row-gestures"],
            ["GridSpanSizeLookup", "xml-attributes/#per-item-spans"],
            ["SharedRowPool", "update-data/#share-compatible-rows-between-shelves"],
            ["SharedRowPoolProvider", "update-data/#share-compatible-rows-between-shelves"],
        ]) {
            assert.ok(
                pages
                    .get(prefix + "api/" + type + "/")
                    .links.has(site.pathname + prefix + "guides/" + guide),
                `${prefix}api/${type}/ → ${prefix}guides/${guide}`,
            );
        }

        const masonry = pages.get(prefix + "api/MasonryGridView/");
        assert.ok(masonry.html.includes("Shared XML attributes"));
        assert.ok(
            masonry.links.has(site.pathname + prefix + "api/ListView/#attr-parchment_cellSpacing"),
        );
        assert.ok(
            masonry.links.has(
                site.pathname + prefix + "api/GridView/#attr-parchment_numberOfViewsPerCell",
            ),
        );

        const listCellSpacing = pages
            .get(prefix + "api/ListView/")
            .html.match(/<section id="attr-parchment_cellSpacing"[\s\S]*?<\/section>/)?.[0];
        assert.ok(
            listCellSpacing,
            `Missing #attr-parchment_cellSpacing on /${prefix}api/ListView/`,
        );
        for (const consumer of [
            "GridPatternView",
            "GridView",
            "JustifiedGridView",
            "MaskedCarouselView",
            "MasonryGridView",
        ]) {
            assert.ok(
                listCellSpacing.includes(`href="${site.pathname}${prefix}api/${consumer}/"`),
                `/${prefix}api/ListView/#attr-parchment_cellSpacing must link consumer ${consumer}`,
            );
        }

        const asyncAdapter = pages.get(prefix + "api/AsyncListAdapter/");
        assert.ok(asyncAdapter.html.includes("Inherited API"));
        assert.ok(asyncAdapter.links.has(site.pathname + prefix + "api/IncrementalAdapter/"));
        assert.ok(asyncAdapter.links.has(site.pathname + prefix + "api/StableIdLookup/"));

        const sectionAdapter = pages.get(prefix + "api/SectionAdapter/");
        assert.ok(sectionAdapter.html.includes("Inherited API"));
        for (const parent of [
            "IncrementalAdapter",
            "StableIdLookup",
            "FixedItemExtentProvider",
            "ItemExtentProvider",
        ]) {
            assert.ok(
                sectionAdapter.links.has(site.pathname + prefix + "api/" + parent + "/"),
                `${prefix}${parent}`,
            );
        }

        const masonryRatios = pages.get(prefix + "api/MasonryItemAspectRatios/");
        assert.ok(masonryRatios.html.includes("Inherited API"));
        assert.ok(masonryRatios.links.has(site.pathname + prefix + "api/ItemAspectRatios/"));
        assert.ok(
            masonryRatios.links.has(
                site.pathname + prefix + "api/ItemAspectRatios/#member-getItemAspectRatio-int",
            ),
        );
    }
});

test("every built HTML page has unique id attributes", () => {
    for (const [path, page] of pages) {
        assert.deepEqual(page.duplicateIds, [], `Duplicate IDs on /${path}`);
    }
});

test("internal links, assets, srcset candidates, fonts and fragment targets resolve under the configured base", () => {
    let srcsetCount = 0;
    const escapedBase = site.pathname.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    for (const [path, page] of pages) {
        srcsetCount += page.srcsetUrls.size;
        assert.doesNotMatch(page.html, /\.ttf\b/i, `Obsolete .ttf reference on /${path}`);
        for (const pattern of [
            `url\\("${escapedBase}assets/inter-regular-[0-9a-f]{12}\\.woff2"\\)\\s*format\\("woff2"\\);font-display:optional`,
            `url\\("${escapedBase}assets/inter-semibold-[0-9a-f]{12}\\.woff2"\\)\\s*format\\("woff2"\\);font-display:optional;font-weight:600 900`,
            `url\\("${escapedBase}assets/roboto-mono-semibold-[0-9a-f]{12}\\.woff2"\\)\\s*format\\("woff2"\\);font-display:optional`,
        ]) {
            assert.match(
                page.html,
                new RegExp(pattern),
                `Missing base-resolved WOFF2 @font-face (${pattern}) on /${path}`,
            );
        }
        for (const fallbackFamily of ["Inter Fallback", "Inter Fallback DejaVu", "Mono Fallback"]) {
            assert.ok(
                page.html.includes(`font-family:"${fallbackFamily}"`),
                `Missing metric-matched fallback @font-face "${fallbackFamily}" on /${path}`,
            );
        }
        const preloads = page.elements.filter(
            (el) => el.name === "link" && el.attrs.rel === "preload" && el.attrs.as === "font",
        );
        assert.equal(preloads.length, 0, `Font preload causes WebKit double-fetch on /${path}`);
        for (const ref of page.references) {
            const context = `/${path} → ${ref}`;
            assert.ok(ref.trim(), `Empty URL on /${path}`);
            const url = new URL(ref, new URL(path, site));
            if (url.origin !== site.origin) continue;
            assert.ok(
                url.pathname.startsWith(site.pathname),
                `Outside deployment path: ${context}`,
            );
            const target = decodeURIComponent(url.pathname.slice(site.pathname.length));
            const destination = pages.get(target);
            if (!destination) {
                assert.ok(
                    files.has(target) && !target.endsWith(".html"),
                    `Missing target: ${context}`,
                );
                continue;
            }
            const id = decodeURIComponent(url.hash.slice(1));
            if (id && id.toLowerCase() !== "top") {
                assert.ok(destination.ids.has(id), `Missing fragment: ${context}`);
            }
        }
    }
    assert.ok(srcsetCount >= 24, `Expected >=24 srcset asset URLs validated, got ${srcsetCount}`);
    for (const name of files) {
        if (!name.endsWith(".css")) continue;
        assert.doesNotMatch(
            read(name),
            /url\(\s*["']?\/assets\//i,
            `Root-relative /assets/ URL leaked into stylesheet ${name}`,
        );
    }
});

test("public output contains no workstation or CI checkout paths", () => {
    for (const name of files) {
        if (!/\.(html|css|m?js|json|xml|svg|txt|map)$/.test(name)) continue;
        const leak = read(name).match(
            /file:\/\/\/|\/Users\/[^/]+\/|\/home\/runner\/work\/|\/private\/(tmp|var\/folders)\/|[A-Z]:\\Users\\/i,
        );
        assert.equal(leak?.[0], undefined, name);
    }
});

test("installation coordinates distinguish published artifacts from the local source build", () => {
    const escapeRegex = (value) => value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const coordinatePattern = new RegExp(
        `(?:${escapeRegex(coreArtifact)}|${escapeRegex(bridgeArtifact)}):[\\w.+-]+`,
        "g",
    );
    const coordinates = (html) => new Set(html.match(coordinatePattern));
    const core = coreArtifact + ":";
    const bridge = bridgeArtifact + ":";
    assert.deepEqual(coordinates(pages.get("").html), new Set([core + stable]));
    assert.deepEqual(coordinates(pages.get("guides/start/").html), new Set([core + stable]));
    assert.deepEqual(coordinates(pages.get("guides/bridge/").html), new Set([bridge + stable]));
    const preview = pages.get("next/guides/start/").html;
    assert.ok(preview.includes(nextRef), "Checkout command must pin the documented revision");
    assert.ok(
        preview.includes(sampleCheckout(true)),
        "Next setup guide must share the manifest checkout command",
    );
    assert.ok(preview.includes("-Dmaven.repo.local="));
    assert.ok(
        pages.get("next/guides/bridge/").html.includes("start/#test-a-feature-from-your-own-app"),
    );
    for (const [path, page] of pages) {
        if (path !== "next/guides/start/")
            assert.doesNotMatch(page.html, /publishToMavenLocal/, path);
    }
    const local = preview.match(/-PVERSION_NAME=(\d+\.\d+\.\d+-local)\b/)?.[1];
    assert.equal(local, localVersion, "Next must stage the manifest localVersion");
    assert.deepEqual(coordinates(preview), new Set([core + local, bridge + local]));
    for (const [path, page] of pages) {
        for (const coordinate of coordinates(page.html)) {
            const version = path.startsWith("next/") ? local : stable;
            assert.ok(
                [core + version, bridge + version].includes(coordinate),
                `/${path} shows ${coordinate}`,
            );
        }
    }
});

test("release date, track labels, catalogs and sample checkouts come from versions.json", () => {
    const samples = JSON.parse(readFileSync("src/data/samples.json", "utf8"));
    const api = JSON.parse(readFileSync("src/data/api.json", "utf8"));
    const placeholderPattern = new RegExp(`{{(?:${placeholderNames.join("|")})}}`);
    assert.ok(pages.get("releases/").html.includes("Published " + published));
    assert.ok(pages.get("").html.includes(trackLabel(false)));
    assert.ok(pages.get("").html.includes(trackLabel(true)));
    assert.ok(pages.get("").html.includes(availabilityLabel(false)));
    assert.ok(pages.get("").html.includes(availabilityLabel(true)));
    assert.ok(pages.get("guides/").html.includes(eyebrowLabel(false)));
    assert.ok(pages.get("next/guides/").html.includes(eyebrowLabel(true)));
    for (const [path, page] of pages) {
        if (path === "404.html") continue;
        assert.doesNotMatch(page.html, placeholderPattern, path);
        const isNext = path.startsWith("next/");
        const ref = isNext ? nextRef : stable;
        if (/^(?:next\/)?samples\/[^/]+\/$/.test(path)) {
            assert.ok(page.html.includes(sampleCheckout(isNext)), path);
            const catalog = samples[isNext ? "next" : "stable"];
            const sample = catalog.find((entry) => path.endsWith("/" + slug(entry.title) + "/"));
            assert.ok(sample && page.links.has(sample.source), path);
            assert.ok(sample.source.includes("/blob/" + ref + "/"), path);
        }
        if (/^(?:next\/)?api\/[^/]+\/$/.test(path)) {
            const catalog = api[isNext ? "next" : "stable"];
            const type = catalog.find((entry) => path.endsWith("/" + entry.name + "/"));
            assert.ok(type && page.links.has(type.source), path);
            assert.ok(type.source.includes("/blob/" + ref + "/"), path);
        }
    }
});

test("donation links match the repository funding accounts", () => {
    const yaml = readFileSync(new URL("../../.github/FUNDING.yml", import.meta.url), "utf8");
    const providers = {
        github: "https://github.com/sponsors/",
        ko_fi: "https://ko-fi.com/",
        buy_me_a_coffee: "https://buymeacoffee.com/",
    };
    const links = [...pages.get("donate/").links];
    for (const [provider, prefix] of Object.entries(providers)) {
        const handle = yaml.match(new RegExp(`^${provider}:\\s*\\[?([\\w-]+)\\]?\\s*$`, "m"))?.[1];
        assert.ok(handle, `Missing funding account for ${provider}`);
        assert.deepEqual(
            links.filter((url) => url.startsWith(prefix)),
            [prefix + handle],
        );
    }
});
