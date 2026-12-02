# Adapter updates

`ListView`, `GridView` and `GridPatternView` accept platform `Adapter` implementations. For row-level notifications, extend `mobi.parchment.widget.adapterview.IncrementalAdapter`. Change the backing data on the UI thread, then report the edit.

| Edit | Notification |
| --- | --- |
| Rebind a range | `notifyItemRangeChanged(start, count, payload)` |
| Insert rows | `notifyItemRangeInserted(start, count)` |
| Remove rows | `notifyItemRangeRemoved(start, count)` |
| Move contiguous rows | `notifyItemRangeMoved(from, to, count)` |

`to` is the range's starting position in the final list. Each notification describes the transition from the previous state. For example, moving two rows from index 1 to index 3 turns `[A, B, C, D, E]` into `[A, D, E, B, C]`. A zero-length range is a no-op. Android consumers observing the adapter through an ordinary `DataSetObserver` receive `onChanged()` for each edit.

A null payload runs the usual `getView(position, convertView, parent)` bind for the affected, drawn rows. Override `getView(position, view, parent, payload)` to update one field for a non-null payload. Returning the existing view without requesting layout preserves the row's geometry and avoids a layout pass. Requests for new dimensions use the next measure/layout pass. A different view type or replacement view uses the regular layout path. Always implement the normal full bind for newly visible rows.

When a structural edit preserves every drawn row, its view type and the window’s cell geometry, Parchment can keep the attached views in place. A typical prepend above a list or append beyond its viewport needs no binds or layouts. Changes to visible membership or grouping rebuild the drawn cells on the next layout. Parchment remaps the selected row, focused row and first drawn cell through each edit. Give a focusable descendant a view ID to restore focus to that control. Viewport bounds and grid cell grouping constrain the final scroll offset. For a full `notifyDataSetChanged()`, adapters declaring `hasStableIds()` can preserve these identities by returning a unique, persistent `long` from `getItemId(position)`. If the selected item disappears, selection falls back to its previous index clamped to the new list. An empty list clears selection.

Stable-ID adapters also save the scroll anchor’s pixel offset, the selected item and the focused descendant across view recreation. The view restores those identities when a nonempty adapter becomes available. Previously saved positional state remains readable.

## Asynchronous snapshots

Extend `mobi.parchment.widget.adapterview.AsyncListAdapter<T>` and supply an application-owned worker `Executor` to its constructor. Implement `getStableId(item)`, `areContentsTheSame(previous, next)` and the usual full row binder. Optionally override `getChangePayload(previous, next)` and the payload binder. IDs must be unique within each list.

Call `submitList(items)` on the UI thread. The adapter takes a shallow copy, so the caller can reuse the list container. Keep each item's identity and content immutable across comparisons. The worker compares stable IDs and contents against the last published snapshot. Multiple pending submissions share one worker task. A newer submission supersedes a pending or in-progress comparison. Only the latest submission can publish, and publication runs on the main thread. A content-only snapshot binds changed visible rows. Submitting equal content replaces the snapshot without notifying observers. Structural changes publish as a single update. The application controls the worker executor's lifetime.

## Preparing expensive row content

Enable adjacent prefetch on the view and implement `ItemContentAdapter<K, V>` on the adapter to move eligible work such as text shaping to an application-owned background executor. Keep the full `getView` binder. The UI thread uses it immediately when a row is needed before its result is ready.

1. In `getItemPreparationKey`, capture an immutable input for the position and measure specs. Include every input that changes the result, such as the row ID, revision, font and locale. Return null for a row that should use ordinary binding.
2. From `prepareItemContent`, compute only from the captured input. Check the cancellation signal when work can be interrupted. Return an immutable result, such as Android's `PrecomputedText` with matching text metrics.
3. In `bindPreparedItem`, use the supplied result to fully bind the recycled or new view on the UI thread. Set the same visual content, listeners, state and accessibility properties as in `getView`.

Each host retains up to two outstanding inputs or completed results and schedules a single worker at a time. A demand bind takes a result only once, after rechecking the row and its constraints. A changed revision, a canceled prediction, a rejected executor or a failed preparation falls back to the ordinary path. Scroll reversals, updates, adapter replacement and detachment cancel outstanding predictions. A row can still request a new measurement during a snap.

## Combining adapters

`SectionAdapter` presents header, body and footer adapters through one platform adapter. Reserve enough view types for all simultaneously installed sections. The type count stays fixed for the lifetime of the composite, including when the header is removed.

```java
final int types = header.getViewTypeCount() + body.getViewTypeCount();
final SectionAdapter feed = new SectionAdapter(types, false);
feed.insertSection(0, header);
feed.insertSection(1, body);
listView.setAdapter(feed);
feed.removeSection(0);
```

Section indices identify the child adapters. Item positions span their combined rows. Child range notifications translate to global positions, including moves and payloads. An ordinary platform change or invalidation refreshes the composite. Removed sections release their observers, and view types stay isolated when a newly inserted section reuses a released type slot.

Pass `true` as the second constructor argument when every section has stable IDs and those IDs are globally unique. In this mode the composite returns the original item IDs. With `false`, it reports positional identity for updates.

Each adapter instance may appear once in a composition tree. A nested `SectionAdapter` belongs to one parent until removed. Separate top-level compositions may use the same leaf adapter. The composite checks the whole tree before installing a section, including additions made inside an attached child.

The combined row count must fit in a signed Java `int`. A section insertion that exceeds the limit leaves the tree unchanged. If a child’s own data update makes the composite oversized, its notification fails. Reduce the count or remove a section to return to a representable size. Observers receive a full refresh after recovery.

Observed composites index child section offsets. Unobserved composites read live child counts, including changes made while detached.
