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

[Run the showcase](../examples/compose/README.md#run-the-showcase) or the
[comparison gallery](../examples/compose/README.md#run-the-gallery) to try an
Android adapter hosted in Compose on a device or emulator.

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

## Masonry grids

`ParchmentMasonryGrid` places each photo in the shortest column. Pass a positive
column count. An adapter implementing `MasonryItemAspectRatios` supplies each
photo’s width divided by its height before binding. Other items default to squares.

```kotlin
@Composable
fun PhotoWall(id: Long, photos: Adapter, columns: Int, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentMasonryGrid(id, photos, columns, state, modifier)
}
```

Keep the same adapter and ID while changing the number of columns. The
[device tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/MasonryHostTest.kt)
check unequal photos, a clipped leading edge, accessibility columns and disposal.

## Justified photo rows

`ParchmentJustifiedGrid` fills each complete row and limits the height of a
partial last row. Pass a positive target height in pixels. The adapter can
implement `ItemAspectRatios` to supply the width divided by the height of each
photo. Changing the target reflows the existing View.

```kotlin
@Composable
fun Album(id: Long, photos: Adapter, heightPx: Int, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentJustifiedGrid(id, photos, heightPx, state, modifier)
}
```

For right-to-left layouts enable `android:supportsRtl="true"` on the application.
The [album tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/JustifiedHostTest.kt)
check both directions, reflow of a partial row, a clipped leading edge and removal.

## Masked carousels

`ParchmentCarousel` takes a `CarouselStyle`. Use the hero preset for one
dominant card or multi-browse to fit several large cards. The preferred
card width is a positive pixel value used for multi-browse. A single card
fills the strip in either mode.

```kotlin
@Composable
fun Covers(id: Long, covers: Adapter, widthPx: Int, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    val style = CarouselStyle(MaskedCarouselView.Preset.MULTI_BROWSE, widthPx, cornerRadiusPx = 12f)
    ParchmentCarousel(id, covers, style, state, modifier)
}
```

Set `hardwareShaderMasking = false` for the View’s outline or software path.
The default allows the View to use shader masking when supported. A zero
corner radius disables rounding. The [device tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/CarouselHostTest.kt)
exercise visible card and preview bounds, preset changes, masking options and release.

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

## Pattern grids

Use `ParchmentPatternGrid` with a vertical `SectionLayout`. The layout applies to
the whole adapter or repeats from the start of each immediate section in a
sectioned adapter. A pinned heading occupies the first real item of each
nonempty section. The heading extent is in pixels.

```kotlin
@Composable
fun PrintMosaic(gridId: Long, prints: Adapter, layout: SectionLayout, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    ParchmentPatternGrid(gridId, prints, layout, state, modifier)
}
```

Keep the same layout instance until the policy changes. For example, pass
`layout.withPinnedHeader(36)` to reserve a 36 pixel heading. Create that
derived policy once per change. The [pattern tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/PatternGridTest.kt)
check tile bounds, heading changes, repeated groups and adapter replacement.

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

The [gesture test](../examples/compose/src/androidTest/java/mobi/parchment/compose/NestedShelfTest.kt)
starts each swipe over a shelf in a padded `LazyColumn`. Horizontal drags
and flings move the shelf. Vertical gestures move the column. Switching
between LTR and RTL preserves the shelf’s pixel offset and physical card
order. Enable `android:supportsRtl="true"` on the application so the
embedded view can follow layout direction changes.

Avoid relying on a vertical `ParchmentList` to exhaust its scroll range before
a surrounding `LazyColumn` moves. The column can take the gesture while the
list still has room. The [same-axis experiment](../examples/compose/src/androidTest/java/mobi/parchment/compose/NestedVerticalListTest.kt)
forwards drag distances through a test-only Android parent. It separately
opts into [AndroidXNestedFling](../recyclerview/README.md) for a fling that
reaches the edge after release. The wrapper installs neither bridge.

The [AndroidView wrapper](src/main/java/mobi/parchment/compose/ParchmentShelf.kt)
takes a shelf ID, an Android adapter, the shared store and an optional Modifier.
Keep the adapter stable while its contents belong to the same shelf. The wrapper
detaches it when Compose resets or releases the view.

The library requires API 24. It exposes core Parchment, Compose runtime and UI types.
The RecyclerView pooling tests live in the example.
The Java core keeps its own API level and runtime dependency graph.

## Paired lists

`ParchmentParallax` places a decorative vertical list behind a second vertical
list. Only the foreground accepts navigation, touch and accessibility input.
The foreground also owns the saved reading position. To change the artwork
independently, keep its foreground adapter and pair ID stable.

```kotlin
@Composable
fun Chapters(id: Long, artwork: Adapter, chapters: Adapter, modifier: Modifier = Modifier) {
    val state = rememberShelfStateStore()
    val layers = ParallaxLayers(artwork, chapters)
    ParchmentParallax(id, layers, state, modifier)
}
```

The default pairs scenes in order. Pass `ParallaxOptions` to configure scene
mapping and the handoff point. The default rendering path uses Canvas.
Setting `hardwareBackgroundPlane = true` requests an optional hardware plane.
The View still checks eligibility. Set `motionEnabled = false` to disable
continuous travel. System motion preferences also apply.

The [paired tests](../examples/compose/src/androidTest/java/mobi/parchment/compose/PairedHostTest.kt)
exercise a handoff while idle, a background-only replacement, foreground offset,
decorative accessibility, reduced-motion fallback and release of both adapters.

## Verify the private Android consumer

Use Python 3.11 or later. From the repository root, run
`python3 -B scripts/verify_compose_consumer.py`.
Add `--offline` to use cached dependencies. The Android host checks run this
verification automatically.

The script stages core, Compose and [coroutines](../coroutines/README.md#verify-the-staged-archives)
in a temporary Maven repository at version `0.0.0-compose-test`.

Two fresh Android projects outside the checkout compile the same Kotlin
callers. Each declares only the Compose library. The script copies just
the core and Compose AARs into each project’s private repository, leaving
`parchment-coroutines` out of both. One project receives only Gradle
module metadata. The other receives only Maven POMs and disables metadata
redirection. Four [plain Kotlin builds](../coroutines/README.md#compile-a-plain-android-consumer)
exercise coroutines without Compose.

The verifier matches the staged Compose AAR to the local release output,
compares every Kotlin release source with the checkout and checks the core
and companion AAR bytes on both classpaths. It looks for
all eight host classes, the saver, `CarouselStyle`, `ParallaxLayers`, Kotlin
metadata and the five XML layouts. Masonry, justified rows and the carousel
create their views in code. The layouts must match the source files byte
for byte. Classes, resource symbols and manifest entries must match the
reviewed release contents. An extra gallery class fails this check even
when it shares a package with the library.

The staged library declares a minimum compile SDK of 37.1 in its AAR
metadata. Its manifest sets the minimum device API to 24.

The verifier checks each reader’s release compile and runtime classpaths
against `checks/consumers/compose.tsv`. The only direct requests are for
`parchment-compose` and the Kotlin standard library added by the plugin.
Both formats resolve the same artifacts. The only difference in selected
modules is the Compose BOM, which appears with Gradle metadata. At runtime,
Gradle reports the same AndroidX Core 1.16.0 file for the regular and ad hoc
variants. Both occurrences count.

Each reader rejects local file or project dependencies. The full Compose
Foundation artifact belongs to the native layout example. RecyclerView is
used in its device tests and Paging in a separate test project. The readers
check that all three stay out of the library’s compile and runtime inputs.

The JDK's `javap` verifies that both readers call the shelf, list, fixed
grid, pattern grid, masonry grid, justified grid, carousel, parallax pair
and state saver.

The script also builds an isolated non-launcher consumer APK (`checks/compose/apk`)
against the staged `parchment` and `parchment-compose` AARs and inspects its
merged manifest and DEX class list with `apkanalyzer` to confirm zero Compose
Foundation, RecyclerView, or Paging classes leak into the packaged APK.

The verification publication exists only when a scratch directory is supplied.
It has a local file destination and stays outside the signed release inventory.
