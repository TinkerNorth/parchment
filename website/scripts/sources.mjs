import { execFileSync, spawnSync } from "node:child_process";
import { nextRef, repo, stable } from "../src/lib/paths.mjs";

const tag = "refs/tags/" + stable;
for (const ref of [tag, nextRef]) {
    if (spawnSync("git", ["cat-file", "-e", ref + "^{commit}"]).status === 0) continue;
    const target = ref === tag ? tag + ":" + tag : nextRef;
    execFileSync("git", ["fetch", "--no-tags", repo + ".git", target], { stdio: "inherit" });
}
