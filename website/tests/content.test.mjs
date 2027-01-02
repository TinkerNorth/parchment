// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import childProcess from "node:child_process";
import { readFileSync, readdirSync } from "node:fs";
import { syncBuiltinESMExports } from "node:module";
import { test } from "node:test";
import { nextRef, repo, stable } from "../src/lib/paths.mjs";

test("import and Stable routes do not resolve the preview checkout", async (t) => {
    const calls = [];
    const run = childProcess.execFileSync;
    const spy = t.mock.method(childProcess, "execFileSync", (command, args, options) => {
        if (command === "git") {
            const call = args.join(" ");
            assert.ok(!call.includes(nextRef), "Preview Git read: " + call);
            calls.push(call);
        }
        return run(command, args, options);
    });
    syncBuiltinESMExports();
    t.after(() => {
        spy.mock.restore();
        syncBuiltinESMExports();
    });
    const { pagesFor, otherTrackPath } = await import("../src/lib/content.mjs");
    assert.deepEqual(calls, []);
    const stablePages = pagesFor("stable");
    assert.ok(stablePages.length > 150);
    for (const page of stablePages) {
        assert.equal(page.next, false);
        assert.ok(!JSON.stringify(page).includes(nextRef), page.path);
        if (page.kind !== "donate") assert.ok(otherTrackPath(page).startsWith("next/"));
    }
    assert.ok(calls.some((call) => call.includes(stable)));
    assert.equal(calls.length, new Set(calls).size, "cache repeated README and tree reads");
    const total = calls.length;
    assert.equal(pagesFor("stable"), stablePages);
    assert.throws(() => pagesFor("preview"), /Unknown track/);
    assert.equal(calls.length, total);
});

test("the version switch maps every route to its twin or the other index", async () => {
    const { allPages, otherTrackPath } = await import("../src/lib/content.mjs");
    const pages = allPages();
    assert.equal(new Set(pages.map((p) => p.path)).size, pages.length);
    for (const page of pages) {
        const candidates = pages.filter((p) => p.next !== page.next && p.kind === page.kind);
        const other = candidates.find((p) => p.id === page.id) ?? candidates.find((p) => !p.id);
        assert.equal(otherTrackPath(page), other?.path, page.path);
    }
});

test("paired sample links follow the atlas source layout at each pin", async () => {
    const { pairedSourcesFor } = await import("../src/lib/recipes.mjs");
    const { source } = await import("../src/lib/git-source.mjs");
    const base = "sample/src/main/java/mobi/parchment/";
    for (const ref of [stable, nextRef]) {
        const links = pairedSourcesFor("collectors-notes", ref);
        const atlas = ref === stable ? "" : "ui/feature/atlas/";
        const expected = [
            ["ParallaxGalleryActivity.java", /private void installNativeWalk\(/],
            [(ref === stable ? "" : "data/") + "AtlasWalk.java", /^    FIELD_CARDS\(/],
            [atlas + "AtlasAdapter.java", /public int getItemExtent\(/],
            [atlas + "FieldNotesPattern.java", /static void addTo\(/],
        ];
        assert.equal(links.length, expected.length);
        for (const [index, [file, symbol]] of expected.entries()) {
            const { href, name } = links[index];
            assert.equal(name, file.split("/").at(-1));
            const [url, line] = href.split("#L");
            assert.ok(url.endsWith("/blob/" + ref + "/" + base + file), href);
            assert.match(source(ref, base + file).split("\n")[Number(line) - 1], symbol);
        }
    }
});

test("only the Next TV recording links the sample home alongside the gallery preset", async () => {
    const { allPages } = await import("../src/lib/content.mjs");
    const { source } = await import("../src/lib/git-source.mjs");
    const pages = allPages();
    const homes = pages.filter((page) => page.tvHomeSource);
    assert.deepEqual(
        homes.map((page) => page.path),
        ["next/samples/coastal-shelves/"],
    );
    const [home] = homes;
    const base = "sample/src/main/java/mobi/parchment/";
    const file = base + "ui/feature/home/TvBrowseHome.java";
    assert.equal(home.tvHomeSource, `${repo}/blob/${nextRef}/${file}`);
    assert.match(source(nextRef, base + "MenuActivity.java"), /new TvBrowseHome\(/);
    assert.match(source(nextRef, file), /mHero\.show\(rail, item, true\)/);
    assert.match(home.source, /\/CoastalShelves\.java$/);
    assert.equal(home.demo.id, "tv-browse");
});

test("the TV recipe describes its single rail and leaves playback to the app", async () => {
    const { recipeFor } = await import("../src/lib/recipes.mjs");
    const recipe = recipeFor("tv-browse", "coastal-shelves", nextRef, true);
    assert.match(recipe.intro, /one horizontal rail/i);
    assert.match(recipe.intro, /empty playback callback/i);
    assert.match(recipe.check, /add more rails/i);
    assert.doesNotMatch(recipe.intro, /share detached views across rails|drive focus-aware hero/);
    assert.throws(
        () => recipeFor("tv-browse", "coastal-shelves", stable, false),
        /Preview-only motion recipe/,
    );
});

test("Stable Compose is release-only and preview uses the selected revision's Kotlin catalog", async () => {
    const { guides } = await import("../src/lib/content.mjs");
    const compose = (next, ref) => guides(next, ref).find((guide) => guide.id === "compose");
    const published = compose(false, stable);
    assert.doesNotMatch(
        published.html,
        /pinned Next checkout|main branch|internal mosaic|\/next\//,
    );
    assert.match(published.html, /AndroidView/);
    const checkout = compose(true, "HEAD");
    assert.match(checkout.html, /standard library 2\.2\.21/);
    assert.doesNotMatch(checkout.html, /standard library 2\.2\.10/);
});

test("Next stylesheet owns the twin, TV and gallery selectors at every breakpoint", () => {
    const shared = [
        readFileSync("src/styles/site.css", "utf8"),
        ...readdirSync("src/styles/site")
            .filter((file) => file.endsWith(".css"))
            .map((file) => readFileSync("src/styles/site/" + file, "utf8")),
    ].join("\n");
    const selectors = [
        ".try-twins",
        ".twin-",
        ".device-tv",
        ".gallery-screen",
        ".gallery-screen-tv",
    ];
    for (const selector of selectors) assert.ok(!shared.includes(selector), selector);
    const preview = readFileSync("src/styles/next-track.css", "utf8");
    for (const selector of selectors) assert.ok(preview.includes(selector), selector);
    for (const width of [980, 740, 540]) assert.ok(preview.includes(`max-width: ${width}px`));
});

test("only document headings and paragraphs take part in guide assembly", async () => {
    const { sections, editParagraphs } = await import("../src/lib/markdown.mjs");
    const fake = ["```md", "## Fake", "Marker text.", "```", "", "> ## Also fake"].join("\n");
    const body = fake + "\n\nMarker text.\nSecond line.";
    assert.deepEqual(sections("## Real\n\n" + body + "\n\n### Next\n", ["h2", "h3"]), [
        { title: "Real", body },
        { title: "Next", body: "" },
    ]);
    const edits = [["Marker", (paragraph) => "## New\n\n" + paragraph]];
    assert.equal(editParagraphs(body, edits), fake + "\n\n## New\n\nMarker text.\nSecond line.");
    for (const broken of [fake, body + "\n\nMarker again"]) {
        assert.throws(() => editParagraphs(broken, edits), /Expected one guide paragraph/);
    }
});

test("Compose source sections follow the launcher and home paths in the selected revision", async () => {
    const { composeFields } = await import("../src/lib/guide-catalog.mjs");
    const root = '[versions]\nagp = "9.5.3"';
    const kotlin = 'kotlin = "2.4.21"\ncoroutinesStdlib = "2.2.21"';
    for (const legacy of [false, true]) {
        const activity = legacy ? "ShowcaseActivity.kt" : "ShowcaseActivity.java";
        const home = (legacy ? "" : "ui/stages/home/") + "CoastalHomeScreen.kt";
        const showcase = `[Activity](${activity}) and [home](${home})`;
        const readme = "## Run the showcase\n" + showcase + "\n### Extra\nSkip me.";
        const values = composeFields(
            readme,
            legacy ? root : root + "\n" + kotlin,
            legacy ? kotlin : undefined,
        );
        assert.equal(values.showcase, showcase);
        assert.equal(values.coroutinesStdlib, "2.2.21");
        assert.equal(values.agp, "9.5.3");
        assert.equal(values.kotlin, "2.4.21");
        assert.throws(() => composeFields(readme, root), /Missing.*kotlin/);
        assert.throws(() => composeFields(readme + "\n" + readme, root, kotlin), /showcase/);
        assert.throws(() => composeFields("", root, kotlin), /showcase/);
    }
});

test("Stable templates cannot accidentally interpolate a source checkout", async () => {
    const { renderStableTutorial } = await import("../src/lib/tutorials.mjs");
    assert.equal(renderStableTutorial("Published {{stable}}"), "Published " + stable);
    for (const field of [
        "nextRef",
        "localVersion",
        "sampleCheckoutNext",
        "nextLabel",
        "showcase",
        "jetpack",
    ]) {
        assert.throws(() => renderStableTutorial("{{" + field + "}}"), /Unknown field/);
    }
});

test("drift validation covers every Compose partial without requiring a Git checkout", async () => {
    const { checkPartial } = await import("../src/lib/tutorials.mjs");
    const choices = readFileSync("src/content/next/compose-choices.md", "utf8");
    checkPartial(choices, "next", "compose-choices.md");
    assert.throws(
        () => checkPartial(choices + "\n{{wrong}}", "next", "compose-choices.md"),
        /Unknown field wrong/,
    );
    for (const key of ["showcase", "jetpack", "agp", "kotlin", "coroutinesStdlib", "nextLabel"]) {
        const incomplete = choices.replaceAll("{{" + key + "}}", "");
        assert.throws(
            () => checkPartial(incomplete, "next", "compose-choices.md"),
            new RegExp("Missing.*" + key),
        );
    }
    assert.throws(
        () => checkPartial("{{nextRef}}", "stable", "compose-choices.md"),
        /Unknown field nextRef/,
    );
    assert.throws(
        () => checkPartial("{{showcase}}", "next", "parts/selection.md"),
        /Unknown field showcase/,
    );
});
