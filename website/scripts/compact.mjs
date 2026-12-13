import { execFileSync } from "node:child_process";
import { hash } from "node:crypto";
import {
    existsSync,
    mkdirSync,
    readdirSync,
    readFileSync,
    renameSync,
    rmSync,
    statSync,
    unlinkSync,
    writeFileSync,
} from "node:fs";
import { join } from "node:path";
import { demos } from "../src/lib/motion.mjs";

const root = join(import.meta.dirname, "..");
const output = join(root, "public/compact");
const cache = join(root, ".astro");
const manifest = join(cache, "compact.json");
mkdirSync(output, { recursive: true });
mkdirSync(cache, { recursive: true });

const previous = existsSync(manifest) ? JSON.parse(readFileSync(manifest, "utf8")) : {};
const digest = (file) => hash("sha256", readFileSync(file));
const ffmpegVersion = hash("sha256", execFileSync("ffmpeg", ["-version"]));
const recipe = digest(import.meta.filename) + ffmpegVersion;

function compact(id, input) {
    const temp = join(cache, "compact-" + process.pid + ".mp4");
    try {
        execFileSync(
            "ffmpeg",
            [
                "-v",
                "error",
                "-xerror",
                "-nostdin",
                "-abort_on",
                "empty_output",
                "-i",
                input,
                "-map",
                "0:v:0",
                "-an",
                "-vf",
                "scale=648:-2:flags=lanczos:out_range=tv,format=yuv420p",
                "-c:v",
                "libx264",
                "-threads",
                "2",
                "-preset",
                "slow",
                "-crf",
                "23",
                "-g",
                "60",
                "-movflags",
                "+faststart",
                "-y",
                temp,
            ],
            { stdio: ["ignore", "ignore", "inherit"] },
        );
        if (statSync(temp).size >= statSync(input).size) {
            throw new Error(`Compact video for ${id} is not smaller than ${id}.mp4`);
        }
        const outputDigest = digest(temp);
        const file = id + "-" + outputDigest.slice(0, 12) + ".mp4";
        renameSync(temp, join(output, file));
        return { file, digest: outputDigest };
    } finally {
        if (existsSync(temp)) unlinkSync(temp);
    }
}

const current = {};
const expected = new Set();
for (const { id } of demos) {
    const input = join(root, "public/motion", id + ".mp4");
    const key = hash("sha256", recipe + digest(input));
    const saved = previous[id];
    const savedPath = saved?.file ? join(output, saved.file) : "";
    if (
        saved?.key === key &&
        saved.file &&
        saved.file === id + "-" + saved.digest?.slice(0, 12) + ".mp4" &&
        existsSync(savedPath) &&
        digest(savedPath) === saved.digest
    ) {
        current[id] = saved;
        expected.add(saved.file);
        continue;
    }
    console.log("Encoding compact/" + id + ".mp4");
    const encoded = compact(id, input);
    current[id] = { key, file: encoded.file, digest: encoded.digest };
    expected.add(encoded.file);
}

for (const entry of readdirSync(output)) {
    if (!expected.has(entry)) rmSync(join(output, entry), { force: true, recursive: true });
}
writeFileSync(manifest, JSON.stringify(current));
