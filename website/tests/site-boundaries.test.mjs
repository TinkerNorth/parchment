// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";

const read = (path) => readFileSync(new URL("../src/" + path, import.meta.url), "utf8");

test("the library selects one track and delegates the index, API and example bodies", () => {
    const source = read("components/Library.astro");
    assert.match(source, /pagesFor\(next \? "next" : "stable"\)/);
    for (const partial of ["LibraryIndex", "ApiReference", "SampleDetail"]) {
        assert.match(source, new RegExp("<" + partial + "\\b"));
        assert.doesNotMatch(
            read("components/library/" + partial + ".astro"),
            /allPages\(|<script\b/,
        );
    }
});

test("home and shared navigation keep track-specific presentation and browser controls separate", () => {
    const home = read("components/Home.astro");
    assert.match(home, /<HomeHero\b/);
    assert.match(home, /<GuidePaths\b/);
    assert.match(home, /next && <ShowcaseGallery\b/);
    assert.doesNotMatch(home, /assetsManifest|tv-browse-compose/);
    const startup = read("scripts/site.js");
    assert.doesNotMatch(startup, /addEventListener|createSearchIndex|video\.play\(/);
    for (const part of ["navigation", "search-dialog", "sample-films", "artwork-controls"]) {
        assert.ok(startup.includes("./site/" + part + ".js"));
    }
});
