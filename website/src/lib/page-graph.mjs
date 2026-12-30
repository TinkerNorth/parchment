import types from "../data/api.json" with { type: "json" };
import memberAliases from "../data/member-aliases.json" with { type: "json" };
import examples from "../data/samples.json" with { type: "json" };
import { guideForType } from "./api.mjs";
import { source, uniqueSource } from "./git-source.mjs";
import { guides } from "./guide-catalog.mjs";
import { extractChangelogSection } from "./guides.mjs";
import { render } from "./markdown.mjs";
import { demos, motionGuide } from "./motion.mjs";
import { stable, releaseRef, nextRef, repo, slug } from "./paths.mjs";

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
function buildTrack(key) {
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
        const tvHome = sampleDemos.some((clip) => clip.id === "tv-browse")
            ? uniqueSource(ref, "sample/src/main/java/mobi/parchment/", "TvBrowseHome.java")
            : null;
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
                tvHomeSource: tvHome ? `${repo}/blob/${ref}/${tvHome}` : null,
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

const tracks = new Map();
const support = {
    next: false,
    prefix: "",
    id: "",
    kind: "donate",
    title: "Support Parchment",
    path: "donate/",
};

export function pagesFor(key) {
    if (key !== "stable" && key !== "next") throw Error("Unknown track " + key);
    if (!tracks.has(key)) {
        const pages = buildTrack(key);
        if (key === "stable") pages.push(support);
        tracks.set(key, pages);
    }
    return tracks.get(key);
}

export function allPages() {
    return [...pagesFor("stable"), ...pagesFor("next")];
}

export function otherTrackPath(page) {
    if (page.kind === "donate") return undefined;
    // The source track is a superset of published routes except for
    // the standalone Stable adapters tutorial. Never load Next to render Stable.
    if (!page.next) return page.path === "guides/adapters/" ? "next/guides/" : "next/" + page.path;
    const candidates = pagesFor("stable").filter((p) => p.kind === page.kind);
    return (candidates.find((p) => p.id === page.id) ?? candidates.find((p) => !p.id))?.path;
}
