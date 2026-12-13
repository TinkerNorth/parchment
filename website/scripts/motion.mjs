import { execFileSync } from "node:child_process";
import { hash } from "node:crypto";
import {
    existsSync,
    mkdirSync,
    readdirSync,
    readFileSync,
    unlinkSync,
    writeFileSync,
} from "node:fs";
import { join } from "node:path";

const root = join(import.meta.dirname, "..");
const sources = join(root, "public/motion");
const output = join(root, "public/gifs");
const cache = join(root, ".astro");
const manifest = join(cache, "motion.json");
const previous = existsSync(manifest) ? JSON.parse(readFileSync(manifest, "utf8")) : {};
const videos = readdirSync(sources).filter((name) => name.endsWith(".mp4"));
if (!videos.length) throw new Error("No motion clips found in public/motion");

const digest = (path) => hash("sha256", readFileSync(path));
const recipe = digest(import.meta.filename);
const filter = [
    "[0:v]fps=15,scale=390:-2:flags=lanczos,split[colors][frames]",
    "[colors]palettegen=max_colors=192[palette]",
    "[frames][palette]paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle",
].join(";");

function durationSeconds(input) {
    const progress = execFileSync(
        "ffmpeg",
        [
            "-v",
            "error",
            "-xerror",
            "-i",
            input,
            "-map",
            "0:v:0",
            "-f",
            "null",
            "-",
            "-progress",
            "pipe:1",
        ],
        { encoding: "utf8", stdio: ["ignore", "pipe", "inherit"] },
    );
    const last = [...progress.matchAll(/^out_time_us=(\d+)\r?$/gm)].at(-1)?.[1];
    const seconds = Number(last) / 1_000_000;
    if (!(seconds > 0)) throw new Error("No playable duration for " + input);
    return seconds;
}

function encode(input) {
    return execFileSync(
        "ffmpeg",
        [
            "-v",
            "error",
            "-xerror",
            "-abort_on",
            "empty_output",
            "-i",
            input,
            "-filter_complex",
            filter,
            "-loop",
            "0",
            "-f",
            "gif",
            "pipe:1",
        ],
        { stdio: ["ignore", "pipe", "inherit"], maxBuffer: 32 * 1024 * 1024 },
    );
}

mkdirSync(output, { recursive: true });
const current = {};
for (const video of videos) {
    const input = join(sources, video);
    const name = video.replace(/\.mp4$/, ".gif");
    const target = join(output, name);
    const key = recipe + digest(input);
    const saved = previous[name];
    if (
        saved?.key === key &&
        saved.duration > 0 &&
        existsSync(target) &&
        digest(target) === saved.digest
    ) {
        current[name] = saved;
        continue;
    }
    console.log(`Generating gifs/${name}`);
    const gif = encode(input);
    writeFileSync(target, gif);
    current[name] = { key, digest: hash("sha256", gif), duration: durationSeconds(input) };
}

for (const name of readdirSync(output)) {
    if (!name.endsWith(".gif") || current[name] || !previous[name]) continue;
    const target = join(output, name);
    if (digest(target) === previous[name].digest) unlinkSync(target);
}
mkdirSync(cache, { recursive: true });
writeFileSync(manifest, JSON.stringify(current));
