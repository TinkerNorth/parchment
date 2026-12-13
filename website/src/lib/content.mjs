import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import MarkdownIt from "markdown-it";
import { demos, motionGuide } from "./motion.mjs";
import { repo, stable, nextRef, slug, to } from "./paths.mjs";

const read = (name) => readFileSync("src/" + name, "utf8");
const types = JSON.parse(read("data/api.json"));
const examples = JSON.parse(read("data/samples.json"));
const source = (ref, file) => execFileSync("git", ["show", ref + ":" + file], { encoding: "utf8" });
const md = new MarkdownIt({ html: false });
const escape = md.utils.escapeHtml;
const heading = (value) =>
    value
        .trim()
        .toLowerCase()
        .replace(/[^\w -]/g, "")
        .replaceAll(" ", "-");
const textOf = (raw) =>
    raw
        .replace(/\[([^\]]+)\]\([^)]+\)/g, "$1")
        .replace(/[*`#]/g, "")
        .trim();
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
const nextOnlyDocumentGuides = new Set(["examples/compose/README.md", "docs/TESTING.md"]);
const gitTypes = new Map();
function gitType(ref, path) {
    const clean = path.replace(/\/$/, "");
    const key = ref + ":" + clean;
    if (!gitTypes.has(key)) {
        gitTypes.set(
            key,
            execFileSync("git", ["cat-file", "-t", key], { encoding: "utf8" }).trim(),
        );
    }
    return gitTypes.get(key);
}
function guideLink(url, file, ref) {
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
    const topic = documentGuides.get(path);
    if (topic && (ref !== stable || !nextOnlyDocumentGuides.has(path)))
        return to(prefix + "guides/" + topic + "/" + (anchor ? "#" + anchor : ""));
    if (path === "CHANGELOG.md") return to(prefix + "releases/");
    if (gitType(ref, path) === "tree") return repo + "/tree/" + ref + "/" + path.replace(/\/$/, "");
    return target.href;
}
function proseFrom(raw) {
    const withoutCode = raw.replace(/```[\s\S]*?```/g, "");
    for (const block of withoutCode.split(/\n\s*\n/)) {
        const trimmed = block.trim();
        if (!trimmed || /^[#>*\-]\s?/.test(trimmed)) continue;
        if (/^\|/.test(trimmed)) break;
        const plain = textOf(trimmed)
            .replace(/\bmobi\.parchment\.widget\.adapterview\.(?:[a-z]+\.)*/g, "")
            .replace(/\s+/g, " ")
            .trim();
        if (plain.length < 30) continue;
        return plain;
    }
    return "";
}
function trimDescription(raw, limit = 160) {
    const text = raw.replace(/\s+/g, " ").trim().replace(/:$/, ".");
    if (text.length <= limit) return text;
    const sentences = text.split(/(?<=[.!?])\s+/);
    let combined = "";
    for (const sentence of sentences) {
        const candidate = combined ? combined + " " + sentence : sentence;
        if (candidate.length > limit) break;
        combined = candidate;
    }
    if (combined.length >= 38) return combined;
    const cut = text.slice(0, limit - 1);
    const space = cut.lastIndexOf(" ");
    let head = (space > 30 ? cut.slice(0, space) : cut).replace(/[\s,:;\-—.]+$/, "");
    while (/\s+(?:a|an|and|as|by|for|from|in|its|of|on|or|such|the|to|with)$/i.test(head)) {
        head = head
            .replace(/\s+(?:a|an|and|as|by|for|from|in|its|of|on|or|such|the|to|with)$/i, "")
            .replace(/[\s,:;\-—.]+$/, "");
    }
    return head + "…";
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
const groups = [
    [
        "Layouts",
        [
            "xml",
            "sizing",
            "dividers",
            "java",
            "adaptive",
            "restarting-a-mosaic-at-chapter-boundaries",
            "masonry-photo-grids",
            "justified-photo-rows",
            "masked-photo-carousels",
            "paired-parallax",
            "androidx-foreground",
        ],
    ],
    [
        "Sections and shelves",
        [
            "different-layouts-in-one-collection",
            "switch-layouts-while-reading",
            "pin-a-section-heading",
            "give-a-chapter-a-header-footer-and-background",
            "navigate-by-accessibility-heading",
            "remember-an-independently-scrolling-shelf",
        ],
    ],
    [
        "Scrolling",
        [
            "mouse-trackpad-and-rotary-scrolling",
            "finite-edges-and-fling-friction",
            "scrolling-programmatically",
            "completion-for-an-animated-request",
            "pixel-movement-and-exact-offsets",
            "scrub-to-a-named-chapter",
            "seeking-an-item-by-id",
            "scroll-listener",
            "current-target-and-settled-items",
            "snapping",
            "paging",
            "fragment-pages-and-tabs",
            "paging-through-adapter-cells",
            "reverse-order-and-start-at-the-end",
            "horizontal-reading-direction",
            "align-a-keyboard-focused-shelf-control",
            "long-screenshots",
        ],
    ],
    [
        "Data and interaction",
        [
            "check-multiple-rows",
            "adapter-updates-and-reuse",
            "row-resources",
            "tile-visibility-and-dwell",
            "upcoming-media",
            "independent-viewport-observers",
            "loading-an-empty-result-and-retry",
            "lists-with-known-variable-row-sizes",
        ],
    ],
    ["Reference", ["the-inherited-adapterview-surface", "xml-attributes"]],
    ["Sample app", ["exploring-the-sample-app", "serving-sample-artwork-over-usb"]],
];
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
};
const guideDescriptions = {
    xml: "Declare a Parchment ListView, GridView, or GridPatternView in Android XML with orientation, spacing, snapping, and paging attributes.",
    java: "Attach an Android Adapter to a Parchment view in Java and configure repeating GridPatternView tile groups in code.",
    "lists-with-known-variable-row-sizes":
        "Implement ItemExtentProvider or FixedItemExtentProvider so Parchment can compute exact scroll distances without binding every row.",
    "horizontal-reading-direction":
        "Enable logical scrolling with setUseLogicalDirection(true) so horizontal lists, grids, and mosaics follow RTL layout direction.",
    "align-a-keyboard-focused-shelf-control":
        "Center or align keyboard-focused descendants along the padded scroll axis with setFocusAlignment and SnapAlignment.",
    "navigate-by-accessibility-heading":
        "Expose Next chapter and Previous chapter accessibility actions on patterned collections with section headers or pinned headers.",
    "reverse-order-and-start-at-the-end":
        "Reverse layout order or anchor at the last item with setReverseLayout and setStackFromEnd on native views and PatternLayoutManager.",
    "upcoming-media":
        "Prefetch images ahead of the viewport with observeUpcomingMedia or RecyclerUpcomingMedia to get target dimensions before binding.",
    testing:
        "Use Espresso actions in ParchmentActions and PatternActions to scroll to stable IDs, await settling, and check tile visibility.",
};
const fallbackGuideDescriptions = {
    "xml-attributes":
        "Reference of Parchment XML attributes for orientation, spacing, circular scrolling, snapping, selection, paging, and grid layout.",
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
function guides(next, ref) {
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
            related: links[id],
        });
    }
    function full(id, group, file) {
        const [h, ...rest] = (
            file
                ? source(ref, file)
                : read("content/" + (next ? "next" : "stable") + "/" + id + ".md")
        ).split("\n");
        let body = rest.join("\n");
        if (next && id === "bridge") {
            body = body.replace(
                /To try both Maven artifacts locally,[^]+?same version as the core artifact\./,
                "To use the AndroidX bridge in another project, [stage an isolated local build](/next/guides/start/#test-a-feature-from-your-own-app).",
            );
        }
        put(id, h.replace(/^# /, ""), group, body, file);
    }
    if (next) full("start", "Getting started");
    else for (const key of ["start", "grid", "bridge", "adapters"]) full(key, "Add to your app");
    const file = "docs/USAGE.md";
    const usage = source(ref, file);
    if (next) {
        put(
            "adaptive",
            "Build an adaptive grid",
            "Layouts",
            usage.split("**Adaptive grids.**")[1].split("\n**")[0],
            file,
            "#xml-attributes",
        );
        full("grid", "Layouts");
    }
    const headings = [...usage.matchAll(/^#{2,4} (.+)$/gm)];
    headings.forEach(({ index, 0: mark, 1: text }, i) => {
        const key = heading(text),
            group = groups.find(([, ids]) => ids.includes(key))?.[0];
        if (!group) throw Error("Unclassified guide " + key);
        let body = usage.slice(index + mark.length, headings[i + 1]?.index).trim();
        if (next && key === "paging")
            body +=
                " \n\n[Page through cells](/next/guides/paging-through-adapter-cells/) or [use fragment pages](/next/guides/fragment-pages-and-tabs/).";
        if (next && key === "loading-an-empty-result-and-retry")
            body = body.replace(/\n\*\*Row gestures\.\*\*\s+/, "\n## Row gestures\n\n");
        if (next && key === "xml-attributes")
            body = body.replace(/\n\*\*Per-item spans\.\*\*\s+/, "\n## Per-item spans\n\n");
        if (next)
            body = body
                .replaceAll("All three views", "The collection views")
                .replaceAll("on all three views", "on the collection views")
                .replace("The three views extend", "The collection views extend");
        put(key, topicNames[key] || textOf(text), group, body, file, "#" + key);
    });
    full("update-data", "Data and interaction", "docs/ADAPTER_UPDATES.md");
    if (next) {
        full("bridge", "Integrations", "recyclerview/README.md");
        full("compose", "Integrations", "examples/compose/README.md");
        full("testing", "Integrations", "docs/TESTING.md");
    }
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
        page("guides", "", "Guides"),
        page("samples", "", "Sample gallery"),
        page("api", "", "API reference"),
    ];
    const allGuides = guides(next, ref);
    for (const g of allGuides) pages.push(page("guides", g.id, g.title, g));
    for (const sample of examples[key]) {
        const id = slug(sample.title);
        const demo = demos.find((d) => d.sample === id);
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
                group: sample.topic,
                description: sample.detail,
                terms: sample.terms,
                source: sample.source,
                photo: next ? shots[sample.title] : null,
                guide: topic,
                guideAnchor: anchor,
            }),
        );
    }
    for (const type of types[key]) {
        pages.push(
            page("api", type.name, type.name, {
                ...type,
                description: type.blurb,
                terms: type.members.join(" "),
                guide: allGuides.find((x) => x.related?.[0] === type.name)?.id,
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
    const sections = source(nextRef, "CHANGELOG.md").split(/^## /m);
    const notes = sections.find((s) => s.startsWith(next ? "[Unreleased]" : "[" + stable + "]"));
    pages.push(
        page("releases", "", next ? "Upcoming changes" : "Parchment " + stable, {
            ...render(notes.slice(notes.indexOf("\n")), "CHANGELOG.md", ref),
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
        guides: "Guides",
        api: "API reference",
        samples: "Samples",
        releases: "Releases",
        donate: "Support",
    })[kind];
export const summaryFor = (p) =>
    p.description ||
    {
        guides: "Set up Parchment in your Android app with Gradle, XML, Kotlin and Java examples.",
        api: "Browse Android collection views, adapters, layouts and the optional RecyclerView bridge.",
        samples:
            "Try Parchment on Android with local examples and follow the code behind each layout.",
        releases: "What changed in Parchment for Android.",
        donate: "Support Tinker North’s work on Parchment, a free open-source Android library.",
    }[p.kind] ||
    "Use Parchment to add snapping lists, fixed grids, mosaics and paired scrolling to an Android app.";
export const descriptionFor = (p) =>
    trimDescription((p.next ? "Parchment Next preview. " : "") + summaryFor(p));
