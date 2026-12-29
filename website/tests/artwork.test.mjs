import assert from "node:assert/strict";
import { hash } from "node:crypto";
import { readdirSync, readFileSync } from "node:fs";
import { test } from "node:test";
import { svgoOptimizer } from "astro/config";
import sharp from "sharp";
import woff2 from "wawoff2";
import catalog from "../.astro/artwork.json" with { type: "json" };
import assetsManifest from "../.astro/assets.json" with { type: "json" };

const expectedPrints = ["light", "arch", "wharf", "spruce", "pool", "stacks"];
const expectedLayouts = ["portrait", "landscape", "grid", "strip", "adaptive"];

test("Astro inlines the SVG fill only for the path inside the group", async () => {
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="2" height="1">
        <style>g > path.accent { fill: #f1a963 }</style>
        <g><path class="accent" d="M0 0H1V1H0Z"/></g>
        <path class="accent" d="M1 0H2V1H1Z" fill="#164b49"/>
    </svg>`;
    const optimizer = svgoOptimizer({ plugins: ["inlineStyles"] });
    const output = await optimizer.optimize(svg, "selector.svg");
    assert.doesNotMatch(output, /<style\b/);
    const pixels = await sharp(Buffer.from(output)).ensureAlpha().raw().toBuffer();
    assert.deepEqual(pixels, Buffer.from("f1a963ff164b49ff", "hex"));
});

test("every responsive crop is a deduplicated, fingerprinted WebP with exact intrinsic dimensions", async () => {
    assert.deepEqual(Object.keys(catalog), expectedPrints);
    const sourceMeta = new Map();
    for (const name of expectedPrints) {
        const meta = await sharp(
            readFileSync("../sample/src/main/res/drawable-nodpi/atlas_" + name + ".webp"),
        ).metadata();
        sourceMeta.set(name, meta);
    }

    for (const [name, layouts] of Object.entries(catalog)) {
        assert.deepEqual(Object.keys(layouts), expectedLayouts, name);
        const source = sourceMeta.get(name);
        for (const [shape, variants] of Object.entries(layouts)) {
            assert.ok(variants.length > 0, `${name} ${shape}`);
            let previous = 0;
            for (const [width, height, version] of variants) {
                assert.match(version, /^[0-9a-f]{12}$/, `${name} ${shape} ${width}`);
                assert.ok(
                    width > previous,
                    `Duplicate or unsorted width ${width} in ${name} ${shape}`,
                );
                assert.ok(
                    width <= source.width,
                    `Upscaled width ${width} > ${source.width} in ${name} ${shape}`,
                );
                assert.ok(
                    height <= source.height,
                    `Upscaled height ${height} > ${source.height} in ${name} ${shape}`,
                );
                previous = width;
                if (shape === "landscape" || shape === "adaptive") {
                    assert.ok(width > height, `Expected landscape dimensions for ${name} ${shape}`);
                } else if (shape === "portrait" || shape === "strip") {
                    assert.ok(height > width, `Expected portrait dimensions for ${name} ${shape}`);
                }
                const file = `dist/assets/${name}-${shape}-${width}-${version}.webp`;
                const bytes = readFileSync(file);
                assert.equal(hash("sha256", bytes).slice(0, 12), version, file);
                const { info } = await sharp(bytes).raw().toBuffer({ resolveWithObject: true });
                assert.equal(info.width, width, file);
                assert.equal(info.height, height, file);
            }
        }
    }

    // High-DPI variants where source pixels exist without upscaling
    const widthsOf = (name, shape) => catalog[name][shape].map(([width]) => width);
    assert.deepEqual(widthsOf("pool", "portrait"), [192, 288, 384, 480, 640, 720]);
    assert.deepEqual(widthsOf("pool", "landscape"), [192, 288, 384, 480, 640, 720]);
    assert.deepEqual(widthsOf("wharf", "landscape"), [192, 288, 384, 480, 570]);
    assert.deepEqual(widthsOf("arch", "landscape"), [192, 288, 384, 480, 510]);
    assert.deepEqual(widthsOf("spruce", "portrait"), [192, 288, 384, 470]);
    assert.deepEqual(widthsOf("light", "portrait"), [192, 288, 384, 480]);
});

test("preview posters and responsive screen thumbnails are fingerprinted, smaller WebPs matching manifest dimensions", async () => {
    const { preview, previews, screens } = assetsManifest;
    assert.deepEqual(preview, previews.stable);
    for (const [track, expectedId] of [
        ["stable", "depth"],
        ["next", "coverflow"],
    ]) {
        const entry = previews[track];
        assert.equal(entry.id, expectedId, track);
        assert.match(entry.file, new RegExp(`^${expectedId}-preview-[0-9a-f]{12}\\.webp$`), track);
        const bytes = readFileSync("dist/assets/" + entry.file);
        const digest = hash("sha256", bytes);
        assert.equal(digest, entry.digest, track);
        assert.equal(entry.file, `${expectedId}-preview-${digest.slice(0, 12)}.webp`, track);
        const { info } = await sharp(bytes).raw().toBuffer({ resolveWithObject: true });
        assert.equal(info.width, entry.width, track);
        assert.equal(info.height, entry.height, track);
        assert.equal(info.width, 390, track);
        assert.equal(info.height, 260, track);
        assert.ok(bytes.length < readFileSync(`dist/motion/${expectedId}.webp`).length, track);
    }
    for (const [name, expectedWidth, expectedHeight] of [
        ["spatial-3d", 360, 800],
        ["compose-showcase-3d", 360, 800],
        ["compose-showcase-carousel", 360, 800],
        ["compose-showcase-deck", 360, 800],
        ["tv-browse-views", 480, 270],
        ["tv-spatial-3d", 480, 270],
        ["tv-card-deck", 480, 270],
        ["tv-browse-compose", 480, 270],
        ["tv-browse-compose-carousel", 480, 270],
    ]) {
        const entry = screens[name];
        assert.ok(entry, `Missing screens manifest entry for ${name}`);
        assert.match(entry.file, new RegExp(`^screen-${name}-[0-9a-f]{12}\\.webp$`), name);
        const bytes = readFileSync("dist/assets/" + entry.file);
        const digest = hash("sha256", bytes);
        assert.equal(digest, entry.digest, name);
        const { info } = await sharp(bytes).raw().toBuffer({ resolveWithObject: true });
        assert.equal(info.width, entry.width, name);
        assert.equal(info.height, entry.height, name);
        assert.equal(info.width, expectedWidth, name);
        assert.equal(info.height, expectedHeight, name);
        assert.ok(bytes.length < readFileSync(`dist/screens/${name}.png`).length, name);
    }
});

// The sfnt table directory starts after a 12-byte header. Each 16-byte record
// names a table and gives the byte offset and length of its payload.
function table(font, tag) {
    const count = font.readUInt16BE(4);
    for (let i = 0; i < count; i++) {
        const entry = 12 + i * 16;
        if (font.toString("ascii", entry, entry + 4) !== tag) continue;
        const offset = font.readUInt32BE(entry + 8);
        return font.subarray(offset, offset + font.readUInt32BE(entry + 12));
    }
    assert.fail("Missing font table " + tag);
}

test("compressed WOFF2 fonts are fingerprinted and preserve Android TTF cmap, name and glyph counts", async () => {
    for (const [key, slug] of [
        ["inter_regular", "inter-regular"],
        ["inter_semibold", "inter-semibold"],
        ["roboto_mono_semibold", "roboto-mono-semibold"],
    ]) {
        const entry = assetsManifest.fonts[key];
        assert.ok(entry, `Missing font manifest entry for ${key}`);
        assert.match(entry.file, new RegExp(`^${slug}-[0-9a-f]{12}\\.woff2$`));
        const source = readFileSync("../sample/src/main/res/font/" + key + ".ttf");
        const packed = readFileSync("dist/assets/" + entry.file);
        const digest = hash("sha256", packed);
        assert.equal(digest, entry.digest, key);
        assert.equal(entry.file, `${slug}-${digest.slice(0, 12)}.woff2`, key);
        assert.ok(packed.length < source.length, key);
        const unpacked = Buffer.from(await woff2.decompress(packed));
        for (const tag of ["cmap", "name"]) {
            assert.deepEqual(table(unpacked, tag), table(source, tag), `${key} ${tag}`);
        }
        assert.equal(
            table(unpacked, "maxp").readUInt16BE(4),
            table(source, "maxp").readUInt16BE(4),
            key,
        );
    }
});

test("dist/assets contains only expected fingerprinted assets and licenses with zero dead files", () => {
    const expected = new Set(["Inter-OFL.txt", "RobotoMono-OFL.txt", "Parchment-LICENSE.txt"]);
    for (const entry of Object.values(assetsManifest.fonts)) expected.add(entry.file);
    for (const entry of Object.values(assetsManifest.previews)) expected.add(entry.file);
    for (const entry of Object.values(assetsManifest.screens)) expected.add(entry.file);
    for (const [name, layouts] of Object.entries(catalog)) {
        for (const [shape, variants] of Object.entries(layouts)) {
            for (const [width, , version] of variants) {
                expected.add(`${name}-${shape}-${width}-${version}.webp`);
            }
        }
    }
    const actual = new Set(readdirSync("dist/assets"));
    assert.ok(!actual.has("light.webp"), "Dead light.webp must not be copied into dist/assets");
    assert.deepEqual(
        [...actual].filter((name) => name.endsWith(".ttf")),
        [],
        "Obsolete .ttf fonts must not be copied into dist/assets",
    );
    assert.deepEqual([...actual].sort(), [...expected].sort());
});

test("homepage hero emits accurate intrinsic width and height attributes for portrait and landscape crops", () => {
    const html = readFileSync("dist/index.html", "utf8");
    const sceneMatch = html.match(/<div[^>]*id="scene"[^>]*>([\s\S]*?)<\/div>/);
    assert.ok(sceneMatch, "Missing #scene in dist/index.html");
    const imgs = [...sceneMatch[1].matchAll(/<img\b([^>]+)>/g)].map(([, body]) => {
        const attrs = {};
        for (const [, k, v] of body.matchAll(/\s+([\w-]+)="([^"]*)"/g)) attrs[k] = v;
        return attrs;
    });
    assert.equal(imgs.length, 3);
    const expectedSlots = [
        ["light", "portrait", "high"],
        ["arch", "landscape", "low"],
        ["wharf", "landscape", "low"],
    ];
    for (const [index, [name, shape, priority]] of expectedSlots.entries()) {
        const img = imgs[index];
        const [w, h, ver] = catalog[name][shape][1];
        assert.equal(img.class, "p-" + name);
        assert.equal(img.fetchpriority, priority);
        assert.equal(Number(img.width), w, `${name} width`);
        assert.equal(Number(img.height), h, `${name} height`);
        if (shape === "landscape") {
            assert.ok(Number(img.width) > Number(img.height), `${name} must be landscape`);
        } else {
            assert.ok(Number(img.height) > Number(img.width), `${name} must be portrait`);
        }
        assert.match(img.src, new RegExp(`/assets/${name}-${shape}-${w}-${ver}\\.webp$`));
    }
});

test("the Compose masonry capture shows the full album with two cropped prints", async () => {
    const { data, info } = await sharp("dist/screens/compose-masonry.png")
        .removeAlpha()
        .raw()
        .toBuffer({ resolveWithObject: true });
    assert.deepEqual([info.width, info.height, info.channels], [904, 1400, 3]);
    function pixel(x, y) {
        const offset = (y * info.width + x) * info.channels;
        return data.toString("hex", offset, offset + 3);
    }
    assert.equal(pixel(72, 289), "fcf9f4", "Views unselected");
    assert.equal(pixel(256, 289), "008577", "Compose selected");
    assert.equal(pixel(72, 415), "fcf9f4", "5 prints unchecked");
    assert.equal(pixel(80, 600), "235d62", "teal Print 01");
    assert.equal(pixel(500, 600), "a54531", "rust Print 02");
    assert.equal(pixel(500, 900), "453f76", "purple Print 03");
    assert.equal(pixel(80, 1290), "995620", "cropped Print 04");
    assert.equal(pixel(500, 1290), "345687", "cropped Print 05");
});
