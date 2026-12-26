import { pages, titleFor } from "../lib/content.mjs";
import { LAB_SECTIONS } from "../lib/lab.mjs";
import { memberAnchor, memberSignature } from "../lib/members.mjs";
import { demos } from "../lib/motion.mjs";

const composeAliases = [
    "androidview",
    "compose interop",
    "native compose",
    "jetpack compose",
    "compose install",
    "kotlin",
    "kotlin setup",
];
const aliases = {
    "guides/start/": [
        "getting started",
        "quick start",
        "quickstart",
        "install",
        "install parchment",
        "installation",
        "setup",
        "set up your app",
        "gradle dependency",
        "add parchment",
    ],
    "guides/grid/": ["grid", "grids"],
    "guides/adaptive/": ["adaptive grid", "grid", "grids"],
    "guides/adapters/": ["rows"],
    "guides/compose/": composeAliases,
    "next/guides/compose/": [
        ...composeAliases,
        "coroutines",
        "kotlin flow",
        "viewport flow",
        "ParchmentCarousel",
        "CarouselStyle",
        "CarouselHostTest",
        "carousel keyboard",
        "d-pad",
        "dpad",
        "ScrollToIndex",
    ],
    "guides/update-data/": ["rows"],
    "next/guides/update-data/": [
        "rows",
        "observer migration",
        "observer registration",
        "observer snapshot",
        "observer identity",
        "equal observers",
        "pause layout updates",
        "notifyDataSetInvalidated",
    ],
    "next/guides/scrolling-programmatically/": ["ImmediateRevealTest"],
    "guides/scroll-listener/": ["observe"],
    "guides/bridge/": [
        "recyclerview",
        "recyclerview bridge",
        "use recyclerview",
        "androidx bridge",
        "recycler view",
    ],
    "guides/pin-a-section-heading/": ["sticky header", "sticky headers", "pinned header"],
    "guides/finite-edges-and-fling-friction/": ["overscroll behavior", "android edge effect"],
    "api/GridView/": ["grid", "grids"],
    "api/SectionLayout/": ["sticky header layout", "pinned header layout"],
    "api/CollectionEdgeEffectFactory/": ["overscroll edge effect", "edge effect factory"],
    "releases/": ["changelog", "change log", "release notes", "releases"],
    "demos/": ["motion lab", "interactive lab", "interactive comparisons", "comparison lab"],
    "donate/": ["donate", "donations", "sponsor", "support"],
};
// Use body terms for phrases that should preserve the active track on a single-word search.
const extraTerms = {
    "next/guides/update-data/": "terminal invalidation",
};
const memberAliases = {
    "api/SectionLayout/#member-withPinnedHeader-int": ["sticky header", "sticky headers"],
    "api/AbstractAdapterView/#member-setOverScrollMode-int": ["overscroll mode"],
    "api/AbstractAdapterView/#member-setEdgeEffectFactory-CollectionEdgeEffectFactory": [
        "overscroll edge effect",
    ],
};
const demoAliases = {
    depth: ["paralax", "parralax", "parallax scrolling", "vertical parallax"],
    carousel: ["masked carousel", "carrousel", "carousels", "cover flow"],
    stretch: [
        "overscroll",
        "over scroll",
        "edge effect",
        "spring",
        "spring back",
        "bounce",
        "bouncing",
        "rubber band",
        "rubberband",
        "iOS",
        "iOS style",
        "iOS like",
        "iPhone",
    ],
    loop: ["infinite", "endless", "circular", "looping"],
    parallax: ["layered", "parallax layers", "horizontal parallax"],
    mosaic: ["pattern grid", "tile grid"],
    snap: ["snapping", "center snap", "centre snap"],
    paging: ["pager", "pagination", "page snapping"],
    pinned: ["sticky", "sticky headers", "pinned", "pinned headers"],
    scenes: ["scene handoff", "scene transitions"],
};

function entries(page) {
    const { kind, title, path, prefix, group, terms, description, members, next } = page;
    const version = kind === "donate" ? "shared" : next ? "next" : "stable";
    if (!kind) {
        return demos
            .filter((demo) => next || !demo.preview)
            .map((demo) => ({
                version,
                path: prefix + "#demo-" + demo.id,
                kind: "Demo",
                title: demo.label,
                group: demo.id === "stretch" ? "Native Android 12+ overscroll" : demo.title,
                aliases: [
                    ...(demoAliases[demo.id] || []),
                    "gif",
                    "gifs",
                    "demo",
                    "demos",
                    "animation",
                    "animations",
                ],
                terms:
                    "Android scrolling download animated GIF video motion " +
                    demo.title +
                    " " +
                    demo.description,
            }));
    }
    const entry = {
        version,
        path,
        kind: titleFor(kind),
        title,
        group,
        aliases: aliases[path] ?? aliases[path.slice(prefix.length)],
        terms: [!members && terms, description, extraTerms[path]].filter(Boolean).join(" "),
    };
    if (kind === "demos") {
        const sectionEntries = LAB_SECTIONS.filter((section) => next || !section.previewOnly).map(
            (section) => ({
                version,
                path: path + "#" + section.id,
                kind: "Lab",
                title: section.title,
                group: section.group,
                aliases: section.aliases,
                terms: section.terms,
            }),
        );
        return [entry, ...sectionEntries];
    }
    function section(id, aliases, terms) {
        const { name } = page.outline.find((heading) => heading.id === id);
        return {
            version,
            path: path + "#" + id,
            kind: entry.kind,
            title: name,
            group: title,
            aliases,
            terms,
        };
    }
    if (path === "next/guides/pixel-movement-and-exact-offsets/") {
        return [
            entry,
            section(
                "select-a-row-before-the-first-draw",
                [
                    "setSelection before layout",
                    "setSelection before first draw",
                    "pending selection",
                    "selection after insert",
                    "setSelection callback",
                ],
                "during ID lookup",
            ),
            section(
                "restore-selection-after-recreation",
                [
                    "restore selection",
                    "saved selection",
                    "restored selection",
                    "setSelection after rotation",
                    "restore selected row",
                ],
                "Android stable IDs saveHierarchyState restoreHierarchyState ImmediateRevealInstrumentedTest",
            ),
            section(
                "selection-and-animated-scrolling",
                ["offscreen selection", "undrawn selection", "setSelection without snapping"],
                "REPLACED",
            ),
        ];
    }
    if (path === "next/guides/compose/") {
        return [
            entry,
            section("launch-the-kotlin-shelf", [
                "Kotlin starter",
                "Compose starter",
                "Print shelf",
                "StarterActivity",
                "StarterActivityTest",
                "Add print",
            ]),
            section("compare-masonry-after-scrolling", [
                "gallery launch",
                "GalleryLaunchTest",
                "masonry-compose",
                "masonry-views",
                "masonry RTL",
                "scrolled masonry",
                "ScrolledMasonryTest",
                "MasonryAccessibilityTest",
                "masonry accessibility",
            ]),
            section("scroll-justified-rows", [
                "Compose justified rows",
                "scrolled justified",
                "ScrolledJustifiedTest",
            ]),
            section(
                "check-the-sparse-mosaic-workload",
                [
                    "Compose performance",
                    "Compose benchmark",
                    "sparse mosaic",
                    "mosaic trial",
                    "SparseMosaicTest",
                    "MosaicTelemetry",
                    "mosaic_schedule.py",
                    "check_mosaic_settled.py",
                    "check_mosaic_telemetry.py",
                    "telemetry_runs",
                    "mosaic_pairs.py",
                    "paired mosaic blocks",
                    "mosaicready",
                ],
                "evidence check_mosaic_recording.py navigation launch",
            ),
            section(
                "check-the-gallery-on-android-tv",
                ["carousel TV"],
                "GalleryComparisonTest NestedVerticalListTest",
            ),
            section(
                "restore-a-mosaic-after-loading",
                ["empty mosaic", "mosaic reattachment"],
                "snapshot MosaicMutationTest",
            ),
        ];
    }
    if (!members) return [entry];
    return [
        entry,
        ...members.map((member) => {
            const anchor = memberAnchor(member);
            const target = path + "#" + anchor;
            return {
                version,
                path: target,
                kind: "Member",
                title: memberSignature(member),
                group: title,
                aliases: memberAliases[target.slice(prefix.length)],
                terms: page.methodDescriptions[member],
            };
        }),
        ...Object.entries(page.attributes || {}).map(([name, attribute]) => ({
            version,
            path: path + "#attr-" + name,
            kind: "XML",
            title: name,
            aliases: [
                "app:" + name,
                name.slice("parchment_".length),
                ...Object.keys(attribute.values).filter((value) => /[a-z][A-Z]/.test(value)),
            ],
            group: title,
            terms: [
                "XML",
                attribute.format,
                attribute.description,
                ...(page.attributeConsumers?.[name] || attribute.styleables),
                ...Object.keys(attribute.values),
            ].join(" "),
        })),
    ];
}

export function GET() {
    return Response.json(pages.flatMap(entries));
}
