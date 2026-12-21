# Parchment Compose

This Android library is an internal project in the [standalone Compose build](../examples/compose/README.md).
Build it from the repository root with JDK 21 and Android SDK 37.1.

```sh
./gradlew -p examples/compose :parchment-compose:assembleRelease
```

The build writes `compose/build/outputs/aar/parchment-compose-release.aar`.
The example uses a Gradle project dependency for the library and its transitive
dependencies. There is no published coordinate for this project.

## Shelf state

Call `rememberShelfStateStore()` once above the shelves that share a screen.
Pass the store and a unique stable ID to each shelf. The store saves its history
through Compose saved state. Keep the same shelf IDs across activity recreation.
The [consumer tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/StatefulShelfTest.kt)
exercise selection and pixel offsets across shelf changes, removal and recreation.

In a `LazyColumn`, use the same stable shelf ID for the item key and
`ParchmentShelf`. Scrolling a shelf out of view keeps its history. Call
`store.forget(shelfId)` when a shelf is permanently removed or its history
should expire. The store has no automatic eviction limit.
The [lazy shelf test](../examples/compose/src/androidTest/java/mobi/parchment/compose/LazyShelfTest.kt)
checks D-pad focus after view reuse and the saved size when the screen
keeps history for just one shelf.

The [AndroidView wrapper](src/main/java/mobi/parchment/compose/ParchmentShelf.kt)
takes a shelf ID, an Android adapter, the shared store and an optional Modifier.
Keep the adapter stable while its contents belong to the same shelf. The wrapper
detaches it when Compose resets or releases the view.

The library requires API 24. It exposes core Parchment, Compose runtime and UI types.
The RecyclerView pooling tests live in the example.
The Java core keeps its own API level and runtime dependency graph.
