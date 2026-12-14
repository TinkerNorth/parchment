import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import {
    artifactGroup,
    bridgeArtifact,
    coreArtifact,
    localVersion,
    sampleCheckout,
    stable,
} from "./paths.mjs";
import { renderTutorial } from "./tutorials.mjs";

export const headingKey = (value) =>
    value
        .trim()
        .toLowerCase()
        .replace(/[^\w -]/g, "")
        .replaceAll(" ", "-");

export const guideGroups = [
    [
        "Layouts",
        [
            "xml",
            "sizing",
            "dividers",
            "java",
            "adaptive",
            "restarting-a-mosaic-at-chapter-boundaries",
            "masonry-photo-grids",
            "justified-photo-rows",
            "masked-photo-carousels",
            "paired-parallax",
            "androidx-foreground",
        ],
    ],
    [
        "Sections and shelves",
        [
            "different-layouts-in-one-collection",
            "switch-layouts-while-reading",
            "pin-a-section-heading",
            "give-a-chapter-a-header-footer-and-background",
            "navigate-by-accessibility-heading",
            "remember-an-independently-scrolling-shelf",
        ],
    ],
    [
        "Scrolling",
        [
            "mouse-trackpad-and-rotary-scrolling",
            "finite-edges-and-fling-friction",
            "scrolling-programmatically",
            "completion-for-an-animated-request",
            "pixel-movement-and-exact-offsets",
            "scrub-to-a-named-chapter",
            "seeking-an-item-by-id",
            "scroll-listener",
            "current-target-and-settled-items",
            "snapping",
            "paging",
            "fragment-pages-and-tabs",
            "paging-through-adapter-cells",
            "reverse-order-and-start-at-the-end",
            "horizontal-reading-direction",
            "align-a-keyboard-focused-shelf-control",
            "long-screenshots",
        ],
    ],
    [
        "Data and interaction",
        [
            "check-multiple-rows",
            "saving-large-selections",
            "adapter-updates-and-reuse",
            "row-resources",
            "tile-visibility-and-dwell",
            "upcoming-media",
            "independent-viewport-observers",
            "loading-an-empty-result-and-retry",
            "lists-with-known-variable-row-sizes",
        ],
    ],
    ["Reference", ["the-inherited-adapterview-surface", "xml-attributes"]],
    ["Sample app", ["exploring-the-sample-app", "serving-sample-artwork-over-usb"]],
];

export const bridgeInstallPattern =
    /(?:To install the published bridge[^]+?)?To try both\s+Maven artifacts locally,[^]+?same version as the core artifact\./;

export const bridgeInstallReplacement =
    "To use the AndroidX bridge in another project, [stage an isolated local build](/next/guides/start/#test-a-feature-from-your-own-app).";

export const workingTreeDocs = [
    "docs/ADAPTER_UPDATES.md",
    "docs/TESTING.md",
    "recyclerview/README.md",
    "examples/compose/README.md",
];

export function extractAdaptiveSection(usage) {
    const parts = usage.split("**Adaptive grids.**");
    if (parts.length < 2) throw Error("Missing **Adaptive grids.** section in docs/USAGE.md");
    const section = parts[1].split("\n**")[0].trim();
    if (!section) throw Error("Empty **Adaptive grids.** section in docs/USAGE.md");
    return section;
}

const inPreparationHeading = /^\[(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}\] - In preparation$/;

export function extractChangelogSection(changelog, next) {
    const sections = changelog
        .split(/^## /m)
        .slice(1)
        .map((section) => {
            const newline = section.indexOf("\n");
            const heading = (newline === -1 ? section : section.slice(0, newline)).trim();
            const body = (newline === -1 ? "" : section.slice(newline + 1)).trim();
            return { heading, body };
        });

    if (!next) {
        const prefix = `[${stable}]`;
        const entry = sections.find(
            ({ heading }) => heading === prefix || heading.startsWith(`${prefix} `),
        );
        if (!entry) throw Error(`Missing [${stable}] section in CHANGELOG.md`);
        if (!entry.body) throw Error(`Empty [${stable}] release notes in CHANGELOG.md`);
        return entry.body;
    }

    const unreleased = sections.find(({ heading }) => heading === "[Unreleased]");
    if (unreleased?.body) return unreleased.body;

    const candidate = sections.find(({ heading }) => inPreparationHeading.test(heading));
    if (candidate?.body) return candidate.body;

    if (unreleased || candidate) {
        throw Error("Empty upcoming release notes in CHANGELOG.md");
    }
    throw Error("Missing [Unreleased] or In preparation section in CHANGELOG.md");
}

export function rewriteNextBridge(body) {
    if (!bridgeInstallPattern.test(body)) {
        throw Error("recyclerview/README.md is missing the expected local installation paragraph");
    }
    return body.replace(bridgeInstallPattern, bridgeInstallReplacement);
}

export function checkWorkingTree(repoRoot) {
    const readRepo = (relativePath) => readFileSync(join(repoRoot, relativePath), "utf8");
    const usage = readRepo("docs/USAGE.md");
    if (!usage.startsWith("# ")) throw Error("docs/USAGE.md must start with a level-1 heading");
    extractAdaptiveSection(usage);

    const headings = [...usage.matchAll(/^#{2,4} (.+)$/gm)];
    if (!headings.length) throw Error("docs/USAGE.md must contain guide headings");
    const seen = new Set();
    for (const [, text] of headings) {
        const key = headingKey(text);
        const group = guideGroups.find(([, ids]) => ids.includes(key))?.[0];
        if (!group) throw Error("Unclassified working-tree guide in docs/USAGE.md: " + key);
        if (seen.has(key)) throw Error("Duplicate heading key in docs/USAGE.md: " + key);
        seen.add(key);
    }

    for (const file of workingTreeDocs) {
        const raw = readRepo(file);
        const [first, ...rest] = raw.split("\n");
        if (!first.startsWith("# ") || !first.slice(2).trim()) {
            throw Error(`${file} must start with a non-empty level-1 heading`);
        }
        const body = rest.join("\n").trim();
        if (!body) throw Error(`${file} must have a non-empty body`);
        if (file === "recyclerview/README.md") {
            const rewritten = rewriteNextBridge(body);
            for (const leaked of [
                `${coreArtifact}:${stable}`,
                `${bridgeArtifact}:${stable}`,
                "publishToMavenLocal",
            ]) {
                if (rewritten.includes(leaked)) {
                    throw Error(
                        `Rewritten Next bridge guide from recyclerview/README.md still contains ${leaked}`,
                    );
                }
            }
        }
    }

    const changelog = readRepo("CHANGELOG.md");
    extractChangelogSection(changelog, false);
    extractChangelogSection(changelog, true);

    const contentRoot = join(repoRoot, "website/src/content");
    const tutorials = [];
    for (const track of ["stable", "next"]) {
        const dir = join(contentRoot, track);
        const files = readdirSync(dir)
            .filter((name) => name.endsWith(".md"))
            .sort();
        for (const name of files) {
            const raw = readFileSync(join(dir, name), "utf8");
            const rendered = renderTutorial(raw);
            if (/{{[^{}]+}}/.test(rendered)) {
                throw Error(`Unrendered placeholder in website/src/content/${track}/${name}`);
            }
            tutorials.push({ track, name, rendered });
        }
    }

    const getTutorial = (track, name) => {
        const entry = tutorials.find((item) => item.track === track && item.name === name);
        if (!entry) throw Error(`Missing tutorial website/src/content/${track}/${name}`);
        return entry.rendered;
    };
    const stableStart = getTutorial("stable", "start.md");
    if (!stableStart.includes(`${coreArtifact}:${stable}`)) {
        throw Error(`stable/start.md must reference ${coreArtifact}:${stable}`);
    }
    const stableBridge = getTutorial("stable", "bridge.md");
    if (!stableBridge.includes(`${bridgeArtifact}:${stable}`)) {
        throw Error(`stable/bridge.md must reference ${bridgeArtifact}:${stable}`);
    }
    const nextStart = getTutorial("next", "start.md");
    getTutorial("next", "grid.md");
    for (const expected of [
        sampleCheckout(true),
        `-PVERSION_NAME=${localVersion}`,
        `includeGroup("${artifactGroup}")`,
        `${coreArtifact}:${localVersion}`,
        `${bridgeArtifact}:${localVersion}`,
    ]) {
        if (!nextStart.includes(expected)) {
            throw Error(`next/start.md is missing expected manifest value: ${expected}`);
        }
    }

    return {
        usageHeadings: headings.length,
        docs: workingTreeDocs.length,
        tutorials: tutorials.length,
    };
}
