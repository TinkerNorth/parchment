const examples = {
    start: ["ListView"],
    "the-inherited-adapterview-surface": ["AbstractAdapterView"],
    "xml-attributes": ["GridSpanSizeLookup"],
    "masonry-photo-grids": ["MasonryGridView", "MasonryItemAspectRatios"],
    "justified-photo-rows": ["JustifiedGridView", "ItemAspectRatios"],
    "masked-photo-carousels": [
        "MaskedCarouselView",
        "MaskedCarouselView.Preset",
        "MaskedCarouselView.OnCarouselItemMaskListener",
        "CarouselMaskAware",
        "CarouselIndicatorView",
        "CarouselIndicatorView.Style",
        "CarouselAutoPlayController",
        "CarouselAutoPlayController.LoopMode",
        "CarouselAutoPlayController.OnAutoPlayProgressListener",
        "BlurEffects",
        "BlurEffects.DownsampledBlur",
    ],
    "spatial-3d-motion-and-card-transforms": [
        "ItemMotionPolicy",
        "ItemMotionPose",
        "SpatialMotionPolicy",
        "MotionTransform3D",
        "CardTransformPresets",
    ],
    "interactive-card-decks": [
        "CardDeckTouchController",
        "CardDeckTouchController.SwipeDirection",
        "CardDeckTouchController.DismissedCard",
        "CardDeckTouchController.OnSwipeProgressListener",
        "CardDeckTouchController.OnCardDismissedListener",
        "CardDeckTouchController.OnCardUndoListener",
        "CardDeckTouchController.OnCardFocusListener",
    ],
    "crop-parallax-and-depth-backdrops": [
        "ImageCropParallax",
        "DepthBackdropLayer",
        "DepthBackdropRenderer",
    ],
    "foldable-hinges-and-multi-pane-grids": ["FoldHingeBounds", "HingeSpanPolicy"],
    "collapsible-accordion-sections": ["SectionAdapter.CollapseMode"],
    "collapsing-headers-and-chrome": [
        "CollapsingChromeTracker",
        "CollapsingChromeTracker.OnChromeStateChangedListener",
    ],
    "different-layouts-in-one-collection": ["SectionLayout", "SectionLayoutLookup"],
    "give-a-chapter-a-header-footer-and-background": ["SectionDecoration", "SectionDrawBounds"],
    "scrub-to-a-named-chapter": [
        "SectionScrubber",
        "SectionScrubber.Section",
        "SectionScrubber.OnSectionScrubListener",
    ],
    "remember-an-independently-scrolling-shelf": ["ShelfStateStore"],
    "paired-parallax": [
        "ParallaxView",
        "ParallaxSceneMap",
        "ParallaxOptions",
        "ParallaxOptions.Builder",
        "ParallaxOptions.Presentation",
        "ParallaxOptions.Alignment",
        "ParallaxOptions.Edges",
        "ParallaxOptions.Gravity",
        "ParallaxOptions.Fallback",
        "ParallaxOptions.Seam",
        "ParallaxOptions.Interior",
        "ParallaxOptions.Curve",
    ],
    "update-data": [
        "SectionAdapter",
        "SectionAdapter.StableIdMode",
        "SectionAdapter.ViewTypeMode",
        "ItemContentAdapter",
        "SharedRowPool",
        "SharedRowPoolProvider",
    ],
    "adapter-updates-and-reuse": [
        "TypedViewFactory",
        "StagedAdapter",
        "AsyncPoolWarmer",
        "WorkingRangeTier",
        "WorkingRangeSpec",
        "WorkingRangeSpec.Builder",
        "WorkingRangeSnapshot",
        "OnWorkingRangeListener",
        "WorkingRangeSubscription",
    ],
    "row-resources": ["PooledRowLayout", "RowLifecycle"],
    "lists-with-known-variable-row-sizes": ["ItemExtentProvider", "FixedItemExtentProvider"],
    snapping: ["SnapAlignment", "MagneticSnapPolicy", "ScrollAnimator"],
    "haptic-detents": [
        "HapticDetentType",
        "HapticDetentConfig",
        "HapticDetentConfig.Builder",
        "HapticDetentController",
    ],
    "check-multiple-rows": [
        "AbstractAdapterView.OnCheckedItemsChangedListener",
        "CheckedItems",
        "DragRangeSelectController",
        "DragRangeSelectController.OnRangeSelectListener",
    ],
    "pinch-to-zoom-grid-columns": [
        "GridPinchZoomController",
        "GridPinchZoomController.OnColumnTierChangedListener",
        "GridPinchZoomController.OnPinchProgressListener",
    ],
    "zero-jump-prepend-anchoring": ["PrependAnchorPolicy", "OnPrependAnchorListener"],
    "active-playback-focus": [
        "PlaybackFocusConfig",
        "PlaybackFocusConfig.Builder",
        "OnActivePlaybackItemListener",
        "PlaybackEligibilityPredicate",
        "ActivePlaybackFocusController",
    ],
    "finite-edges-and-fling-friction": [
        "CollectionEdgeEffectFactory",
        "WorkloadHintSink",
        "WorkloadHintSink.Reason",
        "AdpfWorkloadHintSink",
    ],
    "scroll-listener": ["OnScrollListener", "ScrollState"],
    "current-target-and-settled-items": ["ScrollItemState"],
    "completion-for-an-animated-request": ["ScrollCompletion", "ScrollCompletion.Outcome"],
    "independent-viewport-observers": ["OnViewportChangedListener", "ViewportState"],
    "tile-visibility-and-dwell": [
        "OnTileExposureListener",
        "TileExposure",
        "TileExposureSubscription",
        "RecyclerTileExposure",
    ],
    "upcoming-media": [
        "OnUpcomingMediaListener",
        "MediaTarget",
        "MediaForecastSubscription",
        "RecyclerUpcomingMedia",
    ],
    bridge: [
        "PatternLayoutManager",
        "PatternSnapHelper",
        "NestedFlingConnection",
        "AndroidXNestedFling",
    ],
    "androidx-foreground": ["RecyclerParallaxView"],
    "seeking-an-item-by-id": ["StableIdLookup"],
    "loading-an-empty-result-and-retry": ["OnItemGestureListener"],
};

const versioned = {
    GridView: ["grid", "adaptive"],
    GridPatternView: ["grid", "grid"],
    GridPatternItemDefinition: ["grid", "grid"],
    GridPatternGroupDefinition: ["grid", "grid"],
    AsyncListAdapter: ["adapters", "update-data"],
    IncrementalAdapter: ["adapters", "update-data"],
};

const guides = new Map(
    Object.entries(examples).flatMap(([guide, types]) => types.map((type) => [type, guide])),
);

export function guideForType(name, next) {
    const guide = versioned[name]?.[next ? 1 : 0] ?? guides.get(name);
    if (!guide) throw new Error("Missing example for " + name);
    const anchor = {
        AndroidXNestedFling: next
            ? "using-an-androidx-parent-with-a-parchment-child"
            : "share-a-fling-with-a-scrolling-parent",
        NestedFlingConnection: next
            ? "using-an-androidx-parent-with-a-parchment-child"
            : "share-a-fling-with-a-scrolling-parent",
        AsyncListAdapter: next ? "asynchronous-snapshots" : "submit-snapshots-from-a-repository",
        GridPatternView: "give-the-first-place-a-larger-tile",
        GridPatternItemDefinition: "give-the-first-place-a-larger-tile",
        GridPatternGroupDefinition: "give-the-first-place-a-larger-tile",
        GridSpanSizeLookup: "per-item-spans",
        ItemContentAdapter: "preparing-expensive-row-content",
        OnItemGestureListener: "row-gestures",
        SectionAdapter: "combining-adapters",
        "SectionAdapter.StableIdMode": "combining-adapters",
        "SectionAdapter.ViewTypeMode": "combining-adapters",
        SharedRowPool: "share-compatible-rows-between-shelves",
        SharedRowPoolProvider: "share-compatible-rows-between-shelves",
    }[name];
    return guide + "/" + (anchor ? "#" + anchor : "");
}
