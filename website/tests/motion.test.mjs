// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import test from "node:test";
import manifest from "../capture/manifest.json" with { type: "json" };
import catalog from "../src/data/demos.json" with { type: "json" };
import samples from "../src/data/samples.json" with { type: "json" };
import { demos, demosForTrack } from "../src/lib/motion.mjs";
import { slug } from "../src/lib/paths.mjs";

test("demo copy comes from the catalog and capture labels come from the matching clips", () => {
    assert.equal(catalog.length, manifest.clips.length);
    assert.equal(new Set(catalog.map((demo) => demo.id)).size, catalog.length);
    for (const [index, demo] of catalog.entries()) {
        for (const field of ["id", "label", "title", "description", "sample", "guide"]) {
            assert.match(demo[field], /\S/, `${demo.id} needs ${field}`);
        }
        if ("preview" in demo) assert.equal(typeof demo.preview, "boolean");
        assert.ok(!("captureKind" in demo || "captureLabel" in demo));
        const { id, sample, captureKind, captureLabel } = manifest.clips[index];
        assert.deepEqual([demo.id, demo.sample], [id, sample]);
        assert.deepEqual(demos[index], { ...demo, captureKind, captureLabel });
    }
});

test("stable shows released demos and Next leads with previews linked to its own samples", () => {
    const stable = demos.filter((demo) => !demo.preview);
    assert.deepEqual(demosForTrack(false), stable);
    assert.deepEqual(demosForTrack(true), [...demos.filter((demo) => demo.preview), ...stable]);
    for (const track of ["stable", "next"]) {
        const slugs = new Set(samples[track].map(({ title }) => slug(title)));
        for (const demo of demosForTrack(track === "next")) {
            assert.ok(
                slugs.has(demo.sample),
                `${track} demo ${demo.id} needs sample ${demo.sample}`,
            );
        }
    }
});
