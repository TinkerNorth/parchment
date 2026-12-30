// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { join, sep } from "node:path";
import { test } from "node:test";

test("built Stable pages never include Next-only gallery, TV or showcase CSS", () => {
    const site = new URL(process.env.SITE_URL || "https://parchment.tinkernorth.com/");
    if (!site.pathname.endsWith("/")) site.pathname += "/";
    const selectors = [".try-twins", ".twin-card", ".gallery-screen", ".device-tv"];
    const stylesheets = new Map();
    const tracks = new Set();
    for (const file of readdirSync("dist", { recursive: true })) {
        if (!file.endsWith(".html")) continue;
        const html = readFileSync(join("dist", file), "utf8");
        const route = file.split(sep).join("/");
        const next = route.startsWith("next/");
        tracks.add(next);
        const styles = [...html.matchAll(/<style\b[^>]*>([\s\S]*?)<\/style>/gi)].map(
            ([, css]) => css,
        );
        for (const [link] of html.matchAll(/<link\b[^>]*>/gi)) {
            if (!/\brel="stylesheet"/i.test(link)) continue;
            const [, href] = link.match(/\bhref="([^"]+)"/i);
            const url = new URL(href, new URL(route, site));
            assert.equal(url.origin, site.origin, href);
            assert.ok(url.pathname.startsWith(site.pathname), href);
            const path = url.pathname.slice(site.pathname.length);
            if (!stylesheets.has(path))
                stylesheets.set(path, readFileSync(join("dist", path), "utf8"));
            styles.push(stylesheets.get(path));
        }
        for (const selector of selectors) {
            const owners = styles.filter((css) => css.includes(selector));
            assert.equal(owners.length, next ? 1 : 0, route + " " + selector);
        }
    }
    assert.equal(tracks.size, 2);
});
