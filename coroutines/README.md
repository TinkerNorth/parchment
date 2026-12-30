# Coroutines for native collections

The internal `:parchment-coroutines` Android library belongs to the standalone
[example build](../examples/compose/settings.gradle.kts). Add
`implementation(project(":parchment-coroutines"))` in that build to opt in.
It supports API 21 and uses Parchment core and Kotlin coroutines. It has no
Compose dependency or published Maven coordinate.

## Viewport Flow

Collect a native list, grid or patterned collection in a scope owned by its
screen. Here `showRange` accepts a `ViewportState` and runs on the collector’s
dispatcher. Use a main-thread scope when it updates views.

```kotlin
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.viewportStates

val reading = screenScope.launch {
    gallery.viewportStates().collect(::showRange)
}
```

Each collection registers one listener on the main looper. The first update
reports the current viewport, which can be `ViewportState.EMPTY` before layout.
Changes within a looper turn can coalesce. A slow collector receives the latest
distinct snapshot when it resumes.

Cancel the scope when its screen ends, or call `reading.cancel()` to stop one
reader. Use `reading.cancelAndJoin()` from a coroutine to wait for main-thread
listener removal. Other collectors and listeners remain registered.

## Observe while a view is started

In a Fragment, start this once in `onViewCreated`. Use the view’s owner
so replacing the view also ends its subscription. This example uses the
app’s AndroidX Lifecycle runtime.

```kotlin
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.viewportStates

val owner = viewLifecycleOwner
val watching = owner.lifecycleScope.launch {
    owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
        gallery.viewportStates().collect(::showRange)
    }
}
```

Stopping the view removes the listener. Restarting reads the current
viewport. Destroying the view ends the job. If you hand the same gallery
to another owner while the first is still alive, call
`watching.cancelAndJoin()` in a coroutine before starting the next reader.
Import `kotlinx.coroutines.cancelAndJoin` for that handoff.

For media, put `gallery.observeUpcomingMedia(media).use { awaitCancellation() }`
inside its own `repeatOnLifecycle` block. Each stop closes the subscription
and cancels outstanding targets.

## Wait for a scroll

Call `awaitSmoothScrollToPosition(position)` on any `AbstractAdapterView`, or
`awaitSmoothScrollToItemId(itemId, alignment = null)` on a `ListView`,
`GridView`, or `GridPatternView`, from any dispatcher. The request starts on
the main looper (`Dispatchers.Main.immediate`). If the view is detached from a
window or rejects the request (for example when empty), the function returns
`null`. An accepted request suspends until it finishes and returns its native
`ScrollCompletion.Outcome`: `COMPLETED`, `INTERRUPTED`, `REPLACED`, or
`TARGET_REMOVED`.

```kotlin
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.awaitSmoothScrollToItemId
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.widget.adapterview.SnapAlignment

val waiting = screenScope.launch {
    val outcome = gallery.awaitSmoothScrollToPosition(position)
    val byId = listView.awaitSmoothScrollToItemId(itemId, SnapAlignment.CENTER)
    showResult(outcome, byId)
}
```

Cancelling `waiting` before its main-thread dispatch skips the request.
Once submitted, **cancellation ends only the wait**. The motion may finish
or a newer request may take its place. Use `gallery.stopScroll()` only
when you intend to stop whichever motion is current.

## Background diffing and `AsyncListAdapter`

Adapt any `CoroutineDispatcher` (prefer a background dispatcher such as
`Dispatchers.Default`) into an `Executor` for `AsyncListAdapter` with
`CoroutineDispatcher.asDiffExecutor()`, and use
`AsyncListAdapter.submitListAndAwait(items)` to submit an immutable snapshot on
the main looper and suspend until the diff commits or is superseded.

```kotlin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.asDiffExecutor
import mobi.parchment.coroutines.submitListAndAwait

val diffExecutor = Dispatchers.Default.asDiffExecutor()

val publishing = screenScope.launch {
    val committed = adapter.submitListAndAwait(updatedItems)
    if (committed) {
        onPublished()
    }
}
```

`submitListAndAwait` returns `true` when `items` commits as the active adapter
contents (including empty-to-empty and identical-content commits) and `false` if
a newer submission supersedes the request before publication. Duplicate stable
IDs reject the submission with `IllegalArgumentException`, and synchronous
worker failures propagate directly. Cancelling before main-thread dispatch skips
submission; cancelling afterward ends only this wait without cancelling the
adapter's background diff.

## Checked item IDs

Collect `checkedItemIds()` on any `AbstractAdapterView` to observe a cold,
conflated, distinct `Flow<List<Long>>` of checked stable item IDs starting with
the current snapshot on `Dispatchers.Main.immediate`.

```kotlin
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.checkedItemIds

val selection = screenScope.launch {
    gallery.checkedItemIds().collect(::renderSelection)
}
```

Each collector registers an independent additive listener through
`AbstractAdapterView.addOnCheckedItemsChangedListener` and removes it on
cancellation, leaving any primary `setOnCheckedItemsChangedListener` callback
and other active collectors undisturbed.

## Working ranges and upcoming media

Observe concentric working ranges with `workingRangeSnapshots()` or
`workingRangeEvents()` on any `AbstractAdapterView`. Each collector owns an
independent `WorkingRangeSubscription` on `Dispatchers.Main.immediate` that
closes automatically when collection ends or cancels:

- `workingRangeSnapshots(): Flow<WorkingRangeSnapshot>` — cold, conflated,
  distinct flow emitting the latest `WorkingRangeSnapshot` (slow collectors may
  skip intermediate snapshots).
- `workingRangeEvents(): Flow<WorkingRangeEvent>` — cold, un-conflated
  (`Channel.UNLIMITED`) flow emitting ordered `WorkingRangeEvent` updates so
  item tier entries and exits stay paired:
  - `WorkingRangeEvent.SnapshotChanged(val snapshot: WorkingRangeSnapshot)`
  - `WorkingRangeEvent.ItemEntered(val position: Int, val tier: WorkingRangeTier)`
  - `WorkingRangeEvent.ItemExited(val position: Int, val tier: WorkingRangeTier)`

```kotlin
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.WorkingRangeEvent
import mobi.parchment.coroutines.workingRangeEvents
import mobi.parchment.coroutines.workingRangeSnapshots

val ranges = screenScope.launch {
    try {
        gallery.workingRangeEvents().collect { event ->
            when (event) {
                is WorkingRangeEvent.SnapshotChanged -> updateBounds(event.snapshot)
                is WorkingRangeEvent.ItemEntered -> startPrep(event.position, event.tier)
                is WorkingRangeEvent.ItemExited -> cancelPrep(event.position, event.tier)
            }
        }
    } finally {
        cancelAllPendingPrep()
    }
}

val snapshots = screenScope.launch {
    gallery.workingRangeSnapshots().collect(::renderWorkingRange)
}
```

Closing a `WorkingRangeSubscription` stops callbacks without emitting synthetic
`ItemExited` events for items still inside a range, so release any work started
on `ItemEntered` inside `finally` (or `onCompletion`). Keep work off the main
thread.

For upcoming media (`OnUpcomingMediaListener`), keep the native subscription on
the main looper inside `use { awaitCancellation() }` because closing
`MediaForecastSubscription` cancels every outstanding `MediaTarget` directly.
Keep a handle for each load started by `onMediaRequested` and clear it in
`onMediaCancelled` using the same `MediaTarget` instance. See
[UpcomingPrints](../sample/src/main/java/mobi/parchment/ui/feature/demo/UpcomingPrints.java).

```kotlin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

val loading = screenScope.launch(Dispatchers.Main.immediate) {
    gallery.observeUpcomingMedia(media).use { awaitCancellation() }
}
```

Cancel jobs independently or cancel the screen scope to close all subscriptions.

## Save a bounded set of shelves

A screen using AndroidX SavedState can register the native
`ShelfStateStore` directly. This recipe needs no coroutine. On the main
thread, use the screen’s `SavedStateRegistryOwner` after restoration
(for example, after `super.onCreate` in a `ComponentActivity`). Register
once, before binding the first shelf.

```kotlin
import androidx.savedstate.SavedStateRegistry
import mobi.parchment.widget.adapterview.ShelfStateStore

val registry = owner.savedStateRegistry
val key = "dashboard.shelves"
val shelves = ShelfStateStore()
val provider = SavedStateRegistry.SavedStateProvider(shelves::saveState)
registry.registerSavedStateProvider(key, provider)
shelves.restoreState(registry.consumeRestoredStateForKey(key))
```

Use a stable, unique registry key per dashboard. `ShelfStateStore` bounds saved
entries in LRU order (`DEFAULT_MAX_SAVED_ENTRIES = 1024`, configurable via
`ShelfStateStore(maxSavedEntries)`), and calling `shelves.forget(retiredId)`
before replacing a retired shelf discards its history immediately. See
[binding a shelf](../docs/USAGE.md#remember-an-independently-scrolling-shelf).

Keep the provider registered across stops so the owner can save it.
If the dashboard leaves permanently before its owner, release only its
own provider. A newer dashboard may already be using the same key.

```kotlin
if (registry.getSavedStateProvider(key) === provider) {
    registry.unregisterSavedStateProvider(key)
}
```

## Verify the staged archives

Use Python 3.11 or later. From the repository root, run
`python3 -B scripts/verify_compose_consumer.py`.
Add `--offline` to use cached dependencies. The Android host checks run this
script automatically.

The script stages core, Compose and coroutines in a temporary Maven repository
at version `0.0.0-compose-test`. It compares the staged coroutines AAR with the
local release AAR byte for byte. It checks the sources JAR against the Kotlin
files in the checkout, verifies Kotlin metadata, archive package purity, and
required public API anchors via `scripts/check_companion_payloads.py` covering
all six public Kotlin API
files (`ViewportFlowKt`, `ScrollAwaitKt`, `AsyncListAdapterAwaitKt`,
`CheckedItemsFlowKt`, `WorkingRangeEvent`, and `WorkingRangeFlowKt`), and
verifies compiled `invokestatic` calls in the consumer reader.

Core and coroutines use the same compile SDK, 37.0. The coroutines
manifest sets the minimum device API to 21. The archive check rejects
extra classes, embedded libraries, resources and manifest components.
Building the full example also requires SDK 37.1 for Compose UI.

The POM and Gradle module metadata must agree on the test version and
dependency scopes. Core, the Kotlin standard library and coroutines core
are available when compiling. The Android dispatcher is a runtime dependency.
The Gradle metadata must identify the exact AAR and sources JAR.

## Compile a plain Android consumer

The same script builds the [Kotlin caller](../checks/coroutines/src/main/java/probe/nativeview/Reader.kt)
in four fresh Android library projects with compile SDK 37.0 and minSdk 21.
Each project declares only the staged coroutines library and uses neither
the Compose plugin nor Compose UI. Each row runs once with Gradle module
metadata and once with Maven POMs alone.

| Kotlin compiler in the client | Resolved Kotlin standard library |
| --- | --- |
| Built into Android Gradle plugin 9.5.3 | 2.2.21 |
| Kotlin Gradle plugin 2.4.21 selected explicitly | 2.4.21 |

The producer uses the example project's compiler with Kotlin language and
API version 2.2 for this module. AGP 9.5.3 requests Kotlin standard library
2.2.10 directly, and conflict resolution with `parchment-coroutines` and
`kotlinx-coroutines` 1.11.0 selects 2.2.21 while keeping Kotlin 2.2 metadata
readable by the bundled compiler and letting a newer client select its own
standard library. The checks inspect the calls to both functions, the client’s
Kotlin metadata and the staged AAR bytes.

For each compiler and metadata format, the verifier checks the release
compile and runtime classpaths against `checks/consumers/coroutines.tsv`.
Only `parchment-coroutines` and the Kotlin standard library added by the
plugin appear as direct requests. The verifier checks every selected
module and version, including the coroutines BOM. The Android dispatcher
appears only at runtime.

These are compile checks. They do not install the client on an API 21 device.
The [Compose checks](../compose/README.md#verify-the-private-android-consumer)
use separate projects. All temporary artifacts stay outside the signed
release inventory.
