import { expect, test } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";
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
        for (const route of ["/", "/next/"]) {
            await page.goto(route);
            await expect(page.getByRole("tab", { name: "Parallax" })).toHaveAttribute(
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
            window.scrollBy(0, nav.getBoundingClientRect().top - top - 24);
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
        await expect(page.locator(".reel a[download]")).toHaveCount(demos.length);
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
