# Adapter updates

All six native Parchment views accept platform `Adapter` implementations. That covers `ListView`, `GridView`, `GridPatternView`, `MasonryGridView`, `JustifiedGridView` and `MaskedCarouselView`; with the [AndroidX bridge](../recyclerview/README.md), use the notification methods on your `RecyclerView.Adapter`. For row-level notifications, extend `mobi.parchment.widget.adapterview.IncrementalAdapter`. Change the backing data on the UI thread, then report the edit.

| Edit | Notification |
| --- | --- |
| Rebind a range | `notifyItemRangeChanged(start, count, payload)` |
| Insert rows | `notifyItemRangeInserted(start, count)` |
| Remove rows | `notifyItemRangeRemoved(start, count)` |
| Move contiguous rows | `notifyItemRangeMoved(from, to, count)` |

`to` is the range's starting position in the final list. Each notification describes the transition from the previous state. For example, moving two rows from index 1 to index 3 turns `[A, B, C, D, E]` into `[A, D, E, B, C]`. A zero-length range is a no-op. Android consumers observing the adapter through an ordinary `DataSetObserver` receive `onChanged()` for each edit.

An `IncrementalAdapter` takes a snapshot of its observers for each edit,
refresh or invalidation. Before calling each observer, it checks that
the same instance is still registered. If a callback replaces another
observer before its turn, both the removed observer and its replacement
skip the current change, even if they compare equal.

After an edit or refresh, the replacement receives the next change.
Invalidation calls `onInvalidated()`. As with [`BaseAdapter`](https://developer.android.com/reference/android/widget/BaseAdapter#notifyDataSetInvalidated()),
send no further changes from an invalidated adapter.

With a platform `BaseAdapter`, the collection view and layout manager
share one observer. A callback that replaces the adapter can remove
that registration safely. The attached view still receives changes when
a custom layout overrides `onChanged()` or `onInvalidated()`.

If an adapter changes during a stable ID query or a bind, the collection
discards the stale result. A row retired during measurement stays with
its owner until the outermost measurement finishes. Keep metadata
queries stable. Repeatedly invalidating every bind can exhaust the retry
limit and throw `IllegalStateException`.

If you previously paused and resumed the layout by calling the adapter
directly, move both calls to the layout's `AdapterViewManager`.
Calling `adapter.unregisterDataSetObserver(layout)` can now throw
`IllegalStateException` because Android registered the shared observer.

Call `manager.unregisterDataSetObserver(layout)` to pause layout updates
and `manager.registerDataSetObserver(layout)` to resume them. The attached
view keeps its empty state and checked items current during the pause.
In a `ListView` subclass, save `initializer.getAdapterViewManager()` from the
initializer returned by `super.getAdapterViewInitializer(context, attrs)`.

A null payload runs the usual `getView(position, convertView, parent)` bind for the affected, drawn rows. Override `getView(position, view, parent, payload)` to update one field for a non-null payload. Returning the existing view without requesting layout preserves the row's geometry and avoids a layout pass. Requests for new dimensions use the next measure/layout pass. A different view type or replacement view uses the regular layout path. Always implement the normal full bind for newly visible rows.

When a structural edit preserves every drawn row, its view type and the window’s cell geometry, Parchment can keep the attached views in place. A typical prepend above a list or append beyond its viewport needs no binds or layouts. A finite built-in list or regular grid can reuse unchanged, compatible rows during the next layout even when their order or group changes. Removed, retyped, transient and content-changed rows follow the ordinary recycling and binding paths. Parchment remaps the selected row, focused row and first drawn cell through each edit. Give a focusable descendant a view ID to restore focus to that control. Viewport bounds and grid cell grouping constrain the final scroll offset. For a full `notifyDataSetChanged()`, adapters declaring `hasStableIds()` can preserve these identities by returning a unique, persistent `long` from `getItemId(position)`. If the selected item disappears, selection falls back to its previous index clamped to the new list. An empty list clears selection.

When row sizes depend on their current positions, a prepend can change the dimensions of existing rows. Send a range change for shifted rows that need a new bind. An insertion alone leaves their attached views intact.

A native list discards cached per-position extents after a prepend. On the built-in linear list the host receives the insertion before a new extent query can trigger another update. A prepend listener can read the new offset synchronously. Short scrolls can use the overlap between the old and new windows. The first exact offset request deep in the list can still query every preceding row. For large lists, supply `ItemExtentProvider.getItemExtentPrefix` from a cumulative index and change the extent generation when the index changes, including when it becomes available or unavailable.

In a regular grid with a span lookup, a content edit can also change which items share a row or column. For example, when an ordinary card becomes full-width, send a change notification for that card. The grid can reuse the indexed spans before the earliest affected position. If a change influences spans at earlier positions too, include them in the notification or use `notifyDataSetChanged()`. [Per-item grid spans](USAGE.md#xml-attributes)

A patterned gallery can keep its chapter-opening tiles when a data edit moves the boundaries. After editing the backing data, call `setPatternChapterStarts` with the new adapter positions before the range or data-set notification. An edit inside a chapter that leaves the starts in place needs only its usual notification. [Chapter boundaries](USAGE.md#restarting-a-mosaic-at-chapter-boundaries)

If a callback removes the adapter or empties it while a pattern grid binds a visible tile, the grid discards that tile. The pending jump ends and the viewport becomes empty.

If binding a tile changes an offscreen item, send the range notification once for that edit. The grid checks the visible tiles again on the next layout. You do not need to scroll again or refresh the entire adapter. Sending the same notification on every bind keeps the grid retrying.

Suppose you request the last photo in a list and refresh the album. The photo moves from position 49 to 50. If a second photo arrives at the front while the list looks up the requested ID, the pending scroll follows that ID to position 51. The offset you supplied still applies.

If the same adapter reports an edit during lookup, the view retries once with the original stable ID. If another edit interrupts the retry, the view looks for that ID again on the next adapter update or layout. It keeps the requested offset. A newer command takes precedence. Stopping the scroll, removing the item or replacing the adapter cancels the pending request.

Stable-ID adapters also save the scroll anchor’s pixel offset, the selected item and the focused descendant across view recreation. The view restores those identities when a nonempty adapter becomes available. Previously saved positional state remains readable. Adapters with their own index can implement `StableIdLookup.positionForStableId(long)`. Return the position in the current snapshot, or `-1` for an absent ID. Parchment checks a positive hint against the adapter and falls back to a scan if it refers to a different row or is outside the adapter.

In a masonry gallery, changing one photo’s ratio can change which column later photos enter. Publish the new dimensions before sending the item change. [Masonry photo grids](USAGE.md#masonry-photo-grids)

For justified rows, editing a photo’s dimensions may move it across a row boundary. Supply the updated ratio before notifying the adapter. [Justified photo rows](USAGE.md#justified-photo-rows)

## Follow a message feed

A finite, freely scrolling native `ListView` can follow messages appended at the end. Pass a nonnegative distance in physical pixels. A distance of zero follows only at the previous end. With a positive distance, the old end can be partly or fully outside the padded viewport. The list samples that distance before applying each append, so scrolling back into range resumes following automatically.

```java
messages.setFollowTailThreshold(getResources().getDimensionPixelSize(R.dimen.follow_distance));
adapter.notifyItemRangeInserted(previousCount, newMessageCount);
// When the reader turns off following:
messages.clearFollowTailThreshold();
```

Following starts disabled. An append places the newest row at the padded trailing edge while preserving the selected model. Short content retains its ordinary placement inside the viewport. A drag or active scroll takes priority. Inserts before the former end and edits with no added suffix preserve ordinary update behavior. For a full `notifyDataSetChanged()`, the previous last stable ID must still occupy its former ordinal. Use range notifications with position-only adapters. Snap, circular and paired layouts continue to use the host's positioning rules.

## Keep editable rows by field ID

In the sample catalog, open **Editable field notes**, enter a note and select part of the text. Scroll the field offscreen, rotate the screen and return. The same field restores its draft and selection. A single cursor is a selection whose endpoints are equal.

Give each field a persistent model ID and use it for both the adapter’s stable ID and the draft key. Store the text and the two selection offsets with that field. Keeping both endpoints in their original order preserves a selection extended backward. Parchment can restore the focused row and descendant from a stable-ID adapter. Android’s `AdapterView` saves its own hierarchy state and leaves the contents of adapter-created editors to the application.

On a full row bind, detach the editor from its previous field before calling `setText` and `setSelection`. These calls can trigger the editor’s change callbacks. Clamp each restored offset independently to the displayed text length, then point those callbacks at the new field. On a repeat bind to the same, unchanged field, leave the current editor buffer in place. The example records text in `onTextChanged` and cursor-only changes in `onSelectionChanged`, including the superclass call that reports selection changes to accessibility. [Sample editor](../sample/src/main/java/mobi/parchment/ui/feature/demo/FieldNoteEditor.java) · [Android text selection callbacks](https://developer.android.com/reference/android/widget/TextView#onSelectionChanged(int,%20int))

Save the screen’s drafts by ID before recreation and supply them when creating the adapter. This also covers fields that have already scrolled away and fields whose adapter position has changed. The sample bounds the form at ten fields with 200 characters each and saves only nonempty drafts. For lengthy documents or a large form, persist edits in application storage and put just the information needed to reopen them into saved instance state. [Sample adapter and saved state](../sample/src/main/java/mobi/parchment/ui/feature/demo/FieldNotes.java) · [Android guidance on saving UI state](https://developer.android.com/topic/libraries/architecture/views/saving-states-views)

## When a feed image changes size

A finite, freely scrolling Parchment `ListView` keeps the reader’s row in place when an earlier attached row changes height (or width in a horizontal feed). Set the new drawable on an `ImageView` that adjusts its bounds, or update the bound row’s layout parameters and request layout. The next framework traversal measures the new size and preserves the reading row’s leading edge. A prepend reported with a range notification can happen in the same traversal. For a full stable-ID refresh, the list also recognizes a surviving reader at the same distance in rows from the former leading item.

The list uses the visible keyboard-focused row, then the first row fully inside the padded viewport, then the first partly visible row. At the beginning of the feed, the first item keeps its starting edge. A row growing below the reader leaves the reader’s location alone. Finite scroll bounds still constrain placement. Snapping and paired scenes continue to use their configured placement rules.

## Asynchronous snapshots

Extend `mobi.parchment.widget.adapterview.AsyncListAdapter<T>` and supply an application-owned worker `Executor` to its constructor. Implement `getStableId(item)`, `areContentsTheSame(previous, next)` and the usual full row binder. Optionally override `getChangePayload(previous, next)` and the payload binder. IDs must be unique within each list; submitting a snapshot with duplicate stable IDs throws `IllegalArgumentException` on the main thread without replacing the published list. Each published snapshot retains its worker-built ID index for restoration and the next comparison. Its memory use is proportional to the number of rows.

Call `submitList(items)` on the UI thread. The adapter takes a shallow copy, so the caller can reuse the list container. Keep each item's identity and content immutable across comparisons. The worker compares stable IDs and contents against the last published snapshot. Multiple pending submissions share one worker task. A newer submission supersedes a pending or in-progress comparison. Only the latest submission can publish, and publication runs on the main thread. A content-only snapshot binds changed visible rows. Submitting equal content replaces the snapshot without notifying observers. Structural changes publish as a single update. With item animations enabled, a visible item can move and show its content change in the same transition while other items enter or leave. The application controls the worker executor's lifetime.

If the executor calls `submitList` again before returning from `execute`, the adapter copies the nested list immediately. Once the executor returns, the adapter reuses a queued task or tries to start a new one if the worker has already taken the first task. A burst of nested calls keeps at most one snapshot for that new attempt and one pending replacement. Clearing an already empty adapter releases the pending snapshot and leaves its queued worker available for reuse.

Supply a listener to receive one outcome per request on the main thread. A nested list replaced before comparison reports `SUPERSEDED`. If the executor rejects a nested request, its listener receives `REJECTED` and the adapter can still process later lists. A listener may call `submitList` again. The adapter finishes delivering the current outcome before calling another listener.

## Preparing expensive row content

Enable adjacent prefetch on the view and implement `ItemContentAdapter<K, V>` on the adapter to move eligible work such as text shaping to an application-owned background executor. Keep the full `getView` binder. The UI thread uses it immediately when a row is needed before its result is ready.

1. In `getItemPreparationKey`, capture an immutable input for the position and measure specs. Include every input that changes the result, such as the row ID, revision, font and locale. Return null for a row that should use ordinary binding.
2. From `prepareItemContent`, compute only from the captured input. Check the cancellation signal when work can be interrupted. Return an immutable result, such as Android's `PrecomputedText` with matching text metrics.
3. In `bindPreparedItem`, use the supplied result to fully bind the recycled or new view on the UI thread. Set the same visual content, listeners, state and accessibility properties as in `getView`.

Each host retains up to two outstanding inputs or completed results. Each participating child runs its predictions serially on its own executor. A demand bind takes a result only once, after rechecking the row and its constraints. A changed revision, a canceled prediction, a rejected executor or a failed preparation falls back to the ordinary path. Scroll reversals, updates, adapter replacement and detachment cancel outstanding predictions. A row can still request a new measurement during a snap.

For adapters that also split view inflation from binding across frame slices or pre-warm unbound row pools off the main thread, see `StagedAdapter`, `TypedViewFactory`, and `AsyncPoolWarmer` in [Adapter updates and reuse](USAGE.md#adapter-updates-and-reuse).

### Reusing expensive text across revisits

When a feed repeatedly visits the same cards, the adapter can cache immutable text layouts independently of its view cache. Use a bounded `android.util.LruCache` keyed by the item identity, content revision, available text width and text style. Include locale, font scale, density and other configuration that affects layout in the key, or clear the cache when that configuration changes. Freeze styled text and give each cached layout its own paint. A recycled row still needs its current accessibility label, listeners and visual state on every bind.

The benchmark includes a six-entry implementation for its alternating pair of three-card pages. It checks hit, eviction, content changes, width, style and configuration against a full bind. The appropriate capacity depends on how many distinct layouts recur and how much memory each holds. [Styled text example](../benchmark/src/main/java/mobi/parchment/benchmark/StyledListing.java) · [Cache regression tests](../benchmark/src/test/java/mobi/parchment/benchmark/StyledCacheTest.java)

## Combining adapters

On `GridPatternView`, `setSectionLayoutLookup` can assign geometry to each child of a `SectionAdapter`. Child insertions and removals move the geometry boundaries along with the data. [Section layouts](USAGE.md#different-layouts-in-one-collection)

`SectionAdapter` presents header, body and footer adapters through one platform adapter. With the default isolated view types, reserve enough slots for all simultaneously installed sections. The type count stays fixed for the lifetime of the composite, including when the header is removed.

```java
final int types = header.getViewTypeCount() + body.getViewTypeCount();
final SectionAdapter feed = new SectionAdapter(types, false);
feed.insertSection(0, header);
feed.insertSection(1, body);
listView.setAdapter(feed);
feed.removeSection(0);
```

Section indices identify the child adapters. Item positions span their combined rows. Child range notifications translate to global positions, including moves and payloads. An ordinary platform change or invalidation refreshes the composite. Removed sections release their observers. In the default view-type mode, a newly installed section can reuse a released type slot while keeping its rows isolated.

Pass `true` as the second constructor argument when every section has stable IDs and those IDs are globally unique. In this mode the composite returns the original item IDs. With `false`, it reports positional identity for updates.

The three-argument constructor lets you choose ID and view-type policies independently. For example, two sections can both own local item ID 7. A persistent section key keeps these rows distinguishable when sections change position and when Android restores saved selection, focus and scroll position.

```java
final SectionAdapter feed = new SectionAdapter(
        types, SectionAdapter.StableIdMode.ISOLATED, SectionAdapter.ViewTypeMode.ISOLATED);
feed.insertSection(0, header, 1);
feed.insertSection(1, body, 2);
```

In `StableIdMode.ISOLATED`, each installed section needs a unique nonnegative `int` key and each child must provide stable IDs in the signed 32-bit range. The composite places the section key in the upper 32 bits and the child ID's bits in the lower 32. Lookup rejects a child ID outside that range. Give a recreated logical section its original key, regardless of index. Use a fresh key for a different logical section. For applications with full-width, globally unique IDs, `StableIdMode.SHARED` preserves all 64 bits. In `SHARED` and `NONE` modes, the two-argument `insertSection` installs an unkeyed child. The overload with a key names the section while preserving its row IDs and recycling policy.

A section layout lookup can use `sections.getSectionKey(child)` to select geometry by logical section. Reuse that key when recreating the same section at a different index. Lookups use immediate child adapter identity and return `SectionAdapter.NO_SECTION_KEY` for unkeyed, removed, or unknown children. Each composite owns its own key space, including keys assigned to empty sections.

Stable-ID lookup in an isolated composite decodes the key and searches the owning section. A shared-ID composite checks children that implement `StableIdLookup` first. If none contains the ID, it searches the ordinary child adapters in section order. Both modes validate the row ID at an index returned by a child.

With `ViewTypeMode.SHARED`, reserve capacity for the largest child type count. Equal local type numbers across sections must describe interchangeable row views. A row passed to another section gets a full bind before that section can receive payloads. Parchment unbinds rows as they enter typed scrap and releases discarded rows through their own `RowLifecycle` callbacks. A child may decline a recycled view. Ignored and unknown types receive a fresh bind. Nested composites enforce their own recycling policies.

Each adapter instance may appear once in a composition tree. A nested `SectionAdapter` belongs to one parent until removed. Separate top-level compositions may use the same leaf adapter. The composite checks the whole tree before installing a section, including additions made inside an attached child.

The combined row count must fit in a signed Java `int`. A section insertion that exceeds the limit leaves the tree unchanged. If a child’s own data update makes the composite oversized, its notification fails. Reduce the count or remove a section to return to a representable size. Observers receive a full refresh after recovery.

A native list can use exact sizes from child adapters inside a `SectionAdapter`, including nested sections. Implement `FixedItemExtentProvider` for uniform rows or `ItemExtentProvider` for per-row dimensions. The list can jump directly through uniformly sized sections of any supported row count. A provider with mixed sizes can return the exact sum of its row sizes before an exclusive end position from `getItemExtentPrefix`. Exclude inter-row spacing, use a `long`, and return −1 for an unavailable sum. Sparse measured disagreements patch a residual-delta B+ SumTree in place without replaying the jumped span; if a finite list rejects a structurally missing, out-of-bounds, non-monotonic, or repeatedly contradictory prefix sum, it retains up to 2,048 contiguous measured row steps to accelerate subsequent disjoint jumps within that span until the extent generation, viewport environment, or adapter changes. Nested sections combine their fixed-size and indexed children. Per-item-only providers lazily materialize runs into a run-length B+ SumTree on demand (scaling beyond 65,536 rows without an upfront per-row array) and refresh only changed materialized ranges on `notifyItemRangeChanged`. A child with unknown dimensions uses measured scrolling.

A child that implements `ItemContentAdapter` receives its local position and uses its own executor. Two children can use equal preparation keys independently. Removing a child retires its prepared content. Prepared rows follow the same isolated or shared view-type rules as ordinary rows.

Observed composites index child section offsets. Unobserved composites read live child counts, including changes made while detached.


## Share compatible rows between shelves

Adapters with interchangeable card layouts can implement `SharedRowPoolProvider`
and return the same `SharedRowPool` for their compatible view types. Returning null
keeps that type private to its host. Each pool has a fixed total capacity and only
offers rows to a host with the same context instance. Each recipient receives an
unbound convert view and performs its own complete bind and measurement.

Keep the pool with the screen that owns the shelves. Call `clear()` to release its
current unbound rows, or `close()` when the screen is destroyed. A closed pool also
releases later offers. The Coastal shelves example shares one pool among the six
photo adapters, while each shelf keeps its own selection, scroll position and focus.

When replacing an adapter on a single collection whose outgoing and incoming adapters
share the exact same view type count and compatible view hierarchies, call
`swapAdapter(adapter, true)` to retain detached scrap views across the swap; for
recycled nested shelves with compatible adapters, pass `true` to the four-argument
`ShelfStateStore.bind(key, shelf, adapter, true)` overload to preserve detached inner
views without re-inflating them.

An adapter callback can call `setAdapter` or `swapAdapter` again. The most recent
replacement wins, even when it restores the original adapter. If a callback changes
the observer list, Parchment finishes the current registration or removal first,
then moves the requested observers to the active adapter. This keeps the rendered
rows and subsequent data notifications on the same adapter.
