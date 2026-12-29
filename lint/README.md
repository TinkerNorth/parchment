# Parchment Android Lint checks (`:lint`)

The **3.2.0 source preview** includes eight checks for Parchment apps.
The published 3.1.0 AARs do not include these checks.

## Embedded `lintPublish` integration

The six Android libraries embed `lint.jar` via `lintPublish`. In the root
build these are `:library`, `:recyclerview` and `:adpf`. The
[Jetpack build](../docs/guides/jetpack.md) adds `:parchment-compose`,
`:parchment-compose-native` and `:parchment-coroutines`.

With any of those preview AARs in your app, run `./gradlew lint` or use
Android Studio inspections. No separate lint dependency is required. The
checks run during development and add no code to the APK.

[ParchmentIssueRegistry](src/main/java/mobi/parchment/lint/ParchmentIssueRegistry.java)
registers the checks through `Lint-Registry-v2` with minimum Lint API 14.
To run the [detector tests](src/test/java/mobi/parchment/lint/ParchmentLintDetectorsTest.java)
and [symbol catalog checks](src/test/java/mobi/parchment/lint/ParchmentLintCatalogSyncTest.java)
from the repository root, use the included build.

```sh
./gradlew :lint:check
```

## Detector catalog

| Issue ID | Default severity | Category | What triggers the check |
| --- | --- | --- | --- |
| [`ParchmentUnrememberedAdapter`](#parchmentunrememberedadapter) | Warning | Performance | A composable creates a new adapter or `ParallaxLayers` on recomposition |
| [`ParchmentUnrememberedState`](#parchmentunrememberedstate) | Warning | Performance | A composable rebuilds state, a pattern or a controller |
| [`ParchmentConstantShelfId`](#parchmentconstantshelfid) | Error | Correctness | Repeated hosts use the same constant ID |
| [`ParchmentMutatedPatternDefinition`](#parchmentmutatedpatterndefinition) | Warning | Correctness | A tile is added after a group has been registered |
| [`ParchmentUnclosedAdpfSink`](#parchmentunclosedadpfsink) | Warning | Correctness | A created ADPF sink has a path with no cleanup or ownership transfer |
| [`ParchmentDuplicateHostController`](#parchmentduplicatehostcontroller) | Error | Correctness | Two active hosts share a single-owner controller or state |
| [`ParchmentMissingStableKey`](#parchmentmissingstablekey) | Warning | Correctness | Animated items lack stable keys |
| [`ParchmentTvBlocksDescendants`](#parchmenttvblocksdescendants) | Error | Correctness | A TV collection or parallax container blocks D-pad focus |

### `ParchmentUnrememberedAdapter`

Passing `PrintAdapter(items)` directly to a [Compose View host](../compose/README.md)
can discard recycled rows on every recomposition. Hoist the adapter or create
it once with `remember`. Pass new data to the same adapter when the list
changes. The [detector](src/main/java/mobi/parchment/lint/ParchmentUnrememberedAdapterDetector.java)
also checks `ParallaxLayers`.

### `ParchmentUnrememberedState`

Use `rememberParchmentState()` for a [native Compose list](../compose-native/README.md)
and `rememberShelfStateStore()` for a View host. Wrap a fixed pattern in
`remember { parchmentPattern { group(GridPatternItemDefinition(0, 0, 2, 2)) } }`.
If the pattern depends on settings, pass those inputs as keys to `remember`.
The [detector](src/main/java/mobi/parchment/lint/ParchmentUnrememberedStateDetector.java)
also covers selection, card decks, sticky headers and host controllers.

### `ParchmentConstantShelfId`

A shared `ShelfStateStore` records a separate scroll position for each key.
In repeated content, give each shelf its own stable `Long` ID. For example,
pass `ParchmentShelf(shelfId = shelf.id, adapter = shelf.adapter, state = store)`.
The [detector](src/main/java/mobi/parchment/lint/ParchmentConstantShelfIdDetector.java)
checks numeric constants in host calls and `ShelfStateStore.bind` inside
loops, repeating lambdas and adapter binding methods. See
[nested shelves](../recyclerview/README.md#nested-parchment-shelves).

### `ParchmentMutatedPatternDefinition`

`SectionLayout.mosaic(group)` and `PatternLayoutManager` copy their inputs.
Adding another tile to `group` later leaves the registered layout unchanged.
Build the whole group before passing it to the layout.

```java
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;

final class PrintLayout {
    static SectionLayout mosaic() {
        GridPatternGroupDefinition group = new GridPatternGroupDefinition(true, null);
        group.addGridPatternItemDefinition(new GridPatternItemDefinition(0, 0, 2, 2));
        group.addGridPatternItemDefinition(new GridPatternItemDefinition(0, 2, 1, 1));
        return SectionLayout.mosaic(group);
    }
}
```

The [detector](src/main/java/mobi/parchment/lint/ParchmentMutatedPatternDefinitionDetector.java)
flags `addGridPatternItemDefinition` after registration. If the layout changes,
build a new group and register the replacement.

### `ParchmentUnclosedAdpfSink`

The owner of `AdpfWorkloadHintSink.create()` must release the native session.
For a collection, call `setWorkloadHintSink(null)` and then `sink.close()`
when the view is destroyed. See the [complete Java example](../adpf/README.md#usage).

For shorter lifetimes, the [detector](src/main/java/mobi/parchment/lint/ParchmentUnclosedAdpfSinkDetector.java)
recognizes Java try-with-resources, Kotlin `use` and `DisposableEffect`
cleanup in `onDispose`. Check every exit path, including early returns.

### `ParchmentDuplicateHostController`

Each active list needs its own `rememberParchmentListController()` call.
The same single-owner rule applies to `ParchmentState` and
`ParchmentCardDeckState`. If a loop creates the hosts, remember the
controller inside each keyed iteration. The
[detector](src/main/java/mobi/parchment/lint/ParchmentDuplicateHostControllerDetector.java)
allows mutually exclusive `if` or `when` branches. A `ShelfStateStore` can
serve multiple hosts with distinct IDs.

### `ParchmentMissingStableKey`

For `Modifier.animateItem()`, supply a stable `Long` key that follows the
model through moves. For example, use
`items(prints, key = { it.id }) { print -> PrintRow(print, Modifier.animateItem()) }`.
The [detector](src/main/java/mobi/parchment/lint/ParchmentMissingStableKeyDetector.java)
checks `items` and `itemsIndexed` in Parchment lazy content. A position changes
when items move, so it cannot identify a print across edits.

### `ParchmentTvBlocksDescendants`

The [TV detector](src/main/java/mobi/parchment/lint/ParchmentTvBlocksDescendantsDetector.java)
reports an error when the merged manifest declares `android.software.leanback`,
even with `android:required="false"`, and a Parchment collection,
`ParallaxView` or `RecyclerParallaxView` blocks focus from reaching its tiles.

Replace `android:descendantFocusability="blocksDescendants"` with
`afterDescendants` to give children the first chance at focus. In Java or
Kotlin, use `ViewGroup.FOCUS_AFTER_DESCENDANTS` in place of
`ViewGroup.FOCUS_BLOCK_DESCENDANTS`. Choose `beforeDescendants` to give the
host the first chance at focus. Give the tile or its interactive child
`android:focusable="true"` so the D-pad has a target.

```xml
<mobi.parchment.widget.adapterview.listview.ListView
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:descendantFocusability="afterDescendants" />
```

See [Android TV, Google TV and 10-foot UI](../docs/USAGE.md#android-tv-google-tv-and-10-foot-ui)
and the [layout compiler's TV attributes](../layout-compiler/README.md#tv-focus-and-motion-in-the-320-source-preview).

## Suppressing via `lint.xml`

Use the issue ID from the catalog to adjust severity in the app module.
This example promotes an adapter warning to an error.

```xml
<lint>
    <issue id="ParchmentUnrememberedAdapter" severity="error" />
</lint>
```

For a single exception, apply `@Suppress("ParchmentUnrememberedAdapter")`
in Kotlin or `@SuppressLint("ParchmentUnrememberedAdapter")` in Java to the
smallest relevant declaration. For packaging details, see the
[artifact compatibility matrix](../docs/COMPATIBILITY_MATRIX.md).
