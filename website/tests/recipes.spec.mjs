import { expect, test } from "@playwright/test";
import { AxeBuilder } from "@axe-core/playwright";
import { coreArtifact, stable } from "../src/lib/paths.mjs";

test("a preview reader can reach the self-contained Next grid guide and horizontal mosaic recipe", async ({
    page,
}) => {
    await page.goto("/next/#motion");
    await page.getByRole("tab", { name: "Mosaic" }).click();
    await page.getByRole("tabpanel").getByText("Read the guide").click();
    await expect(page).toHaveURL(/\/next\/guides\/grid\/$/);
    await expect(page.locator("article")).toContainText("addGridPatternGroupDefinition");
    await expect(page.locator("article")).toContainText("parchment_minLaneSize");

    await page.goto("/next/#motion");
    await page.getByRole("tab", { name: "Loop" }).click();
    await page.getByRole("tabpanel").getByText("Read the guide").click();
    await expect(page).toHaveURL(/\/next\/guides\/snapping\/$/);
    await expect(page.locator("article")).toContainText("parchment_alignCircularItems");

    await page.goto("/next/samples/pattern-grid/");
    await page.getByText("Build this effect", { exact: true }).first().click();
    await expect(page).toHaveURL(/#build$/);
    const java = page.locator(".recipe details").filter({ hasText: "MosaicJavaActivity.java" });
    await java.locator("summary").click();
    await expect(java.locator("code")).toContainText("GridPatternItemDefinition(1, 0, 1, 1)");
});

test("a narrow screen keeps prerequisites, API links, and complete activities accessible and copyable", async ({
    page,
}) => {
    await page.addInitScript(() =>
        Object.defineProperty(navigator, "clipboard", { value: undefined }),
    );
    await page.setViewportSize({ width: 320, height: 640 });
    await page.goto("/samples/tide-pool-descent/#build");
    const recipe = page.locator(".recipe");
    await expect(recipe).toContainText("minSdk 21");
    await expect(recipe).toContainText("compileSdk 37");
    await expect(recipe).toContainText(coreArtifact + ":" + stable);
    await expect(recipe.getByRole("link", { name: "Install Parchment" })).toHaveAttribute(
        "href",
        "/guides/start/",
    );
    await expect(recipe.getByRole("link", { name: "ParallaxView" })).toHaveAttribute(
        "href",
        "/api/ParallaxView/",
    );
    const activity = recipe.locator("details").filter({ hasText: "DepthActivity.kt" });
    await activity.locator("summary").press("Enter");
    await expect(activity.locator("pre")).toBeVisible();
    await activity.locator(".copy").click();
    expect(await page.evaluate(() => getSelection().toString())).toBe(
        await activity.locator("code").textContent(),
    );
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
        320,
    );
    for (const colorScheme of ["light", "dark"]) {
        await page.emulateMedia({ colorScheme });
        const report = await new AxeBuilder({ page })
            .include(".recipe")
            .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
            .analyze();
        expect(
            report.violations.map((v) => [v.id, v.nodes.map((x) => x.target)]),
            colorScheme,
        ).toEqual([]);
    }
});
