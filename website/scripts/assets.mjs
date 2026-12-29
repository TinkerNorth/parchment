import { hash } from "node:crypto";
import {
    copyFileSync,
    existsSync,
    mkdirSync,
    readdirSync,
    readFileSync,
    rmSync,
    writeFileSync,
} from "node:fs";
import { join } from "node:path";
import sharp from "sharp";
import woff2 from "wawoff2";
import { demosForTrack } from "../src/lib/motion.mjs";

const root = join(import.meta.dirname, "..");
const assets = join(root, "public/assets");
const app = join(root, "../sample/src/main");
const cache = join(root, ".astro");
const cacheManifest = join(cache, "assets-cache.json");

mkdirSync(assets, { recursive: true });
mkdirSync(cache, { recursive: true });

const digestBytes = (bytes) => hash("sha256", bytes);
const digestFile = (path) => digestBytes(readFileSync(path));
const packageVersion = (pkg) =>
    JSON.parse(readFileSync(join(root, "node_modules", pkg, "package.json"), "utf8")).version;
const recipe = digestBytes(
    Buffer.from(
        [digestFile(import.meta.filename), packageVersion("sharp"), packageVersion("wawoff2")].join(
            ":",
        ),
    ),
);

const previous = existsSync(cacheManifest) ? JSON.parse(readFileSync(cacheManifest, "utf8")) : {};
const currentCache = { fonts: {}, prints: {}, previews: {}, screens: {} };
const expected = new Set();

function cachedFileMatches(file, expectedDigest) {
    if (!file || !expectedDigest) return false;
    const target = join(assets, file);
    return existsSync(target) && digestFile(target) === expectedDigest;
}

const fontSpecs = [
    ["inter_regular", "inter-regular"],
    ["inter_semibold", "inter-semibold"],
    ["roboto_mono_semibold", "roboto-mono-semibold"],
];
const fontsManifest = {};
for (const [key, slug] of fontSpecs) {
    const sourcePath = join(app, "res/font", key + ".ttf");
    const inputKey = recipe + ":" + digestFile(sourcePath);
    const saved = previous.fonts?.[key];
    if (saved?.key === inputKey && cachedFileMatches(saved.file, saved.digest)) {
        fontsManifest[key] = { file: saved.file, digest: saved.digest };
        currentCache.fonts[key] = saved;
        expected.add(saved.file);
        continue;
    }
    const output = Buffer.from(await woff2.compress(readFileSync(sourcePath)));
    const fullDigest = digestBytes(output);
    const file = slug + "-" + fullDigest.slice(0, 12) + ".woff2";
    writeFileSync(join(assets, file), output);
    fontsManifest[key] = { file, digest: fullDigest };
    currentCache.fonts[key] = { key: inputKey, file, digest: fullDigest };
    expected.add(file);
}

for (const name of ["Inter-OFL.txt", "RobotoMono-OFL.txt"]) {
    copyFileSync(join(app, "assets/licenses", name), join(assets, name));
    expected.add(name);
}
copyFileSync(join(root, "../LICENSE"), join(assets, "Parchment-LICENSE.txt"));
expected.add("Parchment-LICENSE.txt");

// Keep enough height for the tallest use of each slot across the CSS breakpoints.
const layouts = {
    portrait: { height: 1.63, widths: [192, 288, 384, 480, 640, 720] },
    landscape: { height: 0.82, widths: [192, 288, 384, 480, 640, 720] },
    grid: { height: 1.22, widths: [128, 192, 288, 384, 576] },
    strip: { height: 2.5, widths: [128, 192, 288, 384, 576] },
    adaptive: { height: 0.71, widths: [96, 144, 192, 256, 384] },
};
const prints = { light: 0.05, arch: 0.36, wharf: 0.36, spruce: 0.33, pool: 0.33, stacks: 0.33 };

function targetWidths(sourceWidth, configured) {
    const widths = [];
    for (const target of configured) {
        if (target <= sourceWidth) widths.push(target);
    }
    const largestConfigured = configured.at(-1);
    const largestSelected = widths.at(-1) ?? 0;
    if (
        largestConfigured > sourceWidth &&
        (widths.length === 0 || sourceWidth - largestSelected >= 24)
    ) {
        widths.push(sourceWidth);
    }
    return widths;
}

const catalog = {};
for (const [name, focus] of Object.entries(prints)) {
    const sourcePath = join(app, "res/drawable-nodpi", "atlas_" + name + ".webp");
    const source = readFileSync(sourcePath);
    const inputKey = recipe + ":" + digestBytes(source);
    const saved = previous.prints?.[name];
    if (
        saved?.key === inputKey &&
        saved.catalog &&
        saved.files?.length > 0 &&
        saved.files.every(({ file, digest }) => cachedFileMatches(file, digest))
    ) {
        catalog[name] = saved.catalog;
        currentCache.prints[name] = saved;
        for (const { file } of saved.files) expected.add(file);
        continue;
    }

    const photo = sharp(source);
    const { width, height } = await photo.metadata();
    const printCatalog = {};
    const printFiles = [];
    for (const [layout, slot] of Object.entries(layouts)) {
        const crop = Math.min(height, Math.ceil(width * slot.height));
        const top = Math.round((height - crop) * (layout === "adaptive" ? 0.3 : focus));
        const region = photo.clone().extract({ top, left: 0, width, height: crop });
        const variants = [];
        for (const pixels of targetWidths(width, slot.widths)) {
            let output;
            let outWidth;
            let outHeight;
            if (pixels === width && crop === height) {
                output = source;
                outWidth = width;
                outHeight = height;
            } else {
                const encoded = await region
                    .clone()
                    .resize({ width: pixels })
                    .webp({ quality: 84, effort: 5, smartSubsample: true })
                    .toBuffer({ resolveWithObject: true });
                output = encoded.data;
                outWidth = encoded.info.width;
                outHeight = encoded.info.height;
            }
            const fullDigest = digestBytes(output);
            const version = fullDigest.slice(0, 12);
            const file = name + "-" + layout + "-" + outWidth + "-" + version + ".webp";
            writeFileSync(join(assets, file), output);
            variants.push([outWidth, outHeight, version]);
            printFiles.push({ file, digest: fullDigest });
            expected.add(file);
        }
        printCatalog[layout] = variants;
    }
    catalog[name] = printCatalog;
    currentCache.prints[name] = { key: inputKey, catalog: printCatalog, files: printFiles };
}

const previewTracks = {
    stable: demosForTrack(false)[0].id,
    next: demosForTrack(true)[0].id,
};
const previewsManifest = {};
for (const [track, id] of Object.entries(previewTracks)) {
    const posterSource = join(root, "public/motion", id + ".webp");
    const previewKey = recipe + ":" + id + ":" + digestFile(posterSource);
    const saved = previous.previews?.[track] ?? (track === "stable" ? previous.preview : undefined);
    if (saved?.key === previewKey && cachedFileMatches(saved.file, saved.digest)) {
        const { file, width, height, digest } = saved;
        previewsManifest[track] = { id, file, width, height, digest };
        currentCache.previews[track] = saved;
        expected.add(file);
        continue;
    }
    const encoded = await sharp(posterSource)
        .resize(390)
        .webp({ quality: 72, effort: 5 })
        .toBuffer({ resolveWithObject: true });
    const fullDigest = digestBytes(encoded.data);
    const file = id + "-preview-" + fullDigest.slice(0, 12) + ".webp";
    writeFileSync(join(assets, file), encoded.data);
    previewsManifest[track] = {
        id,
        file,
        width: encoded.info.width,
        height: encoded.info.height,
        digest: fullDigest,
    };
    currentCache.previews[track] = { key: previewKey, ...previewsManifest[track] };
    expected.add(file);
}

const previewScreens = [
    ["spatial-3d", 360],
    ["compose-showcase-3d", 360],
    ["compose-showcase-carousel", 360],
    ["compose-showcase-deck", 360],
    ["tv-browse-views", 480],
    ["tv-spatial-3d", 480],
    ["tv-card-deck", 480],
    ["tv-browse-compose", 480],
    ["tv-browse-compose-carousel", 480],
];
const screensManifest = {};
for (const [name, targetWidth] of previewScreens) {
    const sourcePath = join(root, "public/screens", name + ".png");
    const screenKey = recipe + ":screen:" + name + ":" + targetWidth + ":" + digestFile(sourcePath);
    const saved = previous.screens?.[name];
    if (saved?.key === screenKey && cachedFileMatches(saved.file, saved.digest)) {
        const { file, width, height, digest } = saved;
        screensManifest[name] = { file, width, height, digest };
        currentCache.screens[name] = saved;
        expected.add(file);
        continue;
    }
    const encoded = await sharp(sourcePath)
        .resize(targetWidth)
        .webp({ quality: 78, effort: 5 })
        .toBuffer({ resolveWithObject: true });
    const fullDigest = digestBytes(encoded.data);
    const file = "screen-" + name + "-" + fullDigest.slice(0, 12) + ".webp";
    writeFileSync(join(assets, file), encoded.data);
    screensManifest[name] = {
        file,
        width: encoded.info.width,
        height: encoded.info.height,
        digest: fullDigest,
    };
    currentCache.screens[name] = { key: screenKey, ...screensManifest[name] };
    expected.add(file);
}

for (const entry of readdirSync(assets)) {
    if (!expected.has(entry)) rmSync(join(assets, entry), { force: true, recursive: true });
}

writeFileSync(join(cache, "artwork.json"), JSON.stringify(catalog));
writeFileSync(
    join(cache, "assets.json"),
    JSON.stringify({
        fonts: fontsManifest,
        preview: previewsManifest.stable,
        previews: previewsManifest,
        screens: screensManifest,
    }),
);
writeFileSync(cacheManifest, JSON.stringify(currentCache));
