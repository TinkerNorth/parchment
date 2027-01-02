// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";

const websiteRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const srcDir = join(websiteRoot, "src");

function walkFiles(dir, extensions) {
    const results = [];
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
        const fullPath = join(dir, entry.name);
        if (entry.isDirectory()) {
            results.push(...walkFiles(fullPath, extensions));
        } else if (extensions.some((ext) => entry.name.endsWith(ext))) {
            results.push(fullPath);
        }
    }
    return results.sort();
}

function lineCount(file) {
    const text = readFileSync(file, "utf8");
    if (!text) return 0;
    return text.endsWith("\n") ? text.split("\n").length - 1 : text.split("\n").length;
}

test("website/src/{lib,scripts,styles} stay under modular LOC ceilings", () => {
    const limits = [
        { dir: join(srcDir, "lib"), extensions: [".mjs"], maxLines: 650 },
        { dir: join(srcDir, "lib", "carousel"), extensions: [".mjs"], maxLines: 550 },
        { dir: join(srcDir, "lib", "modern"), extensions: [".mjs"], maxLines: 550 },
        { dir: join(srcDir, "lib", "spatial"), extensions: [".mjs"], maxLines: 550 },
        { dir: join(srcDir, "scripts"), extensions: [".js"], maxLines: 950 },
        { dir: join(srcDir, "scripts", "demos"), extensions: [".js"], maxLines: 300 },
        { dir: join(srcDir, "styles"), extensions: [".css"], maxLines: 600 },
    ];

    const violations = [];
    for (const { dir, extensions, maxLines } of limits) {
        const files = walkFiles(dir, extensions);
        assert.ok(files.length > 0, `Expected source files under ${relative(websiteRoot, dir)}`);
        for (const file of files) {
            const lines = lineCount(file);
            if (lines > maxLines) {
                violations.push(`${relative(websiteRoot, file)}: ${lines} lines (max ${maxLines})`);
            }
        }
    }

    assert.deepEqual(
        violations,
        [],
        `Source files exceeded modular LOC ceilings:\n${violations.join("\n")}`,
    );
});
