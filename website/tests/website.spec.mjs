import { expect, test } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";

test("primary paths install the published artifacts directly into an app", async ({ page }) => {
    await page.goto("/");
    await page.getByRole("link", { name: "Set up your app" }).click();
    await expect(page).toHaveURL(/guides\/start\/$/);
    await expect(page.locator(".prose")).toContainText("mobi.parchment:parchment:2.4.0");
    await page.locator(".brand").click();
    await page.getByRole("link", { name: "Use RecyclerView", exact: true }).click();
    await expect(page.locator(".prose")).toContainText(
        "mobi.parchment:parchment-recyclerview:2.4.0",
    );
    await page.getByRole("link", { name: "Support", exact: true }).click();
    await expect(page.locator(".funding a")).toHaveCount(3);
});

test("search separates published types from source changes", async ({ page }) => {
    await page.goto("/api/GridView/");
    await expect(page.locator(".members")).not.toContainText("setMinLaneSize");
    await page.locator("#find").click();
    await page.locator("#search").fill("setMinLaneSize");
    await expect(page.locator("#hits")).toContainText("Only available in Next");
    await page.keyboard.press("Enter");
    await expect(page).toHaveURL(/next\/api\/GridView\/$/);
    await expect(page.locator(".members")).toContainText("setMinLaneSize");
    await page.locator(".version summary").click();
    await page.locator(".version a").click();
    await expect(page).toHaveURL(/^http:\/\/[^/]+\/api\/GridView\/$/);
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
    await expect(page.locator("#scene img").first()).toHaveAttribute("src", "/assets/arch.webp");
    await page.goto("/next/guides/adaptive/");
    await page.locator('[data-width="415"]').click();
    await expect(page.locator("#count")).toHaveText("2 columns");
    await page.locator("#width").focus();
    await page.keyboard.press("ArrowRight");
    await expect(page.locator("#count")).toHaveText("3 columns");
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
test("guides, code and support routes also work without scripts", async ({ browser }) => {
    const page = await browser.newPage({ javaScriptEnabled: false });
    await page.goto("http://127.0.0.1:4391/");
    await page.locator(".primary").click();
    await expect(page.locator("h1")).toHaveText("Build your first list");
    await expect(page.locator("code").first()).toBeVisible();
    await page.close();
});
for (const width of [320, 390, 768, 910, 1040, 1380]) {
    test("no page overflow at " + width + "px", async ({ page }) => {
        await page.setViewportSize({ width, height: 860 });
        for (const route of [
            "/",
            "/guides/start/",
            "/guides/bridge/",
            "/samples/",
            "/api/GridView/",
            "/donate/",
            "/next/guides/adaptive/",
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
    "/guides/start/",
    "/guides/bridge/",
    "/samples/",
    "/api/GridView/",
    "/donate/",
    "/next/guides/adaptive/",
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
            ["changelog", "releases/"],
        ]) {
            await page.locator("#search").fill(term);
            await expect(page.locator("#hits a").first()).toHaveAttribute("href", prefix + path);
        }
    }
});

test("copy puts only the Gradle block on the clipboard and announces success", async ({
    page,
    context,
}) => {
    await context.grantPermissions(["clipboard-read", "clipboard-write"]);
    await page.goto("/");
    await page.locator(".paths .copy").click();
    await expect(page.getByRole("status")).toHaveText("Code copied");
    const text = await page.evaluate(() => navigator.clipboard.readText());
    expect(text).toBe(await page.locator(".paths pre").textContent());
    expect(text).toContain("mobi.parchment:parchment:2.4.0");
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
