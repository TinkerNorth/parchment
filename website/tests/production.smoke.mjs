import { expect, test } from "@playwright/test";
import { coreArtifact, stable } from "../src/lib/paths.mjs";
import { expectPlaybackDeferred } from "./media-assertions.mjs";

function tabKey(browserName) {
    return browserName === "webkit" && process.platform === "darwin" ? "Alt+Tab" : "Tab";
}

async function rangeHeader(request, url, type) {
    const response = await request.get(url, { headers: { Range: "bytes=0-31" } });
    expect(response.status()).toBe(206);
    expect(response.headers()["content-range"]).toMatch(/^bytes 0-31\/\d+$/);
    expect(response.headers()["content-type"]).toContain(type);
    const bytes = await response.body();
    expect(bytes).toHaveLength(32);
    return bytes.toString("ascii");
}

test("published revision installs cleanly, switches versions, and supports mobile keyboard menu", async ({
    page,
    request,
    browserName,
}) => {
    if (process.env.PUBLISHED === "1") {
        const revision = process.env.GITHUB_SHA;
        expect(revision).toMatch(/^[a-f0-9]{40}$/);
        await expect
            .poll(
                async () => {
                    try {
                        const response = await request.get("/revision.txt?sha=" + revision, {
                            timeout: 10_000,
                        });
                        return response.ok() ? (await response.text()).trim() : response.status();
                    } catch (err) {
                        return String(err);
                    }
                },
                { timeout: 90_000, intervals: [2000, 5000, 10_000] },
            )
            .toBe(revision);
    }

    await page.goto("/");
    await page.getByRole("link", { name: "Set up your app" }).click();
    await expect(page.locator(".prose")).toContainText(coreArtifact + ":" + stable);
    await page.locator(".version summary").click();
    await page.locator(".version a").click();
    await expect(page).toHaveURL(/\/next\/guides\/start\/$/);

    // 12.2.1: mobile menu keyboard open, Tab into links, Escape focus return to #menu.
    await page.setViewportSize({ width: 600, height: 320 });
    await page.goto("/");
    const menu = page.locator("#menu");
    const nav = page.locator("#main-nav");
    await expect(menu).toHaveAttribute("aria-controls", "main-nav");
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await menu.press("Enter");
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await expect(nav).toBeVisible();
    await page.keyboard.press(tabKey(browserName));
    await expect(nav.locator("a").first()).toBeFocused();
    await page.keyboard.press("Escape");
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(menu).toBeFocused();
});

test("showcase selector-to-player Tab order, #demo-depth deep link, Copy link, and byte-range delivery work", async ({
    page,
    context,
    request,
    browserName,
}) => {
    if (browserName === "chromium") {
        await context.grantPermissions(["clipboard-read", "clipboard-write"]);
    }

    // 12.2.2: selector-to-player Tab order with loaded player controls.
    await page.setViewportSize({ width: 1280, height: 720 });
    await page.goto("/#motion");
    const slider = page.getByRole("slider", { name: "Demo position" });
    await expect(slider).toBeEnabled();
    const activePanel = page.getByRole("tabpanel");
    const forward = tabKey(browserName);
    await page.getByRole("button", { name: "Next demo" }).focus();
    await page.keyboard.press(forward);
    await expect(page.getByRole("tab", { name: "Parallax", exact: true })).toBeFocused();
    await page.keyboard.press(forward);
    await expect(page.locator("#playback")).toBeFocused();
    await page.keyboard.press(forward);
    await expect(slider).toBeFocused();
    await page.keyboard.press(forward);
    await expect(activePanel.getByText("Read the guide")).toBeFocused();
    await page.keyboard.press(forward);
    await expect(activePanel.getByText("Android sample")).toBeFocused();
    await page.keyboard.press(forward);
    await expect(activePanel.getByText("Download GIF")).toBeFocused();
    await page.keyboard.press(forward);
    await expect(activePanel.getByRole("button", { name: "Copy link" })).toBeFocused();

    // 12.2.6: shareable #demo-depth + Copy link + reduced-motion Play/Pause/Seek + 206 media delivery.
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("about:blank");
    await page.goto("/#demo-depth");
    const depthTab = page.getByRole("tab", { name: "Parallax", exact: true });
    await expect(depthTab).toHaveAttribute("aria-selected", "true");
    await expect.poll(() => depthTab.locator("img").evaluate((img) => img.naturalWidth)).toBe(180);

    await activePanel.getByRole("button", { name: "Copy link" }).click();
    await expect(page.locator("#toast")).toHaveText("Link copied");
    if (browserName === "chromium") {
        const copied = await page.evaluate(() => navigator.clipboard.readText());
        expect(copied).toBe(new URL("/#demo-depth", page.url()).href);
    }

    const film = page.locator("#film");
    await expect(film).toHaveJSProperty("paused", true);
    await page.getByRole("button", { name: "Play demo" }).click();
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    await page.getByRole("button", { name: "Pause demo" }).click();
    await slider.press("Home");
    await slider.press("ArrowRight");
    await expect
        .poll(() => film.evaluate((v) => !v.seeking && Math.abs(v.currentTime - 1) < 0.1))
        .toBe(true);

    const videoPath = await film.evaluate((v) => new URL(v.currentSrc).pathname);
    expect(videoPath).toBe("/motion/depth.mp4");
    expect((await rangeHeader(request, videoPath, "video/mp4")).slice(4, 8)).toBe("ftyp");
    const gif = activePanel.getByText("Download GIF");
    await expect(gif).toHaveAttribute("href", "/gifs/depth.gif");
    expect(await rangeHeader(request, "/gifs/depth.gif", "image/gif")).toMatch(/^GIF89a/);
});

test("compact phone sample delays MP4 fetch until Play, API anchors resolve, and isolated Motion Lab responds", async ({
    browser,
    baseURL,
    request,
}) => {
    // 12.4.2: zero-prefetch sample page selects compact phone MP4 only after Play.
    const phoneContext = await browser.newContext({
        baseURL,
        viewport: { width: 390, height: 844 },
    });
    const phonePage = await phoneContext.newPage();
    const mediaRequests = [];
    phonePage.on("request", (req) => {
        const pathname = new URL(req.url()).pathname;
        if (/\.(mp4|gif)$/.test(pathname)) mediaRequests.push(pathname);
    });
    try {
        await phonePage.clock.install();
        await phonePage.goto("/samples/tide-pool-descent/");

        const video = phonePage.locator(".sample-film video");
        const play = phonePage.locator(".sample-play");
        await expect(play).toBeVisible();
        await expectPlaybackDeferred(video);
        await expect(video.locator("source")).toHaveCount(0);
        await expect(video).not.toHaveAttribute("src", /.+/);
        await expect(video).toHaveJSProperty("currentSrc", "");
        expect(mediaRequests).toEqual([]);

        await play.click();
        await expect(video).toHaveAttribute("src", /^\/compact\/depth-[0-9a-f]{12}\.mp4$/);
        await expect.poll(() => video.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
        const dims = await video.evaluate((v) => ({ w: v.videoWidth, h: v.videoHeight }));
        expect(dims).toEqual({ w: 648, h: 432 });
        const compactSrc = await video.getAttribute("src");
        expect((await rangeHeader(request, compactSrc, "video/mp4")).slice(4, 8)).toBe("ftyp");
    } finally {
        await phoneContext.close();
    }

    // 12.5.3a: API reference shared XML attribute and inherited member anchor navigation.
    const desktopContext = await browser.newContext({
        baseURL,
        viewport: { width: 1280, height: 800 },
    });
    const page = await desktopContext.newPage();
    try {
        await page.goto("/api/MasonryGridView/");
        const sharedAttr = page
            .locator(".article")
            .getByRole("link", { name: "app:parchment_numberOfViewsPerCell", exact: true });
        await sharedAttr.click();
        await expect(page).toHaveURL(/\/api\/GridView\/#attr-parchment_numberOfViewsPerCell$/);
        await expect(page.locator(":target")).toContainText("number of columns");
        await expect(page.locator(":target > div > a")).toBeInViewport();

        await page.goto("/api/MasonryItemAspectRatios/");
        const inheritedMethod = page
            .locator(".member-types a")
            .filter({ hasText: "getItemAspectRatio(int)" });
        await inheritedMethod.click();
        await expect(page).toHaveURL(/\/api\/ItemAspectRatios\/#member-getItemAspectRatio-int$/);
        await expect(page.locator(":target")).toContainText("width-to-height ratio");

        // 12.6.3b: isolated /demos/ Motion Lab interactive comparisons and adaptive reflow.
        await page.goto("/demos/#compare-snap-paging");
        await page.locator('[data-sp-gesture="short"]').click();
        await expect(page.locator("#snap-settled")).toContainText("Card 1 of 6 (Signal Point)");
        await expect(page.locator("#paging-settled")).toContainText("Card 2 of 6 (Fog Arch)");
        await expect(page.locator("#snap-paging-delta")).toContainText("Divergence: 1 card apart");

        await page.goto("/demos/#lab-adaptive");
        await expect(page.locator("#adaptive-size")).toHaveText("415 dp");
        await expect(page.locator("#adaptive-lanes")).toHaveText("2 lanes");
        await page.locator("#adaptive-width").focus();
        await page.keyboard.press("ArrowRight");
        await expect(page.locator("#adaptive-size")).toHaveText("416 dp");
        await expect(page.locator("#adaptive-lanes")).toHaveText("3 lanes");
    } finally {
        await desktopContext.close();
    }
});
