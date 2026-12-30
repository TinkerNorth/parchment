import { readdirSync, readFileSync } from "node:fs";
import { join, sep } from "node:path";
import {
    artifactGroup,
    bridgeArtifact,
    coreArtifact,
    localVersion,
    sampleCheckout,
    stable,
} from "./paths.mjs";
import {
    checkPartial,
    nextTutorials,
    renderStableTutorial,
    renderTutorial,
    stableTutorials,
} from "./tutorials.mjs";

export const headingKey = (value) =>
    value
        .trim()
        .toLowerCase()
        .replace(/[^\w -]/g, "")
        .replaceAll(" ", "-");

export const textOf = (raw) =>
    raw
        .replace(/\[([^\]]+)\]\([^)]+\)/g, "$1")
        .replace(/[*`#]/g, "")
        .trim();

export function proseFrom(raw) {
    const withoutCode = raw.replace(/```[\s\S]*?```/g, "");
    for (const block of withoutCode.split(/\n\s*\n/)) {
        const trimmed = block.trim();
        if (!trimmed || /^[#>*\-]\s?/.test(trimmed)) continue;
        if (/^\|/.test(trimmed)) break;
        const plain = textOf(trimmed)
            .replace(/\bmobi\.parchment\.widget\.adapterview\.(?:[a-z]+\.)*/g, "")
            .replace(/\s+/g, " ")
            .trim();
        if (plain.length < 30) continue;
        return plain;
    }
    return "";
}

export function trimDescription(raw, limit = 160) {
    const text = raw.replace(/\s+/g, " ").trim().replace(/:$/, ".");
    if (text.length <= limit) return text;
    const sentences = text.split(/(?<=[.!?])\s+/);
    let combined = "";
    for (const sentence of sentences) {
        const candidate = combined ? combined + " " + sentence : sentence;
        if (candidate.length > limit) break;
        combined = candidate;
    }
    if (combined.length >= 38) return combined;
    const cut = text.slice(0, limit - 1);
    const space = cut.lastIndexOf(" ");
    let head = (space > 30 ? cut.slice(0, space) : cut).replace(/[\s,:;\-—.]+$/, "");
    while (/\s+(?:a|an|and|as|by|for|from|in|its|of|on|or|such|the|to|with)$/i.test(head)) {
        head = head
            .replace(/\s+(?:a|an|and|as|by|for|from|in|its|of|on|or|such|the|to|with)$/i, "")
            .replace(/[\s,:;\-—.]+$/, "");
    }
    return head + "…";
}

export const guideDescriptions = {
    xml: "Declare a Parchment ListView, GridView, or GridPatternView in Android XML with orientation, spacing, snapping, and paging attributes.",
    java: "Attach an Android Adapter to a Parchment view in Java and configure repeating GridPatternView tile groups in code.",
    "spatial-3d":
        "Build a 3D spatial gallery in Android Views and Compose Native using CoverFlow 3D, Cylinder, Cube, Book Flip, Accordion, and Helix.",
    "card-deck":
        "Build a 2D swipeable card deck with LIKE, NOPE, and SUPER overlays, in-card pin buttons, background tap-to-focus, and multi-step undo.",
    "m3-carousel":
        "Build Material 3 masked carousels across all five presets with vertical and circular modes, mask parallax, indicators, and auto-play.",
    "android-tv":
        "Build 10-foot Android TV and Google TV browse shelves, 3D galleries, card decks, and carousels in Views and Compose Native.",
    "compose-native-start":
        "Build LazyParchmentList and LazyParchmentGrid screens with 3D spatial motion, pinch-to-zoom columns, and the Compose Showcase.",
    "spatial-3d-motion-and-card-transforms":
        "Apply zero-allocation 3D spatial transforms, cover-flow, wheel, cube, flip, accordion, and helix presets to Parchment collections.",
    "interactive-card-decks":
        "Drive 2D swipe-to-dismiss card decks with rotational tilt, spring snap-back, background-card focus, and bounded undo history.",
    "crop-parallax-and-depth-backdrops":
        "Add bounded image-inside-frame crop parallax and multi-layer repeating depth backdrops with automatic reduced-motion fallback.",
    "foldable-hinges-and-multi-pane-grids":
        "Partition vertical grids around foldable display hinges and compute hinge-aware snap alignments for book and tabletop postures.",
    "android-tv-and-google-tv":
        "Navigate the sample app with a remote or gamepad, switch gallery presets and control TV sound effects.",
    "android-tv-google-tv-and-10-foot-ui":
        "Build 10-foot Android TV and Google TV browse shelves, 3D spatial galleries, card decks, carousels, and gamepad controls.",
    "collapsible-accordion-sections":
        "Expand and collapse keyed sections with incremental range updates, header-preserving collapse modes, and saved-state persistence.",
    "collapsing-headers-and-chrome":
        "Track hero collapse progress and directional floating-chrome visibility from exact scroll offsets with optional edge snapping.",
    "haptic-detents":
        "Configure velocity-gated, cooldown-throttled tactile detents for snap crossings, chapter scrubbing, and drag or swipe gestures.",
    "pinch-to-zoom-grid-columns":
        "Morph regular and masonry grids smoothly between column tiers with two-finger pinch gestures, focal anchoring, and zoom actions.",
    "zero-jump-prepend-anchoring":
        "Keep the visible reading position locked without visual jumps when older or newer rows prepend at the start of a collection.",
    "active-playback-focus":
        "Select a single active video or media item with dwell hysteresis, velocity gating, and directional pre-buffer lookahead hints.",
    "lists-with-known-variable-row-sizes":
        "Implement ItemExtentProvider or FixedItemExtentProvider so Parchment can compute exact scroll distances without binding every row.",
    "horizontal-reading-direction":
        "Enable logical scrolling with setUseLogicalDirection(true) so horizontal lists, grids, and mosaics follow RTL layout direction.",
    "align-a-keyboard-focused-shelf-control":
        "Center or align keyboard-focused descendants along the padded scroll axis with setFocusAlignment and SnapAlignment.",
    "navigate-by-accessibility-heading":
        "Expose Next chapter and Previous chapter accessibility actions on patterned collections with section headers or pinned headers.",
    "reverse-order-and-start-at-the-end":
        "Reverse layout order or anchor at the last item with setReverseLayout and setStackFromEnd on native views and PatternLayoutManager.",
    "upcoming-media":
        "Prefetch images ahead of the viewport with observeUpcomingMedia or RecyclerUpcomingMedia to get target dimensions before binding.",
    testing:
        "Use Espresso actions in ParchmentActions and PatternActions to scroll to stable IDs, await settling, and check tile visibility.",
};

export const fallbackGuideDescriptions = {
    "xml-attributes":
        "Reference of Parchment XML attributes for orientation, spacing, circular scrolling, snapping, selection, paging, and grid layout.",
};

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
            "spatial-3d-motion-and-card-transforms",
            "interactive-card-decks",
            "crop-parallax-and-depth-backdrops",
            "foldable-hinges-and-multi-pane-grids",
            "android-tv-google-tv-and-10-foot-ui",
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
            "collapsible-accordion-sections",
            "collapsing-headers-and-chrome",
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
            "haptic-detents",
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
            "pinch-to-zoom-grid-columns",
            "zero-jump-prepend-anchoring",
            "active-playback-focus",
            "upcoming-media",
            "independent-viewport-observers",
            "loading-an-empty-result-and-retry",
            "lists-with-known-variable-row-sizes",
        ],
    ],
    ["Reference", ["the-inherited-adapterview-surface", "xml-attributes"]],
    [
        "Sample app",
        ["exploring-the-sample-app", "android-tv-and-google-tv", "serving-sample-artwork-over-usb"],
    ],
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
    "compose-native/README.md",
    "coroutines/README.md",
];

export function extractComposeShelf(readme) {
    const sections = readme.split(/(?=^#{1,2} )/m).filter((section) => {
        const heading = section.split("\n", 1)[0].trim();
        return heading === "# A Parchment shelf in Compose" || heading === "## A horizontal shelf";
    });
    const body = sections[0]?.split("\n").slice(1).join("\n").trim();
    if (sections.length !== 1 || !body) {
        throw Error("Expected one non-empty Compose shelf section in examples/compose/README.md");
    }
    return body;
}

export function extractAdaptiveSection(usage) {
    const parts = usage.split("**Adaptive grids.**");
    if (parts.length < 2) throw Error("Missing **Adaptive grids.** section in docs/USAGE.md");
    const section = parts[1].split("\n**")[0].trim();
    if (!section) throw Error("Empty **Adaptive grids.** section in docs/USAGE.md");
    return section;
}

const inPreparationHeading = /^\[((?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2})\] - In preparation$/;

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

    const candidate = sections.find(({ heading }) => {
        const match = inPreparationHeading.exec(heading);
        return Boolean(match && match[1] !== stable);
    });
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
        if (file === "examples/compose/README.md") extractComposeShelf(raw);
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
    checkPartial(readFileSync(join(contentRoot, "paging.md"), "utf8"), "stable", "paging.md");
    for (const track of ["stable", "next"]) {
        const dir = join(contentRoot, track);
        const files = readdirSync(dir, { recursive: true })
            .filter((name) => name.endsWith(".md"))
            .sort();
        for (const name of files) {
            const raw = readFileSync(join(dir, name), "utf8");
            if (name === "compose-choices.md" || name.startsWith("parts" + sep)) {
                checkPartial(raw, track, name);
                continue;
            }
            const rendered = track === "stable" ? renderStableTutorial(raw) : renderTutorial(raw);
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
    for (const id of stableTutorials) {
        getTutorial("stable", `${id}.md`);
    }
    const stableStart = getTutorial("stable", "start.md");
    if (!stableStart.includes(`${coreArtifact}:${stable}`)) {
        throw Error(`stable/start.md must reference ${coreArtifact}:${stable}`);
    }
    const stableBridge = getTutorial("stable", "bridge.md");
    if (!stableBridge.includes(`${bridgeArtifact}:${stable}`)) {
        throw Error(`stable/bridge.md must reference ${bridgeArtifact}:${stable}`);
    }
    for (const id of nextTutorials) {
        getTutorial("next", `${id}.md`);
    }
    const nextStart = getTutorial("next", "start.md");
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
