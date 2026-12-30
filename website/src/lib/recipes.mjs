import { readFileSync } from "node:fs";
import { source, uniqueSource } from "./git-source.mjs";
import { repo } from "./paths.mjs";

const studies = {
    depth: {
        rows: ["sheet", "note"],
        paired: true,
        apis: ["ParallaxView", "ParallaxOptions.Builder", "ParallaxSceneMap", "ListView"],
        highlights: [
            "setOptions",
            "Presentation.ONE_SCENE",
            "ParallaxSceneMap.byPosition",
            "Fallback.MEASURE",
            'parchment_orientation="vertical"',
        ],
        intro: "Give three foreground notes the same oversized background sheet. Drag up until the third note arrives: the background travels more slowly because the sheet has less distance to cover.",
        check: "The foreground plane owns touch, focus, and accessibility while the background stays decorative, so keep essential text and actions on the foreground list. ParallaxSceneMap.byPosition(intArrayOf(0, 0, 0)) maps all three notes to sheet zero; default Alignment.SNAP uses the center reading line for free scrolling, and finite-edge clamping stops background travel at the sheet’s top and bottom boundaries so no empty gutter appears. Update the positional map whenever correspondence changes, and supply exact extents via ItemExtentProvider instead of Fallback.MEASURE on large variable-height lists.",
    },
    parallax: {
        rows: ["print", "caption"],
        paired: true,
        apis: ["ParallaxView", "ParallaxOptions.Builder", "ListView"],
        highlights: [
            "setOptions",
            "Presentation.STRIP",
            "Alignment.CENTER",
            "Edges.ENDS_TOGETHER",
            'parchment_orientation="horizontal"',
        ],
        intro: "Place a horizontal strip of shorter prints beneath wider captions. Drag the first caption left and watch each paired landmark meet on the center line.",
        check: "Use the same number of landmarks on both tracks so unequal widths create the speed difference. Alignment.CENTER meets each pair on the horizontal center line while Edges.ENDS_TOGETHER holds both finite strips together at their first and last stops. Across a resize or rotation, ParallaxView recomputes landmark travel from the updated viewport and item extents so the unequal-width tracks stay synchronized without drift. Keep interactive controls on the foreground plane, and provide exact extents via ItemExtentProvider for large lists.",
    },
    scenes: {
        rows: ["print", "caption"],
        paired: true,
        apis: ["ParallaxView", "ParallaxOptions.Builder", "ListView"],
        highlights: [
            "setOptions",
            "Presentation.ONE_SCENE",
            "handoff(0.5)",
            "Fallback.MEASURE",
            'parchment_orientation="horizontal"',
        ],
        intro: "Slide the horizontal captions slowly. Only one background scene is visible at a time, switching cleanly at the midpoint between neighboring captions.",
        check: "Presentation.ONE_SCENE isolates the active background scene and handoff(0.5) cuts to the next scene halfway between neighboring captions. Keep text, actions, and accessibility focus in the foreground plane; with reduced motion or setMotionEnabled(false), the view holds a static pose and still cuts cleanly at the midpoint. To build a contact-sheet background, swap the background ListView for a GridPatternView where each complete group counts as one scene. For large lists, supply exact extents via ItemExtentProvider instead of Fallback.MEASURE.",
    },
    loop: {
        rows: ["card"],
        paired: false,
        apis: ["ListView", "AbstractAdapterView"],
        highlights: [
            'parchment_isCircularScroll="true"',
            'parchment_alignCircularItems="true"',
            'parchment_orientation="horizontal"',
            'parchment_cellSpacing="8dp"',
        ],
        intro: "Move forward past the sixth card. Cove follows Pier across the seam without jumping back or duplicating the adapter data.",
        check: 'Circular scrolling wraps inside the layout engine without leaking wrapped coordinates: getFirstVisiblePosition(), getLastVisiblePosition(), item IDs, and accessibility row indices always report real finite adapter positions, so across the seam the first visible index can exceed the last. Supply enough items to fill the viewport because a small dataset can leave trailing space or have nowhere to wrap; use a finite list whenever readers need a clear end. Add parchment_alignCircularItems="true" with snapping to align cards on a chosen reading line across the seam.',
    },
    snap: {
        rows: ["card"],
        paired: false,
        apis: ["ListView", "AbstractAdapterView", "SnapAlignment"],
        highlights: [
            'parchment_snapToPosition="true"',
            'parchment_snapPosition="center"',
            'parchment_cellSpacing="8dp"',
        ],
        intro: "Drag halfway between two horizontal cards and release. The nearest card settles on the center line while neighboring prints stay visible.",
        check: 'With parchment_snapToPosition="true" and parchment_snapPosition="center", the first and last finite cards can travel all the way to the center line. Add parchment_scrollWithinContent="true" to keep finite content inside the viewport so the first card rests at the start edge and the last card rests at the end edge instead. Snapping controls resting alignment across fling speeds; to advance strictly one item per swipe, use the paging example.',
    },
    paging: {
        rows: ["page"],
        paired: false,
        apis: ["ListView", "AbstractAdapterView"],
        highlights: [
            'parchment_isViewPager="true"',
            'parchment_viewPagerInterval="1"',
            'parchment_snapToPosition="true"',
            'parchment_snapPosition="start"',
        ],
        intro: "Swipe up from Cove. Each vertical fling advances exactly one card and settles Fog Arch at the top edge with the next card peeking underneath.",
        check: 'Setting parchment_viewPagerInterval="1" advances one cell per gesture and stops at the finite start and end of the adapter unless parchment_isCircularScroll="true" is enabled. Add parchment_scrollWithinContent="true" when you want the final card to stop flush with the trailing edge instead of scrolling to the start snap line. Change parchment_viewPagerInterval to viewport to step by whole visible screenfuls: a short last page stops cleanly at the end rather than overshooting.',
    },
    mosaic: {
        rows: ["card"],
        paired: false,
        apis: ["GridPatternView", "GridPatternItemDefinition", "GridPatternGroupDefinition"],
        highlights: [
            "addGridPatternGroupDefinition",
            "GridPatternItemDefinition(top, left, height, width)",
            'parchment_orientation="horizontal"',
            'parchment_ratio="1.0"',
        ],
        intro: "Run a horizontal mosaic with two alternating groups: a 2×2 hero tile beside two stacked 1×1 tiles, followed by a vertical pair of 1×1 tiles that keeps the same unit scale.",
        check: "Each GridPatternItemDefinition(top, left, height, width) counts in zero-based grid units from the group’s top-left corner. Because motion_mosaic.xml scrolls horizontally, height is the cross axis (2 units tall): Group 2 transposes its pair to (0, 0, 1, 1) and (1, 0, 1, 1)—incrementing top rather than left—so both tiles stack vertically at the same 1×1 unit size instead of inflating to full viewport height. Group 1 consumes three records and Group 2 consumes two, so the sixth card (Pier) starts the next repeat. Register every group before attaching the adapter.",
    },
    carousel: {
        rows: ["card"],
        paired: false,
        apis: ["MaskedCarouselView", "MaskedCarouselView.Preset"],
        highlights: [
            'parchment_carouselPreset="hero"',
            'parchment_preferredCardWidth="224dp"',
            'parchment_cellSpacing="8dp"',
            "setPreset",
        ],
        intro: "Drag the narrow neighboring preview into the hero slot. The mask opens while the card keeps its full measured layout without text reflow.",
        check: "MaskedCarouselView measures each card at its full hero width and clips the exposed slice around the horizontal center so text wraps remain stable during a drag. Touch hit-testing, keyboard focus, and accessibility bounds follow the exposed clipped region, so place interactive controls near the horizontal center if they should remain reachable in the preview sliver. Near the end of the finite strip, the preview shifts to the leading side so the final card opens fully. Switch to multiBrowse for multiple large cards on wider screens; narrow viewports fall back to one.",
    },
    stretch: {
        rows: ["tile"],
        paired: false,
        apis: ["GridView", "AbstractAdapterView", "CollectionEdgeEffectFactory"],
        highlights: [
            'android:overScrollMode="always"',
            'parchment_orientation="vertical"',
            'parchment_numberOfViewsPerCell="2"',
            "setEdgeEffectFactory",
        ],
        intro: "Pull down past the first row of the finite two-column vertical grid and release. Android 12 and later stretch the grid and spring it back at rest.",
        check: "Set android:overScrollMode to always to draw edge feedback even when content fits, ifContentScrolls to show it only when the grid can scroll, or never to disable it. Inside a nested scrolling parent, leftover drag distance hands off to the parent before the child stretches, and an accepting nested fling connection can consume remaining fling velocity. Android 12+ renders native EdgeEffect stretch (older releases show a glow) while respecting system animation settings—this is Android’s native edge response, not iOS rubber-band bounce or off-edge momentum.",
    },
    pinned: {
        rows: ["heading", "tile"],
        paired: false,
        apis: ["GridPatternView", "SectionAdapter", "SectionLayout", "SectionLayoutLookup"],
        highlights: [
            "SectionLayout.grid(2).withPinnedHeader(height)",
            "setSectionLayoutLookup",
            "SectionAdapter.insertSection",
        ],
        intro: "Scroll down through the East coast tiles. East coast stays pinned at the top until West coast arrives and pushes it out of the way.",
        check: "The first item in each chapter adapter is a real heading view measured against the available viewport width so multiline titles keep their true height. Accessibility services identify it as a heading and the collection exposes Next chapter and Previous chapter actions to jump directly between non-empty chapter titles. When items are inserted into or removed from a chapter adapter, SectionAdapter recalculates section ranges so the pinned header tracks the updated chapter bounds cleanly. Re-measure and reinstall the lookup if host width or font scale changes.",
    },
    coverflow: {
        preview: true,
        className: "CoverFlow",
        layout: "coverflow",
        rows: ["card"],
        paired: false,
        apis: ["ListView", "CardTransformPresets", "SpatialMotionPolicy"],
        highlights: [
            "CardTransformPresets.coverFlow3D()",
            "setItemMotionPolicy",
            "setGpuWorkloadHintsEnabled(true)",
            'parchment_snapPosition="center"',
        ],
        intro: "Swipe horizontally across the centered cards. Side cards angle inward around the vertical axis with depth dimming while the focal print lifts in front.",
        check: 'Keep android:clipChildren="false" and android:clipToPadding="false" on the ListView so 3D-tilted card corners never clip against parent padding. CardTransformPresets.coverFlow3D() writes into a reused MotionTransform3D container with zero per-frame allocations, uses clipped SRC_OVER shading for supported outlines and SRC_ATOP for transparent cutouts, routes touch hits by sibling zOrder, and falls back to flat neutral identity transforms whenever system reduced motion is enabled.',
    },
    deck: {
        preview: true,
        className: "Deck",
        layout: "deck",
        rows: ["card"],
        paired: false,
        apis: ["ListView", "CardTransformPresets", "CardDeckTouchController"],
        highlights: [
            "CardTransformPresets.cardDeckStack()",
            "CardDeckTouchController",
            "setAllowedDirections(true, true, true, false)",
            "undoLastDismiss()",
        ],
        intro: "Drag the front card left, right, or up to peel and dismiss it while the next card scales up underneath, or tap a peeking card behind it to bring it forward.",
        check: "CardDeckTouchController only intercepts gestures after pointer travel passes touch slop along an allowed axis, so buttons inside the top card remain clickable without triggering accidental swipes. Swipes released below the 0.38 dismiss threshold snap back with a critically damped zero-overshoot spring, dismissed entries push onto an O(1) bounded undo stack (default capacity 64), TalkBack exposes directional dismiss and undo actions automatically, and calling detach() in onDestroy() releases host listeners cleanly.",
    },
    cube: {
        preview: true,
        className: "Cube",
        layout: "cube",
        rows: ["card"],
        paired: false,
        apis: ["ListView", "CardTransformPresets", "SpatialMotionPolicy"],
        highlights: [
            "CardTransformPresets.cardCube()",
            "setItemMotionPolicy",
            'parchment_cellSpacing="0dp"',
            'parchment_snapPosition="center"',
        ],
        intro: "Drag horizontally between neighboring cards to rotate them 90 degrees around their shared edge like adjacent faces of a 3D cube.",
        check: "Use zero cell spacing and unclipped children so neighboring card faces meet cleanly at the shared hinge seam without gaps or corner clipping. MotionTransform3D scales camera distance with display density squared and enforces minimum view-extent clearance so wide faces never clip into the camera plane. Under reduced motion, cardCube() automatically drops to flat neutral scrolling.",
    },
    "carousel-m3": {
        preview: true,
        className: "CarouselM3",
        layout: "carousel_m3",
        rows: ["card"],
        paired: false,
        apis: ["MaskedCarouselView", "MaskedCarouselView.Preset", "CarouselIndicatorView"],
        highlights: [
            "MaskedCarouselView.Preset.CENTERED_HERO",
            "setCircularScroll(true)",
            "setItemMaskParallaxFactor(MASK_PARALLAX_FACTOR)",
            "CarouselIndicatorView.Style.EXPANDING_PILL",
        ],
        intro: "Swipe through the circular Centered Hero strip. The active card stays framed by symmetric previews with inner mask parallax while the expanding pill indicator tracks scroll progress.",
        check: "MaskedCarouselView clips each full-width card so its text stays in place as the preview opens. The AGSL mask needs API 33+, a positive corner radius, hardware acceleration, no software layer on the carousel or any ancestor, and successful shader compilation. The default policy prefers outlines on TVs, on low-RAM devices and during moderate or severe thermal throttling. You can override the preference with setHardwareShaderMaskingEnabled(true). Check isHardwareShaderMaskingActive() for the result. When the shader is unavailable or disabled, the carousel uses outline clipping on hardware and path clipping on software canvases. Detach the indicator in onDestroy().",
    },
    "tv-browse": {
        preview: true,
        className: "TvBrowse",
        layout: "tv_browse",
        rows: ["tv_card"],
        paired: false,
        apis: [
            "ListView",
            "ShelfStateStore",
            "SharedRowPool",
            "SharedRowPoolProvider",
            "SnapAlignment",
            "PlaybackFocusConfig",
        ],
        highlights: [
            "SnapAlignment.keyline(TV_KEYLINE_FRACTION, 0)",
            "shelves.bind(FEATURED_RAIL_ID, rail, adapter, true)",
            "SharedRowPoolProvider",
            "PlaybackFocusConfig.Builder().preferFocusedItem(true)",
            'android:paddingStart="48dp"',
            'android:focusable="true"',
        ],
        intro: "This example builds one horizontal rail of text cards. Use the D-pad to move focus along the rail. The 16% keyline sets the target for the focused card. To show a preview like the one in the video, update your artwork or player in the empty playback callback.",
        check: 'Keep android:clipChildren="false" and android:clipToPadding="false" with 48dp horizontal and 27dp vertical overscan padding so focused TV cards have room to grow. If you add more rails, give each one a distinct shelf ID and share the ShelfStateStore to remember focus per rail. Use ShelfStateStore.bind(..., true) to reuse detached views across compatible rails sharing a SharedRowPool. PlaybackFocusConfig.Builder().preferFocusedItem(true) prioritizes the focused card in non-touch TV mode while honoring dwellMillis. Close both ActivePlaybackFocusController and SharedRowPool in onDestroy().',
    },
};

const sampleBase = "sample/src/main/java/mobi/parchment/";
const parallaxWalkPatterns = [/private void installNativeWalk\(/, /private void showWalk\(/];
const walkSourceConfigs = {
    "tide-pool-descent": [
        {
            name: "ParallaxGalleryActivity",
            patterns: parallaxWalkPatterns,
            note: "Attach both adapters and apply options",
        },
        {
            name: "AtlasWalk",
            patterns: [/^    SOUNDINGS\(/],
            note: "Configure ONE_SCENE and SNAP alignment for Tide pool descent",
        },
        {
            name: "AtlasAdapter",
            patterns: [/public int getItemExtent\(/],
            note: "Bind each scene and compute oversized depth extents",
        },
    ],
    "headland-passage": [
        {
            name: "ParallaxGalleryActivity",
            patterns: parallaxWalkPatterns,
            note: "Attach both adapters and apply options",
        },
        {
            name: "AtlasWalk",
            patterns: [/^    PASSAGE\(/],
            note: "Configure STRIP, CENTER alignment, and ENDS_TOGETHER",
        },
        {
            name: "AtlasAdapter",
            patterns: [/public int getItemExtent\(/],
            note: "Bind each scene and supply unequal caption and print widths",
        },
    ],
    "contact-sheets": [
        {
            name: "ParallaxGalleryActivity",
            patterns: parallaxWalkPatterns,
            note: "Install the collage pattern, attach both adapters, and apply options",
        },
        {
            name: "AtlasWalk",
            patterns: [/^    CONTACT_SHEETS\(/],
            note: "Configure ONE_SCENE handoff for Contact sheets",
        },
        {
            name: "AtlasAdapter",
            patterns: [/public int getItemExtent\(/],
            note: "Bind captions and collage scenes",
        },
    ],
    "collectors-notes": [
        {
            name: "ParallaxGalleryActivity",
            patterns: parallaxWalkPatterns,
            note: "Install the field notes pattern, attach both adapters, and apply options",
        },
        {
            name: "AtlasWalk",
            patterns: [/^    FIELD_CARDS\(/],
            note: "Configure STRIP, START alignment, and ENDS_TOGETHER for Collector’s notes",
        },
        {
            name: "AtlasAdapter",
            patterns: [/public int getItemExtent\(/],
            note: "Bind patterned notes and compute matching print extents",
        },
        {
            name: "FieldNotesPattern",
            patterns: [/static void addTo\(/],
            note: "Define the foreground note pattern and print height calculation",
        },
    ],
};

function anchorLine(ref, file, patterns) {
    const lines = source(ref, file).split("\n");
    for (const pattern of patterns) {
        const index = lines.findIndex((line) => pattern.test(line));
        if (index !== -1) return index + 1;
    }
    throw Error(`Missing source anchor ${patterns.join(" | ")} in ${ref}:${file}`);
}

export function pairedSourcesFor(sampleId, ref) {
    const entries = walkSourceConfigs[sampleId];
    if (!entries) return [];
    return entries.map(({ name, patterns, note }) => {
        const file = uniqueSource(ref, sampleBase, name + ".java");
        const line = anchorLine(ref, file, patterns);
        return {
            name: name + ".java",
            href: `${repo}/blob/${ref}/${file}#L${line}`,
            note,
        };
    });
}

const read = (file) => {
    const directory = file.endsWith(".kt") ? "recipes/com/example/coast" : "recipes";
    return readFileSync(`${directory}/${file}`, "utf8").trimEnd();
};

export function recipeFor(id, sampleId, ref, next) {
    const study = studies[id];
    if (!study) throw Error(`Unknown motion recipe "${id}"`);
    if (study.preview && !next) {
        throw Error(`Preview-only motion recipe "${id}" cannot render on the stable track`);
    }
    const name = study.className || id[0].toUpperCase() + id.slice(1);
    const layout = study.layout || id.replaceAll("-", "_");
    const files = [layout, ...study.rows].map((key) => "motion_" + key + ".xml");
    const activities = [name + "Activity.kt", name + "JavaActivity.java"];
    return {
        intro: study.intro,
        check: study.check,
        paired: study.paired,
        apis: next && study.nextApis ? study.nextApis : study.apis,
        highlights: next && study.nextHighlights ? study.nextHighlights : study.highlights,
        files: [...files, ...activities].map((path) => ({
            name: path.endsWith(".xml") ? "res/layout/" + path : path,
            code: read(path),
        })),
        sources: study.paired ? pairedSourcesFor(sampleId, ref) : [],
    };
}
