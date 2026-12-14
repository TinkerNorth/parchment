// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, realpathSync, rmSync } from "node:fs";
import { devNull, tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { tutorial } from "../../scripts/tutorial.mjs";
import { localVersion, nextRef, sampleCheckout } from "../../src/lib/paths.mjs";

const REPO_ROOT = fileURLToPath(new URL("../../../", import.meta.url));
const GRADLE_RETRY = join(REPO_ROOT, "scripts", "gradle-with-maven-retry.sh");

export function gradleInvocation(platform, args, env = process.env) {
    if (platform === "win32") {
        return {
            command: env.ComSpec || "cmd.exe",
            args: ["/d", "/s", "/c", "gradlew.bat", ...args],
        };
    }
    return { command: "bash", args: [GRADLE_RETRY, ...args] };
}

export function pythonCommand(platform, env = process.env) {
    return env.PYTHON || (platform === "win32" ? "python" : "python3");
}

function main() {
    const root = fileURLToPath(new URL("../../../", import.meta.url));
    const setup = tutorial("next", "start");
    const version = setup.match(/-PVERSION_NAME=(\d+\.\d+\.\d+-local)\b/)?.[1];
    if (version !== localVersion || !setup.includes(sampleCheckout(true))) {
        throw Error("Check the preview version and checkout commands in the setup guide");
    }
    const offline = process.argv.includes("--offline") ? ["--offline"] : [];
    const directory = mkdtempSync(join(tmpdir(), "parchment-preview-"));
    const source = join(directory, "source");
    const archive = join(directory, "source.tar");
    const repository = join(directory, "dev-maven");
    const env = { ...process.env, GIT_CONFIG_GLOBAL: devNull };
    const run = (cwd, command, ...args) =>
        execFileSync(command, args, { cwd, env, stdio: "inherit" });

    try {
        mkdirSync(source, { recursive: true });
        run(root, "git", "archive", "--format=tar", "--output", archive, nextRef);
        run(root, "tar", "-xf", archive, "-C", source);
        const gradle = gradleInvocation(process.platform, [
            "--no-daemon",
            ...offline,
            "--max-workers=2",
            "-PVERSION_NAME=" + version,
            "-Dmaven.repo.local=" + repository,
            ":library:publishToMavenLocal",
            ":recyclerview:publishToMavenLocal",
        ]);
        run(source, gradle.command, ...gradle.args);
        run(
            root,
            pythonCommand(process.platform),
            "-B",
            "website/tests/consumer/check.py",
            "--preview",
            "--repository",
            repository,
            ...offline,
        );
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
}

if (
    process.argv[1] &&
    realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))
) {
    main();
}
