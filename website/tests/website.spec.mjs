import { expect, test } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";
import {
    bridgeArtifact,
    coreArtifact,
    localVersion,
    nextRef,
    repo,
    stable,
    trackLabel,
} from "../src/lib/paths.mjs";

test("primary paths install the published artifacts directly into an app", async ({ page }) => {
    await page.goto("/");
    await page.getByRole("link", { name: "Set up your app" }).click();
    await expect(page).toHaveURL(/guides\/start\/$/);
    await expect(page.locator(".prose")).toContainText(coreArtifact + ":" + stable);
    await page.locator(".brand").click();
    await page.getByRole("link", { name: "Use RecyclerView", exact: true }).click();
    await expect(page.locator(".prose")).toContainText(bridgeArtifact + ":" + stable);
    await page.getByRole("link", { name: "Support", exact: true }).click();
    await expect(page.locator(".funding a")).toHaveCount(3);
});

test("search jumps to published declarations, separates preview-only setup, and switches versions", async ({
    page,
}) => {
    await page.goto("/api/GridView/");
    await expect(page.locator(".article")).toContainText("setMinLaneSize");
    await page.locator("#find").click();
    await page.locator("#search").fill("setMinLaneSize");
    await expect(page.locator("#hits a").first()).toHaveAttribute(
        "href",
        "/api/GridView/#member-setMinLaneSize-int",
    );
    await page.keyboard.press("Enter");
    await expect(page).toHaveURL(/\/api\/GridView\/#member-setMinLaneSize-int$/);
    await expect(page.locator(".members :target")).toContainText("setMinLaneSize(int)");
    await expect(page.locator(".members :target code")).toBeInViewport();
    await page.locator("#find").click();
    await page.locator("#search").fill("publishToMavenLocal");
    await expect(page.locator("#hits")).toContainText("Only available in " + trackLabel(true));
    await page.keyboard.press("Enter");
    await expect(page).toHaveURL(/\/next\/guides\/start\/$/);
    await page.locator(".version summary").click();
    await page.locator(".version a").click();
    await expect(page).toHaveURL(/^http:\/\/[^/]+\/guides\/start\/$/);
    await expect(page.locator("#find")).toBeVisible();
    await page.keyboard.press("Control+k");
    await expect(page.locator("dialog")).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(page.locator("dialog")).not.toBeVisible();
});

test("artwork and adaptive grid respond to controls", async ({ page }) => {
    await page.goto("/");
    await page.locator("[data-mode=grid]").click();
    await expect(page.locator("#scene img")).toHaveCount(6);
    await page.locator('[data-shift="1"]').click();
    await expect(page.locator("#scene img").first()).toHaveAttribute(
        "src",
        /\/assets\/arch-grid-\d+-[0-9a-f]{12}\.webp$/,
    );
    await expect(page.locator("#scene img").first()).toHaveAttribute("srcset", / 384w/);
    await page.locator("[data-mode=mosaic]").click();
    const mosaicDims = await page.locator("#scene img").evaluateAll((imgs) =>
        imgs.map((img) => ({
            w: Number(img.getAttribute("width")),
            h: Number(img.getAttribute("height")),
        })),
    );
    expect(mosaicDims).toHaveLength(3);
    expect(mosaicDims[0].h).toBeGreaterThan(mosaicDims[0].w);
    expect(mosaicDims[1].w).toBeGreaterThan(mosaicDims[1].h);
    expect(mosaicDims[2].w).toBeGreaterThan(mosaicDims[2].h);
    for (const adaptiveRoute of ["/guides/adaptive/", "/next/guides/adaptive/"]) {
        await page.goto(adaptiveRoute);
        await page.locator('[data-width="415"]').click();
        await expect(page.locator("#count")).toHaveText("2 columns");
        await page.locator("#width").focus();
        await page.keyboard.press("ArrowRight");
        await expect(page.locator("#count")).toHaveText("3 columns");
    }
});
test("mobile menu and topic filter", async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto("/next/");
    await page.locator("#menu").click();
    await page.locator('nav a[href="/next/samples/"]').click();
    await page.locator("#filter").fill("RowLifecycle");
    await page.locator(".catalog a:visible").first().click();
    await expect(page.locator("h1")).toHaveText("Row recycling");
    await expect(page.locator(".device img")).toBeVisible();
});
test("guides, code and support routes also work without scripts", async ({ browser, baseURL }) => {
    const page = await browser.newPage({ javaScriptEnabled: false, baseURL });
    await page.goto("/");
    await page.locator(".primary").click();
    await expect(page.locator("h1")).toHaveText("Build your first list");
    await expect(page.locator("code").first()).toBeVisible();
    await page.close();
});
for (const width of [320, 390, 768, 870, 910, 1040, 1380]) {
    test("no page overflow at " + width + "px", async ({ page }) => {
        await page.setViewportSize({ width, height: 860 });
        for (const route of [
            "/",
            "/next/",
            "/guides/start/",
            "/guides/bridge/",
            "/samples/",
            "/next/samples/",
            "/api/GridView/",
            "/donate/",
            "/guides/adaptive/",
            "/next/guides/adaptive/",
            "/next/guides/compose/",
        ]) {
            await page.goto(route);
            expect(
                await page.evaluate(async () => {
                    await document.fonts.ready;
                    return Math.max(
                        document.documentElement.scrollWidth - innerWidth,
                        document.querySelector(".topbar").scrollWidth -
                            document.querySelector(".topbar").clientWidth,
                    );
                }),
                route,
            ).toBeLessThan(2);
        }
    });
}
for (const route of [
    "/",
    "/next/",
    "/guides/start/",
    "/guides/bridge/",
    "/samples/",
    "/next/samples/",
    "/api/GridView/",
    "/donate/",
    "/next/guides/adaptive/",
    "/next/guides/compose/",
]) {
    for (const colorScheme of ["light", "dark"]) {
        test(colorScheme + " accessibility of " + route, async ({ page }) => {
            await page.emulateMedia({ colorScheme });
            await page.goto(route);
            const results = await new AxeBuilder({ page })
                .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                .analyze();
            expect(results.violations.map((v) => [v.id, v.nodes.map((x) => x.target)])).toEqual([]);
        });
    }
}

test("common installation searches lead to the matching guide before API methods", async ({
    page,
}) => {
    for (const prefix of ["/", "/next/"]) {
        await page.goto(prefix);
        await page.locator("#find").click();
        for (const [term, path] of [
            ["getting started", "guides/start/"],
            ["quick start", "guides/start/"],
            ["install", "guides/start/"],
            ["Install Parchment", "guides/start/"],
            ["RecyclerView bridge", "guides/bridge/"],
            ["Jetpack Compose", "guides/compose/"],
            ["changelog", "releases/"],
        ]) {
            await page.locator("#search").fill(term);
            await expect(page.locator("#hits a").first()).toHaveAttribute("href", prefix + path);
        }
    }
});

async function enableClipboard(page, context, browserName) {
    if (browserName === "chromium") {
        await context.grantPermissions(["clipboard-read", "clipboard-write"]);
    } else {
        await page.addInitScript(() => {
            window.lastClipboardWrite = "";
            Object.defineProperty(navigator, "clipboard", {
                configurable: true,
                value: {
                    writeText: async (text) => {
                        window.lastClipboardWrite = text;
                    },
                    readText: async () => window.lastClipboardWrite,
                },
            });
        });
    }
}

async function expectComposeCapture(image, prints) {
    await expect(image).toBeVisible();
    await expect(image).toHaveAttribute("alt", prints);
    await expect(image).toHaveAccessibleName(prints);
    const size = await image.evaluate(async (img) => {
        img.scrollIntoView({ block: "center", behavior: "instant" });
        await img.decode();
        return [img.naturalWidth, img.naturalHeight];
    });
    expect(size).toEqual([904, 1400]);
    await expect(image).toBeInViewport({ ratio: 0.999 });
    const box = await image.boundingBox();
    expect(box.y).toBeGreaterThanOrEqual(0);
    expect(box.y + box.height).toBeLessThanOrEqual(image.page().viewportSize().height);
    expect(Math.abs(box.height - (box.width * 1400) / 904)).toBeLessThan(2);
}

async function expectCommandCopy(page, command) {
    const block = page.locator(".prose .block").filter({ hasText: command });
    await block.getByRole("button", { name: "Copy", exact: true }).press("Enter");
    await expect(page.getByRole("status")).toHaveText("Code copied");
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(command);
}

function composeTestCommand(testClass) {
    return [
        `adb shell am instrument -w -e class mobi.parchment.compose.${testClass} \\`,
        "  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner",
    ].join("\n");
}

test("Next Compose stages Jetpack from either companion guide and copies both commands at 320px", async ({
    page,
    context,
    browserName,
}) => {
    await enableClipboard(page, context, browserName);
    await page.setViewportSize({ width: 320, height: 860 });
    for (const guide of ["compose-native", "coroutines"]) {
        await page.goto("/next/guides/" + guide + "/");
        await page
            .getByRole("link", { name: "Stage the preview in your app", exact: true })
            .click();
        await expect(page).toHaveURL(/\/next\/guides\/start\/#try-the-preview-in-another-app$/);
        await expect(page.locator("h2:target")).toHaveText("Try the preview in another app");
    }
    await expectCommandCopy(
        page,
        [
            "./gradlew -PVERSION_NAME=" +
                localVersion +
                ' -Dmaven.repo.local="$PWD/build/dev-maven" \\',
            "    :library:publishToMavenLocal :bom:publishToMavenLocal",
            "./gradlew -p examples/compose -PVERSION_NAME=" +
                localVersion +
                ' -Dmaven.repo.local="$PWD/build/dev-maven" \\',
            "    :parchment-compose:publishToMavenLocal :parchment-compose-native:publishToMavenLocal \\",
            "    :parchment-coroutines:publishToMavenLocal",
        ].join("\n"),
    );
    expect(
        await page.evaluate(() => document.documentElement.scrollWidth - innerWidth),
    ).toBeLessThan(2);
    await page.goto("/guides/start/");
    await expect(page.locator("#try-the-preview-in-another-app")).toHaveCount(0);
    await expect(page.locator(".prose")).not.toContainText(
        ":parchment-compose:publishToMavenLocal",
    );
});

test("Next Compose showcase opens from setup and copies the launch commands at 320px", async ({
    page,
    context,
    browserName,
}) => {
    const anchor = "#run-the-compose-showcase";
    const title = "Run the Compose Showcase";
    await enableClipboard(page, context, browserName);
    await page.setViewportSize({ width: 320, height: 860 });
    await page.goto("/next/guides/start/");
    await page.getByRole("link", { name: "run the Compose Showcase", exact: true }).click();
    await expect(page).toHaveURL(/\/next\/guides\/compose\/#run-the-compose-showcase$/);
    await expect(page.locator("h2:target")).toHaveText(title);
    await page.evaluate(() => document.fonts.ready);
    await expect(page.locator(anchor)).toBeInViewport();
    await page.locator(".outline summary").click();
    const link = page.locator(`.outline a[href="${anchor}"]`);
    await expect(link).toHaveText(title);
    await link.click();
    await expectCommandCopy(
        page,
        [
            "./gradlew -p examples/compose :showcase:assembleDebug",
            "adb install -r examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk",
            "adb shell am start -W -n mobi.parchment.showcase/.ShowcaseActivity",
        ].join("\n"),
    );
    expect(
        await page.evaluate(() => document.documentElement.scrollWidth - innerWidth),
    ).toBeLessThan(2);

    await page
        .locator(".prose")
        .getByRole("link", { name: "Parchment Native Compose", exact: true })
        .first()
        .click();
    await expect(page).toHaveURL(/\/next\/guides\/compose-native\/$/);
    await expect(page.locator("h1")).toHaveText("Parchment Native Compose");
    expect(
        await page.evaluate(() => document.documentElement.scrollWidth - innerWidth),
    ).toBeLessThan(2);

    await page.goto("/guides/compose/");
    await expect(link).toHaveCount(0);
    await expect(page.locator(anchor)).toHaveCount(0);
    await expect(page.locator(".prose")).not.toContainText("ShowcaseActivity");
});

test("Next Compose Android carousel links to the host checks and copies the command at 320px", async ({
    page,
    context,
    browserName,
}) => {
    const anchor = "#use-an-android-carousel-in-compose";
    const title = "Use an Android carousel in Compose";
    await enableClipboard(page, context, browserName);
    await page.setViewportSize({ width: 320, height: 860 });
    await page.goto("/next/guides/compose/");
    await page.locator(".outline summary").click();
    const link = page.locator(`.outline a[href="${anchor}"]`);
    await expect(link).toHaveText(title);
    await expect(page.locator(`.outline a[href="${anchor}"] + a`)).toHaveAttribute(
        "href",
        "#try-the-carousel-with-a-keyboard",
    );
    await link.click();
    await expect(page.locator("h2:target")).toHaveText(title);
    await expect(page.locator(anchor)).toBeInViewport();
    await expect(page.locator('.prose a[href$="/CarouselHostTest.kt"]')).toHaveAttribute(
        "href",
        `${repo}/blob/${nextRef}/examples/compose/src/androidTest/java/mobi/parchment/compose/CarouselHostTest.kt`,
    );
    await expectCommandCopy(page, composeTestCommand("CarouselHostTest"));

    await page.goto("/guides/compose/");
    await expect(link).toHaveCount(0);
    await expect(page.locator(anchor)).toHaveCount(0);
    await expect(page.locator(".prose")).not.toContainText("CarouselHostTest");
});

test("Next Compose keyboard exercise shows the full Android focus capture", async ({ page }) => {
    const anchor = "#try-the-carousel-with-a-keyboard";
    const image = page.locator('img[src$="/screens/compose-carousel-focus.png"]');
    const prints = /(?=.*Print 05)(?=.*Print 04)/;
    for (const width of [320, 1380]) {
        await page.setViewportSize({ width, height: width === 320 ? 860 : 1600 });
        await page.goto("/next/guides/compose/" + anchor);
        await page.evaluate(() => document.fonts.ready);
        await expect(page.locator(anchor)).toBeInViewport();
        await expectComposeCapture(image, prints);
        await page.goto("/guides/compose/");
        await expect(page.locator(anchor)).toHaveCount(0);
        await expect(image).toHaveCount(0);
    }
});

for (const { anchor, title, files } of [
    {
        anchor: "#check-the-gallery-on-android-tv",
        title: "Check the gallery on Android TV",
        files: ["compose/GalleryComparisonTest.kt", "compose/NestedVerticalListTest.kt"],
    },
    {
        anchor: "#compare-masonry-after-scrolling",
        title: "Compare masonry after scrolling",
        files: ["compose/GalleryLaunchTest.kt"],
    },
    {
        anchor: "#scroll-justified-rows",
        title: "Scroll justified rows",
        files: ["compose/ScrolledJustifiedTest.kt"],
    },
    {
        anchor: "#restore-a-mosaic-after-loading",
        title: "Restore a mosaic after loading",
        files: ["widget/adapterview/gridpatternview/MosaicMutationTest.kt"],
    },
]) {
    test(`Next Compose links to the pinned tests for “${title}” at 320px`, async ({ page }) => {
        await page.setViewportSize({ width: 320, height: 860 });
        await page.goto("/next/guides/compose/");
        await page.locator(".outline summary").click();
        const link = page.locator(`.outline a[href="${anchor}"]`);
        await expect(link).toHaveText(title);
        await link.click();
        await expect(page.locator("h2:target")).toHaveText(title);
        await expect(page.locator(anchor)).toBeInViewport();
        for (const path of files) {
            const check = page.locator(`.prose a[href$="/${path}"]`);
            await expect(check).toBeVisible();
            await expect(check).toHaveAttribute(
                "href",
                `${repo}/blob/${nextRef}/examples/compose/src/androidTest/java/mobi/parchment/${path}`,
            );
        }
        expect(
            await page.evaluate(() => document.documentElement.scrollWidth - innerWidth),
        ).toBeLessThan(2);

        await page.goto("/guides/compose/");
        await expect(link).toHaveCount(0);
        await expect(page.locator(anchor)).toHaveCount(0);
    });
}

test("Next Compose masonry shows the Android capture and copies the scroll test at 320px", async ({
    page,
    context,
    browserName,
}) => {
    const anchor = "#compare-masonry-after-scrolling";
    const image = page.locator('img[src$="/screens/compose-masonry.png"]');
    await enableClipboard(page, context, browserName);
    await page.setViewportSize({ width: 320, height: 860 });
    await page.goto("/next/guides/compose/" + anchor);
    await page.evaluate(() => document.fonts.ready);
    await expect(page.locator(anchor)).toBeInViewport();
    const gallery = `${repo}/tree/${nextRef}/examples/compose`;
    await expect(
        page.getByRole("link", { name: "direct launch command", exact: true }),
    ).toHaveAttribute("href", gallery + "#open-the-masonry-comparison");
    await expect(
        page.getByRole("link", { name: "scroll comparison", exact: true }),
    ).toHaveAttribute("href", gallery + "#scroll-justified-rows");
    await expectComposeCapture(image, /Compose.*Print 01.*Print 02.*Print 03/);
    await expectCommandCopy(page, composeTestCommand("ScrolledMasonryTest"));
    expect(
        await page.evaluate(() => document.documentElement.scrollWidth - innerWidth),
    ).toBeLessThan(2);

    await page.goto("/guides/compose/");
    await expect(page.locator(anchor)).toHaveCount(0);
    await expect(image).toHaveCount(0);
    await expect(page.locator(".prose")).not.toContainText("ScrolledMasonryTest");
});

test("Next Compose mosaic workload copies the plan command at 320px", async ({
    page,
    context,
    browserName,
}) => {
    const anchor = "#check-the-sparse-mosaic-workload";
    const title = "Check the sparse mosaic workload";
    await enableClipboard(page, context, browserName);
    await page.setViewportSize({ width: 320, height: 860 });
    await page.goto("/next/guides/compose/");
    await page.locator(".outline summary").click();
    const link = page.locator(`.outline a[href="${anchor}"]`);
    await expect(link).toHaveText(title);
    await link.click();
    await expect(page.locator("h2:target")).toHaveText(title);
    await expect(page.locator(anchor)).toBeInViewport();
    await expectCommandCopy(
        page,
        "python3 -B scripts/mosaic_schedule.py --session d01-pilot --squares 1 --hz both plan.jsonl",
    );
    expect(
        await page.evaluate(() => document.documentElement.scrollWidth - innerWidth),
    ).toBeLessThan(2);
    await page.goto("/guides/compose/");
    await expect(link).toHaveCount(0);
    await expect(page.locator(anchor)).toHaveCount(0);
    await expect(page.locator(".prose")).not.toContainText("mosaic_schedule.py");
});

test("Next Compose compatibility table scrolls by keyboard and copies the verification command at 320px", async ({
    page,
    context,
    browserName,
}) => {
    await enableClipboard(page, context, browserName);
    await page.setViewportSize({ width: 320, height: 860 });
    await page.goto("/next/guides/compose/");
    await page.evaluate(() => document.fonts.ready);
    const wrapper = page.locator(".prose .tablewrap");
    await expect(wrapper.getByRole("table").locator("tbody tr")).toHaveCount(3);
    await expect(wrapper).toHaveAttribute("tabindex", "0");
    await wrapper.focus();
    await expect(wrapper).toBeFocused();
    const offset = () => wrapper.evaluate((el) => el.scrollLeft);
    await page.keyboard.press("ArrowRight", { delay: 100 });
    await expect.poll(offset).toBeGreaterThan(0);
    const moved = await offset();
    await page.keyboard.press("ArrowLeft", { delay: 100 });
    await expect.poll(offset).toBeLessThan(moved);
    await expect(wrapper).toBeFocused();
    expect(
        await page.evaluate(() => document.documentElement.scrollWidth - innerWidth),
    ).toBeLessThan(2);

    await expectCommandCopy(page, "python3 -B scripts/verify_compose_consumer.py");
});

test("Next Compose motion labs run spatial 3D, card deck pin, M3 carousel canvas, and TwinCodeTabs cleanly at 390px", async ({
    page,
}) => {
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    page.on("console", (msg) => {
        if (msg.type() === "error") errors.push(msg.text());
    });

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/next/demos/");
    await page.evaluate(() => document.fonts.ready);

    // Spatial 3D: coverflow -> cylinder -> deck + ★ Pin
    const spatialStage = page.locator("[data-spatial-stage]");
    await expect(spatialStage).toHaveAttribute("data-hydrated", "true");
    await expect(spatialStage).toHaveAttribute("data-preset", "coverflow");
    await page.locator('[data-spatial-preset="cylinder"]').click();
    await expect(spatialStage).toHaveAttribute("data-preset", "cylinder");
    await page.locator('[data-spatial-preset="deck"]').click();
    await expect(spatialStage).toHaveAttribute("data-preset", "deck");
    const pinBtn = page.locator('[data-spatial-pin="light"]');
    await pinBtn.click();
    await expect(pinBtn).toHaveAttribute("aria-pressed", "true");
    await expect(page.locator('[data-spatial-metric="pins"]')).toHaveText("Pinned: 1");
    await expect(page.locator('[data-spatial-metric="pose"]')).toContainText("6 left");

    // Material 3 Carousel: centeredHero + canvas indicator
    const carouselStage = page.locator("[data-carousel-stage]");
    await carouselStage.scrollIntoViewIfNeeded();
    await expect(page.locator("#lab-m3-carousel")).toHaveAttribute("data-lab-ready", "true");
    await expect(carouselStage).toHaveAttribute("data-hydrated", "true");
    await page.locator('[data-carousel-preset="centeredHero"]').click();
    await expect(carouselStage).toHaveAttribute("data-preset", "centeredHero");
    await page.locator('[data-indicator-style="dots"]').click();
    const canvas = page.locator("[data-carousel-indicator]");
    await expect(canvas).toHaveAttribute("aria-label", /Scrolling Dots/);
    const canvasDrawn = await canvas.evaluate((el) => {
        const ctx = el.getContext("2d");
        const data = ctx.getImageData(0, 0, el.width, el.height).data;
        let count = 0;
        for (let i = 3; i < data.length; i += 4) if (data[i] > 0) count++;
        return { width: el.width, height: el.height, count };
    });
    expect(canvasDrawn.width).toBeGreaterThan(0);
    expect(canvasDrawn.height).toBeGreaterThan(0);
    expect(canvasDrawn.count).toBeGreaterThan(20);

    // Synced TwinCodeTabs switching
    const firstDetails = page.locator("#lab-spatial-3d details.twin-snippet");
    const secondDetails = page.locator("#lab-m3-carousel details.twin-snippet");
    await firstDetails.locator("summary").click();
    await firstDetails.locator('[data-twin-tab="compose"]').click();
    await expect(firstDetails.locator('[data-twin-tab="compose"]')).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await expect(firstDetails.locator('[data-twin-panel="compose"]')).toBeVisible();
    await expect(secondDetails.locator('[data-twin-tab="compose"]')).toHaveAttribute(
        "aria-selected",
        "true",
    );

    expect(
        await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth),
        "390px horizontal overflow on /next/demos/",
    ).toBeLessThan(2);
    expect(errors, "Zero console/page errors on /next/demos/").toEqual([]);
});

test("Next Compose new 3D, card deck, M3 carousel, and quickstart tutorials pass 320px layout, lab links, and axe WCAG 2.1 AA", async ({
    page,
}) => {
    const tutorials = [
        ["/next/guides/spatial-3d/", "lab-spatial-3d"],
        ["/next/guides/card-deck/", "lab-spatial-3d"],
        ["/next/guides/m3-carousel/", "lab-m3-carousel"],
        ["/next/guides/android-tv/", "lab-tv-focus"],
        ["/next/guides/compose-native-start/", "twin-showcase-apps"],
    ];

    for (const [route, expectedLab] of tutorials) {
        await page.setViewportSize({ width: 320, height: 860 });
        for (const colorScheme of ["light", "dark"]) {
            await page.emulateMedia({ colorScheme });
            await page.goto(route);
            await page.evaluate(() => document.fonts.ready);
            expect(
                await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth),
                `${route} (${colorScheme}) 320px overflow`,
            ).toBeLessThan(2);
            const results = await new AxeBuilder({ page })
                .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                .analyze();
            expect(
                results.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
                `${route} (${colorScheme}) axe violations`,
            ).toEqual([]);
        }
        const labLink = page.locator(`.related a[href="/next/demos/#${expectedLab}"]`);
        await expect(labLink).toBeVisible();
        await labLink.click();
        await expect(page).toHaveURL(new RegExp(`/next/demos/#${expectedLab}$`));
        const target = page.locator(`#${expectedLab}`);
        await expect(target).toBeVisible();
        if (expectedLab !== "twin-showcase-apps") {
            await expect(target).toHaveAttribute("data-lab-ready", "true");
        }
    }
});

test("Next Compose homepage spotlights 3D spatial motion, Compose Native, Twin Showcases, and Motion lab nav while keeping Stable 3.1.0 pure", async ({
    page,
}) => {
    await page.setViewportSize({ width: 1280, height: 860 });
    await page.goto("/next/");
    await expect(page.locator("nav").getByRole("link", { name: "Motion lab" })).toHaveAttribute(
        "href",
        "/next/demos/",
    );
    await expect(page.locator("h1")).toContainText("3D & scrolling layouts");
    await expect(page.getByRole("link", { name: "Try 3D motion lab" })).toHaveAttribute(
        "href",
        "/next/demos/#lab-spatial-3d",
    );
    await expect(page.getByRole("link", { name: "Compose Native", exact: true })).toHaveAttribute(
        "href",
        "/next/guides/compose-native-start/",
    );
    await expect(page.getByRole("link", { name: "Source build", exact: true })).toHaveAttribute(
        "href",
        "/next/guides/start/",
    );
    await expect(page.locator(".paths")).toContainText("3D Spatial Motion & Card Decks");
    await expect(page.locator(".paths")).toContainText("Jetpack Compose Native");
    await expect(page.locator(".paths")).toContainText(
        "Material 3 Carousels & Modern Interactions",
    );
    await expect(page.locator(".paths")).toContainText("Android TV & Google TV (10-Foot UI)");
    await expect(page.locator(".try-twins .twin-card")).toHaveCount(3);
    await expect(page.locator(".try-twins .twin-card-tv")).toBeVisible();
    await expect(page.locator(".try-twins")).toContainText("./gradlew :sample:installDebug");
    await expect(page.locator(".try-twins")).toContainText(
        "./gradlew -p examples/compose :showcase:installDebug",
    );

    await page.goto("/next/samples/");
    await expect(page.locator(".twin-showcase-panel")).toBeVisible();
    await expect(page.locator(".twin-showcase-shot")).toHaveCount(5);
    await expect(page.locator(".twin-showcase-shot-tv")).toHaveCount(2);
    await expect(page.locator(".twin-showcase-panel")).toContainText(
        "./gradlew -p examples/compose :showcase:installDebug",
    );

    await page.goto("/");
    await expect(page.locator("nav").getByRole("link", { name: "Motion lab" })).toHaveAttribute(
        "href",
        "/demos/",
    );
    await expect(page.locator("h1")).toContainText("Scrolling layouts");
    await expect(page.locator("h1")).not.toContainText("3D");
    await expect(page.locator(".try-twins")).toHaveCount(0);
    await expect(page.locator("#demo-coverflow")).toHaveCount(0);
    await expect(page.locator("#demo-tv-browse")).toHaveCount(0);
});

test("copy puts only the Gradle block on the clipboard and announces success", async ({
    page,
    context,
    browserName,
}) => {
    await enableClipboard(page, context, browserName);
    await page.goto("/");
    await page.locator(".paths .copy").click();
    await expect(page.getByRole("status")).toHaveText("Code copied");
    const text = await page.evaluate(() => navigator.clipboard.readText());
    expect(text).toBe(await page.locator(".paths pre").textContent());
    expect(text).toContain(coreArtifact + ":" + stable);
});

test("a blocked clipboard leaves the source selected for manual copying", async ({ page }) => {
    await page.addInitScript(() =>
        Object.defineProperty(navigator, "clipboard", { value: undefined }),
    );
    await page.goto("/guides/start/");
    await page.locator(".copy").first().click();
    await expect(page.getByRole("status")).toContainText("Code selected");
    expect(await page.evaluate(() => window.getSelection().toString())).toBe(
        await page.locator("pre").first().textContent(),
    );
});

function tabKeys(browserName) {
    if (browserName === "webkit" && process.platform === "darwin") {
        return { forward: "Alt+Tab", backward: "Alt+Shift+Tab" };
    }
    return { forward: "Tab", backward: "Shift+Tab" };
}

async function expectUnobscuredNavLink(link) {
    await expect(link).toBeFocused();
    await expect(link).toBeInViewport({ ratio: 0.95 });
    const hit = await link.evaluate((el) => {
        const rect = el.getBoundingClientRect();
        const top = document.elementFromPoint(
            rect.left + rect.width / 2,
            rect.top + rect.height / 2,
        );
        const navRect = el.closest("nav").getBoundingClientRect();
        return {
            hitsLink: Boolean(top && el.contains(top)),
            withinNav: rect.top >= navRect.top - 1 && rect.bottom <= navRect.bottom + 1,
            withinViewport: rect.top >= 0 && rect.bottom <= window.innerHeight + 1,
        };
    });
    expect(hit).toEqual({ hitsLink: true, withinNav: true, withinViewport: true });
}

async function expectUnobscuredControl(locator) {
    await expect(locator).toBeFocused();
    const hit = await locator.evaluate((el) => {
        const rect = el.getBoundingClientRect();
        const top = document.elementFromPoint(
            rect.left + rect.width / 2,
            rect.top + rect.height / 2,
        );
        return Boolean(top && el.contains(top));
    });
    expect(hit).toBe(true);
}

test("keyboard navigation keeps the landscape menu in view and dismisses it on exit", async ({
    page,
    browserName,
}) => {
    const { forward } = tabKeys(browserName);
    await page.setViewportSize({ width: 600, height: 285 });
    await page.goto("/");
    const menu = page.locator("#menu");
    const nav = page.locator("nav");
    const links = nav.locator("a");
    await expect(menu).toHaveAttribute("aria-controls", "main-nav");
    await expect(nav).toHaveAttribute("id", "main-nav");
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await menu.press("Enter");
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await expect(nav).toBeVisible();
    const layout = await nav.evaluate((el) => ({
        bottom: el.getBoundingClientRect().bottom,
        viewportHeight: window.innerHeight,
        scrollable: el.scrollHeight > el.clientHeight,
    }));
    expect(layout.bottom).toBeLessThanOrEqual(layout.viewportHeight + 1);
    expect(layout.scrollable).toBe(true);
    const items = await links.all();
    expect(items.length).toBeGreaterThanOrEqual(5);
    for (const link of items) {
        await page.keyboard.press(forward);
        await expectUnobscuredNavLink(link);
    }
    await expect(items.at(-1)).toHaveText("Support");
    await page.keyboard.press(forward);
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expectUnobscuredControl(page.getByRole("link", { name: "Set up your app" }));
    await page.setViewportSize({ width: 740, height: 360 });
    await menu.press("Space");
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await page.keyboard.press(forward);
    await expectUnobscuredNavLink(links.first());
    await page.keyboard.press("Escape");
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(menu).toBeFocused();
});

test("zoomed and short viewports keep every mobile menu link reachable by keyboard", async ({
    page,
    browserName,
}) => {
    const { forward } = tabKeys(browserName);
    for (const viewport of [
        { width: 320, height: 180 },
        { width: 640, height: 360 },
    ]) {
        await page.setViewportSize(viewport);
        await page.goto("/");
        const menu = page.locator("#menu");
        const nav = page.locator("nav");
        const links = nav.locator("a");
        await menu.press("Enter");
        await expect(menu).toHaveAttribute("aria-expanded", "true");
        await expect(nav).toBeVisible();
        const metrics = await nav.evaluate((el) => ({
            bottom: el.getBoundingClientRect().bottom,
            scrollable: el.scrollHeight > el.clientHeight,
        }));
        expect(metrics.bottom).toBeLessThanOrEqual(viewport.height + 1);
        if (viewport.height === 180) {
            expect(metrics.scrollable).toBe(true);
        }
        const items = await links.all();
        for (const link of items) {
            await page.keyboard.press(forward);
            await expectUnobscuredNavLink(link);
        }
        if (viewport.height === 180) {
            expect(await nav.evaluate((el) => el.scrollTop)).toBeGreaterThan(0);
        }
        await page.keyboard.press(forward);
        await expect(nav).toBeHidden();
        await expect(menu).toHaveAttribute("aria-expanded", "false");
        await expectUnobscuredControl(page.getByRole("link", { name: "Set up your app" }));
    }
});

test("mobile menu closes on backward Shift+Tab past trigger and on outside click", async ({
    page,
    browserName,
}) => {
    const { forward, backward } = tabKeys(browserName);
    await page.setViewportSize({ width: 740, height: 360 });
    await page.goto("/");
    const menu = page.locator("#menu");
    const nav = page.locator("nav");
    const links = nav.locator("a");
    await menu.press("Enter");
    await page.keyboard.press(forward);
    await expect(links.first()).toBeFocused();
    await page.keyboard.press(backward);
    await expect(menu).toBeFocused();
    await expect(nav).toBeVisible();
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await page.keyboard.press(backward);
    await expect(page.locator("#theme")).toBeFocused();
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");

    await page.setViewportSize({ width: 320, height: 480 });
    await menu.press("Enter");
    await expect(nav).toBeVisible();
    await page.keyboard.press(backward);
    await expect(page.locator("#find")).toBeFocused();
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");

    await page.setViewportSize({ width: 390, height: 844 });
    await menu.click();
    await expect(nav).toBeVisible();
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await nav.click({ position: { x: 4, y: 4 } });
    await expect(nav).toBeVisible();
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await page.locator(".scene").click();
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await menu.click();
    await expect(nav).toBeVisible();
    await menu.click();
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
});

test("mobile menu preserves keyboard focus across compact and desktop resizes", async ({
    page,
    browserName,
}) => {
    const { forward } = tabKeys(browserName);
    await page.setViewportSize({ width: 740, height: 360 });
    await page.goto("/");
    const menu = page.locator("#menu");
    const nav = page.locator("nav");
    const links = nav.locator("a");
    await menu.press("Enter");
    await page.keyboard.press(forward);
    await page.keyboard.press(forward);
    const secondLink = links.nth(1);
    await expect(secondLink).toBeFocused();

    await page.setViewportSize({ width: 1280, height: 720 });
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(menu).toBeHidden();
    await expect(links.last()).toBeVisible();
    await expect(secondLink).toBeFocused();
    const navBeforeFind = await page.evaluate(() => {
        const navEl = document.querySelector("nav");
        const findEl = document.querySelector("#find");
        return Boolean(navEl.compareDocumentPosition(findEl) & Node.DOCUMENT_POSITION_FOLLOWING);
    });
    expect(navBeforeFind).toBe(true);

    await page.setViewportSize({ width: 740, height: 360 });
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(menu).toBeFocused();

    await menu.press("Enter");
    await page.setViewportSize({ width: 1200, height: 740 });
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(links.last()).toBeVisible();
    await page.locator("#find").focus();
    await page.setViewportSize({ width: 320, height: 260 });
    await expect(nav).toBeHidden();
    await expect(page.locator("#find")).toBeFocused();

    await page.setViewportSize({ width: 1280, height: 720 });
    await links.first().focus();
    await expect(links.first()).toBeFocused();
    await page.locator(".scene").click();
    await page.setViewportSize({ width: 740, height: 360 });
    await expect(nav).toBeHidden();
    await expect(menu).not.toBeFocused();
});

test("mobile menu transfers trigger focus to desktop nav on resize unless blurred", async ({
    page,
}) => {
    await page.setViewportSize({ width: 740, height: 360 });
    await page.goto("/");
    const menu = page.locator("#menu");
    const nav = page.locator("#main-nav");
    const links = nav.locator("a");

    await menu.press("Enter");
    await expect(menu).toBeFocused();
    await expect(nav).toBeVisible();
    await page.setViewportSize({ width: 1280, height: 720 });
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(links.first()).toBeFocused();

    await page.setViewportSize({ width: 740, height: 360 });
    await menu.press("Enter");
    await page.keyboard.press("Escape");
    await expect(nav).toBeHidden();
    await expect(menu).toBeFocused();
    await page.setViewportSize({ width: 1280, height: 720 });
    await expect(links.first()).toBeFocused();

    await page.setViewportSize({ width: 390, height: 844 });
    await menu.press("Enter");
    await expect(menu).toBeFocused();
    await page.locator(".scene").click();
    await expect(nav).toBeHidden();
    await page.setViewportSize({ width: 1280, height: 720 });
    await expect(links.last()).toBeVisible();
    await expect(links.first()).not.toBeFocused();
});

test("nav padding clicks keep compact menu interactive without leaking nav focus across resizes", async ({
    page,
    browserName,
}) => {
    const { forward } = tabKeys(browserName);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/");
    const menu = page.locator("#menu");
    const nav = page.locator("#main-nav");
    const links = nav.locator("a");

    await expect(nav).toHaveAttribute("tabindex", "-1");
    await menu.press("Enter");
    await nav.click({ position: { x: 4, y: 4 } });
    await expect(nav).toBeVisible();
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await page.keyboard.press(forward);
    await expect(links.first()).toBeFocused();

    await nav.click({ position: { x: 4, y: 4 } });
    await expect(nav).toBeVisible();
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    await page.keyboard.press("Escape");
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(menu).toBeFocused();

    await menu.press("Enter");
    await nav.click({ position: { x: 4, y: 4 } });
    await page.setViewportSize({ width: 1280, height: 720 });
    await expect(nav).not.toHaveAttribute("tabindex", /.*/);
    await expect(nav).not.toBeFocused();
    await expect(links.first()).not.toBeFocused();

    await links.first().focus();
    await expect(links.first()).toBeFocused();
    const gap = await nav.evaluate((el) => {
        const [first, second] = el.querySelectorAll("a");
        const r0 = first.getBoundingClientRect();
        const r1 = second.getBoundingClientRect();
        const x = (r0.right + r1.left) / 2;
        const y = (r0.top + r0.bottom) / 2;
        return { x, y, hitsNav: document.elementFromPoint(x, y) === el };
    });
    expect(gap.hitsNav).toBe(true);
    await page.mouse.click(gap.x, gap.y);
    await page.setViewportSize({ width: 740, height: 360 });
    await expect(nav).toBeHidden();
    await expect(menu).not.toBeFocused();
});

test("opening search or version switcher closes an open mobile menu and preserves search return focus", async ({
    page,
    browserName,
}) => {
    const { forward } = tabKeys(browserName);
    await page.setViewportSize({ width: 740, height: 360 });
    await page.goto("/");
    const menu = page.locator("#menu");
    const nav = page.locator("#main-nav");
    const links = nav.locator("a");
    const dialog = page.locator("#finder");

    await menu.click();
    await expect(nav).toBeVisible();
    await page.locator("#find").click();
    await expect(dialog).toBeVisible();
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await page.keyboard.press("Escape");
    await expect(dialog).toBeHidden();

    await menu.press("Enter");
    await page.keyboard.press(forward);
    await expect(links.first()).toBeFocused();
    await page.keyboard.press("Control+k");
    await expect(dialog).toBeVisible();
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await page.keyboard.press("Escape");
    await expect(dialog).toBeHidden();
    await expect(menu).toBeFocused();

    await menu.press("Enter");
    await page.keyboard.press(forward);
    await expect(links.first()).toBeFocused();
    await page.keyboard.press("/");
    await expect(dialog).toBeVisible();
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await page.keyboard.press("Escape");
    await expect(dialog).toBeHidden();
    await expect(menu).toBeFocused();

    await menu.click();
    await expect(nav).toBeVisible();
    await page.locator(".version summary").click();
    await expect(page.locator(".version")).toHaveAttribute("open", "");
    await expect(nav).toBeHidden();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
});

test("narrow navigation still reaches Support without scripting", async ({ browser, baseURL }) => {
    const page = await browser.newPage({
        javaScriptEnabled: false,
        baseURL,
        viewport: { width: 320, height: 300 },
    });
    await page.goto("/");
    await page.locator("nav").getByText("Support").click();
    await expect(page).toHaveURL(/\/donate\/$/);
    await page.close();
});

for (const colorScheme of ["light", "dark"]) {
    test(colorScheme + " compact mobile menu accessibility closed and open", async ({ page }) => {
        await page.emulateMedia({ colorScheme });
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto("/");
        const closedResults = await new AxeBuilder({ page })
            .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
            .analyze();
        expect(closedResults.violations.map((v) => [v.id, v.nodes.map((x) => x.target)])).toEqual(
            [],
        );
        await page.locator("#menu").click();
        await expect(page.locator("#menu")).toHaveAttribute("aria-expanded", "true");
        await expect(page.locator("nav")).toBeVisible();
        const openResults = await new AxeBuilder({ page })
            .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
            .analyze();
        expect(openResults.violations.map((v) => [v.id, v.nodes.map((x) => x.target)])).toEqual([]);
    });
}
