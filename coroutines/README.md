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

Call `awaitSmoothScrollToPosition` from any dispatcher. The request starts
on the main looper. An empty collection can reject the request, in which
case the function returns `null`. An accepted request returns its native
`ScrollCompletion.Outcome`, one of `COMPLETED`, `INTERRUPTED`, `REPLACED`
or `TARGET_REMOVED`.

```kotlin
import kotlinx.coroutines.launch
import mobi.parchment.coroutines.awaitSmoothScrollToPosition

val waiting = screenScope.launch {
    val outcome = gallery.awaitSmoothScrollToPosition(position)
    showResult(outcome)
}
```

Cancelling `waiting` before its main-thread dispatch skips the request.
Once submitted, **cancellation ends only the wait**. The motion may finish
or a newer request may take its place. Use `gallery.stopScroll()` only
when you intend to stop whichever motion is current.

## Media and working ranges

Use the native listeners directly on the main looper. A buffered Flow can
drop requests under load. Even an unlimited queue cannot deliver a final
cancellation to a collector that has stopped.

`media` implements `OnUpcomingMediaListener`. Keep a handle for each load
started by `onMediaRequested` and clear it in `onMediaCancelled` using the
same `MediaTarget` instance. See [UpcomingPrints](../sample/src/main/java/mobi/parchment/UpcomingPrints.java).
Closing the subscription cancels outstanding targets.

```kotlin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch

val loading = screenScope.launch(Dispatchers.Main.immediate) {
    gallery.observeUpcomingMedia(media).use { awaitCancellation() }
}
```

`ranges` implements `OnWorkingRangeListener`. Closing this subscription
stops callbacks without sending exits for active entries. Here
`ranges.cancelPending()` releases any work the listener still owns.
Handle exits for unknown entries if a callback can change the viewport
during initial delivery.

```kotlin
val preparing = screenScope.launch(Dispatchers.Main.immediate) {
    try {
        gallery.observeWorkingRange(ranges).use { awaitCancellation() }
    } finally {
        ranges.cancelPending()
    }
}
```

Cancel either job independently or cancel the screen scope to close both.
Keep callbacks short and run expensive loading off the main thread.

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

Use a stable, unique registry key per dashboard. Bound the number of
distinct shelf keys you retain across recreations. For example, a dashboard
with four shelves can keep four stable IDs. Before replacing a shelf, call
`shelves.forget(retiredId)` to discard its history. Recycling one holder
across many IDs does not limit the saved data. See [binding a shelf](../docs/USAGE.md#remember-an-independently-scrolling-shelf).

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
files in the checkout and looks for Kotlin metadata in the AAR. It also
checks for `ViewportFlowKt` and `ScrollAwaitKt`, the classes that provide
`viewportStates` and `awaitSmoothScrollToPosition`.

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
| Built into Android Gradle plugin 9.5.3 | 2.2.10 |
| Kotlin Gradle plugin 2.4.21 selected explicitly | 2.4.21 |

The producer uses the example project's compiler with Kotlin language and
API version 2.2 for this module. That lets the bundled compiler read the
library while a newer client can select its own standard library. The checks
inspect the calls to both functions, the client’s Kotlin metadata and the
staged AAR bytes.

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
