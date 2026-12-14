# Use Parchment with RecyclerView

Keep your AndroidX `RecyclerView`, adapter and view holders. Replace the layout manager to show one wide photo above two smaller photos, repeating every three items. RecyclerView still handles recycling, list updates and item animations. If your screen uses a platform `Adapter`, start with the [native grid guide](/guides/grid/).

## Add the bridge to the app module

With Google’s Maven repository and Maven Central enabled, add the bridge to `app/build.gradle.kts`. It brings in Parchment core {{stable}} and AndroidX RecyclerView 1.4.0. Keep your direct RecyclerView dependency if the app already declares one. Both Parchment artifacts require `compileSdk` 37 or newer and support `minSdk` 21.

```kotlin
dependencies {
    implementation("{{bridge}}:{{stable}}")
}
```

## Check the existing layout

Give the list a bounded width and height. This example fills a parent that already has a measured size. Keep your existing ID. Remove any `app:layoutManager` attribute and the old layout manager setup in code so only one manager controls this list.

```xml
<androidx.recyclerview.widget.RecyclerView
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/gallery"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:padding="16dp" />
```

## Install a repeating group

Each `GridPatternItemDefinition` takes **top, left, height, width** in grid units. The list order assigns adapter positions. The first tile spans two columns. The next two share the row below it. A fourth item starts a new group.

Call the installer once after inflating the view. Keep your existing `setAdapter` call, including any `ListAdapter` or `ConcatAdapter` setup. Detach any previous snap helper first with `attachToRecyclerView(null)`. A RecyclerView has a single fling listener.

### Kotlin

```kotlin
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper

fun installGallery(gallery: RecyclerView): PatternSnapHelper {
    val gapPx = (8 * gallery.resources.displayMetrics.density).roundToInt()
    val tiles = listOf(
        GridPatternItemDefinition(0, 0, 1, 2),
        GridPatternItemDefinition(1, 0, 1, 1),
        GridPatternItemDefinition(1, 1, 1, 1)
    )
    val group = GridPatternGroupDefinition(true, tiles)
    gallery.layoutManager = PatternLayoutManager(
        RecyclerView.VERTICAL, gapPx, 1f, listOf(group)
    )
    val snap = PatternSnapHelper()
    snap.attachToRecyclerView(gallery)
    return snap
}
```

### Java

```java
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.Collections;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;

public final class GalleryLayout {
    private GalleryLayout() {}

    public static PatternSnapHelper install(final RecyclerView gallery) {
        final float density = gallery.getResources().getDisplayMetrics().density;
        final int gapPx = Math.round(8 * density);
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(
                true, Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 2),
                        new GridPatternItemDefinition(1, 0, 1, 1),
                        new GridPatternItemDefinition(1, 1, 1, 1)));
        gallery.setLayoutManager(new PatternLayoutManager(
                RecyclerView.VERTICAL, gapPx, 1f, Collections.singletonList(group)));
        final PatternSnapHelper snap = new PatternSnapHelper();
        snap.attachToRecyclerView(gallery);
        return snap;
    }
}
```

Pass the view to `installGallery(gallery)` in Kotlin or `GalleryLayout.install(gallery)` in Java. Keep the returned helper for as long as you need snapping. Call `snap.attachToRecyclerView(null)` before switching managers or when the fragment destroys its view. For free scrolling, install only the layout manager.

## Tune spacing, direction and snapping

- **Spacing** takes nonnegative pixels. Both examples convert 8dp to pixels. Margins and item decorations consume space inside each tile, so check for duplicate gaps if your previous manager used a spacing decoration.
- **Ratio** scales a tile unit along the scroll axis. The vertical layout derives its unit from the width inside the padding. Start with `1f` and use a positive, finite value.
- **Direction** uses `true` and `RecyclerView.VERTICAL` for vertical scrolling. Change both to `false` and `RecyclerView.HORIZONTAL` for horizontal scrolling. By default horizontal positions increase from the physical left; call `setUseLogicalDirection(true)` to follow Android’s RTL layout direction, and use `setReverseLayout(true)` or `setStackFromEnd(true)` when needed.
- **Snapping** aligns the nearest visible group start with the padded start. A fling targets one group boundary at a time. To reveal a particular tile, call `gallery.scrollToPosition(position)`.

## Verify the final group

Try seven photos. You should see two complete groups followed by one wide photo. The collection stops at the content edge, so the last group may stop short of the top. Each group must contain a drawable tile. The manager copies the definitions when you install it. To change the pattern, install a new [PatternLayoutManager](/api/PatternLayoutManager/).

The {{stable}} bridge supports finite patterns, chapter boundaries (`setPatternChapterStarts`), mixed `ConcatAdapter` section layouts and pinned headings (`setSectionLayoutLookup`), paired parallax (`RecyclerParallaxView`), exposure and media forecasting (`RecyclerTileExposure` and `RecyclerUpcomingMedia`), and pooling-aware rows (`PooledRowLayout`). RecyclerView can animate ordinary item changes, but this manager does not run predictive pre-layout. For circular scrolling, explore the native examples in [Samples](/samples/).

## Page remote data with placeholders

Install a `PagingDataAdapter` on the same `RecyclerView` as `PatternLayoutManager`. With `PagingConfig.enablePlaceholders` enabled on a countable `PagingSource`, `getItem(position)` returns `null` for an unloaded slot. Bind a placeholder with the usual tile dimensions and clear recycled text, images, and actions until the real item arrives.

```java
@Override
public void onBindViewHolder(final PrintHolder holder, final int position) {
    final Print print = getItem(position);
    if (print == null) {
        holder.showPlaceholder();
    } else {
        holder.showPrint(print);
    }
}
```

Keep selection, navigation, and drafts keyed by your loaded model’s own ID (`PagingDataAdapter` rejects `setHasStableIds`). Observe `CombinedLoadStates` to show refresh, retry, or empty states cleanly.

## Share a fling with a scrolling parent

A native Parchment collection inside an AndroidX nested scrolling parent can share motion after touch release. Enable nested scrolling on the child and call [`AndroidXNestedFling.install(collection)`](/api/AndroidXNestedFling/). The bridge uses a [`NestedFlingConnection`](/api/NestedFlingConnection/) to offer the parent part of each frame before child layout and the remainder afterward. Call `collection.setNestedFlingConnection(null)` to disconnect it.
