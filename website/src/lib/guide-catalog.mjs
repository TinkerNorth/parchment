import { readFileSync } from "node:fs";
import { hasSource, source, uniqueSource } from "./git-source.mjs";
import { archiveChecks, editParagraphs, render, sections } from "./markdown.mjs";
import { repo, slug, trackName } from "./paths.mjs";
import {
    extractAdaptiveSection,
    extractComposeShelf,
    fallbackGuideDescriptions,
    guideDescriptions,
    guideGroups as groups,
    headingKey as heading,
    proseFrom,
    rewriteNextBridge,
    textOf,
} from "./guides.mjs";
import { renderStableTutorial, renderTutorial, stableTutorials } from "./tutorials.mjs";

const read = (name) => readFileSync("src/" + name, "utf8");
const nextPart = (name) => renderTutorial(read("content/next/parts/" + name + ".md")).trim();
const stablePart = (name) =>
    renderStableTutorial(read("content/stable/parts/" + name + ".md")).trim();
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
export function guides(next, ref) {
    const items = [];
    const tutorial = next ? renderTutorial : renderStableTutorial;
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
                : tutorial(read("content/" + (next ? "next" : "stable") + "/" + id + ".md"))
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
    for (const { id, title, group, body } of usageGuides(usage, next, ref)) {
        const content =
            next && id === archiveChecks.guide ? body + "\n\n" + archiveSection(ref) : body;
        put(id, topicNames[id] || textOf(title), group, content, file, "#" + id);
    }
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

function archiveSection(ref) {
    const matches = sections(source(ref, archiveChecks.file), ["h2", "h3"]).filter(
        ({ title }) => slug(textOf(title)) === archiveChecks.anchor,
    );
    if (matches.length !== 1 || !matches[0].body)
        throw Error("Expected one archive checks section in " + archiveChecks.file + " at " + ref);
    return "## " + matches[0].title + "\n\n" + matches[0].body;
}

function version(catalog, key) {
    const matches = [...catalog.matchAll(new RegExp(`^${key}\\s*=\\s*"([\\d.]+)"$`, "gm"))];
    if (matches.length !== 1) throw Error("Missing or ambiguous Kotlin setup version " + key);
    return matches[0][1];
}

export function composeFields(readme, rootCatalog, kotlinCatalog = rootCatalog) {
    // Carry launcher, home screen and test links from the selected checkout.
    // Do not copy later subheadings containing additional instrumentation commands.
    const showcase = sections(readme, ["h2", "h3"]).filter(
        ({ title }) => title === "Run the showcase",
    );
    if (showcase.length !== 1 || !showcase[0].body)
        throw Error("Expected one Run the showcase section");
    return {
        nextLabel: trackName(true),
        showcase: showcase[0].body,
        agp: version(rootCatalog, "agp"),
        kotlin: version(kotlinCatalog, "kotlin"),
        coroutinesStdlib: version(kotlinCatalog, "coroutinesStdlib"),
    };
}

function composeChoices(next, ref) {
    if (!next) return renderStableTutorial(read("content/stable/compose-choices.md")).trim();
    const oldCatalog = "examples/compose/gradle/libs.versions.toml";
    const fields = composeFields(
        source(ref, "examples/compose/README.md"),
        source(ref, "gradle/libs.versions.toml"),
        hasSource(ref, oldCatalog) ? source(ref, oldCatalog) : undefined,
    );
    fields.jetpack = hasSource(ref, "docs/guides/paging3.md") ? nextPart("jetpack") : "";
    return renderTutorial(read("content/next/compose-choices.md"), fields).trim();
}

function promoteLabel(body, title) {
    const label = "**" + title + ".**";
    return editParagraphs(body, [
        [label, (paragraph) => "## " + title + "\n\n" + paragraph.slice(label.length).trimStart()],
    ]);
}

const immediateRevealPath =
    "../library/src/test/motion/java/mobi/parchment/widget/adapterview/ImmediateRevealTest.java";

function nextTestPart(name, ref) {
    return nextPart(name).replaceAll(
        immediateRevealPath,
        "../" + uniqueSource(ref, "library/src/test/", "ImmediateRevealTest.java"),
    );
}

function selectionSections(body, ref) {
    const additions = sections(nextTestPart("selection", ref), ["h2"]);
    const markers = [
        "With `parchment_snapToPosition` enabled",
        "If Android saves the list",
        "With snapping disabled",
    ];
    if (additions.length !== markers.length) throw Error("Missing selection section");
    return editParagraphs(
        body,
        additions.map(({ title, body }, index) => [
            markers[index],
            (paragraph) => ["## " + title, body, paragraph].filter(Boolean).join("\n\n"),
        ]),
    );
}

function usageBody(id, body, next, ref) {
    if (id === "paging") return body + "\n\n" + renderStableTutorial(read("content/paging.md"));
    if (id === "loading-an-empty-result-and-retry") return promoteLabel(body, "Row gestures");
    if (id === "xml-attributes") return promoteLabel(body, "Per-item spans");
    if (next) {
        if (id === "scrolling-programmatically")
            return body + "\n\n" + nextTestPart("scrolling", ref);
        if (id === "pixel-movement-and-exact-offsets") return selectionSections(body, ref);
    } else {
        // The 3.1.0 tag predates publication. Replace only those two named
        // paragraphs, leaving other prose, code fences and all Next content intact.
        if (id === "adapter-updates-and-reuse")
            return editParagraphs(body, [
                ["**Compiled view factories", () => stablePart("layout-compiler")],
            ]);
        if (id === "finite-edges-and-fling-friction")
            return editParagraphs(body, [["**ADPF workload hints", () => stablePart("adpf")]]);
    }
    return body;
}

function usageGuides(usage, next, ref) {
    const seen = new Set();
    return sections(usage, ["h2", "h3", "h4"]).map(({ title, body }) => {
        const id = heading(title);
        const group = groups.find(([, ids]) => ids.includes(id))?.[0];
        if (!group) throw Error("Unclassified guide " + id);
        if (seen.has(id)) throw Error("Duplicate guide " + id);
        seen.add(id);
        return { id, title, group, body: usageBody(id, body, next, ref) };
    });
}
