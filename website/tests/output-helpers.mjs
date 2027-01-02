// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { readFileSync, readdirSync, statSync } from "node:fs";
import { join, sep } from "node:path";
import { fileURLToPath } from "node:url";
import MarkdownIt from "markdown-it";

export const site = new URL(process.env.SITE_URL || "https://parchment.tinkernorth.com/");
if (!site.pathname.endsWith("/")) site.pathname += "/";
export const dist = fileURLToPath(new URL("../dist/", import.meta.url));
export const files = new Set(
    readdirSync(dist, { recursive: true })
        .filter((name) => statSync(join(dist, name)).isFile())
        .map((name) => name.split(sep).join("/")),
);
export const read = (name) => readFileSync(join(dist, name), "utf8");
export const { unescapeAll } = new MarkdownIt().utils;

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

export const pages = new Map();
for (const name of files) {
    if (name.endsWith(".html"))
        pages.set(name.replace(/(^|\/)index\.html$/, "$1"), inspect(read(name)));
}
