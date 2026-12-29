# Coroutines for Parchment Views

Use `parchment-coroutines` to observe an Android View or wait for an adapter
update or scroll. It requires core and Kotlin coroutines. The Android dispatcher
is a runtime dependency. Compose is optional. For composable items see
[native Compose](../compose-native/README.md), or [host your adapter in Compose](../compose/README.md).

**3.2.0 source preview** · API 21+ · compile SDK 37 ·
[`mobi.parchment.coroutines`](src/main/java/mobi/parchment/coroutines)

[Stage the preview in your app](../docs/guides/jetpack.md) or use
`implementation(project(":parchment-coroutines"))` inside the
[standalone Compose build](../examples/compose/settings.gradle.kts).
Parchment 3.1.0 on Maven Central has no coroutines companion. From the checkout
root, build the AAR with JDK 21.

```sh
./gradlew -p examples/compose :parchment-coroutines:assembleRelease
```

## Viewport Flow

Collect from a scope owned by the screen. The library registers and removes
each listener on the main looper. The collector runs on its own dispatcher,
so use a main-thread scope when updating UI.

```kotlin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ViewportState

internal fun CoroutineScope.watchViewport(
    gallery: AbstractAdapterView<*, *>,
    render: (ViewportState) -> Unit,
): Job = launch {
    gallery.viewportStates().collect { render(it) }
}
```

The first update is the current viewport, possibly `ViewportState.EMPTY`
before layout. A slow collector sees the latest distinct snapshot when it
resumes. Cancel the returned job to remove just that listener. Use
`cancelAndJoin()` from another coroutine if a new owner needs to wait for
listener removal.

## Observe while a view is started

In a Fragment, use the view's lifecycle so a replaced View cannot keep a
collector alive. Call this once from `onViewCreated` with `viewLifecycleOwner`.
The app supplies AndroidX Lifecycle, for example
`androidx.lifecycle:lifecycle-runtime-ktx:2.9.4`.

```kotlin
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.checkedItemIds
import mobi.parchment.widget.adapterview.AbstractAdapterView

internal fun watchSelection(
    owner: LifecycleOwner,
    gallery: AbstractAdapterView<*, *>,
    render: (List<Long>) -> Unit,
): Job = owner.lifecycleScope.launch {
    owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
        gallery.checkedItemIds().collect { render(it) }
    }
}
```

`checkedItemIds()` emits the current stable IDs in selection order, oldest
first. It conflates updates, suppresses duplicates and leaves a primary
`setOnCheckedItemsChangedListener` callback intact. Stopping the view cancels
the collection. Restarting it reads the latest selection. Use a separate
child coroutine for each simultaneous collection.

## Wait for a scroll

Call `awaitSmoothScrollToPosition(position)` on any `AbstractAdapterView`.
For an aligned seek on a `ListView`, `GridView` or `GridPatternView`, supply
a stable-ID adapter. The aligned position overload clamps the requested
index to the item range and resolves the ID. If you already know the ID,
use it directly.

```kotlin
import mobi.parchment.coroutines.awaitSmoothScrollToItemId
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.listview.ListView

internal suspend fun centerPhoto(list: ListView<*>, id: Long): ScrollCompletion.Outcome? =
    list.awaitSmoothScrollToItemId(id, SnapAlignment.CENTER)
```

The request starts on `Dispatchers.Main.immediate` from any dispatcher.
A detached View, unsupported alignment or rejected request returns `null`.
Accepted requests return `COMPLETED`, `INTERRUPTED`, `REPLACED` or
`TARGET_REMOVED`. Cancellation before dispatch skips the request. After
submission, **cancellation ends only the wait**. Call `stopScroll()` on the
main thread only when you intend to stop whichever motion is current.
See the [scroll overload tests](src/test/java/mobi/parchment/coroutines/ScrollAwaitExtensionsTest.kt).

## Background diffing and AsyncListAdapter

Pass `Dispatchers.Default.asDiffExecutor()` to your adapter's worker
constructor to move comparisons off the main thread. Submit immutable items
using `submitListAndAwait`.

```kotlin
import mobi.parchment.coroutines.submitListAndAwait
import mobi.parchment.widget.adapterview.AsyncListAdapter

internal suspend fun <T> publishRows(adapter: AsyncListAdapter<T>, rows: List<T>?): Boolean =
    adapter.submitListAndAwait(rows)
```

A commit returns `true`, including identical content. A newer submission
superseding this one returns `false`. Passing `null` clears the adapter.
Duplicate stable IDs throw `IllegalArgumentException`. Cancellation after
submission leaves the background diff running. See the
[editable data tests](src/test/java/test/parchment/coroutines/KotlinEditableDatasetRecipeTest.kt)
and [Paging 3 guide](../docs/guides/paging3.md) for paged data.

## Working ranges and upcoming media

Choose by what the observer must retain. Each collection owns a separate
`WorkingRangeSubscription` that closes when collection ends.

| API | Behavior | Suitable for |
| --- | --- | --- |
| `workingRangeSnapshots()` | Conflated, distinct bounds. Before layout, waits for a committed snapshot. | Rendering the latest preload window |
| `workingRangeEvents()` | Ordered events with `Channel.UNLIMITED`. Slow consumers can accumulate a backlog. | Pairing preparation with cancellation |
| `workingRangeEvents(capacity, onBufferOverflow)` | Positive finite capacity. Defaults to `DROP_OLDEST`. `DROP_LATEST` retains queued events. | Telemetry where missing events are acceptable |

The bounded overload rejects zero, `Channel.UNLIMITED` and
`BufferOverflow.SUSPEND` because synchronous View callbacks cannot suspend.
Either drop policy can lose an entry or exit. Keep resource ownership out of
a lossy event stream.

```kotlin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import mobi.parchment.coroutines.WorkingRangeEvent
import mobi.parchment.coroutines.workingRangeEvents
import mobi.parchment.widget.adapterview.AbstractAdapterView

internal fun rangeTelemetry(view: AbstractAdapterView<*, *>): Flow<WorkingRangeEvent> =
    view.workingRangeEvents(capacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
```

The [working range tests](src/test/java/mobi/parchment/coroutines/WorkingRangeFlowTest.kt)
cover both overflow policies. With the lossless overload, handle
`WorkingRangeEvent.SnapshotChanged`, `ItemEntered` and `ItemExited`
promptly. Offload slow work. Release any remaining targets in `finally`,
because closing the subscription emits no synthetic exits.

For upcoming media, run `gallery.observeUpcomingMedia(listener).use { awaitCancellation() }`
on the main looper in its own lifecycle coroutine. Closing the subscription
cancels outstanding targets. Match each `onMediaCancelled` to the same
`MediaTarget` instance from `onMediaRequested`. The
[Java sample](../sample/src/main/java/mobi/parchment/ui/feature/demo/UpcomingPrints.java)
shows how to keep those handles.

## Active playback focus

Collect `activePlaybackFocus()` for one playback candidate per viewport.
Each collector owns a separate controller, which closes on cancellation.
The flow conflates updates and emits distinct [`PlaybackFocusState`](src/main/java/mobi/parchment/coroutines/PlaybackFocusState.kt)
values. In a mixed feed, pass an eligibility predicate to exclude photos
and placeholders. The default configuration prefers an eligible focused
item, useful on a TV with focusable rows.

```kotlin
import mobi.parchment.coroutines.PlaybackFocusState
import mobi.parchment.coroutines.activePlaybackFocus
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate

internal suspend fun watchPlayback(
    view: AbstractAdapterView<*, *>,
    playable: PlaybackEligibilityPredicate,
    render: (PlaybackFocusState) -> Unit,
) {
    try {
        view.activePlaybackFocus(eligibility = playable).collect { render(it) }
    } finally {
        render(PlaybackFocusState.EMPTY)
    }
}
```

Call this inside the same `STARTED` lifecycle pattern. Check `hasActiveItem`
before using `activePosition`. With stable IDs, key the player by
`activeStableId`. Use `nextCandidatePosition` and `nextCandidateStableId`
for speculative buffering. `isScrollingTooFast` reports velocity suppression.
The app owns player cleanup. The example sends an empty state on cancellation
so the renderer can pause. See [playback tests](src/test/java/mobi/parchment/coroutines/PlaybackFocusFlowTest.kt).

## Save a bounded set of shelves

Use a [`ShelfStateStore`](../docs/USAGE.md#remember-an-independently-scrolling-shelf)
to save a dashboard's reading positions independently of collection jobs.
Register `shelves::saveState` under a unique AndroidX SavedState registry key
and pass `consumeRestoredStateForKey(key)` to `shelves.restoreState` before
binding the first shelf. Keep the provider registered across stops. The store
defaults to 1,024 entries, evicts the least recently used entry at capacity
and supports `forget(id)` for permanent removals.

## Verify the staged archives

From the repository root, run `python3 -B scripts/verify_compose_consumer.py`
with Python 3.11+. Add `--offline` to use cached dependencies. The script
stages core, Compose and coroutines in a temporary Maven repository and
compares the AARs, Kotlin sources, HTML documentation and metadata against
the build. The coroutines AAR includes a [baseline profile](src/main/baseline-prof.txt),
consumer R8 rules and [embedded Lint checks](../lint/README.md) in `lint.jar`.

The [eight Kotlin source files](src/main/java/mobi/parchment/coroutines) cover
viewport and selection flows, scroll and diff completion, working-range
events and flows, and playback state and flows. The [archive checks](../scripts/check_companion_payloads.py)
inspect package boundaries and selected public classes. The tests above
exercise the bounded buffer and playback behavior.

## Compile a plain Android consumer

The [verifier](../scripts/verify_compose_consumer.py) compiles the
[Kotlin reader](../checks/coroutines/src/main/java/probe/nativeview/Reader.kt)
in four Android library projects (compile SDK 37, minSdk 21). Each compiler
uses Gradle module metadata and Maven POMs separately. These projects need
neither Compose UI nor its compiler plugin.

| Client compiler | Resolved Kotlin standard library |
| --- | --- |
| Built into Android Gradle plugin 9.5.3 | 2.2.21 |
| Explicit Kotlin Gradle plugin 2.4.21 | 2.4.21 |

The [producer](build.gradle.kts) uses Kotlin 2.4.21 with language and API
version 2.3. Its declared standard library is 2.2.21. The verifier checks
compiled calls and [compile and runtime classpaths](../checks/consumers/coroutines.tsv).
The Android dispatcher appears only at runtime. These checks compile clients
without installing them on a device. The [Compose checks](../compose/README.md#verify-the-private-android-consumer)
run separately.
