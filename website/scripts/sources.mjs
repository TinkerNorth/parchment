import { execFileSync, spawnSync } from "node:child_process";
import { nextRef, releaseRef, repo, stable } from "../src/lib/paths.mjs";

const tag = "refs/tags/" + stable;
for (const ref of [tag, nextRef]) {
    if (spawnSync("git", ["cat-file", "-e", ref + "^{commit}"]).status === 0) continue;
    const target = ref === tag ? tag + ":" + tag : nextRef;
    execFileSync("git", ["fetch", "--no-tags", repo + ".git", target], { stdio: "inherit" });
}

const tagCommit = execFileSync("git", ["rev-parse", tag + "^{commit}"], {
    encoding: "utf8",
}).trim();
if (tagCommit !== releaseRef)
    throw Error("Release tag " + stable + " does not match versions.json");
