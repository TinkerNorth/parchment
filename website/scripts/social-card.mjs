import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { chromium } from "@playwright/test";

const websiteDir = fileURLToPath(new URL("../", import.meta.url));
const appDir = fileURLToPath(new URL("../../sample/src/main/", import.meta.url));
const outputPath = websiteDir + "public/social-card.png";

const dataUri = (path, mime) => `data:${mime};base64,${readFileSync(path).toString("base64")}`;

const fonts = {
    regular: dataUri(appDir + "res/font/inter_regular.ttf", "font/ttf"),
    semibold: dataUri(appDir + "res/font/inter_semibold.ttf", "font/ttf"),
    mono: dataUri(appDir + "res/font/roboto_mono_semibold.ttf", "font/ttf"),
};
const mark = dataUri(websiteDir + "public/mark.svg", "image/svg+xml");
const prints = {
    light: dataUri(appDir + "res/drawable-nodpi/atlas_light.webp", "image/webp"),
    arch: dataUri(appDir + "res/drawable-nodpi/atlas_arch.webp", "image/webp"),
    wharf: dataUri(appDir + "res/drawable-nodpi/atlas_wharf.webp", "image/webp"),
};

const html = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8" />
<style>
@font-face { font-family: Inter; src: url("${fonts.regular}") format("truetype"); font-weight: 400; }
@font-face { font-family: Inter; src: url("${fonts.semibold}") format("truetype"); font-weight: 600 700; }
@font-face { font-family: Mono; src: url("${fonts.mono}") format("truetype"); font-weight: 600; }
* { box-sizing: border-box; margin: 0; padding: 0; }
html, body { width: 1200px; height: 630px; overflow: hidden; }
body {
    background: linear-gradient(135deg, #fbfaf6 0%, #f4f2e8 100%);
    color: #132f36;
    font-family: Inter, sans-serif;
    -webkit-font-smoothing: antialiased;
    padding: 24px;
}
.card {
    width: 100%;
    height: 100%;
    border: 1.5px solid #d7dfd9;
    border-radius: 26px;
    background: #fffefa;
    box-shadow: 0 14px 32px rgba(19, 47, 54, 0.06);
    padding: 46px 52px;
    display: grid;
    grid-template-columns: 1.18fr 0.82fr;
    gap: 44px;
    align-items: stretch;
    overflow: hidden;
}
.copy {
    display: flex;
    flex-direction: column;
    justify-content: space-between;
    min-height: 0;
}
.top {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
}
.brand {
    display: flex;
    align-items: center;
    gap: 15px;
    font-size: 30px;
    font-weight: 600;
    letter-spacing: -0.025em;
    color: #132f36;
}
.brand img {
    width: 52px;
    height: 52px;
    display: block;
}
.pill {
    display: inline-flex;
    align-items: center;
    gap: 9px;
    padding: 8px 15px;
    border-radius: 999px;
    background: #e3eee9;
    color: #12605b;
    font-family: Mono, monospace;
    font-size: 13px;
    letter-spacing: 0.07em;
    text-transform: uppercase;
}
.dot {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: #12605b;
}
.main {
    display: flex;
    flex-direction: column;
    gap: 20px;
}
h1 {
    font-family: Georgia, "Times New Roman", serif;
    font-weight: 400;
    font-size: 64px;
    line-height: 1.03;
    letter-spacing: -0.025em;
    color: #132f36;
}
h1 em {
    font-style: italic;
    color: #12605b;
}
.tagline {
    font-size: 22px;
    line-height: 1.46;
    color: #3d5256;
    max-width: 540px;
}
.foot {
    display: flex;
    align-items: center;
    gap: 16px;
    padding-top: 20px;
    border-top: 1.5px solid #e6ece7;
    font-family: Mono, monospace;
    font-size: 15px;
    color: #53696b;
}
.foot strong {
    color: #12605b;
    font-weight: 600;
}
.sep {
    color: #b54b23;
}
.mosaic {
    display: grid;
    grid-template-columns: 1.18fr 1fr;
    grid-template-rows: minmax(0, 1fr) minmax(0, 1fr);
    gap: 14px;
    height: 100%;
    min-height: 0;
}
.tile {
    border-radius: 18px;
    overflow: hidden;
    border: 1.5px solid #d7dfd9;
    background: #e3eee9;
    box-shadow: 0 10px 24px rgba(19, 47, 54, 0.08);
    min-height: 0;
}
.tile.tall {
    grid-row: 1 / span 2;
}
.tile img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
}
</style>
</head>
<body>
<div class="card">
    <div class="copy">
        <div class="top">
            <div class="brand">
                <img src="${mark}" alt="" />
                <span>Parchment</span>
            </div>
            <div class="pill"><span class="dot"></span>Android Views · API 21+</div>
        </div>
        <div class="main">
            <h1>Scrolling layouts<br />for <em>Android.</em></h1>
            <p class="tagline">Parallax galleries, snapping lists, and photo mosaics with the Android adapters you already use.</p>
        </div>
        <div class="foot">
            <strong>parchment.tinkernorth.com</strong>
            <span class="sep">·</span>
            <span>Zero runtime dependencies</span>
        </div>
    </div>
    <div class="mosaic">
        <div class="tile tall"><img src="${prints.light}" alt="" /></div>
        <div class="tile"><img src="${prints.arch}" alt="" /></div>
        <div class="tile"><img src="${prints.wharf}" alt="" /></div>
    </div>
</div>
</body>
</html>`;

const browser = await chromium.launch();
try {
    const page = await browser.newPage({
        viewport: { width: 1200, height: 630 },
        deviceScaleFactor: 1,
    });
    await page.setContent(html, { waitUntil: "load" });
    await page.evaluate(() => document.fonts.ready);
    await page.screenshot({ path: outputPath, type: "png" });
} finally {
    await browser.close();
}
console.log("Wrote 1200x630 social card:", outputPath);
