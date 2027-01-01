// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";

const websiteRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const srcDir = join(websiteRoot, "src");
const stylesDir = join(srcDir, "styles");
const libDir = join(srcDir, "lib");

function walkFiles(dir, extensions) {
    const results = [];
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
        const fullPath = join(dir, entry.name);
        if (entry.isDirectory()) {
            if (entry.name === "node_modules" || entry.name === "dist" || entry.name === ".astro") {
                continue;
            }
            results.push(...walkFiles(fullPath, extensions));
        } else if (extensions.some((ext) => entry.name.endsWith(ext))) {
            results.push(fullPath);
        }
    }
    return results.sort();
}

function stripCssComments(css) {
    return css.replace(/\/\*[\s\S]*?\*\//g, "");
}

function stripJsComments(source) {
    return source.replace(/\/\*[\s\S]*?\*\//g, "").replace(/(^|[^:\\])\/\/[^\n]*/g, "$1");
}

function resolveImportTarget(fromFile, specifier) {
    if (!specifier.startsWith(".")) return null;
    const base = resolve(dirname(fromFile), specifier);
    for (const candidate of [base, base + ".mjs", base + ".js"]) {
        if (existsSync(candidate)) return candidate;
    }
    return null;
}

function collectExportedNames(source) {
    const stripped = stripJsComments(source);
    const names = new Set();
    for (const match of stripped.matchAll(
        /^export\s+(?:async\s+)?(?:const|let|var|function|class)\s+([A-Za-z0-9_$]+)/gm,
    )) {
        names.add(match[1]);
    }
    for (const match of stripped.matchAll(/^export\s*\{([^}]+)\}(?!\s*from\b)/gm)) {
        for (const item of match[1].split(",")) {
            const cleaned = item.trim();
            if (!cleaned) continue;
            const alias = cleaned
                .split(/\s+as\s+/)
                .pop()
                .trim();
            if (alias) names.add(alias);
        }
    }
    return [...names].sort();
}

function collectImportedBindings(files) {
    const importedByTarget = new Map();
    const record = (target, name) => {
        if (!importedByTarget.has(target)) importedByTarget.set(target, new Set());
        importedByTarget.get(target).add(name);
    };
    const namedImportRe = /\b(?:import|export)\s*\{([^}]+)\}\s*from\s*["']([^"']+)["']/g;
    const namespaceImportRe = /\bimport\s+\*\s+as\s+([A-Za-z0-9_$]+)\s+from\s*["']([^"']+)["']/g;
    const defaultAndNamedRe =
        /\bimport\s+[A-Za-z0-9_$]+\s*,\s*\{([^}]+)\}\s*from\s*["']([^"']+)["']/g;
    const dynamicImportRe = /\bimport\(\s*["']([^"']+)["']\s*\)/g;

    for (const file of files) {
        const content = stripJsComments(readFileSync(file, "utf8"));
        for (const regex of [namedImportRe, defaultAndNamedRe]) {
            for (const match of content.matchAll(regex)) {
                const target = resolveImportTarget(file, match[2]);
                if (!target || target === file) continue;
                for (const item of match[1].split(",")) {
                    const cleaned = item.trim();
                    if (!cleaned) continue;
                    const original = cleaned.split(/\s+as\s+/)[0].trim();
                    if (original) record(target, original);
                }
            }
        }
        for (const match of content.matchAll(namespaceImportRe)) {
            const target = resolveImportTarget(file, match[2]);
            if (!target || target === file) continue;
            record(target, "*");
        }
        for (const match of content.matchAll(dynamicImportRe)) {
            const target = resolveImportTarget(file, match[1]);
            if (!target || target === file) continue;
            record(target, "*");
        }
    }
    return importedByTarget;
}

test("every CSS custom property declared in src/styles/*.css is referenced via var(--*)", () => {
    const cssFiles = walkFiles(stylesDir, [".css"]);
    assert.ok(cssFiles.length > 0, "Expected stylesheets in website/src/styles");

    const sourceFiles = walkFiles(srcDir, [".css", ".astro", ".js", ".mjs", ".ts"]);
    const referenced = new Set();
    for (const file of sourceFiles) {
        const text = file.endsWith(".css")
            ? stripCssComments(readFileSync(file, "utf8"))
            : readFileSync(file, "utf8");
        for (const match of text.matchAll(/var\(\s*(--[A-Za-z0-9_-]+)/g)) {
            referenced.add(match[1]);
        }
    }

    const unused = [];
    for (const cssFile of cssFiles) {
        const css = stripCssComments(readFileSync(cssFile, "utf8"));
        const declared = new Set();
        for (const match of css.matchAll(/(--[A-Za-z0-9_-]+)\s*:/g)) {
            declared.add(match[1]);
        }
        for (const prop of declared) {
            if (!referenced.has(prop)) {
                unused.push(`${relative(websiteRoot, cssFile)}: ${prop}`);
            }
        }
    }
    assert.deepEqual(unused, [], `Unused CSS custom properties:\n${unused.join("\n")}`);
});

test("every export in src/lib/*.mjs has an external importer across src, tests, or scripts", () => {
    const libFiles = walkFiles(libDir, [".mjs"]);
    assert.ok(libFiles.length > 0, "Expected library modules in website/src/lib");

    const scanFiles = [
        ...walkFiles(srcDir, [".astro", ".js", ".mjs", ".ts"]),
        ...walkFiles(join(websiteRoot, "tests"), [".mjs", ".js"]),
        ...walkFiles(join(websiteRoot, "scripts"), [".mjs", ".js"]),
    ];
    const importedByTarget = collectImportedBindings(scanFiles);

    const unused = [];
    for (const libFile of libFiles) {
        const exports = collectExportedNames(readFileSync(libFile, "utf8"));
        const imported = importedByTarget.get(libFile) || new Set();
        if (imported.has("*")) continue;
        for (const name of exports) {
            if (!imported.has(name)) {
                unused.push(`${relative(websiteRoot, libFile)}: ${name}`);
            }
        }
    }
    assert.deepEqual(unused, [], `Unused website/src/lib exports:\n${unused.join("\n")}`);
});

test("known dead CSS selectors do not exist in website/src/styles/*.css", () => {
    const deadSelectors = [
        { pattern: /\.scene\s+\.p-light\b/, label: ".scene .p-light" },
        { pattern: /\.scene\s+\.p-arch\b/, label: ".scene .p-arch" },
        { pattern: /\.scene\s+\.p-wharf\b/, label: ".scene .p-wharf" },
        { pattern: /(?:^|[^a-zA-Z0-9_-])--hero\s*:/, label: "--hero custom property" },
    ];
    const cssFiles = walkFiles(stylesDir, [".css"]);
    const found = [];
    for (const cssFile of cssFiles) {
        const css = stripCssComments(readFileSync(cssFile, "utf8"));
        for (const { pattern, label } of deadSelectors) {
            if (pattern.test(css)) {
                found.push(`${relative(websiteRoot, cssFile)}: ${label}`);
            }
        }
    }
    assert.deepEqual(found, [], `Dead CSS selectors reintroduced:\n${found.join("\n")}`);
});
