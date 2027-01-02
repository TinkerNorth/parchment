# Cell geometry

[Architecture](../ARCHITECTURE.md) · [Measurement](frames.md) · [Snapping](scrolling.md)

A position identifies an adapter item. A cell groups items that advance together
along the scroll axis. A child is the View currently bound to an item. A list
cell contains one item. A pattern group can have many items with only some
of their Views attached.

## Lists and regular grids

[`ListLayoutManager`](../../library/src/main/java/mobi/parchment/widget/adapterview/listview/ListLayoutManager.java) uses a View as the cell. Without extent information it measures
rows as they enter the window. A fixed extent lets the manager calculate
distant offsets directly.
With an `ItemExtentProvider`, [`ItemExtentIndex`](../../library/src/main/java/mobi/parchment/widget/adapterview/listview/ItemExtentIndex.java) can read cumulative steps or build
an index from per-item steps. A step includes spacing. `ExtentSumEngine` stores
runs of equal steps and supports edits. Measured discrepancies can be recorded as
sparse corrections. The index depends on provider generation, specs, dimensions,
padding, direction, configuration and spacing.

[`GridLayoutManager`](../../library/src/main/java/mobi/parchment/widget/adapterview/gridview/GridLayoutManager.java) groups items across the breadth. The largest item sets the band
size and `parchment_gravity` positions shorter items within it. Fixed and adaptive
lane sizing, a span lookup and a partially filled last band all affect the mapping
between positions and bands. When lane count changes, a [reflow](recycling.md#layout-reuse)
keeps an item edge as the anchor while it regroups the children.

For a separating vertical hinge in a vertical grid, `GridLayoutManager` splits
lanes between usable panes using [`FoldHingeBounds`](../../library/src/main/java/mobi/parchment/widget/foldable/FoldHingeBounds.java) and [`GridSpanEngine`](../../library/src/main/java/mobi/parchment/engine/GridSpanEngine.java).
Single-lane tiles use their pane. [`HingeSpanPolicy`](../../library/src/main/java/mobi/parchment/widget/foldable/HingeSpanPolicy.java) can confine a banner to one
pane or explicitly allow a span across both.

See [`IndexedListLayoutManagerTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/IndexedListLayoutManagerTest.java), [`SpanGridLayoutManagerTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/SpanGridLayoutManagerTest.java) and [`WrappedHingeGridTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/WrappedHingeGridTest.java).

## Pattern admission

[`GridPatternLayoutManager`](../../library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/GridPatternLayoutManager.java) cycles through a list of definitions. A two-item group
followed by a three-item group gives two cells per five adapter positions. The
manager indexes cumulative item counts within a repetition. With no admitted
definitions it uses one 1×1 item per group. Clearing a drawn pattern retains the
first drawn adapter position and rebuilds the window with fallback geometry.

[`GridPatternGroupDefinition`](../../library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/GridPatternGroupDefinition.java) takes a snapshot of the input list. On admission the
manager copies item coordinates and spans into plain definitions in its own
orientation. A getter can mutate the caller's list during the copy. Taking the list
snapshot first keeps the iteration stable. Later changes to the original definition
take effect only when it is submitted again.

Null items, negative origins, spans below one and integer-overflowing extents are
skipped. Null and empty groups are ignored. Every admitted group consumes adapter
positions, which lets a circular fill terminate even with no spacing.
See [`GridPatternLayoutManagerAdmissionTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/GridPatternLayoutManagerAdmissionTest.java) and [`GridPatternLayoutManagerEmptyGroupTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/GridPatternLayoutManagerEmptyGroupTest.java).

## Pattern windows

The cell extends from the stored group origin to the farthest occupied tile edge.
This includes a blank leading band. The last group can end early if some items are
missing. The group start already includes scroll-axis padding. Adding it again at
tile placement would move the tiles away from their snap bounds.

The definition resolves unit size from available breadth, spacing and
`parchment_ratio`. When fewer than one pixel per unit would fit, proportional
coordinates round leading edges down and trailing edges up. The scroll unit is at
least one pixel and coordinates stay inside Android's measurable range.

Repeated groups share geometry until a sizing input changes. [`PatternTileSynchronizer`](../../library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/PatternTileSynchronizer.java)
reconciles tiles when the visible set changes. A group can intersect the viewport
with no tile visible. Its bounds still govern movement, snap and [projection](parallax.md).
Focus, selection and transformed pixels can keep a tile attached outside its ordinary
intersection. See [`PatternViewportContractTest`](../../library/src/test/java/mobi/parchment/widget/adapterview/gridpatternview/PatternViewportContractTest.java).

## Sections

[`PatternChapterIndex`](../../library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/PatternChapterIndex.java) locates the first position, group and pixel start of each
occupied section. Empty sections contribute no spacing. Headers and footers have
dedicated bands. A section's occupied end excludes the inter-section gap, so it can
push a pinned heading out with the last body tiles.

Pinning moves the original child and keeps its adapter identity and heading semantics.
In a loop the current occurrence maps to the corresponding position in one cycle.
[Drawing](drawing.md#sections-and-dividers) keeps the pinned child above the body
and excludes it from section overlays. See [mixed layouts](../USAGE.md#different-layouts-in-one-collection),
[pinned headings](../USAGE.md#pin-a-section-heading) and [`StickyPatternLayoutTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/StickyPatternLayoutTest.java).

## Photo layouts

[`SpatialLayoutManager`](../../library/src/main/java/mobi/parchment/widget/adapterview/SpatialLayoutManager.java) extends `ListLayoutManager` for the published hierarchy.
It selects spatial placement and disables the ordinary linear extent index.
Both photo layouts use finite vertical windows. The adapter supplies aspect ratios
separately from binding. Looking up a distant item may read earlier ratios without
creating earlier Views.

- [Masonry](../USAGE.md#masonry-photo-grids) places an item in the shortest column. A tall item can remain visible
  after several later positions have left the window.
- [Justified layout](../USAGE.md#justified-photo-rows) fits consecutive photos to a common row height. A change in
  the next row can affect a previous break, so invalidation must allow for lookahead.

[`SpatialIndexEngine`](../../library/src/main/java/mobi/parchment/engine/SpatialIndexEngine.java) returns primitive slots for the intersecting items.
The native Views and Compose grid controller both consume that geometry.
See [`MasonryIndexTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/MasonryIndexTest.java) and [`JustifiedIndexTest`](../../library/src/test/layout/java/mobi/parchment/widget/adapterview/JustifiedIndexTest.java).

## Masked cards

[`MaskedCarouselLayout`](../../library/src/main/java/mobi/parchment/widget/adapterview/MaskedCarouselLayout.java) measures a full card. [`CarouselWindow`](../../library/src/main/java/mobi/parchment/widget/adapterview/CarouselWindow.java) restricts the
exposed region as the card approaches or leaves a focal slot. The preset, preferred
width, orientation and finite or circular mode determine the slot geometry.
`CarouselMaskAware` and the host mask listener receive changes to exposure and
focal fraction. The window can shift the inner crop independently of the mask.

`HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED` and `FULL_SCREEN` share
the same geometry engine. Focus can open a preview at a reachable focal offset.
[Drawing](drawing.md#card-masks-and-shading) selects the clipping implementation.

[`CarouselAutoPlayController`](../../library/src/main/java/mobi/parchment/widget/adapterview/CarouselAutoPlayController.java) delegates dwell and loop policy to `AutoPlayStateMachine`.
It can wrap, reverse or stop. Touch, visibility, attachment, motion settings and
accessibility affect advancement. [`FocalItemResolver`](../../library/src/main/java/mobi/parchment/widget/adapterview/FocalItemResolver.java) supplies the current stop
for autoplay, page state for [`CarouselIndicatorView`](../../library/src/main/java/mobi/parchment/widget/adapterview/CarouselIndicatorView.java) and centering offsets for
the card deck. See [carousel setup](../USAGE.md#masked-photo-carousels) and [`M3CarouselAutoPlayIndicatorTest`](../../library/src/test/observers/java/mobi/parchment/widget/adapterview/M3CarouselAutoPlayIndicatorTest.java).
