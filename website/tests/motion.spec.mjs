import { expect, test } from "@playwright/test";
import { demos } from "../src/lib/motion.mjs";

test("the selected demo plays, pauses off screen and remembers a manual pause", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1200, height: 620 });
    const media = new Set();
    page.on("request", (r) => {
        if (/\.(mp4|gif)$/.test(r.url())) media.add(new URL(r.url()).pathname);
    });
    await page.goto("/");
    const film = page.locator("#film");
    await expect(page.getByRole("tab", { name: "Parallax" })).toHaveAttribute(
        "aria-selected",
        "true",
    );
    expect([...media]).toEqual([]);
    await page.getByRole("link", { name: "Watch the scrolling demos" }).click();
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    await page.evaluate(() => window.scrollTo(0, 0));
    await expect(film).toHaveJSProperty("paused", true);
    await film.scrollIntoViewIfNeeded();
    await expect(film).toHaveJSProperty("paused", false);
    await page.getByRole("button", { name: "Pause demo" }).click();
    await page.locator(".playbar input").fill("500");
    await expect
        .poll(() => film.evaluate((v) => Math.abs(v.currentTime / v.duration - 0.5)))
        .toBeLessThan(0.02);
    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);
    await expect(page.getByRole("tabpanel")).toContainText("Next · Source preview");
    expect([...media]).toEqual(["/motion/depth.mp4"]);
    await page.getByRole("button", { name: "Play demo" }).click();
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    expect([...media]).toEqual(["/motion/depth.mp4", "/motion/carousel.mp4"]);
});

test("every demo decodes and links to a matching Android example and looping GIF", async ({
    page,
}) => {
    await page.goto("/#motion");
    for (const { id, label, title, preview, sample, guide } of demos) {
        await page.getByRole("tab", { name: label, exact: true }).click();
        const panel = page.getByRole("tabpanel");
        const prefix = preview ? "/next/" : "/";
        await expect(panel).toContainText(title);
        await expect(panel.getByText("Read the guide")).toHaveAttribute(
            "href",
            prefix + "guides/" + guide + "/",
        );
        await expect(panel.getByText("Android sample")).toHaveAttribute(
            "href",
            prefix + "samples/" + sample + "/",
        );
        await expect(panel.getByText("Download GIF")).toHaveAttribute(
            "href",
            "/gifs/" + id + ".gif",
        );
        const film = page.locator("#film");
        await expect(film).toHaveAttribute("src", "/motion/" + id + ".mp4");
        await expect.poll(() => film.evaluate((v) => v.videoWidth)).toBeGreaterThan(0);
    }
    const download = page.waitForEvent("download");
    await page.getByText("Download GIF", { exact: false }).filter({ visible: true }).click();
    expect((await download).suggestedFilename()).toBe("parchment-scenes.gif");
});

test("reduced motion opts out of auto playback and keyboard navigation wraps", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.setViewportSize({ width: 375, height: 780 });
    await page.goto("/next/#motion");
    const player = page.locator("#film");
    await expect(player).toHaveJSProperty("paused", true);
    await page.getByRole("tab", { name: "Parallax" }).press("ArrowLeft");
    await expect(page.getByRole("tab", { name: "Scenes" })).toBeFocused();
    await expect(page.getByRole("tabpanel").getByText("Android sample")).toHaveAttribute(
        "href",
        "/next/samples/contact-sheets/",
    );
    await expect(player).toHaveJSProperty("paused", true);
    await page.keyboard.press("Home");
    await expect(page.getByRole("tab", { name: "Parallax" })).toBeFocused();
    await page.getByRole("button", { name: "Play demo" }).click();
    await expect.poll(() => player.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    await page.getByRole("button", { name: "Previous demo" }).click();
    await expect(page.getByRole("tab", { name: "Scenes" })).toHaveAttribute(
        "aria-selected",
        "true",
    );
});

test("without scripts the native player and all GIF downloads remain usable", async ({
    browser,
    baseURL,
}) => {
    const page = await browser.newPage({ javaScriptEnabled: false, baseURL });
    await page.goto("/");
    await expect(page.locator("#film[controls]")).toBeVisible();
    await expect(page.locator(".reel a[download]")).toHaveCount(demos.length);
    await page.goto("/samples/tide-pool-descent/");
    await expect(page.locator(".sample-film video[controls]")).toHaveAttribute(
        "src",
        "/motion/depth.mp4",
    );
    await expect(page.locator(".sample-film a")).toHaveAttribute("href", "/gifs/depth.gif");
    await page.close();
});

test("mobile swipes change the active effect without shifting the selector", async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/#motion");
    const reel = page.locator(".reel");
    const top = () => reel.evaluate((element) => element.getBoundingClientRect().top);
    await page.evaluate(() => document.fonts.ready);
    const before = await top();
    const swipe = async (dx, dy) => {
        const box = await page.locator("#film").boundingBox();
        const x = box.x + box.width / 2;
        const y = box.y + box.height / 2;
        await page.mouse.move(x, y);
        await page.mouse.down();
        await page.mouse.move(x + dx, y + dy, { steps: 8 });
        await page.mouse.up();
    };
    await swipe(-55, 110);
    await expect(page.getByRole("tab", { name: "Parallax" })).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await swipe(-92, 4);
    await expect(page.getByRole("tab", { name: "Carousel" })).toHaveAttribute(
        "aria-selected",
        "true",
    );
    expect(Math.abs((await top()) - before)).toBeLessThan(1);
    await swipe(101, 2);
    await expect(page.getByRole("tab", { name: "Parallax" })).toHaveAttribute(
        "aria-selected",
        "true",
    );
});

test("data saving and a failed video leave the GIF available", async ({ page }) => {
    await page.addInitScript(() =>
        Object.defineProperty(navigator, "connection", { value: { saveData: true } }),
    );
    await page.route("**/motion/depth.mp4", (route) => route.abort());
    await page.goto("/#motion");
    await expect(page.locator("#film")).toHaveJSProperty("paused", true);
    await page.getByRole("button", { name: "Play demo" }).click();
    await expect(page.locator(".media-fallback")).toBeVisible();
    await expect(page.getByRole("tabpanel").getByText("Download GIF")).toBeVisible();
    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(page.locator(".media-fallback")).toBeHidden();
});
