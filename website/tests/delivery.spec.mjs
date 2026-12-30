import { brotliCompressSync, deflateSync, gzipSync } from "node:zlib";
import { AxeBuilder } from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { demosForTrack } from "../src/lib/motion.mjs";
import { expectPlaybackAdvances, expectPlaybackDeferred } from "./media-assertions.mjs";

const stableDemos = demosForTrack(false);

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

    for (const { route, previewId } of [
        { route: "/", previewId: "depth" },
        { route: "/next/", previewId: "coverflow" },
    ]) {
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
                    paths.filter((url) => /\.(ttf|mp4|gif|png)$|\/motion\//.test(url)),
                    `${route} disallowed eager assets`,
                ).toEqual([]);
                expect(
                    paths.filter((url) =>
                        /^\/assets\/(inter-regular|inter-semibold|roboto-mono-semibold)-[0-9a-f]{12}\.woff2$/.test(
                            url,
                        ),
                    ),
                ).toHaveLength(3);
                const previewPattern = new RegExp(
                    `^/assets/${previewId}-preview-[0-9a-f]{12}\\.webp$`,
                );
                expect(paths.filter((url) => previewPattern.test(url))).toHaveLength(1);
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
                    new RegExp(`/assets/${previewId}-preview-[0-9a-f]{12}\\.webp$`),
                );
                expect(bytes, `${route} cold bytes (${bytes})`).toBeGreaterThan(0);
                expect(bytes, `${route} cold bytes (${bytes})`).toBeLessThanOrEqual(450_000);
            },
        );
    }

    for (const route of ["/guides/adaptive/", "/next/guides/adaptive/"]) {
        test(
            route + " stays within the 350 KB cold phone budget with adaptive crops",
            async ({ page }) => {
                const tracker = trackResponses(page);
                await page.goto(route);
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

                expectHealthyResponses(entries, route);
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

                expect(bytes, `${route} cold bytes (${bytes})`).toBeGreaterThan(0);
                expect(bytes, `${route} cold bytes (${bytes})`).toBeLessThanOrEqual(350_000);
            },
        );
    }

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

    test("/next/demos/ stays clean on cold phone visit with zero eager video, GIF, or TTF", async ({
        page,
    }) => {
        const tracker = trackResponses(page);
        await page.goto("/next/demos/");
        await expect(page.locator("h1")).toHaveText("Interactive motion lab");
        await expect(page.locator("[data-spatial-stage]")).toHaveAttribute("data-hydrated", "true");
        await expect(page.locator("#lab-spatial-3d")).toHaveAttribute("data-lab-ready", "true");
        await expect(page.locator("#lab-m3-carousel")).toBeAttached();
        await expect(page.locator("#lab-modern-interactions")).toBeAttached();
        await expect(page.locator("#lab-tv-focus")).toBeAttached();
        await expect(page.locator("#twin-showcase-apps")).toBeAttached();
        await page.evaluate(() => document.fonts.ready);
        await page.waitForLoadState("networkidle");
        await expect(
            page.locator(".next-lab-card [data-lab-ready], .next-lab-card[data-lab-ready]"),
        ).toHaveCount(1);
        const { entries, paths, bytes } = await tracker.finish();

        expectHealthyResponses(entries, "/next/demos/");
        expect(
            paths.filter((url) => /\.(ttf|mp4|gif)$|\/motion\//.test(url)),
            "/next/demos/ disallowed eager assets",
        ).toEqual([]);
        expect(
            paths.filter((url) =>
                /^\/assets\/(inter-regular|inter-semibold|roboto-mono-semibold)-[0-9a-f]{12}\.woff2$/.test(
                    url,
                ),
            ),
        ).toHaveLength(3);
        expect(bytes, `/next/demos/ cold bytes (${bytes})`).toBeGreaterThan(0);
        expect(bytes, `/next/demos/ cold bytes (${bytes})`).toBeLessThanOrEqual(650_000);
    });
});

test("desktop 1536x1080 cold homepage fetches zero MP4 when player is less than half visible", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1536, height: 1080 });
    await page.clock.install();
    const videos = [];
    page.on("request", (request) => {
        if (request.url().endsWith(".mp4")) videos.push(new URL(request.url()).pathname);
    });
    await page.goto("/");

    const film = page.locator("#film");
    await expectPlaybackDeferred(film);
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
        const mp4Requests = [];
        const woff2Statuses = new Map();
        page.on("request", (request) => {
            if (request.url().endsWith(".mp4")) mp4Requests.push(new URL(request.url()).pathname);
        });
        page.on("response", (response) => {
            const pathname = new URL(response.url()).pathname;
            if (pathname.endsWith(".woff2")) woff2Statuses.set(pathname, response.status());
        });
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
            const isWebKit = browser.browserType().name() === "webkit";
            const fontStatesBefore = await page.evaluate(() =>
                [...document.fonts]
                    .filter((font) => {
                        const family = font.family.replace(/^["']|["']$/g, "");
                        return family === "Inter" || family === "Mono";
                    })
                    .map((font) => font.status),
            );
            expect(
                fontStatesBefore.length === 3 &&
                    fontStatesBefore.every(
                        (status) => status === "loaded" || (isWebKit && status === "error"),
                    ),
                `pre-hydration precondition: web fonts settled before geometry snapshot (${fontStatesBefore.join(", ")})`,
            ).toBe(true);
            if (isWebKit && fontStatesBefore.includes("error")) {
                expect(
                    woff2Statuses.size >= 1 &&
                        [...woff2Statuses.values()].every((status) => status === 200),
                    `pre-hydration precondition: WOFF2 responses healthy (${JSON.stringify([...woff2Statuses])})`,
                ).toBe(true);
            }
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
            const fontStatesAfter = await page.evaluate(() =>
                [...document.fonts]
                    .filter((font) => {
                        const family = font.family.replace(/^["']|["']$/g, "");
                        return family === "Inter" || family === "Mono";
                    })
                    .map((font) => font.status),
            );
            expect(
                fontStatesAfter,
                "post-hydration invariant: no font-status transition occurred during script hydration",
            ).toEqual(fontStatesBefore);
            const after = await page.evaluate(capture);
            const metrics = await page.evaluate(() => ({
                clsSupported: window.__clsSupported,
                cls: window.__cls,
                shifts: window.__shifts,
            }));
            return { before, after, metrics, mp4Requests };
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
        { width: 390, height: 844 },
        { width: 1440, height: 900 },
    ]) {
        const label = `/next/demos/ at ${viewport.width}x${viewport.height}`;
        test(`${label} keeps CLS <= 0.01 under delayed script hydration`, async ({
            browser,
            baseURL,
        }) => {
            const { before, after, metrics } = await measureDelayedHydration(browser, baseURL, {
                route: "/next/demos/",
                viewport,
                readyCheck: async (p) => {
                    await expect(p.locator("#overlay-toggle")).toBeVisible();
                    await expect(p.locator("#reduced-motion-toggle")).toBeVisible();
                    await expect(p.locator("[data-spatial-stage]")).toHaveAttribute(
                        "data-hydrated",
                        "true",
                    );
                },
                capture: () => {
                    const box = (sel) => {
                        const r = document.querySelector(sel).getBoundingClientRect();
                        return { top: r.top, left: r.left, width: r.width, height: r.height };
                    };
                    return {
                        header: box("header"),
                        toolbar: box(".lab-toolbar"),
                        toc: box(".lab-toc"),
                        firstCard: box("#compare-snap-paging"),
                    };
                },
            });
            expect(
                Math.abs(after.header.height - before.header.height),
                `${label} header height`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.toolbar.height - before.toolbar.height),
                `${label} .lab-toolbar height`,
            ).toBeLessThan(1);
            expect(Math.abs(after.toc.top - before.toc.top), `${label} .lab-toc top`).toBeLessThan(
                1,
            );
            expect(
                Math.abs(after.firstCard.top - before.firstCard.top),
                `${label} #compare-snap-paging top`,
            ).toBeLessThan(1);
            if (metrics.clsSupported) {
                expect(
                    metrics.cls,
                    `${label} CLS=${metrics.cls} shifts=${JSON.stringify(metrics.shifts)}`,
                ).toBeLessThanOrEqual(0.01);
            }
        });
    }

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
                // Observe the fallback face while the primary fonts are still held.
                // Waiting for document.fonts.ready here would deadlock the requests.
                await page.waitForFunction(() =>
                    [...document.fonts].some(
                        (font) =>
                            font.family.includes("Inter Fallback") && font.status === "loaded",
                    ),
                );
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

    for (const viewport of [
        { width: 1440, height: 900 },
        { width: 390, height: 844 },
    ]) {
        const label = `/samples/tide-pool-descent/ at ${viewport.width}x${viewport.height}`;
        test(`${label} hydrates deferred sample video with <= 0.01 CLS and zero MP4 requests`, async ({
            browser,
            baseURL,
        }) => {
            const { before, after, metrics, mp4Requests } = await measureDelayedHydration(
                browser,
                baseURL,
                {
                    route: "/samples/tide-pool-descent/",
                    viewport,
                    readyCheck: async (p) => {
                        await expect(p.locator(".sample-play")).toBeVisible();
                        await expect(p.locator(".sample-film video source")).toHaveCount(0);
                        await expect(p.locator(".sample-film video")).not.toHaveAttribute(
                            "src",
                            /.+/,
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
                            header: box("header"),
                            player: box(".sample-player"),
                            caption: box(".sample-film figcaption"),
                            recipe: box("#build"),
                        };
                    },
                },
            );
            expect(mp4Requests, `${label} delayed hydration MP4 requests`).toEqual([]);
            expect(
                Math.abs(after.header.height - before.header.height),
                `${label} header`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.player.height - before.player.height),
                `${label} .sample-player height`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.caption.top - before.caption.top),
                `${label} figcaption top`,
            ).toBeLessThan(1);
            expect(
                Math.abs(after.recipe.top - before.recipe.top),
                `${label} #build top`,
            ).toBeLessThan(1);
            if (metrics.clsSupported) {
                expect(
                    metrics.cls,
                    `${label} CLS=${metrics.cls} shifts=${JSON.stringify(metrics.shifts)}`,
                ).toBeLessThanOrEqual(0.01);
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
            await expect(thumbs).toHaveCount(stableDemos.length);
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
        await expect(page.locator(".reel picture source")).toHaveCount(stableDemos.length);
        expect(motionRequests).toEqual([]);

        await page.getByRole("link", { name: "Watch the scrolling demos" }).click();
        await expect(film).toHaveAttribute("poster", "/motion/depth.webp");
        await expect(page.locator(".reel picture source")).toHaveCount(0);
        const thumbs = page.locator(".reel img");
        await expect(thumbs).toHaveCount(stableDemos.length);
        await thumbs.evaluateAll((imgs) => Promise.all(imgs.map((img) => img.decode())));
        expect(
            await thumbs.evaluateAll((imgs) => imgs.every((img) => img.naturalWidth === 180)),
        ).toBe(true);
        expect(motionRequests).toContain("/motion/depth.webp");
        for (const { id } of stableDemos)
            expect(motionRequests).toContain(`/motion/${id}-thumb.webp`);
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

test.describe("static parallax preview", () => {
    test.use({ javaScriptEnabled: false });

    for (const path of ["/demos/", "/next/demos/"]) {
        test(`${path} shows the advertised layer offsets before scripts run`, async ({ page }) => {
            await page.goto(path + "#compare-parallax");
            await expect(page.locator("#parallax-scroll")).toHaveValue("35");
            await expect(page.locator("#parallax-fg-px")).toHaveText("Foreground: 140 px");
            await expect(page.locator("#parallax-on-px")).toContainText("77 px");
            await expect(page.locator("#parallax-off-px")).toContainText("0 px");
            const shifts = await page.locator("#compare-parallax").evaluate((section) => {
                const shift = (id) => {
                    const layer = section.querySelector("#parallax-" + id);
                    const transform = getComputedStyle(layer).transform;
                    return new DOMMatrixReadOnly(transform).m41;
                };
                return ["on-fg", "off-fg", "on-bg", "off-bg"].map(shift);
            });
            expect(shifts).toEqual([-140, -140, -77, 0]);
        });
    }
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
        await expect(thumbs).toHaveCount(stableDemos.length);
        await thumbs.evaluateAll((imgs) => Promise.all(imgs.map((img) => img.decode())));
        for (const { id } of stableDemos) expect(loaded).toContain(`/motion/${id}-thumb.webp`);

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

        for (const sampleRoute of [
            "/samples/tide-pool-descent/",
            "/next/samples/tide-pool-descent/",
        ]) {
            await page.goto(sampleRoute);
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
            await sampleVideo.evaluate((player) => {
                void player.play();
            });
            await expect
                .poll(() =>
                    sampleVideo.evaluate(
                        (player) => player.currentTime > 0 && player.videoWidth === 810,
                    ),
                )
                .toBe(true);
            await expect(page.locator(".sample-film a")).toHaveAttribute("href", "/gifs/depth.gif");
        }
    } finally {
        await page.close();
    }
});

test.describe("video rendition selection, deferral, bandwidth control, and caching", () => {
    const quietRoutes = [
        "/",
        "/next/",
        "/#motion",
        "/#demo-carousel",
        "/samples/tide-pool-descent/",
        "/next/samples/tide-pool-descent/",
    ];

    for (const mode of ["reduced motion", "save data"]) {
        test(`zero unrequested MP4/GIF fetches and zero lingering <source> in ${mode} across homepage and sample routes`, async ({
            browser,
            baseURL,
        }) => {
            for (const viewport of [
                { width: 390, height: 844 },
                { width: 1440, height: 900 },
            ]) {
                const context = await browser.newContext({
                    baseURL,
                    viewport,
                    ...(mode === "reduced motion" ? { reducedMotion: "reduce" } : {}),
                });
                const page = await context.newPage();
                await page.clock.install();
                if (mode === "save data") {
                    await page.addInitScript(() => {
                        Object.defineProperty(navigator, "connection", {
                            value: { saveData: true },
                        });
                    });
                }
                const media = [];
                page.on("request", (request) => {
                    const pathname = new URL(request.url()).pathname;
                    if (/\.(mp4|gif)$/.test(pathname)) media.push(pathname);
                });
                try {
                    for (const route of quietRoutes) {
                        media.length = 0;
                        await page.goto("about:blank");
                        await page.goto(route);
                        const video = page.locator("video");
                        await expect(
                            video,
                            `${route} ${viewport.width}x${viewport.height}`,
                        ).toHaveCount(1);
                        await expectPlaybackDeferred(video);
                        await expect(
                            video.locator("source"),
                            `${route} lingering <source>`,
                        ).toHaveCount(0);
                        await expect(video, `${route} unrequested src`).not.toHaveAttribute(
                            "src",
                            /.+/,
                        );
                        await expect(video, `${route} paused`).toHaveJSProperty("paused", true);
                        expect(
                            media,
                            `${route} (${mode}, ${viewport.width}x${viewport.height}) media requests`,
                        ).toEqual([]);
                    }
                } finally {
                    await context.close();
                }
            }
        });
    }

    test("cold sample pages transfer zero MP4 bytes until Play and pick compact on portrait/landscape phone vs full on desktop", async ({
        browser,
        baseURL,
    }) => {
        const cases = [
            {
                label: "phone portrait 390x844 (button click)",
                route: "/samples/tide-pool-descent/",
                viewport: { width: 390, height: 844 },
                expectedSrc: /^\/compact\/depth-[0-9a-f]{12}\.mp4$/,
                expectedWidth: 648,
                expectedHeight: 432,
                activate: "click-button",
            },
            {
                label: "phone landscape 844x390 (poster click)",
                route: "/next/samples/tide-pool-descent/",
                viewport: { width: 844, height: 390 },
                expectedSrc: /^\/compact\/depth-[0-9a-f]{12}\.mp4$/,
                expectedWidth: 648,
                expectedHeight: 432,
                activate: "click-video",
            },
            {
                label: "phone landscape 667x375 preview sample (button click)",
                route: "/next/samples/coastal-carousel/",
                viewport: { width: 667, height: 375 },
                expectedSrc: /^\/compact\/carousel-[0-9a-f]{12}\.mp4$/,
                expectedWidth: 648,
                expectedHeight: 432,
                activate: "click-button",
            },
            {
                label: "desktop 1440x900 (keyboard Enter on Play)",
                route: "/samples/tide-pool-descent/",
                viewport: { width: 1440, height: 900 },
                expectedSrc: /^\/motion\/depth\.mp4$/,
                expectedWidth: 810,
                expectedHeight: 540,
                activate: "keyboard-button",
            },
        ];

        for (const item of cases) {
            const context = await browser.newContext({ baseURL, viewport: item.viewport });
            const page = await context.newPage();
            await page.clock.install();
            const media = [];
            const errors = [];
            page.on("pageerror", (error) => errors.push(error.message));
            page.on("request", (request) => {
                const pathname = new URL(request.url()).pathname;
                if (/\.(mp4|gif)$/.test(pathname)) media.push(pathname);
            });
            try {
                await page.goto(item.route);

                const video = page.locator(".sample-film video").first();
                const play = page.locator(".sample-play").first();
                await expect(play, item.label).toBeVisible();
                await expectPlaybackDeferred(video);
                await expect(video.locator("source"), `${item.label} <source>`).toHaveCount(0);
                await expect(video, `${item.label} pre-play src`).not.toHaveAttribute("src", /.+/);
                await expect(video, `${item.label} pre-play controls`).toHaveJSProperty(
                    "controls",
                    false,
                );
                await expect(video, `${item.label} pre-play paused`).toHaveJSProperty(
                    "paused",
                    true,
                );
                expect(media, `${item.label} pre-play media requests`).toEqual([]);

                if (item.activate === "click-button") {
                    await play.click();
                } else if (item.activate === "click-video") {
                    await video.click({ position: { x: 24, y: 24 } });
                } else {
                    await play.focus();
                    await expect(play).toBeFocused();
                    await page.keyboard.press("Enter");
                    await expect(video, `${item.label} transfers focus to video`).toBeFocused();
                }

                await expect(play, `${item.label} button hides after play`).toBeHidden();
                await expect(video, `${item.label} controls enabled`).toHaveJSProperty(
                    "controls",
                    true,
                );
                await expect(video, `${item.label} src`).toHaveAttribute("src", item.expectedSrc);
                await expect(
                    video.locator("source"),
                    `${item.label} post-play <source>`,
                ).toHaveCount(0);
                await expect
                    .poll(() =>
                        video.evaluate((v) => ({
                            width: v.videoWidth,
                            height: v.videoHeight,
                            paused: v.paused,
                            time: v.currentTime,
                            error: v.error ? v.error.code : null,
                        })),
                    )
                    .toEqual({
                        width: item.expectedWidth,
                        height: item.expectedHeight,
                        paused: false,
                        time: expect.any(Number),
                        error: null,
                    });
                await expect.poll(() => video.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
                expect([...new Set(media)], `${item.label} requested media`).toEqual([
                    expect.stringMatching(item.expectedSrc),
                ]);
                expect(
                    media.filter((path) => path.endsWith(".gif")),
                    `${item.label} opt-in GIF`,
                ).toEqual([]);
                expect(errors, `${item.label} page errors`).toEqual([]);
            } finally {
                await context.close();
            }
        }
    });

    test("sample page video handles Space activation, blocked NotAllowedError play, and failed-fetch retry recovery", async ({
        browser,
        baseURL,
    }) => {
        // 1. Space activation transfers focus to <video> and plays without double-toggling pause
        {
            const context = await browser.newContext({
                baseURL,
                viewport: { width: 1440, height: 900 },
            });
            const page = await context.newPage();
            const errors = [];
            page.on("pageerror", (error) => errors.push(error.message));
            try {
                await page.goto("/samples/tide-pool-descent/");
                const play = page.locator(".sample-play");
                const video = page.locator(".sample-film video");
                await play.focus();
                await expect(play).toBeFocused();
                await page.keyboard.press("Space");
                await expect(play).toBeHidden();
                await expect(video).toBeFocused();
                await expect(video).toHaveJSProperty("controls", true);
                await expect(video).toHaveAttribute("src", "/motion/depth.mp4");
                await expect(video).toHaveJSProperty("paused", false);
                await expect.poll(() => video.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
                await expectPlaybackAdvances(video);
                expect(errors).toEqual([]);
            } finally {
                await context.close();
            }
        }

        // 2. Autoplay-blocked NotAllowedError keeps native <video controls> operable with zero pageerror
        {
            const context = await browser.newContext({
                baseURL,
                viewport: { width: 1440, height: 900 },
            });
            const page = await context.newPage();
            await page.clock.install();
            const errors = [];
            page.on("pageerror", (error) => errors.push(error.message));
            await page.addInitScript(() => {
                const nativePlay = HTMLMediaElement.prototype.play;
                HTMLMediaElement.prototype.play = function () {
                    HTMLMediaElement.prototype.play = nativePlay;
                    document.documentElement.dataset.sampleBlocked = "true";
                    return Promise.reject(new DOMException("Autoplay blocked", "NotAllowedError"));
                };
            });
            try {
                await page.goto("/samples/tide-pool-descent/");
                const play = page.locator(".sample-play");
                const video = page.locator(".sample-film video");
                await play.click();
                await expect(page.locator("html")).toHaveAttribute("data-sample-blocked", "true");
                await expect(play).toBeHidden();
                await expect(video).toHaveJSProperty("controls", true);
                await expect(video).toHaveAttribute("src", "/motion/depth.mp4");
                expect(await video.evaluate((v) => v.error)).toBeNull();
                await expectPlaybackDeferred(video);
                expect(await page.locator("#toast").textContent()).toBe("");
                await video.evaluate((v) => v.play());
                await expect(video).toHaveJSProperty("paused", false);
                await expect.poll(() => video.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
                expect(errors).toEqual([]);
            } finally {
                await context.close();
            }
        }

        // 3. Aborted MP4 fetch restores .sample-play + focus + live announcement and recovers on retry
        {
            const context = await browser.newContext({
                baseURL,
                viewport: { width: 390, height: 844 },
            });
            const page = await context.newPage();
            const errors = [];
            page.on("pageerror", (error) => errors.push(error.message));
            let failMedia = true;
            await page.route(
                /\/(?:motion|compact)\/depth(?:-[0-9a-f]{12})?\.mp4$/,
                async (route) => {
                    if (failMedia) {
                        await route.abort();
                        return;
                    }
                    await route.continue();
                },
            );
            try {
                await page.goto("/samples/tide-pool-descent/");
                const play = page.locator(".sample-play");
                const video = page.locator(".sample-film video");
                const toast = page.locator("#toast");

                await play.focus();
                await expect(play).toBeFocused();
                await page.keyboard.press("Enter");

                await expect(play).toBeVisible();
                await expect(play).toBeFocused();
                await expect(video).not.toHaveAttribute("src", /.+/);
                await expect(video).toHaveJSProperty("controls", false);
                await expect(video).toHaveAttribute("tabindex", "-1");
                await expect(toast).toHaveText("Video unavailable. Try again or download the GIF.");
                await expect(page.locator(".sample-film a[download]")).toBeVisible();

                failMedia = false;
                await page.keyboard.press("Enter");
                await expect(play).toBeHidden();
                await expect(video).toBeFocused();
                await expect(video).toHaveJSProperty("controls", true);
                await expect(video).toHaveAttribute("src", /^\/compact\/depth-[0-9a-f]{12}\.mp4$/);
                await expect
                    .poll(() => video.evaluate((v) => [v.videoWidth, v.videoHeight]))
                    .toEqual([648, 432]);
                await expect(video).toHaveJSProperty("paused", false);
                await expect.poll(() => video.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
                await expect(toast).toHaveText("");
                expect(errors).toEqual([]);
            } finally {
                await context.close();
            }
        }
    });

    test("showcase selects compact 648x432 on portrait and landscape phones, survives rotation, and selects full 810x540 on desktop", async ({
        browser,
        baseURL,
    }) => {
        // 1. Portrait phone: all 10 compact clips decode at 648x432, survive rotation, zero lingering <source>
        const phoneContext = await browser.newContext({
            baseURL,
            viewport: { width: 390, height: 844 },
            deviceScaleFactor: 2.75,
        });
        const phonePage = await phoneContext.newPage();
        await phonePage.clock.install();
        const phoneErrors = [];
        const phoneDownloads = new Set();
        const phoneMp4Requests = [];
        const phoneGifs = [];
        phonePage.on("pageerror", (error) => phoneErrors.push(error.message));
        phonePage.on("request", (request) => {
            const pathname = new URL(request.url()).pathname;
            if (pathname.endsWith(".mp4")) {
                phoneDownloads.add(pathname);
                phoneMp4Requests.push(pathname);
            }
            if (pathname.endsWith(".gif")) phoneGifs.push(pathname);
        });
        try {
            await phonePage.goto("/#motion");
            const film = phonePage.locator("#film");
            await expect(film.locator("source")).toHaveCount(0);
            await expect(film).toHaveAttribute("src", /^\/compact\/depth-[0-9a-f]{12}\.mp4$/);
            await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
            await expect
                .poll(() => film.evaluate((v) => [v.videoWidth, v.videoHeight]))
                .toEqual([648, 432]);
            await phonePage.getByRole("button", { name: "Pause demo" }).click();
            const selected = await film.evaluate((v) => v.currentSrc);
            const requestsBeforeResize = phoneMp4Requests.length;

            // Rotating portrait -> landscape and resizing across the compact/desktop breakpoint
            // preserves the latched currentSrc with zero extra MP4 requests
            await phonePage.setViewportSize({ width: 844, height: 390 });
            await expectPlaybackDeferred(film);
            await expect(film).toHaveJSProperty("currentSrc", selected);
            await phonePage.setViewportSize({ width: 1280, height: 720 });
            await expectPlaybackDeferred(film);
            await expect(film).toHaveJSProperty("currentSrc", selected);
            expect(phoneMp4Requests.length).toBe(requestsBeforeResize);

            await phonePage.setViewportSize({ width: 390, height: 844 });
            for (const [i, { id, label }] of stableDemos.entries()) {
                if (i) {
                    await phonePage.getByRole("tab", { name: label, exact: true }).click();
                    await phonePage.getByRole("button", { name: "Play demo" }).click();
                }
                await expect(film.locator("source")).toHaveCount(0);
                await expect(film).toHaveAttribute(
                    "src",
                    new RegExp("^/compact/" + id + "-[0-9a-f]{12}\\.mp4$"),
                );
                await expect
                    .poll(() => film.evaluate((v) => [v.videoWidth, v.videoHeight]))
                    .toEqual([648, 432]);
                expect(await film.evaluate((v) => v.error)).toBeNull();
                if (i) await phonePage.getByRole("button", { name: "Pause demo" }).click();
            }
            expect(phoneDownloads.size).toBe(stableDemos.length);
            expect(phoneGifs).toEqual([]);
            expect(phoneErrors).toEqual([]);
        } finally {
            await phoneContext.close();
        }

        // 2. Direct cold loads in phone landscape (844x390 and 667x375) select compact 648x432
        for (const viewport of [
            { width: 844, height: 390 },
            { width: 667, height: 375 },
        ]) {
            const context = await browser.newContext({ baseURL, viewport });
            const page = await context.newPage();
            try {
                await page.goto("/#motion");
                const film = page.locator("#film");
                await expect(film.locator("source")).toHaveCount(0);
                await expect(film).toHaveAttribute("src", /^\/compact\/depth-[0-9a-f]{12}\.mp4$/);
                await expect
                    .poll(() => film.evaluate((v) => [v.videoWidth, v.videoHeight]))
                    .toEqual([648, 432]);
                await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
            } finally {
                await context.close();
            }
        }

        // 3. Desktop 1440x900 selects full 810x540
        const desktopContext = await browser.newContext({
            baseURL,
            viewport: { width: 1440, height: 900 },
        });
        const desktopPage = await desktopContext.newPage();
        try {
            await desktopPage.goto("/#motion");
            const film = desktopPage.locator("#film");
            await expect(film.locator("source")).toHaveCount(0);
            await expect(film).toHaveAttribute("src", "/motion/depth.mp4");
            await expect
                .poll(() => film.evaluate((v) => [v.videoWidth, v.videoHeight]))
                .toEqual([810, 540]);
            await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
        } finally {
            await desktopContext.close();
        }
    });

    for (const quiet of ["reduced motion", "data saving"]) {
        test(`${quiet} enforces one-clip consent on both phone (compact) and desktop (full)`, async ({
            browser,
            baseURL,
        }) => {
            for (const target of [
                {
                    label: "phone 390x844",
                    viewport: { width: 390, height: 844 },
                    carouselPattern: /^\/compact\/carousel-[0-9a-f]{12}\.mp4$/,
                    stretchPattern: /^\/compact\/stretch-[0-9a-f]{12}\.mp4$/,
                    expectedDims: [648, 432],
                },
                {
                    label: "desktop 1440x900",
                    viewport: { width: 1440, height: 900 },
                    carouselPattern: /^\/motion\/carousel\.mp4$/,
                    stretchPattern: /^\/motion\/stretch\.mp4$/,
                    expectedDims: [810, 540],
                },
            ]) {
                const context = await browser.newContext({
                    baseURL,
                    viewport: target.viewport,
                    ...(quiet === "reduced motion" ? { reducedMotion: "reduce" } : {}),
                });
                const page = await context.newPage();
                await page.clock.install();
                if (quiet === "data saving") {
                    await page.addInitScript(() => {
                        Object.defineProperty(navigator, "connection", {
                            value: { saveData: true },
                        });
                    });
                }
                const media = new Set();
                page.on("request", (request) => {
                    const pathname = new URL(request.url()).pathname;
                    if (pathname.endsWith(".mp4")) media.add(pathname);
                });
                try {
                    await page.goto("/#motion", { waitUntil: "networkidle" });
                    await page.getByRole("tab", { name: "Carousel", exact: true }).click();
                    const film = page.locator("#film");
                    await expect(film).toHaveAttribute("poster", /\/motion\/carousel\.webp$/);
                    await expect(film.locator("source")).toHaveCount(0);
                    await expectPlaybackDeferred(film);
                    await expect(film).not.toHaveAttribute("src", /.+/);
                    expect([...media], `${quiet} ${target.label} pre-play`).toEqual([]);

                    await page.getByRole("button", { name: "Play demo" }).click();
                    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
                    await expect
                        .poll(() => film.evaluate((v) => [v.videoWidth, v.videoHeight]))
                        .toEqual(target.expectedDims);
                    expect([...media], `${quiet} ${target.label} first clip`).toEqual([
                        expect.stringMatching(target.carouselPattern),
                    ]);

                    // Switching after playing one clip in quiet mode stays paused with zero new MP4 request
                    await page.getByRole("button", { name: "Next demo" }).click();
                    await expect(page.getByRole("tab", { name: "Edge stretch" })).toHaveAttribute(
                        "aria-selected",
                        "true",
                    );
                    await expect(film).toHaveJSProperty("paused", true);
                    await expect(film).not.toHaveAttribute("src", /.+/);
                    await expectPlaybackDeferred(film);
                    await expect(film).not.toHaveAttribute("src", /.+/);
                    expect([...media], `${quiet} ${target.label} after switch`).toHaveLength(1);

                    // Explicit Play starts the newly selected clip
                    await page.getByRole("button", { name: "Play demo" }).click();
                    await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
                    expect([...media], `${quiet} ${target.label} second clip`).toEqual([
                        expect.stringMatching(target.carouselPattern),
                        expect.stringMatching(target.stretchPattern),
                    ]);
                } finally {
                    await context.close();
                }
            }
        });
    }

    test("rapid phone browsing via Arrow keys and swipes transfers only initial and final compact clips, while Play overrides settle delay", async ({
        browser,
        baseURL,
    }) => {
        // 1. Rapid ArrowRight switches (~80ms apart) on phone 390x844
        {
            const context = await browser.newContext({
                baseURL,
                viewport: { width: 390, height: 844 },
            });
            const page = await context.newPage();
            const requests = new Set();
            page.on("request", (request) => {
                if (request.url().endsWith(".mp4")) requests.add(new URL(request.url()).pathname);
            });
            try {
                await page.clock.install({ time: 1_700_000_000_000 });
                await page.clock.pauseAt(1_700_000_000_000);
                await page.goto("/#motion");
                await page.evaluate(() => document.fonts.ready);
                await page.clock.runFor(250);
                const film = page.locator("#film");
                await expect(film).toHaveAttribute("src", /^\/compact\/depth-[0-9a-f]{12}\.mp4$/);
                await expect(film).toHaveJSProperty("paused", false);

                await page.getByRole("tab", { name: "Parallax" }).focus();
                for (let i = 0; i < 5; i++) {
                    await page.keyboard.press("ArrowRight");
                    if (i < 4) await page.clock.runFor(80);
                }
                await page.clock.runFor(100);
                expect([...requests]).toEqual([
                    expect.stringMatching(/^\/compact\/depth-[0-9a-f]{12}\.mp4$/),
                ]);
                await page.clock.runFor(120);
                await expect(film).toHaveAttribute("src", /^\/compact\/mosaic-[0-9a-f]{12}\.mp4$/);
                await expect(film).toHaveJSProperty("paused", false);
                expect([...requests]).toEqual([
                    expect.stringMatching(/^\/compact\/depth-[0-9a-f]{12}\.mp4$/),
                    expect.stringMatching(/^\/compact\/mosaic-[0-9a-f]{12}\.mp4$/),
                ]);

                // Explicit Play within <180ms settle starts newly selected clip immediately
                await page.keyboard.press("ArrowRight");
                await expect(page.getByRole("tab", { name: "Snap" })).toHaveAttribute(
                    "aria-selected",
                    "true",
                );
                await page.clock.runFor(40);
                await expect(film).not.toHaveAttribute("src", /.+/);
                await page.getByRole("button", { name: "Play demo" }).click();
                await expect(film).toHaveAttribute("src", /^\/compact\/snap-[0-9a-f]{12}\.mp4$/);
                await expect(film).toHaveJSProperty("paused", false);
                await expect
                    .poll(() => [...requests])
                    .toEqual([
                        expect.stringMatching(/^\/compact\/depth-[0-9a-f]{12}\.mp4$/),
                        expect.stringMatching(/^\/compact\/mosaic-[0-9a-f]{12}\.mp4$/),
                        expect.stringMatching(/^\/compact\/snap-[0-9a-f]{12}\.mp4$/),
                    ]);
            } finally {
                await context.close();
            }
        }

        // 2. Rapid mobile swipes (~80ms apart) on phone 390x844
        {
            const context = await browser.newContext({
                baseURL,
                viewport: { width: 390, height: 844 },
            });
            const page = await context.newPage();
            const requests = new Set();
            page.on("request", (request) => {
                if (request.url().endsWith(".mp4")) requests.add(new URL(request.url()).pathname);
            });
            try {
                await page.clock.install({ time: 1_700_000_000_000 });
                await page.clock.pauseAt(1_700_000_000_000);
                await page.goto("/#motion");
                await page.evaluate(() => document.fonts.ready);
                await page.clock.runFor(250);
                const film = page.locator("#film");
                await expect(film).toHaveAttribute("src", /^\/compact\/depth-[0-9a-f]{12}\.mp4$/);
                await expect(film).toHaveJSProperty("paused", false);

                const swipeLeft = async () => {
                    const box = await film.boundingBox();
                    const x = box.x + box.width * 0.75;
                    const y = box.y + box.height / 2;
                    await page.mouse.move(x, y);
                    await page.mouse.down();
                    await page.mouse.move(x - 110, y, { steps: 4 });
                    await page.mouse.up();
                };
                for (let i = 0; i < 5; i++) {
                    await swipeLeft();
                    if (i < 4) await page.clock.runFor(80);
                }
                await expect(page.getByRole("tab", { name: "Mosaic" })).toHaveAttribute(
                    "aria-selected",
                    "true",
                );
                await page.clock.runFor(100);
                expect([...requests]).toEqual([
                    expect.stringMatching(/^\/compact\/depth-[0-9a-f]{12}\.mp4$/),
                ]);
                await page.clock.runFor(120);
                await expect(film).toHaveAttribute("src", /^\/compact\/mosaic-[0-9a-f]{12}\.mp4$/);
                await expect(film).toHaveJSProperty("paused", false);
                expect([...requests]).toEqual([
                    expect.stringMatching(/^\/compact\/depth-[0-9a-f]{12}\.mp4$/),
                    expect.stringMatching(/^\/compact\/mosaic-[0-9a-f]{12}\.mp4$/),
                ]);
            } finally {
                await context.close();
            }
        }
    });

    test("Range 206 seeking works on compact and full clips, warm revisits revalidate cleanly, and GIFs remain strictly opt-in", async ({
        browser,
        baseURL,
    }) => {
        // 1. Range 206 + browser seeking on compact (phone) and full (desktop)
        for (const target of [
            {
                label: "compact phone",
                viewport: { width: 390, height: 844 },
                expectedSrc: /^\/compact\/depth-[0-9a-f]{12}\.mp4$/,
            },
            {
                label: "full desktop",
                viewport: { width: 1440, height: 900 },
                expectedSrc: /^\/motion\/depth\.mp4$/,
            },
        ]) {
            const context = await browser.newContext({ baseURL, viewport: target.viewport });
            const page = await context.newPage();
            const gifs = [];
            page.on("request", (request) => {
                if (request.url().endsWith(".gif")) gifs.push(request.url());
            });
            try {
                await page.goto("/#motion");
                const film = page.locator("#film");
                await expect(film).toHaveAttribute("src", target.expectedSrc);
                await expect.poll(() => film.evaluate((v) => v.currentTime)).toBeGreaterThan(0);
                await page.getByRole("button", { name: "Pause demo" }).click();
                const currentSrc = await film.evaluate((v) => v.currentSrc);

                const range = await page.request.get(currentSrc, {
                    headers: { Range: "bytes=1024-2047" },
                });
                expect(range.status(), `${target.label} HTTP 206`).toBe(206);
                expect(range.headers()["content-range"], `${target.label} content-range`).toMatch(
                    /^bytes 1024-2047\/\d+$/,
                );
                expect((await range.body()).length, `${target.label} range body length`).toBe(1024);

                const fullResp = await page.request.get(currentSrc);
                const etag = fullResp.headers()["etag"];
                expect(etag, `${target.label} ETag`).toBeTruthy();
                const reval = await page.request.get(currentSrc, {
                    headers: { "If-None-Match": etag },
                });
                expect(reval.status(), `${target.label} If-None-Match 304`).toBe(304);
                expect((await reval.body()).length, `${target.label} 304 empty body`).toBe(0);

                await film.evaluate((v) => {
                    v.currentTime = v.duration / 2;
                });
                await expect
                    .poll(() =>
                        film.evaluate(
                            (v) => !v.seeking && Math.abs(v.currentTime / v.duration - 0.5) < 0.02,
                        ),
                    )
                    .toBe(true);
                await expect(film).toHaveJSProperty("paused", true);
                expect(gifs, `${target.label} zero unrequested GIFs`).toEqual([]);

                // Verify every showcase panel exposes valid opt-in Download GIF link + size label
                for (const { id } of stableDemos) {
                    const panel = page.locator("#story-" + id);
                    const download = panel.locator("a.download");
                    await expect(download).toHaveAttribute("href", "/gifs/" + id + ".gif");
                    await expect(download).toHaveAttribute("download", "parchment-" + id + ".gif");
                    await expect(download.locator("span")).toHaveText(/^\d+\.\d MB$/);
                }
            } finally {
                await context.close();
            }
        }

        // 2. Warm-visit browser cache hit / 304 revalidation + opt-in sample GIF download
        const warmContext = await browser.newContext({
            baseURL,
            viewport: { width: 390, height: 844 },
            deviceScaleFactor: 2.75,
        });
        const warmPage = await warmContext.newPage();
        try {
            const firstTracker = trackResponses(warmPage);
            await warmPage.goto("/");
            await warmPage.evaluate(() => document.fonts.ready);
            await warmPage.waitForLoadState("networkidle");
            const cold = await firstTracker.finish();
            expect(cold.bytes).toBeGreaterThan(50_000);

            const secondTracker = trackResponses(warmPage);
            await warmPage.reload();
            await warmPage.evaluate(() => document.fonts.ready);
            await warmPage.waitForLoadState("networkidle");
            const warm = await secondTracker.finish();
            expect(
                warm.entries.filter((entry) => entry.status >= 400),
                "warm visit HTTP errors",
            ).toEqual([]);
            expect(
                warm.entries.some((entry) => entry.status === 304),
                "warm visit must include HTTP 304 revalidation responses",
            ).toBe(true);
            const warmAssetTransfers = warm.entries.filter(
                (entry) => entry.pathname.startsWith("/assets/") && entry.status === 200,
            );
            expect(
                warmAssetTransfers,
                "warm visit must serve or 304-revalidate fingerprinted /assets/ without full 200 redownloads",
            ).toEqual([]);
            expect(
                warm.bytes,
                `warm visit transferred bytes (${warm.bytes}) must stay well below cold (${cold.bytes})`,
            ).toBeLessThan(cold.bytes / 2);

            // Sample page: 0 GIF fetches on load/play, real download on click
            const sampleGifs = [];
            warmPage.on("request", (request) => {
                if (request.url().endsWith(".gif")) sampleGifs.push(request.url());
            });
            await warmPage.goto("/samples/tide-pool-descent/");
            await warmPage.locator(".sample-play").click();
            await expect
                .poll(() => warmPage.locator(".sample-film video").evaluate((v) => v.currentTime))
                .toBeGreaterThan(0);
            expect(sampleGifs).toEqual([]);

            const downloadPromise = warmPage.waitForEvent("download");
            await warmPage.locator(".sample-film a[download]").click();
            expect((await downloadPromise).suggestedFilename()).toBe("parchment-depth.gif");
        } finally {
            await warmContext.close();
        }
    });

    test("sample pages pass axe WCAG 2.1 AA in light and dark schemes before and after activation without overflow", async ({
        page,
    }) => {
        for (const route of [
            "/samples/tide-pool-descent/",
            "/next/samples/coastal-carousel/",
            "/next/samples/spatial-3d-gallery/",
        ]) {
            for (const colorScheme of ["light", "dark"]) {
                await page.emulateMedia({ colorScheme });
                await page.setViewportSize({ width: 390, height: 844 });
                await page.goto("about:blank");
                await page.goto(route);
                const firstPlay = page.locator(".sample-play").first();
                const firstVideo = page.locator(".sample-film video").first();
                await expect(firstPlay).toBeVisible();

                const beforeResults = await new AxeBuilder({ page })
                    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                    .analyze();
                expect(
                    beforeResults.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
                    `${route} ${colorScheme} pre-play axe`,
                ).toEqual([]);

                await page.setViewportSize({ width: 320, height: 568 });
                expect(
                    await page.evaluate(
                        () => document.documentElement.scrollWidth - window.innerWidth,
                    ),
                    `${route} ${colorScheme} 320px overflow`,
                ).toBeLessThan(2);

                await page.setViewportSize({ width: 390, height: 844 });
                await firstPlay.click();
                await expect(firstPlay).toBeHidden();
                await expect(firstVideo).toHaveJSProperty("controls", true);
                await expect
                    .poll(() => firstVideo.evaluate((v) => v.currentTime))
                    .toBeGreaterThan(0);

                const afterResults = await new AxeBuilder({ page })
                    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                    .analyze();
                expect(
                    afterResults.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
                    `${route} ${colorScheme} post-play axe`,
                ).toEqual([]);
            }
        }
    });
});
