import { pages, titleFor } from "../lib/content.mjs";
import { LAB_SECTIONS } from "../lib/lab.mjs";
import { memberAnchor, memberSignature } from "../lib/members.mjs";
import { demosForTrack } from "../lib/motion.mjs";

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
        "ParchmentCarousel",
        "CarouselStyle",
        "CarouselHostTest",
        "carousel keyboard",
        "carousel dpad",
        "ScrollToIndex",
        "parchment-bom",
    ],
    "next/guides/compose-native/": [
        "compose native",
        "parchment compose native",
        "parchment-compose-native",
        "LazyParchmentList",
        "LazyParchmentShelf",
        "LazyParchmentGrid",
        "LazyParchmentMasonryGrid",
        "LazyParchmentJustifiedGrid",
        "LazyParchmentPattern",
        "LazyParchmentCarousel",
        "LazyParchmentPager",
        "LazyParchmentCardDeck",
        "rememberParchmentState",
    ],
    "next/guides/compose-native-start/": [
        "compose native quickstart",
        "compose native tutorial",
        "jetpack compose native quickstart",
        "lazyparchment quickstart",
    ],
    "next/guides/spatial-3d/": [
        "spatial 3d tutorial",
        "3d gallery tutorial",
        "coverflow 3d tutorial",
        "build a 3d spatial gallery",
    ],
    "next/guides/card-deck/": [
        "card deck tutorial",
        "swipeable card deck",
        "swipe card deck tutorial",
        "build a swipeable card deck",
    ],
    "next/guides/m3-carousel/": [
        "m3 carousel",
        "material 3 carousel tutorial",
        "carousel tutorial",
        "masked carousel tutorial",
    ],
    "next/guides/android-tv/": [
        "android tv",
        "google tv",
        "leanback",
        "10-foot",
        "10 foot",
        "gamepad",
        "controller",
        "tv browse",
        "d-pad",
        "dpad",
        "android tv tutorial",
        "google tv tutorial",
    ],
    "next/guides/android-tv-google-tv-and-10-foot-ui/": [
        "android tv reference",
        "10-foot ui reference",
        "leanback manifest",
    ],
    "next/guides/coroutines/": [
        "coroutines",
        "kotlin flow",
        "viewport flow",
        "viewportStates",
        "awaitSmoothScrollToPosition",
        "parchment-coroutines",
    ],
    "next/guides/spatial-3d-motion-and-card-transforms/": [
        "3d spatial",
        "spatial 3d",
        "coverflow 3d",
        "cover flow 3d",
        "cylindrical wheel",
        "cylinder",
        "card cube",
        "book flip",
        "accordion fold",
        "helix depth",
        "helix",
        "card transforms",
    ],
    "next/guides/interactive-card-decks/": ["card deck", "card decks", "swipe deck"],
    "next/guides/crop-parallax-and-depth-backdrops/": [
        "crop parallax",
        "image crop parallax",
        "depth backdrops",
        "depth backdrop",
    ],
    "next/guides/foldable-hinges-and-multi-pane-grids/": [
        "foldable hinge",
        "foldable hinges",
        "fold hinge",
        "multi-pane grid",
        "book posture",
        "tabletop posture",
    ],
    "next/guides/collapsible-accordion-sections/": [
        "collapsible accordion",
        "collapsible accordions",
        "accordion sections",
        "expandable sections",
    ],
    "next/guides/collapsing-headers-and-chrome/": [
        "collapsing chrome",
        "collapsing header",
        "collapsing headers",
        "floating chrome",
    ],
    "next/guides/haptic-detents/": [
        "haptic detents",
        "haptic detent",
        "tactile detents",
        "haptics",
    ],
    "next/guides/pinch-to-zoom-grid-columns/": [
        "pinch to zoom",
        "pinch-to-zoom",
        "pinch zoom",
        "zoom grid columns",
    ],
    "next/guides/zero-jump-prepend-anchoring/": [
        "prepend anchor",
        "prepend anchoring",
        "zero jump prepend",
        "zero-jump prepend",
    ],
    "next/guides/active-playback-focus/": [
        "active playback focus",
        "playback focus",
        "video autoplay",
        "autoplay focus",
    ],
    "guides/check-multiple-rows/": ["restore checked items"],
    "guides/saving-large-selections/": ["restore checked selection"],
    "next/guides/check-multiple-rows/": [
        "drag lasso",
        "2d lasso",
        "range lasso",
        "drag range select",
        "restore checked items",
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
    coverflow: ["coverflow demo", "3d coverflow gif", "coverflow gif"],
    deck: ["card deck gif", "card deck demo", "swipe deck gif"],
    cube: ["3d cube", "cube 3d", "3d cube gif", "cube demo"],
    "carousel-m3": ["centered hero carousel", "m3 carousel gif", "expanding pill indicator"],
    "tv-browse": ["tv browse demo", "google tv demo", "android tv gif", "tv browse gif"],
};

function entries(page) {
    const { kind, title, path, prefix, group, terms, description, members, next } = page;
    const version = kind === "donate" ? "shared" : next ? "next" : "stable";
    if (!kind) {
        return demosForTrack(next).map((demo) => ({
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
            section(
                "run-the-compose-showcase",
                [
                    "Compose Showcase",
                    "Parchment Showcase",
                    "Kotlin showcase",
                    "Compose starter",
                    "Kotlin starter",
                    "ShowcaseActivity",
                    "ShowcaseScreensTest",
                    "ShowcaseEditorialParityTest",
                    "Custom Studio",
                    "engine switcher",
                ],
                "G1 G6 Nord Coastal R8 baseline profile",
            ),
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
                ["carousel TV", "TV carousel"],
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
