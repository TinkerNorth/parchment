import { expect, test } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";
import { availabilityLabel } from "../src/lib/paths.mjs";
import { expectPlaybackAdvances, expectPlaybackDeferred } from "./media-assertions.mjs";

const expectedDemos = [
    {
        id: "depth",
        label: "Parallax",
        title: "One print, three depths",
        sample: "tide-pool-descent",
        stableGuide: "paired-parallax",
        nextGuide: "paired-parallax",
    },
    {
        id: "carousel",
        label: "Carousel",
        title: "A peek at the next print",
        sample: "coastal-carousel",
        stableGuide: "masked-photo-carousels",
        nextGuide: "masked-photo-carousels",
    },
    {
        id: "stretch",
        label: "Edge stretch",
        title: "Feel the end of the grid",
        sample: "motion-and-edges",
        stableGuide: "finite-edges-and-fling-friction",
        nextGuide: "finite-edges-and-fling-friction",
    },
    {
        id: "loop",
        label: "Loop",
        title: "A strip with no last stop",
        sample: "circular-scroll",
        stableGuide: "snapping",
        nextGuide: "snapping",
    },
    {
        id: "parallax",
        label: "Layers",
        title: "Two tracks, one gesture",
        sample: "headland-passage",
        stableGuide: "paired-parallax",
        nextGuide: "paired-parallax",
    },
    {
        id: "mosaic",
        label: "Mosaic",
        title: "A changing rhythm of tiles",
        sample: "pattern-grid",
        stableGuide: "grid",
        nextGuide: "grid",
    },
    {
        id: "snap",
        label: "Snap",
        title: "Bring a card into focus",
        sample: "center-snap",
        stableGuide: "snapping",
        nextGuide: "snapping",
    },
    {
        id: "paging",
        label: "Paging",
        title: "One swipe, one print",
        sample: "paging",
        stableGuide: "paging",
        nextGuide: "paging",
    },
    {
        id: "pinned",
        label: "Headers",
        title: "Keep the chapter in sight",
        sample: "pinned-gallery-titles",
        stableGuide: "pin-a-section-heading",
        nextGuide: "pin-a-section-heading",
    },
    {
        id: "scenes",
        label: "Scenes",
        title: "Cut from scene to scene",
        sample: "contact-sheets",
        stableGuide: "paired-parallax",
        nextGuide: "paired-parallax",
    },
];

const expectedNextOnlyDemos = [
    {
        id: "coverflow",
        preview: true,
        label: "CoverFlow 3D",
        title: "Tilt prints in 3D depth",
        sample: "spatial-3d-gallery",
        nextGuide: "spatial-3d-motion-and-card-transforms",
    },
    {
        id: "deck",
        preview: true,
        label: "Card Deck",
        title: "Peel, dismiss, and undo",
        sample: "spatial-3d-gallery",
        nextGuide: "interactive-card-decks",
    },
    {
        id: "cube",
        preview: true,
        label: "3D Cube",
        title: "Turn prints around a seam",
        sample: "spatial-3d-gallery",
        nextGuide: "spatial-3d-motion-and-card-transforms",
    },
    {
        id: "carousel-m3",
        preview: true,
        label: "M3 Carousel",
        title: "Centered hero with live dots",
        sample: "coastal-carousel",
        nextGuide: "masked-photo-carousels",
    },
    {
        id: "tv-browse",
        preview: true,
        label: "Google TV",
        title: "Browse rails on a 10-foot screen",
        sample: "coastal-shelves",
        nextGuide: "android-tv",
    },
];

const expectedNextDemos = [...expectedNextOnlyDemos, ...expectedDemos];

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
    await expect(page.getByRole("tabpanel")).toContainText(availabilityLabel(false));
    expect([...media]).toEqual(["/motion/depth.mp4"]);
    await page.getByRole("button", { name: "Play demo" }).click();
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    expect([...media]).toEqual(["/motion/depth.mp4", "/motion/carousel.mp4"]);
});

test("every demo decodes and links to a matching Android example and looping GIF", async ({
    page,
}) => {
    await page.goto("/#motion");
    await expect(page.getByRole("tab")).toHaveCount(expectedDemos.length);
    let stableCount = 0;
    for (const demo of expectedDemos) {
        await page.getByRole("tab", { name: demo.label, exact: true }).click();
        const panel = page.getByRole("tabpanel");
        const prefix = demo.preview ? "/next/" : "/";
        const guide = demo.preview ? demo.nextGuide : demo.stableGuide;
        if (!demo.preview) stableCount++;
        await expect(panel).toContainText(demo.title);
        await expect(panel.getByText("Read the guide")).toHaveAttribute(
            "href",
            prefix + "guides/" + guide + "/",
        );
        await expect(panel.getByText("Android sample")).toHaveAttribute(
            "href",
            prefix + "samples/" + demo.sample + "/",
        );
        await expect(panel.getByText("Download GIF")).toHaveAttribute(
            "href",
            "/gifs/" + demo.id + ".gif",
        );
        const film = page.locator("#film");
        await expect(film).toHaveAttribute("src", "/motion/" + demo.id + ".mp4");
        await expect.poll(() => film.evaluate((v) => v.videoWidth)).toBeGreaterThan(0);
    }
    expect(stableCount).toBe(10);
    const download = page.waitForEvent("download");
    await page.getByText("Download GIF", { exact: false }).filter({ visible: true }).click();
    expect((await download).suggestedFilename()).toBe("parchment-scenes.gif");

    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/next/#motion");
    await expect(page.getByRole("tab")).toHaveCount(expectedNextDemos.length);
    for (const demo of expectedNextDemos) {
        await page.getByRole("tab", { name: demo.label, exact: true }).click();
        const panel = page.getByRole("tabpanel");
        await expect(panel).toContainText(demo.title);
        await expect(panel.getByText("Read the guide")).toHaveAttribute(
            "href",
            "/next/guides/" + demo.nextGuide + "/",
        );
        await expect(panel.getByText("Android sample")).toHaveAttribute(
            "href",
            "/next/samples/" + demo.sample + "/",
        );
        await expect(panel.getByText("Download GIF")).toHaveAttribute(
            "href",
            "/gifs/" + demo.id + ".gif",
        );
    }
});

test("reduced motion opts out of auto playback and keyboard navigation wraps", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.setViewportSize({ width: 375, height: 780 });
    await page.goto("/next/#motion");
    const player = page.locator("#film");
    await expect(player).toHaveJSProperty("paused", true);
    await page.getByRole("tab", { name: "CoverFlow 3D" }).press("ArrowLeft");
    await expect(page.getByRole("tab", { name: "Scenes" })).toBeFocused();
    await expect(page.getByRole("tabpanel").getByText("Android sample")).toHaveAttribute(
        "href",
        "/next/samples/contact-sheets/",
    );
    await expect(player).toHaveJSProperty("paused", true);
    await page.keyboard.press("Home");
    await expect(page.getByRole("tab", { name: "CoverFlow 3D" })).toBeFocused();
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
    browserName,
}) => {
    const page = await browser.newPage({ javaScriptEnabled: false, baseURL });
    const mediaRequests = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) mediaRequests.push(new URL(request.url()).pathname);
    });
    try {
        await page.goto("/#motion");
        const film = page.locator("#film[controls]");
        await expect(film).toBeVisible();
        await expect(film).not.toHaveAttribute("src", /.+/);
        await expect(film.locator("source")).toHaveAttribute("media", "not (scripting: enabled)");
        await expect(film.locator("source")).toHaveAttribute("src", "/motion/depth.mp4");
        await expect(film.locator("source")).toHaveAttribute("type", "video/mp4");
        expect(await page.evaluate(() => matchMedia("not (scripting: enabled)").matches)).toBe(
            true,
        );
        expect(await film.evaluate((v) => new URL(v.currentSrc).pathname)).toBe(
            "/motion/depth.mp4",
        );
        expect(mediaRequests).toEqual([]);

        // Chromium enables native shadow media controls without JS; WebKit disables them when JS is off.
        if (browserName === "chromium") {
            await film.focus();
            await page.keyboard.press("Space");
        } else {
            await film.evaluate((v) => v.play());
        }
        await expect
            .poll(() => film.evaluate((v) => new URL(v.currentSrc).pathname))
            .toBe("/motion/depth.mp4");
        await expect.poll(() => film.evaluate((v) => v.paused)).toBe(false);
        await expect.poll(() => film.evaluate((v) => v.videoWidth)).toBeGreaterThan(0);
        await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
        expect(mediaRequests).toContain("/motion/depth.mp4");

        await expect(page.locator(".reel a[download]")).toHaveCount(expectedDemos.length);
        await expect(page.locator(".copy-link")).toHaveCount(expectedDemos.length);
        await expect(page.locator(".copy-link:visible")).toHaveCount(0);
        await expect(page.locator(".manual-link")).toHaveCount(expectedDemos.length);
        await expect(page.locator(".manual-link:visible")).toHaveCount(0);
        await page.goto("/samples/tide-pool-descent/");
        const sampleVideo = page.locator(".sample-film video[controls]");
        await expect(sampleVideo).toBeVisible();
        await expect(sampleVideo).not.toHaveAttribute("src", /.+/);
        await expect(sampleVideo.locator("source")).toHaveAttribute(
            "media",
            "not (scripting: enabled)",
        );
        await expect(sampleVideo.locator("source")).toHaveAttribute("src", "/motion/depth.mp4");
        await expect(sampleVideo.locator("source")).toHaveAttribute("type", "video/mp4");
        await expect(page.locator(".sample-play")).toBeHidden();
        await sampleVideo.evaluate((v) => {
            void v.play();
        });
        await expect
            .poll(() =>
                sampleVideo.evaluate(
                    (v) =>
                        new URL(v.currentSrc).pathname === "/motion/depth.mp4" &&
                        v.videoWidth === 810 &&
                        v.currentTime > 0,
                ),
            )
            .toBe(true);
        await expect(page.locator(".sample-film a")).toHaveAttribute("href", "/gifs/depth.gif");
    } finally {
        await page.close();
    }
});

test("mobile swipes change the active effect without shifting the selector", async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/#motion");
    const reel = page.locator(".reel");
    const top = () => reel.evaluate((element) => element.getBoundingClientRect().top);
    await page.evaluate(() => document.fonts.ready);
    const before = await top();
    await expect(page.locator("#film")).toHaveJSProperty("paused", false);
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
    await expect(page.locator("#film")).toHaveJSProperty("paused", false);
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

async function measureShowcase(page) {
    return page.evaluate(() => {
        const header = document.querySelector("header");
        const headerBottom = header ? Math.ceil(header.getBoundingClientRect().bottom) : 0;
        const rect = (selector) => {
            const box = document.querySelector(selector).getBoundingClientRect();
            return {
                top: box.top,
                bottom: box.bottom,
                left: box.left,
                right: box.right,
                height: box.height,
                width: box.width,
            };
        };
        return {
            headerBottom,
            innerHeight: window.innerHeight,
            innerWidth: window.innerWidth,
            film: rect("#film"),
            playbar: rect(".playbar"),
            reel: rect(".reel"),
        };
    });
}

async function expectPlayerInView(page, context) {
    const metrics = await measureShowcase(page);
    expect(metrics.film.height, `${context}: film height`).toBeGreaterThanOrEqual(80);
    expect(metrics.film.top, `${context}: film top below sticky header`).toBeGreaterThanOrEqual(
        metrics.headerBottom,
    );
    expect(metrics.film.bottom, `${context}: film bottom inside viewport`).toBeLessThanOrEqual(
        metrics.innerHeight,
    );
    expect(
        metrics.playbar.top,
        `${context}: playbar top below sticky header`,
    ).toBeGreaterThanOrEqual(metrics.headerBottom);
    expect(
        metrics.playbar.bottom,
        `${context}: playbar bottom inside viewport`,
    ).toBeLessThanOrEqual(metrics.innerHeight);
    expect(metrics.film.left, `${context}: film left`).toBeGreaterThanOrEqual(0);
    expect(metrics.film.right, `${context}: film right`).toBeLessThanOrEqual(
        metrics.innerWidth + 1,
    );
    expect(metrics.playbar.left, `${context}: playbar left`).toBeGreaterThanOrEqual(0);
    expect(metrics.playbar.right, `${context}: playbar right`).toBeLessThanOrEqual(
        metrics.innerWidth + 1,
    );
    return metrics;
}

async function expectButtonUnobscured(page, locator, headerBottom, context, partialOnly = false) {
    const info = await locator.evaluate((el) => {
        const box = el.getBoundingClientRect();
        const cx = box.left + box.width / 2;
        const cy = box.top + box.height / 2;
        const hit = document.elementFromPoint(cx, cy);
        return {
            top: box.top,
            bottom: box.bottom,
            innerHeight: window.innerHeight,
            hitMatches: hit === el || (hit !== null && el.contains(hit)),
        };
    });
    if (partialOnly) {
        expect(info.bottom, `${context}: button bottom below sticky header`).toBeGreaterThan(
            headerBottom,
        );
    } else {
        expect(info.top, `${context}: button top below sticky header`).toBeGreaterThanOrEqual(
            headerBottom,
        );
        expect(info.bottom, `${context}: button bottom inside viewport`).toBeLessThanOrEqual(
            info.innerHeight,
        );
        expect(info.hitMatches, `${context}: button hit-test unobscured`).toBe(true);
    }
}

test("initial page load does not scroll on stable or next", async ({ page }) => {
    for (const [width, height] of [
        [1280, 720],
        [390, 844],
    ]) {
        await page.setViewportSize({ width, height });
        for (const [route, firstLabel] of [
            ["/", "Parallax"],
            ["/next/", "CoverFlow 3D"],
        ]) {
            await page.goto(route);
            await expect(page.getByRole("tab", { name: firstLabel })).toHaveAttribute(
                "aria-selected",
                "true",
            );
            await page.evaluate(() => document.fonts.ready);
            expect(
                await page.evaluate(() => window.scrollY),
                `${route} at ${width}x${height}`,
            ).toBe(0);
            const selectorFirst = await page.evaluate(() => {
                const reel = document.querySelector(".reel");
                const feature = document.querySelector(".show-feature");
                return Boolean(
                    reel.compareDocumentPosition(feature) & Node.DOCUMENT_POSITION_FOLLOWING,
                );
            });
            expect(selectorFirst, `${route} selector precedes feature`).toBe(true);
        }
    }
});

test("activating a demo keeps video and playbar visible below the sticky header across viewports", async ({
    page,
    browserName,
}) => {
    const tabKey = browserName === "webkit" && process.platform === "darwin" ? "Alt+Tab" : "Tab";
    await page.emulateMedia({ reducedMotion: "reduce" });
    const viewports = [
        [375, 667],
        [390, 844],
        [740, 521],
        [740, 530],
        [600, 285],
        [667, 375],
        [844, 390],
        [1024, 600],
        [1280, 720],
        [1440, 900],
    ];
    for (const [width, height] of viewports) {
        const size = `${width}x${height}`;
        const isTinyLandscape = width === 600 && height === 285;
        await page.setViewportSize({ width, height });
        await page.goto("/");
        await page.evaluate(() => document.fonts.ready);
        expect(await page.evaluate(() => window.scrollY), `${size}: initial scrollY`).toBe(0);

        // Next demo -> Tab reaches active tab first (selector before player)
        await page.getByRole("button", { name: "Next demo" }).focus();
        await page.keyboard.press(tabKey);
        await expect(page.getByRole("tab", { name: "Parallax" })).toBeFocused();

        // Tab Enter activation from centered scroll position (non-vacuous focus without scroll)
        const carousel = page.getByRole("tab", { name: "Carousel" });
        await carousel.evaluate((el) => {
            el.scrollIntoView({ block: "center" });
            el.focus({ preventScroll: true });
        });
        await expect(carousel).toBeFocused();
        await page.keyboard.press("Enter");
        await expect(carousel).toBeFocused();
        await expect(carousel).toHaveAttribute("aria-selected", "true");
        const enterMetrics = await expectPlayerInView(page, `${size} tab Enter`);
        const carouselRect = await carousel.evaluate((el) => {
            const box = el.getBoundingClientRect();
            return { top: box.top, bottom: box.bottom };
        });
        expect(
            carouselRect.top,
            `${size} tab Enter: selected tab below sticky header`,
        ).toBeGreaterThanOrEqual(enterMetrics.headerBottom);
        expect(
            carouselRect.bottom,
            `${size} tab Enter: selected tab inside viewport`,
        ).toBeLessThanOrEqual(enterMetrics.innerHeight);

        // Tab click activation when reel sits near bottom of viewport (player clipped below fold)
        const mosaic = page.getByRole("tab", { name: "Mosaic" });
        await page.evaluate(() => {
            const reel = document.querySelector(".reel");
            const box = reel.getBoundingClientRect();
            window.scrollBy(0, box.bottom - window.innerHeight + 8);
        });
        await mosaic.click();
        await expect(mosaic).toHaveAttribute("aria-selected", "true");
        const clickMetrics = await expectPlayerInView(page, `${size} tab click`);
        expect(
            clickMetrics.reel.top,
            `${size} tab click: reel below sticky header`,
        ).toBeGreaterThanOrEqual(clickMetrics.headerBottom);

        // Re-activating the already-selected tab still reveals a clipped player
        await page.evaluate(() => {
            const reel = document.querySelector(".reel");
            const box = reel.getBoundingClientRect();
            window.scrollBy(0, box.bottom - window.innerHeight + 8);
        });
        await mosaic.click();
        await expectPlayerInView(page, `${size} active tab re-click`);

        // ArrowRight when reel is obscured behind sticky header uncovers both tab and player
        await page.evaluate(() => {
            const header = document.querySelector("header");
            const reel = document.querySelector(".reel");
            const headerBottom = header ? Math.ceil(header.getBoundingClientRect().bottom) : 0;
            window.scrollBy(0, reel.getBoundingClientRect().top - headerBottom + 24);
        });
        await mosaic.evaluate((el) => el.focus({ preventScroll: true }));
        const preArrow = await measureShowcase(page);
        expect(
            preArrow.reel.top,
            `${size} tab ArrowRight precondition: reel obscured behind sticky header`,
        ).toBeLessThan(preArrow.headerBottom);
        await page.keyboard.press("ArrowRight");
        const snap = page.getByRole("tab", { name: "Snap" });
        await expect(snap).toBeFocused();
        const arrowMetrics = await expectPlayerInView(page, `${size} tab ArrowRight`);
        expect(
            arrowMetrics.reel.top,
            `${size} tab ArrowRight: reel uncovered below sticky header`,
        ).toBeGreaterThanOrEqual(arrowMetrics.headerBottom);

        // .show-nav "Next demo" click when .show-nav sits near bottom of viewport (forces scroll down)
        const nextButton = page.getByRole("button", { name: "Next demo" });
        await page.evaluate(() => {
            const nav = document.querySelector(".show-nav");
            window.scrollBy(0, nav.getBoundingClientRect().bottom - window.innerHeight + 12);
        });
        const preNextClick = await measureShowcase(page);
        expect(
            preNextClick.playbar.bottom,
            `${size} Next demo click precondition: playbar below fold`,
        ).toBeGreaterThan(preNextClick.innerHeight);
        await nextButton.click();
        await expect(page.getByRole("tab", { name: "Paging" })).toHaveAttribute(
            "aria-selected",
            "true",
        );
        const nextClickMetrics = await expectPlayerInView(page, `${size} Next demo click`);
        await expectButtonUnobscured(
            page,
            nextButton,
            nextClickMetrics.headerBottom,
            `${size} Next demo click`,
            isTinyLandscape,
        );

        // Keyboard Enter on .show-nav "Next demo" when obscured behind sticky header (forces scroll up)
        await page.evaluate(() => {
            const header = document.querySelector("header");
            const nav = document.querySelector(".show-nav");
            const top = header ? Math.ceil(header.getBoundingClientRect().bottom) : 0;
            window.scrollBy(0, nav.getBoundingClientRect().top - top + 20);
        });
        await nextButton.evaluate((el) => el.focus({ preventScroll: true }));
        const preNextEnterTop = await nextButton.evaluate((el) => el.getBoundingClientRect().top);
        const preNextEnterHeader = await page.evaluate(() =>
            Math.ceil(document.querySelector("header").getBoundingClientRect().bottom),
        );
        expect(
            preNextEnterTop,
            `${size} Next demo Enter precondition: button behind sticky header`,
        ).toBeLessThan(preNextEnterHeader);
        await page.keyboard.press("Enter");
        await expect(page.getByRole("tab", { name: "Headers" })).toHaveAttribute(
            "aria-selected",
            "true",
        );
        const nextEnterMetrics = await expectPlayerInView(page, `${size} Next demo Enter`);
        await expectButtonUnobscured(
            page,
            nextButton,
            nextEnterMetrics.headerBottom,
            `${size} Next demo Enter`,
            isTinyLandscape,
        );
    }
});

test("activating a demo does not scroll when both anchor and player are already visible", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    for (const [width, height] of [
        [1440, 900],
        [390, 844],
    ]) {
        const size = `${width}x${height}`;
        await page.setViewportSize({ width, height });
        await page.goto("about:blank");
        await page.goto("/#motion");
        await page.evaluate(() => document.fonts.ready);
        await page.evaluate(() => {
            const header = document.querySelector("header");
            const nav = document.querySelector(".show-nav");
            const top = header ? Math.ceil(header.getBoundingClientRect().bottom) : 0;
            window.scrollBy(0, Math.round(nav.getBoundingClientRect().top - top - 24));
        });
        const metrics = await expectPlayerInView(page, `${size} zero-scroll precondition`);
        expect(metrics.reel.top, `${size} precondition: reel clear of header`).toBeGreaterThan(
            metrics.headerBottom + 4,
        );
        expect(
            metrics.playbar.bottom,
            `${size} precondition: playbar clear of bottom`,
        ).toBeLessThan(metrics.innerHeight - 4);
        const scrollBefore = await page.evaluate(() => window.scrollY);

        await page.getByRole("tab", { name: "Carousel" }).click();
        await expect(page.getByRole("tab", { name: "Carousel" })).toHaveAttribute(
            "aria-selected",
            "true",
        );
        expect(await page.evaluate(() => window.scrollY), `${size}: tab click`).toBe(scrollBefore);

        await page
            .getByRole("tab", { name: "Carousel" })
            .evaluate((el) => el.focus({ preventScroll: true }));
        await page.keyboard.press("ArrowRight");
        await expect(page.getByRole("tab", { name: "Edge stretch" })).toBeFocused();
        expect(await page.evaluate(() => window.scrollY), `${size}: ArrowRight`).toBe(scrollBefore);

        await page.getByRole("button", { name: "Next demo" }).click();
        await expect(page.getByRole("tab", { name: "Loop" })).toHaveAttribute(
            "aria-selected",
            "true",
        );
        expect(await page.evaluate(() => window.scrollY), `${size}: Next demo`).toBe(scrollBefore);
    }
});

test("ultra-short viewports keep video top below the sticky header when player exceeds viewport height", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.setViewportSize({ width: 320, height: 200 });
    await page.goto("/");
    await page.evaluate(() => document.fonts.ready);

    // Confirm player height genuinely exceeds available viewport height (exercises frameMinDelta > frameMaxDelta)
    const sizes = await page.evaluate(() => {
        const headerBottom = Math.ceil(
            document.querySelector("header").getBoundingClientRect().bottom,
        );
        const playerHeight = document.querySelector(".player").getBoundingClientRect().height;
        return { avail: window.innerHeight - headerBottom - 8, playerHeight, headerBottom };
    });
    expect(sizes.playerHeight).toBeGreaterThan(sizes.avail);

    // Activate tab via keyboard from top of page
    const carousel = page.getByRole("tab", { name: "Carousel" });
    await carousel.evaluate((el) => el.focus({ preventScroll: true }));
    await page.keyboard.press("Enter");
    const afterTab = await measureShowcase(page);
    expect(
        afterTab.film.top,
        "320x200 tab Enter: film top below sticky header",
    ).toBeGreaterThanOrEqual(afterTab.headerBottom);

    // Activate Play when film is scrolled behind sticky header
    await page.evaluate(() => {
        const film = document.querySelector("#film");
        window.scrollBy(0, film.getBoundingClientRect().bottom + 10);
    });
    await page.locator("#playback").evaluate((el) => el.focus({ preventScroll: true }));
    await page.keyboard.press("Enter");
    const afterPlay = await measureShowcase(page);
    expect(afterPlay.film.top, "320x200 Play: film top below sticky header").toBeGreaterThanOrEqual(
        afterPlay.headerBottom,
    );
});

test("clicking or focusing video or reel padding shows no stray focus outline", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.setViewportSize({ width: 1280, height: 720 });
    await page.goto("/#motion");

    // Pointer clicks on #film and .reel padding yield no outline
    const filmBox = await page.locator("#film").boundingBox();
    await page.mouse.click(filmBox.x + filmBox.width / 2, filmBox.y + filmBox.height / 2);
    expect(
        await page.locator("#film").evaluate((el) => getComputedStyle(el).outlineStyle),
        "#film pointer click outlineStyle",
    ).toBe("none");

    const reelBox = await page.locator(".reel").boundingBox();
    await page.mouse.click(reelBox.x + 2, reelBox.y + 2);
    expect(
        await page.locator(".reel").evaluate((el) => getComputedStyle(el).outlineStyle),
        ".reel pointer click outlineStyle",
    ).toBe("none");

    // Keyboard-modality focus on #film[tabindex="-1"] and .reel[tabindex="-1"] also yields no outline
    await page.getByRole("tab", { name: "Parallax" }).focus();
    await page.keyboard.press("ArrowRight");
    await page.locator("#film").evaluate((el) => el.focus({ preventScroll: true }));
    expect(
        await page.locator("#film").evaluate((el) => ({
            focused: document.activeElement === el,
            outlineStyle: getComputedStyle(el).outlineStyle,
        })),
        "#film keyboard-modality focus",
    ).toEqual({ focused: true, outlineStyle: "none" });

    await page.locator(".reel").evaluate((el) => el.focus({ preventScroll: true }));
    expect(
        await page.locator(".reel").evaluate((el) => ({
            focused: document.activeElement === el,
            outlineStyle: getComputedStyle(el).outlineStyle,
        })),
        ".reel keyboard-modality focus",
    ).toEqual({ focused: true, outlineStyle: "none" });
});

test("explicit Play reveals header-obscured and bottom-clipped clips and pauses when scrolled away", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    for (const [width, height] of [
        [390, 844],
        [740, 530],
        [667, 375],
    ]) {
        const size = `${width}x${height}`;
        await page.setViewportSize({ width, height });

        // Branch 1: <25% header-obscured clip (film completely behind sticky header, Play via keyboard)
        await page.goto("about:blank");
        await page.goto("/#motion");
        await page.evaluate(() => document.fonts.ready);
        await page.evaluate(() => {
            const header = document.querySelector("header");
            const film = document.querySelector("#film");
            const headerBottom = header ? Math.ceil(header.getBoundingClientRect().bottom) : 0;
            window.scrollBy(0, film.getBoundingClientRect().bottom - headerBottom + 16);
        });
        const preTop = await measureShowcase(page);
        expect(
            preTop.film.bottom,
            `${size} header-obscured precondition: film behind sticky header`,
        ).toBeLessThan(preTop.headerBottom);
        await page.locator("#playback").evaluate((el) => el.focus({ preventScroll: true }));
        await page.keyboard.press("Enter");
        await expectPlayerInView(page, `${size} explicit Play (header-obscured)`);
        await expect(page.locator("#film")).toHaveJSProperty("paused", false);
        await page.evaluate(() => window.scrollTo(0, 0));
        await expect(page.locator("#film")).toHaveJSProperty("paused", true);

        // Branch 2: <25% bottom-clipped clip (only top 30px sliver of film inside viewport, click #film)
        await page.goto("about:blank");
        await page.goto("/#motion");
        await page.evaluate(() => document.fonts.ready);
        await page.evaluate(() => {
            const film = document.querySelector("#film");
            window.scrollBy(0, film.getBoundingClientRect().top - (window.innerHeight - 30));
        });
        const preBottom = await measureShowcase(page);
        const visibleRatio = (preBottom.innerHeight - preBottom.film.top) / preBottom.film.height;
        expect(visibleRatio, `${size} bottom-clipped precondition: <25% film visible`).toBeLessThan(
            0.25,
        );
        await page.mouse.click(
            preBottom.film.left + preBottom.film.width / 2,
            preBottom.innerHeight - 15,
        );
        await expectPlayerInView(page, `${size} explicit Play (bottom-clipped)`);
        await expect(page.locator("#film")).toHaveJSProperty("paused", false);
        await page.evaluate(() => window.scrollTo(0, 0));
        await expect(page.locator("#film")).toHaveJSProperty("paused", true);
    }
});

test("Tab flows logically from selector to player controls and active panel links", async ({
    page,
    browserName,
}) => {
    const tabKey = browserName === "webkit" && process.platform === "darwin" ? "Alt+Tab" : "Tab";

    // Case 1: loaded clip (seek slider enabled)
    await page.setViewportSize({ width: 1280, height: 720 });
    await page.goto("/#motion");
    const slider = page.getByRole("slider", { name: "Demo position" });
    await expect(slider).toBeEnabled();
    const activePanel = page.getByRole("tabpanel");
    await page.getByRole("button", { name: "Next demo" }).focus();
    await page.keyboard.press(tabKey);
    await expect(page.getByRole("tab", { name: "Parallax" })).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(page.locator("#playback")).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(slider).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(activePanel.getByText("Read the guide")).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(activePanel.getByText("Android sample")).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(activePanel.getByText("Download GIF")).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(activePanel.getByRole("button", { name: "Copy link" })).toBeFocused();

    // Case 2: reduced motion (seek slider disabled before playback)
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("about:blank");
    await page.goto("/#motion");
    await expect(slider).toBeDisabled();
    await page.getByRole("tab", { name: "Parallax" }).focus();
    await page.keyboard.press("ArrowRight");
    await expect(page.getByRole("tab", { name: "Carousel" })).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(page.locator("#playback")).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(activePanel.getByText("Read the guide")).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(activePanel.getByText("Android sample")).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(activePanel.getByText("Download GIF")).toBeFocused();
    await page.keyboard.press(tabKey);
    await expect(activePanel.getByRole("button", { name: "Copy link" })).toBeFocused();
});

test("no-script layout keeps thumbnails before the native player without overflow", async ({
    browser,
    baseURL,
}) => {
    const page = await browser.newPage({ javaScriptEnabled: false, baseURL });
    for (const [width, height] of [
        [1280, 720],
        [375, 667],
        [320, 568],
    ]) {
        await page.setViewportSize({ width, height });
        await page.goto("about:blank");
        await page.goto("/#motion");
        await expect(page.locator("#film[controls]")).toBeVisible();
        await expect(page.locator(".reel a[download]")).toHaveCount(expectedDemos.length);
        await expect(page.locator(".showcase noscript")).toBeVisible();
        const layout = await page.evaluate(() => {
            const reel = document.querySelector(".reel").getBoundingClientRect();
            const feature = document.querySelector(".show-feature").getBoundingClientRect();
            const film = document.querySelector("#film").getBoundingClientRect();
            return {
                reelAboveFeature: reel.bottom <= feature.top + 1,
                overflow: document.documentElement.scrollWidth - window.innerWidth,
                filmVisible: film.width > 200 && film.height > 120,
            };
        });
        expect(layout.reelAboveFeature, `${width}x${height}: reel above feature`).toBe(true);
        expect(layout.overflow, `${width}x${height}: horizontal overflow`).toBeLessThan(2);
        expect(layout.filmVisible, `${width}x${height}: film dimensions`).toBe(true);
    }
    await page.close();
});

test("showcase passes axe accessibility across default, medium and compact landscape layouts", async ({
    page,
}) => {
    for (const [width, height] of [
        [1280, 720],
        [740, 530],
        [667, 375],
    ]) {
        for (const colorScheme of ["light", "dark"]) {
            await page.emulateMedia({ colorScheme, reducedMotion: "reduce" });
            await page.setViewportSize({ width, height });
            await page.goto("/#motion");
            await page.getByRole("tab", { name: "Carousel" }).click();
            const results = await new AxeBuilder({ page })
                .include("#motion")
                .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                .analyze();
            expect(
                results.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
                `${width}x${height} ${colorScheme}`,
            ).toEqual([]);
        }
    }
});

test("batched IntersectionObserver entries use the latest visibility state", async ({ page }) => {
    await page.addInitScript(() => {
        const NativeObserver = window.IntersectionObserver;
        window.IntersectionObserver = class extends NativeObserver {
            constructor(callback, options) {
                let injectedVisibleBatch = false;
                let injectedHiddenBatch = false;
                super((entries, observer) => {
                    const latest = entries.at(-1);
                    if (!injectedVisibleBatch && latest && latest.intersectionRatio >= 0.25) {
                        injectedVisibleBatch = true;
                        const staleOffscreen = {
                            target: latest.target,
                            intersectionRatio: 0,
                            isIntersecting: false,
                        };
                        callback([staleOffscreen, latest], observer);
                        return;
                    }
                    if (
                        injectedVisibleBatch &&
                        !injectedHiddenBatch &&
                        latest &&
                        latest.intersectionRatio < 0.25
                    ) {
                        injectedHiddenBatch = true;
                        const staleVisible = {
                            target: latest.target,
                            intersectionRatio: 1,
                            isIntersecting: true,
                        };
                        callback([staleVisible, latest], observer);
                        return;
                    }
                    callback(entries, observer);
                }, options);
            }
        };
    });
    await page.setViewportSize({ width: 1280, height: 720 });
    await page.goto("/#motion");
    const film = page.locator("#film");
    await expect(film).toHaveAttribute("src", "/motion/depth.mp4");
    await expect.poll(() => film.evaluate((v) => v.videoWidth)).toBeGreaterThan(0);
    await expect(film).toHaveJSProperty("paused", false);
    await page.evaluate(() => window.scrollTo(0, 0));
    await expect(film).toHaveJSProperty("paused", true);
});

test("unloaded demos show manifest duration and make zero MP4 requests before Play", async ({
    page,
}) => {
    await page.clock.install();
    const requests = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) requests.push(new URL(request.url()).pathname);
    });

    // Offscreen on /
    await page.setViewportSize({ width: 1200, height: 620 });
    await page.goto("/");
    const film = page.locator("#film");
    const slider = page.getByRole("slider", { name: "Demo position" });
    await expect(slider).toBeDisabled();
    await expect(page.locator(".runtime")).toHaveText("0:00 / 0:09");
    await expect(slider).toHaveAttribute("aria-valuetext", "0 seconds of 9.9 seconds");
    await expect(film).not.toHaveAttribute("src", /.+/);
    await expect(film.locator("source")).toHaveCount(0);
    await expectPlaybackDeferred(film);
    expect(requests, "offscreen / requests").toEqual([]);

    // Reduced motion on /#motion
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/#motion");
    await expect(film).toHaveJSProperty("paused", true);
    await expect(film).not.toHaveAttribute("src", /.+/);
    await expect(page.locator(".runtime")).toHaveText("0:00 / 0:09");
    await expect(slider).toHaveAttribute("aria-valuetext", "0 seconds of 9.9 seconds");
    await page.getByRole("tab", { name: "Loop" }).click();
    await expect(page.locator(".runtime")).toHaveText("0:00 / 0:07");
    await expect(slider).toHaveAttribute("aria-valuetext", "0 seconds of 7.6 seconds");
    await expect(film).not.toHaveAttribute("src", /.+/);
    await expectPlaybackDeferred(film);
    expect(requests, "reduced motion /#motion requests").toEqual([]);

    // Save-Data on /#motion
    await page.emulateMedia({ reducedMotion: "no-preference" });
    await page.addInitScript(() =>
        Object.defineProperty(navigator, "connection", { value: { saveData: true } }),
    );
    await page.goto("about:blank");
    await page.goto("/#motion");
    await expect(film).toHaveJSProperty("paused", true);
    await expect(film).not.toHaveAttribute("src", /.+/);
    await expect(page.locator(".runtime")).toHaveText("0:00 / 0:09");
    await expect(slider).toHaveAttribute("aria-valuetext", "0 seconds of 9.9 seconds");
    await expectPlaybackDeferred(film);
    expect(requests, "Save-Data /#motion requests").toEqual([]);
});

test("quiet modes enforce one-clip consent, preserve explicit play when relaxing one restriction, and honor manual pause", async ({
    page,
}) => {
    await page.clock.install();
    const requests = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) requests.push(new URL(request.url()).pathname);
    });
    await page.addInitScript(() =>
        Object.defineProperty(navigator, "connection", {
            value: Object.assign(new EventTarget(), { saveData: false }),
        }),
    );

    // Part 1: reduced motion one-clip consent and manual pause surviving preference relaxation
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/#motion");
    const film = page.locator("#film");
    await expect(page.locator(".runtime")).toHaveText("0:00 / 0:09");
    expect(requests).toEqual([]);
    await page.locator("#playback").click();
    await expect(film).toHaveJSProperty("paused", false);
    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);
    await expect(film).not.toHaveAttribute("src", /.+/);
    await expect(page.locator(".runtime")).toHaveText("0:00 / 0:09");
    await expect(page.getByRole("slider", { name: "Demo position" })).toHaveAttribute(
        "aria-valuetext",
        "0 seconds of 9.8 seconds",
    );
    expect([...new Set(requests)]).toEqual(["/motion/depth.mp4"]);
    await page.locator("#playback").click();
    await expect(film).toHaveJSProperty("paused", false);
    await page.locator("#playback").click();
    await expect(film).toHaveJSProperty("paused", true);
    await page.emulateMedia({ reducedMotion: "no-preference" });
    await page.getByRole("tab", { name: "Snap" }).click();
    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(page.locator("#playback")).toHaveAccessibleName("Play demo");
    await expect(film).toHaveJSProperty("paused", true);
    await expectPlaybackDeferred(film);
    expect([...new Set(requests)]).toEqual(["/motion/depth.mp4", "/motion/carousel.mp4"]);

    // Part 2: mid-clip preference toggles & relaxing one quiet preference while the other stays active
    await page.goto("about:blank");
    await page.goto("/#motion");
    await expect(film).toHaveJSProperty("paused", false);

    // Enabling reducedMotion mid-clip pauses immediately
    await page.emulateMedia({ reducedMotion: "reduce" });
    await expect(film).toHaveJSProperty("paused", true);
    await page.emulateMedia({ reducedMotion: "no-preference" });
    await expect(film).toHaveJSProperty("paused", false);

    // Enabling saveData mid-clip pauses immediately
    await page.evaluate(() => {
        navigator.connection.saveData = true;
        navigator.connection.dispatchEvent(new Event("change"));
    });
    await expect(film).toHaveJSProperty("paused", true);

    // Both reducedMotion and saveData active -> explicit Play starts clip
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.locator("#playback").click();
    await expect(film).toHaveJSProperty("paused", false);

    // Relaxing saveData (true -> false) while reducedMotion is STILL reduce MUST NOT pause explicit play
    await page.evaluate(() => {
        navigator.connection.saveData = false;
        navigator.connection.dispatchEvent(new Event("change"));
    });
    await expectPlaybackAdvances(film);

    // Turning saveData back ON pauses the active explicit clip
    await page.evaluate(() => {
        navigator.connection.saveData = true;
        navigator.connection.dispatchEvent(new Event("change"));
    });
    await expect(film).toHaveJSProperty("paused", true);

    // Explicit Play again, then relax reducedMotion while saveData is STILL true -> MUST NOT pause
    await page.locator("#playback").click();
    await expect(film).toHaveJSProperty("paused", false);
    await page.emulateMedia({ reducedMotion: "no-preference" });
    await expectPlaybackAdvances(film);

    // Save-Data one-clip consent: switching to Next demo stays paused with zero fetch
    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);
    await expect(film).not.toHaveAttribute("src", /.+/);

    // Manual pause survives relaxing saveData (true -> false)
    await page.locator("#playback").click();
    await expect(film).toHaveJSProperty("paused", false);
    await page.locator("#playback").click();
    await expect(film).toHaveJSProperty("paused", true);
    await page.evaluate(() => {
        navigator.connection.saveData = false;
        navigator.connection.dispatchEvent(new Event("change"));
    });
    await expectPlaybackDeferred(film);
});

test("clicking Play or the video while its poster is still loading starts playback immediately", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    const pendingPosters = [];
    const releasePosters = () => {
        while (pendingPosters.length) pendingPosters.pop()();
    };
    await page.route("**/motion/*.webp", async (route) => {
        if (route.request().url().endsWith("-thumb.webp")) {
            await route.continue();
            return;
        }
        await new Promise((resolve) => pendingPosters.push(resolve));
        await route.continue().catch(() => {});
    });
    try {
        await page.goto("/#motion", { waitUntil: "domcontentloaded" });
        const film = page.locator("#film");
        await expect(film).toHaveJSProperty("paused", true);
        await expect.poll(() => pendingPosters.length).toBeGreaterThan(0);

        // Click Play while initial poster is still held in flight
        await page.locator("#playback").click();
        await expect(film).toHaveJSProperty("paused", false);
        await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
        expect(pendingPosters.length).toBeGreaterThan(0);

        // Switch to Carousel and click #film directly while carousel poster is also held in flight
        const postersBefore = pendingPosters.length;
        await page.getByRole("tab", { name: "Carousel" }).click();
        await expect(film).toHaveJSProperty("paused", true);
        await expect.poll(() => pendingPosters.length).toBeGreaterThan(postersBefore);
        await film.click();
        await expect(film).toHaveJSProperty("paused", false);
        await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    } finally {
        releasePosters();
        await page.unroute("**/motion/*.webp");
    }
});

test("sticky header, overlays and background tab suspend playback without overriding manual pause", async ({
    page,
}) => {
    await page.clock.install();
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/#motion");
    const film = page.locator("#film");
    await expect(film).toHaveJSProperty("paused", false);

    // Search dialog open / close
    await page.keyboard.press("Control+k");
    await expect(page.locator("#finder")).toBeVisible();
    await expect(film).toHaveJSProperty("paused", true);
    await page.keyboard.press("Escape");
    await expect(page.locator("#finder")).toBeHidden();
    await expect(film).toHaveJSProperty("paused", false);

    const clickSticky = async (selector) => {
        const box = await page.locator(selector).boundingBox();
        await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2);
    };

    // Mobile menu open / close
    const menu = page.locator("#menu");
    await clickSticky("#menu");
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await expect(page.locator("#main-nav")).toHaveClass(/\bshow\b/);
    await expect(film).toHaveJSProperty("paused", true);
    await page.keyboard.press("Escape");
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(film).toHaveJSProperty("paused", false);

    // Version switcher open / close
    await clickSticky(".version summary");
    await expect(page.locator(".version")).toHaveAttribute("open", "");
    await expect(film).toHaveJSProperty("paused", true);
    await page.keyboard.press("Escape");
    await expect(page.locator(".version")).not.toHaveAttribute("open", "");
    await expect(film).toHaveJSProperty("paused", false);

    // Background tab (document.hidden + visibilitychange)
    await page.evaluate(() => {
        window.__hidden = true;
        Object.defineProperty(document, "hidden", {
            configurable: true,
            get: () => window.__hidden,
        });
        document.dispatchEvent(new Event("visibilitychange"));
    });
    await expect(film).toHaveJSProperty("paused", true);
    await page.evaluate(() => {
        window.__hidden = false;
        document.dispatchEvent(new Event("visibilitychange"));
    });
    await expect(film).toHaveJSProperty("paused", false);

    // Sticky header obscuring >50% pauses, revealing >50% resumes
    await film.evaluate((el) => {
        const headerBottom = Math.ceil(
            document.querySelector("header").getBoundingClientRect().bottom,
        );
        const rect = el.getBoundingClientRect();
        // Leave 40% of film unobscured below sticky header
        window.scrollBy(0, rect.bottom - (headerBottom + rect.height * 0.4));
    });
    await expect(film).toHaveJSProperty("paused", true);
    await film.evaluate((el) => {
        const headerBottom = Math.ceil(
            document.querySelector("header").getBoundingClientRect().bottom,
        );
        const rect = el.getBoundingClientRect();
        // Reveal 65% of film below sticky header
        window.scrollBy(0, rect.bottom - (headerBottom + rect.height * 0.65));
    });
    await expect(film).toHaveJSProperty("paused", false);

    // Manual pause must survive closing every overlay, tab foreground, and scroll back
    await page.getByRole("button", { name: "Pause demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);

    await page.keyboard.press("Control+k");
    await page.keyboard.press("Escape");
    await clickSticky("#menu");
    await page.keyboard.press("Escape");
    await clickSticky(".version summary");
    await page.keyboard.press("Escape");
    await page.evaluate(() => {
        window.__hidden = true;
        document.dispatchEvent(new Event("visibilitychange"));
        window.__hidden = false;
        document.dispatchEvent(new Event("visibilitychange"));
    });
    await film.evaluate((el) => window.scrollBy(0, el.getBoundingClientRect().bottom + 2));
    await expect(film).not.toBeInViewport();
    await film.evaluate((el) => el.scrollIntoView({ block: "center" }));
    await expect(film).toBeInViewport();
    await expectPlaybackDeferred(film);
});

test("sticky header unobscured area boundary works accurately at fractional DPR", async ({
    browser,
    baseURL,
}) => {
    const context = await browser.newContext({
        baseURL,
        viewport: { width: 390, height: 844 },
        deviceScaleFactor: 1.25,
    });
    const page = await context.newPage();
    try {
        await page.goto("/#motion");
        const film = page.locator("#film");
        await expect(film).toHaveJSProperty("paused", false);

        // Add fractional height to header border/padding to exercise ceil(bottom) consistency
        await page.evaluate(() => {
            document.querySelector("header").style.paddingBottom = "0.4px";
        });
        await film.evaluate((el) => {
            const headerBottom = Math.ceil(
                document.querySelector("header").getBoundingClientRect().bottom,
            );
            const rect = el.getBoundingClientRect();
            window.scrollBy(0, rect.bottom - (headerBottom + rect.height * 0.45));
        });
        await expect(film).toHaveJSProperty("paused", true);

        await film.evaluate((el) => {
            const headerBottom = Math.ceil(
                document.querySelector("header").getBoundingClientRect().bottom,
            );
            const rect = el.getBoundingClientRect();
            window.scrollBy(0, rect.bottom - (headerBottom + rect.height * 0.56));
        });
        await expect(film).toHaveJSProperty("paused", false);

        // Horizontal unobscured area < 50% also pauses, restoring >= 50% resumes
        await film.evaluate((el) => {
            el.style.transform = `translateX(${Math.ceil(window.innerWidth * 0.65)}px)`;
            window.dispatchEvent(new Event("resize"));
        });
        await expect(film).toHaveJSProperty("paused", true);
        await film.evaluate((el) => {
            el.style.transform = "";
            window.dispatchEvent(new Event("resize"));
        });
        await expect(film).toHaveJSProperty("paused", false);
    } finally {
        await context.close();
    }
});

test("only the final selection requests video when browsing rapidly", async ({ page }) => {
    const requests = new Set();
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) requests.add(new URL(request.url()).pathname);
    });
    await page.clock.install({ time: 1_700_000_000_000 });
    await page.clock.pauseAt(1_700_000_000_000);
    await page.goto("/#motion");
    const film = page.locator("#film");
    await page.evaluate(() => document.fonts.ready);
    await page.clock.runFor(250);
    await expect(film).toHaveJSProperty("paused", false);
    const next = page.locator('[data-step="1"]');
    for (let i = 0; i < 5; i++) {
        await next.click();
        if (i < 4) await page.clock.runFor(100);
    }
    await page.clock.runFor(120);
    expect([...requests]).toEqual(["/motion/depth.mp4"]);
    await page.clock.runFor(100);
    await expect(film).toHaveAttribute("src", "/motion/mosaic.mp4");
    await expect(film).toHaveJSProperty("paused", false);
    expect([...requests]).toEqual(["/motion/depth.mp4", "/motion/mosaic.mp4"]);
});

test("keyboard scrubbing updates valuetext and runtime synchronously and pointer seeking remains precise", async ({
    page,
}) => {
    await page.goto("/#motion");
    await page.getByRole("tab", { name: "Loop" }).click();
    const seek = page.getByRole("slider", { name: "Demo position" });
    const film = page.locator("#film");
    await expect(film).toHaveAttribute("src", "/motion/loop.mp4");
    await expect(seek).toBeEnabled();
    await page.getByRole("button", { name: "Pause demo" }).click();

    await seek.press("Home");
    await expect(seek).toHaveAttribute("aria-valuetext", "0 seconds of 7.6 seconds");
    await expect(page.locator(".runtime")).toHaveText("0:00 / 0:07");

    // Verify synchronous update directly inside keydown without waiting for async timeupdate
    const syncState = await seek.evaluate((input) => {
        input.dispatchEvent(
            new KeyboardEvent("keydown", { key: "ArrowRight", bubbles: true, cancelable: true }),
        );
        return {
            valuetext: input.getAttribute("aria-valuetext"),
            runtime: document.querySelector(".runtime").textContent,
            value: Number(input.value),
        };
    });
    expect(syncState.valuetext).toBe("1 second of 7.6 seconds");
    expect(syncState.runtime).toBe("0:01 / 0:07");
    expect(syncState.value).toBeGreaterThan(100);

    // Real keyboard navigation: PageUp, PageDown, End, ArrowLeft, Home
    await seek.press("PageUp");
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeCloseTo(3, 1);
    await expect(seek).toHaveAttribute("aria-valuetext", "3 seconds of 7.6 seconds");
    await expect(page.locator(".runtime")).toHaveText("0:03 / 0:07");

    await seek.press("PageDown");
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeCloseTo(1, 1);
    await expect(seek).toHaveAttribute("aria-valuetext", "1 second of 7.6 seconds");

    await seek.press("End");
    await expect.poll(() => film.evaluate((v) => v.duration - v.currentTime)).toBeLessThan(0.05);
    await expect(seek).toHaveAttribute("aria-valuetext", "7.6 seconds of 7.6 seconds");

    await seek.press("ArrowLeft");
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeCloseTo(6.6, 1);
    await expect(seek).toHaveAttribute("aria-valuetext", "6.6 seconds of 7.6 seconds");

    await seek.press("Home");
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBe(0);
    await expect(seek).toHaveAttribute("aria-valuetext", "0 seconds of 7.6 seconds");

    // Pointer seeking remains precise (1/1000 slider precision)
    await seek.fill("333");
    await expect
        .poll(() => film.evaluate((v) => Math.abs(v.currentTime / v.duration - 0.333)))
        .toBeLessThan(0.015);
    await expect(seek).toHaveAttribute("aria-valuetext", "2.5 seconds of 7.6 seconds");
});

test("blocked codec and offline errors show dynamic fallback, keep GIF working, guard video clicks, and manage retry focus", async ({
    page,
}) => {
    await page.clock.install();
    await page.emulateMedia({ reducedMotion: "reduce" });
    let mode = "abort";
    let requests = 0;
    await page.route("**/motion/depth.mp4", async (route) => {
        requests += 1;
        if (mode === "abort") {
            await route.abort();
            return;
        }
        if (mode === "invalid") {
            await route.fulfill({
                status: 200,
                contentType: "video/mp4",
                body: "invalid media bytes",
            });
            return;
        }
        await route.continue();
    });

    await page.goto("/#motion");
    const film = page.locator("#film");
    const play = page.locator("#playback");
    const fallback = page.locator(".media-fallback");
    const status = fallback.locator('[role="status"]');
    const retry = page.getByRole("button", { name: "Retry demo" });

    // Status text must NOT be statically pre-populated while hidden
    expect(await status.evaluate((el) => el.textContent.trim())).toBe("");

    // Attempt 1 (offline / aborted): focus on #playback -> transfers to Retry button
    await play.focus();
    await page.keyboard.press("Enter");
    await expect(fallback).toBeVisible();
    await expect(page.locator(".playbar")).toBeHidden();
    await expect(status).toHaveText("Video unavailable. Try again or download the GIF.");
    await expect(retry).toBeFocused();

    // Clicking <video> while fallback is visible must NOT corrupt state or trigger another fetch
    const requestsAfterError = requests;
    await film.click();
    await expectPlaybackDeferred(film);
    await expect(fallback).toBeVisible();
    await expect(page.locator(".playbar")).toBeHidden();
    expect(requests).toBe(requestsAfterError);

    // GIF download remains functional while MP4 fails
    const download = page.waitForEvent("download");
    await page.getByRole("tabpanel").getByText("Download GIF").click();
    expect((await download).suggestedFilename()).toBe("parchment-depth.gif");

    // Attempt 2 (blocked/invalid codec on Retry): repeated failure returns focus to Retry and re-populates status
    mode = "invalid";
    await retry.focus();
    await page.keyboard.press("Enter");
    await expect(fallback).toBeVisible();
    await expect(status).toHaveText("Video unavailable. Try again or download the GIF.");
    await expect(retry).toBeFocused();

    // Attempt 3 (recovery on Retry): focus moves to #playback, status clears, playback recovers
    mode = "ok";
    await retry.click();
    await expect(play).toBeFocused();
    await expect(fallback).toBeHidden();
    expect(await status.evaluate((el) => el.textContent.trim())).toBe("");
    await expect(page.locator(".playbar")).toBeVisible();
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    await expect(film).toHaveJSProperty("paused", false);

    // Clicking <video> after recovery toggles pause cleanly (proving earlier guarded click didn't corrupt state)
    await film.click();
    await expect(film).toHaveJSProperty("paused", true);
});

test("a blocked autoplay request leaves a working Play control without showing error fallback", async ({
    page,
}) => {
    await page.addInitScript(() => {
        const play = HTMLMediaElement.prototype.play;
        HTMLMediaElement.prototype.play = function () {
            HTMLMediaElement.prototype.play = play;
            document.documentElement.dataset.blocked = "true";
            return Promise.reject(new DOMException("Autoplay blocked", "NotAllowedError"));
        };
    });
    await page.goto("/#motion");
    await expect(page.locator("html")).toHaveAttribute("data-blocked", "true");
    await expect(page.locator(".media-fallback")).toBeHidden();
    await page.getByRole("button", { name: "Play demo" }).click();
    await expect
        .poll(() => page.locator("#film").evaluate((v) => v.currentTime))
        .toBeGreaterThan(0);
    await expect(page.locator(".media-fallback")).toBeHidden();
});

test("clip changes announce once in demo-change, clear after a short timer, and stay silent on re-activation", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.clock.install({ time: 1_700_000_000_000 });
    await page.clock.pauseAt(1_700_000_000_000);
    await page.goto("/#motion");
    const stories = page.locator(".stories");
    const live = page.locator(".demo-change");

    await expect(stories).not.toHaveAttribute("aria-live", /.+/);
    await expect(live).toHaveAttribute("aria-live", "polite");
    await expect(live).toHaveAttribute("aria-atomic", "true");
    await expect(live).toHaveText("");

    await page.evaluate(() => {
        window.__demoMutations = [];
        const target = document.querySelector(".demo-change");
        new MutationObserver(() => {
            window.__demoMutations.push(target.textContent);
        }).observe(target, { childList: true, characterData: true, subtree: true });
    });

    // Re-activating the already-selected tab emits zero mutations
    const parallax = page.getByRole("tab", { name: "Parallax" });
    await parallax.click();
    await parallax.press("Enter");
    expect(await page.evaluate(() => window.__demoMutations)).toEqual([]);

    // Explicit switch announces once, then clears after 1500ms timer
    await page.getByRole("tab", { name: "Carousel" }).click();
    await expect(live).toHaveText("A peek at the next print");
    expect(
        await page.evaluate(() => window.__demoMutations.filter((text) => text.length > 0)),
    ).toEqual(["A peek at the next print"]);
    await page.clock.runFor(1600);
    await expect(live).toHaveText("");

    // Re-activating Carousel emits zero mutations
    await page.evaluate(() => {
        window.__demoMutations = [];
    });
    await page.getByRole("tab", { name: "Carousel" }).click();
    expect(await page.evaluate(() => window.__demoMutations)).toEqual([]);

    // Rapid clip switching cancels an earlier 1500ms clear timer
    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(live).toHaveText("Feel the end of the grid");
    await page.clock.runFor(1000);
    await expect(live).toHaveText("Feel the end of the grid");
    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(live).toHaveText("A strip with no last stop");
    await page.clock.runFor(700);
    await expect(live).toHaveText("A strip with no last stop");
    await page.clock.runFor(900);
    await expect(live).toHaveText("");
    expect(
        await page.evaluate(() => window.__demoMutations.filter((text) => text.length > 0)),
    ).toEqual(["Feel the end of the grid", "A strip with no last stop"]);
});

test("stale play rejection after clip switch does not trigger fallback", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.addInitScript(() => {
        const nativePlay = HTMLMediaElement.prototype.play;
        window.__deferNextPlay = true;
        HTMLMediaElement.prototype.play = function () {
            if (window.__deferNextPlay) {
                window.__deferNextPlay = false;
                nativePlay.call(this).catch(() => {});
                return new Promise((_resolve, reject) => {
                    window.__rejectDeferredPlay = reject;
                });
            }
            return nativePlay.call(this);
        };
    });

    await page.goto("/#motion");
    const film = page.locator("#film");
    const play = page.locator("#playback");
    const fallback = page.locator(".media-fallback");

    await play.click();
    await expect
        .poll(() => page.evaluate(() => typeof window.__rejectDeferredPlay))
        .toBe("function");

    await page.getByRole("tab", { name: "Carousel" }).click();
    await play.click();
    await expect(film).toHaveAttribute("src", "/motion/carousel.mp4");
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);

    await page.evaluate(() => {
        window.__rejectDeferredPlay(new DOMException("blocked", "NotSupportedError"));
    });
    await expectPlaybackAdvances(film);
    await expect(fallback).toBeHidden();
    await expect(page.locator(".playbar")).toBeVisible();
    await expect(film).toHaveJSProperty("paused", false);
    const timeAfterSettle = await film.evaluate((v) => v.currentTime);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(timeAfterSettle);
});

test("stale play rejection after retry does not trigger fallback and update skips redundant play calls", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.addInitScript(() => {
        const nativePlay = HTMLMediaElement.prototype.play;
        window.__playCalls = 0;
        window.__deferNextPlay = true;
        HTMLMediaElement.prototype.play = function () {
            window.__playCalls += 1;
            if (window.__deferNextPlay) {
                window.__deferNextPlay = false;
                nativePlay.call(this).catch(() => {});
                return new Promise((_resolve, reject) => {
                    window.__rejectDeferredPlay = reject;
                });
            }
            return nativePlay.call(this);
        };
    });

    let failDepth = true;
    await page.route("**/motion/depth.mp4", async (route) => {
        if (failDepth) {
            await route.abort();
            return;
        }
        await route.continue();
    });

    await page.goto("/#motion");
    const film = page.locator("#film");
    const play = page.locator("#playback");
    const fallback = page.locator(".media-fallback");

    await play.click();
    await expect(fallback).toBeVisible();
    await expect
        .poll(() => page.evaluate(() => typeof window.__rejectDeferredPlay))
        .toBe("function");

    failDepth = false;
    await page.getByRole("button", { name: "Retry demo" }).click();
    await expect(fallback).toBeHidden();
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);

    await page.evaluate(() => {
        window.__rejectDeferredPlay(new DOMException("blocked", "NotSupportedError"));
    });
    await expectPlaybackAdvances(film);
    await expect(fallback).toBeHidden();
    await expect(fallback.locator('[role="status"]')).toHaveText("");
    await expect(page.locator(".playbar")).toBeVisible();
    await expect(film).toHaveJSProperty("paused", false);
    const timeAfterRetrySettle = await film.evaluate((v) => v.currentTime);
    await expect
        .poll(() => film.evaluate((v) => v.currentTime))
        .toBeGreaterThan(timeAfterRetrySettle);

    // Triggering update() while explicitly playing must not redundantly call play()
    const playCallsBeforeUpdate = await page.evaluate(() => window.__playCalls);
    await page.evaluate(() => {
        window.dispatchEvent(new Event("resize"));
        document.dispatchEvent(new Event("visibilitychange"));
    });
    expect(await page.evaluate(() => window.__playCalls)).toBe(playCallsBeforeUpdate);
});

test("missing duration clears timeline metadata", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/#motion");
    const seek = page.getByRole("slider", { name: "Demo position" });
    const runtime = page.locator(".runtime");

    await expect(runtime).toHaveText("0:00 / 0:09");
    await expect(seek).toHaveAttribute("aria-valuetext", "0 seconds of 9.9 seconds");
    await page.evaluate(() => {
        document.querySelector("#story-carousel").dataset.duration = "";
    });
    await page.getByRole("tab", { name: "Carousel" }).click();
    await expect(seek).toBeDisabled();
    await expect(seek).toHaveValue("0");
    await expect(runtime).toHaveText("");
    await expect(seek).not.toHaveAttribute("aria-valuetext", /.+/);
});

test("retry resets timeline synchronously before media reloads", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/#motion");
    const film = page.locator("#film");
    const play = page.locator("#playback");
    const seek = page.getByRole("slider", { name: "Demo position" });
    const runtime = page.locator(".runtime");
    const fallback = page.locator(".media-fallback");

    await play.click();
    await expect(seek).toBeEnabled();
    await play.click();
    await expect(film).toHaveJSProperty("paused", true);
    await seek.fill("400");
    await expect(seek).toHaveValue("400");
    await expect(runtime).toHaveText("0:03 / 0:09");

    let releaseRetry;
    await page.route("**/motion/depth.mp4", async (route) => {
        await new Promise((resolve) => {
            releaseRetry = resolve;
        });
        await route.continue().catch(() => {});
    });
    try {
        await page.evaluate(() => {
            const video = document.querySelector("#film");
            Object.defineProperty(video, "error", {
                configurable: true,
                value: { code: 2 },
            });
            video.dispatchEvent(new Event("error"));
        });
        await expect(fallback).toBeVisible();
        const afterRetrySync = await page.evaluate(() => {
            const video = document.querySelector("#film");
            delete video.error;
            document.querySelector(".media-fallback button").click();
            const input = document.querySelector(".playbar input");
            return {
                disabled: input.disabled,
                value: input.value,
                runtime: document.querySelector(".runtime").textContent,
                valuetext: input.getAttribute("aria-valuetext"),
            };
        });
        expect(afterRetrySync).toEqual({
            disabled: true,
            value: "0",
            runtime: "0:00 / 0:09",
            valuetext: "0 seconds of 9.9 seconds",
        });
    } finally {
        releaseRetry?.();
        await page.unroute("**/motion/depth.mp4");
    }
});

test("switching clips while fallback is focused restores focus to Play", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.route("**/motion/depth.mp4", (route) => route.abort());
    await page.goto("/#motion");
    const play = page.locator("#playback");
    const fallback = page.locator(".media-fallback");
    const retry = page.getByRole("button", { name: "Retry demo" });

    await play.focus();
    await page.keyboard.press("Enter");
    await expect(fallback).toBeVisible();
    await expect(retry).toBeFocused();
    await page.evaluate(() => {
        document.querySelector('[data-step="1"]').click();
    });
    await expect(fallback).toBeHidden();
    await expect(play).toBeFocused();
});

test("switching clips or retrying within 50ms cancels fallback status announcement", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.clock.install({ time: 1_700_000_000_000 });
    await page.clock.pauseAt(1_700_000_000_000);
    let failDepth = true;
    await page.route("**/motion/depth.mp4", async (route) => {
        if (failDepth) {
            await route.abort();
            return;
        }
        await route.continue();
    });

    await page.goto("/#motion");
    const film = page.locator("#film");
    const play = page.locator("#playback");
    const fallback = page.locator(".media-fallback");
    const status = fallback.locator('[role="status"]');

    await page.evaluate(() => {
        window.__statusMutations = [];
        const target = document.querySelector('.media-fallback [role="status"]');
        new MutationObserver(() => {
            if (target.textContent.trim().length > 0)
                window.__statusMutations.push(target.textContent);
        }).observe(target, { childList: true, characterData: true, subtree: true });
    });

    // Branch 1: switching clips within <50ms cancels fallbackAnnounce
    await play.click();
    await expect(fallback).toBeVisible();
    await expect(status).toHaveText("");
    await page.clock.runFor(20);
    await expect(status).toHaveText("");
    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(fallback).toBeHidden();
    await page.clock.runFor(200);
    await expect(fallback).toBeHidden();
    await expect(status).toHaveText("");
    expect(await page.evaluate(() => window.__statusMutations)).toEqual([]);

    // Branch 2: retrying within <50ms cancels fallbackAnnounce
    await page.getByRole("tab", { name: "Parallax" }).click();
    await play.click();
    await expect(fallback).toBeVisible();
    await expect(status).toHaveText("");
    await page.clock.runFor(20);
    await expect(status).toHaveText("");
    failDepth = false;
    await page.getByRole("button", { name: "Retry demo" }).click();
    await expect(fallback).toBeHidden();
    await page.clock.runFor(200);
    await expect(fallback).toBeHidden();
    await expect(status).toHaveText("");
    expect(await page.evaluate(() => window.__statusMutations)).toEqual([]);
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
});

test("showcase passes axe accessibility with error fallback visible in light and dark schemes", async ({
    page,
}) => {
    await page.route(/\/(?:motion|compact)\/depth(?:-[0-9a-f]{12})?\.mp4$/, (route) =>
        route.abort(),
    );
    for (const [width, height] of [
        [1280, 720],
        [390, 844],
    ]) {
        for (const colorScheme of ["light", "dark"]) {
            await page.emulateMedia({ colorScheme });
            await page.setViewportSize({ width, height });
            await page.goto("about:blank");
            await page.goto("/#motion");
            await expect(page.locator(".media-fallback")).toBeVisible();
            await expect(page.locator('.media-fallback [role="status"]')).toContainText(
                "Video unavailable",
            );
            const results = await new AxeBuilder({ page })
                .include("#motion")
                .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                .analyze();
            expect(
                results.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
                `${width}x${height} ${colorScheme} fallback`,
            ).toEqual([]);
        }
    }
});

test("direct demo links select only the target clip, respect fragment scroll, and sync the version switcher", async ({
    page,
}) => {
    const media = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) media.push(new URL(request.url()).pathname);
    });

    await page.goto("/#demo-carousel");
    const selected = page.locator('.reel [aria-selected="true"]');
    const film = page.locator("#film");
    await expect(selected).toHaveText("Carousel");
    await expect(page.locator("#position")).toHaveText("02");
    await expect(page.getByRole("tabpanel")).toContainText("A peek at the next print");
    await expect(page.locator(".runtime")).toContainText("0:09");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/#demo-carousel");
    await expect(film).toHaveAttribute("src", "/motion/carousel.mp4");
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    expect(await page.evaluate(() => window.scrollY)).toBeGreaterThan(0);
    expect([...new Set(media)]).toEqual(["/motion/carousel.mp4"]);

    media.length = 0;
    await page.goto("/next/#demo-mosaic");
    await expect(selected).toHaveText("Mosaic");
    await expect(page.locator("#position")).toHaveText("11");
    await expect(page.getByRole("tabpanel")).toContainText("A changing rhythm of tiles");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/#demo-mosaic");
    await expect(film).toHaveAttribute("src", "/motion/mosaic.mp4");
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    expect([...new Set(media)]).toEqual(["/motion/mosaic.mp4"]);

    media.length = 0;
    await page.goto("/next/#demo-coverflow");
    await expect(selected).toHaveText("CoverFlow 3D");
    await expect(page.locator("#position")).toHaveText("01");
    await expect(page.getByRole("tabpanel")).toContainText("Tilt prints in 3D depth");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/#motion");
    await expect(film).toHaveAttribute("src", "/motion/coverflow.mp4");
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    expect([...new Set(media)]).toEqual(["/motion/coverflow.mp4"]);

    media.length = 0;
    await page.goto("/next/#demo-tv-browse");
    await expect(selected).toHaveText("Google TV");
    await expect(page.locator("#position")).toHaveText("05");
    await expect(page.getByRole("tabpanel")).toContainText("Browse rails on a 10-foot screen");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/#motion");
    await expect(film).toHaveAttribute("src", "/motion/tv-browse.mp4");
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
    expect([...new Set(media)]).toEqual(["/motion/tv-browse.mp4"]);

    // Unknown hash selects index 0 without clobbering location.hash or leaking onto .version a
    await page.goto("/#unknown");
    await expect(selected).toHaveText("Parallax");
    await expect(page.locator("#position")).toHaveText("01");
    expect(await page.evaluate(() => location.hash)).toBe("#unknown");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/");
    expect(await page.evaluate(() => window.scrollY)).toBe(0);

    // Navigating to a non-showcase anchor (#content) clears showcase hash from .version a without clobbering location.hash
    await page.goto("/#demo-carousel");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/#demo-carousel");
    await page.locator("#skip").evaluate((el) => el.click());
    await expect.poll(() => page.evaluate(() => location.hash)).toBe("#content");
    await expect(selected).toHaveText("Carousel");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/");
});

test("selecting demos updates the hash and version switcher without adding history entries", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto("/#motion");
    const historyBefore = await page.evaluate(() => history.length);
    const versionLink = page.locator(".version a");

    await page.getByRole("tab", { name: "Carousel" }).click();
    await expect(page).toHaveURL(/\/#demo-carousel$/);
    await expect(versionLink).toHaveAttribute("href", "/next/#demo-carousel");
    expect(await page.evaluate(() => history.length)).toBe(historyBefore);

    const carousel = page.getByRole("tab", { name: "Carousel" });
    await carousel.press("ArrowRight");
    await page.getByRole("tab", { name: "Edge stretch" }).press("ArrowRight");
    await expect(page).toHaveURL(/\/#demo-loop$/);
    await expect(versionLink).toHaveAttribute("href", "/next/#demo-loop");
    expect(await page.evaluate(() => history.length)).toBe(historyBefore);

    await page.getByRole("button", { name: "Next demo" }).click();
    await expect(page).toHaveURL(/\/#demo-parallax$/);
    await expect(versionLink).toHaveAttribute("href", "/next/#demo-parallax");
    expect(await page.evaluate(() => history.length)).toBe(historyBefore);
});

test("manual pause and selected demo survive guide visits via Back and reset cleanly on Back to empty hash", async ({
    page,
}) => {
    await page.clock.install();
    const media = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) media.push(new URL(request.url()).pathname);
    });

    await page.goto("/#demo-carousel");
    const selected = page.locator('.reel [aria-selected="true"]');
    const film = page.locator("#film");
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", false);
    await page.getByRole("button", { name: "Pause demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);

    await selected.press("ArrowRight");
    await selected.press("ArrowRight");
    await expect(selected).toHaveText("Loop");
    await expect(page).toHaveURL(/\/#demo-loop$/);
    expect([...new Set(media)]).toEqual(["/motion/carousel.mp4"]);

    const countBeforeGuide = media.length;
    await page.getByRole("tabpanel").getByText("Read the guide").click();
    await expect(page).toHaveURL(/\/guides\/snapping\/$/);
    await page.goBack();
    await expect(page).toHaveURL(/\/#demo-loop$/);
    await expect(selected).toHaveText("Loop");
    await expect(page.locator("#position")).toHaveText("04");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/#demo-loop");
    await expect(film).toHaveJSProperty("paused", true);
    await expect(page.locator("#playback")).toHaveAccessibleName("Play demo");
    await expectPlaybackDeferred(film);
    expect(media.slice(countBeforeGuide)).toEqual([]);

    // Back to empty hash ("/") restores index 0 and clears stale .version a hash; Forward restores paused Carousel
    await page.goto("/");
    await expect(selected).toHaveText("Parallax");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/");
    await page.getByRole("link", { name: "Watch the scrolling demos" }).click();
    await expect(page).toHaveURL(/\/#motion$/);
    await page.getByRole("tab", { name: "Carousel" }).click();
    await expect(page).toHaveURL(/\/#demo-carousel$/);
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/#demo-carousel");
    await expect(film).toHaveJSProperty("paused", false);
    await page.getByRole("button", { name: "Pause demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);

    await page.goBack();
    await expect(page).toHaveURL(/^http:\/\/[^/]+\/$/);
    await expect(selected).toHaveText("Parallax");
    await expect(page.locator("#position")).toHaveText("01");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/");

    // Scrolling into view after Back to "/" resumes unpaused playback on Parallax
    await film.scrollIntoViewIfNeeded();
    await expect(film).toHaveAttribute("src", "/motion/depth.mp4");
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);

    await page.goForward();
    await expect(page).toHaveURL(/\/#demo-carousel$/);
    await expect(selected).toHaveText("Carousel");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/#demo-carousel");
    await expect(film).toHaveJSProperty("paused", true);
    await expect(page.locator("#playback")).toHaveAccessibleName("Play demo");
    await expectPlaybackDeferred(film);
});

test("version switches preserve selected demo and manual pause in both directions and clear pause on Play", async ({
    page,
}) => {
    await page.clock.install();
    const media = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) media.push(new URL(request.url()).pathname);
    });

    await page.goto("/#demo-carousel");
    const selected = page.locator('.reel [aria-selected="true"]');
    const film = page.locator("#film");
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", false);
    await page.getByRole("button", { name: "Pause demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);

    // Switch /#demo-carousel -> /next/#demo-carousel while manually paused
    const countBeforeNext = media.length;
    await page.locator(".version summary").click();
    await page.locator(".version a").click();
    await expect(page).toHaveURL(/\/next\/#demo-carousel$/);
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", true);
    await expect(page.locator("#playback")).toHaveAccessibleName("Play demo");
    await expectPlaybackDeferred(film);
    expect(media.slice(countBeforeNext)).toEqual([]);

    // Switch /next/#demo-carousel -> /#demo-carousel while still paused
    const countBeforeStable = media.length;
    await page.locator(".version summary").click();
    await page.locator(".version a").click();
    await expect(page).toHaveURL(/^http:\/\/[^/]+\/#demo-carousel$/);
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", true);
    await expect(page.locator("#playback")).toHaveAccessibleName("Play demo");
    await expectPlaybackDeferred(film);
    expect(media.slice(countBeforeStable)).toEqual([]);

    // Guide visit + Back after version switch still stays paused (hydrated history.state)
    const countBeforeGuide = media.length;
    await page.getByRole("tabpanel").getByText("Read the guide").click();
    await expect(page).toHaveURL(/\/guides\/masked-photo-carousels\/$/);
    await page.goBack();
    await expect(page).toHaveURL(/^http:\/\/[^/]+\/#demo-carousel$/);
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", true);
    await expectPlaybackDeferred(film);
    expect(media.slice(countBeforeGuide)).toEqual([]);

    // Clicking Play clears manual pause so switching versions plays automatically
    await page.getByRole("button", { name: "Play demo" }).click();
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);

    // Click the sticky version switcher in place (matching real user interaction without scrolling away from #motion)
    const versionBox = await page.locator(".version summary").boundingBox();
    await page.mouse.click(
        versionBox.x + versionBox.width / 2,
        versionBox.y + versionBox.height / 2,
    );
    const linkBox = await page.locator(".version a").boundingBox();
    await page.mouse.click(linkBox.x + linkBox.width / 2, linkBox.y + linkBox.height / 2);
    await expect(page).toHaveURL(/\/next\/#demo-carousel$/);
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);

    // Browser Back from /next/#demo-carousel returns cleanly to /#demo-carousel with its unpaused state
    await page.goBack();
    await expect(page).toHaveURL(/^http:\/\/[^/]+\/#demo-carousel$/);
    await expect(selected).toHaveText("Carousel");
    await expect(page.locator(".version a")).toHaveAttribute("href", "/next/#demo-carousel");
    expect(await page.evaluate(() => history.state?.demoPaused)).toBe(false);
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
});

test("version handoff ignores modified clicks, preserves pause on keyboard Enter, and clears stale handoff on Play or Retry", async ({
    page,
}) => {
    await page.clock.install();
    const media = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) media.push(new URL(request.url()).pathname);
    });

    await page.goto("/#demo-carousel");
    const selected = page.locator('.reel [aria-selected="true"]');
    const film = page.locator("#film");
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", false);
    await page.getByRole("button", { name: "Pause demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);

    // Modified, middle, and cross-origin clicks on .version a must NOT write sessionStorage handoff
    await page.locator(".version summary").click();
    const handoffAfterModified = await page.evaluate(() => {
        const link = document.querySelector(".version a");
        const originalHref = link.getAttribute("href");
        const blockNav = (event) => event.preventDefault();
        document.addEventListener("click", blockNav);
        try {
            for (const init of [
                { metaKey: true },
                { ctrlKey: true },
                { shiftKey: true },
                { altKey: true },
                { button: 1 },
            ]) {
                link.dispatchEvent(
                    new MouseEvent("click", { bubbles: true, cancelable: true, ...init }),
                );
            }
            link.setAttribute("href", "https://example.invalid/next/#demo-carousel");
            link.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
            return sessionStorage.getItem("parchment:demo-pause-handoff");
        } finally {
            link.setAttribute("href", originalHref);
            document.removeEventListener("click", blockNav);
        }
    });
    expect(handoffAfterModified).toBeNull();

    // Unpausing via Play clears any stale handoff entry in sessionStorage
    await page.evaluate(() => {
        sessionStorage.setItem(
            "parchment:demo-pause-handoff",
            JSON.stringify({ path: "/next/", paused: true }),
        );
    });
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: "Play demo" }).click();
    await expect(film).toHaveJSProperty("paused", false);
    expect(await page.evaluate(() => sessionStorage.getItem("parchment:demo-pause-handoff"))).toBe(
        null,
    );

    // Keyboard Enter on .version a while manually paused DOES transfer pause to /next/#demo-carousel
    await page.getByRole("button", { name: "Pause demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);
    const countBeforeEnter = media.length;
    await page.locator(".version summary").click();
    const versionLink = page.locator(".version a");
    await versionLink.focus();
    await page.keyboard.press("Enter");
    await expect(page).toHaveURL(/\/next\/#demo-carousel$/);
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", true);
    await expect(page.locator("#playback")).toHaveAccessibleName("Play demo");
    await expectPlaybackDeferred(film);
    expect(media.slice(countBeforeEnter)).toEqual([]);

    // Retry demo after a failure while manually paused clears history.state.demoPaused for guide + Back
    await page.goto("/#demo-carousel");
    await expect(film).toHaveJSProperty("paused", false);
    await page.getByRole("button", { name: "Pause demo" }).click();
    await expect(film).toHaveJSProperty("paused", true);
    expect(await page.evaluate(() => history.state?.demoPaused)).toBe(true);
    await page.evaluate(() => {
        const video = document.querySelector("#film");
        Object.defineProperty(video, "error", {
            configurable: true,
            value: { code: 2 },
        });
        video.dispatchEvent(new Event("error"));
    });
    await expect(page.locator(".media-fallback")).toBeVisible();
    await page.evaluate(() => {
        delete document.querySelector("#film").error;
    });
    await page.getByRole("button", { name: "Retry demo" }).click();
    await expect(page.locator(".media-fallback")).toBeHidden();
    await expect(film).toHaveJSProperty("paused", false);
    expect(await page.evaluate(() => history.state?.demoPaused)).toBe(false);
    await page.getByRole("tabpanel").getByText("Read the guide").click();
    await expect(page).toHaveURL(/\/guides\/masked-photo-carousels\/$/);
    await page.goBack();
    await expect(page).toHaveURL(/^http:\/\/[^/]+\/#demo-carousel$/);
    await expect(selected).toHaveText("Carousel");
    await expect(film).toHaveJSProperty("paused", false);
    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
});

test("blocked sessionStorage degrades gracefully without errors", async ({ page }) => {
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.addInitScript(() => {
        Object.defineProperty(window, "sessionStorage", {
            get() {
                throw new DOMException("Storage blocked", "SecurityError");
            },
        });
    });

    await page.goto("/#demo-carousel");
    await expect(page.locator('.reel [aria-selected="true"]')).toHaveText("Carousel");
    await expect(page.locator("#film")).toHaveJSProperty("paused", false);
    await page.getByRole("button", { name: "Pause demo" }).click();
    await page.getByRole("tabpanel").getByText("Read the guide").click();
    await page.goBack();
    await expect(page.locator('.reel [aria-selected="true"]')).toHaveText("Carousel");
    await expect(page.locator("#film")).toHaveJSProperty("paused", true);
    await page.locator(".version summary").click();
    await page.locator(".version a").click();
    await expect(page).toHaveURL(/\/next\/#demo-carousel$/);
    await expect(page.locator('.reel [aria-selected="true"]')).toHaveText("Carousel");
    expect(errors).toEqual([]);
});

test("Copy link copies the canonical demo URL and re-announces repeated clicks within 2.2s", async ({
    page,
    context,
    browserName,
}) => {
    if (browserName === "chromium") {
        await context.grantPermissions(["clipboard-read", "clipboard-write"]);
    } else {
        await page.addInitScript(() => {
            window.__copiedText = "";
            Object.defineProperty(navigator, "clipboard", {
                configurable: true,
                value: {
                    writeText: async (text) => {
                        window.__copiedText = text;
                    },
                    readText: async () => window.__copiedText,
                },
            });
        });
    }

    await page.goto("/next/?example=1#demo-paging");
    const copy = page.getByRole("button", { name: "Copy link" });
    const toast = page.locator("#toast");
    const expectedUrl = new URL("/next/#demo-paging", page.url()).href;

    await page.evaluate(() => {
        window.__toastMutations = [];
        const target = document.querySelector("#toast");
        new MutationObserver(() => {
            window.__toastMutations.push(target.textContent);
        }).observe(target, { childList: true, characterData: true, subtree: true });
    });

    await copy.click();
    await expect(toast).toHaveText("Link copied");
    const clipboardFirst = await page.evaluate(() => navigator.clipboard.readText());
    expect(clipboardFirst).toBe(expectedUrl);
    await expect(page.locator(".manual-link:visible")).toHaveCount(0);

    // Clicking Copy link again well within 2.2s clears #toast and re-inserts a fresh announcement
    await page.evaluate(() => {
        window.__toastMutations = [];
    });
    await copy.click();
    await expect
        .poll(() => page.evaluate(() => window.__toastMutations))
        .toEqual(["", "Link copied"]);
    await expect(toast).toHaveText("Link copied");

    // Shared announce.js also re-announces repeated Copy code clicks within 2.2s
    await page.goto("/");
    const codeCopy = page.locator(".paths .copy");
    await codeCopy.click();
    await expect(toast).toHaveText("Code copied");
    await page.evaluate(() => {
        window.__toastMutations = [];
        const target = document.querySelector("#toast");
        new MutationObserver(() => {
            window.__toastMutations.push(target.textContent);
        }).observe(target, { childList: true, characterData: true, subtree: true });
    });
    await codeCopy.click();
    await expect
        .poll(() => page.evaluate(() => window.__toastMutations))
        .toEqual(["", "Code copied"]);
});

test("toast announcements cancel pending timers on rapid clicks and clear after 2.2s", async ({
    page,
}) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.addInitScript(() => {
        Object.defineProperty(navigator, "clipboard", {
            configurable: true,
            value: { writeText: async () => {} },
        });
    });
    await page.clock.install({ time: 1_700_000_000_000 });
    await page.clock.pauseAt(1_700_000_000_000);

    await page.goto("/#demo-carousel");
    const copy = page.getByRole("button", { name: "Copy link" });
    const toast = page.locator("#toast");

    await page.evaluate(() => {
        window.__toastMutations = [];
        const target = document.querySelector("#toast");
        new MutationObserver(() => {
            window.__toastMutations.push(target.textContent);
        }).observe(target, { childList: true, characterData: true, subtree: true });
    });

    // Two clicks <50ms apart cancel the first pending insert timer and announce once
    await copy.click();
    await page.clock.runFor(20);
    await expect(toast).toHaveText("");
    await copy.click();
    await page.clock.runFor(60);
    await expect(toast).toHaveText("Link copied");
    expect(await page.evaluate(() => window.__toastMutations.filter((t) => t.length > 0))).toEqual([
        "Link copied",
    ]);

    // Clicking again at +1500ms cancels the earlier 2200ms clear timer and re-announces cleanly
    await page.clock.runFor(1500);
    await expect(toast).toHaveText("Link copied");
    await copy.click();
    await expect(toast).toHaveText("");
    await page.clock.runFor(60);
    await expect(toast).toHaveText("Link copied");
    await page.clock.runFor(1200);
    await expect(toast).toHaveText("Link copied");
    await page.clock.runFor(1100);
    await expect(toast).toHaveText("");
});

test("blocked clipboard shows styled manual link with full selection, guards switches, and passes axe in light and dark schemes", async ({
    page,
}) => {
    await page.clock.install();
    await page.addInitScript(() => {
        window.__clipboardMode = "fail";
        Object.defineProperty(navigator, "clipboard", {
            configurable: true,
            value: {
                writeText: (text) => {
                    if (window.__clipboardMode === "defer") {
                        return new Promise((_resolve, reject) => {
                            window.__rejectCopy = reject;
                        });
                    }
                    if (window.__clipboardMode === "ok") {
                        window.__copiedText = text;
                        return Promise.resolve();
                    }
                    return Promise.reject(new DOMException("Blocked", "NotAllowedError"));
                },
            },
        });
    });

    for (const colorScheme of ["light", "dark"]) {
        await page.emulateMedia({ colorScheme, reducedMotion: "reduce" });
        await page.goto("about:blank");
        await page.goto("/#demo-carousel");
        const url = new URL("/#demo-carousel", page.url()).href;
        const copy = page.getByRole("button", { name: "Copy link" });
        const manual = page.getByRole("textbox", { name: "Demo link" });
        const toast = page.locator("#toast");

        await copy.click();
        await expect(manual).toBeVisible();
        await expect(manual).toHaveValue(url);
        await expect(manual).toBeFocused();
        const selection = await manual.evaluate((input) => ({
            start: input.selectionStart,
            end: input.selectionEnd,
            length: input.value.length,
        }));
        expect(selection, `${colorScheme} selection range`).toEqual({
            start: 0,
            end: url.length,
            length: url.length,
        });
        await expect(toast).toHaveText("Link selected. Copy it with your device controls.");

        const results = await new AxeBuilder({ page })
            .include("#motion")
            .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
            .analyze();
        expect(
            results.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
            `${colorScheme} manual-link axe`,
        ).toEqual([]);
    }

    // No horizontal overflow at 320px when manual link is visible
    await page.setViewportSize({ width: 320, height: 568 });
    expect(
        await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth),
        "320px overflow with manual-link visible",
    ).toBeLessThan(2);
    await page.setViewportSize({ width: 1280, height: 720 });

    // Switching demos hides the visible manual link
    await page.getByRole("tab", { name: "Mosaic" }).click();
    await expect(page.locator(".manual-link:visible")).toHaveCount(0);

    // Async rejection after switching tabs must not show stale manual link or announce
    await page.evaluate(() => {
        window.__clipboardMode = "defer";
        window.__toastSeen = [];
        const target = document.querySelector("#toast");
        target.replaceChildren();
        new MutationObserver(() => {
            if (target.textContent.length > 0) window.__toastSeen.push(target.textContent);
        }).observe(target, { childList: true, characterData: true, subtree: true });
    });
    await page.getByRole("button", { name: "Copy link" }).click();
    await expect.poll(() => page.evaluate(() => typeof window.__rejectCopy)).toBe("function");
    await page.getByRole("tab", { name: "Loop" }).click();
    await page.evaluate(() => {
        window.__rejectCopy(new DOMException("Blocked", "NotAllowedError"));
    });
    // Run any delayed live-region announcement triggered by the rejected clipboard promise.
    await page.clock.runFor(100);
    await expect(page.locator(".manual-link:visible")).toHaveCount(0);
    expect(await page.evaluate(() => window.__toastSeen)).toEqual([]);

    // Async resolve after switching tabs must not announce stale "Link copied"
    await page.evaluate(() => {
        window.__copyPromises = [];
        window.__toastSeen = [];
        navigator.clipboard.writeText = (text) =>
            new Promise((resolve, reject) => {
                window.__copyPromises.push({ text, resolve, reject });
            });
    });
    await page.getByRole("button", { name: "Copy link" }).click();
    await expect.poll(() => page.evaluate(() => window.__copyPromises.length)).toBe(1);
    await page.getByRole("tab", { name: "Snap" }).click();
    await page.evaluate(() => {
        window.__copyPromises[0].resolve();
    });
    await page.clock.runFor(100);
    expect(await page.evaluate(() => window.__toastSeen)).toEqual([]);
    expect(await page.locator("#toast").textContent()).toBe("");

    // Async rejection after switching away and back to the same tab must not show stale manual link
    await page.getByRole("button", { name: "Copy link" }).click();
    await expect.poll(() => page.evaluate(() => window.__copyPromises.length)).toBe(2);
    await page.getByRole("tab", { name: "Paging" }).click();
    await page.getByRole("tab", { name: "Snap" }).click();
    await page.getByRole("tab", { name: "Snap" }).focus();
    await page.evaluate(() => {
        window.__copyPromises[1].reject(new DOMException("Blocked", "NotAllowedError"));
    });
    await page.clock.runFor(100);
    await expect(page.locator(".manual-link:visible")).toHaveCount(0);
    await expect(page.getByRole("tab", { name: "Snap" })).toBeFocused();
    expect(await page.evaluate(() => window.__toastSeen)).toEqual([]);

    // Older rejected copy click after a newer successful copy click on the same tab must not override
    await page.getByRole("button", { name: "Copy link" }).click();
    await expect.poll(() => page.evaluate(() => window.__copyPromises.length)).toBe(3);
    await page.getByRole("button", { name: "Copy link" }).click();
    await expect.poll(() => page.evaluate(() => window.__copyPromises.length)).toBe(4);
    await page.evaluate(() => {
        window.__copyPromises[3].resolve();
    });
    await expect(page.locator("#toast")).toHaveText("Link copied");
    await page.evaluate(() => {
        window.__toastSeen = [];
        window.__copyPromises[2].reject(new DOMException("Blocked", "NotAllowedError"));
    });
    await page.clock.runFor(100);
    await expect(page.locator(".manual-link:visible")).toHaveCount(0);
    expect(await page.evaluate(() => window.__toastSeen)).toEqual([]);
    expect(await page.locator("#toast").textContent()).toBe("Link copied");

    // Successful Copy link hides a previously revealed manual link
    await page.evaluate(() => {
        navigator.clipboard.writeText = () =>
            Promise.reject(new DOMException("Blocked", "NotAllowedError"));
    });
    await page.getByRole("button", { name: "Copy link" }).click();
    await expect(page.getByRole("textbox", { name: "Demo link" })).toBeVisible();
    await page.evaluate(() => {
        navigator.clipboard.writeText = () => Promise.resolve();
    });
    await page.getByRole("button", { name: "Copy link" }).click();
    await expect(page.locator(".manual-link:visible")).toHaveCount(0);
    await expect(page.locator("#toast")).toHaveText("Link copied");
});
