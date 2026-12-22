import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { cpSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import versions from "../versions.json" with { type: "json" };
import {
    checkWorkingTree,
    extractAdaptiveSection,
    extractChangelogSection,
    extractComposeShelf,
    rewriteNextBridge,
} from "../src/lib/guides.mjs";
import {
    artifactGroup,
    availabilityLabel,
    bridgeArtifact,
    coreArtifact,
    eyebrowLabel,
    localVersion,
    nextRef,
    published,
    sampleCheckout,
    sampleTrackLabel,
    stable,
    trackLabel,
    trackName,
} from "../src/lib/paths.mjs";
import { renderTutorial } from "../src/lib/tutorials.mjs";
import { tutorial } from "../scripts/tutorial.mjs";
import { gradleInvocation, pythonCommand, runPreview } from "./consumer/preview.mjs";

const repoRoot = fileURLToPath(new URL("../../", import.meta.url));

function copyMinimalTree() {
    const dir = mkdtempSync(join(tmpdir(), "parchment-drift-"));
    for (const rel of [
        "docs/USAGE.md",
        "docs/ADAPTER_UPDATES.md",
        "docs/TESTING.md",
        "recyclerview/README.md",
        "examples/compose/README.md",
        "CHANGELOG.md",
        "website/src/content",
    ]) {
        cpSync(join(repoRoot, rel), join(dir, rel), { recursive: true });
    }
    return dir;
}

test("manifest helpers derive labels, coordinates and checkout commands consistently", () => {
    const expectedPublished = new Intl.DateTimeFormat("en-US", {
        dateStyle: "long",
        timeZone: "UTC",
    }).format(new Date(versions.stable.published + "T00:00:00Z"));
    assert.equal(trackName(false), stable);
    assert.equal(trackName(true), versions.next.label);
    assert.equal(trackLabel(false), `${stable} · ${versions.stable.label}`);
    assert.equal(trackLabel(true), `${versions.next.label} · ${versions.next.status}`);
    assert.equal(eyebrowLabel(false), `Parchment ${stable}`);
    assert.equal(eyebrowLabel(true), trackLabel(true));
    assert.equal(availabilityLabel(false), `Available in ${stable}`);
    assert.equal(availabilityLabel(true), trackLabel(true));
    assert.equal(sampleTrackLabel(false), stable);
    assert.equal(sampleTrackLabel(true), versions.next.status.toLowerCase());
    assert.equal(published, expectedPublished);
    assert.ok(sampleCheckout(false).includes(`git checkout --detach ${stable}`));
    assert.ok(!sampleCheckout(false).includes("git fetch origin"));
    assert.ok(sampleCheckout(true).includes(`git fetch origin ${nextRef}`));
    assert.ok(sampleCheckout(true).includes(`git checkout --detach ${nextRef}`));
});

test("renderTutorial expands all manifest placeholders and rejects unknown fields", () => {
    const rendered = renderTutorial(
        "{{stable}}|{{nextRef}}|{{localVersion}}|{{group}}|{{core}}|{{bridge}}|{{sampleCheckoutNext}}",
    );
    assert.equal(
        rendered,
        `${stable}|${nextRef}|${localVersion}|${artifactGroup}|${coreArtifact}|${bridgeArtifact}|${sampleCheckout(true)}`,
    );
    assert.throws(() => renderTutorial("{{doesNotExist}}"), /Unknown field doesNotExist/);
    const nextStart = tutorial("next", "start");
    assert.ok(nextStart.includes(sampleCheckout(true)));
    assert.ok(nextStart.includes(`${coreArtifact}:${localVersion}`));
    assert.ok(nextStart.includes(`${bridgeArtifact}:${localVersion}`));
});

test("working-tree drift check passes on the repository and catches guide or changelog drift", () => {
    const summary = checkWorkingTree(repoRoot);
    assert.ok(summary.usageHeadings >= 46);
    assert.equal(summary.docs, 4);
    assert.equal(summary.tutorials, 6);

    const copy = copyMinimalTree();
    try {
        assert.ok(checkWorkingTree(copy).usageHeadings >= 46);

        const usagePath = join(copy, "docs/USAGE.md");
        const usage = readFileSync(usagePath, "utf8");
        writeFileSync(usagePath, usage + "\n### Unclassified drift section\nBody.\n");
        assert.throws(
            () => checkWorkingTree(copy),
            /Unclassified working-tree guide in docs\/USAGE\.md: unclassified-drift-section/,
        );

        writeFileSync(usagePath, usage.replace("**Adaptive grids.**", "Adaptive grids:"));
        assert.throws(() => checkWorkingTree(copy), /Missing \*\*Adaptive grids\.\*\*/);
        writeFileSync(usagePath, usage);

        const bridgePath = join(copy, "recyclerview/README.md");
        const bridge = readFileSync(bridgePath, "utf8");
        writeFileSync(bridgePath, "# Bridge\n\nNo installation block.\n");
        assert.throws(() => checkWorkingTree(copy), /missing the expected local installation/);
        writeFileSync(bridgePath, bridge + `\nLeaked ${bridgeArtifact}:${stable}\n`);
        assert.throws(() => checkWorkingTree(copy), /still contains/);
        writeFileSync(bridgePath, bridge);

        const composePath = join(copy, "examples/compose/README.md");
        const gallery = "# Parchment examples in Compose\n\n## Run the gallery\n\nLaunch.\n";
        const shelf = "\n## A horizontal shelf\n\nEmbedded AndroidView.\n";
        for (const body of [
            gallery,
            gallery + shelf + shelf,
            "# A Parchment shelf in Compose\n\nOld.\n" + shelf,
            gallery + "\n## A horizontal shelf\n\n## More\n\nOther examples.\n",
        ]) {
            writeFileSync(composePath, body);
            assert.throws(() => checkWorkingTree(copy), /Compose shelf section/);
        }
        writeFileSync(composePath, gallery + shelf);

        const changelogPath = join(copy, "CHANGELOG.md");
        const changelog = readFileSync(changelogPath, "utf8");
        writeFileSync(changelogPath, "# Changelog\n\n## [Unreleased]\n\n- Change.\n");
        assert.throws(() => checkWorkingTree(copy), new RegExp(`Missing \\[${stable}\\]`));
        writeFileSync(changelogPath, changelog);

        const tutorialPath = join(copy, "website/src/content/next/start.md");
        const nextGuide = readFileSync(tutorialPath, "utf8");
        writeFileSync(tutorialPath, nextGuide + "\n{{unknownPlaceholder}}\n");
        assert.throws(() => checkWorkingTree(copy), /Unknown field unknownPlaceholder/);
    } finally {
        rmSync(copy, { recursive: true, force: true });
    }
});

test("the Compose shelf can lead the README or follow the gallery", () => {
    const body = "Embedded AndroidView.\n\n### Lifecycle\n\nDetach the adapter.";
    const run = "## Run the gallery\n\n```sh\nadb install gallery.apk\n```";
    for (const header of [
        "# A Parchment shelf in Compose",
        `# Parchment examples in Compose\n\n${run}\n\n## A horizontal shelf`,
    ]) {
        assert.equal(extractComposeShelf(`${header}\n\n${body}\n\n## Other\n\nMore.`), body);
    }
});

test("guide helpers handle adaptive, changelog and next-bridge transforms", () => {
    assert.equal(
        extractAdaptiveSection("Intro\n**Adaptive grids.** Auto columns.\n**Next.**"),
        "Auto columns.",
    );
    assert.equal(
        extractChangelogSection(
            `## [9.9.9] - In preparation\n\n- Pending\n\n## [${stable}] - ${versions.stable.published}\n\n- Shipped\n`,
            true,
        ),
        "- Pending",
    );
    assert.equal(
        extractChangelogSection(
            `# Changelog\n\n## [Unreleased]\n\n## [9.9.9] - In preparation\n\n- Candidate note\n\n## [${stable}] - ${versions.stable.published}\n\n- Shipped\n`,
            true,
        ),
        "- Candidate note",
    );
    assert.equal(
        extractChangelogSection(
            `# Changelog\n\n## [${stable}] - In preparation\n\n- Shipped\n`,
            false,
        ),
        "- Shipped",
    );
    assert.throws(
        () =>
            extractChangelogSection(
                `# Changelog\n\n## [${stable}] - In preparation\n\n- Shipped\n`,
                true,
            ),
        /Missing \[Unreleased\] or In preparation/,
    );
    assert.throws(
        () =>
            extractChangelogSection(
                `# Changelog\n\n## [Unreleased]\n\n## [${stable}] - In preparation\n\n- Shipped\n`,
                true,
            ),
        /Empty upcoming release notes/,
    );
    assert.throws(
        () =>
            extractChangelogSection(
                `# Changelog\n\n## [${stable}] - ${versions.stable.published}\n\n- Mentioned [9.9.9] - In preparation in prose.\n`,
                true,
            ),
        /Missing \[Unreleased\] or In preparation/,
    );
    assert.throws(
        () =>
            extractChangelogSection(
                `# Changelog\n\n## [Unreleased]\n\n## [${stable}] - ${versions.stable.published}\n\n- Shipped\n`,
                true,
            ),
        /Empty upcoming release notes/,
    );
    const rewritten = rewriteNextBridge(
        `Use local. To install the published bridge, add \`implementation("${bridgeArtifact}:${stable}")\`. To try both\nMaven artifacts locally, run \`./gradlew\`. The optional artifact ID is \`x\`, with the\nsame version as the core artifact. Done.`,
    );
    assert.ok(!rewritten.includes(stable));
    assert.ok(rewritten.includes("/next/guides/start/#test-a-feature-from-your-own-app"));
});

test("preview verifies companions only on request, using the extracted Next revision", () => {
    const verifier = "scripts/verify_compose_consumer.py";
    for (const offline of [[], ["--offline"]]) {
        for (const verify of [false, true]) {
            const options = verify ? [...offline, "--verify-companions"] : offline;
            const calls = [];
            runPreview(options, (command, args, { cwd }) => calls.push({ command, args, cwd }));
            const [archive, extract, stage, guides, ...companions] = calls;
            assert.equal(archive.command, "git");
            assert.equal(archive.args[0], "archive");
            assert.equal(archive.args.at(-1), nextRef);
            const source = extract.args.at(-1);
            assert.equal(extract.command, "tar");
            assert.deepEqual(extract.args, ["-xf", archive.args.at(-2), "-C", source]);
            assert.notEqual(source, repoRoot);
            assert.equal(stage.cwd, source);
            assert.equal(stage.args.includes("--offline"), offline.length > 0);
            assert.equal(guides.cwd, repoRoot);
            assert.ok(guides.args.includes("website/tests/consumer/check.py"));
            assert.equal(guides.args.includes("--offline"), offline.length > 0);
            assert.equal(guides.args.includes("--verify-companions"), false);
            const expected = {
                command: pythonCommand(process.platform),
                args: ["-B", verifier, ...offline],
                cwd: source,
            };
            assert.deepEqual(companions, verify ? [expected] : []);
        }
    }
});

test("a failed companion check fails the preview", () => {
    assert.throws(
        () =>
            runPreview(["--verify-companions"], (_, args) => {
                if (args.includes("scripts/verify_compose_consumer.py")) throw Error("bad archive");
            }),
        /bad archive/,
    );
});

test("the website examples job opts into the pinned companion verifier", () => {
    const workflow = readFileSync(join(repoRoot, ".github/workflows/website.yml"), "utf8");
    const examples = workflow.split(/\r?\n  examples:\r?\n/)[1].split(/\r?\n  deploy:\r?\n/)[0];
    assert.match(
        examples,
        /^ +run: node website\/tests\/consumer\/preview\.mjs --verify-companions$/m,
    );
});

test("tutorial CLI works when invoked through a symlink and preview resolves cross-platform commands", () => {
    const dir = mkdtempSync(join(tmpdir(), "parchment-link-"));
    try {
        const linked = join(dir, "tutorial-link.mjs");
        symlinkSync(fileURLToPath(new URL("../scripts/tutorial.mjs", import.meta.url)), linked);
        const output = execFileSync(process.execPath, [linked, "stable", "start"], {
            encoding: "utf8",
        });
        assert.equal(output, tutorial("stable", "start"));
    } finally {
        rmSync(dir, { recursive: true, force: true });
    }

    assert.deepEqual(gradleInvocation("win32", ["--offline"], {}), {
        command: "cmd.exe",
        args: ["/d", "/s", "/c", "gradlew.bat", "--offline"],
    });
    assert.deepEqual(
        gradleInvocation("win32", ["--offline"], { ComSpec: "C:\\Windows\\System32\\cmd.exe" }),
        {
            command: "C:\\Windows\\System32\\cmd.exe",
            args: ["/d", "/s", "/c", "gradlew.bat", "--offline"],
        },
    );
    const retryScript = fileURLToPath(
        new URL("../../scripts/gradle-with-maven-retry.sh", import.meta.url),
    );
    assert.deepEqual(gradleInvocation("linux", ["--offline"], {}), {
        command: "bash",
        args: [retryScript, "--offline"],
    });
    assert.deepEqual(gradleInvocation("darwin", [":library:publishToMavenLocal"], {}), {
        command: "bash",
        args: [retryScript, ":library:publishToMavenLocal"],
    });
    assert.equal(pythonCommand("win32", {}), "python");
    assert.equal(pythonCommand("linux", {}), "python3");
    assert.equal(pythonCommand("win32", { PYTHON: "py-custom" }), "py-custom");
});
