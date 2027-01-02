# Compose hosts and lazy layouts

[Architecture](../ARCHITECTURE.md) · [Compose wrapper](../../compose/README.md) · [Native Compose](../../compose-native/README.md) · [Integration guide](../guides/jetpack.md)

Both libraries depend directly on the Java core. They have different owners for
the viewport, item lifetime and saved state. The [standalone build](../../examples/compose/settings.gradle.kts)
maps them to `:parchment-compose` and `:parchment-compose-native`.

## View hosts

[`CollectionHost`](../../compose/src/main/java/mobi/parchment/compose/internal/CollectionHost.kt) mounts a Parchment collection with `AndroidView`. List, grid
and pattern hosts construct their Views programmatically. The Android adapter,
layout manager and recycler keep the [normal View pipeline](frames.md).

[`ParchmentHostController`](../../compose/src/main/java/mobi/parchment/compose/ParchmentHostController.kt) exposes commands and observable state. [`HostMountController`](../../compose/src/main/java/mobi/parchment/compose/internal/HostMountController.kt)
tracks the mounted View and controller, shelf ID, adapter identity, state store
and configuration. It detaches the previous owner before a switch. Reset, release
and controller disposal all check which host they are cleaning up.

- [`HostControllerBridge`](../../compose/src/main/java/mobi/parchment/compose/internal/HostControllerBridge.kt) applies settings, observes viewport and item callbacks
  and releases registrations. [`HostFocusCoordinator`](../../compose/src/main/java/mobi/parchment/compose/internal/HostFocusCoordinator.kt) tracks descendant focus and
  pending focus requests across layout and window attachment.
- [`ParchmentNestedScroll`](../../compose/src/main/java/mobi/parchment/compose/ParchmentNestedScroll.kt) offers a direct host, shared touch drags, or shared
  drags and flings. The nested host updates its axis and returns parent
  consumption to [the native touch pipeline](input.md#parents-and-children).
  Switching modes uses the same mount coordinator.
- [`ParchmentComposeRow`](../../compose/src/main/java/mobi/parchment/compose/ParchmentComposeRow.kt) handles the opposite direction. A recycled row holds
  one `ComposeView` and keys its composition by item. Unbinding clears the slot.
  It opts out of hierarchy state saving so pooled rows do not collide by View ID.
  An attached composition context can support detached measurement and prefetch.

See [`ComposeHostLifecycleTest`](../../compose/src/test/java/mobi/parchment/compose/ComposeHostLifecycleTest.kt) and [`ComposeHostMaterial3NestedScrollTest`](../../compose/src/test/java/mobi/parchment/compose/ComposeHostMaterial3NestedScrollTest.kt).

## Lazy layouts

Native Compose uses `LazyLayout`, item providers and measure policies. Its API
lives in [mobi.parchment.compose.lazy](../../compose-native/src/main/java/mobi/parchment/compose/lazy).
The [package guard](dependencies.md#view-contracts) checks five internal packages
and rejects controller downcasts.

| Internal package | Work | May import from other internal packages |
|---|---|---|
| `core` | Scroll state, geometry helpers, prefetch and semantics | None |
| `focus` | Focus memory, beyond-bounds search and keyboard navigation | `core` |
| `layout` | Layout controllers, measure support and snap flight | `core`, `focus` |
| `motion` | Deck reducer and gestures, parallax measurement and placement | `core`, `focus` |
| `interactions` | Grid navigation, edge scrolling and gesture sessions | `core`, `focus` |

[`ParchmentState`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentState.kt) attaches to one layout owner at a time. [`SpatialScrollEngine`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/core/SpatialScrollEngine.kt)
tracks scroll position and remeasurement. `ScrollTargetResolver` maps commands
into offsets. `IndexedExtentSource` and `CarouselPageSource` expose optional
geometry. `StateFrameCache` lets the engine invalidate cached motion calculations
without knowing the concrete renderer.

[`BaseParchmentLayoutController`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/layout/BaseParchmentLayoutController.kt) prepares measurement against the current provider
and available space after padding. List, grid, pager and pattern controllers each
supply their own placement logic. [`SpatialGridController`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/layout/SpatialGridController.kt) consumes primitive
visible slots from `SpatialIndexEngine` for masonry and justified grids.
[`CarouselLayoutController`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/layout/CarouselLayoutController.kt) caches card geometry and [`CarouselMeasureSupport`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/layout/CarouselMeasureSupport.kt)
handles the masked item provider and focal fling behavior.

## Snapshots and edits

[`ParchmentSnapshot`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentSnapshot.kt) maps indices to stable IDs. Keys passed to `parchmentStableKey`
must be stable across recreation. [`ParchmentItemExtentProvider`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentItemExtentProvider.kt) supplies a
main-axis estimate or exact size without composing each intermediate item.
Its optional prefix sum excludes spacing. A changed generation invalidates the
cached estimates. On a missing prefix the list indexes individual estimates,
retries the lookup and retains prior measurements. For position-dependent
estimates, each contiguous measured range replaces the corresponding interval
of the provider sum. A move needs two new prefix endpoints per affected range.
A pure append only extends the estimate index. When the snapshot changes, the
list checks the captured keys of cached measurements against their expected
positions and discards mismatches.

[`PrependAnchorCore`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/core/PrependAnchorCore.kt) records `SnapshotBoundaryMeta` from a bounded set of keys,
including a middle key. These checks help identify appends before a load-state
footer and prepends behind a header or separator. Prepend detection runs even
when geometry must be rebuilt. To distinguish moves from inserts, it can
also check inserted keys against an earlier immutable snapshot or captured
keys of a small lazy collection. Sampling cannot prove arbitrary edits to
a large lazy collection. An unrecognized edit can rebuild geometry. The spatial controller
invalidates from the first changed position it can establish.

[`ParchmentPrefetcher`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/core/ParchmentPrefetcher.kt) manages lazy prefetch handles and cancels obsolete requests.
The [Paging 3 guide](../guides/paging3.md#native-compose) shows the application
side. The [Paging checks](../../checks/paging/README.md) exercise updates and separators.

## Restoration

The saver records a 64-bit pixel offset, first item and offset, and a stable
anchor when available. A scroll request without usable geometry clears the old
anchor and queues a target. An empty measure has three distinct cases.

| Input | Result |
|---|---|
| Items exist but padding or sizing leaves no usable viewport | Publish an empty window and retain the scroll position |
| No items yet and a restore is pending | Publish zero bounds and keep `PendingRestoreState` until usable data arrives |
| An active dataset clears with no pending restore | Reset bounds, index, offset and anchor |

If a host defers layout after a jump, the saver also records the whole pixels
accepted from a later drag. The restored layout measures the destination and
applies the drag from the nearest reachable edge. This keeps a drag away from
the end even when the requested item is too close to the end to align at the
top. Older saved states omit the extra field and imply no subsequent drag.
See [DeferredJumpTest](../../compose-native/src/test/java/mobi/parchment/compose/lazy/state/DeferredJumpTest.kt).

A successful measure consumes the pending state. [`CardDeckReducer`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/motion/CardDeckReducer.kt) similarly
distinguishes waiting for initial data from clearing a live deck. The
[`ParchmentCardDeckState`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentCardDeckState.kt) saver keeps the top index, last dismissal direction
and up to 64 undo positions. See [`NativeMeasureRestoreTest`](../../compose-native/src/test/java/mobi/parchment/compose/lazy/layout/NativeMeasureRestoreTest.kt) and [`ComposeConfigAndProcessDeathSoakTest`](../../compose-native/src/test/java/mobi/parchment/compose/lazy/state/ComposeConfigAndProcessDeathSoakTest.kt).

## Focus and placement

[`ParchmentFocusMemory`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/focus/ParchmentFocusMemory.kt) tracks the focused key and can retain a restoration target.
`LazyLayoutPinnableItem` lets focused content stay composed outside the ordinary
window. `parchmentTvFocusGroup` targets the scrollable's focus group.
`ParchmentSemanticsNode` handles accessibility in `core` and
`ParchmentKeyboardNavNode` handles key navigation in `focus`.

[`ViewportInsetBringIntoViewSpec`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/focus/ViewportInsetBringIntoViewSpec.kt) resolves both physical edges from current padding,
reverse layout and RTL. It takes the largest overlapping leading inset for content,
a sticky heading or pivot chrome so the same space is counted once. Padding-only
IME changes can trigger another reveal for the focused item.

[`ParchmentMorphContainer`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentMorphContainer.kt) reads an anchor and focus snapshot during composition.
It commits in `SideEffect` so discarded composition leaves focus untouched. The
destination requests focus after placement. A pending key can survive a rapid
return to the previous layout. See [`NativeTvFocusHardeningTest`](../../compose-native/src/test/java/mobi/parchment/compose/lazy/focus/NativeTvFocusHardeningTest.kt),
[`NativeEdgeToEdgeAndImeBringIntoViewTest`](../../compose-native/src/test/java/mobi/parchment/compose/lazy/focus/NativeEdgeToEdgeAndImeBringIntoViewTest.kt) and [`NativeMorphHandoffTest`](../../compose-native/src/test/java/mobi/parchment/compose/lazy/motion/NativeMorphHandoffTest.kt).

## Motion and interaction

- [`SnapPhysicsCore`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/layout/SnapPhysicsCore.kt) shares flight and settlement logic with focal carousels.
  When a projected coast crosses a finite edge, spline motion can carry residual
  velocity to a parent or overscroll effect. A blocked reduced-motion jump also
  computes impact velocity. See [`SnapBoundaryImpactTest`](../../compose-native/src/test/java/mobi/parchment/compose/lazy/motion/SnapBoundaryImpactTest.kt).
- [`SpatialMotionModifier`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/motion/SpatialMotionModifier.kt) pairs `CardTransformElement` with `CardSurfaceDrawElement`.
  The first applies the layer transform and clipping. The second shades the
  surface. A supplied `clipShape` or deck `cardShape` permits direct `SrcOver`
  shading. [`SpatialMotionFrameCache`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/internal/motion/SpatialMotionFrameCache.kt) reuses pose calculations and uses padded
  visibility limits only when clipping to padding is enabled.
- [`ParchmentDragRangeSelect`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentDragRangeSelect.kt) separates commit from cancellation. Back, Escape,
  Button B or disposal can restore the pre-gesture selection. A deck has its
  own interaction state and explicit cancellation. See [`CardDeckAndGesturesFuzzTest`](../../compose-native/src/test/java/mobi/parchment/compose/lazy/motion/CardDeckAndGesturesFuzzTest.kt).
- [`ParchmentAutoPlayController`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentAutoPlayController.kt) counts pause handles held by external controls.
  Releasing one leaves other focus holds and an explicit user pause intact.
  [`ParchmentPlaybackFocus`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentPlaybackFocus.kt) selects a playback candidate, while [`ParchmentViewability`](../../compose-native/src/main/java/mobi/parchment/compose/lazy/ParchmentViewability.kt)
  tracks visibility and impression dwell by key. See [`PlaybackAllocationAndOwnershipTest`](../../compose-native/src/test/java/mobi/parchment/compose/lazy/observers/PlaybackAllocationAndOwnershipTest.kt).
- The [parallax stage](parallax.md#other-hosts) takes geometry from Compose and
  resolves it through the same Java projector as the View hosts.
