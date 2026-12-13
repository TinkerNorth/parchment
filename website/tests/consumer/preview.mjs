import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { nextRef, previewVersion } from "../../src/lib/paths.mjs";

const root = fileURLToPath(new URL("../../../", import.meta.url));
const setup = readFileSync(new URL("../../src/content/next/start.md", import.meta.url), "utf8");
const version = setup.match(/-PVERSION_NAME=(\d+\.\d+\.\d+-local)\b/)?.[1];
if (!version || version !== previewVersion || !setup.includes("git checkout --detach " + nextRef))
    throw Error("Check the preview version and checkout commands in the setup guide");
const offline = process.argv.includes("--offline") ? ["--offline"] : [];
const directory = mkdtempSync(join(tmpdir(), "parchment-preview-"));
const branch = join(directory, "source");
const repository = join(directory, "dev-maven");
const env = { ...process.env, GIT_CONFIG_GLOBAL: "/dev/null" };
const run = (cwd, command, ...args) =>
    execFileSync(command, args, { cwd, env, stdio: "inherit" });

try {
    run(root, "git", "worktree", "add", "--detach", branch, nextRef);
    try {
        run(
            branch,
            process.platform === "win32" ? "gradlew.bat" : "./gradlew",
            "--no-daemon",
            ...offline,
            "--max-workers=2",
            "-PVERSION_NAME=" + version,
            "-Dmaven.repo.local=" + repository,
            ":library:publishToMavenLocal",
            ":recyclerview:publishToMavenLocal",
        );
        run(
            root,
            "python3",
            "-B",
            "website/tests/consumer/check.py",
            "--preview",
            "--repository",
            repository,
            ...offline,
        );
    } finally {
        run(root, "git", "worktree", "remove", branch);
    }
} finally {
    rmSync(directory, { recursive: true, force: true });
}
