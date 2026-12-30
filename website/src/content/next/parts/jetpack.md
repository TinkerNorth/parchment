## Move a screen in stages

First [stage the preview in your app](/next/guides/start/#try-the-preview-in-another-app). Keep your adapter and give each mounted collection its own stable ID and controller. When you move a row to Compose, use its model ID as the item's `Long` key. To switch renderers mid-session, save the visible item's ID and resolve its index in the new renderer. Test a fling to the first row, a keyboard resize and a return to a focused shelf.

## Paging 3

Create one `Pager` per query and collect its flow once for each presenter. Let Paging manage load states. The examples use unique, nonnegative photo IDs and reserve negative keys for placeholders and controls. [Run the optional Paging checks](../../checks/paging/README.md) to exercise loading, retry and refresh.

### Android View

Use Paging Common and Android coroutines. [PhotoRows](../../checks/paging/src/test/java/test/parchment/paging/PhotoRows.kt) connects an `IncrementalAdapter` to a [Paging presenter](../../checks/paging/src/test/java/test/parchment/paging/ParchmentPagingPresenter.kt). Use `peek` to inspect an item without triggering a load. Read the live item while binding and disable a row while its item is null. Leave `hasStableIds()` false when multiple placeholders share the same invalid ID.

### Adapter hosted in Compose

Keep the same adapter and let a `LaunchedEffect` collect the feed. Give each `ParchmentList` a distinct ID. The [gallery](../../checks/paging/src/test/java/test/parchment/paging/Gallery.kt) places retry and refresh controls outside the list so a failed initial load can still be retried.

### Native Compose

With Paging Compose, call `collectAsLazyPagingItems()` and take `snapshot = pages.itemSnapshotList`. Use `snapshot.size` for the count and `snapshot[index] ?: -2L - index` for each key. This leaves `-1L` available for a footer. Read `pages[index]` only inside item content so key lookups outside the viewport do not start loads.

### Check updates and scroll position

When an earlier page arrives, `ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR` keeps the current item visible even at the start. Test loading, eviction and reordering with [the native Paging checks](../../checks/paging/src/test/java/test/parchment/paging/ComposeNativeLazyPagingItemsTest.kt). These use Paging Common with a test presenter. A dropped first page should never look like a new prepend.
