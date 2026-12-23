// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, realpathSync, rmSync } from "node:fs";
import { devNull, tmpdir } from "node:os";
import { delimiter, join } from "node:path";
import { fileURLToPath } from "node:url";
import { tutorial } from "../../scripts/tutorial.mjs";
import { localVersion, nextRef, sampleCheckout } from "../../src/lib/paths.mjs";

const REPO_ROOT = fileURLToPath(new URL("../../../", import.meta.url));
const GRADLE_RETRY = join(REPO_ROOT, "scripts", "gradle-with-maven-retry.sh");
const STARTER_APK = "examples/compose/starter/build/outputs/apk/debug/starter-debug.apk";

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

function analyzerEnvironment(env) {
    const sdk = env.ANDROID_HOME || env.ANDROID_SDK_ROOT;
    if (!sdk) return env;
    const tools = join(sdk, "cmdline-tools", "latest", "bin");
    const path = [env.PATH, tools].filter(Boolean).join(delimiter);
    return { ...env, PATH: path };
}

export function runPreview(options, execute = execFileSync, environment = process.env) {
    const setup = tutorial("next", "start");
    const version = setup.match(/-PVERSION_NAME=(\d+\.\d+\.\d+-local)\b/)?.[1];
    if (version !== localVersion || !setup.includes(sampleCheckout(true))) {
        throw Error("Check the preview version and checkout commands in the setup guide");
    }
    const offline = options.includes("--offline") ? ["--offline"] : [];
    const directory = mkdtempSync(join(tmpdir(), "parchment-preview-"));
    const source = join(directory, "source");
    const archive = join(directory, "source.tar");
    const repository = join(directory, "dev-maven");
    const env = { ...environment, GIT_CONFIG_GLOBAL: devNull };
    const python = pythonCommand(process.platform, env);
    function run(cwd, command, ...args) {
        execute(command, args, { cwd, env, stdio: "inherit" });
    }
    function gradle(...tasks) {
        const args = ["--no-daemon", ...offline, "--max-workers=2", ...tasks];
        const invocation = gradleInvocation(process.platform, args, env);
        run(source, invocation.command, ...invocation.args);
    }

    try {
        mkdirSync(source, { recursive: true });
        run(REPO_ROOT, "git", "archive", "--format=tar", "--output", archive, nextRef);
        run(REPO_ROOT, "tar", "-xf", archive, "-C", source);
        gradle(
            "-PVERSION_NAME=" + version,
            "-Dmaven.repo.local=" + repository,
            ":library:publishToMavenLocal",
            ":recyclerview:publishToMavenLocal",
        );
        run(
            REPO_ROOT,
            python,
            "-B",
            "website/tests/consumer/check.py",
            "--preview",
            "--repository",
            repository,
            ...offline,
        );
        if (options.includes("--verify-companions")) {
            run(source, python, "-B", "scripts/verify_compose_consumer.py", ...offline);
            gradle(
                "-p",
                "examples/compose",
                ":starter:checkStarterInputs",
                ":starter:assembleDebug",
            );
            execute(python, ["-B", "scripts/check_starter_apk.py", STARTER_APK], {
                cwd: source,
                env: analyzerEnvironment(env),
                stdio: "inherit",
            });
        }
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
}

if (
    process.argv[1] &&
    realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))
) {
    runPreview(process.argv.slice(2));
}
