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

The library requires API 24. It exposes core Parchment and Compose runtime types.
The AndroidView wrapper and the RecyclerView pooling tests live in the example.
The Java core keeps its own API level and runtime dependency graph.
