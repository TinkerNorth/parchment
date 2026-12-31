import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import catalog from "../src/data/search-aliases.json" with { type: "json" };
import { legacyMemberId, memberAnchor, memberSignature } from "../src/lib/members.mjs";
import { createSearchIndex, searchGroups, words } from "../src/lib/search.mjs";

const index = createSearchIndex(
    JSON.parse(readFileSync(new URL("../dist/search.json", import.meta.url), "utf8")),
);
const results = (query, version = "stable") => searchGroups(index, query, version);
const first = (query, version) => results(query, version)[0]?.items[0].path;
const allPaths = (query, version = "stable") =>
    results(query, version).flatMap((group) => group.items.map((item) => item.path));

test("every alias target is indexed and Next additions stay off Stable", () => {
    const entries = new Map(index.map(({ entry }) => [entry.path, entry]));
    for (const [path, aliases] of Object.entries({ ...catalog.pages, ...catalog.members })) {
        assert.deepEqual(entries.get(path)?.aliases, aliases, path);
    }
    for (const [path, { before = [], after = [] }] of Object.entries(catalog.nextAdditions)) {
        const shared = entries.get(path).aliases;
        const preview = entries.get("next/" + path).aliases;
        assert.deepEqual(preview, [...before, ...shared, ...after], path);
        assert.equal(new Set(preview).size, preview.length, path);
    }
    for (const [path, terms] of Object.entries(catalog.extraTerms)) {
        assert.ok(entries.get(path)?.terms.includes(terms), path);
    }
    for (const [path, sections] of Object.entries(catalog.sections)) {
        for (const { id, aliases, terms } of sections) {
            const target = path + "#" + id;
            const entry = entries.get(target);
            assert.deepEqual(entry?.aliases, aliases, target);
            assert.equal(entry.terms, terms, target);
        }
    }
    for (const [id, aliases] of Object.entries(catalog.demos)) {
        const entry = entries.get("next/#demo-" + id);
        assert.deepEqual(entry?.aliases, [...aliases, ...catalog.allDemos], id);
    }
});

test("camelCase and acronym tokenization preserves short lowercase prefixes without false splits", () => {
    assert.deepEqual(words("getView"), ["getview", "get", "view"]);
    assert.deepEqual(words("mX"), ["mx"]);
    assert.deepEqual(words("toDp"), ["todp", "to", "dp"]);
    assert.deepEqual(words("iOS"), ["ios"]);
    assert.deepEqual(words("iPhone"), ["iphone"]);
    assert.deepEqual(words("ItemAspectRatios"), ["itemaspectratios", "item", "aspect", "ratios"]);
    assert.deepEqual(words("GridView"), ["gridview", "grid", "view"]);
    assert.deepEqual(words("HTMLParser"), ["htmlparser", "html", "parser"]);
    assert.deepEqual(words("onDraw"), ["ondraw", "on", "draw"]);
    assert.deepEqual(words("smoothScrollToPosition"), [
        "smoothscrolltoposition",
        "smooth",
        "scroll",
        "to",
        "position",
    ]);
    assert.deepEqual(words("scrollByPixels"), ["scrollbypixels", "scroll", "by", "pixels"]);
    assert.deepEqual(words("iOSApp"), ["iosapp", "ios", "app"]);
    assert.deepEqual(words("iOS_style"), ["ios", "style"]);
    assert.deepEqual(words("aB"), ["ab"]);
    assert.deepEqual(words("mWidth"), ["mwidth"]);
    assert.deepEqual(words("is2D"), ["is2d", "is2", "d"]);
    assert.deepEqual(words("setX"), ["setx", "set", "x"]);
    assert.deepEqual(words("getX"), ["getx", "get", "x"]);
    assert.deepEqual(words("UTF8Encoder"), ["utf8encoder", "utf8", "encoder"]);
    assert.deepEqual(words("v2"), ["v2"]);
    assert.deepEqual(words(""), []);
});

test("Kotlin and Jetpack Compose setup prefer the active guide and keep companion checks on Next", () => {
    for (const version of ["stable", "next"]) {
        const prefix = version === "next" ? "next/" : "";
        for (const query of ["Jetpack Compose", "Kotlin", "Compose install", "Kotlin setup"]) {
            assert.equal(first(query, version), prefix + "guides/compose/", query);
        }
        for (const query of [
            "coroutines",
            "Kotlin Flow",
            "viewport flow",
            "viewportStates",
            "awaitSmoothScrollToPosition",
            "parchment-coroutines",
        ]) {
            assert.equal(first(query, version), "next/guides/coroutines/", query);
        }
        for (const query of [
            "Compose Native",
            "Parchment Native Compose",
            "parchment-compose-native",
            "LazyParchmentList",
            "LazyParchmentCardDeck",
            "rememberParchmentState",
        ]) {
            assert.equal(first(query, version), "next/guides/compose-native/", query);
        }
        assert.equal(first("parchment-bom", version), "next/guides/compose/");
        assert.equal(first("cover flow", version), prefix + "#demo-carousel");
    }
});

test("pending selection searches reach Next while exact methods stay on the active API", () => {
    const page = "next/guides/pixel-movement-and-exact-offsets/#";
    for (const version of ["stable", "next"]) {
        for (const query of [
            "setSelection before layout",
            "setSelection before first draw",
            "pending selection",
            "selection after insert",
            "selection during ID lookup",
            "setSelection callback",
        ]) {
            assert.equal(first(query, version), page + "select-a-row-before-the-first-draw", query);
        }
        for (const query of [
            "restore selection",
            "saved selection",
            "restored selection",
            "selection after recreation",
            "selection after Android recreation",
            "setSelection after rotation",
            "ImmediateRevealInstrumentedTest",
        ]) {
            assert.equal(first(query, version), page + "restore-selection-after-recreation", query);
        }
        for (const query of [
            "offscreen selection",
            "undrawn selection",
            "setSelection offscreen",
            "setSelection without snapping",
            "setSelection REPLACED",
        ]) {
            assert.equal(first(query, version), page + "selection-and-animated-scrolling", query);
        }
        for (const query of [
            "notifyDataSetInvalidated",
            "observer migration",
            "observer registration",
            "observer snapshot",
            "observer identity",
            "equal observers",
            "terminal invalidation",
            "pause layout updates",
            "adapter.unregisterDataSetObserver(layout)",
        ]) {
            assert.equal(first(query, version), "next/guides/update-data/", query);
        }
        const prefix = version === "next" ? "next/" : "";
        for (const name of ["setSelection", "scrollToPosition"]) {
            assert.equal(
                first(name, version),
                prefix + `api/AbstractAdapterView/#member-${name}-int`,
            );
        }
        assert.equal(first("adapter updates", version), prefix + "guides/update-data/");
        assert.equal(first("observer", version), prefix + "guides/independent-viewport-observers/");
        assert.equal(first("invalidation", version), prefix + "guides/update-data/");
        assert.equal(
            first("restore checked items", version),
            prefix + "guides/check-multiple-rows/",
        );
        assert.equal(
            first("restore checked IDs", version),
            prefix + "api/AbstractAdapterView/#member-restoreCheckedItemIds-long-array",
        );
        assert.equal(
            first("restore checked selection", version),
            prefix + "guides/saving-large-selections/",
        );
        assert.equal(first("ID lookup", version), prefix + "api/StableIdLookup/");
        assert.equal(
            first("ImmediateRevealTest", version),
            "next/guides/scrolling-programmatically/",
        );
    }
    assert.equal(
        first("selection stable IDs", "next"),
        page + "restore-selection-after-recreation",
    );
});

test("showcase searches reach the Next Compose Showcase without changing general results", () => {
    const showcase = "next/guides/compose/#run-the-compose-showcase";
    const queries = [
        "Compose Showcase",
        "Parchment Showcase",
        "Kotlin showcase",
        "Kotlin starter",
        "Compose starter",
        "ShowcaseActivity",
        "ShowcaseScreensTest",
        "ShowcaseEditorialParityTest",
        "Custom Studio",
        "engine switcher",
    ];
    for (const version of ["stable", "next"]) {
        const prefix = version === "next" ? "next/" : "";
        for (const query of queries) {
            assert.equal(first(query, version), showcase, `${query} (${version})`);
        }
        assert.equal(first("shelf", version), prefix + "demos/#lab-nested-shelves");
        for (const query of ["Compose", "Kotlin", "ParchmentShelf", "AndroidView"]) {
            assert.equal(first(query, version), prefix + "guides/compose/", query);
        }
    }
});

test("Next-only 3D spatial, interaction, foldable, and playback guides are discoverable from either track", () => {
    const cases = [
        [
            "next/guides/spatial-3d-motion-and-card-transforms/",
            [
                "3d spatial",
                "coverflow 3d",
                "cylindrical wheel",
                "card cube",
                "book flip",
                "accordion fold",
                "helix depth",
            ],
        ],
        ["next/guides/interactive-card-decks/", ["card deck", "swipe deck"]],
        ["next/guides/crop-parallax-and-depth-backdrops/", ["crop parallax", "depth backdrops"]],
        [
            "next/guides/foldable-hinges-and-multi-pane-grids/",
            ["foldable hinge", "book posture", "tabletop posture"],
        ],
        [
            "next/guides/collapsible-accordion-sections/",
            ["collapsible accordion", "accordion sections"],
        ],
        [
            "next/guides/collapsing-headers-and-chrome/",
            ["collapsing chrome", "collapsing header", "floating chrome"],
        ],
        ["next/guides/haptic-detents/", ["haptic detents", "tactile detents"]],
        [
            "next/guides/pinch-to-zoom-grid-columns/",
            ["pinch to zoom", "pinch-to-zoom", "pinch zoom"],
        ],
        ["next/guides/zero-jump-prepend-anchoring/", ["prepend anchor", "zero-jump prepend"]],
        [
            "next/guides/active-playback-focus/",
            ["active playback focus", "playback focus", "video autoplay"],
        ],
        ["next/guides/check-multiple-rows/", ["drag lasso", "2d lasso", "lasso selection"]],
    ];
    for (const version of ["stable", "next"]) {
        for (const [expectedPath, queries] of cases) {
            for (const query of queries) {
                assert.equal(first(query, version), expectedPath, `${query} (${version})`);
            }
        }
    }
});

test("mosaic performance searches reach the Next workload from either track", () => {
    const workload = "next/guides/compose/#check-the-sparse-mosaic-workload";
    for (const version of ["stable", "next"]) {
        for (const query of [
            "Compose performance",
            "Compose benchmark",
            "sparse mosaic",
            "mosaic trial",
            "mosaic performance",
            "performance evidence",
            "Compose performance evidence",
            "mosaic recording",
            "check_mosaic_recording.py",
            "settled navigation",
            "settled launch",
            "MosaicReady",
            "check_mosaic_settled.py",
            "check_mosaic_telemetry.py",
            "telemetry_runs",
            "mosaic_pairs.py",
            "paired mosaic blocks",
            "SparseMosaicTest",
            "MosaicTelemetry",
            "mosaic_schedule.py",
        ]) {
            assert.equal(first(query, version), workload, `${query} (${version})`);
        }
        const prefix = version === "next" ? "next/" : "";
        assert.equal(first("mosaic", version), prefix + "#demo-mosaic");
        assert.equal(
            first("settled", version),
            prefix + "guides/current-target-and-settled-items/",
        );
        assert.equal(
            first("ready", version),
            version === "stable"
                ? "guides/update-data/"
                : "next/guides/spatial-3d-motion-and-card-transforms/",
        );
    }
});

test("Android TV and Google TV searches route to the dedicated Next TV tutorial while preserving gallery check queries", () => {
    const tvGuide = "next/guides/android-tv/";
    const tvGallery = "next/guides/compose/#check-the-gallery-on-android-tv";
    for (const version of ["stable", "next"]) {
        for (const query of [
            "Android TV",
            "Google TV",
            "Leanback",
            "10-foot",
            "gamepad",
            "controller",
            "TV browse",
            "D-pad",
            "dpad",
        ]) {
            assert.equal(first(query, version), tvGuide, `${query} (${version})`);
        }
        for (const query of [
            "carousel TV",
            "TV carousel",
            "GalleryComparisonTest",
            "NestedVerticalListTest",
        ]) {
            assert.equal(first(query, version), tvGallery, `${query} (${version})`);
        }
    }
});

test("mosaic restoration searches reach the Next loading steps from either track", () => {
    const restore = "next/guides/compose/#restore-a-mosaic-after-loading";
    for (const version of ["stable", "next"]) {
        for (const query of [
            "loading mosaic",
            "empty mosaic",
            "mosaic empty snapshot",
            "reattachment",
            "mosaic reattachment",
            "MosaicMutationTest",
        ]) {
            assert.equal(first(query, version), restore, `${query} (${version})`);
        }
    }
});

test("Android carousel host searches reach the Next Compose guide from either track", () => {
    for (const version of ["stable", "next"]) {
        for (const query of ["ParchmentCarousel", "CarouselStyle", "CarouselHostTest"]) {
            assert.equal(first(query, version), "next/guides/compose/", `${query} (${version})`);
        }
    }
});

test("carousel keyboard and index searches reach the Next gallery from either track", () => {
    for (const version of ["stable", "next"]) {
        for (const query of ["carousel keyboard", "carousel dpad", "ScrollToIndex"]) {
            assert.equal(first(query, version), "next/guides/compose/", query);
        }
    }
});

test("gallery searches reach the Next comparison without displacing general layout guides", () => {
    const guide = "next/guides/compose/";
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        for (const query of [
            "gallery launch",
            "GalleryLaunchTest",
            "masonry-compose",
            "masonry-views",
            "masonry RTL",
            "scrolled masonry",
            "ScrolledMasonryTest",
            "MasonryAccessibilityTest",
            "masonry accessibility",
            "Compose masonry",
        ]) {
            assert.equal(first(query, version), guide + "#compare-masonry-after-scrolling", query);
        }
        assert.equal(
            first("accessibility", version),
            prefix + "guides/navigate-by-accessibility-heading/",
            `accessibility (${version})`,
        );
        for (const query of [
            "scrolled justified",
            "Compose justified rows",
            "ScrolledJustifiedTest",
        ]) {
            assert.equal(first(query, version), guide + "#scroll-justified-rows", query);
        }
        for (const query of ["masonry", "justified"]) {
            assert.equal(first(query, version), prefix + "demos/#compare-masonry-justified");
        }
        assert.equal(first("masonry grid", version), prefix + "guides/masonry-photo-grids/");
        assert.equal(first("justified rows", version), prefix + "guides/justified-photo-rows/");
    }
});

test("intent aliases prefer the active release, preserve Next-only ranking, and avoid false substring matches", () => {
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        const carouselGroups = results("carousel", version);
        assert.deepEqual(
            carouselGroups.map((group) => group.version),
            version === "stable" ? ["stable", "next"] : ["next", "stable"],
        );
        assert.equal(carouselGroups[0].items[0].path, prefix + "#demo-carousel");
        assert.ok(
            carouselGroups[0].items.some(
                (item) => item.path === prefix + "guides/masked-photo-carousels/",
            ),
        );
        assert.ok(
            carouselGroups[0].items.some(
                (item) => item.path === prefix + "api/MaskedCarouselView/",
            ),
        );

        for (const [query, id] of [
            ["carrousel", "carousel"],
            ["masked carousel", "carousel"],
            ["edge stretch", "stretch"],
            ["overscroll", "stretch"],
            ["over-scroll", "stretch"],
            ["bounce", "stretch"],
            ["bouncing", "stretch"],
            ["spring", "stretch"],
            ["iOS bounce", "stretch"],
            ["iOS-like scrolling", "stretch"],
            ["headers", "pinned"],
            ["sticky", "pinned"],
            ["pinned headers", "pinned"],
        ]) {
            assert.equal(first(query, version), prefix + "#demo-" + id, `${query} (${version})`);
        }

        for (const query of ["iOS", "ios", "iPhone"]) {
            const paths = allPaths(query, version);
            assert.deepEqual(
                paths,
                version === "stable"
                    ? ["#demo-stretch", "next/#demo-stretch"]
                    : ["next/#demo-stretch", "#demo-stretch"],
                `${query} (${version})`,
            );
            assert.ok(
                !paths.some((path) => path.includes("ItemAspectRatios")),
                `${query} must never match ItemAspectRatios`,
            );
        }

        for (const query of ["AndroidView", "Compose interop", "native Compose"]) {
            assert.equal(first(query, version), prefix + "guides/compose/", query);
        }

        const osPaths = allPaths("os", version);
        assert.ok(
            !osPaths.includes("#demo-stretch") && !osPaths.includes("next/#demo-stretch"),
            `"os" must not match Edge stretch (${version})`,
        );
    }

    // Real Next-only setup title outranks incidental stable prose; publishToMavenLocal is strictly Next-only.
    const nextSetupGroups = results("Try the source build", "stable");
    assert.deepEqual(
        nextSetupGroups.map((group) => group.version),
        ["next", "stable"],
    );
    assert.equal(nextSetupGroups[0].items[0].path, "next/guides/start/");

    const mavenLocalGroups = results("publishToMavenLocal", "stable");
    assert.deepEqual(
        mavenLocalGroups.map((group) => group.version),
        ["next"],
    );
    assert.equal(mavenLocalGroups[0].items[0].path, "next/guides/start/");

    // Synthetic Next-only exact intent still outranks incidental stable prose.
    const synthetic = createSearchIndex([
        {
            version: "stable",
            path: "guides/paging/",
            kind: "Guide",
            title: "Paging",
            group: "Guides",
            terms: "Unlike a future prism deck, paging advances one card at a time.",
        },
        {
            version: "next",
            path: "next/#demo-prism",
            kind: "Demo",
            title: "Prism",
            group: "Preview demo",
            aliases: ["prism deck"],
            terms: "Future prism deck motion preview.",
        },
    ]);
    const syntheticGroups = searchGroups(synthetic, "prism deck", "stable");
    assert.deepEqual(
        syntheticGroups.map((group) => group.version),
        ["next", "stable"],
    );
    assert.equal(syntheticGroups[0].items[0].path, "next/#demo-prism");
});

test("sticky and overscroll surface demos together with their pinned-header and edge-effect docs and APIs", () => {
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        const stickyPaths = allPaths("sticky", version);
        assert.equal(stickyPaths[0], prefix + "#demo-pinned", `sticky demo first (${version})`);
        assert.ok(
            stickyPaths.includes(prefix + "guides/pin-a-section-heading/"),
            `sticky includes pin-a-section-heading guide (${version})`,
        );
        assert.ok(
            stickyPaths.includes(prefix + "api/SectionLayout/"),
            `sticky includes SectionLayout API (${version})`,
        );
        assert.ok(
            stickyPaths.includes(prefix + "api/SectionLayout/#member-withPinnedHeader-int"),
            `sticky includes withPinnedHeader member (${version})`,
        );

        const overscrollPaths = allPaths("overscroll", version);
        assert.equal(
            overscrollPaths[0],
            prefix + "#demo-stretch",
            `overscroll demo first (${version})`,
        );
        assert.ok(
            overscrollPaths.includes(prefix + "guides/finite-edges-and-fling-friction/"),
            `overscroll includes edge guide (${version})`,
        );
        assert.ok(
            overscrollPaths.includes(prefix + "api/CollectionEdgeEffectFactory/"),
            `overscroll includes CollectionEdgeEffectFactory API (${version})`,
        );
        assert.ok(
            overscrollPaths.includes(
                prefix + "api/AbstractAdapterView/#member-setOverScrollMode-int",
            ),
            `overscroll includes setOverScrollMode member (${version})`,
        );
    }
});

test("shared support page ranks cleanly in a neutral shared group on both tracks", () => {
    for (const version of ["stable", "next"]) {
        for (const query of ["donate", "sponsor"]) {
            const groups = results(query, version);
            assert.deepEqual(
                groups.map((group) => group.version),
                ["shared"],
                `${query} (${version})`,
            );
            assert.deepEqual(
                groups[0].items.map((item) => item.path),
                ["donate/"],
                `${query} (${version})`,
            );
        }

        const supportGroups = results("support", version);
        assert.equal(supportGroups[0].version, "shared", `support top group (${version})`);
        assert.equal(supportGroups[0].items[0].path, "donate/", `support top path (${version})`);
        assert.equal(
            supportGroups[1].version,
            version,
            `StagedAdapter.supportsAsyncPreparation label match follows shared on active track (${version})`,
        );
        assert.equal(
            supportGroups[1].items[0].path,
            (version === "next" ? "next/" : "") +
                "api/StagedAdapter/#member-supportsAsyncPreparation",
            `support active-track label match (${version})`,
        );

        const supportParchmentGroups = results("support parchment", version);
        assert.equal(
            supportParchmentGroups[0].version,
            "shared",
            `support parchment top group (${version})`,
        );
        assert.equal(
            supportParchmentGroups[0].items[0].path,
            "donate/",
            `support parchment top path (${version})`,
        );
        assert.equal(
            supportParchmentGroups[1].version,
            version,
            `equal-rank tie after shared prefers active track (${version})`,
        );

        const parchmentGroups = results("parchment", version);
        assert.deepEqual(
            parchmentGroups.map((group) => group.version),
            version === "stable" ? ["stable", "shared", "next"] : ["next", "shared", "stable"],
            `3-way equal-rank tie places active track before shared before other (${version})`,
        );
        assert.equal(
            new Set(parchmentGroups.map((group) => group.rank)).size,
            1,
            `parchment 3-way tie must have equal group rank (${version})`,
        );
    }
});

test("common tasks and shared demos prefer the requested release on a tie", () => {
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        for (const [query, path] of [
            ["  QUICK-start ", "guides/start/"],
            ["install", "guides/start/"],
            ["RecyclerView", "guides/bridge/"],
            ["paired parallax", "guides/paired-parallax/"],
            ["observe", "guides/scroll-listener/"],
            ["parallax", "#demo-depth"],
            ["paralax", "#demo-depth"],
            ["layers GIF", "#demo-parallax"],
            ["mosaic", "#demo-mosaic"],
            ["snapping", "#demo-snap"],
            ["paging", "#demo-paging"],
            ["scenes", "#demo-scenes"],
            ["infinite", "#demo-loop"],
            ["submitList", "api/AsyncListAdapter/#member-submitList-List-extends-T"],
        ]) {
            assert.equal(first(query, version), prefix + path, `${query} (${version})`);
        }
        assert.equal(
            first("grid", version),
            version === "stable" ? "guides/grid/" : "next/guides/adaptive/",
            `grid (${version})`,
        );
        assert.equal(
            first("rows", version),
            version === "stable" ? "guides/adapters/" : "next/guides/update-data/",
            `rows (${version})`,
        );
        for (const query of ["gif", "GIF", "GIFs"]) {
            const gifs = results(query, version);
            assert.equal(gifs[0].version, version, `${query} prefers ${version}`);
            assert.equal(gifs.length, 2, `${query} returns both release tracks (${version})`);
            assert.ok(
                gifs.flatMap((group) => group.items).every((item) => item.kind === "Demo"),
                `${query} returns only Demo entries (${version})`,
            );
        }
        for (const empty of ["", "   "]) {
            const suggestions = results(empty, version);
            assert.equal(suggestions.length, 1);
            assert.equal(suggestions[0].version, version);
            assert.ok(
                suggestions[0].items.every((item) => item.path.startsWith(prefix + "guides/")),
            );
        }
        for (const punctuation of ["..", "---", "()"]) {
            assert.deepEqual(results(punctuation, version), [], punctuation);
        }
    }
});

test("common stable single-word queries are never hijacked on stable by Next-only bare method names", () => {
    for (const query of [
        "grid",
        "rows",
        "observe",
        "list",
        "snap",
        "page",
        "gap",
        "margin",
        "divider",
        "pool",
        "section",
    ]) {
        const groups = results(query, "stable");
        assert.equal(groups[0]?.version, "stable", `"${query}" must lead with stable on /`);
    }
});

test("type names, constructors, qualified overloads and camel-case prefixes resolve separately", () => {
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        assert.equal(first("GridView", version), prefix + "api/GridView/");
        assert.equal(
            first("GridView(Context,AttributeSet)", version),
            prefix + "api/GridView/#member-GridView-Context-AttributeSet",
        );
        assert.equal(first("section", version), prefix + "demos/#lab-chapter-scrubber");
        assert.equal(first("SectionAdapter", version), prefix + "api/SectionAdapter/");
        assert.equal(first("Builder", version), prefix + "api/ParallaxOptions.Builder/");
        assert.equal(
            first("SectionScrubber.Section(long, String, int)", version),
            prefix + "api/SectionScrubber.Section/#member-Section-long-String-int",
        );
        assert.equal(
            first("SectionLayout.grid", version),
            prefix + "api/SectionLayout/#member-grid-int",
        );
        assert.equal(
            first("SectionLayout.rows", version),
            prefix + "api/SectionLayout/#member-rows",
        );
        assert.equal(
            first("RecyclerTileExposure.observe", version),
            prefix +
                "api/RecyclerTileExposure/#member-observe-RecyclerView-double-long-OnTileExposureListener",
        );
        assert.equal(
            first("scrollByPixels", version),
            prefix + "api/AbstractAdapterView/#member-scrollByPixels-int",
        );
        for (const query of [
            "setMinLaneSize",
            "GridView.setMinLaneSize",
            "set min lane",
            "setminlan",
        ]) {
            assert.equal(
                first(query, version),
                prefix + "api/GridView/#member-setMinLaneSize-int",
                `${query} (${version})`,
            );
        }
        assert.equal(
            first("withPinnedHeader", version),
            prefix + "api/SectionLayout/#member-withPinnedHeader-int",
        );
        assert.equal(
            first("smoothScrollToPosition(int)", version),
            prefix + "api/AbstractAdapterView/#member-smoothScrollToPosition-int",
        );
        assert.equal(
            first("AbstractAdapterView.smoothScrollToPosition(int, ScrollCompletion)", version),
            prefix + "api/AbstractAdapterView/#member-smoothScrollToPosition-int-ScrollCompletion",
        );
        assert.equal(
            first("UNKNOWN_SCROLL_OFFSET", version),
            prefix + "api/AbstractAdapterView/#field-UNKNOWN_SCROLL_OFFSET",
        );
        assert.equal(
            first("isCheckedItemRestoreRequired", version),
            prefix + "api/AbstractAdapterView/#member-isCheckedItemRestoreRequired",
        );
        assert.equal(
            first("restoreCheckedItemIds", version),
            prefix + "api/AbstractAdapterView/#member-restoreCheckedItemIds-long-array",
        );
    }
});

test("Preview XML attributes, values and declarations return only Next results from either track", () => {
    const indicator = "next/api/CarouselIndicatorView/";
    const style = indicator + "#attr-parchment_indicatorStyle";
    const preset = "next/api/MaskedCarouselView/#attr-parchment_carouselPreset";
    for (const version of ["stable", "next"]) {
        function expectPreview(query, path) {
            const groups = results(query, version);
            const message = `${query} (${version})`;
            assert.deepEqual(
                groups.map((group) => group.version),
                ["next"],
                message,
            );
            assert.equal(groups[0].items[0].path, path, message);
        }
        for (const name of [
            "indicatorStyle",
            "indicatorActiveColor",
            "indicatorInactiveColor",
            "indicatorDotSize",
            "indicatorDotSpacing",
            "indicatorPillWidthMultiplier",
            "indicatorMaxVisibleDots",
            "indicatorCircular",
        ]) {
            const path = indicator + "#attr-parchment_" + name;
            for (const query of [name, "parchment_" + name, "app:parchment_" + name]) {
                expectPreview(query, path);
            }
        }
        for (const value of ["expandingPill", "scrollingDots", "segmentedBar"]) {
            expectPreview(value, style);
        }
        for (const value of ["centeredHero", "fullScreen"]) {
            expectPreview(value, preset);
        }
        expectPreview("CarouselIndicatorView", indicator);
        expectPreview("CarouselIndicatorView.Style", "next/api/CarouselIndicatorView.Style/");
        expectPreview(
            "AbstractAdapterView.setFoldHingeBounds(FoldHingeBounds)",
            "next/api/AbstractAdapterView/#member-setFoldHingeBounds-FoldHingeBounds",
        );
    }
});

test("XML attributes and newly reachable contracts are indexed on both tracks with active-version preference", () => {
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        const minLaneGroups = results("parchment_minLaneSize", version);
        assert.deepEqual(
            minLaneGroups.map((group) => group.version),
            version === "stable" ? ["stable", "next"] : ["next", "stable"],
        );
        assert.equal(minLaneGroups[0].items[0].kind, "XML");
        assert.equal(
            minLaneGroups[0].items[0].path,
            prefix + "api/GridView/#attr-parchment_minLaneSize",
        );

        assert.equal(
            first("minLaneSize", version),
            prefix + "api/GridView/#attr-parchment_minLaneSize",
        );
        assert.equal(
            first("app:parchment_snapPosition", version),
            prefix + "api/ListView/#attr-parchment_snapPosition",
        );
        assert.equal(
            first("multiBrowse", version),
            prefix + "api/MaskedCarouselView/#attr-parchment_carouselPreset",
        );

        for (const attr of [
            "parchment_minLaneSize",
            "parchment_targetRowHeight",
            "parchment_carouselPreset",
            "parchment_preferredCardWidth",
            "parchment_useLogicalDirection",
            "parchment_reverseLayout",
            "parchment_stackFromEnd",
            "parchment_alignCircularItems",
        ]) {
            const matched = results(attr, version);
            assert.equal(matched[0].version, version, `${attr} prefers ${version}`);
            assert.equal(matched[0].items[0].kind, "XML", `${attr} (${version})`);
            assert.equal(matched[0].items[0].title, attr, `${attr} (${version})`);
        }

        assert.equal(
            first("MasonryItemAspectRatios", version),
            prefix + "api/MasonryItemAspectRatios/",
        );
        assert.equal(
            first("NestedFlingConnection", version),
            prefix + "api/NestedFlingConnection/",
        );
        assert.equal(
            first("ParallaxOptions.Curve", version),
            prefix + "api/ParallaxOptions.Curve/",
        );
    }
});

test("member links depend on names and argument types and never collide between fields and zero-arg methods", () => {
    assert.equal(memberSignature("public static final int COUNT"), "COUNT");
    assert.equal(memberSignature("public List<Grid> getItems()"), "getItems()");
    assert.equal(
        memberAnchor("public void jump(int)"),
        memberAnchor("protected final boolean jump(int)"),
    );
    assert.notEqual(memberAnchor("public void jump()"), memberAnchor("public void jump(int)"));
    assert.equal(memberAnchor("public void jump()"), "member-jump");
    assert.equal(memberAnchor("public static final int jump"), "field-jump");
    assert.notEqual(
        memberAnchor("public static final int jump"),
        memberAnchor("public void jump()"),
    );
    assert.equal(
        legacyMemberId(["field-jump", "member-jump"], "public static final int jump"),
        "member-0",
    );
    assert.equal(legacyMemberId(["field-jump", "member-jump"], "public void jump()"), "member-1");
    assert.equal(legacyMemberId(["field-jump"], "public void missing()"), undefined);
    assert.notEqual(memberAnchor("public void jump(int)"), memberAnchor("public void jump(int[])"));
    assert.equal(memberAnchor("public void jump(int...)"), memberAnchor("public void jump(int[])"));
    assert.equal(memberAnchor("public void grid(int[][])"), "member-grid-int-array-array");
    assert.notEqual(
        memberAnchor("public void grid(int[])"),
        memberAnchor("public void grid(int[][])"),
    );
    assert.equal(
        memberAnchor("public void submitList(List<? extends T>)"),
        "member-submitList-List-extends-T",
    );
    assert.equal(
        memberAnchor(
            "public SectionAdapter(int, SectionAdapter.StableIdMode, SectionAdapter.ViewTypeMode)",
        ),
        "member-SectionAdapter-int-SectionAdapter-StableIdMode-SectionAdapter-ViewTypeMode",
    );
});

test("interactive motion lab comparisons and spring evaluation are discoverable with version-accurate grouping", () => {
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        assert.equal(first("snap vs paging", version), prefix + "demos/#compare-snap-paging");
        assert.equal(first("parallax on off", version), prefix + "demos/#compare-parallax");
        assert.equal(first("synchronized scrubber", version), prefix + "demos/#lab-scrubber");
        assert.equal(first("undo", version), prefix + "demos/#lab-gestures-undo");
        assert.equal(
            first("android spring evaluation", version),
            prefix + "demos/#android-spring-evaluation",
        );

        assert.equal(
            first("masonry vs justified", version),
            prefix + "demos/#compare-masonry-justified",
        );
        assert.equal(first("nested shelves", version), prefix + "demos/#lab-nested-shelves");
        assert.equal(first("chapter scrubber", version), prefix + "demos/#lab-chapter-scrubber");
        assert.equal(first("stable id jump", version), prefix + "demos/#lab-chapter-scrubber");
        assert.equal(first("416 dp", version), prefix + "demos/#lab-adaptive");

        // "spring" keeps Edge stretch first while also surfacing the honest spring evaluation.
        const springPaths = allPaths("spring", version);
        assert.equal(
            springPaths[0],
            prefix + "#demo-stretch",
            `spring leads with stretch (${version})`,
        );
        assert.ok(
            springPaths.includes(prefix + "demos/#android-spring-evaluation"),
            `spring surfaces honest spring evaluation (${version})`,
        );
    }
});

test("Next-only Motion Lab queries resolve to next/demos/#... without polluting stable or hijacking existing results", () => {
    const nextLabQueries = [
        ["swipe card deck", "next/demos/#lab-spatial-3d"],
        ["coverflow 3d lab", "next/demos/#lab-spatial-3d"],
        ["material 3 carousel", "next/demos/#lab-m3-carousel"],
        ["carousel indicators", "next/demos/#lab-m3-carousel"],
        ["pinch to zoom lab", "next/demos/#lab-pinch-zoom"],
        ["drag lasso lab", "next/demos/#lab-drag-lasso"],
        ["foldable hinge lab", "next/demos/#lab-foldable-hinge"],
        ["prepend anchor lab", "next/demos/#lab-prepend-anchor"],
        ["collapsing chrome lab", "next/demos/#lab-collapsing-chrome"],
        ["million rows", "next/demos/#lab-million-rows"],
        ["depth parallax", "next/demos/#lab-depth-parallax"],
        ["tv focus lab", "next/demos/#lab-tv-focus"],
        ["twin showcase", "next/demos/#twin-showcase-apps"],
    ];

    const nextOnlyDemoFragments = new Set(nextLabQueries.map(([, p]) => p.slice("next/".length)));

    for (const [query, expectedPath] of nextLabQueries) {
        assert.equal(first(query, "next"), expectedPath, `${query} (next)`);
        const nextGroups = results(query, "next");
        assert.equal(nextGroups[0]?.version, "next", `${query} leads with next group on next`);

        // Stable track never exposes Next-only lab fragments under stable demos/.
        const stableGroups = results(query, "stable");
        const stableOnlyPaths = stableGroups
            .filter((g) => g.version === "stable")
            .flatMap((g) => g.items.map((item) => item.path));
        for (const path of stableOnlyPaths) {
            assert.ok(
                !nextOnlyDemoFragments.has(path),
                `Stable search for "${query}" must not include Next-only lab fragment ${path}`,
            );
        }
        assert.ok(
            allPaths(query, "stable").includes(expectedPath),
            `Stable search for "${query}" can still discover ${expectedPath} in the Next group`,
        );
    }

    // Existing guides, demos, and APIs must keep top rank on both tracks.
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        assert.equal(first("carousel", version), prefix + "#demo-carousel");
        assert.equal(first("parallax", version), prefix + "#demo-depth");
        assert.equal(
            first("Compose Showcase", version),
            "next/guides/compose/#run-the-compose-showcase",
        );
        assert.equal(
            first("coverflow 3d", version),
            "next/guides/spatial-3d-motion-and-card-transforms/",
        );
        assert.equal(first("card deck", version), "next/guides/interactive-card-decks/");
        assert.equal(
            first("foldable hinge", version),
            "next/guides/foldable-hinges-and-multi-pane-grids/",
        );
        assert.equal(first("prepend anchor", version), "next/guides/zero-jump-prepend-anchoring/");
        assert.equal(
            first("collapsing chrome", version),
            "next/guides/collapsing-headers-and-chrome/",
        );
        assert.equal(first("pinch to zoom", version), "next/guides/pinch-to-zoom-grid-columns/");
        assert.equal(first("drag lasso", version), "next/guides/check-multiple-rows/");
    }
});
