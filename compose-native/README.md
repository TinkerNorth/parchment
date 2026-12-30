# Parchment Native Compose

Pure Jetpack Compose `LazyLayout` collections powered by Parchment's 64-bit scroll engine, spatial solvers, and 3D motion.

Package: `mobi.parchment.compose.lazy`.

This Android library (`:parchment-compose-native`) is an internal module in the
[standalone Compose build](../examples/compose/settings.gradle.kts). Build it
from the repository root with JDK 21 and Android SDK 37.1:

```sh
./gradlew -p examples/compose :parchment-compose-native:assembleRelease
```

The build writes `compose-native/build/outputs/aar/parchment-compose-native-release.aar`.
There is no published Maven coordinate yet. [Run the showcase](../examples/compose/README.md#run-the-showcase)
to try every layout, 3D preset, interaction, and foldable posture on a device or emulator.

## Architecture and runtime boundary

`:parchment-compose-native` is a pure Jetpack Compose `LazyLayout` engine
targeting Android API 24+. It uses the pure JVM geometry and scroll engines in
`:library` through `mobi.parchment.engine`. These engines are private to the
library group. Applications use the Compose types in `mobi.parchment.compose.lazy`
without wrapping an Android View.

- **Clean dependency graph:** Depends on `:library` (`mobi.parchment:parchment`)
  and Jetpack Compose (`runtime`, `ui`, `foundation`, `runtime-saveable`,
  `animation`) with zero `androidx.recyclerview`, `androidx.paging`, or
  `:parchment-compose` dependency.
- **Separate from `:parchment-compose`:** View-backed Compose consumers using
  [Parchment Compose](../compose/README.md) keep a zero-Foundation runtime
  graph, while native Compose consumers opt into Compose Foundation `LazyLayout`
  directly here.
- **Bundled ART baseline profile:** Ships [baseline-prof.txt](src/main/baseline-prof.txt)
  in the release AAR to pre-compile hot 64-bit scroll, layout controller,
  prefetch, snap fling, item animation, and 3D spatial motion paths.
- **Embedded Android Lint checks:** Publishes `lint.jar` in the AAR via
  `lintPublish` with detectors including `ParchmentUnrememberedState`,
  `ParchmentDuplicateHostController`, `ParchmentMissingStableKey`,
  `ParchmentUnclosedAdpfSink`, and `ParchmentTvBlocksDescendants`.
- **Preview and reduced-motion safety:** Every host tolerates `@Preview`
  (`LocalInspectionMode`) and cuts motion/spatial animations cleanly to neutral
  identity when `MotionDurationScale == 0f`.

## Lazy layouts

All ten native lazy composables accept keyed items or immutable
`ParchmentSnapshot` ranges and share `ParchmentItemScope.animateItem(...)` for
insertion, move, and removal animations (`fadeInSpec`, `placementSpec`,
`fadeOutSpec`).

| Composable | Axis / Scope | Highlights |
| --- | --- | --- |
| `LazyParchmentList` | Vertical (`ParchmentListScope`) | 2-level progress-aware `stickyHeader` / `nestedStickyHeader` (`StickyHeaderState`), `sectionFooter`, draw-phase `sectionDecoration` (`ParchmentSectionDecoration`), `extentProvider`, `followTailThreshold`, `circular`, `prependAnchorPolicy` / `onPrepend` |
| `LazyParchmentShelf` | Horizontal (`ParchmentListScope`) | LTR/RTL layout direction, `ParchmentItemExtentProvider`, 64-bit scrolling, `circular` |
| `LazyParchmentGrid` | Vertical (`ParchmentPatternScope`) | `ParchmentGridCells.Fixed(count)` or `ParchmentGridCells.Adaptive(minSize)`, variable `spanSizeLookup` (`GridSpanSizeLookup`), `verticalSpacing`, `horizontalSpacing`, `prependAnchorPolicy` / `onPrepend`, foldable book-posture hinge split |
| `LazyParchmentMasonryGrid` | Vertical (`ParchmentPatternScope`) | Staggered masonry backed by `MasonryIndex` and `ItemAspectRatios`, fixed or adaptive `ParchmentGridCells`, anchor preservation across width breakpoints, `prependAnchorPolicy` / `onPrepend` |
| `LazyParchmentJustifiedGrid` | Vertical (`ParchmentPatternScope`) | Balanced Knuth-Plass photo rows backed by `JustifiedIndex`, `targetRowHeight: Dp`, `aspectRatios: ItemAspectRatios`, `spacing: Dp = 0.dp` |
| `LazyParchmentPattern` / `LazyHorizontalParchmentPattern` | Vertical / Horizontal (`ParchmentPatternScope`) | Repeating multi-group mosaics via `ParchmentPattern` (`ParchmentPattern.vertical`, `ParchmentPattern.horizontal`, `ParchmentPattern.groups`, or `parchmentPattern { group(...) }` with `GridPatternItemDefinition`), `spacing`, `ratio = 1f`, `circular` |
| `LazyParchmentCarousel` | Horizontal or Vertical (`ParchmentPatternScope`) | All five Material 3 `ParchmentCarouselPreset` modes, `preferredCardWidth = 180.dp`, `cornerRadius`, `focalSnap`, `ParchmentCarouselOptions` |
| `LazyParchmentPager` | Horizontal or Vertical (`ParchmentPatternScope`) | Full-viewport paging with `circular`, `pageSpacing`, and critically-damped `rememberParchmentSnapFlingBehavior(..., maxCellsPerFling = 1)` |
| `LazyParchmentCardDeck` | Stacked 3D deck (`ParchmentCardDeckScope`) | Lazily composes only the top `visibleDepth + 1` cards with 2D drag peels, spring settle/snap-back, multi-step undo, and peeking card tap-to-focus |
| `ParchmentParallaxStage` + `ParchmentDepthBackdrop` | Vertical / Multi-layer | Two-plane (`ParchmentSceneList`) and multi-layer (`ParchmentParallaxLayerList` of `ParchmentParallaxLayer`) parallax stages with passive backgrounds and tabletop hinge splitting, plus zero-recomposition placement-phase `ParchmentDepthBackdrop` (`ParchmentDepthLayerList` of `ParchmentDepthLayer(speed, phaseWrapPx = 0f)`) |

For per-item visual polish without item recomposition, attach
`Modifier.parchmentImageParallax(state, itemIndex, speed = 0.8f, maxTravelPx = 48f)`
or draw-phase `Modifier.parchmentSlotDecoration(state, itemIndex, itemKey, decoration)`.
The decoration now receives a read-only `ParchmentSlotDecorationScope` in place
of the former mutable state. Read its index, key, progress, focus and visible
fraction during `drawSlot`. The same scope is reused for subsequent draws, so
copy individual values if they must outlive that call.

```kotlin
val state = rememberParchmentState()
val mosaic = remember {
    parchmentPattern {
        group(
            GridPatternItemDefinition(0, 0, 2, 2),
            GridPatternItemDefinition(0, 2, 1, 1),
            GridPatternItemDefinition(1, 2, 1, 1),
        )
    }
}

LazyParchmentPattern(
    pattern = mosaic,
    state = state,
    spacing = 8.dp,
    modifier = Modifier.fillMaxSize(),
) {
    items(prints, key = { it.id }) { print ->
        PrintTile(print, modifier = Modifier.animateItem())
    }
}
```

## State, 64-bit scrolling, and 1,000,000-row jumps

Call `rememberParchmentState(initialFirstVisibleItemIndex = 0, initialFirstVisibleItemScrollOffset = 0)`
to hoist a saveable `ParchmentState`. Each `ParchmentState` implements
`ScrollableState`, enforces strict single-owner attachment (sharing one state
across two active layouts throws `IllegalStateException`), and persists both its
64-bit `scrollOffsetPixels: Long` and stable-ID `ParchmentAnchor` through
`ParchmentState.Saver`.

- **Live measurements and configuration:** Read `firstVisibleItemIndex`,
  `firstVisibleItemScrollOffset`, `scrollOffsetPixels`, `layoutInfo`
  (`ParchmentLayoutInfo` and `ParchmentItemInfo`), `interactionSource`,
  `prefetchConfig`, and `candidateOverscanPx`.
- **`ParchmentSnapshot` and `ParchmentAnchor`:** Implement `ParchmentSnapshot`
  (extending core `StableIdLookup` with `itemCount`, `idAt(position)`, and
  `positionForStableId(stableId)`) and pass it to `snapshot(snapshot)` inside
  `ParchmentPatternScope` or `ParchmentCardDeckScope` for `O(1)` stable-ID
  lookups without copying key arrays. `ParchmentAnchor(itemId, position, edgeFromPadding)`
  resolves reading positions across dataset edits via `positionIn(snapshot)` and
  saves cleanly via `ParchmentAnchor.Saver`.
- **Restoring a position.** A saved anchor survives initial empty pages, another
  save while loading, and a viewport temporarily consumed by padding. When data
  arrives, Parchment looks up the saved key before falling back to its index.
  A new scroll request takes precedence, including a jump to the first item.
  Clearing a populated collection resets its position.
- **Deterministic programmatic reveals:** Use `scrollToItem(index, scrollOffset = 0)`,
  `animateScrollToItem(index, scrollOffset = 0)`, or
  `revealItem(key: Long, animate: Boolean = true): ParchmentScrollOutcome` which
  returns `COMPLETED`, `INTERRUPTED`, `REPLACED`, or `TARGET_REMOVED`.
- **Jumping through a million rows.** Pass a `ParchmentItemExtentProvider` to
  `LazyParchmentList` or `LazyParchmentShelf` via `extentProvider`. Provide the
  main-axis size in pixels in `getItemExtent(position, vertical)`. For fast
  jumps, return an exact sum for the first `count` items from
  `getItemExtentPrefix(count, vertical)`, excluding spacing. For uniform
  rows, use `count.toLong() * rowHeightPx` to avoid integer overflow.
  With exact prefixes, the engine stores only measured differences. Without
  them it indexes runs of equal extents. Both paths avoid composing the
  intermediate rows.
- **Critically-damped snap fling and tap-to-focus:** Configure snapping on any
  list, shelf, grid, pattern, or pager with
  `rememberParchmentSnapFlingBehavior(state, alignment = SnapAlignment(0.5, 0.5), maxCellsPerFling = 0, magneticPolicy = null)`
  (`ParchmentSnapFlingBehavior`, optional
  `ParchmentMagneticSnapPolicy(captureRadiusPx, escapeVelocityPxPerSec)`), and
  align tapped items smoothly via
  `Modifier.parchmentTapToFocus(state, itemIndex, alignment = SnapAlignment.CENTER, enabled = true)`.

## 3D spatial motion and card deck

### Spatial motion policies and presets

`Modifier.parchmentSpatialMotion(state, itemIndex, policy, cullOffscreen = false, clipShape = null)`
evaluates an allocation-free `ParchmentSpatialMotionPolicy` from each card's
`ParchmentMotionPose` into a reusable `ParchmentMotionTransformScope` during
placement and drawing without recomposing item content.

- Evaluates each card once per scroll frame through `SpatialMotionFrameCache`
  on `SpatialScrollEngine`, propagates live sibling `zIndex` (with a `+50f`
  focus Z-order boost on visible focused cards), and sets `canFocus = false`
  when `visible = false` (back-face culling).
- Scales `cameraDistance` automatically for screen density and card dimensions,
  and skips drawing when `visible = false`.
- Renders depth dimming (`dimAlpha`) and multi-band focal specular sheen
  (`specularIntensity`) via a `saveLayer`-free clipped `BlendMode.SrcOver` fast
  path whenever a non-null `clipShape` is supplied, retaining an offscreen
  `saveLayer` + `BlendMode.SrcAtop` pass only when unclipped.
- Cuts to neutral identity automatically under reduced motion
  (`MotionDurationScale == 0f`).

`ParchmentMotionPresets` provides seven 3D `ParchmentSpatialMotionPolicy`
presets (alongside three bounded `ParchmentCardTransformPolicy` presets—`arcPath`,
`coverFlow`, and `stackedCards`—for `Modifier.parchmentCardTransform` and
`ParchmentProjectedBounds`):

| Preset | Parameters and defaults | Behavior |
| --- | --- | --- |
| `ParchmentMotionPresets.coverFlow3D` | `maxRotationDeg = 42f`, `minScale = 0.80f`, `overlapCompressionFraction = 0.28f`, `maxDimAlpha = 0.35f`, `cameraDistance = 12f` | Orientation-aware 3D CoverFlow with monotonic inward overlap pull, center-on-top z-order, depth dimming, and focal specular sheen |
| `ParchmentMotionPresets.cylindricalWheel` | `radiusPx = 0f` (auto), `maxArcDegrees = 85f`, `minScale = 0.72f`, `backFaceFade = true`, `cameraDistance = 12f` | Convex cylindrical drum projecting cards by arc length with auto-scaled radius (`maxOf(viewport * 0.65f, item * 1.15f, 1f)`), cosine scaling, and back-face culling |
| `ParchmentMotionPresets.cardCube` | `cameraDistance = 12f`, `maxDimAlpha = 0.30f` | Edge-pivoted 90-degree cube rotation around the shared seam between adjacent cards |
| `ParchmentMotionPresets.bookFlip` | `cameraDistance = 12f`, `maxDimAlpha = 0.25f` | Spine-hinged page flip (orientation-, RTL-, and `reverseLayout`-aware) with back-face culling past 90 degrees revealing the flat leaf underneath |
| `ParchmentMotionPresets.accordionFold` | `cameraDistance = 12f`, `maxDimAlpha = 0.25f` | Alternating V-fold creases with trigonometric foreshortening pull and pleated depth shading |
| `ParchmentMotionPresets.helixDepthWheel` | `twistDegrees = 22f`, `depthScale = 0.76f`, `radialOffsetPx = 48f`, `cameraDistance = 12f` | Helical depth wheel combining cosine Z-depth scale, cross-axis sinusoidal arc travel, and radial twist |
| `ParchmentMotionPresets.cardDeckStack` | `visibleDepth = 4`, `scaleStep = 0.05f`, `offsetStepPx = 22f`, `fanRotationDeg = 2.5f` | Orientation- and RTL-aware anchor-collapsed card stack peeling the leading card off the front |

Set `state.candidateOverscanPx` when a 3D transform pulls adjacent off-viewport
cards into view so they remain composed and ready before crossing the edge.

### Interactive card deck

`LazyParchmentCardDeck` pairs with `ParchmentCardDeckState`
(`rememberParchmentCardDeckState(initialTopIndex = 0)`) to build swipe-peel
wallet decks that lazily compose only the top `visibleDepth + 1` cards:

- **Defaults:** `visibleDepth = 3`, `scaleStep = 0.05f`, `offsetStep = 18.dp`,
  `fanRotationDeg = 2.5f`, `dismissThresholdFraction = 0.38f`, and
  `allowedDirections` defaulting to all four `ParchmentCardSwipeDirection`
  values (`LEFT`, `RIGHT`, `UP`, `DOWN`), with `onCardDismissed(index, key, direction)`.
  To restrict directions, replace the previous set with an immutable value such as
  `ParchmentCardSwipeDirections(ParchmentCardSwipeDirection.LEFT, ParchmentCardSwipeDirection.RIGHT)`.
  The D-pad can move focus out of the deck in directions the deck does not handle.
- **Zero-recomposition 2D peel and spring physics:** Tracks `swipeProgressX`,
  `swipeProgressY`, and `activeSwipeDirection` in graphics layers with drag
  torque tilt, `BlendMode.SrcAtop` depth dimming on background cards, and
  critically-damped `ScrollPhysics` spring settle/snap-back.
- **Multi-step undo:** `dismiss(direction)`, `undo(): Boolean`, `canUndo`,
  `dismissedCount`, and `reset(topIndex = 0)`, persisted across configuration
  changes and process death by `ParchmentCardDeckState.Saver`. The undo stack keeps
  the latest 64 dismissals. Restoration waits for the first nonempty data set.
  Read `isDragging` to check for a live peel and call `cancelActiveInteraction()`
  to stop it without dismissing the card.
- **In-card controls and peeking card tap-to-focus:** Top-card drag capture
  locks only after pointer travel exceeds touch slop along an allowed direction,
  so buttons, toggles, and other clickable controls inside the top card work
  normally. Tapping any peeking background card (`depth in 1 until visibleDepth`)
  calls `bringToFront(cardIndex)` to bring it forward. TalkBack exposes custom
  actions (`Dismiss left`, `Dismiss right`, `Dismiss up`, `Dismiss down`,
  `Undo`, and `Bring to front`).

## Material 3 carousels, indicators, and auto-play

`LazyParchmentCarousel` implements all five Material 3
`ParchmentCarouselPreset` arrangements (`HERO` default, `MULTI_BROWSE`,
`CENTERED_HERO`, `UNCONTAINED`, and `FULL_SCREEN`) with
`preferredCardWidth: Dp = 180.dp`, `spacing: Dp = 0.dp`,
`cornerRadius: Dp = 0.dp`, and `focalSnap: Boolean = false` (snapping flings
onto reachable focal offsets via `ScrollPhysics`).

- **`ParchmentCarouselOptions`:** Configures `orientation: Orientation = Orientation.Horizontal`
  (`Horizontal` or `Vertical`), `circular: Boolean = false`,
  `itemMaskParallaxFactor: Float = 0.5f` (`0f` leading-pinned, `0.5f` centered
  crop, `1f` viewport-fixed reveal), `tapToFocus: Boolean = false` (tapping a
  cropped preview card smoothly animates it to focus), and
  `focusToFocus: Boolean = true` (moving D-pad or keyboard focus onto a cropped
  preview card smoothly expands it into its focal slot).
- **Live mask metrics and `Modifier.maskClipFade`:** Read
  `LocalParchmentCarouselItemInfo` (via `rememberCarouselItemInfo()` or
  `rememberParchmentCarouselItemScope()`) to observe `ParchmentCarouselItemInfo`
  (`maskFraction`, `focalFraction`, `exposedExtentPx`, `fullExtentPx`) inside
  draw or `graphicsLayer` scopes with zero recomposition. Apply
  `Modifier.maskClipFade(minAlpha = 0f, startMaskFraction = 0.4f)` on captions
  or badges to fade them cleanly as a card narrows.
- **`ParchmentPageIndicator`:** Pure draw-phase `Canvas` indicator bound to
  `ParchmentState` supporting four `ParchmentIndicatorStyle` modes:
  `WORM`, `EXPANDING_PILL` (default), `SCROLLING_DOTS` (`maxVisibleDots` in
  `5..9`, default `7`), and `SEGMENTED_BAR` (story bars driven by
  `autoPlayProgress: () -> Float`), configured via `ParchmentIndicatorColors`
  and `ParchmentIndicatorDimensions`.
- **`rememberParchmentAutoPlayController`:** Creates a
  `ParchmentAutoPlayController` (`intervalMillis = 4_000L`, `enabled = true`,
  `loopMode = ParchmentAutoPlayLoopMode.WRAP` — `WRAP`, `PING_PONG`, or `STOP` —
  `resumeDelayMillis = 1_500L`) exposing `progress`, `isPaused`, `pause()`,
  `resume()`, `togglePaused()`, and `advanceNow()`. Automatically pauses during
  user drags (respecting `resumeDelayMillis`), when lifecycle drops below
  `STARTED`, and under reduced motion. The remembered controller restores
  the user's manual pause after recreation. The new host supplies its own
  `isEnabled` setting, lifecycle, motion policy and focus state. To pause from
  an external control, keep the `ParchmentAutoPlayPauseHandle` returned by
  `controller.acquirePauseHandle()` and call `close()` when the control is
  done. Each handle releases only its own pause. For Compose controls,
  `Modifier.parchmentAutoPlayFocusPause(controller)` manages the handle.

## Layout morphing and predictive back

### Cross-layout morphing

`ParchmentMorphContainer(mode: ParchmentMorphMode, state: ParchmentState, ...)`
wraps live switches between `ParchmentMorphMode.LIST`, `GRID`, `MASONRY`,
`JUSTIFIED`, and `CAROUSEL` in a shared `LookaheadScope`. When an item has
focus, the new layout anchors to its stable key and requests focus after
placement. The request expires after two frames if the item is unavailable.
Without a focused item, the new layout preserves the leading anchor, signed
edge and subpixel scroll fraction. Inside `ParchmentMorphScope`, inspect `currentMode`,
`isTransitioning`, and `isReducedMotion`, and apply
`Modifier.animateMorphBounds()` on shared item shells (automatically snapping
immediately when reduced motion or `@Preview` inspection mode is active).

### Predictive back return

`rememberParchmentBackReturnState()` creates a `ParchmentBackReturnState`
(`progress`, `isActive`, `isCommitted`, `start()`, `updateProgress(progress)`,
`cancel()`, `commit()`, `reset()`) decoupled from AndroidX Activity so app hosts
can wire Android 14+ `PredictiveBackHandler` without adding an Activity
dependency to `:parchment-compose-native`. Attach
`Modifier.parchmentBackReturnTransition(backState, targetRect = null, maxCornerRadius = 24.dp)`
to scale, translate toward `targetRect`, and progressively round corners strictly
inside the placement/graphics-layer phase. Supply the destination rectangle in
Compose root coordinates. The transition accounts for a parent offset or
system-bar padding, including changes while the gesture is in progress.

## Modern interactions and device features

### Expandable sections

Pass a `ParchmentKeySet` in place of a `Set<Long>` to
`rememberParchmentAccordionState`. Use `ParchmentKeySet.from(keys)` when
the keys are already in a `LongArray`. Live expansion is unlimited. Recreation
restores the first 64 expanded keys in insertion order. With
`singleExpand = true`, expanding a key collapses its siblings in the same update.

Both `expandableSection` overloads now pass a modifier as the second header
argument. Apply it to the clickable element so TalkBack announces the button
label, action and localized expansion state together. When the focused row
disappears on collapse, focus returns to that section's header.

```kotlin
val sections = rememberParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(10L))
LazyParchmentList {
    expandableSection(
        sectionKey = 10L,
        accordionState = sections,
        stickyHeader = true,
        header = { expanded, headerModifier ->
            BasicText(
                if (expanded) "Chapters ▾" else "Chapters ▸",
                headerModifier.clickable { sections.toggle(10L) },
            )
        },
    ) {
        item(key = 11L) { BasicText("Introduction") }
    }
}
```

### Section scrubber and pinch zoom

- Bind `ParchmentSectionScrubber(sections, state, contentPadding = insets)`
  to the list with `ParchmentSectionList` descriptors. The rail uses the same
  insets for drawing, touch and accessibility. Page, channel and arrow keys
  move in the physical direction of the rail, including reversed lists.
  Navigation at either end lets focus leave the rail.
- Replace the `IntArray` of zoom stops with
  `ParchmentPinchColumnTiers(1, 2, 3, 4, 5)`. Pass it to
  `rememberParchmentPinchZoomState(columnTiers, initialColumns = 3)`, use
  `zoomState.columnCount` for the grid and attach
  `Modifier.parchmentPinchToZoom(state, zoomState)`. A change in window size
  or configuration restores the nearest available column count, preferring
  fewer columns on ties. Reduced motion keeps discrete tier changes and
  disables live scaling and spring settling. TalkBack provides zoom actions.

### Selection and gestures

- **Multi-selection and 2D lasso drag:** Hoist bounded stable-ID selection with
  `ParchmentSelectionState` / `rememberParchmentSelectionState(maxSavedKeys = 512)`
  (`DEFAULT_MAX_SAVED_KEYS = 512`, `selectedKeys`, `count`, `isRestoreRequired`,
  `isSelected`, `toggle`, `setSelected`, `selectRange`, `clear`,
  `restoreSelectedKeys`) and attach
  `Modifier.parchmentDragRangeSelect(state, selectionState, orderedKeys, config = ParchmentDragRangeSelectConfig.Default, onSelectionChanged = null)`
  (`autoScrollZone = 56.dp`, `maxAutoScrollSpeed = 640.dp`) for long-press 2D
  range selection with quadratic VSync edge auto-scrolling. During preview,
  `selectionState.rangeSelectState.isActive` is true. Back, Escape and
  `selectionState.rangeSelectState.cancel()` restore the previously committed
  keys in order, even if the data moved during the drag.
- **Item drag-to-reorder and swipe actions:** Hoist `ParchmentItemGestureState`
  via `rememberParchmentItemGestureState(state, hapticController = null)` and
  apply `Modifier.parchmentItemGestures(key, index, gestureState, config = ParchmentItemGestureConfig.None, callbacks = ParchmentItemGestureCallbacks.None)`
  for 1D/2D long-press reorder with VSync edge auto-scroll, automatic drag lift
  scale/elevation/z-order, RTL-aware horizontal swipes (`swipeThreshold = 72.dp`,
  `autoScrollZone = 56.dp`), key-stable pointer sessions that survive live
  insertions, and TalkBack reorder/swipe actions.
- **Cross-collection drag-and-drop:** Wrap source and target collections in
  `ParchmentDragHost(dragState, modifier, dragOverlay, content)` backed by
  `rememberParchmentCrossCollectionDragState()` (`ParchmentCrossCollectionDragState`,
  `ParchmentDragPayload`), mark items with
  `Modifier.parchmentDragSource(dragState, collectionId, itemKey, index, enabled = true)`,
  and register viewports with
  `Modifier.parchmentDropTarget(dragState, collectionId, state, onTransfer)`.
- **Collapsing hero headers and floating chrome:** Drive hero collapse and
  hysteretic FAB/bar visibility from 64-bit scroll offsets via
  `ParchmentChromeScrollState` /
  `rememberParchmentChromeScrollState(state, collapseRange = 160.dp, hideThreshold = 24.dp, showThreshold = 16.dp)`
  (`collapseProgress`, `headerOffsetPx`, `isFloatingChromeVisible`,
  `snapToNearestEdge()`, `reset()`) and
  `Modifier.parchmentCollapsingHeader(chromeState, parallaxFactor = 0.5f, fadeContent = true)`.
  The header follows distance from the physical top, including reversed lists.
  A keyboard resize does not count as a scroll. The remembered state saves
  visibility, partial threshold travel and a snapped header position.
  Add `Modifier.nestedScroll(chromeState)` above the list to reveal the
  header as soon as the child scrolls down. The connection consumes no distance.
- **Zero-jump top prepends:** Configure `prependAnchorPolicy`
  (`ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START` default,
  `MAINTAIN_VIEWPORT_ANCHOR`, or `NONE`) and `onPrepend: ((ParchmentPrependEvent) -> Unit)?`
  (`prependedCount`, `firstNewItemIndex`, `anchorKey`) on `LazyParchmentList`,
  `LazyParchmentGrid`, and `LazyParchmentMasonryGrid`.
- **Autoplay video and media focus:** Coordinate single-item feed playback with
  `ParchmentPlaybackFocusState` /
  `rememberParchmentPlaybackFocusState(state, config = ParchmentPlaybackFocusConfig.Default, isPlayable = { _, _ -> true })`
  (defaults: `minVisibleFraction = 0.6f`, `targetFocusFraction = 0.5f`,
  `maxScrollVelocityPxPerSec = 1_500f`, `dwellMillis = 150L`,
  `hysteresisFraction = 0.15f`). Exposes `activePlaybackKey`,
  `activePlaybackIndex`, `upcomingPlaybackKey`, `upcomingPlaybackIndex`,
  `isScrollingTooFast`, and `isActive(key)`, clearing focus automatically when
  lifecycle leaves `STARTED`. The `isPlayable` filter now uses
  `ParchmentPlaybackEligibility` to pass unboxed indices and keys. Inline
  lambdas and function references still work. When migrating a stored
  predicate, declare it as
  `val playable = ParchmentPlaybackEligibility { index, key -> canPlay(index, key) }`.
- **Foldable hinge bounds:** Provide host-local hinge geometry through
  `LocalParchmentHingeBounds` using dependency-free `ParchmentHingeBounds`
  (`ParchmentHingeBounds.None`, `computeBookPaneSplit`, `preferredSnapAlignment`,
  `ParchmentHingePaneSplit`). `LazyParchmentGrid` splits
  columns cleanly around vertical book-posture hinges and
  `ParchmentParallaxStage` splits background and foreground panes across
  horizontal tabletop hinges. Both overloads of `ParchmentParallaxStage`
  accept `contentPadding` for the interactive foreground. The background
  fills its pane. In tabletop mode, reported item coordinates include the
  lower pane’s origin. Saved anchors are relative to the padded foreground.
- **Velocity-aware haptic detents:** Configure `ParchmentHapticDetentConfig`
  (`Default`, `Disabled`, `minIntervalMillis = 28L`,
  `maxVelocityPxPerSec = 4500f`, `snapTickEnabled`, `scrubTickEnabled`,
  `gestureDetentsEnabled`) with `ParchmentHapticDetentController` /
  `rememberParchmentHapticDetentController` or attach
  `Modifier.parchmentHapticDetents(state, config)` for zero-recomposition cell
  boundary ticks suppressed during fast flings.
- **Viewability and impressions:** Track visibility dwell and impression commits
  without item recomposition using `ParchmentViewabilityTracker` /
  `rememberParchmentViewabilityTracker(state, config = ParchmentViewabilityConfig.Default, onEvent)`
  (defaults: `minVisibleFraction = 0.5f`, `impressionDwellMillis = 500L`;
  `ParchmentViewabilityEventType.ENTERED`, `IMPRESSION_COMMITTED`, `EXITED`;
  `visibleKeys`, `committedImpressionCount`, automatic exit flush on disposal).
- **Lookahead prefetch and working ranges:** Configure `state.prefetchConfig`
  with `ParchmentPrefetchConfig(lookaheadCount = 2, workingRangeObserver = null)`
  (`Default`, `Disabled`) and observe entering/exiting indices via
  `ParchmentWorkingRangeObserver` receiving `ParchmentWorkingRange(firstIndex, lastIndex, direction)`.
- **Adaptive Refresh Rate (ARR) and workload hints:** Attach
  `Modifier.parchmentFrameRate(state, enabled = true)` (`resolveParchmentFrameRateCategory`)
  to vote `FrameRateCategory.High` while scrolling and `FrameRateCategory.Default`
  at rest without caller recomposition. On fixed-rate TVs and TVs without
  confirmed ARR support, the modifier skips both the graphics layer and the vote.
  Detaching the modifier releases its vote. Attach
  `Modifier.parchmentWorkloadHints(state, sink, flingVelocityThresholdPxPerSec = 1_500f)`
  to bridge post-idle touch-downs, fast flings, and programmatic jumps to core's
  zero-native `WorkloadHintSink` SPI (such as [`:parchment-adpf`](../adpf/README.md)).

## Android TV, Google TV, and 10-foot UI

`:parchment-compose-native` is hardened for Android TV and Google TV D-pad
remotes, gamepads, TV TalkBack, and Mali-G31 / 4K TV GPU budgets with zero
`androidx.leanback` or `androidx.tv` runtime dependencies.

- **`LazyLayoutPinnableItem` focus pinning across all 7 hosts:** `ParchmentState`
  pins focused items via `LazyLayoutPinnableItem` across `LazyParchmentList` /
  `LazyParchmentShelf`, `LazyParchmentGrid`, `LazyParchmentMasonryGrid` /
  `LazyParchmentJustifiedGrid`, `LazyParchmentPattern`, `LazyParchmentCarousel`,
  `LazyParchmentPager`, and `ParchmentParallaxStage`. Off-screen focused items
  stay composed at their logical or circular offsets so Compose drives smooth
  `BringIntoView` scrolling without synchronous jump teleports, circular hosts
  wrap D-pad navigation cleanly across seams, Masonry/Justified probe a full
  band per step to stay column-locked, and main-axis-only clipping preserves
  cross-axis `1.08×` focus scale and glow halos.
- **`ParchmentPivotBringIntoViewSpec` and sticky-header clearance:** Provide
  `ParchmentPivotBringIntoViewSpec(pivotFraction = 0.3f, itemFraction = 0f, leadingInsetPx = { 0f })`
  through `LocalBringIntoViewSpec` for Leanback-style pivot scrolling.
  Native layouts reserve both edges of `contentPadding` even when `clipToPadding`
  is false. The pivot follows the leading edge in RTL and reversed layouts.
  Overlapping chrome, padding and sticky headers count only once. Collapsing
  an `expandableSection` moves focus from a focused child to its header.
- **`Modifier.parchmentTvFocusGroup`** remembers the last focused item by
  stable key and keeps it available for synchronous focus restoration. Native
  layouts reuse the scrollable's existing group. `LazyParchmentShelf` enables
  this automatically. Supply a fallback requester to choose a destination
  when the remembered item disappears.
- **Carousel focus-to-focal and TV auto-play:** `ParchmentCarouselOptions(focusToFocus = true)`
  (enabled by default) expands cropped peeking cards into their full focal slot
  on D-pad focus across all five M3 presets and circular mode. Pair
  `rememberParchmentAutoPlayController` with
  `Modifier.parchmentAutoPlayFocusPause(controller)` (plus automatic host
  descendant focus pause, D-pad timer resets, and spoken-service Android TV
  TalkBack detection via `FEEDBACK_SPOKEN`) so auto-play never advances slides
  out from under a TV viewer.
- **TV-playable `LazyParchmentCardDeck`:** Blocks D-pad and direct focus on all
  buried deck slots (`depth > 0`), handles D-pad arrows along
  `allowedDirections` for spring-flight dismiss with `SoundEffectConstants`,
  maps `ButtonB` / `Delete` / `Backspace` / `ButtonL1` to `state.undo()` only
  when `canUndo` (never swallowing `Back` or `ButtonB` when `!canUndo`),
  preserves Compose focus on the promoted top card across dismiss and undo, and
  accepts `cardShape: Shape? = null` to enable the `saveLayer`-free clipped
  `BlendMode.SrcOver` dim fast path.
- **TV focus-driven playback and focus alignment:** `ParchmentPlaybackFocusConfig`
  defaults `preferFocusedItem = true`; attach
  `Modifier.parchmentPlaybackFocusTarget(focusState, index, key)` (or call
  `focusState.reportFocusedItem(index, key)` / `clearFocusedItem(key)`) so
  focused playable cards win selection while respecting `dwellMillis` and
  predicting `upcomingPlaybackKey` along D-pad travel direction. Place
  the focus observer before `focusable()` or `clickable()`, or on an ancestor. Attach
  `Modifier.parchmentFocusToAlign(state, itemIndex, alignment = SnapAlignment.CENTER, enabled = true)`
  (sibling to `parchmentTapToFocus`) to smoothly align focused cards onto a
  chosen `SnapAlignment`.
- **1× 3D spatial evaluation and `saveLayer`-free GPU path:**
  `Modifier.parchmentSpatialMotion(state, itemIndex, policy, cullOffscreen = false, clipShape = null)`
  evaluates each card once per scroll frame through `SpatialMotionFrameCache`,
  applies a `+50f` focus Z-order boost, disables `canFocus` on back-face culled
  cards, enables `saveLayer`-free clipped `BlendMode.SrcOver` dim/specular
  shading whenever `clipShape != null`, and pairs with zero-allocation
  `ParchmentSlotDecoration` draw passes.
- **Haptics sound fallback and remote/gamepad keys:** Enable
  `ParchmentHapticDetentConfig(soundFallbackEnabled = true)` to fall back to
  `View.playSoundEffect(SoundEffectConstants.*)` when a TV lacks a vibrator or
  `performHapticFeedback()` returns `false` (leaving `soundFallbackEnabled = false`
  short-circuits observation completely on silent TVs). Collections also handle
  `ChannelUp`/`ChannelDown` and `ButtonL1`/`ButtonR1` alongside
  `PageUp`/`PageDown`/`Home`/`End` with repeat throttling and
  `SoundEffectConstants`, while `ParchmentItemGestures`,
  `ParchmentDragRangeSelect` (`Shift+DPAD`, `Space`/`ButtonX`),
  `ParchmentSectionScrubber` (`.focusable()` + `DPAD_UP`/`DOWN`/`PageUp`/`PageDown`/`Home`/`End`),
  and `ParchmentMorphContainer` (anchored focus restore on mode switches) all
  operate cleanly with a TV remote or gamepad.

## Verification and Compose stability metrics

### Verify the isolated consumer build

Use Python 3.11 or later. From the repository root, run:

```sh
python3 -B scripts/verify_compose_native_consumer.py --offline
```

Omit `--offline` when dependencies are not cached locally. The verifier
([verify_compose_native_consumer.py](../scripts/verify_compose_native_consumer.py))
stages `:library` and `:parchment-compose-native` in a temporary scratch Maven
repository at version `0.0.0-compose-test`, verifies the release AAR byte for
byte (manifest `minSdk = 24`, `minCompileSdk = 37` / `minCompileMinorSdk = 1`,
zero resource symbols, archive package purity and Kotlin public API anchors via
[check_companion_payloads.py](../scripts/check_companion_payloads.py),
sources JAR, `proguard.txt`, `baseline-prof.txt`, and `lint.jar`), confirms that
sibling `:parchment-compose` and `:parchment-coroutines` consumer inventories
stay free of Compose Foundation, and compiles fresh isolated consumer builds
using both Gradle module metadata and Maven POMs against
[compose-native.tsv](../checks/consumers/compose-native.tsv) while rejecting
RecyclerView and Paging inputs and inspecting `javap` call sites.

### Check Compose compiler stability metrics

Generate Compose compiler metrics with [compose-stability.conf](compose-stability.conf)
and gate zero unstable public classes and 100% skippable restartable
composables with [check_compose_metrics.py](../scripts/check_compose_metrics.py):

```sh
./gradlew -p examples/compose :parchment-compose-native:compileReleaseKotlin \
  -PparchmentComposeMetrics=true --rerun-tasks
python3 -B scripts/check_compose_metrics.py compose-native/build/compose-metrics
```

See also [Parchment Compose](../compose/README.md) for Android `Adapter`
`AndroidView` hosts, [Coroutines for native collections](../coroutines/README.md)
for `Flow`/suspend bridges on native Views, and
[Run the showcase](../examples/compose/README.md#run-the-showcase) to launch
the full Compose Showcase app.
