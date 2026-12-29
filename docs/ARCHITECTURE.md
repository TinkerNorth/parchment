# Architecture

A map of the collection views, the paired parallax host and their layout engines.

## Pipeline

```
Adapter (any android.widget.Adapter)
        │
        ▼
  AdapterViewManager        recycled-view pool keyed by getItemViewType()
        │  getView(position) / recycle(view)
        ▼
  LayoutManager<Cell>       owns the visible cells, offset, snap, circular wrap
   ├── ListLayoutManager        Cell = View
   ├── GridLayoutManager        Cell = Group (a wrapping row or column)
   ├── GridPatternLayoutManager Cell = GridPatternGroup (one repeat of the pattern)
   ├── MasonryLayoutManager     Cell = View (one item in the shortest column)
   ├── MaskedCarouselLayout     Cell = View (one card with a moving mask)
   └── JustifiedLayoutManager   Cell = View (one photo in a justified row)
        │  add/remove views, position them
        ▼
  AbstractAdapterView       the ViewGroup: onMeasure/onLayout, touch, ARR, thermal, saved state
        ▲
        │  nanosecond VSYNC frames, integer displacement + sub-pixel residual
  ChildTouchGestureListener → AdapterAnimator → ScrollAnimator (ScrollPhysics) + VsyncFrameScheduler
```

`MaskedCarouselLayout` specializes the list layout for a horizontal or vertical strip (finite or circular). Its preset and preferred card width determine the visible part of each measured card. [Carousel setup](USAGE.md#masked-photo-carousels)

The optional `PatternLayoutManager` belongs to a separate AndroidX pipeline. RecyclerView supplies the adapter, view holders, recycler, updates and item animator. The bridge lays out finite pattern groups and exposes their geometry to `PatternSnapHelper`. [Bridge setup and limits](../recyclerview/README.md)

On the built-in patterned layout, a logical group can touch the viewport while none of its tiles do. The group supplies the bounds for snap, clamp, focus navigation and divider geometry. The layout binds intersecting tiles and retains the Views that own focus, selection or visible transformed pixels. Disappearing Views finish their Android animation before recycling can reuse them. A large displacement can locate a group by pixel offset across the repeating definitions. Variable-size list rows follow their measured layout unless the adapter supplies a fixed extent. Regular Android measure, layout and draw passes continue during settling.

In a masonry gallery, a tall photo can remain on screen while several later photos enter and leave the next column. The manager asks the placement index which positions intersect the padded viewport. The adapter supplies width-to-height ratios independently of binding, so finding the bounds of a distant photo can read earlier ratios without creating earlier views. [Masonry photo grids](USAGE.md#masonry-photo-grids)

The justified layout builds rows from consecutive aspect ratios and the available width. Deciding where to end a row can require the first photo of the next row. An edit to that photo can therefore change the previous row. Both photo galleries share view recycling and viewport placement. [Justified photo rows](USAGE.md#justified-photo-rows)

For section-specific patterns, the index records the first adapter position, logical group and pixel start for each occupied section. It can find a distant item from those boundaries and the section’s repeating groups. An unfinished group uses the extent of its occupied tiles. Empty sections contribute neither groups nor spacing. [Section layouts](USAGE.md#different-layouts-in-one-collection)

## Paired parallax layouts

`ParallaxView` is a frame with two collection children. It measures its foreground first so a decorative adapter cannot enlarge a wrapping host. The foreground keeps ownership of input, recycling, selection, saved scroll state and the existing animator. Once the foreground commits its actual position, the parent projects the background in that same traversal. After an ordinary parent layout it waits until both children have their final bounds. An idle adapter notification also requests a new projection.

The geometry unit is the cell that each layout manager already uses for snap and paging. That means one list item, one regular grid band or one patterned group, including a group with an empty visible band. Each side supplies its own viewport, spacing, extent and optional exact start-to-start distances through `SceneGeometry`, which persists its verified pixel-index state across steady scroll frames until dimensions, individual padding edges, layout direction, spacing, adapter generation, hint generation, pending layout state, or index/configuration liveness change. Unequal sizes and different groupings can therefore share the same projection. The default lookup stays local. An application can explicitly allow traversal when it needs the distance across an unindexed chapter.

`ParallaxProjection` takes the foreground anchor, its start relative to the padded viewport, and (for active native `ParallaxView` foregrounds moving in continuous mode) its logical sub-pixel residual, finds the surrounding registered poses and computes where the matched background cell belongs along with its `double`-precision sub-pixel residual (`[-0.5, +0.5]`, preserved without catastrophic cancellation even across large sparse spans). For native `ParallaxView` foregrounds, `ParallaxStage` forwards the background's physical sub-pixel residual to the passive plane's `drawChild()` canvas translation while keeping `clipPassiveScene()` and `clipToPadding` in untranslated space (snapping cleanly to `0f` and collapsing ARR at rest), reports scaled background nanosecond velocities (using shortest signed shift across circular `Seam.WRAP` boundaries) to the passive plane's `FrameRateController`, and degrades to reduced-motion snap cuts when motion is disabled or `ThermalGovernor` enters `SEVERE`; `RecyclerParallaxView` keeps integer committed `PatternLayoutManager` poses without foreground sub-pixel or passive ARR velocity forwarding. `PassiveWindow` expands admission by 1 px strictly on the revealed edge during non-zero sub-pixel frames and shrinks back at `0f`. `ParallaxStage` reuses its working storage on each frame. Interior landmarks let a tall foreground scene pan a tall background or hold a short one in place. A stable-key scene map resolves once per plane generation. The host detects generation changes during binding and retries with fresh geometry. Reversing, jumping and restoring resolve from the committed position using the same rules.

`PassiveWindow` determines which background cells intersect the paint clip. The background manager reconciles retained and incoming cells in `O(K)` using reusable scratch buffers, reuses exiting passive views in the same pass via temporary `detachViewFromParent()` / `attachViewToParent()` to preserve HWUI DisplayLists (finalizing any unused leftovers safely before returning), and skips redundant parent `invalidate()` calls on API 23+ continuous pure child-offset frames when no clip change, child/order change, divider, or visible section decoration requires a host redraw. When a native foreground is paired with an opted-in passive background (`setItemPrefetchEnabled(true)` or active `observeWorkingRange()` subscribers) under non-reduced motion and non-`SEVERE` thermal load, `ParallaxStage` projects upcoming foreground cells across a short horizon plus any active fling landing cell through the read-only `ParallaxProjection.peekTargetScene()` helper into reusable primitive buffers, dispatches passive working-range snapshots, distinguishes imminent approaching scenes from deeper speculative scenes against the background's remaining bound-cache capacity, and schedules the background on `AdjacentPrefetch` (`ReadyHosts`) to pre-prepare upcoming scenes through `S0`–`S3` into `mBound` (preserving bound entries across passive `measureScene()` extent probes, protecting active passive prefetch victims from eviction, and retaining scenes across outgoing recycling so handoff hits `mBound` with zero creates or binds); when background prefetch is off (default), reduced motion is active, or thermal load is `SEVERE`, zero speculative background work runs. One-scene presentation limits admission to the active cell, including its visible member tiles. Stage fill shows through gaps. A background has no separate gesture, focus or accessibility targets. Reduced motion keeps the chosen scene aligned and switches at the same handoff. The executable pixel fixtures cover all nine ordered pairings and the five-scene unequal-size example. [Consumer guide](USAGE.md#paired-parallax) · [Instrumented tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/PairedLayoutInstrumentedTest.java)

The optional RecyclerView artifact uses the same projector and native background recycler. `RecyclerParallaxView` reads exact group starts and signed offsets from its finite `PatternLayoutManager` after committed layout. A window pre-draw listener observes independent adapter, alignment and viewport changes while idle. The stage withdraws a stale projection during pending updates, catches source replacement across application callbacks and detaches its listeners with the foreground. Holder binding and touch dispatch stay in RecyclerView. [AndroidX foreground](USAGE.md#androidx-foreground)

Both `ParallaxView` and `RecyclerParallaxView` support opt-in Android 14 (API 34)+ Hardware Composer (HWC) background plane offloading through `ParallaxStage` (`setHardwareBackgroundPlaneEnabled(boolean)`, `isHardwareBackgroundPlaneEnabled()`, and `isHardwareBackgroundPlaneActive()`, disabled by default). When enabled on API 34+ while attached, `ParallaxStage` attaches an internal opt-in `SurfaceView` Z-below host (`z = -2` behind the app window), which works on opaque activity themes without mutating `Window.setFormat`, allocates zero `BLASTBufferQueue` buffers, and stays inert with zero allocated buffers during Canvas fallback. When all dynamic eligibility checks pass, the passive background renders an overscanned slice into double-buffered `HardwareBuffer` targets via `HardwareBufferRenderer` and `SyncFence` and activates punch-hole compositing with an `OnPreDrawListener` submitting `setPosition` and `setCrop` atomically with the foreground frame through `AttachedSurfaceControl.applyTransactionOnDraw` (`SurfaceControl.Transaction`). While scrolling remains inside the overscanned window with no content invalidation, background parallax shifts execute purely on the display processor (DPU) with zero GPU background redraw. Active planes are capped at 2 process-wide; the host falls back automatically to normal Canvas drawing—running idempotent native teardown of its `SurfaceControl`, `HardwareBuffer`, `HardwareBufferRenderer`, and `SyncFence` resources—on API `< 34`, non-opaque backdrops, view transforms or clipping, `ThermalGovernor.Tier.SEVERE`, reduced motion, `SurfaceView`/`TextureView`/`WebView` descendants, or software `Canvas` passes.

## The measure pass

`AbstractAdapterView.onMeasure` first sets the measured size to the two spec
sizes, then asks the `LayoutManager` to store the specs and re-measure the
cells it holds, and only then asks it for the size across the scroll axis.
The order matters: the child specs a cell is measured with are built from the
view's *measured* size inside its padding (`getMaxMeasureHeight` and friends
read it through `ViewGroupUtilities`), so the spec size has to be in place
before any cell is measured, and the cap a `wrap_content` view is measured
against is that same size
(`horizontalListUnderAnAtMostHeight_measuresAMatchParentChildAgainstTheHeightOffered`).

Along the scroll axis the view is always the spec size, whatever the mode:
wrapping there would mean measuring every item in the adapter, which the
recycler exists to avoid. Across it, `LayoutManager.measureBreadth` dispatches
on the mode of the cross-axis spec and nothing else. `EXACTLY` answers the spec
size, so `match_parent` and a fixed size are untouched by any of this
(`listHorizontal_exactHeight_isTheSpecWhateverTheCellsMeasure`). `AT_MOST`
answers the wrapped breadth capped at the spec size
(`listHorizontal_atMostHeightSmallerThanTheTallestCell_isCappedAtTheSpec`) and
`UNSPECIFIED` the wrapped breadth alone. The wrapped breadth is the largest
cell breadth plus the padding across, and a cell's breadth is what
`layoutCell` gives it: a `ListView` cell is its view's measured breadth, a
`GridView` cell is `Group.getBreadth`, the views laid across plus the spacing
between them, which is exactly the extent the group takes
(`gridHorizontal_theWrappedBreadth_isTheExtentLayoutCellGivesTheTallestGroup`).
`GridPatternView` overrides `measureBreadth` to answer the spec size under
every mode: its cells are sized *from* the view, so its `getCellBreadth` is the
view's breadth inside the padding and there is nothing to wrap to
(`gridPattern_aCellsBreadth_isTheViewsBreadthInsideThePadding_soThereIsNothingToWrapTo`,
`gridPattern_atMostBreadth_withAnEmptyAdapter_stillFillsTheSpec`).

Which cells decide is the question the first measure raises, because it runs
before any cell has been laid out. When cells are drawn they decide, the
largest of them, found by an indexed loop over `mCells` that allocates
nothing. When none are, the manager walks the cells forward from the start
position, the clamp `layout` applies to it included
(`listHorizontal_measuredWithAStartCellPastTheAdapter_measuresFromTheLastCell`),
until they fill the viewport or the adapter runs out, once round under
circular scrolling
(`listHorizontal_circularScroll_measuredBeforeAnyLayout_walksEveryCellOnceAndStops`).
Each cell is obtained through `getCell`, which measures its views with the
child specs the layout would give them, read, and its views recycled at once,
so one cell's worth of views serves the whole walk
(`listHorizontal_measuredBeforeAnyLayout_measuresEveryCellThroughOneRecycledView`)
and the layout that follows polls it back from the recycler
(`listHorizontal_measuredBeforeAnyLayout_theLayoutThatFollowsReusesTheMeasuredView`).
This is how the platform `ListView` measures under `AT_MOST`. The walk runs
per measure, not per frame, and is the only place on the measure path that
obtains views.

The walk is an estimate, not a reproduction of the layout. It starts at the
start padding and goes forward only, while `layout` starts at `mOffset`, which
is negative after any scroll and is restored verbatim after a rotation,
back-fills cells before `mStartCellPosition`, and lets `correctOverScroll`
pull more cells in; and nothing the walk does can see a cell that scrolls in
later. A cell obtained afterwards never grows the view on its own, either:
`AdapterViewManager.getView` sets the child's layout parameters before the
child has a parent, and cells are added with `addViewInLayout`, so no
`requestLayout` reaches the view from it. So `layout` carries the platform
`ListView`'s safety net. `measureBreadth` remembers the content breadth it
measured, uncapped, in `mMeasuredContentBreadth`, and `NOT_WRAPPING` under
`EXACTLY`; after `layoutCells` and the over-scroll correction,
`requestLayoutWhenADrawnCellOutgrowsTheMeasure` compares the largest drawn
cell against it and, when a drawn cell is larger, records that breadth and
posts one `requestLayout` to the view. The next measure takes the drawn-cells
path, sees the larger cell, and the view grows to it
(`listHorizontal_restoredWithANegativeOffset_aLargerCellTheLayoutBackFills_asksForOneLayoutAndThenWrapsToIt`,
`listHorizontal_restoredAtTheLastCell_aLargerCellTheOverScrollCorrectionPullsIn_asksForOneLayoutAndThenWrapsToIt`,
`listHorizontal_restoredIntoAWiderView_aLargerCellTheLayoutBackFills_asksForOneLayoutAndThenWrapsToIt`,
`listHorizontal_aScrollThatRevealsALargerCell_asksForOneLayoutAndTheNextMeasureWrapsToIt`).
It converges because the comparison is against the uncapped content breadth
rather than the capped measured size: a cap smaller than the cell would
otherwise ask on every frame
(`listHorizontal_atMostHeightSmallerThanTheRevealedCell_asksForOneLayoutAndNoMore`),
and recording the breadth at the moment of asking is what makes it ask once
rather than once per frame until the measure lands. A frame that reveals
nothing larger compares one field and one loop over the drawn cells and asks
nothing, which is the per-frame guarantee
(`listHorizontal_scrollsThatRevealNothingLarger_askForNoLayout`); under
`EXACTLY` nothing is remembered and nothing is asked
(`listHorizontal_exactHeight_aScrollThatRevealsALargerCell_asksForNoLayout`).
The request is posted rather than called, because `layout` runs from
`onLayout`, inside the framework's layout pass, where a direct `requestLayout`
is honoured only through `ViewRootImpl`'s second pass and logged as
"improperly called during layout"; the cost is that the frame that reveals
the cell draws it clipped and the next one grows the view. The animation path
is unaffected: a frame that asks for a layout is followed by a real layout
pass, which `onAnimationFrame` already yields to. The net only ever grows the
view: it shrinks on the next externally driven measure alone, a data set
change or a parent re-layout, so once the larger cell scrolls out the view
keeps its size until then. `destroy` removes a posted request that has not
run, so a detached view is neither held by the handler nor asked for a layout
(`listHorizontal_aLayoutRequestPendingWhenTheManagerIsDestroyed_isDroppedAndNeverAsks`).

Everything orientation-specific on this path goes through
`ScrollDirectionManager`: which of the two specs is the breadth spec and which
the size spec (`getBreadthMeasureSpec`, `getSizeMeasureSpec`), which two
paddings lie across (`getViewGroupBreadthPadding`), and how a size and a
breadth map back onto a width and a height for `setMeasuredDimension`
(`toWidth`, `toHeight`), each pinned in `ScrollDirectionManagerTest`.
`ListLayoutManager.getChildHeightMeasureSpecMode` used to read the mode of the
*width* spec for a horizontal list, and `GridLayoutManager`'s did the same;
both now read the height spec's, which is what hands a `match_parent` child of
a `wrap_content` list an `AT_MOST` spec
(`listHorizontal_childHeightSpec_followsTheModeOfTheHeightSpec`) and a child of
an exact-height list inside a bounded width its exact height
(`listHorizontal_withAnAtMostWidthAndAnExactHeight_matchParentChildrenGetTheExactHeight`,
`gridHorizontal_withAnAtMostWidthAndAnExactHeight_childHeightSpecFollowsTheHeightSpec`).

## The layout pass

`AbstractAdapterView` runs the same frame step from two places: `onLayout`
when the framework lays the view out (size change, adapter change,
`setSelection`), and `onAnimationFrame` on every Choreographer VSYNC while
anything moves. The animation path is scheduled through `VsyncFrameScheduler`
(`Choreographer.VsyncCallback` on API 33+ delivering expected presentation,
frame, and deadline timestamps; `Choreographer.FrameCallback` on API 21–32)
behind the `AnimationFrameScheduler` interface (deferring Choreographer
registration while detached and resuming on attach), runs the step against the
view's current bounds, and invalidates the host selectively when children
change, the active sub-pixel residual changes, or host-drawn overlays (dividers,
section decorations, active overscroll effects, drop targets, non-fading
scrollbars, or isolated passive parallax clips) need repainting; pure integer
child-offset frames (such as touch drags) skip the redundant parent redraw, and
it never calls `requestLayout()`, so a fling does not re-measure the ancestor
tree once per frame. If a real layout is already pending when the frame fires,
the frame yields while preserving its pending VSYNC timestamps so the layout
pass carries the animation forward monotonically.

`ScrollAnimator` is backed by a zero-allocation nanosecond `double`-precision
`ScrollPhysics` engine supporting quadratic deceleration, linear seeks, exact
AOSP cubic-spline flings, and closed-form C¹ critically-damped harmonic
springs, with monotonic step progression that never rewinds on retrograde
timestamps. Reading-line snapped `ListView` and `GridView` flings settle via
exact C¹ velocity-matched constant deceleration on same-direction throws
(preserving launch velocity with 1.0× peak speed, zero overshoot, and faster
settle than long spline tails) and fall back to the closed-form
critically-damped spring for tiny-velocity or opposing-sign targets, while
circular collections whose effective snap position is `onScreen` keep the
natural spline. `AdapterAnimator` chains same-direction catch-and-re-fling
momentum (`0.65x` caught velocity within 350 ms, clamped to
`ViewConfiguration.getScaledMaximumFlingVelocity()`). During active animations
on layouts that support it (excluding `MaskedCarouselView`, which uses
non-linear per-card masks), `AbstractAdapterView` applies the `[-0.5f, +0.5f]`
sub-pixel residual in `drawChild()` and divider/`SectionDecorations` passes via
transient `Canvas.translate()` — preserving untranslated `clipToPadding`,
leaving child `translationX`/`translationY` untouched (so `TransformedTiles`
never pins moving rows), holding stationary pinned section headings fixed while
translating pushed-offscreen headings and section overlays 1:1 with moving
tiles, expanding revealed `SpatialLayoutManager` and `PassiveWindow` edges by
1 px, zeroing residuals on boundary clamps or nested parent consumption, and
snapping the residual strictly to `0f` at rest. When opt-in touch prediction is
enabled (`setTouchPredictionEnabled(true)`), `dispatchDraw()` and `drawChild()`
composite `mSubpixelOffset + mDragPredictionOffset` through the same transient
canvas translation path on standalone collections (`mSceneHost == null`, opting
out `ParallaxView` so paired planes stay 100% phase-locked), materialize
entering-edge guard cells/tiles up to `ceil(|renderOffset|)` without polluting
visible-range queries (detaching guard items cleanly into `BoundViewCache` on
release/hold), dynamically expand `SectionDecorations` along continuing and
incoming edges, track pinned sticky headings and their overlay cutouts
continuously via `LayoutManager.getPinnedHeadingVisualDelta(renderOffset)`, clip
`CellDivider` strictly along the scroll axis when `clipToPadding` is enabled and
`|renderOffset| > 0.5f` (preserving breadth overhang), and leave child
`translationX`/`translationY` untouched.

Adaptive Refresh Rate voting (`FrameRateController`, API 35–37) issues upfront
`HIGH` votes on touch-down and programmatic jumps (surviving intervening
`onLayout()` passes while a finger is down or until the jump frame draws, then
collapsing via a zero-allocation post-draw callback), votes nanosecond
velocities across both drags and settling frames (falling back to analytic
velocity on sub-pixel-only steps unless clamped/consumed), respects API 36
display ARR hints and API 37 `FrameRateVelocityPoint` ceilings (invalidated on
configuration/display changes), and collapses immediately to `0f` / `DEFAULT` at
rest, on tap release/cancel without scroll, on zero-distance seeks, and on
detach. A three-tier `ThermalGovernor` (`NOMINAL`, `MODERATE`, `SEVERE`) samples
rate-limited `PowerManager` headroom (at most once per 10 s with hysteresis,
plus API 35 calibrated thresholds and API 36 headroom listeners) to cap ARR
frame rates (90 Hz / normal on `MODERATE`, 60 Hz on `SEVERE`), clamp effective
speculative prefetch (`2 -> 1 -> 0` while preserving the configured count for
recovery on cooling), and degrade `ParallaxStage` to reduced-motion cuts under
`SEVERE` thermal load.

To keep `:library` and `:recyclerview` strictly pure Java (zero native `.so`
binaries) while still supporting Android 16 (API 36)+ Adaptive Performance
Hints, `AbstractAdapterView` exposes an opt-in `WorkloadHintSink` SPI
(`setWorkloadHintSink()` / `getWorkloadHintSink()`, `null` by default). By
default `AbstractAdapterView` dispatches CPU-only hints (`cpu = true, gpu =
false`) rate-limited to a `250 ms` cooldown on post-idle `TOUCH_DOWN` (`>= 100
ms` idle dwell), fast `FLING_START` (`>= 600 dp/s`), and `PROGRAMMATIC_JUMP`,
gated on attached/visible/shown/enabled/non-empty/non-passive hosts with
`getWindowVisibility() == View.VISIBLE` and suppressed whenever
`ThermalGovernor` is in `SEVERE`; calling `setGpuWorkloadHintsEnabled(true)`
adds GPU flags to those burst hints and enables explicit GPU burst notifications
via `notifyGpuWorkloadIncrease(long)` -> `WorkloadHintSink.notifyGpuWorkloadIncrease(boolean, long)`.
Applications opting into native ADPF hints can attach `AdpfWorkloadHintSink`
from the optional `:adpf` companion artifact (`mobi.parchment:parchment-adpf`),
which uses a tiny pure-C11 JNI bridge resolving
`APerformanceHint_notifyWorkloadIncrease` dynamically via `dlsym` on API 36+
(shipping 16 KB-aligned ELF64 shared libraries with zero `libc++_shared.so`, and
degrading to a safe no-op when unsupported or below API 36).

The step itself:

1. `ChildTouchGestureListener.computeScrollOffset()` advances the active
   animation (fling, snap, page, or programmatic jump) and produces an
   `Animation` holding this frame's displacement.
2. A framework layout recomputes cell bounds. A movement frame offsets the retained views along the scroll axis by the consumed displacement. Both paths recycle exiting edges and fill the newly exposed space.
3. Entering views are attached with `addViewInLayout`. Position bookkeeping and the patterned group's own start coordinate move with its children. A zero-displacement movement frame leaves clean geometry alone.
4. If the animation is still running, the view asks the scheduler for the
   next frame; when it settles with `parchment_snapToPosition` on, the
   `SnapPositionInterface` computes the displacement to the nearest cell
   and a snap animation starts.
5. Last, `ScrollListenerDispatcher` reports the frame to an `OnScrollListener`
   if one is set. Being last is the contract: a listener that reads the view
   sees the cells where this frame put them, not half-updated
   (`theCallbacks_runAfterTheFramesLayout_soAListenerSeesTheCellsWhereTheyLanded`).

The layout managers never call `getLeft()`/`getTop()` directly; that is
the rule that keeps one engine working for both orientations.

## Reporting the frame

What the listener is told about movement is not `animation.getDisplacement()`.
`LayoutManager.layout` records `mFrameDisplacement`, the displacement it actually
applied: the frame's displacement plus the over-draw adjust `setOffset` returns,
plus any correction `correctOverScroll` makes afterwards. That is the number by
which the cells moved, so a fling clamped at an end reports only the part that
landed. The recycling inside `layoutCells` also moves `mOffset`, but it moves
`mStartCellPosition` with it and the cells do not move, so the offset's own delta
would be the wrong number to report. A reset — every cell scrolled off, so
`resetWhenNoCellsAreDrawn` puts the content back at an end — contributes nothing,
because that is a jump and not a scroll; any over-scroll correction the same
frame makes afterwards still counts, because that one does move the cells.
`setSelection` and a data set change are jumps too, and move `mOffset` outside
`layout` altogether, so they report nothing
(`setSelection_isAJumpAndNotAScroll_soItReportsNoDisplacement`).

The state comes from `AdapterAnimator.State` through `ScrollState.from`:
`scrolling` is `dragging`, `notMoving` is `idle`, and everything that moves the
content on its own — `flinging`, `snapingTo`, `animatingTo`, `jumpingTo`,
`seekingTo` — is `settling`. The dispatcher keeps the last state it reported
and says nothing when it has not changed, which is what swallows the
`notMoving` that `setState` passes through on its way to `snapingTo` when a
drag is released off the snap position.

`AdapterAnimator.setState` asks the dispatcher whether the new state is one the
listener has not been told about yet, and if so requests a frame. Every state
that moves anything already requests one; this covers the state that does not,
`notMoving` reached from a drag released exactly on the snap position, which asks
for no animation and so would otherwise never reach a frame to be reported. The
question is asked of the dispatcher rather than answered in the view so that a
view with no listener schedules nothing extra
(`onUp_afterADragThatNeedsNoSnap_withNoScrollListener_requestsNoFrame`), and
`AbstractAdapterView.setOnScrollListener` asks it too, which is what tells a
listener set part-way through a gesture what the view is already doing.

The asking is split out of `moveToState`, which does the work and recurses into
itself when a stop hands off to a snap, so the question is asked once after the
state has settled rather than once per recursion. Asking during the recursion
would schedule the snap's first frame before `ScrollAnimator.snapTo` starts the
scroller, and that frame would then land on the animation's own start and move
nothing — a whole frame per gesture, spent only because a listener was attached
(`aDragReleaseSnapAndRest_withAListener_runsTheSameFramesAsWithout`).
`mIsInsideAFrame` covers the same ground from the other side: `computeScrollOffset`
and `onFrameLaidOut` bracket the frame step, and a state change inside it needs no
frame of its own because the step dispatches at its end.

The dispatcher reports a change, not a snapshot. `layoutFrame` hands it the
state the frame ran in and the state it ended in, and it reports each that
differs from the last one reported, in that order after `onScrolled` — the
state it ran in only when the frame moved the content, so a frame the clamp
refused entirely still reports nothing
(`aFlingRefusedAtTheStart_movesNothingAndReportsNothing`) — so an
animation that starts and rests within one frame — a short snap, or a smooth
scroll on a main thread that stalled for a frame — still reports `settling`
then `idle` rather than nothing
(`aSmoothScrollThatEndsInItsFirstFrame_stillReportsSettlingThenIdle`). It
keeps the last state it reported for the view, not for the listener, so a listener set mid-gesture is
told the current state only when it differs from that, and setting the same
listener again does not repeat it
(`reAttachingTheSameListenerMidDrag_doesNotReportDraggingTwice`). It also reads
the listener field again between the two callbacks, so a listener that removes or
replaces itself from inside `onScrolled` is not called again in that frame.

## Reporting the visible range

`LayoutManager.getFirstVisibleAdapterPosition` and
`getLastVisibleAdapterPosition` are what `AbstractAdapterView` answers
`getFirstVisiblePosition()` and `getLastVisiblePosition()` with. They walk
`mCells` inward from each end until they find a cell on screen, then read that
cell's first or last view through `getCellView`, the indexed accessor the
divider already uses, and look it up through `AdapterViewManager`'s viewport entries — the same index
`getPositionForView` reads — so the numbers are adapter positions and cannot
drift from what was laid out. Reading the cell's own first and last view is
what makes a `GridView` or `GridPatternView` report the positions inside a cell
rather than the cell, and what keeps a partly filled last cell from reporting a
position the adapter does not have; going through `getCellView` rather than
`getViews(cell)` is what keeps it off the copy `Group.getViews` and
`ListLayoutManager.getViews` make on every call. Nothing is cached: the pair is
computed from the drawn cells each time it is asked for and allocates nothing.
Parchment itself never asks — the callers are consumers and the framework, which
reads both when it populates an accessibility event.

On adapter replacement, `LayoutManager.replaceAdapter` removes the drawn
children before switching the recycler and its observers to the new adapter.
The next layout binds new children at the kept offset and clamps the start to
the replacement count. An empty or absent adapter resets the anchor and
selection. The public visible-position getters also check the current count.

`isCellOnScreen` is the whole definition of visible. The viewport is
`getStartSizePadding()` to the laid-out size less `getEndSizePadding()`, and a
cell is on screen when `getCellEnd` is past the start and `getCellStart` is
before the end — at least one pixel inside. The size comes from
`ScrollDirectionManager.getViewGroupLaidOutSize`, the view's own width or
height, because that is the size `layout` positioned the cells against; the
measured size is the same number in every ordinary pass and a different one in
a pass that laid the view out at a size it was not measured at
(`aViewLaidOutLargerThanItWasMeasured_readsItsViewportFromTheLayout`).

That box is deliberately narrower than the set of cells `layoutCells` attaches,
which runs from 0 to the whole view group size and so keeps a cell starting
exactly at the end edge, and keeps a cell scrolled off the start while its
spacing gap still shows a divider. Both edges are strict, which is what makes
the answer a function of the geometry alone. The engine's attach box is
asymmetric at a boundary — `layoutCells` keeps a cell whose end is exactly 0
but its backward pass never prepends one, so the same offset reached forwards
and backwards draws a different number of cells — and a rule that counted a
cell with no pixel on screen would inherit that asymmetry and report a
different first visible position for the same content
(`aCellWithItsEndOnTheStartEdge_readsTheSameWhicheverWayTheContentArrived`).
The platform `ListView` does inherit it: `fillUp` prepends while the next
bottom is past the padding, `trackMotionScroll` recycles only once a bottom is
behind it, so a row flush with the start edge is kept but never added.

Wrapped positions still never leave the engine: each attached entry's viewport position is recorded from
`getFirstAdapterPositionInCell`, which takes an already-wrapped cell position
and returns a real adapter position, so circular scrolling reports first 2 and
last 1 across the wrap point rather than 2 and 5.

## The empty view

`AbstractAdapterView` re-checks which of the adapter view and the empty view to
show whenever the adapter can have changed: on `setAdapter`, on the data set
observer's `onChanged` and `onInvalidated`, and on `onAttachedToWindow`, which
covers a change the view missed because it unregisters its observer while
detached. `AdapterView.updateEmptyStatus` is private and `checkFocus` is
package private in another package, so the decision is made here rather than
delegated: empty means a null adapter or `Adapter.isEmpty()`, and with no empty
view set nothing touches the view's visibility, which is the framework's own
guard. `setEmptyView` is never called again from inside the view, so a
consumer's override of it is not re-entered
(`reEvaluatingTheEmptyView_neverCallsSetEmptyViewAgain`).

The attached view and its `LayoutManager` share one adapter registration.
Android walks the live observer list backwards. If a stable ID lookup replaces
the adapter during notification, removing two registrations can leave Android
reading past the end of that list. `LayoutObserver` calls the layout manager
first, then the view's `AdapterDataSetObserver` if the adapter and window
attachment are still current. The two listeners can stop independently.
Detaching clears the view listener and unregisters the layout manager.
Reattaching restores both
(`aDataSetChangeAfterAReAttach_reachesTheLayoutEngine`).

## The draw pass

`AbstractAdapterView.dispatchDraw` draws section backgrounds, draws the cells through `super` (calling `drawChild`), paints `CellDivider` and section overlays, and finishes with drop targets and `EdgeEffect` edges. When opt-in fling layer caching is enabled (`setFlingLayerCachingEnabled(true)`, default off), `AbstractAdapterView` delegates fast-fling child compositing to a package-private `FlingLayerCache` whose API 29+ `RenderNode` / `RecordingCanvas` / `transitionAlpha` / `animationMatrix` and API 26+ `ValueAnimator.areAnimatorsEnabled()` calls are bytecode-isolated inside `@RequiresApi` helper classes so older runtimes never verify those types (and pre-API 29 hosts fast-return with zero observer IPC or tree walks). `FlingLayerCache` activates strictly during `AdapterAnimator.State.flinging` with velocity hysteresis (`600 dp/s` enter, `250 dp/s` exit), requires `getClipChildren() == true`, keeps `needsParentRedrawOnMove()` active while caching so moving children redraw cleanly at updated offsets, caches per-child structural eligibility on attach and re-evaluates it on record/invalidation (rejecting `CarouselWindow`, `EditText`, `SurfaceView`/`VideoView`, `TextureView`, `WebView`, `ProgressBar`, and software-layered descendants), applies O(1) dynamic checks per draw (rejecting non-visible, oversized `> 4096 px` or `> 2048×2048 px`, transformed, elevated, alpha, scrolling, clipped, animated, transient, layout-requested, software- or hardware-layered, `BlurEffects.apply()`-blurred, `transitionAlpha != 1f`, or `animationMatrix != null` children; Android exposes no public `View.getRenderEffect()` getter, so rows with external root-level `View.setRenderEffect(...)` should keep caching disabled or attach effects to inner descendants) under a hard 24-layer cap, bypasses pinned sticky headings (`getPinnedHeading()`), rejects non-`RecordingCanvas` / software canvases cleanly, and invalidates dirty rows immediately via `onDescendantInvalidated()` (with `ScrollDirectionManager.offsetView()` bracketing only child-offset self-invalidations so real row updates during layout are never swallowed, suppressing noisy rows after 2 invalidations until the next fling, and deferring `RenderNode.discardDisplayList()` until post-frame when a handle already drawn in the current `dispatchDraw` pass is invalidated mid-pass). Every exit path—fling deceleration below `250 dp/s`, non-fling states, `ACTION_DOWN`, `stopScroll()`, discrete scroll input, non-movement full `onLayout()` passes, `setEnabled(false)` (remaining inactive across subsequent coasting frames), view or window visibility loss (`onVisibilityChanged` / `onWindowVisibilityChanged`), `LAYER_TYPE_SOFTWARE`, `ThermalGovernor.Tier.SEVERE`, reduced motion (`ANIMATOR_DURATION_SCALE == 0` via application-scoped `ContentObserver`), passive parallax, active `EdgeEffect`, adapter/data-set mutations, child detach/recycling, window detach, and disable—discards all cached display lists immediately for zero persistent VRAM and invalidates the host whenever live layers are dropped outside `drawChild`.

On `MaskedCarouselView`, API 33+ hardware canvases can also replace software path clipping with an AGSL `RuntimeShader` analytic rounded-rectangle SDF mask (`parchment_cardCornerRadius`, `setCardCornerRadius()`, `setHardwareShaderMaskingEnabled()`, and `isHardwareShaderMaskingActive()`), falling back cleanly on pre-API 33 devices and software canvases; separately, `BlurEffects` and `DownsampledBlur` provide an API 31+ `RenderEffect`-backed `0.25×` downsampled blur helper for decorative backdrops (safe no-op on API 21–30).

When an opt-in `SpatialMotionPolicy` (such as the seven 3D presets in `CardTransformPresets`: `coverFlow3D`, `cylindricalWheel`, `cardCube`, `bookFlip`, `accordionFold`, `helixDepthWheel`, and `cardDeckStack`) is installed via `AbstractAdapterView.setItemMotionPolicy()`, `applySpatialMotionPolicy()` evaluates every eligible child into a single host-owned scratch `MotionTransform3D` (`scratch.reset()` before each child) without steady-state heap allocations—skipping pinned headings, active `ItemTransitions`, and `CardDeckTouchController`-controlled or parked cards, and cutting cleanly to identity transforms under reduced motion. Each evaluation applies 2D/3D view transforms, pivot fractions, and density-squared perspective camera distance (`MotionTransform3D.applyToView()`), and populates reusable per-child primitive arrays for logical Z-order, depth-dimming alpha, specular intensity, and visibility/back-face culling. Whenever Z-orders vary—or when a non-culled child holds focus (receiving a focused Z-order boost strictly below any pinned heading)—`AbstractAdapterView` sorts an index permutation back-to-front (pinning any active sticky heading last/frontmost) and enables `setChildrenDrawingOrderEnabled(true)` so `getChildDrawingOrder()` and `childInDrawingOrder()` unify Z-ordered painting, hit-testing (`OnItemClickListener`, `ItemGestures`, `DragRangeSelectController`, `CardDeckTouchController`), and back-face culling: `drawChild()` returns `false` immediately for culled children, `childInDrawingOrder()` returns `null` for them, and `dispatchCollectionTouch()` temporarily hides motion-culled children around down/hover dispatch. For children with positive `dimAlpha` or `specularIntensity` (skipping specular sheen under `ThermalGovernor.Tier.SEVERE`), `drawChild()` delegates to `drawChildWithMotionOverlay()`: when a `CarouselWindow` or `clipToOutline` rounded-rect child already clips its own bounds, it composites the dim scrim and specular gradient directly with `PorterDuff.Mode.SRC_OVER` without allocating an offscreen `saveLayer` (preserving Mali-G31 / 4K TV GPU memory bandwidth); for unclipped or non-opaque shapes, it falls back to a bounded `canvas.saveLayer(...)` around `super.drawChild()` and composites using `PorterDuff.Mode.SRC_ATOP` inside the card's rounded geometry (`CarouselWindow` corner radius or API 24+ `ViewOutlineProvider` rounded outline) so shading conforms tightly to rounded card corners without bleeding into transparent margins.

`AbstractAdapterView.dispatchDraw` hands the canvas to `CellDivider` after child drawing. A divider belongs on every edge internal
to the content and on none at the content's outer boundary, and `CellDivider`
gets that by working in edges rather than in full-breadth lines. It walks the
drawn items — the child views themselves, not the cells — and asks each one
about its trailing edge along each of the two axes: where another drawn item
lies across the gap, a divider is painted in that gap spanning exactly the run
the two items share along the perpendicular axis. An item with no neighbour on
a side is at the content boundary and gets nothing, so the boundary rule falls
out instead of being a case, and `GridPatternView`'s mixed spans and
T-junctions are handled without rows or columns having to exist.

Only trailing edges are considered, which is what paints each shared edge
exactly once on a given axis: `CellEdges.isAcrossTheEndEdge` holds for at most
one of an ordered pair, because it requires the neighbour to reach further than
the item (`isAcrossTheEndEdge_forAPairOfItems_holdsInOneDirectionOnly`).

A pass draws in a gap, so before anything else it asks whether there is one:
`CellEdges.isAGap` holds when the neighbour starts no earlier than the item
ends along this axis, and a pair that fails it overlaps on this axis and gets
nothing from this pass. That is the whole of what keeps the two passes off the
same pair. Ordering on an axis does not imply separation on it — a negative
`parchment_cellSpacing` lays items over each other in both directions — so a
pair can be across the end edge on both axes, and without the precondition each
pass would divide it, at two different places. With it, a pair separated on one
axis is drawn once, by that axis's pass, over the run the two share on the
other; a pair overlapping on one axis and separated on the other gets exactly
one segment, over the overlap
(`gridPatternDivider_betweenDiagonalItemsOverlappingAcrossTheBreadth_dividesOnlyTheOverlap`);
and a pair that overlaps on both axes has no gap for either pass to fill and
gets no divider at all (`gridDivider_withANegativeCellSpacing_isNotDrawn`,
`divider_withANegativeCellSpacing_isNotDrawn`). A gap of zero is still a gap,
which is why a zero spacing still draws
(`isAGap_forANeighbourTouchingTheEndEdge_isTrue`).

The geometry engine lives in `DividerGeometry` (package-private, owned by `CellDivider`),
and orientation mapping stays exclusively inside `ScrollDirectionManager` (the legacy
`divideraxis/` helpers `DividerAxisInterface`, `SizeDividerAxis`, and `BreadthDividerAxis`
remain public for binary compatibility, while `CellDivider` feeds scroll-axis and
breadth-axis rectangles directly into `DividerGeometry` and converts emitted segments
back through `ScrollDirectionManager.setDrawBounds`). For non-overlapping, positive-sized
tiles, `DividerGeometry.edges(owners, thickness, segments)` runs a zero-allocation
`O(N log N)` band-axis sweep-line across both axes:

- Each candidate rectangle emits packed `long` band-start and band-end events sorted
  in-place with a primitive introsort (`sortLongs`).
- Active rectangles along the sweep are maintained in an array-backed AVL balanced binary
  search tree tracking each rectangle's immediate nearest neighbour (`mRightCandidate`).
- Whenever a rectangle leaves the active set or is superseded by an intervening rectangle,
  any unoccluded trailing-edge neighbour pair owned by the current cell (`tile < owners`)
  is recorded, sorted deterministically, and converted to centered divider bounds via
  `CellDivider.getDividerStart(gapStart, gapEnd, thickness)`.

When any candidate tile has zero or negative dimensions or two active tiles overlap along
an axis during the sweep (for example under negative `parchment_cellSpacing`), the sweep
aborts cleanly and `DividerGeometry` falls back to `edgesFallback`, which evaluates the
exact `CellEdges` scalar predicates (`isAcrossTheEndEdge`, `isAGap`, `isAnOverlap`, and
`isInTheGap` / `reachesTheBand` occlusion checks pinned in `CellEdgesTest` and matched
against the sweep oracle in `DividerGeometryTest`). That occlusion rule keeps a divider
from being drawn straight through a third item standing between two others: three items
in a line are divided 1-2 and 2-3, never 1-3.

Because this runs on every frame while anything moves, the candidate set for an item in
cell `i` is bounded to the items of cell `i` (the `owners`) and the next drawn cell
`i + 1` (`getLastCandidateCellIndex`): cells lie end to end along the scroll axis, so an
item two cells away is never the nearest neighbour across a gap. Inside a single
`GridPatternGroupDefinition`, an omitted grid position is still divided across the hole
as though it were a gap (`gridPatternDivider_acrossAHoleInThePattern_isStillDrawn`),
unless another tile stands anywhere in the gap inside the band
(`gridPatternDivider_acrossAHoleWithAnItemBesideItInTheGap_isNotDrawn`).

For `GridPatternLayoutManager` with non-negative `cellSpacing`, `CellDivider` avoids
re-sweeping identical repeating groups by delegating to `PatternDividers`. Using local
group tile coordinates (`GridPatternGroup.getTileBounds`), `PatternDividers` caches the
emitted `DividerGeometry.Rectangles` for up to 8 `(geometryKey, nextGeometryKey,
logicalItemCount, nextLogicalItemCount, offset)` pairs in a fixed ring buffer. Repeated
groups across the viewport reuse cached segment lists directly, translating each segment
by `(cellStart, startBreadthPadding)` and skipping segments outside `canvas.getClipBounds`.

Steady-state frames allocate nothing: `CellDivider` reuses one `mBounds` `Rect` and one
`mClip` `Rect` (`everyGridDividerOfEveryFrame_isMeasuredIntoTheSameBoundsRect`),
`DividerGeometry` reuses its primitive coordinate, event, AVL-node, and segment arrays
plus pooled `Rectangles`, and non-pattern layouts reach child views through the
`protected final` indexed accessors `LayoutManager.getDrawnCellCount`,
`getDrawnCellViewCount`, and `getDrawnCellView` without copying child lists.

Dividers are decoration and never enter the layout: the items sit where
`parchment_cellSpacing` puts them and the divider is centred in the gap
between two items' boundaries, measured as `gapStart + (gapEnd - gapStart) / 2`
rather than `(gapStart + gapEnd) / 2`, because a gap that straddles the
leading edge has a negative start and integer division truncates toward zero
(`dividerStart_inAGapThatStartsBeforeTheOrigin_centresTheDividerInTheGap`).
Painting after the children is what makes a divider thicker than the
spacing — a zero spacing included — visible rather than hidden under the item
it overlaps. Where a gap between rows crosses a gap between columns no item
abuts either gap, so the crossing is left unpainted and the grid reads as a
grid (`dividerInXmlOnAGridView_whereTwoGapsCross_paintsNothing`).

A divider begins and ends where the items it separates do, and knows nothing
about padding. It follows the content, and so it is inside the padding exactly
when the content is (`divider_withPaddingSet_spansTheRowsItSeparatesAndNoFurther`).
On ordinary zero-offset frames (`renderOffset == 0f`), `ViewGroup.dispatchDraw`
applies and restores `android:clipToPadding` around child drawing before
`CellDivider.draw` runs, so dividers span the exact items they separate (including
any cross-axis overhang). When `renderOffset = mSubpixelOffset + mDragPredictionOffset`
is non-zero during sub-pixel motion or opt-in 240 Hz touch prediction,
`AbstractAdapterView.dispatchDraw` translates the divider pass by `(dx, dy)` to
stay locked to the translated children and, whenever `getClipToPadding()` is true
and `|renderOffset| > 0.5f`, clips strictly along the scroll axis (leaving the
breadth axis unclipped) so predicted dividers never bleed into scroll-axis padding
while preserving breadth overhang.

`parchment_gravity` can leave a view shorter than its row along the scroll
axis, and the divider follows the view there too: two items of different
lengths in one row are each divided from their own neighbour, in their own
gap, so the line is not continuous across the row. That is the rule working
rather than failing — the alternative, snapping every divider onto the cell
boundary, would put a line part-way inside a short view
(`gridDivider_withAShortViewPlacedByGravity_followsTheViewRatherThanTheCell`).

`CellDivider` still resolves its thickness once, in its constructor, from
either `parchment_dividerSize` or the drawable's intrinsic size, and nothing
selects between algorithms per frame.

With `parchment_isCircularScroll` on, the drawn cells already wrap, so the
divider between the last cell and the first is just a divider between two
adjacent drawn cells and needs no case of its own.

A cell that scrolls off the start keeps its divider for as long as the gap
after it is on screen, without the draw pass knowing anything about it:
`layout` recycles a cell once its end passes 0, but the backward pass then
prepends cells while `mOffset` is still above 0, and `mOffset` is above 0
exactly when part of that gap is still visible
(`divider_whenACellScrollsOffTheStart_isStillDrawnWhileItsGapIsOnScreen`).

## Recycling

The recycler records the bound position, type, measurement specifications and optional stable ID for each checked-out view. Each type retains up to five unbound scrap views. A new bind receives compatible scrap and the child is remeasured on changed constraints or a layout request. The platform's ignored view type bypasses both pools. A snap measurement can supply its target directly to the following layout. `AbstractAdapterView.swapAdapter(adapter, preserveRecycledViews)` keeps compatible detached scrap pools intact when replacing an adapter that exposes the same view type count and view hierarchy contract, while `SharedRowPool` donors held in bound cache, jump targets, update scrap, attached entries, or local scrap return to their shared pool on `setAdapter()`, `clearRecycledViews()`, `trimScrap()`, and `detach()` instead of being released.

An optional position cache keeps detached bindings across direction reversals, managed by a zero-allocation `BoundViewCache` combining S3-FIFO and Kinematic Belady-OPT eviction. Fresh binds enter a Small probation queue unless their position hits the 64-entry primitive Ghost ring of recent evictions (which promotes them directly to the protected Main queue); non-prefetched cache hits saturate a 2-bit frequency counter and promote entries to Main, while first-time display of a proactively prefetched slot clears its prefetched flag without promoting cold scans. `LayoutManager` forwards viewport bounds, signed scroll direction (with circular wrap distance when circular scrolling is active), fast-scroll state, and pending jump/reveal landing zones before detaching or prefetching, and grants temporary fill headroom (`setFillBoundHeadroom`) for entering bound-cache hits during `fillViewport` (invoked by both `layoutCells` and `moveCells`), so eviction protects landing targets and immediately approaching siblings, evicts farthest trailing rows first to preserve reversal neighbors, and confines fast-fling blur-past rows to Small so hot Main entries survive scans. Read-only peeks (`getPrefetchEvictionPosition` and `prefetchEviction`) match committed evictions (`trimBoundViews`, `cachePrefetchedEntry`, and `offerPrefetchEviction`) identically without mutating queue state. When an outer collection caches a detached row containing an eligible nested `AbstractAdapterView` shelf in `BoundViewCache`, the nested shelf captures a snapshot of its drawn and bound entries (`enterParentBoundCache`) and reattaches those preserved children directly on return (`REATTACH_PRESERVED` with `ShelfStateStore` prepared-state matching) without rebuilding inner rows, tearing down cleanly if invalidated or evicted. When an outgoing window fits in its configured capacity, a selection jump can retain those bindings for a return visit. For a smaller budget, each retained outgoing binding needs an available donor of the same type from typed scrap or a prior cached binding. The other outgoing rows become typed scrap. Transient-state and nonrecyclable views are excluded. Range and snapshot updates remap surviving bindings (checking type, content change, and stable ID) and remap unchanged surviving positions in the Ghost ring in place. A full refresh or adapter swap invalidates every cached binding and clears the Ghost ring.

During a finite list or regular-grid structural update, adaptive-grid lane reflow, or overlapping jump, the old window can supply exact bindings to the next layout while keeping surviving views temporarily detached (`detachViewFromParent` / `attachViewToParent`) so window attachment and HWUI DisplayLists stay intact. Unattached leftovers, focused or accessibility-focused exits, and different-item scrap donors are finalized before unbinding or release; unused surviving rows from a non-data-update reflow (`beginGridReflow()`) are admitted into `BoundViewCache` within remaining capacity (`finishUpdateLayout(true)`) instead of dropping straight to unbound scrap so resizing back across a lane boundary avoids redundant rebinds. The recycler maps surviving adapter positions and checks type, stable identity and transient state, and reuses scratch `SparseArray` maps alongside pooled `Group` and `GridPatternGroup` containers. A wrap-content sizing pass can borrow and return those bindings with the new measure specs. The layout releases unused rows after the replacement window is in place. Adapter changes during callbacks terminate work on the superseded generation.

The scheduler runs staged predictive prefetch after traversal via `AdjacentPrefetch` (`ReadyHosts` round-robin across active hosts on a looper). Its deadline subtracts `RENDER_MARGIN_NANOS` (clamped to `interval / 4` on ultra-high-refresh (>250 Hz) displays) from both the display-interval fallback and API 33+ `FrameTimeline.getDeadlineNanos()`, and reuses `VsyncFrameScheduler`'s already-delivered timeline during active VSYNC animation frames instead of posting a redundant `Choreographer.VsyncCallback`. Detached, layout-pending, idle, and `SEVERE`-thermal hosts do no speculative binding.

`AdapterViewManager` advances upcoming items through a 5-stage deadline-interruptible `PreparedRowJob` state machine backed by per-stage cold-start priors and outlier-resistant EWMA cost estimates: `S0` worker-thread data preparation (`StagedAdapter.prepareItem()` or `ItemPreparations`), `S1` typed view creation (`TypedViewFactory.createView()`), `S2` binding (`StagedAdapter.bindView()` or legacy `Adapter.getView()`), `S3` measurement and promotion into `BoundViewCache`, and opt-in API 29+ `S4` `RenderNode` display-list warmup (`WorkingRangeSpec.Builder.displayListWarmupEnabled(true)`, restricted to `ThermalGovernor.Tier.NOMINAL`). Tight high-refresh deadlines pause cleanly between stages and resume on the next frame (or hand partial `S0`–`S2` progress seamlessly to `getView()` if the item enters the viewport early), while `AsyncPoolWarmer` can pre-inflate `TypedViewFactory` views off the UI thread into a host's typed scrap pool or a `SharedRowPool` guarded by adapter swap generations.

To eliminate `LayoutInflater` XML pull parsing and constructor reflection on hot `S1` creation and `AsyncPoolWarmer` paths without adding any runtime dependency, the optional pure-Java 17 `mobi.parchment.layout-compiler` Gradle plugin is available both via `includeBuild("layout-compiler")` from source and packaged for Maven Central (`mobi.parchment:parchment-layout-compiler` plus Gradle plugin marker `mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`). At build time, an AGP 9 `@CacheableTask` registered via `variant.sources.java.addGeneratedSourceDirectory` parses each declared layout XML with XXE-hardened SAX (blocking `DOCTYPE` declarations and external entities across root and included files) and generates an API 21+ `TypedViewFactory` Java class (`public static final ... INSTANCE`, public no-arg constructor, and `parent == null` safety) covering 15 built-in containers and widgets plus custom subclasses, runtime `?attr/...` theme attribute resolution, static `<include>` and `<merge>` inlining with depth and cycle validation, configuration-qualified `res/layout-<qualifiers>/` override detection across root and transitively included layouts, and AOSP fractional-density integer-pixel rounding parity (`android:textSize`, `android:lineSpacingExtra`, and `style`/`textAppearance`/`@null` precedence). Strict compilation is enabled by default so unsupported tags, attributes, API > 21 constructs, `<include>` cycles, or qualified overrides fail fast at build time; opt-in `fallbackToLayoutInflater` delegates eligible unsupported layouts and qualified overrides to `LayoutInflater` behind the same `TypedViewFactory` interface while still failing malformed XML, XXE payloads, and `<include>` cycles.

`ScrollTrajectoryPredictor` drives candidate selection without steady-state allocations across all six native collection layouts (`ListLayoutManager`, `GridLayoutManager`, `GridPatternLayoutManager`, `SpatialLayoutManager` for masonry and justified grids, and `MaskedCarouselLayout`): during `ScrollState.dragging` a 3-state constant-acceleration Kalman filter predicts bounded displacements (clamped at velocity zero-crossings to prevent reverse snapback), requires sustained same-direction drag samples (`>= 2`) before triggering speculative drag prefetch, and applies reversal hysteresis that suppresses single-pixel jitter cancellations; during `ScrollState.settling` a read-only `ScrollPhysics` oracle projects landing zones (synced directly into `BoundViewCache.setLandingZone()`), solves exact entry/exit times (`t_enter`, `t_exit`), skips uncatchable blur-past rows (`t_exit < T_prep` or fast-fling `t_enter < T_ui`) and unreachable `DISPLAY` candidates (`t_enter == Long.MAX_VALUE`) while always protecting landing-zone items, and ranks candidates across 4 tiers (urgent catchable, landing zone, catchable `DISPLAY`, and worker-only `S0` `PRELOAD`). `WorkingRangeTracker` maintains primitive range bounds without steady-state allocations, dispatches `OnWorkingRangeListener` snapshots and enter/exit deltas only on real changes, and scales speculative `PRELOAD` / `DISPLAY` / `TRAILING` windows across `ThermalGovernor` tiers (`NOMINAL` 1.0x, `MODERATE` clamped, `SEVERE` cleared with all prepared jobs cancelled and restored on cooling). [Adapter contracts](ADAPTER_UPDATES.md)


`GridPatternLayoutManager` indexes the cumulative item counts within one repetition. Its admitted pattern definitions share tile rectangles and partial-group extents across drawn repetitions. A change in available breadth, spacing or ratio replaces that geometry. Each drawn pattern group keeps the interval in which its visible tile set stays the same. Crossing an edge triggers reconciliation. Changes to geometry, selection, focus or transformed tiles still update the attached window.

## Cells

The `Cell` type parameter is what differs across the six native views:

| View | Cell | Cell size |
|---|---|---|
| `ListView` | `View` | the view's measured size along the scroll axis |
| `GridView` | `Group` | `parchment_numberOfViewsPerCell` views laid across the breadth; the tallest (or widest) view sets the cell size, `parchment_gravity` places the rest |
| `GridPatternView` | `GridPatternGroup` | one repeat of a `GridPatternGroupDefinition`: a list of `GridPatternItemDefinition(top, left, height, width)` in grid units, any that is `null`, starts above or left of the group or spans less than one unit left out; `parchment_ratio` fixes the unit's aspect |
| `MasonryGridView` | `View` | one item sized from its column width and adapter aspect ratio (`MasonryItemAspectRatios`) in the shortest column |
| `JustifiedGridView` | `View` | one photo sized to share a full-width row height (`ItemAspectRatios`, `parchment_targetRowHeight`) |
| `MaskedCarouselView` | `View` | one card measured at its full extent and masked to its exposed region across five Material 3 presets (`HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED`, `FULL_SCREEN`) in horizontal or vertical orientation, finite or circular (`parchment_carouselPreset`, `parchment_preferredCardWidth`) |

`MaskedCarouselView` supports all five Material 3 carousel arrangements via `MaskedCarouselView.Preset` (`HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED`, and `FULL_SCREEN`), runtime orientation switching (`setVertical(boolean)`), opt-in circular wraparound scrolling (`setCircularScroll(boolean)`), inner crop mask parallax (`setItemMaskParallaxFactor(float)`), and opt-in tap-to-focus preview opening (`setTapToFocusEnabled(boolean)`). As cards expand and contract, `CarouselWindow` notifies adapter item views implementing `CarouselMaskAware.onCarouselMaskChanged(...)` as well as any registered `MaskedCarouselView.OnCarouselItemMaskListener`. Two zero-dependency companion components pair with carousels and generic `AbstractAdapterView` hosts: `CarouselIndicatorView` renders allocation-free `WORM`, `EXPANDING_PILL`, `SCROLLING_DOTS` (a bounded 5–9 dot sliding window in `O(1)` draw calls that scales past 100,000 items and circular wraparound), and `SEGMENTED_BAR` styles via `attachTo(AbstractAdapterView)`; `CarouselAutoPlayController` drives timed advancement in `LoopMode.WRAP`, `PING_PONG`, or `STOP`, pausing automatically when detached, hidden, touched (resuming after `resumeDelayMillis`), under reduced motion, or under TalkBack touch exploration, and emitting normalized slide progress via `OnAutoPlayProgressListener` for segmented progress bars.

Foldable posture support uses immutable host-local `FoldHingeBounds` supplied through `AbstractAdapterView.setFoldHingeBounds(FoldHingeBounds)`. In a vertical `GridLayoutManager` with at least two lanes and a separating vertical book hinge (`isVerticalHinge() && isSeparating()`), `FoldHingeBounds.computeLeftLaneCount(hostWidthPx, laneCount)` partitions lanes proportionally across the left and right panes (keeping at least one lane in each non-empty pane), and `GridLayoutManager` measures and places tiles strictly inside each pane's padded bounds (`leftPaneWidth` and `rightPaneStart`) so grid cells never straddle the physical hinge.

To preserve reading stability when feeds prepend new items at index `0`, `AbstractAdapterView.setPrependAnchorPolicy(PrependAnchorPolicy)` (`DEFAULT`, `MAINTAIN_VIEWPORT_ANCHOR`, `PIN_TOP_IF_AT_TOP`) pairs with `setOnPrependAnchorListener(OnPrependAnchorListener)`. Under `MAINTAIN_VIEWPORT_ANCHOR`, `LayoutManager` keeps the anchored visible item's exact pixel edge frozen across top prepends—retaining contiguous drawn cells in place via `retainDrawnWindow()` or remapping `mUpdateAnchor` across structural rebuilds—and reports the prepended count via `OnPrependAnchorListener.onItemsPrepended(prependedCount, 0)`. Under `PIN_TOP_IF_AT_TOP`, prepends that arrive while the viewport is already anchored at index `0` at or past start padding pin the viewport to the new index `0` to reveal freshly arrived items, while scrolled-down viewports hold the anchored item's pixel edge frozen and notify the listener.

`GridPatternLayoutManager` walks the adapter through the group
definitions in order, so a pattern of "one hero, two small" followed by
"three small" repeats every five items. With no definitions it degrades to a
plain list: the manager builds one group of a single one-by-one item when it
is constructed, in the orientation its attributes give, and resolves every
cell through it, the cells a layout draws and the item a jump measures before
it is drawn alike. The view then behaves exactly as it would given that one
definition (`noDefinition_vertical_firstLayout_isTheLayoutOfOneOneByOneDefinition`,
`noDefinition_vertical_everyDrawnCell_isBuiltFromTheOneHeldDefinition`,
`noDefinition_verticalCenterSnap_setSelectionOffScreen_landsWhereOneOneByOneDefinitionLands`),
and so does a view whose definitions were cleared before its first layout
(`clearedDefinitions_verticalStartSnap_setSelectionOffScreen_landsWhereOneOneByOneDefinitionLands`).

Clearing a drawn pattern preserves the first drawn adapter position. The
manager discards the old groups, children and recycled views, then lays out
the fallback from that position with its own item measurements.

The group's scrolling bounds run from its stored layout origin to the farthest
edge of an item drawn in that group. This includes blank leading rows and
columns and leaves out missing items in a partially filled final group.
Measurement, positioning and jumping read the same pixel geometry from the
group definition. The usual calculation fits whole grid units and spacing
across the viewport. When that would leave less than one pixel per unit,
the layout divides the available breadth in proportion to the grid coordinates.
It rounds an item's leading edge down and its trailing edge up. The scroll
unit has a one-pixel minimum. Both axes bound the item's resulting coordinates
to the range that Android can report through `View.getMeasuredWidth()` and
`View.getMeasuredHeight()`. An item beyond the last measurable pixel occupies
that last pixel. Items whose grid extents overflow a signed integer are
ignored when added. Empty definitions report `-1` for their first and last
positions.

An item definition that starts above or left of its group, or spans less than
one unit, never enters a group.
`GridPatternGroupDefinition.addGridPatternItemDefinition`, which the constructor
calls for each item in turn, skips an item whose top or left is below zero, even
one that reaches into the group such as `(-1, 0, 2, 1)`, an item whose height
or width is below one, and a `null` item, so a group's items, its count of them
and its extent in grid units are those of the items it keeps, and a group given
such an item lays out exactly as it would without it
(`anItemWithNoHeightBeforeTwoItems_verticalStartSnap_runsLikeTheTwoItems`,
`anItemReachingLeftOfTheFirstColumnBeforeTwoItems_verticalStartSnap_runsLikeTheTwoItems`,
`anItemWithANegativeLeftAddedAfterTwoItems_horizontalStartSnap_runsLikeTheTwoItems`,
`aNullItemBetweenTwoItems_verticalStartSnap_runsLikeTheTwoItems`,
`aGroupDefinitionBuiltFromAListWithANullItem_holdsOnlyTheOtherItems`). A
definition built from a `null` list holds no items
(`aGroupDefinitionBuiltFromANullList_vertical_holdsNoItems`).
A grid unit across the breadth is the breadth, less the spacing between units,
divided by the group's extent across it, so a group whose extent across the
breadth came to zero used to divide by zero on the first layout; an item of no
or negative height or width used to be drawn with no size or with inverted
bounds, and one with a negative top or left above or before its group. Under
circular scroll without cell spacing, a lone item whose cells came to no size or
a negative one along the scroll axis used to hang the first forward drag, the
fill in `layoutCells` never reaching the end of the view
(`aGroupOfAnItemWithNoHeight_verticalCircularWithoutSpacing_dragsForwardInTimeLikeNoDefinition`).
An item one unit high or wide, on the first row or in the first column, is
drawn on the cells it names as before
(`anItemOneCellHighBesideAnItemAtTheOrigin_verticalStartSnap_isDrawnOnTheGridCellsItNames`,
`anItemInTheFirstColumnBesideAnItemAtTheOrigin_horizontalStartSnap_isDrawnOnTheGridCellsItNames`).
A group whose items are all skipped has none, and is ignored like any group
with none (`aGroupOfAnItemWithNoHeightAddedToTheView_horizontalStartSnap_runsLikeNoDefinition`).
The public constructor walks a snapshot of the list it is given, taken after
its `null` check, because `addGridPatternItemDefinition`'s check runs the
items' getters. Walking the caller's list itself, it threw
`ConcurrentModificationException`, from `GridPatternView`'s
`addGridPatternGroupDefinition` and `add` too, when an item's getter added to
the list or cleared it: from an item before the last on API 35 and 36, and
from any item on the JVM. A removal threw on API 35 and 36 too unless the last
item made it; on the JVM, one made by the second-to-last item ended the walk
early instead, and the group lacked the list's last item: the one removed, or,
when the item removed itself or an earlier one, one still in the list. A
getter that replaced a later item threw nowhere, and the walk built the
replacement into the group. Whatever a getter does to the list now, the group
holds exactly the items the list held at the start, each checked as any item
is, as it already did on API 35 and 36 when the last item made the change
(`anItemGrowingItsListWhileItsGroupIsBuilt_vertical_leavesTheGroupHoldingTheItemsTheListHeldAtTheStart`,
`anItemShrinkingItsListWhileItsGroupIsBuilt_vertical_leavesTheGroupHoldingTheItemsTheListHeldAtTheStart`,
`anItemRemovingAnEarlierItemFromItsListWhileItsGroupIsBuilt_vertical_leavesTheGroupHoldingTheItemsTheListHeldAtTheStart`,
`anItemReplacingALaterItemInItsListWhileItsGroupIsBuilt_vertical_leavesTheGroupHoldingTheItemsTheListHeldAtTheStart`,
`theLastItemClearingItsListWhileItsGroupIsBuilt_vertical_leavesTheGroupHoldingTheItemsTheListHeldAtTheStart`,
`anItemReplacingALaterItemInItsListWhileTheViewTakesIt_verticalStartSnap_runsLikeTheListAsAdded`),
and a plain list is held exactly as given
(`aGroupDefinitionBuiltFromAPlainList_vertical_holdsExactlyItsItems`).

A group definition with no items is never admitted. The layout manager's
`addGridPatternGroupDefinition` and `setGridPatternGroupDefinitions` skip it,
and `GridPatternView`'s `addGridPatternGroupDefinition` and `add` hand their
groups to the first, so a view given only empty groups is a view with no
definition (`anEmptyGroupAddedToTheView_verticalStartSnap_runsLikeNoDefinition`,
`aListOfAnEmptyGroupSet_verticalStartSnap_runsLikeNoDefinition`), and an empty
group among others is as though it had not been added
(`anEmptyGroupBetweenTwoGroups_verticalStartSnap_runsLikeTheTwoGroups`). Every
admitted group therefore holds at least one item, which every division by the
items in one repetition and every walk through the groups relies on, and so do
both fills in `layoutCells`: each stops when it runs out of room, out of
positions, or into a position already drawn, and a cell of an empty group takes
no room and draws no position. With an empty group first, before another group,
and no cell spacing, the fill before the first cell under `center` or `end`
snap never stopped, and in most patterns neither did the fill after it under
circular scroll
(`anEmptyGroupBeforeAGroup_verticalCenterSnapWithoutSpacing_laysOutInTimeAndRunsLikeTheGroupAlone`,
`anEmptyGroupBeforeAGroup_verticalCircularWithoutSpacing_laysOutInTimeAndRunsLikeTheGroupAlone`).
Whether the fallback is in use is read off the admitted list being empty rather
than kept in a flag beside it, and the count of items in one repetition changes
only where the list does, so the two cannot disagree:
`setGridPatternGroupDefinitions` given an empty list, or `null`, empties both
and the view falls back
(`aNullListSetAfterAGroup_verticalStartSnap_runsLikeNoDefinition`).

The layout manager admits a copy, not the caller's definition or items. Both
`addGridPatternGroupDefinition` and `setGridPatternGroupDefinitions` admit a
copy made by a protected `GridPatternGroupDefinition` constructor, which takes
the layout manager's orientation, reads the four values of each item in the
group's own list once into a plain `GridPatternItemDefinition`, skipping a
`null` put into that list directly, and replays the plain items through
`addGridPatternItemDefinition`, so the copy is checked, counted and measured on
the values as admitted, like any group
(`anUndrawableItemPutIntoTheItemsOfAGroupBeforeItIsAdded_verticalStartSnap_runsLikeTheGroupWithoutIt`,
`theSecondItemRemovedFromTheItemsOfAGroupBeforeItIsAdded_verticalStartSnap_runsLikeTheFirstItemAlone`).
Admission runs the items' getters, so it walks a snapshot of each list: the
copy, of the group's list as the copy begins, and
`setGridPatternGroupDefinitions`, of the list of groups as it is called, so an
item whose getter grows either list neither changes what is admitted nor makes
admission throw
(`anItemGrowingTheItemsOfItsGroupWhileTheGroupIsAdded_verticalStartSnap_runsLikeTheGroupAsAdded`,
`anItemGrowingTheListOfGroupsWhileTheListIsSet_verticalStartSnap_runsLikeTheListAsSet`).
The engine holds only its copies, so a later change to the definition, by
`addGridPatternItemDefinition` or through the live list
`getGridPatternItemDefinitions` returns, or to one of its items, through a
`GridPatternItemDefinition` subclass whose getters change, changes nothing. Such
a change used to put the layout out of step with what admission had counted:
with an item added the fill stopped after the first group, with the list
cleared the first layout threw from `getCellPosition`, an item grown across the
breadth was drawn past the view, one moved out of its cell was drawn outside it,
and a lone item that lost its height, under circular scroll without cell
spacing, hung the first forward drag
(`anItemAddedToAGroupAfterItIsAdded_verticalStartSnap_runsLikeTheGroupAsAdded`,
`theItemsOfAGroupClearedAfterItIsAdded_verticalStartSnap_runsLikeTheGroupAsAdded`,
`anItemGrowingAcrossTheBreadthAfterTheViewTakesIt_verticalStartSnap_runsLikeTheItemAsAdded`,
`anItemMovingBeforeItsGroupAfterItIsAdded_verticalStartSnap_runsLikeTheItemAsAdded`,
`anItemLosingItsHeightAfterItIsAdded_verticalCircularWithoutSpacing_dragsForwardInTimeLikeTheItemAsAdded`).
The copy reads the group's own list, not its getter, so a subclass whose
`getGridPatternItemDefinitions` returns other items is admitted with the items
it holds
(`aGroupSubclassReturningOtherItems_verticalStartSnap_runsLikeTheItemsItHolds`),
and the engine calls no method of a subclass at all.
A pattern changes only when its group is admitted again
(`aGroupChangedAndThenSetAgain_verticalStartSnap_runsLikeTheChangedGroupSet`).
A copy of `null` is an empty group in the orientation it is given
(`aGroupDefinitionCopiedFromANullGroup_holdsNoItems`,
`aGroupDefinitionCopiedFromANullGroup_vertical_ordersItsItemsForVerticalScroll`,
`aGroupDefinitionCopiedFromANullGroup_horizontal_ordersItsItemsForHorizontalScroll`),
and admission ignores an empty copy, so a `null` group is skipped by the same
check as a group with no items
(`aListOfANullGroupBetweenTwoGroupsSet_verticalStartSnap_runsLikeAListOfTheTwoGroupsSet`),
and so is a group whose live list holds only a `null` put there directly
(`aNullItemPutIntoTheItemsOfAnEmptyGroupBeforeItIsAdded_verticalStartSnap_runsLikeNoDefinition`).

The copy is made in the layout manager's orientation whatever orientation the
group was built for, and orders its items for that orientation
(`aGroupDefinitionCopiedForVerticalScrollFromOneBuiltForHorizontal_ordersItsItemsForVerticalScroll`,
`aGroupDefinitionCopiedForHorizontalScrollFromOneBuiltForVertical_ordersItsItemsForHorizontalScroll`),
so every definition the engine holds is in the one orientation its cells are
laid out in. A definition's orientation sets its grid unit, the spacing before
its items and the order of their first and last positions, and the layout
manager's sets the cell and the items' sizes, so while the copy kept the group's
own orientation, a group built for the other one took its unit across its own
breadth, the view's length along the scroll axis, and two one-by-ones each
spanned the view along it. Such a group now lays out exactly like the same items
built for the view, added or set, wherever it stands among the groups
(`aGroupBuiltForTheOtherOrientationAdded_verticalStartSnap_runsLikeTheGroupBuiltForTheView`,
`aGroupBuiltForTheOtherOrientationSetBeforeAGroupBuiltForTheView_horizontalStartSnap_runsLikeTheTwoGroupsBuiltForTheViewSet`).
`GridPatternView` builds every group in its own orientation, so only a group
given to the layout manager directly, or by a view subclass that reaches it,
can be built for the other. The copy is made once, when the group is admitted;
a fill reads its list in place.

A cell's views sit at the grid offsets their item definitions give, measured
from the cell's start; the start already carries the view's start padding, so
the pattern adds nothing for padding of its own
(`gridPatternCenterSnap_withPadding_centresTheCellInsideThePadding`).

## Snapping

`snapposition/` holds one strategy per `parchment_snapPosition` value. Each answers
two questions for a cell: where it should sit when snapped, and how far
the content must move to get it there. `SnapPositionSelector` picks the strategy
once from the attributes and `LayoutManager` holds it as `mSnapPositionInterface`;
`onScreen` is the default for a view inflated from XML, `center` for one
built in Java, and neither moves content on its own.

A strategy answers both from one private `getSnappedCellStart`: the snap
distance is that start minus `getCellStart`, the backward draw limit is that
start, the forward draw limit is that start plus `getCellSize`, and
`getAbsoluteSnapPosition` is that start. Deriving all four from one number is
what makes a snap target reachable. The draw limits are what stop a scroll, so
if the start a snap asks for is not the start the clamp allows, the clamp puts
the content back, the stop asks for the distance again, gets the same answer,
and the view snaps forever without moving
(`gridPatternCenterSnap_onceTheCellIsCentred_asksForNoFurtherMovement`).

Two things used to break that. Measuring the cell's representative view rather
than the cell holds only while that view is exactly as big as its cell, which
is true of `ListView`, whose cell is the view, and of `GridView`, whose
representative is the row's tallest view and so is what sets the row's size,
but false of a `GridPatternView` pattern with more than one row. And writing
the same halved quantity twice does not survive integer division: `center`'s
target `(size - cellSize) / 2` and its old forward limit `(size + cellSize) / 2`
truncate opposite ways once a cell is larger than the viewport, so a cell
larger by an odd number of pixels was one pixel out of reach in every view
(`centerSnap_cellTallerThanTheViewportByAnOddNumberOfPixels_settles`).

`parchment_scrollWithinContent` is a fifth strategy rather than a branch:
`ScrollWithinContentSnapPosition` wraps the `start`, `end` or `center` strategy,
and `SnapPositionSelector` picks it once from the attributes the way
`PageIntervalSelector` picks a paging mode. `onScreen` already keeps the content
inside the view, and circular scrolling has no ends, so neither is wrapped. The
wrapper's draw limits are the content's ends alone — the first cell's start never
inside the start edge, the last cell's end never inside the end edge — so a cell
larger than the view can be dragged to either of its own edges
(`startSnap_scrollWithinContent_lastCellLargerThanTheView_itsEndIsReachable`).
When the whole content is drawn and fits the view, both limits pin it where the
wrapped strategy would put a single cell of the content's size, so the two
cannot disagree and push the content back and forth.

The rest positions under the flag are the cells at the snap position and the two
bounds, whichever is nearest. The wrapper clamps each cell's snap distance to
what the bounds allow, and `getCellSettleDistance` answers with the magnitude of
that clamped distance, which is what `LayoutManager.getNearestCellIndexToSnapPosition`
ranks by; `getCellDistanceFromSnapPosition`, the unclamped distance, only breaks
ties. At a bound every cell whose snap point lies beyond it has a settle distance
of zero, so the bound is a rest: a fling, a page or a tap that runs into it stops
there and asks for nothing further, whether or not the cells tile the view
(`startSnap_scrollWithinContent_heldAtTheEndBetweenCellStarts_restsAtTheEnd`,
`listStartSnap_scrollWithinContent_cellsThatDoNotTileTheView_afterAFlingToTheEnd_restsAtTheContentEnd`).
The tie-break is what `parchment_selectOnSnap` needs: it selects the cell that
would have snapped there, the nearest of the cells the bound holds short of
their snap point
(`endSnap_scrollWithinContent_heldAtTheStartBetweenCellEnds_selectsTheCellNearestTheEndThatRestsThere`).
That is why the wrapper's methods take the drawn cells: the bounds are measured
from the first and last of them when they are the adapter's first and last.
A cell larger than the view is the exception to the rest rule: the bound lets it
be dragged to either of its own edges, but its snap point lies inside the bound,
so on release it snaps back there, the convention `onScreen` already has
(`startSnap_scrollWithinContent_lastCellLargerThanTheView_releasedAtItsEnd_restsAtItsStart`).
`getFlingSnapAdjustment` is left alone: it retargets a fling onto a cell's snap
point, extrapolating past the drawn cells, so a fling aimed beyond the bound is
stopped by the bound rather than decelerating onto it, and settles there. Paging
is measured from the anchor's unbounded snap point, `getUnboundedSnapToPixelDistance`,
not the clamped one: from an end the anchor is a cell held short of its snap
point, and measuring from where it is held would page back past the cell the
gesture came from
(`viewPagerGesture_scrollWithinContent_backFromTheContentEnd_returnsToTheCellItCameFrom`).
A jump, `setSelection` or a data set change, puts the incoming cell where the
outgoing nearest cell is, which is its snap point only at an unbounded rest;
`jumpToPosition` therefore adds what the bound withheld from the outgoing cell,
its unbounded snap distance less its reachable one, which is zero everywhere but
at a bound, and lets `correctOverScroll` clamp the result when the incoming
cell's snap point lies beyond the bound
(`startSnap_scrollWithinContent_setSelectionFromTheEndBound_putsTheCellAtTheStart`).

A frame the clamp holds stops the animation and selects, under
`parchment_selectOnSnap`, after the frame is laid out rather than inside the
clamp: the stop hands off to a snap, and a snap measured before the correction
is applied would be measured from where the cells were, not where they are, and
would move the content back off the bound
(`listStartSnap_scrollWithinContent_draggingFurtherIntoTheClamp_neverMovesBack`).
The cell selected is the cell nearest the snap position, not the held cell:
without the flag the two are the same cell, with it the held cell is at an edge
and another cell is at the snap position. `onScreen` has no cell to snap to and
keeps selecting the held cell. Content that fits the view is put in place by the
same correction on the first layout, so with `end` or `center` and the flag the
first layout already selects the cell at the snap position, as `onScreen` has
always done for short content
(`endSnap_scrollWithinContent_contentShorterThanTheView_selectsOnTheFirstLayout`).

A stop that is not held selects the cell the snap lands on, in `LayoutManager.snapTo`,
and only when the snap position is not shared. `isTheSnapPositionShared` counts
the drawn cells that are already at the snap position, a settle distance of zero
and a distance from the snap position of zero, the same two answers the ranking
uses; when more than one is there the snap lands on none of them and the stop
leaves the selection as it is. Under `start`, `end` and `center` at most one cell
can be at the snap position, so nothing changes. Under `onScreen`, which circular
scrolling uses by default (unless `parchment_alignCircularItems` is enabled), every cell fully inside the view is at the snap position, so a
stop selects only when one cell alone is there, the only cell that fits the view,
and a tap's selection survives its own snap; without the guard the first drawn
cell won the tie and overrode the tap (#62). A settle distance of zero alone
does not put a cell at the snap position: at a `parchment_scrollWithinContent`
bound the cells held short of their snap point settle where they are, but each
is still some distance from its snap point, so none of them is at the snap
position, nothing is shared, and a stop selects the nearest of them as before
(`startSnap_scrollWithinContent_heldAtTheEndBetweenCellStarts_snapToStillSelectsTheCellNearestTheStart`).
The predicate runs at stops and on a layout pass at rest, never on an animation
frame, and touches neither the snap geometry nor the clamp path
(`circularScroll_selectOnSnap_snapToWithSeveralCellsFullyOnScreen_keepsTheSelection`,
`circularScroll_selectOnSnap_snapToWithOneCellFullyOnScreen_selectsIt`,
`circularScroll_withSelectOnSnap_aTapOnACellPartlyOffScreen_snapsItOnAndKeepsItSelected`,
`circularScroll_withSelectOnSnap_cellsTheSizeOfTheView_aFlingSelectsTheCellItSnapsOn`).

When a snapped cell contains multiple items, selection stays on the currently
selected item if it belongs to that cell. Otherwise the cell's representative
becomes selected. Selection while scrolling uses the effective snap position:
default circular scrolling uses `onScreen`, so the first fully visible cell does not
override a tap on each frame. Programmatic selection wraps on a circular view
and clamps on a finite view before the adapter is asked for a child.

Tapping a cell snaps that cell, not the view that was tapped:
`LayoutManagerBridge.onSingleTapUp` consults `LayoutManager.shouldSnapOnTap()`,
finds the cell holding the tapped view, and asks for that cell's distance, so a
tap and the settle that follows it agree on where the content stops. Callers can
override tap alignment independently of drag/fling snapping via
`AbstractAdapterView.setTapToSnapEnabled(boolean)` / `isTapToSnapEnabled()`
(defaulting to `parchment_snapToPosition` when not explicitly set).

With `parchment_snapToPosition` enabled, the animator selects a target when the fling starts.
`LayoutManager.getFlingSnapAdjustment` takes the distance the fling would
travel, finds the cell that would land nearest the snap position (walking
the visible cells, and extrapolating with the edge cell's size plus spacing
when the end lies beyond them, never past the first or last cell unless
scrolling is circular), and the animator moves the fling's end point there.
`AbstractAdapterView.setMaxFlingItems(int)` / `getMaxFlingItems()` caps that
snap fling target to at most `maxItems` cells from the snap-nearest anchor cell
(`0` means unbounded) without requiring ViewPager mode, and
`AbstractAdapterView.setMaxSnapDurationMillis(int)` / `getMaxSnapDurationMillis()`
bounds `ScrollAnimator`'s snap-settling duration within
`[ScrollAnimator.MIN_SETTLE_DURATION_MS, ScrollAnimator.MAX_SETTLE_DURATION_MS]`
(`50..1000 ms`, default `500 ms`). For a built-in pattern snapping to an alignment point, the animator compares
the native fling duration with the density-based deceleration time to the
selected endpoint. It uses the shorter motion. A farther target keeps the
native spline when that spline arrives sooner. Lists, ordinary grids and
custom layouts retain their existing fling timing. At rest the layout checks
alignment again against the current cell sizes.

For free-scrolling collections that want gentle capture near reading lines,
`AbstractAdapterView.setMagneticSnapPolicy(MagneticSnapPolicy)` installs an
immutable `(captureRadiusPx, escapeVelocityPxPerSec)` rule evaluated by
`AdapterAnimator` on drag releases (`shouldCapture(candidate, 0f)`) and fling
launches (`evaluateTarget()` / `selectCandidateTarget()`): velocity-compatible
candidates within the inclusive capture radius at or below the escape velocity
settle onto the snap point, while fast flings, out-of-range landings, and
opposing-direction candidates continue free scrolling without reversing motion.
On foldable displays, `SnapAlignment.forHinge(FoldHingeBounds, hostWidthPx, hostHeightPx)`
(delegating to `FoldHingeBounds.snapAlignmentForHinge()`) computes a hinge-safe
reading line—centering on the upper pane for horizontal tabletop hinges or the
larger pane (left on equal splits) for vertical book hinges, falling back to
`SnapAlignment.CENTER` when no hinge is active. On `MaskedCarouselView`, opt-in
focal snapping (`setFocalSnapEnabled(boolean)`) routes drag releases
(`MaskedCarouselLayout.getFocalSnapDistance()`) and flings
(`getFocalFlingSnapAdjustment()`) onto the nearest reachable focal scroll offset
from `CarouselGeometry` across both finite and circular carousels, and cooperates
with `MagneticSnapPolicy` through `getMagneticSnapAdjustment()`.

## Scrolling to a position

`smoothScrollToPosition` is a fling that knows where it is going. It runs
through the same objects a fling does — `AdapterAnimator` owns the policy,
`ScrollAnimator` the curves, `LayoutManager` the geometry — and it comes to
rest the way a fling does, so everything that shapes a fling shapes it: the
draw limits, `parchment_scrollWithinContent`, circular wrapping, padding,
`parchment_selectOnSnap`, the scroll listener.

It has two legs. When the target cell is drawn, the animator *lands*: one
decelerating scroll of exactly the cell's bounded snap distance, the number
`SnapPositionInterface.getSnapToPixelDistance` answers, so under
`parchment_scrollWithinContent` a cell the bound holds short of its snap point
decelerates onto the bound and rests there
(`smoothScrollToPosition_scrollWithinContent_toACellHeldShortOfItsSnapPoint_restsAtTheBound`).
When it is not, the animator *seeks*: a linear scroll toward the target by an
estimate, and in the frame the target is laid out `onFrameLaidOut` hands off to
the landing measured from where the cell actually is
(`smoothScrollToPosition_theFrameTheTargetIsDrawn_handsOffToTheLandingInThatFrame`).
The seek is linear because its length is a guess: a decelerating curve would
have to know its end, and the estimate is only ever as good as the edge cell it
was made from. The landing is not capped at half a second the way a snap is,
because the two legs must meet at one speed: the landing's duration is the
seek's time for the same distance divided by `LANDING_TIME_RATIO`, and with a
`DecelerateInterpolator` whose curve starts twice as steep as a straight line
that ratio is one half, so the landing's first frame moves as far as the
seek's last (`landBy_startsAtTheSeekSpeed`). Both legs run at
`SCROLL_TO_POSITION_MILLISECONDS_PER_INCH`, RecyclerView's programmatic speed
and four times a snap's.

The estimate is `LayoutManager.getScrollToPositionDistance`: the edge cell's
snap distance plus the gap between the edge cell's start and
`getCellStartAtIndex` for the target's index, which extrapolates with the edge
cell's size plus spacing and is what paging already uses
(`centerSnap_scrollToACellBeyondTheDrawnCells_extrapolatesWithTheLastCellSize`).
The seek is given more than the estimate: `getSeekDistance` adds one viewport,
the seek's *runway*, in the direction of travel
(`seekDistance_isTheEstimatePlusAViewportInItsDirection`). The seek distance
is only an upper bound, because the landing takes over the moment the target
is drawn, and a bound with room to spare is what keeps the motion even: a seek
that ran exactly to its estimate would finish part-way through a frame
whenever the estimate was short, and the frame that restarted it would move
only the remainder. A running seek is never re-targeted — `ScrollPhysics.setFinalOffset`
rescales the whole curve and would jump — but `continueTheSeek` starts a fresh
seek from where the content is whenever less than a viewport of runway is
left, so a seek whose estimate was short by any amount (cells larger than the
edge cell it was extrapolated from, a `GridPatternView`'s taller groups) runs
on at the same speed without a short frame
(`smoothScrollToPosition_aSeekThatEndsShortOfTheTarget_seeksAgainWithoutStopping`,
`smoothScrollToPosition_aReSeek_keepsEveryFrameMovingAFullStep`). The runway
is never applied, though: a frame can carry the scroller any distance — on a
real framework a stalled main thread hands one frame the whole seek — so
`computeScrollOffset` caps each seek frame's step at
`LayoutManager.getSeekStepLimit`. For a drawn target that is its exact snap
distance. For an undrawn one it is the nearer of two distances: the
extrapolated distance to its snap point, and the distance that keeps the
edge drawn cell on screen — the last cell's end brought to the start edge
when seeking forward, the first cell's start brought to the end edge when
seeking back. The bound this gives is what makes a stalled frame safe: the
edge cell stays drawn, so `mCells` is never emptied and a seek frame can
never reach `resetWhenNoCellsAreDrawn`, which would zero the frame and stop
the animator at a reset with nothing reported; and since the target lies
beyond the edge cell, it can never be carried off the far side of the view —
at worst a stalled frame moves about one viewport and the next frames catch
up at the seek's speed
(`smoothScrollToPosition_aFrameThatWouldPassTheTarget_keepsTheEdgeCellDrawnAndLandsWithoutComingBack`,
the `…_stalledSmoothScrollsThereAndBack_neverResetTheContent` set). The
extrapolated half of the cap is exact for uniform cells, where no frame can
reach past the snap point
(`smoothScrollToPosition_onScreen_aFrameThatWouldPassTheTarget_restsWithItAtTheEdgeItCameFrom`,
`listOnScreenSnap_smoothScrollWhoseFrameCarriesTheWholeSeek_settlesWithItsEndAtTheViewEnd`);
where the cells beyond the drawn run are smaller than the edge cell it runs
long by their difference, and a stalled frame can carry a drawn target past
its snap point by that much. `layout` therefore holds a seek target the way
it holds the content bounds: the `Animation` carries the target while the
animator seeks, and `holdTheSeekTarget`, after the over-scroll correction,
measures the drawn target from its real cells and applies the same
correction when the frame's displacement has taken it past its snap point,
so the frame ends on the snap point rather than beyond it and nothing is
reversed in the frames that follow
(`gridPatternEndSnap_smoothScrollWithEveryFrameDoubled_restsOnTheTargetWithoutAReversal`,
`gridPatternCenterSnap_smoothScrollAcrossManyGroupsAfterAStall_restsOnTheTargetAndReportsSettlingThenIdle`).
What is guaranteed, then: uniform cells land exactly however large the
frame, an `onScreen` target at the edge it came from; non-uniform cells never
leave the view, never reset, and a frame that overshoots is held at the snap
point in that same frame, which under `onScreen` is wherever the cell is
whole on screen, edge-aligned only when the cells are uniform. When no cell is
drawn to measure from, after a jump or a detach, the frame applies nothing:
the layout
that follows drops or redraws it at the offset it kept, and `continueTheSeek`
then sees the scroller spent and seeks again from a measured position with
the cap in force, rather than applying a stalled scroller's whole runway
blind and stepping back a viewport
(`reattachingMidSeekAfterAStall_neverStepsBackAndLandsExactly`). Every re-seek
moves at least one cell's step toward a target inside the adapter, so it ends;
and as a safety net against any clamp the animator cannot see, a seek frame
that asked for movement and was refused entirely by the layout rests rather
than asking for another frame forever
(`smoothScrollToPosition_aSeekFrameTheLayoutRefuses_restsInsteadOfSeekingForever`).
The target's cell index is `getCellIndexOf`, a dispatcher over the linear and
the circular case: linear is the position less `mStartCellPosition`; circular
is the index forward from the drawn cells, and for an undrawn cell
`getScrollDistanceTheShorterWayRound` extrapolates both ways round and takes
the shorter in pixels, forward on a tie, because a tie in cells can be the
longer path when the drawn run sits off the viewport edge
(`circularScroll_theShorterWayInPixels_wins`, `circularScroll_aTie_goesForward`).
Nothing per frame allocates: the index is arithmetic, and no viewport position scan is needed.

The seek is a state of its own, `seekingTo`, because `onFrameLaidOut` has to
ask a different question of it: not "has the scroller finished?" but "is the
target drawn yet, and if not, has the estimate run out?" `ScrollState.from`
maps it to `settling`, and the seek-to-landing handoff is settling to
settling, so a listener hears one `settling` and one `idle`
(`aSmoothScrollToPositionFromRest_reportsSettlingThenIdleOnceEach`). The
landing reuses `animatingTo` and ends through the ordinary stop: the residual
snap the stop asks for is zero by construction, so it rests without a snap
(`smoothScrollToPosition_theLandingEndsOnTheTargetsSnapPoint_andRestsWithoutASnap`),
and `parchment_selectOnSnap` selects the cell at the snap position there. That
selection used to be reported only by the next layout's `onViewsDrawn`, which
a landing never produces and which a fling retargeted onto a snap point never
produced either, so `AbstractAdapterView.layoutFrame` now asks the layout
manager to report the selection whenever a frame ends at rest; it does so
before that frame's own `onScrolled` and `onScrollStateChanged`, so an item
listener that reads the scroll state sees the state the frame started with
(`smoothScroll_withSelectOnSnap_selectsTheTargetOnce`,
`aFlingThatEndsOnASnapPoint_withSelectOnSnap_reportsTheSelectionWithoutALayoutPass`). A target already at
its snap point is a no-op from rest: no state change, no frame, no animation
id (`smoothScrollToPosition_toTheCellAlreadyAtTheSnapPosition_changesNoStateAndRequestsNoFrame`).

The ViewPager page clamp used to hold every animation to one page, whatever
started it: `getOverDrawAdjust` refuses a frame once the animation's running
displacement passes the page distance, for any animation id. A programmatic
scroll across three pages would land one page on. `Animation` now records
whether it was started by a gesture — `AdapterAnimator.State` says which
states a finger starts, and `moveToState` passes that into `newAnimation` —
and `LayoutManager.layout` keeps the flag with the id, so the clamp applies to
a gesture and not to a smooth scroll (`aProgrammaticAnimation_isNotHeldToOnePage`,
`aDrag_isStillHeldToOnePage`). A pager fling is already a snap of exactly one
page, so no gesture changes. `moveToState` takes a new `Animation` not only
when leaving rest but whenever the gesture flag changes hands, because a
smooth scroll started during a page fling or a drag-release snap would
otherwise keep the gesture's id, be held to its page, and, since a seek ends
only when its target is drawn, ask for a frame forever
(`smoothScrollToPosition_duringAPageFling_takesAnAnimationOfItsOwnAndCrossesThePages`,
`viewPager_smoothScrollDuringAPageFling_landsOnTheTargetWithOneSettling`). The next gesture takes a new id and measures its
page from wherever the scroll rested
(`aDragAfterAProgrammaticScroll_pagesFromWhereItRests`).

A jump ends a running animation. `setSelection` and a data set change move
`mOffset` outside the animator, which used to carry on regardless: a fling
interrupted by `setSelection` ran on from the jumped offset, and a seek would
have kept seeking a target the jump had already put in place. The jump's
geometry is left alone — `jumpToPosition` puts the incoming cell where the
outgoing one *is*, which at rest is its snap point and mid-animation is
wherever the animation had got to — so the stop cannot run at the jump: the
jump has just emptied `mCells`, and a stop measured then would answer zero
without looking and rest off the snap point. The jump sites instead record
that a stop is owed, and `layout` performs it after `layoutCells` and the
over-scroll correction of the pass the jump asked for, where the stop's snap
measures the cells where they are and starts the residual snap in that same
pass. That pass applies no displacement of the animation it is about to stop:
the jump supersedes the frame, and a frame step laid over the jumped offset
would only be snapped back again. A drag is not an animation: while a finger
is down the owed stop is dropped and the frame's drag displacement applied, so
a jump under the finger leaves the drag to the finger exactly as before
(`setSelectionDuringADrag_leavesTheDragToTheFinger`,
`aDataSetChangeDuringADrag_leavesTheDragToTheFinger`). When the jump's pass
also runs into the clamp, the jump's stop wins and releases the held cell, so
the pass stops once. Under `parchment_selectOnSnap` a jump that lands
mid-animation reports its selection where the cell is at the jump, and the
residual snap then moves it the last few pixels; main did the same with the
fling still running.
A fling's settling runs into the snap's settling, so a listener hears one
`settling` and one `idle`, and the cell rests at its snap point; at rest the
residual is zero and nothing moves or is reported
(`setSelectionMidFling_restsAtTheJumpAndReportsIdle`,
`aDataSetChangeMidFling_restsAtTheJumpAndReportsIdle`,
`setSelectionMidSmoothScroll_restsAtTheJumpAndReportsIdle`,
`setSelection_atRest_runsNoFrameAndReportsNothing`). `setAdapter` is not a
jump; a smaller adapter set mid-seek is met by the seek re-clamping its target
to the adapter on every frame
(`smoothScrollToPosition_thenASmallerAdapterIsSet_restsOnItsLastCell`), and an
empty one by the seek resting for want of a target
(`smoothScrollToPosition_thenAnEmptyAdapterIsSet_rests`). A touch ends a
smooth scroll the way it ends a fling: `onDown` stops it and the nearest cell
snaps (`smoothScrollToPosition_thenATouchDown_stopsAndSnapsLikeAnInterruptedFling`);
while a finger is down the call is ignored, because a seek frame under the
finger would fight the drag and churn the listener
(`smoothScrollToPosition_isIgnoredWhileTheFingerIsDown`). A frame of the seek
that reveals a larger cell under `wrap_content` posts the one `requestLayout`
the measure pass describes, the next animation frame yields to it, and the
layout pass carries the seek forward
(`smoothScroll_onAWrapContentViewThatRevealsALargerCell_stillSettlesOnTheTarget`).
A detach mid-scroll clears the cells and the posted frame; on re-attach the
layout pass redraws the cells from the kept offset and the seek resumes and
lands, since the target is still the target
(`reattachingTheViewAfterADetachMidSmoothScroll_resumesTheScrollAndLands`).

## Circular scrolling

`parchment_isCircularScroll` is handled entirely in `LayoutManager`: adapter positions
are wrapped modulo `getCount()` when cells are fetched, and the start/end
bounds that stop a normal scroll are disabled. The adapter sees only real
positions. By default (`parchment_alignCircularItems="false"`), the snap strategy
is `onScreen` whatever `parchment_snapPosition` declares, so under
`parchment_selectOnSnap` a stop selects only when one cell alone is fully inside
the view (`CircularScrollSelectOnSnapTest`). When `parchment_alignCircularItems="true"`
is set together with `parchment_snapToPosition="true"` (or a custom `SnapAlignment`
installed via `setSnapAlignment`), `LayoutManager` honors the configured
`parchment_snapPosition` (`start`, `center`, `end`) through `getEffectiveSnapPosition()`
or the custom reading line through `updateSnapStrategy()` across the seam;
`parchment_scrollWithinContent` remains off because circular scrolling has no ends. `GridLayoutManagerCircularScrollTest` covers the wrap points.

## ViewPager mode

`parchment_isViewPager` changes the gesture interpretation, not the layout: a
completed gesture advances one page in the fling direction, however far the
finger travelled. `parchment_viewPagerInterval` says what a page is. Zero, the
value an absent attribute already yields and the name `viewport` also resolves
to, pages by the run of cells that fit the viewport whole; a positive N pages
by exactly N cells.

`AdapterAnimator.onFling` asks `LayoutManagerBridge` for the distance instead
of handing the velocity to the scroller. What the scroller is handed is that
distance *minus* how far the gesture has already dragged the content, so the
finger and the animation together move exactly one page from where the gesture
started. That running total counts only movement the bounds actually allowed:
a frame the over-draw clamp refuses adds nothing to it, or a gesture held at
either end of the list would answer with the drag it was denied.

`LayoutManager` measures that distance in `layout`, only when
`parchment_isViewPager` is on, whenever a new animation id arrives and before
that frame's displacement is applied. A new id arrives when a gesture starts
and again on a layout at rest. If the finger lifts before its first drag frame,
`AdapterAnimator.onFling` asks the manager to measure the page immediately
from the drawn cells. The distance already dragged is then zero. If a drag
frame already measured this gesture, its anchor and applied displacement are
retained. A pager with no drawn cells returns zero. The calculation takes the
cell nearest the snap position as the anchor, and the distance is the gap
between the anchor's snapped start and the start of the cell the page lands
on, in each direction separately (`mViewPageDistanceForward` and
`mViewPageDistanceBack`). Measuring from starts rather than summing sizes is
what makes cells of different sizes page correctly and puts the landing point
on a cell boundary even when the gesture starts part-way through a cell.

Only the choice of landing cell differs between the two modes, so that choice is
all that a mode is. `pageinterval/` holds one strategy per mode, as
`snapposition/` holds one per snap position: `PageIntervalInterface` asks for the
cell index a page lands on in each direction, `CellCountPageInterval` answers it
by counting and `ViewportPageInterval` by walking the viewport.
`LayoutManager`'s constructor reads `parchment_viewPagerInterval` once, hands the
value to `PageIntervalSelector` to pick between the two, and keeps the answer as
`mPageIntervalInterface`. Nothing can set the interval afterwards, so choosing
once gives the same answer the old per-call branch gave. Both selections are small
public factories, `PageIntervalSelector` and `SnapPositionSelector`, so the tests
exercise the real choice instead of a copy of it.

`ViewportPageInterval` takes the anchor and the room a page has as parameters and
calls back into `LayoutManager` for the drawn cells and the cell spacing, the way
the snap strategies call back into it. `CellCountPageInterval` needs only the
interval it was built with and touches no cell. Neither is consulted per frame:
`setViewPageDistances` runs when a new animation id arrives, once per gesture.

`CellCountPageInterval` takes the cell `N` along from the anchor.
`ViewportPageInterval` walks out from the anchor while the next cell still fits
entirely inside the viewport, and lands on the first one that does not; a cell
larger than the viewport is simply the first cell that does not fit, which is
why it stays one cell per gesture without a special case. The walk mirrors
backwards, so a page back covers the run of cells that would fill one viewport
ending at the anchor. A page always advances at least one cell.

The room a page has is `maximumPageSize`: the distance from where the anchor
will sit once snapped to the end of the size inside the padding, not the whole
of that size. The two are the same only when the anchor snaps to the start
edge. With `center` or `end`, or with `onScreen` resting part-way through a
cell, the anchor sits further in and less of the viewport is left for the page,
so measuring against the whole size would count a cell that is only partly
visible and skip it for good.

Cells past the ends of the visible run are extrapolated from the edge cell's
size plus spacing and capped at the adapter's ends, the same way
`getFlingSnapAdjustment` extrapolates, so a gesture at the last cell asks for
no movement rather than running off the end. Circular scrolling lifts that cap
and the positions wrap, which is also why the cap is not what ends the walk:
the walk stops when the page no longer fits, and the guard that the next index
names a further cell is what stops it when the cap, a zero cell size or a
negative `parchment_cellSpacing` leaves the start where it was. Because the
extrapolation knows only the edge cell's size, a page back over cells that are
no longer drawn is exact only while those cells match it.

The snap position is *not* forced: `parchment_snapPosition` applies as it does
everywhere else (`onScreen` for a view inflated from XML), and the anchor is
found through the same `SnapPositionInterface` the snaps use, so paging works
from wherever a cell rests. It composes with `parchment_isCircularScroll`.

## Touch

`AbstractAdapterView.dispatchTouchEvent` gates passive or disabled hosts and
`mDiscardTouchUntilDown`, then routes touch input through a strict controller
priority chain before ordinary scrolling:

1. `GridPinchZoomController` (`onHostTouchEvent`) — intercepts multi-pointer
   pinch gestures on `GridView` and `MasonryGridView`, cancels collection touch,
   scales around the pinch focus, and morphs column tiers while re-anchoring the
   focal item.
2. `CardDeckTouchController` (`onHostTouchEvent`) — intercepts front-card 2D
   drag-to-peel with rotational torque, live underlying-card scaling, velocity-
   and distance-gated off-screen dismissal with a bounded `O(1)` undo ring,
   critically damped spring snap-back on cancel, and tap-background-card-to-focus.
3. `DragRangeSelectController` (`onHostTouchEvent`) — owns active long-press 2D
   lasso range selection over `CheckedItems` with VSync proximity-ramped edge
   auto-scrolling.
4. `ItemGestures` (`touch`) — handles drag-to-reorder and cross-axis swipe
   gestures.
5. Collection touch (`dispatchCollectionTouch`) — feeds
   `AdapterViewGestureDetector` and `ChildTouchGestureListener`, handles nested
   drag and opt-in touch prediction, hides motion-culled children around
   down/hover dispatch, and forwards keyboard meta modifiers for `CheckedItems`.

`AdapterViewGestureDetector` wraps `GestureDetector` and forwards the
`ACTION_UP`/`ACTION_CANCEL` the platform detector swallows.
`ChildTouchGestureListener` turns scrolls and flings into `AdapterAnimator`
state (`scrolling`, `flinging`, `snapingTo`, `animatingTo`, `jumpingTo`,
`seekingTo`, `notMoving`) and decides whether a child consumed the touch, so item
clicks still reach `OnItemClickListener` through `AdapterView.performItemClick`.

Opt-in tactile detents are driven by `HapticDetentController`, configured on
`AbstractAdapterView` via `setHapticDetentConfig(HapticDetentConfig)` (and
optionally overridden per `SectionScrubber`). `HapticDetentConfig` governs
per-category toggles (`SNAP_TICK`, `SCRUB_TICK`, and gesture detents), a minimum
cooldown interval (`DEFAULT_MIN_INTERVAL_MS = 28 ms`), and a velocity ceiling
(`DEFAULT_MAX_VELOCITY_PX_PER_SEC = 4500 px/s`). `HapticDetentController.trigger()`
gates `SNAP_TICK` and `SCRUB_TICK` detents against instantaneous velocity so fast
flings and rapid scrubs never buzz continuously, enforces the monotonic cooldown
across all `HapticDetentType` values (`SNAP_TICK`, `SCRUB_TICK`, `DRAG_START`,
`SWIPE_THRESHOLD`, `CONFIRM`, `REJECT`), and maps each semantic detent onto the
richest platform `HapticFeedbackConstants` available on API 34+ (`SEGMENT_TICK`,
`SEGMENT_FREQUENT_TICK`, `GESTURE_START`, `GESTURE_THRESHOLD_ACTIVATE`,
`CONFIRM`, `REJECT`), API 30+, or API 21+. Snap crossings in
`AbstractAdapterView`, scrub ticks in `SectionScrubber`, reorder/swipe gestures
in `ItemGestures`, and lasso selection in `DragRangeSelectController` all share
this controller.

By default (`isTouchPredictionEnabled() == false`), each accepted `ACTION_MOVE`
lays out synchronously so nested scrolling parents and legacy touch listeners
observe immediate per-event movement. When `setTouchPredictionEnabled(true)` is
enabled on a standalone collection without an active nested scrolling parent or
parallax scene host (`mSceneHost == null`), `AbstractAdapterView` requests
unbuffered touch dispatch via `requestUnbufferedDispatch(event)` (on
`ACTION_DOWN` when nested scrolling is disabled, or on the first `ACTION_MOVE`
after `NestedDrag.start()` confirms no nested parent), records all historical
and live single-pointer samples into `TouchPredictionController`'s 32-slot
zero-allocation ring buffer (using API 34+ `getHistoricalEventTimeNanos()` /
`getEventTimeNanos()` with API 21–33 millisecond fallback, plus lazy API 34+
`MotionPredictor` delegation for `TOOL_TYPE_STYLUS` with guaranteed
`MotionEvent.recycle()` in `finally`), feeds strictly advancing physical deltas
into `ScrollTrajectoryPredictor`'s 3-state Kalman filter (latching intra-VSYNC
confirmed direction flips via `consumePendingReversal()` so `AdjacentPrefetch`
never jams on 240 Hz reversals), and coalesces high-rate moves into a single
`layoutFrame` pass per VSYNC (flushing accumulated displacement and trimming
entering-edge guard cells on `ACTION_UP`, `ACTION_CANCEL`,
`requestDisallowInterceptTouchEvent(true)`, multi-pointer transitions, or
disable so zero drag pixels are lost, and clearing pending displacement on
`setAdapter()`, `swapAdapter()`, `notifyDataSetChanged()`, structural
`AdapterUpdate`s, `stopScroll()`, scene-host transitions, and detach). On each
drag VSYNC, `TouchPredictionController` computes a velocity-gated smoothstep
offset (`<= 150 dp/s` off, `150–450 dp/s` cubic ramp, `>= 450 dp/s` full) over a
horizon capped at `min(12 ms, 1.25 * frameInterval)` (synthesizing
`frameTimeNanos + frameIntervalNanos` on API 21–32, rejecting stale or
overflowing timestamps with `0f`, and tracking non-zero movement timestamps so
continuous 240 Hz zero-delta holds and hardware-suppressed silent holds clear on
the next VSYNC and stop scheduling), applies deceleration braking (`< 2 dp`
residual snap to `0f`) and instant micro-reversal zeroing, stages entering-edge
guard admission margins across `LayoutManager`, `GridPatternLayoutManager`,
`SpatialLayoutManager`, and `SectionDecorations`, and clamps strictly to
`LayoutManager.getRemainingDragHeadroomPx(physicalDirection)` (including
directional `isViewPager()` limits and single-short-item circular guards) so
finite edges never over-predict. Coalescing opts out on `ParallaxView` hosts,
nested scrolling parents, `requestDisallowInterceptTouchEvent(true)`,
multi-pointer input, and detached/passive views; visual prediction is
additionally zeroed on `MaskedCarouselView`, active `EdgeEffect`,
`ThermalGovernor.Tier.SEVERE`, boundary-clamped frames, stationary holds,
`stopScroll()`, adapter/structural changes, visibility loss, and detach.

## Focus, D-pad, gamepad, and 10-foot input

Native Parchment collections (`AbstractAdapterView`) and their `:parchment-compose-native` counterparts share a deterministic 10-foot focus and controller pipeline designed for Android TV, Google TV, keyboards, and Bluetooth/USB gamepads without depending on `androidx.leanback`:

- **Default `FOCUS_AFTER_DESCENDANTS` and `ListTabFocus`:** `AbstractAdapterView.initialize()` defaults `descendantFocusability` to `ViewGroup.FOCUS_AFTER_DESCENDANTS` whenever `android:descendantFocusability` is not declared in XML (avoiding `FOCUS_BEFORE_DESCENDANTS` traps on TV shelves while retaining host fallback when rows contain no focusable descendants). `ListTabFocus` filters out fully clipped stops during `addFocusables` / `focusSearch` while retaining any descendant with at least one visible pixel, and cooperates with `ShelfStateStore` so returning to a bound horizontal shelf restores focus directly to the remembered card and inner control.
- **`CollectionNavigation` and confirm/remote keys:** `CollectionNavigation` translates D-pad arrows, `PAGE_UP`/`PAGE_DOWN`, `MOVE_HOME`/`MOVE_END`, `BUTTON_L1`/`BUTTON_R1`, and `CHANNEL_UP`/`CHANNEL_DOWN` into layout-aware target moves across all six native collections (including non-overflowing wide-TV `MaskedCarouselView` strips, shortest-path circular seams, and single oversized `count == 1` items scrolled in ~20% viewport steps). Adjacent off-screen focus transitions use incremental single-pass `adjacentFocusScrollDelta(...)` rather than releasing drawn cells and jumping, throttle held key repeats (`90 ms` monotonic event-time gate / pending layout), preserve prefetch direction and ARR/ADPF continuity, and emit directional `SoundEffectConstants` whenever focus or selection moves (`SoundEffectConstants.getConstantForFocusDirection(direction, repeating)` on API 31+, direction switch on API 21–30; silent on boundary no-ops). Unhandled `KEYCODE_DPAD_CENTER`, `KEYCODE_ENTER`, `KEYCODE_NUMPAD_ENTER`, and `KEYCODE_BUTTON_A` dispatch visual press state, `onLongClick` (with `HapticFeedbackConstants.LONG_PRESS`), and `onClick` (with a single `SoundEffectConstants.CLICK`), while `KEYCODE_BUTTON_B` cancels active multi-select (`CheckedItems`) or undoes card-deck dismissals (`CardDeckTouchController.onHostKeyEvent`) only when active without swallowing `KEYCODE_BACK`.
- **`FocusKeylineController` and pinned-header clearance:** `FocusKeylineController` (shared with `:recyclerview`'s `PatternFocusKeyline`) computes focus alignment from untransformed layout bounds—staying immune to 3D `SpatialMotionPolicy` scale/rotation matrices—subtracts any active pinned section heading extent from the leading viewport edge so `DPAD_UP` never hides focused items behind elevated headings, and coalesces alignment onto the next animation frame. On `MaskedCarouselView`, `LayoutManager.focusScrollDistance(...)` opens cropped preview cards to full focal width on D-pad entry across all five presets and keeps `ScrollDirectionManager` synchronized in horizontal RTL.
- **`GenericScrollInput` joystick, hat, and trigger governor:** Alongside mouse wheel, horizontal trackpad, and rotary encoder scrolling, `GenericScrollInput` processes `SOURCE_JOYSTICK` and `SOURCE_GAMEPAD` `ACTION_MOVE` streams: `AXIS_HAT_X`/`AXIS_HAT_Y` with a `25 ms` bidirectional deduplication window against synthesized `KEYCODE_DPAD_*` events; left-stick `AXIS_X`/`AXIS_Y` through a `MotionRange.getFlat()`-aware Schmitt trigger (`engage = max(flat * 1.5, 0.55)`, `release = max(flat * 1.1, 0.32)`), `1.25f` dominant-axis lock, and `360 ms` initial / `120 ms` repeat cadence cancelled immediately on neutral return, `onWindowFocusChanged(false)`, or `onDetachedFromWindow()`; and `AXIS_LTRIGGER`/`AXIS_RTRIGGER`/`AXIS_BRAKE`/`AXIS_GAS` (`0.65` engage / `0.30` release) for page jumps.
- **TV display modes, thermal listeners, and GPU fast paths:** `FrameRateController` invalidates cached refresh-rate and ARR capabilities on `Display.Mode.getModeId()` changes (API 23+) to handle HDMI `24/50/60 Hz` Match Content Frame Rate transitions without `onConfigurationChanged`, clamps votes to `<= display.getRefreshRate()`, and avoids voting `FRAME_RATE_CATEGORY_HIGH` on fixed-rate TVs. `ThermalGovernor` subscribes to `PowerManager.addThermalStatusListener` on API 29+ (unregistered on detach) to avoid UI-thread Binder polling, and `AdpfWorkloadHintSink` (`:adpf`) splits CPU and GPU HAL circuit breakers so Power HALs rejecting GPU hints downgrade cleanly to CPU-only hints without losing CPU boost support.
- **Native Compose (`:parchment-compose-native`) 10-foot pipeline:** All seven native lazy hosts pin focused items via `LazyLayoutPinnableItem` (`ParchmentState.pinnedItems`) so off-screen focused items remain composed at logical/circular offsets and drive smooth `BringIntoView` scrolling instead of synchronous teleports. `ViewportInsetBringIntoViewSpec` clears both physical edges of `contentPadding` and combines overlapping sticky-header and pivot insets. `ParchmentPivotBringIntoViewSpec` mirrors the pivot in reverse and RTL layouts. `Modifier.parchmentTvFocusGroup()` reuses the scrollable’s focus group and keeps one stable item key available for synchronous focus restoration. `LazyParchmentShelf` enables it automatically. Main-axis-only clipping preserves cross-axis `1.08×` focus halos. For 3D motion, `SpatialMotionFrameCache` on `SpatialScrollEngine` caches each card's `ParchmentSpatialMotionPolicy` evaluation once per scroll frame, `CardTransformNode` applies a `+50f` focused Z-order boost and disables `canFocus` on back-face culled cards, and supplying `clipShape` on `parchmentSpatialMotion` (or `cardShape` on `LazyParchmentCardDeck`) activates the `saveLayer`-free clipped `BlendMode.SrcOver` shading fast path.

## Saved state

`LayoutManagerState` persists the scroll offset and the first visible cell's adapter
position. For stable-ID adapters, `StableLayoutManagerState` also records the
identities of the anchor, selection and focused row, along with the focused
descendant's view ID. Restoration waits until the adapter has rows and can
resolve those identities. Existing positional parcels remain readable.

For multi-selection, `CheckedItemsState` wraps the layout parcel. `CheckedIds` stores ordered stable keys directly or as consecutive runs within an 8 KiB key budget. If neither fits, a marker lets the app supply its own selection. `CheckedItems` resolves pending IDs against the first nonempty adapter snapshot, including when it arrives by insertion. The layout anchor is independent of checked membership. [Saving large selections](USAGE.md#saving-large-selections)

`ShelfStateStore` gives a nested collection a lifetime tied to a stable outer key. It captures the inner layout manager’s anchor, selection and focus before the holder loses its rows. An attached holder owns that key until it detaches or another holder takes over. A measured holder can prepare the same snapshot during outer prefetch. `ShelfStateStore.bind(key, shelf, adapter, preserveRecycledViews)` lets recycled inner holders preserve compatible detached typed scrap across distinct shelf adapters, and `bind` coalesces adapter installation and state restoration into a single layout request on the inner shelf. The store keeps a weak reference to the current holder, persists the focused shelf’s key separately because resource IDs can repeat between shelves, and bounds saved shelf history with a doubly linked LRU policy (`DEFAULT_MAX_SAVED_ENTRIES = 1024`, configurable via `ShelfStateStore(int maxSavedEntries)` and readable via `getMaxSavedEntries()`) that evicts least-recently-used detached entries while preserving attached owners and the focused shelf so serialized `Bundle` snapshots stay well within Android’s Binder transaction budget. [Nested shelf usage](USAGE.md#remember-an-independently-scrolling-shelf)

`SectionAdapter` supports keyed collapsible sections (`setSectionExpanded(int, boolean)`, `isSectionExpanded(int)`, and `setSectionCollapseMode(int, CollapseMode)` with `HIDE_ALL` or `KEEP_FIRST_ROW_HEADER`), emitting exact incremental range insertions and removals on toggle. `SectionAdapter.saveExpandedState()` encodes the currently collapsed section keys into a `Bundle`, and `restoreExpandedState(Bundle)` restores expanded/collapsed states for matching installed keyed sections across configuration changes.

A header-bearing pattern section starts with a fixed one-item band. The shared chapter index gives each measured section its occupied end before the inter-section gap. Both hosts use that end to place the active heading as the last body items scroll away. Unaffected body groups retain their visible-tile cache while a heading is pinned, pinned headings move via child offsets rather than per-frame `view.layout()`, native drawing and hit-testing keep the active heading on top via `AbstractAdapterView.getChildDrawingOrder()` without `bringChildToFront()` layout churn, and `PinnedHeadingZ` only computes hit rects when a visible sibling actually exceeds the heading's Z. They keep the original adapter child available for input and report heading semantics from the same position. The native circular host maps the current occurrence to its position within one finite cycle. [Pinned section headings](USAGE.md#pin-a-section-heading)

Headers and footers each occupy a dedicated band. Each measured section carries its first position, item count and occupied pixel range. `SectionDecorations.commit()` locates the first visible range in the index and records visible clipped rects into reusable parallel arrays without steady-state allocations, then `draw()` lazily materializes and caches immutable `SectionDrawBounds` instances across background/overlay passes and unchanged redraws. Native drawing surrounds child rendering. The RecyclerView manager installs and removes its own item decoration with the host. On API 26+, overlay exclusion clips out axis-aligned, translated, or scaled rect-preserving pinned headings with `Canvas.clipOutRect()` (falling back to `clipOutPath()` / pre-API 26 `EVEN_ODD` `clipPath()` only for rotated/skewed transforms or older SDKs). [Sizing and drawing](USAGE.md#give-a-chapter-a-header-footer-and-background)

## Where to look

| Question | File |
|---|---|
| Why did a view get re-measured? | `AdapterViewManager.getView` |
| Why did scrolling stop early / overshoot? | `LayoutManager.layout` bounds handling, `*OverScrollTest`; under `parchment_scrollWithinContent`, `ScrollWithinContentSnapPosition` and `ScrollWithinContentTest` |
| Why did the snap land in the wrong place? | the strategy in `snapposition/`, `getCellDisplacementFromSnapPositionTests` |
| Why is padding wrong? | `ListLayoutPaddingTest`; padding is applied in the layout managers, not the views |
| Why is the view the wrong size across the scroll axis under `wrap_content`? | `LayoutManager.measureBreadth`; `MeasuredBreadthTest` for the maths, `WrapContentCrossAxisTest` for the inflated views |
| Why is the divider missing or in the wrong place? | `CellDivider` and the edge geometry in `CellEdges`; `CellDividerTest`, `CellDividerGroupTest`, `CellEdgesTest`, `CellDividerPaintTest` |
| Why did a ViewPager gesture land where it did? | `LayoutManager.setViewPageDistances` and the strategy in `pageinterval/` + `ViewPagerTest`, with each method it is built from in `LayoutManagerPagingMethodsTest` |
| Why did the scroll listener report that? | `ScrollListenerDispatcher`, `ScrollState.from`, `LayoutManager.getFrameDisplacement` |
| Why did a programmatic scroll stop short / land elsewhere? | `AdapterAnimator.continueTheSeek`, `LayoutManager.getScrollToPositionDistance`, `SnapSettleTest` |
| Why is `getFirstVisiblePosition` that number? | `LayoutManager.isCellOnScreen`, `AdapterViewSurfaceTest`, `AdapterViewSurfaceInstrumentedTest` |
| Why is the empty view up (or not)? | `AbstractAdapterView.updateTheEmptyViewVisibility`, `AdapterViewEmptyViewTest` |
| Why did a stop change (or keep) the selection? | `LayoutManager.snapTo`, `isTheSnapPositionShared`; `CircularScrollSelectOnSnapTest`, `SnapAndSelectionInstrumentedTest` |
| How do 3D spatial transforms, Z-ordering, culling, and `SRC_ATOP` shading work? | `SpatialMotionPolicy`, `MotionTransform3D`, `CardTransformPresets`, `AbstractAdapterView.applySpatialMotionPolicy` / `drawChildWithMotionOverlay` |
| How do swipeable card decks, undo stacks, and background-card focus work? | `CardDeckTouchController`, `CardTransformPresets.cardDeckStack` |
| How do carousel page indicators, mask callbacks, and auto-play work? | `CarouselIndicatorView`, `CarouselAutoPlayController`, `CarouselMaskAware`, `MaskedCarouselView` |
| How does pinch-to-zoom column morphing anchor the focal item? | `GridPinchZoomController` |
| How does 2D drag lasso range selection and edge auto-scroll work? | `DragRangeSelectController`, `CheckedItems` |
| How is a single autoplay media winner chosen and pre-buffered? | `ActivePlaybackFocusController`, `PlaybackFocusConfig`, `TileClipping` |
| How do foldable hinges split grid panes and shift reading-line snaps? | `FoldHingeBounds`, `SnapAlignment.forHinge`, `GridLayoutManager` |
| How do collapsing hero headers and floating chrome track scroll offsets? | `CollapsingChromeTracker` |
| How are haptic detents velocity-gated and cooldown-throttled? | `HapticDetentController`, `HapticDetentConfig`, `HapticDetentType` |
| How do D-pad arrows, confirm keys, `SoundEffectConstants`, and TV focus scrolling work? | `CollectionNavigation`, `FocusKeylineController`, `ListTabFocus`, `AbstractAdapterView.dispatchKeyEvent`, `TvFocusInputAndScrollHardeningTest` |
| How do gamepads, joysticks, hat switches, and triggers drive scrolling and focus? | `GenericScrollInput` (`SOURCE_JOYSTICK`/`SOURCE_GAMEPAD`, Schmitt hysteresis, repeat governor) |
| How do HDMI `24/50/60 Hz` `Display.Mode` switches, ARR clamping, and thermal listeners work? | `FrameRateController`, `ThermalGovernor`, `AdpfWorkloadHintSink` (`:adpf`) |
| How do `:parchment-compose-native` TV focus pinning, pivot `BringIntoView`, and 1× 3D frame caching work? | `ParchmentBeyondBoundsFocus.kt` (`ParchmentPivotBringIntoViewSpec`, `parchmentTvFocusGroup`), `SpatialScrollEngine.kt` (`SpatialMotionFrameCache`), `ParchmentCardTransform.kt`, `ParchmentTvKeySupport.kt` |
