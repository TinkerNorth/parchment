// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, sep } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import MarkdownIt from "markdown-it";
import { allPages, guideLink, guides as buildGuides } from "../src/lib/content.mjs";
import { uniqueSource } from "../src/lib/git-source.mjs";
import { nextRef, repo, stable } from "../src/lib/paths.mjs";
import { recipeFor } from "../src/lib/recipes.mjs";
import versions from "../versions.json" with { type: "json" };
import { classify, guides, meta, viewportFixtures } from "./consumer/guides.mjs";

const pages = allPages();
const dist = fileURLToPath(new URL("../dist/", import.meta.url));
const checkout = buildGuides(true, "HEAD");
const nextBlocksWithoutViewport = 108;
const scheduleCommand = {
    language: "sh",
    source: "python3 -B scripts/mosaic_schedule.py --session d01-pilot --squares 1 --hz both plan.jsonl",
};
const showcaseCommand = {
    language: "sh",
    source: [
        "./gradlew -p examples/compose :showcase:assembleDebug",
        "adb install -r examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk",
        "adb shell am start -W -n mobi.parchment.showcase/.ShowcaseActivity",
    ].join("\n"),
};
const composeNativeAssembleCommand = {
    language: "sh",
    source: "./gradlew -p examples/compose :parchment-compose-native:assembleRelease",
};
const verifyComposeNativeCommand = {
    language: "sh",
    source: "python3 -B scripts/verify_compose_native_consumer.py --offline",
};
const composeNativeMetricsCommand = {
    language: "sh",
    source:
        "./gradlew -p examples/compose :parchment-compose-native:compileReleaseKotlin \\\n" +
        "  :parchment-compose-native:assembleRelease -PparchmentComposeMetrics=true --rerun-tasks\n" +
        "python3 -B scripts/check_compose_metrics.py compose-native/build/compose-metrics \\\n" +
        "  --archive compose-native/build/outputs/aar/parchment-compose-native-release.aar \\\n" +
        "  --allowlist checks/compose-metrics/allowlist.txt",
};
const carouselHostCommand = {
    language: "sh",
    source:
        "adb shell am instrument -w -e class mobi.parchment.compose.CarouselHostTest \\\n" +
        "  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner",
};

function htmlFilesUnder(prefix) {
    const dir = join(dist, prefix);
    return readdirSync(dir, { recursive: true })
        .filter((name) => name.endsWith(".html") && statSync(join(dir, name)).isFile())
        .map((name) => prefix + "/" + name.split(sep).join("/"))
        .sort();
}

test("consumer inputs are the exact blocks on every rendered guide", () => {
    const inventory = classify(guides);
    const { escapeHtml } = new MarkdownIt().utils;
    assert.equal(Object.keys(inventory.stable).length, 62 + viewportFixtures(stable).length);
    assert.equal(
        Object.keys(inventory.next).length,
        nextBlocksWithoutViewport + viewportFixtures(nextRef).length,
    );

    const diskGuideHtml = [...htmlFilesUnder("guides"), ...htmlFilesUnder("next/guides")].sort();
    const expectedGuideHtml = [
        "guides/index.html",
        "next/guides/index.html",
        ...guides.map(({ path }) => path + "index.html"),
    ].sort();
    assert.deepEqual(diskGuideHtml, expectedGuideHtml);

    for (const indexFile of ["guides/index.html", "next/guides/index.html"]) {
        const html = readFileSync(join(dist, indexFile), "utf8");
        assert.equal((html.match(/<pre\b/g) || []).length, 0, indexFile);
    }

    for (const { path, next } of guides) {
        const page = readFileSync(join(dist, path, "index.html"), "utf8");
        const rendered = [...page.matchAll(/<pre\b[^>]*><code>([\s\S]*?)<\/code><\/pre>/g)].map(
            (match) => match[1],
        );
        const expected = Object.values(inventory[next ? "next" : "stable"])
            .filter((entry) => entry.path === path)
            .map((entry) => escapeHtml(entry.source));
        assert.equal(rendered.length, (page.match(/<pre\b/g) || []).length, path);
        assert.deepEqual(rendered, expected, path);
    }
});

test("new, missing, relabeled, and misclassified snippets fail classification", () => {
    const start = guides.find((page) => page.path === "guides/start/");
    const replaceStart = (snippets) =>
        classify(guides.map((page) => (page === start ? { ...start, snippets } : page)));
    assert.throws(() => replaceStart([...start.snippets, start.snippets[0]]), /coverage/);
    assert.throws(() => replaceStart(start.snippets.slice(1)), /coverage/);
    assert.throws(
        () => replaceStart([{ language: "sh", source: "true" }, ...start.snippets.slice(1)]),
        /repositories/,
    );

    const sizing = guides.find((page) => page.path === "guides/sizing/");
    assert.throws(
        () =>
            classify(
                guides.map((page) =>
                    page === sizing
                        ? {
                              ...sizing,
                              snippets: [
                                  {
                                      language: "xml",
                                      source: '<View xmlns:android="http://schemas.android.com/apk/res/android" />',
                                  },
                              ],
                          }
                        : page,
                ),
            ),
        /must be kind example/,
    );

    const xmlGuide = guides.find((page) => page.path === "guides/xml/");
    assert.throws(
        () =>
            classify(
                guides.map((page) =>
                    page === xmlGuide
                        ? {
                              ...xmlGuide,
                              snippets: [{ language: "xml", source: "<View />" }],
                          }
                        : page,
                ),
            ),
        /must declare xmlns:android/,
    );
});

test("inventory classifies stable and Next grid examples, adaptive XML, commands, and declarations", () => {
    const { stable, next } = classify(guides);
    assert.equal(stable.adaptive.kind, "example");
    assert.match(stable.adaptive.source, /parchment_minLaneSize="120dp"/);
    assert.equal(stable.adaptive.source, stable.threshold.source);
    assert.equal(stable.repositories.kind, "declaration");
    assert.equal(stable.core.kind, "declaration");
    assert.equal(stable.bridge.kind, "declaration");
    assert.equal(stable.espresso.kind, "declaration");
    assert.match(stable.espresso.source, /androidTestImplementation/);
    assert.equal(stable.composable.kind, "fragment");
    assert.equal(stable.compose_test.kind, "command");
    assert.equal(stable.fixed_kotlin.kind, "fragment");
    assert.equal(stable.kotlin_activity.kind, "example");

    assert.equal(next.adaptive.kind, "example");
    assert.match(next.adaptive.source, /parchment_minLaneSize="120dp"/);
    assert.equal(next.adaptive.source, next.threshold.source);
    assert.equal(next.next_grid_kotlin.kind, "example");
    assert.equal(next.next_grid_java.kind, "example");
    assert.equal(next.next_pattern_kotlin.kind, "example");
    assert.equal(next.next_pattern_java.kind, "example");
    assert.equal(meta.stable.version, versions.stable.version);
    assert.equal(meta.stable.ref, versions.stable.version);
    assert.equal(meta.next.ref, versions.next.commit);
    assert.equal(meta.next.version, versions.next.localVersion);
    assert.deepEqual(meta.artifacts, versions.artifacts);

    assert.equal(next.stage.kind, "command");
    assert.ok(next.stage.source.includes(`-PVERSION_NAME=${meta.next.version}`));
    assert.match(
        next.stage.source,
        /:library:publishToMavenLocal :recyclerview:publishToMavenLocal/,
    );
    assert.equal(next.espresso.kind, "declaration");
    assert.match(next.espresso.source, /androidTestImplementation/);
    assert.equal(next.composable.kind, "fragment");
    assert.equal(next.compose_test.kind, "command");
    assert.equal(Object.values(next).filter(({ kind }) => kind === "command").length, 16);
    assert.deepEqual(next.mosaic_schedule, {
        path: "next/guides/compose/",
        kind: "command",
        ...scheduleCommand,
    });
    assert.ok(!Object.hasOwn(stable, "mosaic_schedule"));
    assert.deepEqual(next.compose_showcase, {
        path: "next/guides/compose/",
        kind: "command",
        ...showcaseCommand,
    });
    assert.ok(!Object.hasOwn(stable, "compose_showcase"));
    assert.ok(!Object.hasOwn(next, "compose_starter"));
    assert.deepEqual(next.carousel_host, {
        path: "next/guides/compose/",
        kind: "command",
        ...carouselHostCommand,
    });
    assert.ok(!Object.hasOwn(stable, "carousel_host"));
    assert.deepEqual(next.compose_native_assemble, {
        path: "next/guides/compose-native/",
        kind: "command",
        ...composeNativeAssembleCommand,
    });
    assert.deepEqual(next.verify_compose_native, {
        path: "next/guides/compose-native/",
        kind: "command",
        ...verifyComposeNativeCommand,
    });
    assert.deepEqual(next.compose_native_metrics, {
        path: "next/guides/compose-native/",
        kind: "command",
        ...composeNativeMetricsCommand,
    });
    assert.deepEqual(next.coroutines_assemble, {
        path: "next/guides/coroutines/",
        kind: "command",
        language: "sh",
        source: "./gradlew -p examples/compose :parchment-coroutines:assembleRelease",
    });
    for (const [id, name] of [
        ["compose_native_pattern", "PrintMosaic"],
        ["compose_native_rows", "PrintIndex"],
        ["compose_native_chapters", "Chapters"],
        ["compose_native_tv", "VideoShelf"],
        ["coroutines_viewport", "watchViewport"],
        ["coroutines_lifecycle", "watchSelection"],
        ["coroutines_scroll", "centerPhoto"],
        ["coroutines_adapter", "publishRows"],
        ["coroutines_working_range", "rangeTelemetry"],
        ["coroutines_playback", "watchPlayback"],
    ]) {
        assert.equal(next[id].kind, "example", id);
        assert.equal(next[id].language, "kotlin", id);
        const guide = id.startsWith("compose_native_") ? "compose-native" : "coroutines";
        assert.equal(next[id].path, "next/guides/" + guide + "/", id);
        assert.ok(next[id].source.startsWith("import "), id);
        assert.ok(next[id].source.includes(name + "("), id);
        assert.ok(!Object.hasOwn(stable, id), id);
    }
    for (const id of [
        "carousel_autoplay",
        "spatial_motion",
        "card_deck",
        "crop_parallax",
        "fold_hinge",
        "tv_ten_foot",
        "accordion",
        "collapsing_chrome",
        "haptic_detents",
        "drag_range_select",
        "pinch_zoom",
        "prepend_anchor",
        "playback_focus",
    ]) {
        assert.equal(next[id].kind, "fragment", id);
        assert.equal(next[id].language, "java", id);
        assert.ok(!Object.hasOwn(stable, id), id);
    }
});

test("the checkout keeps preview commands separate from the original shelf and device test", () => {
    const shelf = checkout.find((guide) => guide.id === "compose");
    assert.equal(shelf.title, "Use Kotlin and Compose");
    assert.deepEqual(shelf.snippets[0], {
        language: "sh",
        source: "python3 -B scripts/verify_compose_consumer.py",
    });
    assert.deepEqual(shelf.snippets[1], showcaseCommand);
    assert.deepEqual(shelf.snippets[2], carouselHostCommand);
    assert.deepEqual(shelf.snippets[3], {
        language: "sh",
        source:
            "adb shell am instrument -w -e class mobi.parchment.compose.ScrolledMasonryTest \\\n" +
            "  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner",
    });
    assert.deepEqual(shelf.snippets[4], scheduleCommand);
    assert.deepEqual(
        shelf.snippets.slice(5),
        guides.find((page) => page.path === "guides/compose/").snippets,
    );
    assert.doesNotMatch(
        shelf.html,
        /Run the gallery|Repeating groups in a lazy list|adb install .*androidTest/,
    );
    assert.doesNotMatch(
        shelf.html,
        /launch-the-kotlin-shelf|StarterActivity|:starter:assembleDebug/,
    );
    assert.ok(shelf.html.includes(`href="${repo}/tree/HEAD/examples/compose#run-the-gallery"`));
    assert.ok(
        shelf.html.includes(
            `href="${repo}/blob/HEAD/examples/compose/showcase/src/main/java/mobi/parchment/showcase/ShowcaseActivity.java"`,
        ),
    );
    assert.ok(
        shelf.html.includes(
            `href="${repo}/blob/HEAD/compose/src/main/java/mobi/parchment/compose/ParchmentShelf.kt"`,
        ),
    );
    const rows = checkout.find((guide) => guide.id === "row-resources");
    assert.ok(rows.html.includes('href="/next/guides/compose/"'));
    assert.ok(
        rows.html.includes(
            `href="${repo}/tree/HEAD/examples/compose#compose-content-in-a-recycled-row"`,
        ),
    );
    assert.throws(
        () => guideLink("../examples/compose/README.md#missing", "docs/USAGE.md", "HEAD"),
        /README section/,
    );
});

for (const [prefix, ref, setup] of [
    ["", stable, "add-the-dependency"],
    ["next/", nextRef, "test-a-feature-from-your-own-app"],
]) {
    test(`${ref} keeps View and Compose choices on the selected track`, () => {
        const guide = (id) => guides.find((page) => page.path === `${prefix}guides/${id}/`).html;
        const start = guide("start");
        const compose = guide("compose");
        assert.ok(start.includes(`href="/${prefix}guides/compose/"`));
        assert.ok(compose.includes(`href="/${prefix}guides/start/#${setup}"`));
        assert.ok(start.includes(`id="${setup}"`));
        assert.ok(compose.includes(`href="/${prefix}guides/grid/#kotlin"`));
        assert.ok(guide("grid").includes('id="kotlin"'));
        assert.ok(compose.includes(`href="/${prefix}guides/bridge/"`));
        const sample = pages.find((page) => page.path === `${prefix}samples/compose-shelves/`);
        assert.ok(sample.source.startsWith(`${repo}/blob/${ref}/`));
        assert.ok(compose.includes(`href="${sample.source}"`));
        const shelfTest = "src/androidTest/java/mobi/parchment/compose/StatefulShelfTest.kt";
        assert.ok(compose.includes(`href="${repo}/blob/${ref}/examples/compose/${shelfTest}"`));
        const text = compose.replace(/<[^>]*>/g, "");
        assert.ok(text.includes(`Parchment ${stable} has no published Compose artifact`));
        if (prefix) {
            assert.match(text, /Native Compose.*internal/);
            assert.ok(text.includes(`pinned ${versions.next.label} checkout`));
        } else {
            assert.match(text, /ParchmentShelf.*example code/);
            assert.doesNotMatch(text, /Native Compose|pinned .* checkout/);
            assert.ok(!compose.includes(nextRef));
        }
        // Only the local BOM example may name a companion coordinate.
        const companions = /mobi\.parchment:parchment-(?:compose|coroutines|paging)[\w.:-]*/g;
        assert.deepEqual(
            start.match(companions) || [],
            prefix ? [versions.artifacts.group + ":parchment-compose-native"] : [],
        );
        if (prefix)
            assert.ok(
                start.includes(
                    versions.artifacts.group + ":parchment-bom:" + versions.next.localVersion,
                ),
            );
        assert.doesNotMatch(compose, /mobi\.parchment:parchment-(compose|coroutines|paging)/);
    });
}

test("Next opens the hosts, native gallery, coroutine recipes and Paging test at the preview revision", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    for (const [path, label] of [
        ["compose", "eight AndroidView hosts"],
        ["examples/compose#run-the-gallery", "run the internal comparison gallery"],
        ["checks/paging", "optional Paging test"],
    ]) {
        const link = `href="${repo}/tree/${nextRef}/${path}"`;
        assert.ok(preview.includes(`<a ${link}>${label}</a>`), link);
        assert.ok(!published.includes(link), link);
    }
    for (const [path, label] of [
        ["/next/guides/compose-native/", "Parchment Native Compose"],
        ["/next/guides/coroutines/", "Collect <code>viewportStates</code> or wait for a scroll"],
        ["/next/guides/coroutines/", "Coroutines guide"],
    ]) {
        const link = `href="${path}"`;
        assert.ok(preview.includes(`<a ${link}>${label}</a>`), `${path} -> ${label}`);
        assert.ok(!published.includes(link), path);
    }
    assert.ok(!preview.includes(`href="${repo}"`));
    assert.match(preview, /awaitSmoothScrollToPosition/);
    assert.doesNotMatch(published, /Native Compose|internal mosaic|main branch|\/next\//);
    const stableSources = [
        ...published.matchAll(/href="(https:\/\/github.com\/TinkerNorth\/parchment[^"]*)"/g),
    ];
    assert.ok(stableSources.length >= 2);
    for (const [, url] of stableSources) assert.ok(url.startsWith(`${repo}/blob/${stable}/`), url);
});

test("Next Jetpack and Paging links resolve to local sections with the pinned setup and fixtures", () => {
    const page = (id) => guides.find(({ path }) => path === "next/guides/" + id + "/").html;
    const setup = "/next/guides/start/#try-the-preview-in-another-app";
    const paging = "/next/guides/compose/#";
    const native = page("compose-native");
    const coroutines = page("coroutines");
    for (const source of [native, coroutines]) {
        assert.ok(source.includes('href="' + setup + '"'));
        assert.doesNotMatch(source, /\/docs\/guides\/[^"]+\.md/);
    }
    assert.ok(coroutines.includes('href="' + paging + 'paging-3"'));
    assert.ok(native.includes('href="' + paging + 'native-compose"'));
    for (const [doc, anchor, expected] of [
        ["jetpack", "try-the-preview-in-another-app", setup],
        ["jetpack", "move-a-screen-in-stages", paging + "move-a-screen-in-stages"],
        ["paging3", "android-view", paging + "android-view"],
        ["paging3", "adapter-hosted-in-compose", paging + "adapter-hosted-in-compose"],
        ["paging3", "native-compose", paging + "native-compose"],
        [
            "paging3",
            "check-updates-and-scroll-position",
            paging + "check-updates-and-scroll-position",
        ],
    ]) {
        const link = (fragment) =>
            guideLink(
                "../docs/guides/" + doc + ".md#" + fragment,
                "compose-native/README.md",
                nextRef,
            );
        assert.equal(link(anchor), expected);
        assert.ok(page(expected === setup ? "start" : "compose").includes('id="' + anchor + '"'));
        assert.throws(() => link("unknown"), /section/);
    }
    for (const file of [
        "ParchmentPagingPresenter",
        "PhotoRows",
        "Gallery",
        "ComposeNativeLazyPagingItemsTest",
    ]) {
        const path = "/checks/paging/src/test/java/test/parchment/paging/" + file + ".kt";
        assert.ok(page("compose").includes(repo + "/blob/" + nextRef + path), file);
    }
    const { stable, next } = classify(guides);
    const source = execFileSync("git", ["show", nextRef + ":docs/guides/jetpack.md"], {
        encoding: "utf8",
    });
    assert.equal(next.jetpack_stage.kind, "command");
    assert.equal(next.jetpack_stage.path, "next/guides/start/");
    assert.equal(next.jetpack_stage.source, source.split("```sh\n")[1].split("\n```")[0]);
    assert.ok(!Object.hasOwn(stable, "jetpack_stage"));
});

test("Next lists the six isolated builds against the pinned Kotlin and Android toolchains", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const catalog = (root) =>
        execFileSync("git", ["show", `${nextRef}:${root}gradle/libs.versions.toml`], {
            encoding: "utf8",
        });
    const core = catalog("");
    // Older pins use a separate example catalog. The consolidated catalog
    // supplies all three values after the Gradle migration.
    const example = /^kotlin = /m.test(core) ? core : catalog("examples/compose/");
    const [, agp] = core.match(/^agp = "([\d.]+)"$/m);
    const [, kotlin] = example.match(/^kotlin = "([\d.]+)"$/m);
    const [, stdlib] = example.match(/^coroutinesStdlib = "([\d.]+)"$/m);
    const rows = [...preview.matchAll(/<tr>([\s\S]*?)<\/tr>/g)].map(([, row]) =>
        [...row.matchAll(/<t[dh]>(.*?)<\/t[dh]>/g)].map(([, value]) => value),
    );
    assert.deepEqual(rows, [
        ["Library", "Kotlin setup", "Compile SDK", "Minimum API"],
        ["Compose", `Compose plugin ${kotlin}`, "37.1", "24"],
        ["Coroutines", `Built into AGP ${agp}`, "37.0", "21"],
        ["Coroutines", `Kotlin plugin ${kotlin}`, "37.0", "21"],
    ]);
    assert.ok(preview.includes(`standard library ${stdlib}`));
    assert.match(preview, /Gradle module metadata.*Maven POMs/);
    assert.match(preview, /six Android library builds/);
    assert.match(preview, /python3 -B scripts\/verify_compose_consumer\.py/);
    const setup = guides.find((page) => page.path === "next/guides/start/").html;
    assert.match(setup, /without a device.*stop after <code>git checkout --detach<\/code>/);
    assert.ok(setup.includes('href="/next/guides/compose/#check-the-kotlin-libraries"'));
    assert.ok(preview.includes('id="check-the-kotlin-libraries"'));
    assert.doesNotMatch(
        published,
        /verify_compose_consumer|Kotlin setup|six Android library builds/,
    );
    assert.doesNotMatch(preview, /0\.0\.0-compose-test/);
    assert.ok(
        preview.includes(
            `href="${repo}/tree/${nextRef}/compose#verify-the-private-android-consumer"`,
        ),
    );
    assert.ok(preview.includes('href="/next/guides/coroutines/#compile-a-plain-android-consumer"'));
    assert.ok(
        preview.includes(
            'href="/next/guides/compose-native/#verification-and-compose-stability-metrics"',
        ),
    );
    for (const path of ["compose", "compose-native", "coroutines"]) {
        assert.throws(
            () =>
                guideLink(`../../${path}/README.md#missing`, "examples/compose/README.md", nextRef),
            /README section/,
        );
    }
});

test("Next launches the pinned Compose Showcase before the gallery exercises", () => {
    const anchor = "run-the-compose-showcase";
    const start = guides.find((page) => page.path === "next/guides/start/").html;
    assert.ok(start.includes(`href="/next/guides/compose/#${anchor}"`));
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const [section, following] = preview
        .split(`<h2 id="${anchor}">Run the Compose Showcase</h2>`)[1]
        .split("<h2");
    assert.match(following, /^ id="use-an-android-carousel-in-compose"/);
    const showcase = `${repo}/blob/${nextRef}/examples/compose/showcase`;
    const sources = "src/main/java/mobi/parchment/showcase";
    const tree = execFileSync(
        "git",
        [
            "ls-tree",
            "-r",
            "--full-tree",
            "--name-only",
            nextRef,
            `examples/compose/showcase/${sources}`,
        ],
        { encoding: "utf8" },
    ).split("\n");
    const activities = tree.filter((path) => /\/ShowcaseActivity\.(?:java|kt)$/.test(path));
    const homes = tree.filter((path) => path.endsWith("/CoastalHomeScreen.kt"));
    assert.equal(activities.length, 1);
    assert.equal(homes.length, 1);
    for (const link of [
        "/next/guides/start/#run-the-matching-app",
        `${repo}/tree/${nextRef}/examples/compose#run-the-showcase`,
        `${repo}/tree/${nextRef}/examples/compose/showcase`,
        `${showcase}/build.gradle.kts`,
        `${repo}/blob/${nextRef}/${activities[0]}`,
        `${repo}/blob/${nextRef}/${homes[0]}`,
        `${showcase}/src/androidTest/java/mobi/parchment/showcase/ShowcaseScreensTest.kt`,
        `${showcase}/src/androidTest/java/mobi/parchment/showcase/ShowcaseEditorialParityTest.kt`,
        `${repo}/tree/${nextRef}/compose`,
        "/next/guides/compose-native/",
    ]) {
        assert.ok(section.includes(`href="${link}"`), link);
    }
    const readme = execFileSync("git", ["show", `${nextRef}:examples/compose/README.md`], {
        encoding: "utf8",
    });
    const launch = readme.split(/^## /m).find((part) => part.startsWith("Run the showcase\n"));
    assert.ok(launch?.includes("```sh\n" + showcaseCommand.source + "\n```"));
    assert.ok(section.includes(`<code>${showcaseCommand.source}</code>`));
    const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    assert.match(text, /JDK 21.*Android SDK platforms 37 and 37\.1.*adb.*API 24/);
    assert.match(
        text,
        /Nord Coastal.*G1–G6.*Custom Studio.*CoverFlow.*Card Deck.*engine switcher.*:parchment-compose-native.*:parchment-compose.*Compose Foundation/,
    );
    assert.match(
        text,
        /:parchment-compose-native.*:showcase:assembleRelease.*:showcase:compileReleaseKotlin.*-PparchmentComposeMetrics=true.*check_compose_metrics\.py.*:showcase:connectedDebugAndroidTest/,
    );
    for (const path of ["guides/start/", "guides/compose/"]) {
        const published = guides.find((page) => page.path === path).html;
        assert.doesNotMatch(
            published,
            /run-the-compose-showcase|ShowcaseActivity|:showcase:assembleDebug|launch-the-kotlin-shelf|StarterActivity|:starter:assembleDebug|compose-starter/,
        );
    }
});

test("Next publishes dedicated Parchment Native Compose and Coroutines guides", () => {
    assert.equal(
        guides.find((page) => page.path === "guides/compose-native/"),
        undefined,
    );
    assert.equal(
        guides.find((page) => page.path === "guides/coroutines/"),
        undefined,
    );

    const composeNative = guides.find((page) => page.path === "next/guides/compose-native/");
    assert.ok(composeNative, "Missing /next/guides/compose-native/");
    assert.equal(composeNative.title, "Parchment Native Compose");
    assert.equal(composeNative.snippets.length, 7);
    assert.ok(composeNative.html.includes('id="verification-and-compose-stability-metrics"'));
    const nativeText = composeNative.html.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    for (const token of [
        "LazyParchmentList",
        "LazyParchmentPattern",
        "LazyParchmentCardDeck",
        "ParchmentParallaxStage",
        "rememberParchmentState",
        "verify_compose_native_consumer.py",
        "check_compose_metrics.py",
    ]) {
        assert.ok(nativeText.includes(token), `compose-native missing ${token}`);
    }

    const coroutinesGuide = guides.find((page) => page.path === "next/guides/coroutines/");
    assert.ok(coroutinesGuide, "Missing /next/guides/coroutines/");
    assert.equal(coroutinesGuide.title, "Coroutines for Parchment Views");
    assert.equal(coroutinesGuide.snippets.length, 7);
    assert.ok(coroutinesGuide.html.includes('id="compile-a-plain-android-consumer"'));
    const coroutinesText = coroutinesGuide.html.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    for (const token of [
        "viewportStates",
        "awaitSmoothScrollToPosition",
        "awaitSmoothScrollToItemId",
        "submitListAndAwait",
        "checkedItemIds",
        "workingRangeEvents",
        "workingRangeSnapshots",
        "observeUpcomingMedia",
        "ShelfStateStore",
    ]) {
        assert.ok(coroutinesText.includes(token), `coroutines missing ${token}`);
    }
});

test("Next locates the gallery controls in narrow and short windows", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const link = `${repo}/tree/${nextRef}/examples/compose#compare-the-same-prints`;
    assert.ok(preview.includes(`<a href="${link}">compare the same prints</a>`), link);
    const text = preview.replace(/<[^>]*>/g, "");
    assert.match(text, /narrow window.*5 prints.*below.*Views and Compose/);
    assert.match(text, /short window.*scroll the controls.*without moving the prints/);
    assert.doesNotMatch(published, /#compare-the-same-prints|5 prints|scroll the controls/);
});

function assertGalleryScreen(section, screen, digest) {
    const image = section.match(/<img [^>]+>/g);
    assert.equal(image?.length, 1);
    assert.ok(image[0].includes(`src="/${screen}"`));
    for (const attr of ['width="904"', 'height="1400"', 'loading="lazy"']) {
        assert.ok(image[0].includes(attr), attr);
    }
    const bytes = readFileSync(join(dist, screen));
    assert.equal(createHash("sha256").update(bytes).digest("hex"), digest);
}

test("Next carousel guide and recipe distinguish the shader preference from active masking", () => {
    const guide = guides.find((page) => page.path === "next/guides/m3-carousel/");
    const setup = guide.html.split("<pre")[0].replace(/<[^>]*>/g, "");
    const recipe = recipeFor("carousel-m3", "coastal-carousel", nextRef, true);
    for (const copy of [setup, recipe.check]) {
        assert.match(copy, /AGSL/);
        assert.match(copy, /API 33/);
        assert.match(copy, /positive .*radius/i);
        assert.match(copy, /hardware acceleration/);
        assert.match(copy, /software layer.*ancestor/i);
        assert.match(copy, /shader compilation/i);
        assert.match(copy, /outlines.*TVs.*low-RAM.*thermal throttling/i);
        assert.match(copy, /setHardwareShaderMaskingEnabled/);
        assert.match(copy, /isHardwareShaderMaskingActive\(\)/);
        assert.match(copy, /path clipping/);
    }
});

test("Next links the Android carousel host and its checks before the Compose keyboard exercise", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const local = checkout.find((guide) => guide.id === "compose").html;
    const heading =
        '<h2 id="use-an-android-carousel-in-compose">Use an Android carousel in Compose</h2>';
    const afterHeading = preview.split(heading);
    assert.equal(afterHeading.length, 2, heading);
    const [section, following] = afterHeading[1].split("<h2");
    assert.match(following, /^ id="try-the-carousel-with-a-keyboard"/);
    const gallery = `${repo}/blob/${nextRef}/examples/compose/src/androidTest/java/mobi/parchment/compose`;
    for (const link of [
        `${repo}/tree/${nextRef}/examples/compose#run-the-gallery`,
        `${repo}/tree/${nextRef}/compose#masked-carousels`,
        `${repo}/tree/${nextRef}/compose#controllers-item-callbacks-and-prefetch`,
        `${gallery}/GalleryActivity.kt`,
        `${gallery}/CarouselHostTest.kt`,
        "/next/guides/row-resources/",
    ]) {
        assert.ok(section.includes(`href="${link}"`), link);
        assert.ok(local.includes(`href="${link.replace(nextRef, "HEAD")}"`), link);
        assert.ok(!published.includes(link), link);
    }
    const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    assert.match(text, /Masked carousel.*Views/);
    assert.match(text, /(?:RTL|right-to-left).*\bleft\b/i);
    assert.match(text, /ParchmentCarousel/);
    assert.match(text, /CarouselStyle/);
    assert.match(text, /rememberShelfStateStore/);
    assert.match(text, /onRowUnbound.*onRowReleased/);
    assert.match(text, /SharedRowPoolProvider/);
    assert.match(
        text,
        /controller\.prefetchConfig.*ParchmentHostPrefetchConfig\(itemPrefetchCount = 1\)/,
    );
    assert.match(text, /null.*ParchmentHostPrefetchConfig\.Disabled/);
    assert.doesNotMatch(text, /\bParchmentPrefetchConfig\b/);
    const native = guides.find((page) => page.path === "next/guides/compose-native/");
    assert.match(native.html, /ParchmentPrefetchConfig\(lookaheadCount = 2/);
    assert.doesNotMatch(text, /The Compose host has no prefetch setting/);
    assert.match(text, /HERO.*MULTI_BROWSE/);
    assert.match(text, /96 px.*64 px.*32 px.*36 px.*24 px/);
    assert.ok(section.includes(`<code>${carouselHostCommand.source}</code>`));
    assert.match(text, /OK \(3 tests\)/);
    assert.doesNotMatch(
        published,
        /use-an-android-carousel-in-compose|ParchmentCarousel|CarouselStyle|CarouselHostTest/,
    );
});

test("Next pairs the carousel keyboard exercise with the captured fifth print", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const anchor = "try-the-carousel-with-a-keyboard";
    const section = preview.split(`<h2 id="${anchor}">`)[1]?.split("<h2")[0];
    assert.ok(section, anchor);
    assert.ok(section.includes(`${repo}/tree/${nextRef}/examples/compose#a-native-carousel-frame`));
    assert.ok(section.includes(`${repo}/tree/${nextRef}/examples/compose#compare-the-same-prints`));
    const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    assert.match(text, /Masked carousel.*Compose.*5 prints.*Tab.*Print 01/);
    assert.match(text, /double text size.*layout picker.*full name beside the arrow.*320 dp/);
    assert.match(text, /Right four times.*Print 05.*Left four times.*right-to-left/);
    assert.match(text, /320 dp strip.*API 35 phone emulator.*normal text size.*slice of Print 04/);
    assert.doesNotMatch(text, /Use a phone for this exercise/);
    assert.match(text, /ScrollToIndex.*4.*Print 05.*0.*Print 01/);
    assertGalleryScreen(
        section,
        "screens/compose-carousel-focus.png",
        "89b3701e0fdc594a5f2f22c0f7d8bb66da4c1ff5f464a172ed372d7b17e7af73",
    );
    assert.doesNotMatch(
        published,
        /try-the-carousel-with-a-keyboard|compose-carousel-focus|ScrollToIndex/,
    );
});

test("Next separates Android TV gallery checks from phone system bar coverage", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const local = checkout.find((guide) => guide.id === "compose").html;
    const anchor = "check-the-gallery-on-android-tv";
    const section = preview.split(`<h2 id="${anchor}">`)[1]?.split("<h2")[0];
    assert.ok(section, anchor);
    assert.ok(section.includes('href="/next/guides/compose/#try-the-carousel-with-a-keyboard"'));
    for (const name of ["GalleryComparisonTest", "NestedVerticalListTest"]) {
        const file = `examples/compose/src/androidTest/java/mobi/parchment/compose/${name}.kt`;
        assert.ok(section.includes(`href="${repo}/blob/${nextRef}/${file}"`), file);
        assert.ok(local.includes(`href="${repo}/blob/HEAD/${file}"`), file);
    }
    const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    assert.match(text, /API 36.*double text size.*D-pad.*Print 02.*full width.*right-to-left/);
    assert.match(
        text,
        /four full prints.*preview.*scrollToPosition\(4\).*ScrollToIndex.*Print 05.*0.*Print 01/,
    );
    assert.match(text, /Horizontal shelf.*5 prints.*center.*Print 01.*left/);
    assert.match(
        text,
        /wide TV.*Print 02.*already be fully visible.*320 dp strip.*D-pad.*Views.*Compose.*both reading directions/,
    );
    assert.match(text, /hide and restore the status bar.*phone.*API 28 and 35/);
    assert.match(text, /API 36 TV emulator.*no status bar.*37 px.*top padding/);
    assert.match(text, /same row selected.*17 px.*first visible row.*drag.*48 px.*144 px/);
    assert.match(text, /remote.*screen reader.*physical TV/);
    assert.doesNotMatch(
        published,
        /check-the-gallery-on-android-tv|GalleryComparisonTest|NestedVerticalListTest/,
    );
});

test("Next compares masonry at a fixed column and a signed edge in both directions", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const local = checkout.find((guide) => guide.id === "compose").html;
    const anchor = "compare-masonry-after-scrolling";
    const section = preview.split(`<h2 id="${anchor}">`)[1]?.split("<h2")[0];
    assert.ok(section, anchor);
    const gallery = `${repo}/tree/${nextRef}/examples/compose`;
    for (const link of [
        `${gallery}#open-the-masonry-comparison`,
        `${repo}/blob/${nextRef}/examples/compose/src/androidTest/java/mobi/parchment/compose/GalleryLaunchTest.kt`,
        `${gallery}#compare-scrolled-masonry`,
        `${gallery}#scroll-masonry-with-android-accessibility-actions`,
        `${repo}/blob/${nextRef}/examples/compose/src/androidTest/java/mobi/parchment/compose/MasonryAccessibilityTest.kt`,
        `${gallery}#resize-a-masonry-window`,
    ]) {
        assert.ok(section.includes(`href="${link}"`), link);
        assert.ok(local.includes(`href="${link.replace(nextRef, "HEAD")}"`), link);
    }
    const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    assert.match(
        text,
        /test APK.*-S.*stop the app.*--es scene masonry-compose.*Compose.*--es scene masonry-views.*Views/,
    );
    assert.ok(
        text.includes("-a android.intent.action.VIEW -d parchment://gallery/masonry-compose"),
    );
    assert.match(
        text,
        /URI.*Pattern grid.*Views.*both ways.*Rotate.*layout.*renderer.*5 prints.*choices/,
    );
    assert.match(text, /both forms.*teal.*Print 01/);
    assert.match(text, /Masonry grid.*Print 01.*left.*RTL/);
    assert.match(text, /17 pixels.*Print 33.*13 pixels/);
    assert.match(text, /OK \(3 tests\)/);
    assert.match(
        text,
        /four Android accessibility service checks in MasonryAccessibilityTest\.kt for Views and Compose in both reading directions/,
    );
    assert.match(
        text,
        /forward.*Print 05 beside Print 04.*back.*Print 01 and Print 02.*one visible Android caption node covering its print’s center.*Print 48.*forward action is unavailable/,
    );
    assert.match(text, /spoken labels and focus order separately with a screen reader/);
    assert.match(
        text,
        /masonry resize checks.*Print 33.*13 pixels.*one pixel.*second column.*Views and Compose.*same crop/,
    );
    assertGalleryScreen(
        section,
        "screens/compose-masonry.png",
        "00c8a84424260810f922549070906796920e5b9c49251239aad48ad21cb42629",
    );
    assert.doesNotMatch(
        published,
        /compare-masonry-after-scrolling|compose-masonry|ScrolledMasonryTest|MasonryAccessibilityTest|scroll-masonry-with-android-accessibility-actions/,
    );
    assert.doesNotMatch(published, /resize-a-masonry-window|masonry resize checks/);
    assert.doesNotMatch(published, /masonry-compose|masonry-views|GalleryLaunchTest/);
});

test("Next compares the last justified row at both reading edges", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const local = checkout.find((guide) => guide.id === "compose").html;
    const section = preview.split('<h2 id="scroll-justified-rows">')[1]?.split("<h2")[0];
    assert.ok(section, "Scroll justified rows");
    const path =
        "examples/compose/src/androidTest/java/mobi/parchment/compose/ScrolledJustifiedTest.kt";
    for (const link of [
        `${repo}/tree/${nextRef}/examples/compose#scroll-justified-rows`,
        `${repo}/blob/${nextRef}/${path}`,
    ]) {
        assert.ok(section.includes(`href="${link}"`), link);
        assert.ok(local.includes(`href="${link.replace(nextRef, "HEAD")}"`), link);
    }
    const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    assert.match(text, /Views and Compose.*both reading directions.*OK \(1 test\).*320 × 128 dp/);
    assert.match(text, /17 pixels.*back.*Print 33.*back 13 pixels.*Prints 32 and 33/);
    assert.match(text, /back one pixel.*Prints 29–31.*forward.*Prints 34–36/);
    assert.match(text, /inset artwork.*below.*12 more pixels.*Print 33/);
    assert.match(text, /Print 48.*alone.*left.*right.*RTL.*Print 01/);
    assert.doesNotMatch(published, /scroll-justified-rows|ScrolledJustifiedTest/);
});

test("Next shows how loading and empty snapshots affect a detached mosaic", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const local = checkout.find((guide) => guide.id === "compose").html;
    const anchor = "restore-a-mosaic-after-loading";
    const section = preview.split(`<h2 id="${anchor}">`)[1]?.split("<h2")[0];
    assert.ok(section, anchor);
    const grid = "mobi/parchment/widget/adapterview/gridpatternview";
    for (const link of [
        `${repo}/tree/${nextRef}/examples/compose#restoring-a-mosaic-anchor`,
        `${repo}/blob/${nextRef}/examples/compose/src/androidTest/java/${grid}/MosaicMutationTest.kt`,
    ]) {
        assert.ok(section.includes(`href="${link}"`), link);
        assert.ok(local.includes(`href="${link.replace(nextRef, "HEAD")}"`), link);
    }
    const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    assert.match(text, /keyed snapshot.*submit\(null\).*while tiles load.*empty snapshot/);
    assert.match(text, /13 px.*third tile.*Detach.*loading.*reordered.*same tile.*second.*13 px/);
    assert.match(text, /empty snapshot in place.*first tile.*new order.*at the top/);
    assert.doesNotMatch(published, /restore-a-mosaic-after-loading|MosaicMutationTest/);
});

test("Next separates sparse mosaic work, recording checks and physical results", () => {
    const preview = guides.find((page) => page.path === "next/guides/compose/").html;
    const published = guides.find((page) => page.path === "guides/compose/").html;
    const heading =
        '<h2 id="check-the-sparse-mosaic-workload">Check the sparse mosaic workload</h2>';
    const [before, after] = preview.split(heading);
    assert.ok(before.includes('id="compare-masonry-after-scrolling"'));
    const section = after?.split("<h2")[0];
    assert.ok(section, heading);
    const trial = `${repo}/tree/${nextRef}/checks/mosaic-trial`;
    const example = `${repo}/blob/${nextRef}/examples/compose/src`;
    const grid = "mobi/parchment/widget/adapterview/gridpatternview";
    for (const link of [
        "/next/guides/start/#run-the-matching-app",
        `${example}/mosaicTrial/kotlin/${grid}/SparseTiles.kt`,
        `${example}/mosaicTrial/kotlin/${grid}/SparseWorkload.kt`,
        `${example}/androidTest/java/${grid}/SparseMosaicTest.kt`,
        `${repo}/tree/${nextRef}/benchmark/results/release-suite`,
        `${trial}#build-and-inspect`,
        `${trial}#run-one-renderer`,
        `${trial}#check-the-window`,
        `${trial}#run-one-settled-work-trial`,
        `${trial}#check-one-experimental-settled-launch-offline`,
        `${trial}#plan-a-balanced-telemetry-session`,
        `${trial}#capture-a-scripted-navigation-pass`,
        `${trial}#check-the-process-across-launches`,
        `${trial}#check-a-continuous-recording`,
        `${trial}#check-the-launch-and-telemetry-delay`,
        `${repo}/blob/${nextRef}/scripts/check_mosaic_telemetry.py`,
        `${repo}/blob/${nextRef}/scripts/mosaic_pairs.py`,
    ]) {
        assert.ok(section.includes(`href="${link}"`), link);
    }
    const readme = execFileSync("git", ["show", `${nextRef}:checks/mosaic-trial/README.md`], {
        encoding: "utf8",
    });
    const recording = readme.split("## Check a continuous recording\n")[1]?.split("\n## ")[0];
    assert.ok(recording?.includes("[recording protocol](recording.md)"));
    const protocol = execFileSync("git", ["show", `${nextRef}:checks/mosaic-trial/recording.md`], {
        encoding: "utf8",
    });
    assert.match(protocol, /^## Freeze the inputs$/m);
    assert.match(readme, /--es navigation settled/);
    assert.match(readme, /shell input keyevent KEYCODE_F12/);
    assert.match(readme, /scripts\/check_mosaic_settled\.py/);
    assert.match(readme, /telemetry_runs/);
    assert.match(readme, /scripts\/mosaic_pairs\.py/);
    assert.match(readme, /validated_runs/);
    assert.match(readme, /summarize_paired_effects/);
    assert.ok(readme.includes("```sh\n" + scheduleCommand.source + "\n```"));
    assert.ok(section.includes(`<code>${scheduleCommand.source}</code>`));
    assert.throws(
        () =>
            guideLink(
                "../../checks/mosaic-trial/README.md#missing",
                "examples/compose/README.md",
                nextRef,
            ),
        /README section/,
    );
    const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
    assert.match(text, /262,144 tiles.*96 × 48.*64,037.*13 px/);
    assert.match(text, /View.*AndroidView.*groups.*64.*items.*one/);
    assert.match(text, /PixelCopy.*telemetry/);
    assert.match(text, /without a device.*git checkout --detach.*Python 3\.11/);
    assert.match(text, /96 rows.*64 measurements.*32 warm-up.*primers.*four cold.*four warm/);
    assert.match(text, /live capture harness.*checker runs offline/);
    assert.match(text, /freeze the inputs.*before the first launch.*API 35 log format.*user 0/);
    assert.match(text, /--processes.*launch command.*160 ms.*before the process snapshot/);
    assert.match(text, /missing frame reports.*Reject.*before arrival/);
    assert.match(text, /launch 34 because no frame report covered the return/);
    assert.match(text, /overlap startup.*drag and fling.*untested.*whole process/);
    assert.match(text, /settled work trial.*MosaicReady.*focus.*F12 once/);
    assert.match(
        text,
        /process identity and start time independently.*format only.*out of scheduled recordings/,
    );
    assert.match(
        text,
        /telemetry_runs in check_mosaic_telemetry\.py keeps all five validated callback timestamps separate from the outer setup and drain bounds/,
    );
    assert.match(
        text,
        /check_recording finishes with --processes.*validated UTC Recording.*mosaic_pairs\.py.*exclude them from measured blocks.*explicit caller margin.*format and synthetic fixtures only/,
    );
    assert.match(
        text,
        /Pixel 8.*RecyclerView.*API 35 emulator.*48 launches scheduled for 60 Hz passed.*34.*return/,
    );
    assert.match(
        text,
        /cannot confirm the display rate.*Pixel 8.*96-launch dual-rate 60 Hz and 120 Hz pilot passed.*multi-tier handset and 90 Hz panel confirmation remains open/,
    );
    assert.doesNotMatch(
        published,
        /check-the-sparse-mosaic-workload|mosaic-trial|mosaic_schedule|check_mosaic_telemetry|telemetry_runs|mosaic_pairs/,
    );
});

test("Next links each preflight and display step to the matching recording instructions", () => {
    const id = "check-the-sparse-mosaic-workload";
    for (const [items, ref] of [
        [guides.filter((page) => page.next), nextRef],
        [checkout, "HEAD"],
    ]) {
        const html = items.find((guide) => guide.id === "compose").html;
        const section = html.split(`id="${id}">`)[1]?.split("<h2")[0];
        assert.ok(section, ref);
        const protocol = execFileSync("git", ["show", `${ref}:checks/mosaic-trial/recording.md`], {
            encoding: "utf8",
        });
        for (const title of [
            "Check the assigned device before recording",
            "Check the preflight receipts offline",
            "Review display history separately",
        ]) {
            const anchor = title.toLowerCase().replaceAll(" ", "-");
            assert.ok(section.includes(`href="/next/guides/compose/#${anchor}"`), anchor);
            assert.ok(section.includes(`<h3 id="${anchor}">${title}</h3>`), title);
            assert.ok(protocol.includes(`\n## ${title}\n`), `${ref}: ${title}`);
        }
        const text = section.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
        assert.match(text, /API 35 emulator.*six preflight.*before opening the reader/);
        assert.match(
            text,
            /first process snapshot.*display, thermal and battery.*before the first begin marker/,
        );
        assert.match(
            text,
            /optional.*second digest.*before opening the reader.*--preflight-receipts.*--processes.*six receipts.*forced thermal status/,
        );
        assert.match(text, /Review display history separately.*sleep and wake.*slow frames/);
    }
});

test("Next links adapter packaging to the archive checks from its own revision", () => {
    const id = "adapter-updates-and-reuse";
    const anchor = "archive-checks-in-the-source-preview";
    for (const [items, ref] of [
        [guides.filter((page) => page.next), nextRef],
        [checkout, "HEAD"],
    ]) {
        const html = items.find((page) => page.id === id).html;
        assert.ok(html.includes(`href="/next/guides/${id}/#${anchor}">archive checks</a>`));
        assert.doesNotMatch(html, /COMPATIBILITY_MATRIX\.md/);
        const parts = html.split(`<h2 id="${anchor}">`);
        assert.equal(parts.length, 2);
        assert.match(parts[1], /baseline-prof\.txt.*lint\.jar.*proguard\.txt/s);
        for (const script of ["check_aar_extras.py", "check_maven_archives.py"])
            assert.ok(parts[1].includes(`href="${repo}/blob/${ref}/scripts/${script}"`), script);
        assert.doesNotMatch(parts[1], /manual accessibility protocol|Release promotion boundary/);
    }
    const published = guides.find((page) => page.path === `guides/${id}/`);
    assert.ok(!published.html.includes(anchor));
});

test("Next connects scrolling to selection before the first draw and after recreation", () => {
    const id = "pixel-movement-and-exact-offsets";
    const anchor = "select-a-row-before-the-first-draw";
    const restore = "restore-selection-after-recreation";
    const android =
        "library/src/androidTest/java/mobi/parchment/widget/adapterview/ImmediateRevealInstrumentedTest.java";
    for (const [items, ref] of [
        [guides.filter((page) => page.next), nextRef],
        [checkout, "HEAD"],
    ]) {
        const source = uniqueSource(ref, "library/src/test/", "ImmediateRevealTest.java");
        const html = (id) => items.find((page) => page.id === id).html;
        const scrolling = html("scrolling-programmatically");
        for (const link of [
            `/next/guides/${id}/#${anchor}`,
            `/next/guides/${id}/#${restore}`,
            `/next/guides/${id}/#selection-and-animated-scrolling`,
            "/next/guides/update-data/",
            `${repo}/blob/${ref}/${source}`,
        ]) {
            assert.ok(scrolling.includes(`href="${link}"`), link);
        }
        const section = (key) => html(id).split(`<h2 id="${key}">`)[1]?.split("<h2")[0];
        const text = (body) => body.replace(/<[^>]*>/g, "").replace(/\s+/g, " ");
        assert.match(
            text(section(anchor)),
            /setSelection\(12\).*position 13.*later selection takes priority/,
        );
        const restored = section(restore);
        assert.ok(restored.includes(`href="${repo}/blob/${ref}/${android}"`));
        assert.match(text(restored), /android:id.*1012.*position 13.*position 12.*1011/);
        assert.match(text(restored), /restored list waits for data.*stable ID.*position otherwise/);
        assert.match(
            text(restored),
            /list with stable IDs.*either lookup.*new selection takes priority.*scrollToPosition keeps the restored selection/,
        );
        assert.match(
            text(restored),
            /saved ID is missing.*saved position, clamped.*inside getCount\(\).*cancels that restore/,
        );
        assert.match(
            text(restored),
            /Without stable IDs, an adaptive grid or a grid with a span lookup saves an item position/,
        );
        assert.match(
            text(restored),
            /ordinary list without stable IDs saves only the first cell and its offset.*fixed grid.*restore the selection separately/,
        );
        assert.ok(restored.includes('href="/next/guides/saving-large-selections/"'));
        const animated = section("selection-and-animated-scrolling");
        assert.ok(animated.includes(`href="${repo}/blob/${ref}/${source}"`));
        assert.match(
            text(animated),
            /scrollToPositionWithOffset\(27, 39\).*setSelection\(40\).*position 1.*39 pixels.*REPLACED/,
        );
        const updates = text(html("update-data"));
        assert.match(
            updates,
            /snapshot of its observers for each edit, refresh or invalidation.*same instance is still registered/,
        );
        assert.match(
            updates,
            /both the removed observer and its replacement skip the current change, even if they compare equal/,
        );
        assert.match(updates, /After an edit or refresh, the replacement receives the next change/);
        assert.match(
            updates,
            /Invalidation calls onInvalidated\(\).*send no further changes from an invalidated adapter/,
        );
        assert.match(updates, /offscreen item.*range notification.*next layout/);
        assert.match(
            updates,
            /adapter\.unregisterDataSetObserver\(layout\).*IllegalStateException/,
        );
        assert.match(
            updates,
            /manager\.unregisterDataSetObserver\(layout\).*manager\.registerDataSetObserver\(layout\)/,
        );
    }
    for (const page of guides.filter((page) => !page.next)) {
        for (const marker of [anchor, restore, android])
            assert.ok(!page.html.includes(marker), page.path);
    }
});

test("guideLink rewrites verified subdirectory READMEs to GitHub trees and fails closed on broken paths", () => {
    assert.equal(
        guideLink("../layout-compiler/README.md", "docs/USAGE.md", stable),
        `${repo}/tree/${stable}/layout-compiler`,
    );
    assert.equal(
        guideLink("../adpf/README.md", "docs/USAGE.md", stable),
        `${repo}/tree/${stable}/adpf`,
    );
    assert.equal(
        guideLink("benchmark/results/phase-14-ab/README.md", "CHANGELOG.md", stable),
        `${repo}/tree/${stable}/benchmark/results/phase-14-ab`,
    );
    assert.equal(
        guideLink("../layout-compiler/README.md#usage", "docs/USAGE.md", nextRef),
        `${repo}/tree/${nextRef}/layout-compiler#usage`,
    );
    assert.equal(
        guideLink("benchmark/README.md#running", "CHANGELOG.md", stable),
        `${repo}/tree/${stable}/benchmark#running`,
    );

    // Site-rendered documentGuides take precedence over the GitHub tree fallback.
    assert.equal(
        guideLink(
            "../recyclerview/README.md#page-remote-data-with-placeholders",
            "docs/USAGE.md",
            stable,
        ),
        "/guides/bridge/#page-remote-data-with-placeholders",
    );
    assert.equal(
        guideLink("../examples/compose/README.md", "docs/USAGE.md", nextRef),
        "/next/guides/compose/",
    );

    // Root README stays a verified blob URL (not rewritten to a directory tree).
    assert.equal(
        guideLink("../README.md", "docs/USAGE.md", stable),
        `${repo}/blob/${stable}/README.md`,
    );

    // Missing README in an existing directory, malformed double slashes, and missing directories must throw.
    assert.throws(() => guideLink("../library/README.md", "docs/USAGE.md", stable));
    assert.throws(() => guideLink("../adpf//README.md", "docs/USAGE.md", stable));
    assert.throws(() => guideLink("../missing/README.md", "docs/USAGE.md", stable));
});

test("the selected revision determines whether the viewport guide needs both recipes", () => {
    const original = guides.find(
        (page) => page.path === "next/guides/independent-viewport-observers/",
    );
    const { snippets } = checkout.find((guide) => guide.id === original.id);
    const [kotlin, java] = snippets;
    const revise = (snippets, ref = "HEAD") =>
        classify(guides.map((page) => (page === original ? { ...page, ref, snippets } : page)));
    const updated = revise(snippets);
    assert.equal(Object.keys(updated.next).length, nextBlocksWithoutViewport + 2);
    assert.equal(updated.next.viewport_kotlin.source, kotlin.source);
    assert.equal(updated.next.viewport_java.source, java.source);
    assert.deepEqual(updated.stable, classify(guides).stable);
    assert.throws(() => revise([]), /coverage/);
    if (!original.snippets.length) assert.throws(() => revise(snippets, original.ref), /coverage/);
    assert.throws(() => revise([kotlin]), /coverage/);
    assert.throws(() => revise([java, kotlin]), /viewport_kotlin/);
    assert.throws(() => revise([kotlin, java, java]), /coverage/);
});
