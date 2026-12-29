import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { join, sep } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import MarkdownIt from "markdown-it";
import {
    bridgeInstallPattern,
    extractAdaptiveSection,
    fallbackGuideDescriptions,
    guideDescriptions,
    guideGroups,
    headingKey,
    proseFrom,
    rewriteNextBridge,
    trimDescription,
} from "../src/lib/guides.mjs";
import {
    adpfArtifact,
    bridgeArtifact,
    coreArtifact,
    funding,
    localVersion,
    nextRef,
    stable,
    trackName,
} from "../src/lib/paths.mjs";

const root = new URL("../../", import.meta.url);
const rootPath = fileURLToPath(root);
const dist = fileURLToPath(new URL("../dist/", import.meta.url));
const canonicalSite = new URL("https://parchment.tinkernorth.com/");

const read = (file) => readFileSync(new URL(file, root), "utf8");
const md = new MarkdownIt({ html: true });
const { unescapeAll } = md.utils;

function walkMarkdown(relativeDir) {
    const dir = join(rootPath, relativeDir);
    const found = [];
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
        const next = relativeDir + "/" + entry.name;
        if (entry.isDirectory()) found.push(...walkMarkdown(next));
        else if (entry.name.endsWith(".md")) found.push(next);
    }
    return found.sort();
}

const jetpackGuides = [
    "examples/compose/README.md",
    "compose/README.md",
    "compose-native/README.md",
    "coroutines/README.md",
    "checks/paging/README.md",
    "checks/mosaic-trial/README.md",
    "checks/mosaic-trial/recording.md",
];

const docs = [
    "README.md",
    "CHANGELOG.md",
    "CONTRIBUTING.md",
    "SECURITY.md",
    "CODE_OF_CONDUCT.md",
    "THIRD_PARTY.md",
    ...walkMarkdown("docs"),
    "recyclerview/README.md",
    "adpf/README.md",
    "layout-compiler/README.md",
    "benchmark/README.md",
    ...jetpackGuides,
    "website/README.md",
    "website/scripts/reference.md",
    ...walkMarkdown(".github"),
];

function headings(markdown) {
    const tokens = md.parse(markdown, {});
    const ids = new Set();
    tokens.forEach(({ type }, index) => {
        if (type !== "heading_open") return;
        const text = tokens[index + 1].children
            .filter((token) => token.type !== "html_inline")
            .map((token) => token.content)
            .join("");
        const stem = text
            .trim()
            .toLowerCase()
            .replace(/[^\p{L}\p{N}_ -]/gu, "")
            .replaceAll(" ", "-");
        let id = stem;
        for (let n = 1; ids.has(id); n++) id = stem + "-" + n;
        ids.add(id);
    });
    return ids;
}

function collectDist() {
    const files = new Set(
        readdirSync(dist, { recursive: true })
            .filter((name) => statSync(join(dist, name)).isFile())
            .map((name) => name.split(sep).join("/")),
    );
    const pages = new Map();
    for (const name of files) {
        if (!name.endsWith(".html")) continue;
        const html = readFileSync(join(dist, name), "utf8");
        const ids = new Set();
        const markup = html.replace(
            /<!--[\s\S]*?-->|(<(script|style)\b[^>]*>)[\s\S]*?<\/\2>/gi,
            "$1",
        );
        for (const [tag] of markup.matchAll(/<([a-z][\w:-]*)(?:[^<>"']|"[^"]*"|'[^']*')*>/gi)) {
            for (const [, key, double, single, bare] of tag.matchAll(
                /\s+([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))/g,
            )) {
                if (key === "id") ids.add(unescapeAll(double ?? single ?? bare));
            }
        }
        pages.set(name.replace(/(^|\/)index\.html$/, "$1"), ids);
    }
    return { files, pages };
}

function checkLocalLinks(files, readText, exists) {
    const broken = [];
    const anchors = new Map();
    let checked = 0;
    for (const file of files) {
        const source = new URL(file, root);
        const html = md.render(readText(source));
        for (const [, encoded] of html.matchAll(/\b(?:href|src)="([^"]+)"/g)) {
            const raw = unescapeAll(encoded);
            const url = new URL(raw, source);
            if (url.protocol !== "file:") continue;
            checked++;
            const fragment = decodeURIComponent(url.hash.slice(1));
            url.hash = "";
            if (!url.href.startsWith(root.href) || !exists(url)) {
                broken.push(file + " → " + raw);
            } else if (fragment && url.pathname.endsWith(".md")) {
                if (!anchors.has(url.href)) anchors.set(url.href, headings(readText(url)));
                if (!anchors.get(url.href).has(fragment)) broken.push(file + " → " + raw);
            }
        }
    }
    assert.ok(checked > 0, "Expected repository docs to contain local links or images");
    assert.ok(anchors.size > 0, "Expected repository docs to contain local heading anchors");
    assert.deepEqual(broken, []);
}

test("repository guides, images and local headings are reachable", () => {
    checkLocalLinks(docs, read, existsSync);
});

const git = (...args) => execFileSync("git", args, { cwd: root, encoding: "utf8" });

test("Next includes the gallery controls, carousel actions and keyboard tests", () => {
    const gallery = git("show", `${nextRef}:examples/compose/README.md`);
    assert.match(gallery, /On narrow screens, \*\*5 prints\*\* sits below the renderer choices/);
    assert.match(gallery, /scroll the controls above the prints/);
    assert.match(gallery, /\[window tests\]\(src\/androidTest\/[^)]+\/GalleryControlsTest\.kt\)/);
    assert.match(gallery, /full name[\s\S]*room for the arrow in either reading direction/);
    assert.match(gallery, /`ScrollToIndex` action takes a zero-based index/);
    assert.match(gallery, /\[keyboard tests\]\(src\/androidTest\/[^)]+\/CarouselFocusTest\.kt\)/);
});

test("Next links the direct masonry launch and the justified replay to the test APK", () => {
    const gallery = git("show", `${nextRef}:examples/compose/README.md`);
    function section(title) {
        const body = gallery.split(/^#{2,3} /m).find((part) => part.startsWith(title + "\n"));
        assert.ok(body, title);
        return body;
    }
    const launch = section("Open the masonry comparison");
    assert.deepEqual(galleryCommands(launch), [
        "adb shell am start -S -W -n mobi.parchment.compose.test/mobi.parchment.compose.GalleryActivity --es scene masonry-compose",
    ]);
    assert.match(launch, /`masonry-views`/);
    assert.ok(
        launch.includes("`-a android.intent.action.VIEW -d parchment://gallery/masonry-compose`"),
    );
    assert.ok(
        launch.includes("](src/androidTest/java/mobi/parchment/compose/GalleryLaunchTest.kt)"),
    );
    const replay = section("Scroll justified rows");
    assertGalleryCommand(replay, "mobi.parchment.compose.ScrolledJustifiedTest");
    assert.ok(replay.includes("`OK (1 test)`"));
});

test("Next pins the TV gallery, focus and inset checks", () => {
    const source = `${nextRef}:examples/compose/src/androidTest/java/mobi/parchment`;
    const gallery = git("show", `${source}/compose/GalleryComparisonTest.kt`);
    assert.match(gallery, /@Test\s+fun dpadOpensEveryPrintAndReturnsToTheFirst\(/);
    assert.match(gallery, /@Test\s+fun dpadOpensEveryPrintAndReturnsToTheFirstInRtl\(/);
    assert.match(gallery, /@Test\s+fun shortShelvesCenterAtTheFitThresholdInBothDirections\(/);
    assert.match(gallery, /@Test\s+fun carouselIndexActionOpensTheLastPreview\(/);
    assert.match(gallery, /@Test\s+fun carouselIndexActionOpensTheLastPreviewInRtl\(/);
    const focus = git("show", `${source}/widget/adapterview/CarouselFocusTest.kt`);
    assert.match(focus, /@Test\s+fun theHostFocusPivotCannotMaskAnOpenedCard\(/);
    const list = git("show", `${source}/compose/NestedVerticalListTest.kt`);
    assert.match(
        list,
        /@Test\s+fun aSelectedListKeepsItsPartlyVisibleRowWhenTheStatusBarChanges\(/,
    );
    assert.match(list, /@Test\s+fun movingTheStatusBarDuringADragPreservesFingerTravel\(/);
    assert.match(list, /WindowInsetsCompat\.toWindowInsetsCompat\(insets, host\)/);
    assert.match(list, /TV_TOP_PADDING = 37\b/);
    assert.match(
        list,
        /UI_MODE_TYPE_TELEVISION\s*&&\s*insets\.getInsetsIgnoringVisibility\(statusBars\)\.top == 0/,
    );
    assert.match(list, /hide\(statusBars\)/);
    assert.match(list, /show\(statusBars\)/);
});

test("Next pins both mosaic snapshots between attachments", () => {
    const source = `${nextRef}:examples/compose/src/androidTest/java/mobi/parchment/widget/adapterview`;
    const mosaic = git("show", `${source}/gridpatternview/MosaicMutationTest.kt`);
    assert.match(mosaic, /@Test\s+fun loadingBetweenAttachmentsKeepsTheClippedAnchor\(/);
    assert.match(mosaic, /@Test\s+fun confirmedEmptyBetweenAttachmentsCancelsTheOldAnchor\(/);
    assert.match(mosaic, /root\.measureAndLayoutForTest\(\)/);
});

test("Next masonry checks link to the matching gallery tests", () => {
    const gallery = git("show", `${nextRef}:examples/compose/README.md`);
    const section = gallery
        .split(/^## /m)
        .find((part) => part.startsWith("Compare scrolled masonry\n"));
    assert.ok(section, "Compare scrolled masonry");
    const [scroll, ...checks] = section.split(/^### /m);
    function check(title) {
        const body = checks.find((part) => part.startsWith(title + "\n"));
        assert.ok(body, title);
        return body;
    }
    assertGalleryCommand(scroll, "mobi.parchment.compose.ScrolledMasonryTest");
    const accessibility = check("Scroll masonry with Android accessibility actions");
    assertGalleryCommand(accessibility, "mobi.parchment.compose.MasonryAccessibilityTest");
    assert.match(accessibility, /Print 05[\s\S]*Print 04[\s\S]*Print 01[\s\S]*Print 02/);
    assert.match(
        accessibility,
        /one visible Android node per named[\s\S]*caption covering its print’s center/,
    );
    const accessibilitySource = git(
        "show",
        `${nextRef}:examples/compose/src/androidTest/java/mobi/parchment/compose/MasonryAccessibilityTest.kt`,
    );
    assert.match(accessibilitySource, /fun List<AccessibilityNodeInfo>\.uniqueCaption\(/);
    assert.match(accessibilitySource, /fun AccessibilityNodeInfo\.covers\(/);

    const resize = check("Resize a masonry window");
    const path = "src/androidTest/java/mobi/parchment/compose/MasonryResizeTest.kt";
    assert.ok(md.render(resize).includes(`href="${path}"`), path);
});

function assertGalleryCommand(section, testClass) {
    const source = `src/androidTest/java/${testClass.replaceAll(".", "/")}.kt`;
    assert.ok(section.includes(`](${source})`), source);
    assert.deepEqual(galleryCommands(section), [
        `adb shell am instrument -w -e class ${testClass} ` +
            "mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner",
    ]);
}

function galleryCommands(section) {
    return md
        .parse(section, {})
        .filter((token) => token.type === "fence" && token.info === "sh")
        .map((token) =>
            token.content
                .replace(/\\\n/g, "")
                .trim()
                .replace(/[ \t]+/g, " "),
        );
}

test("Jetpack guide links and headings resolve at the pinned Next revision", () => {
    const paths = new Set(git("ls-tree", "-rzt", "--name-only", nextRef).split("\0"));
    const path = (url) => fileURLToPath(url).slice(rootPath.length).split(sep).join("/");
    checkLocalLinks(
        jetpackGuides,
        (url) => git("show", `${nextRef}:${path(url)}`),
        (url) => paths.has(path(url).replace(/\/$/, "")),
    );
});

test("documentation site URLs and fragments in repository docs resolve against the built site", () => {
    const { files, pages } = collectDist();
    const broken = [];
    let checked = 0;
    for (const file of docs) {
        const html = md.render(read(file));
        for (const [, encoded] of html.matchAll(/\b(?:href|src)="([^"]+)"/g)) {
            const raw = unescapeAll(encoded);
            const url = new URL(raw, new URL(file, root));
            if (url.origin !== canonicalSite.origin) continue;
            checked++;
            const target = decodeURIComponent(url.pathname.slice(canonicalSite.pathname.length));
            const ids = pages.get(target);
            if (!ids) {
                if (!files.has(target) || target.endsWith(".html")) {
                    broken.push(`${file} → ${raw} (missing page or asset)`);
                }
                continue;
            }
            const fragment = decodeURIComponent(url.hash.slice(1));
            if (fragment && fragment.toLowerCase() !== "top" && !ids.has(fragment)) {
                broken.push(`${file} → ${raw} (missing #${fragment})`);
            }
        }
    }
    assert.ok(checked > 0, "Expected repository docs to link to the documentation site");
    assert.deepEqual(broken, []);
});

test("every working-tree docs/USAGE.md heading is classified in website/src/lib/guides.mjs", () => {
    const classified = new Set();
    const duplicateGroupIds = [];
    for (const [, ids] of guideGroups) {
        for (const id of ids) {
            if (classified.has(id)) duplicateGroupIds.push(id);
            classified.add(id);
        }
    }
    assert.deepEqual(duplicateGroupIds, []);

    const usage = read("docs/USAGE.md");
    assert.ok(
        usage.includes("**Adaptive grids.**"),
        "docs/USAGE.md must keep the **Adaptive grids.** marker expected by guides.mjs",
    );
    const keys = [...usage.matchAll(/^#{2,4} (.+)$/gm)].map(([, text]) => headingKey(text));
    assert.ok(keys.length > 0, "Expected headings in docs/USAGE.md");
    const seenHeadings = new Set();
    const duplicateHeadings = [];
    for (const key of keys) {
        if (seenHeadings.has(key)) duplicateHeadings.push(key);
        seenHeadings.add(key);
    }
    assert.deepEqual(duplicateHeadings, []);
    const unclassified = keys.filter((key) => !classified.has(key));
    assert.deepEqual(unclassified, []);

    const bridgeReadme = read("recyclerview/README.md");
    assert.ok(
        bridgeInstallPattern.test(bridgeReadme),
        "recyclerview/README.md must match guides.mjs bridge replacement regex",
    );
    const rewrittenBridge = rewriteNextBridge(bridgeReadme);
    for (const forbidden of [
        `${bridgeArtifact}:${stable}`,
        `${coreArtifact}:${stable}`,
        "publishToMavenLocal",
    ]) {
        assert.ok(
            !rewrittenBridge.includes(forbidden),
            `guides.mjs bridge replacement must strip ${forbidden} from recyclerview/README.md`,
        );
    }
});

test("working-tree docs/USAGE.md sections and linked docs yield complete-sentence meta descriptions within 160 chars", () => {
    const usage = read("docs/USAGE.md");
    const nextPrefix = `Parchment ${trackName(true)} preview. `;
    const entries = [["docs/USAGE.md (adaptive)", "adaptive", extractAdaptiveSection(usage)]];
    const usageHeadings = [...usage.matchAll(/^#{2,4} (.+)$/gm)];
    usageHeadings.forEach(({ index, 0: mark, 1: text }, i) => {
        const key = headingKey(text);
        const body = usage.slice(index + mark.length, usageHeadings[i + 1]?.index).trim();
        if (!body) return;
        entries.push([`docs/USAGE.md#${key}`, key, body]);
    });
    for (const [file, id, transform] of [
        ["docs/ADAPTER_UPDATES.md", "update-data", (body) => body],
        ["docs/PARALLAX_PRESETS.md", "parallax-presets", (body) => body],
        ["recyclerview/README.md", "bridge", (body) => body],
        ["recyclerview/README.md (next)", "bridge", rewriteNextBridge],
        ["examples/compose/README.md", "compose", (body) => body],
        ["compose-native/README.md", "compose-native", (body) => body],
        ["coroutines/README.md", "coroutines", (body) => body],
        ["docs/TESTING.md", "testing", (body) => body],
    ]) {
        const sourcePath = file.replace(/ \(next\)$/, "");
        const body = read(sourcePath).split("\n").slice(1).join("\n").trim();
        entries.push([file, id, transform(body)]);
    }

    const failures = [];
    for (const [label, id, body] of entries) {
        const summary =
            guideDescriptions[id] || proseFrom(body) || fallbackGuideDescriptions[id] || "";
        if (!summary) {
            failures.push(`${label}: missing prose description`);
            continue;
        }
        for (const [track, raw] of [
            ["stable", summary],
            ["next", nextPrefix + summary],
        ]) {
            const desc = trimDescription(raw, 160);
            if (desc.length < 30 || desc.length > 160) {
                failures.push(
                    `${label} [${track}]: length ${desc.length} out of [30, 160]: ${desc}`,
                );
            } else if (!/[.!?]$/.test(desc) || desc.endsWith("…")) {
                failures.push(
                    `${label} [${track}]: truncated description (${desc.length}): ${desc}`,
                );
            }
        }
    }
    assert.ok(entries.length > 40, "Expected working-tree usage sections and linked docs");
    assert.deepEqual(failures, []);
});

test("README.md and module READMEs align with website/versions.json without unguarded version literals", () => {
    const readme = read("README.md");
    const escapeRegExp = (value) => value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const [group, coreName] = coreArtifact.split(":");
    const [, bridgeName] = bridgeArtifact.split(":");
    const guardedPatterns = [
        new RegExp(`\\bsource preview ${escapeRegExp(localVersion)}\\b`, "g"),
        new RegExp(`\\bpublished ${escapeRegExp(stable)} release\\b`, "g"),
        new RegExp(`implementation\\("${escapeRegExp(`${coreArtifact}:${stable}`)}"\\)`, "g"),
        new RegExp(`implementation\\("${escapeRegExp(`${bridgeArtifact}:${stable}`)}"\\)`, "g"),
        new RegExp(
            `\\b${escapeRegExp(coreName)}\\s*=\\s*\\{\\s*group\\s*=\\s*"${escapeRegExp(group)}",\\s*name\\s*=\\s*"${escapeRegExp(coreName)}",\\s*version\\s*=\\s*"${escapeRegExp(stable)}"\\s*\\}`,
            "g",
        ),
        new RegExp(
            `\\b${escapeRegExp(bridgeName)}\\s*=\\s*\\{\\s*group\\s*=\\s*"${escapeRegExp(group)}",\\s*name\\s*=\\s*"${escapeRegExp(bridgeName)}",\\s*version\\s*=\\s*"${escapeRegExp(stable)}"\\s*\\}`,
            "g",
        ),
    ];

    let stripped = readme;
    for (const pattern of guardedPatterns) {
        const matches = stripped.match(pattern) || [];
        assert.equal(matches.length, 1, `Expected README.md to match ${pattern} exactly once`);
        stripped = stripped.replace(pattern, "");
    }
    const unguardedVersions = stripped.match(/\b\d+\.\d+\.\d+\b/g) || [];
    assert.deepEqual(
        unguardedVersions,
        [],
        `Found unguarded X.Y.Z literals in README.md: ${unguardedVersions.join(", ")}`,
    );

    const bridgeReadme = read("recyclerview/README.md");
    assert.ok(
        bridgeReadme.includes(`implementation("${bridgeArtifact}:${stable}")`),
        `recyclerview/README.md must reference ${bridgeArtifact}:${stable}`,
    );

    const adpfReadme = read("adpf/README.md");
    assert.ok(
        adpfReadme.includes(`implementation("${adpfArtifact}:${stable}")`),
        `adpf/README.md must reference ${adpfArtifact}:${stable}`,
    );

    const compilerReadme = read("layout-compiler/README.md");
    assert.ok(
        compilerReadme.includes(`id("mobi.parchment.layout-compiler") version "${stable}"`),
        `layout-compiler/README.md must reference id("mobi.parchment.layout-compiler") version "${stable}"`,
    );
});

test("the README configures a real repeating group from the tested stable grid guide", () => {
    const gridGuide = read("website/src/content/stable/grid.md");
    const readme = read("README.md");
    const snippets = md
        .parse(readme, {})
        .filter(
            (token) =>
                token.type === "fence" &&
                token.info === "kotlin" &&
                token.content.includes("addGridPatternGroupDefinition"),
        );
    assert.equal(snippets.length, 1);
    const normalize = (code) => code.replace(/\s+/g, " ").trim();
    assert.ok(
        normalize(gridGuide).includes(normalize(snippets[0].content)),
        "README repeating mosaic snippet must match the tested stable grid guide",
    );
    assert.ok((snippets[0].content.match(/GridPatternItemDefinition\(/g) || []).length >= 3);
    assert.ok(
        readme.includes("https://parchment.tinkernorth.com/#motion"),
        "README must link the motion gallery",
    );
    assert.doesNotMatch(readme, /repeating grid patterns are single XML attributes/i);
    assert.doesNotMatch(readme, /install the playground/i);
});

test("website donations match the repository’s funding accounts", () => {
    const file = read(".github/FUNDING.yml");
    const account = (name) => {
        const match = file.match(new RegExp("^" + name + ":\\s*\\[?([\\w-]+)\\]?\\s*$", "m"));
        assert.ok(match, name);
        return match[1];
    };
    assert.deepEqual(
        new Set(funding.map((entry) => entry.url)),
        new Set([
            "https://github.com/sponsors/" + account("github"),
            "https://ko-fi.com/" + account("ko_fi"),
            "https://buymeacoffee.com/" + account("buy_me_a_coffee"),
        ]),
    );
});

test("host support, architecture and policy docs avoid known stale claims", () => {
    const usage = read("docs/USAGE.md");
    assert.doesNotMatch(usage, /\bthree views\b/i);

    const architecture = read("docs/ARCHITECTURE.md");
    assert.doesNotMatch(architecture, /\bthree views\b/i);
    assert.ok(architecture.includes("MaskedCarouselLayout"));
    assert.ok(architecture.includes("MasonryGridView"));
    assert.ok(architecture.includes("JustifiedGridView"));
    assert.ok(architecture.includes("MaskedCarouselView"));
    assert.ok(architecture.includes("parchment_alignCircularItems"));
    assert.doesNotMatch(
        architecture,
        /The snap strategy is `onScreen` whatever `parchment_snapPosition` declares/,
    );

    const security = read("SECURITY.md");
    assert.doesNotMatch(security, /third-party host over HTTPS/i);
    assert.doesNotMatch(security, /workflow prepared for 2\.3\.0/i);
    assert.ok(security.includes("parchment-recyclerview"));
    assert.ok(security.includes("parchment-adpf"));
    assert.ok(security.includes("parchment-layout-compiler"));
    assert.ok(security.includes("mobi.parchment.layout-compiler.gradle.plugin"));

    const benchmark = read("benchmark/README.md");
    assert.doesNotMatch(benchmark, /Parchment 2\.4\.0 candidate/i);
    assert.ok(benchmark.includes("StableIdMode.ISOLATED"));
    assert.ok(benchmark.includes("ViewTypeMode.SHARED"));

    const contributing = read("CONTRIBUTING.md");
    assert.ok(contributing.includes("website.yml"));
    assert.ok(contributing.includes("website/versions.json"));
    assert.ok(contributing.includes("check-drift.mjs"));
    assert.ok(contributing.includes(":recyclerview:assembleRelease"));
    assert.ok(contributing.includes(":recyclerview:test"));
    assert.doesNotMatch(contributing, /\bboth README installation examples\b/i);

    const websiteWorkflow = read(".github/workflows/website.yml");
    for (const triggerPath of [
        "CONTRIBUTING.md",
        "SECURITY.md",
        "CODE_OF_CONDUCT.md",
        "THIRD_PARTY.md",
        "benchmark/README.md",
        "adpf/**",
        "layout-compiler/**",
        ".github/ISSUE_TEMPLATE/**",
    ]) {
        assert.ok(
            websiteWorkflow.includes(`"${triggerPath}"`),
            `.github/workflows/website.yml must trigger on ${triggerPath}`,
        );
    }
});

test("CONTRIBUTING.md documents release rollback, abort, and immutable promotion boundary", () => {
    const contributing = read("CONTRIBUTING.md");
    const prepIndex = contributing.indexOf("## Preparing a release");
    const securityIndex = contributing.indexOf("## Security");
    assert.ok(prepIndex !== -1 && securityIndex > prepIndex, "Missing release preparation section");
    const prepSection = contributing.slice(prepIndex, securityIndex);

    const rollbackHeading = "### Rollback, abort, and promotion boundary";
    const rollbackIndex = prepSection.indexOf(rollbackHeading);
    assert.ok(rollbackIndex !== -1, `CONTRIBUTING.md must include "${rollbackHeading}"`);
    const afterHeading = prepSection.slice(rollbackIndex + rollbackHeading.length);
    const nextSubsection = afterHeading.search(/\n#{2,3}\s+/);
    const rollbackSection =
        rollbackHeading +
        (nextSubsection === -1 ? afterHeading : afterHeading.slice(0, nextSubsection));
    const normalizedRollback = rollbackSection.replace(/\s+/g, " ");
    const escapeRegExp = (value) => value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

    assert.match(
        rollbackSection,
        new RegExp(`(?<![A-Za-z0-9._+-])${escapeRegExp(stable)}(?![A-Za-z0-9._+-])`),
        `Rollback section must reference exact current published release ${stable}`,
    );
    assert.ok(
        rollbackSection.includes(coreArtifact) && rollbackSection.includes(bridgeArtifact),
        `Rollback section must name both ${coreArtifact} and ${bridgeArtifact}`,
    );
    assert.ok(
        rollbackSection.includes("scripts/pending_publications.py"),
        "Rollback section must document scripts/pending_publications.py pre-publish verification",
    );
    assert.ok(
        normalizedRollback.includes('gh workflow run release.yml --ref "$tag" -f tag="$tag"'),
        "Rollback section must document safe workflow_dispatch retry for an incomplete tag run",
    );
    assert.match(
        normalizedRollback,
        /Sigstore Rekor/i,
        "Rollback section must mention Sigstore Rekor transparency logs",
    );
    assert.match(
        normalizedRollback,
        /never delete or force-move a pushed version tag/i,
        "Rollback section must forbid deleting or force-moving an observed version tag",
    );
    assert.match(
        normalizedRollback,
        /Maven Central artifacts and Sigstore transparency log entries are immutable/i,
        "Rollback section must state Maven Central and Sigstore immutability",
    );
    assert.ok(
        rollbackSection.includes("CHANGELOG.md"),
        "Rollback section must instruct documenting regressions in CHANGELOG.md",
    );
    assert.ok(
        rollbackSection.includes("scripts/check_version_consistency.py"),
        "Rollback section must document check_version_consistency.py alignment when reverting a promotion PR",
    );
    assert.ok(
        rollbackSection.includes("X.Y.(Z+1)"),
        "Rollback section must document forward patch release recovery (X.Y.(Z+1))",
    );
    const versionTokens =
        rollbackSection.match(
            /(?<![A-Za-z0-9._+-])\d+\.\d+\.\d+(?:[-+.][A-Za-z0-9._+-]+)?(?![A-Za-z0-9._+-])/g,
        ) || [];
    const unguardedVersions = versionTokens.filter((version) => version !== stable);
    assert.deepEqual(
        unguardedVersions,
        [],
        `Found unguarded version literals in CONTRIBUTING.md rollback section: ${unguardedVersions.join(", ")}`,
    );
});
