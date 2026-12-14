import { execFileSync } from "node:child_process";
import { hash } from "node:crypto";
import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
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
const ffmpegRaw = execFileSync("ffmpeg", ["-version"], {
    stdio: ["ignore", "pipe", "inherit"],
});
const ffmpegVersion = hash("sha256", ffmpegRaw);
const recipe = digest(import.meta.filename) + ffmpegVersion;
const filter = [
    "[0:v]fps=15,scale=390:-2:flags=lanczos,split[colors][frames]",
    "[colors]palettegen=max_colors=192[palette]",
    "[frames][palette]paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle",
].join(";");

function encoderIdentity(raw) {
    const lines = raw
        .replace(/\r\n/g, "\n")
        .split("\n")
        .map((line) => line.trim())
        .filter(Boolean);
    const header = lines.slice(0, 2);
    if (header.length < 2 || !header[0].startsWith("ffmpeg version ")) {
        throw new Error("Unexpected ffmpeg -version output");
    }
    const libraries = lines.slice(2).filter((line) => /^lib[a-z]+\s+\d+/i.test(line));
    const signature = [...header, ...libraries].join("\n");
    return {
        version: header[0],
        build: header[1],
        signature,
        digest: hash("sha256", signature),
    };
}

const encoder = encoderIdentity(ffmpegRaw.toString("utf8"));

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
const current = { encoder };
const expected = new Set();
for (const video of videos) {
    const input = join(sources, video);
    const name = video.replace(/\.mp4$/, ".gif");
    expected.add(name);
    const target = join(output, name);
    const key = recipe + encoder.digest + digest(input);
    const saved = previous[name];
    if (
        saved?.key === key &&
        saved.encoder === encoder.digest &&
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
    current[name] = {
        key,
        encoder: encoder.digest,
        digest: hash("sha256", gif),
        duration: durationSeconds(input),
    };
}

for (const name of readdirSync(output)) {
    if (!expected.has(name)) rmSync(join(output, name), { force: true, recursive: true });
}
mkdirSync(cache, { recursive: true });
writeFileSync(manifest, JSON.stringify(current));
