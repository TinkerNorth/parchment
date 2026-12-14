import { expect, test } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";
import { trackLabel } from "../src/lib/paths.mjs";

test("stable search shows both tracks, leads to active-track carousel and makes the Android edge-stretch notice accessible", async ({
    page,
}) => {
    await page.goto("/");
    await page.keyboard.press("/");
    const input = page.locator("#search");
    await expect(input).toBeFocused();

    for (const query of ["iOS", "iPhone", "iOS_style"]) {
        await input.fill(query);
        await expect(page.locator("#search-status")).toContainText(
            "1 stable result · 1 preview result",
        );
        await expect(page.locator("#search-status")).toContainText("Parchment runs on Android");
        const note = page.locator("#search-note");
        await expect(note).toBeVisible();
        await expect(note).toHaveAttribute("role", "note");
        await expect(note).toContainText("Android’s native edge response");
        const hits = page.locator("#hits a");
        await expect(hits).toHaveCount(2);
        await expect(hits.nth(0)).toHaveAttribute("href", "/#demo-stretch");
        await expect(hits.nth(0)).toHaveAttribute("aria-describedby", "search-note");
        await expect(hits.nth(1)).toHaveAttribute("href", "/next/#demo-stretch");
        await expect(hits.nth(1)).toHaveAttribute("aria-describedby", "search-note");
    }

    await input.fill("os");
    await expect(page.locator("#search-note")).toHaveCount(0);
    await expect(page.locator('#hits a[href="/#demo-stretch"]')).toHaveCount(0);
    await expect(page.locator('#hits a[href="/next/#demo-stretch"]')).toHaveCount(0);

    await input.fill("publishToMavenLocal");
    await expect(page.locator("#hits h2")).toHaveText(["Only available in " + trackLabel(true)]);
    await expect(page.locator("#hits a").first()).toHaveAttribute("href", "/next/guides/start/");

    await input.fill("carousel");
    await expect(page.locator("#search-note")).toHaveCount(0);
    await expect(page.locator("#hits h2")).toHaveText([/Stable/, trackLabel(true)]);
    await expect(page.locator("#hits a").first()).toHaveAttribute("href", "/#demo-carousel");
    await expect(page.locator('#hits a[href="/guides/masked-photo-carousels/"]')).toHaveCount(1);
    await input.press("Enter");
    await expect(page).toHaveURL(/\/#demo-carousel$/);
    await expect(page.getByRole("tab", { name: "Carousel" })).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await expect(page.locator("#film")).toBeInViewport();
});

test("GIF search prefers the active track on both tracks and supports keyboard expansion", async ({
    page,
}) => {
    await page.goto("/");
    await page.locator("#find").click();
    const stableInput = page.locator("#search");
    await stableInput.fill("GIF");
    await expect(page.locator("#search-status")).toHaveText(
        "10 stable results · 10 preview results",
    );
    await expect(page.locator("#hits h2")).toHaveText([/Stable/, trackLabel(true)]);

    await page.goto("/next/");
    await page.locator("#find").click();
    const input = page.locator("#search");
    await input.fill("GIF");
    await expect(page.locator("#search-status")).toHaveText(
        "10 preview results · 10 stable results",
    );
    const preview = page.getByRole("region", { name: trackLabel(true) });
    const more = preview.getByRole("button", { name: /Show 4 more/ });
    await more.press("Enter");
    await expect(preview.getByRole("link")).toHaveCount(10);
    await expect(preview.getByRole("link").nth(6)).toBeFocused();

    await input.fill("layers");
    await input.press("ArrowDown");
    await expect(page.locator("#hits a").first()).toBeFocused();
    await page.keyboard.press("ArrowUp");
    await expect(input).toBeFocused();
    await input.press("Enter");
    await expect(page.locator("#finder")).not.toBeVisible();
    await expect(page).toHaveURL(/\/next\/#demo-parallax$/);
    await expect(page.getByRole("tab", { name: "Layers" })).toHaveAttribute(
        "aria-selected",
        "true",
    );
    await expect(page.locator("#film")).toBeInViewport();
    await page.goBack();
    await expect(page).toHaveURL(/\/next\/$/);
});

test("shared support queries never show a stable-only banner on either track", async ({ page }) => {
    for (const route of ["/", "/next/"]) {
        await page.goto(route);
        await page.locator("#find").click();
        const input = page.locator("#search");

        for (const query of ["donate", "sponsor"]) {
            await input.fill(query);
            await expect(page.locator("#hits h2")).toHaveText(["All versions"]);
            await expect(page.locator("#hits")).not.toContainText("Only available in");
            await expect(page.locator("#hits a")).toHaveCount(1);
            await expect(page.locator("#hits a").first()).toHaveAttribute("href", "/donate/");
        }

        await input.fill("support");
        await expect(page.locator("#hits h2").first()).toHaveText("All versions");
        await expect(page.locator("#hits")).not.toContainText("Only available in");
        await expect(page.locator("#hits a").first()).toHaveAttribute("href", "/donate/");
    }

    await page.locator("#search").fill("donate");
    await expect(page.locator("#hits a").first()).toHaveAttribute("href", "/donate/");
    await page.locator("#hits a").first().click();
    await expect(page).toHaveURL(/\/donate\/$/);
});

test("ArrowUp and ArrowDown from the dialog Close button land on the last item and search input", async ({
    page,
}) => {
    await page.goto("/next/");
    await page.locator("#find").click();
    const input = page.locator("#search");
    const close = page.locator("#finder form button");

    await input.fill("carousel");
    const controls = page.locator("#hits a, #hits button");
    await expect(controls.nth(2)).toBeVisible();

    await close.focus();
    await expect(close).toBeFocused();
    await page.keyboard.press("ArrowUp");
    await expect(controls.last()).toBeFocused();

    await close.focus();
    await expect(close).toBeFocused();
    await page.keyboard.press("ArrowDown");
    await expect(input).toBeFocused();

    await input.fill("GIF");
    const gifControls = page.locator("#hits a, #hits button");
    await expect(page.locator("#hits button").last()).toBeVisible();
    await close.focus();
    await page.keyboard.press("ArrowUp");
    await expect(gifControls.last()).toBeFocused();

    await input.fill("zzzznotfound");
    await expect(page.locator("#search-status")).toHaveText("No matches. Try another keyword.");
    await expect(page.locator("#hits a, #hits button")).toHaveCount(0);
    await input.press("Enter");
    await expect(page.locator("#finder")).toBeVisible();
    await close.focus();
    await page.keyboard.press("ArrowUp");
    await expect(input).toBeFocused();
    await close.focus();
    await page.keyboard.press("ArrowDown");
    await expect(input).toBeFocused();
});

test("rapid open, Escape and reopen deduplicates in-flight search index fetches and allows retry after failure", async ({
    page,
}) => {
    let requests = 0;
    let releaseFirst;
    const firstPending = new Promise((resolve) => {
        releaseFirst = resolve;
    });
    await page.route("**/search.json", async (route) => {
        requests += 1;
        if (requests === 1) await firstPending;
        await route.continue();
    });

    await page.goto("/");
    await page.locator("#find").click();
    await expect(page.locator("#search-status")).toHaveText("Loading the search index…");
    await page.keyboard.press("Escape");
    await expect(page.locator("#finder")).not.toBeVisible();
    await page.locator("#find").click();
    await expect(page.locator("#finder")).toBeVisible();
    await page.locator("#search").fill("carousel");
    releaseFirst();

    await expect(page.locator("#hits a").first()).toHaveAttribute("href", "/#demo-carousel");
    expect(requests).toBe(1);
});

test("failed search index fetch shows an error and retries cleanly on reopen", async ({ page }) => {
    let requests = 0;
    await page.route("**/search.json", async (route) => {
        requests += 1;
        if (requests === 1) {
            await route.fulfill({ status: 503, body: "unavailable" });
            return;
        }
        await route.continue();
    });

    await page.goto("/");
    await page.locator("#find").click();
    await expect(page.locator("#search-status")).toHaveText(
        "Search is unavailable. Browse the guides or try again.",
    );
    await page.keyboard.press("Escape");
    await expect(page.locator("#finder")).not.toBeVisible();
    await page.locator("#find").click();
    await expect(page.locator("#hits a").first()).toBeVisible();
    expect(requests).toBe(2);
});

test("overload links stay readable on a phone and target the selected declaration", async ({
    page,
}) => {
    await page.setViewportSize({ width: 320, height: 680 });
    await page.goto("/next/api/AbstractAdapterView/");
    await page.locator("#find").click();
    const input = page.locator("#search");
    await input.fill("AbstractAdapterView.smoothScrollToPosition");
    const section = page.getByRole("region", { name: trackLabel(true) });
    const overloads = section.getByRole("link", { name: /smoothScrollToPosition\(/ });
    await expect(overloads.first()).toContainText("smoothScrollToPosition(int)");
    const target = overloads.nth(1);
    await expect(target).toContainText("smoothScrollToPosition(int, ScrollCompletion)");
    await expect(target).toContainText("AbstractAdapterView");
    expect(
        await page.locator("#hits").evaluate((list) => list.scrollWidth <= list.clientWidth),
    ).toBe(true);
    await target.click();
    await expect(page.locator("#finder")).not.toBeVisible();
    await expect(page).toHaveURL(/#member-smoothScrollToPosition-int-ScrollCompletion$/);
    await expect(page.locator(".members :target code")).toBeInViewport();
    await expect(page.locator(".members :target code")).toHaveText(
        "public boolean smoothScrollToPosition(int, ScrollCompletion)",
    );
    const permalink = page.locator(".members :target > div > a");
    expect(await permalink.getAttribute("href")).toEqual(new URL(page.url()).hash);
});

test("old numbered fragments resolve to a link that names the declaration", async ({ page }) => {
    await page.goto("/api/ListView/#member-0");
    const firstSection = page.locator(".members section").first();
    const secondSection = page.locator(".members section").nth(1);
    const firstLink = page.locator(".members :target a");
    await expect(firstLink).toBeInViewport();
    await expect(firstLink).toHaveText("public ListView(Context)");
    const legacyBg = await firstSection.evaluate((el) => getComputedStyle(el).backgroundColor);
    const untargetedBg = await secondSection.evaluate((el) => getComputedStyle(el).backgroundColor);
    expect(legacyBg).not.toBe(untargetedBg);

    await firstLink.click();
    await expect(page).toHaveURL(/#member-ListView-Context$/);
    await expect(page.locator(".members :target code")).toHaveText("public ListView(Context)");
    const canonicalBg = await firstSection.evaluate((el) => getComputedStyle(el).backgroundColor);
    expect(legacyBg).toBe(canonicalBg);

    await page.goto("/api/ListView/#member-1");
    const secondLink = page.locator(".members :target a");
    await expect(secondLink).toBeInViewport();
    await expect(secondLink).toHaveText("public ListView(Context, AttributeSet)");
    await secondLink.click();
    await expect(page).toHaveURL(/#member-ListView-Context-AttributeSet$/);
    await expect(page.locator(".members :target code")).toHaveText(
        "public ListView(Context, AttributeSet)",
    );
});

test("XML attribute search highlights the canonical target and finds reachable contracts", async ({
    page,
}) => {
    await page.goto("/");
    await page.locator("#find").click();
    const input = page.locator("#search");

    await input.fill("app:parchment_snapPosition");
    const snapHit = page.locator("#hits a").first();
    await expect(snapHit).toHaveAttribute("href", "/api/ListView/#attr-parchment_snapPosition");
    await expect(snapHit).toContainText("XML");
    await snapHit.click();
    await expect(page.locator("#finder")).not.toBeVisible();
    await expect(page).toHaveURL(/\/api\/ListView\/#attr-parchment_snapPosition$/);
    const target = page.locator(".members :target");
    await expect(target).toContainText("onScreen");
    await expect(target.locator("> div > a")).toBeInViewport();
    const targetBg = await target.evaluate((el) => getComputedStyle(el).backgroundColor);
    const untargetedBg = await page
        .locator("#attr-parchment_orientation")
        .evaluate((el) => getComputedStyle(el).backgroundColor);
    expect(targetBg).not.toBe(untargetedBg);

    for (const [query, expectedHref] of [
        ["NestedFlingConnection", "/api/NestedFlingConnection/"],
        ["ParallaxOptions.Curve", "/api/ParallaxOptions.Curve/"],
        ["MasonryItemAspectRatios", "/api/MasonryItemAspectRatios/"],
    ]) {
        await page.locator("#find").click();
        await input.fill(query);
        const hit = page.locator("#hits a").first();
        await expect(hit).toHaveAttribute("href", expectedHref);
        await hit.click();
        await expect(page).toHaveURL(new RegExp(expectedHref.replace(/\./g, "\\.") + "$"));
    }
});

test("a wrapped version heading stays clear of keyboard focus on narrow screens", async ({
    page,
}) => {
    await page.setViewportSize({ width: 320, height: 680 });
    await page.route("**/search.json", async (route) => {
        const response = await route.fetch();
        const data = await response.json();
        data.push(
            {
                version: "next",
                path: "next/api/PreviewOnlyDeck/",
                kind: "API reference",
                title: "PreviewOnlyDeck",
                group: "API reference",
                terms: "PreviewOnlyDeck synthetic preview class for wrapped heading clearance",
            },
            ...Array.from({ length: 5 }, (_, i) => ({
                version: "next",
                path: `next/api/PreviewOnlyDeck/#member-step${i}`,
                kind: "Member",
                title: `step${i}()`,
                group: "PreviewOnlyDeck",
                terms: `PreviewOnlyDeck step${i} preview member`,
            })),
        );
        await route.fulfill({
            status: 200,
            contentType: "application/json",
            body: JSON.stringify(data),
        });
    });
    await page.goto("/");
    await page.locator("#find").click();
    await page.locator("#search").fill("PreviewOnlyDeck");
    const heading = page.locator("#hits h2");
    await expect(heading).toHaveText("Only available in " + trackLabel(true));
    const hits = page.locator("#hits a");
    for (let index = 0; index < 5; index++) await page.keyboard.press("ArrowDown");
    for (let index = 3; index >= 0; index--) {
        await page.keyboard.press("ArrowUp");
        await expect(hits.nth(index)).toBeFocused();
        await expect
            .poll(async () => {
                const rect = await heading.boundingBox();
                return (await hits.nth(index).boundingBox()).y - rect.y - rect.height;
            })
            .toBeGreaterThanOrEqual(-1);
    }
});

for (const colorScheme of ["light", "dark"]) {
    test(
        colorScheme + " open search dialog meets WCAG 2.1 AA across grouped and notice states",
        async ({ page }) => {
            await page.emulateMedia({ colorScheme });
            await page.goto("/");
            await page.locator("#find").click();
            const input = page.locator("#search");

            for (const [query, href] of [
                ["carousel", "/#demo-carousel"],
                ["iOS", "/#demo-stretch"],
                ["publishToMavenLocal", "/next/guides/start/"],
                ["donate", "/donate/"],
            ]) {
                await input.fill(query);
                await expect(page.locator("#hits a").first()).toHaveAttribute("href", href);
                const scan = await new AxeBuilder({ page })
                    .include("#finder")
                    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
                    .analyze();
                expect(
                    scan.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
                    `${colorScheme} / ${query}`,
                ).toEqual([]);
            }
        },
    );
}
