# Drawing a collection

[Architecture](../ARCHITECTURE.md) · [Frame pipeline](frames.md) · [Paired scenes](parallax.md)

[`CollectionMotionAndDrawHost`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionMotionAndDrawHost.java) owns `dispatchDraw` and `drawChild` behavior. For a
passive collection it saves and clips the canvas to the scene. It draws section
backgrounds, delegates child drawing to the framework, paints dividers, adds
section overlays and then draws extension overlays such as drop targets.
An active collection finishes with its edge effects.

## Moving pixels

Layout commits integer pixels. On eligible layouts the renderer combines the
fractional animation residual (within half a pixel) with any [drag prediction](input.md#prediction-and-feedback).
A temporary canvas translation moves children and dividers together. It leaves
the padded clip fixed and preserves the child's own translation properties.
A stationary pinned heading stays put. A heading being pushed out follows its
visual delta, including the matching cutout in the section overlay.

A nonzero fractional offset may expose one extra pixel at an edge. Prediction
can expose more. The window admits enough extra content for that draw, then
removes the extra margin at rest. The masked carousel instead computes individual
card masks from its scroll position.

## Transforms and hit testing

[`ChildTransformArbiter`](../../library/src/main/java/mobi/parchment/widget/adapterview/ChildTransformArbiter.java) tracks translation, scale, elevation and alpha claims for
base motion, transitions, gestures and the card deck. Controllers reuse leases.
Removing a transition releases its own claims without cancelling a drag. A plain
list with no writer or lease skips the per-child bookkeeping.

[`SpatialMotionHost`](../../library/src/main/java/mobi/parchment/widget/adapterview/SpatialMotionHost.java) evaluates an installed policy into a reusable [`MotionTransform3D`](../../library/src/main/java/mobi/parchment/widget/adapterview/MotionTransform3D.java)
and primitive buffers. The policy can set pivot, perspective, logical depth,
dimming, highlights and visibility. Pinned headings and interactively controlled
rows require separate handling. Reduced motion returns affected poses to identity.

The host sorts a child-index permutation when needed. A visible focused card can
rise above its peers while the pinned heading stays frontmost. Drawing and
[`CollectionMotionHitTestRouter`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionMotionHitTestRouter.java) use the same order. [`ViewHitTest`](../../library/src/main/java/mobi/parchment/widget/adapterview/ViewHitTest.java) acquires it
once per query and maps the hit through each child's inverse transform. Culled
and parked items stay out of hit tests as well as paint. See [`ChildTransformArbiterTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/ChildTransformArbiterTest.java),
[`ChildTouchHitTest`](../../library/src/test/input/java/mobi/parchment/widget/adapterview/ChildTouchHitTest.java) and [`ViewSpatial3DHardeningInstrumentedTest`](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/ViewSpatial3DHardeningInstrumentedTest.java).

## Card masks and shading

[`CarouselWindow`](../../library/src/main/java/mobi/parchment/widget/adapterview/CarouselWindow.java) can use an API 33+ runtime shader on an eligible hardware path.
Automatic mode prefers outlines on TVs, low-memory devices and above nominal
thermal load. The host can explicitly enable or disable shader masking.
Hardware support and shader availability still determine which path is active.

A carousel window, or an API 24+ child with a usable rectangular or rounded
outline and `clipToOutline`, gives the renderer known bounds for shading. It
can paint the dim and specular overlays directly with `SRC_OVER`. Otherwise it
can use a bounded `saveLayer` and `SRC_ATOP` to preserve transparent areas.
Severe thermal load suppresses the specular pass. [Compose shading](compose.md#motion-and-interaction)
uses a supplied clip shape for a similar optimization.

[`BlurEffects`](../../library/src/main/java/mobi/parchment/widget/adapterview/BlurEffects.java) provides an API 31+ downsampled blur for decorative content.
See [`MaskedCarouselAgslTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/MaskedCarouselAgslTest.java) and [`SpatialMotion3DAndCardDeckTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/SpatialMotion3DAndCardDeckTest.java).

## Sections and dividers

[`SectionDecorations`](../../library/src/main/java/mobi/parchment/widget/adapterview/gridpatternview/SectionDecorations.java) records visible clipped ranges on commit and builds
`SectionDrawBounds` lazily for background and overlay consumers. To exclude a
pinned heading it can use `clipOutRect` on API 26+ or a difference clip on
API 21–25 for rectangle-preserving transforms. A rotated heading or unavailable
rectangle operation uses a path. See the [section example](../USAGE.md#give-a-chapter-a-header-footer-and-background)
and [`PinnedHeadingZAndDecorationsFastPathTest`](../../library/src/test/java/mobi/parchment/widget/adapterview/gridpatternview/PinnedHeadingZAndDecorationsFastPathTest.java).

[`CellDivider`](../../library/src/main/java/mobi/parchment/widget/adapterview/CellDivider.java) works on item edges in the current and next drawn cell. Spacing
belongs to layout. Divider thickness comes from the explicit size or drawable.
For each trailing edge, draw only the perpendicular run shared with an unobstructed
neighbor. This handles mixed spans, T-junctions, gravity and the circular seam.

- A zero-width gap can still have a divider. If the items overlap on both axes
  there is no gap to divide. An intervening tile blocks a segment across a hole.
- Lines stop at item edges, leaving crossings of two empty gaps unpainted. A
  divider can remain visible while its owner's trailing gap is still onscreen.
- Center the divider on `gapStart + (gapEnd - gapStart) / 2`. Adding the two
  endpoints before dividing rounds differently when the gap crosses zero.
- With clipping to padding and a visual offset larger than half a pixel, clip
  along the scroll axis while preserving cross-axis overhang.

[`DividerGeometry`](../../library/src/main/java/mobi/parchment/widget/adapterview/DividerGeometry.java) sweeps sorted band events with an array-backed AVL tree for
positive, non-overlapping rectangles. Degenerate or overlapping inputs fall
back to scalar `CellEdges` checks. The sweep reuses its primitive arrays and
segment buffers. Pattern layouts with nonnegative spacing cache up to eight
adjacent group pairs by geometry, occupancy and distance between starts.
See [`DividerGeometryTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/DividerGeometryTest.java), [`CellDividerGroupTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/CellDividerGroupTest.java) and [`CellDividerPaintTest`](../../library/src/test/parallax/java/mobi/parchment/widget/adapterview/CellDividerPaintTest.java).

## Fling layers

[`FlingLayerCache`](../../library/src/main/java/mobi/parchment/widget/adapterview/FlingLayerCache.java) is opt-in on API 29+. It records eligible static children into
`RenderNode` display lists on a hardware recording canvas during a fling.
The entry and exit thresholds are 600 and 250 dp/s. The cache holds at most
24 layers, each limited to 4,096 px per dimension and 2,048² pixels in area.

Pinned headings, carousel windows, editors, surfaces, WebViews, animated,
transformed and transient children can bypass the cache. The cache can detect
blur attached through Parchment. Keep it disabled for effects applied directly
to a row root when the cache cannot inspect those effects.

The offset observer brackets child movement so genuine invalidations still
discard dirty records. If a record was drawn earlier in the pass, disposal
waits until the pass ends. Repeated invalidation suppresses the row for that
fling. Touch, lost visibility, changed data, detach, reduced motion and severe
heat can all end caching. See [`FlingLayerCacheTest`](../../library/src/test/motion/java/mobi/parchment/widget/adapterview/FlingLayerCacheTest.java) and [`DisplayListTeardownAndHygieneTest`](../../library/src/test/observers/java/mobi/parchment/widget/adapterview/DisplayListTeardownAndHygieneTest.java).
