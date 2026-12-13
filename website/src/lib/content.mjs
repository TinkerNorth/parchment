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
            const link = url.startsWith("/")
                ? to(url)
                : new URL(url, repo + "/blob/" + ref + "/" + file).href;
            child.attrSet("href", link);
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
const guideFor = {
    "Survey index": "pixel-movement-and-exact-offsets",
    "Coastal dispatches": "update-data",
    "Row recycling": "row-resources",
    "Scroll listener": "scroll-listener",
    "Archive prints": "update-data",
    "Compose shelves": "compose",
    "Espresso actions": "testing",
    "Coastal shelves": "remember-an-independently-scrolling-shelf",
    "Gallery sections": "different-layouts-in-one-collection",
    "Order & direction": "horizontal-reading-direction",
    "Fragment pages and tabs": "fragment-pages-and-tabs",
    "Pixel controls": "pixel-movement-and-exact-offsets",
    "Adaptive grid": "adaptive",
    "Paging and placeholders": "bridge",
    "Build and install": "start",
};
function guides(next, ref) {
    const items = [];
    function put(id, title, group, body, file = "", anchor = "") {
        const text = body.trim();
        if (!text) return;
        const description = textOf(text.split("\n\n")[0]).replace(/\s+/g, " ");
        items.push({
            id,
            title,
            group,
            ...render(text, file, ref),
            description: description.slice(0, 245),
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
            : guideFor[sample.title] || allGuides.find((x) => x.related?.[1] === sample.title)?.id;
        pages.push(
            page("samples", id, sample.title, {
                demo,
                group: sample.topic,
                description: sample.detail,
                terms: sample.terms,
                source: sample.source,
                photo: next ? shots[sample.title] : null,
                guide: allGuides.find((x) => x.id === guide)?.id || "exploring-the-sample-app",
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
export const descriptionFor = (p) =>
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
