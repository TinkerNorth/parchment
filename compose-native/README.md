# Parchment Native Compose

Use `parchment-compose-native` for keyed composable items in a Foundation
`LazyLayout`. To keep an existing Android adapter, choose the
[Compose View hosts](../compose/README.md). To observe a View from Kotlin,
see [coroutines](../coroutines/README.md).

**3.2.0 source preview** · API 24+ · compile SDK 37.1 ·
[`mobi.parchment.compose.lazy`](src/main/java/mobi/parchment/compose/lazy)

[Stage the preview in your app](../docs/guides/jetpack.md) or
[run the Showcase](../examples/compose/README.md#run-the-showcase).
Parchment 3.1.0 on Maven Central has no Compose companion. To build this AAR
with JDK 21, run the following from the repository root.

```sh
./gradlew -p examples/compose :parchment-compose-native:assembleRelease
```

## Architecture and runtime boundary

The Kotlin API stays in `mobi.parchment.compose.lazy`. If you used
`mobi.parchment.compose.lazy.R` to access accessibility labels in an earlier
source preview, update that import to `mobi.parchment.compose.lazy.library.R`.
The resource names are unchanged.

The [module](build.gradle.kts) exposes core, Compose runtime, UI and
Foundation. It uses runtime-saveable and animation internally and adds no
RecyclerView, Paging or Compose View host dependency. The shared
`mobi.parchment.engine` APIs are private to the library group. The release
AAR includes a [baseline profile](src/main/baseline-prof.txt),
[accessibility strings](src/main/res/values/strings.xml), consumer R8 rules
and [embedded Android Lint checks](../lint/README.md).

## Lazy layouts

Pass unique, stable `Long` keys for items that can move. Prefer the model's
numeric ID. [`parchmentStableKey`](src/main/java/mobi/parchment/compose/lazy/ParchmentSnapshot.kt)
can convert other stable values, including Paging placeholder keys. Check
for collisions if you use hashes. The [Paging 3 example](../docs/guides/paging3.md#native-compose)
keeps temporary keys separate from real IDs.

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

Compose packs both dimensions into a single `Constraints` value. Exceptionally
long tiles keep their cross-axis size and fit the scroll axis before indexing.
Masonry uses each lane’s width, justified grids use the widest tile in each row,
and parallax measures each plane at its own width. If a pattern tile exceeds
the limit, the group scales its shared edges along the scroll axis. Prefetch,
focus, scrolling and `layoutInfo` use the resulting sizes.

For parallax or a custom overlay, attach
`Modifier.parchmentImageParallax(state, itemIndex, speed = 0.8f, maxTravelPx = 48f)`
or draw-phase `Modifier.parchmentSlotDecoration(state, itemIndex, itemKey, decoration)`.
The decoration now receives a read-only `ParchmentSlotDecorationScope` in place
of the former mutable state. Read its index, key, progress, focus and visible
fraction during `drawSlot`. The same scope is reused for subsequent draws, so
copy individual values if they must outlive that call.

Keep grid span, hinge policy and aspect ratio lookups cheap and consistent within
each snapshot. If any of those values change while you keep the same snapshot,
supply a new lookup instance. A new snapshot can recheck previous results even
when it only appends items. Regular grids with a custom span lookup can read
every position to determine the total row count. Omit the lookup for uniform
spans. Masonry and justified grids check only previously requested ratios,
including lookahead for justified rows. Unchanged frames reuse cached geometry.

Use the `items` extension for a list of models and the `items(count, key)`
member for an indexed source. `Modifier.animateItem()` is available inside
`ParchmentItemScope`. The card deck uses its own swipe and settle animations.

```kotlin
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition

@Composable
internal fun PrintMosaic(ids: List<Long>) {
    val mosaic = remember {
        parchmentPattern {
            group(
                GridPatternItemDefinition(0, 0, 2, 2),
                GridPatternItemDefinition(0, 2, 1, 1),
                GridPatternItemDefinition(1, 2, 1, 1),
            )
        }
    }
    LazyParchmentPattern(pattern = mosaic, spacing = 8.dp, modifier = Modifier.fillMaxSize()) {
        items(ids, key = { it }) { id ->
            BasicText("Print $id", Modifier.animateItem())
        }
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
- **Keyboard and accessibility navigation.** Home, End and jumps to an
  item take precedence over an ongoing programmatic animation. They leave
  an active drag or protected scroll in control. Page navigation uses the
  visible area inside clipped padding. An incompletely measured spatial
  collection reports unknown dimensions until it has packed the remaining
  items. Masonry can report its column count immediately.
- **`ParchmentSnapshot` and `ParchmentAnchor`:** Implement `ParchmentSnapshot`
  (extending core `StableIdLookup` with `itemCount`, `idAt(position)`, and
  `positionForStableId(stableId)`) and pass it to `snapshot(snapshot)` inside
  `ParchmentPatternScope` or `ParchmentCardDeckScope` for `O(1)` stable-ID
  lookups without copying key arrays. `ParchmentAnchor(itemId, position, edgeFromPadding)`
  resolves reading positions across edits via `positionIn(snapshot)`. The
  [`ParchmentAnchor` companion](src/main/java/mobi/parchment/compose/lazy/ParchmentSnapshot.kt)
  implements `Saver<ParchmentAnchor, Bundle>` directly.
- **Restoring a position.** A saved anchor survives initial empty pages, another
  save while loading, and a viewport temporarily consumed by padding. When data
  arrives, Parchment looks up the saved key before falling back to its index.
  Turning off circular scrolling keeps the key and its signed edge within
  finite scroll bounds. A live pager follows the keyed page across reorders.
  Item placement animations follow changes in screen position. Resizing
  a circular layout can move its virtual origin without moving the
  anchored item on screen.
  Clearing a populated collection resets its position.
- **Scrolling after an edit.** Once the layout provider exposes new rows,
  you can call `scrollToItem` before the next measurement. The new index and
  signed pixel offset take precedence over the previous anchor, including
  when jumping to the start. With empty data or no viewport, the latest
  request waits for a usable layout. If the provider still exposes the old
  nonempty collection, its bounds still apply.
- **Jumping near the end.** In a finite list, shelf or grid, a positive
  offset moves the row toward the leading edge and a negative one moves
  it away. If the remaining rows cannot fill the viewport at that offset,
  the layout shows earlier rows on the first jump. For example, in a
  256 px viewport with 48 px rows and 8 px gaps, jumping to the last
  row places its top at 208 px. The preceding four rows start at
  −16, 40, 96 and 152 px in a vertical list with no padding.
  Use the item index to choose the destination and the offset to position
  it. If the offset spans many unseen rows, the layout uses estimates
  and limits the number of skipped rows it measures. A later jump can
  refine the result as more of those rows become known.
- **Restoring a jump.** If a parent temporarily skips measurement,
  `rememberParchmentState` saves the requested position and any whole
  pixels the layout accepted from a subsequent drag. On recreation
  the drag starts from the position the layout can actually reach.
  If a jump stops at the end and the reader moves back five pixels,
  the restored screen stays five pixels from the end.
- **Following new rows.** Set a positive `followTailThreshold` to keep
  the end in view on append while the reader is within that distance
  of the end. Appending six 48 px rows to a 256 px viewport leaves
  the first new row 32 px above the top and the last flush with the
  bottom when there is no spacing or padding. A backward drag in that
  same callback starts at the new end. For example, moving back one
  pixel leaves the first new row 31 px above the top. To keep the
  previous reading position, scroll beyond the threshold before appending.
- **Deterministic programmatic reveals:** Use `scrollToItem(index, scrollOffset = 0)`,
  `animateScrollToItem(index, scrollOffset = 0)`, or
  `revealItem(key: Long, animate: Boolean = true): ParchmentScrollOutcome` which
  returns `COMPLETED`, `INTERRUPTED`, `REPLACED`, or `TARGET_REMOVED`.
- **Scrolling past estimated rows.** On finite lists, shelves and grids,
  a drag or fling can expose rows whose measured size differs from the
  estimate. The first layout fills the space left by shorter rows. If an
  end is closer than estimated, the scroll returns the remaining distance
  to its caller. A large overestimate can also cause a step to stop early
  to bound the number of offscreen rows measured in one frame. Use an
  index-based jump when the destination is a particular item.
  A backward drag can reuse the previous leading row even when the
  windows touch only at the spacing between rows. A longer step that
  skips unseen rows still depends on their estimated sizes.
- **Editing the collection and scrolling together.** Use stable keys to
  preserve the reading position across a prepend or trim. If the layout
  detects a changed collection before a drag, it refreshes the bounds
  before accepting the movement. If the host cannot measure that change
  yet, the drag returns zero and the caller retains the distance.
  A size provider can receive a generation query before input as well as
  during measurement. Keep that query inexpensive and free of side effects.
- **Jumping through a million rows.** Pass a `ParchmentItemExtentProvider` to
  `LazyParchmentList` or `LazyParchmentShelf` via `extentProvider`. Provide the
  main-axis size in pixels in `getItemExtent(position, vertical)`. For fast
  jumps, return an exact sum for the first `count` items from
  `getItemExtentPrefix(count, vertical)`, excluding spacing. For uniform
  rows, use `count.toLong() * rowHeightPx` to avoid integer overflow.
  With complete prefixes, a seek reads only logarithmically many sums.
  If a requested sum is unavailable, the engine indexes per-item estimates
  once for the current surface. This may read an estimate for every item.
  A drag, snap, offscreen pin or nested header can trigger the switch.
  The visible rows keep their positions and the switch itself contributes
  no scroll distance.
  Both paths retain measured sizes by key and
  avoid composing intermediate rows. [`ParchmentItemExtentProvider`](src/main/java/mobi/parchment/compose/lazy/ParchmentItemExtentProvider.kt)
  takes no viewport argument. When migrating from the View interface
  `ItemExtentProvider`, move the density conversion into composition. Change
  the provider or increment `getItemExtentGeneration` when the estimate at
  an existing position changes, including after a data edit.
- **Critically-damped snap fling and tap-to-focus:** Configure snapping on any
  list, shelf, grid, pattern, or pager with
  `rememberParchmentSnapFlingBehavior(state, alignment = SnapAlignment(0.5, 0.5), maxCellsPerFling = 0, magneticPolicy = null)`
  (`ParchmentSnapFlingBehavior`, optional
  `ParchmentMagneticSnapPolicy(captureRadiusPx, escapeVelocityPxPerSec)`), and
  align tapped items smoothly via
  `Modifier.parchmentTapToFocus(state, itemIndex, alignment = SnapAlignment.CENTER, enabled = true)`.

### Supply uniform row sizes

`Dp` arguments such as `spacing` use the screen density. For `Px` arguments
such as `candidateOverscanPx`, `maxTravelPx` and extent estimates, use
`LocalDensity`. This list keeps its measured row and its prefix sum in sync.

```kotlin
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider

private class UniformRows(private val heightPx: Int) : ParchmentItemExtentProvider {
    override fun getItemExtent(position: Int, vertical: Boolean): Int = heightPx
    override fun getItemExtentPrefix(count: Int, vertical: Boolean): Long = count.toLong() * heightPx
}

@Composable
internal fun PrintIndex() {
    val height = 56.dp
    val heightPx = with(LocalDensity.current) { height.roundToPx() }
    val rows = remember(heightPx) { UniformRows(heightPx) }
    LazyParchmentList(extentProvider = rows) {
        items(count = 1_000_000, key = { it.toLong() }) { index ->
            BasicText("Print $index", Modifier.fillMaxWidth().height(height))
        }
    }
}
```

## 3D spatial motion and card deck

### Spatial motion policies and presets

`Modifier.parchmentSpatialMotion(state, itemIndex, policy, cullOffscreen = false, clipShape = null)`
evaluates a [`ParchmentSpatialMotionPolicy`](src/main/java/mobi/parchment/compose/lazy/ParchmentSpatialMotionPolicy.kt)
during placement and drawing. Built-in presets reuse the input pose. A custom
policy receives an immutable `ParchmentMotionPose` and writes to the reusable
`ParchmentMotionTransformScope`.

- Raises visible focused cards above their siblings and suppresses focus on
  hidden cards (`visible = false`).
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

Use `rememberParchmentCardDeckState(initialTopIndex = 0)` with
`LazyParchmentCardDeck`. It composes up to `visibleDepth + 1` cards.
The extra card stays composed and measured at rest. The deck places it
only while a swipe or spring has nonzero progress, so a tap in a gap
between visible cards can reach the parent. Placement callbacks on that
card first run when it appears.

- **Defaults:** `visibleDepth = 3`, `scaleStep = 0.05f`, `offsetStep = 18.dp`,
  `fanRotationDeg = 2.5f`, `dismissThresholdFraction = 0.38f`, and
  `allowedDirections` defaulting to all four `ParchmentCardSwipeDirection`
  values (`LEFT`, `RIGHT`, `UP`, `DOWN`), with `onCardDismissed(index, key, direction)`.
  To restrict directions, replace the previous set with an immutable value such as
  `ParchmentCardSwipeDirections(ParchmentCardSwipeDirection.LEFT, ParchmentCardSwipeDirection.RIGHT)`.
  The D-pad can move focus out of the deck in directions the deck does not handle.
- A release projects the drag forward using recent motion on each axis.
  Slowing down in one direction does not count as a reversal. Swiping
  back before lifting can cancel a dismissal or throw the card the other
  way. After a pause, distance determines the outcome until movement
  resumes beyond touch slop.
- If a change to the font scale or touch settings restarts pointer handling
  while a card is held, the interrupted drag returns to rest. Releasing
  the old touch leaves the top card and undo history unchanged.
- Read `swipeProgressX`, `swipeProgressY` and `activeSwipeDirection` in a
  graphics layer to follow a drag. Supply `cardShape` for clipped
  `BlendMode.SrcOver` dimming. Unclipped cards use `BlendMode.SrcAtop` with
  an offscreen layer.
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
`cornerRadius: Dp = 0.dp`, and `focalSnap: Boolean = false`. Enable
`focalSnap` to settle flings at reachable focal offsets. Give cards stable
keys to retain the reading position across reorders. On resize and restore,
the signed distance from the saved card’s focal point scales with the card
width plus spacing. Explicit scroll offsets remain in pixels. If a circular
preview appears at both edges, the larger visible copy owns the card.
Directional focus searches can select the other edge.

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
  and `ParchmentIndicatorDimensions`. Unbounded indicators stop growing at
  Compose’s measurement limit. The final interval of an uncontained
  carousel can be shorter than one card. Its midpoint advances the indicator
  and the spoken page number. The page count includes all items. The canvas
  clip limits drawing of dots, pills and bars. For a fixed window that follows
  the current page on large collections, use `SCROLLING_DOTS`.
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
The [predictive back tests](src/test/java/mobi/parchment/compose/lazy/interactions/NativePredictiveBackInteropTest.kt)
cover cancellation during selection, deck interaction and layout changes.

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.rememberParchmentAccordionState

@Composable
internal fun Chapters() {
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
- Hoist `rememberParchmentItemGestureState(state)` and attach
  `Modifier.parchmentItemGestures(key, index, gestureState, config, callbacks)`.
  Gestures are off by default. Enable `dragEnabled` for long-press reorder
  and set `swipeStartEnabled` or `swipeEndEnabled` for the directions the item
  handles. Supply the matching `ParchmentItemGestureCallbacks`. A disabled
  direction leaves the gesture available to a parent pager. The
  [pager tests](src/test/java/mobi/parchment/compose/lazy/interactions/NativeHorizontalPagerNestingTest.kt)
  cover LTR and RTL.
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
  `LazyParchmentShelf`, `LazyParchmentGrid`, `LazyParchmentMasonryGrid`,
  `LazyParchmentJustifiedGrid` and both pattern orientations. The policy
  also applies when a prepend coincides with a change to the viewport width,
  the size provider or its generation.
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
  Replacing the filter or changing Compose state read by the filter updates
  active and upcoming playback while the feed is idle. Use observable state
  for changing eligibility. Mutating a plain field cannot trigger an update
  on its own. Keep the filter free of side effects and independent of the
  playback decisions it helps produce. A filter that rejects the active item
  can keep changing its own result. Eligibility changes preserve the current velocity sample and
  dwell period for an item that remains eligible.
  If the collection leaves composition while the observers stay mounted,
  pending impressions stop and playback clears. Reattaching a collection
  refreshes offscreen candidates even if the same rows are still visible.
- **Foldable hinge bounds:** Provide host-local hinge geometry through
  `LocalParchmentHingeBounds` using dependency-free `ParchmentHingeBounds`
  (`ParchmentHingeBounds.None`, `computeBookPaneSplit`, `preferredSnapAlignment`,
  `ParchmentHingePaneSplit`). `LazyParchmentGrid` splits two or more columns
  around a separating vertical hinge inside the padded content. Override
  `GridSpanSizeLookup.getHingeSpanPolicy` with `LEFT_PANE_ONLY` or
  `RIGHT_PANE_ONLY` to limit an item to the physical left or right pane,
  including in RTL. The default `SPAN_ACROSS` allows banners to cross the
  fold. Each pane reduces horizontal gaps to fit its columns. When columns
  outnumber pixels, the remaining columns share the last available pixel.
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
  Callbacks may navigate away or stop the host lifecycle. Stopping cancels
  pending impressions and clears the visible keys. Tracking starts a new
  dwell period when the host restarts.
  Both playback and viewability measure dwell using Android uptime. The
  main looper signals a deadline and the composition dispatcher runs the
  evaluation. In tests, advance the Android looper and drain the dispatcher.
  Advancing a virtual coroutine or frame clock alone cannot fire the alarm.
- **Lookahead prefetch and working ranges:** Configure `state.prefetchConfig`
  with `ParchmentPrefetchConfig(lookaheadCount = 2, workingRangeObserver = null)`
  (`Default`, `Disabled`) and observe entering/exiting indices via
  `ParchmentWorkingRangeObserver` receiving `ParchmentWorkingRange(firstIndex, lastIndex, direction)`.
  The next measure updates the range even at rest. For example, when a list
  grows from one visible row to two, the default range moves from indices
  1–2 to 2–3 if those rows exist. Only 1 exits and 3 enters. Disabling
  prefetch or replacing the observer sends exits for all its active indices.
  A replacement observer receives the current indices as entries.
  Callbacks run synchronously during measurement or disposal. Keep them
  short and defer programmatic scrolling to a later frame while the layout
  is attached. Scrolling directly in the callback can reenter measurement.
- **Adaptive Refresh Rate (ARR) and workload hints:** Attach
  `Modifier.parchmentFrameRate(state, enabled = true)` (`resolveParchmentFrameRateCategory`)
  to vote `FrameRateCategory.High` while scrolling and `FrameRateCategory.Default`
  at rest without caller recomposition. On fixed-rate TVs and TVs without
  confirmed ARR support, the modifier skips both the graphics layer and the vote.
  Detaching the modifier releases its vote. Attach
  `Modifier.parchmentWorkloadHints(state, sink, flingVelocityThresholdPxPerSec = 1_500f)`
  to bridge post-idle touch-downs, fast flings, and programmatic jumps to core's
  zero-native `WorkloadHintSink` SPI (such as [`:parchment-adpf`](../adpf/README.md)).
  The observer samples scroll speed over at least 16 ms, including movement
  delivered with the end of a scroll. A drag start after 100 ms of idle time
  qualifies for `TOUCH_DOWN`. All hints share a 250 ms cooldown. Item commands
  such as `scrollToItem` and `animateScrollToItem` qualify for `PROGRAMMATIC_JUMP`.
  Raw deltas and layout corrections alone do not count as item commands.

## Android TV, Google TV, and 10-foot UI

Give every card a focusable target. Place `parchmentPlaybackFocusTarget`
before `clickable` or `focusable` so it observes that target. The modifier
reports focus. The card still needs an action and a visible focus state.

Choose one alignment strategy per card. In this example, the pivot aligns
the card's leading edge (`itemFraction = 0f`) at 16% of the viewport. The
shelf already installs `parchmentTvFocusGroup()` for focus restoration.

```kotlin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.parchmentPlaybackFocusTarget
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentState

@Composable
internal fun VideoShelf(ids: List<Long>, open: (Long) -> Unit) {
    val state = rememberParchmentState()
    val focus = rememberParchmentPlaybackFocusState(state)
    val pivot = remember { ParchmentPivotBringIntoViewSpec(pivotFraction = 0.16f) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivot) {
        LazyParchmentShelf(state = state, modifier = Modifier.height(96.dp)) {
            items(count = ids.size, key = { ids[it] }) { index ->
                val id = ids[index]
                BasicText(
                    "Video $id",
                    Modifier.width(160.dp).height(96.dp)
                        .parchmentPlaybackFocusTarget(focus, index, id)
                        .clickable { open(id) },
                )
            }
        }
    }
}
```

- For per-card alignment, omit the custom pivot and put
  `Modifier.parchmentFocusToAlign(state, index, alignment)` before the focus
  target. Combining both strategies can request two scrolls to different
  offsets. `SnapAlignment.keyline(0.16, 0)` aligns the **center** of the item.
  The [Showcase shelves](../examples/compose/showcase/src/main/java/mobi/parchment/showcase/ui/stages/social/SocialRenderers.kt)
  use a pivot.
- The default `preferFocusedItem = true` gives visible, eligible focused
  items priority after the configured dwell. Observe `focus.activePlaybackKey`
  for playback and `focus.upcomingPlaybackKey` for preloading. The app owns
  the player. The [media browser](../examples/compose/showcase/src/main/java/mobi/parchment/showcase/ui/stages/media/MediaRenderers.kt)
  demonstrates reporting focus by stable ID.
- Supply `contentPadding` for insets. The pivot accounts for sticky headers
  and both edges even with `clipToPadding = false`. Keep room across the
  scroll axis for focus highlights. See [focus tests](src/test/java/mobi/parchment/compose/lazy/focus/NativeTvFocusHardeningTest.kt)
  and [keyboard and inset tests](src/test/java/mobi/parchment/compose/lazy/focus/NativeEdgeToEdgeAndImeBringIntoViewTest.kt).
- For an edge-to-edge list with editable rows, pass
  `WindowInsets.systemBars.union(WindowInsets.ime).asPaddingValues()` as
  `contentPadding`. Apply each inset once. As the keyboard opens, the list
  brings the field into view if it fits below any pinned header. It follows
  the caret when the field is taller than the available space or a nested
  focus group reports only the caret. See the
  [system keyboard test](../examples/compose/src/androidTest/java/mobi/parchment/compose/lazy/NativeImeInstrumentedTest.kt).
- `ParchmentCarouselOptions(focusToFocus = true)` expands a focused preview
  into its focal slot. Use `Modifier.parchmentAutoPlayFocusPause(controller)`
  for controls outside the carousel. Only the top deck card takes focus.
  D-pad arrows dismiss in allowed directions and `ButtonB` can undo a dismissal.
- Set `ParchmentHapticDetentConfig(soundFallbackEnabled = true)` to request
  sound when haptics are unavailable. Keep the default `false` for silent
  navigation.

## Verification and Compose stability metrics

### Verify the isolated consumer build

Run this check from the repository root with Python 3.11 or later.

```sh
python3 -B scripts/verify_compose_native_consumer.py --offline
```

Omit `--offline` if dependencies are missing from the cache. The
[verifier](../scripts/verify_compose_native_consumer.py) stages core and native
Compose in a temporary Maven repository. It checks the AAR, Kotlin sources,
HTML documentation and metadata. Two isolated builds compile the
[reader](../checks/compose-native/src/main/java/probe/lazy/Reader.kt)
using Gradle module metadata and Maven POMs separately. The verifier compares
the [dependency inventory](../checks/consumers/compose-native.tsv), rejects
RecyclerView and Paging dependencies and inspects the compiled calls.

### Check Compose compiler stability metrics

Generate metrics with [compose-stability.conf](compose-stability.conf).
The [metrics check](../scripts/check_compose_metrics.py) requires stable public
classes and skippable restartable composables. Pass the release AAR so the
checker can distinguish the public API from internal implementation details.

```sh
./gradlew -p examples/compose :parchment-compose-native:compileReleaseKotlin \
  :parchment-compose-native:assembleRelease -PparchmentComposeMetrics=true --rerun-tasks
python3 -B scripts/check_compose_metrics.py compose-native/build/compose-metrics \
  --archive compose-native/build/outputs/aar/parchment-compose-native-release.aar \
  --allowlist checks/compose-metrics/allowlist.txt
```

See also [Parchment Compose](../compose/README.md) for Android `Adapter`
`AndroidView` hosts, [Coroutines for native collections](../coroutines/README.md)
for `Flow`/suspend bridges on native Views, and
[Run the showcase](../examples/compose/README.md#run-the-showcase) to launch
the full Compose Showcase app.
