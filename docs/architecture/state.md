# Data changes and saved state

[Architecture](../ARCHITECTURE.md) · [Adapter contracts](../ADAPTER_UPDATES.md) · [Compose restoration](compose.md#restoration)

## Adapter observation

An attached host and its layout manager share one [`LayoutObserver`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutObserver.java) registration.
Android walks the live observer list backwards. Removing two entries inside a
callback could invalidate that walk. The observer delivers to the manager first
and checks both adapter generation and attachment before notifying the host.
Either recipient can stop listening independently.

The host reevaluates the empty view on adapter installation, change, invalidation
and reattachment. Empty means a missing adapter or `Adapter.isEmpty()`. When no
empty view is configured the check leaves host visibility alone. It never calls
the application's `setEmptyView` override again. On replacement the old window
is released and the new layout clamps the retained start to the available data.
See [`AdapterViewEmptyViewTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/AdapterViewEmptyViewTest.java) and [`CoreObserversAndAdaptersHardeningTest`](../../library/src/test/architecture/java/mobi/parchment/widget/adapterview/CoreObserversAndAdaptersHardeningTest.java).

## Remapping a window

[`LayoutUpdateCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutUpdateCoordinator.java) remembers the leading item edge, selection and focus
before regrouping. An incremental update maps positions and identifies content
that needs rebinding. A refreshed snapshot can resolve surviving stable IDs.
An unchanged contiguous window may stay attached. A structural change can pass
reusable rows through [temporary update scrap](recycling.md#layout-reuse).

`MAINTAIN_VIEWPORT_ANCHOR` keeps the old visible item's pixel edge on a prepend.
`PIN_TOP_IF_AT_TOP` reveals the new first item when already at the top. Away
from the top it preserves the anchor and can notify the prepend listener.
For a full refresh, a second drawn stable ID, when available, must move by the
same distance before the coordinator infers a prepend. Moving a single item
during a sort should not trigger that callback.

[`SectionAdapterUpdates`](../../library/src/main/java/mobi/parchment/widget/adapterview/SectionAdapterUpdates.java) maps child edits into the combined adapter. A section can
prepend behind a header. Its local insertion then starts after position zero.
Keep that distinction when updating extent indexes and deciding whether a
top-of-feed policy applies. See [`SectionAdapterPrependAndSaveTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/SectionAdapterPrependAndSaveTest.java).

[`AsyncSubmissionMachine`](../../library/src/main/java/mobi/parchment/widget/adapterview/AsyncSubmissionMachine.java) separates allocating a submission number from publishing
the active generation. A rejected worker submission rolls back without cancelling
an older comparison still in flight. A successful newer submission supersedes the
previous listener. [`ListDiffEngine`](../../library/src/main/java/mobi/parchment/widget/adapterview/ListDiffEngine.java) computes the mapping and payloads. Duplicate
stable IDs remain an error. See [`AsyncListAdapterFuzzTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/AsyncListAdapterFuzzTest.java).

## View parcels

[`CollectionConfigAndStateCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionConfigAndStateCoordinator.java) wraps and unwraps the framework state.
[`LayoutStateRestorer`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutStateRestorer.java) clears obsolete jumps and reflow targets before restoring
the window.

| State | Contents |
|---|---|
| [`LayoutManagerState`](../../library/src/main/java/mobi/parchment/widget/adapterview/LayoutManagerState.java) | First cell position and scroll-axis offset |
| [`StableLayoutManagerState`](../../library/src/main/java/mobi/parchment/widget/adapterview/StableLayoutManagerState.java) | Additional item targets for the anchor, selection and focus, plus the focused descendant ID |
| [`CheckedItemsState`](../../library/src/main/java/mobi/parchment/widget/adapterview/CheckedItemsState.java) | Layout parcel plus checked membership |

The positional form remains readable. The richer form can carry stable IDs or
positional anchors for layouts that regroup. A pending restore survives another save
while waiting for data. [`FocusRestoreCoordinator`](../../library/src/main/java/mobi/parchment/widget/adapterview/FocusRestoreCoordinator.java) resolves the row and descendant
when the item exists again. Passive parallax planes derive placement from the
foreground on the next projection.

[`CheckedIds`](../../library/src/main/java/mobi/parchment/widget/adapterview/CheckedIds.java) stores ordered IDs directly or as consecutive runs within 1,024
64-bit words. If neither representation fits, a marker defers selection storage
to the application. The scroll anchor survives independently. Checked IDs resolve
against the first nonempty snapshot, including incremental insertion.
See [Saving large selections](../USAGE.md#saving-large-selections),
[`ParcelableClassLoaderCreatorTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/ParcelableClassLoaderCreatorTest.java) and [`CheckedItemsRestoreTest`](../../library/src/test/input/java/mobi/parchment/widget/adapterview/CheckedItemsRestoreTest.java).

On API 31+, [`CollectionScrollCapture`](../../library/src/main/java/mobi/parchment/widget/adapterview/CollectionScrollCapture.java) can capture a finite vertical collection
in tiles. It saves the original viewport before moving, checks binding generation
between requests and restores after movement if the same adapter is still attached.
See [`CollectionScrollCaptureInstrumentedTest`](../../library/src/androidTest/java/mobi/parchment/widget/adapterview/CollectionScrollCaptureInstrumentedTest.java).

## Shelves and sections

[`ShelfStateStore`](../../library/src/main/java/mobi/parchment/widget/adapterview/ShelfStateStore.java) keys an inner collection by stable outer identity. The store
captures its anchor, selection and focus before the holder loses its rows.
The focused shelf key disambiguates repeated descendant resource IDs. A new
holder can take ownership, including a matching snapshot prepared during outer
prefetch. Binding installs the adapter and restores state in one layout request.

The store holds weak references to holders. Its configurable history limit defaults
to 1,024 saved entries. Least-recently-used detached entries can be evicted while
active owners and the focused shelf are protected. See the
[shelf example](../USAGE.md#remember-an-independently-scrolling-shelf) and [`ShelfStateStoreTest`](../../library/src/test/adapters/java/mobi/parchment/widget/adapterview/ShelfStateStoreTest.java).

[`SectionAdapter`](../../library/src/main/java/mobi/parchment/widget/adapterview/SectionAdapter.java) can hide a collapsed section or retain its first row as a
header. It emits the corresponding range edit. `saveExpandedState()` stores up
to 1,024 collapsed keys by default. The overload accepts a key budget.
`restoreExpandedState` applies the snapshot to matching installed keyed sections.

## Configuration and memory

A live change in UI mode, density, font scale, locales, direction, orientation
or screen layout invalidates measurements and cached drawing. The coordinator
resets touch and prefetch work, cancels transitions, invalidates the pixel index
and rebuilds from a reflow anchor when one is available. The recycler advances
configuration and binding generations, clears affected shared pools and forces
remeasurement. Paired scenes receive a geometry change too.

`clearRecycledViews()` releases cached resources and cell containers without
replacing the adapter. Temporary detaches complete when safe outside a layout
frame. See [`MillionItemConfigAndTrimSoakTest`](../../library/src/test/architecture/java/mobi/parchment/widget/adapterview/MillionItemConfigAndTrimSoakTest.java) and [`RealWorldChaosAndParcelStressTest`](../../library/src/test/architecture/java/mobi/parchment/widget/adapterview/RealWorldChaosAndParcelStressTest.java).
