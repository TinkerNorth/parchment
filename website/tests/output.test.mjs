import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { hash } from "node:crypto";
import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { join, sep } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { demos, demosForTrack } from "../src/lib/motion.mjs";
import { guideForType } from "../src/lib/api.mjs";
import { memberAnchor } from "../src/lib/members.mjs";
import MarkdownIt from "markdown-it";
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

const site = new URL(process.env.SITE_URL || "https://parchment.tinkernorth.com/");
if (!site.pathname.endsWith("/")) site.pathname += "/";
const dist = fileURLToPath(new URL("../dist/", import.meta.url));
const files = new Set(
    readdirSync(dist, { recursive: true })
        .filter((name) => statSync(join(dist, name)).isFile())
        .map((name) => name.split(sep).join("/")),
);
const read = (name) => readFileSync(join(dist, name), "utf8");
const { unescapeAll } = new MarkdownIt().utils;

function parseSrcset(value) {
    const urls = [];
    let i = 0;
    const len = value.length;
    while (i < len) {
        while (i < len && /[\s,]/.test(value[i])) i++;
        if (i >= len) break;
        const start = i;
        while (i < len && !/\s/.test(value[i])) i++;
        let candidate = value.slice(start, i);
        const endsWithComma = candidate.endsWith(",");
        if (endsWithComma) candidate = candidate.replace(/,+$/, "");
        if (candidate) urls.push(candidate);
        if (!endsWithComma) {
            let depth = 0;
            while (i < len) {
                const ch = value[i++];
                if (ch === "(") depth++;
                else if (ch === ")" && depth > 0) depth--;
                else if (ch === "," && depth === 0) break;
            }
        }
    }
    return urls;
}

function inspect(html) {
    const ids = new Set();
    const duplicateIds = [];
    const links = new Set();
    const references = new Set();
    const srcsetUrls = new Set();
    const canonicals = [];
    const elements = [];
    const elementsById = new Map();
    const sources = [];
    let noIndex = false;
    for (const [, css] of html.matchAll(/<style\b[^>]*>([\s\S]*?)<\/style>/gi)) {
        for (const [, double, single, bare] of css.matchAll(
            /url\(\s*(?:"([^"]*)"|'([^']*)'|([^)\s]+))\s*\)/gi,
        )) {
            const url = unescapeAll(double ?? single ?? bare ?? "").trim();
            if (url && !/^data:/i.test(url)) references.add(url);
        }
    }
    const markup = html.replace(/<!--[\s\S]*?-->|(<(script|style)\b[^>]*>)[\s\S]*?<\/\2>/gi, "$1");
    for (const [tag, name] of markup.matchAll(/<([a-z][\w:-]*)(?:[^<>"']|"[^"]*"|'[^']*')*>/gi)) {
        const attrs = {};
        const body = tag.slice(name.length + 1, tag.endsWith("/>") ? -2 : -1);
        for (const [, key, double, single, bare] of body.matchAll(
            /\s+([\w:-]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?/g,
        )) {
            attrs[key] = unescapeAll(double ?? single ?? bare ?? "");
        }
        elements.push({ name, attrs });
        if (attrs.id) {
            if (ids.has(attrs.id)) duplicateIds.push(attrs.id);
            ids.add(attrs.id);
            elementsById.set(attrs.id, { name, attrs });
        }
        if (name === "source") sources.push(attrs);
        if (name === "a" && attrs.href) links.add(attrs.href);
        if (name === "meta" && attrs.name === "robots" && /\bnoindex\b/i.test(attrs.content))
            noIndex = true;
        if (name === "link" && attrs.rel === "canonical") canonicals.push(attrs.href);
        if (attrs.href !== undefined) references.add(attrs.href);
        for (const key of ["src", "poster", "data-film", "data-compact", "data-poster"]) {
            if (attrs[key] !== undefined) references.add(attrs[key]);
        }
        if ((name === "img" || name === "source") && attrs.srcset !== undefined) {
            const candidates = parseSrcset(attrs.srcset);
            assert.ok(candidates.length > 0, `Empty srcset on <${name}>`);
            for (const candidate of candidates) {
                if (/^data:/i.test(candidate)) continue;
                references.add(candidate);
                srcsetUrls.add(candidate);
            }
        }
    }
    return {
        html,
        ids,
        duplicateIds,
        links,
        references,
        srcsetUrls,
        canonicals,
        elements,
        elementsById,
        sources,
        noIndex,
    };
}

const pages = new Map();
for (const name of files) {
    if (name.endsWith(".html"))
        pages.set(name.replace(/(^|\/)index\.html$/, "$1"), inspect(read(name)));
}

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

test("every Android demo has a downloadable loop, compact 648x432 phone video, and deferred sample video", () => {
    const paths = (extension) =>
        [...files]
            .filter((path) => path.endsWith(extension) && /^(motion|gifs)\//.test(path))
            .sort();
    assert.deepEqual(paths(".mp4"), demos.map((d) => "motion/" + d.id + ".mp4").sort());
    assert.deepEqual(paths(".gif"), demos.map((d) => "gifs/" + d.id + ".gif").sort());

    const compactManifestPath = new URL("../.astro/compact.json", import.meta.url);
    assert.ok(existsSync(compactManifestPath), "Missing .astro/compact.json manifest");
    const compactManifest = JSON.parse(readFileSync(compactManifestPath, "utf8"));
    assert.deepEqual(
        Object.keys(compactManifest).sort(),
        demos.map((d) => d.id).sort(),
        "compact.json demo keys must match catalog",
    );

    const compactFiles = [...files].filter((path) => path.startsWith("compact/")).sort();
    const expectedCompactFiles = demos.map((d) => "compact/" + compactManifest[d.id].file).sort();
    assert.deepEqual(
        compactFiles,
        expectedCompactFiles,
        "dist/compact/ must contain only manifest-listed compact MP4s with zero orphans",
    );

    const compactScriptPath = new URL("../scripts/compact.mjs", import.meta.url);
    const motionScriptPath = new URL("../scripts/motion.mjs", import.meta.url);
    const ffmpegVersionDigest = hash("sha256", execFileSync("ffmpeg", ["-version"]));
    const compactRecipe = hash("sha256", readFileSync(compactScriptPath)) + ffmpegVersionDigest;
    const motionRecipe = hash("sha256", readFileSync(motionScriptPath)) + ffmpegVersionDigest;

    let samplePagesChecked = 0;
    for (const { id, sample, preview } of demos) {
        const entry = compactManifest[id];
        assert.match(entry.file, new RegExp(`^${id}-[0-9a-f]{12}\\.mp4$`), id);
        assert.match(entry.digest, /^[0-9a-f]{64}$/, `${id} compact digest`);
        assert.match(entry.key, /^[0-9a-f]{64}$/, `${id} compact cache key`);
        const fullPath = join(dist, "motion", id + ".mp4");
        const fullDigest = hash("sha256", readFileSync(fullPath));
        assert.equal(
            entry.key,
            hash("sha256", compactRecipe + fullDigest),
            `${id} compact.json cache key must match compact.mjs + ffmpeg -version + full MP4 digest`,
        );
        const compactRel = "compact/" + entry.file;
        const compactPath = join(dist, compactRel);
        const data = readFileSync(compactPath);
        const actualDigest = hash("sha256", data);
        assert.equal(actualDigest, entry.digest, `${compactRel} SHA-256 digest mismatch`);
        assert.equal(
            entry.file,
            `${id}-${actualDigest.slice(0, 12)}.mp4`,
            `${compactRel} filename must match content hash`,
        );
        const moov = data.indexOf("moov");
        const mdat = data.indexOf("mdat");
        assert.ok(
            moov > 0 && mdat > 0 && moov < mdat,
            `Missing +faststart moov-before-mdat in ${compactRel}`,
        );
        const fullSize = statSync(fullPath).size;
        assert.ok(
            data.length < fullSize,
            `Compact ${compactRel} (${data.length} B) must be smaller than motion/${id}.mp4 (${fullSize} B)`,
        );

        const decode = spawnSync(
            "ffmpeg",
            ["-v", "info", "-xerror", "-i", compactPath, "-map", "0:v:0", "-f", "null", "-"],
            { encoding: "utf8", stdio: ["ignore", "ignore", "pipe"] },
        );
        assert.equal(decode.status, 0, `${compactRel} failed ffmpeg decode: ${decode.stderr}`);
        assert.match(
            decode.stderr,
            /Video:\s*h264\b.*\byuv420p\b.*\b648x432\b/,
            `${compactRel} must decode cleanly as 648x432 yuv420p H.264`,
        );
        assert.doesNotMatch(
            decode.stderr,
            /Audio:/,
            `${compactRel} must not contain an audio stream`,
        );

        const gif = readFileSync(join(dist, "gifs", id + ".gif"));
        assert.equal(gif.toString("ascii", 0, 6), "GIF89a", id);
        assert.equal(gif.readUInt16LE(6), 390, id);
        assert.equal(gif.readUInt16LE(8), 260, id);
        assert.ok(gif.includes(Buffer.from("NETSCAPE2.0\x03\x01\x00\x00")), id);
        assert.ok(gif.toString("latin1").split("\x21\xf9\x04").length > 30, id);

        const expectedFull = new URL("motion/" + id + ".mp4", site).pathname;
        const expectedCompact = new URL(compactRel, site).pathname;
        for (const home of preview ? ["next/"] : ["", "next/"]) {
            const panel = pages.get(home).elementsById.get("story-" + id);
            assert.ok(panel, `Missing panel story-${id} on /${home}`);
            assert.equal(
                panel.attrs["data-compact"],
                expectedCompact,
                `story-${id} data-compact on /${home}`,
            );
        }
        if (preview) {
            assert.equal(
                pages.get("").elementsById.get("story-" + id),
                undefined,
                `Preview-only story-${id} must not leak onto stable /`,
            );
        }

        for (const prefix of preview ? ["next/"] : ["", "next/"]) {
            samplePagesChecked++;
            const route = prefix + "samples/" + sample + "/";
            const page = pages.get(route);
            assert.ok(page, `Missing sample page /${route}`);
            const videos = page.elements.filter((el) => el.name === "video");
            const expectedVideoCount = demos.filter(
                (entry) => (Boolean(prefix) || !entry.preview) && entry.sample === sample,
            ).length;
            assert.equal(
                videos.length,
                expectedVideoCount,
                `Expected ${expectedVideoCount} <video> on /${route}`,
            );
            const video = videos.find((el) => el.attrs["data-film"] === expectedFull);
            assert.ok(video, `Missing <video data-film="${expectedFull}"> on /${route}`);
            assert.equal(
                video.attrs.src,
                undefined,
                `Sample <video> must not carry a direct src attribute on /${route}`,
            );
            assert.equal(
                video.attrs["data-compact"],
                expectedCompact,
                `Sample data-compact on /${route}`,
            );
            assert.equal(video.attrs.preload, "none", `Sample preload on /${route}`);
            const noScriptSource = page.sources.find(
                (source) =>
                    source.media === "not (scripting: enabled)" &&
                    source.type === "video/mp4" &&
                    source.src === expectedFull,
            );
            assert.ok(noScriptSource, `Missing no-script <source> fallback on /${route}`);
            const playButtons = page.elements.filter(
                (el) => el.name === "button" && /\bsample-play\b/.test(el.attrs.class || ""),
            );
            assert.equal(
                playButtons.length,
                expectedVideoCount,
                `Expected ${expectedVideoCount} .sample-play button(s) on /${route}`,
            );
            for (const button of playButtons) {
                assert.equal(button.attrs.type, "button", `.sample-play type on /${route}`);
                assert.notEqual(
                    button.attrs.hidden,
                    undefined,
                    `.sample-play must be hidden without scripts on /${route}`,
                );
                assert.match(
                    button.attrs["aria-label"] || "",
                    /^Play demo:/,
                    `.sample-play aria-label on /${route}`,
                );
            }
            assert.ok(page.html.includes("gifs/" + id + ".gif"), sample);
        }
    }
    assert.equal(samplePagesChecked, 25, "Expected 10 stable + 15 Next motion sample demo entries");

    const motionManifestPath = new URL("../.astro/motion.json", import.meta.url);
    assert.ok(existsSync(motionManifestPath), "Missing .astro/motion.json manifest");
    const motionManifest = JSON.parse(readFileSync(motionManifestPath, "utf8"));
    assert.ok(
        motionManifest.encoder?.version?.startsWith("ffmpeg version "),
        "Missing ffmpeg version metadata in motion.json",
    );
    assert.match(
        motionManifest.encoder?.digest || "",
        /^[0-9a-f]{64}$/,
        "Missing ffmpeg build-signature digest in motion.json",
    );
    assert.deepEqual(
        Object.keys(motionManifest)
            .filter((key) => key !== "encoder")
            .sort(),
        demos.map((d) => d.id + ".gif").sort(),
        "motion.json GIF keys must match catalog",
    );
    for (const { id } of demos) {
        const gifEntry = motionManifest[id + ".gif"];
        const fullDigest = hash("sha256", readFileSync(join(dist, "motion", id + ".mp4")));
        assert.equal(
            gifEntry.encoder,
            motionManifest.encoder.digest,
            `motion.json encoder digest for ${id}.gif must match encoder metadata`,
        );
        assert.equal(
            gifEntry.key,
            motionRecipe + motionManifest.encoder.digest + fullDigest,
            `motion.json key for ${id}.gif must match motion.mjs + ffmpeg -version + build signature + full MP4 digest`,
        );
        assert.ok(gifEntry.duration > 0, `Positive duration for ${id}.gif`);
    }
});

test("every demo labels scripted vs gesture capture and motion cache pins the encoder build", () => {
    const manifest = JSON.parse(
        readFileSync(new URL("../capture/manifest.json", import.meta.url), "utf8"),
    );
    assert.deepEqual(
        manifest.clips.map((c) => [c.id, c.sample, c.captureKind, c.captureLabel]),
        demos.map((d) => [d.id, d.sample, d.captureKind, d.captureLabel]),
    );
    const cache = JSON.parse(
        readFileSync(new URL("../.astro/motion.json", import.meta.url), "utf8"),
    );
    assert.ok(cache.encoder?.version?.startsWith("ffmpeg version "), "Missing ffmpeg version");
    assert.match(cache.encoder?.digest || "", /^[0-9a-f]{64}$/, "Missing encoder digest");
    for (const { id, sample, preview, captureKind, captureLabel } of demos) {
        const entry = cache[id + ".gif"];
        assert.ok(entry, `Missing .astro/motion.json entry for ${id}.gif`);
        assert.equal(entry.encoder, cache.encoder.digest, `Encoder digest mismatch for ${id}.gif`);
        assert.ok(
            entry.key.includes(cache.encoder.digest),
            `Cache key for ${id}.gif must include encoder digest`,
        );
        for (const route of preview ? ["next/"] : ["", "next/"]) {
            const page = pages.get(route);
            const panelHtml = page.html.match(
                new RegExp(
                    `<div[^>]*id="story-${id}"[^>]*>[\\s\\S]*?<\\/div>(?=\\s*<div[^>]*id="story-|\\s*<\\/div>\\s*<\\/div>)`,
                ),
            )?.[0];
            assert.ok(panelHtml, `Missing story-${id} HTML on /${route}`);
            assert.ok(
                panelHtml.includes(`data-capture-kind="${captureKind}"`),
                `Missing data-capture-kind on /${route} story-${id}`,
            );
            assert.ok(
                unescapeAll(panelHtml).includes(`Capture: ${captureLabel}`),
                `Missing captureLabel on /${route} story-${id}`,
            );
        }
        for (const prefix of preview ? ["next/"] : ["", "next/"]) {
            const samplePage = pages.get(prefix + "samples/" + sample + "/");
            assert.ok(
                samplePage.html.includes(`data-capture-kind="${captureKind}"`),
                `Missing data-capture-kind on /${prefix}samples/${sample}/`,
            );
            assert.ok(
                unescapeAll(samplePage.html).includes(`Capture: ${captureLabel}`),
                `Missing captureLabel on /${prefix}samples/${sample}/`,
            );
            assert.match(
                samplePage.html,
                /Download GIF \(\d+\.\d+ MB\)/,
                `Missing visible GIF size on /${prefix}samples/${sample}/`,
            );
        }
    }
});

test("every showcase demo exposes a positive manifest duration and defers video loading via media source", () => {
    for (const route of ["", "next/"]) {
        const trackDemos = demosForTrack(Boolean(route));
        const page = pages.get(route);
        assert.ok(page, `Missing showcase page /${route}`);
        const film = page.elementsById.get("film");
        assert.ok(film && film.name === "video", `Missing #film video on /${route}`);
        assert.equal(
            film.attrs.src,
            undefined,
            `#film must not carry a raw src attribute on /${route}`,
        );
        const expectedSrc = new URL("motion/" + trackDemos[0].id + ".mp4", site).pathname;
        const noScriptSource = page.sources.find(
            (source) =>
                source.media === "not (scripting: enabled)" &&
                source.type === "video/mp4" &&
                source.src === expectedSrc,
        );
        assert.ok(noScriptSource, `Missing no-script <source> fallback on /${route}`);
        for (const { id } of trackDemos) {
            const panel = page.elementsById.get("story-" + id);
            assert.ok(panel, `Missing panel story-${id} on /${route}`);
            const duration = Number(panel.attrs["data-duration"]);
            assert.ok(
                Number.isFinite(duration) && duration > 0,
                `Expected positive data-duration for story-${id} on /${route}, got ${panel.attrs["data-duration"]}`,
            );
        }
    }
});

test("showcase static HTML preserves downloadable thumbnails and hides copy controls without scripting", () => {
    for (const route of ["", "next/"]) {
        const trackDemos = demosForTrack(Boolean(route));
        const page = pages.get(route);
        assert.ok(page, `Missing showcase page /${route}`);
        for (const { id } of trackDemos) {
            const thumb = page.elementsById.get("demo-" + id);
            assert.ok(
                thumb && thumb.name === "a",
                `Missing thumbnail anchor #demo-${id} on /${route}`,
            );
            assert.equal(
                thumb.attrs.href,
                new URL("gifs/" + id + ".gif", site).pathname,
                `Thumbnail #demo-${id} href on /${route}`,
            );
            assert.equal(
                thumb.attrs.download,
                "parchment-" + id + ".gif",
                `Thumbnail #demo-${id} download attribute on /${route}`,
            );
        }
        const copyButtons = page.elements.filter(
            (el) => el.name === "button" && /\bcopy-link\b/.test(el.attrs.class || ""),
        );
        assert.equal(copyButtons.length, trackDemos.length, `Copy link button count on /${route}`);
        for (const button of copyButtons) {
            assert.equal(button.attrs.type, "button", `Copy link type on /${route}`);
            assert.notEqual(
                button.attrs.hidden,
                undefined,
                `Copy link button must carry hidden attribute on /${route}`,
            );
        }
        const manualInputs = page.elements.filter(
            (el) => el.name === "input" && /\bmanual-link\b/.test(el.attrs.class || ""),
        );
        assert.equal(
            manualInputs.length,
            trackDemos.length,
            `Manual link input count on /${route}`,
        );
        for (const input of manualInputs) {
            assert.equal(input.attrs.type, "text", `Manual link type on /${route}`);
            assert.equal(
                input.attrs["aria-label"],
                "Demo link",
                `Manual link aria-label on /${route}`,
            );
            assert.notEqual(
                input.attrs.readonly,
                undefined,
                `Manual link must be readonly on /${route}`,
            );
            assert.notEqual(
                input.attrs.hidden,
                undefined,
                `Manual link must carry hidden attribute on /${route}`,
            );
        }
    }
});

test("Next distinguishes the TV home recording from the Coastal shelves phone preset", () => {
    const path = "samples/coastal-shelves/";
    const preview = pages.get("next/" + path);
    const source = "sample/src/main/java/mobi/parchment/ui/feature/home/TvBrowseHome.java";
    assert.ok(preview.links.has(`${repo}/blob/${nextRef}/${source}`));
    assert.ok(preview.links.has(site.pathname + "next/guides/android-tv-and-google-tv/"));
    const instructions = unescapeAll(
        preview.html.split("<h2>On Android</h2>")[1].split('<div class="related">')[0],
    )
        .replace(/<[^>]+>/g, "")
        .replace(/\s+/g, " ");
    assert.match(instructions, /On a phone, open Sections & shelves → Coastal shelves/);
    assert.match(instructions, /launch the sample on Android TV or Google TV.*home screen.*D-pad/);
    assert.match(preview.html, /alt="TV home screen with a preview above rows of coastal prints"/);
    assert.doesNotMatch(pages.get(path).html, /TvBrowseHome|TV home screen|tv-browse-views/);
});

test("each motion sample teaches its effect with prerequisites, API links, edge notes, and compiled recipes", () => {
    const kotlin = join("recipes", "com/example/coast");
    const cases = [
        {
            sample: "tide-pool-descent",
            name: "Depth",
            guide: "paired-parallax",
            nextGuide: "paired-parallax",
            rows: ["sheet", "note"],
            apis: ["ParallaxView", "ParallaxOptions.Builder", "ParallaxSceneMap", "ListView"],
            terms: ["byPosition", "ONE_SCENE", "clamping", "foreground"],
        },
        {
            sample: "headland-passage",
            name: "Parallax",
            guide: "paired-parallax",
            nextGuide: "paired-parallax",
            rows: ["print", "caption"],
            apis: ["ParallaxView", "ParallaxOptions.Builder", "ListView"],
            terms: ["ENDS_TOGETHER", "resize", "synchronized"],
        },
        {
            sample: "contact-sheets",
            name: "Scenes",
            guide: "paired-parallax",
            nextGuide: "paired-parallax",
            rows: ["print", "caption"],
            apis: ["ParallaxView", "ParallaxOptions.Builder", "ListView"],
            terms: ["ONE_SCENE", "handoff(0.5)", "midpoint"],
        },
        {
            sample: "circular-scroll",
            name: "Loop",
            guide: "snapping",
            nextGuide: "snapping",
            rows: ["card"],
            apis: ["ListView", "AbstractAdapterView"],
            terms: [
                "parchment_isCircularScroll",
                "parchment_alignCircularItems",
                "real",
                "adapter",
            ],
        },
        {
            sample: "pattern-grid",
            name: "Mosaic",
            guide: "grid",
            nextGuide: "grid",
            rows: ["card"],
            apis: ["GridPatternView", "GridPatternItemDefinition", "GridPatternGroupDefinition"],
            terms: ["addGridPatternGroupDefinition", "(1, 0, 1, 1)", "sixth"],
        },
        {
            sample: "center-snap",
            name: "Snap",
            guide: "snapping",
            nextGuide: "snapping",
            rows: ["card"],
            apis: ["ListView", "AbstractAdapterView", "SnapAlignment"],
            terms: ["parchment_snapPosition", "parchment_scrollWithinContent"],
        },
        {
            sample: "paging",
            name: "Paging",
            guide: "paging",
            nextGuide: "paging",
            rows: ["page"],
            apis: ["ListView", "AbstractAdapterView"],
            terms: ["parchment_viewPagerInterval", "parchment_scrollWithinContent", "short"],
        },
        {
            sample: "coastal-carousel",
            name: "Carousel",
            guide: "masked-photo-carousels",
            nextGuide: "masked-photo-carousels",
            rows: ["card"],
            apis: ["MaskedCarouselView", "MaskedCarouselView.Preset"],
            terms: ["parchment_carouselPreset", "accessibility bounds", "center"],
        },
        {
            sample: "motion-and-edges",
            name: "Stretch",
            guide: "finite-edges-and-fling-friction",
            nextGuide: "finite-edges-and-fling-friction",
            rows: ["tile"],
            apis: ["GridView", "AbstractAdapterView", "CollectionEdgeEffectFactory"],
            terms: ["overScrollMode", "ifContentScrolls", "nested", "not iOS"],
        },
        {
            sample: "pinned-gallery-titles",
            name: "Pinned",
            guide: "pin-a-section-heading",
            nextGuide: "pin-a-section-heading",
            rows: ["heading", "tile"],
            apis: ["GridPatternView", "SectionAdapter", "SectionLayout", "SectionLayoutLookup"],
            terms: ["withPinnedHeader", "Next chapter", "Previous chapter", "inserted"],
        },
        {
            sample: "spatial-3d-gallery",
            name: "CoverFlow",
            layout: "coverflow",
            previewOnly: true,
            guide: "spatial-3d-motion-and-card-transforms",
            nextGuide: "spatial-3d-motion-and-card-transforms",
            rows: ["card"],
            apis: ["ListView", "CardTransformPresets", "SpatialMotionPolicy"],
            terms: ["coverFlow3D()", "clipChildren", "SRC_ATOP"],
        },
        {
            sample: "spatial-3d-gallery",
            name: "Deck",
            layout: "deck",
            sectionId: "build-deck",
            previewOnly: true,
            guide: "spatial-3d-motion-and-card-transforms",
            nextGuide: "spatial-3d-motion-and-card-transforms",
            rows: ["card"],
            apis: ["ListView", "CardTransformPresets", "CardDeckTouchController"],
            terms: ["cardDeckStack()", "undoLastDismiss()", "touch slop"],
        },
        {
            sample: "spatial-3d-gallery",
            name: "Cube",
            layout: "cube",
            sectionId: "build-cube",
            previewOnly: true,
            guide: "spatial-3d-motion-and-card-transforms",
            nextGuide: "spatial-3d-motion-and-card-transforms",
            rows: ["card"],
            apis: ["ListView", "CardTransformPresets", "SpatialMotionPolicy"],
            terms: ["cardCube()", "90 degrees", "camera distance"],
        },
        {
            sample: "coastal-carousel",
            name: "CarouselM3",
            layout: "carousel_m3",
            sectionId: "build-carousel-m3",
            previewOnly: true,
            guide: "masked-photo-carousels",
            nextGuide: "masked-photo-carousels",
            rows: ["card"],
            apis: ["MaskedCarouselView", "MaskedCarouselView.Preset", "CarouselIndicatorView"],
            terms: ["CENTERED_HERO", "EXPANDING_PILL", "AGSL"],
        },
        {
            sample: "coastal-shelves",
            name: "TvBrowse",
            layout: "tv_browse",
            previewOnly: true,
            guide: "android-tv",
            nextGuide: "android-tv",
            rows: ["tv_card"],
            apis: [
                "ListView",
                "ShelfStateStore",
                "SharedRowPool",
                "SharedRowPoolProvider",
                "SnapAlignment",
                "PlaybackFocusConfig",
            ],
            terms: [
                "TV_KEYLINE_FRACTION",
                "preferFocusedItem(true)",
                "48dp",
                'android:focusable="true"',
            ],
        },
    ];
    const previewHtml = pages.get("next/guides/start/").html;
    const stagedVersion = previewHtml.match(/-PVERSION_NAME=(\d+\.\d+\.\d+-local)\b/)?.[1];
    assert.equal(
        stagedVersion,
        localVersion,
        "Local preview version on /next/guides/start/ must match versions.json",
    );
    for (const item of cases) {
        for (const prefix of ["", "next/"]) {
            const route = prefix + "samples/" + item.sample + "/";
            const sectionId = item.sectionId || "build";
            if (!prefix && item.previewOnly) {
                if (pages.has(route)) {
                    assert.ok(
                        !pages.get(route).ids.has(sectionId),
                        `Preview-only #${sectionId} leaked to stable /${route}`,
                    );
                }
                continue;
            }
            const { html, links } = pages.get(route);
            const expectedGuide = prefix ? item.nextGuide : item.guide;
            assert.ok(
                links.has(site.pathname + prefix + "guides/" + expectedGuide + "/"),
                `${route} must link to /${prefix}guides/${expectedGuide}/`,
            );
            assert.ok(links.has("#build"), `${route} must link to #build`);
            assert.doesNotMatch(html, /<\/a>in\b/, `${route} must preserve space after link`);

            const recipeMatch = html.match(
                new RegExp(`<section[^>]*id="${sectionId}"[^>]*>([\\s\\S]*?)<\\/section>`),
            );
            assert.ok(recipeMatch, `${route} must render #${sectionId} recipe section`);
            const visibleOutsideDetails = recipeMatch[1].replace(
                /<details[\s\S]*?<\/details>/g,
                "",
            );
            const expectedCoord = coreArtifact + ":" + (prefix ? localVersion : stable);
            assert.ok(
                visibleOutsideDetails.includes("minSdk 21"),
                `${route} must visibly state minSdk 21`,
            );
            assert.ok(
                visibleOutsideDetails.includes("compileSdk 37"),
                `${route} must visibly state compileSdk 37`,
            );
            assert.ok(
                visibleOutsideDetails.includes(expectedCoord),
                `${route} must visibly state ${expectedCoord}`,
            );
            const expectedApis = prefix && item.nextApis ? item.nextApis : item.apis;
            for (const apiType of expectedApis) {
                const apiUrl = site.pathname + prefix + "api/" + apiType + "/";
                assert.ok(
                    visibleOutsideDetails.includes(`href="${apiUrl}"`),
                    `${route} must visibly link API ${apiType}`,
                );
            }
            if (!prefix && item.nextApis) {
                for (const nextOnly of item.nextApis.filter((type) => !item.apis.includes(type))) {
                    assert.ok(
                        !visibleOutsideDetails.includes(`/api/${nextOnly}/`),
                        `${route} must not link Next-only API ${nextOnly}`,
                    );
                }
            }
            for (const term of item.terms) {
                assert.ok(unescapeAll(html).includes(term), `${route} missing term: ${term}`);
            }

            const snippets = [
                ...html.matchAll(/<pre[^>]*><code[^>]*>([\s\S]+?)<\/code><\/pre>/g),
            ].map((match) => unescapeAll(match[1]));
            const layoutKey = item.layout || item.name.toLowerCase();
            const expectedFiles = [
                "motion_" + layoutKey + ".xml",
                ...item.rows.map((row) => "motion_" + row + ".xml"),
                item.name + "Activity.kt",
                item.name + "JavaActivity.java",
            ];
            for (const file of expectedFiles) {
                const directory = file.endsWith(".kt") ? kotlin : "recipes";
                const code = readFileSync(join(directory, file), "utf8").trimEnd();
                assert.ok(snippets.includes(code), `${route} must include exact ${file}`);
            }
        }
    }
    const mosaicKt = readFileSync(join(kotlin, "MosaicActivity.kt"), "utf8");
    const mosaicJava = readFileSync(join("recipes", "MosaicJavaActivity.java"), "utf8");
    for (const [label, source] of [
        ["MosaicActivity.kt", mosaicKt],
        ["MosaicJavaActivity.java", mosaicJava],
    ]) {
        assert.match(source, /GridPatternItemDefinition\(1, 0, 1, 1\)/, label);
        assert.doesNotMatch(source, /GridPatternItemDefinition\(0, 1, 1, 1\)/, label);
    }
});

test("Next grid guide is self-contained and paired parallax samples expose verified Java source anchors", () => {
    const nextGrid = pages.get("next/guides/grid/");
    assert.ok(nextGrid, "Missing /next/guides/grid/");
    assert.match(nextGrid.html, /GridView/);
    assert.match(nextGrid.html, /GridPatternView/);
    assert.match(nextGrid.html, /addGridPatternGroupDefinition/);
    assert.ok(
        nextGrid.links.has(site.pathname + "next/guides/start/#test-a-feature-from-your-own-app"),
        "/next/guides/grid/ must link to preview staging instructions",
    );
    assert.ok(
        nextGrid.links.has(site.pathname + "next/guides/adaptive/"),
        "/next/guides/grid/ must link to /next/guides/adaptive/",
    );
    assert.doesNotMatch(
        nextGrid.html,
        /first list/,
        "/next/guides/grid/ must not reference nonexistent first list on /next/guides/start/",
    );

    const sourceCache = new Map();
    const lineAt = (ref, file, lineNumber) => {
        const key = `${ref}:${file}`;
        let lines = sourceCache.get(key);
        if (!lines) {
            lines = execFileSync("git", ["show", key], { encoding: "utf8" }).split("\n");
            sourceCache.set(key, lines);
        }
        assert.ok(
            lineNumber >= 1 && lineNumber <= lines.length,
            `Out-of-range #L${lineNumber} in ${key}`,
        );
        return lines[lineNumber - 1];
    };

    const pairedSamples = [
        {
            sample: "tide-pool-descent",
            expected: () => [
                ["ParallaxGalleryActivity.java", /private void installNativeWalk\(/],
                ["AtlasWalk.java", /^    SOUNDINGS\(/],
                ["AtlasAdapter.java", /public int getItemExtent\(/],
            ],
        },
        {
            sample: "headland-passage",
            expected: () => [
                ["ParallaxGalleryActivity.java", /private void installNativeWalk\(/],
                ["AtlasWalk.java", /^    PASSAGE\(/],
                ["AtlasAdapter.java", /public int getItemExtent\(/],
            ],
        },
        {
            sample: "contact-sheets",
            expected: () => [
                ["ParallaxGalleryActivity.java", /private void installNativeWalk\(/],
                ["AtlasWalk.java", /^    CONTACT_SHEETS\(/],
                ["AtlasAdapter.java", /public int getItemExtent\(/],
            ],
        },
        {
            sample: "collectors-notes",
            expected: () => [
                ["ParallaxGalleryActivity.java", /private void installNativeWalk\(/],
                ["AtlasWalk.java", /^    FIELD_CARDS\(/],
                ["AtlasAdapter.java", /public int getItemExtent\(/],
                ["FieldNotesPattern.java", /static void addTo\(/],
            ],
        },
    ];

    const movedSources = {
        "AtlasWalk.java": "data/",
        "AtlasAdapter.java": "ui/feature/atlas/",
        "FieldNotesPattern.java": "ui/feature/atlas/",
    };
    for (const prefix of ["", "next/"]) {
        const ref = prefix ? nextRef : stable;
        for (const { sample, expected } of pairedSamples) {
            const route = prefix + "samples/" + sample + "/";
            const page = pages.get(route);
            assert.ok(page, `Missing ${route}`);
            for (const [fileName, symbolPattern] of expected(prefix)) {
                const directory = prefix ? movedSources[fileName] || "" : "";
                const filePath = `sample/src/main/java/mobi/parchment/${directory}${fileName}`;
                const urlPrefix = `${repo}/blob/${ref}/${filePath}#L`;
                const match = [...page.links].find((link) => link.startsWith(urlPrefix));
                assert.ok(match, `${route} must include anchored link ${urlPrefix}<line>`);
                const lineNumber = Number(match.slice(urlPrefix.length));
                assert.ok(
                    Number.isInteger(lineNumber) && lineNumber > 0,
                    `Invalid line anchor in ${match}`,
                );
                const actualLine = lineAt(ref, filePath, lineNumber);
                assert.match(
                    actualLine,
                    symbolPattern,
                    `${match} pointed to "${actualLine.trim()}" instead of ${symbolPattern}`,
                );
            }
        }
    }
});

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
