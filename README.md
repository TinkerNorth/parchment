# Parchment

[![Android CI](https://github.com/TinkerNorth/parchment/actions/workflows/android-ci.yml/badge.svg)](https://github.com/TinkerNorth/parchment/actions/workflows/android-ci.yml)
[![Security](https://github.com/TinkerNorth/parchment/actions/workflows/security.yml/badge.svg)](https://github.com/TinkerNorth/parchment/actions/workflows/security.yml)
[![CodeQL](https://github.com/TinkerNorth/parchment/actions/workflows/codeql.yml/badge.svg)](https://github.com/TinkerNorth/parchment/actions/workflows/codeql.yml)

Horizontal and vertical **ListView**, **GridView**, **GridPatternView**, and a
**ViewPager** mode for Android, built directly on `AdapterView` with its own
view recycler and layout engine. Snap positioning, circular scrolling, and
repeating grid patterns are single XML attributes rather than add-on helpers.

[Set up your app](https://parchment.tinkernorth.com/guides/start/) ·
[Use RecyclerView](https://parchment.tinkernorth.com/guides/bridge/) ·
[API reference](https://parchment.tinkernorth.com/api/) ·
[Support Parchment](https://parchment.tinkernorth.com/donate/)

The documentation opens on the published 2.4.0 release. Choose
[Next](https://parchment.tinkernorth.com/next/) for unreleased features and
instructions for trying them in a local build.

Source builds also include two vertical photo galleries. Masonry places photos in the shortest column. Justified rows give neighboring photos a common height so each completed row fits the gallery width. [Masonry grids](docs/USAGE.md#masonry-photo-grids) · [Justified photo rows](docs/USAGE.md#justified-photo-rows)

The **Coastal carousel** sample opens cropped previews of full-size prints as you swipe. Switch between a single hero and several large prints with the same adapter. [Masked photo carousels](docs/USAGE.md#masked-photo-carousels)

Parchment predates `RecyclerView`: it was written in 2013 for Google TV and
tablet carousels, when `Gallery` was the only horizontal widget and it kept
every child in memory. The story, and a feature-by-feature comparison with
`RecyclerView`, is in
[the Parchment article on tinkernorth.com](https://tinkernorth.com/parchment-android-adapterview-library/).

The [scrolling benchmark](benchmark/README.md) runs Parchment and RecyclerView
through the same list and patterned-carousel workloads. Its [emulator results](benchmark/results/README.md)
include frame timings and counts of row creation, binding, measurement and layout.

## Installation

Parchment is on Maven Central as `mobi.parchment:parchment`, the same
coordinates as the 2014 releases. For AndroidX `RecyclerView`, use the optional
`mobi.parchment:parchment-recyclerview` bridge instead (it brings in the
matching core artifact).

```kotlin
// build.gradle.kts
dependencies {
    implementation("mobi.parchment:parchment:2.4.0")
}
```

For AndroidX `RecyclerView`:

```kotlin
// build.gradle.kts
dependencies {
    implementation("mobi.parchment:parchment-recyclerview:2.4.0")
}
```

Or in a version catalog:

```toml
[libraries]
parchment = { group = "mobi.parchment", name = "parchment", version = "2.4.0" }
parchment-recyclerview = { group = "mobi.parchment", name = "parchment-recyclerview", version = "2.4.0" }
```

Both the core library and the optional RecyclerView bridge support devices
running Android 5.0 (API 21) or later. Both AARs require the consuming app to
build with `compileSdk` 37 or later. An app can compile with SDK 37 and keep
`minSdk` 21. Its `targetSdk` is a separate application setting.

2.0 is a breaking upgrade from 1.6.x: every XML attribute gained a
`parchment_` prefix, and a few `protected` hooks changed shape. The class
names and packages are unchanged. [`CHANGELOG.md`](CHANGELOG.md) lists every
change, with the breaking ones marked.

Apps can exercise stable-ID scrolls, settling and clipped tile visibility with the source-distributed [Espresso actions](docs/TESTING.md).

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

## Paired parallax

`ParallaxView` lets a foreground collection drive a second collection with its own adapter and dimensions. Either plane can be a list, grid or repeating pattern. Snapping, paging and circular scrolling stay on the foreground. The optional `RecyclerParallaxView` pairs an AndroidX patterned foreground with a native Parchment background. [Native pairing](docs/USAGE.md#paired-parallax) · [AndroidX foreground](docs/USAGE.md#androidx-foreground)

Open **Tidal atlas** in the sample app and use **Choose a walk** to explore five fixed examples. Headland passage shows neighboring prints on a continuous strip. Contact sheets isolates one patterned scene at a time. Shoreline field log uses an AndroidX RecyclerView to open field notes and moves the native atlas prints in route order.

![Four gallery walks showing coastal prints behind field notes, a patterned contact sheet, and a tall underwater scene](docs/images/tidal-atlas.webp)

## Sample app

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
build the AAR, or `./gradlew :sample:installDebug` to install the playground.

[Development and testing](CONTRIBUTING.md) · [Layout engine](docs/ARCHITECTURE.md) · [Security policy](SECURITY.md) · [Release notes](CHANGELOG.md)

## Acknowledgements

Parchment was written by Emir Hasanbegovic, with Anthony Tarantini as the
other original contributor. Thanks also to everyone who filed issues and
pull requests against the original `EmirWeb/parchment` repository.

## License

Apache-2.0. See [`LICENSE`](LICENSE).
