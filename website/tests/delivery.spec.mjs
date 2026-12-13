import { brotliCompressSync, deflateSync, gzipSync } from "node:zlib";
import { expect, test } from "@playwright/test";
import { demos } from "../src/lib/motion.mjs";

const macUserAgent =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const linuxUserAgent =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

function encodedBodyLength(body, encoding) {
    if (!body.length) return 0;
    const enc = (encoding || "").toLowerCase();
    if (enc.includes("br")) return brotliCompressSync(body).length;
    if (enc.includes("gzip")) return gzipSync(body).length;
    if (enc.includes("deflate")) return deflateSync(body).length;
    return body.length;
}

function trackResponses(page) {
    const entries = [];
    const pending = [];
    page.on("response", (response) => {
        const url = response.url();
        if (!url.startsWith("http")) return;
        const pathname = new URL(url).pathname;
        pending.push(
            (async () => {
                const headers = await response.allHeaders();
                const contentLength = Number(headers["content-length"]);
                let bytes = Number.isFinite(contentLength) && contentLength > 0 ? contentLength : 0;
                if (!bytes && response.status() !== 204 && response.status() !== 304) {
                    const sizes = await response
                        .request()
                        .sizes()
                        .catch(() => null);
                    if (sizes && sizes.responseBodySize > 0) {
                        bytes = sizes.responseBodySize;
                    } else {
                        try {
                            bytes = encodedBodyLength(
                                await response.body(),
                                headers["content-encoding"],
                            );
                        } catch {
                            bytes = 0;
                        }
                    }
                }
                entries.push({
                    pathname,
                    status: response.status(),
                    encoding: headers["content-encoding"] || "",
                    bytes,
                });
            })(),
        );
    });
    return {
        async finish() {
            await Promise.all(pending);
            return {
                entries,
                paths: entries.map((entry) => entry.pathname),
                bytes: entries.reduce((sum, entry) => sum + entry.bytes, 0),
            };
        },
    };
}

function expectHealthyResponses(entries, route) {
    expect(
        entries.filter((entry) => entry.status >= 400),
        `${route} HTTP errors`,
    ).toEqual([]);
    const okEntries = entries.filter((entry) => entry.status === 200);
    expect(okEntries.length, `${route} HTTP 200 responses`).toBeGreaterThan(0);
    for (const entry of okEntries) {
        expect(entry.bytes, `${route} ${entry.pathname} measured bytes`).toBeGreaterThan(0);
    }
}

test.describe("cold phone visits", () => {
    test.use({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2.75 });

    for (const route of ["/", "/next/"]) {
        test(
            route + " stays within the 450 KB cold phone budget with responsive hero artwork",
            async ({ page }) => {
                const tracker = trackResponses(page);
                await page.goto(route);
                const hero = page.locator("#scene img");
                await expect(hero).toHaveCount(3);
                await expect
                    .poll(() =>
                        hero.evaluateAll((imgs) =>
                            imgs.every((img) => img.complete && img.naturalWidth > 0),
                        ),
                    )
                    .toBe(true);
                await page.evaluate(() => document.fonts.ready);
                await page.waitForLoadState("networkidle");
                const { entries, paths, bytes } = await tracker.finish();

                expectHealthyResponses(entries, route);
                expect(
                    paths.filter((url) => /\.(ttf|mp4|gif)$|\/motion\//.test(url)),
                    `${route} disallowed eager assets`,
                ).toEqual([]);
                expect(
                    paths.filter((url) =>
                        /^\/assets\/(inter-regular|inter-semibold|roboto-mono-semibold)-[0-9a-f]{12}\.woff2$/.test(
                            url,
                        ),
                    ),
                ).toHaveLength(3);
                expect(
                    paths.filter((url) => /^\/assets\/depth-preview-[0-9a-f]{12}\.webp$/.test(url)),
                ).toHaveLength(1);
                const heroUrls = paths.filter((url) =>
                    /^\/assets\/(light-portrait|arch-landscape|wharf-landscape)-\d+-[0-9a-f]{12}\.webp$/.test(
                        url,
                    ),
                );
                expect(heroUrls).toHaveLength(3);

                const dims = await hero.evaluateAll((imgs) =>
                    imgs.map((img) => ({
                        cls: img.className,
                        w: Number(img.getAttribute("width")),
                        h: Number(img.getAttribute("height")),
                    })),
                );
                expect(dims[0].h).toBeGreaterThan(dims[0].w);
                expect(dims[1].w).toBeGreaterThan(dims[1].h);
                expect(dims[2].w).toBeGreaterThan(dims[2].h);

                await expect(page.locator("#film")).toHaveAttribute(
                    "poster",
                    /\/assets\/depth-preview-[0-9a-f]{12}\.webp$/,
                );
                expect(bytes, `${route} cold bytes (${bytes})`).toBeGreaterThan(0);
                expect(bytes, `${route} cold bytes (${bytes})`).toBeLessThanOrEqual(450_000);
            },
        );
    }

    test("/next/guides/adaptive/ stays within the 350 KB cold phone budget with adaptive crops", async ({
        page,
    }) => {
        const tracker = trackResponses(page);
        await page.goto("/next/guides/adaptive/");
        const tiles = page.locator("#tiles img");
        await expect(tiles).toHaveCount(6);
        await expect
            .poll(() =>
                tiles.evaluateAll((imgs) =>
                    imgs.every((img) => img.complete && img.naturalWidth > 0),
                ),
            )
            .toBe(true);
        await page.evaluate(() => document.fonts.ready);
        await page.waitForLoadState("networkidle");
        const { entries, paths, bytes } = await tracker.finish();

        expectHealthyResponses(entries, "/next/guides/adaptive/");
        expect(paths.filter((url) => /\.(ttf|mp4|gif)$|\/motion\//.test(url))).toEqual([]);
        expect(
            paths.filter((url) =>
                /^\/assets\/(inter-regular|inter-semibold|roboto-mono-semibold)-[0-9a-f]{12}\.woff2$/.test(
                    url,
                ),
            ),
        ).toHaveLength(3);
        const tileUrls = paths.filter((url) =>
            /^\/assets\/[a-z]+-adaptive-(96|144|192|256)-[0-9a-f]{12}\.webp$/.test(url),
        );
        expect(tileUrls).toHaveLength(6);

        const attrs = await tiles.evaluateAll((imgs) =>
            imgs.map((img) => ({
                loading: img.getAttribute("loading"),
                sizes: img.getAttribute("sizes"),
                w: Number(img.getAttribute("width")),
                h: Number(img.getAttribute("height")),
            })),
        );
        for (const item of attrs) {
            expect(item.loading).toBe("lazy");
            expect(item.sizes).toMatch(/^auto, /);
            expect(item.w).toBeGreaterThan(item.h);
        }

        expect(bytes, `/next/guides/adaptive/ cold bytes (${bytes})`).toBeGreaterThan(0);
        expect(bytes, `/next/guides/adaptive/ cold bytes (${bytes})`).toBeLessThanOrEqual(350_000);
    });

    test("/guides/start/ stays within the 100 KB cold phone budget with zero artwork or video", async ({
        page,
    }) => {
        const tracker = trackResponses(page);
        await page.goto("/guides/start/");
        await expect(page.locator("h1")).toBeVisible();
        await page.evaluate(() => document.fonts.ready);
        await page.waitForLoadState("networkidle");
        const { entries, paths, bytes } = await tracker.finish();

        expectHealthyResponses(entries, "/guides/start/");
        expect(paths.filter((url) => /\.(ttf|webp|mp4|gif)$|\/motion\//.test(url))).toEqual([]);
        expect(
            paths.filter((url) =>
                /^\/assets\/(inter-regular|inter-semibold|roboto-mono-semibold)-[0-9a-f]{12}\.woff2$/.test(
                    url,
                ),
            ),
        ).toHaveLength(3);
        expect(bytes, `/guides/start/ cold bytes (${bytes})`).toBeGreaterThan(0);
        expect(bytes, `/guides/start/ cold bytes (${bytes})`).toBeLessThanOrEqual(100_000);
    });
});

test("desktop 1536x1080 cold homepage fetches zero MP4 when player is less than half visible", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1536, height: 1080 });
    const videos = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) videos.push(new URL(request.url()).pathname);
    });
    await page.goto("/");
    await page.evaluate(() => document.fonts.ready);
    await page.waitForTimeout(350);

    const film = page.locator("#film");
    const visibleRatio = await film.evaluate((el) => {
        const header = document.querySelector("header");
        const headerBottom = header
            ? Math.max(0, Math.ceil(header.getBoundingClientRect().bottom))
            : 0;
        const rect = el.getBoundingClientRect();
        const left = Math.max(0, rect.left);
        const right = Math.min(window.innerWidth, rect.right);
        const top = Math.max(headerBottom, rect.top);
        const bottom = Math.min(window.innerHeight, rect.bottom);
        const area = Math.max(0, right - left) * Math.max(0, bottom - top);
        return area / (rect.width * rect.height);
    });
    expect(visibleRatio, "1536x1080 #film partially intersects viewport").toBeGreaterThan(0);
    expect(visibleRatio, "1536x1080 #film remains below 50% autoplay threshold").toBeLessThan(0.5);
    await expect(film).toHaveJSProperty("paused", true);
    await expect(film).not.toHaveAttribute("src", /.+/);
    expect(videos).toEqual([]);
});

test.describe("throttled hydration layout stability", () => {
    async function measureDelayedHydration(
        browser,
        baseURL,
        { route, viewport, userAgent, reducedMotion, readyCheck, capture },
    ) {
        const context = await browser.newContext({
            baseURL,
            viewport,
            ...(userAgent ? { userAgent } : {}),
            ...(reducedMotion ? { reducedMotion } : {}),
        });
        const page = await context.newPage();
        await page.addInitScript(() => {
            if (window.__clsInstalled) return;
            window.__clsInstalled = true;
            window.__cls = 0;
            window.__shifts = [];
            window.__clsSupported =
                typeof PerformanceObserver !== "undefined" &&
                Array.isArray(PerformanceObserver.supportedEntryTypes) &&
                PerformanceObserver.supportedEntryTypes.includes("layout-shift");
            if (window.__clsSupported) {
                new PerformanceObserver((list) => {
                    for (const entry of list.getEntries()) {
                        if (entry.hadRecentInput) continue;
                        window.__cls += entry.value;
                        window.__shifts.push({
                            value: entry.value,
                            sources: (entry.sources || []).map((source) =>
                                source.node
                                    ? `${source.node.nodeName}#${source.node.id}.${source.node.className}`
                                    : "unknown",
                            ),
                        });
                    }
                }).observe({ type: "layout-shift", buffered: true });
            }
        });

        const held = [];
        let released = false;
        await page.route("**/_astro/*.js", async (routeReq) => {
            if (!released) await new Promise((resolve) => held.push(resolve));
            await routeReq.continue().catch(() => {});
        });

        try {
            await page.goto(route, { waitUntil: "commit" });
            await expect(page.locator("footer")).toBeAttached();
            await expect.poll(() => held.length).toBeGreaterThan(0);
            await page.evaluate(async () => {
                const links = [...document.querySelectorAll('link[rel="stylesheet"]')];
                await Promise.all(
                    links.map((link) =>
                        link.sheet
                            ? Promise.resolve()
                            : new Promise((resolve) => {
                                  link.addEventListener("load", resolve, { once: true });
                                  link.addEventListener("error", resolve, { once: true });
                              }),
                    ),
                );
                await new Promise((resolve) => requestAnimationFrame(resolve));
                const webFonts = [...document.fonts].filter((font) => {
                    const family = font.family.replace(/^["']|["']$/g, "");
                    return family === "Inter" || family === "Mono";
                });
                await Promise.all(webFonts.map((font) => font.load().catch(() => {})));
                await new Promise((resolve) =>
                    requestAnimationFrame(() => requestAnimationFrame(resolve)),
                );
            });
            expect(
                await page.evaluate(() => {
                    const webFonts = [...document.fonts].filter((font) => {
                        const family = font.family.replace(/^["']|["']$/g, "");
                        return family === "Inter" || family === "Mono";
                    });
                    return (
                        webFonts.length === 3 && webFonts.every((font) => font.status === "loaded")
                    );
                }),
                "pre-hydration precondition: web fonts loaded before geometry snapshot",
            ).toBe(true);
            expect(
                await page.evaluate(() => document.querySelector("#find").hasAttribute("hidden")),
                "pre-hydration precondition: #find still hidden",
            ).toBe(true);
            const before = await page.evaluate(capture);

            released = true;
            while (held.length) held.pop()();
            await page.unroute("**/_astro/*.js");
            await readyCheck(page);
            await page.evaluate(() =>
                document.fonts.ready.then(
                    () =>
                        new Promise((resolve) =>
                            requestAnimationFrame(() => requestAnimationFrame(resolve)),
                        ),
                ),
            );
            const after = await page.evaluate(capture);
            const metrics = await page.evaluate(() => ({
                clsSupported: window.__clsSupported,
                cls: window.__cls,
                shifts: window.__shifts,
            }));
            return { before, after, metrics };
        } finally {
            released = true;
            while (held.length) held.pop()();
            await page.unroute("**/_astro/*.js").catch(() => {});
            await context.close();
        }
    }

    for (const { label, viewport, userAgent, shortcut } of [
        {
            label: "/ at 1440x900 (⌘ K)",
            viewport: { width: 1440, height: 900 },
            userAgent: macUserAgent,
            shortcut: "⌘ K",
        },
        {
            label: "/ at 1440x900 (Ctrl K)",
            viewport: { width: 1440, height: 900 },
            userAgent: linuxUserAgent,
            shortcut: "Ctrl K",
        },
        {
            label: "/ at 390x844",
            viewport: { width: 390, height: 844 },
        },
    ]) {
        test(`${label} has <= 0.01 CLS under delayed script hydration`, async ({
            browser,
            baseURL,
        }) => {
            const { before, after, metrics } = await measureDelayedHydration(browser, baseURL, {
                route: "/",
                viewport,
                userAgent,
                readyCheck: async (p) => {
                    await expect(p.locator("#find")).toBeVisible();
                    if (shortcut) {
                        await expect(p.locator("#find kbd")).toHaveAttribute(
                            "data-shortcut",
                            shortcut,
                        );
                    }
                    await expect(p.locator(".controller")).toBeVisible();
                    await expect(p.locator(".playbar")).toBeVisible();
                    await expect(p.locator(".show-nav")).toBeVisible();
                },
                capture: () => {
                    const box = (sel) => {
                        const r = document.querySelector(sel).getBoundingClientRect();
                        return { top: r.top, left: r.left, width: r.width, height: r.height };
                    };
                    return {
                        header: box("header"),
                        find: box("#find"),
                        scene: box("#scene"),
                        motion: box("#motion"),
                    };
                },
            });
            expect(
                Math.abs(after.header.height - before.header.height),
                `${label} header`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.find.left - before.find.left),
                `${label} #find left`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.find.width - before.find.width),
                `${label} #find width`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.find.height - before.find.height),
                `${label} #find height`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.scene.top - before.scene.top),
                `${label} #scene top`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.scene.height - before.scene.height),
                `${label} #scene height`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.motion.top - before.motion.top),
                `${label} #motion top`,
            ).toBeLessThan(1);
            if (metrics.clsSupported) {
                expect(
                    metrics.cls,
                    `${label} CLS=${metrics.cls} shifts=${JSON.stringify(metrics.shifts)}`,
                ).toBeLessThanOrEqual(0.01);
            }
        });
    }

    test("/next/guides/adaptive/ at 390x844 reserves .lab and .tray without shifting prose", async ({
        browser,
        baseURL,
    }) => {
        const { before, after, metrics } = await measureDelayedHydration(browser, baseURL, {
            route: "/next/guides/adaptive/",
            viewport: { width: 390, height: 844 },
            readyCheck: async (p) => {
                await expect(p.locator(".lab")).toBeVisible();
                await expect(p.locator("#tiles img")).toHaveCount(6);
                await expect
                    .poll(() =>
                        p
                            .locator("#tiles img")
                            .evaluateAll((imgs) =>
                                imgs.every((img) => img.complete && img.naturalWidth > 0),
                            ),
                    )
                    .toBe(true);
            },
            capture: () => {
                const box = (sel) => {
                    const r = document.querySelector(sel).getBoundingClientRect();
                    return { top: r.top, left: r.left, width: r.width, height: r.height };
                };
                return {
                    header: box("header"),
                    lab: box(".lab"),
                    tray: box(".tray"),
                    prose: box(".prose"),
                };
            },
        });
        expect(Math.abs(after.header.height - before.header.height), "header height").toBeLessThan(
            1,
        );
        expect(Math.abs(after.lab.height - before.lab.height), ".lab height").toBeLessThan(1);
        expect(Math.abs(after.tray.height - before.tray.height), ".tray height").toBeLessThan(1);
        expect(Math.abs(after.prose.top - before.prose.top), ".prose top").toBeLessThan(1);
        if (metrics.clsSupported) {
            expect(
                metrics.cls,
                `adaptive CLS=${metrics.cls} shifts=${JSON.stringify(metrics.shifts)}`,
            ).toBeLessThanOrEqual(0.01);
        }
    });

    test("/guides/ at 390x844 reserves .filters without shifting the catalog", async ({
        browser,
        baseURL,
    }) => {
        const { before, after, metrics } = await measureDelayedHydration(browser, baseURL, {
            route: "/guides/",
            viewport: { width: 390, height: 844 },
            readyCheck: async (p) => {
                await expect(p.locator(".filters")).toBeVisible();
                await expect(p.locator("#results")).toContainText("results");
            },
            capture: () => {
                const box = (sel) => {
                    const r = document.querySelector(sel).getBoundingClientRect();
                    return { top: r.top, left: r.left, width: r.width, height: r.height };
                };
                return {
                    header: box("header"),
                    filters: box(".filters"),
                    catalog: box(".catalog"),
                };
            },
        });
        expect(Math.abs(after.header.height - before.header.height), "header height").toBeLessThan(
            1,
        );
        expect(
            Math.abs(after.filters.height - before.filters.height),
            ".filters height",
        ).toBeLessThan(1);
        expect(Math.abs(after.catalog.top - before.catalog.top), ".catalog top").toBeLessThan(1);
        if (metrics.clsSupported) {
            expect(
                metrics.cls,
                `guides CLS=${metrics.cls} shifts=${JSON.stringify(metrics.shifts)}`,
            ).toBeLessThanOrEqual(0.01);
        }
    });

    for (const viewport of [
        { width: 1440, height: 900 },
        { width: 390, height: 844 },
    ]) {
        const label = `/#motion at ${viewport.width}x${viewport.height}`;
        test(`${label} reserves .show-nav and .playbar without shifting showcase`, async ({
            browser,
            baseURL,
        }) => {
            const { before, after, metrics } = await measureDelayedHydration(browser, baseURL, {
                route: "/#motion",
                viewport,
                reducedMotion: "reduce",
                readyCheck: async (p) => {
                    await expect(p.locator(".show-nav")).toBeVisible();
                    await expect(p.locator(".playbar")).toBeVisible();
                    await expect(p.locator("#film")).toHaveAttribute(
                        "poster",
                        "/motion/depth.webp",
                    );
                },
                capture: () => {
                    const box = (sel) => {
                        const r = document.querySelector(sel).getBoundingClientRect();
                        return {
                            top: r.top + window.scrollY,
                            left: r.left + window.scrollX,
                            width: r.width,
                            height: r.height,
                        };
                    };
                    return {
                        title: box(".show-title"),
                        reel: box(".reel"),
                        player: box(".player"),
                        stories: box(".stories"),
                        shelf: box(".shelf"),
                    };
                },
            });
            expect(
                Math.abs(after.title.height - before.title.height),
                `${label} .show-title`,
            ).toBeLessThan(1);
            expect(Math.abs(after.reel.top - before.reel.top), `${label} .reel top`).toBeLessThan(
                1,
            );
            expect(
                Math.abs(after.player.height - before.player.height),
                `${label} .player height`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.stories.top - before.stories.top),
                `${label} .stories top`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.shelf.top - before.shelf.top),
                `${label} .shelf top`,
            ).toBeLessThan(1);
            if (metrics.clsSupported) {
                expect(
                    metrics.cls,
                    `${label} CLS=${metrics.cls} shifts=${JSON.stringify(metrics.shifts)}`,
                ).toBeLessThanOrEqual(0.01);
            }
        });
    }

    test("320x640 topbar keeps #theme collapsed before and after hydration with zero horizontal shift", async ({
        browser,
        baseURL,
    }) => {
        const { before, after, metrics } = await measureDelayedHydration(browser, baseURL, {
            route: "/",
            viewport: { width: 320, height: 640 },
            readyCheck: async (p) => {
                await expect(p.locator("#find")).toBeVisible();
                await expect(p.locator("#menu")).toBeVisible();
            },
            capture: () => {
                const box = (sel) => {
                    const r = document.querySelector(sel).getBoundingClientRect();
                    return {
                        top: r.top,
                        left: r.left,
                        right: r.right,
                        width: r.width,
                        height: r.height,
                    };
                };
                return {
                    themeDisplay: getComputedStyle(document.querySelector("#theme")).display,
                    header: box("header"),
                    find: box("#find"),
                    menu: box("#menu"),
                    overflow: document.documentElement.scrollWidth - window.innerWidth,
                };
            },
        });
        expect(before.themeDisplay, "#theme display before hydration").toBe("none");
        expect(after.themeDisplay, "#theme display after hydration").toBe("none");
        expect(Math.abs(after.header.height - before.header.height), "header height").toBeLessThan(
            1,
        );
        expect(Math.abs(after.find.left - before.find.left), "#find left").toBeLessThan(1);
        expect(Math.abs(after.menu.left - before.menu.left), "#menu left").toBeLessThan(1);
        expect(after.overflow).toBeLessThan(2);
        if (metrics.clsSupported) {
            expect(
                metrics.cls,
                `320x640 CLS=${metrics.cls} shifts=${JSON.stringify(metrics.shifts)}`,
            ).toBeLessThanOrEqual(0.01);
        }
    });

    for (const { route, viewport, anchor } of [
        { route: "/", viewport: { width: 1440, height: 900 }, anchor: "#motion" },
        { route: "/", viewport: { width: 320, height: 640 }, anchor: "#motion" },
        { route: "/guides/", viewport: { width: 390, height: 844 }, anchor: ".catalog" },
        {
            route: "/next/guides/adaptive/",
            viewport: { width: 390, height: 844 },
            anchor: ".prose",
        },
    ]) {
        const label = `${route} at ${viewport.width}x${viewport.height}`;
        test(`delayed WOFF2 fallback on ${label} keeps CLS <= 0.01`, async ({
            browser,
            baseURL,
        }) => {
            const context = await browser.newContext({ baseURL, viewport });
            const page = await context.newPage();
            await page.addInitScript(() => {
                if (window.__clsInstalled) return;
                window.__clsInstalled = true;
                window.__cls = 0;
                window.__shifts = [];
                window.__clsSupported =
                    typeof PerformanceObserver !== "undefined" &&
                    Array.isArray(PerformanceObserver.supportedEntryTypes) &&
                    PerformanceObserver.supportedEntryTypes.includes("layout-shift");
                if (window.__clsSupported) {
                    new PerformanceObserver((list) => {
                        for (const entry of list.getEntries()) {
                            if (entry.hadRecentInput) continue;
                            window.__cls += entry.value;
                            window.__shifts.push({
                                value: entry.value,
                                sources: (entry.sources || []).map((source) =>
                                    source.node
                                        ? `${source.node.nodeName}#${source.node.id}.${source.node.className}`
                                        : "unknown",
                                ),
                            });
                        }
                    }).observe({ type: "layout-shift", buffered: true });
                }
            });

            const heldFonts = [];
            const heldJs = [];
            const woff2Responses = [];
            let released = false;
            page.on("response", (response) => {
                if (!response.url().endsWith(".woff2")) return;
                woff2Responses.push({
                    pathname: new URL(response.url()).pathname,
                    status: response.status(),
                });
            });
            await page.route("**/*.woff2", async (routeReq) => {
                if (!released) await new Promise((resolve) => heldFonts.push(resolve));
                await routeReq.continue().catch(() => {});
            });
            await page.route("**/_astro/*.js", async (routeReq) => {
                if (!released) await new Promise((resolve) => heldJs.push(resolve));
                await routeReq.continue().catch(() => {});
            });

            try {
                await page.goto(route, { waitUntil: "commit" });
                await expect(page.locator("footer")).toBeAttached();
                await page.evaluate(async () => {
                    const links = [...document.querySelectorAll('link[rel="stylesheet"]')];
                    await Promise.all(
                        links.map((link) =>
                            link.sheet
                                ? Promise.resolve()
                                : new Promise((resolve) => {
                                      link.addEventListener("load", resolve, { once: true });
                                      link.addEventListener("error", resolve, { once: true });
                                  }),
                        ),
                    );
                    await new Promise((resolve) =>
                        requestAnimationFrame(() => requestAnimationFrame(resolve)),
                    );
                });
                await expect.poll(() => heldFonts.length).toBeGreaterThanOrEqual(2);
                await expect.poll(() => heldJs.length).toBeGreaterThan(0);
                // Exceed the ~100 ms font-display: optional block period so first paint uses the
                // metric-matched local fallback face before releasing delayed WOFF2 responses.
                await page.waitForTimeout(200);
                await page.evaluate(
                    () =>
                        new Promise((resolve) =>
                            requestAnimationFrame(() => requestAnimationFrame(resolve)),
                        ),
                );
                expect(
                    await page.evaluate(() =>
                        [...document.fonts]
                            .filter((font) => {
                                const family = font.family.replace(/^["']|["']$/g, "");
                                return family === "Inter" || family === "Mono";
                            })
                            .some((font) => font.status === "loaded"),
                    ),
                    `${label} precondition: first paint rendered before WOFF2 arrival`,
                ).toBe(false);
                const captureBoxes = (selector) => {
                    const box = (sel) => {
                        const r = document.querySelector(sel).getBoundingClientRect();
                        return { top: r.top, height: r.height };
                    };
                    return {
                        header: box("header"),
                        heading: box("h1"),
                        anchor: box(selector),
                    };
                };
                const before = await page.evaluate(captureBoxes, anchor);
                const expectedFonts = heldFonts.length;

                released = true;
                while (heldFonts.length) heldFonts.pop()();
                while (heldJs.length) heldJs.pop()();
                await page.unroute("**/*.woff2");
                await page.unroute("**/_astro/*.js");

                await expect(page.locator("#find")).toBeVisible();
                await expect
                    .poll(() => woff2Responses.filter((entry) => entry.status === 200).length)
                    .toBeGreaterThanOrEqual(expectedFonts);
                await page.evaluate(() =>
                    document.fonts.ready.then(
                        () =>
                            new Promise((resolve) =>
                                requestAnimationFrame(() => requestAnimationFrame(resolve)),
                            ),
                    ),
                );
                const after = await page.evaluate(captureBoxes, anchor);
                const result = await page.evaluate(() => ({
                    clsSupported: window.__clsSupported,
                    cls: window.__cls,
                    shifts: window.__shifts,
                    overflow: document.documentElement.scrollWidth - window.innerWidth,
                }));
                expect(
                    Math.abs(after.header.height - before.header.height),
                    `${label} header height`,
                ).toBeLessThan(1);
                expect(
                    Math.abs(after.heading.height - before.heading.height),
                    `${label} h1 height`,
                ).toBeLessThan(1);
                expect(
                    Math.abs(after.anchor.top - before.anchor.top),
                    `${label} ${anchor} top`,
                ).toBeLessThan(1);
                expect(result.overflow, `${label} horizontal overflow`).toBeLessThan(2);
                if (result.clsSupported) {
                    expect(
                        result.cls,
                        `${label} delayed-font CLS=${result.cls} shifts=${JSON.stringify(result.shifts)}`,
                    ).toBeLessThanOrEqual(0.01);
                }
            } finally {
                released = true;
                while (heldFonts.length) heldFonts.pop()();
                while (heldJs.length) heldJs.pop()();
                await page.unroute("**/*.woff2").catch(() => {});
                await page.unroute("**/_astro/*.js").catch(() => {});
                await context.close();
            }
        });
    }
});

test.describe("showcase poster and thumbnail upgrades", () => {
    for (const { url, expectedId, forbiddenPoster } of [
        { url: "/#motion", expectedId: "depth" },
        { url: "/#demo-depth", expectedId: "depth" },
        { url: "/#demo-carousel", expectedId: "carousel", forbiddenPoster: "/motion/depth.webp" },
    ]) {
        test(`direct ${url} cold load upgrades poster synchronously and decodes all thumbnails`, async ({
            page,
        }) => {
            await page.emulateMedia({ reducedMotion: "reduce" });
            await page.setViewportSize({ width: 390, height: 844 });
            const requestedPosters = [];
            page.on("request", (request) => {
                const path = new URL(request.url()).pathname;
                if (/^\/motion\/[^/]+\.webp$/.test(path) && !path.endsWith("-thumb.webp")) {
                    requestedPosters.push(path);
                }
            });

            await page.goto(url, { waitUntil: "domcontentloaded" });
            const film = page.locator("#film");
            const expectedPoster = `/motion/${expectedId}.webp`;
            await expect(film).toHaveAttribute("poster", expectedPoster);
            await expect(page.locator(".reel picture source")).toHaveCount(0);
            const thumbs = page.locator(".reel img");
            await expect(thumbs).toHaveCount(demos.length);
            await thumbs.evaluateAll((imgs) => Promise.all(imgs.map((img) => img.decode())));
            expect(
                await thumbs.evaluateAll((imgs) => imgs.every((img) => img.naturalWidth === 180)),
            ).toBe(true);
            await expect.poll(() => requestedPosters).toContain(expectedPoster);
            if (forbiddenPoster) {
                expect(requestedPosters).not.toContain(forbiddenPoster);
            }
        });
    }

    test("clicking Watch the scrolling demos upgrades preview poster and decodes all 10 reel thumbnails", async ({
        page,
    }) => {
        await page.emulateMedia({ reducedMotion: "reduce" });
        await page.setViewportSize({ width: 390, height: 844 });
        const motionRequests = [];
        page.on("request", (request) => {
            const path = new URL(request.url()).pathname;
            if (path.startsWith("/motion/")) motionRequests.push(path);
        });

        await page.goto("/");
        const film = page.locator("#film");
        await expect(film).toHaveAttribute("poster", /\/assets\/depth-preview-[0-9a-f]{12}\.webp$/);
        await expect(page.locator(".reel picture source")).toHaveCount(demos.length);
        expect(motionRequests).toEqual([]);

        await page.getByRole("link", { name: "Watch the scrolling demos" }).click();
        await expect(film).toHaveAttribute("poster", "/motion/depth.webp");
        await expect(page.locator(".reel picture source")).toHaveCount(0);
        const thumbs = page.locator(".reel img");
        await expect(thumbs).toHaveCount(demos.length);
        await thumbs.evaluateAll((imgs) => Promise.all(imgs.map((img) => img.decode())));
        expect(
            await thumbs.evaluateAll((imgs) => imgs.every((img) => img.naturalWidth === 180)),
        ).toBe(true);
        expect(motionRequests).toContain("/motion/depth.webp");
        for (const { id } of demos) expect(motionRequests).toContain(`/motion/${id}-thumb.webp`);
    });

    test("playbar collapses to display none when media fallback is visible", async ({ page }) => {
        await page.emulateMedia({ reducedMotion: "reduce" });
        await page.route("**/motion/depth.mp4", (route) => route.abort());
        await page.goto("/#motion");
        await page.getByRole("button", { name: "Play demo" }).click();
        await expect(page.locator(".media-fallback")).toBeVisible();
        await expect(page.locator(".playbar")).toBeHidden();
        expect(
            await page.locator(".playbar").evaluate((el) => getComputedStyle(el).display),
            ".playbar computed display while .media-fallback is visible",
        ).toBe("none");
    });
});

test("without scripts responsive hero imagery, reel thumbnails, native player and navigation remain usable", async ({
    browser,
    baseURL,
}) => {
    const page = await browser.newPage({
        javaScriptEnabled: false,
        baseURL,
        viewport: { width: 390, height: 844 },
        deviceScaleFactor: 2.75,
    });
    const loaded = new Set();
    page.on("response", (response) => {
        if (response.ok()) loaded.add(new URL(response.url()).pathname);
    });
    try {
        await page.goto("/#motion");
        const hero = page.locator("#scene img");
        await expect(hero).toHaveCount(3);
        await expect
            .poll(() =>
                hero.evaluateAll((imgs) =>
                    imgs.every((img) => img.complete && img.naturalWidth > 0),
                ),
            )
            .toBe(true);
        expect(
            [...loaded].filter((url) =>
                /^\/assets\/(light-portrait|arch-landscape|wharf-landscape)-\d+-[0-9a-f]{12}\.webp$/.test(
                    url,
                ),
            ),
        ).toHaveLength(3);

        const thumbs = page.locator(".reel img");
        await expect(thumbs).toHaveCount(demos.length);
        await thumbs.evaluateAll((imgs) => Promise.all(imgs.map((img) => img.decode())));
        for (const { id } of demos) expect(loaded).toContain(`/motion/${id}-thumb.webp`);

        const film = page.locator("#film[controls]");
        await expect(film).toHaveAttribute("poster", /\/assets\/depth-preview-[0-9a-f]{12}\.webp$/);
        await film.evaluate((player) => {
            void player.play();
        });
        await expect
            .poll(() =>
                film.evaluate((player) => player.currentTime > 0 && player.videoWidth === 810),
            )
            .toBe(true);

        await page.getByRole("link", { name: "Set up your app" }).click();
        await expect(page).toHaveURL(/\/guides\/start\/$/);
        await expect(page.locator("h1")).toHaveText("Build your first list");
        await expect(page.locator("aside .topics")).toBeVisible();
        await page.locator("nav").getByText("Support").click();
        await expect(page).toHaveURL(/\/donate\/$/);
    } finally {
        await page.close();
    }
});
