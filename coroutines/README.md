# Viewport Flow

The internal `:parchment-coroutines` Android library belongs to the standalone
[example build](../examples/compose/settings.gradle.kts). Add
`implementation(project(":parchment-coroutines"))` in that build to opt in.
It supports API 21 and uses Parchment core and Kotlin coroutines. It has no
Compose dependency or published Maven coordinate.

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
