"""Supported entry points and short contracts for the website's curated Java reference.

A selector matches a field, a method family or one overload by short parameter types.
Protected hooks require the full signature. None shows a declaration without a separate explanation.
"""
from dataclasses import dataclass, field
from typing import Dict, Optional


@dataclass(frozen=True)
class Entry:
    group: str
    blurb: str
    contracts: Dict[str, Optional[str]]
    stable: bool = False
    next_blurb: str = ""
    next_contracts: Dict[str, Optional[str]] = field(default_factory=dict)


LAYOUT = "Layouts"
SECTIONS = "Sections and shelves"
PARALLAX = "Parallax"
ADAPTERS = "Adapters and recycling"
MOTION = "Scrolling and input"
MEDIA = "Visibility and media"
BRIDGE = "RecyclerView bridge"
ADPF = "ADPF companion"

DIRECTION = {
    "setUseLogicalDirection": "Follow Android’s layout direction for horizontal content and reading lines.",
    "setReverseLayout": "Reverse the physical order while preserving adapter positions and item identities.",
    "setStackFromEnd": "Start a fresh viewport at the final item. This does not reverse the item order.",
}
SNAP = {
    **DIRECTION,
    "setSnapAlignment": "Set a reading line for the cell. Pass null to restore the configured snap rule.",
    "smoothScrollToItemId(long, SnapAlignment)":
        "Seek a stable ID. Pass null for the current snap rule. A missing ID leaves an active seek running.",
    "smoothScrollToItemId(long, SnapAlignment, ScrollCompletion)":
        "Follow the same stable item through a reorder. Each accepted request reports one outcome.",
}
VIEWPORT = {
    "setFocusAlignment": "Align the focused descendant on the padded scroll axis. Pass null to clear the line.",
    "getViewportState": "Read a snapshot of the committed geometry and motion, including idle layout changes.",
    "addOnViewportChangedListener": "Observe changes from scrolling, relayout and resize independently of other subscribers.",
    "removeOnViewportChangedListener": "Pass the same listener instance that was registered.",
    "getScrollOffsetPixels": "Read the exact signed offset, or UNKNOWN_SCROLL_OFFSET when the origin is unavailable.",
    "scrollToPositionWithOffset": "Place the item at a signed pixel distance from the padded top or left. Content bounds can limit travel.",
}
MODE = {
    "setOptions": "Apply an immutable set of presentation and scene mapping rules.",
    "getOptions": "Read the current placement policies and scene map.",
    "setMotionEnabled": "Disable interpolation to keep each scene still until handoff. System motion preferences still apply.",
}
LOOKUP = "Return the current position of a stable ID, or −1 when the ID is absent."
CHAPTERS = "Restart the pattern at strictly increasing adapter positions. Position zero is implicit."
OBSERVE = "Report continuous visibility using a minimum visible fraction and dwell time in milliseconds. Close the subscription when finished."
FORECAST = "Observe upcoming stable items and their target sizes. Close the subscription when the screen stops using it."
PROGRAMMATIC_VIEW = (
    "Choose the scroll axis and default snap rule without XML. "
    "Passing null for the context, orientation or snap position throws NullPointerException."
)

CATALOG = {
    "ListView": Entry(
        LAYOUT, "Build a list or shelf and optionally follow new rows near the end.",
        {
            "ListView": None,
            "ListView(Context)": "Start with a vertical list. Use the XML orientation attribute for a horizontal shelf.",
            **SNAP,
            "setFollowTailThreshold":
                "Follow appended rows on the UI thread when the previous end was within this distance in pixels. "
                "Zero follows only when already at the end. Negative values throw IllegalArgumentException.",
            "clearFollowTailThreshold": "Stop automatically following appended items.",
        },
        stable=True,
        next_contracts={
            "ListView(Context)": "Start with a vertical list. For a horizontal shelf, pass Orientation.horizontal to the three-argument constructor or set the XML orientation.",
            "ListView(Context, Orientation, SnapPosition)": PROGRAMMATIC_VIEW,
        },
    ),
    "GridView": Entry(
        LAYOUT, "Use a fixed or adaptive lane count and let individual items span multiple lanes.",
        {
            "GridView": None,
            "GridView(Context)": "Start with one lane. A vertical grid uses columns and a horizontal grid uses rows.",
            **SNAP,
            "setMinLaneSize":
                "Choose a positive minimum lane size in pixels. The next measurement fits as many lanes as possible. "
                "Values <= 0 or negative cell spacing throw IllegalArgumentException.",
            "setFixedLaneCount":
                "Replace adaptive sizing with a positive fixed lane count at the next measurement. "
                "Values <= 0 throw IllegalArgumentException.",
            "setSpanSizeLookup": "Pack items in adapter order using a span policy. Pass null to restore one lane per item.",
            "getResolvedLaneCount": "Read the most recently measured count. Adaptive grids report one before the first measurement.",
        },
        stable=True,
        next_contracts={"GridView(Context, Orientation, SnapPosition)": PROGRAMMATIC_VIEW},
    ),
    "GridPatternView": Entry(
        LAYOUT, "Repeat groups of differently sized tiles across a collection.",
        {
            "GridPatternView": None,
            **SNAP,
            "addGridPatternGroupDefinition": "Append a snapshot of the tile definitions. The groups repeat in the order added.",
            "setPatternChapterStarts": CHAPTERS,
            "setSectionLayoutLookup": "Choose a layout per child of a SectionAdapter. Reapply the lookup when the rules change.",
            "clear": "Remove the pattern groups. The next layout uses one full-breadth item per row or column.",
        }, stable=True,
        next_contracts={"GridPatternView(Context, Orientation, SnapPosition)": PROGRAMMATIC_VIEW},
    ),
    "Orientation": Entry(
        LAYOUT, "Choose the scroll axis when constructing a list, grid or patterned grid.",
        {
            "horizontal": "Scroll along the horizontal axis.",
            "vertical": "Scroll along the vertical axis.",
        }, stable=False,
    ),
    "SnapPosition": Entry(
        MOTION, "Choose the default resting position of a cell in the viewport.",
        {
            "center": "Center the cell in the viewport.",
            "start": "Align the cell with the leading edge of the viewport.",
            "end": "Align the cell with the trailing edge of the viewport.",
            "onScreen": "Keep the cell in view without forcing it to a particular edge.",
        }, stable=False,
    ),
    "AbstractAdapterView": Entry(
        LAYOUT, "Shared collection methods for binding an adapter, changing selection and controlling scroll position.",
        {
            **VIEWPORT,
            "UNKNOWN_SCROLL_OFFSET": "No exact finite content origin is available. Other negative offsets can be valid.",
            "getCount": "Read the adapter count, or zero when no adapter is attached.",
            "getFirstVisiblePosition": "Read the leading visible position. An empty collection reports zero.",
            "getLastVisiblePosition": "Read the final visible position. No visible items gives INVALID_POSITION.",
            "getSelectedItemPosition": "Read the primary selection, which may lie outside the visible window.",
            "getAdapter": None,
            "getSelectedView": "Read the selected row’s view if it is currently attached.",
            "getSelectedItemId": "Read the selected adapter ID, or INVALID_ROW_ID when no selection is valid.",
            "getPositionForView": "Resolve an attached row or one of its descendants to an adapter position.",
            "observeTileExposure": OBSERVE,
            "observeUpcomingMedia": FORECAST,
            "setWorkingRangeSpec":
                "Replace the concentric working-range horizons, display-list warmup opt-in and background preparation concurrency cap. "
                "Passing null throws NullPointerException.",
            "getWorkingRangeSpec":
                "Read the active immutable concentric working-range specification. Defaults to WorkingRangeSpec.DEFAULT.",
            "observeWorkingRange":
                "Observe concentric working-range snapshots and tier enter/exit transitions on the main thread. "
                "Delivers the current snapshot immediately when already laid out. Passing null throws NullPointerException. "
                "Close the subscription when finished.",
            "getScrollItemState": "Read the current, target and most recently settled positions together.",
            "scrollToPosition": "Reveal an item on the next layout without changing selection. A fully visible item stays in place.",
            "scrollByPixels": "Move immediately and return the signed distance consumed. Positive values reveal content farther down or right.",
            "stopScroll": "Stop a drag, fling, seek or pending reveal at the committed viewport.",
            "smoothScrollToPosition(int)": "Animate to an adapter position using the collection’s positioning rules.",
            "smoothScrollToPosition(int, ScrollCompletion)": "Return true on acceptance. Each accepted request reports one outcome on the main thread.",
            "setMultiSelectEnabled": "Enable checked rows for an adapter with unique stable IDs. Activating a row toggles its checked state.",
            "getCheckedItemIds": "Read a snapshot of checked IDs in selection order.",
            "isCheckedItemRestoreRequired":
                "Check on the main thread whether hierarchy restoration exceeded the saved-state budget "
                "and needs checked IDs supplied from the application’s model.",
            "restoreCheckedItemIds":
                "Restore application-owned checked IDs in selection order on the main thread, enable "
                "multi-selection, and clear any pending restore request. Rejects null or an adapter "
                "without stable IDs with IllegalArgumentException.",
            "isItemChecked": "Check membership by the current adapter position.",
            "setItemChecked": "Change the checked state of an enabled row while multi-selection is active.",
            "clearChoices": "Clear checked IDs and any pending range.",
            "setOnCheckedItemsChangedListener": "Observe changes after input, accessibility actions or item removal.",
            "addOnCheckedItemsChangedListener":
                "Subscribe an additional listener notified of checked-item changes without replacing the primary listener. "
                "Duplicate registration of the same instance delivers each event once.",
            "removeOnCheckedItemsChangedListener":
                "Remove a listener previously registered via addOnCheckedItemsChangedListener. "
                "A primary listener installed with setOnCheckedItemsChangedListener remains active.",
            "isMultiSelectEnabled": "Check whether the host maintains an independent set of checked IDs.",
            "setSelection": "Set the primary adapter position. Use scrolling APIs to move independently of selection.",
            "setEdgeEffectFactory": "Customize feedback at finite edges. Pass null to restore the platform effect.",
            "setFlingFriction":
                "Set a positive finite friction coefficient for subsequent user flings. "
                "The default is Android’s ViewConfiguration.getScrollFriction(). "
                "Zero, negative, NaN and infinite values throw IllegalArgumentException.",
            "getFlingFriction":
                "Read the effective bounded fling friction coefficient applied to subsequent user flings.",
            "setMaxSnapDurationMillis":
                "Set the maximum snap-settling animation duration in milliseconds within "
                "[ScrollAnimator.MIN_SETTLE_DURATION_MS, ScrollAnimator.MAX_SETTLE_DURATION_MS] (50–1000 ms). "
                "Out-of-range values throw IllegalArgumentException.",
            "getMaxSnapDurationMillis":
                "Read the maximum snap-settling animation duration in milliseconds. Defaults to ScrollAnimator.DEFAULT_MAX_SNAP_DURATION_MS (500 ms).",
            "setMagneticSnapPolicy":
                "Install or clear an optional MagneticSnapPolicy evaluated on drag release and fling launch. "
                "Pass null to disable magnetic capture.",
            "getMagneticSnapPolicy":
                "Read the currently installed MagneticSnapPolicy, or null when magnetic capture is disabled.",
            "setMaxFlingItems":
                "Cap snap fling target travel to at most maxItems cells from the snap-nearest cell without switching to pager mode. "
                "Pass 0 for unbounded flings; negative values throw IllegalArgumentException.",
            "getMaxFlingItems":
                "Read the maximum cell delta allowed per snap fling, or 0 when unbounded.",
            "setTapToSnapEnabled":
                "Enable or disable smooth tap-to-snap alignment when tapping an off-alignment visible item. Disabled by default.",
            "isTapToSnapEnabled":
                "Return whether tapping an off-alignment visible item smoothly snaps it onto the configured reading line.",
            "setItemMotionPolicy":
                "Install or clear an opt-in ItemMotionPolicy (or SpatialMotionPolicy) applied after each layout and scroll frame. "
                "Passing null restores all attached child views through ItemMotionPolicy.reset and removes the motion observer.",
            "getItemMotionPolicy":
                "Read the currently installed ItemMotionPolicy, or null if none is set.",
            "refreshItemMotion":
                "Re-evaluate the active ItemMotionPolicy across all currently attached child views. No-op when no policy is set.",
            "setFoldHingeBounds":
                "Supply foldable display hinge geometry in host-view pixel coordinates so supporting layouts such as GridView "
                "can partition panes around a separating hinge. Pass null or FoldHingeBounds.NONE to clear.",
            "getFoldHingeBounds":
                "Read the currently installed FoldHingeBounds, or null if none is set.",
            "setHapticDetentConfig":
                "Install opt-in velocity-aware haptic detents for snap crossings, item gestures and paired scrubbers. "
                "Pass null or HapticDetentConfig.disabled() to turn haptics off.",
            "getHapticDetentConfig":
                "Read the currently installed HapticDetentConfig, or null when disabled.",
            "setPrependAnchorPolicy":
                "Configure how the viewport anchor responds when items prepend at the start of the collection. "
                "Passing null throws NullPointerException.",
            "getPrependAnchorPolicy":
                "Read the currently configured PrependAnchorPolicy. Defaults to PrependAnchorPolicy.DEFAULT.",
            "setOnPrependAnchorListener":
                "Register or clear a listener notified when items prepend above an anchored viewport under a non-default PrependAnchorPolicy.",
            "observePlaybackFocus(PlaybackFocusConfig, OnActivePlaybackItemListener)":
                "Observe deterministic single-winner autoplay playback focus across all attached items on the main thread. "
                "Rejects null config or listener with NullPointerException. Close the returned controller on teardown.",
            "observePlaybackFocus(PlaybackFocusConfig, PlaybackEligibilityPredicate, OnActivePlaybackItemListener)":
                "Observe deterministic single-winner autoplay playback focus filtered by an optional PlaybackEligibilityPredicate "
                "(null treats all items as eligible) on the main thread. Rejects null config or listener with NullPointerException.",
            "setTouchPredictionEnabled":
                "Enable or disable unbuffered high-rate touch ingestion, single-layout-per-VSYNC drag coalescing "
                "and velocity-gated ephemeral canvas drag prediction during single-pointer drags. Disabled by default; "
                "disabling immediately clears any active prediction offset and flushes pending coalesced displacement.",
            "isTouchPredictionEnabled":
                "Return whether unbuffered touch ingestion and visual drag prediction are enabled. Defaults to false.",
            "getVisualDragPredictionOffsetPx":
                "Read the current ephemeral visual drag prediction offset in physical pixels along the active scroll axis, "
                "or 0 when disabled or inactive.",
            "setFlingLayerCachingEnabled":
                "Enable or disable opt-in API 29+ ephemeral RenderNode compositing layer caching for eligible child views "
                "during fast flings (>= 600 dp/s enter, >= 250 dp/s sustain, capped at 24 layers, requiring clipChildren). "
                "Disabled by default; cached display lists are discarded immediately at rest, on touch-down, invalidation, "
                "thermal pressure or disable.",
            "isFlingLayerCachingEnabled":
                "Return whether opt-in fast-fling RenderNode layer caching is enabled. Defaults to false.",
            "getCachedFlingLayerCount":
                "Read the exact number of child views currently holding a live cached fling display list, "
                "or 0 when disabled, unsupported, idle or torn down.",
            "setWorkloadHintSink":
                "Install or clear an optional WorkloadHintSink notified of transient scroll bursts (post-idle touch-downs, "
                "fast fling launches and programmatic jumps). Defaults to null; the caller owns the sink lifecycle, "
                "including closing native resources on teardown.",
            "getWorkloadHintSink":
                "Read the currently installed WorkloadHintSink, or null if none is set.",
            "setGpuWorkloadHintsEnabled":
                "Enable or disable optional GPU workload-increase hints on transient scroll bursts and explicit GPU burst notifications. "
                "Disabled by default so existing CPU-only hinting remains unchanged.",
            "isGpuWorkloadHintsEnabled":
                "Return whether optional GPU workload-increase hints are enabled for this collection. Defaults to false.",
            "setOverScrollMode": "Choose Android edge feedback for always, only when scrollable or never.",
            "setItemViewCacheSize": "Limit detached rows retained with their bindings for immediate reuse after a reversal.",
            "setItemPrefetchEnabled": "Allow row preparation when the current frame has enough time left.",
            "setItemPrefetchCount": "Set the adjacent preparation budget to zero, one or two. Only the patterned viewport considers a second item.",
            "setNestedFlingConnection": "Install a parent connection for fling frames after touch release. Pass null to remove it.",
            "setNestedScrollingEnabled": "Let cooperating parents share scroll distance with this collection.",
            "setAdapter": "Bind an Android adapter to supply collection items and recyclable views.",
            "swapAdapter":
                "Replace the adapter while optionally retaining detached scrap views when both adapters share the same view type count "
                "and compatible hierarchies. Passing false, null or a mismatched view type count clears scrap like setAdapter.",
            "setOnItemGestureListener": "Enable row drags and swipes. The listener owns changes to the data and their notifications.",
            "moveItem":
                "Programmatically reorder an item from fromPosition to toPosition through the installed OnItemGestureListener, "
                "supporting non-touch D-pad and gamepad item moves. Returns true if the move was accepted.",
            "setItemAnimationsEnabled": "Animate visible rows after granular adapter changes. Animations are off by default.",
            "setOnScrollListener": "Replace the primary listener for motion and displacement.",
            "addOnScrollListener": "Subscribe without replacing the primary listener. Duplicate registration of the same listener delivers each event once.",
            "removeOnScrollListener": "Remove the additional registration. A primary registration remains active.",
            "setOnItemSelectedListener": None,
            "setOnItemLongClickListener": None,
        }, stable=True,
        next_contracts={
            "clearRecycledViews":
                "On the main thread, release off-screen rows, scrap and container pools, prefetched rows and cached fling layers. "
                "Visible children stay attached.",
            "setMultiSelectEnabled":
                "Enable checked rows for an adapter with unique stable IDs. Activating a row toggles its checked state. "
                "Disabling multi-selection ends any active lasso and clears checked rows.",
            "restoreCheckedItemIds":
                "On the main thread, restore checked IDs in selection order and enable multi-selection. "
                "Null IDs, an adapter without stable IDs or a repeated checked ID found during a scan throw IllegalArgumentException.",
            "clearChoices":
                "End any active keyboard range or lasso, clear checked IDs and cancel pending restoration.",
            "notifyGpuWorkloadIncrease()":
                "Request a GPU-only burst of unspecified duration (0 nanoseconds) when GPU hints are enabled. "
                "The same visibility, cooldown and thermal limits apply as for a timed request.",
            "notifyGpuWorkloadIncrease(long)":
                "Request a GPU-only burst from the installed WorkloadHintSink when GPU hints are enabled and visibility, "
                "cooldown and thermal limits allow it. Pass the expected duration in nanoseconds or 0 if unspecified. "
                "Negative durations throw IllegalArgumentException.",
            "setNestedTouchConnection":
                "Install a bridge that reports how many pixels the parent consumes during touch drags. "
                "Pass null to use a touch-capable fling connection if installed, otherwise Android’s nested scrolling.",
        },
    ),
    "GridPatternItemDefinition": Entry(
        LAYOUT, "Specify a tile’s top, left, height and width in grid units.",
        {
            "GridPatternItemDefinition": "Pass top, left, height and width in that order. Origins must be nonnegative and dimensions positive.",
            "getTop": None, "getLeft": None, "getHeight": None, "getWidth": None,
        }, stable=True,
    ),
    "GridPatternGroupDefinition": Entry(
        LAYOUT, "Describe a repeating group of tiles and inspect its grid dimensions.",
        {
            "GridPatternGroupDefinition": "Pass true for vertical scrolling or false for horizontal scrolling, then the ordered tile definitions.",
            "getNumberOfItems": "Count the accepted tiles in one occurrence of this group.",
            "getGridPatternItemDefinitions": None,
            "getWidth": "Read the group width in grid units, including leading empty columns.",
            "getHeight": "Read the group height in grid units, including leading empty rows.",
        }, stable=True,
    ),
    "GridSpanSizeLookup": Entry(
        LAYOUT, "Choose how many lanes an item occupies for the current lane count.",
        {
            "getSpanSize":
                "Return a value from one through the current lane count without binding a view. "
                "Out-of-range values cause the grid to throw IllegalArgumentException.",
        }, stable=True,
    ),
    "MasonryGridView": Entry(
        LAYOUT, "Place the next photo in the shortest column of a vertical gallery.",
        {
            "MasonryGridView": None, "getLaneCount": None,
            "setFixedLaneCount":
                "Set a positive fixed column count. The gallery reflows at the next measurement. "
                "Values <= 0 throw IllegalArgumentException.",
        }, stable=True,
    ),
    "JustifiedGridView": Entry(
        LAYOUT, "Fit neighboring photos to a common row height using their aspect ratios.",
        {
            "JustifiedGridView": None,
            "getTargetRowHeight": "Read the preferred row height in pixels. The default is 120dp.",
            "setTargetRowHeight":
                "Set a positive target height in pixels. Actual heights can change to fill the available width. "
                "Values <= 0 throw IllegalArgumentException.",
        }, stable=True,
    ),
    "ItemAspectRatios": Entry(
        LAYOUT, "Supply photo width divided by height without binding a view.",
        {"getItemAspectRatio": "Return a finite positive width-to-height ratio. Notify the adapter when it changes. The default is one."},
        stable=True,
    ),
    "MasonryItemAspectRatios": Entry(
        LAYOUT,
        "Supply masonry photo width divided by height before views are bound. Extends ItemAspectRatios without adding new methods.",
        {},
        stable=True,
    ),
    "MaskedCarouselView": Entry(
        LAYOUT, "Show a horizontal strip with clipped previews that open as you scroll.",
        {
            "MaskedCarouselView": None, "getPreset": None,
            "setPreset":
                "Switch between the hero and multi-browse arrangements while keeping the adapter. "
                "The default is HERO. Passing null throws NullPointerException.",
            "isVertical":
                "Return whether this carousel scrolls vertically instead of horizontally. Defaults to false (horizontal).",
            "setVertical":
                "Switch between horizontal (default) and vertical carousel orientation at the next layout, stopping active scroll if needed.",
            "isCircularScroll":
                "Return whether opt-in infinite circular wraparound scrolling is enabled. Defaults to false.",
            "setCircularScroll":
                "Enable or disable infinite circular wraparound scrolling across any carousel preset. Disabled by default.",
            "getPreferredCardWidth": "Read the preferred multi-browse card width in pixels. The default is 180dp.",
            "setPreferredCardWidth":
                "Set a positive width in pixels to determine how many large multi-browse cards fit. "
                "Values <= 0 throw IllegalArgumentException.",
            "getItemMaskParallaxFactor":
                "Read the inner content parallax factor in [0, 1] applied inside cropped carousel windows. Defaults to 0.5f.",
            "setItemMaskParallaxFactor":
                "Set the inner content parallax factor in [0, 1] inside cropped carousel windows: 0 pins to the leading edge, "
                "0.5 centers the crop, and 1 anchors content for a parallax reveal. Non-finite or out-of-range values throw IllegalArgumentException.",
            "isTapToFocusEnabled":
                "Return whether tapping a cropped non-focal preview card smoothly scrolls it into its focal slot. Defaults to false.",
            "setTapToFocusEnabled":
                "Enable or disable tap-to-focus scrolling for cropped non-focal preview cards instead of delivering an immediate item click.",
            "focalOffsetForPosition":
                "Return the logical focal scroll offset in pixels placing position in its resting focal slot, or 0 when unmeasured or empty.",
            "getCurrentFocalPosition":
                "Read the adapter position currently closest to the carousel’s resting focal slot, or INVALID_POSITION when empty.",
            "getOnCarouselItemMaskListener":
                "Read the registered OnCarouselItemMaskListener, or null if none is set.",
            "setOnCarouselItemMaskListener":
                "Register or clear a listener notified whenever a visible card’s exposed mask extent or focal prominence changes.",
            "isFocalSnapEnabled":
                "Return whether opt-in finite focal snapping is enabled for drag releases and flings. Defaults to false.",
            "setFocalSnapEnabled":
                "Enable or disable opt-in finite focal snapping onto reachable carousel focal offsets on drag release and fling.",
            "getCardCornerRadius":
                "Read the card corner radius in pixels used to mask each carousel card window. "
                "Defaults to 0 (rectangular clipping with zero mask overhead).",
            "setCardCornerRadius":
                "Set the finite nonnegative card corner radius in pixels without modifying adapter child clip bounds; "
                "0 disables rounded corner masking. Negative, NaN and infinite values throw IllegalArgumentException.",
            "isHardwareShaderMaskingEnabled":
                "Return whether API 33+ hardware AGSL rounded-rectangle shader masking is enabled when supported. "
                "Defaults to true.",
            "setHardwareShaderMaskingEnabled":
                "Enable or disable API 33+ hardware AGSL rounded-rectangle shader masking. "
                "When disabled or unsupported, rounded corners fall back to outline clipping and software path clipping.",
            "isHardwareShaderMaskingActive":
                "Return true when running on API 33+ with shader masking enabled, a positive card corner radius, "
                "hardware acceleration with no software layer on this view or an ancestor, and working AGSL shader compilation.",
        },
        stable=True,
        next_blurb=(
            "Show a horizontal or vertical masked carousel across five Material 3 presets with "
            "circular scroll, mask parallax, and tap-to-focus."
        ),
        next_contracts={
            "setPreset":
                "Switch between HERO, MULTI_BROWSE, CENTERED_HERO, UNCONTAINED and FULL_SCREEN arrangements while keeping "
                "the adapter. The default is HERO. Passing null throws NullPointerException.",
            "getPreferredCardWidth":
                "Read the preferred multi-browse or uncontained card extent in pixels. The default is 180dp.",
            "setPreferredCardWidth":
                "Set a positive extent in pixels used to size large multi-browse or uncontained cards. "
                "Values <= 0 throw IllegalArgumentException.",
            "isHardwareShaderMaskingEnabled":
                "Return whether the carousel prefers AGSL masking when supported. By default it prefers "
                "outlines on TVs, on low-RAM devices and during moderate or severe thermal throttling. "
                "Call setHardwareShaderMaskingEnabled(boolean) to override this preference.",
        },
    ),
    "MaskedCarouselView.Preset": Entry(
        LAYOUT, "Choose a single hero card or a wider multi-card arrangement.",
        {
            "HERO": "Emphasize one card with a clipped preview beside it.",
            "MULTI_BROWSE": "Fit several large cards across wider viewports.",
            "CENTERED_HERO": "Frame one centered hero card symmetrically between leading and trailing previews.",
            "UNCONTAINED": "Flow uniform preferred-extent cards smoothly off the viewport edge without progressive shrinking.",
            "FULL_SCREEN": "Show one 100% viewport main-axis card at a time with optional inter-card spacing.",
        },
        stable=True,
        next_blurb="Choose a hero, multi-browse, centered-hero, uncontained, or full-screen carousel arrangement.",
    ),
    "MaskedCarouselView.OnCarouselItemMaskListener": Entry(
        LAYOUT, "Observe progressive mask extent and focal prominence changes on visible carousel cards.",
        {
            "onCarouselItemMaskChanged":
                "Called on the UI thread with the host carousel, unwrapped adapter itemView, adapter position, "
                "maskFraction and focalFraction in [0, 1], exposedExtentPx and fullExtentPx.",
        },
        stable=False,
    ),
    "CarouselMaskAware": Entry(
        LAYOUT, "Implement on carousel card views to react directly to progressive mask expansion and focal prominence.",
        {
            "onCarouselMaskChanged":
                "Called on the UI thread whenever this card’s exposed maskFraction or focalFraction in [0, 1], "
                "exposedExtentPx or fullExtentPx changes.",
        },
        stable=False,
    ),
    "CarouselIndicatorView": Entry(
        LAYOUT,
        "Render allocation-free page indicators across worm, expanding-pill, bounded scrolling-dots, and segmented-bar styles.",
        {
            "MIN_VISIBLE_DOTS": "Minimum allowed sliding-window dot count for SCROLLING_DOTS (5).",
            "MAX_VISIBLE_DOTS": "Maximum allowed sliding-window dot count for SCROLLING_DOTS (9).",
            "DEFAULT_MAX_VISIBLE_DOTS": "Default sliding-window dot count for SCROLLING_DOTS (7).",
            "CarouselIndicatorView": None,
            "getStyle": "Read the active visual indicator style. Defaults to Style.WORM.",
            "setStyle": "Set the visual indicator style and request re-measurement and redraw. Passing null throws NullPointerException.",
            "getActiveColor": "Read the active indicator ARGB color.",
            "setActiveColor": "Set the active indicator ARGB color.",
            "getInactiveColor": "Read the inactive indicator ARGB color.",
            "setInactiveColor": "Set the inactive indicator ARGB color.",
            "getDotDiameterPx": "Read the base dot diameter in pixels.",
            "setDotDiameterPx":
                "Set a finite positive base dot diameter in pixels. Non-finite or <= 0 values throw IllegalArgumentException.",
            "getPillWidthMultiplier": "Read the active pill width multiplier used by Style.EXPANDING_PILL.",
            "setPillWidthMultiplier":
                "Set a finite active pill width multiplier >= 1. Values < 1 or non-finite throw IllegalArgumentException.",
            "getDotSpacingPx": "Read the spacing between adjacent dots or segments in pixels.",
            "setDotSpacingPx":
                "Set a finite nonnegative spacing between dots or segments in pixels. Negative or non-finite values throw IllegalArgumentException.",
            "getMaxVisibleDots": "Read the maximum visible dot window size in [5, 9] used by Style.SCROLLING_DOTS.",
            "setMaxVisibleDots":
                "Set the sliding-window dot count in [MIN_VISIBLE_DOTS, MAX_VISIBLE_DOTS] (5–9). Out-of-range values throw IllegalArgumentException.",
            "getSegmentProgress": "Read the active segment fill progress in [0, 1] used by Style.SEGMENTED_BAR.",
            "setSegmentProgress":
                "Set the active segment fill progress clamped to [0, 1] for Style.SEGMENTED_BAR, typically driven by CarouselAutoPlayController.",
            "isCircular": "Return whether circular wraparound rendering is enabled.",
            "setCircular": "Enable or disable circular wraparound rendering across the final-to-first page boundary.",
            "getPageCount": "Read the total number of represented pages.",
            "getCurrentPage": "Read the zero-based active page index.",
            "getPageOffsetFraction": "Read the fractional scroll offset toward the next page in [0, 1].",
            "setPageState":
                "Update pageCount (clamped to >= 0), currentPage and fractional pageOffsetFraction in [0, 1] directly without an attached host.",
            "attachTo":
                "Attach to a non-null AbstractAdapterView to observe scroll and layout updates automatically, detaching any prior host. "
                "Passing null throws NullPointerException.",
            "detach": "Detach from the currently observed collection host and remove all listeners.",
        },
        stable=False,
    ),
    "CarouselIndicatorView.Style": Entry(
        LAYOUT, "Choose the visual indicator geometry rendered by CarouselIndicatorView.",
        {
            "WORM": "Active capsule stretches smoothly toward the next dot and retracts its tail. This is the default.",
            "EXPANDING_PILL": "Active indicator expands into an elongated pill while neighboring dots remain compact.",
            "SCROLLING_DOTS": "Bounded 5–9 dot sliding window with progressive edge scale-down supporting 100,000+ items in O(1) draw calls.",
            "SEGMENTED_BAR": "Equal-width progress tracks whose active segment fills according to setSegmentProgress.",
        },
        stable=False,
    ),
    "CarouselAutoPlayController": Entry(
        LAYOUT,
        "Advance a carousel or collection automatically with lifecycle, visibility, touch, reduced-motion, and TalkBack pause guards.",
        {
            "DEFAULT_INTERVAL_MILLIS": "Default dwell interval per slide in milliseconds (4000).",
            "DEFAULT_RESUME_DELAY_MILLIS": "Default delay in milliseconds before resuming after a user drag settles (1500).",
            "CarouselAutoPlayController": "Create a lifecycle- and accessibility-aware auto-play controller.",
            "attach":
                "Attach to a non-null AbstractAdapterView and begin auto-play whenever lifecycle, visibility, touch, reduced-motion "
                "and TalkBack guards permit. Detaches any prior host; passing null throws NullPointerException.",
            "detach": "Detach from the current host and remove all scheduled callbacks and observers.",
            "close": "Equivalent to detach(). Removes scheduled callbacks and observers, including on exit from try-with-resources.",
            "isAttached": "Return whether this controller is currently attached to a host collection.",
            "getIntervalMillis": "Read the dwell duration per slide in milliseconds.",
            "setIntervalMillis":
                "Set a positive dwell duration per slide in milliseconds. Values <= 0 throw IllegalArgumentException.",
            "isPauseOnTouch": "Return whether user drags pause auto-play. Defaults to true.",
            "setPauseOnTouch": "Configure whether user drags pause auto-play and wait getResumeDelayMillis() after settling.",
            "isPauseOnFocus": "Return whether non-touch keyboard or Android TV D-pad focus inside the host pauses auto-play. Defaults to true.",
            "setPauseOnFocus": "Configure whether non-touch keyboard or Android TV D-pad focus inside the host automatically pauses auto-play.",
            "getResumeDelayMillis": "Read the delay in milliseconds before resuming after a user drag settles.",
            "setResumeDelayMillis":
                "Set a nonnegative resume delay in milliseconds after a user drag settles. Negative values throw IllegalArgumentException.",
            "isPauseOnReducedMotion": "Return whether system reduced motion automatically pauses auto-play. Defaults to true.",
            "setPauseOnReducedMotion": "Configure whether system reduced motion pauses auto-play.",
            "isPauseOnTalkBack": "Return whether TalkBack touch exploration automatically pauses auto-play. Defaults to true.",
            "setPauseOnTalkBack": "Configure whether active TalkBack touch exploration pauses auto-play.",
            "getLoopMode": "Read the active boundary traversal LoopMode. Defaults to LoopMode.WRAP.",
            "setLoopMode": "Set the boundary traversal LoopMode. Passing null throws NullPointerException.",
            "isPaused": "Return whether auto-play is explicitly paused via setPaused(true).",
            "setPaused": "Manually pause or resume auto-play. Resuming clears any terminal LoopMode.STOP latch.",
            "isRunning": "Return true when auto-play is actively ticking without any pause, visibility, touch or accessibility block.",
            "getCurrentPosition": "Read the currently tracked adapter position.",
            "getProgress": "Read the current slide’s normalized elapsed dwell progress in [0, 1].",
            "getOnAutoPlayProgressListener": "Read the registered OnAutoPlayProgressListener, or null.",
            "setOnAutoPlayProgressListener":
                "Register or clear a listener notified of normalized dwell progress in [0, 1] to drive indicators such as SEGMENTED_BAR.",
            "advanceNow":
                "Advance immediately to the next item according to getLoopMode(), reset the dwell timer and notify the progress listener. "
                "Returns false when detached, empty, singleton or stopped at the final item in LoopMode.STOP.",
        },
        stable=False,
    ),
    "CarouselAutoPlayController.LoopMode": Entry(
        LAYOUT, "Choose boundary traversal behavior when auto-play reaches the end of the adapter.",
        {
            "WRAP": "Wrap smoothly from the final item back to position zero. This is the default.",
            "PING_PONG": "Reverse traversal direction at each end, oscillating across items.",
            "STOP": "Stop cleanly once the final item finishes its dwell interval.",
        },
        stable=False,
    ),
    "CarouselAutoPlayController.OnAutoPlayProgressListener": Entry(
        LAYOUT, "Receive normalized dwell progress updates for the active auto-play slide.",
        {
            "onAutoPlayProgress":
                "Called on the UI thread with the current adapter position and normalized elapsed dwell fraction in [0, 1].",
        },
        stable=False,
    ),
    "FoldHingeBounds": Entry(
        LAYOUT,
        "Describe foldable display hinge geometry in host-view pixel coordinates with zero-dependency pane sizing and lane splitting.",
        {
            "NONE": "Sentinel representing the absence of a foldable hinge.",
            "FoldHingeBounds":
                "Create an immutable hinge descriptor from a host-coordinate Rect, vertical-hinge flag and separating flag. "
                "Passing a null Rect throws NullPointerException.",
            "getHingeRect": "Return a defensive copy of the hinge bounding rectangle in host-view pixel coordinates.",
            "isVerticalHinge": "Return true for a vertical book-mode hinge splitting left and right panes, or false for a horizontal tabletop hinge.",
            "isSeparating": "Return true when the hinge physically or visually separates the panes.",
            "isEmpty": "Return true when no valid hinge geometry is present. Zero-thickness creases with positive length are non-empty.",
            "getHingeWidthPx": "Read the nonnegative hinge width in pixels.",
            "getHingeHeightPx": "Read the nonnegative hinge height in pixels.",
            "leftPaneWidth": "Compute the left pane width in pixels in [0, max(0, hostWidthPx)] for a vertical hinge.",
            "rightPaneStart": "Compute the right pane starting X coordinate in pixels in [0, max(0, hostWidthPx)] for a vertical hinge.",
            "rightPaneWidth": "Compute the right pane width in pixels in [0, max(0, hostWidthPx)] for a vertical hinge.",
            "topPaneHeight": "Compute the upper pane height in pixels in [0, max(0, hostHeightPx)] for a horizontal hinge.",
            "bottomPaneStart": "Compute the lower pane starting Y coordinate in pixels in [0, max(0, hostHeightPx)] for a horizontal hinge.",
            "bottomPaneHeight": "Compute the lower pane height in pixels in [0, max(0, hostHeightPx)] for a horizontal hinge.",
            "computeLeftLaneCount":
                "Split totalLanes proportionally across non-empty left and right panes with at least one lane per pane when totalLanes >= 2.",
            "snapAlignmentForHinge":
                "Compute a hinge-aware SnapAlignment centered in the upper pane for horizontal tabletop folds or the wider pane "
                "(preferring left on equal splits) for vertical book folds, falling back to SnapAlignment.CENTER when absent.",
        },
        stable=False,
    ),
    "HingeSpanPolicy": Entry(
        LAYOUT, "Control how multi-lane items or banners align relative to a foldable display hinge.",
        {
            "SPAN_ACROSS": "Allow the item to span across both panes including the hinge area.",
            "LEFT_PANE_ONLY": "Constrain the item to the left pane on the leading side of a vertical hinge.",
            "RIGHT_PANE_ONLY": "Constrain the item to the right pane on the trailing side of a vertical hinge.",
        },
        stable=False,
    ),
    "SectionAdapter": Entry(
        SECTIONS, "Combine child adapters while controlling how stable IDs and view types are shared.",
        {
            "SectionAdapter(int, boolean)": "Reserve view types and optionally share stable IDs across the whole collection. View types stay isolated.",
            "SectionAdapter(int, SectionAdapter.StableIdMode, SectionAdapter.ViewTypeMode)": "Reserve the sum of child type counts when isolated, or the largest count when shared.",
            "NO_SECTION_KEY": "An unkeyed adapter or an adapter outside the immediate children has no section key.",
            "getSectionCount": "Count all immediate children, including empty sections.",
            "getSectionAdapter": "Find the immediate child at a section index.",
            "getSectionKey": "Read the persistent key of an immediate child, or NO_SECTION_KEY.",
            "insertSection(int, Adapter)": "Add an unkeyed section in NONE or SHARED stable ID mode.",
            "insertSection(int, Adapter, int)": "Supply a unique nonnegative key. Keep it stable across reordering and recreation.",
            "removeSection": "Remove the child at the supplied section index.",
            "setSectionExpanded":
                "Expand or collapse an installed keyed section and emit exact incremental range deltas. "
                "Throws IllegalArgumentException if sectionKey is unknown.",
            "isSectionExpanded":
                "Return whether an installed keyed section is currently expanded (defaults to true). "
                "Throws IllegalArgumentException if sectionKey is unknown.",
            "setSectionCollapseMode":
                "Configure how an installed keyed section exposes rows while collapsed (defaults to CollapseMode.HIDE_ALL), "
                "emitting an exact range delta when already collapsed. Rejects null mode with NullPointerException and unknown sectionKey with IllegalArgumentException.",
            "getSectionCollapseMode":
                "Read the active CollapseMode for an installed keyed section. Throws IllegalArgumentException if sectionKey is unknown.",
            "DEFAULT_MAX_SAVED_COLLAPSED_KEYS": "Save up to 1024 collapsed section keys by default to limit the Bundle size.",
            "saveExpandedState()":
                "Save up to DEFAULT_MAX_SAVED_COLLAPSED_KEYS collapsed section keys in section order in a new Bundle.",
            "saveExpandedState(int)":
                "Save at most the requested number of collapsed section keys in section order. "
                "Zero saves no keys. A negative limit throws IllegalArgumentException.",
            "restoreExpandedState":
                "On the main thread, collapse installed keyed sections listed in the saved Bundle and expand the rest, "
                "including keys omitted by the save limit. Passing null is a no-op.",
            "getCount": "Count items across all child adapters.",
            "getItem": "Resolve a global adapter position to an item in its child section.",
            "getItemId": "Read the composite row ID according to the configured stable ID mode.",
            "hasStableIds": "Both SHARED and ISOLATED modes report stable IDs.",
            "positionForStableId": LOOKUP,
            "getViewTypeCount": "Read the type capacity reserved at construction.",
            "getItemViewType": "Resolve the row’s composite view type using the configured isolation policy.",
        }, stable=True,
    ),
    "SectionAdapter.StableIdMode": Entry(
        SECTIONS, "Choose how the composite identifies rows across its child adapters.",
        {
            "NONE": "The composite reports unstable IDs.",
            "SHARED": "Each child supplies stable IDs unique across the entire composite.",
            "ISOLATED": "Child IDs are signed 32-bit values within persistent, explicitly keyed sections.",
        }, stable=True,
    ),
    "SectionAdapter.ViewTypeMode": Entry(
        SECTIONS, "Keep child view types separate or share compatible rows.",
        {
            "ISOLATED": "Give each section a separate set of row types.",
            "SHARED": "Equal local type numbers must describe interchangeable rows in every section.",
        }, stable=True,
    ),
    "SectionAdapter.CollapseMode": Entry(
        SECTIONS, "Control how rows in a collapsed keyed section are exposed by SectionAdapter.",
        {
            "HIDE_ALL": "Hide every row in the section while collapsed. This is the default.",
            "KEEP_FIRST_ROW_HEADER": "Keep the section’s first row (local position 0) visible as a tappable header while collapsed.",
        },
        stable=False,
    ),
    "SectionLayout": Entry(
        SECTIONS, "Choose rows, a grid or a mosaic for each section and configure its headings and decoration.",
        {
            "rows": "Place one tile across the available width or height per band.",
            "grid": "Divide the available breadth into the requested number of equal lanes.",
            "mosaic": "Repeat the supplied groups. Each group needs at least one drawable tile.",
            "withPinnedHeader": "Reserve the first item as a pinned heading with a fixed scroll-axis size in pixels.",
            "withHeader": "Reserve the first item as a full-breadth heading that scrolls with the body.",
            "withFooter": "Reserve the last item as a full-breadth footer with a fixed size in pixels.",
            "withDecoration": "Add background and overlay drawing to this section.",
        }, stable=True,
    ),
    "SectionLayoutLookup": Entry(
        SECTIONS, "Select a layout for each immediate child adapter.",
        {"layoutFor": "Choose the layout for the supplied child. Returning null uses the host’s fallback pattern."},
        stable=True,
    ),
    "SectionDecoration": Entry(
        SECTIONS, "Draw a background or overlay across the occupied area of a section.",
        {
            "drawBackground": "Paint behind the section’s visible content, including any unfilled grid cells.",
            "drawOverlay": "Paint above the body. The active pinned heading is excluded from the overlay.",
        }, stable=True,
    ),
    "SectionDrawBounds": Entry(
        SECTIONS, "Read the visible rectangle in host pixels and the section’s range in content pixels.",
        {
            "getFirstPosition": "Read the first global adapter position, including any heading.",
            "getItemCount": "Count the real items in this section, including headers and footers.",
            "isVertical": None,
            "getSectionStart": "Inclusive start along the content axis.",
            "getSectionEnd": "Exclusive end before the gap to the next section.",
            "getViewportStart": "Content coordinate at the padded leading edge for this occurrence.",
            "getLeft": "Inclusive left edge in host pixels.",
            "getTop": "Inclusive top edge in host pixels.",
            "getRight": "Exclusive right edge in host pixels.",
            "getBottom": "Exclusive bottom edge in host pixels.",
        }, stable=True,
    ),
    "SectionScrubber": Entry(
        SECTIONS, "Navigate named chapters by dragging a thumb or using the keyboard.",
        {
            "SectionScrubber": None,
            "setSections": "Replace the snapshot. Use unique keys and increasing start positions for populated chapters.",
            "getCurrentSection": "Read the active chapter, or null when no chapter is selected.",
            "setOnSectionScrubListener": "Handle the selected chapter and navigate to its current opening item.",
            "showPosition": "Follow manual scrolling without requesting another jump. During a drag, touch controls the thumb.",
            "scrubToKey": "Request a chapter by its latest position. Returns false when unavailable or disabled.",
            "setHapticDetentConfig":
                "Configure velocity-aware haptic detents emitted when scrubbing crosses chapter boundaries. "
                "Pass null to disable scrubber-local haptics.",
            "getHapticDetentConfig":
                "Read the haptic detent configuration installed directly on this scrubber, or null.",
            "setHapticHost":
                "Pair this scrubber with a collection host so chapter boundary crossings reuse the host’s HapticDetentConfig "
                "when no scrubber-local config is set. Pass null to unpair.",
        }, stable=True,
    ),
    "SectionScrubber.Section": Entry(
        SECTIONS, "Associate a chapter key and label with its first adapter position.",
        {
            "Section": "Pass a stable key, a nonblank label and the first adapter position. Use −1 for an empty chapter.",
            "getKey": None, "getLabel": None,
            "getFirstPosition": "Read the first global adapter position or −1 for an empty chapter.",
        }, stable=True,
    ),
    "SectionScrubber.OnSectionScrubListener": Entry(
        SECTIONS, "Handle a request to navigate to a selected chapter.",
        {"onScrubTo": "Use the current position of the selected key, including edits made during a drag."},
        stable=True,
    ),
    "ShelfStateStore": Entry(
        SECTIONS, "Remember and restore the reading position, selection and focus of each nested shelf.",
        {
            "DEFAULT_MAX_SAVED_ENTRIES":
                "Default maximum number of saved shelf states retained in LRU order (1024) to stay within Binder saved-state limits.",
            "ShelfStateStore": "Keep one store for the screen and share it across the screen’s shelves.",
            "ShelfStateStore(int)":
                "Create a store retaining at most maxSavedEntries saved shelf states in least-recently-used order. "
                "Values < 1 throw IllegalArgumentException.",
            "getMaxSavedEntries":
                "Read the positive maximum number of saved shelf states retained in LRU order.",
            "bind(long, AbstractAdapterView<A, ?>, A)":
                "Supply a stable shelf key, its collection and inner adapter when binding the outer row.",
            "bind(long, AbstractAdapterView<A, ?>, A, boolean)":
                "Supply a stable shelf key, collection, inner adapter and whether to preserve compatible detached scrap views "
                "across distinct adapters with matching view type counts.",
            "saveState": "Include the returned Bundle in the screen’s saved instance state.",
            "restoreState": "Restore saved history for the screen, including any shelves already bound.",
            "forget": "Discard the saved state for a shelf key.",
        },
        stable=True,
        next_contracts={
            "ShelfStateStore":
                "Keep one store for the screen and share it across the screen’s shelves, bounded in LRU order by DEFAULT_MAX_SAVED_ENTRIES.",
        },
    ),
    "CollapsingChromeTracker": Entry(
        SECTIONS,
        "Track hero collapse progress and hysteretic floating chrome visibility from exact 64-bit scroll offsets without per-frame allocations.",
        {
            "attach":
                "Attach to a non-null AbstractAdapterView with positive finite collapseRangePx and nonnegative finite "
                "hideThresholdPx and showThresholdPx. Rejects null host with NullPointerException and invalid thresholds with IllegalArgumentException.",
            "setSnapHeaderToNearestEdge":
                "Enable or disable snapping mid-collapse progress to 0 or 1 when an active drag or fling settles to ScrollState.idle.",
            "isSnapHeaderToNearestEdge":
                "Return whether mid-collapse progress snaps to 0 or 1 on scroll idle.",
            "getCollapseProgress": "Read the latest normalized hero collapse progress in [0, 1].",
            "isChromeVisible": "Return whether floating chrome is currently visible.",
            "reset": "Reset collapse progress to 0, mark chrome visible and clear hysteresis accumulators.",
            "close": "Unregister the scroll listener from the host collection and release listener references.",
        },
        stable=False,
    ),
    "CollapsingChromeTracker.OnChromeStateChangedListener": Entry(
        SECTIONS, "Receive hero collapse progress and floating chrome visibility updates.",
        {
            "onChromeStateChanged":
                "Called on the UI thread whenever collapseProgress in [0, 1] or chromeVisible changes.",
        },
        stable=False,
    ),
    "ParallaxView": Entry(
        PARALLAX, "Let one native foreground collection drive a decorative background collection.",
        {
            "ParallaxView": None,
            **MODE,
            "setHardwareBackgroundPlaneEnabled":
                "Enable or disable the opt-in API 34+ hardware composer (DPU) background parallax plane. "
                "Disabled by default; falls back transparently to Canvas rendering below API 34 or whenever "
                "hardware composition requirements are unmet.",
            "isHardwareBackgroundPlaneEnabled":
                "Return whether the opt-in hardware composer background parallax plane has been requested. "
                "Defaults to false.",
            "isHardwareBackgroundPlaneActive":
                "Return true when a hardware background buffer is actively composited behind the foreground plane, "
                "or false when disabled, unsupported, cold-starting or fallen back to Canvas.",
        }, stable=True,
    ),
    "ParallaxOptions": Entry(
        PARALLAX, "Choose how foreground scenes and background artwork move together.",
        {"DEFAULT": "Pair scenes by ordinal with linear motion, content bounds and centered underfill."}, stable=True,
    ),
    "ParallaxOptions.Builder": Entry(
        PARALLAX, "Set scene alignment, edge handling and mapping. Each enum setter rejects null. "
        "Configure one builder at a time and share only the immutable result.",
        {
            "Builder": None,
            "presentation": "Display neighboring scenes in a strip or isolate one scene at a time.",
            "alignment": "Choose the corresponding reading lines in the two padded viewports.",
            "edges": "Choose how finite strips approach their endpoints.",
            "underfill": "Place a short strip as a unit, including its internal gaps.",
            "fallback": "Choose whether to measure intervening cells when exact geometry is unavailable. Measurement may bind many rows.",
            "seam": "Control the background as a circular foreground crosses from the final scene to the first.",
            "interior": "Pan within oversized scenes or hold a single aligned position.",
            "curve": "Choose linear or smoothstep interpolation between aligned positions.",
            "handoff": "The next scene takes over at this fraction, inclusive. The default is 0.5. "
                       "NaN, infinity and values outside 0 through 1 throw IllegalArgumentException.",
            "sceneMap": "Use an explicit correspondence. Pass null for ordinal pairing of equal-length sequences.",
            "build": "Return an immutable snapshot of the current options.",
        }, stable=True,
    ),
    "ParallaxOptions.Presentation": Entry(
        PARALLAX, "Choose which background scenes can be visible at once.",
        {
            "STRIP": "Show all scenes intersecting the viewport, including neighbors. This is the default.",
            "ONE_SCENE": "Paint only the active scene. The handoff fraction decides when its replacement appears.",
        }, stable=True,
    ),
    "ParallaxOptions.Alignment": Entry(
        PARALLAX, "Match the reading line in each padded viewport.",
        {
            "SNAP": "Follow the foreground snap line. Free scrolling and onScreen use the center. This is the default.",
            "START": "Register the two start lines.",
            "CENTER": "Register the centers of the two viewports.",
            "END": "Register the two end lines.",
        }, stable=True,
    ),
    "ParallaxOptions.Edges": Entry(
        PARALLAX, "Control the endpoints of a finite background strip.",
        {
            "CONTENT": "Clamp the strip to its content bounds. This is the default.",
            "GUTTERS": "Allow empty space before or after the content to keep the reading lines aligned.",
            "ENDS_TOGETHER": "Match the foreground’s reachable endpoints to the two ends of the background.",
        }, stable=True,
    ),
    "ParallaxOptions.Gravity": Entry(
        PARALLAX, "Place the whole background strip, gaps included, when it fits inside its viewport.",
        {
            "START": "Place the strip at the start of the viewport.",
            "CENTER": "Center the strip. This is the default.",
            "END": "Place the strip at the end of the viewport.",
        }, stable=True,
    ),
    "ParallaxOptions.Fallback": Entry(
        PARALLAX, "Choose how to obtain geometry between distant scenes.",
        {
            "LOCAL": "Require exact metadata for distant spans. This is the default.",
            "MEASURE": "Permit a walk through every intervening cell when metadata is missing. "
                       "This can bind and measure many rows on the UI thread.",
        }, stable=True,
    ),
    "ParallaxOptions.Seam": Entry(
        PARALLAX, "Choose the transition as a circular foreground wraps past its last scene.",
        {
            "WRAP": "Repeat the background each cycle. This is the default.",
            "CUT": "Switch finite backgrounds at the configured handoff fraction.",
            "HOLD": "Keep the outgoing finite background until the next scene’s entry landmark.",
        }, stable=True,
    ),
    "ParallaxOptions.Interior": Entry(
        PARALLAX, "Choose how a scene larger than the viewport moves between its edges.",
        {
            "PAN": "Move proportionally between flush edges. This is the default.",
            "LANDMARK": "Hold the scene at one aligned position.",
        }, stable=True,
    ),
    "ParallaxOptions.Curve": Entry(
        PARALLAX, "Interpolate between consecutive landmarks. Both curves reach the same endpoints.",
        {
            "LINEAR": "Move in direct proportion to foreground progress. This is the default.",
            "SMOOTHSTEP": "Ease away from one landmark and slow down near the next.",
        }, stable=True,
    ),
    "ParallaxSceneMap": Entry(
        PARALLAX, "Pair foreground and background scenes using stable IDs or a positional mapping.",
        {
            "ParallaxSceneMap": "Pass parallel arrays of foreground and background IDs. Each ID identifies the first item of a scene.",
            "byPosition": "Map each foreground ordinal to a background ordinal. Replace the map when the correspondence changes.",
        }, stable=True,
    ),
    "ImageCropParallax": Entry(
        PARALLAX,
        "Compute bounded image-inside-frame crop parallax clamped to maxTravelPx and overscan, cutting to zero under reduced motion.",
        {
            "ImageCropParallax":
                "Create a crop parallax helper with a finite speed multiplier and finite nonnegative maxTravelPx. "
                "Non-finite speed or negative/non-finite maxTravelPx throws IllegalArgumentException.",
            "getSpeed": "Read the configured parallax speed multiplier.",
            "getMaxTravelPx": "Read the configured maximum translation travel in pixels.",
            "computeTranslationPx(ItemMotionPose)":
                "Compute the scroll-axis crop translation in pixels clamped to maxTravelPx, or 0 under reduced motion.",
            "computeTranslationPx(ItemMotionPose, float)":
                "Compute the scroll-axis crop translation in pixels clamped to both maxTravelPx and overscanPx, or 0 under reduced motion.",
            "applyToImageView":
                "Apply the bounded crop translation along the pose’s scroll axis and zero the cross axis on imageView.",
            "resetImageView": "Reset both translationX and translationY on imageView back to zero.",
        },
        stable=False,
    ),
    "DepthBackdropLayer": Entry(
        PARALLAX, "Specify an immutable repeating color-band depth layer for DepthBackdropRenderer.",
        {
            "DepthBackdropLayer":
                "Create an immutable layer with finite speed, finite positive patternSpanPx, and ARGB primary and accent colors. "
                "Non-finite speed or non-positive/non-finite patternSpanPx throws IllegalArgumentException.",
            "getSpeed": "Read the relative scroll speed factor of this layer.",
            "getPatternSpanPx": "Read the positive repeating tile span in pixels.",
            "getPrimaryColor": "Read the primary band ARGB fill color.",
            "getAccentColor": "Read the trailing-half accent band ARGB fill color.",
            "computePhasePx":
                "Compute the wrapped repeating phase offset in [0, patternSpanPx) for a signed 64-bit scroll offset, or 0 when reducedMotion is true.",
        },
        stable=False,
    ),
    "DepthBackdropRenderer": Entry(
        PARALLAX,
        "Draw deterministic, zero-allocation multi-layer repeating Canvas backdrops driven by 64-bit scroll offsets or scene extents.",
        {
            "DepthBackdropRenderer":
                "Create a renderer with a defensive copy of the ordered back-to-front DepthBackdropLayer list. "
                "Null elements throw IllegalArgumentException.",
            "getLayerCount": "Read the number of configured depth layers.",
            "getLayer": "Read the DepthBackdropLayer at zero-based index.",
            "computeLayerPhasePx":
                "Compute the wrapped repeating phase offset in [0, patternSpanPx) for one layer at scrollOffsetPx, or 0 under reduced motion.",
            "computeProjectedOffsetPx":
                "Project a foreground scroll offset onto a layer’s background strip using scene and viewport extents, cutting to 0 under reduced motion.",
            "draw":
                "Draw all configured depth layers back-to-front onto canvas without per-frame allocations, freezing at offset 0 when reducedMotion is true.",
        },
        stable=False,
    ),
    "IncrementalAdapter": Entry(
        ADAPTERS, "Notify the collection about inserts, removals, moves and content changes.",
        {
            "notifyItemRangeChanged": "Send the start, count and optional payload after editing the model. A null payload requests a full bind.",
            "notifyItemRangeInserted": "Report the starting position and count of newly inserted rows.",
            "notifyItemRangeRemoved": "Report the former starting position and count of removed rows.",
            "notifyItemRangeMoved": "The destination is the final starting index of the moved range.",
            "getView": "Bind a non-null change payload to the current row. Newly visible items still need the ordinary full binder.",
        }, stable=True,
    ),
    "AsyncListAdapter": Entry(
        ADAPTERS, "Submit immutable snapshots for comparison on a worker and publication on the main thread.",
        {
            "protected AsyncListAdapter(Executor)":
                "Pass an application-owned worker executor to super. Comparisons run there and the newest snapshot is published on the main thread.",
            "protected abstract long getStableId(T)":
                "Return an ID unique within the snapshot that stays constant for the lifetime of the item.",
            "protected abstract boolean areContentsTheSame(T, T)":
                "Compare the previous and submitted versions of the same stable item on the worker. Return true when the displayed content is unchanged.",
            "protected Object getChangePayload(T, T)":
                "Optionally compute a partial-bind payload on the worker for changed content. Returning null requests a full bind and is the default.",
            "submitList": "Submit on the UI thread. The adapter copies the list container. Keep each model immutable and use unique stable IDs.",
            "hasStableIds": "Every published item needs a stable ID.",
            "getCount": "Read the published snapshot’s size. Pending submissions may still be comparing.",
            "getItem": "Read an item from the published snapshot.",
            "getItemId": "Read the stable ID of the item in the published snapshot.",
            "positionForStableId": LOOKUP,
        },
        stable=True,
        next_contracts={
            "submitList(List<? extends T>, AsyncListAdapter.OnListSubmittedListener)":
                "Submit on the UI thread and invoke listener once on the main looper with the terminal "
                "SubmitOutcome (COMMITTED, SUPERSEDED, or REJECTED).",
        },
    ),
    "AsyncListAdapter.SubmitOutcome": Entry(
        ADAPTERS,
        "Identify the terminal publication outcome reported for an AsyncListAdapter.submitList request.",
        {
            "COMMITTED": "The submitted snapshot was published as the active adapter contents.",
            "SUPERSEDED": "A newer submitList call replaced this submission before publication.",
            "REJECTED": "The submission was rejected due to duplicate stable IDs or worker execution failure.",
        },
        stable=False,
    ),
    "AsyncListAdapter.OnListSubmittedListener": Entry(
        ADAPTERS,
        "Receive one terminal SubmitOutcome callback on the main looper for an AsyncListAdapter.submitList request.",
        {
            "onListSubmitted":
                "Called once on the main looper when the submission commits, is superseded, or is rejected.",
        },
        stable=False,
    ),
    "StableIdLookup": Entry(
        ADAPTERS, "Find the current adapter position of a model by its stable ID.",
        {"positionForStableId": LOOKUP}, stable=True,
    ),
    "ItemContentAdapter": Entry(
        ADAPTERS, "Prepare reusable row content on a worker before binding the view.",
        {
            "getItemPreparationExecutor": "Supply an application-owned background executor.",
            "getItemPreparationKey": "Capture the immutable content, revision and relevant configuration on the UI thread. Return null for ordinary binding.",
            "prepareItemContent": "Use only the captured input on the worker. Respect cancellation and return null when no result is available.",
            "bindPreparedItem": "Bind the current result on the main thread using the usual recyclable view.",
        }, stable=True,
    ),
    "TypedViewFactory": Entry(
        ADAPTERS,
        "Create unbound item views for a view type independently of binding, on the main thread or a background warmer.",
        {
            "createView":
                "Construct a new unbound child view for the view type. "
                "When invoked by AsyncPoolWarmer, runs off the main thread and parent may be null.",
        },
        stable=True,
    ),
    "StagedAdapter": Entry(
        ADAPTERS,
        "Split row creation, optional worker preparation and main-thread binding so prefetch can pause between frame slices.",
        {
            "bindView(int, View, ViewGroup)":
                "Bind the item at position into a newly created or recycled view on the main thread.",
            "bindView(int, View, ViewGroup, Object)":
                "Bind the item on the main thread using the optional payload from prepareItem, or null. "
                "Defaults to the three-argument bindView.",
            "prepareItem":
                "Compute an immutable payload for position on a background worker when supportsAsyncPreparation returns true. "
                "Defaults to null.",
            "supportsAsyncPreparation":
                "Return true to invoke prepareItem off the main thread before binding predicted items. Defaults to false.",
        },
        stable=True,
    ),
    "AsyncPoolWarmer": Entry(
        ADAPTERS,
        "Pre-inflate unbound item views on a background thread and deliver them to a host scrap pool or SharedRowPool.",
        {
            "AsyncPoolWarmer(Context)":
                "Target the host context using Parchment’s lazy background prefetch executor. "
                "Passing null throws NullPointerException.",
            "AsyncPoolWarmer(Context, Executor)":
                "Target the host context using a caller-supplied background executor. "
                "Passing null for either argument throws NullPointerException.",
            "AsyncPoolWarmer(Context, int, Executor)":
                "Apply an optional theme overlay resource (or 0 for none) during background inflation while keying pool donations "
                "by the original context. Passing a null context throws NullPointerException; pass null for executor to use the default executor.",
            "warm(SharedRowPool, TypedViewFactory, int, int)":
                "Call on the main thread to asynchronously pre-inflate up to count unbound views for viewType off the main thread "
                "and offer them to a SharedRowPool on the main thread. Rejects null arguments with NullPointerException and negative "
                "viewType or count with IllegalArgumentException.",
            "warm(AbstractAdapterView<?, ?>, TypedViewFactory, int, int)":
                "Call on the main thread to asynchronously pre-inflate up to count unbound views for viewType off the main thread "
                "and deliver them to the host’s typed scrap pool on the main thread if its adapter swap generation still matches. "
                "Rejects null arguments with NullPointerException and negative viewType or count with IllegalArgumentException.",
            "warm(AbstractAdapterView<?, ?>, int, int)":
                "Call on the main thread to asynchronously pre-inflate up to count unbound views for viewType off the main thread "
                "using the host’s installed TypedViewFactory adapter and deliver them to its scrap pool on the main thread. "
                "Rejects a null host with NullPointerException, negative viewType or count with IllegalArgumentException, and a "
                "missing or non-TypedViewFactory adapter with IllegalStateException.",
            "cancel":
                "Cancel all queued and in-flight warming requests on the main thread and release undelivered views. "
                "The warmer remains reusable.",
            "close":
                "Shut down the warmer on the main thread, cancel active requests and release undelivered views. "
                "Subsequent warm calls are ignored.",
        },
        stable=True,
    ),
    "RowLifecycle": Entry(
        ADAPTERS, "Release row resources when the view is unbound or leaves the recycler.",
        {
            "onRowUnbound": "Clear work belonging to the previous model. A detached row cached for the same item keeps its binding.",
            "onRowReleased": "Release resources owned by the row after recycling or a removal animation. Reusing the instance starts a new lifecycle.",
        }, stable=True,
    ),
    "SharedRowPool": Entry(
        ADAPTERS, "Share compatible unbound rows across collections on the same screen.",
        {
            "SharedRowPool":
                "Set the total capacity. Negative values throw IllegalArgumentException. "
                "A row can be reused by a host with the same context instance.",
            "clear": "Release the currently pooled rows while leaving the pool available for later offers.",
            "close": "Release current rows and reject future offers when the screen ends.",
        }, stable=True,
    ),
    "SharedRowPoolProvider": Entry(
        ADAPTERS, "Choose a shared pool for an adapter view type.",
        {"getSharedRowPool": "Return the same pool for interchangeable rows, or null to keep the type private."},
        stable=True,
    ),
    "FixedItemExtentProvider": Entry(
        ADAPTERS, "Supply a uniform row extent for direct list positioning.",
        {"getFixedItemExtent": "Return the scroll-axis size in pixels without spacing. Return zero for unknown or variable extents."},
        stable=True,
    ),
    "ItemExtentProvider": Entry(
        ADAPTERS, "Report row sizes so the list can calculate distances without binding every row.",
        {
            "getItemExtent": "Return the row height or width in pixels without spacing. Use zero when unknown. Avoid measuring a view here.",
            "getItemExtentPrefix": "Sum the extents before the exclusive end without spacing. Return −1 if the exact sum is unavailable.",
            "getItemExtentGeneration()": "Change the generation when size metadata changes without an adapter notification.",
            "getItemExtentGeneration(ViewGroup, boolean)": "Report the size generation for this viewport and orientation.",
        }, stable=True,
    ),
    "SnapAlignment": Entry(
        MOTION, "Align a fractional point on the item with a fractional point in the viewport.",
        {
            "START": "Align the leading edge of a cell with the leading edge of the padded viewport (0, 0).",
            "CENTER": "Align the center of a cell with the center of the padded viewport (0.5, 0.5).",
            "END": "Align the trailing edge of a cell with the trailing edge of the padded viewport (1, 1).",
            "keyline":
                "Create a keyline alignment placing the center of a cell at viewportFraction in [0, 1] plus offsetPx. "
                "Out-of-range or non-finite viewportFraction throws IllegalArgumentException.",
            "forHinge":
                "Compute a hinge-aware alignment avoiding foldable hinges (centering in the upper tabletop pane or wider book pane, "
                "falling back to CENTER when hinge is null or empty).",
            "SnapAlignment(double, double)":
                "Pass the padded viewport fraction first and the cell fraction second, each in [0, 1]. "
                "NaN, infinity and out-of-range values throw IllegalArgumentException.",
            "SnapAlignment(double, double, int)":
                "Add a signed pixel offset after alignment. Positive offsets move down or right, or left in horizontal logical RTL. "
                "Fractions outside [0, 1], NaN and infinity throw IllegalArgumentException.",
            "getViewportFraction": "Read the viewport anchor fraction in [0, 1].",
            "getCellFraction": "Read the cell anchor fraction in [0, 1].",
            "getOffsetPx": "Read the signed pixel offset applied after fractional alignment.",
        }, stable=True,
    ),
    "MagneticSnapPolicy": Entry(
        MOTION,
        "Configure an opt-in magnetic capture band that settles low-velocity landings on nearby snap targets without blocking fast flings.",
        {
            "MagneticSnapPolicy":
                "Set a positive captureRadiusPx and finite nonnegative escapeVelocityPxPerSec. "
                "Non-positive radius or negative/non-finite escape velocity throws IllegalArgumentException.",
            "getCaptureRadiusPx": "Read the inclusive capture radius in pixels around a projected landing.",
            "getEscapeVelocityPxPerSec":
                "Read the inclusive launch-velocity ceiling in pixels per second above which flings escape magnetic capture.",
            "shouldCapture":
                "Return true when signed distancePx lies within captureRadiusPx and launch speed is at or below escapeVelocityPxPerSec.",
            "evaluateTarget":
                "Return candidateTarget if captured without reversing a non-zero launchVelocityPxPerSec, or projectedOffset to continue free scrolling.",
            "selectCandidateTarget":
                "Select the preferred velocity-compatible candidate between two snap offsets around projectedOffset and apply evaluateTarget.",
        },
        stable=False,
    ),
    "ScrollAnimator": Entry(
        MOTION, "Expose public bounds for fling friction coefficients and snap-settling durations.",
        {
            "MIN_FLING_FRICTION": "Lower bound applied to finite positive fling friction coefficients (0.001f).",
            "MAX_FLING_FRICTION": "Upper bound applied to finite positive fling friction coefficients (1.0f).",
            "MIN_SETTLE_DURATION_MS": "Minimum allowed maximum snap-settling duration in milliseconds (50).",
            "MAX_SETTLE_DURATION_MS": "Maximum allowed maximum snap-settling duration in milliseconds (1000).",
            "DEFAULT_MAX_SNAP_DURATION_MS": "Default maximum snap-settling duration in milliseconds (500).",
        },
        stable=False,
    ),
    "ItemMotionPolicy": Entry(
        MOTION, "Apply opt-in per-item visual transforms after each layout and scroll frame and restore views on reset.",
        {
            "apply": "Apply visual transform properties to a laid-out child view for the supplied read-only ItemMotionPose.",
            "reset": "Restore all view properties modified by this policy before recycling, detaching, replacing or clearing it.",
            "resetTransformProperties":
                "Restore 2D/3D translation, translationZ, scale, rotation, alpha, camera distance, pivot and policy-culled visibility "
                "to neutral identity defaults without modifying baseline elevation or app-set visibility.",
        },
        stable=False,
    ),
    "ItemMotionPose": Entry(
        MOTION, "Read an immutable viewport motion snapshot supplied to ItemMotionPolicy for one laid-out child view.",
        {
            "ItemMotionPose":
                "Create an immutable motion pose; non-finite values sanitize to 0, normalizedProgress clamps to [-1, 1], "
                "visibilityFraction clamps to [0, 1] and non-positive viewportExtentPx clamps to 0.",
            "getPosition": "Read the item’s adapter position, or INVALID_POSITION.",
            "getCenterDistancePx": "Read the signed pixel distance from the viewport center to the item center along the scroll axis.",
            "getNormalizedProgress": "Read normalized viewport progress in [-1, 1], where 0 aligns item center with viewport center.",
            "getVisibilityFraction": "Read the clipped visible fraction of the item along the scroll axis in [0, 1].",
            "getViewportExtentPx": "Read the padded viewport extent along the scroll axis in pixels.",
            "getScrollVelocityPxPerSecond": "Read the signed main-axis scroll velocity in pixels per second, or 0 when idle.",
            "isVertical": "Return true for vertical collections or false for horizontal collections.",
            "isReducedMotion": "Return true when system reduced-motion or disabled-animator preferences are active.",
            "measureForChild":
                "Measure an immutable ItemMotionPose for a laid-out child view relative to the supplied padded viewport bounds.",
        },
        stable=False,
    ),
    "SpatialMotionPolicy": Entry(
        MOTION,
        "Extend ItemMotionPolicy for zero-allocation 3D transforms with Z-ordered painting, hit-testing, dimming, sheen, and back-face culling.",
        {
            "evaluate":
                "Populate the host-reused MotionTransform3D (pre-reset to identity) for pose without per-frame heap allocations.",
            "apply":
                "Default standalone fallback that evaluates into a local MotionTransform3D and applies transform and culling visibility directly to itemView.",
            "reset": "Default implementation delegating to ItemMotionPolicy.resetTransformProperties(itemView).",
        },
        stable=False,
    ),
    "MotionTransform3D": Entry(
        MOTION,
        "Hold reusable 3D transform, pivot, Z-order, camera, dimming, sheen, and visibility fields populated by SpatialMotionPolicy.",
        {
            "DEFAULT_CAMERA_DISTANCE_MULTIPLIER": "Default density-squared perspective camera-distance multiplier (8f).",
            "MotionTransform3D": "Create a transform container initialized to neutral identity defaults.",
            "reset": "Restore all transform, pivot, Z-order, camera, dimming, sheen and visibility fields to neutral identity defaults.",
            "copyFrom": "Copy every field from other into this instance. Passing null throws NullPointerException.",
            "getTranslationX": "Read the horizontal translation in pixels.",
            "setTranslationX": "Set the horizontal translation in pixels. Non-finite values default to 0.",
            "getTranslationY": "Read the vertical translation in pixels.",
            "setTranslationY": "Set the vertical translation in pixels. Non-finite values default to 0.",
            "getScaleX": "Read the horizontal scale factor.",
            "setScaleX": "Set the horizontal scale factor. Non-finite values default to 1.",
            "getScaleY": "Read the vertical scale factor.",
            "setScaleY": "Set the vertical scale factor. Non-finite values default to 1.",
            "getRotationX": "Read the rotation around the horizontal X axis in degrees.",
            "setRotationX": "Set the rotation around the horizontal X axis in degrees. Non-finite values default to 0.",
            "getRotationY": "Read the rotation around the vertical Y axis in degrees.",
            "setRotationY": "Set the rotation around the vertical Y axis in degrees. Non-finite values default to 0.",
            "getRotationZ": "Read the in-plane rotation around the Z axis in degrees.",
            "setRotationZ": "Set the in-plane rotation around the Z axis in degrees. Non-finite values default to 0.",
            "getPivotFractionX": "Read the horizontal pivot fraction relative to child width (0.5 is center).",
            "setPivotFractionX": "Set the horizontal pivot fraction relative to child width. Non-finite values default to 0.5.",
            "getPivotFractionY": "Read the vertical pivot fraction relative to child height (0.5 is center).",
            "setPivotFractionY": "Set the vertical pivot fraction relative to child height. Non-finite values default to 0.5.",
            "getAlpha": "Read the child opacity clamped to [0, 1].",
            "setAlpha": "Set the child opacity clamped to [0, 1]. Non-finite values default to 1.",
            "getZOrder": "Read the logical paint and hit-test depth order; higher values draw in front and receive touches first.",
            "setZOrder": "Set the logical paint and hit-test depth order. Non-finite values default to 0.",
            "getCameraDistanceMultiplier": "Read the positive perspective camera-distance multiplier.",
            "setCameraDistanceMultiplier":
                "Set the positive perspective camera-distance multiplier. Non-finite or <= 0 values fall back to DEFAULT_CAMERA_DISTANCE_MULTIPLIER.",
            "getDimAlpha": "Read the depth-dimming scrim opacity in [0, 1].",
            "setDimAlpha": "Set the depth-dimming scrim opacity clamped to [0, 1]. Non-finite values default to 0.",
            "getSpecularIntensity": "Read the focal specular sheen intensity in [0, 1].",
            "setSpecularIntensity": "Set the focal specular sheen intensity clamped to [0, 1]. Non-finite values default to 0.",
            "isVisible": "Return whether this item should paint and receive hit-tests, or false when culled without invalidating layout.",
            "setVisible": "Set whether this item is visible or culled from painting and hit-testing.",
            "computeCameraDistancePx":
                "Compute the density-invariant Android perspective camera distance in pixels for density using 480 * max(1, density)^2 * multiplier.",
        },
        stable=False,
    ),
    "CardTransformPresets": Entry(
        MOTION,
        "Create built-in 2D ItemMotionPolicy and orientation-aware true 3D SpatialMotionPolicy presets with automatic reduced-motion fallback.",
        {
            "arcTable":
                "Create a curved arc-path ItemMotionPolicy offsetting items along arcRadiusPx and rotating up to maxRotationDeg. "
                "Non-finite arguments throw IllegalArgumentException; non-positive radii produce flat identity layout.",
            "coverFlow":
                "Create a legacy cover-flow ItemMotionPolicy tilting neighbors up to maxRotationYDeg, scaling to minScale in (0, 1], "
                "fading to minAlpha in [0, 1] with positive cameraDistanceMultiplier. Invalid values throw IllegalArgumentException.",
            "stackedCards":
                "Create a stacked-card ItemMotionPolicy with visibleDepth >= 1, scaleStep in [0, 0.5] and nonnegative offsetStepPx. "
                "Out-of-range or non-finite values throw IllegalArgumentException.",
            "coverFlow3D()":
                "Create a true 3D cover-flow SpatialMotionPolicy with default tilt, foreshortening pull, Z-ordering, depth dimming and focal sheen.",
            "coverFlow3D(float, float, float, float, float, float)":
                "Create a customizable 3D cover-flow SpatialMotionPolicy with nonnegative maxRotationDeg, minScale in (0, 1], "
                "minAlpha in [0, 1], nonnegative overlapCompressionFraction, maxDimAlpha in [0, 1] and positive cameraDistanceMultiplier. "
                "Invalid values throw IllegalArgumentException.",
            "cylindricalWheel()":
                "Create a convex 3D cylindrical drum SpatialMotionPolicy auto-scaled to viewport extent with back-face culling past 90 degrees.",
            "cylindricalWheel(float, float, float, boolean, float)":
                "Create a customizable 3D cylindrical wheel with positive radiusPx, maxArcDegrees in (0, 180], minScale in (0, 1], "
                "optional backFaceFade and positive cameraDistanceMultiplier. Invalid values throw IllegalArgumentException.",
            "cardCube()":
                "Create an edge-pivoted 90-degree 3D cube SpatialMotionPolicy with default perspective and depth dimming.",
            "cardCube(float, float)":
                "Create a customizable 3D cube SpatialMotionPolicy with positive cameraDistanceMultiplier and maxDimAlpha in [0, 1]. "
                "Invalid values throw IllegalArgumentException.",
            "bookFlip()":
                "Create a spine-hinged 3D book page-flip SpatialMotionPolicy (RTL- and orientation-aware) with back-face culling past 90 degrees.",
            "bookFlip(float, float)":
                "Create a customizable 3D book page-flip SpatialMotionPolicy with positive cameraDistanceMultiplier and maxDimAlpha in [0, 1]. "
                "Invalid values throw IllegalArgumentException.",
            "accordionFold()":
                "Create an alternating V-fold accordion SpatialMotionPolicy with default perspective and crease dimming.",
            "accordionFold(float, float)":
                "Create a customizable accordion-fold SpatialMotionPolicy with positive cameraDistanceMultiplier and maxDimAlpha in [0, 1]. "
                "Invalid values throw IllegalArgumentException.",
            "helixDepthWheel()":
                "Create a sinusoidal helical depth-wheel SpatialMotionPolicy with default twist, focal scale and density-scaled radial arc.",
            "helixDepthWheel(float, float, float, float)":
                "Create a customizable helical depth-wheel with nonnegative twistDegrees, depthScale in (0, 1], nonnegative radialOffsetPx "
                "and positive cameraDistanceMultiplier. Invalid values throw IllegalArgumentException.",
            "cardDeckStack()":
                "Create an anchor-collapsed 3D card deck SpatialMotionPolicy with default depth, step peeks, fan tilt and leading-card peel.",
            "cardDeckStack(int, float, float, float)":
                "Create a customizable 3D card deck SpatialMotionPolicy with visibleDepth >= 1, scaleStep in [0, 0.5], nonnegative offsetStepPx "
                "and finite fanRotationDeg. Invalid values throw IllegalArgumentException.",
        },
        stable=False,
    ),
    "CardDeckTouchController": Entry(
        MOTION,
        "Drive 2D swipe-to-dismiss card decks with rotational tilt, spring snap-back, background-card focus, and O(1) bounded undo.",
        {
            "DEFAULT_DISMISS_THRESHOLD_FRACTION": "Default normalized displacement threshold required to commit a swipe (0.38f).",
            "DEFAULT_MAX_TILT_DEGREES": "Default maximum rotational torque tilt in degrees during horizontal drags (16f).",
            "DEFAULT_UNDERLYING_SCALE_STEP": "Default scale delta interpolated on the underlying card as the top card peels (0.06f).",
            "DEFAULT_UNDO_CAPACITY": "Default O(1) bounded undo ring-buffer capacity (64).",
            "CardDeckTouchController()": "Create a card deck controller with DEFAULT_UNDO_CAPACITY.",
            "CardDeckTouchController(int)":
                "Create a card deck controller with a nonnegative bounded undo capacity. Negative values throw IllegalArgumentException.",
            "attach":
                "Attach to a non-null AbstractAdapterView deck host, intercepting 2D swipe-peel gestures and registering card-deck accessibility actions. "
                "Passing null throws NullPointerException.",
            "detach": "Detach from the current host and cancel any active drag or settle animation.",
            "close": "Equivalent to detach(). Use on the main thread, including with try-with-resources.",
            "cancelActiveInteraction":
                "Cancel an active drag, snap-back or dismissal on the main thread. Restore the cards and report neutral "
                "swipe progress without calling OnCardDismissedListener.",
            "isAttached": "Return whether this controller is currently attached to a deck host.",
            "setDismissThresholdFraction":
                "Set the normalized displacement threshold in (0, 1] required to commit a swipe. Out-of-range or non-finite values throw IllegalArgumentException.",
            "getDismissThresholdFraction": "Read the normalized swipe dismissal threshold in (0, 1].",
            "setMaxTiltDegrees":
                "Set the maximum rotational torque tilt in [0, 90] degrees during horizontal drags. Out-of-range or non-finite values throw IllegalArgumentException.",
            "getMaxTiltDegrees": "Read the maximum rotational torque tilt in degrees.",
            "setUnderlyingScaleStep":
                "Set the scale reduction step in [0, 0.5] applied to the underlying card at rest. Out-of-range or non-finite values throw IllegalArgumentException.",
            "getUnderlyingScaleStep": "Read the underlying card scale step in [0, 0.5].",
            "setDismissVelocityThresholdPxPerSecond":
                "Set the positive finite throw velocity threshold in pixels per second required to commit a fast fling swipe. "
                "Non-positive or non-finite values throw IllegalArgumentException.",
            "getDismissVelocityThresholdPxPerSecond": "Read the swipe throw velocity threshold in pixels per second.",
            "setAllowedDirections": "Configure which cardinal directions (left, right, up, down) may commit a dismissal.",
            "isDirectionAllowed": "Return whether direction is allowed to dismiss a card. Passing null throws NullPointerException.",
            "setTapBackgroundToFocusEnabled": "Enable or disable tapping a background card to call bringToFront(position). Enabled by default.",
            "isTapBackgroundToFocusEnabled": "Return whether tapping a background card brings it to the front.",
            "setKeyboardControlEnabled":
                "Enable or disable D-pad, keyboard, and gamepad card dismissals and undo shortcuts on the attached deck host. Enabled by default.",
            "isKeyboardControlEnabled": "Return whether D-pad, keyboard, and gamepad deck controls are enabled.",
            "setOnSwipeProgressListener": "Register or clear the listener notified of live normalized 2D swipe progress.",
            "setOnCardDismissedListener": "Register or clear the listener notified when a card dismissal commits.",
            "setOnCardUndoListener": "Register or clear the listener notified when undoLastDismiss() restores a card.",
            "setOnCardFocusListener": "Register or clear the listener notified when a card is brought to the front.",
            "getSwipeProgressX": "Read the latest horizontal swipe progress in [-1, 1].",
            "getSwipeProgressY": "Read the latest vertical swipe progress in [-1, 1].",
            "isDragging": "Return true while the user is actively dragging the frontmost card.",
            "isAnimating": "Return true while a spring snap-back or off-screen dismiss animation is running.",
            "getFocusedPosition": "Read the most recent position focused via bringToFront(int), or INVALID_POSITION.",
            "canUndo": "Return true when at least one dismissed card is available in the undo ring buffer.",
            "getDismissedCount": "Read the current number of entries stored in the undo stack.",
            "getUndoCapacity": "Read the configured maximum undo stack capacity.",
            "clearUndoHistory": "Clear all stored entries in the undo history without invoking listeners.",
            "dismiss":
                "Programmatically dismiss the frontmost card in direction (cutting immediately under reduced motion). "
                "Rejects null with NullPointerException; returns false if detached, disallowed, NONE or empty.",
            "undoLastDismiss":
                "Pop and restore the most recently dismissed card from the O(1) undo stack, refresh motion and notify OnCardUndoListener. "
                "Returns null when empty.",
            "bringToFront":
                "Bring the card at position to the front of the deck and notify OnCardFocusListener. Returns false when invalid or detached.",
            "saveState":
                "Capture the ordered undo ring buffer and focused position into a Bundle for configuration changes or process state restoration.",
            "restoreState":
                "Restore the ordered undo ring buffer and focused position previously captured by saveState(). Passing null is a no-op.",
            "getDismissActionId":
                "Return the accessibility action ID for dismissing in direction, or 0 for SwipeDirection.NONE. Rejects null with NullPointerException.",
            "getUndoActionId": "Return the accessibility action ID registered for undoLastDismiss().",
            "populateAccessibilityNodeInfo":
                "Populate info with accessible swipe-dismiss and undo actions for currently allowed directions and undo state. "
                "Passing null throws NullPointerException.",
            "performAccessibilityAction":
                "Execute a card-deck accessibility action previously advertised by populateAccessibilityNodeInfo.",
        },
        stable=False,
    ),
    "CardDeckTouchController.SwipeDirection": Entry(
        MOTION, "Identify cardinal swipe directions recognized by CardDeckTouchController.",
        {
            "NONE": "No active or committed swipe direction.",
            "LEFT": "Swipe toward the left edge.",
            "RIGHT": "Swipe toward the right edge.",
            "UP": "Swipe toward the top edge.",
            "DOWN": "Swipe toward the bottom edge.",
        },
        stable=False,
    ),
    "CardDeckTouchController.DismissedCard": Entry(
        MOTION, "Inspect an immutable record of one dismissed card returned by CardDeckTouchController.undoLastDismiss().",
        {
            "getPosition": "Read the adapter position recorded at dismissal time.",
            "getItemId": "Read the adapter item ID recorded at dismissal time, or INVALID_ROW_ID.",
            "getDirection": "Read the non-null SwipeDirection in which the card was dismissed.",
        },
        stable=False,
    ),
    "CardDeckTouchController.OnSwipeProgressListener": Entry(
        MOTION, "Receive live normalized 2D swipe progress updates during card deck drags and settles.",
        {
            "onSwipeProgress":
                "Called on the UI thread with adapter position, normalized swipeProgressX and swipeProgressY in [-1, 1], and dominant SwipeDirection.",
        },
        stable=False,
    ),
    "CardDeckTouchController.OnCardDismissedListener": Entry(
        MOTION, "Receive notification when a card completes dismissal from a CardDeckTouchController.",
        {
            "onCardDismissed":
                "Called on the UI thread with the dismissed card’s adapter position, itemId and committed SwipeDirection.",
        },
        stable=False,
    ),
    "CardDeckTouchController.OnCardUndoListener": Entry(
        MOTION, "Receive notification when CardDeckTouchController.undoLastDismiss() restores a dismissed card.",
        {
            "onCardUndo":
                "Called on the UI thread with the restored card’s recorded position, itemId and previous SwipeDirection.",
        },
        stable=False,
    ),
    "CardDeckTouchController.OnCardFocusListener": Entry(
        MOTION, "Receive notification when a background card is brought to the front of a card deck.",
        {
            "onCardFocused":
                "Called on the UI thread with the focused card’s adapter position and itemId.",
        },
        stable=False,
    ),
    "GridPinchZoomController": Entry(
        MOTION,
        "Morph GridView or MasonryGridView between column tiers with two-finger pinch gestures, focal anchoring, and zoom actions.",
        {
            "attach(AbstractAdapterView<?, ?>, int[], GridPinchZoomController.OnColumnTierChangedListener)":
                "On the main thread, attach an optional tier listener to a host with adjustable lanes, such as GridView or MasonryGridView. "
                "The controller sorts the tiers and removes duplicates. A null host throws NullPointerException. "
                "An unsupported host, a null array, non-positive counts or fewer than two distinct tiers throw IllegalArgumentException.",
            "zoomIn": "Step one tier toward fewer, larger columns while anchoring the viewport center item. Returns false when closed or at minimum columns.",
            "zoomOut": "Step one tier toward more, smaller columns while anchoring the viewport center item. Returns false when closed or at maximum columns.",
            "setColumnCount":
                "Switch directly to a configured positive columnCount while anchoring the viewport center item. Returns false if closed, unconfigured or already active.",
            "getCurrentColumnCount": "Read the currently active column count.",
            "getCurrentTierIndex": "Read the zero-based index of the active column count in the sorted ascending tiers array.",
            "getZoomProgress": "Read the continuous zoom progress in [0, tiers.length - 1].",
            "isPinching": "Return true while a two-finger pinch gesture is currently active.",
            "setOnPinchProgressListener": "Register or clear a listener notified of continuous pinch progress and settle updates.",
            "getZoomInActionId": "Read the custom accessibility action ID registered for zoomIn().",
            "getZoomOutActionId": "Read the custom accessibility action ID registered for zoomOut().",
            "installAccessibilityActions":
                "Install Zoom in and Zoom out accessibility actions on the host view, chaining any existing AccessibilityDelegate until close().",
            "saveState":
                "Save the active column count and tier index into a Bundle for configuration-change or process-death persistence.",
            "restoreState":
                "Restore the previously saved column tier from state if attached and valid, matching by saved column count first. Passing null is a no-op.",
            "close":
                "Detach touch interception, restore any chained AccessibilityDelegate, cancel settle animations and restore neutral scale. Idempotent.",
        },
        stable=False,
    ),
    "GridPinchZoomController.OnColumnTierChangedListener": Entry(
        MOTION, "Receive notification when a pinch-zoomed grid transitions to a new column tier.",
        {
            "onColumnTierChanged":
                "Called on the UI thread with the new columnCount, sorted tierIndex, focalStableId (or INVALID_ROW_ID) and focalPosition.",
        },
        stable=False,
    ),
    "GridPinchZoomController.OnPinchProgressListener": Entry(
        MOTION, "Receive continuous zoom progress and visual scale updates during pinch gestures and settles.",
        {
            "onPinchProgress":
                "Called on the UI thread with continuous zoomProgress in [0, tiers.length - 1], temporary visualScale and isPinching flag.",
        },
        stable=False,
    ),
    "DragRangeSelectController": Entry(
        MOTION,
        "Enable 2D drag-to-range-select lasso gestures with pre-lasso snapshot restoration and proximity-ramped edge auto-scrolling.",
        {
            "attach(AbstractAdapterView<?, ?>, DragRangeSelectController.OnRangeSelectListener)":
                "On the main thread, attach a lasso with an optional range listener. The controller enables multi-selection "
                "on the host if needed and closes any previous lasso. A null host throws NullPointerException. "
                "An adapter without stable IDs causes IllegalArgumentException.",
            "startSelection":
                "Save the checked items and toggle the anchor. An invalid or disabled anchor, disabled host or closed controller is ignored.",
            "updateSelection":
                "Apply the anchor’s new state to enabled items through the current position, inclusive. Restore items outside "
                "the range to their original state. If the anchor moves, follow its stable ID. If it disappears, cancel the selection.",
            "endSelection": "Commit the active lasso selection, stop edge auto-scrolling and release touch ownership.",
            "cancelSelection":
                "Cancel the active lasso selection, restore the pre-lasso checked state filtered against live items, "
                "stop edge auto-scrolling and release touch ownership.",
            "isActive": "Return true while a lasso range selection gesture is active.",
            "getAnchorPosition": "Read the starting anchor adapter position of the active lasso, or INVALID_POSITION when inactive.",
            "getCurrentPosition": "Read the current pointer adapter position of the active lasso, or INVALID_POSITION when inactive.",
            "close": "Detach touch interception from the host view and cancel any active lasso selection.",
        },
        stable=False,
    ),
    "DragRangeSelectController.OnRangeSelectListener": Entry(
        MOTION, "Receive notifications whenever a DragRangeSelectController lasso range updates.",
        {
            "onRangeSelectionChanged":
                "Called on the UI thread with anchorPosition, currentPosition and total checked selectedCount after applying the range.",
        },
        stable=False,
    ),
    "HapticDetentType": Entry(
        MOTION, "Classify semantic tactile haptic detents emitted by Parchment collections and scrubbers.",
        {
            "SNAP_TICK": "Discrete tick emitted when crossing a snap reading line or item boundary.",
            "SCRUB_TICK": "Frequent tick emitted when scrubbing across chapter or section boundaries.",
            "DRAG_START": "Tactile cue emitted when a drag-to-reorder or lasso selection gesture begins.",
            "SWIPE_THRESHOLD": "Tactile cue emitted when a swipe gesture crosses its activation threshold.",
            "CONFIRM": "Positive confirmation detent emitted when a gesture or action commits.",
            "REJECT": "Negative rejection detent emitted when an action is blocked or cancelled.",
        },
        stable=False,
    ),
    "HapticDetentConfig": Entry(
        MOTION, "Configure velocity-gated, cooldown-throttled tactile detents for collections, scrubbers, and HapticDetentController.",
        {
            "DEFAULT_MIN_INTERVAL_MS": "Default minimum cooldown interval between consecutive detents in milliseconds (28).",
            "DEFAULT_MAX_VELOCITY_PX_PER_SEC": "Default speed ceiling in pixels per second above which tick detents are suppressed (4500f).",
            "defaults": "Return an immutable configuration with haptics and all three detent categories enabled at default thresholds.",
            "disabled": "Return an immutable configuration with all haptic detents disabled.",
            "isEnabled": "Return whether haptic detents are globally enabled.",
            "getMinIntervalMs": "Read the nonnegative cooldown interval in milliseconds between consecutive detents.",
            "getMaxVelocityPxPerSec": "Read the speed ceiling in pixels per second above which SNAP_TICK and SCRUB_TICK detents are suppressed.",
            "isSnapTickEnabled": "Return whether SNAP_TICK detents are enabled.",
            "isScrubTickEnabled": "Return whether SCRUB_TICK detents are enabled.",
            "isGestureDetentsEnabled": "Return whether DRAG_START, SWIPE_THRESHOLD, CONFIRM and REJECT detents are enabled.",
        },
        stable=False,
    ),
    "HapticDetentConfig.Builder": Entry(
        MOTION, "Build an immutable HapticDetentConfig with validated cooldown and velocity thresholds.",
        {
            "Builder": "Create a builder initialized with HapticDetentConfig.defaults() values.",
            "setEnabled": "Enable or disable all haptic detents.",
            "setMinIntervalMs":
                "Set the nonnegative cooldown interval in milliseconds between consecutive detents. Negative values throw IllegalArgumentException.",
            "setMaxVelocityPxPerSec":
                "Set the nonnegative finite velocity ceiling in pixels per second above which tick detents are skipped. "
                "Negative or non-finite values throw IllegalArgumentException.",
            "setSnapTickEnabled": "Enable or disable SNAP_TICK detents.",
            "setScrubTickEnabled": "Enable or disable SCRUB_TICK detents.",
            "setGestureDetentsEnabled": "Enable or disable DRAG_START, SWIPE_THRESHOLD, CONFIRM and REJECT gesture detents.",
            "build": "Validate settings and return an immutable HapticDetentConfig.",
        },
        stable=False,
    ),
    "HapticDetentController": Entry(
        MOTION, "Dispatch velocity-aware, cooldown-gated haptic detents across Android API 21 through 34+.",
        {
            "HapticDetentController":
                "Create a controller governed by a non-null HapticDetentConfig. Passing null throws NullPointerException.",
            "getConfig": "Read the immutable HapticDetentConfig governing this controller.",
            "trigger(View, HapticDetentType, float)":
                "Attempt to emit a detent on host at instantaneous velocityPxPerSec, mapping type onto the richest platform "
                "HapticFeedbackConstants available. Returns false when null, disabled, throttled or above velocity limit.",
            "trigger(View, HapticDetentType)":
                "Attempt to emit a detent on host with zero velocity. Returns true when feedback was triggered.",
            "reset": "Reset cooldown tracking so the next eligible detent can fire immediately.",
        },
        stable=False,
    ),
    "PrependAnchorPolicy": Entry(
        MOTION, "Control how the viewport anchor behaves when new items prepend at the start of a collection.",
        {
            "DEFAULT": "Preserve Parchment’s standard data-update anchoring behavior.",
            "MAINTAIN_VIEWPORT_ANCHOR":
                "Always hold the anchored visible item’s exact pixel edge frozen on prepends, even from index 0 with zero offset.",
            "PIN_TOP_IF_AT_TOP":
                "Stay pinned at index 0 to reveal prepended items when already at the top, while freezing the anchored edge when scrolled down.",
        },
        stable=False,
    ),
    "OnPrependAnchorListener": Entry(
        MOTION, "Receive notifications when items prepend above an anchored viewport without shifting visible content.",
        {
            "onItemsPrepended":
                "Called on the UI thread with positive prependedCount and firstNewItemPosition (typically 0) when items anchor above the viewport.",
        },
        stable=False,
    ),
    "OnItemGestureListener": Entry(
        MOTION, "Control which items can be dragged or swiped and handle the resulting action.",
        {
            "canDrag": "Decide whether the row can be picked up and moved.",
            "getDragHandle": "Return the row or an enabled, visible descendant. Null declines touch pickup without disabling accessibility moves.",
            "onDrawDropTarget": "Draw in the target’s clipped local coordinates without modifying data or views.",
            "canSwipe": "Decide whether a row accepts a swipe in the supplied physical View.FOCUS_* direction.",
            "getSwipeActionLabel": "Supply a localized action name. Null or an empty label uses the directional default.",
            "onMove": "Move the row to its destination index and notify the adapter. Return true if accepted.",
            "onSwipe": "Handle the completed swipe and return whether the action was accepted.",
        }, stable=True,
    ),
    "AbstractAdapterView.OnCheckedItemsChangedListener": Entry(
        MOTION, "Receive changes to the collection’s checked items.",
        {"onCheckedItemsChanged": "Read the new membership from the supplied view using getCheckedItemIds()."},
        stable=True,
    ),
    "CollectionEdgeEffectFactory": Entry(
        MOTION, "Create Android edge feedback for a collection.",
        {"createEdgeEffect": "Create a separate effect for each physical edge using Gravity.TOP, BOTTOM, LEFT or RIGHT, independent of adapter order."},
        stable=True,
    ),
    "NestedFlingConnection": Entry(
        MOTION, "Share the non-touch frames of a user fling with a parent. Set the connection on the "
        "collection’s UI thread. Replacing it or passing null ends the previous session.",
        {
            "start": "Receive View.SCROLL_AXIS_HORIZONTAL or View.SCROLL_AXIS_VERTICAL. Return true "
                     "to accept this session. A rejected session receives no frame or stop callbacks.",
            "preScroll": "Before child layout, return the signed pixels the parent took from the offered "
                         "distance. Consumption is clamped between zero and the offer in its direction.",
            "scroll": "After layout, receive the child’s signed consumption and remainder in pixels. "
                      "Return only the parent’s share of the remainder. The host clamps it to the remaining distance.",
            "stop": "Release the accepted session once when it ends or is interrupted. A new drag, "
                    "detachment or disabling nested scrolling can end it early.",
        }, stable=True,
    ),
    "NestedTouchConnection": Entry(
        MOTION, "Report how much of a touch drag a nested scrolling parent consumes.",
        {
            "dispatchNestedTouchScroll":
                "Dispatch the child’s consumed and remaining X and Y distances in pixels. Add the parent’s share to the "
                "two-element consumed array and report window movement in the optional offset array. "
                "Return true if dispatched, even when the parent consumed zero pixels.",
        }, stable=False,
    ),
    "OnScrollListener": Entry(
        MOTION, "Observe content movement and changes in the scroll state.",
        {
            "onScrollItemsChanged":
                "Called on the UI thread after layout or an accepted seek produces a distinct current, target or settled item snapshot.",
            "onScrolled":
                "Called on the UI thread with nonzero signed content displacement in pixels before any ScrollState.idle transition for that frame. "
                "Positive moves content right or down, the opposite sign from RecyclerView deltas.",
            "onScrollStateChanged":
                "Called on the UI thread when transitioning between dragging, settling and idle, after any displacement callback for the same frame.",
        }, stable=True,
    ),
    "ScrollState": Entry(
        MOTION, "Distinguish an idle collection, a drag and settling motion.",
        {
            "idle": "Motion has stopped.",
            "dragging": "The user has moved the content beyond the touch threshold.",
            "settling": "The collection is moving under a fling, snap or programmatic scroll.",
        }, stable=True,
    ),
    "ScrollItemState": Entry(
        MOTION, "Read the current, target and most recently settled item positions.",
        {
            "EMPTY": "No usable item position is available.",
            "getCurrentPosition": "Read the item at the alignment line, or the first visible item on a free-scrolling collection.",
            "getTargetPosition": "Read the accepted or provisional destination, or −1 when no destination is known.",
            "getSettledPosition": "Read the previous resting item during motion, or −1 before the collection first comes to rest.",
            "getScrollState": None,
        }, stable=True,
    ),
    "ScrollCompletion": Entry(
        MOTION, "Receive the terminal outcome of an accepted animated scroll request.",
        {"onFinished": "Called once on the main thread for each accepted request. A callback may issue a new request."},
        stable=True,
    ),
    "ScrollCompletion.Outcome": Entry(
        MOTION, "Distinguish a completed seek from interruption, replacement or target removal.",
        {
            "COMPLETED": "The target reached its resting location.",
            "INTERRUPTED": "Motion stopped before arrival, including when the layout could no longer advance.",
            "REPLACED": "The host accepted a newer scroll command.",
            "TARGET_REMOVED": "The accepted target disappeared during the seek.",
        }, stable=True,
    ),
    "OnViewportChangedListener": Entry(
        MOTION, "Observe viewport changes caused by scrolling, resizing or layout.",
        {"onViewportChanged": "Read the new snapshot from the callback, including changes that occur while idle."},
        stable=True,
    ),
    "ViewportState": Entry(
        MOTION, "Inspect visible positions, viewport size, offset and motion in one snapshot.",
        {
            "EMPTY": "No committed viewport is available.",
            "getFirstVisiblePosition": "Read the first visible adapter position, or −1 in an empty snapshot.",
            "getLastVisiblePosition": "Read the last visible position. In a circular collection it can wrap past the first item.",
            "getFirstVisibleEdgePixels": "Read the first visible item’s physical leading edge in pixels relative to padding, or zero if nothing is drawn.",
            "getItemCount": "Read the adapter count at the time of the snapshot.",
            "getWidthPixels": "Read the viewport width inside padding.",
            "getHeightPixels": "Read the viewport height inside padding.",
            "getScrollOffsetPixels": VIEWPORT["getScrollOffsetPixels"],
            "isVertical": None, "getScrollState": None,
        }, stable=True,
    ),
    "WorkloadHintSink": Entry(
        MOTION,
        "Receive transient scroll-burst workload-increase hints from a Parchment collection without native core dependencies.",
        {
            "notifyWorkloadIncrease":
                "Called on the UI thread for an upcoming transient workload increase with cpu and gpu flags and the "
                "triggering WorkloadHintSink.Reason. Core Parchment dispatches CPU-only hints subject to cooldown, "
                "visibility and thermal guards.",
        },
        stable=True,
        next_contracts={
            "notifyGpuWorkloadIncrease()":
                "Request a GPU burst of unspecified duration by calling notifyGpuWorkloadIncrease(true, 0L).",
            "notifyGpuWorkloadIncrease(boolean, long)":
                "Pass the expected GPU burst duration in nanoseconds or 0 if unspecified. Negative durations throw "
                "IllegalArgumentException. By default, true calls notifyWorkloadIncrease(false, true, PROGRAMMATIC_JUMP) "
                "and false skips the hint.",
            "notifyWorkloadIncrease":
                "Called on the UI thread for an upcoming transient workload increase with cpu and gpu flags and the "
                "triggering WorkloadHintSink.Reason. Core Parchment dispatches CPU-only hints by default, or includes GPU hints "
                "when setGpuWorkloadHintsEnabled(true) is active, subject to cooldown, visibility and thermal guards.",
        },
    ),
    "WorkloadHintSink.Reason": Entry(
        MOTION,
        "Identify the scroll lifecycle transition that triggered a transient workload-increase hint.",
        {
            "TOUCH_DOWN": "User touched down on an idle collection after sufficient idle dwell.",
            "FLING_START": "User launched a fast fling meeting or exceeding the burst velocity threshold.",
            "PROGRAMMATIC_JUMP": "Application initiated a programmatic scroll, jump or selection seek.",
        },
        stable=True,
    ),
    "OnTileExposureListener": Entry(
        MEDIA, "Handle tiles entering and leaving the configured visibility and dwell conditions.",
        {
            "onTileEntered": "The tile met the visible fraction for the full dwell interval.",
            "onTileExited": "The previously reported tile no longer meets the visibility condition.",
        }, stable=True,
    ),
    "TileExposure": Entry(
        MEDIA, "Read a visible tile’s position, stable ID, clipped bounds and visible fraction.",
        {
            "getPosition": None,
            "getStableId": "Read the stable model ID, or null for a positional adapter. Every signed long is a valid ID.",
            "getVisibleBounds": "Read a copy of the clipped bounds. A tile that has left the collection has empty bounds.",
            "getVisibleFraction": "Read the visible share of the tile’s area on a scale from zero to one.",
        }, stable=True,
    ),
    "TileExposureSubscription": Entry(
        MEDIA, "Manage a tile visibility observation.",
        {"close": "Stop observing when the consuming component ends."},
        stable=True,
    ),
    "OnUpcomingMediaListener": Entry(
        MEDIA, "Request media for upcoming tiles and cancel work that no longer applies.",
        {
            "onMediaRequested": "Start speculative work for this item and target size. The listener owns the request.",
            "onMediaCancelled": "Cancel work matching the prior request for this item and size.",
        }, stable=True,
    ),
    "MediaTarget": Entry(
        MEDIA, "Inspect the item ID, adapter position and target image size for a media request.",
        {
            "UNKNOWN_SIZE": "A dimension of −1 means the target size is unavailable.",
            "getItemId": "Use the stable ID to associate speculative work with the model.",
            "getPosition": "Read the global adapter position at the time of the request.",
            "getWidthPixels": "Read the target width in physical pixels.",
            "getHeightPixels": "Read the target height in physical pixels.",
        }, stable=True,
    ),
    "MediaForecastSubscription": Entry(
        MEDIA, "Manage upcoming media work for a collection.",
        {"close": "Stop forecasting and cancel outstanding requests when the owner finishes."},
        stable=True,
    ),
    "WorkingRangeTier": Entry(
        MEDIA,
        "Identify the concentric speculative preparation tiers surrounding the visible viewport.",
        {
            "PRELOAD":
                "Outer leading tier for background data fetching and worker-only preparation ahead of display warmup.",
            "DISPLAY":
                "Inner leading tier for imminent items needing display-ready preparation before entering the viewport.",
            "TRAILING":
                "Trailing hysteresis tier behind the viewport that briefly retains recent resources to absorb scroll reversals.",
        },
        stable=True,
    ),
    "WorkingRangeSpec": Entry(
        MEDIA,
        "Configure concentric working-range horizons in viewport screens, display-list warmup and preparation concurrency.",
        {
            "DEFAULT":
                "Default configuration: 2.5 preload screens, 1.0 display screen, 0.4 trailing screens, "
                "display-list warmup off and up to 6 concurrent preparations.",
            "DEFAULT_PRELOAD_LEADING_SCREENS": "Default outer leading preload horizon (2.5 viewport screens).",
            "DEFAULT_DISPLAY_LEADING_SCREENS": "Default inner leading display-preparation horizon (1.0 viewport screen).",
            "DEFAULT_TRAILING_SCREENS": "Default trailing retention horizon behind the viewport (0.4 viewport screens).",
            "DEFAULT_DISPLAY_LIST_WARMUP_ENABLED": "Default opt-in state for speculative display-list warmup (false).",
            "DEFAULT_MAX_CONCURRENT_PREPARATIONS": "Default cap on concurrent speculative item preparations (6).",
            "MAX_PRELOAD_LEADING_SCREENS": "Upper bound for the leading preload horizon (8.0 viewport screens).",
            "MAX_DISPLAY_LEADING_SCREENS": "Upper bound for the leading display horizon (4.0 viewport screens).",
            "MAX_TRAILING_SCREENS": "Upper bound for the trailing retention horizon (2.0 viewport screens).",
            "MIN_CONCURRENT_PREPARATIONS": "Lower bound for concurrent speculative item preparations (2).",
            "MAX_CONCURRENT_PREPARATIONS": "Upper bound for concurrent speculative item preparations (16).",
            "getPreloadLeadingScreens": "Read the outer leading preload horizon in viewport screens, within [0, 8].",
            "getDisplayLeadingScreens": "Read the inner leading display-preparation horizon in viewport screens, within [0, 4].",
            "getTrailingScreens": "Read the trailing retention horizon behind the viewport in viewport screens, within [0, 2].",
            "isDisplayListWarmupEnabled": "Read whether speculative display-list warmup is enabled for prepared off-screen views.",
            "getMaxConcurrentPreparations": "Read the maximum number of concurrent speculative item preparations, within [2, 16].",
            "toBuilder": "Create a mutable Builder pre-populated with this specification’s values.",
        },
        stable=True,
    ),
    "WorkingRangeSpec.Builder": Entry(
        MEDIA,
        "Build an immutable WorkingRangeSpec with validated horizons, warmup opt-in and concurrency bounds.",
        {
            "Builder()": "Start from WorkingRangeSpec.DEFAULT settings.",
            "Builder(WorkingRangeSpec)":
                "Copy settings from an existing specification. Passing null throws NullPointerException.",
            "preloadLeadingScreens":
                "Set the outer leading preload horizon in viewport screens. "
                "NaN, infinity and values outside [0, 8] throw IllegalArgumentException.",
            "displayLeadingScreens":
                "Set the inner leading display horizon in viewport screens. "
                "NaN, infinity and values outside [0, 4] throw IllegalArgumentException.",
            "trailingScreens":
                "Set the trailing retention horizon behind the viewport in viewport screens. "
                "NaN, infinity and values outside [0, 2] throw IllegalArgumentException.",
            "displayListWarmupEnabled":
                "Opt in to speculative display-list warmup for prepared off-screen views on API 29 and newer. "
                "Disabled by default and automatically suppressed under thermal throttling.",
            "maxConcurrentPreparations":
                "Set the concurrent speculative preparation cap. Values outside [2, 16] throw IllegalArgumentException.",
            "build": "Return an immutable snapshot of the configured working-range specification.",
        },
        stable=True,
    ),
    "WorkingRangeSnapshot": Entry(
        MEDIA,
        "Inspect the visible, concentric speculative, and predicted fling landing-zone position ranges in one snapshot.",
        {
            "EMPTY_POSITION": "Sentinel endpoint (−1) indicating an empty adapter position interval.",
            "EMPTY": "Empty snapshot with no visible, speculative or landing-zone ranges.",
            "getVisibleFirst": "Read the inclusive first visible adapter position, or EMPTY_POSITION when empty.",
            "getVisibleLast": "Read the inclusive last visible adapter position, or EMPTY_POSITION when empty.",
            "getDisplayFirst": "Read the inclusive first position in the DISPLAY tier, or EMPTY_POSITION when empty.",
            "getDisplayLast": "Read the inclusive last position in the DISPLAY tier, or EMPTY_POSITION when empty.",
            "getPreloadFirst": "Read the inclusive first position in the PRELOAD tier, or EMPTY_POSITION when empty.",
            "getPreloadLast": "Read the inclusive last position in the PRELOAD tier, or EMPTY_POSITION when empty.",
            "getTrailingFirst": "Read the inclusive first position in the TRAILING tier, or EMPTY_POSITION when empty.",
            "getTrailingLast": "Read the inclusive last position in the TRAILING tier, or EMPTY_POSITION when empty.",
            "getLandingFirst": "Read the inclusive first position in the predicted fling landing zone, or EMPTY_POSITION when inactive.",
            "getLandingLast": "Read the inclusive last position in the predicted fling landing zone, or EMPTY_POSITION when inactive.",
            "getScrollDirection":
                "Read adapter-order travel direction: +1 toward higher positions, −1 toward lower positions, or 0 when stationary.",
            "isEmpty": "Return true when every visible, speculative and landing-zone range is empty.",
            "contains":
                "Test whether position lies inside the inclusive bounds for tier. Passing a null tier throws NullPointerException.",
            "matches":
                "Compare normalized inclusive first/last endpoints for visible, display, preload, trailing and landing ranges "
                "followed by scrollDirection without allocating another snapshot.",
        },
        stable=True,
    ),
    "OnWorkingRangeListener": Entry(
        MEDIA,
        "Receive concentric working-range snapshots and per-tier item entry and exit callbacks on the main thread.",
        {
            "onWorkingRangeChanged":
                "Called on the main thread when the committed working-range bounds or scroll direction change.",
            "onItemEnteredRange":
                "Called on the main thread when an adapter position enters a speculative WorkingRangeTier. Default is a no-op.",
            "onItemExitedRange":
                "Called on the main thread when an adapter position exits a speculative WorkingRangeTier. Default is a no-op.",
        },
        stable=True,
    ),
    "WorkingRangeSubscription": Entry(
        MEDIA,
        "Manage a main-thread concentric working-range observation and release its listener on close.",
        {
            "isClosed": "Return true after close() has ended this subscription.",
            "close":
                "Stop observing working-range transitions and release the listener reference. "
                "Safe to call repeatedly or re-entrantly from a callback.",
        },
        stable=True,
    ),
    "BlurEffects": Entry(
        MEDIA,
        "Apply or clear API 31+ RenderEffect Gaussian blurs on views with safe no-op fallbacks on earlier Android releases.",
        {
            "DEFAULT_DOWNSAMPLE_SCALE":
                "Default quarter-resolution downsample scale (0.25f) for BlurEffects.DownsampledBlur.",
            "isBlurSupported":
                "Return true on Android 12 (API 31) and newer when hardware RenderEffect blur creation is supported.",
            "apply":
                "Apply a symmetric Gaussian blur in pixels to target on API 31+, or clear any blur when radiusPx is 0; "
                "returns true only when a positive blur was applied. Throws NullPointerException for a null target "
                "and IllegalArgumentException for negative, NaN or infinite radiusPx.",
            "clear":
                "Clear any RenderEffect attached to target on API 31+; safe no-op on earlier Android releases. "
                "Passing a null target throws NullPointerException.",
        },
        stable=True,
    ),
    "BlurEffects.DownsampledBlur": Entry(
        MEDIA,
        "Draw a reusable downsampled API 31+ offscreen RenderNode blur onto a hardware recording canvas.",
        {
            "DownsampledBlur()":
                "Create a downsampled blur helper using BlurEffects.DEFAULT_DOWNSAMPLE_SCALE (0.25f).",
            "DownsampledBlur(float)":
                "Create a downsampled blur helper with a finite resolution scale factor in (0, 1]. "
                "Non-finite, <= 0 or > 1 values throw IllegalArgumentException.",
            "getScale": "Read the configured resolution scale factor in (0, 1].",
            "draw":
                "Draw a downsampled blurred rendering of source onto a hardware-accelerated recording destination canvas "
                "on API 31+; returns false and discards cached state when unsupported, non-hardware, zero-sized or zero-radius. "
                "Call at most once per instance per frame before RenderThread sync, and never call discard() or close() in "
                "the same draw pass after returning true. Rejects null canvas or source with NullPointerException and "
                "negative, NaN or infinite radiusPx with IllegalArgumentException.",
            "discard":
                "Discard the cached offscreen display list and blur effect so no persistent GPU memory is retained while idle. "
                "Call only when hidden, detached, destroyed or falling back—never in the same draw pass after draw() returns true.",
            "close":
                "Release cached offscreen display-list and blur resources when tearing down or hiding the blurred layer. "
                "Never call in the same draw pass after draw() returns true.",
        },
        stable=True,
    ),
    "PlaybackFocusConfig": Entry(
        MEDIA,
        "Configure deterministic single-winner autoplay focus thresholds, dwell timing, velocity gating, and hysteresis.",
        {
            "DEFAULT_MIN_VISIBLE_FRACTION": "Default minimum visible item area fraction required for eligibility (0.6f).",
            "DEFAULT_TARGET_FOCUS_FRACTION": "Default target focus line along the visible viewport (0.5f, center).",
            "DEFAULT_MAX_SCROLL_VELOCITY_PX_PER_SEC": "Default scroll speed ceiling in pixels per second before suppressing switches (1500f).",
            "DEFAULT_DWELL_MILLIS": "Default continuous dwell duration in milliseconds before committing a new winner (150).",
            "DEFAULT_HYSTERESIS_FRACTION": "Default normalized viewport-distance hysteresis advantage granted to the active item (0.15f).",
            "DEFAULT_PREFER_FOCUSED_ITEM": "Default preference for selecting the focused eligible item in non-touch mode such as Android TV D-pad navigation (true).",
            "defaults": "Return the default immutable PlaybackFocusConfig instance.",
            "getMinVisibleFraction": "Read the minimum visible area fraction in (0, 1] required for active playback eligibility.",
            "getTargetFocusFraction": "Read the target focus line fraction in [0, 1] along the visible viewport’s scroll axis.",
            "getMaxScrollVelocityPxPerSec": "Read the scroll speed threshold in pixels per second above which active switching is suppressed.",
            "getDwellMillis": "Read the nonnegative continuous dwell duration in milliseconds before committing a new winner.",
            "getHysteresisFraction": "Read the normalized hysteresis advantage in [0, 1] favoring the currently active item.",
            "isPreferFocusedItem": "Return whether a focused eligible item takes priority over viewport-center distance in non-touch mode.",
        },
        stable=False,
    ),
    "PlaybackFocusConfig.Builder": Entry(
        MEDIA, "Build an immutable PlaybackFocusConfig with validated visibility, velocity, dwell, and hysteresis bounds.",
        {
            "Builder()": "Start from PlaybackFocusConfig.defaults() settings.",
            "Builder(PlaybackFocusConfig)":
                "Copy settings from a non-null existing configuration. Passing null throws NullPointerException.",
            "minVisibleFraction":
                "Set the minimum visible area fraction in (0, 1]. Out-of-range or non-finite values throw IllegalArgumentException.",
            "targetFocusFraction":
                "Set the target focus line fraction in [0, 1] along the visible viewport. Out-of-range or non-finite values throw IllegalArgumentException.",
            "maxScrollVelocityPxPerSec":
                "Set the nonnegative finite maximum scroll speed in pixels per second before suppressing switches. "
                "Negative or non-finite values throw IllegalArgumentException.",
            "dwellMillis":
                "Set the nonnegative continuous dwell duration in milliseconds before committing a new winner. "
                "Negative values throw IllegalArgumentException.",
            "hysteresisFraction":
                "Set the normalized hysteresis advantage in [0, 1] favoring the active item. "
                "Out-of-range or non-finite values throw IllegalArgumentException.",
            "preferFocusedItem":
                "Configure whether a focused eligible item wins playback focus in non-touch mode (such as Android TV D-pad browsing) while still honoring dwell timing.",
            "build": "Return an immutable snapshot of the configured PlaybackFocusConfig.",
        },
        stable=False,
    ),
    "OnActivePlaybackItemListener": Entry(
        MEDIA, "Receive single-winner autoplay focus updates, pre-buffer lookahead hints, and fast-scroll suppression changes.",
        {
            "onActivePlaybackItemChanged":
                "Called on the main thread with activePosition and activeStableId (or INVALID_POSITION / INVALID_ROW_ID when paused), "
                "nextCandidatePosition and nextCandidateStableId ahead in the scroll direction, and scrollingTooFast flag.",
        },
        stable=False,
    ),
    "PlaybackEligibilityPredicate": Entry(
        MEDIA, "Filter which adapter items qualify for active playback focus and directional pre-buffering.",
        {
            "isEligibleForPlayback":
                "Return true when the item at adapter position with stableId (or INVALID_ROW_ID) qualifies for playback or pre-buffering.",
        },
        stable=False,
    ),
    "ActivePlaybackFocusController": Entry(
        MEDIA,
        "Manage a zero-allocation, single-winner autoplay focus and directional pre-buffer observation on an AbstractAdapterView.",
        {
            "getActivePosition": "Read the currently active playback adapter position, or INVALID_POSITION when paused or none qualifies.",
            "getActiveStableId": "Read the active item’s stable ID, or INVALID_ROW_ID when unavailable or paused.",
            "getNextCandidatePosition": "Read the adapter position of the next eligible pre-buffer item ahead in the scroll direction, or INVALID_POSITION.",
            "getNextCandidateStableId": "Read the next pre-buffer candidate’s stable ID, or INVALID_ROW_ID when unavailable.",
            "isScrollingTooFast": "Return true while live scroll speed exceeds PlaybackFocusConfig.getMaxScrollVelocityPxPerSec().",
            "evaluateNow": "Run an immediate synchronous focus evaluation pass on the main thread after external eligibility changes.",
            "close":
                "Stop observing the host view, cancel pending dwell timers and emit a final paused state if active. Safe to call repeatedly.",
        },
        stable=False,
    ),
    "PatternLayoutManager": Entry(
        BRIDGE, "Arrange AndroidX RecyclerView holders in repeating tile groups.",
        {
            **DIRECTION,
            **VIEWPORT,
            "PatternLayoutManager": "Supply orientation, nonnegative spacing in pixels, tile ratio and a list of repeating groups. The manager copies the definitions.",
            "setPatternChapterStarts": CHAPTERS,
            "setSectionLayoutLookup": "Select a layout for each immediate ConcatAdapter child.",
            "scrollToPosition": "Reveal an individual tile even when it lies deep inside a wide group.",
            "smoothScrollToPosition(int, ScrollCompletion)": "Return true when accepted. A successful arrival includes RecyclerView’s final deceleration.",
            "smoothScrollToPosition(RecyclerView, RecyclerView.State, int)": "RecyclerView calls this layout hook for an animated position request.",
            "supportsPredictiveItemAnimations":
                "Report whether the layout is settled in a non-section, non-pending state eligible for RecyclerView predictive item animations.",
        }, stable=True,
    ),
    "PatternSnapHelper": Entry(
        BRIDGE, "Snap a patterned RecyclerView to a group boundary.",
        {
            "PatternSnapHelper": None,
            "attachToRecyclerView": "Attach the helper to a patterned RecyclerView to settle at group starts.",
            "getScrollItemState": "Read the current, accepted target and settled group positions.",
            "calculateDistanceToFinalSnap": "Compute the remaining horizontal and vertical distances to the target group’s snap point.",
            "findSnapView": "Choose the visible target nearest the group snap line.",
            "findTargetSnapPosition": "Inspect the destination for a possible fling without starting it.",
        }, stable=True,
    ),
    "RecyclerParallaxView": Entry(
        BRIDGE, "Pair an AndroidX patterned foreground with a native Parchment background.",
        {
            "RecyclerParallaxView": None,
            "setPlanes": "Supply the native background first and RecyclerView foreground second. Keep the axes aligned. Null removes a plane.",
            **MODE,
            "setHardwareBackgroundPlaneEnabled":
                "Enable or disable the opt-in API 34+ hardware composer (DPU) background parallax plane on the UI thread. "
                "Disabled by default; falls back transparently to Canvas rendering below API 34 or when ineligible, "
                "and throws IllegalStateException off the UI thread.",
            "isHardwareBackgroundPlaneEnabled":
                "Return on the UI thread whether the opt-in hardware composer background parallax plane has been requested. "
                "Defaults to false and throws IllegalStateException off the UI thread.",
            "isHardwareBackgroundPlaneActive":
                "Return on the UI thread whether a hardware background buffer is actively composited behind the foreground plane, "
                "or false when disabled, unsupported, cold-starting or fallen back to Canvas. "
                "Throws IllegalStateException off the UI thread.",
        }, stable=True,
    ),
    "RecyclerTileExposure": Entry(
        BRIDGE, "Observe the visible fraction and dwell time of attached RecyclerView tiles.",
        {"observe": OBSERVE},
        stable=True,
    ),
    "RecyclerUpcomingMedia": Entry(
        BRIDGE, "Forecast media for upcoming stable items in a patterned RecyclerView.",
        {"observe": FORECAST},
        stable=True,
    ),
    "AndroidXNestedFling": Entry(
        BRIDGE, "Connect a native Parchment collection to an AndroidX nested scrolling parent.",
        {"install": "Let the parent consume distance before and after each user fling frame. Use setNestedFlingConnection(null) to disconnect."},
        stable=True,
        next_contracts={
            "install":
                "Connect fling frames and touch drags to an AndroidX nested scrolling parent. An explicit touch connection "
                "takes precedence for drags. Use setNestedFlingConnection(null) to disconnect this bridge.",
        },
    ),
    "PooledRowLayout": Entry(
        BRIDGE, "Host pooling-aware content such as a ComposeView in a recyclable row.",
        {
            "PooledRowLayout": None,
            "onRowReleased": "Dispatch AndroidX release to the remaining pooled descendants when Parchment releases this row.",
        }, stable=True,
    ),
    "AdpfWorkloadHintSink": Entry(
        ADPF,
        "Forward Parchment workload-increase hints to Android 16 (API 36)+ ADPF via the optional parchment-adpf companion.",
        {
            "RESULT_OK": "Native hint was accepted by the ADPF HAL (0).",
            "RESULT_UNAVAILABLE": "Native ADPF workload-increase symbols are unavailable on this runtime or device (−1).",
            "RESULT_INVALID_HANDLE": "Native ADPF session handle was invalid or already closed (−2).",
            "RESULT_RATE_LIMITED": "ADPF HAL rate-limited the workload hint (EBUSY, −3).",
            "RESULT_NOT_SUPPORTED": "Device Power HAL does not support workload-increase hints (ENOTSUP, −4).",
            "RESULT_PIPE": "IPC communication with the Power HAL failed (EPIPE, −5).",
            "RESULT_INVALID_ARG": "Hint request carried an invalid argument (EINVAL, −6).",
            "RESULT_UNKNOWN": "Unrecognized error status returned by the native ADPF call (−7).",
            "isAvailable":
                "Return true on Android 16 (API 36) and newer when native ADPF workload-increase symbols resolve cleanly. "
                "Returns false immediately below API 36 without loading libparchment_adpf.so.",
            "create":
                "Call on the UI thread to create an active ADPF performance-hint session bound to the calling thread "
                "(with initial target work duration 0), or a safe inactive no-op sink when unavailable. Never throws.",
            "isActive":
                "Return true while this sink holds an open native ADPF session and close() has not been called.",
            "notifyWorkloadIncrease":
                "Forward a workload-increase hint to the open native ADPF session and update dispatch counters and last result code. "
                "Rejects a null reason with NullPointerException; becomes a no-op when inactive, closed or both cpu and gpu are false.",
            "notifyGpuWorkloadIncrease":
                "Forward a GPU workload-increase burst hint to the open native ADPF session, validating nonnegative durationNanos "
                "(not forwarded to Android 16’s native call). Negative durationNanos throws IllegalArgumentException.",
            "getDispatchedHintCount":
                "Read the total number of workload-increase hints forwarded to the native ADPF session.",
            "getAcceptedHintCount":
                "Read the number of dispatched hints accepted with RESULT_OK.",
            "getGpuDispatchedHintCount":
                "Read the number of dispatched hints carrying gpu = true.",
            "getGpuAcceptedHintCount":
                "Read the number of dispatched GPU hints accepted with RESULT_OK.",
            "getRateLimitedHintCount":
                "Read the number of dispatched hints rejected due to HAL rate limiting (RESULT_RATE_LIMITED).",
            "getLastResultCode":
                "Read the native RESULT_* status code from the most recent dispatched hint, "
                "or RESULT_UNAVAILABLE before any hint is dispatched.",
            "close":
                "Close the underlying native ADPF performance-hint session if active. "
                "Subsequent close() and notifyWorkloadIncrease() calls are safe no-ops.",
        },
        stable=True,
        next_contracts={
            "RESULT_RATE_LIMITED": "The Power HAL rate-limited the hint (EBUSY, −3). The sink skips requests for 50 ms.",
            "RESULT_NOT_SUPPORTED":
                "The Power HAL rejected a hint as unsupported (ENOTSUP, −4). A rejected GPU hint switches the session to CPU-only. "
                "An unsupported CPU-only hint closes it.",
            "RESULT_PIPE": "Communication with the Power HAL failed (EPIPE, −5). The sink closes the session.",
            "RESULT_PERMISSION_DENIED":
                "The Power HAL denied the hint (EPERM, −8). The session stays active for later requests.",
            "isActive": "Return true while the native session is open, including when only CPU hints remain available.",
        },
    ),
}

# Classic views read ancestor styleables in Java via Attributes/AbstractAdapterView in addition to
# attrs.xml reuse (spatial views MasonryGridView, JustifiedGridView, MaskedCarouselView skip
# cell-order attributes and only consume attributes explicitly listed in their own styleable).
INHERITED_STYLEABLES = {
    "ListView": ("AbstractAdapterView",),
    "GridView": ("AbstractAdapterView", "ListView"),
    "GridPatternView": ("AbstractAdapterView", "ListView"),
}

XML_CONTRACTS = {
    "orientation": "Choose the scroll axis. A vertical grid uses columns and a horizontal grid uses rows.",
    "cellSpacing": "Set the gap between cells. Use Android padding for the outside edges.",
    "isCircularScroll": "Wrap from the last item to the first on a collection that supports circular motion.",
    "snapToPosition": "Settle on a cell after dragging or flinging.",
    "selectOnSnap": "Notify the item selection listener when a snap completes.",
    "isViewPager": "Advance one page per gesture.",
    "viewPagerInterval": "Set the page step in cells. Omitted, zero and negative values use a viewport of whole cells.",
    "snapPosition": "Choose the line at which the cell settles. onScreen keeps the target visible.",
    "selectWhileScrolling": "Follow the nearest item while moving with start, center or end snapping.",
    "scrollWithinContent": "Keep the first and last cells within the viewport edges when snapping.",
    "divider": "Draw a divider between items. A color needs an explicit size to be visible.",
    "dividerSize": "Set thickness along the scroll axis. Otherwise the drawable’s intrinsic size applies.",
    "numberOfViewsPerCell": "Set the number of columns in a vertical grid or rows in a horizontal grid.",
    "gravity": "Position shorter items inside a wrapping cell. Combine horizontal and vertical flags with |.",
    "ratio": "Set the aspect ratio of one pattern cell. Define the tile groups separately in code.",
    "useLogicalDirection": "Follow Android’s resolved layout direction for horizontal content.",
    "reverseLayout": "Place increasing adapter positions toward the top or left.",
    "stackFromEnd": "Open at the final band and align short content to the end.",
    "alignCircularItems": "Use the snap line in a circular collection. Disabled by default.",
    "minLaneSize": "Set a positive minimum lane dimension. This overrides the fixed lane count.",
    "targetRowHeight": "Set a preferred photo row height. The final size depends on the image aspect ratios.",
    "carouselPreset": "Choose the card arrangement for a masked carousel.",
    "preferredCardWidth": "Set the preferred width of a multi-browse card.",
    "cardCornerRadius": "Set the rounded card corner radius for a masked carousel. Defaults to 0 (rectangular clipping).",
    "indicatorStyle":
        "Choose the CarouselIndicatorView geometry: worm, expandingPill, scrollingDots, or segmentedBar.",
    "indicatorActiveColor": "Set the ARGB fill color for the active indicator dot, pill, or progress bar.",
    "indicatorInactiveColor": "Set the ARGB fill color for inactive indicator dots or bar tracks.",
    "indicatorDotSize": "Set the positive base dot diameter or bar height for CarouselIndicatorView.",
    "indicatorDotSpacing": "Set the nonnegative gap between neighboring dots or segments in CarouselIndicatorView.",
    "indicatorPillWidthMultiplier":
        "Set the width multiplier applied to the expanded active pill in EXPANDING_PILL style.",
    "indicatorMaxVisibleDots":
        "Set the bounded sliding-window dot count (5..9) used in SCROLLING_DOTS style.",
    "indicatorCircular": "Enable circular wraparound indicator interpolation for looping carousels.",
}

NEXT_XML_CONTRACTS = {
    "carouselPreset":
        "Choose the card arrangement for a masked carousel: hero, multiBrowse, centeredHero, uncontained, or fullScreen.",
    "preferredCardWidth": "Set the preferred main-axis card extent for a multi-browse or uncontained carousel.",
}
