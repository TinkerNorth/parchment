import { expect, test } from "@playwright/test";

test("the published parallax builder leads to all eight option enums without scripting", async ({
    browser,
    baseURL,
}) => {
    const page = await browser.newPage({ baseURL, javaScriptEnabled: false });
    await page.goto("/api/ParallaxOptions/");
    await page.locator(".article").getByRole("link", { name: "ParallaxOptions.Builder" }).click();
    await expect(page).toHaveURL(/\/api\/ParallaxOptions\.Builder\/$/);
    for (const type of [
        "Presentation",
        "Alignment",
        "Edges",
        "Gravity",
        "Fallback",
        "Seam",
        "Interior",
        "Curve",
    ]) {
        await expect(
            page
                .locator(".member-types")
                .getByRole("link", { name: "ParallaxOptions." + type, exact: true }),
        ).toHaveAttribute("href", "/api/ParallaxOptions." + type + "/");
    }
    await page.locator(".member-types a").filter({ hasText: "ParallaxOptions.Curve" }).click();
    await expect(page).toHaveURL(/\/api\/ParallaxOptions\.Curve\/$/);
    await expect(page.locator(".members")).toContainText("SMOOTHSTEP");
    await page.getByRole("link", { name: "Open the guide" }).click();
    await expect(page).toHaveURL(/\/guides\/paired-parallax\/$/);
    await page.close();
});

test("XML search opens the declaring host on the active track with target highlight", async ({
    page,
}) => {
    await page.setViewportSize({ width: 320, height: 680 });
    for (const [prefix, trackWord] of [
        ["/", "Stable"],
        ["/next/", "Next"],
    ]) {
        await page.goto(prefix + "api/ListView/");
        await page.locator("#find").click();
        await page.locator("#search").fill("app:parchment_minLaneSize");
        const hit = page.locator("#hits a").first();
        await expect(hit).toHaveAttribute(
            "href",
            prefix + "api/GridView/#attr-parchment_minLaneSize",
        );
        await expect(hit).toContainText("XML");
        await expect(hit).toContainText(trackWord);
        await hit.click();
        await expect(page).toHaveURL(
            new RegExp(prefix + "api/GridView/#attr-parchment_minLaneSize$"),
        );
        const target = page.locator(":target");
        await expect(target).toContainText("positive minimum lane dimension");
        await expect(target.locator("> div > a")).toBeInViewport();
        const targetBg = await target.evaluate((el) => getComputedStyle(el).backgroundColor);
        const siblingBg = await page
            .locator("#attr-parchment_gravity")
            .evaluate((el) => getComputedStyle(el).backgroundColor);
        expect(targetBg).not.toBe(siblingBg);
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
            true,
        );
        await page.getByRole("link", { name: "See examples by layout" }).click();
        await expect(page).toHaveURL(new RegExp(prefix + "guides/xml-attributes/$"));
    }
});

test("the nested fling declaration and parent callbacks link to their matching guide", async ({
    page,
}) => {
    for (const [prefix, hash] of [
        ["/", "#share-a-fling-with-a-scrolling-parent"],
        ["/next/", "#using-an-androidx-parent-with-a-parchment-child"],
    ]) {
        await page.goto(prefix + "api/AbstractAdapterView/");
        const connection = page.locator("#member-setNestedFlingConnection-NestedFlingConnection");
        await connection.getByRole("link", { name: "NestedFlingConnection", exact: true }).click();
        await expect(page.locator(".members")).toContainText("preScroll(int)");
        await expect(page.locator(".members")).toContainText("scroll(int, int)");
        await page.getByRole("link", { name: "Open the guide" }).click();
        await expect(page).toHaveURL(new RegExp(prefix + "guides/bridge/" + hash + "$"));
        await expect(page.locator(".prose")).toContainText("AndroidXNestedFling.install");
    }
});

test("MasonryGridView shows shared XML attributes linking to canonical declaring owners on both tracks", async ({
    page,
}) => {
    for (const prefix of ["/", "/next/"]) {
        await page.goto(prefix + "api/MasonryGridView/");
        await expect(
            page.locator(".article").getByRole("heading", { name: "Shared XML attributes" }),
        ).toBeVisible();
        const spacing = page
            .locator(".article")
            .getByRole("link", { name: "app:parchment_cellSpacing", exact: true });
        const lanes = page
            .locator(".article")
            .getByRole("link", { name: "app:parchment_numberOfViewsPerCell", exact: true });
        await expect(spacing).toHaveAttribute(
            "href",
            prefix + "api/ListView/#attr-parchment_cellSpacing",
        );
        await expect(lanes).toHaveAttribute(
            "href",
            prefix + "api/GridView/#attr-parchment_numberOfViewsPerCell",
        );
        await lanes.click();
        await expect(page).toHaveURL(
            new RegExp(prefix + "api/GridView/#attr-parchment_numberOfViewsPerCell$"),
        );
        await expect(page.locator(":target")).toContainText("number of columns");
        await expect(page.locator(":target > div > a")).toBeInViewport();
    }
});

test("AsyncListAdapter, SectionAdapter, and MasonryItemAspectRatios render dynamic Inherited API sections on both tracks", async ({
    page,
}) => {
    for (const prefix of ["/", "/next/"]) {
        await page.goto(prefix + "api/AsyncListAdapter/");
        await expect(
            page.locator(".article").getByRole("heading", { name: "Inherited API" }),
        ).toBeVisible();
        await expect(
            page.locator(".article").getByRole("link", { name: "IncrementalAdapter", exact: true }),
        ).toHaveAttribute("href", prefix + "api/IncrementalAdapter/");
        await expect(
            page.locator(".article").getByRole("link", { name: "StableIdLookup", exact: true }),
        ).toHaveAttribute("href", prefix + "api/StableIdLookup/");

        await page.goto(prefix + "api/SectionAdapter/");
        await expect(
            page.locator(".article").getByRole("heading", { name: "Inherited API" }),
        ).toBeVisible();
        for (const parent of [
            "IncrementalAdapter",
            "StableIdLookup",
            "FixedItemExtentProvider",
            "ItemExtentProvider",
        ]) {
            await expect(
                page.locator(".article").getByRole("link", { name: parent, exact: true }),
            ).toHaveAttribute("href", prefix + "api/" + parent + "/");
        }

        await page.goto(prefix + "api/MasonryItemAspectRatios/");
        await expect(
            page.locator(".article").getByRole("heading", { name: "Inherited API" }),
        ).toBeVisible();
        await expect(
            page.locator(".article").getByRole("link", { name: "ItemAspectRatios", exact: true }),
        ).toHaveAttribute("href", prefix + "api/ItemAspectRatios/");
        const inheritedMethod = page
            .locator(".member-types a")
            .filter({ hasText: "getItemAspectRatio(int)" });
        await expect(inheritedMethod).toHaveAttribute(
            "href",
            prefix + "api/ItemAspectRatios/#member-getItemAspectRatio-int",
        );
        await inheritedMethod.click();
        await expect(page).toHaveURL(
            new RegExp(prefix + "api/ItemAspectRatios/#member-getItemAspectRatio-int$"),
        );
        await expect(page.locator(":target")).toContainText("width-to-height ratio");
    }
});

test("Promoted 3.1.0 ADPF, WorkloadHintSink, and BlurEffects API pages render cleanly on both tracks", async ({
    page,
}) => {
    for (const prefix of ["/", "/next/"]) {
        await page.goto(prefix + "api/AdpfWorkloadHintSink/");
        await expect(
            page.getByRole("heading", { level: 1, name: "AdpfWorkloadHintSink" }),
        ).toBeVisible();
        await expect(
            page.locator(".article").getByRole("heading", { name: "Inherited API" }),
        ).toBeVisible();
        const supertypeLink = page
            .locator(".article")
            .getByRole("link", { name: "WorkloadHintSink", exact: true })
            .first();
        await expect(supertypeLink).toHaveAttribute("href", prefix + "api/WorkloadHintSink/");
        await supertypeLink.click();
        await expect(page).toHaveURL(new RegExp(prefix + "api/WorkloadHintSink/$"));
        await expect(page.locator(".members")).toContainText("notifyWorkloadIncrease");

        await page.goto(prefix + "api/BlurEffects/");
        await expect(page.getByRole("heading", { level: 1, name: "BlurEffects" })).toBeVisible();
        await expect(page.locator(".members")).toContainText("DEFAULT_DOWNSAMPLE_SCALE");
        await page.getByRole("link", { name: "Open the guide" }).click();
        await expect(page).toHaveURL(new RegExp(prefix + "guides/masked-photo-carousels/$"));
    }
});
