# Parchment Compose

This Android library is an internal project in the [standalone Compose build](../examples/compose/README.md).
Build it from the repository root with JDK 21 and Android SDK 37.1.

```sh
./gradlew -p examples/compose :parchment-compose:assembleRelease
```

The build writes `compose/build/outputs/aar/parchment-compose-release.aar`.
The example uses a Gradle project dependency for the library and its transitive
dependencies. There is no published coordinate for this project.

## Vertical lists and horizontal shelves

Use `ParchmentList` for a vertical Android adapter list and `ParchmentShelf`
for a horizontal one. Each shows the first item at the start of the viewport.
Keep the store above the collection and choose a stable ID for each list or
shelf sharing the store.

```kotlin
@Composable
fun PrintList(listId: Long, prints: Adapter, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentList(listId, prints, state, modifier)
}
```

Keep the adapter across recompositions. Give the rows stable IDs to restore the
selection and reading position when a new adapter replaces it. The
[vertical list tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/VerticalListTest.kt)
exercise modifier changes, adapter replacement, switching lists and disposal.

## Fixed grids

Use `ParchmentGrid` for a vertical grid with a positive column count. Change the
count in composition to reflow the visible items. Keep the adapter and grid ID
stable across size changes. The grid accepts the same store as a list.

```kotlin
@Composable
fun PrintGrid(gridId: Long, prints: Adapter, columns: Int, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentGrid(gridId, prints, columns, state, modifier)
}
```

The [grid tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/FixedGridTest.kt)
compare item bounds with accessibility rows and columns, including a partial
last row. They also verify observer removal after a change of adapter or disposal.

## Shelf state

Call `rememberShelfStateStore()` once above the shelves that share a screen.
Pass the store and a unique stable ID to each shelf. The store saves its history
through Compose saved state. Keep the same shelf IDs across activity recreation.
The [consumer tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/StatefulShelfTest.kt)
exercise selection and pixel offsets across shelf changes, removal and recreation.

The [AndroidView wrapper](src/main/java/mobi/parchment/compose/ParchmentShelf.kt)
takes a shelf ID, an Android adapter, the shared store and an optional Modifier.
Keep the adapter stable while its contents belong to the same shelf. The wrapper
detaches it when Compose resets or releases the view.

The library requires API 24. It exposes core Parchment, Compose runtime and UI types.
The RecyclerView pooling tests live in the example.
The Java core keeps its own API level and runtime dependency graph.
