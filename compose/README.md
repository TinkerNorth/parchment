# Parchment Compose

This Android library is an internal project in the [standalone Compose build](../examples/compose/README.md).
Build it from the repository root with JDK 21 and Android SDK 37.1.

```sh
./gradlew -p examples/compose :parchment-compose:assembleRelease
```

The build writes `compose/build/outputs/aar/parchment-compose-release.aar`.
The example uses a Gradle project dependency for the library and its transitive
dependencies. There is no published coordinate for this project.

For pure Jetpack Compose `LazyLayout` collections without `AndroidView` or
Android `Adapter` wrappers, see [Parchment Native Compose](../compose-native/README.md).

## Vertical lists and horizontal shelves

[Run the showcase](../examples/compose/README.md#run-the-showcase) or the
[comparison gallery](../examples/compose/README.md#run-the-gallery) to try an
Android adapter hosted in Compose on a device or emulator.

Use `ParchmentList` for a vertical Android adapter list and `ParchmentShelf`
for a horizontal one. Each shows the first item at the start of the viewport.
Keep the store above the collection and choose a stable ID for each list or
shelf sharing the store.

```kotlin
@Composable
fun PrintList(listId: Long, prints: Adapter, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentList(listId, prints, state, modifier)
}
```

Keep the adapter across recompositions. Give the rows stable IDs to restore the
selection and reading position when a new adapter replaces it. The
[vertical list tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/VerticalListTest.kt)
exercise modifier changes, adapter replacement, switching lists and disposal.

Controller-managed overloads of `ParchmentList` and `ParchmentShelf` also accept
a typed controller, `callbacks: ParchmentItemCallbacks`, and opt-in same-axis
nested scrolling via `nestedScroll: ParchmentNestedScroll`.

## Masonry grids

`ParchmentMasonryGrid` places each photo in the shortest column. Pass a positive
column count. An adapter implementing `ItemAspectRatios` (or
`MasonryItemAspectRatios`) supplies each photo’s width divided by its height
before binding. Other items default to squares.

```kotlin
@Composable
fun PhotoWall(id: Long, photos: Adapter, columns: Int, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentMasonryGrid(id, photos, columns, state, modifier)
}
```

Keep the same adapter and ID while changing the number of columns. The
[device tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/MasonryHostTest.kt)
check unequal photos, a clipped leading edge, accessibility columns and disposal.

## Justified photo rows

`ParchmentJustifiedGrid` fills each complete row and limits the height of a
partial last row. Pass a positive target height in pixels (`targetRowHeightPx: Int`)
or use the density-aware `Dp` overload (`targetRowHeight: Dp` from
[ParchmentDensity.kt](src/main/java/mobi/parchment/compose/ParchmentDensity.kt),
available for both `ShelfStateStore` and `ParchmentJustifiedGridController`).
The adapter can implement `ItemAspectRatios` to supply the width divided by the
height of each photo. Changing the target reflows the existing View.

```kotlin
@Composable
fun Album(id: Long, photos: Adapter, heightPx: Int, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentJustifiedGrid(id, photos, heightPx, state, modifier)
}
```

For right-to-left layouts enable `android:supportsRtl="true"` on the application.
The [album tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/JustifiedHostTest.kt)
check both directions, reflow of a partial row, a clipped leading edge and removal.

## Masked carousels

`ParchmentCarousel` takes a `CarouselStyle` supporting all five Material 3
`MaskedCarouselView.Preset` arrangements:

- `HERO`: one dominant card alongside cropped preview cards.
- `MULTI_BROWSE`: multiple large cards sized near `preferredCardWidthPx` with previews.
- `CENTERED_HERO`: one centered hero card framed symmetrically by leading and trailing previews.
- `UNCONTAINED`: uniform preferred-extent cards flowing smoothly off the viewport edge.
- `FULL_SCREEN`: a single full-viewport card along the main axis.

A single card fills the strip across presets. `CarouselStyle` also configures:

- `cornerRadiusPx: Float = 0f` (zero disables rounding).
- `hardwareShaderMasking: Boolean = true` (set `false` for the View’s outline or software path).
- `isVertical: Boolean = false` (set `true` for vertical carousels).
- `isCircular: Boolean = false` (set `true` for infinite circular wrapping).
- `itemMaskParallaxFactor: Float = 0.5f` (content alignment in `[0f, 1f]` inside clipped windows).
- `tapToFocus: Boolean = false` (set `true` so tapping a cropped preview card smoothly scrolls it into focus).

Use `rememberCarouselStyle(preset, preferredCardWidth, cornerRadius = 0.dp, hardwareShaderMasking = true)`
or `Density.carouselStyle(...)` from [ParchmentDensity.kt](src/main/java/mobi/parchment/compose/ParchmentDensity.kt)
to convert `Dp` dimensions via `LocalDensity` (and `.copy(...)` for vertical,
circular, parallax, or tap-to-focus options).

```kotlin
@Composable
fun Covers(id: Long, covers: Adapter, widthPx: Int, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    val style = CarouselStyle(
        preset = MaskedCarouselView.Preset.MULTI_BROWSE,
        preferredCardWidthPx = widthPx,
        cornerRadiusPx = 12f,
        isCircular = false,
        itemMaskParallaxFactor = 0.5f,
        tapToFocus = true,
    )
    ParchmentCarousel(id, covers, style, state, modifier)
}
```

The [device tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/CarouselHostTest.kt)
exercise visible card and preview bounds, preset changes, masking options and release.

## Fixed grids

Use `ParchmentGrid` for a vertical grid with a positive column count. Change the
count in composition to reflow the visible items. Keep the adapter and grid ID
stable across size changes. The grid accepts the same store as a list, or a
`ParchmentGridController` when you need adaptive `setMinLaneSize(minimumSizePx)`,
variable `GridSpanSizeLookup`, or snapping.

```kotlin
@Composable
fun PrintGrid(gridId: Long, prints: Adapter, columns: Int, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentGrid(gridId, prints, columns, state, modifier)
}
```

The [grid tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/FixedGridTest.kt)
compare item bounds with accessibility rows and columns, including a partial
last row. They also verify observer removal after a change of adapter or disposal.

## Pattern grids

Use `ParchmentPatternGrid` with a vertical `SectionLayout`. The layout applies to
the whole adapter or repeats from the start of each immediate section in a
sectioned adapter. A pinned heading occupies the first real item of each
nonempty section. The heading extent is in pixels.

```kotlin
@Composable
fun PrintMosaic(gridId: Long, prints: Adapter, layout: SectionLayout, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentPatternGrid(gridId, prints, layout, state, modifier)
}
```

Keep the same layout instance until the policy changes. For example, pass
`layout.withPinnedHeader(36)` to reserve a 36 pixel heading. Create that
derived policy once per change. The [pattern tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/PatternGridTest.kt)
check tile bounds, heading changes, repeated groups and adapter replacement.

## Paired lists

`ParchmentParallax` places a decorative vertical list behind a second vertical
list. Only the foreground accepts navigation, touch and accessibility input.
The foreground also owns the saved reading position. To change the artwork
independently, keep its foreground adapter and pair ID stable.

```kotlin
@Composable
fun Chapters(id: Long, artwork: Adapter, chapters: Adapter, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    val layers = ParallaxLayers(artwork, chapters)
    ParchmentParallax(id, layers, state, modifier)
}
```

The default pairs scenes in order. Pass `ParallaxOptions` to configure scene
mapping and the handoff point. The default rendering path uses Canvas.
Setting `hardwareBackgroundPlane = true` requests an optional hardware plane.
The View still checks eligibility. Set `motionEnabled = false` to disable
continuous travel. System motion preferences also apply.

The [paired tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/PairedHostTest.kt)
exercise a handoff while idle, a background-only replacement, foreground offset,
decorative accessibility, reduced-motion fallback and release of both adapters.

## Controllers, item callbacks, and prefetch

Every host composable has a controller-managed overload accepting a typed
subclass of `ParchmentHostController` (`@Stable`) and optional
`callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None`.

### `ParchmentHostController` and all eight host controllers

`ParchmentHostController(val state: ShelfStateStore)` enforces strict
single-owner attachment: attaching one controller to two live hosts
simultaneously throws `IllegalStateException`, while imperative calls safely
no-op while detached. It exposes snapshot-backed state (`isAttached`,
`viewport: ViewportState`, `firstVisiblePosition`, `lastVisiblePosition`,
`firstVisibleEdgePx`, `scrollOffsetPx`, `itemCount`, `scrollState`,
`focusedPosition`, `checkedItemIds`, `isCheckedItemRestoreRequired`, and
`prefetchConfig`) plus imperative and suspending operations (`scrollToPosition`,
`scrollToPositionWithOffset`, `scrollByPixels`, `stopScroll`, `selectPosition`,
`setFocusAlignment`, `focusPosition`, `observePlaybackFocus`, `isItemChecked`,
`setItemChecked`, `restoreCheckedItemIds`, `clearChoices`, and
`suspend fun smoothScrollToPosition(position): ScrollCompletion.Outcome?`).

Each host pairs with a typed subclass and two `rememberParchment*Controller`
factories (one allocating its own saveable `ShelfStateStore`, one binding a
shared `state: ShelfStateStore`):

| Host composable | Controller (`remember*`) | Host-specific APIs |
| --- | --- | --- |
| `ParchmentList` | `ParchmentListController` (`rememberParchmentListController`) | `setFollowTailThreshold(distancePx)`, `clearFollowTailThreshold()`, `setSnapAlignment(alignment)`, `smoothScrollToItemId(itemId, alignment = null)` |
| `ParchmentShelf` | `ParchmentShelfController` (`rememberParchmentShelfController`) | `setUseLogicalDirection(enabled)`, `setFollowTailThreshold(distancePx)`, `clearFollowTailThreshold()`, `setSnapAlignment(alignment)`, `smoothScrollToItemId(itemId, alignment = null)` |
| `ParchmentGrid` | `ParchmentGridController` (`rememberParchmentGridController`) | `resolvedLaneCount`, `setMinLaneSize(minimumSizePx)`, `clearMinLaneSize()`, `setSpanSizeLookup(lookup)`, `setSnapAlignment(alignment)`, `smoothScrollToItemId(itemId, alignment = null)` |
| `ParchmentPatternGrid` | `ParchmentPatternGridController` (`rememberParchmentPatternGridController`) | `setSnapAlignment(alignment)`, `smoothScrollToItemId(itemId, alignment = null)` |
| `ParchmentMasonryGrid` | `ParchmentMasonryGridController` (`rememberParchmentMasonryGridController`) | `laneCount` |
| `ParchmentJustifiedGrid` | `ParchmentJustifiedGridController` (`rememberParchmentJustifiedGridController`) | `targetRowHeightPx` |
| `ParchmentCarousel` | `ParchmentCarouselController` (`rememberParchmentCarouselController`) | `isHardwareShaderMaskingActive` |
| `ParchmentParallax` | `ParchmentParallaxController` (`rememberParchmentParallaxController`) | Routes scroll, focus, selection, and item callbacks strictly to the foreground plane; exposes `setSnapAlignment(alignment)`, `setFocusAlignment(alignment)`, and `isHardwareBackgroundPlaneActive` |

```kotlin
@Composable
fun ControlledList(listId: Long, prints: Adapter, modifier: Modifier = Modifier) {
    val controller = rememberParchmentListController()
    val callbacks = remember {
        ParchmentItemCallbacks(
            onItemClick = { position, itemId -> /* handle tap */ },
            onItemLongClick = { position, itemId -> true },
            multiSelectEnabled = true,
            onCheckedItemsChanged = { checkedIds -> /* sync selection */ },
        )
    }
    ParchmentList(
        listId = listId,
        adapter = prints,
        controller = controller,
        modifier = modifier,
        callbacks = callbacks,
        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
    )
}
```

### `ParchmentItemCallbacks` and `ParchmentPrefetchConfig`

- **`ParchmentItemCallbacks` (`@Immutable`):** Supplies `onItemClick: ((position: Int, itemId: Long) -> Unit)? = null`,
  `onItemLongClick: ((position: Int, itemId: Long) -> Boolean)? = null`,
  `multiSelectEnabled: Boolean = false`,
  `onCheckedItemsChanged: ((checkedIds: LongArray) -> Unit)? = null`, and
  `onItemFocused: ((position: Int, itemId: Long) -> Unit)? = null` (default
  `ParchmentItemCallbacks.None`, with a hidden binary-compatible 4-parameter
  constructor). Tested in
  [HostCallbacksTest.kt](../examples/compose/src/androidTest/java/mobi/parchment/compose/HostCallbacksTest.kt),
  [AllHostControllersTest.kt](../examples/compose/src/androidTest/java/mobi/parchment/compose/AllHostControllersTest.kt),
  and [ComposeBridgeTvFocusTest.kt](../examples/compose/src/androidTest/java/mobi/parchment/compose/ComposeBridgeTvFocusTest.kt).
- **`ParchmentPrefetchConfig` (`@Immutable`):** Assign to `controller.prefetchConfig`
  to opt into speculative item prefetch (`itemPrefetchCount` in `0..2`, default
  `0`) and concentric working ranges (`workingRangeSpec = WorkingRangeSpec.DEFAULT`).
  Defaults to `null` (or `ParchmentPrefetchConfig.Disabled`) so hosts perform
  zero speculative work unless explicitly enabled. Resetting to `null` or
  `Disabled` cancels active preparations immediately. See
  [ComposePrefetchOptInTest.kt](../examples/compose/src/androidTest/java/mobi/parchment/compose/ComposePrefetchOptInTest.kt).

## Pooled Compose rows, density helpers, and `@Preview` safety

- **`ParchmentComposeRow`:** A `FrameLayout` adapter row implementing
  `RowLifecycle` and AndroidX pooling-container semantics (`isPoolingContainer = true`,
  `ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool`) so
  Compose content can live inside recycled Android `Adapter` rows without
  repeated `ComposeView.setContent` calls. Supply an attached `ComposeViewContext`
  via `setComposeViewContext(context)` for detached measurement and prefetch,
  call `bindContent(itemKey) { ... }` to isolate `remember` state per `itemKey`,
  and check `hasComposition`; `onRowUnbound()` and `onRowReleased()` clear and
  dispose pooled compositions cleanly. See
  [ParchmentComposeRowTest.kt](../examples/compose/src/androidTest/java/mobi/parchment/compose/ParchmentComposeRowTest.kt).
- **`ParchmentDensity` helpers:** Use `rememberCarouselStyle(...)` or
  `Density.carouselStyle(...)` to build pixel-backed `CarouselStyle` values from
  `Dp` dimensions, and use the `targetRowHeight: Dp` overloads of
  `ParchmentJustifiedGrid` to avoid manual pixel conversion.
- **`@Preview` (`LocalInspectionMode`) safety:** Every host composable checks
  `LocalInspectionMode.current` and renders a lightweight sizing placeholder
  ([ParchmentPreview.kt](src/main/java/mobi/parchment/compose/ParchmentPreview.kt))
  during IDE preview rendering instead of inflating native Android views or
  binding adapters. Tested in
  [DensityAndPreviewTest.kt](../examples/compose/src/androidTest/java/mobi/parchment/compose/DensityAndPreviewTest.kt).

## Shelf state and same-axis nested scrolling

Call `rememberShelfStateStore()` once above the shelves that share a screen.
Pass the store and a unique stable ID to each shelf. The store saves its history
through Compose saved state. Keep the same shelf IDs across activity recreation.
The [consumer tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/StatefulShelfTest.kt)
exercise selection and pixel offsets across shelf changes, removal and recreation.

In a `LazyColumn`, use the same stable shelf ID for the item key and
`ParchmentShelf`. Scrolling a shelf out of view keeps its history.
`ShelfStateStore` is LRU-bounded (`ShelfStateStore.DEFAULT_MAX_SAVED_ENTRIES = 1024`
by default, or configurable via `ShelfStateStore(maxSavedEntries)` for any
`maxSavedEntries >= 1`) so long feeds stay well within Android’s Binder
transaction budget. Call `store.forget(shelfId)` when a shelf is permanently
removed and you want to discard its history early. The
[bounded state tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/BoundedSavedStateAndEvictionTest.kt)
and [lazy shelf test](../examples/compose/src/androidTest/java/mobi/parchment/compose/LazyShelfTest.kt)
verify LRU eviction, D-pad focus after view reuse, and saved-state bounds.

The [gesture test](../examples/compose/src/androidTest/java/mobi/parchment/compose/NestedShelfTest.kt)
starts each swipe over a shelf in a padded `LazyColumn`. Horizontal drags
and flings move the shelf. Vertical gestures move the column. Switching
between LTR and RTL preserves the shelf’s pixel offset and physical card
order. Enable `android:supportsRtl="true"` on the application so the
embedded view can follow layout direction changes.

When nesting a vertical `ParchmentList` inside a vertical Compose scrollable (or
a horizontal `ParchmentShelf` inside a horizontal Compose scrollable), use the
controller overload and opt into `ParchmentNestedScroll`:

- `ParchmentNestedScroll.NONE` (default): installs no nested-scroll wrapper;
  state-only overloads also use direct hosting without a bridge.
- `ParchmentNestedScroll.DRAG`: wraps the host in an internal
  `NestedScrollingChild` / `NestedScrollingParent` bridge sharing same-axis
  touch drag deltas with an ancestor Compose scrollable.
- `ParchmentNestedScroll.DRAG_AND_FLING`: shares both touch drag deltas and
  post-release settling fling frames along the same axis without requiring
  `parchment-recyclerview`.

The [nested scroll option tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/NestedScrollOptionTest.kt)
and [same-axis tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/NestedVerticalListTest.kt)
verify drag and fling handoff along the same axis.

The [AndroidView wrapper](src/main/java/mobi/parchment/compose/ParchmentShelf.kt)
takes a shelf ID, an Android adapter, the shared store (or controller) and an
optional Modifier. Keep the adapter stable while its contents belong to the same
shelf. The wrapper detaches it when Compose resets or releases the view.

The library requires API 24, bundles an ART baseline profile
([baseline-prof.txt](src/main/baseline-prof.txt)) and embedded Android Lint
checks (`lint.jar`), and exposes core Parchment, Compose runtime and UI types.
The RecyclerView pooling tests live in the example. The Java core keeps its own
API level and runtime dependency graph.

## Android TV focus and playback

All eight `:parchment-compose` View hosts and their controller bridge are
hardened for Android TV and Google TV D-pad entry, focus observation, nested
browse-shelf restoration, and playback coordination without adding Compose
Foundation or Leanback dependencies:

- **`FOCUS_AFTER_DESCENDANTS` across all eight hosts:** Every inflated host
  layout (`compose_shelf.xml`, `parchment_compose_list.xml`,
  `parchment_compose_grid.xml`, `parchment_compose_pattern_grid.xml`, and both
  `ParallaxView` and `parchment_compose_foreground` in
  `parchment_compose_pair.xml`) sets
  `android:descendantFocusability="afterDescendants"`, and programmatic hosts
  (`ParchmentMasonryGrid`, `ParchmentJustifiedGrid`, `ParchmentCarousel`, and
  `ParchmentNestedScrollHost`) set `ViewGroup.FOCUS_AFTER_DESCENDANTS` so
  initial D-pad entry reaches inner card controls cleanly instead of trapping
  on the outer `AndroidView` container.
- **`ParchmentHostController` focus and playback APIs:**
  - `setFocusAlignment(alignment: SnapAlignment?)` installs a Leanback-style
    reading line (such as `SnapAlignment.keyline(0.16, 0)` or
    `SnapAlignment.CENTER`), retains it across host reattachments, and resets
    it cleanly on detach/release (`ParchmentParallaxController` forwards both
    `setFocusAlignment` and `setSnapAlignment` to the foreground plane).
  - `focusPosition(position: Int): Boolean` focuses an already-drawn item
    immediately or reveals an off-screen item via `scrollToPosition` and
    requests focus once laid out.
  - `focusedPosition: Int` exposes Compose Snapshot-backed focus tracking
    (`AdapterView.INVALID_POSITION` when unfocused or detached), updated via a
    leak-free `ViewTreeObserver.OnGlobalFocusChangeListener` and reconciled
    cleanly when focus exits to surrounding Compose UI or re-enters the host.
  - `observePlaybackFocus(config = PlaybackFocusConfig.defaults(), eligibility = null, listener): ActivePlaybackFocusController?`
    connects TV focus-aware single-winner autoplay directly to the hosted
    collection (close the returned controller when observation ends).
- **`ParchmentItemCallbacks(onItemFocused = ...)`:** Receive
  `(position: Int, itemId: Long)` whenever focus moves to an adapter item—ideal
  for driving an instant preview hero banner on a 10-foot browse screen.
- **`ParchmentShelfController.setUseLogicalDirection(enabled: Boolean)`:**
  Configures RTL logical horizontal ordering on `ParchmentShelf`, retained
  across reattachments and reset cleanly on detach/release.
- **`ParchmentComposeRow` deterministic View IDs:** Sets
  `FOCUS_AFTER_DESCENDANTS` and assigns deterministic positive Android View IDs
  to its internal `ComposeView` and Compose content host view so
  `ShelfStateStore` / `LayoutManager.rememberShelfFocus` reliably restores the
  exact focused control inside recycled Compose rows without `View.NO_ID`
  failures.

Verified on emulator in
[ComposeBridgeTvFocusTest.kt](../examples/compose/src/androidTest/java/mobi/parchment/compose/ComposeBridgeTvFocusTest.kt).

## Verify the private Android consumer

Use Python 3.11 or later. From the repository root, run
`python3 -B scripts/verify_compose_consumer.py`.
Add `--offline` to use cached dependencies. The Android host checks run this
verification automatically.

The script stages core, Compose and [coroutines](../coroutines/README.md#verify-the-staged-archives)
in a temporary Maven repository at version `0.0.0-compose-test`.

Two fresh Android projects outside the checkout compile the same Kotlin
callers. Each declares only the Compose library. The script copies just
the core and Compose AARs into each project’s private repository, leaving
`parchment-coroutines` out of both. One project receives only Gradle
module metadata. The other receives only Maven POMs and disables metadata
redirection. Four [plain Kotlin builds](../coroutines/README.md#compile-a-plain-android-consumer)
exercise coroutines without Compose.

The verifier matches the staged Compose AAR to the local release output,
compares every Kotlin release source with the checkout and checks the core
and companion AAR bytes on both classpaths. It looks for
all eight host classes, the saver, `CarouselStyle`, `ParallaxLayers`, Kotlin
metadata, `proguard.txt`, `baseline-prof.txt`, `lint.jar`, and the five XML
layouts. Masonry, justified rows and the carousel create their views in code.
The layouts must match the source files byte for byte. Classes, resource
symbols and manifest entries must match the reviewed release contents. An extra
gallery class fails this check even when it shares a package with the library.

The staged library declares a minimum compile SDK of 37.1 in its AAR
metadata. Its manifest sets the minimum device API to 24.

The verifier checks each reader’s release compile and runtime classpaths
against `checks/consumers/compose.tsv`. The only direct requests are for
`parchment-compose` and the Kotlin standard library added by the plugin.
Both formats resolve the same artifacts. The only difference in selected
modules is the Compose BOM, which appears with Gradle metadata. At runtime,
Gradle reports the same AndroidX Core 1.16.0 file for the regular and ad hoc
variants. Both occurrences count.

Each reader rejects local file or project dependencies. The full Compose
Foundation artifact belongs to [Parchment Native Compose](../compose-native/README.md)
and the native layout example. RecyclerView is used in its device tests and
Paging in a separate test project. The readers check that all three stay out of
the library’s compile and runtime inputs.

The bytecode inspector verifies that both readers call the shelf, list, fixed
grid, pattern grid, masonry grid, justified grid, carousel, parallax pair
and state saver.

The script also builds an isolated non-launcher consumer APK (`checks/compose/apk`)
against the staged `parchment` and `parchment-compose` AARs and inspects its
merged manifest and DEX class list with `apkanalyzer` to confirm zero Compose
Foundation, RecyclerView, or Paging classes leak into the packaged APK.

The verification publication exists only when a scratch directory is supplied.
It has a local file destination and stays outside the signed release inventory.
