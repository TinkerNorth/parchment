"""Supported entry points and short contracts for the website's curated Java reference.

A selector matches a field, a method family or one overload by short parameter types.
Protected hooks require the full signature. None shows a declaration without a separate explanation.
"""
from dataclasses import dataclass
from typing import Dict, Optional


@dataclass(frozen=True)
class Entry:
    group: str
    blurb: str
    contracts: Dict[str, Optional[str]]
    stable: bool = False
    next_blurb: str = ""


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
            "isMultiSelectEnabled": "Check whether the host maintains an independent set of checked IDs.",
            "setSelection": "Set the primary adapter position. Use scrolling APIs to move independently of selection.",
            "setEdgeEffectFactory": "Customize feedback at finite edges. Pass null to restore the platform effect.",
            "setFlingFriction":
                "Set a positive finite friction coefficient for subsequent user flings. "
                "The default is Android’s ViewConfiguration.getScrollFriction(). "
                "Zero, negative, NaN and infinite values throw IllegalArgumentException.",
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
            "setItemAnimationsEnabled": "Animate visible rows after granular adapter changes. Animations are off by default.",
            "setOnScrollListener": "Replace the primary listener for motion and displacement.",
            "addOnScrollListener": "Subscribe without replacing the primary listener. Duplicate registration of the same listener delivers each event once.",
            "removeOnScrollListener": "Remove the additional registration. A primary registration remains active.",
            "setOnItemSelectedListener": None,
            "setOnItemLongClickListener": None,
        }, stable=True,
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
            "getPreferredCardWidth": "Read the preferred multi-browse card width in pixels. The default is 180dp.",
            "setPreferredCardWidth":
                "Set a positive width in pixels to determine how many large multi-browse cards fit. "
                "Values <= 0 throw IllegalArgumentException.",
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
        }, stable=True,
    ),
    "MaskedCarouselView.Preset": Entry(
        LAYOUT, "Choose a single hero card or a wider multi-card arrangement.",
        {"HERO": "Emphasize one card with a clipped preview beside it.",
         "MULTI_BROWSE": "Fit several large cards across wider viewports."},
        stable=True,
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
            "ShelfStateStore": "Keep one store for the screen and share it across the screen’s shelves.",
            "bind(long, AbstractAdapterView<A, ?>, A)":
                "Supply a stable shelf key, its collection and inner adapter when binding the outer row.",
            "bind(long, AbstractAdapterView<A, ?>, A, boolean)":
                "Supply a stable shelf key, collection, inner adapter and whether to preserve compatible detached scrap views "
                "across distinct adapters with matching view type counts.",
            "saveState": "Include the returned Bundle in the screen’s saved instance state.",
            "restoreState": "Restore saved history for the screen, including any shelves already bound.",
            "forget": "Discard the saved state for a shelf key.",
        }, stable=True,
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
        }, stable=True,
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
        stable=False,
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
        stable=False,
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
        stable=False,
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
            "SnapAlignment(double, double)":
                "Pass the padded viewport fraction first and the cell fraction second, each in [0, 1]. "
                "NaN, infinity and out-of-range values throw IllegalArgumentException.",
            "SnapAlignment(double, double, int)":
                "Add a signed pixel offset after alignment. Positive offsets move down or right, or left in horizontal logical RTL. "
                "Fractions outside [0, 1], NaN and infinity throw IllegalArgumentException.",
        }, stable=True,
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
        stable=False,
    ),
    "WorkloadHintSink.Reason": Entry(
        MOTION,
        "Identify the scroll lifecycle transition that triggered a transient workload-increase hint.",
        {
            "TOUCH_DOWN": "User touched down on an idle collection after sufficient idle dwell.",
            "FLING_START": "User launched a fast fling meeting or exceeding the burst velocity threshold.",
            "PROGRAMMATIC_JUMP": "Application initiated a programmatic scroll, jump or selection seek.",
        },
        stable=False,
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
        stable=False,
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
        stable=False,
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
        stable=False,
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
        stable=False,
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
        stable=False,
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
        stable=False,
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
        stable=False,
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
            "getDispatchedHintCount":
                "Read the total number of workload-increase hints forwarded to the native ADPF session.",
            "getAcceptedHintCount":
                "Read the number of dispatched hints accepted with RESULT_OK.",
            "getRateLimitedHintCount":
                "Read the number of dispatched hints rejected due to HAL rate limiting (RESULT_RATE_LIMITED).",
            "getLastResultCode":
                "Read the native RESULT_* status code from the most recent dispatched hint, "
                "or RESULT_UNAVAILABLE before any hint is dispatched.",
            "close":
                "Close the underlying native ADPF performance-hint session if active. "
                "Subsequent close() and notifyWorkloadIncrease() calls are safe no-ops.",
        },
        stable=False,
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
}
