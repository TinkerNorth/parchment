# Parchment patterns for AndroidX RecyclerView

Keep your AndroidX adapter and view holders. Install `PatternLayoutManager`
to repeat a group of tiles across a finite dataset. RecyclerView still owns
recycling, adapter updates, decorations, nested scrolling and item animations.

To install the published bridge from Maven Central, add
`implementation("mobi.parchment:parchment-recyclerview:3.1.0")` to the app
module. This includes Parchment core and AndroidX RecyclerView 1.4.0. Use
`google()` and `mavenCentral()`, `compileSdk` 37 or later and `minSdk` 21 or later.

For the **3.2.0 source preview**, use a separate version and repository.
To try both Maven artifacts locally, run
`./gradlew -PVERSION_NAME=3.2.0-local -Dmaven.repo.local="$PWD/build/dev-maven" :library:publishToMavenLocal :recyclerview:publishToMavenLocal`.
Use the [local repository](../docs/guides/jetpack.md#try-the-preview-in-another-app)
and select `3.2.0-local` for the bridge. Keep the bridge at the
same version as the core artifact.

## Install a repeating group

The example works with the published bridge and the source preview. Give
`recyclerView` a bounded width and height. After inflation, install the layout
once with your existing `RecyclerView.Adapter<?>` named `adapter`. Detach any
previous snap helper with `attachToRecyclerView(null)` first.

Each tile takes **top, left, height, width** in grid units. Here, the first
tile spans two rows on the left. The next two stack on the right. The fourth
adapter item starts the next group.

```java
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.Collections;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;

GridPatternGroupDefinition group = new GridPatternGroupDefinition(false, Arrays.asList(
        new GridPatternItemDefinition(0, 0, 2, 1),
        new GridPatternItemDefinition(0, 1, 1, 1),
        new GridPatternItemDefinition(1, 1, 1, 1)));
PatternLayoutManager layout = new PatternLayoutManager(
        RecyclerView.HORIZONTAL, 8, 1f, Collections.singletonList(group));
recyclerView.setLayoutManager(layout);
recyclerView.setAdapter(adapter);
PatternSnapHelper helper = new PatternSnapHelper();
helper.attachToRecyclerView(recyclerView);
```

For a vertical collection, use `true` in the group constructor and
`RecyclerView.VERTICAL` in the layout manager. The manager copies each group,
which must contain at least one drawable tile. Use a nonnegative gap, here 8 pixels.
The ratio (`1f`) scales each unit along the scroll axis. The padded viewport
sets the cross-axis unit size. Decorations and margins fit inside each tile.

The last group can be partial. RecyclerView can animate ordinary item changes.
The published bridge skips predictive pre-layout. For an endlessly wrapping
strip, use a [native Parchment collection](../docs/USAGE.md#xml-attributes)
with `parchment_isCircularScroll="true"`.

In the 3.2.0 preview, you can remove the layout manager and clear the
adapter in either order. Keeping the manager for another RecyclerView
doesn't keep the previous adapter or its section adapters alive through
the layout cache. A temporary window detach preserves the scroll anchor.

## Scroll, snap and observe

`PatternSnapHelper` snaps to the nearest visible group start and flings one
group at a time. Content edges limit the final distance. RecyclerView can
restore the group and its offset when data arrives after the first layout.

| Goal | Call |
| --- | --- |
| Reveal one tile, even in a wide group | `layout.scrollToPosition(position)` |
| Place a tile relative to the padded top or left | `layout.scrollToPositionWithOffset(position, edge)` with a signed pixel offset |
| Read the committed offset | `layout.getScrollOffsetPixels()` returns a `long` or `AbstractAdapterView.UNKNOWN_SCROLL_OFFSET` until geometry is available |
| Nudge or stop | `recyclerView.scrollBy(dx, dy)` reports consumed distance through `onScrolled`. Use `recyclerView.stopScroll()` to interrupt motion |

On an attached view, `layout.smoothScrollToPosition(position, completion)`
returns whether the request was accepted. Suppressing layout prevents
acceptance. Granular edits move the target with the item. An accepted request
produces [one outcome](../docs/USAGE.md#completion-for-an-animated-request)
after deceleration, interruption, replacement or target removal.

### Prefetch and image loading

The manager reports up to two tiles within one viewport of the entering edge.
A nested RecyclerView starts from a pending target, a saved visible tile or
up to two tiles in the first row or column. AndroidX schedules prefetch.
Use `layout.setItemPrefetchEnabled(false)` to disable it.

For a collection with stable IDs, use
`RecyclerUpcomingMedia.observe(recyclerView, listener)` to request
[upcoming media](../docs/USAGE.md#upcoming-media) at the predicted tile size.
Cancel each request when the listener reports its cancellation. Close the
subscription when the screen goes away.

### Viewport and item state

- Subscribe with `layout.addOnViewportChangedListener(listener)` and remove the
  same instance with `layout.removeOnViewportChangedListener(listener)`.
  `layout.getViewportState()` reports visible endpoints, padded size, edge,
  offset and motion. A resize can change the [viewport](../docs/USAGE.md#independent-viewport-observers)
  even while scrolling is idle.
- Read `helper.getScrollItemState()` in a scroll or layout callback for the
  [current, target and settled positions](../docs/USAGE.md#current-target-and-settled-items).
  The target is the accepted smooth-scroll position or fling boundary.
  Unknown destinations report `RecyclerView.NO_POSITION`. The previous resting
  group remains settled until motion ends.

## Chapters and focus

Use `layout.setPatternChapterStarts(4, 12)` to restart the pattern at
positions 4 and 12. Position 0 is implicit. A chapter can end mid-group.
Supply strictly increasing, nonnegative starts. To insert one print at the
end of the first chapter, set the new starts to 5 and 13 on the UI thread
before notifying the adapter. Reapply them when creating a new manager.
Call `layout.setPatternChapterStarts()` to resume continuous repetition.
[Standalone example](../docs/USAGE.md#restarting-a-mosaic-at-chapter-boundaries)

For a `ConcatAdapter`, use `layout.setSectionLayoutLookup(lookup)`.
A `SectionLayoutLookup<RecyclerView.Adapter<?>>` chooses `SectionLayout.rows()`,
`SectionLayout.grid(lanes)` or `SectionLayout.mosaic(groups...)` for each
immediate child adapter. Each child's count sets its section boundary.
[Section layouts and fallback behavior](../docs/USAGE.md#different-layouts-in-one-collection)

Horizontal groups run rightward by default, including in RTL. Vertical groups
run downward. Use `setUseLogicalDirection(true)` to start on the right in
horizontal RTL layouts. `setReverseLayout(true)` reverses group order.
`setStackFromEnd(true)` opens at the last group and aligns short content to
the end. D-pad arrows follow the physical direction of the press.
Use `setFocusAlignment` to place the focused control on a reading line.

### Switch a chapter’s layout

Call `setSectionLayoutLookup` again. The manager preserves the visible tile's
physical edge where the scroll range permits. Use shared or isolated stable
IDs if items can move. A pending `scrollToPosition` takes precedence.
[Switch layouts while reading](../docs/USAGE.md#switch-layouts-while-reading)

### Pinned section headings

Return `SectionLayout.grid(2).withPinnedHeader(titleHeightPx)` to pin the
first holder at the leading padded edge. The body starts at child position
one. The heading keeps its touch, focus and accessibility actions while
pinned. [Heading setup and sizing](../docs/USAGE.md#pin-a-section-heading)

`RecyclerTileExposure.observe(recyclerView, .5, 600, listener)` reports
[tiles at least half visible for 600 ms](../docs/USAGE.md#tile-visibility-and-dwell).
The calculation accounts for the pinned heading. Close the subscription
when its owner goes away.

### Section headers, footers and decoration

`withHeader` places the first holder in the normal flow. `withFooter` gives
the last holder its own full-width or full-height band. A nested
`ConcatAdapter` can combine title, body and footer adapters into one chapter.
`SectionDecoration` paints the occupied area, including empty grid cells,
alongside any `RecyclerView.ItemDecoration`.
[Chapter example](../docs/USAGE.md#give-a-chapter-a-header-footer-and-background)

## Page remote data with placeholders

Choose an [AndroidX Paging release](https://developer.android.com/jetpack/androidx/releases/paging)
compatible with the app's minimum SDK. Install a
[`PagingDataAdapter`](https://developer.android.com/reference/androidx/paging/PagingDataAdapter)
on the patterned RecyclerView.

For a countable `PagingSource`, return `itemsBefore` and `itemsAfter` and
[enable placeholders](https://developer.android.com/reference/androidx/paging/PagingConfig).
`getItemCount()` then includes unloaded slots. Bind with `getItem(position)`
to trigger loads. Use `peek(position)` for inspection without loading.

A null item needs a placeholder the same size as a loaded tile. Clear any
stale text, image, enabled state and click action when reusing a holder.
Use the model's key for selection, drafts and `DiffUtil.ItemCallback.areItemsTheSame`.
Compare displayed content in `areContentsTheSame`.
[`PagingDataAdapter` rejects `setHasStableIds`](https://developer.android.com/reference/androidx/paging/PagingDataAdapter#setHasStableIds(boolean)).

```java
@Override
public void onBindViewHolder(final PrintHolder holder, final int position) {
    final Print print = getItem(position);
    if (print == null) {
        holder.showPlaceholder();
    } else {
        holder.showPrint(print);
    }
}
```

In Java, observe `PagingLiveData.getLiveData(pager)` and call
`adapter.submitData(owner.getLifecycle(), data)` for each generation.
Observe [load states](https://developer.android.com/topic/libraries/architecture/paging/load-state)
to distinguish initial refresh from append and prepend errors. Check
`adapter.snapshot().getItems()` for loaded rows before showing an empty
screen. With a `RemoteMediator`, check source and mediator refresh states
separately. Use `adapter.retry()` for a failed load and `adapter.refresh()`
for a new snapshot. The [countable source and holder](src/pagingFixture/java/mobi/parchment/recyclerview/PagingBridgeFixture.java)
are shared by the [Robolectric tests](src/test/java/mobi/parchment/recyclerview/PagingBridgeTest.java)
and the [Android test](../library/src/androidTest/java/mobi/parchment/recyclerview/PagingBridgeInstrumentedTest.java).
Both check that a recycled placeholder loses its previous click action and
that retry loads the missing page in the same generation.

## Parallax with a RecyclerView foreground

Call `stage.setPlanes(background, recyclerView)` on a `RecyclerParallaxView`.
Use a Parchment collection for the background and a `PatternLayoutManager`
for the foreground. Both planes must scroll along the same axis. The
foreground drives the background's motion.
[Pair the planes](../docs/USAGE.md#androidx-foreground)

## Using an AndroidX parent with a Parchment child

Call `AndroidXNestedFling.install(parchmentView)` to share a user fling
with an AndroidX nested-scrolling parent. The parent can consume distance
before and after each frame. A page fling keeps its target. A new drag,
adapter replacement, disabled nested scrolling or detachment ends the session.
Call `parchmentView.setNestedFlingConnection(null)` to remove the bridge.

If a row contains a pooling-aware child such as `ComposeView`, return a
`mobi.parchment.recyclerview.PooledRowLayout` from the adapter. Removing a
direct child releases its subtree. Releasing the row sends the AndroidX
release callback to the remaining descendants.

### Nested Parchment shelves

Keep a `ShelfStateStore` with the screen. In the outer RecyclerView's
`onBindViewHolder`, pass the stable shelf key, Parchment view and inner
adapter to `store.bind`. The store captures the outgoing shelf on detach
or key change. Save the store's Bundle and restore it before binding rows.
[Usage and lifecycle example](../docs/USAGE.md#remember-an-independently-scrolling-shelf)

## Changes in the 3.2.0 source preview

Use `implementation(project(":recyclerview"))` inside this checkout. The
following changes require the preview bridge and matching core.

- **Predictive animations.** After the first layout,
  `PatternLayoutManager.supportsPredictiveItemAnimations()` can return
  `true` for repeating groups. The manager skips pre-layout while a jump,
  direction change or anchor restore is pending, when geometry is stale, or
  when a section layout lookup is active.
- **Touch scrolling.** `AndroidXNestedFling.install(parchmentView)` also
  reports drag consumption through `NestedTouchConnection`. A
  `NestedScrollingParent3` can consume part of the remaining drag. The child
  can show edge stretch for distance the parent leaves unconsumed.
- **Deferred data.** A restored section layout anchor survives the initial
  empty layout while pages load. Clearing an already populated list still
  resets its live anchor.
