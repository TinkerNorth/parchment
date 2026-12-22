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

| What you want | Where to start |
| --- | --- |
| A row of cards that snaps, pages or loops | [Horizontal list](#a-horizontal-list) · [Snap to a card](https://parchment.tinkernorth.com/samples/center-snap/) |
| Different tile sizes in a repeating group | [Repeating mosaic](#a-repeating-mosaic) · [Kotlin, Java and XML](https://parchment.tinkernorth.com/guides/grid/) |
| Two layers that travel at different speeds | [Paired parallax](#paired-parallax) · [Headland passage](https://parchment.tinkernorth.com/samples/headland-passage/) |
| Adaptive columns, masonry, justified rows or a masked carousel | [Adaptive grids](https://parchment.tinkernorth.com/guides/adaptive/) · [Masonry](https://parchment.tinkernorth.com/guides/masonry-photo-grids/) · [Justified](https://parchment.tinkernorth.com/guides/justified-photo-rows/) · [Carousel](https://parchment.tinkernorth.com/guides/masked-photo-carousels/) |
| Use an Android adapter from Compose | [Compose hosts](compose/README.md) · [Run the gallery](examples/compose/README.md#run-the-gallery) |
| Collect viewport changes or load more rows | [Coroutine recipes](coroutines/README.md) · [Paging test](checks/paging/README.md) |

**Source examples.** Build the internal Compose and coroutines modules from
this checkout. Neither module is published. The Paging example runs as an
opt-in test. See the [Jetpack roadmap](docs/JETPACK_ROADMAP.md) for
the next steps and what each integration must demonstrate.

The documentation opens on the published 3.1.0 release — including
[adaptive grids](https://parchment.tinkernorth.com/guides/adaptive/),
[masonry photo grids](docs/USAGE.md#masonry-photo-grids),
[justified photo rows](docs/USAGE.md#justified-photo-rows), and
[masked photo carousels](docs/USAGE.md#masked-photo-carousels). Choose
[Next](https://parchment.tinkernorth.com/next/) for the source preview and
instructions for trying local builds. A checkout of `main` can contain newer
work than the pinned preview; use the revision shown on a sample page to
reproduce that example.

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

## Sample app

The sample gallery demonstrates adaptive grids, masonry and justified photo galleries, masked carousels, and all five **Tidal atlas** walks including **Shoreline field log**. Browse the [sample gallery](https://parchment.tinkernorth.com/samples/) online, or follow the [source build instructions](https://parchment.tinkernorth.com/next/guides/start/) to test unreleased changes locally.

Start with **Tidal atlas** for paired scrolling, **Carousel** for expanding previews or **Mosaics** for an editable chapter grid. Search for terms like `scrubber`, `RTL` or `prefetch`, or [browse by feature](docs/USAGE.md#exploring-the-sample-app).

<p>
  <img src="docs/images/sample-gallery.png" width="30%" alt="Parchment gallery with three featured coastal examples and the feature index">
  <img src="docs/images/sample-grid.png" width="30%" alt="Focused grid setup with adaptive sizing, alignment and a preview button">
  <img src="docs/images/sample-range.png" width="30%" alt="Two prints selected with a range gesture">
</p>

Try **Data &amp; recycling → Survey index** to jump across 100,000 readings. **Touch &amp; focus → Print selection** supports touch ranges and keyboard modifiers. Open **Layouts → Configure a grid** to change one setting, then **Show all settings** to combine it with other behaviors. **Custom setup** starts from scratch. All artwork ships with the app. [Serve sample artwork over USB](docs/USAGE.md#serving-sample-artwork-over-usb)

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
