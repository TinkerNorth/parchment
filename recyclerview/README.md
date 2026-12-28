# Parchment patterns for AndroidX RecyclerView

The optional `:recyclerview` Android library lays out a regular
`RecyclerView.Adapter` using Parchment's repeating tile groups. RecyclerView
owns its view holders, recycling pool, item decorations, adapter notifications,
nested scrolling and item animations. Use `implementation(project(":recyclerview"))`
in a source build. To install the published bridge from Maven Central, add
`implementation("mobi.parchment:parchment-recyclerview:3.1.0")`. To try both
Maven artifacts locally, run
`./gradlew :library:publishToMavenLocal :recyclerview:publishToMavenLocal`.
The optional artifact ID is `mobi.parchment:parchment-recyclerview`, with the
same version as the core artifact.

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
recyclerView.setLayoutManager(new PatternLayoutManager(
        RecyclerView.HORIZONTAL, 8, 1f, Collections.singletonList(group)));
recyclerView.setAdapter(adapter);
new PatternSnapHelper().attachToRecyclerView(recyclerView);
```

Use `RecyclerView.VERTICAL` for a vertical collection. The layout constructor
copies the supplied group definitions. The spacing is in pixels, and the ratio
scales a tile unit on the scroll axis. Each group needs at least one drawable
tile. Width and height derive from the padded viewport breadth. Item decorations
and margins fit inside the tile rectangle. Give the RecyclerView a bounded
viewport in both dimensions.

The groups repeat until the last adapter item, which can end in a partial group.
Scrolling attaches the tiles intersecting the viewport. A focus search can
also prepare the next viewport. `scrollToPosition(position)` reveals an individual
tile, including tiles deep inside a wide group. `PatternSnapHelper` snaps to
the nearest visible group start and flings one group boundary at a time. The
finite content edges bound the final scroll distance. Standard RecyclerView
state restoration retains the group anchor and its offset when data arrive
after the first layout.

For the terminal outcome of a single animated scroll, use `layout.smoothScrollToPosition(position, completion)` on an attached patterned RecyclerView. The boolean result indicates acceptance. A host with layout suppressed declines the request. The listener receives completion after the final deceleration, or an interruption, replacement or target removal. Granular edits update the target position while it travels. [Per-request contract](../docs/USAGE.md#completion-for-an-animated-request)

Use `layout.scrollToPositionWithOffset(position, edge)` to place a tile at a signed pixel distance from the padded top or left. Finite content clamps the result. Read the committed `long` coordinate with `layout.getScrollOffsetPixels()` and check for `AbstractAdapterView.UNKNOWN_SCROLL_OFFSET` while geometry is unavailable. Use `recyclerView.scrollBy(dx, dy)` for a nudge, read its consumption from `onScrolled`, and call `recyclerView.stopScroll()` to interrupt motion.

For image loading, register `RecyclerUpcomingMedia.observe(recyclerView, listener)` on a patterned collection with stable IDs. The layout manager uses the same nearest tile positions as its adjacent prefetch. The listener owns a request for each stable ID and tile size until the matching cancellation. Close the subscription when the consuming component ends. [Upcoming media](../docs/USAGE.md#upcoming-media)

Register independent viewport subscribers on the layout manager with `addOnViewportChangedListener(listener)` and remove them by identity with `removeOnViewportChangedListener(listener)`. Read `getViewportState()` for the same visible endpoints, padded size, physical edge, exact offset and motion. A resize or adapter relayout can update the snapshot while the RecyclerView is idle. [Viewport contract](../docs/USAGE.md#independent-viewport-observers)

Keep the attached `PatternSnapHelper` if an indicator needs current, target and settled adapter positions. Read `helper.getScrollItemState()` in a RecyclerView scroll or layout callback. Programmatic smooth scrolling exposes the accepted target. A fling exposes its accepted group boundary. Pixel-only movement with an unknown destination reports `RecyclerView.NO_POSITION`. The settled item remains the previous resting group until motion ends. Calling `findTargetSnapPosition` to inspect a potential fling leaves the current snapshot unchanged. [Item state contract](../docs/USAGE.md#current-target-and-settled-items)

Use `layoutManager.setPatternChapterStarts(4, 12)` to restart the first group at
adapter positions 4 and 12. Position 0 is implicit. A chapter can end midway
through any group. The next chapter follows the occupied tile edges and one
inter-group gap. The manager copies the strictly increasing, nonnegative
positions, including any beyond the current dataset. When an edit changes a
boundary, supply the replacement starts on the UI thread before dispatching
the adapter update. For example, inserting a print at the end of the first
chapter moves those starts to 5 and 13. Call `setPatternChapterStarts()` to
resume continuous repetition. Reapply the chapter configuration when creating
a new manager for saved data. [Standalone example](../docs/USAGE.md#restarting-a-mosaic-at-chapter-boundaries)

For a `ConcatAdapter` whose children have different layouts, install a `SectionLayoutLookup<RecyclerView.Adapter<?>>` with `setSectionLayoutLookup`. The lookup chooses `SectionLayout.rows()`, `SectionLayout.grid(lanes)` or `SectionLayout.mosaic(groups...)` from the immediate child adapter. Each child starts a fresh section. Its count supplies the boundary, including after edits. The host’s orientation, tile ratio and spacing apply throughout. [Section layouts and fallback behavior](../docs/USAGE.md#different-layouts-in-one-collection)

During scrolling, the layout manager reports up to two tiles at the next
entering edge within one viewport of travel, with their pixel distance from
the padded viewport. For a nested RecyclerView, it reports a pending target,
a saved visible tile, or up to two tiles on the starting row or column.
AndroidX schedules prefetch and uses the host's view cache and recycled view
pool. Call `layoutManager.setItemPrefetchEnabled(false)` to disable it.

By default, pattern groups run rightward on horizontal shelves, including in RTL,
and downward on vertical collections. Call `setUseLogicalDirection(true)` to
start a horizontal RTL pattern at the padded right edge and run groups leftward.
`setReverseLayout(true)` reverses the group order on either axis, and
`setStackFromEnd(true)` opens at the last group and aligns short content to the
end of the layout. D-pad arrows
move focus toward the pressed direction. Use `setFocusAlignment` to place the
focused control on a reading line. Signed pixel placement still measures from
the padded top or left, and positive scroll deltas reveal content down or right.

The module supports finite data and nonnegative spacing. It uses AndroidX focus search,
reports logical row and column spans for accessibility, accepts standard
RecyclerView adapters including `ListAdapter` and `ConcatAdapter`, and enables
predictive item pre-layout (`supportsPredictiveItemAnimations()`) on repeating
patterns when no section layout lookup, pending jump, or saved-state restore is
active so `RecyclerView.ItemAnimator` can animate entering, moving, and
pushed-offscreen tiles cleanly. `PatternLayoutManager` does not provide circular
scrolling; for an endlessly wrapping strip, use a
[native Parchment collection](../docs/USAGE.md#xml-attributes) and set `parchment_isCircularScroll="true"`.

## Page remote data with placeholders

Install a `PagingDataAdapter` on the same RecyclerView as `PatternLayoutManager`. Add AndroidX Paging to the consuming app and choose a version compatible with its minimum SDK. The native Parchment adapter views accept platform adapters; this example uses the optional RecyclerView bridge. [AndroidX Paging releases](https://developer.android.com/jetpack/androidx/releases/paging) · [PagingDataAdapter](https://developer.android.com/reference/androidx/paging/PagingDataAdapter)

A countable `PagingSource` can return `itemsBefore` and `itemsAfter` with each page. With `PagingConfig.enablePlaceholders` enabled, `getItemCount()` includes those unloaded slots. Call `getItem(position)` when binding so scrolling can trigger page loads. A null item represents an unloaded slot at that position in the current generation. Give it a tile with the usual dimensions and clear the previous model’s text, image, enabled state and click action. Use `peek(position)` for inspection that should avoid triggering a load. [Paging configuration](https://developer.android.com/reference/androidx/paging/PagingConfig)

Keep application selection, navigation and drafts under a loaded model’s own key. Implement `DiffUtil.ItemCallback.areItemsTheSame` with that key and compare the displayed content in `areContentsTheSame`. PagingDataAdapter rejects `setHasStableIds`. A placeholder has no known model key, and its position can change meaning on refresh. Once a real item arrives, rebind the tile and install actions for that item. [PagingDataAdapter identity contract](https://developer.android.com/reference/androidx/paging/PagingDataAdapter#setHasStableIds(boolean))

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

Submit each `PagingData` generation in the screen’s lifecycle. A Java screen can observe `PagingLiveData.getLiveData(pager)` and call `adapter.submitData(owner.getLifecycle(), data)` from the observer. Observe `CombinedLoadStates` on the adapter. An initial refresh can show a loading or error panel. An append or prepend failure can show a retry control alongside the previously loaded rows. For empty results, check the refresh state and the loaded items in `adapter.snapshot().getItems()`; the slot count can include placeholders. With a `RemoteMediator`, inspect the source and mediator refresh states when the UI needs to distinguish cached data from a network refresh. Route Retry to `adapter.retry()`, which retries the failed load in its current generation. Use `adapter.refresh()` when the user requests a new snapshot. [Paging load states](https://developer.android.com/topic/libraries/architecture/paging/load-state) · [Working bridge test with a countable source](src/test/java/mobi/parchment/recyclerview/PagingBridgeTest.java)

## Using an AndroidX parent with a Parchment child

Call `AndroidXNestedFling.install(parchmentView)` to let a typed nested-scrolling parent consume distance before and after each frame of a user fling. The child and parent share the available motion when the child reaches a finite edge. A page fling keeps its page target. A new drag, adapter replacement, disabled nested scrolling or a detached host closes the session. Use the core view's `setNestedFlingConnection(null)` to remove the bridge.

For a row containing a pooling-aware child, such as a `ComposeView`, return a `mobi.parchment.recyclerview.PooledRowLayout` from the adapter. The wrapper dispatches AndroidX release to a subtree when a direct child is removed and to the remaining descendants when Parchment releases the row. The adapter can reuse the bound or unbound row until that point.

### Switch a chapter’s layout

Call `setSectionLayoutLookup` again to switch the current layout. The manager keeps the visible working tile’s physical edge where the new scroll range permits. Give the installed adapter stable IDs when items can move. A `ConcatAdapter` can expose shared or isolated stable IDs. A pending `scrollToPosition` takes precedence. [Switch layouts while reading](../docs/USAGE.md#switch-layouts-while-reading)

### Pinned section headings

Return a layout such as `SectionLayout.grid(2).withPinnedHeader(titleHeightPx)` for the immediate chapter adapter. Its first RecyclerView holder draws across the full content breadth and stays at the leading padded edge until the chapter pushes it away. The body begins at child position one. The same title holder receives touch, focus and accessibility actions while pinned. [Heading setup and sizing](../docs/USAGE.md#pin-a-section-heading)

Use `RecyclerTileExposure.observe(recyclerView, .5, 600, listener)` to observe attached holder geometry and continuous dwell. It supports AndroidX layout managers and accounts for the patterned manager’s pinned header. Close the returned subscription with its screen or component. [Tile visibility and dwell](../docs/USAGE.md#tile-visibility-and-dwell)

### Section headers, footers and decoration

Use `withHeader` for an in-flow first holder and `withFooter` to give the last holder its own full-breadth band. A nested `ConcatAdapter` can supply title, body and footer adapters as one immediate chapter. A `SectionDecoration` paints its visible occupied area, including unfilled grid cells. Application `RecyclerView.ItemDecoration` instances can coexist with the section treatment. [Chapter field guide example](../docs/USAGE.md#give-a-chapter-a-header-footer-and-background)

### Nested Parchment shelves

When an outer RecyclerView row contains a horizontal Parchment collection, keep a `ShelfStateStore` with the screen. In `onBindViewHolder`, pass the row’s stable shelf key, its Parchment view and its current inner adapter to `store.bind`. The store captures the outgoing shelf when the holder detaches or changes keys. The screen can save the store’s Bundle and restore it before binding its rows. [Usage and lifecycle example](../docs/USAGE.md#remember-an-independently-scrolling-shelf)
