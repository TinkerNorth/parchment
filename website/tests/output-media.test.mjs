// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { hash } from "node:crypto";
import { existsSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { demos, demosForTrack } from "../src/lib/motion.mjs";
import { coreArtifact, localVersion, nextRef, repo, stable } from "../src/lib/paths.mjs";
import { dist, files, pages, read, site, unescapeAll } from "./output-helpers.mjs";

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
