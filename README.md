# Parchment

[![Android CI](https://github.com/TinkerNorth/parchment/actions/workflows/android-ci.yml/badge.svg)](https://github.com/TinkerNorth/parchment/actions/workflows/android-ci.yml)
[![Security](https://github.com/TinkerNorth/parchment/actions/workflows/security.yml/badge.svg)](https://github.com/TinkerNorth/parchment/actions/workflows/security.yml)
[![CodeQL](https://github.com/TinkerNorth/parchment/actions/workflows/codeql.yml/badge.svg)](https://github.com/TinkerNorth/parchment/actions/workflows/codeql.yml)

Parchment gives Android Views apps horizontal and vertical lists, regular grids
and repeating mosaics. Use an Android `Adapter` with Parchment’s own views or
keep your `RecyclerView` and install the optional pattern layout manager.

[Set up your app](https://parchment.tinkernorth.com/guides/start/) ·
[Use RecyclerView](https://parchment.tinkernorth.com/guides/bridge/) ·
[Watch the scrolling demos](https://parchment.tinkernorth.com/#motion) ·
[API reference](https://parchment.tinkernorth.com/api/) ·
[Support Parchment](https://parchment.tinkernorth.com/donate/)

## Choose an artifact

The **published 3.1.0 release** on Maven Central includes the core library,
RecyclerView bridge, ADPF companion and layout compiler. The [installation
examples](#installation) below use that release.

The **source preview 3.2.0-local** adds three Kotlin companions and a BOM.
Use [Next](https://parchment.tinkernorth.com/next/) for preview features such
as spatial motion, card decks and TV focus alignment. Its examples link to
a pinned revision. See [local Jetpack setup](docs/guides/jetpack.md) to build
from this checkout.

| If you need to… | Choose | Available in |
| --- | --- | --- |
| Lay out Android adapter rows, grids, mosaics and carousels | [`parchment`](#installation) | Stable |
| Keep a RecyclerView adapter and repeat a tile pattern | [`parchment-recyclerview`](recyclerview/README.md) | Stable |
| Send Android 16 workload hints | [`parchment-adpf`](adpf/README.md) | Stable |
| Generate typed row factories from XML at build time | [`parchment-layout-compiler`](layout-compiler/README.md) | Stable |
| Use an existing View adapter in Compose | [`parchment-compose`](compose/README.md) | Preview |
| Render lazy collections directly in Compose | [`parchment-compose-native`](compose-native/README.md) | Preview |
| Collect View events with Flow or await adapter work | [`parchment-coroutines`](coroutines/README.md) | Preview |
| Align the versions of the seven modules above | [`parchment-bom`](bom/README.md) | Preview |

The BOM adds constraints only. Select each library your app uses and declare
the layout compiler plugin version separately. The preview bundles
[Android Lint checks](lint/README.md) in the six Android libraries. See the
[compatibility matrix](docs/COMPATIBILITY_MATRIX.md) for SDK floors, profiles
and runtime dependencies.

## Find an example

- [Snap a horizontal list](#a-horizontal-list), [repeat a mosaic](#a-repeating-mosaic) or [scroll two layers together](#paired-parallax).
- [Build an adaptive grid](https://parchment.tinkernorth.com/guides/adaptive/), [arrange masonry photos](docs/USAGE.md#masonry-photo-grids), [justify rows](docs/USAGE.md#justified-photo-rows) or [mask carousel previews](docs/USAGE.md#masked-photo-carousels).
- [Load pages in a View or Compose screen](docs/guides/paging3.md), [choose a Jetpack integration](docs/guides/jetpack.md) or [try the sample apps](#sample-apps).
- Preview [3D transforms](docs/USAGE.md#spatial-3d-motion-and-card-transforms), [card decks](docs/USAGE.md#interactive-card-decks), [crop parallax](docs/USAGE.md#crop-parallax-and-depth-backdrops) and [Android TV navigation](https://parchment.tinkernorth.com/next/guides/android-tv/).

The [scrolling benchmark](benchmark/README.md) runs Parchment and RecyclerView
through the same list and patterned-carousel workloads. Its
[release benchmark results](benchmark/results/release-suite/README.md),
[opt-in capability A/B results](benchmark/results/phase-14-ab/README.md), and
[emulator results](benchmark/results/README.md) include frame timings and counts
of row creation, binding, measurement and layout.

## Installation

Parchment is on Maven Central as `mobi.parchment:parchment`, the same
coordinates as the 2014 releases. For AndroidX `RecyclerView`, use the optional
`mobi.parchment:parchment-recyclerview` bridge instead (it brings in the
matching core artifact).

```kotlin
// build.gradle.kts
dependencies {
    implementation("mobi.parchment:parchment:3.1.0")
}
```

For AndroidX `RecyclerView`:

```kotlin
// build.gradle.kts
dependencies {
    implementation("mobi.parchment:parchment-recyclerview:3.1.0")
}
```

Or in a version catalog:

```toml
[libraries]
parchment = { group = "mobi.parchment", name = "parchment", version = "3.1.0" }
parchment-recyclerview = { group = "mobi.parchment", name = "parchment-recyclerview", version = "3.1.0" }
```

Both the core library and the optional RecyclerView bridge support devices
running Android 5.0 (API 21) or later. Both AARs require the consuming app to
build with `compileSdk` 37 or later. An app can compile with SDK 37 and keep
`minSdk` 21. Its `targetSdk` is a separate application setting.

2.0 is a breaking upgrade from 1.6.x: every XML attribute gained a
`parchment_` prefix, and a few `protected` hooks changed shape. The class
names and packages are unchanged. [`CHANGELOG.md`](CHANGELOG.md) lists every
change, with the breaking ones marked.

Copyable [Espresso actions](docs/TESTING.md) are also included for testing stable-ID scrolls, settling and clipped tile visibility.

## A horizontal list

Declare the view in a layout and give it an Android adapter.

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:parchment="http://schemas.android.com/apk/res-auto"
    android:id="@+id/horizontal_list_view"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    parchment:parchment_orientation="horizontal"
    parchment:parchment_cellSpacing="10dp"
    parchment:parchment_snapToPosition="true" />
```

```java
final ListView<BaseAdapter> listView = findViewById(R.id.horizontal_list_view);
listView.setAdapter(adapter);
```

Import `mobi.parchment.widget.adapterview.listview.ListView` and
`android.widget.BaseAdapter`. For a grid, paging, dividers, snap positions,
or scroll callbacks, see the [usage and XML attribute guide](docs/USAGE.md).

## A repeating mosaic

Declare `GridPatternView` in XML, then register its tile groups in code before
setting the adapter. Each `GridPatternItemDefinition(top, left, height, width)`
describes one tile in grid units, and the registered groups repeat in order.

```kotlin
val places = findViewById<GridPatternView<ArrayAdapter<String>>>(R.id.places)
val names = arrayOf("Arch", "Bay", "Cove", "Dock", "Elm", "Fort", "Gulf", "Hill")

val feature = listOf(
    GridPatternItemDefinition(0, 0, 2, 2),
    GridPatternItemDefinition(0, 2, 1, 1),
    GridPatternItemDefinition(1, 2, 1, 1)
)
val pair = listOf(
    GridPatternItemDefinition(0, 0, 1, 1),
    GridPatternItemDefinition(0, 1, 1, 1)
)
places.addGridPatternGroupDefinition(feature)
places.addGridPatternGroupDefinition(pair)
places.adapter = ArrayAdapter(this, R.layout.place, names)
```

The first group places one large tile beside two smaller tiles, and the second
adds a pair before the sequence repeats. For the full layout XML, imports, and
Java equivalent, see the [grid guide](https://parchment.tinkernorth.com/guides/grid/#give-the-first-place-a-larger-tile)
and the [pattern grid sample](https://parchment.tinkernorth.com/samples/pattern-grid/).

## Paired parallax

`ParallaxView` lets a foreground collection drive a second collection with its own adapter and dimensions. Either plane can be a list, grid or repeating pattern. Snapping, paging and circular scrolling stay on the foreground. The optional `RecyclerParallaxView` also pairs an AndroidX patterned foreground with a native Parchment background. [Native pairing](docs/USAGE.md#paired-parallax) · [AndroidX foreground](docs/USAGE.md#androidx-foreground)

Open **Tidal atlas** in the sample app and use **Choose a walk** to explore the five fixed walks. Headland passage shows neighboring prints on a continuous strip. Contact sheets isolates one patterned scene at a time. Shoreline field log uses `RecyclerParallaxView` with an AndroidX RecyclerView to open field notes and moves the native atlas prints in route order.

![Four gallery walks showing coastal prints behind field notes, a patterned contact sheet, and a tall underwater scene](docs/images/tidal-atlas.webp)

## Spatial motion, carousels, and modern interactions

These examples use the source preview.

- **3D spatial transforms, swipeable card decks, and crop parallax:** Install a zero-allocation `SpatialMotionPolicy` with any of the 7 built-in 3D presets in `CardTransformPresets` (`coverFlow3D`, `cylindricalWheel`, `cardCube`, `bookFlip`, `accordionFold`, `helixDepthWheel`, `cardDeckStack`) for unified Z-order painting/hit-testing, back-face culling, and rounded-outline `PorterDuff.Mode.SRC_ATOP` depth dimming and specular sheen; pair with `CardDeckTouchController` for 2D drag-to-peel swipes, bounded `O(1)` undo, and tap-background-card-to-focus, or combine `ImageCropParallax` and `DepthBackdropRenderer` for bounded inner-frame parallax and repeating backdrops. [Spatial 3D motion guide](docs/USAGE.md#spatial-3d-motion-and-card-transforms) · [Card decks guide](docs/USAGE.md#interactive-card-decks) · [Crop parallax and depth backdrops](docs/USAGE.md#crop-parallax-and-depth-backdrops) · [Draw pass architecture](docs/ARCHITECTURE.md#the-draw-pass)
- **Material 3 5-preset masked carousels:** `MaskedCarouselView` supports `HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED`, and `FULL_SCREEN` in horizontal or vertical orientation with optional circular wraparound, `CarouselMaskAware` progress callbacks, allocation-free `CarouselIndicatorView` (`WORM`, `EXPANDING_PILL`, `SCROLLING_DOTS`, `SEGMENTED_BAR`), and lifecycle- and TalkBack-aware `CarouselAutoPlayController`. [Masked photo carousels guide](docs/USAGE.md#masked-photo-carousels) · [Carousel architecture](docs/ARCHITECTURE.md#cells)
- **Android TV, Google TV, and 10-foot living-room UI:** Zero-Leanback-dependency TV support across Views and Compose with default `FOCUS_AFTER_DESCENDANTS`, confirm/long-press/channel/shoulder keys (`DPAD_CENTER`, `ENTER`, `BUTTON_A`, `L1`/`R1`, `CHANNEL_UP`/`DOWN`), `SOURCE_JOYSTICK`/`AXIS_HAT_*` gamepad hysteresis, automatic directional `SoundEffectConstants` and sound-fallback detents, D-pad focal opening on carousels and card decks, TV TalkBack focus-aware auto-play, `saveLayer`-free clipped GPU shading for 4K / Mali-G31 TVs, HDMI `24/50/60 Hz` `Display.Mode` handling, and `:adpf` split CPU/GPU Power HAL resilience. [Android TV & 10-foot UI guide](docs/USAGE.md#android-tv-google-tv-and-10-foot-ui) · [Focus & 10-foot architecture](docs/ARCHITECTURE.md#focus-d-pad-gamepad-and-10-foot-input)
- **Modern interactions:** Combine [pinch-to-zoom grid columns](docs/USAGE.md#pinch-to-zoom-grid-columns) (`GridPinchZoomController`), [2D drag lasso range selection](docs/USAGE.md#check-multiple-rows) (`DragRangeSelectController`), [foldable book-pane and reading-line hinge support](docs/USAGE.md#foldable-hinges-and-multi-pane-grids) (`FoldHingeBounds`, `SnapAlignment.forHinge`), [zero-jump prepend anchoring](docs/USAGE.md#zero-jump-prepend-anchoring) (`PrependAnchorPolicy`), [collapsible accordion sections](docs/USAGE.md#collapsible-accordion-sections) (`SectionAdapter`), [collapsing hero/chrome tracking](docs/USAGE.md#collapsing-headers-and-chrome) (`CollapsingChromeTracker`), [single-winner autoplay focus](docs/USAGE.md#active-playback-focus) (`ActivePlaybackFocusController`), and [velocity-gated tactile detents](docs/USAGE.md#haptic-detents) (`HapticDetentConfig`). [Touch and snapping architecture](docs/ARCHITECTURE.md#touch)

## Sample apps

Two aligned Nord Coastal editorial showcase apps exercise every layout, motion preset, and interaction offline—`:sample` in pure Java Views/XML and the Jetpack Compose [Showcase app](examples/compose/README.md#run-the-showcase) in `examples/compose/showcase` (alongside the multi-layout [comparison gallery](examples/compose/README.md#run-the-gallery)). Browse the [sample gallery](https://parchment.tinkernorth.com/samples/) online, or follow the [source build instructions](https://parchment.tinkernorth.com/next/guides/start/) to test unreleased changes locally.

Start with **Tidal atlas** for paired scrolling, **Carousel** for expanding previews or **Mosaics** for an editable chapter grid. Search for terms like `scrubber`, `RTL` or `prefetch`, or [browse by feature](docs/USAGE.md#exploring-the-sample-app).

<p>
  <img src="docs/images/sample-gallery.png" width="30%" alt="Parchment gallery with three featured coastal examples and the feature index">
  <img src="docs/images/sample-grid.png" width="30%" alt="Focused grid setup with adaptive sizing, alignment and a preview button">
  <img src="docs/images/sample-range.png" width="30%" alt="Two prints selected with a range gesture">
</p>

Try **Data &amp; recycling → Survey index** to jump across 100,000 readings. **Touch &amp; focus → Print selection** supports touch ranges and keyboard modifiers. Open **Layouts → Configure a grid** to change one setting, then **Show all settings** to combine it with other behaviors. **Custom setup** starts from scratch. On Android TV and Google TV, `:sample` also launches a Play-Store-ready 10-foot Browse Home (`CATEGORY_LEANBACK_LAUNCHER` + coastal vector banner) built from six Parchment horizontal rails with an Instant Preview Hero Banner, remote/gamepad shortcuts across all 18 activities, and synthesized 48 kHz PCM WAV earcons. All artwork ships with the app. [Serve sample artwork over USB](docs/USAGE.md#serving-sample-artwork-over-usb)

## Building from source

Install the SDK declared in [the version catalog](gradle/libs.versions.toml)
and use a JDK 17+ launcher.
Gradle provisions the JDK 21 daemon. Run `./gradlew :library:assembleRelease` to
build the AAR, or `./gradlew :sample:installDebug` to install the sample gallery.

[Development and testing](CONTRIBUTING.md) · [Layout engine](docs/ARCHITECTURE.md) · [Security policy](SECURITY.md) · [Release notes](CHANGELOG.md)

## Project history

Parchment predates `RecyclerView`: it was written in 2013 for Google TV and
tablet carousels, when `Gallery` was the only horizontal widget and it kept
every child in memory. [Read the background and a feature-by-feature comparison with RecyclerView](https://tinkernorth.com/parchment-android-adapterview-library/).

## Acknowledgements

Parchment was written by Emir Hasanbegovic, with Anthony Tarantini as the
other original contributor. Thanks also to everyone who filed issues and
pull requests against the original `EmirWeb/parchment` repository.

## License

Apache-2.0. See [`LICENSE`](LICENSE).
