# Jetpack Compose Native quickstart

Build pure Jetpack Compose `LazyLayout` lists, pinch-to-zoom grids, and 3D spatial shelves backed by Parchment’s 64-bit scroll engine using `:parchment-compose-native` (`mobi.parchment.compose.lazy`), then launch the seven-stage Compose Showcase app. Compare the twin Views and Compose engines in the [Twin Showcases overview](/next/demos/#twin-showcase-apps) and read the full module contract in [Parchment Native Compose](/next/guides/compose-native/).

## Set up `:parchment-compose-native`

`:parchment-compose-native` is a source library inside the standalone `examples/compose` Gradle build targeting Android API 24+ (compile SDK 37.1, JDK 21) with zero `AndroidView`, `androidx.recyclerview`, or `androidx.paging` dependencies. Follow the [pinned source checkout](/next/guides/start/#run-the-matching-app) through `git checkout --detach`, then depend on `implementation(project(":parchment-compose-native"))` inside the `examples/compose` build.

## 1. Build a sticky-header `LazyParchmentList`

Hoist a saveable `ParchmentState` with `rememberParchmentState()`. It owns the 64-bit `scrollOffsetPixels` coordinate, reading anchor, and single-owner attachment guard. Pass it to `LazyParchmentList` alongside `stickyHeader` and keyed `items`:

```kotlin
val state = rememberParchmentState()

LazyParchmentList(
    state = state,
    spacing = 8.dp,
    contentPadding = PaddingValues(16.dp),
    modifier = Modifier.fillMaxSize(),
) {
    stickyHeader(key = -1L) { headerState ->
        ChapterBanner(pinProgress = headerState.pinProgress)
    }
    items(prints, key = { it.id }) { print ->
        PrintRow(print, modifier = Modifier.animateItem())
    }
}
```

Use `state.scrollToItem(index)` or `state.animateScrollToItem(index)` to jump to a row. For large collections, pass a `ParchmentItemExtentProvider` to `extentProvider`. Return the total row height before `count` from `getItemExtentPrefix(count, vertical)`, excluding spacing. See the [million-row example](/next/demos/#lab-million-rows). Older preview checkouts use `ItemExtentProvider` with an extra nullable viewport argument.

## 2. Build a pinch-to-zoom `LazyParchmentGrid`

Pair `LazyParchmentGrid` with `ParchmentGridCells.Fixed(...)` (or `ParchmentGridCells.Adaptive(120.dp)` for automatic width-responsive columns), `rememberParchmentPinchZoomState(...)`, and `Modifier.parchmentPinchToZoom(...)` for focal-item anchored column morphing and TalkBack `"Zoom in"` / `"Zoom out"` actions:

```kotlin
val state = rememberParchmentState()
val zoomState = rememberParchmentPinchZoomState(
    columnTiers = ParchmentPinchColumnTiers(1, 2, 3, 4),
    initialColumns = 3,
)

LazyParchmentGrid(
    columns = ParchmentGridCells.Fixed(zoomState.columnCount),
    state = state,
    verticalSpacing = 8.dp,
    horizontalSpacing = 8.dp,
    contentPadding = PaddingValues(16.dp),
    modifier = Modifier
        .fillMaxSize()
        .parchmentPinchToZoom(
            state = state,
            zoomState = zoomState,
            onTierChanged = { cols -> onColumnTierChanged(cols) },
        ),
) {
    items(prints, key = { it.id }) { print ->
        PrintTile(print, modifier = Modifier.animateItem())
    }
}
```

The state remembers the preferred column count when a narrower viewport limits the visible columns.

Try the column-tier morphing model interactively in the [Pinch-to-Zoom lab](/next/demos/#lab-pinch-zoom) or read the [Pinch-to-zoom grid columns guide](/next/guides/pinch-to-zoom-grid-columns/).

## 3. Add 3D spatial motion to a horizontal shelf

Apply `Modifier.parchmentSpatialMotion` to each card inside `LazyParchmentShelf`. Import `androidx.compose.foundation.shape.RoundedCornerShape` and `mobi.parchment.compose.lazy.parchmentSpatialMotion`. This example uses `coverFlow3D()` and cards with 16 dp corners. The preset respects reduced motion.

For an opaque card, match `clipShape` to its outline so the shelf can shade it with `BlendMode.SrcOver` without an extra offscreen layer. For artwork with transparent cutouts, omit the shape to keep the `BlendMode.SrcAtop` path that preserves those cutouts.

```kotlin
val shelfState = rememberParchmentState()
val cardShape = remember { RoundedCornerShape(16.dp) }
val coverFlow = remember { ParchmentMotionPresets.coverFlow3D() }

LazyParchmentShelf(
    state = shelfState,
    spacing = 12.dp,
    contentPadding = PaddingValues(horizontal = 36.dp),
    flingBehavior = rememberParchmentSnapFlingBehavior(shelfState),
    modifier = Modifier.fillMaxWidth().height(260.dp),
) {
    itemsIndexed(prints, key = { _, print -> print.id }) { index, print ->
        PrintCard(
            print = print,
            modifier = Modifier.parchmentSpatialMotion(
                state = shelfState,
                itemIndex = index,
                policy = coverFlow,
                clipShape = cardShape,
            ),
        )
    }
}
```

## 4. Run `examples/compose:showcase`

Explore all seven offline stages (`G1–G6` plus `Custom Studio`) and the live 3-engine switcher comparing `:parchment-compose-native`, `:parchment-compose`, and Compose Foundation on any API 24+ device or emulator. From the repository root of the pinned source checkout:

```sh
./gradlew -p examples/compose :showcase:assembleDebug
adb install -r examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk
adb shell am start -W -n mobi.parchment.showcase/.ShowcaseActivity
```

![Android 15 screenshot of the Jetpack Compose Showcase 3D spatial gallery running on Parchment Compose Native.](/screens/compose-showcase-3d.png)

## Next steps

- Read the complete [Parchment Native Compose reference](/next/guides/compose-native/) covering all ten lazy composables, `ParchmentMorphContainer`, predictive back transitions, and Compose compiler stability checks.
- Follow the companion hands-on tutorials for [3D spatial galleries](/next/guides/spatial-3d/), [swipeable card decks](/next/guides/card-deck/), and [Material 3 masked carousels](/next/guides/m3-carousel/).
- Compare the Views and Compose showcase architectures in the [Twin Showcases lab overview](/next/demos/#twin-showcase-apps) or see [Run the Compose Showcase](/next/guides/compose/#run-the-compose-showcase).
