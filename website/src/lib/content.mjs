import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import MarkdownIt from "markdown-it";
import { guideForType } from "./api.mjs";
import {
    extractAdaptiveSection,
    extractChangelogSection,
    extractComposeShelf,
    fallbackGuideDescriptions,
    guideDescriptions,
    guideGroups as groups,
    headingKey as heading,
    proseFrom,
    rewriteNextBridge,
    textOf,
    trimDescription,
} from "./guides.mjs";
import { demos, motionGuide } from "./motion.mjs";
import { repo, stable, releaseRef, nextRef, slug, to, trackName } from "./paths.mjs";
import { renderTutorial, stableTutorials } from "./tutorials.mjs";

const read = (name) => readFileSync("src/" + name, "utf8");
const types = JSON.parse(read("data/api.json"));
const memberAliases = JSON.parse(read("data/member-aliases.json"));
const examples = JSON.parse(read("data/samples.json"));
const source = (ref, file) => execFileSync("git", ["show", ref + ":" + file], { encoding: "utf8" });
const md = new MarkdownIt({ html: false });
const carouselScreen = "/screens/compose-carousel-focus.png";
const masonryScreen = "/screens/compose-masonry.png";
const galleryScreens = new Map([
    [carouselScreen, [904, 1400]],
    [masonryScreen, [904, 1400]],
    ["/screens/spatial-3d.png", [1080, 2400]],
    ["/screens/card-deck.png", [1080, 2400]],
    ["/screens/compose-showcase-3d.png", [1080, 2400]],
    ["/screens/compose-showcase-carousel.png", [1080, 2400]],
    ["/screens/compose-showcase-deck.png", [1080, 2400]],
    ["/screens/tv-browse-views.png", [1920, 1080]],
    ["/screens/tv-spatial-3d.png", [1920, 1080]],
    ["/screens/tv-card-deck.png", [1920, 1080]],
    ["/screens/tv-browse-compose.png", [1920, 1080]],
    ["/screens/tv-browse-compose-carousel.png", [1920, 1080]],
]);
const escape = md.utils.escapeHtml;
const code = (language, example) =>
    `<div class="block"><div><span>${escape(language || "Code")}</span><button type="button" class="copy" hidden>Copy</button></div><pre tabindex="0"><code>${escape(example.trimEnd())}</code></pre></div>`;
md.renderer.rules.fence = (tokens, i) => code(tokens[i].info, tokens[i].content);
md.renderer.rules.table_open = () => '<div class="tablewrap" tabindex="0"><table>';
md.renderer.rules.table_close = () => "</table></div>";
const documentGuides = new Map([
    ["docs/ADAPTER_UPDATES.md", "update-data"],
    ["recyclerview/README.md", "bridge"],
    ["examples/compose/README.md", "compose"],
    ["docs/TESTING.md", "testing"],
]);
const nextDocumentGuides = new Map([
    ["compose-native/README.md", "compose-native"],
    ["coroutines/README.md", "coroutines"],
]);
const gitTypes = new Map();
function gitType(ref, path) {
    const clean = path.replace(/\/$/, "");
    const key = ref + ":" + clean;
    if (!gitTypes.has(key)) {
        gitTypes.set(
            key,
            execFileSync("git", ["cat-file", "-t", key], {
                encoding: "utf8",
                stdio: ["ignore", "pipe", "pipe"],
            }).trim(),
        );
    }
    return gitTypes.get(key);
}
export function guideLink(url, file, ref) {
    if (url.startsWith("/")) return to(url);
    if (url.startsWith("#") && !file) return url;
    const rootUrl = new URL(repo + "/blob/" + ref + "/");
    const target = new URL(url, new URL(file, rootUrl));
    if (target.origin !== rootUrl.origin || !target.pathname.startsWith(rootUrl.pathname))
        return target.href;
    const path = decodeURIComponent(target.pathname.slice(rootUrl.pathname.length));
    const anchor = target.hash.slice(1);
    const prefix = ref === stable ? "" : "next/";
    if (path === "docs/USAGE.md") return to(prefix + "guides/" + (anchor ? anchor + "/" : ""));
    const topic =
        documentGuides.get(path) || (ref !== stable ? nextDocumentGuides.get(path) : undefined);
    if (
        anchor &&
        (topic === "compose" ||
            topic === "compose-native" ||
            topic === "coroutines" ||
            path === "compose/README.md" ||
            path === "checks/mosaic-trial/README.md")
    ) {
        const headings = [...source(ref, path).matchAll(/^#{1,6} (.+)$/gm)];
        if (headings.filter(([, name]) => slug(textOf(name)) === anchor).length !== 1) {
            throw Error("Expected one README section for #" + anchor + " in " + path);
        }
    }
    if (topic && !(anchor && topic === "compose")) {
        return to(prefix + "guides/" + topic + "/" + (anchor ? "#" + anchor : ""));
    }
    if (path === "CHANGELOG.md") return to(prefix + "releases/");
    if (path.endsWith("/README.md")) {
        const dir = path.slice(0, -"/README.md".length);
        if (
            dir &&
            !dir.endsWith("/") &&
            gitType(ref, path) === "blob" &&
            gitType(ref, dir) === "tree"
        ) {
            return repo + "/tree/" + ref + "/" + dir + (anchor ? "#" + anchor : "");
        }
    }
    if (gitType(ref, path) === "tree") return repo + "/tree/" + ref + "/" + path.replace(/\/$/, "");
    return target.href;
}
function render(raw, file, ref) {
    const parsed = md.parse(raw, {});
    const seen = new Set();
    const outline = [];
    parsed.forEach((token, i) => {
        if (token.type === "heading_open") {
            const name = textOf(parsed[i + 1].content);
            const key = slug(name);
            let id = key;
            for (let n = 2; seen.has(id); n++) id = key + "-" + n;
            token.attrSet("id", id);
            if (token.tag === "h2") outline.push({ name, id });
            seen.add(id);
        }
        for (const child of token.children || []) {
            const screenDims =
                child.type === "image" ? galleryScreens.get(child.attrGet("src")) : null;
            if (screenDims) {
                child.attrSet("src", to(child.attrGet("src")));
                child.attrSet(
                    "class",
                    screenDims[0] > screenDims[1]
                        ? "gallery-screen gallery-screen-tv"
                        : "gallery-screen",
                );
                child.attrSet("width", String(screenDims[0]));
                child.attrSet("height", String(screenDims[1]));
                child.attrSet("loading", "lazy");
                child.attrSet("decoding", "async");
            }
            const url = child.attrGet("href");
            if (
                !url ||
                url.startsWith("https:") ||
                url.startsWith("http:") ||
                url.startsWith("mailto:")
            )
                continue;
            child.attrSet("href", guideLink(url, file, ref));
        }
    });
    return {
        html: md.renderer.render(parsed, md.options, {}),
        snippets: parsed
            .filter((token) => token.type === "fence" || token.type === "code_block")
            .map((token) => ({
                language: token.info.trim(),
                source: token.content.trimEnd(),
            })),
        outline,
        terms: textOf(raw).replace(/\s+/g, " "),
    };
}
const topicNames = {
    xml: "Choose a view in XML",
    java: "Create views from Java",
    sizing: "Control collection size",
    "androidx-foreground": "Pair a RecyclerView foreground",
    "scroll-listener": "Observe scrolling",
    "the-inherited-adapterview-surface": "Inherited AdapterView methods",
    "serving-sample-artwork-over-usb": "Serve artwork over USB",
};
const links = {
    start: ["ListView", "Linear list"],
    grid: ["GridView", "Column grid"],
    bridge: ["PatternLayoutManager", "Pattern grid"],
    adapters: ["AsyncListAdapter", "Linear list"],
    adaptive: ["GridView", "Configure a grid"],
    "paired-parallax": ["ParallaxView", "Headland passage"],
    "masked-photo-carousels": ["MaskedCarouselView", "Coastal carousel"],
    "scrub-to-a-named-chapter": ["SectionScrubber", "Chapter mosaics"],
    "check-multiple-rows": ["AbstractAdapterView", "Print selection"],
    "androidx-foreground": ["RecyclerParallaxView", "Shoreline field log"],
    "justified-photo-rows": ["JustifiedGridView", "Justified prints"],
    "masonry-photo-grids": ["MasonryGridView", "Masonry prints"],
    snapping: ["AbstractAdapterView", "Center snap"],
    paging: ["ListView", "Paging"],
};
const nextLinks = {
    "spatial-3d-motion-and-card-transforms": ["SpatialMotionPolicy", "Spatial 3D gallery"],
    "interactive-card-decks": ["CardDeckTouchController", "Spatial 3D gallery"],
    "crop-parallax-and-depth-backdrops": ["ImageCropParallax", "Headland passage"],
    "foldable-hinges-and-multi-pane-grids": ["FoldHingeBounds", "Print selection"],
    "collapsible-accordion-sections": ["SectionAdapter", "Editorial issue & 1M survey"],
    "collapsing-headers-and-chrome": ["CollapsingChromeTracker", "Editorial issue & 1M survey"],
    "haptic-detents": ["HapticDetentConfig", "Coastal shelves"],
    "pinch-to-zoom-grid-columns": ["GridPinchZoomController", "Print selection"],
    "zero-jump-prepend-anchoring": ["PrependAnchorPolicy", "Coastal dispatches"],
    "active-playback-focus": ["ActivePlaybackFocusController", "Shoreline cinema"],
    "compose-native": ["ItemExtentProvider", "Compose shelves"],
    coroutines: ["ViewportState", "Scroll listener"],
    "spatial-3d": ["CardTransformPresets", "Spatial 3D gallery"],
    "card-deck": ["CardDeckTouchController", "Spatial 3D gallery"],
    "m3-carousel": ["MaskedCarouselView", "Coastal carousel"],
    "android-tv": ["ShelfStateStore", "Coastal shelves"],
    "android-tv-google-tv-and-10-foot-ui": ["ShelfStateStore", "Coastal shelves"],
    "compose-native-start": ["SpatialMotionPolicy", "Compose shelves"],
};
const shots = {
    "Configure a grid": "grid",
    "Design a mosaic": "pinwheel",
    "Adaptive grid": "doc-preview",
    "Coastal carousel": "featured-open_carousel",
    "Chapter mosaics": "featured-open_mosaic",
    "Headland passage": "featured-open_atlas",
    "Motion and edges": "motion",
    "Archive prints": "archive-removed",
    "Print selection": "range",
    "Coastal dispatches": "feed",
    "Row recycling": "recycling",
    "Survey index": "survey-far",
    Paging: "paging-preview",
    "Spatial 3D gallery": "spatial-3d",
    "Editorial issue & 1M survey": "editorial-1m",
    "Shoreline cinema": "shoreline-cinema",
};
const nextShots = {
    "Coastal shelves": "tv-browse-views",
};
const guideFor = {
    "Linear list": "start",
    "Column grid": "grid",
    "Configure a grid": "adaptive",
    "Design a mosaic": "grid",
    "Adaptive grid": "adaptive",
    "Featured prints": "xml-attributes#per-item-spans",
    "Masonry prints": "masonry-photo-grids",
    "Justified prints": "justified-photo-rows",
    Dividers: "dividers",
    "Custom setup": "exploring-the-sample-app",
    "Tidal atlas": "paired-parallax",
    "Paired layout": "paired-parallax",
    "Collector’s notes": "paired-parallax",
    "Shoreline field log": "androidx-foreground",
    "Gallery sections": "different-layouts-in-one-collection",
    "Chapter mosaics": "scrub-to-a-named-chapter",
    "Chapter field guide": "give-a-chapter-a-header-footer-and-background",
    "Coastal shelves": "remember-an-independently-scrolling-shelf",
    "Editorial issue & 1M survey": "collapsible-accordion-sections",
    "Spatial 3D gallery": "spatial-3d-motion-and-card-transforms",
    "Shoreline cinema": "active-playback-focus",
    "Configure paging": "paging-through-adapter-cells",
    "Order & direction": "horizontal-reading-direction",
    "Pixel controls": "pixel-movement-and-exact-offsets",
    "Scroll listener": "scroll-listener",
    "Configure selection": "xml-attributes",
    "Live selection": "xml-attributes",
    "Archive prints": "loading-an-empty-result-and-retry#row-gestures",
    "Editable field notes": "update-data#keep-editable-rows-by-field-id",
    "Print selection": "check-multiple-rows",
    "Collection load states": "loading-an-empty-result-and-retry",
    "Coastal dispatches": "update-data#follow-a-message-feed",
    "Row recycling": "row-resources",
    "Survey index": "update-data#combining-adapters",
    "Compose shelves": "compose",
    "Paging and placeholders": "bridge#page-remote-data-with-placeholders",
    "Fragment pages and tabs": "fragment-pages-and-tabs",
    "Espresso actions": "testing",
    "Build and install": "start",
};
const nextGuideFor = {
    "Linear list": "xml",
};
function stableComposeChoices(previewRef) {
    const mosaic = "examples/compose/src/main/java/mobi/parchment/compose/LazyMosaic.kt";
    const available =
        execFileSync("git", ["ls-tree", "--full-tree", "--name-only", previewRef, mosaic], {
            encoding: "utf8",
        }).trim() === mosaic;
    const availability = available
        ? `The pinned ${trackName(true)} checkout also includes this example.`
        : `This example is separate from the release and the pinned ${trackName(true)} checkout.`;
    return `- **Compose interop.** Keep your \`android.widget.Adapter\` and let \`AndroidView\` host the scrolling list. The \`ParchmentShelf\` wrapper below is example code. Parchment ${stable} has no published Compose artifact.
- **Native Compose tiles.** To study the internal mosaic experiment, open \`examples/compose\` on the [repository’s main branch](${repo}). ${availability} A \`LazyColumn\` scrolls groups of tiles. Each visible group measures every tile. Keep edits above the list, keyed by tile ID, so they survive moves between groups.`;
}
const showcaseSources = "showcase/src/main/java/mobi/parchment/showcase";
function showcaseActivity(ref) {
    const build = "examples/compose/showcase/build.gradle.kts";
    const candidates = ["ShowcaseActivity.kt", "ShowcaseActivity.java"];
    const sourcePath = (name) => `examples/compose/${showcaseSources}/${name}`;
    const files = execFileSync(
        "git",
        ["ls-tree", "--full-tree", "--name-only", ref, build, ...candidates.map(sourcePath)],
        { encoding: "utf8" },
    ).split("\n");
    if (!files.includes(build)) return;
    const activities = candidates.filter((name) => files.includes(sourcePath(name)));
    if (activities.length !== 1) throw Error("Expected one ShowcaseActivity at " + ref);
    return activities[0];
}
function previewComposeChoices(ref) {
    const activity = showcaseActivity(ref);
    const showcaseSection = activity
        ? `

## Run the Compose Showcase

Explore the standalone [Compose Showcase](./README.md#run-the-showcase) in [examples/compose/showcase/](./showcase/). [${activity}](./${showcaseSources}/${activity}) is the Nord Coastal Jetpack Compose editorial twin of \`:sample\`, sharing its coastal palette, artwork prints, and typography.

It launches seven offline stages (\`G1–G6\` plus \`Custom Studio\`) covering horizontal shelves, repeating pattern, masonry and justified grids, all five Material 3 carousel presets (horizontal, vertical, circular and auto-play), nested sticky headers and collapsible accordions, 1,000,000-row jumps, paired parallax, active playback focus, all seven 3D spatial presets (\`CoverFlow\`, \`Cylinder\`, \`Cube\`, \`Book Flip\`, \`Accordion\`, \`Helix\`, and \`Card Deck\` with undo and pin actions), and simulated \`Book\`/\`Tabletop\` fold postures. A collapsible live 3-engine switcher compares \`:parchment-compose-native\`, \`:parchment-compose\`, and Compose Foundation side by side.

Building the showcase requires JDK 21, Android SDK platforms 37 and 37.1, and \`adb\` on your path with one device or emulator running API 24 or later. Follow the [pinned ${trackName(true)} checkout](/next/guides/start/#run-the-matching-app) through \`git checkout --detach\`, then run these commands from the repository root.

\`\`\`sh
./gradlew -p examples/compose :showcase:assembleDebug
adb install -r examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk
adb shell am start -W -n mobi.parchment.showcase/.ShowcaseActivity
\`\`\`

For production profiling, build the R8-minified APK with bundled ART baseline and startup profiles using \`./gradlew -p examples/compose :showcase:assembleRelease\`, and verify Compose compiler stability metrics with \`python3 -B scripts/check_compose_metrics.py examples/compose/showcase/build/compose-metrics --include-non-public\`.

The [showcase build](./showcase/build.gradle.kts) compiles against local core, [Parchment Compose](../../compose/README.md), and [Parchment Native Compose](/next/guides/compose-native/). Run [ShowcaseScreensTest.kt](./showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseScreensTest.kt) and [ShowcaseEditorialParityTest.kt](./showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseEditorialParityTest.kt) on a connected device or emulator with \`./gradlew -p examples/compose :showcase:connectedDebugAndroidTest\`.`
        : "";
    return `- **Compose interop.** Keep your \`android.widget.Adapter\` and choose one of [eight AndroidView hosts](../../compose/README.md). Start with the shelf below. The same library covers lists, fixed and pattern grids, masonry, justified rows, a masked carousel and paired parallax.
- **Native Compose.** Explore [Parchment Native Compose](/next/guides/compose-native/) (\`:parchment-compose-native\`) for pure \`LazyLayout\` collections backed by Parchment’s 64-bit scroll engine and 3D spatial solvers. To compare composable children side by side with Android views, [run the internal comparison gallery](./README.md#run-the-gallery) from the development test APK. Choose a layout and switch between Views and Compose to [compare the same prints](./README.md#compare-the-same-prints). Each switch returns to the first print. In a narrow window, find **5 prints** below **Views** and **Compose**. In a short window, scroll the controls to reach the layout picker or hint without moving the prints.
- **Coroutines with Views.** [Collect \`viewportStates\` or wait for a scroll](../../coroutines/README.md) in the [Coroutines guide](/next/guides/coroutines/) without adding Compose. Cancelling \`awaitSmoothScrollToPosition\` stops the wait. An accepted scroll can continue.
- **Paging.** Run the [optional Paging test](../../checks/paging/README.md) to see a placeholder become a clickable row and retry a failed load.
- **Version alignment.** Inspect [parchment-bom](../../bom/build.gradle.kts) for the constraints-only BOM platform aligning published Parchment modules.

## Check the Kotlin libraries

The three Kotlin companion libraries are source projects in the [pinned ${trackName(true)} checkout](/next/guides/start/#run-the-matching-app). Parchment ${stable} has no published Compose artifact. Within the standalone \`examples/compose\` build, use \`implementation(project(":parchment-compose"))\` for an AndroidView host, \`implementation(project(":parchment-compose-native"))\` for pure Compose \`LazyLayout\` collections, or \`implementation(project(":parchment-coroutines"))\` for a View with Flow and suspend functions.

To check the AndroidView Compose and coroutines libraries without a device, use Python 3.11 or later and JDK 21 with \`javap\`. Set \`ANDROID_HOME\` to an SDK with platforms 37.0 and 37.1. Run this command in Bash from the repository root.

\`\`\`sh
python3 -B scripts/verify_compose_consumer.py
\`\`\`

Expect six Android library builds. Each row runs once with Gradle module metadata and once with Maven POMs alone for the staged Parchment libraries.

| Library | Kotlin setup | Compile SDK | Minimum API |
| --- | --- | --- | --- |
| Compose | Compose plugin 2.4.21 | 37.1 | 24 |
| Coroutines | Built into AGP 9.5.3 | 37.0 | 21 |
| Coroutines | Kotlin plugin 2.4.21 | 37.0 | 21 |

With the Android Gradle plugin (AGP) defaults, the [plain Kotlin client](../../coroutines/README.md#compile-a-plain-android-consumer) resolves Kotlin standard library 2.2.10. The other two configurations resolve 2.4.21. Only the [Compose builds](../../compose/README.md#verify-the-private-android-consumer) require Compose UI. For isolated \`:parchment-compose-native\` archive and stability checks, see [Parchment Native Compose](/next/guides/compose-native/#verification-and-compose-stability-metrics).

The script checks the archives, dependencies and compiled calls, then removes the temporary Maven repository. Minimum API comes from each library manifest.${showcaseSection}

## Use an Android carousel in Compose

To keep your Android adapter, open the [development gallery](./README.md#run-the-gallery) and select **Masked carousel** and **Views**. Swipe to open the preview. The window reveals more of the same full-width card. In a right-to-left layout, the next print starts on the left. Choose **Compose** to try the experimental renderer with composable cards.

Start with the [Kotlin Covers example](../../compose/README.md#masked-carousels). Keep the adapter and carousel ID stable across recompositions. Pass them to \`ParchmentCarousel\` with a \`CarouselStyle\`, the store from \`rememberShelfStateStore()\` and a modifier that bounds the strip. The style takes pixels. In [GalleryActivity.kt](./src/androidTest/java/mobi/parchment/compose/GalleryActivity.kt), \`CarouselPrints\` uses the current density to convert a preferred width of 180 dp and a corner radius of 12 dp.

If a card loads a thumbnail, cancel the previous request in \`RowLifecycle.onRowUnbound()\`. Dispose of the card’s own resources in \`onRowReleased()\`. A list and carousel using the same Android \`Context\` instance can [share compatible cards](../../docs/USAGE.md#row-resources) through \`SharedRowPoolProvider\`. Prefetching is off by default; when using a controller-managed host, assign \`controller.prefetchConfig\` (\`ParchmentPrefetchConfig\`) to opt into speculative item prefetch and concentric working ranges, or reset it to \`null\` or \`ParchmentPrefetchConfig.Disabled\` to cancel active preparations.

With the gallery test APK installed and one device connected, run the [three AndroidView host checks](./src/androidTest/java/mobi/parchment/compose/CarouselHostTest.kt) in Bash.

\`\`\`sh
adb shell am instrument -w -e class mobi.parchment.compose.CarouselHostTest \\
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner
\`\`\`

Expect \`OK (3 tests)\`. In a 96 px strip, switching from \`HERO\` to \`MULTI_BROWSE\` changes a 64 px card and a 32 px preview into two 36 px cards and a 24 px preview. The tests also check invalid dimensions, mask settings, a single card and observer removal.

## Try the carousel with a keyboard

1. [Open the development gallery](./README.md#run-the-gallery) and select **Masked carousel** and **Compose**. Even at double text size, the [layout picker](./README.md#compare-the-same-prints) should show the full name beside the arrow in a 320 dp window.
2. Tab to **5 prints**. Check it with Space or D-pad Center. Press Tab again to focus **Print 01**.
3. Press Right four times. Follow the white outline to **Print 05**. Each focused print appears at full width.
4. Press Left four times to return. In a right-to-left layout, reverse the arrows. Tab and Shift+Tab follow album order and can leave the strip at either end.

The screenshot shows a 320 dp strip on an API 35 phone emulator at normal text size. Only a slice of Print 04 remains visible. Wider windows can show several full prints at once.

![A white focus outline surrounds blue Print 05. A narrow slice of orange Print 04 remains on the left.](${carouselScreen})

The [native carousel example](./README.md#a-native-carousel-frame) also supports scrolling by index. In a Compose test, use \`ScrollToIndex\` with 4 to reveal Print 05 or 0 for Print 01. Android accessibility services can scroll forward and backward by viewport. Check spoken feedback separately with a screen reader.

## Check the gallery on Android TV

Repeat the [keyboard exercise](/next/guides/compose/#try-the-carousel-with-a-keyboard) on an Android TV emulator running API 36 at double text size. Press Tab to enter the carousel, then press Right on the D-pad. Check that **Print 02** stays at full width after you release the key. Continue to **Print 05** and back. Reverse the arrows in a right-to-left layout.

On a wide TV, **Print 02** may already be fully visible. The [gallery tests](./src/androidTest/java/mobi/parchment/compose/GalleryComparisonTest.kt) use a 320 dp strip for the D-pad check. They also compare **Views** and **Compose** in both reading directions.

- **Masked carousel.** In a test, size the strip to show four full prints and one preview. Call \`scrollToPosition(4)\` in Views or use \`ScrollToIndex\` with 4 in Compose. The preview opens to show all of **Print 05**. Request index 0 to return to **Print 01**.
- **Horizontal shelf.** Leave **5 prints** checked. When all five fit with room to spare, both renderers center the group with **Print 01** on the left.

The [nested list tests](./src/androidTest/java/mobi/parchment/compose/NestedVerticalListTest.kt) hide and restore the status bar on phone emulators running API 28 and 35. On the API 36 TV emulator with no status bar, they remove and restore 37 px of top padding. One test keeps the same row selected and 17 px clipped from the first visible row. In the drag test, three 48 px moves scroll the list exactly 144 px.

Check the remote and screen reader separately on a physical TV.

## Compare masonry after scrolling

Install the [gallery test APK](./README.md#run-the-gallery) from the pinned checkout. Keep \`-S\` in the [direct launch command](./README.md#open-the-masonry-comparison) to stop the app first and clear previous choices. Use \`--es scene masonry-compose\` for **Compose** or \`--es scene masonry-views\` for **Views**. Both open **Masonry grid** at **Print 01** with all 48 prints.

1. Start in **Compose**. Leave **5 prints** unchecked.
2. Give the grid about 320 dp of space for two columns. **Print 01** starts on the left. **Print 03** fits under the shorter **Print 02** on the right.
3. Switch to **Views**. The same prints start in the same columns, even in a right-to-left (RTL) layout. Captions follow the reading direction.

![The Android gallery in Compose mode shows teal Print 01 on the left and rust Print 02 above purple Print 03 on the right.](${masonryScreen})

To launch by URI, keep the explicit activity and replace the scene extra with \`-a android.intent.action.VIEW -d parchment://gallery/masonry-compose\`. The [launch tests](./src/androidTest/java/mobi/parchment/compose/GalleryLaunchTest.kt) check both forms and the first teal pixel on **Print 01**. A fresh launch opens **Pattern grid** in **Views** if the scene is missing, unknown or supplied both ways. Rotate the device after changing the layout, renderer or **5 prints** setting. The gallery keeps your choices.

Switching renderers resets the album. To [compare the same scroll positions](./README.md#compare-scrolled-masonry), run this command in Bash with one Android device connected.

\`\`\`sh
adb shell am instrument -w -e class mobi.parchment.compose.ScrolledMasonryTest \\
  mobi.parchment.compose.test/androidx.test.runner.AndroidJUnitRunner
\`\`\`

Expect \`OK (3 tests)\`. Both renderers scroll 17 pixels, reverse and jump to **Print 33** with 13 pixels cropped from its top. Changing direction keeps that print in its column. The tests also check the exact edge where **Print 04** enters a shorter grid.

Run the [four Android accessibility service checks](./README.md#scroll-masonry-with-android-accessibility-actions) in [MasonryAccessibilityTest.kt](./src/androidTest/java/mobi/parchment/compose/MasonryAccessibilityTest.kt) for Views and Compose in both reading directions. Scrolling forward reveals **Print 05** beside **Print 04** and scrolling back restores **Print 01** and **Print 02**. Each stop checks one visible Android caption node covering its print’s center. At **Print 48**, the forward action is unavailable. Check spoken labels and focus order separately with a screen reader.

The [masonry resize checks](./README.md#resize-a-masonry-window) start with **Print 33** cropped by 13 pixels at the top. Widening the grid by one pixel adds a second column. Views and Compose keep the same crop as the grid widens and narrows again.

## Scroll justified rows

Choose **Justified rows** in the [gallery](./README.md#run-the-gallery) and leave **5 prints** unchecked. In a right-to-left (RTL) layout, **Print 01** starts on the right.

Run the [scroll comparison](./README.md#scroll-justified-rows) to replay the same moves in Views and Compose in both reading directions. Expect \`OK (1 test)\`. The [device test](./src/androidTest/java/mobi/parchment/compose/ScrolledJustifiedTest.kt) uses a 320 × 128 dp window.

1. The test scrolls 17 pixels and back, then jumps to **Print 33** with 13 pixels cropped from the top.
2. Scroll back 13 pixels to align the row with the top edge. Only **Prints 32 and 33** fit. Scroll back one pixel to see the bottom edge of **Prints 29–31**. From the same alignment, scrolling forward one pixel shows the top edge of **Prints 34–36**. The inset artwork is still below the window.
3. The test scrolls 12 more pixels to restore the original crop on **Print 33**, then jumps to the end.

**Print 48** sits alone in the last row. It aligns with the left edge in a left-to-right layout and the right edge in RTL. Another forward scroll leaves it in place. Jumping back to **Print 01** restores the first row.

## Restore a mosaic after loading

The [vertical mosaic example](./README.md#restoring-a-mosaic-anchor) uses an internal API. Start with a keyed snapshot and call \`submit(null)\` while tiles load. Submit an empty snapshot only when you know the result is empty.

The [reattachment tests](./src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/MosaicMutationTest.kt) start with 13 px clipped from the top of the third tile. Detach the host, submit the loading state, then submit the reordered tiles. When the host returns, the same tile is second with 13 px still clipped. Repeat with an empty snapshot in place of the loading state. The first tile in the new order starts at the top.

## Check the sparse mosaic workload

The private trial compares the layout work needed to show one tile. All four renderers use the [same 262,144 tiles](./src/mosaicTrial/kotlin/mobi/parchment/widget/adapterview/gridpatternview/SparseTiles.kt). Only one tile intersects the 96 × 48 px window. Each [renderer](./src/mosaicTrial/kotlin/mobi/parchment/widget/adapterview/gridpatternview/SparseWorkload.kt) starts at the top, jumps to position 64,037 with 13 px clipped from the top, returns to the start and restores the same tile and clipped edge.

- \`View\` uses an Android pattern grid. \`AndroidView\` hosts the same grid in Compose.
- \`groups\` uses a Compose \`LazyColumn\` that measures all 64 tiles in a visible group. The experimental \`items\` layout measures the one tile in view.

The [Android test](./src/androidTest/java/mobi/parchment/widget/adapterview/gridpatternview/SparseMosaicTest.kt) checks the tile ID, full bounds and every pixel in a software bitmap at all four stops. To check the actual window, [build and inspect the release APK](../../checks/mosaic-trial/README.md#build-and-inspect) and [run each renderer](../../checks/mosaic-trial/README.md#run-one-renderer) on API 31 or later. Run [PixelCopy](../../checks/mosaic-trial/README.md#check-the-window) separately to keep its drawing and readback out of [frame telemetry](../../checks/mosaic-trial/README.md#capture-a-scripted-navigation-pass).

To inspect the [launch order](../../checks/mosaic-trial/README.md#plan-a-balanced-telemetry-session) without a device, follow the [pinned ${trackName(true)} checkout](/next/guides/start/#run-the-matching-app) through \`git checkout --detach\`. Run this command from the repository root with Python 3.11 or later. It creates \`plan.jsonl\` and refuses to overwrite it.

\`\`\`sh
python3 -B scripts/mosaic_schedule.py --session d01-pilot --squares 1 --hz both plan.jsonl
\`\`\`

Open the file. Its 96 rows schedule 64 measurements and 32 warm-up launches called primers. Each renderer gets four cold and four warm measurements per display rate. A warm measurement reuses its primer’s process. This command only writes the plan.

To [check a continuous recording](../../checks/mosaic-trial/README.md#check-a-continuous-recording), follow the linked recording protocol and freeze the inputs in a new private directory before the first launch. Supply a live capture harness to record events as they happen. The checker runs offline. Keep the raw logs private.

Before recording, read the [device checklist](/next/guides/compose/#check-the-assigned-device-before-recording), [optional receipt instructions](/next/guides/compose/#check-the-preflight-receipts-offline) and [display history review](/next/guides/compose/#review-display-history-separately). The recording protocol uses the same three headings.

The full check expects the API 35 log format for Android user 0. Run it with \`--processes\` to verify each launch, its process, clocks and frames. The [timing check](../../checks/mosaic-trial/README.md#check-the-launch-and-telemetry-delay) verifies that the launch command and the 160 ms wait for frame reports could both finish before the process snapshot.

The journal alone can pass with missing frame reports. Reject the session if any move lacks a frame with an adjusted timestamp at or after departure and before arrival.

The first frame can overlap startup. These scripted jumps leave drag and fling performance untested. Allocation and memory readings cover the whole process.

For a separate correctness check, [run one settled work trial](../../checks/mosaic-trial/README.md#run-one-settled-work-trial). Wait for the matching \`MosaicReady\` and confirm the trial Activity still has focus before sending F12 once. If you verified the process identity and start time independently, [check the interval offline](../../checks/mosaic-trial/README.md#check-one-experimental-settled-launch-offline). A match checks the format only. Keep settled launches out of scheduled recordings.

For offline analysis, \`telemetry_runs\` in [check_mosaic_telemetry.py](../../scripts/check_mosaic_telemetry.py) keeps all five validated callback timestamps separate from the outer setup and drain bounds. Once \`check_recording\` finishes with \`--processes\`, pass its validated UTC \`Recording\` directly to [mosaic_pairs.py](../../scripts/mosaic_pairs.py) to confirm checked primers, exclude them from measured blocks, extract paired contrasts per block and classify deltas only against an explicit caller margin. Both checks verify format and synthetic fixtures only.

**Performance status.** The [Pixel 8 release measurements](../../benchmark/results/release-suite/README.md) compare Parchment Views with RecyclerView. In one API 35 emulator rehearsal, all 48 launches scheduled for 60 Hz passed the checks. An earlier session failed at launch 34 because no frame report covered the return move. Log checks alone cannot confirm the display rate throughout a run; on a physical Pixel 8 (API 37), a full 96-launch dual-rate 60 Hz and 120 Hz pilot passed with a continuous display-history trace, while multi-tier handset and 90 Hz panel confirmation remains open. Work counts alone cannot establish speed or parity.

### Check the assigned device before recording

For an API 35 emulator rehearsal, collect the six preflight readings after freezing the inputs and before opening the reader. After the [first process snapshot](../../checks/mosaic-trial/README.md#check-the-process-across-launches), review the display, thermal and battery readings before the first begin marker, even for a primer. Stop if they conflict with the plan.

### Check the preflight receipts offline

For this optional check, close the receipt file and save a second digest outside the recording before opening the reader. After recording, follow the protocol to add \`--preflight-receipts\` to the \`--processes\` command to match all six receipts. A match can still include a forced thermal status or a simulated unplug.

### Review display history separately

If you trace the display, check that the trace captures the sampler markers before recording. Review every launch and gap. Matching endpoints can hide sleep and wake. Missing coverage rules out a comparison. Keep slow frames.`;
}
function composeChoices(next, ref) {
    const path = next ? "/next/guides" : "/guides";
    const setup = next
        ? "[Stage the core locally](/next/guides/start/#test-a-feature-from-your-own-app)"
        : "[Install the core](/guides/start/#add-the-dependency)";
    return `## Choose between Views and Compose

- **Kotlin with Views.** Call Parchment’s Java API directly from Kotlin. ${setup} to [build a grid](${path}/grid/#kotlin). To keep an existing RecyclerView adapter, [use the optional bridge](${path}/bridge/).
${next ? previewComposeChoices(ref) : stableComposeChoices(nextRef)}

## Embed a shelf with AndroidView`;
}
export function guides(next, ref) {
    const items = [];
    function put(id, title, group, body, file = "", anchor = "") {
        const text = body.trim();
        if (!text) return;
        const description =
            guideDescriptions[id] || proseFrom(text) || fallbackGuideDescriptions[id] || "";
        if (!description) throw new Error("Missing prose description for guide " + id);
        items.push({
            id,
            title,
            group,
            ...render(text, file, ref),
            description,
            source: file ? repo + "/blob/" + ref + "/" + file + anchor : "",
            related: next ? nextLinks[id] || links[id] : links[id],
        });
    }
    function full(id, group, file) {
        const [h, ...rest] = (
            file
                ? source(ref, file)
                : renderTutorial(read("content/" + (next ? "next" : "stable") + "/" + id + ".md"))
        ).split("\n");
        let body = rest.join("\n");
        if (next && id === "bridge") {
            body = rewriteNextBridge(body);
        }
        put(id, h.replace(/^# /, ""), group, body, file);
    }
    if (next) full("start", "Getting started");
    else for (const key of stableTutorials) full(key, "Add to your app");
    const file = "docs/USAGE.md";
    const usage = source(ref, file);
    put(
        "adaptive",
        "Build an adaptive grid",
        "Layouts",
        extractAdaptiveSection(usage),
        file,
        "#xml-attributes",
    );
    if (next) {
        full("grid", "Layouts");
    }
    const prefix = next ? "next/" : "";
    const headings = [...usage.matchAll(/^#{2,4} (.+)$/gm)];
    headings.forEach(({ index, 0: mark, 1: text }, i) => {
        const key = heading(text),
            group = groups.find(([, ids]) => ids.includes(key))?.[0];
        if (!group) throw Error("Unclassified guide " + key);
        let body = usage.slice(index + mark.length, headings[i + 1]?.index).trim();
        if (next && key === "scrolling-programmatically")
            body += `\n\nTo [select a row before the first draw](/next/guides/pixel-movement-and-exact-offsets/#select-a-row-before-the-first-draw), enable snapping and call \`setSelection\` after attaching an adapter with rows. The [selection tests](../library/src/test/java/mobi/parchment/widget/adapterview/ImmediateRevealTest.java) show how a stable ID keeps the same photo selected across [adapter updates](ADAPTER_UPDATES.md). If Android saves the list, [Parchment restores the selection](/next/guides/pixel-movement-and-exact-offsets/#restore-selection-after-recreation) when the rows return. See [what happens without snapping](/next/guides/pixel-movement-and-exact-offsets/#selection-and-animated-scrolling) when you select an undrawn row during a scroll.`;
        if (next && key === "pixel-movement-and-exact-offsets")
            body = body
                .replace(
                    /^With `parchment_snapToPosition` enabled/m,
                    "## Select a row before the first draw\n\n$&",
                )
                .replace(
                    /^If Android saves the list/m,
                    `## Restore selection after recreation

The list saves its primary selection separately from [the rows you check](/next/guides/saving-large-selections/). Give the list a unique \`android:id\` and keep it across recreation. The [Android hierarchy tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/ImmediateRevealInstrumentedTest.java) save position 12 before the first draw. They restore into an empty list, then load the data with one extra row at the front. With stable IDs, item 1012 stays selected at position 13. Without stable IDs, position 12 now selects item 1011.

$&`,
                )
                .replace(
                    /^With snapping disabled/m,
                    `## Selection and animated scrolling

In the [list tests](../library/src/test/java/mobi/parchment/widget/adapterview/ImmediateRevealTest.java), snapping is off and position 1 is selected. The list has prefetched row 40 but hasn’t drawn it. Call \`scrollToPositionWithOffset(27, 39)\` and then \`setSelection(40)\`. The list keeps position 1 selected and places row 27 exactly 39 pixels from the padded top. If you start \`smoothScrollToPosition(27, completion)\` instead, selecting the undrawn row during the animation reports \`REPLACED\` to \`completion\`.

$&`,
                );
        if (key === "paging")
            body += ` \n\n[Page through cells](/${prefix}guides/paging-through-adapter-cells/) or [use fragment pages](/${prefix}guides/fragment-pages-and-tabs/).`;
        if (key === "loading-an-empty-result-and-retry")
            body = body.replace(/\n\*\*Row gestures\.\*\*\s+/, "\n## Row gestures\n\n");
        if (key === "xml-attributes")
            body = body.replace(/\n\*\*Per-item spans\.\*\*\s+/, "\n## Per-item spans\n\n");
        body = body
            .replaceAll("All three views", "The collection views")
            .replaceAll("on all three views", "on the collection views")
            .replace("The three views extend", "The collection views extend")
            .replace(
                'either from a source checkout via `includeBuild("layout-compiler")` or, once published, from Maven Central via `id("mobi.parchment.layout-compiler")` with `mavenCentral()` in `pluginManagement.repositories` (publishing `mobi.parchment:parchment-layout-compiler` and Gradle plugin marker `mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`; see the [layout-compiler README](../layout-compiler/README.md))',
                'either from Maven Central via `id("mobi.parchment.layout-compiler")` with `mavenCentral()` in `pluginManagement.repositories` (published as `mobi.parchment:parchment-layout-compiler` and Gradle plugin marker `mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`; see the [layout-compiler README](../layout-compiler/README.md)) or from a source checkout via `includeBuild("layout-compiler")`',
            )
            .replace(
                "opt into the upcoming `mobi.parchment:parchment-adpf` companion artifact (available from `main` via local staging until the next release)",
                "opt into the published `mobi.parchment:parchment-adpf` companion artifact (see the [ADPF companion README](../adpf/README.md))",
            );
        put(key, topicNames[key] || textOf(text), group, body, file, "#" + key);
    });
    if (next) {
        for (const id of ["spatial-3d", "card-deck", "m3-carousel", "android-tv"])
            full(id, "Layouts");
    }
    full("update-data", "Data and interaction", "docs/ADAPTER_UPDATES.md");
    if (next) {
        full("bridge", "Integrations", "recyclerview/README.md");
    }
    const composeFile = "examples/compose/README.md";
    const shelf = extractComposeShelf(source(ref, composeFile));
    put(
        "compose",
        next ? "Use Kotlin and Compose" : "A Parchment shelf in Compose",
        "Integrations",
        composeChoices(next, ref) + "\n\n" + shelf,
        composeFile,
    );
    if (next) {
        full("compose-native", "Integrations", "compose-native/README.md");
        full("compose-native-start", "Integrations");
        full("coroutines", "Integrations", "coroutines/README.md");
    }
    full("testing", "Integrations", "docs/TESTING.md");
    const order = [
        "Add to your app",
        "Getting started",
        ...groups.map((x) => x[0]),
        "Integrations",
    ];
    return items.sort((a, b) => order.indexOf(a.group) - order.indexOf(b.group));
}
function pagesFor(key) {
    const next = key === "next",
        ref = next ? nextRef : stable,
        prefix = next ? "next/" : "";
    const page = (kind, id, title, props = {}) => ({
        next,
        ref,
        prefix,
        kind,
        id,
        title,
        path: prefix + (kind ? kind + "/" : "") + (id ? id + "/" : ""),
        ...props,
    });
    const pages = [
        page("", "", "Scrolling layouts for Android"),
        page("demos", "", "Interactive motion lab", {
            group: "Motion lab",
            terms: next
                ? "interactive comparisons 3d spatial motion coverflow cylindrical wheel cube book flip accordion helix swipeable card deck material 3 masked carousels indicators auto-play pinch to zoom drag lasso foldable hinge prepend anchor collapsing chrome million rows depth parallax snap paging parallax scrubber adaptive reflow masonry justified reorder swipe undo nested shelves chapter scrubber stable id android edge stretch fling friction"
                : "interactive comparisons snap paging parallax scrubber adaptive reflow masonry justified reorder swipe undo nested shelves chapter scrubber stable id android edge stretch fling friction",
        }),
        page("guides", "", "Guides"),
        page("samples", "", "Sample gallery"),
        page("api", "", "API reference"),
    ];
    const allGuides = guides(next, ref);
    for (const g of allGuides) pages.push(page("guides", g.id, g.title, g));
    for (const sample of examples[key]) {
        const id = slug(sample.title);
        const sampleDemos = demos.filter((d) => (next || !d.preview) && d.sample === id);
        const demo = sampleDemos[0];
        const guide = demo
            ? motionGuide(demo, next)
            : (next && nextGuideFor[sample.title]) || guideFor[sample.title];
        if (!guide)
            throw new Error(
                "Missing explicit guide mapping for " + (next ? "next " : "stable ") + sample.title,
            );
        const [topic, anchor] = guide.split("#");
        const targetGuide = allGuides.find((entry) => entry.id === topic);
        if (!targetGuide)
            throw new Error(
                "Unknown guide " + topic + " for " + (next ? "next " : "stable ") + sample.title,
            );
        if (anchor && !targetGuide.html.includes('id="' + anchor + '"'))
            throw new Error(
                "Unknown guide anchor #" + anchor + " in " + topic + " for " + sample.title,
            );
        pages.push(
            page("samples", id, sample.title, {
                demo,
                demos: sampleDemos,
                group: sample.topic,
                description: sample.detail,
                terms: sample.terms,
                source: sample.source,
                photo: (next && nextShots[sample.title]) || shots[sample.title] || null,
                guide: topic,
                guideAnchor: anchor,
            }),
        );
    }
    const typeMap = new Map(types[key].map((entry) => [entry.name, entry]));
    const attrConsumers = new Map();
    for (const type of types[key]) {
        for (const [name, attr] of Object.entries(type.attributes || {})) {
            const set = attrConsumers.get(name) || new Set();
            for (const styleable of attr.styleables || []) set.add(styleable);
            attrConsumers.set(name, set);
        }
        for (const name of Object.keys(type.sharedAttributes || {})) {
            const set = attrConsumers.get(name) || new Set();
            set.add(type.name);
            attrConsumers.set(name, set);
        }
    }
    for (const type of types[key]) {
        const guide = guideForType(type.name, next);
        const [guideTopic, guideAnchor] = guide.replace(/\/(?=#|$)/, "").split("#");
        const targetGuide = allGuides.find((entry) => entry.id === guideTopic);
        if (!targetGuide)
            throw new Error(
                "Unknown guide " + guideTopic + " for " + (next ? "next " : "stable ") + type.name,
            );
        if (guideAnchor && !targetGuide.html.includes('id="' + guideAnchor + '"'))
            throw new Error(
                "Unknown guide anchor #" + guideAnchor + " in " + guideTopic + " for " + type.name,
            );
        const sharedAttributeDetails = Object.entries(type.sharedAttributes || {}).map(
            ([name, owner]) => {
                const detail = typeMap.get(owner)?.attributes?.[name];
                if (!detail)
                    throw new Error(
                        "Missing shared attribute " + name + " on " + owner + " for " + type.name,
                    );
                return { name, owner, ...detail };
            },
        );
        const supertypeDetails = (type.supertypes || []).map((name) => {
            const parent = typeMap.get(name);
            if (!parent) throw new Error("Missing supertype " + name + " for " + type.name);
            return {
                name: parent.name,
                blurb: parent.blurb,
                members: parent.members,
                methodDescriptions: parent.methodDescriptions,
            };
        });
        const attributeConsumers = Object.fromEntries(
            Object.keys(type.attributes || {}).map((name) => [
                name,
                [...(attrConsumers.get(name) || [])].sort(),
            ]),
        );
        pages.push(
            page("api", type.name, type.name, {
                ...type,
                description: type.blurb,
                terms: [
                    ...type.members,
                    ...Object.keys(type.attributes || {}),
                    ...Object.keys(type.sharedAttributes || {}),
                    ...(type.supertypes || []),
                    ...(type.members.length === 0
                        ? supertypeDetails.flatMap((parent) => parent.members)
                        : []),
                ].join(" "),
                legacyAnchors: memberAliases[key][type.name] || [],
                guide,
                sharedAttributeDetails,
                supertypeDetails,
                attributeConsumers,
                added: next
                    ? type.members.filter(
                          (member) =>
                              !types.stable
                                  .find((t) => t.name === type.name)
                                  ?.members.includes(member),
                      )
                    : [],
            }),
        );
    }
    const notes =
        next && nextRef === releaseRef
            ? `- No unreleased library changes yet since \`${stable}\`.`
            : extractChangelogSection(source(ref, "CHANGELOG.md"), next);
    pages.push(
        page("releases", "", next ? "Upcoming changes" : "Parchment " + stable, {
            ...render(notes, "CHANGELOG.md", ref),
        }),
    );
    return pages;
}
export const pages = [
    ...pagesFor("stable"),
    ...pagesFor("next"),
    {
        next: false,
        prefix: "",
        id: "",
        kind: "donate",
        title: "Support Parchment",
        path: "donate/",
    },
];
export const titleFor = (kind) =>
    ({
        demos: "Motion lab",
        guides: "Guides",
        api: "API reference",
        samples: "Samples",
        releases: "Releases",
        donate: "Support",
    })[kind];
export const summaryFor = (p) =>
    p.description ||
    {
        demos: p.next
            ? "Explore 3D spatial motion, swipeable card deck, Material 3 carousels, and modern interactions alongside paired comparisons."
            : "Compare Parchment snap vs paging, paired parallax, scrubbing, 416 dp reflow, masonry vs justified, undo, nested shelves, and chapters.",
        guides: "Set up Parchment in your Android app with Gradle, XML, Kotlin and Java examples.",
        api: "Browse Android collection views, adapters, layouts and the optional RecyclerView bridge.",
        samples:
            "Try Parchment on Android with local examples and follow the code behind each layout.",
        releases: "What changed in Parchment for Android.",
        donate: "Support Tinker North’s work on Parchment, a free open-source Android library.",
    }[p.kind] ||
    "Use Parchment to add snapping lists, adaptive grids, mosaics, photo galleries, carousels, and paired scrolling to an Android app.";
export const descriptionFor = (p) =>
    trimDescription((p.next ? `Parchment ${trackName(true)} preview. ` : "") + summaryFor(p));
