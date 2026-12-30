export const PRINTS = [
    {
        id: "light",
        stableId: 101,
        title: "Signal Point",
        subtitle: "Headland beacon at low mist",
        print: "light",
    },
    {
        id: "arch",
        stableId: 102,
        title: "Fog Arch",
        subtitle: "Basalt bridge above calm swell",
        print: "arch",
    },
    {
        id: "wharf",
        stableId: 103,
        title: "Red Wharf",
        subtitle: "Timber pilings at the harbor bend",
        print: "wharf",
    },
    {
        id: "spruce",
        stableId: 104,
        title: "Spruce Reach",
        subtitle: "Wind-sheared evergreens along rock",
        print: "spruce",
    },
    {
        id: "pool",
        stableId: 105,
        title: "Tide Pool",
        subtitle: "Kelp canopy and surface light",
        print: "pool",
    },
    {
        id: "stacks",
        stableId: 106,
        title: "Needle Sound",
        subtitle: "Sea stacks off the outer shoal",
        print: "stacks",
    },
];

export const GALLERY_PRINTS = [
    { id: "g1", title: "Signal Point", print: "light", ratio: 0.7 },
    { id: "g2", title: "Fog Arch Panorama", print: "arch", ratio: 1.65 },
    { id: "g3", title: "Tide Pool Descent", print: "pool", ratio: 0.55 },
    { id: "g4", title: "Red Wharf", print: "wharf", ratio: 1.35 },
    { id: "g5", title: "Spruce Reach", print: "spruce", ratio: 0.78 },
    { id: "g6", title: "Needle Sound", print: "stacks", ratio: 1.55 },
    { id: "g7", title: "Headland Mist", print: "light", ratio: 0.68 },
    { id: "g8", title: "Harbor Wall", print: "wharf", ratio: 1.25 },
];

export const CHAPTERS = [
    {
        key: 10,
        name: "Spring",
        items: [
            {
                stableId: 101,
                title: "Signal Point",
                note: "First thaw along the beacon trail",
                print: "light",
            },
            {
                stableId: 102,
                title: "Fog Arch",
                note: "Morning mist across the basalt arch",
                print: "arch",
            },
            {
                stableId: 103,
                title: "Harbor Shoal",
                note: "Quiet water before the spring tide",
                print: "wharf",
            },
        ],
    },
    {
        key: 20,
        name: "Summer",
        items: [
            {
                stableId: 201,
                title: "Kelp Canopy",
                note: "Sunlit pools along the lower shelf",
                print: "pool",
            },
            {
                stableId: 202,
                title: "Needle Sound",
                note: "Clear sightlines to the outer stacks",
                print: "stacks",
            },
            {
                stableId: 203,
                title: "Outer Point",
                note: "High noon over the granite ledge",
                print: "light",
            },
        ],
    },
    {
        key: 30,
        name: "Autumn",
        items: [
            {
                stableId: 301,
                title: "Red Wharf",
                note: "Low sun across the weathered boards",
                print: "wharf",
            },
            {
                stableId: 302,
                title: "Arch Ledge",
                note: "Turning wind around the sea bridge",
                print: "arch",
            },
            {
                stableId: 303,
                title: "Timber Break",
                note: "Storm drift piled beneath the pier",
                print: "spruce",
            },
        ],
    },
    {
        key: 40,
        name: "Winter",
        items: [
            {
                stableId: 401,
                title: "Spruce Reach",
                note: "Opening winter print on the headland",
                print: "spruce",
            },
            {
                stableId: 402,
                title: "Deep Basin",
                note: "Cold surge across the lower basin",
                print: "pool",
            },
            {
                stableId: 403,
                title: "Winter Stacks",
                note: "Gray surf climbing the outer rocks",
                print: "stacks",
            },
        ],
    },
];

export const AUTUMN_INSERT_PRINT = {
    stableId: 399,
    title: "Autumn Squall",
    note: "Inserted before Winter without losing stable IDs",
    print: "stacks",
};

export const NESTED_SHELVES = [
    { key: 10, code: "A", title: "Headland Prints", offsetSeed: 0 },
    { key: 20, code: "B", title: "Tide Pool Studies", offsetSeed: 2 },
    { key: 30, code: "C", title: "Harbor Light", offsetSeed: 4 },
    { key: 40, code: "D", title: "Fog & Reef", offsetSeed: 1 },
    { key: 50, code: "E", title: "Winter Squalls", offsetSeed: 3 },
    { key: 60, code: "F", title: "Low Tide Notes", offsetSeed: 5 },
];

export const LAB_SECTIONS = [
    {
        id: "compare-snap-paging",
        shortLabel: "Snap vs Paging",
        title: "Snap vs Paging comparison",
        group: "Paired comparisons",
        previewOnly: false,
        aliases: ["snap vs paging", "snap and paging", "center snap vs paging", "paging vs snap"],
        terms: "paired comparison swipe fling nearest card single item page clamp SnapAlignment parchment_snapToPosition parchment_isViewPager parchment_viewPagerInterval",
    },
    {
        id: "compare-parallax",
        shortLabel: "Parallax On vs Off",
        title: "Parallax On vs Off comparison",
        group: "Paired comparisons",
        previewOnly: false,
        aliases: [
            "parallax on off",
            "parallax on vs off",
            "parallax comparison",
            "paired parallax comparison",
        ],
        terms: "shared scroll position foreground background scene sizes spacing alignment ParallaxView ParallaxOptions ENDS_TOGETHER static locked setMotionEnabled reduced motion handoff",
    },
    {
        id: "lab-scrubber",
        shortLabel: "Synchronized Scrubber",
        title: "Synchronized plane and card scrubber",
        group: "Motion inspection",
        previewOnly: false,
        aliases: [
            "synchronized scrubbing",
            "synchronized scrubber",
            "frame scrubber",
            "parallax scrubber",
        ],
        terms: "direct position scrub STRIP ONE_SCENE handoff midpoint keyboard range step inspect foreground background",
    },
    {
        id: "lab-adaptive",
        shortLabel: "Adaptive 415 ↔ 416 dp",
        title: "Adaptive reflow across 415 dp and 416 dp",
        group: "Responsive layouts",
        previewOnly: false,
        aliases: ["415 dp", "416 dp", "415 416 dp", "adaptive reflow", "adaptive threshold"],
        terms: "GridView setMinLaneSize parchment_minLaneSize getResolvedLaneCount 2 lanes 3 lanes column width anchor preservation resize",
    },
    {
        id: "compare-masonry-justified",
        shortLabel: "Masonry vs Justified",
        title: "Matched Masonry vs Justified gallery",
        group: "Paired comparisons",
        previewOnly: false,
        aliases: [
            "masonry vs justified",
            "justified vs masonry",
            "masonry justified comparison",
            "photo gallery comparison",
        ],
        terms: "MasonryGridView JustifiedGridView ItemAspectRatios column packed variable heights edge to edge balanced rows aspect ratio",
    },
    {
        id: "lab-gestures-undo",
        shortLabel: "Reorder, Swipe & Undo",
        title: "Reorder, swipe-to-dismiss and undo",
        group: "Row interaction",
        previewOnly: false,
        aliases: [
            "reorder swipe undo",
            "swipe to dismiss",
            "drag to reorder",
            "undo dismiss",
            "undo",
        ],
        terms: "OnItemGestureListener canDrag canSwipe onMove onSwipe getDragHandle onDrawDropTarget IncrementalAdapter notifyItemRangeMoved notifyItemRangeRemoved notifyItemRangeInserted restore exact index",
    },
    {
        id: "lab-nested-shelves",
        shortLabel: "Nested Shelves",
        title: "Independent nested shelves retaining scroll position",
        group: "Sections and shelves",
        previewOnly: false,
        aliases: [
            "nested shelves",
            "independent shelves",
            "shelf scroll position",
            "retain shelf position",
        ],
        terms: "ShelfStateStore SharedRowPool horizontal shelf vertical feed virtualization row recycling restore independent scroll offset",
    },
    {
        id: "lab-chapter-scrubber",
        shortLabel: "Chapter Scrubber & ID Jump",
        title: "Chapter scrubber and stable-ID jump",
        group: "Navigation and indexing",
        previewOnly: false,
        aliases: [
            "chapter scrubber",
            "section scrubber",
            "stable id jump",
            "seek stable item",
            "chapter jump",
        ],
        terms: "SectionScrubber scrubToKey showPosition smoothScrollToItemId StableIdLookup SnapAlignment named chapter active section highlight",
    },
    {
        id: "android-spring-evaluation",
        shortLabel: "Android Edges & Springs",
        title: "Android edge stretch, fling friction and spring evaluation",
        group: "Platform engineering",
        previewOnly: false,
        aliases: [
            "android spring evaluation",
            "spring physics",
            "spring overscroll",
            "rubber band overscroll",
            "edge stretch evaluation",
        ],
        terms: "EdgeEffect CollectionEdgeEffectFactory setFlingFriction spline velocity-matched deceleration critically damped spring snap SpringForce SpringAnimation API 31 native stretch zero runtime dependencies",
    },
    {
        id: "lab-spatial-3d",
        shortLabel: "Spatial 3D & Card Deck",
        title: "Spatial 3D stage and swipe card deck",
        group: "3D motion and card decks",
        previewOnly: true,
        aliases: [
            "coverflow 3d lab",
            "3d spatial lab",
            "cylindrical wheel lab",
            "card cube lab",
            "book flip lab",
            "accordion fold lab",
            "helix depth lab",
            "card deck lab",
            "swipe card deck",
        ],
        terms: "SpatialMotionPolicy CardTransformPresets CardDeckTouchController parchmentSpatialMotion ParchmentMotionPresets LazyParchmentCardDeck SRC_ATOP BlendMode SrcAtop cameraDistance backface culling undo deck",
    },
    {
        id: "lab-m3-carousel",
        shortLabel: "Material 3 Carousel",
        title: "Material 3 carousel, indicators and auto-play lab",
        group: "Carousels and indicators",
        previewOnly: true,
        aliases: ["material 3 carousel", "carousel indicators", "carousel auto-play"],
        terms: "MaskedCarouselView CarouselIndicatorView CarouselAutoPlayController LazyParchmentCarousel ParchmentPageIndicator rememberParchmentAutoPlayController hero multiBrowse centeredHero uncontained fullScreen mask parallax worm expanding pill scrolling dots segmented bar",
    },
    {
        id: "lab-pinch-zoom",
        shortLabel: "Pinch-to-Zoom",
        title: "Pinch-to-zoom column tier morph lab",
        group: "Modern interactions",
        previewOnly: true,
        aliases: ["pinch to zoom lab", "column tier morph"],
        terms: "GridPinchZoomController rememberParchmentPinchZoomState parchmentPinchToZoom focal item anchor column tiers zoom in zoom out",
    },
    {
        id: "lab-drag-lasso",
        shortLabel: "2D Drag Lasso",
        title: "2D drag lasso range picker lab",
        group: "Modern interactions",
        previewOnly: true,
        aliases: ["drag lasso lab", "2d lasso lab"],
        terms: "DragRangeSelectController getCheckedItemIds parchmentDragRangeSelect long-press range select multi-select coastal tiles",
    },
    {
        id: "lab-foldable-hinge",
        shortLabel: "Foldable Hinge",
        title: "Foldable hinge split lab",
        group: "Modern interactions",
        previewOnly: true,
        aliases: ["foldable hinge lab", "hinge split lab"],
        terms: "FoldHingeBounds LocalParchmentHingeBounds ParchmentHingeBounds flat book tabletop posture vertical crease horizontal hinge pane split",
    },
    {
        id: "lab-prepend-anchor",
        shortLabel: "Prepend Anchor",
        title: "Zero-jump prepend anchor lab",
        group: "Modern interactions",
        previewOnly: true,
        aliases: ["prepend anchor lab", "zero-jump prepend lab"],
        terms: "PrependAnchorPolicy MAINTAIN_VIEWPORT_ANCHOR PIN_TOP_IF_AT_TOP ParchmentPrependAnchorPolicy onPrepend feed dispatches visual jump",
    },
    {
        id: "lab-collapsing-chrome",
        shortLabel: "Collapsing Chrome",
        title: "Collapsing hero chrome and scrubber lab",
        group: "Modern interactions",
        previewOnly: true,
        aliases: ["collapsing chrome lab", "collapsing hero chrome"],
        terms: "CollapsingChromeTracker ParchmentChromeScrollState parchmentCollapsingHeader ParchmentSectionScrubber floating action hysteresis snap nearest edge",
    },
    {
        id: "lab-million-rows",
        shortLabel: "1M-Row Jump",
        title: "One million row O(log K) jump lab",
        group: "Large-scale collections",
        previewOnly: true,
        aliases: ["million rows", "1 million rows", "million row jump"],
        terms: "ItemExtentProvider FixedItemExtentProvider ExtentSumTree SparseDeltaTree 64-bit scroll offset sparse delta patch instant jump",
    },
    {
        id: "lab-depth-parallax",
        shortLabel: "Depth Parallax",
        title: "Three-layer paired parallax depth lab",
        group: "Parallax and depth",
        previewOnly: true,
        aliases: ["depth parallax", "3-layer parallax", "three layer parallax"],
        terms: "ImageCropParallax ParchmentDepthBackdrop ParchmentParallaxStage parchmentImageParallax multi-layer far mid fore speeds reduced motion",
    },
    {
        id: "lab-tv-focus",
        shortLabel: "TV Focus",
        title: "D-pad focus across TV shelves",
        group: "TV and gamepad navigation",
        previewOnly: true,
        aliases: ["tv focus lab", "d-pad focus lab", "tv shelf focus", "gamepad navigation lab"],
        terms: "Android TV Google TV directional focus pivot alignment shelf restoration D-pad remote keyboard",
    },
    {
        id: "twin-showcase-apps",
        shortLabel: "Twin Showcases",
        title: "Twin coastal editorial showcase apps",
        group: "Sample applications",
        previewOnly: true,
        aliases: ["twin showcase", "twin showcase apps", "coastal editorial showcase"],
        terms: "sample installDebug assembleDebug Android TV gallery Compose Showcase Java Views Jetpack Native",
    },
];

export function clamp(value, min, max) {
    return Math.max(min, Math.min(max, value));
}

export function settleSnap(currentIndex, dragCards, count) {
    if (count <= 0) return 0;
    return clamp(Math.round(currentIndex + dragCards), 0, count - 1);
}

export function settlePaging(currentIndex, dragCards, count, threshold = 0.25) {
    if (count <= 0) return 0;
    if (dragCards >= threshold) return clamp(currentIndex + 1, 0, count - 1);
    if (dragCards <= -threshold) return clamp(currentIndex - 1, 0, count - 1);
    return clamp(currentIndex, 0, count - 1);
}

export function parallaxOffsets(
    progressPct,
    { fgSpan = 400, ratio = 0.55, offMode = "static" } = {},
) {
    const pct = clamp(Number(progressPct) || 0, 0, 100);
    const t = pct / 100;
    const fgPx = Math.round(fgSpan * t);
    const onBgPx = Math.round(fgSpan * ratio * t);
    const offBgPx = offMode === "locked" ? fgPx : 0;
    return {
        pct,
        fgPx,
        onBgPx,
        offBgPx,
        deltaPx: Math.abs(onBgPx - offBgPx),
        ratio,
        offMode,
    };
}

export function scrubState(progressPct, presentation = "strip", sceneCount = 4) {
    const pct = clamp(Number(progressPct) || 0, 0, 100);
    const t = pct / 100;
    const maxScene = Math.max(1, sceneCount) - 1;
    const fgSpan = 600;
    const bgSpan = 360;
    const fgPx = Math.round(fgSpan * t);
    const rawScene = t * maxScene;
    const baseScene = Math.min(maxScene, Math.floor(rawScene));
    const localFraction = rawScene - baseScene;
    const activeScene =
        presentation === "one-scene"
            ? localFraction >= 0.5 && baseScene < maxScene
                ? baseScene + 1
                : baseScene
            : Math.min(maxScene, Math.round(rawScene));
    const bgPx =
        presentation === "one-scene"
            ? Math.round((activeScene / Math.max(1, maxScene)) * bgSpan)
            : Math.round(bgSpan * t);
    return {
        frame: Math.round(pct),
        pct,
        fgPx,
        bgPx,
        activeScene,
        localFraction: Number(localFraction.toFixed(2)),
        presentation,
    };
}

export function adaptiveMetrics(
    widthDp,
    { minLane = 120, gap = 12, padding = 16, anchorIndex = 2 } = {},
) {
    const width = clamp(Math.round(Number(widthDp) || 416), 200, 700);
    const innerWidth = Math.max(1, width - 2 * padding);
    const lanes = Math.max(1, Math.floor((innerWidth + gap) / (minLane + gap)));
    const colWidthDp = Number(((innerWidth - (lanes - 1) * gap) / lanes).toFixed(1));
    const safeAnchor = Math.max(0, anchorIndex);
    const anchorRow = Math.floor(safeAnchor / lanes) + 1;
    const anchorCol = (safeAnchor % lanes) + 1;
    const threeLaneThreshold = 3 * minLane + 2 * gap + 2 * padding;
    return {
        width,
        lanes,
        colWidthDp,
        anchorRow,
        anchorCol,
        threeLaneThreshold,
        thresholdDelta: width - threeLaneThreshold,
    };
}

export function computeMasonryLayout(items, containerWidth, columns = 2, gap = 8) {
    const safeCols = Math.max(1, Math.floor(columns));
    const width = Math.max(120, containerWidth);
    const colWidth = (width - (safeCols - 1) * gap) / safeCols;
    const heights = Array(safeCols).fill(0);
    const placed = [];

    for (const item of items) {
        let bestCol = 0;
        for (let c = 1; c < safeCols; c++) {
            if (heights[c] < heights[bestCol] - 1e-6) bestCol = c;
        }
        const itemHeight = Math.round(colWidth / item.ratio);
        const y = heights[bestCol];
        const x = bestCol * (colWidth + gap);
        placed.push({
            ...item,
            col: bestCol,
            x: Number(x.toFixed(1)),
            y: Math.round(y),
            width: Number(colWidth.toFixed(1)),
            height: itemHeight,
        });
        heights[bestCol] = y + itemHeight + gap;
    }

    const finalHeights = heights.map((h) => Math.max(0, Math.round(h - (h > 0 ? gap : 0))));
    const totalHeight = Math.max(0, ...finalHeights);
    const minHeight = finalHeights.length ? Math.min(...finalHeights) : 0;
    return {
        columns: safeCols,
        colWidth: Math.round(colWidth),
        columnHeights: finalHeights,
        totalHeight,
        staggerDelta: Math.max(0, totalHeight - minHeight),
        items: placed,
    };
}

export function computeJustifiedLayout(items, containerWidth, targetHeight = 110, gap = 8) {
    const width = Math.max(140, containerWidth);
    const target = Math.max(48, targetHeight);
    const rows = [];
    let index = 0;
    let y = 0;

    while (index < items.length) {
        let rowItems = [];
        let ratioSum = 0;
        let completed = false;

        while (index < items.length) {
            const candidate = items[index];
            const nextItems = [...rowItems, candidate];
            const nextRatioSum = ratioSum + candidate.ratio;
            const gaps = (nextItems.length - 1) * gap;
            const nextHeight = (width - gaps) / nextRatioSum;

            if (rowItems.length === 0) {
                rowItems = nextItems;
                ratioSum = nextRatioSum;
                index++;
                if (nextHeight <= target) {
                    completed = true;
                    break;
                }
                continue;
            }

            const prevHeight = (width - (rowItems.length - 1) * gap) / ratioSum;
            if (nextHeight <= target) {
                const prevDiff = Math.abs(prevHeight - target);
                const nextDiff = Math.abs(nextHeight - target);
                // Equal distance includes the extra photo, matching JustifiedGridView.
                if (nextDiff <= prevDiff) {
                    rowItems = nextItems;
                    ratioSum = nextRatioSum;
                    index++;
                }
                completed = true;
                break;
            }

            rowItems = nextItems;
            ratioSum = nextRatioSum;
            index++;
        }

        const gaps = (rowItems.length - 1) * gap;
        const rowHeight = completed ? Math.round((width - gaps) / ratioSum) : Math.round(target);
        const placedRow = [];
        let x = 0;
        rowItems.forEach((item, i) => {
            const isLastCompleted = completed && i === rowItems.length - 1;
            const itemWidth = isLastCompleted
                ? Math.max(24, Math.round(width - x))
                : Math.max(24, Math.round(rowHeight * item.ratio));
            placedRow.push({
                ...item,
                row: rows.length,
                x,
                y,
                width: itemWidth,
                height: rowHeight,
            });
            x += itemWidth + gap;
        });

        rows.push({
            index: rows.length,
            height: rowHeight,
            completed,
            filledWidth: placedRow.length ? placedRow.at(-1).x + placedRow.at(-1).width : 0,
            items: placedRow,
        });
        y += rowHeight + gap;
    }

    return {
        rows,
        items: rows.flatMap((row) => row.items),
        totalHeight: Math.max(0, y - (rows.length ? gap : 0)),
    };
}

export function reorderItem(list, from, to) {
    if (from < 0 || to < 0 || from >= list.length || to >= list.length || from === to) {
        return [...list];
    }
    const next = [...list];
    const [moved] = next.splice(from, 1);
    next.splice(to, 0, moved);
    return next;
}

export function removeItemWithSnapshot(list, index) {
    if (index < 0 || index >= list.length) {
        return { items: [...list], removed: null };
    }
    const next = [...list];
    const [item] = next.splice(index, 1);
    return {
        items: next,
        removed: { item, index },
    };
}

export function restoreRemovedItem(list, snapshot) {
    if (!snapshot || !snapshot.item) return { items: [...list], index: -1 };
    const next = [...list];
    const targetIndex = clamp(snapshot.index, 0, next.length);
    next.splice(targetIndex, 0, snapshot.item);
    return { items: next, index: targetIndex };
}
