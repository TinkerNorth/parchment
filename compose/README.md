# Host Parchment Views in Compose

Use `parchment-compose` when an Android `Adapter` already owns your rows.
Each host embeds a Parchment View with `AndroidView`. The library exposes
Compose runtime and UI and adds no Foundation, RecyclerView or Paging
dependency. For composable items, choose [native Compose](../compose-native/README.md).
For flows on a View, see [coroutines](../coroutines/README.md).

**3.2.0 source preview** · API 24+ · compile SDK 37.1 ·
[`mobi.parchment.compose`](src/main/java/mobi/parchment/compose)

[Stage the preview in your app](../docs/guides/jetpack.md) or try the
[comparison gallery](../examples/compose/README.md#run-the-gallery).
Parchment 3.1.0 on Maven Central has no Compose companion. To build just this
AAR with JDK 21, run the following from the repository root.

```sh
./gradlew -p examples/compose :parchment-compose:assembleRelease
```

## Vertical lists and horizontal shelves

Use `ParchmentList` for a vertical collection and `ParchmentShelf` for a
horizontal one. Keep the adapter stable across recompositions. Use a unique
collection ID for each history in the store and stable row IDs to restore the
selection and reading position across adapter replacement.

Hosts follow the adapter instance supplied by each recomposition, even if
two instances compare equal. If you store such adapters in Compose state,
use `mutableStateOf(adapter, referentialEqualityPolicy())` so replacing an
equal instance triggers recomposition.

```kotlin
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.rememberShelfStateStore

@Composable
internal fun PrintList(listId: Long, prints: Adapter, modifier: Modifier = Modifier) {
    val store = rememberShelfStateStore()
    ParchmentList(listId, prints, store, modifier)
}
```

The [vertical list tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/VerticalListTest.kt)
exercise adapter replacement, switching lists and disposal. See
[Paging 3](../docs/guides/paging3.md#adapter-hosted-in-compose) for a list
that loads data as the user scrolls.

## Choose a grid or a paired list

Each host has an overload accepting a `ShelfStateStore` and one accepting a
typed controller. The [consumer examples](../checks/compose/src/main/java/probe/shelf/Reader.kt)
show the full calls and imports for all eight hosts.

| Host | What to supply |
| --- | --- |
| [`ParchmentGrid`](../examples/compose/src/androidTest/java/mobi/parchment/compose/FixedGridTest.kt) | A positive column count. For adaptive columns, set `controller.minLaneSizePx` and read `resolvedLaneCount`. Changing the fixed column count clears that override. Use `spanSizeLookup` for wider tiles. |
| [`ParchmentPatternGrid`](../examples/compose/src/androidTest/java/mobi/parchment/compose/PatternGridTest.kt) | A vertical `SectionLayout`. A repeating pattern restarts at each immediate section. A pinned header uses the first real item in each nonempty section. |
| [`ParchmentMasonryGrid`](../examples/compose/src/androidTest/java/mobi/parchment/compose/MasonryHostTest.kt) | A positive column count. The shortest column receives the next photo. Implement `ItemAspectRatios` on the adapter to provide width divided by height before binding. |
| [`ParchmentJustifiedGrid`](../examples/compose/src/androidTest/java/mobi/parchment/compose/JustifiedHostTest.kt) | A positive `targetRowHeight: Dp` or `targetRowHeightPx: Int` and optional `ItemAspectRatios`. Each complete row fills the available width. |
| [`ParchmentParallax`](../examples/compose/src/androidTest/java/mobi/parchment/compose/PairedHostTest.kt) | `ParallaxLayers(background, foreground)`. The foreground owns navigation, accessibility, callbacks and scroll history. Keep the pair ID and foreground adapter when replacing the artwork. |

Convert dimensions that take pixels using the current density. Keep a derived
layout until the source layout or the measured header height changes.

```kotlin
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout

@Composable
internal fun PrintMosaic(id: Long, prints: Adapter, layout: SectionLayout) {
    val headerPx = with(LocalDensity.current) { 36.dp.roundToPx() }
    val pinned = remember(layout, headerPx) { layout.withPinnedHeader(headerPx) }
    ParchmentPatternGrid(id, prints, pinned, rememberShelfStateStore())
}
```

## Masked carousels

Choose `HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED` or
`FULL_SCREEN`. Both [`rememberCarouselStyle` and `Density.carouselStyle`](src/main/java/mobi/parchment/compose/ParchmentDensity.kt)
accept all nine style arguments directly. The first two are the preset and
preferred card width. The remaining arguments default to `cornerRadius = 0.dp`,
`hardwareShaderMasking = true`, `isVertical = false`, `isCircular = false`,
`itemMaskParallaxFactor = 0.5f`, `tapToFocus = false` and `focalSnap = false`.
The resulting `CarouselStyle` stores dimensions in pixels.

```kotlin
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.rememberCarouselStyle
import mobi.parchment.compose.rememberParchmentCarouselController
import mobi.parchment.widget.adapterview.MaskedCarouselView

@Composable
internal fun Covers(id: Long, covers: Adapter, modifier: Modifier = Modifier) {
    val controller = rememberParchmentCarouselController()
    val style = rememberCarouselStyle(
        preset = MaskedCarouselView.Preset.CENTERED_HERO,
        preferredCardWidth = 180.dp,
        cornerRadius = 12.dp,
        tapToFocus = true,
        focalSnap = true,
    )
    ParchmentCarousel(id, covers, style, controller, modifier)
}
```

`tapToFocus` reveals a tapped preview. `focalSnap` settles drags and flings
at a reachable focal offset. Read `ParchmentCarouselController.currentFocalPosition`
for the closest item (`-1` when empty or detached). Use
`focalOffsetForPosition(position)` for its target scroll offset in pixels
(`0L` before measurement or when detached). See the
[carousel tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/CarouselHostTest.kt).

## Controllers, item callbacks, and prefetch

Use a controller to observe the viewport, move to a row or handle item events.
Each `rememberParchment*Controller()` creates a saveable store or accepts an
existing one. A controller can attach to only one live host. Make imperative
calls from effects or event handlers on the main thread.

```kotlin
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import mobi.parchment.compose.ParchmentHostPrefetchConfig
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentNestedScroll
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.widget.adapterview.PrependAnchorPolicy

@Composable
internal fun ControlledList(id: Long, rows: Adapter, open: (Long) -> Unit, modifier: Modifier = Modifier) {
    val controller = rememberParchmentListController()
    LaunchedEffect(controller) {
        controller.prefetchConfig = ParchmentHostPrefetchConfig(itemPrefetchCount = 1)
        controller.prependAnchorPolicy = PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
    }
    ParchmentList(
        listId = id,
        adapter = rows,
        controller = controller,
        modifier = modifier,
        callbacks = ParchmentItemCallbacks(onItemClick = { _, itemId -> open(itemId) }),
        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
    )
}
```

- [`ParchmentHostController`](src/main/java/mobi/parchment/compose/ParchmentHostController.kt)
  exposes `isAttached`, `viewport`, `scrollOffsetPx`, `scrollState` and
  `checkedItemIds`. `smoothScrollToPosition` returns a nullable
  `ScrollCompletion.Outcome`. A detached or rejected request returns `null`.
  Once submitted, cancellation ends the wait. Use `stopScroll()` to halt motion.
- Set `itemMotionPolicy`, `hapticDetentConfig`, `prependAnchorPolicy`,
  `foldHingeBounds` (host-local pixels) and `focusAlignment` as Kotlin
  properties. They survive reattachment. Use `refreshItemMotion()` when the
  installed policy's inputs change.
- Lists, shelves, fixed grids, pattern grids and the parallax foreground
  support `snapAlignment`, `useLogicalDirection` and
  `smoothScrollToItemId(itemId, alignment)`. On lists and shelves, set
  `followTailThresholdPx` to a nonnegative distance or `null` to disable it.
- [`ParchmentItemCallbacks`](src/main/java/mobi/parchment/compose/ParchmentItemCallbacks.kt)
  accepts click, long-click, focus and selection callbacks. Use stable IDs
  with `multiSelectEnabled` and observe `onCheckedItemsChanged`. If a
  recomposition clears the selection by disabling it or replacing the adapter,
  that recomposition's callback receives the change. The controller releases
  item callbacks when Compose pools or disposes the host. Supply callbacks
  again on the next mount.
- [`ParchmentHostPrefetchConfig`](src/main/java/mobi/parchment/compose/ParchmentHostPrefetchConfig.kt)
  takes `itemPrefetchCount` in `0..2` and a `workingRangeSpec`. Assign
  `null` or `ParchmentHostPrefetchConfig.Disabled` to cancel preparations.
  The [prefetch tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/ComposePrefetchOptInTest.kt)
  cover the disabled default and opt-in behavior.

## Pooled Compose rows and previews

For a composable inside a recycled Android row, use
[`ParchmentComposeRow`](src/main/java/mobi/parchment/compose/ParchmentComposeRow.kt).
Supply an attached `ComposeViewContext` via `setComposeViewContext` before
detached measurement or prefetch. Call `bindContent(itemKey) { … }` on each
bind so remembered state stays with its key. Unbinding clears the slot and
release disposes the composition. The internal `ComposeView` uses `View.NO_ID`
and the row skips View hierarchy saving. Hoist durable state by item ID.
See [pooled row tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/ParchmentComposeRowTest.kt).

During IDE preview, the hosts render a [sizing placeholder](src/main/java/mobi/parchment/compose/internal/ParchmentPreview.kt)
without binding the adapter. Use the [Showcase](../examples/compose/README.md#run-the-showcase)
to inspect real rows and gestures.

## Shelf state and same-axis nested scrolling

Call `rememberShelfStateStore()` above shelves sharing a screen. In a
`LazyColumn`, use each shelf ID for both the item key and `ParchmentShelf`.
The store keeps up to 1,024 histories by default and evicts the least
recently used entry when full. Choose a smaller bound with
`rememberShelfStateStore(maxSavedEntries)` or call `store.forget(shelfId)`
when removing a shelf permanently. See [saved-state tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/BoundedSavedStateAndEvictionTest.kt).

A horizontal shelf inside a vertical column supports [cross-axis gestures](../examples/compose/src/androidTest/java/mobi/parchment/compose/NestedShelfTest.kt).
For a parent that scrolls along the **same axis**, give the child bounded
space. Use the controller overload on the list, shelf, four grids or carousel.
The parallax pair and store-only overloads have no `nestedScroll` parameter.

| `ParchmentNestedScroll` | Parent participation |
| --- | --- |
| `NONE` (default) | Direct hosting without a nested-scroll wrapper |
| `DRAG` | Share touch drag distances with the ancestor |
| `DRAG_AND_FLING` | Also hand off settling frames after release |

The [nested host tests](src/test/java/mobi/parchment/compose/ComposeHostMaterial3NestedScrollTest.kt)
exercise app bar collapse, parent consumption, wrapper disposal and changing a
carousel's axis while attached.

## Android TV focus and playback

Make the card or its control focusable (`android:focusable="true"`) and give
it a visible focused state. All eight hosts allow focus to reach descendants.
A keyline needs an actual focused child. Set `controller.focusAlignment` to
`SnapAlignment.keyline(0.16, 0)` to align the card's center at 16% of the
viewport. Use `focusedPosition` or `onItemFocused` for preview updates and
`focusPosition(position)` to reveal and focus an item. Set
`useLogicalDirection = true` on a shelf controller for logical RTL order.

For playback, register a [`ParchmentPlaybackFocusHandle`](src/main/java/mobi/parchment/compose/ParchmentPlaybackFocusHandle.kt)
even before attachment. It rebinds when the host changes. Close it when
the observer leaves composition.

```kotlin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import mobi.parchment.compose.ParchmentHostController
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener

@Composable
internal fun WatchPlayback(controller: ParchmentHostController, listener: OnActivePlaybackItemListener) {
    DisposableEffect(controller, listener) {
        val handle = controller.observePlaybackFocus(listener = listener)
        onDispose { handle.close() }
    }
}
```

See [TV focus tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/ComposeBridgeTvFocusTest.kt)
and the [host lifecycle tests](src/test/java/mobi/parchment/compose/ComposeHostLifecycleTest.kt).

## Verify the private Android consumer

Run `python3 -B scripts/verify_compose_consumer.py` from the repository root
with Python 3.11+ and `apkanalyzer`. Add `--offline` if dependencies are cached.

The [verifier](../scripts/verify_compose_consumer.py) stages core, the View
hosts and [coroutines](../coroutines/README.md#verify-the-staged-archives)
in a temporary Maven repository. It checks AARs, Kotlin sources, HTML docs,
[baseline profiles](src/main/baseline-prof.txt), consumer rules and embedded
[Android Lint](../lint/README.md). Two isolated Android projects compile the
[host reader](../checks/compose/src/main/java/probe/shelf/Reader.kt) against
Gradle module metadata and Maven POMs separately. The verifier compares the
[dependency inventories](../checks/consumers/compose.tsv) and inspects a
[consumer APK](../checks/compose/apk) for Foundation, RecyclerView and Paging
classes. [Plain Kotlin consumers](../coroutines/README.md#compile-a-plain-android-consumer)
run independently of Compose.
